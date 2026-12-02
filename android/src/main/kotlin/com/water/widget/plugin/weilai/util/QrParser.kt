package com.water.widget.plugin.weilai.util

/**
 * 设备二维码解析。
 *
 * ## 安全前提
 *
 * 二维码内容是**不可信输入**。文档第三章明确要求：不能直接把内容当指令执行，
 * 必须校验格式、限制协议、检查设备编号合法性、避免任意 URL 跳转。
 *
 * 因此本解析器只做一件事：从文本里**提取设备编码**，其余一律丢弃。
 * 它不解析、不跟随、不打开任何 URL；调用方拿到 [ParsedCode.DeviceCode]
 * 之后必须再去服务端 `getByDeviceCode` 核实设备真实存在。
 *
 * ## 已知的二维码形态
 *
 * 实测样本里设备编码是 `WLX10015`、`CF003649`、`XY012007` 这类
 * **大写字母 + 数字**的组合，长度 3–24。二维码本身可能直接是编码，
 * 也可能是一个带参数的链接（原 App 的码由服务端生成，形态未逐一取样）。
 *
 * 对链接形态的处理策略：只从 query 里找已知参数名，**不信任**路径段，
 * 因为路径可能被伪造成任意内容。
 */
object QrParser {

    /** 设备编码允许的字符与长度。只接受大写字母与数字。 */
    private val PLAIN_CODE = Regex("^[A-Z0-9]{3,24}$")

    /** 可能是设备编码的 query 参数名，按优先级排列。 */
    private val CODE_PARAMS = listOf("deviceCode", "code", "machineCode", "deviceNo", "no")

    /** 允许出现在二维码里、但**不会被跟随**的协议。 */
    private val SAFE_SCHEMES = listOf("https://", "http://")

    /** 解析结果。 */
    sealed interface ParsedCode {
        /** 拿到一个形似设备编码的字符串。仍需服务端核实。 */
        data class DeviceCode(val code: String) : ParsedCode

        /** 二维码内容不是本插件支持的形态。 */
        data class Unsupported(val reason: String) : ParsedCode
    }

    /**
     * 解析二维码原始文本。
     *
     * @param raw 扫码得到的原始字符串。
     * @return 提取到的设备编码，或明确的「不支持」原因。
     */
    fun parse(raw: String?): ParsedCode {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ParsedCode.Unsupported("二维码内容为空")
        if (text.length > 512) return ParsedCode.Unsupported("二维码内容过长")

        // 形态一：就是设备编码本身
        if (PLAIN_CODE.matches(text)) {
            return ParsedCode.DeviceCode(text)
        }

        // 形态二：链接。只取 query 里的已知参数，不碰路径、不跟随跳转。
        val lower = text.lowercase()
        if (SAFE_SCHEMES.none { lower.startsWith(it) }) {
            return ParsedCode.Unsupported("不是支持的二维码类型")
        }

        val queryAt = text.indexOf('?')
        if (queryAt < 0 || queryAt == text.lastIndex) {
            return ParsedCode.Unsupported("链接里没有设备参数")
        }

        val query = text.substring(queryAt + 1).substringBefore('#')
        for (pair in query.split('&')) {
            val at = pair.indexOf('=')
            if (at <= 0) continue
            val key = pair.substring(0, at)
            if (CODE_PARAMS.none { it.equals(key, ignoreCase = true) }) continue
            val value = decodeLoose(pair.substring(at + 1)).uppercase()
            if (PLAIN_CODE.matches(value)) {
                return ParsedCode.DeviceCode(value)
            }
        }
        return ParsedCode.Unsupported("链接里没有合法的设备编码")
    }

    /**
     * 宽松解码。
     *
     * 不用 `URLDecoder`：它会把 `+` 当空格，而设备编码里不该有空格，
     * 一旦出现说明这个值本来就不是编码，交给 [PLAIN_CODE] 拒掉更安全。
     * 这里只处理 `%XX`。
     *
     * @param text 原始片段。
     */
    private fun decodeLoose(text: String): String {
        if (!text.contains('%')) return text
        val out = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            if (ch == '%' && index + 2 < text.length) {
                val hex = text.substring(index + 1, index + 3)
                val code = hex.toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar())
                    index += 3
                    continue
                }
            }
            out.append(ch)
            index++
        }
        return out.toString()
    }
}
