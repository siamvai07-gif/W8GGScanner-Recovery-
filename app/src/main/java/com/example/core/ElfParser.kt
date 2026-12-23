package com.example.core

import com.example.model.ElfSummary
import com.example.model.Provenance

/**
 * Pure-Kotlin ELF32 / ELF64 header metadata parser for native .so libraries inside APKs.
 * Reports exact file-header metadata only; does not disassemble instructions or resolve runtime addresses.
 */
object ElfParser {
    const val ENGINE_NAME = "Built-in ELF Header Parser"
    const val ENGINE_VERSION = "1.0.0"

    fun parse(
        entryPath: String,
        bytes: ByteArray,
        sizeBytes: Long,
        sha256: String,
        artifactName: String,
        artifactSha256: String,
        timestampEpochMs: Long
    ): ElfSummary {
        val abiFolder = entryPath.split("/").getOrNull(1).orEmpty().ifBlank { "unknown" }
        val provenance = Provenance(
            artifactName = artifactName,
            artifactSha256 = artifactSha256,
            sourcePath = entryPath,
            engineName = ENGINE_NAME,
            engineVersion = ENGINE_VERSION,
            timestampEpochMs = timestampEpochMs,
            limitations = "Header metadata only (ELF magic, class, endianness, ABI/machine, section/program counts). Disassembly, symbol CFG, and pseudocode require Ghidra or Rizin on a configured backend."
        )

        val validMagic = bytes.size >= 52 &&
            bytes[0] == 0x7F.toByte() &&
            bytes[1] == 'E'.code.toByte() &&
            bytes[2] == 'L'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()

        if (!validMagic) {
            return ElfSummary(
                entryPath = entryPath,
                abiFolder = abiFolder,
                valid = false,
                elfClass = "Invalid",
                endianness = "Unknown",
                machine = "Unknown",
                type = "Unknown",
                sectionCount = 0,
                programHeaderCount = 0,
                entryPointHex = "0x0",
                sizeBytes = sizeBytes,
                sha256 = sha256,
                error = "Not a valid ELF binary header (bytes=${bytes.size}).",
                provenance = provenance
            )
        }

        val eiClass = bytes[4].toInt() and 0xFF
        val eiData = bytes[5].toInt() and 0xFF
        val is64Bit = eiClass == 2
        val littleEndian = eiData == 1
        val elfClass = when (eiClass) {
            1 -> "ELF32"
            2 -> "ELF64"
            else -> "Unknown ($eiClass)"
        }
        val endianLabel = when (eiData) {
            1 -> "Little-endian"
            2 -> "Big-endian"
            else -> "Unknown ($eiData)"
        }

        if (is64Bit && bytes.size < 64) {
            return ElfSummary(
                entryPath = entryPath,
                abiFolder = abiFolder,
                valid = false,
                elfClass = elfClass,
                endianness = endianLabel,
                machine = "Unknown",
                type = "Unknown",
                sectionCount = 0,
                programHeaderCount = 0,
                entryPointHex = "0x0",
                sizeBytes = sizeBytes,
                sha256 = sha256,
                error = "Truncated ELF64 header (${bytes.size} < 64 bytes).",
                provenance = provenance
            )
        }

        val reader = BinaryReader(bytes, littleEndian = littleEndian)
        val eType = reader.u16At(16)
        val eMachine = reader.u16At(18)

        val entryPoint = if (is64Bit) {
            reader.seek(24)
            reader.readI64()
        } else {
            reader.u32At(24)
        }
        val phNum = if (is64Bit) reader.u16At(56) else reader.u16At(44)
        val shNum = if (is64Bit) reader.u16At(60) else reader.u16At(48)

        val machineLabel = when (eMachine) {
            3 -> "x86 (EM_386)"
            40 -> "ARM32 (EM_ARM)"
            62 -> "x86_64 (EM_X86_64)"
            183 -> "AArch64 / arm64-v8a (EM_AARCH64)"
            243 -> "RISC-V (EM_RISCV)"
            else -> "Machine ID $eMachine"
        }

        val typeLabel = when (eType) {
            1 -> "Relocatable (ET_REL)"
            2 -> "Executable (ET_EXEC)"
            3 -> "Shared Object (ET_DYN)"
            4 -> "Core (ET_CORE)"
            else -> "Type $eType"
        }

        return ElfSummary(
            entryPath = entryPath,
            abiFolder = abiFolder,
            valid = true,
            elfClass = elfClass,
            endianness = endianLabel,
            machine = machineLabel,
            type = typeLabel,
            sectionCount = shNum,
            programHeaderCount = phNum,
            entryPointHex = "0x${entryPoint.toULong().toString(16)}",
            sizeBytes = sizeBytes,
            sha256 = sha256,
            provenance = provenance
        )
    }
}
