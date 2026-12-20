package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.UiError
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.wafuv.modrinth.data.DownloadEntry
import com.wafuv.modrinth.domain.*
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
fun ActionStatus(vm: ResourceViewModel) {
    val error by vm.actionError.collectAsStateWithLifecycle()
    val busy by vm.actionBusy.collectAsStateWithLifecycle()
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(failureText(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 6.dp)) }
}

@Composable
fun LibraryScreen(vm: ResourceViewModel, open: (String) -> Unit) {
    val context = LocalContext.current
    val entries by vm.transfers.entries.collectAsStateWithLifecycle(emptyList())
    val queue by vm.transfers.queue.collectAsStateWithLifecycle(emptyList())
    val busy by vm.actionBusy.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle(emptyList())
    var pane by rememberSaveable { mutableIntStateOf(0) }
    var pack by remember { mutableStateOf<PackIndex?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val lookup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.action {
            val hash = withContext(Dispatchers.IO) { sha512(context, uri) }
            val version = vm.repository.get("v2/version_file/$hash", mapOf("algorithm" to "sha512"))
            open("version/${version.obj().string("id")}")
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.action {
            pack = withContext(Dispatchers.IO) {
                val stream = context.contentResolver.openInputStream(uri) ?: throw UiError(R.string.err_read_file)
                readPack(stream, vm.repository.json)
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(stringResource(R.string.nav_library), style = MaterialTheme.typography.headlineLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(stringResource(R.string.library_bookmarks), stringResource(R.string.library_downloads),
                    stringResource(R.string.library_tools)).forEachIndexed { index, label ->
                    FilterChip(pane == index, { pane = index }, label = { Text(label) })
                }
            }
            ActionStatus(vm)
        }
        when (pane) {
            0 -> {
                if (bookmarks.isEmpty()) item { Text(stringResource(R.string.library_bookmarks_empty)) }
                items(bookmarks, key = { it.id }) { item ->
                    ProjectTile(item.title, item.description, item.icon, { open("project/${item.id}") })
                }
            }
            1 -> {
                if (queue.isNotEmpty()) {
                    item(key = "queue-summary") { DownloadQueueSummary(queue, busy) {
                        val ids = queue.mapTo(mutableSetOf()) { it.id }
                        vm.action { vm.transfers.startQueue(ids) }
                    } }
                    items(queue, key = { "queued/${it.id}" }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.file.filename) },
                            supportingContent = {
                                val size = entry.file.size
                                Text(if (size > 0) Formatter.formatShortFileSize(context, size) else stringResource(R.string.queue_size_unknown))
                            },
                            trailingContent = {
                                TextButton(onClick = { vm.action { vm.transfers.removeFromQueue(entry.id) } }, enabled = !busy) {
                                    Text(stringResource(R.string.action_remove))
                                }
                            },
                        )
                    }
                    item { HorizontalDivider() }
                }
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    item {
                        TextButton(onClick = { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text(stringResource(R.string.library_enable_notifications))
                        }
                    }
                }
                if (entries.isEmpty() && queue.isEmpty()) item { Text(stringResource(R.string.library_no_downloads)) }
                items(entries, key = { it.id }) { DownloadRow(vm, it) }
            }
            2 -> item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { open("modLists") }) { Text(stringResource(R.string.mod_list_title)) }
                    Button(onClick = { lookup.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.library_identify)) }
                    OutlinedButton(onClick = { import.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.library_open_mrpack)) }
                }
            }
        }
    }
    pack?.let { index ->
        var all by remember(index) { mutableStateOf(false) }
        val files = index.files.filter { it.env["client"] != "unsupported" && (all || it.env["client"] != "optional") }
        AlertDialog(onDismissRequest = { pack = null }, title = { Text("${index.name} · ${index.versionId}") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                index.dependencies.forEach { (name, value) -> Text("$name · $value") }
                Toggle(stringResource(R.string.pack_include_optional), all) { all = it }
                Text(stringResource(R.string.pack_files_count, files.size))
                files.forEach { Text(it.path, style = MaterialTheme.typography.bodySmall) }
            } },
            confirmButton = { TextButton(onClick = {
                vm.action {
                    val downloads = files.map(PackFile::toDownload)
                    downloads.forEach { vm.transfers.enqueue(it) }
                    pack = null
                    pane = 1
                }
            }, enabled = files.isNotEmpty()) { Text(stringResource(R.string.pack_download_files)) } },
            dismissButton = { TextButton(onClick = { pack = null }) { Text(stringResource(R.string.action_close)) } })
    }
}

@Composable
private fun DownloadQueueSummary(queue: List<QueuedDownload>, busy: Boolean, start: () -> Unit) {
    val context = LocalContext.current
    val total = remember(queue) {
        queue.fold(0L) { bytes, entry -> bytes + entry.file.size.coerceIn(0L, Long.MAX_VALUE - bytes) }
    }
    val sizeLabel = when {
        total == 0L -> stringResource(R.string.queue_size_unknown)
        queue.any { it.file.size <= 0 } -> stringResource(R.string.queue_known_size, Formatter.formatShortFileSize(context, total))
        else -> stringResource(R.string.queue_total_size, Formatter.formatShortFileSize(context, total))
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.pack_files_count, queue.size))
            Text(sizeLabel)
            Button(onClick = start, enabled = !busy) { Text(stringResource(R.string.queue_start)) }
        }
    }
}

@Composable
private fun DownloadRow(vm: ResourceViewModel, entry: DownloadEntry) {
    val context = LocalContext.current
    val flow = remember(entry.id) { vm.transfers.work.getWorkInfosForUniqueWorkFlow("download/${entry.id}") }
    val attempts by flow.collectAsStateWithLifecycle(emptyList())
    val current = attempts.lastOrNull { !it.state.isFinished } ?: attempts.lastOrNull()
    val state = if (entry.outputName != null) WorkInfo.State.SUCCEEDED else current?.state
    var confirm by remember { mutableStateOf(false) }
    val progress = current?.progress?.getInt("percent", 0) ?: 0
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium)
            Text(when (state) {
                WorkInfo.State.RUNNING -> stringResource(R.string.download_running, progress)
                WorkInfo.State.SUCCEEDED -> stringResource(R.string.download_verified)
                WorkInfo.State.FAILED -> if (current?.outputData?.getString("error") == "integrity") {
                    stringResource(R.string.download_integrity_failed)
                } else stringResource(R.string.download_failed)
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> stringResource(R.string.download_queued)
                else -> stringResource(R.string.download_paused)
            })
            if (state == WorkInfo.State.RUNNING) LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                when (state) {
                    WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                        TextButton(onClick = { vm.action { vm.transfers.pause(entry.id) } }) { Text(stringResource(R.string.action_pause)) }
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        val uri = {
                            val filename = entry.outputName ?: current?.outputData?.getString("name") ?: throw UiError(R.string.err_file_unavailable)
                            val file = context.filesDir.resolve("downloads/${entry.id}/$filename")
                            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                        }
                        TextButton(onClick = { vm.action { openFile(context, uri(), false) } }) { Text(stringResource(R.string.action_open)) }
                        TextButton(onClick = { vm.action { openFile(context, uri(), true) } }) { Text(stringResource(R.string.action_share)) }
                    }
                    else -> TextButton(onClick = { vm.action { vm.transfers.resume(entry.id) } }) { Text(stringResource(R.string.action_resume)) }
                }
                TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.action_remove)) }
            }
        }
    }
    if (confirm) ConfirmDialog(stringResource(R.string.download_remove_confirm),
        close = { confirm = false }, proceed = {
            vm.action { vm.transfers.remove(entry.id) }
            confirm = false
        })
}

private fun openFile(context: Context, uri: Uri, share: Boolean) {
    val intent = if (share) Intent(Intent.ACTION_SEND)
        .setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri)
    else Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, null))
}

private suspend fun sha512(context: Context, uri: Uri): String {
    val digest = MessageDigest.getInstance("SHA-512")
    val stream = context.contentResolver.openInputStream(uri) ?: throw UiError(R.string.err_read_file)
    stream.use {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = it.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

@Composable
fun ConfirmDialog(title: String, close: () -> Unit, proceed: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        confirmButton = { TextButton(onClick = proceed) { Text(stringResource(R.string.action_confirm)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } })
}
