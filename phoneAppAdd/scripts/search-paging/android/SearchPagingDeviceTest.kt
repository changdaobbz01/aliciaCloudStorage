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

class SearchPagingDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val testName = TestName()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val base = "http://127.0.0.1:18787"
    private lateinit var host: ComponentActivity
    private lateinit var model: MainViewModel
    private lateinit var fixture: JSONObject
    private val directoryA get() = fixture.getLong("a")
    private val directoryB get() = fixture.getLong("b")
    private val localIds get() = fixture.getJSONArray("local").ids()
    private val globalIds get() = fixture.getJSONArray("ids").ids()
    private val files get() = model.uiState.value.files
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
        require(context.packageName == "com.alicia.cloudstorage.phone.searchpagecheck")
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
        val width = if (testName.methodName == "narrowGridCanReachLastResult") 340 else 360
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
        awaitRows(listOf(directoryA, directoryB), FileSearchScope.CURRENT_FOLDER, "")
    }

    @After fun stop() {
        instrumentation.runOnMainSync {
            if (::model.isInitialized) model.viewModelScope.cancel()
            if (::host.isInitialized) host.finish()
        }
    }

    private fun tap(label: String) {
        compose.waitUntil(15000) {
            !model.uiState.value.shouldShowGlobalLoading() &&
                compose.onAllNodesWithContentDescription("正在加载，请稍候").fetchSemanticsNodes().isEmpty()
        }
        instrumentation.uiAutomation.waitForIdle(450, 5000)
        val bounds = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        val offset = IntArray(2)
        instrumentation.runOnMainSync {
            check(host.hasWindowFocus())
            host.window.decorView.getLocationOnScreen(offset)
        }
        val x = offset[0] + (bounds.left + bounds.width / 3).toInt()
        val y = offset[1] + bounds.center.y.toInt()
        shell("input tap $x $y")
    }

    private fun press(description: String) {
        compose.onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun search(word: String) {
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement(word)
        field.performImeAction()
        compose.waitUntil(5000) {
            ViewCompat.getRootWindowInsets(host.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == false
        }
    }

    private fun awaitRows(expected: List<Long>, scope: FileSearchScope, word: String) {
        compose.waitUntil(15000) {
            !files.loading && files.searchScope == scope && files.submittedKeyword == word && visibleIds == expected
        }
        assertNull(files.error)
        assertNull(files.paging.error)
    }

    private fun local(scenario: String) {
        lab(scenario)
        tap("paging-205")
        compose.waitUntil(15000) { files.currentFolderId == directoryA && !files.loading && visibleIds.size == 100 }
        search("needle")
        awaitRows(localIds.take(100), FileSearchScope.CURRENT_FOLDER, "needle")
    }

    private fun global() {
        press("首页")
        compose.waitUntil(10000) { model.uiState.value.selectedTab == AppTab.HOME }
        press("搜索全盘文件")
        search("needle")
        awaitRows(globalIds.take(100), FileSearchScope.GLOBAL, "needle")
    }

    private fun more(label: String = "加载更多") {
        compose.onNode(list).performScrollToIndex(visibleIds.size)
        tap(label)
    }

    private fun trace(word: String): List<JSONObject> {
        val rows = lab("status").getJSONArray("trace")
        return (0 until rows.length()).map(rows::getJSONObject).filter { it.getString("keyword") == word }
    }

    private fun checkPages(expected: List<Long>, parent: Long, recursive: Boolean) {
        val pages = trace("needle").filter { it.getString("result") == "ok" }
        assertEquals((1..pages.size).toList(), pages.map { it.getInt("page") })
        assertTrue(pages.all { it.getLong("folder") == parent && it.getBoolean("recursive") == recursive && it.getInt("size") == 100 })
        assertEquals(expected.chunked(100), pages.map { it.getJSONArray("ids").ids() })
    }

    private fun holdSecondPage(mode: String) {
        local(mode)
        more()
        compose.waitUntil(10000) { lab("status").getBoolean("waiting") }
        assertTrue(files.paging.loading)
    }

    private fun release() {
        lab("release")
        compose.waitUntil(10000) { lab("status").getBoolean("delivered") }
        compose.waitForIdle()
    }

    @Test fun currentDirectoryReturnsOnlyIts105Matches() {
        local("local")
        more()
        awaitRows(localIds, FileSearchScope.CURRENT_FOLDER, "needle")
        assertNull(files.paging.nextPage)
        compose.onNodeWithText("加载更多").assertDoesNotExist()
        checkPages(localIds, directoryA, false)
    }

    @Test fun globalSearchReturns205AndRetainsScopeOnNewKeyword() {
        lab("global")
        global()
        more()
        awaitRows(globalIds.take(200), FileSearchScope.GLOBAL, "needle")
        more()
        awaitRows(globalIds, FileSearchScope.GLOBAL, "needle")
        assertNull(files.paging.nextPage)
        checkPages(globalIds, 0, true)
        compose.onNode(hasSetTextAction()).performTextClearance()
        search("pivot")
        awaitRows(listOf(208L, 209L), FileSearchScope.GLOBAL, "pivot")
        assertTrue(trace("pivot").single().getBoolean("recursive"))
        press("清除搜索")
        awaitRows(listOf(directoryA, directoryB), FileSearchScope.CURRENT_FOLDER, "")
    }

    @Test fun retryOnlyFetchesTheFailedSecondPage() {
        local("outage")
        more()
        compose.waitUntil(15000) { files.paging.error != null }
        assertEquals(localIds.take(100), visibleIds)
        assertNull(files.error)
        assertEquals(2, files.paging.nextPage)
        lab("online")
        more("重试加载")
        awaitRows(localIds, FileSearchScope.CURRENT_FOLDER, "needle")
        checkPages(localIds, directoryA, false)
        assertTrue(trace("needle").any { it.getInt("page") == 2 && it.getString("result") == "offline" })
    }

    @Test fun changingKeywordDiscardsHeldPage() {
        holdSecondPage("late-word")
        search("pivot")
        awaitRows(listOf(208L), FileSearchScope.CURRENT_FOLDER, "pivot")
        release()
        assertEquals(listOf(208L), visibleIds)
        assertNull(files.paging.nextPage)
    }

    @Test fun changingDirectoryDiscardsHeldPage() {
        holdSecondPage("late-folder")
        tap("根目录")
        awaitRows(listOf(directoryA, directoryB), FileSearchScope.CURRENT_FOLDER, "")
        tap("paging-other")
        val expected = fixture.getJSONArray("bLocal").ids()
        awaitRows(expected, FileSearchScope.CURRENT_FOLDER, "")
        release()
        assertEquals(directoryB, files.currentFolderId)
        assertEquals(expected, visibleIds)
        assertEquals(2, files.paging.nextPage)
    }

    @Test fun sameWordInDifferentScopeDiscardsHeldPage() {
        holdSecondPage("late-scope")
        global()
        release()
        assertEquals(globalIds.take(100), visibleIds)
        assertEquals(2, files.paging.nextPage)
        more()
        awaitRows(globalIds.take(200), FileSearchScope.GLOBAL, "needle")
    }

    @Test fun pagingPreservesSelectedIdsAndCancelKeepsLoadedItems() {
        lab("selection")
        tap("paging-205")
        awaitRows(localIds.take(100), FileSearchScope.CURRENT_FOLDER, "")
        compose.onNodeWithText("needle-001.txt").performSemanticsAction(SemanticsActions.OnLongClick)
        tap("needle-002.txt")
        val chosen = localIds.take(2).toSet()
        assertEquals(chosen, files.selectedNodeIds)
        more()
        val all = localIds + fixture.getLong("altA")
        awaitRows(all, FileSearchScope.CURRENT_FOLDER, "")
        assertEquals(chosen, files.selectedNodeIds)
        tap("取消")
        assertTrue(files.selectedNodeIds.isEmpty())
        assertEquals(all, visibleIds)
    }

    @Test fun narrowGridCanReachLastResult() {
        local("grid")
        press("宫格视图")
        more()
        awaitRows(localIds, FileSearchScope.CURRENT_FOLDER, "needle")
        compose.onNode(list).performScrollToIndex(localIds.lastIndex)
        compose.onNodeWithText("needle-205.txt").assertIsDisplayed()
        compose.onNodeWithText("加载更多").assertDoesNotExist()
        press("列表视图")
        assertEquals(localIds, visibleIds)
    }
}
