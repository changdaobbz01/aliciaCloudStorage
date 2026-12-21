package com.alicia.cloudstorage.phone.ui

import android.content.ContextWrapper
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.SessionStore
import com.alicia.cloudstorage.phone.data.StoredTransferRecord
import com.alicia.cloudstorage.phone.data.TransferHistoryPersistence
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Opt-in only: real ViewModel and HTTP, disposable app data, intercepted external activities.
 * Actual APK parsing, permission UI and installation are covered by the archived-package gate. */
class AppUpdateJourneyTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val store = ViewModelStore()
    private val server = MockWebServer()
    private val other = MockWebServer()
    private val started = AtomicBoolean()
    private val intents = CopyOnWriteArrayList<Intent>()
    @Volatile private var mode = "hold"
    private lateinit var model: MainViewModel
    private val files get() = File(context.cacheDir, "app-updates").listFiles().orEmpty()
    private fun main(action: () -> Unit) = inst.runOnMainSync(action)
    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
        while (!condition() && System.nanoTime() < end) Thread.sleep(25)
        assertTrue("Update journey condition timed out", condition())
    }
    private fun version(base: String, name: String = "9.9.9") = MockResponse().setHeader("Content-Type", "application/json")
        .setBody("""{"available":true,"versionName":"$name","releaseNotes":"local fixture","downloadUrl":"${base}update.apk"}""")

    @Before fun prepare() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("updateJourney") == "true")
        require(context.packageName == "com.alicia.cloudstorage.phone.updatejourney")
        other.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = version(other.url("/").toString(), "9.9.8")
        }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path != "/update.apk") return version(server.url("/").toString())
                started.set(true)
                return when (mode) {
                    "http503" -> MockResponse().setResponseCode(503)
                    "disconnect" -> MockResponse().setBody(Buffer().write(ByteArray(1024 * 1024) { 1 }))
                        .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                    else -> MockResponse().setBody("deliberately not an installable APK")
                        .setBodyDelay(2, TimeUnit.SECONDS)
                }
            }
        }
        server.start(); other.start()
        SessionStore(context).clearToken(server.url("/").toString().removeSuffix("/"))
        File(context.cacheDir, "app-updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        File(context.cacheDir, "app-updates/orphan-after-process-death.apk.part").writeText("incomplete")
        val activityContext = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) { intents.add(intent) }
        }
        val persistence = object : TransferHistoryPersistence {
            override suspend fun load(scopeKey: String, limit: Int) = emptyList<StoredTransferRecord>()
            override suspend fun upsert(record: StoredTransferRecord, limit: Int) = Unit
            override suspend fun replaceScope(scopeKey: String, records: List<StoredTransferRecord>) = Unit
            override suspend fun clearScope(scopeKey: String) = Unit
        }
        main {
            model = ViewModelProvider(store, object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    @Suppress("UNCHECKED_CAST")
                    return MainViewModel(AliciaRepository(), SessionStore(context), persistence,
                        server.url("/").toString().removeSuffix("/"), activityContext) as T
                }
            })[MainViewModel::class.java]
        }
        await { !model.uiState.value.isBooting && model.uiState.value.versionUpdate.updateAvailable }
        assertTrue("Cold start must remove interrupted update parts", files.isEmpty())
    }

    @After fun finish() {
        if (::model.isInitialized) main { store.clear() }
        runCatching { server.shutdown() }; runCatching { other.shutdown() }
    }

    @Test fun interruptedBodyIsRemovedAndHttpFailureCanRetry() {
        mode = "disconnect"
        main { model.openVersionUpdateDownload() }
        await { started.get() && !model.uiState.value.versionUpdate.downloading }
        assertTrue(files.isEmpty()); assertTrue(intents.isEmpty())
        started.set(false); mode = "http503"
        main { model.openVersionUpdateDownload() }
        await { started.get() && !model.uiState.value.versionUpdate.downloading }
        assertTrue(files.isEmpty()); assertTrue(model.uiState.value.versionUpdate.updateAvailable)
    }

    @Test fun logoutInvalidatesPendingDownloadEvenWithoutChangingTheServer() {
        main { model.openVersionUpdateDownload() }; await { started.get() }
        main { model.logout() }
        await { !model.uiState.value.versionUpdate.downloading }
        Thread.sleep(2500)
        assertTrue(intents.isEmpty()); assertTrue(files.isEmpty())
    }

    @Test fun serviceRoundTripCannotPublishOldDownloadOrClearTheNewUpdate() {
        val original = model.uiState.value.baseUrl
        main { model.openVersionUpdateDownload() }; await { started.get() }
        main { model.switchBaseUrl(other.url("/").toString()) }
        await { model.uiState.value.versionUpdate.latestVersionName == "9.9.8" }
        main { model.switchBaseUrl(original) }
        await { model.uiState.value.versionUpdate.latestVersionName == "9.9.9" }
        Thread.sleep(2500)
        assertEquals(original, model.uiState.value.baseUrl)
        assertFalse(model.uiState.value.versionUpdate.downloading)
        assertTrue(intents.isEmpty()); assertTrue(files.isEmpty())
        started.set(false); mode = "http503"
        main { model.openVersionUpdateDownload() }
        await { started.get() && !model.uiState.value.versionUpdate.downloading }
    }
}
