package app.stickerdock.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.stickerdock.resources.Res
import app.stickerdock.resources.paper_reactions
import org.jetbrains.compose.resources.painterResource

internal val ScreenWidth = 620.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PaperAppBar(title: String, onBack: (() -> Unit)? = null, onSettings: (() -> Unit)? = null) {
    TopAppBar(
        title = {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                if (title == "StickerDock") {
                    Image(painterResource(Res.drawable.paper_reactions), null, Modifier.size(32.dp), contentScale = ContentScale.Fit)
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
        },
        navigationIcon = {
            if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        },
        actions = {
            if (onSettings != null) IconButton(onSettings) { Icon(Icons.Filled.Settings, "Settings") }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@Composable
internal fun PaperWelcome(onExplore: () -> Unit, onImport: () -> Unit) {
    Scaffold(topBar = { PaperAppBar("StickerDock") }) { insets ->
        Box(Modifier.padding(insets).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                PaperArtwork(Modifier.fillMaxWidth().height(188.dp))
                Text("The right reaction.", style = MaterialTheme.typography.headlineLarge)
                Text("Find, save and share stickers for the way you chat. Your library lives on this phone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onExplore, Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)) { Text("Explore stickers") }
                TextButton(onImport, Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)) { Text("Import from this phone") }
            }
        }
    }
}

@Composable
private fun PaperArtwork(modifier: Modifier) {
    val dot = MaterialTheme.colorScheme.primary.copy(alpha = .14f)
    Box(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.sd.accentSoft), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val spacing = 9.dp.toPx()
            for (column in 0..(size.width / spacing).toInt()) {
                for (row in 0..(size.height / spacing).toInt()) {
                    drawCircle(dot, 0.75.dp.toPx(), Offset((column + 0.5f) * spacing, (row + 0.5f) * spacing))
                }
            }
        }
        Image(painterResource(Res.drawable.paper_reactions), null,
            Modifier.widthIn(max = 254.dp).fillMaxSize().padding(Spacing.sm), contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun PaperPackSaved(
    name: String,
    reduceMotion: Boolean,
    onOpenPack: () -> Unit,
    onBrowseLibrary: () -> Unit,
    onDismiss: () -> Unit,
) {
    var landed by remember { mutableStateOf(false) }
    val reveal by animateFloatAsState(
        targetValue = if (landed || reduceMotion) 1f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 350, easing = FastOutSlowInEasing),
        label = "Pack sticker settling into the library",
    )
    LaunchedEffect(Unit) { landed = true }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Box(Modifier.fillMaxWidth().height(146.dp), contentAlignment = Alignment.Center) {
                    Image(
                        painterResource(Res.drawable.paper_reactions), null,
                        Modifier.width(174.dp).height(122.dp).graphicsLayer {
                            translationY = (-16.dp - 22.dp * (1f - reveal)).toPx()
                            rotationZ = -12f + 17f * reveal
                            scaleX = .86f + .14f * reveal
                            scaleY = scaleX
                        },
                        contentScale = ContentScale.Fit,
                    )
                    Box(
                        Modifier.align(Alignment.BottomCenter).widthIn(min = 126.dp)
                            .graphicsLayer { rotationZ = -4f }
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomEnd = 12.dp, bottomStart = 12.dp))
                            .background(MaterialTheme.sd.sleeve).padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("My stickers", color = MaterialTheme.sd.onSleeve, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text("Pack saved", style = MaterialTheme.typography.headlineMedium)
                Text("“$name” is ready in My stickers.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onBrowseLibrary, Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)) { Text("View in My stickers") }
                TextButton(onOpenPack, Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)) { Text("Open pack") }
            }
        }
    }
}
