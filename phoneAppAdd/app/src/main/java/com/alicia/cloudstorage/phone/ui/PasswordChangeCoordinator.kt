package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.ApiMessageResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class PasswordChangeCoordinator(
    private val repository: AliciaRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val authenticatedSession: () -> AuthSession?,
    private val isSessionCurrent: (AuthSession) -> Boolean,
    private val complete: suspend (AuthSession, ApiMessageResponse) -> Boolean,
    private val emitMessage: (String) -> Unit,
    private val handleError: (Throwable) -> Unit,
) {
    private data class Request(val session: AuthSession, val editor: Long)
    private var editor = 0L
    private var active: Request? = null
    private fun current(request: Request) = active === request && request.editor == editor && isSessionCurrent(request.session)

    fun openEditor(): Long {
        invalidate()
        return editor
    }

    fun closeEditor(owner: Long) {
        if (owner == editor) invalidate()
    }

    fun invalidate() {
        editor += 1L
        active = null
        state.update { it.copy(isChangingPassword = false) }
    }

    fun changePassword(oldValue: String, newValue: String, onSuccess: () -> Unit) {
        val session = authenticatedSession() ?: return
        val oldPassword = oldValue.trim()
        val newPassword = newValue.trim()
        if (oldPassword.isBlank()) { emitMessage("请输入当前密码。"); return }
        if (newPassword.isBlank()) { emitMessage("请输入新密码。"); return }
        if (active?.let(::current) == true) return
        val request = Request(session, editor)
        active = request
        state.update { it.copy(isChangingPassword = true) }
        scope.launch {
            try {
                val response = repository.changePassword(session.baseUrl, session.token, oldPassword, newPassword)
                if (!isSessionCurrent(session)) return@launch
                val callbackCurrent = current(request)
                // The server invalidated this original session even if its security editor was closed.
                if (complete(session, response) && callbackCurrent) onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!current(request)) return@launch
                active = null
                state.update { it.copy(isChangingPassword = false) }
                handleError(error)
            }
        }
    }
}
