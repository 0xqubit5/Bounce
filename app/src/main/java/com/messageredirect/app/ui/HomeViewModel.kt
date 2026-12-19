package com.messageredirect.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.messageredirect.app.data.ForwardLogEntry
import com.messageredirect.app.data.RedirectPreferences
import com.messageredirect.app.data.RedirectRule
import com.messageredirect.app.logic.ContactMatcher
import com.messageredirect.app.logic.PhoneNumberMatcher
import com.messageredirect.app.service.RedirectForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PermissionState(
    val receiveSmsGranted: Boolean = false,
    val sendSmsGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val notificationAccessGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false
) {
    val allRequiredSmsGranted: Boolean
        get() = receiveSmsGranted && sendSmsGranted

    val allConfigured: Boolean
        get() = allRequiredSmsGranted &&
            contactsGranted &&
            notificationsGranted &&
            notificationAccessGranted &&
            batteryUnrestricted
}

data class HomeUiState(
    val senderInput: String = "",
    val receiverInput: String = "",
    val includeSenderHeader: Boolean = true,
    val isEnabled: Boolean = false,
    val savedRule: RedirectRule = RedirectRule(),
    val senderError: String? = null,
    val receiverError: String? = null,
    val logs: List<ForwardLogEntry> = emptyList(),
    val matchedContactNames: List<String> = emptyList(),
    val permissions: PermissionState = PermissionState(),
    val statusBannerMessage: String? = null
) {
    val hasUnsavedChanges: Boolean
        get() = senderInput.trim() != savedRule.sender ||
            receiverInput.trim() != savedRule.receiver

    val isRuleConfigured: Boolean
        get() = savedRule.sender.isNotBlank() && savedRule.receiver.isNotBlank()

    val isActivelyRedirecting: Boolean
        get() = isEnabled && isRuleConfigured && permissions.allRequiredSmsGranted
}

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferences = RedirectPreferences(appContext)
    private val sharedPrefs: SharedPreferences = appContext.getSharedPreferences(
        RedirectPreferences.PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == RedirectPreferences.KEY_LOGS || key == RedirectPreferences.KEY_ENABLED) {
            _uiState.update { state ->
                val freshRule = preferences.loadRule()
                state.copy(
                    logs = preferences.loadLogs(),
                    savedRule = freshRule,
                    isEnabled = freshRule.isEnabled
                )
            }
        }
    }

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        sharedPrefs.registerOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onCleared() {
        sharedPrefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        super.onCleared()
    }

    private fun buildInitialState(): HomeUiState {
        val rule = preferences.loadRule()
        return HomeUiState(
            senderInput = rule.sender,
            receiverInput = rule.receiver,
            includeSenderHeader = rule.includeSenderHeader,
            isEnabled = rule.isEnabled,
            savedRule = rule,
            logs = preferences.loadLogs(),
            matchedContactNames = ContactMatcher.lookupContactNamesForPhone(appContext, rule.sender),
            permissions = readPermissionState()
        )
    }

    fun refreshPermissions() {
        _uiState.update { state ->
            state.copy(
                permissions = readPermissionState(),
                logs = preferences.loadLogs(),
                matchedContactNames = ContactMatcher.lookupContactNamesForPhone(appContext, state.senderInput)
            )
        }
        RedirectForegroundService.syncWithRule(appContext)
    }

    fun onSenderChange(value: String) {
        _uiState.update {
            it.copy(
                senderInput = value,
                senderError = null,
                matchedContactNames = ContactMatcher.lookupContactNamesForPhone(appContext, value),
                statusBannerMessage = null
            )
        }
    }

    fun onReceiverChange(value: String) {
        _uiState.update {
            it.copy(
                receiverInput = value,
                receiverError = null,
                statusBannerMessage = null
            )
        }
    }

    fun saveRule(enableAfterSave: Boolean? = null): Boolean {
        val current = _uiState.value
        val sender = current.senderInput.trim()
        val receiver = current.receiverInput.trim()

        val senderErr = when {
            sender.isEmpty() -> "Enter the sender's phone number or ID."
            !PhoneNumberMatcher.isValidSender(sender) -> "Enter a valid phone number or sender ID."
            else -> null
        }

        val receiverErr = when {
            receiver.isEmpty() -> "Enter the receiver's phone number."
            !PhoneNumberMatcher.isValidPhoneNumber(receiver) -> "Enter a valid phone number."
            senderErr == null && PhoneNumberMatcher.wouldLoop(sender, receiver) ->
                "Receiver cannot match the sender."
            else -> null
        }

        if (senderErr != null || receiverErr != null) {
            _uiState.update {
                it.copy(
                    senderError = senderErr,
                    receiverError = receiverErr,
                    statusBannerMessage = null
                )
            }
            return false
        }

        val nextEnabled = enableAfterSave ?: current.isEnabled
        val newRule = RedirectRule(
            sender = sender,
            receiver = receiver,
            isEnabled = nextEnabled,
            includeSenderHeader = current.includeSenderHeader
        )
        preferences.saveRule(newRule)
        RedirectForegroundService.syncWithRule(appContext)

        _uiState.update {
            it.copy(
                senderInput = newRule.sender,
                receiverInput = newRule.receiver,
                isEnabled = newRule.isEnabled,
                savedRule = newRule,
                senderError = null,
                receiverError = null,
                statusBannerMessage = if (newRule.isEnabled) {
                    "Redirect active for ${newRule.sender}."
                } else {
                    "Rule saved."
                }
            )
        }
        return true
    }

    fun onPrimaryAction() {
        val current = _uiState.value
        if (current.isEnabled && current.isRuleConfigured && !current.hasUnsavedChanges) {
            onToggleEnabled(false)
        } else {
            saveRule(enableAfterSave = true)
        }
    }

    fun onToggleEnabled(enabled: Boolean) {
        val current = _uiState.value
        if (enabled && (current.senderInput.isBlank() || current.receiverInput.isBlank() || current.hasUnsavedChanges)) {
            saveRule(enableAfterSave = true)
            return
        }
        preferences.setEnabled(enabled)
        RedirectForegroundService.syncWithRule(appContext)
        _uiState.update { state ->
            state.copy(
                isEnabled = enabled,
                savedRule = state.savedRule.copy(isEnabled = enabled),
                statusBannerMessage = if (enabled) {
                    "Redirect active for ${state.savedRule.sender}."
                } else {
                    "Redirect paused."
                }
            )
        }
    }

    fun onIncludeSenderHeaderChange(include: Boolean) {
        preferences.setIncludeSenderHeader(include)
        _uiState.update { state ->
            state.copy(
                includeSenderHeader = include,
                savedRule = state.savedRule.copy(includeSenderHeader = include)
            )
        }
    }

    fun clearLogs() {
        preferences.clearLogs()
        _uiState.update { it.copy(logs = emptyList()) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    private fun readPermissionState(): PermissionState {
        val receiveGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECEIVE_SMS
        ) == PackageManager.PERMISSION_GRANTED
        val sendGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        val contactsGranted = ContactMatcher.hasReadContactsPermission(appContext)
        val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val notificationAccessGranted = runCatching {
            Settings.Secure.getString(
                appContext.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty().contains(appContext.packageName)
        }.getOrDefault(false)
        val batteryUnrestricted = runCatching {
            appContext.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        }.getOrDefault(false)

        return PermissionState(
            receiveSmsGranted = receiveGranted,
            sendSmsGranted = sendGranted,
            contactsGranted = contactsGranted,
            notificationsGranted = notificationsGranted,
            notificationAccessGranted = notificationAccessGranted,
            batteryUnrestricted = batteryUnrestricted
        )
    }
}
