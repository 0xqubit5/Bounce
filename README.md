# Bounce

A lightweight, non-interfering Android app (**Android 8–16 / API 26–36**) that watches incoming messages from a specific sender and automatically redirects only those messages to a phone number you assign.

---

## Overview

Pick or enter a **sender** (phone number, saved contact, or bank/service sender ID) and a **receiver** phone number, then tap **Start Redirecting**. The button turns red (**Forward Started**) while active—tap it again to pause. All other messages and conversations remain completely untouched.

---

## Key Features

- **Zero Interference**: Does **not** replace your default SMS app, never calls `abortBroadcast()`, never cancels or modifies notifications, and ignores every non-matching sender.
- **Simple Home Screen**: Side **Contacts picker** buttons for both Sender and Receiver, a single **Start Redirecting / Forward Started** action button, and a live **Recent Redirects** log (last 20 matching events).
- **Top-Left Settings**: Toggle **Include sender info** (`[From: sender]`) at the top of redirected messages.
- **Dual Detection (SMS + Notifications)**: Watches both `SMS_RECEIVED` broadcasts and notifications from **Google Messages**, **Samsung Messages**, **Truecaller**, and the default SMS app—catching real SMS, RCS Chat messages, and saved contact names.
- **Smart Matching**:
  - Normalizes formatting and country codes (e.g., `+91 98765 43210` matches `9876543210` and `09876543210`).
  - Supports carrier-prefixed and DLT-suffixed alphanumeric sender IDs (e.g., `AD-HDFCBK-S`, `VK-HDFCBK-T` match `HDFCBK`).
  - Matches saved contact names and `tel:` / Contacts lookup URIs when `READ_CONTACTS` is granted.
- **Reliable Forwarding**: Reassembles multi-part long SMS, prevents redirect loops, prefers the device's default outbound SMS SIM on dual-SIM phones, and deduplicates across SMS and notification listeners within a 15-second window.
- **Background Monitoring**: Runs a persistent low-priority `specialUse` foreground service with a **Pause** notification action, restarts automatically on boot/app update, and includes a 1-tap unrestricted battery prompt.

---

## Permissions

| Permission | Purpose |
| --- | --- |
| `RECEIVE_SMS` | Detect incoming SMS from the configured sender |
| `SEND_SMS` | Forward matching messages to the receiver number |
| `READ_CONTACTS` *(optional)* | Match saved contact names in Messages notifications |
| `POST_NOTIFICATIONS` *(optional)* | Show background monitor and redirect status alerts |
| `Notification Access` *(optional)* | Read SMS/RCS notifications from Messages & Truecaller apps |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Keep background monitoring alive when the app is closed |
| `RECEIVE_BOOT_COMPLETED` | Restart background monitoring after device reboot |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Prompt to exempt Bounce from aggressive battery killing |

---

## Download & Install APK

- **Direct Download (16.35 MB):** [Download app-debug.apk](https://github.com/Rakesh2901/Bounce/releases/latest/download/app-debug.apk)
- **All Releases:** [GitHub Releases](https://github.com/Rakesh2901/Bounce/releases/latest)

### Install Steps
1. Tap **[Download app-debug.apk](https://github.com/Rakesh2901/Bounce/releases/latest/download/app-debug.apk)** on your Android phone (Android 8–16 / API 26–36).
2. Tap the downloaded file and allow **Install unknown apps** if prompted.
3. Open **Bounce**, grant **Receive SMS**, **Send SMS**, **Contacts**, **Notification Access**, and **Unrestricted Battery**.
4. Enter or pick the **Sender** and **Receiver** phone numbers, then tap **Start Redirecting**.

---

## Android 15 / 16 & Samsung Setup Notes

- **Sideloaded APK on Samsung One UI**: Temporarily turn off **Settings → Security and privacy → Auto Blocker** if installation is blocked.
- **Restricted Settings**: If SMS permissions or Notification Access are greyed out after sideloading, open **Settings → Apps → Bounce → ⋮ → Allow restricted settings**, then grant permissions inside the app.
- **Background Reliability**: Set Battery to **Unrestricted** (and on Samsung add `Bounce` under **Device care → Battery → Background usage limits → Never auto sleeping apps**).
- **OTP Protection**: Because Bounce intentionally stays a non-default SMS app, Android 15/16 may delay certain OTP broadcasts or redact sensitive OTP notification text (`"Sensitive notification content hidden"`).
- **Carrier Charges**: Forwarded messages use your SIM's standard SMS plan via `SmsManager`.

---

## Project Structure

```text
app/src/main/java/com/messageredirect/app/
├── MainActivity.kt                           # Compose host, permissions, and Contacts picker
├── data/
│   └── RedirectPreferences.kt                # SharedPreferences rule, log, and dedup storage
├── logic/
│   ├── ContactMatcher.kt                     # Saved contact name and Person URI matching
│   ├── PhoneNumberMatcher.kt                 # Phone number, DLT sender ID, and dedup keys
│   ├── SmsForwarder.kt                       # Dual-SIM multipart forwarding via SmsManager
│   └── SmsForwardFormatter.kt                # [From: sender] message formatter
├── receiver/
│   ├── BootReceiver.kt                       # Restarts monitoring after reboot or app update
│   ├── SmsRedirectReceiver.kt                # Non-interfering SMS_RECEIVED receiver
│   └── SmsSentStatusReceiver.kt              # Carrier send failure callback receiver
├── service/
│   ├── RedirectForegroundService.kt          # Persistent specialUse background monitor
│   └── SmsNotificationListenerService.kt     # Messages / Truecaller notification fallback
├── ui/
│   ├── HomeScreen.kt                         # Material 3 home screen and Settings dialog
│   ├── HomeViewModel.kt                      # UI state, validation, and live updates
│   └── theme/Theme.kt                        # Dynamic Material 3 light/dark theme
└── util/
    └── NotificationHelper.kt                 # Notification channels and status alerts
```
