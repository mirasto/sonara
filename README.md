<p align="center">
  <img src="assets/sonara-logo.svg" alt="Sonara notification bell logo" width="96" height="96" />
</p>

<h1 align="center">Sonara</h1>

<p align="center">
  Take control of Android notifications and calls.<br />
  On-device rules and learning. No root. No internet permission.
</p>

<p align="center">
  <a href="https://github.com/mirasto/sonara/releases/latest"><img src="https://img.shields.io/github/v/release/mirasto/sonara?style=flat-square&logoColor=white&logo=github&label=&labelColor=1425ED&color=1425ED" alt="Latest release" /></a>
  <img src="https://img.shields.io/badge/Android%2010%2B-005BFF?style=flat-square&logoColor=white&logo=android" alt="Android 10 or later" />
  <img src="https://img.shields.io/badge/100%25%20offline-0078E7?style=flat-square&logoColor=white&logo=data:image/svg%2bxml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCIgZmlsbD0ibm9uZSIgc3Ryb2tlPSIjZmZmIiBzdHJva2Utd2lkdGg9IjIuNCIgc3Ryb2tlLWxpbmVjYXA9InJvdW5kIj48cGF0aCBkPSJNMiA5YTE1IDE1IDAgMCAxIDIwIDBNNS41IDEzYTEwIDEwIDAgMCAxIDEzIDBNOSAxNi44YTUgNSAwIDAgMSA2IDBNMTIgMjAuNWguMDFNMyAzbDE4IDE4Ii8%2BPC9zdmc%2B" alt="100% offline, no internet permission" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/GPL--3.0-0090D0?style=flat-square&logoColor=white&logo=gnu" alt="GPL-3.0 license" /></a>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/screenshots/list_dark.jpg" />
    <img src="assets/screenshots/list_light.jpg" alt="Notification list with an icon for each decision" width="30%" />
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/screenshots/teach_dark.jpg" />
    <img src="assets/screenshots/teach_light.jpg" alt="Notification window with the Teach Sonara buttons" width="30%" />
  </picture>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/screenshots/rules_dark.jpg" />
    <img src="assets/screenshots/rules_light.jpg" alt="Rules for senders and message text" width="30%" />
  </picture>
</p>

<p align="center"><sub>Sample notifications.</sub></p>

## Features

- **Notification rules:** choose sound, vibration, silence, or block by app, sender, or text.
- **Custom sounds:** use system sounds or your own audio files, for all notifications or for each app.
- **Do Not Disturb:** silence all notifications at once. Calls and media still come through.
- **Quiet hours:** make notifications quieter on a schedule.
- **Searchable archive:** search all saved notifications and see what Sonara did with each one.
- **On-device learning:** label notifications to teach Sonara what to do when no rule applies.
- **Encrypted data:** the local database is encrypted automatically, and backups are protected with your password.
- **Your language and theme:** English or Ukrainian, light or dark.
- **Call filter:** block unwanted numbers, or let only contacts and allowed numbers through. Optional and off by default.
  - Match an exact number, its beginning, or any part of it.
  - Allowed numbers override blocked ones, and blocked numbers override contacts.
  - Pick numbers from contacts or call history, or enter them manually.
  - Check a number without a real call.

## How it works

**No root needed.** Sonara mutes Android's own notification sounds, checks each notification as it arrives, and decides how it reaches you: with sound, quietly, or not at all. You choose an action for each app, or let machine learning (ML) decide from your labels. Rules handle exceptions, such as one important person in a quiet chat app. A separate, optional call filter blocks unwanted numbers.

In short:

1. **Choose** an action and a sound for each app.
2. **Label** notifications to teach Sonara what matters to you.
3. **Add rules** for specific senders or words.
4. **Turn on the call filter** if you need it.

Everything happens on your phone. The details are below.

### Notifications

When a notification arrives, Sonara plays a sound, shows it quietly, or blocks it. Blocked notifications disappear from the shade but stay in Sonara's archive.

**1. Choose what each app can do.** Open an app in **Control → Apps** and pick an action:

| Action | Result |
|---|---|
| **Sound** | Show every notification with sound. |
| **Quiet** | Show every notification without sound. |
| **Block** | Hide every notification and keep it in the archive. |
| **ML decides** | Let Sonara decide for each notification, based on your labels. |

You can also give each app its own sound, from the system or from an audio file.

**2. Teach Sonara with labels.** Open a notification in **Notifications**. The window shows what Sonara did. Under **Teach Sonara**, choose **Sound**, **Quiet**, or **Block**. Sonara learns from the app, title, and text after each answer, then handles similar notifications the same way.

If Sonara isn't sure, it plays a sound so you don't miss anything. The list shows where your answer helps:

| In the list | Meaning |
|---|---|
| Question mark | Sonara is unsure and waits for your answer. |
| Check mark and an icon | You have answered. The icon shows your choice. |
| Icon only | You have not answered. The icon shows what Sonara did. |

You don't need to label everything. Answer the question marks and correct mistakes.

**3. Add rules for exceptions.** Open a notification and tap **Create rule**, with the app, title and text already filled in, or start from **Control → Rules**. Create a rule for a sender or certain words, in one app or in all of them. For example, keep a messenger on **Quiet** but always play a sound for one person, or block messages from your carrier that contain "special offer".

When several settings apply, the first match wins:

1. Rule for the message text
2. Rule for the sender or title
3. App action
4. ML

### Calls

Turn on the call filter in **Control → Calls** and choose who can reach you:

- **Everyone except blocked numbers.**
- **Only contacts and allowed numbers**, all the time or only at night.

Allowed numbers override blocked ones. Pick a number from contacts or call history, or enter it manually. The form starts with the Ukrainian code (+380). Start a foreign number with **+**, and use **Contains** for short ones.

### Quiet time

- **Night mode** makes notifications silent or vibrate only, on a schedule.
- **Do Not Disturb** silences all notifications but keeps them in the shade. Calls and media still come through.
- **Mute temporarily** silences one app for a while.

If Do Not Disturb and night mode are both on, Do Not Disturb takes priority. When you turn it off, night mode follows its schedule again.

Sonara shows its own status bar icon for each mode: a moon for night mode and an outlined circle for Do Not Disturb. If a phone does not let Sonara mute original notification sounds directly, Sonara uses the system Do Not Disturb mode instead. The system icon then stays visible, and Do Not Disturb in Sonara also hides notifications.

## Privacy and data

Sonara has no internet permission. Filtering, rule matching, and model training run locally. The app has no analytics, ads, or cloud account integration.

Android cloud backup and device-to-device transfer are disabled. Sonara encrypts its local database automatically with a key protected by Android Keystore. An archive from an earlier version is moved to the encrypted database on the first start. If the phone cannot do this, Sonara keeps the existing database and tries again on the next start. Diagnostics shows whether the database is encrypted.

Backups are encrypted with a password you choose (AES-256-GCM, with the key derived from the password by PBKDF2). The password cannot be recovered, so store it in a safe place. Backups made by earlier versions without a password can still be restored. To move to another phone, use **Export all** in **Settings → Data**, copy the file, and restore it there with the same password.

If you lose the phone or uninstall Sonara without a backup, the archive is lost.

## Permissions

| Access | Why Sonara needs it |
|---|---|
| Notification access | Read notifications, apply your rules, and keep local history. |
| Do Not Disturb access | Mute original sounds on phones that do not let Sonara do it directly. Sonara asks for it if your phone needs it. |
| Installed app list | Show apps, including system services without launcher icons, so you can configure them. |
| Notifications | Show Sonara's current mode and test alerts. Android asks for this only on version 13 and later. Optional. |
| Unrestricted battery use | May help Android keep filtering active in the background. Optional. |
| Caller ID and spam app | Filter incoming calls. Replaces your current caller ID and spam app until you change it back in Android settings. Optional. |
| Phone state | Start and stop the Sonara ringtone during Do Not Disturb. Optional. |
| Contacts | Block numbers from your contacts. Without it, Android lets contacts bypass the filter. Contacts are not stored. Optional. |
| Call history | Choose a number for the blocked or allowed list from recent calls. Requested only when you use it. The phone's call history is not stored. Optional. |

Audio files are chosen through Android's system picker.

## Install

**All features are available on Android 10 and later.** The APK supports phones with 64-bit and 32-bit ARM processors, not x86 emulators. Sonara is tested on a Samsung Galaxy A55 with Android 16. Other versions and phones have not been tested yet.

1. Download the APK file (`Sonara-<version>.apk`) from the [latest release](https://github.com/mirasto/sonara/releases/latest).
2. Install it on your phone.
3. Grant Notification access, then configure apps and rules. You can turn on the call filter separately in Control → Calls.

To update, install the new APK over the current version to keep your data. Do not downgrade to an older version. Avoid enabling two notification-filtering services at once, since both may handle the same alert.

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

## ADB and signature

Replace `<apk>` with the path to the downloaded APK in these commands.

To update Sonara with ADB and keep your data, run `adb install -r "<apk>"`.

Verify a release APK's signing certificate with `apksigner verify --print-certs "<apk>"`. The release certificate SHA-256 fingerprint is:

```text
850ccde4ff7161facf04c871be057700bbc870e5e0af95eca1ed155045744d20
```

## License

Copyright (C) 2026 mirasto

Sonara is licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`).
