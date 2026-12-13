package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.data.User
import com.alicia.cloudstorage.phone.data.isAdmin

@Composable
internal fun MeAdminPage(
    paddingValues: PaddingValues,
    team: TeamUiState,
    currentUser: User,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onCreateUser: () -> Unit,
    onEditQuota: (User) -> Unit,
    onResetPassword: (User) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize().testTag("admin-users")
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AddTopBackButton(onClick = onBack)
                Column(modifier = Modifier.weight(1f)) {
                    Text("账号管理", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                    Text("当前账号：${currentUser.nickname}", color = Muted, fontSize = 13.sp)
                }
                HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新", onRefresh)
            }
        }
        item {
            Button(
                onClick = onCreateUser,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryBlueDeep,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ManageAccounts,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("新建账号", fontWeight = FontWeight.ExtraBold)
            }
        }
        when {
            team.loading -> item { LoadingCard("正在加载账号") }
            team.error != null -> item { ErrorCard(team.error, onRefresh) }
            team.users.isEmpty() -> item { EmptyCard("暂无账号") }
            else -> items(team.users, key = { it.id }) { itemUser ->
                UserCard(
                    user = itemUser,
                    busy = team.quotaUserId == itemUser.id || team.passwordUserId == itemUser.id,
                    onEditQuota = { onEditQuota(itemUser) },
                    onResetPassword = { onResetPassword(itemUser) },
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.addCardChrome(RoundedCornerShape(22.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
internal fun TeamScreen(
    paddingValues: PaddingValues,
    team: TeamUiState,
    currentUser: User,
    onRefresh: () -> Unit,
    onCreateUser: () -> Unit,
    onEditQuota: (User) -> Unit,
    onResetPassword: (User) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize().testTag("admin-users")
            .padding(paddingValues)
            .background(ScreenBackground),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("账号管理", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("当前账号：${currentUser.nickname}", color = Muted, fontSize = 12.sp)
                }
                HeaderIconButton(ReferenceAsset.RefreshBlack, "刷新", onRefresh)
            }
        }

        item {
            Button(
                onClick = onCreateUser,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryBlueDeep,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ManageAccounts,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("新建账号", fontWeight = FontWeight.ExtraBold)
            }
        }

        item {
            when {
                team.loading -> LoadingCard("正在加载账号")
                team.error != null -> ErrorCard(team.error, onRefresh)
                team.users.isEmpty() -> EmptyCard("暂无账号")
                else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    team.users.forEach { user ->
                        UserCard(
                            user = user,
                            busy = team.quotaUserId == user.id || team.passwordUserId == user.id,
                            onEditQuota = { onEditQuota(user) },
                            onResetPassword = { onResetPassword(user) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserCard(
    user: User,
    busy: Boolean,
    onEditQuota: () -> Unit,
    onResetPassword: () -> Unit,
) {
    Card(
        modifier = Modifier.testTag("admin-user-${user.id}").addCardChrome(RoundedCornerShape(22.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(22.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(url = null, fallback = user.nickname, size = 48.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(user.nickname, color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("${userAccountLabel(user)} · ${formatRole(user.role)}", color = Muted, fontSize = 12.sp)
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
            Text(userUsageLabel(user), color = Muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onEditQuota,
                    enabled = !busy && !user.isAdmin,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("额度") }
                OutlinedButton(
                    onClick = onResetPassword,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("重置密码") }
            }
        }
    }
}
