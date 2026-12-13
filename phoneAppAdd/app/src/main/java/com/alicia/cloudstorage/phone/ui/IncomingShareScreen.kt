package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.alicia.cloudstorage.phone.data.StorageNodeType

@Composable
internal fun IncomingSharePage(
    state: IncomingShareUiState,
    loggedIn: Boolean,
    baseUrl: String,
    authToken: String,
    onDismiss: () -> Unit,
    onContinueLogin: () -> Unit,
    onVerifyPassword: (String) -> Unit,
    onToggleFolder: (Long) -> Unit,
    onToggleNode: (Long) -> Unit,
    onOpenSaveTarget: () -> Unit,
    onCloseSaveTarget: () -> Unit,
    onSelectSaveTarget: (Long?) -> Unit,
    onSave: () -> Unit,
) {
    var password by rememberSaveable(state.activeShareCode) { mutableStateOf("") }
    val status = state.status
    val detail = state.detail
    val selectedBytes = remember(detail, state.selectedNodeIds) {
        detail?.let { selectedShareBytes(it.items, state.selectedNodeIds) } ?: 0L
    }
    val totalBytes = remember(detail) {
        detail?.items?.filter { it.type == StorageNodeType.FILE }?.sumOf { it.size } ?: 0L
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground),
    ) {
        val showSaveDock = detail != null && detail.allowSave
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                top = 10.dp,
                end = 20.dp,
                bottom = if (showSaveDock) 132.dp else 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                IncomingShareHeader(
                    title = status?.title ?: detail?.title ?: "分享内容",
                    onBack = onDismiss,
                )
            }
            when {
                state.statusLoading || state.detailLoading -> item { LoadingCard("正在加载分享") }
                state.error != null -> item { ErrorCard(state.error, onDismiss) }
                status != null && !status.available -> item { ErrorCard(status.reason ?: "分享链接不可用", onDismiss) }
                !loggedIn && !state.loginPromptDismissed -> item {
                    Surface(
                        modifier = Modifier.addCardChrome(RoundedCornerShape(20.dp)),
                        color = Color.White,
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("请先登录后查看和保存分享内容。", color = Ink, fontWeight = FontWeight.SemiBold)
                            IncomingSharePrimaryButton(
                                label = "我知道了",
                                enabled = true,
                                onClick = onContinueLogin,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                status?.requiresPassword == true && state.shareAccessToken.isNullOrBlank() -> item {
                    IncomingSharePasswordPanel(
                        password = password,
                        onPasswordChange = { password = it },
                        checking = state.passwordChecking,
                        error = state.passwordError,
                        onVerify = { onVerifyPassword(password) },
                    )
                }
                detail != null -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (detail.allowSave) "已选 ${state.selectedNodeIds.size} 项" else "共 ${detail.items.size} 项",
                                color = Ink,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "共 ${formatBytes(if (state.selectedNodeIds.isNotEmpty()) selectedBytes else totalBytes)}",
                                color = Muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    item {
                        ShareNodeTree(
                            items = detail.items,
                            rootNodeIds = detail.rootNodeIds,
                            expandedFolderIds = state.expandedFolderIds,
                            selectedNodeIds = state.selectedNodeIds,
                            allowSave = detail.allowSave,
                            baseUrl = baseUrl,
                            authToken = authToken,
                            onToggleFolder = onToggleFolder,
                            onToggleNode = onToggleNode,
                        )
                    }
                    if (detail.allowSave) {
                        item {
                            IncomingShareSaveTargetPanel(
                                state = state,
                                onOpen = onOpenSaveTarget,
                            )
                        }
                    }
                }
            }
        }

        if (showSaveDock) {
            IncomingShareSaveDock(
                state = state,
                loggedIn = loggedIn,
                onSave = onSave,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (state.saveTargetPickerOpen) {
        IncomingShareSaveTargetSheet(
            state = state,
            onDismiss = onCloseSaveTarget,
            onSelect = onSelectSaveTarget,
        )
    }
}

@Composable
internal fun IncomingSharePromptDialog(
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 14.dp,
                        shape = RoundedCornerShape(24.dp),
                        ambientColor = Color.Black.copy(alpha = 0.045f),
                        spotColor = Color.Black.copy(alpha = 0.075f),
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = "发现分享链接",
                    color = Ink,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "检测到 Alicia 云盘分享链接，是否查看？",
                    color = Muted,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IncomingShareSecondaryButton(
                        label = "暂不查看",
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                    )
                    IncomingSharePrimaryButton(
                        label = "查看",
                        enabled = true,
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingShareHeader(
    title: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .noRippleClickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            ReferenceIcon(
                ReferenceAsset.BackBlack,
                "返回",
                Modifier
                    .size(38.dp)
                    .scale(1.22f),
            )
        }
        Text(
            title,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            color = Ink,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun IncomingSharePasswordPanel(
    password: String,
    onPasswordChange: (String) -> Unit,
    checking: Boolean,
    error: String?,
    onVerify: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(20.dp)),
        color = Color.White,
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("请输入提取码", fontWeight = FontWeight.Bold, color = Ink, fontSize = 18.sp)
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = { Text("提取码") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PrimaryBlueDeep,
                    unfocusedBorderColor = SoftLine,
                    focusedLabelColor = PrimaryBlueDeep,
                    cursorColor = PrimaryBlueDeep,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = Danger, fontSize = 12.sp) }
            IncomingSharePrimaryButton(
                label = if (checking) "校验中" else "查看分享",
                enabled = !checking,
                onClick = onVerify,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun IncomingSharePrimaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) PrimaryBlueDeep else Color(0xFFDCE5F5))
            .noRippleClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
internal fun IncomingShareSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFF1F3F8))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}
