package com.wafuv.modrinth

import com.wafuv.modrinth.domain.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class DomainTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun filtersKeepIndependentAndGroupsAndSortAlternatives() {
        val filters = Filters(type = "mod", versions = setOf("1.21.1", "1.20.1"),
            loaders = setOf("fabric", "forge"), categories = setOf("optimization"), excluded = setOf("magic"),
            client = "required", server = "optional", license = "MIT", openSource = true, gallery = true)
        val facets = json.parseToJsonElement(filters.facets()).jsonArray.map { group ->
            group.jsonArray.map { it.jsonPrimitive.content }
        }
        assertEquals(listOf(
            listOf("project_type:mod"), listOf("versions:1.20.1", "versions:1.21.1"),
            listOf("categories:fabric", "categories:forge"), listOf("categories:optimization"),
            listOf("categories!=magic"), listOf("client_side:required"), listOf("server_side:optional"),
            listOf("license:MIT"), listOf("open_source:true"),
        ), facets)
        assertEquals(filters, json.decodeFromString<Filters>(json.encodeToString(Filters.serializer(), filters)))
    }

    @Test
    fun appLinksAcceptProjectVersionAndRejectUntrustedHost() {
        assertEquals("projectVersion/sodium/mc1.21.1-0.6.13",
            modrinthRoute("modrinth.com", listOf("mod", "sodium", "version", "mc1.21.1-0.6.13")))
        assertEquals("collection/abcd", modrinthRoute("modrinth.com", listOf("collection", "abcd")))
        assertNull(modrinthRoute("modrinth.com.invalid", listOf("mod", "sodium")))
        assertNull(modrinthRoute("modrinth.com", listOf("mod", "sodium/extra")))
    }

    @Test
    fun parsesPackDependenciesAndKeepsHashes() {
        val index = readPack(pack("mods/example.jar").inputStream(), json)
        assertEquals("fabric-loader", index.dependencies.keys.single())
        assertEquals("example.jar", index.files.single().toDownload().filename)
        assertEquals("sha512", index.files.single().toDownload().hashes.keys.single())
    }

    @Test
    fun packRejectsInvalidIndexPaths() {
        assertThrows(IllegalArgumentException::class.java) {
            readPack(pack("mods/../outside.jar").inputStream(), json)
        }
    }

    @Test
    fun acceptsNullableModrinthFieldsAndUnknownServerFields() {
        val project = json.decodeFromString<Project>("""{
            "id":"a", "slug":"sodium", "title":"Sodium", "icon_url":null, "donation_urls":null,
            "gallery":[{"url":"https://cdn.modrinth.com/image.png","title":null}], "extra":true
        }""")
        assertNull(project.icon)
        assertEquals("https://modrinth.com/mod/sodium", project.shareUrl)
        assertEquals(1, project.gallery.size)
    }

    private fun pack(path: String): ByteArray = ByteArrayOutputStream().let { bytes ->
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("modrinth.index.json"))
            zip.write("""{
                "name":"Test", "versionId":"1", "game":"minecraft", "formatVersion":1,
                "dependencies":{"fabric-loader":"1"}, "files":[{"path":"$path","hashes":{"sha512":"abcdef"},
                "downloads":["https://cdn.modrinth.com/example.jar"],"fileSize":41}]
            }""".trimIndent().encodeToByteArray())
            zip.closeEntry()
        }
        bytes.toByteArray()
    }
}
