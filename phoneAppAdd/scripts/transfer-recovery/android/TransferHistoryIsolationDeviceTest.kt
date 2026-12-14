package com.alicia.cloudstorage.phone.ui

import androidx.test.platform.app.InstrumentationRegistry
import com.alicia.cloudstorage.phone.data.TransferHistoryStore
import com.alicia.cloudstorage.phone.data.transferHistoryScope
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class TransferHistoryIsolationDeviceTest {
    @Test fun accountAndServerHistoryStayIsolatedAfterReopening() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        require(context.packageName == "com.alicia.cloudstorage.phone.transfercheck")
        val store = TransferHistoryStore.create(context)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val base = "http://127.0.0.1:18765"
        val other = "http://127.0.0.1:18764"
        val keys = listOf(transferHistoryScope(base, 1001), transferHistoryScope(base, 1002), transferHistoryScope(other, 1001))
        fun coordinator() = TransferHistoryCoordinator(store, scope, 600, onPersistenceFailure = { throw AssertionError(it) })
        var history = coordinator()
        try {
            keys.forEach { store.clearScope(it) }
            assertTrue(history.activate(base, 1001).isEmpty())
            val original = TransferTask(71001, TransferKind.DOWNLOAD, TransferItemKind.FILE, "account-a.bin", TransferStatus.COMPLETED,
                sourceNodeIds = listOf(11), transferredBytes = 1024, totalBytes = 1024, progressPercent = 100)
            history.persist(original, immediate = true)
            withTimeout(5000) { while (store.load(keys[0], 600).isEmpty()) delay(30) }
            assertTrue(history.activate(base, 1002).isEmpty())
            history.persist(original.copy(id = 71002, title = "account-b.bin"), immediate = true)
            withTimeout(5000) { while (store.load(keys[1], 600).isEmpty()) delay(30) }
            assertTrue(history.activate(other, 1001).isEmpty())
            history.persist(original.copy(id = 71003, title = "other-server.bin"), immediate = true)
            withTimeout(5000) { while (store.load(keys[2], 600).isEmpty()) delay(30) }
            history.close()
            history = coordinator()
            assertEquals(listOf("account-a.bin"), history.activate(base, 1001).map { it.title })
            assertEquals(listOf("account-b.bin"), history.activate(base, 1002).map { it.title })
            assertEquals(listOf("other-server.bin"), history.activate(other, 1001).map { it.title })
            history.clearActive()
            assertEquals(listOf("account-a.bin"), history.activate(base, 1001).map { it.title })
            assertEquals(listOf("account-b.bin"), history.activate(base, 1002).map { it.title })
            android.util.Log.i("TransferHistoryCheck", "account-a=71001 account-b=71002 other-server=71003 reopen=isolated clear=isolated")
        } finally {
            history.close()
            scope.cancel()
            keys.forEach { store.clearScope(it) }
        }
        Unit
    }
}
