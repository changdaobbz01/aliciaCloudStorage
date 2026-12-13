package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.BuildConfig
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.DriveOverview
import com.alicia.cloudstorage.phone.data.FolderCrumb
import com.alicia.cloudstorage.phone.data.ShareLinkDetailResponse
import com.alicia.cloudstorage.phone.data.ShareLinkStatusResponse
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import com.alicia.cloudstorage.phone.data.UsageHistoryPoint
import com.alicia.cloudstorage.phone.data.User

internal val defaultBreadCrumbs = listOf(FolderCrumb(id = null, label = "根目录"))

enum class PreviewKind {
    IMAGE,
    TEXT,
    PDF,
    VIDEO,
    AUDIO,
}

enum class FileSearchScope {
    CURRENT_FOLDER,
    GLOBAL,
}

data class FilePreviewState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val fileName: String = "",
    val kind: PreviewKind? = null,
    val textContent: String = "",
    val previewUrl: String? = null,
    val localFilePath: String? = null,
    val error: String? = null,
)

data class HomeUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val overview: DriveOverview? = null,
    val usageHistory: List<UsageHistoryPoint> = emptyList(),
    val recentNodes: List<StorageNode> = emptyList(),
)

data class ExplorerUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val items: List<StorageNode> = emptyList(),
    val hasLoadedFolder: Boolean = false,
    val paging: DirectoryPaging = DirectoryPaging(),
    val sortMode: FileSortMode = FileSortMode.ORIGINAL,
    val keyword: String = "",
    val submittedKeyword: String = "",
    val searchScope: FileSearchScope = FileSearchScope.CURRENT_FOLDER,
    val filter: StorageNodeFilter = StorageNodeFilter.ALL,
    val category: StorageFileCategory? = null,
    val currentFolderId: Long? = null,
    val breadcrumbs: List<FolderCrumb> = defaultBreadCrumbs,
    val isUploading: Boolean = false,
    val isCreatingFolder: Boolean = false,
    val actionNodeId: Long? = null,
    val selectedNodeIds: Set<Long> = emptySet(),
    val highlightedNodeId: Long? = null,
    val isBatchActing: Boolean = false,
    val renameTarget: StorageNode? = null,
    val renameSubmitting: Boolean = false,
    val renameError: String? = null,
    val moveTargetFolders: List<StorageNode> = emptyList(),
    val moveTargetLoading: Boolean = false,
)

data class TeamUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val users: List<User> = emptyList(),
    val isCreatingUser: Boolean = false,
    val quotaUserId: Long? = null,
    val passwordUserId: Long? = null,
)

data class AppUpdateState(
    val currentVersionName: String,
    val latestVersionName: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val downloading: Boolean = false,
    val downloadProgress: Int? = null,
)

data class VersionUpdateUiState(
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val latestVersionName: String? = null,
    val releaseNotes: String = "",
    val downloadUrl: String? = null,
    val checking: Boolean = false,
    val updateAvailable: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Int? = null,
)

enum class IncomingShareSource {
    CLIPBOARD,
    DEEP_LINK,
    SEARCH_INPUT,
}

data class IncomingSharePromptState(
    val shareCode: String,
    val clipboardFingerprint: String? = null,
)

data class IncomingShareUiState(
    val prompt: IncomingSharePromptState? = null,
    val activeShareCode: String? = null,
    val clipboardFingerprint: String? = null,
    val source: IncomingShareSource? = null,
    val statusLoading: Boolean = false,
    val detailLoading: Boolean = false,
    val passwordChecking: Boolean = false,
    val saving: Boolean = false,
    val expandedFolderIds: Set<Long> = emptySet(),
    val selectedNodeIds: Set<Long> = emptySet(),
    val saveTargetPickerOpen: Boolean = false,
    val saveTargetFolders: List<StorageNode> = emptyList(),
    val saveTargetLoading: Boolean = false,
    val saveTargetParentId: Long? = null,
    val loginPromptDismissed: Boolean = false,
    val status: ShareLinkStatusResponse? = null,
    val detail: ShareLinkDetailResponse? = null,
    val shareAccessToken: String? = null,
    val passwordError: String? = null,
    val error: String? = null,
)

data class AppUiState(
    val isBooting: Boolean = true,
    val isSubmittingLogin: Boolean = false,
    val isSendingRegistrationCode: Boolean = false,
    val isSubmittingRegistration: Boolean = false,
    val isManualRefreshing: Boolean = false,
    val isRefreshingUser: Boolean = false,
    val isUpdatingProfile: Boolean = false,
    val isUpdatingAvatar: Boolean = false,
    val isChangingPassword: Boolean = false,
    val baseUrl: String = BuildConfig.DEFAULT_API_BASE_URL,
    val authToken: String? = null,
    val refreshToken: String? = null,
    val currentUser: User? = null,
    val selectedTab: AppTab = AppTab.HOME,
    val home: HomeUiState = HomeUiState(),
    val files: ExplorerUiState = ExplorerUiState(),
    val trash: ExplorerUiState = ExplorerUiState(breadcrumbs = emptyList()),
    val team: TeamUiState = TeamUiState(),
    val preview: FilePreviewState = FilePreviewState(),
    val appUpdate: AppUpdateState? = null,
    val versionUpdate: VersionUpdateUiState = VersionUpdateUiState(),
    val incomingShare: IncomingShareUiState = IncomingShareUiState(),
    val shareManagement: ShareManagementUiState = ShareManagementUiState(),
    val transfers: List<TransferTask> = emptyList(),
    val transferPanelOpen: Boolean = false,
    val transferPanelTab: TransferPanelTab = TransferPanelTab.DOWNLOADS,
)
