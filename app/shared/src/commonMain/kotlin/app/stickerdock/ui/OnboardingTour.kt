package app.stickerdock.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * First run, the value tour (owner, 27 Dec 2026). A short swipeable carousel of what StickerDock does, shown once after
 * the welcome and before the mood picker. It follows the shape every sticker app uses for first run (research in
 * docs/research/stickerly-3.44-tour.md, section 7): a big on-brand illustration, a two-line promise, and one full-width
 * button. Our own words and tokens, no paywall, and Skip is always in reach. The illustrations are our own peel
 * stickers, so nothing is copied from any other app.
 */
internal class TourPage(
    val eyebrow: String,
    val headline: String,
    val body: String,
    val art: @Composable () -> Unit,
)

internal val TOUR_PAGES: List<TourPage> = listOf(
    TourPage(
        eyebrow = "One library",
        headline = "Every reaction,\nevery WhatsApp",
        body = "Your stickers reach WhatsApp, Business and your second WhatsApp. Add a pack once and it stays in sync.",
    ) { EveryWhatsAppArt() },
    TourPage(
        eyebrow = "Make it yours",
        headline = "A sticker from\nany photo",
        body = "Cut out the subject, add a line in your words, and it is ready to send. No sign-in, it all lives on this phone.",
    ) { PhotoToStickerArt() },
    TourPage(
        eyebrow = "Find it fast",
        headline = "Search the way\nyou talk",
        body = "Type in Hinglish or English, or tap a mood like gussa or chai. You get the sticker, not a wall of text.",
    ) { HinglishSearchArt() },
    TourPage(
        eyebrow = "Right in the chat",
        headline = "Send without\nleaving WhatsApp",
        body = "The sticker keyboard puts your whole library one tap away, inside any chat.",
    ) { KeyboardArt() },
)

@Composable
internal fun OnboardingTour(onDone: () -> Unit) {
    val pager = rememberPagerState(0) { TOUR_PAGES.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage >= TOUR_PAGES.lastIndex
    val sd = MaterialTheme.sd
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxSize().safeDrawingPadding()
                .padding(horizontal = Spacing.gutter, vertical = Spacing.md),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ onDone() }, Modifier.heightIn(min = 48.dp)) { Text("Skip", fontSize = 17.sp) }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
                val p = TOUR_PAGES[page]
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 220.dp), contentAlignment = Alignment.Center) {
                        p.art()
                    }
                    Text(
                        p.eyebrow.uppercase(), color = sd.pop, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        p.headline, Modifier.padding(top = Spacing.sm).fillMaxWidth().semantics { heading() },
                        style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        p.body, Modifier.padding(top = Spacing.md).fillMaxWidth(),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Spacing.lg))
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = Spacing.md), horizontalArrangement = Arrangement.Center,
            ) {
                repeat(TOUR_PAGES.size) { index ->
                    val on = index == pager.currentPage
                    val width by animateDpAsState(if (on) 22.dp else 7.dp, label = "dot")
                    Box(
                        Modifier.padding(horizontal = 4.dp).height(7.dp).size(width = width, height = 7.dp)
                            .clip(CircleShape).background(if (on) sd.ink else sd.hairline),
                    )
                }
            }
            Button(
                {
                    if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                },
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = sd.volt, contentColor = sd.onVolt),
            ) {
                Text(if (last) "Get started" else "Next", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------------------------
// Illustrations: our own peel stickers, so nothing is copied from another app. All static, so they are calm and fine
// with Reduce motion.
// -------------------------------------------------------------------------------------------------------------------

@Composable
private fun EveryWhatsAppArt() {
    val sd = MaterialTheme.sd
    val flap = MaterialTheme.colorScheme.surface
    Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
        PeelSticker(sd.volt, Modifier.size(150.dp).graphicsLayer { rotationZ = -5f }, flap = flap, fold = 20.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StickerFace(70.dp)
                Text("sahi hai", color = sd.onVolt, style = MaterialTheme.typography.titleMedium)
            }
        }
        // Three little chat bubbles, one per WhatsApp.
        Bubble("💬", sd.pop, Modifier.align(Alignment.TopEnd).offset(x = (-8).dp, y = 14.dp))
        Bubble("💬", sd.success, Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = (-20).dp))
        Bubble("💬", sd.warning, Modifier.align(Alignment.BottomStart).offset(x = 6.dp, y = (-6).dp))
    }
}

@Composable
private fun Bubble(emoji: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Box(
        modifier.size(54.dp).clip(RoundedCornerShape(Radius.lg)).background(color),
        contentAlignment = Alignment.Center,
    ) { Text(emoji, fontSize = 24.sp) }
}

@Composable
private fun PhotoToStickerArt() {
    val sd = MaterialTheme.sd
    val flap = MaterialTheme.colorScheme.surface
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Box(
            Modifier.size(120.dp).clip(RoundedCornerShape(Radius.lg))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) { Text("📷", fontSize = 48.sp) }
        Text("→", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PeelSticker(sd.volt, Modifier.size(130.dp).graphicsLayer { rotationZ = 6f }, flap = flap, fold = 18.dp) {
            StickerFace(76.dp)
        }
    }
}

@Composable
private fun HinglishSearchArt() {
    val sd = MaterialTheme.sd
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Row(
            Modifier.widthIn(max = 300.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.pill))
                .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text("🔍", fontSize = 20.sp)
            Text("gussa", style = MaterialTheme.typography.titleMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            MoodChip("😤", "gussa", sd.volt, sd.onVolt)
            MoodChip("☕", "chai", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
            MoodChip("❤️", "pyaar", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun MoodChip(emoji: String, word: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Row(
        Modifier.clip(RoundedCornerShape(Radius.pill)).background(bg).padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(emoji, fontSize = 16.sp)
        Text(word, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

@Composable
private fun KeyboardArt() {
    Column(
        Modifier.widthIn(max = 300.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.lg))
            .background(MaterialTheme.colorScheme.surfaceVariant).padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        repeat(2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                repeat(4) {
                    Box(
                        Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(Radius.md))
                            .background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center,
                    ) { StickerFace(36.dp) }
                }
            }
        }
    }
}
