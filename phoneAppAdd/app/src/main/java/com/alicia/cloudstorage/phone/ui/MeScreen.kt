package com.alicia.cloudstorage.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.isAdmin

internal enum class MePage {
    MAIN,
    PROFILE,
    SECURITY,
    ENVIRONMENT,
    STORAGE,
    UPDATES,
    ADMIN,
}

@Composable
internal fun MeScreen(
    paddingValues: PaddingValues,
    user: User,
    baseUrl: String,
    avatarUrl: String?,
    updatingAvatar: Boolean,
    updatingProfile: Boolean,
    changingPassword: Boolean,
    versionUpdate: VersionUpdateUiState,
    team: TeamUiState,
    onRefresh: () -> Unit,
    onAvatar: () -> Unit,
    onNickname: (String, () -> Unit) -> Unit,
    onPassword: (String, String, () -> Unit) -> Unit,
    onSwitchBaseUrl: (String) -> Unit,
    onCheckForUpdate: () -> Unit,
    onOpenUpdate: () -> Unit,
    onLogout: () -> Unit,
    onCreateUser: () -> Unit,
    onEditQuota: (User) -> Unit,
    onResetPassword: (User) -> Unit,
    onProfileEditorOpen: () -> Long = { 0L },
    onProfileEditorClose: (Long) -> Unit = {},
    onPasswordEditorOpen: () -> Long = { 0L },
    onPasswordEditorClose: (Long) -> Unit = {},
    onAdminDirectoryOpen: () -> Long = { 0L },
    onAdminDirectoryClose: (Long) -> Unit = {},
) {
    var logoutConfirmationOpen by remember(user.id, baseUrl) { mutableStateOf(false) }
    var page by rememberSaveable(user.id, baseUrl) { mutableStateOf(MePage.MAIN) }
    var nickname by rememberSaveable(user.id, baseUrl) { mutableStateOf(user.nickname) }
    var oldPassword by remember(user.id, baseUrl) { mutableStateOf("") }
    var newPassword by remember(user.id, baseUrl) { mutableStateOf("") }
    var profileOwner by remember(user.id, baseUrl) { mutableStateOf<Long?>(null) }
    var profilePageGeneration by remember(user.id, baseUrl) { mutableLongStateOf(0L) }
    var passwordOwner by remember(user.id, baseUrl) { mutableStateOf<Long?>(null) }
    var passwordPageGeneration by remember(user.id, baseUrl) { mutableLongStateOf(0L) }
    var adminOwner by remember(user.id, baseUrl) { mutableStateOf<Long?>(null) }
    DisposableEffect(user.id, baseUrl) {
        onDispose {
            profileOwner?.let(onProfileEditorClose)
            passwordOwner?.let(onPasswordEditorClose)
            adminOwner?.let(onAdminDirectoryClose)
        }
    }
    val returnToMeMain = {
        profilePageGeneration += 1L
        profileOwner?.let(onProfileEditorClose)
        profileOwner = null
        passwordPageGeneration += 1L
        passwordOwner?.let(onPasswordEditorClose)
        passwordOwner = null
        adminOwner?.let(onAdminDirectoryClose)
        adminOwner = null
        if (page == MePage.SECURITY) {
            oldPassword = ""
            newPassword = ""
        }
        page = MePage.MAIN
    }

    BackHandler(enabled = page != MePage.MAIN, onBack = returnToMeMain)

    LaunchedEffect(user.isAdmin) {
        if (!user.isAdmin && (page == MePage.ENVIRONMENT || page == MePage.ADMIN)) {
            returnToMeMain()
        }
    }

    when (page) {
        MePage.MAIN -> MeMainPage(
            paddingValues = paddingValues,
            user = user,
            avatarUrl = avatarUrl,
            updatingAvatar = updatingAvatar,
            baseUrl = baseUrl,
            onRefresh = onRefresh,
            onAvatar = onAvatar,
            onOpenPage = {
                profilePageGeneration += 1L
                profileOwner?.let(onProfileEditorClose)
                profileOwner = if (it == MePage.PROFILE) onProfileEditorOpen() else null
                passwordPageGeneration += 1L
                passwordOwner?.let(onPasswordEditorClose)
                passwordOwner = if (it == MePage.SECURITY) onPasswordEditorOpen() else null
                adminOwner?.let(onAdminDirectoryClose)
                adminOwner = if (it == MePage.ADMIN) onAdminDirectoryOpen() else null
                page = it
            },
            onLogout = { logoutConfirmationOpen = true },
        )

        MePage.PROFILE -> MeProfilePage(
            paddingValues = paddingValues,
            nickname = nickname,
            updating = updatingProfile,
            avatarUrl = avatarUrl,
            user = user,
            onBack = returnToMeMain,
            onAvatar = {
                if (profileOwner == null) profileOwner = onProfileEditorOpen()
                onAvatar()
            },
            onNicknameChange = { nickname = it },
            onSave = {
                if (profileOwner == null) profileOwner = onProfileEditorOpen()
                val generation = profilePageGeneration
                onNickname(nickname) {
                    if (page == MePage.PROFILE && generation == profilePageGeneration) returnToMeMain()
                }
            },
        )

        MePage.SECURITY -> MeSecurityPage(
            paddingValues = paddingValues,
            oldPassword = oldPassword,
            newPassword = newPassword,
            changing = changingPassword,
            onBack = returnToMeMain,
            onOldPasswordChange = { oldPassword = it },
            onNewPasswordChange = { newPassword = it },
            onSave = {
                if (passwordOwner == null) passwordOwner = onPasswordEditorOpen()
                val generation = passwordPageGeneration
                onPassword(oldPassword, newPassword) {
                    if (page == MePage.SECURITY && generation == passwordPageGeneration) returnToMeMain()
                }
            },
        )

        MePage.ENVIRONMENT -> MeEnvironmentPage(
            paddingValues = paddingValues,
            baseUrl = baseUrl,
            onBack = returnToMeMain,
            onSwitchBaseUrl = onSwitchBaseUrl,
        )

        MePage.STORAGE -> MeStoragePage(
            paddingValues = paddingValues,
            user = user,
            onBack = returnToMeMain,
        )

        MePage.UPDATES -> MeUpdatePage(
            paddingValues = paddingValues,
            state = versionUpdate,
            onBack = returnToMeMain,
            onCheckForUpdate = onCheckForUpdate,
            onOpenUpdate = onOpenUpdate,
        )

        MePage.ADMIN -> MeAdminPage(
            paddingValues = paddingValues,
            team = team,
            currentUser = user,
            onBack = returnToMeMain,
            onRefresh = { if (adminOwner == null) adminOwner = onAdminDirectoryOpen(); onRefresh() },
            onCreateUser = { if (adminOwner == null) adminOwner = onAdminDirectoryOpen(); onCreateUser() },
            onEditQuota = { if (adminOwner == null) adminOwner = onAdminDirectoryOpen(); onEditQuota(it) },
            onResetPassword = { if (adminOwner == null) adminOwner = onAdminDirectoryOpen(); onResetPassword(it) },
        )
    }

    if (logoutConfirmationOpen) {
        AliciaConfirmDialog(
            title = "退出登录",
            message = "确认退出当前账号吗？",
            confirmLabel = "确认退出",
            onDismiss = { logoutConfirmationOpen = false },
            onConfirm = {
                logoutConfirmationOpen = false
                onLogout()
            },
        )
    }
}
