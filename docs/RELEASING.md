# Releasing

1. Raise `versionCode` and `versionName` in [app/build.gradle](../app/build.gradle). Add the version to the list in [compare_rounds.py](../tools/compare_rounds.py).
2. Run the checks in [Build and verify](DEVELOPING.md#build-and-verify) and commit.
3. Fetch the German model with `./tools/fetch-german`. Its license only allows non-commercial distribution, which then applies to the APK. Build and sign the APK. The script asks for the signing password.

   ```sh
   ./tools/release
   ```

4. Install the APK on a phone that has the previous release and check that it updates in place.
5. Push the commit, then publish the APK and its checksum.

   ```sh
   gh release create vX.Y.Z build/release/steady-keys-X.Y.Z.apk build/release/steady-keys-X.Y.Z.apk.sha256
   ```

## The signing key

Android only accepts an update signed with the same key as the installed app. If the key is lost, nobody can update without uninstalling first, which deletes their settings.

The first run of `./tools/release` creates the key at `~/steady-keys.jks`. Set `STEADY_KEYSTORE` to keep it somewhere else. Back up the file and store its password in a password manager. Never add either to this repository.

The application ID, `dev.steady.keys`, is just as permanent once people have installed the app.

## Moving a phone from a debug build

Debug and release builds use the same application ID and different keys, so a release can’t replace a debug build. Uninstalling the debug build deletes its settings, **My words** and saved rounds. Take a snapshot with `./tools/rounds --usb` first. It only works with debug builds, so keep one on any phone used to collect typing data.

## Fork builds

The fork [supermar1010/steady-keys](https://github.com/supermar1010/steady-keys) builds with GitHub Actions ([build.yml](../.github/workflows/build.yml)). Every push to `main` or `fork`, and every manual run, fetches the German model, tests, builds a release APK, signs it and publishes it as a prerelease named `build-<run number>` with a `.sha256` file. Open the release on the phone's browser to download the APK.

- The application ID is `dev.steady.keys.fork` and the label is **Steady Keys Fork**, so it installs next to the upstream app. Source packages and the namespace stay `dev.steady.keys`. Tools in [tools](../tools) read `STEADY_APP_ID` (default `dev.steady.keys.fork`) to find the installed app.
- `versionCode` is the workflow run number, passed as `-PbuildNumber=<n>`, so each build updates the last one in place. Without the property, local builds keep the `versionCode` in `app/build.gradle`. `versionName` gets the suffix `-fork.<n>`.
- The workflow signs with the fork key, kept as the repository secrets `STEADY_KEYSTORE_B64` (base64 of the PKCS12 file, alias `steady-fork`) and `STEADY_KEYSTORE_PASSWORD`. Losing the key means everyone must uninstall before updating, so back up `~/.android/steady-keys-fork.jks` and its password. This key is separate from the upstream release key.
- The workflow has no `pull_request` trigger, so secrets never reach code from other repositories.
