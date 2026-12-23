package com.example.data

import com.example.core.ApkAnalyzer
import com.example.core.AxmlManifestParser
import com.example.core.DexParser
import com.example.core.ElfParser
import com.example.core.StaticSecurityAuditor
import com.example.model.AdbAllowlistedCommand
import com.example.model.AiProviderConfig
import com.example.model.CapabilityStatus
import com.example.model.ToolCapability

/**
 * Honest capability-check boundaries for built-in offline engines vs external engines/backends.
 * Never pretends an unbundled engine (Apktool, JADX, Ghidra, Rizin, Frida, wireless ADB daemon)
 * is installed or operational on-device.
 */
object ExternalEngineAdapters {

    fun evaluateCapabilities(aiConfig: AiProviderConfig, overlayEnabled: Boolean): List<ToolCapability> = listOf(
        ToolCapability(
            id = "builtin_axml",
            name = AxmlManifestParser.ENGINE_NAME,
            category = "Built-in Offline",
            status = CapabilityStatus.AVAILABLE,
            versionOrDetail = "v${AxmlManifestParser.ENGINE_VERSION}",
            limitation = "Decodes binary XML directly; @resource references require ARSC resolution."
        ),
        ToolCapability(
            id = "builtin_dex",
            name = DexParser.ENGINE_NAME,
            category = "Built-in Offline",
            status = CapabilityStatus.AVAILABLE,
            versionOrDetail = "v${DexParser.ENGINE_VERSION}",
            limitation = "Header counts, class names, and sampled strings only — no disassembly or pseudocode."
        ),
        ToolCapability(
            id = "builtin_elf",
            name = ElfParser.ENGINE_NAME,
            category = "Built-in Offline",
            status = CapabilityStatus.AVAILABLE,
            versionOrDetail = "v${ElfParser.ENGINE_VERSION}",
            limitation = "ELF32/64 header metadata only — no instruction disassembly or CFG."
        ),
        ToolCapability(
            id = "builtin_rules",
            name = StaticSecurityAuditor.RULESET_NAME,
            category = "Built-in Offline",
            status = CapabilityStatus.AVAILABLE,
            versionOrDetail = "v${StaticSecurityAuditor.RULESET_VERSION}",
            limitation = "Static pattern checks only; 'not detected' does not mean 'safe'."
        ),
        ToolCapability(
            id = "builtin_apk_zip",
            name = "ZIP/APK Hashing & Comparison",
            category = "Built-in Offline",
            status = CapabilityStatus.AVAILABLE,
            versionOrDetail = "v${ApkAnalyzer.ENGINE_VERSION}",
            limitation = "JAR v1 X.509 extraction & v2+ marker check; full v2/v3 verification needs apksigner."
        ),
        ToolCapability(
            id = "ai_endpoint",
            name = "AI Assistant (BYO HTTPS Endpoint)",
            category = "Network (Optional)",
            status = if (aiConfig.hasStoredApiKey && aiConfig.endpointUrl.startsWith("https://") && aiConfig.primaryModel.isNotBlank()) {
                CapabilityStatus.AVAILABLE
            } else {
                CapabilityStatus.NOT_CONFIGURED
            },
            versionOrDetail = if (aiConfig.hasStoredApiKey) aiConfig.primaryModel else "No key stored",
            limitation = "Requires explicit user-configured endpoint & Keystore-encrypted key. Off by default."
        ),
        ToolCapability(
            id = "overlay_launcher",
            name = "Floating Quick-Return Launcher",
            category = "Optional System",
            status = if (overlayEnabled) CapabilityStatus.AVAILABLE else CapabilityStatus.NOT_CONFIGURED,
            versionOrDetail = if (overlayEnabled) "Enabled by user" else "Disabled by default",
            limitation = "Return-to-app shortcut only; never reads screen or inspects other apps."
        ),
        ToolCapability(
            id = "ext_jadx",
            name = "JADX / Java Decompiler Backend",
            category = "External Engine",
            status = CapabilityStatus.UNAVAILABLE,
            versionOrDetail = "Not bundled on phone",
            limitation = "Requires a separately configured PC backend."
        ),
        ToolCapability(
            id = "ext_apktool",
            name = "Apktool / apksigner Rebuild & Sign Lab",
            category = "External Engine",
            status = CapabilityStatus.UNAVAILABLE,
            versionOrDetail = "Not bundled on phone",
            limitation = "Decode, rebuild, zipalign, and v2/v3 signing require external build tools."
        ),
        ToolCapability(
            id = "ext_ghidra_rizin",
            name = "Ghidra / Rizin Disassembly & Xrefs",
            category = "External Engine",
            status = CapabilityStatus.UNAVAILABLE,
            versionOrDetail = "Not bundled on phone",
            limitation = "Function mapping, disassembly, xrefs, and pseudocode require a PC backend."
        ),
        ToolCapability(
            id = "ext_adb",
            name = "Wireless ADB Lab",
            category = "External Engine",
            status = CapabilityStatus.UNAVAILABLE,
            versionOrDetail = "No verified ADB pairing client",
            limitation = "Non-root Android apps do not include an authenticated ADB daemon/client without external setup. ADB does not grant root or private-process memory access."
        ),
        ToolCapability(
            id = "ext_mcp",
            name = "MCP Remote Tool Servers",
            category = "Network (Optional)",
            status = CapabilityStatus.NOT_CONFIGURED,
            versionOrDetail = "0 servers configured",
            limitation = "MCP is a protocol, not an analysis engine. Default is zero remote servers."
        )
    )

    val adbAllowlist: List<AdbAllowlistedCommand> = listOf(
        AdbAllowlistedCommand(
            id = "adb_id",
            label = "Shell Identity",
            commandTemplate = "id",
            description = "Inspect the actual non-root shell UID/GID identity."
        ),
        AdbAllowlistedCommand(
            id = "adb_getprop",
            label = "Device SDK & ABI",
            commandTemplate = "getprop ro.build.version.release; getprop ro.product.cpu.abi",
            description = "Read OS release and primary CPU ABI."
        ),
        AdbAllowlistedCommand(
            id = "adb_pm_list",
            label = "Installed Packages (User)",
            commandTemplate = "pm list packages -3",
            description = "List third-party packages visible to the ADB shell user."
        )
    )

    fun isAdbCommandAllowlisted(command: String): Boolean =
        adbAllowlist.any { it.commandTemplate == command.trim() }
}
