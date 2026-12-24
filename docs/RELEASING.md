# Releasing

## Create the signing key once

Android only accepts an update signed with the same key as the installed app. If the key is lost, nobody can update without uninstalling first. Keep it and its passwords in a password manager, with a backup, and never in this repository.

```sh
keytool -genkeypair -v -keystore ~/steady-keys.jks -alias steady -keyalg RSA -keysize 4096 -validity 10000
```

Then create `keystore.properties` in the project root. Git ignores it.

```properties
storeFile=/absolute/path/to/steady-keys.jks
storePassword=…
keyAlias=steady
keyPassword=…
```

The application ID, `dev.steady.keys`, is also permanent once people have installed the app.

## Build a release

1. Raise `versionCode` and `versionName` in [app/build.gradle](../app/build.gradle). Add the version to the list in [compare_rounds.py](../tools/compare_rounds.py).
2. Run the checks in [Build and verify](DEVELOPING.md#build-and-verify).
3. Build the signed files.

   ```sh
   . ./tools/env.sh
   ./gradlew clean assembleRelease bundleRelease
   "$ANDROID_HOME"/build-tools/35.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   ```

   Without `keystore.properties`, Gradle writes `app-release-unsigned.apk`, which Android won’t install.
4. Install the APK on a phone that has the previous release and check that it updates in place.

The APK is for direct downloads, such as a GitHub release. The bundle in `app/build/outputs/bundle/release/` is for Google Play.

## Moving a phone from a debug build

Debug and release builds use the same application ID and different keys, so a release can’t replace a debug build. Uninstalling the debug build deletes its settings, **My words** and saved rounds. Take a snapshot with `./tools/rounds --usb` first. It only works with debug builds, so keep one on any phone used to collect typing data.
