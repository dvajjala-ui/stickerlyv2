package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stickerdock.host.OtherAppPack

/** "Sticker.ly · 4 packs", or "Sticker.ly · 4 packs, Sticker Maker · 2 packs". */
internal fun otherAppsSummary(packs: List<OtherAppPack>): String =
    packs.groupBy { it.appName }.entries.joinToString(", ") { (app, list) ->
        "$app · ${list.size} ${if (list.size == 1) "pack" else "packs"}"
    }

/**
 * The packs other sticker apps on this phone offer to WhatsApp, to bring in whole. Packs not brought in before start
 * ticked; one brought in before can be ticked again to fetch stickers added to it since.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OtherAppPacksSheet(packs: List<OtherAppPack>, onImport: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember(packs) { mutableStateOf(packs.filterNot { it.inLibrary }.map { it.key }.toSet()) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(bottom = Spacing.xl)) {
            Text("Packs in your other sticker apps", Modifier.padding(horizontal = Spacing.xxl),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("These are the packs your other apps have put in WhatsApp. They come in whole, with their names. " +
                "Stickers you already have aren't copied twice.",
                Modifier.padding(horizontal = Spacing.xxl, vertical = Spacing.sm),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(packs, key = { it.key }) { pack ->
                    val on = pack.key in chosen
                    val toggle = { chosen = if (on) chosen - pack.key else chosen + pack.key }
                    ListItem(
                        headlineContent = { Text(pack.name, maxLines = 1) },
                        supportingContent = {
                            Text(buildString {
                                append("${pack.appName} · ${pack.count} ${if (pack.count == 1) "sticker" else "stickers"}")
                                if (pack.animated) append(" · moving")
                                if (pack.publisher.isNotBlank() && pack.publisher != pack.appName) append(" · by ${pack.publisher}")
                                if (pack.inLibrary) append(" · already in your packs")
                            }, maxLines = 2)
                        },
                        trailingContent = { Checkbox(on, { toggle() }) },
                        modifier = Modifier.clickableRow(toggle),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onDismiss) { Text("Not now") }
                Button({ onImport(packs.filter { it.key in chosen }.map { it.key }) }, Modifier.heightIn(min = 48.dp),
                    enabled = chosen.isNotEmpty()) {
                    Text(when (chosen.size) { 0 -> "Bring in"; 1 -> "Bring in 1 pack"; else -> "Bring in ${chosen.size} packs" })
                }
            }
        }
    }
}
