package com.water.widget.plugin.xiqueer.model

/**
 * 节次串的匹配。
 *
 * 抽成独立对象是为了**可测**。之前这段逻辑埋在 Repository 的私有方法里，
 * 测试只能在测试文件里复制一份等价实现去验 —— 那种测试毫无价值：
 * 真实实现写错了它照样通过。
 *
 * 用途：签到回查时按「日期 + 节次」匹配考勤记录。
 * 同一门课一天可能有多次，节次必须参与比较，否则会串。
 */
object SectionMatch {

    /**
     * 两个节次串是否有交集。
     *
     * ```
     * "3-4" 与 "3"   → true
     * "3-4" 与 "5-6" → false
     * "1-2" 与 "2-3" → true（第 2 节重叠）
     * ```
     *
     * 任一串解析不出数字时返回 false —— 宁可匹配不上走「未核实」，
     * 也不要错误匹配到别的节的考勤记录。
     */
    fun overlap(a: String, b: String): Boolean {
        val sa = sections(a)
        val sb = sections(b)
        return sa.isNotEmpty() && sb.isNotEmpty() && sa.any { it in sb }
    }

    /** 把一个节次串拆成节次数字集合 */
    fun sections(s: String): Set<Int> {
        val out = HashSet<Int>()
        for (part in s.split(',', '，', '-', '~', ' ')) {
            part.trim().toIntOrNull()?.let { out.add(it) }
        }
        return out
    }
}
