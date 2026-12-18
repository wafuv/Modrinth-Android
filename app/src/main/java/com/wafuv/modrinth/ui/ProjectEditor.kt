package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.UiError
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
        Text(stringResource(if (newProject) R.string.new_project else R.string.editor_edit_project),
            style = MaterialTheme.typography.headlineMedium)
        if (newProject) ProjectForm(vm, null, open, link) else Loaded(vm, request) { response ->
            val project = response.obj()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(stringResource(R.string.tab_details), stringResource(R.string.tab_gallery),
                    stringResource(R.string.tab_versions), stringResource(R.string.team)).forEachIndexed { index, label ->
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
    Field(stringResource(R.string.field_title), title) { title = it }
    Field(stringResource(R.string.field_slug), slug) { slug = it }
    Field(stringResource(R.string.field_summary), description) { description = it }
    if (isNew) OptionMenu(stringResource(R.string.field_project_type), type, listOf("mod", "modpack"), { type = it }, false)
    Field(stringResource(R.string.field_categories_csv), categories) { categories = it }
    Loaded(vm, Request("v2/tag/category")) { tags ->
        Chips(tags.arr().map { it.obj() }.filter { it.string("project_type") == type }.map { it.string("name") },
            csvValues(categories).toSet()) { categories = it.joinToString(", ") }
    }
    val sides = listOf("required", "optional", "unsupported", "unknown")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OptionMenu(stringResource(R.string.label_client, enumText(client)), "", sides, { client = it }, false)
        OptionMenu(stringResource(R.string.label_server, enumText(server)), "", sides, { server = it }, false)
    }
    Field(stringResource(R.string.field_license_id), license) { license = it }
    Field(stringResource(R.string.field_license_url), licenseUrl) { licenseUrl = it }
    Field(stringResource(R.string.field_issues_url), issues) { issues = it }
    Field(stringResource(R.string.field_source_url), source) { source = it }
    Field(stringResource(R.string.field_wiki_url), wiki) { wiki = it }
    Field(stringResource(R.string.field_discord_url), discord) { discord = it }
    Field(stringResource(R.string.field_donations), donations, true) { donations = it }
    if (isNew) ImageButton(stringResource(R.string.editor_choose_icon)) { _, uri, _ -> icon = uri.toString() }
    if (icon.isNotBlank()) AsyncImage(Uri.parse(icon), stringResource(R.string.editor_project_icon), Modifier.size(64.dp))
    if (!isNew) {
        OptionMenu(stringResource(R.string.field_status), status,
            listOf(status, "draft", "processing", "approved", "unlisted", "archived", "private").filter(String::isNotBlank), { status = it }, false)
        ImageButton(stringResource(R.string.change_icon)) { context, uri, extension ->
            vm.action {
                vm.repository.write("PATCH", "v2/project/$id/icon?ext=$extension", body = uriBody(context, uri))
                vm.load(Request("v2/project/$id", true), true)
            }
        }
    }
    ImageButton(stringResource(R.string.editor_insert_image)) { imageContext, uri, extension ->
        vm.action {
            val association = if (id.isBlank()) "" else "&project_id=$id"
            val raw = vm.repository.write("POST", "v3/image?ext=$extension&context=project$association",
                body = uriBody(imageContext, uri), invalidateCache = false)
            val image = vm.repository.json.parseToJsonElement(raw).obj()
            if (image.string("url").isBlank()) throw UiError(R.string.err_no_image_url)
            imageIds = imageIds + image.string("id")
            body += "\n\n![](${image.string("url")})\n"
        }
    }
    Toggle(stringResource(R.string.editor_markdown_preview), preview) { preview = it }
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
                        if (!url.startsWith("https://")) throw UiError(R.string.err_donation_https)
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
    }) { Text(stringResource(R.string.editor_save_project)) }
    if (!isNew) TextButton(onClick = { delete = true }) { Text(stringResource(R.string.delete_project), color = MaterialTheme.colorScheme.error) }
    if (delete) ConfirmDialog(stringResource(R.string.editor_delete_confirm),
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
    ImageButton(stringResource(R.string.gallery_upload)) { context, uri, ext ->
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
                    TextButton(onClick = { edit = item }) { Text(stringResource(R.string.action_edit)) }
                    TextButton(onClick = { remove = url }) { Text(stringResource(R.string.action_delete)) }
                }
            }
        }
    }
    edit?.let { item ->
        var title by remember(item) { mutableStateOf(item.string("title")) }
        var description by remember(item) { mutableStateOf(item.string("description")) }
        var order by remember(item) { mutableStateOf(item.string("ordering")) }
        var featured by remember(item) { mutableStateOf(item.string("featured") == "true") }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(stringResource(R.string.gallery_edit_image)) },
            text = { Column {
                Field(stringResource(R.string.field_title), title) { title = it }
                Field(stringResource(R.string.field_description), description) { description = it }
                Field(stringResource(R.string.field_order), order) { order = it }
                Toggle(stringResource(R.string.field_featured), featured) { featured = it }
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
            }) { Text(stringResource(R.string.action_save)) } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text(stringResource(R.string.action_cancel)) } })
    }
    remove?.let { url ->
        ConfirmDialog(stringResource(R.string.gallery_delete_confirm), close = { remove = null }, proceed = {
            vm.action {
                vm.repository.write("DELETE", "$path?url=${Uri.encode(url)}")
                reload()
                remove = null
            }
        })
    }
}
