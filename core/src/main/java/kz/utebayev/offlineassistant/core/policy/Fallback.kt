package kz.utebayev.offlineassistant.core.policy

/**
 * When the local parser does not recognize the owner's text, the assistant OFFERS to ask the online AI.
 * Offering never sends anything: the owner must tap "Иә, сұра", and then still confirm the exact
 * anonymized text in the approval card (same path as "сұра:").
 */
sealed interface GatewayAvailability {
    /** The gateway app answered. [configuredProviders] are the providers that have an API key. */
    data class Reachable(val configuredProviders: List<String>) : GatewayAvailability
    data object Missing : GatewayAvailability
}

sealed interface OfferDecision {
    data class Offer(val providerId: String) : OfferDecision
    data object NoProviderSelected : OfferDecision
    data object GatewayMissing : OfferDecision
    data class NoKeyForProvider(val providerId: String) : OfferDecision
}

object CloudFallback {
    fun decide(providerId: String?, gateway: GatewayAvailability): OfferDecision = when {
        gateway is GatewayAvailability.Missing -> OfferDecision.GatewayMissing
        providerId == null -> OfferDecision.NoProviderSelected
        providerId !in (gateway as GatewayAvailability.Reachable).configuredProviders -> OfferDecision.NoKeyForProvider(providerId)
        else -> OfferDecision.Offer(providerId)
    }
}
