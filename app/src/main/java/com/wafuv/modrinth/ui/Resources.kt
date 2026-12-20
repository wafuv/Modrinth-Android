package com.wafuv.modrinth.ui

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.wafuv.modrinth.data.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

sealed interface Remote {
    data object Loading : Remote
    data class Data(val value: JsonElement) : Remote
    data class Error(val error: Throwable) : Remote
}

data class Request(val path: String, val private: Boolean = false, val query: Map<String, String> = emptyMap())

@HiltViewModel
class ResourceViewModel @Inject constructor(
    val repository: ModrinthRepository,
    val local: LocalStore,
    val vault: TokenVault,
    val settings: AppSettings,
    val news: NewsRepository,
    val transfers: TransferController,
    val modLists: ModLists,
) : ViewModel() {
    private val responses = mutableMapOf<Request, MutableStateFlow<Remote>>()
    val signedIn = vault.signedIn
    val bookmarks = local.bookmarks()
    val actionError = MutableStateFlow<Throwable?>(null)
    val actionBusy = MutableStateFlow(false)
    val modListPreview = MutableStateFlow<ModListPreview?>(null)
    val modListLink = MutableStateFlow<String?>(null)
    val modListImported = MutableStateFlow(false)

    init { viewModelScope.launch { vault.refresh() } }

    fun observe(request: Request): StateFlow<Remote> =
        responses.getOrPut(request) { MutableStateFlow(Remote.Loading) }

    fun load(request: Request, force: Boolean = false) {
        val state = responses.getOrPut(request) { MutableStateFlow(Remote.Loading) }
        if (!force && !request.private && state.value is Remote.Data) return
        viewModelScope.launch {
            if (state.value !is Remote.Data) state.value = Remote.Loading
            try {
                state.value = Remote.Data(repository.get(request.path, request.query, request.private, force))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.value = Remote.Error(error)
            }
        }
    }

    fun clearPrivateState() {
        responses.filterKeys { it.private }.values.forEach { it.value = Remote.Loading }
        responses.keys.removeAll { it.private }
    }

    fun action(block: suspend () -> Unit) {
        if (actionBusy.value) return
        actionBusy.value = true
        actionError.value = null
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                actionError.value = error
            } finally {
                actionBusy.value = false
            }
        }
    }
}

@Composable
fun remoteState(vm: ResourceViewModel, request: Request): Remote {
    val flow = remember(vm, request) { vm.observe(request) }
    val state by flow.collectAsStateWithLifecycle()
    LaunchedEffect(vm, request) { vm.load(request) }
    return state
}

@Composable
fun Loaded(vm: ResourceViewModel, request: Request, content: @Composable (JsonElement) -> Unit) {
    when (val result = remoteState(vm, request)) {
        Remote.Loading -> Loading()
        is Remote.Error -> Failure(result.error) { vm.load(request, true) }
        is Remote.Data -> content(result.value)
    }
}
