package app.stickerdock.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stickerdock.host.Prefs

/**
 * First run (owner, 9 Dec 2026; research in docs/research/ux-review-2026-12-09.md). After the welcome's "Let's go",
 * one short page: pick the moods you send most and, if you like, turn on 18+ humour. Skip is always in reach and both
 * buttons go straight to stickers. The picked moods come first in Home's mood row. The keyboard is not asked for
 * here: the WhatsApp tab asks when it matters, so the way to the first sticker stays one tap long.
 */
object Onboarding {
    const val KEY_DONE = "onboarding_done"
    const val KEY_MOODS = "onboarding_moods"

    fun needed(prefs: Prefs): Boolean = !prefs.getBoolean(KEY_DONE)

    fun picks(prefs: Prefs): List<String> = parse(prefs.getString(KEY_MOODS))

    fun parse(stored: String?): List<String> = stored.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** [moods] with the picked ones first, in the order they were picked; the rest keep their order. */
    fun <T> ordered(moods: List<T>, picks: List<String>, word: (T) -> String): List<T> =
        moods.withIndex().sortedBy { (index, mood) ->
            picks.indexOf(word(mood)).let { if (it < 0) picks.size + index else it }
        }.map { it.value }

    fun finish(prefs: Prefs, picks: List<String>) {
        prefs.putString(KEY_MOODS, picks.joinToString(","))
        prefs.putBoolean(KEY_DONE, true)
    }
}

@Composable
internal fun OnboardingScreen(app: AppModel, onDone: () -> Unit) {
    var picked by rememberSaveable { mutableStateOf("") }
    var askAge by remember { mutableStateOf(false) }
    val picks = Onboarding.parse(picked)
    // Skip keeps nothing that was half chosen; "Show my stickers" keeps the picks.
    val done = { keep: Boolean ->
        Onboarding.finish(app.host.prefs, if (keep) picks else emptyList())
        onDone()
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        StickerDrift(app.reduceMotion, Modifier.fillMaxSize())
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().safeDrawingPadding()
            .padding(horizontal = Spacing.gutter, vertical = Spacing.md)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ done(false) }, Modifier.heightIn(min = 48.dp)) { Text("Skip", fontSize = 17.sp) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.size(Spacing.lg))
                Text("What do you send most?", Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Pick a few. Home shows them first.", Modifier.padding(top = Spacing.xs),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(Modifier.padding(top = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    MOODS.forEach { (emoji, word) ->
                        val on = word in picks
                        FilterChip(on, {
                            picked = (if (on) picks - word else picks + word).joinToString(",")
                        }, { Text("$emoji  $word", fontSize = 18.sp) }, Modifier.heightIn(min = 52.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = Spacing.xl).heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = Spacing.md)) {
                        Text("Show 18+ humour", style = MaterialTheme.typography.titleMedium)
                        Text("Double meaning and savage jokes. Stays off until you confirm you're 18 or older.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(app.adultEnabled, { on -> if (on) askAge = true else app.setAdult(false) })
                }
            }
            Button({ done(true) }, Modifier.fillMaxWidth().padding(top = Spacing.md).heightIn(min = 56.dp)) {
                Text("Show my stickers", fontSize = 17.sp)
            }
        }
    }
    if (askAge) AgeGateDialog(onConfirm = { app.setAdult(true); askAge = false }, onDismiss = { askAge = false })
}

/**
 * A slow, faint drift of sticker faces behind the first-run page: decoration only, hidden from screen readers, and
 * still when the phone or the app asks for reduced motion.
 */
@Composable
private fun StickerDrift(reduceMotion: Boolean, modifier: Modifier) {
    val faces = MOODS.map { it.first }
    val drift = if (reduceMotion) 0f else {
        val moving by rememberInfiniteTransition(label = "drift").animateFloat(0f, 1f,
            infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
        moving
    }
    Box(modifier.clipToBounds().clearAndSetSemantics { }) {
        Column(Modifier.graphicsLayer { translationY = -drift * 96.dp.toPx(); alpha = 0.10f },
            verticalArrangement = Arrangement.spacedBy(28.dp)) {
            repeat(16) { row ->
                Row(Modifier.fillMaxWidth().padding(start = if (row % 2 == 0) 8.dp else 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    repeat(6) { col -> Text(faces[(row * 3 + col) % faces.size], fontSize = 40.sp) }
                }
            }
        }
    }
}
