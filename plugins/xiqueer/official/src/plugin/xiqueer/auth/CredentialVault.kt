package com.water.widget.plugin.xiqueer.auth

import android.content.Context
import com.water.widget.plugin.xiqueer.storage.SecureStore
import org.json.JSONObject

/**
 * 凭据保管器。
 *
 * 为什么需要它
 * ------------
 * 服务端会话会过期（返回 `errcode:-1` 口令失败）。要让用户无感续期，
 * 就必须能在过期那一刻**重新登录**，而重新登录需要账号密码。
 *
 * 但需求文档的硬约束是「不保存明文密码」。
 *
 * 解决方式：用 Android Keystore 里的**不可导出密钥**加密后保存，
 * 这与「明文存放」是不同等级：
 *   - 密钥在 TEE / StrongBox 中生成，Keystore 之外拿不到
 *   - 数据即使被 root 拷走，没有该设备的 Keystore 也解不开
 *   - 卸载应用后密钥随之销毁
 *
 * 同时提供开关：用户可以在设置里关掉「自动续期」，
 * 关闭后立即销毁已保存的凭据，改为过期时提示重新登录。
 *
 * 诚实说明：这不防内存 dump，运行期明文仍在内存里短暂存在。
 */
internal class CredentialVault(private val context: Context) {

    private val store = SecureStore(context)
    private val prefs = context.getSharedPreferences("xiqueer_autologin", Context.MODE_PRIVATE)

    /** 用户是否允许保存凭据用于自动续期，默认开启 */
    fun autoRenewEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun setAutoRenewEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) clear()
    }

    /** 保存一组可用于重登的凭据 */
    fun save(schoolId: String, loginId: String, password: String, serviceUrl: String?) {
        if (!autoRenewEnabled()) return
        val payload = JSONObject().apply {
            put("schoolId", schoolId)
            put("loginId", loginId)
            put("password", password)
            put("serviceUrl", serviceUrl ?: "")
            put("savedAt", System.currentTimeMillis())
        }.toString()
        store.put(VAULT_KEY, payload)
    }

    /** 取出凭据，失败（含密钥损坏）返回 null */
    fun load(): SavedCredential? {
        if (!autoRenewEnabled()) return null
        val raw = store.get(VAULT_KEY) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val schoolId = o.optString("schoolId")
            val loginId = o.optString("loginId")
            val password = o.optString("password")
            if (schoolId.isBlank() || loginId.isBlank() || password.isBlank()) {
                null
            } else {
                SavedCredential(
                    schoolId = schoolId,
                    loginId = loginId,
                    password = password,
                    serviceUrl = o.optString("serviceUrl").takeIf { it.isNotBlank() }
                )
            }
        }.getOrNull()
    }

    fun hasCredential(): Boolean = load() != null

    fun clear() {
        store.remove(VAULT_KEY)
    }

    data class SavedCredential(
        val schoolId: String,
        val loginId: String,
        val password: String,
        val serviceUrl: String?
    )

    private companion object {
        const val VAULT_KEY = "vault:autologin"
        const val KEY_ENABLED = "auto_renew_enabled"
    }
}
