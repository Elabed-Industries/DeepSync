package app.stark.alfred

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Isolated headless JavaScript runner backed by an ephemeral WebView.
 * Security hardening:
 * - Zero JavascriptInterface bridges exposed to JS.
 * - File, content, and universal URL access explicitly disabled.
 * - Navigation away from about:blank blocked; network loads blocked.
 * - Bounded execution timeout and guaranteed destroy() on completion.
 */
object CodeRunner {
    private const val DEFAULT_TIMEOUT_MS = 5_000L
    private const val MAX_OUTPUT_CHARS = 8_000
    private const val MAX_CODE_CHARS = 16_000

    private val mainHandler = Handler(Looper.getMainLooper())

    data class ExecutionResult(
        val ok: Boolean,
        val output: String,
        val error: String? = null
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("ok", ok)
            .put("output", output)
            .apply { if (!error.isNullOrBlank()) put("error", error) }
    }

    @JvmStatic
    @JvmOverloads
    fun runJavaScript(
        context: Context,
        jsCode: String,
        prevResult: String = "",
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        onResult: (ExecutionResult) -> Unit
    ) {
        val code = jsCode.trim()
        if (code.isEmpty()) {
            onResult(ExecutionResult(ok = false, output = "", error = "empty_code"))
            return
        }
        if (code.length > MAX_CODE_CHARS) {
            onResult(ExecutionResult(ok = false, output = "", error = "code_too_large"))
            return
        }
        val appContext = context.applicationContext
        val boundedTimeout = timeoutMs.coerceIn(500L, 15_000L)
        mainHandler.post { executeOnMain(appContext, code, prevResult, boundedTimeout, onResult) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun executeOnMain(
        context: Context,
        jsCode: String,
        prevResult: String,
        timeoutMs: Long,
        onResult: (ExecutionResult) -> Unit
    ) {
        val finished = AtomicBoolean(false)
        var webView: WebView? = null
        var timeoutTask: Runnable? = null

        fun finish(result: ExecutionResult) {
            if (!finished.compareAndSet(false, true)) return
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
            val view = WebView(context).apply {
                settings.apply {
                    javaScriptEnabled = true
                    javaScriptCanOpenWindowsAutomatically = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    domStorageEnabled = false
                    databaseEnabled = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    blockNetworkLoads = true
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = true

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (finished.get() || view == null) return
                        val wrapped = wrapUserScript(jsCode, prevResult)
                        view.evaluateJavascript(wrapped) { raw ->
                            val decoded = decodeEvaluateResult(raw)
                            if (decoded.startsWith("__ALFRED_JS_ERR__:")) {
                                finish(
                                    ExecutionResult(
                                        ok = false,
                                        output = "",
                                        error = decoded.removePrefix("__ALFRED_JS_ERR__:").take(MAX_OUTPUT_CHARS)
                                    )
                                )
                            } else {
                                finish(ExecutionResult(ok = true, output = decoded.take(MAX_OUTPUT_CHARS)))
                            }
                        }
                    }
                }
            }
            webView = view
            timeoutTask = Runnable {
                finish(ExecutionResult(ok = false, output = "", error = "execution_timeout"))
            }
            mainHandler.postDelayed(timeoutTask, timeoutMs)
            view.loadDataWithBaseURL(null, "<!doctype html><html><body></body></html>", "text/html", "utf-8", null)
        } catch (t: Throwable) {
            finish(ExecutionResult(ok = false, output = "", error = t.message ?: "webview_error"))
        }
    }

    private fun wrapUserScript(code: String, prevResult: String): String {
        val escapedCode = JSONObject.quote(code)
        val escapedPrev = JSONObject.quote(prevResult)
        return """
            (function(){
              try {
                var PREV_RESULT = $escapedPrev;
                var __res = (0, Function("PREV_RESULT", $escapedCode))(PREV_RESULT);
                if (__res === undefined) return "undefined";
                if (__res === null) return "null";
                return (typeof __res === "object") ? JSON.stringify(__res, null, 2) : String(__res);
              } catch (e) {
                return "__ALFRED_JS_ERR__:" + (e && e.message ? e.message : String(e));
              }
            })();
        """.trimIndent()
    }

    private fun decodeEvaluateResult(raw: String?): String {
        if (raw == null || raw == "null") return ""
        return try {
            JSONTokener(raw).nextValue()?.toString() ?: raw
        } catch (_: Throwable) {
            raw
        }
    }
}
