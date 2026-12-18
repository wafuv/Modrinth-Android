package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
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
    Field(stringResource(R.string.team_invite_username), invite) { invite = it }
    OutlinedButton(enabled = invite.isNotBlank(), onClick = {
        vm.action {
            val userId = vm.repository.get("v2/user/${invite.trim()}").obj().string("id")
            vm.repository.write("POST", endpoint, buildJsonObject { put("user_id", userId) })
            invite = ""
            vm.load(request, true)
        }
    }) { Text(stringResource(R.string.team_invite)) }
    Loaded(vm, Request("v2/user", true)) { user ->
        val self = user.obj().string("id")
        Loaded(vm, request) { response ->
            response.arr().forEach { raw ->
                val member = raw.obj()
                val person = member["user"]?.obj() ?: return@forEach
                val id = person.string("id")
                val pending = member.string("accepted") == "false"
                val owner = member.string("is_owner") == "true"
                Person(person, member.string("role") + if (pending) " · " + stringResource(R.string.team_pending) else "", open)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (id == self && pending) {
                        TextButton(onClick = {
                            vm.action {
                                vm.repository.write("POST", "v3/team/$team/join")
                                vm.load(request, true)
                            }
                        }) { Text(stringResource(R.string.team_accept_invitation)) }
                    }
                    if (id != self && !owner) {
                        TextButton(onClick = { editing = member }) { Text(stringResource(R.string.team_permissions)) }
                        if (!pending) TextButton(onClick = { confirmation = "owner" to id }) {
                            Text(stringResource(R.string.team_transfer_ownership))
                        }
                    }
                    if (!owner) TextButton(onClick = { confirmation = "delete" to id }) {
                        Text(when {
                            id == self && pending -> stringResource(R.string.action_decline)
                            id == self -> stringResource(R.string.team_leave)
                            else -> stringResource(R.string.action_remove)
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
            stringResource(R.string.perm_upload_versions), stringResource(R.string.perm_delete_versions),
            stringResource(R.string.perm_edit_details), stringResource(R.string.perm_edit_description),
            stringResource(R.string.perm_manage_invitations), stringResource(R.string.perm_remove_members),
            stringResource(R.string.perm_edit_members), stringResource(R.string.delete_project),
            stringResource(R.string.perm_view_analytics), stringResource(R.string.perm_view_payouts),
        )
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(stringResource(R.string.team_edit_member)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Field(stringResource(R.string.field_role), role) { role = it }
                permissionLabels.forEachIndexed { index, label ->
                    val bit = 1L shl index
                    Toggle(label, (permissions and bit) != 0L) { checked ->
                        permissions = if (checked) permissions or bit else permissions and bit.inv()
                    }
                }
                if (organization) Field(stringResource(R.string.team_org_permissions),
                    orgPermissions) { orgPermissions = it }
                else Field(stringResource(R.string.team_payout_share), split) { split = it }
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
            }) { Text(stringResource(R.string.action_save)) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.action_cancel)) } })
    }
    confirmation?.let { (method, user) ->
        ConfirmDialog(stringResource(if (method == "owner") R.string.team_transfer_confirm
            else R.string.team_remove_confirm), close = { confirmation = null }, proceed = {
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
        TextButton(onClick = { selected = ""; vm.load(request, true) }) { Text(stringResource(R.string.org_back)) }
        if (selected == "new") OrganizationForm(vm, null, open) { selected = ""; vm.load(request, true) }
        else Loaded(vm, Request("v3/organization/$selected", true)) { raw ->
            OrganizationForm(vm, raw.obj(), open) { selected = ""; vm.load(request, true) }
        }
    } else {
        Button(onClick = { selected = "new" }) { Text(stringResource(R.string.org_new)) }
        Loaded(vm, request) { data ->
            if (data.arr().isEmpty()) Text(stringResource(R.string.org_none))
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
            listOf(stringResource(R.string.tab_details), stringResource(R.string.projects),
                stringResource(R.string.team)).forEachIndexed { index, label ->
                FilterChip(pane == index, { pane = index }, label = { Text(label) })
            }
        }
    }
    when (pane) {
        0 -> {
            Field(stringResource(R.string.field_name), name) { name = it }
            Field(stringResource(R.string.field_slug), slug) { slug = it }
            Field(stringResource(R.string.field_description), description, true) { description = it }
            if (id.isNotBlank()) ImageButton(stringResource(R.string.change_icon)) { context, uri, extension ->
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
            }) { Text(stringResource(R.string.action_save)) }
            if (id.isNotBlank()) {
                TextButton(onClick = { open("organization/$id") }) { Text(stringResource(R.string.org_public_page)) }
                TextButton(onClick = { delete = true }) { Text(stringResource(R.string.org_delete)) }
            }
        }
        1 -> {
            val request = Request("$endpoint/projects", true)
            Field(stringResource(R.string.org_project_id), addProject) { addProject = it }
            Button(enabled = addProject.isNotBlank(), onClick = {
                vm.action {
                    vm.repository.write("POST", request.path, buildJsonObject { put("project_id", addProject.trim()) })
                    addProject = ""
                    vm.load(request, true)
                }
            }) { Text(stringResource(R.string.org_add_project)) }
            Loaded(vm, request) { response ->
                response.arr().forEach { raw ->
                    val project = raw.obj()
                    Text(project.string("title"), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { open("privateProject/${project.string("id")}") }) { Text(stringResource(R.string.action_open)) }
                    TextButton(onClick = { transfer = project.string("id"); newOwner = "" }) {
                        Text(stringResource(R.string.org_remove_project))
                    }
                }
            }
            if (transfer.isNotBlank()) AlertDialog(onDismissRequest = { transfer = "" },
                title = { Text(stringResource(R.string.org_transfer_title)) },
                text = { Column {
                    Field(stringResource(R.string.org_new_owner), newOwner) { newOwner = it }
                    ActionStatus(vm)
                } },
                confirmButton = { TextButton(enabled = newOwner.isNotBlank(), onClick = {
                    vm.action {
                        val target = vm.repository.get("v2/user/${newOwner.trim()}").obj().string("id")
                        vm.repository.write("DELETE", "${request.path}/$transfer", buildJsonObject { put("new_owner", target) })
                        transfer = ""
                        vm.load(request, true)
                    }
                }) { Text(stringResource(R.string.action_confirm)) } },
                dismissButton = { TextButton(onClick = { transfer = "" }) { Text(stringResource(R.string.action_cancel)) } })
        }
        2 -> org?.string("team_id")?.takeIf(String::isNotBlank)?.let { TeamEditor(vm, it, open, true) }
    }
    if (delete) ConfirmDialog(stringResource(R.string.org_delete_confirm),
        close = { delete = false }, proceed = {
            vm.action { vm.repository.write("DELETE", endpoint); delete = false; done() }
        })
}
