package com.alicia.cloudstorage.phone.ui

import android.content.Context
import android.net.Uri
import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class ProfileMutationCoordinator(
    private val context: Context,
    private val repository: AliciaRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val authenticatedSession: () -> AuthSession?,
    private val isSessionCurrent: (AuthSession) -> Boolean,
    private val cancelUserSync: () -> Unit,
    private val beforeUserUpdate: (User) -> Unit,
    private val emitMessage: (String) -> Unit,
    private val handleError: (Throwable) -> Unit,
) {
    private data class Request(val session: AuthSession, val editor: Long, val avatar: Boolean)
    private data class Selection(val id: Long, val session: AuthSession, val editor: Long)
    private var editor = 0L
    private var active: Request? = null
    private var selectionSequence = 0L
    private var selection: Selection? = null
    private var lockOwner: AuthSession? = null
    private var writeLock = Mutex()
    val isWriting get() = active?.let(::current) == true

    fun openEditor(): Long {
        invalidateInteraction()
        return editor
    }

    fun closeEditor(owner: Long) {
        if (owner == editor) invalidateInteraction()
    }

    fun invalidateInteraction() {
        editor += 1L
        active = null
        selection = null
        state.update { it.copy(isUpdatingProfile = false, isUpdatingAvatar = false) }
    }

    fun invalidate() {
        invalidateInteraction()
        lockOwner = null
        writeLock = Mutex()
    }

    fun beginAvatarSelection(): Long? {
        val session = authenticatedSession() ?: return null
        val id = ++selectionSequence
        selection = Selection(id, session, editor)
        return id
    }

    fun finishAvatarSelection(owner: Long, uri: Uri?) {
        val selected = selection?.takeIf { it.id == owner } ?: return
        selection = null
        if (uri != null && selected.editor == editor && isSessionCurrent(selected.session)) uploadAvatar(uri)
    }

    private fun current(request: Request) = active === request && request.editor == editor && isSessionCurrent(request.session)

    private fun submit(avatar: Boolean, onSuccess: () -> Unit = {}, write: suspend (AuthSession) -> User) {
        val session = authenticatedSession() ?: return
        if (state.value.currentUser == null) return
        if (isWriting) return
        val request = Request(session, editor, avatar)
        active = request
        cancelUserSync()
        state.update { it.copy(isRefreshingUser = false, isUpdatingProfile = !avatar, isUpdatingAvatar = avatar) }
        if (lockOwner != session) {
            lockOwner = session
            writeLock = Mutex()
        }
        val mutex = writeLock
        // Full profile updates share fields. Drain an already submitted write before the next editor writes.
        scope.launch {
            try {
                val updated = mutex.withLock {
                    if (!current(request)) throw CancellationException("Profile interaction replaced before submission")
                    write(session)
                }
                if (!current(request)) return@launch
                active = null
                beforeUserUpdate(updated)
                state.update { value ->
                    value.copy(isUpdatingProfile = false, isUpdatingAvatar = false, currentUser = updated,
                        team = if (avatar) value.team else value.team.copy(users = value.team.users.map { if (it.id == updated.id) updated else it }))
                }
                emitMessage(if (avatar) "头像已更新。" else "昵称已更新。")
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!current(request)) return@launch
                active = null
                state.update { it.copy(isUpdatingProfile = false, isUpdatingAvatar = false) }
                handleError(error)
            }
        }
    }

    fun uploadAvatar(uri: Uri) = submit(avatar = true) { session ->
        repository.uploadCurrentUserAvatar(context, session.baseUrl, session.token, uri)
    }

    fun updateNickname(value: String, onSuccess: () -> Unit) {
        if (authenticatedSession() == null) return
        val nickname = value.trim()
        if (nickname.isBlank()) {
            emitMessage("请输入昵称。")
            return
        }
        submit(avatar = false, onSuccess = onSuccess) { session ->
            val latest = repository.fetchIdentityUser(session.baseUrl, session.token)
            repository.updateProfile(session.baseUrl, session.token, latest.phoneNumber.orEmpty(), nickname, latest.avatarUrl)
        }
    }
}
