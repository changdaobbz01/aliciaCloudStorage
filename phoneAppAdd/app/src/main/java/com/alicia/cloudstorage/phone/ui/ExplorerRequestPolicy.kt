package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.FolderCrumb
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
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
    val sortMode: FileSortMode,
) {
    val isGlobalFileSearch get() = category == null && searchScope == FileSearchScope.GLOBAL
    val parentId get() = if (category != null || isGlobalFileSearch) null else folderId
    val requestFilter get() = if (category == null) filter else StorageNodeFilter.FILE
    val recursive get() = category != null || (isGlobalFileSearch && keyword.isNotBlank())
    val canPopulateDirectoryCache get() = category == null && searchScope == FileSearchScope.CURRENT_FOLDER &&
        keyword.isBlank() && filter == StorageNodeFilter.ALL
    val supportsPaging get() = canPopulateDirectoryCache || (category == null && keyword.isNotBlank())
}

internal data class CachedDirectory(val items: List<StorageNode>, val nextPage: Int?)

internal data class TrashQueryIdentity(
    val keyword: String,
    val filter: StorageNodeFilter,
    val sortMode: FileSortMode,
)

internal fun ExplorerUiState.fileQueryIdentity(): FileQueryIdentity =
    FileQueryIdentity(
        folderId = currentFolderId,
        keyword = submittedKeyword,
        searchScope = searchScope,
        filter = filter,
        category = category,
        sortMode = sortMode,
    )

internal fun ExplorerUiState.trashQueryIdentity(): TrashQueryIdentity =
    TrashQueryIdentity(
        keyword = submittedKeyword,
        filter = filter,
        sortMode = sortMode,
    )

internal fun ExplorerUiState.startSearch(word: String): ExplorerUiState = copy(
    submittedKeyword = word,
    items = emptyList(),
    hasLoadedFolder = false,
    selectedNodeIds = emptySet(),
    highlightedNodeId = null,
    paging = DirectoryPaging(),
)

internal fun ExplorerUiState.clearSearch(cached: CachedDirectory?, hadSubmittedSearch: Boolean): ExplorerUiState = copy(
    keyword = "",
    submittedKeyword = "",
    searchScope = if (category == null) FileSearchScope.CURRENT_FOLDER else FileSearchScope.GLOBAL,
    items = if (hadSubmittedSearch) cached?.items.orEmpty() else items,
    paging = if (hadSubmittedSearch) DirectoryPaging(cached?.nextPage) else paging,
    hasLoadedFolder = if (hadSubmittedSearch) cached != null else hasLoadedFolder,
    loading = hadSubmittedSearch && cached == null,
    error = null,
    selectedNodeIds = emptySet(),
    highlightedNodeId = null,
)

internal fun ExplorerUiState.browseDirectory(
    folderId: Long?,
    crumbs: List<FolderCrumb>,
    cached: CachedDirectory? = null,
    highlight: Long? = null,
): ExplorerUiState = copy(
    currentFolderId = folderId,
    breadcrumbs = crumbs,
    keyword = "",
    submittedKeyword = "",
    category = null,
    searchScope = FileSearchScope.CURRENT_FOLDER,
    items = cached?.items.orEmpty(),
    paging = DirectoryPaging(cached?.nextPage),
    hasLoadedFolder = cached != null,
    loading = cached == null,
    error = null,
    selectedNodeIds = emptySet(),
    highlightedNodeId = highlight,
)

internal fun ExplorerUiState.withFilePage(page: StorageNodePage): ExplorerUiState {
    val loadedItems = if (page.page == 1) page.items else (items + page.items).distinctBy { it.id }
    val visibleIds = loadedItems.mapTo(hashSetOf()) { it.id }
    val nextPage = if (fileQueryIdentity().supportsPaging && page.page < page.totalPages) page.page + 1 else null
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

internal fun ExplorerUiState.restartQuery(): ExplorerUiState = copy(
    loading = true,
    error = null,
    items = emptyList(),
    hasLoadedFolder = false,
    paging = DirectoryPaging(),
    selectedNodeIds = emptySet(),
    highlightedNodeId = null,
)
