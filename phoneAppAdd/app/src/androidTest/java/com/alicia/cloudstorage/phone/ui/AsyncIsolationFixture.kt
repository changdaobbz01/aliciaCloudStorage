package com.alicia.cloudstorage.phone.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.*
import java.io.File
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.rules.TestName

/** Opt-in fixture for the loopback Storage API + H2 delay proxy. Never uses the release app. */
abstract class AsyncIsolationFixture {
    @get:Rule val compose=createEmptyComposeRule()
    @get:Rule val testName=TestName()
    protected val inst=InstrumentationRegistry.getInstrumentation()
    protected val context=inst.targetContext
    protected val base="http://127.0.0.1:18765"
    protected val secondary="http://127.0.0.1:18766"
    protected val owner="isolated-owner"
    protected val receiver="isolated-receiver"
    protected val other="isolated-other"
    protected val repo=AliciaRepository()
    protected lateinit var model:MainViewModel
    protected lateinit var host:ComponentActivity
    protected lateinit var prefix:String
    protected lateinit var target:StorageNode
    protected lateinit var otherTarget:StorageNode
    protected lateinit var textA:StorageNode
    protected lateinit var textB:StorageNode
    protected lateinit var pdfA:StorageNode
    protected lateinit var pdfB:StorageNode
    protected lateinit var shareA:ShareLinkSummaryResponse
    protected lateinit var shareB:ShareLinkSummaryResponse
    protected val messages=CopyOnWriteArrayList<String>()
    private var messageJob:Job?=null
    private val locals=mutableListOf<File>()
    protected val share get()=model.uiState.value.incomingShare
    protected val preview get()=model.uiState.value.preview
    protected val width get()=InstrumentationRegistry.getArguments().getString("asyncWidth")?.toInt()?:410
    protected fun main(action:()->Unit)=inst.runOnMainSync(action)
    protected fun await(condition:()->Boolean)=compose.waitUntil(15000,condition)
    protected fun ready()=await { compose.onAllNodesWithContentDescription("正在加载，请稍候").fetchSemanticsNodes().isEmpty() }
    protected fun text(value:String)=compose.onAllNodesWithText(value).onLast()
    protected fun lab(action:String,vararg values:Pair<String,Any>):JSONObject {
        val query=values.joinToString("&") { URLEncoder.encode(it.first,"UTF-8")+"="+URLEncoder.encode(it.second.toString(),"UTF-8") }
        return JSONObject(URL("$base/lab/$action"+(if(query.isEmpty()) "" else "?$query")).readText())
    }
    protected fun gate(name:String,path:String,status:Int=200,actor:Long=88,method:String="GET",port:Int=18765):String {
        val id=prefix+"-"+name
        lab("arm","name" to id,"path" to path,"status" to status,"actor" to actor,"method" to method,"port" to port)
        return id
    }
    protected fun seen(name:String)=await { lab("status","name" to name).getBoolean("seen") }
    protected fun release(name:String) {
        lab("release","name" to name)
        await { lab("status","name" to name).getBoolean("done") }
        Thread.sleep(500);compose.waitForIdle()
    }
    protected suspend fun objectPath(node:StorageNode,token:String=receiver)=Uri.parse(repo.fetchInlineFileAccessUrl(base,token,node.id).url).path!!
    protected fun previewFiles()=File(context.cacheDir,"preview-cache").listFiles()?.filter { it.name.startsWith("alicia-preview-") }?.toSet().orEmpty()
    protected suspend fun nodes(token:String,parent:Long?=null,url:String=base): List<StorageNode> {
        val items = mutableListOf<StorageNode>()
        var page = 1
        var totalPages = 1
        while (page <= totalPages) {
            val response = repo.fetchStorageNodes(url,token,parent,"",StorageNodeFilter.ALL,page=page)
            items.addAll(response.items)
            totalPages = response.totalPages
            page += 1
        }
        return items
    }
    protected fun openShare(code:String=shareA.shareCode) {
        main { model.handleIncomingShareUri(Uri.parse("aliciacloud://share/$code")) }
        await { share.activeShareCode==code && share.detail!=null && !share.detailLoading };ready()
    }
    protected fun changeAccount(name:String="other") {
        main { model.logout() };await { model.uiState.value.authToken==null }
        main { model.login("$name@example.test","fixture-password") }
        val id=if(name=="other")89L else 88L
        await { model.uiState.value.currentUser?.id==id && !model.uiState.value.isSubmittingLogin };ready()
    }
    protected fun changeService(url:String) {
        main { model.switchBaseUrl(url) };await { model.uiState.value.baseUrl==url && model.uiState.value.authToken==null }
        main { model.login("receiver@example.test","fixture-password") }
        await { model.uiState.value.currentUser?.id==88L };ready()
    }
    protected fun openPicker() { main { model.openIncomingShareSaveTargetPicker() };await { share.saveTargetPickerOpen } }
    protected fun pickerReady()=await { share.saveTargetPickerOpen && !share.saveTargetLoading }
    protected fun closeShare() { compose.onAllNodesWithContentDescription("返回").onLast().performClick();await { share.activeShareCode==null } }
    protected fun capture(label:String) {
        val dir=File(context.cacheDir,"async-isolation-evidence").apply { mkdirs() }
        File(dir,"${javaClass.simpleName}-${testName.methodName}-$label.png").outputStream().use { inst.uiAutomation.takeScreenshot()!!.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    protected fun note(value:String) {
        val dir=File(context.cacheDir,"async-isolation-evidence").apply { mkdirs() }
        File(dir,"${javaClass.simpleName}-${testName.methodName}.txt").appendText(value+"\n")
    }
    private fun local(name:String,bytes:ByteArray)=File(File(context.cacheDir,"app-updates").apply { mkdirs() },name).also { it.writeBytes(bytes);locals.add(it) }
    private suspend fun upload(token:String,parent:Long,name:String,bytes:ByteArray):StorageNode {
        val file=local(name,bytes)
        return repo.uploadFile(context,base,token,parent,FileProvider.getUriForFile(context,context.packageName+".fileprovider",file),MultipartUpload())!!
    }
    private fun pdfBytes(label:String):ByteArray {
        val file=local(prefix+label+".pdf",byteArrayOf())
        val document=PdfDocument()
        try {
            val page=document.startPage(PdfDocument.PageInfo.Builder(240,180,1).create())
            page.canvas.drawColor(Color.WHITE)
            page.canvas.drawText(label,15f,50f,Paint().apply { color=Color.BLACK;textSize=18f })
            document.finishPage(page);file.outputStream().use { document.writeTo(it) }
        } finally { document.close() }
        return file.readBytes()
    }
    @Before fun prepare()=runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("asyncIsolation")=="true")
        require(context.packageName=="com.alicia.cloudstorage.phone.asyncisolationcheck")
        lab("reset")
        prefix="async-"+System.nanoTime()
        target=repo.createFolder(base,receiver,null,"Target-"+prefix)
        otherTarget=repo.createFolder(base,other,null,"Other-"+prefix)
        textA=upload(receiver,target.id,"$prefix-A.txt",("text-A-"+prefix).toByteArray())
        textB=upload(receiver,target.id,"$prefix-B.txt",("text-B-"+prefix).toByteArray())
        pdfA=upload(receiver,target.id,"$prefix-A.pdf",pdfBytes("PDF-A"))
        pdfB=upload(receiver,target.id,"$prefix-B.pdf",pdfBytes("PDF-B"))
        val root=repo.createFolder(base,owner,null,"Shared-"+prefix)
        upload(owner,root.id,"$prefix-share.txt",("shared-"+prefix).toByteArray())
        shareA=repo.createShareLink(base,owner,listOf(root.id),"Share-A-"+prefix,null,7,true,true)
        shareB=repo.createShareLink(base,owner,listOf(root.id),"Share-B-"+prefix,null,7,true,true)
        SessionStore(context).saveSession(receiver,"refresh-receiver",base)
        val monitor=inst.addMonitor(ComponentActivity::class.java.name,null,false)
        try {
            val fd=inst.uiAutomation.executeShellCommand("am start -W -n "+ComponentName(context,ComponentActivity::class.java).flattenToString())
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
            host=inst.waitForMonitorWithTimeout(monitor,8000) as ComponentActivity
        } finally { inst.removeMonitor(monitor) }
        main {
            model=ViewModelProvider(host,MainViewModel.provideFactory(context))[MainViewModel::class.java]
            messageJob=model.viewModelScope.launch { model.messages.collect { messages.add(it) } }
            host.setContent { AliciaCloudTheme { Box(Modifier.widthIn(max=width.dp)) { AliciaCloudApp(model) } } }
        }
        await { !model.uiState.value.isBooting && model.uiState.value.currentUser?.id==88L && !model.uiState.value.home.loading && model.uiState.value.home.overview!=null };ready()
        Unit
    }
    @After fun finish() {
        runCatching { lab("reset") }
        // A finished host may reveal another app or a system prompt. Keep its cache evidence only.
        if (::host.isInitialized && !host.isFinishing && !host.isDestroyed) {
            runCatching { capture("end") }
        }
        messageJob?.cancel()
        if(::host.isInitialized)main { host.finish() }
        inst.waitForIdleSync()
        locals.forEach { it.delete() }
    }
}
