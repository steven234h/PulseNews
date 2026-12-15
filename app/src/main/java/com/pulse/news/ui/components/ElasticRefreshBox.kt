package com.pulse.news.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.pulse.news.R
import com.pulse.news.ui.theme.PulseRed
import kotlinx.coroutines.launch

/**
 * Physics-driven physics container providing:
 * - Rubber-band top pull-down stretch with physical list displacement & Lottie scale/rotation
 * - Threshold haptic feedback & spring-settled refreshing state
 * - Elastic bottom pull-up overscroll stretch that also triggers load-more
 */
@Composable
fun ElasticRefreshBox(
    isRefreshing: Boolean,
    isLoadingMore: Boolean,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    val maxTopPullPx = with(density) { 148.dp.toPx() }
    val triggerThresholdPx = with(density) { 72.dp.toPx() }
    val refreshingHoldPx = with(density) { 56.dp.toPx() }
    val maxBottomPullPx = with(density) { 92.dp.toPx() }
    val bottomTriggerPx = with(density) { 34.dp.toPx() }

    val offsetY = remember { Animatable(0f) }
    var crossedThresholdHaptic by remember { mutableStateOf(false) }

    val currentIsRefreshing by rememberUpdatedState(isRefreshing)
    val currentIsLoadingMore by rememberUpdatedState(isLoadingMore)
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val currentOnLoadMore by rememberUpdatedState(onLoadMore)

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            if (offsetY.value < refreshingHoldPx * 0.5f) {
                offsetY.animateTo(
                    targetValue = refreshingHoldPx,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        } else {
            crossedThresholdHaptic = false
            if (offsetY.value != 0f) {
                offsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }
    }

    val nestedScrollConnection = remember(
        maxTopPullPx,
        triggerThresholdPx,
        refreshingHoldPx,
        maxBottomPullPx,
        bottomTriggerPx
    ) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val currentOffset = offsetY.value
                if (currentOffset > 0f && available.y < 0f) {
                    val newOffset = (currentOffset + available.y).coerceAtLeast(0f)
                    val consumedY = newOffset - currentOffset
                    if (newOffset < triggerThresholdPx) {
                        crossedThresholdHaptic = false
                    }
                    coroutineScope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, consumedY)
                }
                if (currentOffset < 0f && available.y > 0f) {
                    val newOffset = (currentOffset + available.y).coerceAtMost(0f)
                    val consumedY = newOffset - currentOffset
                    coroutineScope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val currentOffset = offsetY.value
                if (available.y > 0f && currentOffset >= 0f) {
                    val fraction = (currentOffset / maxTopPullPx).coerceIn(0f, 0.95f)
                    val resistance = 0.54f * (1f - fraction * 0.72f)
                    val newOffset = (currentOffset + available.y * resistance).coerceIn(0f, maxTopPullPx)
                    if (!crossedThresholdHaptic && newOffset >= triggerThresholdPx) {
                        crossedThresholdHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    coroutineScope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, available.y)
                }
                if (available.y < 0f && currentOffset <= 0f) {
                    val fraction = (-currentOffset / maxBottomPullPx).coerceIn(0f, 0.95f)
                    val resistance = 0.46f * (1f - fraction * 0.72f)
                    val newOffset = (currentOffset + available.y * resistance).coerceIn(-maxBottomPullPx, 0f)
                    coroutineScope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val currentOffset = offsetY.value
                if (currentOffset > 0f) {
                    val shouldTrigger = currentOffset >= triggerThresholdPx && !currentIsRefreshing
                    crossedThresholdHaptic = false
                    if (shouldTrigger) {
                        currentOnRefresh()
                    }
                    val target = if (shouldTrigger || currentIsRefreshing) refreshingHoldPx else 0f
                    offsetY.animateTo(
                        targetValue = target,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                    return Velocity(0f, available.y)
                }
                if (currentOffset < 0f) {
                    if (-currentOffset >= bottomTriggerPx && !currentIsLoadingMore) {
                        currentOnLoadMore()
                    }
                    offsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }
        }
    }

    val pullComposition by rememberLottieComposition(
        LottieCompositionSpec.RawRes(R.raw.lottie_pull_refresh)
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .nestedScroll(nestedScrollConnection)
    ) {
        val currentOffset = offsetY.value
        if (currentOffset > 1f) {
            val headerHeightDp = with(density) { currentOffset.toDp() }
            val pullFraction = (currentOffset / triggerThresholdPx).coerceIn(0f, 1.5f)
            val logoScale = (0.5f + pullFraction * 0.55f).coerceIn(0.5f, 1.08f)
            val statusText = when {
                isRefreshing -> "正在为您推荐新资讯…"
                currentOffset >= triggerThresholdPx -> "松开立即推荐"
                else -> "下拉推荐新热点"
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeightDp)
                    .align(Alignment.TopCenter),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (pullComposition != null) {
                        if (isRefreshing) {
                            LottieAnimation(
                                composition = pullComposition,
                                iterations = LottieConstants.IterateForever,
                                modifier = Modifier
                                    .size(26.dp)
                                    .graphicsLayer {
                                        scaleX = logoScale
                                        scaleY = logoScale
                                    }
                            )
                        } else {
                            LottieAnimation(
                                composition = pullComposition,
                                progress = { (pullFraction * 0.85f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .size(26.dp)
                                    .graphicsLayer {
                                        scaleX = logoScale
                                        scaleY = logoScale
                                        rotationZ = pullFraction * 220f
                                    }
                            )
                        }
                    }
                    Text(
                        text = statusText,
                        fontSize = 12.sp,
                        color = PulseRed,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val off = offsetY.value
                    translationY = off
                    if (off > 0f) {
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleY = 1f + (off / maxTopPullPx) * 0.026f
                    } else if (off < 0f) {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        scaleY = 1f + (-off / maxBottomPullPx) * 0.024f
                    }
                }
        ) {
            content()
        }
    }
}
