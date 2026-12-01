package app.stickerdock.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.StickerKind
import app.stickerdock.discover.RemotePack
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import app.stickerdock.resources.Res
import app.stickerdock.resources.paper_reactions
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun ReactionHome(
    app: AppModel,
    modifier: Modifier,
    onFindReply: () -> Unit,
    onLibrary: () -> Unit,
    onDiscover: () -> Unit,
    onWhatsApp: () -> Unit,
    onPackSaved: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val adult = app.adultEnabled
    val term = query.trim()
    val recent by remember(adult) { app.library.recentFlow(6, adult) }.collectAsState(emptyList())
    val favourites by remember(adult) {
        app.library.stickersFlow(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = 6))
    }.collectAsState(emptyList())
    val results by remember(term, adult) {
        app.library.stickersFlow(StickerFilter(query = term, includeAdult = adult, limit = 9))
    }.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var featured by remember { mutableStateOf<RemotePack?>(null) }
    var preview by remember { mutableStateOf<RemotePack?>(null) }
    LaunchedEffect(app.discover) {
        if (app.discover.configured) {
            featured = try {
                app.discover.packs(includeAdult = false, limit = 1).firstOrNull()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Find a reaction", style = MaterialTheme.typography.headlineLarge)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, shape = MaterialTheme.shapes.medium,
            label = { Text("Search my stickers") },
            placeholder = { Text("Try “arre yaar” or “chai”", maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Filled.Clear, "Clear search") }
            },
        )
        if (term.isNotBlank()) {
            Text("Search results", style = MaterialTheme.typography.titleMedium)
            if (results.isEmpty()) Text("No stickers in your library match “$term”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else QuickStickerGrid(app, results)
            TextButton(onLibrary) { Text("Open My stickers") }
        } else {
            HomeLink("Find a reply", "Browse your stickers by tone", onFindReply, featured = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (recent.isEmpty()) "Favourites" else "On repeat",
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onLibrary) { Text("My stickers") }
            }
            val quick = recent.ifEmpty { favourites }
            if (quick.isEmpty()) Text("Save a favourite or send a sticker to see it here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else QuickStickerGrid(app, quick)
            if (app.discover.configured) {
                Text("Discover", style = MaterialTheme.typography.titleMedium)
                val pack = featured
                if (pack == null) HomeLink("Discover sticker packs", "Browse reactions and find a new favourite", onDiscover)
                else HomeLink(pack.title, "${pack.stickerCount} stickers", { preview = pack }, cover = pack.coverPath?.let(app.discover::imageUrl))
            }
            HomeLink("WhatsApp setup", "Keyboard, Business and Dual Messenger", onWhatsApp)
        }
    }
    preview?.let { pack ->
        PackPreviewSheet(app, pack, onDismiss = { preview = null },
            onSaved = { id -> preview = null; onPackSaved(id) }, scope = scope)
    }
}

@Composable
private fun HomeLink(title: String, description: String, onClick: () -> Unit, featured: Boolean = false, cover: String? = null) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick, modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 56.dp),
        colors = CardDefaults.cardColors(containerColor = if (featured) colors.primaryContainer else colors.surfaceContainerLow),
    ) {
        Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            if (featured) {
                Image(painterResource(Res.drawable.paper_reactions), null, Modifier.size(48.dp), contentScale = ContentScale.Fit)
            } else if (cover != null) {
                AsyncImage(cover, null, Modifier.size(48.dp), contentScale = ContentScale.Fit)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (featured) colors.onPrimaryContainer else colors.onSurface)
                Text(description, style = MaterialTheme.typography.bodySmall,
                    color = if (featured) colors.onPrimaryContainer else colors.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(19.dp),
                tint = if (featured) colors.onPrimaryContainer else colors.surfaceTint)
        }
    }
}

private enum class ReplyTone(val title: String, val keywords: List<String>) {
    PLAYFUL("Playful", listOf("funny", "laugh", "haha", "meme")),
    WARM("Warm", listOf("love", "hug", "thank", "dil")),
    SURPRISED("Surprised", listOf("surprise", "shock", "arre", "really")),
}

@Composable
internal fun FindReplyScreen(app: AppModel, onBack: () -> Unit, onDiscover: () -> Unit) {
    var tone by rememberSaveable { mutableStateOf(ReplyTone.PLAYFUL) }
    val suggestions by remember(tone) {
        combine(tone.keywords.map { app.library.stickersFlow(StickerFilter(query = it, limit = 9)) }) { lists ->
            lists.flatMap { it }.distinctBy { it.id }.take(12)
        }
    }.collectAsState(emptyList())
    Scaffold(topBar = { PaperAppBar("Find a reply", onBack = onBack) }) { inner ->
        Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = ScreenWidth).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Pick the tone", style = MaterialTheme.typography.headlineMedium)
                Text("StickerDock looks for matching stickers already in your library.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ReplyTone.entries) { option ->
                        FilterChip(tone == option, { tone = option }, { Text(option.title) }, Modifier.sizeIn(minHeight = 48.dp))
                    }
                }
                if (suggestions.isEmpty()) {
                    Text("No ${tone.title.lowercase()} stickers in your library yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (app.discover.configured) TextButton(onDiscover) { Text("Browse Discover") }
                } else QuickStickerGrid(app, suggestions)
            }
        }
    }
}

@Composable
private fun QuickStickerGrid(app: AppModel, stickers: List<StickerItem>) {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var preview by remember { mutableStateOf<StickerItem?>(null) }
    var addToPack by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        stickers.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { sticker ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        StickerTile(app.model(sticker), sticker.title, Modifier.fillMaxWidth(),
                            animated = sticker.kind == StickerKind.ANIMATED, favorite = sticker.favorite,
                            onClick = { SendFirst.sendLocal(app, sticker.id) }, onLongClick = { preview = sticker })
                        Text(sticker.title, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    preview?.let { sticker ->
        StickerSheet(app, sticker, onDismiss = { preview = null },
            onAddToPack = { preview = null; addToPack = sticker.id }, scope = scope)
    }
    addToPack?.let { id ->
        AddToPackDialog(app, listOf(id), onDone = { message ->
            addToPack = null
            message?.let { scope.notify(snackbar, it) }
        })
    }
}
