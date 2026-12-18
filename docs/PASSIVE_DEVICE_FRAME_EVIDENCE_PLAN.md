# Passive Device Frame Evidence Collection Plan

Status: PRE-EXECUTION PLAN ONLY — NOT AUTHORIZED TO RUN.

Target branch: `work/passive-runtime-diagnostics-design`

This plan is approved for its written procedure and safeguards. The owner has separately authorized safe OCR-off diagnostic code work on this isolated work branch. It does not authorize APK installation, MediaProjection use, physical-device testing, frame collection, Profile B implementation, PR creation/merge/retarget, release actions, or any gesture/action execution.

## 1. Purpose

Collect the minimum evidence needed to define a device-specific Profile B from the actual bitmap delivered to the passive observer/OCR pipeline. The evidence must establish the exact runtime frame width and height and the device orientation/configuration under which those dimensions were observed.

Profile A remains fixture-only:
- Dimensions: 352 × 800.
- Score: `[14, 164, 84, 187)`.
- Timer: `[268, 164, 339, 187)`.

Profile A must not be adapted to device frames. Profile B remains undefined until evidence is reviewed and its exact dimensions and ROI bounds are separately approved.

## 2. Observation targets

Observe only the actual delivered frame bitmap dimensions at the passive observer/OCR boundary. Do not substitute physical display resolution, logical DisplayMetrics, screenshot file dimensions, or an assumed half-resolution value.

Candidate display configurations to record, only if they already occur naturally and are explicitly included in a later approved session:
- Portrait: record the actual orientation and delivered bitmap width × height.
- Landscape: record the actual orientation and delivered bitmap width × height.
- Any other resolution or orientation is a separate evidence profile candidate and must not be inferred from either of the above.

Known repository reference material is not a device-runtime measurement:
- Existing uploaded portrait screenshots are commonly labelled 1080 × 2400.
- One uploaded screenshot is labelled 2400 × 1080 (landscape).
- Existing video fixtures are 352 × 800 and are fixture evidence only.

Do not rotate, resize, normalize, pad, or crop frames to match these references. A distinct exact-dimension Profile B candidate is required for each genuinely different delivered frame size/orientation combination.

## 3. Proposed bounded procedure (requires separate approval)

Preconditions:
1. CI and code audit for the exact candidate commit have passed.
2. Owner explicitly authorizes physical-device passive observation for the named device, build artifact, branch/commit, and duration.
3. The app is already available to the owner through their normal approved process. This plan does not authorize installation or provide permission to install an APK.
4. Confirm passive/read-only mode; verify `GESTURE_EXECUTION_ENABLED = false` and `AI_DECISION_ENGINE_READY = false`.
5. **Critical OCR gate:** metadata-only passive capture now defaults to OCR OFF. `MainActivity` explicitly sends `EXTRA_PASSIVE_OCR_ENABLED=false`; `ScreenCaptureService` does not initialize the ML Kit recognizer or OCR executor for that mode. OCR can only be initialized in passive mode if a separate explicit intent flag opts in. The policy is covered by `PassiveCaptureOcrPolicyTest`. This is code-level evidence only; the exact candidate commit must pass CI and receive code review before any physical session. Runtime OCR invocation count must still be confirmed as zero from the approved diagnostic evidence.
6. No PR or release governance setting is changed.

Procedure after authorization:
1. Record device model, Android version, display orientation, display configuration, app build/commit, and session start timestamp.
2. Start one passive MediaProjection session using the explicit user consent flow.
3. Observe the dimensions reported by the bitmap actually delivered to the passive observer/OCR boundary. Record width, height, frame ID, monotonic timestamp, and orientation.
4. Verify from the diagnostic build/configuration and runtime logs that OCR recognizer/task invocation count remains zero, including when dimensions equal 352 × 800. If zero OCR cannot be guaranteed, do not start the session.
5. Retain only dimension/diagnostic metadata; do not derive, save, or publish ROI coordinates.
6. Limit active observation to **30 seconds maximum** after the first valid frame. Stop sooner once sufficient dimension samples are recorded. Absolute session cap: **60 seconds** from capture start, including startup and cleanup.
7. Request STOP explicitly. Wait for the service STOP/final diagnostics and resource cleanup confirmation.
8. If STOP or cleanup is not confirmed promptly, do not restart capture; record the failure and end the test according to the app's safe shutdown procedure.

No background or unattended observation. No repeated sessions or orientation switching unless separately listed in the owner authorization.

## 4. Evidence to retain

Minimum evidence record:
- Session ID and UTC/local timestamp with timezone.
- Device model and Android version.
- Orientation/display configuration.
- App version, exact commit SHA, and artifact identifier/hash.
- Actual delivered frame width × height, observed frame count, and representative frame IDs/timestamps.
- Confirmation that no resize, scale, forced crop, normalization, or automatic calibration occurred.
- STOP requested/completed timestamps.
- Final acquired/analyzed/dropped counters, native heap allocated/size/free, native PSS, and graphics PSS if available (otherwise explicit null/unavailable).
- OCR invocation count must be zero for an unapproved Profile B evidence-only session.
- Callback, exception, resource-release, ANR, crash, and stale-publication outcomes.

Privacy minimization:
- Prefer metadata and diagnostic logs over retaining screen imagery.
- If a representative frame is later deemed necessary, obtain separate explicit approval for its capture/retention and redact unrelated personal content before sharing.
- Never upload tokens, credentials, notifications, messages, or unrelated screen content.
- Do not store ROI coordinates automatically or persist frame-derived calibration.

## 5. Stop and cleanup requirements

STOP immediately if any of the following occurs:
- User requests STOP.
- Frame dimensions are zero, unstable, unexpected, or exceed the existing capture pixel budget.
- App becomes unresponsive, ANR/crash occurs, thermal/resource warning appears, or UI regression is observed.
- Capture/OCR callback throws repeatedly, resource release fails, or STOP completion cannot be confirmed.
- Any gesture, tap, swipe, autopilot, action decision, coordinate output, or automatic persistence is observed.

Expected cleanup:
1. Send the existing explicit STOP action.
2. Cancel/invalidate the current capture/OCR generation.
3. Confirm no late callback publishes after STOP.
4. Confirm ImageReader, VirtualDisplay, MediaProjection, worker thread, bitmaps, OCR tasks/recognizer, and executor are released according to the existing lifecycle.
5. Confirm final diagnostics are emitted and service is no longer running.
6. Do not automatically restart.

## 6. Profile B decision gate

After evidence review, prepare a separate proposal containing:
- Exact delivered frame width and height.
- Exact Score and Timer half-open pixel bounds.
- Reference evidence ID/provenance.
- Explicit orientation/configuration applicability.
- Positive and negative validation cases.

Until the owner approves every value, Profile B remains NOT DEFINED / NOT APPROVED and all unmatched frames remain `UNKNOWN` / `waiting_for_approved_frame`.

No scaling, resizing, normalization, forced cropping, auto-calibration, inferred coordinates, automatic coordinate persistence, or fallback to Profile A is permitted.

## 7. Governance and current locks

- PRs #3, #4, #5, and #6 remain OPEN / DRAFT / UNMERGED.
- No new PR is to be created as part of this plan.
- Do not merge or retarget any PR.
- Do not modify Environment `android-release-approval`.
- Do not populate or inspect signing secret values:
  `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
- No release signing, tags, publication, or release.
- `GESTURE_EXECUTION_ENABLED = false`.
- `AI_DECISION_ENGINE_READY = false`.
- No autopilot, gestures, taps, swipes, action decisions, coordinate output, or automatic coordinate persistence.
- No capture dimension changes in `ScreenCaptureService.kt`.
- The plan and OCR-off code change do not authorize physical execution. APK installation, MediaProjection use, and frame collection still require a separate explicit execution authorization after CI and code review.


## 8. Owner review decision

- Owner review of this pre-execution plan: APPROVED.
- Approval scope: the plan and its safeguards only.
- Physical-device observation, APK installation, MediaProjection session, and frame collection: NOT YET AUTHORIZED; require a separate explicit execution authorization.
- All repository, release, signing, and gesture safety locks remain unchanged.


## 9. Final STOP diagnostic fields (candidate implementation)

The passive final STOP summary records the last bitmap delivered to the passive observer: frame ID, exact bitmap width and height, and current display orientation (`portrait`, `landscape`, or `undefined`). It also records `ocrInvocationCount` (incremented immediately before each actual `TextRecognizer.process` call), stale callback publication attempts rejected by the generation guard, passive processing/memory-sampling exceptions, and resource-release callback failures. Existing frame counters, latency, JVM heap, native heap, native PSS, and nullable graphics PSS remain included.

Unit tests verify counter behavior, not a physical device session. A zero OCR count is future session evidence only when the final STOP summary is present for the exact tested commit. A zero resource-release failure count means no release callback reported an exception; it is not proof of OS-level reclamation.
