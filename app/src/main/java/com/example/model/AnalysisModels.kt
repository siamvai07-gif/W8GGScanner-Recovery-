package com.example.model

enum class Severity(val rank: Int, val label: String) {
    CRITICAL(4, "Critical"),
    HIGH(3, "High"),
    MEDIUM(2, "Medium"),
    LOW(1, "Low"),
    INFO(0, "Info")
}

data class Provenance(
    val artifactName: String,
    val artifactSha256: String,
    val sourcePath: String,
    val engineName: String,
    val engineVersion: String,
    val timestampEpochMs: Long,
    val limitations: String
)

data class IntentFilterInfo(
    val actions: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val dataSchemes: List<String> = emptyList()
)

data class ComponentInfo(
    val type: String, // activity, activity-alias, service, receiver, provider
    val name: String,
    val exported: Boolean?,
    val exportedImplicitlyByIntentFilter: Boolean = false,
    val permission: String? = null,
    val intentFilters: List<IntentFilterInfo> = emptyList()
)

data class ManifestInfo(
    val packageName: String? = null,
    val versionCode: Long? = null,
    val versionName: String? = null,
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
    val compileSdk: Int? = null,
    val debuggable: Boolean? = null,
    val allowBackup: Boolean? = null,
    val usesCleartextTraffic: Boolean? = null,
    val extractNativeLibs: Boolean? = null,
    val testOnly: Boolean? = null,
    val permissions: List<String> = emptyList(),
    val components: List<ComponentInfo> = emptyList(),
    val rawXmlPreview: String = "",
    val parseError: String? = null,
    val provenance: Provenance
)

data class ZipEntryRecord(
    val path: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val method: String,
    val crc32Hex: String,
    val sha256: String?,
    val category: String // Manifest, DEX, Native, Resource, Assets, Signing, Other
)

data class DexSummary(
    val entryPath: String,
    val valid: Boolean,
    val version: String,
    val fileSize: Long,
    val checksumHex: String,
    val stringCount: Int,
    val typeCount: Int,
    val protoCount: Int,
    val fieldCount: Int,
    val methodCount: Int,
    val classCount: Int,
    val sampleClasses: List<String>,
    val sampleStrings: List<String>,
    val sha256: String,
    val error: String? = null,
    val provenance: Provenance
)

data class ElfSummary(
    val entryPath: String,
    val abiFolder: String,
    val valid: Boolean,
    val elfClass: String,     // ELF32 / ELF64
    val endianness: String,   // Little / Big
    val machine: String,      // AArch64, ARM, x86_64, x86, etc.
    val type: String,         // Shared object, Executable, etc.
    val sectionCount: Int,
    val programHeaderCount: Int,
    val entryPointHex: String,
    val sizeBytes: Long,
    val sha256: String,
    val error: String? = null,
    val provenance: Provenance
)

data class SigningCertInfo(
    val entryPath: String,
    val schemeLabel: String, // e.g. JAR v1 (META-INF/*.RSA) or PackageArchiveInfo
    val subjectDn: String,
    val issuerDn: String,
    val serialHex: String,
    val algorithm: String,
    val validFromEpochMs: Long,
    val validToEpochMs: Long,
    val sha256Fingerprint: String,
    val isDebugSubject: Boolean
)

data class SigningReport(
    val certificates: List<SigningCertInfo> = emptyList(),
    val v1EntriesFound: List<String> = emptyList(),
    val hasApkSigBlockV2Plus: Boolean = false,
    val note: String = "",
    val provenance: Provenance
)

data class SecurityFinding(
    val id: String,
    val ruleId: String,
    val ruleVersion: String,
    val title: String,
    val severity: Severity,
    val description: String,
    val evidenceLocation: String,
    val evidenceExcerpt: String,
    val remediation: String,
    val limitations: String,
    val masvsMapping: String? = null,
    val provenance: Provenance
)

data class PerfMetrics(
    val totalApkBytes: Long,
    val dexBytes: Long,
    val nativeBytes: Long,
    val resourceBytes: Long,
    val assetBytes: Long,
    val otherBytes: Long,
    val analysisDurationMs: Long,
    val jvmHeapUsedStartBytes: Long,
    val jvmHeapUsedPeakDeltaBytes: Long,
    val entryCount: Int,
    val hashedEntryCount: Int
)

data class ApkAnalysisResult(
    val id: String,
    val fileName: String,
    val storedArtifactPath: String?,
    val fileSizeBytes: Long,
    val sha256: String,
    val sha1: String,
    val analyzedAtEpochMs: Long,
    val engineVersion: String,
    val manifest: ManifestInfo,
    val entries: List<ZipEntryRecord>,
    val dexFiles: List<DexSummary>,
    val elfLibraries: List<ElfSummary>,
    val resourcePathsSample: List<String>,
    val resourceTotalCount: Int,
    val signing: SigningReport,
    val findings: List<SecurityFinding>,
    val perfMetrics: PerfMetrics,
    val warnings: List<String> = emptyList()
)

data class DiffItem(
    val label: String,
    val beforeValue: String,
    val afterValue: String,
    val changeType: String // Added, Removed, Modified
)

data class ApkComparisonResult(
    val leftName: String,
    val leftSha256: String,
    val rightName: String,
    val rightSha256: String,
    val metadataDiffs: List<DiffItem>,
    val addedPermissions: List<String>,
    val removedPermissions: List<String>,
    val addedComponents: List<String>,
    val removedComponents: List<String>,
    val addedEntries: List<String>,
    val removedEntries: List<String>,
    val modifiedEntries: List<DiffItem>,
    val sizeDeltaBytes: Long,
    val dexBytesDelta: Long,
    val nativeBytesDelta: Long,
    val comparedAtEpochMs: Long
)

data class HexSearchResult(
    val fileOffset: Long,
    val matchedPreview: String,
    val label: String = "File Offset"
)

data class InstalledAppRecord(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val targetSdk: Int,
    val minSdk: Int,
    val isSystemApp: Boolean,
    val hasLauncherIntent: Boolean,
    val sourceApkReadable: Boolean
)
