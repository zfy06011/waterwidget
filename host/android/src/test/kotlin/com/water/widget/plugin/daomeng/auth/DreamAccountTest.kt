package com.water.widget.plugin.daomeng.auth

import org.junit.Assert.*
import org.junit.Test

class DreamAccountTest {
    private class Memory : SecretStore {
        private val data = mutableMapOf<String, String>()
        override fun get(key: String) = data[key]
        override fun put(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }
        override fun remove(key: String) { data.remove(key) }
        override fun clear() = data.clear()
    }

    @Test fun sameAccountRenewalKeepsWebLoginButAccountChangeInvalidatesIt() {
        val store = Memory()
        val session = SessionManager(store)
        session.acceptLogin("first", "alice")
        session.setWebToken("web-a")
        session.acceptLogin("renewed", "alice")
        assertEquals("alice" to "web-a", session.webSession())
        assertEquals(SessionState.ACTIVE, session.state())
        session.acceptLogin("next", "bob")
        assertEquals("::bob", session.activeAccountKey())
        assertNull(session.webToken())
        assertNull(SessionManager(store).webToken())
        assertThrows(IllegalStateException::class.java) { session.setWebToken("late", "alice") }
        session.clearAll()
        assertNull(session.activeAccountKey())
        assertNull(session.webSession())
    }

    @Test fun verifiedActivitySessionAcceptsIdAndRejectsAmbiguousOrChangedIdentity() {
        val session=SessionManager(Memory())
        session.acceptLogin("app1","42")
        val expected=session.appSession()!!
        fun profile(fields:String)=org.json.JSONObject("""{"code":"100","result":{$fields}}""")
        session.acceptActivitySession(expected,profile(""""id":42"""),"web1")
        assertEquals("42" to "web1",session.webSession())
        for (fields in listOf(""""uid":"other"""",""""id":"42","userId":"43"""",""""uid":null""")) {
            assertThrows(IllegalStateException::class.java){session.acceptActivitySession(expected,profile(fields),"wrong")}
        }
        session.acceptLogin("app2","42")
        assertThrows(IllegalStateException::class.java){session.acceptActivitySession(expected,profile(""""id":42"""),"stale")}
        val renewed=session.appSession()!!
        session.acceptActivitySession(renewed,profile(""""userId":"42""""),"web2")
        session.discardExpiredWebSession("42" to "web1")
        assertEquals("42" to "web2",session.webSession())
        session.discardExpiredWebSession("42" to "web2")
        assertNull(session.webSession())
        assertEquals(renewed,session.appSession())
    }

    @Test fun inconsistentOldWebCredentialsAreNotUsed() {
        val store = Memory()
        val session = SessionManager(store)
        session.acceptLogin("first", "alice")
        session.setWebToken("web-a")
        store.put("current_user_id", "bob")
        assertNull(SessionManager(store).webToken())
        store.remove("web_token_owner")
        assertNull(SessionManager(store).webToken())
        assertThrows(IllegalArgumentException::class.java) { session.acceptLogin("null", "bob") }
        assertEquals("first", session.currentToken())
    }
}
