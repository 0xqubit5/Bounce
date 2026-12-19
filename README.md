# Bounce (Android 8–16 / API 26–36)

A minimal, non-interfering Android app that watches for messages from a specific sender (phone number, saved contact, or bank/service alphanumeric sender ID) and redirects only those matching messages to an assigned receiver phone number.

## Features

- **Simple Home Screen**: Enter the **Sender** and **Receiver** phone numbers (or pick directly from Contacts via the side button), then tap **`Start Redirecting`** — it turns into a red **`Forward Started`** button while active (tap again to stop).
- **Top-Left Settings**: Toggle **Include sender info (`[From: sender]`)** at the top of redirected messages.
- **Zero Interference**: Does **not** replace your default SMS app, never calls `abortBroadcast()`, never modifies or cancels notifications/messages, and ignores all other senders.
- **SMS + Messages Notification Fallback**: Listens to both `SMS_RECEIVED` and notifications from Google Messages, Samsung Messages, Truecaller, and the default SMS app (catches real SMS, RCS Chat, and saved contact names).
- **Smart Matching & Deduplication**: Handles country codes, formatting, India DLT sender ID suffixes (`-S`, `-T`, `-P`, `-G`), saved contact names/URIs, multi-part SMS reassembly, loop prevention, and 15-second cross-source deduplication.
- **Background Monitor**: Persistent `specialUse` foreground service with a silent notification and Pause action, plus auto-start on boot and a 1-tap unrestricted battery shortcut.
- **Dual-SIM Friendly**: Uses the device's default outbound SMS SIM via `SmsManager`.
- **Recent Redirects Log**: Live list of the last 20 matching redirected/failed/skipped messages.

## Project Structure

- `app/src/main/java/com/messageredirect/app/MainActivity.kt` — Edge-to-edge Compose host, permissions, and Contacts picker.
- `app/src/main/java/com/messageredirect/app/ui/HomeScreen.kt` — Material 3 home screen and Settings dialog.
- `app/src/main/java/com/messageredirect/app/ui/HomeViewModel.kt` — UI state, validation, and live updates.
- `app/src/main/java/com/messageredirect/app/receiver/SmsRedirectReceiver.kt` — Non-interfering `SMS_RECEIVED` receiver.
- `app/src/main/java/com/messageredirect/app/receiver/SmsSentStatusReceiver.kt` — Outbound SMS failure callback receiver.
- `app/src/main/java/com/messageredirect/app/receiver/BootReceiver.kt` — Restarts monitoring on boot/update.
- `app/src/main/java/com/messageredirect/app/service/RedirectForegroundService.kt` — Persistent background monitor service.
- `app/src/main/java/com/messageredirect/app/service/SmsNotificationListenerService.kt` — Zero-interference Messages/Truecaller notification listener.
- `app/src/main/java/com/messageredirect/app/logic/PhoneNumberMatcher.kt` — Phone number, DLT sender ID, and dedup key matching.
- `app/src/main/java/com/messageredirect/app/logic/ContactMatcher.kt` — Saved contact name and Person URI lookup.
- `app/src/main/java/com/messageredirect/app/logic/SmsForwarder.kt` — Multipart forwarding via `SmsManager` with deduplication.
- `app/src/main/java/com/messageredirect/app/logic/SmsForwardFormatter.kt` — Optional `[From: sender]` formatter.
- `app/src/main/java/com/messageredirect/app/data/RedirectPreferences.kt` — Synchronous `SharedPreferences` store.

## How to Build & Run

1. Open this folder in **Android Studio** (with **Android 16 / API 36 SDK** and **JDK 21**).
2. Let Gradle sync (`AGP 8.13.2`, `Gradle 8.14.5`, `Kotlin 2.1.20`, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`).
3. Run unit tests: `.\gradlew testDebugUnitTest` (or run `PhoneNumberMatcherTest` in Android Studio).
4. Run on a phone/emulator via **Run ▶**, or build a debug APK via `.\gradlew assembleDebug`.

## Android 15 / 16 & Samsung Notes

- **Sideloading**: On Samsung One UI, temporarily turn off **Settings → Security and privacy → Auto Blocker** if APK installation is blocked.
- **Restricted Settings**: If SMS permissions or Notification Access are greyed out, open **App Settings → ⋮ → Allow restricted settings**.
- **Background Reliability**: Set Battery to **Unrestricted** (and on Samsung add `Bounce` under **Never auto sleeping apps**).
- **OTP Protection**: Because Bounce intentionally stays a non-default SMS app, Android 15/16 may delay or redact certain 2FA/OTP notifications (`"Sensitive notification content hidden"`).
