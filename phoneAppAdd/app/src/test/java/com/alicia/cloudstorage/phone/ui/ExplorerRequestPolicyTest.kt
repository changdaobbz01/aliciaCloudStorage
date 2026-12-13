package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import com.alicia.cloudstorage.phone.data.StorageNodePage
import com.alicia.cloudstorage.phone.data.StorageNodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorerRequestPolicyTest {
    @Test
    fun `file identity changes for every server query dimension`() {
        val initial = ExplorerUiState(currentFolderId = 7L).fileQueryIdentity()

        assertNotEquals(initial, ExplorerUiState(currentFolderId = 8L).fileQueryIdentity())
        assertNotEquals(initial, ExplorerUiState(currentFolderId = 7L, submittedKeyword = "报告").fileQueryIdentity())
        assertNotEquals(initial, ExplorerUiState(currentFolderId = 7L, filter = StorageNodeFilter.FILE).fileQueryIdentity())
        assertNotEquals(
            initial,
            ExplorerUiState(
                currentFolderId = 7L,
                searchScope = FileSearchScope.GLOBAL,
                category = StorageFileCategory.DOCUMENT,
            ).fileQueryIdentity(),
        )
    }

    @Test
    fun `presentation-only state does not invalidate a query`() {
        val initial = ExplorerUiState(currentFolderId = 7L).fileQueryIdentity()
        val withSelection = ExplorerUiState(
            currentFolderId = 7L,
            keyword = "尚未提交",
            selectedNodeIds = setOf(11L),
            loading = true,
        ).fileQueryIdentity()

        assertEquals(initial, withSelection)
    }

    @Test
    fun `trash identity excludes file-only dimensions`() {
        val initial = ExplorerUiState(submittedKeyword = "旧文件", filter = StorageNodeFilter.FOLDER).trashQueryIdentity()
        val changedFolder = ExplorerUiState(
            submittedKeyword = "旧文件",
            filter = StorageNodeFilter.FOLDER,
            currentFolderId = 9L,
            category = StorageFileCategory.IMAGE,
        ).trashQueryIdentity()

        assertEquals(initial, changedFolder)
    }

    @Test
    fun `only an unfiltered browse response can populate directory cache`() {
        assertTrue(ExplorerUiState(currentFolderId = 7L).fileQueryIdentity().canPopulateDirectoryCache)
        assertFalse(
            ExplorerUiState(currentFolderId = 7L, submittedKeyword = "报告").fileQueryIdentity().canPopulateDirectoryCache,
        )
        assertFalse(
            ExplorerUiState(currentFolderId = 7L, filter = StorageNodeFilter.FOLDER).fileQueryIdentity().canPopulateDirectoryCache,
        )
        assertFalse(
            ExplorerUiState(currentFolderId = 7L, searchScope = FileSearchScope.GLOBAL).fileQueryIdentity().canPopulateDirectoryCache,
        )
        assertFalse(
            ExplorerUiState(currentFolderId = 7L, category = StorageFileCategory.IMAGE).fileQueryIdentity().canPopulateDirectoryCache,
        )
    }

    @Test
    fun `append keeps previous IDs and selection and ignores an overlapping ID`() {
        val first = ExplorerUiState().withFilePage(page(1, 12, 11))
            .copy(selectedNodeIds = setOf(12L), highlightedNodeId = 11L)
        assertEquals(2, first.paging.nextPage)

        val second = first.withFilePage(page(2, 11, 10))
        assertEquals(listOf(12L, 11L, 10L), second.items.map { it.id })
        assertEquals(setOf(12L), second.selectedNodeIds)
        assertEquals(11L, second.highlightedNodeId)
        assertEquals(3, second.paging.nextPage)

        val last = second.withFilePage(page(3, 9))
        assertEquals(listOf(12L, 11L, 10L, 9L), last.items.map { it.id })
        assertEquals(DirectoryPaging(loadedPage = 3, totalItems = 5, totalPages = 3), last.paging)
    }

    @Test
    fun `fresh search replaces prior items and offers its own next page`() {
        val previous = ExplorerUiState().withFilePage(page(1, 12)).copy(
            highlightedNodeId = 12L, selectedNodeIds = setOf(12L), submittedKeyword = "report",
        )
        val refreshed = previous.withFilePage(page(1, 7))
        assertEquals(listOf(7L), refreshed.items.map { it.id })
        assertEquals(2, refreshed.paging.nextPage)
        assertTrue(refreshed.selectedNodeIds.isEmpty())
        assertEquals(null, refreshed.highlightedNodeId)
    }

    @Test
    fun `both search scopes append pages without becoming directory cache entries`() {
        for (scope in listOf(FileSearchScope.CURRENT_FOLDER, FileSearchScope.GLOBAL)) {
            val search = ExplorerUiState(submittedKeyword = "report", searchScope = scope)
            val first = search.withFilePage(page(1, 12, 11))
            val second = first.withFilePage(page(2, 10, 9))
            assertEquals(3, second.paging.nextPage)
            val last = second.withFilePage(page(3, 8))
            assertEquals(listOf(12L, 11L, 10L, 9L, 8L), last.items.map { it.id })
            assertEquals(DirectoryPaging(loadedPage = 3, totalItems = 5, totalPages = 3), last.paging)
            assertFalse(last.fileQueryIdentity().canPopulateDirectoryCache)
        }
    }

    @Test
    fun `category results and unsearched type filters append all server pages`() {
        val category = ExplorerUiState(category = StorageFileCategory.DOCUMENT, submittedKeyword = "report")
        val filtered = ExplorerUiState(filter = StorageNodeFilter.FOLDER)
        assertEquals(2, category.withFilePage(page(1, 7)).paging.nextPage)
        assertEquals(2, filtered.withFilePage(page(1, 7)).paging.nextPage)
    }

    @Test
    fun `request scope and effective filter come from the same query as paging`() {
        val local = ExplorerUiState(currentFolderId = 7L, submittedKeyword = "report").fileQueryIdentity()
        assertEquals(7L, local.parentId)
        assertFalse(local.recursive)
        val global = local.copy(searchScope = FileSearchScope.GLOBAL)
        assertEquals(null, global.parentId)
        assertTrue(global.recursive)
        val category = local.copy(category = StorageFileCategory.IMAGE)
        assertEquals(null, category.parentId)
        assertTrue(category.recursive)
        assertEquals(StorageNodeFilter.FILE, category.requestFilter)
    }

    @Test fun `sorting invalidates file and trash identities but not unsubmitted input`() {
        val original = ExplorerUiState(submittedKeyword = "report")
        val sorted = original.copy(sortMode = FileSortMode.SIZE_DESC)
        assertNotEquals(original.fileQueryIdentity(), sorted.fileQueryIdentity())
        assertNotEquals(original.trashQueryIdentity(), sorted.trashQueryIdentity())
        assertEquals(sorted.fileQueryIdentity(), sorted.copy(keyword = "draft").fileQueryIdentity())
    }

    @Test fun `starting a new query clears old page and selection while keeping query conditions`() {
        val state = ExplorerUiState(submittedKeyword = "report", filter = StorageNodeFilter.FILE,
            sortMode = FileSortMode.SIZE_DESC).withFilePage(page(1, 12, 11))
            .copy(selectedNodeIds = setOf(12L), highlightedNodeId = 11L)
        val next = state.restartQuery()
        assertEquals(state.fileQueryIdentity(), next.fileQueryIdentity())
        assertTrue(next.loading)
        assertTrue(next.items.isEmpty())
        assertTrue(next.selectedNodeIds.isEmpty())
        assertEquals(null, next.highlightedNodeId)
        assertEquals(DirectoryPaging(), next.paging)
        assertFalse(next.hasLoadedFolder)
    }

    @Test fun `category and type-filter paging retains selection without populating directory caches`() {
        for (query in listOf(ExplorerUiState(category = StorageFileCategory.DOCUMENT),
            ExplorerUiState(filter = StorageNodeFilter.FILE), ExplorerUiState(filter = StorageNodeFilter.FOLDER))) {
            val first = query.withFilePage(page(1, 12, 11)).copy(selectedNodeIds = setOf(12L))
            val second = first.withFilePage(page(2, 10, 9))
            val last = second.withFilePage(page(3, 8))
            assertEquals(listOf(12L, 11L, 10L, 9L, 8L), last.items.map { it.id })
            assertEquals(setOf(12L), last.selectedNodeIds)
            assertEquals(null, last.paging.nextPage)
            assertFalse(last.fileQueryIdentity().canPopulateDirectoryCache)
        }
    }

    @Test fun `trash append tracks totals and retains selection and clears old page on query changes`() {
        val first = ExplorerUiState(filter = StorageNodeFilter.FILE).withTrashPage(page(1, 12, 11))
            .copy(selectedNodeIds = setOf(12L))
        val last = first.withTrashPage(page(2, 10, 9)).withTrashPage(page(3, 8))
        assertEquals(listOf(12L, 11L, 10L, 9L, 8L), last.items.map { it.id })
        assertEquals(setOf(12L), last.selectedNodeIds)
        assertEquals(5, last.paging.totalItems)
        assertEquals(3, last.paging.loadedPage)
        assertEquals(null, last.paging.nextPage)
        val reset = last.copy(filter = StorageNodeFilter.FOLDER).restartQuery()
        assertTrue(reset.items.isEmpty())
        assertTrue(reset.selectedNodeIds.isEmpty())
        assertEquals(null, reset.paging.totalItems)
        val afterMutation = last.withTrashPage(page(1, 10))
        assertTrue(afterMutation.selectedNodeIds.isEmpty())
        assertEquals(listOf(10L), afterMutation.items.map { it.id })
        assertEquals(1, afterMutation.paging.loadedPage)
    }

    @Test fun `directory cache preserves the accepted page metadata`() {
        val accepted = ExplorerUiState().withFilePage(page(1, 12, 11))
        val cached = CachedDirectory(accepted.items, accepted.paging)
        val restored = ExplorerUiState().browseDirectory(7L, emptyList(), cached)
        assertEquals(accepted.paging, restored.paging)
        assertEquals(accepted.items, restored.items)
    }

    private fun page(number: Int, vararg ids: Long): StorageNodePage = StorageNodePage(
        items = ids.map { id ->
            StorageNode(id, 7L, "file-$id", StorageNodeType.FILE, 0L, null, null, "", null)
        },
        page = number, size = 2, totalItems = 5, totalPages = 3,
        sortBy = "name", sortDirection = "asc",
    )
}
