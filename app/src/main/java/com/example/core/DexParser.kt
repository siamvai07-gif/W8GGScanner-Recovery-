package com.example.core

import com.example.model.DexSummary
import com.example.model.Provenance

/**
 * Pure-Kotlin Dalvik Executable (DEX) header, class descriptor, and string inventory parser.
 * Parses header counts, checksum, sample class names (from class_defs -> type_ids -> string_ids),
 * and bounded printable strings. Does NOT disassemble bytecode or claim decompilation.
 */
object DexParser {
    const val ENGINE_NAME = "Built-in DEX Header Parser"
    const val ENGINE_VERSION = "1.0.0"

    private const val HEADER_MIN_SIZE = 112
    private const val MAX_SAMPLE_STRINGS = 120
    private const val MAX_SAMPLE_CLASSES = 120

    fun parse(
        entryPath: String,
        bytes: ByteArray,
        sha256: String,
        artifactName: String,
        artifactSha256: String,
        timestampEpochMs: Long
    ): DexSummary {
        val provenance = Provenance(
            artifactName = artifactName,
            artifactSha256 = artifactSha256,
            sourcePath = entryPath,
            engineName = ENGINE_NAME,
            engineVersion = ENGINE_VERSION,
            timestampEpochMs = timestampEpochMs,
            limitations = "Extracts DEX header metadata, class descriptors, and sampled strings only. Bytecode disassembly, xrefs, and pseudocode require an external engine."
        )

        if (bytes.size < HEADER_MIN_SIZE) {
            return DexSummary(
                entryPath = entryPath,
                valid = false,
                version = "unknown",
                fileSize = bytes.size.toLong(),
                checksumHex = "",
                stringCount = 0,
                typeCount = 0,
                protoCount = 0,
                fieldCount = 0,
                methodCount = 0,
                classCount = 0,
                sampleClasses = emptyList(),
                sampleStrings = emptyList(),
                sha256 = sha256,
                error = "Truncated DEX file (${bytes.size} bytes < $HEADER_MIN_SIZE header bytes).",
                provenance = provenance
            )
        }

        val magicOk = bytes[0] == 'd'.code.toByte() &&
            bytes[1] == 'e'.code.toByte() &&
            bytes[2] == 'x'.code.toByte() &&
            bytes[3] == '\n'.code.toByte() &&
            bytes[7] == 0.toByte()

        if (!magicOk) {
            return DexSummary(
                entryPath = entryPath,
                valid = false,
                version = "invalid",
                fileSize = bytes.size.toLong(),
                checksumHex = "",
                stringCount = 0,
                typeCount = 0,
                protoCount = 0,
                fieldCount = 0,
                methodCount = 0,
                classCount = 0,
                sampleClasses = emptyList(),
                sampleStrings = emptyList(),
                sha256 = sha256,
                error = "Invalid DEX magic header.",
                provenance = provenance
            )
        }

        return try {
            val reader = BinaryReader(bytes, littleEndian = true)
            val version = String(bytes, 4, 3, Charsets.US_ASCII)
            val checksum = reader.u32At(8)
            val fileSize = reader.u32At(32)
            val stringIdsSize = reader.i32At(56).coerceAtLeast(0)
            val stringIdsOff = reader.i32At(60)
            val typeIdsSize = reader.i32At(64).coerceAtLeast(0)
            val typeIdsOff = reader.i32At(68)
            val protoIdsSize = reader.i32At(72).coerceAtLeast(0)
            val fieldIdsSize = reader.i32At(80).coerceAtLeast(0)
            val methodIdsSize = reader.i32At(88).coerceAtLeast(0)
            val classDefsSize = reader.i32At(96).coerceAtLeast(0)
            val classDefsOff = reader.i32At(100)

            fun readStringByIndex(index: Int): String? {
                if (index < 0 || index >= stringIdsSize) return null
                val idOffset = stringIdsOff + index * 4
                if (idOffset < 0 || idOffset + 4 > bytes.size) return null
                val strDataOff = reader.i32At(idOffset)
                if (strDataOff < 0 || strDataOff >= bytes.size) return null
                reader.seek(strDataOff)
                val expectedChars = reader.readUleb128().coerceIn(0, 512)
                val start = reader.position
                var end = start
                val maxEnd = (start + expectedChars * 3 + 4).coerceAtMost(bytes.size)
                while (end < maxEnd && bytes[end] != 0.toByte()) {
                    end++
                }
                return String(bytes, start, (end - start).coerceAtLeast(0), Charsets.UTF_8)
            }

            val classes = mutableListOf<String>()
            val classLimit = classDefsSize.coerceAtMost(MAX_SAMPLE_CLASSES)
            for (i in 0 until classLimit) {
                val cOff = classDefsOff + i * 32
                if (cOff < 0 || cOff + 4 > bytes.size) break
                val typeIdx = reader.i32At(cOff)
                if (typeIdx < 0 || typeIdx >= typeIdsSize) continue
                val tOff = typeIdsOff + typeIdx * 4
                if (tOff < 0 || tOff + 4 > bytes.size) continue
                val descStrIdx = reader.i32At(tOff)
                val descriptor = readStringByIndex(descStrIdx) ?: continue
                val pretty = descriptor
                    .removePrefix("L")
                    .removeSuffix(";")
                    .replace('/', '.')
                if (pretty.isNotBlank()) classes.add(pretty)
            }

            val strings = mutableListOf<String>()
            val strLimit = stringIdsSize.coerceAtMost(MAX_SAMPLE_STRINGS * 3)
            for (i in 0 until strLimit) {
                if (strings.size >= MAX_SAMPLE_STRINGS) break
                val s = readStringByIndex(i)?.trim().orEmpty()
                if (s.length in 4..180 && s.all { it.code in 32..126 }) {
                    strings.add(s)
                }
            }

            DexSummary(
                entryPath = entryPath,
                valid = true,
                version = version,
                fileSize = fileSize,
                checksumHex = "0x${checksum.toString(16).padStart(8, '0')}",
                stringCount = stringIdsSize,
                typeCount = typeIdsSize,
                protoCount = protoIdsSize,
                fieldCount = fieldIdsSize,
                methodCount = methodIdsSize,
                classCount = classDefsSize,
                sampleClasses = classes,
                sampleStrings = strings,
                sha256 = sha256,
                provenance = provenance
            )
        } catch (e: Exception) {
            DexSummary(
                entryPath = entryPath,
                valid = false,
                version = "error",
                fileSize = bytes.size.toLong(),
                checksumHex = "",
                stringCount = 0,
                typeCount = 0,
                protoCount = 0,
                fieldCount = 0,
                methodCount = 0,
                classCount = 0,
                sampleClasses = emptyList(),
                sampleStrings = emptyList(),
                sha256 = sha256,
                error = "Failed to parse DEX header: ${e.message ?: e::class.simpleName}",
                provenance = provenance
            )
        }
    }
}
