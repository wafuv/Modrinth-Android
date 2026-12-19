package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.wafuv.modrinth.data.*
import com.wafuv.modrinth.domain.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val search: SearchProjects,
    private val repository: ModrinthRepository,
    private val local: LocalStore,
    private val settings: AppSettings,
) : ViewModel() {
    val query = MutableStateFlow("")
    val filters = MutableStateFlow(Filters())
    val history = local.history()
    val presets = local.presets()
    val results = combine(query.debounce { if (it.isBlank()) 0L else 350L }, filters) { q, f ->
        q.trim() to f.copy(snapshots = false)
    }.distinctUntilChanged().flatMapLatest { (q, f) -> search(q, f) }.cachedIn(viewModelScope)
    val metadata = MutableStateFlow<Map<String, List<Pair<String, String>>>>(emptyMap())
    val metadataError = MutableStateFlow<Throwable?>(null)

    init {
        viewModelScope.launch {
            val raw = settings.observe("catalogFilters").first()
            val restored = runCatching { repository.json.decodeFromString<Filters>(raw) }.getOrDefault(Filters())
            filters.value = restored
            filters.drop(1).collect { settings.set("catalogFilters", repository.json.encodeToString(Filters.serializer(), it)) }
        }
    }

    fun rememberSearch() {
        val text = query.value.trim()
        if (text.isNotBlank()) viewModelScope.launch {
            local.remember(QueryEntry(text, System.currentTimeMillis()))
            local.trimHistory()
        }
    }

    fun loadTags() {
        if (metadata.value.isNotEmpty()) return
        viewModelScope.launch {
            metadataError.value = null
            try {
                metadata.value = coroutineScope {
                    val versions = async { tags("game_version", "version", "version_type") }
                    val loaders = async { tags("loader", "name", "supported_project_types") }
                    val categories = async { tags("category", "name", "project_type") }
                    mapOf("versions" to versions.await(), "loaders" to loaders.await(), "categories" to categories.await())
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                metadataError.value = error
            }
        }
    }

    private suspend fun tags(route: String, id: String, detail: String) =
        repository.get("v2/tag/$route").arr().map { entry ->
            val item = entry.obj()
            item.string(id) to (item.string(detail).ifEmpty { item.strings(detail).joinToString(",") })
        }.filter { it.first.isNotBlank() }

    fun applyPreset(preset: FilterPreset) {
        filters.value = repository.json.decodeFromString<Filters>(preset.filters)
    }
    fun savePreset(name: String) = viewModelScope.launch {
        local.savePreset(FilterPreset(name.trim(), repository.json.encodeToString(Filters.serializer(), filters.value)))
    }
    fun removePreset(name: String) = viewModelScope.launch { local.removePreset(name) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Discover(vm: DiscoverViewModel, open: (String) -> Unit) {
    var filterOpen by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 900.dp
        Row(Modifier.fillMaxSize()) {
            if (filterOpen && wide) {
                Surface(Modifier.width(310.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
                    FilterPanel(vm) { filterOpen = false }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                DiscoverControls(vm) { filterOpen = !filterOpen }
                DiscoverResults(vm, open, Modifier.weight(1f))
            }
        }
        if (filterOpen && !wide) {
            ModalBottomSheet(onDismissRequest = { filterOpen = false }) { FilterPanel(vm) { filterOpen = false } }
        }
    }
}

@Composable
private fun DiscoverControls(vm: DiscoverViewModel, toggleFilters: () -> Unit) {
    val query by vm.query.collectAsStateWithLifecycle()
    val filters by vm.filters.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle(emptyList())
    var orderOpen by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.nav_discover), style = MaterialTheme.typography.headlineLarge)
        OutlinedTextField(
            query, { vm.query.value = it }, Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.search_placeholder)) },
            shape = RoundedCornerShape(17.dp), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.rememberSearch(); focus.clearFocus() }),
            trailingIcon = {
                if (query.isNotEmpty()) TextButton(onClick = { vm.query.value = "" }) { Text("×") }
            },
        )
        val suggestions = remember(history, query) {
            history.filter { it.query != query && it.query.startsWith(query, ignoreCase = true) }
        }
        if (suggestions.isNotEmpty() && query.length < 28) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(suggestions, key = { it.query }) { entry ->
                    SuggestionChip(onClick = { vm.query.value = entry.query; vm.rememberSearch(); focus.clearFocus() },
                        label = { Text(entry.query) })
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("") + projectTypes, key = { it }) { type ->
                FilterChip(filters.type == type, { vm.filters.value = filters.copy(type = type) },
                    label = { Text(typeName(type)) })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = toggleFilters) { Text(stringResource(R.string.filters)) }
            Box {
                TextButton(onClick = { orderOpen = true }) {
                    Text(orderName(filters.order))
                    Spacer(Modifier.width(4.dp))
                    AppIcon(R.drawable.ic_expand, Modifier.size(18.dp))
                }
                DropdownMenu(orderOpen, { orderOpen = false }) {
                    searchOrders.forEach { order ->
                        DropdownMenuItem(text = { Text(orderName(order)) }, onClick = {
                            vm.filters.value = filters.copy(order = order)
                            orderOpen = false
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverResults(vm: DiscoverViewModel, open: (String) -> Unit, modifier: Modifier) {
    val hits = vm.results.collectAsLazyPagingItems()
    LazyVerticalGrid(columns = GridCells.Adaptive(315.dp), modifier = modifier,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (val state = hits.loadState.refresh) {
            is LoadState.Loading -> items(4, contentType = { "placeholder" }) {
                Box(Modifier.fillMaxWidth().height(134.dp).background(
                    MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(13.dp)))
            }
            is LoadState.Error -> item(span = { GridItemSpan(maxLineSpan) }) { Failure(state.error, hits::retry) }
            else -> if (hits.itemCount == 0) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.discover_empty), Modifier.padding(12.dp))
            }
        }
        items(hits.itemCount, key = hits.itemKey { it.id }, contentType = { "project" }) { index ->
            val hit = hits[index] ?: return@items
            val tags = remember(hit) { hit.displayCategories.ifEmpty { hit.categories }.take(4) + hit.versions.takeLast(1) }
            ProjectTile(hit.title, hit.description, hit.icon, {
                vm.rememberSearch()
                open("project/${hit.id}")
            }, hit.author, tags) {
                ProjectStatistics(hit.downloads, hit.follows, hit.updated.shortDate())
            }
        }
        when (val state = hits.loadState.append) {
            is LoadState.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
            is LoadState.Error -> item(span = { GridItemSpan(maxLineSpan) }) { Failure(state.error, hits::retry) }
            else -> Unit
        }
    }
}

@Composable
private fun orderName(order: String) = when (order) {
    "downloads" -> stringResource(R.string.order_downloads)
    "follows" -> stringResource(R.string.order_follows)
    "newest" -> stringResource(R.string.order_newest)
    "updated" -> stringResource(R.string.order_updated)
    else -> stringResource(R.string.order_relevance)
}

@Composable
private fun FilterPanel(vm: DiscoverViewModel, close: () -> Unit) {
    val data by vm.metadata.collectAsStateWithLifecycle()
    val error by vm.metadataError.collectAsStateWithLifecycle()
    val filters by vm.filters.collectAsStateWithLifecycle()
    val presets by vm.presets.collectAsStateWithLifecycle(emptyList())
    var name by rememberSaveable { mutableStateOf("") }
    var versionSearch by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.loadTags() }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.filters), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { vm.filters.value = Filters(type = filters.type, order = filters.order) }) {
                    Text(stringResource(R.string.action_reset))
                }
                Button(onClick = close) { Text(stringResource(R.string.action_done)) }
            }
        }
        if (error != null) item { Failure(requireNotNull(error), vm::loadTags) }
        else if (data.isEmpty()) item { Loading() }
        item {
            Toggle(stringResource(R.string.filter_snapshots), filters.snapshots) { vm.filters.value = filters.copy(snapshots = it) }
            OutlinedTextField(versionSearch, { versionSearch = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.game_version)) })
            Chips(data["versions"].orEmpty().filter {
                (filters.snapshots || it.second == "release") && it.first.contains(versionSearch, true)
            }.map { it.first }.take(30), filters.versions) { vm.filters.value = filters.copy(versions = it) }
        }
        item {
            Text(stringResource(R.string.filter_loaders), style = MaterialTheme.typography.titleSmall)
            Chips(data["loaders"].orEmpty().filter { filters.type.isEmpty() || filters.type in it.second.split(",") }
                .map { it.first }, filters.loaders) { vm.filters.value = filters.copy(loaders = it) }
        }
        val categories = data["categories"].orEmpty().filter { filters.type.isEmpty() || it.second == filters.type }
            .map { it.first }.distinct()
        item {
            Text(stringResource(R.string.filter_categories), style = MaterialTheme.typography.titleSmall)
            Chips(categories, filters.categories) { vm.filters.value = filters.copy(categories = it, excluded = filters.excluded - it) }
        }
        item {
            Text(stringResource(R.string.filter_exclude_categories), style = MaterialTheme.typography.titleSmall)
            Chips(categories, filters.excluded) { vm.filters.value = filters.copy(excluded = it, categories = filters.categories - it) }
        }
        item {
            val sides = listOf("required", "optional", "unsupported")
            Text(stringResource(R.string.filter_client_env), style = MaterialTheme.typography.titleSmall)
            OptionMenu(stringResource(R.string.filter_client_support), filters.client, sides) { vm.filters.value = filters.copy(client = it) }
            Text(stringResource(R.string.filter_server_env), style = MaterialTheme.typography.titleSmall)
            OptionMenu(stringResource(R.string.filter_server_support), filters.server, sides) { vm.filters.value = filters.copy(server = it) }
            OutlinedTextField(filters.license, { vm.filters.value = filters.copy(license = it.trim()) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.filter_license)) })
            Toggle(stringResource(R.string.filter_open_source), filters.openSource) { vm.filters.value = filters.copy(openSource = it) }
            Toggle(stringResource(R.string.filter_has_gallery), filters.gallery) { vm.filters.value = filters.copy(gallery = it) }
        }
        item {
            Text(stringResource(R.string.filter_presets), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.filter_preset_name)) })
            TextButton(onClick = { vm.savePreset(name); name = "" }, enabled = name.isNotBlank()) { Text(stringResource(R.string.action_save)) }
        }
        items(presets, key = { it.name }) { preset ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SuggestionChip(onClick = { vm.applyPreset(preset) }, label = { Text(preset.name) })
                TextButton(onClick = { vm.removePreset(preset.name) }) { Text(stringResource(R.string.action_delete)) }
            }
        }
    }
}

@Composable
fun Chips(values: List<String>, selected: Set<String>, changed: (Set<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (selected.filter { it.isNotBlank() } + values).distinct().forEach { value ->
            FilterChip(value in selected,
                { changed(if (value in selected) selected - value else selected + value) },
                label = { Text(value.titleCase()) })
        }
    }
}

@Composable
fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change)
    }
}
