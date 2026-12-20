package com.wafuv.modrinth

import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.TypefaceSpan
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wafuv.modrinth.ui.markdownBuilder
import io.noties.markwon.ext.tables.TableAwareMovementMethod
import io.noties.markwon.ext.tables.TableRowSpan
import io.noties.markwon.ext.tasklist.TaskListSpan
import io.noties.markwon.image.AsyncDrawableSpan
import java.util.concurrent.FutureTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MarkdownTest {
    @Test
    fun rendersTablesTaskListsAndStrikethroughAlongsideStandardMarkdown() = onMainThread {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = markdownBuilder(context).build()
        val source = """
            # Release notes

            ~~Deprecated~~ and [Modrinth](https://modrinth.com/)

            - [x] Tested
            - [ ] Documented

            | Version | Loader |
            | --- | --- |
            | 1.21 | [Fabric](https://fabricmc.net/) |
        """.trimIndent()

        val rendered = renderer.toMarkdown(source)
        assertTrue(rendered.startsWith("Release notes"))
        assertEquals(1, rendered.getSpans(0, rendered.length, StrikethroughSpan::class.java).size)
        assertEquals(1, rendered.getSpans(0, rendered.length, ClickableSpan::class.java).size)
        assertEquals(2, rendered.getSpans(0, rendered.length, TaskListSpan::class.java).size)
        assertEquals(2, rendered.getSpans(0, rendered.length, TableRowSpan::class.java).size)

        val view = TextView(context)
        renderer.setParsedMarkdown(view, rendered)
        assertTrue(view.movementMethod is TableAwareMovementMethod)
    }

    @Test
    fun rendersMarkdownAndHtmlImagesAsLoadableSpans() = onMainThread {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = markdownBuilder(context).build()
        val rendered = renderer.toMarkdown(
            """
            ![Photo](https://cdn.modrinth.com/photo.webp)

            <img src="https://cdn.modrinth.com/animation.gif" alt="Animation" />
            """.trimIndent(),
        )
        val images = rendered.getSpans(0, rendered.length, AsyncDrawableSpan::class.java)
            .sortedBy(rendered::getSpanStart)
        assertEquals(
            listOf("https://cdn.modrinth.com/photo.webp", "https://cdn.modrinth.com/animation.gif"),
            images.map { it.drawable.destination },
        )
    }

    @Test
    fun autolinksTextAndHighlightsCodeWithoutLinkingIt() = onMainThread {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = markdownBuilder(context).build()
        val rendered = renderer.toMarkdown(
            """
            Visit https://modrinth.com/ or email hello@example.org. Press <kbd>Enter</kbd>.

            ```java
            String url = "https://example.org/";
            ```
            """.trimIndent(),
        )
        val links = rendered.getSpans(0, rendered.length, ClickableSpan::class.java)
            .map { rendered.subSequence(rendered.getSpanStart(it), rendered.getSpanEnd(it)).toString() }
        assertEquals(setOf("https://modrinth.com/", "hello@example.org"), links.toSet())
        assertTrue(rendered.getSpans(0, rendered.length, TypefaceSpan::class.java).any {
            rendered.subSequence(rendered.getSpanStart(it), rendered.getSpanEnd(it)).toString() == "Enter"
        })
        val codeStart = rendered.indexOf("String url")
        assertTrue(codeStart >= 0)
        assertTrue(rendered.getSpans(codeStart, rendered.length, ForegroundColorSpan::class.java).isNotEmpty())
    }

    private fun onMainThread(action: () -> Unit) {
        val task = FutureTask<Unit> { action() }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }
}
