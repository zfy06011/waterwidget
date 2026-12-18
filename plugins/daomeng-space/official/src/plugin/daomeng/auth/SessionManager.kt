package com.water.widget.plugin.daomeng.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 加密存储的抽象。
 *
 * 抽成接口的目的：`SessionManager` 常驻 Android Keystore，在 JVM 单测里跑不起来。
 * 有了这层，测试可以用内存实现验证会话状态机，不需要 Robolectric。
 */
interface SecretStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
    fun remove(key: String)
    fun clear()
    fun update(values: Map<String, String?>) {
        values.forEach { (key, value) -> put(key, value) }
    }
}

/**
 * 敏感数据的本地加密存储。
 *
 * 用 Android Keystore 里的 AES-256-GCM 密钥加密，密文连同 IV 落到私有 SharedPreferences。
 * **密码永不落盘**（文档 9.2 明确要求），这里只存会话 token 与账号标识。
 *
 * 不用 `androidx.security:security-crypto`：该库已停止维护，自己 60 行足够且无依赖风险。
 */
class SecureStore(context: Context) : SecretStore {

    private val prefs = context.applicationContext
        .getSharedPreferences("daomeng_secure", Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        // load(null) 在 InputStream / LoadStoreParameter 两个重载间有歧义，必须写两参形式
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null, null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply {
            init(Cipher.ENCRYPT_MODE, secretKey())
        }
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val blob = cipher.iv + encrypted
        return Base64.encodeToString(blob, Base64.NO_WRAP)
    }

    override fun put(key: String, value: String?) = update(mapOf(key to value))

    override fun update(values: Map<String, String?>) {
        val editor = prefs.edit()
        values.forEach { (key, value) ->
            if (value == null) editor.remove(key) else editor.putString(key, encrypt(value))
        }
        editor.apply()
    }

    override fun get(key: String): String? {
        val encoded = prefs.getString(key, null) ?: return null
        return try {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            if (blob.size <= IV_LENGTH) return null
            val iv = blob.copyOfRange(0, IV_LENGTH)
            val body = blob.copyOfRange(IV_LENGTH, blob.size)
            val cipher = Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            }
            String(cipher.doFinal(body), Charsets.UTF_8)
        } catch (_: Exception) {
            // 密钥被系统清理（卸载重装/换机/生物识别变更）时无法解密，视为无会话
            null
        }
    }

    override fun remove(key: String) = prefs.edit().remove(key).apply()

    override fun clear() = prefs.edit().clear().apply()

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "daomeng_session_key"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}

/** 登录态。 */
enum class SessionState {
    /** 从未登录 */
    ABSENT,
    /** 有 token，但还没有拿服务端确认过 */
    UNVERIFIED,
    /** 服务端确认有效 */
    ACTIVE,
    /** 服务端明确拒绝（-1004 / -1005 / 401） */
    EXPIRED
}

/**
 * 会话管理（文档 9.1）。
 *
 * 多账号隔离要求（9.3）：所有业务数据必须绑定 `schoolId + userId`，
 * 因此这里把账号标识与会话一起持久化，并暴露 [accountKey] 供缓存分区。
 */
class SessionManager(private val store: SecretStore) {
    companion object {
        @Volatile private var shared: SessionManager? = null
        internal fun get(context: Context): SessionManager = shared ?: synchronized(this) {
            shared ?: SessionManager(SecureStore(context.applicationContext)).also { shared = it }
        }
        private const val KEY_TOKEN = "session_token"
        private const val KEY_SCHOOL = "current_school_id"
        private const val KEY_USER = "current_user_id"
        private const val KEY_WEB_TOKEN = "web_token"
        private const val KEY_WEB_OWNER = "web_token_owner"
        private const val KEY_JPUSH = "jpush_id"
    }

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedState: SessionState = SessionState.ABSENT

    init {
        cachedToken = store.get(KEY_TOKEN)
        cachedState = if (cachedToken == null) SessionState.ABSENT else SessionState.UNVERIFIED
    }

    fun currentToken(): String? = cachedToken

    @Synchronized
    fun appSession(): Pair<String, String>? {
        val token = cachedToken?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        val uid = userId()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        return uid to token
    }

    fun state(): SessionState = cachedState

    /**
     * 保存新 token，状态置为 UNVERIFIED，等待 checkToken 确认。
     *
     * 网页 token 与会话绑定 `uid` 一起存（[KEY_WEB_OWNER]）。**换账号时必须作废旧网页会话**，
     * 否则会把账号 A 的 `dmkj_web_token` 和账号 B 的 uid 组合着发出去 ——
     * 表现为看到上一个账号的数据，或服务端按他人身份返回。
     */
    fun adopt(token: String) {
        cachedToken = token
        cachedState = SessionState.UNVERIFIED
        store.put(KEY_TOKEN, token)
    }

    /**
     * 换账号：清掉与旧 uid 绑定的网页会话。
     *
     * 调用方在写入新 `userId` **之前**调用。同账号重新登录不必调 —— 那会白丢一个
     * 仍然有效的网页会话。
     */
    @Synchronized
    fun acceptLogin(token: String, uid: String) {
        require(token.isNotBlank() && uid.isNotBlank() && token != "null" && uid != "null")
        val updates = mutableMapOf<String, String?>(KEY_TOKEN to token, KEY_USER to uid)
        if (userId() != uid || store.get(KEY_WEB_OWNER) != uid) {
            updates[KEY_WEB_TOKEN] = null
            updates[KEY_WEB_OWNER] = null
        }
        store.update(updates)
        cachedToken = token
        cachedState = SessionState.ACTIVE
    }

    /** 连同归属标记一起清网页会话。 */
    @Synchronized
    fun removeWebToken() {
        store.update(mapOf(KEY_WEB_TOKEN to null, KEY_WEB_OWNER to null))
    }

    @Synchronized
    fun discardExpiredWebSession(expired: Pair<String, String>) {
        if (webSession() == expired) removeWebToken()
    }

    internal fun verifiedOwner(profile: org.json.JSONObject): String? {
        if (profile.optString("code") != "100") return null
        val person = profile.optJSONObject("result") ?: return null
        val ids = listOf("userId", "userid", "uid", "id").mapNotNull {
            person.optString(it).trim().takeUnless { value -> value.isBlank() || value == "null" }
        }.distinct()
        return ids.singleOrNull()
    }

    @Synchronized
    fun acceptActivitySession(expected: Pair<String,String>, profile: org.json.JSONObject, token: String) {
        require(token.length in 1..4096 && token !in setOf("dummy", "null") &&
            token.all { it.isLetterOrDigit() || it in "-_." }) { "服务未返回有效会话" }
        check(appSession() == expected && verifiedOwner(profile) == expected.first) {
            "授权账号与当前登录账号不一致，请重新确认"
        }
        setWebToken(token, expected.first)
    }

    fun markActive() {
        if (cachedToken != null) cachedState = SessionState.ACTIVE
    }

    /** 服务端明确拒绝时调用。只清 token，不清用户主动选择的学校。 */
    fun markExpired() {
        cachedState = SessionState.EXPIRED
        cachedToken = null
        store.remove(KEY_TOKEN)
    }

    /** 完整登出：连账号标识一起清。 */
    @Synchronized
    fun clearAll() {
        cachedState = SessionState.ABSENT
        cachedToken = null
        store.clear()
    }

    fun schoolId(): String? = store.get(KEY_SCHOOL)

    fun setSchoolId(id: String?) = store.put(KEY_SCHOOL, id)

    fun userId(): String? = store.get(KEY_USER)

    fun setUserId(id: String?) = store.put(KEY_USER, id)

    /**
     * 推送 id（`jPushId`）。
     *
     * 网关把它当成"真实客户端"的证据之一：缺它时 `signup/…` 系列一律回
     * `11002 参数错误`（见 PROTOCOL 6.26 的参数矩阵）。没有真机推送 id 时
     * 用一个稳定的本地值即可 —— 实测同一个值反复使用没有问题。
     */
    fun jPushId(): String? = store.get(KEY_JPUSH)

    fun setJPushId(id: String?) = store.put(KEY_JPUSH, id)

    /** 取 jPushId，没有就生成一个稳定值并记住。 */
    @Synchronized
    fun ensureJPushId(): String {
        store.get(KEY_JPUSH)?.takeIf { it.isNotBlank() }?.let { return it }
        val generated = java.util.UUID.randomUUID().toString().replace("-", "")
        store.put(KEY_JPUSH, generated)
        return generated
    }

    /**
     * 网页 token（`dmkj_web_token`）。
     *
     * 与 App 的会话 token **分开存**，因为两者互不相通（实测：App token 打 Web
     * 会得到 `90000019 登录失效，请重新刷新扫码`）。仅保存经服务端确认归属的网页会话。
     */
    @Synchronized
    fun webSession(): Pair<String, String>? {
        val uid = userId()?.takeIf { it.isNotBlank() } ?: return null
        if (cachedToken.isNullOrBlank() || store.get(KEY_WEB_OWNER) != uid) return null
        val token = store.get(KEY_WEB_TOKEN)?.takeIf { it.isNotBlank() } ?: return null
        return uid to token
    }

    fun webToken(): String? = webSession()?.second

    /**
     * 保存网页会话，并记录它属于哪个 uid。
     *
     * 归属标记用于判断网页会话在重新登录后能否使用，
     * 所以必须和 token 一起写，不能只写 token。
     */
    @Synchronized
    fun setWebToken(token: String?, expectedUid: String? = userId()) {
        if (token == null) {
            removeWebToken()
            return
        }
        check(!expectedUid.isNullOrBlank() && expectedUid == userId() && !cachedToken.isNullOrBlank()) {
            "账号已切换，请重新核验网页会话"
        }
        store.update(mapOf(KEY_WEB_TOKEN to token, KEY_WEB_OWNER to expectedUid))
    }

    /**
     * 缓存分区键。切换账号/学校后必须变，否则会把 A 的数据显示给 B。
     */
    fun accountKey(): String = "${schoolId().orEmpty()}::${userId().orEmpty()}"

    @Synchronized
    fun activeAccountKey(): String? {
        val uid = appSession()?.first ?: return null
        return "${schoolId().orEmpty()}::$uid"
    }
}
