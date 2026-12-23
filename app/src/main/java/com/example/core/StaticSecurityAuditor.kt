package com.example.core

import com.example.model.DexSummary
import com.example.model.ElfSummary
import com.example.model.ManifestInfo
import com.example.model.Provenance
import com.example.model.SecurityFinding
import com.example.model.Severity
import com.example.model.SigningReport
import com.example.model.ZipEntryRecord

/**
 * Versioned offline static security & permission rule evaluator.
 * Static rules CANNOT prove runtime safety — absence of findings means "not detected", not "safe".
 */
object StaticSecurityAuditor {
    const val RULESET_NAME = "Built-in Static Ruleset"
    const val RULESET_VERSION = "1.0.0"

    private val HIGH_RISK_PERMISSIONS = mapOf(
        "android.permission.SYSTEM_ALERT_WINDOW" to "Can draw overlays over other apps (potential tapjacking risk if misused).",
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to "Grants deep UI observation and automation access across apps.",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "Allows requesting installation of APKs outside app stores.",
        "android.permission.MANAGE_EXTERNAL_STORAGE" to "Grants broad read/write access across shared external storage.",
        "android.permission.QUERY_ALL_PACKAGES" to "Exposes the full installed-package inventory.",
        "android.permission.READ_SMS" to "Allows reading SMS messages (including OTP codes).",
        "android.permission.RECEIVE_SMS" to "Allows intercepting incoming SMS broadcasts.",
        "android.permission.READ_CALL_LOG" to "Allows reading user call history.",
        "android.permission.RECORD_AUDIO" to "Allows capturing microphone audio when permitted.",
        "android.permission.CAMERA" to "Allows capturing camera frames when permitted.",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "Allows location access while the app is not in the foreground."
    )

    private val DANGEROUS_CLEARTEXT_KEYWORDS = listOf("http://", "ws://")

    fun evaluate(
        artifactName: String,
        artifactSha256: String,
        manifest: ManifestInfo,
        dexFiles: List<DexSummary>,
        elfLibraries: List<ElfSummary>,
        entries: List<ZipEntryRecord>,
        signing: SigningReport,
        timestampEpochMs: Long
    ): List<SecurityFinding> {
        val findings = mutableListOf<SecurityFinding>()

        fun prov(sourcePath: String, extraLimit: String = ""): Provenance = Provenance(
            artifactName = artifactName,
            artifactSha256 = artifactSha256,
            sourcePath = sourcePath,
            engineName = RULESET_NAME,
            engineVersion = RULESET_VERSION,
            timestampEpochMs = timestampEpochMs,
            limitations = "Static check only; cannot confirm runtime exploitability or absence of issues. $extraLimit".trim()
        )

        // RULE-M01: Debuggable flag enabled
        if (manifest.debuggable == true) {
            findings.add(
                SecurityFinding(
                    id = "M01",
                    ruleId = "STAT-M01",
                    ruleVersion = RULESET_VERSION,
                    title = "Application marked debuggable",
                    severity = Severity.HIGH,
                    description = "android:debuggable=\"true\" allows attaching debuggers and inspecting runtime state on non-production builds.",
                    evidenceLocation = "AndroidManifest.xml -> <application>",
                    evidenceExcerpt = "android:debuggable=\"true\"",
                    remediation = "Ensure release builds explicitly omit android:debuggable or set it to false.",
                    limitations = "Does not verify whether the APK is a private internal debug build.",
                    masvsMapping = "MASVS-RESILIENCE-2",
                    provenance = prov("AndroidManifest.xml")
                )
            )
        }

        // RULE-M02: Cleartext traffic allowed explicitly
        if (manifest.usesCleartextTraffic == true) {
            findings.add(
                SecurityFinding(
                    id = "M02",
                    ruleId = "STAT-M02",
                    ruleVersion = RULESET_VERSION,
                    title = "Cleartext network traffic permitted",
                    severity = Severity.MEDIUM,
                    description = "android:usesCleartextTraffic=\"true\" permits unencrypted HTTP/WS connections unless restricted by network_security_config.",
                    evidenceLocation = "AndroidManifest.xml -> <application>",
                    evidenceExcerpt = "android:usesCleartextTraffic=\"true\"",
                    remediation = "Set usesCleartextTraffic=\"false\" and use TLS 1.2+ with a strict network_security_config.",
                    limitations = "Cannot verify whether a separate network_security_config XML overrides specific domains.",
                    masvsMapping = "MASVS-NETWORK-1",
                    provenance = prov("AndroidManifest.xml")
                )
            )
        }

        // RULE-M03: Backups enabled
        if (manifest.allowBackup == true) {
            findings.add(
                SecurityFinding(
                    id = "M03",
                    ruleId = "STAT-M03",
                    ruleVersion = RULESET_VERSION,
                    title = "Application data backup enabled",
                    severity = Severity.LOW,
                    description = "android:allowBackup=\"true\" permits app data to be included in OS backup/transfer flows unless excluded via backup rules.",
                    evidenceLocation = "AndroidManifest.xml -> <application>",
                    evidenceExcerpt = "android:allowBackup=\"true\"",
                    remediation = "Set allowBackup=\"false\" or exclude sensitive files in data_extraction_rules.xml.",
                    limitations = "Does not parse referenced backup_rules.xml or data_extraction_rules.xml contents.",
                    masvsMapping = "MASVS-STORAGE-2",
                    provenance = prov("AndroidManifest.xml")
                )
            )
        }

        // RULE-M04: Exported components without explicit permission
        val unprotectedExported = manifest.components.filter {
            val isExported = it.exported == true || it.exportedImplicitlyByIntentFilter
            val isLauncher = it.intentFilters.any { f ->
                "android.intent.action.MAIN" in f.actions &&
                    "android.intent.category.LAUNCHER" in f.categories
            }
            isExported && it.permission.isNullOrBlank() && !isLauncher
        }
        if (unprotectedExported.isNotEmpty()) {
            val sample = unprotectedExported.take(8).joinToString(", ") { "${it.type}:${it.name}" }
            findings.add(
                SecurityFinding(
                    id = "M04",
                    ruleId = "STAT-M04",
                    ruleVersion = RULESET_VERSION,
                    title = "Exported components without permission guard (${unprotectedExported.size})",
                    severity = Severity.MEDIUM,
                    description = "Components marked exported=\"true\" (or implicitly exported via intent-filter) lack an android:permission attribute, exposing their entry points to other apps.",
                    evidenceLocation = "AndroidManifest.xml -> components",
                    evidenceExcerpt = sample + if (unprotectedExported.size > 8) " (+${unprotectedExported.size - 8} more)" else "",
                    remediation = "Set exported=\"false\" for internal components or protect intentionally shared entry points with signature/custom permissions and strict input validation.",
                    limitations = "Does not inspect Java/Kotlin handler code to determine whether callers or Intent inputs are validated at runtime.",
                    masvsMapping = "MASVS-PLATFORM-1",
                    provenance = prov("AndroidManifest.xml")
                )
            )
        }

        // RULE-M05: Low targetSdkVersion
        val targetSdk = manifest.targetSdk
        if (targetSdk != null && targetSdk < 33) {
            findings.add(
                SecurityFinding(
                    id = "M05",
                    ruleId = "STAT-M05",
                    ruleVersion = RULESET_VERSION,
                    title = "Legacy targetSdkVersion ($targetSdk)",
                    severity = Severity.LOW,
                    description = "Targeting an older Android API level opts out of newer platform security defaults (runtime notification permissions, stricter exported-component and intent rules).",
                    evidenceLocation = "AndroidManifest.xml -> <uses-sdk>",
                    evidenceExcerpt = "android:targetSdkVersion=\"$targetSdk\"",
                    remediation = "Update targetSdkVersion to a modern Android API level and verify platform behavior changes.",
                    limitations = "Manifest targetSdk alone does not indicate whether compatibility mitigations exist in code.",
                    masvsMapping = "MASVS-PLATFORM-1",
                    provenance = prov("AndroidManifest.xml")
                )
            )
        }

        // RULE-P01: Sensitive permissions present
        val matchedPerms = manifest.permissions.mapNotNull { perm ->
            HIGH_RISK_PERMISSIONS[perm]?.let { perm to it }
        }
        if (matchedPerms.isNotEmpty()) {
            val highest = if (matchedPerms.any { (p, _) ->
                    p.endsWith("BIND_ACCESSIBILITY_SERVICE") || p.endsWith("READ_SMS") || p.endsWith("RECEIVE_SMS")
                }
            ) Severity.MEDIUM else Severity.INFO

            findings.add(
                SecurityFinding(
                    id = "P01",
                    ruleId = "STAT-P01",
                    ruleVersion = RULESET_VERSION,
                    title = "High-sensitivity permissions declared (${matchedPerms.size})",
                    severity = highest,
                    description = matchedPerms.joinToString("\n") { (p, reason) -> "• $p: $reason" },
                    evidenceLocation = "AndroidManifest.xml -> <uses-permission>",
                    evidenceExcerpt = matchedPerms.joinToString(", ") { it.first },
                    remediation = "Verify each permission is strictly required for a documented user-facing feature and follow least-privilege alternatives (e.g., SAF, Photo Picker).",
                    limitations = "Declaring a permission does not confirm whether it is granted or actively invoked at runtime.",
                    masvsMapping = "MASVS-PLATFORM-1",
                    provenance = prov("AndroidManifest.xml")
                )
            )
        }

        // RULE-S01: Debug signing certificate subject
        if (signing.certificates.any { it.isDebugSubject }) {
            val cert = signing.certificates.first { it.isDebugSubject }
            findings.add(
                SecurityFinding(
                    id = "S01",
                    ruleId = "STAT-S01",
                    ruleVersion = RULESET_VERSION,
                    title = "Signed with a debug-style certificate",
                    severity = Severity.MEDIUM,
                    description = "Certificate subject matches a typical Android Debug key pattern.",
                    evidenceLocation = cert.entryPath,
                    evidenceExcerpt = cert.subjectDn,
                    remediation = "Release builds must be signed with a dedicated, protected release keystore.",
                    limitations = "Checks only subject DN string pattern from recovered certificate metadata; does not validate full trust chains.",
                    masvsMapping = "MASVS-RESILIENCE-1",
                    provenance = prov(cert.entryPath)
                )
            )
        } else if (signing.certificates.isEmpty()) {
            findings.add(
                SecurityFinding(
                    id = "S02",
                    ruleId = "STAT-S02",
                    ruleVersion = RULESET_VERSION,
                    title = "No v1 signing certificate extracted",
                    severity = Severity.INFO,
                    description = if (signing.hasApkSigBlockV2Plus) {
                        "APK Signature Scheme v2+ block signature marker detected, but no JAR v1 META-INF certificate file was present for pure-Kotlin X.509 parsing."
                    } else {
                        "No JAR v1 certificate file or APK Sig Block v2+ marker was found. The APK may be unsigned or use an unsupported layout."
                    },
                    evidenceLocation = "META-INF/ & APK Signing Block",
                    evidenceExcerpt = signing.note.ifBlank { "certificates=0" },
                    remediation = "Verify the APK signature with apksigner on a workstation before trusting or installing.",
                    limitations = "Built-in offline parser inspects JAR v1 X.509 entries and checks for APK Sig Block v2+ magic only; full cryptographic v2/v3 verification requires apksigner.",
                    provenance = prov("META-INF/")
                )
            )
        }

        // RULE-N01: Native library ABI check for arm64-v8a
        if (elfLibraries.isNotEmpty()) {
            val hasArm64 = elfLibraries.any { it.abiFolder == "arm64-v8a" }
            if (!hasArm64) {
                findings.add(
                    SecurityFinding(
                        id = "N01",
                        ruleId = "STAT-N01",
                        ruleVersion = RULESET_VERSION,
                        title = "Native libraries missing arm64-v8a ABI",
                        severity = Severity.INFO,
                        description = "Native .so libraries exist (${elfLibraries.map { it.abiFolder }.distinct().joinToString()}) without an arm64-v8a folder.",
                        evidenceLocation = "lib/",
                        evidenceExcerpt = elfLibraries.take(5).joinToString(", ") { it.entryPath },
                        remediation = "Build and include arm64-v8a libraries for modern 64-bit Android devices.",
                        limitations = "Checks folder structure inside APK only.",
                        provenance = prov("lib/")
                    )
                )
            }
        }

        // RULE-D01: Cleartext URL strings sampled in DEX
        val cleartextUrls = dexFiles
            .flatMap { d -> d.sampleStrings.map { d.entryPath to it } }
            .filter { (_, str) ->
                DANGEROUS_CLEARTEXT_KEYWORDS.any { str.startsWith(it, ignoreCase = true) } &&
                    !str.contains("schemas.android.com") &&
                    !str.contains("www.w3.org") &&
                    !str.contains("xmlpull.org")
            }
            .distinctBy { it.second }
            .take(8)
        if (cleartextUrls.isNotEmpty()) {
            findings.add(
                SecurityFinding(
                    id = "D01",
                    ruleId = "STAT-D01",
                    ruleVersion = RULESET_VERSION,
                    title = "Sampled cleartext URL literals in DEX (${cleartextUrls.size})",
                    severity = Severity.INFO,
                    description = "Sampled string tables contain HTTP/WS URL literals. Some may be namespace URIs or documentation rather than live endpoints.",
                    evidenceLocation = cleartextUrls.first().first,
                    evidenceExcerpt = cleartextUrls.joinToString("\n") { "${it.first}: ${it.second}" },
                    remediation = "Review whether any endpoint is contacted over unencrypted HTTP/WS and migrate active endpoints to HTTPS/WSS.",
                    limitations = "Inspects only sampled DEX string tables (first entries per DEX). Not exhaustive.",
                    masvsMapping = "MASVS-NETWORK-1",
                    provenance = prov(cleartextUrls.first().first)
                )
            )
        }

        // RULE-Z01: Unexpected nested archives or executable scripts
        val interestingEntries = entries.filter {
            val lower = it.path.lowercase()
            lower.endsWith(".apk") || lower.endsWith(".jar") || lower.endsWith(".sh") || lower.endsWith(".lua")
        }.take(10)
        if (interestingEntries.isNotEmpty()) {
            findings.add(
                SecurityFinding(
                    id = "Z01",
                    ruleId = "STAT-Z02",
                    ruleVersion = RULESET_VERSION,
                    title = "Embedded archives or script files (${interestingEntries.size})",
                    severity = Severity.INFO,
                    description = "Archive contains nested .apk, .jar, .sh, or .lua entries that merit manual review.",
                    evidenceLocation = interestingEntries.first().path,
                    evidenceExcerpt = interestingEntries.joinToString(", ") { it.path },
                    remediation = "Confirm embedded archives or scripts are expected, signed, and never dynamically executed from untrusted sources.",
                    limitations = "Filename extension check only; does not inspect embedded archive contents.",
                    masvsMapping = "MASVS-CODE-4",
                    provenance = prov(interestingEntries.first().path)
                )
            )
        }

        return findings.sortedByDescending { it.severity.rank }
    }
}
