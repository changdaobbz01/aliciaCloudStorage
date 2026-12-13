package com.alicia.cloudstorage.phone.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.alicia.cloudstorage.phone.R
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType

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
    ShareLinksBlue(R.drawable.ic_alicia_share_link),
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

internal fun navReferenceAsset(glyph: AliciaGlyph): ReferenceAsset? =
    when (glyph) {
        AliciaGlyph.Home -> ReferenceAsset.NavHome
        AliciaGlyph.Folder -> ReferenceAsset.NavFiles
        AliciaGlyph.Download -> ReferenceAsset.NavTransfer
        AliciaGlyph.Person -> ReferenceAsset.NavProfile
        else -> null
    }

internal fun categoryReferenceAsset(category: StorageFileCategory?): ReferenceAsset =
    when (category) {
        StorageFileCategory.VIDEO -> ReferenceAsset.VideoColor
        StorageFileCategory.IMAGE -> ReferenceAsset.PhotoColor
        StorageFileCategory.DOCUMENT -> ReferenceAsset.DocumentColor
        StorageFileCategory.AUDIO -> ReferenceAsset.AudioColor
        StorageFileCategory.ARCHIVE -> ReferenceAsset.ArchiveColor
        null -> ReferenceAsset.FolderSolidBlue
    }

internal fun nodeReferenceAsset(node: StorageNode): ReferenceAsset =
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
