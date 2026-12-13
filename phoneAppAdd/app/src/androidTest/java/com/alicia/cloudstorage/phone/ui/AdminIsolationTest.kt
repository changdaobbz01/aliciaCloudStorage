package com.alicia.cloudstorage.phone.ui

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import com.alicia.cloudstorage.phone.data.*
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AdminIsolationTest:AccountIsolationFixture() {
    private fun admin(key:String="admin",url:String=base) {
        changeAccount(key,url)
        await { !ui.team.loading && ui.team.users.any { it.id==id("receiver") } }
    }
    private fun phone(slot:Int)= (13800000000L+seed.getLong("sequence")*100+slot).toString()
    private fun create(slot:Int,name:String,callback:()->Unit={}) = model.createUser(phone(slot),name,"CreatedFixture123!",UserRole.USER,"1",callback)
    private fun count(start:Int,method:String,path:String):Int {
        val records=lab("status").getJSONArray("records")
        return (start until records.length()).count { val r=records.getJSONObject(it);r.getString("method")==method && r.getString("path")==path }
    }
    private suspend fun assertChangedPassword(key:String,changed:String) {
        val failure=runCatching { repo.login(base,identifier(key),password) }.exceptionOrNull()
        assertTrue(failure is ApiException && failure.status in listOf(400,401))
        assertEquals(id(key),repo.login(base,identifier(key),changed).user.id)
    }
    @Test fun preMutationListCannotReplaceCommittedCreateOrQuota()=runBlocking {
        admin()
        val oldCreateList=gate("pre-create-list","/api/admin/cloud-users",actor=id("admin"))
        main { model.selectTab(AppTab.TEAM);model.refreshCurrentTab() };seen(oldCreateList)
        main { create(1,"列表写入隔离-$prefix") }
        await { !ui.team.isCreatingUser && ui.team.users.any { it.phoneNumber==phone(1) } }
        release(oldCreateList)
        assertTrue("Pre-create list must not remove the committed account",ui.team.users.any { it.phoneNumber==phone(1) })
        assertFalse(ui.team.loading)
        val user=ui.team.users.first { it.id==id("receiver") }
        val oldQuotaList=gate("pre-quota-list","/api/admin/cloud-users",actor=id("admin"))
        main { model.refreshCurrentTab() };seen(oldQuotaList)
        main { model.updateUserQuota(user,"2") }
        await { ui.team.quotaUserId==null && ui.team.users.first { it.id==user.id }.storageQuotaBytes==2147483648L }
        release(oldQuotaList)
        assertEquals(2147483648L,ui.team.users.first { it.id==user.id }.storageQuotaBytes)
        assertFalse(ui.team.loading)
        assertEquals(2147483648L,serverUser("receiver").storageQuotaBytes)
    }
    @Test fun oldAdminListCannotPopulateOrdinaryAccount() {
        admin()
        val old=gate("list-before-account","/api/admin/cloud-users",actor=id("admin"))
        main { model.selectTab(AppTab.TEAM);model.refreshCurrentTab() };seen(old)
        changeAccount("other");release(old)
        assertEquals(id("other"),ui.currentUser?.id);assertTrue(ui.team.users.isEmpty());assertFalse(ui.team.loading)
    }
    @Test fun oldListCannotFinishNewRefreshOrReplaceItsSnapshot()=runBlocking {
        admin()
        val old=gate("list-old-snapshot","/api/admin/cloud-users",actor=id("admin"))
        main { model.selectTab(AppTab.TEAM);model.refreshCurrentTab() };seen(old)
        val created=repo.createUser(base,ui.authToken!!,phone(1),"新列表账号-$prefix","CreatedFixture123!",UserRole.USER,1073741824)
        val current=gate("list-new-snapshot","/api/admin/cloud-users",actor=id("admin"))
        main { model.refreshCurrentTab() };seen(current)
        release(old);assertTrue(ui.team.loading);assertTrue(ui.team.users.none { it.id==created.id })
        release(current);await { !ui.team.loading && ui.team.users.any { it.id==created.id } }
    }
    @Test fun directoryCloseReopenRejectsOldUnauthorizedAndLateClose() {
        admin();var owner=0L;main { owner=model.openAdminDirectory() }
        val oldOwner=owner
        val old=gate("directory-old-auth","/api/admin/cloud-users",401,actor=id("admin"))
        main { model.selectTab(AppTab.TEAM);model.refreshCurrentTab() };seen(old)
        main { model.closeAdminDirectory(oldOwner);owner=model.openAdminDirectory() }
        val current=gate("directory-new","/api/admin/cloud-users",actor=id("admin"))
        main { model.refreshCurrentTab();model.closeAdminDirectory(oldOwner) };seen(current)
        release(old);assertTrue(ui.team.loading);assertNotNull(ui.authToken);assertNull(ui.team.error)
        release(current);await { !ui.team.loading };main { model.closeAdminDirectory(owner) }
    }
    @Test fun currentListFailureKeepsCachedUsersAndCanRetry() {
        admin();val ids=ui.team.users.map { it.id }
        val failed=gate("list-retry","/api/admin/cloud-users",503,actor=id("admin"))
        main { model.selectTab(AppTab.TEAM);model.refreshCurrentTab() };seen(failed);release(failed)
        await { !ui.team.loading && ui.team.error!=null };assertEquals(ids,ui.team.users.map { it.id })
        main { model.refreshCurrentTab() };await { !ui.team.loading && ui.team.error==null }
        assertTrue(ui.team.users.any { it.id==id("receiver") })
    }
    @Test fun oldCreateCannotCloseReopenedFormOrFinishNewCreate()=runBlocking {
        admin();var owner=0L;main { owner=model.beginAdminDialog(AdminMutationKind.CREATE) }
        val oldOwner=owner;var oldCallbacks=0;var newCallbacks=0
        val old=gate("create-old","/api/admin/cloud-users",actor=id("admin"),method="POST")
        main { create(1,"已关闭账号-$prefix") { oldCallbacks++ } };seen(old)
        main { model.endAdminDialog(AdminMutationKind.CREATE,oldOwner);owner=model.beginAdminDialog(AdminMutationKind.CREATE) }
        val current=gate("create-new","/api/admin/cloud-users",actor=id("admin"),method="POST")
        main { create(2,"重开账号-$prefix") { newCallbacks++ };model.endAdminDialog(AdminMutationKind.CREATE,oldOwner) };seen(current)
        release(old);assertTrue(ui.team.isCreatingUser);assertEquals(0,oldCallbacks)
        release(current);await { !ui.team.isCreatingUser && newCallbacks==1 }
        val users=repo.fetchUsers(base,ui.authToken!!)
        assertTrue(users.any { it.phoneNumber==phone(1) });assertTrue(users.any { it.phoneNumber==phone(2) })
        assertEquals(phone(2),repo.login(base,phone(2),"CreatedFixture123!").user.phoneNumber)
        main { model.endAdminDialog(AdminMutationKind.CREATE,owner) }
    }
    @Test fun oldCreateUnauthorizedCannotExpireNewAdministrator() {
        admin()
        val old=gate("create-old-auth","/api/admin/cloud-users",401,actor=id("admin"),method="POST")
        main { create(1,"旧账号-$prefix") };seen(old)
        admin("admin2")
        val current=gate("create-new-admin","/api/admin/cloud-users",actor=id("admin2"),method="POST")
        main { create(2,"新管理员创建-$prefix") };seen(current)
        release(old);assertEquals(id("admin2"),ui.currentUser?.id);assertTrue(ui.team.isCreatingUser)
        release(current);await { !ui.team.isCreatingUser && ui.team.users.any { it.phoneNumber==phone(2) } }
    }
    @Test fun duplicateCreateAndCurrentFailureCanRetry()=runBlocking {
        admin();val start=lab("status").getJSONArray("records").length()
        val failed=gate("create-once-fail","/api/admin/cloud-users",503,actor=id("admin"),method="POST")
        var callbacks=0
        main { create(1,"重试创建-$prefix") { callbacks++ };create(1,"重复创建-$prefix") { callbacks++ } };seen(failed)
        assertEquals(1,count(start,"POST","/api/admin/cloud-users"))
        release(failed);await { !ui.team.isCreatingUser };assertEquals(0,callbacks)
        main { create(1,"重试创建-$prefix") { callbacks++ } };await { !ui.team.isCreatingUser && callbacks==1 }
        val created=repo.login(base,phone(1),"CreatedFixture123!").user
        assertEquals(1073741824L,created.storageQuotaBytes)
        main { model.createUser(phone(2),"新增管理员-$prefix","CreatedFixture123!",UserRole.ADMIN,"",{}) }
        await { !ui.team.isCreatingUser && ui.team.users.any { it.phoneNumber==phone(2) } }
        val adminLogin=repo.login(base,phone(2),"CreatedFixture123!")
        assertEquals(UserRole.ADMIN,adminLogin.user.role)
        assertTrue(repo.fetchUsers(base,adminLogin.token).any { it.id==id("receiver") })
    }
    @Test fun oldQuotaCannotClearNewTargetBusyOrCallback()=runBlocking {
        admin();val a=serverUser("receiver");val b=serverUser("other")
        val old=gate("quota-old","/api/admin/cloud-users/${a.id}/quota",actor=id("admin"),method="PUT")
        var oldCallbacks=0;var newCallbacks=0
        main { model.updateUserQuota(a,"2") { oldCallbacks++ } };seen(old)
        val current=gate("quota-current","/api/admin/cloud-users/${b.id}/quota",actor=id("admin"),method="PUT")
        main { model.updateUserQuota(b,"3") { newCallbacks++ } };seen(current)
        release(old);assertEquals(b.id,ui.team.quotaUserId);assertEquals(0,oldCallbacks)
        release(current);await { ui.team.quotaUserId==null && newCallbacks==1 }
        assertEquals(2147483648L,serverUser("receiver").storageQuotaBytes);assertEquals(3221225472L,serverUser("other").storageQuotaBytes)
    }
    @Test fun quotaReopenOldFailureAndCurrentRetryKeepTheirOwners()=runBlocking {
        admin();val user=serverUser("receiver");var owner=0L;main { owner=model.beginAdminDialog(AdminMutationKind.QUOTA) }
        val oldOwner=owner
        val old=gate("quota-closed-error","/api/admin/cloud-users/${user.id}/quota",503,actor=id("admin"),method="PUT")
        main { model.updateUserQuota(user,"2") };seen(old)
        main { model.endAdminDialog(AdminMutationKind.QUOTA,oldOwner);owner=model.beginAdminDialog(AdminMutationKind.QUOTA) }
        val current=gate("quota-reopened","/api/admin/cloud-users/${user.id}/quota",actor=id("admin"),method="PUT")
        main { model.updateUserQuota(user,"4") };seen(current);release(old)
        assertEquals(user.id,ui.team.quotaUserId);release(current);await { ui.team.quotaUserId==null }
        val failed=gate("quota-current-error","/api/admin/cloud-users/${user.id}/quota",503,actor=id("admin"),method="PUT")
        main { model.updateUserQuota(user,"5") };seen(failed);release(failed);await { ui.team.quotaUserId==null }
        assertEquals(4294967296L,serverUser("receiver").storageQuotaBytes)
        main { model.updateUserQuota(user,"5") };await { ui.team.quotaUserId==null }
        assertEquals(5368709120L,serverUser("receiver").storageQuotaBytes)
        main { model.endAdminDialog(AdminMutationKind.QUOTA,owner) }
    }
    @Test fun oldResetCannotClearNewTargetAndPasswordsReallyChange()=runBlocking {
        admin();val a=serverUser("receiver");val b=serverUser("other")
        val old=gate("reset-old","/api/identity/admin/users/${a.id}/password",actor=id("admin"),method="PUT")
        var first=0;var second=0
        main { model.resetUserPassword(a,"FirstReset123!") { first++ } };seen(old)
        val current=gate("reset-new","/api/identity/admin/users/${b.id}/password",actor=id("admin"),method="PUT")
        main { model.resetUserPassword(b,"SecondReset123!") { second++ } };seen(current)
        release(old);assertEquals(b.id,ui.team.passwordUserId);assertEquals(0,first)
        release(current);await { ui.team.passwordUserId==null && second==1 }
        assertChangedPassword("receiver","FirstReset123!");assertChangedPassword("other","SecondReset123!")
    }
    @Test fun oldResetUnauthorizedAcrossServicesCannotLogoutNewAdmin()=runBlocking {
        admin();val a=serverUser("receiver");val b=serverUser("other")
        val old=gate("reset-old-auth","/api/identity/admin/users/${a.id}/password",401,actor=id("admin"),method="PUT")
        main { model.resetUserPassword(a,"UnusedReset123!") };seen(old)
        admin("admin2",secondary)
        val current=gate("reset-new-service","/api/identity/admin/users/${b.id}/password",actor=id("admin2"),method="PUT",port=18966)
        main { model.resetUserPassword(b,"ServiceReset123!") };seen(current)
        release(old);assertEquals(id("admin2"),ui.currentUser?.id);assertEquals(b.id,ui.team.passwordUserId)
        release(current);await { ui.team.passwordUserId==null }
        assertChangedPassword("other","ServiceReset123!")
    }
    @Test fun duplicateResetFailureCanRetry()=runBlocking {
        admin();val user=serverUser("receiver");val start=lab("status").getJSONArray("records").length()
        val failed=gate("reset-once-error","/api/identity/admin/users/${user.id}/password",503,actor=id("admin"),method="PUT")
        var callbacks=0
        main { model.resetUserPassword(user,"RetryReset123!") { callbacks++ };model.resetUserPassword(user,"DuplicateReset123!") { callbacks++ } };seen(failed)
        assertEquals(1,count(start,"PUT","/api/identity/admin/users/${user.id}/password"))
        release(failed);await { ui.team.passwordUserId==null };assertEquals(0,callbacks)
        assertEquals(user.id,repo.login(base,identifier("receiver"),password).user.id)
        main { model.resetUserPassword(user,"RetryReset123!") { callbacks++ } };await { ui.team.passwordUserId==null && callbacks==1 }
        assertChangedPassword("receiver","RetryReset123!")
    }
    @Test fun ordinaryUserCannotSeeOrCallAdministratorOperations()=runBlocking {
        val token=ui.authToken!!;val target=serverUser("other")
        val calls=listOf<suspend ()->Any>({repo.fetchUsers(base,token)},
            {repo.createUser(base,token,phone(1),"越权账号","DeniedFixture123!",UserRole.USER,1073741824)},
            {repo.updateUserQuota(base,token,target.id,2147483648)},
            {repo.resetUserPassword(base,token,target.id,"DeniedFixture123!")})
        for (call in calls) { val error=runCatching { call() }.exceptionOrNull();assertTrue(error is ApiException && error.status in listOf(401,403)) }
        val start=lab("status").getJSONArray("records").length()
        main { create(2,"不应发起的操作");model.updateUserQuota(target,"2");model.resetUserPassword(target,"DeniedFixture123!");model.selectTab(AppTab.ME) }
        ready();text("账号管理").assertDoesNotExist();assertEquals(token,ui.authToken)
        assertEquals(1073741824L,serverUser("other").storageQuotaBytes)
        val records=lab("status").getJSONArray("records")
        assertEquals(0,(start until records.length()).count { records.getJSONObject(it).getString("path").startsWith("/api/admin/") || records.getJSONObject(it).getString("path").startsWith("/api/identity/admin/") })
        capture("ordinary-permissions")
    }
    @Test fun revokedAdminRoleClearsCacheAndIgnoresOldUnauthorized()=runBlocking {
        admin();main { model.selectTab(AppTab.ME) };ready()
        text("账号管理").performClick()
        val old=gate("role-revoked-list","/api/admin/cloud-users",401,actor=id("admin"))
        main { model.refreshCurrentTab() };seen(old)
        lab("demote","id" to id("admin"))
        main { model.updateNickname("权限撤销后") }
        await { ui.currentUser?.role==UserRole.USER && !ui.isUpdatingProfile }
        release(old)
        assertNotNull(ui.authToken);assertTrue(ui.team.users.isEmpty());assertFalse(ui.team.loading)
        val denied=runCatching { repo.fetchUsers(base,ui.authToken!!) }.exceptionOrNull()
        assertTrue(denied is ApiException && denied.status in listOf(401,403))
        assertEquals(UserRole.USER,repo.fetchIdentityUser(base,ui.authToken!!).role)
        text("账号管理").assertDoesNotExist();capture("revoked-admin-permissions")
    }
    private fun back() {
        val fd=inst.uiAutomation.executeShellCommand("input keyevent 4")
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() };Thread.sleep(250);compose.waitForIdle()
    }
    private fun clickVisible(value:String) {
        await { compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
        text(value).performClick()
    }
    private fun clickListLabel(value:String) {
        val node=text(value)
        node.performScrollTo()
        val list=compose.onNode(hasScrollAction())
        val height=list.fetchSemanticsNode().boundsInRoot.height
        val y=node.fetchSemanticsNode().boundsInRoot.center.y
        if(y>height*0.65f) list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f,y-height*0.5f) }
        node.performClick()
    }
    private fun cardAction(userId:Long,label:String) {
        val list=compose.onNodeWithTag("admin-users")
        list.performScrollToNode(hasTestTag("admin-user-$userId"))
        val button=compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("admin-user-$userId")))
        // The fixed bottom navigation overlaps the list's lower viewport. Scroll the target above it before tapping.
        val height=list.fetchSemanticsNode().boundsInRoot.height
        val y=button.fetchSemanticsNode().boundsInRoot.center.y
        if(y>height*0.65f) list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f,y-height*0.5f) }
        button.performClick()
        await { compose.onAllNodesWithText("取消").fetchSemanticsNodes().isNotEmpty() }
    }
    private fun fillCreate(slot:Int,name:String) {
        val edits=compose.onAllNodes(hasSetTextAction());assertEquals(4,edits.fetchSemanticsNodes().size)
        edits[0].performTextReplacement(phone(slot));edits[1].performTextReplacement(name);edits[2].performTextReplacement("CreatedFixture123!");edits[3].performTextReplacement("1")
    }
    @Test fun actualDialogsKeepBusyBackAndReopenAfterCompletion()=runBlocking {
        admin();main { model.selectTab(AppTab.ME) };ready();clickListLabel("账号管理");await { compose.onAllNodesWithTag("admin-users").fetchSemanticsNodes().isNotEmpty() }
        capture("admin-list")
        text("新建账号").performClick();capture("create-user-dialog");fillCreate(1,"旧弹层账号")
        val old=gate("ui-create-old","/api/admin/cloud-users",actor=id("admin"),method="POST")
        text("创建").performClick();seen(old);back()
        // Existing busy dialogs deliberately block Back/cancel. Keep that interaction contract.
        assertTrue(ui.team.isCreatingUser);text("创建中").assertExists()
        release(old);await { !ui.team.isCreatingUser };ready()
        clickListLabel("新建账号");text("取消").performClick()
        clickListLabel("新建账号");fillCreate(2,"新弹层账号")
        val current=gate("ui-create-new","/api/admin/cloud-users",actor=id("admin"),method="POST")
        text("创建").performClick();seen(current)
        assertTrue(ui.team.isCreatingUser);text("创建中").assertExists()
        release(current);await { !ui.team.isCreatingUser };ready()
        cardAction(id("receiver"),"额度");capture("quota-dialog");clickVisible("取消")
        cardAction(id("other"),"重置密码");capture("reset-password-dialog");clickVisible("取消")
        val users=repo.fetchUsers(base,ui.authToken!!)
        assertTrue(users.any { it.phoneNumber==phone(1) });assertTrue(users.any { it.phoneNumber==phone(2) })
    }
}
