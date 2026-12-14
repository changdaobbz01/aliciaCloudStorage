package com.alicia.cloudstorage.phone.ui

import android.net.Uri
import com.alicia.cloudstorage.phone.data.UploadRecovery

enum class TransferPanelTab {
    DOWNLOADS,
    UPLOADS,
}

enum class TransferKind {
    DOWNLOAD,
    UPLOAD,
}

enum class TransferItemKind {
    FILE,
    ARCHIVE,
}

enum class TransferStatus {
    QUEUED,
    PREPARING,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELED,
}

data class TransferTask(
    val id: Long,
    val kind: TransferKind,
    val itemKind: TransferItemKind,
    val title: String,
    val status: TransferStatus,
    val sourceNodeIds: List<Long> = emptyList(),
    val sourceUri: Uri? = null,
    val destinationUri: Uri? = null,
    val transferredBytes: Long = 0L,
    val totalBytes: Long? = null,
    val progressPercent: Int? = null,
    val locationLabel: String? = null,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val paused: Boolean = false,
    val bytesPerSecond: Long? = null,
    val canRetryUpload: Boolean = false,
    val cancelPending: Boolean = false,
    val uploadRecovery: UploadRecovery? = null,
)

internal data class TransferTaskDisplayState(
    val failed: Boolean,
    val running: Boolean,
    val runningDetail: String,
    val retryLabel: String?,
    val pauseLabel: String?,
    val cancelAvailable: Boolean,
    val cancelEnabled: Boolean,
    val inactiveProgress: Boolean,
)

internal data class TransferRetryRequest(val taskId: Long, val upload: Boolean, val fileName: String, val sessionGeneration: Long, val baseUrl: String, val userId: Long)
