package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.HexExplorer
import com.example.model.ApkAnalysisResult
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricTile
import com.example.ui.components.ProvenanceBlock
import com.example.ui.components.SeverityBadge
import com.example.ui.components.formatBytes
import com.example.ui.state.MainUiState
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalysisDetailScreen(
    uiState: MainUiState,
    onBack: () -> Unit,
    onExportJson: () -> Unit,
    onExportText: () -> Unit,
    onCompareApkClick: () -> Unit,
    onHexPageChange: (Long) -> Unit,
    onHexSearch: (String, Boolean) -> Unit
) {
    BackHandler(onBack = onBack)

    val analysis = uiState.currentAnalysis
    val tabs = listOf("Overview", "Manifest", "Security", "DEX / ELF", "Hex View", "Compare", "Perf Lab")
    var selectedTab by remember { mutableIntStateOf(0) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = analysis?.fileName ?: "Analysis Detail",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (analysis != null) {
                            Text(
                                text = analysis.manifest.packageName ?: "No package name decoded",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("analysis_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        if (analysis == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.Center
            ) {
                EmptyStateCard(
                    icon = Icons.Outlined.Description,
                    title = "No APK loaded",
                    message = "Import an APK file from Dashboard or Scan first."
                )
            }
            return@Scaffold
        }

        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
                containerColor = MaterialTheme.colorScheme.background
            ) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, maxLines = 1) },
                        modifier = Modifier.testTag("analysis_tab_$idx")
                    )
                }
            }

            when (selectedTab) {
                0 -> OverviewTab(analysis, onExportJson, onExportText)
                1 -> ManifestTab(analysis)
                2 -> SecurityTab(analysis)
                3 -> DexElfTab(analysis)
                4 -> HexTab(uiState, onHexPageChange, onHexSearch)
                5 -> CompareTab(uiState, onCompareApkClick)
                6 -> PerfLabTab(analysis)
            }
        }
    }
}

@Composable
private fun OverviewTab(
    a: ApkAnalysisResult,
    onExportJson: () -> Unit,
    onExportText: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Size", formatBytes(a.fileSizeBytes), Modifier.weight(1f), accent = true)
                MetricTile("Entries", a.perfMetrics.entryCount.toString(), Modifier.weight(1f))
                MetricTile("Findings", a.findings.size.toString(), Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onExportJson,
                    modifier = Modifier.weight(1f).testTag("export_json_button")
                ) {
                    Icon(Icons.Outlined.DataObject, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export JSON")
                }
                OutlinedButton(
                    onClick = onExportText,
                    modifier = Modifier.weight(1f).testTag("export_text_button")
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export Report")
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Artifact Identity & Hashes", style = MaterialTheme.typography.titleSmall)
                    KeyVal("Package", a.manifest.packageName ?: "(unavailable)")
                    KeyVal("Version", "${a.manifest.versionName ?: "(none)"} (code ${a.manifest.versionCode ?: "?"})")
                    KeyVal("SDK", "min ${a.manifest.minSdk ?: "?"} • target ${a.manifest.targetSdk ?: "?"} • compile ${a.manifest.compileSdk ?: "?"}")
                    KeyVal("SHA-256", a.sha256, mono = true)
                    KeyVal("SHA-1", a.sha1, mono = true)
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Signing Certificate Metadata", style = MaterialTheme.typography.titleSmall)
                    Text(a.signing.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    a.signing.certificates.forEach { cert ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(cert.schemeLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text("Subject: ${cert.subjectDn}", style = MaterialTheme.typography.bodySmall)
                                Text("Alg: ${cert.algorithm}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("SHA-256: ${cert.sha256Fingerprint}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    ProvenanceBlock(a.signing.provenance)
                }
            }
        }
        if (a.warnings.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Parser Warnings", style = MaterialTheme.typography.titleSmall)
                        a.warnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ManifestTab(a: ApkAnalysisResult) {
    val m = a.manifest
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (m.parseError != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Manifest Decode Error", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(m.parseError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Application Flags", style = MaterialTheme.typography.titleSmall)
                    KeyVal("debuggable", m.debuggable?.toString() ?: "not declared")
                    KeyVal("allowBackup", m.allowBackup?.toString() ?: "not declared")
                    KeyVal("usesCleartextTraffic", m.usesCleartextTraffic?.toString() ?: "not declared")
                    KeyVal("extractNativeLibs", m.extractNativeLibs?.toString() ?: "not declared")
                    KeyVal("testOnly", m.testOnly?.toString() ?: "not declared")
                }
            }
        }
        item {
            Text("Permissions (${m.permissions.size})", style = MaterialTheme.typography.titleSmall)
        }
        if (m.permissions.isEmpty()) {
            item { Text("No <uses-permission> entries decoded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(m.permissions) { perm ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = perm,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.fillMaxWidth().padding(10.dp)
                    )
                }
            }
        }
        item {
            Text("Components (${m.components.size})", style = MaterialTheme.typography.titleSmall)
        }
        items(m.components.take(80)) { comp ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("[${comp.type}] ${comp.name}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                    val exp = when {
                        comp.exported == true -> "exported=true"
                        comp.exportedImplicitlyByIntentFilter -> "exported=implicit (intent-filter)"
                        comp.exported == false -> "exported=false"
                        else -> "exported=unspecified"
                    }
                    Text(
                        text = "$exp • permission=${comp.permission ?: "none"} • filters=${comp.intentFilters.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item { ProvenanceBlock(m.provenance) }
    }
}

@Composable
private fun SecurityTab(a: ApkAnalysisResult) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = "Static ruleset v1.0.0 — 'Not detected' does NOT mean 'safe'. Static analysis cannot prove runtime security or replace full OWASP MASTG testing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        if (a.findings.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.Shield,
                    title = "No static rules triggered",
                    message = "No pattern matched ruleset v1.0.0. Treat as 'not detected', not certified safe."
                )
            }
        } else {
            items(a.findings, key = { it.id }) { f ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${f.ruleId} v${f.ruleVersion}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            SeverityBadge(f.severity)
                        }
                        Text(f.title, style = MaterialTheme.typography.titleSmall)
                        Text(f.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (f.masvsMapping != null) {
                            Text("MASVS Ref: ${f.masvsMapping}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Text(
                                text = "${f.evidenceLocation}\n${f.evidenceExcerpt}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.fillMaxWidth().padding(8.dp)
                            )
                        }
                        Text("Remediation: ${f.remediation}", style = MaterialTheme.typography.bodySmall)
                        ProvenanceBlock(f.provenance)
                    }
                }
            }
        }
    }
}

@Composable
private fun DexElfTab(a: ApkAnalysisResult) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "Disassembly, pseudocode, xrefs, and function CFG are UNAVAILABLE on-device (requires JADX, Ghidra, or Rizin on a separately configured PC backend).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item { Text("DEX Files (${a.dexFiles.size})", style = MaterialTheme.typography.titleSmall) }
        items(a.dexFiles, key = { it.entryPath }) { dex ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${dex.entryPath} • DEX v${dex.version}", style = MaterialTheme.typography.titleSmall)
                    if (dex.error != null) {
                        Text(dex.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(
                            text = "Classes: ${dex.classCount} • Methods: ${dex.methodCount} • Strings: ${dex.stringCount} • Fields: ${dex.fieldCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Checksum: ${dex.checksumHex} • SHA-256: ${dex.sha256.take(16)}…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (dex.sampleClasses.isNotEmpty()) {
                            Text("Sample Classes:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = dex.sampleClasses.take(10).joinToString("\n"),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    ProvenanceBlock(dex.provenance)
                }
            }
        }
        item { Text("Native ELF Libraries (${a.elfLibraries.size})", style = MaterialTheme.typography.titleSmall) }
        if (a.elfLibraries.isEmpty()) {
            item { Text("No lib/*/*.so entries present.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(a.elfLibraries, key = { it.entryPath }) { elf ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(elf.entryPath, style = MaterialTheme.typography.titleSmall)
                        if (elf.error != null) {
                            Text(elf.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        } else {
                            Text("${elf.elfClass} • ${elf.endianness} • ${elf.machine}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text("${elf.type} • Entry(file/vaddr): ${elf.entryPointHex} • Sections: ${elf.sectionCount} • PHdrs: ${elf.programHeaderCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Size: ${formatBytes(elf.sizeBytes)} • SHA-256: ${elf.sha256.take(16)}…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item { Text("Resources (${a.resourceTotalCount} total, showing sample)", style = MaterialTheme.typography.titleSmall) }
        items(a.resourcePathsSample.take(40)) { resPath ->
            Text(resPath, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HexTab(
    uiState: MainUiState,
    onPageChange: (Long) -> Unit,
    onSearch: (String, Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var hexMode by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "File Offsets Only (0x${uiState.hexOffset.toString(16)} / ${formatBytes(uiState.hexFileLength)}). Not RVAs or runtime addresses.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !hexMode, onClick = { hexMode = false }, label = { Text("ASCII") })
                FilterChip(selected = hexMode, onClick = { hexMode = true }, label = { Text("Hex Bytes") })
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f).testTag("hex_search_input"),
                    placeholder = { Text(if (hexMode) "e.g. 50 4B 03 04" else "e.g. AndroidManifest") },
                    singleLine = true
                )
                Button(onClick = { onSearch(query, hexMode) }, modifier = Modifier.testTag("hex_search_button")) {
                    Icon(Icons.Outlined.Search, contentDescription = "Search bytes")
                }
            }
        }
        if (uiState.hexSearchError != null) {
            item {
                Text(uiState.hexSearchError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        if (uiState.hexSearchResults.isNotEmpty()) {
            item {
                Text("Hits (${uiState.hexSearchResults.size}, tap to jump):", style = MaterialTheme.typography.labelSmall)
            }
            items(uiState.hexSearchResults.take(12)) { hit ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    onClick = { onPageChange(hit.fileOffset) }
                ) {
                    Text(
                        text = "${hit.label} 0x${hit.fileOffset.toString(16).padStart(8, '0')}  →  ${hit.matchedPreview}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.fillMaxWidth().padding(10.dp)
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onPageChange((uiState.hexOffset - HexExplorer.DEFAULT_PAGE_BYTES).coerceAtLeast(0L)) },
                    enabled = uiState.hexOffset > 0L,
                    modifier = Modifier.weight(1f)
                ) { Text("Prev 256B") }
                OutlinedButton(
                    onClick = { onPageChange(uiState.hexOffset + HexExplorer.DEFAULT_PAGE_BYTES) },
                    enabled = uiState.hexOffset + HexExplorer.DEFAULT_PAGE_BYTES < uiState.hexFileLength,
                    modifier = Modifier.weight(1f)
                ) { Text("Next 256B") }
            }
        }
        item {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    uiState.hexLines.forEach { line ->
                        Text(line, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareTab(
    uiState: MainUiState,
    onCompareApkClick: () -> Unit
) {
    val diff = uiState.comparisonResult
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Button(
                onClick = onCompareApkClick,
                modifier = Modifier.fillMaxWidth().testTag("compare_tab_pick_button")
            ) {
                Icon(Icons.Outlined.CompareArrows, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (diff == null) "Select Second APK to Compare" else "Pick Different Comparison APK")
            }
        }
        if (diff == null) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.CompareArrows,
                    title = "No comparison target",
                    message = "Select a second APK via SAF to diff manifest metadata, permissions, components, files, DEX size, and native library hashes."
                )
            }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile("Size Δ", formatBytes(diff.sizeDeltaBytes), Modifier.weight(1f), accent = true)
                    MetricTile("DEX Δ", formatBytes(diff.dexBytesDelta), Modifier.weight(1f))
                    MetricTile("Native Δ", formatBytes(diff.nativeBytesDelta), Modifier.weight(1f))
                }
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${diff.leftName} → ${diff.rightName}", style = MaterialTheme.typography.titleSmall)
                        diff.metadataDiffs.forEach { d ->
                            Text("• ${d.label}: ${d.beforeValue} → ${d.afterValue}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Added permissions: ${diff.addedPermissions.size} • Removed: ${diff.removedPermissions.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text("Added entries: ${diff.addedEntries.size} • Removed: ${diff.removedEntries.size} • Modified: ${diff.modifiedEntries.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (diff.addedPermissions.isNotEmpty() || diff.removedPermissions.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Permission Changes", style = MaterialTheme.typography.titleSmall)
                            diff.addedPermissions.forEach { Text("+ $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                            diff.removedPermissions.forEach { Text("- $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
            if (diff.modifiedEntries.isNotEmpty()) {
                item { Text("Modified Entries (sample)", style = MaterialTheme.typography.titleSmall) }
                items(diff.modifiedEntries.take(25)) { m ->
                    Text("${m.label}\n  ${m.beforeValue} → ${m.afterValue}", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun PerfLabTab(a: ApkAnalysisResult) {
    val p = a.perfMetrics
    val total = p.totalApkBytes.coerceAtLeast(1L).toFloat()
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Parse Time", "${p.analysisDurationMs} ms", Modifier.weight(1f), accent = true)
                MetricTile("Heap Δ", formatBytes(p.jvmHeapUsedPeakDeltaBytes), Modifier.weight(1f))
                MetricTile("Hashed", "${p.hashedEntryCount}/${p.entryCount}", Modifier.weight(1f))
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Measured APK Size Breakdown (Uncompressed)", style = MaterialTheme.typography.titleSmall)
                    SizeBar("DEX Bytecode", p.dexBytes, total)
                    SizeBar("Native Libraries (.so)", p.nativeBytes, total)
                    SizeBar("Resources (res/ & arsc)", p.resourceBytes, total)
                    SizeBar("Assets", p.assetBytes, total)
                    SizeBar("Other / Metadata", p.otherBytes, total)
                }
            }
        }
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = "Only measured bytes, wall-clock duration, and this app's own JVM heap delta are reported. No unmeasured optimization savings are claimed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun SizeBar(label: String, bytes: Long, totalBytes: Float) {
    val fraction = (bytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(formatBytes(bytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(6.dp))
    }
}

@Composable
private fun KeyVal(label: String, value: String, mono: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            fontFamily = if (mono) JetBrainsMonoFontFamily else null,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
