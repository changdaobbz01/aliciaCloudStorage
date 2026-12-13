package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private data class AddToastEvent(
    val id: Long,
    val message: String,
)

@Composable
fun AliciaCloudApp(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var aiChatVisible by remember { mutableStateOf(false) }
    val globalLoading = uiState.shouldShowGlobalLoading(aiChatVisible)
    var toastSequence by remember { mutableLongStateOf(0L) }
    var toastEvent by remember { mutableStateOf<AddToastEvent?>(null) }

    fun showToast(message: String) {
        toastSequence += 1L
        toastEvent = AddToastEvent(id = toastSequence, message = message)
    }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            showToast(message)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            uiState.isBooting -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ScreenBackground),
            )
            uiState.authToken.isNullOrBlank() -> LoginScreen(
                submitting = uiState.isSubmittingLogin,
                sendingCode = uiState.isSendingRegistrationCode,
                registering = uiState.isSubmittingRegistration,
                onLogin = viewModel::login,
                onRequestResetCode = viewModel::requestPasswordResetCode,
                onVerifyResetCode = viewModel::verifyPasswordResetCode,
                onResetPassword = viewModel::confirmPasswordReset,
                onNotice = ::showToast,
                onRequestRegistrationCode = viewModel::requestEmailRegistrationCode,
                onRegister = viewModel::registerWithEmail,
            )

            else -> MainShell(
                uiState = uiState,
                viewModel = viewModel,
                onMessage = ::showToast,
                onAiChatVisibilityChanged = { visible -> aiChatVisible = visible },
            )
        }

        if (uiState.shareManagement.visible) {
            ShareManagementPage(
                state = uiState.shareManagement, baseUrl = uiState.baseUrl,
                onClose = viewModel::closeShareLinkManagement, onRefresh = viewModel::refreshShareLinks,
                onKeyword = viewModel::updateShareLinkKeyword, onSearch = viewModel::searchShareLinks,
                onClearSearch = viewModel::clearShareLinkSearch, onFilter = viewModel::selectShareLinkFilter,
                onCopy = viewModel::copyManagedShareLink, onRequestRevoke = viewModel::requestManagedShareRevoke,
                onDismissRevoke = viewModel::dismissManagedShareRevoke, onConfirmRevoke = viewModel::confirmManagedShareRevoke,
            )
        }

        if (uiState.incomingShare.activeShareCode != null) {
            IncomingSharePage(
                state = uiState.incomingShare,
                loggedIn = !uiState.authToken.isNullOrBlank(),
                baseUrl = uiState.baseUrl,
                authToken = uiState.authToken.orEmpty(),
                onDismiss = viewModel::closeIncomingShare,
                onContinueLogin = viewModel::dismissIncomingShareLoginNotice,
                onVerifyPassword = viewModel::verifyIncomingSharePassword,
                onToggleFolder = viewModel::toggleIncomingShareFolder,
                onToggleNode = viewModel::toggleIncomingShareNodeSelection,
                onOpenSaveTarget = viewModel::openIncomingShareSaveTargetPicker,
                onCloseSaveTarget = viewModel::closeIncomingShareSaveTargetPicker,
                onSelectSaveTarget = viewModel::selectIncomingShareSaveTarget,
                onSave = viewModel::saveIncomingShareToDrive,
            )
        }

        toastEvent?.let { event ->
            AddToastOverlay(
                message = event.message,
                messageKey = event.id,
                onExpired = {
                    if (toastEvent?.id == event.id) {
                        toastEvent = null
                    }
                },
                modifier = Modifier.align(Alignment.Center),
            )
        }

        AddGlobalLoadingOverlay(visible = globalLoading)
    }

    uiState.incomingShare.prompt?.let {
        IncomingSharePromptDialog(
            onDismissRequest = viewModel::dismissIncomingSharePrompt,
            onConfirm = viewModel::confirmIncomingSharePrompt,
        )
    }

    uiState.appUpdate?.let { update ->
        AppUpdateDialog(
            update = update,
            onDismiss = viewModel::dismissAppUpdate,
            onUpdate = viewModel::openAppUpdateDownload,
        )
    }
}
