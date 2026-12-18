package com.pulse.news.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsMedia
import com.pulse.news.ui.theme.PulseRed
import okhttp3.OkHttpClient

/**
 * Polymorphic Pulse feed card supporting TextOnly, SingleImage (right-aligned thumb),
 * ThreeImages (3-column grid), and Video (wide 16:9 cover with inline or detail streaming).
 */
@Composable
fun NewsFeedCard(
    article: NewsArticle,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    mediaOkHttpClient: OkHttpClient,
    onArticleClick: (NewsArticle) -> Unit,
    onToggleFavorite: (NewsArticle) -> Unit,
    onImagePreview: (List<String>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var playVideoInline by remember(article.id) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .springPressScale(onClick = { onArticleClick(article) })
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            when (val media = article.media) {
                NewsMedia.TextOnly -> {
                    TextOnlyCardBody(
                        article = article,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        onToggleFavorite = onToggleFavorite
                    )
                }

                is NewsMedia.SingleImage -> {
                    var singleImageFailed by remember(article.id, media.imageUrl) { mutableStateOf(false) }
                    if (singleImageFailed) {
                        TextOnlyCardBody(
                            article = article,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onToggleFavorite = onToggleFavorite
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                HeadlineText(
                                    article = article,
                                    sharedTransitionScope = sharedTransitionScope,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    maxLines = 3
                                )
                                Spacer(Modifier.height(10.dp))
                                ArticleMetaFooter(article = article, onToggleFavorite = onToggleFavorite)
                            }

                            with(sharedTransitionScope) {
                                FeedNetworkImage(
                                    imageUrl = media.imageUrl,
                                    contentDescription = article.title,
                                    onAllFailed = { singleImageFailed = true },
                                    modifier = Modifier
                                        .size(width = 116.dp, height = 82.dp)
                                        .sharedElement(
                                            state = rememberSharedContentState(key = "cover_${article.id}"),
                                            animatedVisibilityScope = animatedVisibilityScope
                                        )
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onImagePreview(listOf(media.imageUrl), 0) }
                                )
                            }
                        }
                    }
                }

                is NewsMedia.ThreeImages -> {
                    var failedUrls by remember(article.id) { mutableStateOf(emptySet<String>()) }
                    val visibleUrls = media.imageUrls.filter { it !in failedUrls }
                    if (visibleUrls.isEmpty()) {
                        TextOnlyCardBody(
                            article = article,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onToggleFavorite = onToggleFavorite
                        )
                    } else {
                        HeadlineText(
                            article = article,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            maxLines = 2
                        )
                        OriginalTitleHint(article)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            visibleUrls.forEachIndexed { idx, imgUrl ->
                                val baseModifier = Modifier
                                    .weight(1f)
                                    .height(84.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onImagePreview(visibleUrls, idx) }

                                val finalModifier = if (idx == 0) {
                                    with(sharedTransitionScope) {
                                        baseModifier.sharedElement(
                                            state = rememberSharedContentState(key = "cover_${article.id}"),
                                            animatedVisibilityScope = animatedVisibilityScope
                                        )
                                    }
                                } else {
                                    baseModifier
                                }

                                FeedNetworkImage(
                                    imageUrl = imgUrl,
                                    contentDescription = "${article.title} 图${idx + 1}",
                                    onAllFailed = { failedUrls = failedUrls + imgUrl },
                                    modifier = finalModifier
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        ArticleMetaFooter(article = article, onToggleFavorite = onToggleFavorite)
                    }
                }

                is NewsMedia.Video -> {
                    HeadlineText(
                        article = article,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        maxLines = 2
                    )
                    OriginalTitleHint(article)
                    Spacer(Modifier.height(10.dp))

                    if (playVideoInline) {
                        DualModeVideoPlayer(
                            videoUrl = media.videoUrl,
                            articleUrl = article.articleUrl,
                            isDirectStream = media.isDirectStream,
                            mediaOkHttpClient = mediaOkHttpClient,
                            autoPlay = true,
                            onOpenArticleWeb = { onArticleClick(article) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF14171A))
                                .clickable { playVideoInline = true }
                        ) {
                            if (!media.coverImageUrl.isNullOrBlank()) {
                                with(sharedTransitionScope) {
                                    FeedNetworkImage(
                                        imageUrl = media.coverImageUrl,
                                        contentDescription = article.title,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .sharedElement(
                                                state = rememberSharedContentState(key = "cover_${article.id}"),
                                                animatedVisibilityScope = animatedVisibilityScope
                                            )
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = 0.08f),
                                                Color.Black.copy(alpha = 0.55f)
                                            )
                                        )
                                    )
                            )
                            Surface(
                                color = PulseRed.copy(alpha = 0.92f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(52.dp)
                                    .align(Alignment.Center)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = "播放视频",
                                        tint = Color.White,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = media.durationLabel ?: if (media.isDirectStream) "高清视频" else "网页视频",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    ArticleMetaFooter(article = article, onToggleFavorite = onToggleFavorite)
                }
            }
        }
        HorizontalDivider(
            thickness = 0.6.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun HeadlineText(
    article: NewsArticle,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    maxLines: Int
) {
    with(sharedTransitionScope) {
        Text(
            text = article.title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 23.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "title_${article.id}"),
                animatedVisibilityScope = animatedVisibilityScope
            )
        )
    }
}

@Composable
private fun ArticleMetaFooter(
    article: NewsArticle,
    onToggleFavorite: (NewsArticle) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DomainTagChip(domain = article.domainTag)
            Text(
                text = if (article.isTranslated) "${article.sourceName} · 中文译" else article.sourceName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = RelativeTimeFormatter.format(article.publishedAtMillis),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Spacer(Modifier.width(4.dp))
        LottieFavoriteButton(
            isFavorite = article.isFavorite,
            onToggle = { onToggleFavorite(article) },
            articleTitle = article.title
        )
    }
}

@Composable
private fun OriginalTitleHint(article: NewsArticle) {
    val orig = article.originalTitle?.takeIf { article.isTranslated } ?: return
    Spacer(Modifier.height(3.dp))
    Text(
        text = orig,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun TextOnlyCardBody(
    article: NewsArticle,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onToggleFavorite: (NewsArticle) -> Unit
) {
    HeadlineText(
        article = article,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        maxLines = 2
    )
    if (article.summary.isNotBlank() && article.summary != article.title) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = article.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
    Spacer(Modifier.height(10.dp))
    ArticleMetaFooter(article = article, onToggleFavorite = onToggleFavorite)
}

@Composable
fun FeedNetworkImage(
    imageUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    targetWidth: Int = 720,
    onAllFailed: (() -> Unit)? = null
) {
    val candidates = remember(imageUrl, targetWidth) {
        ImageUrlFallbackResolver.buildCandidates(imageUrl, targetWidth)
    }
    if (candidates.isEmpty()) {
        LaunchedEffect(imageUrl) { onAllFailed?.invoke() }
        return
    }
    var attemptIndex by remember(imageUrl) { mutableIntStateOf(0) }
    val activeUrl = candidates[attemptIndex.coerceIn(0, candidates.lastIndex)]

    SubcomposeAsyncImage(
        model = activeUrl,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier,
        onError = {
            if (attemptIndex < candidates.lastIndex) {
                attemptIndex += 1
            } else {
                onAllFailed?.invoke()
            }
        },
        loading = {
            ShimmerBox(modifier = Modifier.fillMaxSize(), cornerRadiusDp = 0)
        },
        error = {
            if (attemptIndex < candidates.lastIndex) {
                ShimmerBox(modifier = Modifier.fillMaxSize(), cornerRadiusDp = 0)
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
        }
    )
}
