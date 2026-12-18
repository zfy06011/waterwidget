package com.water.widget.plugin.weilai

import com.water.widget.wplug.WplugOfficial

import com.water.widget.plugin.weilai.ui.applyWeilaiAppearance

import android.Manifest
import android.animation.ObjectAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.LinearInterpolator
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
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.water.widget.plugin.weilai.ui.StarGlyphs
import com.water.widget.plugin.weilai.ui.StarIcon
import com.water.widget.plugin.weilai.ui.StarKit
import com.water.widget.plugin.weilai.ui.StarMotion
import com.water.widget.plugin.weilai.ui.StarTheme
import com.water.widget.plugin.weilai.ui.applyWeilaiAppearance
import com.water.widget.plugin.weilai.ui.starAlpha
import com.water.widget.plugin.weilai.util.BarcodeDecoder
import com.water.widget.plugin.weilai.util.ImageRotation
import com.water.widget.plugin.weilai.util.QrParser
import com.water.widget.plugin.weilai.util.SurfaceCoordinator
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * W03 扫码页面。
 *
 * 只做一件事：把二维码文本交给 [QrParser]。扫码内容是不可信输入，本页不解 URL、不跳转，
 * 只做「解码 → QrParser 提取设备编码 → 返回给调用方」，调用方还要去服务端核实设备。
 *
 * 解码链路：CameraX 取 RGBA_8888 帧 → [ImageRotation] 转正 → [BarcodeDecoder]（ZXing）→ [QrParser]。
 * 相机、Surface 时序（[SurfaceCoordinator]）、看门狗、权限降级与手动输入兜底均与旧版一致，
 * 本次只重做界面：取景框 + 暗角、扫描线（属性动画，零重绘）、玻璃质感底部面板、系统栏内边距。
 *
 * 扫码页是相机画面上的覆盖层，配色固定使用夜间 token，不随主题切换。
 */
class ScanActivity : android.app.Activity(), LifecycleOwner {

    private lateinit var previewView: SurfaceView
    private lateinit var hintView: TextView
    private lateinit var manualRow: LinearLayout
    private lateinit var overlay: ScanOverlay
    private var cameraExecutor: ExecutorService? = null
    private var cameraProvider: ProcessCameraProvider? = null

    private val surfaceCoordinator = SurfaceCoordinator()
    private var holderCallback: SurfaceHolder.Callback? = null
    private var ownedUseCases: List<UseCase> = emptyList()

    /** 已交付结果后置 true，防止连续回调重复返回。 */
    private val handled = AtomicBoolean(false)
    private val night = StarTheme.NIGHT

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
        window.setDecorFitsSystemWindows(false)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        previewView = SurfaceView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        root.addView(previewView)

        holderCallback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = tryProvideSurface()
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                tryProvideSurface()
            override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        }
        holderCallback?.let { previewView.holder.addCallback(it) }

        overlay = ScanOverlay(this, night.accent)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        // 前景：顶部返回 + 底部面板；内边距跟随系统栏与键盘。
        val chrome = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(chrome, FrameLayout.LayoutParams(-1, -1))

        chrome.addView(glassPill("返回", leadingArrow = true) { finish() }.apply {
            layoutParams = LinearLayout.LayoutParams(-2, dp(44)).apply {
                marginStart = dp(16); topMargin = dp(8)
            }
        })
        chrome.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = StarKit.dpf(this@ScanActivity, 20f)
                setColor(starAlpha(night.surface, 0.9f))
                setStroke(dp(1), night.line)
            }
            setPadding(dp(18), dp(16), dp(18), dp(14))
        }
        hintView = TextView(this).apply {
            text = "把设备上的二维码对准取景框"
            textSize = 15f
            setTextColor(night.ink)
            typeface = StarKit.SERIF
            setPadding(0, 0, 0, dp(12))
        }
        sheet.addView(hintView)

        // 手动输入兜底：摄像头坏、权限被拒、码贴歪都能用。
        manualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, 0, 0, dp(12))
        }
        val manualInput = EditText(this).apply {
            hint = "手动输入设备编码"
            textSize = 15f
            setTextColor(night.ink)
            setHintTextColor(night.muted)
            setSingleLine()
            background = GradientDrawable().apply {
                cornerRadius = StarKit.dpf(this@ScanActivity, 12f)
                setColor(starAlpha(Color.BLACK, 0.25f))
                setStroke(dp(1), night.line)
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
        }
        val manualSubmit = glassButton("使用", primary = true) {
            deliver(QrParser.parse(manualInput.text.toString()))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(8) }
        }
        manualRow.addView(manualInput)
        manualRow.addView(manualSubmit)
        sheet.addView(manualRow)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(glassButton("手动输入编码", primary = false) {
            manualRow.visibility = if (manualRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f) })
        actions.addView(glassButton("取消", primary = false) { finish() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) }
        })
        sheet.addView(actions)
        chrome.addView(sheet, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(16), 0, dp(16), dp(12))
        })

        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            chrome.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(
            0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }

    private fun glassPill(caption: String, leadingArrow: Boolean, onTap: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = StarKit.dpf(this@ScanActivity, 22f)
                setColor(starAlpha(night.surface, 0.72f))
                setStroke(dp(1), night.line)
            }
            setPadding(dp(14), 0, dp(16), 0)
            isClickable = true
            contentDescription = caption
            foreground = StarKit.pressed(this@ScanActivity, night, 22f)
            setOnClickListener { onTap() }
            if (leadingArrow) {
                addView(StarIcon(this@ScanActivity, StarGlyphs.ARROW, night.ink, 16f).apply { rotation = 180f })
            }
            addView(TextView(this@ScanActivity).apply {
                text = caption
                textSize = 14f
                setTextColor(night.ink)
                setPadding(dp(6), 0, 0, 0)
            })
        }

    private fun glassButton(caption: String, primary: Boolean, onTap: () -> Unit): TextView =
        TextView(this).apply {
            text = caption
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            setTextColor(if (primary) night.onControl else night.ink)
            setPadding(dp(16), 0, dp(16), 0)
            background = GradientDrawable().apply {
                cornerRadius = StarKit.dpf(this@ScanActivity, 12f)
                if (primary) {
                    setColor(night.control)
                } else {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), night.line)
                }
            }
            isClickable = true
            foreground = StarKit.pressed(this@ScanActivity, night, 12f)
            setOnClickListener { onTap() }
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
        overlay.setScanning(!StarMotion.still(this))
    }

    override fun onPause() {
        overlay.setScanning(false)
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

                // 绑定成功但画面不来（比如相机被占用）不会抛异常，只表现为黑屏。
                previewView.postDelayed(previewWatchdog, PREVIEW_WATCHDOG_MS)
            },
            mainExecutor,
        )
    }

    /** 预览看门狗：只做兜底提示，不主动解绑相机（可能只是起得慢）。 */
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
     * **① 回调等的是永远不会再来的事件。** `startCamera()` 在 `onCreate` 里就跑了，
     * 此时 SurfaceView 通常已经完成 `surfaceCreated`。CameraX 的 `SurfaceRequest`
     * 到来时再注册回调，系统**不会补发** `surfaceCreated`，画面纯黑。
     *
     * **② 重复请求会叠加回调。** 每次换绑/重建都会来一次 `SurfaceRequest`，
     * 旧回调还持有过期的 `request`，谁先触发不可控。
     *
     * **③ 生命周期泄漏。** 回调从未 `removeCallback`，Activity 销毁后仍可能被调用。
     *
     * ## 现在的做法
     *
     * 一个持久的、只注册一次的 callback 管住所有请求：
     * - Surface 已 `isValid` 时**立即**供给，不等事件；
     * - 尚未就绪时只暂存最新一个请求，等 `surfaceCreated` 到了再给；
     * - 任何时刻只保留一个待处理请求，新的顶掉旧的；
     * - `onDestroy` 里统一放弃未完成的请求并摘除回调。
     */
    private val surfaceProvider = Preview.SurfaceProvider { request ->
        runOnUiThread {
            surfaceCoordinator.offer(request)?.let { stale ->
                runCatching { (stale as? SurfaceRequest)?.willNotProvideSurface() }
            }
            tryProvideSurface()
        }
    }

    private fun tryProvideSurface() {
        val surface = runCatching { previewView?.holder?.surface }.getOrNull()
        if (!surfaceCoordinator.shouldProvide(surface?.isValid == true)) return
        val request = surfaceCoordinator.take() as? SurfaceRequest ?: return
        if (surface == null) return
        request.provideSurface(surface, executor()) { }
    }

    /** 逐帧分析：读像素 → 转正 → 解码 → 解析。任一环失败只是这一帧没结果。 */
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

    /** 只有 [QrParser.ParsedCode.DeviceCode] 才会回传；不支持的形态就地提示。 */
    private fun deliver(parsed: QrParser.ParsedCode) {
        when (parsed) {
            is QrParser.ParsedCode.DeviceCode -> {
                if (!handled.compareAndSet(false, true)) return
                setResult(RESULT_OK, Intent().putExtra(EXTRA_DEVICE_CODE, parsed.code))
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
        overlay.setScanning(false)
        runCatching { previewView.removeCallbacks(previewWatchdog) }
        runCatching { (surfaceCoordinator.discard() as? SurfaceRequest)?.willNotProvideSurface() }
        runCatching { holderCallback?.let { previewView.holder.removeCallback(it) } }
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val EXTRA_DEVICE_CODE = "device_code"
        private const val REQUEST_CAMERA = 1001
        private const val PREVIEW_WATCHDOG_MS = 2500L
    }
}

/**
 * 取景框：暗角（EVEN_ODD 挖空）+ 四角括号 + 一条扫描线。
 * 扫描线是独立子视图，用 translationY 属性动画驱动，不触发取景框重绘；
 * 离开前台或系统关闭动画时停止。
 */
internal class ScanOverlay(context: Context, accent: Int) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private val box = RectF()
    private val dim = Path()
    private val bracketPath = Path()
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73000000 }
    private val bracket = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * d
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xEBFFFFFF.toInt()
    }
    private val line = View(context).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(starAlpha(accent, 0f), starAlpha(accent, 0.9f), starAlpha(accent, 0f)),
        )
    }
    private var animator: ObjectAnimator? = null
    private var scanning = false

    init {
        setWillNotDraw(false)
        addView(line, LayoutParams((2 * d).toInt(), (2 * d).toInt()))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val side = minOf(w, h) * 0.62f
        val cx = w / 2f
        val cy = h * 0.40f
        box.set(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
        val r = 18f * d
        dim.reset()
        dim.fillType = Path.FillType.EVEN_ODD
        dim.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        dim.addRoundRect(box, r, r, Path.Direction.CW)
        val c = 26f * d
        bracketPath.reset()
        bracketPath.moveTo(box.left, box.top + c); bracketPath.lineTo(box.left, box.top + r)
        bracketPath.quadTo(box.left, box.top, box.left + r, box.top); bracketPath.lineTo(box.left + c, box.top)
        bracketPath.moveTo(box.right - c, box.top); bracketPath.lineTo(box.right - r, box.top)
        bracketPath.quadTo(box.right, box.top, box.right, box.top + r); bracketPath.lineTo(box.right, box.top + c)
        bracketPath.moveTo(box.right, box.bottom - c); bracketPath.lineTo(box.right, box.bottom - r)
        bracketPath.quadTo(box.right, box.bottom, box.right - r, box.bottom); bracketPath.lineTo(box.right - c, box.bottom)
        bracketPath.moveTo(box.left + c, box.bottom); bracketPath.lineTo(box.left + r, box.bottom)
        bracketPath.quadTo(box.left, box.bottom, box.left, box.bottom - r); bracketPath.lineTo(box.left, box.bottom - c)
        if (scanning) restart()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (box.isEmpty) return
        val inset = (14f * d).toInt()
        line.layout(
            box.left.toInt() + inset, box.top.toInt() + inset,
            box.right.toInt() - inset, box.top.toInt() + inset + (2f * d).toInt(),
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(dim, dimPaint)
        canvas.drawPath(bracketPath, bracket)
    }

    fun setScanning(on: Boolean) {
        scanning = on
        if (!on) {
            animator?.cancel()
            animator = null
            line.visibility = View.INVISIBLE
        } else {
            restart()
        }
    }

    private fun restart() {
        animator?.cancel()
        if (box.isEmpty) return
        line.visibility = View.VISIBLE
        animator = ObjectAnimator.ofFloat(line, "translationY", 0f, box.height() - 32f * d).apply {
            duration = 2200L
            repeatMode = ObjectAnimator.REVERSE
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
