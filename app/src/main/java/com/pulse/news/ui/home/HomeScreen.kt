package com.pulse.news.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.pulse.news.R
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsDomain
import com.pulse.news.domain.model.OptionalApiKeys
import com.pulse.news.ui.components.ApiKeysSettingsSheet
import com.pulse.news.ui.components.DomainFilterBar
import com.pulse.news.ui.components.NewsFeedCard
import com.pulse.news.ui.components.ShimmerNewsFeedSkeleton
import com.pulse.news.ui.components.ElasticRefreshBox
import com.pulse.news.ui.theme.PulseRed
import com.pulse.news.ui.theme.PulseRedDark
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    mediaOkHttpClient: OkHttpClient,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSelectDomain: (NewsDomain?) -> Unit,
    onArticleClick: (NewsArticle) -> Unit,
    onToggleFavorite: (NewsArticle) -> Unit,
    onNavigateToSearch: () -> Unit,
    onDismissBanner: () -> Unit,
    onSaveApiKeys: (OptionalApiKeys) -> Unit,
    onImagePreview: (List<String>, Int) -> Unit
) {
    var showSettingsSheet by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.scrollToTopVersion) {
        if (uiState.scrollToTopVersion > 0) {
            listState.scrollToItem(0)
        }
    }

    val shouldAutoLoadMore by remember(
        uiState.canLoadMore,
        uiState.isRefreshing,
        uiState.isLoadingMore
    ) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            total >= 10 && lastVisible >= total - 4 &&
                uiState.canLoadMore && !uiState.isRefreshing && !uiState.isLoadingMore
        }
    }

    LaunchedEffect(shouldAutoLoadMore) {
        if (shouldAutoLoadMore) {
            onLoadMore()
        }
    }

    LaunchedEffect(uiState.refreshBannerMessage) {
        if (uiState.refreshBannerMessage != null) {
            delay(3_200L)
            onDismissBanner()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Signature Pulse Red gradient top search bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(PulseRedDark, PulseRed)
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "今日热讯",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(Color.White.copy(alpha = 0.96f))
                        .clickable(onClick = onNavigateToSearch)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "搜索",
                        tint = PulseRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "全网搜索近30天热点资讯…",
                        color = Color(0xFF7A8189),
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
                IconButton(
                    onClick = { showSettingsSheet = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "搜索源设置",
                        tint = Color.White
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (uiState.articles.size <= 20) {
                        "全球热点 · 实时推荐 ${uiState.articles.size} 条"
                    } else {
                        "全球热点 · 已连续加载 ${uiState.articles.size} 条"
                    },
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (uiState.isBackgroundSyncing) "后台异步更新中，可随时阅读…" else uiState.lastRefreshTimeText,
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 11.sp
                )
            }
        }

        if (uiState.isBackgroundSyncing && uiState.articles.isNotEmpty()) {
            LinearProgressIndicator(
                color = PulseRed,
                trackColor = PulseRed.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
        }

        DomainFilterBar(
            selectedDomain = uiState.selectedDomain,
            onSelectDomain = onSelectDomain
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            ElasticRefreshBox(
                isRefreshing = uiState.isRefreshing,
                isLoadingMore = uiState.isLoadingMore,
                onRefresh = onRefresh,
                onLoadMore = onLoadMore,
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    uiState.isInitialLoading -> {
                        ShimmerNewsFeedSkeleton()
                    }

                    uiState.articles.isEmpty() && uiState.errorMessage != null -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text(
                                    text = uiState.errorMessage,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = onRefresh,
                                    colors = ButtonDefaults.buttonColors(containerColor = PulseRed)
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("重新拉取热点")
                                }
                            }
                        }
                    }

                    uiState.articles.isEmpty() -> {
                        val emptyComp by rememberLottieComposition(
                            LottieCompositionSpec.RawRes(R.raw.lottie_empty_state)
                        )
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (emptyComp != null) {
                                    LottieAnimation(
                                        composition = emptyComp,
                                        iterations = LottieConstants.IterateForever,
                                        modifier = Modifier.size(120.dp)
                                    )
                                }
                                Text(
                                    text = "该领域今日暂无热点，切换「全部」查看",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(
                                items = uiState.articles,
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
                                        fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                        placementSpec = null
                                    )
                                )
                            }

                            item(key = "pulse_load_more_footer") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 18.dp, horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        uiState.isLoadingMore -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    color = PulseRed,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = "正在为您加载更多热点…",
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        !uiState.canLoadMore -> {
                                            Surface(
                                                onClick = onRefresh,
                                                shape = RoundedCornerShape(16.dp),
                                                color = PulseRed.copy(alpha = 0.1f)
                                            ) {
                                                Text(
                                                    text = "已加载全部今日新热点 · 点击换一批",
                                                    fontSize = 12.sp,
                                                    color = PulseRed,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                                )
                                            }
                                        }

                                        else -> {
                                            Text(
                                                text = "继续下滑自动加载更多热点",
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Recommendation-style floating refresh banner
            androidx.compose.animation.AnimatedVisibility(
                visible = uiState.refreshBannerMessage != null,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
            ) {
                Surface(
                    color = PulseRed.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.refreshBannerMessage.orEmpty(),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭提示",
                            tint = Color.White,
                            modifier = Modifier
                                .size(14.dp)
                                .clickable { onDismissBanner() }
                        )
                    }
                }
            }
        }
    }

    if (showSettingsSheet) {
        ApiKeysSettingsSheet(
            currentKeys = uiState.optionalApiKeys,
            onSave = onSaveApiKeys,
            onDismiss = { showSettingsSheet = false }
        )
    }
}
