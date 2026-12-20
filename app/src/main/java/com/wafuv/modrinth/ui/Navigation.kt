package com.wafuv.modrinth.ui

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import com.wafuv.modrinth.R
import com.wafuv.modrinth.domain.modrinthRoute

private data class Destination(
    val route: String,
    @param:DrawableRes @get:DrawableRes val icon: Int,
    @param:StringRes @get:StringRes val label: Int,
)
private val destinations = listOf(
    Destination("discover", R.drawable.ic_search, R.string.nav_discover),
    Destination("library", R.drawable.ic_library, R.string.nav_library),
    Destination("account", R.drawable.ic_person, R.string.nav_account),
    Destination("settings", R.drawable.ic_settings, R.string.nav_settings),
)

@Composable
fun AppNavigation(incoming: Uri?, consumeUri: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val isRoot = destinations.any { it.route == route }
    val context = LocalContext.current
    val slideDistance = with(LocalDensity.current) { 8.dp.roundToPx() }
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

    fun NavGraphBuilder.page(path: String, content: @Composable (NavBackStackEntry) -> Unit) {
        composable(path) { screen ->
            // Navigation can keep an outgoing entry composed while it saves the screen state.
            Box(Modifier.fillMaxSize().drawWithContent {
                if (entry?.id == screen.id) drawContent()
            }) {
                content(screen)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 740.dp
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                if (!isRoot) {
                    Surface {
                        Row(
                            Modifier.fillMaxWidth().windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                            ),
                        ) {
                            TextButton(onClick = { nav.popBackStack() }) {
                                AppIcon(R.drawable.ic_back, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_back))
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (isRoot && !wide) NavigationBar {
                    destinations.forEach { destination ->
                        NavigationBarItem(route == destination.route, { nav.select(destination.route) },
                            icon = { AppIcon(destination.icon) },
                            label = { Text(stringResource(destination.label)) })
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (wide) NavigationRail {
                    destinations.forEach { destination ->
                        NavigationRailItem(route == destination.route, { nav.select(destination.route) },
                            icon = { AppIcon(destination.icon) },
                            label = { Text(stringResource(destination.label)) })
                    }
                }
                NavHost(
                    nav,
                    startDestination = "discover",
                    modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds(),
                    enterTransition = {
                        fadeIn(tween(durationMillis = 160)) + slideInVertically(
                            animationSpec = tween(durationMillis = 180, easing = LinearOutSlowInEasing),
                            initialOffsetY = { slideDistance },
                        )
                    },
                    exitTransition = { ExitTransition.None },
                ) {
                    page("discover") { Discover(hiltViewModel(), navigate) }
                    page("project/{id}") { ProjectScreen(hiltViewModel(), it.arguments!!.getString("id")!!, navigate, link) }
                    page("privateProject/{id}") {
                        ProjectScreen(hiltViewModel(), it.arguments!!.getString("id")!!, navigate, link, private = true)
                    }
                    page("version/{id}") {
                        VersionScreen(hiltViewModel(), "v2/version/${it.arguments!!.getString("id")!!}", navigate, link)
                    }
                    page("projectVersion/{project}/{version}") {
                        val args = it.arguments!!
                        VersionScreen(hiltViewModel(), "v2/project/${args.getString("project")}/version/${args.getString("version")}", navigate, link)
                    }
                    page("privateVersion/{id}") {
                        VersionScreen(hiltViewModel(), "v2/version/${it.arguments!!.getString("id")!!}", navigate, link, private = true)
                    }
                    page("user/{id}") { PublicResource(hiltViewModel(), "user", it.arguments!!.getString("id")!!, navigate, link) }
                    page("collection/{id}") { PublicResource(hiltViewModel(), "collection", it.arguments!!.getString("id")!!, navigate, link) }
                    page("privateCollection/{id}") {
                        PublicResource(hiltViewModel(), "collection", it.arguments!!.getString("id")!!, navigate, link, private = true)
                    }
                    page("organization/{id}") { PublicResource(hiltViewModel(), "organization", it.arguments!!.getString("id")!!, navigate, link) }
                    page("library") { LibraryScreen(hiltViewModel(), navigate) }
                    page("modLists") { ModListScreen(hiltViewModel()) }
                    page("settings") { SettingsScreen(hiltViewModel(), navigate, link) }
                    page("news") { NewsScreen(hiltViewModel(), link) }
                    page("account") { AccountScreen(hiltViewModel(), navigate, link) }
                    page("dashboard") { DashboardScreen(hiltViewModel(), navigate, link) }
                    page("editor/{id}") { ProjectEditor(hiltViewModel(), it.arguments!!.getString("id")!!, navigate, link) }
                    page("thread/{id}") { ThreadScreen(hiltViewModel(), it.arguments!!.getString("id")!!, link) }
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
