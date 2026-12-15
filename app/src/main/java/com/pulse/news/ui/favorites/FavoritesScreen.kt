package com.pulse.news.ui.favorites

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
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
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.roundToInt

@Composable
fun FavoritesScreen(
    uiState: FavoritesUiState,
    undoEvents: SharedFlow<NewsArticle>,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    mediaOkHttpClient: OkHttpClient,
    onSelectDomain: (NewsDomain?) -> Unit,
    onArticleClick: (NewsArticle) -> Unit,
    onRemoveFavorite: (NewsArticle) -> Unit,
    onRestoreFavorite: (NewsArticle) -> Unit,
    onImagePreview: (List<String>, Int) -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var revealedArticleId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && revealedArticleId != null) {
            revealedArticleId = null
        }
    }

    LaunchedEffect(uiState.selectedDomain) {
        revealedArticleId = null
    }

    LaunchedEffect(undoEvents) {
        undoEvents.collect { removed ->
            val result = snackbarHostState.showSnackbar(
                message = "已取消收藏「${removed.title.take(14)}…」",
                actionLabel = "撤销",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                onRestoreFavorite(removed)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(PulseRedDark, PulseRed)))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "我的收藏",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "已永久保存 ${uiState.favorites.size} 条",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp
                )
            }

            DomainFilterBar(
                selectedDomain = uiState.selectedDomain,
                onSelectDomain = onSelectDomain
            )

            if (uiState.favorites.isEmpty()) {
                val emptyComp by rememberLottieComposition(
                    LottieCompositionSpec.RawRes(R.raw.lottie_empty_state)
                )
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (emptyComp != null) {
                            LottieAnimation(
                                composition = emptyComp,
                                iterations = LottieConstants.IterateForever,
                                modifier = Modifier.size(140.dp)
                            )
                        }
                        Text(
                            text = "暂无收藏资讯，点击卡片红心即可本地永久保存",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(
                        items = uiState.favorites,
                        key = { it.id }
                    ) { article ->
                        SwipeRevealUnfavoriteItem(
                            articleId = article.id,
                            isRevealed = revealedArticleId == article.id,
                            onDragStart = {
                                if (revealedArticleId != null && revealedArticleId != article.id) {
                                    revealedArticleId = null
                                }
                            },
                            onExpand = { revealedArticleId = article.id },
                            onCollapse = {
                                if (revealedArticleId == article.id) {
                                    revealedArticleId = null
                                }
                            },
                            onConfirmRemove = { onRemoveFavorite(article) },
                            modifier = Modifier.animateItem(
                                fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow)
                            )
                        ) {
                            NewsFeedCard(
                                article = article,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                mediaOkHttpClient = mediaOkHttpClient,
                                onArticleClick = { clicked ->
                                    if (revealedArticleId != null) {
                                        revealedArticleId = null
                                    } else {
                                        onArticleClick(clicked)
                                    }
                                },
                                onToggleFavorite = onRemoveFavorite,
                                onImagePreview = onImagePreview
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Two-step left-swipe action drawer: swiping left reveals a fixed-width "取消收藏" button
 * without auto-deleting the item, preventing accidental removals during vertical scrolling.
 */
@Composable
private fun SwipeRevealUnfavoriteItem(
    articleId: String,
    isRevealed: Boolean,
    onDragStart: () -> Unit,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onConfirmRemove: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val actionWidth = 92.dp
    val actionWidthPx = with(LocalDensity.current) { actionWidth.toPx() }
    val offsetX = remember(articleId) { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(isRevealed, actionWidthPx) {
        val target = if (isRevealed) -actionWidthPx else 0f
        if (offsetX.value != target) {
            offsetX.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .pointerInput(articleId, actionWidthPx) {
                detectHorizontalDragGestures(
                    onDragStart = { onDragStart() },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        coroutineScope.launch {
                            offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-actionWidthPx, 0f))
                        }
                    },
                    onDragEnd = {
                        coroutineScope.launch {
                            if (offsetX.value <= -actionWidthPx * 0.5f) {
                                onExpand()
                                offsetX.animateTo(
                                    targetValue = -actionWidthPx,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            } else {
                                onCollapse()
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        coroutineScope.launch {
                            offsetX.animateTo(
                                targetValue = if (isRevealed) -actionWidthPx else 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    }
                )
            }
    ) {
        if (offsetX.value < -1f) {
            Box(
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.CenterEnd
            ) {
                Column(
                    modifier = Modifier
                        .width(actionWidth)
                        .fillMaxHeight()
                        .background(PulseRed)
                        .clickable {
                            onCollapse()
                            onConfirmRemove()
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "取消收藏",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "取消收藏",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Box(
            modifier = Modifier.offset { IntOffset(offsetX.value.roundToInt(), 0) }
        ) {
            content()
        }
    }
}
