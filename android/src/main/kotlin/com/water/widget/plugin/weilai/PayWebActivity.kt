package com.water.widget.plugin.weilai

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.CookieManager
import android.widget.LinearLayout
import android.widget.TextView
import com.water.widget.plugin.weilai.ui.WeilaiPalette
import com.water.widget.plugin.weilai.ui.applyWeilaiAppearance
import com.water.widget.plugin.weilai.util.PayUrlPolicy
import com.water.widget.wplug.WplugOfficial

/**
 * H5 收银台（`payByAbc` / `lakalaPay-*` 的落地页）。
 *
 * ## 只允许 https
 *
 * 收银台地址来自服务端，但**服务端也可能被中间人篡改**。这里做三道限制：
 * 宿主内只打开明确列出的 HTTPS 收银台。其他通过地址校验的 HTTPS 站点
 * 由用户核对域名后在浏览器打开。
 *
 * ## 不做 JS 桥
 *
 * 不加 `addJavascriptInterface`。收银台不需要原生能力，加了等于给
 * 页面里的任意 JS 开一个通往插件的洞。
 *
 * ## 结果回传
 *
 * 页面跳转到 `weilai-pay-result://` 或 URL 里出现 `success` / `result=success`
 * 时视为用户已完成支付，回传 `RESULT_OK`。**但这只是「用户走完了页面」，
 * 真正的到账以服务端 `getByOrderNo` 轮询为准**，调用方必须再查一次。
 */
class PayWebActivity : android.app.Activity() {

    private lateinit var webView: WebView
    private lateinit var titleView: TextView
    private lateinit var palette: WeilaiPalette
    private var finished = false
    private var redirectPrompt = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        applyWeilaiAppearance()
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI) || !PayUrlPolicy.isEmbedded(url)) {
            finish()
            return
        }
        palette = WeilaiPalette(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
        }

        titleView = TextView(this).apply {
            text = "收银台"
            textSize = 16f
            setTextColor(palette.ink)
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        root.addView(titleView)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                // 收银台不需要定位/文件，关掉减少攻击面。
                setGeolocationEnabled(false)
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // 统一 UA 尾巴便于服务端识别；不改主 UA 以免被风控。
                userAgentString = userAgentString + " WaterWidgetWeilai/1.0"
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val target = request.url.toString()
                    if (!request.isForMainFrame) return !isSafeUrl(target)
                    if (!WplugOfficial.enabled(this@PayWebActivity, WplugOfficial.WEILAI)) return true
                    if (isResultUrl(target)) {
                        if (PayUrlPolicy.isEmbedded(target) || target.startsWith("weilai-pay-result://", ignoreCase = true)) {
                            completeAndFinish()
                            return true
                        }
                    }
                    if (!PayUrlPolicy.isEmbedded(target)) {
                        confirmExternalRedirect(target)
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url == null) return
                    if (!PayUrlPolicy.isEmbedded(url)) {
                        view.stopLoading()
                        confirmExternalRedirect(url)
                    } else if (isResultUrl(url)) {
                        completeAndFinish()
                    }
                }
            }
            loadUrl(url)
        }
        root.addView(webView)

        root.addView(TextView(this).apply {
            text = "我已完成支付"
            textSize = 12f
            gravity = android.view.Gravity.CENTER
            setTextColor(palette.onAction)
            background = palette.roundedFill(palette.actionFill, 11)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { completeAndFinish() }
        })

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) finish()
    }

    private fun confirmExternalRedirect(url: String) {
        val target = PayUrlPolicy.safeHost(url) ?: return
        if (redirectPrompt || isFinishing || !WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return
        redirectPrompt = true
        AlertDialog.Builder(this)
            .setTitle("继续到浏览器")
            .setMessage("收银台要转到 $target。请核对域名、金额与订单信息。")
            .setNegativeButton("取消", null)
            .setPositiveButton("打开浏览器") { _, _ ->
                if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return@setPositiveButton
                val opened = runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                }.isSuccess
                if (opened) completeAndFinish() else titleView.text = "无法打开浏览器，请返回订单重试"
            }
            .setOnDismissListener { redirectPrompt = false }
            .show()
    }

    /**
     * 是否允许加载。逻辑在 [com.water.widget.plugin.weilai.util.PayUrlPolicy]，可单测。
     *
     * @param url 目标地址。
     */
    internal fun isSafeUrl(url: String): Boolean =
        PayUrlPolicy.isSafe(url)

    /**
     * 是否是支付完成信号。
     *
     * @param url 当前地址。
     */
    internal fun isResultUrl(url: String): Boolean =
        PayUrlPolicy.isResult(url)

    private fun completeAndFinish() {
        if (finished) return
        finished = true
        setResult(RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        runCatching {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** 收银台地址。 */
        const val EXTRA_URL = "pay_url"

        /**
         * 构造启动 Intent。
         * @param url 收银台地址。
         */
        fun intent(activity: android.app.Activity, url: String): Intent =
            Intent(activity, PayWebActivity::class.java).putExtra(EXTRA_URL, url)
    }
}
