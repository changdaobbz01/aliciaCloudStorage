package com.alicia.cloudstorage.phone.ui

import android.content.ComponentName
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.UserRole
import com.alicia.cloudstorage.phone.data.UserStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class MeScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: ComponentActivity
    private val account = mutableStateOf(user())
    private var logouts = 0

    @Before fun start() {
        val monitor = instrumentation.addMonitor(ComponentActivity::class.java.name, null, false)
        try {
            val component = ComponentName(instrumentation.targetContext, ComponentActivity::class.java)
            val command = instrumentation.uiAutomation.executeShellCommand("am start -W -n " + component.flattenToString())
            ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readBytes() }
            host = instrumentation.waitForMonitorWithTimeout(monitor, 8000) as ComponentActivity
        } finally {
            instrumentation.removeMonitor(monitor)
        }
        instrumentation.runOnMainSync {
            host.setContent {
                AliciaCloudTheme {
                    MeScreen(
                        paddingValues = PaddingValues(), user = account.value,
                        baseUrl = "http://127.0.0.1:18791", avatarUrl = null,
                        updatingAvatar = false, updatingProfile = false, changingPassword = false,
                        versionUpdate = VersionUpdateUiState(), team = TeamUiState(),
                        onRefresh = {}, onAvatar = {}, onNickname = { _, _ -> },
                        onPassword = { _, _, _ -> }, onSwitchBaseUrl = {},
                        onCheckForUpdate = {}, onOpenUpdate = {}, onLogout = { logouts++ },
                        onCreateUser = {}, onEditQuota = {}, onResetPassword = {},
                    )
                }
            }
        }
    }

    @After fun stop() {
        if (::host.isInitialized) instrumentation.runOnMainSync { host.finish() }
    }

    @Test fun logoutWaitsForConfirmationAndCancelKeepsTheAccount() {
        openLogoutConfirmation()
        compose.onNodeWithText("确认退出当前账号吗？").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, logouts) }
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(0, logouts) }
        compose.onNodeWithText("确认退出").assertDoesNotExist()
        openLogoutConfirmation()
        compose.onNodeWithText("确认退出").performClick()
        compose.runOnIdle { assertEquals(1, logouts) }
        compose.onNodeWithText("确认退出").assertDoesNotExist()
    }

    @Test fun leavingSecurityClearsBothPasswordFields() {
        compose.onNodeWithText("账号安全").performScrollTo().performClick()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Current-fixture-1")
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("New-fixture-2")
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("个人资料").assertIsDisplayed()
        compose.onNodeWithText("账号安全").performScrollTo().performClick()
        assertPasswordFieldsEmpty()
        compose.onNodeWithText("修改密码").assertIsNotEnabled()
    }

    @Test fun pendingLogoutDoesNotCarryOverToAnotherAccount() {
        openLogoutConfirmation()
        compose.onNodeWithText("确认退出").assertIsDisplayed()
        compose.runOnIdle { account.value = user(id = 2, nickname = "另一个账号") }
        compose.onNodeWithText("确认退出").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, logouts) }
    }

    @Test fun roleRevocationAndAccountSwitchLeaveRestrictedPages() {
        compose.runOnIdle { account.value = user(role = UserRole.ADMIN) }
        compose.onNodeWithText("账号管理").performScrollTo().performClick()
        compose.onNodeWithText("新建账号").assertIsDisplayed()
        compose.runOnIdle { account.value = user(role = UserRole.USER) }
        compose.onNodeWithText("个人资料").assertIsDisplayed()
        compose.onNodeWithText("账号管理").assertDoesNotExist()
        compose.onNodeWithText("正式服务").assertDoesNotExist()
        compose.onNodeWithText("账号安全").performScrollTo().performClick()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("Account-a-secret")
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("Account-a-new-secret")
        compose.runOnIdle { account.value = user(id = 2, nickname = "另一个账号") }
        compose.onNodeWithText("个人资料").assertIsDisplayed()
        compose.onNodeWithText("账号安全").performScrollTo().performClick()
        assertPasswordFieldsEmpty()
    }

    private fun assertPasswordFieldsEmpty() {
        val empty = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))
        compose.onAllNodes(hasSetTextAction())[0].assert(empty)
        compose.onAllNodes(hasSetTextAction())[1].assert(empty)
    }

    private fun openLogoutConfirmation() {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
            .performScrollToNode(hasText("退出登录"))
        compose.onNodeWithText("退出登录").performClick()
    }

    private fun user(id: Long = 1, nickname: String = "页面验收", role: UserRole = UserRole.USER) = User(
        id = id, phoneNumber = "13900000101", email = null, nickname = nickname,
        avatarUrl = null, homeBackgroundUrl = null, role = role, status = UserStatus.ACTIVE,
        createdAt = "2026-12-13T00:00:00", storageQuotaBytes = 10L * 1024 * 1024 * 1024,
        usedBytes = 1024, remainingBytes = 10L * 1024 * 1024 * 1024 - 1024,
    )
}
