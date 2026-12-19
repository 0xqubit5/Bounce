package com.messageredirect.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.messageredirect.app.ui.HomeScreen
import com.messageredirect.app.ui.HomeViewModel
import com.messageredirect.app.ui.theme.MessageRedirectTheme
import com.messageredirect.app.util.NotificationHelper

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannel(this)

        setContent {
            MessageRedirectTheme {
                val viewModel: HomeViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.refreshPermissions()
                }

                var pickingForSender by remember { mutableStateOf(true) }
                val contactPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
                    val phoneUri = result.data?.data ?: return@rememberLauncherForActivityResult
                    val pickedNumber = readPickedPhoneNumber(phoneUri) ?: return@rememberLauncherForActivityResult
                    if (pickingForSender) {
                        viewModel.onSenderChange(pickedNumber)
                    } else {
                        viewModel.onReceiverChange(pickedNumber)
                    }
                }

                val launchContactPicker: (Boolean) -> Unit = { forSender ->
                    pickingForSender = forSender
                    val intent = Intent(
                        Intent.ACTION_PICK,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                    )
                    runCatching { contactPickerLauncher.launch(intent) }
                }

                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshPermissions()
                }

                LaunchedEffect(Unit) {
                    if (!uiState.permissions.allRequiredSmsGranted) {
                        permissionLauncher.launch(requiredPermissionsArray())
                    }
                }

                HomeScreen(
                    uiState = uiState,
                    onSenderChange = viewModel::onSenderChange,
                    onReceiverChange = viewModel::onReceiverChange,
                    onPickSenderContact = { launchContactPicker(true) },
                    onPickReceiverContact = { launchContactPicker(false) },
                    onPrimaryAction = viewModel::onPrimaryAction,
                    onIncludeSenderHeaderChange = viewModel::onIncludeSenderHeaderChange,
                    onRequestPermissions = {
                        permissionLauncher.launch(requiredPermissionsArray())
                    },
                    onOpenNotificationAccess = ::openNotificationAccessSettings,
                    onRequestBatteryUnrestricted = ::requestIgnoreBatteryOptimizations,
                    onOpenAppSettings = ::openAppSettings,
                    onClearLogs = viewModel::clearLogs,
                    onDismissBanner = viewModel::clearBanner
                )
            }
        }
    }

    private fun readPickedPhoneNumber(phoneUri: Uri): String? {
        return runCatching {
            contentResolver.query(
                phoneUri,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                null,
                null,
                null
            )?.use { cursor ->
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (numberIndex >= 0 && cursor.moveToFirst()) {
                    cursor.getString(numberIndex)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun requiredPermissionsArray(): Array<String> {
        return buildList {
            add(Manifest.permission.RECEIVE_SMS)
            add(Manifest.permission.SEND_SMS)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    private fun openNotificationAccessSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }.onFailure {
            openAppSettings()
        }
    }

    private fun requestIgnoreBatteryOptimizations() {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        runCatching {
            startActivity(directIntent)
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                openAppSettings()
            }
        }
    }

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
        )
    }
}
