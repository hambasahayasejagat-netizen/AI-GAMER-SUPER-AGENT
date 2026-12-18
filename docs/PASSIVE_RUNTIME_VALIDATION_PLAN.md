# Passive Runtime Validation Plan

## Safety contract

This work branch is isolated from PRs #3–#6. It must not be merged or used to change the release Environment. Passive capture remains read-only: no AccessibilityService actions, gestures, autopilot, coordinate output, calibration persistence, or automatic coordinate storage.

## Runtime memory instrumentation

- Sample Android native allocator counters (allocated, size, free) and process native PSS.
- Sample `summary.graphics` from `Debug.MemoryInfo.memoryStats` when the platform exposes it.
- Label graphics PSS as a platform graphics-memory proxy, not an exact GPU allocation counter. Null means unavailable; do not substitute zero.
- Sample only on the existing throttled passive-analysis path (at most once per second), and emit a final snapshot on STOP.
- Existing JVM heap metrics remain separately labelled.

## OCR design — blocked on approved HUD region definition

Passive mode currently deliberately creates no ML Kit recognizer or OCR executor and clears frame regions. Do not enable full-screen OCR.

A future passive OCR path must:
1. Use a fixed, explicitly owner-approved HUD-only region definition; do not load or persist user calibration coordinates.
2. Validate every region against the actual frame dimensions and fail closed to UNKNOWN when missing or invalid.
3. Crop only the approved HUD region(s), process at a bounded interval on a single worker, and never publish pixel bounds or actionable coordinates.
4. Keep bitmap ownership under OcrResourceLease until every ML Kit task callback completes.
5. On STOP, cancel publication via a generation token, reject late callbacks, log completion/exception outcomes, and defer resource release until in-flight tasks finish.
6. Expose only non-actionable OCR status/text fields explicitly approved for diagnostics; no tap/swipe command path.

No ROI has been guessed or enabled by this design. Implementation remains blocked until the owner supplies or confirms the exact permitted HUD fields and their fixed region source.

## Required event logging

- Session start and mode.
- Frame acquired/analyzed/dropped counters and analysis latency.
- Frame processing exceptions (one warning per failed callback, no image contents).
- OCR task start/completion/failure and stale callback rejection, once OCR is approved.
- STOP requested, cancellation generation, resource release failures, and final counters/memory snapshot.

## Device evidence required before HOLD review

On the target Android device, collect timestamped logs for a bounded passive session and verify:
- frames arrive and drops/backpressure remain bounded;
- STOP completes and no callback publishes after STOP;
- no ANR, crash, or UI regression;
- ML Kit callback/exception lifecycle is exercised only after approved ROI implementation;
- native heap and graphics PSS trends are recorded, with platform limitations stated;
- repeated sessions do not show monotonic retained-resource growth.

CI and JVM tests are necessary but cannot substitute for physical-device evidence.
