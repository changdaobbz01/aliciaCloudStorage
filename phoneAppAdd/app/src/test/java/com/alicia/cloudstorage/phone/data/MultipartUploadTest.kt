package com.alicia.cloudstorage.phone.data

import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MultipartUploadTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun resumeUsesServerPartsAndChecksTheirSizesBeforeSending() = runBlocking {
        val file = files.newFile()
        val chunk = 4 * 1024 * 1024
        val tail = byteArrayOf(5, 2, 1)
        file.outputStream().use { it.write(ByteArray(chunk)); it.write(tail) }
        val status = """{"uploadToken":"t", "fileSize":${file.length()}, "chunkSize":$chunk, "totalChunks":2,
            "uploadedParts":[{"partNumber":1, "size":$chunk}], "status":"IN_PROGRESS"}"""
        MockWebServer().use { server ->
            fun reply(json: String) { server.enqueue(MockResponse().setBody(json)) }
            reply(status)
            reply("""{"partNumber":2, "size":3}""")
            reply("""{"id":9, "name":"sample", "size":${file.length()}, "type":"FILE"}""")
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            val transfer = MultipartUpload()
            val progress = mutableListOf<Long>()
            val node = transfer.upload(api, "Bearer fixture", file, "sample", 7, null, "digest", null) {
                progress += it.transferredBytes
            }
            assertEquals(9L, node.id)
            assertEquals(listOf(chunk.toLong(), file.length()), progress)
            assertEquals("/api/storage/files/multipart", server.takeRequest().path)
            val part = server.takeRequest()
            assertEquals("/api/storage/files/multipart/t/parts/2", part.path)
            assertArrayEquals(tail, part.body.readByteArray())
            assertEquals("/api/storage/files/multipart/t/complete", server.takeRequest().path)
            assertFalse("a completed upload cannot be canceled", transfer.requestCancel())
        }
    }

    @Test fun malformedReceiptStopsBeforeCompleteAndAllowsAbort() = runBlocking {
        val file = files.newFile().apply { writeBytes(byteArrayOf(1, 2)) }
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"uploadToken":"t", "fileSize":2, "chunkSize":4194304,
                "totalChunks":1, "uploadedParts":[], "status":"IN_PROGRESS"}"""))
            server.enqueue(MockResponse().setBody("""{"partNumber":1, "size":1}"""))
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            val transfer = MultipartUpload()
            val error = runCatching { transfer.upload(api, "Bearer fixture", file, "sample", null, null, "digest", null) {} }.exceptionOrNull()
            assertTrue(error is java.io.IOException)
            assertEquals(2, server.requestCount)
            assertTrue(transfer.requestCancel())
            server.enqueue(MockResponse().setBody("""{"message":"aborted"}"""))
            transfer.abort(api, "Bearer fixture")
            server.takeRequest()
            server.takeRequest()
            val abort = server.takeRequest()
            assertEquals("DELETE", abort.method)
            assertEquals("/api/storage/files/multipart/t", abort.path)
        }
    }
    @Test fun abortReconcilesAnAlreadyCommittedFile() = runBlocking {
        val file = files.newFile().apply { writeBytes(byteArrayOf(1)) }
        MockWebServer().use { server ->
            val inProgress = """{"uploadToken":"t", "fileSize":1, "chunkSize":4194304,
                "totalChunks":1, "uploadedParts":[], "status":"IN_PROGRESS"}"""
            server.enqueue(MockResponse().setBody(inProgress))
            server.enqueue(MockResponse().setBody("""{"partNumber":1, "size":1}"""))
            server.enqueue(MockResponse().setResponseCode(502))
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            val transfer = MultipartUpload()
            val failed = runCatching {
                transfer.upload(api, "Bearer fixture", file, "sample", null, null, "digest", null) {}
            }
            assertTrue(failed.exceptionOrNull() is ApiException)
            assertTrue(transfer.requestCancel())
            server.enqueue(MockResponse().setResponseCode(400))
            server.enqueue(MockResponse().setBody(inProgress.replace("IN_PROGRESS", "COMPLETED")))
            assertFalse(transfer.abort(api, "Bearer fixture"))
            assertEquals(5, server.requestCount)
        }
    }

}
