package com.alicia.cloudstorage.phone.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import com.alicia.cloudstorage.phone.ClipboardSharePolicy
import com.alicia.cloudstorage.phone.ShareLinkParser
import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.ApiException
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.ClipboardShareReceipt
import com.alicia.cloudstorage.phone.data.FolderCrumb
import com.alicia.cloudstorage.phone.data.SessionStore
import com.alicia.cloudstorage.phone.data.ShareLinkStatusResponse
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps all incoming-share generations together while using the owner's state and scope. */
internal class IncomingShareCoordinator(
    private val appContext: Context,
    private val repository: AliciaRepository,
    private val sessionStore: SessionStore,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<AppUiState>,
    private val authenticatedSession: () -> AuthSession?,
    private val isSessionCurrent: (AuthSession) -> Boolean,
    private val emitMessage: (String) -> Unit,
    private val handleError: (Throwable) -> Unit,
    private val resolveFolderBreadcrumbs: (List<StorageNode>, Long?) -> List<FolderCrumb>,
    private val refreshAll: (Boolean) -> Unit,
) {
    private var lastHandledClipboardShareCode: String? = null
    private var lastHandledClipboardFingerprint: String? = null
    private var lastHandledClipboardAtMillis: Long = 0L
    private var clipboardReceiptLoaded = false
    private val clipboardReceiptMutex = Mutex()
    private var incomingShareRequestGeneration = 0L
    private var shareTargetRequestGeneration = 0L
    private var shareTargetJob: Job? = null

    fun handleIncomingShareUri(uri: Uri?) {
        val shareCode = ShareLinkParser.shareCodeFromUri(uri, uiState.value.baseUrl) ?: return
        openIncomingShare(shareCode, IncomingShareSource.DEEP_LINK)
    }

    suspend fun checkClipboardForShareLink() {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return
        if (clip.itemCount <= 0) {
            return
        }

        val clipboardTexts = (0 until clip.itemCount)
            .asSequence()
            .flatMap { index ->
                runCatching {
                    clipboardItemTexts(clip.getItemAt(index)).asSequence()
                }.getOrElse { emptySequence() }
            }
            .distinct()
            .toList()

        val shareCode = clipboardTexts
            .asSequence()
            .mapNotNull { text -> ShareLinkParser.findShareCodeInText(text, uiState.value.baseUrl) }
            .firstOrNull()
            ?: return
        val clipboardFingerprint = clipboardFingerprint(clip, clipboardTexts)
        ensureClipboardReceiptLoaded()
        val incomingShare = uiState.value.incomingShare

        if (
            incomingShare.activeShareCode == shareCode ||
            incomingShare.prompt?.shareCode == shareCode ||
            !ClipboardSharePolicy.shouldPrompt(
                clipLabel = clip.description.label?.toString(),
                shareCode = shareCode,
                fingerprint = clipboardFingerprint,
                lastHandledShareCode = lastHandledClipboardShareCode,
                lastHandledFingerprint = lastHandledClipboardFingerprint,
                lastHandledAtMillis = lastHandledClipboardAtMillis,
                nowMillis = System.currentTimeMillis(),
            )
        ) {
            return
        }

        rememberHandledClipboardShare(shareCode, clipboardFingerprint)
        uiState.update { state ->
            state.copy(
                incomingShare = state.incomingShare.copy(
                    prompt = IncomingSharePromptState(
                        shareCode = shareCode,
                        clipboardFingerprint = clipboardFingerprint,
                    ),
                ),
            )
        }
    }

    private suspend fun ensureClipboardReceiptLoaded() {
        if (clipboardReceiptLoaded) return

        clipboardReceiptMutex.withLock {
            if (clipboardReceiptLoaded) return@withLock

            val receipt = runCatching {
                sessionStore.clipboardShareReceiptFlow().first()
            }.getOrNull()
            if (receipt != null && receipt.handledAtMillis >= lastHandledClipboardAtMillis) {
                lastHandledClipboardShareCode = receipt.shareCode
                lastHandledClipboardFingerprint = receipt.fingerprint
                lastHandledClipboardAtMillis = receipt.handledAtMillis
            }
            clipboardReceiptLoaded = true
        }
    }

    private fun rememberHandledClipboardShare(shareCode: String, fingerprint: String) {
        if (shareCode.isBlank() || fingerprint.isBlank()) return

        val receipt = ClipboardShareReceipt(
            shareCode = shareCode,
            fingerprint = fingerprint,
            handledAtMillis = System.currentTimeMillis(),
        )
        lastHandledClipboardShareCode = receipt.shareCode
        lastHandledClipboardFingerprint = receipt.fingerprint
        lastHandledClipboardAtMillis = receipt.handledAtMillis
        clipboardReceiptLoaded = true
        scope.launch {
            runCatching { sessionStore.saveClipboardShareReceipt(receipt) }
        }
    }

    private fun clipboardFingerprint(clip: ClipData, texts: List<String>): String =
        listOf(
            clip.description.timestamp.toString(),
            clip.description.label?.toString().orEmpty(),
            texts.joinToString(separator = "\u001F").take(4096),
        ).joinToString(separator = "\u001E")

    private fun clipboardItemTexts(item: ClipData.Item): List<String> =
        listOfNotNull(
            item.text?.toString()?.takeIf { it.isNotBlank() },
            item.htmlText?.takeIf { it.isNotBlank() },
            item.uri?.toString()?.takeIf { it.isNotBlank() },
            item.intent?.dataString?.takeIf { it.isNotBlank() },
            item.coerceToText(appContext)?.toString()?.takeIf { it.isNotBlank() },
        ).distinct()

    fun dismissIncomingSharePrompt() {
        val prompt = uiState.value.incomingShare.prompt
        val shareCode = prompt?.shareCode
        if (!shareCode.isNullOrBlank()) {
            prompt.clipboardFingerprint?.let { fingerprint ->
                rememberHandledClipboardShare(shareCode, fingerprint)
            }
        }

        uiState.update { state ->
            state.copy(incomingShare = state.incomingShare.copy(prompt = null))
        }
    }

    fun confirmIncomingSharePrompt() {
        val prompt = uiState.value.incomingShare.prompt ?: return
        prompt.clipboardFingerprint?.let { fingerprint ->
            rememberHandledClipboardShare(prompt.shareCode, fingerprint)
        }
        uiState.update { state ->
            state.copy(incomingShare = state.incomingShare.copy(prompt = null))
        }
        openIncomingShare(
            shareCode = prompt.shareCode,
            source = IncomingShareSource.CLIPBOARD,
            clipboardFingerprint = prompt.clipboardFingerprint,
        )
    }

    fun closeIncomingShare() {
        incomingShareRequestGeneration += 1L
        invalidateShareTargetRequest()
        val incomingShare = uiState.value.incomingShare
        if (incomingShare.source == IncomingShareSource.CLIPBOARD && !incomingShare.activeShareCode.isNullOrBlank()) {
            incomingShare.clipboardFingerprint?.let { fingerprint ->
                rememberHandledClipboardShare(incomingShare.activeShareCode, fingerprint)
            }
        }

        uiState.update { state ->
            state.copy(incomingShare = IncomingShareUiState())
        }
    }

    fun toggleIncomingShareFolder(folderId: Long) {
        uiState.update { state ->
            val expandedFolderIds = state.incomingShare.expandedFolderIds
            state.copy(
                incomingShare = state.incomingShare.copy(
                    expandedFolderIds = if (folderId in expandedFolderIds) {
                        expandedFolderIds - folderId
                    } else {
                        expandedFolderIds + folderId
                    },
                ),
            )
        }
    }

    fun toggleIncomingShareNodeSelection(nodeId: Long) {
        uiState.update { state ->
            val incomingShare = state.incomingShare
            val detail = incomingShare.detail ?: return@update state
            state.copy(
                incomingShare = incomingShare.copy(
                    selectedNodeIds = ShareTreeSelection.toggle(
                        items = detail.items,
                        selectedNodeIds = incomingShare.selectedNodeIds,
                        nodeId = nodeId,
                    ),
                ),
            )
        }
    }

    fun openIncomingShareSaveTargetPicker() {
        val incomingShare = uiState.value.incomingShare
        val detail = incomingShare.detail ?: return
        if (!detail.allowSave) {
            emitMessage("分享者未开放保存权限。")
            return
        }

        if (incomingShare.selectedNodeIds.isEmpty()) {
            emitMessage("请先选择要保存的分享内容。")
            return
        }

        val session = authenticatedSession()
        if (session == null) {
            emitMessage("请先登录后再保存分享。")
            return
        }

        invalidateShareTargetRequest()
        val generation = shareTargetRequestGeneration
        val shareGeneration = incomingShareRequestGeneration
        val shareCode = incomingShare.activeShareCode
        fun isCurrentRequest() = generation == shareTargetRequestGeneration &&
            shareGeneration == incomingShareRequestGeneration && isSessionCurrent(session) &&
            uiState.value.incomingShare.let { it.activeShareCode == shareCode && it.saveTargetPickerOpen }
        uiState.update { state ->
            state.copy(
                incomingShare = state.incomingShare.copy(
                    saveTargetPickerOpen = true,
                    saveTargetParentId = null,
                    saveTargetLoading = true,
                ),
            )
        }

        shareTargetJob = scope.launch {
            try {
                val folders = repository.fetchFolders(session.baseUrl, session.token)
                if (!isCurrentRequest()) return@launch
                uiState.update { state ->
                    state.copy(
                        incomingShare = state.incomingShare.copy(
                            saveTargetFolders = folders,
                            saveTargetLoading = false,
                        ),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrentRequest()) return@launch
                uiState.update { state ->
                    state.copy(
                        incomingShare = state.incomingShare.copy(
                            saveTargetLoading = false,
                        ),
                    )
                }
                handleError(error)
            } finally {
                if (generation == shareTargetRequestGeneration) shareTargetJob = null
            }
        }
    }

    fun closeIncomingShareSaveTargetPicker() {
        invalidateShareTargetRequest()
        uiState.update { state ->
            state.copy(
                incomingShare = state.incomingShare.copy(
                    saveTargetPickerOpen = false,
                    saveTargetLoading = false,
                ),
            )
        }
    }

    fun selectIncomingShareSaveTarget(parentId: Long?) {
        uiState.update { state ->
            state.copy(
                incomingShare = state.incomingShare.copy(
                    saveTargetParentId = parentId,
                ),
            )
        }
    }

    fun dismissIncomingShareLoginNotice() {
        uiState.update { state ->
            state.copy(
                incomingShare = state.incomingShare.copy(
                    loginPromptDismissed = true,
                ),
            )
        }
    }

    fun verifyIncomingSharePassword(password: String) {
        val baseUrl = uiState.value.baseUrl
        val shareCode = uiState.value.incomingShare.activeShareCode ?: return
        val generation = ++incomingShareRequestGeneration
        val trimmedPassword = password.trim()
        if (trimmedPassword.isBlank()) {
            uiState.update { state ->
                if (state.incomingShare.activeShareCode == shareCode) {
                    state.copy(
                        incomingShare = state.incomingShare.copy(
                            passwordError = "请输入提取码。",
                        ),
                    )
                } else {
                    state
                }
            }
            return
        }

        scope.launch {
            if (generation != incomingShareRequestGeneration) {
                return@launch
            }
            uiState.update { state ->
                if (state.incomingShare.activeShareCode == shareCode) {
                    state.copy(
                        incomingShare = state.incomingShare.copy(
                            passwordChecking = true,
                            passwordError = null,
                            error = null,
                        ),
                    )
                } else {
                    state
                }
            }

            runCatching {
                repository.verifySharePassword(
                    baseUrl = baseUrl,
                    shareCode = shareCode,
                    password = trimmedPassword,
                )
            }.onSuccess { response ->
                if (generation != incomingShareRequestGeneration) {
                    return@onSuccess
                }
                val accessToken = response.accessToken?.takeIf { it.isNotBlank() }
                if (accessToken == null) {
                    uiState.update { state ->
                        if (state.incomingShare.activeShareCode == shareCode) {
                            state.copy(
                                incomingShare = state.incomingShare.copy(
                                    passwordChecking = false,
                                    passwordError = "提取码校验未返回访问凭证，请重试。",
                                ),
                            )
                        } else {
                            state
                        }
                    }
                    return@onSuccess
                }

                uiState.update { state ->
                    if (state.incomingShare.activeShareCode == shareCode) {
                        state.copy(
                            incomingShare = state.incomingShare.copy(
                                passwordChecking = false,
                                shareAccessToken = accessToken,
                                passwordError = null,
                            ),
                        )
                    } else {
                        state
                    }
                }
                if (uiState.value.incomingShare.activeShareCode == shareCode) {
                    emitMessage("提取码校验通过。")
                    refreshIncomingShareDetailIfReady()
                }
            }.onFailure { error ->
                if (generation != incomingShareRequestGeneration) {
                    return@onFailure
                }
                uiState.update { state ->
                    if (state.incomingShare.activeShareCode == shareCode) {
                        state.copy(
                            incomingShare = state.incomingShare.copy(
                                passwordChecking = false,
                                passwordError = error.mobileReadableMessage(),
                            ),
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun saveIncomingShareToDrive() {
        val incomingShare = uiState.value.incomingShare
        if (incomingShare.saving) return
        val detail = incomingShare.detail ?: return
        val targetParentId = incomingShare.saveTargetParentId
        val targetFolders = incomingShare.saveTargetFolders
        val selectedNodeIds = ShareTreeSelection.minimalSelectedRootIds(
            items = detail.items,
            selectedNodeIds = incomingShare.selectedNodeIds,
        )
        val saveSelection = validateShareSaveNodeIds(selectedNodeIds)
        if (!saveSelection.isValid) {
            emitMessage(saveSelection.errorMessage ?: "请先选择要保存的分享内容。")
            return
        }
        if (!detail.allowSave) {
            emitMessage("分享者未开放保存权限。")
            return
        }

        val session = authenticatedSession()
        if (session == null) {
            emitMessage("请先登录后再保存分享。")
            return
        }

        val generation = incomingShareRequestGeneration
        fun isCurrentRequest() = generation == incomingShareRequestGeneration &&
            isSessionCurrent(session) && uiState.value.incomingShare.activeShareCode == detail.shareCode
        uiState.update { state ->
            state.copy(incomingShare = state.incomingShare.copy(saving = true, error = null))
        }

        // A submitted copy may already have committed. Closing only detaches its UI result.
        scope.launch {
            runCatching {
                repository.saveShareToDrive(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    shareCode = detail.shareCode,
                    shareAccessToken = incomingShare.shareAccessToken,
                    parentId = targetParentId,
                    selectedNodeIds = saveSelection.nodeIds,
                )
            }.onSuccess {
                if (!isCurrentRequest()) return@onSuccess
                invalidateShareTargetRequest()
                uiState.update { state ->
                    state.copy(
                        selectedTab = AppTab.FILES,
                        files = state.files.copy(
                            currentFolderId = targetParentId,
                            breadcrumbs = resolveFolderBreadcrumbs(targetFolders, targetParentId),
                            keyword = "",
                            submittedKeyword = "",
                            searchScope = FileSearchScope.CURRENT_FOLDER,
                            filter = StorageNodeFilter.ALL,
                            items = emptyList(),
                            hasLoadedFolder = false,
                            selectedNodeIds = emptySet(),
                            highlightedNodeId = null,
                        ),
                        incomingShare = IncomingShareUiState(),
                    )
                }
                emitMessage(if (targetParentId == null) "已保存到你的网盘根目录。" else "已保存到选定文件夹。")
                refreshAll(true)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (!isCurrentRequest()) return@onFailure
                uiState.update { state ->
                    state.copy(incomingShare = state.incomingShare.copy(saving = false))
                }
                handleError(error)
            }
        }
    }

    fun invalidateShareTargetRequest() {
        shareTargetRequestGeneration += 1L
        shareTargetJob?.cancel()
        shareTargetJob = null
    }

    fun openShareFromSearchInput(input: String): Boolean {
        val shareCode = ShareLinkParser.findShareCodeInText(input, uiState.value.baseUrl) ?: return false
        openIncomingShare(
            shareCode = shareCode,
            source = IncomingShareSource.SEARCH_INPUT,
        )
        return true
    }

    private fun openIncomingShare(
        shareCode: String,
        source: IncomingShareSource,
        clipboardFingerprint: String? = null,
    ) {
        invalidateShareTargetRequest()
        val baseUrl = uiState.value.baseUrl
        val generation = ++incomingShareRequestGeneration

        scope.launch {
            if (generation != incomingShareRequestGeneration) {
                return@launch
            }
            uiState.update { state ->
                state.copy(
                    incomingShare = IncomingShareUiState(
                        activeShareCode = shareCode,
                        clipboardFingerprint = clipboardFingerprint,
                        source = source,
                        statusLoading = true,
                    ),
                )
            }

            runCatching {
                repository.fetchPublicShareStatus(
                    baseUrl = baseUrl,
                    shareCode = shareCode,
                )
            }.onSuccess { status ->
                if (generation != incomingShareRequestGeneration) {
                    return@onSuccess
                }
                uiState.update { state ->
                    if (state.incomingShare.activeShareCode == shareCode) {
                        state.copy(
                            incomingShare = state.incomingShare.copy(
                                statusLoading = false,
                                status = status,
                                error = if (status.available) null else shareUnavailableMessage(status),
                            ),
                        )
                    } else {
                        state
                    }
                }
                if (uiState.value.incomingShare.activeShareCode == shareCode) {
                    refreshIncomingShareDetailIfReady()
                }
            }.onFailure { error ->
                if (generation != incomingShareRequestGeneration) {
                    return@onFailure
                }
                uiState.update { state ->
                    if (state.incomingShare.activeShareCode == shareCode) {
                        state.copy(
                            incomingShare = state.incomingShare.copy(
                                statusLoading = false,
                                error = error.mobileReadableMessage(),
                            ),
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun refreshIncomingShareDetailIfReady() {
        val incomingShare = uiState.value.incomingShare
        val shareCode = incomingShare.activeShareCode ?: return
        val status = incomingShare.status ?: return
        val generation = incomingShareRequestGeneration

        if (!status.available || incomingShare.detailLoading) {
            return
        }

        if (status.requiresPassword && incomingShare.shareAccessToken.isNullOrBlank()) {
            return
        }

        val session = authenticatedSession() ?: return

        scope.launch {
            if (generation != incomingShareRequestGeneration) {
                return@launch
            }
            uiState.update { state ->
                if (state.incomingShare.activeShareCode == shareCode) {
                    state.copy(
                        incomingShare = state.incomingShare.copy(
                            detailLoading = true,
                            error = null,
                        ),
                    )
                } else {
                    state
                }
            }

            runCatching {
                repository.fetchShareDetail(
                    baseUrl = session.baseUrl,
                    token = session.token,
                    shareCode = shareCode,
                    shareAccessToken = incomingShare.shareAccessToken,
                )
            }.onSuccess { detail ->
                if (generation != incomingShareRequestGeneration) {
                    return@onSuccess
                }
                uiState.update { state ->
                    if (state.incomingShare.activeShareCode != shareCode) {
                        state
                    } else {
                        val defaultSelectedNodeIds = if (detail.allowSave) {
                            ShareTreeSelection.allNodeIds(detail.items)
                        } else {
                            emptySet()
                        }
                        state.copy(
                            incomingShare = state.incomingShare.copy(
                                detailLoading = false,
                                detail = detail,
                                selectedNodeIds = defaultSelectedNodeIds,
                                error = null,
                            ),
                        )
                    }
                }
            }.onFailure { error ->
                if (generation != incomingShareRequestGeneration) {
                    return@onFailure
                }
                uiState.update { state ->
                    if (state.incomingShare.activeShareCode != shareCode) {
                        state
                    } else {
                        val invalidPasswordAccess = status.requiresPassword &&
                            error is ApiException &&
                            error.status == 400

                        state.copy(
                            incomingShare = state.incomingShare.copy(
                                detailLoading = false,
                                shareAccessToken = if (invalidPasswordAccess) null else state.incomingShare.shareAccessToken,
                                passwordError = if (invalidPasswordAccess) "提取码凭证已失效，请重新输入。" else state.incomingShare.passwordError,
                                error = if (invalidPasswordAccess) null else error.mobileReadableMessage(),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun shareUnavailableMessage(status: ShareLinkStatusResponse): String =
        when (status.reason) {
            "EXPIRED" -> "分享链接已过期。"
            "REVOKED" -> "分享链接已被取消。"
            else -> "分享链接暂不可用。"
        }

    fun invalidate() {
        incomingShareRequestGeneration += 1L
        invalidateShareTargetRequest()
    }
}
