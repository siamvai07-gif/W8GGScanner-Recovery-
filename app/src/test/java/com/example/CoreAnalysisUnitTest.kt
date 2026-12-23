package com.example

import com.example.core.ApkAnalyzer
import com.example.core.ApkComparator
import com.example.core.AxmlManifestParser
import com.example.core.DexParser
import com.example.core.ElfParser
import com.example.core.HexExplorer
import com.example.core.ReportExporter
import com.example.core.StaticSecurityAuditor
import com.example.data.AiAssistantClient
import com.example.data.ExternalEngineAdapters
import com.example.data.WorkspaceRepository
import com.example.model.AiProviderConfig
import com.example.model.CapabilityStatus
import com.example.model.ManifestInfo
import com.example.model.Provenance
import com.example.model.Severity
import com.example.model.SigningReport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreAnalysisUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun axmlParserHandlesTruncatedAndUnsupportedInputs() {
        val tiny = AxmlManifestParser.parse(byteArrayOf(1, 2, 3), "test.apk", "abc", 0L)
        assertNotNull(tiny.parseError)

        val wrongType = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(0x0002).putShort(8).putInt(16).array()
        val unsupported = AxmlManifestParser.parse(wrongType, "test.apk", "abc", 0L)
        assertNotNull(unsupported.parseError)
        assertTrue(unsupported.parseError!!.contains("Unsupported manifest format"))
    }

    @Test
    fun dexParserValidatesHeaderAndRejectsCorruptMagic() {
        val bad = DexParser.parse("classes.dex", "NOTADEX".toByteArray(), "sha", "a.apk", "sha", 0L)
        assertFalse(bad.valid)
        assertNotNull(bad.error)

        val buf = ByteBuffer.allocate(112).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("dex\n039\u0000".toByteArray(Charsets.US_ASCII))
        buf.putInt(8, 0x12345678)
        buf.putInt(32, 112)
        buf.putInt(56, 42) // stringIdsSize
        buf.putInt(64, 12) // typeIdsSize
        buf.putInt(88, 99) // methodIdsSize
        buf.putInt(96, 7)  // classDefsSize

        val good = DexParser.parse("classes.dex", buf.array(), "deadbeef", "a.apk", "sha", 0L)
        assertTrue(good.valid)
        assertEquals("039", good.version)
        assertEquals(42, good.stringCount)
        assertEquals(99, good.methodCount)
        assertEquals(7, good.classCount)
        assertEquals("0x12345678", good.checksumHex)
    }

    @Test
    fun elfParserDecodesElf64Arm64Header() {
        val buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0, 0x7F.toByte())
        buf.put(1, 'E'.code.toByte())
        buf.put(2, 'L'.code.toByte())
        buf.put(3, 'F'.code.toByte())
        buf.put(4, 2.toByte()) // ELF64
        buf.put(5, 1.toByte()) // Little endian
        buf.putShort(16, 3.toShort()) // ET_DYN
        buf.putShort(18, 183.toShort()) // EM_AARCH64
        buf.putLong(24, 0x4010L)
        buf.putShort(56, 8.toShort()) // phnum
        buf.putShort(60, 24.toShort()) // shnum

        val elf = ElfParser.parse("lib/arm64-v8a/libdemo.so", buf.array(), 64L, "sha", "a.apk", "sha", 0L)
        assertTrue(elf.valid)
        assertEquals("ELF64", elf.elfClass)
        assertEquals("Little-endian", elf.endianness)
        assertTrue(elf.machine.contains("AArch64"))
        assertEquals("arm64-v8a", elf.abiFolder)
        assertEquals(24, elf.sectionCount)
        assertEquals(8, elf.programHeaderCount)
        assertEquals("0x4010", elf.entryPointHex)
    }

    @Test
    fun hexExplorerFormatsAndSearchesBytes() {
        val file = tempFolder.newFile("sample.bin")
        val content = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x00, 0x01, 0x02, 0x50, 0x4B, 0x03, 0x04))
            write("HelloAPK".toByteArray(Charsets.US_ASCII))
        }.toByteArray()
        file.writeBytes(content)

        val lines = HexExplorer.formatHexLines(content, 0L, bytesPerLine = 8)
        assertTrue(lines.first().startsWith("00000000  00 01 02 50 4b 03 04"))

        val asciiHits = HexExplorer.searchAscii(file, "HelloAPK")
        assertEquals(1, asciiHits.size)
        assertEquals(7L, asciiHits.first().fileOffset)

        val hexHits = HexExplorer.searchHexPattern(file, "50 4B 03 04").getOrThrow()
        assertEquals(1, hexHits.size)
        assertEquals(3L, hexHits.first().fileOffset)
        assertEquals("File Offset", hexHits.first().label)

        val badHex = HexExplorer.searchHexPattern(file, "ZZZ")
        assertTrue(badHex.isFailure)
    }

    @Test
    fun apkAnalyzerAndComparatorWorkOnSyntheticApks() = runBlocking {
        val leftFile = createSyntheticApk(tempFolder.newFile("left.apk"), "com.demo.left", extraEntry = null)
        val rightFile = createSyntheticApk(tempFolder.newFile("right.apk"), "com.demo.right", extraEntry = "assets/extra.txt" to "hi")

        val leftRes = ApkAnalyzer.analyzeFile(leftFile, "left.apk", leftFile.absolutePath).getOrThrow()
        val rightRes = ApkAnalyzer.analyzeFile(rightFile, "right.apk", rightFile.absolutePath).getOrThrow()

        assertEquals(64, leftRes.sha256.length)
        assertEquals(40, leftRes.sha1.length)
        assertTrue(leftRes.dexFiles.any { it.entryPath == "classes.dex" && it.valid })
        assertTrue(leftRes.elfLibraries.any { it.entryPath == "lib/arm64-v8a/libtest.so" && it.valid })

        val diff = ApkComparator.compare(leftRes, rightRes)
        assertTrue(diff.addedEntries.contains("assets/extra.txt"))
        assertTrue(diff.leftSha256 != diff.rightSha256)

        val jsonReport = ReportExporter.toJson(leftRes)
        val textReport = ReportExporter.toHumanReadableText(leftRes)
        assertTrue(jsonReport.contains(leftRes.sha256))
        assertTrue(jsonReport.contains("staticRulesVersion"))
        assertTrue(textReport.contains(leftRes.sha256))
        assertTrue(textReport.contains("LIMITATIONS"))
    }

    @Test
    fun malformedApkReturnsRecoverableFailure() = runBlocking {
        val badFile = tempFolder.newFile("corrupt.apk")
        badFile.writeBytes("this is definitely not a zip archive!".toByteArray())
        val res = ApkAnalyzer.analyzeFile(badFile, "corrupt.apk", null)
        assertTrue(res.isFailure)
    }

    @Test
    fun staticAuditorFlagsDebuggableAndCleartextWithProvenance() {
        val prov = Provenance("demo.apk", "abc123", "AndroidManifest.xml", "AXML", "1.0.0", 0L, "limit")
        val manifest = ManifestInfo(
            packageName = "com.example.test",
            debuggable = true,
            usesCleartextTraffic = true,
            allowBackup = true,
            targetSdk = 28,
            permissions = listOf("android.permission.SYSTEM_ALERT_WINDOW"),
            provenance = prov
        )
        val signing = SigningReport(provenance = prov)
        val findings = StaticSecurityAuditor.evaluate(
            artifactName = "demo.apk",
            artifactSha256 = "abc123",
            manifest = manifest,
            dexFiles = emptyList(),
            elfLibraries = emptyList(),
            entries = emptyList(),
            signing = signing,
            timestampEpochMs = 0L
        )
        assertTrue(findings.any { it.ruleId == "STAT-M01" && it.severity == Severity.HIGH })
        assertTrue(findings.any { it.ruleId == "STAT-M02" && it.severity == Severity.MEDIUM })
        assertTrue(findings.any { it.ruleId == "STAT-M03" })
        assertTrue(findings.any { it.ruleId == "STAT-M05" })
        assertTrue(findings.any { it.ruleId == "STAT-P01" })
    }

    @Test
    fun aiEndpointValidationAndSecretRedactionWork() {
        assertTrue(AiAssistantClient.validateEndpointUrl("http://example.com/v1/chat").isFailure)
        assertTrue(AiAssistantClient.validateEndpointUrl("https://169.254.169.254/latest").isFailure)
        assertTrue(AiAssistantClient.validateEndpointUrl("https://api.openai.com/v1/chat/completions").isSuccess)

        val redacted = AiAssistantClient.redactSecrets("Auth failed with key sk-secret123456", "sk-secret123456")
        assertFalse(redacted.contains("sk-secret123456"))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun workspacePersistenceCreatesRenamesDeletesSafely() = runBlocking {
        val repo = WorkspaceRepository(tempFolder.newFolder("wsroot"))
        val p = repo.createProject("Audit One", "initial notes")
        assertEquals(1, repo.loadProjects().size)

        repo.renameProject(p.id, "Audit Renamed")
        assertEquals("Audit Renamed", repo.loadProjects().first().name)

        repo.updateProjectNotes(p.id, "updated notes")
        assertEquals("updated notes", repo.loadProjects().first().notes)

        repo.deleteProject(p.id, deleteInternalArtifactCopies = false)
        assertTrue(repo.loadProjects().isEmpty())
    }

    @Test
    fun externalEngineAdaptersReportHonestAvailabilityAndAllowlist() {
        val caps = ExternalEngineAdapters.evaluateCapabilities(AiProviderConfig(), overlayEnabled = false)
        assertEquals(CapabilityStatus.UNAVAILABLE, caps.first { it.id == "ext_jadx" }.status)
        assertEquals(CapabilityStatus.UNAVAILABLE, caps.first { it.id == "ext_apktool" }.status)
        assertEquals(CapabilityStatus.UNAVAILABLE, caps.first { it.id == "ext_ghidra_rizin" }.status)
        assertEquals(CapabilityStatus.UNAVAILABLE, caps.first { it.id == "ext_adb" }.status)
        assertEquals(CapabilityStatus.NOT_CONFIGURED, caps.first { it.id == "ai_endpoint" }.status)

        assertTrue(ExternalEngineAdapters.isAdbCommandAllowlisted("id"))
        assertFalse(ExternalEngineAdapters.isAdbCommandAllowlisted("su -c id"))
        assertFalse(ExternalEngineAdapters.isAdbCommandAllowlisted("rm -rf /data"))
    }

    private fun createSyntheticApk(
        target: File,
        label: String,
        extraEntry: Pair<String, String>?
    ): File {
        ZipOutputStream(target.outputStream()).use { zos ->
            // Minimal valid DEX header
            val dex = ByteBuffer.allocate(112).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("dex\n035\u0000".toByteArray(Charsets.US_ASCII))
                putInt(32, 112)
            }.array()
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(dex)
            zos.closeEntry()

            // Minimal valid ELF64 arm64-v8a header
            val elf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
                put(0, 0x7F.toByte())
                put(1, 'E'.code.toByte())
                put(2, 'L'.code.toByte())
                put(3, 'F'.code.toByte())
                put(4, 2.toByte())
                put(5, 1.toByte())
                putShort(16, 3.toShort())
                putShort(18, 183.toShort())
            }.array()
            zos.putNextEntry(ZipEntry("lib/arm64-v8a/libtest.so"))
            zos.write(elf)
            zos.closeEntry()

            // Placeholder non-AXML manifest (verifies graceful error reporting)
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(label.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            if (extraEntry != null) {
                zos.putNextEntry(ZipEntry(extraEntry.first))
                zos.write(extraEntry.second.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return target
    }
}
