package com.wafuv.modrinth.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*

@Composable
fun TeamEditor(vm: ResourceViewModel, team: String, open: (String) -> Unit, organization: Boolean = false) {
    val endpoint = "v3/team/$team/members"
    val request = Request(endpoint, true)
    var invite by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<JsonObject?>(null) }
    var confirmation by remember { mutableStateOf<Pair<String, String>?>(null) }
    Field("Username to invite", invite) { invite = it }
    OutlinedButton(enabled = invite.isNotBlank(), onClick = {
        vm.action {
            val userId = vm.repository.get("v2/user/${invite.trim()}").obj().string("id")
            vm.repository.write("POST", endpoint, buildJsonObject { put("user_id", userId) })
            invite = ""
            vm.load(request, true)
        }
    }) { Text("Invite") }
    Loaded(vm, Request("v2/user", true)) { user ->
        val self = user.obj().string("id")
        Loaded(vm, request) { response ->
            response.arr().forEach { raw ->
                val member = raw.obj()
                val person = member["user"]?.obj() ?: return@forEach
                val id = person.string("id")
                val pending = member.string("accepted") == "false"
                val owner = member.string("is_owner") == "true"
                Person(person, member.string("role") + if (pending) " · " + "Pending" else "", open)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (id == self && pending) {
                        TextButton(onClick = {
                            vm.action {
                                vm.repository.write("POST", "v3/team/$team/join")
                                vm.load(request, true)
                            }
                        }) { Text("Accept invitation") }
                    }
                    if (id != self && !owner) {
                        TextButton(onClick = { editing = member }) { Text("Permissions") }
                        if (!pending) TextButton(onClick = { confirmation = "owner" to id }) {
                            Text("Transfer ownership")
                        }
                    }
                    if (!owner) TextButton(onClick = { confirmation = "delete" to id }) {
                        Text(when {
                            id == self && pending -> "Decline"
                            id == self -> "Leave"
                            else -> "Remove"
                        })
                    }
                }
            }
        }
    }
    editing?.let { member ->
        val user = member["user"]?.obj()?.string("id").orEmpty()
        var role by remember(member) { mutableStateOf(member.string("role")) }
        var permissions by remember(member) { mutableLongStateOf(member.string("permissions").toLongOrNull() ?: 0L) }
        var orgPermissions by remember(member) { mutableStateOf(member.string("organization_permissions")) }
        var split by remember(member) { mutableStateOf(member.string("payouts_split")) }
        val permissionLabels = listOf(
            "Upload versions", "Delete versions",
            "Edit details", "Edit description",
            "Manage invitations", "Remove members",
            "Edit members", "Delete project",
            "View analytics", "View payouts",
        )
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Edit member") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Field("Role", role) { role = it }
                permissionLabels.forEachIndexed { index, label ->
                    val bit = 1L shl index
                    Toggle(label, (permissions and bit) != 0L) { checked ->
                        permissions = if (checked) permissions or bit else permissions and bit.inv()
                    }
                }
                if (organization) Field("Organization permissions (bitmask)",
                    orgPermissions) { orgPermissions = it }
                else Field("Payout share", split) { split = it }
                ActionStatus(vm)
            } },
            confirmButton = { TextButton(onClick = {
                vm.action {
                    vm.repository.write("PATCH", "$endpoint/$user", buildJsonObject {
                        put("role", role.trim())
                        put("permissions", permissions)
                        if (organization) orgPermissions.toLongOrNull()?.let { put("organization_permissions", it) }
                        else split.toDoubleOrNull()?.let { put("payouts_split", it) }
                    })
                    vm.load(request, true)
                    editing = null
                }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } })
    }
    confirmation?.let { (method, user) ->
        ConfirmDialog(if (method == "owner") "Transfer team ownership?"
            else "Remove this membership?", close = { confirmation = null }, proceed = {
            vm.action {
                if (method == "owner") vm.repository.write("PATCH", "v3/team/$team/owner", buildJsonObject { put("user_id", user) })
                else vm.repository.write("DELETE", "$endpoint/$user")
                confirmation = null
                vm.load(request, true)
            }
        })
    }
}

@Composable
fun Organizations(vm: ResourceViewModel, user: String, open: (String) -> Unit) {
    val request = Request("v3/user/$user/organizations", true)
    var selected by rememberSaveable { mutableStateOf("") }
    if (selected.isNotEmpty()) {
        TextButton(onClick = { selected = ""; vm.load(request, true) }) { Text("Back to organizations") }
        if (selected == "new") OrganizationForm(vm, null, open) { selected = ""; vm.load(request, true) }
        else Loaded(vm, Request("v3/organization/$selected", true)) { raw ->
            OrganizationForm(vm, raw.obj(), open) { selected = ""; vm.load(request, true) }
        }
    } else {
        Button(onClick = { selected = "new" }) { Text("New organization") }
        Loaded(vm, request) { data ->
            if (data.arr().isEmpty()) Text("No organizations.")
            data.arr().forEach { raw ->
                val org = raw.obj()
                ProjectTile(org.string("name"), org.string("description"), org.string("icon_url"), {
                    selected = org.string("id")
                })
            }
        }
    }
}

@Composable
private fun OrganizationForm(vm: ResourceViewModel, org: JsonObject?, open: (String) -> Unit, done: () -> Unit) {
    val id = org?.string("id").orEmpty()
    val endpoint = if (id.isBlank()) "v3/organization" else "v3/organization/$id"
    var name by rememberSaveable(id) { mutableStateOf(org?.string("name").orEmpty()) }
    var slug by rememberSaveable(id) { mutableStateOf(org?.string("slug").orEmpty()) }
    var description by rememberSaveable(id) { mutableStateOf(org?.string("description").orEmpty()) }
    var addProject by rememberSaveable(id) { mutableStateOf("") }
    var transfer by remember { mutableStateOf("") }
    var newOwner by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf(false) }
    var pane by rememberSaveable(id) { mutableIntStateOf(0) }
    if (id.isNotBlank()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Details", "Projects", "Team").forEachIndexed { index, label ->
                FilterChip(pane == index, { pane = index }, label = { Text(label) })
            }
        }
    }
    when (pane) {
        0 -> {
            Field("Name", name) { name = it }
            Field("Slug", slug) { slug = it }
            Field("Description", description, true) { description = it }
            if (id.isNotBlank()) ImageButton("Change icon") { context, uri, extension ->
                vm.action {
                    vm.repository.write("PATCH", "$endpoint/icon?ext=$extension", body = uriBody(context, uri))
                    vm.load(Request(endpoint, true), true)
                }
            }
            Button(enabled = name.length >= 3 && slug.length >= 3 && description.length >= 3, onClick = {
                vm.action {
                    vm.repository.write(if (id.isBlank()) "POST" else "PATCH", endpoint, buildJsonObject {
                        put("name", name.trim()); put("slug", slug.trim()); put("description", description)
                    })
                    done()
                }
            }) { Text("Save") }
            if (id.isNotBlank()) {
                TextButton(onClick = { open("organization/$id") }) { Text("Public page") }
                TextButton(onClick = { delete = true }) { Text("Delete organization") }
            }
        }
        1 -> {
            val request = Request("$endpoint/projects", true)
            Field("Project ID or slug", addProject) { addProject = it }
            Button(enabled = addProject.isNotBlank(), onClick = {
                vm.action {
                    vm.repository.write("POST", request.path, buildJsonObject { put("project_id", addProject.trim()) })
                    addProject = ""
                    vm.load(request, true)
                }
            }) { Text("Add project") }
            Loaded(vm, request) { response ->
                response.arr().forEach { raw ->
                    val project = raw.obj()
                    Text(project.string("title"), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { open("privateProject/${project.string("id")}") }) { Text("Open") }
                    TextButton(onClick = { transfer = project.string("id"); newOwner = "" }) {
                        Text("Remove from organization")
                    }
                }
            }
            if (transfer.isNotBlank()) AlertDialog(onDismissRequest = { transfer = "" },
                title = { Text("Transfer project to a member") },
                text = { Column {
                    Field("New owner's username", newOwner) { newOwner = it }
                    ActionStatus(vm)
                } },
                confirmButton = { TextButton(enabled = newOwner.isNotBlank(), onClick = {
                    vm.action {
                        val target = vm.repository.get("v2/user/${newOwner.trim()}").obj().string("id")
                        vm.repository.write("DELETE", "${request.path}/$transfer", buildJsonObject { put("new_owner", target) })
                        transfer = ""
                        vm.load(request, true)
                    }
                }) { Text("Confirm") } },
                dismissButton = { TextButton(onClick = { transfer = "" }) { Text("Cancel") } })
        }
        2 -> org?.string("team_id")?.takeIf(String::isNotBlank)?.let { TeamEditor(vm, it, open, true) }
    }
    if (delete) ConfirmDialog("Permanently delete this organization?",
        close = { delete = false }, proceed = {
            vm.action { vm.repository.write("DELETE", endpoint); delete = false; done() }
        })
}
