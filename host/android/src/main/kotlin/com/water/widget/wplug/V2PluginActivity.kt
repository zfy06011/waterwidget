package com.water.widget.wplug

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.water.widget.ThemeSettings
import com.water.widget.wplug.runtime.WplugSandbox
import io.github.g00fy2.quickie.QRResult
import io.github.g00fy2.quickie.ScanCustomCode
import io.github.g00fy2.quickie.config.ScannerConfig
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class V2PluginActivity : ComponentActivity(), V2UiActions {
    private val host = "p-${UUID.randomUUID().toString().replace("-", "")}.invalid"
    private val origin = "https://$host"
    private var webView: WebView? = null
    private var profile: String? = null
    private var running: Job? = null
    private var scanResult: CancellableContinuation<String?>? = null
    private var nearbyResult: CancellableContinuation<Boolean>? = null
    private var nearbyActive = false
    private var scannerActive = false
    private val nearby = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        nearbyActive = false
        nearbyResult?.takeIf { it.isActive }?.resume(
            grants[Manifest.permission.BLUETOOTH_CONNECT] == true && grants[Manifest.permission.BLUETOOTH_SCAN] == true
        )
        nearbyResult = null
    }
    private val scanner = registerForActivityResult(ScanCustomCode()) { result ->
        scannerActive = false
        scanResult?.takeIf { it.isActive }?.resume((result as? QRResult.QRSuccess)?.content?.rawValue)
        scanResult = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("plugin") ?: return finish()
        val page = intent.getStringExtra("page") ?: return finish()
        val store = WplugOfficial.store(this)
        lifecycleScope.launch {
            val installed = withContext(Dispatchers.IO) { store.loadEnabled(id) }
            val entry = installed?.record?.manifest?.runtime
            if (installed == null || entry == null || installed.record.manifest.pages.none { it.id == page }) {
                unavailable("插件不可用，请返回星域重新启用")
                return@launch
            }
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                unavailable("系统 WebView 版本不支持插件，请更新后重试")
                return@launch
            }
            val url = "$origin/${entry.ui}"
            val broker = V2Broker(this@V2PluginActivity, store, installed.record, this@V2PluginActivity)
            val worker = WplugSandbox(applicationContext)
            val view = WebView(this@V2PluginActivity)
            webView = view
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val name = host.substringBefore('.')
                WebViewCompat.setProfile(view, name)
                profile = name
            }
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
            }
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val uri = request.url
                    val name = uri.encodedPath?.removePrefix("/")
                    val bytes = if (request.method == "GET" && uri.scheme == "https" && uri.host == host &&
                        uri.port == -1 && uri.encodedUserInfo == null && uri.encodedQuery == null
                    ) installed.assets[name] else null
                    return if (bytes != null) WebResourceResponse(WplugV2.mime(name.orEmpty()), "UTF-8", 200, "OK",
                        securityHeaders, ByteArrayInputStream(bytes))
                    else WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", securityHeaders, ByteArrayInputStream(byteArrayOf()))
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                override fun onPageStarted(view: WebView, current: String?, icon: Bitmap?) {
                    if (current != url) view.stopLoading()
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    closeWebView()
                    unavailable("插件页面已退出，可返回后重试")
                    return true
                }
            }
            WebViewCompat.addDocumentStartJavaScript(view, """
                for (const name of ['RTCPeerConnection','webkitRTCPeerConnection','WebTransport','WebSocket','EventSource']) {
                  Object.defineProperty(globalThis,name,{value:undefined,writable:false,configurable:false});
                }
            """.trimIndent(), setOf(origin))
            WebViewCompat.addWebMessageListener(view, "wplugPort", setOf(origin)) { _, message, source, mainFrame, reply ->
                if (!mainFrame || source != Uri.parse(origin) || webView !== view ||
                    !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@addWebMessageListener
                val raw = runCatching { message.data }.getOrNull() ?: return@addWebMessageListener
                if (raw.encodeToByteArray().size > 8192) return@addWebMessageListener
                val event = runCatching { JSONObject(raw) }.getOrNull() ?: return@addWebMessageListener
                val requestId = event.optString("id").takeIf { it.matches(Regex("[0-9]{1,10}")) } ?: return@addWebMessageListener
                val action = event.optString("action").takeIf { it.matches(Regex("[a-zA-Z][a-zA-Z0-9_.-]{0,63}")) }
                    ?: return@addWebMessageListener
                if (running?.isActive == true) {
                    reply.postMessage(JSONObject().put("id", requestId).put("ok", false).put("error", "操作进行中").toString())
                    return@addWebMessageListener
                }
                running = lifecycleScope.launch {
                    val response = JSONObject().put("id", requestId)
                    try {
                        val valid = withContext(Dispatchers.IO) {
                            store.loadEnabled(id)?.record?.bundleHash == installed.record.bundleHash
                        }
                        check(valid)
                        val messageBody = JSONObject().put("page", page).put("action", action)
                            .put("payload", event.optJSONObject("payload") ?: JSONObject())
                            .put("theme", if (ThemeSettings.isDark(this@V2PluginActivity)) "dark" else "light")
                        val result = worker.evaluate(id, installed.script, messageBody.toString(), broker::call)
                        response.put("ok", true).put("value", JSONObject(result))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        response.put("ok", false).put("error", "插件操作失败或已停用")
                    }
                    if (webView === view) reply.postMessage(response.toString())
                }
            }
            ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
                target.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            setContentView(view)
            // Preserve the signed entry URL. Shell context goes in the init reply, not the origin.
            view.loadUrl(url)
        }
    }

    override suspend fun confirm(title: String, message: String): Boolean = suspendCancellableCoroutine { continuation ->
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            continuation.resume(false)
            return@suspendCancellableCoroutine
        }
        fun finish(answer: Boolean) {
            if (continuation.isActive) continuation.resume(answer)
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("取消") { _, _ -> finish(false) }
            .setPositiveButton("继续") { _, _ -> finish(true) }
            .setOnCancelListener { finish(false) }.show()
        continuation.invokeOnCancellation { runOnUiThread { dialog.dismiss() } }
    }

    override suspend fun scan(): String? = suspendCancellableCoroutine { continuation ->
        if (scannerActive) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        scannerActive = true
        scanResult = continuation
        continuation.invokeOnCancellation { runOnUiThread { if (scanResult === continuation) scanResult = null } }
        try {
            scanner.launch(ScannerConfig.build {})
        } catch (_: RuntimeException) {
            scannerActive = false
            scanResult = null
            if (continuation.isActive) continuation.resume(null)
        }
    }

    override fun openCheckout(provider: String, destination: String): Boolean {
        val launch = when (provider) {
            "https" -> Intent(Intent.ACTION_VIEW, Uri.parse(destination)).addCategory(Intent.CATEGORY_BROWSABLE)
            "alipay" -> Intent(Intent.ACTION_VIEW, Uri.Builder().scheme("alipays").authority("platformapi")
                .appendPath("startapp").appendQueryParameter("appId", "60000157")
                .appendQueryParameter("sign_params", destination).build()).setPackage("com.eg.android.AlipayGphone")
            else -> return false
        }
        return runCatching { startActivity(launch) }.isSuccess
    }

    override fun foreground() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    override fun openDeviceSettings(intent: Intent) = runCatching { startActivity(intent) }.isSuccess

    override suspend fun requestNearby(): Boolean = suspendCancellableCoroutine { continuation ->
        if (nearbyActive || !foreground()) {
            continuation.resume(false)
            return@suspendCancellableCoroutine
        }
        nearbyActive = true
        nearbyResult = continuation
        continuation.invokeOnCancellation { runOnUiThread { if (nearbyResult === continuation) nearbyResult = null } }
        try {
            nearby.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
        } catch (_: RuntimeException) {
            nearbyActive = false
            nearbyResult = null
            if (continuation.isActive) continuation.resume(false)
        }
    }

    private fun unavailable(message: String) {
        setContentView(TextView(this).apply { text = message; setPadding(32, 96, 32, 48) })
    }

    private fun closeWebView() {
        running?.cancel()
        webView?.let { old ->
            (old.parent as? android.view.ViewGroup)?.removeView(old)
            old.destroy()
        }
        webView = null
        profile?.let { name -> runCatching { ProfileStore.getInstance().deleteProfile(name) } }
        profile = null
    }

    override fun onDestroy() {
        closeWebView()
        super.onDestroy()
    }

    companion object {
        private val securityHeaders = mapOf(
            "Content-Security-Policy" to "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; font-src 'self'; connect-src 'none'; frame-src 'none'; worker-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
            "X-Content-Type-Options" to "nosniff",
            "X-DNS-Prefetch-Control" to "off",
            "Permissions-Policy" to "camera=(), microphone=(), geolocation=()",
            "Cache-Control" to "no-store"
        )

        fun intent(context: Context, id: String, page: String) =
            Intent(context, V2PluginActivity::class.java).putExtra("plugin", id).putExtra("page", page)
    }
}
