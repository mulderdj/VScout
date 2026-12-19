package com.example.data.network

import com.example.data.model.ParsedListing
import com.example.domain.PricingEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * Polymorphic JSON parser for Vinted internal API responses.
 * Direct Kotlin port of vinted_scout/parsing.py.
 */
object VintedParser {

    private val ITEM_ID_REGEX = Regex("/items/(\\d+)")

    fun itemIdFrom(urlOrId: String): Long {
        val s = urlOrId.trim()
        if (s.isNotEmpty() && s.all { it.isDigit() }) {
            return s.toLong()
        }
        val match = ITEM_ID_REGEX.find(s)
            ?: throw IllegalArgumentException("Cannot find a Vinted item ID in \"$urlOrId\"")
        return match.groupValues[1].toLong()
    }

    private fun amount(value: Any?): Double? {
        if (value == null || value === JSONObject.NULL || value is Boolean) return null
        val target = if (value is JSONObject) value.opt("amount") else value
        return when (target) {
            is Number -> target.toDouble()
            is String -> target.trim().toDoubleOrNull()
            else -> null
        }
    }

    private fun label(value: Any?): String? {
        if (value == null || value === JSONObject.NULL || value is Boolean) return null
        if (value is JSONObject) {
            for (k in listOf("title", "name", "label", "value")) {
                val candidate = value.opt(k)
                if (candidate is String || candidate is Number) {
                    return label(candidate)
                }
            }
            return null
        }
        if (value is Number) return value.toString()
        if (value is String) return value.trim().ifEmpty { null }
        return null
    }

    private fun longVal(value: Any?): Long? {
        val target = if (value is JSONObject) value.opt("id") else value
        if (target == null || target === JSONObject.NULL || target is Boolean) return null
        return when (target) {
            is Number -> target.toLong()
            is String -> target.trim().toLongOrNull()
            else -> null
        }
    }

    private fun firstNonNull(obj: JSONObject, vararg keys: String): Any? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                return obj.opt(k)
            }
        }
        return null
    }

    private fun currency(obj: JSONObject): String {
        val priceObj = obj.optJSONObject("price")
        val code = priceObj?.optString("currency_code")?.takeIf { it.isNotBlank() }
        if (code != null) return code
        return label(obj.opt("currency")) ?: "EUR"
    }

    private fun truthy(obj: JSONObject, vararg keys: String): Boolean {
        for (k in keys) {
            val v = obj.opt(k)
            when (v) {
                is Boolean -> if (v) return true
                is Number -> if (v.toDouble() != 0.0) return true
                is String -> if (v.equals("true", ignoreCase = true) || v == "1") return true
            }
        }
        return false
    }

    fun itemState(obj: JSONObject): String? {
        if (truthy(obj, "is_sold", "sold", "is_closed")) return "sold"
        if (truthy(obj, "is_hidden", "is_deleted")) return "removed"
        if (truthy(obj, "is_reserved", "reserved")) return "reserved"
        return null
    }

    fun parseItem(obj: JSONObject, domain: String = "fr"): ParsedListing {
        val price = amount(obj.opt("price"))
        val total = amount(obj.opt("total_item_price"))
        var fee = amount(obj.opt("service_fee"))
        if (fee == null && total != null && price != null) {
            fee = PricingEngine.round2(total - price)
        }
        val user = obj.optJSONObject("user")
        val photo = obj.optJSONObject("photo")
        val brandRaw = firstNonNull(obj, "brand_title", "brand", "brand_dto")
        val sizeRaw = firstNonNull(obj, "size_title", "size")
        val statusRaw = firstNonNull(obj, "status", "status_title")
        val id = longVal(obj.opt("id")) ?: throw IllegalArgumentException("Item missing id")
        val urlRaw = obj.optString("url").takeIf { it.isNotBlank() && !obj.isNull("url") }
        val highRes = photo?.optJSONObject("high_resolution")

        return ParsedListing(
            id = id,
            url = urlRaw ?: "https://www.vinted.$domain/items/$id",
            title = label(obj.opt("title")) ?: "",
            brand = label(brandRaw),
            brandId = longVal(obj.opt("brand_id")) ?: (if (brandRaw is JSONObject) longVal(brandRaw) else null),
            catalogId = longVal(obj.opt("catalog_id")),
            sizeLabel = label(sizeRaw),
            sizeId = longVal(obj.opt("size_id")) ?: (if (sizeRaw is JSONObject) longVal(sizeRaw) else null),
            condition = label(statusRaw),
            price = price,
            serviceFee = fee,
            totalPrice = total,
            currency = currency(obj),
            sellerId = longVal(user?.opt("id")) ?: longVal(obj.opt("user_id")),
            sellerLogin = label(user?.opt("login")),
            photoUrl = photo?.optString("url")?.takeIf { it.isNotBlank() && !photo.isNull("url") },
            favourites = longVal(obj.opt("favourite_count"))?.toInt() ?: 0,
            createdAt = longVal(highRes?.opt("timestamp")),
            state = itemState(obj),
        )
    }

    fun parseItems(payload: JSONObject, domain: String = "fr"): List<ParsedListing> {
        val result = mutableListOf<ParsedListing>()
        val itemsArr: JSONArray? = payload.optJSONArray("items")
        if (itemsArr != null) {
            for (i in 0 until itemsArr.length()) {
                val obj = itemsArr.optJSONObject(i) ?: continue
                if (longVal(obj.opt("id")) != null) {
                    result.add(parseItem(obj, domain))
                }
            }
            return result
        }
        val singleItem = payload.optJSONObject("item")
        if (singleItem != null && longVal(singleItem.opt("id")) != null) {
            result.add(parseItem(singleItem, domain))
        }
        return result
    }
}
