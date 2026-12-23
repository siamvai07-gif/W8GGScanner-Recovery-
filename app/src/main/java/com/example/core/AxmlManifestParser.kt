package com.example.core

import com.example.model.ComponentInfo
import com.example.model.IntentFilterInfo
import com.example.model.ManifestInfo
import com.example.model.Provenance

/**
 * Pure-Kotlin Android Binary XML (AXML) parser for AndroidManifest.xml inside APKs.
 * Decodes string pools (UTF-8 and UTF-16LE), resource ID tables, start/end elements,
 * typed attributes, permissions, SDK targets, components, exported flags, and intent filters.
 */
object AxmlManifestParser {
    const val ENGINE_NAME = "Built-in AXML Parser"
    const val ENGINE_VERSION = "1.0.0"

    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    private const val UTF8_FLAG = 0x00000100
    private const val NO_INDEX = -1
    private const val MAX_ELEMENTS = 10_000
    private const val MAX_XML_PREVIEW_CHARS = 18_000

    private val ANDROID_ATTR_RES_IDS = mapOf(
        0x01010003 to "name",
        0x01010006 to "permission",
        0x01010010 to "exported",
        0x0101000f to "debuggable",
        0x0101020c to "minSdkVersion",
        0x0101021b to "versionCode",
        0x0101021c to "versionName",
        0x01010270 to "targetSdkVersion",
        0x01010271 to "maxSdkVersion",
        0x01010280 to "allowBackup",
        0x010104ea to "usesCleartextTraffic",
        0x010104eb to "extractNativeLibs",
        0x01010272 to "testOnly",
        0x01010572 to "compileSdkVersion",
        0x01010027 to "scheme",
        0x01010028 to "host"
    )

    private val COMPONENT_TAGS = setOf(
        "activity", "activity-alias", "service", "receiver", "provider"
    )

    fun parse(
        axmlBytes: ByteArray,
        artifactName: String,
        artifactSha256: String,
        timestampEpochMs: Long
    ): ManifestInfo {
        val provenance = Provenance(
            artifactName = artifactName,
            artifactSha256 = artifactSha256,
            sourcePath = "AndroidManifest.xml",
            engineName = ENGINE_NAME,
            engineVersion = ENGINE_VERSION,
            timestampEpochMs = timestampEpochMs,
            limitations = "Decodes binary XML chunks directly. Resource @references remain unresolved IDs without full ARSC table resolution."
        )

        if (axmlBytes.size < 8) {
            return ManifestInfo(
                parseError = "AndroidManifest.xml is too small (${axmlBytes.size} bytes) to be valid binary XML.",
                provenance = provenance
            )
        }

        return try {
            val reader = BinaryReader(axmlBytes, littleEndian = true)
            val fileType = reader.readU16()
            val fileHeaderSize = reader.readU16()
            val fileSize = reader.readU32()

            if (fileType != RES_XML_TYPE) {
                return ManifestInfo(
                    parseError = "Unsupported manifest format (chunk type 0x${fileType.toString(16)}, expected AXML 0x0003). Encrypted or text-only manifests require inspection.",
                    provenance = provenance
                )
            }
            if (fileHeaderSize < 8 || fileSize < 8) {
                return ManifestInfo(
                    parseError = "Malformed AXML header (headerSize=$fileHeaderSize, size=$fileSize).",
                    provenance = provenance
                )
            }

            var strings: List<String> = emptyList()
            var resourceIds: IntArray = IntArray(0)

            var packageName: String? = null
            var versionCode: Long? = null
            var versionName: String? = null
            var minSdk: Int? = null
            var targetSdk: Int? = null
            var compileSdk: Int? = null
            var debuggable: Boolean? = null
            var allowBackup: Boolean? = null
            var usesCleartextTraffic: Boolean? = null
            var extractNativeLibs: Boolean? = null
            var testOnly: Boolean? = null
            val permissions = mutableListOf<String>()
            val components = mutableListOf<ComponentInfo>()

            val xmlPreview = StringBuilder()
            var depth = 0
            var elementCount = 0

            var activeComponent: MutableComponentBuilder? = null
            var activeIntentFilter: MutableIntentFilterBuilder? = null

            val limit = fileSize.coerceAtMost(axmlBytes.size.toLong()).toInt()
            var offset = fileHeaderSize

            while (offset + 8 <= limit && elementCount < MAX_ELEMENTS) {
                val chunkType = reader.u16At(offset)
                val headerSize = reader.u16At(offset + 2)
                val chunkSize = reader.u32At(offset + 4).toInt()
                if (chunkSize < 8 || headerSize < 8 || offset + chunkSize > limit) break

                when (chunkType) {
                    RES_STRING_POOL_TYPE -> {
                        strings = parseStringPool(axmlBytes, offset, headerSize, chunkSize)
                    }

                    RES_XML_RESOURCE_MAP_TYPE -> {
                        val idCount = (chunkSize - headerSize) / 4
                        if (idCount > 0) {
                            resourceIds = IntArray(idCount) { i ->
                                reader.i32At(offset + headerSize + i * 4)
                            }
                        }
                    }

                    RES_XML_START_ELEMENT_TYPE -> {
                        elementCount++
                        if (chunkSize >= 36) {
                            val nameIdx = reader.i32At(offset + 20)
                            val attrStart = reader.u16At(offset + 24)
                            val attrSize = reader.u16At(offset + 26).coerceAtLeast(20)
                            val attrCount = reader.u16At(offset + 28)
                            val tagName = strings.getOrNull(nameIdx).orEmpty()

                            val attrs = linkedMapOf<String, AttrValue>()
                            val attrsBase = offset + 16 + attrStart
                            for (i in 0 until attrCount.coerceAtMost(200)) {
                                val aOff = attrsBase + i * attrSize
                                if (aOff + 20 > offset + chunkSize) break
                                val attrNameIdx = reader.i32At(aOff + 4)
                                val rawValueIdx = reader.i32At(aOff + 8)
                                val valueType = reader.u8At(aOff + 15)
                                val valueData = reader.i32At(aOff + 16)

                                val rawName = strings.getOrNull(attrNameIdx).orEmpty()
                                val attrName = rawName.ifEmpty {
                                    val resId = resourceIds.getOrNull(attrNameIdx)
                                    if (resId != null) ANDROID_ATTR_RES_IDS[resId].orEmpty() else ""
                                }
                                if (attrName.isEmpty()) continue

                                val decoded = decodeAttributeValue(valueType, valueData, rawValueIdx, strings)
                                attrs[attrName] = AttrValue(valueType, valueData, decoded)
                            }

                            if (xmlPreview.length < MAX_XML_PREVIEW_CHARS) {
                                xmlPreview.append("  ".repeat(depth.coerceAtMost(8)))
                                    .append("<").append(tagName)
                                for ((k, v) in attrs) {
                                    xmlPreview.append(" ").append(k).append("=\"").append(v.text).append("\"")
                                }
                                xmlPreview.append(">\n")
                            }
                            depth++

                            when (tagName) {
                                "manifest" -> {
                                    packageName = attrs["package"]?.text?.ifBlank { null } ?: packageName
                                    versionCode = attrs["versionCode"]?.intVal?.toLong() ?: versionCode
                                    versionName = attrs["versionName"]?.text?.ifBlank { null } ?: versionName
                                    compileSdk = attrs["compileSdkVersion"]?.intVal ?: compileSdk
                                }

                                "uses-sdk" -> {
                                    minSdk = attrs["minSdkVersion"]?.intVal ?: minSdk
                                    targetSdk = attrs["targetSdkVersion"]?.intVal ?: targetSdk
                                }

                                "uses-permission", "uses-permission-sdk-23" -> {
                                    val perm = attrs["name"]?.text?.trim().orEmpty()
                                    if (perm.isNotEmpty() && perm !in permissions) permissions.add(perm)
                                }

                                "application" -> {
                                    debuggable = attrs["debuggable"]?.boolVal ?: debuggable
                                    allowBackup = attrs["allowBackup"]?.boolVal ?: allowBackup
                                    usesCleartextTraffic = attrs["usesCleartextTraffic"]?.boolVal ?: usesCleartextTraffic
                                    extractNativeLibs = attrs["extractNativeLibs"]?.boolVal ?: extractNativeLibs
                                    testOnly = attrs["testOnly"]?.boolVal ?: testOnly
                                }

                                in COMPONENT_TAGS -> {
                                    val rawCompName = attrs["name"]?.text.orEmpty()
                                    val resolvedName = resolveComponentName(packageName, rawCompName)
                                    activeComponent = MutableComponentBuilder(
                                        type = tagName,
                                        name = resolvedName,
                                        exported = attrs["exported"]?.boolVal,
                                        permission = attrs["permission"]?.text?.ifBlank { null }
                                    )
                                }

                                "intent-filter" -> {
                                    if (activeComponent != null) {
                                        activeIntentFilter = MutableIntentFilterBuilder()
                                    }
                                }

                                "action" -> {
                                    attrs["name"]?.text?.takeIf { it.isNotBlank() }?.let {
                                        activeIntentFilter?.actions?.add(it)
                                    }
                                }

                                "category" -> {
                                    attrs["name"]?.text?.takeIf { it.isNotBlank() }?.let {
                                        activeIntentFilter?.categories?.add(it)
                                    }
                                }

                                "data" -> {
                                    attrs["scheme"]?.text?.takeIf { it.isNotBlank() }?.let {
                                        activeIntentFilter?.schemes?.add(it)
                                    }
                                }
                            }
                        }
                    }

                    RES_XML_END_ELEMENT_TYPE -> {
                        if (chunkSize >= 24) {
                            val nameIdx = reader.i32At(offset + 20)
                            val tagName = strings.getOrNull(nameIdx).orEmpty()
                            depth = (depth - 1).coerceAtLeast(0)
                            if (xmlPreview.length < MAX_XML_PREVIEW_CHARS) {
                                xmlPreview.append("  ".repeat(depth.coerceAtMost(8)))
                                    .append("</").append(tagName).append(">\n")
                            }
                            if (tagName == "intent-filter" && activeIntentFilter != null && activeComponent != null) {
                                activeComponent.filters.add(
                                    IntentFilterInfo(
                                        actions = activeIntentFilter.actions.toList(),
                                        categories = activeIntentFilter.categories.toList(),
                                        dataSchemes = activeIntentFilter.schemes.toList()
                                    )
                                )
                                activeIntentFilter = null
                            } else if (tagName in COMPONENT_TAGS && activeComponent != null) {
                                val hasFilters = activeComponent.filters.isNotEmpty()
                                components.add(
                                    ComponentInfo(
                                        type = activeComponent.type,
                                        name = activeComponent.name,
                                        exported = activeComponent.exported,
                                        exportedImplicitlyByIntentFilter = activeComponent.exported == null && hasFilters,
                                        permission = activeComponent.permission,
                                        intentFilters = activeComponent.filters.toList()
                                    )
                                )
                                activeComponent = null
                                activeIntentFilter = null
                            }
                        }
                    }
                }
                offset += chunkSize
            }

            ManifestInfo(
                packageName = packageName,
                versionCode = versionCode,
                versionName = versionName,
                minSdk = minSdk,
                targetSdk = targetSdk,
                compileSdk = compileSdk,
                debuggable = debuggable,
                allowBackup = allowBackup,
                usesCleartextTraffic = usesCleartextTraffic,
                extractNativeLibs = extractNativeLibs,
                testOnly = testOnly,
                permissions = permissions.sorted(),
                components = components,
                rawXmlPreview = xmlPreview.toString().trimEnd(),
                provenance = provenance
            )
        } catch (e: Exception) {
            ManifestInfo(
                parseError = "Failed to decode AndroidManifest.xml: ${e.message ?: e::class.simpleName}",
                provenance = provenance
            )
        }
    }

    private fun parseStringPool(
        bytes: ByteArray,
        poolOffset: Int,
        headerSize: Int,
        chunkSize: Int
    ): List<String> {
        if (chunkSize < 28) return emptyList()
        val reader = BinaryReader(bytes, littleEndian = true)
        val stringCount = reader.i32At(poolOffset + 8).coerceIn(0, 100_000)
        val flags = reader.i32At(poolOffset + 16)
        val stringsStart = reader.i32At(poolOffset + 20)
        val isUtf8 = (flags and UTF8_FLAG) != 0
        val poolEnd = (poolOffset + chunkSize).coerceAtMost(bytes.size)

        val result = ArrayList<String>(stringCount)
        val offsetsStart = poolOffset + headerSize
        val dataBase = poolOffset + stringsStart

        for (i in 0 until stringCount) {
            val idxPos = offsetsStart + i * 4
            if (idxPos + 4 > poolEnd) break
            val relOffset = reader.i32At(idxPos)
            if (relOffset < 0) {
                result.add("")
                continue
            }
            var strPos = dataBase + relOffset
            if (strPos < dataBase || strPos >= poolEnd) {
                result.add("")
                continue
            }

            if (isUtf8) {
                // Skip UTF-16 char count
                val c1 = bytes[strPos++].toInt() and 0xFF
                if ((c1 and 0x80) != 0 && strPos < poolEnd) strPos++
                if (strPos >= poolEnd) {
                    result.add("")
                    continue
                }
                // Read UTF-8 byte length
                var byteLen = bytes[strPos++].toInt() and 0xFF
                if ((byteLen and 0x80) != 0 && strPos < poolEnd) {
                    val lo = bytes[strPos++].toInt() and 0xFF
                    byteLen = ((byteLen and 0x7F) shl 8) or lo
                }
                val safeLen = byteLen.coerceIn(0, poolEnd - strPos)
                result.add(String(bytes, strPos, safeLen, Charsets.UTF_8))
            } else {
                if (strPos + 2 > poolEnd) {
                    result.add("")
                    continue
                }
                var charLen = reader.u16At(strPos)
                strPos += 2
                if ((charLen and 0x8000) != 0 && strPos + 2 <= poolEnd) {
                    val lo = reader.u16At(strPos)
                    strPos += 2
                    charLen = ((charLen and 0x7FFF) shl 16) or lo
                }
                val safeByteLen = (charLen * 2).coerceIn(0, poolEnd - strPos)
                result.add(String(bytes, strPos, safeByteLen, Charsets.UTF_16LE))
            }
        }
        return result
    }

    private fun decodeAttributeValue(
        type: Int,
        data: Int,
        rawValueIdx: Int,
        strings: List<String>
    ): String = when (type) {
        TYPE_STRING -> strings.getOrNull(data).orEmpty()
        TYPE_INT_BOOLEAN -> if (data != 0) "true" else "false"
        TYPE_INT_DEC -> data.toString()
        TYPE_INT_HEX -> "0x${(data.toLong() and 0xFFFFFFFFL).toString(16)}"
        else -> if (rawValueIdx != NO_INDEX) {
            strings.getOrNull(rawValueIdx) ?: "0x${(data.toLong() and 0xFFFFFFFFL).toString(16)}"
        } else {
            "0x${(data.toLong() and 0xFFFFFFFFL).toString(16)}"
        }
    }

    private fun resolveComponentName(packageName: String?, rawName: String): String {
        if (rawName.startsWith(".") && !packageName.isNullOrBlank()) {
            return packageName + rawName
        }
        if (rawName.isNotBlank() && !rawName.contains(".") && !packageName.isNullOrBlank()) {
            return "$packageName.$rawName"
        }
        return rawName.ifBlank { "(unnamed)" }
    }

    private data class AttrValue(val type: Int, val rawData: Int, val text: String) {
        val intVal: Int? get() = if (type == TYPE_INT_DEC || type == TYPE_INT_HEX) rawData else text.toIntOrNull()
        val boolVal: Boolean? get() = if (type == TYPE_INT_BOOLEAN) rawData != 0 else when (text.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    private class MutableComponentBuilder(
        val type: String,
        val name: String,
        val exported: Boolean?,
        val permission: String?
    ) {
        val filters = mutableListOf<IntentFilterInfo>()
    }

    private class MutableIntentFilterBuilder {
        val actions = mutableListOf<String>()
        val categories = mutableListOf<String>()
        val schemes = mutableListOf<String>()
    }
}
