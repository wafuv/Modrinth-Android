package com.wafuv.modrinth.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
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
        Text(tr("Settings", "Настройки"), style = MaterialTheme.typography.headlineLarge)
        Text(tr("Appearance", "Внешний вид"), style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("dark" to tr("Dark", "Тёмная"), "light" to tr("Light", "Светлая"),
                "black" to "AMOLED", "dynamic" to "Material You").forEach { (key, label) ->
                FilterChip(theme == key, { vm.action { vm.settings.set("theme", key) } }, label = { Text(label) })
            }
        }
        OptionMenu(tr("Language", "Язык"), AppCompatDelegate.getApplicationLocales().toLanguageTags(),
            listOf("en", "ru")) { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it)) }
        HorizontalDivider()
        Text(tr("Downloads and sync", "Загрузки и синхронизация"), style = MaterialTheme.typography.titleLarge)
        Text(if (folder.isBlank()) tr("Files stay in the app library.", "Файлы сохраняются в библиотеке приложения.")
        else tr("Folder", "Папка") + " • " + android.net.Uri.parse(folder).lastPathSegment.orEmpty())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedButton(onClick = { folderPicker.launch(null) }) { Text(tr("Choose folder", "Выбрать папку")) }
            if (folder.isNotBlank()) TextButton(onClick = { vm.action { vm.settings.set("downloadFolder", "") } }) {
                Text(tr("Reset", "Сбросить"))
            }
        }
        Toggle(tr("Downloads and sync over Wi-Fi only", "Загрузки и синхронизация только по Wi-Fi"), wifi == "true") { selected ->
            vm.action {
                vm.settings.set("wifi", selected.toString())
                NotificationSync.schedule(context, sync, selected)
                if (vm.local.watches().first().isNotEmpty()) UpdateWatch.schedule(context, selected)
            }
        }
        OptionMenu(tr("Notification sync (min)", "Синхронизация уведомлений (мин)"), sync,
            listOf("off", "15", "30", "60", "180"), change = { value ->
                vm.action {
                    vm.settings.set("sync", value)
                    NotificationSync.schedule(context, value, wifi == "true")
                }
            }, allowClear = false)
        HorizontalDivider()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { vm.action { vm.local.clearCache() } }) { Text(tr("Clear API cache", "Очистить кэш API")) }
            OutlinedButton(onClick = { vm.action { vm.local.clearHistory() } }) { Text(tr("Clear search history", "Очистить историю поиска")) }
        }
        ActionStatus(vm)
        Text(tr("About the app", "О приложении"), style = MaterialTheme.typography.titleLarge)
        Text(tr("Unofficial client. This app is independent of Modrinth.", "Неофициальный клиент. Приложение не связано с Modrinth."))
        Text("made by wafuv", color = MaterialTheme.colorScheme.primary)
        TextButton(onClick = { open("news") }) { Text(tr("Modrinth News", "Новости Modrinth")) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Modrinth" to "https://modrinth.com",
                tr("Terms", "Условия") to "https://modrinth.com/legal/terms",
                tr("Privacy", "Конфиденциальность") to "https://modrinth.com/legal/privacy",
                tr("Rules", "Правила") to "https://modrinth.com/legal/rules",
                tr("Help", "Помощь") to "https://support.modrinth.com/").forEach { (label, url) ->
                TextButton(onClick = { link(url) }) { Text(label) }
            }
        }
    }
}
