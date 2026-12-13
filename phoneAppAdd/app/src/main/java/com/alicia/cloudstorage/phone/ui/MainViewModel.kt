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
import com.alicia.cloudstorage.phone.data.TransferProgress
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.UserRole
import com.alicia.cloudstorage.phone.data.isAdmin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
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
    private val fileDirectoryCache = mutableMapOf<Long?, CachedDirectory>()
    private val fileMutations = mutableMapOf<FileMutationScope, FileMutationContext>()
    private var filesViewGeneration = 0L
    private var trashViewGeneration = 0L
    private var filesSelectionGeneration = 0L
    private var trashSelectionGeneration = 0L
    private var observedFileQuery = _uiState.value.files.fileQueryIdentity()
    private var observedTrashQuery = _uiState.value.trash.trashQueryIdentity()
    private var authenticatedSessionGeneration = 0L
    private var moveTargetRequestGeneration = 0L
    private var moveTargetJob: Job? = null
    private var renameRequestGeneration = 0L
    private var dismissedUpdateVersionName: String? = null
    private var appUpdateCheckJob: Job? = null
    private var appUpdateDownloadJob: Job? = null
    private var homeRefreshJob: Job? = null
    private var homeRefreshGeneration = 0L
    private var manualRefreshJob: Job? = null
    private var manualRefreshGeneration = 0L
    private var currentUserSyncJob: Job? = null
    private var currentUserSyncGeneration = 0L
    private var fileRefreshJob: Job? = null
    private var fileRefreshGeneration = 0L
    private var trashRefreshJob: Job? = null
    private var trashRefreshGeneration = 0L
    private var nextTransferId = 1L
    private val transferJobs = ConcurrentHashMap<Long, Job>()
    private val transferPauseGates = ConcurrentHashMap<Long, MutableStateFlow<Boolean>>()
    private val transferSpeedSamples = ConcurrentHashMap<Long, TransferSpeedSample>()
    private data class UploadRun(val file: ResolvedLocalUploadFile, val transfer: MultipartUpload = MultipartUpload())
    private val uploadRuns = mutableMapOf<Long, UploadRun>()
    private val transferHistoryCoordinator = TransferHistoryCoordinator(
        persistence = transferHistoryPersistence,
        scope = viewModelScope,
        maxHistory = MAX_TRANSFER_HISTORY,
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
            cancelAllTransferJobs()
            transferHistoryCoordinator.clearActive()
            nextTransferId = 1L
            cancelManualRefreshLoading()
            cancelCurrentUserSync()
            cancelExplorerRefreshes()
            incomingShareCoordinator.invalidate()
            sessionStore.clearToken(normalizedBaseUrl)
            fileDirectoryCache.clear()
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
        sessionStore.saveSession(response.token, response.refreshToken, normalizedBaseUrl)
        val restoredTransfers = activateTransferHistory(normalizedBaseUrl, response.user.id)
        invalidateShareTargetRequest()
        fileDirectoryCache.clear()
        invalidatePreviewRequest()
        authenticatedSessionGeneration += 1L
        fileMutations.clear()
        shareManagementCoordinator.invalidate()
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
        val upload = uploadRuns[taskId]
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

    fun retryTransfer(taskId: Long) {
        val task = uiState.value.transfers.firstOrNull { it.id == taskId } ?: return
        if (task.kind == TransferKind.DOWNLOAD) {
            retryDownloadTransfer(taskId)
            return
        }
        val session = authenticatedSession() ?: return
        val run = uploadRuns[taskId] ?: return
        if (task.status == TransferStatus.FAILED && transferJobs[taskId]?.isActive != true) {
            startUploadTransfer(session, taskId, run, null)
        }
    }

    fun updateFileKeyword(value: String) {
        val files = uiState.value.files
        val globalFileSearch = files.fileQueryIdentity().isGlobalFileSearch
        val shouldExitSearch = value.isBlank() && files.submittedKeyword.isNotBlank() && !globalFileSearch
        _uiState.update { state ->
            state.copy(files = state.files.copy(keyword = value, highlightedNodeId = null))
        }
        if (shouldExitSearch) {
            clearFileSearch()
        }
    }

    fun updateTrashKeyword(value: String) {
        val shouldExitSearch = value.isBlank() && uiState.value.trash.submittedKeyword.isNotBlank()
        _uiState.update { state -> state.copy(trash = state.trash.copy(keyword = value)) }
        if (shouldExitSearch) {
            clearTrashSearch()
        }
    }

    fun clearFileSearch() {
        val files = uiState.value.files
        val hadSubmittedSearch = files.submittedKeyword.isNotBlank()
        if (!hadSubmittedSearch && files.keyword.isBlank()) {
            return
        }

        if (hadSubmittedSearch) invalidateFileViewOperations(false)
        val cachedItems = if (files.category == null && files.filter == StorageNodeFilter.ALL) {
            fileDirectoryCache[files.currentFolderId]
        } else {
            null
        }
        _uiState.update { state ->
            state.copy(files = state.files.clearSearch(cachedItems, hadSubmittedSearch))
        }
        if (hadSubmittedSearch) {
            refreshFiles(forceLoading = false)
        }
    }

    fun clearTrashSearch() {
        val trash = uiState.value.trash
        val hadSubmittedSearch = trash.submittedKeyword.isNotBlank()
        if (!hadSubmittedSearch && trash.keyword.isBlank()) return
        if (hadSubmittedSearch) invalidateFileViewOperations(true)
        _uiState.update { state ->
            val cleared = state.trash.copy(keyword = "", submittedKeyword = "", selectedNodeIds = emptySet())
            state.copy(trash = if (hadSubmittedSearch) cleared.restartQuery() else cleared)
        }
        if (hadSubmittedSearch) refreshTrash(forceLoading = false)
    }

    internal fun applyFileFilterSelection(selection: FileFilterSelection) {
        val normalized = selection.normalized(trashMode = false)
        val current = uiState.value.files
        if (current.category == normalized.category && current.filter == normalized.nodeFilter) {
            return
        }
        invalidateFileViewOperations(false)
        val categoryChanged = current.category != normalized.category
        val nextSearchScope = nextFileFilterSearchScope(
            currentScope = current.searchScope,
            currentCategory = current.category,
            nextCategory = normalized.category,
        )
        _uiState.update { state ->
            state.copy(
                files = state.files.copy(
                    filter = normalized.nodeFilter,
                    category = normalized.category,
                    currentFolderId = if (categoryChanged) null else state.files.currentFolderId,
                    breadcrumbs = if (categoryChanged) defaultBreadCrumbs else state.files.breadcrumbs,
                    searchScope = nextSearchScope,
                    selectedNodeIds = emptySet(),
                    highlightedNodeId = null,
                ).restartQuery(),
            )
        }
        fileDirectoryCache.clear()
        refreshFiles(forceLoading = true)
    }

    fun applyFileCategory(category: StorageFileCategory?) {
        _uiState.update { state ->
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.copy(
                    category = category,
                    filter = if (category == null) StorageNodeFilter.ALL else StorageNodeFilter.FILE,
                    currentFolderId = null,
                    breadcrumbs = defaultBreadCrumbs,
                    keyword = "",
                    submittedKeyword = "",
                    searchScope = if (category == null) FileSearchScope.CURRENT_FOLDER else FileSearchScope.GLOBAL,
                    selectedNodeIds = emptySet(),
                    highlightedNodeId = null,
                ).restartQuery(),
            )
        }
        fileDirectoryCache.clear()
        refreshFiles(forceLoading = true)
    }

    internal fun applyFileSort(isTrashMode: Boolean, mode: FileSortMode) {
        val current = if (isTrashMode) uiState.value.trash else uiState.value.files
        if (current.sortMode == mode) return
        invalidateFileViewOperations(isTrashMode)
        updateExplorerState(isTrashMode) { it.copy(sortMode = mode).restartQuery() }
        if (isTrashMode) {
            refreshTrash(forceLoading = true)
        } else {
            fileDirectoryCache.clear()
            refreshFiles(forceLoading = true)
        }
    }

    fun applyTrashFilter(filter: StorageNodeFilter) {
        if (uiState.value.trash.filter == filter) {
            return
        }
        invalidateFileViewOperations(true)
        _uiState.update { state -> state.copy(trash = state.trash.copy(filter = filter).restartQuery()) }
        refreshTrash(forceLoading = true)
    }

    fun submitFileSearch() {
        val normalizedKeyword = uiState.value.files.keyword.trim()
        if (openShareFromSearchInput(normalizedKeyword)) {
            clearFileSearch()
            return
        }
        if (normalizedKeyword.isBlank()) {
            clearFileSearch()
            return
        }
        invalidateFileViewOperations(false)
        _uiState.update { state -> state.copy(files = state.files.startSearch(normalizedKeyword)) }
        refreshFiles(forceLoading = true)
    }

    fun submitHomeFileSearch(keyword: String) {
        val normalized = keyword.trim()
        if (normalized.isEmpty() || openShareFromSearchInput(normalized)) return
        invalidateFileViewOperations(false)
        _uiState.update { state ->
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.copy(
                    currentFolderId = null,
                    breadcrumbs = defaultBreadCrumbs,
                    category = null,
                    filter = StorageNodeFilter.ALL,
                    searchScope = FileSearchScope.GLOBAL,
                    keyword = normalized,
                ).startSearch(normalized),
            )
        }
        refreshFiles(forceLoading = true)
    }

    fun submitTrashSearch() {
        val normalizedKeyword = uiState.value.trash.keyword.trim()
        if (openShareFromSearchInput(normalizedKeyword)) {
            clearTrashSearch()
            return
        }
        if (normalizedKeyword.isBlank()) {
            clearTrashSearch()
            return
        }
        invalidateFileViewOperations(true)
        _uiState.update { state ->
            state.copy(trash = state.trash.copy(submittedKeyword = normalizedKeyword).restartQuery())
        }
        refreshTrash(forceLoading = true)
    }

    fun toggleNodeSelection(isTrashMode: Boolean, nodeId: Long) {
        if (isTrashMode) trashSelectionGeneration += 1L else filesSelectionGeneration += 1L
        updateExplorerState(isTrashMode) { explorer ->
            val nextSelection = explorer.selectedNodeIds.toMutableSet().apply {
                if (!add(nodeId)) {
                    remove(nodeId)
                }
            }
            explorer.copy(
                selectedNodeIds = nextSelection,
                highlightedNodeId = if (isTrashMode) explorer.highlightedNodeId else null,
            )
        }
    }

    fun clearNodeSelection(isTrashMode: Boolean) {
        if (isTrashMode) trashSelectionGeneration += 1L else filesSelectionGeneration += 1L
        updateExplorerState(isTrashMode) { explorer ->
            explorer.copy(
                selectedNodeIds = emptySet(),
                highlightedNodeId = if (isTrashMode) explorer.highlightedNodeId else null,
            )
        }
    }

    fun selectAllVisibleNodes(isTrashMode: Boolean) {
        if (isTrashMode) trashSelectionGeneration += 1L else filesSelectionGeneration += 1L
        updateExplorerState(isTrashMode) { explorer ->
            explorer.copy(
                selectedNodeIds = explorer.items.mapTo(linkedSetOf()) { it.id },
                highlightedNodeId = if (isTrashMode) explorer.highlightedNodeId else null,
            )
        }
    }

    fun beginSelectedNodeRename() {
        observeFileMutationView(false)
        val files = uiState.value.files
        val selectedId = files.selectedNodeIds.singleOrNull()
        val target = selectedId?.let { id -> files.items.firstOrNull { node -> node.id == id } }
        if (target == null) {
            emitMessage("请只选择一个要重命名的文件或文件夹。")
            return
        }

        renameRequestGeneration += 1L
        _uiState.update { state ->
            state.copy(
                files = state.files.copy(
                    renameTarget = target,
                    renameSubmitting = false,
                    renameError = null,
                ),
            )
        }
    }

    fun dismissNodeRename() {
        if (uiState.value.files.renameSubmitting) return
        renameRequestGeneration += 1L
        _uiState.update { state ->
            state.copy(
                files = state.files.copy(
                    renameTarget = null,
                    renameError = null,
                ),
            )
        }
    }

    fun renameSelectedNode(rawName: String) {
        val session = authenticatedSession() ?: return
        val target = uiState.value.files.renameTarget ?: return
        val validation = validateNodeName(rawName, target.name)
        if (!validation.isValid) {
            _uiState.update { state ->
                state.copy(files = state.files.copy(renameError = validation.errorMessage))
            }
            return
        }
        if (uiState.value.files.renameSubmitting) return

        val generation = ++renameRequestGeneration
        val query = uiState.value.files.fileQueryIdentity()
        val selection = uiState.value.files.selectedNodeIds
        fun isCurrent() = session.isCurrent() && generation == renameRequestGeneration &&
            uiState.value.files.renameTarget?.id == target.id && uiState.value.files.fileQueryIdentity() == query
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    files = state.files.copy(
                        renameSubmitting = true,
                        renameError = null,
                    ),
                )
            }

            try {
                val renamedNode = repository.renameNode(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = target.id,
                    name = validation.normalizedName,
                )
                if (!session.isCurrent()) return@launch
                fileDirectoryCache.clear()
                if (!isCurrent()) {
                    refreshHome(forceLoading = false)
                    return@launch
                }

                _uiState.update { state ->
                    state.copy(
                        home = state.home.copy(
                            recentNodes = state.home.recentNodes.replaceNode(renamedNode),
                        ),
                        files = state.files.copy(
                            items = state.files.items.replaceNode(renamedNode),
                            breadcrumbs = state.files.breadcrumbs.map { crumb ->
                                if (crumb.id == renamedNode.id) crumb.copy(label = renamedNode.name) else crumb
                            },
                            selectedNodeIds = if (state.files.selectedNodeIds == selection) emptySet() else state.files.selectedNodeIds,
                            renameTarget = null,
                            renameSubmitting = false,
                            renameError = null,
                        ),
                    )
                }
                fileDirectoryCache.clear()
                emitMessage("已重命名为：${renamedNode.name}")
                refreshHome(forceLoading = false)
                refreshFiles(forceLoading = false)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                if (error is ApiException && error.status == 401) {
                    handleError(error)
                    return@launch
                }
                if (isCurrent()) {
                    _uiState.update { state ->
                        state.copy(
                            files = state.files.copy(
                                renameSubmitting = false,
                                renameError = error.readableMessage(),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun revealNodeInFiles(node: StorageNode) {
        val currentFiles = uiState.value.files
        val targetFolderId = node.parentId
        val sameFolder = currentFiles.currentFolderId == targetFolderId
        invalidateFileViewOperations(false)
        cancelFileRequest()
        val cached = fileDirectoryCache[targetFolderId]?.takeIf { currentFiles.filter == StorageNodeFilter.ALL }
        _uiState.update { state ->
            val nextBreadcrumbs = resolveRevealBreadcrumbs(
                current = state.files.breadcrumbs,
                targetFolderId = targetFolderId,
            )
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.browseDirectory(targetFolderId, nextBreadcrumbs, cached, highlight = node.id),
            )
        }

        if (!sameFolder || cached == null) {
            refreshFiles(forceLoading = false)
        }
    }

    fun openFolderFromAssistant(folderId: Long?, folderName: String) {
        val session = authenticatedSession() ?: return
        val files = uiState.value.files
        invalidateFileViewOperations(false)
        cancelFileRequest()
        val cached = fileDirectoryCache[folderId]?.takeIf { files.filter == StorageNodeFilter.ALL }
        _uiState.update { state ->
            state.copy(
                selectedTab = AppTab.FILES,
                files = state.files.browseDirectory(
                    folderId = folderId,
                    crumbs = if (folderId == null) {
                        defaultBreadCrumbs
                    } else {
                        defaultBreadCrumbs + FolderCrumb(id = folderId, label = folderName)
                    },
                    cached = cached,
                ),
            )
        }
        if (cached == null) {
            refreshFiles(forceLoading = false)
        }

        if (folderId == null) {
            return
        }
        viewModelScope.launch {
            runCatching {
                repository.fetchFolders(session.baseUrl, session.token)
            }.onSuccess { folders ->
                _uiState.update { state ->
                    if (state.files.currentFolderId == folderId) {
                        state.copy(
                            files = state.files.copy(
                                breadcrumbs = resolveFolderBreadcrumbs(folders, folderId, folderName),
                            ),
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun openParentFolderFromAssistant() {
        val breadcrumbs = uiState.value.files.breadcrumbs
        val target = breadcrumbs.getOrNull((breadcrumbs.lastIndex - 1).coerceAtLeast(0))
            ?: defaultBreadCrumbs.first()
        openFolderFromAssistant(target.id, target.label)
    }

    fun loadMoveTargets() {
        val session = authenticatedSession() ?: return

        cancelMoveTargetRequest()
        val generation = moveTargetRequestGeneration
        fun isCurrent() = generation == moveTargetRequestGeneration && session.isCurrent()
        moveTargetJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    files = state.files.copy(
                        moveTargetLoading = true,
                    ),
                )
            }

            try {
                val folders = repository.fetchFolders(session.baseUrl, session.token)
                    .sortedBy { it.name.lowercase() }
                if (!isCurrent()) return@launch
                _uiState.update { state ->
                    state.copy(
                        files = state.files.copy(
                            moveTargetLoading = false,
                            moveTargetFolders = folders,
                        ),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                _uiState.update { state ->
                    state.copy(files = state.files.copy(moveTargetLoading = false))
                }
                handleError(error)
            } finally {
                if (generation == moveTargetRequestGeneration) moveTargetJob = null
            }
        }
    }

    fun closeMoveTargets() {
        cancelMoveTargetRequest()
        _uiState.update { it.copy(files = it.files.copy(moveTargetLoading = false)) }
    }

    private fun cancelMoveTargetRequest() {
        moveTargetRequestGeneration += 1L
        moveTargetJob?.cancel()
        moveTargetJob = null
    }

    fun createUser(
        phoneNumber: String,
        nickname: String,
        password: String,
        role: UserRole,
        quotaGb: String,
        onSuccess: () -> Unit = {},
    ) {
        val session = authenticatedSession() ?: return
        val trimmedPhoneNumber = phoneNumber.trim()
        val trimmedNickname = nickname.trim()
        val trimmedPassword = password.trim()

        if (!trimmedPhoneNumber.matches(Regex("^1\\d{10}$"))) {
            emitMessage("请输入 11 位手机号。")
            return
        }

        if (trimmedNickname.isBlank()) {
            emitMessage("请输入用户昵称。")
            return
        }

        if (trimmedPassword.isBlank()) {
            emitMessage("请输入初始密码。")
            return
        }

        val storageQuotaBytes = if (role == UserRole.ADMIN) {
            null
        } else {
            parseQuotaGbToBytes(quotaGb) ?: return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(team = state.team.copy(isCreatingUser = true))
            }

            runCatching {
                repository.createUser(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    phoneNumber = trimmedPhoneNumber,
                    nickname = trimmedNickname,
                    password = trimmedPassword,
                    role = role,
                    storageQuotaBytes = storageQuotaBytes,
                )
            }.onSuccess { createdUser ->
                _uiState.update { state ->
                    state.copy(
                        team = state.team.copy(
                            isCreatingUser = false,
                            users = state.team.users + createdUser,
                        ),
                    )
                }
                emitMessage("账号创建成功。")
                onSuccess()
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(team = state.team.copy(isCreatingUser = false))
                }
                handleError(error)
            }
        }
    }

    fun updateUserQuota(
        user: User,
        quotaGb: String,
        onSuccess: () -> Unit = {},
    ) {
        val session = authenticatedSession() ?: return
        if (user.isAdmin) {
            emitMessage("管理员账号不限制存储额度。")
            return
        }

        val storageQuotaBytes = parseQuotaGbToBytes(quotaGb) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(team = state.team.copy(quotaUserId = user.id))
            }

            runCatching {
                repository.updateUserQuota(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    userId = user.id,
                    storageQuotaBytes = storageQuotaBytes,
                )
            }.onSuccess { updatedUser ->
                _uiState.update { state ->
                    state.copy(
                        currentUser = if (state.currentUser?.id == updatedUser.id) {
                            updatedUser
                        } else {
                            state.currentUser
                        },
                        team = state.team.copy(
                            quotaUserId = null,
                            users = state.team.users.map { existing ->
                                if (existing.id == updatedUser.id) updatedUser else existing
                            },
                        ),
                    )
                }
                emitMessage("用户额度已更新。")
                onSuccess()
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(team = state.team.copy(quotaUserId = null))
                }
                handleError(error)
            }
        }
    }

    fun resetUserPassword(
        user: User,
        newPassword: String,
        onSuccess: () -> Unit = {},
    ) {
        val session = authenticatedSession() ?: return
        val trimmedNewPassword = newPassword.trim()

        if (trimmedNewPassword.isBlank()) {
            emitMessage("请输入新密码。")
            return
        }

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(team = state.team.copy(passwordUserId = user.id))
            }

            runCatching {
                repository.resetUserPassword(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    userId = user.id,
                    newPassword = trimmedNewPassword,
                )
            }.onSuccess { response ->
                _uiState.update { state ->
                    state.copy(team = state.team.copy(passwordUserId = null))
                }
                emitMessage(response.message.ifBlank { "用户密码已重置。" })
                onSuccess()
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(team = state.team.copy(passwordUserId = null))
                }
                handleError(error)
            }
        }
    }

    fun uploadAvatar(uri: Uri) {
        val session = authenticatedSession() ?: return

        viewModelScope.launch {
            _uiState.update { state -> state.copy(isUpdatingAvatar = true) }

            runCatching {
                repository.uploadCurrentUserAvatar(
                    context = appContext,
                    baseUrl = session.baseUrl,
                    token = session.token,
                    uri = uri,
                )
            }.onSuccess { updatedUser ->
                _uiState.update { state ->
                    state.copy(
                        isUpdatingAvatar = false,
                        currentUser = updatedUser,
                    )
                }
                emitMessage("头像已更新。")
            }.onFailure { error ->
                _uiState.update { state -> state.copy(isUpdatingAvatar = false) }
                handleError(error)
            }
        }
    }

    fun updateNickname(
        nickname: String,
        onSuccess: () -> Unit = {},
    ) {
        val session = authenticatedSession() ?: return
        val currentUser = uiState.value.currentUser ?: return
        val trimmedNickname = nickname.trim()

        if (trimmedNickname.isBlank()) {
            emitMessage("请输入昵称。")
            return
        }

        viewModelScope.launch {
            _uiState.update { state -> state.copy(isUpdatingProfile = true) }

            runCatching {
                repository.updateProfile(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    phoneNumber = currentUser.phoneNumber,
                    nickname = trimmedNickname,
                    avatarUrl = currentUser.avatarUrl,
                )
            }.onSuccess { updatedUser ->
                _uiState.update { state ->
                    state.copy(
                        isUpdatingProfile = false,
                        currentUser = updatedUser,
                        team = state.team.copy(
                            users = state.team.users.map { user ->
                                if (user.id == updatedUser.id) updatedUser else user
                            },
                        ),
                    )
                }
                emitMessage("昵称已更新。")
                onSuccess()
            }.onFailure { error ->
                _uiState.update { state -> state.copy(isUpdatingProfile = false) }
                handleError(error)
            }
        }
    }

    fun changePassword(
        oldPassword: String,
        newPassword: String,
        onSuccess: () -> Unit = {},
    ) {
        val session = authenticatedSession() ?: return
        val trimmedOldPassword = oldPassword.trim()
        val trimmedNewPassword = newPassword.trim()

        if (trimmedOldPassword.isBlank()) {
            emitMessage("请输入当前密码。")
            return
        }

        if (trimmedNewPassword.isBlank()) {
            emitMessage("请输入新密码。")
            return
        }

        viewModelScope.launch {
            _uiState.update { state -> state.copy(isChangingPassword = true) }

            runCatching {
                repository.changePassword(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    oldPassword = trimmedOldPassword,
                    newPassword = trimmedNewPassword,
                )
            }.onSuccess { response ->
                cancelAllTransferJobs()
                transferHistoryCoordinator.clearActive()
                nextTransferId = 1L
                cancelManualRefreshLoading()
                cancelCurrentUserSync()
                cancelExplorerRefreshes()
                incomingShareCoordinator.invalidate()
                sessionStore.clearToken(session.baseUrl)
                fileDirectoryCache.clear()
                invalidatePreviewRequest()
                _uiState.value = AppUiState(
                    isBooting = false,
                    baseUrl = session.baseUrl,
                )
                emitMessage(response.message.ifBlank { "密码修改成功，请重新登录。" })
                onSuccess()
            }.onFailure { error ->
                _uiState.update { state -> state.copy(isChangingPassword = false) }
                handleError(error)
            }
        }
    }

    fun openNode(node: StorageNode) {
        if (node.type != StorageNodeType.FOLDER) {
            previewFile(node)
            return
        }

        invalidateFileViewOperations(false)
        _uiState.update { state ->
            state.copy(
                files = state.files.browseDirectory(
                    folderId = node.id,
                    crumbs = state.files.breadcrumbs + FolderCrumb(id = node.id, label = node.name),
                ),
            )
        }
        refreshFiles(forceLoading = false)
    }

    fun jumpToCrumb(index: Int) {
        val current = uiState.value.files.breadcrumbs
        if (index !in current.indices) {
            return
        }

        if (index == current.lastIndex) {
            return
        }

        val target = current[index]
        invalidateFileViewOperations(false)
        cancelFileRequest()
        val cached = fileDirectoryCache[target.id]?.takeIf { uiState.value.files.filter == StorageNodeFilter.ALL }
        _uiState.update { state ->
            state.copy(
                files = state.files.browseDirectory(target.id, current.take(index + 1), cached),
            )
        }

        if (cached == null) {
            refreshFiles(forceLoading = false)
        }
    }

    private fun mutationQuery(trash: Boolean): Any =
        if (trash) uiState.value.trash.trashQueryIdentity() else uiState.value.files.fileQueryIdentity()

    private fun mutationViewGeneration(trash: Boolean): Long =
        if (trash) trashViewGeneration else filesViewGeneration

    private fun mutationSelectionGeneration(trash: Boolean): Long =
        if (trash) trashSelectionGeneration else filesSelectionGeneration

    private fun invalidateFileViewOperations(trash: Boolean) {
        fileMutations.keys.removeAll { it.trash == trash }
        if (trash) {
            trashViewGeneration += 1L
            trashSelectionGeneration += 1L
            _uiState.update { it.copy(trash = it.trash.copy(isBatchActing = false, actionNodeId = null)) }
        } else {
            filesViewGeneration += 1L
            filesSelectionGeneration += 1L
            renameRequestGeneration += 1L
            cancelMoveTargetRequest()
            _uiState.update { it.copy(files = it.files.copy(
                isCreatingFolder = false, isBatchActing = false, actionNodeId = null,
                renameTarget = null, renameSubmitting = false, renameError = null, moveTargetLoading = false,
            )) }
        }
    }

    private fun observeFileMutationView(trash: Boolean) {
        if (trash) {
            val query = uiState.value.trash.trashQueryIdentity()
            if (query != observedTrashQuery) {
                invalidateFileViewOperations(true)
                observedTrashQuery = query
            }
        } else {
            val query = uiState.value.files.fileQueryIdentity()
            if (query != observedFileQuery) {
                invalidateFileViewOperations(false)
                observedFileQuery = query
            }
        }
    }

    private fun FileMutationContext.isCurrentView(): Boolean = session.isCurrent() &&
        viewGeneration == mutationViewGeneration(scope.trash) && query == mutationQuery(scope.trash)

    private fun FileMutationContext.isCurrentInteraction(): Boolean =
        (!scope.batch || selectionGeneration == mutationSelectionGeneration(scope.trash)) &&
            (!pickerScoped || pickerGeneration == moveTargetRequestGeneration)

    private fun beginFileMutation(
        scope: FileMutationScope, session: AuthSession, nodeId: Long?, pickerScoped: Boolean = false,
    ): FileMutationContext? {
        observeFileMutationView(scope.trash)
        val active = fileMutations[scope]
        if (active != null && active.isCurrentView() && active.nodeId == nodeId && active.isCurrentInteraction()) return null
        return FileMutationContext(scope, session, mutationQuery(scope.trash), mutationViewGeneration(scope.trash),
            mutationSelectionGeneration(scope.trash), nodeId, moveTargetRequestGeneration, pickerScoped).also {
            fileMutations[scope] = it
        }
    }

    private fun finishFileMutationBusy(request: FileMutationContext, clearSelection: Boolean) {
        _uiState.update { state ->
            when (request.scope) {
                FileMutationScope.CREATE -> state.copy(files = state.files.copy(isCreatingFolder = false))
                FileMutationScope.FILES_BATCH -> state.copy(files = state.files.copy(isBatchActing = false,
                    selectedNodeIds = if (clearSelection) emptySet() else state.files.selectedNodeIds))
                FileMutationScope.TRASH_BATCH -> state.copy(trash = state.trash.copy(isBatchActing = false,
                    selectedNodeIds = if (clearSelection) emptySet() else state.trash.selectedNodeIds))
                FileMutationScope.FILES_ITEM -> state.copy(files = state.files.copy(actionNodeId =
                    if (state.files.actionNodeId == request.nodeId) null else state.files.actionNodeId))
                FileMutationScope.TRASH_ITEM -> state.copy(trash = state.trash.copy(actionNodeId =
                    if (state.trash.actionNodeId == request.nodeId) null else state.trash.actionNodeId))
            }
        }
    }

    private fun completeFileMutation(
        request: FileMutationContext, refreshFiles: Boolean, refreshTrash: Boolean, message: String,
        onSuccess: () -> Unit = {}, callbackAfterRefresh: Boolean = false, guardPicker: Boolean = false,
    ) {
        if (!request.session.isCurrent()) return
        // The server write is committed; invalidate this account's cache even after leaving its view.
        fileDirectoryCache.clear()
        val owned = fileMutations[request.scope] === request && request.isCurrentView()
        if (fileMutations[request.scope] === request) fileMutations.remove(request.scope)
        if (!owned) {
            refreshHome(forceLoading = false)
            return
        }
        val interactionCurrent = request.isCurrentInteraction() && (!guardPicker || request.pickerGeneration == moveTargetRequestGeneration)
        finishFileMutationBusy(request, clearSelection = interactionCurrent && request.scope.batch)
        if (!interactionCurrent) {
            syncCurrentUser()
            refreshHome(forceLoading = false)
            return
        }
        emitMessage(message)
        if (!callbackAfterRefresh) onSuccess()
        refreshAfterMutation(refreshFiles, refreshTrash)
        if (callbackAfterRefresh) onSuccess()
    }

    private fun failFileMutation(request: FileMutationContext, error: Throwable) {
        if (fileMutations[request.scope] !== request || !request.isCurrentView()) return
        fileMutations.remove(request.scope)
        finishFileMutationBusy(request, clearSelection = false)
        if (request.isCurrentInteraction()) handleError(error)
    }

    fun createFolder(
        folderName: String,
        onSuccess: () -> Unit = {},
    ) {
        val session = authenticatedSession() ?: return
        val validation = validateNodeName(folderName)

        if (!validation.isValid) {
            emitMessage(validation.errorMessage ?: "请输入文件夹名称。")
            return
        }

        val parentId = uiState.value.files.currentFolderId
        val request = beginFileMutation(FileMutationScope.CREATE, session, null) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(isCreatingFolder = true))
            }

            runCatching {
                repository.createFolder(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    parentId = parentId,
                    folderName = validation.normalizedName,
                )
            }.onSuccess {
                completeFileMutation(request, true, false, "已创建文件夹：${validation.normalizedName}",
                    onSuccess = onSuccess, callbackAfterRefresh = true, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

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
                    ),
                ),
            )
        }

        for (queued in queuedUploads) {
            if (!session.isCurrent()) break
            if (uiState.value.transfers.any { it.id == queued.taskId && it.status == TransferStatus.QUEUED }) {
                val run = UploadRun(queued.file)
                uploadRuns[queued.taskId] = run
                startUploadTransfer(session, queued.taskId, run, summary).join()
            }
        }
    }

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
                    updateTransfer(taskId) { it.copy(status = TransferStatus.FAILED, canRetryUpload = true,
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

    fun moveSelectedNodes(parentId: Long?, onSuccess: () -> Unit = {}) {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.files.selectedNodeIds, "请先选择要移动的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要移动的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.FILES_BATCH, session, null, pickerScoped = true) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(isBatchActing = true))
            }

            runCatching {
                repository.moveNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                    parentId = parentId,
                )
            }.onSuccess {
                completeFileMutation(request, true, false, if (selectedIds.size == 1) "移动成功。" else "已移动 ${selectedIds.size} 项。",
                    onSuccess = onSuccess, callbackAfterRefresh = false, guardPicker = true)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun moveSelectedNodesToTrash() {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.files.selectedNodeIds, "请先选择要删除的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要删除的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.FILES_BATCH, session, null) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(isBatchActing = true))
            }

            runCatching {
                repository.moveNodesToTrash(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, if (selectedIds.size == 1) "已移入回收站。" else "已移入回收站 ${selectedIds.size} 项。",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun restoreSelectedNodes() {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.trash.selectedNodeIds, "请先选择要恢复的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要恢复的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.TRASH_BATCH, session, null) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(isBatchActing = true))
            }

            runCatching {
                repository.restoreNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, if (selectedIds.size == 1) "恢复成功。" else "已恢复 ${selectedIds.size} 项。",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun permanentlyDeleteSelectedNodes() {
        val session = authenticatedSession() ?: return
        val selection = validateBatchNodeIds(uiState.value.trash.selectedNodeIds, "请先选择要彻底删除的文件。")

        if (!selection.isValid) {
            emitMessage(selection.errorMessage ?: "请先选择要彻底删除的文件。")
            return
        }
        val selectedIds = selection.nodeIds

        val request = beginFileMutation(FileMutationScope.TRASH_BATCH, session, null) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(isBatchActing = true))
            }

            runCatching {
                repository.permanentlyDeleteNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeIds = selectedIds,
                )
            }.onSuccess {
                completeFileMutation(request, false, true, if (selectedIds.size == 1) "已彻底删除。" else "已彻底删除 ${selectedIds.size} 项。",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun moveNodeToTrash(node: StorageNode) {
        val session = authenticatedSession() ?: return

        val request = beginFileMutation(FileMutationScope.FILES_ITEM, session, node.id) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(files = state.files.copy(actionNodeId = node.id))
            }

            runCatching {
                repository.moveNodeToTrash(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = node.id,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, "已移入回收站：${node.name}",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun restoreNode(node: StorageNode) {
        val session = authenticatedSession() ?: return

        val request = beginFileMutation(FileMutationScope.TRASH_ITEM, session, node.id) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(actionNodeId = node.id))
            }

            runCatching {
                repository.restoreNode(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = node.id,
                )
            }.onSuccess {
                completeFileMutation(request, true, true, "已恢复：${node.name}",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

    fun permanentlyDeleteNode(node: StorageNode) {
        val session = authenticatedSession() ?: return

        val request = beginFileMutation(FileMutationScope.TRASH_ITEM, session, node.id) ?: return

        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(trash = state.trash.copy(actionNodeId = node.id))
            }

            runCatching {
                repository.permanentlyDeleteNode(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    nodeId = node.id,
                )
            }.onSuccess {
                completeFileMutation(request, false, true, "已彻底删除：${node.name}",
                    onSuccess = {}, callbackAfterRefresh = false, guardPicker = false)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                failFileMutation(request, error)
            }
        }
    }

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

        appUpdateDownloadJob = viewModelScope.launch {
            setAppUpdateDownloadState(downloadUrl, downloading = true, progress = 0)
            runCatching {
                val apkFile = downloadAppUpdateApk(downloadUrl) { progress ->
                    setAppUpdateDownloadState(downloadUrl, downloading = true, progress = progress)
                }
                launchAppUpdateInstaller(apkFile)
            }.onSuccess {
                setAppUpdateDownloadState(downloadUrl, downloading = false, progress = null)
                if (dismissPromptAfterInstallIntent) {
                    dismissedUpdateVersionName = uiState.value.appUpdate?.latestVersionName
                    _uiState.update { state -> state.copy(appUpdate = null) }
                }
                emitMessage("安装包已下载，请按系统提示完成安装。")
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                setAppUpdateDownloadState(downloadUrl, downloading = false, progress = null)
                emitMessage(error.readableMessage())
            }
        }
    }

    private fun setAppUpdateDownloadState(
        downloadUrl: String,
        downloading: Boolean,
        progress: Int?,
    ) {
        _uiState.update { state ->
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
        val tempFile = File(updateDir, "alicia-update.apk.part")
        val apkFile = File(updateDir, "alicia-update.apk")
        val connection = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.android.package-archive,*/*")
        }

        try {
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

            if (!tempFile.renameTo(apkFile)) {
                tempFile.copyTo(apkFile, overwrite = true)
                tempFile.delete()
            }
            if (apkFile.length() <= 0L) {
                apkFile.delete()
                throw ApiException("安装包下载为空，请稍后重试。", 502)
            }
            onProgress(100)
            apkFile
        } finally {
            connection.disconnect()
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
                runCatching {
                    repository.logout(
                        baseUrl = session.baseUrl,
                        token = session.token,
                        refreshToken = session.refreshToken,
                    )
                }
            }
            clearLocalAuthenticatedState(baseUrl)
            emitMessage("你已退出登录。")
        }
    }

    private fun expireCurrentSession(emitUserMessage: Boolean) {
        val baseUrl = uiState.value.baseUrl
        viewModelScope.launch {
            clearExpiredSession(baseUrl, if (emitUserMessage) MOBILE_SESSION_EXPIRED_MESSAGE else null)
        }
    }

    private suspend fun clearExpiredSession(baseUrl: String, message: String?) {
        clearLocalAuthenticatedState(baseUrl)
        if (!message.isNullOrBlank()) {
            emitMessage(message)
        }
    }

    private suspend fun clearLocalAuthenticatedState(baseUrl: String) {
        cancelAllTransferJobs()
        transferHistoryCoordinator.clearActive()
        nextTransferId = 1L
        cancelManualRefreshLoading()
        cancelCurrentUserSync()
        cancelExplorerRefreshes()
        incomingShareCoordinator.invalidate()
        sessionStore.clearToken(baseUrl)
        fileDirectoryCache.clear()
        invalidatePreviewRequest()
        _uiState.value = AppUiState(
            isBooting = false,
            baseUrl = baseUrl,
        )
    }

    private fun restoreSession() {
        viewModelScope.launch {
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
                fileDirectoryCache.clear()
                invalidatePreviewRequest()
                authenticatedSessionGeneration += 1L
                fileMutations.clear()
                shareManagementCoordinator.invalidate()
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
        fileDirectoryCache.clear()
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

    private fun refreshFilesIfNeeded() {
        if (!uiState.value.files.hasLoadedFolder && !uiState.value.files.loading) {
            refreshFiles(forceLoading = true)
        }
    }

    private fun refreshTrashIfNeeded() {
        if (!uiState.value.trash.hasLoadedFolder && !uiState.value.trash.loading) {
            refreshTrash(forceLoading = true)
        }
    }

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
        val session = authenticatedSession() ?: return
        val generation = ++currentUserSyncGeneration
        val startedAtMillis = SystemClock.elapsedRealtime()

        currentUserSyncJob?.cancel()
        _uiState.update { state -> state.copy(isRefreshingUser = true) }
        currentUserSyncJob = viewModelScope.launch {
            try {
                val currentUser = repository.fetchCurrentUser(session.baseUrl, session.token)
                if (generation == currentUserSyncGeneration) {
                    _uiState.update { state -> state.copy(currentUser = currentUser) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (generation == currentUserSyncGeneration) {
                    handleError(error, emitUserMessage = false)
                }
            } finally {
                if (generation == currentUserSyncGeneration) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAtMillis
                    delay((MIN_GLOBAL_LOADING_MILLIS - elapsed).coerceAtLeast(0L))
                    if (generation == currentUserSyncGeneration) {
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

    private fun cancelFileRequest() {
        fileRefreshGeneration += 1L
        fileRefreshJob?.cancel()
        fileRefreshJob = null
    }

    private fun cancelHomeRefresh() {
        homeRefreshGeneration += 1L
        homeRefreshJob?.cancel()
        homeRefreshJob = null
    }

    private fun cancelExplorerRefreshes() {
        authenticatedSessionGeneration += 1L
        fileMutations.clear()
        shareManagementCoordinator.invalidate()
        renameRequestGeneration += 1L
        cancelMoveTargetRequest()
        cancelHomeRefresh()
        cancelFileRequest()
        trashRefreshGeneration += 1L
        trashRefreshJob?.cancel()
        trashRefreshJob = null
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

    fun loadMoreFiles() {
        val files = uiState.value.files
        val next = files.paging.nextPage ?: return
        if (fileRefreshJob?.isActive == true) return
        refreshFiles(forceLoading = false, pageNumber = next)
    }

    private fun refreshFiles(forceLoading: Boolean, pageNumber: Int = 1) {
        val session = authenticatedSession() ?: return
        observeFileMutationView(false)
        val files = uiState.value.files
        cancelFileRequest()
        val generation = fileRefreshGeneration
        val query = files.fileQueryIdentity()
        val append = pageNumber > 1
        fun isCurrent() = generation == fileRefreshGeneration && session.isCurrent() &&
            uiState.value.files.fileQueryIdentity() == query

        _uiState.update { state ->
            state.copy(files = state.files.copy(
                loading = forceLoading || state.files.loading,
                error = null,
                paging = if (append) state.files.paging.copy(nextPage = pageNumber, loading = true, error = null) else DirectoryPaging(),
            ))
        }
        fileRefreshJob = viewModelScope.launch {
            try {
                val page = repository.fetchStorageNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    parentId = query.parentId,
                    keyword = query.keyword,
                    filter = query.requestFilter,
                    recursive = query.recursive,
                    category = query.category,
                    page = pageNumber,
                    sortBy = query.sortMode.serverSort().field,
                    sortDirection = query.sortMode.serverSort().direction,
                )
                if (!isCurrent()) return@launch
                check(page.page == pageNumber) { "返回的文件列表页码不匹配，请重试。" }
                check(page.sortBy == query.sortMode.serverSort().field &&
                    page.sortDirection.equals(query.sortMode.serverSort().direction, ignoreCase = true)) {
                    "返回的文件排序不匹配，请重试。"
                }
                val updated = _uiState.updateAndGet { state ->
                    state.copy(files = state.files.withFilePage(page))
                }.files
                if (updated.fileQueryIdentity().canPopulateDirectoryCache) {
                    fileDirectoryCache[updated.currentFolderId] = CachedDirectory(updated.items, updated.paging)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                val message = error.readableMessage()
                _uiState.update { state ->
                    state.copy(files = state.files.copy(
                        loading = false,
                        error = if (append) null else message,
                        paging = if (append) state.files.paging.copy(nextPage = pageNumber, loading = false, error = message) else DirectoryPaging(),
                    ))
                }
                handleError(error, emitUserMessage = false)
            }
        }
    }

    fun loadMoreTrash() {
        val next = uiState.value.trash.paging.nextPage ?: return
        if (trashRefreshJob?.isActive == true) return
        refreshTrash(forceLoading = false, pageNumber = next)
    }

    private fun refreshTrash(forceLoading: Boolean, pageNumber: Int = 1) {
        val session = authenticatedSession() ?: return
        observeFileMutationView(true)
        val query = uiState.value.trash.trashQueryIdentity()
        val generation = ++trashRefreshGeneration
        trashRefreshJob?.cancel()
        val append = pageNumber > 1
        val sort = query.sortMode.serverSort(trashMode = true)
        fun isCurrent() = generation == trashRefreshGeneration && session.isCurrent() &&
            uiState.value.trash.trashQueryIdentity() == query
        _uiState.update { state ->
            state.copy(trash = state.trash.copy(
                loading = forceLoading || state.trash.loading,
                error = null,
                paging = if (append) state.trash.paging.copy(nextPage = pageNumber, loading = true, error = null)
                    else DirectoryPaging(),
            ))
        }
        trashRefreshJob = viewModelScope.launch {
            try {
                val page = repository.fetchTrashNodes(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    keyword = query.keyword,
                    filter = query.filter,
                    page = pageNumber,
                    sortBy = sort.field,
                    sortDirection = sort.direction,
                )
                if (!isCurrent()) return@launch
                check(page.page == pageNumber && page.sortBy == sort.field &&
                    page.sortDirection.equals(sort.direction, ignoreCase = true)) {
                    "返回的回收站页码或排序不匹配，请重试。"
                }
                _uiState.update { state -> state.copy(trash = state.trash.withTrashPage(page)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrent()) return@launch
                val message = error.readableMessage()
                _uiState.update { state ->
                    state.copy(trash = state.trash.copy(
                        loading = false,
                        error = if (append) null else message,
                        paging = if (append) state.trash.paging.copy(nextPage = pageNumber, loading = false, error = message)
                            else DirectoryPaging(),
                    ))
                }
                handleError(error, emitUserMessage = false)
            }
        }
    }

    private fun refreshTeam(forceLoading: Boolean) {
        val session = authenticatedSession() ?: return
        val currentUser = uiState.value.currentUser ?: return
        if (!currentUser.isAdmin) {
            return
        }

        viewModelScope.launch {
            if (forceLoading) {
                _uiState.update { state ->
                    state.copy(team = state.team.copy(loading = true, error = null))
                }
            }

            runCatching {
                repository.fetchUsers(session.baseUrl, session.token)
            }.onSuccess { users ->
                _uiState.update { state ->
                    state.copy(team = state.team.copy(loading = false, error = null, users = users))
                }
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(team = state.team.copy(loading = false, error = error.readableMessage()))
                }
                handleError(error, emitUserMessage = false)
            }
        }
    }

    private fun updateExplorerState(
        isTrashMode: Boolean,
        transform: (ExplorerUiState) -> ExplorerUiState,
    ) {
        _uiState.update { state ->
            if (isTrashMode) {
                state.copy(trash = transform(state.trash))
            } else {
                state.copy(files = transform(state.files))
            }
        }
    }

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
                        next.copy(paused = false, bytesPerSecond = null)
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

    private fun resolveRevealBreadcrumbs(
        current: List<FolderCrumb>,
        targetFolderId: Long?,
    ): List<FolderCrumb> {
        if (targetFolderId == null) {
            return defaultBreadCrumbs
        }

        val currentIndex = current.indexOfFirst { it.id == targetFolderId }
        if (currentIndex >= 0) {
            return current.take(currentIndex + 1)
        }

        val folderLabel = current.firstOrNull { it.id == targetFolderId }?.label
            ?: fileDirectoryCache.values
                .asSequence()
                .flatMap { it.items.asSequence() }
                .firstOrNull { it.id == targetFolderId && it.type == StorageNodeType.FOLDER }
                ?.name
            ?: "目标目录"

        return defaultBreadCrumbs + FolderCrumb(id = targetFolderId, label = folderLabel)
    }

    private fun resolveFolderBreadcrumbs(
        folders: List<StorageNode>,
        targetFolderId: Long?,
        fallbackLabel: String = "目标目录",
    ): List<FolderCrumb> {
        if (targetFolderId == null) {
            return defaultBreadCrumbs
        }

        val folderById = folders.associateBy { it.id }
        val path = mutableListOf<StorageNode>()
        val visitedIds = mutableSetOf<Long>()
        var cursor = folderById[targetFolderId]

        while (cursor != null && visitedIds.add(cursor.id)) {
            path += cursor
            cursor = cursor.parentId?.let(folderById::get)
        }

        if (path.isEmpty()) {
            return defaultBreadCrumbs + FolderCrumb(id = targetFolderId, label = fallbackLabel)
        }

        return defaultBreadCrumbs + path.asReversed().map { folder ->
            FolderCrumb(id = folder.id, label = folder.name)
        }
    }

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
        appUpdateCheckJob = viewModelScope.launch {
            runCatching {
                repository.fetchLatestAppVersion(baseUrl)
            }.onSuccess { versionInfo ->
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

private fun List<StorageNode>.replaceNode(updatedNode: StorageNode): List<StorageNode> =
    map { node -> if (node.id == updatedNode.id) updatedNode else node }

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
