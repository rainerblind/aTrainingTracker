# Stage 1 Analysis: ATT-10656 - Relax REQ-PRO-129.2 1,500-LoC Monolith Gate & Guard Against Semicolon-Packed Code Golf

**Ticket**: [ATT-10656](https://atrainingtracker.atlassian.net/browse/ATT-10656)  
**Parent Epic**: [ATT-232](https://atrainingtracker.atlassian.net/browse/ATT-232) (*Process*)  
**Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-26_03_Nacht` (Jira Sprint ID `607`)  
**Branch**: `feature/ATT-10656`  
**Author**: AI Agent 1 (`--as agent1`, `gemini-4-neon-high`)  
**Date**: 2026-12-27

---

## 1. Problem Statement & Motivation
The hard `1,500`-LoC monolith wall (`REQ-PRO-129.2`, `ArchitectureConformanceContractTest.MAX_MONOLITH_LOC_THRESHOLD = 1500`, `tools/auto_gate.py:check_loc_budgets`) induced Goodhart's Law compression: 29 production files cluster in `1,401..1,500` LoC, and recent commits pack 2–5 statements per line with `;` or collapse multi-line `try/catch`/`if/else` blocks onto single lines solely to avoid tripping `1,500` LoC. Per PO decision (2026-12-17), `1,501..3,000` LoC should emit a non-blocking `ADVISORY / WARN` requiring architectural cohesion review, `> 3,000` LoC remains a hard failure ceiling (with grandfathered baselines), and a fail-closed anti-semicolon-packing guard prevents future code golf while reformatting the 6 worst existing clusters.

## 2. Root Cause Analysis & Independent Hypothesis Verification
* **Root Cause**: Binary fail/pass at `1,500` LoC (`AuditBaselineRatchet.evaluateMonolithLocBaseline` & `auto_gate.check_loc_budgets`) combined with zero static check against single-line multi-statement semicolon packing incentivized line compression over readability.
* **Independent Peer Review & Verification (live `sprint/2026-12-26_03_Nacht` @ `e651c17f`)**:
  * **Monolith Inventory**: Exactly **3** files exceed `3,000` LoC (`WorkoutRepository.kt` `5,112/5,117`, `TrackerService.java` `3,199/3,220`, `WorkoutSummariesDatabaseManager.java` `3,082/3,148`); the remaining **8** entries in `MAX_MONOLITH_FILE_LOC_BASELINE` sit in `1,614..2,597` LoC (moving cleanly into the advisory band). `29` files sit in `1,401..1,500` LoC (`BANALServiceRepository.kt` `1,499`, `BANALService.java` `1,499`, `PolarOnlineStreamingBridge.kt` `1,454`, `MyBTLEDevice.java` `1,438`).
  * **Target Semicolon-Packed Clusters (verified exact counts via lexical scan)**:
    * `PolarOnlineStreamingBridge.kt` (`1,454` LoC): `92` packed lines (`LargeClass` & `shutDown` already in `app/detekt-baseline.xml`; post-reformat `~1,580` LoC -> advisory band).
    * `AttFusedHorizontalController.kt` (`1,084` LoC): `69` packed lines (incl. 4 `; private set` lines; `@Suppress("LargeClass")` already present; `processLocation` stays `<= 60` code lines).
    * `AdvancedTuningScreen.kt` (`914` LoC): `60` packed lines (incl. 5-var L165; `AdvancedTuningScreen` & `onSaveSettings` carry `@Suppress("LongMethod")`; local `applyConfig` (`46` lines, `20` packed) would exceed Detekt `LongMethod=60` if expanded verbatim -> split into two tiny local helpers to preserve `0` Detekt issues).
    * `TrackerService.java` (`3,199` LoC, baseline `3,220` = only `21` lines headroom): `37` packed lines (`14` multi-statement lines adding `~38` lines alone + `23` single-line `try/catch`/`if/else` lines adding `~92` lines -> `~3,330` LoC). **Critical Finding**: Because Non-Goal #1 prohibits architectural extraction from `TrackerService.java` while AC4 mandates unpacking its semicolon-packed lines, a one-time zero-behavior de-golf baseline recalibration of `TrackerService.java` in `MAX_MONOLITH_FILE_LOC_BASELINE` (from `3,220` to its exact post-reformat LoC) is mathematically required and strictly preserves non-growth thereafter.
    * `MyBTLEDevice.java` (`1,438` LoC): `16` packed lines (`~1,485` LoC post-reformat, Java).
    * `BANALServiceRepository.kt` (`1,499` LoC): `15` packed lines (`LargeClass` in Detekt baseline; `~1,522` LoC -> advisory band).
  * **Full-Codebase Blind Spot Caught**: `2,172` legacy semicolon-packed lines exist across untouched production files (`SmartphoneGroundContactBalanceEstimator.kt` 126, `PocketWalkingPdrEstimator.kt` 126, etc.). Therefore `tools/auto_gate.py` MUST scope violations to **diff-added/modified lines** (and full file for net-new files or non-git unit tests) while scanning the full file lexically for multi-line comments/strings/`for`/`try` accuracy, preventing unrelated legacy breakage on future 1-line edits.

## 3. User Scope Grounding (ATT-1250)
* **In-Scope Goals**: (1) Update `REQ-PRO-129.2` + add `REQ-PRO-129.5` and `TST-PRO-129` living docs; (2) Relax `1,501..3,000` LoC to non-blocking `ADVISORY / WARN` and enforce `> 3,000` LoC hard ceiling + 3 grandfathered baselines in `ArchitectureConformanceContractTest.kt`, `AuditBaselineRatchet.kt`, and `tools/auto_gate.py`; (3) Add fail-closed lexical anti-semicolon-packing check in `tools/auto_gate.py` and `ArchitectureConformanceContractTest.kt` + unit tests (`tools/test_auto_gate.py`); (4) Reformat the 6 target files cleanly with zero behavioral change and `0` new Detekt issues.
* **Out-of-Scope Non-Goals**: No architectural refactoring of `> 3,000`-LoC monoliths (`ATT-10157`); no new standalone Python scripts in `tools/`; no bulk reformatting of untouched legacy files outside the 6 named targets.

### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-PRO-129.2` in `docs/requirements/req_process_stability_part2.md` (`ArchitectureConformanceContractTest.kt`, `AuditBaselineRatchet.kt`, `tools/auto_gate.py`).
* **Historical Origin & Commit Trace**: Introduced in `ATT-8203` (2026-11-18, `REQ-PRO-129.2`) to stop unbounded God-class growth (`16` files `> 1,500` LoC); refined to one-directional downward ratcheting in `ATT-10515` (`AuditBaselineRatchet.kt`, 2026-12-13).
* **Root Reason for Existing Formulation**: Prevent new 3,000–5,000 LoC monoliths like `WorkoutRepository.kt` (`5,117` LoC) by placing a hard cap at `1,500` LoC.
* **Preservation of Core Invariants**: Retains a hard ceiling at `3,000` LoC with one-directional non-growth enforcement on the 3 grandfathered `> 3,000` LoC monoliths, preserves `WorkoutRepository` SWE.3 parity (`DetailedDesignParityContractTest`), keeps `1,501..3,000` LoC visibly flagged via `ADVISORY / WARN`, and adds a fail-closed semicolon-packing guard to eliminate Goodhart code-golf compression.

## 5. Change-Request Impact Analysis (SUP.10)
* **Affected Requirements**: `REQ-PRO-129` (`REQ-PRO-129.2` amended, `REQ-PRO-129.5` added); `SYS.2`/`SYS.3`: `N/A` (build/process governance and pure syntactic formatting; zero hardware/RF/HAL/cloud interface changes).
* **Affected Architecture Elements**: `ArchitectureConformanceContractTest.kt`, `AuditBaselineRatchet.kt`, `tools/auto_gate.py`, `tools/test_auto_gate.py`, and pure formatting in `AdvancedTuningScreen.kt`, `PolarOnlineStreamingBridge.kt`, `MyBTLEDevice.java`, `BANALServiceRepository.kt`, `AttFusedHorizontalController.kt`, `TrackerService.java`.
* **Verification Impact & Test Surface**: `TST-PRO-129.2`, `TST-PRO-129.5`, `ArchitectureConformanceContractTest`, `tools/test_auto_gate.py`, `:app:detekt`, and Tier-1 unit tests for all 6 reformatted packages (`tuning`, `polar`, `bluetooth_le`, `repositories`, `devices`, `tracker`).
* **Risk Assessment & Invariants**: `HIGH` (`tier-a`: control-plane `tools/auto_gate.py` + BLE/tracker production files). Zero behavioral changes in the 6 formatted files; `DetailedDesignParityContractTest` & `SourceTextReadingAuditContractTest` invariants preserved (`Localization Parity: N/A - 0 string changes`).

## 6. Architectural Strategy & High-Level Solution
1. Introduce `ADVISORY_MONOLITH_LOC_THRESHOLD = 1500` and raise `MAX_MONOLITH_LOC_THRESHOLD = 3000` in `ArchitectureConformanceContractTest.kt` / `AuditBaselineRatchet.kt` / `tools/auto_gate.py`, pruning `MAX_MONOLITH_FILE_LOC_BASELINE` to the 3 `> 3,000`-LoC files (`maxBaselineCount = 3`, recalibrating `TrackerService.java` strictly for de-golfing).
2. Implement identical single-pass lexical state machines in `tools/auto_gate.py` (`check_semicolon_packing`, diff-scoped on modified files / full-file on net-new & offline tests) and `ArchitectureConformanceContractTest.kt` (`findSemicolonPackedLines` + 6-file zero-regression guard) handling `//`, nested/non-nested `/* */`, `"..."`, `'...'`, `"""..."""`, Java `for (...)` & `try (...)` via unified delimiter stack, and Kotlin enum terminators.
3. Reformat the 6 target files cleanly with zero semantic edits and verify full targeted JVM + Python + Detekt pass.

## 7. System Invariants & Risk Assessment
* **Core Invariants**: (1) Zero behavioral change in all 6 reformatted production files; (2) Hard `> 3,000`-LoC failure & Stage 3 plan LoC budget enforcement remain fail-closed; (3) Zero false positives on Java `for`/`try-with-resources`, strings, raw strings, comments, single-line `{ return x; }` getters, or Kotlin enum `;`; (4) `LEGITIMATE_GOVERNANCE_GUARDS` count unchanged; (5) Human Decision Gate preserved.
* **Risk Rating**: **HIGH (`tier-a`)** — Modifies `tools/auto_gate.py` control plane and BLE/Tracker/Fusion production files (`Rule 8.3` / `ATT-10509`); requires Gate 3 independent review prior to Stage 4 edits.
