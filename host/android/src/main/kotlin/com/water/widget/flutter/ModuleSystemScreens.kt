package com.water.widget.flutter

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import com.water.widget.ConfigActivity
import com.water.widget.plugin.weilai.PayWebActivity
import com.water.widget.plugin.weilai.ScanActivity
import com.water.widget.plugin.weilai.model.PayLaunch
import com.water.widget.plugin.weilai.util.PayUrlPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The only native surfaces used by the three Flutter plugins: camera, location consent and checkout. */
internal class ModuleSystemScreens(private val activity: ConfigActivity) {
    private var pending: Pair<Int, CompletableDeferred<Intent?>>? = null
    private var consent: CompletableDeferred<Boolean>? = null

    @Suppress("DEPRECATION")
    private suspend fun launch(code: Int, intent: Intent): Intent? {
        check(pending == null && !activity.isFinishing) { "另一个系统窗口仍在处理" }
        val reply = CompletableDeferred<Intent?>()
        pending = code to reply
        try {
            activity.startActivityForResult(intent, code)
            return reply.await()
        } finally { if (pending?.second === reply) pending = null }
    }

    private fun Intent.withHostAppearance(): Intent {
        val prefs=activity.getSharedPreferences("waterwidget_archive_ui",Context.MODE_PRIVATE)
        return putExtra(com.water.widget.plugin.weilai.ui.HOST_THEME,com.water.widget.ThemeSettings.mode(activity).storageValue)
            .putExtra(com.water.widget.plugin.weilai.ui.HOST_REDUCED_MOTION,prefs.getBoolean("reduced",false)||prefs.getBoolean("starPower",false))
    }

    suspend fun scan(): String? = withContext(Dispatchers.Main.immediate) {
        launch(SCAN, Intent(activity, ScanActivity::class.java).withHostAppearance())?.getStringExtra(ScanActivity.EXTRA_DEVICE_CODE)
            ?.takeIf { it.isNotBlank() }
    }

    suspend fun checkout(next: PayLaunch): Unit = withContext(Dispatchers.Main.immediate) {
        when(next) {
            is PayLaunch.NeedAlipay -> {
                val uri = Uri.parse(next.scheme)
                require(uri.scheme in setOf("alipays", "alipay")) { "支付渠道地址无效" }
                launch(PAY, Intent(Intent.ACTION_VIEW, uri).setPackage("com.eg.android.AlipayGphone"))
            }
            is PayLaunch.NeedWeb -> {
                val domain = requireNotNull(PayUrlPolicy.safeHost(next.url)) { "收银台地址无效" }
                if (PayUrlPolicy.isEmbedded(next.url)) launch(PAY, PayWebActivity.intent(activity,next.url).withHostAppearance())
                else if (confirmExternal(domain)) launch(PAY, Intent(Intent.ACTION_VIEW,Uri.parse(next.url)).addCategory(Intent.CATEGORY_BROWSABLE))
            }
            else -> Unit
        }
        Unit
    }

    private suspend fun confirmExternal(domain: String): Boolean = suspendCancellableCoroutine { cont ->
        val dialog = AlertDialog.Builder(activity).setTitle("在浏览器打开收银台").setMessage("支付服务域名：$domain")
            .setPositiveButton("继续") { _,_ -> if(cont.isActive) cont.resume(true) }
            .setNegativeButton("取消") { _,_ -> if(cont.isActive) cont.resume(false) }
            .setOnCancelListener { if(cont.isActive) cont.resume(false) }.show()
        cont.invokeOnCancellation { activity.runOnUiThread { dialog.dismiss() } }
    }

    fun activityResult(code: Int, result: Int, data: Intent?): Boolean {
        if (code !in setOf(SCAN,PAY)) return false
        pending?.takeIf { it.first == code }?.second?.complete(if(result==Activity.RESULT_OK) data else null)
        return true
    }

    fun permissionResult(code: Int) {
        if (code == LOCATION) consent?.complete(hasLocation())
    }
    private fun hasLocation() = activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("MissingPermission", "DEPRECATION")
    suspend fun position(): Location = withContext(Dispatchers.Main.immediate) {
        if (!hasLocation()) {
            check(consent == null) { "正在请求定位权限" }
            val reply = CompletableDeferred<Boolean>()
            consent = reply
            try {
                activity.requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), LOCATION)
                check(reply.await()) { "定位签到需要本次使用时的精确位置权限" }
            } finally { consent = null }
        }
        val manager = activity.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { manager.isProviderEnabled(it) }
        for (provider in providers) {
            val sample = withTimeoutOrNull(12_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val cancel = CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    manager.getCurrentLocation(provider,cancel,activity.mainExecutor) { if(cont.isActive) cont.resume(it) }
                }
            }
            if(sample!=null && !sample.isMock && android.os.SystemClock.elapsedRealtimeNanos() - sample.elapsedRealtimeNanos in 0..60_000_000_000L) return@withContext sample
        }
        error("未取得当前精确位置，请检查定位开关后重试")
    }
    fun close(){pending?.second?.cancel();pending=null;consent?.cancel();consent=null}
    private companion object { const val SCAN=7761; const val PAY=7762; const val LOCATION=7763 }
}
