# UltraSend

A native Android LocalSend-compatible client built with Kotlin, Jetpack Compose and Material 3.

UltraSend implements LocalSend protocol v2.2: mutual-TLS HTTP endpoints, UDP multicast
discovery, streaming transfers and PIN-protected receiving.

## Build

Requires JDK 21 (pacman), Gradle 9.9 (pacman, or the project wrapper) and the
Android SDK 35 (pacman/AUR). The environment is configured in `~/.bashrc`:

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
export ANDROID_HOME=/opt/android-sdk

./gradlew :app:assembleDebug     # debug APK
./gradlew :app:assembleRelease   # signed release APK (see below)
```

## Release signing

Signing is configured through a local, git-ignored `keystore.properties`:

```properties
storeFile=/absolute/path/to/ultrasend-release.jks
storePassword=...
keyAlias=ultrasend
keyPassword=...
```

Generate a keystore once and back it up; losing it means the installed app can
never be updated:

```bash
keytool -genkeypair -v -keystore ~/.android/ultrasend-release.jks \
  -storetype PKCS12 -alias ultrasend -keyalg RSA -keysize 4096 -validity 10000
```

Then run `./gradlew :app:assembleRelease`. The APK is written to
`app/build/outputs/apk/release/app-release.apk`. Keep the keystore and
`keystore.properties` out of version control.

## Status

- Protocol v2.2: register / info / prepare-upload / upload / cancel
- Mutual TLS with self-signed RSA-2048 identity and certificate pinning
- UDP multicast discovery, manual IP fallback
- Send and receive multiple files with progress and cancellation
- Material 3 UI with dynamic color, incoming request prompt and transfer history
