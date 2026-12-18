package com.water.widget.plugin.xiqueer.model

/**
 * 上课签到（`action=oriSkqd`）。
 *
 * 协议来源：社区项目 kingosoft-api-notes 的 `docs/03-checkin.md` 与
 * `kingosoft/checkin.py`，并已用真实账号验证字段结构一致：
 *
 *     {"msg":"老师还未发起签到","jssj":"","qdfs":"","jsjwd":"",
 *      "qdsc":"","state":"-1","qdssm":"","qdewm":""}
 *
 * 三个必须知道的坑（都来自文档实测，不是猜测）：
 *
 * 1. **`qdjc` 必须是区间串**（"3-4"）。传单节数字 "3" 会一直返回
 *    「老师还未发起签到」—— 表现为"没发起"而不是报错，很容易排查成死路。
 *    课表里的 `jcxx` 字段本身就是区间串，原样透传即可。
 *
 * 2. **`flag=1` / 成功提示 ≠ 已落库**。提交后必须回查考勤记录，
 *    以 `qdztdm == "00"` 才算真的签上。落库有延迟（观察到几十秒量级）。
 *
 * 3. **「你已签到，无需重复」是成功证据**，不是失败。
 */
object SkqdProtocol {

    /** 状态码 → 中文。注意有负值。 */
    private val STATE_LABEL = mapOf(
        "1" to "签到中",
        "-1" to "未发起",
        "0" to "未发起",
        "" to "未发起",
        "-4" to "已结束",
        "-2" to "已结束",
    )

    /** 考勤状态码（服务端通常同时下发中文，取不到时用这张表兜底） */
    private val QDZT_LABEL = mapOf(
        "00" to "正常",
        "01" to "缺勤",
        "02" to "迟到",
        "03" to "事假",
        "04" to "早退",
        "05" to "病假",
        "06" to "公假",
    )

    /** 签到方式 */
    private val QDFS_LABEL = mapOf(
        "1" to "定位",
        "2" to "手势",
        "3" to "二维码",
    )

    fun stateLabel(code: String): String = STATE_LABEL[code] ?: code.ifBlank { "未知" }

    fun attendanceLabel(code: String): String = QDZT_LABEL[code] ?: code.ifBlank { "未知" }

    fun methodLabel(qdfs: String): String = QDFS_LABEL[qdfs] ?: "未发起"
}

/**
 * 一次签到查询的结果。
 *
 * `state == "1"` 才表示可以进行提交；其余状态都不能提交：
 *   - `-1` 未发起 → 老师还没点
 *   - `-4` / `-2` 已结束 → 窗口关了
 */
data class CheckinState(
    val code: String = "",
    /** 签到方式：""/"0" 未发起，"1" 定位，"2" 手势，"3" 二维码 */
    val qdfs: String = "",
    /** 教师基准点 "lng,lat"，可能为空（老师定位失败时会照样发起） */
    val teacherPoint: String = "",
    /** 手势图案原文，手势签到时需原样回传 */
    val gesture: String = "",
    /** 二维码码值 */
    val qrCode: String = "",
    /** 本人考勤状态码，"00" 为正常 */
    val attendanceCode: String = "",
    val startTime: String = "",
    val endTime: String = "",
    /** 签到时长（服务端给的单位未知，原样保留） */
    val duration: String = "",
    val message: String = "",
) {
    /** 只有「签到中」才能提交 */
    val canSubmit: Boolean get() = code == "1"

    /** 窗口已关闭 */
    val closed: Boolean get() = code == "-4" || code == "-2"

    /** 本人已签（考勤码 00） */
    val signed: Boolean get() = attendanceCode == "00"

    val label: String get() = SkqdProtocol.stateLabel(code)

    /** 签到方式：location / gesture / qrcode / none */
    val method: String
        get() = when (qdfs) {
            "1" -> "location"
            "2" -> "gesture"
            "3" -> "qrcode"
            else -> "none"
        }
}

/** 一条考勤记录（`step=stu_home`） */
data class AttendanceRecord(
    val date: String,
    val section: String,
    val code: String,
    val label: String,
) {
    val isNormal: Boolean get() = code == "00"
}
