package com.water.widget.plugin.weilai.auth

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
 * 会话 token 的加密存储。
 *
 * ## 为什么不能明文放 SharedPreferences
 *
 * token 等同于账号密码：拿到它就能查订单、下单、扣费。明文躺在
 * `/data/data/.../shared_prefs` 里，root 设备或备份提取都能直接读走。
 *
 * ## 实现
 *
 * 用 Android Keystore 生成一把不可导出的 AES-256-GCM 密钥，密钥永远不离开
 * Keystore；磁盘上只存密文与 IV。即使把 prefs 文件整个拷走，没有这台设备
 * 的 Keystore 也解不开。
 *
 * 读取和保存串行执行，避免并发读取拿到来自两次登录的密文和 IV。
 * Keystore 暂时不可用时保留加密记录，允许后续恢复。
 */
class SessionStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 读取会话。
     * @return 会话；未登录或密文损坏时返回 null。
     */
    fun read(): Session? = synchronized(lock) {
        val cipherText = prefs.getString(KEY_TOKEN, null) ?: return null
        val ivText = prefs.getString(KEY_IV, null) ?: return null
        val token = decrypt(cipherText, ivText)?.takeIf { it.isNotBlank() } ?: return null
        Session(
            token = token,
            phone = prefs.getString(KEY_PHONE, null).orEmpty(),
            schoolId = prefs.getString(KEY_SCHOOL, null).orEmpty(),
            expireTime = prefs.getString(KEY_EXPIRE, null).orEmpty(),
            savedAt = prefs.getLong(KEY_SAVED_AT, 0L),
        )
    }

    /**
     * 保存会话。写入前先确认真实写成功，避免"看起来登录了"但磁盘没落。
     * @return 是否写入成功。
     */
    fun write(session: Session): Boolean = synchronized(lock) {
        val sealed = encrypt(session.token) ?: return false
        prefs.edit()
            .putString(KEY_TOKEN, sealed.first)
            .putString(KEY_IV, sealed.second)
            .putString(KEY_PHONE, session.phone)
            .putString(KEY_SCHOOL, session.schoolId)
            .putString(KEY_EXPIRE, session.expireTime)
            .putLong(KEY_SAVED_AT, session.savedAt)
            .commit()
    }

    /** 退出登录：清掉全部会话字段。 */
    fun clear() {
        synchronized(lock) {
            prefs.edit()
                .remove(KEY_TOKEN)
                .remove(KEY_IV)
                .remove(KEY_PHONE)
                .remove(KEY_SCHOOL)
                .remove(KEY_EXPIRE)
                .remove(KEY_SAVED_AT)
                .commit()
        }
    }

    /** 当前是否有可用会话。 */
    fun hasSession(): Boolean = read() != null

    private fun encrypt(plain: String): Pair<String, String>? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val bytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(bytes, Base64.NO_WRAP) to
            Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(cipherText: String, ivText: String): String? = runCatching {
        val iv = Base64.decode(ivText, Base64.NO_WRAP)
        val bytes = Base64.decode(cipherText, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(bytes), Charsets.UTF_8)
    }.getOrNull()

    /** 取（或首次生成）Keystore 里的密钥。密钥不可导出。 */
    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        val lock = Any()
        const val PREFS = "weilai_session"
        const val KEY_TOKEN = "token"
        const val KEY_IV = "iv"
        const val KEY_PHONE = "phone"
        const val KEY_SCHOOL = "school_id"
        const val KEY_EXPIRE = "expire_time"
        const val KEY_SAVED_AT = "saved_at"
        const val KEY_ALIAS = "weilai_session_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}

/**
 * 一次登录会话。
 *
 * @param token 服务端返回的 `token` 字段（不是 `access_token`）。
 * @param expireTime 服务端返回的 `tokenExpireTime` 原文，如 `2026-12-08 20:37:25`。
 */
data class Session(
    val token: String,
    val phone: String,
    val schoolId: String,
    val expireTime: String,
    val savedAt: Long,
)
