package com.alicia.cloudstorage.phone.ui

import android.graphics.Bitmap
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.ComponentName
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.lifecycle.ViewModelProvider
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.alicia.cloudstorage.phone.MainActivity
import com.alicia.cloudstorage.phone.FileDetailActivity
import com.alicia.cloudstorage.phone.BuildConfig
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.After
import org.junit.Assume.assumeTrue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class ConversationRecoveryDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val base = "http://127.0.0.1:19000"
    private lateinit var taskId: String
    private lateinit var fixture: JSONObject
    private lateinit var host: ComponentActivity
    private lateinit var mainModel: MainViewModel
    private fun http(path: String, body: JSONObject? = null): JSONObject {
        val connection = URL(base + path).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000; connection.readTimeout = 10000
        if (body != null) {
            connection.requestMethod = "POST"; connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }.also { connection.disconnect() }
    }
    private fun control(vararg entries: Pair<String, Any>): JSONObject {
        val data = JSONObject(); entries.forEach { data.put(it.first, it.second) }; return http("/lab/control", data)
    }
    private fun exists(text: String): Boolean = try {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    } catch (error: IllegalStateException) {
        if (error.message?.contains("No compose hierarchies") == true) false else throw error
    }
    private fun chatHas(text: String): Boolean {
        val listId=compose.onAllNodes(hasScrollAction()).onLast().fetchSemanticsNode().id
        val inside=SemanticsMatcher("AI conversation ancestor") { it.id==listId }
        return compose.onAllNodes(hasText(text) and hasAnyAncestor(inside)).fetchSemanticsNodes().isNotEmpty()
    }
    private fun waitText(text: String) = compose.waitUntil(100_000) { exists(text) }
    private fun click(text: String) { waitText(text); compose.onAllNodesWithText(text).onLast().performClick() }
    private fun icon(name: String) {
        compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription(name).fetchSemanticsNodes().isNotEmpty() }
        if(name=="返回") {
            compose.onAllNodes(hasContentDescription(name) and hasClickAction()).onLast()
                .performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        } else compose.onAllNodesWithContentDescription(name).onLast().performClick()
        if(name=="AI助手") compose.waitUntil(20_000) {compose.onAllNodesWithContentDescription("新建对话").fetchSemanticsNodes().isNotEmpty()}
    }
    private fun capture(label: String) {
        if (label.startsWith("preview-")) {
            compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription("正在加载，请稍候").fetchSemanticsNodes().isEmpty() }
        }
        compose.waitForIdle(); Thread.sleep(500)
        val path = File(inst.targetContext.cacheDir, "readonly-journeys/$taskId-$label.png")
        path.parentFile!!.mkdirs()
        inst.uiAutomation.takeScreenshot().let { bitmap -> path.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle() }
    }
    private fun note(value: String) {
        val path=File(inst.targetContext.cacheDir,"readonly-journeys/$taskId-notes.txt");path.parentFile!!.mkdirs();path.appendText(value+"\n")
    }
    private fun back() {
        assertTrue(inst.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
        Thread.sleep(600)
    }
    private fun login(actor: String) {
        waitText("欢迎回来")
        val account=fixture.getJSONObject("accounts").getJSONObject(actor)
        compose.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(account.getString("identifier"))
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("LabFixture123!")
        click("登录"); waitText("我的空间"); icon("文件"); waitText("综合排序");compose.waitForIdle();Thread.sleep(700)
    }
    private fun logout() {
        compose.waitUntil(15_000) {compose.onAllNodesWithContentDescription("新建对话").fetchSemanticsNodes().isEmpty()}
        icon("我的");waitText("账号设置")
        note("LOGOUT_MY_READY")
        compose.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText("退出登录"))
        compose.onAllNodes(hasScrollAction() and hasAnyDescendant(hasText("账号设置"))).onLast().performScrollToIndex(4)
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        capture("logout-scroll")
        val exitBounds=compose.onAllNodesWithText("退出登录").onLast().fetchSemanticsNode().boundsInRoot
        val aiBounds=compose.onAllNodesWithContentDescription("AI助手").onLast().fetchSemanticsNode().boundsInRoot
        note("LOGOUT_SAFE_BOUNDS exit="+exitBounds+" ai="+aiBounds)
        val touchRadius=24f*inst.targetContext.resources.displayMetrics.density
        assertTrue("Exit 48dp touch area must clear raised AI navigation",exitBounds.center.y+touchRadius < aiBounds.top)
        compose.onNodeWithText("退出登录",useUnmergedTree=true).assertIsDisplayed()
        note("LOGOUT_EXIT_BOUNDS="+compose.onAllNodesWithText("退出登录").onLast().fetchSemanticsNode().boundsInRoot)
        click("退出登录");note("LOGOUT_CONFIRM_READY");click("确认退出"); waitText("欢迎回来")
    }
    private fun planRequests(): Int {
        val events=http("/lab/control").getJSONArray("events")
        return (0 until events.length()).count {val e=events.getJSONObject(it);e.optString("task")==taskId && e.optString("kind")=="request" && e.optString("path").startsWith("/rag/api/assistant/plan")}
    }
    private fun results(): Int {
        val events=http("/lab/control").getJSONArray("events")
        return (0 until events.length()).count { events.getJSONObject(it).optString("task")==taskId && events.getJSONObject(it).optString("kind")=="rag-result" }
    }
    private fun send(message: String, held: Boolean=false): Int {
        val before=results()
        if (held) control("holdMessage" to message)
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(message)
        icon("发送")
        if (held) {
            val deadline=System.currentTimeMillis()+100_000
            while (!http("/lab/control").getJSONObject("control").optBoolean("held")) {
                assertTrue("Held real RAG final response not reached", System.currentTimeMillis()<deadline);Thread.sleep(200)
            }
        } else awaitResult(before)
        return before
    }
    private fun awaitResult(before: Int) {
        val deadline=System.currentTimeMillis()+100_000
        while (results()<=before) { assertTrue("No actual RAG final response",System.currentTimeMillis()<deadline);Thread.sleep(200) }
        compose.waitUntil(30_000) {
            try { compose.onNodeWithContentDescription("新建对话").assertIsEnabled();true } catch (_:AssertionError) {false}
        }
        capture("turn-"+results())
    }
    private fun node(id: Long): JSONObject = fixture.getJSONArray("nodes").let { array -> (0 until array.length()).map(array::getJSONObject).first {it.getLong("id")==id} }
    private fun openedFileId(): Long? {
        var id:Long?=null
        inst.runOnMainSync {
            val activity=ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<FileDetailActivity>().firstOrNull()
            if (activity!=null) {
                try { id=ViewModelProvider(activity)[FileDetailViewModel::class.java].uiState.value.currentNode.id } catch (_:RuntimeException) { }
            }
        }
        return id
    }
    private fun openAndReturn(id: Long, folder: Boolean) {
        val name=node(id).getString("name")
        compose.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText(name))
        compose.onAllNodesWithText(name).onLast().performClick()
        if (folder) {
            waitText("资料"); capture("folder");click("根目录");waitText("根目录")
        } else {
            waitText(name)
            val focusDeadline=System.currentTimeMillis()+30_000
            while (openedFileId()!=id) {
                assertTrue("Actual FileDetailActivity opened wrong node: ${openedFileId()}",System.currentTimeMillis()<focusDeadline)
                Thread.sleep(200)
            }
            note("Actual displayed FileDetailActivity current node=$id")
            val deadline=System.currentTimeMillis()+45_000
            while (true) {
                val events=http("/lab/control").getJSONArray("events")
                if ((0 until events.length()).any { val e=events.getJSONObject(it);e.optString("task")==taskId && e.optString("kind")=="object-read" && e.optLong("nodeId")==id }) break
                assertTrue("Preview did not read the expected node",System.currentTimeMillis()<deadline);Thread.sleep(200)
            }
            if (node(id).optString("mimeType")=="text/plain") {
                val marker="ALICIA_READONLY_${node(id).getString("owner").uppercase()}_$id"
                compose.waitUntil(20_000) { compose.onAllNodesWithText(marker,substring=true).fetchSemanticsNodes().isNotEmpty() }
            } else if (node(id).optString("mimeType")=="application/pdf") {
                compose.waitUntil(30_000) { compose.onAllNodesWithContentDescription("PDF 页面").fetchSemanticsNodes().isNotEmpty() }
                var hash:String?=null
                inst.runOnMainSync {
                    val activity=ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<FileDetailActivity>().first()
                    val path=ViewModelProvider(activity)[FileDetailViewModel::class.java].uiState.value.pdfFilePath!!
                    hash=java.security.MessageDigest.getInstance("SHA-256").digest(File(path).readBytes()).joinToString("") { "%02x".format(it) }
                }
                assertEquals("Actual cached PDF bytes",node(id).getString("sha256"),hash)
                note("PDF rendered; cached bytes SHA256=$hash")
            } else if (node(id).optString("mimeType")=="image/png") {
                compose.waitUntil(30_000) {
                    compose.onAllNodesWithContentDescription(name).fetchSemanticsNodes().isNotEmpty() && !exists("正在加载图片") && !exists("正在加载预览")
                }
                assertFalse("Image decoding failed",exists("图片预览失败"))
                note("Image decoded through actual preview UI")
            }
            capture("preview-$id")
            compose.onNode(hasContentDescription("返回") and !hasAnyAncestor(hasTestTag("journey-host")))
                .assertIsEnabled().performClick()
            compose.waitUntil(20_000) {
                try { compose.onAllNodesWithContentDescription("新建对话").fetchSemanticsNodes().isNotEmpty() } catch (_:IllegalStateException) {false}
            }
            icon("返回");waitText("综合排序");capture("returned");icon("AI助手")
        }
        note("Opened node=$id and returned through actual UI")
    }
    private fun startHost() {
        val monitor=inst.addMonitor(ComponentActivity::class.java.name,null,false)
        try {
            val command="am start -W -n "+ComponentName(inst.targetContext,ComponentActivity::class.java).flattenToString()
            ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
            host=inst.waitForMonitorWithTimeout(monitor,8000) as ComponentActivity
        } finally { inst.removeMonitor(monitor) }
        inst.runOnMainSync {
            mainModel=ViewModelProvider(host,MainViewModel.provideFactory(inst.targetContext))[MainViewModel::class.java]
            host.setContent { AliciaCloudTheme { Box(Modifier.testTag("journey-host")) { AliciaCloudApp(mainModel) } } }
        }
    }
    private fun rag(): RagAssistantViewModel {
        var result:RagAssistantViewModel?=null
        inst.runOnMainSync {
            val token=mainModel.uiState.value.authToken
            val field=RagAssistantViewModel::class.java.getDeclaredField("authToken").apply {isAccessible=true}
            result=host.viewModelStore.keys().mapNotNull { host.viewModelStore[it] as? RagAssistantViewModel }.lastOrNull {field.get(it)==token}
        }
        return result ?: error("No real assistant ViewModel")
    }
    private fun snapshot(label:String) {
        val s=rag().uiState.value
        val data=JSONObject().put("pid",android.os.Process.myPid()).put("draft",s.draft).put("sending",s.sending)
            .put("messages",org.json.JSONArray(s.messages.map { m -> JSONObject().put("author",m.author.name).put("text",m.text).put("fileIds",org.json.JSONArray(m.files.map {it.nodeId})) }))
        val path=File(inst.targetContext.cacheDir,"readonly-journeys/$taskId-$label.json");path.parentFile!!.mkdirs();path.writeText(data.toString(2))
        note("SNAPSHOT $label pid="+android.os.Process.myPid()+" draft="+s.draft+" sending="+s.sending)
        capture(label)
    }
    private fun awaitIdle() {
        val deadline=System.currentTimeMillis()+110_000
        while(rag().uiState.value.sending) { assertTrue("Assistant did not leave sending state",System.currentTimeMillis()<deadline);Thread.sleep(200) }
        compose.waitForIdle()
    }
    @Test fun recoveryScenario() {
        assumeTrue(InstrumentationRegistry.getArguments().containsKey("recoveryTask"))
        assertEquals("com.alicia.cloudstorage.phone.airecoverycheck",BuildConfig.APPLICATION_ID)
        assertEquals(base,BuildConfig.DEFAULT_API_BASE_URL);assertFalse(BuildConfig.RAG_CLOUD_EXECUTION_ENABLED);assertFalse(BuildConfig.APP_UPDATE_ENABLED)
        val args=InstrumentationRegistry.getArguments()
        taskId=args.getString("recoveryTask") ?: error("Explicit frozen task required")
        val baseline=args.getString("recoveryPhase")=="baseline"
        val stage=args.getString("recoveryStage") ?: "run"
        fixture=http("/lab/task/$taskId");val message=fixture.getJSONObject("task").getString("query")
        control("task" to taskId,"phase" to if(baseline) "baseline" else "acceptance","outage" to false,"release" to true,"fault" to "none")
        val planRequestsBefore=planRequests()
        startHost()
        if(stage=="restore" || stage=="completed") {
            waitText("我的空间");icon("文件");waitText("综合排序");Thread.sleep(700);icon("AI助手");compose.waitUntil(20_000) { compose.onAllNodesWithContentDescription("新建对话").fetchSemanticsNodes().isNotEmpty() };snapshot(if(stage=="completed") "completed-start" else "restored")
            if(!baseline && stage=="restore") assertEquals("Interrupted input must survive actual process restart",message,rag().uiState.value.draft)
            if(stage=="completed") {
                snapshot("completed-restored")
                assertTrue("Completed result must survive process restart and refreshed login",rag().uiState.value.messages.any {it.files.any {f -> f.nodeId==421106L}})
                assertTrue(rag().uiState.value.draft.isEmpty())
                send("第1个文件的完整路径是什么？")
                note("COMPLETED_CONTEXT_RESUMED");return
            }
            if(!baseline) {
                assertFalse(rag().uiState.value.sending)
                assertTrue(rag().uiState.value.messages.none {it.files.isNotEmpty()})
                control("release" to true,"fault" to "none")
                val before=results();icon("发送");awaitResult(before);openAndReturn(421106L,false)
            }
            note("RESTORE_OBSERVED");return
        }
        login("a");icon("AI助手")
        if(taskId=="A01") control("outage" to true)
        if(taskId=="A02") control("fault" to "eof-before-final")
        if(taskId=="A03") control("fault" to "eof-after-final")
        val hold=taskId in listOf("A04","A05","A06")
        if(hold) control("holdMessage" to message)
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(message);icon("发送")
        if(hold) {
            val end=System.currentTimeMillis()+100_000
            while(!http("/lab/control").getJSONObject("control").optBoolean("held")) { assertTrue("Real final response was not held",System.currentTimeMillis()<end);Thread.sleep(200) }
            snapshot("held")
        }
        when(taskId) {
            "A01" -> { awaitIdle();snapshot("failed");if(!baseline) assertEquals("Failed input must be reusable",message,rag().uiState.value.draft)
                if(!baseline) { control("outage" to false);val before=results();icon("发送");awaitResult(before);openAndReturn(421106L,false) }
            }
            "A02" -> { awaitIdle();snapshot("interrupted");if(!baseline) {
                assertEquals("Incomplete stream must not auto-resubmit",message,rag().uiState.value.draft)
                assertFalse("Incomplete stream must not display successful file results",rag().uiState.value.messages.any { it.files.isNotEmpty() })
                val events=http("/lab/control").getJSONArray("events")
                assertEquals(1,planRequests()-planRequestsBefore)
                control("fault" to "none");val before=results();icon("发送");awaitResult(before);openAndReturn(421106L,false)
            } }
            "A03" -> { awaitIdle();snapshot("final-retained");assertTrue(rag().uiState.value.messages.any { it.files.any {f -> f.nodeId==421106L} });if(!baseline) openAndReturn(421106L,false) }
            "A04" -> {
                val locked=stage=="lock"
                ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(if(locked) "input keyevent 223" else "input keyevent 3")).use {it.readBytes()}
                if(locked) {
                    val keyguard=inst.targetContext.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
                    val deadline=System.currentTimeMillis()+10_000
                    while(!keyguard.isKeyguardLocked) {assertTrue("Device did not lock",System.currentTimeMillis()<deadline);Thread.sleep(100)}
                }
                Thread.sleep(1000);control("release" to true)
                val end=System.currentTimeMillis()+30_000
                while(rag().uiState.value.sending) { assertTrue(System.currentTimeMillis()<end);Thread.sleep(200) }
                if(locked) {
                    note("LOCK_RESULT_COMPLETE_WAITING_UNLOCK")
                    val until=System.currentTimeMillis()+240_000
                    val keyguard=inst.targetContext.getSystemService(android.content.Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
                    while(keyguard.isKeyguardLocked) {assertTrue("Waiting for user unlock",System.currentTimeMillis()<until);Thread.sleep(500)}
                }
                ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand("am start -W --activity-reorder-to-front -n "+ComponentName(inst.targetContext,ComponentActivity::class.java).flattenToString())).use {it.readBytes()}
                compose.waitForIdle();snapshot("background-returned")
                assertTrue(rag().uiState.value.messages.any {it.files.any {f -> f.nodeId==421106L}});if(!baseline) openAndReturn(421106L,false)
            }
            "A05" -> { snapshot("prepare-stop");note("READY_FOR_FORCE_STOP");Thread.sleep(180_000) }
            "A06" -> {
                icon("返回");logout();login("b");icon("AI助手");control("release" to true);Thread.sleep(1500)
                snapshot("account-b");assertTrue(rag().uiState.value.messages.none { it.files.any {f -> f.nodeId==421106L} })
                assertTrue(rag().uiState.value.draft.isEmpty())
                if(!baseline) {
                    val bQuery="查找文件名为『巡检说明.txt』的文件。"
                    send(bQuery);assertTrue(rag().uiState.value.messages.any {it.files.any {f -> f.nodeId==422101L}})
                    snapshot("account-b-result")
                    icon("返回")
                    inst.runOnMainSync {mainModel.switchBaseUrl("http://127.0.0.1:19001")}
                    login("b");icon("AI助手");compose.waitUntil(20_000) {compose.onAllNodesWithContentDescription("新建对话").fetchSemanticsNodes().isNotEmpty()}
                    compose.waitUntil(20_000) {!rag().uiState.value.sending}
                    snapshot("service-switched")
                    assertTrue("Service switch must not restore old conversation",rag().uiState.value.messages.none {it.files.isNotEmpty()})
                    assertTrue(rag().uiState.value.draft.isEmpty())
                    send(bQuery);assertTrue(rag().uiState.value.messages.any {it.files.any {f -> f.nodeId==422101L}})
                    openAndReturn(422101L,false)
                }
            }
        }
        note("SCENARIO_OBSERVED")
    }
    @After fun finishHost() { if(::host.isInitialized) inst.runOnMainSync {host.finish()} }
}
