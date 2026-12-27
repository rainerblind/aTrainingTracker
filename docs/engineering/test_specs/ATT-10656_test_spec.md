# Stage 2: Requirement & Test Specification - ATT-10656: Two-Tier Monolith LoC Gate & Anti-Semicolon-Packing Guard

**Ticket**: [ATT-10656](https://atrainingtracker.atlassian.net/browse/ATT-10656)  
**Parent Epic**: [ATT-232](https://atrainingtracker.atlassian.net/browse/ATT-232) (*Process*)  
**Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-26_03_Nacht` (Jira Sprint ID `607`)  
**Requirement Mapping**: `REQ-PRO-129` (`REQ-PRO-129.2`, `REQ-PRO-129.5`)  
**Test Spec ID**: `TST-PRO-129` (`TST-PRO-129.2`, `TST-PRO-129.5`)  
**Branch**: `feature/ATT-10656`  
**Author**: AI Agent 1 (`--as agent1`, `gemini-4-neon-high`)  
**Date**: 2026-12-27

---

## 1. Requirement Specification (`REQ-PRO-129.2`, `REQ-PRO-129.5`)

### 1.1 Rationale & Attributes
Relax the `1,500`-LoC monolith wall to a non-blocking `1,501..3,000` LoC advisory warning while maintaining a fail-closed `> 3,000` LoC hard ceiling (`<= 3` grandfathered baselines) and adding a fail-closed lexical guard against semicolon-packed code golf plus reformatting the 6 worst existing clusters (`ATT-10656`).
- **Priority**: Medium | **Type**: Non-Functional | **Verification Method**: Unit / Review | **Localization Parity**: `N/A - 0 string changes`

### 1.2 Normative Sub-Requirements (`REQ-PRO-161` Q1–Q5)
1. **`REQ-PRO-129.2` (Two-Tier Monolith LoC Governance)**: `ArchitectureConformanceContractTest.kt` (`AuditBaselineRatchet.kt`) and `tools/auto_gate.py` (`check_loc_budgets`) SHALL emit a non-blocking `ADVISORY / WARN` reminder for production Kotlin/Java files in `1,501..3,000` LoC (requiring cohesion review rationale without failing Gradle or `auto_gate`), fail deterministically on net-new files `> 3,000` LoC or upward growth beyond the `<= 3` grandfathered `> 3,000` LoC baseline entries (`WorkoutRepository.kt`, `TrackerService.java`, `WorkoutSummariesDatabaseManager.java`), and emit `INFO` positive-ratchet suggestions when grandfathered files shrink `<= 3,000` LoC or are removed, preserving `WorkoutRepository` SWE.3 parity.
2. **`REQ-PRO-129.5` (Fail-Closed Anti-Semicolon-Packing Guard & Cleanup)**: `tools/auto_gate.py` (`check_semicolon_packing`, fail-closed working-tree merge-base diff-scoped on existing/renamed files via `git cat-file -e` and full-file on untracked/net-new files or offline fixtures) and `ArchitectureConformanceContractTest.kt` (`findSemicolonPackedLines`) SHALL reject semicolon-packed multi-statement lines in Kotlin/Java production code via a lexical state-machine parser with Kotlin `${...}` string-template nesting stack excluding comments (`//`, `/* */`, Kotlin nested block comments), string/char/raw `"""..."""` literals (including nested quotes/semicolons inside `${...}`), trailing single-statement `;` (including `{ return x; }`), Kotlin enum end-of-line `;`, and Java `for (...; ...; ...)` / `try (...; ...)` headers, while keeping `0` semicolon-packed lines across the 6 reformatted target files.

### 1.3 Acceptance Criteria (Given-When-Then) & Invariants
* **AC1 (Advisory `1,501..3,000` LoC)**: *Given* a production file with `1,501..3,000` LoC, *When* `ArchitectureConformanceContractTest` and `auto_gate.check_loc_budgets` run, *Then* both PASS while emitting `ADVISORY / WARN`.
* **AC2 (Hard `> 3,000` LoC Ceiling)**: *Given* a net-new file `> 3,000` LoC or upward growth on a grandfathered `> 3,000` LoC baseline file, *When* `ArchitectureConformanceContractTest` or `auto_gate.check_loc_budgets` runs, *Then* the check FAILS deterministically.
* **AC3 (Anti-Semicolon-Packing Guard)**: *Given* modified production code with `val a = 1; val b = 2` or collapsed `try/catch` vs valid Java `for (...)`, Java `try (a; b)`, strings, raw strings, comments, `{ return x; }`, or Kotlin enum `;`, *When* `check_semicolon_packing` and `findSemicolonPackedLines` run, *Then* packed statements FAIL cleanly and valid constructs produce `0` false positives.
* **AC4 (6-File Cleanup)**: *Given* the 6 reformatted files (`AdvancedTuningScreen.kt`, `PolarOnlineStreamingBridge.kt`, `MyBTLEDevice.java`, `BANALServiceRepository.kt`, `AttFusedHorizontalController.kt`, `TrackerService.java`), *When* contract, Detekt, and Tier-1 package tests run, *Then* all pass with `0` behavioral regressions and `0` new Detekt issues.
* **Invariants**: Zero behavioral changes in the 6 formatted files; `Stage 3` plan LoC table enforcement unchanged; `LEGITIMATE_GOVERNANCE_GUARDS <= 23` unchanged; `app/source-reading-baseline.txt` (`67 <= 105`) unchanged; `app/detekt-baseline.xml` untouched; `ANT-Android-SDKs` untouched; `0` UI string changes.

### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-PRO-129.2` in `docs/requirements/req_process_stability_part2.md` (`ArchitectureConformanceContractTest.kt`, `AuditBaselineRatchet.kt`, `tools/auto_gate.py`).
* **Historical Origin & Commit Trace**: `ATT-8203` (2026-11-18, `16`-file `> 1,500`-LoC ratchet) and `ATT-10515` (2026-12-13, `AuditBaselineRatchet.kt` one-directional bounds).
* **Root Reason for Existing Formulation**: Stop unbounded 3,000–5,000 LoC monolith growth by capping new files at `1,500` LoC, which without an anti-packing guard induced semicolon-packed code golf.
* **Preservation of Core Invariants**: Keeps fail-closed `> 3,000`-LoC hard ceiling & non-growth on the 3 grandfathered `> 3,000`-LoC monoliths (with one-time zero-behavior de-golf recalibration on `TrackerService.java`), preserves Stage 3 plan LoC budgets and SWE.3 parity, flags `1,501..3,000` via `ADVISORY / WARN`, and fails closed on semicolon packing.

---

## 2. Test Specification (`TST-PRO-129.2`, `TST-PRO-129.5`)
1. **`TST-PRO-129.2` — Two-Tier Monolith LoC Governance (Kotlin + Python)**:
   - `ArchitectureConformanceContractTest` (`@Tst("TST-PRO-129.2")`): scans `app/src/{main,play,opensource}/java/` (with `play/` & `opensource/` prefixes); verifies `1,501..3,000` LoC PASS + `advisoryWarning` populated and printed in `assertOneDirectionalMonolithLocBaseline`; `3,001` net-new FAIL; grandfathered `> 3,000` growth FAIL; shrunk `<= 3,000` PASS + `ratchetInfo`; live `MAX_MONOLITH_FILE_LOC_BASELINE.size <= 3`.
   - `tools/test_auto_gate.py` (`@tst TST-PRO-129.2`): verifies `_load_monolith_loc_config()` parses `ADVISORY=1500`, `MAX=3000`, `len(baseline) == 3` and defaults to `(1500, 3000, {})` when contract file is absent; `check_loc_budgets()` PASS + `ADVISORY / WARN` on `1,800` LoC, FAIL on `3,001` LoC net-new, FAIL on grandfathered growth, FAIL on Stage 3 plan cap overrun.
2. **`TST-PRO-129.5` — Lexical Anti-Semicolon-Packing Guard & 6-File Regression (Kotlin + Python + Detekt)**:
   - `ArchitectureConformanceContractTest` (`@Tst("TST-PRO-129.5")`): unit-tests `findSemicolonPackedLines` on positive cases (`val a = 1; val b = 2`, `a(); b();`, `"${a(); b()}"`, collapsed `try/catch`, `if/else`, `; private set`, lambda `{ a(); b(); }` inside Java `for`) and negative cases (Kotlin `${...}` template nesting `"$tagKey:${parts.joinToString(";")}"` and `"${s.count { it == '"' }}"` + raw-string `${...}`, Java `for`, multi-line `for`, Java `try (a; b)`, `"a; b"`, `"""a; b"""`, `';'`, `//`, nested `/* /* */ */`, `{ return x; }`, Kotlin enum `A, B;\n`); verifies live `0` violations across all 6 reformatted files.
   - `tools/test_auto_gate.py` (`@tst TST-PRO-129.5`): verifies `check_semicolon_packing` parity across all lexical edge cases incl. Kotlin `${...}` template nesting, fail-closed working-tree merge-base git diff-scoping across **staged**, **unstaged**, **untracked net-new** (`git cat-file -e`), and **renamed** (`-M`) files, and `run_gate()` wiring of the `semicolon_packing` check.
   - **Localization**: `N/A - 0 string changes` (`TranslationParityTest` unaffected).
   - **Tier-1 Regression & Static Gate**: `./gradlew :app:testPlayDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.*" --tests "com.atrainingtracker.trainingtracker.ui.settings.tuning.*" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.*" --tests "com.atrainingtracker.trainingtracker.repositories.*" --tests "com.atrainingtracker.banalservice.devices.*" --tests "com.atrainingtracker.trainingtracker.tracker.*"`, `./gradlew :app:detekt`, `python3 -m unittest tools/test_auto_gate.py`, `python3 tools/verify_requirement_governance.py`.

---

## 3. Traceability Matrix

| Test Case | Scope | Target Under Test | Requirement | Status |
| :--- | :--- | :--- | :--- | :--- |
| `TST-PRO-129.2` | Contract / Python Unit | `ArchitectureConformanceContractTest`, `AuditBaselineRatchet`, `auto_gate.check_loc_budgets` | `REQ-PRO-129.2` | Planned |
| `TST-PRO-129.5` | Contract / Python Unit / Regression | `findSemicolonPackedLines`, `auto_gate.check_semicolon_packing`, 6 reformatted files, `:app:detekt` | `REQ-PRO-129.5` | Planned |
