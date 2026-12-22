# GitHub Diagnostic Uploader — Design and Safety Plan

Status: DESIGN ONLY. No uploader is enabled by this document.

## Scope
Add an opt-in, in-app path for sending one sanitized diagnostic record per completed passive capture session to a new GitHub Issue in:
`hambasahayasejagat-netizen/AI-GAMER-SUPER-AGENT`.

This feature is separate from Bridge V2 and does not change any existing PR, release, signing, gesture, OCR, or autopilot gate.

## User-visible behavior
- The user explicitly connects GitHub and enables automatic diagnostic upload.
- A completed STOP session is converted to a compact, versioned JSON diagnostic record.
- The record is queued locally before network transmission.
- A persistent background worker sends queued records only when network connectivity is available.
- Successful uploads are marked sent; transient failures use bounded exponential retry; permanent authorization/validation failures remain queued and are shown to the user.
- Each session has a stable UUID and is uploaded at most once by the client. The UUID is included in the issue body to support duplicate detection during recovery.
- The UI exposes connection state, queue count, last upload result, and a manual retry action. It also offers disconnect and local queue-clear controls.

## Authentication
- Never embed a personal access token, OAuth client secret, GitHub App private key, or other secret in source, resources, BuildConfig, APK, CI logs, or repository files.
- Initial implementation should accept a narrowly scoped fine-grained personal access token supplied by the owner at runtime, restricted to this one repository with Issues: read/write and Metadata: read. Do not request Contents, Actions, Pull requests, Administration, or workflow permissions.
- Store the token only as authenticated ciphertext protected by an Android Keystore AES-GCM key. Never log it, include it in diagnostic JSON, or expose it to UI state after initial entry.
- Explain that Android Keystore reduces casual extraction but cannot protect credentials on a compromised/rooted device. Provide disconnect/revoke guidance.
- If secure storage is unavailable, fail closed and do not persist the token.

## Data minimization
Allowed fields: schema version, random session UUID, app version, commit/build identifier when available, session timestamps, passive-mode flag, OCR invocation count, frame acquired/analyzed/dropped counters, drop ratio, last frame ID/dimensions/orientation, latency aggregates, heap/PSS aggregates, callback suppression count, exception count, resource-release failure count, STOP completion state, and upload/client status.
- Exclude screen images, Base64 frames, OCR text/results/snapshots, game commands, session memory/experience summaries, notifications, account identifiers, device serial/IMEI, precise location, access tokens, and unrelated Logcat.
- Do not attach raw log files. Include only explicitly allowlisted scalar metadata.
- Validate and cap payload length before enqueue and before upload.

## Delivery architecture
1. Capture service emits a sanitized final-session event only after STOP cleanup/final diagnostics are complete.
2. A repository layer snapshots the allowlisted fields and creates a UUID.
3. Persist the payload in an app-private local queue before scheduling work.
4. Use Android WorkManager with a connected-network constraint and bounded exponential backoff. Work must be unique per session UUID.
5. Worker sends HTTPS POST to GitHub REST `POST /repos/{owner}/{repo}/issues`, using a fixed repository endpoint and a fixed title prefix. Never accept an arbitrary URL from UI or queue data.
6. Treat HTTP 201 as success; 401/403 as authorization/configuration failure (no rapid retry); 404 as repository/permission mismatch; 422 as validation/duplicate/limit failure requiring inspection; 429 and 5xx as retryable with backoff. Do not log request headers or token-bearing exceptions.
7. Mark an item sent only after the response contains a valid issue number and URL. Retain a minimal local receipt, not the token.
8. Ensure no issue creation occurs when automatic upload is disabled, no token is configured, or the session is not a completed passive diagnostic session.

## Implementation gates
- First inspect the exact base commit's CI result and review the existing service STOP lifecycle.
- Add unit tests for schema allowlisting, redaction, UUID uniqueness, payload size limits, queue state transitions, retry classification, and duplicate scheduling.
- Add tests proving forbidden fields (OCR text, commands, memory summary, frame Base64, token) cannot enter the upload payload.
- Add tests proving no network request occurs before explicit opt-in and successful credential setup.
- Run regression suite and debug APK build only; no release signing or publishing.
- No physical-device, MediaProjection, or runtime upload test without separate explicit owner authorization.
- Do not create a PR, merge, or retarget any existing PR without separate authorization.

## Current governance locks
- PRs #3–#6 and #110 remain OPEN / DRAFT / UNMERGED.
- Stage 68D remains BLOCKED / HOLD ACTIVE.
- Bridge V2, its launcher, Termux bridge state, and credentials are out of scope and must not be touched.
- `GESTURE_EXECUTION_ENABLED=false`; `AI_DECISION_ENGINE_READY=false`; autopilot remains disabled.
- Passive observation remains OCR-OFF by default. This uploader must not enable OCR or capture images.
- No release signing, publication, or signing-secret inspection.
