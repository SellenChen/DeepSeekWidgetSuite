package com.sellen.dsbalance

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.sellen.dsbalance.data.DeepSeekApiService
import com.sellen.dsbalance.data.PreferencesManager
import com.sellen.dsbalance.widget.usage.UsageWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PlatformLoginActivity : AppCompatActivity() {

    private lateinit var prefs: PreferencesManager
    private lateinit var status: TextView
    private lateinit var done: MaterialButton
    private lateinit var webView: WebView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PreferencesManager(this)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            with(settings) {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36"
                cacheMode = WebSettings.LOAD_DEFAULT
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    status.text = "页面已加载，登录后点击\"完成\""
                    Log.d(TAG, "onPageFinished: $url")
                    injectTokenInterceptor(view)
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    Log.e(TAG, "onReceivedError: ${error.description} for ${request.url}")
                    status.text = "加载失败: ${error.description}"
                }

                override fun onReceivedHttpError(
                    view: WebView,
                    request: WebResourceRequest,
                    errorResponse: android.webkit.WebResourceResponse
                ) {
                    Log.e(TAG, "onReceivedHttpError: ${errorResponse.statusCode} for ${request.url}")
                    if (errorResponse.statusCode >= 400 && request.isForMainFrame) {
                        status.text = "HTTP ${errorResponse.statusCode}"
                    }
                }
            }
        }

        status = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            text = "Login to DeepSeek platform, then tap Done."
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 18, 24, 18)
        }

        done = MaterialButton(this).apply {
            text = "完成"
            setOnClickListener {
                extractAndSave()
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(status)
            addView(webView)
            addView(done)
        }

        setContentView(root)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.loadUrl("$PLATFORM_URL/usage")
    }

    private fun injectTokenInterceptor(view: WebView) {
        view.evaluateJavascript("""
            (function() {
                if (window.__ds_token_interceptor__) return;
                window.__ds_token_interceptor__ = true;
                
                var origFetch = window.fetch;
                window.fetch = function(url, opts) {
                    if (opts && opts.headers) {
                        var h = new Headers(opts.headers);
                        var auth = h.get('authorization') || h.get('Authorization');
                        if (auth) window.__DS_AUTH__ = auth;
                    }
                    return origFetch.apply(this, arguments);
                };
                
                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function() {
                    var self = this;
                    var origSetReq = self.setRequestHeader;
                    self.setRequestHeader = function(name, value) {
                        if (name && name.toLowerCase() === 'authorization') {
                            window.__DS_AUTH__ = value;
                        }
                        return origSetReq.call(self, name, value);
                    };
                    return origOpen.apply(this, arguments);
                };
            })();
        """.trimIndent(), null)
    }

    private fun extractAndSave() {
        val cookie = getPlatformCookie()
        if (cookie.isNullOrBlank()) {
            status.text = "还没有拿到 Cookie，请先完成平台登录"
            return
        }

        status.text = "正在提取登录凭证..."
        done.isEnabled = false

        webView.evaluateJavascript("""
            (function() {
                // Method 1: captured from XHR/fetch intercept
                if (window.__DS_AUTH__) return window.__DS_AUTH__;
                
                // Method 2: search localStorage
                var keys = ['token', 'authToken', 'accessToken', 'authorization',
                            'auth', 'ds_token', 'deepseek_token', '__auth', 'session',
                            'auth_token', 'bearer_token'];
                for (var i = 0; i < keys.length; i++) {
                    var v = localStorage.getItem(keys[i]);
                    if (v && v.length > 20) return 'Bearer ' + v;
                }
                
                // Method 3: scan all localStorage for token-like values
                for (var i = 0; i < localStorage.length; i++) {
                    var k = localStorage.key(i);
                    var v = localStorage.getItem(k);
                    if (v && v.length > 30 && (v.indexOf('.') > 0 || v.length > 80)) {
                        return 'Bearer ' + v;
                    }
                }
                
                // Method 4: try sessionStorage
                for (var i = 0; i < sessionStorage.length; i++) {
                    var k2 = sessionStorage.key(i);
                    var v2 = sessionStorage.getItem(k2);
                    if (v2 && v2.length > 30) {
                        return 'Bearer ' + v2;
                    }
                }
                
                return null;
            })();
        """.trimIndent()) { raw ->
            val token = raw?.trim('"')?.takeIf { it != "null" && it.isNotBlank() }

            scope.launch {
                try {
                    DeepSeekApiService.validatePlatformCookie(cookie, token)
                    prefs.platformCookie = cookie
                    if (!token.isNullOrBlank()) {
                        prefs.platformToken = token
                    }
                    CookieManager.getInstance().flush()
                    status.text = if (token != null) "登录凭证已保存 ✓" else "Cookie 已保存（未提取到 Token）"
                    done.text = "已保存"
                    refreshUsageWidgets()
                    finish()
                } catch (e: Exception) {
                    Log.e(TAG, "Validation failed cookie=${cookie.take(50)} token=${token?.take(30)}", e)
                    status.text = "校验失败: ${e.message?.take(50)}"
                } finally {
                    done.isEnabled = true
                }
            }
        }
    }

    private fun getPlatformCookie(): String? {
        val manager = CookieManager.getInstance()
        return listOf(
            "$PLATFORM_URL/usage",
            PLATFORM_URL,
            "https://deepseek.com",
            "https://www.deepseek.com"
        ).mapNotNull { manager.getCookie(it) }
            .flatMap { it.split(";") }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("; ")
            .ifBlank { null }
    }

    private fun refreshUsageWidgets() {
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, UsageWidget::class.java))
        if (ids.isNotEmpty()) {
            UsageWidget().onUpdate(this, manager, ids)
        }
    }

    companion object {
        private const val PLATFORM_URL = "https://platform.deepseek.com"
        private const val TAG = "DeepSeekLogin"
    }
}
