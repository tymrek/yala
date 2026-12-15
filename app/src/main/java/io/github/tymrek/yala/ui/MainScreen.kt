// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tymrek.yala.core.LogColors
import io.github.tymrek.yala.core.LogParser
import io.github.tymrek.yala.core.TabMode

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainScreen(
    state: YalaUiState,
    onSelectTab: (Int) -> Unit,
    onFilterChange: (Int, String) -> Unit,
    onFollowChange: (Int, Boolean) -> Unit,
    onToggleSelectLine: (Int, Long) -> Unit,
    onClearSelection: (Int) -> Unit,
    onCopyText: (label: String, text: String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onAdjustFont: (Float) -> Unit,
    onToggleWrap: () -> Unit,
    onReconnect: () -> Unit,
    onOpenWireGuard: () -> Unit,
    onOpenSettings: () -> Unit,
    onAcceptHostKey: () -> Unit,
    onRejectHostKey: () -> Unit,
    onSnackbarShown: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var actionLine by remember { mutableStateOf<LogLine?>(null) }
    var showFilterBar by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onSnackbarShown()
        }
    }

    val activeTab = state.tabs.getOrNull(state.selectedTabIndex)
    val inMultiSelect = activeTab != null && activeTab.selectedSeqs.isNotEmpty()

    Scaffold(
        containerColor = YalaPalette.Bg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .statusBarsPadding(),
        ) {
            // Single compact top bar: either multi-select bar OR [scrollable tabs + icons]
            if (inMultiSelect && activeTab != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .background(YalaPalette.SurfaceAlt)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { onClearSelection(state.selectedTabIndex) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel selection")
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${activeTab.selectedSeqs.size} selected",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YalaPalette.Text,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            val text = activeTab.lines
                                .filter { it.seq in activeTab.selectedSeqs }
                                .joinToString("\n") { LogParser.stripAnsi(it.raw) }
                            onCopyText("${activeTab.selectedSeqs.size} lines", text)
                            onClearSelection(state.selectedTabIndex)
                        }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy", fontSize = 13.sp)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(YalaPalette.Surface),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.tabs.isNotEmpty()) {
                        ScrollableTabRow(
                            selectedTabIndex = state.selectedTabIndex.coerceIn(0, state.tabs.lastIndex),
                            containerColor = YalaPalette.Surface,
                            contentColor = YalaPalette.Accent,
                            edgePadding = 4.dp,
                            divider = {},
                            modifier = Modifier.weight(1f),
                        ) {
                            state.tabs.forEachIndexed { idx, tab ->
                                val selected = idx == state.selectedTabIndex
                                val bg = if (tab.alert) YalaPalette.AlertRedBg else Color.Transparent
                                Tab(
                                    selected = selected,
                                    onClick = { onSelectTab(idx) },
                                    modifier = Modifier
                                        .height(40.dp)
                                        .background(bg),
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            StatusDot(tab = tab)
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = tab.config.title,
                                                color = when {
                                                    tab.alert -> YalaPalette.AlertRed
                                                    selected -> YalaPalette.Accent
                                                    tab.unread > 0 -> YalaPalette.UnreadAmber
                                                    else -> YalaPalette.Text
                                                },
                                                fontWeight = if (selected || tab.alert) FontWeight.Bold else FontWeight.Normal,
                                                fontSize = 12.5.sp,
                                                maxLines = 1,
                                            )
                                            if (tab.unread > 0 && !selected) {
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = if (tab.unread > 99) "99+" else "${tab.unread}",
                                                    fontSize = 9.5.sp,
                                                    color = Color.Black,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (tab.alert) YalaPalette.AlertRed else YalaPalette.UnreadAmber)
                                                        .padding(horizontal = 4.dp, vertical = 0.5.dp),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }

                    if (activeTab != null && activeTab.config.mode == TabMode.STREAM) {
                        IconButton(
                            onClick = { onFollowChange(state.selectedTabIndex, !activeTab.follow) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                Icons.Default.ArrowDownward,
                                contentDescription = "Follow tail",
                                tint = if (activeTab.follow) YalaPalette.LiveGreen else YalaPalette.TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = { showFilterBar = !showFilterBar },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = "Toggle filter",
                            tint = when {
                                activeTab?.filter?.isNotEmpty() == true -> YalaPalette.UnreadAmber
                                showFilterBar -> YalaPalette.Accent
                                else -> YalaPalette.TextMuted
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "Menu",
                                tint = YalaPalette.TextMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = YalaPalette.SurfaceAlt,
                        ) {
                            DropdownMenuItem(
                                enabled = false,
                                text = {
                                    Text(
                                        text = buildString {
                                            append(state.config.sshHost)
                                            if (activeTab != null) {
                                                append(" · ")
                                                append(activeTab.status)
                                            }
                                        },
                                        fontSize = 11.5.sp,
                                        color = when {
                                            activeTab?.status == "live" -> YalaPalette.LiveGreen
                                            activeTab?.status?.startsWith("error") == true -> YalaPalette.AlertRed
                                            else -> YalaPalette.TextMuted
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = {},
                            )
                            HorizontalDivider(color = YalaPalette.Border)
                            DropdownMenuItem(
                                text = { Text("Font size + (${state.fontSizeSp.toInt()}sp)") },
                                onClick = { onAdjustFont(1f) },
                            )
                            DropdownMenuItem(
                                text = { Text("Font size - (${state.fontSizeSp.toInt()}sp)") },
                                onClick = { onAdjustFont(-1f) },
                            )
                            DropdownMenuItem(
                                text = { Text("Word wrap") },
                                leadingIcon = {
                                    Icon(
                                        if (state.wordWrap) Icons.Default.Check else Icons.AutoMirrored.Filled.WrapText,
                                        contentDescription = null,
                                        tint = if (state.wordWrap) YalaPalette.LiveGreen else YalaPalette.TextMuted,
                                    )
                                },
                                onClick = {
                                    onToggleWrap()
                                    showOverflowMenu = false
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Reconnect") },
                                leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onReconnect()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Settings") },
                                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                onClick = {
                                    showOverflowMenu = false
                                    onOpenSettings()
                                },
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = YalaPalette.Border)

            if (state.config.requireVpn && !state.vpnActive) {
                VpnDownBanner(onOpenWireGuard = onOpenWireGuard)
            }
            if (!state.hasPrivateKey) {
                MissingKeyBanner(onOpenSettings = onOpenSettings)
            }

            if (activeTab != null) {
                if (showFilterBar || activeTab.filter.isNotEmpty()) {
                    FilterBar(
                        filter = activeTab.filter,
                        onFilterChange = { onFilterChange(state.selectedTabIndex, it) },
                        onClose = {
                            onFilterChange(state.selectedTabIndex, "")
                            showFilterBar = false
                        },
                    )
                    HorizontalDivider(color = YalaPalette.Border)
                }

                LogViewer(
                    tab = activeTab,
                    fontSizeSp = state.fontSizeSp,
                    wordWrap = state.wordWrap,
                    onFollowChange = { onFollowChange(state.selectedTabIndex, it) },
                    onLineTap = { line ->
                        if (activeTab.selectedSeqs.isNotEmpty()) {
                            onToggleSelectLine(state.selectedTabIndex, line.seq)
                        } else {
                            actionLine = line
                        }
                    },
                    onLineLongPress = { line ->
                        onToggleSelectLine(state.selectedTabIndex, line.seq)
                    },
                )
            }
        }
    }

    actionLine?.let { line ->
        LineActionsSheet(
            line = line,
            onDismiss = { actionLine = null },
            onCopyText = onCopyText,
            onOpenUrl = onOpenUrl,
            onToggleMultiSelect = { onToggleSelectLine(state.selectedTabIndex, line.seq) },
        )
    }

    state.pendingHostKey?.let { prompt ->
        HostKeyDialog(
            prompt = prompt,
            onTrustAndPin = onAcceptHostKey,
            onReject = onRejectHostKey,
        )
    }
}

@Composable
private fun StatusDot(tab: TabUiState) {
    val color = when {
        tab.alert -> YalaPalette.AlertRed
        tab.status == "live" -> YalaPalette.LiveGreen
        tab.status.startsWith("error") || tab.status == "verify host key" -> YalaPalette.AlertRed
        else -> YalaPalette.UnreadAmber
    }
    Box(
        modifier = Modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun VpnDownBanner(onOpenWireGuard: () -> Unit) {
    Surface(
        color = Color(0xFF3D2808),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "VPN / WireGuard is down — waiting to connect",
                color = YalaPalette.UnreadAmber,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenWireGuard) {
                Text("Open WireGuard", color = YalaPalette.Accent, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun MissingKeyBanner(onOpenSettings: () -> Unit) {
    Surface(
        color = Color(0xFF1F2A3A),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    Icons.Default.VpnKey,
                    contentDescription = null,
                    tint = YalaPalette.Accent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Import your SSH private key & yalt.toml to connect",
                    color = YalaPalette.Text,
                    fontSize = 12.sp,
                )
            }
            Button(
                onClick = onOpenSettings,
                colors = ButtonDefaults.buttonColors(containerColor = YalaPalette.Accent),
            ) {
                Text("Setup", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun FilterBar(
    filter: String,
    onFilterChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(YalaPalette.Surface)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(YalaPalette.Bg)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = YalaPalette.TextMuted,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (filter.isEmpty()) {
                    Text("Filter lines...", color = YalaPalette.TextMuted, fontSize = 12.5.sp)
                }
                BasicTextField(
                    value = filter,
                    onValueChange = onFilterChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = YalaPalette.Text,
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                    ),
                    cursorBrush = SolidColor(YalaPalette.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(22.dp),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close filter", modifier = Modifier.size(15.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LogViewer(
    tab: TabUiState,
    fontSizeSp: Float,
    wordWrap: Boolean,
    onFollowChange: (Boolean) -> Unit,
    onLineTap: (LogLine) -> Unit,
    onLineLongPress: (LogLine) -> Unit,
) {
    val visibleLines = remember(tab.lines, tab.filter) {
        if (tab.filter.isBlank()) {
            tab.lines
        } else {
            val needle = tab.filter.lowercase()
            tab.lines.filter { LogParser.stripAnsi(it.raw).lowercase().contains(needle) }
        }
    }

    val listState = rememberLazyListState()
    val hScroll = rememberScrollState()

    LaunchedEffect(visibleLines.size, tab.follow) {
        if (tab.follow && tab.config.mode == TabMode.STREAM && visibleLines.isNotEmpty()) {
            listState.scrollToItem(visibleLines.lastIndex)
        }
    }

    // Pause follow when the user manually scrolls away from the bottom.
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && tab.config.mode == TabMode.STREAM) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val atBottom = lastVisible >= (visibleLines.lastIndex - 1).coerceAtLeast(0)
            if (!atBottom && tab.follow) {
                onFollowChange(false)
            }
        }
    }

    if (visibleLines.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = if (tab.filter.isNotBlank()) {
                    "No lines match '${tab.filter}'"
                } else {
                    "Waiting for output (${tab.status})…"
                },
                color = YalaPalette.TextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
            )
        }
        return
    }

    val contentModifier = if (wordWrap) {
        Modifier.fillMaxSize()
    } else {
        Modifier
            .fillMaxSize()
            .horizontalScroll(hScroll)
    }

    Box(modifier = contentModifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            items(visibleLines, key = { it.seq }) { line ->
                val selected = line.seq in tab.selectedSeqs
                val annotated = remember(line.raw) {
                    val spans = LogParser.parseLineSpans(line.raw, LogColors.BASE_DARK)
                    buildAnnotatedString {
                        for (sp in spans) {
                            withStyle(
                                SpanStyle(
                                    color = Color(sp.fgArgb),
                                    background = if (sp.bgArgb != LogColors.TRANSPARENT) {
                                        Color(sp.bgArgb)
                                    } else {
                                        Color.Unspecified
                                    },
                                    textDecoration = if (sp.isUrl) {
                                        TextDecoration.Underline
                                    } else {
                                        TextDecoration.None
                                    },
                                )
                            ) {
                                append(sp.text)
                            }
                        }
                    }
                }
                Text(
                    text = annotated,
                    fontFamily = FontFamily.Monospace,
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.32f).sp,
                    softWrap = wordWrap,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (selected) YalaPalette.SelectedRowBg else Color.Transparent)
                        .combinedClickable(
                            onClick = { onLineTap(line) },
                            onLongClick = { onLineLongPress(line) },
                        )
                        .padding(vertical = 1.5.dp, horizontal = 2.dp),
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
