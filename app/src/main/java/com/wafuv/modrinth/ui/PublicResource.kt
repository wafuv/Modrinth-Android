package com.wafuv.modrinth.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add

@Composable
fun PublicResource(vm: ResourceViewModel, kind: String, id: String, open: (String) -> Unit, link: (String) -> Unit, private: Boolean = false) {
    val request = Request(if (kind == "user") "v2/user/$id" else "v3/$kind/$id", private)
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Loaded(vm, request) { raw ->
                val item = raw.obj()
                val name = item.string("name").ifEmpty { item.string("title").ifEmpty { item.string("username") } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Avatar(item.string("avatar_url").ifEmpty { item.string("icon_url") }, name, 76)
                    Column {
                        Text(name, style = MaterialTheme.typography.headlineMedium)
                        Text(item.string("username").ifEmpty { item.string("status").ifEmpty { item.string("slug") } })
                    }
                }
                Markdown(item.string("bio").ifEmpty { item.string("description") }, link)
                if (kind == "user") {
                    Text(listOf(item.string("role"), item.string("created").shortDate()).filter(String::isNotBlank).joinToString(" · "))
                    if (item.string("badges").toLongOrNull()?.let { it > 0 } == true) Text("✦ ${item.string("badges")}")
                }
                val context = androidx.compose.ui.platform.LocalContext.current
                if (kind == "collection" && item.string("status") != "private") {
                    TextButton(onClick = { shareText(context, "https://modrinth.com/collection/$id") }) {
                        Text(tr("Share", "Поделиться"))
                    }
                }
                if (kind == "user") {
                    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
                    var report by remember { mutableStateOf(false) }
                    if (signedIn) TextButton(onClick = { report = true }) { Text(tr("Report profile", "Пожаловаться на профиль")) }
                    if (report) ReportDialog(vm, "user", item.string("id")) { report = false }
                }
                if (kind == "user" || kind == "organization") {
                    val endpoint = if (kind == "user") "v2/user/$id/projects" else "v3/organization/$id/projects"
                    Loaded(vm, Request(endpoint)) { projects ->
                        val list = projects.arr().map { it.obj() }
                        if (kind == "user") {
                            val downloads = list.sumOf { it.string("downloads").toLongOrNull() ?: 0L }
                            val followers = list.sumOf { it.string("followers").toLongOrNull() ?: 0L }
                            Text("↓ ${downloads.formatted()}   ♡ ${followers.formatted()}")
                        }
                        ProjectList(list, open)
                    }
                }
                if (kind == "user") {
                    Loaded(vm, Request("v3/user/${item.string("id")}/collections")) { collections ->
                        ResourceLinks(collections.arr().map { it.obj() }, "collection", open)
                    }
                    Loaded(vm, Request("v3/user/${item.string("id")}/organizations")) { orgs ->
                        ResourceLinks(orgs.arr().map { it.obj() }, "organization", open)
                    }
                }
                if (kind == "organization") {
                    val team = item.string("team_id").ifEmpty { item.string("team") }
                    if (team.isNotBlank()) Loaded(vm, Request("v2/team/$team/members")) { members ->
                        members.arr().forEach { member ->
                            val detail = member.obj()
                            detail["user"]?.let { Person(it.obj(), detail.string("role"), open) }
                        }
                    }
                }
                if (kind == "collection") {
                    val ids = item.strings("projects")
                    if (ids.isNotEmpty()) Loaded(vm, Request("v2/projects", query = mapOf(
                        "ids" to buildJsonArray { ids.forEach { add(it) } }.toString(),
                    ))) { projects -> ProjectList(projects.arr().map { it.obj() }, open) }
                }
            }
        }
    }
}

@Composable
fun ProjectList(projects: List<JsonObject>, open: (String) -> Unit, private: Boolean = false) {
    if (projects.isEmpty()) Text(tr("No projects yet.", "Проектов пока нет."), Modifier.padding(vertical = 8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        projects.forEach { project ->
            val route = if (private) "privateProject" else "project"
            ProjectTile(project.string("title"), project.string("description"), project.string("icon_url"),
                { open("$route/${project.string("id")}") }, tags = project.strings("loaders"),
                stats = listOf(project.string("status"), project.string("updated").shortDate()).filter(String::isNotBlank).joinToString(" · "))
        }
    }
}

@Composable
private fun ResourceLinks(items: List<JsonObject>, type: String, open: (String) -> Unit) {
    if (items.isEmpty()) return
    Text(if (type == "collection") tr("Collections", "Коллекции") else tr("Organizations", "Организации"),
        Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
    items.forEach {
        TextButton(onClick = { open("$type/${it.string("id")}") }) { Text(it.string("name").ifEmpty { it.string("title") }) }
    }
}
