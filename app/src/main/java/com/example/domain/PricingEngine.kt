package com.example.domain

import com.example.data.local.GoingRateRow
import com.example.data.model.GoingRate
import com.example.data.model.TotalCostResult
import java.text.Normalizer
import kotlin.math.floor
import kotlin.math.round

object PricingEngine {

    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WORD_REGEX = Regex("[\\p{L}\\p{N}_]+")

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    /**
     * Fallback vinted.fr buyer-protection fee: fixed + pct% of price.
     * Used only when the API gives no service fee / total.
     */
    fun buyerFeeEstimate(price: Double, fixed: Double = 0.70, pct: Double = 5.0): Double {
        return round2(fixed + price * pct / 100.0)
    }

    /**
     * Computes (item + buyer fee, isEstimate). Excludes shipping.
     * Returns (null, false) when the price is unknown.
     */
    fun totalCost(
        price: Double?,
        serviceFee: Double?,
        totalPrice: Double?,
        fixed: Double = 0.70,
        pct: Double = 5.0,
    ): TotalCostResult {
        if (price == null && (totalPrice == null || totalPrice == 0.0)) {
            return TotalCostResult(null, false)
        }
        if (totalPrice != null && totalPrice > 0.0) {
            return TotalCostResult(round2(totalPrice), false)
        }
        if (price == null) {
            return TotalCostResult(null, false)
        }
        if (serviceFee != null) {
            return TotalCostResult(round2(price + serviceFee), false)
        }
        return TotalCostResult(round2(price + buyerFeeEstimate(price, fixed, pct)), true)
    }

    fun bargainScore(total: Double?, goingRate: GoingRate?): Double? {
        if (total == null || goingRate == null || goingRate.median <= 0.0) return null
        return round2(total / goingRate.median)
    }

    /**
     * Computes weighted median and quartiles (p25, p75) matching Python statistics.median / quantiles(n=4).
     * Listings gone within 30 days count double (likely sold).
     */
    fun computeGoingRate(
        rows: List<GoingRateRow>,
        cutoff30d: Double,
        level: String,
    ): GoingRate {
        val weighted = ArrayList<Double>(rows.size * 2)
        for (r in rows) {
            weighted.add(r.effectivePrice)
            if (r.goneAt != null && r.goneAt >= cutoff30d) {
                weighted.add(r.effectivePrice)
            }
        }
        weighted.sort()
        val med = median(weighted)
        val (p25, p75) = if (weighted.size >= 2) {
            exclusiveQuartile(weighted, 1) to exclusiveQuartile(weighted, 3)
        } else {
            weighted[0] to weighted[0]
        }
        return GoingRate(
            median = round2(med),
            p25 = round2(p25),
            p75 = round2(p75),
            n = rows.size,
            level = level,
        )
    }

    private fun median(sorted: List<Double>): Double {
        val n = sorted.size
        val mid = n / 2
        return if (n % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    /**
     * Matches Python statistics.quantiles(data, n=4, method='exclusive').
     */
    private fun exclusiveQuartile(sorted: List<Double>, qIndex: Int): Double {
        val n = sorted.size
        val m = n + 1
        val pos = qIndex * m / 4.0
        val idx = floor(pos).toInt()
        val frac = pos - idx
        return when {
            idx <= 0 -> sorted.first()
            idx >= n -> sorted.last()
            else -> sorted[idx - 1] + frac * (sorted[idx] - sorted[idx - 1])
        }
    }

    /**
     * Lowercase and strip accents ("Été" -> "ete").
     */
    fun fold(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD)
        return DIACRITICS.replace(decomposed, "")
    }

    /**
     * Tokenizes query words: accent-folded, drops trailing plural -s / -x for words > 3 chars
     * unless ending in "ss" ("jeans" -> "jean").
     */
    fun queryTerms(text: String?): List<String> {
        val folded = fold(text)
        if (folded.isEmpty()) return emptyList()
        return WORD_REGEX.findAll(folded).map { match ->
            var w = match.value
            if (w.length > 3 && (w.endsWith('s') || w.endsWith('x')) && !w.endsWith("ss")) {
                w = w.dropLast(1)
            }
            w
        }.toList()
    }

    /**
     * Prefix match every query term against words in (title + brand), matching store.py's FTS5 semantics.
     */
    fun matchesFtsTerms(title: String, brand: String?, terms: List<String>): Boolean {
        if (terms.isEmpty()) return true
        val haystackWords = WORD_REGEX.findAll(fold("$title ${brand.orEmpty()}"))
            .map { it.value }
            .toList()
        return terms.all { term -> haystackWords.any { word -> word.startsWith(term) } }
    }
}
