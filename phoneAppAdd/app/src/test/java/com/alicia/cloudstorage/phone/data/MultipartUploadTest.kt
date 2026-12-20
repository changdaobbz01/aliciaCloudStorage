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

    @Test fun largeFilesStayWithinTenThousandParts() {
        val gib = 1024L * 1024 * 1024
        assertEquals(4L * 1024 * 1024, multipartChunkSize(gib))
        for (size in listOf(40 * gib, 100 * gib, 1024 * gib)) {
            val chunk = multipartChunkSize(size)
            assertTrue((size - 1) / chunk + 1 <= 10_000)
            assertTrue(chunk < gib)
        }
    }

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

    @Test fun checkpointFailurePreventsCreatingRemoteParts() = runBlocking {
        val file = files.newFile().apply { writeBytes(byteArrayOf(1, 2)) }
        MockWebServer().use { server ->
            val transfer = MultipartUpload(saveCheckpoint = { throw java.io.IOException("disk unavailable") })
            val error = runCatching { transfer.upload(AliciaCloudServiceFactory().serviceFor(server.url("/").toString()),
                "Bearer fixture", file, "sample", null, null, "digest", null) {} }.exceptionOrNull()
            assertTrue(error is java.io.IOException)
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun restoredCheckpointOnlySendsServerMissingParts() = runBlocking {
        val chunk = 4 * 1024 * 1024
        val file = files.newFile().apply { writeBytes(ByteArray(chunk + 3)) }
        val attempt = "d225b39f-235d-452e-b168-072d74588a3a"
        val plan = MultipartUploadRequest(7, "sample", file.length(), null, chunk.toLong(), 2, "$attempt-digest")
        val restored = MultipartUploadCheckpoint(attempt, plan, "existing")
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"uploadToken":"existing","fileSize":${file.length()},"chunkSize":$chunk,"totalChunks":2,"uploadedParts":[{"partNumber":1,"size":$chunk}],"status":"IN_PROGRESS"}"""))
            server.enqueue(MockResponse().setBody("""{"partNumber":2,"size":3}"""))
            server.enqueue(MockResponse().setBody("""{"id":9,"name":"sample","size":${file.length()},"type":"FILE"}"""))
            val api = AliciaCloudServiceFactory().serviceFor(server.url("/").toString())
            val checkpoints = mutableListOf<MultipartUploadCheckpoint>()
            val transfer = MultipartUpload(restored) { checkpoints.add(it) }
            val status = transfer.status(api, "Bearer fixture")
            transfer.upload(api, "Bearer fixture", file, "sample", 7, null, "digest", status) {}
            assertEquals("GET", server.takeRequest().method)
            assertEquals("/api/storage/files/multipart/existing/parts/2", server.takeRequest().path)
            assertEquals("/api/storage/files/multipart/existing/complete", server.takeRequest().path)
            assertEquals(3, server.requestCount)
            assertTrue(checkpoints.all { it.attemptId == attempt && it.token == "existing" })
        }
    }

    @Test fun restoredCheckpointRejectsChangedSourceBeforeSending() = runBlocking {
        val file = files.newFile().apply { writeBytes(byteArrayOf(1)) }
        val attempt = "d225b39f-235d-452e-b168-072d74588a3a"
        val restored = MultipartUploadCheckpoint(attempt, MultipartUploadRequest(null, "sample", 1, null, 4194304, 1, "$attempt-old"), "existing")
        MockWebServer().use { server ->
            val transfer = MultipartUpload(restored)
            val error = runCatching { transfer.upload(AliciaCloudServiceFactory().serviceFor(server.url("/").toString()),
                "Bearer fixture", file, "sample", null, null, "changed", null) {} }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun failedCheckpointAlsoPreventsCreatingSessionDuringCancel() = runBlocking {
        val attempt = "d225b39f-235d-452e-b168-072d74588a3a"
        val restored = MultipartUploadCheckpoint(attempt, MultipartUploadRequest(null, "sample", 1, null, 4194304, 1, "$attempt-digest"), null)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"uploadToken":"t"}"""))
            val transfer = MultipartUpload(restored) { throw java.io.IOException("disk unavailable") }
            assertTrue(transfer.requestCancel())
            val error = runCatching { transfer.abort(AliciaCloudServiceFactory().serviceFor(server.url("/").toString()), "Bearer fixture") }.exceptionOrNull()
            assertTrue(error is java.io.IOException)
            assertEquals(0, server.requestCount)
        }
    }

}
