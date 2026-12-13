package com.wafuv.modrinth.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wafuv.modrinth.work.NotificationSync
import com.wafuv.modrinth.work.UpdateWatch
import kotlinx.coroutines.flow.first

@Composable
fun SettingsScreen(vm: ResourceViewModel, open: (String) -> Unit, link: (String) -> Unit) {
    val context = LocalContext.current
    val theme by remember { vm.settings.observe("theme", "dark") }.collectAsStateWithLifecycle("dark")
    val folder by remember { vm.settings.observe("downloadFolder") }.collectAsStateWithLifecycle("")
    val wifi by remember { vm.settings.observe("wifi") }.collectAsStateWithLifecycle("")
    val sync by remember { vm.settings.observe("sync", "off") }.collectAsStateWithLifecycle("off")
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.action {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            vm.settings.set("downloadFolder", uri.toString())
        }
    }
    ScreenColumn {
        Text("Settings", style = MaterialTheme.typography.headlineLarge)
        Text("Appearance", style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("dark" to "Dark", "light" to "Light",
                "black" to "AMOLED", "dynamic" to "Material You").forEach { (key, label) ->
                FilterChip(theme == key, { vm.action { vm.settings.set("theme", key) } }, label = { Text(label) })
            }
        }
        HorizontalDivider()
        Text("Downloads and sync", style = MaterialTheme.typography.titleLarge)
        Text(if (folder.isBlank()) "Files stay in the app library."
        else "Folder" + " • " + android.net.Uri.parse(folder).lastPathSegment.orEmpty())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedButton(onClick = { folderPicker.launch(null) }) { Text("Choose folder") }
            if (folder.isNotBlank()) TextButton(onClick = { vm.action { vm.settings.set("downloadFolder", "") } }) {
                Text("Reset")
            }
        }
        Toggle("Downloads and sync over Wi-Fi only", wifi == "true") { selected ->
            vm.action {
                vm.settings.set("wifi", selected.toString())
                NotificationSync.schedule(context, sync, selected)
                if (vm.local.watches().first().isNotEmpty()) UpdateWatch.schedule(context, selected)
            }
        }
        OptionMenu("Notification sync (min)", sync,
            listOf("off", "15", "30", "60", "180"), change = { value ->
                vm.action {
                    vm.settings.set("sync", value)
                    NotificationSync.schedule(context, value, wifi == "true")
                }
            }, allowClear = false)
        HorizontalDivider()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { vm.action { vm.local.clearCache() } }) { Text("Clear API cache") }
            OutlinedButton(onClick = { vm.action { vm.local.clearHistory() } }) { Text("Clear search history") }
        }
        ActionStatus(vm)
        Text("About the app", style = MaterialTheme.typography.titleLarge)
        Text("Unofficial client. This app is independent of Modrinth.")
        Text("made by wafuv", color = MaterialTheme.colorScheme.primary)
        TextButton(onClick = { open("news") }) { Text("Modrinth News") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Modrinth" to "https://modrinth.com",
                "Terms" to "https://modrinth.com/legal/terms",
                "Privacy" to "https://modrinth.com/legal/privacy",
                "Rules" to "https://modrinth.com/legal/rules",
                "Help" to "https://support.modrinth.com/").forEach { (label, url) ->
                TextButton(onClick = { link(url) }) { Text(label) }
            }
        }
    }
}
