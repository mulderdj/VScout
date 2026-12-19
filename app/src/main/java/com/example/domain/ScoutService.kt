package com.example.domain

import com.example.data.local.ListingEntity
import com.example.data.local.TokensPreferencesRepository
import com.example.data.model.CheckListingResult
import com.example.data.model.CompactListing
import com.example.data.model.ProbeReport
import com.example.data.model.ProbeStepInfo
import com.example.data.model.ScoutConfig
import com.example.data.model.SearchResponse
import com.example.data.model.SellerSummary
import com.example.data.model.StatusSnapshot
import com.example.data.network.ClientException
import com.example.data.network.EndpointProbe
import com.example.data.network.Limiter
import com.example.data.network.LimiterException
import com.example.data.network.NotFoundException
import com.example.data.network.Priority
import com.example.data.network.SuspectEndpointChangeException
import com.example.data.network.UnverifiedNotFoundException
import com.example.data.network.VintedClient
import com.example.data.network.VintedParser
import com.example.data.notifications.AlertResult
import com.example.data.notifications.LocalAlertNotifier
import com.example.data.repository.ScoutStoreRepository

/**
 * Core Scout service coordinating Room index, AIMD limiter, VintedClient,
 * in-app Tokens/Config repository, and native Android notifications.
 */
class ScoutService(
    private val store: ScoutStoreRepository,
    val tokensRepo: TokensPreferencesRepository,
    val notifier: LocalAlertNotifier,
) {
    companion object {
        const val MAX_LIMIT = 50
    }

    val limiter = Limiter(
        onPauseTriggered = { pauseSec ->
            notifier.send(
                title = "Vinted Scout paused (${pauseSec / 60}m)",
                body = "3 blocks recorded within 60 minutes. Live Vinted traffic paused automatically.",
                channelId = LocalAlertNotifier.CHANNEL_STATUS,
            )
        }
    )

    val client = VintedClient(limiter = limiter, store = store)

    suspend fun initializeFromLog() {
        val cfg = tokensRepo.currentConfig()
        applyConfig(cfg)
        val now = store.clock()
        val rows = store.requestLogSince(now - 2.0 * 3600.0)
        limiter.restore(
            nowWall = now,
            requestTimes = rows.map { it.first },
            blockTimes = rows.filter { it.second == "blocked" }.map { it.first },
        )
    }

    suspend fun applyConfig(cfg: ScoutConfig) {
        limiter.reconfigure(cfg.rateStartS, cfg.rateFloorS, cfg.hourlyBudget)
        client.updateSettings(cfg.domain, cfg.customCookieHeader)
    }

    private suspend fun toCompact(row: ListingEntity, cfg: ScoutConfig): CompactListing {
        val cost = PricingEngine.totalCost(
            price = row.price,
            serviceFee = row.serviceFee,
            totalPrice = row.totalPrice,
            fixed = cfg.feeFixedEur,
            pct = cfg.feePct,
        )
        val rate = store.goingRate(
            catalogId = row.catalogId,
            brand = row.brand,
            sizeLabel = row.sizeLabel,
            condition = row.condition,
            excludeId = row.id,
        )
        val score = PricingEngine.bargainScore(cost.total, rate)
        val sellerEntity = row.sellerId?.let { store.getSeller(it) }
        return CompactListing(
            id = row.id,
            url = row.url,
            title = row.title,
            brand = row.brand,
            size = row.sizeLabel,
            condition = row.condition,
            price = row.price,
            total = cost.total,
            totalIsEstimate = cost.isEstimate,
            currency = row.currency,
            photoUrl = row.photoUrl,
            favourites = row.favourites,
            seller = SellerSummary(
                id = row.sellerId,
                login = row.sellerLogin ?: sellerEntity?.login,
                rating = sellerEntity?.rating,
                reviews = sellerEntity?.reviewCount,
                lastActive = sellerEntity?.lastActive,
            ),
            goingRate = rate,
            score = score,
            goneAt = row.goneAt,
            goneReason = row.goneReason,
        )
    }

    suspend fun searchListings(
        query: String? = null,
        brand: String? = null,
        size: String? = null,
        maxPrice: Double? = null,
        catalogId: Long? = null,
        live: Boolean = false,
        limit: Int = 20,
    ): SearchResponse {
        val cfg = tokensRepo.currentConfig()
        applyConfig(cfg)
        val cappedLimit = limit.coerceIn(1, MAX_LIMIT)
        var warning: String? = null
        var newInIndex: Int? = null
        var skippedWithoutPrice = 0
        var rows: List<ListingEntity>? = null
        var isLiveResult = false

        if (live) {
            val params = mutableMapOf<String, String>()
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { params["search_text"] = it }
            catalogId?.let { params["catalog_ids"] = it.toString() }
            maxPrice?.let { params["price_to"] = it.toString() }
            try {
                val data = client.search(params, Priority.INTERACTIVE)
                val items = VintedParser.parseItems(data, cfg.domain)
                var added = 0
                for (item in items) {
                    if (store.upsertListing(item)) added++
                }
                newInIndex = added
                val liveFiltered = filterLiveRows(
                    ids = items.map { it.id },
                    brand = brand,
                    size = size,
                    maxPrice = maxPrice,
                )
                rows = liveFiltered.first
                skippedWithoutPrice = liveFiltered.second
                isLiveResult = true
            } catch (e: Exception) {
                if (e is ClientException || e is LimiterException) {
                    warning = "Live search failed, showing local index: ${e.message}"
                } else {
                    throw e
                }
            }
        }

        var hint: String? = null
        if (rows == null) {
            rows = store.search(
                query = query,
                brand = brand,
                size = size,
                maxPrice = maxPrice,
                limit = cappedLimit,
            )
            if (rows.isEmpty() && !live) {
                hint = "Nothing in the local index matches this query. Switch to Live mode or load sample data."
            }
        }

        val compact = rows.take(cappedLimit).map { toCompact(it, cfg) }
        return SearchResponse(
            results = compact,
            newInIndex = newInIndex,
            skippedWithoutPrice = skippedWithoutPrice,
            warning = warning,
            hint = hint,
            isLiveResult = isLiveResult,
        )
    }

    private suspend fun filterLiveRows(
        ids: List<Long>,
        brand: String?,
        size: String?,
        maxPrice: Double?,
    ): Pair<List<ListingEntity>, Int> {
        val foldedBrand = PricingEngine.fold(brand)
        val foldedSize = PricingEngine.fold(size)
        val out = mutableListOf<ListingEntity>()
        var skipped = 0
        for (r in store.getListings(ids)) {
            if (r.goneAt != null) continue
            if (r.price == null) {
                skipped++
                continue
            }
            if (foldedBrand.isNotEmpty() && !PricingEngine.fold(r.brand).contains(foldedBrand)) continue
            if (foldedSize.isNotEmpty() && !PricingEngine.fold(r.sizeLabel).contains(foldedSize)) continue
            if (maxPrice != null && r.price > maxPrice) continue
            out.add(r)
        }
        out.sortBy { it.totalPrice ?: it.price ?: Double.MAX_VALUE }
        return out to skipped
    }

    suspend fun checkListing(urlOrId: String, live: Boolean = true): CheckListingResult {
        val cfg = tokensRepo.currentConfig()
        applyConfig(cfg)
        val iid = try {
            VintedParser.itemIdFrom(urlOrId)
        } catch (e: IllegalArgumentException) {
            return CheckListingResult(error = e.message)
        }

        var available: Boolean? = true
        var warning: String? = null
        var state: String? = null
        var liveRating: Double? = null
        var liveReviews: Int? = null
        var liveLastActive: String? = null

        if (live) {
            try {
                val payload = client.item(iid, Priority.INTERACTIVE)
                val rawItem = payload.optJSONObject("item")
                val rawUser = rawItem?.optJSONObject("user")
                if (rawUser != null) {
                    liveRating = rawUser.optDouble("feedback_reputation").takeIf { !it.isNaN() }
                    liveReviews = if (rawUser.has("feedback_count")) rawUser.optInt("feedback_count") else null
                    liveLastActive = rawUser.optString("last_loged_on_ts")
                        .ifBlank { rawUser.optString("last_active") }
                        .ifBlank { null }
                }
                for (listing in VintedParser.parseItems(payload, cfg.domain)) {
                    store.upsertListing(listing)
                    state = listing.state
                }
                available = state == null
            } catch (_: NotFoundException) {
                store.markGone(iid, "unknown")
                available = false
            } catch (e: UnverifiedNotFoundException) {
                warning = e.message
                available = null
            } catch (e: SuspectEndpointChangeException) {
                warning = e.message
                available = null
            } catch (e: ClientException) {
                warning = "Could not refresh live: ${e.message}"
                available = null
            } catch (e: LimiterException) {
                warning = "Could not refresh live: ${e.message}"
                available = null
            }
        }

        val row = store.getListing(iid)
            ?: return CheckListingResult(error = warning ?: "Listing #$iid not found in local index.")

        val baseCompact = toCompact(row, cfg)
        val enriched = baseCompact.copy(
            seller = baseCompact.seller.copy(
                rating = liveRating ?: baseCompact.seller.rating,
                reviews = liveReviews ?: baseCompact.seller.reviews,
                lastActive = liveLastActive ?: baseCompact.seller.lastActive,
            )
        )
        val history = store.priceHistory(iid)
        val resolvedAvailable = if (!live) row.goneAt == null else (if (warning == null) available else null)

        return CheckListingResult(
            listing = enriched,
            available = resolvedAvailable,
            reserved = state == "reserved",
            goneReason = row.goneReason,
            priceHistory = history,
            warning = warning,
        )
    }

    suspend fun status(): StatusSnapshot {
        val cfg = tokensRepo.currentConfig()
        return StatusSnapshot(
            live = true,
            limiter = limiter.snapshot(),
            index = store.stats(),
            requests24h = store.requestSummary(24.0),
            domain = cfg.domain,
            notFoundFormatVerified = client.notFoundSignature != null,
            endpointWarning = client.endpointWarning,
            activeCookieNames = client.cookieNames(),
        )
    }

    suspend fun runProbe(query: String = "jean", onStep: (ProbeStepInfo) -> Unit): ProbeReport {
        val cfg = tokensRepo.currentConfig()
        applyConfig(cfg)
        return EndpointProbe.run(client, query, onStep)
    }

    suspend fun seedSamples(): Int {
        val cfg = tokensRepo.currentConfig()
        return store.seedBundledFixture(cfg.domain)
    }

    fun hasNotificationPermission(): Boolean = notifier.hasNotificationPermission()

    fun sendListingAlert(listing: CompactListing): AlertResult {
        val scorePart = listing.score?.let { String.format(" · score %.2fx", it) }.orEmpty()
        val totalPart = listing.total?.let { String.format("€%.2f total", it) } ?: "price unknown"
        return notifier.send(
            title = "${listing.brand ?: "Vinted"}: ${listing.title}",
            body = "$totalPart$scorePart (${listing.size ?: "size?"} · ${listing.condition ?: "condition?"})",
            clickUrl = listing.url,
            channelId = LocalAlertNotifier.CHANNEL_BARGAINS,
            notificationId = (listing.id % Int.MAX_VALUE).toInt(),
        )
    }

    fun sendTestNotification(): AlertResult {
        return notifier.send(
            title = "Vinted Scout · Alerts Ready",
            body = "Native Android notifications are active on this device — no external service or token required.",
            channelId = LocalAlertNotifier.CHANNEL_BARGAINS,
            notificationId = 10001,
        )
    }
}
