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
    Field(tr("Username to invite", "Пользователь для приглашения"), invite) { invite = it }
    OutlinedButton(enabled = invite.isNotBlank(), onClick = {
        vm.action {
            val userId = vm.repository.get("v2/user/${invite.trim()}").obj().string("id")
            vm.repository.write("POST", endpoint, buildJsonObject { put("user_id", userId) })
            invite = ""
            vm.load(request, true)
        }
    }) { Text(tr("Invite", "Пригласить")) }
    Loaded(vm, Request("v2/user", true)) { user ->
        val self = user.obj().string("id")
        Loaded(vm, request) { response ->
            response.arr().forEach { raw ->
                val member = raw.obj()
                val person = member["user"]?.obj() ?: return@forEach
                val id = person.string("id")
                val pending = member.string("accepted") == "false"
                val owner = member.string("is_owner") == "true"
                Person(person, member.string("role") + if (pending) " · " + tr("Pending", "Ожидает") else "", open)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (id == self && pending) {
                        TextButton(onClick = {
                            vm.action {
                                vm.repository.write("POST", "v3/team/$team/join")
                                vm.load(request, true)
                            }
                        }) { Text(tr("Accept invitation", "Принять приглашение")) }
                    }
                    if (id != self && !owner) {
                        TextButton(onClick = { editing = member }) { Text(tr("Permissions", "Права")) }
                        if (!pending) TextButton(onClick = { confirmation = "owner" to id }) {
                            Text(tr("Transfer ownership", "Передать владение"))
                        }
                    }
                    if (!owner) TextButton(onClick = { confirmation = "delete" to id }) {
                        Text(when {
                            id == self && pending -> tr("Decline", "Отклонить")
                            id == self -> tr("Leave", "Выйти")
                            else -> tr("Remove", "Удалить")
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
            tr("Upload versions", "Загружать версии"), tr("Delete versions", "Удалять версии"),
            tr("Edit details", "Менять детали"), tr("Edit description", "Менять описание"),
            tr("Manage invitations", "Управлять приглашениями"), tr("Remove members", "Удалять участников"),
            tr("Edit members", "Менять права"), tr("Delete project", "Удалять проект"),
            tr("View analytics", "Смотреть аналитику"), tr("View payouts", "Смотреть выплаты"),
        )
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(tr("Edit member", "Изменить участника")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Field(tr("Role", "Роль"), role) { role = it }
                permissionLabels.forEachIndexed { index, label ->
                    val bit = 1L shl index
                    Toggle(label, (permissions and bit) != 0L) { checked ->
                        permissions = if (checked) permissions or bit else permissions and bit.inv()
                    }
                }
                if (organization) Field(tr("Organization permissions (bitmask)", "Права организации (битовая маска)"),
                    orgPermissions) { orgPermissions = it }
                else Field(tr("Payout share", "Доля дохода"), split) { split = it }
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
            }) { Text(tr("Save", "Сохранить")) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(tr("Cancel", "Отмена")) } })
    }
    confirmation?.let { (method, user) ->
        ConfirmDialog(if (method == "owner") tr("Transfer team ownership?", "Передать владение командой?")
            else tr("Remove this membership?", "Удалить участие в команде?"), close = { confirmation = null }, proceed = {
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
        TextButton(onClick = { selected = ""; vm.load(request, true) }) { Text(tr("Back to organizations", "К списку организаций")) }
        if (selected == "new") OrganizationForm(vm, null, open) { selected = ""; vm.load(request, true) }
        else Loaded(vm, Request("v3/organization/$selected", true)) { raw ->
            OrganizationForm(vm, raw.obj(), open) { selected = ""; vm.load(request, true) }
        }
    } else {
        Button(onClick = { selected = "new" }) { Text(tr("New organization", "Новая организация")) }
        Loaded(vm, request) { data ->
            if (data.arr().isEmpty()) Text(tr("No organizations.", "Организаций пока нет."))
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
            listOf(tr("Details", "Описание"), tr("Projects", "Проекты"), tr("Team", "Команда")).forEachIndexed { index, label ->
                FilterChip(pane == index, { pane = index }, label = { Text(label) })
            }
        }
    }
    when (pane) {
        0 -> {
            Field(tr("Name", "Название"), name) { name = it }
            Field("Slug", slug) { slug = it }
            Field(tr("Description", "Описание"), description, true) { description = it }
            if (id.isNotBlank()) ImageButton(tr("Change icon", "Изменить иконку")) { context, uri, extension ->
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
            }) { Text(tr("Save", "Сохранить")) }
            if (id.isNotBlank()) {
                TextButton(onClick = { open("organization/$id") }) { Text(tr("Public page", "Публичная страница")) }
                TextButton(onClick = { delete = true }) { Text(tr("Delete organization", "Удалить организацию")) }
            }
        }
        1 -> {
            val request = Request("$endpoint/projects", true)
            Field(tr("Project ID or slug", "ID или slug проекта"), addProject) { addProject = it }
            Button(enabled = addProject.isNotBlank(), onClick = {
                vm.action {
                    vm.repository.write("POST", request.path, buildJsonObject { put("project_id", addProject.trim()) })
                    addProject = ""
                    vm.load(request, true)
                }
            }) { Text(tr("Add project", "Добавить проект")) }
            Loaded(vm, request) { response ->
                response.arr().forEach { raw ->
                    val project = raw.obj()
                    Text(project.string("title"), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { open("privateProject/${project.string("id")}") }) { Text(tr("Open", "Открыть")) }
                    TextButton(onClick = { transfer = project.string("id"); newOwner = "" }) {
                        Text(tr("Remove from organization", "Вывести из организации"))
                    }
                }
            }
            if (transfer.isNotBlank()) AlertDialog(onDismissRequest = { transfer = "" },
                title = { Text(tr("Transfer project to a member", "Передать проект участнику")) },
                text = { Column {
                    Field(tr("New owner's username", "Имя нового владельца"), newOwner) { newOwner = it }
                    ActionStatus(vm)
                } },
                confirmButton = { TextButton(enabled = newOwner.isNotBlank(), onClick = {
                    vm.action {
                        val target = vm.repository.get("v2/user/${newOwner.trim()}").obj().string("id")
                        vm.repository.write("DELETE", "${request.path}/$transfer", buildJsonObject { put("new_owner", target) })
                        transfer = ""
                        vm.load(request, true)
                    }
                }) { Text(tr("Confirm", "Подтвердить")) } },
                dismissButton = { TextButton(onClick = { transfer = "" }) { Text(tr("Cancel", "Отмена")) } })
        }
        2 -> org?.string("team_id")?.takeIf(String::isNotBlank)?.let { TeamEditor(vm, it, open, true) }
    }
    if (delete) ConfirmDialog(tr("Permanently delete this organization?", "Удалить организацию без возможности восстановления?"),
        close = { delete = false }, proceed = {
            vm.action { vm.repository.write("DELETE", endpoint); delete = false; done() }
        })
}
