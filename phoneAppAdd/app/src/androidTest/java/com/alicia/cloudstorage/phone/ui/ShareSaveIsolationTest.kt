package com.alicia.cloudstorage.phone.ui

import androidx.compose.ui.test.performClick
import com.alicia.cloudstorage.phone.data.AppTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShareSaveIsolationTest:AsyncIsolationFixture() {
    private fun pending(name:String,status:Int=200,actor:Long=88)=gate(name,"/api/share-links/${share.activeShareCode}/save",status,actor,"POST")
    private fun save() { text("保存选中").performClick() }
    @Test fun closeReopenRejectsLateSaveSuccess()=runBlocking {
        openShare();main { model.selectIncomingShareSaveTarget(target.id) }
        val old=pending("save-reopen")
        save();seen(old)
        assertTrue(lab("status","name" to old).getJSONArray("resultIds").length()>0)
        main { model.closeIncomingShare() };openShare()
        release(old)
        note("late save: share=${share.activeShareCode} tab=${model.uiState.value.selectedTab}")
        assertEquals("old save closed newly reopened share",shareA.shareCode,share.activeShareCode)
        assertEquals(AppTab.HOME,model.uiState.value.selectedTab)
        assertTrue(nodes(receiver,target.id).isNotEmpty())
    }

    @Test fun changingShareKeepsCurrentShareOnLateSuccess() {
        openShare();val old=pending("save-share")
        save();seen(old)
        main { model.closeIncomingShare() };openShare(shareB.shareCode)
        release(old)
        assertEquals(shareB.shareCode,share.activeShareCode);assertEquals(AppTab.HOME,model.uiState.value.selectedTab)
    }

    @Test fun oldSuccessCannotNavigateNewAccount()=runBlocking {
        openShare();main { model.selectIncomingShareSaveTarget(target.id) }
        val old=pending("save-account")
        save();seen(old)
        changeAccount();openShare(shareB.shareCode)
        val before=nodes(other).map { it.id }.toSet()
        val notices=messages.toList()
        release(old)
        assertEquals(89L,model.uiState.value.currentUser?.id);assertEquals(other,model.uiState.value.authToken)
        assertEquals(shareB.shareCode,share.activeShareCode);assertEquals(AppTab.HOME,model.uiState.value.selectedTab)
        assertEquals(before,nodes(other).map { it.id }.toSet());assertEquals(notices,messages.toList())
        assertTrue(nodes(receiver,target.id).isNotEmpty())
    }

    @Test fun oldOriginCannotNavigateNewService() {
        openShare();val old=pending("save-origin")
        save();seen(old)
        changeService(secondary);openShare(shareB.shareCode)
        release(old)
        assertEquals(secondary,model.uiState.value.baseUrl)
        assertEquals(shareB.shareCode,share.activeShareCode);assertEquals(AppTab.HOME,model.uiState.value.selectedTab)
    }

    @Test fun oldUnauthorizedCannotExpireAccountOrStopCurrentSave() {
        openShare();val old=pending("save-auth",401)
        save();seen(old)
        changeAccount();openShare(shareB.shareCode)
        main { model.selectIncomingShareSaveTarget(otherTarget.id) }
        val current=pending("save-new-account",actor=89)
        save();seen(current)
        val notices=messages.toList()
        release(old)
        assertEquals(89L,model.uiState.value.currentUser?.id);assertTrue(share.saving)
        assertEquals(notices,messages.toList())
        release(current)
        await { share.activeShareCode==null && model.uiState.value.files.currentFolderId==otherTarget.id }
        assertEquals(89L,model.uiState.value.currentUser?.id)
    }

    @Test fun oldFailureCannotClearNewSaveForSameShare() {
        openShare();val old=pending("save-error",503)
        save();seen(old)
        main { model.closeIncomingShare() };openShare()
        val current=pending("save-current")
        save();seen(current)
        val notices=messages.toList()
        release(old)
        assertTrue(share.saving);assertEquals(notices,messages.toList())
        release(current);await { share.activeShareCode==null && model.uiState.value.selectedTab==AppTab.FILES }
    }

    @Test fun repeatedSaveWhilePendingDoesNotSubmitTwice() {
        openShare();val old=pending("save-once")
        main { model.saveIncomingShareToDrive();model.saveIncomingShareToDrive() };seen(old)
        Thread.sleep(250)
        val records=lab("status").getJSONArray("records")
        val saves=(0 until records.length()).map { records.getJSONObject(it) }.count { it.getString("path")=="/api/share-links/${shareA.shareCode}/save" }
        assertEquals(1,saves)
        release(old);await { share.activeShareCode==null }
    }

    @Test fun currentFailureKeepsSelectionAndCanRetryNormally()=runBlocking {
        openShare();main { model.selectIncomingShareSaveTarget(target.id) }
        val ids=share.selectedNodeIds
        val failed=pending("save-current-error",503)
        save();seen(failed);release(failed)
        await { !share.saving }
        assertEquals(ids,share.selectedNodeIds);assertEquals(target.id,share.saveTargetParentId)
        assertTrue(nodes(receiver,target.id).none { it.name.startsWith("Shared-") })
        save();await { share.activeShareCode==null && model.uiState.value.files.currentFolderId==target.id }
        assertEquals(1,nodes(receiver,target.id).count { it.name=="Shared-"+prefix })
    }
}
