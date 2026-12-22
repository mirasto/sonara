<p align="center">
  <img src="assets/sonara-logo.svg" alt="Sonara logo" width="96" height="96" />
</p>

<h1 align="center">Sonara</h1>

<p align="center">
  Smart, private notification and call filtering for Android phones.<br />
  Works completely offline. No internet access. No trackers.
</p>

<p align="center">
  <strong>Android 10+ (phones only)</strong> · <strong>English &amp; Ukrainian</strong> · <strong>v1.1.2</strong> · <strong>GPL-3.0</strong>
</p>

---

## About

Sonara lets you control exactly how your Android phone notifies you. Pick different sounds, vibration, or temporary mutes for each app, set rules for what should break through or stay quiet, and teach a lightweight on-device classifier by labeling messages — all without any data ever leaving your phone.

**Made for Android phones only:** Sonara is built and tested for Android smartphones (minimum version: Android 10). Testing so far has been done on a **Samsung Galaxy A55**. It is not designed for iOS, tablets, Wear OS, Android TV, or desktop computers.

## Why Sonara?

- **Completely offline:** Sonara has no internet access at all. Every release build is automatically checked to make sure internet access hasn't been added by mistake, including by any third-party library.
- **No trackers, no ads:** No analytics, no crash-reporting services, no ads, and no cloud accounts.
- **Everything stays on your phone:** Rules, learning, and message history stay local. Android cloud backups and automatic device-to-device transfers are turned off for this app.
- **Extra privacy options:** You can encrypt the local database (protected by Android's secure key storage) and lock the app with biometrics or your screen lock.
- **Diagnostics without your messages:** Built-in status counters and a 7-day diagnostic log (up to 10 MB) help troubleshoot issues without storing message text.

## Features

- **Per-app alerts and temporary mute:** Choose sound, vibration, both, or mute for individual apps. Temporarily mute any app for a set time and unmute it whenever you like.
- **System sounds or your own audio:** Use your phone's built-in Android sounds or import your own audio files. Sonara does not include bundled ringtones.
- **Custom filtering rules:** Create rules based on message text, notification title, or app — using phrases, any/all words, starts-with, exclusions, or patterns. Test a rule against your saved history to preview matches and spot conflicts before saving.
- **Optional call filtering:** Turned off by default. If enabled, filter incoming call alerts by phone number or pattern.
- **On-device learning:** Label grouped notifications in your history to teach Sonara which messages matter and which should stay silent. Uncertain messages are flagged for quick review, and you can rebuild the model anytime.
- **Searchable notification history:** Browse past notifications grouped by day, filter by action, app, label, or date, collapse duplicate alerts with per-app cooldowns, and undo accidental label changes.
- **Modes and appearance:** Quick mode switch (Normal, Vibrate, Silent), night mode, Do Not Disturb status indicator, light/dark/system themes, and compact or standard layout density.
- **English and Ukrainian interface:** Follows your phone's language automatically (Ukrainian if your phone is set to Ukrainian, English otherwise), or switch manually in Settings. Both languages work offline.
- **Manual backups:** Export and import your rules, settings, history, labels, and custom sounds as a local JSON file (`v2` and `v3` backups are supported).
- **Built-in help:** A 14-question *How Sonara works* guide is included under Settings → System.

## Permissions (and Why Sonara Asks for Them)

Sonara only asks for what it needs to filter alerts and play your chosen sounds. Nothing it reads ever leaves your phone.

| Permission / Access | Needed? | Why it's needed |
|---|---|---|
| **Notification access** | Yes | To see incoming notifications, decide whether to alert you, save local history, and silence the original alert when replacing it with your chosen sound. |
| **Do Not Disturb access** | Yes (for custom sounds & modes) | To replace default app sounds with your own and apply quiet or night modes. |
| **List of installed apps** | Yes | To show every installed and system app (even background services without a home-screen icon) so you can configure sounds and rules for them. |
| **Vibration** | Yes | To vibrate according to your rules and selected mode. |
| **Notifications** (Android 13+) | Optional | To show Sonara's status/current-mode notification and run test alerts. |
| **Unrestricted battery use** | Optional | To keep Android from delaying or stopping Sonara in the background. |
| **Caller ID & spam (call screening)** | Optional | Only if you turn on incoming call filtering. Android lets one app hold this role at a time. |
| **Phone state** | Optional | Only if you turn on incoming call handling, so Sonara can detect an incoming call and play its ringtone. |

**What Sonara never asks for:** internet access, contacts, location, camera, microphone, SMS, or access to your photos/files storage.

## Installation

1. Make sure you have an **Android phone running Android 10 or newer**.
2. Install the signed Sonara APK (`Sonara-1.1.2.apk`).
   - If you're updating an existing installation via computer, use `adb install -r Sonara-1.1.2.apk` to keep your data. Do not install an older version over a newer one.
3. Open **Sonara** and turn on **Notification access** and **Do Not Disturb access**.
   - Optionally allow **Notifications** and **Unrestricted battery use** for smoother background behavior.
   - To filter calls as well, enable calls in Settings and grant **Caller ID & spam** and **Phone state**.
4. Avoid running two notification-filtering apps at the same time — they can conflict or produce duplicate alerts.

To double-check that an official release APK is genuine, verify its signing certificate fingerprint (SHA-256) with `apksigner verify --print-certs <apk>`:

```text
850ccde4ff7161facf04c871be057700bbc870e5e0af95eca1ed155045744d20
```

> **Note on backups:** Exported JSON backups are unencrypted and can contain private message text. Keep them somewhere safe.

## Building from Source

For developers: you'll need **JDK 17**, **Android SDK 34**, and **Gradle 8.10.2** (there is no Gradle wrapper in this repository).

```sh
# Build the debug app and run unit tests
gradle assembleDebug testReleaseUnitTest

# Build the isolated QA app and device tests
gradle -PsonaraQa assembleDebug assembleDebugAndroidTest
```

To build a signed release APK, copy `keystore.properties.example` to `keystore.properties` (ignored by Git), fill in your own keystore details, and run:

```sh
gradle testReleaseUnitTest assembleRelease
```

The release build automatically verifies that the finished APK has no internet permission. Never commit signing keys, `keystore.properties`, or backup files.

| Build | App ID | Name |
|---|---|---|
| Release | `com.sonara.app` | Sonara |
| Debug | `com.sonara.app.dev` | Sonara Dev |
| QA (`-PsonaraQa`) | `com.sonara.app.qa110` | Sonara QA |

## License

Copyright (C) 2026 mirasto

Sonara is free software licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`).
