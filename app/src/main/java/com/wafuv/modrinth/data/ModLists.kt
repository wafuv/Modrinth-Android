package com.wafuv.modrinth.data

import com.wafuv.modrinth.R
import com.wafuv.modrinth.domain.Project
import com.wafuv.modrinth.domain.ReleaseFile
import com.wafuv.modrinth.domain.Version
import com.wafuv.modrinth.domain.fileWithOrigin
import com.wafuv.modrinth.di.USER_AGENT
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val PASTE_API = "https://pastebin.ai/api/v1/pastes"
private val identifier = Regex("[A-Za-z0-9]{1,32}")
const val MAX_MOD_LIST_ITEMS = 250

@Serializable
data class ModListItem(val projectId: String, val title: String, val versionId: String? = null, val filename: String? = null)

@Serializable
private data class ModList(val schema: String, val items: List<ModListItem>)

@Serializable
private data class PasteRequest(
    val content: String,
    val expiration: String,
    @SerialName("max_views") val maxViews: Int?,
    val title: String,
    val visibility: String,
    val language: String,
)

data class ModListPreview(val bookmarks: List<Bookmark>, val files: List<ReleaseFile>, val unavailable: Int)

internal fun modListPasteId(link: String): String? {
    val url = link.trim().toHttpUrlOrNull() ?: return null
    val (kind, id) = url.pathSegments.takeIf { it.size == 2 } ?: return null
    return id.takeIf {
        url.isHttps && url.host == "pastebin.ai" && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty() && kind in listOf("p", "raw") && identifier.matches(id)
    }
}

@Singleton
class ModLists internal constructor(private val repository: ModrinthRepository, private val client: OkHttpClient) {
    @Inject constructor(repository: ModrinthRepository) : this(repository, OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build())

    private val json get() = repository.json

    fun export(items: List<ModListItem>): String = json.encodeToString(ModList("modrinth-client/mod-list/1", items))

    suspend fun share(items: List<ModListItem>, expiration: String, views: Int?): String {
        val content = export(items)
        val payload = json.encodeToString(PasteRequest(content, expiration, views, "Modrinth Client mod list", "unlisted", "json"))
        val response = paste(Request.Builder().url(PASTE_API)
            .post(payload.toRequestBody("application/json".toMediaType())))
        val id = response["id"]?.jsonPrimitive?.contentOrNull?.takeIf(identifier::matches)
            ?: throw UiError(R.string.mod_list_service_error)
        if ((views != null && response["max_views"]?.jsonPrimitive?.intOrNull != views) ||
            (expiration != "never" && response["expires_at"]?.jsonPrimitive?.contentOrNull.isNullOrBlank())) {
            throw UiError(R.string.mod_list_service_error)
        }
        return "https://pastebin.ai/p/$id"
    }

    suspend fun preview(link: String): ModListPreview {
        val id = modListPasteId(link) ?: throw UiError(R.string.mod_list_invalid_link)
        val response = paste(Request.Builder().url("$PASTE_API/$id"))
        val content = response["content"]?.jsonPrimitive?.contentOrNull ?: throw UiError(R.string.mod_list_invalid)
        val list = try {
            json.decodeFromString<ModList>(content)
        } catch (_: SerializationException) {
            throw UiError(R.string.mod_list_invalid)
        }
        if (list.schema != "modrinth-client/mod-list/1" || list.items.size !in 1..MAX_MOD_LIST_ITEMS ||
            list.items.any { !identifier.matches(it.projectId) ||
                (it.versionId != null && (!identifier.matches(it.versionId) || it.filename.isNullOrBlank())) ||
                (it.versionId == null && it.filename != null) }) throw UiError(R.string.mod_list_invalid)

        val items = list.items.distinctBy { Triple(it.projectId, it.versionId, it.filename) }
        val projects = fetch<Project>("v2/projects", items.map { it.projectId }).associateBy { it.id }
        val versions = fetch<Version>("v2/versions", items.mapNotNull { it.versionId }).associateBy { it.id }
        val bookmarks = projects.values.map { Bookmark(it.id, it.title, it.description, it.icon) }
        val files = items.mapNotNull { item ->
            val version = versions[item.versionId]?.takeIf { it.projectId == item.projectId && it.projectId in projects }
                ?: return@mapNotNull null
            version.files.firstOrNull { it.filename == item.filename }?.let(version::fileWithOrigin)
        }
        val unavailable = items.count { it.projectId !in projects && it.versionId == null } +
            items.count { it.versionId != null } - files.size
        return ModListPreview(bookmarks, files, unavailable)
    }

    private suspend inline fun <reified T> fetch(path: String, ids: List<String>): List<T> =
        ids.distinct().chunked(50).flatMap { batch ->
            json.decodeFromJsonElement<List<T>>(repository.get(path, mapOf("ids" to json.encodeToString(batch))))
        }

    private suspend fun paste(request: Request.Builder) = withContext(Dispatchers.IO) {
        client.newCall(request.header("User-Agent", USER_AGENT).build()).execute().use { response ->
            if (response.code == 404 || response.code == 410) throw UiError(R.string.mod_list_expired)
            if (response.code == 429) throw UiError(R.string.mod_list_rate_limit)
            val source = response.body?.source() ?: throw UiError(R.string.mod_list_service_error)
            if (!response.isSuccessful || source.request(1_048_577L)) throw UiError(R.string.mod_list_service_error)
            try {
                json.parseToJsonElement(source.readUtf8()).jsonObject
            } catch (_: IllegalArgumentException) {
                throw UiError(R.string.mod_list_service_error)
            }
        }
    }
}
