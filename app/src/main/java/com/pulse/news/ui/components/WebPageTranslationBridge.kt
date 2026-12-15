package com.pulse.news.ui.components

import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.pulse.news.data.translation.NewsTranslator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject

enum class WebTranslateMode(val label: String, val jsMode: String) {
    CHINESE("中文译读", "zh"),
    BILINGUAL("双语对照", "bi"),
    ORIGINAL("英文原版", "orig")
}

@Serializable
internal data class DomTextNode(
    val id: String,
    val text: String
)

@Serializable
internal data class DomTranslatedNode(
    val id: String,
    val zh: String
)

/**
 * @JavascriptInterface bridge enabling full foreign webpage translation inside WebView
 * without hitting browser CORS/CSP limits (Kotlin executes translation via OkHttp).
 */
class WebPageTranslationBridge(
    private val scope: CoroutineScope,
    private val translator: NewsTranslator,
    private val webViewProvider: () -> WebView?,
    private val onTranslatingState: (Boolean) -> Unit
) {
    private val json = Json { ignoreUnknownKeys = true }

    @JavascriptInterface
    fun translateBatch(payloadJson: String) {
        val items = runCatching { json.decodeFromString<List<DomTextNode>>(payloadJson) }
            .getOrNull()
            .orEmpty()
        if (items.isEmpty()) return

        scope.launch(Dispatchers.Main) {
            onTranslatingState(true)
            val translatedPairs = try {
                withContext(Dispatchers.IO) {
                    val results = translator.translateBatchToChinese(items.map { it.text })
                    items.mapIndexed { idx, node ->
                        DomTranslatedNode(id = node.id, zh = results.getOrElse(idx) { node.text })
                    }
                }
            } catch (_: Throwable) {
                items.map { DomTranslatedNode(id = it.id, zh = it.text) }
            }
            val encoded = json.encodeToString(translatedPairs)
            val quotedJson = JSONObject.quote(encoded)
            webViewProvider()?.evaluateJavascript(
                "window.__ttApplyTranslations && window.__ttApplyTranslations($quotedJson);",
                null
            )
            onTranslatingState(false)
        }
    }

    companion object {
        fun injectTranslationRuntime(webView: WebView, mode: WebTranslateMode) {
            val js = """
                (function() {
                  var prevMode = window.__ttMode;
                  window.__ttMode = '${mode.jsMode}';
                  window.__ttNodes = window.__ttNodes || {};
                  window.__ttSeq = window.__ttSeq || 0;
                  window.__ttPending = window.__ttPending || {};
                  if (prevMode && prevMode !== window.__ttMode) {
                    for (var k in window.__ttNodes) {
                      if (window.__ttNodes[k]) delete window.__ttNodes[k].dataset.ttTries;
                    }
                  }

                  function isEnglishText(t) {
                    if (!t || t.length < 5 || t.length > 3600) return false;
                    var latin = (t.match(/[A-Za-z]/g) || []).length;
                    var cjk = (t.match(/[\u4e00-\u9fff]/g) || []).length;
                    return latin >= 5 && cjk * 2 < latin;
                  }

                  function hasBlockChild(el) {
                    var children = el.children;
                    for (var i = 0; i < children.length; i++) {
                      var tag = children[i].tagName;
                      if (tag === 'P' || tag === 'DIV' || tag === 'UL' || tag === 'OL' || tag === 'SECTION' || tag === 'ARTICLE' || tag === 'TABLE') {
                        return true;
                      }
                    }
                    return false;
                  }

                  function renderNode(el) {
                    var orig = el.dataset.ttOrig;
                    var zh = el.dataset.ttZh;
                    if (!orig) return;
                    var effectiveMode = (window.__ttMode === 'orig' || !zh) ? 'orig' : window.__ttMode;
                    var renderKey = effectiveMode + '::' + (effectiveMode === 'orig' ? '' : zh);
                    if (el.dataset.ttRenderKey === renderKey) return;
                    el.dataset.ttRenderKey = renderKey;
                    window.__ttIgnoreMutationsUntil = Date.now() + 220;
                    if (effectiveMode === 'orig') {
                      el.textContent = orig;
                    } else if (effectiveMode === 'zh') {
                      el.textContent = zh;
                    } else {
                      el.innerHTML = '';
                      var zhSpan = document.createElement('span');
                      zhSpan.textContent = zh;
                      zhSpan.style.display = 'block';
                      zhSpan.style.marginBottom = '3px';
                      var enSpan = document.createElement('span');
                      enSpan.textContent = orig;
                      enSpan.style.display = 'block';
                      enSpan.style.fontSize = '0.84em';
                      enSpan.style.opacity = '0.68';
                      el.appendChild(zhSpan);
                      el.appendChild(enSpan);
                    }
                  }

                  window.__ttApplyAll = function() {
                    for (var id in window.__ttNodes) {
                      if (window.__ttNodes[id]) renderNode(window.__ttNodes[id]);
                    }
                  };

                  window.__ttApplyTranslations = function(rawJson) {
                    try {
                      var arr = JSON.parse(rawJson);
                      for (var i = 0; i < arr.length; i++) {
                        var item = arr[i];
                        var el = window.__ttNodes[item.id];
                        if (el) {
                          delete window.__ttPending[item.id];
                          delete el.dataset.ttPending;
                          if (item.zh && item.zh !== el.dataset.ttOrig) {
                            el.dataset.ttZh = item.zh;
                            delete el.dataset.ttTries;
                            renderNode(el);
                          } else {
                            var tries = parseInt(el.dataset.ttTries || '0', 10) || 0;
                            el.dataset.ttTries = String(tries + 1);
                          }
                        }
                      }
                    } catch (e) {}
                  };

                  window.__ttScanAndTranslate = function() {
                    if (window.__ttMode === 'orig') {
                      window.__ttApplyAll();
                      return;
                    }
                    window.__ttApplyAll();
                    if (!window.PulseTranslator) return;
                    var selectors = 'h1, h2, h3, h4, p, li, figcaption, blockquote, .commtext, .markdown-body td';
                    var els = document.querySelectorAll(selectors);
                    var batch = [];
                    for (var i = 0; i < els.length; i++) {
                      var el = els[i];
                      if (el.closest('nav, header, footer, script, style, code, pre')) continue;
                      if (hasBlockChild(el)) continue;
                      if (el.dataset.ttZh || el.dataset.ttPending || ((parseInt(el.dataset.ttTries || '0', 10) || 0) >= 2)) continue;
                      var txt = (el.dataset.ttOrig || el.innerText || '').replace(/\s+/g, ' ').trim();
                      if (!isEnglishText(txt)) continue;
                      if (!el.dataset.ttId) {
                        window.__ttSeq += 1;
                        el.dataset.ttId = 'tt_' + window.__ttSeq;
                        el.dataset.ttOrig = txt;
                        window.__ttNodes[el.dataset.ttId] = el;
                      }
                      el.dataset.ttPending = '1';
                      window.__ttPending[el.dataset.ttId] = true;
                      batch.push({ id: el.dataset.ttId, text: txt });
                      if (batch.length === 10) {
                        window.PulseTranslator.translateBatch(JSON.stringify(batch));
                        batch = [];
                      }
                    }
                    if (batch.length > 0) {
                      window.PulseTranslator.translateBatch(JSON.stringify(batch));
                    }
                  };

                  if (!window.__ttScrollHooked) {
                    window.__ttScrollHooked = true;
                    var timer = null;
                    var mutTimer = null;
                    window.addEventListener('scroll', function() {
                      if (timer) clearTimeout(timer);
                      timer = setTimeout(function() {
                        if (window.__ttMode !== 'orig') window.__ttScanAndTranslate();
                      }, 450);
                    }, { passive: true });
                    setTimeout(function() {
                      if (window.__ttMode !== 'orig') window.__ttScanAndTranslate();
                    }, 1800);
                    if (window.MutationObserver && document.body) {
                      var obs = new MutationObserver(function() {
                        if (window.__ttMode === 'orig' || (window.__ttIgnoreMutationsUntil && Date.now() < window.__ttIgnoreMutationsUntil)) return;
                        if (mutTimer) clearTimeout(mutTimer);
                        mutTimer = setTimeout(function() {
                          if (window.__ttMode !== 'orig' && !(window.__ttIgnoreMutationsUntil && Date.now() < window.__ttIgnoreMutationsUntil)) {
                            window.__ttScanAndTranslate();
                          }
                        }, 650);
                      });
                      obs.observe(document.body, { childList: true, subtree: true });
                    }
                  }

                  window.__ttScanAndTranslate();
                })();
            """.trimIndent()
            webView.evaluateJavascript(js, null)
        }
    }
}
