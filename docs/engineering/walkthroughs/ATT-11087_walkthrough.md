# Stage 5 Walkthrough & Verification Report: ATT-11087 — Defer `OfflineTelemetryCorpusSlowReplayTest` to Daily Tier-2/Weekly & Cap Transitive UI Robolectric Fan-Out on Non-UI Diffs

**Ticket**: [ATT-11087](https://rainerblind.atlassian.net/browse/ATT-11087) (`3 SP`, `Verbesserung`, `tier-a`) | **Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 2.5) | **Target Release**: `V5.0.1`  
**Branch**: `feature/ATT-11087` (off `sprint/2026-12-31_02_Spät`) | **Gate 3**: `ATT-11090` (`PASS`)  
**Requirements / Tests**: `REQ-PRO-194` (`.1`–`.4`) / `TST-PRO-194` (`.1`–`.4`) `[Verified]` | **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-11087/`  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-31

---

## 1. Summary of Implemented Changes
1. **Per-Ticket Slow-Corpus Replay Deferral & `--include-slow-corpus` (`tools/auto_gate.py`, `REQ-PRO-194.1`)**:
   * Split `ODOMETRY_REPLAY_SUITES` (default fast `OfflineTelemetryReplayHarnessTest`) from `ODOMETRY_SLOW_CORPUS_SUITES` (`OfflineTelemetryCorpusSlowReplayTest`), preserving `ISOLATED_HEAVY_SUITES` batch isolation and the `2400s` timeout floor (`REQ-PRO-193.2`).
   * Added explicit `not include_slow_corpus` deferral across all 5 `select_dependent_tests()` buckets (neutralizing direct-import re-selection from `OfflineTelemetryCorpusSlowReplayTest.kt:21-32`) while still executing `OfflineTelemetryCorpusSlowReplayTest` unconditionally on direct edits to `OfflineTelemetryCorpusSlowReplayTest.kt` or `--include-slow-corpus`.
2. **Automatic Daily Tier-2 Slow-Corpus Trigger (`tools/baseline_manager.py`, Ceremony 2 Skills, `REQ-PRO-194.2`)**:
   * Added DRY `_load_sibling_tool_module()` / `_load_sibling_auto_gate()` in `tools/baseline_manager.py` to reuse `_ODOMETRY_REPLAY_PATH_RE` and `ODOMETRY_SLOW_CORPUS_SUITES` from `tools/auto_gate.py`, exposing `cumulative_odometry_replay_files`, `run_slow_corpus_replay`, and `daily_extra_android_suites` in `determine_tier2_gate_mode()` and `check-tier2-mode`.
   * Updated `.agents/skills/{sprint-planner,schicht-orchestrator,stage5-verification}/SKILL.md` to direct running `daily_extra_android_suites` (`OfflineTelemetryCorpusSlowReplayTest`) in a separate isolated `--cmd-timeout 2400` (`>= 2400s`) Gradle invocation whenever `run_slow_corpus_replay=true`.
3. **Pure Non-UI Transitive `ui/**` Robolectric Fan-Out Cap & Compile Parity (`tools/auto_gate.py`, `REQ-PRO-194.3`, `REQ-PRO-194.4`)**:
   * Added `has_ui_prod_or_test_changes()` (keeping `is_ui_touching()` unchanged for screenshot gating) covering `/ui/`, `UI_PATH_HINTS`, `activities/`, `fragments/`, `views/`, `dialogs/`, `banalservice/helpers/UIHelper.java`, all `app/src/(main|play|opensource)/res/**` subdirectories, and `/{ui,activities,fragments,dialogs,views}/` test directories.
   * Added `_is_ui_robolectric_test_suite()` to defer `@RunWith(...RobolectricTestRunner...)` `ui/**` suites out of `transitive_only_tests` and `tier2_infra_escalation` on pure non-UI diffs before applying `MAX_ANDROID_SUITES_PER_TICKET` (opt-in `--full-transitive-ui`), while retaining Tier 0, Tier 1, direct cross-pkg callers, non-UI dependents, and pure-JVM `ui/**` tests.
   * Added pre-early-return `require_unit_test_compile_parity` fallback (`./gradlew :app:compilePlayDebugUnitTestKotlin`) in `run_android_tests()` whenever deferred suites leave zero Play unit-test batches to execute, plus bundle & gate report deferral telemetry.

---

## 2. Verification Results & Traceability (`TST-PRO-194.1`–`.4`)
* **Targeted Python Suites (`Rule 8.10.3` offline behavioral smoke tests, zero live-markdown assertions)**:
  * `tools/test_auto_gate.py`: **`96/96` PASS** (incl. updated `test_att10797_corpus_slow_suite_selection_and_batch_isolation` and `TestATT11087SlowCorpusAndTransitiveUiCap` `@tst("TST-PRO-194.1")`, `.3`, `.4`).
  * `tools/test_baseline_manager.py`: **`54/54` PASS** (incl. `TestATT11087DailyTier2SlowCorpusTrigger` `@tst("TST-PRO-194.2")`).
  * Combined targeted Python verification: **`150/150` PASS** (`0` failures, `0` errors, `0` skipped).
* **Skills & Emulator Policy**:
  * `python3 tools/verify_skills.py`: **`13/13` PASS**.
  * `python3 device_testing/agent_emulator.py check-install-required --base sprint/2026-12-31_02_Spät --head HEAD`: `INSTALL_REQUIRED=false` (non-UI/non-runtime Python & skill diff; APK deployment skipped cleanly per `stage5-verification`).
* **Automated Quality Gate & Governance**:
  * `python3 tools/verify_requirement_governance.py --sync-indexes`: **PASS** (`100%` master index parity).
  * `python3 tools/auto_gate.py --ticket ATT-11087 --tier tier-a --base-ref sprint/2026-12-31_02_Spät --write-bundle`: **PASS** (`530/530` dependent Python tests across `6` suites PASS, `12/12` gate checks PASS; SHA-256 bundle emitted to `docs/engineering/test_evidence/tickets/ATT-11087/`).

---

## 3. Target LoC Budgets & `Rule 8.10` Compliance
| File | Base LoC | Final LoC | Delta | Stage 3 Budget | Verdict |
| :--- | ---: | ---: | ---: | ---: | :---: |
| `tools/auto_gate.py` | 6,391 | 6,501 | `+110` | `<= +120` | PASS |
| `tools/baseline_manager.py` | 4,452 | 4,467 | `+15` | `<= +40` | PASS |
| `tools/test_auto_gate.py` | 6,469 | 6,610 | `+141` | `<= +150` | PASS |
| `tools/test_baseline_manager.py` | 3,402 | 3,462 | `+60` | `<= +60` | PASS |
| `.agents/skills/{sprint-planner,schicht-orchestrator,stage5-verification}/SKILL.md` | — | — | `+0` net | `<= +6` each | PASS |

* **Hard Invariants Verified**: **`0` new `tools/*.py` scripts**, **`0` `app/src/**` edits**, **`0` `values*/strings*.xml` edits**, **`.agents/rules/aspice_governance.md` untouched (`15,110 B <= 15,360 B`)**, **`feature/ATT-11087` preserved intact** for Stage 6 Cold Review.
