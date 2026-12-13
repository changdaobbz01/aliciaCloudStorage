package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun IncomingShareSaveTargetPanel(
    state: IncomingShareUiState,
    onOpen: () -> Unit,
) {
    val selectedFolder = state.saveTargetFolders.firstOrNull { it.id == state.saveTargetParentId }
    val targetTitle = selectedFolder?.name ?: "我的云盘"
    val targetSubtitle = if (selectedFolder == null) "根目录" else "选定文件夹"
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("保存到", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .addCardChrome(RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .noRippleClickable(onClick = onOpen),
            color = Color.White,
            shape = RoundedCornerShape(18.dp),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ReferenceIcon(
                        asset = if (selectedFolder == null) ReferenceAsset.CloudUploadBlue else ReferenceAsset.FolderSolidBlue,
                        contentDescription = null,
                        modifier = Modifier
                            .size(44.dp)
                            .scale(1.28f),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(targetTitle, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(targetSubtitle, color = Muted, fontSize = 12.sp)
                }
                SelectionIndicator(selected = true)
            }
        }
    }
}

@Composable
internal fun IncomingShareSaveDock(
    state: IncomingShareUiState,
    loggedIn: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = loggedIn && state.selectedNodeIds.isNotEmpty() && !state.saving
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), ambientColor = Color.Black.copy(alpha = 0.025f), spotColor = Color.Black.copy(alpha = 0.04f)),
        color = Color.White,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 16.dp),
        ) {
            IncomingSharePrimaryButton(
                label = when {
                    state.saving -> "保存中"
                    !loggedIn -> "登录后保存"
                    else -> "保存选中"
                },
                enabled = enabled,
                onClick = onSave,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IncomingShareSaveTargetSheet(
    state: IncomingShareUiState,
    onDismiss: () -> Unit,
    onSelect: (Long?) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ScreenBackground,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFD1D5DE)),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("保存到", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IncomingShareTargetRow(
                    title = "我的云盘",
                    subtitle = "根目录",
                    asset = ReferenceAsset.CloudUploadBlue,
                    selected = state.saveTargetParentId == null,
                    onClick = { onSelect(null) },
                )
                if (state.saveTargetLoading) {
                    LoadingCard("正在加载文件夹")
                } else {
                    state.saveTargetFolders.forEach { folder ->
                        IncomingShareTargetRow(
                            title = folder.name,
                            subtitle = "文件夹",
                            asset = ReferenceAsset.FolderSolidBlue,
                            selected = state.saveTargetParentId == folder.id,
                            onClick = { onSelect(folder.id) },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IncomingShareSecondaryButton(
                    label = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                IncomingSharePrimaryButton(
                    label = "确定",
                    enabled = true,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun IncomingShareTargetRow(
    title: String,
    subtitle: String,
    asset: ReferenceAsset,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .noRippleClickable(onClick = onClick),
        color = if (selected) Color(0xFFEFF6FF) else Color.White,
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) PrimaryBlueDeep.copy(alpha = 0.42f) else SoftLine),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(50.dp),
                contentAlignment = Alignment.Center,
            ) {
                ReferenceIcon(
                    asset,
                    null,
                    Modifier
                        .size(42.dp)
                        .scale(1.28f),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Muted, fontSize = 12.sp)
            }
            if (selected) {
                SelectionIndicator(selected = true)
            }
        }
    }
}
