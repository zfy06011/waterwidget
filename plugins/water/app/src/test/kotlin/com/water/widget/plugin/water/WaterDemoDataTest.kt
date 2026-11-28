package com.water.widget.plugin.water

import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test

class WaterDemoDataTest {
    @Test
    fun fetchCardsReturnsValidCardPayload() {
        val response = WaterDemoData.fetchCards()
        assertTrue(response.toByteArray(Charsets.UTF_8).size <= 64 * 1024)

        val cards = JSONObject(response).getJSONArray("cards")
        assertTrue("Unexpected card count: ${cards.length()}", cards.length() in 1..20)
        for (index in 0 until cards.length()) {
            val card = cards.getJSONObject(index)
            for (field in listOf("id", "title", "body")) {
                val value = card.get(field)
                assertTrue("Card $index has an invalid $field", value is String && value.isNotBlank())
            }
        }
    }
}
