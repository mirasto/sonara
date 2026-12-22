# Sonara

Sonara filters notifications and incoming calls on Android 10 and later. Rules and the classifier run on your phone. The app requests no internet permission.

## Features

- Choose sounds, vibration or a temporary mute for individual apps.
- Set exceptions by sender, message text or phone number.
- Search grouped notifications and label individual messages to train the local classifier.
- Use Android system sounds or your own audio files. Sonara includes no bundled tones.
- Follow the system language or select Ukrainian or English in Settings.

## Getting started

Grant notification access to enable filtering. To replace notification sounds, allow access to Do Not Disturb. Avoid running two notification filters at the same time.

Sonara imports v2 and v3 backups. Exported JSON may contain private messages. Store it securely.

## Build

Use JDK 17, Android SDK 34 and Gradle 8.10.2. Run this command from the project root.

```sh
gradle assembleDebug testReleaseUnitTest
```

For isolated device tests, run `gradle -PsonaraQa assembleDebug assembleDebugAndroidTest`. To sign your own release, create a local `keystore.properties` using `keystore.properties.example` and run `gradle assembleRelease`. Keep signing keys and credentials private.
