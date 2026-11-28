package com.water.widget

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.text.TextUtils
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.water.widget.ui.LoginPlatform
import com.water.widget.ui.LoginScreen
import com.water.widget.ui.LoginUiStateFactory
import com.water.widget.ui.WaterTheme
import org.json.JSONObject

/**
 * Compose 版登录页。两条通道，都是普通短信登录，不需要任何支付宝授权：
 *
 *   APP   → `ApplicationType: 1,1` + `VersionCode/UA 3.1.10` + keyed BLAKE3 的 `?sign=`
 *   SCORE → `ApplicationType: 1,5` + `VersionCode 2.0.83` + MD5(MINI 盐) 的 `?sign=`
 *
 * 两者 body 都只发 `{un, authCode}`，拿到的任务列表互补，因此都要能登。
 * 界面上不再有「支付宝授权」入口——那条路需要官方 appId 签发的 openCode，
 * 与短信登录无关，也不该出现在这里。
 */
class LoginActivity : ComponentActivity() {
    private var platform = LoginPlatform.APP
    private var phone = ""
    private var graphCode = ""
    private var smsCode = ""
    private var captchaKey = ""
    private var captchaBitmap: Bitmap? = null
    private var smsSent = false
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        phone = intent.getStringExtra(EXTRA_PHONE).orEmpty()
        platform = if (intent.getBooleanExtra(EXTRA_APP, true)) LoginPlatform.APP else LoginPlatform.SCORE
        render()
    }

    companion object {
        private const val EXTRA_PHONE = "login_phone"
        private const val EXTRA_APP = "login_app"

        fun reloginIntent(context: android.content.Context, phone: String, app: Boolean) =
            android.content.Intent(context, LoginActivity::class.java)
                .putExtra(EXTRA_PHONE, phone)
                .putExtra(EXTRA_APP, app)
    }

    private fun render() {
        setContent {
            WaterTheme(mode = ThemeSettings.mode(this)) {
                LoginScreen(
                    state = LoginUiStateFactory.from(
                        platform, captchaBitmap != null, smsSent, phone, graphCode, smsCode,
                        gatewayConfigured = BuildConfig.API_GATEWAY.isNotBlank()
                    ),
                    phone = phone,
                    graphCode = graphCode,
                    smsCode = smsCode,
                    captchaBitmap = captchaBitmap,
                    loading = loading,
                    onPlatformChange = { platform = it; smsSent = false; render() },
                    onPhoneChange = { phone = it.trim(); smsSent = false; render() },
                    onGraphCodeChange = { graphCode = it.trim(); render() },
                    onSmsCodeChange = { smsCode = it.trim(); render() },
                    onLoadCaptcha = { loadCaptcha() },
                    onSendSms = { sendSms() },
                    onLogin = { doLogin() },
                    onBack = { finish() }
                )
            }
        }
    }

    private fun loadCaptcha() {
        if (!canUseSmsLogin()) return
        if (!isValidPhone(phone)) {
            toast("请输入正确的手机号")
            return
        }
        setLoading(true)
        captchaKey = IlifeApi.newCaptchaKey()
        IlifeApi.captcha(captchaKey) { bytes, err ->
            runOnUiThread {
                setLoading(false)
                if (bytes == null) {
                    toast("获取图形码失败: ${err ?: "未知错误"}")
                    return@runOnUiThread
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp == null) {
                    toast("图形码解析失败")
                    return@runOnUiThread
                }
                captchaBitmap = bmp
                smsSent = false
                toast("图形码已加载，请填写后发送短信")
                render()
            }
        }
    }

    private fun sendSms() {
        if (!canUseSmsLogin()) return
        if (!isValidPhone(phone)) {
            toast("请输入正确的手机号")
            return
        }
        if (graphCode.isBlank()) {
            toast("请输入图形验证码")
            return
        }
        setLoading(true)
        // 短信与登录必须走同一条通道（1,1 / 3.1.10），否则会出现
        // 「短信按小程序通道发、登录按 App 通道发」的混搭，验签必然对不上。
        IlifeApi.sendSms(phone, graphCode, captchaKey, platform == LoginPlatform.APP) { json, err ->
            runOnUiThread {
                setLoading(false)
                if (json == null) {
                    toast("发送出错: ${err ?: "未知错误"}")
                    return@runOnUiThread
                }
                val code = json.optInt("code", -999)
                if (code == 0) {
                    smsSent = true
                    toast("短信已发送，请查收")
                } else {
                    smsSent = false
                    toast("发送失败: ${json.optString("msg", "code=$code")}")
                }
                render()
            }
        }
    }

    private fun doLogin() {
        if (!canUseSmsLogin()) return
        if (smsCode.isBlank()) {
            toast("请输入短信验证码")
            return
        }
        setLoading(true)
        val requestPhone = phone
        val requestPlatform = platform
        IlifeApi.login(requestPhone, smsCode, requestPlatform == LoginPlatform.APP) { json, err ->
            runOnUiThread {
                setLoading(false)
                if (json == null) {
                    toast("登录出错: ${err ?: "未知错误"}")
                    return@runOnUiThread
                }
                handleLoginResult(json, requestPhone, requestPlatform)
            }
        }
    }

    private fun handleLoginResult(json: JSONObject, requestPhone: String, requestPlatform: LoginPlatform) {
        val code = json.optInt("code", -999)
        if (code != 0) {
            toast("登录失败: ${json.optString("msg", "code=$code")}")
            return
        }
        val al = json.optJSONObject("data")?.optJSONObject("al")
        val newToken = al?.optString("token") ?: ""
        if (newToken.isBlank()) {
            toast("登录返回异常：无 token")
            return
        }
        val loginData = al ?: return

        val existing = AccountStore.get(this, requestPhone)
        val account = existing ?: Account(requestPhone)
        // 按通道写回对应字段，两者不可混：
        //   1,1 的 token 写进 appToken（设备控制 + App 侧积分，签名用 App 算法）
        //   1,5 的 token 写进 token   （小程序侧积分，签名用 MINI 盐）
        // 写错会让下游 useApp = !hasToken() 判错通道，score-send 用错盐必然验签失败。
        if (requestPlatform == LoginPlatform.APP) account.appToken = newToken
        else account.token = newToken
        if (TextUtils.isEmpty(account.uid)) account.uid = loginData.optString("uid")
        if (TextUtils.isEmpty(account.eid)) account.eid = loginData.optString("eid")
        AccountStore.addOrUpdate(this, account)
        fetchUidAsync(requestPhone, newToken, requestPlatform)
        toast(
            when {
                requestPlatform == LoginPlatform.SCORE -> "积分登录已完成（小程序通道）"
                account.hasToken() -> "用水与积分登录均已完成"
                else -> "用水登录已完成；需要小程序侧积分任务时再补「积分登录」"
            }
        )
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun fetchUidAsync(targetPhone: String, token: String, platform: LoginPlatform) {
        IlifeApi.viewInfoWithToken(token, platform == LoginPlatform.APP) { json, _ ->
            if (json != null && json.optInt("code", -999) == 0) {
                val data = json.optJSONObject("data")
                val id = data?.optString("id") ?: ""
                if (id.isNotBlank()) {
                    runOnUiThread { AccountStore.updateUid(this, targetPhone, token, id) }
                }
            }
        }
    }

    private fun setLoading(value: Boolean) {
        loading = value
        render()
    }

    private fun isValidPhone(value: String): Boolean = value.matches(Regex("^1\\d{10}$"))

    private fun canUseSmsLogin(): Boolean = BuildConfig.API_GATEWAY.isNotBlank()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
