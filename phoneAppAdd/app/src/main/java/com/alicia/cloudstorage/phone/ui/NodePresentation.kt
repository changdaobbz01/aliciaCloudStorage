package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.alicia.cloudstorage.phone.data.StorageNode
import com.alicia.cloudstorage.phone.data.StorageNodeType

private val WarmOrange = Color(0xFFFF7A1A)

@Composable
internal fun NodeThumbnailBox(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(14.dp),
    backgroundColor: Color = nodeThumbnailBackground(node),
    fallbackIconScale: Float = 1f,
) {
    val context = LocalContext.current
    val previewable = node.type == StorageNodeType.FILE && node.mimeType.orEmpty().startsWith("image/")
    val model = remember(baseUrl, authToken, node.id, previewable) {
        if (previewable && authToken.isNotBlank()) {
            ImageRequest.Builder(context)
                .data(storageFileDownloadUrl(baseUrl, node.id))
                .addHeader("Authorization", "Bearer $authToken")
                .crossfade(false)
                .build()
        } else {
            null
        }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = node.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { NodeThumbnailFallback(node, fallbackIconScale) },
                error = { NodeThumbnailFallback(node, fallbackIconScale) },
            )
        } else {
            NodeThumbnailFallback(node, fallbackIconScale)
        }
    }
}

@Composable
private fun NodeThumbnailFallback(node: StorageNode, iconScale: Float = 1f) {
    ReferenceIcon(
        asset = nodeReferenceAsset(node),
        contentDescription = null,
        modifier = Modifier
            .size(if (node.type == StorageNodeType.FOLDER) 40.dp else 36.dp)
            .scale(iconScale),
    )
}

@Composable
internal fun NodeIcon(node: StorageNode) {
    Surface(
        modifier = Modifier.size(56.dp),
        shape = RoundedCornerShape(16.dp),
        color = nodeThumbnailBackground(node),
    ) {
        ReferenceIcon(
            asset = nodeReferenceAsset(node),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .scale(1.25f),
        )
    }
}

private fun nodeGlyph(node: StorageNode): AliciaGlyph =
    when {
        node.type == StorageNodeType.FOLDER -> AliciaGlyph.Folder
        node.mimeType.orEmpty().startsWith("image/") -> AliciaGlyph.ImageFile
        node.mimeType.orEmpty().startsWith("video/") -> AliciaGlyph.VideoFile
        node.mimeType.orEmpty().startsWith("audio/") -> AliciaGlyph.AudioFile
        node.extension.equals("zip", true) || node.extension.equals("rar", true) || node.extension.equals("7z", true) -> AliciaGlyph.ArchiveFile
        else -> AliciaGlyph.DocumentFile
    }

private fun nodeIconTint(node: StorageNode): Color =
    when {
        node.type == StorageNodeType.FOLDER -> PrimaryBlueDeep
        node.mimeType.orEmpty().startsWith("image/") -> Color(0xFF6B7A90)
        node.mimeType.orEmpty().startsWith("video/") -> Color(0xFF5B5CF6)
        node.mimeType.orEmpty().startsWith("audio/") -> Color(0xFF7250F0)
        node.extension.equals("zip", true) || node.extension.equals("rar", true) || node.extension.equals("7z", true) -> WarmOrange
        else -> Color(0xFF6B7A90)
    }

internal fun nodeThumbnailBackground(node: StorageNode): Color =
    when {
        node.type == StorageNodeType.FOLDER -> Color(0xFFEAF2FF)
        node.mimeType.orEmpty().startsWith("image/") -> Color(0xFFF0F4FA)
        node.mimeType.orEmpty().startsWith("video/") -> Color(0xFFEDEBFF)
        node.mimeType.orEmpty().startsWith("audio/") -> Color(0xFFF1EBFF)
        node.extension.equals("zip", true) || node.extension.equals("rar", true) || node.extension.equals("7z", true) -> Color(0xFFFFEFE4)
        else -> Color(0xFFF1F5FA)
    }

@Composable
private fun CompactNodeCard(
    node: StorageNode,
    baseUrl: String,
    authToken: String,
    onClick: () -> Unit,
    elevated: Boolean = true,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (elevated) Modifier.addCardChrome(RoundedCornerShape(18.dp)) else Modifier)
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick),
        color = Color.White,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NodeThumbnailBox(
                node = node,
                baseUrl = baseUrl,
                authToken = authToken,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(10.dp),
                backgroundColor = Color.Transparent,
                fallbackIconScale = 1.35f,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(node.name, color = Ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatNodeMeta(node), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun storageFileDownloadUrl(baseUrl: String, fileId: Long): String =
    "${baseUrl.trim().removeSuffix("/")}/api/storage/files/$fileId/download"
