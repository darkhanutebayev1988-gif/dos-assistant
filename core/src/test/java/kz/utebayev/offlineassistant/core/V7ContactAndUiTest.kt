package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.ContactMatcher
import kz.utebayev.offlineassistant.core.contacts.NameWords
import kz.utebayev.offlineassistant.core.policy.FollowUp
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.LocalIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V7ContactAndUiTest {
    private val p = IntentParser()
    private val contacts = listOf(
        1L to "Береке жүрегімнің қуанышы ❤️😍", 2L to "Айгүл 🌸", 3L to "Асқар Бекзат", 4L to "Мама", 5L to "Ерлан жұмыс",
    )
    private fun wa(s: String) = (p.parse(s) as? LocalIntent.WhatsAppCall)?.contact

    @Test fun verbIsStrippedWhateverItsPositionOrEnding() {
        assertEquals("береке жүрегімнің қуанышы", wa("ватсаптан Береке жүрегімнің қуанышы деген контактіге званда"))
        assertEquals("береке жүрегімнің қуанышы", wa("ватсаптан Береке жүрегімнің қуанышы деген контактіге звандашы"))
        assertEquals("береке жүрегімнің қуанышы", wa("званда ватсаптан Береке жүрегімнің қуанышы"))
        assertEquals("айгүлге", wa("позвони в ватсап Айгүлге"))
        assertEquals("айгүлге", wa("ватсаптан айгүлге звонит"))
        assertEquals("айгүлге", wa("ватсаптан айгүлге хабарласшы"))
        assertEquals("aigul", wa("call Aigul on whatsapp"))
        assertEquals("aigul", wa("whatsapp call Aigul"))
        assertEquals("нұрланға", wa("шалшы ватсаптан Нұрланға"))
        assertEquals("Айгүл", NameWords.cleanName("ватсап Айгүл званда"))
    }

    @Test fun emojiAndSymbolsDoNotMatter() {
        assertEquals(listOf(1L), ContactMatcher.match("береке жүрегімнің қуанышы", contacts).map { it.id })
        assertEquals(listOf(2L), ContactMatcher.match("Айгүлге", contacts).map { it.id })
        assertEquals("береке журегимнин куаниши", ContactMatcher.norm("Береке жүрегімнің қуанышы ❤️😍"))
    }

    @Test fun garbledVoiceNamesStillFindTheContact() {
        for (q in listOf("берейік жүрегімнің қуанышы", "де кей жүрегімнің қуаныш", "береке журегымнің куанышы")) {
            val r = ContactMatcher.search(q, contacts)
            val ids = (r.confident.ifEmpty { r.closest }).map { it.id }
            assertTrue(q + " -> " + ids, ids.firstOrNull() == 1L)
        }
    }

    @Test fun substringAndRanking() {
        assertEquals(listOf(5L), ContactMatcher.match("ерлан", contacts).map { it.id })
        val r = ContactMatcher.search("сәуле", contacts)
        assertTrue(r.confident.isEmpty())
        assertTrue(r.closest.size <= 3)
    }

    @Test fun noConfidentMatchOffersClosestInsteadOfNothing() {
        val r = ContactMatcher.search("жүрегімнің қуанышы береке", contacts)
        assertTrue(r.confident.map { it.id }.contains(1L) || r.closest.map { it.id }.contains(1L))
        val none = ContactMatcher.search("қуаныш жүрегі", contacts)
        assertTrue(none.closest.isNotEmpty() || none.confident.isNotEmpty())
    }

    @Test fun complaintsAreRecognisedAndNotCommands() {
        assertTrue(FollowUp.isComplaint("ватсаптан бар ғой, қалай табылмады"))
        assertTrue(FollowUp.isComplaint("неге таппадың"))
        assertTrue(FollowUp.isComplaint("почему не нашёл"))
        assertTrue(FollowUp.isComplaint("why didn't you find it"))
        assertFalse(FollowUp.isComplaint("ватсапта кім жазды"))
        assertFalse(FollowUp.isComplaint("таңертең жетіде оятшы"))
    }
}
