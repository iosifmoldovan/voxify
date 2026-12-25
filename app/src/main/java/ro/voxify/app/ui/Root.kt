package ro.voxify.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import ro.voxify.app.app
import ro.voxify.app.data.ImportResult
import ro.voxify.app.data.Settings
import ro.voxify.app.player.NowPlaying
import ro.voxify.core.Position

private class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Acasă", Icons.Rounded.Home),
    Tab("library", "Bibliotecă", Icons.AutoMirrored.Rounded.LibraryBooks),
    Tab("plan", "Plan", Icons.AutoMirrored.Rounded.EventNote),
    Tab("notes", "Notițe", Icons.Rounded.EditNote),
)

fun NavHostController.reader(id: String, at: Position? = null) =
    navigate("read/$id" + (at?.let { "?at=${it.chapter}.${it.block}.${it.offset}" } ?: "")) { launchSingleTop = true }

@Composable
fun VoxifyRoot(settings: Settings, openPlayer: MutableState<Boolean>, askNotifications: () -> Unit) {
    val dark = isDark(settings.appearance)
    VoxifyTheme(dark) {
        val nav = rememberNavController()
        val app = LocalContext.current.app
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        val now by app.player.now.collectAsStateWithLifecycle()
        val route = nav.currentBackStackEntryAsState().value?.destination?.route
        val message: (String) -> Unit = remember { { text -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) } } }
        SystemBars(!dark)

        LaunchedEffect(openPlayer.value, now?.bookId) {
            if (openPlayer.value && now != null) {
                openPlayer.value = false
                nav.navigate("player") { launchSingleTop = true }
            }
        }
        LaunchedEffect(now?.playing) { if (now?.playing == true) askNotifications() }

        LaunchedEffect(Unit) {
            app.library.importResults.collect { result ->
                when (result) {
                    is ImportResult.Done -> result.note?.let { snackbar.showSnackbar(it) }
                    is ImportResult.Failed -> snackbar.showSnackbar(result.message)
                }
            }
        }

        CompositionLocalProvider(LocalMessage provides message) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    val onTab = tabs.any { it.route == route }
                    Column {
                        AnimatedVisibility(now != null && (onTab || route == "settings" || route?.startsWith("book/") == true)) {
                            now?.let { n -> MiniPlayer(n, settings.skipSeconds, { nav.navigate("player") { launchSingleTop = true } }, app.player::toggle, bottomInset = !onTab) }
                        }
                        if (onTab) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = route == tab.route,
                                    onClick = { nav.navigate(tab.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true } },
                                    modifier = Modifier.testTag("tab-${tab.route}"), icon = { Icon(tab.icon, null) }, label = { Text(tab.label) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                NavHost(nav, "home", Modifier.fillMaxSize()) {
                    composable("home") { ScreenPad(padding) { HomeScreen(nav, settings, padding) } }
                    composable("library") { ScreenPad(padding) { LibraryScreen(nav, settings, padding) } }
                    composable("plan") { ScreenPad(padding) { PlanScreen(nav, settings, padding, askNotifications) } }
                    composable("notes") { ScreenPad(padding) { NotesScreen(nav, padding) } }
                    composable("settings") { ScreenPad(padding) { SettingsScreen(nav, settings, padding) } }
                    composable("book/{id}") { ScreenPad(padding) { BookScreen(it.arguments!!.getString("id")!!, nav, settings, padding) } }
                    composable("skipped/{id}") {
                        Box(Modifier.fillMaxSize().windowInsetsPadding(safe(WindowInsetsSides.Horizontal))) {
                            SkippedScreen(it.arguments!!.getString("id")!!, nav)
                        }
                    }
                    composable("read/{id}?at={at}") { entry ->
                        val at = entry.arguments?.getString("at")?.split('.')?.map { it.toInt() }?.let { (c, b, o) -> Position(c, b, o) }
                        ReaderScreen(entry.arguments!!.getString("id")!!, at, nav, settings)
                    }
                    composable("voices?book={book}") {
                        Box(Modifier.fillMaxSize().windowInsetsPadding(safe(WindowInsetsSides.Horizontal))) {
                            VoicesScreen(it.arguments?.getString("book"), nav, settings)
                        }
                    }
                    composable("player") { PlayerScreen(nav, settings) }
                }
            }
        }
    }
}

@Composable
private fun ScreenPad(padding: PaddingValues, content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().windowInsetsPadding(safe(WindowInsetsSides.Horizontal)).consumeWindowInsets(padding).imePadding()) { content() }

/** What is playing, on every screen: a touch opens the player. */
@Composable
fun MiniPlayer(now: NowPlaying, skipSeconds: Int, onOpen: () -> Unit, onToggle: () -> Unit, bottomInset: Boolean) {
    val app = LocalContext.current.app
    val books by app.library.books.collectAsStateWithLifecycle(emptyList())
    val book = books.firstOrNull { it.id == now.bookId }
    Surface(
        onOpen, Modifier.then(if (bottomInset) Modifier.navigationBarsPadding() else Modifier).padding(horizontal = 8.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 6.dp,
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (book != null) Cover(book, 34.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(now.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(now.error ?: now.chapterTitle, style = MaterialTheme.typography.bodySmall, color = if (now.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ app.player.jump(-app.player.skipMs) }) { Icon(Icons.Rounded.Replay, "Înapoi $skipSeconds secunde") }
                PlayButton(now, onToggle, Modifier.size(48.dp))
            }
            ProgressLine(if (now.chapterMs == 0L) 0f else now.elapsedMs.toFloat() / now.chapterMs, color = MaterialTheme.colorScheme.tertiary, height = 3.dp)
        }
    }
}

@Composable
fun PlayButton(now: NowPlaying, onToggle: () -> Unit, modifier: Modifier = Modifier, iconSize: Int = 30) = IconButton(onToggle, modifier) {
    when {
        now.preparing -> CircularProgressIndicator(Modifier.size((iconSize * 0.8f).dp), strokeWidth = 3.dp, color = androidx.compose.material3.LocalContentColor.current)
        now.playing -> Icon(Icons.Rounded.Pause, "Pauză", Modifier.size(iconSize.dp))
        else -> Icon(Icons.Rounded.PlayArrow, "Ascultă", Modifier.size(iconSize.dp))
    }
}
