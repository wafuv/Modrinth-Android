package com.wafuv.modrinth.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

fun jsonBody(payload: JsonElement) = payload.toString().toRequestBody("application/json".toMediaType())

@Composable
fun ProjectEditor(vm: ResourceViewModel, id: String, open: (String) -> Unit, link: (String) -> Unit) {
    val newProject = id == "new"
    val request = Request("v2/project/$id", true)
    var pane by rememberSaveable { mutableIntStateOf(0) }
    ScreenColumn {
        Text(if (newProject) tr("New project", "Новый проект") else tr("Edit project", "Редактирование проекта"),
            style = MaterialTheme.typography.headlineMedium)
        if (newProject) ProjectForm(vm, null, open, link) else Loaded(vm, request) { response ->
            val project = response.obj()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(tr("Details", "Описание"), tr("Gallery", "Галерея"),
                    tr("Versions", "Версии"), tr("Team", "Команда")).forEachIndexed { index, label ->
                    FilterChip(pane == index, { pane = index }, label = { Text(label) })
                }
            }
            when (pane) {
                0 -> ProjectForm(vm, project, open, link)
                1 -> GalleryEditor(vm, project) { vm.load(request, true) }
                2 -> VersionEditor(vm, id, open, link)
                3 -> {
                    val team = project.string("team")
                    if (team.isNotBlank()) TeamEditor(vm, team, open)
                }
            }
        }
        ActionStatus(vm)
    }
}

@Composable
private fun ProjectForm(vm: ResourceViewModel, project: JsonObject?, open: (String) -> Unit, link: (String) -> Unit) {
    val id = project?.string("id").orEmpty()
    val isNew = project == null
    val current = project ?: JsonObject(emptyMap())
    var title by rememberSaveable(id) { mutableStateOf(current.string("title")) }
    var slug by rememberSaveable(id) { mutableStateOf(current.string("slug")) }
    var description by rememberSaveable(id) { mutableStateOf(current.string("description")) }
    var body by rememberSaveable(id) { mutableStateOf(current.string("body")) }
    var type by rememberSaveable(id) { mutableStateOf(current.string("project_type").ifBlank { "mod" }) }
    var categories by rememberSaveable(id) { mutableStateOf(current.strings("categories").joinToString(", ")) }
    var client by rememberSaveable(id) { mutableStateOf(current.string("client_side").ifBlank { "unknown" }) }
    var server by rememberSaveable(id) { mutableStateOf(current.string("server_side").ifBlank { "unknown" }) }
    var license by rememberSaveable(id) { mutableStateOf(current["license"]?.obj()?.string("id").orEmpty()) }
    var licenseUrl by rememberSaveable(id) { mutableStateOf(current["license"]?.obj()?.string("url").orEmpty()) }
    var issues by rememberSaveable(id) { mutableStateOf(current.string("issues_url")) }
    var source by rememberSaveable(id) { mutableStateOf(current.string("source_url")) }
    var wiki by rememberSaveable(id) { mutableStateOf(current.string("wiki_url")) }
    var discord by rememberSaveable(id) { mutableStateOf(current.string("discord_url")) }
    var donations by rememberSaveable(id) { mutableStateOf(current.list("donation_urls").joinToString("\n") {
        "${it.obj().string("id")} ${it.obj().string("url")}"
    }) }
    var status by rememberSaveable(id) { mutableStateOf(current.string("status")) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var icon by rememberSaveable(id) { mutableStateOf("") }
    var imageIds by rememberSaveable(id) { mutableStateOf<List<String>>(emptyList()) }
    val busy by vm.actionBusy.collectAsStateWithLifecycle()
    Field(tr("Title", "Название"), title) { title = it }
    Field("Slug", slug) { slug = it }
    Field(tr("Summary", "Краткое описание"), description) { description = it }
    if (isNew) OptionMenu(tr("Project type", "Тип проекта"), type, listOf("mod", "modpack"), { type = it }, false)
    Field(tr("Categories separated by commas", "Категории через запятую"), categories) { categories = it }
    Loaded(vm, Request("v2/tag/category")) { tags ->
        Chips(tags.arr().map { it.obj() }.filter { it.string("project_type") == type }.map { it.string("name") },
            csvValues(categories).toSet()) { categories = it.joinToString(", ") }
    }
    val sides = listOf("required", "optional", "unsupported", "unknown")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OptionMenu(tr("Client", "Клиент") + " • $client", "", sides, { client = it }, false)
        OptionMenu(tr("Server", "Сервер") + " • $server", "", sides, { server = it }, false)
    }
    Field(tr("License identifier", "Идентификатор лицензии"), license) { license = it }
    Field(tr("License URL", "Ссылка на лицензию"), licenseUrl) { licenseUrl = it }
    Field(tr("Issues URL", "Ссылка на баг-трекер"), issues) { issues = it }
    Field(tr("Source URL", "Ссылка на исходники"), source) { source = it }
    Field(tr("Wiki URL", "Ссылка на вики"), wiki) { wiki = it }
    Field(tr("Discord URL", "Ссылка на Discord"), discord) { discord = it }
    Field(tr("Donations, one platform ID and URL per line", "Донаты, ID площадки и URL на каждой строке"), donations, true) { donations = it }
    if (isNew) ImageButton(tr("Choose icon", "Выбрать иконку")) { _, uri, _ -> icon = uri.toString() }
    if (icon.isNotBlank()) AsyncImage(Uri.parse(icon), tr("Project icon", "Иконка проекта"), Modifier.size(64.dp))
    if (!isNew) {
        OptionMenu(tr("Status", "Статус"), status,
            listOf(status, "draft", "processing", "approved", "unlisted", "archived", "private").filter(String::isNotBlank), { status = it }, false)
        ImageButton(tr("Change icon", "Изменить иконку")) { context, uri, extension ->
            vm.action {
                vm.repository.write("PATCH", "v2/project/$id/icon?ext=$extension", body = uriBody(context, uri))
                vm.load(Request("v2/project/$id", true), true)
            }
        }
    }
    ImageButton(tr("Insert an image in Markdown", "Вставить изображение в Markdown")) { imageContext, uri, extension ->
        vm.action {
            val association = if (id.isBlank()) "" else "&project_id=$id"
            val raw = vm.repository.write("POST", "v3/image?ext=$extension&context=project$association",
                body = uriBody(imageContext, uri), invalidateCache = false)
            val image = vm.repository.json.parseToJsonElement(raw).obj()
            require(image.string("url").isNotBlank()) { "Modrinth did not return an image URL" }
            imageIds = imageIds + image.string("id")
            body += "\n\n![](${image.string("url")})\n"
        }
    }
    Toggle(tr("Markdown preview", "Предпросмотр Markdown"), preview) { preview = it }
    if (preview) Markdown(body, link) else Field("Markdown", body, true) { body = it }
    Button(enabled = !busy && title.isNotBlank() && slug.isNotBlank() && description.isNotBlank() && license.isNotBlank(), onClick = {
        vm.action {
            val payload = buildJsonObject {
                put("title", title.trim())
                put("slug", slug.trim())
                put("description", description)
                put("body", body)
                put("client_side", client)
                put("server_side", server)
                put("license_id", license.trim())
                put("license_url", licenseUrl.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
                putJsonArray("categories") { csvValues(categories).forEach { add(it) } }
                mapOf("issues_url" to issues, "source_url" to source, "wiki_url" to wiki, "discord_url" to discord)
                    .forEach { (key, value) -> put(key, value.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull) }
                putJsonArray("donation_urls") {
                    donations.lineSequence().map(String::trim).filter(String::isNotEmpty).forEach { line ->
                        val platform = line.substringBefore(' ')
                        val url = line.substringAfter(' ', "").trim()
                        require(url.startsWith("https://")) { "A donation URL must use HTTPS" }
                        add(buildJsonObject { put("id", platform); put("platform", platform); put("url", url) })
                    }
                }
                if (isNew) {
                    put("project_type", type)
                    put("is_draft", true)
                    putJsonArray("initial_versions") {}
                    putJsonArray("uploaded_images") { imageIds.filter(String::isNotBlank).forEach { add(it) } }
                } else if (status != current.string("status")) put("status", status)
            }
            if (isNew) {
                val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("data", null, jsonBody(payload))
                if (icon.isNotBlank()) {
                    val uri = Uri.parse(icon)
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val extension = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "png"
                    multipart.addFormDataPart("icon", "icon.$extension", uriBody(context, uri))
                }
                val created = vm.repository.write("POST", "v2/project", body = multipart.build())
                open("privateProject/${vm.repository.json.parseToJsonElement(created).obj().string("id")}")
            } else {
                vm.repository.write("PATCH", "v2/project/$id", payload)
                vm.load(Request("v2/project/$id", true), true)
                open("privateProject/$id")
            }
        }
    }) { Text(tr("Save project", "Сохранить проект")) }
    if (!isNew) TextButton(onClick = { delete = true }) { Text(tr("Delete project", "Удалить проект"), color = MaterialTheme.colorScheme.error) }
    if (delete) ConfirmDialog(tr("Permanently delete this project?", "Удалить проект без возможности восстановления?"),
        close = { delete = false }, proceed = {
            vm.action {
                vm.repository.write("DELETE", "v2/project/$id")
                delete = false
                open("dashboard")
            }
        })
}

@Composable
private fun GalleryEditor(vm: ResourceViewModel, project: JsonObject, reload: () -> Unit) {
    val path = "v2/project/${project.string("id")}/gallery"
    var edit by remember { mutableStateOf<JsonObject?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    ImageButton(tr("Upload gallery image", "Загрузить изображение")) { context, uri, ext ->
        vm.action {
            vm.repository.write("POST", "$path?ext=$ext&featured=false", body = uriBody(context, uri))
            reload()
        }
    }
    project.list("gallery").forEach { raw ->
        val item = raw.obj()
        val url = item.string("url")
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                AsyncImage(url, item.string("title"), Modifier.fillMaxWidth().height(166.dp))
                Text(item.string("title"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { edit = item }) { Text(tr("Edit", "Изменить")) }
                    TextButton(onClick = { remove = url }) { Text(tr("Delete", "Удалить")) }
                }
            }
        }
    }
    edit?.let { item ->
        var title by remember(item) { mutableStateOf(item.string("title")) }
        var description by remember(item) { mutableStateOf(item.string("description")) }
        var order by remember(item) { mutableStateOf(item.string("ordering")) }
        var featured by remember(item) { mutableStateOf(item.string("featured") == "true") }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(tr("Edit image", "Изменить изображение")) },
            text = { Column {
                Field(tr("Title", "Заголовок"), title) { title = it }
                Field(tr("Description", "Описание"), description) { description = it }
                Field(tr("Order", "Порядок"), order) { order = it }
                Toggle(tr("Featured", "Главное"), featured) { featured = it }
                ActionStatus(vm)
            } },
            confirmButton = { TextButton(onClick = {
                vm.action {
                    val query = mapOf("url" to item.string("url"), "title" to title, "description" to description,
                        "featured" to featured.toString(), "ordering" to (order.toIntOrNull() ?: 0).toString())
                        .entries.joinToString("&") { (k, v) -> "$k=${Uri.encode(v)}" }
                    vm.repository.write("PATCH", "$path?$query", buildJsonObject {})
                    reload()
                    edit = null
                }
            }) { Text(tr("Save", "Сохранить")) } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text(tr("Cancel", "Отмена")) } })
    }
    remove?.let { url ->
        ConfirmDialog(tr("Delete this image?", "Удалить изображение?"), close = { remove = null }, proceed = {
            vm.action {
                vm.repository.write("DELETE", "$path?url=${Uri.encode(url)}")
                reload()
                remove = null
            }
        })
    }
}
