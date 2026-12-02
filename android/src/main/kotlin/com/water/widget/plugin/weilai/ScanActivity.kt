package com.water.widget.plugin.weilai

import com.water.widget.wplug.WplugOfficial

import com.water.widget.plugin.weilai.ui.applyWeilaiAppearance

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.SurfaceRequest
import com.water.widget.plugin.weilai.util.SurfaceCoordinator
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.water.widget.plugin.weilai.util.BarcodeDecoder
import com.water.widget.plugin.weilai.util.ImageRotation
import com.water.widget.plugin.weilai.util.QrParser
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * W03 扫码页面。
 *
 * ## 只做一件事：把二维码文本交给 [QrParser]
 *
 * 扫码拿到的内容是**不可信输入**。本页面不解 URL、不跳转、不执行任何
 * 来自二维码的动作，只做「解码 → QrParser 提取设备编码 → 返回给调用方」。
 * 调用方拿到编码后必须再去服务端 `getByDeviceCode` 核实设备真实存在。
 *
 * ## 解码链路
 *
 * CameraX 取 RGBA_8888 帧 → [ImageRotation] 按传感器角度转正 →
 * [BarcodeDecoder]（ZXing）解码 → [QrParser] 提取设备编码。
 * 每一环都能单独测：旋转与解码是纯函数，解析器已有测试。
 *
 * ## 为什么自己实现 LifecycleOwner
 *
 * CameraX 的 `bindToLifecycle` 要一个 `androidx.lifecycle.LifecycleOwner`，
 * 而插件刻意不继承 AndroidX 的 `ComponentActivity`（那会拉进整套
 * AppCompat/Fragment 依赖）。这里用 [LifecycleRegistry] 手写一个最小
 * 生命周期，只在扫码页用，不影响插件其它部分。
 *
 * ## 权限
 *
 * 相机权限是运行时权限。拒绝时**不崩**，降级为「手动输入编码」，
 * 因为扫码是可选能力（Manifest 里 camera 也是 required=false）。
 */
class ScanActivity : android.app.Activity(), LifecycleOwner {

    private lateinit var previewView: SurfaceView
    private lateinit var hintView: TextView
    private lateinit var manualRow: LinearLayout
    private var cameraExecutor: ExecutorService? = null
    private var cameraProvider: ProcessCameraProvider? = null

    /**
     * 待供给请求的时序管理。
     *
     * 逻辑全在 [SurfaceCoordinator] 里，可脱离 Android 单测；
     * 这里只把真实 `SurfaceRequest` 喂进去。
     */
    private val surfaceCoordinator = SurfaceCoordinator()

    /** 持久的 SurfaceHolder 回调；`onDestroy` 里摘掉，避免泄漏。 */
    private var holderCallback: SurfaceHolder.Callback? = null
    private var ownedUseCases: List<UseCase> = emptyList()

    /** 已交付结果后置 true，防止连续回调重复返回。 */
    private val handled = AtomicBoolean(false)

    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    override fun onCreate(savedInstanceState: Bundle?) {
        applyWeilaiAppearance()
        super.onCreate(savedInstanceState)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) {
            finish()
            return
        }
        buildUi()
        if (hasCameraPermission()) {
            startCamera()
        } else {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this)

        previewView = SurfaceView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        root.addView(previewView)

        // 持久回调：全程只注册这一次，供 surfaceProvider 在多轮请求间复用。
        holderCallback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                // Surface 就绪 —— 如果之前有请求在等，现在补给它。
                tryProvideSurface()
            }

            override fun surfaceChanged(
                holder: SurfaceHolder,
                format: Int,
                width: Int,
                height: Int,
            ) {
                // 尺寸变化后 Surface 仍是同一块，但重新校验一次更稳。
                tryProvideSurface()
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        }
        holderCallback?.let { previewView.holder.addCallback(it) }

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(20), dp(20), dp(20), dp(32))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.BOTTOM }
        }

        hintView = TextView(this).apply {
            text = "把设备上的二维码对准取景框"
            textSize = 15f
            // 扫码页是**相机画面上的覆盖层**，配色不跟主题走：
            // 无论深浅模式，背后都是实时取景的亮暗不定的画面，
            // 只能用白色文字 + 深色投影保证可读性。
            setTextColor(0xFFFFFFFF.toInt())
            setShadowLayer(4f, 0f, 2f, 0x99000000.toInt())
            setPadding(0, 0, 0, dp(12))
        }
        overlay.addView(hintView)

        // 手动输入兜底：摄像头坏、权限被拒、码贴歪都能用。
        manualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        val manualInput = EditText(this).apply {
            hint = "手动输入设备编码"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xCCFFFFFF.toInt())
            setBackgroundColor(0x66000000)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val manualSubmit = Button(this).apply {
            text = "使用"
            setOnClickListener { deliver(QrParser.parse(manualInput.text.toString())) }
        }
        manualRow.addView(manualInput)
        manualRow.addView(manualSubmit)
        overlay.addView(manualRow)

        val manualToggle = Button(this).apply {
            text = "手动输入编码"
            setOnClickListener {
                manualRow.visibility =
                    if (manualRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        overlay.addView(manualToggle)

        val cancel = Button(this).apply {
            text = "取消"
            setOnClickListener { finish() }
        }
        overlay.addView(cancel)

        root.addView(overlay)
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
    }

    override fun onResume() {
        super.onResume()
        if (!WplugOfficial.enabled(this, WplugOfficial.WEILAI)) {
            finish()
            return
        }
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onPause() {
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
        super.onPause()
    }

    override fun onStop() {
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onStop()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (isFinishing || !WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return
        if (requestCode == REQUEST_CAMERA) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                startCamera()
            } else {
                // 不退出：降级到手动输入，并直接展示输入框。
                hintView.text = "未授予相机权限，请手动输入设备编码"
                manualRow.visibility = View.VISIBLE
            }
        }
    }

    private fun hasCameraPermission(): Boolean =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** 启动相机并绑定分析。 */
    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener(
            Runnable {
                if (isFinishing || isDestroyed || !WplugOfficial.enabled(this, WplugOfficial.WEILAI)) return@Runnable
                val provider = runCatching { providerFuture.get() }.getOrNull()
                if (provider == null) {
                    hintView.text = "相机不可用，请手动输入设备编码"
                    manualRow.visibility = View.VISIBLE
                    return@Runnable
                }
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(surfaceProvider)
                }

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    // 直接要 RGBA，省掉 YUV→RGB 的手写转换，解码器只吃 int 数组。
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also {
                        it.setAnalyzer(
                            executor(),
                            ImageAnalysis.Analyzer { proxy -> analyze(proxy) },
                        )
                    }

                runCatching {
                    if (ownedUseCases.isNotEmpty()) provider.unbind(*ownedUseCases.toTypedArray())
                    provider.bindToLifecycle(
                        this,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                    ownedUseCases = listOf(preview, analysis)
                }.onFailure {
                    hintView.text = "相机启动失败，请手动输入设备编码"
                    manualRow.visibility = View.VISIBLE
                    return@Runnable
                }

                // 绑定成功后开一个短计时：真机上「绑定成功但画面不来」的
                // 情况（比如被别的 App 占用相机）不会有异常抛出来，
                // 只表现成黑屏。这时至少要让用户能走手动输入。
                previewView.postDelayed(previewWatchdog, PREVIEW_WATCHDOG_MS)
            },
            mainExecutor,
        )
    }

    /**
     * 预览看门狗。
     *
     * 绑定后 [PREVIEW_WATCHDOG_MS] 内没拿到有效 Surface，就提示并放出
     * 手动输入入口 —— 比让用户盯着黑屏强。**注意这只是兜底提示，
     * 不主动解绑相机**：相机可能只是起得慢，解绑反而打断它。
     */
    private val previewWatchdog = Runnable {
        val valid = runCatching { previewView.holder.surface?.isValid == true }
            .getOrDefault(false)
        if (!valid && !isFinishing) {
            hintView.text = "相机画面未就绪，可先手动输入设备编码"
            manualRow.visibility = View.VISIBLE
        }
    }

    /**
     * 预览表面提供者。
     *
     * 用 [SurfaceView] 自己实现，不依赖 `camera-view` 的 `PreviewView`：
     * `PreviewView` 会把 appcompat → fragment → emoji2 整条依赖链拖进来，
     * 而这里只需要「把相机的 Surface 显示出来」这一件事。
     *
     * ## 黑屏的三个成因（真机截图复现后重写）
     *
     * 早先的实现是「收到请求就注册一个 SurfaceHolder.Callback，等
     * `surfaceCreated` 再 provideSurface」。这一段在真机上直接黑屏，原因有三：
     *
     * **① 回调等的是永远不会再来的事件。**
     * `startCamera()` 在 `onCreate` 里就跑了，此时 SurfaceView 通常已经
     * 完成 `surfaceCreated`。CameraX 的 `SurfaceRequest` 到来时再注册回调，
     * 系统**不会补发** `surfaceCreated` —— 于是 `provideSurface` 永远不执行，
     * CameraX 拿不到 Surface，画面纯黑。
     *
     * **② 重复请求会叠加回调。**
     * 每次换绑/重建都会来一次 `SurfaceRequest`，而每次 `addCallback`
     * 都再挂一个，旧的回调还持有过期的 `request`，谁先触发不可控。
     *
     * **③ 生命周期泄漏。**
     * 回调从未 `removeCallback`，Activity 销毁后仍可能被调用。
     *
     * ## 现在的做法
     *
     * 用一个持久的、只注册一次的 callback 管住所有请求：
     * - Surface 已 `isValid` 时**立即**供给，不等事件；
     * - 尚未就绪时只暂存最新一个请求，等 `surfaceCreated` 到了再给；
     * - 任何时刻只保留一个待处理请求，新的顶掉旧的；
     * - `onDestroy` 里统一 `defer` 掉未完成的请求并摘除回调。
     */
    private val surfaceProvider = Preview.SurfaceProvider { request ->
        runOnUiThread {
            // 新的请求顶掉旧的：旧请求对应的那一路画面已经作废。
            surfaceCoordinator.offer(request)?.let { stale ->
                runCatching { (stale as? SurfaceRequest)?.willNotProvideSurface() }
            }
            tryProvideSurface()
        }
    }

    /**
     * 把暂存的 SurfaceRequest 供给当前 Surface。
     *
     * Surface 还没就绪就什么都不做 —— `surfaceCreated` 回调会再调一次。
     * 判断条件都交给 [SurfaceCoordinator]，这里只做 Android 侧的实际动作。
     */
    private fun tryProvideSurface() {
        val surface = runCatching { previewView?.holder?.surface }.getOrNull()
        if (!surfaceCoordinator.shouldProvide(surface?.isValid == true)) return
        val request = surfaceCoordinator.take() as? SurfaceRequest ?: return
        if (surface == null) return
        request.provideSurface(surface, executor()) {
            // 供给完成（或转换结束）；这里不需要额外动作。
        }
    }

    /**
     * 逐帧分析。
     *
     * 一次完整链路：读像素 → 转正 → 解码 → 解析设备编码。
     * 任一环失败都只是「这一帧没结果」，绝不抛到分析线程。
     */
    private fun analyze(imageProxy: ImageProxy) {
        try {
            if (handled.get()) return
            val rgba = readRgba(imageProxy) ?: return
            val rotated = ImageRotation.rotate(
                rgba,
                imageProxy.width,
                imageProxy.height,
                imageProxy.imageInfo.rotationDegrees,
            )
            when (val decoded = BarcodeDecoder.decodeArgb(rotated.pixels, rotated.width, rotated.height)) {
                is BarcodeDecoder.Result.Nothing -> Unit
                is BarcodeDecoder.Result.Text -> deliver(QrParser.parse(decoded.text))
            }
        } catch (_: Exception) {
            // 单帧异常忽略，等下一帧。
        } finally {
            imageProxy.close()
        }
    }

    /**
     * 把 RGBA_8888 的 ImageProxy 读成 int 像素数组。
     *
     * @param proxy 相机帧。
     * @return 像素数组；读取失败返回 null。
     */
    private fun readRgba(proxy: ImageProxy): IntArray? {
        val plane = proxy.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val width = proxy.width
        val height = proxy.height
        if (width <= 0 || height <= 0) return null
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (pixelStride != 4) return null
        val out = IntArray(width * height)
        buffer.rewind()
        val row = ByteArray(rowStride)
        for (y in 0 until height) {
            val rowBytes = if (y == height - 1) {
                // 最后一行可能没有完整 padding。
                minOf(rowStride, buffer.remaining())
            } else {
                rowStride
            }
            if (rowBytes <= 0) break
            buffer.get(row, 0, rowBytes)
            var source = 0
            var target = y * width
            for (x in 0 until width) {
                if (source + 3 >= rowBytes) break
                val r = row[source].toInt() and 0xFF
                val g = row[source + 1].toInt() and 0xFF
                val b = row[source + 2].toInt() and 0xFF
                val a = row[source + 3].toInt() and 0xFF
                out[target] = (a shl 24) or (r shl 16) or (g shl 8) or b
                source += pixelStride
                target++
            }
        }
        return out
    }

    /**
     * 交付解析结果。
     *
     * 只有 [QrParser.ParsedCode.DeviceCode] 才会回传；不支持的形态
     * 就地提示，绝不把原始文本当设备编码塞回调用方。
     */
    private fun deliver(parsed: QrParser.ParsedCode) {
        when (parsed) {
            is QrParser.ParsedCode.DeviceCode -> {
                if (!handled.compareAndSet(false, true)) return
                setResult(
                    RESULT_OK,
                    Intent().putExtra(EXTRA_DEVICE_CODE, parsed.code),
                )
                finish()
            }
            is QrParser.ParsedCode.Unsupported -> {
                runOnUiThread {
                    hintView.text = "无法识别：${parsed.reason}"
                    manualRow.visibility = View.VISIBLE
                }
            }
        }
    }

    override fun onDestroy() {
        // ① 取消看门狗，避免它回调已销毁的 View。
        runCatching { previewView.removeCallbacks(previewWatchdog) }
        // ② 未供给的 SurfaceRequest 明确告诉 CameraX「不会给了」，
        //    否则它内部会一直等这块 Surface。
        runCatching { (surfaceCoordinator.discard() as? SurfaceRequest)?.willNotProvideSurface() }
        // ③ 摘掉持久回调，防止 Activity 销毁后仍被系统回调。
        runCatching {
            holderCallback?.let { previewView.holder.removeCallback(it) }
        }
        holderCallback = null
        if (ownedUseCases.isNotEmpty()) runCatching { cameraProvider?.unbind(*ownedUseCases.toTypedArray()) }
        ownedUseCases = emptyList()
        cameraExecutor?.shutdown()
        cameraExecutor = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private fun executor(): ExecutorService =
        cameraExecutor ?: Executors.newSingleThreadExecutor().also { cameraExecutor = it }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** 回传的设备编码。 */
        const val EXTRA_DEVICE_CODE = "device_code"

        private const val REQUEST_CAMERA = 1001

        /** 预览看门狗的等待时长。 */
        private const val PREVIEW_WATCHDOG_MS = 2500L
    }
}
