package com.pulse.news.ui.detail

import android.annotation.SuppressLint
import android.content.Intent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pulse.news.data.translation.NewsTranslator
import com.pulse.news.domain.model.NewsArticle
import com.pulse.news.domain.model.NewsMedia
import com.pulse.news.ui.components.DomainTagChip
import com.pulse.news.ui.components.DualModeVideoPlayer
import com.pulse.news.ui.components.FeedNetworkImage
import com.pulse.news.ui.components.LottieFavoriteButton
import com.pulse.news.ui.components.RelativeTimeFormatter
import com.pulse.news.ui.components.NewsWebViewSupport
import com.pulse.news.ui.components.WebPageTranslationBridge
import com.pulse.news.ui.components.WebTranslateMode
import com.pulse.news.ui.components.WebViewFullscreenOverlay
import com.pulse.news.ui.components.WebViewHolder
import com.pulse.news.ui.theme.PulseRed
import okhttp3.OkHttpClient

@Composable
fun ArticleDetailScreen(
    uiState: DetailUiState,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    mediaOkHttpClient: OkHttpClient,
    newsTranslator: NewsTranslator,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onImagePreview: (List<String>, Int) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = 原生阅读, 1 = 原文网页

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回"
                )
            }
            Text(
                text = uiState.article?.sourceName ?: "资讯详情",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            uiState.article?.let { article ->
                LottieFavoriteButton(
                    isFavorite = article.isFavorite,
                    onToggle = onToggleFavorite,
                    articleTitle = article.title
                )
                IconButton(
                    onClick = { NewsWebViewSupport.openInExternalBrowser(context, article.articleUrl) }
                ) {
                    Icon(Icons.Filled.OpenInBrowser, contentDescription = "浏览器打开")
                }
                IconButton(
                    onClick = {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${article.title}\n${article.articleUrl}")
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "分享资讯"))
                    }
                ) {
                    Icon(Icons.Filled.Share, contentDescription = "分享")
                }
            }
        }

        val article = uiState.article
        if (uiState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = PulseRed)
            }
            return@Column
        }

        if (article == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("未找到该条资讯", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = PulseRed,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                    color = PulseRed
                )
            }
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("原生精读") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("原文网页") }
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .let { base ->
                    if (selectedTab == 1) base.systemGestureExclusion() else base
                }
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (selectedTab == 0) {
                    NativeReaderContent(
                        article = article,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        mediaOkHttpClient = mediaOkHttpClient,
                        onSwitchToWebView = { selectedTab = 1 },
                        onImagePreview = onImagePreview
                    )
                } else {
                    ArticleFullWebView(
                        url = article.articleUrl,
                        newsTranslator = newsTranslator,
                        onExitToNativeReader = { selectedTab = 0 }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DomainTagChip(domain = article.domainTag)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LottieFavoriteButton(
                        isFavorite = article.isFavorite,
                        onToggle = onToggleFavorite,
                        articleTitle = article.title
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = { selectedTab = if (selectedTab == 0) 1 else 0 },
                        shape = RoundedCornerShape(16.dp),
                        color = PulseRed.copy(alpha = 0.12f)
                    ) {
                        Text(
                            text = if (selectedTab == 0) "查看原文网页" else "返回原生精读",
                            color = PulseRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeReaderContent(
    article: NewsArticle,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    mediaOkHttpClient: OkHttpClient,
    onSwitchToWebView: () -> Unit,
    onImagePreview: (List<String>, Int) -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(bottom = 24.dp)
    ) {
        // Parallax hero cover or DualModeVideoPlayer
        when (val media = article.media) {
            is NewsMedia.Video -> {
                DualModeVideoPlayer(
                    videoUrl = media.videoUrl,
                    articleUrl = article.articleUrl,
                    isDirectStream = media.isDirectStream,
                    mediaOkHttpClient = mediaOkHttpClient,
                    autoPlay = true,
                    onOpenArticleWeb = onSwitchToWebView,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .aspectRatio(16f / 9f)
                )
            }

            is NewsMedia.SingleImage, is NewsMedia.ThreeImages -> {
                val heroUrl = media.primaryCoverUrl()
                if (!heroUrl.isNullOrBlank()) {
                    val allImages = media.allImageUrls()
                    with(sharedTransitionScope) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
                                .clickable { onImagePreview(allImages, 0) }
                        ) {
                            FeedNetworkImage(
                                imageUrl = heroUrl,
                                contentDescription = article.title,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        translationY = scrollState.value * 0.4f
                                    }
                                    .sharedElement(
                                        state = rememberSharedContentState(key = "cover_${article.id}"),
                                        animatedVisibilityScope = animatedVisibilityScope
                                    )
                            )
                        }
                    }
                }
            }

            NewsMedia.TextOnly -> Unit
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            with(sharedTransitionScope) {
                Text(
                    text = article.title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 21.sp,
                        lineHeight = 30.sp
                    ),
                    modifier = Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState(key = "title_${article.id}"),
                        animatedVisibilityScope = animatedVisibilityScope
                    )
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DomainTagChip(domain = article.domainTag)
                Text(
                    text = article.sourceName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = RelativeTimeFormatter.format(article.publishedAtMillis),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (article.isTranslated) {
                    Surface(
                        color = PulseRed.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "已自动译为中文",
                            color = PulseRed,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = article.summary.ifBlank { article.title },
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 27.sp),
                color = MaterialTheme.colorScheme.onSurface
            )

            if (article.isTranslated && !article.originalTitle.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "英文原文参考",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = article.originalTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!article.originalSummary.isNullOrBlank() && article.originalSummary != article.originalTitle) {
                            Text(
                                text = article.originalSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            // Extra images gallery for ThreeImages articles
            if (article.media is NewsMedia.ThreeImages) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "新闻配图（点击可双指缩放预览）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                article.media.imageUrls.forEachIndexed { idx, imgUrl ->
                    FeedNetworkImage(
                        imageUrl = imgUrl,
                        contentDescription = "配图 ${idx + 1}",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onImagePreview(article.media.imageUrls, idx) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onSwitchToWebView,
                colors = ButtonDefaults.buttonColors(containerColor = PulseRed),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Filled.OpenInBrowser, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("查看原网页", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun ArticleFullWebView(
    url: String,
    newsTranslator: NewsTranslator,
    onExitToNativeReader: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableIntStateOf(0) }
    var loadError by remember(url) { mutableStateOf<String?>(null) }
    var translateMode by remember { mutableStateOf(WebTranslateMode.CHINESE) }
    var isTranslatingDom by remember { mutableStateOf(false) }
    var customFullscreenView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    val webViewHolder = remember { WebViewHolder() }
    val lifecycleOwner = LocalLifecycleOwner.current

    BackHandler(enabled = true) {
        if (customFullscreenView != null) {
            customFullscreenView = null
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
            return@BackHandler
        }
        val view = webViewHolder.view
        if (view == null) {
            onExitToNativeReader()
            return@BackHandler
        }
        NewsWebViewSupport.dismissActivePopups(view) { closedCount ->
            if (closedCount > 0) {
                Toast.makeText(context, "已关闭网页弹窗", Toast.LENGTH_SHORT).show()
            } else if (!NewsWebViewSupport.navigateBackSafely(view)) {
                onExitToNativeReader()
            }
        }
    }

    val translationBridge = remember(newsTranslator) {
        WebPageTranslationBridge(
            scope = scope,
            translator = newsTranslator,
            webViewProvider = { webViewHolder.view },
            onTranslatingState = { isTranslatingDom = it }
        )
    }

    LaunchedEffect(translateMode) {
        webViewHolder.view?.let { view ->
            WebPageTranslationBridge.injectTranslationRuntime(view, translateMode)
        }
    }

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

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // In-WebView Auto-Translation Mode Bar (fixed single-line height, zero layout shift)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isTranslatingDom) {
                        CircularProgressIndicator(
                            color = PulseRed,
                            strokeWidth = 1.8.dp,
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Translate,
                            contentDescription = null,
                            tint = PulseRed,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = "网页翻译",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            webViewHolder.view?.let { view ->
                                NewsWebViewSupport.injectPopupCleanerRuntime(view)
                                NewsWebViewSupport.dismissActivePopups(view) { count ->
                                    val msg = if (count > 0) "已清理 $count 个弹窗并解锁滚动" else "已解锁网页滚动限制"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "去弹窗",
                                tint = PulseRed,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = "去弹窗",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = PulseRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    WebTranslateMode.entries.forEach { mode ->
                        val selected = translateMode == mode
                        Surface(
                            onClick = { translateMode = mode },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) PulseRed else MaterialTheme.colorScheme.surface
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewHolder.view = this
                            NewsWebViewSupport.configureWebView(
                                webView = this,
                                context = ctx,
                                backgroundColor = android.graphics.Color.WHITE,
                                initialUrl = url
                            )
                            NewsWebViewSupport.enableEdgeSwipeProtection(this)
                            addJavascriptInterface(translationBridge, "PulseTranslator")
                            webViewClient = NewsWebViewSupport.createWebViewClient(
                                onPageStartedCallback = { loadError = null },
                                onPageFinishedCallback = {
                                    NewsWebViewSupport.injectPopupCleanerRuntime(this)
                                    WebPageTranslationBridge.injectTranslationRuntime(this, translateMode)
                                },
                                onMainFrameErrorCallback = { desc -> loadError = desc }
                            )
                            webChromeClient = NewsWebViewSupport.createWebChromeClient(
                                onProgressChangedCallback = { progress = it },
                                onShowCustomViewCallback = { view, cb ->
                                    customFullscreenView = view
                                    customViewCallback = cb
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
                    update = { view ->
                        if (view.tag != url) {
                            view.tag = url
                            view.loadUrl(url)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (progress in 1..99 || isTranslatingDom) {
                    LinearProgressIndicator(
                        progress = { if (progress in 1..99) progress / 100f else 0.85f },
                        color = PulseRed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .align(Alignment.TopCenter)
                    )
                }
            }
        }

        val errorMsg = loadError
        if (errorMsg != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "原文网页暂无法访问（$errorMsg）",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "部分海外媒体站点可能受当前网络环境限制，可尝试重试或使用系统浏览器打开",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            loadError = null
                            webViewHolder.view?.loadUrl(url)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PulseRed)
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("重试加载")
                    }
                    Button(
                        onClick = { NewsWebViewSupport.openInExternalBrowser(context, url) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                    ) {
                        Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("外部浏览器")
                    }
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
