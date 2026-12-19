package com.example.data.network

import com.example.data.model.ProbeReport
import com.example.data.model.ProbeStepInfo
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Safe 6-request Vinted endpoint probe with automatic PII redaction for seller objects
 * and photo URL omission. Direct port of scripts/probe_endpoints.py.
 */
object EndpointProbe {

    private const val MAX_REQUESTS = 6
    private const val LONG_STR = 120
    private val PHOTO_KEY_PARTS = listOf("photo", "image", "thumbnail", "avatar", "picture")
    private val IMAGE_HOST_PARTS = listOf("images", "vinted.net", "cloudfront")
    private val IMAGE_EXTS = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif")
    private val PERSON_PARENTS = setOf("user", "users", "owner", "seller", "buyer", "member", "profile")
    private val PERSON_SAFE_STRINGS = setOf("country_iso_code", "country_code", "locale", "currency", "currency_code")

    private fun isPhotoUrl(v: String): Boolean {
        val low = v.lowercase(Locale.ROOT)
        if (!low.startsWith("http")) return false
        val pathPart = low.substringBefore("?")
        return IMAGE_HOST_PARTS.any { it in low } || IMAGE_EXTS.any { pathPart.endsWith(it) }
    }

    fun redactJson(obj: Any?, key: String = "", inPerson: Boolean = false, depth: Int = 0): Any? {
        if (depth > 25) return "<too deep>"
        val k = key.lowercase(Locale.ROOT)
        if (PHOTO_KEY_PARTS.any { it in k }) return "<photo omitted>"
        return when (obj) {
            is JSONObject -> {
                val childPerson = inPerson || k in PERSON_PARENTS
                val out = JSONObject()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val ck = keys.next()
                    out.put(ck, redactJson(obj.opt(ck), ck, childPerson, depth + 1))
                }
                out
            }
            is JSONArray -> {
                val out = JSONArray()
                val maxItems = if (obj.length() > 0 && obj.opt(0) is JSONObject) 5 else 20
                val count = minOf(obj.length(), maxItems)
                for (i in 0 until count) {
                    out.put(redactJson(obj.opt(i), key, inPerson, depth + 1))
                }
                if (obj.length() > maxItems) {
                    out.put("<+${obj.length() - maxItems} more>")
                }
                out
            }
            is Number -> {
                if (inPerson && k == "id") "<user id>" else obj
            }
            is String -> {
                when {
                    inPerson && k == "id" -> "<user id>"
                    inPerson && k !in PERSON_SAFE_STRINGS && obj.isNotEmpty() -> "<redacted str, ${obj.length} chars>"
                    isPhotoUrl(obj) -> "<photo url omitted>"
                    obj.length > LONG_STR -> obj.take(LONG_STR) + "…(+${obj.length - LONG_STR} chars)"
                    else -> obj
                }
            }
            else -> obj
        }
    }

    suspend fun run(
        client: VintedClient,
        query: String = "jean",
        onStepProgress: (ProbeStepInfo) -> Unit = {},
    ): ProbeReport {
        val domain = client.domain
        val base = client.baseUrl
        val lim = Limiter(startS = 5.0, floorS = 5.0, hourlyBudget = MAX_REQUESTS)
        val steps = mutableListOf<ProbeStepInfo>()
        val jsonSteps = JSONArray()
        val whenStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        var sent = 0
        var blocked = false
        var cookieNames = emptyList<String>()
        var fakeId: Long? = null

        suspend fun runStep(
            name: String,
            path: String,
            params: Map<String, String> = emptyMap(),
            page: Boolean = false,
        ): Triple<JSONObject?, Boolean, Boolean> {
            if (sent >= MAX_REQUESTS) return Triple(null, false, true)
            lim.acquire(Priority.INTERACTIVE)
            sent++
            val t0 = System.nanoTime()
            val resp = try {
                client.rawGet(base + path, params, page)
            } catch (e: Exception) {
                val ms = (System.nanoTime() - t0) / 1_000_000L
                val step = ProbeStepInfo(
                    step = name,
                    path = path,
                    ms = ms,
                    error = "${e::class.simpleName}: ${e.message}".take(300),
                )
                steps.add(step)
                jsonSteps.put(
                    JSONObject()
                        .put("step", name)
                        .put("path", path)
                        .put("ms", ms)
                        .put("error", step.error)
                )
                onStepProgress(step)
                return Triple(null, false, true)
            }
            val ms = (System.nanoTime() - t0) / 1_000_000L
            val parsedUri = runCatching { URI(resp.url) }.getOrNull()
            val finalUrl = parsedUri?.host?.let { "$it${parsedUri.path}" }
            val trimmed = resp.text.trimStart()
            val bodyObj = if (trimmed.startsWith("{")) runCatching { JSONObject(trimmed) }.getOrNull() else null
            val signs = VintedClient.challengeSigns(resp.status, resp.text, resp.url)
            val allMarkers = VintedClient.strongMarkers(resp.text, resp.url) + VintedClient.weakMarkers(resp.text)
            val notCounted = allMarkers.filterNot { it in signs }
            val stepBlocked = resp.status == 403 || resp.status == 429 || signs.isNotEmpty()
            val blockedBecause = when {
                resp.status == 403 || resp.status == 429 -> "HTTP ${resp.status}"
                signs.isNotEmpty() -> signs.joinToString(", ")
                else -> null
            }

            val stepInfo = ProbeStepInfo(
                step = name,
                path = path,
                status = resp.status,
                ms = ms,
                finalUrl = finalUrl,
                contentType = resp.headers["content-type"],
                bytes = resp.text.length,
                retryAfter = resp.headers["retry-after"],
                htmlTitle = if (bodyObj == null) VintedClient.htmlTitle(resp.text) else null,
                challengeMarkersMatched = signs,
                markersNotCounted = notCounted,
                blocked = stepBlocked,
                blockedBecause = blockedBecause,
            )
            steps.add(stepInfo)
            val jsonObj = JSONObject()
                .put("step", name)
                .put("path", path)
                .put("status", resp.status)
                .put("ms", ms)
                .put("final_url", finalUrl)
                .put("content_type", resp.headers["content-type"])
                .put("bytes", resp.text.length)
                .put("blocked", stepBlocked)
            if (bodyObj != null) {
                jsonObj.put("body", redactJson(bodyObj))
            } else {
                jsonObj.put("html_title", stepInfo.htmlTitle)
            }
            if (signs.isNotEmpty()) {
                jsonObj.put("challenge_markers_matched", JSONArray(signs))
            }
            jsonSteps.put(jsonObj)
            onStepProgress(stepInfo)
            return Triple(bodyObj, stepBlocked, false)
        }

        val (_, b1, err1) = runStep("1_home", "/", page = true)
        cookieNames = client.cookieNames()
        blocked = b1
        if (!blocked && !err1) {
            val (searchBody, b2, _) = runStep(
                "2_search",
                "/api/v2/catalog/items",
                mapOf("search_text" to query, "per_page" to "3", "page" to "1", "order" to "newest_first")
            )
            blocked = b2
            if (!blocked) {
                val itemsArr = searchBody?.optJSONArray("items")
                val first = if (itemsArr != null && itemsArr.length() > 0) itemsArr.optJSONObject(0) else null
                if (first != null && first.has("id")) {
                    val (_, b3, _) = runStep("3_item", "/api/v2/items/${first.optLong("id")}")
                    blocked = b3
                }
                if (!blocked) {
                    val ids = mutableListOf<Long>()
                    if (itemsArr != null) {
                        for (i in 0 until itemsArr.length()) {
                            val id = itemsArr.optJSONObject(i)?.optLong("id", -1L) ?: -1L
                            if (id > 0) ids.add(id)
                        }
                    }
                    val probeNfId = (ids.maxOrNull() ?: 98_999_999_999L) + 1_000_000_000L
                    fakeId = probeNfId
                    val (_, b4, _) = runStep("4_not_found", "/api/v2/items/$probeNfId")
                    blocked = b4
                }
                val uid = first?.optJSONObject("user")?.optLong("id", -1L)?.takeIf { it > 0 }
                if (!blocked && uid != null) {
                    val (_, b5, _) = runStep("5_user", "/api/v2/users/$uid")
                    blocked = b5
                    if (!blocked) {
                        val (_, b6, _) = runStep(
                            "6_wardrobe",
                            "/api/v2/users/$uid/items",
                            mapOf("page" to "1", "per_page" to "3")
                        )
                        blocked = b6
                    }
                }
            }
        }

        val fullReportJson = JSONObject()
            .put("domain", domain)
            .put("when", whenStr)
            .put("cookie_names", JSONArray(cookieNames))
            .put("not_found_probe_id", fakeId)
            .put("requests_sent", sent)
            .put("blocked", blocked)
            .put("steps", jsonSteps)

        return ProbeReport(
            domain = domain,
            whenFormatted = whenStr,
            cookieNames = cookieNames,
            notFoundProbeId = fakeId,
            requestsSent = sent,
            blocked = blocked,
            steps = steps,
            rawRedactedJson = fullReportJson.toString(2),
        )
    }
}
