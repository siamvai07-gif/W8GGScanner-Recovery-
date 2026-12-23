package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.ExternalEngineAdapters
import com.example.data.ThemeMode
import com.example.model.AiConnectionState
import com.example.model.AiProviderConfig
import com.example.model.AiProviderPreset
import com.example.ui.components.CapabilityRowCard
import com.example.ui.components.SectionHeader
import com.example.ui.state.MainUiState

@Composable
fun SettingsScreen(
    uiState: MainUiState,
    onSaveAiConfig: (AiProviderConfig, String?) -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onReducedMotionChange: (Boolean) -> Unit,
    onToggleOverlay: (Boolean) -> Boolean
) {
    val context = LocalContext.current
    var preset by remember(uiState.aiConfig.providerPreset) { mutableStateOf(uiState.aiConfig.providerPreset) }
    var endpoint by remember(uiState.aiConfig.endpointUrl) { mutableStateOf(uiState.aiConfig.endpointUrl) }
    var model by remember(uiState.aiConfig.primaryModel) { mutableStateOf(uiState.aiConfig.primaryModel) }
    var fallbacks by remember(uiState.aiConfig.fallbackModelsCsv) { mutableStateOf(uiState.aiConfig.fallbackModelsCsv) }
    var consentRequired by remember(uiState.aiConfig.requireConsentBeforeSend) { mutableStateOf(uiState.aiConfig.requireConsentBeforeSend) }
    var newApiKey by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Appearance
        item {
            SectionHeader(title = "Appearance & Accessibility", subtitle = "Dark/light theme & reduced motion")
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = uiState.themeMode == mode,
                                onClick = { onThemeChange(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Reduced motion", style = MaterialTheme.typography.titleSmall)
                            Text("Minimize decorative transitions", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = uiState.reducedMotion, onCheckedChange = onReducedMotionChange)
                    }
                }
            }
        }

        // AI Provider Configuration (Keystore AES-256-GCM)
        item {
            SectionHeader(title = "AI Provider (Optional BYO Key)", subtitle = "Credentials encrypted with Android Keystore AES-256-GCM")
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AiProviderPreset.entries.forEach { p ->
                            FilterChip(
                                selected = preset == p,
                                onClick = {
                                    preset = p
                                    if (p.defaultEndpoint.isNotBlank()) endpoint = p.defaultEndpoint
                                    if (p.defaultModel.isNotBlank()) model = p.defaultModel
                                },
                                label = { Text(p.displayName.substringBefore(" "), maxLines = 1) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = { Text("HTTPS Endpoint URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Primary Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = fallbacks,
                        onValueChange = { fallbacks = it },
                        label = { Text("Fallback Models (comma-separated)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newApiKey,
                        onValueChange = { newApiKey = it },
                        label = { Text(if (uiState.aiConfig.hasStoredApiKey) "Replace API Key (stored)" else "API Key / Token") },
                        leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Preview & approve before upload", style = MaterialTheme.typography.titleSmall)
                            Text("Require consent before sending summaries remotely", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = consentRequired, onCheckedChange = { consentRequired = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                onSaveAiConfig(
                                    AiProviderConfig(
                                        providerPreset = preset,
                                        endpointUrl = endpoint,
                                        primaryModel = model,
                                        fallbackModelsCsv = fallbacks,
                                        hasStoredApiKey = uiState.aiConfig.hasStoredApiKey || newApiKey.isNotBlank(),
                                        requireConsentBeforeSend = consentRequired
                                    ),
                                    newApiKey.takeIf { it.isNotBlank() }
                                )
                                newApiKey = ""
                            },
                            modifier = Modifier.weight(1f).testTag("save_ai_config_button")
                        ) { Text("Save") }
                        OutlinedButton(
                            onClick = onTestConnection,
                            enabled = uiState.aiConfig.hasStoredApiKey && uiState.aiConnectionState !is AiConnectionState.Testing,
                            modifier = Modifier.weight(1f).testTag("test_ai_connection_button")
                        ) {
                            if (uiState.aiConnectionState is AiConnectionState.Testing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Test")
                            }
                        }
                    }
                    if (uiState.aiConfig.hasStoredApiKey) {
                        OutlinedButton(onClick = onClearApiKey, modifier = Modifier.fillMaxWidth()) {
                            Text("Remove Stored API Key")
                        }
                    }
                    when (val conn = uiState.aiConnectionState) {
                        is AiConnectionState.Connected -> Text(
                            "Connected: ${conn.modelUsed} (${conn.latencyMs} ms)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        is AiConnectionState.Failed -> Text(
                            "Connection failed: ${conn.reason}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        else -> Unit
                    }
                }
            }
        }

        // Optional Quick-Return Overlay
        item {
            SectionHeader(title = "Optional Floating Quick-Return", subtitle = "Disabled by default • return-to-app shortcut only")
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Floating quick-return button", style = MaterialTheme.typography.titleSmall)
                            Text("Never reads screen content or inspects other apps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = uiState.overlayEnabled,
                            onCheckedChange = { enable ->
                                val ok = onToggleOverlay(enable)
                                if (!ok && enable) {
                                    runCatching {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        context.startActivity(intent)
                                    }
                                }
                            },
                            modifier = Modifier.testTag("overlay_toggle_switch")
                        )
                    }
                }
            }
        }

        // Capability Matrix / External Engine Adapters
        item {
            SectionHeader(title = "Engine & Backend Capabilities", subtitle = "Honest on-device vs unavailable external engines")
        }
        items(uiState.capabilities, key = { it.id }) { cap ->
            CapabilityRowCard(cap)
        }

        // ADB Allowlist documentation card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ADB Allowlist Policy (Read-only Preview)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "No verified wireless ADB client is bundled on-device. When connected via an external backend in the future, only allowlisted commands are permitted:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ExternalEngineAdapters.adbAllowlist.forEach { cmd ->
                        Text("• ${cmd.label}: `${cmd.commandTemplate}` — ${cmd.description}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Security & Attribution note
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Non-Root & Open Licensing", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Zero proprietary assets or code copied from W8GGScanner, REA, MobSF, JADX, Apktool, Ghidra, Rizin, or Frida. No root calls, no memory attachment, no silent installs. See THIRD_PARTY_NOTICES.md in repository.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
