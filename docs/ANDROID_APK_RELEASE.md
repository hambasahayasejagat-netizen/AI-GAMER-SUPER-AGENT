# Android APK release signing

The application ID is intentionally fixed at `com.example.aigamebuddy`. Keep it unchanged for every update.

## One-time signing key setup using GitHub Codespaces

No Termux installation is required. Use a GitHub Codespace opened from this repository. Do not commit the keystore, upload it to a public issue, or paste passwords into chat.

1. Open the repository on GitHub.
2. Select **Code → Codespaces → Create codespace on setup/android-foundation**.
3. In the Codespaces terminal, install Java 17 if `keytool` is not available:

   ```bash
   sudo apt-get update
   sudo apt-get install -y openjdk-17-jdk
   ```

4. Create the keystore in the Codespace:

   ```bash
   mkdir -p "$HOME/ai-game-buddy-signing"
   cd "$HOME/ai-game-buddy-signing"
   keytool -genkeypair -v \
     -keystore ai-game-buddy-release.jks \
     -alias ai-game-buddy \
     -keyalg RSA -keysize 2048 -validity 10000
   base64 -w 0 ai-game-buddy-release.jks
   ```

5. Save the keystore file securely. Copy the Base64 output directly into the GitHub secret below. Do not share it in chat, an issue, a commit, or a pull request.
6. In the repository, open **Settings → Secrets and variables → Actions → New repository secret** and add:

   - `ANDROID_KEYSTORE_BASE64`: the complete Base64 output
   - `ANDROID_KEYSTORE_PASSWORD`: keystore password
   - `ANDROID_KEY_ALIAS`: `ai-game-buddy`
   - `ANDROID_KEY_PASSWORD`: key password

Keep a secure backup of the original `.jks` file and both passwords. Losing this key prevents future in-place updates signed with the same identity. Close/delete the Codespace after confirming your backup and secrets are saved.

## Publishing

After all four secrets are configured, publish a version tag such as `v0.1.0`. The release workflow builds a signed APK and attaches the raw `app-release.apk` file to a GitHub Release.

The workflow uses its monotonically increasing GitHub Actions run number as Android `versionCode`, and the tag (without the leading `v`) as `versionName`.

## Update compatibility

Every release must use the same application ID and the same private signing key. Do not delete app data or uninstall the installed app for routine updates. Android will reject an update if its signing certificate differs or its version code is not higher.


## Stable debug APK signing (for ZIP artifacts)

The GitHub Actions debug workflow now requires one repository secret named
`ANDROID_DEBUG_KEYSTORE_BASE64`. This keeps the debug APK signing identity
constant across hosted runners and allows later debug APKs to update the same
installation.

Create a dedicated debug keystore once in GitHub Codespaces (no Termux):

```bash
mkdir -p "$HOME/ai-game-buddy-debug-signing"
cd "$HOME/ai-game-buddy-debug-signing"
keytool -genkeypair -v \
  -keystore debug.keystore \
  -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass android -keypass android \
  -dname "CN=Android Debug,O=AI Game Buddy,C=ID"
base64 -w 0 debug.keystore
```

Copy the Base64 output into **Settings → Secrets and variables → Actions**
as the single repository secret `ANDROID_DEBUG_KEYSTORE_BASE64`.
Keep the original keystore backed up privately. Never commit it or post it
in an issue or chat. The workflow validates the key before building and
fails rather than silently producing an APK signed with a different key.

Each workflow run uses its monotonically increasing GitHub run number as
`versionCode`. The package ID remains `com.example.aigamebuddy`.

**Important migration note:** APKs already installed from earlier hosted
debug builds may have been signed with a different temporary key. Android
cannot replace those installations with a new signing identity. The first
transition to this permanent key may therefore require one uninstall/reinstall;
after that one-time transition, future APK updates use the same key and retain
app data during normal updates. If preserving existing app data is essential,
do not uninstall until that data has been exported or confirmed disposable.


## Reuse the established AI Game Vision signing identity

The APK workflow now follows the signed-release pattern in `hambasahayasejagat-netizen/ai-game-vision`. It uses the same secret names: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`.

For updates to install over an existing AI Gamer app, these secrets must contain the exact same keystore identity used to sign the currently installed APK. GitHub Actions secrets are repository-scoped and are not automatically shared from `ai-game-vision`. Add the same original keystore and credentials to this repository under **Settings → Secrets and variables → Actions**. Do not generate a different key if update compatibility is required.

The workflow produces `app-release.apk` as the `ai-gamer-agent-release-apk` Actions artifact (downloaded inside a ZIP wrapper). The package ID remains `com.example.aigamebuddy`; `versionCode` increments with each GitHub Actions run. A signing mismatch with the installed APK cannot be repaired by Gradle configuration alone: Android requires the exact same signing certificate for in-place updates.
