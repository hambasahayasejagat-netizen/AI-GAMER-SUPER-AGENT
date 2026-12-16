# Android APK release signing

The application ID is intentionally fixed at `com.example.aigamebuddy`. Keep it unchanged for every update.

## One-time signing key setup

Create a private release keystore on a device you control. On Termux, install the Java toolchain first. Do not commit the keystore, attach it to an issue, or paste its passwords into chat.

```bash
pkg update
pkg install openjdk-17 coreutils
mkdir -p "$HOME/ai-game-buddy-signing"
cd "$HOME/ai-game-buddy-signing"
keytool -genkeypair -v \\
  -keystore ai-game-buddy-release.jks \\
  -alias ai-game-buddy \\
  -keyalg RSA -keysize 2048 -validity 10000
base64 -w 0 ai-game-buddy-release.jks
```

Keep the generated Base64 output private; it is the value for the GitHub secret. `keytool` interactively asks for the keystore password, key password, and certificate details. Save both passwords securely. If `base64 -w 0` is unsupported, use `base64 ai-game-buddy-release.jks | tr -d '\\n'`.

Choose and securely back up the keystore and both passwords. Losing this key prevents future in-place updates signed with the same identity.

For GitHub Actions, encode the keystore as one Base64 line:

```bash
base64 -w 0 ai-game-buddy-release.jks
```

In the repository's **Settings → Secrets and variables → Actions**, add these repository secrets:

- `ANDROID_KEYSTORE_BASE64`: the complete Base64 output
- `ANDROID_KEYSTORE_PASSWORD`: keystore password
- `ANDROID_KEY_ALIAS`: `ai-game-buddy` (or the alias you chose)
- `ANDROID_KEY_PASSWORD`: key password

Never put secret values in repository files or workflow logs.

## Publishing

After all four secrets are configured, push a version tag such as `v0.1.0`. The release workflow builds a signed APK and attaches the raw `app-release.apk` file to a GitHub Release.

The workflow uses its monotonically increasing GitHub Actions run number as Android `versionCode`, and the tag (without the leading `v`) as `versionName`.

## Update compatibility

Every release must use the same application ID and the same private signing key. Do not delete app data or uninstall the installed app for routine updates. Android will reject an update if its signing certificate differs or its version code is not higher.
