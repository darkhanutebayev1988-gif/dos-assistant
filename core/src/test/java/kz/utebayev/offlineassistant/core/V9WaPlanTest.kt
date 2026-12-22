package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.android.WhatsAppCaller
import kz.utebayev.offlineassistant.core.contacts.WaPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V9WaPlanTest {
    @Test fun attemptOrderIsCallRowsThenChatThenWaMeThenScheme() {
        val steps = WaPlan.steps(listOf("10", "11"), "20", "77011234567", skipCallRows = false)
        val kinds = steps.map { it.kind }.distinct()
        assertEquals(listOf(WaPlan.Kind.CALL_ROW, WaPlan.Kind.API, WaPlan.Kind.SCHEME, WaPlan.Kind.WAME, WaPlan.Kind.CHAT_ROW), kinds)
        // call rows: both rows, with and without the grant, packages then no package
        assertEquals(12, steps.count { it.kind == WaPlan.Kind.CALL_ROW })
        assertEquals("call_row:10:com.whatsapp", steps.first().label)
        assertTrue(steps.any { it.kind == WaPlan.Kind.CALL_ROW && it.pkg == null })
        assertTrue(steps.any { it.kind == WaPlan.Kind.CALL_ROW && it.grant })
        val api = steps.filter { it.kind == WaPlan.Kind.API }
        assertEquals(listOf("com.whatsapp", null), api.map { it.pkg })
    }

    @Test fun deniedCallRowsAreSkipped() {
        val steps = WaPlan.steps(listOf("10"), "20", "77011234567", skipCallRows = true)
        assertTrue(steps.none { it.kind == WaPlan.Kind.CALL_ROW })
        assertEquals(WaPlan.Kind.API, steps.first().kind)
    }

    @Test fun missingPiecesAreLeftOut() {
        val steps = WaPlan.steps(emptyList(), null, null, skipCallRows = false)
        assertTrue(steps.isEmpty())
        assertEquals(WaPlan.Outcome.NONE, WaPlan.outcome(null))
    }

    @Test fun successTextDependsOnTheStepThatActuallyStarted() {
        val steps = WaPlan.steps(listOf("10"), "20", "7701", false)
        assertEquals(WaPlan.Outcome.CALL, WaPlan.outcome(steps.first { it.kind == WaPlan.Kind.CALL_ROW }))
        assertEquals(WaPlan.Outcome.CHAT, WaPlan.outcome(steps.first { it.kind == WaPlan.Kind.CHAT_ROW }))
        assertEquals(WaPlan.Outcome.CHAT, WaPlan.outcome(steps.first { it.kind == WaPlan.Kind.WAME }))
        assertEquals(WaPlan.Outcome.CHAT, WaPlan.outcome(steps.first { it.kind == WaPlan.Kind.SCHEME }))
        assertEquals(WaPlan.Outcome.NONE, WaPlan.outcome(null))
    }

    @Test fun journalKeepsEveryAttemptAndTheExceptionClass() {
        val recs = (1..14).map { "call_row:1" + it + ":com.whatsapp=fail(" + WaPlan.shortError("SecurityException", "Permission Denial: starting Intent { act=android.intent.action.VIEW dat=content://com.android.contacts/data/55 typ=vnd.android.cursor.item/x }") + ")" }
        val lines = WaPlan.journalLines(recs)
        assertTrue(lines.size > 1)
        assertTrue(lines.all { it.length <= 380 })
        for (r in recs) assertTrue(lines.any { it.contains(r) })
        assertTrue(recs[0].contains("SecurityException"))
        assertTrue(WaPlan.shortError("ActivityNotFoundException", "No Activity found").startsWith("ActivityNotFoundException"))
    }

    @Test fun kazakhNumbersAreDigitsWithCountryCode7() {
        assertEquals("77011234567", WhatsAppCaller.e164Digits("8 701 123 45 67"))
        assertEquals("77011234567", WhatsAppCaller.e164Digits("+7 (701) 123-45-67"))
    }
}
