package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ScoutDatabase
import com.example.data.local.TokensPreferencesRepository
import com.example.data.model.CheckListingResult
import com.example.data.model.CompactListing
import com.example.data.model.ProbeReport
import com.example.data.model.ProbeStepInfo
import com.example.data.model.ScoutConfig
import com.example.data.model.SearchResponse
import com.example.data.model.StatusSnapshot
import com.example.data.notifications.AlertResult
import com.example.data.notifications.LocalAlertNotifier
import com.example.data.repository.ScoutStoreRepository
import com.example.domain.ScoutService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.SecureRandom

data class SearchUiState(
    val query: String = "",
    val brand: String = "",
    val size: String = "",
    val maxPriceText: String = "",
    val liveMode: Boolean = false,
    val showFilters: Boolean = false,
    val isLoading: Boolean = false,
    val response: SearchResponse = SearchResponse(results = emptyList()),
    val totalIndexedCount: Int = 0,
)

data class CheckUiState(
    val inputUrlOrId: String = "",
    val isLoading: Boolean = false,
    val result: CheckListingResult? = null,
)

data class StatusUiState(
    val isLoading: Boolean = false,
    val snapshot: StatusSnapshot? = null,
    val probeQuery: String = "jean",
    val isProbing: Boolean = false,
    val liveProbeSteps: List<ProbeStepInfo> = emptyList(),
    val probeReport: ProbeReport? = null,
)

data class TokensUiState(
    val config: ScoutConfig = ScoutConfig(),
    val notificationsGranted: Boolean = true,
    val alertTestResult: AlertResult? = null,
    val activeCookies: List<String> = emptyList(),
    val hasUnsavedChanges: Boolean = false,
)

class ScoutViewModel(application: Application) : AndroidViewModel(application) {

    private val db = ScoutDatabase.getInstance(application)
    private val store = ScoutStoreRepository(db.scoutDao())
    private val tokensRepo = TokensPreferencesRepository(application)
    private val notifier = LocalAlertNotifier(application)
    private val service = ScoutService(store, tokensRepo, notifier)

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _checkState = MutableStateFlow(CheckUiState())
    val checkState: StateFlow<CheckUiState> = _checkState.asStateFlow()

    private val _statusState = MutableStateFlow(StatusUiState())
    val statusState: StateFlow<StatusUiState> = _statusState.asStateFlow()

    private val _tokensState = MutableStateFlow(
        TokensUiState(notificationsGranted = service.hasNotificationPermission())
    )
    val tokensState: StateFlow<TokensUiState> = _tokensState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var pendingListingAlert: CompactListing? = null
    private var pendingTestAlert: Boolean = false

    init {
        viewModelScope.launch {
            service.initializeFromLog()
            refreshStatus()
            runSearch()
        }
        viewModelScope.launch {
            tokensRepo.configFlow.collect { cfg ->
                service.applyConfig(cfg)
                _tokensState.update { state ->
                    if (!state.hasUnsavedChanges) {
                        state.copy(config = cfg, activeCookies = service.client.cookieNames())
                    } else {
                        state.copy(activeCookies = service.client.cookieNames())
                    }
                }
            }
        }
        viewModelScope.launch {
            store.listingsCountFlow.collect { count ->
                _searchState.update { it.copy(totalIndexedCount = count) }
            }
        }
    }

    // ---- Search / Scout actions ----
    fun updateSearchQuery(q: String) {
        _searchState.update { it.copy(query = q) }
    }

    fun updateBrandFilter(b: String) {
        _searchState.update { it.copy(brand = b) }
    }

    fun updateSizeFilter(s: String) {
        _searchState.update { it.copy(size = s) }
    }

    fun updateMaxPriceFilter(p: String) {
        _searchState.update { it.copy(maxPriceText = p) }
    }

    fun setLiveMode(live: Boolean) {
        _searchState.update { it.copy(liveMode = live) }
    }

    fun toggleFilters() {
        _searchState.update { it.copy(showFilters = !it.showFilters) }
    }

    fun clearFilters() {
        _searchState.update {
            it.copy(query = "", brand = "", size = "", maxPriceText = "")
        }
        runSearch()
    }

    fun runSearch() {
        val st = _searchState.value
        val maxPrice = st.maxPriceText.trim().replace(",", ".").toDoubleOrNull()
        viewModelScope.launch {
            _searchState.update { it.copy(isLoading = true) }
            val resp = service.searchListings(
                query = st.query.trim().ifEmpty { null },
                brand = st.brand.trim().ifEmpty { null },
                size = st.size.trim().ifEmpty { null },
                maxPrice = maxPrice,
                live = st.liveMode,
                limit = 30,
            )
            _searchState.update { it.copy(isLoading = false, response = resp) }
            refreshStatus()
        }
    }

    fun loadSampleData() {
        viewModelScope.launch {
            val added = service.seedSamples()
            _snackbarMessages.tryEmit(
                if (added > 0) "Loaded $added sample listings into local index"
                else "Sample listings already in local index"
            )
            _searchState.update { it.copy(liveMode = false) }
            runSearch()
        }
    }

    // ---- Check Listing actions ----
    fun updateCheckInput(text: String) {
        _checkState.update { it.copy(inputUrlOrId = text) }
    }

    fun inspectFromSearch(listing: CompactListing) {
        _checkState.update { it.copy(inputUrlOrId = listing.id.toString()) }
        runCheckListing(live = false)
    }

    fun runCheckListing(live: Boolean = true) {
        val raw = _checkState.value.inputUrlOrId.trim()
        if (raw.isEmpty()) {
            _snackbarMessages.tryEmit("Enter a Vinted item URL or numeric ID")
            return
        }
        viewModelScope.launch {
            _checkState.update { it.copy(isLoading = true) }
            val res = service.checkListing(raw, live = live)
            _checkState.update { it.copy(isLoading = false, result = res) }
            refreshStatus()
        }
    }

    fun sendListingAlert(listing: CompactListing): Boolean {
        val res = service.sendListingAlert(listing)
        _tokensState.update { it.copy(notificationsGranted = service.hasNotificationPermission()) }
        if (res.needsPermission) {
            pendingListingAlert = listing
            pendingTestAlert = false
            return true
        }
        _snackbarMessages.tryEmit(res.message)
        return false
    }

    fun sendTestNotification(): Boolean {
        val res = service.sendTestNotification()
        _tokensState.update {
            it.copy(
                notificationsGranted = service.hasNotificationPermission(),
                alertTestResult = if (res.needsPermission) null else res,
            )
        }
        if (res.needsPermission) {
            pendingTestAlert = true
            pendingListingAlert = null
            return true
        }
        _snackbarMessages.tryEmit(res.message)
        return false
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        _tokensState.update { it.copy(notificationsGranted = granted) }
        val listing = pendingListingAlert
        val wasTest = pendingTestAlert
        pendingListingAlert = null
        pendingTestAlert = false

        if (!granted) {
            val deniedResult = AlertResult(
                ok = false,
                message = "Notification permission denied. You can enable it anytime in Android app settings.",
            )
            if (wasTest) {
                _tokensState.update { it.copy(alertTestResult = deniedResult) }
            }
            _snackbarMessages.tryEmit(deniedResult.message)
            return
        }
        if (listing != null) {
            val res = service.sendListingAlert(listing)
            _snackbarMessages.tryEmit(res.message)
        } else if (wasTest) {
            val res = service.sendTestNotification()
            _tokensState.update { it.copy(alertTestResult = res) }
            _snackbarMessages.tryEmit(res.message)
        }
    }

    // ---- Status & Probe actions ----
    fun refreshStatus() {
        viewModelScope.launch {
            _statusState.update { it.copy(isLoading = true) }
            val snap = service.status()
            _statusState.update { it.copy(isLoading = false, snapshot = snap) }
            _tokensState.update {
                it.copy(
                    activeCookies = snap.activeCookieNames,
                    notificationsGranted = service.hasNotificationPermission(),
                )
            }
        }
    }

    fun updateProbeQuery(q: String) {
        _statusState.update { it.copy(probeQuery = q) }
    }

    fun runSafeProbe() {
        if (_statusState.value.isProbing) return
        val q = _statusState.value.probeQuery.trim().ifEmpty { "jean" }
        viewModelScope.launch {
            _statusState.update {
                it.copy(isProbing = true, liveProbeSteps = emptyList(), probeReport = null)
            }
            val report = service.runProbe(q) { step ->
                _statusState.update { st ->
                    st.copy(liveProbeSteps = st.liveProbeSteps + step)
                }
            }
            _statusState.update {
                it.copy(isProbing = false, probeReport = report)
            }
            refreshStatus()
            _snackbarMessages.tryEmit(
                if (report.blocked) "Probe stopped early: block detected"
                else "Probe finished (${report.requestsSent} requests)"
            )
        }
    }

    // ---- In-App Tokens & Config actions ----
    fun updateDraftConfig(transform: (ScoutConfig) -> ScoutConfig) {
        _tokensState.update { st ->
            st.copy(
                config = transform(st.config),
                hasUnsavedChanges = true,
            )
        }
    }

    fun generateBearerToken() {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val token = "vs_" + bytes.joinToString("") { "%02x".format(it) }
        updateDraftConfig { it.copy(mcpBearerToken = token) }
        _snackbarMessages.tryEmit("Generated new bearer token — tap Save Changes to store")
    }

    fun saveTokensAndConfig() {
        val draft = _tokensState.value.config
        viewModelScope.launch {
            tokensRepo.saveConfig(draft)
            service.applyConfig(draft)
            _tokensState.update { it.copy(hasUnsavedChanges = false) }
            refreshStatus()
            _snackbarMessages.tryEmit("Settings saved locally")
        }
    }

    fun clearSessionCookies() {
        service.client.clearSession()
        updateDraftConfig { it.copy(customCookieHeader = "") }
        viewModelScope.launch {
            tokensRepo.saveConfig(_tokensState.value.config)
            _tokensState.update { it.copy(hasUnsavedChanges = false, activeCookies = emptyList()) }
            refreshStatus()
            _snackbarMessages.tryEmit("Anonymous session cookies cleared")
        }
    }

    fun resetDefaults() {
        viewModelScope.launch {
            val defaults = tokensRepo.resetToDefaults()
            service.applyConfig(defaults)
            _tokensState.update {
                it.copy(
                    config = defaults,
                    hasUnsavedChanges = false,
                    alertTestResult = null,
                    activeCookies = service.client.cookieNames(),
                )
            }
            refreshStatus()
            _snackbarMessages.tryEmit("Restored default settings")
        }
    }
}
