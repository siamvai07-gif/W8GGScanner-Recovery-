package com.example.core

import com.example.model.ApkAnalysisResult
import com.example.model.ApkComparisonResult
import com.example.model.DiffItem

/**
 * Computes real structural and hash differences between two analyzed APK artifacts.
 */
object ApkComparator {
    fun compare(left: ApkAnalysisResult, right: ApkAnalysisResult): ApkComparisonResult {
        val metadataDiffs = mutableListOf<DiffItem>()

        fun checkField(label: String, a: String?, b: String?) {
            val av = a ?: "(none)"
            val bv = b ?: "(none)"
            if (av != bv) {
                metadataDiffs.add(DiffItem(label, av, bv, "Modified"))
            }
        }

        checkField("Package Name", left.manifest.packageName, right.manifest.packageName)
        checkField("Version Name", left.manifest.versionName, right.manifest.versionName)
        checkField("Version Code", left.manifest.versionCode?.toString(), right.manifest.versionCode?.toString())
        checkField("minSdkVersion", left.manifest.minSdk?.toString(), right.manifest.minSdk?.toString())
        checkField("targetSdkVersion", left.manifest.targetSdk?.toString(), right.manifest.targetSdk?.toString())
        checkField("debuggable", left.manifest.debuggable?.toString(), right.manifest.debuggable?.toString())
        checkField("allowBackup", left.manifest.allowBackup?.toString(), right.manifest.allowBackup?.toString())
        checkField("usesCleartextTraffic", left.manifest.usesCleartextTraffic?.toString(), right.manifest.usesCleartextTraffic?.toString())
        checkField("SHA-256", left.sha256.take(16) + "...", right.sha256.take(16) + "...")

        val leftPerms = left.manifest.permissions.toSet()
        val rightPerms = right.manifest.permissions.toSet()

        val leftComps = left.manifest.components.map { "${it.type}:${it.name}" }.toSet()
        val rightComps = right.manifest.components.map { "${it.type}:${it.name}" }.toSet()

        val leftMap = left.entries.associateBy { it.path }
        val rightMap = right.entries.associateBy { it.path }

        val addedEntries = (rightMap.keys - leftMap.keys).sorted()
        val removedEntries = (leftMap.keys - rightMap.keys).sorted()
        val modifiedEntries = mutableListOf<DiffItem>()
        (leftMap.keys intersect rightMap.keys).sorted().forEach { path ->
            val l = leftMap.getValue(path)
            val r = rightMap.getValue(path)
            val hashChanged = l.sha256 != null && r.sha256 != null && l.sha256 != r.sha256
            val crcChanged = l.crc32Hex != r.crc32Hex
            if (hashChanged || crcChanged || l.uncompressedSize != r.uncompressedSize) {
                val beforeStr = "${l.uncompressedSize}B • ${l.sha256?.take(10) ?: l.crc32Hex}"
                val afterStr = "${r.uncompressedSize}B • ${r.sha256?.take(10) ?: r.crc32Hex}"
                modifiedEntries.add(DiffItem(path, beforeStr, afterStr, "Modified"))
            }
        }

        return ApkComparisonResult(
            leftName = left.fileName,
            leftSha256 = left.sha256,
            rightName = right.fileName,
            rightSha256 = right.sha256,
            metadataDiffs = metadataDiffs,
            addedPermissions = (rightPerms - leftPerms).sorted(),
            removedPermissions = (leftPerms - rightPerms).sorted(),
            addedComponents = (rightComps - leftComps).sorted(),
            removedComponents = (leftComps - rightComps).sorted(),
            addedEntries = addedEntries,
            removedEntries = removedEntries,
            modifiedEntries = modifiedEntries,
            sizeDeltaBytes = right.fileSizeBytes - left.fileSizeBytes,
            dexBytesDelta = right.perfMetrics.dexBytes - left.perfMetrics.dexBytes,
            nativeBytesDelta = right.perfMetrics.nativeBytes - left.perfMetrics.nativeBytes,
            comparedAtEpochMs = System.currentTimeMillis()
        )
    }
}
