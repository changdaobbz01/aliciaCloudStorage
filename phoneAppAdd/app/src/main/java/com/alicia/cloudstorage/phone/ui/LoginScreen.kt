package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alicia.cloudstorage.phone.R

@Composable
internal fun LoginScreen(
    submitting: Boolean,
    sendingCode: Boolean,
    registering: Boolean,
    onLogin: (String, String) -> Unit,
    onRequestResetCode: suspend (String) -> String,
    onVerifyResetCode: suspend (String, String) -> String,
    onResetPassword: suspend (String, String, String) -> String,
    onNotice: (String) -> Unit,
    onRequestRegistrationCode: (String) -> Unit,
    onRegister: (String, String, String, String) -> Unit,
) {
    var authMode by rememberSaveable { mutableStateOf("login") }
    var identifier by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var registerEmail by rememberSaveable { mutableStateOf("") }
    var registerCode by rememberSaveable { mutableStateOf("") }
    var registerNickname by rememberSaveable { mutableStateOf("") }
    var registerPassword by rememberSaveable { mutableStateOf("") }
    var registerPasswordVisible by rememberSaveable { mutableStateOf(false) }
    val busy = submitting || sendingCode || registering
    val loginEnabled = !busy && identifier.isNotBlank() && password.isNotBlank()
    val registerEnabled = !busy &&
        registerEmail.isNotBlank() &&
        registerCode.isNotBlank() &&
        registerNickname.isNotBlank() &&
        registerPassword.isNotBlank()
    val cardCorner = 26.dp
    val loginShape = RoundedCornerShape(cardCorner)
    val pageInset = if (LocalConfiguration.current.screenWidthDp < 360) 16.dp else 23.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = pageInset, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            LoginBrandHeader()
            Spacer(modifier = Modifier.height(30.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val radius = cardCorner.toPx()
                        val verticalOffset = 2.dp.toPx()
                        // Layer translucent fills so the card edge stays soft across Android renderers.
                        for (step in 10 downTo 1) {
                            val spread = step.dp.toPx()
                            val expansion = 2 * spread
                            drawRoundRect(
                                color = Color(0xFF4769A3).copy(alpha = .005f),
                                topLeft = Offset(-spread, verticalOffset - spread),
                                size = Size(size.width + expansion, size.height + expansion),
                                cornerRadius = CornerRadius(radius + spread),
                            )
                        }
                    }
                    .clip(loginShape)
                    .background(PanelWhite)
                    .addCardChrome(loginShape)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) authCard@{
                if (authMode == "recover") {
                    PasswordRecoveryForm(
                        initialEmail = identifier.takeIf { '@' in it }.orEmpty(),
                        style = LoginControlStyle,
                        sendCode = onRequestResetCode,
                        verifyCode = onVerifyResetCode,
                        resetPassword = onResetPassword,
                        onBack = { authMode = "login" },
                        onSuccess = { email, message ->
                            identifier = email
                            password = ""
                            authMode = "login"
                            onNotice(message)
                        },
                    )
                    return@authCard
                }
                Text(
                    text = if (authMode == "login") "欢迎回来" else "创建账号",
                    color = Ink,
                    fontSize = 23.sp,
                    lineHeight = 29.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = if (authMode == "login") "登录后继续管理你的云端文件" else "使用邮箱验证码开通个人空间",
                    color = Muted,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AliciaChip(
                        label = "登录",
                        selected = authMode == "login",
                        onClick = { authMode = "login" },
                        modifier = Modifier.weight(1f),
                        colors = OutlinedAliciaChipColors,
                    )
                    AliciaChip(
                        label = "注册",
                        selected = authMode == "register",
                        onClick = { authMode = "register" },
                        modifier = Modifier.weight(1f),
                        colors = OutlinedAliciaChipColors,
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))

                if (authMode == "login") {
                    AddTextField(
                        style = LoginControlStyle,
                        value = identifier,
                        onValueChange = { identifier = it },
                        label = "手机号或邮箱",
                        placeholder = "请输入手机号或邮箱",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    AddTextField(
                        style = LoginControlStyle,
                        value = password,
                        onValueChange = { password = it },
                        label = "密码",
                        placeholder = "请输入登录密码",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (loginEnabled) onLogin(identifier.trim(), password)
                            },
                        ),
                        trailingContent = {
                            PasswordVisibilityButton(
                                visible = passwordVisible,
                                onToggle = { passwordVisible = !passwordVisible },
                            )
                        },
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    AddActionButton(
                        style = LoginControlStyle,
                        label = if (submitting) "正在登录..." else "登录",
                        onClick = { onLogin(identifier.trim(), password) },
                        primary = true,
                        enabled = loginEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    )
                    TextButton(
                        onClick = { password = ""; authMode = "recover" },
                        enabled = !busy,
                    ) { Text("忘记密码") }
                } else {
                    AddTextField(
                        style = LoginControlStyle,
                        value = registerEmail,
                        onValueChange = { registerEmail = it },
                        label = "邮箱",
                        placeholder = "请输入邮箱",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                        AddTextField(
                            style = LoginControlStyle,
                            value = registerCode,
                            onValueChange = { value -> registerCode = value.filter(Char::isDigit).take(6) },
                            label = "验证码",
                            placeholder = "6 位数字",
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Next,
                            ),
                        )
                        AddActionButton(
                            style = LoginControlStyle,
                            label = if (sendingCode) "发送中" else "发送",
                            onClick = { onRequestRegistrationCode(registerEmail.trim()) },
                            primary = false,
                            enabled = !busy && registerEmail.isNotBlank(),
                            modifier = Modifier
                                .width(92.dp)
                                .height(54.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    AddTextField(
                        style = LoginControlStyle,
                        value = registerNickname,
                        onValueChange = { registerNickname = it },
                        label = "昵称",
                        placeholder = "请输入昵称",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    AddTextField(
                        style = LoginControlStyle,
                        value = registerPassword,
                        onValueChange = { registerPassword = it },
                        label = "密码",
                        placeholder = "至少 6 位",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        visualTransformation = if (registerPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (registerEnabled) {
                                    onRegister(registerEmail.trim(), registerCode.trim(), registerNickname.trim(), registerPassword)
                                }
                            },
                        ),
                        trailingContent = {
                            PasswordVisibilityButton(
                                visible = registerPasswordVisible,
                                onToggle = { registerPasswordVisible = !registerPasswordVisible },
                            )
                        },
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    AddActionButton(
                        style = LoginControlStyle,
                        label = if (registering) "正在注册..." else "注册并登录",
                        onClick = { onRegister(registerEmail.trim(), registerCode.trim(), registerNickname.trim(), registerPassword) },
                        primary = true,
                        enabled = registerEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun LoginBrandHeader() {
    Box(
        modifier = Modifier
            .size(width = 160.dp, height = 104.dp)
            .drawBehind {
                val blueCenter = Offset(center.x - 9.dp.toPx(), center.y)
                val violetCenter = Offset(center.x + 12.dp.toPx(), center.y + 7.dp.toPx())
                val blueRadius = 76.dp.toPx()
                val violetRadius = 66.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFB2D8FF).copy(alpha = .28f), Color.Transparent),
                        center = blueCenter,
                        radius = blueRadius,
                    ),
                    radius = blueRadius,
                    center = blueCenter,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFC5C5FF).copy(alpha = .2f), Color.Transparent),
                        center = violetCenter,
                        radius = violetRadius,
                    ),
                    radius = violetRadius,
                    center = violetCenter,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_alicia_cloud_logo),
            contentDescription = null,
            modifier = Modifier.size(104.dp),
        )
    }
    Spacer(modifier = Modifier.height(18.dp))
    Image(
        painter = painterResource(R.drawable.alicia_login_wordmark),
        contentDescription = "Alicia 云盘，轻量文件工作台",
        modifier = Modifier.size(width = 156.dp, height = 72.dp),
    )
}

@Composable
private fun PasswordVisibilityButton(
    visible: Boolean,
    onToggle: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .noRippleClickable(
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = if (visible) "隐藏密码" else "显示密码",
            ) { onToggle() },
        contentAlignment = Alignment.Center,
    ) {
        ReferenceIcon(
            asset = ReferenceAsset.EyeGray,
            contentDescription = if (visible) "隐藏密码" else "显示密码",
            modifier = Modifier.size(24.dp),
            tint = if (visible) PrimaryBlueDeep else Color(0xFF64738F),
        )
    }
}
