package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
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
        Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.settings_appearance), style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("dark" to stringResource(R.string.theme_dark), "light" to stringResource(R.string.theme_light),
                "black" to stringResource(R.string.theme_amoled),
                "dynamic" to stringResource(R.string.theme_material_you)).forEach { (key, label) ->
                FilterChip(theme == key, { vm.action { vm.settings.set("theme", key) } }, label = { Text(label) })
            }
        }
        AppLanguageSetting()
        HorizontalDivider()
        Text(stringResource(R.string.settings_downloads_sync), style = MaterialTheme.typography.titleLarge)
        Text(if (folder.isBlank()) stringResource(R.string.settings_files_in_library)
        else stringResource(R.string.settings_folder, android.net.Uri.parse(folder).lastPathSegment.orEmpty()))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedButton(onClick = { folderPicker.launch(null) }) { Text(stringResource(R.string.settings_choose_folder)) }
            if (folder.isNotBlank()) TextButton(onClick = { vm.action { vm.settings.set("downloadFolder", "") } }) {
                Text(stringResource(R.string.action_reset))
            }
        }
        Toggle(stringResource(R.string.settings_wifi_only), wifi == "true") { selected ->
            vm.action {
                vm.settings.set("wifi", selected.toString())
                NotificationSync.schedule(context, sync, selected)
                if (vm.local.watches().first().isNotEmpty()) UpdateWatch.schedule(context, selected)
            }
        }
        OptionMenu(stringResource(R.string.settings_sync_interval), sync,
            listOf("off", "15", "30", "60", "180"), change = { value ->
                vm.action {
                    vm.settings.set("sync", value)
                    NotificationSync.schedule(context, value, wifi == "true")
                }
            }, allowClear = false)
        HorizontalDivider()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { vm.action { vm.local.clearCache() } }) { Text(stringResource(R.string.settings_clear_cache)) }
            OutlinedButton(onClick = { vm.action { vm.local.clearHistory() } }) { Text(stringResource(R.string.settings_clear_history)) }
        }
        ActionStatus(vm)
        Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.settings_unofficial))
        Text("made by wafuv", color = MaterialTheme.colorScheme.primary)
        TextButton(onClick = { open("news") }) { Text(stringResource(R.string.news_title)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Modrinth" to "https://modrinth.com",
                stringResource(R.string.link_terms) to "https://modrinth.com/legal/terms",
                stringResource(R.string.link_privacy) to "https://modrinth.com/legal/privacy",
                stringResource(R.string.link_rules) to "https://modrinth.com/legal/rules",
                stringResource(R.string.link_help) to "https://support.modrinth.com/").forEach { (label, url) ->
                TextButton(onClick = { link(url) }) { Text(label) }
            }
        }
    }
}

private val appLanguages = listOf(
    "en" to "English",
    "cs" to "Čeština",
    "de" to "Deutsch",
    "es" to "Español",
    "fr" to "Français",
    "it" to "Italiano",
    "ja" to "日本語",
    "ko" to "한국어",
    "pl" to "Polski",
    "pt-BR" to "Português (Brasil)",
    "ru" to "Русский",
    "tr" to "Türkçe",
    "uk" to "Українська",
    "zh-CN" to "简体中文",
    "zh-TW" to "繁體中文",
)

@Composable
private fun AppLanguageSetting() {
    var pickerOpen by remember { mutableStateOf(false) }
    val title = stringResource(R.string.settings_app_language)
    val systemLanguage = stringResource(R.string.settings_system_language)
    val locale = AppCompatDelegate.getApplicationLocales()[0]
    val selected = locale?.toLanguageTag().orEmpty()
    val selection = appLanguages.firstOrNull { it.first == selected }?.second
        ?: locale?.getDisplayName(locale) ?: systemLanguage
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(selection) },
        modifier = Modifier.clickable(role = Role.Button) { pickerOpen = true },
    )
    if (pickerOpen) {
        AlertDialog(
            onDismissRequest = { pickerOpen = false },
            title = { Text(title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp).selectableGroup().testTag("app-language-options")) {
                    items(listOf("" to systemLanguage) + appLanguages, key = { it.first }) { (tag, name) ->
                        val isSelected = selected == tag
                        Row(
                            Modifier.fillMaxWidth().selectable(isSelected, role = Role.RadioButton) {
                                pickerOpen = false
                                if (!isSelected) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                            }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Text(name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerOpen = false }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}
