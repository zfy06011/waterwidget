package com.water.widget.campus

import com.water.widget.ble.DoorBindingStorage
import com.water.widget.ble.DoorBindingStore
import com.water.widget.ble.DoorLockBinding

/**
 * 官方门禁的一次完整登录：发码 → 登录 → 取身份 → 取门锁 → 落库。
 *
 * ## 为什么要有这一层
 *
 * [OfficialCampusClient] 只管四步 HTTP，[CampusLockMapper] 只管字段映射。
 * UI 需要一个「点一下走完，只关心结果」的入口，否则每个调用方都要自己串四步、
 * 自己决定哪一步失败该提示什么。这里就是那个入口。
 *
 * ## 落库策略
 *
 * 复用 [DoorBindingStorage]（与「从日志导入」是同一张表），所以：
 *  - 官方链路拿到的锁可以直接被首页开关、磁贴使用，不需要额外转换；
 *  - 已经导入手动绑定的用户，官方链路只会补充/更新同 identity 的记录，不会清掉其它锁。
 *
 * `currentIdentity` 会切到本次登录拿到的清单上：旧选择若不在新清单里就改选第一把，
 * 否则保持（同一把锁重复登录不会让选择跳动）。
 */
class OfficialCampusLogin(
    private val client: OfficialCampusClient,
    private val storage: DoorBindingStorage
) {

    /** 一次登录的完整结果。 */
    sealed class Outcome {
        /** 登录成功并至少落库一把锁。 */
        data class Success(
            val identity: CampusIdentity,
            val bindings: List<DoorLockBinding>,
            /** 字段不合格被跳过的锁及原因；非空时界面应提示「部分门锁不可用」。 */
            val rejections: List<String>,
            /** 之前的本地绑定读不出来（密钥丢失等），本次已用新数据替换。 */
            val replacedUnreadable: Boolean = false
        ) : Outcome()

        /** 拿到了 sessionId，等用户输码。 */
        data class SmsSent(val challenge: SmsChallenge, val message: String) : Outcome()

        /** 登录成功但没有可用的门锁。 */
        data class NoLocks(val identity: CampusIdentity, val message: String) : Outcome()

        data class Failed(val failure: CampusFailure, val message: String) : Outcome()
    }

    // -----------------------------------------------------------------
    // 第一步：发码
    // -----------------------------------------------------------------

    fun sendSmsCode(mobile: String): Outcome =
        when (val result = client.sendSmsCode(mobile)) {
            is CampusResult.Err -> Outcome.Failed(result.failure, result.message)
            is CampusResult.Ok -> Outcome.SmsSent(
                challenge = result.value,
                message = "验证码已发送到 ${maskPhone(result.value.mobile)}"
            )
        }

    // -----------------------------------------------------------------
    // 第二~四步：登录并落库
    // -----------------------------------------------------------------

    /**
     * 用短信验证码完成登录，并把名下门锁写进本地绑定表。
     *
     * 四步里任何一步失败都会立刻返回，不继续往下走 ——
     * 避免拿半截状态去写库（比如有 token 但没有 identity）。
     */
    fun login(challenge: SmsChallenge, code: String): Outcome {
        val token = when (val result = client.loginBySms(challenge, code)) {
            is CampusResult.Err -> return Outcome.Failed(result.failure, result.message)
            is CampusResult.Ok -> result.value
        }

        val identity = when (val result = client.currentUser(token)) {
            is CampusResult.Err -> return Outcome.Failed(result.failure, result.message)
            is CampusResult.Ok -> result.value
        }

        val locks = when (val result = client.locks(token, identity)) {
            is CampusResult.Err -> return Outcome.NoLocks(identity, result.message)
            is CampusResult.Ok -> result.value
        }

        val (bindings, rejections) = CampusLockMapper.mapAll(locks)
        if (bindings.isEmpty()) {
            return Outcome.NoLocks(
                identity,
                rejections.firstOrNull() ?: "名下没有可用于蓝牙开锁的门锁"
            )
        }

        // 先记下「旧数据是否读不出来」，再写 —— 写完这个状态就没了。
        val replacedUnreadable = (storage as? DoorBindingStore)?.isUnreadable() == true

        bindings.forEach { storage.write(it) }
        // 登录成功意味着「这次登录的账号就是当前要用的账号」，所以必须把选择切到新清单上。
        //
        // 早期版本只在 currentIdentity 为空时才设置，导致换宿舍/换账号后：
        // 界面显示「已绑定 B」，但首页、前台服务、磁贴仍按旧的 A 去开 —— 门当然打不开。
        // 现在只要旧选择不在新清单里就改选第一把；仍在清单里则保持不变（同一把锁多次登录不跳动）。
        val current = storage.currentIdentity()
        val keepExisting = current.isNotBlank() &&
            bindings.any { it.identity.equals(current, ignoreCase = true) }
        if (!keepExisting) {
            storage.setCurrent(bindings.first().identity)
        }

        return Outcome.Success(
            identity = identity,
            bindings = bindings,
            rejections = rejections,
            replacedUnreadable = replacedUnreadable
        )
    }

    /** 手机号脱敏，只留前 3 后 4。 */
    private fun maskPhone(mobile: String): String =
        if (mobile.length < 8) mobile else "${mobile.take(3)}****${mobile.takeLast(4)}"
}
