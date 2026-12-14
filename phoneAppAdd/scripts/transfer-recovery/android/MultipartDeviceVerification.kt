package com.alicia.cloudstorage.phone.ui

import android.content.ComponentName
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.Random

class MultipartDeviceVerification {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val base = "http://127.0.0.1:18765"
    private val token = "isolated-device"
    private fun lab(action: String) = JSONObject(URL("$base/lab/$action").readText())
    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private suspend fun tap(label: String) {
        fun target(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            for (i in 0 until n.childCount) target(n.getChild(i))?.let { return it }
            return null
        }
        withTimeout(7000) {
            while (true) {
                var node = target(inst.uiAutomation.rootInActiveWindow)
                while (node != null && !node.isClickable) node = node.parent
                if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) break
                delay(100)
            }
        }
    }

    @Test fun pauseAndResumeUpload() { exercise("pause") }
    @Test fun largeUploadRoundTrip() { exercise("normal") }
    @Test fun smallDirectUpload() { exercise("small") }
    @Test fun failedDownloadRetry() { exercise("download") }
    @Test fun interruptedUpload() { exercise("resume") }
    @Test fun cancelInProgress() { exercise("cancel") }
    @Test fun lostCompletion() { exercise("lostcomplete") }

    private fun exercise(mode: String) = runBlocking {
        val merged = true
        require(context.packageName == "com.alicia.cloudstorage.phone.transfercheck")
        val repo = AliciaRepository()
        val store = SessionStore(context)
        store.saveSession(token, "isolated-refresh", base)
        val folder = repo.createFolder(base, token, null, "$mode-${System.nanoTime()}").id
        val name = "$mode-${System.nanoTime()}.bin"
        val file = File(File(context.cacheDir, "app-updates").apply { mkdirs() }, name)
        val digest = MessageDigest.getInstance("SHA-256")
        val rng = Random(38031)
        file.outputStream().use { out ->
            val buffer = ByteArray(64*1024)
            repeat(if (mode in listOf("small", "download")) 16 else 384) { rng.nextBytes(buffer); out.write(buffer); digest.update(buffer) }
            out.write(37);digest.update(37.toByte())
        }
        val expected = digest.digest().joinToString("") { "%02x".format(it) }
        val uri = FileProvider.getUriForFile(context, context.packageName+".fileprovider", file)
        val vm = withContext(Dispatchers.Main) { MainViewModel(repo, store, TransferHistoryStore.create(context), base, context) }
        suspend fun row(status: TransferStatus, kind: TransferKind = TransferKind.UPLOAD) = withTimeout(60000) {
            vm.uiState.first { s -> s.transfers.any { it.title == name && it.kind == kind && it.status == status } }
                .transfers.single { it.title == name && it.kind == kind && it.status == status }
        }
        var host: ComponentActivity? = null
        val monitor = inst.addMonitor(ComponentActivity::class.java.name,null,false)
        try {
            if (mode in listOf("resume", "cancel", "download", "pause")) {
                val component = ComponentName(context,ComponentActivity::class.java)
                val launch = inst.uiAutomation.executeShellCommand("am start -W -n "+component.flattenToString())
                ParcelFileDescriptor.AutoCloseInputStream(launch).use { it.readBytes() }
                host = inst.waitForMonitorWithTimeout(monitor,5000) as ComponentActivity
                withContext(Dispatchers.Main) {
                    host.setContent { AliciaCloudTheme {
                        Box(Modifier.widthIn(max=if (mode == "resume") 360.dp else 480.dp)) { AliciaCloudApp(viewModel=vm) }
                    } }
                }
            }
            withTimeout(15000) { vm.uiState.first { !it.isBooting && it.authToken == token } }
            withContext(Dispatchers.Main) { vm.openTransferPanel(TransferPanelTab.UPLOADS) }
            lab(mode)
            withContext(Dispatchers.Main) { vm.uploadDocumentsToFolder(listOf(uri),folder) }
            if (mode == "resume" || mode == "lostcomplete") {
                val failed = row(TransferStatus.FAILED)
                assertTrue("retry offered: $failed",failed.canRetryUpload)
                lab("online")
                if (mode == "resume") tap(if (merged) "重试" else "继续上传")
                else withContext(Dispatchers.Main) { vm.retryTransfer(failed.id) }
            } else if (mode == "pause") {
                withTimeout(20000) { while (!lab("status").optBoolean("waiting")) delay(50) }
                val active = vm.uiState.value.transfers.single { it.title == name }
                tap("暂停")
                withTimeout(4000) { vm.uiState.first { s -> s.transfers.any { it.id == active.id && it.paused } } }
                lab("release")
                delay(600)
                val paused = vm.uiState.value.transfers.single { it.id == active.id }
                delay(1000)
                val stillPaused = vm.uiState.value.transfers.single { it.id == active.id }
                assertTrue(stillPaused.paused)
                assertEquals(paused.transferredBytes, stillPaused.transferredBytes)
                assertEquals(paused.progressPercent, stillPaused.progressPercent)
                assertEquals("[1]", lab("status").getJSONArray("sent").toString())
                tap("继续")
            } else if (mode == "cancel") {
                withTimeout(20000) { while (!lab("status").optBoolean("waiting")) delay(50) }
                val active = vm.uiState.value.transfers.single { it.title == name }
                if (merged) {
                    tap("暂停")
                    withTimeout(4000) { vm.uiState.first { it.transfers.any { t -> t.id == active.id && t.paused } } }
                }
                tap("取消任务")
                lab("release")
            }
            row(if(mode == "cancel") TransferStatus.CANCELED else TransferStatus.COMPLETED)
            var end = lab("status")
            val page = JSONObject(URL("$base/api/storage/nodes?parentId=$folder").openConnection().apply {
                setRequestProperty("Authorization","Bearer $token")
            }.getInputStream().bufferedReader().use { it.readText() })
            val count = page.getLong("totalItems")
            val sent = end.getJSONArray("sent").toString()
            if (mode == "cancel") {
                assertEquals(0L,count); assertEquals(1,end.getInt("aborts"));assertEquals(0,end.getInt("completes"))
                assertEquals("[1]",sent)
                val state = AliciaCloudServiceFactory().serviceFor(base).multipartStatus("Bearer $token",end.getString("token")).body()!!
                assertEquals("ABORTED",state.status);assertTrue(state.uploadedParts.isEmpty())
            } else {
                assertEquals(1L,count)
                val node = page.getJSONArray("items").getJSONObject(0)
                assertEquals(folder,node.getLong("parentId"));assertEquals(name,node.getString("name"))
                assertEquals(file.length(),node.getLong("size"))
                val actual = sha(repo.downloadFile(base,token,node.getLong("id")).bytes)
                assertEquals(expected, actual)
                if(mode in listOf("small", "download")) {
                    assertEquals(1,end.getInt("direct"));assertEquals("[]",sent);assertEquals(0,end.getInt("completes"))
                } else {
                    assertEquals("[1,2,3,4,5,6,7]",sent);assertEquals(1,end.getInt("completes"))
                }
                if(mode=="download") {
                    val source=com.google.gson.Gson().fromJson(node.toString(), StorageNode::class.java)
                    val result = CompletableDeferred<android.net.Uri?>()
                    val save = withContext(Dispatchers.Main) {
                        host!!.activityResultRegistry.register("save-fixture", androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { result.complete(it) }
                    }
                    withContext(Dispatchers.Main) { save.launch("saved-"+name) }
                    tap("保存")
                    val outUri=withTimeout(12000) { result.await() }!!
                    val resolver=context.contentResolver
                    val display=resolver.query(outUri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)!!.use { it.moveToFirst();it.getString(0) }
                    assertEquals("saved-"+name,display)
                    resolver.takePersistableUriPermission(outUri,android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    try {
                        withContext(Dispatchers.Main) {
                            vm.openTransferPanel(TransferPanelTab.DOWNLOADS)
                            vm.downloadFileToUri(source,outUri)
                        }
                        val failed=row(TransferStatus.FAILED,TransferKind.DOWNLOAD)
                        assertEquals(listOf(source.id),failed.sourceNodeIds)
                        tap(if(merged) "重试" else "重新下载")
                        val done=row(TransferStatus.COMPLETED,TransferKind.DOWNLOAD)
                        assertEquals(failed.id,done.id);assertEquals(outUri,done.destinationUri)
                        assertEquals(listOf(source.id),done.sourceNodeIds);assertEquals(expected,sha(resolver.openInputStream(outUri)!!.use { it.readBytes() }))
                        end=lab("status")
                        assertEquals("[${source.id},${source.id}]", end.getJSONArray("sign").toString())
                        val fetches=end.getJSONArray("objects");assertEquals(2,fetches.length())
                        assertEquals(503,fetches.getJSONArray(0).getInt(1));assertEquals(200,fetches.getJSONArray(1).getInt(1))
                        assertEquals(fetches.getJSONArray(0).getString(0),fetches.getJSONArray(1).getString(0))
                    } finally {
                        android.provider.DocumentsContract.deleteDocument(resolver,outUri)
                        withContext(Dispatchers.Main) {save.unregister()}
                    }
                }
                if(mode=="resume") assertEquals("[[\"IN_PROGRESS\",[1,2]]]",end.getJSONArray("reads").toString())
                if(mode=="lostcomplete") assertTrue(end.getJSONArray("reads").toString().contains("COMPLETED"))
            }
            android.util.Log.i("MultipartCheck","pkg=${context.packageName} mode=$mode size=${file.length()} folder=$folder nodes=$count direct=${end.getInt("direct")} signedIds=${end.getJSONArray("sign")} sha=$expected sent=$sent reads=${end.getJSONArray("reads")} aborts=${end.getInt("aborts")} completes=${end.getInt("completes")}")
        } finally {
            withContext(Dispatchers.Main) { host?.finish(); vm.viewModelScope.cancel() }
            inst.removeMonitor(monitor)
            file.delete()
        }
        Unit
    }
}
