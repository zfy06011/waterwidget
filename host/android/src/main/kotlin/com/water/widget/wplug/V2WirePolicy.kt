package com.water.widget.wplug

import org.json.JSONObject

/** Signed transport declarations. Values supplied by an event cannot change the endpoint. */
internal data class V2WirePolicy(
    val queryKeys: Set<String>,
    val credentialQuery: String?,
    val jsonp: String?,
    val form: Boolean,
    val verifyWith: String?,
    val ignoredTokens: Set<String>,
    val rejectedCodes: Set<String>,
    val sessionObject: String?,
    val fields: Map<String, String>
) {
    companion object {
        private val key = Regex("[a-zA-Z][a-zA-Z0-9_-]{0,47}")
        private val callback = Regex("[a-zA-Z_][a-zA-Z_0-9]{0,47}")

        fun read(json: JSONObject, method: String, session: String, success: String?): V2WirePolicy {
            checkBundle(json.keys().asSequence().all { it in setOf("queryKeys", "credentialQuery", "jsonp",
                "encoding", "verifyWith", "ignoredTokens", "rejectedCodes", "sessionObject", "fields") }) {
                "传输声明字段无效"
            }
            fun optional(name: String) = json.opt(name)?.let { it as? String ?: throw WplugException("传输参数无效") }
            fun collection(name: String): Set<String> {
                if (!json.has(name)) return emptySet()
                val list = json.getJSONArray(name)
                checkBundle(list.length() <= 12) { "传输参数过多" }
                return (0 until list.length()).map(list::getString).toSet()
            }
            val query = collection("queryKeys")
            val credential = optional("credentialQuery")
            val jsonp = optional("jsonp")
            val verify = optional("verifyWith")
            val encoding = optional("encoding")
            val ignored = collection("ignoredTokens")
            val rejected = collection("rejectedCodes")
            val resultObject = optional("sessionObject")
            val projection = if (json.has("fields")) json.getJSONObject("fields") else JSONObject()
            fun validPath(path: String) = path.length <= 128 && path.split('.').all(key::matches)
            checkBundle(query.all(key::matches) && credential !in query &&
                (credential == null || key.matches(credential) && session == "attach" && method == "GET") &&
                (jsonp == null || callback.matches(jsonp) && method == "GET" && "callback" !in query && credential != "callback") &&
                (encoding == null || encoding == "form" && method == "POST") &&
                (verify == null || key.matches(verify) && session == "capture") &&
                ((ignored.isEmpty() && rejected.isEmpty()) || session == "capture") &&
                (ignored + rejected).all { it.length in 1..40 && it.all { c -> c.code in 33..126 } } &&
                (resultObject == null || validPath(resultObject) && session == "attach" && !success.isNullOrBlank()) &&
                projection.length() <= 8) { "传输参数无效" }
            val fields = projection.keys().asSequence().associateWith { name ->
                val path = projection.getString(name)
                checkBundle(key.matches(name) && validPath(path)) { "响应字段无效" }
                path
            }
            return V2WirePolicy(query, credential, jsonp, encoding == "form", verify, ignored, rejected, resultObject, fields)
        }
    }
}
