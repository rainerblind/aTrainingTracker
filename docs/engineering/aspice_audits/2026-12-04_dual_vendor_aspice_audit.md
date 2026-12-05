# Weekly Dual-Vendor ASPICE 4.0 Cross-Audit: 2026-KW49 (2026-12-04)

**Document ID**: `DOC-AUD-20261204`  
**Version**: 1.0.0  
**Status**: Draft  
**Approver**: Pending PO Sign-Off  
**Date**: 2026-12-05  
**Governing Ticket**: [ATT-10050](https://atrainingtracker.atlassian.net/browse/ATT-10050) (`tier-c`, 2 SP, Epic `ATT-232`)  
**Prior Baseline**: [`2026-11-28_dual_vendor_aspice_audit.md`](2026-11-28_dual_vendor_aspice_audit.md) & [`2026-11-28_claude_aspice_audit.md`](2026-11-28_claude_aspice_audit.md) (`develop` @ `7549e045`, Sprint `491` + `sprint/2026-11-29_01_Früh` @ `9f1efcee`)  
**Audited Baseline**: `develop` @ `815414ba` (`sprint/2026-12-05_01_Früh`, Sprint `510`) + KW49 weekly verification commits on `sprint/2026-12-05_02_Spät` @ `d1525000` (`ATT-10118`; audit window `7d5f2b32..d1525000`, `192` commits / `177` non-merge)  
**Process Baseline**: `.agents/rules/aspice_governance.md` (`v1.0.34`, **Lean AAA v2** `ATT-9537`)  
**Standard**: Automotive SPICE PAM 4.0 (`SYS.2–SYS.5`, `SWE.1–SWE.6`, `MAN.3`, `MAN.5`, `SUP.1` incl. `SUP.1.BP1–BP7`, `SUP.8`, `SUP.9`, `SUP.10`), ISO/IEC 33020 (`REQ-PRO-096`)  
**Dual-Vendor Attestation (`SUP.1.BP1`, `REQ-PRO-096.1`, `ATT-8426`, `Rule 3.5`)**:
* **Google Gemini Pass**: Completed `2026-12-05` (`gemini-4-neon-high`, `planModel=MODEL_PLACEHOLDER_M532`, Conversation `d08e21e2-1289-45a8-8f87-724c33f4f1cc`, independent read-only forensic assessment executed and frozen prior to viewing Claude outputs; producer-vendor self-assessment under `SUP.1.BP1`).
* **Anthropic Claude Pass**: Completed `2026-12-05` in parallel (`claude-opus-5-5-high`, Conversation ID `a9317fb2-8db3-44c6-8903-8b6913abe723`, `createdAt=2026-12-05T18:33:59.182Z`, spawned via `agentapi new-conversation --model=claude-opus-5-5-high`). Runtime verification: `agentapi get-conversation-metadata a9317fb2-8db3-44c6-8903-8b6913abe723` confirmed **`planModel == MODEL_PLACEHOLDER_M402`** (`requestedModel: null`, distinct from Gemini `M532` and Claude Sonnet `M405`); transcript `a9317fb2-8db3-44c6-8903-8b6913abe723/.system_generated/logs/transcript.jsonl` records `138` total steps with `62/62` `PLANNER_RESPONSE` turns stamped `"model": "claude-opus-5-5-high"` (`280,106` input / `6,011,486` cache-read / `56,332` output tokens). Unedited report SHA-256: `e8b426ae7872485708e1a0079d61710363046d57f212641142cc09560598eee1`, archived verbatim at [`2026-12-04_claude_aspice_audit.md`](2026-12-04_claude_aspice_audit.md).
* **Tool-Mapping Honesty Caveat (`ATT-10105` AC1)**: As Claude §0 truthfully notes, `MODEL_PLACEHOLDER_M402` is not yet registered in `KNOWN_STAGE6_PLAN_MODEL_VENDORS` (`tools/jira_util.py:2972-2976`, `tools/method_scorecard.py:45-49`), which currently maps only `M405 -> anthropic` and `M530`/`M532 -> google`. Registration of `M402 -> anthropic` is tracked under open ticket [`ATT-10105`](https://atrainingtracker.atlassian.net/browse/ATT-10105) (`Q49-01`/`Q49-02`).

---

## 1. Executive Summary & Capability Delta (2026-11-29 -> 2026-12-05)

Both independent vendor passes concur on the overarching verdict: **KW49 delivered major process and verification remediation progress — closing `7/7` (`100%`) of the KW48 audit tickets (`ATT-9896`–`ATT-9902`), advancing `ATT-9494` from `12/22` (`54.5%`) to `20/26` (`76.9%` / `18/22` = `81.8%` of original items), recovering Kover from KW48 OOM (`89.34%` line / `69.67%` branch across `9,762/9,762` tests), completing 2 full dual-vendor code-review slices (`tracker/` + `banalservice/`), and executing all 5+2 weekly governance pillars — yet ASPICE 4.0 Capability Level 2 remains NOT ATTAINED and Release `V5.0.0` remains BLOCKED.**

Key positive deltas since `2026-11-28`:
1. **KW48 Audit Remediation (`7/7` = `100%` Closed) & `ATT-9494` Acceleration (`+8` Closed)**: All seven KW48 audit tickets (`ATT-9896`–`ATT-9902`) reached `Erledigt`, plus `ATT-9502` (M13), `ATT-9515` (C-01 method-level `@Tst`), `ATT-9516` (C-02 `develop` integration baseline + release gate + REQ revert), `ATT-9517` (C-03 independent QA + PAM 4.0 `SUP.1.BP1`), `ATT-9524` (C-10 V5.0.0 release plan + risk re-scoring), and `ATT-9526` (administratively split into `ATT-10059` Strava + `ATT-10060` Dropbox).
2. **Evidence Bloat Stopped & Manifest Integrity Restored (`ATT-9896`, `ATT-9900`)**: **`0` new raw JUnit `.xml` files** entered Git in KW49 (down from `8,010` XMLs / `54.3%` of KW48 added lines); `102/102` KW49 ticket bundles carry `generated_by` provenance with `run_tests=true` (`0` `--skip-tests` bundles); **`16/16` (`100%`)** KW49 sprint manifests recorded `Governance Status: PASS (exit 0)` with non-empty test evidence; and **`15/15`** KW49 Schicht rollups landed cleanly on KW49 rolling ticket `ATT-9947` (`ATT-9899`).
3. **Weekly Verification Recovery (`ATT-10118`, `ATT-10084`, `ATT-10085`, `ATT-10088`)**: Full unit suite grew **`8,806 -> 9,762` (`+956` tests, `100%` PASS)**; Kover recovered from KW48's `768m` OOM (`ATT-9890`) to **`89.34%` line / `69.67%` branch** (`error_log.present=false`, all 3 critical subsystems PASS); Detekt baseline dropped **`9,153 -> 8,168`**; `18/18` instrumented AndroidTests & `12/12` Multi-OS/9-locale sweep passed (including Android 16 API 36 fixed by `ATT-9893`); dual-vendor code reviews moved from `0/14` to **`2/14`** (`23.3%` production LoC: `tracker/` + `banalservice/`).
4. **Lean AAA v2 Core Controls Holding (`ATT-9537`)**: `42/42` (`100%`) KW49 `tier-a` tickets (`41/41` by Stage 6 timestamp) have closed Gate 3 `[Impl-Plan]` sign-offs; `0/78` risk-tier downgrades (`3` upward escalations in `tier_changes.jsonl`); `process-escape` bugs dropped `3 -> 1` (`ATT-9958`); `114` tickets / `337.0 SP` completed across `16` KW49 Schichten (`mean_sp_per_ticket` `2.26 -> 2.96`).

Key remaining blockers & net-new KW49 findings:
* **Unchanged `CL 0` Processes & V5.0.0 Blockers**: `SYS.5` (`0/8` Pixel 10 sessions, `30` open in queue `454`), `SWE.6` (`0/0` unit tests in `V5.0.0/junit-test-results-V5.0.0.zip`, `7/7` Group B NFRs `PENDING MANUAL`), `SUP.1` (tier-a second-vendor rate fell `18.7% -> 16.3%` during the 4.5-day Claude Sonnet outage [`ATT-10105`], and `16/16` shift QA audits still use provisional `agent2` credentials), and `MAN.3` (`po_sessions.jsonl` KW48 deviation unrecorded [`ATT-10108`], `V5.0.0.releaseDate` unset, `ATT-10059`/`ATT-10060` credentials unrotated).
* **9 Consolidated Net-New Backlog Tickets Filed (`ATT-10123`–`ATT-10131`, zero duplicates)** reconciling Gemini (`G49-01`..`G49-04`) and Claude (`C49-01`..`C49-13`), plus **6 scope-extension comments** (`ATT-10105`, `ATT-10107`, `ATT-10108`, `ATT-10094`, `ATT-10110`, `ATT-10111`).

### 1.1 Capability Profile Delta Matrix *(Claimed CL in `docs/project_protocol.md` unchanged pending formal PO sign-off)*

| Process | 2026-11-28 Reconciled | **2026-12-05 Reconciled Delta** | Key KW49 Evidence & Blocking Gaps |
| :--- | :---: | :---: | :--- |
| **SYS.2 / SYS.3** | CL 1 | **CL 1** *(unchanged)* | `21/21` SYSREQs covered (`496/517` = `95.94%` linked + `21` derived = `100%`). Blocked from CL 2 by open `ATT-9521` (C-07) and `0` docs stamped with `Last-Approved-Baseline` (`ATT-9901`). |
| **SYS.4** | CL 1 candidate | **CL 1 candidate** *(unchanged)* | `6/6` APK interface checks remain PASS in `V5.0.0/system_integration_results.json` (bound to `d4858b88`) and `18/18` instrumented passed in KW49; RC re-run still required at M3 (`2026-12-13`). |
| **SYS.5** | **CL 0** | **CL 0** *(unchanged)* | `V5.0.0/sys_verification_record.md` honestly `OPEN` (`0/8` Pixel 10 sessions; `30` open in queue `454`; scheduled M4 `2026-12-14..27`). |
| **SWE.1** | CL 1 | **CL 1** *(weakened)* ↓ | Silent normative `SHALL` edit to `[Verified]` `REQ-STB-019.2` (`334ce444` / `ATT-9938`) without version bump or archaeology missed by `parse_diff_requirements` (`C49-02` → `ATT-10123`); `ATT-9522` (C-08) open. |
| **SWE.2** | CL 1 | **CL 1** *(unchanged)* | `0` Composable island/repo violations; rule/skill routing contradictions (`C49-06` → `ATT-10127`). |
| **SWE.3** | CL 1 | **CL 1** *(improved, mixed)* | Detekt `9,153 -> 8,168` (`DEFAULT_DETEKT_CEILING` still `9,153` → `ATT-10125`); `2/14` (`23.3%` LoC) dual-vendor code reviews `AUDITED` (`tracker/`, `banalservice/`). Held by `6` unmapped Claude findings (`C49-10` → `ATT-10131`) & lack of Lint ingress (`C49-09` → `ATT-10125`). |
| **SWE.4** | CL 1 | **CL 1** *(strengthened, with gaps)* | `9,762/9,762` PASS (`+956`), Kover recovered (`89.34%/69.67%`, all 3 critical floors PASS), `0` new XMLs. Weakened by broken weekly commit binding (`C49-03` → `ATT-10124`), fail-fast verifier masking (`C49-01` → `ATT-10123`), `--skip-tests --advance-jira` loophole (`C49-05` → `ATT-10125`), flat `@Tst` linkage `25.6%` (`ATT-10106`), and open `ATT-9518` (C-04). |
| **SWE.5** | CL 0 / CL 1 candidate | **CL 0 / CL 1 candidate** *(unchanged)* | `12/12` Multi-OS sweep & `18/18` instrumented PASS (`ATT-9893` fixed API 36 ANR). Held by Start-screen-only sweep regression, missing API 26–30 AVD (`minSdk=26`), and `tests=0` in `ATT-10084/junit_summary.json` (`C49-11` → `ATT-10130`). |
| **SWE.6** | **CL 0** | **CL 0** *(unchanged)* | `V5.0.0` unit-test zip still `0/0`; `7/7` Group B NFRs `PENDING MANUAL`; Group A `NFR-005`/`NFR-008` evidence honesty defects (`C49-04` → `ATT-10128`). |
| **MAN.3 / MAN.5** | **CL 0** | **CL 0** *(improved)* ↗ | `ATT-9524` closed (`release_plan.md` v2.0.0 milestones M1–M5, `RISK-001`..`012` re-scored with named owner `Rainer Blind (PO)`). Still held by missing KW48 PO session (`ATT-10108`), unset Jira `V5.0.0.releaseDate` (`ATT-10126`), unlogged `>30m` `MAN.3.BP8` overruns & stale `RISK-012 -> ATT-9526` link (`ATT-10127`), and degenerate metrics (`C49-08` → `ATT-10128`). |
| **SUP.1** | **CL 0** | **CL 0** *(mixed)* ~ | `ATT-9517` closed (`qa_plan.md` PAM 4.0 `SUP.1.BP1`) & authentic hash-verifiable Claude Opus `M402` weekly QA/code/ASPICE audits. Offset by `16.3%` (`7/43`) tier-a second-vendor rate (`ATT-10105`), `16/16` provisional `agent2` shift QA credentials (`ATT-10126`), `12/16` missing `--model`/`--vendor` (`ATT-10127`), and unmapped `M402` (`ATT-10105`). |
| **SUP.8** | CL 1 | **CL 1** *(improved, mixed)* ↗ | `0` new XMLs, `16/16` KW49 manifests `PASS (exit 0)`, `0` conflict markers (`19,500` files). Offset by `84.7 MB` new PNG blob bloat (`C49-07` → `ATT-10129`), `8,665` legacy XMLs & `74`-commit `origin/develop` lag (`G49-03` → `ATT-10129`), open `ATT-9525` (`192/192` human-authored commits, `103/103` `Agent-Model: flash`), and open `ATT-10059`/`ATT-10060` credential rotations. |
| **SUP.9** | CL 1 | **CL 1** *(strengthened)* | `ATT-9516` closed (`develop` integration baseline + release gate + auto REQ revert); `process-escape` bugs fell `3 -> 1` (`ATT-9958`); `0` field escapes. |
| **SUP.10** | CL 1 | **CL 1** *(unchanged)* | `0/78` tier downgrades (`3` escalations), `111` PO acceptances (`86.5%` comment coverage, queue `453`=`3`), `15/15` ISO-week rollups on `ATT-9947` (`ATT-9899`). `aspice_governance.md` v1.0.34 remains `Pending PO Sign-Off` & `0` docs stamped `Last-Approved-Baseline`. |

---

## 2. Dual-Vendor Reconciliation: Convergence Matrix & Orthogonal Catches

### 2.1 Findings Confirmed Independently by Both Vendors

| Topic | Gemini Evidence | Claude Evidence | Reconciled Action |
| :--- | :--- | :--- | :--- |
| **Remediation & Epic Delta** | `ATT-9494` `20/26`, `ATT-9537` `11/13`, `ATT-9896..9902` `7/7`, `ATT-9525` open (`Implementation`), `ATT-9526` split -> `ATT-10059`/`10060` (missing FixVersion) | Exact match (`§1.1–1.3`, `S-03`, `O-01`, `O-02`) | Verified delta; `S-03` comment on `ATT-10108`. |
| **KW49 XML Bloat Fixed, Legacy Remains** | `0` new XMLs in KW49; `8,665` legacy XMLs on disk (`G49-03`) | `0` new XMLs; `8,665` legacy (`52.1 MB` tracked) + `84.7 MB` new PNG bloat (`C49-07`) | **[ATT-10129](https://atrainingtracker.atlassian.net/browse/ATT-10129)** |
| **Tier-A Gate 3 & Second-Vendor Drop** | `42/42` (`100%`) Gate 3 `[Impl-Plan]` PASS; `16.3%` (`7/43`) independent Stage 6 in scorecard | `41/41` Gate 3 PASS; `13/49` (`26.5%`) Claude since 11-29, `0/31` after 11-30 15:00 (`0/36` sanctioned reasons) | Already tracked by `ATT-10105` + Scope Extension **`S-01`** posted. |
| **`ATT-10084` Instrumented Evidence Gap** | `ATT-10084` `evidence_summary.json` has `ran: 0` despite `18/18` instrumented PASS (`G49-03`) | `ATT-10084/junit_summary.json` `tests=0` + Start-screen regression + no API 26–30 AVD (`C49-11`) | **[ATT-10130](https://atrainingtracker.atlassian.net/browse/ATT-10130)** |
| **Scoped Retro-Allowlist `ATT-10117` FP** | `--check-retro-allowlist --base-ref 7d5f2b32` exit `1` on `86be7e47` (`ATT-10029`) | Confirmed `ATT-10117` FP AND proved fail-fast hid real `REQ-PRO-120.2` failure (`C49-01`/`C49-02`) | **[ATT-10123](https://atrainingtracker.atlassian.net/browse/ATT-10123)** (keep `ATT-10117` for regex fix). |
| **Kover Recovery & Full Suite** | `9,762/9,762` PASS, Kover `89.34%/69.67%` (`error_log.present=false`), all 3 critical floors PASS | Confirmed exact totals + uncovered broken commit binding `dd707a1f` vs `bef2045a`/`d1525000` (`C49-03`) | **[ATT-10124](https://atrainingtracker.atlassian.net/browse/ATT-10124)** |

### 2.2 Orthogonal Vendor-Specific Catches (Why Dual-Vendor Audits Matter)

| Vendor | ID(s) | Unique Catch Missed by the Other Vendor | Action |
| :--- | :---: | :--- | :--- |
| **Google Gemini** | `G49-01` | `16/16` (`100%`) KW49 per-Schicht `qa-audit` reports still use `Provisional fallback credential (JIRA_AGENT2_*)` (`Not fully independent`) with **0** tracking ticket for PO `JIRA_QA_USER` provisioning, and `12/16` (`75%`) omit `--model`/`--vendor` (`unspecified`). | **[ATT-10126](https://atrainingtracker.atlassian.net/browse/ATT-10126)** (PO Admin) & **[ATT-10127](https://atrainingtracker.atlassian.net/browse/ATT-10127)** (CLI) |
| **Google Gemini** | `G49-02` | `3/16` KW49 Schichten overran `> 30 min` (`+33.1m`, `+32.9m`, `+36.2m`) with `0/20` Retros logging `MAN.3.BP8`; `RISK-012` (`E=15`) still cites closed `ATT-9526` instead of `ATT-10059`/`ATT-10060`; Jira `V5.0.0` (`id=10372`) still has no `releaseDate`. | **[ATT-10126](https://atrainingtracker.atlassian.net/browse/ATT-10126)** & **[ATT-10127](https://atrainingtracker.atlassian.net/browse/ATT-10127)** |
| **Google Gemini** | `G49-03` | `origin/develop` lags `74` commits (`66` local branches); `junit_summary.json` adds `85,785` lines (`26.7%` raw / `31.9%` scorecard) and records `overall_status=None` on `6` zero-test doc/audit bundles. | **[ATT-10129](https://atrainingtracker.atlassian.net/browse/ATT-10129)** |
| **Google Gemini** | `G49-04` | `docs/engineering/code_reviews/` (`coverage_matrix.md:3`, `template_dual_vendor_code_review.md:6`, KW48/KW49 reviews) still cite misattributed `GP 2.1.6`; `0` docs carry `Last-Approved-Baseline` (`ATT-9901`); `ATT-5374` also lacks `FixVersion`. | **[ATT-10127](https://atrainingtracker.atlassian.net/browse/ATT-10127)** & `S-03` on `ATT-10108` |
| **Anthropic Claude** | `C49-01`, `C49-02` | Unmasked fail-fast short-circuit in `verify_governance()` (`:8510-8548`) & `verify_retro_write_allowlist()` (`:2042-2043`), exposing silent `[Verified]` `REQ-STB-019.2` `SHALL` mutation in `334ce444` (`ATT-9938`) with no version bump (`1.0.5`) missed by 3-line `parse_diff_requirements`. | **[ATT-10123](https://atrainingtracker.atlassian.net/browse/ATT-10123)** |
| **Anthropic Claude** | `C49-03`, `C49-12` | Weekly baseline commit binding broken (`dd707a1f` vs dangling `bef2045a` & `82` changed `app/src` files to `d1525000`, `1` initial failure omitted from JSON, no SHA-256 manifest); KW48 Kover report still unmarked `INVALID (OOM)`. | **[ATT-10124](https://atrainingtracker.atlassian.net/browse/ATT-10124)** |
| **Anthropic Claude** | `C49-04`, `C49-08` | `NFR-005` passes at `356.7 MB` under `<= 150 MB` label via `baseline+40 MB` fallback (`MeasuredNfrBenchmarkTest.kt:906`) & `NFR-008` checks constant `WATCHDOG_TIMEOUT_MS`; degenerate `process_metrics` (`theoretical_cumulative_escape_prob=0.0`, `gate_4==gate_5`, `overall_ftpr==Gate 3`) & `method_scorecard` discrepancies (`accepted_with_bug_escape=2` vs `field_escape=0`, tier sum `136 != 114`). | **[ATT-10128](https://atrainingtracker.atlassian.net/browse/ATT-10128)** |
| **Anthropic Claude** | `C49-05`, `C49-09` | `--skip-tests --advance-jira` without `--write-bundle` bypasses `skip_tests_blocked` (`auto_gate.py:933-935, 1382-1383`) & `--tier` not cross-checked vs Jira; `DEFAULT_DETEKT_CEILING = 9153` vs `8,168` actual (`985` dead headroom), `~88` stale `lint-baseline.xml` entries, no Android Lint ingress check (`31` errors accumulated). | **[ATT-10125](https://atrainingtracker.atlassian.net/browse/ATT-10125)** |
| **Anthropic Claude** | `C49-06`, `C49-13` | 4 rule/skill contradictions (`Rule 7.1` table vs `Rule 3.3`, `stage3-impl-plan:49` `subagent_flash`, bounce `2-5` vs `2-3`, `Rule 8.4` legacy XML claim) & Stage 1–3 back-fill chronology. | **[ATT-10127](https://atrainingtracker.atlassian.net/browse/ATT-10127)** (`Relates -> ATT-6187`) |
| **Anthropic Claude** | `C49-07` | `357` PNG blobs (`84.7 MB`, max `1.85 MB`) entered Git history in KW49 with no size cap (`pack size 1.28 GiB`). | **[ATT-10129](https://atrainingtracker.atlassian.net/browse/ATT-10129)** |
| **Anthropic Claude** | `C49-10` | `6` Claude `banalservice/` code-review findings (`ERR-04`, `ERR-07`, `RES-03`, `RES-04`, `ARC-06`, `ARC-07`) have no Jira ticket mapping & `G-14` severity conflict unadjudicated. | **[ATT-10131](https://atrainingtracker.atlassian.net/browse/ATT-10131)** |
| **Anthropic Claude** | `C49-11` | KW49 sweep regressed to Start screen only (`12` PNGs vs `28` in KW48) & lacks API 26–30 AVD coverage (`minSdk=26`). | **[ATT-10130](https://atrainingtracker.atlassian.net/browse/ATT-10130)** |

---

## 3. Prior-Audit Remediation Delta (`ATT-9494`, `ATT-9537`, KW48 `ATT-9896`–`ATT-9902`)

* **Epic `ATT-9494` (`20/26` `Erledigt` = `76.9%`; up from `12/22` = `54.5%` in KW48)**:
  * **Closed in KW49 (`+8`)**: `ATT-9502` (M13), `ATT-9515` (C-01), `ATT-9516` (C-02), `ATT-9517` (C-03), `ATT-9524` (C-10), `ATT-9526` (C-12, administratively closed upon split into `ATT-10059`/`ATT-10060`; **credentials NOT yet rotated**), `ATT-9900` (KW48 G-03), `ATT-9901` (KW48 G-04).
  * **Still Open (`6`)**: `ATT-9518` (C-04, `Zu erledigen`), `ATT-9521` (C-07, `Zu erledigen`), `ATT-9522` (C-08, `Zu erledigen`), `ATT-9525` (C-11 commit authorship/trailers — Jira status `Implementation` unassigned with `0` branches/commits, contradicting its `2026-11-27` reset comment; `192/192` KW49 commits still human-authored with `103/103` `Agent-Model: flash` trailers), `ATT-10059` (C-12 Strava rotation, `human-execution`, due `2026-12-20`), `ATT-10060` (C-12 Dropbox rotation, `human-execution`, due `2026-12-20`). **ZERO duplicates filed.**
* **KW48 Dual-Vendor Audit Tickets (`ATT-9896`–`ATT-9902`)**: **`7/7` (`100%`) `Erledigt`**. Effective on XML bloat (`0` new XMLs), ISO-week rollups (`15/15` on `ATT-9947`), manifest health (`16/16` PASS), and `method_scorecard.jsonl` persistence; residual loopholes/regressions tracked cleanly via `ATT-10123`, `ATT-10125`, `ATT-10128`, `ATT-10129`.
* **Epic `ATT-9537` (`11/13` `Erledigt` = `84.6%`)**: `ATT-9548` (2-week Lean AAA v2 evaluation — now due at KW49 close; fix `ATT-10128` metric definitions before final scoring!) and `ATT-9549` (Höchstmaß publication) remain `Zu erledigen`.
* **Already-Tracked KW49 Operational Tickets (Zero Duplicates)**: `ATT-10104`–`ATT-10108` (`weekly_qa_2026_KW49.md` `Q49-01`..`09`), `ATT-10111`–`ATT-10116` (`banalservice/` code review), `ATT-10117` (`chore(baseline)` revert scrape FP), `ATT-10109` (Reddit template), `ATT-10094` (code review matrix consolidation), `ATT-10110` (`Rule 1.4`, `Final Review (Human)`), `ATT-10118` (KW49 weekly suite, `Final Review (Human)`).

---

## 4. Lean AAA v2 Empirical Signals (`ATT-9548`) & Weekly Pillars Summary

### 4.1 KW47 Baseline vs KW48 vs KW49 (`docs/engineering/metrics/method_scorecard.jsonl`)

| Metric | KW47 Baseline (`2.0`) | KW48 (`aaa-v2`) | **KW49 (`aaa-v2`, thru 12-05 14:34)** | Reading for `ATT-9548` |
| :--- | ---: | ---: | ---: | :--- |
| Completed Tickets / SP | `160` / `313.0` | `192` / `434.0` | **`114` / `337.0`** (`16` Schichten) | Higher ticket complexity (`mean SP 1.96 -> 2.26 -> 2.96`); `mean_wall_min` `43.9 -> 52.5 -> 68.4`. |
| Production Code Share (excl. machine evidence) | `18.6%` | `13.7%` *(pre-split)* | **`30.8%`** (`+12.2 pp` vs KW47) | Strong H1 signal once `31.9%` machine bundles separated; `per_ticket_docs` `13.2% -> 4.3%`, `living_specs` `15.9% -> 1.9%`. |
| Commits Touching `app/src/main/` | `52.3%` | `64.7%` | **`46.5%`** (`93/200`) | Dipped due to heavy process/governance/remediation commits (`38.7%` `process_tooling_and_other_docs`). |
| Gate 3 Revision Rate (`tier-a`) | `6.16%` (5 gates) | `61.54%` | **`87.04%`** (`47/54`) | Gate 3 is catching high-risk architectural flaws early, but plan input quality warrants review in `ATT-9548`. |
| Stage 6 Ticket Bounce Rate | `34.5%` | `46.2%` | **`51.2%`** (`63/123`, `76` bounces) | Sustained high adversarial scrutiny; **second-vendor `tier-a` rate fell `18.7% -> 16.3%`** due to Claude Sonnet outage (`ATT-10105`). |
| `process-escape` / `field-escape` Bugs | `5` / `n/a` | `3` / `0` | **`1` / `0`** (`ATT-9958`) | Meets H2 (`<= 5/wk`); reconcile `accepted_with_bug_escape=2` vs `field_escape=0` (`ATT-10128`). |
| PO Acceptances & `po_sessions.jsonl` | Last Layer-4 `11-13` | `89.8%` comment cov | **`111` acceptances (`86.5%` comment)**, `453`=`3` | KW48 PO session missing (`OPEN DEVIATION`, `ATT-10108`); KW49 session due `2026-12-06`; `0` PO acceptances in last 3 Schichten. |

### 4.2 Cross-Check of KW49 Weekly Governance Pillars (`Rule 3.5`)
* **Weekly Second-Vendor QA Sample ([`weekly_qa_2026_KW49.md`](../qa_audits/weekly_qa_2026_KW49.md), `ATT-10085`)**: Hash-verified verbatim **Anthropic Claude Opus 5.5 High** (`71cd45cc`, `planModel=M402`, SHA-256 `a42c795f...`) audited `ATT-9939` (`tier-a`), `ATT-9515` (`tier-b`), and 4 process checks; filed `ATT-10104`–`ATT-10108` (`Q49-01`..`09`). Note thin `1.7%` (`2/115`) sample excluding `tier-c` (recommendation `R-04` for `ATT-9548`).
* **Weekly Full Test Suite & Kover ([`weekly_2026_KW49.md`](../test_evidence/weekly_2026_KW49.md), reused from `ATT-10118`)**: **`9,762/9,762` unit tests PASS**, **`18/18` instrumented PASS**, **Kover OOM fixed** (`89.34%` line / `69.67%` branch, all 3 critical subsystems PASS: `Tracking 92.58%/73.65%`, `Filters 87.56%/70.63%`, `Sensors 88.51%/68.69%`), `:app:lintDebug` `0` errors (`31` fixed), `:app:detekt` `0` new (`8,168`), `824/824` Python tests PASS. Commit binding (`dd707a1f` vs `bef2045a`/`d1525000`) & Group A `NFR-005`/`008` honesty tracked in `ATT-10124` & `ATT-10128`.
* **Weekly Dual-Vendor Code Review ([`2026-12-05_dual_vendor_code_review.md`](../code_reviews/2026-12-05_dual_vendor_code_review.md), `ATT-10088`)**: Hash-verified Gemini + Claude Opus `M402` (`96ee9e55`) blind review of `banalservice/` (`259` prod / `250` test files, `2/14` rows = `23.3%` LoC `AUDITED`), filing `ATT-10111`–`ATT-10116`. Six unmapped Claude findings filed under `ATT-10131`; matrix overlap/gaps added as `S-04` on `ATT-10094`.
* **Weekly Multi-OS & 9-Language Emulator Sweep ([`2026-12-05_sweep.md`](../emulator_sweeps/2026-12-05_sweep.md), `ATT-10084`)**: `12/12` unique hashed PNGs PASS (API 31/35/36 + 9 locales) & `18/18` instrumented PASS. Screen-coverage regression (`12` vs `28`), missing API 26–30 AVD, and `tests=0` in `ATT-10084/junit_summary.json` tracked in `ATT-10130`.
* **Play Store Beta & Reddit Scan (`Rule 3.5` Pillars 6–7)**: `ATT-9992` (`Play Store Open Testing Release 2026-KW49`) queued awaiting PO move to `447`; `ATT-10065` (`docs/engineering/community/weekly_reddit_2026-KW49.md`) completed read-only.

---

## 5. Traceability & Scoped Retro-Allowlist Verification

* **Default Run (`python3 tools/verify_requirement_governance.py`, `develop..HEAD`)**: **`24/24 PASS` (`rc=0`)** across `1,501` REQs / `1,513` TSTs (`21/21` SYSREQs, `496/517` = `95.94%` linked + `21` derived = `100%`, `0` code orphans across `3,133` files, `31` shards `<= 4,000` lines, `69` governed docs, `0` conflict markers across `19,500` files, `376/1,469` = `25.6%` method-level `@Tst` linked [`346` passing, `30` pending rerun, `22` doc-lint-only, `1,071` legacy]). Note: `develop..HEAD` covers only `8` commits (vacuous for weekly audit).
* **Scoped Retro-Allowlist (`--check-retro-allowlist --base-ref 7d5f2b32`)**: **`rc=1`** on commit `86be7e47` (`ATT-10029`, already-tracked false positive `ATT-10117` caused by `552f4ee1 chore(baseline): ATT-10029 revert REQ-REV-026`).
* **Independent Non-Fail-Fast Replay (Claude §4)**: Across all `192` KW49 commits (`59` ceremony-keyed, `15` `chore(ceremony2)`): **`58/59 PASS` (`0` genuine Rule 2.7 violations)**, with `1` tracked FP (`ATT-10117`). Unmasking downstream checks caught **`1` real `REQ-PRO-120.2` violation** (`334ce444` / `ATT-9938` mutated `[Verified]` `REQ-STB-019.2` in `req_process_stability_part1.md` without version bump -> `ATT-10123`) and `3` latent missing-manifest FPs (`ATT-10104`).

---

## 6. Consolidated Net-New Action Items (Deduplicated Backlog Tickets)

| Ticket | Parent | Type / Severity | SP / Tier | Reconciled Finding(s) | Summary |
| :--- | :---: | :--- | :---: | :---: | :--- |
| [ATT-10123](https://atrainingtracker.atlassian.net/browse/ATT-10123) | `ATT-232` | Bug (`major`) | 3 / `tier-b` | **C49-01, C49-02** | Eliminate fail-fast short-circuit in `verify_requirement_governance.py`, add `--weekly` mode, fix REQ heading attribution & bump `REQ-STB-019.2` (`req_process_stability_part1.md`) |
| [ATT-10124](https://atrainingtracker.atlassian.net/browse/ATT-10124) | `ATT-232` | Bug (`major`) | 2 / `tier-b` | **C49-03, C49-12** | Enforce clean-tree post-integration commit binding & SHA-256 manifest for `weekly_YYYY_KWww` baselines and annotate `weekly_2026_KW48` `INVALID (OOM)` |
| [ATT-10125](https://atrainingtracker.atlassian.net/browse/ATT-10125) | `ATT-232` | Bug (`major`) | 2 / `tier-b` | **C49-05, C49-09** | Close `auto_gate --skip-tests --advance-jira` loophole, cross-check `--tier` against Jira, ratchet `DEFAULT_DETEKT_CEILING` (`9153 -> 8168`) & add Lint ingress check |
| [ATT-10126](https://atrainingtracker.atlassian.net/browse/ATT-10126) | `ATT-9494` | Verbesserung (`major`, `human-execution`) | 1 / `tier-c` | **G49-01, G49-02** | PO Admin: Provision dedicated `JIRA_QA_USER` (`.env.jira.qa`) for independent `SUP.1` shift QA audits and set Jira `V5.0.0` `releaseDate = 2026-12-28` |
| [ATT-10127](https://atrainingtracker.atlassian.net/browse/ATT-10127) | `ATT-232` | Verbesserung (`minor`) | 2 / `tier-c` | **G49-01/02/04, C49-06/13** | Wire `qa-audit --model/--vendor`, reconcile `Rule 7.1/8.4` & skill contradictions (`Relates -> ATT-6187`), clean `GP 2.1.6` citations, update `RISK-012` links (`ATT-10059`/`10060`) & auto-flag `>30m` `MAN.3.BP8` overruns |
| [ATT-10128](https://atrainingtracker.atlassian.net/browse/ATT-10128) | `ATT-232` | Bug (`minor`) | 2 / `tier-b` | **C49-04, C49-08** | Fix `MeasuredNfrBenchmarkTest` `NFR-005`/`NFR-008` evidence honesty and degenerate `process_metrics` / `method_scorecard` definitions ahead of `ATT-9548` |
| [ATT-10129](https://atrainingtracker.atlassian.net/browse/ATT-10129) | `ATT-232` | Verbesserung (`minor`) | 2 / `tier-c` | **C49-07, G49-03** | Cap/compress ticket evidence PNG screenshots (`84.7 MB/wk`), compact `junit_summary.json`, clean legacy pre-`ATT-9896` XMLs (`8,665` files) & sync `origin/develop` |
| [ATT-10130](https://atrainingtracker.atlassian.net/browse/ATT-10130) | `ATT-232` | Verbesserung (`minor`) | 2 / `tier-b` | **C49-11** | Restore multi-screen emulator sweep coverage, add API 26–30 AVD check (`minSdk=26`), and hash `connectedDebugAndroidTest` JUnit evidence into sweep bundle |
| [ATT-10131](https://atrainingtracker.atlassian.net/browse/ATT-10131) | `ATT-232` | Bug (`minor`) | 2 / `tier-b` | **C49-10** | Remediate `6` unmapped Claude `banalservice/` code-review findings (`ERR-04`, `ERR-07`, `RES-03`, `RES-04`, `ARC-06`, `ARC-07`) and record `G-14` severity adjudication |

**Scope-Extension Comments Posted on Existing Open Tickets (Zero Duplicates)**:
* **[ATT-10105](https://atrainingtracker.atlassian.net/browse/ATT-10105)** (`S-01`): Expand AC4 retro-review to all `36` same-vendor `tier-a` verdicts (`31/31` post-11-30 15:00), prohibit stale probe reuse across tickets (`bcce9057`, `a4785a19`, `c04c95e8`, etc.), consider escalating to `tier-b`, and require explicit PO authorization for AC2.
* **[ATT-10107](https://atrainingtracker.atlassian.net/browse/ATT-10107)** (`S-02`): Seed `flake_register.jsonl` with `TrackerServiceErtsFinalizationTest`, `ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points`, and weekly first-run `ControlTrackingViewModelTest`.
* **[ATT-10108](https://atrainingtracker.atlassian.net/browse/ATT-10108)** (`S-03`): Also reconcile missing `FixVersion` on KW49 `Erledigt` tickets `ATT-9526` and `ATT-5374` alongside `ATT-9955` and `ATT-9839`.
* **[ATT-10094](https://atrainingtracker.atlassian.net/browse/ATT-10094)** (`S-04`): Fix overlapping `ui/*` rows (`209,906` LoC) and add `~18` unrepresented packages (`migration/`, `settings/`, `routes/`, `monetization/`, etc.) in `coverage_matrix.md`.
* **[ATT-10110](https://atrainingtracker.atlassian.net/browse/ATT-10110)** (`S-05`): Clarify `Rule 1.4` exemption or key requirement for `Rule 2.2` `chore(baseline): record manifest` commits (`10/177` without `ATT-*` key in KW49).
* **[ATT-10111](https://atrainingtracker.atlassian.net/browse/ATT-10111)** (`S-06`): Note `PolarOnlineStreamingBridge.kt:629` `NewApi` was already `@SuppressLint`-ed in `ATT-10118`; focus API 26–30 `BLUETOOTH_CONNECT` fix on `BANALService.java` and `MyBTLEDevice.java`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-05 | Lane 3 Author (Gemini 4 Neon High, `d08e21e2`) & Independent Second-Vendor Assessor (Anthropic Claude Opus 5.5 High, `a9317fb2-8db3-44c6-8903-8b6913abe723`, `planModel=MODEL_PLACEHOLDER_M402`) | `ATT-10050` | Reconciled KW49 dual-vendor ASPICE 4.0 delta audit (`2026-11-29` -> `2026-12-05`), archived verbatim Claude Opus report (`2026-12-04_claude_aspice_audit.md`), filed 9 deduplicated Backlog tickets (`ATT-10123`–`ATT-10131`) and 6 scope-extension comments, and rolled up summary to `ATT-9947`. |
