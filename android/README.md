# Calculatory for Android

The Android version of Calculatory: a working calculator with a secret passcode, written in Kotlin with Jetpack Compose. It follows the same passcode rules as the Windows app.

## How the passcode works

- On first launch, type a number sequence and press **=**. That becomes the passcode.
- Type the passcode and press **=** to open the hidden screen. **Back**, **Lock**, or leaving the app locks it again.
- Every **=** with digits typed counts as a passcode try, including normal sums. After 3 wrong tries in a row the passcode is erased, and the next code entered becomes the new one.
- The restore code (**9999**) resets the wrong-try count.
- Codes are stored only as salted SHA-256 hashes, the same way the Windows app stores them.
- The hidden screen is empty for now and is kept out of screenshots and the recent-apps preview.

## Build

You need JDK 17 or newer and the Android SDK with platform **android-37.2**. Android Studio installs both.

```powershell
cd android
.\gradlew.bat testDebugUnitTest   # unit tests
.\gradlew.bat assembleDebug       # app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat assembleRelease     # app\build\outputs\apk\release\app-release.apk
```

If Gradle says `JAVA_HOME is set to an invalid directory`, point `JAVA_HOME` at an installed JDK first, for example:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.11.10-hotspot'
```

### Release signing

`assembleRelease` signs the APK with the key in `android/keystore/calculatory-release.jks`, using the passwords in `android/keystore.properties`. Neither file is in git. **Back both up somewhere safe:** Android only installs an update over an existing install if it is signed with the same key. Without the key, users would have to uninstall (and lose the app's data) to update.

Without `keystore.properties`, `assembleRelease` builds an unsigned APK.

## Version

`versionName` and `versionCode` in `app/build.gradle.kts` follow the Windows app's version in `../package.json` (1.3.13 → `versionCode` 10313).
