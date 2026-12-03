package app.stickerdock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.stickerdock.core.DeepLink
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.core.Rating
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.DiscoverSaver
import app.stickerdock.host.HostActions
import app.stickerdock.library.Library
import app.stickerdock.library.StickerItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object WelcomeRoute
@Serializable object FindReplyRoute
@Serializable object WhatsAppRoute
@Serializable data class PackRoute(val id: String)
@Serializable object SettingsRoute
@Serializable object DuplicatesRoute
@Serializable object WhatsNewRoute

/** UI-wide state and services. */
class AppModel(val host: HostActions, val library: Library, val discover: DiscoverClient) {
    val saver = DiscoverSaver(library, discover)
    var adultEnabled by mutableStateOf(host.prefs.getBoolean(KEY_ADULT))
        private set
    var vaultOpen by mutableStateOf(false)
    var reduceMotion by mutableStateOf(host.prefs.getBoolean(KEY_REDUCE_MOTION))
        private set

    fun model(item: StickerItem): Any = localModel(library.files.path(item.id))

    fun setAdult(enabled: Boolean) {
        host.prefs.putBoolean(KEY_ADULT, enabled)
        adultEnabled = enabled
    }

    fun setReducedMotion(enabled: Boolean) {
        host.prefs.putBoolean(KEY_REDUCE_MOTION, enabled)
        reduceMotion = enabled
    }

    companion object {
        const val KEY_ADULT = "adult_enabled"
        const val KEY_WELCOME = "paper_welcome_seen"
        const val KEY_PACK_CELEBRATION = "first_pack_save_shown"
        const val KEY_REDUCE_MOTION = "reduce_motion"
    }
}

val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }

/** Shows [message]; when [undo] is given, offers an Undo action. */
fun CoroutineScope.notify(snackbar: SnackbarHostState, message: String, undo: (() -> Unit)? = null) = launch {
    val result = snackbar.showSnackbar(message, actionLabel = if (undo != null) "Undo" else null, withDismissAction = undo == null)
    if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) undo?.invoke()
}

@Composable
fun StickerDockRoot(host: HostActions, library: Library, discover: DiscoverClient, dark: Boolean = isSystemInDarkTheme()) {
    StickerDockTheme(dark) {
        val app = remember(host, library, discover) { AppModel(host, library, discover) }
        val nav = rememberNavController()
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val startDestination = remember(host) {
            if (host.prefs.getBoolean(AppModel.KEY_WELCOME)) HomeRoute else WelcomeRoute
        }
        var tab by rememberSaveable { mutableStateOf(HomeTab.HOME) }
        var packsRequest by rememberSaveable { mutableIntStateOf(0) }
        var firstSavedPack by rememberSaveable { mutableStateOf<String?>(null) }
        val openPack: (String) -> Unit = { nav.navigate(PackRoute(it)) }
        val openSettings = { nav.navigate(SettingsRoute) }
        val openWhatsApp = { nav.navigate(WhatsAppRoute) }
        val goBack: () -> Unit = { nav.popBackStack() }
        val enter: (HomeTab) -> Unit = { target ->
            host.prefs.putBoolean(AppModel.KEY_WELCOME, true)
            tab = target
            nav.navigate(HomeRoute) { popUpTo<WelcomeRoute> { inclusive = true } }
        }
        // Share links (stickerdock://pack/<id>, or the storefront's ?pack=<id>) arrive through DeepLinkInbox.
        val link by DeepLinkInbox.pending.collectAsState()
        var linkedPack by remember { mutableStateOf<RemotePack?>(null) }
        val showHome: (HomeTab) -> Unit = { target ->
            tab = target
            if (!nav.popBackStack<HomeRoute>(inclusive = false)) enter(target)
        }
        LaunchedEffect(link) {
            val pack = link as? DeepLink.Pack ?: return@LaunchedEffect
            DeepLinkInbox.consume(pack)
            val fallback = if (discover.configured) HomeTab.DISCOVER else HomeTab.LIBRARY
            val local = library.packByRemote(pack.id)?.takeIf { it.rating != Rating.ADULT || app.adultEnabled }
            if (local != null) { openPack(local.id); return@LaunchedEffect }
            val remote = if (!discover.configured) null else withContext(Dispatchers.Default) {
                try { discover.pack(pack.id) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
            }
            showHome(fallback)
            if (remote == null) scope.notify(snackbar, "That pack isn't available right now. Here's Discover.")
            else linkedPack = remote
        }
        CompositionLocalProvider(LocalSnackbar provides snackbar, LocalReduceMotion provides app.reduceMotion) {
            NavHost(nav, startDestination = startDestination) {
                composable<WelcomeRoute> {
                    PaperWelcome(
                        onExplore = { enter(HomeTab.HOME) },
                        onImport = { enter(HomeTab.LIBRARY); host.importPhoneFolder() },
                    )
                }
                composable<HomeRoute> {
                    HomeScreen(
                        app, tab, onSelectTab = {
                            if (it != HomeTab.LIBRARY) app.vaultOpen = false
                            tab = it
                        }, packsRequest = packsRequest,
                        onOpenPack = openPack, onOpenSettings = openSettings, onWhatsApp = openWhatsApp,
                        onFindReply = { nav.navigate(FindReplyRoute) },
                        onPackSaved = { id ->
                            if (host.prefs.getBoolean(AppModel.KEY_PACK_CELEBRATION)) {
                                scope.notify(snackbar, "Pack saved")
                                openPack(id)
                            } else {
                                host.prefs.putBoolean(AppModel.KEY_PACK_CELEBRATION, true)
                                firstSavedPack = id
                            }
                        },
                    )
                    val saved = firstSavedPack?.let(library::pack)
                    if (saved != null) {
                        PaperPackSaved(saved.name, app.reduceMotion,
                            onOpenPack = { firstSavedPack = null; openPack(saved.id) },
                            onBrowseLibrary = { firstSavedPack = null; packsRequest++; tab = HomeTab.LIBRARY },
                            onDismiss = { firstSavedPack = null })
                    }
                }
                composable<FindReplyRoute> {
                    FindReplyScreen(app, onBack = goBack, onBrowse = {
                        tab = if (app.discover.configured) HomeTab.DISCOVER else HomeTab.LIBRARY
                        goBack()
                    })
                }
                composable<WhatsAppRoute> {
                    Scaffold(topBar = { PaperAppBar("WhatsApp setup", onBack = goBack) },
                        snackbarHost = { SnackbarHost(snackbar) }) { padding ->
                        Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize(),
                            contentAlignment = Alignment.TopCenter) {
                            WhatsAppScreen(app, Modifier.widthIn(max = ScreenWidth).fillMaxSize(), openPack, openSettings)
                        }
                    }
                }
                composable<PackRoute> { entry ->
                    // Deleting a pack both pops and makes the pack vanish (which pops again); only pop while this pack
                    // is still on top, or Home is popped too and the screen goes blank (review A18).
                    PackScreen(app, entry.toRoute<PackRoute>().id, onBack = {
                        if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack()
                    })
                }
                composable<SettingsRoute> {
                    SettingsScreen(app, onBack = goBack, onOpenDuplicates = { nav.navigate(DuplicatesRoute) },
                        onOpenWhatsApp = openWhatsApp, onOpenWhatsNew = { nav.navigate(WhatsNewRoute) }, onOpenVault = {
                            tab = HomeTab.LIBRARY
                            nav.popBackStack<HomeRoute>(inclusive = false)
                        })
                }
                composable<DuplicatesRoute> { DuplicatesScreen(app, onBack = goBack) }
                composable<WhatsNewRoute> { WhatsNewScreen(app, onBack = goBack) }
            }
            linkedPack?.let { pack ->
                PackPreviewSheet(app, pack, onDismiss = { linkedPack = null }, scope = scope,
                    onSaved = { localId -> linkedPack = null; scope.notify(snackbar, "Pack saved"); openPack(localId) })
            }
        }
    }
}

private enum class HomeTab(val label: String) { HOME("Home"), DISCOVER("Discover"), LIBRARY("My stickers") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    app: AppModel,
    tab: HomeTab,
    onSelectTab: (HomeTab) -> Unit,
    packsRequest: Int,
    onOpenPack: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onWhatsApp: () -> Unit,
    onFindReply: () -> Unit,
    onPackSaved: (String) -> Unit,
) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val tabs = rememberSaveableStateHolder()
    var createOpen by rememberSaveable { mutableStateOf(false) }
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Scaffold(
        topBar = { PaperAppBar("StickerDock", onSettings = onOpenSettings) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                HomeTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { onSelectTab(item) },
                        icon = {
                            Icon(when (item) {
                                HomeTab.HOME -> Icons.Filled.Home
                                HomeTab.DISCOVER -> Icons.Filled.Search
                                HomeTab.LIBRARY -> Icons.Filled.Favorite
                            }, contentDescription = null)
                        },
                        label = { Text(item.label) },
                        colors = itemColors,
                    )
                    // Sticker.ly-style create entry: between Discover and the library, accent-coloured.
                    if (item == HomeTab.DISCOVER) NavigationBarItem(
                        selected = false,
                        onClick = { createOpen = true },
                        icon = {
                            Icon(Icons.Filled.AddCircle, contentDescription = null,
                                modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                        },
                        label = { Text("Create") },
                        colors = itemColors,
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val content = Modifier.widthIn(max = ScreenWidth).fillMaxSize()
            val inVault = tab == HomeTab.LIBRARY && app.vaultOpen
            tabs.SaveableStateProvider(if (inVault) "vault" else tab.name) {
                when (tab) {
                    HomeTab.HOME -> ReactionHome(app, content, onFindReply,
                        onLibrary = { onSelectTab(HomeTab.LIBRARY) }, onDiscover = { onSelectTab(HomeTab.DISCOVER) },
                        onWhatsApp = onWhatsApp, onPackSaved = onPackSaved)
                    HomeTab.DISCOVER -> DiscoverScreen(app, content, onPackSaved, scope)
                    HomeTab.LIBRARY -> LibraryScreen(app, content, onOpenPack, scope, if (inVault) 0 else packsRequest)
                }
            }
        }
    }
    if (createOpen) CreateSheet(
        onDismiss = { createOpen = false },
        onPhoto = { createOpen = false; app.host.createFromPhoto() },
        onVideo = { createOpen = false; app.host.createFromVideo() },
        onImport = { createOpen = false; app.host.importImages() },
    )
}

/** The Create entry: a photo or a short video becomes a sticker, or import pictures as they are. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateSheet(onDismiss: () -> Unit, onPhoto: () -> Unit, onVideo: () -> Unit, onImport: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text("Make a sticker", style = MaterialTheme.typography.titleLarge)
            CreateOption("Photo sticker", "Cut out the subject, outline it, add a caption",
                Icons.Filled.Create, onPhoto)
            CreateOption("Video sticker", "Turn a short video or GIF into an animated sticker",
                Icons.Filled.PlayArrow, onVideo)
            CreateOption("Import images", "Bring in pictures and ready stickers from this phone",
                Icons.Filled.AddCircle, onImport)
        }
    }
}

@Composable
private fun CreateOption(title: String, description: String, icon: ImageVector, onClick: () -> Unit) {
    PaperCard(onClick = onClick, spacing = Spacing.xs) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
