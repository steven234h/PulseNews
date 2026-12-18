package com.pulse.news.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulse.news.domain.model.OptionalApiKeys
import com.pulse.news.ui.theme.PulseRed

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiKeysSettingsSheet(
    currentKeys: OptionalApiKeys,
    onSave: (OptionalApiKeys) -> Unit,
    onDismiss: () -> Unit
) {
    var llmApiKey by remember(currentKeys) { mutableStateOf(currentKeys.llmApiKey) }
    var llmApiBaseUrl by remember(currentKeys) { mutableStateOf(currentKeys.llmApiBaseUrl) }
    var llmModelName by remember(currentKeys) { mutableStateOf(currentKeys.llmModelName) }
    var deepLApiKey by remember(currentKeys) { mutableStateOf(currentKeys.deepLApiKey) }

    var newsApiKey by remember(currentKeys) { mutableStateOf(currentKeys.newsApiKey) }
    var gNewsToken by remember(currentKeys) { mutableStateOf(currentKeys.gNewsToken) }
    var tavilyKey by remember(currentKeys) { mutableStateOf(currentKeys.tavilyApiKey) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "高拟人 AI 翻译引擎设置（强烈推荐）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "默认内置 Google / 微软必应 / 有道免 Key 翻译。若嫌传统机翻生硬，填入大模型 Key（推荐硅基流动免费 Qwen 或 DeepSeek）或 DeepL Key 即可升级为科技主编级地道中文意译：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = llmApiBaseUrl.contains("siliconflow.cn", ignoreCase = true),
                    onClick = {
                        llmApiBaseUrl = "https://api.siliconflow.cn/v1"
                        llmModelName = "Qwen/Qwen2.5-7B-Instruct"
                    },
                    label = { Text("硅基流动 (免费 Qwen)", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = llmApiBaseUrl.contains("deepseek.com", ignoreCase = true),
                    onClick = {
                        llmApiBaseUrl = "https://api.deepseek.com/v1"
                        llmModelName = "deepseek-chat"
                    },
                    label = { Text("DeepSeek-V3", fontSize = 12.sp) }
                )
                FilterChip(
                    selected = llmApiBaseUrl.contains("dashscope.aliyuncs.com", ignoreCase = true),
                    onClick = {
                        llmApiBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1"
                        llmModelName = "qwen-turbo"
                    },
                    label = { Text("阿里云通义千问", fontSize = 12.sp) }
                )
            }

            OutlinedTextField(
                value = llmApiKey,
                onValueChange = { llmApiKey = it },
                label = { Text("大模型 API Key（填后优先启用主编级意译）") },
                placeholder = { Text("sk-...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = llmApiBaseUrl,
                onValueChange = { llmApiBaseUrl = it },
                label = { Text("接口 Base URL（兼容 OpenAI 格式）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = llmModelName,
                onValueChange = { llmModelName = it },
                label = { Text("模型名称 Model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = deepLApiKey,
                onValueChange = { deepLApiKey = it },
                label = { Text("DeepL API Key（可选，每月50万字免费）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(2.dp))

            Text(
                text = "全网增强搜索源设置（可选）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "默认内置 27 个免 Key 国际资讯与社区源。如需扩展更多海外实时检索，可按需填写以下 Key：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = newsApiKey,
                onValueChange = { newsApiKey = it },
                label = { Text("NewsAPI Key（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = gNewsToken,
                onValueChange = { gNewsToken = it },
                label = { Text("GNews Token（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = tavilyKey,
                onValueChange = { tavilyKey = it },
                label = { Text("Tavily API Key（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        onSave(
                            OptionalApiKeys(
                                newsApiKey = newsApiKey,
                                gNewsToken = gNewsToken,
                                tavilyApiKey = tavilyKey,
                                llmApiBaseUrl = llmApiBaseUrl,
                                llmApiKey = llmApiKey,
                                llmModelName = llmModelName,
                                deepLApiKey = deepLApiKey
                            )
                        )
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseRed)
                ) {
                    Text("保存配置")
                }
            }
        }
    }
}
