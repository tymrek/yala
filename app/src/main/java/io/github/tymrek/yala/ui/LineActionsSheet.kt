// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tymrek.yala.core.LogParser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LineActionsSheet(
    line: LogLine,
    onDismiss: () -> Unit,
    onCopyText: (label: String, text: String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onToggleMultiSelect: () -> Unit,
) {
    val clean = LogParser.stripAnsi(line.raw)
    val ips = LogParser.findIps(line.raw)
    val urls = LogParser.findUrls(line.raw)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = YalaPalette.Surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = clean,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = YalaPalette.TextMuted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = YalaPalette.Border)

            ActionRow(
                icon = Icons.Default.ContentCopy,
                label = "Copy line",
                onClick = {
                    onCopyText("line", clean)
                    onDismiss()
                },
            )

            ActionRow(
                icon = Icons.Default.CheckBox,
                label = "Select / multi-select lines",
                onClick = {
                    onToggleMultiSelect()
                    onDismiss()
                },
            )

            for (ip in ips) {
                ActionRow(
                    icon = Icons.Default.Router,
                    label = "Copy IP: $ip",
                    onClick = {
                        onCopyText("IP $ip", ip)
                        onDismiss()
                    },
                )
            }

            for (url in urls) {
                ActionRow(
                    icon = Icons.Default.Link,
                    label = "Open URL: $url",
                    onClick = {
                        onOpenUrl(url)
                        onDismiss()
                    },
                )
                ActionRow(
                    icon = Icons.Default.ContentCopy,
                    label = "Copy URL: $url",
                    onClick = {
                        onCopyText("URL", url)
                        onDismiss()
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = YalaPalette.Accent)
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            color = YalaPalette.Text,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
