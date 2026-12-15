// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tymrek.yala.ssh.HostKeyPrompt

@Composable
fun HostKeyDialog(
    prompt: HostKeyPrompt,
    onTrustAndPin: () -> Unit,
    onReject: () -> Unit,
) {
    val isMismatch = prompt.mismatchPreviousFingerprint != null
    AlertDialog(
        onDismissRequest = onReject,
        containerColor = YalaPalette.Surface,
        title = {
            Text(
                text = if (isMismatch) "SSH Host Key CHANGED!" else "Verify SSH Host Key",
                color = if (isMismatch) YalaPalette.AlertRed else YalaPalette.Accent,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                if (isMismatch) {
                    Text(
                        text = "WARNING: The remote host key for ${prompt.hostPortKey} does not " +
                            "match the previously pinned key. Only replace it if you intentionally " +
                            "rebuilt the server or rotated its SSH host key.",
                        color = YalaPalette.AlertRed,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Previous pinned fingerprint:", color = YalaPalette.TextMuted, fontSize = 12.sp)
                    Text(
                        text = prompt.mismatchPreviousFingerprint ?: "",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = YalaPalette.Text,
                    )
                    Spacer(Modifier.height(8.dp))
                } else {
                    Text(
                        text = "First connection to ${prompt.hostPortKey}. Compare this SHA-256 " +
                            "fingerprint against `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` " +
                            "on your server before pinning:",
                        color = YalaPalette.Text,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Text("Key type: ${prompt.keyType}", color = YalaPalette.TextMuted, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = prompt.sha256Fingerprint,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = YalaPalette.LiveGreen,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onTrustAndPin,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isMismatch) YalaPalette.AlertRed else YalaPalette.Accent,
                ),
            ) {
                Text(if (isMismatch) "Replace Pinned Key" else "Trust & Pin")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onReject) {
                Text("Reject")
            }
        },
    )
}
