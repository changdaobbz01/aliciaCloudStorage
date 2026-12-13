package com.alicia.cloudstorage.phone.ui

import android.content.ComponentName
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.StorageFileCategory
import com.alicia.cloudstorage.phone.data.StorageNodeFilter
import org.junit.FixMethodOrder
import org.junit.runners.MethodSorters
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.SessionStore
import com.alicia.cloudstorage.phone.data.TransferHistoryStore
import java.net.URL
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName

@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class QueryPagingDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val testName = TestName()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val base = "http://127.0.0.1:18789"
    private lateinit var host: ComponentActivity
    private lateinit var model: MainViewModel
    private lateinit var fixture: JSONObject
    private val directoryA get() = fixture.getLong("a")
    private val directoryB get() = fixture.getLong("b")
    private lateinit var directoryBNode: com.alicia.cloudstorage.phone.data.StorageNode
    private val files get() = model.uiState.value.files
    private val trash get() = model.uiState.value.trash
    private val visibleIds get() = files.items.map { it.id }
    private val list = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun JSONArray.ids() = (0 until length()).map(::getLong)
    private fun lab(action: String) = JSONObject(URL("$base/lab/$action").readText())

    private fun shell(command: String) {
        val fd = instrumentation.uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
    }

    @Before fun start() {
        require(context.packageName == "com.alicia.cloudstorage.phone.querypagecheck")
        fixture = lab("fixture")
        val store = SessionStore(context)
        runBlocking { store.saveSession("isolated-device", "isolated-refresh", base) }
        val monitor = instrumentation.addMonitor(ComponentActivity::class.java.name, null, false)
        try {
            val target = ComponentName(context, ComponentActivity::class.java)
            shell("am start -W -n " + target.flattenToString())
            host = instrumentation.waitForMonitorWithTimeout(monitor, 8000) as ComponentActivity
        } finally {
            instrumentation.removeMonitor(monitor)
        }
        val width = if (testName.methodName in setOf("hCategoryFilterSheetUsesPagedQueryAndNarrowGridReachesTheEnd", "lTrashNarrowGridReachesItem205")) 340 else 360
        instrumentation.runOnMainSync {
            model = MainViewModel(AliciaRepository(), store, TransferHistoryStore.create(context), base, context)
            val config = Configuration(context.resources.configuration).apply { screenWidthDp = width }
            host.setContent {
                CompositionLocalProvider(LocalConfiguration provides config) {
                    AliciaCloudTheme {
                        Box(Modifier.widthIn(max = width.dp)) { AliciaCloudApp(viewModel = model) }
                    }
                }
            }
        }
        compose.waitUntil(20000) { !model.uiState.value.isBooting && model.uiState.value.authToken == "isolated-device" }
        instrumentation.runOnMainSync { model.selectTab(AppTab.FILES) }
        awaitFiles(listOf(directoryA, directoryB))
        directoryBNode = files.items.first { it.id == directoryB }
    }

    @After fun stop() {
        instrumentation.runOnMainSync {
            if (::model.isInitialized) model.viewModelScope.cancel()
            if (::host.isInitialized) host.finish()
        }
    }

    private fun awaitFiles(ids: List<Long>) {
        compose.waitUntil(20000) { !files.loading && !files.paging.loading && visibleIds == ids }
        assertNull(files.error)
        assertNull(files.paging.error)
    }

    private fun expected(dataset: String, mode: FileSortMode): List<Long> {
        val sort = mode.serverSort(dataset.startsWith("trash"))
        return fixture.getJSONObject("orders").getJSONObject(dataset).getJSONArray("${sort.field}:${sort.direction}").ids()
    }

    private fun mode(name: String) { lab("mode/$name") }
    private fun onMain(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun openFiles() {
        onMain { model.openNode(files.items.first { it.id == directoryA }) }
        awaitFiles(expected("files", FileSortMode.ORIGINAL).take(100))
    }
    private fun more() {
        compose.onNode(list).performScrollToIndex(visibleIds.size)
        compose.onNodeWithText(if (files.paging.error == null) "加载更多" else "重试加载").performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun sorted(mode: FileSortMode) {
        onMain { model.applyFileSort(false, mode) }
        awaitFiles(expected("files", mode).take(100))
    }
    private fun verifyThreePages(dataset: String, sort: FileSortMode, parent: Long = directoryA) {
        val ids = expected(dataset, sort)
        awaitFiles(ids.take(100))
        more(); awaitFiles(ids.take(200))
        more(); awaitFiles(ids)
        assertNull(files.paging.nextPage)
        assertEquals(205, visibleIds.toSet().size)
        val q = sort.serverSort()
        val requests = trace().filter { it.getString("endpoint") == "/api/storage/nodes" && it.getLong("folder") == parent &&
            it.getString("sortBy") == q.field && it.getString("sortDirection") == q.direction && it.getString("result") == "ok" }
        assertEquals(listOf(100, 100, 5), requests.takeLast(3).map { it.getJSONArray("ids").length() })
        assertEquals(ids.chunked(100), requests.takeLast(3).map { it.getJSONArray("ids").ids() })
    }
    private fun trace(): List<JSONObject> {
        val rows = lab("status").getJSONArray("trace")
        return (0 until rows.length()).map(rows::getJSONObject)
    }

    @Test fun aServerSortsAll205RowsAcrossPages() {
        openFiles()
        for (sort in FileSortMode.entries) {
            mode("sort-${sort.name}")
            if (sort == files.sortMode) onMain { model.refreshCurrentTab() } else sorted(sort)
            verifyThreePages("files", sort)
        }
    }

    @Test fun bSortSheetRequestsTheSelectedServerOrder() {
        openFiles(); mode("sort-sheet")
        compose.onNodeWithText("综合排序").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("大小").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("确定").performSemanticsAction(SemanticsActions.OnClick)
        awaitFiles(expected("files", FileSortMode.SIZE_DESC).take(100))
        assertEquals(FileSortMode.SIZE_DESC, files.sortMode)
        compose.onNodeWithText("大小降序").assertExists()
        verifyThreePages("files", FileSortMode.SIZE_DESC)
    }

    @Test fun cSortChangeRejectsHeldOldPageAndClearsSelection() {
        openFiles(); mode("late-sort")
        onMain { model.toggleNodeSelection(false, visibleIds.first()) }
        more(); compose.waitUntil(10000) { lab("status").getBoolean("waiting") }
        sorted(FileSortMode.SIZE_DESC)
        assertTrue(files.selectedNodeIds.isEmpty())
        lab("release"); compose.waitUntil(10000) { lab("status").getBoolean("delivered") }
        assertEquals(expected("files", FileSortMode.SIZE_DESC).take(100), visibleIds)
        more(); awaitFiles(expected("files", FileSortMode.SIZE_DESC).take(200))
    }

    @Test fun dClearingSearchAndReturningToFolderKeepsServerSort() {
        openFiles(); sorted(FileSortMode.UPDATED_DESC); mode("sort-cache")
        onMain { model.updateFileKeyword("sample-0"); model.submitFileSearch() }
        compose.waitUntil(15000) { !files.loading && files.submittedKeyword == "sample-0" }
        onMain { model.clearFileSearch() }
        awaitFiles(expected("files", FileSortMode.UPDATED_DESC).take(100))
        onMain { model.jumpToCrumb(0) }
        awaitFiles(listOf(directoryB, directoryA))
        onMain { model.openNode(files.items.first { it.id == directoryA }) }
        awaitFiles(expected("files", FileSortMode.UPDATED_DESC).take(100))
        assertEquals(FileSortMode.UPDATED_DESC, files.sortMode)
    }

    @Test fun eCategorySearchAndClearReachAll205Documents() {
        mode("category")
        onMain { model.applyFileCategory(StorageFileCategory.DOCUMENT) }
        verifyThreePages("files", FileSortMode.ORIGINAL, 0)
        assertEquals(StorageFileCategory.DOCUMENT, files.category)
        val all = expected("files", FileSortMode.ORIGINAL)
        val names = fixture.getJSONObject("rows").getJSONArray("files")
        val matched = (0 until names.length()).map(names::getJSONObject)
            .filter { it.getString("name").startsWith("sample-0") }.map { it.getLong("id") }.toSet()
        onMain { model.updateFileKeyword("sample-0"); model.submitFileSearch() }
        awaitFiles(all.filter { it in matched })
        assertNull(files.paging.nextPage)
        onMain { model.clearFileSearch() }
        verifyThreePages("files", FileSortMode.ORIGINAL, 0)
        assertTrue(trace().filter { it.getString("mode") == "category" && it.getString("category") == "DOCUMENT" }
            .all { it.getString("category") == "DOCUMENT" && it.getString("type") == "FILE" && it.getBoolean("recursive") })
    }

    @Test fun fTypeFiltersPageFilesAndFoldersAndKeepSelection() {
        openFiles(); mode("type-file")
        onMain { model.applyFileFilterSelection(FileFilterSelection(null, StorageNodeFilter.FILE)) }
        awaitFiles(expected("files", FileSortMode.ORIGINAL).take(100))
        onMain { model.toggleNodeSelection(false, visibleIds.first()) }
        val chosen = files.selectedNodeIds
        verifyThreePages("files", FileSortMode.ORIGINAL)
        assertEquals(chosen, files.selectedNodeIds)
        onMain { model.openNode(directoryBNode); model.applyFileFilterSelection(FileFilterSelection(null, StorageNodeFilter.FOLDER)) }
        mode("type-folder")
        onMain { model.refreshCurrentTab() }
        verifyThreePages("folders", FileSortMode.ORIGINAL, directoryB)
        assertTrue(files.selectedNodeIds.isEmpty())
        assertTrue(trace().all { it.getString("type") == "FOLDER" })
    }

    @Test fun gCategoryPagingRetriesAndRejectsAResponseAfterTypeSwitch() {
        onMain { model.applyFileCategory(StorageFileCategory.DOCUMENT) }
        val ids = expected("files", FileSortMode.ORIGINAL)
        awaitFiles(ids.take(100)); mode("outage-category")
        more(); compose.waitUntil(15000) { files.paging.error != null }
        assertEquals(ids.take(100), visibleIds)
        lab("online"); more(); awaitFiles(ids.take(200))
        onMain { model.refreshCurrentTab() }; awaitFiles(ids.take(100)); mode("late-category")
        more(); compose.waitUntil(10000) { lab("status").getBoolean("waiting") }
        onMain { model.openNode(directoryBNode); model.applyFileFilterSelection(FileFilterSelection(null, StorageNodeFilter.FOLDER)) }
        awaitFiles(expected("folders", FileSortMode.ORIGINAL).take(100))
        lab("release"); compose.waitUntil(10000) { lab("status").getBoolean("delivered") }
        assertEquals(directoryB, files.currentFolderId)
        assertEquals(expected("folders", FileSortMode.ORIGINAL).take(100), visibleIds)
    }

    @Test fun hCategoryFilterSheetUsesPagedQueryAndNarrowGridReachesTheEnd() {
        mode("category-sheet")
        compose.onNodeWithContentDescription("筛选设置").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("文档").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("确定").performSemanticsAction(SemanticsActions.OnClick)
        awaitFiles(expected("files", FileSortMode.ORIGINAL).take(100))
        assertEquals(StorageFileCategory.DOCUMENT, files.category)
        compose.onNodeWithContentDescription("宫格视图").performSemanticsAction(SemanticsActions.OnClick)
        more(); awaitFiles(expected("files", FileSortMode.ORIGINAL).take(200))
        more(); awaitFiles(expected("files", FileSortMode.ORIGINAL))
        compose.onNode(list).performScrollToIndex(204)
        compose.onNodeWithText("sample-205.txt").assertIsDisplayed()
    }

    private val trashIds get() = trash.items.map { it.id }
    private fun awaitTrash(ids: List<Long>, total: Int = 205) {
        compose.waitUntil(20000) { !trash.loading && !trash.paging.loading && trashIds == ids && trash.paging.totalItems == total }
        assertNull(trash.error)
        assertNull(trash.paging.error)
    }
    private fun openTrash() {
        onMain { model.selectTab(AppTab.TRASH); model.applyTrashFilter(StorageNodeFilter.FILE) }
        awaitTrash(expected("trashFiles", FileSortMode.ORIGINAL).take(100))
    }
    private fun moreTrash() {
        compose.onNode(list).performScrollToIndex(trashIds.size)
        compose.onNodeWithText(if (trash.paging.error == null) "加载更多" else "重试加载").performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun verifyTrashPages(dataset: String, sort: FileSortMode) {
        val ids = expected(dataset, sort)
        awaitTrash(ids.take(100))
        moreTrash(); awaitTrash(ids.take(200))
        moreTrash(); awaitTrash(ids)
        assertNull(trash.paging.nextPage)
        assertEquals(3, trash.paging.loadedPage)
        assertEquals(3, trash.paging.totalPages)
        assertEquals(205, trashIds.toSet().size)
        val q = sort.serverSort(trashMode = true)
        val type = if (dataset == "trashFolders") "FOLDER" else "FILE"
        val requests = trace().filter { it.getString("endpoint") == "/api/storage/trash" && it.getString("type") == type &&
            it.getString("sortBy") == q.field && it.getString("sortDirection") == q.direction && it.getString("result") == "ok" }
        assertEquals(listOf(100, 100, 5), requests.takeLast(3).map { it.getJSONArray("ids").length() })
        assertEquals(ids.chunked(100), requests.takeLast(3).map { it.getJSONArray("ids").ids() })
    }

    @Test fun iTrashUsesServerOrderingForAll205Rows() {
        openTrash()
        for (sort in FileSortMode.entries) {
            mode("trash-sort-${sort.name}")
            onMain { if (trash.sortMode == sort) model.refreshCurrentTab() else model.applyFileSort(true, sort) }
            verifyTrashPages("trashFiles", sort)
        }
    }

    @Test fun jTrashDiscardsOldPagesWhenSortKeywordOrFilterChanges() {
        openTrash(); mode("late-trash-sort")
        moreTrash(); compose.waitUntil(10000) { lab("status").getBoolean("waiting") }
        onMain { model.applyFileSort(true, FileSortMode.SIZE_DESC) }
        awaitTrash(expected("trashFiles", FileSortMode.SIZE_DESC).take(100))
        lab("release"); compose.waitUntil(10000) { lab("status").getBoolean("delivered") }
        assertEquals(expected("trashFiles", FileSortMode.SIZE_DESC).take(100), trashIds)
        onMain { model.applyFileSort(true, FileSortMode.ORIGINAL) }
        val all = expected("trashFiles", FileSortMode.ORIGINAL)
        awaitTrash(all.take(100)); mode("late-trash-keyword")
        moreTrash(); compose.waitUntil(10000) { lab("status").getBoolean("waiting") }
        val rows = fixture.getJSONObject("rows").getJSONArray("trashFiles")
        val matched = (0 until rows.length()).map(rows::getJSONObject)
            .filter { it.getString("name").startsWith("trash-0") }.map { it.getLong("id") }.toSet()
        val searched = all.filter { it in matched }
        onMain { model.updateTrashKeyword("trash-0"); model.submitTrashSearch() }
        awaitTrash(searched, searched.size)
        lab("release"); compose.waitUntil(10000) { lab("status").getBoolean("delivered") }
        assertEquals(searched, trashIds)
        onMain { model.clearTrashSearch() }; awaitTrash(all.take(100)); mode("late-trash-filter")
        moreTrash(); compose.waitUntil(10000) { lab("status").getBoolean("waiting") }
        onMain { model.applyTrashFilter(StorageNodeFilter.FOLDER) }
        awaitTrash(expected("trashFolders", FileSortMode.ORIGINAL).take(100))
        lab("release"); compose.waitUntil(10000) { lab("status").getBoolean("delivered") }
        assertEquals(expected("trashFolders", FileSortMode.ORIGINAL).take(100), trashIds)
        verifyTrashPages("trashFolders", FileSortMode.ORIGINAL)
    }

    @Test fun kTrashRetryRetainsPagesCountsAndSelection() {
        openTrash(); mode("outage-trash")
        val ids = expected("trashFiles", FileSortMode.ORIGINAL)
        onMain { model.toggleNodeSelection(true, ids.first()) }
        moreTrash(); compose.waitUntil(15000) { trash.paging.error != null }
        assertEquals(ids.take(100), trashIds)
        assertEquals(setOf(ids.first()), trash.selectedNodeIds)
        assertEquals(205, trash.paging.totalItems)
        assertEquals(1, trash.paging.loadedPage)
        lab("online"); moreTrash(); awaitTrash(ids.take(200))
        assertEquals(setOf(ids.first()), trash.selectedNodeIds)
        moreTrash(); awaitTrash(ids)
        onMain { model.selectAllVisibleNodes(true) }
        assertEquals(ids.toSet(), trash.selectedNodeIds)
        onMain { model.clearNodeSelection(true) }
        assertEquals(ids, trashIds)
        assertTrue(trash.selectedNodeIds.isEmpty())
    }

    @Test fun lTrashNarrowGridReachesItem205() {
        mode("trash-grid"); openTrash()
        compose.onNodeWithContentDescription("宫格视图").performSemanticsAction(SemanticsActions.OnClick)
        verifyTrashPages("trashFiles", FileSortMode.ORIGINAL)
        compose.onNode(list).performScrollToIndex(204)
        compose.onNodeWithText("trash-001.txt").assertIsDisplayed()
    }

    @Test fun zRestoringTheLastPageAndDeletingAcrossPagesUpdatesTotalsAndSelection() {
        openTrash(); mode("trash-mutation")
        val all = expected("trashFiles", FileSortMode.ORIGINAL)
        moreTrash(); awaitTrash(all.take(200)); moreTrash(); awaitTrash(all)
        val restored = all.takeLast(5).toSet()
        onMain { restored.forEach { model.toggleNodeSelection(true, it) }; model.restoreSelectedNodes() }
        val remaining = all.filterNot { it in restored }
        awaitTrash(remaining.take(100), 200)
        assertFalse(trash.isBatchActing)
        assertTrue(trash.selectedNodeIds.isEmpty())
        assertEquals(1, trash.paging.loadedPage)
        assertEquals(2, trash.paging.totalPages)
        moreTrash(); awaitTrash(remaining, 200)
        assertNull(trash.paging.nextPage)
        val deleted = setOf(remaining.first(), remaining.last())
        onMain { deleted.forEach { model.toggleNodeSelection(true, it) }; model.permanentlyDeleteSelectedNodes() }
        val expected = remaining.filterNot { it in deleted }
        awaitTrash(expected.take(100), 198)
        assertFalse(trash.isBatchActing)
        assertTrue(trash.selectedNodeIds.isEmpty())
        assertEquals(1, trash.paging.loadedPage)
        moreTrash(); awaitTrash(expected, 198)
        assertNull(trash.paging.nextPage)
        assertEquals(198, trashIds.toSet().size)
    }
}
