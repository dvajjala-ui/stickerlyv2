package app.stickerdock.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.stickerdock.core.TelegramLinks
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.TelegramFailure
import app.stickerdock.discover.TelegramImporter
import app.stickerdock.discover.TelegramPack
import app.stickerdock.discover.TelegramProblem
import app.stickerdock.discover.TelegramResult
import app.stickerdock.discover.telegramPack
import app.stickerdock.host.HostActions
import app.stickerdock.library.Library
import app.stickerdock.library.PackNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal object TelegramText {
    const val ADD = "Bring in a Telegram pack"

    /** Whether "Add stickers" offers it. Turn on once the server has its bot token; a pasted link works either way. */
    const val OFFERED = false

    fun problem(problem: TelegramProblem): String = when (problem) {
        TelegramProblem.NOT_SWITCHED_ON -> "Telegram import isn't switched on yet."
        TelegramProblem.NOT_FOUND -> "Telegram has no pack with this link. Check the link and try again."
        TelegramProblem.NOT_STICKERS -> "This link is for Telegram emoji, not stickers."
        TelegramProblem.BUSY -> "Too many packs are coming in right now. Try again in an hour."
        TelegramProblem.NO_ANSWER -> "Couldn't reach Telegram. Check your connection and try again."
    }

    private fun stickers(n: Int) = "$n ${stickerWord(n)}"

    /** How many can't come, in the pack page and in the result. */
    fun leftOut(n: Int): String = "${stickers(n)} can't be brought over, because this phone can't turn ${if (n == 1) "it" else "them"} into WhatsApp stickers."

    fun result(r: TelegramResult): String = listOfNotNull(
        when {
            r.added > 0 -> "${stickers(r.added)} added."
            r.already > 0 -> "You already have ${if (r.already == 1) "this sticker" else "these ${r.already} stickers"}."
            else -> "No stickers were added."
        },
        if (r.added > 0 && r.already > 0) "You already had ${r.already}." else null,
        if (r.packIds.size > 1) "They are in ${r.packIds.size} packs, because a WhatsApp pack holds up to 30 and keeps still and moving apart." else null,
        if (r.missing > 0) "${stickers(r.missing)} didn't download. Open the link again to get ${if (r.missing == 1) "it" else "them"}." else null,
        if (r.unusable > 0) leftOut(r.unusable) else null,
    ).joinToString(" ")
}

/** Where bringing in one Telegram pack stands. Closing the sheet or turning the phone doesn't stop the work. */
class TelegramUi(internal var host: HostActions, private val library: Library, private val client: DiscoverClient) : ViewModel() {
    sealed interface Step {
        data object Looking : Step
        class Found(val pack: TelegramPack) : Step
        data class Working(val title: String, val done: Int, val total: Int) : Step
        class Done(val title: String, val result: TelegramResult) : Step
        class Failed(val problem: TelegramProblem, val pack: TelegramPack?) : Step
    }

    var step by mutableStateOf<Step?>(null)
        private set
    var showing by mutableStateOf(false)
        private set
    private var name = ""
    private var job: Job? = null
    private val formats get() = host.outsideStickers

    fun usable(pack: TelegramPack) = pack.stickers.count { it.format in formats }

    /** Looks the pack up. A pack that is still coming in is shown instead of a second one. */
    fun open(name: String) {
        showing = true
        if (step is Step.Working) return
        this.name = name
        step = Step.Looking
        run(null) { Step.Found(client.telegramPack(name)) }
    }

    fun bringIn(pack: TelegramPack) {
        if (step is Step.Working) return
        val title = PackNames.clean(pack.title).ifBlank { pack.name }
        step = Step.Working(title, 0, usable(pack))
        run(pack) {
            val result = TelegramImporter(library, client, formats, host::readySticker)
                .import(pack) { done, total -> step = Step.Working(title, done, total) }
            if (result.added > 0) host.startAutoTagging()
            Step.Done(title, result)
        }
    }

    fun retry(failed: Step.Failed) = if (failed.pack != null) bringIn(failed.pack) else open(name)

    private fun run(pack: TelegramPack?, work: suspend () -> Step) {
        job?.cancel()
        job = viewModelScope.launch {
            step = try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                ensureActive()   // closed meanwhile: nothing to say
                Step.Failed((e as? TelegramFailure)?.problem ?: TelegramProblem.NO_ANSWER, pack)
            }
        }
    }

    /** Closes the sheet. A pack that is coming in goes on; its result is said when it is done. */
    fun hide() {
        showing = false
        if (step !is Step.Working) stop()
    }

    /** Ends it; nothing of a pack that was still coming in is kept. */
    fun stop() {
        job?.cancel(); job = null
        step = null; showing = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TelegramSheet(ui: TelegramUi, onOpenPack: (String) -> Unit, say: (String) -> Unit) {
    val step = ui.step ?: return
    if (!ui.showing) {
        LaunchedEffect(step) {
            when (step) {
                is TelegramUi.Step.Done -> { say("${step.title}: ${TelegramText.result(step.result)}"); ui.stop() }
                is TelegramUi.Step.Failed -> { say(TelegramText.problem(step.problem)); ui.stop() }
                else -> Unit
            }
        }
        return
    }
    ModalBottomSheet(onDismissRequest = ui::hide, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xxl).padding(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            when (step) {
                TelegramUi.Step.Looking -> {
                    Title("Telegram pack")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Line("Looking for the pack…")
                }
                is TelegramUi.Step.Found -> {
                    val all = step.pack.stickers.size
                    val usable = ui.usable(step.pack)
                    Title(PackNames.clean(step.pack.title).ifBlank { step.pack.name })
                    Line("$all ${stickerWord(all)} on Telegram. They come into your own library and are not published.")
                    if (usable < all) Line(TelegramText.leftOut(all - usable))
                    Actions {
                        TextButton(ui::hide) { Text("Not now") }
                        Button({ ui.bringIn(step.pack) }, Modifier.heightIn(min = 48.dp), enabled = usable > 0) {
                            Text("Bring in $usable")
                        }
                    }
                }
                is TelegramUi.Step.Working -> {
                    Title(step.title)
                    LinearProgressIndicator({ if (step.total == 0) 0f else step.done / step.total.toFloat() }, Modifier.fillMaxWidth())
                    Line("${step.done} of ${step.total}. Moving stickers take a while. Keep the app open.")
                    Actions {
                        TextButton(ui::stop) { Text("Stop") }
                        TextButton(ui::hide) { Text("Hide") }
                    }
                }
                is TelegramUi.Step.Done -> {
                    Title(step.title)
                    Line(TelegramText.result(step.result))
                    Actions {
                        TextButton(ui::hide) { Text("Close") }
                        step.result.packIds.firstOrNull()?.let { id ->
                            Button({ ui.hide(); onOpenPack(id) }, Modifier.heightIn(min = 48.dp)) { Text("Open pack") }
                        }
                    }
                }
                is TelegramUi.Step.Failed -> {
                    Title("Telegram pack")
                    Line(TelegramText.problem(step.problem))
                    Actions {
                        TextButton(ui::hide) { Text("Close") }
                        if (step.problem == TelegramProblem.NO_ANSWER) {
                            Button({ ui.retry(step) }, Modifier.heightIn(min = 48.dp)) { Text("Try again") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

@Composable
private fun Line(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Actions(buttons: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End), verticalAlignment = Alignment.CenterVertically) { buttons() }

/** Asks for the link; [onDone] gets the pack's name, or null when closed. */
@Composable
internal fun TelegramLinkDialog(onDone: (String?) -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    val name = TelegramLinks.find(link)
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(TelegramText.ADD) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("In Telegram, open a sticker pack, share it and copy its link.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(link, { link = it.take(500) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Pack link") }, placeholder = { Text("t.me/addstickers/…") },
                    isError = link.isNotBlank() && name == null,
                    supportingText = if (link.isNotBlank() && name == null) ({ Text("This isn't a Telegram sticker pack link") }) else null)
            }
        },
        confirmButton = { TextButton({ onDone(name) }, enabled = name != null) { Text("Find pack") } },
        dismissButton = { TextButton({ onDone(null) }) { Text("Cancel") } },
    )
}
