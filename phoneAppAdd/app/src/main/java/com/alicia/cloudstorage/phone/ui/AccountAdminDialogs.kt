package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.UserRole

@Composable
internal fun CreateUserDialog(
    creating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, String, String, UserRole, String) -> Unit,
) {
    var phone by rememberSaveable { mutableStateOf("") }
    var nickname by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf(UserRole.USER) }
    var quota by rememberSaveable { mutableStateOf("10") }

    AdminFormDialog(
        title = "新建账号",
        subtitle = "配置登录账号、角色和云盘额度",
        onDismiss = { if (!creating) onDismiss() },
        content = {
            AddTextField(
                value = phone,
                onValueChange = { phone = it },
                label = "手机号",
                placeholder = "请输入手机号",
                enabled = !creating,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
            )
            AddTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = "昵称",
                placeholder = "请输入昵称",
                enabled = !creating,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            AddTextField(
                value = password,
                onValueChange = { password = it },
                label = "初始密码",
                placeholder = "请输入初始密码",
                enabled = !creating,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                AliciaChip(
                    label = "普通用户",
                    selected = role == UserRole.USER,
                    onClick = { role = UserRole.USER },
                    modifier = Modifier.weight(1f),
                )
                AliciaChip(
                    label = "管理员",
                    selected = role == UserRole.ADMIN,
                    onClick = { role = UserRole.ADMIN },
                    modifier = Modifier.weight(1f),
                )
            }
            if (role == UserRole.USER) {
                AddTextField(
                    value = quota,
                    onValueChange = { quota = it },
                    label = "空间额度 GB",
                    placeholder = "例如 10",
                    enabled = !creating,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        footer = {
            AddActionButton(
                label = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                primary = false,
                enabled = !creating,
            )
            AddActionButton(
                label = if (creating) "创建中" else "创建",
                onClick = { onCreate(phone, nickname, password, role, quota) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !creating,
            )
        },
    )
}

@Composable
internal fun UpdateQuotaDialog(
    user: User,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var quota by rememberSaveable(user.id) { mutableStateOf(formatGigabytesInput(user.storageQuotaBytes ?: 0L)) }
    AdminFormDialog(
        title = "调整额度",
        subtitle = user.nickname,
        onDismiss = { if (!busy) onDismiss() },
        content = {
            AddTextField(
                value = quota,
                onValueChange = { quota = it },
                label = "空间额度 GB",
                placeholder = "例如 10",
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        footer = {
            AddActionButton(
                label = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                primary = false,
                enabled = !busy,
            )
            AddActionButton(
                label = if (busy) "保存中" else "保存",
                onClick = { onSubmit(quota) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !busy,
            )
        },
    )
}

@Composable
internal fun ResetPasswordDialog(
    user: User,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var password by rememberSaveable(user.id) { mutableStateOf("") }
    AdminFormDialog(
        title = "重置密码",
        subtitle = user.nickname,
        onDismiss = { if (!busy) onDismiss() },
        content = {
            AddTextField(
                value = password,
                onValueChange = { password = it },
                label = "新密码",
                placeholder = "请输入新密码",
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        },
        footer = {
            AddActionButton(
                label = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                primary = false,
                enabled = !busy,
            )
            AddActionButton(
                label = if (busy) "重置中" else "重置",
                onClick = { onSubmit(password) },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !busy,
            )
        },
    )
}

@Composable
private fun AdminFormDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
    footer: @Composable RowScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .heightIn(max = 640.dp)
                .addCardChrome(shape)
                .clip(shape)
                .background(Color.White)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(title, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(subtitle, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = footer,
            )
        }
    }
}
