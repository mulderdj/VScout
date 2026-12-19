package com.example

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.ScoutViewModel
import com.example.ui.screens.CheckListingScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.StatusScreen
import com.example.ui.screens.TokensScreen
import com.example.ui.theme.VintedScoutTheme
import kotlinx.coroutines.launch

object ScoutRoutes {
    const val ROUTE_SEARCH = "search"
    const val ROUTE_CHECK = "check"
    const val ROUTE_STATUS = "status"
    const val ROUTE_TOKENS = "tokens"
}

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
)

private val NAV_TABS = listOf(
    NavTab(ScoutRoutes.ROUTE_SEARCH, R.string.nav_scout, Icons.Rounded.Search, Icons.Outlined.Search, "nav_scout"),
    NavTab(ScoutRoutes.ROUTE_CHECK, R.string.nav_check, Icons.AutoMirrored.Rounded.FactCheck, Icons.AutoMirrored.Outlined.FactCheck, "nav_check"),
    NavTab(ScoutRoutes.ROUTE_STATUS, R.string.nav_status, Icons.Rounded.MonitorHeart, Icons.Outlined.MonitorHeart, "nav_status"),
    NavTab(ScoutRoutes.ROUTE_TOKENS, R.string.nav_tokens, Icons.Rounded.Key, Icons.Outlined.Key, "nav_tokens"),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VintedScoutTheme {
                VintedScoutApp()
            }
        }
    }
}

@Composable
fun VintedScoutApp(viewModel: ScoutViewModel = viewModel()) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ScoutRoutes.ROUTE_SEARCH

    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val checkState by viewModel.checkState.collectAsStateWithLifecycle()
    val statusState by viewModel.statusState.collectAsStateWithLifecycle()
    val tokensState by viewModel.tokensState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> viewModel.onNotificationPermissionResult(granted) },
    )

    fun requestNotificationsIfNeeded(needsPermission: Boolean) {
        if (needsPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        NAV_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ScoutRoutes.ROUTE_SEARCH,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(ScoutRoutes.ROUTE_SEARCH) {
                        SearchScreen(
                            state = searchState,
                            onQueryChange = viewModel::updateSearchQuery,
                            onBrandChange = viewModel::updateBrandFilter,
                            onSizeChange = viewModel::updateSizeFilter,
                            onMaxPriceChange = viewModel::updateMaxPriceFilter,
                            onLiveModeChange = viewModel::setLiveMode,
                            onToggleFilters = viewModel::toggleFilters,
                            onClearFilters = viewModel::clearFilters,
                            onSearch = viewModel::runSearch,
                            onLoadSample = viewModel::loadSampleData,
                            onSelectListing = { listing ->
                                viewModel.inspectFromSearch(listing)
                                navigateToTab(ScoutRoutes.ROUTE_CHECK)
                            },
                        )
                    }
                    composable(ScoutRoutes.ROUTE_CHECK) {
                        CheckListingScreen(
                            state = checkState,
                            onInputChange = viewModel::updateCheckInput,
                            onCheckLive = { viewModel.runCheckListing(live = true) },
                            onCheckIndex = { viewModel.runCheckListing(live = false) },
                            onSendAlert = { listing ->
                                requestNotificationsIfNeeded(viewModel.sendListingAlert(listing))
                            },
                        )
                    }
                    composable(ScoutRoutes.ROUTE_STATUS) {
                        StatusScreen(
                            state = statusState,
                            onRefresh = viewModel::refreshStatus,
                            onProbeQueryChange = viewModel::updateProbeQuery,
                            onRunProbe = viewModel::runSafeProbe,
                            onCopyMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        )
                    }
                    composable(ScoutRoutes.ROUTE_TOKENS) {
                        TokensScreen(
                            state = tokensState,
                            onUpdateConfig = viewModel::updateDraftConfig,
                            onGenerateBearer = viewModel::generateBearerToken,
                            onSave = viewModel::saveTokensAndConfig,
                            onTestNotification = {
                                requestNotificationsIfNeeded(viewModel.sendTestNotification())
                            },
                            onClearCookies = viewModel::clearSessionCookies,
                            onResetDefaults = viewModel::resetDefaults,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        )
                    }
                }
            }
        }
    }
}
