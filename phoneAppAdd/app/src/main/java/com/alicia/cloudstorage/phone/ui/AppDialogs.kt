package com.alicia.cloudstorage.phone.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage

@Composable
internal fun AppUpdateDialog(
    update: AppUpdateState,
    onDismiss: () -> Unit,
    onUpdate: () -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!update.downloading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 26.dp)
                .addCardChrome(shape)
                .clip(shape)
                .background(Color.White)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("发现新版本", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                "${update.currentVersionName}  →  ${update.latestVersionName}",
                color = PrimaryBlueDeep,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = update.releaseNotes.ifBlank { "暂无版本更新内容" },
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
            if (update.downloading) {
                UpdateDownloadProgress(update.downloadProgress)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AddActionButton(
                    label = "稍后",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    primary = false,
                    enabled = !update.downloading,
                )
                AddActionButton(
                    label = if (update.downloading) "下载中" else "立即更新",
                    onClick = onUpdate,
                    modifier = Modifier.weight(1f),
                    primary = true,
                    enabled = !update.downloading,
                )
            }
        }
    }
}

@Composable
internal fun UpdateDownloadProgress(progress: Int?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator(
            progress = { (progress ?: 0).coerceIn(0, 100) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = PrimaryBlueDeep,
            trackColor = Color(0xFFE8EDF7),
        )
        Text(
            text = progress?.let { "正在下载安装包 $it%" } ?: "正在下载安装包...",
            color = Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun AliciaConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 26.dp)
                .addCardChrome(shape)
                .clip(shape)
                .background(Color.White)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = title,
                color = Ink,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                text = message,
                color = Muted,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AddActionButton(
                    label = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    primary = false,
                )
                AddActionButton(
                    label = confirmLabel,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

@Composable
internal fun PreviewDialog(
    state: FilePreviewState,
    onDismiss: () -> Unit,
) {
    if (!state.visible) {
        return
    }
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(state.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            when {
                state.loading -> LoadingCard("正在加载预览")
                state.error != null -> Text(state.error, color = Danger)
                state.kind == PreviewKind.TEXT -> SelectionContainer {
                    Text(
                        text = state.textContent.ifBlank { "文件内容为空。" },
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        color = Ink,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
                state.kind == PreviewKind.IMAGE && !state.previewUrl.isNullOrBlank() -> SubcomposeAsyncImage(
                    model = state.previewUrl,
                    contentDescription = state.fileName,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentScale = ContentScale.Fit,
                    loading = { LoadingCard("正在加载图片") },
                    error = { ErrorCard("图片预览加载失败，请下载查看。", onDismiss) },
                )
                state.kind == PreviewKind.PDF && !state.localFilePath.isNullOrBlank() -> PdfPreviewContent(state.localFilePath)
                state.kind == PreviewKind.VIDEO || state.kind == PreviewKind.AUDIO -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("此类型建议使用系统播放器打开。", color = Muted)
                    if (!state.previewUrl.isNullOrBlank()) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.previewUrl)))
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("打开预览链接")
                        }
                    }
                }
                else -> Text("当前文件暂不支持内置预览，请先下载查看。", color = Muted)
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("关闭") } },
    )
}
