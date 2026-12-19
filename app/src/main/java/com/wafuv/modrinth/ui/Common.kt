package com.wafuv.modrinth.ui

import androidx.compose.ui.res.stringResource
import com.wafuv.modrinth.R
import com.wafuv.modrinth.data.UiError
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wafuv.modrinth.data.ApiFailure
import java.text.NumberFormat
import java.util.Locale
import java.io.IOException
import kotlinx.serialization.json.*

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
    "mod" -> stringResource(R.string.type_mods)
    "modpack" -> stringResource(R.string.type_modpacks)
    "resourcepack" -> stringResource(R.string.type_resourcepacks)
    "datapack" -> stringResource(R.string.type_datapacks)
    "plugin" -> stringResource(R.string.type_plugins)
    "shader" -> stringResource(R.string.type_shaders)
    "" -> stringResource(R.string.all_projects)
    else -> type.titleCase()
}

/** Localizes the fixed values of the Modrinth API that the app shows as labels. Any other text is returned as it is. */
@Composable
fun enumText(value: String): String {
    val id: Int? = when (value) {
        "required" -> R.string.enum_required
        "optional" -> R.string.enum_optional
        "unsupported" -> R.string.enum_unsupported
        "unknown" -> R.string.enum_unknown
        "release" -> R.string.enum_release
        "beta" -> R.string.enum_beta
        "alpha" -> R.string.enum_alpha
        "listed" -> R.string.enum_listed
        "unlisted" -> R.string.enum_unlisted
        "archived" -> R.string.enum_archived
        "draft" -> R.string.enum_draft
        "processing" -> R.string.enum_processing
        "approved" -> R.string.enum_approved
        "rejected" -> R.string.enum_rejected
        "withheld" -> R.string.enum_withheld
        "scheduled" -> R.string.enum_scheduled
        "private" -> R.string.enum_private
        "off" -> R.string.enum_off
        "downloads" -> R.string.enum_downloads
        "views" -> R.string.enum_views
        "revenue" -> R.string.enum_revenue
        "country" -> R.string.enum_country
        "domain" -> R.string.enum_domain
        "version_id" -> R.string.enum_version_id
        "mod" -> R.string.enum_mod
        "modpack" -> R.string.enum_modpack
        "incompatible" -> R.string.enum_incompatible
        "embedded" -> R.string.enum_embedded
        else -> null
    }
    return if (id != null) stringResource(id) else value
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
    author: String = "", tags: List<String> = emptyList(), metadata: @Composable () -> Unit = {},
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
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                ProvideTextStyle(MaterialTheme.typography.labelMedium, metadata)
            }
        }
    }
}

@Composable
fun AppIcon(@DrawableRes drawable: Int, modifier: Modifier = Modifier, description: String? = null) {
    Icon(painterResource(drawable), contentDescription = description, modifier = modifier)
}

@Composable
fun ProjectStatistics(downloads: Long, followers: Long? = null, detail: String = "") {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatValue(R.drawable.ic_download, R.string.enum_downloads, downloads)
        if (followers != null) StatValue(R.drawable.ic_heart, R.string.stats_followers, followers)
        if (detail.isNotBlank()) Text(detail)
    }
}

@Composable
fun StatValue(@DrawableRes drawable: Int, @StringRes label: Int, value: Long) {
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(value, locale) { NumberFormat.getIntegerInstance(locale).format(value) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AppIcon(drawable, Modifier.size(16.dp), description = stringResource(label))
        Text(number)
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
    error is UiError -> stringResource(error.res, *error.args)
    error is ApiFailure && error.code == 401 -> stringResource(R.string.error_sign_in)
    error is ApiFailure && error.code == 403 -> stringResource(R.string.error_forbidden)
    error is ApiFailure && error.code == 404 -> stringResource(R.string.error_not_found)
    error is ApiFailure && error.code == 429 -> stringResource(R.string.error_rate_limit, error.retrySeconds)
    error is ApiFailure -> {
        val detail = runCatching { Json.parseToJsonElement(error.detail.orEmpty()).obj().string("description") }.getOrNull()
        detail?.takeIf(String::isNotBlank) ?: stringResource(R.string.error_http, error.code)
    }
    error is IOException -> stringResource(R.string.error_network)
    else -> error.localizedMessage ?: stringResource(R.string.error_generic)
}

@Composable
fun Failure(error: Throwable, retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(failureText(error), color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = retry) { Text(stringResource(R.string.action_retry)) }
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
