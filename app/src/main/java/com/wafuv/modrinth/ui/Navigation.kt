package com.wafuv.modrinth.ui

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import com.wafuv.modrinth.domain.modrinthRoute

private data class Destination(val route: String, val symbol: String, val en: String, val ru: String)
private val destinations = listOf(
    Destination("discover", "⌕", "Discover", "Каталог"),
    Destination("library", "☆", "Library", "Библиотека"),
    Destination("account", "◉", "Account", "Аккаунт"),
    Destination("settings", "⚙", "Settings", "Настройки"),
)

@Composable
fun AppNavigation(incoming: Uri?, consumeUri: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val isRoot = destinations.any { it.route == route }
    val context = LocalContext.current
    val navigate: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    val link: (String) -> Unit = { url ->
        val uri = Uri.parse(url)
        val internal = if (uri.scheme == "https") modrinthRoute(uri.host, uri.pathSegments) else null
        if (internal != null) navigate(internal) else openExternal(context, url)
    }
    LaunchedEffect(incoming) {
        if (incoming?.scheme == "https") modrinthRoute(incoming.host, incoming.pathSegments)?.let(navigate)
        if (incoming != null) consumeUri()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 740.dp
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { if (!isRoot) Surface {
                TextButton(onClick = { nav.popBackStack() }) { Text("‹  " + tr("Back", "Назад")) }
            } },
            bottomBar = {
                if (isRoot && !wide) NavigationBar {
                    destinations.forEach { destination ->
                        NavigationBarItem(route == destination.route, { nav.select(destination.route) },
                            icon = { Text(destination.symbol, style = MaterialTheme.typography.titleLarge) },
                            label = { Text(tr(destination.en, destination.ru)) })
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (wide) NavigationRail {
                    destinations.forEach { destination ->
                        NavigationRailItem(route == destination.route, { nav.select(destination.route) },
                            icon = { Text(destination.symbol, style = MaterialTheme.typography.titleLarge) },
                            label = { Text(tr(destination.en, destination.ru)) })
                    }
                }
                NavHost(nav, startDestination = "discover", modifier = Modifier.weight(1f)) {
                    composable("discover") { Discover(hiltViewModel(), navigate) }
                    composable("project/{id}") { ProjectScreen(hiltViewModel(), it.arguments!!.getString("id")!!, navigate, link) }
                    composable("privateProject/{id}") {
                        ProjectScreen(hiltViewModel(), it.arguments!!.getString("id")!!, navigate, link, private = true)
                    }
                    composable("version/{id}") {
                        VersionScreen(hiltViewModel(), "v2/version/${it.arguments!!.getString("id")!!}", navigate, link)
                    }
                    composable("projectVersion/{project}/{version}") {
                        val args = it.arguments!!
                        VersionScreen(hiltViewModel(), "v2/project/${args.getString("project")}/version/${args.getString("version")}", navigate, link)
                    }
                    composable("privateVersion/{id}") {
                        VersionScreen(hiltViewModel(), "v2/version/${it.arguments!!.getString("id")!!}", navigate, link, private = true)
                    }
                    composable("user/{id}") { PublicResource(hiltViewModel(), "user", it.arguments!!.getString("id")!!, navigate, link) }
                    composable("collection/{id}") { PublicResource(hiltViewModel(), "collection", it.arguments!!.getString("id")!!, navigate, link) }
                    composable("privateCollection/{id}") {
                        PublicResource(hiltViewModel(), "collection", it.arguments!!.getString("id")!!, navigate, link, private = true)
                    }
                    composable("organization/{id}") { PublicResource(hiltViewModel(), "organization", it.arguments!!.getString("id")!!, navigate, link) }
                    composable("library") { LibraryScreen(hiltViewModel(), navigate) }
                    composable("settings") { SettingsScreen(hiltViewModel(), navigate, link) }
                    composable("news") { NewsScreen(hiltViewModel(), link) }
                    composable("account") { AccountScreen(hiltViewModel(), navigate, link) }
                    composable("dashboard") { DashboardScreen(hiltViewModel(), navigate, link) }
                    composable("editor/{id}") { ProjectEditor(hiltViewModel(), it.arguments!!.getString("id")!!, navigate, link) }
                    composable("thread/{id}") { ThreadScreen(hiltViewModel(), it.arguments!!.getString("id")!!, link) }
                }
            }
        }
    }
}

private fun NavHostController.select(route: String) {
    navigate(route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
