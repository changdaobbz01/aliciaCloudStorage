package com.alicia.cloudstorage.phone.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.alicia.cloudstorage.phone.ALICIA_SHARE_CLIP_LABEL
import com.alicia.cloudstorage.phone.data.ApiException
import com.alicia.cloudstorage.phone.data.AppTab
import com.alicia.cloudstorage.phone.data.ShareLinkSummaryResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ShareManagementDeviceTest : AsyncIsolationFixture() {
    private val manager get() = model.uiState.value.shareManagement
    private val clipboard get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private var oldClip: ClipData? = null
    private var clipboardSaved = false
    private lateinit var active: ShareLinkSummaryResponse
    private lateinit var second: ShareLinkSummaryResponse
    private lateinit var revoked: ShareLinkSummaryResponse
    @Before fun ownLinks() = runBlocking {
        main { oldClip = clipboard.primaryClip; clipboardSaved = true }
        active = repo.createShareLink(base, receiver, listOf(textA.id), "项目交付与协作资料：常规和窄屏长标题核对-$prefix", "a1b2", 7, true, false)
        second = repo.createShareLink(base, receiver, listOf(textB.id), "永久分享-$prefix", null, null, true, true)
        revoked = repo.createShareLink(base, receiver, listOf(pdfA.id), "已取消-$prefix", null, 7, false, false)
        revoked = repo.revokeShareLink(base, receiver, revoked.id)
    }
    @After fun restoreClipboard() {
        if (!clipboardSaved) return
        main { host.finish() }; inst.waitForIdleSync()
        main { oldClip?.let(clipboard::setPrimaryClip) ?: clipboard.clearPrimaryClip() }
    }
    private fun open() {
        main { model.openShareLinkManagement() }
        await { manager.visible && !manager.loading && manager.items.any { it.id == active.id } }
        ready()
    }
    private fun request(id: Long) = main { model.requestManagedShareRevoke(id) }
    private fun capturePage(label: String) {
        compose.waitForIdle()
        inst.waitForIdleSync()
        // Native window transitions finish after Compose semantics become available.
        android.os.SystemClock.sleep(600)
        inst.waitForIdleSync()
        capture(label)
    }
    private fun confirm() = main { model.confirmManagedShareRevoke() }
    private fun cardAction(id: Long, label: String) {
        compose.onNodeWithTag("managed-share-list").performScrollToNode(hasTestTag("managed-share-$id"))
        compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("managed-share-$id"))).performClick()
    }
    private fun close() {
        compose.onNodeWithContentDescription("返回文件").performSemanticsAction(SemanticsActions.OnClick) { it() }
        await { !manager.visible }
    }
    private suspend fun otherShare(): ShareLinkSummaryResponse =
        repo.createShareLink(base, other, listOf(otherTarget.id), "Other-$prefix", null, 7, true, true)

    @Test fun entryCopiesLinkAndReturnsToUnchangedDirectory() = runBlocking {
        main { model.openFolderFromAssistant(target.id, target.name); model.updateFileKeyword("保留输入") }
        await { model.uiState.value.files.items.any { it.id == textA.id } }
        ready(); capturePage("entry")
        val before = model.uiState.value.files.fileQueryIdentity()
        compose.onNodeWithContentDescription("分享链接管理").performClick()
        await { manager.visible && !manager.loading && manager.items.any { it.id == active.id } }
        capturePage("list")
        // The old navigation remains composed to preserve file state, but must not receive edge taps.
        compose.onNodeWithTag("share-management-page").performTouchInput { click(Offset(30f, height - 120f)) }
        compose.waitForIdle()
        assertEquals(AppTab.FILES, model.uiState.value.selectedTab)
        assertTrue(manager.visible)
        cardAction(active.id, "复制链接")
        main {
            assertEquals(ALICIA_SHARE_CLIP_LABEL, clipboard.primaryClip!!.description.label.toString())
            assertEquals(shareManagementUrl(base, active.shareCode), clipboard.primaryClip!!.getItemAt(0).text.toString())
        }
        withContext(Dispatchers.Main) { model.checkClipboardForShareLink() }
        assertNull(share.prompt)
        close()
        assertEquals(before, model.uiState.value.files.fileQueryIdentity())
        assertEquals("保留输入", model.uiState.value.files.keyword)
        note("toolbar entry left of refresh; copied exact URL with own-label dedup; back preserved directory and search input")
    }
    @Test fun ownListFiltersAndSearchUseRealServerData() = runBlocking {
        open()
        assertTrue(manager.items.map { it.id }.containsAll(listOf(active.id, second.id, revoked.id)))
        assertTrue(manager.items.none { it.id == shareA.id || it.id == shareB.id })
        main { model.selectShareLinkFilter(ShareManagementFilter.INVALID) }
        assertTrue(visibleManagedShares(manager, base).any { it.id == revoked.id })
        assertTrue(visibleManagedShares(manager, base).all { it.status != "ACTIVE" })
        main { model.selectShareLinkFilter(ShareManagementFilter.ALL) }
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(shareManagementUrl(base, active.shareCode))
        text("搜索").performSemanticsAction(SemanticsActions.OnClick) { it() }
        await { visibleManagedShares(manager, base).map { it.id } == listOf(active.id) }
        capturePage("search")
        main { model.clearShareLinkSearch() }
        assertEquals("", manager.keyword)
        assertTrue(manager.items.any { it.id == second.id })
    }
    @Test fun confirmationCanCancelOrRevokeWithoutDeletingSourceFile() = runBlocking {
        open(); cardAction(active.id, "取消分享")
        text("取消此分享？").assertExists(); capturePage("confirmation")
        text("取消").performClick()
        assertNull(manager.pendingRevokeId)
        assertTrue(repo.fetchPublicShareStatus(base, active.shareCode).available)
        cardAction(active.id, "取消分享")
        text("取消分享").performClick()
        await { manager.revokingId == null && manager.items.any { it.id == active.id && it.status == "REVOKED" } }
        assertFalse(repo.fetchPublicShareStatus(base, active.shareCode).available)
        assertArrayEquals("text-A-$prefix".toByteArray(), repo.downloadFileViaSignedUrl(base, receiver, textA.id).bytes)
        capturePage("revoked")
        note("native confirmation cancel preserved link; confirm revoked it; source download bytes unchanged")
    }
    @Test fun failedRefreshKeepsCardsAndCanRetry() {
        open()
        val failed = gate("manager-refresh-error", "/api/share-links/my", 503)
        main { model.refreshShareLinks() }; seen(failed); release(failed)
        await { !manager.loading && manager.error != null }
        assertTrue(manager.items.any { it.id == active.id }); capturePage("refresh-error")
        main { model.refreshShareLinks() }
        await { !manager.loading && manager.error == null }
        assertTrue(manager.items.any { it.id == active.id })
    }
    @Test fun closeReopenRejectsOldListSnapshot() = runBlocking {
        val old = gate("manager-old-list", "/api/share-links/my")
        main { model.openShareLinkManagement() }; seen(old)
        close()
        val newest = repo.createShareLink(base, receiver, listOf(textB.id), "Newest-$prefix", null, 7, true, true)
        open(); assertTrue(manager.items.any { it.id == newest.id })
        release(old)
        assertTrue(manager.visible)
        assertTrue(manager.items.any { it.id == newest.id })
    }
    @Test fun oldListUnauthorizedCannotExpireAccountOrFinishNewLoading() = runBlocking {
        val old = gate("manager-list-auth", "/api/share-links/my", 401)
        main { model.openShareLinkManagement() }; seen(old)
        val otherLink = otherShare()
        changeAccount()
        val current = gate("manager-other-list", "/api/share-links/my", actor = 89)
        main { model.openShareLinkManagement() }; seen(current)
        release(old)
        assertEquals(89L, model.uiState.value.currentUser?.id)
        assertTrue(manager.loading); assertTrue(manager.visible)
        release(current)
        await { !manager.loading }
        assertTrue(manager.items.any { it.id == otherLink.id })
        assertTrue(manager.items.none { it.id == active.id || it.id == second.id || it.id == revoked.id })
    }
    @Test fun accountCannotRevokeSomeoneElsesLink() = runBlocking {
        val denied = runCatching { repo.revokeShareLink(base, other, active.id) }.exceptionOrNull()
        assertTrue(denied is ApiException)
        assertTrue(repo.fetchPublicShareStatus(base, active.shareCode).available)
        changeAccount(); main { model.openShareLinkManagement() }
        await { manager.visible && !manager.loading }
        assertTrue(manager.items.none { it.id == active.id })
        main { model.requestManagedShareRevoke(active.id) }
        assertNull(manager.pendingRevokeId)
    }
    @Test fun serviceRoundTripRejectsOldListError() {
        val old = gate("manager-service", "/api/share-links/my", 503)
        main { model.openShareLinkManagement() }; seen(old)
        changeService(secondary); changeService(base); open()
        val notices = messages.toList(); release(old)
        assertEquals(base, model.uiState.value.baseUrl)
        assertNull(manager.error); assertEquals(notices, messages.toList())
    }
    @Test fun revokeFailureCanRetry() {
        open()
        val failed = gate("manager-revoke-error", "/api/share-links/${active.id}", 503, method = "DELETE")
        request(active.id); confirm(); seen(failed); release(failed)
        await { manager.revokingId == null }
        assertEquals("ACTIVE", manager.items.first { it.id == active.id }.status)
        request(active.id); confirm()
        await { manager.revokingId == null && manager.items.any { it.id == active.id && it.status == "REVOKED" } }
    }
    @Test fun oldRevokeCannotFinishReopenedPagesNewRevoke() {
        open()
        val old = gate("manager-revoke-old", "/api/share-links/${active.id}", method = "DELETE")
        request(active.id); confirm(); seen(old)
        close(); open()
        val current = gate("manager-revoke-new", "/api/share-links/${second.id}", method = "DELETE")
        request(second.id); confirm(); seen(current)
        release(old)
        assertTrue(manager.visible); assertEquals(second.id, manager.revokingId)
        capturePage("revoking")
        release(current)
        await { manager.revokingId == null }
        assertTrue(manager.items.any { it.id == second.id && it.status == "REVOKED" })
    }
    @Test fun oldRevokeUnauthorizedCannotExpireNewAccountOrStopNewRevoke() = runBlocking {
        open()
        val old = gate("manager-revoke-auth", "/api/share-links/${active.id}", 401, method = "DELETE")
        request(active.id); confirm(); seen(old)
        val otherLink = otherShare(); changeAccount()
        main { model.openShareLinkManagement() }; await { manager.visible && !manager.loading }
        val current = gate("manager-revoke-other", "/api/share-links/${otherLink.id}", actor = 89, method = "DELETE")
        request(otherLink.id); confirm(); seen(current)
        release(old)
        assertEquals(89L, model.uiState.value.currentUser?.id)
        assertEquals(otherLink.id, manager.revokingId)
        release(current); await { manager.revokingId == null }
    }
    @Test fun repeatedConfirmationSubmitsOneRevocation() {
        open(); val start = lab("status").getJSONArray("records").length()
        val pending = gate("manager-revoke-once", "/api/share-links/${active.id}", method = "DELETE")
        main { model.requestManagedShareRevoke(active.id); model.confirmManagedShareRevoke(); model.confirmManagedShareRevoke(); model.requestManagedShareRevoke(active.id) }
        seen(pending); Thread.sleep(250)
        val records = lab("status").getJSONArray("records")
        assertEquals(1, (start until records.length()).map { records.getJSONObject(it) }.count {
            it.getString("path") == "/api/share-links/${active.id}" && it.getString("method") == "DELETE"
        })
        release(pending)
    }
    @Test fun emptyAccountAndNativeBackWhileLoadingAreUsable() {
        main { model.logout() }; await { model.uiState.value.authToken == null }
        main { model.login("empty@example.test", "fixture-password") }; await { model.uiState.value.currentUser?.id == 90L }
        main { model.openShareLinkManagement() }; await { manager.visible && !manager.loading }
        assertTrue(manager.items.isEmpty()); text("还没有分享链接").assertExists(); capturePage("empty")
        val pending = gate("manager-empty-loading", "/api/share-links/my", actor = 90)
        main { model.refreshShareLinks() }; seen(pending); capturePage("loading")
        val fd = inst.uiAutomation.executeShellCommand("input keyevent 4")
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
        await { !manager.visible }; release(pending)
        assertFalse(manager.visible); assertTrue(manager.items.isEmpty())
    }
}
