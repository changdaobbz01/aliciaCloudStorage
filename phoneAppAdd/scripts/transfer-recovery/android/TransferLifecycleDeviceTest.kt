package com.alicia.cloudstorage.phone.ui
import android.content.ComponentName
import android.os.ParcelFileDescriptor
import android.os.Process
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.Random

class TransferLifecycleDeviceTest {
 @org.junit.Before fun isolatedOnly() {
  org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("transferRecovery")=="true")
  require(InstrumentationRegistry.getInstrumentation().targetContext.packageName=="com.alicia.cloudstorage.phone.transfercheck")
 }
 private val inst=InstrumentationRegistry.getInstrumentation()
 private val context=inst.targetContext
 private val base="http://127.0.0.1:18765"
 private val token="isolated-device"
 private fun lab(action:String)=JSONObject(URL("$base/lab/$action").readText())
 private fun write(name:String,value:JSONObject){File(context.filesDir,"lifecycle-$name.json").writeText(value.toString())}
 private fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
 private fun host():ComponentActivity {
  val monitor=inst.addMonitor(ComponentActivity::class.java.name,null,false)
  try {
   val fd=inst.uiAutomation.executeShellCommand("am start -W -f 0x10008000 -n "+ComponentName(context,ComponentActivity::class.java).flattenToString())
   ParcelFileDescriptor.AutoCloseInputStream(fd).use{it.readBytes()}
   return inst.waitForMonitorWithTimeout(monitor,8000) as ComponentActivity
  } finally {inst.removeMonitor(monitor)}
 }
 private suspend fun tap(label:String) {
  write("last-action",JSONObject().put("tap",label))
  fun find(n:AccessibilityNodeInfo?):AccessibilityNodeInfo? {
   if(n==null)return null
   if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
   for(i in 0 until n.childCount)find(n.getChild(i))?.let{return it}
   return null
  }
  withTimeout(12000){while(true){var n=find(inst.uiAutomation.rootInActiveWindow);while(n!=null&&!n.isClickable)n=n.parent;if(n?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true)break;delay(100)}}
 }
 private suspend fun chooseDocument(name:String) {
  tap("显示根目录");tap("下载内容");tap("搜索")
  fun edit(n:AccessibilityNodeInfo?):AccessibilityNodeInfo? {
   if(n==null)return null
   if(n.isEditable)return n
   for(i in 0 until n.childCount)edit(n.getChild(i))?.let{return it}
   return null
  }
  withTimeout(6000){while(true){val n=edit(inst.uiAutomation.rootInActiveWindow);if(n!=null){n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,android.os.Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,name)});break};delay(100)}}
  edit(inst.uiAutomation.rootInActiveWindow)?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
  fun result(n:AccessibilityNodeInfo?):AccessibilityNodeInfo? {
   if(n==null)return null
   if(!n.isEditable && n.text?.toString()==name && n.viewIdResourceName=="android:id/title")return n
   for(i in 0 until n.childCount)result(n.getChild(i))?.let{return it}
   return null
  }
  // A search suggestion and the file row can have the same text; never click the search input.
  withTimeout(15000){while(true){
   val root=inst.uiAutomation.rootInActiveWindow
   if(root?.packageName?.toString()==context.packageName)break
   var n=result(root);while(n!=null&&!n.isClickable)n=n.parent
   n?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
   delay(500)
  }}
 }
 @Test fun uploadAcrossLifecycle()=runBlocking {
  require(context.packageName=="com.alicia.cloudstorage.phone.transfercheck")
  val mode=InstrumentationRegistry.getArguments().getString("lifecycleMode")!!
  val repo=AliciaRepository();val store=SessionStore(context);store.saveSession(token,"isolated-refresh",base)
  val folder=repo.createFolder(base,token,null,"lifecycle-$mode-${System.nanoTime()}").id
  val file=File(File(context.cacheDir,"app-updates").apply{mkdirs()},"lifecycle-$mode-${System.nanoTime()}.bin")
  val random=Random(6927);file.outputStream().use{out->val b=ByteArray(65536);repeat(384){random.nextBytes(b);out.write(b)};out.write(7)}
  val expected=sha(file.readBytes());val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
  val vm=withContext(Dispatchers.Main){MainViewModel(repo,store,TransferHistoryStore.create(context),base,context)}
  val activity=host();withContext(Dispatchers.Main){activity.setContent{AliciaCloudTheme{AliciaCloudApp(vm)}}}
  withTimeout(20000){vm.uiState.first{!it.isBooting&&it.authToken==token}}
  var downloadDetails:JSONObject?=null
  if(mode=="kill") {
   lab("normal")
   val small=File(file.parentFile,"lifecycle-download-source.bin").apply{writeBytes(ByteArray(65537){(it%251).toByte()})}
   val source=repo.uploadFile(context,base,token,folder,FileProvider.getUriForFile(context,context.packageName+".fileprovider",small),MultipartUpload())!!
   val selected=CompletableDeferred<Uri?>()
   val picker=withContext(Dispatchers.Main){activity.activityResultRegistry.register("lifecycle-save",ActivityResultContracts.CreateDocument("application/octet-stream")){selected.complete(it)}}
   withContext(Dispatchers.Main){picker.launch("lifecycle-expired-${System.nanoTime()}.bin")};tap("保存")
   val out=withTimeout(15000){selected.await()}!!
   context.contentResolver.takePersistableUriPermission(out,Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
   lab("download");withContext(Dispatchers.Main){vm.downloadFileToUri(source,out)}
   val failed=withTimeout(15000){vm.uiState.first{state->state.transfers.any{it.kind==TransferKind.DOWNLOAD&&it.destinationUri==out&&it.status==TransferStatus.FAILED}}}.transfers.single{it.destinationUri==out}
   context.contentResolver.releasePersistableUriPermission(out,Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
   val display=context.contentResolver.query(out,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)!!.use{it.moveToFirst();it.getString(0)}
   downloadDetails=JSONObject().put("displayName",display).put("taskId",failed.id).put("sourceNodeId",source.id).put("sha256",sha(small.readBytes())).put("destinationUri",out.toString())
   withContext(Dispatchers.Main){picker.unregister()}
  }
  lab("pause");withContext(Dispatchers.Main){vm.openTransferPanel(TransferPanelTab.UPLOADS);vm.uploadDocumentsToFolder(listOf(uri),folder)}
  withTimeout(30000){while(!lab("status").optBoolean("waiting"))delay(100)}
  val task=vm.uiState.value.transfers.single{it.title==file.name}
  val details=JSONObject().put("mode",mode).put("pid",Process.myPid()).put("folder",folder).put("title",file.name).put("sha256",expected).put("taskId",task.id).put("sourceUri",uri.toString()).put("uploadToken",lab("status").getString("token"))
  if(downloadDetails!=null)details.put("download",downloadDetails)
  context.getSharedPreferences("lifecycle",0).edit().putString("upload",details.toString()).commit()
  // Wait for the existing history debounce before the external driver terminates this process.
  delay(1000);write("ready",details)
  if(mode=="kill") {withTimeout(180000){while(true)delay(1000)}}
  try {
   withTimeout(60000){vm.uiState.first{s->s.transfers.any{it.id==task.id&&it.status==TransferStatus.COMPLETED}}}
   val node=repo.fetchStorageNodes(base,token,parentId=folder,keyword="",filter=StorageNodeFilter.ALL).items.single()
   val actual=sha(repo.downloadFile(base,token,node.id).bytes);assertEquals(expected,actual)
   assertEquals("[1,2,3,4,5,6,7]",lab("status").getJSONArray("sent").toString())
   write("done",details.put("complete",true).put("actualSha256",actual))
  } finally {withContext(Dispatchers.Main){vm.viewModelScope.cancel();activity.finish()}}
  Unit
 }
 @Test fun inspectRestartedUpload()=runBlocking {
  val details=JSONObject(context.getSharedPreferences("lifecycle",0).getString("upload",null)!!)
  assertNotEquals(details.getInt("pid"),Process.myPid())
  val repo=AliciaRepository();val vm=withContext(Dispatchers.Main){MainViewModel(repo,SessionStore(context),TransferHistoryStore.create(context),base,context)}
  val activity=host();withContext(Dispatchers.Main){activity.setContent{AliciaCloudTheme{AliciaCloudApp(vm)}}}
  try {
   withTimeout(20000){vm.uiState.first{!it.isBooting&&it.authToken==token}}
   val row=vm.uiState.value.transfers.single{it.id==details.getLong("taskId")}
   val service=AliciaCloudServiceFactory().serviceFor(base)
   val state=service.multipartStatus("Bearer $token",details.getString("uploadToken")).body()!!
   val leftover=context.cacheDir.listFiles().orEmpty().count{it.name.startsWith("alicia-upload-")&&it.name.endsWith(".tmp")}
   val result=JSONObject().put("oldPid",details.getInt("pid")).put("newPid",Process.myPid()).put("status",row.status.name).put("retryLabel",row.toDisplayState().retryLabel).put("canRetryUpload",row.canRetryUpload).put("temporarySnapshots",leftover).put("multipartStatus",state.status).put("retainedParts",state.uploadedParts.size).put("visibleNodes",repo.fetchStorageNodes(base,token,parentId=details.getLong("folder"),keyword="",filter=StorageNodeFilter.ALL).items.size)
   val fixed=InstrumentationRegistry.getArguments().getString("expectRecovery")=="true"
   val action=InstrumentationRegistry.getArguments().getString("recoveryAction")?:"resume"
   suspend fun capture(label:String) {
    delay(1800)
    withContext(Dispatchers.Main){check(activity.hasWindowFocus()){ "Test activity must own the captured window" }}
    val dir=File(context.cacheDir,"lifecycle-evidence").apply{mkdirs()}
    inst.uiAutomation.takeScreenshot()!!.let{bitmap->File(dir,"$action-$label.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
   }
   withContext(Dispatchers.Main){vm.openTransferPanel(TransferPanelTab.UPLOADS)}
   if(fixed){assertTrue(row.canRetryUpload);assertEquals(0,leftover);capture("upload-restored")}
   else{assertFalse(row.canRetryUpload);assertTrue(leftover>0);assertEquals("IN_PROGRESS",state.status);assertEquals(1,state.uploadedParts.size)}
   if(fixed) {
    if(action=="cancel") {
     File(context.cacheDir,"app-updates/${details.getString("title")}").delete()
     tap("取消任务")
     withTimeout(15000){vm.uiState.first{s->s.transfers.any{it.id==row.id&&it.status==TransferStatus.CANCELED}}}
     val canceled=service.multipartStatus("Bearer $token",details.getString("uploadToken")).body()!!
     assertEquals("ABORTED",canceled.status);assertTrue(canceled.uploadedParts.isEmpty())
     assertNull(vm.uiState.value.transfers.single{it.id==row.id}.uploadRecovery)
     result.put("oldMultipartAfterRecovery",canceled.status).put("remainingParts",canceled.uploadedParts.size)
    } else {
     if(action=="reselect") {
      val replacement="lifecycle-replacement-${System.nanoTime()}.bin"
      val selected=CompletableDeferred<Uri?>()
      val picker=withContext(Dispatchers.Main){activity.activityResultRegistry.register("replacement-file",ActivityResultContracts.CreateDocument("application/octet-stream")){selected.complete(it)}}
      withContext(Dispatchers.Main){picker.launch(replacement)};tap("保存")
      val uri=withTimeout(15000){selected.await()}!!
      context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
      val original=File(context.cacheDir,"app-updates/${details.getString("title")}")
      context.contentResolver.openOutputStream(uri,"wt")!!.use{out->original.inputStream().use{it.copyTo(out)}}
      assertTrue(original.delete())
      withContext(Dispatchers.Main){picker.unregister()}
      tap("重试");delay(700);chooseDocument(replacement)
      result.put("replacementUri",uri.toString()).put("replacementDisplayName",replacement)
     } else tap("重试")
     withTimeout(45000){vm.uiState.first{s->s.transfers.any{it.id==row.id&&it.status==TransferStatus.COMPLETED}}}
     val task=vm.uiState.value.transfers.single{it.id==row.id}
     val nodes=repo.fetchStorageNodes(base,token,parentId=details.getLong("folder"),keyword="",filter=StorageNodeFilter.ALL).items
     val node=nodes.single{it.name==task.title};assertEquals(details.getString("sha256"),sha(repo.downloadFile(base,token,node.id).bytes))
     assertEquals(2,nodes.size)
     if(action=="resume")assertEquals("[1,2,3,4,5,6,7]",lab("status").getJSONArray("sent").toString())
     else {
      val old=service.multipartStatus("Bearer $token",details.getString("uploadToken")).body()!!
      assertEquals("ABORTED",old.status);assertTrue(old.uploadedParts.isEmpty());assertEquals(1,lab("status").getInt("aborts"))
     }
     assertNull(task.uploadRecovery)
     result.put("uploadedSha256",details.getString("sha256")).put("uploadedName",task.title).put("duplicateFiles",false)
    }
    capture("upload-recovered")
   }
   if(details.has("download")) {
    val d=details.getJSONObject("download");val id=d.getLong("taskId")
    if(!fixed) {
     withContext(Dispatchers.Main){vm.retryDownloadTransfer(id)}
     withTimeout(5000){while(!vm.uiState.value.transfers.single{it.id==id}.errorMessage.orEmpty().contains("权限已失效"))delay(50)}
     result.put("downloadPermissionFailure",vm.uiState.value.transfers.single{it.id==id}.errorMessage)
    } else {
     withContext(Dispatchers.Main){vm.openTransferPanel(TransferPanelTab.DOWNLOADS)}
     capture("expired-download")
     tap("重试");delay(800)
     // The product row itself opens the system save picker; no test-only product callback is used.
     tap("保存")
     withTimeout(20000){vm.uiState.first{s->s.transfers.any{it.id==id&&it.status==TransferStatus.COMPLETED}}}
     val downloaded=vm.uiState.value.transfers.single{it.id==id}
     assertNotEquals(d.getString("destinationUri"),downloaded.destinationUri.toString())
     val actual=sha(context.contentResolver.openInputStream(downloaded.destinationUri!!)!!.use{it.readBytes()})
     assertEquals(d.getString("sha256"),actual)
     result.put("downloadedSha256",actual).put("reselectedDestination",downloaded.destinationUri.toString())
     capture("download-recovered")
     android.provider.DocumentsContract.deleteDocument(context.contentResolver,downloaded.destinationUri!!)
    }
    result.put("expiredDestination",d.getString("destinationUri")).put("expiredDisplayName",d.getString("displayName"))
   }
   write("restored",result)

  } finally {withContext(Dispatchers.Main){vm.viewModelScope.cancel();activity.finish()}}
  Unit
 }
 @Test fun pickerResultIsBoundToItsTaskAndAccountService()=runBlocking {
  val store=TransferHistoryStore.create(context)
  fun record(scope:String,id:Long)=StoredTransferRecord(scope,id,"DOWNLOAD","FILE","scope-check.bin","FAILED",listOf(7),null,"content://invalid.transfer.test/missing",0,10,0,null,"权限已失效",System.currentTimeMillis())
  val other="http://127.0.0.1:18766"
  val keys=listOf(transferHistoryScope(base,87),transferHistoryScope(base,88),transferHistoryScope(other,87))
  keys.forEachIndexed{i,key->store.upsert(record(key,998877L+i),600)}
  SessionStore(context).saveSession(token,"isolated-refresh",base)
  val vm=withContext(Dispatchers.Main){MainViewModel(AliciaRepository(),SessionStore(context),store,base,context)}
  val activity=host();withContext(Dispatchers.Main){activity.setContent{AliciaCloudTheme{AliciaCloudApp(vm)}}}
  try {
   withTimeout(20000){vm.uiState.first{!it.isBooting&&it.authToken==token}}
   val original=vm.uiState.value.transfers.single{it.id==998877L}.destinationUri
   val file=File(File(context.cacheDir,"app-updates").apply{mkdirs()},"scope-output.bin").apply{writeText("unchanged")}
   val uri=FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
   val first=withContext(Dispatchers.Main){vm.beginTransferRetry(998877L)}!!
   val second=withContext(Dispatchers.Main){vm.beginTransferRetry(998877L)}!!
   withContext(Dispatchers.Main){vm.finishTransferRetry(first,uri);vm.finishTransferRetry(second,null)}
   assertEquals(original,vm.uiState.value.transfers.single{it.id==998877L}.destinationUri)
   val changed=withContext(Dispatchers.Main){vm.beginTransferRetry(998877L)}!!
   withContext(Dispatchers.Main){vm.updateBaseUrl(other);vm.finishTransferRetry(changed,uri)}
   assertEquals(original,vm.uiState.value.transfers.single{it.id==998877L}.destinationUri)
   withContext(Dispatchers.Main){vm.updateBaseUrl(base)}
   val pending=withContext(Dispatchers.Main){vm.beginTransferRetry(998877L)}!!
   withContext(Dispatchers.Main){vm.switchBaseUrl(other)}
   withTimeout(10000){vm.uiState.first{it.authToken==null&&it.baseUrl==other}}
   withContext(Dispatchers.Main){vm.finishTransferRetry(pending,uri)}
   assertTrue(vm.uiState.value.transfers.isEmpty())
   assertEquals(listOf(998878L),store.load(keys[1],600).map{it.taskId})
   assertEquals(listOf(998879L),store.load(keys[2],600).map{it.taskId})
   write("scope-check",JSONObject().put("oldPickerIgnored",true).put("closedPickerIgnored",true).put("changedServiceIgnored",true).put("otherAccountAndServiceRowsPreserved",true))
   file.delete()
  } finally {
   withContext(Dispatchers.Main){vm.viewModelScope.cancel();activity.finish()}
   keys.forEach{store.clearScope(it)}
   SessionStore(context).saveSession(token,"isolated-refresh",base)
  }
  Unit
 }

}
