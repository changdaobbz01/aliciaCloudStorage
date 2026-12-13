package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.UserRole
import com.alicia.cloudstorage.phone.data.isAdmin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class AdminMutationKind { CREATE, QUOTA, PASSWORD }

internal class AdminOperationsCoordinator(
    private val repository: AliciaRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val authenticatedSession: () -> AuthSession?,
    private val isSessionCurrent: (AuthSession) -> Boolean,
    private val parseQuota: (String) -> Long?,
    private val emitMessage: (String) -> Unit,
    private val handleError: (Throwable, Boolean) -> Unit,
) {
    private data class Request(val session: AuthSession, val kind: AdminMutationKind, val owner: Long, val target: Long?)
    private var nextOwner = 0L
    private var directoryOwner = 0L
    private var listGeneration = 0L
    private var listJob: Job? = null
    private val dialogOwners = mutableMapOf<AdminMutationKind, Long>()
    private val active = mutableMapOf<AdminMutationKind, Request>()
    private fun authorized(session: AuthSession) = isSessionCurrent(session) && state.value.currentUser?.isAdmin == true
    private fun current(request: Request) = active[request.kind] === request &&
        request.owner == (dialogOwners[request.kind] ?: 0L) && authorized(request.session)

    private fun cancelList() {
        listGeneration += 1L
        listJob?.cancel()
        listJob = null
    }

    fun openDirectory(): Long {
        directoryOwner = ++nextOwner
        cancelList()
        state.update { it.copy(team = it.team.copy(loading = false)) }
        if (state.value.team.users.isEmpty() || state.value.team.error != null) refresh(forceLoading = true)
        return directoryOwner
    }

    fun closeDirectory(owner: Long) {
        if (owner != directoryOwner) return
        leaveDirectory()
    }

    fun leaveDirectory() {
        directoryOwner = ++nextOwner
        cancelList()
        state.update { it.copy(team = it.team.copy(loading = false)) }
    }

    fun openDialog(kind: AdminMutationKind): Long {
        val owner = ++nextOwner
        dialogOwners[kind] = owner
        active.remove(kind)
        clearBusy(kind)
        return owner
    }

    fun closeDialog(kind: AdminMutationKind, owner: Long) {
        if (owner == (dialogOwners[kind] ?: 0L)) openDialog(kind)
    }

    fun invalidate() {
        directoryOwner = ++nextOwner
        cancelList()
        AdminMutationKind.entries.forEach { dialogOwners[it] = ++nextOwner }
        active.clear()
        state.update { it.copy(team = it.team.copy(loading = false, isCreatingUser = false, quotaUserId = null, passwordUserId = null)) }
    }

    fun revokeAccess() {
        invalidate()
        state.update { it.copy(team = TeamUiState()) }
    }

    fun refresh(forceLoading: Boolean) {
        val session = authenticatedSession() ?: return
        if (state.value.currentUser?.isAdmin != true) { revokeAccess(); return }
        cancelList()
        val generation = listGeneration
        val owner = directoryOwner
        fun current() = generation == listGeneration && owner == directoryOwner && authorized(session)
        state.update { it.copy(team = it.team.copy(loading = forceLoading || it.team.loading, error = null)) }
        listJob = scope.launch {
            try {
                val users = repository.fetchUsers(session.baseUrl, session.token)
                if (!current()) return@launch
                state.update { it.copy(team = it.team.copy(loading = false, error = null, users = users)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!current()) return@launch
                state.update { it.copy(team = it.team.copy(loading = false, error = error.mobileReadableMessage())) }
                handleError(error, false)
            } finally {
                if (generation == listGeneration) listJob = null
            }
        }
    }

    private fun adminSession(): AuthSession? {
        val session = authenticatedSession() ?: return null
        if (state.value.currentUser?.isAdmin == true) return session
        emitMessage("当前操作仅允许管理员使用。")
        return null
    }

    private fun clearBusy(kind: AdminMutationKind) {
        state.update { value ->
            value.copy(team = when (kind) {
                AdminMutationKind.CREATE -> value.team.copy(isCreatingUser = false)
                AdminMutationKind.QUOTA -> value.team.copy(quotaUserId = null)
                AdminMutationKind.PASSWORD -> value.team.copy(passwordUserId = null)
            })
        }
    }

    private fun <T> submit(kind: AdminMutationKind, target: Long?, onSuccess: () -> Unit,
        write: suspend (AuthSession) -> T, reduce: (AppUiState, T) -> AppUiState, message: (T) -> String) {
        val session = adminSession() ?: return
        if (active[kind]?.let { current(it) && it.target == target } == true) return
        val request = Request(session, kind, dialogOwners[kind] ?: 0L, target)
        active[kind] = request
        state.update { value ->
            value.copy(team = when (kind) {
                AdminMutationKind.CREATE -> value.team.copy(isCreatingUser = true)
                AdminMutationKind.QUOTA -> value.team.copy(quotaUserId = target)
                AdminMutationKind.PASSWORD -> value.team.copy(passwordUserId = target)
            })
        }
        scope.launch {
            try {
                val result = write(session)
                if (!current(request)) return@launch
                active.remove(kind)
                // A pre-write directory snapshot must not replace this committed mutation.
                cancelList()
                state.update { reduce(it.copy(team = it.team.copy(loading = false)), result) }
                emitMessage(message(result))
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!current(request)) return@launch
                active.remove(kind)
                clearBusy(kind)
                handleError(error, true)
            }
        }
    }

    fun createUser(phoneNumber: String, nickname: String, password: String, role: UserRole, quotaGb: String, onSuccess: () -> Unit) {
        adminSession() ?: return
        val phone = phoneNumber.trim(); val name = nickname.trim(); val secret = password.trim()
        if (!phone.matches(Regex("^1\\d{10}$"))) { emitMessage("请输入 11 位手机号。"); return }
        if (name.isBlank()) { emitMessage("请输入用户昵称。"); return }
        if (secret.isBlank()) { emitMessage("请输入初始密码。"); return }
        val quota = if (role == UserRole.ADMIN) null else (parseQuota(quotaGb) ?: return)
        submit(AdminMutationKind.CREATE, null, onSuccess,
            write = { repository.createUser(it.baseUrl, it.token, phone, name, secret, role, quota) },
            reduce = { state, user -> state.copy(team = state.team.copy(isCreatingUser = false, users = state.team.users + user)) },
            message = { "账号创建成功。" })
    }

    fun updateQuota(user: User, quotaGb: String, onSuccess: () -> Unit) {
        adminSession() ?: return
        if (user.isAdmin) { emitMessage("管理员账号不限制存储额度。"); return }
        val quota = parseQuota(quotaGb) ?: return
        submit(AdminMutationKind.QUOTA, user.id, onSuccess,
            write = { repository.updateUserQuota(it.baseUrl, it.token, user.id, quota) },
            reduce = { state, updated -> state.copy(
                currentUser = if (state.currentUser?.id == updated.id) updated else state.currentUser,
                team = state.team.copy(quotaUserId = null, users = state.team.users.map { if (it.id == updated.id) updated else it })) },
            message = { "用户额度已更新。" })
    }

    fun resetPassword(user: User, newPassword: String, onSuccess: () -> Unit) {
        adminSession() ?: return
        val secret = newPassword.trim()
        if (secret.isBlank()) { emitMessage("请输入新密码。"); return }
        submit(AdminMutationKind.PASSWORD, user.id, onSuccess,
            write = { repository.resetUserPassword(it.baseUrl, it.token, user.id, secret) },
            reduce = { state, _ -> state.copy(team = state.team.copy(passwordUserId = null)) },
            message = { it.message.ifBlank { "用户密码已重置。" } })
    }
}
