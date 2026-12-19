package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray

@Composable
fun PublicResource(
    vm: ResourceViewModel,
    kind: String,
    id: String,
    open: (String) -> Unit,
    link: (String) -> Unit,
    private: Boolean = false,
) {
    val request = Request(if (kind == "user") "v2/user/$id" else "v3/$kind/$id", private)
    val profile = when (val state = remoteState(vm, request)) {
        Remote.Loading -> {
            Loading()
            return
        }
        is Remote.Error -> {
            Failure(state.error) { vm.load(request, true) }
            return
        }
        is Remote.Data -> state.value.obj()
    }

    val projectRequest = remember(profile, kind, id) {
        when (kind) {
            "user" -> Request("v2/user/$id/projects")
            "organization" -> Request("v3/organization/$id/projects")
            "collection" -> {
                val ids = profile.strings("projects")
                if (ids.isEmpty()) null else Request("v2/projects", query = mapOf(
                    "ids" to buildJsonArray { ids.forEach { add(it) } }.toString(),
                ))
            }
            else -> null
        }
    }
    val projectState = if (projectRequest != null) remoteState(vm, projectRequest) else null
    val projectData = (projectState as? Remote.Data)?.value
    val projects = remember(projectData) { projectData?.arr().orEmpty().map { it.obj() } }
    val projectStats = remember(projects) {
        val downloads = projects.sumOf { it.string("downloads").toLongOrNull() ?: 0L }
        val followers = projects.sumOf { it.string("followers").toLongOrNull() ?: 0L }
        downloads to followers
    }

    val context = LocalContext.current
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    var report by remember { mutableStateOf(false) }
    val name = profile.string("name").ifEmpty { profile.string("title").ifEmpty { profile.string("username") } }

    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "resource-profile", contentType = "resource-profile") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Avatar(profile.string("avatar_url").ifEmpty { profile.string("icon_url") }, name, 76)
                    Column {
                        Text(name, style = MaterialTheme.typography.headlineMedium)
                        Text(profile.string("username").ifEmpty { profile.string("status").ifEmpty { profile.string("slug") } })
                    }
                }
                Markdown(profile.string("bio").ifEmpty { profile.string("description") }, link)
                if (kind == "user") {
                    Text(listOf(profile.string("role"), profile.string("created").shortDate()).filter(String::isNotBlank).joinToString(" · "))
                    profile.string("badges").toLongOrNull()?.takeIf { it > 0 }?.let { badges ->
                        StatValue(R.drawable.ic_star, R.string.stats_badges, badges)
                    }
                    if (signedIn) TextButton(onClick = { report = true }) { Text(stringResource(R.string.report_profile)) }
                }
                if (kind == "collection" && profile.string("status") != "private") {
                    TextButton(onClick = { shareText(context, "https://modrinth.com/collection/$id") }) { Text(stringResource(R.string.action_share)) }
                }
            }
        }
        when (projectState) {
            Remote.Loading -> item(key = "projects-loading") { Loading() }
            is Remote.Error -> item(key = "projects-error") {
                Failure(projectState.error) { projectRequest?.let { vm.load(it, true) } }
            }
            is Remote.Data -> {
                if (kind == "user") item(key = "project-stats") { ProjectStatistics(projectStats.first, projectStats.second) }
                if (projects.isEmpty()) item(key = "projects-empty") { Text(stringResource(R.string.no_projects)) }
                items(projects, key = { "project/${it.string("id")}" }, contentType = { "project" }) {
                    ProjectListTile(it, open)
                }
            }
            null -> Unit
        }
        if (kind == "user") item(key = "resource-links", contentType = "resource-links") {
            Column {
                val userId = profile.string("id")
                Loaded(vm, Request("v3/user/$userId/collections")) { collections ->
                    ResourceLinks(collections.arr().map { it.obj() }, "collection", open)
                }
                Loaded(vm, Request("v3/user/$userId/organizations")) { organizations ->
                    ResourceLinks(organizations.arr().map { it.obj() }, "organization", open)
                }
            }
        }
        if (kind == "organization") {
            val team = profile.string("team_id").ifEmpty { profile.string("team") }
            if (team.isNotBlank()) item(key = "team-members", contentType = "team-members") {
                Loaded(vm, Request("v2/team/$team/members")) { members ->
                    Column {
                        members.arr().forEach { member ->
                            val detail = member.obj()
                            detail["user"]?.let { Person(it.obj(), detail.string("role"), open) }
                        }
                    }
                }
            }
        }
    }
    if (report) ReportDialog(vm, "user", profile.string("id")) { report = false }
}

@Composable
fun ProjectList(projects: List<JsonObject>, open: (String) -> Unit, private: Boolean = false) {
    if (projects.isEmpty()) Text(stringResource(R.string.no_projects), Modifier.padding(vertical = 8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        projects.forEach { ProjectListTile(it, open, private) }
    }
}

@Composable
private fun ProjectListTile(project: JsonObject, open: (String) -> Unit, private: Boolean = false) {
    val route = if (private) "privateProject" else "project"
    val tags = remember(project) { project.strings("loaders") }
    val stats = remember(project) {
        listOf(project.string("status"), project.string("updated").shortDate())
            .filter(String::isNotBlank).joinToString(" · ")
    }
    ProjectTile(
        project.string("title"),
        project.string("description"),
        project.string("icon_url"),
        { open("$route/${project.string("id")}") },
        tags = tags,
    ) { if (stats.isNotBlank()) Text(stats) }
}

@Composable
private fun ResourceLinks(items: List<JsonObject>, type: String, open: (String) -> Unit) {
    if (items.isEmpty()) return
    Text(stringResource(if (type == "collection") R.string.account_collections else R.string.organizations),
        Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
    items.forEach {
        TextButton(onClick = { open("$type/${it.string("id")}") }) { Text(it.string("name").ifEmpty { it.string("title") }) }
    }
}
