package com.water.widget.plugin.xiqueer.api

import com.water.widget.plugin.xiqueer.model.AttendanceRecord
import com.water.widget.plugin.xiqueer.model.CheckinState
import com.water.widget.plugin.xiqueer.model.CheckinSubmitResult
import org.json.JSONObject

/**
 * 签到相关的响应解析。
 *
 * 独立成对象而不是塞进 ApiImpl，是为了能脱离 Android 环境单测
 * （`org.json` 在单元测试里可用，`Context` 不行）。
 *
 * 真实响应样本（2026-12-01 实测）：
 *
 * ```json
 * {"msg":"老师还未发起签到","jssj":"","qdfs":"","jsjwd":"",
 *  "qdsc":"","state":"-1","qdssm":"","qdewm":""}
 * ```
 */
internal object CheckinParsers {

    /**
     * 解析状态查询响应。
     *
     * 服务端有时把业务字段包在 `result` 里，有时直接放顶层。
     * **必须先找到真正带 `state` 的那一层**，不能盲目优先 `result`：
     *
     * ```
     * {"state":"1", "result":{}}      ← 盲取 result 会得到空对象 → 误判「未发起」
     * {}                              ← 应当报解析错误，而不是伪造一个「未发起」
     * ```
     *
     * 因此：内层有 state 用内层，否则用顶层；两层都没有 state 时返回 null，
     * 由调用方转成 PARSE_ERROR。把「字段缺失」伪装成「老师未发起」
     * 会让上层永远等不到签到，且没有任何错误可查。
     */
    fun parseState(text: String): CheckinState? {
        val o = objOf(text) ?: return null
        val inner = o.optJSONObject("result")
        val b = when {
            inner != null && inner.has("state") -> inner
            o.has("state") -> o
            inner != null && inner.length() > 0 -> inner
            else -> return null
        }
        return CheckinState(
            code = b.optString("state"),
            qdfs = b.optString("qdfs"),
            teacherPoint = b.optString("jsjwd"),
            gesture = b.optString("qdssm"),
            qrCode = b.optString("qdewm"),
            attendanceCode = b.optString("qdztdm"),
            startTime = b.optString("kssj"),
            endTime = b.optString("jssj"),
            duration = b.optString("qdsc"),
            message = b.optString("msg"),
        )
    }

    /**
     * 解析考勤记录。
     *
     * 响应形如 `{"result":{"skqd":[{rq,jc,qdztdm,qdztmc,...}]}}`，
     * 但有两种变体必须覆盖：
     *
     * ```
     * {"data":[...]}                 ← 不包 result
     * {"result":{},"data":[...]}     ← result 是空对象，数组在顶层
     * ```
     *
     * 之前的实现只在内层找 `skqd`/`data`，内层为空就直接返回空列表，
     * 把顶层真实存在的记录漏掉。
     */
    fun parseAttendance(text: String): List<AttendanceRecord> {
        val o = objOf(text) ?: return emptyList()
        val inner = o.optJSONObject("result")
        val arr = inner?.optJSONArray("skqd")
            ?: inner?.optJSONArray("data")
            ?: o.optJSONArray("skqd")
            ?: o.optJSONArray("data")
            ?: return emptyList()
        val out = ArrayList<AttendanceRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val code = e.optString("qdztdm")
            val label = e.optString("qdztmc").ifBlank {
                com.water.widget.plugin.xiqueer.model.SkqdProtocol
                    .attendanceLabel(code)
            }
            out.add(
                AttendanceRecord(
                    date = e.optString("rq"),
                    section = e.optString("jc"),
                    code = code,
                    label = label,
                )
            )
        }
        return out
    }

    /**
     * 解析提交结果。
     *
     * 判定规则（文档强调的重点）：
     *   - `flag == "1"` 只代表**受理**，不代表落库
     *   - 提示里含「已签到 / 无需重复」是**成功**证据，不是失败
     *
     * ⚠️ 关键词必须**排除否定前缀**。朴素 `contains("签到成功")` 会误判：
     *
     * ```
     * "未签到成功"                    → 含「签到成功」，但其实是失败
     * "签到失败，未检测到已签到记录"      → 含「已签到」，但其实是失败
     * ```
     *
     * 所以先判否定词（失败/未成功/异常/错误），命中即按失败处理；
     * 再判肯定词。否定的优先级必须高于肯定。
     */
    fun parseSubmit(text: String): CheckinSubmitResult {
        val o = objOf(text)
        if (o == null) {
            return CheckinSubmitResult(accepted = false, message = "响应无法解析")
        }
        val result = o.optJSONObject("result")
        val flag = when {
            result != null && result.has("flag") -> result.optString("flag")
            o.has("flag") -> o.optString("flag")
            else -> ""
        }
        val msg = result?.optString("msg").orEmpty()
            .ifBlank { o.optString("msg") }
            .ifBlank { o.optString("message") }

        // 否定优先：出现失败类措辞时，任何肯定词都不算数
        val negative = NEGATIVE_WORDS.any { msg.contains(it) }
        if (negative) {
            return CheckinSubmitResult(
                accepted = false,
                alreadySigned = false,
                flag = flag,
                message = msg,
            )
        }

        val accepted = flag == "1" || SUCCESS_WORDS.any { msg.contains(it) }
        val already = ALREADY_WORDS.any { msg.contains(it) }
        return CheckinSubmitResult(
            accepted = accepted,
            alreadySigned = already,
            flag = flag,
            message = msg,
        )
    }

    private val SUCCESS_WORDS = listOf("签到成功", "签到完成", "上报成功")
    private val ALREADY_WORDS = listOf("无需重复", "重复签到", "已签到", "已经签到")

    /** 出现这些措辞时一律按失败处理，即使同时含肯定词 */
    private val NEGATIVE_WORDS = listOf("失败", "未成功", "未签到", "异常", "错误", "不在范围")

    private fun objOf(text: String): JSONObject? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val end = t.lastIndexOf('}')
        val candidate = if (end >= 0) t.substring(0, end + 1) else t
        return runCatching { JSONObject(candidate) }.getOrNull()
    }
}
