// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object YalaPalette {
    val Bg = Color(0xFF0D1117)
    val Surface = Color(0xFF161B22)
    val SurfaceAlt = Color(0xFF1F2630)
    val Border = Color(0xFF30363D)
    val Text = Color(0xFFD8DEE9)
    val TextMuted = Color(0xFF8B949E)
    val Accent = Color(0xFF6EC8EB)
    val LiveGreen = Color(0xFF78DC78)
    val UnreadAmber = Color(0xFFE3B341)
    val AlertRed = Color(0xFFFF5A5A)
    val AlertRedBg = Color(0xFF4A1818)
    val SelectedRowBg = Color(0xFF1F3550)
}

private val YalaDarkScheme = darkColorScheme(
    primary = YalaPalette.Accent,
    onPrimary = Color(0xFF061621),
    secondary = YalaPalette.LiveGreen,
    background = YalaPalette.Bg,
    onBackground = YalaPalette.Text,
    surface = YalaPalette.Surface,
    onSurface = YalaPalette.Text,
    surfaceVariant = YalaPalette.SurfaceAlt,
    onSurfaceVariant = YalaPalette.TextMuted,
    error = YalaPalette.AlertRed,
    outline = YalaPalette.Border,
)

@Composable
fun YalaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = YalaDarkScheme,
        content = content,
    )
}
