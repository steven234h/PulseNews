package com.pulse.news.ui.search

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.pulse.news.R
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.ui.components.DomainFilterBar
import com.pulse.news.ui.components.NewsFeedCard
import com.pulse.news.ui.theme.PulseRed
import com.pulse.news.ui.theme.PulseRedDark
import okhttp3.OkHttpClient

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    uiState: SearchUiState,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    mediaOkHttpClient: OkHttpClient,
    onQueryChanged: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onSelectDomain: (NewsDomain?) -> Unit,
    onArticleClick: (NewsArticle) -> Unit,
    onToggleFavorite: (NewsArticle) -> Unit,
    onClearHistory: () -> Unit,
    onImagePreview: (List<String>, Int) -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val hotKeywords = listOf(
        "OpenAI", "DeepSeek", "通义千问", "Anthropic", "DeepMind",
        "NVIDIA", "GitHub 热榜", "Hugging Face", "大模型", "智能体"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Pulse Red Search Bar Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(PulseRedDark, PulseRed))
                )
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = PulseRed,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (uiState.query.isEmpty()) {
                        Text(
                            text = "输入关键词，检索最近30天全网新闻",
                            color = Color(0xFF9CA3AF),
                            fontSize = 14.sp,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = uiState.query,
                        onValueChange = onQueryChanged,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color(0xFF1A1C1E),
                            fontSize = 14.sp
                        ),
                        cursorBrush = SolidColor(PulseRed),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                onSubmitSearch(uiState.query)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (uiState.query.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "清空",
                        tint = Color(0xFF9CA3AF),
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onQueryChanged("") }
                    )
                }
            }

            Text(
                text = "搜索",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        keyboardController?.hide()
                        onSubmitSearch(uiState.query)
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        if (uiState.hasSearched && (uiState.results.isNotEmpty() || !uiState.isSearching)) {
            DomainFilterBar(
                selectedDomain = uiState.selectedDomain,
                onSelectDomain = onSelectDomain
            )
        }

        if (uiState.isSearching && uiState.results.isNotEmpty()) {
            LinearProgressIndicator(
                color = PulseRed,
                trackColor = PulseRed.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
        }

        when {
            uiState.isSearching && uiState.results.isEmpty() -> {
                val radarComp by rememberLottieComposition(
                    LottieCompositionSpec.RawRes(R.raw.lottie_radar_scan)
                )
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (radarComp != null) {
                            LottieAnimation(
                                composition = radarComp,
                                iterations = LottieConstants.IterateForever,
                                modifier = Modifier.size(130.dp)
                            )
                        }
                        Text(
                            text = "正在全网实时检索「${uiState.submittedQuery}」近30天新闻…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            !uiState.hasSearched -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    if (uiState.searchHistory.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "最近搜索",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontSize = 15.sp
                                )
                                IconButton(
                                    onClick = onClearHistory,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "清除历史",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                uiState.searchHistory.forEach { term ->
                                    KeywordChip(
                                        text = term,
                                        onClick = {
                                            keyboardController?.hide()
                                            onSubmitSearch(term)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "全网热搜词（近30天聚合）",
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 15.sp
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            hotKeywords.forEach { kw ->
                                KeywordChip(
                                    text = kw,
                                    isHot = kw == "OpenAI" || kw == "DeepSeek" || kw == "通义千问",
                                    onClick = {
                                        keyboardController?.hide()
                                        onSubmitSearch(kw)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            uiState.results.isEmpty() -> {
                val emptyComp by rememberLottieComposition(
                    LottieCompositionSpec.RawRes(R.raw.lottie_empty_state)
                )
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        if (emptyComp != null) {
                            LottieAnimation(
                                composition = emptyComp,
                                iterations = LottieConstants.IterateForever,
                                modifier = Modifier.size(130.dp)
                            )
                        }
                        Text(
                            text = uiState.errorMessage ?: "近30天内暂未找到相关资讯，换个关键词试试",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item(key = "search_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (uiState.isSearching) {
                                val miniRadarComp by rememberLottieComposition(
                                    LottieCompositionSpec.RawRes(R.raw.lottie_radar_scan)
                                )
                                if (miniRadarComp != null) {
                                    LottieAnimation(
                                        composition = miniRadarComp,
                                        iterations = LottieConstants.IterateForever,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (uiState.isSearching) {
                                    "正在异步检索更多海外源（已加载 ${uiState.results.size} 条，可直接点击阅读）…"
                                } else {
                                    "共找到 ${uiState.results.size} 条「${uiState.submittedQuery}」近30天全球资讯"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                    }
                    items(
                        items = uiState.results,
                        key = { it.id }
                    ) { article ->
                        NewsFeedCard(
                            article = article,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            mediaOkHttpClient = mediaOkHttpClient,
                            onArticleClick = onArticleClick,
                            onToggleFavorite = onToggleFavorite,
                            onImagePreview = onImagePreview,
                            modifier = Modifier.animateItem(
                                fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow)
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeywordChip(
    text: String,
    isHot: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isHot) PulseRed.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surface
    ) {
        Text(
            text = if (isHot) "热 $text" else text,
            color = if (isHot) PulseRed else MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = if (isHot) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}
