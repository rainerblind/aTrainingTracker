# Sprint Review & Retrospective — Schicht 2026-11-26_02_Spät (ATT-9746)

**Sprint**: `2026-11-26_02_Spät` (Jira ID `484`) | **Window**: `2026-11-26 15:00–22:00 CET`  
**Process Version**: `aaa-v2` (`aspice_governance.md` `v1.0.23`) | **Concurrency**: PO-directed 3 Parallel Lanes  
**Integration Branch**: `sprint/2026-11-26_02_Spät` (`5dd5d352` pre-Ceremony-2) | **Base**: `develop` (`d956c9ee`)  
**Ceremony 2 Review Record**: [`docs/engineering/reviews/sprint_2026-11-26_02_spät.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/reviews/sprint_2026-11-26_02_spät.md) (`SKIPPED` — autonomous 3-Schicht cadence per `Rule 2.2` / `ATT-8030` / `ATT-9545`; async PO review via `Bereit für PO Abnahme` ID `453`)

---

## 1. Delivered Scope, Velocity & Hot WIP Carryover (`REQ-PRO-029`)

| Metric | Planned / Active | Completed (`Final Review (Human)`) | Carried WIP (`feature/*`) | Returned (`447`) |
| :--- | :---: | :---: | :---: | :---: |
| **Regular Work Tickets** | 11 | **9** (`81.8%`) | 2 (`ATT-9751`, `ATT-9752`) | 3 (`ATT-9750`, `ATT-9749`, `ATT-9748`) |
| **Story Points (SP)** | 22.0 SP | **17.0 SP** (`77.3%`) | 5.0 SP (`2 + 3 SP`) | 4.0 SP |

### Merged Tickets (`9 / 11` active = `17.0 SP`, archived to `Bereit für PO Abnahme` ID `453` with `sprint-2026-11-26_02_Spät`)
1. **`ATT-9743`** (`1 SP`, `tier-c -> tier-b`, `ATT-5909`, `995befbb`): Hardened `Rule 8.5` (`v1.0.23`), `docs/design_guidelines.md`, Stage 5/6 skills, and `REQ-PRO-135` for stress locales (`de`/`pl`) and scrolled below-the-fold checks.
2. **`ATT-9721`** (`3 SP`, `tier-b`, `ATT-5910`, `bac1405e`): Carryover WIP from Sprint `483` — Fitness & Physiologie interactive MMP curve card with time-window comparison, CP/W' overlay & tap-to-workout PR attribution.
3. **`ATT-9741`** (`1 SP`, `tier-c`, `ATT-3539`, `c45eff25`): Replaced `MorningHrvCheckScreen` fixed `Row` with `FlowRow` fixing German `"Ruheta / g"` mid-word wrapping.
4. **`ATT-9739`** (`2 SP`, `tier-a`, `ATT-3539`, `d39232d9`): Restarted Polar Verity Sense resting PPI stream after `recoverHrStream()` via `YieldAwareDelayedRestart` (`102/102` tests).
5. **`ATT-9734`** (`2 SP`, `tier-a`, `ATT-235`, `bb877ed1`): Investigated `2026-11-25_204623.heap.csv` (`70.3%` Java / `236.4 MB` native); isolated live map camera recompositions, added non-blocking `onTrimMemory` cache trimming, and hardened sawtooth `DebugHeapWatchdog` (`REQ-STB-027`).
6. **`ATT-9737`** (`2 SP`, `tier-b`, `ATT-5909`, `45eef94d`): Added Android 13+ per-app language setting (`res/xml/locales_config.xml`, `android:localeConfig`, Settings entry, 9-locale parity).
7. **`ATT-9738`** (`2 SP`, `tier-b`, `ATT-3539`, `5dc1dc99`): Added 3-state live HR vs RR/PPI readiness & mid-measurement dropout guidance in `MorningHrvCheckScreen` + WCAG AAA contrast (`LightWarningAction`) + preview extraction (`1,463/1,500` LoC), completing Epic `ATT-3539` (`3/3`).
8. **`ATT-9753`** (`2 SP`, `tier-a`, `ATT-166`, `92f6c69e`): Gated automatic KnownLocation barometric calibration on `<= 30 m` proximity, `<= 15 m` GNSS accuracy, and stale-DEM/drift-envelope guards (`REQ-FIL-051`).
9. **`ATT-9742`** (`2 SP`, `tier-b`, `ATT-5909`, `5dd5d352`): Added static chip-`Row` wrapping contract audit (`ChipRowWrappingAuditContractTest`), fixed 5 production `Row -> FlowRow` violations, and added reusable Robolectric `de`/`pl`/`es`/`fr` `360.dp`/`1.3f` overflow helper (`REQ-LOC-004`), completing Epic `ATT-5909` (`3/3`).

### Preserved Hot WIP Carryovers (`5.0 SP` intact for `2026-11-26_03_Nacht`)
* **`ATT-9751`** (`2 SP`, `tier-a`, `Test`, `feature/ATT-9751` @ `e71103f7`): Gate 3 (`ATT-9769`) PASSED; Stage 4 `detectGlanceShift` hardening & tests written and cleanly committed prior to `kill_all`.
* **`ATT-9752`** (`3 SP`, `tier-a`, `Test`, `feature/ATT-9752` @ `cce445fe`): Gate 3 (`ATT-9768`) PASSED; Stage 4 `PolarRawTelemetryRecorder` Schema v2 multi-device isolation & tests written across 20 files and cleanly committed prior to `kill_all`.

---

## 2. Quantitative Sprint Scorecard (`PA 4.1` & `PA 4.2` — `REQ-PRO-038`, `REQ-PRO-060`)

* **Process Stability (`14`-Sprint SPC Window)**: **In Statistical Control** — all metrics (`OVERALL_FTPR` `66.18 ± 2σ [24.17, 100.0]`, `COMPLETED_TICKETS` `9.93 [3.44, 16.42]`, `COMPLETED_SP` `22.79 [9.15, 36.42]`) within control bounds. Zero PA 4.2 Special Cause alerts.
* **Gate 3 FTPR (`tier-a` Pre-Coding Plan Reviews)**: **`40.0%` (`2/5` Pass-1)** — `ATT-9768` (`ATT-9752`) and `ATT-9769` (`ATT-9751`) passed on Pass 1; `ATT-9747`, `ATT-9763`, and `ATT-9766` delivered massive pre-coding catches (Mapsforge `clearResourceMemoryCache()` recycled-bitmap corruption, `PolarOnlineStreamingBridge` `1,500`-LoC cap & Dekker yield race, and cold/indoor barometer bricking + stale async DEM race).
* **Stage 6 Cold Review FTPR (`Gate 6`)**: **`55.6%` (`5/9` Pass-1)** — `ATT-9741`, `ATT-9739`, `ATT-9737`, `ATT-9753`, `ATT-9742` passed Pass-1; 4 adversarial bounces healed real defects (`ATT-9743` `REQ-PRO-135` archaeology escalation, `ATT-9721` missing JUnit XML bundle, `ATT-9734` main-thread `onTrimMemory` ANR lock contention, `ATT-9738` cross-thread `rrStalenessJob` race & Light-mode WCAG contrast). *(All 3 `tier-a` Stage 6 reviews ran on sanctioned truthful `google/gemini-4-neon-high` fallback due to `claude-sonnet-5-5-high` `0%` weekly quota until `2026-11-28T08:17:14Z`.)*
* **SUP.9 Bug Metrics**: `6` in-sprint bugs (`4` in `Final Review (Human)` = `66.7%`, `2` hot WIP `ATT-9751`/`ATT-9752`, `0` critical, `0` aging `>7d`).
* **Static Analysis Baseline Ratchet (`SWE.4`)**: Detekt `9509 / 9516` (`Δ 0`), Android Lint `216 / 216` (`Δ 0`).
* **Lean Tier-2 Integration Gate & Physical Deploy (`REQ-TST-004`, `Rule 7.6`)**:
  * **2-Batch + Confirmation Unit/Contract Suite (`--verify-warm --max-workers=2 --no-kover`)**: **`4,227 / 4,227` PASS (`100.0%`, `0` failures, `0` errors, `0` skipped) across `640` XML suites** (`:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses` PASS; Batch 1 shared-worker `RadarBrakeLightConcurrencyStressTest` & `WorkoutDeletionCascadeIntegrationTest` confirmed 100% PASS in Batch 2; zero CodeCache stalls).
  * **Governance & Safety**: `verify_requirement_governance.py` `21/21` PASS, `verify_skills.py` `12/12` PASS, `4/4` safety/secrets linters PASS, Python `tools/test_*.py` `621/622` PASS (sole failure pre-existing Sprint `476` `ATT-9607` `REQ-DAT-049`).
  * **Physical `Pixel 10` (`66020DLCR002FL`)**: Commit-stamped APK **`5.0.0-dev-5dd5d352`** deployed cleanly (`-PstampGitHash=true`); `Rule 7.6` debug heap hygiene verified clean (`0` HPROF dumps; `6` healthy `.heap.csv` logs `16.5%–61.6%` max Java heap reviewed & pruned).
* **Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**: Spot-checked Gate 3 (`ATT-9747`, `ATT-9763`, `ATT-9766`, `ATT-9768`, `ATT-9769`) and Stage 6 (`ATT-9734`, `ATT-9738`, `ATT-9739`, `ATT-9753`, `ATT-9742`) verdicts against committed diffs; 100% of verdicts matched authentic codebase/bytecode/emulator evidence with zero false-pass rubber-stamping.

---

## 3. Retrospective Insights & Tooling Proposals (Rolled Up to `ATT-8223`)

1. **Host `~/.gradle/gradle.properties` `-Xmx2048m` Still Wedging Builds (`ATT-9728` Urgent)**:
   * At `17:22 CET`, `ATT-9737`'s Kotlin compile spawned a `-Xmx2048m` `KotlinCompileDaemon` that GC-thrashed at `538%` CPU for 32 minutes while holding `/tmp/att_build_merge.lock`, timing out `ATT-9741` Stage 6. Passing `-Pkotlin.daemon.jvmargs=-Xmx3072m` manually avoided repeats. **Proposal**: Prioritize `ATT-9728` (sitting at top of `447`) in `2026-11-26_03_Nacht` to permanently raise host `~/.gradle/gradle.properties` to `3072m` and exclude per-Schicht `Review & Retro` tickets from `archive-po-acceptance` (`453`).
2. **`verify_ticket_evidence_bundle` Schema Mismatch vs `auto_gate.py`**:
   * `ATT-9739` Stage 6 surfaced a subtle schema mismatch where `verify_requirement_governance.py:verify_ticket_evidence_bundle` expects flat string hash values while `auto_gate.py --write-bundle` writes `{"sha256", "size_bytes"}` objects. **Proposal**: Align `verify_ticket_evidence_bundle` to accept both schemas under a tracked `ATT-232` tooling ticket.
3. **`export-test-evidence` Default Sprint Target Bug**:
   * Running `export-test-evidence --no-kover` without `--sprint <NAME>` defaulted to `sprint_2026-46.8` instead of the active sprint `2026-11-26_02_Spät` (requiring `--sprint 2026-11-26_02_Spät` explicitly). **Proposal**: Fix `export_test_evidence()` to default to `resolve_active_sprint()` when `--sprint` is omitted.
4. **Preserve Subagent Stage 4 WIP Before `kill_all` at `Schichtwechsel`**:
   * Snapshotting uncommitted edits on `feature/ATT-9751` (`e71103f7`) and `feature/ATT-9752` (`cce445fe`) prior to `manage_subagents(Action='kill_all')` saved `~1,710` lines of tested Stage 4 code & tests from worktree deletion. **Proposal**: Codify pre-`kill_all` WIP commit preservation in `schicht-orchestrator/SKILL.md`.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, ASPICE `SUP.1`)

* **Sprint `484` QA Process-Compliance Audit** ([`docs/engineering/qa_audits/sprint_2026-11-26_02_spät.md`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/qa_audits/sprint_2026-11-26_02_spät.md), Auditor: `agent2`, seed `37501`):
  * **Sample**: `2 / 9` tickets (`ATT-9742`, `ATT-9734` — `>= 10%` dynamic threshold).
  * **Overall Verdict**: **`COMPLIANT` (`2 / 2` COMPLIANT, `0` findings, `0` corrective action tickets spawned)** — **3rd consecutive 100% compliant Schicht** since `ATT-9723`!
* **Open QA Escalations**: None (`0` unresolved QA corrective action tickets `> 2` sprints; no multi-sprint PO escalation alert triggered).
* **Risk Register Review (`REQ-STP-010.2`, `MAN.5 BP6`)**: Reviewed `RISK-001`..`RISK-012` in `docs/management/risk_register.md` (`v1.2.53`, `Status: Reviewed`): `ATT-9739`/`ATT-9753` mitigate `RISK-004` BLE & sensor calibration risks; `ATT-9734` mitigates OOM/native heap spikes; `RISK-011` (`claude-sonnet-5-5-high` `0%` quota until `2026-11-28T08:17:14Z`) cleanly tracked with truthful Gemini 4 Neon High fallback; all high-exposure risks linked to active mitigation tickets.
