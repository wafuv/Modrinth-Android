package com.wafuv.modrinth.data

import android.util.Xml
import com.wafuv.modrinth.di.USER_AGENT
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser

data class Article(val title: String, val url: String, val date: String, val summary: String, val body: String)

@Singleton
class NewsRepository @Inject constructor(private val local: LocalStore) {
    private val lock = Mutex()
    private val client = OkHttpClient.Builder().followSslRedirects(false).build()

    suspend fun articles(force: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val cached = local.cached(FEED)
            val now = System.currentTimeMillis()
            if (!force && cached != null && now - cached.stored < 30 * 60 * 1000) return@withLock parse(cached.body)
            try {
                val request = Request.Builder().url(FEED).header("User-Agent", USER_AGENT).build()
                val xml = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw ApiFailure(response.code)
                    val stream = response.body?.source() ?: throw IOException("RSS response is empty")
                    if (stream.request(2_000_001)) throw IOException("RSS response exceeds 2 MB")
                    stream.readUtf8()
                }
                val articles = parse(xml)
                local.cache(CachedResponse(FEED, xml, now))
                articles
            } catch (error: IOException) {
                cached?.let { parse(it.body) } ?: throw error
            }
        }
    }

    private fun parse(xml: String): List<Article> = buildList {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(xml.reader())
        var data: MutableMap<String, String>? = null
        var itemDepth = -1
        while (parser.eventType != XmlPullParser.END_DOCUMENT && size < 60) {
            if (parser.eventType == XmlPullParser.START_TAG) {
                if (parser.name == "item" && data == null) {
                    data = mutableMapOf()
                    itemDepth = parser.depth
                } else if (data != null && parser.depth == itemDepth + 1 &&
                    parser.name in listOf("title", "link", "pubDate", "description", "encoded")) {
                    val key = parser.name
                    data[key] = parser.nextText()
                }
            } else if (parser.eventType == XmlPullParser.END_TAG && parser.depth == itemDepth && parser.name == "item") {
                val item = requireNotNull(data)
                val url = item["link"].orEmpty()
                if (url.startsWith("https://modrinth.com/news/")) {
                    val content = item["encoded"].orEmpty().trim().removePrefix("<![CDATA[").removeSuffix("]]>")
                    add(Article(item["title"].orEmpty(), url, item["pubDate"].orEmpty(), item["description"].orEmpty(), content))
                }
                data = null
                itemDepth = -1
            }
            parser.next()
        }
    }

    private companion object { const val FEED = "https://modrinth.com/news/feed/rss.xml" }
}
