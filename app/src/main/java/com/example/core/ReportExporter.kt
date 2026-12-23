package com.example.core

import com.example.model.ApkAnalysisResult
import com.google.gson.GsonBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Generates genuine JSON and human-readable Markdown/text analysis reports
 * with hashes, timestamps, rule/engine versions, evidence paths, and limitations.
 */
object ReportExporter {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun toJson(result: ApkAnalysisResult): String {
        val wrapper = linkedMapOf(
            "reportSchemaVersion" to "1.0.0",
            "generatedAtUtc" to formatUtc(System.currentTimeMillis()),
            "engineVersion" to result.engineVersion,
            "staticRulesVersion" to StaticSecurityAuditor.RULESET_VERSION,
            "limitations" to listOf(
                "Offline static analysis only — cannot prove runtime safety or inspect private process memory.",
                "Absence of static findings means 'not detected', not 'safe'.",
                "Disassembly, decompilation, xrefs, and full APK v2/v3 cryptographic verification require external tools."
            ),
            "analysis" to result
        )
        return gson.toJson(wrapper)
    }

    fun toHumanReadableText(result: ApkAnalysisResult): String = buildString {
        appendLine("W8GGScanner Lab — Static APK Analysis Report")
        appendLine("=============================================")
        appendLine("Generated (UTC): ${formatUtc(System.currentTimeMillis())}")
        appendLine("Engine Version : ${result.engineVersion} | Static Rules: ${StaticSecurityAuditor.RULESET_VERSION}")
        appendLine()
        appendLine("1. ARTIFACT IDENTITY")
        appendLine("   File Name : ${result.fileName}")
        appendLine("   Size      : ${result.fileSizeBytes} bytes")
        appendLine("   SHA-256   : ${result.sha256}")
        appendLine("   SHA-1     : ${result.sha1}")
        appendLine("   Analyzed  : ${formatUtc(result.analyzedAtEpochMs)}")
        appendLine()
        appendLine("2. MANIFEST & SDK METADATA")
        appendLine("   Package     : ${result.manifest.packageName ?: "(unavailable)"}")
        appendLine("   Version     : ${result.manifest.versionName ?: "(none)"} (code=${result.manifest.versionCode ?: "?"})")
        appendLine("   SDK Levels  : min=${result.manifest.minSdk ?: "?"} target=${result.manifest.targetSdk ?: "?"} compile=${result.manifest.compileSdk ?: "?"}")
        appendLine("   Flags       : debuggable=${result.manifest.debuggable}, allowBackup=${result.manifest.allowBackup}, usesCleartextTraffic=${result.manifest.usesCleartextTraffic}")
        appendLine("   Permissions : ${result.manifest.permissions.size}")
        result.manifest.permissions.forEach { appendLine("     - $it") }
        appendLine("   Components  : ${result.manifest.components.size}")
        result.manifest.components.take(50).forEach {
            val exp = when {
                it.exported == true -> "exported=true"
                it.exportedImplicitlyByIntentFilter -> "exported=implicit(intent-filter)"
                it.exported == false -> "exported=false"
                else -> "exported=unspecified"
            }
            appendLine("     - [${it.type}] ${it.name} ($exp)")
        }
        if (result.manifest.components.size > 50) {
            appendLine("     ... (${result.manifest.components.size - 50} more in JSON export)")
        }
        appendLine()
        appendLine("3. SIGNING METADATA")
        appendLine("   Note: ${result.signing.note}")
        result.signing.certificates.forEach { c ->
            appendLine("   - ${c.schemeLabel}: ${c.subjectDn} | SHA-256=${c.sha256Fingerprint}")
        }
        appendLine()
        appendLine("4. INVENTORY & PERFORMANCE (MEASURED)")
        appendLine("   Total Entries : ${result.perfMetrics.entryCount} (hashed: ${result.perfMetrics.hashedEntryCount})")
        appendLine("   DEX Files     : ${result.dexFiles.size} (${result.perfMetrics.dexBytes} bytes)")
        appendLine("   Native Libs   : ${result.elfLibraries.size} (${result.perfMetrics.nativeBytes} bytes)")
        appendLine("   Resources     : ${result.resourceTotalCount} (${result.perfMetrics.resourceBytes} bytes)")
        appendLine("   Analysis Time : ${result.perfMetrics.analysisDurationMs} ms")
        appendLine("   Heap Delta    : ${result.perfMetrics.jvmHeapUsedPeakDeltaBytes} bytes")
        appendLine()
        appendLine("5. STATIC SECURITY FINDINGS (${result.findings.size})")
        if (result.findings.isEmpty()) {
            appendLine("   No issues matched the active static ruleset.")
            appendLine("   IMPORTANT: 'Not detected' does NOT mean the app is safe at runtime.")
        } else {
            result.findings.forEach { f ->
                appendLine("   [${f.severity.label.uppercase()}] ${f.ruleId} v${f.ruleVersion} — ${f.title}")
                appendLine("     Location    : ${f.evidenceLocation}")
                appendLine("     Evidence    : ${f.evidenceExcerpt.replace("\n", " | ")}")
                if (f.masvsMapping != null) appendLine("     MASVS Ref   : ${f.masvsMapping}")
                appendLine("     Remediation : ${f.remediation}")
                appendLine("     Limitations : ${f.limitations}")
            }
        }
        appendLine()
        appendLine("6. LIMITATIONS")
        appendLine("   - Offline static parsing only; does not attach to or inspect live processes.")
        appendLine("   - Bytecode decompilation, disassembly, xrefs, and v2/v3 crypto verification require external tools.")
        appendLine("   - Findings indicate static patterns detected by rule set ${StaticSecurityAuditor.RULESET_VERSION}, not verified runtime exploits.")
    }

    private fun formatUtc(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMs))
    }
}
