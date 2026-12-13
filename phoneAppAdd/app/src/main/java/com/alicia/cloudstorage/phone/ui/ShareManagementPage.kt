package com.alicia.cloudstorage.phone.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.data.ShareLinkSummaryResponse

@Composable
internal fun ShareManagementPage(
    state: ShareManagementUiState,
    baseUrl: String,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onKeyword: (String) -> Unit,
    onSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onFilter: (ShareManagementFilter) -> Unit,
    onCopy: (Long) -> Unit,
    onRequestRevoke: (Long) -> Unit,
    onDismissRevoke: () -> Unit,
    onConfirmRevoke: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val narrow = LocalConfiguration.current.screenWidthDp < 360
    val visible = visibleManagedShares(state, baseUrl)
    val busy = state.loading || state.revokingId != null
    Column(
        Modifier.fillMaxSize().background(ScreenBackground)
            // The shell stays composed for back navigation; page margins must absorb taps too.
            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
            .testTag("share-management-page").statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = if (narrow) 12.dp else 16.dp).padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HeaderIconButton(ReferenceAsset.BackBlack, "返回文件", onClose)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text("分享链接", color = Ink, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text("复制链接，随时取消分享", color = Muted, fontSize = 12.sp)
            }
            Box(Modifier.alpha(if (busy) .4f else 1f)) {
                HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新分享链接", onRefresh, enabled = !busy)
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White)
                .border(1.dp, SoftLine, RoundedCornerShape(18.dp)).padding(vertical = 14.dp),
        ) {
            val active = state.items.count { it.status == "ACTIVE" }
            ShareCount("全部链接", state.items.size, state.loading && state.items.isEmpty(), Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(34.dp).align(Alignment.CenterVertically).background(SoftLine))
            ShareCount("分享中", active, state.loading && state.items.isEmpty(), Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(34.dp).align(Alignment.CenterVertically).background(SoftLine))
            ShareCount("已失效", state.items.size - active, state.loading && state.items.isEmpty(), Modifier.weight(1f))
        }
        FilesSearchField(state.keyword, state.submittedKeyword.isNotBlank(), "搜索分享标题或链接", onKeyword, onSearch, onClearSearch)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            ShareManagementFilter.entries.forEach { filter ->
                Column(
                    Modifier.clip(RoundedCornerShape(8.dp)).noRippleClickable { onFilter(filter) }.padding(horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(filter.label, color = if (state.filter == filter) PrimaryBlueDeep else Muted,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 7.dp))
                    Box(Modifier.width(26.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (state.filter == filter) PrimaryBlue else Color.Transparent))
                }
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).testTag("managed-share-list"), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 20.dp),
        ) {
            if (state.error != null) item { ErrorCard(state.error, onRefresh) }
            when {
                state.loading && state.items.isEmpty() -> item { LoadingCard("正在加载分享链接") }
                state.error == null && visible.isEmpty() -> item {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White)
                            .border(1.dp, SoftLine, RoundedCornerShape(18.dp)).padding(horizontal = 22.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ReferenceIcon(ReferenceAsset.ShareLinksBlue, null, Modifier.size(52.dp))
                        Text(if (state.items.isEmpty()) "还没有分享链接" else "没有符合条件的分享", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(if (state.items.isEmpty()) "选择文件后点击分享，创建的链接会显示在这里。" else "试试其他关键词，或切换筛选条件。",
                            color = Muted, fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
                        if (state.items.isEmpty()) ShareManageAction("返回文件", false, true, onClose, Modifier.fillMaxWidth())
                    }
                }
                else -> items(visible, key = { it.id }) { share ->
                    ManagedShareCard(share, baseUrl, busy, state.revokingId == share.id,
                        onCopy = { onCopy(share.id) }, onRevoke = { onRequestRevoke(share.id) })
                }
            }
        }
    }
    state.pendingRevokeId?.let { id ->
        state.items.firstOrNull { it.id == id }?.let { share ->
            AliciaConfirmDialog("取消此分享？", "“${share.title}”的原链接将无法继续访问，网盘文件会保留。", "取消分享", onDismissRevoke, onConfirmRevoke)
        }
    }
}

@Composable
private fun ShareCount(label: String, count: Int, loading: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(if (loading) "—" else count.toString(), color = PrimaryBlueDeep, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun ManagedShareCard(
    share: ShareLinkSummaryResponse, baseUrl: String, busy: Boolean, revoking: Boolean,
    onCopy: () -> Unit, onRevoke: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().testTag("managed-share-${share.id}").clip(RoundedCornerShape(18.dp)).background(Color.White)
            .border(1.dp, SoftLine, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEDF4FF)), contentAlignment = Alignment.Center) {
                ReferenceIcon(ReferenceAsset.ShareLinksBlue, null, Modifier.size(30.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(share.title.ifBlank { "未命名分享" }, color = Ink, fontSize = 15.sp, lineHeight = 21.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${share.itemCount} 项内容 · 访问 ${share.viewCount} 次", color = Muted, fontSize = 11.sp)
            }
            Text(shareManagementStatus(share), color = if (share.status == "ACTIVE") PrimaryBlueDeep else Muted,
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(if (share.expiresAt == null) "永久有效" else "有效至 ${formatShareManagementTime(share.expiresAt)}", color = Ink, fontSize = 12.sp)
            Text("创建于 ${formatShareManagementTime(share.createdAt)}", color = Muted, fontSize = 11.sp)
            Text(listOf(if (share.hasPassword) "有提取码" else "无提取码", if (share.allowDownload) "允许下载" else "禁止下载",
                if (share.allowSave) "允许保存" else "禁止保存").joinToString(" · "), color = Muted, fontSize = 11.sp)
        }
        Text(shareManagementUrl(baseUrl, share.shareCode), color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFF4F6FC)).padding(9.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShareManageAction("复制链接", false, !busy, onCopy, Modifier.weight(1f))
            ShareManageAction(if (revoking) "正在取消…" else if (share.status == "REVOKED") "已取消" else "取消分享",
                true, !busy && shareCanBeRevoked(share), onRevoke, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ShareManageAction(label: String, danger: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp))
        .background(if (danger) Color(0xFFF7F8FC) else Color(0xFFEDF4FF))
        .noRippleClickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (!enabled) Muted.copy(alpha = .55f) else if (danger) Color(0xFFB04449) else PrimaryBlueDeep,
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
