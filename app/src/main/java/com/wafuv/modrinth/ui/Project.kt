package com.wafuv.modrinth.ui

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
        val labels = listOf("Description", "Gallery", "Changelog", "Versions", "Details")
        val versionItems = if (tab in 2..3) projectVersionItems(vm, versionRoute, tab == 2, open, link) else null
        val galleryRows = remember(project.gallery) { project.gallery.chunked(2) }
        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                    Avatar(project.icon, project.title, 76)
                    Column {
                        Text(typeName(project.type), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        Text(project.title, style = MaterialTheme.typography.headlineMedium)
                        Text("↓ ${project.downloads.formatted()}   ♡ ${project.followers.formatted()}   ·   ${project.status}")
                    }
                }
            }
            item { Text(project.description, style = MaterialTheme.typography.bodyLarge) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Button(onClick = { tab = 3 }) { Text("Download") }
                    OutlinedButton(onClick = {
                        vm.action {
                            if (saved) vm.local.removeBookmark(project.id)
                            else vm.local.bookmark(Bookmark(project.id, project.title, project.description, project.icon))
                        }
                    }) { Text(if (saved) "★ Saved" else "☆ Save") }
                    TextButton(onClick = { shareText(context, project.shareUrl) }) { Text("Share") }
                    TextButton(onClick = { qr = true }) { Text("QR") }
                    if (!private) TextButton(onClick = { watch = true }) { Text("Track updates") }
                    if (signedIn) {
                        FollowProject(vm, project.id)
                        TextButton(onClick = { collection = true }) { Text("Add to collection") }
                        TextButton(onClick = { report = true }) { Text("Report") }
                    }
                    if (private) {
                        TextButton(onClick = { open("editor/${project.id}") }) { Text("Edit") }
                        data.obj().string("thread_id").takeIf(String::isNotBlank)?.let { thread ->
                            TextButton(onClick = { open("thread/$thread") }) { Text("Moderation") }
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
                    if (project.gallery.isEmpty()) item { Text("The gallery is empty.") }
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
                                    Text(listOfNotNull(image.title, if (image.featured) "★" else null).joinToString(" "),
                                        Modifier.padding(8.dp))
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
private fun Details(vm: ResourceViewModel, project: Project, open: (String) -> Unit, link: (String) -> Unit) {
    Text("Compatibility", style = MaterialTheme.typography.titleLarge)
    Text(project.loaders.joinToString(" · "))
    Text(project.gameVersions.joinToString(", "))
    Text("Client" + " • ${project.client}    " + "Server" + " • ${project.server}")
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (listOf("Issues" to project.issues, "Source" to project.source,
            "Wiki" to project.wiki, "Discord" to project.discord) +
            project.donations.orEmpty().map { it.platform to it.url }).forEach { (label, url) ->
            if (!url.isNullOrBlank()) AssistChip(onClick = { link(url) }, label = { Text(label) })
        }
    }
    Text("License" + " • " + project.license?.name.orEmpty())
    project.license?.url?.let { TextButton(onClick = { link(it) }) { Text(project.license.id) } }
    Text("Published" + " • ${project.published.shortDate()}")
    Text("Updated" + " • ${project.updated.shortDate()}")
    Text("ID • ${project.id}")
    Text("Team", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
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
            onDismissRequest = { fullCompare = false }, title = { Text("Compare versions") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                catalog.versions.filter { it.id in compare }.forEach { version ->
                    Text(version.name, style = MaterialTheme.typography.titleMedium)
                    Text("${version.type} · ${version.date.shortDate()}\n${version.gameVersions.joinToString()}\n${version.loaders.joinToString()}")
                    Markdown(version.changelog.orEmpty(), link)
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                }
            } },
            confirmButton = { TextButton(onClick = { fullCompare = false }) { Text("Done") } },
        )
    }

    val route = if (request.private) "privateVersion" else "version"
    val rowType = if (changelog) "changelog" else "version"
    return {
        if (!changelog) item(key = "version-filters", contentType = "version-filters") {
            Column {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Find a version") })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptionMenu("Game version", game, catalog.gameVersions) { game = it }
                    OptionMenu("Loader", loader, catalog.loaders) { loader = it }
                    OptionMenu("Release type", releaseType, listOf("release", "beta", "alpha")) { releaseType = it }
                    TextButton(onClick = { fullCompare = true }, enabled = compare.size == 2) {
                        Text("Compare (${compare.size}/2)")
                    }
                }
            }
        }
        if (filtered.isEmpty()) item(key = "version-empty") {
            Text("No versions found.", Modifier.padding(8.dp))
        }
        items(filtered, key = { "$rowType/${it.id}" }, contentType = { rowType }) { version ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ListItem(
                        headlineContent = { Text(version.name) },
                        supportingContent = { Text("${version.number} · ${version.type} · ${version.date.shortDate()}\n${version.loaders.joinToString()}") },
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
        OutlinedButton(onClick = { expanded = true }) { Text(value.ifBlank { title } + " ▾") }
        DropdownMenu(expanded, { expanded = false }) {
            (if (allowClear) listOf("") + options else options).distinct().forEach {
                DropdownMenuItem(text = { Text(it.ifBlank { "Any" }) },
                    onClick = { change(it); expanded = false })
            }
        }
    }
}

@Composable
fun VersionScreen(vm: ResourceViewModel, endpoint: String, open: (String) -> Unit, link: (String) -> Unit, private: Boolean = false) {
    Loaded(vm, Request(endpoint, private)) { data ->
        val version = remember(data) { vm.repository.json.decodeFromJsonElement<Version>(data) }
        var selected by remember { mutableStateOf<ReleaseFile?>(null) }
        var report by rememberSaveable { mutableStateOf(false) }
        val signedIn by vm.signedIn.collectAsStateWithLifecycle()
        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(version.name, style = MaterialTheme.typography.headlineMedium)
                Text("${version.number} · ${version.type} · ${version.date.shortDate()} · ↓ ${version.downloads.formatted()}")
                Text(version.gameVersions.joinToString() + "  •  " + version.loaders.joinToString())
                TextButton(onClick = { open("project/${version.projectId}") }) { Text("Open project") }
                if (signedIn) TextButton(onClick = { report = true }) { Text("Report version") }
                ActionStatus(vm)
            }
            items(version.files, key = { it.filename }) { file ->
                Card {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(file.filename, style = MaterialTheme.typography.titleMedium)
                        Text(android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size) +
                            if (file.primary) " · " + "Primary" else "")
                        file.hashes.forEach { (algorithm, hash) -> Text("$algorithm  $hash", style = MaterialTheme.typography.bodySmall) }
                        Button(onClick = { selected = file }) { Text("Download") }
                    }
                }
            }
            if (version.dependencies.isNotEmpty()) item { Text("Dependencies", style = MaterialTheme.typography.titleLarge) }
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
                            supportingContent = { Text(dependency.type) }, modifier = Modifier.clickable {
                                if (projectId != null) open("project/$projectId") else open("version/$versionId")
                            })
                    }
                } else Text("${dependency.type} · ${dependency.filename.orEmpty()}")
            }
            item { Markdown(version.changelog.orEmpty(), link) }
        }
        selected?.let { file ->
            val dismiss = { selected = null }
            if (version.dependencies.any { it.type == "required" }) {
                AlertDialog(onDismissRequest = dismiss,
                    title = { Text("Download dependencies?") },
                    text = { Text("Include compatible required dependencies.") },
                    confirmButton = { TextButton(onClick = {
                        vm.action { vm.transfers.enqueueVersion(version, file, true) }; dismiss()
                    }) { Text("Include") } },
                    dismissButton = { TextButton(onClick = {
                        vm.action { vm.transfers.enqueueVersion(version, file, false) }; dismiss()
                    }) { Text("File only") } },
                )
            } else {
                LaunchedEffect(file) { vm.action { vm.transfers.enqueueVersion(version, file, false) }; dismiss() }
            }
        }
        if (report) ReportDialog(vm, "version", version.id) { report = false }
    }
}

@Composable
private fun GalleryOverlay(images: List<GalleryImage>, start: Int, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            val pager = rememberPagerState(initialPage = start) { images.size }
            Column(Modifier.fillMaxSize()) {
                TextButton(onClick = close) { Text("Close" + "  ·  ${pager.currentPage + 1}/${images.size}") }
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
    AlertDialog(onDismissRequest = close, title = { Text("Project QR code") },
        text = { image?.let { androidx.compose.foundation.Image(it, url, Modifier.fillMaxWidth().aspectRatio(1f)) } ?: Loading() },
        confirmButton = { TextButton(onClick = close) { Text("Done") } })
}
