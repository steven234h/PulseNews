package com.pulse.news.ui.components

import android.annotation.SuppressLint
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient

/**
 * Dual-mode online video player:
 * 1) Direct `.mp4` / `.m3u8` streaming via Jetpack Media3 ExoPlayer.
 * 2) Automatic fallback to hardware-accelerated WebView with fullscreen WebChromeClient
 *    for webpage-embedded `og:video` players or when direct playback fails.
 */
@Composable
fun DualModeVideoPlayer(
    videoUrl: String,
    articleUrl: String,
    isDirectStream: Boolean,
    mediaOkHttpClient: OkHttpClient,
    modifier: Modifier = Modifier,
    autoPlay: Boolean = true,
    onOpenArticleWeb: (() -> Unit)? = null
) {
    var useWebFallback by remember(videoUrl, isDirectStream) { mutableStateOf(!isDirectStream) }
    var isFullscreen by remember { mutableStateOf(false) }

    if (!useWebFallback) {
        ExoPlayerVideoContainer(
            videoUrl = videoUrl,
            mediaOkHttpClient = mediaOkHttpClient,
            autoPlay = autoPlay,
            isFullscreen = isFullscreen,
            onToggleFullscreen = { isFullscreen = !isFullscreen },
            onFallbackToWeb = { useWebFallback = true },
            modifier = modifier
        )
    } else {
        val targetWebUrl = if (videoUrl.startsWith("http")) videoUrl else articleUrl
        WebVideoPlayerContainer(
            url = targetWebUrl,
            onOpenArticleWeb = onOpenArticleWeb,
            modifier = modifier
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerVideoContainer(
    videoUrl: String,
    mediaOkHttpClient: OkHttpClient,
    autoPlay: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onFallbackToWeb: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isBuffering by remember { mutableStateOf(true) }

    val exoPlayer = remember(videoUrl) {
        val dataSourceFactory = OkHttpDataSource.Factory(mediaOkHttpClient)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(videoUrl))
                playWhenReady = autoPlay
                prepare()
            }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                onFallbackToWeb()
            }
        }
        exoPlayer.addListener(listener)

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val playerContent: @Composable (Modifier) -> Unit = { targetModifier ->
        Box(
            modifier = targetModifier
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            if (isBuffering) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier
                        .size(36.dp)
                        .align(Alignment.Center)
                )
            }

            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                    .size(34.dp)
            ) {
                Icon(
                    imageVector = if (isFullscreen) Icons.Filled.Close else Icons.Filled.Fullscreen,
                    contentDescription = if (isFullscreen) "退出全屏" else "全屏播放",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (isFullscreen) {
        Dialog(
            onDismissRequest = onToggleFullscreen,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            playerContent(Modifier.fillMaxSize())
        }
    } else {
        playerContent(modifier.clip(RoundedCornerShape(12.dp)))
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebVideoPlayerContainer(
    url: String,
    modifier: Modifier = Modifier,
    onOpenArticleWeb: (() -> Unit)? = null
) {
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    val webViewHolder = remember { WebViewHolder() }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> webViewHolder.view?.onPause()
                Lifecycle.Event.ON_RESUME -> webViewHolder.view?.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webViewHolder.view?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webViewHolder.view = null
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewHolder.view = this
                    NewsWebViewSupport.configureWebView(
                        webView = this,
                        context = ctx,
                        backgroundColor = android.graphics.Color.BLACK,
                        initialUrl = url
                    )
                    webViewClient = NewsWebViewSupport.createWebViewClient(
                        onPageFinishedCallback = { isLoading = false },
                        onMainFrameErrorCallback = { isLoading = false }
                    )
                    webChromeClient = NewsWebViewSupport.createWebChromeClient(
                        onShowCustomViewCallback = { view, callback ->
                            customFullscreenView = view
                            customViewCallback = callback
                        },
                        onHideCustomViewCallback = {
                            customFullscreenView = null
                            customViewCallback?.onCustomViewHidden()
                            customViewCallback = null
                        }
                    )
                    loadUrl(url)
                }
            },
            update = { webView ->
                if (webView.tag != url) {
                    webView.tag = url
                    webView.loadUrl(url)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isLoading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier
                    .size(32.dp)
                    .align(Alignment.Center)
            )
        }

        if (onOpenArticleWeb != null) {
            Surface(
                onClick = onOpenArticleWeb,
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
            ) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.OpenInBrowser,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = " 网页全屏",
                        color = Color.White,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }

    WebViewFullscreenOverlay(
        customView = customFullscreenView,
        onDismiss = {
            customFullscreenView = null
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
        }
    )
}
