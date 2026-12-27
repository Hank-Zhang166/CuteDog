package com.cutedog.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.cutedog.app.voice.doubao.DoubaoSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DoubaoSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { DoubaoSettings(context) }
    val scope = rememberCoroutineScope()
    var voiceKey by remember { mutableStateOf("") }
    var searchKey by remember { mutableStateOf("") }
    var hasVoiceKey by remember { mutableStateOf(settings.hasVoiceKey) }
    var hasSearchKey by remember { mutableStateOf(settings.hasSearchKey) }
    var readDaily by remember { mutableStateOf(settings.readDailySummaries) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Surface(
            Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).fillMaxWidth().creamCard(28.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("豆包实时语音", style = MaterialTheme.typography.headlineSmall)
                Text("用豆包语音控制台的密钥连接 Seeduplex。填写豆包搜索 Custom 版密钥后，小狗可以按需查网。", style = MaterialTheme.typography.bodyMedium)
                CreamField(
                    voiceKey,
                    { voiceKey = it.take(512) },
                    label = { Text("豆包语音 API Key") },
                    supportingText = { if (hasVoiceKey) Text("已保存。留空沿用。") },
                    modifier = Modifier.fillMaxWidth().testTag("doubao_voice_key"),
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !busy,
                )
                CreamField(
                    searchKey,
                    { searchKey = it.take(512) },
                    label = { Text("豆包搜索 API Key（可选）") },
                    supportingText = { if (hasSearchKey) Text("已保存。留空沿用。") },
                    modifier = Modifier.fillMaxWidth().testTag("doubao_search_key"),
                    shape = RoundedCornerShape(16.dp),
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !busy,
                )
                Text("密钥加密保存在本机。语音抽签默认只把抽中菜名的短句交给豆包朗读。", style = MaterialTheme.typography.labelMedium)
                Column(Modifier.fillMaxWidth().creamCard(20.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("朗读日常查询结果", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        CreamSwitch(readDaily, { if (!busy) readDaily = it },
                            Modifier.testTag("doubao_read_daily").semantics { contentDescription = "朗读日常查询结果" })
                    }
                    Text("开启并保存后，语音提问时会将本次简答发给豆包合成语音。可能包含首条待办、清单件数、纪念日，或首站和时间。",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("经期、物品位置、截图和完整清单不会用于朗读。识别出的日常文字指令只在本机处理。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val canSave = !busy && (voiceKey.isNotBlank() || hasVoiceKey)
                Button(
                    onClick = {
                        if (!busy) {
                            val voice = voiceKey
                            val search = searchKey
                            val daily = readDaily
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { settings.save(voice, search, daily) }
                                    voiceKey = ""
                                    searchKey = ""
                                    onDismiss()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (invalid: IllegalArgumentException) {
                                    error = invalid.message ?: "API Key 格式不正确。"
                                } catch (_: Exception) {
                                    error = "无法加密保存密钥，请重试。"
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (canSave) Modifier.coffeeButton() else Modifier),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onPrimary),
                    enabled = canSave,
                ) { Text(if (busy) "正在保存…" else "保存豆包设置") }
                if (hasVoiceKey || hasSearchKey) {
                    TextButton(
                        onClick = {
                            settings.clear()
                            hasVoiceKey = false
                            hasSearchKey = false
                            readDaily = false
                            voiceKey = ""
                            searchKey = ""
                            error = null
                        },
                        enabled = !busy,
                        modifier = Modifier.align(Alignment.Start),
                    ) { Text("清除本机豆包密钥") }
                }
                TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.align(Alignment.End)) {
                    Text("关闭")
                }
            }
        }
    }
}
