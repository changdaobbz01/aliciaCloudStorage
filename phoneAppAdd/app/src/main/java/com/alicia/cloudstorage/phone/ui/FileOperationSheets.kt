package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.data.StorageNodeType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UploadSheet(
    onDismiss: () -> Unit,
    onUploadSystem: (SystemUploadCategory) -> Unit,
    onUploadFolder: () -> Unit,
    onCreateFolder: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ScreenBackground,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, top = 10.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFD7DBE5)),
            )
            Text("选择上传内容", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    UploadChoiceTile("相册", ReferenceAsset.PhotoColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.MEDIA)
                    }
                    UploadChoiceTile("文档", ReferenceAsset.DocumentColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.DOCUMENTS)
                    }
                    UploadChoiceTile("压缩包", ReferenceAsset.ArchiveColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.ARCHIVES)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    UploadChoiceTile("音频", ReferenceAsset.AudioColor, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.AUDIO)
                    }
                    UploadChoiceTile("其他文件", ReferenceAsset.UploadFileBlue, Modifier.weight(1f)) {
                        onUploadSystem(SystemUploadCategory.OTHER)
                    }
                    UploadChoiceTile("文件夹", ReferenceAsset.FolderSolidBlue, Modifier.weight(1f)) {
                        onUploadFolder()
                    }
                }
                UploadChoiceTile(
                    label = "新建云盘文件夹",
                    asset = ReferenceAsset.NewFolderBlue,
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = true,
                    onClick = onCreateFolder,
                )
            }
        }
    }
}

@Composable
private fun UploadChoiceTile(
    label: String,
    asset: ReferenceAsset,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .height(117.dp)
            .clip(RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick)
            .border(1.dp, if (highlighted) Color(0xFFDCE8FA) else SoftLine, RoundedCornerShape(18.dp)),
        color = if (highlighted) Color(0xFFF9FBFF) else PanelWhite,
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.padding(top = 21.dp, start = 3.dp, end = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                val size = when (asset) {
                    ReferenceAsset.FolderSolidBlue -> 54.dp
                    ReferenceAsset.NewFolderBlue -> 52.dp
                    ReferenceAsset.UploadFileBlue -> 45.dp
                    else -> 48.dp
                }
                ReferenceIcon(asset, contentDescription = null, modifier = Modifier.requiredSize(size))
            }
            Spacer(Modifier.height(8.dp))
            Text(label, color = if (highlighted) PrimaryBlueDeep else Ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun CreateFolderDialog(
    creating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    CreateFolderNameDialog(
        creating = creating,
        onDismiss = onDismiss,
        onCreate = onCreate,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NodeActionSheet(
    target: NodeActionContext,
    busy: Boolean,
    onDismiss: () -> Unit,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
) {
    val node = target.node
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                NodeIcon(node)
                Column(modifier = Modifier.weight(1f)) {
                    Text(node.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(formatNodeMeta(node), color = Muted, fontSize = 12.sp)
                }
            }
            if (busy) {
                LoadingCard("正在处理")
            } else if (target.isTrashMode) {
                SheetActionButton("恢复", "还原到原目录", onRestore)
                SheetActionButton("彻底删除", "删除后无法恢复", onDeleteForever, danger = true)
            } else {
                if (node.type == StorageNodeType.FILE) {
                    SheetActionButton("预览", "查看支持的文件类型", onPreview)
                    SheetActionButton("下载", "保存到设备目录", onDownload)
                } else {
                    SheetActionButton("下载文件夹", "打包为 ZIP 保存", onDownload)
                }
                SheetActionButton("分享", "生成访问链接", onShare)
                SheetActionButton("重命名", "修改文件或文件夹名称", onRename)
                SheetActionButton("移动", "移动到其他目录", onMove)
                SheetActionButton("移入回收站", "稍后可以恢复", onTrash, danger = true)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoveTargetSheet(
    explorer: ExplorerUiState,
    selectedTargetId: Long?,
    onSelect: (Long?) -> Unit,
    onDismiss: () -> Unit,
    onMove: () -> Unit,
) {
    val inset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 18.dp
    val rowShape = RoundedCornerShape(15.dp)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ScreenBackground,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 27.dp, topEnd = 27.dp),
        scrimColor = Color(0x590F172A),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.866f)
                .navigationBarsPadding()
                .padding(start = inset, end = inset, top = 22.dp, bottom = 22.dp),
        ) {
            Spacer(
                Modifier.align(Alignment.CenterHorizontally)
                    .size(width = 32.dp, height = 4.dp)
                    .background(Color(0xFFA9B5C9), CircleShape),
            )
            Spacer(Modifier.height(42.dp))
            Text("选择移动位置", fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, color = Ink)
            Spacer(Modifier.height(12.dp))
            AliciaChip(
                label = "根目录",
                selected = selectedTargetId == null,
                onClick = { onSelect(null) },
                colors = OutlinedAliciaChipColors,
            )
            Spacer(Modifier.height(13.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (explorer.moveTargetLoading) {
                    LoadingCard("正在加载文件夹")
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 12.dp),
                    ) {
                        items(explorer.moveTargetFolders, key = { it.id }) { folder ->
                            val selected = selectedTargetId == folder.id
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .noRippleClickable { onSelect(folder.id) },
                                color = if (selected) AliciaDesign.OutlinedSelection else PanelWhite,
                                shape = rowShape,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (selected) AliciaDesign.OutlinedSelectionLine else SoftLine,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ReferenceIcon(ReferenceAsset.FolderSolidBlue, null, Modifier.size(24.dp))
                                    Text(
                                        folder.name,
                                        modifier = Modifier.weight(1f),
                                        color = Ink,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (selected) SelectionIndicator(selected = true)
                                }
                            }
                        }
                    }
                }
            }
            AddActionButton(
                label = "移动到这里",
                onClick = onMove,
                primary = true,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                style = DetailControlStyle,
            )
        }
    }
}

@Composable
private fun SheetActionButton(
    label: String,
    hint: String,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val asset = sheetActionReferenceAsset(label, danger)
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = if (danger) Color(0xFFFFF7F2) else Color(0xFFF8FAFE)),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (danger) Color(0xFFFFB38F) else SoftLine.copy(alpha = 0.76f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background((if (danger) Danger else PrimaryBlue).copy(alpha = 0.1f)),
                contentAlignment = Alignment.Center,
            ) {
                ReferenceIcon(
                    asset = asset,
                    contentDescription = null,
                    modifier = if (asset == ReferenceAsset.RestoreGreen) {
                        Modifier.size(30.dp)
                    } else {
                        Modifier
                            .size(38.dp)
                            .scale(1.35f)
                    },
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(label, color = if (danger) Danger else Ink, fontWeight = FontWeight.Bold)
                Text(hint, color = Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun sheetActionReferenceAsset(label: String, danger: Boolean): ReferenceAsset =
    when {
        danger -> ReferenceAsset.DeleteRed
        label.contains("预览") -> ReferenceAsset.EyeGray
        label.contains("下载") -> ReferenceAsset.DownloadBlack
        label.contains("分享") -> ReferenceAsset.ShareBlack
        label.contains("移动") -> ReferenceAsset.MoveBlack
        label.contains("恢复") -> ReferenceAsset.RestoreGreen
        else -> ReferenceAsset.FolderSolidBlue
    }
