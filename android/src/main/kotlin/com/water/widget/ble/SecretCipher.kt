package com.water.widget.ble

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 字符串加解密的抽象。
 *
 * 独立成接口的原因：Android Keystore 在 JVM 单测里不存在，
 * 而「存进去再读出来还是原文」这个契约必须能被测到。
 */
interface SecretCipher {
    /** 加密为可安全落盘的 ASCII 文本。 */
    fun encrypt(plain: String): String

    /** 解密；无法解密（换机、密钥被清、旧明文）时返回 null，由调用方决定降级策略。 */
    fun decrypt(stored: String): String?
}

/** 测试用：只认自己的前缀，其余一律当作「解不开」，与真实 cipher 行为一致。 */
class PlainTextCipher : SecretCipher {
    override fun encrypt(plain: String): String = PREFIX + plain

    override fun decrypt(stored: String): String? =
        if (stored.startsWith(PREFIX)) stored.removePrefix(PREFIX) else null

    companion object {
        /** 标记前缀，让存储层能区分「加密过的」与「历史明文」。 */
        const val PREFIX = "plain:"
    }
}

/**
 * 用 Android Keystore 里的 AES-256-GCM 密钥加密。
 *
 * 取舍：
 *  - 密钥不落盘、不出 TEE —— 比 `EncryptedSharedPreferences` 少一个依赖，
 *    也不依赖该库在旧版本上的已知问题。
 *  - 每次加密用新 IV，IV 前置在密文里；GCM 自带完整性校验，被改过的数据解不出来。
 *  - 解密失败返回 null（不是抛异常）：换机恢复、Keystore 被系统清空都会走到这里，
 *    调用方应把它当作「数据不可用」而不是崩溃。
 */
class KeystoreSecretCipher(
    private val alias: String = DEFAULT_ALIAS
) : SecretCipher {

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + body.size)
        packed[0] = iv.size.toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(body, 0, packed, 1 + iv.size, body.size)
        return PREFIX + Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    override fun decrypt(stored: String): String? = runCatching {
        if (!stored.startsWith(PREFIX)) return null
        val packed = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
        if (packed.size <= 1) return null
        val ivSize = packed[0].toInt()
        if (ivSize <= 0 || packed.size <= 1 + ivSize) return null
        val iv = packed.copyOfRange(1, 1 + ivSize)
        val body = packed.copyOfRange(1 + ivSize, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(body), Charsets.UTF_8)
    }.getOrNull()

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128

        /** 密文前缀，用来和明文老数据区分。 */
        const val PREFIX = "enc1:"
        const val DEFAULT_ALIAS = "dorm_door_binding_key"
    }
}
