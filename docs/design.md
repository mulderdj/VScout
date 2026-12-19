# Vinted Scout — Design

*Date: 2026-12-14 · Owner: DJ · Status: draft for approval*

A self-hosted MCP server that lets Claude find bargains and multi-item bundles from a single seller on Vinted, plus a background watcher that sends phone alerts.

---

## 1. Intent

DJ buys second-hand on Vinted, often several items at once (e.g. pants + shoes + jacket in specific sizes). Two pains:

1. **Is this listing actually cheap?** A listing's price means little without knowing what similar items sell for.
2. **Bundles.** Buying 4 items from 4 sellers means 4 shipping fees. Finding *one* seller who has several of the items in the right sizes is slow by hand.

The tool is used **through Claude** (Claude Desktop / Claude Code / claude.ai) via MCP: "find me a seller with size 128 jeans, size 31 shoes, a size 128 fleece and rain trousers". It also **watches** saved searches and pushes alerts.

### Goals
- Bundle finder for 4+ items from one seller, ranked by coverage and total cost.
- Bargain check: compare a listing to Vinted's own going rate (from data the server has collected).
- Total landed cost (item + buyer protection fee + shipping), and bundle savings.
- Size profiles per person (incl. "also next size up").
- Watcher: saved searches, new-bargain and new-bundle alerts via ntfy, price-drop tracking.
- Local index that grows over time so deep searches run on local data.

### Non-goals (v1)
- Retail/new-price lookup inside the server — Claude does that with its own web search when asked.
- Buying, messaging sellers, making offers, or any logged-in action.
- Countries other than vinted.fr (designed for it, not built).
- Scam detection, image similarity, offer-price suggestions (deferred, §11).

### Anti-goals (failure even if it "works")
- Getting DJ's home IP blocked by Vinted.
- Using or risking DJ's Vinted account.
- Proxy pools, CAPTCHA solvers, fake accounts, or any evasion beyond "look like one normal browser at a human pace".
- Slow back-and-forth with Claude because every tool call hits Vinted live.

---

## 2. Constraints

- **No official API.** Uses the same internal JSON endpoints the website uses. They are undocumented and change; all Vinted-specific code lives in one module.
- **Bot protection:** Cloudflare + DataDome. Checks IP reputation (datacenter IPs get banned fast), TLS fingerprint (plain `requests`/`httpx` → instant 403), headers, behaviour. Consequences:
  - Must run from DJ's home connection → **NAS in Docker**.
  - HTTP via `curl_cffi` with Chrome impersonation.
  - Anonymous session only (cookie bootstrapped from homepage). **Never log in.**
- **Rate:** no published limit. Anecdotal safe zone from a home IP: a few requests/minute. The server must self-regulate and measure (§5).
- **Terms of service:** automated access is a grey area; acceptable only as a low-volume personal tool. Keep it that way.
- DJ's stack: Python, uv, pyproject, Docker on a HexOS NAS (Minisforum N5 Pro), Linux.

---

## 3. Approaches considered

| | Approach | Trade-off |
|---|---|---|
| A | Local stdio MCP server on the laptop | Simplest; no watcher (nothing runs when closed); laptop IP varies. |
| **B ✅** | **MCP server + watcher in Docker on the NAS** | Always on, home IP, local index grows over time, alerts work. Needs remote exposure + auth for claude.ai. |
| C | Thin layer over Firecrawl | No scraper to maintain, but per-call cost, slow, also gets blocked, no real watcher. |

**Chosen: B** (DJ). Development can still run it locally over stdio; the same code runs on the NAS over HTTP.

---

## 4. Architecture

One Python package (`vinted_scout`), one container, one process:

```
            Claude (Desktop / Code / claude.ai)
                         │  MCP (streamable HTTP, auth)   ← stdio for local dev
┌────────────────────────┴───────────────────────────────┐
│ vinted_scout (single process, asyncio)                  │
│                                                         │
│  mcp_server ── tools ──┬── bundles   (matching/ranking) │
│                        ├── pricing   (going rate, cost) │
│                        ├── sizes     (profiles, maps)   │
│                        └── jobs      (background work)  │
│                                 │                       │
│  watcher (scheduler) ───────────┤                       │
│                                 ▼                       │
│  store (SQLite, WAL)  ◄──  vinted client ── limiter ────┼──► vinted.fr
│                                                         │   (curl_cffi, home IP)
│  notifier ──────────────────────────────────────────────┼──► ntfy
└─────────────────────────────────────────────────────────┘
       /data volume: scout.db
```

**Key rule:** *all* Vinted traffic (interactive tools, jobs, watcher) goes through **one** client with **one** shared rate limiter and request budget. That's why it's one process.

Suggested stack (builder may adjust, see §12): Python ≥3.12, uv, official `mcp` Python SDK (FastMCP), `curl_cffi`, stdlib `sqlite3` (or SQLModel if preferred), `pydantic` for tool I/O, `httpx` for ntfy, `pytest`, `ruff`.

---

## 5. Vinted client and rate limiter

### Endpoints (to verify live at build start — they change)
| Purpose | Endpoint (last known) |
|---|---|
| Session cookie | `GET https://www.vinted.fr/` → cookies incl. `access_token_web` |
| Catalog search | `GET /api/v2/catalog/items?search_text&catalog_ids&size_ids&brand_ids&status_ids&price_from&price_to&currency=EUR&order=newest_first&page&per_page=96` |
| Seller wardrobe | `GET /api/v2/users/{id}/items?page&per_page=96` (or `/api/v2/wardrobe/{id}/items`) |
| Seller profile | `GET /api/v2/users/{id}` (rating, review count, last active, location) |
| Single item | `GET /api/v2/items/{id}` (may be restricted; fallback: re-fetch wardrobe page) |
| Filter IDs | catalog tree / size groups / brand search endpoints — discover from the site's own calls |

Before writing our own, **evaluate `vinted-api-wrapper`** (PyPI) and similar: is it maintained, does it use a browser-like TLS stack? Reuse if sound, otherwise borrow endpoint knowledge only.

### Behaviour
- `curl_cffi` session, `impersonate="chrome"`, consistent realistic headers (`Accept-Language: fr-FR`, referer `https://www.vinted.fr/catalog`).
- Bootstrap cookie on start and on 401; one session per process, kept for its lifetime.
- **Adaptive limiter (AIMD):**
  - start interval 25 s ± 30 % jitter;
  - after 30 consecutive clean responses, interval × 0.9, floor 6 s (configurable);
  - on 429 / 403 / challenge page: interval × 2, honour `Retry-After`;
  - 3 blocks within 60 min → **pause all traffic 60 min** + ntfy alert.
- **Hourly budget** (default 120 requests/h). Priority queue: interactive > freshness check > background job > watcher. Watcher yields when budget is low.
- **Request log:** every request → `request_log` (time, endpoint, status, latency, outcome). This is how DJ learns the real limit; expose a summary via the `status` tool.

---

## 6. Data model (SQLite)

- **listings**: id, url, title, brand, brand_id, catalog_id, size_label, size_id, condition (status_id), price, service_fee, total_price, currency, seller_id, photo_url, favourites, created_at_vinted, first_seen, last_seen, gone_at (nullable), gone_reason (sold | removed | unknown), raw_json
- **price_history**: listing_id, ts, price
- **sellers**: id, login, rating, review_count, last_active, city/country, item_count, bundle_discount (if exposed), wardrobe_fetched_at
- **profiles**: name (e.g. "son", "DJ"), sizes per category (Vinted size_ids + human label), include_next_size
- **shopping_lists**: name, items[] = {label, query, catalog_ids, size_ids or profile ref, brand_ids, conditions, max_price}
- **saved_searches**: id, params, interval_min, notify_rules, last_run, newest_seen_id
- **tracked_listings**: listing_id, target_price
- **jobs**: id, kind, params, status, progress, result_json, created, finished
- **request_log**: ts, endpoint, status, latency_ms, outcome

Listings are upserted on every sighting; `gone_at` is set when a freshness check or wardrobe refresh shows the item is no longer available (≈ sold).

---

## 7. Pricing

- **Going rate:** median and IQR of `total_price` for listings with the same catalog_id + brand + size group + condition, seen in the last 60 days, n ≥ 5 (else fall back to dropping brand, then size; report which level was used and n). Listings that went "gone" within 30 days are counted as likely-sold and weighted ×2.
- **Bargain score:** `total_price / going_rate_median` (0.7 = 30 % under the going rate).
- **Total cost:** use the API's total/fee fields where present; otherwise configurable buyer-protection formula. Shipping: configurable default per parcel (`SHIPPING_ESTIMATE_EUR`, default 4.00 — builder verifies typical vinted.fr values).
- **Bundle cost:** sum of items + fees + **one** shipping (verify whether fees apply per item in a bundle) − seller bundle discount if exposed.
- **Retail comparison:** not in the server. Tools return brand + title cleanly so Claude can web-search the new price.

---

## 8. Sizes

- Profiles map a person to Vinted size_ids per category (kids clothing, kids shoes, men's trousers…), set once via tools.
- `include_next_size` adds the next size up (kids growing).
- A small mapping table for human labels: kids "8 ans" ↔ 128 cm ↔ Vinted size_id; EU shoe sizes. Vinted size_ids differ per catalog, so a `lookup_filters` tool resolves them from Vinted.

---

## 9. Bundle algorithm

Input: shopping list (≥2 items, typically 4+), optional profile, mode `auto | index | live`.

1. **Candidates per item:** query local index (listings seen ≤ 7 days, not gone). In `auto`, run a live search (2–3 pages × 96) only for items with thin index coverage.
2. **Candidate sellers:** sellers appearing for ≥ 2 items, ranked by item coverage, then rating. Also include sellers with a large matching-size wardrobe in the relevant category (wardrobe clear-outs are where bundles live).
3. **Wardrobes:** fetch for top K sellers (default 30) whose wardrobe is older than 24 h; match every wardrobe listing against every list item.
4. **Per seller:** best listing per item (lowest total within constraints), coverage, bundle total, savings vs buying each item from the cheapest separate seller (incl. separate shipping), average bargain score, seller score (rating, review count, last active).
5. **Rank:** coverage desc → savings desc → seller score. Partial bundles allowed and labelled (3/4).
6. **Freshness check** top 5 bundles (still available, price unchanged).

**Cost:** index mode ≈ 5–15 requests (seconds). Live 4-item search ≈ 40–70 requests (15–30 min at safe pace). If the estimated request count exceeds what the budget allows now, `find_bundles` **returns a job id immediately** and runs in the background; ntfy on completion.

---

## 10. MCP tools

All tools return compact JSON (Claude-friendly): listing url, title, brand, size, condition, price, total, going-rate, bargain score, seller summary. Keep payloads small — no raw_json.

| Tool | Purpose |
|---|---|
| `search_listings(query, category?, sizes?/profile?, brands?, max_price?, conditions?, live=false)` | Search index (or live) with going-rate + total cost |
| `check_listing(url_or_id)` | One listing: details, going rate, seller score, still available |
| `find_bundles(shopping_list? \| items?, profile?, max_sellers=30, mode="auto")` | Ranked bundles, or `{job_id, eta}` |
| `job_status(job_id)` | Progress / result of background jobs |
| `get_seller(seller_id, shopping_list?)` | Seller profile + wardrobe matches |
| `going_rate(category, brand?, size?, condition?)` | Median / IQR / n / fallback level |
| `lookup_filters(kind, text)` | Resolve category / size / brand to Vinted ids |
| `save_profile`, `list_profiles` | Size profiles |
| `save_shopping_list`, `list_shopping_lists`, `delete_shopping_list` | Shopping lists |
| `watch_search`, `list_watches`, `delete_watch` | Saved searches for the watcher |
| `track_listing`, `untrack_listing` | Price-drop tracking |
| `status()` | Budget used, limiter interval, recent blocks, index size, last watcher run |

---

## 11. Watcher and alerts

- Each saved search runs every `interval_min` (default 15) ± jitter, `order=newest_first`, paging only until `newest_seen_id`.
- Watcher also refreshes coverage for categories/sizes in shopping lists (this is what builds the index).
- Alerts (ntfy, title + price + total + bargain score + link; link opens the Vinted app on phone):
  - new listing with bargain score ≤ threshold (default 0.7) or price ≤ item's `max_price`;
  - **new bundle:** a seller newly covers ≥ 2 items of an active shopping list;
  - tracked listing price drop;
  - limiter pause / repeated blocks;
  - background job finished.
- De-duplicate alerts (never alert twice for the same listing/rule).

### Deferred (not v1)
Scam flags, image similarity, offer-price suggestion, other countries (.nl etc.), relist detection.

---

## 12. Deployment and security

- Dockerfile (uv-based, slim), `docker-compose.yml`, `/data` volume, healthcheck.
- Config via env: `VINTED_DOMAIN=fr`, `DB_PATH`, `RATE_START_S=25`, `RATE_FLOOR_S=6`, `HOURLY_BUDGET=120`, `SHIPPING_ESTIMATE_EUR`, `BUYER_FEE_FIXED_EUR`, `BUYER_FEE_PCT`, `LIVE_LOCK_PATH`, `NTFY_URL`, `NTFY_TOKEN`, `MCP_AUTH_*`, `LOG_LEVEL`.
- Transports: stdio (local dev, Claude Code) and streamable HTTP (NAS).
- Remote access for claude.ai/phone: behind DJ's reverse proxy or a Cloudflare Tunnel, **never unauthenticated**. claude.ai custom connectors support OAuth or authless — builder checks current docs and picks: OAuth via the SDK's auth support / an identity provider, or tunnel-level access control. Claude Code can use a static bearer header.
- No secrets in the repo; `.env.example` only.

---

## 13. Testing

- Capture a handful of real responses once (search page, wardrobe, user, item) as fixtures; scrub personal data.
- Unit tests: limiter (AIMD, budget, pause), pricing (going rate, fallbacks, totals), bundle matcher/ranking, size mapping, watcher dedup.
- Client tests against fixtures via a fake transport — **tests never hit Vinted**.
- `scripts/smoke_live.py`: opt-in, ≤ 5 requests, prints status — run manually from home.

---

## 14. Milestones

1. **M1** Client + limiter + store + `search_listings` / `check_listing` / `status`, stdio. Endpoints verified. *Stop for DJ review.*
2. **M2** Profiles, shopping lists, sizes, `find_bundles` (index + live), jobs.
3. **M3** Watcher, ntfy, tracking, alerts.
4. **M4** Docker, HTTP transport, auth, NAS deploy docs.
5. **M5** Going-rate polish, request-log report.

---

## 15. Decisions log

**Decided by DJ:** bargain check + bundle finder; on-demand *and* watcher with alerts; MCP server; approach B (NAS); 4+ item bundle searches.

**Claude's calls (check these):**
- vinted.fr only for v1.
- Going rate from Vinted data, retail price left to Claude's web search.
- ntfy for alerts.
- Start rate 25 s, floor 6 s, budget 120/h, 3-blocks → 60 min pause.
- K = 30 seller wardrobes per bundle search; wardrobes cached 24 h; index window 7 days for candidates, 60 days for going rate.
- Bargain alert threshold 0.7.
- Shipping default €4 until verified.
- Package name `vinted_scout`.

**Decided in M1 review (2026-12-14):**
- **Own client, not `vinted-api-wrapper`.** Last release 0.3.9 (Jul 2025), no TLS impersonation dependency (assumed plain `requests`, which gets 403 from Cloudflare/DataDome). We borrow endpoint knowledge only.
- **`mcp>=1.2,<2`.** mcp 2.x renamed FastMCP to MCPServer and changed other APIs; stay on 1.x until we choose to migrate.
- **404 rule** *(tightened by the not-found signature rule in the audit round below)*. A 404 means "gone" only when the body is Vinted's own non-empty JSON error object. Any other 404 body (HTML, empty, `{}`, a list, challenge page) is treated as a possible block: it goes through the limiter's block handling and the listing is left untouched. Gone/sold is never inferred from a status code alone; if the item JSON carries its own state flags (sold / closed / hidden / reserved) those decide `gone_reason`. A JSON 404 with no state info gives `gone_reason = unknown`; a reserved item is unavailable but not gone. A later sighting in search results clears `gone_at`/`gone_reason`.
- **Buyer-fee fallback.** `total = price + BUYER_FEE_FIXED_EUR + price x BUYER_FEE_PCT/100` (defaults 0.70 and 5) only when the API gives no total or fee; such results carry `total_is_estimate: true`. To be corrected from probe data.
- **Probe output is never committed.** `out/` and `probe*.txt` are gitignored; real fixtures must be scrubbed (usernames, user ids, cities, photo URLs replaced with fake values).

**Decided in the M1 audit round (2026-12-14):**
- **Probe.** At most 6 requests about 20 s apart: homepage, search, item, a non-existent item id (to learn the not-found format), seller, wardrobe. Item, search and error objects are printed in full with real values (long strings truncated, photo URLs left out). Inside seller objects, strings and ids are redacted; numbers and booleans are kept. Network errors are recorded per step and the report is always printed.
- **What counts as a block.** HTTP 403 or 429; or an actual challenge page: a redirect to captcha-delivery.com, or a page containing a DataDome interstitial (`captcha-delivery.com`, `var dd={`) or Cloudflare interstitial (`<title>Just a moment`, `cf_chl_opt`, "Attention Required! | Cloudflare"). A 200 page over 50 KB is the real site even if it mentions one of these. Mentions of "datadome" or "captcha" alone never make a 200 homepage a block. On JSON endpoints, a 200 that is HTML with such mentions is still a block.
- **5xx.** A 5xx challenge page is a block. Any other 5xx gets backoff (interval doubled, Retry-After honoured) but doesn't count towards the 3-blocks pause.
- **One live process.** An OS file lock (`LIVE_LOCK_PATH`, default `live.lock` next to the DB) decides which process may talk to Vinted. Every other process is index-only and every tool output says so (`index_only`). If the lock becomes free, the next tool call takes it. Whenever a process takes the lock (start-up included), it rebuilds the hourly budget, recent blocks, any active pause, the slowed interval and the next free slot from `request_log`. POSIX only (Linux, macOS, the NAS container).
- **Limiter timing.** A request that is already waiting re-checks pause, budget and Retry-After every time it wakes. After a block or backoff, the doubled interval applies to the very next request, counted from the moment of the block.
- **Missing price.** Stored as NULL, never 0. A later sighting without a price keeps the last known one. Unpriced listings are left out of search ranking and the going rate, and must be left out of alerts (M3).
- **Field shapes.** Brand, size and condition are read whether they arrive as text, a number or an object with a title. Ids are taken from the object when not given separately.
- **Search.** A live search returns exactly what Vinted matched for the query. Only filters Vinted wasn't given (brand and size as text) are applied locally, on those fields. Index search uses SQLite FTS5 on title + brand: accents removed, a plural -s/-x dropped, prefix match, every word must match ("jeans" finds "Jean droit").
- **Not-found signature.** An item is marked gone only when the answer matches the verified not-found signature (HTTP status + top-level JSON fields) learned from the probe. Until the probe has run there is no signature, so no response marks an item gone. A JSON not-found that doesn't match is reported and the listing is left alone. A non-JSON not-found is a possible block. 3 or more not-founds in a row from the same endpoint count as a possible endpoint change: nothing is marked gone, a warning is logged and shown by `status`, until that endpoint answers normally again.
- **Headers.** The homepage bootstrap is sent like a browser page load (`Accept: text/html…`, `Sec-Fetch-Mode: navigate`, no Referer). API calls are sent like the site's own XHR (`Accept: application/json`, catalog Referer, `Sec-Fetch-Mode: cors`).
- **Going rate.** The listing being scored is left out of its own going rate. The reported level names only the filters actually applied.
- **Tool limits.** `search_listings` limit defaults to 20, maximum 50.
- **Session bootstrap.** When calls arrive at the same time, only one fetches the homepage; the others wait for it. After a 401, only one call re-bootstraps.
- **Test guard.** Inside tests, the real transport and curl_cffi raise an error; tests use fake transports only.
- **Sightings and gone state.** A sighting clears the gone state only when the listing appears available (no sold, removed or reserved state). A sighting that shows it as sold or removed (e.g. a wardrobe's sold items) confirms it's gone with that reason and keeps the original gone time.

**Left to the builder:** exact endpoints and field names, reuse vs own client, SQLite access layer, scheduler implementation, auth mechanism for claude.ai, module layout.
