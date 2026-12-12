package com.erikraft.tool.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiBruteRulesTest {

    @Test
    fun enforcesWpaPassphraseLengthAndCharset() {
        assertFalse(WifiBruteRules.isValidPassphrase("1234567"))
        assertTrue(WifiBruteRules.isValidPassphrase("12345678"))
        assertTrue(WifiBruteRules.isValidPassphrase("a".repeat(63)))
        assertFalse(WifiBruteRules.isValidPassphrase("a".repeat(64)))
        assertFalse(WifiBruteRules.isValidPassphrase("senha\ncomquebra"))
        assertFalse(WifiBruteRules.isValidPassphrase("senhaçãocom8"))
    }

    @Test
    fun completedHandshakeAlwaysWinsOverFailedAttempts() {
        assertEquals(
            WifiPasswordVerdict.SUCCESS,
            WifiBruteRules.classify(connected = true, sawCompleted = false, sawAttempt = false),
        )
        assertEquals(
            WifiPasswordVerdict.SUCCESS,
            WifiBruteRules.classify(connected = false, sawCompleted = true, sawAttempt = true),
        )
    }

    @Test
    fun suppressedSuggestionStaysInconclusiveInsteadOfWrong() {
        assertEquals(
            WifiPasswordVerdict.INCONCLUSIVE,
            WifiBruteRules.classify(connected = false, sawCompleted = false, sawAttempt = false),
        )
        assertEquals(
            WifiPasswordVerdict.WRONG,
            WifiBruteRules.classify(connected = false, sawCompleted = false, sawAttempt = true),
        )
    }

    @Test
    fun parsesSavedNetworkIdsForTheTargetOnly() {
        val output = """
            Network Id: 0 SSID: HomeNet BSSID: 00:11:22:33:44:55
            Network Id: 7 SSID: "Cafe do Zé" BSSID: aa:bb:cc:dd:ee:ff
            Network Id: 42 SSID: HomeNetGuest BSSID: 00:11:22:33:44:56
        """.trimIndent()

        assertEquals(setOf(0), WifiBruteRules.parseNetworkIds(output, "HomeNet"))
        assertEquals(setOf(42), WifiBruteRules.parseNetworkIds(output, "HomeNetGuest"))
        assertEquals(setOf(7), WifiBruteRules.parseNetworkIds(output, "Cafe do Zé"))
        assertEquals(emptySet<Int>(), WifiBruteRules.parseNetworkIds(output, "Missing"))
    }

    @Test
    fun shellQuotesValuesWithSpacesAndQuotes() {
        assertEquals("'simple'", WifiBruteRules.shellQuote("simple"))
        assertEquals("'Cafe do Ze'", WifiBruteRules.shellQuote("Cafe do Ze"))
        assertEquals("'it'\\''s'", WifiBruteRules.shellQuote("it's"))
    }
}
