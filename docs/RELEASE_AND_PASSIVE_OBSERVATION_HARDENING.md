# Release and passive-observation hardening

## Release policy
- `build-apk.yml` is test-only with `contents: read`; it no longer signs or publishes APKs.
- `release-apk.yml` grants `contents: write` only to the release job.
- The release job targets the GitHub Environment `android-release-approval`.
- Before signing, it verifies that the pushed tag resolves to `GITHUB_SHA` and that commit is an ancestor of `origin/main`.
- Regression tests run before signing secrets are read.
- Repository owners MUST configure `android-release-approval` in Settings > Environments with required reviewer(s), restrict deployment branches/tags, and prevent self-review where supported. A YAML environment reference alone does not create reviewer protection.
- Branch protection and tag-creation permissions remain repository settings.

## Passive MediaProjection mode
- Start `ScreenCaptureService` with `EXTRA_PASSIVE_OBSERVATION=true` after a fresh user-granted MediaProjection prompt.
- Stored calibration is not loaded; frame regions remain null and setter attempts are rejected.
- JPEG/Base64 export, retained preview snapshots, and OCR are bypassed.
- Actual frames flow through `CryptoHexPassiveFrameObserver`, the production edge extractor, and the three-frame lattice grouper.
- The in-memory temporal window is capped at three frames. Invalid order/dimensions, candidate overflow, or ambiguous grouping remain UNKNOWN with empty slot bounds.
- No coordinates or screenshots are persisted. In-memory observation state is cleared on stop.
- The passive mode does not start AccessibilityService. Keep AI Gamer Accessibility access disabled in Android settings during observation.

## Permanent gesture lock
- `tapAt()` and `swipe()` each check the compile-time false `GESTURE_EXECUTION_ENABLED` switch directly and return before building or dispatching a gesture.
- Runtime autopilot state cannot bypass this guard.

## Not performed
- No APK build/sign/publish/install or physical-device test.
- PR #3 remains untouched and unmerged.
- Environment reviewer protection still requires owner configuration in GitHub Settings.