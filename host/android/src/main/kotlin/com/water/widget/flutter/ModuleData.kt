package com.water.widget.flutter

internal typealias PageData = Map<String, Any?>
internal typealias DisplayRow = Map<String, String>

internal fun feedback(message: String): PageData = mapOf("message" to message)

internal fun row(title: String, note: String? = null, value: String? = null, id: String? = null): DisplayRow =
    mapOf("title" to title, "note" to note.orEmpty(), "value" to value.orEmpty(), "id" to id.orEmpty())

internal fun page(value: String, section: String, rows: List<DisplayRow> = emptyList(), caption: String = "",
                 pages: Int = 1): PageData =
    mapOf("value" to value, "section" to section, "rows" to rows, "caption" to caption, "pages" to pages)
