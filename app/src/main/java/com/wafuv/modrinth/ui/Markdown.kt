package com.wafuv.modrinth.ui

import android.graphics.drawable.Drawable
import android.text.SpannableString
import android.widget.TextView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.wafuv.modrinth.R
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.image.AsyncDrawable
import io.noties.markwon.image.AsyncDrawableLoader
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private class InlineImages(private val view: TextView, private val scope: CoroutineScope) : AsyncDrawableLoader() {
    private val jobs = mutableMapOf<AsyncDrawable, Job>()
    override fun load(drawable: AsyncDrawable) {
        if (jobs[drawable]?.isActive == true || !drawable.destination.startsWith("https://")) return
        jobs[drawable] = scope.launch {
            try {
                val size = view.width.takeIf { it > 0 }?.coerceAtMost(1000) ?: 1000
                val request = ImageRequest.Builder(view.context).data(drawable.destination).size(size).build()
                val result = SingletonImageLoader.get(view.context).execute(request)
                if (result is SuccessResult && drawable.isAttached) {
                    drawable.setResult(result.image.asDrawable(view.resources))
                }
            } finally {
                jobs.remove(drawable)
            }
        }
    }

    override fun cancel(drawable: AsyncDrawable) { jobs.remove(drawable)?.cancel() }
    override fun placeholder(drawable: AsyncDrawable): Drawable? = null
}

private val disclosure = Regex("""<details[^>]*>\s*<summary[^>]*>(.*?)</summary>(.*?)</details>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val youtube = Regex("""<iframe[^>]+src=["'](https://(?:www\.)?youtube(?:-nocookie)?\.com/embed/[^"']+)["'][^>]*>\s*</iframe>""",
    RegexOption.IGNORE_CASE)
private val htmlTag = Regex("<[^>]+>")

private class MarkdownRender(val markwon: Markwon) {
    val lock = Mutex()
    var source: String? = null
    var job: Job? = null
}

@Composable
fun Markdown(source: String, link: (String) -> Unit) {
    val parts = remember(source) {
        val normalized = youtube.replace(source) { match -> "[YouTube](${match.groupValues[1]})" }
        buildList {
            var start = 0
            disclosure.findAll(normalized).forEach { match ->
                if (match.range.first > start) add(null to normalized.substring(start, match.range.first))
                add(match.groupValues[1] to match.groupValues[2].trim())
                start = match.range.last + 1
            }
            if (start < normalized.length) add(null to normalized.substring(start))
        }
    }
    parts.forEachIndexed { index, (summary, text) ->
        key(index) {
            if (summary == null) MarkdownText(text, link)
            else {
                var expanded by remember { mutableStateOf(false) }
                TextButton(onClick = { expanded = !expanded }) {
                    AppIcon(if (expanded) R.drawable.ic_expand else R.drawable.ic_forward, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(summary.replace(htmlTag, ""))
                }
                if (expanded) MarkdownText(text, link)
            }
        }
    }
}

@Composable
private fun MarkdownText(source: String, link: (String) -> Unit) {
    val currentLink by rememberUpdatedState(link)
    val scope = rememberCoroutineScope()
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val linkColor = MaterialTheme.colorScheme.primary.toArgb()
    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { context ->
            TextView(context).apply {
                textSize = 16f
                setLineSpacing(3f, 1f)
                val loader = InlineImages(this, scope)
                val markwon = Markwon.builder(context).usePlugin(HtmlPlugin.create())
                    .usePlugin(object : AbstractMarkwonPlugin() {
                        override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                            builder.asyncDrawableLoader(loader)
                            builder.linkResolver { _, url ->
                                val resolved = if (url.startsWith("/") && !url.startsWith("//")) "https://modrinth.com$url" else url
                                currentLink(resolved)
                            }
                        }
                    }).build()
                tag = MarkdownRender(markwon)
            }
        },
        update = { view ->
            view.setTextColor(textColor)
            view.setLinkTextColor(linkColor)
            val render = view.tag as MarkdownRender
            if (render.source != source) {
                render.source = source
                render.job?.cancel()
                render.job = scope.launch {
                    val styled = try {
                        withContext(Dispatchers.Default) {
                            render.lock.withLock { render.markwon.toMarkdown(source) }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: RuntimeException) {
                        SpannableString(source)
                    }
                    render.markwon.setParsedMarkdown(view, styled)
                }
            }
        },
    )
}
