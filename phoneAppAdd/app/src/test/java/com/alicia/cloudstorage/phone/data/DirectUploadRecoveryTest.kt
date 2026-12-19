package com.alicia.cloudstorage.phone.data

import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class DirectUploadRecoveryTest {
    private val id = "d225b39f-235d-452e-b168-072d74588a3a"
    private val plan = DirectUploadPlan(null, "small.txt", 3, "application/octet-stream", "a".repeat(64))
    private fun checkpoint(cancel: Boolean = false) = MultipartUploadCheckpoint(id, null, null, true, plan, cancel)
    private fun status(value: String, node: Boolean = false) = """{"protocolVersion":1,"requestId":"$id","status":"$value","node":${if (node) """{"id":9,"name":"small.txt","size":3,"type":"FILE"}""" else "null"}}"""

    @Test fun restoredAttemptSendsTheOriginalHeaderAfterItsCheckpointIsSaved() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(status("READY")))
            server.enqueue(MockResponse().setBody("""{"id":9,"name":"small.txt","size":3,"type":"FILE"}"""))
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            var saved: MultipartUploadCheckpoint? = null
            val transfer = MultipartUpload(checkpoint()) { saved = it }
            val state = transfer.directStatus(api, "Bearer actor-a")
            val key = transfer.prepareDirect(plan, state != null)
            assertEquals(id, key); assertEquals(plan, saved!!.directRequest)
            api.uploadFile("Bearer actor-a", null, MultipartBody.Part.createFormData("file", "small.txt", byteArrayOf(1, 2, 3).toRequestBody()), key)
            val get = server.takeRequest(); val post = server.takeRequest()
            assertEquals("/api/storage/files/direct/$id", get.path)
            assertEquals(id, post.getHeader("X-Upload-Request-Id")); assertEquals("Bearer actor-a", post.getHeader("Authorization"))
            assertTrue(post.body.readUtf8().contains("small.txt"))
        }
    }

    @Test fun committedResultIsRecoveredWithoutPostingBytesAgain() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(status("COMPLETED", true)))
            val transfer = MultipartUpload(Gson().fromJson(Gson().toJson(checkpoint()), MultipartUploadCheckpoint::class.java))
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            assertEquals(9L, transfer.directStatus(api, "Bearer actor")!!.node!!.id)
            assertEquals(1, server.requestCount); assertEquals("GET", server.takeRequest().method)
        }
    }

    @Test fun legacyServerNeverMakesAnUnconfirmedPostReplayable() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            var saved: MultipartUploadCheckpoint? = null
            val transfer = MultipartUpload { saved = it }
            assertNull(transfer.directStatus(api, "Bearer actor"))
            assertNull(transfer.prepareDirect(plan, false)); assertFalse(transfer.canRetry)
            val restored = MultipartUpload(saved)
            try { restored.directStatus(api, "Bearer actor"); fail("Legacy uncertain uploads cannot be replayed") }
            catch (error: ApiException) { assertEquals(409, error.status) }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun serverFailureDoesNotSilentlyFallBackToUnsafeLegacyUpload() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"offline"}"""))
            val transfer = MultipartUpload()
            try { transfer.directStatus(AliciaCloudServiceFactory().serviceFor(server.url("/").toString()), "Bearer actor"); fail("Expected server failure") }
            catch (error: ApiException) { assertEquals(503, error.status) }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun restoredSupportedAttemptCannotDowngradeToALegacyServer() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            val transfer = MultipartUpload(checkpoint())
            try { transfer.directStatus(AliciaCloudServiceFactory().serviceFor(server.url("/").toString()), "Bearer actor"); fail("Expected unavailable protocol") }
            catch (error: ApiException) { assertEquals(404, error.status) }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun replacementContentNameAndDestinationCannotReuseTheAttempt() = runBlocking {
        val transfer = MultipartUpload(checkpoint())
        for (different in listOf(plan.copy(sha256 = "b".repeat(64)), plan.copy(fileName = "changed.txt"), plan.copy(parentId = 7), plan.copy(fileSize = 4))) {
            try { transfer.prepareDirect(different, true); fail("Changed plan was accepted") }
            catch (expected: IllegalArgumentException) { assertTrue(expected.message!!.contains("改变")) }
        }
    }

    @Test fun failedCancellationPersistsTheIntentAndRetriesTheSameDelete() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody(status("CANCELED")))
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            var saved: MultipartUploadCheckpoint? = null
            val transfer = MultipartUpload(checkpoint()) { saved = it }
            assertTrue(transfer.requestCancel())
            try { transfer.abort(api, "Bearer actor"); fail("Expected interrupted cancel") } catch (_: ApiException) { }
            assertTrue(saved!!.cancelRequested)
            val restored = MultipartUpload(Gson().fromJson(Gson().toJson(saved), MultipartUploadCheckpoint::class.java))
            assertTrue(restored.cancelPending); assertTrue(restored.abort(api, "Bearer actor"))
            repeat(2) { val request = server.takeRequest(); assertEquals("DELETE", request.method); assertEquals("/api/storage/files/direct/$id", request.path) }
        }
    }

    @Test fun cancellationAfterCommitReportsCompletedInsteadOfClaimingADeletion() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(status("COMPLETED", true)))
            val transfer = MultipartUpload(checkpoint()); transfer.requestCancel()
            assertFalse(transfer.abort(AliciaCloudServiceFactory().serviceFor(server.url("/").toString()), "Bearer actor"))
        }
    }

    @Test fun canceledOrUnavailableResultsCannotCreateAnotherFile() = runBlocking {
        for (value in listOf("CANCELED", "UNAVAILABLE")) MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(status(value)))
            try { MultipartUpload(checkpoint()).directStatus(AliciaCloudServiceFactory().serviceFor(server.url("/").toString()), "Bearer actor"); fail("Expected terminal result") }
            catch (error: Exception) { assertTrue(error is CancellationException || error is ApiException && error.status == 409) }
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun unpersistedCheckpointPreventsThePostFromStarting() = runBlocking {
        val transfer = MultipartUpload(checkpoint()) { throw IllegalStateException("isolated disk failure") }
        try { transfer.prepareDirect(plan, true); fail("Expected durable write failure") }
        catch (error: IllegalStateException) { assertEquals("isolated disk failure", error.message) }
    }
}
