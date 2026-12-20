package com.wafuv.modrinth.ui

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.Spanned
import android.text.SpannableString
import android.text.style.TypefaceSpan
import android.widget.TextView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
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
import io.noties.markwon.MarkwonSpansFactory
import io.noties.markwon.RenderProps
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TableAwareMovementMethod
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.html.HtmlTag
import io.noties.markwon.html.tag.SimpleTagHandler
import io.noties.markwon.image.AsyncDrawable
import io.noties.markwon.image.AsyncDrawableLoader
import io.noties.markwon.image.AsyncDrawableScheduler
import io.noties.markwon.image.ImageSpanFactory
import io.noties.markwon.movement.MovementMethodPlugin
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Node
import org.commonmark.parser.Parser

private class InlineImages(private val view: TextView, private val scope: CoroutineScope) : AsyncDrawableLoader() {
    private val jobs = mutableMapOf<AsyncDrawable, Job>()
    override fun load(drawable: AsyncDrawable) {
        if (drawable in jobs) return
        val url = markdownOrigin.resolve(drawable.destination)?.takeIf { it.isHttps } ?: return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val size = view.width.takeIf { it > 0 }?.coerceAtMost(1000) ?: 1000
                val request = ImageRequest.Builder(view.context).data(url.toString()).size(size).build()
                val result = SingletonImageLoader.get(view.context).execute(request)
                if (result is SuccessResult && drawable.isAttached) {
                    val image = result.image.asDrawable(view.resources)
                    drawable.setResult(image)
                    (image as? Animatable)?.start()
                }
            } finally {
                if (jobs[drawable] == currentCoroutineContext()[Job]) jobs.remove(drawable)
            }
        }
        jobs[drawable] = job
        job.start()
    }

    override fun cancel(drawable: AsyncDrawable) { jobs.remove(drawable)?.cancel() }
    override fun placeholder(drawable: AsyncDrawable): Drawable? = null
}

private val markdownOrigin = "https://modrinth.com/".toHttpUrl()
private val disclosure = Regex("""<details[^>]*>\s*<summary[^>]*>(.*?)</summary>(.*?)</details>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val iframe = Regex(
    """<iframe\b[^>]*?\s+src\s*=\s*(["'])(https://[^"']+)\1[^>]*>\s*</iframe\s*>""",
    RegexOption.IGNORE_CASE,
)
private val htmlTag = Regex("<[^>]+>")
private val disallowedHtmlTag = Regex(
    "<(?=/?(?:title|textarea|style|xmp|iframe|noembed|noframes|script|plaintext)(?:\\s|/?>|$))",
    RegexOption.IGNORE_CASE,
)

private class MarkdownRender(val markwon: Markwon) {
    val lock = Mutex()
    var source: String? = null
    var job: Job? = null
}

internal fun markdownBuilder(context: Context, dark: Boolean = false): Markwon.Builder = Markwon.builder(context)
    .usePlugin(HtmlPlugin.create { plugin ->
        plugin.addHandler(object : SimpleTagHandler() {
            override fun supportedTags() = listOf("kbd")
            override fun getSpans(configuration: MarkwonConfiguration, renderProps: RenderProps, tag: HtmlTag) =
                TypefaceSpan("monospace")
        })
    })
    .usePlugin(StrikethroughPlugin.create())
    .usePlugin(TaskListPlugin.create(context))
    .usePlugin(TablePlugin.create(context))
    .usePlugin(MarkdownSyntax.plugin(dark))
    .usePlugin(MovementMethodPlugin.create(TableAwareMovementMethod.create()))
    .usePlugin(object : AbstractMarkwonPlugin() {
        override fun configureParser(builder: Parser.Builder) {
            builder.extensions(listOf(AutolinkExtension.create()))
        }

        override fun beforeRender(node: Node) {
            node.accept(object : AbstractVisitor() {
                override fun visit(html: HtmlBlock) { html.literal = disallowedHtmlTag.replace(html.literal, "&lt;") }
                override fun visit(html: HtmlInline) { html.literal = disallowedHtmlTag.replace(html.literal, "&lt;") }
            })
        }

        override fun configureSpansFactory(builder: MarkwonSpansFactory.Builder) {
            builder.setFactory(Image::class.java, ImageSpanFactory())
        }

        override fun beforeSetText(textView: TextView, markdown: Spanned) {
            AsyncDrawableScheduler.unschedule(textView)
        }

        override fun afterSetText(textView: TextView) {
            AsyncDrawableScheduler.schedule(textView)
        }
    })

@Composable
fun Markdown(source: String, link: (String) -> Unit) {
    val parts = remember(source) {
        val normalized = iframe.replace(source) { match ->
            val url = match.groupValues[2].replace("&amp;", "&").toHttpUrlOrNull() ?: return@replace match.value
            val label = when (url.host.removePrefix("www.")) {
                "youtube.com", "youtube-nocookie.com" -> "YouTube".takeIf { url.encodedPath.startsWith("/embed/") }
                "discord.com", "discordapp.com" -> "Discord".takeIf { url.encodedPath == "/widget" }
                else -> null
            }
            if (label == null) match.value else "[$label](<$url>)"
        }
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
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    key(dark) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { context ->
                TextView(context).apply {
                    textSize = 16f
                    setLineSpacing(3f, 1f)
                    val loader = InlineImages(this, scope)
                    val markwon = markdownBuilder(context, dark)
                        .usePlugin(object : AbstractMarkwonPlugin() {
                            override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                                builder.asyncDrawableLoader(loader)
                                builder.linkResolver { _, url ->
                                    val resolved = if (url.startsWith("/") && !url.startsWith("//")) "https://modrinth.com$url" else url
                                    if (Uri.parse(resolved).scheme.equals("mailto", ignoreCase = true)) {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse(resolved))) }
                                    } else currentLink(resolved)
                                }
                            }
                        }).build()
                    tag = MarkdownRender(markwon)
                }
            },
            onRelease = { view ->
                (view.tag as MarkdownRender).job?.cancel()
                AsyncDrawableScheduler.unschedule(view)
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
}
