package com.wafuv.modrinth.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.*
import com.wafuv.modrinth.work.VersionUpload
import com.wafuv.modrinth.work.UploadPart
import com.wafuv.modrinth.work.VersionUploadWorker
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

@Composable
fun VersionEditor(vm: ResourceViewModel, project: String, open: (String) -> Unit, link: (String) -> Unit) {
    val request = Request("v2/project/$project/version", true)
    var edit by rememberSaveable { mutableStateOf("") }
    var delete by remember { mutableStateOf<String?>(null) }
    if (edit.isNotBlank()) {
        if (edit == "new") VersionForm(vm, project, null, link) { edit = ""; vm.load(request, true) }
        else Loaded(vm, Request("v2/version/$edit", true)) { raw ->
            VersionForm(vm, project, raw.obj(), link) { edit = ""; vm.load(request, true) }
        }
        TextButton(onClick = { edit = "" }) { Text(tr("Back to versions", "К списку версий")) }
        return
    }
    Button(onClick = { edit = "new" }) { Text(tr("Upload version", "Загрузить версию")) }
    TextButton(onClick = { vm.load(request, true) }) { Text(tr("Refresh", "Обновить")) }
    val work = vm.transfers.work
    val uploads by remember(project) { work.getWorkInfosByTagFlow("upload/$project") }.collectAsStateWithLifecycle(emptyList())
    uploads.forEach { info ->
        val message = when (info.state) {
            WorkInfo.State.RUNNING -> tr("Uploading", "Отправка") + " · " +
                android.text.format.Formatter.formatShortFileSize(LocalContext.current, info.progress.getLong("bytes", 0))
            WorkInfo.State.SUCCEEDED -> tr("Version uploaded", "Версия загружена")
            WorkInfo.State.FAILED -> tr("Upload failed", "Ошибка отправки") +
                info.outputData.getInt("code", 0).takeIf { it != 0 }?.let { " · HTTP $it" }.orEmpty()
            WorkInfo.State.CANCELLED -> tr("Upload cancelled", "Отправка отменена")
            else -> tr("Upload queued", "Версия в очереди")
        }
        Row {
            Text(message, Modifier.weight(1f))
            if (info.state == WorkInfo.State.SUCCEEDED) {
                val id = info.outputData.getString("version").orEmpty()
                if (id.isNotBlank()) TextButton(onClick = { open("privateVersion/$id") }) { Text(tr("Open", "Открыть")) }
            }
            if (!info.state.isFinished) TextButton(onClick = { work.cancelWorkById(info.id) }) { Text(tr("Cancel", "Отмена")) }
        }
    }
    Loaded(vm, request) { versions ->
        versions.arr().forEach { raw ->
            val item = raw.obj()
            val id = item.string("id")
            ListItem(headlineContent = { Text(item.string("name")) },
                supportingContent = { Text("${item.string("version_number")} · ${item.string("status")}") })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { open("privateVersion/$id") }) { Text(tr("Open", "Открыть")) }
                TextButton(onClick = { edit = id }) { Text(tr("Edit", "Изменить")) }
                TextButton(onClick = { delete = id }) { Text(tr("Delete", "Удалить")) }
            }
        }
    }
    delete?.let { id ->
        ConfirmDialog(tr("Permanently delete this version?", "Удалить версию без возможности восстановления?"),
            close = { delete = null }, proceed = {
                vm.action {
                    vm.repository.write("DELETE", "v2/version/$id")
                    delete = null
                    vm.load(request, true)
                }
            })
    }
}

@Composable
private fun VersionForm(vm: ResourceViewModel, project: String, version: JsonObject?, link: (String) -> Unit, saved: () -> Unit) {
    val current = version ?: JsonObject(emptyMap())
    val id = current.string("id")
    val context = LocalContext.current
    var name by rememberSaveable(id) { mutableStateOf(current.string("name")) }
    var number by rememberSaveable(id) { mutableStateOf(current.string("version_number")) }
    var loaders by rememberSaveable(id) { mutableStateOf(current.strings("loaders").joinToString(", ")) }
    var games by rememberSaveable(id) { mutableStateOf(current.strings("game_versions").joinToString(", ")) }
    var type by rememberSaveable(id) { mutableStateOf(current.string("version_type").ifBlank { "release" }) }
    var status by rememberSaveable(id) { mutableStateOf(current.string("status").ifBlank { "listed" }) }
    var featured by rememberSaveable(id) { mutableStateOf(current.string("featured") == "true") }
    var changelog by rememberSaveable(id) { mutableStateOf(current.string("changelog")) }
    var dependencies by rememberSaveable(id) { mutableStateOf(current.list("dependencies").joinToString("\n") { raw ->
        val item = raw.obj()
        listOf(item.string("dependency_type"), item.string("project_id").ifBlank { "-" },
            item.string("version_id").ifBlank { "-" }, item.string("file_name").ifBlank { "-" }).joinToString(" ")
    }) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var fileUris by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var primary by rememberSaveable { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.action {
            uris.forEach { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            fileUris = uris.map(Uri::toString)
            primary = 0
        }
    }
    Field(tr("Version title", "Название версии"), name) { name = it }
    Field(tr("Version number", "Номер версии"), number) { number = it }
    Field(tr("Game versions separated by commas", "Версии игры через запятую"), games) { games = it }
    Field(tr("Loaders separated by commas", "Загрузчики через запятую"), loaders) { loaders = it }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OptionMenu(tr("Release type", "Тип релиза"), type, listOf("release", "beta", "alpha"), { type = it }, false)
        OptionMenu(tr("Status", "Статус"), status, listOf("listed", "archived", "draft", "unlisted"), { status = it }, false)
    }
    Field(tr("Dependencies: type project-ID version-ID filename (use - for empty values)",
        "Зависимости: тип ID-проекта ID-версии имя-файла (пропуск через -)"), dependencies, true) { dependencies = it }
    Toggle(tr("Featured", "Рекомендуемая"), featured) { featured = it }
    Toggle(tr("Changelog preview", "Предпросмотр изменений"), preview) { preview = it }
    if (preview) Markdown(changelog, link) else Field(tr("Changelog", "Список изменений"), changelog, true) { changelog = it }
    if (id.isBlank()) {
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(tr("Choose files", "Выбрать файлы")) }
        fileUris.forEachIndexed { index, uri ->
            Row {
                RadioButton(primary == index, onClick = { primary = index })
                Text(Uri.parse(uri).lastPathSegment.orEmpty())
            }
        }
    } else {
        val files = current.list("files").map { it.obj() }
        files.forEachIndexed { index, file ->
            if (index == 0) Text(tr("Primary file", "Основной файл"))
            val hash = file["hashes"]?.obj()?.string("sha1").orEmpty()
            val active = file.string("primary") == "true"
            if (hash.isNotBlank()) TextButton(onClick = {
                vm.action {
                    vm.repository.write("PATCH", "v2/version/$id", buildJsonObject { putJsonArray("primary_file") { add("sha1"); add(hash) } })
                    vm.load(Request("v2/version/$id", true), true)
                }
            }) { Text((if (active) "● " else "○ ") + file.string("filename")) }
        }
    }
    val busy by vm.actionBusy.collectAsStateWithLifecycle()
    Button(enabled = !busy && name.isNotBlank() && number.isNotBlank() && (id.isNotBlank() || fileUris.isNotEmpty()), onClick = {
        vm.action {
            val payload = buildJsonObject {
                put("name", name)
                put("version_number", number)
                put("version_type", type)
                put("status", status)
                put("changelog", changelog)
                put("featured", featured)
                putJsonArray("loaders") { csvValues(loaders).forEach { add(it) } }
                putJsonArray("game_versions") { csvValues(games).forEach { add(it) } }
                putJsonArray("dependencies") {
                    dependencies.lineSequence().map(String::trim).filter(String::isNotBlank).forEach { line ->
                        val values = line.split(Regex("\\s+"), limit = 4)
                        require(values[0] in listOf("required", "optional", "incompatible", "embedded"))
                        add(buildJsonObject {
                            put("dependency_type", values[0])
                            listOf("project_id", "version_id", "file_name").forEachIndexed { index, key ->
                                values.getOrNull(index + 1)?.takeUnless { it == "-" }?.let { put(key, it) }
                            }
                        })
                    }
                }
                if (id.isBlank()) {
                    put("project_id", project)
                    putJsonArray("file_parts") { fileUris.indices.forEach { add("file$it") } }
                    put("primary_file", "file$primary")
                }
            }
            if (id.isNotBlank()) {
                vm.repository.write("PATCH", "v2/version/$id", payload)
            } else {
                val parts = withContext(Dispatchers.IO) {
                    fileUris.mapIndexed { index, raw ->
                        val uri = Uri.parse(raw)
                        val filename = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: "file$index"
                        UploadPart("file$index", filename, raw)
                    }
                }
                val user = vm.repository.get("v2/user", authenticated = true).obj().string("id")
                val key = "upload/${UUID.randomUUID()}"
                vm.settings.set(key, vm.repository.json.encodeToString(VersionUpload.serializer(), VersionUpload(user, payload, parts)))
                val wifi = vm.settings.observe("wifi").first() == "true"
                val work = OneTimeWorkRequestBuilder<VersionUploadWorker>().addTag("upload/$project")
                    .setInputData(workDataOf("key" to key))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(
                        if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED,
                    ).build()).build()
                withContext(Dispatchers.IO) { vm.transfers.work.enqueue(work).result.get() }
            }
            saved()
        }
    }) { Text(if (id.isBlank()) tr("Queue upload", "Поставить в очередь") else tr("Save changes", "Сохранить изменения")) }
}
