package com.alicia.cloudstorage.phone.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.DrawableRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.alicia.cloudstorage.phone.BuildConfig
import com.alicia.cloudstorage.phone.FileDetailActivity
import com.alicia.cloudstorage.phone.MAINLAND_BASE_URL
import com.alicia.cloudstorage.phone.R
import com.alicia.cloudstorage.phone.ShareCreateActivity
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.UserRole
import com.alicia.cloudstorage.phone.data.isAdmin
import com.alicia.cloudstorage.phone.data.isRagAdmin

internal val ScreenBackground = AliciaDesign.Background
internal val PanelWhite = AliciaDesign.Surface
internal val PrimaryBlue = AliciaDesign.Action
internal val PrimaryBlueDeep = AliciaDesign.Brand
internal val Ink = AliciaDesign.Ink
internal val Muted = AliciaDesign.Muted
internal val SoftLine = AliciaDesign.Line
internal val SoftBlue = AliciaDesign.Selected
internal val Danger = AliciaDesign.Error
private val WarmOrange = Color(0xFFFF7A1A)
private const val HOME_ASSISTANT_ART_ASPECT_RATIO = 1.8666667f

internal fun Modifier.addCardChrome(shape: RoundedCornerShape): Modifier =
    border(1.dp, SoftLine, shape)

private data class NodeActionContext(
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

internal enum class AliciaGlyph {
    Search,
    Refresh,
    Filter,
    ChevronDown,
    ListView,
    GridView,
    Folder,
    Trash,
    ImageFile,
    VideoFile,
    DocumentFile,
    AudioFile,
    ArchiveFile,
    Download,
    Share,
    Move,
    Restore,
    Edit,
    Check,
    Home,
    Person,
    Plus,
}

internal enum class ReferenceAsset(@DrawableRes val resId: Int) {
    NavHome(R.drawable.ic_alicia_nav_home),
    NavFiles(R.drawable.ic_alicia_nav_files),
    NavTransfer(R.drawable.ic_alicia_nav_transfer),
    NavProfile(R.drawable.ic_alicia_nav_profile),
    HomeBlue(R.drawable.ic_add_home_blue),
    FolderBlack(R.drawable.ic_add_folder_black),
    FolderSolidBlue(R.drawable.ic_alicia_category_folder),
    SearchGray(R.drawable.ic_add_search_gray),
    ListBlack(R.drawable.ic_add_list_black),
    ListBlue(R.drawable.ic_add_list_blue),
    GridBlack(R.drawable.ic_add_grid_black),
    GridBlue(R.drawable.ic_add_grid_blue),
    FilterBlack(R.drawable.ic_add_filter_black),
    RefreshBlack(R.drawable.ic_alicia_action_refresh),
    ChevronDownBlack(R.drawable.ic_add_chevron_down_black),
    ChevronRightGray(R.drawable.ic_add_chevron_right_gray),
    BackBlack(R.drawable.ic_add_back_black),
    CheckBlueCircle(R.drawable.ic_add_check_blue_circle),
    DownloadBlack(R.drawable.ic_add_download_black),
    UploadFileBlue(R.drawable.ic_alicia_upload_other),
    CloudUploadBlue(R.drawable.ic_add_cloud_upload_blue),
    NewFolderBlue(R.drawable.ic_alicia_upload_new_folder),
    ShareBlack(R.drawable.ic_add_share_black),
    MoveBlack(R.drawable.ic_add_move_black),
    DeleteRed(R.drawable.ic_add_delete_red),
    PlusBlue(R.drawable.ic_alicia_action_add),
    MoreBlack(R.drawable.ic_alicia_action_more),
    EyeGray(R.drawable.ic_add_eye_gray),
    VideoColor(R.drawable.ic_alicia_category_video),
    PhotoColor(R.drawable.ic_alicia_category_photo),
    DocumentColor(R.drawable.ic_alicia_category_document),
    AudioColor(R.drawable.ic_alicia_category_audio),
    ArchiveColor(R.drawable.ic_alicia_category_archive),
    TrashGray(R.drawable.ic_alicia_category_trash),
    RetryBlue(R.drawable.ic_alicia_action_retry),
    PauseBlack(R.drawable.ic_alicia_action_pause),
    PlayBlack(R.drawable.ic_alicia_action_resume),
    RestoreGreen(R.drawable.ic_add_restore_action),
    EditBlue(R.drawable.ic_add_edit_blue),
    ProfileSettings(R.drawable.ic_add_profile_settings),
    AccountSecurity(R.drawable.ic_add_account_security),
    EnvironmentSettings(R.drawable.ic_add_environment_settings),
    StorageDetails(R.drawable.ic_add_storage_details),
    VersionUpdate(R.drawable.ic_add_version_update),
    AccountManage(R.drawable.ic_add_account_manage),
}

@Composable
internal fun ReferenceIcon(
    asset: ReferenceAsset,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    opacity: Float = 1f,
    tint: Color? = null,
) {
    Image(
        painter = painterResource(asset.resId),
        contentDescription = contentDescription,
        modifier = modifier.size(24.dp).alpha(opacity),
        contentScale = ContentScale.Fit,
        colorFilter = tint?.let(ColorFilter::tint),
    )
}

private fun navReferenceAsset(glyph: AliciaGlyph): ReferenceAsset? =
    when (glyph) {
        AliciaGlyph.Home -> ReferenceAsset.NavHome
        AliciaGlyph.Folder -> ReferenceAsset.NavFiles
        AliciaGlyph.Download -> ReferenceAsset.NavTransfer
        AliciaGlyph.Person -> ReferenceAsset.NavProfile
        else -> null
    }

private fun categoryReferenceAsset(category: StorageFileCategory?): ReferenceAsset =
    when (category) {
        StorageFileCategory.VIDEO -> ReferenceAsset.VideoColor
        StorageFileCategory.IMAGE -> ReferenceAsset.PhotoColor
        StorageFileCategory.DOCUMENT -> ReferenceAsset.DocumentColor
        StorageFileCategory.AUDIO -> ReferenceAsset.AudioColor
        StorageFileCategory.ARCHIVE -> ReferenceAsset.ArchiveColor
        null -> ReferenceAsset.FolderSolidBlue
    }

private fun nodeReferenceAsset(node: StorageNode): ReferenceAsset =
    when {
        node.type == StorageNodeType.FOLDER -> ReferenceAsset.FolderSolidBlue
        node.mimeType.orEmpty().startsWith("image/") -> ReferenceAsset.PhotoColor
        node.mimeType.orEmpty().startsWith("video/") -> ReferenceAsset.VideoColor
        node.mimeType.orEmpty().startsWith("audio/") -> ReferenceAsset.AudioColor
        node.extension.orEmpty().lowercase() in setOf("zip", "rar", "7z", "tar", "gz") -> ReferenceAsset.ArchiveColor
        else -> ReferenceAsset.DocumentColor
    }

@DrawableRes
internal fun nodeIconDrawable(node: StorageNode): Int = nodeReferenceAsset(node).resId

private enum class TransferStatusFilter {
    ALL,
    FINISHED,
    RUNNING,
    FAILED,
}

internal enum class MePage {
    MAIN,
    PROFILE,
    SECURITY,
    ENVIRONMENT,
    STORAGE,
    UPDATES,
    ADMIN,
}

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

@Composable
private fun AppUpdateDialog(
    update: AppUpdateState,
    onDismiss: () -> Unit,
    onUpdate: () -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!update.downloading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 26.dp)
                .addCardChrome(shape)
                .clip(shape)
                .background(Color.White)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("发现新版本", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "${update.currentVersionName}  →  ${update.latestVersionName}",
                color = PrimaryBlueDeep,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = update.releaseNotes.ifBlank { "暂无版本更新内容" },
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
            if (update.downloading) {
                UpdateDownloadProgress(update.downloadProgress)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AddActionButton(
                    label = "稍后",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    primary = false,
                    enabled = !update.downloading,
                )
                AddActionButton(
                    label = if (update.downloading) "下载中" else "立即更新",
                    onClick = onUpdate,
                    modifier = Modifier.weight(1f),
                    primary = true,
                    enabled = !update.downloading,
                )
            }
        }
    }
}

@Composable
private fun UpdateDownloadProgress(progress: Int?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator(
            progress = { (progress ?: 0).coerceIn(0, 100) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = PrimaryBlueDeep,
            trackColor = Color(0xFFE8EDF7),
        )
        Text(
            text = progress?.let { "正在下载安装包 $it%" } ?: "正在下载安装包...",
            color = Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun AliciaConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 26.dp)
                .addCardChrome(shape)
                .clip(shape)
                .background(Color.White)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = title,
                color = Ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = message,
                color = Muted,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AddActionButton(
                    label = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    primary = false,
                )
                AddActionButton(
                    label = confirmLabel,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

private val LoginControlStyle = AddControlStyle(
    ink = Ink,
    hint = AliciaDesign.FormHint,
    outline = AliciaDesign.FormOutline,
    action = PrimaryBlue,
    secondary = AliciaDesign.OutlinedSelection,
    disabledSurface = AliciaDesign.Neutral,
    disabledInk = AliciaDesign.DisabledInk,
    outlineWidth = 1.dp,
)

private val DetailControlStyle = LoginControlStyle.copy(
    fieldHeight = 52.dp,
    secondaryInk = AliciaDesign.Brand,
)

private val OutlinedAliciaChipColors = AliciaChipColors(
    selectedFill = AliciaDesign.OutlinedSelection,
    selectedOutline = AliciaDesign.OutlinedSelectionLine,
    unselectedFill = AliciaDesign.Neutral,
    unselectedInk = Muted,
)

@Composable
private fun LoginScreen(
    submitting: Boolean,
    sendingCode: Boolean,
    registering: Boolean,
    onLogin: (String, String) -> Unit,
    onRequestResetCode: suspend (String) -> String,
    onVerifyResetCode: suspend (String, String) -> String,
    onResetPassword: suspend (String, String, String) -> String,
    onNotice: (String) -> Unit,
    onRequestRegistrationCode: (String) -> Unit,
    onRegister: (String, String, String, String) -> Unit,
) {
    var authMode by rememberSaveable { mutableStateOf("login") }
    var identifier by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var registerEmail by rememberSaveable { mutableStateOf("") }
    var registerCode by rememberSaveable { mutableStateOf("") }
    var registerNickname by rememberSaveable { mutableStateOf("") }
    var registerPassword by rememberSaveable { mutableStateOf("") }
    var registerPasswordVisible by rememberSaveable { mutableStateOf(false) }
    val busy = submitting || sendingCode || registering
    val loginEnabled = !busy && identifier.isNotBlank() && password.isNotBlank()
    val registerEnabled = !busy &&
        registerEmail.isNotBlank() &&
        registerCode.isNotBlank() &&
        registerNickname.isNotBlank() &&
        registerPassword.isNotBlank()
    val cardCorner = 26.dp
    val loginShape = RoundedCornerShape(cardCorner)
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 16.dp else 23.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = pageInset, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            LoginBrandHeader()
            Spacer(modifier = Modifier.height(30.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val radius = cardCorner.toPx()
                        val verticalOffset = 2.dp.toPx()
                        // Layer translucent fills so the card edge stays soft across Android renderers.
                        for (step in 10 downTo 1) {
                            val spread = step.dp.toPx()
                            val expansion = 2 * spread
                            drawRoundRect(
                                color = Color(0xFF4769A3).copy(alpha = .005f),
                                topLeft = Offset(-spread, verticalOffset - spread),
                                size = Size(size.width + expansion, size.height + expansion),
                                cornerRadius = CornerRadius(radius + spread),
                            )
                        }
                    }
                    .clip(loginShape)
                    .background(PanelWhite)
                    .addCardChrome(loginShape)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) authCard@{
                if (authMode == "recover") {
                    PasswordRecoveryForm(
                        initialEmail = identifier.takeIf { '@' in it }.orEmpty(),
                        style = LoginControlStyle,
                        sendCode = onRequestResetCode,
                        verifyCode = onVerifyResetCode,
                        resetPassword = onResetPassword,
                        onBack = { authMode = "login" },
                        onSuccess = { email, message ->
                            identifier = email
                            password = ""
                            authMode = "login"
                            onNotice(message)
                        },
                    )
                    return@authCard
                }
                Text(
                    text = if (authMode == "login") "欢迎回来" else "创建账号",
                    color = Ink,
                    fontSize = 23.sp,
                    lineHeight = 29.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = if (authMode == "login") "登录后继续管理你的云端文件" else "使用邮箱验证码开通个人空间",
                    color = Muted,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AliciaChip(
                        label = "登录",
                        selected = authMode == "login",
                        onClick = { authMode = "login" },
                        modifier = Modifier.weight(1f),
                        colors = OutlinedAliciaChipColors,
                    )
                    AliciaChip(
                        label = "注册",
                        selected = authMode == "register",
                        onClick = { authMode = "register" },
                        modifier = Modifier.weight(1f),
                        colors = OutlinedAliciaChipColors,
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))

                if (authMode == "login") {
                    AddTextField(
                        style = LoginControlStyle,
                        value = identifier,
                        onValueChange = { identifier = it },
                        label = "手机号或邮箱",
                        placeholder = "请输入手机号或邮箱",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    AddTextField(
                        style = LoginControlStyle,
                        value = password,
                        onValueChange = { password = it },
                        label = "密码",
                        placeholder = "请输入登录密码",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (loginEnabled) onLogin(identifier.trim(), password)
                            },
                        ),
                        trailingContent = {
                            PasswordVisibilityButton(
                                visible = passwordVisible,
                                onToggle = { passwordVisible = !passwordVisible },
                            )
                        },
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    AddActionButton(
                        style = LoginControlStyle,
                        label = if (submitting) "正在登录..." else "登录",
                        onClick = { onLogin(identifier.trim(), password) },
                        primary = true,
                        enabled = loginEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    )
                    TextButton(
                        onClick = { password = ""; authMode = "recover" },
                        enabled = !busy,
                    ) { Text("忘记密码") }
                } else {
                    AddTextField(
                        style = LoginControlStyle,
                        value = registerEmail,
                        onValueChange = { registerEmail = it },
                        label = "邮箱",
                        placeholder = "请输入邮箱",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                        AddTextField(
                            style = LoginControlStyle,
                            value = registerCode,
                            onValueChange = { value -> registerCode = value.filter(Char::isDigit).take(6) },
                            label = "验证码",
                            placeholder = "6 位数字",
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Next,
                            ),
                        )
                        AddActionButton(
                            style = LoginControlStyle,
                            label = if (sendingCode) "发送中" else "发送",
                            onClick = { onRequestRegistrationCode(registerEmail.trim()) },
                            primary = false,
                            enabled = !busy && registerEmail.isNotBlank(),
                            modifier = Modifier
                                .width(92.dp)
                                .height(54.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    AddTextField(
                        style = LoginControlStyle,
                        value = registerNickname,
                        onValueChange = { registerNickname = it },
                        label = "昵称",
                        placeholder = "请输入昵称",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    AddTextField(
                        style = LoginControlStyle,
                        value = registerPassword,
                        onValueChange = { registerPassword = it },
                        label = "密码",
                        placeholder = "至少 6 位",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        visualTransformation = if (registerPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (registerEnabled) {
                                    onRegister(registerEmail.trim(), registerCode.trim(), registerNickname.trim(), registerPassword)
                                }
                            },
                        ),
                        trailingContent = {
                            PasswordVisibilityButton(
                                visible = registerPasswordVisible,
                                onToggle = { registerPasswordVisible = !registerPasswordVisible },
                            )
                        },
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    AddActionButton(
                        style = LoginControlStyle,
                        label = if (registering) "正在注册..." else "注册并登录",
                        onClick = { onRegister(registerEmail.trim(), registerCode.trim(), registerNickname.trim(), registerPassword) },
                        primary = true,
                        enabled = registerEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun LoginBrandHeader() {
    Box(
        modifier = Modifier
            .size(width = 160.dp, height = 104.dp)
            .drawBehind {
                val blueCenter = Offset(center.x - 9.dp.toPx(), center.y)
                val violetCenter = Offset(center.x + 12.dp.toPx(), center.y + 7.dp.toPx())
                val blueRadius = 76.dp.toPx()
                val violetRadius = 66.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFB2D8FF).copy(alpha = .28f), Color.Transparent),
                        center = blueCenter,
                        radius = blueRadius,
                    ),
                    radius = blueRadius,
                    center = blueCenter,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFC5C5FF).copy(alpha = .2f), Color.Transparent),
                        center = violetCenter,
                        radius = violetRadius,
                    ),
                    radius = violetRadius,
                    center = violetCenter,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_alicia_cloud_logo),
            contentDescription = null,
            modifier = Modifier.size(104.dp),
        )
    }
    Spacer(modifier = Modifier.height(18.dp))
    Image(
        painter = painterResource(R.drawable.alicia_login_wordmark),
        contentDescription = "Alicia 云盘，轻量文件工作台",
        modifier = Modifier.size(width = 156.dp, height = 72.dp),
    )
}

@Composable
private fun PasswordVisibilityButton(
    visible: Boolean,
    onToggle: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .noRippleClickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = if (visible) "隐藏密码" else "显示密码",
            ) { onToggle() },
        contentAlignment = Alignment.Center,
    ) {
        ReferenceIcon(
            asset = ReferenceAsset.EyeGray,
            contentDescription = if (visible) "隐藏密码" else "显示密码",
            modifier = Modifier.size(24.dp),
            tint = if (visible) PrimaryBlueDeep else Color(0xFF64738F),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainShell(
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
    var createFolderOpen by rememberSaveable { mutableStateOf(false) }
    var actionContext by remember { mutableStateOf<NodeActionContext?>(null) }
    var moveSheetOpen by rememberSaveable { mutableStateOf(false) }
    var moveTargetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var createUserOpen by rememberSaveable { mutableStateOf(false) }
    var quotaUser by remember { mutableStateOf<User?>(null) }
    var passwordUser by remember { mutableStateOf<User?>(null) }
    var pendingDownloadNode by remember { mutableStateOf<StorageNode?>(null) }
    var pendingArchiveNodeIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var aiChatOpen by rememberSaveable { mutableStateOf(false) }
    var pendingAiUploadTarget by remember { mutableStateOf<PendingAiUploadTarget?>(null) }
    var pendingAiComposerAttachments by remember { mutableStateOf<List<PendingAiComposerAttachment>>(emptyList()) }
    var pendingAiComposerAttachComplete by remember {
        mutableStateOf<((List<AiChatPendingAttachment>) -> Unit)?>(null)
    }
    val aiChatTransition = remember { Animatable(if (aiChatOpen) 1f else 0f) }

    LaunchedEffect(aiChatOpen) {
        onAiChatVisibilityChanged(aiChatOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onAiChatVisibilityChanged(false) }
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
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.uploadAvatar(uri)
        }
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
                onSearchFiles = viewModel::submitHomeFileSearch,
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
                onLoadMore = viewModel::loadMoreFiles,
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
            )

            AppTab.TRANSFERS -> TransferScreen(
                paddingValues = paddingValues,
                tasks = uiState.transfers,
                selectedTab = uiState.transferPanelTab,
                onTab = viewModel::selectTransferPanelTab,
                onCancel = viewModel::cancelTransfer,
                onRetry = viewModel::retryTransfer,
                onTogglePause = viewModel::toggleTransferPause,
            )

            AppTab.TEAM -> TeamScreen(
                paddingValues = paddingValues,
                team = uiState.team,
                currentUser = currentUser,
                onRefresh = viewModel::refreshCurrentTab,
                onCreateUser = { createUserOpen = true },
                onEditQuota = { quotaUser = it },
                onResetPassword = { passwordUser = it },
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
                onAvatar = { avatarLauncher.launch(arrayOf("image/*")) },
                onNickname = viewModel::updateNickname,
                onPassword = viewModel::changePassword,
                onSwitchBaseUrl = viewModel::switchBaseUrl,
                onCheckForUpdate = viewModel::checkForAppUpdateManually,
                onOpenUpdate = viewModel::openVersionUpdateDownload,
                onLogout = viewModel::logout,
                onCreateUser = { createUserOpen = true },
                onEditQuota = { quotaUser = it },
                onResetPassword = { passwordUser = it },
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
            onDismiss = { moveSheetOpen = false },
            onMove = {
                viewModel.moveSelectedNodes(moveTargetId) {
                    moveSheetOpen = false
                }
            },
        )
    }

    if (createUserOpen) {
        CreateUserDialog(
            creating = uiState.team.isCreatingUser,
            onDismiss = { createUserOpen = false },
            onCreate = { phone, nickname, password, role, quota ->
                viewModel.createUser(phone, nickname, password, role, quota) {
                    createUserOpen = false
                }
            },
        )
    }

    quotaUser?.let { user ->
        UpdateQuotaDialog(
            user = user,
            busy = uiState.team.quotaUserId == user.id,
            onDismiss = { quotaUser = null },
            onSubmit = { quota ->
                viewModel.updateUserQuota(user, quota) {
                    quotaUser = null
                }
            },
        )
    }

    passwordUser?.let { user ->
        ResetPasswordDialog(
            user = user,
            busy = uiState.team.passwordUserId == user.id,
            onDismiss = { passwordUser = null },
            onSubmit = { password ->
                viewModel.resetUserPassword(user, password) {
                    passwordUser = null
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
internal fun AliciaFloatingAdd(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .offset(x = (-9).dp, y = (-76).dp)
            .then(modifier)
            .shadow(6.dp, CircleShape, ambientColor = PrimaryBlue.copy(alpha = 0.24f), spotColor = PrimaryBlue.copy(alpha = 0.32f))
            .clip(CircleShape)
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        ReferenceIcon(ReferenceAsset.PlusBlue, "新增", Modifier.fillMaxSize().scale(1.04f))
    }
}

@Composable
internal fun AliciaBottomBar(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
    onOpenAi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val leftItems = listOf(
        AppTab.HOME to ("首页" to AliciaGlyph.Home),
        AppTab.FILES to ("文件" to AliciaGlyph.Folder),
    )
    val rightItems = listOf(
        AppTab.TRANSFERS to ("传输" to AliciaGlyph.Download),
        AppTab.ME to ("我的" to AliciaGlyph.Person),
    )
    val shape = remember { AiCradleNavigationShape() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 12.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.035f),
                spotColor = Color.Black.copy(alpha = 0.055f),
            )
            .border(0.6.dp, Color(0xFFE1E6EF), shape),
        color = Color.White,
        shape = shape,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(106.dp),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(66.dp)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leftItems.forEach { (tab, pair) ->
                    AliciaNavItem(
                        label = pair.first,
                        glyph = pair.second,
                        selected = selectedTab == tab,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                rightItems.forEach { (tab, pair) ->
                    AliciaNavItem(
                        label = pair.first,
                        glyph = pair.second,
                        selected = selectedTab == tab,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            AliciaAiNavItem(
                onClick = onOpenAi,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

private class AiCradleNavigationShape : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val baseTop = with(density) { 38.dp.toPx() }
        val topCorner = with(density) { 24.dp.toPx() }
        val shoulder = with(density) { 58.dp.toPx() }
        val center = size.width / 2f
        val path = Path().apply {
            moveTo(0f, baseTop + topCorner)
            quadraticBezierTo(0f, baseTop, topCorner, baseTop)
            lineTo(center - shoulder, baseTop)
            cubicTo(
                center - shoulder * 0.72f,
                baseTop,
                center - shoulder * 0.64f,
                0f,
                center,
                0f,
            )
            cubicTo(
                center + shoulder * 0.64f,
                0f,
                center + shoulder * 0.72f,
                baseTop,
                center + shoulder,
                baseTop,
            )
            lineTo(size.width - topCorner, baseTop)
            quadraticBezierTo(size.width, baseTop, size.width, baseTop + topCorner)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

@Composable
private fun AliciaAiNavItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 70 else 110),
        label = "ai-nav-press",
    )

    Column(
        modifier = modifier
            .width(82.dp)
            .padding(top = 8.dp)
            .scale(pressScale)
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_ai_nav_entry),
            contentDescription = "AI助手",
            modifier = Modifier.size(62.dp),
            contentScale = ContentScale.Fit,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Image(
            painter = painterResource(R.drawable.ai_assistant_wordmark),
            contentDescription = null,
            modifier = Modifier
                .width(64.dp)
                .height(23.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun AliciaNavItem(
    label: String,
    glyph: AliciaGlyph,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) PrimaryBlueDeep else Color(0xFF121826)
    val referenceAsset = navReferenceAsset(glyph) ?: ReferenceAsset.FolderBlack
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ReferenceIcon(
            asset = referenceAsset,
            contentDescription = label,
            modifier = Modifier.size(22.dp),
            tint = tint,
        )
        Text(
            label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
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
            currentFolderId = currentFolderId,
            currentFolderPath = currentFolderPath,
            modifier = modifier.graphicsLayer {
                translationY = conversationEnterDistance * (1f - transitionProgress)
            },
        )
    }
}

@Composable
internal fun AiChatPresentation(paddingValues: PaddingValues, content: @Composable (Modifier) -> Unit) {
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 16.dp
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
    ) {
        HomeAssistantArtwork(
            aiChatOpen = true,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(y = (-29).dp)
                .fillMaxWidth(),
        )
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.padding(horizontal = pageInset)) {
                HomeHeroHeader(height = 159.dp)
            }
            content(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
internal fun HomeScreen(
    paddingValues: PaddingValues,
    user: User,
    baseUrl: String,
    authToken: String,
    home: HomeUiState,
    onRefresh: () -> Unit,
    onOpenCategory: (StorageFileCategory?) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenRecentNode: (StorageNode) -> Unit,
    onSearchFiles: ((String) -> Unit)? = null,
) {
    var searchText by rememberSaveable { mutableStateOf<String?>(null) }
    val avatarUrl = remember(baseUrl, user.id, user.avatarUrl) { resolveUserAvatarUrl(baseUrl, user) }
    val overview = home.overview
    val usedBytes = overview?.usedBytes ?: user.usedBytes
    val totalBytes = overview?.totalSpaceBytes ?: user.storageQuotaBytes
    val recent = home.recentNodes.take(3)
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 16.dp

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(top = 2.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            HomeTopSection(
                user = user,
                avatarUrl = avatarUrl,
                usedBytes = usedBytes,
                totalBytes = totalBytes,
                pageInset = pageInset,
                onClick = onOpenFiles,
            )
        }

        item {
            Column(modifier = Modifier.padding(horizontal = pageInset)) {
                SectionHeader(
                    title = "文件分类",
                    actionAsset = if (onSearchFiles != null) ReferenceAsset.SearchGray else null,
                    actionDescription = "搜索全盘文件",
                    onAction = { searchText = if (searchText == null) "" else null },
                )
                if (searchText != null && onSearchFiles != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FilesSearchField(
                        value = searchText.orEmpty(),
                        searchActive = false,
                        placeholder = "搜索全盘文件",
                        onValueChange = { searchText = it },
                        onSearch = { onSearchFiles(searchText.orEmpty()) },
                        onClear = { searchText = "" },
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                HomeCategoryPanel(
                    onOpenCategory = onOpenCategory,
                    onOpenTrash = onOpenTrash,
                )
            }
        }

        item {
            Column(modifier = Modifier.padding(horizontal = pageInset)) {
                SectionHeader(
                    title = "最近文件",
                    actionAsset = ReferenceAsset.RefreshBlack,
                    actionDescription = "刷新",
                    onAction = onRefresh,
                )
                Spacer(modifier = Modifier.height(5.dp))
                when {
                    home.error != null -> ErrorCard(home.error, onRefresh)
                    home.recentNodes.isNotEmpty() -> HomeRecentPanel(
                        nodes = recent,
                        baseUrl = baseUrl,
                        authToken = authToken,
                        onOpenNode = onOpenRecentNode,
                    )
                    home.loading -> LoadingCard("正在加载最近文件")
                    else -> EmptyCard("暂无最近文件")
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(96.dp))
        }
    }
}

@Composable
private fun HomeTopSection(
    user: User,
    avatarUrl: String?,
    usedBytes: Long,
    totalBytes: Long?,
    pageInset: Dp,
    onClick: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        HomeAssistantArtwork(
            aiChatOpen = false,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(y = (-29).dp)
                .fillMaxWidth(),
        )

        Column(
            modifier = Modifier.padding(horizontal = pageInset),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HomeHeroHeader()
            HomeSpaceCard(
                user = user,
                avatarUrl = avatarUrl,
                usedBytes = usedBytes,
                totalBytes = totalBytes,
                onClick = onClick,
            )
        }
    }
}

@Composable
private fun HomeHeroHeader(height: Dp = 153.dp) {
    val narrow = LocalConfiguration.current.screenWidthDp < 360
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height),
    ) {
        Image(
            painter = painterResource(R.drawable.alicia_home_title),
            contentDescription = "Alicia 云盘，轻量文件工作台",
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 33.dp)
                .size(width = if (narrow) 124.dp else 143.dp, height = if (narrow) 56.dp else 65.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun HomeAssistantArtwork(
    aiChatOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.aspectRatio(HOME_ASSISTANT_ART_ASPECT_RATIO)) {
        HomeAssistantBackground(modifier = Modifier.matchParentSize())
        HomeAssistantPerson(
            aiChatOpen = aiChatOpen,
            modifier = Modifier.matchParentSize().then(
                if (aiChatOpen) {
                    Modifier
                } else {
                    Modifier.graphicsLayer {
                        // Keep the full waving pose visible below the scroll viewport's top edge.
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = 0.97f
                        scaleY = 0.97f
                        translationX = size.width * 0.068f
                        translationY = 10.dp.toPx()
                    }
                },
            ),
        )
    }
}

@Composable
private fun HomeAssistantBackground(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ai_assistant_home_background),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun HomeAssistantPerson(
    aiChatOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(
            if (aiChatOpen) {
                R.drawable.ai_assistant_home_person_wink_ok_static
            } else {
                R.drawable.ai_assistant_home_person_wave_static
            },
        ),
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun HomeSpaceCard(
    user: User,
    avatarUrl: String?,
    usedBytes: Long,
    totalBytes: Long?,
    onClick: () -> Unit,
) {
    val progressFraction = if (totalBytes != null && totalBytes > 0L) {
        (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val capacity = totalBytes?.takeIf { it > 0L }
    val shape = RoundedCornerShape(19.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                7.dp,
                shape,
                ambientColor = AliciaDesign.CapacityMiddle.copy(alpha = .18f),
                spotColor = AliciaDesign.CapacityMiddle.copy(alpha = .18f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(AliciaDesign.CapacityStart, AliciaDesign.CapacityMiddle, AliciaDesign.CapacityEnd)))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.border(1.dp, Color.White.copy(alpha = .7f), CircleShape).padding(1.dp)) {
            Avatar(url = avatarUrl, fallback = user.nickname, size = 43.dp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("我的空间", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                ReferenceIcon(
                    asset = ReferenceAsset.ChevronRightGray,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = Color.White,
                )
            }
            TransferProgressBar(
                progress = progressFraction,
                modifier = Modifier.fillMaxWidth(),
                color = AliciaDesign.CapacityFill,
                track = Color.White.copy(alpha = .30f),
                height = 5.dp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${formatBytes(usedBytes)} / ${capacity?.let(::formatBytes) ?: "无限制"}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                if (capacity != null) {
                    Text("可用 ${formatBytes((capacity - usedBytes).coerceAtLeast(0L))}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun HomeCategoryPanel(
    onOpenCategory: (StorageFileCategory?) -> Unit,
    onOpenTrash: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(20.dp)),
        color = Color.White,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                HomeCategoryItem("视频", ReferenceAsset.VideoColor) { onOpenCategory(StorageFileCategory.VIDEO) }
                HomeCategoryItem("相册", ReferenceAsset.PhotoColor) { onOpenCategory(StorageFileCategory.IMAGE) }
                HomeCategoryItem("文档", ReferenceAsset.DocumentColor) { onOpenCategory(StorageFileCategory.DOCUMENT) }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                HomeCategoryItem("音频", ReferenceAsset.AudioColor) { onOpenCategory(StorageFileCategory.AUDIO) }
                HomeCategoryItem("压缩包", ReferenceAsset.ArchiveColor) { onOpenCategory(StorageFileCategory.ARCHIVE) }
                HomeCategoryItem("回收站", ReferenceAsset.TrashGray, onClick = onOpenTrash)
            }
        }
    }
}

@Composable
private fun HomeCategoryItem(
    label: String,
    asset: ReferenceAsset,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(79.dp)
            .heightIn(min = 79.dp)
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically),
    ) {
        ReferenceIcon(
            asset = asset,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
        )
        Text(label, color = Ink, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun HomeRecentPanel(
    nodes: List<StorageNode>,
    baseUrl: String,
    authToken: String,
    onOpenNode: (StorageNode) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(22.dp)),
        color = Color.White,
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            nodes.forEachIndexed { index, node ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 48.dp), color = SoftLine)
                HomeRecentItem(
                    node = node,
                    baseUrl = baseUrl,
                    authToken = authToken,
                    onClick = { onOpenNode(node) },
                )
            }
        }
    }
}

@Composable
private fun HomeRecentItem(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 69.dp)
            .clip(RoundedCornerShape(12.dp))
            .noRippleClickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NodeThumbnailBox(
            node = node,
            baseUrl = baseUrl,
            authToken = authToken,
            modifier = Modifier.size(36.dp),
            shape = RoundedCornerShape(8.dp),
            backgroundColor = Color.Transparent,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = node.name,
                color = Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatHomeRecentMeta(node),
                color = Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun HeaderIconButton(
    asset: ReferenceAsset,
    contentDescription: String,
    onClick: () -> Unit,
    diameter: Dp = 44.dp,
) {
    var spinRequest by remember(asset) { mutableIntStateOf(0) }
    val rotation = remember(asset) { Animatable(0f) }

    LaunchedEffect(asset, spinRequest) {
        if (asset != ReferenceAsset.RefreshBlack || spinRequest == 0) {
            return@LaunchedEffect
        }
        rotation.snapTo(0f)
        rotation.animateTo(
            targetValue = 360f,
            animationSpec = tween(durationMillis = 650, easing = LinearEasing),
        )
        rotation.snapTo(0f)
    }

    Box(
        modifier = Modifier
            .size(diameter)
            .clip(RoundedCornerShape(14.dp))
            .noRippleClickable {
                if (asset == ReferenceAsset.RefreshBlack) {
                    spinRequest += 1
                }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (asset == ReferenceAsset.RefreshBlack) {
            ReferenceIcon(
                asset = ReferenceAsset.RefreshBlack,
                contentDescription = contentDescription,
                tint = PrimaryBlue,
                modifier = Modifier
                    .size(21.dp)
                    .rotate(rotation.value),
            )
        } else {
            ReferenceIcon(
                asset = asset,
                contentDescription = contentDescription,
                modifier = Modifier
                    .size(32.dp)
                    .scale(1.6f),
            )
        }
    }
}

private data class AliciaChipColors(
    val selectedFill: Color,
    val selectedOutline: Color,
    val unselectedFill: Color,
    val unselectedInk: Color,
)

private val DefaultAliciaChipColors = AliciaChipColors(
    selectedFill = SoftBlue,
    selectedOutline = PrimaryBlueDeep.copy(alpha = .55f),
    unselectedFill = Color(0xFFF4F6FA),
    unselectedInk = Ink,
)

@Composable
private fun AliciaChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: AliciaChipColors = DefaultAliciaChipColors,
) {
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(14.dp))
            .noRippleClickable(onClick = onClick)
            .border(
                width = 1.dp,
                color = if (selected) colors.selectedOutline else Color.Transparent,
                shape = RoundedCornerShape(14.dp),
            ),
        color = if (selected) colors.selectedFill else colors.unselectedFill,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = if (selected) PrimaryBlueDeep else colors.unselectedInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionAsset: ReferenceAsset? = null,
    actionDescription: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
        if (actionAsset != null && actionDescription != null && onAction != null) {
            HeaderIconButton(actionAsset, actionDescription, onAction, diameter = 33.dp)
        }
    }
}

@Composable
internal fun NodeThumbnailBox(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(14.dp),
    backgroundColor: Color = nodeThumbnailBackground(node),
    fallbackIconScale: Float = 1f,
) {
    val context = LocalContext.current
    val previewable = node.type == StorageNodeType.FILE && node.mimeType.orEmpty().startsWith("image/")
    val model = remember(baseUrl, authToken, node.id, previewable) {
        if (previewable && authToken.isNotBlank()) {
            ImageRequest.Builder(context)
                .data(storageFileDownloadUrl(baseUrl, node.id))
                .addHeader("Authorization", "Bearer $authToken")
                .crossfade(false)
                .build()
        } else {
            null
        }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = node.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { NodeThumbnailFallback(node, fallbackIconScale) },
                error = { NodeThumbnailFallback(node, fallbackIconScale) },
            )
        } else {
            NodeThumbnailFallback(node, fallbackIconScale)
        }
    }
}

@Composable
private fun NodeThumbnailFallback(node: StorageNode, iconScale: Float = 1f) {
    ReferenceIcon(
        asset = nodeReferenceAsset(node),
        contentDescription = null,
        modifier = Modifier
            .size(if (node.type == StorageNodeType.FOLDER) 40.dp else 36.dp)
            .scale(iconScale),
    )
}

@Composable
internal fun SelectionCircle(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    SelectionIndicator(
        selected = selected,
        modifier = modifier.noRippleClickable(onClick = onClick),
        size = size,
    )
}

@Composable
private fun SelectionIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
) {
    val borderColor = Color(0xFFCBD1DC)
    val fillColor = Color.White.copy(alpha = 0.68f)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            ReferenceIcon(
                asset = ReferenceAsset.CheckBlueCircle,
                contentDescription = "已选择",
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.9f),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(size - 3.dp)
                    .clip(CircleShape)
                    .background(fillColor)
                    .border(1.5.dp, borderColor, CircleShape),
            )
        }
    }
}

@Composable
internal fun TransferScreen(
    paddingValues: PaddingValues,
    tasks: List<TransferTask>,
    selectedTab: TransferPanelTab,
    onTab: (TransferPanelTab) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onTogglePause: (Long) -> Unit,
) {
    var statusFilter by rememberSaveable(selectedTab) { mutableStateOf(TransferStatusFilter.ALL) }
    var lastRetryId by rememberSaveable(selectedTab) { mutableStateOf<Long?>(null) }
    val narrow = LocalConfiguration.current.screenWidthDp < 360
    val pageInset = if (narrow) 12.dp else 19.dp
    val rowInset = if (narrow) 12.dp else 14.dp
    val tabTasks = tasks.filter {
        when (selectedTab) {
            TransferPanelTab.DOWNLOADS -> it.kind == TransferKind.DOWNLOAD
            TransferPanelTab.UPLOADS -> it.kind == TransferKind.UPLOAD
        }
    }
    val visibleTasks = tabTasks.filter { task ->
        when (statusFilter) {
            TransferStatusFilter.ALL -> true
            TransferStatusFilter.FINISHED -> task.status == TransferStatus.COMPLETED
            TransferStatusFilter.RUNNING -> task.isTransferActive()
            TransferStatusFilter.FAILED -> task.status == TransferStatus.FAILED
        }
    }
    val groupedTasks = visibleTasks.groupBy(::transferDayLabel)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = pageInset, top = 22.dp, end = pageInset, bottom = 126.dp),
    ) {
        item {
            Text("传输列表", modifier = Modifier.padding(bottom = 14.dp), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
        }
        item {
            TransferTabBar(selectedTab = selectedTab, onTab = onTab)
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 15.dp)) {
                item { TransferStatusButton("全部", statusFilter == TransferStatusFilter.ALL) { statusFilter = TransferStatusFilter.ALL } }
                item { TransferStatusButton("已完成", statusFilter == TransferStatusFilter.FINISHED) { statusFilter = TransferStatusFilter.FINISHED } }
                item { TransferStatusButton("进行中", statusFilter == TransferStatusFilter.RUNNING) { statusFilter = TransferStatusFilter.RUNNING } }
                item { TransferStatusButton("失败", statusFilter == TransferStatusFilter.FAILED) { statusFilter = TransferStatusFilter.FAILED } }
            }
        }
        if (visibleTasks.isEmpty()) {
            item {
                Spacer(Modifier.height(16.dp))
                TransferEmptyState(
                    when (statusFilter) {
                        TransferStatusFilter.ALL -> if (selectedTab == TransferPanelTab.DOWNLOADS) "暂无下载任务" else "暂无上传任务"
                        TransferStatusFilter.FINISHED -> "暂无已完成任务"
                        TransferStatusFilter.RUNNING -> "暂无进行中的任务"
                        TransferStatusFilter.FAILED -> if (tabTasks.any { task -> task.id == lastRetryId && task.isTransferActive() }) {
                            "已开始重试，可在「进行中」查看"
                        } else {
                            "暂无失败任务"
                        }
                    },
                )
            }
        } else {
            groupedTasks.forEach { (label, group) ->
                item {
                    Text(label, modifier = Modifier.padding(top = 14.dp, bottom = 11.dp), color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                itemsIndexed(group, key = { _, task -> task.id }) { index, task ->
                    TransferTaskCard(
                        task = task,
                        first = index == 0,
                        last = index == group.lastIndex,
                        inset = rowInset,
                        onCancel = { onCancel(task.id) },
                        onRetry = {
                            lastRetryId = task.id
                            onRetry(task.id)
                        },
                        onTogglePause = { onTogglePause(task.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferTabBar(
    selectedTab: TransferPanelTab,
    onTab: (TransferPanelTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnderlineTabButton(
            label = "上传",
            selected = selectedTab == TransferPanelTab.UPLOADS,
            onClick = { onTab(TransferPanelTab.UPLOADS) },
        )
        UnderlineTabButton(
            label = "下载",
            selected = selectedTab == TransferPanelTab.DOWNLOADS,
            onClick = { onTab(TransferPanelTab.DOWNLOADS) },
        )
    }
}

@Composable
internal fun UnderlineTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(48.dp)
            .fillMaxHeight()
            .noRippleClickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(label, color = if (selected) PrimaryBlueDeep else Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (selected) PrimaryBlueDeep else Color.Transparent),
        )
    }
}

@Composable
private fun TransferStatusButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(if (selected) AliciaDesign.OutlinedSelection else AliciaDesign.Neutral)
            .then(if (selected) Modifier.border(1.dp, AliciaDesign.OutlinedSelectionLine, shape) else Modifier)
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) PrimaryBlueDeep else Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun TransferEmptyState(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(message, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MeScreen(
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
            onLogout = onLogout,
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
}

@Composable
internal fun MeMainPage(
    paddingValues: PaddingValues,
    user: User,
    avatarUrl: String?,
    updatingAvatar: Boolean,
    baseUrl: String,
    onRefresh: () -> Unit,
    onAvatar: () -> Unit,
    onOpenPage: (MePage) -> Unit,
    onLogout: () -> Unit,
) {
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 16.dp
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = pageInset, top = 18.dp, end = pageInset, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("我的", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                }
                HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新", onRefresh)
            }
        }
        item {
            MeAccountCard(
                user = user,
                avatarUrl = avatarUrl,
                updatingAvatar = updatingAvatar,
                onAvatar = onAvatar,
                onOpenStorage = { onOpenPage(MePage.STORAGE) },
            )
        }
        item {
            MeMenuSection("账号设置") {
                MeListRow(ReferenceAsset.ProfileSettings, SoftBlue, "个人资料", "头像、昵称") { onOpenPage(MePage.PROFILE) }
                MeSectionDivider()
                MeListRow(ReferenceAsset.AccountSecurity, SoftBlue, "账号安全", "修改登录密码") { onOpenPage(MePage.SECURITY) }
            }
        }
        item {
            MeMenuSection("空间与服务") {
                if (user.isAdmin) {
                MeListRow(ReferenceAsset.EnvironmentSettings, Color(0xFFE5F6FF), "正式服务", baseUrl) { onOpenPage(MePage.ENVIRONMENT) }
                    MeSectionDivider()
                }
                MeListRow(ReferenceAsset.StorageDetails, SoftBlue, "空间详情", userUsageLabel(user)) { onOpenPage(MePage.STORAGE) }
                MeSectionDivider()
                MeListRow(ReferenceAsset.VersionUpdate, SoftBlue, "版本更新", "当前 ${BuildConfig.VERSION_NAME}") { onOpenPage(MePage.UPDATES) }
                if (user.isAdmin) {
                    MeSectionDivider()
                    MeListRow(ReferenceAsset.AccountManage, Color(0xFFE9F8F2), "账号管理", "用户、额度和密码") { onOpenPage(MePage.ADMIN) }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .addCardChrome(RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .noRippleClickable(onClick = onLogout),
                color = Color.White,
                shape = RoundedCornerShape(20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "退出登录",
                        color = Danger,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun MeAccountCard(
    user: User,
    avatarUrl: String?,
    updatingAvatar: Boolean,
    onAvatar: () -> Unit,
    onOpenStorage: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(26.dp))
            .clip(RoundedCornerShape(26.dp))
            .noRippleClickable(onClick = onOpenStorage),
        color = Color.White,
        shape = RoundedCornerShape(26.dp),
    ) {
        val total = user.storageQuotaBytes?.takeIf { it > 0 }
        Column(
            modifier = Modifier.heightIn(min = if (total == null) 0.dp else 198.dp).padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(url = avatarUrl, fallback = user.nickname, size = 60.dp, onClick = onAvatar)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(user.nickname, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(userAccountLabel(user), color = Muted, fontSize = 13.sp)
                }
                Surface(shape = RoundedCornerShape(999.dp), color = SoftBlue) {
                    Text(
                        if (updatingAvatar) "上传中" else if (user.isAdmin) "管理员" else "个人空间",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        color = Color(0xFF315686),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }
            Spacer(Modifier.height(15.dp))
            HorizontalDivider(color = SoftLine)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("已用空间", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(userUsageLabel(user), color = PrimaryBlueDeep, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(9.dp))
            MeStorageProgress(total?.let { user.usedBytes.toDouble().div(it).toFloat() } ?: 0f)
            if (total != null) {
                Spacer(Modifier.height(10.dp))
                val remaining = (user.remainingBytes ?: (total - user.usedBytes)).coerceAtLeast(0)
                Text(
                    "可用 ${formatBytes(remaining)}",
                    modifier = Modifier.align(Alignment.End),
                    color = Muted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun MeStorageProgress(progress: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFFE8EDF7)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(PrimaryBlueDeep),
        )
    }
}

@Composable
private fun MeMenuSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            color = Ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .addCardChrome(RoundedCornerShape(20.dp)),
            color = Color.White,
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp), content = content)
        }
    }
}

@Composable
private fun MeSectionDivider() {
    HorizontalDivider(Modifier.padding(start = 68.dp, end = 14.dp), color = SoftLine)
}

@Composable
private fun MeListRow(
    asset: ReferenceAsset,
    iconBackground: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(iconBackground),
            contentAlignment = Alignment.Center,
        ) {
            ReferenceIcon(
                asset = asset,
                contentDescription = null,
                modifier = Modifier.size(27.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ReferenceIcon(
            ReferenceAsset.ChevronRightGray,
            contentDescription = null,
            modifier = Modifier
                .size(24.dp)
                .scale(1.25f),
        )
    }
}

@Composable
private fun MePageScaffold(
    paddingValues: PaddingValues,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    cardBackground: Brush? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val inset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 18.dp
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = inset, top = 18.dp, end = inset, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AddTopBackButton(onClick = onBack)
                Column {
                    Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                    Text(subtitle, color = Muted, fontSize = 13.sp)
                }
            }
        }
        item {
            val shape = RoundedCornerShape(23.dp)
            val surface = if (cardBackground == null) {
                Modifier.addCardChrome(shape).background(PanelWhite, shape)
            } else {
                Modifier.background(cardBackground, shape)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .then(surface)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun MeProfilePage(
    paddingValues: PaddingValues,
    nickname: String,
    updating: Boolean,
    avatarUrl: String?,
    user: User,
    onBack: () -> Unit,
    onAvatar: () -> Unit,
    onNicknameChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    MePageScaffold(paddingValues, "个人资料", "头像和昵称", onBack) {
        Box(
            modifier = Modifier.align(Alignment.CenterHorizontally)
                .size(90.dp)
                .background(Color(0xFFE1EFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Avatar(url = avatarUrl, fallback = user.nickname, size = 86.dp, onClick = onAvatar)
        }
        AddActionButton(
            label = if (updating) "头像上传中" else "更换头像",
            onClick = onAvatar,
            modifier = Modifier.fillMaxWidth(),
            primary = false,
            enabled = !updating,
            style = DetailControlStyle,
        )
        AddTextField(
            value = nickname,
            onValueChange = onNicknameChange,
            label = "昵称",
            style = DetailControlStyle,
            placeholder = "请输入昵称",
            modifier = Modifier.fillMaxWidth(),
            enabled = !updating,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!updating) onSave() }),
        )
        AddActionButton(
            label = if (updating) "保存中" else "保存昵称",
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            enabled = !updating && nickname.isNotBlank(),
            style = DetailControlStyle,
        )
    }
}

@Composable
internal fun MeSecurityPage(
    paddingValues: PaddingValues,
    oldPassword: String,
    newPassword: String,
    changing: Boolean,
    onBack: () -> Unit,
    onOldPasswordChange: (String) -> Unit,
    onNewPasswordChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    MePageScaffold(paddingValues, "账号安全", "修改登录密码", onBack) {
        AddTextField(
            value = oldPassword,
            onValueChange = onOldPasswordChange,
            label = "当前密码",
            style = DetailControlStyle,
            placeholder = "请输入当前密码",
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !changing,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Next,
            ),
        )
        AddTextField(
            value = newPassword,
            onValueChange = onNewPasswordChange,
            label = "新密码",
            style = DetailControlStyle,
            placeholder = "请输入新密码",
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !changing,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { if (!changing) onSave() }),
        )
        AddActionButton(
            label = if (changing) "修改中" else "修改密码",
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            enabled = !changing && oldPassword.isNotBlank() && newPassword.isNotBlank(),
            style = DetailControlStyle,
        )
    }
}

@Composable
private fun MeEnvironmentPage(
    paddingValues: PaddingValues,
    baseUrl: String,
    onBack: () -> Unit,
    onSwitchBaseUrl: (String) -> Unit,
) {
    MePageScaffold(paddingValues, "正式服务接入", "当前 API 服务", onBack) {
        Text(baseUrl, color = Muted, fontSize = 12.sp)
        Button(
            onClick = { onSwitchBaseUrl(MAINLAND_BASE_URL) },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (baseUrl == MAINLAND_BASE_URL) PrimaryBlueDeep else Color(0xFFEAF2FF),
                contentColor = if (baseUrl == MAINLAND_BASE_URL) Color.White else PrimaryBlueDeep,
            ),
        ) { Text("正式服务") }
    }
}

@Composable
internal fun MeStoragePage(
    paddingValues: PaddingValues,
    user: User,
    onBack: () -> Unit,
) {
    val quota = user.storageQuotaBytes
    val percent = formatPercent(user.usedBytes, quota)
    val progress = quota?.takeIf { it > 0L }?.let {
        (user.usedBytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat()
    } ?: 0f
    MePageScaffold(
        paddingValues,
        "空间详情",
        "容量使用情况",
        onBack,
        cardBackground = Brush.horizontalGradient(
            0f to AliciaDesign.CapacityStart,
            .52f to AliciaDesign.CapacityMiddle,
            1f to AliciaDesign.CapacityEnd,
        ),
    ) {
        Text(userUsageLabel(user), color = Color.White, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
        TransferProgressBar(
            progress = progress,
            modifier = Modifier.fillMaxWidth()
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) },
            color = AliciaDesign.CapacityFill,
            track = Color(0xFF7585E1),
            height = 8.dp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "已用 ${formatBytes(user.usedBytes)}",
                modifier = Modifier.weight(1f),
                color = Color(0xFFF1F6FF),
                fontSize = 14.sp,
            )
            Text(
                quota?.let { "$percent% / ${formatBytes(it)}" } ?: "无限制",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
internal fun MeUpdatePage(
    paddingValues: PaddingValues,
    state: VersionUpdateUiState,
    onBack: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onOpenUpdate: () -> Unit,
) {
    MePageScaffold(paddingValues, "版本更新", "检查应用版本", onBack) {
        Column {
            Text("当前版本", color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(14.dp))
            Text(state.currentVersionName, color = Ink, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = SoftLine)
            Spacer(Modifier.height(7.dp))
            Text("版本更新内容", color = Ink, fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            text = when {
                state.checking && state.releaseNotes.isBlank() -> "正在获取版本更新内容..."
                state.releaseNotes.isBlank() -> "暂无版本更新内容"
                else -> state.releaseNotes
            },
            color = Muted,
            fontSize = 12.5.sp,
            lineHeight = 20.sp,
        )
        if (state.downloading) {
            UpdateDownloadProgress(state.downloadProgress)
        }
        AddActionButton(
            label = when {
                state.downloading -> "下载安装中"
                state.checking -> "检查中"
                state.updateAvailable -> "立即更新"
                else -> "检查更新"
            },
            onClick = if (state.updateAvailable) onOpenUpdate else onCheckForUpdate,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            enabled = !state.checking && !state.downloading,
            style = DetailControlStyle,
        )
    }
}

@Composable
private fun MeAdminPage(
    paddingValues: PaddingValues,
    team: TeamUiState,
    currentUser: User,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onCreateUser: () -> Unit,
    onEditQuota: (User) -> Unit,
    onResetPassword: (User) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AddTopBackButton(onClick = onBack)
                Column(modifier = Modifier.weight(1f)) {
                    Text("账号管理", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                    Text("当前账号：${currentUser.nickname}", color = Muted, fontSize = 13.sp)
                }
                HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新", onRefresh)
            }
        }
        item {
            Button(
                onClick = onCreateUser,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryBlueDeep,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ManageAccounts,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("新建账号", fontWeight = FontWeight.ExtraBold)
            }
        }
        when {
            team.loading -> item { LoadingCard("正在加载账号") }
            team.error != null -> item { ErrorCard(team.error, onRefresh) }
            team.users.isEmpty() -> item { EmptyCard("暂无账号") }
            else -> items(team.users, key = { it.id }) { itemUser ->
                UserCard(
                    user = itemUser,
                    busy = team.quotaUserId == itemUser.id || team.passwordUserId == itemUser.id,
                    onEditQuota = { onEditQuota(itemUser) },
                    onResetPassword = { onResetPassword(itemUser) },
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.addCardChrome(RoundedCornerShape(22.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun TeamScreen(
    paddingValues: PaddingValues,
    team: TeamUiState,
    currentUser: User,
    onRefresh: () -> Unit,
    onCreateUser: () -> Unit,
    onEditQuota: (User) -> Unit,
    onResetPassword: (User) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("账号管理", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("当前账号：${currentUser.nickname}", color = Muted, fontSize = 12.sp)
                }
                HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新", onRefresh)
            }
        }

        item {
            Button(
                onClick = onCreateUser,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryBlueDeep,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ManageAccounts,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("新建账号", fontWeight = FontWeight.ExtraBold)
            }
        }

        item {
            when {
                team.loading -> LoadingCard("正在加载账号")
                team.error != null -> ErrorCard(team.error, onRefresh)
                team.users.isEmpty() -> EmptyCard("暂无账号")
                else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    team.users.forEach { user ->
                        UserCard(
                            user = user,
                            busy = team.quotaUserId == user.id || team.passwordUserId == user.id,
                            onEditQuota = { onEditQuota(user) },
                            onResetPassword = { onResetPassword(user) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UploadSheet(
    onDismiss: () -> Unit,
    onUploadSystem: (SystemUploadCategory) -> Unit,
    onUploadFolder: () -> Unit,
    onCreateFolder: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ScreenBackground,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFD7DBE5)),
            )
            Text("选择上传内容", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    UploadChoiceTile("相册", ReferenceAsset.PhotoColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.MEDIA)
                    }
                    UploadChoiceTile("文档", ReferenceAsset.DocumentColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.DOCUMENTS)
                    }
                    UploadChoiceTile("压缩包", ReferenceAsset.ArchiveColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.ARCHIVES)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    UploadChoiceTile("音频", ReferenceAsset.AudioColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.AUDIO)
                    }
                    UploadChoiceTile("其他文件", ReferenceAsset.UploadFileBlue, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.OTHER)
                    }
                    UploadChoiceTile("文件夹", ReferenceAsset.FolderSolidBlue, Modifier.weight(1f)) {
                        onUploadFolder()
                    }
                }
                UploadChoiceTile(
                    label = "新建云盘文件夹",
                    asset = ReferenceAsset.NewFolderBlue,
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = true,
                    onClick = onCreateFolder,
                )
            }
        }
    }
}

@Composable
private fun UploadChoiceTile(
    label: String,
    asset: ReferenceAsset,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .height(117.dp)
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick)
            .border(1.dp, if (highlighted) Color(0xFFDCE8FA) else SoftLine, RoundedCornerShape(18.dp)),
        color = if (highlighted) Color(0xFFF9FBFF) else PanelWhite,
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.padding(top = 21.dp, start = 3.dp, end = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                val size = when (asset) {
                    ReferenceAsset.FolderSolidBlue -> 54.dp
                    ReferenceAsset.NewFolderBlue -> 52.dp
                    ReferenceAsset.UploadFileBlue -> 45.dp
                    else -> 48.dp
                }
                ReferenceIcon(asset, contentDescription = null, modifier = Modifier.requiredSize(size))
            }
            Spacer(Modifier.height(8.dp))
            Text(label, color = if (highlighted) PrimaryBlueDeep else Ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun UserCard(
    user: User,
    busy: Boolean,
    onEditQuota: () -> Unit,
    onResetPassword: () -> Unit,
) {
    Card(
        modifier = Modifier.addCardChrome(RoundedCornerShape(22.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(url = null, fallback = user.nickname, size = 48.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(user.nickname, color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("${userAccountLabel(user)} · ${formatRole(user.role)}", color = Muted, fontSize = 12.sp)
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
            Text(userUsageLabel(user), color = Muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onEditQuota,
                    enabled = !busy && !user.isAdmin,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("额度") }
                OutlinedButton(
                    onClick = onResetPassword,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("重置密码") }
            }
        }
    }
}

@Composable
private fun CreateFolderDialog(
    creating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    CreateFolderNameDialog(
        creating = creating,
        onDismiss = onDismiss,
        onCreate = onCreate,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NodeActionSheet(
    target: NodeActionContext,
    busy: Boolean,
    onDismiss: () -> Unit,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
) {
    val node = target.node
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                NodeIcon(node)
                Column(modifier = Modifier.weight(1f)) {
                    Text(node.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(formatNodeMeta(node), color = Muted, fontSize = 12.sp)
                }
            }
            if (busy) {
                LoadingCard("正在处理")
            } else if (target.isTrashMode) {
                SheetActionButton("恢复", "还原到原目录", onRestore)
                SheetActionButton("彻底删除", "删除后无法恢复", onDeleteForever, danger = true)
            } else {
                if (node.type == StorageNodeType.FILE) {
                    SheetActionButton("预览", "查看支持的文件类型", onPreview)
                    SheetActionButton("下载", "保存到设备目录", onDownload)
                } else {
                    SheetActionButton("下载文件夹", "打包为 ZIP 保存", onDownload)
                }
                SheetActionButton("分享", "生成访问链接", onShare)
                SheetActionButton("重命名", "修改文件或文件夹名称", onRename)
                SheetActionButton("移动", "移动到其他目录", onMove)
                SheetActionButton("移入回收站", "稍后可以恢复", onTrash, danger = true)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoveTargetSheet(
    explorer: ExplorerUiState,
    selectedTargetId: Long?,
    onSelect: (Long?) -> Unit,
    onDismiss: () -> Unit,
    onMove: () -> Unit,
) {
    val inset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 18.dp
    val rowShape = RoundedCornerShape(15.dp)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ScreenBackground,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp),
        scrimColor = Color(0x590F172A),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.866f)
                .navigationBarsPadding()
                .padding(start = inset, end = inset, top = 22.dp, bottom = 22.dp),
        ) {
            Spacer(
                Modifier.align(Alignment.CenterHorizontally)
                    .size(width = 32.dp, height = 4.dp)
                    .background(Color(0xFFA9B5C9), CircleShape),
            )
            Spacer(Modifier.height(42.dp))
            Text("选择移动位置", fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, color = Ink)
            Spacer(Modifier.height(12.dp))
            AliciaChip(
                label = "根目录",
                selected = selectedTargetId == null,
                onClick = { onSelect(null) },
                colors = OutlinedAliciaChipColors,
            )
            Spacer(Modifier.height(13.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (explorer.moveTargetLoading) {
                    LoadingCard("正在加载文件夹")
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 12.dp),
                    ) {
                        items(explorer.moveTargetFolders, key = { it.id }) { folder ->
                            val selected = selectedTargetId == folder.id
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .noRippleClickable { onSelect(folder.id) },
                                color = if (selected) AliciaDesign.OutlinedSelection else PanelWhite,
                                shape = rowShape,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (selected) AliciaDesign.OutlinedSelectionLine else SoftLine,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ReferenceIcon(ReferenceAsset.FolderSolidBlue, null, Modifier.size(24.dp))
                                    Text(
                                        folder.name,
                                        modifier = Modifier.weight(1f),
                                        color = Ink,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (selected) SelectionIndicator(selected = true)
                                }
                            }
                        }
                    }
                }
            }
            AddActionButton(
                label = "移动到这里",
                onClick = onMove,
                primary = true,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                style = DetailControlStyle,
            )
        }
    }
}

@Composable
private fun CreateUserDialog(
    creating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, String, String, UserRole, String) -> Unit,
) {
    var phone by rememberSaveable { mutableStateOf("") }
    var nickname by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf(UserRole.USER) }
    var quota by rememberSaveable { mutableStateOf("10") }

    AdminFormDialog(
        title = "新建账号",
        subtitle = "配置登录账号、角色和云盘额度",
        onDismiss = { if (!creating) onDismiss() },
        content = {
            AddTextField(
                value = phone,
                onValueChange = { phone = it },
                label = "手机号",
                placeholder = "请输入手机号",
                enabled = !creating,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
            )
            AddTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = "昵称",
                placeholder = "请输入昵称",
                enabled = !creating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            AddTextField(
                value = password,
                onValueChange = { password = it },
                label = "初始密码",
                placeholder = "请输入初始密码",
                enabled = !creating,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                AliciaChip(
                    label = "普通用户",
                    selected = role == UserRole.USER,
                    onClick = { role = UserRole.USER },
                    modifier = Modifier.weight(1f),
                )
                AliciaChip(
                    label = "管理员",
                    selected = role == UserRole.ADMIN,
                    onClick = { role = UserRole.ADMIN },
                    modifier = Modifier.weight(1f),
                )
            }
            if (role == UserRole.USER) {
                AddTextField(
                    value = quota,
                    onValueChange = { quota = it },
                    label = "空间额度 GB",
                    placeholder = "例如 10",
                    enabled = !creating,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        footer = {
            AddActionButton(
                label = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                primary = false,
                enabled = !creating,
            )
            AddActionButton(
                label = if (creating) "创建中" else "创建",
                onClick = { onCreate(phone, nickname, password, role, quota) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !creating,
            )
        },
    )
}

@Composable
private fun UpdateQuotaDialog(
    user: User,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var quota by rememberSaveable(user.id) { mutableStateOf(formatGigabytesInput(user.storageQuotaBytes ?: 0L)) }
    AdminFormDialog(
        title = "调整额度",
        subtitle = user.nickname,
        onDismiss = { if (!busy) onDismiss() },
        content = {
            AddTextField(
                value = quota,
                onValueChange = { quota = it },
                label = "空间额度 GB",
                placeholder = "例如 10",
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        footer = {
            AddActionButton(
                label = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                primary = false,
                enabled = !busy,
            )
            AddActionButton(
                label = if (busy) "保存中" else "保存",
                onClick = { onSubmit(quota) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !busy,
            )
        },
    )
}

@Composable
private fun ResetPasswordDialog(
    user: User,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var password by rememberSaveable(user.id) { mutableStateOf("") }
    AdminFormDialog(
        title = "重置密码",
        subtitle = user.nickname,
        onDismiss = { if (!busy) onDismiss() },
        content = {
            AddTextField(
                value = password,
                onValueChange = { password = it },
                label = "新密码",
                placeholder = "请输入新密码",
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        },
        footer = {
            AddActionButton(
                label = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                primary = false,
                enabled = !busy,
            )
            AddActionButton(
                label = if (busy) "重置中" else "重置",
                onClick = { onSubmit(password) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !busy,
            )
        },
    )
}

@Composable
private fun AdminFormDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
    footer: @Composable RowScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .heightIn(max = 640.dp)
                .addCardChrome(shape)
                .clip(shape)
                .background(Color.White)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(title, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(subtitle, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = footer,
            )
        }
    }
}

@Composable
private fun TransferTaskCard(
    task: TransferTask,
    first: Boolean,
    last: Boolean,
    inset: Dp,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onTogglePause: () -> Unit,
) {
    val failed = task.status == TransferStatus.FAILED
    val active = task.status == TransferStatus.RUNNING
    val shape = groupedCardShape(first, last)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PanelWhite)
            .groupedCardOutline(first, last)
            .padding(horizontal = inset),
    ) {
        if (!first) {
            Spacer(
                Modifier.fillMaxWidth().padding(start = 57.dp, end = 36.dp)
                    .height(1.dp).background(SoftLine),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 69.dp).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransferTaskThumbnail(task)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    task.title,
                    color = Ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (failed) {
                        Text("失败", color = Danger, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                        Text(
                            task.errorMessage?.takeIf { it.isNotBlank() }?.let { "· $it" } ?: "",
                            modifier = Modifier.weight(1f), color = Muted, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (task.kind == TransferKind.DOWNLOAD || task.canRetryUpload) {
                            TransferRowAction(if (task.cancelPending) "重试取消" else "重试", ReferenceAsset.RetryBlue, onRetry)
                        }
                    } else if (active) {
                        val detail = when {
                            task.cancelPending -> "等待取消"
                            task.paused -> "已暂停"
                            task.bytesPerSecond != null -> "${formatBytes(task.bytesPerSecond).replace(".0 ", " ")}/s"
                            else -> "进行中"
                        }
                        Text(
                            text = buildAnnotatedString {
                                append(transferBytesLabel(task, compact = true))
                                append(" · ")
                                withStyle(SpanStyle(
                                    color = if (task.paused) Muted else Ink,
                                    fontWeight = if (task.paused) FontWeight.Normal else FontWeight.SemiBold,
                                )) { append(detail) }
                            },
                            modifier = Modifier.weight(1f),
                            color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (!task.cancelPending) TransferRowAction(
                            label = if (task.paused) "继续" else "暂停",
                            asset = if (task.paused) ReferenceAsset.PlayBlack else ReferenceAsset.PauseBlack,
                            onClick = onTogglePause,
                        )
                    } else {
                        Text(
                            transferBytesLabel(task), modifier = Modifier.weight(1f),
                            color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(transferStatusLabel(task.status), color = Muted, fontSize = 11.sp)
                    }
                }
                TransferProgressBar(
                    progress = transferProgressFraction(task),
                    modifier = Modifier.fillMaxWidth(),
                    color = if (failed || task.paused || task.status == TransferStatus.CANCELED) AliciaDesign.InactiveProgress else PrimaryBlueDeep,
                )
            }
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .noRippleClickable(enabled = !task.cancelPending && (task.isTransferActive() || task.canRetryUpload), onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                ReferenceIcon(
                    ReferenceAsset.MoreBlack,
                    contentDescription = if (task.isTransferActive() || task.canRetryUpload) "取消任务" else "任务操作",
                    modifier = Modifier.size(19.dp),
                    opacity = if (task.isTransferActive() || task.canRetryUpload) 1f else 0.62f,
                )
            }
        }
    }
}

private val GroupedCardCorner = 18.dp

internal fun groupedCardShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) GroupedCardCorner else 0.dp,
    topEnd = if (first) GroupedCardCorner else 0.dp,
    bottomStart = if (last) GroupedCardCorner else 0.dp,
    bottomEnd = if (last) GroupedCardCorner else 0.dp,
)

internal fun Modifier.groupedCardOutline(first: Boolean, last: Boolean): Modifier = drawWithContent {
    drawContent()
    val strokeWidth = 1.dp.toPx()
    val inset = strokeWidth / 2
    val radius = GroupedCardCorner.toPx()
    // Extend the outline past shared row boundaries so only the outer card edges are drawn.
    val top = if (first) inset else -radius
    val bottom = if (last) size.height - inset else size.height + radius
    clipRect {
        drawRoundRect(
            color = SoftLine,
            topLeft = Offset(inset, top),
            size = Size(size.width - strokeWidth, bottom - top),
            cornerRadius = CornerRadius(radius - inset),
            style = Stroke(strokeWidth),
        )
    }
}

@Composable
private fun TransferTaskThumbnail(task: TransferTask) {
    val extension = task.title.substringAfterLast('.', "").lowercase()
    val previewUri = (task.sourceUri ?: task.destinationUri).takeIf {
        extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    }
    Box(
        modifier = Modifier.size(45.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (previewUri != null) {
            SubcomposeAsyncImage(
                model = previewUri,
                contentDescription = task.title,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(9.dp)),
                contentScale = ContentScale.Crop,
                loading = { TransferTaskFallback(task) },
                error = { TransferTaskFallback(task) },
            )
        } else {
            TransferTaskFallback(task)
        }
    }
}

@Composable
private fun TransferTaskFallback(task: TransferTask) {
    ReferenceIcon(
        asset = transferTaskReferenceAsset(task),
        contentDescription = null,
        modifier = Modifier.size(34.dp),
    )
}

@Composable
internal fun TransferProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = PrimaryBlueDeep,
    track: Color = AliciaDesign.Neutral,
    height: Dp = 4.dp,
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(track),
    ) {
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(color),
            )
        }
    }
}

@Composable
private fun TransferRowAction(label: String, asset: ReferenceAsset, onClick: () -> Unit) {
    Row(
        modifier = Modifier.noRippleClickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReferenceIcon(asset, contentDescription = null, modifier = Modifier.size(13.dp), tint = PrimaryBlueDeep)
        Text(label, color = PrimaryBlueDeep, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun PreviewDialog(
    state: FilePreviewState,
    onDismiss: () -> Unit,
) {
    if (!state.visible) {
        return
    }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(state.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            when {
                state.loading -> LoadingCard("正在加载预览")
                state.error != null -> Text(state.error, color = Danger)
                state.kind == PreviewKind.TEXT -> SelectionContainer {
                    Text(
                        text = state.textContent.ifBlank { "文件内容为空。" },
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        color = Ink,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
                state.kind == PreviewKind.IMAGE && !state.previewUrl.isNullOrBlank() -> SubcomposeAsyncImage(
                    model = state.previewUrl,
                    contentDescription = state.fileName,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentScale = ContentScale.Fit,
                    loading = { LoadingCard("正在加载图片") },
                    error = { ErrorCard("图片预览加载失败，请下载查看。", onDismiss) },
                )
                state.kind == PreviewKind.PDF && !state.localFilePath.isNullOrBlank() -> PdfPreviewContent(state.localFilePath)
                state.kind == PreviewKind.VIDEO || state.kind == PreviewKind.AUDIO -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("此类型建议使用系统播放器打开。", color = Muted)
                    if (!state.previewUrl.isNullOrBlank()) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.previewUrl)))
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("打开预览链接")
                        }
                    }
                }
                else -> Text("当前文件暂不支持内置预览，请先下载查看。", color = Muted)
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun IncomingSharePage(
    state: IncomingShareUiState,
    loggedIn: Boolean,
    baseUrl: String,
    authToken: String,
    onDismiss: () -> Unit,
    onContinueLogin: () -> Unit,
    onVerifyPassword: (String) -> Unit,
    onToggleFolder: (Long) -> Unit,
    onToggleNode: (Long) -> Unit,
    onOpenSaveTarget: () -> Unit,
    onCloseSaveTarget: () -> Unit,
    onSelectSaveTarget: (Long?) -> Unit,
    onSave: () -> Unit,
) {
    var password by rememberSaveable(state.activeShareCode) { mutableStateOf("") }
    val status = state.status
    val detail = state.detail
    val selectedBytes = remember(detail, state.selectedNodeIds) {
        detail?.let { selectedShareBytes(it.items, state.selectedNodeIds) } ?: 0L
    }
    val totalBytes = remember(detail) {
        detail?.items?.filter { it.type == StorageNodeType.FILE }?.sumOf { it.size } ?: 0L
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground),
    ) {
        val showSaveDock = detail != null && detail.allowSave
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                top = 10.dp,
                end = 20.dp,
                bottom = if (showSaveDock) 132.dp else 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                IncomingShareHeader(
                    title = status?.title ?: detail?.title ?: "分享内容",
                    onBack = onDismiss,
                )
            }
            when {
                state.statusLoading || state.detailLoading -> item { LoadingCard("正在加载分享") }
                state.error != null -> item { ErrorCard(state.error, onDismiss) }
                status != null && !status.available -> item { ErrorCard(status.reason ?: "分享链接不可用", onDismiss) }
                !loggedIn && !state.loginPromptDismissed -> item {
                    Surface(
                        modifier = Modifier.addCardChrome(RoundedCornerShape(20.dp)),
                        color = Color.White,
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("请先登录后查看和保存分享内容。", color = Ink, fontWeight = FontWeight.SemiBold)
                            IncomingSharePrimaryButton(
                                label = "我知道了",
                                enabled = true,
                                onClick = onContinueLogin,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                status?.requiresPassword == true && state.shareAccessToken.isNullOrBlank() -> item {
                    IncomingSharePasswordPanel(
                        password = password,
                        onPasswordChange = { password = it },
                        checking = state.passwordChecking,
                        error = state.passwordError,
                        onVerify = { onVerifyPassword(password) },
                    )
                }
                detail != null -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (detail.allowSave) "已选 ${state.selectedNodeIds.size} 项" else "共 ${detail.items.size} 项",
                                color = Ink,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "共 ${formatBytes(if (state.selectedNodeIds.isNotEmpty()) selectedBytes else totalBytes)}",
                                color = Muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    item {
                        ShareNodeTree(
                            items = detail.items,
                            rootNodeIds = detail.rootNodeIds,
                            expandedFolderIds = state.expandedFolderIds,
                            selectedNodeIds = state.selectedNodeIds,
                            allowSave = detail.allowSave,
                            baseUrl = baseUrl,
                            authToken = authToken,
                            onToggleFolder = onToggleFolder,
                            onToggleNode = onToggleNode,
                        )
                    }
                    if (detail.allowSave) {
                        item {
                            IncomingShareSaveTargetPanel(
                                state = state,
                                onOpen = onOpenSaveTarget,
                            )
                        }
                    }
                }
            }
        }

        if (showSaveDock) {
            IncomingShareSaveDock(
                state = state,
                loggedIn = loggedIn,
                onSave = onSave,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (state.saveTargetPickerOpen) {
        IncomingShareSaveTargetSheet(
            state = state,
            onDismiss = onCloseSaveTarget,
            onSelect = onSelectSaveTarget,
        )
    }
}

@Composable
private fun IncomingSharePromptDialog(
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 14.dp,
                        shape = RoundedCornerShape(24.dp),
                        ambientColor = Color.Black.copy(alpha = 0.045f),
                        spotColor = Color.Black.copy(alpha = 0.075f),
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = "发现分享链接",
                    color = Ink,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "检测到 Alicia 云盘分享链接，是否查看？",
                    color = Muted,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IncomingShareSecondaryButton(
                        label = "暂不查看",
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                    )
                    IncomingSharePrimaryButton(
                        label = "查看",
                        enabled = true,
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingShareHeader(
    title: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .noRippleClickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            ReferenceIcon(
                ReferenceAsset.BackBlack,
                "返回",
                Modifier
                    .size(38.dp)
                    .scale(1.22f),
            )
        }
        Text(
            title,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            color = Ink,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun IncomingSharePasswordPanel(
    password: String,
    onPasswordChange: (String) -> Unit,
    checking: Boolean,
    error: String?,
    onVerify: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(20.dp)),
        color = Color.White,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("请输入提取码", fontWeight = FontWeight.Bold, color = Ink, fontSize = 18.sp)
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = { Text("提取码") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PrimaryBlueDeep,
                    unfocusedBorderColor = SoftLine,
                    focusedLabelColor = PrimaryBlueDeep,
                    cursorColor = PrimaryBlueDeep,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = Danger, fontSize = 12.sp) }
            IncomingSharePrimaryButton(
                label = if (checking) "校验中" else "查看分享",
                enabled = !checking,
                onClick = onVerify,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun IncomingShareSaveTargetPanel(
    state: IncomingShareUiState,
    onOpen: () -> Unit,
) {
    val selectedFolder = state.saveTargetFolders.firstOrNull { it.id == state.saveTargetParentId }
    val targetTitle = selectedFolder?.name ?: "我的云盘"
    val targetSubtitle = if (selectedFolder == null) "根目录" else "选定文件夹"
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("保存到", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .addCardChrome(RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .noRippleClickable(onClick = onOpen),
            color = Color.White,
            shape = RoundedCornerShape(18.dp),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ReferenceIcon(
                        asset = if (selectedFolder == null) ReferenceAsset.CloudUploadBlue else ReferenceAsset.FolderSolidBlue,
                        contentDescription = null,
                        modifier = Modifier
                            .size(44.dp)
                            .scale(1.28f),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(targetTitle, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(targetSubtitle, color = Muted, fontSize = 12.sp)
                }
                SelectionIndicator(selected = true)
            }
        }
    }
}

@Composable
private fun IncomingShareSaveDock(
    state: IncomingShareUiState,
    loggedIn: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = loggedIn && state.selectedNodeIds.isNotEmpty() && !state.saving
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), ambientColor = Color.Black.copy(alpha = 0.025f), spotColor = Color.Black.copy(alpha = 0.04f)),
        color = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 16.dp),
        ) {
            IncomingSharePrimaryButton(
                label = when {
                    state.saving -> "保存中"
                    !loggedIn -> "登录后保存"
                    else -> "保存选中"
                },
                enabled = enabled,
                onClick = onSave,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IncomingShareSaveTargetSheet(
    state: IncomingShareUiState,
    onDismiss: () -> Unit,
    onSelect: (Long?) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ScreenBackground,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFD1D5DE)),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("保存到", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IncomingShareTargetRow(
                    title = "我的云盘",
                    subtitle = "根目录",
                    asset = ReferenceAsset.CloudUploadBlue,
                    selected = state.saveTargetParentId == null,
                    onClick = { onSelect(null) },
                )
                if (state.saveTargetLoading) {
                    LoadingCard("正在加载文件夹")
                } else {
                    state.saveTargetFolders.forEach { folder ->
                        IncomingShareTargetRow(
                            title = folder.name,
                            subtitle = "文件夹",
                            asset = ReferenceAsset.FolderSolidBlue,
                            selected = state.saveTargetParentId == folder.id,
                            onClick = { onSelect(folder.id) },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IncomingShareSecondaryButton(
                    label = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                IncomingSharePrimaryButton(
                    label = "确定",
                    enabled = true,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun IncomingShareTargetRow(
    title: String,
    subtitle: String,
    asset: ReferenceAsset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .noRippleClickable(onClick = onClick),
        color = if (selected) Color(0xFFEFF6FF) else Color.White,
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) PrimaryBlueDeep.copy(alpha = 0.42f) else SoftLine),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(50.dp),
                contentAlignment = Alignment.Center,
            ) {
                ReferenceIcon(
                    asset,
                    null,
                    Modifier
                        .size(42.dp)
                        .scale(1.28f),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Muted, fontSize = 12.sp)
            }
            if (selected) {
                SelectionIndicator(selected = true)
            }
        }
    }
}

@Composable
private fun IncomingSharePrimaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) PrimaryBlueDeep else Color(0xFFDCE5F5))
            .noRippleClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun IncomingShareSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF1F3F8))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}

private fun selectedShareBytes(
    items: List<StorageNode>,
    selectedNodeIds: Set<Long>,
): Long {
    val children = items.groupBy { it.parentId }
    val selectedRootIds = ShareTreeSelection.minimalSelectedRootIds(items, selectedNodeIds).toSet()

    fun nodeBytes(node: StorageNode): Long =
        if (node.type == StorageNodeType.FILE) {
            node.size
        } else {
            children[node.id].orEmpty().sumOf(::nodeBytes)
        }

    return items
        .filter { it.id in selectedRootIds }
        .sumOf(::nodeBytes)
}

@Composable
private fun ShareNodeTree(
    items: List<StorageNode>,
    rootNodeIds: List<Long>,
    expandedFolderIds: Set<Long>,
    selectedNodeIds: Set<Long>,
    allowSave: Boolean,
    baseUrl: String,
    authToken: String,
    onToggleFolder: (Long) -> Unit,
    onToggleNode: (Long) -> Unit,
) {
    val byId = remember(items) { items.associateBy { it.id } }
    val children = remember(items) { items.groupBy { it.parentId } }
    val roots = remember(items, rootNodeIds) {
        rootNodeIds.mapNotNull { byId[it] }.ifEmpty { items.filter { it.parentId == null } }
    }

    if (roots.isEmpty()) {
        EmptyCard("分享内容为空")
    } else {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .addCardChrome(RoundedCornerShape(18.dp)),
            color = Color.White,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
            roots.forEach { node ->
                ShareNodeRow(
                    node = node,
                    level = 0,
                    children = children,
                    expandedFolderIds = expandedFolderIds,
                    selectedNodeIds = selectedNodeIds,
                    allowSave = allowSave,
                    baseUrl = baseUrl,
                    authToken = authToken,
                    onToggleFolder = onToggleFolder,
                    onToggleNode = onToggleNode,
                )
            }
            }
        }
    }
}

@Composable
private fun ShareNodeRow(
    node: StorageNode,
    level: Int,
    children: Map<Long?, List<StorageNode>>,
    expandedFolderIds: Set<Long>,
    selectedNodeIds: Set<Long>,
    allowSave: Boolean,
    baseUrl: String,
    authToken: String,
    onToggleFolder: (Long) -> Unit,
    onToggleNode: (Long) -> Unit,
) {
    val isFolder = node.type == StorageNodeType.FOLDER
    val expanded = node.id in expandedFolderIds
    val selected = node.id in selectedNodeIds
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (selected) Color(0xFFF7FBFF) else Color.Transparent)
                .noRippleClickable {
                    if (isFolder) {
                        onToggleFolder(node.id)
                    } else if (allowSave) {
                        onToggleNode(node.id)
                    }
                }
                .padding(start = (10 + level * 18).dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NodeThumbnailBox(
                node = node,
                baseUrl = baseUrl,
                authToken = authToken,
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(13.dp),
                backgroundColor = Color.Transparent,
                fallbackIconScale = 1.45f,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(node.name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (isFolder) "文件夹" else formatBytes(node.size), color = Muted, fontSize = 12.sp)
            }
            if (isFolder) {
                Text(if (expanded) "收起" else "展开", color = PrimaryBlueDeep, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (allowSave) {
                SelectionCircle(
                    selected = selected,
                    onClick = { onToggleNode(node.id) },
                    size = 22.dp,
                )
            }
        }
        if (isFolder && expanded) {
            children[node.id].orEmpty().forEach { child ->
                ShareNodeRow(
                    node = child,
                    level = level + 1,
                    children = children,
                    expandedFolderIds = expandedFolderIds,
                    selectedNodeIds = selectedNodeIds,
                    allowSave = allowSave,
                    baseUrl = baseUrl,
                    authToken = authToken,
                    onToggleFolder = onToggleFolder,
                    onToggleNode = onToggleNode,
                )
            }
        }
    }
}

@Composable
private fun SheetActionButton(
    label: String,
    hint: String,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val asset = sheetActionReferenceAsset(label, danger)
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = if (danger) Color(0xFFFFF7F2) else Color(0xFFF8FAFE)),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (danger) Color(0xFFFFB38F) else SoftLine.copy(alpha = 0.76f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background((if (danger) Danger else PrimaryBlue).copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center,
            ) {
                ReferenceIcon(
                    asset = asset,
                    contentDescription = null,
                    modifier = if (asset == ReferenceAsset.RestoreGreen) {
                        Modifier.size(30.dp)
                    } else {
                        Modifier
                            .size(38.dp)
                            .scale(1.35f)
                    },
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(label, color = if (danger) Danger else Ink, fontWeight = FontWeight.Bold)
                Text(hint, color = Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun sheetActionReferenceAsset(label: String, danger: Boolean): ReferenceAsset =
    when {
        danger -> ReferenceAsset.DeleteRed
        label.contains("预览") -> ReferenceAsset.EyeGray
        label.contains("下载") -> ReferenceAsset.DownloadBlack
        label.contains("分享") -> ReferenceAsset.ShareBlack
        label.contains("移动") -> ReferenceAsset.MoveBlack
        label.contains("恢复") -> ReferenceAsset.RestoreGreen
        else -> ReferenceAsset.FolderSolidBlue
    }

@Composable
private fun Avatar(
    url: String?,
    fallback: String,
    size: androidx.compose.ui.unit.Dp,
    onClick: (() -> Unit)? = null,
) {
    UserAvatar(
        url = url,
        fallback = fallback,
        size = size,
        onClick = onClick,
    )
}

@Composable
private fun NodeIcon(node: StorageNode) {
    Surface(
        modifier = Modifier.size(56.dp),
        shape = RoundedCornerShape(16.dp),
        color = nodeThumbnailBackground(node),
    ) {
        ReferenceIcon(
            asset = nodeReferenceAsset(node),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .scale(1.25f),
        )
    }
}

private fun nodeGlyph(node: StorageNode): AliciaGlyph =
    when {
        node.type == StorageNodeType.FOLDER -> AliciaGlyph.Folder
        node.mimeType.orEmpty().startsWith("image/") -> AliciaGlyph.ImageFile
        node.mimeType.orEmpty().startsWith("video/") -> AliciaGlyph.VideoFile
        node.mimeType.orEmpty().startsWith("audio/") -> AliciaGlyph.AudioFile
        node.extension.equals("zip", true) || node.extension.equals("rar", true) || node.extension.equals("7z", true) -> AliciaGlyph.ArchiveFile
        else -> AliciaGlyph.DocumentFile
    }

private fun nodeIconTint(node: StorageNode): Color =
    when {
        node.type == StorageNodeType.FOLDER -> PrimaryBlueDeep
        node.mimeType.orEmpty().startsWith("image/") -> Color(0xFF6B7A90)
        node.mimeType.orEmpty().startsWith("video/") -> Color(0xFF5B5CF6)
        node.mimeType.orEmpty().startsWith("audio/") -> Color(0xFF7250F0)
        node.extension.equals("zip", true) || node.extension.equals("rar", true) || node.extension.equals("7z", true) -> WarmOrange
        else -> Color(0xFF6B7A90)
    }

internal fun nodeThumbnailBackground(node: StorageNode): Color =
    when {
        node.type == StorageNodeType.FOLDER -> Color(0xFFEAF2FF)
        node.mimeType.orEmpty().startsWith("image/") -> Color(0xFFF0F4FA)
        node.mimeType.orEmpty().startsWith("video/") -> Color(0xFFEDEBFF)
        node.mimeType.orEmpty().startsWith("audio/") -> Color(0xFFF1EBFF)
        node.extension.equals("zip", true) || node.extension.equals("rar", true) || node.extension.equals("7z", true) -> Color(0xFFFFEFE4)
        else -> Color(0xFFF1F5FA)
    }

@Composable
private fun CompactNodeCard(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    onClick: () -> Unit,
    elevated: Boolean = true,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (elevated) Modifier.addCardChrome(RoundedCornerShape(18.dp)) else Modifier)
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick),
        color = Color.White,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NodeThumbnailBox(
                node = node,
                baseUrl = baseUrl,
                authToken = authToken,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(10.dp),
                backgroundColor = Color.Transparent,
                fallbackIconScale = 1.35f,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(node.name, color = Ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatNodeMeta(node), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun LoadingCard(message: String) {
    Card(
        modifier = Modifier.addCardChrome(RoundedCornerShape(20.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = PrimaryBlue)
            Text(message, color = Muted)
        }
    }
}

@Composable
internal fun ErrorCard(
    message: String,
    onRetry: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF7F2)),
        shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFB38F)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(message, color = Danger, fontWeight = FontWeight.SemiBold)
            OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(14.dp)) {
                Text("重试")
            }
        }
    }
}

@Composable
internal fun EmptyCard(message: String) {
    Card(
        modifier = Modifier.addCardChrome(RoundedCornerShape(20.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReferenceIcon(ReferenceAsset.FolderSolidBlue, contentDescription = null, modifier = Modifier.size(38.dp))
            Text(message, color = Muted, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun storageFileDownloadUrl(baseUrl: String, fileId: Long): String =
    "${baseUrl.trim().removeSuffix("/")}/api/storage/files/$fileId/download"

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

internal fun TransferTask.isTransferActive(): Boolean =
    status == TransferStatus.QUEUED ||
        status == TransferStatus.PREPARING ||
        status == TransferStatus.RUNNING

private fun transferStatusLabel(status: TransferStatus): String =
    when (status) {
        TransferStatus.QUEUED -> "等待中"
        TransferStatus.PREPARING -> "准备中"
        TransferStatus.RUNNING -> "传输中"
        TransferStatus.COMPLETED -> "已完成"
        TransferStatus.FAILED -> "失败"
        TransferStatus.CANCELED -> "已取消"
    }

private fun transferTaskReferenceAsset(task: TransferTask): ReferenceAsset {
    val extension = task.title.substringAfterLast('.', "").lowercase()
    return when {
        task.itemKind == TransferItemKind.ARCHIVE -> ReferenceAsset.ArchiveColor
        extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") -> ReferenceAsset.PhotoColor
        extension in setOf("mp4", "mov", "mkv", "avi", "webm", "m4v") -> ReferenceAsset.VideoColor
        extension in setOf("mp3", "wav", "flac", "aac", "m4a", "ogg") -> ReferenceAsset.AudioColor
        extension in setOf("zip", "rar", "7z", "tar", "gz") -> ReferenceAsset.ArchiveColor
        else -> ReferenceAsset.DocumentColor
    }
}

internal fun transferProgressFraction(task: TransferTask): Float {
    if (task.status == TransferStatus.COMPLETED) return 1f
    task.progressPercent?.let { return (it / 100f).coerceIn(0f, 1f) }
    val total = task.totalBytes ?: return 0f
    if (total <= 0L) return 0f
    return (task.transferredBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

private fun transferDayLabel(task: TransferTask): String {
    val ageMillis = (System.currentTimeMillis() - task.createdAtMillis).coerceAtLeast(0L)
    return when {
        ageMillis < 24L * 60L * 60L * 1000L -> "今天"
        ageMillis < 48L * 60L * 60L * 1000L -> "昨天"
        else -> "更早"
    }
}

private fun transferBytesLabel(task: TransferTask, compact: Boolean = false): String {
    val totalBytes = task.totalBytes?.takeIf { it > 0L }
    val transferredBytes = when {
        task.status == TransferStatus.COMPLETED && totalBytes != null -> totalBytes
        else -> task.transferredBytes.coerceAtLeast(0L)
    }
    return when {
        totalBytes != null -> {
            val transferred = formatBytes(transferredBytes)
            val total = formatBytes(totalBytes)
            if (compact && transferred.substringAfterLast(' ') == total.substringAfterLast(' ')) {
                "${transferred.substringBeforeLast(' ')}/$total"
            } else {
                "$transferred / $total"
            }
        }
        task.progressPercent != null -> "${task.progressPercent}%"
        transferredBytes > 0L -> formatBytes(transferredBytes)
        else -> "等待传输"
    }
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
