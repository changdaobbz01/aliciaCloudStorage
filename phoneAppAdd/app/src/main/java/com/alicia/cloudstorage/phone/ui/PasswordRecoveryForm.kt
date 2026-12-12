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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PasswordRecoveryForm(
    initialEmail: String,
    style: AddControlStyle,
    sendCode: suspend (String) -> String,
    resetPassword: suspend (String, String, String) -> String,
    onBack: () -> Unit,
    onSuccess: (String, String) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var remaining by rememberSaveable { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val validEmail = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    BackHandler { if (!busy) onBack() }
    LaunchedEffect(remaining) {
        if (remaining > 0) {
            delay(1000)
            remaining--
        }
    }
    fun submit(send: Boolean) {
        if (busy) return
        if (!send && password != repeat) {
            message = "两次输入的新密码不一致。"
            return
        }
        busy = true
        message = ""
        scope.launch {
            try {
                val address = email.trim()
                if (send) {
                    message = sendCode(address)
                    remaining = 60
                } else {
                    onSuccess(address, resetPassword(address, code, password))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.mobileReadableMessage()
            } finally {
                busy = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        AddActionButton(if (remaining > 0) "${remaining} 秒后重发" else "发送验证码", { submit(true) },
            Modifier.fillMaxWidth(), primary = false, enabled = validEmail && !busy && remaining == 0, style = style)
        AddTextField(password, { password = it }, "新密码", "至少 6 位", Modifier.fillMaxWidth(), enabled = !busy,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), style = style)
        AddTextField(repeat, { repeat = it }, "确认新密码", "再次输入新密码", Modifier.fillMaxWidth(), enabled = !busy,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), style = style)
        if (message.isNotEmpty()) Text(message)
        AddActionButton("重置密码", { submit(false) }, Modifier.fillMaxWidth(), primary = true,
            enabled = !busy && validEmail && code.length == 6 && password.length >= 6 && repeat.isNotEmpty(), style = style)
        TextButton(onClick = onBack, enabled = !busy) { Text("返回登录") }
    }
}
