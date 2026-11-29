package com.water.widget.plugin

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class PluginCard(
    val id: String,
    val title: String,
    val body: String
)

sealed interface PluginResult {
    data class Success(val cards: List<PluginCard>) : PluginResult
    data class Failure(val reason: PluginFailure, val detail: String = "") : PluginResult
}

enum class PluginFailure {
    NOT_INSTALLED,
    PERMISSION_DENIED,
    FILE_TOO_LARGE,
    UNTRUSTED,
    PROTOCOL_INCOMPATIBLE,
    TIMEOUT,
    RESPONSE_TOO_LARGE,
    TOO_MANY_COMPONENTS,
    MALFORMED,
    PLUGIN_DIED,
    UNKNOWN
}

internal object PluginContract {
    const val VERSION = 1
    const val FILE_VERSION = 2
    const val MAX_SELECTED_FILE_BYTES = 128 * 1024
    const val BIND_ACTION = "com.water.widget.plugin.ACTION_PLUGIN"
    val DESCRIPTOR: String = IPluginService::class.java.name
    private const val MAX_RESPONSE_BYTES = 64 * 1024
    private const val MAX_COMPONENTS = 20
    private const val MAX_DEPTH = 4

    // The version 1 response is an object containing a "cards" array.
    fun parseCards(response: String): PluginResult {
        if (response.length > MAX_RESPONSE_BYTES ||
            response.toByteArray(Charsets.UTF_8).size > MAX_RESPONSE_BYTES
        ) {
            return PluginResult.Failure(PluginFailure.RESPONSE_TOO_LARGE)
        }
        return try {
            JsonGuard(response).validate()
            val cards = JSONObject(response).opt("cards") as? JSONArray ?: malformed()
            if (cards.length() > MAX_COMPONENTS) {
                return PluginResult.Failure(PluginFailure.TOO_MANY_COMPONENTS)
            }
            PluginResult.Success(List(cards.length()) { index ->
                val card = cards.getJSONObject(index)
                PluginCard(
                    id = card.opt("id") as? String ?: malformed(),
                    title = card.opt("title") as? String ?: malformed(),
                    body = card.opt("body") as? String ?: malformed()
                )
            })
        } catch (_: JSONException) {
            PluginResult.Failure(PluginFailure.MALFORMED)
        }
    }

    private fun malformed(): Nothing = throw JSONException("Invalid plugin card JSON")

    // Android's org.json is lenient. Check grammar and bound recursion before it parses.
    private class JsonGuard(private val source: String) {
        private var position = 0

        fun validate() {
            space()
            objectValue(1)
            space()
            if (position != source.length) malformed()
        }

        private fun value(parentDepth: Int) {
            when (peek()) {
                '{' -> objectValue(parentDepth + 1)
                '[' -> arrayValue(parentDepth + 1)
                '"' -> string()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                '-', in '0'..'9' -> number()
                else -> malformed()
            }
        }

        private fun objectValue(depth: Int) {
            expect('{')
            members(depth, '}') {
                string()
                space()
                expect(':')
                space()
                value(depth)
            }
        }

        private fun arrayValue(depth: Int) {
            expect('[')
            members(depth, ']') { value(depth) }
        }

        private inline fun members(depth: Int, end: Char, readMember: () -> Unit) {
            if (depth > MAX_DEPTH) malformed()
            space()
            if (consume(end)) return
            do {
                space()
                readMember()
                space()
            } while (consume(','))
            expect(end)
        }

        private fun string() {
            expect('"')
            while (position < source.length) {
                when (source[position++]) {
                    '"' -> return
                    in '\u0000'..'\u001f' -> malformed()
                    '\\' -> when (source.getOrNull(position++)) {
                        '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> Unit
                        'u' -> repeat(4) {
                            val digit = source.getOrNull(position++) ?: malformed()
                            if (digit !in '0'..'9' && digit !in 'a'..'f' && digit !in 'A'..'F') {
                                malformed()
                            }
                        }
                        else -> malformed()
                    }
                }
            }
            malformed()
        }

        private fun number() {
            consume('-')
            if (!consume('0')) digits()
            if (consume('.')) digits()
            if (consume('e') || consume('E')) {
                if (!consume('+')) consume('-')
                digits()
            }
        }

        private fun digits() {
            if (peek() !in '0'..'9') malformed()
            while (peek() in '0'..'9') position++
        }

        private fun literal(text: String) {
            if (!source.startsWith(text, position)) malformed()
            position += text.length
        }

        private fun space() {
            while (peek() == ' ' || peek() == '\t' || peek() == '\r' || peek() == '\n') position++
        }

        private fun expect(char: Char) {
            if (!consume(char)) malformed()
        }

        private fun consume(char: Char): Boolean {
            if (peek() != char) return false
            position++
            return true
        }

        private fun peek(): Char = source.getOrNull(position) ?: '\u0000'
    }
}
