package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.wafuv.modrinth.data.Bookmark
import com.wafuv.modrinth.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

@Composable
fun ProjectScreen(
    vm: ResourceViewModel, id: String, open: (String) -> Unit, link: (String) -> Unit, private: Boolean = false,
) {
    Loaded(vm, Request("v2/project/$id", private)) { data ->
        val project = remember(data) { vm.repository.json.decodeFromJsonElement<Project>(data) }
        val versionRoute = Request("v2/project/${project.id}/version", private)
        val context = LocalContext.current
        val signedIn by vm.signedIn.collectAsStateWithLifecycle()
        val bookmarks by vm.bookmarks.collectAsStateWithLifecycle(emptyList())
        val saved = bookmarks.any { it.id == project.id }
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var fullImage by rememberSaveable { mutableIntStateOf(-1) }
        var qr by rememberSaveable { mutableStateOf(false) }
        var report by rememberSaveable { mutableStateOf(false) }
        var collection by rememberSaveable { mutableStateOf(false) }
        var watch by rememberSaveable { mutableStateOf(false) }
        val labels = listOf(
            stringResource(R.string.tab_description), stringResource(R.string.tab_gallery),
            stringResource(R.string.tab_changelog), stringResource(R.string.tab_versions),
            stringResource(R.string.tab_details),
        )
        val versionItems = if (tab in 2..3) projectVersionItems(vm, versionRoute, tab == 2, open, link) else null
        val galleryRows = remember(project.gallery) { project.gallery.chunked(2) }
        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                    Avatar(project.icon, project.title, 76)
                    Column {
                        Text(typeName(project.type), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        Text(project.title, style = MaterialTheme.typography.headlineMedium)
                        ProjectStatistics(project.downloads, project.followers, enumText(project.status))
                    }
                }
            }
            item { Text(project.description, style = MaterialTheme.typography.bodyLarge) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Button(onClick = { tab = 3 }) {
                        AppIcon(R.drawable.ic_download, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_download))
                    }
                    OutlinedButton(onClick = {
                        vm.action {
                            if (saved) vm.local.removeBookmark(project.id)
                            else vm.local.bookmark(Bookmark(project.id, project.title, project.description, project.icon))
                        }
                    }) {
                        AppIcon(if (saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (saved) R.string.project_saved else R.string.project_save))
                    }
                    Box {
                        var expanded by remember { mutableStateOf(false) }
                        val close = { expanded = false }
                        IconButton(onClick = { expanded = true }) {
                            AppIcon(R.drawable.ic_more, description = stringResource(R.string.project_more_actions))
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = close) {
                            ProjectMenuItem(R.string.action_share, close) { shareText(context, project.shareUrl) }
                            ProjectMenuItem(R.string.project_qr, close) { qr = true }
                            if (!private) ProjectMenuItem(R.string.project_track, close) { watch = true }
                            if (signedIn) {
                                FollowProjectMenuItem(vm, project.id, close)
                                ProjectMenuItem(R.string.project_add_to_collection, close) { collection = true }
                                ProjectMenuItem(R.string.project_report, close) { report = true }
                            }
                            if (private) {
                                ProjectMenuItem(R.string.action_edit, close) { open("editor/${project.id}") }
                                data.obj().string("thread_id").takeIf(String::isNotBlank)?.let { thread ->
                                    ProjectMenuItem(R.string.project_moderation, close) { open("thread/$thread") }
                                }
                            }
                        }
                    }
                }
                ActionStatus(vm)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(labels.indices.toList()) { i -> FilterChip(tab == i, { tab = i }, label = { Text(labels[i]) }) }
                }
            }
            when (tab) {
                0 -> item { Markdown(project.body, link) }
                1 -> {
                    if (project.gallery.isEmpty()) item { Text(stringResource(R.string.gallery_empty)) }
                    items(
                        count = galleryRows.size,
                        key = { index -> "gallery/$index/${galleryRows[index].first().url}" },
                        contentType = { "gallery-row" },
                    ) { row ->
                        val images = galleryRows[row]
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            images.forEachIndexed { column, image ->
                                Card(onClick = { fullImage = row * 2 + column }, modifier = Modifier.weight(1f)) {
                                    AsyncImage(image.url, image.title, Modifier.fillMaxWidth().aspectRatio(1.7f), contentScale = ContentScale.Crop)
                                    if (!image.title.isNullOrBlank() || image.featured) {
                                        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            if (!image.title.isNullOrBlank()) Text(image.title, Modifier.weight(1f, fill = false))
                                            if (image.featured) AppIcon(R.drawable.ic_star, Modifier.size(16.dp),
                                                description = stringResource(R.string.field_featured))
                                        }
                                    }
                                }
                            }
                            if (images.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                2, 3 -> versionItems?.invoke(this)
                4 -> item { Details(vm, project, open, link) }
            }
        }
        if (fullImage in project.gallery.indices) GalleryOverlay(project.gallery, fullImage) { fullImage = -1 }
        if (watch) WatchDialog(vm, project) { watch = false }
        if (qr) QrDialog(project.shareUrl) { qr = false }
        if (report) ReportDialog(vm, "project", project.id) { report = false }
        if (collection) AddToCollection(vm, project.id) { collection = false }
    }
}

@Composable
private fun ProjectMenuItem(@StringRes label: Int, close: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
        close()
        action()
    })
}

@Composable
private fun Details(vm: ResourceViewModel, project: Project, open: (String) -> Unit, link: (String) -> Unit) {
    Text(stringResource(R.string.details_compatibility), style = MaterialTheme.typography.titleLarge)
    Text(project.loaders.joinToString(" · "))
    Text(project.gameVersions.joinToString(", "))
    Text(stringResource(R.string.label_client, enumText(project.client)) + "    " +
        stringResource(R.string.label_server, enumText(project.server)))
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (listOf(stringResource(R.string.link_issues) to project.issues, stringResource(R.string.link_source) to project.source,
            stringResource(R.string.link_wiki) to project.wiki, "Discord" to project.discord) +
            project.donations.orEmpty().map { it.platform to it.url }).forEach { (label, url) ->
            if (!url.isNullOrBlank()) AssistChip(onClick = { link(url) }, label = { Text(label) })
        }
    }
    Text(stringResource(R.string.details_license, project.license?.name.orEmpty()))
    project.license?.url?.let { TextButton(onClick = { link(it) }) { Text(project.license.id) } }
    Text(stringResource(R.string.details_published, project.published.shortDate()))
    Text(stringResource(R.string.details_updated, project.updated.shortDate()))
    Text("ID • ${project.id}")
    Text(stringResource(R.string.team), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
    val organizationRequest = Request("v3/project/${project.id}/organization")
    val organizationFlow = remember(vm, organizationRequest) { vm.observe(organizationRequest) }
    val organization by organizationFlow.collectAsStateWithLifecycle()
    LaunchedEffect(organizationRequest) { vm.load(organizationRequest) }
    (organization as? Remote.Data)?.value?.obj()?.let { org ->
        val id = org.string("id")
        if (id.isNotBlank()) TextButton(onClick = { open("organization/$id") }) { Text(org.string("name")) }
    }
    Loaded(vm, Request("v2/project/${project.id}/members")) { data ->
        data.arr().forEach { member ->
            val item = member.obj()
            val user = item["user"]?.obj() ?: return@forEach
            Person(user, item.string("role"), open)
        }
    }
}

@Composable
fun Person(user: JsonObject, detail: String, open: (String) -> Unit) {
    val username = user.string("username")
    ListItem(headlineContent = { Text(username) }, supportingContent = { if (detail.isNotEmpty()) Text(detail) },
        leadingContent = { Avatar(user.string("avatar_url"), username, 39) },
        modifier = Modifier.clickable(enabled = username.isNotBlank()) { open("user/$username") })
}

private class VersionCatalog(
    val versions: List<Version>,
    val gameVersions: List<String>,
    val loaders: List<String>,
)

@Composable
private fun projectVersionItems(
    vm: ResourceViewModel,
    request: Request,
    changelog: Boolean,
    open: (String) -> Unit,
    link: (String) -> Unit,
): LazyListScope.() -> Unit {
    val remote = remoteState(vm, request)
    val raw = (remote as? Remote.Data)?.value
    val decoded by produceState<Result<VersionCatalog>?>(null, raw, vm) {
        if (raw != null) {
            try {
                value = Result.success(withContext(Dispatchers.Default) {
                    val versions = vm.repository.json.decodeFromJsonElement<List<Version>>(raw)
                    VersionCatalog(
                        versions,
                        versions.flatMap { it.gameVersions }.distinct(),
                        versions.flatMap { it.loaders }.distinct(),
                    )
                })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                value = Result.failure(error)
            }
        }
    }
    val failure = (remote as? Remote.Error)?.error ?: decoded?.exceptionOrNull()
    if (failure != null) return {
        item(key = "version-error") { Failure(failure) { vm.load(request, true) } }
    }
    val catalog = decoded?.getOrNull()
    if (catalog == null) return { item(key = "version-loading") { Loading() } }

    var search by rememberSaveable { mutableStateOf("") }
    var releaseType by rememberSaveable { mutableStateOf("") }
    var game by rememberSaveable { mutableStateOf("") }
    var loader by rememberSaveable { mutableStateOf("") }
    var compare by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var fullCompare by rememberSaveable { mutableStateOf(false) }
    val filtered by produceState(catalog.versions, catalog, changelog, search, releaseType, game, loader) {
        val query = search
        val selectedType = releaseType
        val selectedGame = game
        val selectedLoader = loader
        value = if (changelog || (query.isBlank() && selectedType.isEmpty() && selectedGame.isEmpty() && selectedLoader.isEmpty())) {
            catalog.versions
        } else withContext(Dispatchers.Default) {
            catalog.versions.filter { version ->
                (selectedType.isEmpty() || selectedType == version.type) &&
                    (selectedGame.isEmpty() || selectedGame in version.gameVersions) &&
                    (selectedLoader.isEmpty() || selectedLoader in version.loaders) &&
                    (version.name.contains(query, true) || version.number.contains(query, true))
            }
        }
    }
    if (fullCompare && !changelog) {
        AlertDialog(
            onDismissRequest = { fullCompare = false }, title = { Text(stringResource(R.string.compare_versions)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                catalog.versions.filter { it.id in compare }.forEach { version ->
                    Text(version.name, style = MaterialTheme.typography.titleMedium)
                    Text("${enumText(version.type)} · ${version.date.shortDate()}\n${version.gameVersions.joinToString()}\n${version.loaders.joinToString()}")
                    Markdown(version.changelog.orEmpty(), link)
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                }
            } },
            confirmButton = { TextButton(onClick = { fullCompare = false }) { Text(stringResource(R.string.action_done)) } },
        )
    }

    val route = if (request.private) "privateVersion" else "version"
    val rowType = if (changelog) "changelog" else "version"
    return {
        if (!changelog) item(key = "version-filters", contentType = "version-filters") {
            Column {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.version_search)) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionMenu(stringResource(R.string.game_version), game, catalog.gameVersions) { game = it }
                    OptionMenu(stringResource(R.string.loader), loader, catalog.loaders) { loader = it }
                    OptionMenu(stringResource(R.string.release_type), releaseType, listOf("release", "beta", "alpha")) { releaseType = it }
                    TextButton(onClick = { fullCompare = true }, enabled = compare.size == 2) {
                        Text(stringResource(R.string.compare_count, compare.size))
                    }
                }
            }
        }
        if (filtered.isEmpty()) item(key = "version-empty") {
            Text(stringResource(R.string.versions_empty), Modifier.padding(8.dp))
        }
        items(filtered, key = { "$rowType/${it.id}" }, contentType = { rowType }) { version ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ListItem(
                        headlineContent = { Text(version.name) },
                        supportingContent = { Text("${version.number} · ${enumText(version.type)} · ${version.date.shortDate()}\n${version.loaders.joinToString()}") },
                        modifier = Modifier.weight(1f).clickable { open("$route/${version.id}") },
                    )
                    if (!changelog) Checkbox(version.id in compare, { checked ->
                        compare = if (checked) (compare + version.id).takeLast(2) else compare - version.id
                    })
                }
                if (changelog) Markdown(version.changelog.orEmpty(), link)
            }
        }
    }
}

@Composable
fun OptionMenu(title: String, value: String, options: List<String>, change: (String) -> Unit) =
    OptionMenu(title, value, options, change, allowClear = true)

@Composable
fun OptionMenu(title: String, value: String, options: List<String>, change: (String) -> Unit, allowClear: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(if (value.isBlank()) title else enumText(value))
            Spacer(Modifier.width(4.dp))
            AppIcon(R.drawable.ic_expand, Modifier.size(18.dp))
        }
        DropdownMenu(expanded, { expanded = false }) {
            (if (allowClear) listOf("") + options else options).distinct().forEach {
                DropdownMenuItem(text = { Text(if (it.isBlank()) stringResource(R.string.filter_any) else enumText(it)) },
                    onClick = { change(it); expanded = false })
            }
        }
    }
}

@Composable
fun VersionScreen(vm: ResourceViewModel, endpoint: String, open: (String) -> Unit, link: (String) -> Unit, private: Boolean = false) {
    Loaded(vm, Request(endpoint, private)) { data ->
        val version = remember(data) { vm.repository.json.decodeFromJsonElement<Version>(data) }
        var selected by remember { mutableStateOf<DownloadSelection?>(null) }
        val queue by vm.transfers.queue.collectAsStateWithLifecycle(emptyList())
        val queuedUrls = remember(queue) { queue.mapTo(mutableSetOf()) { it.file.url } }
        val busy by vm.actionBusy.collectAsStateWithLifecycle()
        val hasRequiredDependencies = remember(version) { version.dependencies.any { it.type == "required" } }
        fun submit(selection: DownloadSelection, includeDependencies: Boolean) {
            vm.action {
                if (selection.addToQueue) vm.transfers.addVersionToQueue(version, selection.file, includeDependencies)
                else vm.transfers.enqueueVersion(version, selection.file, includeDependencies)
            }
        }
        fun select(file: ReleaseFile, addToQueue: Boolean) {
            val selection = DownloadSelection(file, addToQueue)
            if (hasRequiredDependencies) selected = selection else submit(selection, includeDependencies = false)
        }
        var report by rememberSaveable { mutableStateOf(false) }
        val signedIn by vm.signedIn.collectAsStateWithLifecycle()
        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(version.name, style = MaterialTheme.typography.headlineMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${version.number} · ${enumText(version.type)} · ${version.date.shortDate()}")
                    StatValue(R.drawable.ic_download, R.string.enum_downloads, version.downloads)
                }
                Text(version.gameVersions.joinToString() + "  •  " + version.loaders.joinToString())
                TextButton(onClick = { open("project/${version.projectId}") }) { Text(stringResource(R.string.version_open_project)) }
                if (signedIn) TextButton(onClick = { report = true }) { Text(stringResource(R.string.version_report)) }
                ActionStatus(vm)
            }
            items(version.files, key = { it.filename }) { file ->
                Card {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(file.filename, style = MaterialTheme.typography.titleMedium)
                        val size = android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size)
                        Text(if (file.primary) stringResource(R.string.file_primary, size) else size)
                        file.hashes.forEach { (algorithm, hash) -> Text("$algorithm  $hash", style = MaterialTheme.typography.bodySmall) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { select(file, addToQueue = false) }, enabled = !busy) {
                                Text(stringResource(R.string.action_download))
                            }
                            val queued = file.url in queuedUrls
                            OutlinedButton(onClick = { select(file, addToQueue = true) }, enabled = !busy && !queued) {
                                Text(stringResource(if (queued) R.string.queue_added else R.string.queue_add))
                            }
                        }
                    }
                }
            }
            if (version.dependencies.isNotEmpty()) item { Text(stringResource(R.string.dependencies), style = MaterialTheme.typography.titleLarge) }
            items(version.dependencies) { dependency ->
                val projectId = dependency.projectId
                val versionId = dependency.versionId
                val req = when {
                    projectId != null -> Request("v2/project/$projectId")
                    versionId != null -> Request("v2/version/$versionId")
                    else -> null
                }
                if (req != null) {
                    Loaded(vm, req) { item ->
                        ListItem(headlineContent = { Text(item.obj().string(if (projectId != null) "title" else "name")) },
                            supportingContent = { Text(enumText(dependency.type)) }, modifier = Modifier.clickable {
                                if (projectId != null) open("project/$projectId") else open("version/$versionId")
                            })
                    }
                } else Text("${enumText(dependency.type)} · ${dependency.filename.orEmpty()}")
            }
            item { Markdown(version.changelog.orEmpty(), link) }
        }
        selected?.let { selection ->
            AlertDialog(onDismissRequest = { selected = null },
                title = { Text(stringResource(R.string.dependency_dialog_title)) },
                text = { Text(stringResource(R.string.dependency_dialog_text)) },
                confirmButton = { TextButton(onClick = {
                    selected = null
                    submit(selection, includeDependencies = true)
                }) { Text(stringResource(R.string.action_include)) } },
                dismissButton = { TextButton(onClick = {
                    selected = null
                    submit(selection, includeDependencies = false)
                }) { Text(stringResource(R.string.file_only)) } },
            )
        }
        if (report) ReportDialog(vm, "version", version.id) { report = false }
    }
}

private data class DownloadSelection(val file: ReleaseFile, val addToQueue: Boolean)

@Composable
private fun GalleryOverlay(images: List<GalleryImage>, start: Int, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            val pager = rememberPagerState(initialPage = start) { images.size }
            Column(Modifier.fillMaxSize()) {
                TextButton(onClick = close) { Text(stringResource(R.string.gallery_close_counter, pager.currentPage + 1, images.size)) }
                HorizontalPager(pager, Modifier.weight(1f)) { index ->
                    val image = images[index]
                    var scale by remember { mutableFloatStateOf(1f) }
                    var x by remember { mutableFloatStateOf(0f) }
                    var y by remember { mutableFloatStateOf(0f) }
                    val transform = rememberTransformableState { zoom, pan, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        x = if (scale == 1f) 0f else x + pan.x
                        y = if (scale == 1f) 0f else y + pan.y
                    }
                    Column(Modifier.fillMaxSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        AsyncImage(image.url, image.title, Modifier.weight(1f).fillMaxWidth()
                            .transformable(transform, canPan = { scale > 1f })
                            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = x; translationY = y },
                            contentScale = ContentScale.Fit)
                        image.title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                        image.description?.let { Text(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrDialog(url: String, close: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, url) {
        value = withContext(Dispatchers.Default) {
            val bits = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 448, 448)
            val pixels = IntArray(448 * 448) { index -> if (bits.get(index % 448, index / 448)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
            android.graphics.Bitmap.createBitmap(pixels, 448, 448, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.qr_title)) },
        text = { image?.let { androidx.compose.foundation.Image(it, stringResource(R.string.qr_description, url), Modifier.fillMaxWidth().aspectRatio(1f)) } ?: Loading() },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_done)) } })
}
