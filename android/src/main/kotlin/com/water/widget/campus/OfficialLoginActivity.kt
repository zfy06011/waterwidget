package com.water.widget.campus

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.water.widget.ThemeSettings
import com.water.widget.UI
import com.water.widget.ui.WaterTheme

/**
 * 校园账号登录（官方直连）。入口：「我的 → 校园服务 → 宿舍门禁」。
 *
 * 登录成功后门锁直接写进本地绑定表，所以回到首页即可用开关/磁贴开门，
 * 不需要再走「从日志导入」。
 */
class OfficialLoginActivity : ComponentActivity() {

    private val viewModel: OfficialLoginViewModel by viewModels {
        OfficialLoginViewModel.factory(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UI.applySystemBarAppearance(this, ThemeSettings.isDark(this))
        setContent {
            WaterTheme(mode = ThemeSettings.mode(this), door = true) {
                val state by viewModel.state.collectAsStateWithLifecycle()
                OfficialLoginScreen(
                    state = state,
                    onPhoneChange = viewModel::setPhone,
                    onCodeChange = viewModel::setCode,
                    onSendCode = viewModel::sendCode,
                    onLogin = viewModel::login,
                    onRetryWithAnotherPhone = viewModel::retryWithAnotherPhone,
                    onBack = { finish() }
                )
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, OfficialLoginActivity::class.java)
    }
}
