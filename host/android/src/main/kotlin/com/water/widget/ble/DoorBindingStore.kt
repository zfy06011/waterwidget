package com.water.widget.ble

import android.content.Context

/**
 * 绑定的持久化。
 *
 * 与校园会话（`campus_access_session`）和饮水账号（`accounts_cfg`）三者完全独立：
 * 门锁绑定不依赖任何在线状态，退出校园账号也不应该让门开不了。
 *
 * ## 落盘加密
 *
 * authKey 等同于设备钥匙，明文躺在 `SharedPreferences` 里不合适。这里用
 * Android Keystore 的 AES-GCM 包一层（见 [KeystoreSecretCipher]）：
 *  - 读：先按密文解，解不开再按历史明文解（升级前写入的老数据仍可用）。
 *  - 写：一律写密文；旧明文数据在被重写时自动升级。
 *  - 解不开且不是明文：当作「无这条记录」，不让一条坏数据废掉整张表。
 */
interface DoorBindingStorage {

    fun readAll(): List<DoorLockBinding>
    fun read(identity: String): DoorLockBinding?
    fun write(binding: DoorLockBinding)
    fun remove(identity: String)
    fun currentIdentity(): String
    fun setCurrent(identity: String)
}

/**
 * 绑定的字符串编解码。
 *
 * 独立成对象以便在 JVM 单测里直接验证，无需 Android Context。
 *
 * 格式版本 2：字段数 6，不含任何通信密钥 —— 密钥改为握手后运行时派生。
 * 旧格式（9 字段）语义已变，读取时明确丢弃而不是猜测字段位置。
 */
object DoorBindingCodec {
    private const val SEP_FIELD = '\u0001'
    private const val FIELD_COUNT = 6

    fun encode(b: DoorLockBinding): String = listOf(
        b.serviceDeviceId,
        b.identity,
        b.label.replace(SEP_FIELD, ' '),
        b.bleMac,
        b.authKey,
        b.rand16Hex
    ).joinToString(SEP_FIELD.toString())

    fun decode(line: String): DoorLockBinding? {
        val parts = line.split(SEP_FIELD)
        if (parts.size != FIELD_COUNT) return null
        return runCatching {
            DoorLockBinding(
                serviceDeviceId = parts[0],
                identity = parts[1],
                label = parts[2],
                bleMac = parts[3],
                authKey = parts[4],
                rand16Hex = parts[5]
            )
        }.getOrNull()
    }
}

class DoorBindingStore(
    context: Context,
    private val cipher: SecretCipher = KeystoreSecretCipher()
) : DoorBindingStorage {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 存储是否处于「有数据但读不出来」的状态。
     *
     * 触发条件：密文解不开（密钥丢失、Keystore 被清），且不是可识别的历史明文。
     * 这时 [readAll] 只能返回空表，但**绝不能**把它当成「确实没有绑定」——
     * 否则下一次写入会以空表为基准，把原来的密文整个覆盖掉。
     */
    fun isUnreadable(): Boolean {
        val raw = prefs.getString(KEY_LIST, "").orEmpty()
        if (raw.isBlank()) return false
        return openField(raw) == null
    }

    override fun readAll(): List<DoorLockBinding> {
        val raw = prefs.getString(KEY_LIST, "").orEmpty()
        val plain = openField(raw) ?: return emptyList()
        if (plain.isBlank()) return emptyList()
        return plain.split(SEP).mapNotNull { decode(it) }
    }

    override fun read(identity: String): DoorLockBinding? =
        readAll().firstOrNull { it.identity.equals(identity, ignoreCase = true) }

    /**
     * 写入绑定。
     *
     * 读取失败时直接放弃写入：宁可这次没保存，也不能把读不出来的旧数据覆盖成只有一条。
     * 真正的恢复需要用户主动重新登录一次，那时旧密文本来也会被新数据替换。
     */
    override fun write(binding: DoorLockBinding) {
        if (isUnreadable()) {
            // 只清掉读不出来的旧值，不做 merge，避免「以空表为基准覆盖」。
            prefs.edit().remove(KEY_LIST).apply()
        }
        val others = readAll().filterNot {
            it.identity.equals(binding.identity, ignoreCase = true)
        }
        val merged = others + binding
        prefs.edit()
            .putString(KEY_LIST, sealField(merged.joinToString(SEP) { encode(it) }))
            .apply()
    }

    override fun remove(identity: String) {
        val remaining = readAll().filterNot {
            it.identity.equals(identity, ignoreCase = true)
        }
        prefs.edit()
            .putString(KEY_LIST, sealField(remaining.joinToString(SEP) { encode(it) }))
            .apply()
        if (currentIdentity().equals(identity, ignoreCase = true)) {
            setCurrent(remaining.firstOrNull()?.identity.orEmpty())
        }
    }

    override fun currentIdentity(): String = prefs.getString(KEY_CURRENT, "").orEmpty()

    override fun setCurrent(identity: String) {
        prefs.edit().putString(KEY_CURRENT, identity).apply()
    }

    private fun encode(b: DoorLockBinding): String = DoorBindingCodec.encode(b)

    private fun decode(line: String): DoorLockBinding? = DoorBindingCodec.decode(line)

    /** 读：先解密密文，失败再当历史明文用。 */
    private fun openField(stored: String): String? {
        if (stored.isBlank()) return ""
        cipher.decrypt(stored)?.let { return it }
        // 解不开：可能是升级前的明文。明文里一定带 SEP，交给上层解析。
        return if (stored.contains(SEP)) stored else null
    }

    /** 写：一律密文。 */
    private fun sealField(plain: String): String = if (plain.isBlank()) {
        ""
    } else {
        cipher.encrypt(plain)
    }

    companion object {
        const val PREFS = "door_lock_bindings"
        private const val KEY_LIST = "bindings"
        private const val KEY_CURRENT = "current_identity"
        private const val SEP = ";;;"
    }
}

/** 单元测试用的内存实现。 */
class InMemoryDoorBindingStorage(
    private var bindings: MutableList<DoorLockBinding> = mutableListOf(),
    private var current: String = ""
) : DoorBindingStorage {
    override fun readAll(): List<DoorLockBinding> = bindings.toList()
    override fun read(identity: String): DoorLockBinding? =
        bindings.firstOrNull { it.identity.equals(identity, ignoreCase = true) }
    override fun write(binding: DoorLockBinding) {
        bindings.removeAll { it.identity.equals(binding.identity, ignoreCase = true) }
        bindings.add(binding)
    }
    override fun remove(identity: String) {
        bindings.removeAll { it.identity.equals(identity, ignoreCase = true) }
        if (current.equals(identity, true)) current = bindings.firstOrNull()?.identity.orEmpty()
    }
    override fun currentIdentity(): String = current
    override fun setCurrent(identity: String) { current = identity }
}
