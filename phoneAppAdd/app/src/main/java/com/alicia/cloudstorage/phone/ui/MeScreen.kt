package com.alicia.cloudstorage.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
) {
    var logoutConfirmationOpen by remember(user.id) { mutableStateOf(false) }
    var page by rememberSaveable(user.id) { mutableStateOf(MePage.MAIN) }
    var nickname by rememberSaveable(user.id) { mutableStateOf(user.nickname) }
    var oldPassword by remember(user.id) { mutableStateOf("") }
    var newPassword by remember(user.id) { mutableStateOf("") }
    val returnToMeMain = {
        if (page == MePage.SECURITY) {
            oldPassword = ""
            newPassword = ""
        }
        page = MePage.MAIN
    }

    BackHandler(enabled = page != MePage.MAIN, onBack = returnToMeMain)

    LaunchedEffect(user.isAdmin) {
        if (!user.isAdmin && (page == MePage.ENVIRONMENT || page == MePage.ADMIN)) {
            page = MePage.MAIN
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
            onOpenPage = { page = it },
            onLogout = { logoutConfirmationOpen = true },
        )

        MePage.PROFILE -> MeProfilePage(
            paddingValues = paddingValues,
            nickname = nickname,
            updating = updatingProfile,
            avatarUrl = avatarUrl,
            user = user,
            onBack = returnToMeMain,
            onAvatar = onAvatar,
            onNicknameChange = { nickname = it },
            onSave = { onNickname(nickname) { page = MePage.MAIN } },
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
                onPassword(oldPassword, newPassword) {
                    oldPassword = ""
                    newPassword = ""
                    page = MePage.MAIN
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
            onRefresh = onRefresh,
            onCreateUser = onCreateUser,
            onEditQuota = onEditQuota,
            onResetPassword = onResetPassword,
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
