package com.sonia.etftogo.core.models

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AIConsentTests {
    @Test fun asksOnceAndNotInUiTestsUnlessForced() {
        assertTrue(AIConsent.needed(agreed = false, testing = false, forced = false))
        assertFalse(AIConsent.needed(agreed = true, testing = false, forced = false))
        assertFalse(AIConsent.needed(agreed = false, testing = true, forced = false))
        assertTrue(AIConsent.needed(agreed = false, testing = true, forced = true))
        assertFalse(AIConsent.needed(agreed = true, testing = true, forced = true))
    }

    /** The iPhone asks in the same words, and both name who answers. */
    @Test fun theWordsAreTheIPhones() {
        val swift = File("../../App/AI/AIGate.swift").readText()
        for (text in AIConsent.lines + listOf(AIConsent.title, AIConsent.agree, AIConsent.note)) assertTrue(text in swift, text)
        assertTrue(AIConsent.lines.any { "Anthropic" in it })
    }
}
