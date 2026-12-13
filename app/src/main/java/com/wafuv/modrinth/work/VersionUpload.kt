package com.wafuv.modrinth.work

import android.content.Context
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.wafuv.modrinth.data.ApiFailure
import com.wafuv.modrinth.ui.jsonBody
import com.wafuv.modrinth.ui.obj
import com.wafuv.modrinth.ui.string
import com.wafuv.modrinth.ui.uriBody
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.ForwardingSink
import okio.Buffer
import okio.buffer

@Serializable
data class UploadPart(val name: String, val filename: String, val uri: String)

@Serializable
data class VersionUpload(val user: String, val fields: JsonObject, val files: List<UploadPart>)

class VersionUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val deps = EntryPointAccessors.fromApplication(context, Workers::class.java)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val key = inputData.getString("key") ?: return@withContext Result.failure()
        val raw = deps.settings().observe(key).first()
        if (raw.isBlank()) return@withContext Result.failure()
        val upload = deps.json().decodeFromString<VersionUpload>(raw)
        try {
            val user = deps.repository().get("v2/user", authenticated = true).obj().string("id")
            check(user == upload.user) { "Sign in with the account that prepared the upload" }
            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("data", null, jsonBody(upload.fields))
            upload.files.forEach { part ->
                multipart.addFormDataPart(part.name, part.filename, uriBody(applicationContext, Uri.parse(part.uri)))
            }
            val body = multipart.build()
            val counted = object : RequestBody() {
                override fun contentType() = body.contentType()
                override fun contentLength() = body.contentLength()
                override fun isOneShot() = true
                override fun writeTo(sink: BufferedSink) {
                    var written = 0L
                    var reported = 0L
                    val tracker = object : ForwardingSink(sink) {
                        override fun write(source: Buffer, byteCount: Long) {
                            if (isStopped) throw java.io.IOException("Upload cancelled")
                            super.write(source, byteCount)
                            written += byteCount
                            if (written - reported >= 512 * 1024) {
                                reported = written
                                setProgressAsync(workDataOf("bytes" to written))
                            }
                        }
                    }.buffer()
                    body.writeTo(tracker)
                    tracker.flush()
                }
            }
            val result = deps.repository().write("POST", "v2/version", body = counted)
            val versionId = deps.json().parseToJsonElement(result).obj().string("id")
            deps.settings().set(key, "")
            Result.success(workDataOf("version" to versionId))
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiFailure) {
            if (error.code == 429 && runAttemptCount < 3) Result.retry()
            else Result.failure(workDataOf("code" to error.code))
        } catch (error: Exception) {
            Result.failure()
        }
    }
}
