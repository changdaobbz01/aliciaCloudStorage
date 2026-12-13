package com.alicia.cloudstorage.phone.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.view.WindowCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Fixed-state screenshots and callback contracts; update actions never download a package. */
class SharedDialogsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: ComponentActivity
    private val file = StorageNode(7, null, "项目验收说明-较长文件名.txt", StorageNodeType.FILE,
        1536, "txt", "text/plain", "2026-12-13T10:00:00", null)
    private val folder = file.copy(id = 8, name = "接收资料的目标文件夹", type = StorageNodeType.FOLDER, size = 0, extension = null, mimeType = null)

    @After fun finish() { if (::host.isInitialized) inst.runOnMainSync { host.finish() } }

    @Test fun captureDialogsAndVerifyCallbacks() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("sharedDialogPrototypes") == "true")
        val output = File(inst.targetContext.cacheDir, "shared-dialog-prototypes").apply { mkdirs() }
        val image = File(output, "fixture.png")
        val bitmap = Bitmap.createBitmap(100, 70, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val pdfFile = File(output, "fixture.pdf")
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(300, 200, 1).create())
            page.canvas.drawColor(Color.WHITE)
            page.canvas.drawText("Shared UI preview fixture", 15f, 50f, Paint().apply { color = Color.BLACK; textSize = 15f })
            pdf.finishPage(page)
            pdfFile.outputStream().use { pdf.writeTo(it) }
        } finally { pdf.close() }
        val monitor = inst.addMonitor(ComponentActivity::class.java.name, null, false)
        try {
            val component = ComponentName(inst.targetContext, ComponentActivity::class.java)
            val fd = inst.uiAutomation.executeShellCommand("am start -W -n " + component.flattenToString())
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
            host = inst.waitForMonitorWithTimeout(monitor, 8000) as ComponentActivity
        } finally { inst.removeMonitor(monitor) }
        val scene = mutableIntStateOf(1)
        val selected = mutableStateOf<Long?>(null)
        var action = ""
        var dismissed = 0
        inst.runOnMainSync {
            WindowCompat.setDecorFitsSystemWindows(host.window, false)
            host.setContent {
                AliciaCloudTheme {
                    key(scene.intValue) {
                        Box(Modifier.fillMaxSize().background(ScreenBackground).testTag("shared-dialog-frame")) {
                            val index = scene.intValue
                            when (index) {
                                1 -> UploadSheet({ dismissed++ }, { action = "upload-$it" }, { action = "folder" }, { action = "create" })
                                2, 3, 4, 5 -> NodeActionSheet(NodeActionContext(if (index == 3) folder else file, index == 4), index == 5,
                                    { dismissed++ }, { action = "preview" }, { action = "download" }, { action = "share" }, { action = "rename" },
                                    { action = "move" }, { action = "trash" }, { action = "restore" }, { action = "delete" })
                                6 -> CreateFolderDialog(false, { dismissed++ }, { action = it })
                                7 -> MoveTargetSheet(ExplorerUiState(moveTargetFolders = listOf(folder)), selected.value, { selected.value = it }, { dismissed++ }, { action = "move-confirm" })
                                8 -> AliciaConfirmDialog("彻底删除所选文件？", "删除后无法恢复。", "彻底删除", { dismissed++ }, { action = "confirm" })
                                9, 10, 11 -> AppUpdateDialog(AppUpdateState("0.1.15", "0.1.16", "界面组件整理与交互复核", "http://127.0.0.1:1/never-download.apk",
                                    downloading = index != 9, downloadProgress = if (index == 10) 41 else null), { dismissed++ }, { action = "update" })
                                else -> PreviewDialog(FilePreviewState(visible = true, fileName = file.name,
                                    loading = index == 13,
                                    error = if (index == 14) "隔离预览加载失败" else null,
                                    kind = when (index) { 12 -> PreviewKind.TEXT; 16 -> PreviewKind.IMAGE; 17 -> PreviewKind.PDF; 18 -> PreviewKind.VIDEO; else -> null },
                                    textContent = "验收文件内容\n保持原有样式、回调和状态生命周期。",
                                    previewUrl = if (index == 16) Uri.fromFile(image).toString() else null,
                                    localFilePath = if (index == 17) pdfFile.absolutePath else null), { dismissed++ })
                            }
                        }
                    }
                }
            }
        }
        val scenes = InstrumentationRegistry.getArguments().getString("sharedDialogScenes")
            ?.split(",")?.map(String::toInt) ?: (1..18).toList()
        for (index in scenes) {
            val animated = index == 5 || index == 13
            if (animated) compose.mainClock.autoAdvance = false
            compose.runOnIdle { scene.intValue = index; action = "" }
            if (animated) compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
            if (index == 16) compose.waitUntil(10000) { compose.onAllNodesWithText("正在加载图片").fetchSemanticsNodes().isEmpty() }
            if (index == 17) compose.waitUntil(10000) { compose.onAllNodesWithText("正在加载 PDF 页面").fetchSemanticsNodes().isEmpty() }
            when (index) {
                3 -> compose.onNodeWithText("下载文件夹").assertExists()
                4 -> compose.onNodeWithText("恢复").assertExists()
                5 -> compose.onNodeWithText("正在处理").assertExists()
                10 -> compose.onNodeWithText("正在下载安装包 41%").assertExists()
                11 -> compose.onNodeWithText("正在下载安装包...").assertExists()
                14 -> compose.onNodeWithText("隔离预览加载失败").assertExists()
                15 -> compose.onNodeWithText("当前文件暂不支持内置预览，请先下载查看。").assertExists()
                17 -> compose.onNodeWithText("PDF 预览加载失败，请下载查看。").assertDoesNotExist()
                18 -> compose.onNodeWithText("此类型建议使用系统播放器打开。").assertExists()
            }
            Thread.sleep(InstrumentationRegistry.getArguments().getString("captureSettleMillis")?.toLong()
                ?: if (index == scenes.first()) 1000 else 250)
            val shot = inst.uiAutomation.takeScreenshot()!!
            File(output, "%02d.png".format(index)).outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            compose.mainClock.autoAdvance = true
            when (index) {
                1 -> { compose.onNodeWithText("文档").performClick(); assertTrue(action.startsWith("upload-")) }
                2 -> { compose.onNodeWithText("重命名").performClick(); assertEquals("rename", action) }
                3 -> { compose.onNodeWithText("下载文件夹").performClick(); assertEquals("download", action) }
                4 -> { compose.onNodeWithText("恢复").performClick(); assertEquals("restore", action) }
                5 -> compose.onNodeWithText("重命名").assertDoesNotExist()
                7 -> {
                    compose.onNodeWithText(folder.name).performClick(); assertEquals(folder.id, selected.value)
                    compose.onNodeWithText("移动到这里").performClick(); assertEquals("move-confirm", action)
                }
                8 -> { compose.onNodeWithText("彻底删除").performClick(); assertEquals("confirm", action) }
                9 -> { compose.onNodeWithText("立即更新").performClick(); assertEquals("update", action) }
                10, 11 -> {
                    val previous = dismissed
                    inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); compose.waitForIdle()
                    assertEquals(previous, dismissed)
                    compose.onNodeWithText("下载中").assertIsNotEnabled()
                    compose.onNodeWithText("稍后").assertIsNotEnabled()
                }
                12 -> {
                    val previous = dismissed
                    compose.onNodeWithText("关闭").performClick(); assertEquals(previous + 1, dismissed)
                }
            }
            if (index == 2 && InstrumentationRegistry.getArguments().getString("verifyScrollableActions") == "true") {
                compose.onNodeWithText("移入回收站").performScrollTo().assertIsDisplayed()
                val last = inst.uiAutomation.takeScreenshot()!!
                File(output, "02-last-row.png").outputStream().use { last.compress(Bitmap.CompressFormat.PNG, 100, it) }
                compose.onNodeWithText("移入回收站").performClick()
                assertEquals("trash", action)
            }
        }
    }
}
