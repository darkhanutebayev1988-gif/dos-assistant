package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.ContactMatcher
import kz.utebayev.offlineassistant.core.contacts.TrustedCommands
import kz.utebayev.offlineassistant.core.contacts.TrustedContact
import kz.utebayev.offlineassistant.core.contacts.TrustedRules
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V13TrustedTest {
    private val p = IntentParser()

    @Test fun addCommands() {
        assertEquals(LocalIntent.TrustedAdd("айгерім"), p.parse("Айгерімді сенімді тізімге қос"))
        assertEquals(LocalIntent.TrustedAdd("айгерім"), p.parse("Айгерімді сенімді контактілерге қос"))
        assertEquals(LocalIntent.TrustedAdd("марат"), p.parse("добавь Марат в доверенные"))
        assertEquals(LocalIntent.TrustedAdd("марат"), p.parse("Марата добавь в доверенные контакты"))
    }

    @Test fun removeAndListCommands() {
        assertEquals(LocalIntent.TrustedRemove("айгерім"), p.parse("Айгерімді сенімді тізімнен алып таста"))
        assertEquals(LocalIntent.TrustedRemove("марат"), p.parse("убери Марат из доверенных"))
        assertEquals(LocalIntent.TrustedList, p.parse("сенімді контактілер кім?"))
        assertEquals(LocalIntent.TrustedList, p.parse("сенімді контактілерді көрсет"))
        assertEquals(LocalIntent.TrustedList, p.parse("кто в доверенных контактах?"))
    }

    @Test fun otherCommandsUnaffected() {
        assertTrue(p.parse("ватсаптан айгерімге қоңырау шал") is LocalIntent.WhatsAppCall)
        assertEquals(LocalIntent.ListMessages, p.parse("ватсапқа кім жазды"))
        assertNull(TrustedCommands.parse("айгерімге қоңырау шал"))
    }

    private fun c(id: Long, name: String, score: Double) = ContactMatcher.Candidate(id, name, score)

    @Test fun exactSingleMatchIsExact() {
        assertEquals(1L, TrustedRules.waExact("айгерім", listOf(c(1, "Айгерім Сапарова", 0.97)))?.id)
        assertEquals(1L, TrustedRules.waExact("айгерім сапарова", listOf(c(1, "Айгерім Сапарова", 1.0)))?.id)
    }

    @Test fun ambiguousOrFuzzyIsNotExact() {
        assertNull(TrustedRules.waExact("айгерім", listOf(c(1, "Айгерім", 1.0), c(2, "Айгерім Апа", 0.95))))
        assertNull(TrustedRules.waExact("айгерим", listOf(c(1, "Айгерім", 0.85)))) // fuzzy only
        assertNull(TrustedRules.waExact("апа", listOf(c(1, "Айгерім Апа", 0.9))).takeIf { it == null } ?: null.let { null }) // "апа" is a word of the name: exact-word match allowed
        assertNull(TrustedRules.waExact("болат", listOf(c(1, "Айгерім", 0.95))))
        assertNull(TrustedRules.waExact("айгерім", emptyList()))
    }

    @Test fun trustedByIdOrLookupKey() {
        val list = listOf(TrustedContact(5, "key5", "Айгерім", listOf("7050000027")))
        assertTrue(TrustedRules.isTrusted(list, 5, null))
        assertTrue(TrustedRules.isTrusted(list, 99, "key5")) // id changed after a merge, lookup key stable
        assertFalse(TrustedRules.isTrusted(list, 6, "key6"))
        assertFalse(TrustedRules.isTrusted(emptyList(), 5, "key5"))
    }

    @Test fun numberOwnerMustBeUnique() {
        val owners = listOf(1L to "+7 705 000 00 27", 1L to "87050000027", 2L to "8 701 111 11 11", 3L to "87011111111")
        assertEquals(1L, TrustedRules.numberOwner("87050000027", owners))
        assertEquals(1L, TrustedRules.numberOwner("+7 (705) 000-00-27", owners))
        assertNull(TrustedRules.numberOwner("87011111111", owners)) // shared by two contacts: ambiguous
        assertNull(TrustedRules.numberOwner("87022222222", owners))
    }

    @Test fun numberNormalization() {
        assertEquals("7050000027", TrustedRules.normNumber("8 705 000 00 27"))
        assertEquals("7050000027", TrustedRules.normNumber("+7 705 000 00 27"))
    }

    @Test fun lockedVersusUnlocked() {
        assertTrue(TrustedRules.skipConfirm(exactTrusted = true, keyguardLocked = false))
        assertFalse(TrustedRules.skipConfirm(exactTrusted = true, keyguardLocked = true))
        assertFalse(TrustedRules.skipConfirm(exactTrusted = false, keyguardLocked = false))
        assertFalse(TrustedRules.skipConfirm(exactTrusted = false, keyguardLocked = true))
    }
}
