package com.water.widget

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object LoginStatusStore {
    private data class CheckedLogin(val token: String?, val status: TokenValidity)
    private val states = mutableMapOf<Pair<String, Boolean>, CheckedLogin>()
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()
    private var waterExpiry: SharedPreferences? = null

    @Synchronized
    fun initialize(context: Context) {
        waterExpiry = context.getSharedPreferences("water_login_expiry", Context.MODE_PRIVATE)
    }

    @JvmStatic
    fun canUseWater(account: Account?): Boolean =
        account?.hasAppToken() == true && status(account, true) != TokenValidity.EXPIRED

    private fun fingerprint(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).toHexString()

    @Synchronized
    fun authenticated(account: Account, app: Boolean) {
        if (app) waterExpiry?.edit()?.remove(fingerprint(account.phone))?.apply()
        val token = if (app) account.appToken else account.token
        states[account.phone to app] = CheckedLogin(token, TokenValidity.VALID)
        revision.value += 1
    }

    @Synchronized
    fun status(account: Account, app: Boolean): TokenValidity {
        val token = if (app) account.appToken else account.token
        if (app && !token.isNullOrBlank() &&
            waterExpiry?.getString(fingerprint(account.phone), null) == fingerprint(token)
        ) return TokenValidity.EXPIRED
        return states[account.phone to app]?.takeIf { it.token == token }?.status ?: TokenValidity.UNCHECKED
    }

    @Synchronized
    fun record(account: Account, app: Boolean, status: TokenValidity) {
        val token = if (app) account.appToken else account.token
        if (app && !token.isNullOrBlank()) {
            if (status(account, true) == TokenValidity.EXPIRED) return
            if (status == TokenValidity.EXPIRED) {
                waterExpiry?.edit()?.putString(fingerprint(account.phone), fingerprint(token))?.apply()
            }
        }
        states[account.phone to app] = CheckedLogin(token, status)
        revision.value += 1
    }
}
