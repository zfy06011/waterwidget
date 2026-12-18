package com.water.widget.plugin.xiqueer.model

/**
 * 提交签到的结果。
 *
 * ⚠️ 这个对象**只反映服务端受理情况**，不是落库结论。
 *
 * 真实语义（社区文档实测 + 设计约定）：
 *   - `accepted = true` 只说明请求被受理
 *   - `alreadySigned = true` 是**成功证据**（「你已签到，无需重复」）
 *   - 真正的结论必须调 `getAttendance` 回查，以 `code == "00"` 为准
 *
 * 所以 UI 上不能凭 [accepted] 直接显示「签到成功」，
 * 必须再走一次 [com.water.widget.plugin.xiqueer.api.XiqueerApi.getAttendance]。
 */
data class CheckinSubmitResult(
    val accepted: Boolean = false,
    /** 服务端提示「已签到 / 无需重复」——按成功处理，不是失败 */
    val alreadySigned: Boolean = false,
    val flag: String = "",
    val message: String = "",
) {
    /** 是否算「这次提交有意义」：受理或已签，都说明不用再提交 */
    val done: Boolean get() = accepted || alreadySigned
}
