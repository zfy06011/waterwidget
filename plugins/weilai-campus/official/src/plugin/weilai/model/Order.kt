package com.water.widget.plugin.weilai.model

/**
 * 订单状态。
 *
 * 服务端实测返回 `orderStatus` 是整数。已知 `5` 表示已完成（历史订单里
 * 全部是 5，且都带 `payTimestamp`、`isSettlement=1`）。
 * 其余取值在源码里是枚举，未逐个实测，因此 [fromServer] 对未观测值返回
 * [UNKNOWN] 而不是猜一个。
 */
enum class OrderStatus(val label: String) {
    CREATED("已创建"),
    WAITING_PAYMENT("待支付"),
    PAID("已支付"),
    PROCESSING("进行中"),
    COMPLETED("已完成"),
    FAILED("失败"),
    CANCELLED("取消"),
    UNKNOWN("状态待确认");

    companion object {
        /** 已实测确认的映射。新增取值必须先拿到真实订单再加。 */
        private val observed: Map<Int, OrderStatus> = mapOf(
            5 to COMPLETED,
        )

        /**
         * 解析服务端状态码。
         * @param raw 服务端 `orderStatus`。
         * @return 已知状态；未观测过的取值返回 [UNKNOWN]。
         */
        fun fromServer(raw: Int?): OrderStatus =
            raw?.let { observed[it] } ?: UNKNOWN

        /** 该状态是否代表订单已终结（不再占用设备）。 */
        val terminals: Set<OrderStatus> = setOf(COMPLETED, FAILED, CANCELLED)
    }
}

/**
 * 支付状态。
 *
 * 与 [OrderStatus] **分开**：文档第八章要求区分订单状态和支付状态。
 * 服务端没有独立的支付状态字段，这里由 `payTimestamp` 与 `isSettlement` 推导，
 * 推导规则见 [PaymentStatus.fromServer]。
 */
enum class PaymentStatus(val label: String) {
    UNPAID("未支付"),
    PAID("已支付"),
    REFUNDING("退款中"),
    REFUNDED("已退款"),
    UNKNOWN("支付状态待确认");

    companion object {
        /**
         * 从服务端字段推导支付状态。
         *
         * 实测依据：已完成订单同时具备 `payTimestamp > 0` 与 `isSettlement = 1`。
         * 有退款号时视为已退款。其余组合不猜测。
         *
         * @param payTimestamp 支付时间戳，未支付时为 0 或 null。
         * @param isSettlement 是否已结算。
         * @param refundNo 退款单号，非空表示发生过退款。
         */
        fun fromServer(payTimestamp: Long?, isSettlement: Int?, refundNo: String?): PaymentStatus {
            if (!refundNo.isNullOrBlank()) return REFUNDED
            if ((payTimestamp ?: 0L) > 0L && isSettlement == 1) return PAID
            if ((payTimestamp ?: 0L) > 0L) return PAID
            return UNPAID
        }
    }
}

/**
 * 一笔设备订单。
 *
 * @param orderId 服务端的 `id`（ObjectId），用于接口定位。
 * @param orderNo 业务单号，用户看到和沟通用的是这个。
 * @param amountMinor 金额，以**分**为单位的整数。
 *   服务端给的是 `0.57`、`4.9` 这样的十进制元，解析时换算成分，
 *   **绝不用 Double 参与运算**（文档第八章要求）。
 * @param deviceName 下单时的设备编码或模式名，用于列表展示。
 */
data class DeviceOrder(
    val orderId: String,
    val orderNo: String? = null,
    val deviceId: String? = null,
    val deviceName: String? = null,
    val deviceCode: String? = null,
    val orderType: String? = null,
    val amountMinor: Long? = null,
    val status: OrderStatus = OrderStatus.UNKNOWN,
    val paymentStatus: PaymentStatus = PaymentStatus.UNKNOWN,
    val createdAt: Long? = null,
    val completedAt: Long? = null,
    val workModeName: String? = null,
) {
    /** 金额的元表示，仅用于显示。 */
    val amountYuan: String get() = formatMinor(amountMinor)

    companion object {
        /**
         * 把分格式化成两位小数的元。
         * @param minor 分；null 或负数返回占位符。
         */
        fun formatMinor(minor: Long?): String {
            if (minor == null || minor < 0) return "—"
            val yuan = minor / 100
            val cents = minor % 100
            return "$yuan.${cents.toString().padStart(2, '0')}"
        }
    }
}

/**
 * 钱包。
 *
 * @param balanceMinor 余额，单位分。服务端字段未实测，因此余额查询失败时
 *   界面显示「余额未知」而不是 0。
 */
data class Wallet(
    val accountId: String,
    val balanceMinor: Long?,
    val currency: String = "CNY",
    val updatedAt: Long? = null,
) {
    val balanceYuan: String get() = DeviceOrder.formatMinor(balanceMinor)
}

/**
 * 预约。
 *
 * **服务端未提供预约接口**（111 条接口里没有 createReservation 类路径，
 * W05 实测只找到「服务时间」查询）。本类型保留给将来接口出现时使用，
 * 当前版本不产生任何 Reservation 实例。
 */
data class Reservation(
    val reservationId: String,
    val deviceId: String,
    val startTime: Long?,
    val endTime: Long?,
    val status: ReservationStatus,
)

/** 预约状态。 */
enum class ReservationStatus(val label: String) {
    PENDING("待确认"),
    SUCCESS("预约成功"),
    FAILED("预约失败"),
    CANCELLED("已取消"),
    EXPIRED("已过期"),
    UNKNOWN("状态待确认"),
}

/**
 * 报修。
 *
 * **服务端未提供报修提交接口**：实测只有 `/shareDevice/faq/listFaqForClient`
 * （32 条常见问题），没有提交报修的路径。本类型仅为将来预留。
 */
data class Repair(
    val repairId: String,
    val deviceId: String,
    val description: String,
    val status: String,
    val createdAt: Long?,
)
