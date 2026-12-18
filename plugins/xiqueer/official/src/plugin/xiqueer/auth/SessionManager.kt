package com.water.widget.plugin.xiqueer.auth

import com.water.widget.plugin.xiqueer.model.CampusAccount
import com.water.widget.plugin.xiqueer.model.LoginState
import com.water.widget.plugin.xiqueer.model.SessionSnapshot
import com.water.widget.plugin.xiqueer.storage.SecureStore
import org.json.JSONObject

/**
 * 会话与账号的统一管理者。
 *
 * 职责边界：
 *   - 只保存服务端下发的凭据（token / userId / uuid / serviceUrl）；
 *   - 不保存明文密码，密码仅在登录调用的瞬间存在于内存，用后清零；
 *   - 切换账号必须完整切换会话，禁止不同账号共用同一份 token；
 *   - 提供会话失效的统一出口，避免各业务模块各自判断。
 */
internal class SessionManager(internal val store: SecureStore) {

    /** 当前激活的 accountId，null 表示无会话 */
    private var activeAccountId: String? = loadActiveAccountId()

    /** 内存中的会话快照，避免每次请求都解密 */
    private var snapshot: SessionSnapshot? = null

    @Synchronized
    fun currentAccountId(): String? = activeAccountId

    @Synchronized
    fun currentSession(): SessionSnapshot? {
        if (snapshot != null) return snapshot
        val accountId = activeAccountId ?: return null
        val raw = store.get(sessionKey(accountId)) ?: return null
        snapshot = runCatching { decode(raw) }.getOrNull()?.takeIf { it.accountId == accountId }
        return snapshot
    }

    fun currentState(): LoginState {
        val s = currentSession() ?: return LoginState.LOGGED_OUT
        return if (s.token.isBlank()) LoginState.EXPIRED else LoginState.ACTIVE
    }

    /**
     * 保存一次成功登录。
     *
     * serviceUrl 可能为空 —— 有些学校登录响应不下发网关地址，
     * 此时后续业务请求无法构造，UI 必须如实提示而不是继续发请求。
     */
    @Synchronized
    fun saveSession(
        accountId: String,
        schoolId: String,
        token: String,
        userId: String,
        uuid: String,
        userType: String?,
        serviceUrl: String?,
        now: Long = System.currentTimeMillis()
    ) {
        val snap = SessionSnapshot(
            accountId = accountId,
            schoolId = schoolId,
            token = token,
            userId = userId,
            uuid = uuid,
            userType = userType,
            serviceUrl = serviceUrl,
            createdAt = now,
            lastVerifiedAt = now
        )
        store.put(sessionKey(accountId), encode(snap))
        store.put(ACTIVE_KEY, accountId)
        activeAccountId = accountId
        snapshot = snap
    }

    /** 标记会话已失效（服务端返回未授权时调用） */
    @Synchronized
    fun markExpired() {
        val accountId = activeAccountId ?: return
        val current = currentSession() ?: return
        val expired = current.copy(token = "")
        store.put(sessionKey(accountId), encode(expired))
        snapshot = expired
    }

    /** 服务端确认有效时刷新校验时间 */
    @Synchronized
    fun touch(now: Long = System.currentTimeMillis()) {
        val accountId = activeAccountId ?: return
        val current = currentSession() ?: return
        val updated = current.copy(lastVerifiedAt = now)
        store.put(sessionKey(accountId), encode(updated))
        snapshot = updated
    }

    @Synchronized
    fun clearActive() {
        val accountId = activeAccountId ?: return
        store.remove(sessionKey(accountId))
        store.remove(ACTIVE_KEY)
        activeAccountId = null
        snapshot = null
    }

    /** 切换账号：清空内存快照，强制下次从存储重新读取 */
    @Synchronized
    fun switchTo(accountId: String): Boolean {
        if (store.get(sessionKey(accountId)) == null) return false
        store.put(ACTIVE_KEY, accountId)
        activeAccountId = accountId
        snapshot = null
        return true
    }

    /**
     * 账号列表。
     *
     * 这里只保存「非敏感」的账号展示信息，不含 token。
     * 真正的会话在 SecureStore 里按 accountId 单独加密。
     */
    fun accounts(): List<CampusAccount> {
        val raw = store.get(ACCOUNTS_KEY) ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("accounts") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                CampusAccount(
                    accountId = o.optString("accountId"),
                    schoolId = o.optString("schoolId"),
                    username = o.optString("username"),
                    displayName = o.optString("displayName").takeIf { it.isNotBlank() },
                    loginState = if (o.optString("accountId") == activeAccountId) {
                        currentState()
                    } else {
                        LoginState.LOGGED_OUT
                    },
                    lastLoginTime = o.optLong("lastLoginTime").takeIf { it > 0 },
                    userType = o.optString("userType").takeIf { it.isNotBlank() }
                )
            }
        }.getOrDefault(emptyList())
    }

    fun upsertAccount(account: CampusAccount) {
        val existing = accounts().filterNot { it.accountId == account.accountId }
        val next = existing + account
        val arr = org.json.JSONArray()
        next.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("accountId", a.accountId)
                    put("schoolId", a.schoolId)
                    put("username", a.username)
                    put("displayName", a.displayName ?: "")
                    put("lastLoginTime", a.lastLoginTime ?: 0L)
                    put("userType", a.userType ?: "")
                }
            )
        }
        store.put(ACCOUNTS_KEY, JSONObject().put("accounts", arr).toString())
    }

    @Synchronized
    fun removeAccount(accountId: String) {
        val next = accounts().filterNot { it.accountId == accountId }
        val arr = org.json.JSONArray()
        next.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("accountId", a.accountId)
                    put("schoolId", a.schoolId)
                    put("username", a.username)
                    put("displayName", a.displayName ?: "")
                    put("lastLoginTime", a.lastLoginTime ?: 0L)
                    put("userType", a.userType ?: "")
                }
            )
        }
        store.put(ACCOUNTS_KEY, JSONObject().put("accounts", arr).toString())
        store.remove(sessionKey(accountId))
        if (activeAccountId == accountId) {
            store.remove(ACTIVE_KEY)
            activeAccountId = null
            snapshot = null
        }
    }

    // ---------- 内部 ----------

    private fun loadActiveAccountId(): String? = store.get(ACTIVE_KEY)

    private fun sessionKey(accountId: String) = "session:$accountId"

    private fun encode(s: SessionSnapshot): String = JSONObject().apply {
        put("accountId", s.accountId)
        put("schoolId", s.schoolId)
        put("token", s.token)
        put("userId", s.userId)
        put("uuid", s.uuid)
        put("userType", s.userType ?: "")
        put("serviceUrl", s.serviceUrl ?: "")
        put("createdAt", s.createdAt)
        put("lastVerifiedAt", s.lastVerifiedAt)
    }.toString()

    private fun decode(raw: String): SessionSnapshot {
        val o = JSONObject(raw)
        return SessionSnapshot(
            accountId = o.getString("accountId"),
            schoolId = o.getString("schoolId"),
            token = o.getString("token"),
            userId = o.getString("userId"),
            uuid = o.getString("uuid"),
            userType = o.optString("userType").takeIf { it.isNotBlank() },
            serviceUrl = o.optString("serviceUrl").takeIf { it.isNotBlank() },
            createdAt = o.optLong("createdAt"),
            lastVerifiedAt = o.optLong("lastVerifiedAt")
        )
    }

    private companion object {
        const val ACTIVE_KEY = "active_account"
        const val ACCOUNTS_KEY = "accounts"
    }
}
