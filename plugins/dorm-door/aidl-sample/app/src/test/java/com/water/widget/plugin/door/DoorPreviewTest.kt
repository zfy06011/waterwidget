package com.water.widget.plugin.door

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

class DoorPreviewTest {
    @Test
    fun fetchCardsReturnsNonblankStringsWithinHostLimits() {
        val response = DoorPreview.fetchCards()
        assertTrue("UTF-8 payload exceeds 64 KiB", response.toByteArray(Charsets.UTF_8).size <= 64 * 1024)

        val cards = JSONObject(response).getJSONArray("cards")
        assertTrue("Expected between 1 and 20 cards", cards.length() in 1..20)
        assertTrue("Expected three or four demo cards", cards.length() in 3..4)
        for (index in 0 until cards.length()) {
            val card = cards.getJSONObject(index)
            for (key in listOf("id", "title", "body")) {
                val value = card.get(key)
                assertTrue("cards[$index].$key must be a nonblank string", value is String && value.isNotBlank())
            }
        }
    }
}
