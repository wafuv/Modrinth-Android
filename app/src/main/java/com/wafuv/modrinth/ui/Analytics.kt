package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.UiError
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private data class AnalyticsRow(val day: String, val project: String, val dimension: String, val value: Double)
private data class AnalyticsResult(val metric: String, val totals: List<Double>, val rows: List<AnalyticsRow>)

@Composable
fun Analytics(vm: ResourceViewModel, user: String) {
    var project by rememberSaveable { mutableStateOf("") }
    var metric by rememberSaveable { mutableStateOf("downloads") }
    var period by rememberSaveable { mutableStateOf("30") }
    var dimension by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<AnalyticsResult?>(null) }
    val context = LocalContext.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val snapshot = result
        if (uri != null && snapshot != null) vm.action {
            withContext(Dispatchers.IO) {
                val output = context.contentResolver.openOutputStream(uri) ?: throw UiError(R.string.err_export)
                output.bufferedWriter().use { writer ->
                    writer.appendLine("date,project,group,${snapshot.metric}")
                    snapshot.rows.forEach { row ->
                        val group = row.dimension.replace("\"", "\"\"")
                        val safe = if (group.firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) "'$group" else group
                        writer.appendLine("${row.day},${row.project},\"$safe\",${row.value}")
                    }
                }
            }
        }
    }
    Loaded(vm, Request("v2/user/$user/projects", true)) { projects ->
        val list = projects.arr().map { it.obj() }
        var expanded by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(list.firstOrNull { it.string("id") == project }?.string("title")
                    ?: stringResource(R.string.all_projects))
            }
            DropdownMenu(expanded, { expanded = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.all_projects)) }, onClick = { project = ""; expanded = false; result = null })
                list.forEach { item ->
                    DropdownMenuItem(text = { Text(item.string("title")) },
                        onClick = { project = item.string("id"); expanded = false; result = null })
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val periodCount = period.toIntOrNull() ?: 0
        OptionMenu(stringResource(R.string.analytics_metric), metric, listOf("downloads", "views", "revenue"),
            { metric = it; dimension = ""; result = null }, false)
        OptionMenu(stringResource(R.string.analytics_days),
            pluralStringResource(R.plurals.analytics_days_count, periodCount, periodCount), listOf("7", "30", "90", "365"),
            { period = it; result = null }, false)
        if (metric != "revenue") OptionMenu(stringResource(R.string.analytics_group_by), dimension,
            listOf("country", "domain") + if (metric == "downloads") listOf("version_id") else emptyList()) { dimension = it; result = null }
    }
    Button(onClick = {
        val requestedMetric = metric
        val requestedDimension = dimension
        val requestedProject = project
        val days = period.toLong()
        vm.action {
            val end = Instant.now().truncatedTo(ChronoUnit.DAYS)
            val start = end.minus(days, ChronoUnit.DAYS)
            val payload = buildJsonObject {
                putJsonObject("time_range") {
                    put("start", start.toString())
                    put("end", end.toString())
                    putJsonObject("resolution") { put("minutes", 1440) }
                }
                putJsonObject("return_metrics") {
                    putJsonObject("project_$requestedMetric") {
                        if (requestedDimension.isNotBlank()) putJsonArray("bucket_by") { add(requestedDimension) }
                    }
                }
                if (requestedProject.isNotBlank()) putJsonArray("project_ids") { add(requestedProject) }
            }
            val raw = vm.repository.write("POST", "v3/analytics", payload, invalidateCache = false)
            val parsed = withContext(Dispatchers.Default) {
                val rows = mutableListOf<AnalyticsRow>()
                val totals = vm.repository.json.parseToJsonElement(raw).obj().list("metrics").mapIndexed { index, slice ->
                    val date = start.plus(index.toLong(), ChronoUnit.DAYS).toString().shortDate()
                    slice.arr().sumOf { entry ->
                        val item = entry.obj()
                        val value = item.string(requestedMetric).toDoubleOrNull() ?: 0.0
                        rows += AnalyticsRow(date, item.string("source_project"), item.string(requestedDimension), value)
                        value
                    }
                }
                AnalyticsResult(requestedMetric, totals, rows)
            }
            if (requestedMetric == metric && requestedDimension == dimension && requestedProject == project && days == period.toLong()) result = parsed
        }
    }) { Text(stringResource(R.string.analytics_load)) }
    result?.let { snapshot ->
        val totals = snapshot.totals
        if (totals.isEmpty()) Text(stringResource(R.string.analytics_no_data))
        else {
            val color = MaterialTheme.colorScheme.primary
            val top = totals.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
            Text(stringResource(R.string.analytics_daily_total, java.text.NumberFormat.getInstance().format(totals.sum())))
            Canvas(Modifier.fillMaxWidth().height(135.dp)) {
                val bar = size.width / totals.size
                totals.forEachIndexed { index, value ->
                    val height = (size.height * value / top).toFloat().coerceIn(0f, size.height)
                    drawRect(color, Offset(index * bar, size.height - height), Size(bar * .83f, height))
                }
            }
            snapshot.rows.filter { it.dimension.isNotBlank() }.groupBy { it.dimension }.entries
                .sortedByDescending { (_, rows) -> rows.sumOf { it.value } }.take(30).forEach { (group, rows) ->
                    Text("$group · ${java.text.NumberFormat.getInstance().format(rows.sumOf { it.value })}")
                }
            OutlinedButton(onClick = { export.launch("modrinth-${snapshot.metric}.csv") }) { Text(stringResource(R.string.analytics_export)) }
        }
    }
}
