package com.wafuv.modrinth.data

import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

interface ModrinthApi {
    @GET
    suspend fun get(
        @Url path: String,
        @QueryMap query: Map<String, String>,
        @Header("Authorization") token: String?,
    ): Response<ResponseBody>

    @HTTP(method = "POST", hasBody = true)
    suspend fun post(@Url path: String, @Header("Authorization") token: String, @Body body: RequestBody): Response<ResponseBody>
    @HTTP(method = "PATCH", hasBody = true)
    suspend fun patch(@Url path: String, @Header("Authorization") token: String, @Body body: RequestBody): Response<ResponseBody>
    @HTTP(method = "DELETE", hasBody = true)
    suspend fun deleteWithBody(@Url path: String, @Header("Authorization") token: String, @Body body: RequestBody): Response<ResponseBody>
    @DELETE
    suspend fun delete(@Url path: String, @Header("Authorization") token: String): Response<ResponseBody>
    @POST
    suspend fun action(@Url path: String, @Header("Authorization") token: String): Response<ResponseBody>
}

class ApiFailure(val code: Int, val retrySeconds: Long = 0, val detail: String? = null) : IOException("HTTP $code")

@Singleton
class ModrinthRepository @Inject constructor(
    private val api: ModrinthApi,
    private val local: LocalStore,
    private val vault: TokenVault,
    val json: Json,
) {
    private val locks = Array(32) { Mutex() }
    private val limiter = Mutex()
    private val requestTimes = ArrayDeque<Long>()
    private var blockedUntil = 0L

    private suspend fun takeRequestSlot() = limiter.withLock {
        while (true) {
            val now = android.os.SystemClock.elapsedRealtime()
            while (requestTimes.firstOrNull()?.let { now - it >= 60_000L } == true) requestTimes.removeFirst()
            val localWait = if (requestTimes.size >= 300) requestTimes.first() + 60_000L - now else 0
            val wait = maxOf(localWait, blockedUntil - now)
            if (wait <= 0) {
                requestTimes.addLast(now)
                return@withLock
            }
            delay(wait)
        }
    }

    private fun checked(path: String): String {
        val route = path.substringBefore('?')
        require(route.matches(Regex("v[23]/[a-zA-Z0-9_./+~-]+")) && route.split('/').none { it == ".." || it == "." })
        require(path.substringAfter('?', "").none { it == '\n' || it == '\r' || it == '#' })
        return path
    }

    private suspend fun Response<ResponseBody>.read(): String {
        val headers = headers()
        val reset = headers["X-Ratelimit-Reset"]?.toLongOrNull()?.let {
            if (it > 86_400L) it - System.currentTimeMillis() / 1000 else it
        }
        val retry = maxOf(headers["Retry-After"]?.toLongOrNull() ?: 0, reset ?: 0, 0).coerceAtMost(60)
        if (code() == 429 || headers["X-Ratelimit-Remaining"] == "0") {
            limiter.withLock {
                blockedUntil = maxOf(blockedUntil, android.os.SystemClock.elapsedRealtime() + retry * 1000)
            }
        }
        if (!isSuccessful) {
            val detail = errorBody()?.use { body ->
                val source = body.source()
                source.request(4096)
                source.readUtf8(minOf(4096L, source.buffer.size))
            }
            throw ApiFailure(code(), retry, detail)
        }
        return body()?.use { it.string() }.orEmpty()
    }

    private suspend fun readGet(endpoint: String, query: Map<String, String>, token: String?): String {
        for (attempt in 0..2) {
            takeRequestSlot()
            try {
                return api.get(endpoint, query, token).read()
            } catch (error: ApiFailure) {
                if (error.code != 429 || attempt == 2 || error.retrySeconds > 10) throw error
                delay(maxOf(error.retrySeconds * 1000, 1000L shl attempt))
            }
        }
        error("GET retry loop exhausted")
    }

    suspend fun get(
        path: String,
        query: Map<String, String> = emptyMap(),
        authenticated: Boolean = false,
        force: Boolean = false,
        suppliedToken: String? = null,
    ): JsonElement = withContext(Dispatchers.IO) {
        val endpoint = checked(path)
        if (authenticated || suppliedToken != null) {
            val token = suppliedToken ?: vault.token() ?: throw ApiFailure(401)
            return@withContext json.parseToJsonElement(readGet(endpoint, query, token))
        }
        val key = endpoint + json.encodeToString<Map<String, String>>(query.toSortedMap())
        locks[(key.hashCode() % locks.size).absoluteValue].withLock {
            val cached = local.cached(key)
            if (!force && cached != null && System.currentTimeMillis() - cached.stored < 300_000L) {
                return@withLock json.parseToJsonElement(cached.body)
            }
            try {
                val response = readGet(endpoint, query, null)
                val parsed = json.parseToJsonElement(response)
                local.cache(CachedResponse(key, response, System.currentTimeMillis()))
                local.trimCache()
                parsed
            } catch (error: IOException) {
                if (error is ApiFailure && error.code in 400..499 && error.code != 429) throw error
                cached?.let { json.parseToJsonElement(it.body) } ?: throw error
            }
        }
    }

    suspend fun write(method: String, path: String, payload: JsonElement? = null, body: RequestBody? = null, invalidateCache: Boolean = true): String = withContext(Dispatchers.IO) {
        val endpoint = checked(path)
        val token = vault.token() ?: throw ApiFailure(401)
        val request = body ?: payload?.toString()?.toRequestBody("application/json".toMediaType())
        takeRequestSlot()
        val response = when (method) {
            "POST" -> if (request == null) api.action(endpoint, token) else api.post(endpoint, token, request)
            "PATCH" -> api.patch(endpoint, token, requireNotNull(request))
            "DELETE" -> if (request == null) api.delete(endpoint, token) else api.deleteWithBody(endpoint, token, request)
            else -> error("Unsupported method")
        }.read()
        if (invalidateCache) local.clearCache()
        response
    }
}
