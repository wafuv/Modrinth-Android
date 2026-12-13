package com.wafuv.modrinth.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.*
import com.wafuv.modrinth.MainActivity
import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.AppSettings
import com.wafuv.modrinth.di.USER_AGENT
import com.wafuv.modrinth.domain.ReleaseFile
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@EntryPoint
@InstallIn(SingletonComponent::class)
interface Workers {
    fun settings(): AppSettings
    fun local(): com.wafuv.modrinth.data.LocalStore
    fun json(): Json
    fun repository(): com.wafuv.modrinth.data.ModrinthRepository
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val deps = EntryPointAccessors.fromApplication(context, Workers::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val transfer = inputData.getString("id") ?: return@withContext Result.failure()
        val saved = deps.settings().observe("transfer/$transfer").first()
        if (saved.isBlank()) return@withContext Result.failure()
        val file = deps.json().decodeFromString<ReleaseFile>(saved)
        val root = applicationContext.filesDir.resolve("downloads/$transfer").apply { mkdirs() }
        val safeName = file.filename.substringAfterLast('/').substringAfterLast('\\')
            .takeUnless { it.isBlank() || it == "." || it == ".." } ?: "download"
        val output = root.resolve(safeName)
        val partial = root.resolve("transfer.partial.tmp").let {
            if (it == output) root.resolve("transfer.pending.tmp") else it
        }
        try {
            setForeground(foreground(file.filename, 0))
            if (!output.exists()) {
                fetch(file, partial)
                try {
                    verify(file, partial)
                } catch (error: IntegrityError) {
                    partial.delete()
                    throw error
                }
                check(partial.renameTo(output)) { "Unable to finalize download" }
            }
            val folder = deps.settings().observe("downloadFolder").first()
            val uri = if (folder.isBlank()) "" else export(output, Uri.parse(folder))
            deps.local().completeDownload(transfer, safeName)
            Result.success(workDataOf("name" to safeName, "uri" to uri))
        } catch (error: CancellationException) {
            throw error
        } catch (error: IntegrityError) {
            Result.failure(workDataOf("error" to "integrity"))
        } catch (error: IOException) {
            if (runAttemptCount >= 4) Result.failure(workDataOf("error" to "io")) else Result.retry()
        } catch (error: Exception) {
            Result.failure(workDataOf("error" to "storage"))
        }
    }

    private suspend fun fetch(file: ReleaseFile, partial: File) {
        val url = file.url.toHttpUrlOrNull() ?: throw IntegrityError()
        if (!url.isHttps) throw IntegrityError()
        if (file.size > 0 && partial.length() == file.size) return
        val offset = partial.length()
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept-Encoding", "identity")
        if (offset > 0) request.header("Range", "bytes=$offset-")
        client.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 416) partial.delete()
                throw IOException("Download HTTP ${response.code}")
            }
            val append = response.code == 206 && response.header("Content-Range")?.startsWith("bytes $offset-") == true
            if (response.code == 206 && !append) throw IOException("Invalid Content-Range")
            val body = response.body ?: throw IOException("Empty file")
            val total = file.size.takeIf { it > 0 } ?: body.contentLength().takeIf { it > 0 }?.plus(if (append) offset else 0)
            var copied = if (append) offset else 0L
            var lastPercent = -1
            java.io.FileOutputStream(partial, append).buffered().use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        copied += size
                        if (total != null && copied > total) throw IntegrityError()
                        out.write(buffer, 0, size)
                        val percent = total?.let { ((copied.toDouble() / it) * 100).toInt() } ?: 0
                        if (percent >= lastPercent + 3) {
                            lastPercent = percent
                            setProgress(workDataOf("percent" to percent))
                            notifications.notify(id.hashCode(), foreground(file.filename, percent).notification)
                        }
                    }
                }
            }
            if (total != null && copied < total) throw IOException("Incomplete download")
        }
    }

    private suspend fun verify(file: ReleaseFile, partial: File) {
        if (file.size > 0 && partial.length() != file.size) throw IntegrityError()
        val digests = listOf("sha1" to "SHA-1", "sha512" to "SHA-512").mapNotNull { (key, algorithm) ->
            file.hashes[key]?.let { it to MessageDigest.getInstance(algorithm) }
        }
        if (digests.isEmpty()) throw IntegrityError()
        partial.inputStream().buffered().use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                digests.forEach { (_, digest) -> digest.update(buffer, 0, count) }
            }
        }
        if (digests.any { (value, digest) ->
                !value.equals(digest.digest().joinToString("") { "%02x".format(it) }, ignoreCase = true)
            }) throw IntegrityError()
    }

    private suspend fun export(file: File, folder: Uri): String {
        val tree = DocumentFile.fromTreeUri(applicationContext, folder) ?: throw IOException("Folder is unavailable")
        val created = tree.createFile("application/octet-stream", file.name) ?: throw IOException("Cannot create file")
        try {
            val stream = applicationContext.contentResolver.openOutputStream(created.uri) ?: throw IOException("Cannot write file")
            stream.use { out -> file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                }
            } }
        } catch (error: Exception) {
            created.delete()
            throw error
        }
        return created.uri.toString()
    }

    private fun foreground(name: String, percent: Int): ForegroundInfo {
        val channel = "modrinth_downloads"
        notifications.createNotificationChannel(NotificationChannel(channel, applicationContext.getString(R.string.downloads_channel),
            NotificationManager.IMPORTANCE_LOW))
        val launch = PendingIntent.getActivity(applicationContext, 0, Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(applicationContext, channel).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(name).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(launch)
            .setProgress(100, percent, percent == 0).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(id.hashCode(), notification)
    }

    private class IntegrityError : IOException()
    private companion object {
        val client = OkHttpClient.Builder().followSslRedirects(false).build()
    }
}
