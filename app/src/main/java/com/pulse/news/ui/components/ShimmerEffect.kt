package com.pulse.news.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun rememberShimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_translate"
    )
    val baseColor = Color(0xFFE9ECF0)
    val highlightColor = Color(0xFFF7F8FA)
    return Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(progress - 300f, progress - 300f),
        end = Offset(progress, progress)
    )
}

@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    cornerRadiusDp: Int = 8
) {
    val brush = rememberShimmerBrush()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadiusDp.dp))
            .background(brush)
    )
}

@Composable
fun ShimmerNewsFeedSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Card 1: Single right-image skeleton
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                ShimmerBox(modifier = Modifier.fillMaxWidth().height(18.dp))
                Spacer(Modifier.height(8.dp))
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.75f).height(18.dp))
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShimmerBox(modifier = Modifier.width(46.dp).height(16.dp), cornerRadiusDp = 4)
                    ShimmerBox(modifier = Modifier.width(68.dp).height(16.dp), cornerRadiusDp = 4)
                }
            }
            ShimmerBox(modifier = Modifier.size(width = 116.dp, height = 82.dp), cornerRadiusDp = 10)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Card 2: Three-image skeleton
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            ShimmerBox(modifier = Modifier.fillMaxWidth(0.92f).height(18.dp))
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(3) {
                    ShimmerBox(
                        modifier = Modifier.weight(1f).height(82.dp),
                        cornerRadiusDp = 8
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShimmerBox(modifier = Modifier.width(52.dp).height(16.dp), cornerRadiusDp = 4)
                ShimmerBox(modifier = Modifier.width(80.dp).height(16.dp), cornerRadiusDp = 4)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Card 3: Wide video skeleton
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            ShimmerBox(modifier = Modifier.fillMaxWidth(0.85f).height(18.dp))
            Spacer(Modifier.height(10.dp))
            ShimmerBox(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                cornerRadiusDp = 12
            )
            Spacer(Modifier.height(10.dp))
            ShimmerBox(modifier = Modifier.width(120.dp).height(16.dp), cornerRadiusDp = 4)
        }
    }
}
