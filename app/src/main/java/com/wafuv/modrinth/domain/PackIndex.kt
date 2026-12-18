package com.wafuv.modrinth.domain

import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.UiError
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
        url = downloads.firstOrNull { it.startsWith("https://") } ?: throw UiError(R.string.err_pack_no_mirror, path),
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
            if (output.size() + count > 2_000_000) throw UiError(R.string.err_pack_too_large)
            output.write(buffer, 0, count)
        }
        val bytes = output.toByteArray()
        val index = json.decodeFromString<PackIndex>(bytes.decodeToString())
        if (index.game != "minecraft" || index.formatVersion != 1) throw UiError(R.string.err_pack_unsupported)
        if (index.files.size > 2000) throw UiError(R.string.err_pack_too_many_files)
        if (!index.files.all { file ->
            !file.path.startsWith("/") && '\\' !in file.path &&
                file.path.split('/').none { it.isBlank() || it == "." || it == ".." } && file.fileSize >= 0
        }) throw UiError(R.string.err_pack_invalid_path)
        return@use index
    }
    throw UiError(R.string.err_pack_missing_index)
}
