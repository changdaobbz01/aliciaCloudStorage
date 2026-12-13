package com.alicia.cloudstorage.phone.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.alicia.cloudstorage.phone.data.AppTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProfileIsolationTest:AccountIsolationFixture() {
    @Test fun oldNicknameCannotReplaceAccountOrFinishItsNewRequest() {
        var oldCallback=0
        val old=gate("old-nickname","/api/cloud-profile/me")
        main { model.updateNickname("旧资料-$prefix") { oldCallback++ } };seen(old)
        changeAccount("other")
        val current=gate("new-nickname","/api/cloud-profile/me",actor=id("other"))
        main { model.updateNickname("新账号-$prefix") };seen(current)
        release(old)
        assertEquals(id("other"),ui.currentUser?.id);assertTrue(ui.isUpdatingProfile);assertEquals(0,oldCallback)
        release(current);await { !ui.isUpdatingProfile && ui.currentUser?.nickname=="新账号-$prefix" }
    }
    @Test fun oldAvatarCannotReplaceAccountOrFinishItsNewUpload()=runBlocking {
        val image=avatar();val old=gate("old-avatar","/api/cloud-profile/avatar",method="POST")
        main { model.uploadAvatar(image) };seen(old)
        changeAccount("other")
        val current=gate("new-avatar","/api/cloud-profile/avatar",actor=id("other"),method="POST")
        main { model.uploadAvatar(image) };seen(current)
        release(old);assertEquals(id("other"),ui.currentUser?.id);assertTrue(ui.isUpdatingAvatar)
        release(current);await { !ui.isUpdatingAvatar && ui.currentUser?.avatarUrl!=null }
        assertEquals(serverUser("other").avatarUrl,ui.currentUser?.avatarUrl)
    }
    @Test fun oldSyncCannotOverwriteSavedNickname()=runBlocking {
        main { model.selectTab(AppTab.ME) };ready()
        val old=gate("old-sync","/api/cloud-profile/me")
        main { model.refreshCurrentTab() };seen(old)
        main { model.updateNickname("新资料-$prefix") }
        await { ui.currentUser?.nickname=="新资料-$prefix" && !ui.isUpdatingProfile }
        release(old)
        assertEquals("新资料-$prefix",ui.currentUser?.nickname);assertFalse(ui.isRefreshingUser)
        assertEquals("新资料-$prefix",serverUser("receiver").nickname)
        capture("updated-me")
    }
    @Test fun closeReopenKeepsNewBusyStateAndIgnoresLateClose() {
        var owner=0L;var oldCallbacks=0;var currentCallbacks=0
        main { owner=model.beginProfileEditing() }
        val oldOwner=owner
        val old=gate("closed-profile","/api/cloud-profile/me")
        main { model.updateNickname("关闭前-$prefix") { oldCallbacks++ } };seen(old)
        main { model.endProfileEditing(oldOwner);owner=model.beginProfileEditing() }
        val current=gate("reopened-profile","/api/cloud-profile/me")
        main { model.updateNickname("重开后-$prefix") { currentCallbacks++ };model.endProfileEditing(oldOwner) }
        assertTrue(ui.isUpdatingProfile)
        release(old);seen(current)
        assertTrue(ui.isUpdatingProfile);assertEquals(0,oldCallbacks)
        release(current);await { !ui.isUpdatingProfile }
        assertEquals(1,currentCallbacks);assertEquals("重开后-$prefix",ui.currentUser?.nickname)
        main { model.endProfileEditing(owner) }
    }
    @Test fun currentAvatarFailureCanRetry()=runBlocking {
        val image=avatar();val failed=gate("avatar-retry","/api/cloud-profile/avatar",503,method="POST")
        main { model.uploadAvatar(image) };seen(failed);release(failed)
        await { !ui.isUpdatingAvatar };assertNull(ui.currentUser?.avatarUrl)
        main { model.uploadAvatar(image) }
        await { !ui.isUpdatingAvatar && ui.currentUser?.avatarUrl!=null }
        assertEquals(ui.currentUser?.avatarUrl,serverUser("receiver").avatarUrl)
    }
    @Test fun currentNicknameFailureKeepsOwnerAndCanRetry()=runBlocking {
        val original=ui.currentUser!!.nickname
        val failed=gate("nickname-retry","/api/identity/auth/profile",503,method="PUT")
        var callbacks=0
        main { model.updateNickname("重试资料-$prefix") { callbacks++ } };seen(failed);release(failed)
        await { !ui.isUpdatingProfile };assertEquals(original,ui.currentUser?.nickname);assertEquals(0,callbacks)
        main { model.updateNickname("重试资料-$prefix") { callbacks++ } }
        await { !ui.isUpdatingProfile && ui.currentUser?.nickname=="重试资料-$prefix" }
        assertEquals(1,callbacks);assertEquals(ui.currentUser?.nickname,serverUser("receiver").nickname)
    }
    @Test fun duplicateNicknameSubmitsOnce() {
        val start=lab("status").getJSONArray("records").length()
        val pending=gate("nickname-once","/api/cloud-profile/me")
        var first=0;var second=0
        main { model.updateNickname("第一次-$prefix") { first++ };model.updateNickname("第二次-$prefix") { second++ } }
        seen(pending)
        val records=lab("status").getJSONArray("records")
        assertEquals(1,(start until records.length()).count {
            val row=records.getJSONObject(it);row.getString("method")=="PUT" && row.getString("path")=="/api/identity/auth/profile"
        })
        release(pending);await { !ui.isUpdatingProfile }
        assertEquals(1,first);assertEquals(0,second);assertEquals("第一次-$prefix",ui.currentUser?.nickname)
    }
    @Test fun avatarThenNicknamePreservesBothServerFields()=runBlocking {
        var owner=0L;main { owner=model.beginProfileEditing() }
        val old=gate("avatar-before-nickname","/api/cloud-profile/avatar",method="POST");val image=avatar()
        main { model.uploadAvatar(image) };seen(old)
        val oldOwner=owner
        main { model.endProfileEditing(oldOwner);owner=model.beginProfileEditing() }
        val current=gate("nickname-after-avatar","/api/cloud-profile/me")
        main { model.updateNickname("保留头像-$prefix") }
        assertFalse(lab("status","name" to current).getBoolean("seen"))
        release(old);seen(current);assertTrue(ui.isUpdatingProfile)
        release(current);await { !ui.isUpdatingProfile }
        val persisted=serverUser("receiver")
        assertNotNull(persisted.avatarUrl);assertEquals("保留头像-$prefix",persisted.nickname)
        assertEquals(persisted.avatarUrl,ui.currentUser?.avatarUrl)
        main { model.endProfileEditing(owner) }
        note("serialized writes preserved the committed avatar and latest nickname in real Identity")
    }
    @Test fun nicknameThenAvatarPreservesBothServerFields()=runBlocking {
        var owner=0L;main { owner=model.beginProfileEditing() }
        val old=gate("nickname-before-avatar","/api/cloud-profile/me")
        main { model.updateNickname("保留昵称-$prefix") };seen(old)
        val oldOwner=owner
        main { model.endProfileEditing(oldOwner);owner=model.beginProfileEditing() }
        val current=gate("avatar-after-nickname","/api/cloud-profile/avatar",method="POST");val image=avatar()
        main { model.uploadAvatar(image) };release(old);seen(current)
        assertTrue(ui.isUpdatingAvatar);release(current);await { !ui.isUpdatingAvatar }
        val persisted=serverUser("receiver")
        assertEquals("保留昵称-$prefix",persisted.nickname);assertNotNull(persisted.avatarUrl)
        assertEquals(persisted.nickname,ui.currentUser?.nickname)
        main { model.endProfileEditing(owner) }
    }
    @Test fun lateGallerySelectionCannotUploadForNewAccountOrEditor() {
        var owner:Long?=null;main { owner=model.beginAvatarSelection() }
        changeAccount("other")
        val image=avatar();val start=lab("status").getJSONArray("records").length()
        main { model.finishAvatarSelection(owner!!,image) }
        Thread.sleep(250)
        assertFalse(ui.isUpdatingAvatar);assertNull(ui.currentUser?.avatarUrl)
        val records=lab("status").getJSONArray("records")
        assertEquals(0,(start until records.length()).count { records.getJSONObject(it).getString("path")=="/api/cloud-profile/avatar" })
        var editor=0L;main { editor=model.beginProfileEditing();owner=model.beginAvatarSelection();model.endProfileEditing(editor);model.beginProfileEditing();model.finishAvatarSelection(owner!!,image) }
        assertFalse(ui.isUpdatingAvatar)
    }
    @Test fun serviceRoundTripRejectsOldUnauthorizedAndProtectsNewSave() {
        val old=gate("round-trip-auth","/api/identity/auth/profile",401,method="PUT")
        main { model.updateNickname("过期资料-$prefix") };seen(old)
        changeAccount("receiver",secondary);changeAccount("receiver",base)
        val current=gate("round-trip-current","/api/cloud-profile/me")
        main { model.updateNickname("有效资料-$prefix") };seen(current)
        release(old)
        assertNotNull(ui.authToken);assertEquals(id("receiver"),ui.currentUser?.id);assertTrue(ui.isUpdatingProfile)
        release(current);await { !ui.isUpdatingProfile && ui.currentUser?.nickname=="有效资料-$prefix" }
    }
    @Test fun actualProfileBackAndReopenPreserveNewDraft() {
        main { model.selectTab(AppTab.ME) };ready()
        text("个人资料").performClick()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("已提交的资料")
        val old=gate("profile-page-old","/api/cloud-profile/me")
        text("保存昵称").performClick();seen(old)
        compose.onAllNodesWithContentDescription("返回").onLast().performSemanticsAction(SemanticsActions.OnClick) { it() }
        ready();text("个人资料").performClick()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("重开后的未提交输入")
        release(old)
        text("保存昵称").assertExists()
        compose.onAllNodes(hasSetTextAction()).onLast().assertTextContains("重开后的未提交输入")
        capture("reopened-profile")
    }
}
