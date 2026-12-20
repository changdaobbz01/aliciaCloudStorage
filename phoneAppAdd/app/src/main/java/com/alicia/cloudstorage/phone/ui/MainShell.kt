package com.alicia.cloudstorage.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.alicia.cloudstorage.phone.BuildConfig
import com.alicia.cloudstorage.phone.FileDetailActivity
import com.alicia.cloudstorage.phone.ShareCreateActivity
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.isAdmin
import com.alicia.cloudstorage.phone.data.isRagAdmin

internal data class NodeActionContext(
    val node: StorageNode,
    val isTrashMode: Boolean,
)

private data class PendingAiUploadTarget(
    val request: AiChatClientUploadRequest,
    val callbacks: AiChatClientUploadCallbacks,
)

private data class PendingAiComposerAttachment(
    val uri: Uri,
    val name: String,
    val kind: LocalUploadSelectionKind,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainShell(
    uiState: AppUiState,
    viewModel: MainViewModel,
    onMessage: (String) -> Unit,
    onAiChatVisibilityChanged: (Boolean) -> Unit,
) {
    val currentUser = uiState.currentUser ?: return
    val context = LocalContext.current
    val currentUserAvatarUrl = remember(uiState.baseUrl, currentUser.id, currentUser.avatarUrl) {
        resolveUserAvatarUrl(uiState.baseUrl, currentUser)
    }
    val isTrashMode = uiState.selectedTab == AppTab.TRASH
    val explorer = if (isTrashMode) uiState.trash else uiState.files
    val visibleTab = when (uiState.selectedTab) {
        AppTab.HOME -> AppTab.HOME
        AppTab.FILES, AppTab.TRASH -> AppTab.FILES
        AppTab.TRANSFERS -> AppTab.TRANSFERS
        AppTab.TEAM, AppTab.ME -> AppTab.ME
    }

    var uploadSheetOpen by rememberSaveable { mutableStateOf(false) }
    var localUploadPickerOpen by remember { mutableStateOf(false) }
    var localUploadPickerMode by remember { mutableStateOf(LocalPickerMode.FILES_AND_FOLDERS) }
    var localUploadRootUri by remember { mutableStateOf(context.findPersistedLocalUploadRoot()) }
    var pendingSystemUploadCategory by rememberSaveable { mutableStateOf<SystemUploadCategory?>(null) }
    var pendingSystemUploadParentId by rememberSaveable { mutableStateOf<Long?>(null) }
    var createFolderOpen by rememberSaveable(currentUser.id, uiState.baseUrl) { mutableStateOf(false) }
    var actionContext by remember { mutableStateOf<NodeActionContext?>(null) }
    var moveSheetOpen by rememberSaveable(currentUser.id, uiState.baseUrl) { mutableStateOf(false) }
    var moveTargetId by rememberSaveable(currentUser.id, uiState.baseUrl) { mutableStateOf<Long?>(null) }
    var createUserOpen by rememberSaveable(currentUser.id, uiState.baseUrl, currentUser.isAdmin) { mutableStateOf(false) }
    var quotaUser by remember(currentUser.id, uiState.baseUrl, currentUser.isAdmin) { mutableStateOf<User?>(null) }
    var passwordUser by remember(currentUser.id, uiState.baseUrl, currentUser.isAdmin) { mutableStateOf<User?>(null) }
    var createUserOwner by remember(currentUser.id, uiState.baseUrl, currentUser.isAdmin) { mutableStateOf<Long?>(null) }
    var quotaOwner by remember(currentUser.id, uiState.baseUrl, currentUser.isAdmin) { mutableStateOf<Long?>(null) }
    var passwordOwner by remember(currentUser.id, uiState.baseUrl, currentUser.isAdmin) { mutableStateOf<Long?>(null) }
    fun closeCreateUser() {
        createUserOwner?.let { viewModel.endAdminDialog(AdminMutationKind.CREATE, it) }
        createUserOwner = null
        createUserOpen = false
    }
    fun closeQuota() {
        quotaOwner?.let { viewModel.endAdminDialog(AdminMutationKind.QUOTA, it) }
        quotaOwner = null
        quotaUser = null
    }
    fun closePasswordReset() {
        passwordOwner?.let { viewModel.endAdminDialog(AdminMutationKind.PASSWORD, it) }
        passwordOwner = null
        passwordUser = null
    }
    DisposableEffect(currentUser.id, uiState.baseUrl, currentUser.isAdmin) {
        onDispose {
            createUserOwner?.let { viewModel.endAdminDialog(AdminMutationKind.CREATE, it) }
            quotaOwner?.let { viewModel.endAdminDialog(AdminMutationKind.QUOTA, it) }
            passwordOwner?.let { viewModel.endAdminDialog(AdminMutationKind.PASSWORD, it) }
        }
    }
    var avatarSelectionOwner by rememberSaveable(currentUser.id, uiState.baseUrl) { mutableStateOf<Long?>(null) }
    var pendingDownloadNode by remember { mutableStateOf<StorageNode?>(null) }
    var pendingArchiveNodeIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var aiChatOpen by rememberSaveable { mutableStateOf(false) }
    var pendingAiUploadTarget by remember { mutableStateOf<PendingAiUploadTarget?>(null) }
    var pendingAiComposerAttachments by remember { mutableStateOf<List<PendingAiComposerAttachment>>(emptyList()) }
    var pendingAiComposerAttachComplete by remember {
        mutableStateOf<((List<AiChatPendingAttachment>) -> Unit)?>(null)
    }
    val aiChatTransition = remember { Animatable(if (aiChatOpen) 1f else 0f) }

    LaunchedEffect(uiState.files.fileQueryIdentity()) {
        moveSheetOpen = false
        moveTargetId = null
        createFolderOpen = false
        actionContext = null
    }

    LaunchedEffect(aiChatOpen) {
        onAiChatVisibilityChanged(aiChatOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onAiChatVisibilityChanged(false); viewModel.closeMoveTargets() }
    }

    LaunchedEffect(aiChatOpen) {
        aiChatTransition.animateTo(
            targetValue = if (aiChatOpen) 1f else 0f,
            animationSpec = tween(
                durationMillis = if (aiChatOpen) 280 else 220,
                easing = if (aiChatOpen) FastOutSlowInEasing else FastOutLinearInEasing,
            ),
        )
    }

    val aiChatProgress = aiChatTransition.value.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val navigationExitDistance = with(density) { 118.dp.toPx() }
    val fabExitDistance = with(density) { 44.dp.toPx() }
    val selectionActive = visibleTab == AppTab.FILES && explorer.selectedNodeIds.isNotEmpty()

    BackHandler(enabled = aiChatOpen) {
        aiChatOpen = false
    }

    val localDirectoryAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistReadPermissions(context, listOf(uri))
            localUploadRootUri = uri
        }
    }
    val systemUploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val category = pendingSystemUploadCategory
        val parentId = pendingSystemUploadParentId
        pendingSystemUploadCategory = null
        pendingSystemUploadParentId = null
        if (category != null && uris.isNotEmpty()) {
            persistReadPermissions(context, uris)
            viewModel.uploadDocumentsToFolder(uris, parentId)
        }
    }
    val avatarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val owner = avatarSelectionOwner
        avatarSelectionOwner = null
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        if (owner != null) viewModel.finishAvatarSelection(owner, uri)
    }
    val saveFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val node = pendingDownloadNode
        pendingDownloadNode = null
        if (uri != null && node != null) {
            persistWritePermission(context, uri)
            viewModel.downloadFileToUri(node, uri)
        }
    }
    val saveArchiveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val nodeIds = pendingArchiveNodeIds
        pendingArchiveNodeIds = emptyList()
        if (uri != null && nodeIds.isNotEmpty()) {
            persistWritePermission(context, uri)
            viewModel.downloadArchiveToUri(nodeIds, uri)
        }
    }
    var transferRetryRequest by remember(uiState.baseUrl, currentUser.id) { mutableStateOf<TransferRetryRequest?>(null) }
    val retrySourceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val request = transferRetryRequest
        transferRetryRequest = null
        if (uri != null) persistReadPermissions(context, listOf(uri))
        if (request != null) viewModel.finishTransferRetry(request, uri)
    }
    val retryDestinationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val request = transferRetryRequest
        transferRetryRequest = null
        if (uri != null) persistWritePermission(context, uri)
        if (request != null) viewModel.finishTransferRetry(request, uri)
    }
    val shareCreateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && ShareCreateActivity.shareCreated(result.data)) {
            viewModel.clearNodeSelection(false)
        }
    }

    fun openShareSelection(nodes: List<StorageNode>) {
        val selection = validateShareNodes(nodes)
        when {
            !selection.isValid -> onMessage(selection.errorMessage ?: "请先选择要分享的文件或文件夹。")
            else -> shareCreateLauncher.launch(
                ShareCreateActivity.createIntent(
                    context = context,
                    nodes = selection.nodes,
                    baseUrl = uiState.baseUrl,
                    authToken = uiState.authToken.orEmpty(),
                ),
            )
        }
    }

    fun downloadNode(node: StorageNode) {
        if (node.type == StorageNodeType.FILE) {
            pendingDownloadNode = node
            saveFileLauncher.launch(node.name.ifBlank { "download.bin" })
        } else {
            pendingArchiveNodeIds = listOf(node.id)
            saveArchiveLauncher.launch("${node.name.ifBlank { "AliciaCloud" }}.zip")
        }
    }

    val fileDetailLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && FileDetailActivity.contentChanged(result.data)) {
            viewModel.refreshAfterFileDetailMutation()
        }
    }

    fun openFileDetail(
        node: StorageNode,
        galleryNodes: List<StorageNode> = listOf(node),
    ) {
        fileDetailLauncher.launch(
            FileDetailActivity.createIntent(
                context = context,
                node = node,
                baseUrl = uiState.baseUrl,
                authToken = uiState.authToken.orEmpty(),
                galleryNodes = galleryNodes,
            ),
        )
    }

    fun openAiFileResult(file: AiChatFileResult) {
        if (file.type.equals("FOLDER", ignoreCase = true) && file.path == "..") {
            aiChatOpen = false
            viewModel.openParentFolderFromAssistant()
            return
        }
        file.toFolderOpenTargetOrNull()?.let { folder ->
            aiChatOpen = false
            viewModel.openFolderFromAssistant(folder.nodeId, folder.name)
            return
        }
        val node = file.toStorageNodeOrNull()
        if (node == null) {
            onMessage("这个候选缺少节点信息，暂时不能打开。")
            return
        }

        openFileDetail(node)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = ScreenBackground,
            floatingActionButton = {
                val addAvailable = visibleTab == AppTab.HOME || visibleTab == AppTab.FILES || visibleTab == AppTab.TRANSFERS
                if (aiChatProgress < 0.999f && addAvailable && !isTrashMode && !selectionActive) {
                    AliciaFloatingAdd(
                        modifier = Modifier.graphicsLayer {
                            alpha = 1f - aiChatProgress
                            translationY = fabExitDistance * aiChatProgress
                            val transitionScale = 1f - (0.04f * aiChatProgress)
                            scaleX = transitionScale
                            scaleY = transitionScale
                        },
                        onClick = {
                            if (visibleTab == AppTab.HOME) {
                                viewModel.applyFileCategory(null)
                            }
                            uploadSheetOpen = true
                        },
                    )
                }
            },
            bottomBar = {},
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 1f - aiChatProgress },
            ) {
                when (uiState.selectedTab) {
            AppTab.HOME -> HomeScreen(
                paddingValues = paddingValues,
                user = currentUser,
                baseUrl = uiState.baseUrl,
                authToken = uiState.authToken.orEmpty(),
                home = uiState.home,
                onRefresh = viewModel::refreshCurrentTab,
                onOpenCategory = viewModel::applyFileCategory,
                onOpenTrash = { viewModel.selectTab(AppTab.TRASH) },
                onOpenFiles = { viewModel.selectTab(AppTab.FILES) },
                onOpenRecentNode = viewModel::revealNodeInFiles,
            )

            AppTab.FILES, AppTab.TRASH -> FilesScreen(
                paddingValues = paddingValues,
                explorer = explorer,
                trashMode = isTrashMode,
                transfers = uiState.transfers,
                baseUrl = uiState.baseUrl,
                authToken = uiState.authToken.orEmpty(),
                onRefresh = viewModel::refreshCurrentTab,
                onLoadMore = { if (isTrashMode) viewModel.loadMoreTrash() else viewModel.loadMoreFiles() },
                onApplySort = { mode -> viewModel.applyFileSort(isTrashMode, mode) },
                onSwitchTrash = { trash -> viewModel.selectTab(if (trash) AppTab.TRASH else AppTab.FILES) },
                onKeywordChange = { value ->
                    if (isTrashMode) viewModel.updateTrashKeyword(value) else viewModel.updateFileKeyword(value)
                },
                onSearch = {
                    if (isTrashMode) viewModel.submitTrashSearch() else viewModel.submitFileSearch()
                },
                onClearSearch = {
                    if (isTrashMode) viewModel.clearTrashSearch() else viewModel.clearFileSearch()
                },
                onApplyFilter = { selection ->
                    if (isTrashMode) {
                        viewModel.applyTrashFilter(selection.normalized(trashMode = true).nodeFilter)
                    } else {
                        viewModel.applyFileFilterSelection(selection)
                    }
                },
                onCrumb = viewModel::jumpToCrumb,
                onNodeClick = { node ->
                    if (explorer.selectedNodeIds.isNotEmpty()) {
                        viewModel.toggleNodeSelection(isTrashMode, node.id)
                    } else if (isTrashMode) {
                        actionContext = NodeActionContext(node, true)
                    } else if (node.type == StorageNodeType.FOLDER) {
                        viewModel.openNode(node)
                    } else {
                        openFileDetail(
                            node = node,
                            galleryNodes = explorer.items.filter { it.type == StorageNodeType.FILE },
                        )
                    }
                },
                onNodeLongPress = { node -> viewModel.toggleNodeSelection(isTrashMode, node.id) },
                onToggleSelection = { node -> viewModel.toggleNodeSelection(isTrashMode, node.id) },
                onClearSelection = { viewModel.clearNodeSelection(isTrashMode) },
                onSelectAll = { viewModel.selectAllVisibleNodes(isTrashMode) },
                onRenameSelected = viewModel::beginSelectedNodeRename,
                onDownloadSelected = {
                    val ids = explorer.selectedNodeIds.toList()
                    pendingArchiveNodeIds = ids
                    saveArchiveLauncher.launch(suggestedArchiveName(explorer.items, ids))
                },
                onShareSelected = {
                    openShareSelection(explorer.items.filter { it.id in explorer.selectedNodeIds })
                },
                onMoveSelected = {
                    moveTargetId = null
                    moveSheetOpen = true
                    viewModel.loadMoveTargets()
                },
                onTrashSelected = viewModel::moveSelectedNodesToTrash,
                onRestoreSelected = viewModel::restoreSelectedNodes,
                onDeleteSelectedForever = viewModel::permanentlyDeleteSelectedNodes,
                showSelectionDock = !moveSheetOpen,
                onManageShares = viewModel::openShareLinkManagement,
            )

            AppTab.TRANSFERS -> TransferScreen(
                paddingValues = paddingValues,
                tasks = uiState.transfers,
                selectedTab = uiState.transferPanelTab,
                onTab = viewModel::selectTransferPanelTab,
                onCancel = viewModel::cancelTransfer,
                onRetry = { id ->
                    val request = viewModel.beginTransferRetry(id)
                    if (request == null) viewModel.retryTransfer(id)
                    else {
                        transferRetryRequest = request
                        if (request.upload) retrySourceLauncher.launch(arrayOf("*/*"))
                        else retryDestinationLauncher.launch(request.fileName)
                    }
                },
                onTogglePause = viewModel::toggleTransferPause,
            )

            AppTab.TEAM -> TeamScreen(
                paddingValues = paddingValues,
                team = uiState.team,
                currentUser = currentUser,
                onRefresh = viewModel::refreshCurrentTab,
                onCreateUser = { createUserOwner = viewModel.beginAdminDialog(AdminMutationKind.CREATE); createUserOpen = true },
                onEditQuota = { quotaOwner = viewModel.beginAdminDialog(AdminMutationKind.QUOTA); quotaUser = it },
                onResetPassword = { passwordOwner = viewModel.beginAdminDialog(AdminMutationKind.PASSWORD); passwordUser = it },
            )

                AppTab.ME -> MeScreen(
                paddingValues = paddingValues,
                user = currentUser,
                baseUrl = uiState.baseUrl,
                avatarUrl = currentUserAvatarUrl,
                updatingAvatar = uiState.isUpdatingAvatar,
                updatingProfile = uiState.isUpdatingProfile,
                changingPassword = uiState.isChangingPassword,
                versionUpdate = uiState.versionUpdate,
                team = uiState.team,
                onRefresh = viewModel::refreshCurrentTab,
                onAvatar = {
                    avatarSelectionOwner = viewModel.beginAvatarSelection()
                    if (avatarSelectionOwner != null) avatarLauncher.launch(arrayOf("image/*"))
                },
                onNickname = viewModel::updateNickname,
                onPassword = viewModel::changePassword,
                onProfileEditorOpen = viewModel::beginProfileEditing,
                onProfileEditorClose = viewModel::endProfileEditing,
                onPasswordEditorOpen = viewModel::beginPasswordEditing,
                onPasswordEditorClose = viewModel::endPasswordEditing,
                onAdminDirectoryOpen = viewModel::openAdminDirectory,
                onAdminDirectoryClose = viewModel::closeAdminDirectory,
                onSwitchBaseUrl = viewModel::switchBaseUrl,
                onCheckForUpdate = viewModel::checkForAppUpdateManually,
                onOpenUpdate = viewModel::openVersionUpdateDownload,
                onLogout = viewModel::logout,
                onCreateUser = { createUserOwner = viewModel.beginAdminDialog(AdminMutationKind.CREATE); createUserOpen = true },
                onEditQuota = { quotaOwner = viewModel.beginAdminDialog(AdminMutationKind.QUOTA); quotaUser = it },
                onResetPassword = { passwordOwner = viewModel.beginAdminDialog(AdminMutationKind.PASSWORD); passwordUser = it },
                )
                }
            }

            if (aiChatOpen || aiChatProgress > 0.001f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = aiChatProgress },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .noRippleClickable(onClick = {}),
                    )
                    AiChatHostScreen(
                        paddingValues = paddingValues,
                        transitionProgress = aiChatProgress,
                        ragBaseUrl = BuildConfig.DEFAULT_RAG_BASE_URL,
                        apiBaseUrl = uiState.baseUrl,
                        authToken = uiState.authToken.orEmpty(),
                        userAvatarUrl = currentUserAvatarUrl,
                        userDisplayName = currentUser.nickname,
                        userId = currentUser.id,
                        currentFolderId = uiState.files.currentFolderId,
                        currentFolderPath = uiState.files.breadcrumbs.joinToString("/") { crumb -> crumb.label },
                        cloudExecutionEnabled = BuildConfig.RAG_CLOUD_EXECUTION_ENABLED && currentUser.isRagAdmin,
                        onBack = { aiChatOpen = false },
                        onFileMutation = viewModel::refreshAfterAiFileMutation,
                        onOpenFileResult = ::openAiFileResult,
                        onClientUpload = { request, callbacks ->
                            val attachedSelections = pendingAiComposerAttachments.map { attachment ->
                                LocalUploadSelection(attachment.uri, attachment.kind)
                            }
                            if (attachedSelections.isNotEmpty()) {
                                persistReadPermissions(context, attachedSelections.map(LocalUploadSelection::uri))
                                callbacks.onSelectionResolved(true)
                                pendingAiComposerAttachments = emptyList()
                                viewModel.uploadLocalSelections(
                                    selections = attachedSelections,
                                    parentId = request.parentId,
                                    createFolderName = request.createFolderName,
                                    onCompleted = callbacks.onExecutionCompleted,
                                )
                            } else {
                                pendingAiUploadTarget = PendingAiUploadTarget(
                                    request = request,
                                    callbacks = callbacks,
                                )
                                pendingAiComposerAttachComplete = null
                                uploadSheetOpen = false
                                localUploadPickerMode = LocalPickerMode.FILES_AND_FOLDERS
                                localUploadPickerOpen = true
                            }
                        },
                        onAttachFiles = { onSelectionComplete ->
                            pendingAiUploadTarget = null
                            pendingAiComposerAttachComplete = onSelectionComplete
                            uploadSheetOpen = false
                            localUploadPickerMode = LocalPickerMode.FILES_AND_FOLDERS
                            localUploadPickerOpen = true
                        },
                        onClearAttachedFiles = {
                            pendingAiComposerAttachments = emptyList()
                        },
                    )
                }
            }
        }

        if ((!aiChatOpen || aiChatProgress < 0.999f) && !selectionActive) {
            AliciaBottomBar(
                selectedTab = visibleTab,
                onSelect = { tab ->
                    if (!aiChatOpen) viewModel.selectTab(tab)
                },
                onOpenAi = {
                    if (!aiChatOpen) aiChatOpen = true
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        alpha = 1f - aiChatProgress
                        translationY = navigationExitDistance * aiChatProgress
                    },
            )
        }
    }

    if (uploadSheetOpen) {
        UploadSheet(
            onDismiss = { uploadSheetOpen = false },
            onUploadSystem = { category ->
                uploadSheetOpen = false
                pendingAiUploadTarget = null
                pendingAiComposerAttachComplete = null
                pendingSystemUploadCategory = category
                pendingSystemUploadParentId = uiState.files.currentFolderId
                runCatching {
                    systemUploadLauncher.launch(category.mimeTypes.toTypedArray())
                }.onFailure {
                    pendingSystemUploadCategory = null
                    pendingSystemUploadParentId = null
                    onMessage("无法打开系统文件选择器，请稍后重试。")
                }
            },
            onUploadFolder = {
                uploadSheetOpen = false
                pendingAiUploadTarget = null
                pendingAiComposerAttachComplete = null
                localUploadPickerMode = LocalPickerMode.FOLDERS
                localUploadPickerOpen = true
            },
            onCreateFolder = {
                uploadSheetOpen = false
                createFolderOpen = true
            },
        )
    }

    if (localUploadPickerOpen) {
        LocalUploadPicker(
            rootUri = localUploadRootUri,
            mode = localUploadPickerMode,
            onRequestDirectoryAccess = {
                localDirectoryAccessLauncher.launch(localUploadRootUri)
            },
            onDismiss = {
                localUploadPickerOpen = false
                pendingAiUploadTarget?.callbacks?.onSelectionResolved?.invoke(false)
                pendingAiUploadTarget = null
                pendingAiComposerAttachComplete = null
            },
            onConfirm = { selections ->
                val aiUploadTarget = pendingAiUploadTarget
                val aiComposerAttachComplete = pendingAiComposerAttachComplete
                localUploadPickerOpen = false
                pendingAiUploadTarget = null
                pendingAiComposerAttachComplete = null

                if (aiComposerAttachComplete != null && aiUploadTarget == null) {
                    pendingAiComposerAttachments = selections.mapIndexed { index, selection ->
                        PendingAiComposerAttachment(
                            uri = selection.uri,
                            name = selection.displayName?.ifBlank { null }
                                ?: if (selection.kind == LocalUploadSelectionKind.FOLDER) "文件夹 ${index + 1}" else "文件 ${index + 1}",
                            kind = selection.kind,
                        )
                    }
                    aiComposerAttachComplete(
                        pendingAiComposerAttachments.map { attachment ->
                            AiChatPendingAttachment(
                                id = attachment.uri.toString(),
                                name = attachment.name,
                                isFolder = attachment.kind == LocalUploadSelectionKind.FOLDER,
                            )
                        },
                    )
                } else if (aiUploadTarget != null) {
                    aiUploadTarget.callbacks.onSelectionResolved(true)
                    viewModel.uploadLocalSelections(
                        selections = selections,
                        parentId = aiUploadTarget.request.parentId,
                        createFolderName = aiUploadTarget.request.createFolderName,
                        onCompleted = aiUploadTarget.callbacks.onExecutionCompleted,
                    )
                } else {
                    viewModel.uploadLocalSelections(
                        selections = selections,
                        parentId = uiState.files.currentFolderId,
                    )
                }
            },
        )
    }

    if (createFolderOpen) {
        CreateFolderDialog(
            creating = uiState.files.isCreatingFolder,
            onDismiss = { createFolderOpen = false },
            onCreate = { name ->
                viewModel.createFolder(name) {
                    createFolderOpen = false
                }
            },
        )
    }

    uiState.files.renameTarget?.let { node ->
        NodeNameDialog(
            node = node,
            submitting = uiState.files.renameSubmitting,
            serverError = uiState.files.renameError,
            onDismiss = viewModel::dismissNodeRename,
            onSubmit = viewModel::renameSelectedNode,
        )
    }

    actionContext?.let { target ->
        NodeActionSheet(
            target = target,
            busy = if (target.isTrashMode) uiState.trash.actionNodeId == target.node.id else uiState.files.actionNodeId == target.node.id,
            onDismiss = { actionContext = null },
            onPreview = {
                actionContext = null
                if (target.isTrashMode) {
                    viewModel.previewFile(target.node)
                } else {
                    openFileDetail(
                        node = target.node,
                        galleryNodes = if (target.node.type == StorageNodeType.FILE) {
                            uiState.files.items.filter { it.type == StorageNodeType.FILE }
                        } else {
                            listOf(target.node)
                        },
                    )
                }
            },
            onDownload = {
                actionContext = null
                downloadNode(target.node)
            },
            onShare = {
                actionContext = null
                openShareSelection(listOf(target.node))
            },
            onRename = {
                actionContext = null
                viewModel.clearNodeSelection(false)
                viewModel.toggleNodeSelection(false, target.node.id)
                viewModel.beginSelectedNodeRename()
            },
            onMove = {
                actionContext = null
                viewModel.clearNodeSelection(false)
                viewModel.toggleNodeSelection(false, target.node.id)
                moveTargetId = null
                moveSheetOpen = true
                viewModel.loadMoveTargets()
            },
            onTrash = {
                actionContext = null
                viewModel.moveNodeToTrash(target.node)
            },
            onRestore = {
                actionContext = null
                viewModel.restoreNode(target.node)
            },
            onDeleteForever = {
                actionContext = null
                viewModel.permanentlyDeleteNode(target.node)
            },
        )
    }

    if (moveSheetOpen) {
        MoveTargetSheet(
            explorer = uiState.files,
            selectedTargetId = moveTargetId,
            onSelect = { moveTargetId = it },
            onDismiss = { moveSheetOpen = false; viewModel.closeMoveTargets() },
            onMove = {
                viewModel.moveSelectedNodes(moveTargetId) {
                    moveSheetOpen = false
                    viewModel.closeMoveTargets()
                }
            },
        )
    }

    if (createUserOpen) {
        CreateUserDialog(
            creating = uiState.team.isCreatingUser,
            onDismiss = ::closeCreateUser,
            onCreate = { phone, nickname, password, role, quota ->
                val owner = createUserOwner ?: viewModel.beginAdminDialog(AdminMutationKind.CREATE).also { createUserOwner = it }
                viewModel.createUser(phone, nickname, password, role, quota) {
                    if (createUserOwner == owner) closeCreateUser()
                }
            },
        )
    }

    quotaUser?.let { user ->
        UpdateQuotaDialog(
            user = user,
            busy = uiState.team.quotaUserId == user.id,
            onDismiss = ::closeQuota,
            onSubmit = { quota ->
                val owner = quotaOwner ?: viewModel.beginAdminDialog(AdminMutationKind.QUOTA).also { quotaOwner = it }
                viewModel.updateUserQuota(user, quota) {
                    if (quotaOwner == owner && quotaUser?.id == user.id) closeQuota()
                }
            },
        )
    }

    passwordUser?.let { user ->
        ResetPasswordDialog(
            user = user,
            busy = uiState.team.passwordUserId == user.id,
            onDismiss = ::closePasswordReset,
            onSubmit = { password ->
                val owner = passwordOwner ?: viewModel.beginAdminDialog(AdminMutationKind.PASSWORD).also { passwordOwner = it }
                viewModel.resetUserPassword(user, password) {
                    if (passwordOwner == owner && passwordUser?.id == user.id) closePasswordReset()
                }
            },
        )
    }

    if (uiState.preview.visible) {
        PreviewDialog(
            state = uiState.preview,
            onDismiss = viewModel::closePreview,
        )
    }
}

@Composable
private fun AiChatHostScreen(
    paddingValues: PaddingValues,
    transitionProgress: Float,
    ragBaseUrl: String,
    apiBaseUrl: String,
    authToken: String,
    userAvatarUrl: String?,
    userDisplayName: String,
    userId: Long,
    currentFolderId: Long?,
    currentFolderPath: String,
    cloudExecutionEnabled: Boolean,
    onBack: () -> Unit,
    onFileMutation: (AiChatFileMutationSignal) -> Unit,
    onOpenFileResult: (AiChatFileResult) -> Unit,
    onClientUpload: (AiChatClientUploadRequest, AiChatClientUploadCallbacks) -> Unit,
    onAttachFiles: ((List<AiChatPendingAttachment>) -> Unit) -> Unit,
    onClearAttachedFiles: () -> Unit,
) {
    val density = LocalDensity.current
    val conversationEnterDistance = with(density) { 28.dp.toPx() }
    AiChatPresentation(paddingValues) { modifier ->
        AiChatRoute(
            onBack = onBack,
            onFileMutation = onFileMutation,
            onOpenFileResult = onOpenFileResult,
            onClientUpload = onClientUpload,
            onAttachFiles = onAttachFiles,
            onClearAttachedFiles = onClearAttachedFiles,
            ragBaseUrl = ragBaseUrl,
            apiBaseUrl = apiBaseUrl,
            cloudExecutionEnabled = cloudExecutionEnabled,
            authToken = authToken,
            userAvatarUrl = userAvatarUrl,
            userDisplayName = userDisplayName,
            userId = userId,
            currentFolderId = currentFolderId,
            currentFolderPath = currentFolderPath,
            modifier = modifier.graphicsLayer {
                translationY = conversationEnterDistance * (1f - transitionProgress)
            },
        )
    }
}

private fun AiChatFileResult.toStorageNodeOrNull(): StorageNode? {
    val resolvedNodeId = nodeId ?: id.toLongOrNull() ?: return null
    val resolvedType = if (type.equals("FOLDER", ignoreCase = true)) {
        StorageNodeType.FOLDER
    } else {
        StorageNodeType.FILE
    }

    return StorageNode(
        id = resolvedNodeId,
        parentId = parentId,
        name = name.ifBlank { "未命名文件" },
        type = resolvedType,
        size = size ?: 0L,
        extension = extension,
        mimeType = mimeType,
        updatedAt = updatedAt.orEmpty(),
        deletedAt = null,
    )
}

private fun suggestedArchiveName(
    nodes: List<StorageNode>,
    selectedIds: List<Long>,
): String {
    if (selectedIds.size == 1) {
        val name = nodes.firstOrNull { it.id == selectedIds.first() }?.name?.trim().orEmpty()
        return "${name.removeSuffix(".zip").ifBlank { "AliciaCloud" }}.zip"
    }
    return "选中 ${selectedIds.size} 项.zip"
}

private fun persistReadPermissions(context: Context, uris: List<Uri>) {
    uris.forEach { uri ->
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}

private fun persistWritePermission(context: Context, uri: Uri) {
    runCatching {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }
}

private fun Context.findPersistedLocalUploadRoot(): Uri? =
    contentResolver.persistedUriPermissions
        .asSequence()
        .filter { permission -> permission.isReadPermission && DocumentsContract.isTreeUri(permission.uri) }
        .maxByOrNull { permission -> permission.persistedTime }
        ?.uri
