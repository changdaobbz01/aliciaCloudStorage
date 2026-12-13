package com.alicia.cloudstorage.phone.ui

import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShareTargetIsolationTest:AsyncIsolationFixture() {
    @Test fun closeReopenRejectsOldFolderSnapshot()=runBlocking {
        openShare()
        val pending=gate("folders-old","/api/storage/folders")
        openPicker();seen(pending)
        text("取消").performClick()
        val latest=repo.createFolder(base,receiver,null,"Latest-"+prefix)
        openPicker();pickerReady()
        assertTrue(share.saveTargetFolders.any { it.id==latest.id })
        main { model.selectIncomingShareSaveTarget(latest.id) }
        release(pending)
        note("after reopen old list: latestPresent=${share.saveTargetFolders.any { it.id==latest.id }}")
        assertTrue("old folder response replaced new picker",share.saveTargetFolders.any { it.id==latest.id })
        assertEquals(latest.id,share.saveTargetParentId)
    }

    @Test fun changingShareRejectsOldFolderResponse()=runBlocking {
        openShare()
        val pending=gate("folders-share","/api/storage/folders")
        openPicker();seen(pending)
        main { model.closeIncomingShare() }
        val latest=repo.createFolder(base,receiver,null,"Fresh-"+prefix)
        openShare(shareB.shareCode);openPicker();pickerReady()
        release(pending)
        assertEquals(shareB.shareCode,share.activeShareCode)
        assertTrue(share.saveTargetFolders.any { it.id==latest.id })
    }

    @Test fun oldUnauthorizedCannotExpireNewAccountOrStopItsLoading() {
        openShare()
        val old=gate("folders-auth","/api/storage/folders",401)
        openPicker();seen(old)
        changeAccount();openShare(shareB.shareCode)
        val current=gate("folders-current","/api/storage/folders",actor=89)
        openPicker();seen(current)
        val notices=messages.toList()
        release(old)
        assertEquals(89L,model.uiState.value.currentUser?.id)
        assertTrue(share.saveTargetLoading);assertEquals(notices,messages.toList())
        release(current);pickerReady()
        assertTrue(share.saveTargetFolders.any { it.id==otherTarget.id })
        assertTrue(share.saveTargetFolders.none { it.id==target.id })
    }

    @Test fun changingServiceRejectsOldFolderList()=runBlocking {
        openShare()
        val old=gate("folders-origin","/api/storage/folders")
        openPicker();seen(old)
        changeService(secondary)
        val current=repo.createFolder(secondary,receiver,null,"Service-B-"+prefix)
        openShare(shareB.shareCode);openPicker();pickerReady()
        release(old)
        assertEquals(secondary,model.uiState.value.baseUrl)
        assertTrue(share.saveTargetFolders.any { it.id==current.id })
    }

    @Test fun oldFailureCannotFinishNewPickerLoading() {
        openShare()
        val old=gate("folders-error","/api/storage/folders",503)
        openPicker();seen(old)
        text("取消").performClick()
        val current=gate("folders-wait","/api/storage/folders")
        openPicker();seen(current)
        val notices=messages.toList()
        release(old)
        assertTrue(share.saveTargetLoading);assertEquals(notices,messages.toList())
        release(current);pickerReady()
        assertTrue(share.saveTargetFolders.any { it.id==target.id })
    }

    @Test fun closedPickerDoesNotRepopulateHiddenFolders() {
        openShare()
        val old=gate("folders-closed","/api/storage/folders")
        openPicker();seen(old)
        text("取消").performClick()
        val before=share.saveTargetFolders
        release(old)
        assertFalse(share.saveTargetPickerOpen);assertFalse(share.saveTargetLoading)
        assertEquals(before,share.saveTargetFolders)
    }
}
