package il.hafgana.app.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import il.hafgana.app.*
import il.hafgana.app.R
import kotlinx.coroutines.delay
import java.time.Instant

enum class Tab(@DrawableRes val icon: Int, val en: String, val he: String) {
    EVENTS(R.drawable.ic_nav_events, "Events", "אירועים"), MAP(R.drawable.ic_nav_map, "Map", "מפה"),
    SOURCES(R.drawable.ic_nav_sources, "Sources", "מקורות"), SETTINGS(R.drawable.ic_nav_settings, "Settings", "הגדרות"),
}

@Composable
fun Main(store: Store, opened: MutableState<String?>) {
    val state by store.state.collectAsState(); val s by store.settings.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.EVENTS) }
    var filters by rememberSaveable(stateSaver = Filters.Saver) { mutableStateOf(Filters()) }
    // The clock behind delay() stands still while the phone sleeps, so the time is also taken anew whenever the user comes back.
    val back = rememberReturns(); var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(state.events, back) { while (true) { now = Instant.now(); delay(30_000) } }
    val c = LocalContext.current
    // The home-screen widget follows the language and the places chosen here.
    LaunchedEffect(s.hebrew, s.homeCity, s.useGps, s.watched, s.radiusKm) { Widget.update(c) }
    val event = state.events.firstOrNull { it.id == opened.value }
    val online = rememberOnline()
    val list = rememberLazyListState(); val saved = rememberSaveableStateHolder()
    BackHandler(event != null || tab != Tab.EVENTS) { if (event != null) opened.value = null else tab = Tab.EVENTS }

    // The last event stays on screen while its page slides away.
    val shown = remember { mutableStateOf(event) }.apply { if (event != null) value = event }
    CompositionLocalProvider(LocalTraffic provides rememberTraffic(store, s), LocalCrowd provides rememberCrowd(store, s)) { AnimatedContent(event != null, Modifier.fillMaxSize(), transitionSpec = {
        if (targetState) (slideInVertically(tween(260)) { it / 12 } + fadeIn(tween(200))) togetherWith fadeOut(tween(120))
        else fadeIn(tween(200)) togetherWith (slideOutVertically(tween(200)) { it / 12 } + fadeOut(tween(160)))
    }, label = "page") { detail ->
        val e = shown.value
        if (detail && e != null) DetailScreen(e, store, now) { opened.value = null }
        else saved.SaveableStateProvider("tabs") {
            Shell(tab, { tab = it }, { TopBar(tab, store, now) }) {
                saved.SaveableStateProvider(tab.name) {
                    when (tab) {
                        Tab.EVENTS -> EventsScreen(store, state, s, now, online, filters, { filters = it }, list) { opened.value = it }
                        Tab.MAP -> MapScreen(store, state, s, now, filters, { filters = it }) { opened.value = it }
                        Tab.SOURCES -> SourcesScreen(state, s, now) { tab = Tab.SETTINGS }
                        Tab.SETTINGS -> SettingsScreen(store)
                    }
                }
            }
        }
    } }
}

/** Tabs at the bottom, or at the side when there is width to spare. */
@Composable
private fun Shell(tab: Tab, pick: (Tab) -> Unit, top: @Composable () -> Unit, content: @Composable () -> Unit) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize()) {
        if (wide) NavigationRail(containerColor = colors.surfaceContainer, header = { Logo(44.dp, Modifier.padding(vertical = 8.dp)) }) {
            Tab.entries.forEach { x -> NavigationRailItem(tab == x, { pick(x) }, { Glyph(x.icon) }, label = { Text(t(x.en, x.he)) }) }
        }
        Scaffold(Modifier.weight(1f), topBar = top, containerColor = colors.background, bottomBar = {
            if (!wide) NavigationBar(containerColor = colors.surfaceContainer, tonalElevation = 0.dp) {
                Tab.entries.forEach { x ->
                    NavigationBarItem(tab == x, { pick(x) }, { Glyph(x.icon) }, label = { Text(t(x.en, x.he), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = colors.primaryContainer, selectedIconColor = colors.onPrimaryContainer, selectedTextColor = colors.onSurface))
                }
            }
        }) { pad -> Box(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize(), Alignment.TopCenter) { content() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(tab: Tab, store: Store, now: Instant) {
    val lastScan = store.state.collectAsState().value.lastScan; val he = LocalHe.current
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tab == Tab.EVENTS) Logo(40.dp)
                Column {
                    Text(if (tab == Tab.EVENTS) t("Hafgana Radar", "רדאר הפגנות") else t(tab.en, tab.he), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tab != Tab.SETTINGS) Text(lastCheck(lastScan, now, he), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        actions = { if (tab != Tab.SETTINGS) RefreshButton(store) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
}

internal fun lastCheck(at: Long, now: Instant, he: Boolean) = if (at == 0L) (if (he) "טרם נבדק" else "Not checked yet") else (if (he) "נבדק " else "Checked ") + Words.ago(at, now, he)

@Composable
fun RefreshButton(store: Store) {
    val scanning by store.scanning.collectAsState(); val c = LocalContext.current; val busy = t("Checking now", "בודק כעת")
    if (scanning) Box(Modifier.size(48.dp).semantics { contentDescription = busy }, Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp) }
    else IconButton({ ScanService.start(c, true) }, Modifier.size(48.dp)) { Glyph(R.drawable.ic_refresh, t("Check now", "בדוק עכשיו")) }
}

@Composable
private fun rememberOnline(): Boolean {
    val c = LocalContext.current; val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    var on by remember { mutableStateOf(Net.online(c)) }
    DisposableEffect(cm) {
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { on = true }
            override fun onLost(n: Network) { on = false }
        }
        // Some phones refuse further callbacks when too many are registered; the first reading is then kept.
        val ok = runCatching { cm.registerDefaultNetworkCallback(watch) }.isSuccess
        onDispose { if (ok) runCatching { cm.unregisterNetworkCallback(watch) } }
    }
    return on
}
