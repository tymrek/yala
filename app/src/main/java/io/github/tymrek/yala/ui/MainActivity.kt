// SPDX-License-Identifier: MIT OR Apache-2.0
package io.github.tymrek.yala.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val vm: YalaViewModel by viewModels()
    private var showSettings by mutableStateOf(false)
    private var showQrScanner by mutableStateOf(false)
    private var pendingKeyPassphrase: String = ""
    private var pendingQrPassphrase: String = ""

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            vm.showMessage("Camera permission is required to scan QR codes")
        }
    }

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
                        onScanQr = { passphrase -> launchQrScanner(passphrase) },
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
                        onSavePassphrase = { passphrase ->
                            vm.updatePassphrase(passphrase.ifEmpty { null })
                        },
                        onClearPrivateKey = vm::clearPrivateKey,
                        onSaveConfig = { cfg -> vm.applyConfig(cfg) },
                        onRemoveHostKey = vm::removePinnedHostKey,
                    )
                }

                if (showQrScanner) {
                    QrScannerDialog(
                        hintText = "Point at a QR from tools/yala-qr (all-in-one bundle, yalt.toml, or Ed25519 private key)",
                        onScanned = { payload ->
                            showQrScanner = false
                            val pass = pendingQrPassphrase
                            pendingQrPassphrase = ""
                            vm.importQrPayload(payload, pass).onSuccess {
                                showSettings = false
                            }.onFailure { err ->
                                vm.showMessage("QR error: ${err.message}")
                            }
                        },
                        onDismiss = {
                            showQrScanner = false
                            pendingQrPassphrase = ""
                        },
                    )
                }
            }
        }
    }

    private fun launchQrScanner(passphrase: String) {
        pendingQrPassphrase = passphrase
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            showQrScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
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
