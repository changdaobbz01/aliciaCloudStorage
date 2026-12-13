package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.BuildConfig
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.isAdmin

@Composable
internal fun MeMainPage(
    paddingValues: PaddingValues,
    user: User,
    avatarUrl: String?,
    updatingAvatar: Boolean,
    baseUrl: String,
    onRefresh: () -> Unit,
    onAvatar: () -> Unit,
    onOpenPage: (MePage) -> Unit,
    onLogout: () -> Unit,
) {
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 16.dp
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = pageInset, top = 18.dp, end = pageInset, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("我的", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                }
                HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新", onRefresh)
            }
        }
        item {
            MeAccountCard(
                user = user,
                avatarUrl = avatarUrl,
                updatingAvatar = updatingAvatar,
                onAvatar = onAvatar,
                onOpenStorage = { onOpenPage(MePage.STORAGE) },
            )
        }
        item {
            MeMenuSection("账号设置") {
                MeListRow(ReferenceAsset.ProfileSettings, SoftBlue, "个人资料", "头像、昵称") { onOpenPage(MePage.PROFILE) }
                MeSectionDivider()
                MeListRow(ReferenceAsset.AccountSecurity, SoftBlue, "账号安全", "修改登录密码") { onOpenPage(MePage.SECURITY) }
            }
        }
        item {
            MeMenuSection("空间与服务") {
                if (user.isAdmin) {
                MeListRow(ReferenceAsset.EnvironmentSettings, Color(0xFFE5F6FF), "正式服务", baseUrl) { onOpenPage(MePage.ENVIRONMENT) }
                    MeSectionDivider()
                }
                MeListRow(ReferenceAsset.StorageDetails, SoftBlue, "空间详情", userUsageLabel(user)) { onOpenPage(MePage.STORAGE) }
                MeSectionDivider()
                MeListRow(ReferenceAsset.VersionUpdate, SoftBlue, "版本更新", "当前 ${BuildConfig.VERSION_NAME}") { onOpenPage(MePage.UPDATES) }
                if (user.isAdmin) {
                    MeSectionDivider()
                    MeListRow(ReferenceAsset.AccountManage, Color(0xFFE9F8F2), "账号管理", "用户、额度和密码") { onOpenPage(MePage.ADMIN) }
                }
            }
        }
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .addCardChrome(RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .noRippleClickable(onClick = onLogout),
                color = Color.White,
                shape = RoundedCornerShape(20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "退出登录",
                        color = Danger,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun MeAccountCard(
    user: User,
    avatarUrl: String?,
    updatingAvatar: Boolean,
    onAvatar: () -> Unit,
    onOpenStorage: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .addCardChrome(RoundedCornerShape(26.dp))
            .clip(RoundedCornerShape(26.dp))
            .noRippleClickable(onClick = onOpenStorage),
        color = Color.White,
        shape = RoundedCornerShape(26.dp),
    ) {
        val total = user.storageQuotaBytes?.takeIf { it > 0 }
        Column(
            modifier = Modifier.heightIn(min = if (total == null) 0.dp else 198.dp).padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(url = avatarUrl, fallback = user.nickname, size = 60.dp, onClick = onAvatar)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(user.nickname, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(userAccountLabel(user), color = Muted, fontSize = 13.sp)
                }
                Surface(shape = RoundedCornerShape(999.dp), color = SoftBlue) {
                    Text(
                        if (updatingAvatar) "上传中" else if (user.isAdmin) "管理员" else "个人空间",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        color = Color(0xFF315686),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }
            Spacer(Modifier.height(15.dp))
            HorizontalDivider(color = SoftLine)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("已用空间", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(userUsageLabel(user), color = PrimaryBlueDeep, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(9.dp))
            MeStorageProgress(total?.let { user.usedBytes.toDouble().div(it).toFloat() } ?: 0f)
            if (total != null) {
                Spacer(Modifier.height(10.dp))
                val remaining = (user.remainingBytes ?: (total - user.usedBytes)).coerceAtLeast(0)
                Text(
                    "可用 ${formatBytes(remaining)}",
                    modifier = Modifier.align(Alignment.End),
                    color = Muted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun MeStorageProgress(progress: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFFE8EDF7)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(PrimaryBlueDeep),
        )
    }
}

@Composable
private fun MeMenuSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            color = Ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .addCardChrome(RoundedCornerShape(20.dp)),
            color = Color.White,
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(modifier = Modifier.padding(vertical = 6.dp), content = content)
        }
    }
}

@Composable
private fun MeSectionDivider() {
    HorizontalDivider(Modifier.padding(start = 68.dp, end = 14.dp), color = SoftLine)
}

@Composable
private fun MeListRow(
    asset: ReferenceAsset,
    iconBackground: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(iconBackground),
            contentAlignment = Alignment.Center,
        ) {
            ReferenceIcon(
                asset = asset,
                contentDescription = null,
                modifier = Modifier.size(27.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ReferenceIcon(
            ReferenceAsset.ChevronRightGray,
            contentDescription = null,
            modifier = Modifier
                .size(24.dp)
                .scale(1.25f),
        )
    }
}
