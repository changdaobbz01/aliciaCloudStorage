package com.alicia.cloudstorage.phone.ui

import androidx.compose.ui.test.performClick
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PreviewIsolationTest:AsyncIsolationFixture() {
    @Test fun closeIgnoresLateSuccess()=runBlocking {
        val pending=gate("preview-close",objectPath(textA))
        main { model.previewFile(textA) };seen(pending)
        text("关闭").performClick()
        assertFalse(preview.visible)
        release(pending)
        note("after close and delayed200: visible=${preview.visible} file=${preview.fileName}")
        assertFalse("old response reopened closed preview",preview.visible)
    }

    @Test fun newerPdfKeepsItsCacheAfterOldPdfCompletes()=runBlocking {
        val pending=gate("old-pdf",objectPath(pdfA))
        main { model.previewFile(pdfA) };seen(pending)
        main { model.previewFile(pdfB) }
        await { !preview.loading && preview.localFilePath!=null }
        val current=File(preview.localFilePath!!)
        assertTrue(current.exists());assertEquals(pdfB.name,preview.fileName)
        release(pending)
        await { previewFiles()==setOf(current) }
        assertEquals(pdfB.name,preview.fileName);assertTrue(current.exists())
        text("关闭").performClick()
        await { previewFiles().isEmpty() }
        note("new PDF survived old response; only owned cache remained, close removed it")
    }

    @Test fun oldFailureCannotDeleteCurrentPdfCache()=runBlocking {
        val pending=gate("old-error",objectPath(textA),503)
        main { model.previewFile(textA) };seen(pending)
        main { model.previewFile(pdfB) };await { preview.localFilePath!=null && !preview.loading }
        val current=File(preview.localFilePath!!)
        val notices=messages.toList()
        release(pending)
        assertTrue("old failure deleted current cache",current.exists())
        assertEquals(pdfB.name,preview.fileName);assertNull(preview.error)
        assertEquals(notices,messages.toList())
    }

    @Test fun oldUnauthorizedCannotExpireNewAccount() {
        val pending=gate("preview-auth","/api/storage/files/${textA.id}/access-url",401)
        main { model.previewFile(textA) };seen(pending)
        changeAccount()
        val notices=messages.toList()
        release(pending)
        assertEquals(89L,model.uiState.value.currentUser?.id)
        assertEquals(other,model.uiState.value.authToken);assertFalse(preview.visible)
        assertEquals(notices,messages.toList())
    }

    @Test fun oldOriginCannotOverwritePreviewAfterServiceSwitch()=runBlocking {
        val pending=gate("preview-origin",objectPath(textA))
        main { model.previewFile(textA) };seen(pending)
        changeService(secondary)
        main { model.previewFile(textB) };await { !preview.loading && preview.textContent.contains("text-B-") }
        release(pending)
        assertEquals(secondary,model.uiState.value.baseUrl)
        assertEquals(textB.name,preview.fileName);assertTrue(preview.textContent.contains("text-B-"))
    }

    @Test fun closeAndReopenSameFileRejectsOldFailure()=runBlocking {
        val pending=gate("same-file",objectPath(textA),503)
        main { model.previewFile(textA) };seen(pending)
        text("关闭").performClick()
        main { model.previewFile(textA) };await { !preview.loading && preview.textContent.contains("text-A-") }
        release(pending)
        assertTrue(preview.visible);assertNull(preview.error);assertTrue(preview.textContent.contains("text-A-"))
    }

    @Test fun roundTripToSameSessionStillInvalidatesOldRequest()=runBlocking {
        val pending=gate("same-session",objectPath(textA))
        main { model.previewFile(textA) };seen(pending)
        changeService(secondary);changeService(base)
        main { model.previewFile(textB) };await { !preview.loading && preview.textContent.contains("text-B-") }
        release(pending)
        assertEquals(base,model.uiState.value.baseUrl);assertEquals(receiver,model.uiState.value.authToken)
        assertEquals(textB.name,preview.fileName)
    }

    @Test fun clearingViewModelDiscardsPendingPdfFile()=runBlocking {
        val pending=gate("cleared-pdf",objectPath(pdfA))
        main { model.previewFile(pdfA) };seen(pending)
        main { host.finish() }
        inst.waitForIdleSync()
        release(pending)
        await { previewFiles().isEmpty() }
        note("onCleared canceled pending PDF; repository partial file cleanup left no preview cache")
    }
}
