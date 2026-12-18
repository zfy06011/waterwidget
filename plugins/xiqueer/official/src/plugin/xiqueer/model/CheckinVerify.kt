package com.water.widget.plugin.xiqueer.model

/**
 * 签到落库核验结果。
 *
 * **这是三层判定的最终结论**，也是唯一可以作为「签到成功」依据的东西。
 *
 * ```
 * ① 受理    flag=1 或提示含成功词     ← 只说明服务端收到了
 * ② 回查    考勤记录里有这一节        ← 说明落库了
 * ③ 落库    考勤码 == "00"           ← 才算真的签上
 * ```
 *
 * 官方客户端只看 ① 就弹「签到成功」，但实测存在「受理了却没落库」的情况。
 * 所以 [verified] 才是可信的。
 */
data class CheckinVerify(
    /** 真的签上了（考勤码为 00） */
    val verified: Boolean,
    /** 考勤码，未查到为空 */
    val code: String = "",
    /** 考勤码对应的中文 */
    val label: String = "",
    /** 人类可读的说明 */
    val detail: String = "",
    /** 第几次回查命中（1 表示第一次就查到了） */
    val tried: Int = 0,
    /**
     * 是否「未核实」。
     *
     * 区别于「失败」：落库有延迟，查不到不等于没签上。
     * 正确处理是稍后重试或换更近的位置再提交，**不是**报错给用户。
     */
    val unsure: Boolean = false,
) {
    companion object {
        fun unsure(detail: String, tried: Int = 0): CheckinVerify =
            CheckinVerify(
                verified = false,
                detail = detail,
                tried = tried,
                unsure = true,
            )
    }
}
