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
