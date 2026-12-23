package com.example.ui.state

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.ApkAnalyzer
import com.example.core.ApkComparator
import com.example.core.HexExplorer
import com.example.core.ReportExporter
import com.example.data.AiAssistantClient
import com.example.data.AiConfigRepository
import com.example.data.ExternalEngineAdapters
import com.example.data.InstalledAppsRepository
import com.example.data.ThemeMode
import com.example.data.WorkspaceRepository
import com.example.model.AiConnectionState
import com.example.model.AiMessage
import com.example.model.AiProviderConfig
import com.example.model.AnalysisSessionSummary
import com.example.model.ApkAnalysisResult
import com.example.model.ApkComparisonResult
import com.example.model.EvidenceLink
import com.example.model.HexSearchResult
import com.example.model.InstalledAppRecord
import com.example.model.ProjectRecord
import com.example.model.ToolCapability
import com.example.service.FloatingLauncherService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class AnalysisProgressState(
    val active: Boolean = false,
    val label: String = "",
    val fraction: Float = 0f,
    val fileName: String = ""
)

data class MainUiState(
    val projects: List<ProjectRecord> = emptyList(),
    val activeProjectId: String? = null,
    val sessionIndex: List<AnalysisSessionSummary> = emptyList(),
    val currentAnalysis: ApkAnalysisResult? = null,
    val comparisonTarget: ApkAnalysisResult? = null,
    val comparisonResult: ApkComparisonResult? = null,
    val progress: AnalysisProgressState = AnalysisProgressState(),
    val installedApps: List<InstalledAppRecord> = emptyList(),
    val appsLoading: Boolean = false,
    val appSearchQuery: String = "",
    val hexLines: List<String> = emptyList(),
    val hexOffset: Long = 0L,
    val hexFileLength: Long = 0L,
    val hexSearchResults: List<HexSearchResult> = emptyList(),
    val hexSearchError: String? = null,
    val aiConfig: AiProviderConfig = AiProviderConfig(),
    val aiConnectionState: AiConnectionState = AiConnectionState.NotConfigured,
    val aiBusy: Boolean = false,
    val pendingAiPrompt: String? = null,
    val pendingAiPayloadPreview: String? = null,
    val capabilities: List<ToolCapability> = emptyList(),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val reducedMotion: Boolean = false,
    val overlayEnabled: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingExportContent: String? = null,
    val pendingExportMimeType: String = "application/json",
    val pendingExportFileName: String = "report.json"
) {
    val activeProject: ProjectRecord?
        get() = projects.firstOrNull { it.id == activeProjectId } ?: projects.firstOrNull()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val workspaceRepo = WorkspaceRepository(application.filesDir)
    private val aiConfigRepo = AiConfigRepository(application)
    private val installedAppsRepo = InstalledAppsRepository(application)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var analysisJob: Job? = null
    private var aiJob: Job? = null

    init {
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            val aiCfg = aiConfigRepo.loadConfig()
            val theme = aiConfigRepo.loadThemeMode()
            val reduced = aiConfigRepo.loadReducedMotion()
            val projects = workspaceRepo.loadProjects()
            val sessions = workspaceRepo.loadSessionIndex()
            val initialActive = projects.firstOrNull()?.id
            val caps = ExternalEngineAdapters.evaluateCapabilities(aiCfg, _uiState.value.overlayEnabled)

            _uiState.update {
                it.copy(
                    projects = projects,
                    activeProjectId = it.activeProjectId ?: initialActive,
                    sessionIndex = sessions,
                    aiConfig = aiCfg,
                    themeMode = theme,
                    reducedMotion = reduced,
                    capabilities = caps,
                    aiConnectionState = if (aiCfg.hasStoredApiKey && aiCfg.endpointUrl.startsWith("https://")) {
                        it.aiConnectionState
                    } else {
                        AiConnectionState.NotConfigured
                    }
                )
            }
        }
        refreshInstalledApps()
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            _uiState.update { it.copy(appsLoading = true) }
            val apps = installedAppsRepo.loadVisibleApps()
            _uiState.update { it.copy(installedApps = apps, appsLoading = false) }
        }
    }

    fun updateAppSearchQuery(query: String) {
        _uiState.update { it.copy(appSearchQuery = query) }
    }

    fun launchInstalledApp(packageName: String) {
        val launched = installedAppsRepo.launchApp(packageName)
        if (!launched) {
            setError("No launchable activity found for $packageName.")
        } else {
            setStatus("Launched $packageName via system launcher intent (no process attachment).")
        }
    }

    fun analyzeReadableInstalledApk(app: InstalledAppRecord) {
        val sourceFile = installedAppsRepo.getReadableSourceApk(app.packageName)
        if (sourceFile == null) {
            setError("APK for ${app.label} is not directly readable. Export or import it via SAF instead.")
            return
        }
        startAnalysisFromStream(
            displayName = "${app.packageName}.apk",
            openStream = { sourceFile.inputStream() },
            asComparison = false
        )
    }

    fun importAndAnalyzeApkUri(uri: Uri, asComparison: Boolean = false) {
        val resolver = getApplication<Application>().contentResolver
        val displayName = resolveDisplayName(uri) ?: "imported.apk"
        startAnalysisFromStream(
            displayName = displayName,
            openStream = { resolver.openInputStream(uri) },
            asComparison = asComparison
        )
    }

    private fun startAnalysisFromStream(
        displayName: String,
        openStream: () -> java.io.InputStream?,
        asComparison: Boolean
    ) {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    progress = AnalysisProgressState(
                        active = true,
                        label = "Copying artifact immutably...",
                        fraction = 0.04f,
                        fileName = displayName
                    ),
                    errorMessage = null
                )
            }
            try {
                val stream = withContext(Dispatchers.IO) { openStream() }
                if (stream == null) {
                    _uiState.update {
                        it.copy(
                            progress = AnalysisProgressState(),
                            errorMessage = "Could not open the selected file stream."
                        )
                    }
                    return@launch
                }

                val copyResult = workspaceRepo.copyArtifactImmutable(stream)
                if (copyResult.isFailure) {
                    _uiState.update {
                        it.copy(
                            progress = AnalysisProgressState(),
                            errorMessage = "Failed to copy artifact: ${copyResult.exceptionOrNull()?.message}"
                        )
                    }
                    return@launch
                }
                val (artifactFile, _) = copyResult.getOrThrow()

                val analysisResult = withContext(Dispatchers.IO) {
                    ApkAnalyzer.analyzeFile(
                        apkFile = artifactFile,
                        displayName = displayName,
                        storedArtifactPath = artifactFile.absolutePath,
                        onProgress = { p ->
                            _uiState.update { st ->
                                st.copy(
                                    progress = AnalysisProgressState(
                                        active = true,
                                        label = p.stage,
                                        fraction = p.fraction,
                                        fileName = displayName
                                    )
                                )
                            }
                        }
                    )
                }

                if (analysisResult.isFailure) {
                    _uiState.update {
                        it.copy(
                            progress = AnalysisProgressState(),
                            errorMessage = analysisResult.exceptionOrNull()?.message ?: "Analysis failed."
                        )
                    }
                    return@launch
                }

                val parsed = analysisResult.getOrThrow()
                val targetProjectId = _uiState.value.activeProject?.id
                workspaceRepo.saveAnalysisSession(parsed, targetProjectId)
                val updatedSessions = workspaceRepo.loadSessionIndex()
                val updatedProjects = workspaceRepo.loadProjects()

                if (asComparison && _uiState.value.currentAnalysis != null) {
                    val left = _uiState.value.currentAnalysis!!
                    val diff = withContext(Dispatchers.Default) { ApkComparator.compare(left, parsed) }
                    _uiState.update {
                        it.copy(
                            comparisonTarget = parsed,
                            comparisonResult = diff,
                            sessionIndex = updatedSessions,
                            projects = updatedProjects,
                            progress = AnalysisProgressState(),
                            statusMessage = "Compared against ${parsed.fileName}."
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            currentAnalysis = parsed,
                            comparisonTarget = null,
                            comparisonResult = null,
                            sessionIndex = updatedSessions,
                            projects = updatedProjects,
                            progress = AnalysisProgressState(),
                            statusMessage = "Analyzed ${parsed.fileName} (${parsed.perfMetrics.analysisDurationMs} ms)."
                        )
                    }
                    loadHexPage(0L)
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        progress = AnalysisProgressState(),
                        statusMessage = "Analysis cancelled."
                    )
                }
            }
        }
    }

    fun cancelAnalysis() {
        analysisJob?.cancel()
    }

    fun openSession(sessionId: String, onLoaded: () -> Unit = {}) {
        viewModelScope.launch {
            val loaded = workspaceRepo.loadAnalysisSession(sessionId)
            if (loaded == null) {
                setError("Could not load saved session.")
                return@launch
            }
            _uiState.update {
                it.copy(
                    currentAnalysis = loaded,
                    comparisonTarget = null,
                    comparisonResult = null,
                    hexSearchResults = emptyList(),
                    hexSearchError = null
                )
            }
            loadHexPage(0L)
            onLoaded()
        }
    }

    fun loadHexPage(fileOffset: Long) {
        val analysis = _uiState.value.currentAnalysis ?: return
        val file = analysis.storedArtifactPath?.let { File(it) }
            ?: workspaceRepo.getArtifactFile(analysis.sha256)
            ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val length = file.length()
            val clamped = fileOffset.coerceIn(0L, (length - HexExplorer.DEFAULT_PAGE_BYTES).coerceAtLeast(0L))
            val chunk = HexExplorer.readChunk(file, clamped, HexExplorer.DEFAULT_PAGE_BYTES)
            val lines = HexExplorer.formatHexLines(chunk, clamped, bytesPerLine = 8)
            _uiState.update {
                it.copy(
                    hexLines = lines,
                    hexOffset = clamped,
                    hexFileLength = length
                )
            }
        }
    }

    fun searchHex(query: String, isHexMode: Boolean) {
        val analysis = _uiState.value.currentAnalysis ?: return
        val file = analysis.storedArtifactPath?.let { File(it) }
            ?: workspaceRepo.getArtifactFile(analysis.sha256)
            ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (isHexMode) {
                val res = HexExplorer.searchHexPattern(file, query)
                if (res.isFailure) {
                    _uiState.update { it.copy(hexSearchError = res.exceptionOrNull()?.message, hexSearchResults = emptyList()) }
                } else {
                    _uiState.update { it.copy(hexSearchError = null, hexSearchResults = res.getOrThrow()) }
                }
            } else {
                val hits = HexExplorer.searchAscii(file, query)
                _uiState.update { it.copy(hexSearchError = null, hexSearchResults = hits) }
            }
        }
    }

    // Export preparation (SAF CreateDocument picks destination)
    fun prepareJsonExport() {
        val analysis = _uiState.value.currentAnalysis ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val json = ReportExporter.toJson(analysis)
            val safeName = analysis.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val summary = workspaceRepo.saveReport(
                title = "${analysis.fileName} (JSON)",
                format = "JSON",
                content = json,
                artifactSha256 = analysis.sha256,
                projectId = _uiState.value.activeProject?.id
            )
            val updatedProjects = workspaceRepo.loadProjects()
            _uiState.update {
                it.copy(
                    projects = updatedProjects,
                    pendingExportContent = json,
                    pendingExportMimeType = "application/json",
                    pendingExportFileName = "${safeName}_report.json",
                    statusMessage = "Saved JSON report (${summary.format}). Choose destination to export."
                )
            }
        }
    }

    fun prepareTextExport() {
        val analysis = _uiState.value.currentAnalysis ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val text = ReportExporter.toHumanReadableText(analysis)
            val safeName = analysis.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val summary = workspaceRepo.saveReport(
                title = "${analysis.fileName} (Report)",
                format = "TEXT",
                content = text,
                artifactSha256 = analysis.sha256,
                projectId = _uiState.value.activeProject?.id
            )
            val updatedProjects = workspaceRepo.loadProjects()
            _uiState.update {
                it.copy(
                    projects = updatedProjects,
                    pendingExportContent = text,
                    pendingExportMimeType = "text/plain",
                    pendingExportFileName = "${safeName}_report.txt",
                    statusMessage = "Saved report (${summary.format}). Choose destination to export."
                )
            }
        }
    }

    fun writePendingExportToUri(uri: Uri) {
        val content = _uiState.value.pendingExportContent ?: return
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("Output stream unavailable")
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        pendingExportContent = null,
                        statusMessage = "Report exported via Storage Access Framework."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        pendingExportContent = null,
                        errorMessage = "Export failed: ${err.message}"
                    )
                }
            }
        }
    }

    fun clearPendingExport() {
        _uiState.update { it.copy(pendingExportContent = null) }
    }

    // Projects CRUD
    fun createProject(name: String, notes: String = "") {
        viewModelScope.launch {
            val created = workspaceRepo.createProject(name, notes)
            val updated = workspaceRepo.loadProjects()
            _uiState.update {
                it.copy(
                    projects = updated,
                    activeProjectId = created.id,
                    statusMessage = "Created project \"${created.name}\"."
                )
            }
        }
    }

    fun selectProject(projectId: String) {
        _uiState.update { it.copy(activeProjectId = projectId) }
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch {
            val updated = workspaceRepo.renameProject(projectId, newName)
            _uiState.update { it.copy(projects = updated, statusMessage = "Renamed project.") }
        }
    }

    fun updateProjectNotes(projectId: String, notes: String) {
        viewModelScope.launch {
            val updated = workspaceRepo.updateProjectNotes(projectId, notes)
            _uiState.update { it.copy(projects = updated, statusMessage = "Notes saved.") }
        }
    }

    fun deleteProject(projectId: String, deleteInternalCopies: Boolean) {
        viewModelScope.launch {
            val updated = workspaceRepo.deleteProject(projectId, deleteInternalCopies)
            _uiState.update {
                it.copy(
                    projects = updated,
                    activeProjectId = if (it.activeProjectId == projectId) updated.firstOrNull()?.id else it.activeProjectId,
                    statusMessage = if (deleteInternalCopies) {
                        "Project and unreferenced internal artifact copies deleted. Original user files untouched."
                    } else {
                        "Project deleted. Original user files and artifact copies kept."
                    }
                )
            }
        }
    }

    // AI Config & Evidence-Linked Chat
    fun saveAiConfig(config: AiProviderConfig, newApiKey: String?) {
        val check = AiAssistantClient.validateEndpointUrl(config.endpointUrl)
        if (config.endpointUrl.isNotBlank() && check.isFailure) {
            setError(check.exceptionOrNull()?.message ?: "Invalid endpoint URL.")
            return
        }
        val res = aiConfigRepo.saveConfig(config, newApiKey)
        if (res.isFailure) {
            setError("Failed to encrypt API key via Android Keystore: ${res.exceptionOrNull()?.message}")
            return
        }
        val saved = res.getOrThrow()
        _uiState.update {
            it.copy(
                aiConfig = saved,
                capabilities = ExternalEngineAdapters.evaluateCapabilities(saved, it.overlayEnabled),
                aiConnectionState = if (saved.hasStoredApiKey) AiConnectionState.NotConfigured else AiConnectionState.NotConfigured,
                statusMessage = "AI settings saved securely (Keystore AES-256-GCM)."
            )
        }
    }

    fun clearAiApiKey() {
        aiConfigRepo.clearApiKey()
        val updated = aiConfigRepo.loadConfig()
        _uiState.update {
            it.copy(
                aiConfig = updated,
                capabilities = ExternalEngineAdapters.evaluateCapabilities(updated, it.overlayEnabled),
                aiConnectionState = AiConnectionState.NotConfigured,
                statusMessage = "Stored API key removed."
            )
        }
    }

    fun testAiConnection() {
        val cfg = _uiState.value.aiConfig
        val key = aiConfigRepo.readDecryptedApiKey()
        if (key.isNullOrBlank()) {
            _uiState.update { it.copy(aiConnectionState = AiConnectionState.Failed("No API key stored.")) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(aiConnectionState = AiConnectionState.Testing) }
            val result = AiAssistantClient.testConnection(cfg, key)
            result.onSuccess { resp ->
                _uiState.update {
                    it.copy(
                        aiConnectionState = AiConnectionState.Connected(resp.modelUsed, resp.latencyMs),
                        statusMessage = "AI connection verified (${resp.modelUsed}, ${resp.latencyMs} ms)."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(aiConnectionState = AiConnectionState.Failed(err.message ?: "Connection failed."))
                }
            }
        }
    }

    fun requestAiPrompt(userPrompt: String) {
        val trimmed = userPrompt.trim()
        if (trimmed.isEmpty()) return
        val cfg = _uiState.value.aiConfig
        if (!cfg.hasStoredApiKey || cfg.endpointUrl.isBlank() || cfg.primaryModel.isBlank()) {
            setError("Configure your HTTPS AI endpoint, model ID, and API key in Settings first.")
            return
        }
        val payloadPreview = buildEvidenceContext(trimmed)
        if (cfg.requireConsentBeforeSend) {
            _uiState.update {
                it.copy(pendingAiPrompt = trimmed, pendingAiPayloadPreview = payloadPreview)
            }
        } else {
            executeAiSend(trimmed, payloadPreview)
        }
    }

    fun confirmPendingAiSend() {
        val prompt = _uiState.value.pendingAiPrompt ?: return
        val payload = _uiState.value.pendingAiPayloadPreview ?: return
        _uiState.update { it.copy(pendingAiPrompt = null, pendingAiPayloadPreview = null) }
        executeAiSend(prompt, payload)
    }

    fun dismissPendingAiSend() {
        _uiState.update { it.copy(pendingAiPrompt = null, pendingAiPayloadPreview = null) }
    }

    fun cancelAiRequest() {
        aiJob?.cancel()
        _uiState.update { it.copy(aiBusy = false, statusMessage = "AI request cancelled.") }
    }

    fun clearActiveProjectChat() {
        val projectId = _uiState.value.activeProject?.id ?: return
        viewModelScope.launch {
            val updated = workspaceRepo.clearProjectChat(projectId)
            _uiState.update { it.copy(projects = updated, statusMessage = "Chat cleared.") }
        }
    }

    private fun executeAiSend(userPrompt: String, evidenceContext: String) {
        aiJob?.cancel()
        aiJob = viewModelScope.launch {
            val cfg = _uiState.value.aiConfig
            val key = aiConfigRepo.readDecryptedApiKey()
            if (key.isNullOrBlank()) {
                setError("Stored API key could not be read.")
                return@launch
            }

            val project = _uiState.value.activeProject ?: workspaceRepo.createProject("Default Analysis")
            val userMsg = AiMessage(
                id = UUID.randomUUID().toString(),
                role = "user",
                content = userPrompt,
                timestampEpochMs = System.currentTimeMillis()
            )
            var projects = workspaceRepo.appendAiMessage(project.id, userMsg)
            _uiState.update { it.copy(projects = projects, activeProjectId = project.id, aiBusy = true) }

            val sysPrompt = """
                You are an evidence-grounded Android static APK analysis assistant.
                Rules:
                - Base every factual claim strictly on the EVIDENCE block provided below.
                - Clearly distinguish confirmed facts from interpretation and state confidence.
                - If evidence is missing or insufficient, say "Insufficient evidence" — NEVER invent functions, vulnerabilities, addresses, runtime behavior, or test results.
                - Note that static analysis cannot prove runtime safety.
            """.trimIndent()

            val fullUserMsg = "QUESTION:\n$userPrompt\n\n$evidenceContext"
            val result = AiAssistantClient.sendChat(cfg, key, sysPrompt, fullUserMsg)

            val analysis = _uiState.value.currentAnalysis
            val links = if (analysis != null) {
                buildList {
                    add(
                        EvidenceLink(
                            label = "Manifest & SDK",
                            artifactSha256 = analysis.sha256,
                            sourcePath = "AndroidManifest.xml",
                            ruleOrSection = "Manifest Parser v${analysis.engineVersion}"
                        )
                    )
                    analysis.findings.take(4).forEach { f ->
                        add(
                            EvidenceLink(
                                label = "${f.ruleId}: ${f.title}",
                                artifactSha256 = analysis.sha256,
                                sourcePath = f.evidenceLocation,
                                ruleOrSection = "Rule v${f.ruleVersion}"
                            )
                        )
                    }
                }
            } else emptyList()

            val assistantMsg = result.fold(
                onSuccess = { resp ->
                    AiMessage(
                        id = UUID.randomUUID().toString(),
                        role = "assistant",
                        content = resp.text,
                        timestampEpochMs = System.currentTimeMillis(),
                        modelUsed = resp.modelUsed,
                        fallbackNote = if (resp.fallbackAttempted) {
                            "Fallback used (${resp.attemptedModels.joinToString(" -> ")})"
                        } else null,
                        confidenceNote = "Interpretation based solely on static evidence summary sent (${resp.latencyMs} ms). Verify directly in tabs.",
                        evidenceLinks = links
                    )
                },
                onFailure = { err ->
                    AiMessage(
                        id = UUID.randomUUID().toString(),
                        role = "assistant",
                        content = err.message ?: "AI request failed.",
                        timestampEpochMs = System.currentTimeMillis(),
                        isError = true
                    )
                }
            )
            projects = workspaceRepo.appendAiMessage(project.id, assistantMsg)
            _uiState.update { it.copy(projects = projects, aiBusy = false) }
        }
    }

    private fun buildEvidenceContext(prompt: String): String {
        val analysis = _uiState.value.currentAnalysis ?: return "EVIDENCE:\n(No APK analyzed yet. State clearly that evidence is unavailable.)"
        return buildString {
            appendLine("EVIDENCE (derived summary only — raw APK and API keys are NOT sent):")
            appendLine("Artifact: ${analysis.fileName} (${analysis.fileSizeBytes} bytes)")
            appendLine("SHA-256: ${analysis.sha256}")
            appendLine("Package: ${analysis.manifest.packageName ?: "unknown"} v${analysis.manifest.versionName ?: "?"} (code=${analysis.manifest.versionCode ?: "?"})")
            appendLine("SDK: min=${analysis.manifest.minSdk} target=${analysis.manifest.targetSdk}")
            appendLine("Flags: debuggable=${analysis.manifest.debuggable}, allowBackup=${analysis.manifest.allowBackup}, usesCleartextTraffic=${analysis.manifest.usesCleartextTraffic}")
            appendLine("Permissions (${analysis.manifest.permissions.size}): ${analysis.manifest.permissions.take(30).joinToString()}")
            appendLine("Components (${analysis.manifest.components.size}), DEX files (${analysis.dexFiles.size}), Native libs (${analysis.elfLibraries.size})")
            appendLine("Signing note: ${analysis.signing.note}")
            appendLine("Static findings (${analysis.findings.size}):")
            analysis.findings.take(12).forEach { f ->
                appendLine("- [${f.severity.label}] ${f.ruleId}: ${f.title} @ ${f.evidenceLocation}")
            }
            if (analysis.findings.isEmpty()) {
                appendLine("- None matched active static rules (not detected != safe).")
            }
        }
    }

    // Theme, motion & overlay controls
    fun setThemeMode(mode: ThemeMode) {
        aiConfigRepo.saveThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setReducedMotion(enabled: Boolean) {
        aiConfigRepo.saveReducedMotion(enabled)
        _uiState.update { it.copy(reducedMotion = enabled) }
    }

    fun toggleOverlay(enable: Boolean): Boolean {
        val ctx = getApplication<Application>()
        if (enable && !Settings.canDrawOverlays(ctx)) {
            setError("Grant 'Display over other apps' permission first to enable the quick-return launcher.")
            return false
        }
        val intent = Intent(ctx, FloatingLauncherService::class.java)
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        } else {
            ctx.stopService(intent)
        }
        _uiState.update {
            it.copy(
                overlayEnabled = enable,
                capabilities = ExternalEngineAdapters.evaluateCapabilities(it.aiConfig, enable),
                statusMessage = if (enable) "Quick-return launcher enabled." else "Quick-return launcher stopped."
            )
        }
        return true
    }

    fun setStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun setError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()
}
