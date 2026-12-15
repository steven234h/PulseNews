package com.pulse.news.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.pulse.news.domain.model.OptionalApiKeys
import com.pulse.news.ui.theme.PulseRed

@Composable
fun ApiKeysSettingsSheet(
    currentKeys: OptionalApiKeys,
    onSave: (OptionalApiKeys) -> Unit,
    onDismiss: () -> Unit
) {
    var newsApiKey by remember(currentKeys) { mutableStateOf(currentKeys.newsApiKey) }
    var gNewsToken by remember(currentKeys) { mutableStateOf(currentKeys.gNewsToken) }
    var tavilyKey by remember(currentKeys) { mutableStateOf(currentKeys.tavilyApiKey) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "全网增强搜索源设置（可选）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "默认内置 Google 新闻、Bing 资讯、中新网/央视/IT之家等免 Key 公开源，开箱即用。如需扩展更多海外实时检索结果，可按需填写以下 Key：",
                style = MaterialTheme.typography.bodyMedium,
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
                                tavilyApiKey = tavilyKey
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
