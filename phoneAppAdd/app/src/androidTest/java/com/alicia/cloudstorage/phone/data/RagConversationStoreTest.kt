package com.alicia.cloudstorage.phone.data

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class RagConversationStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun aLateWriterCannotReplaceTheRestoredCheckpoint() = runBlocking {
        val scope = UUID.randomUUID().toString()
        val first = RagConversationStore(context, scope)
        first.claim()
        first.save(RagConversationCheckpoint(conversationId = "known", draft = "original", pendingMessage = "retry"))
        val restored = RagConversationStore(context, scope)
        assertEquals("retry", restored.claim().pendingMessage)
        restored.save(RagConversationCheckpoint(draft = "current"))
        first.save(RagConversationCheckpoint(conversationId = "late", draft = "stale"))
        val final = RagConversationStore(context, scope).claim()
        assertEquals("current", final.draft)
        assertNull(final.conversationId)
    }

    @Test fun checkpointsAreIsolatedByAccountAndService() = runBlocking {
        val suffix = UUID.randomUUID().toString()
        val a = RagConversationStore.scope(1, "https://api-$suffix/", "https://rag-$suffix/")
        val b = RagConversationStore.scope(2, "https://api-$suffix", "https://rag-$suffix")
        val otherService = RagConversationStore.scope(1, "https://other-$suffix", "https://rag-$suffix")
        val first = RagConversationStore(context, a)
        first.claim()
        first.save(RagConversationCheckpoint(conversationId = "only-a", draft = "private-input"))
        assertEquals("", RagConversationStore(context, b).claim().draft)
        assertNull(RagConversationStore(context, otherService).claim().conversationId)
        val returned = RagConversationStore(context, a)
        assertEquals("private-input", returned.claim().draft)
        returned.clearConversation()
        assertEquals("", RagConversationStore(context, a).claim().draft)
    }
}
