package kz.utebayev.offlineassistant.core

import kz.utebayev.offlineassistant.core.policy.CloudData
import kz.utebayev.offlineassistant.core.policy.CloudFallback
import kz.utebayev.offlineassistant.core.policy.CommandRouter
import kz.utebayev.offlineassistant.core.policy.GatewayAvailability
import kz.utebayev.offlineassistant.core.policy.Input
import kz.utebayev.offlineassistant.core.policy.IntentParser
import kz.utebayev.offlineassistant.core.policy.OfferDecision
import kz.utebayev.offlineassistant.core.policy.RouteResult
import kz.utebayev.offlineassistant.core.security.BankingDenylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudFallbackTest {
    private val router = CommandRouter(IntentParser(), BankingDenylist())

    @Test fun freeFormQuestionsAreNotUnderstoodLocally() {
        for (q in listOf("Dos, сен кімсің", "what is the weather")) {
            assertEquals(q, RouteResult.NotUnderstood, router.handle(Input.Owner(q)))
        }
    }

    @Test fun offerOnlyWhenProviderAndKeyAvailable() {
        assertEquals(OfferDecision.Offer("gemini"), CloudFallback.decide("gemini", GatewayAvailability.Reachable(listOf("openai", "gemini"))))
        assertEquals(OfferDecision.NoProviderSelected, CloudFallback.decide(null, GatewayAvailability.Reachable(listOf("gemini"))))
        assertEquals(OfferDecision.NoKeyForProvider("gemini"), CloudFallback.decide("gemini", GatewayAvailability.Reachable(listOf("openai"))))
        assertEquals(OfferDecision.NoKeyForProvider("gemini"), CloudFallback.decide("gemini", GatewayAvailability.Reachable(emptyList())))
        assertEquals(OfferDecision.GatewayMissing, CloudFallback.decide("gemini", GatewayAvailability.Missing))
        assertEquals(OfferDecision.GatewayMissing, CloudFallback.decide(null, GatewayAvailability.Missing))
    }

    @Test fun cloudAnswerToFreeFormQuestionStaysDataOnly() {
        val r = router.handle(Input.Cloud(CloudData("gemini", "оятқыш 7:00")))
        assertTrue(r is RouteResult.ShowCloudText)
    }
}
