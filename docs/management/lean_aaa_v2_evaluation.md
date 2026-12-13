# Lean AAA v2 Two-Week Experiment Evaluation & Capability Re-Assessment

**Document ID**: `DOC-MGT-LEAN-AAA-EVAL`  
**Document Identifier**: `EVAL-LEAN-AAA-V2`  
**Standard**: ASPICE 4.0 `MAN.3` / `SUP.1` / `PA 4.1–5.2` (Measured Method Evaluation)  
**Target Release**: `V5.0.0` | **Version**: 1.0.1  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  
**Last Review Date**: 2026-12-06  
**Governing Ticket**: [ATT-9548](https://rainerblind.atlassian.net/browse/ATT-9548) (Parent Epic [ATT-9537](https://rainerblind.atlassian.net/browse/ATT-9537))  
**Experiment Protocol**: [`docs/management/lean_aaa_v2_experiment.md`](lean_aaa_v2_experiment.md) (`DOC-MGT-LEAN-AAA` v1.0.0)  
**Baseline Anchor**: `develop @ 508e528d` (`2026-KW47`, `process_version: "2.0"`, [`baseline_2026-KW47.json`](../engineering/metrics/baseline_2026-KW47.json))  
**Evaluated Baseline**: `develop @ b5073fa4` (`2026-KW48` + `2026-KW49`, `2026-11-23` $\rightarrow$ `2026-12-06`, `40` `aaa-v2` Schichten, `339` completed tickets, `846.0 SP`)  
**Independent Capability Re-Assessment**: Anthropic Claude Opus 5.5 High (`planModel=MODEL_PLACEHOLDER_M402`, Conv `a9317fb2-8db3-44c6-8903-8b6913abe723`, verbatim SHA-256 `e8b426ae7872485708e1a0079d61710363046d57f212641142cc09560598eee1`) archived at [`2026-12-04_claude_aspice_audit.md`](../engineering/aspice_audits/2026-12-04_claude_aspice_audit.md) & reconciled in [`2026-12-04_dual_vendor_aspice_audit.md`](../engineering/aspice_audits/2026-12-04_dual_vendor_aspice_audit.md) (`ATT-10050`).

---

## 1. Executive Summary & PO Decision

**Overarching Decision (PO Approved `2026-12-06`, interactive session — part of `2026-KW49` PO review)**: **KEEP & ADJUST**.  
Adopt **Lean Agile Agentic ASPICE (`aaa-v2`)** as the permanent engineering baseline for `aTrainingTracker` and apply four targeted operational adjustments to skills and rules rather than rolling back to pre-experiment `process_version: "2.0"`.

### Why Keep & Adjust Wins
1. **Zero abort criteria triggered**: `0` post-release field escapes (`0` Critical/Major data-loss regressions), `process-escape` bugs fell **`5 -> 3 -> 1`** per week, Stage 6 Cold Review bounce yield stayed strong (**`45.2%`**, up from `34.5%`), and PO workload stayed bounded.
2. **Strong empirical productivity & effort shift (H1)**: Once machine evidence bundles are separated from authored code/prose (`ATT-9896`), **production code share rose `+11.1 pp`** (`18.6% -> 29.7%` across KW48–KW49; `30.9%` in KW48, `28.7%` in KW49), **per-ticket documentation dropped `-66.8%`** (`41,730 -> 13,848` lines/week), living-spec churn dropped **`-85.7%`**, and weekly Story Point delivery rose **`+35%`** (`313 SP -> 434 SP` in KW48 and `412 SP` in KW49) even as mean ticket complexity climbed from `1.96` to `2.80 SP/ticket`.
3. **Stronger defect interception without agent-prose rubber stamps (H2)**: Retiring rubber-stamped Gates 1, 2, 4, and 5 (`6.16%` revision rate in KW47; `1.56%` in Claude's forensic sample) did not cause verification blindness. Keeping **Gate 3 (`[Impl-Plan]`) exclusively for `tier-a`** produced a **`71.5%` (`98/137`)** architectural revision catch rate, while **Stage 6 Cold Final Review** intercepted **`45.2%` (`159/352`, `179` bounces)** of tickets.
4. **H3 & H4 shortfalls stem from operational gaps, not method design**:
   - **H3** missed `100%` weekly PO baseline signing because KW48's standalone session was skipped (`NOT_PERFORMED`, logged truthfully with zero synthetic approval) and KW49 (`ATT-10133`) is still in progress today (`2026-12-06`). Meanwhile, async Jira PO acceptance stayed high (`379` tickets accepted at `91.0%` comment coverage) — proving the standalone ceremony friction is solved by merging it into the Monday `Wochen Review & Retro` (`ATT-10163`).
   - **H4** did not yet raise claimed CL above **`9/15` CL 1 / `0/15` CL 2** because `SYS.5` & `SWE.6` are intentionally scheduled for `M4` Pixel 10 field testing (`2026-12-14`–`2026-12-27`), `SUP.1` was hit by provisional `agent2` shift QA credentials (`ATT-10126`) and a 4.5-day `claude-sonnet-5-5-high` outage (`ATT-10105`), and `MAN.3` awaits Jira `V5.0.0.releaseDate` (`ATT-10132`). Crucially, **zero inflated capability claims were made**.

---

## 2. Quantitative Evaluation of Hypotheses H1–H4

*Data sources: `docs/engineering/metrics/baseline_2026-KW47.json` (`508e528d`), `docs/engineering/metrics/method_scorecard.jsonl` (post-`ATT-10128` reconciled schema), `docs/engineering/metrics/process_metrics.jsonl` (`40` `aaa-v2` Schichten across KW48–KW49), `docs/engineering/reviews/po_sessions.jsonl`, and `tools/method_scorecard.py collect_git_metrics(..., "develop")` @ `b5073fa4`.*

### 2.1 Master Scorecard (KW47 Baseline vs. KW48 vs. KW49 vs. 2-Week Combined)

| Hypothesis / Metric | KW47 Baseline (`508e528d`, `2.0`) | KW48 (`aaa-v2`, `11-23..29`) | KW49 (`aaa-v2`, `11-30..12-06`) | 2-Week `aaa-v2` Combined | Experiment Target | Verdict |
| :--- | ---: | ---: | ---: | ---: | :--- | :---: |
| **H1: Production code share** *(excl. machine bundles)* | `18.6%` (`+58,726`) | **`30.9%`** (`+88,855`) | **`28.7%`** (`+90,824`) | **`29.7%`** (`+179,679`) | `>= 25%` *(stretch `>= 30%`)* | **MET** (`+11.1 pp`) |
| **H1: Tests share** *(excl. machine bundles)* | `27.2%` (`+85,920`) | `29.3%` (`+84,297`) | `23.0%` (`+72,732`) | **`26.0%`** (`+157,029`) | Maintain / shift to code+tests | **MET** (`55.7%` code+tests vs `45.8%`) |
| **H1: Per-ticket doc lines added / wk** | `41,730` (`13.2%`) | `15,277` (`5.3%`, `-63.4%`) | `12,419` (`3.9%`, `-70.2%`) | **`13,848/wk`** (`4.6%`, **`-66.8%`**) | `>= 50%` reduction | **MET** |
| **H1: Living specs lines added / wk** | `50,101` (`15.9%`) | `8,699` (`3.0%`) | `5,618` (`1.8%`) | **`7,159/wk`** (`2.4%`, **`-85.7%`**) | Reduced churn | **MET** |
| **H1: Process tooling & other docs share** | `25.0%` (`+78,996`) | `31.5%` (`+90,593`) | `42.7%` (`+135,153`) | **`37.3%`** (`+225,746`) | Watch for bloat | **MIXED** *(heavy `ATT-9494` remediation)* |
| **H1: Commits touching `app/src/main/`** | `52.3%` (`161/308`) | `63.5%` (`165/260`) | `44.6%` (`111/249`) | **`54.2%`** (`276/509`) | `>= 65%` | **NOT MET** *(`+1.9 pp`; diluted in KW49)* |
| **H2: Gates 1–5 / Tier-A Gate 3 rev. rate** | `6.16%` (`54/877`) | `61.5%` (`48/78`) | `84.7%` (`50/59`) | **`71.5%`** (`98/137`) | No verification blindness | **MET** |
| **H2: Stage 6 Cold Review bounce rate** | `34.5%` (`50/145`, `65` b.) | `46.2%` (`90/195`, `96` b.) | `43.9%` (`69/157`, `83` b.) | **`45.2%`** (`159/352`, `179` b.) | Active defect catch | **MET** (`+10.7 pp`) |
| **H2: Tier-A second-vendor Stage 6 rate** | `n/a` *(not tracked)* | `18.7%` (`14/75`) | `20.0%` (`9/45`) | **`19.2%`** (`23/120`) | Second-vendor Tier A | **GAP** *(Claude Sonnet outage → `ATT-10105`)* |
| **H2: `process-escape` bugs / wk** | `5` *(full KW47: `7`)* | **`3`** | **`1`** | **`2.0/wk`** (`4` total) | `<= 5/wk` | **MET** |
| **H2: Post-release `field-escape` bugs** | `n/a` | **`0`** | **`0`** | **`0`** | `0` Critical/Major | **MET** |
| **H3: Weekly PO session minutes & sign-off** | Unmeasured (`10m` `11-22`) | `NOT_PERFORMED` (`null`) | In progress (`ATT-10133`) | **`0/2` closed** *(truthful)* | `30–60 min/wk`, `100%` signed | **NOT MET** |
| **H4: Assessed CL Profile (strict Claude)** | `9/15` CL 1, `0/15` CL 2 | `9/15` CL 1, `0/15` CL 2 | `9/15` CL 1, `0/15` CL 2 | **`9/15` CL 1, `0/15` CL 2** | `15/15` CL 1, `7` CL 2 | **NOT MET** *(Truthfulness: **MET**)* |

### 2.2 Hypothesis-by-Hypothesis Verdicts
* **H1 (Effort Shift) — `PARTIALLY MET (Strong Net Positive)`**: Authored production code share jumped from `18.6%` to **`29.7%`** (`30.9%` in KW48, `28.7%` in KW49 — beating the `>= 25%` target in both weeks and essentially tying the `30%` stretch target), while per-ticket documentation fell **`-66.8%`**. Product + test code climbed from `45.8%` to **`55.7%`** of all authored lines. The single missed sub-target — commits touching `app/src/main/` (`54.2%` vs `>= 65%`) — nearly passed in KW48 (`63.5%`) before dipping in KW49 (`44.6%`) due to concentrated ASPICE audit remediation (`ATT-9494`, 5 dual-vendor code reviews, and ceremony/metrics commits).
* **H2 (Defect Detection Non-Inferiority) — `MET (with Tier-A Claude Availability Caveat)`**: Retiring agent-prose Gates 1, 2, 4, and 5 caused zero degradation in quality. `process-escape` bugs dropped from `5` (KW47) to `3` (KW48) and `1` (KW49), post-release `field-escape` bugs remained `0`, and pre-release PO-Abnahme Bug follow-ups (`6` in KW48, `5` in KW49) were cleanly captured before release. Both active human/AI review gates — Tier-A Gate 3 (`71.5%`) and Stage 6 Cold Review (`45.2%`) — caught significantly more defects than the pre-experiment gates. The sole operational gap was Tier-A second-vendor coverage (`19.2%`) during the 4.5-day `claude-sonnet-5-5-high` outage (`ATT-10105`).
* **H3 (Bounded Human Cost) — `NOT MET (Operational Friction, Truthful Logging)`**: The standalone weekly PO baseline session ran in KW47 (`10 min`, promoting 24 core docs), was missed in KW48 (truthfully logged as `NOT_PERFORMED` with zero synthetic approval in `po_sessions.jsonl`), and is partially underway today for KW49 (`ATT-10133`). In contrast, asynchronous Jira PO acceptance stayed very active (`225` tickets in KW48 @ `89.8%` comments; `154` in KW49 @ `92.9%` comments), and `Pending PO Sign-Off` docs rose `93 -> 137`. Merging the weekly PO session into the rolling Monday `Wochen Review & Retro` (`ATT-10163`) directly targets this friction.
* **H4 (Truthful Capability Profile) — `NOT MET on CL Target; MET on Truthfulness`**: Independent Claude Opus 5.5 High re-assessment (`2026-12-05`) confirmed substantial concrete remediation (`7/7` KW48 audit tickets closed, `ATT-9494` `12/22 -> 20/26` = `76.9%`, Kover recovered to `89.34%/69.67%`, `9,762/9,762` unit tests PASS, `0` new XMLs), but **claimed CL remains `9/15` CL 1 and `0/15` CL 2**. Strict truthfulness was upheld: no agent upgraded `docs/project_protocol.md` without an archived independent audit and PO sign-off.

---

## 3. Per-Practice Defect Yield & Value Analysis

| Practice | Status in `aaa-v2` | Empirical Signal (KW48–KW49) | Value-to-Cost Assessment |
| :--- | :--- | :--- | :--- |
| **Agent-Prose Gates 1, 2, 4, 5** | **Retired** (`ATT-9543`) | KW47 yield was `6.16%` overall (`1.56%` in Claude sample); retirement cut per-ticket prose `-66.8%` with `process-escape` falling `5 -> 3 -> 1`. | **Low ROI — Keep Retired.** Replaced cleanly by `auto_gate.py` + Stage 6. |
| **Tier-A Gate 3 (`[Impl-Plan]`)** | **Retained (`tier-a` only)** | `48/78` (`61.5%`) in KW48 + `50/59` (`84.7%`) in KW49 = **`98/137` (`71.5%`)** caught architectural/invariant flaws before coding. `100%` Tier-A coverage. | **High ROI — Keep, & Tighten Stage 3 Input.** Revision rate of `84.7%` shows first-draft plans need a pre-submission checklist to save ping-pong cycles. |
| **Automated Gate & SHA-256 Bundles (`auto_gate.py`)** | **New (`ATT-9543`/`9544`)** | `102/102` KW49 ticket bundles carry `run_tests=true` provenance; `0` new raw JUnit XMLs post-`ATT-9896`; PNG bloat (`84.7 MB`) closed by `ATT-10129`. | **High ROI — Keep & Harden.** Close `--skip-tests --advance-jira` loophole & add Lint ingress (`ATT-10125`). |
| **Stage 6 Cold Final Review** | **Retained (All Tiers)** | **`159/352` (`45.2%`)** tickets bounced (`179` total bounces) for real defects before human review. | **Highest In-Sprint ROI — Keep.** Fix Tier-A second-vendor resilience via Opus `M402` fallback (`ATT-10105`). |
| **Weekly Dual-Vendor Audits & Code Reviews (Layer 5)** | **Expanded (Claude Opus `M402` + Gemini)** | Claude Opus `M402` caught `C49-01` (fail-fast verifier masking), `C49-02` (silent `[Verified]` REQ edit), `C49-04` (NFR-005/008 honesty), `C49-08` (degenerate metrics), and `32` `banalservice/` code-review findings missed by Gemini. | **Highest Cross-Cutting ROI — Keep & Expand.** Running all remaining `13` code-review slices (`ATT-10173`–`10185`) before `V5.0.0-rc1`. |
| **Weekly Second-Vendor QA Sample** | **New (`ATT-9546`, `ATT-10085`)** | Audited `2/115` (`1.7%`) tickets + 4 process checks; filed `ATT-10104`–`10108` (`Q49-01..09`). | **High ROI, Sample Too Thin — Adjust.** Raise sample to `>= 5%`, stratified across `tier-a`/`b`/`c` (`R-04`). |
| **Risk Tiering (`tier-a`/`b`/`c`)** | **New (`ATT-9540`/`9541`/`9542`)** | KW48–KW49 Jira tier mix: `121` `tier-a`, `163` `tier-b`, `86` `tier-c`; `tier_changes.jsonl` logs `100` assigns, `3` escalations, **`0` silent downgrades**. | **High ROI — Keep.** Eliminated boilerplate on routine tickets while preserving full rigor on high-risk work. |

---

## 4. Throughput, Cost per Ticket & Repository Footprint

| Metric | KW47 Baseline (`508e528d`) | KW48 (`aaa-v2`) | KW49 (`aaa-v2`) | 2-Week `aaa-v2` / Current (`b5073fa4`) |
| :--- | ---: | ---: | ---: | ---: |
| **Completed Schichten** | `15` | `21` | `19` | **`40`** |
| **Completed Tickets** | `160` | `192` | `147` | **`339`** (`169.5/wk`) |
| **Completed Story Points (SP)** | `313.0` | `434.0` | `412.0` | **`846.0`** (**`423.0/wk`, `+35.1%`**) |
| **Mean SP per Ticket** | `1.96` | `2.26` | `2.80` | **`2.50`** (`+27.6%` complexity) |
| **Estimated Wall Minutes / Ticket (3 lanes)** | `43.9 min` | `52.5 min` | `62.9 min` | **`57.0 min`** (`22.8 min/SP` vs `22.4 min/SP` baseline) |
| **`app/src/main/` Files / LoC** | `1,289` / `330,464` | — | — | **`1,750` / `460,557`** (`+39.4%` LoC) |
| **`app/src/test+androidTest/` Files / LoC** | `1,279` / `307,537` | — | — | **`1,559` / `469,374`** (`+52.6%` LoC; `9,762` unit tests) |
| **`tools/*.py` (excl. `hoechstmass`) Files / LoC** | `57` / `47,595` | — | — | **`73` / `85,187`** (`+79.0%` LoC — mostly unit tests & audit fixes) |
| **`docs/engineering/` Tracked Files (XMLs)** | `5,866` *(incl. legacy XML)* | `~14k+` *(`8,010` new XMLs)* | — | **`9,054` (`0` XMLs after `ATT-10129`)** |
| **`Pending PO Sign-Off` Docs** | `93` | — | — | **`137`** *(awaiting batch weekly PO sign-off)* |

*Note on Cost per SP*: Although wall-clock minutes per ticket rose (`43.9 -> 57.0 min`), **wall-clock minutes per Story Point stayed virtually flat (`22.4 -> 22.8 min/SP`)** because `aaa-v2` shifted work into larger, higher-value tickets (`1.96 -> 2.80 SP/ticket`) while delivering `+35%` more Story Points per week.

---

## 5. Human PO Effort & Acceptance Engagement

* **Weekly PO Decision Sessions (`docs/engineering/reviews/po_sessions.jsonl`)**:
  * `2026-KW47`: `APPROVED`, **`10.0 min`** (`2026-11-22`, promoted `24` core `DOC-*` baselines; held `10` with open audit tickets).
  * `2026-KW48`: **`NOT_PERFORMED`** (`null` minutes; recorded truthfully as open deviation `po_deviation_2026-KW48.md` with zero synthetic approval).
  * `2026-KW49`: **In progress (`2026-12-06`, `ATT-10133`)** — today's interactive evaluation & Keep-and-Adjust decision forms part of the KW49 PO session, with remaining KW49 baseline sign-offs to be finalized before closing `ATT-10133`.
* **Asynchronous PO Ticket Acceptance (`method_scorecard.jsonl`)**:
  * KW48: `225` tickets accepted (`195` clean, `24` refinement, `6` pre-release Bug follow-up), **`89.8%`** with PO comment.
  * KW49: `154` tickets accepted (`133` clean, `16` refinement, `5` pre-release Bug follow-up), **`92.9%`** with PO comment.
  * Combined: **`379` tickets accepted (`91.0%` comment coverage)** vs `12.8%` comment coverage in KW47 — proving human oversight became dramatically more substantive even while the standalone weekly baseline-signing ceremony was skipped once.

---

## 6. Independent Second-Vendor Capability Profile Re-Assessment (`2026-12-05`)

Source: Independent Anthropic Claude Opus 5.5 High re-assessment ([`2026-12-04_claude_aspice_audit.md`](../engineering/aspice_audits/2026-12-04_claude_aspice_audit.md), `M402`, SHA-256 `e8b426ae...`) reconciled with Google Gemini ([`2026-12-04_dual_vendor_aspice_audit.md`](../engineering/aspice_audits/2026-12-04_dual_vendor_aspice_audit.md)). Under the `docs/project_protocol.md` claim rule, the stricter independent vendor (Claude) rating governs claimed CL.

| Process | KW47 Claimed CL (`11-21`) | **KW49 Re-Assessed CL (`12-05`, Claude)** | Trend | Key Progress & Remaining Blockers to Next Level |
| :--- | :---: | :---: | :---: | :--- |
| **SYS.2** System Requirements Analysis | 1 | **1** | $\rightarrow$ | `21/21` SYSREQs (`95.94%` linked + `21` derived = `100%`). Blocked from CL 2 by `ATT-9521` (C-07) & `0` `Last-Approved-Baseline` stamps. |
| **SYS.3** System Architectural Design | 1 | **1** | $\rightarrow$ | Blocked from CL 2 by `ATT-9521` (C-07) & PO baseline sign-off. |
| **SYS.4** System Integration & Verification | 0 | **0** *(CL 1 candidate)* | $\nearrow$ | `6/6` APK interface checks PASS (`d4858b88`) + `18/18` instrumented PASS; requires fresh RC re-run at `M3` (`2026-12-13`). |
| **SYS.5** System Verification | 0 | **0** | $\rightarrow$ | Honestly `OPEN` (`0/8` Pixel 10 sessions); scheduled for `M4` (`2026-12-14`–`2026-12-27`, `ATT-8423`/`ATT-8428`–`8434`). |
| **SWE.1** Software Requirements Analysis | 1 | **1** *(weakened)* | $\downarrow$ | Silent `[Verified]` `REQ-STB-019.2` `SHALL` edit missed by 3-line parser (`ATT-10123`); `ATT-9522` (C-08) open. |
| **SWE.2** Software Architectural Design | 1 | **1** | $\rightarrow$ | `0` Composable island/repo violations; rule/skill routing drift fixed in `ATT-10127`. |
| **SWE.3** Software Detailed Design & Construction | 1 | **1** *(improved)* | $\nearrow$ | Detekt `9,153 -> 8,168`; `2/14` dual-vendor + `4` Gemini-only code reviews completed (`13` more queued `ATT-10173`–`10185`); `ATT-10131` & `ATT-10125` closing remaining gaps. |
| **SWE.4** Software Unit Verification | 1 | **1** *(strengthened)* | $\nearrow$ | `9,762/9,762` PASS, Kover `89.34%/69.67%` (all 3 critical floors PASS), `0` new XMLs. Held by `ATT-10123`/`10124`/`10125`, `ATT-9518` (C-04), and `25.6%` `@Tst` method linkage. |
| **SWE.5** Software Component & Integration Verif. | 0 | **0** *(CL 1 candidate)* | $\nearrow$ | `12/12` Multi-OS sweep + `18/18` instrumented PASS; multi-screen & API 26–30 gaps remediated in `ATT-10130` (in PO review). |
| **SWE.6** Software Verification | 0 | **0** | $\rightarrow$ | `V5.0.0` unit-test zip still `0/0`; `7/7` Group B NFRs manual (`M4`); Group A `NFR-005`/`008` honesty fixed in `ATT-10128`. |
| **MAN.3** Project Management *(+ MAN.5)* | 0 | **0** *(improved)* | $\nearrow$ | `ATT-9524` closed (`release_plan.md` v2.0.0 milestones `M1`–`M5`, `RISK-001`..`012` re-scored). Held by missed KW48 PO session & unset Jira `V5.0.0.releaseDate` (`ATT-10132`). |
| **SUP.1** Quality Assurance | 0 | **0** *(mixed)* | $\sim$ | `ATT-9517` closed (`qa_plan.md` PAM 4.0) & authentic Claude Opus weekly audits. Held by provisional `agent2` shift QA credentials (`ATT-10126`), `19.2%` Tier-A Claude rate (`ATT-10105`), and unmapped `M402`. |
| **SUP.8** Configuration Management | 1 | **1** *(improved)* | $\nearrow$ | `0` new XMLs, `16/16` KW49 manifests PASS, `8,665` legacy XMLs & PNG bloat cleaned (`ATT-10129`). Held by `ATT-9525` (commit authorship) & `ATT-10059`/`10060` (credential rotation). |
| **SUP.9** Problem Resolution Management | 1 | **1** *(strengthened)* | $\nearrow$ | `ATT-9516` closed (`develop` integration baseline + release gate + auto REQ revert); `process-escape` bugs fell `5 -> 3 -> 1`; `0` field escapes. |
| **SUP.10** Change Request Management | 1 | **1** | $\rightarrow$ | `0/103` tier downgrades, `379` PO acceptances (`91%` comments), `15/15` ISO-week rollups. Blocked from CL 2 by `Pending PO Sign-Off` backlog (`137` docs). |

**Summary Claim (`2026-12-06`)**: **CL 1 on `9/15` processes (`SYS.4` & `SWE.5` at CL 1 candidate); CL 2 on `0/15` processes** — unchanged in numeric headline, materially closer to CL 1 (`15/15`) and core CL 2 once `ATT-10123`–`10126`, `ATT-10105`, `ATT-9518`/`9521`/`9522`/`9525`, and `M4` Pixel 10 field testing complete.

---

## 7. Key Surprises & Lessons Learned

1. **Machine-evidence bloat migrated twice**: Cutting prose docs (`-66.8%`) immediately exposed `8,010` raw JUnit XMLs (`156 MB`, `55.5%` of KW48 added lines). Fixing XML bloat (`ATT-9896`) then exposed `357` uncompressed PNG screenshots (`84.7 MB` in KW49, now capped/compressed by `ATT-10129`). *Lesson*: enforce byte-size & file-count ceilings on every machine-generated artifact category from day one.
2. **Tier-A Gate 3 revision rate surged to `84.7%`**: Retiring rubber-stamp gates proved that focused architectural review on `tier-a` works — *and* exposed that first-draft Stage 3 plans frequently omit invariants, concurrency boundaries, or rollback cases.
3. **Single-model vendor dependency is fragile**: Pinning `tier-a` Stage 6 exclusively to `claude-sonnet-5-5-high` collapsed Tier-A independence to `0%` for 4.5 days while `claude-opus-5-5-high` (`M402`) was healthy (`ATT-10105`).
4. **Tooling diet temporarily reversed during audit remediation**: `tools/*.py` grew from `47.6k` to `85.2k LoC` (`57 -> 73` files) largely from new unit tests and `ATT-9494`/`ATT-9537` enforcement fixes. Post-`V5.0.0`, `Rule 8.10` (Measured-Problem Gate) must actively consolidate overlapping scripts (`lint_*`, `generate_test_evidence.py` vs `auto_gate.py`).
5. **Independent second-vendor audits are the single best anti-blind-spot investment**: Claude Opus `M402` repeatedly uncovered subtle verifier/metric/NFR blind spots (`C49-01`, `C49-02`, `C49-04`, `C49-08`) that single-vendor Gemini reviews missed.

---

## 8. PO-Approved Keep & Adjust Action Plan

Per Product Owner decision (`2026-12-06`), **Lean AAA v2 (`aaa-v2`) is adopted permanently** with the following adjustments:

1. **Keep Core `aaa-v2` Mechanics**: Risk tiers (`tier-a`/`b`/`c`), retired agent-prose Gates 1/2/4/5, automated `auto_gate.py` + compact SHA-256 evidence bundles (`ATT-10129`), Tier-A Gate 3, Stage 6 Cold Review, and Weekly Dual-Vendor Audits/Code Reviews.
2. **Adjustment 1 — Multi-Model Second-Vendor Resilience (`ATT-10105`)**: Register `MODEL_PLACEHOLDER_M402 -> anthropic`, probe `claude-opus-5-5-high` before any Gemini fallback, enforce controlled `--fallback-reason` enum, and run retrospective Claude review on KW49 same-vendor `tier-a` tickets.
3. **Adjustment 2 — Frictionless Weekly PO Governance (`ATT-10163`, `ATT-10133`, `ATT-10126`, `ATT-10132`)**: Fold Weekly PO Decision Sessions directly into the Monday `Wochen Review & Retro` ticket (`ATT-10163`), batch-stamp `Last-Approved-Baseline` during weekly PO review, provision dedicated `JIRA_QA_USER` (`ATT-10126`), and set Jira `V5.0.0.releaseDate = 2026-12-28` (`ATT-10132`).
4. **Adjustment 3 — Tighten Tier-A Stage 3 Input Quality**: Add a concise pre-submission architectural checklist to `.agents/skills/stage3-impl-plan/SKILL.md` (invariants, concurrency/dispatcher ownership, rollback/failure modes, test contract) to drive Tier-A Gate 3 revision rate from `84.7%` toward `< 35%` without relaxing Gate 3 scrutiny.
5. **Adjustment 4 — Stratify QA Sampling & Re-Assess Post-`V5.0.0`**: Expand weekly second-vendor QA sample from `1.7%` (`2` tickets) to `>= 5%` stratified across `tier-a`/`b`/`c` (`R-04`), complete `ATT-9549` (Höchstmaß publication of these empirical findings), and execute full CL 1/CL 2 re-assessment upon `V5.0.0` GA (`2026-12-28`) after `M4` Pixel 10 `SYS.5` verification.

---

## 9. Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-06 | Workflow Architect (`Interactive-PO`) & Rainer Blind (PO) | `ATT-9548` | Completed two-week Lean AAA v2 empirical evaluation (`KW48`–`KW49`, `40` Schichten, `339` tickets, `846.0 SP` vs KW47 baseline `508e528d`), reconciled independent Claude Opus 5.5 High capability re-assessment (`2026-12-05`, `9/15` CL 1 / `0/15` CL 2), and recorded PO-approved **Keep & Adjust** adoption decision. |
| `1.0.1` | 2026-12-13 | Lane 2 Author (`ATT-10515`, `--as agent1`) | `ATT-10515` | Appended non-retroactive **Section 10 (KW50 H2 Addendum)** per `C50-05`/`G50-05` (`ATT-10339`), documenting the KW50 `13`-bug `process-escape` surge (`> 5/wk` H2 threshold) and distinguishing `2` ratchet-driven false positives (`ATT-10289`, `ATT-10328`) from `11` genuine/contract-coupling escapes without altering KW48–KW49 tables. |

---

## 10. Post-Experiment Addendum: 2026-KW50 `H2` Trend (`ATT-10515`, `C50-05` / `G50-05`)

* **Non-Retroactive Principle**: Sections 1–8 preserve the exact frozen `2026-KW48`–`2026-KW49` experiment baseline (`b5073fa4`, `process-escape` `5 -> 3 -> 1/wk`). This addendum records post-experiment `2026-KW50` (`2026-12-07`–`2026-12-13`) evidence surfaced by the KW50 Dual-Vendor ASPICE Cross-Audit (`ATT-10339`, Findings `G50-05` & `C50-05`).
* **KW50 Outcome (`method_scorecard.jsonl`)**:
  * `process-escape` bugs rose to **`13`** in KW50 (exceeding the **`<= 5/wk`** H2 threshold), while post-release **`field-escape` bugs remained `0`** and pre-release PO-Abnahme Bug follow-ups continued falling (**`6` in KW48 $\rightarrow$ `5` in KW49 $\rightarrow$ `3` in KW50**).
* **Root-Cause Decomposition of the 13 KW50 `process-escape` Bugs**:
  1. **Ratchet-Driven False Positives (`2/13`) — `ATT-10289`, `ATT-10328`**: Exact-count / zero-stale assertions (`(baseline - detected).isEmpty()`) in `UiReflectionOnlyTestAuditContractTest` and `SourceTextReadingAuditContractTest` turned Tier-2 red whenever burn-down tickets *improved* the codebase (`ATT-10168`, `ATT-10326`), driving `11` consecutive red Tier-2 runs (`Q50-09`) until converted to one-directional `actual <= baseline` bounds in `ATT-10515`.
  2. **Genuine Code, Static-Analysis & Audit Escapes (`6/13`)**: Three Android Lint ingress escapes (`ATT-10240`, `ATT-10459`, `ATT-10491`), one PMD violation escape (`ATT-10397`), one unit-test regression (`ATT-10402`), and one unregistered audit guard (`ATT-10314`).
  3. **Governance & Contract-Coupling Breaks (`5/13`)**: Shard `> 4,000`-line overflow (`ATT-10312`), pre-approval test coupling (`ATT-10313`), rigid NFR template stamp assertion (`ATT-10436`), QA-audit allowlist exemption (`ATT-10437`), and hardcoded re-review queue total (`ATT-10458`).
* **Revised H2 Operational Status (`2026-12-13`)**: Even excluding the `2` ratchet false positives, **`11`** genuine/coupling escapes exceeded `<= 5/wk` in KW50 — largely because stricter Daily Tier-2 Lint/PMD gates (`ATT-10125`, `ATT-10424`) exposed pre-existing/cross-ticket escapes rather than letting them leak to the field (`0` `field-escape`). `H2` remains **supported on defect-leakage containment**, is flagged **`WATCH (KW50 > 5/wk)`** until open KW50 escapes (`ATT-10240`, `ATT-10491`) are drained, and `process-escape` remains a standing weekly trend KPI in `po_weekly_session.py` / `method_scorecard.py`.
