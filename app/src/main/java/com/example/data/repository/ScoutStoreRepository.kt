package com.example.data.repository

import com.example.data.local.ListingEntity
import com.example.data.local.PriceHistoryEntity
import com.example.data.local.RequestLogEntity
import com.example.data.local.ScoutDao
import com.example.data.local.SellerEntity
import com.example.data.model.GoingRate
import com.example.data.model.IndexStats
import com.example.data.model.OutcomeSummary
import com.example.data.model.ParsedListing
import com.example.domain.PricingEngine
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

class ScoutStoreRepository(
    private val dao: ScoutDao,
    val clock: () -> Double = { System.currentTimeMillis() / 1000.0 },
) {
    companion object {
        val GONE_REASONS = setOf("sold", "removed", "unknown")
    }

    val listingsCountFlow: Flow<Int> = dao.observeListingsCount()
    val requestsCountFlow: Flow<Int> = dao.observeRequestsCount()

    /**
     * Insert or update one sighting; returns true if the listing is new.
     * Preserves known price if new sighting has null price.
     * Clears gone state ONLY when sighted as available (state == null).
     */
    suspend fun upsertListing(listing: ParsedListing): Boolean {
        val now = clock()
        val existing = dao.getListing(listing.id)
        val available = listing.state == null
        val mergedPrice = listing.price ?: existing?.price
        val entity = ListingEntity(
            id = listing.id,
            url = listing.url,
            title = listing.title,
            brand = listing.brand,
            brandId = listing.brandId,
            catalogId = listing.catalogId,
            sizeLabel = listing.sizeLabel,
            sizeId = listing.sizeId,
            condition = listing.condition,
            price = mergedPrice,
            serviceFee = listing.serviceFee,
            totalPrice = listing.totalPrice,
            currency = listing.currency,
            sellerId = listing.sellerId,
            sellerLogin = listing.sellerLogin,
            photoUrl = listing.photoUrl,
            favourites = listing.favourites,
            createdAtVinted = listing.createdAt,
            firstSeen = existing?.firstSeen ?: now,
            lastSeen = now,
            goneAt = if (available) null else existing?.goneAt,
            goneReason = if (available) null else existing?.goneReason,
        )
        dao.insertListing(entity)

        if (listing.price != null && (existing == null || existing.price != listing.price)) {
            dao.insertPriceHistory(
                PriceHistoryEntity(
                    listingId = listing.id,
                    ts = now,
                    price = listing.price,
                )
            )
        }
        if (listing.state == "sold" || listing.state == "removed") {
            markGone(listing.id, listing.state)
        }
        return existing == null
    }

    suspend fun getListing(id: Long): ListingEntity? = dao.getListing(id)

    suspend fun getListings(ids: List<Long>): List<ListingEntity> {
        if (ids.isEmpty()) return emptyList()
        return dao.getListingsByIds(ids)
    }

    suspend fun markGone(listingId: Long, reason: String = "unknown") {
        require(reason in GONE_REASONS) { "gone reason must be one of $GONE_REASONS" }
        dao.markGone(listingId, clock(), reason)
    }

    suspend fun priceHistory(listingId: Long): List<Pair<Double, Double>> {
        return dao.getPriceHistory(listingId).map { it.ts to it.price }
    }

    /**
     * Available, priced listings seen recently, cheapest total first.
     * Uses accent-folded, plural-stripped prefix matching over title + brand.
     */
    suspend fun search(
        query: String? = null,
        brand: String? = null,
        size: String? = null,
        maxPrice: Double? = null,
        maxAgeDays: Double = 7.0,
        limit: Int = 20,
    ): List<ListingEntity> {
        val since = clock() - maxAgeDays * 86400.0
        val candidates = dao.getRecentAvailableListings(since)
        val terms = PricingEngine.queryTerms(query)
        val foldedBrand = PricingEngine.fold(brand)
        val foldedSize = PricingEngine.fold(size)

        return candidates.asSequence()
            .filter { row ->
                PricingEngine.matchesFtsTerms(row.title, row.brand, terms)
            }
            .filter { row ->
                foldedBrand.isEmpty() || PricingEngine.fold(row.brand).contains(foldedBrand)
            }
            .filter { row ->
                foldedSize.isEmpty() || PricingEngine.fold(row.sizeLabel).contains(foldedSize)
            }
            .filter { row ->
                maxPrice == null || (row.price != null && row.price <= maxPrice)
            }
            .take(limit)
            .toList()
    }

    /**
     * Median/IQR of total price over priced listings, leaving out `excludeId`.
     * Fallback hierarchy: drop condition, then brand, then size.
     */
    suspend fun goingRate(
        catalogId: Long?,
        brand: String?,
        sizeLabel: String?,
        condition: String? = null,
        days: Int = 60,
        minN: Int = 5,
        excludeId: Long? = null,
    ): GoingRate? {
        if (catalogId == null) return null
        val levels = listOf(
            Triple(brand, sizeLabel, condition),
            Triple(brand, sizeLabel, null),
            Triple(null, sizeLabel, null),
            Triple(null, null, null),
        )
        val now = clock()
        val since = now - days * 86400.0
        val cutoff30d = now - 30.0 * 86400.0
        val seenKeys = HashSet<List<String>>()

        for ((b, s, c) in levels) {
            val activeKeys = buildList {
                if (!b.isNullOrBlank()) add("brand")
                if (!s.isNullOrBlank()) add("size")
                if (!c.isNullOrBlank()) add("condition")
            }
            if (!seenKeys.add(activeKeys)) continue

            val rows = dao.getGoingRateSamples(
                since = since,
                catalogId = catalogId,
                excludeId = excludeId,
                brand = b?.takeIf { it.isNotBlank() },
                sizeLabel = s?.takeIf { it.isNotBlank() },
                condition = c?.takeIf { it.isNotBlank() },
            )
            if (rows.size < minN) continue

            val levelName = (listOf("catalog") + activeKeys).joinToString("+")
            return PricingEngine.computeGoingRate(rows, cutoff30d, levelName)
        }
        return null
    }

    suspend fun upsertSeller(seller: SellerEntity) = dao.upsertSeller(seller)

    suspend fun getSeller(id: Long): SellerEntity? = dao.getSeller(id)

    suspend fun logRequest(endpoint: String, status: Int, latencyMs: Int, outcome: String) {
        dao.insertRequestLog(
            RequestLogEntity(
                ts = clock(),
                endpoint = endpoint,
                status = status,
                latencyMs = latencyMs,
                outcome = outcome,
            )
        )
    }

    suspend fun requestLogSince(since: Double): List<Pair<Double, String>> {
        return dao.getRequestLogSince(since).map { it.ts to it.outcome }
    }

    suspend fun requestSummary(hours: Double = 24.0): List<OutcomeSummary> {
        val since = clock() - hours * 3600.0
        return dao.getRequestSummary(since).map {
            OutcomeSummary(
                outcome = it.outcome,
                count = it.count,
                avgMs = (it.avgMs ?: 0.0).roundToInt(),
            )
        }
    }

    suspend fun stats(): IndexStats {
        return IndexStats(
            listings = dao.countListings(),
            active = dao.countActiveListings(),
            sellers = dao.countSellers(),
            requestsLogged = dao.countRequests(),
        )
    }

    /**
     * Loads the bundled vinted_scout fixture records + comparable items so the user can
     * immediately inspect local search, going-rate fallback levels, and bargain scores offline.
     */
    suspend fun seedBundledFixture(domain: String = "fr"): Int {
        val samples = listOf(
            ParsedListing(
                id = 1001L,
                url = "https://www.vinted.$domain/items/1001-jean-droit",
                title = "Jean droit 128",
                brand = "Zara",
                brandId = 12L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Très bon état",
                price = 6.0,
                serviceFee = 1.05,
                totalPrice = 7.05,
                currency = "EUR",
                sellerId = 55L,
                sellerLogin = "anna",
                photoUrl = null,
                favourites = 3,
                createdAt = null,
            ),
            ParsedListing(
                id = 1002L,
                url = "https://www.vinted.$domain/items/1002-pantalon-de-pluie",
                title = "Pantalon de pluie 128",
                brand = "Decathlon",
                brandId = 24L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Neuf sans étiquette",
                price = 9.0,
                serviceFee = null,
                totalPrice = null,
                currency = "EUR",
                sellerId = 55L,
                sellerLogin = "anna",
                photoUrl = null,
                favourites = 5,
                createdAt = null,
            ),
            ParsedListing(
                id = 1003L,
                url = "https://www.vinted.$domain/items/1003-jean-slim",
                title = "Jean slim 128",
                brand = "Zara",
                brandId = 12L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Bon état",
                price = 4.5,
                serviceFee = null,
                totalPrice = null,
                currency = "EUR",
                sellerId = 77L,
                sellerLogin = "bob",
                photoUrl = null,
                favourites = 8,
                createdAt = null,
            ),
            ParsedListing(
                id = 1004L,
                url = "https://www.vinted.$domain/items/1004-jean-regular",
                title = "Jean regular 8 ans",
                brand = "Zara",
                brandId = 12L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Très bon état",
                price = 8.5,
                serviceFee = 1.13,
                totalPrice = 9.63,
                currency = "EUR",
                sellerId = 88L,
                sellerLogin = "claire_m",
                photoUrl = null,
                favourites = 4,
                createdAt = null,
            ),
            ParsedListing(
                id = 1005L,
                url = "https://www.vinted.$domain/items/1005-jean-brut",
                title = "Jean brut stretch 128",
                brand = "Zara",
                brandId = 12L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Très bon état",
                price = 9.0,
                serviceFee = 1.15,
                totalPrice = 10.15,
                currency = "EUR",
                sellerId = 91L,
                sellerLogin = "lucas_v",
                photoUrl = null,
                favourites = 2,
                createdAt = null,
            ),
            ParsedListing(
                id = 1006L,
                url = "https://www.vinted.$domain/items/1006-jean-cargo",
                title = "Jean cargo kaki 8 ans",
                brand = "Zara",
                brandId = 12L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Bon état",
                price = 10.0,
                serviceFee = 1.20,
                totalPrice = 11.20,
                currency = "EUR",
                sellerId = 95L,
                sellerLogin = "nina_kids",
                photoUrl = null,
                favourites = 6,
                createdAt = null,
            ),
            ParsedListing(
                id = 1007L,
                url = "https://www.vinted.$domain/items/1007-polaire-zippee",
                title = "Polaire zippée chaude 128",
                brand = "Quechua",
                brandId = 31L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Très bon état",
                price = 5.0,
                serviceFee = 0.95,
                totalPrice = 5.95,
                currency = "EUR",
                sellerId = 55L,
                sellerLogin = "anna",
                photoUrl = null,
                favourites = 11,
                createdAt = null,
            ),
            ParsedListing(
                id = 1008L,
                url = "https://www.vinted.$domain/items/1008-jean-droit-zara",
                title = "Jean droit bleu 128 cm",
                brand = "Zara",
                brandId = 12L,
                catalogId = 1194L,
                sizeLabel = "8 ans / 128 cm",
                sizeId = 1500L,
                condition = "Très bon état",
                price = 9.5,
                serviceFee = 1.18,
                totalPrice = 10.68,
                currency = "EUR",
                sellerId = 102L,
                sellerLogin = "sophie_b",
                photoUrl = null,
                favourites = 1,
                createdAt = null,
                state = "sold",
            ),
        )
        var added = 0
        for (item in samples) {
            if (upsertListing(item)) added++
        }
        dao.upsertSeller(
            SellerEntity(
                id = 55L,
                login = "anna",
                rating = 4.95,
                reviewCount = 142,
                lastActive = "2h ago",
                city = "Lyon",
                country = "FR",
                itemCount = 38,
            )
        )
        dao.upsertSeller(
            SellerEntity(
                id = 77L,
                login = "bob",
                rating = 4.8,
                reviewCount = 54,
                lastActive = "5h ago",
                city = "Nantes",
                country = "FR",
                itemCount = 19,
            )
        )
        return added
    }
}
