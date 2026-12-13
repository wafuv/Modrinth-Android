package com.wafuv.modrinth

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wafuv.modrinth.data.*
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

    private class FakeApi : ModrinthApi {
        var calls = 0
        var offline = false
        override suspend fun get(path: String, query: Map<String, String>, token: String?): Response<ResponseBody> {
            calls++
            if (offline) throw IOException("offline")
            return Response.success("""{"id":"test"}""".toResponseBody())
        }
        override suspend fun post(path: String, token: String, body: RequestBody): Response<ResponseBody> = error("Unexpected POST")
        override suspend fun patch(path: String, token: String, body: RequestBody): Response<ResponseBody> = error("Unexpected PATCH")
        override suspend fun delete(path: String, token: String): Response<ResponseBody> = error("Unexpected DELETE")
        override suspend fun deleteWithBody(path: String, token: String, body: RequestBody): Response<ResponseBody> = error("Unexpected DELETE")
        override suspend fun action(path: String, token: String): Response<ResponseBody> = error("Unexpected POST")
    }
}
