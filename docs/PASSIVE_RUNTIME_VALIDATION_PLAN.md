# Passive Runtime Validation Plan

## Safety contract

This work branch is isolated from PRs #3–#6. It must not be merged or used to change the release Environment. Passive capture remains read-only: no AccessibilityService actions, gestures, autopilot, coordinate output, calibration persistence, or automatic coordinate storage.

## Runtime memory instrumentation

- Sample Android native allocator counters (allocated, size, free) and process native PSS.
- Sample `summary.graphics` from `Debug.MemoryInfo.memoryStats` when the platform exposes it.
- Label graphics PSS as a platform graphics-memory proxy, not an exact GPU allocation counter. Null means unavailable; do not substitute zero.
- Sample only on the existing throttled passive-analysis path (at most once per second), and emit a final snapshot on STOP.
- Existing JVM heap metrics remain separately labelled.

## Approved passive OCR scope

The owner explicitly approved read-only Score and Timer OCR on 18 December 2026, restricted to the exact 352x800 reference frame dimensions.

Fixed half-open pixel bounds:
- Score: `[14, 164, 84, 187)`
- Timer: `[268, 164, 339, 187)`

Implementation requirements:
1. Accept only frames exactly 352x800. Any other dimensions fail closed to UNKNOWN / waiting-for-approved-frame; do not scale, normalize, calibrate, or persist coordinates.
2. Crop only the two fixed approved rectangles. Never OCR the full frame in passive mode.
3. Use the bundled offline ML Kit Latin recognizer on one bounded single-thread worker, throttled to at most one OCR cycle every 1.5 seconds and never more than one cycle in flight.
4. Expose only Score/Timer OCR text and non-actionable status. No coordinate output, gesture, tap/swipe, or decision execution path.
5. Keep source and crop bitmaps under OcrResourceLease until every ML Kit task callback completes.
6. Serialize OCR publication with STOP cancellation. STOP increments the generation and clears the current snapshot while holding the publication lock; any late callback must fail the generation/cycle gate and cannot publish afterward.
7. OCR exception and crop failure paths must remain fail-closed and release resources after outstanding tasks complete.

No automatic calibration, scaling, or coordinate persistence is permitted.

## Required event logging

- Session start and mode.
- Frame acquired/analyzed/dropped counters and analysis latency.
- Frame processing exceptions (one warning per failed callback, no image contents).
- OCR task start/completion/failure and stale callback rejection.
- STOP requested, cancellation generation, resource release failures, and final counters/memory snapshot.

## CI evidence required before device review

- Exact dimension acceptance and rejection tests for the approved ROI.
- Tests for available and unavailable graphics PSS.
- OCR cycle cancellation and OcrResourceLease lifecycle tests.
- Regression suite and unsigned debug APK assembly.
- No release signing, publication, or installation as part of this CI phase.

## Device evidence required before HOLD review

On the target Android device, only after CI passes and the owner separately authorizes device testing, collect timestamped logs for a bounded passive session and verify:
- frames arrive and drops/backpressure remain bounded;
- STOP completes and no callback publishes after STOP;
- no ANR, crash, or UI regression;
- ML Kit callback/exception lifecycle is exercised;
- native heap and graphics PSS trends are recorded, with platform limitations stated;
- repeated sessions do not show monotonic retained-resource growth.

CI and JVM tests are necessary but cannot substitute for physical-device evidence.

## MediaProjection session identity guard

The isolated work branch `work/media-projection-session-generation-guard` adds a monotonically increasing capture-session identity. Each MediaProjection callback captures the identity of the session that registered it. A STOP callback must atomically invalidate that exact identity before it can release capture resources. A callback from an older projection is logged and ignored when its identity is no longer active.

Regression coverage:
- A stale projection STOP cannot invalidate a newer active session.
- STOP for the active projection invalidates its own identity.
- Manual STOP makes a later callback stale.
- New sessions receive distinct identities.

This is code-level and unit-test coverage only. It does not authorize APK installation, MediaProjection execution, or physical-device frame collection.



Projection callback cleanup hardening:
- The service retains the callback registered for the active MediaProjection session.
- Session cleanup clears the service references and calls `unregisterCallback` before optionally stopping the projection.
- Unregistration failures are logged and do not prevent the remaining resource cleanup.
- This is code-level cleanup protection; physical-device callback behavior remains unverified.
