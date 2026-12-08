package app.stickerdock.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

internal val ScreenWidth = 620.dp

/** The compact bar for pushed screens: back arrow, title, optional actions. 56 dp, sans title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PaperAppBar(title: String, onBack: (() -> Unit)? = null, onSettings: (() -> Unit)? = null,
                         actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars)
            .height(56.dp).padding(start = if (onBack != null) Spacing.xs else Spacing.lg, end = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text(title, Modifier.weight(1f).padding(start = if (onBack != null) Spacing.xs else 0.dp),
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
        if (onSettings != null) IconButton(onSettings) { Icon(DockIcons.Settings, "Settings") }
    }
}

/**
 * First run: the brand collage, one promise, one button. Ink ground in both modes so the volt stickers pop the way the
 * launcher icon does.
 */
@Composable
internal fun PaperWelcome(onExplore: () -> Unit, onImport: () -> Unit) {
    val sd = MaterialTheme.sd
    val ground = androidx.compose.ui.graphics.Color(0xFF12130F)
    val onGround = androidx.compose.ui.graphics.Color(0xFFF7F6F1)
    Box(Modifier.fillMaxSize().background(ground), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars).verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl, vertical = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                LogoMark(30.dp)
                Text("stickerdock", style = MaterialTheme.typography.titleLarge, color = onGround)
            }
            StickerCollage(Modifier.fillMaxWidth().height(260.dp).padding(vertical = Spacing.md))
            Text("Every reaction.\nEvery WhatsApp.", style = MaterialTheme.typography.displaySmall, color = onGround)
            Text("Find, make and send stickers in Hinglish and English. One library for WhatsApp, Business and " +
                "your second WhatsApp. It lives on this phone, with no sign-in.",
                style = MaterialTheme.typography.bodyLarge, color = onGround.copy(alpha = 0.72f))
            Spacer(Modifier.height(Spacing.sm))
            Button(onExplore, Modifier.fillMaxWidth().height(52.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = sd.volt, contentColor = sd.onVolt)) {
                Text("Let's go", style = MaterialTheme.typography.titleMedium)
            }
            TextButton(onImport, Modifier.fillMaxWidth().height(48.dp)) {
                Text("Bring in my WhatsApp stickers", color = onGround)
            }
        }
    }
}

/** The first pack save: the sticker drops into an ink sleeve (still frame with Reduce motion). */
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
        Surface(shape = RoundedCornerShape(Radius.xl), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                    StickerFace(96.dp, Modifier.graphicsLayer {
                        translationY = (-18.dp - 26.dp * (1f - reveal)).toPx()
                        rotationZ = -14f + 18f * reveal
                        scaleX = .84f + .16f * reveal
                        scaleY = scaleX
                    })
                    Box(
                        Modifier.align(Alignment.BottomCenter).widthIn(min = 140.dp)
                            .graphicsLayer { rotationZ = -3f }
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomEnd = 14.dp, bottomStart = 14.dp))
                            .background(MaterialTheme.sd.sleeve).padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("My stickers", color = MaterialTheme.sd.onSleeve, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text("Pack saved", style = MaterialTheme.typography.headlineMedium)
                Text("“$name” is in My stickers. Add it to WhatsApp from the pack.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onOpenPack, Modifier.fillMaxWidth().height(48.dp)) { Text("Open pack") }
                TextButton(onBrowseLibrary, Modifier.fillMaxWidth().height(44.dp)) { Text("See all my packs") }
            }
        }
    }
}
