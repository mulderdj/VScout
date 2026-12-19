# Vinted Scout (Android)

Native Android (Kotlin + Jetpack Compose) Vinted bargain finder with a local Room index, going-rate & bargain-score analytics, adaptive AIMD rate limiting, safe endpoint probing, and native Android notifications.

## Features
- **Scout (Index & Live Search):** Accent- and plural-insensitive local Room search (free & instant) plus rate-limited live Vinted catalog lookups with brand, size, and max-price filters.
- **Going-Rate & Bargain Score:** Computes 60-day median and IQR (P25–P75) with automatic fallback levels (`catalog+brand+size+condition` → `catalog+brand+size` → `catalog+size` → `catalog`) and 2× weighting for recently sold items.
- **Check Listing:** Verify live availability, price history, seller summary, and trigger native Android notifications directly on your device.
- **Status & Safe Probe:** Live AIMD rate-limiter telemetry (interval, hourly budget, block pause) and a 6-step redacted endpoint probe.
- **Tokens & Config:** Configure domain, buyer-fee/shipping estimates, limiter settings, optional remote bearer token, and test native Android notifications locally via Preferences DataStore.

## Building
Requires JDK 21 and Android SDK 36.

```bash
./gradlew assembleDebug
```

The GitHub Actions workflow in `.github/workflows/android-build.yml` automatically builds and uploads `app-debug.apk` on pushes, pull requests, and manual runs.
