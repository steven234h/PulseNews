package com.pulse.news.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.pulse.news.R
import com.pulse.news.ui.theme.PulseRed

/**
 * Interactive favorite button with Lottie burst particle micro-animation + spring bounce.
 * Unfavoriting asks for confirmation by default to prevent accidental taps while scrolling.
 */
@Composable
fun LottieFavoriteButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 20.dp,
    confirmBeforeUnfavorite: Boolean = true,
    articleTitle: String? = null
) {
    val haptic = LocalHapticFeedback.current
    var playBurst by remember { mutableStateOf(false) }
    var previousState by remember { mutableStateOf(isFavorite) }
    var showUnfavoriteConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isFavorite) {
        if (isFavorite && !previousState) {
            playBurst = true
        }
        previousState = isFavorite
    }

    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.lottie_favorite_burst))
    val burstProgress by animateLottieCompositionAsState(
        composition = composition,
        isPlaying = playBurst,
        iterations = 1,
        restartOnPlay = true
    )

    LaunchedEffect(burstProgress, playBurst) {
        if (playBurst && burstProgress >= 0.99f) {
            playBurst = false
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (isFavorite) 1.12f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "fav_scale"
    )

    Box(
        modifier = modifier
            .size(36.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!isFavorite) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    playBurst = true
                    onToggle()
                } else if (confirmBeforeUnfavorite) {
                    showUnfavoriteConfirmDialog = true
                } else {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggle()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (playBurst && composition != null) {
            LottieAnimation(
                composition = composition,
                progress = { burstProgress },
                modifier = Modifier.size(44.dp)
            )
        }
        Icon(
            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (isFavorite) "取消收藏" else "收藏",
            tint = if (isFavorite) PulseRed else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        )
    }

    if (showUnfavoriteConfirmDialog) {
        val snippet = articleTitle?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (it.length > 36) "${it.take(36)}…" else it
        }
        AlertDialog(
            onDismissRequest = { showUnfavoriteConfirmDialog = false },
            title = {
                Text(
                    text = "确认取消收藏？",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (snippet != null) {
                        "确定要将「$snippet」移出收藏夹吗？"
                    } else {
                        "确定要将该条资讯移出收藏夹吗？"
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showUnfavoriteConfirmDialog = false }) {
                    Text("保留")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnfavoriteConfirmDialog = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggle()
                    }
                ) {
                    Text(
                        text = "取消收藏",
                        color = PulseRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }
}
