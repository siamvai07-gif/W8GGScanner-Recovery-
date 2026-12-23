# W8GGScanner Lab (Non-Root Static APK Analysis Assistant)

Original Android 16-compatible (`compileSdk`/`targetSdk` 36, `minSdk` 24) Kotlin + Jetpack Compose + Material 3 static APK analysis assistant inspired by defensive APK-inspection workflows. **Fully usable without root**, never invokes `su`, never claims private-process memory access, and never bundles unverified reverse-engineering binaries.

## Recovery Archive Inspection Status

`W8GGScanner_Recovery.zip` was **not present** in the project workspace at build time (only `README.md` containing `# W8GGScanner-Recovery-` and `debug.keystore` existed initially). No claims are made about Smali, JADX, Manifest, or asset contents from that archive.

## Build & Setup

- **JDK**: 21 (bytecode compatibility 17)
- **AGP**: 9.1.1 (built-in Kotlin support), **Gradle**: 9.3.1
- **Build Debug APK**: `./gradlew :app:assembleDebug`
- **Run Unit Tests**: `./gradlew :app:testDebugUnitTest`
- **Dependencies**: Standard Maven Central & Google Maven dependencies declared in `gradle/libs.versions.toml`
- **Signing**: Debug builds use the workspace `debug.keystore` (`debugConfig`). For release distribution, supply your own keystore.

## Feature Matrix

| Capability | Status | Evidence / Notes |
| --- | --- | --- |
| SAF APK Import & Immutable Copy | **Available** | `ActivityResultContracts.OpenDocument`, copied to `filesDir/artifacts/<sha256>.apk` |
| SHA-256 / SHA-1 & ZIP Inventory | **Available** | Built-in `ApkAnalyzer` v1.0.0 with bounded entry/read limits |
| Binary AXML Manifest Parser | **Available** | Built-in `AxmlManifestParser` v1.0.0 (string pool, SDK, flags, permissions, components, intent filters) |
| DEX Header, Classes & Strings | **Available** | Built-in `DexParser` v1.0.0 (header metadata, class descriptors, sampled printable strings) |
| ELF32 / ELF64 Header & ABI Metadata | **Available** | Built-in `ElfParser` v1.0.0 (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) |
| Signing Certificate Metadata | **Partial** | Extracts JAR v1 X.509 certs (`META-INF/*.{RSA,DSA,EC}`) and checks APK Sig Block v2+ magic; full v2/v3 verification needs `apksigner` |
| Static Security & Permission Audit | **Available** | Built-in `StaticSecurityAuditor` v1.0.0 with provenance, remediation, limitations & verified MASVS references |
| APK Comparison Diff | **Available** | `ApkComparator` diffs metadata, permissions, components, entries, sizes & hashes |
| Hex Explorer (File Offsets) | **Available** | `HexExplorer` 256B paged view, ASCII & hex byte search (labeled strictly as File Offset) |
| Performance Lab (Measured Only) | **Available** | Size breakdown, wall-clock parse ms, JVM heap delta |
| Projects & Workspace Storage | **Available** | Atomic JSON in `filesDir/workspace/`; deleting a project never deletes original SAF files |
| JSON & Human-Readable Report Export | **Available** | `ReportExporter` + SAF `CreateDocument` |
| Visible Installed Apps Discovery | **Available** | `PackageManager` with `<queries>` LAUNCHER intent (no `QUERY_ALL_PACKAGES`), real launch intent |
| Optional AI Assistant (BYO HTTPS) | **Not Configured** | Real OkHttp client + Android Keystore AES-256-GCM key storage + consent preview + fallback models |
| Optional Floating Quick-Return | **Disabled by Default** | Android 14–16 compliant `specialUse` FGS (`FloatingLauncherService`), requires user toggle + `SYSTEM_ALERT_WINDOW` |
| JADX / Apktool / apksigner / Ghidra / Rizin | **Unavailable** | Adapter boundary only; requires external PC backend |
| Wireless ADB Lab | **Unavailable** | No verified on-device ADB pairing client; read-only allowlist enforced in adapter |
| MCP Remote Servers | **Not Configured** | Zero remote servers by default |
| Root / Memory Freeze / Lua / Frida | **Out of Scope / Prohibited** | Intentionally excluded |

## Changelog (v1.0.0)

- Implemented offline APK static analysis core (`BinaryReader`, `AxmlManifestParser`, `DexParser`, `ElfParser`, `StaticSecurityAuditor`, `ApkAnalyzer`, `ApkComparator`, `HexExplorer`, `ReportExporter`).
- Added Keystore-backed credential encryption (`KeystoreCrypto`), HTTPS AI client (`AiAssistantClient`), atomic `WorkspaceRepository`, PackageManager `InstalledAppsRepository`, and honest `ExternalEngineAdapters`.
- Added 5-tab Material 3 adaptive UI (`Dashboard`, `Scan`, `Workspace`, `AI`, `Settings`) + 7-tab `AnalysisDetailScreen`.
- Added optional disabled-by-default `FloatingLauncherService` quick-return launcher.
- Added JVM unit tests (`CoreAnalysisUnitTest.kt`) and `THIRD_PARTY_NOTICES.md`.