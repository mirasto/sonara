<p align="center">
  <img src="assets/sonara-logo.svg" alt="Sonara notification bell logo" width="96" height="96" />
</p>

<h1 align="center">Sonara</h1>

<p align="center">
  Take control of Android notifications and calls.<br />
  On-device rules and learning. No internet permission.
</p>

## How it works

Sonara checks notification content and sender rules, then the app rule. If no rule decides what to do, its on-device classifier can make a prediction.

Choose sound, vibration, silence, or block, and set quiet hours. Call filtering is optional and off by default.

Label notifications in the searchable archive to teach the local classifier. Use rules for apps, senders, titles, messages, and phone numbers. Preview content rules against saved notifications before applying them.

Choose Android system sounds or your own audio files. The interface follows the system language or can be set to English or Ukrainian.

## Privacy and data

Sonara has no internet permission. Filtering, rule matching, and model training run locally. The app has no analytics, ads, or cloud account integration.

Android cloud backup and device-to-device transfer are disabled. You can optionally encrypt the local database with a key protected by Android Keystore, and lock the app with biometrics or the device credential.

Manual JSON backups are not encrypted and may include private notification text. Store them carefully.

## Permissions

| Access | Why Sonara needs it |
|---|---|
| Notification access | Read notifications, apply your rules, and keep local history. |
| Do Not Disturb access | Apply quiet modes and replace app alert sounds when needed. |
| Installed app list | Show apps, including system services without launcher icons, so you can configure them. |
| Notifications (Android 13+) | Show Sonara's current mode and test alerts. Optional. |
| Unrestricted battery use | May help Android keep filtering active in the background. Optional. |
| Call filtering permissions | Handle calls when you enable call filtering. Optional. |

Grant Do Not Disturb access for quiet modes and sound replacement. Enable call handling in Settings and grant the optional call permissions to filter calls. Audio files are chosen through Android's system picker.

## Install

1. Download the APK file (`Sonara-<version>.apk`) from the [latest release](https://github.com/mirasto/sonara/releases/latest).
2. Install it on an Android phone running Android 10 or later.
3. Grant Notification access, then configure apps and rules. Do Not Disturb access enables quiet modes and sound replacement. Call filtering can be enabled separately.

Replace `<apk>` with the path to the downloaded APK in these commands.

To update Sonara with ADB and keep your data, run `adb install -r "<apk>"`. Do not downgrade to an older version. Avoid enabling two notification-filtering services at once, since both may handle the same alert.

Verify a release APK's signing certificate with `apksigner verify --print-certs "<apk>"`. The release certificate SHA-256 fingerprint is:

```text
850ccde4ff7161facf04c871be057700bbc870e5e0af95eca1ed155045744d20
```

## Build from source

Requirements: JDK 17, Android SDK 34, and Gradle 8.10.2. This repository does not include the Gradle wrapper.

```sh
# Build the debug app and run unit tests
gradle assembleDebug testReleaseUnitTest

# Build the isolated QA app and compile Android tests
gradle -PsonaraQa assembleDebug assembleDebugAndroidTest
```

To build a signed release, copy `keystore.properties.example` to the ignored `keystore.properties`, add your own signing details, then run:

```sh
gradle testReleaseUnitTest assembleRelease
```

Release packaging checks that the APK has no internet permission. Never commit signing keys, local signing settings, or backup files.

## License

Copyright (C) 2026 mirasto

Sonara is licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`).
