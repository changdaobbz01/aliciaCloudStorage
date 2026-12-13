package com.alicia.cloudstorage.phone.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.alicia.cloudstorage.phone.ALICIA_SHARE_CLIP_LABEL
import com.alicia.cloudstorage.phone.MainActivity
import com.alicia.cloudstorage.phone.data.SessionStore
import com.alicia.cloudstorage.phone.data.ShareLinkSummaryResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Additional real-device flows for the extracted coordinator; uses the loopback fixture only. */
class IncomingShareFlowTest : AsyncIsolationFixture() {
    private val clipboard get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private var oldClip: ClipData? = null
    private var clipboardSaved = false

    @Before fun preserveClipboard() {
        main {
            oldClip = clipboard.primaryClip
            clipboardSaved = true
            clipboard.setPrimaryClip(ClipData.newPlainText("async-module-fixture", "fixture ready"))
        }
    }

    @After fun restoreClipboard() {
        if (!clipboardSaved) return
        // Stop listeners before restoring the user's clipboard; never record its contents.
        main { host.finish() }
        inst.waitForIdleSync()
        main { oldClip?.let(clipboard::setPrimaryClip) ?: clipboard.clearPrimaryClip() }
    }

    private suspend fun checkClipboard(label: String, code: String) {
        main { clipboard.setPrimaryClip(ClipData.newPlainText(label, "$base/share/$code")) }
        withContext(Dispatchers.Main) { model.checkClipboardForShareLink() }
    }

    private suspend fun protectedShare(): ShareLinkSummaryResponse {
        val roots = repo.fetchShareDetail(base, receiver, shareA.shareCode, null).rootNodeIds
        return repo.createShareLink(base, owner, roots, "Protected-$prefix", "a1b2", 7, true, true)
    }

    private fun openProtected(code: String) {
        main { model.handleIncomingShareUri(Uri.parse("aliciacloud://share/$code")) }
        await { share.activeShareCode == code && share.status?.requiresPassword == true && !share.statusLoading }
        ready()
    }

    private fun password(value: String) {
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(value)
        main {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(host.window.decorView.windowToken, 0)
        }
        text("查看分享").performSemanticsAction(SemanticsActions.OnClick) { it() }
    }

    private fun startRealActivity(code: String? = null) {
        main { host.finish() }
        inst.waitForIdleSync()
        val monitor = inst.addMonitor(MainActivity::class.java.name, null, false)
        try {
            val component = ComponentName(context, MainActivity::class.java).flattenToString()
            val command = "am start -W -n $component -a " +
                (if (code == null) Intent.ACTION_MAIN else Intent.ACTION_VIEW) +
                (if (code == null) "" else " -d aliciacloud://share/$code")
            val fd = inst.uiAutomation.executeShellCommand(command)
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
            host = inst.waitForMonitorWithTimeout(monitor, 8000) as MainActivity
        } finally { inst.removeMonitor(monitor) }
        main { model = ViewModelProvider(host, MainViewModel.provideFactory(context))[MainViewModel::class.java] }
        await { !model.uiState.value.isBooting && model.uiState.value.currentUser?.id == 88L }
        ready()
    }

    @Test fun clipboardDeduplicatesDismissedAndOwnCopies() = runBlocking {
        checkClipboard("external-fixture", shareA.shareCode)
        assertEquals(shareA.shareCode, share.prompt?.shareCode)
        text("暂不查看").performClick()
        withContext(Dispatchers.Main) { model.checkClipboardForShareLink() }
        assertNull(share.prompt)
        checkClipboard("changed-fingerprint", shareA.shareCode)
        assertNull("same share must retain its cooldown", share.prompt)
        checkClipboard(ALICIA_SHARE_CLIP_LABEL, shareB.shareCode)
        assertNull("our own copied share must not prompt", share.prompt)
        checkClipboard("external-fixture", shareB.shareCode)
        assertEquals(shareB.shareCode, share.prompt?.shareCode)
        capture("clipboard-prompt")
        text("查看").performClick()
        await { share.detail?.shareCode == shareB.shareCode && !share.detailLoading }
        assertEquals(IncomingShareSource.CLIPBOARD, share.source)
        note("same fingerprint and share cooldown deduplicated; own-label ignored; new external share confirmed")
    }

    @Test fun clipboardReceiptSurvivesNewViewModelAndResume() = runBlocking {
        checkClipboard("external-fixture", shareA.shareCode)
        text("暂不查看").performClick()
        withTimeout(5000) { SessionStore(context).clipboardShareReceiptFlow().first { it?.shareCode == shareA.shareCode } }
        val previous = model
        startRealActivity()
        assertNotSame(previous, model)
        withContext(Dispatchers.Main) { model.checkClipboardForShareLink() }
        assertNull(share.prompt)
        main { clipboard.setPrimaryClip(ClipData.newPlainText("external-fixture", "$base/share/${shareB.shareCode}")) }
        await { share.prompt?.shareCode == shareB.shareCode }
        capture("resumed-clipboard-prompt")
        text("查看").performClick()
        await { share.detail?.shareCode == shareB.shareCode && !share.detailLoading }
        note("new MainActivity/ViewModel restored the receipt; native resumed clipboard listener accepted a different share")
    }

    @Test fun wrongPasswordRetriesAndSavesExactBytes() = runBlocking {
        val link = protectedShare()
        openProtected(link.shareCode)
        password("wrong")
        await { !share.passwordChecking && share.passwordError != null }
        assertNull(share.detail)
        assertNull(share.shareAccessToken)
        capture("wrong-password")
        password("a1b2")
        await { share.detail?.shareCode == link.shareCode && !share.detailLoading }
        ready()
        val roots = share.detail!!.rootNodeIds
        assertFalse(share.shareAccessToken.isNullOrBlank())
        openPicker(); pickerReady()
        text(target.name).performScrollTo().performClick()
        text("确定").performClick()
        assertEquals(target.id, share.saveTargetParentId)
        capture("protected-save-target")
        text("保存选中").performClick()
        await { share.activeShareCode == null && model.uiState.value.files.currentFolderId == target.id }
        val copied = nodes(receiver, target.id).single { it.name == "Shared-$prefix" }
        val child = nodes(receiver, copied.id).single()
        assertArrayEquals("shared-$prefix".toByteArray(), repo.downloadFileViaSignedUrl(base, receiver, child.id).bytes)
        val records = lab("status").getJSONArray("records")
        val save = (0 until records.length()).map { records.getJSONObject(it) }
            .single { it.getString("path") == "/api/share-links/${link.shareCode}/save" }
        val ids = save.getJSONObject("request").getJSONArray("selectedNodeIds")
        assertEquals(roots, (0 until ids.length()).map(ids::getLong))
        note("real wrong-password rejection and retry passed; picker callback, minimal root payload and copied file bytes verified")
    }

    @Test fun expiredAccessResponseClearsCredentialAndAllowsRetry() = runBlocking {
        val link = protectedShare()
        openProtected(link.shareCode)
        val pending = gate("expired-password-access", "/api/share-links/${link.shareCode}/detail", 400)
        password("a1b2"); seen(pending); release(pending)
        await { !share.detailLoading && share.passwordError?.contains("失效") == true }
        assertNull(share.shareAccessToken)
        assertNull(share.detail)
        capture("expired-access")
        password("a1b2")
        await { share.detail?.shareCode == link.shareCode && !share.detailLoading }
        assertFalse(share.shareAccessToken.isNullOrBlank())
        note("proxy injected one expired-access 400 after successful verification; credential cleared and real retry loaded detail")
    }

    @Test fun lateProtectedDetailCannotReplaceDifferentShare() = runBlocking {
        val link = protectedShare()
        openProtected(link.shareCode)
        val pending = gate("protected-detail", "/api/share-links/${link.shareCode}/detail")
        password("a1b2"); seen(pending)
        main { model.closeIncomingShare() }; openShare(shareB.shareCode)
        release(pending)
        assertEquals(shareB.shareCode, share.activeShareCode)
        assertEquals(shareB.shareCode, share.detail?.shareCode)
        assertNull(share.shareAccessToken)
        capture("late-protected-detail")
        note("delayed protected detail was discarded after opening another share")
    }

    @Test fun realActivityRecreationRetainsStateAndHotLinkResetsPassword() = runBlocking {
        val link = protectedShare()
        startRealActivity(link.shareCode)
        await { share.status?.requiresPassword == true }
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("a1")
        val previousHost = host
        val previousModel = model
        main { previousHost.recreate() }
        await {
            var resumed: MainActivity? = null
            main {
                resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>().firstOrNull { it !== previousHost }
            }
            resumed?.let { host = it; true } ?: false
        }
        main { model = ViewModelProvider(host, MainViewModel.provideFactory(context))[MainViewModel::class.java] }
        assertSame(previousModel, model)
        assertEquals("a1", compose.onAllNodes(hasSetTextAction()).onLast().fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text)
        main {
            host.startActivity(Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("aliciacloud://share/${shareB.shareCode}")
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        }
        await { share.detail?.shareCode == shareB.shareCode && !share.detailLoading }
        assertSame(previousModel, model)
        assertEquals(IncomingShareSource.DEEP_LINK, share.source)
        assertEquals(shareB.shareCode, host.intent.data?.lastPathSegment)
        main {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(host.window.decorView.windowToken, 0)
        }
        ready()
        capture("hot-link")
        compose.onAllNodesWithContentDescription("返回").onLast()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        await { share.activeShareCode == null }
        main { model.submitHomeFileSearch("$base/share/${link.shareCode}") }
        await { share.activeShareCode == link.shareCode && share.status?.requiresPassword == true }
        assertEquals(IncomingShareSource.SEARCH_INPUT, share.source)
        assertEquals("", compose.onAllNodes(hasSetTextAction()).onLast().fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text)
        assertNull(share.shareAccessToken)
        capture("recreated-password")
        note("native Activity recreation kept the same ViewModel and partial password; hot deep link and search entry reset share state")
    }
}
