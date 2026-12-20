package com.alicia.cloudstorage.phone.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

internal fun multipartChunkSize(fileSize: Long): Long {
    require(fileSize > 0) { "文件大小必须大于 0。" }
    return maxOf(4L * 1024 * 1024, (fileSize - 1) / 10_000 + 1)
}

data class MultipartUploadRequest(
    val parentId: Long?,
    val fileName: String,
    val fileSize: Long,
    val contentType: String?,
    val chunkSize: Long,
    val totalChunks: Int,
    val fingerprint: String,
)

data class MultipartPart(val partNumber: Int, val size: Long)

data class MultipartStatus(
    val uploadToken: String,
    val fileSize: Long,
    val chunkSize: Long,
    val totalChunks: Int,
    val uploadedParts: List<MultipartPart>,
    val status: String,
)

data class DirectUploadPlan(val parentId: Long?, val fileName: String, val fileSize: Long, val contentType: String, val sha256: String) {
    fun isValid() = parentId?.let { it > 0L } != false && !fileName.isNullOrBlank() && fileName.length <= 255 &&
        fileSize in 0..20L * 1024 * 1024 && !contentType.isNullOrBlank() && contentType.length <= 255 &&
        sha256?.matches(Regex("[a-f0-9]{64}")) == true
}

data class DirectUploadStatus(val protocolVersion: Int, val requestId: String, val status: String, val node: StorageNode?)

data class MultipartUploadCheckpoint(val attemptId: String, val request: MultipartUploadRequest?, val token: String?,
    val directStarted: Boolean = false, val directRequest: DirectUploadPlan? = null, val cancelRequested: Boolean = false)
data class UploadRecovery(val parentId: Long?, val checkpoint: MultipartUploadCheckpoint? = null)

// One instance per transfer row. The create request is repeatable even if its response was lost.
internal class MultipartUpload(
    restored: MultipartUploadCheckpoint? = null,
    private val saveCheckpoint: suspend (MultipartUploadCheckpoint) -> Unit = {},
) {
    private val attemptId = restored?.let { UUID.fromString(it.attemptId) } ?: UUID.randomUUID()
    @Volatile private var request: MultipartUploadRequest? = restored?.request
    @Volatile private var token: String? = restored?.token
    private suspend fun checkpoint() = saveCheckpoint(MultipartUploadCheckpoint(attemptId.toString(), request, token, directStarted, directRequest, cancelRequested))
    @Volatile private var cancelRequested = restored?.cancelRequested == true
    private var completing = false
    @Volatile private var directStarted = restored?.directStarted == true
    @Volatile private var directRequest = restored?.directRequest
    suspend fun markDirectStarted() { directStarted = true; checkpoint() }

    val started get() = request != null || directRequest != null
    val multipartStarted get() = request != null
    val canRetry get() = !directStarted || directRequest != null
    val cancelPending get() = cancelRequested

    suspend fun directStatus(api: AliciaCloudService, auth: String): DirectUploadStatus? {
        if (multipartStarted) return null
        if (!canRetry) throw ApiException("上次上传结果尚未确认，请先到原目录核对文件，再新建上传任务。", 409)
        val response = api.directUploadStatus(auth, attemptId.toString())
        // A server without the protocol keeps the conservative, non-replayable legacy behavior.
        if (response.code() == 404 && directRequest == null) return null
        val state = response.requireBodyWithCloudError("读取上传结果失败，请联网后重试。")
        check(state.protocolVersion == 1 && state.requestId == attemptId.toString()) { "上传结果与当前任务不一致。" }
        when (state.status) {
            "READY" -> Unit
            "COMPLETED" -> checkNotNull(state.node) { "上传结果缺少文件信息。" }
            "CANCELED" -> throw CancellationException("该上传任务已取消。")
            "UNAVAILABLE" -> throw ApiException("原上传已完成，但文件已移动或删除，请核对文件列表。", 409)
            else -> throw IOException("上传状态无法确认，请稍后重试。")
        }
        return state
    }

    suspend fun prepareDirect(plan: DirectUploadPlan, supported: Boolean): String? {
        require(plan.isValid()) { "上传文件信息不正确。" }
        require(directRequest == null || directRequest == plan) { "源文件内容、名称或目标目录已改变，请新建上传任务。" }
        checkCancellation()
        if (supported) directRequest = plan
        directStarted = true
        checkpoint() // Persist the same request id and immutable file plan before POST.
        checkCancellation()
        return attemptId.toString().takeIf { supported }
    }

    @Synchronized fun requestCancel(): Boolean {
        if (completing) return false
        cancelRequested = true
        return true
    }

    fun checkCancellation() {
        if (cancelRequested) throw CancellationException("已取消上传。")
    }

    @Synchronized private fun beginComplete() {
        checkCancellation()
        completing = true
    }

    @Synchronized private fun endComplete() { completing = false }

    suspend fun status(api: AliciaCloudService, auth: String): MultipartStatus? = token?.let {
        api.multipartStatus(auth, it).requireBodyWithCloudError("读取分片上传进度失败。")
    }

    // A rejected abort may mean an earlier completion already committed its node.
    suspend fun abort(api: AliciaCloudService, authorization: String): Boolean {
        if (directRequest != null) {
            checkpoint()
            val state = api.cancelDirectUpload(authorization, attemptId.toString())
                .requireBodyWithCloudError("取消尚未完成，请联网重试。")
            check(state.protocolVersion == 1 && state.requestId == attemptId.toString())
            return when (state.status) {
                "CANCELED" -> true
                "COMPLETED", "UNAVAILABLE" -> false
                else -> throw IOException("取消结果尚未确认，请联网重试。")
            }
        }
        val created = request ?: return true
        checkpoint()
        val uploadToken = token ?: api.createMultipart(authorization, created)
            .requireBodyWithCloudError("未能确认待取消的上传会话。").uploadToken.also { token = it }
        checkpoint()
        try {
            api.abortMultipart(authorization, uploadToken).requireBodyWithCloudError("取消尚未完成，请联网重试。")
            return true
        } catch (error: ApiException) {
            if (error.status == 400 && status(api, authorization)?.status == "COMPLETED") return false
            throw error
        }
    }

    suspend fun upload(
        api: AliciaCloudService, authorization: String, file: File, fileName: String,
        parentId: Long?, mime: String?, sha256: String, resume: MultipartStatus?, onProgress: (TransferProgress) -> Unit,
    ): StorageNode {
        val size = file.length()
        // Keep existing recovery plans stable; enlarge new plans only when needed.
        val chunk = request?.chunkSize ?: multipartChunkSize(size)
        val count = (size - 1) / chunk + 1
        require(count in 1..10000) { "文件超过分片上传大小上限。" }
        val plan = MultipartUploadRequest(parentId, fileName, size, mime, chunk, count.toInt(), "$attemptId-$sha256")
        require(request == null || request == plan) { "源文件已改变，请取消旧任务并重新选择文件。" }
        checkCancellation()
        request = plan
        // Durably record the idempotent create request before it can reach the server.
        checkpoint()
        val existing = token
        val state = resume ?: api.createMultipart(authorization, plan).requireBodyWithCloudError("创建上传会话失败。")
        check(state.uploadToken.isNotBlank() && (existing == null || existing == state.uploadToken))
        token = state.uploadToken
        checkpoint()
        check(state.status == "IN_PROGRESS") { "原上传会话已关闭，请重新选择文件。" }
        check(state.fileSize == size && state.chunkSize == chunk && state.totalChunks == plan.totalChunks)
        fun partSize(number: Int) = minOf(chunk, size - (number - 1L) * chunk)
        endComplete() // A status read has confirmed that the server is still accepting parts.
        val received = state.uploadedParts.associateBy { it.partNumber }
        check(received.size == state.uploadedParts.size && received.all { (n, part) ->
            n in 1..plan.totalChunks && part.size == partSize(n)
        }) { "服务端分片进度与源文件不一致。" }
        var confirmed = received.values.sumOf { it.size }
        onProgress(TransferProgress(confirmed, size))
        RandomAccessFile(file, "r").use { input ->
            for (number in 1..plan.totalChunks) {
                currentCoroutineContext().ensureActive()
                checkCancellation()
                if (number in received) continue
                val bytes = ByteArray(partSize(number).toInt())
                input.seek((number - 1L) * chunk)
                input.readFully(bytes)
                val ack = api.uploadMultipartPart(authorization, state.uploadToken, number,
                    bytes.toRequestBody("application/octet-stream".toMediaType()))
                    .requireBodyWithCloudError("上传第 ${number} 个分片失败。")
                if (ack.partNumber != number || ack.size != bytes.size.toLong()) {
                    throw IOException("分片回执与发送内容不一致。")
                }
                confirmed += ack.size
                onProgress(TransferProgress(confirmed, size))
            }
        }
        beginComplete()
        return try {
            api.completeMultipart(authorization, state.uploadToken).requireBodyWithCloudError("合并分片失败。")
        } catch (error: ApiException) {
            endComplete()
            throw error
        }
    }
}
