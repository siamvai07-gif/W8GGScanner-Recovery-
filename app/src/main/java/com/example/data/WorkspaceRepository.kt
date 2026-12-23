package com.example.data

import com.example.model.AiMessage
import com.example.model.AnalysisSessionSummary
import com.example.model.ApkAnalysisResult
import com.example.model.ProjectRecord
import com.example.model.SavedReportSummary
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Local atomic JSON persistence for projects, analysis sessions, saved reports,
 * and immutable copies of user-selected APK artifacts.
 *
 * Deleting a project NEVER deletes the user's original SAF document.
 * Internal artifact copies are retained unless the caller explicitly sets deleteArtifactCopies=true.
 */
class WorkspaceRepository(private val rootDir: File) {
    private val workspaceDir = File(rootDir, "workspace")
    private val sessionsDir = File(workspaceDir, "sessions")
    private val reportsDir = File(workspaceDir, "reports")
    private val artifactsDir = File(rootDir, "artifacts")
    private val projectsFile = File(workspaceDir, "projects.json")
    private val sessionIndexFile = File(workspaceDir, "session_index.json")

    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val mutex = Mutex()

    init {
        workspaceDir.mkdirs()
        sessionsDir.mkdirs()
        reportsDir.mkdirs()
        artifactsDir.mkdirs()
    }

    suspend fun copyArtifactImmutable(inputStream: InputStream): Result<Pair<File, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val temp = File(artifactsDir, "tmp_${UUID.randomUUID()}.apk")
                val md = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(16 * 1024)
                inputStream.use { input ->
                    temp.outputStream().use { out ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            md.update(buf, 0, read)
                            out.write(buf, 0, read)
                        }
                    }
                }
                val sha256 = md.digest().joinToString("") { "%02x".format(it) }
                val finalFile = safeChild(artifactsDir, "$sha256.apk")
                if (finalFile.exists()) {
                    temp.delete()
                } else {
                    if (!temp.renameTo(finalFile)) {
                        temp.copyTo(finalFile, overwrite = false)
                        temp.delete()
                    }
                }
                finalFile to sha256
            }
        }

    fun getArtifactFile(sha256: String): File? {
        if (!sha256.matches(Regex("[0-9a-f]{64}"))) return null
        val file = safeChild(artifactsDir, "$sha256.apk")
        return file.takeIf { it.exists() && it.isFile }
    }

    suspend fun loadProjects(): List<ProjectRecord> = withContext(Dispatchers.IO) {
        mutex.withLock { readProjectsLocked() }
    }

    suspend fun loadSessionIndex(): List<AnalysisSessionSummary> = withContext(Dispatchers.IO) {
        mutex.withLock { readSessionIndexLocked() }
    }

    suspend fun loadAnalysisSession(sessionId: String): ApkAnalysisResult? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!sessionId.matches(Regex("[A-Za-z0-9_-]+"))) return@withLock null
            val file = safeChild(sessionsDir, "$sessionId.json")
            if (!file.exists()) return@withLock null
            runCatching { gson.fromJson(file.readText(), ApkAnalysisResult::class.java) }.getOrNull()
        }
    }

    suspend fun saveAnalysisSession(result: ApkAnalysisResult, projectId: String? = null): AnalysisSessionSummary =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val sessionFile = safeChild(sessionsDir, "${result.id}.json")
                atomicWrite(sessionFile, gson.toJson(result))

                val summary = AnalysisSessionSummary(
                    id = result.id,
                    artifactName = result.fileName,
                    artifactSha256 = result.sha256,
                    packageName = result.manifest.packageName,
                    findingCount = result.findings.size,
                    criticalOrHighCount = result.findings.count { it.severity.rank >= 3 },
                    analyzedAtEpochMs = result.analyzedAtEpochMs,
                    durationMs = result.perfMetrics.analysisDurationMs
                )
                val updatedIndex = (listOf(summary) + readSessionIndexLocked().filterNot { it.id == result.id })
                    .take(100)
                atomicWrite(sessionIndexFile, gson.toJson(updatedIndex))

                if (projectId != null) {
                    val projects = readProjectsLocked().map { p ->
                        if (p.id == projectId) {
                            p.copy(
                                updatedAtEpochMs = System.currentTimeMillis(),
                                artifactSha256s = (p.artifactSha256s + result.sha256).distinct(),
                                sessionIds = (listOf(result.id) + p.sessionIds).distinct()
                            )
                        } else p
                    }
                    atomicWrite(projectsFile, gson.toJson(projects))
                }
                summary
            }
        }

    suspend fun createProject(name: String, notes: String = ""): ProjectRecord = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val project = ProjectRecord(
                id = UUID.randomUUID().toString(),
                name = name.trim().ifBlank { "Untitled Project" },
                notes = notes.trim(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val projects = listOf(project) + readProjectsLocked()
            atomicWrite(projectsFile, gson.toJson(projects))
            project
        }
    }

    suspend fun renameProject(projectId: String, newName: String): List<ProjectRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = readProjectsLocked().map { p ->
                if (p.id == projectId) p.copy(
                    name = newName.trim().ifBlank { p.name },
                    updatedAtEpochMs = System.currentTimeMillis()
                ) else p
            }
            atomicWrite(projectsFile, gson.toJson(updated))
            updated
        }
    }

    suspend fun updateProjectNotes(projectId: String, notes: String): List<ProjectRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = readProjectsLocked().map { p ->
                if (p.id == projectId) p.copy(
                    notes = notes,
                    updatedAtEpochMs = System.currentTimeMillis()
                ) else p
            }
            atomicWrite(projectsFile, gson.toJson(updated))
            updated
        }
    }

    suspend fun appendAiMessage(projectId: String, message: AiMessage): List<ProjectRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = readProjectsLocked().map { p ->
                if (p.id == projectId) p.copy(
                    aiMessages = (p.aiMessages + message).takeLast(100),
                    updatedAtEpochMs = System.currentTimeMillis()
                ) else p
            }
            atomicWrite(projectsFile, gson.toJson(updated))
            updated
        }
    }

    suspend fun clearProjectChat(projectId: String): List<ProjectRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = readProjectsLocked().map { p ->
                if (p.id == projectId) p.copy(
                    aiMessages = emptyList(),
                    updatedAtEpochMs = System.currentTimeMillis()
                ) else p
            }
            atomicWrite(projectsFile, gson.toJson(updated))
            updated
        }
    }

    suspend fun saveReport(
        title: String,
        format: String,
        content: String,
        artifactSha256: String,
        projectId: String?
    ): SavedReportSummary = withContext(Dispatchers.IO) {
        mutex.withLock {
            val id = UUID.randomUUID().toString()
            val ext = if (format.equals("JSON", ignoreCase = true)) "json" else "txt"
            val reportFile = safeChild(reportsDir, "$id.$ext")
            atomicWrite(reportFile, content)

            val summary = SavedReportSummary(
                id = id,
                title = title,
                format = format.uppercase(),
                artifactSha256 = artifactSha256,
                createdAtEpochMs = System.currentTimeMillis(),
                filePath = reportFile.absolutePath
            )
            if (projectId != null) {
                val updated = readProjectsLocked().map { p ->
                    if (p.id == projectId) p.copy(
                        reports = listOf(summary) + p.reports,
                        updatedAtEpochMs = System.currentTimeMillis()
                    ) else p
                }
                atomicWrite(projectsFile, gson.toJson(updated))
            }
            summary
        }
    }

    suspend fun deleteProject(
        projectId: String,
        deleteInternalArtifactCopies: Boolean = false
    ): List<ProjectRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val all = readProjectsLocked()
            val target = all.firstOrNull { it.id == projectId }
            val remaining = all.filterNot { it.id == projectId }
            atomicWrite(projectsFile, gson.toJson(remaining))

            if (deleteInternalArtifactCopies && target != null) {
                val stillReferenced = remaining.flatMap { it.artifactSha256s }.toSet()
                target.artifactSha256s
                    .filter { it !in stillReferenced }
                    .forEach { sha ->
                        if (sha.matches(Regex("[0-9a-f]{64}"))) {
                            safeChild(artifactsDir, "$sha.apk").delete()
                        }
                    }
            }
            remaining
        }
    }

    private fun readProjectsLocked(): List<ProjectRecord> {
        if (!projectsFile.exists()) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<ProjectRecord>>() {}.type
            gson.fromJson<List<ProjectRecord>>(projectsFile.readText(), type).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun readSessionIndexLocked(): List<AnalysisSessionSummary> {
        if (!sessionIndexFile.exists()) return emptyList()
        return runCatching {
            val type = object : TypeToken<List<AnalysisSessionSummary>>() {}.type
            gson.fromJson<List<AnalysisSessionSummary>>(sessionIndexFile.readText(), type).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun atomicWrite(target: File, content: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(content, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            temp.delete()
        }
    }

    private fun safeChild(base: File, fileName: String): File {
        val resolved = File(base, fileName).canonicalFile
        val baseCanonical = base.canonicalPath + File.separator
        require(resolved.path.startsWith(baseCanonical)) { "Invalid path confinement violation" }
        return resolved
    }
}
