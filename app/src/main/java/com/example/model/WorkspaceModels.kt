package com.example.model

data class EvidenceLink(
    val label: String,
    val artifactSha256: String,
    val sourcePath: String,
    val ruleOrSection: String
)

data class AiMessage(
    val id: String,
    val role: String, // user, assistant, system
    val content: String,
    val timestampEpochMs: Long,
    val modelUsed: String? = null,
    val fallbackNote: String? = null,
    val confidenceNote: String? = null,
    val evidenceLinks: List<EvidenceLink> = emptyList(),
    val isError: Boolean = false
)

data class SavedReportSummary(
    val id: String,
    val title: String,
    val format: String, // JSON / Text
    val artifactSha256: String,
    val createdAtEpochMs: Long,
    val filePath: String
)

data class AnalysisSessionSummary(
    val id: String,
    val artifactName: String,
    val artifactSha256: String,
    val packageName: String?,
    val findingCount: Int,
    val criticalOrHighCount: Int,
    val analyzedAtEpochMs: Long,
    val durationMs: Long
)

data class ProjectRecord(
    val id: String,
    val name: String,
    val notes: String = "",
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val artifactSha256s: List<String> = emptyList(),
    val sessionIds: List<String> = emptyList(),
    val reports: List<SavedReportSummary> = emptyList(),
    val aiMessages: List<AiMessage> = emptyList()
)

enum class CapabilityStatus(val label: String) {
    AVAILABLE("Available"),
    UNAVAILABLE("Unavailable"),
    NOT_CONFIGURED("Not Configured"),
    REQUIRES_APPROVAL("Requires Approval")
}

data class ToolCapability(
    val id: String,
    val name: String,
    val category: String, // Built-in Offline, External Engine, Network, Optional System
    val status: CapabilityStatus,
    val versionOrDetail: String,
    val limitation: String
)

data class AdbAllowlistedCommand(
    val id: String,
    val label: String,
    val commandTemplate: String,
    val description: String,
    val readOnly: Boolean = true
)

data class McpServerConfig(
    val id: String,
    val name: String,
    val endpointUrl: String,
    val transport: String, // Streamable HTTP / SSE
    val approvedByUser: Boolean = false,
    val lastCheckStatus: String = "Unverified — no remote server connected"
)
