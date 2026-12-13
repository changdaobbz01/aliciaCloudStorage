package com.alicia.cloudstorage.phone.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.*
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Opt-in, fixed-data baseline for the incoming-share page and its dialogs. */
class IncomingShareScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val code = "sharebaseline2026"
    private val nodes = listOf(
        node(1, null, "项目资料", StorageNodeType.FOLDER),
        node(2, 1, "会议记录与验收说明-较长文件名.txt", StorageNodeType.FILE, 1536),
        node(3, 1, "参考附件", StorageNodeType.FOLDER),
        node(4, 3, "设计说明.pdf", StorageNodeType.FILE, 3072),
    )
    private fun node(id: Long, parent: Long?, name: String, type: StorageNodeType, size: Long = 0) =
        StorageNode(id, parent, name, type, size, name.substringAfterLast('.', "").ifBlank { null },
            "application/octet-stream", "2026-12-13T10:00:00", null)

    @Test fun captureIncomingShareStates() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("incomingSharePrototypes") == "true")
        val out = File(inst.targetContext.cacheDir, "incoming-share-prototypes").apply { mkdirs() }
        val scene = mutableIntStateOf(1)
        val status = ShareLinkStatusResponse(code, "项目资料分享", true, false, null, null)
        val detail = ShareLinkDetailResponse(code, "项目资料分享", "分享者", null, true, true, listOf(1), nodes)
        val basic = IncomingShareUiState(activeShareCode = code, status = status, detail = detail,
            expandedFolderIds = setOf(1, 3), selectedNodeIds = setOf(1, 2, 3, 4))
        val state = mutableStateOf(basic)
        var confirmed = 0
        var dismissed = 0
        compose.runOnUiThread { WindowCompat.setDecorFitsSystemWindows(compose.activity.window, false) }
        compose.setContent {
            AliciaCloudTheme {
                key(scene.intValue) {
                    Box(Modifier.fillMaxSize().background(ScreenBackground).testTag("incoming-share-frame")) {
                        if (scene.intValue == 10) {
                            IncomingSharePromptDialog(onDismissRequest = { dismissed++ }, onConfirm = { confirmed++ })
                        } else {
                            IncomingSharePage(state.value, loggedIn = scene.intValue != 6,
                                baseUrl = "http://127.0.0.1:1", authToken = "fixed-fixture",
                                onDismiss = { dismissed++ }, onContinueLogin = {}, onVerifyPassword = {},
                                onToggleFolder = { id -> state.value = state.value.copy(expandedFolderIds =
                                    if (id in state.value.expandedFolderIds) state.value.expandedFolderIds - id else state.value.expandedFolderIds + id) },
                                onToggleNode = { id -> state.value = state.value.copy(selectedNodeIds = ShareTreeSelection.toggle(nodes, state.value.selectedNodeIds, id)) },
                                onOpenSaveTarget = { state.value = state.value.copy(saveTargetPickerOpen = true) },
                                onCloseSaveTarget = { state.value = state.value.copy(saveTargetPickerOpen = false) },
                                onSelectSaveTarget = { id -> state.value = state.value.copy(saveTargetParentId = id) }, onSave = {})
                        }
                    }
                }
            }
        }
        val scenes = InstrumentationRegistry.getArguments().getString("incomingShareScenes")
            ?.split(",")?.map(String::toInt) ?: (1..12).toList()
        for (index in scenes) {
            if (index == 11) compose.mainClock.autoAdvance = false
            compose.runOnIdle {
                scene.intValue = index
                state.value = when (index) {
                    1 -> basic.copy(detail = null, status = status.copy(title = null, requiresPassword = true))
                    2 -> basic.copy(detail = null, status = status.copy(title = null, requiresPassword = true), passwordError = "提取码不正确。")
                    3 -> basic.copy(expandedFolderIds = emptySet())
                    5 -> basic.copy(saveTargetPickerOpen = true, saveTargetFolders = listOf(node(23, null, "接收资料的目标文件夹", StorageNodeType.FOLDER)))
                    6 -> basic.copy(detail = null)
                    7 -> basic.copy(detail = null, status = status.copy(available = false, reason = "分享已过期"))
                    8 -> basic.copy(detail = detail.copy(allowSave = false), selectedNodeIds = emptySet())
                    9 -> basic.copy(saving = true)
                    11 -> basic.copy(detail = null, statusLoading = true)
                    12 -> basic.copy(detail = detail.copy(items = emptyList(), rootNodeIds = emptyList()), selectedNodeIds = emptySet())
                    else -> basic
                }
            }
            if (index == 11) compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
            when (index) {
                1 -> compose.onNodeWithText("请输入提取码").assertExists()
                2 -> compose.onNodeWithText("提取码不正确。").assertExists()
                3 -> compose.onNodeWithText("展开").assertExists()
                4 -> compose.onNodeWithText("已选 4 项").assertExists()
                6 -> compose.onNodeWithText("请先登录后查看和保存分享内容。").assertExists()
                7 -> compose.onNodeWithText("分享已过期").assertExists()
                8 -> compose.onNodeWithText("保存选中").assertDoesNotExist()
                9 -> compose.onNodeWithText("保存中").assertExists()
                12 -> compose.onNodeWithText("分享内容为空").assertExists()
            }
            // The loading spinner is animated; capture its layout, not a random frame.
            Thread.sleep(InstrumentationRegistry.getArguments().getString("captureSettleMillis")?.toLong() ?: 250)
            val bitmap = if (index == 5 || index == 10) inst.uiAutomation.takeScreenshot()!!
                else compose.onNodeWithTag("incoming-share-frame").captureToImage().asAndroidBitmap()
            File(out, "%02d.png".format(index)).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            compose.mainClock.autoAdvance = true
            if (index == 5) {
                compose.onNodeWithText("接收资料的目标文件夹").performClick()
                compose.runOnIdle { assertEquals(23L, state.value.saveTargetParentId) }
                compose.onNodeWithText("确定").performClick()
                compose.runOnIdle { assertFalse(state.value.saveTargetPickerOpen) }
            }
            if (index == 10) {
                compose.onNodeWithText("查看").performClick()
                compose.runOnIdle { assertEquals(1, confirmed); assertEquals(0, dismissed) }
            }
        }
    }
}
