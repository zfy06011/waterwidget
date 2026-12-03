package com.water.widget.plugin.weilai.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import com.water.widget.R

/** 星域向原生功能页传递入口和显示偏好。 */
internal const val HOST_THEME = "com.water.widget.plugin.extra.THEME"
internal const val HOST_REDUCED_MOTION = "com.water.widget.plugin.extra.REDUCED_MOTION"
internal const val HOST_CARD = "com.water.widget.plugin.extra.CARD_ID"

/**
 * 应用深浅主题。
 *
 * 必须**在 `super.onCreate()` 之前**调用，否则 `windowBackground`
 * 已经按旧主题解析完成，切换不生效。
 *
 * 注意 `WeilaiTheme` 在 `values/` 与 `values-night/` 下各有一份，
 * 系统夜间模式下会由资源系统自动选中。宿主指定深浅主题时覆盖系统设置。
 */
internal fun Activity.applyWeilaiAppearance() {
    setTheme(if (weilaiUsesDarkTheme()) R.style.WeilaiTheme_Dark else R.style.WeilaiTheme_Light)
}

/**
 * 判断是否用深色主题。
 *
 * 优先读宿主传入的 [HOST_THEME]，
 * 取不到时跟随系统夜间模式。
 */
internal fun Context.weilaiUsesDarkTheme(): Boolean = when ((this as? Activity)?.intent?.getStringExtra(HOST_THEME)) {
    "dark" -> true
    "light" -> false
    else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}

/** 把深浅主题透传给子页面（扫码、收银台），保证三个 Activity 视觉一致。 */
internal fun Intent.withWeilaiAppearance(from: Activity): Intent =
    putExtra(HOST_THEME, from.intent.getStringExtra(HOST_THEME))
        .putExtra(HOST_REDUCED_MOTION, from.intent.getBooleanExtra(HOST_REDUCED_MOTION, false))
