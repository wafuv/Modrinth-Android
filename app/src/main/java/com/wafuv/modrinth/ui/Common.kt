package com.wafuv.modrinth.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.res.Configuration
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wafuv.modrinth.data.ApiFailure
import java.text.NumberFormat
import java.util.Locale
import java.io.IOException
import kotlinx.serialization.json.*

@Composable
fun tr(en: String, ru: String): String {
    val configuration = LocalConfiguration.current
    return if (configuration.locales[0].language == "ru") ru else en
}

fun String.titleCase() = replaceFirstChar { it.titlecase(Locale.getDefault()) }
fun Long.formatted(): String = NumberFormat.getIntegerInstance().format(this)
fun String.shortDate() = substringBefore('T')
fun JsonElement.obj() = this as? JsonObject ?: JsonObject(emptyMap())
fun JsonElement.arr() = (this as? JsonArray).orEmpty()
fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
fun JsonObject.strings(key: String) = get(key)?.arr().orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
fun JsonObject.list(key: String) = get(key)?.arr().orEmpty()

@Composable
fun typeName(type: String) = when (type) {
    "mod" -> tr("Mods", "Моды")
    "modpack" -> tr("Modpacks", "Модпаки")
    "resourcepack" -> tr("Resource packs", "Ресурспаки")
    "datapack" -> tr("Data packs", "Датапаки")
    "plugin" -> tr("Plugins", "Плагины")
    "shader" -> tr("Shaders", "Шейдеры")
    "" -> tr("All projects", "Все проекты")
    else -> type.titleCase()
}

@Composable
fun Avatar(url: String?, name: String, size: Int = 54) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size / 4).dp))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.titleLarge)
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
fun ProjectTile(
    title: String, description: String, icon: String?, onClick: () -> Unit,
    author: String = "", tags: List<String> = emptyList(), stats: String = "",
) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                Avatar(icon, title)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (author.isNotBlank()) Text(author, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (description.isNotBlank()) Text(description, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.take(5).forEach { Tag(it) }
            }
            if (stats.isNotBlank()) Text(stats, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Tag(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(8.dp)) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun failureText(error: Throwable): String = when {
    error is ApiFailure && error.code == 401 -> tr("Sign in with a valid token.", "Войдите с действующим токеном.")
    error is ApiFailure && error.code == 403 -> tr("Your account or token lacks permission.", "У аккаунта или токена нет необходимых прав.")
    error is ApiFailure && error.code == 404 -> tr("This item is missing or private.", "Объект не найден или скрыт.")
    error is ApiFailure && error.code == 429 -> tr("Rate limit reached. Try again in ${error.retrySeconds}s.", "Лимит запросов. Повторите через ${error.retrySeconds} с.")
    error is ApiFailure -> {
        val detail = runCatching { Json.parseToJsonElement(error.detail.orEmpty()).obj().string("description") }.getOrNull()
        detail?.takeIf(String::isNotBlank) ?: tr("Modrinth returned HTTP ${error.code}.", "Modrinth вернул HTTP ${error.code}.")
    }
    error is IOException -> tr("Cannot connect or read the requested data.", "Не удалось подключиться или прочитать данные.")
    else -> error.localizedMessage ?: tr("Something went wrong.", "Что-то пошло не так.")
}

@Composable
fun Failure(error: Throwable, retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(failureText(error), color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = retry) { Text(tr("Retry", "Повторить")) }
    }
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(26.dp))
    }
}

fun openExternal(context: Context, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme != "https" && uri.scheme != "http") return
    runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri) }
}

fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(intent, null))
}
