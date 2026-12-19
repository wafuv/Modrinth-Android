package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.UiError
import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wafuv.modrinth.work.NotificationSync
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source

private val accountRequest = Request("v2/user", true)

@Composable
fun AccountScreen(vm: ResourceViewModel, open: (String) -> Unit, link: (String) -> Unit) {
    val context = LocalContext.current
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    val busy by vm.actionBusy.collectAsStateWithLifecycle()
    var pane by rememberSaveable { mutableIntStateOf(0) }
    var token by remember { mutableStateOf("") }
    ScreenColumn {
        Text(stringResource(R.string.nav_account), style = MaterialTheme.typography.headlineLarge)
        if (!signedIn) {
            Text(stringResource(R.string.account_sign_in_prompt))
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.account_token)) }, visualTransformation = PasswordVisualTransformation())
            Button(enabled = token.isNotBlank() && !busy, onClick = {
                val candidate = token.trim()
                vm.action {
                    vm.repository.get("v2/user", suppliedToken = candidate)
                    vm.vault.set(candidate)
                    token = ""
                    vm.load(accountRequest, true)
                    NotificationSync.schedule(context, vm.settings.observe("sync", "off").first(), vm.settings.observe("wifi").first() == "true")
                }
            }) { Text(stringResource(R.string.account_sign_in)) }
            TextButton(onClick = { link("https://modrinth.com/settings/pats") }) { Text(stringResource(R.string.account_create_token)) }
            TextButton(onClick = { link("https://modrinth.com/auth/sign-in") }) { Text(stringResource(R.string.account_register)) }
        } else Loaded(vm, accountRequest) { data ->
            val user = data.obj()
            val id = user.string("id")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(user.string("avatar_url"), user.string("username"), 65)
                Column(Modifier.weight(1f)) {
                    Text(user.string("name").ifEmpty { user.string("username") }, style = MaterialTheme.typography.titleLarge)
                    Text("@${user.string("username")}")
                }
                TextButton(onClick = {
                    vm.action {
                        vm.vault.set(null)
                        vm.clearPrivateState()
                        NotificationSync.schedule(context, "off", false)
                        pane = 0
                    }
                }) { Text(stringResource(R.string.account_sign_out)) }
            }
            Button(onClick = { open("dashboard") }) { Text(stringResource(R.string.account_creator_dashboard)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(stringResource(R.string.account_following), stringResource(R.string.account_collections),
                    stringResource(R.string.account_notifications),
                    stringResource(R.string.account_profile)).forEachIndexed { index, label ->
                    FilterChip(pane == index, { pane = index }, label = { Text(label) })
                }
            }
            when (pane) {
                0 -> Loaded(vm, Request("v2/user/$id/follows", true)) { projects ->
                    ProjectList(projects.arr().map { it.obj() }.sortedByDescending { it.string("updated") }, open)
                }
                1 -> CollectionList(vm, id, open)
                2 -> Inbox(vm, id, open, link)
                3 -> EditProfile(vm, user, open, link)
            }
        }
        ActionStatus(vm)
    }
}

@Composable
private fun EditProfile(vm: ResourceViewModel, user: JsonObject, open: (String) -> Unit, link: (String) -> Unit) {
    val id = user.string("id")
    var username by rememberSaveable(user) { mutableStateOf(user.string("username")) }
    var name by rememberSaveable(user) { mutableStateOf(user.string("name")) }
    var bio by rememberSaveable(user) { mutableStateOf(user.string("bio")) }
    ImageButton(stringResource(R.string.profile_change_avatar)) { context, uri, extension ->
        vm.action {
            vm.repository.write("PATCH", "v2/user/$id/icon?ext=$extension", body = uriBody(context, uri))
            vm.load(accountRequest, true)
        }
    }
    Field(stringResource(R.string.profile_username), username) { username = it }
    Field(stringResource(R.string.profile_display_name), name) { name = it }
    Field(stringResource(R.string.profile_bio), bio, multiline = true) { bio = it }
    if (user.string("email").isNotBlank()) Text(user.string("email"))
    Button(enabled = username.isNotBlank(), onClick = {
        vm.action {
            vm.repository.write("PATCH", "v2/user/$id", buildJsonObject {
                put("username", username.trim())
                put("name", name.trim().takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
                put("bio", bio.trim().takeIf(String::isNotBlank)?.let(::JsonPrimitive) ?: JsonNull)
            })
            vm.load(accountRequest, true)
        }
    }) { Text(stringResource(R.string.profile_save)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { open("user/$id") }) { Text(stringResource(R.string.profile_public)) }
        TextButton(onClick = { link("https://modrinth.com/settings/account") }) {
            Text(stringResource(R.string.profile_account_settings))
        }
        TextButton(onClick = { link("https://modrinth.com/settings/pats") }) { Text(stringResource(R.string.profile_manage_tokens)) }
        TextButton(onClick = { link("https://modrinth.com/settings") }) {
            Text(stringResource(R.string.profile_sessions))
        }
        TextButton(onClick = { link("https://modrinth.com/plus") }) { Text("Modrinth+") }
        TextButton(onClick = { link("https://modrinth.com/hosting") }) { Text("Modrinth Hosting") }
    }
}

@Composable
fun FollowProjectMenuItem(vm: ResourceViewModel, id: String, close: () -> Unit) {
    Loaded(vm, accountRequest) { user ->
        val request = Request("v2/user/${user.obj().string("id")}/follows", true)
        Loaded(vm, request) { list ->
            val following = list.arr().any { it.obj().string("id") == id }
            val busy by vm.actionBusy.collectAsStateWithLifecycle()
            DropdownMenuItem(
                text = { Text(stringResource(if (following) R.string.project_unfollow else R.string.project_follow)) },
                enabled = !busy,
                onClick = {
                    close()
                    vm.action {
                        vm.repository.write(if (following) "DELETE" else "POST", "v2/project/$id/follow")
                        vm.load(request, true)
                    }
                },
            )
        }
    }
}

@Composable
private fun Inbox(vm: ResourceViewModel, id: String, open: (String) -> Unit, link: (String) -> Unit) {
    val request = Request("v2/user/$id/notifications", true)
    var type by rememberSaveable { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    if (Build.VERSION.SDK_INT >= 33) TextButton(onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
        Text(stringResource(R.string.inbox_allow_notifications))
    }
    TextButton(onClick = { vm.load(request, true) }) { Text(stringResource(R.string.inbox_refresh)) }
    Loaded(vm, request) { response ->
        val notifications = response.arr().map { it.obj() }
        OptionMenu(stringResource(R.string.inbox_type), type,
            notifications.map { it.string("type") }.filter(String::isNotBlank).distinct()) { type = it }
        if (notifications.isEmpty()) Text(stringResource(R.string.inbox_empty))
        notifications.filter { type.isBlank() || type == it.string("type") }.forEach { item ->
            val itemId = item.string("id")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Markdown(item.string("title"), link)
                    Markdown(item.string("text"), link)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (item.string("type") == "team_invite") {
                            item.list("actions").forEach { raw ->
                                val action = raw.obj()
                                val calls = action.strings("action_route")
                                val method = calls.getOrNull(0)?.uppercase().orEmpty()
                                val path = calls.getOrNull(1).orEmpty().trimStart('/').removePrefix("v2/").removePrefix("v3/")
                                val accept = method == "POST" && path.matches(Regex("team/[A-Za-z0-9]+/join"))
                                val reject = method == "DELETE" && path.matches(Regex("team/[A-Za-z0-9]+/members/$id"))
                                if (accept || reject) TextButton(onClick = {
                                    vm.action {
                                        vm.repository.write(method, "v2/$path")
                                        if (item.string("read") != "true") {
                                            vm.repository.write("PATCH", "v2/notification/$itemId", buildJsonObject {})
                                        }
                                        vm.load(request, true)
                                    }
                                }) { Text(stringResource(if (accept) R.string.action_accept else R.string.action_decline)) }
                            }
                        }
                        val target = item.string("link")
                        if (target.isNotBlank()) TextButton(onClick = {
                            link(if (target.startsWith("https://")) target else "https://modrinth.com/" + target.trimStart('/'))
                        }) { Text(stringResource(R.string.action_open)) }
                        if (item.string("read") != "true") TextButton(onClick = {
                            vm.action {
                                vm.repository.write("PATCH", "v2/notification/$itemId", buildJsonObject {})
                                vm.load(request, true)
                            }
                        }) { Text(stringResource(R.string.inbox_mark_read)) }
                        TextButton(onClick = {
                            vm.action {
                                vm.repository.write("DELETE", "v2/notification/$itemId")
                                vm.load(request, true)
                            }
                        }) { Text(stringResource(R.string.action_delete)) }
                    }
                }
            }
        }
    }
}

@Composable
fun Field(label: String, value: String, multiline: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = !multiline, minLines = if (multiline) 4 else 1)
}

fun csvValues(text: String): List<String> = text.split(',').map(String::trim).filter(String::isNotBlank).distinct()

@Composable
fun ImageButton(label: String, picked: (Context, Uri, String) -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val extension = when (context.contentResolver.getType(uri)) {
                "image/jpeg" -> "jpeg"
                "image/webp" -> "webp"
                "image/gif" -> "gif"
                else -> "png"
            }
            picked(context, uri, extension)
        }
    }
    OutlinedButton(onClick = { picker.launch("image/*") }) { Text(label) }
}

fun uriBody(context: Context, uri: Uri): RequestBody = object : RequestBody() {
    override fun contentType() = (context.contentResolver.getType(uri) ?: "application/octet-stream").toMediaType()
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) {
        val stream = context.contentResolver.openInputStream(uri) ?: throw UiError(R.string.err_read_file)
        stream.source().use { sink.writeAll(it) }
    }
}
