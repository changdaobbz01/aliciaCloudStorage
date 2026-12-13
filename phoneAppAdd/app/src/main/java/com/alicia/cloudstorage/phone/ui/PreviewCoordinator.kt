package com.alicia.cloudstorage.phone.ui

import android.content.Context
import com.alicia.cloudstorage.phone.data.AliciaRepository
import com.alicia.cloudstorage.phone.data.StorageNode
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Owns preview work and files within the MainViewModel's existing state and lifecycle. */
internal class PreviewCoordinator(
    private val appContext: Context,
    private val repository: AliciaRepository,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<AppUiState>,
    private val authenticatedSession: () -> AuthSession?,
    private val isSessionCurrent: (AuthSession) -> Boolean,
    private val emitMessage: (String) -> Unit,
    private val handleError: (Throwable, Boolean) -> Unit,
) {
    private var currentPreviewCacheFile: File? = null
    private var previewRequestGeneration = 0L
    private var previewJob: Job? = null

    fun previewFile(node: StorageNode) {
        val session = authenticatedSession() ?: return
        val previewKind = resolvePreviewKind(node)

        if (previewKind == null) {
            emitMessage("当前文件类型暂不支持内置预览，请先下载。")
            return
        }

        if (previewKind == PreviewKind.TEXT && node.size > MAX_TEXT_PREVIEW_BYTES) {
            emitMessage("文本文件超过 2 MB，先下载查看会更稳。")
            return
        }

        invalidatePreviewRequest()
        uiState.update { state ->
            state.copy(
                preview = FilePreviewState(
                    visible = true,
                    loading = true,
                    fileName = node.name,
                    kind = previewKind,
                ),
            )
        }

        val generation = previewRequestGeneration
        fun isCurrentRequest() = generation == previewRequestGeneration &&
            isSessionCurrent(session) && uiState.value.preview.visible
        previewJob = scope.launch {
            var ownedCacheFile: File? = null
            try {
                val previewState = when (previewKind) {
                    PreviewKind.TEXT -> {
                        val file = repository.downloadFileViaSignedUrl(
                            baseUrl = session.baseUrl,
                            token = session.token,
                            fileId = node.id,
                        )
                        FilePreviewState(
                            visible = true,
                            loading = false,
                            fileName = file.fileName,
                            kind = previewKind,
                            textContent = decodePreviewText(file.bytes, file.contentType),
                        )
                    }

                    PreviewKind.PDF -> {
                        val previewFile = repository.cachePreviewFileViaSignedUrl(
                            context = appContext,
                            baseUrl = session.baseUrl,
                            token = session.token,
                            fileId = node.id,
                        )
                        ownedCacheFile = File(previewFile.localPath)
                        FilePreviewState(
                            visible = true,
                            loading = false,
                            fileName = previewFile.fileName,
                            kind = previewKind,
                            localFilePath = previewFile.localPath,
                        )
                    }

                    PreviewKind.IMAGE,
                    PreviewKind.VIDEO,
                    PreviewKind.AUDIO,
                    -> {
                        val access = repository.fetchInlineFileAccessUrl(
                            baseUrl = session.baseUrl,
                            token = session.token,
                            fileId = node.id,
                        )
                        FilePreviewState(
                            visible = true,
                            loading = false,
                            fileName = access.fileName ?: node.name,
                            kind = previewKind,
                            previewUrl = access.url,
                        )
                    }
                }
                if (!isCurrentRequest()) return@launch
                currentPreviewCacheFile = ownedCacheFile
                ownedCacheFile = null
                uiState.update { state ->
                    state.copy(preview = previewState)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!isCurrentRequest()) return@launch
                uiState.update { state ->
                    state.copy(
                        preview = FilePreviewState(
                            visible = true,
                            loading = false,
                            fileName = node.name,
                            kind = previewKind,
                            error = error.mobileReadableMessage(),
                        ),
                    )
                }
                handleError(error, false)
            } finally {
                ownedCacheFile?.delete()
                if (generation == previewRequestGeneration) previewJob = null
            }
        }
    }

    fun closePreview() {
        invalidatePreviewRequest()
        uiState.update { state -> state.copy(preview = FilePreviewState()) }
    }

    private fun clearPreviewArtifacts() {
        currentPreviewCacheFile?.takeIf(File::exists)?.delete()
        currentPreviewCacheFile = null
    }

    fun invalidatePreviewRequest() {
        previewRequestGeneration += 1L
        previewJob?.cancel()
        previewJob = null
        clearPreviewArtifacts()
    }
}
