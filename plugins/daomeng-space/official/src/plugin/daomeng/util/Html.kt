package com.water.widget.plugin.daomeng.util

/**
 * 极简 HTML → 纯文本。
 *
 * 需要它的原因：公开活动详情里的 `description` 是**富文本 HTML**
 * （实测形如 `<p><img alt="…" src="http://image.5idream.net/…"></p>`），
 * 而插件界面只有 TextView。
 *
 * 做法是"去标签"而不是"解析 HTML"：不引 Jsoup（多一个依赖、多一份与宿主冲突的风险），
 * 也**不执行**任何脚本或样式。目标是让人能读懂正文，不是还原排版。
 */
object Html {

    private val tag = Regex("<[^>]*>")
    private val scriptOrStyle = Regex(
        "(?is)<(script|style)[^>]*>.*?</\\1\\s*>"
    )
    private val image = Regex("(?i)<img[^>]*src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>")
    private val blankLines = Regex("\\n{3,}")

    /** 常见实体。只处理这几个 —— 更全的映射属于 HTML 解析器的工作。 */
    private val entities = mapOf(
        "&nbsp;" to " ",
        "&amp;" to "&",
        "&lt;" to "<",
        "&gt;" to ">",
        "&quot;" to "\"",
        "&#39;" to "'",
        "&apos;" to "'",
        "&ldquo;" to "“",
        "&rdquo;" to "”",
        "&hellip;" to "…"
    )

    fun toPlainText(html: String?): String? {
        if (html.isNullOrBlank()) return null
        var text = scriptOrStyle.replace(html, "")
        // <br> 和块级标签的边界补换行，否则整篇会挤成一行
        text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
        text = text.replace(Regex("(?i)</(p|div|li|tr|h[1-6])\\s*>"), "\n")
        text = tag.replace(text, "")
        for ((entity, plain) in entities) {
            text = text.replace(entity, plain)
        }
        // 数字实体 &#123; 之类，顺手转掉
        text = Regex("&#(\\d{1,5});").replace(text) { m ->
            m.groupValues[1].toIntOrNull()?.let { code -> String(Character.toChars(code)) } ?: m.value
        }
        text = text.lines().joinToString("\n") { it.trim() }
        text = blankLines.replace(text, "\n\n")
        return text.trim().ifBlank { null }
    }

    /** 抽正文里的图片地址，按出现顺序去重。 */
    fun imageUrls(html: String?): List<String> {
        if (html.isNullOrBlank()) return emptyList()
        return image.findAll(html).map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
    }
}
