package com.example.core

import com.example.model.ApkAnalysisResult
import com.example.model.DexSummary
import com.example.model.ElfSummary
import com.example.model.ManifestInfo
import com.example.model.PerfMetrics
import com.example.model.Provenance
import com.example.model.SigningCertInfo
import com.example.model.SigningReport
import com.example.model.ZipEntryRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Real offline static APK analyzer using standard JDK ZIP/Crypto APIs plus
 * built-in pure-Kotlin AXML, DEX header, ELF header, and static security rule parsers.
 *
 * Safeguards:
 * - Bounded entry count & per-entry read caps (prevents zip-bomb OOM)
 * - Coroutine cancellation checks during long loops
 * - Preserves original artifact untouched
 * - Reports exact provenance and limitations on every result
 */
object ApkAnalyzer {
    const val ENGINE_VERSION = "1.0.0"

    private const val MAX_ENTRIES = 25_000
    private const val MAX_HASHED_ENTRIES = 500
    private const val MAX_SINGLE_ENTRY_HASH_BYTES = 16L * 1024L * 1024L // 16 MB
    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024 // 4 MB
    private const val MAX_DEX_BYTES = 24 * 1024 * 1024 // 24 MB
    private const val MAX_ELF_HEADER_BYTES = 128
    private const val MAX_CERT_BYTES = 256 * 1024
    private const val MAX_RESOURCE_SAMPLE = 250
    private const val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42"

    data class ProgressUpdate(
        val stage: String,
        val fraction: Float
    )

    suspend fun analyzeFile(
        apkFile: File,
        displayName: String,
        storedArtifactPath: String?,
        onProgress: (ProgressUpdate) -> Unit = {}
    ): Result<ApkAnalysisResult> {
        if (!apkFile.exists() || !apkFile.isFile) {
            return Result.failure(IllegalArgumentException("Selected APK file does not exist or is unreadable."))
        }
        val fileSize = apkFile.length()
        if (fileSize < 22L) {
            return Result.failure(IllegalArgumentException("File is too small ($fileSize bytes) to be a valid APK/ZIP archive."))
        }

        val startTime = System.currentTimeMillis()
        val runtime = Runtime.getRuntime()
        val heapStart = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
        var peakHeap = heapStart

        fun trackHeap() {
            val used = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
            if (used > peakHeap) peakHeap = used
        }

        return try {
            onProgress(ProgressUpdate("Computing SHA-256 / SHA-1 hashes...", 0.08f))
            val (sha256, sha1) = computeFileDigests(apkFile)
            currentCoroutineContext().ensureActive()

            onProgress(ProgressUpdate("Checking APK Signature Block marker...", 0.16f))
            val hasSigBlockV2Plus = detectApkSigBlockV2Plus(apkFile)

            val warnings = mutableListOf<String>()
            val entryRecords = mutableListOf<ZipEntryRecord>()
            val dexFiles = mutableListOf<DexSummary>()
            val elfLibraries = mutableListOf<ElfSummary>()
            val resourcePathsSample = mutableListOf<String>()
            val signingCerts = mutableListOf<SigningCertInfo>()
            val v1Entries = mutableListOf<String>()

            var resourceTotalCount = 0
            var dexBytes = 0L
            var nativeBytes = 0L
            var resourceBytes = 0L
            var assetBytes = 0L
            var otherBytes = 0L
            var hashedEntryCount = 0
            var manifestInfo: ManifestInfo? = null

            onProgress(ProgressUpdate("Reading ZIP/APK inventory...", 0.24f))
            ZipFile(apkFile).use { zip ->
                val rawEntries = zip.entries().toList()
                val capped = if (rawEntries.size > MAX_ENTRIES) {
                    warnings.add("Archive contains ${rawEntries.size} entries; inventory capped at $MAX_ENTRIES.")
                    rawEntries.take(MAX_ENTRIES)
                } else {
                    rawEntries
                }

                val total = capped.size.coerceAtLeast(1)
                capped.forEachIndexed { index, entry ->
                    if (index % 25 == 0) {
                        currentCoroutineContext().ensureActive()
                        val frac = 0.24f + (index.toFloat() / total.toFloat()) * 0.60f
                        onProgress(ProgressUpdate("Inspecting ${index + 1}/${capped.size} entries...", frac))
                        trackHeap()
                    }
                    if (entry.isDirectory) return@forEachIndexed

                    val name = sanitizeEntryPath(entry.name)
                    val category = classifyEntry(name)
                    val uncompSize = entry.size.coerceAtLeast(0L)
                    val compSize = entry.compressedSize.coerceAtLeast(0L)
                    when (category) {
                        "DEX" -> dexBytes += uncompSize
                        "Native" -> nativeBytes += uncompSize
                        "Resource" -> {
                            resourceBytes += uncompSize
                            resourceTotalCount++
                            if (resourcePathsSample.size < MAX_RESOURCE_SAMPLE) {
                                resourcePathsSample.add(name)
                            }
                        }
                        "Assets" -> assetBytes += uncompSize
                        else -> otherBytes += uncompSize
                    }

                    val shouldHash = hashedEntryCount < MAX_HASHED_ENTRIES &&
                        uncompSize in 0..MAX_SINGLE_ENTRY_HASH_BYTES &&
                        (category == "DEX" || category == "Native" || category == "Manifest" || category == "Signing" || hashedEntryCount < 120)

                    val entrySha256 = if (shouldHash) {
                        hashedEntryCount++
                        hashZipEntry(zip, entry)
                    } else null

                    val methodLabel = when (entry.method) {
                        ZipEntry.STORED -> "STORED"
                        ZipEntry.DEFLATED -> "DEFLATED"
                        else -> "METHOD_${entry.method}"
                    }

                    entryRecords.add(
                        ZipEntryRecord(
                            path = name,
                            compressedSize = compSize,
                            uncompressedSize = uncompSize,
                            method = methodLabel,
                            crc32Hex = "0x${(entry.crc and 0xFFFFFFFFL).toString(16).padStart(8, '0')}",
                            sha256 = entrySha256,
                            category = category
                        )
                    )

                    // Specialized parsers
                    when {
                        name == "AndroidManifest.xml" -> {
                            val bytes = readEntryBounded(zip, entry, MAX_MANIFEST_BYTES)
                            if (bytes != null) {
                                manifestInfo = AxmlManifestParser.parse(
                                    axmlBytes = bytes,
                                    artifactName = displayName,
                                    artifactSha256 = sha256,
                                    timestampEpochMs = startTime
                                )
                            } else {
                                warnings.add("AndroidManifest.xml exceeded $MAX_MANIFEST_BYTES byte safety cap.")
                            }
                        }

                        category == "DEX" && name.matches(Regex("classes\\d*\\.dex")) -> {
                            val bytes = readEntryBounded(zip, entry, MAX_DEX_BYTES)
                            if (bytes != null) {
                                val dexSha = entrySha256 ?: sha256Hex(bytes)
                                dexFiles.add(
                                    DexParser.parse(
                                        entryPath = name,
                                        bytes = bytes,
                                        sha256 = dexSha,
                                        artifactName = displayName,
                                        artifactSha256 = sha256,
                                        timestampEpochMs = startTime
                                    )
                                )
                            } else {
                                warnings.add("$name exceeded $MAX_DEX_BYTES byte parser cap; recorded in inventory only.")
                            }
                        }

                        category == "Native" && name.endsWith(".so", ignoreCase = true) -> {
                            val headerBytes = readEntryPrefix(zip, entry, MAX_ELF_HEADER_BYTES)
                            val elfSha = entrySha256 ?: "not-hashed (size > cap)"
                            elfLibraries.add(
                                ElfParser.parse(
                                    entryPath = name,
                                    bytes = headerBytes,
                                    sizeBytes = uncompSize,
                                    sha256 = elfSha,
                                    artifactName = displayName,
                                    artifactSha256 = sha256,
                                    timestampEpochMs = startTime
                                )
                            )
                        }

                        category == "Signing" -> {
                            val upper = name.uppercase()
                            if (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC")) {
                                v1Entries.add(name)
                                val certBytes = readEntryBounded(zip, entry, MAX_CERT_BYTES)
                                if (certBytes != null) {
                                    signingCerts.addAll(parseV1Certificates(name, certBytes))
                                }
                            } else if (upper.endsWith(".SF") || upper == "META-INF/MANIFEST.MF") {
                                v1Entries.add(name)
                            }
                        }
                    }
                }
            }

            currentCoroutineContext().ensureActive()

            val finalManifest = manifestInfo ?: ManifestInfo(
                parseError = "AndroidManifest.xml not found in archive.",
                provenance = Provenance(
                    artifactName = displayName,
                    artifactSha256 = sha256,
                    sourcePath = "AndroidManifest.xml",
                    engineName = AxmlManifestParser.ENGINE_NAME,
                    engineVersion = AxmlManifestParser.ENGINE_VERSION,
                    timestampEpochMs = startTime,
                    limitations = "Entry missing from ZIP root."
                )
            )

            val signingReport = SigningReport(
                certificates = signingCerts,
                v1EntriesFound = v1Entries.sorted(),
                hasApkSigBlockV2Plus = hasSigBlockV2Plus,
                note = when {
                    signingCerts.isNotEmpty() && hasSigBlockV2Plus ->
                        "Extracted ${signingCerts.size} JAR v1 certificate(s) and detected an APK Signature Block v2+ marker. Full cryptographic verification requires apksigner."
                    signingCerts.isNotEmpty() ->
                        "Extracted ${signingCerts.size} JAR v1 certificate(s). Full chain validation requires apksigner."
                    hasSigBlockV2Plus ->
                        "APK Signature Block v2+ marker found; no JAR v1 cert entries present. Use apksigner to inspect v2/v3 signers."
                    else ->
                        "No JAR v1 certificate files or APK Signature Block v2+ marker detected (may be unsigned)."
                },
                provenance = Provenance(
                    artifactName = displayName,
                    artifactSha256 = sha256,
                    sourcePath = "META-INF/ & APK Signing Block",
                    engineName = "Built-in Signing Metadata Reader",
                    engineVersion = ENGINE_VERSION,
                    timestampEpochMs = startTime,
                    limitations = "Reads X.509 certificate metadata from META-INF/*.{RSA,DSA,EC} and checks for APK Sig Block v2+ magic bytes. Does not perform cryptographic signature verification."
                )
            )

            onProgress(ProgressUpdate("Evaluating versioned static rules...", 0.90f))
            val findings = StaticSecurityAuditor.evaluate(
                artifactName = displayName,
                artifactSha256 = sha256,
                manifest = finalManifest,
                dexFiles = dexFiles,
                elfLibraries = elfLibraries,
                entries = entryRecords,
                signing = signingReport,
                timestampEpochMs = startTime
            )

            val durationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
            trackHeap()
            val perf = PerfMetrics(
                totalApkBytes = fileSize,
                dexBytes = dexBytes,
                nativeBytes = nativeBytes,
                resourceBytes = resourceBytes,
                assetBytes = assetBytes,
                otherBytes = otherBytes,
                analysisDurationMs = durationMs,
                jvmHeapUsedStartBytes = heapStart,
                jvmHeapUsedPeakDeltaBytes = (peakHeap - heapStart).coerceAtLeast(0L),
                entryCount = entryRecords.size,
                hashedEntryCount = hashedEntryCount
            )

            onProgress(ProgressUpdate("Complete", 1.0f))
            Result.success(
                ApkAnalysisResult(
                    id = UUID.randomUUID().toString(),
                    fileName = displayName,
                    storedArtifactPath = storedArtifactPath,
                    fileSizeBytes = fileSize,
                    sha256 = sha256,
                    sha1 = sha1,
                    analyzedAtEpochMs = startTime,
                    engineVersion = ENGINE_VERSION,
                    manifest = finalManifest,
                    entries = entryRecords.sortedBy { it.path },
                    dexFiles = dexFiles.sortedBy { it.entryPath },
                    elfLibraries = elfLibraries.sortedBy { it.entryPath },
                    resourcePathsSample = resourcePathsSample.sorted(),
                    resourceTotalCount = resourceTotalCount,
                    signing = signingReport,
                    findings = findings,
                    perfMetrics = perf,
                    warnings = warnings
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Unable to parse APK archive (may be malformed or encrypted): ${e.message ?: e::class.simpleName}",
                    e
                )
            )
        }
    }

    private fun computeFileDigests(file: File): Pair<String, String> {
        val md256 = MessageDigest.getInstance("SHA-256")
        val md1 = MessageDigest.getInstance("SHA-1")
        val buf = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md256.update(buf, 0, read)
                md1.update(buf, 0, read)
            }
        }
        return md256.digest().toHex() to md1.digest().toHex()
    }

    private fun hashZipEntry(zip: ZipFile, entry: ZipEntry): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        var total = 0L
        zip.getInputStream(entry).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_SINGLE_ENTRY_HASH_BYTES) return@runCatching null
                md.update(buf, 0, read)
            }
        }
        md.digest().toHex()
    }.getOrNull()

    private fun readEntryBounded(zip: ZipFile, entry: ZipEntry, maxBytes: Int): ByteArray? = runCatching {
        zip.getInputStream(entry).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return@runCatching null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun readEntryPrefix(zip: ZipFile, entry: ZipEntry, maxBytes: Int): ByteArray = runCatching {
        zip.getInputStream(entry).use { input ->
            val buf = ByteArray(maxBytes)
            var total = 0
            while (total < maxBytes) {
                val read = input.read(buf, total, maxBytes - total)
                if (read <= 0) break
                total += read
            }
            buf.copyOf(total)
        }
    }.getOrDefault(ByteArray(0))

    private fun detectApkSigBlockV2Plus(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            if (len < 64L) return@runCatching false
            val tailLen = len.coerceAtMost(65536L + 22L).toInt()
            raf.seek(len - tailLen)
            val tail = ByteArray(tailLen)
            raf.readFully(tail)
            // Find EOCD magic 0x06054b50
            var eocdIdx = -1
            for (i in tail.size - 22 downTo 0) {
                if (tail[i] == 0x50.toByte() &&
                    tail[i + 1] == 0x4b.toByte() &&
                    tail[i + 2] == 0x05.toByte() &&
                    tail[i + 3] == 0x06.toByte()
                ) {
                    eocdIdx = i
                    break
                }
            }
            if (eocdIdx < 0) return@runCatching false
            val cdOffset = ((tail[eocdIdx + 16].toLong() and 0xFFL)) or
                ((tail[eocdIdx + 17].toLong() and 0xFFL) shl 8) or
                ((tail[eocdIdx + 18].toLong() and 0xFFL) shl 16) or
                ((tail[eocdIdx + 19].toLong() and 0xFFL) shl 24)
            if (cdOffset < 16L || cdOffset > len) return@runCatching false
            raf.seek(cdOffset - 16L)
            val magic = ByteArray(16)
            raf.readFully(magic)
            String(magic, Charsets.US_ASCII) == APK_SIG_BLOCK_MAGIC
        }
    }.getOrDefault(false)

    private fun parseV1Certificates(entryPath: String, bytes: ByteArray): List<SigningCertInfo> = runCatching {
        val factory = CertificateFactory.getInstance("X.509")
        factory.generateCertificates(ByteArrayInputStream(bytes)).mapNotNull { cert ->
            val x509 = cert as? X509Certificate ?: return@mapNotNull null
            val fingerprint = sha256Hex(x509.encoded)
            val subject = x509.subjectX500Principal?.name.orEmpty()
            SigningCertInfo(
                entryPath = entryPath,
                schemeLabel = "JAR v1 ($entryPath)",
                subjectDn = subject,
                issuerDn = x509.issuerX500Principal?.name.orEmpty(),
                serialHex = x509.serialNumber.toString(16),
                algorithm = x509.sigAlgName.orEmpty(),
                validFromEpochMs = x509.notBefore?.time ?: 0L,
                validToEpochMs = x509.notAfter?.time ?: 0L,
                sha256Fingerprint = fingerprint,
                isDebugSubject = subject.contains("Android Debug", ignoreCase = true)
            )
        }
    }.getOrDefault(emptyList())

    private fun classifyEntry(path: String): String {
        val lower = path.lowercase()
        return when {
            lower == "androidmanifest.xml" -> "Manifest"
            lower.endsWith(".dex") -> "DEX"
            lower.startsWith("lib/") && lower.endsWith(".so") -> "Native"
            lower.startsWith("res/") || lower == "resources.arsc" -> "Resource"
            lower.startsWith("assets/") -> "Assets"
            lower.startsWith("meta-inf/") -> "Signing"
            else -> "Other"
        }
    }

    private fun sanitizeEntryPath(raw: String): String =
        raw.replace('\\', '/').trimStart('/')

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }
}
