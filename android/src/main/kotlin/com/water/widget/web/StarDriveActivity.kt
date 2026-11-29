package com.water.widget.web

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.water.widget.AccountsActivity
import com.water.widget.BuildConfig
import com.water.widget.ConfigActivity
import com.water.widget.WalletActivity
import com.water.widget.ui.DashboardSection

/**
 * Hosts the versioned StarDrive front end from the app's private assets.
 * Only the local bundled document is allowed to navigate; native actions are
 * exposed through a small, explicit JavaScript bridge.
 */
class StarDriveActivity : ComponentActivity() {
    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 12, 19)
        window.navigationBarColor = Color.rgb(9, 12, 19)
        window.decorView.systemUiVisibility = 0

        webView = WebView(this).apply {
            setBackgroundColor(Color.rgb(9, 12, 19))
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
            }
            addJavascriptInterface(AndroidBridge(), "WaterWidgetNative")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return true
                    return uri.scheme != "https" || uri.host != "appassets.androidplatform.net"
                }
            }
        }
        setContentView(webView)

        val html = assets.open("waterwidget/index.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        webView.loadDataWithBaseURL(
            "https://appassets.androidplatform.net/waterwidget/",
            html,
            "text/html",
            "UTF-8",
            null
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "window.__wwNativeBack ? window.__wwNativeBack() : false"
                ) { handled ->
                    if (handled != "true") finish()
                }
            }
        })
    }

    private fun openNativePage(route: String) {
        val destination = when (route) {
            "water.start" -> section(DashboardSection.WATER)
            "water.devices" -> section(DashboardSection.DEVICES)
            "water.tasks" -> section(DashboardSection.TASKS)
            "water.wallet" -> Intent(this, WalletActivity::class.java)
            "door.open", "door.battery", "door.binding" -> section(DashboardSection.DOOR)
            "door.history" -> section(DashboardSection.HISTORY)
            "water.account", "account" -> Intent(this, AccountsActivity::class.java)
            else -> null
        }
        if (destination == null) {
            Toast.makeText(this, "当前版本没有此原生入口", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching { startActivity(destination) }
            .onFailure { Toast.makeText(this, "无法打开原生功能页面", Toast.LENGTH_SHORT).show() }
    }

    private fun section(page: DashboardSection) =
        Intent(this, ConfigActivity::class.java).putExtra("archive.section", page.name)

    private fun openNativeDashboard() {
        startActivity(
            Intent(this, ConfigActivity::class.java)
                .putExtra(ConfigActivity.EXTRA_OPEN_NATIVE_HOME, true)
        )
    }

    private inner class AndroidBridge {
        @JavascriptInterface
        fun open(route: String) {
            runOnUiThread { openNativePage(route) }
        }

        @JavascriptInterface
        fun openDashboard() {
            runOnUiThread { openNativeDashboard() }
        }

        @JavascriptInterface
        fun appVersion(): String = BuildConfig.VERSION_NAME
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) webView.onResume()
    }

    override fun onPause() {
        if (::webView.isInitialized) webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("WaterWidgetNative")
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        }
        super.onDestroy()
    }
}
