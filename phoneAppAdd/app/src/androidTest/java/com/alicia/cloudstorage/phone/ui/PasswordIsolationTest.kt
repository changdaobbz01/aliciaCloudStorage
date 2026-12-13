package com.alicia.cloudstorage.phone.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.alicia.cloudstorage.phone.data.*
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PasswordIsolationTest:AccountIsolationFixture() {
    private fun identityStatus(token:String):Int {
        val connection=URL("$base/api/identity/auth/me").openConnection() as HttpURLConnection
        connection.setRequestProperty("Authorization","Bearer $token")
        return try { connection.responseCode } finally { connection.disconnect() }
    }
    private suspend fun verifyChanged(key:String,changed:String,oldToken:String) {
        val failed=runCatching { repo.login(base,identifier(key),password) }.exceptionOrNull()
        assertTrue("Old credentials must be rejected by Identity",failed is ApiException && failed.status in listOf(400,401))
        assertEquals(401,identityStatus(oldToken))
        assertEquals(id(key),repo.login(base,identifier(key),changed).user.id)
    }
    @Test fun oldSuccessCannotCancelNewAccountDownload()=runBlocking {
        val old=gate("password-before-account","/api/identity/auth/password",method="PUT")
        var oldCallbacks=0
        main { model.changePassword(password,"ChangedFixture123!") { oldCallbacks++ } };seen(old)
        changeAccount("other")
        val folder=repo.createFolder(base,ui.authToken!!,null,"下载验收-$prefix")
        val image=avatar();val expected=context.contentResolver.openInputStream(image)!!.use { it.readBytes() }
        val node=repo.uploadFile(context,base,ui.authToken!!,folder.id,image,MultipartUpload())!!
        val download=gate("new-account-download","/api/storage/files/${node.id}/access-url",actor=id("other"))
        val (destination,uri)=outputFile("download.png")
        main { model.downloadFileToUri(node,uri) };seen(download)
        val before=ui.transfers.map { it.id to it.status }
        release(old)
        assertEquals(id("other"),ui.currentUser?.id);assertNotNull(ui.authToken)
        assertEquals(before,ui.transfers.map { it.id to it.status });assertEquals(0,oldCallbacks)
        release(download);await { ui.transfers.any { it.status==TransferStatus.COMPLETED } }
        assertArrayEquals(expected,destination.readBytes())
        note("old committed password response preserved new account, transfer task, and actual download bytes")
    }
    @Test fun closedEditorStillSignsOutItsOriginalRevokedSession()=runBlocking {
        val originalToken=ui.authToken!!
        var owner=0L;main { owner=model.beginPasswordEditing() }
        val old=gate("closed-security-success","/api/identity/auth/password",method="PUT")
        var callbacks=0
        main { model.changePassword(password,"ClosedFixture123!") { callbacks++ } };seen(old)
        main { model.endPasswordEditing(owner);model.beginPasswordEditing() }
        release(old);await { ui.authToken==null }
        assertEquals(0,callbacks)
        verifyChanged("receiver","ClosedFixture123!",originalToken)
        assertNull(SessionStore(context).sessionFlow(base).first().token)
    }
    @Test fun oldUnauthorizedCannotFinishNewAccountPassword() {
        val old=gate("old-password-auth","/api/identity/auth/password",401,method="PUT")
        main { model.changePassword(password,"UnusedFixture123!") };seen(old)
        changeAccount("other")
        val current=gate("other-password-current","/api/identity/auth/password",actor=id("other"),method="PUT")
        main { model.changePassword(password,"OtherChanged123!") };seen(current)
        release(old);assertEquals(id("other"),ui.currentUser?.id);assertTrue(ui.isChangingPassword)
        release(current);await { ui.authToken==null }
    }
    @Test fun oldServerErrorCannotFinishReopenedPassword() {
        var owner=0L;main { owner=model.beginPasswordEditing() }
        val old=gate("closed-password-error","/api/identity/auth/password",503,method="PUT")
        var oldCallbacks=0;var currentCallbacks=0
        main { model.changePassword(password,"UnusedFixture123!") { oldCallbacks++ } };seen(old)
        val oldOwner=owner
        main { model.endPasswordEditing(oldOwner);owner=model.beginPasswordEditing() }
        val current=gate("reopened-password","/api/identity/auth/password",method="PUT")
        main { model.changePassword(password,"ReopenedFixture123!") { currentCallbacks++ };model.endPasswordEditing(oldOwner) };seen(current)
        release(old);assertTrue(ui.isChangingPassword);assertNotNull(ui.authToken);assertEquals(0,oldCallbacks)
        release(current);await { ui.authToken==null && currentCallbacks==1 }
    }
    @Test fun serviceAndAccountRoundTripProtectsNewSessionOfSameUser()=runBlocking {
        val old=gate("password-round-trip-old","/api/identity/auth/password",method="PUT")
        main { model.changePassword(password,"FirstChanged123!") };seen(old)
        changeAccount("other",secondary)
        changeAccount("receiver",base,"FirstChanged123!")
        val newToken=ui.authToken!!
        val current=gate("password-round-trip-current","/api/identity/auth/password",method="PUT")
        main { model.changePassword("FirstChanged123!","SecondChanged123!") };seen(current)
        release(old);assertEquals(newToken,ui.authToken);assertTrue(ui.isChangingPassword)
        release(current);await { ui.authToken==null }
        assertEquals(id("receiver"),repo.login(base,identifier("receiver"),"SecondChanged123!").user.id)
    }
    @Test fun currentFailureRetainsSessionAndRetryReauthenticates()=runBlocking {
        val original=ui.authToken!!
        val failed=gate("current-password-retry","/api/identity/auth/password",503,method="PUT")
        main { model.changePassword(password,"RetryFixture123!") };seen(failed);release(failed)
        await { !ui.isChangingPassword };assertEquals(original,ui.authToken)
        var callbacks=0
        main { model.changePassword(password,"RetryFixture123!") { callbacks++ } }
        await { ui.authToken==null && callbacks==1 }
        verifyChanged("receiver","RetryFixture123!",original)
        capture("password-reauthentication")
    }
    @Test fun duplicatePasswordSubmitsOnce() {
        val start=lab("status").getJSONArray("records").length()
        val pending=gate("password-once","/api/identity/auth/password",method="PUT")
        var first=0;var second=0
        main { model.changePassword(password,"OnceFixture123!") { first++ };model.changePassword(password,"AgainFixture123!") { second++ } };seen(pending)
        val records=lab("status").getJSONArray("records")
        assertEquals(1,(start until records.length()).count { val row=records.getJSONObject(it);row.getString("method")=="PUT" && row.getString("path")=="/api/identity/auth/password" })
        release(pending);await { ui.authToken==null && first==1 };assertEquals(0,second)
    }
    @Test fun lateLogoutCannotClearNewLoginOrItsSavedCredentials()=runBlocking {
        val old=gate("logout-old","/api/identity/auth/logout",method="POST")
        main { model.logout() };seen(old)
        main { model.login(identifier("other"),password) }
        await { ui.currentUser?.id==id("other") && !ui.isSubmittingLogin }
        val token=ui.authToken!!
        release(old)
        assertEquals(id("other"),ui.currentUser?.id);assertEquals(token,ui.authToken)
        assertEquals(token,SessionStore(context).sessionFlow(base).first().token)
    }
    @Test fun persistenceClearChecksTokenBaseAndOwnerAtomically()=runBlocking {
        val store=SessionStore(context);val saved=store.sessionFlow(base).first()
        try {
            store.saveSession("old-access","old-refresh",base)
            store.saveSession("new-access","new-refresh",base)
            assertFalse(store.clearTokenIfMatches(base,"old-access",base) { true })
            assertEquals("new-access",store.sessionFlow(base).first().token)
            assertFalse(store.clearTokenIfMatches(base,"new-access",base) { false })
            assertFalse(store.clearTokenIfMatches(secondary,"new-access",base) { true })
            assertTrue(store.clearTokenIfMatches(base,"new-access",base) { true })
            assertNull(store.sessionFlow(base).first().token)
        } finally { store.saveSession(saved.token!!,saved.refreshToken!!,saved.baseUrl) }
    }
    @Test fun actualSecurityBackReopenKeepsNewInputAndCanRetry()=runBlocking {
        main { model.selectTab(AppTab.ME) };ready();text("账号安全").performClick()
        capture("security-page")
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(password)
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("BeforeClose123!")
        val old=gate("security-page-error","/api/identity/auth/password",503,method="PUT")
        text("修改密码").performScrollTo().performClick();seen(old)
        compose.onAllNodesWithContentDescription("返回").onLast().performSemanticsAction(SemanticsActions.OnClick) { it() }
        ready();text("账号安全").performClick()
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(password)
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("SecurityRetry123!")
        release(old);text("修改密码").assertExists();assertNotNull(ui.authToken)
        // The device may withhold screenshots while its password input is active. Keep the empty
        // security-page layout capture and verify the reopened draft through semantics and login.
        val masked=compose.onAllNodes(hasSetTextAction()).onLast().fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("SecurityRetry123!".length,masked.length)
        assertTrue(masked.all { it=='\u2022' })
        text("修改密码").performScrollTo().performClick();await { ui.authToken==null }
        assertEquals(id("receiver"),repo.login(base,identifier("receiver"),"SecurityRetry123!").user.id)
    }
}
