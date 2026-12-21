package com.alicia.cloudstorage.phone.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.alicia.cloudstorage.phone.BuildConfig
import com.alicia.cloudstorage.phone.AppUpdatePolicy
import com.alicia.cloudstorage.phone.describeAccessEnvironment
import com.alicia.cloudstorage.phone.normalizeConfiguredBaseUrl
import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.ApiException
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.FolderCrumb
import com.alicia.cloudstorage.phone.data.LoginResponse
import com.alicia.cloudstorage.phone.data.SessionStore
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import com.alicia.cloudstorage.phone.data.StorageNodeType
import com.alicia.cloudstorage.phone.data.TransferHistoryPersistence
import com.alicia.cloudstorage.phone.data.TransferHistoryStore
import com.alicia.cloudstorage.phone.data.MultipartUpload
import com.alicia.cloudstorage.phone.data.UploadRecovery
import com.alicia.cloudstorage.phone.data.TransferProgress
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.UserRole
import com.alicia.cloudstorage.phone.data.isAdmin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

private const val BYTES_PER_GIB = 1024L * 1024 * 1024
private const val MAX_TRANSFER_HISTORY = 600
private const val MIN_GLOBAL_LOADING_MILLIS = 420L
private const val MIN_BOOT_SPLASH_MILLIS = 850L
private const val MAX_UPLOAD_BATCH_FILES = 500
private const val MAX_FOLDER_UPLOAD_DIRECTORIES = 500


private data class TransferSpeedSample(val timeMillis: Long, val bytes: Long, val rate: Long? = null)

class MainViewModel internal constructor(
    private val repository: AliciaRepository,
    private val sessionStore: SessionStore,
    private val transferHistoryPersistence: TransferHistoryPersistence,
    private val defaultBaseUrl: String,
    private val appContext: Context,
) : ViewModel() {
    private val localFolderUploadPlanner = LocalFolderUploadPlanner(
        maxFiles = MAX_UPLOAD_BATCH_FILES,
        maxDirectories = MAX_FOLDER_UPLOAD_DIRECTORIES,
    )
    private val bootStartedAtMillis = SystemClock.elapsedRealtime()
    private val _uiState = MutableStateFlow(AppUiState(baseUrl = defaultBaseUrl))
    val uiState = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages = _messages.asSharedFlow()
    @Volatile private var authenticatedSessionGeneration = 0L
    private var dismissedUpdateVersionName: String? = null
    private var appUpdateCheckJob: Job? = null
    private var appUpdateDownloadJob: Job? = null
    @Volatile private var appUpdateGeneration = 0L
    @Volatile private var appUpdateConnection: HttpURLConnection? = null
    private var homeRefreshJob: Job? = null
    private var homeRefreshGeneration = 0L
    private var manualRefreshJob: Job? = null
    private var manualRefreshGeneration = 0L
    private var currentUserSyncJob: Job? = null
    private var currentUserSyncGeneration = 0L
    private var nextTransferId = 1L
    private val transferJobs = ConcurrentHashMap<Long, Job>()
    private val transferPauseGates = ConcurrentHashMap<Long, MutableStateFlow<Boolean>>()
    private val transferSpeedSamples = ConcurrentHashMap<Long, TransferSpeedSample>()
    private data class UploadRun(val file: ResolvedLocalUploadFile, val transfer: MultipartUpload = MultipartUpload())
    private val uploadRuns = mutableMapOf<Long, UploadRun>()
    private var pendingTransferRetry: TransferRetryRequest? = null
    private val transferHistoryCoordinator = TransferHistoryCoordinator(
        persistence = transferHistoryPersistence,
        scope = viewModelScope,
        maxHistory = MAX_TRANSFER_HISTORY,
    )

    private val fileWorkspace = FileWorkspaceCoordinator(
        repository = repository, scope = viewModelScope, _uiState = _uiState,
        authenticatedSession = ::authenticatedSession, isSessionCurrent = { it.isCurrent() },
        emitMessage = ::emitMessage, onError = { error, show -> handleError(error, show) },
        refreshHome = { refreshHome(forceLoading = false) }, syncCurrentUser = ::syncCurrentUser,
        refreshAfterMutation = ::refreshAfterMutation, previewFile = ::previewFile,
        openShareFromSearchInput = ::openShareFromSearchInput,
    )

    private val previewCoordinator = PreviewCoordinator(
        appContext = appContext,
        repository = repository,
        scope = viewModelScope,
        uiState = _uiState,
        authenticatedSession = ::authenticatedSession,
        isSessionCurrent = { it.isCurrent() },
        emitMessage = ::emitMessage,
        handleError = ::handleError,
    )

    private val incomingShareCoordinator = IncomingShareCoordinator(
        appContext = appContext,
        repository = repository,
        sessionStore = sessionStore,
        scope = viewModelScope,
        uiState = _uiState,
        authenticatedSession = ::authenticatedSession,
        isSessionCurrent = { it.isCurrent() },
        emitMessage = ::emitMessage,
        handleError = { handleError(it) },
        resolveFolderBreadcrumbs = ::resolveFolderBreadcrumbs,
        refreshAll = ::refreshAll,
    )

    private val shareManagementCoordinator = ShareManagementCoordinator(
        context = appContext, repository = repository, scope = viewModelScope, state = _uiState,
        authenticatedSession = ::authenticatedSession, isSessionCurrent = { it.isCurrent() },
        emitMessage = ::emitMessage, handleError = { handleError(it) },
    )

    private val profileMutationCoordinator = ProfileMutationCoordinator(
        context = appContext, repository = repository, scope = viewModelScope, state = _uiState,
        authenticatedSession = ::authenticatedSession, isSessionCurrent = { it.isCurrent() },
        cancelUserSync = ::cancelCurrentUserSync, beforeUserUpdate = ::revokeAdminAccessIfNeeded,
        emitMessage = ::emitMessage, handleError = { handleError(it) },
    )

    private val passwordChangeCoordinator = PasswordChangeCoordinator(
        repository = repository, scope = viewModelScope, state = _uiState,
        authenticatedSession = ::authenticatedSession, isSessionCurrent = { it.isCurrent() },
        complete = ::completePasswordChange, emitMessage = ::emitMessage, handleError = { handleError(it) },
    )

    private val adminOperationsCoordinator = AdminOperationsCoordinator(
        repository = repository, scope = viewModelScope, state = _uiState,
        authenticatedSession = ::authenticatedSession, isSessionCurrent = { it.isCurrent() },
        parseQuota = ::parseQuotaGbToBytes, emitMessage = ::emitMessage,
        handleError = { error, show -> handleError(error, emitUserMessage = show) },
    )

    init {
        restoreSession()
    }

    fun updateBaseUrl(value: String) {
        _uiState.update { state -> state.copy(baseUrl = value) }
    }

    fun switchBaseUrl(targetBaseUrl: String) {
        val normalizedBaseUrl = runCatching { normalizeBaseUrl(targetBaseUrl) }
            .getOrElse { error ->
                emitMessage(error.message ?: "请输入正确的后端地址。")
                return
            }

        if (normalizeConfiguredBaseUrl(uiState.value.baseUrl) == normalizedBaseUrl) {
            emitMessage("当前已接入${describeAccessEnvironment(normalizedBaseUrl)}。")
            return
        }

        viewModelScope.launch {
            invalidateAppUpdate()
            cancelAllTransferJobs()
            transferHistoryCoordinator.clearActive()
            nextTransferId = 1L
            cancelManualRefreshLoading()
            cancelCurrentUserSync()
            cancelExplorerRefreshes()
            incomingShareCoordinator.invalidate()
            sessionStore.clearToken(normalizedBaseUrl)
            fileWorkspace.invalidateCache()
            invalidatePreviewRequest()
            dismissedUpdateVersionName = null
            _uiState.value = AppUiState(
                isBooting = false,
                baseUrl = normalizedBaseUrl,
            )
            checkForAppUpdate(normalizedBaseUrl)
            emitMessage("已切换到${describeAccessEnvironment(normalizedBaseUrl)}，请重新登录。")
        }
    }

    fun selectTab(tab: AppTab) {
        if ((uiState.value.selectedTab == AppTab.ME || uiState.value.selectedTab == AppTab.TEAM) && tab != uiState.value.selectedTab) adminOperationsCoordinator.leaveDirectory()
        if (uiState.value.selectedTab == AppTab.ME && tab != AppTab.ME) profileMutationCoordinator.invalidateInteraction()
        _uiState.update { state -> state.copy(selectedTab = tab) }

        when (tab.selectionLoad()) {
            TabSelectionLoad.HOME -> refreshHomeIfNeeded()
            TabSelectionLoad.FILES -> refreshFilesIfNeeded()
            TabSelectionLoad.TRASH -> refreshTrashIfNeeded()
            TabSelectionLoad.TEAM -> refreshTeamIfNeeded()
            TabSelectionLoad.NONE -> Unit
        }
    }

    fun login(identifier: String, password: String) {
        val normalizedBaseUrl = runCatching { normalizeBaseUrl(uiState.value.baseUrl) }
            .getOrElse { error ->
                emitMessage(error.message ?: "请输入正确的后端地址。")
                return
            }
        val trimmedIdentifier = identifier.trim()

        if (!isValidLoginIdentifier(trimmedIdentifier)) {
            emitMessage("请输入手机号或邮箱。")
            return
        }

        if (password.isBlank()) {
            emitMessage("请输入登录密码。")
            return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isSubmittingLogin = true,
                    baseUrl = normalizedBaseUrl,
                )
            }

            runCatching {
                sessionStore.saveBaseUrl(normalizedBaseUrl)
                repository.login(
                    baseUrl = normalizedBaseUrl,
                    identifier = trimmedIdentifier,
                    password = password,
                )
            }.onSuccess { response ->
                applyAuthenticatedSession(response, normalizedBaseUrl) { state ->
                    state.copy(isSubmittingLogin = false)
                }
                emitMessage("欢迎回来，${response.user.nickname}")
                refreshAll(syncUser = false)
                checkForAppUpdate(normalizedBaseUrl)
                refreshIncomingShareDetailIfReady()
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(isBooting = false, isSubmittingLogin = false)
                }
                handleError(error)
            }
        }
    }

    suspend fun requestPasswordResetCode(email: String) =
        repository.requestPasswordResetCode(normalizeBaseUrl(uiState.value.baseUrl), email)

    suspend fun verifyPasswordResetCode(email: String, code: String) =
        repository.verifyPasswordResetCode(normalizeBaseUrl(uiState.value.baseUrl), email, code)

    suspend fun confirmPasswordReset(email: String, resetToken: String, password: String) =
        repository.confirmPasswordReset(normalizeBaseUrl(uiState.value.baseUrl), email, resetToken, password)

    fun requestEmailRegistrationCode(email: String) {
        val normalizedBaseUrl = runCatching { normalizeBaseUrl(uiState.value.baseUrl) }
            .getOrElse { error ->
                emitMessage(error.message ?: "请输入正确的后端地址。")
                return
            }
        val trimmedEmail = email.trim()

        if (!isValidEmail(trimmedEmail)) {
            emitMessage("请输入有效邮箱地址。")
            return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isSendingRegistrationCode = true,
                    baseUrl = normalizedBaseUrl,
                )
            }

            runCatching {
                sessionStore.saveBaseUrl(normalizedBaseUrl)
                repository.requestEmailRegistrationCode(normalizedBaseUrl, trimmedEmail)
            }.onSuccess {
                emitMessage("如果邮箱可用，验证码会发送到该邮箱。")
            }.onFailure { error ->
                handleError(error)
            }

            _uiState.update { state -> state.copy(isSendingRegistrationCode = false) }
        }
    }

    fun registerWithEmail(email: String, code: String, nickname: String, password: String) {
        val normalizedBaseUrl = runCatching { normalizeBaseUrl(uiState.value.baseUrl) }
            .getOrElse { error ->
                emitMessage(error.message ?: "请输入正确的后端地址。")
                return
            }
        val trimmedEmail = email.trim()
        val trimmedCode = code.trim()
        val trimmedNickname = nickname.trim()

        if (!isValidEmail(trimmedEmail)) {
            emitMessage("请输入有效邮箱地址。")
            return
        }

        if (!trimmedCode.matches(Regex("^\\d{6}$"))) {
            emitMessage("请输入 6 位验证码。")
            return
        }

        if (trimmedNickname.isBlank()) {
            emitMessage("请输入昵称。")
            return
        }

        if (password.length < 6) {
            emitMessage("密码长度至少为 6 位。")
            return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isSubmittingRegistration = true,
                    baseUrl = normalizedBaseUrl,
                )
            }

            runCatching {
                sessionStore.saveBaseUrl(normalizedBaseUrl)
                repository.verifyEmailRegistration(
                    baseUrl = normalizedBaseUrl,
                    email = trimmedEmail,
                    code = trimmedCode,
                    nickname = trimmedNickname,
                    password = password,
                )
            }.onSuccess { response ->
                applyAuthenticatedSession(response, normalizedBaseUrl) { state ->
                    state.copy(isSubmittingRegistration = false)
                }
                emitMessage("注册成功，欢迎使用 Alicia 云盘。")
                refreshAll(syncUser = false)
                checkForAppUpdate(normalizedBaseUrl)
                refreshIncomingShareDetailIfReady()
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(
                        isBooting = false,
                        isSubmittingRegistration = false,
                    )
                }
                handleError(error)
            }
        }
    }

    private suspend fun applyAuthenticatedSession(
        response: LoginResponse,
        normalizedBaseUrl: String,
        statePatch: (AppUiState) -> AppUiState = { it },
    ) {
        invalidateAppUpdate()
        sessionStore.saveSession(response.token, response.refreshToken, normalizedBaseUrl)
        val restoredTransfers = activateTransferHistory(normalizedBaseUrl, response.user.id)
        invalidateShareTargetRequest()
        fileWorkspace.invalidateCache()
        invalidatePreviewRequest()
        authenticatedSessionGeneration += 1L
        fileWorkspace.clearMutations()
        shareManagementCoordinator.invalidate()
        profileMutationCoordinator.invalidate()
        passwordChangeCoordinator.invalidate()
        adminOperationsCoordinator.invalidate()
        _uiState.update { state ->
            statePatch(
                state.copy(
                    isBooting = false,
                    isSubmittingLogin = false,
                    isSendingRegistrationCode = false,
                    isSubmittingRegistration = false,
                    authToken = response.token,
                    refreshToken = response.refreshToken,
                    currentUser = response.user,
                    selectedTab = AppTab.HOME,
                    home = HomeUiState(),
                    shareManagement = ShareManagementUiState(),
                    files = ExplorerUiState(),
                    trash = ExplorerUiState(breadcrumbs = emptyList()),
                    team = TeamUiState(),
                    preview = FilePreviewState(),
                    transfers = restoredTransfers,
                    transferPanelOpen = false,
                    transferPanelTab = TransferPanelTab.DOWNLOADS,
                ),
            )
        }
    }

    private fun isValidLoginIdentifier(identifier: String): Boolean {
        if (identifier.isBlank()) {
            return false
        }

        return if (identifier.contains("@")) {
            isValidEmail(identifier)
        } else {
            identifier.matches(Regex("^1\\d{10}$"))
        }
    }

    private fun isValidEmail(email: String): Boolean =
        email.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))

    fun refreshCurrentTab() {
        val selectedTab = uiState.value.selectedTab
        if (selectedTab != AppTab.TRANSFERS) {
            keepManualRefreshLoadingVisible()
        }

        when (selectedTab) {
            AppTab.HOME -> refreshHome(forceLoading = true)
            AppTab.FILES -> refreshFiles(forceLoading = true)
            AppTab.TRASH -> refreshTrash(forceLoading = true)
            AppTab.TRANSFERS -> Unit
            AppTab.TEAM -> refreshTeam(forceLoading = true)
            AppTab.ME -> {
                syncCurrentUser()
                val currentUser = uiState.value.currentUser
                if (currentUser?.isAdmin == true) {
                    refreshTeam(forceLoading = true)
                }
            }
        }
    }

    fun refreshAfterFileDetailMutation() {
        refreshAfterMutation(refreshFiles = true, refreshTrash = true)
    }

    internal fun refreshAfterAiFileMutation(signal: AiChatFileMutationSignal) {
        when (signal.scope) {
            AiChatFileMutationScope.FILES_ONLY -> refreshAfterMutation(
                refreshFiles = true,
                refreshTrash = false,
            )
            AiChatFileMutationScope.FILES_AND_TRASH -> refreshAfterMutation(
                refreshFiles = true,
                refreshTrash = true,
            )
        }
    }

    fun openTransferPanel(tab: TransferPanelTab = TransferPanelTab.DOWNLOADS) {
        _uiState.update { state ->
            state.copy(
                selectedTab = AppTab.TRANSFERS,
                transferPanelOpen = false,
                transferPanelTab = tab,
            )
        }
    }

    fun closeTransferPanel() {
        _uiState.update { state -> state.copy(transferPanelOpen = false) }
    }

    fun selectTransferPanelTab(tab: TransferPanelTab) {
        _uiState.update { state -> state.copy(transferPanelTab = tab) }
    }

    fun clearFinishedTransfers() {
        _uiState.update { state ->
            state.copy(
                transfers = state.transfers.filter { task ->
                    task.status == TransferStatus.QUEUED ||
                        task.status == TransferStatus.PREPARING ||
                        task.status == TransferStatus.RUNNING ||
                        (task.status == TransferStatus.FAILED && (task.kind == TransferKind.DOWNLOAD || task.canRetryUpload))
                },
            )
        }
        transferHistoryCoordinator.replace(uiState.value.transfers)
    }

    fun cancelTransfer(taskId: Long) {
        val task = uiState.value.transfers.firstOrNull { it.id == taskId } ?: return
        if (task.status == TransferStatus.COMPLETED || task.status == TransferStatus.CANCELED) return
        if (task.uploadRecovery?.checkpoint?.directStarted == true && task.uploadRecovery.checkpoint.directRequest == null) {
            emitMessage("当前服务无法确认上次上传结果，请先在原目录核对文件，再处理此任务。")
            return
        }
        val upload = restoredUploadRun(taskId)
        if (upload != null && upload.transfer.started) {
            if (!upload.transfer.requestCancel()) {
                emitMessage("正在确认合并结果。如果传输失败，请点重试。")
                return
            }
            transferPauseGates.remove(taskId)?.value = true
            updateTransfer(taskId) { it.copy(cancelPending = true, paused = false) }
            if (task.status == TransferStatus.FAILED) retryTransfer(taskId)
            return
        }
        upload?.transfer?.requestCancel()
        transferJobs[taskId]?.cancel()
        updateTransfer(taskId) { current ->
            current.copy(
                status = TransferStatus.CANCELED,
                errorMessage = null,
            )
        }
    }

    fun toggleTransferPause(taskId: Long) {
        if (transferJobs[taskId]?.isActive != true) return
        val task = uiState.value.transfers.firstOrNull { it.id == taskId } ?: return
        if (task.status != TransferStatus.RUNNING || task.cancelPending) return

        transferSpeedSamples.remove(taskId)
        if (task.paused) {
            updateTransfer(taskId) { it.copy(paused = false, bytesPerSecond = null) }
            transferPauseGates.remove(taskId)?.value = true
        } else {
            transferPauseGates[taskId] = MutableStateFlow(false)
            updateTransfer(taskId) { it.copy(paused = true, bytesPerSecond = null) }
        }
    }

    private fun restoredUploadRun(taskId: Long): UploadRun? {
        uploadRuns[taskId]?.let { return it }
        val session = authenticatedSession() ?: return null
        val task = uiState.value.transfers.firstOrNull { it.id == taskId && it.kind == TransferKind.UPLOAD } ?: return null
        val recovery = task.uploadRecovery ?: return null
        val file = ResolvedLocalUploadFile(task.sourceUri ?: Uri.EMPTY, task.title, task.totalBytes,
            recovery.parentId, task.locationLabel.orEmpty())
        return recoverableUploadRun(session, taskId, file, recovery).also { uploadRuns[taskId] = it }
    }

    internal fun beginTransferRetry(taskId: Long): TransferRetryRequest? {
        pendingTransferRetry = null
        val task = uiState.value.transfers.firstOrNull { it.id == taskId && it.status == TransferStatus.FAILED } ?: return null
        val upload = task.kind == TransferKind.UPLOAD
        val needsSelection = if (upload) task.canRetryUpload && !task.cancelPending && !appContext.canReadTransferSource(task.sourceUri)
            else task.destinationUri?.let { appContext.canWriteTransferDestination(it) } != true
        if (!needsSelection || authenticatedSession() == null) return null
        return TransferRetryRequest(taskId, upload, task.title, authenticatedSessionGeneration, uiState.value.baseUrl, uiState.value.currentUser!!.id).also { pendingTransferRetry = it }
    }

    internal fun finishTransferRetry(request: TransferRetryRequest, uri: Uri?) {
        if (pendingTransferRetry !== request) return
        pendingTransferRetry = null
        if (uri == null || request.sessionGeneration != authenticatedSessionGeneration ||
            request.baseUrl != uiState.value.baseUrl || request.userId != uiState.value.currentUser?.id) return
        val session = authenticatedSession() ?: return
        val task = uiState.value.transfers.firstOrNull { it.id == request.taskId && it.status == TransferStatus.FAILED } ?: return
        if (!request.upload) {
            updateTransfer(task.id) { it.copy(destinationUri = uri) }
            retryDownloadTransfer(task.id)
            return
        }
        val previous = restoredUploadRun(task.id) ?: return
        if (transferJobs[task.id]?.isActive == true) return
        viewModelScope.launch {
            try {
                if (task.uploadRecovery?.checkpoint?.directRequest != null) {
                    // Regranting the source retains the original attempt and file plan. The snapshot
                    // is checked before its checkpoint can update the stored URI or send bytes.
                    val file = previous.file.copy(uri = uri)
                    val run = recoverableUploadRun(session, task.id, file, task.uploadRecovery)
                    if (!session.isCurrent() || uploadRuns[task.id] !== previous) return@launch
                    uploadRuns[task.id] = run
                    startUploadTransfer(session, task.id, run, null)
                    return@launch
                }
                // A replacement file starts a new attempt only after the old parts are confirmed gone.
                if (previous.transfer.started) {
                    if (!previous.transfer.requestCancel()) return@launch
                    if (!repository.abortUpload(session.baseUrl, session.token, previous.transfer)) {
                        if (session.isCurrent() && uploadRuns[task.id] === previous) finishUpload(task.id, null, null)
                        return@launch
                    }
                }
                if (!session.isCurrent() || uploadRuns[task.id] !== previous) return@launch
                val asset = withContext(Dispatchers.IO) { repository.describeUploadAsset(appContext, uri) }
                if (!session.isCurrent() || uploadRuns[task.id] !== previous) return@launch
                val file = ResolvedLocalUploadFile(uri, asset.fileName, asset.sizeBytes, previous.file.parentId, previous.file.locationLabel)
                updateTransfer(task.id) { it.copy(sourceUri = uri, title = file.name, transferredBytes = 0L,
                    totalBytes = file.sizeBytes, progressPercent = null, cancelPending = false,
                    uploadRecovery = UploadRecovery(file.parentId)) }
                val run = recoverableUploadRun(session, task.id, file)
                uploadRuns[task.id] = run
                startUploadTransfer(session, task.id, run, null)
            } catch (error: Exception) {
                if (session.isCurrent() && uploadRuns[task.id] === previous) {
                    updateTransfer(task.id) { it.copy(errorMessage = error.readableMessage(), canRetryUpload = true,
                        cancelPending = previous.transfer.cancelPending) }
                }
            }
        }
    }

    fun retryTransfer(taskId: Long) {
        val task = uiState.value.transfers.firstOrNull { it.id == taskId } ?: return
        if (task.kind == TransferKind.DOWNLOAD) {
            retryDownloadTransfer(taskId)
            return
        }
        if (!task.canRetryUpload && task.uploadRecovery?.checkpoint?.directStarted == true) {
            emitMessage("上次上传结果尚未确认，请先到原目录核对文件，避免重复上传。")
            return
        }
        val session = authenticatedSession() ?: return
        val run = restoredUploadRun(taskId) ?: return
        if (!run.transfer.cancelPending && !appContext.canReadTransferSource(task.sourceUri)) {
            updateTransfer(taskId) { it.copy(errorMessage = "源文件已不可用，请点重试重新选择文件。") }
            return
        }
        if (task.status == TransferStatus.FAILED && transferJobs[taskId]?.isActive != true) {
            startUploadTransfer(session, taskId, run, null)
        }
    }

    fun updateFileKeyword(value: String) =
        fileWorkspace.updateFileKeyword(value)

    fun updateTrashKeyword(value: String) =
        fileWorkspace.updateTrashKeyword(value)

    fun clearFileSearch() =
        fileWorkspace.clearFileSearch()

    fun clearTrashSearch() =
        fileWorkspace.clearTrashSearch()

    internal fun applyFileFilterSelection(selection: FileFilterSelection) =
        fileWorkspace.applyFileFilterSelection(selection)

    fun applyFileCategory(category: StorageFileCategory?) =
        fileWorkspace.applyFileCategory(category)

    internal fun applyFileSort(isTrashMode: Boolean, mode: FileSortMode) =
        fileWorkspace.applyFileSort(isTrashMode, mode)

    fun applyTrashFilter(filter: StorageNodeFilter) =
        fileWorkspace.applyTrashFilter(filter)

    fun submitFileSearch() =
        fileWorkspace.submitFileSearch()

    fun submitHomeFileSearch(keyword: String) =
        fileWorkspace.submitHomeFileSearch(keyword)

    fun submitTrashSearch() =
        fileWorkspace.submitTrashSearch()

    fun toggleNodeSelection(isTrashMode: Boolean, nodeId: Long) =
        fileWorkspace.toggleNodeSelection(isTrashMode, nodeId)

    fun clearNodeSelection(isTrashMode: Boolean) =
        fileWorkspace.clearNodeSelection(isTrashMode)

    fun selectAllVisibleNodes(isTrashMode: Boolean) =
        fileWorkspace.selectAllVisibleNodes(isTrashMode)

    fun beginSelectedNodeRename() =
        fileWorkspace.beginSelectedNodeRename()

    fun dismissNodeRename() =
        fileWorkspace.dismissNodeRename()

    fun renameSelectedNode(rawName: String) =
        fileWorkspace.renameSelectedNode(rawName)

    fun revealNodeInFiles(node: StorageNode) =
        fileWorkspace.revealNodeInFiles(node)

    fun openFolderFromAssistant(folderId: Long?, folderName: String) =
        fileWorkspace.openFolderFromAssistant(folderId, folderName)

    fun openParentFolderFromAssistant() =
        fileWorkspace.openParentFolderFromAssistant()

    fun loadMoveTargets() =
        fileWorkspace.loadMoveTargets()

    fun closeMoveTargets() =
        fileWorkspace.closeMoveTargets()

    fun createUser(phoneNumber: String, nickname: String, password: String, role: UserRole, quotaGb: String, onSuccess: () -> Unit = {}) =
        adminOperationsCoordinator.createUser(phoneNumber, nickname, password, role, quotaGb, onSuccess)

    fun updateUserQuota(user: User, quotaGb: String, onSuccess: () -> Unit = {}) =
        adminOperationsCoordinator.updateQuota(user, quotaGb, onSuccess)

    fun resetUserPassword(user: User, newPassword: String, onSuccess: () -> Unit = {}) =
        adminOperationsCoordinator.resetPassword(user, newPassword, onSuccess)

    internal fun beginAdminDialog(kind: AdminMutationKind) = adminOperationsCoordinator.openDialog(kind)
    internal fun endAdminDialog(kind: AdminMutationKind, owner: Long) = adminOperationsCoordinator.closeDialog(kind, owner)
    internal fun openAdminDirectory() = adminOperationsCoordinator.openDirectory()
    internal fun closeAdminDirectory(owner: Long) = adminOperationsCoordinator.closeDirectory(owner)

    private fun revokeAdminAccessIfNeeded(user: User) {
        if (!user.isAdmin) adminOperationsCoordinator.revokeAccess()
    }

    fun uploadAvatar(uri: Uri) = profileMutationCoordinator.uploadAvatar(uri)

    fun updateNickname(nickname: String, onSuccess: () -> Unit = {}) =
        profileMutationCoordinator.updateNickname(nickname, onSuccess)

    internal fun beginProfileEditing() = profileMutationCoordinator.openEditor()
    internal fun endProfileEditing(owner: Long) = profileMutationCoordinator.closeEditor(owner)
    internal fun beginAvatarSelection() = profileMutationCoordinator.beginAvatarSelection()
    internal fun finishAvatarSelection(owner: Long, uri: Uri?) = profileMutationCoordinator.finishAvatarSelection(owner, uri)

    fun changePassword(oldPassword: String, newPassword: String, onSuccess: () -> Unit = {}) =
        passwordChangeCoordinator.changePassword(oldPassword, newPassword, onSuccess)

    internal fun beginPasswordEditing() = passwordChangeCoordinator.openEditor()
    internal fun endPasswordEditing(owner: Long) = passwordChangeCoordinator.closeEditor(owner)

    private suspend fun completePasswordChange(session: AuthSession, response: com.alicia.cloudstorage.phone.data.ApiMessageResponse): Boolean {
        if (!session.isCurrent()) return false
        val cleared = clearLocalAuthenticatedState(session.baseUrl, session)
        if (cleared) emitMessage(response.message.ifBlank { "密码修改成功，请重新登录。" })
        return cleared
    }

    fun openNode(node: StorageNode) =
        fileWorkspace.openNode(node)

    fun jumpToCrumb(index: Int) =
        fileWorkspace.jumpToCrumb(index)

    fun createFolder(
        folderName: String,
        onSuccess: () -> Unit = {},
    ) =
        fileWorkspace.createFolder(folderName, onSuccess)

    fun uploadDocument(uri: Uri) {
        uploadDocuments(listOf(uri))
    }

    fun uploadDocuments(uris: List<Uri>) {
        uploadDocumentsToFolder(uris, uiState.value.files.currentFolderId)
    }

    internal fun createFolderThenUploadDocuments(
        uris: List<Uri>,
        parentId: Long?,
        folderName: String,
    ) {
        uploadLocalSelections(
            selections = uris.map { uri -> LocalUploadSelection(uri, LocalUploadSelectionKind.FILE) },
            parentId = parentId,
            createFolderName = folderName,
        )
    }

    internal fun uploadDocumentsToFolder(
        uris: List<Uri>,
        parentId: Long?,
        locationLabelOverride: String? = null,
    ) {
        uploadLocalSelections(
            selections = uris.map { uri -> LocalUploadSelection(uri, LocalUploadSelectionKind.FILE) },
            parentId = parentId,
            locationLabelOverride = locationLabelOverride,
        )
    }

    internal fun uploadDocumentTree(treeUri: Uri, parentId: Long?) {
        uploadLocalSelections(
            selections = listOf(LocalUploadSelection(treeUri, LocalUploadSelectionKind.FOLDER)),
            parentId = parentId,
        )
    }

    internal fun uploadLocalSelections(
        selections: List<LocalUploadSelection>,
        parentId: Long?,
        createFolderName: String? = null,
        locationLabelOverride: String? = null,
        onCompleted: ((OperationOutcome) -> Unit)? = null,
    ) {
        val session = authenticatedSession()
        if (session == null) {
            onCompleted?.invoke(OperationOutcome.failed("登录状态已失效，请重新登录后再上传。"))
            return
        }
        val uniqueSelections = selections.distinctBy { selection -> selection.kind to selection.uri }
        if (uniqueSelections.isEmpty()) {
            onCompleted?.invoke(OperationOutcome.failed("没有可上传的文件。"))
            return
        }
        if (uniqueSelections.count { selection -> selection.kind == LocalUploadSelectionKind.FILE } > MAX_UPLOAD_BATCH_FILES) {
            val message = "单次最多上传 $MAX_UPLOAD_BATCH_FILES 个文件。"
            reportOperationOutcome(OperationOutcome.failed(message), onCompleted)
            return
        }
        val trimmedCreateFolderName = createFolderName?.trim()
        if (createFolderName != null && trimmedCreateFolderName.isNullOrBlank()) {
            val message = "请输入文件夹名称。"
            reportOperationOutcome(OperationOutcome.failed(message), onCompleted)
            return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    files = state.files.copy(
                        isUploading = true,
                        isCreatingFolder = trimmedCreateFolderName != null,
                    ),
                    transferPanelOpen = false,
                    transferPanelTab = TransferPanelTab.UPLOADS,
                )
            }

            val summary = UploadBatchSummary()
            runCatching {
                val directSelections = uniqueSelections
                    .filter { selection -> selection.kind == LocalUploadSelectionKind.FILE }
                val folderPlans = withContext(Dispatchers.IO) {
                    uniqueSelections
                        .filter { selection -> selection.kind == LocalUploadSelectionKind.FOLDER }
                        .map { selection -> localFolderUploadPlanner.build(appContext, selection.uri) }
                }
                val requestedFileCount = directSelections.size + folderPlans.sumOf { plan -> plan.files.size }
                if (requestedFileCount > MAX_UPLOAD_BATCH_FILES) {
                    throw ApiException("单次最多上传 $MAX_UPLOAD_BATCH_FILES 个文件。", 400)
                }

                var targetParentId = parentId
                var uploadLocationLabel = locationLabelOverride
                    ?.takeIf { it.isNotBlank() }
                    ?: resolveUploadLocationLabel(parentId)

                if (trimmedCreateFolderName != null) {
                    val createdFolder = repository.createFolder(
                        baseUrl = session.baseUrl,
                        token = session.token,
                        parentId = parentId,
                        folderName = trimmedCreateFolderName,
                    )
                    targetParentId = createdFolder.id
                    uploadLocationLabel = trimmedCreateFolderName
                    summary.createdFolderCount += 1
                    _uiState.update { state ->
                        state.copy(files = state.files.copy(isCreatingFolder = false))
                    }
                }

                val directFiles = directSelections.map { selection ->
                        val descriptor = runCatching {
                            repository.describeUploadAsset(appContext, selection.uri)
                        }.getOrNull()
                        ResolvedLocalUploadFile(
                            uri = selection.uri,
                            name = descriptor?.fileName ?: selection.uri.lastPathSegment ?: "upload.bin",
                            sizeBytes = descriptor?.sizeBytes,
                            parentId = targetParentId,
                            locationLabel = uploadLocationLabel,
                        )
                    }
                uploadFilesSequentially(session, directFiles, summary)

                folderPlans.forEach { folderPlan ->
                        uploadFolderPlan(
                            session = session,
                            plan = folderPlan,
                            parentId = targetParentId,
                            parentLocationLabel = uploadLocationLabel,
                            summary = summary,
                        )
                }
            }.onFailure { error ->
                if (summary.firstError == null) {
                    summary.firstError = error
                }
            }

            _uiState.update { state ->
                state.copy(
                    files = state.files.copy(
                        isUploading = false,
                        isCreatingFolder = false,
                    ),
                )
            }

            summary.firstError?.let { error ->
                handleError(error, emitUserMessage = false)
            }
            reportOperationOutcome(
                outcome = summary.toOutcome(summary.firstError?.readableMessage()),
                onCompleted = onCompleted,
            )
            if (summary.changedStorage) {
                refreshAfterMutation(refreshFiles = true, refreshTrash = false)
            }
        }
    }

    private suspend fun uploadFolderPlan(
        session: AuthSession,
        plan: LocalFolderUploadPlan,
        parentId: Long?,
        parentLocationLabel: String,
        summary: UploadBatchSummary,
    ) {
        if (summary.totalFiles + plan.files.size > MAX_UPLOAD_BATCH_FILES) {
            throw ApiException("单次最多上传 $MAX_UPLOAD_BATCH_FILES 个文件。", 400)
        }
        summary.totalFiles += plan.files.size
        runCatching {
            val rootFolder = repository.createFolder(
                baseUrl = session.baseUrl,
                token = session.token,
                parentId = parentId,
                folderName = plan.rootName,
            )
            summary.createdFolderCount += 1
            val folderIds = mutableMapOf<List<String>, Long>(emptyList<String>() to rootFolder.id)

            plan.directories
                .sortedWith(compareBy<List<String>> { path -> path.size }.thenBy { path -> path.joinToString("/") })
                .forEach { relativePath ->
                    val directory = repository.createFolder(
                        baseUrl = session.baseUrl,
                        token = session.token,
                        parentId = folderIds[relativePath.dropLast(1)]
                            ?: throw ApiException("无法还原本地文件夹层级。", 400),
                        folderName = relativePath.last(),
                    )
                    folderIds[relativePath] = directory.id
                    summary.createdFolderCount += 1
                }

            val resolvedFiles = plan.files.map { file ->
                ResolvedLocalUploadFile(
                    uri = file.uri,
                    name = file.name,
                    sizeBytes = file.sizeBytes,
                    parentId = folderIds[file.relativeDirectory],
                    locationLabel = listOf(
                        parentLocationLabel,
                        plan.rootName,
                        file.relativeDirectory.joinToString("/"),
                    ).filter { segment -> segment.isNotBlank() }.joinToString("/"),
                )
            }
            uploadFilesSequentially(session, resolvedFiles, summary, countTotal = false)
        }.onFailure { error ->
            if (summary.firstError == null) {
                summary.firstError = error
            }
        }
    }

    private suspend fun uploadFilesSequentially(
        session: AuthSession,
        files: List<ResolvedLocalUploadFile>,
        summary: UploadBatchSummary,
        countTotal: Boolean = true,
    ) {
        if (countTotal) {
            summary.totalFiles += files.size
        }
        val queuedUploads = files.map { file ->
            QueuedLocalUpload(
                file = file,
                taskId = appendTransfer(
                    TransferTask(
                        id = allocateTransferId(),
                        kind = TransferKind.UPLOAD,
                        itemKind = TransferItemKind.FILE,
                        title = file.name,
                        status = TransferStatus.QUEUED,
                        sourceUri = file.uri,
                        totalBytes = file.sizeBytes,
                        locationLabel = file.locationLabel,
                        uploadRecovery = UploadRecovery(file.parentId),
                    ),
                ),
            )
        }

        for (queued in queuedUploads) {
            if (!session.isCurrent()) break
            if (uiState.value.transfers.any { it.id == queued.taskId && it.status == TransferStatus.QUEUED }) {
                val run = recoverableUploadRun(session, queued.taskId, queued.file)
                uploadRuns[queued.taskId] = run
                startUploadTransfer(session, queued.taskId, run, summary).join()
            }
        }
    }

    private fun recoverableUploadRun(session: AuthSession, id: Long, file: ResolvedLocalUploadFile, recovery: UploadRecovery? = null): UploadRun =
        UploadRun(file, MultipartUpload(recovery?.checkpoint) { checkpoint ->
            if (!session.isCurrent()) throw CancellationException("Upload account changed")
            updateTransfer(id) { it.copy(sourceUri = file.uri, uploadRecovery = UploadRecovery(file.parentId, checkpoint)) }
            val task = uiState.value.transfers.firstOrNull { it.id == id }
                ?: throw CancellationException("Upload removed")
            transferHistoryCoordinator.persistDurably(task)
            if (!session.isCurrent()) throw CancellationException("Upload account changed")
        })

    private fun startUploadTransfer(session: AuthSession, taskId: Long, run: UploadRun, summary: UploadBatchSummary?): Job {
        updateTransfer(taskId) { it.copy(status = TransferStatus.PREPARING, errorMessage = null, canRetryUpload = false) }
        val transfer = run.transfer
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val node = if (transfer.cancelPending) null else repository.uploadFile(
                    context = appContext, baseUrl = session.baseUrl, token = session.token,
                    parentId = run.file.parentId, uri = run.file.uri, transfer = transfer,
                    onProgress = { progress -> updateTransferProgress(taskId, progress) },
                )
                if (transfer.cancelPending) transfer.checkCancellation()
                if (uploadRuns[taskId] !== run) return@launch
                finishUpload(taskId, node, summary)
            } catch (error: Exception) {
                if (uploadRuns[taskId] !== run) return@launch
                if (transfer.cancelPending || error is CancellationException) {
                    try {
                        val canceled = !transfer.cancelPending || !transfer.started ||
                            repository.abortUpload(session.baseUrl, session.token, transfer)
                        if (uploadRuns[taskId] !== run) return@launch
                        if (canceled) {
                            updateTransfer(taskId) { it.copy(status = TransferStatus.CANCELED, cancelPending = false) }
                        } else {
                            finishUpload(taskId, null, summary)
                        }
                    } catch (abortError: Exception) {
                        if (uploadRuns[taskId] !== run) return@launch
                        updateTransfer(taskId) { it.copy(status = TransferStatus.FAILED, canRetryUpload = true,
                            errorMessage = "取消尚未完成，请联网后重试。") }
                    }
                } else {
                    if (summary != null && summary.firstError == null) summary.firstError = error
                    updateTransfer(taskId) { it.copy(status = TransferStatus.FAILED,
                        canRetryUpload = transfer.canRetry && (error !is ApiException || error.status != 409),
                        errorMessage = error.readableMessage()) }
                }
            } finally {
                if (uploadRuns[taskId] === run && uiState.value.transfers.none { it.id == taskId && it.canRetryUpload }) {
                    uploadRuns.remove(taskId)
                }
            }
        }
        registerTransferJob(taskId, job)
        job.start()
        return job
    }

    private fun finishUpload(taskId: Long, node: StorageNode?, summary: UploadBatchSummary?) {
        if (summary != null) {
            summary.successCount++
            if (node != null) summary.uploadedNodeIds += node.id
        }
        updateTransfer(taskId) {
            it.copy(
                status = TransferStatus.COMPLETED,
                progressPercent = 100,
                transferredBytes = it.totalBytes ?: it.transferredBytes,
                cancelPending = false,
            )
        }
        if (summary == null) refreshAfterMutation(refreshFiles = true, refreshTrash = false)
    }

    fun moveSelectedNodes(parentId: Long?, onSuccess: () -> Unit = {}) =
        fileWorkspace.moveSelectedNodes(parentId, onSuccess)

    fun moveSelectedNodesToTrash() =
        fileWorkspace.moveSelectedNodesToTrash()

    fun restoreSelectedNodes() =
        fileWorkspace.restoreSelectedNodes()

    fun permanentlyDeleteSelectedNodes() =
        fileWorkspace.permanentlyDeleteSelectedNodes()

    fun moveNodeToTrash(node: StorageNode) =
        fileWorkspace.moveNodeToTrash(node)

    fun restoreNode(node: StorageNode) =
        fileWorkspace.restoreNode(node)

    fun permanentlyDeleteNode(node: StorageNode) =
        fileWorkspace.permanentlyDeleteNode(node)

    fun openShareLinkManagement() = shareManagementCoordinator.open()
    fun closeShareLinkManagement() = shareManagementCoordinator.close()
    fun refreshShareLinks() = shareManagementCoordinator.refresh()
    fun updateShareLinkKeyword(value: String) = shareManagementCoordinator.updateKeyword(value)
    fun searchShareLinks() = shareManagementCoordinator.search()
    fun clearShareLinkSearch() = shareManagementCoordinator.clearSearch()
    fun selectShareLinkFilter(filter: ShareManagementFilter) = shareManagementCoordinator.selectFilter(filter)
    fun copyManagedShareLink(id: Long) = shareManagementCoordinator.copyLink(id)
    fun requestManagedShareRevoke(id: Long) = shareManagementCoordinator.requestRevoke(id)
    fun dismissManagedShareRevoke() = shareManagementCoordinator.dismissRevoke()
    fun confirmManagedShareRevoke() = shareManagementCoordinator.confirmRevoke()

    fun handleIncomingShareUri(uri: Uri?) {
        incomingShareCoordinator.handleIncomingShareUri(uri)
    }

    suspend fun checkClipboardForShareLink() {
        incomingShareCoordinator.checkClipboardForShareLink()
    }

    fun dismissIncomingSharePrompt() {
        incomingShareCoordinator.dismissIncomingSharePrompt()
    }

    fun confirmIncomingSharePrompt() {
        incomingShareCoordinator.confirmIncomingSharePrompt()
    }

    fun closeIncomingShare() {
        incomingShareCoordinator.closeIncomingShare()
    }

    fun toggleIncomingShareFolder(folderId: Long) {
        incomingShareCoordinator.toggleIncomingShareFolder(folderId)
    }

    fun toggleIncomingShareNodeSelection(nodeId: Long) {
        incomingShareCoordinator.toggleIncomingShareNodeSelection(nodeId)
    }

    fun openIncomingShareSaveTargetPicker() {
        incomingShareCoordinator.openIncomingShareSaveTargetPicker()
    }

    fun closeIncomingShareSaveTargetPicker() {
        incomingShareCoordinator.closeIncomingShareSaveTargetPicker()
    }

    fun selectIncomingShareSaveTarget(parentId: Long?) {
        incomingShareCoordinator.selectIncomingShareSaveTarget(parentId)
    }

    fun dismissIncomingShareLoginNotice() {
        incomingShareCoordinator.dismissIncomingShareLoginNotice()
    }

    fun verifyIncomingSharePassword(password: String) {
        incomingShareCoordinator.verifyIncomingSharePassword(password)
    }

    fun saveIncomingShareToDrive() {
        incomingShareCoordinator.saveIncomingShareToDrive()
    }

    fun previewFile(node: StorageNode) = previewCoordinator.previewFile(node)

    fun closePreview() = previewCoordinator.closePreview()

    fun dismissAppUpdate() {
        if (uiState.value.appUpdate?.downloading == true) return
        dismissedUpdateVersionName = uiState.value.appUpdate?.latestVersionName
        _uiState.update { state -> state.copy(appUpdate = null) }
    }

    fun checkForAppUpdateManually() {
        if (uiState.value.versionUpdate.checking) return
        checkForAppUpdate(uiState.value.baseUrl, requestedByUser = true)
    }

    fun openAppUpdateDownload() {
        val appUpdate = uiState.value.appUpdate ?: return
        installAppUpdate(appUpdate.downloadUrl, dismissPromptAfterInstallIntent = true)
    }

    fun openVersionUpdateDownload() {
        val update = uiState.value.versionUpdate
        if (update.downloading) return
        if (!update.updateAvailable) {
            checkForAppUpdateManually()
            return
        }
        val downloadUrl = update.downloadUrl ?: return
        installAppUpdate(downloadUrl, dismissPromptAfterInstallIntent = false)
    }

    private fun installAppUpdate(downloadUrl: String, dismissPromptAfterInstallIntent: Boolean) {
        if (appUpdateDownloadJob?.isActive == true) return
        val owner = appUpdateOwner()
        val previousDownload = appUpdateDownloadJob

        appUpdateDownloadJob = viewModelScope.launch {
            previousDownload?.join()
            setAppUpdateDownloadState(owner, downloadUrl, downloading = true, progress = 0)
            runCatching {
                val apkFile = downloadAppUpdateApk(downloadUrl) { progress ->
                    setAppUpdateDownloadState(owner, downloadUrl, downloading = true, progress = progress)
                }
                currentCoroutineContext().ensureActive()
                if (owner != appUpdateOwner()) {
                    apkFile.delete()
                    return@launch
                }
                launchAppUpdateInstaller(apkFile)
            }.onSuccess {
                if (owner != appUpdateOwner()) return@onSuccess
                setAppUpdateDownloadState(owner, downloadUrl, downloading = false, progress = null)
                if (dismissPromptAfterInstallIntent) {
                    dismissedUpdateVersionName = uiState.value.appUpdate?.latestVersionName
                    _uiState.update { state -> state.copy(appUpdate = null) }
                }
                emitMessage("安装包已下载，请按系统提示完成安装。")
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                if (owner != appUpdateOwner()) return@onFailure
                setAppUpdateDownloadState(owner, downloadUrl, downloading = false, progress = null)
                emitMessage(error.readableMessage())
            }
        }
    }

    private fun appUpdateOwner() = Triple(appUpdateGeneration, uiState.value.baseUrl, uiState.value.authToken)

    private fun invalidateAppUpdate() {
        appUpdateGeneration += 1L
        appUpdateCheckJob?.cancel()
        appUpdateDownloadJob?.cancel()
        appUpdateConnection?.disconnect()
        _uiState.update { state ->
            state.copy(
                appUpdate = null,
                versionUpdate = state.versionUpdate.copy(checking = false, downloading = false, downloadProgress = null),
            )
        }
    }

    private fun setAppUpdateDownloadState(
        owner: Triple<Long, String, String?>,
        downloadUrl: String,
        downloading: Boolean,
        progress: Int?,
    ) {
        _uiState.update { state ->
            // The progress callback runs on IO; recheck ownership inside the state update.
            if (owner != Triple(appUpdateGeneration, state.baseUrl, state.authToken)) return@update state
            state.copy(
                appUpdate = state.appUpdate?.let { update ->
                    if (update.downloadUrl == downloadUrl) {
                        update.copy(downloading = downloading, downloadProgress = progress)
                    } else {
                        update
                    }
                },
                versionUpdate = state.versionUpdate.copy(
                    downloading = downloading,
                    downloadProgress = progress,
                ),
            )
        }
    }

    private suspend fun downloadAppUpdateApk(
        downloadUrl: String,
        onProgress: (Int?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updateDir = File(appContext.cacheDir, "app-updates").apply {
            mkdirs()
            listFiles()?.forEach { file -> file.delete() }
        }
        val tempFile = File.createTempFile("alicia-update-", ".apk.part", updateDir)
        val apkFile = File(updateDir, tempFile.name.removeSuffix(".part"))
        val connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.android.package-archive,*/*")
        }

        var completed = false
        try {
            appUpdateConnection = connection
            currentCoroutineContext().ensureActive()
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw ApiException("下载安装包失败（HTTP $responseCode）。", responseCode)
            }

            val totalBytes = connection.contentLengthLong.takeIf { it > 0L }
            onProgress(totalBytes?.let { 0 })
            BufferedInputStream(connection.inputStream).use { input ->
                BufferedOutputStream(tempFile.outputStream()).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copiedBytes = 0L
                    var lastProgress = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copiedBytes += read
                        if (totalBytes != null) {
                            val nextProgress = ((copiedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                            if (nextProgress != lastProgress) {
                                lastProgress = nextProgress
                                onProgress(nextProgress)
                            }
                        } else if (lastProgress != 0) {
                            lastProgress = 0
                            onProgress(null)
                        }
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            if (!tempFile.renameTo(apkFile)) {
                tempFile.copyTo(apkFile, overwrite = true)
                tempFile.delete()
            }
            if (apkFile.length() <= 0L) {
                apkFile.delete()
                throw ApiException("安装包下载为空，请稍后重试。", 502)
            }
            onProgress(100)
            completed = true
            apkFile
        } finally {
            connection.disconnect()
            if (appUpdateConnection === connection) appUpdateConnection = null
            tempFile.delete()
            if (!completed) apkFile.delete()
        }
    }

    private fun launchAppUpdateInstaller(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { appContext.startActivity(settingsIntent) }
            throw ApiException("请允许 Alicia 安装应用更新后，再点击立即更新。", 403)
        }

        val apkUri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val installers = appContext.packageManager.queryIntentActivities(
            installIntent,
            PackageManager.MATCH_DEFAULT_ONLY,
        )
        if (installers.isEmpty()) {
            throw ApiException("未找到可用的系统安装器。", 404)
        }
        appContext.startActivity(installIntent)
    }

    fun downloadFileToUri(node: StorageNode, destinationUri: Uri) {
        val session = authenticatedSession() ?: return
        val taskId = appendTransfer(
            TransferTask(
                id = allocateTransferId(),
                kind = TransferKind.DOWNLOAD,
                itemKind = TransferItemKind.FILE,
                title = node.name,
                status = TransferStatus.PREPARING,
                sourceNodeIds = listOf(node.id),
                destinationUri = destinationUri,
                totalBytes = node.size.takeIf { it > 0L },
                locationLabel = resolveDestinationLabel(destinationUri, node.name),
            ),
        )

        _uiState.update { state ->
            state.copy(
                transferPanelOpen = false,
                transferPanelTab = TransferPanelTab.DOWNLOADS,
                files = state.files.copy(actionNodeId = node.id),
            )
        }

        val taskJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(actionNodeId = node.id))
            }

            runCatching {
                repository.saveDownloadedFileToUriViaSignedUrl(
                    context = appContext,
                    baseUrl = session.baseUrl,
                    token = session.token,
                    fileId = node.id,
                    destinationUri = destinationUri,
                    onProgress = { progress ->
                        updateTransferProgress(taskId, progress)
                    },
                )
            }.onSuccess { fileName ->
                _uiState.update { state ->
                    state.copy(files = state.files.copy(actionNodeId = null))
                }
                updateTransfer(taskId) { task ->
                    task.copy(
                        status = TransferStatus.COMPLETED,
                        title = fileName,
                        transferredBytes = task.totalBytes ?: task.transferredBytes,
                        progressPercent = 100,
                        errorMessage = null,
                    )
                }
                emitMessage("已保存：$fileName")
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(files = state.files.copy(actionNodeId = null))
                }
                if (error is CancellationException) {
                    updateTransfer(taskId) { task ->
                        task.copy(status = TransferStatus.CANCELED)
                    }
                } else {
                    updateTransfer(taskId) { task ->
                        task.copy(
                            status = TransferStatus.FAILED,
                            errorMessage = error.readableMessage(),
                        )
                    }
                    handleError(error)
                }
            }
        }
        registerTransferJob(taskId, taskJob)
    }

    fun downloadArchiveToUri(nodeIds: List<Long>, destinationUri: Uri) {
        val session = authenticatedSession() ?: return
        val selection = validateArchiveNodeIds(nodeIds)

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要下载的项目。")
            return
        }
        val uniqueNodeIds = selection.nodeIds

        val taskTitle = resolveArchiveTransferTitle(uniqueNodeIds)
        val taskId = appendTransfer(
            TransferTask(
                id = allocateTransferId(),
                kind = TransferKind.DOWNLOAD,
                itemKind = TransferItemKind.ARCHIVE,
                title = taskTitle,
                status = TransferStatus.PREPARING,
                sourceNodeIds = uniqueNodeIds,
                destinationUri = destinationUri,
                locationLabel = resolveDestinationLabel(destinationUri, taskTitle),
            ),
        )

        _uiState.update { state ->
            state.copy(
                transferPanelOpen = false,
                transferPanelTab = TransferPanelTab.DOWNLOADS,
                files = state.files.copy(
                    isBatchActing = true,
                    actionNodeId = uniqueNodeIds.singleOrNull(),
                ),
            )
        }

        val taskJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    files = state.files.copy(
                        isBatchActing = true,
                        actionNodeId = uniqueNodeIds.singleOrNull(),
                    ),
                )
            }

            runCatching {
                repository.saveArchiveToUri(
                    context = appContext,
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = uniqueNodeIds,
                    destinationUri = destinationUri,
                    onProgress = { progress ->
                        updateTransferProgress(taskId, progress)
                    },
                )
            }.onSuccess { fileName ->
                _uiState.update { state ->
                    state.copy(
                        files = state.files.copy(
                            isBatchActing = false,
                            actionNodeId = null,
                            selectedNodeIds = emptySet(),
                        ),
                    )
                }
                updateTransfer(taskId) { task ->
                    task.copy(
                        status = TransferStatus.COMPLETED,
                        title = fileName,
                        progressPercent = 100,
                        errorMessage = null,
                    )
                }
                emitMessage("已保存：$fileName")
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(
                        files = state.files.copy(
                            isBatchActing = false,
                            actionNodeId = null,
                        ),
                    )
                }
                if (error is CancellationException) {
                    updateTransfer(taskId) { task ->
                        task.copy(status = TransferStatus.CANCELED)
                    }
                } else {
                    updateTransfer(taskId) { task ->
                        task.copy(
                            status = TransferStatus.FAILED,
                            errorMessage = error.readableMessage(),
                        )
                    }
                    handleError(error)
                }
            }
        }
        registerTransferJob(taskId, taskJob)
    }

    fun retryDownloadTransfer(taskId: Long) {
        val task = uiState.value.transfers.firstOrNull { it.id == taskId } ?: return

        if (task.kind != TransferKind.DOWNLOAD || task.status != TransferStatus.FAILED) {
            return
        }

        if (transferJobs[taskId]?.isActive == true) {
            emitMessage("该任务正在传输中。")
            return
        }

        val destinationUri = task.destinationUri
        val sourceNodeIds = task.sourceNodeIds.filter { it > 0L }.distinct()
        if (destinationUri == null || sourceNodeIds.isEmpty()) {
            emitMessage("无法重新下载，请从文件列表重新选择保存位置。")
            return
        }
        if (!appContext.canWriteTransferDestination(destinationUri)) {
            updateTransfer(taskId) { current ->
                current.copy(
                    status = TransferStatus.FAILED,
                    errorMessage = "原保存位置的写入权限已失效，请重新选择保存位置。",
                )
            }
            emitMessage("原保存位置已不可用，请从文件列表重新选择保存位置。")
            return
        }

        if (task.itemKind == TransferItemKind.FILE && sourceNodeIds.size != 1) {
            emitMessage("无法重新下载，请从文件列表重新选择文件。")
            return
        }
        if (task.itemKind == TransferItemKind.ARCHIVE) {
            val archiveSelection = validateArchiveNodeIds(sourceNodeIds)
            if (!archiveSelection.isValid) {
                val message = archiveSelection.errorMessage ?: "无法重新下载，请从文件列表重新选择保存位置。"
                updateTransfer(taskId) { current ->
                    current.copy(
                        status = TransferStatus.FAILED,
                        errorMessage = message,
                    )
                }
                emitMessage(message)
                return
            }
        }

        val session = authenticatedSession()
        if (session == null) {
            updateTransfer(taskId) { current ->
                current.copy(
                    status = TransferStatus.FAILED,
                    errorMessage = "登录状态不可用，请重新登录后再试。",
                )
            }
            emitMessage("登录状态不可用，请重新登录后再试。")
            return
        }

        updateTransfer(taskId) { current ->
            current.copy(
                status = TransferStatus.PREPARING,
                transferredBytes = 0L,
                progressPercent = null,
                errorMessage = null,
            )
        }

        _uiState.update { state ->
            state.copy(
                transferPanelOpen = false,
                transferPanelTab = TransferPanelTab.DOWNLOADS,
                files = state.files.copy(
                    isBatchActing = task.itemKind == TransferItemKind.ARCHIVE,
                    actionNodeId = sourceNodeIds.singleOrNull(),
                ),
            )
        }

        val taskJob = viewModelScope.launch {
            runCatching {
                if (task.itemKind == TransferItemKind.FILE) {
                    repository.saveDownloadedFileToUriViaSignedUrl(
                        context = appContext,
                        baseUrl = session.baseUrl,
                        token = session.token,
                        fileId = sourceNodeIds.first(),
                        destinationUri = destinationUri,
                        onProgress = { progress ->
                            updateTransferProgress(taskId, progress)
                        },
                    )
                } else {
                    repository.saveArchiveToUri(
                        context = appContext,
                        baseUrl = session.baseUrl,
                        token = session.token,
                        nodeIds = sourceNodeIds,
                        destinationUri = destinationUri,
                        onProgress = { progress ->
                            updateTransferProgress(taskId, progress)
                        },
                    )
                }
            }.onSuccess { fileName ->
                _uiState.update { state ->
                    state.copy(
                        files = state.files.copy(
                            isBatchActing = false,
                            actionNodeId = null,
                        ),
                    )
                }
                updateTransfer(taskId) { current ->
                    current.copy(
                        status = TransferStatus.COMPLETED,
                        title = fileName,
                        transferredBytes = current.totalBytes ?: current.transferredBytes,
                        progressPercent = 100,
                        errorMessage = null,
                    )
                }
                emitMessage("已保存：$fileName")
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(
                        files = state.files.copy(
                            isBatchActing = false,
                            actionNodeId = null,
                        ),
                    )
                }
                if (error is CancellationException) {
                    updateTransfer(taskId) { current ->
                        current.copy(status = TransferStatus.CANCELED)
                    }
                } else {
                    updateTransfer(taskId) { current ->
                        current.copy(
                            status = TransferStatus.FAILED,
                            errorMessage = error.readableMessage(),
                        )
                    }
                    handleError(error)
                }
            }
        }
        registerTransferJob(taskId, taskJob)
    }

    fun logout() {
        val session = authenticatedSession()
        val baseUrl = session?.baseUrl ?: uiState.value.baseUrl
        viewModelScope.launch {
            if (session != null) {
                try {
                    repository.logout(session.baseUrl, session.token, session.refreshToken)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    // Local sign-out remains available if the identity service cannot be reached.
                }
            }
            if (clearLocalAuthenticatedState(baseUrl, session)) emitMessage("你已退出登录。")
        }
    }

    private fun expireCurrentSession(emitUserMessage: Boolean) {
        val session = authenticatedSession()
        val baseUrl = uiState.value.baseUrl
        viewModelScope.launch {
            clearExpiredSession(baseUrl, if (emitUserMessage) MOBILE_SESSION_EXPIRED_MESSAGE else null, session)
        }
    }

    private suspend fun clearExpiredSession(baseUrl: String, message: String?, session: AuthSession? = authenticatedSession()) {
        if (clearLocalAuthenticatedState(baseUrl, session) && !message.isNullOrBlank()) emitMessage(message)
    }

    private suspend fun clearLocalAuthenticatedState(baseUrl: String, session: AuthSession? = authenticatedSession()): Boolean {
        if (session != null && !session.isCurrent()) return false
        val previous = uiState.value
        if (session == null && !previous.authToken.isNullOrBlank()) return false
        invalidateAppUpdate()
        cancelAllTransferJobs()
        // Detach the owned history immediately; any disk work may finish after the login UI is shown.
        val historyCleanup = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            transferHistoryCoordinator.clearActive()
        }
        nextTransferId = 1L
        cancelManualRefreshLoading()
        cancelCurrentUserSync()
        cancelExplorerRefreshes()
        incomingShareCoordinator.invalidate()
        fileWorkspace.invalidateCache()
        invalidatePreviewRequest()
        val generation = authenticatedSessionGeneration
        // Clear the owned UI before suspending; a later login owns its own persistence and UI.
        _uiState.value = AppUiState(
            isBooting = false, baseUrl = baseUrl,
            isSubmittingLogin = previous.isSubmittingLogin,
            isSubmittingRegistration = previous.isSubmittingRegistration,
        )
        fun stillOwner(): Boolean = authenticatedSessionGeneration == generation &&
            uiState.value.authToken.isNullOrBlank() && !uiState.value.isSubmittingLogin && !uiState.value.isSubmittingRegistration
        val cleared = sessionStore.clearTokenIfMatches(session?.baseUrl ?: previous.baseUrl, session?.token, baseUrl, ::stillOwner)
        historyCleanup.join()
        return cleared && stillOwner()
    }

    private fun restoreSession() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                File(appContext.cacheDir, "app-updates").listFiles()
                    ?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
                repository.cleanInterruptedUploadSnapshots(appContext)
            }
            val session = sessionStore.sessionFlow(defaultBaseUrl).first()
            _uiState.update { state -> state.copy(baseUrl = session.baseUrl) }

            if (session.token.isNullOrBlank()) {
                nextTransferId = 1L
                awaitMinimumBootSplashDuration()
                _uiState.update { state -> state.copy(isBooting = false) }
                checkForAppUpdate(session.baseUrl)
                return@launch
            }
            if (session.refreshToken.isNullOrBlank()) {
                awaitMinimumBootSplashDuration()
                clearExpiredSession(session.baseUrl, MOBILE_SESSION_INCOMPLETE_MESSAGE)
                checkForAppUpdate(session.baseUrl)
                return@launch
            }

            runCatching {
                val refreshedSession = repository.refreshToken(session.baseUrl, session.token, session.refreshToken)
                sessionStore.saveSession(refreshedSession.token, refreshedSession.refreshToken, session.baseUrl)
                refreshedSession
            }.onSuccess { refreshedSession ->
                val restoredTransfers = activateTransferHistory(session.baseUrl, refreshedSession.user.id)
                awaitMinimumBootSplashDuration()
                fileWorkspace.invalidateCache()
                invalidatePreviewRequest()
                authenticatedSessionGeneration += 1L
                fileWorkspace.clearMutations()
                shareManagementCoordinator.invalidate()
                profileMutationCoordinator.invalidate()
                passwordChangeCoordinator.invalidate()
                adminOperationsCoordinator.invalidate()
                _uiState.update { state ->
                    state.copy(
                        isBooting = false,
                        authToken = refreshedSession.token,
                        refreshToken = refreshedSession.refreshToken,
                        currentUser = refreshedSession.user,
                        baseUrl = session.baseUrl,
                        transfers = restoredTransfers,
                    )
                }
                refreshAll(syncUser = false)
                checkForAppUpdate(session.baseUrl)
                refreshIncomingShareDetailIfReady()
            }.onFailure { error ->
                awaitMinimumBootSplashDuration()
                clearExpiredSession(session.baseUrl, error.readableMessage())
                checkForAppUpdate(session.baseUrl)
            }
        }
    }

    private suspend fun awaitMinimumBootSplashDuration() {
        val elapsedMillis = SystemClock.elapsedRealtime() - bootStartedAtMillis
        val remainingMillis = MIN_BOOT_SPLASH_MILLIS - elapsedMillis
        if (remainingMillis > 0L) {
            delay(remainingMillis)
        }
    }

    private fun refreshAll(syncUser: Boolean) {
        if (syncUser) {
            syncCurrentUser()
        }
        refreshHome(forceLoading = false)
        refreshFiles(forceLoading = false)
        refreshTrash(forceLoading = false)
        refreshTeam(forceLoading = false)
    }

    private fun refreshAfterMutation(refreshFiles: Boolean, refreshTrash: Boolean) {
        fileWorkspace.invalidateCache()
        syncCurrentUser()
        refreshHome(forceLoading = false)
        if (refreshFiles) {
            refreshFiles(forceLoading = true)
        }
        if (refreshTrash) {
            refreshTrash(forceLoading = true)
        }
        refreshTeam(forceLoading = false)
    }

    private fun refreshHomeIfNeeded() {
        if (uiState.value.home.overview == null && !uiState.value.home.loading) {
            refreshHome(forceLoading = true)
        }
    }

    private fun refreshFilesIfNeeded() =
        fileWorkspace.refreshFilesIfNeeded()

    private fun refreshTrashIfNeeded() =
        fileWorkspace.refreshTrashIfNeeded()

    private fun refreshTeamIfNeeded() {
        val currentUser = uiState.value.currentUser ?: return
        if (!currentUser.isAdmin || uiState.value.team.loading) {
            return
        }

        if (uiState.value.team.users.isEmpty()) {
            refreshTeam(forceLoading = true)
        }
    }

    private fun syncCurrentUser() {
        if (profileMutationCoordinator.isWriting) return
        val session = authenticatedSession() ?: return
        val generation = ++currentUserSyncGeneration
        val startedAtMillis = SystemClock.elapsedRealtime()

        currentUserSyncJob?.cancel()
        _uiState.update { state -> state.copy(isRefreshingUser = true) }
        currentUserSyncJob = viewModelScope.launch {
            try {
                val currentUser = repository.fetchCurrentUser(session.baseUrl, session.token)
                if (generation == currentUserSyncGeneration && session.isCurrent()) {
                    revokeAdminAccessIfNeeded(currentUser)
                    _uiState.update { state -> state.copy(currentUser = currentUser) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (generation == currentUserSyncGeneration && session.isCurrent()) {
                    handleError(error, emitUserMessage = false)
                }
            } finally {
                if (generation == currentUserSyncGeneration && session.isCurrent()) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAtMillis
                    delay((MIN_GLOBAL_LOADING_MILLIS - elapsed).coerceAtLeast(0L))
                    if (generation == currentUserSyncGeneration && session.isCurrent()) {
                        _uiState.update { state -> state.copy(isRefreshingUser = false) }
                    }
                }
            }
        }
    }

    private fun keepManualRefreshLoadingVisible() {
        val generation = ++manualRefreshGeneration
        manualRefreshJob?.cancel()
        _uiState.update { state -> state.copy(isManualRefreshing = true) }
        manualRefreshJob = viewModelScope.launch {
            delay(MIN_GLOBAL_LOADING_MILLIS)
            if (generation == manualRefreshGeneration) {
                _uiState.update { state -> state.copy(isManualRefreshing = false) }
            }
        }
    }

    private fun cancelManualRefreshLoading() {
        manualRefreshGeneration += 1L
        manualRefreshJob?.cancel()
        manualRefreshJob = null
    }

    private fun cancelCurrentUserSync() {
        currentUserSyncGeneration += 1L
        currentUserSyncJob?.cancel()
        currentUserSyncJob = null
    }

    private fun cancelHomeRefresh() {
        homeRefreshGeneration += 1L
        homeRefreshJob?.cancel()
        homeRefreshJob = null
    }

    private fun cancelExplorerRefreshes() {
        authenticatedSessionGeneration += 1L
        fileWorkspace.invalidate()
        shareManagementCoordinator.invalidate()
        profileMutationCoordinator.invalidate()
        passwordChangeCoordinator.invalidate()
        adminOperationsCoordinator.invalidate()
        cancelHomeRefresh()
    }

    private fun refreshHome(forceLoading: Boolean) {
        val session = authenticatedSession() ?: return

        cancelHomeRefresh()
        val generation = homeRefreshGeneration
        fun isCurrent() = generation == homeRefreshGeneration && session.isCurrent()
        homeRefreshJob = viewModelScope.launch {
            if (forceLoading) {
                _uiState.update { state ->
                    state.copy(home = state.home.copy(loading = true, error = null))
                }
            }

            try {
                val overview = repository.fetchDriveOverview(session.baseUrl, session.token)
                val history = repository.fetchUsageHistory(session.baseUrl, session.token)
                val recentNodes = repository.fetchStorageNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    parentId = null,
                    keyword = "",
                    filter = StorageNodeFilter.FILE,
                    size = 4,
                    sortBy = "createdAt",
                    sortDirection = "desc",
                    recursive = true,
                ).items
                if (!isCurrent()) return@launch
                _uiState.update { state ->
                    state.copy(
                        home = state.home.copy(
                            loading = false,
                            error = null,
                            overview = overview,
                            usageHistory = history,
                            recentNodes = recentNodes,
                        ),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                _uiState.update { state ->
                    state.copy(home = state.home.copy(loading = false, error = error.readableMessage()))
                }
                handleError(error, emitUserMessage = false)
            } finally {
                if (generation == homeRefreshGeneration) homeRefreshJob = null
            }
        }
    }

    fun loadMoreFiles() =
        fileWorkspace.loadMoreFiles()

    private fun refreshFiles(forceLoading: Boolean, pageNumber: Int = 1) =
        fileWorkspace.refreshFiles(forceLoading, pageNumber)

    fun loadMoreTrash() =
        fileWorkspace.loadMoreTrash()

    private fun refreshTrash(forceLoading: Boolean, pageNumber: Int = 1) =
        fileWorkspace.refreshTrash(forceLoading, pageNumber)

    private fun refreshTeam(forceLoading: Boolean) = adminOperationsCoordinator.refresh(forceLoading)

    private fun invalidatePreviewRequest() = previewCoordinator.invalidatePreviewRequest()

    private fun invalidateShareTargetRequest() = incomingShareCoordinator.invalidateShareTargetRequest()

    private fun openShareFromSearchInput(input: String): Boolean =
        incomingShareCoordinator.openShareFromSearchInput(input)

    private fun refreshIncomingShareDetailIfReady() = incomingShareCoordinator.refreshIncomingShareDetailIfReady()

    private fun allocateTransferId(): Long {
        val tasks = uiState.value.transfers
        val allocatedId = nextTransferId.takeIf { candidate ->
            candidate > 0L && tasks.none { task -> task.id == candidate }
        } ?: tasks.nextTransferId()
        nextTransferId = if (allocatedId == Long.MAX_VALUE) 1L else allocatedId + 1L
        return allocatedId
    }

    private fun appendTransfer(task: TransferTask): Long {
        _uiState.update { state ->
            state.copy(
                transfers = (listOf(task) + state.transfers).take(MAX_TRANSFER_HISTORY),
            )
        }
        val retainedIds = uiState.value.transfers.mapTo(HashSet(), TransferTask::id)
        uploadRuns.keys.removeAll { it !in retainedIds && transferJobs[it]?.isActive != true }
        transferHistoryCoordinator.persist(task, immediate = true)
        return task.id
    }

    private fun updateTransfer(
        taskId: Long,
        transform: (TransferTask) -> TransferTask,
    ) {
        _uiState.update { state ->
            state.copy(
                transfers = state.transfers.map { task ->
                    if (task.id != taskId) return@map task
                    val next = transform(task)
                    if (next.status.isTerminalTransferStatus()) {
                        next.copy(paused = false, bytesPerSecond = null,
                            uploadRecovery = next.uploadRecovery.takeUnless { next.status == TransferStatus.COMPLETED || next.status == TransferStatus.CANCELED },
                            canRetryUpload = next.canRetryUpload && next.status == TransferStatus.FAILED)
                    } else {
                        next
                    }
                },
            )
        }
        val updatedTask = uiState.value.transfers.firstOrNull { task -> task.id == taskId }
        if (updatedTask != null) {
            if (updatedTask.status.isTerminalTransferStatus()) {
                transferPauseGates.remove(taskId)?.value = true
                transferSpeedSamples.remove(taskId)
            }
            transferHistoryCoordinator.persist(
                task = updatedTask,
                immediate = updatedTask.status.isTerminalTransferStatus(),
            )
        }
    }

    private fun updateTransferProgress(taskId: Long, progress: TransferProgress) {
        val job = transferJobs[taskId]
        if (job?.isCancelled == true) {
            throw CancellationException()
        }
        transferPauseGates[taskId]?.let { gate ->
            if (!gate.value && job != null) {
                // These callbacks execute on the upload worker or the download IO dispatcher.
                runBlocking(job) { gate.first { it } }
            }
        }

        val now = SystemClock.elapsedRealtime()
        val rate = transferSpeedSamples.compute(taskId) { _, previous ->
            val bytes = progress.transferredBytes
            when {
                previous == null || bytes < previous.bytes -> TransferSpeedSample(now, bytes)
                now - previous.timeMillis >= 500L -> {
                    val bytesPerSecond = ((bytes - previous.bytes) * 1000.0 / (now - previous.timeMillis)).roundToLong()
                    TransferSpeedSample(now, bytes, bytesPerSecond)
                }
                else -> previous
            }
        }?.rate

        updateTransfer(taskId) { task ->
            if (
                task.status == TransferStatus.COMPLETED ||
                task.status == TransferStatus.FAILED ||
                task.status == TransferStatus.CANCELED
            ) {
                return@updateTransfer task
            }

            val totalBytes = progress.totalBytes ?: task.totalBytes
            val progressPercent = totalBytes
                ?.takeIf { it > 0L }
                ?.let { total ->
                    ((progress.transferredBytes.toDouble() / total.toDouble()) * 100)
                        .roundToLong()
                        .toInt()
                        .coerceIn(0, 99)
                }

            task.copy(
                status = TransferStatus.RUNNING,
                transferredBytes = progress.transferredBytes,
                totalBytes = totalBytes,
                progressPercent = progressPercent,
                bytesPerSecond = rate.takeUnless { task.paused },
                errorMessage = null,
            )
        }
    }

    private suspend fun activateTransferHistory(baseUrl: String, userId: Long): List<TransferTask> {
        val restoredTasks = transferHistoryCoordinator.activate(baseUrl, userId)
        nextTransferId = restoredTasks.nextTransferId()
        return restoredTasks
    }

    private fun resolveDestinationLabel(uri: Uri, fallbackName: String): String {
        val displayName = runCatching {
            appContext.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0) cursor.getString(nameIndex) else null
                    } else {
                        null
                    }
                }
        }.getOrNull()

        return displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: fallbackName
    }

    private fun resolveUploadLocationLabel(parentId: Long?): String {
        if (parentId == null) {
            return "根目录"
        }

        return uiState.value.files.breadcrumbs
            .lastOrNull { it.id == parentId }
            ?.label
            ?: "当前目录"
    }

    private fun resolveArchiveTransferTitle(nodeIds: List<Long>): String {
        if (nodeIds.size != 1) {
            return "选中 ${nodeIds.size} 项.zip"
        }

        val node = uiState.value.files.items.firstOrNull { it.id == nodeIds.first() }
        val name = node?.name?.trim().orEmpty().ifBlank { "AliciaCloud" }
        val baseName = name.removeSuffix(".zip").ifBlank { "AliciaCloud" }
        return "$baseName.zip"
    }

    private fun authenticatedSession(): AuthSession? {
        val state = uiState.value
        val token = state.authToken ?: return null
        return AuthSession(token = token, refreshToken = state.refreshToken, baseUrl = state.baseUrl, generation = authenticatedSessionGeneration)
    }

    private fun AuthSession.isCurrent(): Boolean {
        val state = uiState.value
        return state.authToken == token && state.baseUrl == baseUrl && generation == authenticatedSessionGeneration
    }

    private fun normalizeBaseUrl(value: String): String {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) { "请输入后端地址。" }

        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }

        return withScheme.removeSuffix("/")
    }

    private fun resolveFolderBreadcrumbs(
        folders: List<StorageNode>,
        targetFolderId: Long?,
        fallbackLabel: String = "目标目录",
    ): List<FolderCrumb> =
        fileWorkspace.resolveFolderBreadcrumbs(folders, targetFolderId, fallbackLabel)

    private fun parseQuotaGbToBytes(value: String): Long? {
        val quotaGb = value.trim().toDoubleOrNull()
        if (quotaGb == null || !quotaGb.isFinite() || quotaGb <= 0) {
            emitMessage("请输入大于 0 的 GB 额度，例如 50。")
            return null
        }

        return (quotaGb * BYTES_PER_GIB.toDouble()).roundToLong()
    }

    private fun checkForAppUpdate(baseUrl: String, requestedByUser: Boolean = false) {
        val currentVersionName = resolveInstalledVersionName()
        if (!BuildConfig.APP_UPDATE_ENABLED) {
            _uiState.update { state ->
                state.copy(
                    appUpdate = if (requestedByUser) state.appUpdate else null,
                    versionUpdate = state.versionUpdate.copy(
                        currentVersionName = currentVersionName,
                        checking = false,
                        updateAvailable = false,
                        downloadUrl = null,
                    ),
                )
            }
            if (requestedByUser) {
                emitMessage("当前版本未启用在线更新。")
            }
            return
        }

        if (requestedByUser) {
            _uiState.update { state ->
                state.copy(
                    versionUpdate = state.versionUpdate.copy(
                        currentVersionName = currentVersionName,
                        checking = true,
                    ),
                )
            }
        }

        appUpdateCheckJob?.cancel()
        val owner = appUpdateOwner()
        appUpdateCheckJob = viewModelScope.launch {
            runCatching {
                repository.fetchLatestAppVersion(baseUrl)
            }.onSuccess { versionInfo ->
                if (owner != appUpdateOwner()) return@onSuccess
                val latestVersionName = versionInfo.versionName?.trim().orEmpty()
                val releaseNotes = versionInfo.releaseNotes?.trim().orEmpty()
                val downloadUrl = AppUpdatePolicy.resolveDownloadUrl(baseUrl, versionInfo.downloadUrl)
                val newerVersionAvailable = versionInfo.available &&
                    latestVersionName.isNotBlank() &&
                    compareVersionNames(currentVersionName, latestVersionName) < 0
                val updateAvailable = newerVersionAvailable && downloadUrl != null

                _uiState.update { state ->
                    state.copy(
                        appUpdate = when {
                            requestedByUser -> state.appUpdate
                            !updateAvailable || dismissedUpdateVersionName == latestVersionName -> null
                            else -> AppUpdateState(
                                currentVersionName = currentVersionName,
                                latestVersionName = latestVersionName,
                                releaseNotes = releaseNotes,
                                downloadUrl = requireNotNull(downloadUrl),
                            )
                        },
                        versionUpdate = VersionUpdateUiState(
                            currentVersionName = currentVersionName,
                            latestVersionName = latestVersionName.ifBlank { null },
                            releaseNotes = releaseNotes,
                            downloadUrl = downloadUrl,
                            checking = false,
                            updateAvailable = updateAvailable,
                        ),
                    )
                }

                if (requestedByUser) {
                    when {
                        newerVersionAvailable && downloadUrl == null -> emitMessage("更新地址无效，请联系管理员。")
                        updateAvailable -> emitMessage("发现新版本 $latestVersionName。")
                        else -> emitMessage("当前已是最新版本。")
                    }
                }
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                if (owner != appUpdateOwner()) return@onFailure
                _uiState.update { state ->
                    state.copy(
                        versionUpdate = state.versionUpdate.copy(checking = false),
                    )
                }
                if (requestedByUser) {
                    emitMessage(error.message ?: "检查更新失败，请稍后再试。")
                }
            }
        }
    }

    private fun resolveInstalledVersionName(): String =
        BuildConfig.VERSION_NAME
            .trim()
            .ifBlank { "0.0.0" }

    private fun compareVersionNames(currentVersionName: String, latestVersionName: String): Int {
        val currentTokens = tokenizeVersionName(currentVersionName)
        val latestTokens = tokenizeVersionName(latestVersionName)
        val maxTokenCount = maxOf(currentTokens.size, latestTokens.size)

        for (index in 0 until maxTokenCount) {
            val comparison = compareVersionToken(
                currentTokens.getOrElse(index) { "0" },
                latestTokens.getOrElse(index) { "0" },
            )
            if (comparison != 0) {
                return comparison
            }
        }

        return 0
    }

    private fun tokenizeVersionName(versionName: String): List<String> =
        versionName
            .trim()
            .removePrefix("v")
            .removePrefix("V")
            .split(Regex("[^0-9A-Za-z]+"))
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("0") }

    private fun compareVersionToken(currentToken: String, latestToken: String): Int {
        val currentNumber = currentToken.toLongOrNull()
        val latestNumber = latestToken.toLongOrNull()

        return when {
            currentNumber != null && latestNumber != null -> currentNumber.compareTo(latestNumber)
            currentNumber != null -> 1
            latestNumber != null -> -1
            else -> currentToken.compareTo(latestToken, ignoreCase = true)
        }
    }

    private fun emitMessage(message: String) {
        viewModelScope.launch {
            _messages.emit(message)
        }
    }

    private fun reportOperationOutcome(
        outcome: OperationOutcome,
        onCompleted: ((OperationOutcome) -> Unit)?,
    ) {
        if (onCompleted == null) {
            emitMessage(outcome.message)
        } else {
            onCompleted(outcome)
        }
    }

    private fun handleError(error: Throwable, emitUserMessage: Boolean = true) {
        val message = error.readableMessage()

        if (error.isMobileAuthExpired()) {
            expireCurrentSession(emitUserMessage)
            return
        }

        if (emitUserMessage) {
            emitMessage(message)
        }
    }

    override fun onCleared() {
        incomingShareCoordinator.invalidate()
        cancelExplorerRefreshes()
        appUpdateDownloadJob?.cancel()
        appUpdateConnection?.disconnect()
        cancelAllTransferJobs()
        transferHistoryCoordinator.close()
        invalidatePreviewRequest()
        super.onCleared()
    }

    private fun cancelAllTransferJobs() {
        transferJobs.values.forEach(Job::cancel)
        transferJobs.clear()
        transferPauseGates.values.forEach { it.value = true }
        transferPauseGates.clear()
        transferSpeedSamples.clear()
        uploadRuns.clear()
    }

    private fun registerTransferJob(taskId: Long, job: Job) {
        transferJobs[taskId] = job
        job.invokeOnCompletion {
            if (transferJobs.remove(taskId, job)) {
                transferPauseGates.remove(taskId)?.value = true
                transferSpeedSamples.remove(taskId)
            }
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(
                        repository = AliciaRepository(),
                        sessionStore = SessionStore(context.applicationContext),
                        transferHistoryPersistence = TransferHistoryStore.create(context.applicationContext),
                        defaultBaseUrl = BuildConfig.DEFAULT_API_BASE_URL,
                        appContext = context.applicationContext,
                    ) as T
                }
            }
    }
}

private fun TransferStatus.isTerminalTransferStatus(): Boolean =
    this == TransferStatus.COMPLETED ||
        this == TransferStatus.FAILED ||
        this == TransferStatus.CANCELED

private fun List<TransferTask>.nextTransferId(): Long {
    val usedIds = asSequence().map(TransferTask::id).filter { it > 0L }.toHashSet()
    var candidate = (usedIds.maxOrNull() ?: 0L).let { maximum ->
        if (maximum == Long.MAX_VALUE) 1L else maximum + 1L
    }
    while (candidate in usedIds) {
        candidate = if (candidate == Long.MAX_VALUE) 1L else candidate + 1L
    }
    return candidate
}

private fun Context.canWriteTransferDestination(uri: Uri): Boolean {
    if (!uri.scheme.equals("content", ignoreCase = true)) {
        return false
    }
    val hasPersistedPermission = contentResolver.persistedUriPermissions.any { permission ->
        permission.uri == uri && permission.isWritePermission
    }
    if (hasPersistedPermission) {
        return true
    }
    return checkUriPermission(
        uri,
        Process.myPid(),
        Process.myUid(),
        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
    ) == PackageManager.PERMISSION_GRANTED
}

private fun Throwable.readableMessage(): String =
    mobileReadableMessage()

private fun Context.canReadTransferSource(uri: Uri?): Boolean = uri != null && runCatching {
    contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } == true
}.getOrDefault(false)
