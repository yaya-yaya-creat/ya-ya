package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.utils.JsonInstant

/**
 * 多地址 / 多 Key 编辑卡。
 *
 * 数据仍然落在 baseUrl / apiKey 这两个字符串字段里（换行分隔），
 * 运行时由 BaseUrlFailover / KeyRoulette 负责轮换，所以这里只做可视化增删。
 */
@Composable
fun MultiEndpointCard(
    provider: ProviderSetting,
    onProviderChange: (ProviderSetting) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isApiKey = provider is ProviderSetting.ApiKey
    var newKey by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }

    val keys = remember(provider) { readList(provider, "apiKey") }
    val urls = remember(provider) { readList(provider, "baseUrl") }
    val activeUrlIndex = remember(provider) { readInt(provider, "baseUrlIndex") }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("多地址 / 多 Key（自动轮换）", style = MaterialTheme.typography.titleSmall)
        Text(
            "同一个提供商可以配多个地址和多个 Key：请求前会自动挑一个能通的地址，Key 按 LRU 轮换。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (isApiKey) {
            Text("API Key（" + keys.size + "）", style = MaterialTheme.typography.labelLarge)
            keys.forEachIndexed { index, value ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { v ->
                            val next = keys.toMutableList().also { it[index] = v }
                            onProviderChange(writeList(provider, "apiKey", next))
                        },
                        label = { Text(if (index == 0) "主 Key" else "备用 " + index) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.weight(1f),
                    )
                    if (keys.size > 1) {
                        IconButton(onClick = {
                            val next = keys.toMutableList().also { it.removeAt(index) }
                            onProviderChange(writeList(provider, "apiKey", next))
                        }) { Text("✕") }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = newKey,
                    onValueChange = { newKey = it },
                    label = { Text("新增备用 Key") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    if (newKey.isNotBlank()) {
                        onProviderChange(writeList(provider, "apiKey", keys + newKey.trim()))
                        newKey = ""
                    }
                }) { Text("+ 添加") }
            }
        }

        if (urls.isNotEmpty() || provider is ProviderSetting.OpenAI) {
            Text("Base URL（" + urls.size + "）", style = MaterialTheme.typography.labelLarge)
            urls.forEachIndexed { index, value ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { v ->
                            val next = urls.toMutableList().also { it[index] = v }
                            onProviderChange(writeList(provider, "baseUrl", next))
                        },
                        label = { Text(if (index == 0) "主地址" else "备用 " + index) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    if (index == activeUrlIndex) {
                        Text("使用中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    } else {
                        TextButton(onClick = { onProviderChange(writeField(provider, "baseUrlIndex", index)) }) {
                            Text("用这个")
                        }
                    }
                    if (urls.size > 1) {
                        IconButton(onClick = {
                            val next = urls.toMutableList().also { it.removeAt(index) }
                            onProviderChange(writeList(provider, "baseUrl", next))
                        }) { Text("✕") }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = newUrl,
                    onValueChange = { newUrl = it },
                    label = { Text("新增备用地址") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    if (newUrl.isNotBlank()) {
                        onProviderChange(writeList(provider, "baseUrl", urls + newUrl.trim()))
                        newUrl = ""
                    }
                }) { Text("+ 添加") }
            }
        }
    }
}

private fun readList(provider: ProviderSetting, field: String): List<String> {
    val raw = readField(provider, field) ?: return emptyList()
    return raw.split(Regex("[\\s,]+")).map { it.trim() }.filter { it.isNotBlank() }
}

private fun readField(provider: ProviderSetting, field: String): String? =
    runCatching {
        JsonInstant.encodeToJsonElement(ProviderSetting.serializer(), provider)
            .jsonObject[field]?.jsonPrimitive?.content
    }.getOrNull()

private fun writeList(provider: ProviderSetting, field: String, values: List<String>): ProviderSetting =
    runCatching {
        val obj = JsonInstant.encodeToJsonElement(ProviderSetting.serializer(), provider)
            .jsonObject.toMutableMap()
        obj[field] = JsonPrimitive(values.joinToString("\n"))
        JsonInstant.decodeFromJsonElement(ProviderSetting.serializer(), kotlinx.serialization.json.JsonObject(obj))
    }.getOrDefault(provider)

private fun readInt(provider: ProviderSetting, field: String): Int =
    runCatching {
        JsonInstant.encodeToJsonElement(ProviderSetting.serializer(), provider)
            .jsonObject[field]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
    }.getOrDefault(0)

private fun writeField(provider: ProviderSetting, field: String, value: Int): ProviderSetting =
    runCatching {
        val obj = JsonInstant.encodeToJsonElement(ProviderSetting.serializer(), provider)
            .jsonObject.toMutableMap()
        obj[field] = JsonPrimitive(value)
        JsonInstant.decodeFromJsonElement(ProviderSetting.serializer(), kotlinx.serialization.json.JsonObject(obj))
    }.getOrDefault(provider)
