# Device ROI Profile Specification (Draft)

Status: specification only — not implementation approval.

Target branch: `work/passive-runtime-diagnostics-design`

This document defines how a future device-specific passive HUD ROI profile may be proposed and approved. It does not change capture dimensions, activate a new ROI, authorize device testing, or modify PRs #3–#6.

## 1. Safety and scope

- Passive observation and OCR are read-only.
- OCR may process only the explicitly approved Score and Timer rectangles for the exact frame dimensions associated with the selected profile.
- No full-frame OCR in passive mode.
- No scaling, resizing, normalization, forced cropping, coordinate inference, automatic calibration, or automatic coordinate persistence.
- No gestures, taps, swipes, autopilot, action decisions, or coordinate output.
- Any missing, ambiguous, invalid, or mismatched profile must fail closed to `UNKNOWN` / `waiting_for_approved_frame`.
- A profile is not active merely because it is documented. It requires separate owner approval and a later implementation review.

## 2. Profile model

Each profile is an immutable specification containing:

- A unique profile identifier and human-readable purpose.
- Exact frame width and height in pixels.
- Exact half-open pixel bounds for Score and Timer: `[left, top, right, bottom)`.
- Reference-frame provenance (source, capture method, and evidence identifier).
- Approval record (owner decision and date).
- Optional version number for explicit review when any value changes.

A profile is valid only when all of the following hold:

1. The incoming cropped frame width and height exactly equal the profile dimensions.
2. Both rectangles have non-negative left/top coordinates.
3. Each rectangle has positive width and height.
4. Each rectangle is entirely inside the exact frame bounds.
5. The profile is explicitly approved and selected by the application configuration.
6. No conflicting or duplicate active profile matches the same selection context.

Do not infer a profile from approximate dimensions, device model, density, orientation, or neighboring resolutions.

## 3. Retained fixture profile — Profile A

Identifier: `cryptohex-fixture-352x800-v1`

Purpose: recorded-video fixture validation only.

- Exact frame dimensions: 352 × 800.
- Score: `[14, 164, 84, 187)`.
- Timer: `[268, 164, 339, 187)`.
- This is the owner-approved fixture profile.
- It must remain separate from any future device profile.
- It must not be stretched, shifted, or adapted to device frames.

## 4. Proposed device profile — Profile B

Identifier: pending owner-approved name/version.

Status: NOT DEFINED / NOT APPROVED.

The device profile must not receive dimensions or ROI coordinates until suitable device-frame evidence is collected under a separately authorized passive test.

Required evidence before proposing values:

- Actual dimensions of the frame bitmap delivered to the passive observer/OCR path, not merely physical display dimensions or logical display metrics.
- Device orientation and display configuration relevant to that capture session.
- A representative reference frame showing the HUD clearly.
- Evidence identifier and timestamp, with personal or unrelated screen content minimized.
- Confirmation that the frame is not resized, normalized, or force-cropped to make it fit a proposed profile.

After evidence review, propose exact width, height, Score bounds, and Timer bounds as a new versioned profile. The owner must explicitly approve all values before implementation. Approval of Profile A does not approve Profile B.

## 5. Runtime selection and fail-closed behavior

- Select a profile only through an explicit, reviewed configuration mapping.
- Match the actual incoming frame dimensions exactly.
- If no approved profile matches, do not crop or invoke OCR; publish/retain `UNKNOWN` or `waiting_for_approved_frame`.
- If multiple profiles match ambiguously, treat the result as `UNKNOWN`.
- If either rectangle is invalid or outside the frame, reject the entire profile for that frame.
- If frame dimensions change during a session, re-evaluate exact profile matching for each frame; unmatched frames remain `UNKNOWN`.
- Never fall back from a device profile to the fixture profile, or vice versa.
- OCR output remains limited to Score/Timer text and non-actionable status.

## 6. Capture dimensions are a separate contract

The ROI profile does not prescribe or modify MediaProjection, VirtualDisplay, ImageReader, or capture output dimensions.

The current capture implementation derives width/height from display metrics and enforces minimums. A future change to those dimensions requires a separate owner-approved capture specification and code review. Lowering a minimum width alone does not guarantee a particular frame width and may not preserve the full screen.

The ROI profile must conform to the actual delivered frame dimensions; capture must not be manipulated to fit an ROI profile without separate approval.

## 7. Validation requirements for a future implementation

For every approved profile:

- Exact-dimension positive test.
- Width mismatch and height mismatch negative tests.
- Bounds and off-frame rectangle rejection tests.
- Unknown/unapproved profile rejection test.
- Ambiguous profile selection rejection test.
- Proof that no resize, normalization, forced crop, or coordinate persistence occurs.
- OCR only receives the two approved crops.
- STOP/generation guards and resource-lease behavior remain intact.
- Callback, exception, and stale-result paths remain fail-closed.

CI and fixture tests do not constitute physical-device runtime evidence.

## 8. Separate authorization gates

This specification grants no authorization for:

- Changing capture dimensions or ROI implementation.
- Installing or running an APK on a physical device.
- Collecting device runtime evidence.
- Creating or merging a PR, retargeting a PR, or changing the release Environment.
- Signing, tagging, publishing, or releasing an APK.
- Enabling gestures, autopilot, or decision execution.

Those actions require separate explicit owner authorization.

## 9. Current decision record

- Profile A (352 × 800 fixture): approved and retained.
- Profile B (device-specific): direction approved for specification only; dimensions and ROI pending evidence and owner approval.
- Automatic calibration/scaling/persistence: prohibited.
- PRs #3–#6: remain OPEN / DRAFT / UNMERGED.
- Release Environment and signing secrets: unchanged and out of scope.
