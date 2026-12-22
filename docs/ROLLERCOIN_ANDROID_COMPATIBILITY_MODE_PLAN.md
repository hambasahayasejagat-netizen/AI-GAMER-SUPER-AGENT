# RollerCoin Android Compatibility Mode — Implementation Plan

## Status

Design-only baseline. This document does not authorize device testing, OCR activation, gameplay automation, APK installation, release signing, or changes to RollerCoin itself.

Target repository: `hambasahayasejagat-netizen/AI-GAMER-SUPER-AGENT`
Target application package: `com.patchnotes.rollercoin`

## Objective

Add a read-only compatibility layer to the existing AI Gamer Agent so it can identify the official RollerCoin Android app as the foreground target and present game-specific observation context. All implementation remains inside AI Gamer Agent. The official RollerCoin package, APK, resources, and private app data must not be modified, extracted, or reverse engineered.

## Constraints

- Preserve `GESTURE_EXECUTION_ENABLED=false`, `AI_DECISION_ENGINE_READY=false`, and autopilot OFF.
- No taps, swipes, gestures, automated navigation, mining actions, purchases, or gameplay progression.
- No OCR enablement or screen-text collection as part of this phase.
- No screenshot/frame upload. Existing diagnostic uploader remains opt-in, metadata-only, and disabled by default.
- Do not add broad package enumeration or `QUERY_ALL_PACKAGES`; declare visibility only for the exact RollerCoin package if package detection is implemented.
- Do not request new Android permissions beyond the minimum needed for an explicitly approved feature.
- Do not change Bridge V2, its launcher, credentials, signing configuration, protected branches, or existing PR governance.
- No device test, app launch, or MediaProjection session without separate user authorization.

## Proposed components

### Phase 1 — Installed-app detection (read-only)

- Define one constant for package ID `com.patchnotes.rollercoin`.
- Use Android PackageManager to check whether that exact package is installed.
- If required by Android package visibility, add a single-package `<queries><package .../></queries>` declaration.
- Display one of: `INSTALLED`, `NOT INSTALLED`, or `UNKNOWN` (for lookup errors).
- Do not silently launch RollerCoin and do not prompt the user to install it.

Acceptance:
- Unit tests cover installed, not-installed, and lookup-error outcomes.
- No package list, app inventory, account data, or precise location is collected.

### Phase 2 — Explicit target selection

- Offer a user-controlled “RollerCoin” target selection in AI Gamer Agent.
- If the user explicitly chooses Open, use the package launch intent; never launch in the background.
- If the package is absent or has no launch intent, show a clear non-blocking status.
- Target selection alone does not start screen capture or AccessibilityService automation.

Acceptance:
- No launch occurs during app startup, refresh, or background work.
- No automatic re-launch after returning from RollerCoin.

### Phase 3 — Foreground-target confirmation

- When a separately authorized AccessibilityService session is active, inspect only the event package name needed to confirm whether RollerCoin is foreground.
- Do not store event text, view hierarchy, node labels, coordinates, or account identifiers.
- If the target cannot be confirmed, report `UNKNOWN`; never infer it from a screenshot or package name substring.
- A target change must not trigger any gameplay action.

Acceptance:
- Exact package match only.
- No event content is retained.
- Passive observation remains read-only and OCR OFF.

### Phase 4 — Game-specific analysis (not authorized yet)

Potential later work: game-state classification and Mining Power interpretation from explicitly provided evidence. This requires a separate design review, explicit user approval, and assessment of RollerCoin's terms before any live screen interpretation or gameplay interaction. No implementation in this phase.

## Test strategy

- Pure unit tests for exact package matching and status mapping.
- Robolectric tests for PackageManager lookup behavior where practical.
- CI regression tests only; do not build or publish an APK for each incremental change.
- No physical-device validation until the user separately authorizes a bounded test.

## Exit criteria

Phase 1 is complete only when detection and its tests pass, the exact package visibility declaration is reviewed, and all safety-lock regression checks pass. The branch remains unmerged and no PR is opened until explicitly authorized.
