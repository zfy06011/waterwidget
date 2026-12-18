package com.water.widget.plugin.weilai.model

/**
 * 一种可用的支付方式（W09 收银台）。
 *
 * ## 来源
 *
 * `POST /shareDevice/payCenter/listPaymentConfigForClient`
 * 返回 `List<SchoolPaymentConfigModel>`，字段来自反编译：
 * `payFn`、`name`、`icon`、`isMask`、`maskMsg`、`yktBalance`、
 * `sortNum`、`boldTag`、`payTypeCode`、`payService`、`payBussinessType`。
 *
 * ## payFn 是支付方式的唯一标识
 *
 * 下单时 `routingPay` 的 `payMode` 就是这里的 [payFn]。原 App 里
 * `pay()` 按 `payFn` 分发到不同支付实现，取值有：
 *
 * | payFn | 实现 | 本插件能否完成 |
 * |---|---|---|
 * | `payByBalance` | 余额扣款（纯接口） | ✅ 能 |
 * | `payByAliPay` | 拉起支付宝 App | ✅ 能（需装支付宝） |
 * | `payByAbc` / `lakalaPay-*` | H5 收银台 | ✅ 能（内置 WebView） |
 * | `payByWechat` / `payByAllinpayWechatMa` | 微信 SDK 调起 | ❌ 需微信 SDK |
 * | `payByUnionPay` | 云闪付 | ❌ 原 App 也提示暂不支持 |
 *
 * @param payFn 支付函数名，下单时作为 `payMode` 回传。
 * @param name 展示名，如「微信支付」「余额支付」。
 * @param icon 图标名（原 App 的本地资源名，本插件不解析）。
 * @param isMask 是否置灰不可选。
 * @param maskMsg 置灰原因。
 * @param yktBalance 一卡通余额文本（仅 payByYkt 有）。
 * @param sortNum 排序号。
 */
data class PaymentMethod(
    val payFn: String,
    val name: String,
    val icon: String?,
    val isMask: Boolean,
    val maskMsg: String?,
    val yktBalance: String?,
    val sortNum: Int,
) {
    /** 本插件能否完成这种支付。不能完成的要明确告诉用户，不能假装能。 */
    val supported: Boolean
        get() = when {
            isMask -> false
            payFn == PAY_BALANCE -> true
            payFn == PAY_ALIPAY -> true
            payFn == PAY_ABC -> true
            payFn.startsWith("lakalaPay") -> true
            payFn == PAY_WECHAT || payFn == PAY_ALLINPAY_WECHAT -> false
            payFn == PAY_UNIONPAY -> false
            else -> false
        }

    /** 不支持时给用户看的原因。 */
    val unsupportedReason: String?
        get() = when {
            isMask -> maskMsg ?: "该支付方式当前不可用"
            supported -> null
            payFn == PAY_WECHAT || payFn == PAY_ALLINPAY_WECHAT ->
                "微信支付需微信 SDK 与 App 签名绑定，插件内无法完成，请用支付宝或余额"
            payFn == PAY_UNIONPAY -> "云闪付暂不支持"
            else -> "插件暂不支持该支付方式"
        }

    companion object {
        const val PAY_BALANCE = "payByBalance"
        const val PAY_ALIPAY = "payByAliPay"
        const val PAY_ABC = "payByAbc"
        const val PAY_WECHAT = "payByWechat"
        const val PAY_ALLINPAY_WECHAT = "payByAllinpayWechatMa"
        const val PAY_UNIONPAY = "payByUnionPay"
    }
}

/**
 * 一笔订单的支付状态（来自 `getByOrderNo` 轮询）。
 *
 * ## 判定规则
 *
 * 照抄原 App `noCallBackFn` 的轮询逻辑：`orderStatus` 为 `0` 或 `12`
 * 时继续等待，其它非空值视为支付成功。这是**唯一可依据的实测证据**，
 * 因此这里不自己发明状态枚举，只保留原始数值 + 判定结果。
 *
 * @param orderStatus 服务端原始 `orderStatus`，null 表示没取到。
 * @param paid 是否判定为已支付。
 */
data class OrderPayState(
    val orderStatus: Int?,
    val paid: Boolean,
) {
    /** 是否还在等待（未支付且状态可继续轮询）。 */
    val pending: Boolean
        get() = !paid && (orderStatus == null || orderStatus == 0 || orderStatus == 12)

    /** 展示用描述。 */
    val label: String
        get() = when {
            paid -> "已支付"
            orderStatus == null -> "状态未知"
            orderStatus == 0 -> "待支付"
            orderStatus == 12 -> "已取消/已关闭"
            else -> "状态 $orderStatus"
        }

    companion object {
        /** 从原始状态判定。规则见类注释。 */
        fun fromServer(raw: Int?): OrderPayState =
            OrderPayState(
                orderStatus = raw,
                paid = raw != null && raw != 0 && raw != 12,
            )
    }
}

/**
 * 支付场景（`useScene`）。
 *
 * 原 App 用这个字段区分「这笔单是充值的还是设备的」，不同场景
 * 查不同的子对象、用不同的收银台。取值来自反编译：
 * 充值页跳转用 `charge`，设备订单跳转用 `paydevice`，优惠包用 `discountpackage`。
 */
object PayScene {
    const val CHARGE = "charge"
    const val DEVICE = "paydevice"
    const val DISCOUNT_PACKAGE = "discountpackage"
}
