package com.wafuv.modrinth.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
        val labels = listOf(tr("Description", "Описание"), tr("Gallery", "Галерея"), tr("Changelog", "Изменения"),
            tr("Versions", "Версии"), tr("Details", "Детали"))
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
                    Button(onClick = { tab = 3 }) { Text(tr("Download", "Скачать")) }
                    OutlinedButton(onClick = {
                        vm.action {
                            if (saved) vm.local.removeBookmark(project.id)
                            else vm.local.bookmark(Bookmark(project.id, project.title, project.description, project.icon))
                        }
                    }) { Text(if (saved) tr("★ Saved", "★ Сохранено") else tr("☆ Save", "☆ Сохранить")) }
                    TextButton(onClick = { shareText(context, project.shareUrl) }) { Text(tr("Share", "Поделиться")) }
                    TextButton(onClick = { qr = true }) { Text("QR") }
                    if (!private) TextButton(onClick = { watch = true }) { Text(tr("Track updates", "Следить за обновлениями")) }
                    if (signedIn) {
                        FollowProject(vm, project.id)
                        TextButton(onClick = { collection = true }) { Text(tr("Add to collection", "В коллекцию")) }
                        TextButton(onClick = { report = true }) { Text(tr("Report", "Пожаловаться")) }
                    }
                    if (private) {
                        TextButton(onClick = { open("editor/${project.id}") }) { Text(tr("Edit", "Редактировать")) }
                        data.obj().string("thread_id").takeIf(String::isNotBlank)?.let { thread ->
                            TextButton(onClick = { open("thread/$thread") }) { Text(tr("Moderation", "Модерация")) }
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
                    if (project.gallery.isEmpty()) item { Text(tr("The gallery is empty.", "Галерея пуста.")) }
                    items(project.gallery.chunked(2).withIndex().toList()) { (row, images) ->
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
                2, 3 -> item { ProjectVersions(vm, versionRoute, tab == 2, open, link) }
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
    Text(tr("Compatibility", "Совместимость"), style = MaterialTheme.typography.titleLarge)
    Text(project.loaders.joinToString(" · "))
    Text(project.gameVersions.joinToString(", "))
    Text(tr("Client", "Клиент") + " • ${project.client}    " + tr("Server", "Сервер") + " • ${project.server}")
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (listOf(tr("Issues", "Ошибки") to project.issues, tr("Source", "Исходники") to project.source,
            "Wiki" to project.wiki, "Discord" to project.discord) +
            project.donations.orEmpty().map { it.platform to it.url }).forEach { (label, url) ->
            if (!url.isNullOrBlank()) AssistChip(onClick = { link(url) }, label = { Text(label) })
        }
    }
    Text(tr("License", "Лицензия") + " • " + project.license?.name.orEmpty())
    project.license?.url?.let { TextButton(onClick = { link(it) }) { Text(project.license.id) } }
    Text(tr("Published", "Опубликован") + " • ${project.published.shortDate()}")
    Text(tr("Updated", "Обновлён") + " • ${project.updated.shortDate()}")
    Text("ID • ${project.id}")
    Text(tr("Team", "Команда"), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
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

@Composable
private fun ProjectVersions(vm: ResourceViewModel, request: Request, changelog: Boolean, open: (String) -> Unit, link: (String) -> Unit) {
    Loaded(vm, request) { data ->
        val versions = remember(data) { data.arr().map { vm.repository.json.decodeFromJsonElement<Version>(it) } }
        var search by rememberSaveable { mutableStateOf("") }
        var type by rememberSaveable { mutableStateOf("") }
        var game by rememberSaveable { mutableStateOf("") }
        var loader by rememberSaveable { mutableStateOf("") }
        var count by rememberSaveable { mutableIntStateOf(20) }
        var compare by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
        var fullCompare by rememberSaveable { mutableStateOf(false) }
        if (!changelog) {
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr("Find a version", "Поиск версии")) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionMenu(tr("Game version", "Версия игры"), game, versions.flatMap { it.gameVersions }.distinct()) { game = it }
                OptionMenu(tr("Loader", "Загрузчик"), loader, versions.flatMap { it.loaders }.distinct()) { loader = it }
                OptionMenu(tr("Release type", "Тип релиза"), type, listOf("release", "beta", "alpha")) { type = it }
                TextButton(onClick = { fullCompare = true }, enabled = compare.size == 2) {
                    Text(tr("Compare", "Сравнить") + " (${compare.size}/2)")
                }
            }
        }
        val filtered = versions.filter { version ->
            changelog || ((type == "" || type == version.type) && (game == "" || game in version.gameVersions) &&
                (loader == "" || loader in version.loaders) && (version.name.contains(search, true) || version.number.contains(search, true)))
        }
        if (filtered.isEmpty()) Text(tr("No versions found.", "Версии не найдены."), Modifier.padding(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            filtered.take(count).forEach { version ->
                val route = if (request.private) "privateVersion" else "version"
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
        if (filtered.size > count) TextButton(onClick = { count += 20 }) { Text(tr("Show more", "Показать ещё")) }
        if (fullCompare) AlertDialog(
            onDismissRequest = { fullCompare = false }, title = { Text(tr("Compare versions", "Сравнение версий")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                versions.filter { it.id in compare }.forEach { version ->
                    Text(version.name, style = MaterialTheme.typography.titleMedium)
                    Text("${version.type} · ${version.date.shortDate()}\n${version.gameVersions.joinToString()}\n${version.loaders.joinToString()}")
                    Markdown(version.changelog.orEmpty(), link)
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                }
            } },
            confirmButton = { TextButton(onClick = { fullCompare = false }) { Text(tr("Done", "Готово")) } },
        )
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
                DropdownMenuItem(text = { Text(it.ifBlank { tr("Any", "Любой") }) },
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
                TextButton(onClick = { open("project/${version.projectId}") }) { Text(tr("Open project", "Открыть проект")) }
                if (signedIn) TextButton(onClick = { report = true }) { Text(tr("Report version", "Пожаловаться на версию")) }
                ActionStatus(vm)
            }
            items(version.files, key = { it.filename }) { file ->
                Card {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(file.filename, style = MaterialTheme.typography.titleMedium)
                        Text(android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size) +
                            if (file.primary) " · " + tr("Primary", "Основной") else "")
                        file.hashes.forEach { (algorithm, hash) -> Text("$algorithm  $hash", style = MaterialTheme.typography.bodySmall) }
                        Button(onClick = { selected = file }) { Text(tr("Download", "Скачать")) }
                    }
                }
            }
            if (version.dependencies.isNotEmpty()) item { Text(tr("Dependencies", "Зависимости"), style = MaterialTheme.typography.titleLarge) }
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
                    title = { Text(tr("Download dependencies?", "Скачать зависимости?")) },
                    text = { Text(tr("Include compatible required dependencies.", "Включить совместимые обязательные зависимости.")) },
                    confirmButton = { TextButton(onClick = {
                        vm.action { vm.transfers.enqueueVersion(version, file, true) }; dismiss()
                    }) { Text(tr("Include", "Включить")) } },
                    dismissButton = { TextButton(onClick = {
                        vm.action { vm.transfers.enqueueVersion(version, file, false) }; dismiss()
                    }) { Text(tr("File only", "Только файл")) } },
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
                TextButton(onClick = close) { Text(tr("Close", "Закрыть") + "  ·  ${pager.currentPage + 1}/${images.size}") }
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
    AlertDialog(onDismissRequest = close, title = { Text(tr("Project QR code", "QR-код проекта")) },
        text = { image?.let { androidx.compose.foundation.Image(it, url, Modifier.fillMaxWidth().aspectRatio(1f)) } ?: Loading() },
        confirmButton = { TextButton(onClick = close) { Text(tr("Done", "Готово")) } })
}
