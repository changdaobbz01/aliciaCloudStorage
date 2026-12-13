package com.alicia.cloudstorage.phone.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.alicia.cloudstorage.phone.ALICIA_SHARE_CLIP_LABEL
import com.alicia.cloudstorage.phone.data.AliciaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ShareManagementCoordinator(
    private val context: Context,
    private val repository: AliciaRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val authenticatedSession: () -> AuthSession?,
    private val isSessionCurrent: (AuthSession) -> Boolean,
    private val emitMessage: (String) -> Unit,
    private val handleError: (Throwable) -> Unit,
) {
    private var pageGeneration = 0L
    private var listGeneration = 0L
    private var listJob: Job? = null
    private val ui get() = state.value.shareManagement

    fun open() {
        if (authenticatedSession() == null) return
        invalidate()
        state.update { it.copy(shareManagement = ShareManagementUiState(visible = true)) }
        refresh()
    }

    fun close() {
        invalidate()
        state.update { it.copy(shareManagement = ShareManagementUiState()) }
    }

    fun invalidate() {
        pageGeneration += 1L
        cancelList()
    }

    private fun cancelList() {
        listGeneration += 1L
        listJob?.cancel()
        listJob = null
    }

    fun refresh() {
        val session = authenticatedSession() ?: return
        if (!ui.visible || ui.revokingId != null) return
        cancelList()
        val page = pageGeneration
        val request = listGeneration
        fun current() = page == pageGeneration && request == listGeneration && ui.visible && isSessionCurrent(session)
        state.update { it.copy(shareManagement = it.shareManagement.copy(loading = true, error = null)) }
        listJob = scope.launch {
            try {
                val items = repository.fetchMyShareLinks(session.baseUrl, session.token)
                if (!current()) return@launch
                state.update { current ->
                    current.copy(shareManagement = current.shareManagement.copy(
                        loading = false, items = items,
                        pendingRevokeId = current.shareManagement.pendingRevokeId?.takeIf { id -> items.any { it.id == id && shareCanBeRevoked(it) } },
                    ))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!current()) return@launch
                state.update { it.copy(shareManagement = it.shareManagement.copy(loading = false, error = error.mobileReadableMessage())) }
                handleError(error)
            } finally {
                if (request == listGeneration) listJob = null
            }
        }
    }

    fun updateKeyword(value: String) {
        state.update { it.copy(shareManagement = it.shareManagement.copy(keyword = value,
            submittedKeyword = if (value.isBlank()) "" else it.shareManagement.submittedKeyword)) }
    }

    fun search() {
        state.update { it.copy(shareManagement = it.shareManagement.copy(submittedKeyword = it.shareManagement.keyword.trim())) }
    }

    fun clearSearch() {
        state.update { it.copy(shareManagement = it.shareManagement.copy(keyword = "", submittedKeyword = "")) }
    }

    fun selectFilter(filter: ShareManagementFilter) {
        state.update { it.copy(shareManagement = it.shareManagement.copy(filter = filter)) }
    }

    fun copyLink(id: Long) {
        if (!ui.visible) return
        val session = authenticatedSession() ?: return
        val share = ui.items.firstOrNull { it.id == id } ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(ALICIA_SHARE_CLIP_LABEL, shareManagementUrl(session.baseUrl, share.shareCode)))
        emitMessage("分享链接已复制。")
    }

    fun requestRevoke(id: Long) {
        if (!ui.visible || ui.loading || ui.revokingId != null) return
        if (ui.items.none { it.id == id && shareCanBeRevoked(it) }) return
        state.update { it.copy(shareManagement = it.shareManagement.copy(pendingRevokeId = id)) }
    }

    fun dismissRevoke() {
        state.update { it.copy(shareManagement = it.shareManagement.copy(pendingRevokeId = null)) }
    }

    fun confirmRevoke() {
        val session = authenticatedSession() ?: return
        val id = ui.pendingRevokeId ?: return
        if (!ui.visible || ui.revokingId != null || ui.items.none { it.id == id && shareCanBeRevoked(it) }) return
        val page = pageGeneration
        cancelList()
        state.update { it.copy(shareManagement = it.shareManagement.copy(loading = false, pendingRevokeId = null, revokingId = id)) }
        fun current() = page == pageGeneration && ui.visible && ui.revokingId == id && isSessionCurrent(session)
        // A submitted revocation keeps its server semantics when the page is closed.
        scope.launch {
            try {
                val result = repository.revokeShareLink(session.baseUrl, session.token, id)
                if (!current()) return@launch
                state.update { it.copy(shareManagement = it.shareManagement.copy(revokingId = null,
                    items = it.shareManagement.items.map { item -> if (item.id == id) result else item })) }
                emitMessage("已取消分享，网盘文件已保留。")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!current()) return@launch
                state.update { it.copy(shareManagement = it.shareManagement.copy(revokingId = null)) }
                handleError(error)
            }
        }
    }
}
