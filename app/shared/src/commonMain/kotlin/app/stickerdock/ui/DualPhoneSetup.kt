package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.stickerdock.core.DualSetup
import app.stickerdock.host.DualSetupStep
import app.stickerdock.host.HostActions

/**
 * The no-computer Dual Messenger setup (TODO 14): StickerDock pairs with the phone's own Wireless debugging and runs
 * the one-time setup itself. Settings closes its pairing-code screen when you leave it, so the code is normally typed
 * into StickerDock's notification; the field here is for split screen or pop-up view.
 */
@Composable
internal fun DualPhoneSetup(host: HostActions) {
    val setup by host.dualSetup.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text("Set it up on this phone", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        when (setup.step) {
            DualSetupStep.IDLE, DualSetupStep.FAILED -> {
                setup.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                Text("About two minutes, no computer:\n" +
                    "1. Connect to any Wi‑Fi. It doesn't need internet.\n" +
                    "2. Tap Start. StickerDock opens Developer options: turn on Wireless debugging, open it, and tap " +
                    "“Pair device with pairing code”.\n" +
                    "3. A StickerDock notification asks for the 6-digit code. Type it there and keep the pairing screen open.",
                    style = MaterialTheme.typography.bodyMedium)
                Button(host::startDualSetup, Modifier.heightIn(min = 48.dp)) {
                    Text(if (setup.step == DualSetupStep.FAILED) "Try again" else "Start setup")
                }
            }
            DualSetupStep.WAITING_FOR_CODE_SCREEN, DualSetupStep.READY_FOR_CODE -> {
                val ready = setup.step == DualSetupStep.READY_FOR_CODE
                Text(if (ready) "Pairing screen found. Type the 6-digit code in StickerDock's notification, or here if " +
                    "you have Settings in split screen."
                else "Waiting for “Pair device with pairing code” in Wireless debugging…", style = MaterialTheme.typography.bodyMedium)
                setup.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                var code by remember { mutableStateOf("") }
                val valid = DualSetup.pairingCode(code) != null
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedTextField(code, { typed -> code = typed.filter { it.isDigit() }.take(6) },
                        Modifier.width(150.dp), singleLine = true, label = { Text("Pairing code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (valid) host.submitDualPairingCode(code) }))
                    Button({ host.submitDualPairingCode(code) }, Modifier.heightIn(min = 48.dp), enabled = valid) { Text("Pair") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    TextButton(host::startDualSetup) { Text("Open Wireless debugging") }
                    TextButton(host::cancelDualSetup) { Text("Cancel") }
                }
            }
            DualSetupStep.PAIRING, DualSetupStep.CONNECTING, DualSetupStep.RUNNING -> Text(
                when (setup.step) {
                    DualSetupStep.PAIRING -> "Pairing with Wireless debugging…"
                    DualSetupStep.CONNECTING -> "Paired. Connecting…"
                    else -> "Setting up your second WhatsApp…"
                }, style = MaterialTheme.typography.bodyMedium)
            DualSetupStep.DONE -> Text(setup.message ?: "Done.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
