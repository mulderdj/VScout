package com.example.data.model

data class ScoutConfig(
    val domain: String = "fr",
    val rateStartS: Double = 25.0,
    val rateFloorS: Double = 6.0,
    val hourlyBudget: Int = 120,
    val shippingEstimateEur: Double = 4.0,
    val feeFixedEur: Double = 0.70,
    val feePct: Double = 5.0,
    val mcpBearerToken: String = "",
    val customCookieHeader: String = "",
)

data class ParsedListing(
    val id: Long,
    val url: String,
    val title: String,
    val brand: String?,
    val brandId: Long?,
    val catalogId: Long?,
    val sizeLabel: String?,
    val sizeId: Long?,
    val condition: String?,
    val price: Double?,
    val serviceFee: Double?,
    val totalPrice: Double?,
    val currency: String = "EUR",
    val sellerId: Long?,
    val sellerLogin: String?,
    val photoUrl: String?,
    val favourites: Int = 0,
    val createdAt: Long?,
    val state: String? = null, // "sold" | "removed" | "reserved" | null (available)
)

data class TotalCostResult(
    val total: Double?,
    val isEstimate: Boolean,
)

data class GoingRate(
    val median: Double,
    val p25: Double,
    val p75: Double,
    val n: Int,
    val level: String,
)

data class SellerSummary(
    val id: Long?,
    val login: String?,
    val rating: Double? = null,
    val reviews: Int? = null,
    val lastActive: String? = null,
)

data class CompactListing(
    val id: Long,
    val url: String,
    val title: String,
    val brand: String?,
    val size: String?,
    val condition: String?,
    val price: Double?,
    val total: Double?,
    val totalIsEstimate: Boolean,
    val currency: String,
    val photoUrl: String?,
    val favourites: Int,
    val seller: SellerSummary,
    val goingRate: GoingRate?,
    val score: Double?, // total / goingRate.median (0.70 = 30% under going rate)
    val goneAt: Double? = null,
    val goneReason: String? = null,
)

data class SearchResponse(
    val results: List<CompactListing>,
    val newInIndex: Int? = null,
    val skippedWithoutPrice: Int = 0,
    val warning: String? = null,
    val hint: String? = null,
    val isLiveResult: Boolean = false,
)

data class CheckListingResult(
    val listing: CompactListing? = null,
    val available: Boolean? = null,
    val reserved: Boolean = false,
    val goneReason: String? = null,
    val priceHistory: List<Pair<Double, Double>> = emptyList(),
    val warning: String? = null,
    val error: String? = null,
)

data class LimiterSnapshot(
    val intervalS: Double,
    val budgetUsed: Int,
    val budgetTotal: Int,
    val recentBlocks: Int,
    val totalBlocks: Int,
    val pausedForS: Long,
    val queued: Int,
)

data class IndexStats(
    val listings: Int,
    val active: Int,
    val sellers: Int,
    val requestsLogged: Int,
)

data class OutcomeSummary(
    val outcome: String,
    val count: Int,
    val avgMs: Int,
)

data class StatusSnapshot(
    val live: Boolean,
    val limiter: LimiterSnapshot,
    val index: IndexStats,
    val requests24h: List<OutcomeSummary>,
    val domain: String,
    val notFoundFormatVerified: Boolean,
    val endpointWarning: String? = null,
    val activeCookieNames: List<String> = emptyList(),
)

data class ProbeStepInfo(
    val step: String,
    val path: String,
    val status: Int? = null,
    val ms: Long = 0,
    val finalUrl: String? = null,
    val contentType: String? = null,
    val bytes: Int = 0,
    val retryAfter: String? = null,
    val htmlTitle: String? = null,
    val challengeMarkersMatched: List<String> = emptyList(),
    val markersNotCounted: List<String> = emptyList(),
    val blocked: Boolean = false,
    val blockedBecause: String? = null,
    val error: String? = null,
)

data class ProbeReport(
    val domain: String,
    val whenFormatted: String,
    val cookieNames: List<String> = emptyList(),
    val notFoundProbeId: Long? = null,
    val requestsSent: Int = 0,
    val blocked: Boolean = false,
    val steps: List<ProbeStepInfo> = emptyList(),
    val rawRedactedJson: String = "",
)
