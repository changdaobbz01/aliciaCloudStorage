package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import com.alicia.cloudstorage.phone.data.StorageNodePage

data class DirectoryPaging(
    val nextPage: Int? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

internal data class FileQueryIdentity(
    val folderId: Long?,
    val keyword: String,
    val searchScope: FileSearchScope,
    val filter: StorageNodeFilter,
    val category: StorageFileCategory?,
)

internal data class TrashQueryIdentity(
    val keyword: String,
    val filter: StorageNodeFilter,
)

internal fun ExplorerUiState.fileQueryIdentity(): FileQueryIdentity =
    FileQueryIdentity(
        folderId = currentFolderId,
        keyword = submittedKeyword,
        searchScope = searchScope,
        filter = filter,
        category = category,
    )

internal fun ExplorerUiState.trashQueryIdentity(): TrashQueryIdentity =
    TrashQueryIdentity(
        keyword = submittedKeyword,
        filter = filter,
    )

internal fun ExplorerUiState.canPopulateDirectoryCache(): Boolean =
    category == null &&
        searchScope == FileSearchScope.CURRENT_FOLDER &&
        submittedKeyword.isBlank() &&
        filter == StorageNodeFilter.ALL

internal fun ExplorerUiState.withFilePage(page: StorageNodePage): ExplorerUiState {
    val loadedItems = if (page.page == 1) page.items else (items + page.items).distinctBy { it.id }
    val visibleIds = loadedItems.mapTo(hashSetOf()) { it.id }
    val supportsPaging = canPopulateDirectoryCache() || (category == null && submittedKeyword.isNotBlank())
    val nextPage = if (supportsPaging && page.page < page.totalPages) page.page + 1 else null
    return copy(
        items = loadedItems,
        paging = DirectoryPaging(nextPage),
        loading = false,
        hasLoadedFolder = true,
        error = null,
        selectedNodeIds = selectedNodeIds.filterTo(linkedSetOf()) { it in visibleIds },
        highlightedNodeId = highlightedNodeId?.takeIf { it in visibleIds },
    )
}
