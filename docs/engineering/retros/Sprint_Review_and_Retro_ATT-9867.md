# Sprint Review & Retrospective: Schicht 2026-11-28_02_Spät (ATT-9867)

**Document ID**: `DOC-ENG-RETRO-ATT-9867`  
**Sprint**: `2026-11-28_02_Spät` (Jira ID `490`, `15:00–22:00 CET`)  
**Date**: 2026-11-28  
**Process Version**: `aaa-v2` (`.agents/rules/aspice_governance.md` `v1.0.24`)  
**Sprint Branch Tip (pre-Ceremony 2)**: `sprint/2026-11-28_02_Spät` @ `28eb6347` (branched off `develop` @ `bd4ea5ad`)  
**Physical Device Deploy (`Rule 7.6`)**: `Pixel 10` (`66020DLCR002FL`) unplugged at start and closeout — best-effort deploy & heap hygiene deferred cleanly without blocking rollover.

---

## 1. Delivered Scope, WIP Carryovers & Velocity (`REQ-PRO-029`)

| Metric | Planned / Active | Completed (Merged & Stage 6 PASS) | Hot WIP Carryover | Returned Untouched (`447`) |
| :--- | :---: | :---: | :---: | :---: |
| **Tickets** | 9 active (`+1` untouched) | **6** (`66.7%`) | **3** | **1** (`ATT-9846`) |
| **Story Points** | `19.0 SP` active | **`10.0 SP`** (`52.6%`) | **`9.0 SP`** | `2.0 SP` |

### Completed Tickets (`Final Review (Human)` $\rightarrow$ `Bereit für PO Abnahme` ID `453`, label `sprint-2026-11-28_02_Spät`)
1. **`ATT-9844`** (`3 SP`, `tier-c`, `3c23604a`): Batched `tools/auto_gate.py` test fan-outs (45-suite chunks, stale XML cleanup, freshness guard) & hard-wired `-XX:ReservedCodeCacheSize=256m` in `app/build.gradle`.
2. **`ATT-9848`** (`2 SP`, `tier-c`, `63b61ae2`): Recalibrated PA 4.2 `OVERALL_FTPR` SPC guard (`MIN_SPC_SUBTASK_SAMPLE = 8`, `Insufficient Sample (n=N)`) & excluded unmerged `Final Review (Agent)` WIP from completed velocity.
3. **`ATT-9845`** (`2 SP`, `tier-c`, `16a78df7`): Added diff-scoped Detekt verification (`:app:detekt --continue`) to `tools/auto_gate.py` with zero-`.kt` fast skip.
4. **`ATT-9849`** (`1 SP`, `tier-c`, `ee3fc69c`): Fixed `REQ-DAT-049`, `REQ-MAP-069/070`, and `TST-SET-140` tags, restoring **`678/678` (`100.0%`)** Python governance & tooling test pass rate!
5. **`ATT-9850`** (`1 SP`, `tier-c`, `61e400f4`): Updated `ensure-weekly-reviews` ASPICE audit & sweep templates for Lean AAA v2 (`ATT-9537`), prior-audit deduplication, and zero stale `ATT-8138` references.
6. **`ATT-9847`** (`1 SP`, `tier-c`, `28eb6347`): Redirected `MorningHrvCheckScreenTest` / `MorningHrvOpticalPpiUiTest` PNG outputs to `app/build/outputs/test-screenshots/` via `GoldenScreenshotOutput` (opt-in `-DupdateGoldenScreenshots=true`).

### Preserved Hot WIP Carryovers (Intact `feature/*` Branches for `carryover-wip`)
* **`ATT-9817`** (`3 SP`, `tier-a`, `Test`, `feature/ATT-9817` @ `d5775b35`): Gate 3 `ATT-9832` PASS; Claude Sonnet 5.5 High Bounce 1/5 healed (all 25 `MaxLineLength` wraps + `R1–R3`, `0` new Detekt findings on `main`+`test` diff-hunks); ready for final batched `auto_gate.py --skip-detekt` + Claude Pass 2.
* **`ATT-9827`** (`3 SP`, `tier-a`, `severity-major`, `Test`, `feature/ATT-9827` @ `c57f173d`): Authentic 533 MiB Pixel 10 HPROF forensic RCA (`5` root causes), Gate 3 `ATT-9868` PASS, all 5 fixes (`439/439` tests PASS, `TrackingViewModel.kt` `-98` LoC), plus Claude Bounce 1/5 fixes (`LiveClimbsRepository` atomic CAS + `MapScreenWithTrack` `produceState` `try/catch`); needs live non-idle emulator screenshots + Claude Pass 2.
* **`ATT-9833`** (`3 SP`, `tier-b`, `Test`, `feature/ATT-9833` @ `4fc5093e`): All 6 HRV auto-save & decoupled wellness criteria implemented with Detekt cleanup & 3 screenshots; needs final targeted test run + `auto_gate.py` + Stage 6 Cold Review.

---

## 2. Quantitative Sprint Scorecard (`PA 4.1` & `PA 4.2`)

* **Process Stability (`20`-Sprint SPC Window)**: **In Statistical Control** — all active SPC indicators within $\mu \pm 2\sigma$ (`0` Special Cause alerts).
* **Gate 3 (`tier-a` Impl-Plan) FTPR**: `0.0%` (`n=2`: `ATT-9868` caught 3 high-value architectural defects pre-coding; reported truthfully as `Insufficient Sample (n=2)` per `ATT-9848`, eliminating false PA 4.2 small-$n$ alarms).
* **Stage 6 Cold Final Review FTPR**: **`62.5%`** (`5/8` 1st-pass PASS; `3` high-value adversarial bounces: `ATT-9844` Flash caught stale XML leakage; **`ATT-9817` & `ATT-9827` authentic Anthropic Claude Sonnet 5.5 High** caught 25 `MaxLineLength` + `R1–R3` and idle PNGs + CAS race + unguarded DB exception).
* **SUP.9 Bug Resolution**: `2/3` (`66.7%`) in `Final Review (Human)` (`ATT-9849`, `ATT-9847`; `1` Major `ATT-9827` hot WIP carryover, `0` `>7d`).
* **Static Analysis Ratchet (`SWE.4`)**: Detekt `9,153 / 9,153` (`0`), Android Lint `216 / 216` (`0` Recycle), PMD `62 / 62` (`0`).

---

## 3. Retrospective Insights & Tooling Proposals (`Rule 2.7` Allowlist Compliant)

1. **Immediate Production Impact of `ATT-9844` & `ATT-9849` & `ATT-9848` & `ATT-9847`**:
   * `ATT-9844` immediately unblocked `ATT-9817` (which ran `2,387/2,387` Android tests across `9` bounded batches with `-XX:ReservedCodeCacheSize=256m` without wedging) and allowed fast ticket merges to interleave cleanly between batches.
   * `ATT-9849` restored **`678/678` (`100.0%`)** Python tooling/governance test pass rate; `ATT-9847` eliminated tracked PNG dirtying during Tier-2 (`0` dirty files after `MorningHrvCheckScreenTest`); `ATT-9848` eliminated the false small-$n$ PA 4.2 alarm on its very first closeout run.
2. **High Empirical Yield from Cross-Vendor Anthropic Claude Sonnet 5.5 High (`ATT-9546`)**:
   * Both `tier-a` Stage 6 reviews (`ATT-9817`, `ATT-9827`) ran on authentic `claude-sonnet-5-5-high` (`independent=true`), catching real concurrency (`LiveClimbsRepository` CAS), crash-safety (`produceState` DB `try/catch`), Rule 8.5 (idle walkthrough PNGs), and Detekt (`25` `MaxLineLength`) defects before `Final Review (Human)`.
3. **Structured Proposal — Diff-Hunk Line Scoping for `ATT-9845` (`tools/auto_gate.py`)**:
   * *Observed Problem*: `ATT-9845`'s `run_detekt_check()` filters `detekt.xml` by whole modified `.kt` filenames rather than `git diff -U0` added/modified line hunks, causing legacy monoliths (`PeriodMapScreen.kt`, `TrackingViewModel.kt`, `WorkoutRepository.kt`) to emit `489` pre-existing legacy violations and forcing `--skip-detekt` on `ATT-9817` and `ATT-9827` despite `0` new findings on added/changed lines.
   * *Proposed Ticket (for PO triage in `ATT-9740`)*: Intersect `detekt.xml` findings against `git diff -U0 <base>...HEAD` added/modified line ranges for existing `.kt` files while scanning 100% of newly added `.kt` files.
4. **Structured Proposal — Migrate Remaining 35 Legacy Screenshot Tests to `GoldenScreenshotOutput`**:
   * `ATT-9847` introduced reusable `GoldenScreenshotOutput.kt` and guarded all HRV screenshot tests; 35 legacy tests across 12 unrelated packages still write directly into `docs/engineering/walkthroughs/img/` and can be migrated cleanly in a dedicated follow-up ticket.

---

## 4. QA Findings & Corrective Actions (`REQ-PRO-091.4`, `REQ-PRO-092.6`)

* **Independent QA Process-Compliance Audit (`docs/engineering/qa_audits/sprint_2026-11-28_02_spät.md`, `agent2`, seed `62284`)**: **`2 / 2 COMPLIANT`** (`ATT-9845`, `ATT-9844` passed all 6 ASPICE dimensions; **`0` non-compliances / `0` CAs** — **9th consecutive 100% compliant Schicht**).
* **Multi-Sprint PO Escalation Check**: `0` open QA corrective actions exceeding 2 sprints (`0` escalations required).
* **Quality Gate Verdict Spot-Check (`REQ-PRO-092.6`)**: Spot-checked Gate 3 (`ATT-9868` Rev 1 -> Rev 2 verified `maps-compose:8.6.0` bytecode, `showElevationProfile` route flow, and `ClimbOnMapScreen` hydration) and Stage 6 (`ATT-9844` Bounce 1 caught stale XML leakage; Claude `ATT-9817` & `ATT-9827` caught real concurrency/Detekt/screenshot defects) — 100% authentic evidence-backed discrimination, `0` false passes.
* **Ceremony 2 Human Review Record (`docs/engineering/reviews/sprint_2026-11-28_02_spät.md`)**: Recorded truthfully as `SKIPPED` (autonomous `Schichtwechsel` closeout per `Rule 2.2` / `Rule 3.1`; 6 completed tickets archived to `453` for async PO review & weekly PO session `ATT-9545`).

---

## 5. Lean Tier-2 Verification & Risk Register Summary (`REQ-STP-010.2`)

* **2-Batch Lean Tier-2 Gate (`28eb6347`, `--max-workers=2 --no-kover`)**: **100% GREEN** — **`307 / 307` Android unit/contract/integration/localization tests PASS (`0` failures, `0` errors, `0` skipped) across `50` JUnit XML suites** (`:app:assembleDebug`, `:app:compileDebugAndroidTestKotlin`, `:app:checkDebugDuplicateClasses`, `:app:pmdMain` PASS; `0` dirty PNGs); **`678 / 678` (`100.0%`) Python tool tests PASS**; `verify_requirement_governance.py`, `verify_skills.py`, `check_*.py` safety/secrets/baseline linters EXIT `0`; `ANT-Android-SDKs` `160000` gitlink verified.
* **Project Risk Register (`docs/management/risk_register.md` `v1.2.65`)**: `RISK-001`..`RISK-012` reviewed & stable (`ATT-9844`/`ATT-9845`/`ATT-9847`/`ATT-9848`/`ATT-9849`/`ATT-9850` substantially harden `RISK-002`/`RISK-009` CI & governance reliability; `ATT-9827` HPROF fix carries over as hot WIP for immediate merge in `03_Nacht`; `RISK-011` Claude quota healthy at `100%`).
