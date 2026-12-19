package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.model.ScoutConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.tokensDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vinted_scout_tokens_prefs"
)

/**
 * Local in-app persistence for optional remote/session tokens and Scout configuration parameters.
 * Falls back to BuildConfig defaults populated from .env / .env.example when unset.
 */
class TokensPreferencesRepository(private val context: Context) {

    private object Keys {
        val VINTED_DOMAIN = stringPreferencesKey("vinted_domain")
        val RATE_START_S = doublePreferencesKey("rate_start_s")
        val RATE_FLOOR_S = doublePreferencesKey("rate_floor_s")
        val HOURLY_BUDGET = intPreferencesKey("hourly_budget")
        val SHIPPING_ESTIMATE_EUR = doublePreferencesKey("shipping_estimate_eur")
        val BUYER_FEE_FIXED_EUR = doublePreferencesKey("buyer_fee_fixed_eur")
        val BUYER_FEE_PCT = doublePreferencesKey("buyer_fee_pct")
        val MCP_BEARER_TOKEN = stringPreferencesKey("mcp_bearer_token")
        val CUSTOM_COOKIE_HEADER = stringPreferencesKey("custom_cookie_header")
    }

    private fun buildDefaults(): ScoutConfig {
        fun envDouble(raw: String, fallback: Double): Double =
            raw.trim().toDoubleOrNull() ?: fallback

        fun envInt(raw: String, fallback: Int): Int =
            raw.trim().toDoubleOrNull()?.toInt() ?: fallback

        fun envText(raw: String): String {
            val cleaned = raw.trim().trim('"')
            return if (cleaned.equals("NOT_SET", ignoreCase = true)) "" else cleaned
        }

        return ScoutConfig(
            domain = envText(BuildConfig.VINTED_DOMAIN).ifEmpty { "fr" },
            rateStartS = envDouble(BuildConfig.RATE_START_S, 25.0),
            rateFloorS = envDouble(BuildConfig.RATE_FLOOR_S, 6.0),
            hourlyBudget = envInt(BuildConfig.HOURLY_BUDGET, 120),
            shippingEstimateEur = envDouble(BuildConfig.SHIPPING_ESTIMATE_EUR, 4.0),
            feeFixedEur = envDouble(BuildConfig.BUYER_FEE_FIXED_EUR, 0.70),
            feePct = envDouble(BuildConfig.BUYER_FEE_PCT, 5.0),
            mcpBearerToken = "",
            customCookieHeader = "",
        )
    }

    val configFlow: Flow<ScoutConfig> = context.tokensDataStore.data.map { prefs ->
        val defaults = buildDefaults()
        ScoutConfig(
            domain = prefs[Keys.VINTED_DOMAIN] ?: defaults.domain,
            rateStartS = prefs[Keys.RATE_START_S] ?: defaults.rateStartS,
            rateFloorS = prefs[Keys.RATE_FLOOR_S] ?: defaults.rateFloorS,
            hourlyBudget = prefs[Keys.HOURLY_BUDGET] ?: defaults.hourlyBudget,
            shippingEstimateEur = prefs[Keys.SHIPPING_ESTIMATE_EUR] ?: defaults.shippingEstimateEur,
            feeFixedEur = prefs[Keys.BUYER_FEE_FIXED_EUR] ?: defaults.feeFixedEur,
            feePct = prefs[Keys.BUYER_FEE_PCT] ?: defaults.feePct,
            mcpBearerToken = prefs[Keys.MCP_BEARER_TOKEN] ?: defaults.mcpBearerToken,
            customCookieHeader = prefs[Keys.CUSTOM_COOKIE_HEADER] ?: defaults.customCookieHeader,
        )
    }

    suspend fun currentConfig(): ScoutConfig = configFlow.first()

    suspend fun saveConfig(config: ScoutConfig) {
        context.tokensDataStore.edit { prefs ->
            prefs[Keys.VINTED_DOMAIN] = config.domain.trim().lowercase().ifEmpty { "fr" }
            prefs[Keys.RATE_START_S] = config.rateStartS.coerceIn(1.0, 300.0)
            prefs[Keys.RATE_FLOOR_S] = config.rateFloorS.coerceIn(1.0, config.rateStartS.coerceAtLeast(1.0))
            prefs[Keys.HOURLY_BUDGET] = config.hourlyBudget.coerceIn(1, 600)
            prefs[Keys.SHIPPING_ESTIMATE_EUR] = config.shippingEstimateEur.coerceAtLeast(0.0)
            prefs[Keys.BUYER_FEE_FIXED_EUR] = config.feeFixedEur.coerceAtLeast(0.0)
            prefs[Keys.BUYER_FEE_PCT] = config.feePct.coerceIn(0.0, 50.0)
            prefs[Keys.MCP_BEARER_TOKEN] = config.mcpBearerToken.trim()
            prefs[Keys.CUSTOM_COOKIE_HEADER] = config.customCookieHeader.trim()
        }
    }

    suspend fun resetToDefaults(): ScoutConfig {
        context.tokensDataStore.edit { it.clear() }
        return buildDefaults()
    }
}
