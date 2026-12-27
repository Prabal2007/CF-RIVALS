# Android pilot

**CF Rivals Pilot** is a local debug build for Android 7.0 or newer. If you already have the APK, start with [Verify and install](#verify-and-install). Find the build number at the bottom of **Settings** or in Android’s **App info**.

## Try a practice session

Choose **Try offline demo**. In **Progress → Weekly**, open the week two weeks back. You should see four solves grouped by difficulty. Choose **Review contest** in Practice round 4. Filter by **Open**, then choose **Save for later** on 4C Registration System. Find it in **Progress → Saved**.

For live practice, enter your public Codeforces handle in **Settings** and choose **Start practice**. A rival is optional. If a refresh fails, check **Last sync** in the solo Battle Log. Keep the previous list and use **Retry** when connected. An incomplete result can still change. Refresh **Progress** after judging finishes to check saved retries.

Saved practice stays on this device. **End session** clears the handle fields but leaves saved retries and levels accessible to someone who enters the same handle. **Remove data and end session** permanently deletes that profile’s local practice data.

## Build from a clean checkout

Install Android SDK Platform 36.1, Build Tools and Platform Tools. Set `ANDROID_HOME` to the SDK directory and `JAVA_HOME` to JDK 21 for the local build. CI uses JDK 17. The first sync downloads dependencies.

```sh
git clone --branch feature/college-pilot --single-branch https://github.com/Prabal2007/CF-RIVALS.git
cd CF-RIVALS/CfRivals
git status --short
git rev-parse HEAD
```

For a specific handoff, run `git switch --detach <commit>` in this fresh clone before checking the revision. Replace `<commit>` with the supplied commit ID. Stop if the status lists changes. In Android Studio open **CF-RIVALS/CfRivals**, the directory containing `settings.gradle.kts`, and sync. Run the **app** debug variant for local development.

For a build you can trace back to source, stay in `CfRivals/` and use the first 12 characters of the Android Git tree ID. Keep the full commit separately. Multiple commits can share an Android tree.

**PowerShell**

```powershell
$tree = (git rev-parse HEAD:CfRivals).Substring(0, 12)
.\gradlew.bat "-PpilotTree=$tree" :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

**Bash**

```bash
tree=$(git rev-parse HEAD:CfRivals | cut -c1-12)
bash ./gradlew "-PpilotTree=$tree" :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
```

Omit `-PpilotTree` for a local build marked `-pilot.local`. To run instrumentation tests, connect only a disposable test device and repeat the wrapper command with `:app:connectedDebugAndroidTest` as the sole task. The tests change local profiles and preferences. Shut down the test device when finished.

## Verify and install

Use `app/build/outputs/apk/debug/app-debug.apk`. From `CfRivals/`, with Build Tools and Platform Tools on your path, check the package and signing certificate.

```sh
aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
```

Expect `com.example.cfrivals`, code `2` and version `1.0.0-pilot.<tree>`. Get the file SHA-256 with `Get-FileHash -Algorithm SHA256 app/build/outputs/apk/debug/app-debug.apk` in PowerShell or `shasum -a 256 app/build/outputs/apk/debug/app-debug.apk` in Bash. Record the full commit, version, APK SHA-256, signer certificate SHA-256 and test results together. Compare both hashes with the trusted handoff for **that APK**. A fresh local build may have a different debug signer.

Use `adb devices` to identify the intended test device. Replace `SERIAL` below with its serial.

For an upgrade, first note the profile, one saved retry and appearance choice. Check that the signer matches the previous installation. If unsure, use `adb -s SERIAL shell pm path com.example.cfrivals`, pull the reported base APK path without the `package:` prefix using `adb -s SERIAL pull PATH installed.apk`, then run `apksigner verify --print-certs installed.apk`. If the signers differ or Android rejects the update, keep the installed copy and its data. Ask for a compatible build or use a separate test device. Never uninstall or clear storage to force the upgrade.

Install or update after checking the signer.

```sh
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

After installation, confirm the version in Settings and App info. For an upgrade, reopen **Saved** and verify the same profile, retry and appearance choice survived.

## Report a problem privately

Contact the person who gave you the APK privately. Include the build number, Android version, demo or live mode, the steps you took, what you expected and what happened. Leave out handles, submission details, device identifiers and unredacted screenshots.
