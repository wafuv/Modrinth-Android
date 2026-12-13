package com.wafuv.modrinth.domain

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.wafuv.modrinth.data.ModrinthRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.decodeFromJsonElement

class SearchProjects @Inject constructor(private val repository: ModrinthRepository) {
    operator fun invoke(query: String, filters: Filters) =
        Pager(PagingConfig(pageSize = PAGE_SIZE, initialLoadSize = PAGE_SIZE, enablePlaceholders = false)) {
            object : PagingSource<Int, Hit>() {
                override fun getRefreshKey(state: PagingState<Int, Hit>): Int? = null

                override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Hit> {
                    return try {
                        val start = params.key ?: 0
                        var offset = start
                        val items = mutableListOf<Hit>()
                        var more: Boolean
                        do {
                            val data = repository.get("v2/search", mapOf(
                                "query" to query, "facets" to filters.facets(), "index" to filters.order,
                                "limit" to PAGE_SIZE.toString(), "offset" to offset.toString(),
                            ))
                            val page = repository.json.decodeFromJsonElement<SearchPage>(data)
                            items += page.hits.filter { !filters.gallery || it.gallery.isNotEmpty() }
                            offset += page.hits.size
                            more = page.hits.isNotEmpty() && offset < page.total
                        } while (items.isEmpty() && more)
                        LoadResult.Page(items, null, offset.takeIf { more })
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        LoadResult.Error(error)
                    }
                }
            }
        }.flow

    private companion object { const val PAGE_SIZE = 24 }
}
