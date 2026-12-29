package ro.voxify.app.ui

import androidx.compose.runtime.key
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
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
import ro.voxify.app.Texts
import ro.voxify.app.tr
import ro.voxify.core.Position

private class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs get() = listOf(
    Tab("home", tr("Acasă", "Home"), Icons.Rounded.Home),
    Tab("library", tr("Bibliotecă", "Library"), Icons.AutoMirrored.Rounded.LibraryBooks),
    Tab("plan", "Plan", Icons.AutoMirrored.Rounded.EventNote),
    Tab("notes", tr("Notițe", "Notes"), Icons.Rounded.EditNote),
)

fun NavHostController.reader(id: String, at: Position? = null) =
    navigate("read/$id" + (at?.let { "?at=${it.chapter}.${it.block}.${it.offset}" } ?: "")) {
        // From one book to another, such as from a study to the Bible, the way back stays open.
        launchSingleTop = currentBackStackEntry?.arguments?.getString("id") == id
    }

/** Opens a printed page of a book as it is, for what is written on it. */
fun NavHostController.pages(id: String, page: Int) = navigate("read/$id?page=$page") { launchSingleTop = true }

@Composable
fun VoxifyRoot(settings: Settings, openPlayer: MutableState<Boolean>, askNotifications: () -> Unit) {
    // Set before anything is drawn, so that the app never shows itself in the wrong language first.
    Texts.use(settings.language)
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
        // Tablets, and phones lying down, have more room at the side than below.
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        fun open(tab: Tab) = nav.navigate(tab.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }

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
            Row {
            if (wide && tabs.any { it.route == route }) NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    tabs.forEach { tab -> NavigationRailItem(route == tab.route, { open(tab) }, { Icon(tab.icon, null) }, Modifier.testTag("tab-${tab.route}"), label = { Text(tab.label) }) }
                }
            }
            Scaffold(
                Modifier.weight(1f),
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    // Before the first screen is there, the bar is already in its place.
                    val onTab = route == null || tabs.any { it.route == route }
                    val mini = now != null && (onTab || route?.startsWith("settings") == true || route?.startsWith("book/") == true)
                    Column {
                        AnimatedVisibility(mini) {
                            now?.let { n -> MiniPlayer(n, settings.skipSeconds, { nav.navigate("player") { launchSingleTop = true } }, app.player::toggle, bottomInset = false) }
                        }
                        // The bar grows as this room shrinks, so the small player slides instead of jumping.
                        AnimatedVisibility(mini && (!onTab || wide), enter = expandVertically(tween(BAR)), exit = shrinkVertically(tween(BAR))) { Spacer(Modifier.fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars)) }
                        AnimatedVisibility(onTab && !wide, enter = expandVertically(tween(BAR)) + fadeIn(tween(BAR)), exit = shrinkVertically(tween(BAR)) + fadeOut(tween(BAR))) { NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = route == tab.route,
                                    onClick = { open(tab) },
                                    modifier = Modifier.testTag("tab-${tab.route}"), icon = { Icon(tab.icon, null) }, label = { Text(tab.label) },
                                )
                            }
                        } }
                    }
                },
            ) { padding ->
                NavHost(
                    nav, "home", Modifier.fillMaxSize(),
                    // The same for the arrow and for the gesture of the phone, which would otherwise shrink one screen over the other.
                    enterTransition = { arrive }, exitTransition = { leave }, popEnterTransition = { arrive }, popExitTransition = { leave },
                    predictivePopEnterTransition = { arrive }, predictivePopExitTransition = { leave },
                ) {
                    composable("home") { ScreenPad(padding) { HomeScreen(nav, settings, padding) } }
                    composable("library") { ScreenPad(padding) { LibraryScreen(nav, settings, padding) } }
                    composable("plan") { ScreenPad(padding) { PlanScreen(nav, settings, padding, askNotifications) } }
                    composable("notes") { ScreenPad(padding) { NotesScreen(nav, settings, padding) } }
                    composable("settings") { ScreenPad(padding) { SettingsScreen(nav, settings, padding) } }
                    composable("settings/{page}") { at -> ScreenPad(padding) { SettingsPageScreen(SettingsPage.entries.first { it.route == at.arguments!!.getString("page") }, nav, settings, padding) } }
                    composable("book/{id}") { ScreenPad(padding) { BookScreen(it.arguments!!.getString("id")!!, nav, settings, padding) } }
                    composable("skipped/{id}") {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(safe(WindowInsetsSides.Horizontal))) {
                            SkippedScreen(it.arguments!!.getString("id")!!, nav)
                        }
                    }
                    composable("read/{id}?at={at}&page={page}") { entry ->
                        val at = entry.arguments?.getString("at")?.split('.')?.map { it.toInt() }?.let { (c, b, o) -> Position(c, b, o) }
                        ReaderScreen(entry.arguments!!.getString("id")!!, at, nav, settings, entry.arguments?.getString("page")?.toIntOrNull())
                    }
                    composable("notebook/{id}?sheet={sheet}") { entry ->
                        SheetScreen(entry.arguments!!.getString("id")!!.toLong(), entry.arguments?.getString("sheet")?.toLongOrNull(), nav, settings)
                    }
                    composable("voices?book={book}") {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(safe(WindowInsetsSides.Horizontal))) {
                            VoicesScreen(it.arguments?.getString("book"), nav, settings)
                        }
                    }
                    composable("player") { PlayerScreen(nav, settings) }
                }
            }
            }
        }
    }
}

/** One screen is gone before the next one shows, so two of them are never seen through each other. */
private val leave = fadeOut(tween(90))
private val arrive = fadeIn(tween(210, delayMillis = 90))
/** How long the bar below takes to come and go. */
private const val BAR = 250

@Composable
private fun ScreenPad(padding: PaddingValues, content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(safe(WindowInsetsSides.Horizontal)).consumeWindowInsets(padding).imePadding()) { content() }

/** What is playing, on every screen: a touch opens the player, a push to the side puts the book away. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MiniPlayer(now: NowPlaying, skipSeconds: Int, onOpen: () -> Unit, onToggle: () -> Unit, bottomInset: Boolean) {
    val app = LocalContext.current.app
    val books by app.library.books.collectAsStateWithLifecycle(emptyList())
    val book = books.firstOrNull { it.id == now.bookId }
    val message = LocalMessage.current
    fun stop() { app.player.putAway(); message(tr("Am oprit cartea. Locul tău este păstrat.", "The book is stopped. Your place is kept.")) }
    key(now.bookId) { SwipeToDismissBox(rememberSwipeToDismissBoxState(), backgroundContent = {}, onDismiss = { stop() }) { Surface(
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
                // Nobody goes back while nothing is heard; that is when one may want the bar gone.
                if (!now.playing && !now.preparing) IconButton(::stop) { Icon(Icons.Rounded.Close, tr("Oprește cartea", "Stop this book")) }
                else IconButton({ app.player.jump(-app.player.skipMs) }) { Icon(Icons.Rounded.Replay, tr("Înapoi $skipSeconds secunde", "Back $skipSeconds seconds")) }
                PlayButton(now, onToggle, Modifier.size(48.dp))
            }
            ProgressLine(if (now.chapterMs == 0L) 0f else now.elapsedMs.toFloat() / now.chapterMs, color = MaterialTheme.colorScheme.tertiary, height = 3.dp)
        }
    } } }
}

@Composable
fun PlayButton(now: NowPlaying, onToggle: () -> Unit, modifier: Modifier = Modifier, iconSize: Int = 30) = IconButton(onToggle, modifier) {
    when {
        now.preparing -> CircularProgressIndicator(Modifier.size((iconSize * 0.8f).dp), strokeWidth = 3.dp, color = androidx.compose.material3.LocalContentColor.current)
        now.playing -> Icon(Icons.Rounded.Pause, tr("Pauză", "Pause"), Modifier.size(iconSize.dp))
        else -> Icon(Icons.Rounded.PlayArrow, tr("Ascultă", "Listen"), Modifier.size(iconSize.dp))
    }
}
