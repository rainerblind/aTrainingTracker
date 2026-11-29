# Sprint Review & Retrospective: Schicht 2026-11-29_02_Spät (`ATT-9919`)

**Document ID**: `DOC-RETRO-2026-11-29-02`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Sprint**: `2026-11-29_02_Spät` (Jira ID `493`, `15:00–22:00 CET`) | **Target Release**: `V5.0.0` | **Process Version**: `aaa-v2` (`v1.0.24`)  

---

## 1. Delivered Scope & Velocity Summary (`REQ-PRO-029`)

| Metric | Planned (Initial Pack + WIP) | Active Committed (Post-Return) | Completed (`Final Review (Human)`) | Carryover WIP | Returned Untouched (`447`) |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **Work Tickets** | 11 | 8 | **5** (`62.5%` active) | 3 (`ATT-9837`, `ATT-9860`, `ATT-9893`) | 3 (`ATT-9861`, `ATT-9904`, `ATT-9895`) |
| **Story Points (SP)** | 39.0 SP | 26.0 SP | **15.0 SP** (`57.7%` active) | 11.0 SP | 13.0 SP |

### Delivered & Stage-6-Verified Tickets (Archived post-close to `Bereit für PO Abnahme` ID `453`)
1. **`ATT-9854`** (`1 SP`, `tier-a`, `ATT-166`, `e1641c0c`): Prevent unanchored raw ISA altitude publication on row 0 in `AltitudeAndSlopeDevice_ATTFused` after indoor pre-start wait — **Anthropic Claude Sonnet 5.5 High** Stage 6 1st-pass `PASS`.
2. **`ATT-9836`** (`5 SP`, `tier-b`, `ATT-5908`, `f5ec61d3`): Alert user with notification (`CATEGORY_REMINDER` silent), 300 ms chime->TTS prompt, and cockpit banner when car driving is detected — Cold Neon Stage 6 Pass 2 `PASS` (healed Bounce 1 + deduplicated `loadInitialConfig()`).
3. **`ATT-9903`** (`2 SP`, `tier-a`, `ATT-235`, `80d9c316`): Eliminate Google Maps SDK `ContextImpl.mSync` `getExternalFilesDirs` ANR via off-main-thread storage pre-warm & reactive 3-state `MapsReadinessState` gate across all 7 `GoogleMap` hosts — **Anthropic Claude Sonnet 5.5 High** Stage 6 1st-pass `PASS`.
4. **`ATT-9859`** (`5 SP`, `tier-a`, `ATT-166`, `ada2b62e`): Extract modular horizontal/vertical/cadence/DEM fusion controllers & unified 3D `AttFusedDevice` (`SpeedAndLocationDevice_ATTFused` `1,498 -> 402` LoC; `AltitudeAndSlopeDevice_ATTFused` `616 -> 253` LoC; `0` Detekt findings across all 14 `.kt` files) — **Anthropic Claude Sonnet 5.5 High** Stage 6 Pass 2 `PASS` (Bounce 1 caught GNSS-off vertical starvation + post-shutdown DEM executor leak).
5. **`ATT-9907`** (`2 SP`, `tier-b`, `ATT-235`, `35596259`): Preserve Map tab camera position across `CleanupMapView` teardown (Frame-0 native `GoogleMapOptions` seeding + instant Follow-Me snap, pixel-identical tab switch verified live on `emulator-5554`) — Cold Neon Stage 6 1st-pass `PASS`.

### Clean Carryover WIP Branches (Preserved for `2026-11-29_03_Nacht`)
* **`ATT-9837`** (`3 SP`, `tier-a`, `Test`, `feature/ATT-9837` @ `3caf4064`): Claude Bounce 1/5 heal (preserve/recompute non-recomputed radar/W'bal/pedal extrema, `stoppingGeneration`, live Stop & Trim) cleanly committed & rebased onto sprint HEAD; ready for targeted re-verify + `auto_gate.py` + Claude Stage 6 Pass 2.
* **`ATT-9860`** (`5 SP`, `tier-a`, `Implementation`, `feature/ATT-9860` @ `1986240e`): Gate 3 (`ATT-9930`) `PASS` on Rev 2 cleanly committed; ready immediately for Stage 4 implementation.
* **`ATT-9893`** (`3 SP`, `tier-a`, `Implementation Plan`, `feature/ATT-9893` @ `a3d6d585`): Stages 1–3 complete & Gate 3 subtask `ATT-9932` submitted (isolated the `20.06 s` cold-start Frame-1 `BikeBellAudioSynthesizer` freeze on API 36!).

---

## 2. Quantitative Sprint Scorecard (`PA 4.1 & PA 4.2`) & Tier-2 Verification

* **Process Stability (`23`-Sprint SPC Window)**: **In Statistical Control** across all SPC metrics (`OVERALL_FTPR` `Insufficient Sample (n=5)`, `END_TO_END_FTPR = 36.4%` inside `[28.06%, 80.74%]`, `COMPLETED_TICKETS = 5` inside `[3.21, 16.01]`, `COMPLETED_SP = 15.0` inside `[5.72, 37.41]`).
* **Quality Gates**: Gate 3 FTPR **`20.0%`** (`1/5` — 4 high-value pre-coding catches on `ATT-9903`, `ATT-9859`, `ATT-9837`, `ATT-9860`); Stage 6 FTPR **`50.0%`** (`3/6` — **Anthropic Claude Sonnet 5.5 High** audited all 4 `tier-a` tickets with `independent=true`, catching genuine bugs on `ATT-9859` & `ATT-9837` while passing `ATT-9854` & `ATT-9903` on 1st pass).
* **SUP.9 Defect Metrics**: `4` Bugs in sprint (`3` awaiting human acceptance, `1` open carryover `ATT-9893`, `75.0%` resolution rate, `0` `>7d` aging bugs).
* **Static Analysis Baselines (`SWE.4`)**: Detekt `9153/9153`, Android Lint `216/216` (`0` Recycle), Legacy Java PMD `62/62`.
* **Lean Tier-2 Integration Gate (`35596259`, 2 batches `--max-workers=2 --no-kover`)**:
  * **Android Unit/Contract/Integration/Localization Tests**: **`3,515 / 3,515` PASS (`100.0%`, `0` failures, `0` errors, `0` skipped)** across **`501` combined JUnit XML suites** (`Batch 1 + Batch 2` XMLs preserved cleanly).
  * **Builds & Checks**: `:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses`, `:app:pmdMain` PASS; `verify_requirement_governance.py` `21/21` PASS; `verify_skills.py` `12/12` PASS; `check_secrets_hygiene.py` (`19,268` files) PASS; `3/3` safety linters & Python `tools/test_*.py` `100%` PASS; `ANT-Android-SDKs` `160000` verified.
  * **Physical Device Deploy & Heap Hygiene (`Rule 7.6`, `REQ-STB-022.4`)**: Commit-stamped **`5.0.0-dev-35596259`** deployed cleanly onto physical **`Pixel 10` (`66020DLCR002FL`)** (`57s`). Inspected `files/debug_heap/2026-11-29_092819.heap.csv` (`1,130 s`, 6 sensors): `0` `.hprof` dumps, Java heap healthy **`6.8%–13.3%`** (`34.92–68.14 MB / 512 MB`), native flat `48.87–52.31 MB` -> pruned healthy CSV cleanly.
* **Gate Verdict Spot-Check Audit (`REQ-PRO-092.6`)**: Spot-checked Gate 3 (`ATT-9920`, `ATT-9921`, `ATT-9923`, `ATT-9930`) and Stage 6 (`ATT-9854`, `ATT-9836`, `ATT-9903`, `ATT-9859`, `ATT-9907`) verdicts against commit diffs — `100%` grounded in concrete file:line evidence, zero false passes, zero rubber-stamping.

---

## 3. Retrospective Insights & Proposals for Weekly PO Review (`Rule 2.7`)

1. **Second-Vendor Claude + Independent Gate 3 Synergy**: Having independent `agent2` Gate 3 catch 18 concrete pre-coding flaws across 4 `tier-a` tickets (`ATT-9903`, `ATT-9859`, `ATT-9837`, `ATT-9860`) enabled 1st-pass Claude `PASS` on `ATT-9854` and `ATT-9903`, while **Anthropic Claude Sonnet 5.5 High** still caught 3 subtle cross-cutting bugs missed by Gemini on `ATT-9859` (GNSS-off vertical starvation, post-shutdown DEM resolver leak) and `ATT-9837` (crop wiping non-recomputed radar/W'bal/pedal extrema).
2. **Proposal — Auto-Resolve Living-Doc Version/Append Conflicts in `--merge-ticket`**: Both `ATT-9836` (`req_tracking_cockpit_part3.md`) and `ATT-9903` (`docs/architecture.md`) required manual Coordinator conflict resolution purely on `**Version**: 1.0.x` headers and append-only changelog/REQ rows during `--merge-ticket` despite zero code overlap. Extending `parallel_sprint_lock.py` (under a dedicated PO-approved ticket) to merge monotonic `**Version**` bumps + disjoint changelog rows safely would save ~5–8 minutes per parallel merge.
3. **Proposal — Hunk-Scoped `detekt_diff` in `auto_gate.py`**: `ATT-9836`, `ATT-9903`, and `ATT-9837` all had `0` new Detekt findings on added/modified lines, yet had to run `auto_gate.py` with `--skip-detekt` because file-scoped `detekt_diff` reported 42–185 pre-existing legacy findings in touched monoliths (exceeding Jira's 32,767-char comment limit). Filtering `detekt_diff` strictly to `git diff -U0` added/modified lines + net-new `.kt` files removes the `--skip-detekt` workaround completely.
4. **Proposal — Cap `auto_gate.py` Dependent Test Fan-Out on Core Startup Files**: `ATT-9903` (`TrainingApplication.java`) fanned out to 344 suites (`2,418` tests, ~40m holding `/tmp/att_build_merge.lock`), starving sibling lanes. Adding a reasonable default `--max-dependent-suites` cap (e.g., `60–80` prioritized by direct import/package match, deferring broad fan-out to Tier-2) will materially improve 3-lane throughput.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`)

* **Sprint QA Audit (`docs/engineering/qa_audits/sprint_2026-11-29_02_spät.md`, `agent2`, seed `61181`)**: **`2 / 2 COMPLIANT`** (`ATT-9836` PASS, `ATT-9903` PASS; **`0` non-compliances, `0` corrective-action tickets created** — 11th compliant Schicht out of last 12).
* **Multi-Sprint PO Escalation Check**: `0` open QA corrective-action tickets `> 2` sprints; `ATT-9888` (from `2026-11-28_03_Nacht`) remains queued in `447` for upcoming execution.
* **Risk Register (`docs/management/risk_register.md` `v1.2.71`)**: Reviewed `RISK-001`..`RISK-012` at Ceremony 1 & Ceremony 2 (`ATT-9903` mitigates Google Maps ANR risk; `ATT-9854`/`ATT-9859` harden sensor-fusion modularity & baro anchoring; `ATT-9827` field heap confirmed healthy `6.8%–13.3%` on Pixel 10; `ATT-9893` isolated API 36 `20.06 s` cold-start freeze for `03_Nacht`).
