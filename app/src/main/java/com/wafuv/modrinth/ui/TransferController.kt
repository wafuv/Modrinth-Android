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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.decodeFromJsonElement

@Singleton
class TransferController @Inject constructor(
    @param:ApplicationContext val context: Context,
    private val repository: ModrinthRepository,
    private val local: LocalStore,
    private val settings: AppSettings,
) {
    val work = WorkManager.getInstance(context)
    val entries = local.downloads()

    suspend fun enqueueVersion(version: Version, artifact: ReleaseFile, includeDependencies: Boolean) {
        val files = mutableListOf(artifact)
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
                    files += dep.files.firstOrNull { it.primary } ?: dep.files.firstOrNull()
                        ?: throw UiError(R.string.err_missing_download, dep.name)
                    walk(dep)
                }
            }
            walk(version)
        }
        files.distinctBy { it.url }.forEach { enqueue(it) }
    }

    suspend fun enqueue(file: ReleaseFile) {
        require(file.filename.isNotBlank())
        val id = UUID.randomUUID().toString()
        settings.set("transfer/$id", repository.json.encodeToString(ReleaseFile.serializer(), file))
        local.recordDownload(DownloadEntry(id, file.filename, System.currentTimeMillis()))
        try {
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
