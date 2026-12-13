package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage

private enum class TransferStatusFilter {
    ALL,
    FINISHED,
    RUNNING,
    FAILED,
}

@Composable
internal fun TransferScreen(
    paddingValues: PaddingValues,
    tasks: List<TransferTask>,
    selectedTab: TransferPanelTab,
    onTab: (TransferPanelTab) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onTogglePause: (Long) -> Unit,
) {
    var statusFilter by rememberSaveable(selectedTab) { mutableStateOf(TransferStatusFilter.ALL) }
    var lastRetryId by rememberSaveable(selectedTab) { mutableStateOf<Long?>(null) }
    val narrow = LocalConfiguration.current.screenWidthDp < 360
    val pageInset = if (narrow) 12.dp else 19.dp
    val rowInset = if (narrow) 12.dp else 14.dp
    val tabTasks = tasks.filter {
        when (selectedTab) {
            TransferPanelTab.DOWNLOADS -> it.kind == TransferKind.DOWNLOAD
            TransferPanelTab.UPLOADS -> it.kind == TransferKind.UPLOAD
        }
    }
    val visibleTasks = tabTasks.filter { task ->
        when (statusFilter) {
            TransferStatusFilter.ALL -> true
            TransferStatusFilter.FINISHED -> task.status == TransferStatus.COMPLETED
            TransferStatusFilter.RUNNING -> task.isTransferActive()
            TransferStatusFilter.FAILED -> task.status == TransferStatus.FAILED
        }
    }
    val groupedTasks = visibleTasks.groupBy(::transferDayLabel)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = pageInset, top = 22.dp, end = pageInset, bottom = 126.dp),
    ) {
        item {
            Text("传输列表", modifier = Modifier.padding(bottom = 14.dp), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
        }
        item {
            TransferTabBar(selectedTab = selectedTab, onTab = onTab)
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 15.dp)) {
                item { TransferStatusButton("全部", statusFilter == TransferStatusFilter.ALL) { statusFilter = TransferStatusFilter.ALL } }
                item { TransferStatusButton("已完成", statusFilter == TransferStatusFilter.FINISHED) { statusFilter = TransferStatusFilter.FINISHED } }
                item { TransferStatusButton("进行中", statusFilter == TransferStatusFilter.RUNNING) { statusFilter = TransferStatusFilter.RUNNING } }
                item { TransferStatusButton("失败", statusFilter == TransferStatusFilter.FAILED) { statusFilter = TransferStatusFilter.FAILED } }
            }
        }
        if (visibleTasks.isEmpty()) {
            item {
                Spacer(Modifier.height(16.dp))
                TransferEmptyState(
                    when (statusFilter) {
                        TransferStatusFilter.ALL -> if (selectedTab == TransferPanelTab.DOWNLOADS) "暂无下载任务" else "暂无上传任务"
                        TransferStatusFilter.FINISHED -> "暂无已完成任务"
                        TransferStatusFilter.RUNNING -> "暂无进行中的任务"
                        TransferStatusFilter.FAILED -> if (tabTasks.any { task -> task.id == lastRetryId && task.isTransferActive() }) {
                            "已开始重试，可在「进行中」查看"
                        } else {
                            "暂无失败任务"
                        }
                    },
                )
            }
        } else {
            groupedTasks.forEach { (label, group) ->
                item {
                    Text(label, modifier = Modifier.padding(top = 14.dp, bottom = 11.dp), color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                itemsIndexed(group, key = { _, task -> task.id }) { index, task ->
                    TransferTaskCard(
                        task = task,
                        first = index == 0,
                        last = index == group.lastIndex,
                        inset = rowInset,
                        onCancel = { onCancel(task.id) },
                        onRetry = {
                            lastRetryId = task.id
                            onRetry(task.id)
                        },
                        onTogglePause = { onTogglePause(task.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferTabBar(
    selectedTab: TransferPanelTab,
    onTab: (TransferPanelTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnderlineTabButton(
            label = "上传",
            selected = selectedTab == TransferPanelTab.UPLOADS,
            onClick = { onTab(TransferPanelTab.UPLOADS) },
        )
        UnderlineTabButton(
            label = "下载",
            selected = selectedTab == TransferPanelTab.DOWNLOADS,
            onClick = { onTab(TransferPanelTab.DOWNLOADS) },
        )
    }
}

@Composable
private fun TransferStatusButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(if (selected) AliciaDesign.OutlinedSelection else AliciaDesign.Neutral)
            .then(if (selected) Modifier.border(1.dp, AliciaDesign.OutlinedSelectionLine, shape) else Modifier)
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) PrimaryBlueDeep else Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun TransferEmptyState(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(message, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun TransferTaskCard(
    task: TransferTask,
    first: Boolean,
    last: Boolean,
    inset: Dp,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onTogglePause: () -> Unit,
) {
    val display = task.toDisplayState()
    val shape = groupedCardShape(first, last)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PanelWhite)
            .groupedCardOutline(first, last)
            .padding(horizontal = inset),
    ) {
        if (!first) {
            Spacer(
                Modifier.fillMaxWidth().padding(start = 57.dp, end = 36.dp)
                    .height(1.dp).background(SoftLine),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 69.dp).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransferTaskThumbnail(task)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    task.title,
                    color = Ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (display.failed) {
                        Text("失败", color = Danger, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                        Text(
                            task.errorMessage?.takeIf { it.isNotBlank() }?.let { "· $it" } ?: "",
                            modifier = Modifier.weight(1f), color = Muted, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        display.retryLabel?.let { label ->
                            TransferRowAction(label, ReferenceAsset.RetryBlue, onRetry)
                        }
                    } else if (display.running) {
                        Text(
                            text = buildAnnotatedString {
                                append(transferBytesLabel(task, compact = true))
                                append(" · ")
                                withStyle(SpanStyle(
                                    color = if (task.paused) Muted else Ink,
                                    fontWeight = if (task.paused) FontWeight.Normal else FontWeight.SemiBold,
                                )) { append(display.runningDetail) }
                            },
                            modifier = Modifier.weight(1f),
                            color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        display.pauseLabel?.let { label ->
                            TransferRowAction(
                                label = label,
                                asset = if (task.paused) ReferenceAsset.PlayBlack else ReferenceAsset.PauseBlack,
                                onClick = onTogglePause,
                            )
                        }
                    } else {
                        Text(
                            transferBytesLabel(task), modifier = Modifier.weight(1f),
                            color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(transferStatusLabel(task.status), color = Muted, fontSize = 11.sp)
                    }
                }
                TransferProgressBar(
                    progress = transferProgressFraction(task),
                    modifier = Modifier.fillMaxWidth(),
                    color = if (display.inactiveProgress) AliciaDesign.InactiveProgress else PrimaryBlueDeep,
                )
            }
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .noRippleClickable(enabled = display.cancelEnabled, onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                ReferenceIcon(
                    ReferenceAsset.MoreBlack,
                    contentDescription = if (display.cancelAvailable) "取消任务" else "任务操作",
                    modifier = Modifier.size(19.dp),
                    opacity = if (display.cancelAvailable) 1f else 0.62f,
                )
            }
        }
    }
}

@Composable
private fun TransferTaskThumbnail(task: TransferTask) {
    val extension = task.title.substringAfterLast('.', "").lowercase()
    val previewUri = (task.sourceUri ?: task.destinationUri).takeIf {
        extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    }
    Box(
        modifier = Modifier.size(45.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (previewUri != null) {
            SubcomposeAsyncImage(
                model = previewUri,
                contentDescription = task.title,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(9.dp)),
                contentScale = ContentScale.Crop,
                loading = { TransferTaskFallback(task) },
                error = { TransferTaskFallback(task) },
            )
        } else {
            TransferTaskFallback(task)
        }
    }
}

@Composable
private fun TransferTaskFallback(task: TransferTask) {
    ReferenceIcon(
        asset = transferTaskReferenceAsset(task),
        contentDescription = null,
        modifier = Modifier.size(34.dp),
    )
}

@Composable
internal fun TransferProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = PrimaryBlueDeep,
    track: Color = AliciaDesign.Neutral,
    height: Dp = 4.dp,
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(track),
    ) {
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(color),
            )
        }
    }
}

@Composable
private fun TransferRowAction(label: String, asset: ReferenceAsset, onClick: () -> Unit) {
    Row(
        modifier = Modifier.noRippleClickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReferenceIcon(asset, contentDescription = null, modifier = Modifier.size(13.dp), tint = PrimaryBlueDeep)
        Text(label, color = PrimaryBlueDeep, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
