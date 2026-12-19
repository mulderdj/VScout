package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ScoutConfig
import com.example.ui.TokensUiState
import com.example.ui.theme.LocalScoutColors

private val SUPPORTED_DOMAINS = listOf("fr", "nl", "be", "de", "es", "it", "co.uk")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokensScreen(
    state: TokensUiState,
    onUpdateConfig: ((ScoutConfig) -> ScoutConfig) -> Unit,
    onGenerateBearer: () -> Unit,
    onSave: () -> Unit,
    onTestNotification: () -> Unit,
    onClearCookies: () -> Unit,
    onResetDefaults: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalScoutColors.current
    val context = LocalContext.current
    val cfg = state.config

    var showBearerToken by remember { mutableStateOf(false) }
    var showCookieOverride by remember { mutableStateOf(false) }
    var showHowToGuide by remember { mutableStateOf(false) }

    var rateStartText by remember(cfg.rateStartS) { mutableStateOf(cfg.rateStartS.toString()) }
    var rateFloorText by remember(cfg.rateFloorS) { mutableStateOf(cfg.rateFloorS.toString()) }
    var budgetText by remember(cfg.hourlyBudget) { mutableStateOf(cfg.hourlyBudget.toString()) }
    var shippingText by remember(cfg.shippingEstimateEur) { mutableStateOf(cfg.shippingEstimateEur.toString()) }
    var feeFixedText by remember(cfg.feeFixedEur) { mutableStateOf(cfg.feeFixedEur.toString()) }
    var feePctText by remember(cfg.feePct) { mutableStateOf(cfg.feePct.toString()) }

    fun copyToClipboard(label: String, value: String) {
        if (value.isBlank()) {
            onShowMessage("Nothing to copy yet")
            return
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        onShowMessage("Copied $label")
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.tokens_title),
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.tokens_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.hasUnsavedChanges) {
                        Surface(
                            color = semantic.fairBg,
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "Unsaved",
                                style = MaterialTheme.typography.labelMedium,
                                color = semantic.fairFg,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Native Android Notifications Card (no external service / no token required)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, semantic.warmBorder),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Device Notifications",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                            Surface(
                                color = if (state.notificationsGranted) semantic.bargainBg else semantic.fairBg,
                                shape = CircleShape,
                            ) {
                                Text(
                                    text = if (state.notificationsGranted) "Ready" else "Permission needed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.notificationsGranted) semantic.bargainFg else semantic.fairFg,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Text(
                            text = "Bargain alerts and rate-limiter pause warnings are delivered natively through Android Notifications—no ntfy account or external server needed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        FilledTonalButton(
                            onClick = onTestNotification,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("test_notification_button"),
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_test_notification))
                        }

                        state.alertTestResult?.let { res ->
                            Surface(
                                color = if (res.ok) semantic.bargainBg else semantic.highBg,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = if (res.ok) semantic.bargainFg else semantic.highFg,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = res.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (res.ok) semantic.bargainFg else semantic.highFg,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Collapsible "Do I need any tokens?" explainer
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("toggle_token_guide")
                                .clickable { showHowToGuide = !showHowToGuide }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = "About tokens & anonymous mode",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Icon(
                                imageVector = if (showHowToGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (showHowToGuide) "Collapse guide" else "Expand guide",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }

                        AnimatedVisibility(visible = showHowToGuide) {
                            Column(
                                modifier = Modifier.padding(top = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "• Notifications: Built into Android natively—no token or third-party push server needed.\n" +
                                        "• Vinted Session: Strictly anonymous. Guest cookies are fetched automatically from the homepage—never enter your Vinted login.\n" +
                                        "• Remote / MCP Bearer Token (Optional): Only needed if you also connect to a self-hosted NAS server or reverse proxy.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }

            // Optional MCP / Remote Auth Bearer Token Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, semantic.warmBorder),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                            Text(
                                text = "Remote / MCP Auth Token (Optional)",
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }

                        OutlinedTextField(
                            value = cfg.mcpBearerToken,
                            onValueChange = { v -> onUpdateConfig { it.copy(mcpBearerToken = v) } },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mcp_bearer_input"),
                            label = { Text("Bearer Token (NAS / Tunnel Auth)") },
                            placeholder = { Text("vs_...") },
                            singleLine = true,
                            visualTransformation = if (showBearerToken) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showBearerToken = !showBearerToken }) {
                                    Icon(
                                        imageVector = if (showBearerToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle bearer visibility",
                                    )
                                }
                            },
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onGenerateBearer,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("generate_bearer_button"),
                            ) {
                                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_generate_token))
                            }
                            OutlinedButton(
                                onClick = { copyToClipboard("Bearer Token", cfg.mcpBearerToken) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("copy_bearer_button"),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_copy))
                            }
                        }
                    }
                }
            }

            // Anonymous Session Cookies Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, semantic.warmBorder),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Cookie,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Anonymous Vinted Session",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                            IconButton(
                                onClick = onClearCookies,
                                modifier = Modifier.testTag("clear_cookies_button"),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear session cookies")
                            }
                        }

                        if (state.activeCookies.isEmpty()) {
                            Text(
                                text = "No active guest cookies yet. They are bootstrapped automatically on your first Live search or probe.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                state.activeCookies.forEach { cookieName ->
                                    Surface(
                                        color = semantic.codeSurface,
                                        shape = CircleShape,
                                    ) {
                                        Text(
                                            text = cookieName,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = cfg.customCookieHeader,
                            onValueChange = { v -> onUpdateConfig { it.copy(customCookieHeader = v) } },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_cookie_input"),
                            label = { Text("Optional Guest Cookie Header Override (advanced)") },
                            placeholder = { Text("Leave blank for automatic anonymous bootstrap") },
                            singleLine = true,
                            visualTransformation = if (showCookieOverride) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showCookieOverride = !showCookieOverride }) {
                                    Icon(
                                        imageVector = if (showCookieOverride) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle cookie header visibility",
                                    )
                                }
                            },
                        )
                    }
                }
            }

            // Scout Parameters Card (Domain, Fees, Rate Limiter)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, semantic.warmBorder),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Scout & Limiter Parameters",
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }

                        Text(
                            text = "Vinted Domain",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SUPPORTED_DOMAINS.forEach { d ->
                                FilterChip(
                                    selected = cfg.domain == d,
                                    onClick = { onUpdateConfig { it.copy(domain = d) } },
                                    label = { Text(".$d") },
                                )
                            }
                        }

                        HorizontalDivider(color = semantic.warmBorder)

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = feeFixedText,
                                onValueChange = { v ->
                                    feeFixedText = v
                                    v.toDoubleOrNull()?.let { num ->
                                        onUpdateConfig { it.copy(feeFixedEur = num) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("Fee Fixed €") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            )
                            OutlinedTextField(
                                value = feePctText,
                                onValueChange = { v ->
                                    feePctText = v
                                    v.toDoubleOrNull()?.let { num ->
                                        onUpdateConfig { it.copy(feePct = num) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("Fee %") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            )
                            OutlinedTextField(
                                value = shippingText,
                                onValueChange = { v ->
                                    shippingText = v
                                    v.toDoubleOrNull()?.let { num ->
                                        onUpdateConfig { it.copy(shippingEstimateEur = num) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("Ship €") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rateStartText,
                                onValueChange = { v ->
                                    rateStartText = v
                                    v.toDoubleOrNull()?.let { num ->
                                        onUpdateConfig { it.copy(rateStartS = num) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("Start (s)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            )
                            OutlinedTextField(
                                value = rateFloorText,
                                onValueChange = { v ->
                                    rateFloorText = v
                                    v.toDoubleOrNull()?.let { num ->
                                        onUpdateConfig { it.copy(rateFloorS = num) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("Floor (s)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            )
                            OutlinedTextField(
                                value = budgetText,
                                onValueChange = { v ->
                                    budgetText = v
                                    v.toIntOrNull()?.let { num ->
                                        onUpdateConfig { it.copy(hourlyBudget = num) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("Req / hr") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                    }
                }
            }

            // Save + Reset Actions & Local Security Note
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onSave,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_tokens_button"),
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_save_tokens))
                        }
                        OutlinedButton(
                            onClick = onResetDefaults,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("reset_defaults_button"),
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reset")
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.tokens_security_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
