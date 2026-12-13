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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.MAINLAND_BASE_URL
import com.alicia.cloudstorage.phone.data.User

internal val DetailControlStyle = LoginControlStyle.copy(
    fieldHeight = 52.dp,
    secondaryInk = AliciaDesign.Brand,
)

@Composable
private fun MePageScaffold(
    paddingValues: PaddingValues,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    cardBackground: Brush? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val inset = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 18.dp
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = inset, top = 18.dp, end = inset, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AddTopBackButton(onClick = onBack)
                Column {
                    Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                    Text(subtitle, color = Muted, fontSize = 13.sp)
                }
            }
        }
        item {
            val shape = RoundedCornerShape(23.dp)
            val surface = if (cardBackground == null) {
                Modifier.addCardChrome(shape).background(PanelWhite, shape)
            } else {
                Modifier.background(cardBackground, shape)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .then(surface)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun MeProfilePage(
    paddingValues: PaddingValues,
    nickname: String,
    updating: Boolean,
    avatarUrl: String?,
    user: User,
    onBack: () -> Unit,
    onAvatar: () -> Unit,
    onNicknameChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    MePageScaffold(paddingValues, "个人资料", "头像和昵称", onBack) {
        Box(
            modifier = Modifier.align(Alignment.CenterHorizontally)
                .size(90.dp)
                .background(Color(0xFFE1EFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Avatar(url = avatarUrl, fallback = user.nickname, size = 86.dp, onClick = onAvatar)
        }
        AddActionButton(
            label = if (updating) "头像上传中" else "更换头像",
            onClick = onAvatar,
            modifier = Modifier.fillMaxWidth(),
            primary = false,
            enabled = !updating,
            style = DetailControlStyle,
        )
        AddTextField(
            value = nickname,
            onValueChange = onNicknameChange,
            label = "昵称",
            style = DetailControlStyle,
            placeholder = "请输入昵称",
            modifier = Modifier.fillMaxWidth(),
            enabled = !updating,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (!updating) onSave() }),
        )
        AddActionButton(
            label = if (updating) "保存中" else "保存昵称",
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            enabled = !updating && nickname.isNotBlank(),
            style = DetailControlStyle,
        )
    }
}

@Composable
internal fun MeSecurityPage(
    paddingValues: PaddingValues,
    oldPassword: String,
    newPassword: String,
    changing: Boolean,
    onBack: () -> Unit,
    onOldPasswordChange: (String) -> Unit,
    onNewPasswordChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    MePageScaffold(paddingValues, "账号安全", "修改登录密码", onBack) {
        AddTextField(
            value = oldPassword,
            onValueChange = onOldPasswordChange,
            label = "当前密码",
            style = DetailControlStyle,
            placeholder = "请输入当前密码",
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !changing,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Next,
            ),
        )
        AddTextField(
            value = newPassword,
            onValueChange = onNewPasswordChange,
            label = "新密码",
            style = DetailControlStyle,
            placeholder = "请输入新密码",
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !changing,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { if (!changing) onSave() }),
        )
        AddActionButton(
            label = if (changing) "修改中" else "修改密码",
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            enabled = !changing && oldPassword.isNotBlank() && newPassword.isNotBlank(),
            style = DetailControlStyle,
        )
    }
}

@Composable
internal fun MeEnvironmentPage(
    paddingValues: PaddingValues,
    baseUrl: String,
    onBack: () -> Unit,
    onSwitchBaseUrl: (String) -> Unit,
) {
    MePageScaffold(paddingValues, "正式服务接入", "当前 API 服务", onBack) {
        Text(baseUrl, color = Muted, fontSize = 12.sp)
        Button(
            onClick = { onSwitchBaseUrl(MAINLAND_BASE_URL) },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (baseUrl == MAINLAND_BASE_URL) PrimaryBlueDeep else Color(0xFFEAF2FF),
                contentColor = if (baseUrl == MAINLAND_BASE_URL) Color.White else PrimaryBlueDeep,
            ),
        ) { Text("正式服务") }
    }
}

@Composable
internal fun MeStoragePage(
    paddingValues: PaddingValues,
    user: User,
    onBack: () -> Unit,
) {
    val quota = user.storageQuotaBytes
    val percent = formatPercent(user.usedBytes, quota)
    val progress = quota?.takeIf { it > 0L }?.let {
        (user.usedBytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat()
    } ?: 0f
    MePageScaffold(
        paddingValues,
        "空间详情",
        "容量使用情况",
        onBack,
        cardBackground = Brush.horizontalGradient(
            0f to AliciaDesign.CapacityStart,
            .52f to AliciaDesign.CapacityMiddle,
            1f to AliciaDesign.CapacityEnd,
        ),
    ) {
        Text(userUsageLabel(user), color = Color.White, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
        TransferProgressBar(
            progress = progress,
            modifier = Modifier.fillMaxWidth()
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) },
            color = AliciaDesign.CapacityFill,
            track = Color(0xFF7585E1),
            height = 8.dp,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "已用 ${formatBytes(user.usedBytes)}",
                modifier = Modifier.weight(1f),
                color = Color(0xFFF1F6FF),
                fontSize = 14.sp,
            )
            Text(
                quota?.let { "$percent% / ${formatBytes(it)}" } ?: "无限制",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
internal fun MeUpdatePage(
    paddingValues: PaddingValues,
    state: VersionUpdateUiState,
    onBack: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onOpenUpdate: () -> Unit,
) {
    MePageScaffold(paddingValues, "版本更新", "检查应用版本", onBack) {
        Column {
            Text("当前版本", color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(14.dp))
            Text(state.currentVersionName, color = Ink, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = SoftLine)
            Spacer(Modifier.height(7.dp))
            Text("版本更新内容", color = Ink, fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            text = when {
                state.checking && state.releaseNotes.isBlank() -> "正在获取版本更新内容..."
                state.releaseNotes.isBlank() -> "暂无版本更新内容"
                else -> state.releaseNotes
            },
            color = Muted,
            fontSize = 12.5.sp,
            lineHeight = 20.sp,
        )
        if (state.downloading) {
            UpdateDownloadProgress(state.downloadProgress)
        }
        AddActionButton(
            label = when {
                state.downloading -> "下载安装中"
                state.checking -> "检查中"
                state.updateAvailable -> "立即更新"
                else -> "检查更新"
            },
            onClick = if (state.updateAvailable) onOpenUpdate else onCheckForUpdate,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            enabled = !state.checking && !state.downloading,
            style = DetailControlStyle,
        )
    }
}
