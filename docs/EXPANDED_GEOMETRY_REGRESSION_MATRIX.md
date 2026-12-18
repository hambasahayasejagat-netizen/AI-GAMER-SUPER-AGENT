# Expanded Geometry Regression Matrix

Branch: experiment/expanded-geometry-regression
Parent: 7ed6226936ab8f2c71b40e9a19ca53f0a0f09bda
Scope: isolated validation only; no production algorithm changes.

## Shared invariants

- Any UNKNOWN result must have an empty slotBounds map.
- Any scan with candidateLimitReached=true must resolve UNKNOWN, with empty slotBounds.
- The configured candidate cap is 2,048. Test both the boundary (2,048 candidates, limit flag false only if extractor semantics say the cap was not exceeded) and the overflow condition (limit flag true). The flag, not an assumed raw list length, is authoritative.
- Record frame dimensions, boardSurfaceBounds, boardMeanRadius, candidate count, radiusX/radiusY, mergeDistance, computed diameter allowance, and expected status for every fixture.
- Never scale candidate coordinates without scaling radii, board surface, and grouper parameters consistently.

## Matrix

| ID | Dimension | Fixture design | Expected | Geometric rationale |
|---|---|---|---|---|
| G1 | Resolution / coordinate scale | Same normalized board/tray geometry rendered at 352x800, 704x1600, and 432x960; scale centers, radii, and surface bounds by the same factor; assert boardMeanRadius scales proportionally. | VALID for clean three-slot geometry | A similarity transform preserves normalized distances and ratios; pixel thresholds must be interpreted against the scaled board radius. |
| G2 | Aspect ratio / frame size | Keep board/tray geometry normalized while vary frame canvas and margins; include portrait and wider frames without changing local object geometry. | VALID for clean geometry; UNKNOWN if surface evidence is inconsistent | Canvas dimensions alone must not change local topology; surface boundary checks remain explicit. |
| G3 | Radius / candidate spacing | Sweep radiusX/radiusY and adjacent candidate distances around mergeDistance and the radius-aware diameter limit, including exact-limit and +1 px cases. | VALID at supported exact envelope; UNKNOWN above envelope | Distinguishes legitimate duplicate consolidation from transitive bridge growth. |
| G4 | Dense nearby components | Increase nearby tray and board candidates while retaining separable three-object geometry; add a fourth plausible object as a separate ambiguity case. | VALID for exactly three separable objects; UNKNOWN for four plausible objects | Density is not itself ambiguity; object count and component extent are. |
| G5 | Noise / clipping / partial edges | Add low-support noise, partial candidates at frame edges, and candidates crossing board/tray boundary. | VALID only when noise is safely discardable and three slots remain proven; otherwise UNKNOWN | Partial or boundary-crossing evidence must not create a speculative slot. |
| G6 | Bridge shapes | Horizontal, vertical, diagonal, and irregular connected chains whose pairwise links are within mergeDistance but whose total 2D extent exceeds the allowed diameter. | UNKNOWN, empty slotBounds | Transitive connectivity must not turn a long connected chain into one valid tray object. |
| G7 | Legitimate object grouping | Duplicate hypotheses around each of three real slot centers with bounded X/Y spread and three clearly separated objects. | VALID, exactly indices {0,1,2} | Multiple hypotheses for one physical object may merge when component extent remains inside the radius-aware envelope. |
| G8 | UNKNOWN / candidate cap | Ambiguous counts, missing slots, contradictory surface bounds, and explicit candidateLimitReached overflow. Test below-cap ambiguity separately from cap/overflow. | UNKNOWN, empty slotBounds | Fail-closed behavior must be independent of whether ambiguity comes from geometry or incomplete candidate extraction. |

## Candidate-limit protocol

1. Below cap: candidateLimitReached=false and candidate count < 2,048. Assert normal geometry can still be VALID and ambiguous geometry is UNKNOWN.
2. At cap: use the extractor's actual flag semantics; do not infer the flag solely from list size. Record whether exactly 2,048 means truncation.
3. Overflow: candidateLimitReached=true. Assert UNKNOWN and empty slotBounds even if the retained subset resembles a valid three-slot scene.
4. Never describe a capped fixture as a normal below-limit case.

## Gameplay and temporal holdout

Retain the existing gameplay-16/24/32 fixtures, result-40 and selection-2 negative fixtures, and temporal aggregation regression unchanged. Report single-frame diagnostics separately from temporal aggregation. No new fixture may weaken these assertions.

## Execution status

This document defines the required scenarios and expected outcomes. It is not evidence that all eight categories have executable tests or have passed. The Kotlin test implementation and CI artifact audit must record actual executed test names and counts before this matrix can be marked complete.
