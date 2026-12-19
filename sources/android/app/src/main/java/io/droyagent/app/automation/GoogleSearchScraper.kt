package io.droyagent.app.automation

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject

/**
 * Headless mobile WebView scraper that fetches Google search results, detects
 * CAPTCHA/sorry pages, waits briefly for AI Overview rendering, and returns
 * structured JSON/text. Exposes zero JavascriptInterface bridges and disables
 * file/content access.
 */
class GoogleSearchScraper(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())

    data class SearchResult(
        val ok: Boolean,
        val query: String,
        val aiOverview: String,
        val organicResults: List<OrganicItem>,
        val error: String? = null
    ) {
        fun toFormattedText(): String {
            if (!ok) return "Google Search failed: ${error ?: "unknown"}"
            val sb = StringBuilder()
            if (aiOverview.isNotBlank()) {
                sb.append("AI Overview:\n").append(aiOverview.trim()).append("\n\n")
            }
            if (organicResults.isNotEmpty()) {
                sb.append("Top Results:\n")
                organicResults.forEachIndexed { idx, item ->
                    sb.append(idx + 1).append(". ").append(item.title)
                    if (item.snippet.isNotBlank()) sb.append("\n   ").append(item.snippet)
                    if (item.url.isNotBlank()) sb.append("\n   ").append(item.url)
                    sb.append("\n")
                }
            }
            return sb.toString().trim().ifEmpty { "No search results extracted." }
        }

        fun toJson(): JSONObject = JSONObject()
            .put("ok", ok)
            .put("query", query)
            .put("aiOverview", aiOverview)
            .put("results", JSONArray().apply {
                organicResults.forEach {
                    put(JSONObject().put("title", it.title).put("snippet", it.snippet).put("url", it.url))
                }
            })
            .put("formatted", toFormattedText())
            .apply { if (!error.isNullOrBlank()) put("error", error) }
    }

    data class OrganicItem(val title: String, val snippet: String, val url: String)

    fun search(query: String, timeoutMs: Long = 15_000L, onResult: (SearchResult) -> Unit) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            onResult(SearchResult(false, "", "", emptyList(), "empty_query"))
            return
        }
        val appContext = context.applicationContext
        val boundedTimeout = timeoutMs.coerceIn(4_000L, 30_000L)
        mainHandler.post { runOnMain(appContext, cleanQuery, boundedTimeout, onResult) }
    }

    fun searchBlocking(query: String, timeoutMs: Long = 15_000L): SearchResult {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "searchBlocking must not be called on the main thread"
        }
        val latch = CountDownLatch(1)
        val ref = AtomicReference(SearchResult(false, query, "", emptyList(), "timeout"))
        search(query, timeoutMs) { result ->
            ref.set(result)
            latch.countDown()
        }
        latch.await(timeoutMs.coerceIn(4_000L, 30_000L) + 2_000L, TimeUnit.MILLISECONDS)
        return ref.get()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun runOnMain(
        appContext: Context,
        query: String,
        timeoutMs: Long,
        onResult: (SearchResult) -> Unit
    ) {
        val done = AtomicBoolean(false)
        val extracted = AtomicBoolean(false)
        var webView: WebView? = null
        var timeoutTask: Runnable? = null

        fun finish(result: SearchResult) {
            if (!done.compareAndSet(false, true)) return
            timeoutTask?.let { mainHandler.removeCallbacks(it) }
            try {
                webView?.stopLoading()
                webView?.loadUrl("about:blank")
                webView?.destroy()
            } catch (_: Throwable) { }
            webView = null
            onResult(result)
        }

        try {
            val view = WebView(appContext).apply {
                settings.apply {
                    javaScriptEnabled = true
                    javaScriptCanOpenWindowsAutomatically = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    domStorageEnabled = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    userAgentString = MOBILE_UA
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val host = request?.url?.host?.lowercase() ?: return true
                        return !(host == "www.google.com" || host == "google.com" || host == "consent.google.com")
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (done.get() || view == null) return
                        if (url != null && url.contains("/sorry/")) {
                            finish(SearchResult(false, query, "", emptyList(), "captcha_required"))
                            return
                        }
                        if (!extracted.compareAndSet(false, true)) return
                        // Allow async AI Overview hydration before extracting DOM text.
                        mainHandler.postDelayed({
                            if (done.get()) return@postDelayed
                            view.evaluateJavascript(EXTRACTION_JS) { raw ->
                                finish(parseExtraction(query, raw))
                            }
                        }, 2_500L)
                    }
                }
            }
            webView = view
            timeoutTask = Runnable {
                finish(SearchResult(false, query, "", emptyList(), "search_timeout"))
            }
            mainHandler.postDelayed(timeoutTask, timeoutMs)
            val encoded = Uri.encode(query)
            view.loadUrl("https://www.google.com/search?q=$encoded")
        } catch (t: Throwable) {
            finish(SearchResult(false, query, "", emptyList(), t.message ?: "webview_error"))
        }
    }

    private fun parseExtraction(query: String, raw: String?): SearchResult {
        if (raw.isNullOrBlank() || raw == "null") {
            return SearchResult(false, query, "", emptyList(), "empty_dom")
        }
        return try {
            val jsonStr = org.json.JSONTokener(raw).nextValue()?.toString() ?: raw
            val obj = JSONObject(jsonStr)
            val aiOverview = obj.optString("aiOverview", "").trim()
            val arr = obj.optJSONArray("organic") ?: JSONArray()
            val items = (0 until arr.length()).mapNotNull { i ->
                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                val title = item.optString("title").trim()
                if (title.isEmpty()) null
                else OrganicItem(title, item.optString("snippet").trim(), item.optString("url").trim())
            }
            SearchResult(true, query, aiOverview, items, null)
        } catch (t: Throwable) {
            SearchResult(false, query, "", emptyList(), "parse_error: ${t.message}")
        }
    }

    companion object {
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

        private val EXTRACTION_JS = """
            (function(){
              var headings = ['AI Overview', 'نظرة عامة بالذكاء الاصطناعي', 'AI 概览'];
              var aiText = '';
              var candidates = Array.prototype.slice.call(document.querySelectorAll('h1,h2,h3,div,span'));
              for (var i = 0; i < candidates.length; i++) {
                var el = candidates[i];
                var t = (el.innerText || '').trim();
                if (headings.indexOf(t) >= 0) {
                  var container = el.closest('div[data-attrid], section, div[jsname]') || el.parentElement;
                  if (container && container.innerText && container.innerText.length > 40) {
                    aiText = container.innerText.trim().slice(0, 1800);
                    break;
                  }
                }
              }
              var results = [];
              var blocks = document.querySelectorAll('div#rso div.MjjYud, div#search div.g');
              for (var j = 0; j < blocks.length && results.length < 5; j++) {
                var b = blocks[j];
                var link = b.querySelector('a[href^="http"]');
                var h = b.querySelector('h3, div[role="heading"]');
                if (!link || !h) continue;
                var title = (h.innerText || '').trim();
                if (!title) continue;
                var fullText = (b.innerText || '').replace(title, '').trim();
                var snippet = fullText.replace(/\s+/g, ' ').slice(0, 280);
                results.push({ title: title, snippet: snippet, url: link.href || '' });
              }
              return JSON.stringify({ aiOverview: aiText, organic: results });
            })();
        """.trimIndent()
    }
}
