package com.water.widget.campus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.water.widget.ble.DoorBindingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 校园账号登录页的状态。
 *
 * 只覆盖「发码 → 输码 → 落库」这条最短路径：
 * 学校选择、密码登录、微信授权、身份绑定这些中继链路才需要的步骤都不在这里。
 */
data class OfficialLoginUiState(
    val phone: String = "",
    val code: String = "",
    val busy: Boolean = false,
    /** 已发出验证码，等待输入。 */
    val codeSent: Boolean = false,
    val message: String = "",
    val messageIsError: Boolean = false,
    /** 登录成功后名下可用的门锁数量。 */
    val boundCount: Int = 0,
    /** 字段不合格被跳过的锁及原因。 */
    val rejections: List<String> = emptyList(),
    val done: Boolean = false
) {
    val canSendCode: Boolean
        get() = !busy && phone.trim().length == 11 && phone.trim().all { it.isDigit() }

    val canLogin: Boolean
        get() = !busy && codeSent && code.trim().length >= 4

    /** 已经绑定过门锁时给一句更好的开场白。 */
    val intro: String
        get() = if (done) "已绑定 $boundCount 把门锁" else "用校园账号登录，自动获取名下门锁"
}

/**
 * 官方链路登录的 ViewModel。
 *
 * 直连官方 host，不需要任何构建期配置（不需要 `CAMPUS_ACCESS_BASE_URL` 之类）。
 */
class OfficialLoginViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = DoorBindingStore(application)
    private val client = OfficialCampusClient()
    private val login = OfficialCampusLogin(client, storage)

    private val _state = MutableStateFlow(OfficialLoginUiState())
    val state: StateFlow<OfficialLoginUiState> = _state.asStateFlow()

    /** 发码拿到的挑战，输码登录时必须回传。 */
    private var challenge: SmsChallenge? = null

    fun setPhone(value: String) {
        // 只留数字，避免粘贴带空格或 +86
        val digits = value.filter { it.isDigit() }.take(11)
        _state.value = _state.value.copy(phone = digits, messageIsError = false)
    }

    fun setCode(value: String) {
        val digits = value.filter { it.isDigit() }.take(8)
        _state.value = _state.value.copy(code = digits, messageIsError = false)
    }

    // -----------------------------------------------------------------
    // 发码
    // -----------------------------------------------------------------

    fun sendCode() {
        val current = _state.value
        if (current.busy) return
        if (!current.canSendCode) {
            _state.value = current.copy(message = "请输入 11 位手机号", messageIsError = true)
            return
        }
        _state.value = current.copy(busy = true, message = "", messageIsError = false)
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { login.sendSmsCode(current.phone) }
            _state.value = when (outcome) {
                is OfficialCampusLogin.Outcome.SmsSent -> {
                    challenge = outcome.challenge
                    _state.value.copy(
                        busy = false,
                        codeSent = true,
                        message = outcome.message,
                        messageIsError = false
                    )
                }

                is OfficialCampusLogin.Outcome.Failed ->
                    _state.value.copy(busy = false, message = outcome.message, messageIsError = true)

                else ->
                    _state.value.copy(busy = false, message = "验证码发送失败", messageIsError = true)
            }
        }
    }

    // -----------------------------------------------------------------
    // 登录
    // -----------------------------------------------------------------

    fun login() {
        val current = _state.value
        if (current.busy) return
        val pending = challenge
        if (pending == null) {
            _state.value = current.copy(message = "请先获取验证码", messageIsError = true)
            return
        }
        if (!current.canLogin) {
            _state.value = current.copy(message = "请输入短信验证码", messageIsError = true)
            return
        }
        _state.value = current.copy(busy = true, message = "", messageIsError = false)
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { login.login(pending, current.code) }
            _state.value = when (outcome) {
                is OfficialCampusLogin.Outcome.Success -> _state.value.copy(
                    busy = false,
                    done = true,
                    boundCount = outcome.bindings.size,
                    rejections = outcome.rejections,
                    // 成功文案带上锁名，让人一眼确认绑的是哪把门
                    message = buildString {
                        append("已绑定：")
                        append(outcome.bindings.joinToString("、") { it.displayLabel })
                        if (outcome.replacedUnreadable) {
                            // 旧绑定解不开（密钥丢失等），本次已用新数据替换 —— 必须说出来，
                            // 否则用户会以为只是「刷新了一下」。
                            append("\n原绑定已无法读取，已用本次登录的数据重建")
                        }
                    },
                    messageIsError = false
                )

                is OfficialCampusLogin.Outcome.NoLocks -> _state.value.copy(
                    busy = false,
                    message = "登录成功，但${outcome.message}",
                    messageIsError = true
                )

                is OfficialCampusLogin.Outcome.Failed -> _state.value.copy(
                    busy = false,
                    message = outcome.message,
                    messageIsError = true
                )

                is OfficialCampusLogin.Outcome.SmsSent -> _state.value.copy(busy = false)
            }
        }
    }

    fun retryWithAnotherPhone() {
        challenge = null
        _state.value = OfficialLoginUiState()
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = "", messageIsError = false)
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    OfficialLoginViewModel(application) as T
            }
    }
}
