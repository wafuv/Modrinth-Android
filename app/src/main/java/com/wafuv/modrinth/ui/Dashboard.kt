package com.wafuv.modrinth.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.json.*

@Composable
fun DashboardScreen(vm: ResourceViewModel, open: (String) -> Unit, link: (String) -> Unit) {
    var pane by rememberSaveable { mutableIntStateOf(0) }
    ScreenColumn {
        Text(tr("Creator dashboard", "Панель автора"), style = MaterialTheme.typography.headlineLarge)
        Loaded(vm, Request("v2/user", true)) { user ->
            val id = user.obj().string("id")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(tr("Projects", "Проекты"), tr("Organizations", "Организации"),
                    tr("Analytics", "Аналитика"), tr("Revenue", "Выручка"), tr("Reports", "Жалобы")).forEachIndexed { index, label ->
                    FilterChip(pane == index, { pane = index }, label = { Text(label) })
                }
            }
            when (pane) {
                0 -> {
                    var status by rememberSaveable { mutableStateOf("") }
                    val request = Request("v2/user/$id/projects", true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { open("editor/new") }) { Text(tr("New project", "Новый проект")) }
                        TextButton(onClick = { vm.load(request, true) }) { Text(tr("Refresh", "Обновить")) }
                    }
                    Loaded(vm, request) { projects ->
                        val list = projects.arr().map { it.obj() }
                        OptionMenu(tr("Status", "Статус"), status, list.map { it.string("status") }.distinct()) { status = it }
                        ProjectList(list.filter { status.isBlank() || it.string("status") == status }, open, private = true)
                    }
                }
                1 -> Organizations(vm, id, open)
                2 -> Analytics(vm, id)
                3 -> {
                    TextButton(onClick = { link("https://modrinth.com/dashboard/revenue") }) {
                        Text(tr("Set up payouts on Modrinth", "Настроить выплаты в Modrinth"))
                    }
                    Loaded(vm, Request("v3/payout/balance", true)) { raw ->
                        val payout = raw.obj()
                        payout.filterValues { it is JsonPrimitive }.forEach { (key, value) ->
                            ListItem(headlineContent = { Text(key.replace('_', ' ').titleCase()) },
                                trailingContent = { Text((value as JsonPrimitive).contentOrNull.orEmpty()) })
                        }
                    }
                    Loaded(vm, Request("v3/payout/history", true)) { raw ->
                        raw.arr().forEach { row ->
                            Text(row.obj().entries.joinToString(" · ") { (field, entry) ->
                                field.replace('_', ' ') + " " + ((entry as? JsonPrimitive)?.contentOrNull ?: "")
                            })
                        }
                    }
                }
                4 -> {
                    Loaded(vm, Request("v2/report", true, mapOf("count" to "100"))) { response ->
                        if (response.arr().isEmpty()) Text(tr("No open reports.", "Открытых жалоб нет."))
                        response.arr().forEach { raw ->
                            val report = raw.obj()
                            val thread = report.string("thread_id")
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("${report.string("item_type")} · ${report.string("report_type")}")
                                    Markdown(report.string("body"), link)
                                    if (thread.isNotBlank()) TextButton(onClick = { open("thread/$thread") }) {
                                        Text(tr("Open discussion", "Открыть обсуждение"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        ActionStatus(vm)
    }
}

@Composable
fun ReportDialog(vm: ResourceViewModel, kind: String, id: String, close: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    val busy by vm.actionBusy.collectAsStateWithLifecycle()
    AlertDialog(onDismissRequest = close, title = { Text(tr("Send a report", "Отправить жалобу")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Loaded(vm, Request("v2/tag/report_type")) { tags ->
                OptionMenu(tr("Reason", "Причина"), reason,
                    tags.arr().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, { reason = it }, false)
            }
            Field(tr("What happened?", "Что произошло?"), body, multiline = true) { body = it }
            ActionStatus(vm)
        } },
        confirmButton = { TextButton(enabled = !busy && reason.isNotBlank() && body.isNotBlank(), onClick = {
            vm.action {
                vm.repository.write("POST", "v2/report", buildJsonObject {
                    put("report_type", reason)
                    put("item_id", id)
                    put("item_type", kind)
                    put("body", body.trim())
                })
                close()
            }
        }) { Text(tr("Send", "Отправить")) } },
        dismissButton = { TextButton(onClick = close) { Text(tr("Cancel", "Отмена")) } })
}

@Composable
fun ThreadScreen(vm: ResourceViewModel, id: String, link: (String) -> Unit) {
    val request = Request("v2/thread/$id", true)
    var message by rememberSaveable { mutableStateOf("") }
    ScreenColumn {
        Text(tr("Discussion", "Обсуждение"), style = MaterialTheme.typography.headlineMedium)
        Loaded(vm, request) { response ->
            val thread = response.obj()
            val members = thread.list("members").map { it.obj() }.associateBy { it.string("id") }
            thread.list("messages").forEach { raw ->
                val item = raw.obj()
                val body = item["body"]?.obj() ?: JsonObject(emptyMap())
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(listOf(members[item.string("author_id")]?.string("username").orEmpty(),
                            item.string("created").shortDate()).filter(String::isNotBlank).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium)
                        if (body.string("type") == "text") Markdown(body.string("body"), link)
                        else Text(body.entries.joinToString(" · ") { (key, value) -> "$key ${(value as? JsonPrimitive)?.contentOrNull.orEmpty()}" })
                    }
                }
            }
            Field(tr("Reply", "Ответ"), message, multiline = true) { message = it }
            Button(enabled = message.isNotBlank(), onClick = {
                vm.action {
                    vm.repository.write("POST", "v2/thread/$id", buildJsonObject {
                        put("type", "text")
                        put("body", message.trim())
                        put("private", false)
                    })
                    message = ""
                    vm.load(request, true)
                }
            }) { Text(tr("Reply", "Ответить")) }
        }
        ActionStatus(vm)
    }
}
