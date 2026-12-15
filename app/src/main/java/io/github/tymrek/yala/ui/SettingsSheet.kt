// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tymrek.yala.core.TabConfig
import io.github.tymrek.yala.core.TabMode
import io.github.tymrek.yala.core.YaltConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: YalaUiState,
    onDismiss: () -> Unit,
    onScanQr: (passphrase: String) -> Unit,
    onPickTomlFile: () -> Unit,
    onPickPrivateKeyFile: (passphrase: String) -> Unit,
    onPastePrivateKey: (pem: String, passphrase: String) -> Unit,
    onSavePassphrase: (passphrase: String) -> Unit,
    onClearPrivateKey: () -> Unit,
    onSaveConfig: (YaltConfig) -> Unit,
    onRemoveHostKey: (String) -> Unit,
) {
    var title by remember(state.config) { mutableStateOf(state.config.title) }
    var sshHost by remember(state.config) { mutableStateOf(state.config.sshHost) }
    var sshPortText by remember(state.config) { mutableStateOf(state.config.sshPort.toString()) }
    var requireVpn by remember(state.config) { mutableStateOf(state.config.requireVpn) }
    var keyPassphrase by remember { mutableStateOf("") }
    var showPasteKey by remember { mutableStateOf(false) }
    var pastedKey by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val editableTabs = remember(state.config) {
        mutableStateListOf<TabConfig>().apply { addAll(state.config.tabs) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = YalaPalette.Surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text("YaLa Settings", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = YalaPalette.Accent)
            Spacer(Modifier.height(10.dp))

            // Primary fast provisioning: Scan QR code (bundle, yalt.toml, or SSH private key)
            Button(
                onClick = { onScanQr(keyPassphrase) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Scan QR (Config, Key, or Bundle)")
            }
            Spacer(Modifier.height(8.dp))

            // Quick actions: import desktop yalt.toml or load vanityhost preset
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickTomlFile) {
                    Icon(Icons.Default.FileOpen, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Import yalt.toml")
                }
                OutlinedButton(
                    onClick = {
                        val preset = YaltConfig.vanityhostPreset(sshHost.ifBlank { "viewer@198.51.100.10" })
                        title = preset.title
                        requireVpn = true
                        editableTabs.clear()
                        editableTabs.addAll(preset.tabs)
                    }
                ) {
                    Text("vanityhost preset")
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = YalaPalette.Border)
            Spacer(Modifier.height(10.dp))

            // SSH Key vault section
            Text("SSH Private Key (Android Keystore)", fontWeight = FontWeight.SemiBold, color = YalaPalette.Text)
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (state.hasPrivateKey) {
                    "Loaded: ${state.privateKeyLabel.ifBlank { "stored key" }}"
                } else {
                    "No private key imported yet (Ed25519 OpenSSH key recommended)"
                },
                fontSize = 12.sp,
                color = if (state.hasPrivateKey) YalaPalette.LiveGreen else YalaPalette.UnreadAmber,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = keyPassphrase,
                    onValueChange = { keyPassphrase = it },
                    label = { Text("Optional key passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                if (state.hasPrivateKey) {
                    OutlinedButton(
                        onClick = {
                            onSavePassphrase(keyPassphrase)
                            onDismiss()
                        }
                    ) {
                        Text("Apply")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onPickPrivateKeyFile(keyPassphrase) }) {
                    Icon(Icons.Default.Key, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Import Key File")
                }
                OutlinedButton(onClick = { showPasteKey = !showPasteKey }) {
                    Text(if (showPasteKey) "Hide Paste" else "Paste Key")
                }
                if (state.hasPrivateKey) {
                    TextButton(onClick = onClearPrivateKey) {
                        Text("Clear", color = YalaPalette.AlertRed)
                    }
                }
            }

            if (showPasteKey) {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pastedKey,
                    onValueChange = { pastedKey = it },
                    label = { Text("Paste OpenSSH / PEM private key") },
                    minLines = 4,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        if (pastedKey.isNotBlank()) {
                            onPastePrivateKey(pastedKey.trim() + "\n", keyPassphrase)
                            pastedKey = ""
                            showPasteKey = false
                        }
                    }
                ) {
                    Text("Save Pasted Key")
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = YalaPalette.Border)
            Spacer(Modifier.height(10.dp))

            // Connection & Profile section
            Text("Connection", fontWeight = FontWeight.SemiBold, color = YalaPalette.Text)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = sshHost,
                    onValueChange = { sshHost = it },
                    label = { Text("ssh_host (user@ip)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = sshPortText,
                    onValueChange = { sshPortText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Port") },
                    singleLine = true,
                    modifier = Modifier.width(84.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Require active VPN (WireGuard) before connecting", fontSize = 13.sp, color = YalaPalette.Text)
                Switch(checked = requireVpn, onCheckedChange = { requireVpn = it })
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = YalaPalette.Border)
            Spacer(Modifier.height(10.dp))

            // Tabs editor
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Tabs (${editableTabs.size})", fontWeight = FontWeight.SemiBold, color = YalaPalette.Text)
                TextButton(
                    onClick = {
                        editableTabs.add(TabConfig("New tab", "journalctl -f", TabMode.STREAM))
                    }
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add tab")
                }
            }

            editableTabs.forEachIndexed { idx, tab ->
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = tab.title,
                        onValueChange = { editableTabs[idx] = tab.copy(title = it) },
                        label = { Text("Tab ${idx + 1} title") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    OutlinedButton(
                        onClick = {
                            val nextMode = if (tab.mode == TabMode.STREAM) TabMode.EVERY else TabMode.STREAM
                            editableTabs[idx] = tab.copy(mode = nextMode)
                        }
                    ) {
                        Text(if (tab.mode == TabMode.STREAM) "stream" else "every ${tab.intervalSecs}s", fontSize = 11.sp)
                    }
                    IconButton(
                        onClick = { if (editableTabs.size > 1) editableTabs.removeAt(idx) },
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete tab", tint = YalaPalette.AlertRed)
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = tab.command,
                    onValueChange = { editableTabs[idx] = tab.copy(command = it) },
                    label = { Text("Remote command") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state.pinnedHostKeys.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = YalaPalette.Border)
                Spacer(Modifier.height(10.dp))
                Text("Pinned SSH Host Keys", fontWeight = FontWeight.SemiBold, color = YalaPalette.Text)
                for (hk in state.pinnedHostKeys) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${hk.hostPortKey} (${hk.keyType})", fontSize = 12.5.sp, color = YalaPalette.Text)
                            Text(
                                hk.sha256Fingerprint,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                color = YalaPalette.TextMuted,
                            )
                        }
                        IconButton(onClick = { onRemoveHostKey(hk.hostPortKey) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Unpin", tint = YalaPalette.AlertRed)
                        }
                    }
                }
            }

            errorText?.let { err ->
                Spacer(Modifier.height(8.dp))
                Text(err, color = YalaPalette.AlertRed, fontSize = 12.5.sp)
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val port = sshPortText.toIntOrNull() ?: 22
                        val candidate = YaltConfig(
                            title = title.trim().ifEmpty { "YaLa" },
                            sshHost = sshHost.trim(),
                            sshPort = port,
                            sshArgs = state.config.sshArgs,
                            wgInterface = if (requireVpn) state.config.wgInterface.ifBlank { "wg0" } else "",
                            requireVpn = requireVpn,
                            tabs = editableTabs.toList(),
                        )
                        val errs = candidate.validate()
                        if (errs.isNotEmpty()) {
                            errorText = errs.joinToString("\n")
                        } else {
                            errorText = null
                            onSaveConfig(candidate)
                            onDismiss()
                        }
                    }
                ) {
                    Text("Save & Connect")
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
