package com.example.data.network

import com.example.data.repository.ScoutStoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max

open class ClientException(message: String, cause: Throwable? = null) : Exception(message, cause)
class BlockedException(message: String) : ClientException(message)
class NotFoundException(message: String) : ClientException(message)
class UnverifiedNotFoundException(message: String) : ClientException(message)
class SuspectEndpointChangeException(message: String) : ClientException(message)

data class NotFoundSignature(
    val status: Int,
    val fields: Map<String, Any?>,
) {
    init {
        require(fields.isNotEmpty()) { "A not-found signature needs at least one JSON field to match" }
    }

    fun matches(status: Int, body: JSONObject?): Boolean {
        if (status != this.status || body == null) return false
        return fields.all { (k, v) -> body.has(k) && body.opt(k) == v }
    }
}

data class HttpRawResponse(
    val status: Int,
    val text: String,
    val headers: Map<String, String>,
    val url: String,
)

class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host
        val existing = store.getOrPut(host) { mutableListOf() }
        synchronized(existing) {
            for (c in cookies) {
                existing.removeAll { it.name == c.name }
                if (c.expiresAt > System.currentTimeMillis()) {
                    existing.add(c)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val result = mutableListOf<Cookie>()
        for ((host, list) in store) {
            if (url.host == host || url.host.endsWith(".$host")) {
                synchronized(list) {
                    list.removeAll { it.expiresAt <= now }
                    result.addAll(list)
                }
            }
        }
        return result
    }

    fun cookieNames(): List<String> {
        return store.values.flatMap { list ->
            synchronized(list) { list.map { it.name } }
        }.distinct().sorted()
    }

    fun clear() {
        store.clear()
    }
}

/**
 * Anonymous Vinted HTTP client with challenge/block detection, single-flight session bootstrap,
 * and endpoint-change not-found streak guard.
 * Direct Kotlin port of vinted_scout/client.py.
 */
class VintedClient(
    private val limiter: Limiter,
    private val store: ScoutStoreRepository,
    domain: String = "fr",
    var notFoundSignature: NotFoundSignature? = null,
) {
    companion object {
        const val REAL_PAGE_MIN_BYTES = 50_000
        const val SUSPECT_NOT_FOUND_STREAK = 3

        val STRONG_MARKERS = listOf(
            "datadome-interstitial" to "captcha-delivery.com",
            "datadome-dd-object" to "var dd={",
            "cloudflare-just-a-moment" to "<title>just a moment",
            "cloudflare-challenge" to "cf_chl_opt",
            "cloudflare-block" to "attention required! | cloudflare",
        )
        val WEAK_MARKERS = listOf("datadome", "captcha", "cf-chl", "access denied")

        private val TITLE_REGEX = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val DIGITS_REGEX = Regex("\\d+")

        fun strongMarkers(text: String, url: String = ""): List<String> {
            val head = text.take(20_000).lowercase(Locale.ROOT)
            val found = STRONG_MARKERS.filter { (_, needle) -> needle in head }
                .map { it.first }
                .toMutableList()
            val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
            if (host.endsWith("captcha-delivery.com")) {
                found.add(0, "datadome-redirect")
            }
            return found
        }

        fun weakMarkers(text: String): List<String> {
            val head = text.take(20_000).lowercase(Locale.ROOT)
            return WEAK_MARKERS.filter { it in head }
        }

        fun challengeSigns(status: Int, text: String, url: String = ""): List<String> {
            val found = strongMarkers(text, url)
            if ("datadome-redirect" in found) return found
            if (status == 200 && text.length >= REAL_PAGE_MIN_BYTES) return emptyList()
            return found
        }

        fun htmlTitle(text: String): String? {
            val m = TITLE_REGEX.find(text.take(20_000)) ?: return null
            return m.groupValues[1].trim().take(120).ifEmpty { null }
        }

        fun parseRetryAfter(headers: Map<String, String>): Double? {
            val v = headers["retry-after"]?.trim().orEmpty()
            if (v.isEmpty()) return null
            v.toDoubleOrNull()?.let { return max(0.0, it) }
            return runCatching {
                val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }
                val ts = fmt.parse(v)?.time ?: return null
                max(0.0, (ts - System.currentTimeMillis()) / 1000.0)
            }.getOrNull()
        }
    }

    val cookieJar = InMemoryCookieJar()
    private val httpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile var domain: String = domain
        private set
    @Volatile var customCookieHeader: String = ""
        private set
    @Volatile var endpointWarning: String? = null
        private set

    private var ready = false
    private var sessionGen = 0
    private val bootMutex = Mutex()
    private val nfStreak = ConcurrentHashMap<String, Int>()

    val baseUrl: String
        get() = "https://www.vinted.$domain"

    fun updateSettings(newDomain: String, newCustomCookie: String) {
        val cleanedDomain = newDomain.trim().lowercase(Locale.ROOT).ifEmpty { "fr" }
        if (cleanedDomain != domain) {
            domain = cleanedDomain
            ready = false
            cookieJar.clear()
        }
        customCookieHeader = newCustomCookie.trim()
    }

    fun clearSession() {
        cookieJar.clear()
        ready = false
    }

    fun cookieNames(): List<String> {
        val jarNames = cookieJar.cookieNames()
        if (customCookieHeader.isBlank()) return jarNames
        val customNames = customCookieHeader.split(";")
            .mapNotNull { part -> part.substringBefore("=").trim().takeIf { it.isNotEmpty() } }
        return (jarNames + customNames).distinct().sorted()
    }

    suspend fun rawGet(
        url: String,
        params: Map<String, String> = emptyMap(),
        page: Boolean = false,
    ): HttpRawResponse = withContext(Dispatchers.IO) {
        val parsed = url.toHttpUrlOrNull() ?: throw ClientException("Invalid URL: $url")
        val httpUrl = parsed.newBuilder().apply {
            for ((k, v) in params) {
                addQueryParameter(k, v)
            }
        }.build()

        val reqBuilder = Request.Builder()
            .url(httpUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept-Language", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7")

        if (page) {
            reqBuilder
                .header(
                    "Accept",
                    "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
                )
                .header("Sec-Fetch-Dest", "document")
                .header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Site", "none")
                .header("Sec-Fetch-User", "?1")
                .header("Upgrade-Insecure-Requests", "1")
        } else {
            reqBuilder
                .header("Accept", "application/json, text/plain, */*")
                .header("Referer", "$baseUrl/catalog")
                .header("Sec-Fetch-Dest", "empty")
                .header("Sec-Fetch-Mode", "cors")
                .header("Sec-Fetch-Site", "same-origin")
        }

        if (customCookieHeader.isNotBlank()) {
            reqBuilder.header("Cookie", customCookieHeader)
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyText = resp.body?.string().orEmpty()
            val headerMap = mutableMapOf<String, String>()
            for (name in resp.headers.names()) {
                headerMap[name.lowercase(Locale.ROOT)] = resp.headers[name].orEmpty()
            }
            HttpRawResponse(
                status = resp.code,
                text = bodyText,
                headers = headerMap,
                url = resp.request.url.toString(),
            )
        }
    }

    private suspend fun fetch(
        url: String,
        params: Map<String, String>,
        endpoint: String,
        prio: Priority,
        wantJson: Boolean,
        page: Boolean = false,
    ): HttpRawResponse {
        limiter.acquire(prio)
        val t0 = System.nanoTime()
        val r = try {
            rawGet(url, params, page)
        } catch (e: Exception) {
            val ms = ((System.nanoTime() - t0) / 1_000_000L).toInt()
            store.logRequest(endpoint, 0, ms, "error")
            throw ClientException("Network error: ${e.message}", e)
        }
        val ms = ((System.nanoTime() - t0) / 1_000_000L).toInt()
        val retryAfter = parseRetryAfter(r.headers)
        val trimmed = r.text.trimStart()
        val isJson = trimmed.startsWith("{") || trimmed.startsWith("[")
        val signs = if (isJson) emptyList() else challengeSigns(r.status, r.text, r.url)

        if (
            r.status == 403 || r.status == 429 ||
            signs.isNotEmpty() ||
            (wantJson && r.status == 200 && !isJson && weakMarkers(r.text).isNotEmpty())
        ) {
            limiter.recordBlock(retryAfter)
            store.logRequest(endpoint, r.status, ms, "blocked")
            val why = if (signs.isNotEmpty()) signs.joinToString(", ") else "challenge"
            throw BlockedException("$endpoint: HTTP ${r.status} ($why); backing off")
        }
        if (r.status >= 500) {
            limiter.recordBackoff(retryAfter)
            store.logRequest(endpoint, r.status, ms, "server_error")
            throw ClientException("$endpoint: HTTP ${r.status} (server error); backing off")
        }
        val family = DIGITS_REGEX.replace(endpoint, "{id}")
        val bodyObj: JSONObject? = if (trimmed.startsWith("{")) {
            runCatching { JSONObject(trimmed) }.getOrNull()
        } else null

        if (r.status == 404 || (notFoundSignature?.matches(r.status, bodyObj) == true)) {
            handleNotFound(endpoint, family, r.status, bodyObj, ms)
        }
        if (r.status == 401) {
            store.logRequest(endpoint, 401, ms, "auth")
            return r
        }
        if (r.status >= 400) {
            store.logRequest(endpoint, r.status, ms, "error")
            throw ClientException("$endpoint: HTTP ${r.status}")
        }
        limiter.recordOk()
        store.logRequest(endpoint, r.status, ms, "ok")
        val prevStreak = nfStreak.remove(family) ?: 0
        if (prevStreak >= SUSPECT_NOT_FOUND_STREAK) {
            endpointWarning = null
        }
        return r
    }

    private suspend fun handleNotFound(
        endpoint: String,
        family: String,
        status: Int,
        body: JSONObject?,
        ms: Int,
    ): Nothing {
        if (body == null || body.length() == 0) {
            limiter.recordBlock(null)
            store.logRequest(endpoint, status, ms, "blocked")
            throw BlockedException("$endpoint: HTTP $status with non-Vinted body (possible block)")
        }
        limiter.recordOk()
        val streak = (nfStreak[family] ?: 0) + 1
        nfStreak[family] = streak
        if (streak >= SUSPECT_NOT_FOUND_STREAK) {
            endpointWarning =
                "$streak not-found answers in a row from $family: possible endpoint change, nothing marked gone"
            store.logRequest(endpoint, status, ms, "not_found_suspect")
            throw SuspectEndpointChangeException(endpointWarning!!)
        }
        val sig = notFoundSignature
        if (sig == null || !sig.matches(status, body)) {
            store.logRequest(endpoint, status, ms, "not_found_unverified")
            throw UnverifiedNotFoundException(
                "$endpoint: HTTP $status not-found answer does not match verified signature; listing unchanged"
            )
        }
        store.logRequest(endpoint, status, ms, "not_found")
        throw NotFoundException(endpoint)
    }

    suspend fun bootstrap(prio: Priority = Priority.INTERACTIVE) {
        ready = false
        fetch("$baseUrl/", emptyMap(), "bootstrap", prio, wantJson = false, page = true)
        sessionGen += 1
        ready = true
    }

    private suspend fun ensureSession(prio: Priority, staleGen: Int? = null) {
        bootMutex.withLock {
            if (ready && (staleGen == null || sessionGen != staleGen)) return
            bootstrap(prio)
        }
    }

    suspend fun getJson(
        path: String,
        params: Map<String, String> = emptyMap(),
        prio: Priority = Priority.INTERACTIVE,
    ): JSONObject {
        if (!ready) {
            ensureSession(prio)
        }
        for (attempt in 0..1) {
            val gen = sessionGen
            val r = fetch(baseUrl + path, params, path.substringBefore("?"), prio, wantJson = true)
            if (r.status == 401 && attempt == 0) {
                ensureSession(prio, staleGen = gen)
                continue
            }
            if (r.status == 401) {
                throw ClientException("$path: still unauthorized after re-bootstrap")
            }
            return try {
                val trimmed = r.text.trimStart()
                if (trimmed.startsWith("[")) {
                    JSONObject().put("items", JSONArray(trimmed))
                } else {
                    JSONObject(trimmed)
                }
            } catch (e: Exception) {
                throw ClientException("$path: response was not valid JSON", e)
            }
        }
        throw ClientException("Unexpected client state")
    }

    suspend fun search(params: Map<String, String>, prio: Priority = Priority.INTERACTIVE): JSONObject {
        val merged = linkedMapOf(
            "order" to "newest_first",
            "per_page" to "96",
            "page" to "1",
            "currency" to "EUR",
        )
        merged.putAll(params)
        return getJson("/api/v2/catalog/items", merged, prio)
    }

    suspend fun item(itemId: Long, prio: Priority = Priority.INTERACTIVE): JSONObject {
        return getJson("/api/v2/items/$itemId", emptyMap(), prio)
    }

    suspend fun user(userId: Long, prio: Priority = Priority.INTERACTIVE): JSONObject {
        return getJson("/api/v2/users/$userId", emptyMap(), prio)
    }

    suspend fun wardrobe(userId: Long, page: Int = 1, prio: Priority = Priority.JOB): JSONObject {
        return getJson(
            "/api/v2/users/$userId/items",
            mapOf("page" to page.toString(), "per_page" to "96"),
            prio
        )
    }
}
