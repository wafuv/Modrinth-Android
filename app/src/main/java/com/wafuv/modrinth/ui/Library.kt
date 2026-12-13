package com.wafuv.modrinth.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
                val stream = context.contentResolver.openInputStream(uri) ?: error("Unable to read the selected file")
                readPack(stream, vm.repository.json)
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(tr("Library", "Библиотека"), style = MaterialTheme.typography.headlineLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(tr("Bookmarks", "Закладки"), tr("Downloads", "Загрузки"), tr("Tools", "Инструменты")).forEachIndexed { index, label ->
                    FilterChip(pane == index, { pane = index }, label = { Text(label) })
                }
            }
            ActionStatus(vm)
        }
        when (pane) {
            0 -> {
                if (bookmarks.isEmpty()) item { Text(tr("Saved projects will appear here.", "Здесь появятся сохранённые проекты.")) }
                items(bookmarks, key = { it.id }) { item ->
                    ProjectTile(item.title, item.description, item.icon, { open("project/${item.id}") })
                }
            }
            1 -> {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    item {
                        TextButton(onClick = { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text(tr("Enable download notifications", "Включить уведомления о загрузках"))
                        }
                    }
                }
                if (entries.isEmpty()) item { Text(tr("There are no downloads.", "Загрузок пока нет.")) }
                items(entries, key = { it.id }) { DownloadRow(vm, it) }
            }
            2 -> item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { lookup.launch(arrayOf("*/*")) }) { Text(tr("Identify a file by SHA-512", "Найти файл по SHA-512")) }
                    OutlinedButton(onClick = { import.launch(arrayOf("*/*")) }) { Text(tr("Open .mrpack", "Открыть .mrpack")) }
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
                Toggle(tr("Include optional files", "Добавить необязательные файлы"), all) { all = it }
                Text(tr("Files for download", "Файлов для загрузки") + " • ${files.size}")
                files.forEach { Text(it.path, style = MaterialTheme.typography.bodySmall) }
            } },
            confirmButton = { TextButton(onClick = {
                vm.action {
                    val downloads = files.map(PackFile::toDownload)
                    downloads.forEach { vm.transfers.enqueue(it) }
                    pack = null
                    pane = 1
                }
            }, enabled = files.isNotEmpty()) { Text(tr("Download files", "Скачать файлы")) } },
            dismissButton = { TextButton(onClick = { pack = null }) { Text(tr("Close", "Закрыть")) } })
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
                WorkInfo.State.RUNNING -> tr("Downloading", "Загрузка") + " · $progress%"
                WorkInfo.State.SUCCEEDED -> tr("Verified", "Хэш проверен")
                WorkInfo.State.FAILED -> if (current?.outputData?.getString("error") == "integrity") {
                    tr("File integrity check failed", "Файл не прошёл проверку целостности")
                } else tr("Transfer failed", "Сбой загрузки")
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> tr("Queued", "В очереди")
                else -> tr("Paused", "На паузе")
            })
            if (state == WorkInfo.State.RUNNING) LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                when (state) {
                    WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                        TextButton(onClick = { vm.action { vm.transfers.pause(entry.id) } }) { Text(tr("Pause", "Пауза")) }
                    }
                    WorkInfo.State.SUCCEEDED -> {
                        val uri = {
                            val filename = entry.outputName ?: current?.outputData?.getString("name") ?: error("File is unavailable")
                            val file = context.filesDir.resolve("downloads/${entry.id}/$filename")
                            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                        }
                        TextButton(onClick = { vm.action { openFile(context, uri(), false) } }) { Text(tr("Open", "Открыть")) }
                        TextButton(onClick = { vm.action { openFile(context, uri(), true) } }) { Text(tr("Share", "Поделиться")) }
                    }
                    else -> TextButton(onClick = { vm.action { vm.transfers.resume(entry.id) } }) { Text(tr("Resume", "Продолжить")) }
                }
                TextButton(onClick = { confirm = true }) { Text(tr("Remove", "Убрать")) }
            }
        }
    }
    if (confirm) ConfirmDialog(tr("Remove this download from the library?", "Убрать эту загрузку из библиотеки?"),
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
    val stream = context.contentResolver.openInputStream(uri) ?: error("Unable to read the selected file")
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
        confirmButton = { TextButton(onClick = proceed) { Text(tr("Confirm", "Подтвердить")) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", "Отмена")) } })
}
