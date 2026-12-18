package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wafuv.modrinth.data.Watch
import com.wafuv.modrinth.domain.Project
import com.wafuv.modrinth.work.UpdateWatch
import com.wafuv.modrinth.work.watchQuery
import kotlinx.coroutines.flow.first

@Composable
fun WatchDialog(vm: ResourceViewModel, project: Project, close: () -> Unit) {
    var game by rememberSaveable { mutableStateOf("") }
    var loader by rememberSaveable { mutableStateOf("") }
    val watches by remember { vm.local.watches() }.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.watch_title)) },
        text = { Column {
            OptionMenu(stringResource(R.string.game_version), game, project.gameVersions, { game = it }, false)
            OptionMenu(stringResource(R.string.loader), loader, project.loaders, { loader = it }, false)
            watches.filter { it.project == project.id }.forEach { tracked ->
                TextButton(onClick = { vm.action { vm.local.removeWatch(tracked.key) } }) {
                    Text("×  ${tracked.game} · ${tracked.loader}")
                }
            }
            ActionStatus(vm)
        } },
        confirmButton = { TextButton(enabled = game.isNotBlank() && loader.isNotBlank(), onClick = {
            vm.action {
                val latest = vm.repository.get("v2/project/${project.id}/version", watchQuery(game, loader)).arr()
                    .maxByOrNull { it.obj().string("date_published") }?.obj()?.string("id").orEmpty()
                vm.local.watch(Watch("${project.id}/$game/$loader", project.id, project.title, project.type, game, loader, latest))
                UpdateWatch.schedule(context, vm.settings.observe("wifi").first() == "true")
                close()
            }
        }) { Text(stringResource(R.string.watch_track)) } },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_close)) } })
}
