package com.flagcheck.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlagCheckKitTest {
    @Test
    fun scrubRemovesIdentifiersButKeepsTimesAndPrices() {
        assertEquals(
            "call [redacted] or [redacted], [redacted], [redacted] at 7:30 for \$25",
            PrivacyShield.scrub("call +1 (415) 555-0199 or a@b.co, ig: sam_r, @sam at 7:30 for \$25"),
        )
    }

    @Test
    fun scrubMergesOverlappingMatches() {
        assertEquals("see [redacted]", PrivacyShield.scrub("see www.example.com/@sam"))
    }

    @Test
    fun keepsOnlyTheMostRecentConversationText() {
        fun m(n: Int) = "user" to "a".repeat(n)
        assertEquals(1, AnalyzeRequest.keepMostRecent(listOf(m(5000), m(5000))).size)
        assertEquals(1, AnalyzeRequest.keepMostRecent(listOf(m(2000), m(9000))).size)
        assertEquals(3, AnalyzeRequest.keepMostRecent(listOf(m(3000), m(3000), m(2000))).size)
        assertEquals(0, AnalyzeRequest.keepMostRecent(emptyList()).size)
    }

    @Test
    fun parsesSavedSettings() {
        val json = """{"theme":{"mode":"custom","accent":null,"background":null,"surface":null,"color_scheme":"light","corner_radius":14},
            "agent_title":"Your Dating Coach","app_vibe":null,"shows_powered_by":false,"updated_at":"2026-12-25T15:00:00Z"}"""
        val config = RemoteConfig.parse(json)!!
        assertEquals("custom", config.mode)
        assertEquals(14, config.cornerRadius)
        assertEquals("Your Dating Coach", config.agentTitle)
        assertFalse(config.showsPoweredBy)
        assertTrue(config.saved)
        assertEquals(false, config.dark)
        assertNull(RemoteConfig.parse("{}"))
        assertNull(RemoteConfig.parseHex("teal"))
        assertFalse(RemoteConfig.parse("""{"theme":{},"updated_at":null}""")!!.saved)
    }

    @Test
    fun statusBarNoise() {
        assertTrue(PrivacyShield.isStatusBarNoise("9:41"))
        assertTrue(PrivacyShield.isStatusBarNoise("LTE"))
        assertFalse(PrivacyShield.isStatusBarNoise("Alex"))
    }

    @Test
    fun parsesServerResponse() {
        val json = """
            {"compatibility_pulse":{"score":64,"headline":"Warm but vague."},
             "green_flags":[{"title":"Remembers details","evidence_quote":"How did it go?","why_it_matters":"Attention."}],
             "yellow_or_red_flags":[{"severity":"red","category":"scam_or_catfish","evidence_quote":"send me money","explanation":"Money request."}],
             "profile_vs_chat_consistency":{"stated_intent":"Life partner","alignment":"mixed","summary":"Avoids plans."},
             "intentional_reply_suggestions":[{"style":"Curious & Warm","text":"A"},{"style":"Direct & Intentional","text":"B"},{"style":"Playful Lightness","text":"C"}],
             "safety_note":null,"meta":{"request_id":"x"}}
        """.trimIndent()
        val result = ResultParser.parse(json)
        assertEquals(64, result.compatibilityPulse.score)
        assertEquals("How did it go?", result.greenFlags.first().evidenceQuote)
        assertTrue(result.yellowOrRedFlags.first().isRed)
        assertEquals("Life partner", result.profileVsChatConsistency.statedIntent)
        assertEquals(listOf("Curious & Warm", "Direct & Intentional", "Playful Lightness"), result.intentionalReplySuggestions.map { it.style })
        assertNull(result.safetyNote)
        assertEquals("quota_exceeded", ResultParser.errorCode("""{"error":{"code":"quota_exceeded","message":"x"}}""", 429))
        assertEquals("http_500", ResultParser.errorCode("oops", 500))
    }
}
