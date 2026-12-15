// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.tymrek.yala.core.LogParser
import io.github.tymrek.yala.core.QrImport
import io.github.tymrek.yala.core.QrPayload
import io.github.tymrek.yala.core.ReconnectDeduper
import io.github.tymrek.yala.core.ReconnectEvent
import io.github.tymrek.yala.core.SshCommand
import io.github.tymrek.yala.core.TabConfig
import io.github.tymrek.yala.core.TabMode
import io.github.tymrek.yala.core.YaltConfig
import io.github.tymrek.yala.security.PinnedHostKey
import io.github.tymrek.yala.security.SecureKeyStore
import io.github.tymrek.yala.ssh.HostKeyPrompt
import io.github.tymrek.yala.ssh.HostKeyVerificationException
import io.github.tymrek.yala.ssh.SshSessionManager
import io.github.tymrek.yala.ssh.VpnMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class LogLine(
    val seq: Long,
    val raw: String,
)

data class TabUiState(
    val config: TabConfig,
    val lines: List<LogLine> = emptyList(),
    val nextSeq: Long = 0L,
    val unread: Int = 0,
    val alert: Boolean = false,
    val currentSig: String = "",
    val seenProblems: String = "",
    val status: String = "idle",
    val filter: String = "",
    val follow: Boolean = true,
    val selectedSeqs: Set<Long> = emptySet(),
)

data class YalaUiState(
    val config: YaltConfig = YaltConfig.vanityhostPreset(),
    val tabs: List<TabUiState> = emptyList(),
    val selectedTabIndex: Int = 0,
    val vpnActive: Boolean = false,
    val hasPrivateKey: Boolean = false,
    val privateKeyLabel: String = "",
    val pinnedHostKeys: List<PinnedHostKey> = emptyList(),
    val pendingHostKey: HostKeyPrompt? = null,
    val fontSizeSp: Float = 12.5f,
    val wordWrap: Boolean = false,
    val snackbarMessage: String? = null,
    val isForeground: Boolean = false,
)

class YalaViewModel(application: Application) : AndroidViewModel(application) {
    private val keyStore = SecureKeyStore(application)
    private val vpnMonitor = VpnMonitor(application)
    private val sshManager = SshSessionManager(keyStore)

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<YalaUiState> = _uiState.asStateFlow()

    private var runnerJob: Job? = null

    init {
        viewModelScope.launch {
            vpnMonitor.observeVpnActive().collect { active ->
                val wasActive = _uiState.value.vpnActive
                _uiState.update { it.copy(vpnActive = active) }
                if (active && !wasActive && _uiState.value.isForeground) {
                    restartConnections()
                }
            }
        }
    }

    private fun loadInitialState(): YalaUiState {
        val loadedConfig = keyStore.loadConfigToml()
            ?.let { YaltConfig.parseToml(it).getOrNull() }
            ?: YaltConfig.vanityhostPreset()
        return YalaUiState(
            config = loadedConfig,
            tabs = loadedConfig.tabs.map { TabUiState(config = it) },
            selectedTabIndex = 0,
            vpnActive = vpnMonitor.isVpnActive(),
            hasPrivateKey = keyStore.hasPrivateKey(),
            privateKeyLabel = keyStore.privateKeyLabel(),
            pinnedHostKeys = keyStore.loadPinnedHostKeys().values.toList(),
            fontSizeSp = keyStore.getFontSizeSp(),
            wordWrap = keyStore.getWordWrap(),
        )
    }

    fun onForeground() {
        if (_uiState.value.isForeground) return
        _uiState.update { it.copy(isForeground = true, vpnActive = vpnMonitor.isVpnActive()) }
        restartConnections()
    }

    fun onBackground() {
        _uiState.update { it.copy(isForeground = false) }
        runnerJob?.cancel()
        runnerJob = null
        viewModelScope.launch {
            sshManager.disconnect()
            _uiState.update { st ->
                st.copy(tabs = st.tabs.map { it.copy(status = "paused") })
            }
        }
    }

    fun openWireGuard(): Boolean = vpnMonitor.openWireGuardApp()

    fun selectTab(index: Int) {
        _uiState.update { st ->
            if (index !in st.tabs.indices) return@update st
            val updated = st.tabs.mapIndexed { i, tab ->
                if (i == index) {
                    tab.copy(
                        unread = 0,
                        alert = false,
                        seenProblems = if (tab.alert && tab.currentSig.isNotEmpty()) {
                            tab.currentSig
                        } else {
                            tab.seenProblems
                        },
                    )
                } else {
                    tab
                }
            }
            st.copy(selectedTabIndex = index, tabs = updated)
        }
    }

    fun setFilter(tabIndex: Int, query: String) {
        updateTab(tabIndex) { it.copy(filter = query) }
    }

    fun setFollow(tabIndex: Int, follow: Boolean) {
        updateTab(tabIndex) { it.copy(follow = follow) }
    }

    fun toggleLineSelection(tabIndex: Int, seq: Long) {
        updateTab(tabIndex) { tab ->
            val next = if (seq in tab.selectedSeqs) {
                tab.selectedSeqs - seq
            } else {
                tab.selectedSeqs + seq
            }
            tab.copy(selectedSeqs = next)
        }
    }

    fun clearSelection(tabIndex: Int) {
        updateTab(tabIndex) { it.copy(selectedSeqs = emptySet()) }
    }

    fun adjustFontSize(delta: Float) {
        val next = (_uiState.value.fontSizeSp + delta).coerceIn(9f, 22f)
        keyStore.setFontSizeSp(next)
        _uiState.update { it.copy(fontSizeSp = next) }
    }

    fun toggleWordWrap() {
        val next = !_uiState.value.wordWrap
        keyStore.setWordWrap(next)
        _uiState.update { it.copy(wordWrap = next) }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun importConfigToml(rawToml: String): Result<Unit> {
        val parsed = YaltConfig.parseToml(rawToml)
        return parsed.map { cfg ->
            applyConfig(cfg, "Imported yalt.toml (${cfg.tabs.size} tabs)")
        }
    }

    fun importQrPayload(rawQr: String, passphrase: String? = null): Result<String> {
        return QrPayload.parse(rawQr).map { imported ->
            when (imported) {
                is QrImport.ConfigOnly -> {
                    applyConfig(imported.config, "Scanned yalt.toml (${imported.config.tabs.size} tabs)")
                    "Imported config (${imported.config.tabs.size} tabs)"
                }
                is QrImport.KeyOnly -> {
                    savePrivateKey(imported.keyBytes, passphrase?.ifEmpty { null }, imported.label)
                    "Imported SSH key into Android Keystore"
                }
                is QrImport.Bundle -> {
                    val parts = mutableListOf<String>()
                    imported.hostKey?.let { hk ->
                        keyStore.pinHostKey(hk.hostPortKey, hk.keyType, hk.keyBytes)
                        parts.add("host key")
                    }
                    imported.keyBytes?.let { kb ->
                        keyStore.savePrivateKey(kb, passphrase?.ifEmpty { null }, imported.keyLabel)
                        parts.add("SSH key")
                    }
                    imported.config?.let { cfg ->
                        keyStore.saveConfigToml(cfg.toToml())
                        parts.add("config (${cfg.tabs.size} tabs)")
                    }
                    val summary = "QR imported: ${parts.joinToString(" + ")}"
                    _uiState.update { st ->
                        val nextCfg = imported.config ?: st.config
                        val nextTabs = if (imported.config != null) {
                            nextCfg.tabs.map { TabUiState(config = it) }
                        } else {
                            st.tabs
                        }
                        st.copy(
                            config = nextCfg,
                            tabs = nextTabs,
                            selectedTabIndex = if (imported.config != null) 0 else st.selectedTabIndex,
                            hasPrivateKey = keyStore.hasPrivateKey(),
                            privateKeyLabel = keyStore.privateKeyLabel(),
                            pinnedHostKeys = keyStore.loadPinnedHostKeys().values.toList(),
                            pendingHostKey = null,
                            snackbarMessage = summary,
                        )
                    }
                    if (_uiState.value.isForeground) {
                        restartConnections()
                    }
                    summary
                }
            }
        }
    }

    fun applyConfig(newConfig: YaltConfig, message: String = "Configuration saved") {
        keyStore.saveConfigToml(newConfig.toToml())
        _uiState.update { st ->
            st.copy(
                config = newConfig,
                tabs = newConfig.tabs.map { TabUiState(config = it) },
                selectedTabIndex = 0,
                pendingHostKey = null,
                snackbarMessage = message,
            )
        }
        if (_uiState.value.isForeground) {
            restartConnections()
        }
    }

    fun savePrivateKey(keyBytes: ByteArray, passphrase: String?, label: String) {
        keyStore.savePrivateKey(keyBytes, passphrase, label)
        _uiState.update {
            it.copy(
                hasPrivateKey = true,
                privateKeyLabel = label,
                snackbarMessage = "SSH key stored in Android Keystore ($label)",
            )
        }
        if (_uiState.value.isForeground) {
            restartConnections()
        }
    }

    fun updatePassphrase(passphrase: String?) {
        keyStore.savePassphrase(passphrase)
        _uiState.update {
            it.copy(
                snackbarMessage = if (passphrase.isNullOrEmpty()) {
                    "Passphrase cleared"
                } else {
                    "Passphrase saved in Android Keystore — reconnecting"
                }
            )
        }
        if (_uiState.value.isForeground) {
            restartConnections()
        }
    }

    fun clearPrivateKey() {
        keyStore.clearPrivateKey()
        _uiState.update {
            it.copy(
                hasPrivateKey = false,
                privateKeyLabel = "",
                snackbarMessage = "SSH key removed",
            )
        }
        restartConnections()
    }

    fun acceptPendingHostKey() {
        val prompt = _uiState.value.pendingHostKey ?: return
        keyStore.pinHostKey(prompt.hostPortKey, prompt.keyType, prompt.rawKey)
        _uiState.update {
            it.copy(
                pendingHostKey = null,
                pinnedHostKeys = keyStore.loadPinnedHostKeys().values.toList(),
                snackbarMessage = "Pinned host key for ${prompt.hostPortKey}",
            )
        }
        restartConnections()
    }

    fun rejectPendingHostKey() {
        _uiState.update {
            it.copy(
                pendingHostKey = null,
                snackbarMessage = "Host key rejected — staying disconnected",
            )
        }
    }

    fun removePinnedHostKey(hostPortKey: String) {
        keyStore.removePinnedHostKey(hostPortKey)
        _uiState.update {
            it.copy(
                pinnedHostKeys = keyStore.loadPinnedHostKeys().values.toList(),
                snackbarMessage = "Removed pinned key for $hostPortKey",
            )
        }
    }

    fun reconnectNow() {
        restartConnections()
    }

    private fun restartConnections() {
        runnerJob?.cancel()
        runnerJob = viewModelScope.launch {
            sshManager.disconnect()
            val cfg = _uiState.value.config
            val endpointRes = cfg.resolveEndpoint()
            if (endpointRes.isFailure) {
                val msg = endpointRes.exceptionOrNull()?.message ?: "invalid ssh_host"
                setAllTabStatus("config error: $msg")
                return@launch
            }
            if (!keyStore.hasPrivateKey()) {
                setAllTabStatus("no SSH key (open Settings)")
                return@launch
            }
            val endpoint = endpointRes.getOrThrow()

            cfg.tabs.forEachIndexed { tabIndex, tabCfg ->
                launch {
                    when (tabCfg.mode) {
                        TabMode.STREAM -> runStreamTab(tabIndex, tabCfg, endpoint, cfg.requireVpn)
                        TabMode.EVERY -> runEveryTab(tabIndex, tabCfg, endpoint, cfg.requireVpn)
                    }
                }
            }
        }
    }

    private suspend fun runStreamTab(
        tabIndex: Int,
        tabCfg: TabConfig,
        endpoint: io.github.tymrek.yala.core.SshEndpoint,
        requireVpn: Boolean,
    ) {
        var first = true
        val deduper = ReconnectDeduper(ReconnectDeduper.DEFAULT_RECONNECT_BACKLOG)
        var backoffMs = 2_000L

        while (currentCoroutineContext().isActive) {
            if (requireVpn && !vpnMonitor.isVpnActive()) {
                updateTab(tabIndex) { it.copy(status = "waiting for VPN") }
                delay(3_000L)
                continue
            }
            if (_uiState.value.pendingHostKey != null) {
                updateTab(tabIndex) { it.copy(status = "verify host key") }
                delay(2_000L)
                continue
            }

            val cmd = SshCommand.buildExecCommand(tabCfg, isFirstConnect = first)
            updateTab(tabIndex) { it.copy(status = if (first) "connecting" else "reconnecting") }
            var sawLine = false

            try {
                sshManager.streamCommand(
                    endpoint = endpoint,
                    command = cmd,
                    onConnected = {
                        updateTab(tabIndex) { it.copy(status = "live") }
                        if (!first) deduper.startReconnect()
                        backoffMs = 2_000L
                    },
                    onLine = { rawLine ->
                        sawLine = true
                        val events = deduper.push(rawLine)
                        if (events.isNotEmpty()) {
                            applyStreamEvents(tabIndex, events)
                        }
                    },
                )
                if (deduper.isReconnecting) {
                    applyStreamEvents(tabIndex, deduper.finishBacklog())
                }
                if (sawLine) first = false
                updateTab(tabIndex) { it.copy(status = "reconnecting") }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (hk: HostKeyVerificationException) {
                deduper.abortReconnect()
                _uiState.update { st ->
                    if (st.pendingHostKey == null) st.copy(pendingHostKey = hk.prompt) else st
                }
                updateTab(tabIndex) { it.copy(status = "verify host key") }
                delay(3_000L)
            } catch (e: Exception) {
                deduper.abortReconnect()
                val msg = (e.message ?: e::class.java.simpleName).take(80)
                updateTab(tabIndex) { it.copy(status = "error: $msg") }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            }
        }
    }

    private suspend fun runEveryTab(
        tabIndex: Int,
        tabCfg: TabConfig,
        endpoint: io.github.tymrek.yala.core.SshEndpoint,
        requireVpn: Boolean,
    ) {
        val cmd = SshCommand.buildExecCommand(tabCfg, isFirstConnect = true)
        val intervalMs = (tabCfg.intervalSecs.coerceAtLeast(1)) * 1_000L

        while (currentCoroutineContext().isActive) {
            if (requireVpn && !vpnMonitor.isVpnActive()) {
                updateTab(tabIndex) { it.copy(status = "waiting for VPN") }
                delay(3_000L)
                continue
            }
            if (_uiState.value.pendingHostKey != null) {
                updateTab(tabIndex) { it.copy(status = "verify host key") }
                delay(2_000L)
                continue
            }

            updateTab(tabIndex) { it.copy(status = "refreshing") }
            try {
                val lines = sshManager.runOnce(endpoint, cmd)
                applyReplace(tabIndex, lines)
                updateTab(tabIndex) { it.copy(status = "live") }
            } catch (ce: CancellationException) {
                throw ce
            } catch (hk: HostKeyVerificationException) {
                _uiState.update { st ->
                    if (st.pendingHostKey == null) st.copy(pendingHostKey = hk.prompt) else st
                }
                updateTab(tabIndex) { it.copy(status = "verify host key") }
            } catch (e: Exception) {
                val msg = (e.message ?: e::class.java.simpleName).take(80)
                updateTab(tabIndex) { it.copy(status = "error: $msg") }
            }
            delay(intervalMs)
        }
    }

    private fun applyStreamEvents(tabIndex: Int, events: List<ReconnectEvent>) {
        _uiState.update { st ->
            if (tabIndex !in st.tabs.indices) return@update st
            val isSelected = tabIndex == st.selectedTabIndex
            val tab = st.tabs[tabIndex]
            val mutableLines = tab.lines.toMutableList()
            var nextSeq = tab.nextSeq
            var unread = tab.unread
            var alert = tab.alert
            var picked = tab.selectedSeqs

            for (ev in events) {
                val (raw, isMarker) = when (ev) {
                    ReconnectEvent.Marker -> ReconnectDeduper.RECONNECTED_MARKER to true
                    is ReconnectEvent.Line -> ev.text to false
                }
                mutableLines.add(LogLine(nextSeq, raw))
                nextSeq++
                if (!isMarker && !isSelected) {
                    unread++
                    if (LogParser.isStreamAlertLine(raw)) {
                        alert = true
                    }
                }
            }
            if (mutableLines.size > MAX_LINES) {
                val dropCount = mutableLines.size - MAX_LINES
                val droppedSeqs = mutableLines.subList(0, dropCount).map { it.seq }.toSet()
                mutableLines.subList(0, dropCount).clear()
                if (picked.isNotEmpty()) {
                    picked = picked - droppedSeqs
                }
            }

            val updatedTab = tab.copy(
                lines = mutableLines,
                nextSeq = nextSeq,
                unread = unread,
                alert = alert,
                selectedSeqs = picked,
            )
            st.copy(tabs = st.tabs.toMutableList().apply { set(tabIndex, updatedTab) })
        }
    }

    private fun applyReplace(tabIndex: Int, newLines: List<String>) {
        _uiState.update { st ->
            if (tabIndex !in st.tabs.indices) return@update st
            val isSelected = tabIndex == st.selectedTabIndex
            val tab = st.tabs[tabIndex]
            val sig = LogParser.problemSignature(newLines)

            var seen = if (sig.isEmpty()) "" else tab.seenProblems
            if (isSelected && sig.isNotEmpty() && sig != seen) {
                seen = sig
            }
            val alert = sig.isNotEmpty() && sig != seen
            val lines = if (tab.selectedSeqs.isEmpty()) {
                newLines.mapIndexed { idx, s -> LogLine(idx.toLong(), s) }
            } else {
                tab.lines
            }
            val updatedTab = tab.copy(
                lines = lines,
                nextSeq = lines.size.toLong(),
                currentSig = sig,
                seenProblems = seen,
                alert = alert,
            )
            st.copy(tabs = st.tabs.toMutableList().apply { set(tabIndex, updatedTab) })
        }
    }

    private fun updateTab(tabIndex: Int, transform: (TabUiState) -> TabUiState) {
        _uiState.update { st ->
            if (tabIndex !in st.tabs.indices) return@update st
            val next = st.tabs.toMutableList()
            next[tabIndex] = transform(next[tabIndex])
            st.copy(tabs = next)
        }
    }

    private fun setAllTabStatus(status: String) {
        _uiState.update { st ->
            st.copy(tabs = st.tabs.map { it.copy(status = status) })
        }
    }

    override fun onCleared() {
        super.onCleared()
        runnerJob?.cancel()
    }

    companion object {
        const val MAX_LINES = 5_000
    }
}
