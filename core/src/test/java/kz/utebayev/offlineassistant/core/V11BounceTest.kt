package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.contacts.BounceTracker
import kz.utebayev.offlineassistant.core.contacts.WaPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class V11BounceTest {
    @Test fun numberChoicePrefersTheOneWithAWhatsAppRow() {
        assertEquals("77012222222", WaPlan.chooseNumber(listOf("8 701 111 11 11" to false, "+7 701 222 22 22" to true)))
        assertEquals("77011111111", WaPlan.chooseNumber(listOf("8 701 111 11 11" to false, "123" to true)))
        assertEquals("77011234567", WaPlan.chooseNumber(listOf("701 123 45 67" to false)))
        assertEquals(null, WaPlan.chooseNumber(listOf("12" to true)))
    }

    @Test fun phoneLinksComeBeforeTheChatRow() {
        val steps = WaPlan.steps(emptyList(), "20", "77011234567", skipCallRows = true)
        assertEquals(WaPlan.Kind.API, steps.first().kind)
        assertEquals(WaPlan.Kind.CHAT_ROW, steps.last().kind)
    }

    @Test fun bounceWithinWindowRetriesUpToThreeTimes() {
        val b = BounceTracker()
        var t = 1000L
        b.launched(t); b.paused(); assertEquals(BounceTracker.Verdict.RETRY, b.resumed(t + 800))
        b.launched(t); b.paused(); assertEquals(BounceTracker.Verdict.RETRY, b.resumed(t + 800))
        b.launched(t); b.paused(); assertEquals(BounceTracker.Verdict.RETRY, b.resumed(t + 800))
        b.launched(t); b.paused(); assertEquals(BounceTracker.Verdict.GIVE_UP, b.resumed(t + 800))
    }

    @Test fun lateReturnOrNoLaunchIsNotABounce() {
        val b = BounceTracker()
        assertNull(b.resumed(5000))
        b.launched(1000); b.paused()
        assertEquals(BounceTracker.Verdict.STUCK, b.resumed(1000 + 4000))
        val c = BounceTracker()
        c.launched(1000)
        assertNull(c.resumed(1200)) // resumed without having left
        assertNull(c.timeout(2000))
        assertEquals(BounceTracker.Verdict.STUCK, c.timeout(3600))
    }
}
