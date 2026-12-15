package com.pulse.news.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayInputStream

/**
 * Non-state holder so DisposableEffect(lifecycleOwner) never re-runs and destroys the WebView
 * right after AndroidView.factory assigns it.
 */
internal class WebViewHolder(var view: WebView? = null)

internal object NewsWebViewSupport {

    private val AD_AND_POPUP_DOMAINS = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adsafeprotected.com",
        "moatads.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "criteo.net",
        "adnxs.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "casalemedia.com",
        "advertising.com",
        "amazon-adsystem.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "mgid.com",
        "teads.tv",
        "sharethrough.com",
        "smartadserver.com",
        "quantserve.com",
        "scorecardresearch.com",
        "tinypass.com",
        "piano.io"
    )

    @SuppressLint("SetJavaScriptEnabled")
    fun configureWebView(
        webView: WebView,
        context: Context,
        backgroundColor: Int,
        initialUrl: String
    ) {
        webView.apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(backgroundColor)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)

            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webView, true)
            }

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                javaScriptCanOpenWindowsAutomatically = false
                loadsImagesAutomatically = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false

                // Strip "; wv" and "Version/4.0 " so Google News / overseas publishers execute JS redirects properly
                val defaultUa = runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull().orEmpty()
                if (defaultUa.isNotBlank()) {
                    userAgentString = defaultUa
                        .replace("; wv", "")
                        .replace("Version/4.0 ", "")
                }
            }

            tag = initialUrl
        }
    }

    /**
     * Prevents Android 10+ horizontal edge-back gestures from firing immediately across the
     * full height of the WebView (top, middle, and bottom) when swiping on popups or content.
     */
    fun enableEdgeSwipeProtection(webView: WebView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        webView.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            val width = view.width
            val height = view.height
            if (width <= 0 || height <= 0) return@addOnLayoutChangeListener
            val density = view.resources.displayMetrics.density
            val edgeWidthPx = (48f * density).toInt().coerceAtMost(width / 3)
            view.systemGestureExclusionRects = listOf(
                Rect(0, 0, edgeWidthPx, height),
                Rect((width - edgeWidthPx).coerceAtLeast(0), 0, width, height)
            )
        }
    }

    fun isAdOrPopupUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val host = runCatching { Uri.parse(rawUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        if (host.startsWith("adservice.google.")) return true
        return AD_AND_POPUP_DOMAINS.any { domain ->
            host == domain || host.endsWith(".$domain")
        }
    }

    fun createWebViewClient(
        onPageStartedCallback: () -> Unit = {},
        onPageFinishedCallback: () -> Unit = {},
        onMainFrameErrorCallback: (String) -> Unit = {}
    ): WebViewClient {
        return object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme != "http" && scheme != "https") {
                    return true
                }
                if (isAdOrPopupUrl(uri.toString())) {
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (request != null && !request.isForMainFrame && isAdOrPopupUrl(request.url?.toString())) {
                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                onPageStartedCallback()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                onPageFinishedCallback()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString().orEmpty().ifBlank { "网页加载失败" }
                    onMainFrameErrorCallback(desc)
                }
            }
        }
    }

    /**
     * Walks WebView history backwards skipping redirector bounce URLs (Google News / Bing apiclick)
     * and blank/duplicate entries so back-navigation stays reliable.
     */
    fun navigateBackSafely(webView: WebView?): Boolean {
        val view = webView ?: return false
        val history = view.copyBackForwardList()
        val currentIdx = history.currentIndex
        if (currentIdx <= 0) return false
        val currentUrl = normalizeHistoryUrl(view.url ?: history.currentItem?.url.orEmpty())

        for (idx in (currentIdx - 1) downTo 0) {
            val candidateUrl = history.getItemAtIndex(idx)?.url.orEmpty()
            val normalized = normalizeHistoryUrl(candidateUrl)
            if (normalized.isBlank()) continue
            if (normalized == "about:blank") continue
            if (normalized.contains("news.google.com/rss/", ignoreCase = true)) continue
            if (normalized.contains("bing.com/news/apiclick", ignoreCase = true)) continue
            if (currentUrl.isNotBlank() && normalized == currentUrl) continue
            view.goBackOrForward(idx - currentIdx)
            return true
        }
        return false
    }

    private fun normalizeHistoryUrl(url: String): String {
        return url.trim().substringBefore('#').trimEnd('/')
    }

    fun injectPopupCleanerRuntime(webView: WebView) {
        val js = """
            (function() {
              function hasContentElement(el) {
                if (!el || !el.querySelector) return false;
                return !!el.querySelector('article, main, video');
              }

              function isVisible(el) {
                if (!el) return false;
                var st = window.getComputedStyle(el);
                if (!st || st.display === 'none' || st.visibility === 'hidden' || parseFloat(st.opacity) === 0) {
                  return false;
                }
                return el.offsetWidth > 0 && el.offsetHeight > 0;
              }

              function unlockScroll() {
                var targets = [document.documentElement, document.body];
                for (var i = 0; i < targets.length; i++) {
                  var node = targets[i];
                  if (!node) continue;
                  var st = window.getComputedStyle(node);
                  if (st.overflow === 'hidden' || st.overflowY === 'hidden' || st.position === 'fixed') {
                    node.style.setProperty('overflow', 'auto', 'important');
                    node.style.setProperty('overflow-y', 'auto', 'important');
                    node.style.setProperty('position', 'static', 'important');
                    node.style.setProperty('pointer-events', 'auto', 'important');
                  }
                }
              }

              window.__ttDismissPopups = function(aggressive) {
                var closedCount = 0;
                var passiveSelectors = 'ins.adsbygoogle, iframe[src*="doubleclick"], iframe[src*="googlesyndication"], [id^="google_ads_"], shreddit-experience-tree, xpromo-app-selector';
                var passiveEls = document.querySelectorAll(passiveSelectors);
                for (var i = 0; i < passiveEls.length; i++) {
                  var p = passiveEls[i];
                  if (isVisible(p) && !hasContentElement(p)) {
                    p.style.setProperty('display', 'none', 'important');
                    closedCount++;
                  }
                }

                if (aggressive) {
                  var modalSelectors = '[role="dialog"], [aria-modal="true"], [class*="modal" i], [class*="popup" i], [class*="paywall" i], [class*="overlay" i], [class*="consent" i], [class*="cookie" i], [class*="newsletter" i], [id*="modal" i], [id*="popup" i], [id*="cookie" i], [id*="consent" i]';
                  var seen = new Set();
                  var candidates = document.querySelectorAll(modalSelectors);
                  for (var j = 0; j < candidates.length; j++) {
                    var el = candidates[j];
                    if (seen.has(el) || !isVisible(el) || hasContentElement(el)) continue;
                    var st = window.getComputedStyle(el);
                    var pos = st.position;
                    var rect = el.getBoundingClientRect();
                    var vw = window.innerWidth || 360;
                    var vh = window.innerHeight || 640;
                    var areaRatio = (rect.width * rect.height) / Math.max(1, vw * vh);
                    if (pos === 'fixed' || pos === 'sticky' || areaRatio >= 0.18 || el.getAttribute('aria-modal') === 'true' || el.getAttribute('role') === 'dialog') {
                      el.style.setProperty('display', 'none', 'important');
                      seen.add(el);
                      closedCount++;
                    }
                  }

                  var allEls = document.body ? document.body.querySelectorAll('div, section, aside') : [];
                  var vw2 = window.innerWidth || 360;
                  var vh2 = window.innerHeight || 640;
                  for (var k = 0; k < allEls.length; k++) {
                    var node = allEls[k];
                    if (seen.has(node) || !isVisible(node) || hasContentElement(node)) continue;
                    var cst = window.getComputedStyle(node);
                    if (cst.position !== 'fixed') continue;
                    var z = parseInt(cst.zIndex || '0', 10);
                    if (isNaN(z) || z < 40) continue;
                    var nRect = node.getBoundingClientRect();
                    var nRatio = (nRect.width * nRect.height) / Math.max(1, vw2 * vh2);
                    var centered = nRect.top > 20 && nRect.bottom < vh2 - 20 && nRect.width > vw2 * 0.5 && nRect.height > 120;
                    if (nRatio >= 0.18 || centered) {
                      node.style.setProperty('display', 'none', 'important');
                      seen.add(node);
                      closedCount++;
                    }
                  }

                  unlockScroll();
                } else if (closedCount > 0) {
                  unlockScroll();
                }

                return closedCount;
              };

              window.__ttDismissPopups(false);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    fun dismissActivePopups(webView: WebView?, onResult: (Int) -> Unit) {
        if (webView == null) {
            onResult(0)
            return
        }
        webView.evaluateJavascript(
            "(function(){ return (window.__ttDismissPopups ? window.__ttDismissPopups(true) : 0); })();"
        ) { raw ->
            val count = raw?.trim()?.removeSurrounding("\"")?.toIntOrNull() ?: 0
            onResult(count)
        }
    }

    fun createWebChromeClient(
        onProgressChangedCallback: (Int) -> Unit = {},
        onShowCustomViewCallback: (View?, WebChromeClient.CustomViewCallback?) -> Unit,
        onHideCustomViewCallback: () -> Unit
    ): WebChromeClient {
        return object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgressChangedCallback(newProgress)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                onShowCustomViewCallback(view, callback)
            }

            override fun onHideCustomView() {
                onHideCustomViewCallback()
            }
        }
    }

    fun openInExternalBrowser(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

@Composable
internal fun WebViewFullscreenOverlay(
    customView: View?,
    onDismiss: () -> Unit
) {
    if (customView == null) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        AndroidView(
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    (customView.parent as? ViewGroup)?.removeView(customView)
                    addView(
                        customView,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        )
    }
}
