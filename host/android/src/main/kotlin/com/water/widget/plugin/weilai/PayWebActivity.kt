package com.water.widget.plugin.weilai

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.CookieManager
import android.widget.LinearLayout
import android.widget.TextView
import com.water.widget.plugin.weilai.ui.StarGlyphs
import com.water.widget.plugin.weilai.ui.StarIcon
import com.water.widget.plugin.weilai.ui.StarKit
import com.water.widget.plugin.weilai.ui.WeilaiPalette
import com.water.widget.plugin.weilai.ui.applyWeilaiAppearance
import com.water.widget.plugin.weilai.util.PayUrlPolicy
import com.water.widget.wplug.WplugOfficial
import com.water.widget.plugin.weilai.ui.starAlpha

/**
 * H5 收银台（`payByAbc` / `lakalaPay-*` 的落地页）。
 *
 * 安全约束与旧版完全一致：只允许 https；拒绝 javascript: / file: / content:；
 * 站内跳转只放行 https，其它 scheme 一律不外跳；不加 JS 桥。
 * 页面跳到 `weilai-pay-result://` 或 URL 出现成功标记只代表用户走完页面，
 * 到账以服务端 `getByOrderNo` 轮询为准。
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
    private lateinit var progress: View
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
        window.setDecorFitsSystemWindows(false)
        window.setBackgroundDrawable(ColorDrawable(palette.surface))
        window.isNavigationBarContrastEnforced = false

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(16), 0)
        }
        bar.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(10), 0, dp(12), 0)
            isClickable = true
            contentDescription = "关闭收银台"
            foreground = StarKit.pressed(this@PayWebActivity, palette.theme, 12f)
            setOnClickListener { finish() }
            addView(StarIcon(this@PayWebActivity, StarGlyphs.ARROW, palette.ink, 16f).apply { rotation = 180f })
            addView(TextView(this@PayWebActivity).apply {
                text = "返回"
                textSize = 14f
                setTextColor(palette.ink)
                setPadding(dp(6), 0, 0, 0)
            })
        })
        titleView = TextView(this).apply {
            text = "收银台"
            textSize = 17f
            typeface = palette.serif
            setTextColor(palette.ink)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bar.addView(titleView)
        root.addView(bar)

        // 加载进度：1dp 细线，页面开始加载时出现，结束后淡出。
        progress = View(this).apply {
            setBackgroundColor(starAlpha(palette.accent, 0.8f))
            pivotX = 0f
            scaleX = 0f
            alpha = 0f
        }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)))

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                setGeolocationEnabled(false)
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                userAgentString = userAgentString + " WaterWidgetWeilai/1.0"
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    val indicator = this@PayWebActivity.progress
                    indicator.animate().cancel()
                    indicator.alpha = 1f
                    indicator.scaleX = newProgress / 100f
                    if (newProgress >= 100) {
                        if (com.water.widget.plugin.weilai.ui.StarMotion.still(this@PayWebActivity)) indicator.alpha = 0f
                        else indicator.animate().alpha(0f).setDuration(260L).start()
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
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
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            setTextColor(palette.onAction)
            background = GradientDrawable().apply {
                cornerRadius = StarKit.dpf(this@PayWebActivity, 12f)
                setColor(palette.actionFill)
            }
            minHeight = dp(48)
            isClickable = true
            foreground = StarKit.pressed(this@PayWebActivity, palette.theme, 12f)
            setOnClickListener { completeAndFinish() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(8), dp(16), dp(10))
        })

        setContentView(root)
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (palette.dark) 0 else lightBars, lightBars)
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val EXTRA_URL = "pay_url"

        fun intent(activity: android.app.Activity, url: String): Intent =
            Intent(activity, PayWebActivity::class.java).putExtra(EXTRA_URL, url)
    }
}
