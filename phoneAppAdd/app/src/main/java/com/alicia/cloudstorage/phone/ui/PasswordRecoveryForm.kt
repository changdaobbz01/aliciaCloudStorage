package com.alicia.cloudstorage.phone.ui

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.alicia.cloudstorage.phone.data.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PasswordRecoveryForm(
    initialEmail: String,
    style: AddControlStyle,
    sendCode: suspend (String) -> String,
    verifyCode: suspend (String, String) -> String,
    resetPassword: suspend (String, String, String) -> String,
    onBack: () -> Unit,
    onSuccess: (String, String) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var code by remember { mutableStateOf("") }
    var resetToken by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var remaining by rememberSaveable { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val validEmail = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    fun restartVerification() {
        resetToken = ""
        code = ""
        password = ""
        repeat = ""
        message = ""
    }
    BackHandler { if (!busy) { if (resetToken.isEmpty()) onBack() else restartVerification() } }
    LaunchedEffect(remaining) {
        if (remaining > 0) {
            delay(1000)
            remaining--
        }
    }
    fun request(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.status == 410 && resetToken.isNotEmpty()) {
                    restartVerification()
                    message = "本次验证已失效，请重新获取验证码。"
                } else {
                    message = e.mobileReadableMessage()
                }
            } finally {
                busy = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (resetToken.isEmpty()) {
            Text("找回密码", style = MaterialTheme.typography.titleLarge)
            AddTextField(email, {
                email = it
                code = ""
                remaining = 0
                message = ""
            }, "已验证的邮箱", "请输入邮箱", Modifier.fillMaxWidth(), enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), style = style)
            AddTextField(code, { code = it.filter { c -> c in '0'..'9' }.take(6) }, "邮箱验证码", "6 位数字",
                Modifier.fillMaxWidth(), enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), style = style)
            AddActionButton(if (remaining > 0) "${remaining} 秒后重发" else "发送验证码", {
                request { message = sendCode(email.trim()); remaining = 60 }
            }, Modifier.fillMaxWidth(), primary = false, enabled = validEmail && !busy && remaining == 0, style = style)
            AddActionButton("验证邮箱", {
                request { resetToken = verifyCode(email.trim(), code); code = "" }
            }, Modifier.fillMaxWidth(), primary = true, enabled = validEmail && !busy && code.length == 6, style = style)
        } else {
            Text("设置新密码", style = MaterialTheme.typography.titleLarge)
            Text("邮箱 ${email.trim()} 已验证，请在 5 分钟内设置新密码。")
            AddTextField(password, { password = it }, "新密码", "至少 6 位", Modifier.fillMaxWidth(), enabled = !busy,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), style = style)
            AddTextField(repeat, { repeat = it }, "确认新密码", "再次输入新密码", Modifier.fillMaxWidth(), enabled = !busy,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), style = style)
            AddActionButton("重置密码", {
                if (password != repeat) message = "两次输入的新密码不一致。"
                else request { onSuccess(email.trim(), resetPassword(email.trim(), resetToken, password)) }
            }, Modifier.fillMaxWidth(), primary = true, enabled = !busy && password.length >= 6 && repeat.isNotEmpty(), style = style)
            TextButton(onClick = ::restartVerification, enabled = !busy) { Text("重新验证邮箱") }
        }
        if (message.isNotEmpty()) Text(message)
        TextButton(onClick = onBack, enabled = !busy) { Text("返回登录") }
    }
}
