package com.alicia.cloudstorage.phone.ui

import com.alicia.cloudstorage.phone.data.StorageNode
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

internal const val MAX_TEXT_PREVIEW_BYTES = 2L * 1024 * 1024

private val PREVIEWABLE_TEXT_EXTENSIONS = setOf(
    "txt",
    "md",
    "csv",
    "tsv",
    "log",
    "json",
    "xml",
    "yaml",
    "yml",
)

internal fun resolvePreviewKind(node: StorageNode): PreviewKind? {
    val mimeType = node.mimeType?.lowercase().orEmpty()
    val extension = node.extension?.lowercase().orEmpty()

    return when {
        mimeType.startsWith("image/") -> PreviewKind.IMAGE
        mimeType == "application/pdf" || extension == "pdf" -> PreviewKind.PDF
        mimeType.startsWith("video/") -> PreviewKind.VIDEO
        mimeType.startsWith("audio/") -> PreviewKind.AUDIO
        mimeType.startsWith("text/") -> PreviewKind.TEXT
        extension in PREVIEWABLE_TEXT_EXTENSIONS -> PreviewKind.TEXT
        else -> null
    }
}

internal fun decodePreviewText(bytes: ByteArray, contentType: String?): String {
    val charsetNames = buildList {
        detectBomCharset(bytes)?.let(::add)
        extractCharsetName(contentType)?.let(::add)
        add(StandardCharsets.UTF_8.name())
        add("GB18030")
        add(StandardCharsets.UTF_16LE.name())
        add(StandardCharsets.UTF_16BE.name())
    }.distinct()

    for (charsetName in charsetNames) {
        val charset = runCatching { Charset.forName(charsetName) }.getOrNull() ?: continue
        val decoded = runCatching { decodeStrict(bytes, charset) }.getOrNull() ?: continue
        return decoded.removePrefix("\uFEFF")
    }

    return bytes.toString(StandardCharsets.UTF_8).removePrefix("\uFEFF")
}

private fun extractCharsetName(contentType: String?): String? =
    contentType
        ?.split(';')
        ?.map(String::trim)
        ?.firstOrNull { it.startsWith("charset=", ignoreCase = true) }
        ?.substringAfter('=')
        ?.takeIf(String::isNotBlank)

private fun detectBomCharset(bytes: ByteArray): String? = when {
    bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> StandardCharsets.UTF_8.name()
    bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> StandardCharsets.UTF_16LE.name()
    bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> StandardCharsets.UTF_16BE.name()
    else -> null
}

private fun decodeStrict(bytes: ByteArray, charset: Charset): String =
    charset
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
