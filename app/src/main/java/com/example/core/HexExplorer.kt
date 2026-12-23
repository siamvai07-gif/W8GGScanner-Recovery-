package com.example.core

import com.example.model.HexSearchResult
import java.io.File
import java.io.RandomAccessFile

/**
 * Safe bounded file-offset hex viewer and byte/text searcher.
 * Always labels results explicitly as File Offsets (never mixes with RVAs or runtime addresses).
 */
object HexExplorer {
    const val DEFAULT_PAGE_BYTES = 256
    private const val MAX_SEARCH_SCAN_BYTES = 8L * 1024L * 1024L // 8 MB cap per search
    private const val MAX_SEARCH_RESULTS = 40

    fun formatHexLines(
        bytes: ByteArray,
        baseFileOffset: Long,
        bytesPerLine: Int = 8
    ): List<String> {
        if (bytes.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var i = 0
        while (i < bytes.size) {
            val lineEnd = (i + bytesPerLine).coerceAtMost(bytes.size)
            val offsetLabel = (baseFileOffset + i).toString(16).padStart(8, '0')
            val hexPart = buildString {
                for (j in i until i + bytesPerLine) {
                    if (j < lineEnd) {
                        append("%02x ".format(bytes[j]))
                    } else {
                        append("   ")
                    }
                }
            }
            val asciiPart = buildString {
                for (j in i until lineEnd) {
                    val c = bytes[j].toInt() and 0xFF
                    append(if (c in 32..126) c.toChar() else '.')
                }
            }
            out.add("$offsetLabel  $hexPart $asciiPart")
            i += bytesPerLine
        }
        return out
    }

    fun readChunk(file: File, fileOffset: Long, length: Int = DEFAULT_PAGE_BYTES): ByteArray {
        if (!file.exists() || !file.isFile || file.length() == 0L) return ByteArray(0)
        val clampedOffset = fileOffset.coerceIn(0L, (file.length() - 1L).coerceAtLeast(0L))
        val available = (file.length() - clampedOffset).coerceAtMost(length.toLong()).toInt()
        if (available <= 0) return ByteArray(0)
        return RandomAccessFile(file, "r").use { raf ->
            raf.seek(clampedOffset)
            val buf = ByteArray(available)
            raf.readFully(buf)
            buf
        }
    }

    fun searchAscii(file: File, query: String): List<HexSearchResult> {
        if (query.isBlank() || !file.exists()) return emptyList()
        return searchBytes(file, query.toByteArray(Charsets.UTF_8))
    }

    fun searchHexPattern(file: File, hexQuery: String): Result<List<HexSearchResult>> {
        val cleaned = hexQuery.replace(" ", "").replace(":", "").removePrefix("0x")
        if (cleaned.isEmpty() || cleaned.length % 2 != 0 || !cleaned.all { it.isHexDigit() }) {
            return Result.failure(IllegalArgumentException("Enter an even number of hex digits (e.g., 50 4B 03 04)."))
        }
        val needle = ByteArray(cleaned.length / 2) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return Result.success(searchBytes(file, needle))
    }

    private fun searchBytes(file: File, needle: ByteArray): List<HexSearchResult> {
        if (needle.isEmpty()) return emptyList()
        val results = mutableListOf<HexSearchResult>()
        val scanLimit = file.length().coerceAtMost(MAX_SEARCH_SCAN_BYTES)
        val buf = ByteArray(64 * 1024)
        var filePos = 0L
        val overlap = (needle.size - 1).coerceAtLeast(0)
        var carry = ByteArray(0)

        RandomAccessFile(file, "r").use { raf ->
            while (filePos < scanLimit && results.size < MAX_SEARCH_RESULTS) {
                val toRead = (scanLimit - filePos).coerceAtMost(buf.size.toLong()).toInt()
                val read = raf.read(buf, 0, toRead)
                if (read <= 0) break

                val window = if (carry.isEmpty()) {
                    buf.copyOf(read)
                } else {
                    ByteArray(carry.size + read).also {
                        System.arraycopy(carry, 0, it, 0, carry.size)
                        System.arraycopy(buf, 0, it, carry.size, read)
                    }
                }
                val windowBase = filePos - carry.size

                var idx = 0
                while (idx <= window.size - needle.size && results.size < MAX_SEARCH_RESULTS) {
                    var match = true
                    for (k in needle.indices) {
                        if (window[idx + k] != needle[k]) {
                            match = false
                            break
                        }
                    }
                    if (match) {
                        val previewStart = idx
                        val previewEnd = (idx + needle.size + 12).coerceAtMost(window.size)
                        val preview = window.copyOfRange(previewStart, previewEnd)
                            .joinToString(" ") { "%02x".format(it) }
                        results.add(
                            HexSearchResult(
                                fileOffset = windowBase + idx,
                                matchedPreview = preview,
                                label = "File Offset"
                            )
                        )
                        idx += needle.size
                    } else {
                        idx++
                    }
                }

                carry = if (overlap > 0 && window.size >= overlap) {
                    window.copyOfRange(window.size - overlap, window.size)
                } else {
                    ByteArray(0)
                }
                filePos += read
            }
        }
        return results
    }

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}
