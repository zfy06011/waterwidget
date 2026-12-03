package com.water.widget.plugin.weilai.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 界面零件的统一工厂。
 *
 * 对应 Flutter 预览里的 `_PageHeading` / `_Panel` / `_SectionHeader` /
 * `_Tag` / `_Entry` / `_Metric` / `_Notice` 七个组件。
 *
 * ## 为什么集中在这里
 *
 * 这些组件在 [com.water.widget.plugin.weilai.WeilaiActivity] 里各用十几到几十次。
 * 如果每个都就地 new 一个 LinearLayout 再手动设背景/圆角/字号，
 * 会得到几百行重复代码，且改一处视觉要翻遍全文。集中成工厂后：
 * 页面代码只剩「有哪几块」「点了做什么」，视觉全在这里。
 *
 * 一个调用点的密度大概是这样：
 * ```
 * content.addView(ui.panel(ui.sectionHeader("设备")) { ... })
 * ```
 * 而不是 15 行 padding/background/字号设置。
 */
class WeilaiUi(private val context: Context, var palette: WeilaiPalette) {

    // ---- 排版常量，与预览对齐 ----

    /** 页面左右留白。 */
    private val gutter: Int get() = palette.dp(22)

    /** 卡片内边距。 */
    private val panelPadding: Int get() = palette.dp(18)

    /** 卡片间距。 */
    private val panelGap: Int get() = palette.dp(12)

    // ---- 页面骨架 ----

    /**
     * 整页根容器：渐变背景 + 星点，内容竖向排列。
     *
     * @param body 内容区；调用方往里 addView。
     */
    fun page(body: LinearLayout): LinearLayout {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(palette.pageBackground())
        }
        root.addView(body, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ))
        return root
    }

    /** 内容区容器，带左右留白。 */
    fun content(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(gutter, palette.dp(22), gutter, palette.dp(148))
    }

    // ---- _PageHeading ----

    /**
     * 页首标题区：细线 + 大写 kicker + 大号衬线标题 + 副标题。
     *
     * @param kicker 小号大写英文，如 `EVERYDAY LIFE ORBIT`。
     * @param title 中文主标题。
     * @param subtitle 一句话说明。
     */
    fun pageHeading(kicker: String, title: String, subtitle: String): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }

        // 细线 + kicker 同一行。
        box.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(View(context).apply {
                setBackgroundColor(palette.accent)
                layoutParams = LinearLayout.LayoutParams(palette.dp(19), palette.dp(1))
            })
            addView(TextView(context).apply {
                text = kicker.uppercase()
                setTextColor(palette.accent)
                textSize = 10f
                letterSpacing = 0.175f
                typeface = palette.mono
                setPadding(palette.dp(9), 0, 0, 0)
            })
        })

        box.addView(label(title, palette.ink, 34f, palette.serif, bold = false).apply {
            setPadding(0, palette.dp(10), 0, 0)
            letterSpacing = 0.02f
        })
        box.addView(label(subtitle, palette.muted, 12.5f).apply {
            setLineSpacing(palette.sp(3), 1f)
            setPadding(0, palette.dp(10), 0, 0)
        })
        return box
    }

    // ---- _SectionHeader ----

    /**
     * 区块小标题：左中文标题，右可选 meta 文案或「查看」箭头。
     *
     * @param title 区块名。
     * @param meta 右侧灰字，如「6 台」。
     * @param onTap 右侧箭头点击；null 则不出箭头。
     */
    fun sectionHeader(title: String, meta: String? = null, onTap: (() -> Unit)? = null): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(palette.dp(2), palette.dp(24), palette.dp(2), palette.dp(12))
        }
        row.addView(label(title, palette.ink, 17f, palette.serif).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (meta != null) {
            row.addView(label(meta, palette.muted, 11f))
        }
        if (onTap != null) {
            row.addView(actionLink("›", onTap))
        }
        return row
    }

    // ---- _Panel ----

    /**
     * 卡片。对应预览的 `_Panel`：圆角 20、细描边、可高亮。
     *
     * @param content 卡片内容。
     * @param highlighted 高亮卡片（主色描边），用于「余额」「本月消费」这类重点块。
     * @param padding 自定义内边距。
     */
    fun panel(
        content: View,
        highlighted: Boolean = false,
        padding: Int? = null,
    ): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.panelBackground(highlighted)
            val p = padding ?: panelPadding
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = panelGap }
        }
        card.addView(content, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        return card
    }

    /** 卡片 + 标题的组合，最常用的一种。 */
    fun titledPanel(title: String, content: View, highlighted: Boolean = false): LinearLayout {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (title.isNotBlank()) {
            body.addView(label(title, palette.ink, 16f).apply {
                setPadding(0, 0, 0, palette.dp(8))
            })
        }
        body.addView(content)
        return panel(body, highlighted)
    }

    // ---- _Tag ----

    /**
     * 胶囊标签。可点可选。
     *
     * @param text 标签文字。
     * @param active 选中态（主色底 + 主色字）。
     * @param onTap 点击回调；null 则只是静态标签。
     */
    fun tag(text: String, active: Boolean = false, onTap: (() -> Unit)? = null): TextView =        TextView(context).apply {
            this.text = text
            textSize = 11f
            typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            setTextColor(if (active) palette.accent else palette.muted)
            setPadding(palette.dp(12), palette.dp(7), palette.dp(12), palette.dp(7))
            background = palette.pillBackground(active)
            minHeight = palette.dp(34)
            gravity = Gravity.CENTER
            if (onTap != null) {
                isClickable = true
                setOnClickListener { onTap() }
            }
        }

    // ---- _Metric ----

    /**
     * 数值 + 说明。用于「附近设备 06 / 空闲可用 04」这种三连排。
     *
     * @param value 数值，大号衬线。
     * @param label 说明。
     */
    fun metric(value: String, label: String): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.START
        addView(this@WeilaiUi.label(value, palette.ink, 25f, palette.serif))
        addView(this@WeilaiUi.label(label, palette.muted, 10.5f).apply {
            setPadding(0, palette.dp(3), 0, 0)
        })
    }

    // ---- _Entry ----

    /**
     * 列表行：图标底座 + 标题/副标题 + 右侧文案 + 箭头。
     *
     * @param icon 图标文字（系统字体没有 Material 图标，用几何符号代替）。
     * @param title 主文案。
     * @param subtitle 副文案。
     * @param trailing 右侧文案，如 `−¥3.00`。
     * @param onTap 点击回调。
     * @param chevron 是否显示右侧箭头；纯展示行可以关掉。
     */
    fun entry(
        icon: String,
        title: String,
        subtitle: String? = null,
        trailing: String? = null,
        onTap: (() -> Unit)? = null,
        chevron: Boolean = true,
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, palette.dp(12), 0, palette.dp(12))
            if (onTap != null) {
                isClickable = true
                setOnClickListener { onTap() }
            }
        }

        row.addView(TextView(context).apply {
            text = icon
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(palette.accent)
            background = palette.roundedFill(palette.softAccent, 11)
            layoutParams = LinearLayout.LayoutParams(palette.dp(38), palette.dp(38))
        })

        val textBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(palette.dp(13), 0, 0, 0)
        }
        textBox.addView(label(title, palette.ink, 13.5f, bold = true))
        if (!subtitle.isNullOrBlank()) {
            textBox.addView(label(subtitle, palette.muted, 11f).apply {
                setPadding(0, palette.dp(3), 0, 0)
            })
        }
        row.addView(textBox, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f,
        ))

        if (!trailing.isNullOrBlank()) {
            row.addView(label(trailing, palette.muted, 11f).apply {
                setPadding(0, 0, palette.dp(8), 0)
            })
        }
        if (chevron) {
            row.addView(label("›", palette.muted, 18f).apply {
                setPadding(0, 0, palette.dp(2), 0)
            })
        }
        return row
    }

    // ---- _Notice ----

    /**
     * 底部提示。用于「本页为演示」「数据以服务端为准」这类声明。
     *
     * @param message 提示文本。
     */
    fun notice(message: String): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        setPadding(0, palette.dp(16), 0, 0)
        addView(label("ⓘ", palette.muted, 13f))
        addView(label(message, palette.muted, 11f).apply {
            setPadding(palette.dp(7), 0, 0, 0)
            setLineSpacing(palette.sp(2), 1f)
        }, LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f,
        ))
    }

    // ---- 基础件 ----

    /**
     * 一段文字。
     *
     * @param text 内容。
     * @param color 颜色。
     * @param sizeSp 字号。
     * @param face 字体；默认无衬线。
     * @param bold 是否加粗。
     */
    fun label(
        text: String,
        color: Int,
        sizeSp: Float,
        face: Typeface = palette.sans,
        bold: Boolean = false,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextColor(color)
        textSize = sizeSp
        typeface = if (bold) Typeface.create(face, Typeface.BOLD) else face
    }

    /**
     * 主按钮：强调色实底。
     *
     * ## 为什么 onTap 放在最后一个参数
     *
     * Kotlin 的尾随 lambda 只会绑定到**最后一个**函数类型参数。如果把
     * `enabled` 放最后，`ui.primaryButton("扫码") { ... }` 会报
     * 「No value passed for parameter 'onTap'」，所有调用点都得写
     * 具名参数。放在最后才能用最自然的写法。
     *
     * @param text 按钮文字。
     * @param enabled false 时置灰不可点。
     * @param onTap 点击回调。
     */
    fun primaryButton(text: String, enabled: Boolean = true, onTap: () -> Unit): TextView =
        button(text, enabled, onTap) {
            it.setBackground(palette.roundedFill(palette.actionFill, 11))
            it.setTextColor(palette.onAction)
        }

    /**
     * 次按钮：描边。
     *
     * @param text 按钮文字。
     * @param enabled false 时置灰不可点。
     * @param onTap 点击回调。
     */
    fun secondaryButton(text: String, enabled: Boolean = true, onTap: () -> Unit): TextView =
        button(text, enabled, onTap) {
            it.background = palette.pillBackground(false, 11)
            it.setTextColor(palette.ink)
        }

    /**
     * 危险按钮：红描边。用于「取消订单」这类不可逆动作。
     *
     * @param text 按钮文字。
     * @param enabled false 时置灰不可点。
     * @param onTap 点击回调。
     */
    fun dangerButton(text: String, enabled: Boolean = true, onTap: () -> Unit): TextView =
        button(text, enabled, onTap) {
            it.background = palette.pillBackground(false, 11)
            it.setTextColor(palette.danger)
        }

    private fun button(
        text: String,
        enabled: Boolean,
        onTap: () -> Unit,
        style: (TextView) -> Unit,
    ): TextView = TextView(context).apply {
        this.text = text
        textSize = 12f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        gravity = Gravity.CENTER
        minHeight = palette.dp(48)
        setPadding(palette.dp(14), palette.dp(12), palette.dp(14), palette.dp(12))
        isClickable = enabled
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.42f
        style(this)
        if (enabled) setOnClickListener { onTap() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    }

    /** 横向排一行，均分宽度。 */
    fun row(vararg views: View): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEachIndexed { index, view ->
            addView(view, LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply { if (index > 0) marginStart = palette.dp(8) })
        }
    }

    /** 细分隔线。 */
    fun divider(): View = View(context).apply {
        setBackgroundColor(palette.hairline)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            1,
        ).apply { topMargin = palette.dp(2); bottomMargin = palette.dp(2) }
    }

    /** 右侧「查看」箭头。 */
    private fun actionLink(symbol: String, onTap: () -> Unit): TextView =
        label(symbol, palette.accent, 18f).apply {
            setPadding(palette.dp(8), 0, palette.dp(4), 0)
            isClickable = true
            setOnClickListener { onTap() }
        }

    /** 切深浅色后重建调色板引用。 */
    fun applyPalette(next: WeilaiPalette) {
        palette = next
    }
}
