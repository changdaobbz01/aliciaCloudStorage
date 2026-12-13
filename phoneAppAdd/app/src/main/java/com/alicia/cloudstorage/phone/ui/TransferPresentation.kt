package com.alicia.cloudstorage.phone.ui

internal fun TransferTask.toDisplayState(): TransferTaskDisplayState {
    val failed = status == TransferStatus.FAILED
    val running = status == TransferStatus.RUNNING
    val cancelAvailable = isTransferActive() || canRetryUpload
    return TransferTaskDisplayState(
        failed = failed,
        running = running,
        runningDetail = when {
            cancelPending -> "等待取消"
            paused -> "已暂停"
            bytesPerSecond != null -> "${formatBytes(bytesPerSecond).replace(".0 ", " ")}/s"
            else -> "进行中"
        },
        retryLabel = if (failed && (kind == TransferKind.DOWNLOAD || canRetryUpload)) {
            if (cancelPending) "重试取消" else "重试"
        } else null,
        pauseLabel = if (running && !cancelPending) {
            if (paused) "继续" else "暂停"
        } else null,
        cancelAvailable = cancelAvailable,
        cancelEnabled = !cancelPending && cancelAvailable,
        inactiveProgress = failed || paused || status == TransferStatus.CANCELED,
    )
}

internal fun TransferTask.isTransferActive(): Boolean =
    status == TransferStatus.QUEUED ||
        status == TransferStatus.PREPARING ||
        status == TransferStatus.RUNNING

internal fun transferStatusLabel(status: TransferStatus): String =
    when (status) {
        TransferStatus.QUEUED -> "等待中"
        TransferStatus.PREPARING -> "准备中"
        TransferStatus.RUNNING -> "传输中"
        TransferStatus.COMPLETED -> "已完成"
        TransferStatus.FAILED -> "失败"
        TransferStatus.CANCELED -> "已取消"
    }

internal fun transferTaskReferenceAsset(task: TransferTask): ReferenceAsset {
    val extension = task.title.substringAfterLast('.', "").lowercase()
    return when {
        task.itemKind == TransferItemKind.ARCHIVE -> ReferenceAsset.ArchiveColor
        extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") -> ReferenceAsset.PhotoColor
        extension in setOf("mp4", "mov", "mkv", "avi", "webm", "m4v") -> ReferenceAsset.VideoColor
        extension in setOf("mp3", "wav", "flac", "aac", "m4a", "ogg") -> ReferenceAsset.AudioColor
        extension in setOf("zip", "rar", "7z", "tar", "gz") -> ReferenceAsset.ArchiveColor
        else -> ReferenceAsset.DocumentColor
    }
}

internal fun transferProgressFraction(task: TransferTask): Float {
    if (task.status == TransferStatus.COMPLETED) return 1f
    task.progressPercent?.let { return (it / 100f).coerceIn(0f, 1f) }
    val total = task.totalBytes ?: return 0f
    if (total <= 0L) return 0f
    return (task.transferredBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

internal fun transferDayLabel(task: TransferTask): String {
    val ageMillis = (System.currentTimeMillis() - task.createdAtMillis).coerceAtLeast(0L)
    return when {
        ageMillis < 24L * 60L * 60L * 1000L -> "今天"
        ageMillis < 48L * 60L * 60L * 1000L -> "昨天"
        else -> "更早"
    }
}

internal fun transferBytesLabel(task: TransferTask, compact: Boolean = false): String {
    val totalBytes = task.totalBytes?.takeIf { it > 0L }
    val transferredBytes = when {
        task.status == TransferStatus.COMPLETED && totalBytes != null -> totalBytes
        else -> task.transferredBytes.coerceAtLeast(0L)
    }
    return when {
        totalBytes != null -> {
            val transferred = formatBytes(transferredBytes)
            val total = formatBytes(totalBytes)
            if (compact && transferred.substringAfterLast(' ') == total.substringAfterLast(' ')) {
                "${transferred.substringBeforeLast(' ')}/$total"
            } else {
                "$transferred / $total"
            }
        }
        task.progressPercent != null -> "${task.progressPercent}%"
        transferredBytes > 0L -> formatBytes(transferredBytes)
        else -> "等待传输"
    }
}
