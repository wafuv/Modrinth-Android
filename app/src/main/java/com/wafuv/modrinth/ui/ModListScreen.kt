package com.wafuv.modrinth.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.MAX_MOD_LIST_ITEMS
import com.wafuv.modrinth.data.ModListItem
import com.wafuv.modrinth.data.UiError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ModListScreen(vm: ResourceViewModel) {
    val context = LocalContext.current
    val busy by vm.actionBusy.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle(emptyList())
    val preview by vm.modListPreview.collectAsStateWithLifecycle()
    val link by vm.modListLink.collectAsStateWithLifecycle()
    val imported by vm.modListImported.collectAsStateWithLifecycle()
    var versions by remember { mutableStateOf(emptyList<ModListItem>()) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var expiration by rememberSaveable { mutableStateOf("1w") }
    var limit by rememberSaveable { mutableStateOf("") }
    var inputLink by rememberSaveable { mutableStateOf("") }
    var excluded by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var fileContent by rememberSaveable { mutableStateOf<String?>(null) }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content = fileContent
        fileContent = null
        if (uri != null && content != null) vm.action {
            withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openOutputStream(uri) ?: throw UiError(R.string.err_export)
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
            }
        }
    }

    LaunchedEffect(importing) {
        if (!importing) vm.action {
            versions = vm.transfers.filesForModList().mapNotNull { file ->
                file.modListOrigin?.let { ModListItem(it.projectId, it.label, it.versionId, file.filename) }
            }
        }
    }
    val sources = remember(bookmarks, versions) {
        (bookmarks.map { ModListItem(it.id, it.title) } + versions).distinctBy(ModListItem::selectionKey)
    }
    val excludedKeys = remember(excluded) { excluded.toSet() }
    val selected = remember(sources, excludedKeys) { sources.filterNot { it.selectionKey() in excludedKeys } }
    val maxViews = limit.toIntOrNull()?.takeIf { it in 1..1000 }
    val validLimit = limit.isBlank() || maxViews != null

    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(stringResource(R.string.mod_list_title), style = MaterialTheme.typography.headlineLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!importing, { importing = false }, enabled = !busy, label = { Text(stringResource(R.string.mod_list_export)) })
                FilterChip(importing, { importing = true }, enabled = !busy, label = { Text(stringResource(R.string.mod_list_import)) })
            }
            ActionStatus(vm)
        }
        if (importing) {
            item {
                OutlinedTextField(inputLink, {
                    inputLink = it
                    vm.modListPreview.value = null
                    vm.modListImported.value = false
                }, Modifier.fillMaxWidth(),
                    enabled = !busy, singleLine = true, label = { Text(stringResource(R.string.mod_list_paste_link)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Button(onClick = { vm.action {
                    vm.modListImported.value = false
                    vm.modListPreview.value = null
                    vm.modListPreview.value = vm.modLists.preview(inputLink)
                } }, enabled = !busy && inputLink.isNotBlank()) { Text(stringResource(R.string.mod_list_preview)) }
                if (imported) Text(stringResource(R.string.mod_list_imported))
            }
            preview?.let { data ->
                item {
                    Text(stringResource(R.string.mod_list_preview_count, data.bookmarks.size, data.files.size))
                    if (data.unavailable > 0) Text(stringResource(R.string.mod_list_unavailable, data.unavailable))
                    Button(onClick = { vm.action {
                        vm.local.addBookmarks(data.bookmarks)
                        vm.transfers.addFilesToQueue(data.files)
                        vm.modListPreview.value = null
                        vm.modListImported.value = true
                    } }, enabled = !busy && data.bookmarks.isNotEmpty()) { Text(stringResource(R.string.mod_list_import)) }
                }
                items(data.bookmarks, key = { "project/${it.id}" }) { bookmark -> Text(bookmark.title) }
                items(data.files.distinctBy { it.url }, key = { "file/${it.url}" }) { file -> Text(file.filename) }
            }
        } else {
            item {
                Text(stringResource(R.string.mod_list_paste_info))
                ExpirationMenu(expiration, { expiration = it }, !busy)
                OutlinedTextField(limit, { limit = it.take(4).filter { char -> char in '0'..'9' } }, Modifier.fillMaxWidth(),
                    enabled = !busy, singleLine = true, isError = !validLimit,
                    label = { Text(stringResource(R.string.mod_list_views)) },
                    supportingText = { Text(stringResource(R.string.mod_list_views_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(stringResource(R.string.mod_list_selected, selected.size, MAX_MOD_LIST_ITEMS))
                Button(onClick = { vm.action {
                    val url = vm.modLists.share(selected, expiration, maxViews)
                    vm.modListLink.value = url
                    shareText(context, url)
                } }, enabled = !busy && validLimit && selected.size in 1..MAX_MOD_LIST_ITEMS) {
                    Text(stringResource(R.string.mod_list_create_link))
                }
                OutlinedButton(onClick = {
                    fileContent = vm.modLists.export(selected)
                    exportFile.launch("modrinth-mod-list.json")
                }, enabled = !busy && selected.size in 1..MAX_MOD_LIST_ITEMS) {
                    Text(stringResource(R.string.mod_list_save_file))
                }
                link?.let { url ->
                    SelectionContainer { Text(url) }
                    TextButton(onClick = { shareText(context, url) }) { Text(stringResource(R.string.action_share)) }
                }
                if (sources.isEmpty() && !busy) Text(stringResource(R.string.mod_list_empty))
            }
            items(sources, key = ModListItem::selectionKey) { entry ->
                val key = entry.selectionKey()
                val checked = key !in excludedKeys
                Row(Modifier.fillMaxWidth().toggleable(checked, enabled = !busy, role = Role.Checkbox) { include ->
                    excluded = ArrayList(if (include) excluded - key else excluded + key)
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(checked, onCheckedChange = null, enabled = !busy)
                    Column {
                        Text(entry.title)
                        entry.filename?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

private fun ModListItem.selectionKey() = "$projectId/${versionId.orEmpty()}/${filename.orEmpty()}"

@Composable
private fun ExpirationMenu(value: String, onChange: (String) -> Unit, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val choices = mapOf("10m" to R.string.mod_list_10m, "1h" to R.string.mod_list_1h, "1d" to R.string.mod_list_1d,
        "1w" to R.string.mod_list_1w, "1m" to R.string.mod_list_1m, "never" to R.string.mod_list_never)
    Text(stringResource(R.string.mod_list_expires))
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled) { Text(stringResource(choices.getValue(value))) }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { (key, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { onChange(key); expanded = false })
            }
        }
    }
}
