package com.wafuv.modrinth.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val projectTypes = listOf("mod", "plugin", "resourcepack", "shader", "datapack", "modpack")
val searchOrders = listOf("relevance", "downloads", "follows", "newest", "updated")

@Serializable
data class Filters(
    val type: String = "",
    val order: String = "relevance",
    val versions: Set<String> = emptySet(),
    val loaders: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    val excluded: Set<String> = emptySet(),
    val client: String = "",
    val server: String = "",
    val license: String = "",
    val openSource: Boolean = false,
    val gallery: Boolean = false,
    val snapshots: Boolean = false,
) {
    fun facets(): String = Json.encodeToString(buildList {
        if (type.isNotBlank()) add(listOf("project_type:$type"))
        if (versions.isNotEmpty()) add(versions.sorted().map { "versions:$it" })
        if (loaders.isNotEmpty()) add(loaders.sorted().map { "categories:$it" })
        categories.sorted().forEach { add(listOf("categories:$it")) }
        excluded.sorted().forEach { add(listOf("categories!=$it")) }
        if (client.isNotBlank()) add(listOf("client_side:$client"))
        if (server.isNotBlank()) add(listOf("server_side:$server"))
        if (license.isNotBlank()) add(listOf("license:$license"))
        if (openSource) add(listOf("open_source:true"))
    })
}

@Serializable
data class Hit(
    @SerialName("project_id") val id: String,
    val slug: String,
    val title: String,
    val description: String = "",
    val author: String = "",
    @SerialName("project_type") val type: String = "",
    @SerialName("icon_url") val icon: String? = null,
    val categories: List<String> = emptyList(),
    @SerialName("display_categories") val displayCategories: List<String> = emptyList(),
    val versions: List<String> = emptyList(),
    val downloads: Long = 0,
    val follows: Long = 0,
    @SerialName("date_modified") val updated: String = "",
    val gallery: List<String> = emptyList(),
)

@Serializable
data class SearchPage(
    val hits: List<Hit>,
    @SerialName("total_hits") val total: Int,
)

@Serializable
data class GalleryImage(
    val url: String,
    val title: String? = null,
    val description: String? = null,
    val featured: Boolean = false,
)

@Serializable
data class Project(
    val id: String,
    val slug: String,
    val title: String,
    val description: String = "",
    val body: String = "",
    @SerialName("icon_url") val icon: String? = null,
    @SerialName("project_type") val type: String = "mod",
    val status: String = "",
    val downloads: Long = 0,
    val followers: Long = 0,
    val categories: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    @SerialName("client_side") val client: String = "",
    @SerialName("server_side") val server: String = "",
    val license: License? = null,
    val published: String = "",
    val updated: String = "",
    @SerialName("issues_url") val issues: String? = null,
    @SerialName("source_url") val source: String? = null,
    @SerialName("wiki_url") val wiki: String? = null,
    @SerialName("discord_url") val discord: String? = null,
    @SerialName("donation_urls") val donations: List<Donation>? = null,
    val gallery: List<GalleryImage> = emptyList(),
) {
    val shareUrl get() = "https://modrinth.com/$type/$slug"
}

@Serializable data class License(val id: String = "", val name: String = "", val url: String? = null)
@Serializable data class Donation(val platform: String = "", val url: String)

@Serializable
data class Version(
    val id: String,
    @SerialName("project_id") val projectId: String,
    val name: String,
    @SerialName("version_number") val number: String,
    @SerialName("version_type") val type: String,
    @SerialName("date_published") val date: String,
    @SerialName("game_versions") val gameVersions: List<String>,
    val loaders: List<String>,
    val changelog: String? = null,
    val downloads: Long = 0,
    val files: List<ReleaseFile> = emptyList(),
    val dependencies: List<Dependency> = emptyList(),
)

@Serializable
data class ReleaseFile(
    val url: String,
    val filename: String,
    val size: Long,
    val primary: Boolean,
    val hashes: Map<String, String>,
    val modListOrigin: ModListOrigin? = null,
)

@Serializable
data class ModListOrigin(val projectId: String, val versionId: String, val label: String)

fun Version.fileWithOrigin(file: ReleaseFile): ReleaseFile =
    file.copy(modListOrigin = ModListOrigin(projectId, id, name))

@Serializable
data class Dependency(
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("file_name") val filename: String? = null,
    @SerialName("dependency_type") val type: String,
)

fun modrinthRoute(host: String?, segments: List<String>): String? {
    if (host != "modrinth.com" && host != "www.modrinth.com") return null
    val kind = segments.getOrNull(0) ?: return null
    val id = segments.getOrNull(1)?.takeIf { it.matches(Regex("[a-zA-Z0-9._~-]+")) } ?: return null
    return when (kind) {
        in projectTypes -> {
            val version = segments.getOrNull(3)
            if (segments.getOrNull(2) == "version" && version?.matches(Regex("[a-zA-Z0-9._~-]+")) == true) {
                "projectVersion/$id/$version"
            } else "project/$id"
        }
        "user", "collection", "organization" -> "$kind/$id"
        else -> null
    }
}
