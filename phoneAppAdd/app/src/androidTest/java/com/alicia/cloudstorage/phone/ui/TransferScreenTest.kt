package com.alicia.cloudstorage.phone.ui

import android.graphics.Bitmap
import android.content.ComponentName
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TransferScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule
    val compose = createEmptyComposeRule()
    private var host: ComponentActivity? = null
    @After fun finishHost() { instrumentation.runOnMainSync { host?.finish() } }

    @Test
    fun pauseAndRetryKeepActionsInTheTransferRow() {
        val monitor = instrumentation.addMonitor(ComponentActivity::class.java.name, null, false)
        try {
            val component = ComponentName(instrumentation.targetContext, ComponentActivity::class.java)
            val fd = instrumentation.uiAutomation.executeShellCommand("am start -W -f 0x10008000 -n " + component.flattenToString())
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
            host = checkNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 8000) as? ComponentActivity)
        } finally { instrumentation.removeMonitor(monitor) }
        val running = TransferTask(
            id = 1L,
            kind = TransferKind.DOWNLOAD,
            itemKind = TransferItemKind.FILE,
            title = "beam_immersive_final.png",
            status = TransferStatus.RUNNING,
            transferredBytes = 242 * 1024L,
            totalBytes = 379 * 1024L,
            bytesPerSecond = 96 * 1024L,
        )
        val failed = running.copy(
            id = 2L,
            title = "add-verify-grid.png",
            status = TransferStatus.FAILED,
            bytesPerSecond = null,
            errorMessage = "网络连接中断",
        )
        val tasks = mutableStateOf(listOf(running, failed))

        instrumentation.runOnMainSync { host!!.setContent {
            AliciaCloudTheme {
                Scaffold(containerColor = AliciaDesign.Background) { padding ->
                    TransferScreen(
                        paddingValues = padding,
                        tasks = tasks.value,
                        selectedTab = TransferPanelTab.DOWNLOADS,
                        onTab = {},
                        onCancel = {},
                        onRetry = { id ->
                            tasks.value = tasks.value.map { task ->
                                if (task.id == id) task.copy(status = TransferStatus.PREPARING) else task
                            }
                        },
                        onTogglePause = { id ->
                            tasks.value = tasks.value.map { task ->
                                if (task.id == id) task.copy(paused = !task.paused) else task
                            }
                        },
                    )
                }
            }
        } }

        compose.onNodeWithText("进行中").performClick()
        compose.onNodeWithText("beam_immersive_final.png").assertIsDisplayed()
        screenshot("transfer-running")
        compose.onNodeWithText("暂停").performClick()
        compose.onNodeWithText("已暂停", substring = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(running.transferredBytes, tasks.value.first().transferredBytes) }
        screenshot("transfer-paused")
        compose.onNodeWithText("继续").performClick()
        compose.onNodeWithText("暂停").assertIsDisplayed()

        compose.onNodeWithText("失败").performClick()
        compose.onNodeWithText("网络连接中断", substring = true).assertIsDisplayed()
        screenshot("transfer-failed")
        compose.onNodeWithText("重试").performClick()
        compose.onNodeWithText("已开始重试，可在「进行中」查看").assertIsDisplayed()
        screenshot("transfer-retry-feedback")
        compose.onNodeWithText("进行中").performClick()
        compose.onNodeWithText("add-verify-grid.png").assertIsDisplayed()
    }

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("visualArtifacts") != "true") return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val directory = File(instrumentation.targetContext.cacheDir, "alicia-transfer-visual").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }
}
