package com.wafuv.modrinth.ui

import com.wafuv.modrinth.R
import android.content.Context
import androidx.work.*
import com.wafuv.modrinth.data.*
import com.wafuv.modrinth.domain.*
import com.wafuv.modrinth.work.DownloadWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.decodeFromJsonElement

@Serializable
data class QueuedDownload(val id: String, val file: ReleaseFile)

@Singleton
class TransferController @Inject constructor(
    @param:ApplicationContext val context: Context,
    private val repository: ModrinthRepository,
    private val local: LocalStore,
    private val settings: AppSettings,
) {
    val work = WorkManager.getInstance(context)
    val entries = local.downloads()
    private val queueLock = Mutex()
    private val queueSerializer = ListSerializer(QueuedDownload.serializer())
    val queue = settings.observe("downloadQueue", "[]").distinctUntilChanged().map { saved ->
        repository.json.decodeFromString(queueSerializer, saved)
    }

    suspend fun enqueueVersion(version: Version, artifact: ReleaseFile, includeDependencies: Boolean) {
        resolveFiles(version, artifact, includeDependencies).forEach { enqueue(it) }
    }

    suspend fun addVersionToQueue(version: Version, artifact: ReleaseFile, includeDependencies: Boolean) {
        addFilesToQueue(resolveFiles(version, artifact, includeDependencies))
    }

    suspend fun addFilesToQueue(files: List<ReleaseFile>) {
        require(files.all { it.filename.isNotBlank() })
        queueLock.withLock {
            val current = queue.first()
            val existingUrls = current.mapTo(mutableSetOf()) { it.file.url }
            val additions = files.filter { existingUrls.add(it.url) }.map { file ->
                QueuedDownload(UUID.randomUUID().toString(), file)
            }
            if (additions.isNotEmpty()) saveQueue(current + additions)
        }
    }

    suspend fun filesForModList(): List<ReleaseFile> {
        val saved = settings.observeValues(entries.first().map { "transfer/${it.id}" }).first()
        return (queue.first().map { it.file } + saved.map { repository.json.decodeFromString<ReleaseFile>(it) })
            .filter { it.modListOrigin != null }
            .distinctBy { it.url }
    }

    suspend fun removeFromQueue(id: String) = queueLock.withLock {
        saveQueue(queue.first().filterNot { it.id == id })
    }

    suspend fun startQueue(ids: Set<String>) = queueLock.withLock {
        var remaining = queue.first()
        for (entry in remaining.filter { it.id in ids }) {
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                val download = local.download(entry.id)
                // The worker may already exist if the app closed before saving the remaining queue.
                when {
                    download == null -> enqueue(entry.file, entry.id)
                    download.outputName == null && withContext(Dispatchers.IO) {
                        work.getWorkInfosForUniqueWork("download/${entry.id}").get().isEmpty()
                    } -> resume(entry.id)
                }
                remaining = remaining.filterNot { it.id == entry.id }
                saveQueue(remaining)
            }
        }
    }

    private suspend fun saveQueue(entries: List<QueuedDownload>) {
        settings.set("downloadQueue", repository.json.encodeToString(queueSerializer, entries))
    }

    private suspend fun resolveFiles(version: Version, artifact: ReleaseFile, includeDependencies: Boolean): List<ReleaseFile> {
        val files = mutableListOf(version.fileWithOrigin(artifact))
        if (includeDependencies) {
            val visited = mutableSetOf(version.id)
            suspend fun walk(release: Version) {
                for (dependency in release.dependencies.filter { it.type == "required" }) {
                    val dep = if (dependency.versionId != null) {
                        repository.json.decodeFromJsonElement<Version>(repository.get("v2/version/${dependency.versionId}"))
                    } else {
                        val project = dependency.projectId ?: throw UiError(R.string.err_no_project_id, dependency.filename.orEmpty())
                        val compatible = repository.get("v2/project/$project/version", mapOf(
                            "game_versions" to repository.json.encodeToString(ListSerializer(String.serializer()), release.gameVersions),
                            "loaders" to repository.json.encodeToString(ListSerializer(String.serializer()), release.loaders),
                        ))
                        val candidates = repository.json.decodeFromJsonElement<List<Version>>(compatible)
                        candidates.firstOrNull { it.type == "release" } ?: candidates.firstOrNull()
                        ?: throw UiError(R.string.err_no_compatible_version, project)
                    }
                    if (!visited.add(dep.id)) continue
                    if (visited.size > 250) throw UiError(R.string.err_too_many_dependencies)
                    val file = dep.files.firstOrNull { it.primary } ?: dep.files.firstOrNull()
                        ?: throw UiError(R.string.err_missing_download, dep.name)
                    files += dep.fileWithOrigin(file)
                    walk(dep)
                }
            }
            walk(version)
        }
        return files.distinctBy { it.url }
    }

    suspend fun enqueue(file: ReleaseFile) = enqueue(file, UUID.randomUUID().toString())

    private suspend fun enqueue(file: ReleaseFile, id: String) {
        require(file.filename.isNotBlank())
        settings.set("transfer/$id", repository.json.encodeToString(ReleaseFile.serializer(), file))
        try {
            local.recordDownload(DownloadEntry(id, file.filename, System.currentTimeMillis()))
            resume(id)
        } catch (error: Exception) {
            local.removeDownload(id)
            settings.set("transfer/$id", "")
            throw error
        }
    }

    suspend fun resume(id: String) {
        val network = if (settings.observe("wifi").first() == "true") NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<DownloadWorker>().setInputData(workDataOf("id" to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS).build()
        withContext(Dispatchers.IO) {
            work.enqueueUniqueWork("download/$id", ExistingWorkPolicy.KEEP, request).result.get()
        }
    }

    suspend fun pause(id: String) {
        withContext(Dispatchers.IO) { work.cancelUniqueWork("download/$id").result.get() }
    }

    suspend fun remove(id: String) {
        pause(id)
        local.removeDownload(id)
        settings.set("transfer/$id", "")
        withContext(Dispatchers.IO) { context.filesDir.resolve("downloads/$id").deleteRecursively() }
    }
}
