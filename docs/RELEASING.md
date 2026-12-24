# Releasing

1. Raise `versionCode` and `versionName` in [app/build.gradle](../app/build.gradle). Add the version to the list in [compare_rounds.py](../tools/compare_rounds.py).
2. Run the checks in [Build and verify](DEVELOPING.md#build-and-verify) and commit.
3. Build and sign the APK. The script asks for the signing password.

   ```sh
   ./tools/release
   ```

4. Install the APK on a phone that has the previous release and check that it updates in place.
5. Push the commit, then publish the APK and its checksum.

   ```sh
   gh release create v0.15.0 build/release/steady-keys-0.15.0.apk build/release/steady-keys-0.15.0.apk.sha256
   ```

## The signing key

Android only accepts an update signed with the same key as the installed app. If the key is lost, nobody can update without uninstalling first, which deletes their settings.

The first run of `./tools/release` creates the key at `~/steady-keys.jks`. Set `STEADY_KEYSTORE` to keep it somewhere else. Back up the file and store its password in a password manager. Never add either to this repository.

The application ID, `dev.steady.keys`, is just as permanent once people have installed the app.

## Moving a phone from a debug build

Debug and release builds use the same application ID and different keys, so a release can’t replace a debug build. Uninstalling the debug build deletes its settings, **My words** and saved rounds. Take a snapshot with `./tools/rounds --usb` first. It only works with debug builds, so keep one on any phone used to collect typing data.
