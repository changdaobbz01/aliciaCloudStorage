package com.alicia.cloudstorage.phone.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.WindowManager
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
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assume.assumeTrue
import org.junit.rules.TestName

/** Opt-in real local Identity/Cloud API. All users and credentials are disposable fixture data. */
abstract class AccountIsolationFixture {
    @get:Rule val compose=createEmptyComposeRule()
    @get:Rule val testName=TestName()
    protected val inst=InstrumentationRegistry.getInstrumentation()
    protected val context=inst.targetContext
    protected val base="http://127.0.0.1:18965"
    protected val secondary="http://127.0.0.1:18966"
    protected val password="LabFixture123!"
    protected val repo=AliciaRepository()
    protected lateinit var model:MainViewModel
    protected lateinit var host:ComponentActivity
    protected lateinit var seed:JSONObject
    protected lateinit var prefix:String
    protected val messages=CopyOnWriteArrayList<String>()
    private var messageJob:Job?=null
    private val locals=mutableListOf<File>()
    protected val ui get()=model.uiState.value
    protected val width get()=InstrumentationRegistry.getArguments().getString("asyncWidth")?.toInt()?:410
    protected fun main(action:()->Unit)=inst.runOnMainSync(action)
    protected fun await(condition:()->Boolean)=compose.waitUntil(20000,condition)
    protected fun ready()=await { compose.onAllNodesWithContentDescription("正在加载，请稍候").fetchSemanticsNodes().isEmpty() }
    protected fun text(value:String)=compose.onAllNodesWithText(value).onLast()
    protected fun id(key:String)=seed.getJSONObject(key).getLong("id")
    protected fun identifier(key:String)=seed.getJSONObject(key).getString("identifier")
    protected fun lab(action:String,vararg values:Pair<String,Any>):JSONObject {
        val query=values.joinToString("&") { URLEncoder.encode(it.first,"UTF-8")+"="+URLEncoder.encode(it.second.toString(),"UTF-8") }
        val connection=URL("$base/lab/$action"+(if(query.isBlank()) "" else "?$query")).openConnection() as HttpURLConnection
        if(action=="seed"){connection.requestMethod="POST";connection.doOutput=true;connection.outputStream.use { it.write("{}".toByteArray()) }}
        return try { JSONObject(connection.inputStream.bufferedReader().use { it.readText() }) } finally { connection.disconnect() }
    }
    protected fun gate(name:String,path:String,status:Int=200,actor:Long=id("receiver"),method:String="GET",port:Int=18965):String {
        val value="$prefix-$name"
        lab("arm","name" to value,"path" to path,"status" to status,"actor" to actor,"method" to method,"port" to port)
        return value
    }
    protected fun seen(name:String)=await { lab("status","name" to name).getBoolean("seen") }
    protected fun release(name:String) {
        lab("release","name" to name);await { lab("status","name" to name).getBoolean("done") }
        Thread.sleep(350);compose.waitForIdle()
    }
    protected fun changeAccount(key:String,url:String=ui.baseUrl,pass:String=password) {
        main { model.logout() };await { ui.authToken==null }
        if(ui.baseUrl!=url){main { model.switchBaseUrl(url) };await { ui.baseUrl==url && ui.authToken==null }}
        main { model.login(identifier(key),pass) }
        await { ui.currentUser?.id==id(key) && !ui.isSubmittingLogin && !ui.isBooting && ui.home.overview!=null }
        ready()
    }
    protected suspend fun freshToken(key:String,pass:String=password,url:String=base)=repo.login(url,identifier(key),pass).token
    protected suspend fun serverUser(key:String,pass:String=password,url:String=base)=repo.fetchCurrentUser(url,freshToken(key,pass,url))
    protected fun avatar():Uri {
        val dir=File(context.cacheDir,"app-updates").apply { mkdirs() }
        val file=File(dir,"$prefix-avatar.png");locals.add(file)
        Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE);file.outputStream().use { compress(Bitmap.CompressFormat.PNG,100,it) };recycle()
        }
        return FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
    }
    protected fun outputFile(name:String):Pair<File,Uri> {
        val file=File(File(context.cacheDir,"app-updates").apply { mkdirs() },"$prefix-$name").apply { writeBytes(byteArrayOf()) }
        locals.add(file)
        return file to FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
    }
    protected fun capture(label:String) {
        compose.waitForIdle();inst.waitForIdleSync();Thread.sleep(600)
        val folder=File(context.cacheDir,"account-isolation-evidence").apply { mkdirs() }
        var screenshot:Bitmap?=null
        repeat(3) { if(screenshot==null){screenshot=inst.uiAutomation.takeScreenshot();if(screenshot==null)Thread.sleep(250)} }
        val bitmap=checkNotNull(screenshot) { "Android did not provide a stable screenshot" }
        File(folder,"${javaClass.simpleName}-${testName.methodName}-$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
    }
    protected fun note(value:String) {
        val folder=File(context.cacheDir,"account-isolation-evidence").apply { mkdirs() }
        File(folder,"${javaClass.simpleName}-${testName.methodName}.txt").appendText(value+"\n")
    }
    @Before fun prepare()=runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("accountIsolation")=="true")
        require(context.packageName=="com.alicia.cloudstorage.phone.asyncisolationcheck")
        lab("reset");seed=lab("seed");prefix="account-"+System.nanoTime()
        val login=repo.login(base,identifier("receiver"),password)
        SessionStore(context).saveSession(login.token,login.refreshToken,base)
        val monitor=inst.addMonitor(ComponentActivity::class.java.name,null,false)
        try {
            val fd=inst.uiAutomation.executeShellCommand("am start -W -n "+ComponentName(context,ComponentActivity::class.java).flattenToString())
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
            host=inst.waitForMonitorWithTimeout(monitor,8000) as ComponentActivity
        } finally { inst.removeMonitor(monitor) }
        main {
            host.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            model=ViewModelProvider(host,MainViewModel.provideFactory(context))[MainViewModel::class.java]
            messageJob=model.viewModelScope.launch { model.messages.collect { messages.add(it) } }
            host.setContent { AliciaCloudTheme { Box(Modifier.widthIn(max=width.dp)) { AliciaCloudApp(model) } } }
        }
        await { !ui.isBooting && ui.currentUser?.id==id("receiver") && !ui.home.loading && ui.home.overview!=null };ready()
        Unit
    }
    @After fun finish() {
        runCatching { lab("reset") }
        if(::host.isInitialized && !host.isFinishing && !host.isDestroyed)runCatching { capture("end") }
        messageJob?.cancel()
        if(::host.isInitialized)main { host.finish() }
        inst.waitForIdleSync();locals.forEach { it.delete() }
    }
}
