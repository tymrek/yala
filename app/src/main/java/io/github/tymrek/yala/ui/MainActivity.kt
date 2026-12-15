// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private val vm: YalaViewModel by viewModels()
    private var showSettings by mutableStateOf(false)
    private var pendingKeyPassphrase: String = ""

    private val pickTomlLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("Could not read selected file")
        }.onSuccess { text ->
            vm.importConfigToml(text).onFailure { err ->
                vm.showMessage("Invalid yalt.toml: ${err.message}")
            }
        }.onFailure { err ->
            vm.showMessage("Failed to read file: ${err.message}")
        }
    }

    private val pickPrivateKeyLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val pass = pendingKeyPassphrase
        pendingKeyPassphrase = ""
        runCatching {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Could not read key file")
            val name = queryDisplayName(uri) ?: "imported_key"
            vm.savePrivateKey(bytes, pass.ifEmpty { null }, name)
        }.onFailure { err ->
            vm.showMessage("Failed to import key: ${err.message}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            YalaTheme {
                val state by vm.uiState.collectAsState()

                MainScreen(
                    state = state,
                    onSelectTab = vm::selectTab,
                    onFilterChange = vm::setFilter,
                    onFollowChange = vm::setFollow,
                    onToggleSelectLine = vm::toggleLineSelection,
                    onClearSelection = vm::clearSelection,
                    onCopyText = { label, text -> copyToClipboard(label, text) },
                    onOpenUrl = { url -> openExternalUrl(url) },
                    onAdjustFont = vm::adjustFontSize,
                    onToggleWrap = vm::toggleWordWrap,
                    onReconnect = vm::reconnectNow,
                    onOpenWireGuard = {
                        if (!vm.openWireGuard()) {
                            vm.showMessage("WireGuard app not found")
                        }
                    },
                    onOpenSettings = { showSettings = true },
                    onAcceptHostKey = vm::acceptPendingHostKey,
                    onRejectHostKey = vm::rejectPendingHostKey,
                    onSnackbarShown = vm::consumeSnackbar,
                )

                if (showSettings) {
                    SettingsSheet(
                        state = state,
                        onDismiss = { showSettings = false },
                        onPickTomlFile = { pickTomlLauncher.launch(arrayOf("*/*")) },
                        onPickPrivateKeyFile = { passphrase ->
                            pendingKeyPassphrase = passphrase
                            pickPrivateKeyLauncher.launch(arrayOf("*/*"))
                        },
                        onPastePrivateKey = { pem, passphrase ->
                            vm.savePrivateKey(
                                pem.toByteArray(Charsets.UTF_8),
                                passphrase.ifEmpty { null },
                                "pasted_key",
                            )
                        },
                        onClearPrivateKey = vm::clearPrivateKey,
                        onSaveConfig = { cfg -> vm.applyConfig(cfg) },
                        onRemoveHostKey = vm::removePinnedHostKey,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onForeground()
    }

    override fun onStop() {
        super.onStop()
        vm.onBackground()
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        vm.showMessage("Copied $label")
    }

    private fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        }.onFailure {
            vm.showMessage("Cannot open URL")
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }
}
