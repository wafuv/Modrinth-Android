package com.wafuv.modrinth

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wafuv.modrinth.data.*
import com.wafuv.modrinth.domain.Dependency
import com.wafuv.modrinth.domain.ReleaseFile
import com.wafuv.modrinth.domain.Version
import com.wafuv.modrinth.ui.TransferController
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    @Test
    fun deduplicatesConcurrentRequestsAndFallsBackToCache() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val api = FakeApi()
            val repository = ModrinthRepository(api, database.local(), TokenVault(context), Json)
            val path = "v2/project/example"
            val results = coroutineScope {
                val first = async { repository.get(path) }
                val second = async { repository.get(path) }
                first.await() to second.await()
            }
            assertEquals(results.first, results.second)
            assertEquals(1, api.calls)
            api.offline = true
            assertEquals(results.first, repository.get(path, force = true))
            assertEquals(2, api.calls)
        } finally {
            database.close()
        }
    }

    @Test
    fun persistsDownloadQueueAndDeduplicatesSharedDependencies() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val suffix = UUID.randomUUID().toString()
        fun file(name: String) = ReleaseFile("https://example.invalid/$suffix/$name.jar", "$name.jar", 500, true, emptyMap())
        val shared = Version("shared", "shared", "Shared", "1", "release", "", emptyList(), emptyList(), files = listOf(file("shared")))
        val api = FakeApi(mapOf("v2/version/shared" to Json.encodeToString(Version.serializer(), shared)))
        val repository = ModrinthRepository(api, database.local(), TokenVault(context), Json)
        val settings = AppSettings(context)
        val transfers = TransferController(context, repository, database.local(), settings)
        val first = shared.copy(id = "first", projectId = "one", dependencies = listOf(Dependency(versionId = "shared", type = "required")))
        val second = first.copy(id = "second", projectId = "two")
        try {
            transfers.addVersionToQueue(first, file("one"), includeDependencies = true)
            transfers.addVersionToQueue(second, file("two"), includeDependencies = true)
            val reopened = TransferController(context, repository, database.local(), settings)
            val queued = reopened.queue.first().filter { suffix in it.file.url }
            assertEquals(listOf("one.jar", "shared.jar", "two.jar"), queued.map { it.file.filename })
            assertTrue(database.local().downloads().first().isEmpty())

            val sharedEntry = queued[1]
            reopened.removeFromQueue(sharedEntry.id)
            val completed = queued.first()
            database.local().recordDownload(DownloadEntry(completed.id, completed.file.filename, 0, completed.file.filename))
            reopened.startQueue(setOf(completed.id))
            assertEquals(listOf(queued.last()), reopened.queue.first().filter { suffix in it.file.url })
            assertEquals(completed.file.filename, database.local().download(completed.id)?.outputName)
        } finally {
            transfers.queue.first().filter { suffix in it.file.url }.forEach { transfers.removeFromQueue(it.id) }
            database.close()
        }
    }

    private class FakeApi(private val responses: Map<String, String> = emptyMap()) : ModrinthApi {
        var calls = 0
        var offline = false
        override suspend fun get(path: String, query: Map<String, String>, token: String?): Response<ResponseBody> {
            calls++
            if (offline) throw IOException("offline")
            return Response.success((responses[path] ?: """{"id":"test"}""").toResponseBody())
        }
        override suspend fun post(path: String, token: String, body: RequestBody): Response<ResponseBody> = error("Unexpected POST")
        override suspend fun patch(path: String, token: String, body: RequestBody): Response<ResponseBody> = error("Unexpected PATCH")
        override suspend fun delete(path: String, token: String): Response<ResponseBody> = error("Unexpected DELETE")
        override suspend fun deleteWithBody(path: String, token: String, body: RequestBody): Response<ResponseBody> = error("Unexpected DELETE")
        override suspend fun action(path: String, token: String): Response<ResponseBody> = error("Unexpected POST")
    }
}
