# Calculatory for Android

The Android version of Calculatory: a working calculator with a secret passcode, written in Kotlin with Jetpack Compose. It follows the same passcode rules as the Windows app.

## What's behind the passcode

The hidden screen has four tabs:

- **Apps**: a private list of apps on the phone and web links, each opened with one tap. Rename, reorder or remove them from the ⋮ menu. Removing an app here doesn't uninstall it.
- **Private browser**: at the top of the Apps tab. History, cookies and sign-ins stay inside Calculatory, so nothing opened there shows in Chrome. Saved links open here too. Links that would open another app are blocked unless the site offers a web version; downloads are off. **Settings → Clear browsing data** signs out of everything.
- **Cloned apps**: **+ → Add a cloned app** makes a second copy of an installed app (Chrome, YouTube, Facebook…) with its own accounts and data. Calculatory creates an Android work profile for this the first time (one confirmation from Android) and owns it; clones show a small "2" badge. They're hidden whenever Calculatory is opened or locked. While a clone is in use, Android's launcher may show its icon in the Work tab or on the home screen; it disappears at that point. Removing a clone erases its data; **Settings → Delete all cloned apps** removes the whole profile. Android allows one work profile, only on the phone's main user. If Calculatory is uninstalled, remove the work profile in Android's Settings.
- **Notes**: notes that stay on the phone. Leaving the editor (or the app) saves them.
- **Photos**: tap **+** to copy photos in with the system photo picker (no storage permission needed). The originals stay in your gallery until you delete them. **Unhide** moves a photo back to `Pictures/Calculatory`.
- **Settings**: change the passcode and the restore code. Both need the current passcode and at least 4 digits.
- **Updates**: each time the hidden screen is opened (once per app run), the app checks this repo's latest GitHub release. If it is newer, its `.apk` downloads by itself and Android's installer opens; Android asks you to confirm, and the first time to allow installs from Calculatory. **Settings → App updates** shows the version and checks again. Updates only install over an APK signed with the same release key.

Everything is stored in the app's private folder, which other apps can't read, and Android backup is turned off for it.

## How the passcode works

- On first launch, type a number sequence and press **=**. That becomes the passcode.
- Type the passcode and press **=** to open the hidden screen. **Back**, **Lock**, or leaving the app locks it again. Opening the photo picker doesn't lock it.
- Every **=** with digits typed counts as a passcode try, including normal sums. After 3 wrong tries in a row the passcode is erased and everything on the hidden screen is moved to a backup, like the Windows app does.
- The restore code (**9999** unless changed in Settings) brings the backup back and resets the wrong-try count. It's merged with anything added since, so nothing is lost. A changed restore code stays changed after a wipe.
- Codes are stored only as salted SHA-256 hashes, the same way the Windows app stores them.
- In release builds the hidden screen is kept out of screenshots and the recent-apps preview. Debug builds allow screenshots, for testing.

Requires Android 10 or newer.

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

`versionName` and `versionCode` in `app/build.gradle.kts` follow the Windows app's version in `../package.json` (1.3.15 → `versionCode` 10315).
