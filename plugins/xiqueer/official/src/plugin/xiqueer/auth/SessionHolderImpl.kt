package com.water.widget.plugin.xiqueer.auth

import com.water.widget.plugin.xiqueer.api.XiqueerApiImpl
import com.water.widget.plugin.xiqueer.storage.CacheStore
import com.water.widget.plugin.xiqueer.storage.SecureStore
import android.content.Context

/**
 * 把 [SessionManager] 接到 [XiqueerApiImpl.SessionHolder] 上。
 *
 * 这一层存在的意义：API 层不应该知道 SecureStore / CacheStore 的细节，
 * 只通过这个窄接口取当前身份。
 */
internal class SessionHolderImpl(context: Context) : XiqueerApiImpl.SessionHolder {

    private val session = SessionManager(SecureStore(context))
    private val cache = CacheStore(context)

    init {
        // 缓存按账号隔离：有活跃会话时绑定
        session.currentAccountId()?.let(cache::bindAccount)
    }

    override fun token(): String = session.currentSession()?.token.orEmpty()

    override fun userId(): String = session.currentSession()?.userId.orEmpty()

    override fun uuid(): String = session.currentSession()?.uuid.orEmpty()

    override fun userType(): String =
        session.currentSession()?.userType?.takeIf { it.isNotBlank() } ?: "STU"

    override fun serviceUrl(): String? = session.currentSession()?.serviceUrl

    override fun save(
        token: String,
        userId: String,
        uuid: String,
        userType: String,
        serviceUrl: String?
    ) {
        // accountId 用「学校_学号」形式，与服务的 userid 保持一致，
        // 这样多账号切换时不容易冲突
        val accountId = userId.ifBlank { "account-${System.currentTimeMillis()}" }
        session.saveSession(
            accountId = accountId,
            schoolId = userId.substringBefore('_', ""),
            token = token,
            userId = userId,
            uuid = uuid,
            userType = userType,
            serviceUrl = serviceUrl
        )
        cache.bindAccount(accountId)
    }

    fun currentState() = session.currentState()

    fun logout() {
        session.clearActive()
        cache.clearCurrent()
    }

    fun displayName(): String? = session.currentSession()?.userId

    fun activeAccountId(): String? =
        session.currentSession()?.takeIf { it.token.isNotBlank() }?.let {
            "${it.schoolId}/${it.accountId}"
        }

    /** 当前账号是否是「已登录且 token 非空」 */
    fun isLoggedIn(): Boolean = session.currentState() ==
        com.water.widget.plugin.xiqueer.model.LoginState.ACTIVE
}
