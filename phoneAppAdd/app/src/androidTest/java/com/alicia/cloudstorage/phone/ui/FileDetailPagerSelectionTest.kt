package com.alicia.cloudstorage.phone.ui

import android.content.ComponentName
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FileDetailPagerSelectionTest {
    @Test
    fun loadingSiblingsKeepsTheOpenedFileWhenItsIndexChanges() {
        val opened = StorageNode(
            id = 22, parentId = 2, name = "handoff.pdf", type = StorageNodeType.FILE,
            size = 10, extension = "pdf", mimeType = "application/pdf", updatedAt = "", deletedAt = null,
        )
        val sibling = opened.copy(id = 11, name = "another.pdf")
        val state = mutableStateOf(FileDetailUiState(currentNode = opened))
        val initialSelection = CountDownLatch(1)
        val expandedSelection = CountDownLatch(1)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val component = ComponentName(instrumentation.targetContext, ComponentActivity::class.java)
        val monitor = instrumentation.addMonitor(ComponentActivity::class.java.name, null, false)
        var host: ComponentActivity? = null
        try {
            val launch = instrumentation.uiAutomation.executeShellCommand("am start -W -n ${component.flattenToString()}")
            ParcelFileDescriptor.AutoCloseInputStream(launch).use { it.readBytes() }
            val activity = checkNotNull(monitor.waitForActivityWithTimeout(5000) as? ComponentActivity)
            host = activity
            instrumentation.runOnMainSync {
                activity.setContent {
                    FileDetailGalleryPager(
                        state = state.value,
                        scrollEnabled = true,
                        onNodeSelected = { nodeId ->
                            val current = state.value
                            val index = current.galleryNodes.indexOfFirst { it.id == nodeId }
                            state.value = current.copy(currentNode = current.galleryNodes[index], galleryIndex = index)
                            if (current.galleryNodes.size == 1) initialSelection.countDown() else expandedSelection.countDown()
                        },
                        onRetry = {},
                        onImageZoomedChange = {},
                    )
                }
            }
            assertTrue("initial file displayed", initialSelection.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                state.value = state.value.copy(galleryNodes = listOf(sibling, opened), galleryIndex = 1)
            }
            assertTrue("sibling list displayed", expandedSelection.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertEquals(opened.id, state.value.currentNode.id)
                assertEquals(1, state.value.galleryIndex)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            instrumentation.runOnMainSync { host?.finish() }
        }
    }
}
