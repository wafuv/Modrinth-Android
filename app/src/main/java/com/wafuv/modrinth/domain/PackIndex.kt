package com.wafuv.modrinth.domain

import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PackIndex(
    val name: String,
    val versionId: String,
    val game: String,
    val formatVersion: Int,
    val dependencies: Map<String, String> = emptyMap(),
    val files: List<PackFile>,
)

@Serializable
data class PackFile(
    val path: String,
    val hashes: Map<String, String>,
    val downloads: List<String>,
    val fileSize: Long,
    val env: Map<String, String> = emptyMap(),
) {
    fun toDownload(): ReleaseFile = ReleaseFile(
        url = downloads.firstOrNull { it.startsWith("https://") } ?: error("No HTTPS mirror for $path"),
        filename = path.substringAfterLast('/'),
        size = fileSize,
        primary = true,
        hashes = hashes,
    )
}

fun readPack(input: InputStream, json: Json): PackIndex = ZipInputStream(input).use { zip ->
    while (true) {
        val entry = zip.nextEntry ?: break
        if (entry.name != "modrinth.index.json" || entry.isDirectory) continue
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            require(output.size() + count <= 2_000_000) { "Modpack index exceeds 2 MB" }
            output.write(buffer, 0, count)
        }
        val bytes = output.toByteArray()
        val index = json.decodeFromString<PackIndex>(bytes.decodeToString())
        require(index.game == "minecraft" && index.formatVersion == 1) { "Unsupported modpack format" }
        require(index.files.size <= 2000) { "Modpack contains more than 2000 files" }
        require(index.files.all { file ->
            !file.path.startsWith("/") && '\\' !in file.path &&
                file.path.split('/').none { it.isBlank() || it == "." || it == ".." } && file.fileSize >= 0
        }) { "Invalid modpack file path or size" }
        return@use index
    }
    error("modrinth.index.json is missing")
}
