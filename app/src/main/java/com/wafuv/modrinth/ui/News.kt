package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wafuv.modrinth.data.Article
import kotlinx.coroutines.CancellationException

@Composable
fun NewsScreen(vm: ResourceViewModel, link: (String) -> Unit) {
    var articles by remember { mutableStateOf<List<Article>?>(null) }
    var selected by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    val context = LocalContext.current
    LaunchedEffect(refresh) {
        failure = null
        try {
            articles = vm.news.articles(refresh > 0)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failure = error
        }
    }
    val article = articles?.firstOrNull { it.url == selected }
    if (article != null) {
        ScreenColumn {
            TextButton(onClick = { selected = "" }) { Text(stringResource(R.string.news_all)) }
            Text(article.title, style = MaterialTheme.typography.headlineMedium)
            Text(article.date, style = MaterialTheme.typography.labelMedium)
            Markdown(article.body.ifBlank { article.summary }, link)
            TextButton(onClick = { shareText(context, article.url) }) { Text(stringResource(R.string.action_share)) }
        }
    } else {
        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(stringResource(R.string.news_title), style = MaterialTheme.typography.headlineLarge)
                TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.action_refresh)) }
                val error = failure
                if (error != null) Failure(error) { refresh++ }
                else if (articles == null) Loading()
                else if (articles.orEmpty().isEmpty()) Text(stringResource(R.string.news_empty))
            }
            items(articles.orEmpty(), key = { it.url }) { item ->
                ProjectTile(item.title, item.summary, null, { selected = item.url }) {
                    if (item.date.isNotBlank()) Text(item.date)
                }
            }
        }
    }
}
