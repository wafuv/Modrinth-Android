package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.wafuv.modrinth.R
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*

@Composable
fun CollectionList(vm: ResourceViewModel, user: String, open: (String) -> Unit) {
    val context = LocalContext.current
    val request = Request("v3/user/$user/collections", true)
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var removing by remember { mutableStateOf<String?>(null) }
    Button(onClick = { editing = buildJsonObject {} }) { Text(stringResource(R.string.collection_new)) }
    Loaded(vm, request) { response ->
        if (response.arr().isEmpty()) Text(stringResource(R.string.collection_none))
        response.arr().forEach { entry ->
            val item = entry.obj()
            val id = item.string("id")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.string("name"), style = MaterialTheme.typography.titleMedium)
                    Text(item.string("description"))
                    val count = item.strings("projects").size
                    Text(enumText(item.string("status")) + " · " +
                        pluralStringResource(R.plurals.collection_projects_count, count, count))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { open("privateCollection/$id") }) { Text(stringResource(R.string.action_open)) }
                        TextButton(onClick = { editing = item }) { Text(stringResource(R.string.action_edit)) }
                        if (item.string("status") != "private") TextButton(onClick = {
                            shareText(context, "https://modrinth.com/collection/$id")
                        }) { Text(stringResource(R.string.action_share)) }
                        TextButton(onClick = { removing = id }) { Text(stringResource(R.string.action_delete)) }
                    }
                }
            }
        }
    }
    editing?.let { item ->
        CollectionEditor(vm, item, close = { editing = null }, reload = { vm.load(request, true) })
    }
    removing?.let { id ->
        ConfirmDialog(stringResource(R.string.collection_delete_confirm), close = { removing = null }, proceed = {
            vm.action {
                vm.repository.write("DELETE", "v3/collection/$id")
                removing = null
                vm.load(request, true)
            }
        })
    }
}

@Composable
private fun CollectionEditor(vm: ResourceViewModel, item: JsonObject, close: () -> Unit, reload: () -> Unit) {
    val id = item.string("id")
    var createdId by rememberSaveable(id) { mutableStateOf(id) }
    var name by rememberSaveable(id) { mutableStateOf(item.string("name")) }
    var description by rememberSaveable(id) { mutableStateOf(item.string("description")) }
    var projects by rememberSaveable(id) { mutableStateOf(item.strings("projects").joinToString(", ")) }
    var status by rememberSaveable(id) { mutableStateOf(item.string("status").ifEmpty { "private" }) }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.collection_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Field(stringResource(R.string.field_name), name) { name = it }
            Field(stringResource(R.string.field_description), description) { description = it }
            Field(stringResource(R.string.collection_project_ids), projects) { projects = it }
            OptionMenu(stringResource(R.string.collection_visibility), status, listOf("private", "unlisted", "listed"), { status = it }, allowClear = false)
            if (createdId.isNotBlank()) ImageButton(stringResource(R.string.change_icon)) { context, uri, extension ->
                vm.action { vm.repository.write("PATCH", "v3/collection/$createdId/icon?ext=$extension", body = uriBody(context, uri)); reload() }
            }
            ActionStatus(vm)
        } },
        confirmButton = { TextButton(enabled = name.trim().length >= 3, onClick = {
            vm.action {
                val projectIds = csvValues(projects).map { vm.repository.get("v2/project/$it").obj().string("id") }
                if (createdId.isBlank()) {
                    val result = vm.repository.write("POST", "v3/collection", buildJsonObject {
                        put("name", name.trim())
                        if (description.isNotBlank()) put("description", description)
                        putJsonArray("projects") { projectIds.forEach { add(it) } }
                    })
                    createdId = vm.repository.json.parseToJsonElement(result).obj().string("id")
                }
                vm.repository.write("PATCH", "v3/collection/$createdId", buildJsonObject {
                    put("name", name.trim())
                    put("description", description.takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
                    put("status", status)
                    putJsonArray("new_projects") { projectIds.forEach { add(it) } }
                })
                reload()
                close()
            }
        }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_close)) } })
}

@Composable
fun AddToCollection(vm: ResourceViewModel, project: String, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.project_add_to_collection)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Loaded(vm, Request("v2/user", true)) { current ->
                val request = Request("v3/user/${current.obj().string("id")}/collections", true)
                Loaded(vm, request) { response ->
                    if (response.arr().isEmpty()) Text(stringResource(R.string.collection_create_hint))
                    response.arr().forEach { entry ->
                        val item = entry.obj()
                        val id = item.string("id")
                        val hasProject = project in item.strings("projects")
                        TextButton(onClick = {
                            vm.action {
                                val fresh = vm.repository.get("v3/collection/$id", authenticated = true).obj().strings("projects")
                                val changed = if (hasProject) fresh - project else (fresh + project).distinct()
                                vm.repository.write("PATCH", "v3/collection/$id", buildJsonObject {
                                    putJsonArray("new_projects") { changed.forEach { add(it) } }
                                })
                                vm.load(request, true)
                            }
                        }) {
                            AppIcon(if (hasProject) R.drawable.ic_check else R.drawable.ic_add, Modifier.size(18.dp),
                                description = stringResource(if (hasProject) R.string.action_remove else R.string.project_add_to_collection))
                            Spacer(Modifier.width(6.dp))
                            Text(item.string("name"))
                        }
                    }
                }
            }
            ActionStatus(vm)
        } },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_done)) } })
}
