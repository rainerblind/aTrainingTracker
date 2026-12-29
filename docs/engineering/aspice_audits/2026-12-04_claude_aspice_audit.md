# ATT-10050: Independent Second-Vendor ASPICE 4.0 Cross-Audit, 2026-KW49 (raw report)

| Field | Value |
| :--- | :--- |
| Ticket | ATT-10050 (REQ-PRO-096 / SUP.1.BP1–BP7 / ATT-8426) |
| Audit window | `7d5f2b32d920aebbd5dfd2813c8751b05cdcae67`..`d1525000517ec7ecc1a5cdac5882ccb386785181`. By commit date: 2026-11-30 18:37 → 2026-12-05 19:31 CET. 192 commits, 177 non-merge. |
| Checked-out state | `sprint/2026-12-05_02_Spät` @ `d1525000`. `git status` was clean before and after the audit. |
| Mode | Strictly read-only. No repo writes, no git mutations, no Jira mutations (only `show`/`search`/`list-epics` GETs). No Gradle or Kover runs. Only output: this file. |
| Prior baseline | `docs/engineering/aspice_audits/2026-11-28_dual_vendor_aspice_audit.md` (149 lines) and `2026-11-28_claude_aspice_audit.md` (177 lines) |

---

## 0. Self-provenance

| Item | Value |
| :--- | :--- |
| Conversation ID | `a9317fb2-8db3-44c6-8903-8b6913abe723` (root; `parentConversationId` empty) |
| Created | `2026-12-05T18:33:59.182Z` (19:33:59 CET); report written ≈19:46 CET |
| `agentapi get-conversation-metadata` | `planModel = "MODEL_PLACEHOLDER_M402"`, `requestedModel = null`, `modelName = ""`, `googleMode = true`, branch `sprint/2026-12-05_02_Spät` |
| Helper sub-audits | Three read-only `research` subagents inherited the same model (M402): `666fe75c…` (prior-audit extraction), `42da7d57…` (KW49 pillars) and `4df54c84…` (process evidence). I re-verified every material claim of theirs that this report relies on (marked ✔). |

> **Honesty caveat on vendor identity.** I cannot prove from tooling that M402 is an Anthropic model. `MODEL_PLACEHOLDER_M402` is absent from `KNOWN_STAGE6_PLAN_MODEL_VENDORS` (`tools/jira_util.py:2972-2976`, `tools/method_scorecard.py:45-49`). Those maps know only M405 (Claude Sonnet), M532 and M530. The mapping M402 = `claude-opus-5-5-high` is asserted by ATT-10105 and by `weekly_qa_2026_KW49.md`, not by a tool. Under the project's own rules, this audit's second-vendor independence is therefore **"UNVERIFIED BY TOOLING / PENDING ATT-10105 AC1"**. It must not be counted as tool-verified Anthropic independence until M402 is registered.

---

## 1. Prior-audit delta and deduplication (since 2026-11-29)

### 1.1 Epic roll-up (from `jira_util.py list-epics`, 2026-12-05 19:44)

| Epic | KW48 audit (D L86-91) | Now (Done / Open) | Delta |
| :--- | :--- | :--- | :--- |
| ATT-9494 (2026-11-21 remediation) | 12 / 22 closed | **20 / 6** (26 children) | +8 closed; +4 children added (9900, 9901, 10059, 10060) |
| ATT-9537 (Lean AAA v2) | 11 / 13 closed | **11 / 2** | 0. ATT-9548 (two-week evaluation) is now due, and this audit is an input to it. |
| ATT-232 (Process) | n/a | 108 / 22 | KW49 tickets ATT-10104..10118 live here |

### 1.2 Resolved since 2026-11-29 (Jira `resolved >= 2026-11-29`, parent ATT-9494/9537)
ATT-9502 (M13), ATT-9515 (C-01), ATT-9516 (C-02), ATT-9517 (C-03), ATT-9524 (C-10), ATT-9526 (C-12, see below), ATT-9900 (G-03), ATT-9901 (G-04).

**KW48 audit tickets ATT-9896..ATT-9902: 7/7 Erledigt.** Their effectiveness:

| Ticket | Effective? | Evidence |
| :--- | :--- | :--- |
| ATT-9896 XML bloat | **Yes for new bloat** ✔ | 0 XML added, modified or deleted in the window (`git diff --diff-filter=A/D -- '*.xml'`). Legacy is untouched: 8,665 tracked XMLs, 52,085,246 B (out of scope by design). |
| ATT-9896 `--skip-tests` | **Partial.** Residual loophole, see C49-05 | `skip_tests_blocked` exists only with `--write-bundle` (`tools/auto_gate.py:933-935`). `--advance-jira` without a bundle still advances on PASS (`:1382-1383`, `:1315-1317`). All 102 bundles touched in the window have `run_tests=true`. |
| ATT-9896 Stage 6 | n/a | Its own Stage 6 was `vendor=google model=flash independent=false fallback=none`. That is acceptable for tier-b. |
| ATT-9897 scorecard | Partial | `method_scorecard.jsonl` now persists KW47/48/49, but there are definitional inconsistencies (C49-08) |
| ATT-9898 ceremony app/src guard | Yes, but the guard now produces the false positive tracked by ATT-10117 | `verify_requirement_governance.py:1910-1918` |
| ATT-9899 ISO-week rollups | Yes | QA reports 15/15 KW49 rollups on ATT-9947 |
| ATT-9900 / 9901 | Yes (no regressions observed) | n/a |
| ATT-9902 provenance / scoped retro check | Mechanism yes, enforcement no | The quota probe only warns (`jira_util.py:3294-3299`). The scoped retro check is fail-fast (C49-01). |

### 1.3 Still open from earlier audits
- **ATT-9525 (C-11, commit authorship/trailers): STILL OPEN**, Jira status `Implementation`, unassigned.
  - No commit and no branch for ATT-9525 exists on any ref (`git log --all | grep ATT-9525` → 0).
  - The last comment (2026-11-27) says it was "reset to Zu erledigen", so the Jira status contradicts the ticket's own history (observation O-01).
  - Window measurement: **192/192 commits authored "Rainer Blind <rainer.blind@gmail.com>"**. 103/177 non-merge commits carry trailers, and all 103 say `Agent-Model: flash`, including tickets whose tier-a/Neon work used other models. 0 shifted-trailer patterns found. 10/177 commit subjects have no ATT key (`chore(baseline): record manifest …`, e.g. `b126ec1c`, `7385e26f`, `6fdf52ee`, `62854f41`, `ed62d048`, `4aa6bea3`, `8dc92d9a`, `c35e7475`, `18e3200a`, `ec829e2a`).
- **ATT-9526 (C-12, Strava/Dropbox rotation): CLOSED administratively on 2026-12-04. The credentials are NOT rotated.**
  - AC #1/#2 (the actual rotation) were split into **ATT-10059 (Strava)** and **ATT-10060 (Dropbox)**. Both are `Zu erledigen`.
  - The split comment says they were "routed to Bereit für PO Abnahme (453)".
  - RISK-012 is due 2026-12-20, after the planned V5.0.0 rc1 (2026-12-13).
  - ATT-9526 itself shows "FixVersion missing on completed issue" (scope extension S-03).
- Other open ATT-9494 items: ATT-9518 (C-04), ATT-9521 (C-07), ATT-9522 (C-08). None changed in the window.

### 1.4 KW49 tickets ATT-10104..ATT-10117
All are open (`Zu erledigen`) except ATT-10110 (`Final Review (Human)`). ATT-10118 (`Final Review (Human)`) is the full-suite pillar.
- ATT-10104..10108 come from the QA sample (Q49-01..09).
- ATT-10111..10116 come from the banalservice code review.
- ATT-10117 covers the ceremony-key false positive.
- ATT-10109 is the Reddit template.

**Deduplication rule used below:** a finding gets a C49 ID only if no open ticket in ATT-9494, ATT-9537, ATT-232, ATT-9896..9902 or ATT-10104..10117 covers its root cause or its acceptance criteria. I read the description text of ATT-10105, 10106, 10108 and 10117, and searched Jira text for each finding's key terms (results listed per finding).

---

## 2. Lean AAA v2 process and VDA compliance (`.agents/rules/aspice_governance.md` v1.0.34)

- **Rule version:** v1.0.34 confirmed (L4). It is still `Status: Reviewed / Approver: Pending PO Sign-Off` (L5-6), so the binding rulebook is not PO-approved. 8 window commits changed it.
- **Retired gates (not flagged, per instruction):** 0 Gate 1/2/4/5 subtasks in the window. `gate_1/2/4/5.ftpr_percent` is null in 20/20 `process_metrics.jsonl` rows. tier-b/tier-c go auto_gate → Final Review (Agent).
- **Tier-a Gate 3:** 41/41 tier-a tickets with Stage 6 provenance since 11-29 have an `[Impl-Plan]` subtask in Erledigt. Each has an Agent 2 PASS dated before the first `[auto-gate:` comment.
  - Gate 3 FTPR in the window is **11/73 = 15.1%** (process_metrics rows 53-72; 0.0% in 12/20 rows).
  - The scorecard KW49 Gate 3 revision rate is **87.04% (47/54)**, up from 61.54% in KW48.
  - Gate 3 is working as a filter, but the plans arriving at it are low quality. This is input for ATT-9548.
  - Caveat: squash commits hide whether Gate 3 passed before the first code edit.
- **Stage 6 provenance** (my own extraction from Jira for all 49 `labels = tier-a` tickets resolved since 2026-11-29; raw data in `/tmp/att10050_prov.txt`):
  - All 49 carry a `[STAGE6-PROVENANCE]` tag.
  - **13/49 (26.5%) are Anthropic** (`claude-sonnet-5-5-high`, independent=true): ATT-9817, 9827, 9834, 9837, 9854, 9855, 9856, 9857, 9859, 9860, 9880, 9893, 9903.
  - **36/49 (73.5%) are same-vendor Gemini 4 Neon High**, all honestly tagged `independent=false`. The process sub-audit found every tier-a Stage 6 after 2026-11-30 15:00 to be Gemini (31/31).
  - **0/36 fallbacks use the only Rule 3.3-sanctioned reason `claude_quota_exhausted`.** The reasons used: 26× `anthropic_upstream_unresponsive*`, 8× `anthropic_upstream_outage*`, 2× `claude_upstream_outage`.
  - 11/36 have no `quota_probe`. Only 1/36 has `conv_id`/`plan_model`, and that one is `M532`.
  - Where present, probes typically read `claude-sonnet-5-5-high=100%`, which does not meet the "quota verified 0%" precondition.
  - Scorecard independence trend: KW48 18.7% → KW49 16.3%, i.e. worse.
  - **Already tracked by ATT-10105 (Q49-01/02). Not re-raised.** See scope extension S-01 for gaps in ATT-10105's scope.
- **FTPR and escapes:**
  - Process escapes: 1 in KW49 (ATT-9958, Detekt issues from ATT-9895) vs 3 in KW48.
  - Field escapes: 0.
  - Stage 6 bounce rate: 51.2% (63/123) vs 47.1% in KW48.
  - Gate 6 FTPR: 75/152 = 49.3%.
  - `accepted_with_bug_escape` (2) disagrees with `field_escape_bugs_count` (0) (C49-08).
- **PO sessions:**
  - `po_sessions.jsonl` still has exactly 1 record (KW47, APPROVED, 10 min).
  - `python3 tools/po_weekly_session.py check-deviations --json` → `count: 1`, `2026-KW48 NOT_PERFORMED (missing weekly record)`. KW49 is not yet due.
  - **Tracked by ATT-10108 (Q49-08). Not re-raised.**
  - Over the last 3 Schichten, `process_metrics` shows 0 PO acceptances (human_acceptance 0.0).
- **V5.0.0** (`docs/releases/V5.0.0/`, untouched since `c720baee`, 2026-11-27): **BLOCKED.**
  - SYS.5: 8/8 SYS-VRF OPEN.
  - Unit tests: 0/0 [FAIL] (JUnit zip missing).
  - SYS.4: 6/6 PASS, but bound to `d4858b88`, not to an RC.
  - No V5 tags exist. Plan: rc1 2026-12-13, GA 2026-12-28.
  - Credential rotation (ATT-10059/10060) is open.

### 2.1 Capability Level delta matrix (vs 2026-11-28 reconciled)

| Process | 2026-11-28 | 2026-12-05 | Direction | Key KW49 evidence |
| :--- | :--- | :--- | :--- | :--- |
| SYS.2 / SYS.3 | CL1 | CL1 | → | 21/21 SYSREQs. SYSREQ-linked 496/517 (95.94%) vs 464/485. ATT-9521 is open. |
| SYS.4 | CL1 candidate | CL1 candidate | → | No RC re-run. V5 dir untouched. |
| SYS.5 | CL0 | CL0 | → | 0/8 Pixel 10 sessions |
| SWE.1 | CL1 | CL1 (weakened) | ↓ | A [Verified] REQ (REQ-STB-019) was silently modified without archaeology or version bump (C49-02). ATT-9522 is open. |
| SWE.2 | CL1 | CL1 | → | Rule/skill drift (C49-06) |
| SWE.3 | CL1 | CL1 | → | Detekt baseline 9,153 → 8,168. Dual-vendor code review now covers 2/14 rows (23.3% LoC). 6 Claude findings have no ticket (C49-10). |
| SWE.4 | CL1 | CL1 (strengthened, with integrity gaps) | ↑ / ~ | Kover recovered: 89.34% line / 69.67% branch vs an invalid 40.2/29.13. Tests 9,762/9,762 (+956). 0 new XML bloat. But the baseline commit binding is broken (C49-03), method linkage is flat at 376/1,469 = 25.6%, and the verifier masks failures (C49-01). |
| SWE.5 | CL0 / CL1 candidate | CL0 / CL1 candidate | → | Sweep scope regressed to the Start screen only. No API < 31 AVD. 18/18 instrumented tests not machine-evidenced (C49-11). |
| SWE.6 | CL0 | CL0 | → | Group B 7/7 PENDING MANUAL (unchanged). NFR-005/008 evidence honesty (C49-04). V5 unit-test zip 0/0. |
| MAN.3 / MAN.5 | CL0 | CL0 (improved) | ↗ | ATT-9524 closed: release_plan.md has milestones. Risk register maintained. But the KW48 PO session is missing, `human_po_minutes` is null, and RISK-012 is due after rc1. |
| SUP.1 | CL0 | CL0 (mixed) | ~ | ATT-9517 closed. The QA sample is hash-verifiable (A1), but the sample is 2/115 tickets and the reviewer is M402 (not tool-mapped). Tier-a second-vendor rate is 16.3%, with 0/36 sanctioned fallbacks. |
| SUP.8 | CL1 | CL1 | ↗ | XML bloat stopped. But 84.7 MB of PNG blobs entered in one week (C49-07). Authorship is 192/192 human (ATT-9525). 10 un-keyed manifest commits. |
| SUP.9 | CL1 | CL1 | → | 1 process escape (ATT-9958), 0 field escapes. ATT-9516 closed. |
| SUP.10 | CL1 | CL1 | → | 3 tier escalations, 0 downgrades, 0 `po_override` (tier_changes.jsonl, 78 rows). PO acceptances stalled in the last 3 Schichten. Governance rule is not PO-approved. |

**Overall: CL2 NOT ATTAINED. V5.0.0 BLOCKED.** This is unchanged from KW48.

---

## 3. Cross-check of the KW49 weekly governance pillars

### 3.1 Weekly second-vendor QA sample (`weekly_qa_2026_KW49.md`, ATT-10085)
- ✔ **Provenance is hash-verifiable.** SHA-256 of Claude's planner response in `brain/71cd45cc…/transcript_full.jsonl` = `a42c795f20b8…`, matching qa:4. Only the banner (qa:3-5) and the filing table (qa:154-166) were added.
- **Self-contradiction:** the Gemini-written banner (qa:4) says "independent=true, verified". Claude's own row (qa:11) says "UNVERIFIED BY TOOLING". The fix is tracked in ATT-10105 AC1.
- **Sample is thin:** 2/115 tickets (≈1.7%). tier-c is never sampled. The picks were supplied by the brief (seed `2026120549`), so the reviewer did not choose the sample. → Recommendation R-04 (no ticket needed beyond the ATT-9548 evaluation).
- **Q49-01..09** → ATT-10104..10108. I independently confirmed Q49-01 (above) and Q49-08 (above). I also confirmed Q49-03 is latent: the window-scoped run still reports 3 missing manifests (ATT-10050, ATT-10089, ATT-10094), from chore(metrics) commits `43499b25` and `0606a14f`. The default run passes only because `0606a14f` is now in `develop`.
- **QA observations raised but not ticketed:**
  - (a) Stage 1–3 back-fill timing: see C49-13.
  - (b) `customfield_10206` empty on closed tickets.
  - (c) Stage 6 emulator screenshots exist only in `/tmp`.
  - (d) [Verified] status survives Major Stage 6 bounces.
  - (e) PO acceptance comment is boilerplate.
  - (f) ATT-9939 doc drift ("13 @Tst" written vs 16 actual).
  - (g) The method-linkage regex misses camelCase `_tstWko041_3` names.
  - (b)–(g) are low severity; they are listed in R-05 for the Wochen Retro (ATT-9947), and I deliberately did not issue C49 IDs for them.

### 3.2 Weekly full test suite and Kover (`weekly_2026_KW49.md`/`.json`, ATT-10118)
- **Totals agree between md and json:** 9,762 tests / 9,762 pass / 0 fail / 0 skip, 5,953.6 s, 1,520 classes. KW48 was 8,806.
- **Kover recovered from the KW48 OOM:**
  - Line 89.34% / branch 69.67%.
  - Critical Filters 87.56/70.63 and Sensors 88.51/68.69 (PASS against 70/50 floors).
  - The JSON carries `error_log.is_oom=false`.
  - Instruction and scenario coverage are not reported.
  - KW48 evidence was never annotated INVALID (C49-12).
- ✔ **Commit binding is broken (C49-03).** JSON/md `commit = dd707a1f` (16:12, a `chore(po-review)` commit).
  - The ControlTrackingViewModel fix and the 31 lint fixes are in `bef2045a` (19:07, parent `dd707a1f`). `git branch -a --contains bef2045a` returns nothing, so that commit is dangling.
  - The fixes reached the sprint line only via squash `d1525000`.
  - md §5.4 (l.147) admits "Initial full run had `1` failure". That was a real leak, fixed in production code, and only a targeted re-run followed.
  - `git diff --stat dd707a1f d1525000 -- app/src` → **82 files, +3,124/−808**, including ATT-10096 (`f2f6d3be`) and ATT-10031 (`41cef85c`). The full suite never ran against the shipped HEAD.
- **@Tst method-level linkage** (verifier output, ✔):
  - 376/1,469 = 25.6% linked; 346 passing; **30 "pending baseline rerun" even right after a full run**.
  - 22 doc-lint-only; 1,071 legacy.
  - md:37 omits the 30, so its parts sum to 1,439 ≠ 1,469.
  - Net change across the week: +2 linked, −2 legacy, i.e. stalled. Burn-down is tracked by ATT-10106 AC3.
- **Static analysis:**
  - Detekt baseline 9,153 → 8,168, but the ceiling constant is still 9,153 (`tools/check_static_analysis_baselines.py:26`).
  - Lint 216 → 216 (0 vs a target of −20 per sprint); PMD 62 → 62 (C49-09).
- **NFR honesty:**
  - Group B: 7/7 PENDING MANUAL, honestly labelled, but unchanged and with no Jira key.
  - Group A: NFR-005 and NFR-008 are misrepresented as measured passes (C49-04).

### 3.3 Weekly code review (`2026-12-05_dual_vendor_code_review.md`, ATT-10088) and `coverage_matrix.md`
- ✔ Claude participated (conv `96ee9e55`, hash `b6f6bff150e8…` matches cr:15). The `AUDITED_GEMINI_ONLY` path (ATT-10095) was **not** used.
- Findings: Gemini 21 (3 Critical), Claude 32 (0 Critical). Filed as ATT-10111..10116.
- **Gaps:**
  - The severity conflict on G-14 (CyclingPowerMetricsDevice) was not adjudicated.
  - "Consensus 6/7" (cr:153) is inflated: some rows pair different defects in the same theme.
  - **6 Claude findings map to no ticket:** ERR-04, ERR-07, RES-03, RES-04, ARC-06, ARC-07 (C49-10).
  - 2 test failures were dismissed with no ticket (cr:121). See S-02 (extend ATT-10107).
- **Coverage matrix:**
  - 2/14 rows audited by both vendors: 14.3% of rows, 23.3% of production LoC (92,252 / 396,521).
  - The ui/* rows overlap.
  - About 18 packages are unrepresented, e.g. `migration/` (13.7k LoC), `settings/`, `routes/`, `monetization`.
  - → S-04 (extend ATT-10094).

### 3.4 Weekly emulator sweep (`2026-12-05_sweep.md`, ATT-10084)
- ✔ The evidence is real: 12 unique PNGs in `docs/engineering/emulator_sweeps/img/2026-12-05/`, hashed in the ATT-10084 manifest, none duplicated from KW48.
- **Only the Start screen was exercised:** 3 AVDs (API 31/35/36) plus 9 locales. KW48 had 28 PNGs incl. drawer/HRV/settings/zones.
- **No AVD below API 31**, despite `minSdk 26` and Critical G-16 (BLE `BLUETOOTH_CONNECT` on API 26–30).
- The "18/18 connectedDebugAndroidTest" claim is not machine-evidenced: the ATT-10084 `junit_summary.json` has `tests=0`.
- The sweep base `0606a14f` predates ATT-10053, ATT-10096 and ATT-10031.
- Failures were dismissed as environment problems with no ticket (C49-11).

---

## 4. Traceability and scoped retro-allowlist verification

| Run | Result | Assessment |
| :--- | :--- | :--- |
| `python3 tools/verify_requirement_governance.py` (default `--base-ref develop`) | **exit 0**, 24 PASS lines, 33 s | **Vacuous for a weekly audit.** `develop..HEAD` is only **8 commits**: "3 ceremony commits", "20 commits hygiene", "5 tickets evidence". Substantive global checks pass: shard parity, 31 shards ≤ 4,000 lines, 0 code orphans across 3,133 files, SYS→SWE 21/21. |
| `… --check-retro-allowlist --base-ref 7d5f2b32…` | **exit 1** | One error: `86be7e47` (ATT-10029, real product code). It was falsely classified as a ceremony ticket because `552f4ee1 chore(baseline): ATT-10029 revert REQ-REV-026…` matches the scrape regex at `:1873-1878`. **False positive, tracked by ATT-10117.** The scan then **stops at the first failing commit** (`:2042-2043`). |
| `… --base-ref 7d5f2b32…` (no flag; my extra run) | **exit 1** at the retro step | `verify_governance()` short-circuits (`:8510-8548`), so headers, conflict markers, commit hygiene, evidence bundles, SensorType Javadoc and REQ-archaeology **never execute**. |
| My independent non-fail-fast replay (imports the verifier's own functions read-only; scripts in my scratch dir) | Retro: 192 revs, **59 ceremony-keyed commits evaluated (15 `chore(ceremony2)`), 58 PASS, 1 FAIL (the ATT-10117 FP)**. Masked checks: **work-product headers FAIL** (`req_process_stability_part1.md` changed without a version bump, 1.0.5 → 1.0.5, REQ-PRO-120.2). **Evidence bundles FAIL** (3 missing manifests; tracked by ATT-10104). Commit hygiene PASS (177 commits). SensorType Javadoc PASS (71). | No genuine Rule 2.7 violation in KW49. **But one real, untracked REQ-PRO-120.2 violation was hidden by the short-circuit** (C49-01, C49-02). |
| REQ-archaeology scan over the window (`parse_diff_requirements`) | 18 modified REQs, 45 added, 0 deleted | It **missed** the normative edit to `REQ-STB-019.2` [Verified] in `334ce444` (ATT-9938) (C49-02). |

**Blind spots:**
1. Fail-fast at both levels.
2. The default base is `develop`, which makes a weekly run vacuous.
3. Ceremony keys are scraped from `git log -n 250` relative to HEAD, so the result depends on the branch and on history depth (`:1864-1866`). 128 keys at this HEAD.
4. Body edits to a REQ more than 3 lines below its heading are invisible to archaeology.
5. The weekly baseline JSON is not hash-bound (C49-03).

---

## 5. Net-new findings

| ID | Sev | Process | Finding | Evidence | Dedup check |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **C49-01** | Major | SUP.1 / SWE.4 / SUP.8 | **The governance verifier masks failures.** `verify_governance()` returns on the first failing check (`tools/verify_requirement_governance.py:8510-8548`). `verify_retro_write_allowlist()` returns on the first failing commit (`:2042-2043`). One tracked false positive (ATT-10117) therefore hides all later checks and commits. The default `--base-ref develop` covers only 8 commits. | Window run exit 1 at `86be7e47`. My un-masked replay found a hidden real REQ-PRO-120.2 failure and 3 manifest errors. | ATT-10104 and ATT-10117 fix specific false positives, not the aggregation. ATT-9902 (closed) added the scoped flag only. Jira text search for "fail-fast", "short-circuit" and "verify_governance abort" found nothing relevant (ATT-9947 hit is about worktree aborts). **Net-new.** |
| **C49-02** | Major | SWE.1 / SUP.10 | **A [Verified] requirement was modified without archaeology or a version bump, and the parser is blind to it.** `334ce444` (ATT-9938) changed REQ-STB-019.2 normative SHALL text (`checkSensorBatteryOnStart` → `OnLaunch`, `Dispatchers.IO` → `ioDispatcher`) in `docs/requirements/req_process_stability_part1.md` (~l.2086). The header stayed v1.0.5. `parse_diff_requirements` attributes lines only through the hunk header or a `###` heading within 3 context lines, so the edit went undetected. | `git diff 7d5f2b32 d1525000 -- docs/requirements/req_process_stability_part1.md`; masked header check; parser output (18 modified REQs, REQ-STB-019 absent) | Jira text search for "parse_diff_requirements", "REQ-PRO-120.2" and "Version bump" found no open ticket. ATT-9522 restructures the spec but does not cover the parser. **Net-new.** |
| **C49-03** | Major | SWE.4 / SUP.8 | **The weekly baseline is not bound to the code that was tested or shipped.** The JSON says `commit dd707a1f`. The tested tree contained uncommitted fixes, later committed as dangling `bef2045a`. The initial full run had 1 failure, after which only a targeted re-run was done, yet the headline is "0 failures". 82 `app/src` files changed between `dd707a1f` and `d1525000` (ATT-10096, ATT-10031) were never exercised. `weekly_2026_KW49.json` appears in no SHA-256 manifest, and reuse from ATT-10118 is not disclosed. | json `commit`; md l.4 and l.147; `git branch -a --contains bef2045a` → none; `git diff --stat dd707a1f d1525000 -- app/src` | ATT-10106 covers Python result capture in baselines. ATT-10107 covers the flake register for one test. Neither covers commit binding, dirty-tree detection or a post-integration rerun. **Net-new.** |
| **C49-04** | Medium | SWE.6 | **NFR evidence misrepresents two Group A results.** NFR-005 publishes budget "< 40 MB (total ≤ 150 MB)" as PASS while measuring 356.7 MB total. The test swaps the ceiling to baseline+40 MB when baseline > 110 MB (`MeasuredNfrBenchmarkTest.kt:906`) and clamps delta at ≥ 0 (`:901`), so the 150 MB clause is never tested. NFR-008 = 3500 ms is an `assertEquals` on `WATCHDOG_TIMEOUT_MS` (`:1039-1040`) with 1 iteration of virtual time. That checks a constant, not a measurement. | `weekly_2026_KW49.json` `nfr_verification` | Jira text search for "NFR-005" and "NFR-008" found nothing open. **Net-new.** |
| **C49-05** | Medium | SWE.4 / SUP.1 | **auto_gate still has a test-skip loophole.** `--skip-tests --advance-jira` without `--write-bundle` gives `skip_tests_blocked=False`, the test check reports "Skipped (--skip-tests)" as passed, and tier-b/c tickets move to Final Review (Agent) (`tools/auto_gate.py:933-935, 992, 1006-1013, 1315-1317, 1382-1383`). `--tier` is a self-declared CLI argument (`:1325`, default tier-b), never cross-checked against Jira `customfield_10206`. Downstream bundle-existence enforcement mitigates this only when the verifier is not masked (C49-01). | Code read | ATT-9896 (closed) intended to block this and covered only the `--write-bundle` path. No open ticket. **Net-new residual of a closed ticket.** |
| **C49-06** | Medium | SWE.2 / SUP.1 (process definition) | **Rule and skill contradictions on reviewer routing.** `aspice_governance.md` Rule 7.1 table (L75) assigns Stage 6 to Flash/Pro and omits Claude for tier-a, contradicting Rule 3.3 (L48) in the same file. `stage5-verification/SKILL.md:69` repeats Flash/Pro. `stage3-impl-plan/SKILL.md:49` makes the tier-a Gate 3 reviewer `subagent_flash`, contrary to Rules 7.1/7.2 (Pro for high-risk work). Bounce escalation reads "2–5" (Rule 3.3, stage6 L16) vs "2–3" (Rule 7.1/7.2). Rule 8.4 (L91) and `stage5 SKILL:45` still say bundles "archive JUnit XML", which has been false since ATT-9896. | Line citations above | ATT-10108 covers Rule 2.7 text only. ATT-6187 is a generic "single handbook" consolidation that does not enumerate these. **Net-new.** Link as Relates → ATT-6187. |
| **C49-07** | Minor | SUP.8 | **Evidence bloat moved from XML to PNG.** 357 PNG blob writes = 84,701,354 B entered history in the window (75.5 MB under `test_evidence/`), with no size cap or compression. The largest is 1.85 MB (`tickets/ATT-10019/screenshots/04_general_map_light.png`). 52.1 MB of legacy XML (8,665 files) remains. Pack size is 1.28 GiB. | `git log --raw` blob sizing; `git count-objects -vH` | Jira text search for "PNG" and "screenshot size" found only product tickets. ATT-9896 is closed and excluded PNGs. **Net-new.** |
| **C49-08** | Minor | MAN.5 / SUP.1 (measurement) | **Metrics contain degenerate or derived values.** In `process_metrics.jsonl` rows 53-72: `swiss_cheese.theoretical_cumulative_escape_prob = 0.0` in 20/20 (retired gates counted as p=0); `gate_4.escape_rate_p == gate_5` in 20/20; `overall_ftpr_percent` equals Gate 3 FTPR (row 72: 0.0 vs end-to-end 68.8). In `method_scorecard.jsonl`, `accepted_with_bug_escape` (6 in KW48, 2 in KW49) disagrees with `field_escape_bugs_count` (0); tier totals ≠ completed tickets (136 vs 114); and the KW49 row was recorded 12-05 14:34, before window end, with `git_ref "HEAD"`. | Metrics files | ATT-9897 (closed) fixed other scorecard bugs. ATT-9548 is an evaluation task, not a fix. **Net-new.** These distort the ATT-9548 evaluation, so fix them before it. |
| **C49-09** | Minor | SWE.3 | **The static-analysis ratchet does not ratchet, and Android Lint has no per-ticket gate.** `DEFAULT_DETEKT_CEILING = 9153` vs an actual baseline of 8,168, i.e. 985 entries of headroom (`tools/check_static_analysis_baselines.py:26`). Lint baseline stays at 216 entries while only 128 warnings are filtered, so ~88 entries are stale. 31 Android Lint errors accumulated on the sprint line unnoticed until the weekly pillar. auto_gate runs only the custom safety linters (`auto_gate.py:1050-1061`), not Android Lint. | Constants, md:135, code review cr:106 | ATT-9891 (closed) did the Detekt burn-down only. Jira text search for "lint errors" found ATT-10118 (pillar, remediated the 31 errors but not the ingress) and ATT-10111 (unrelated). **Net-new (the ingress control and the ratchet).** |
| **C49-10** | Minor | SUP.1 / SWE.3 | **Review findings lack traceability.** 6 Claude findings in the banalservice review map to no ticket: ERR-04 (fail-open `Throwable` in `isFreeTierQuotaRestricted` + 16 empty catches), ERR-07 (ClockDevice tick drift), RES-03, RES-04, ARC-06 (production "not mocked" branch at `ClockDevice.java:365-370`), ARC-07. The G-14 Critical vs Claude "no Critical" conflict was not adjudicated. | `2026-12-05_dual_vendor_code_review.md` cr:89, 142, 153 | ATT-10111..10116 map all Gemini IDs, but not these 6 Claude IDs. **Net-new.** Fix by adding a mapping table or filing the findings (they may be folded into ATT-10115/10116 only with an explicit mapping). |
| **C49-11** | Minor | SWE.5 | **Emulator sweep coverage regressed and is partly unevidenced.** Only the Start screen (KW48 covered 28 screens/states). No AVD at API 26–30, despite `minSdk 26` and G-16. The 18/18 instrumented result has no hashed JUnit (`ATT-10084 junit_summary.json tests=0`). The base predates 3 same-day merges. Failures were dismissed with no ticket. | `2026-12-05_sweep.md`; manifest | Jira text search for "API 26" found only ATT-10111 (the product fix, not sweep coverage). **Net-new.** |
| **C49-12** | Minor | SWE.4 / SUP.8 | **KW48 evidence was never corrected.** `weekly_2026_KW48.md`/`.json` still present 40.2%/29.13% as "Measured", with 0 hits for "INVALID", "OOM" or "ATT-9890". The only commit touching the file is `8b99cc5f`, despite KW48 scope extension E-02 → ATT-9890, now closed. | grep / git log | ATT-9890 is closed without the annotation. **Net-new residual.** |
| **C49-13** | Minor | SWE.1-3 (Rule 2.4 chronology) | **Stage 1–3 deliverables are apparently back-filled** (transitions stamped ~1 s apart; qa:43, qa:70; recurrence of kw48:66). The QA report explicitly filed no ticket. *I did not re-measure the transition timestamps; this finding rests on QA evidence.* | `weekly_qa_2026_KW49.md` | Not in ATT-10104..10108. **Net-new (QA-raised, unticketed).** |

### 5.1 Scope extensions to existing tickets (no new tickets; avoids duplicates)
- **S-01 → ATT-10105:**
  - The AC4 retro-review list names 5 tickets; it should cover all 36 same-vendor tier-a Stage 6 verdicts since 11-29 (31 since 11-30 15:00).
  - Stalled probe conversations were reused as "evidence" across several tickets, hours apart: `bcce9057` → ATT-6291/10010/10056; `a4785a19` → 10008/10011/10046; `c04c95e8` → 10006/10053; `5ee10752` → 9954/9989/9990; `f1d5ae27` → 10007/10034; `e91b05a0` → 10035/10052; `f027be38` → 10014/10015. Require one fresh probe per verdict.
  - A tier-c 3-SP ticket is under-scoped for a Major control failure; re-tier it.
  - AC2 proposes to sanction `anthropic_upstream_outage`. That is a PO decision and must not be retroactive.
- **S-02 → ATT-10107:** add `TrackerServiceErtsFinalizationTest`, `ElevationSmoothingMathTest.testHighDensityBenchmark_10000Points` (56 ms vs 50 ms, cr:121) and the weekly first-run `ControlTrackingViewModelTest` failure to `flake_register.jsonl`.
- **S-03 → ATT-10108:** ATT-9526 is also Erledigt without a FixVersion.
- **S-04 → ATT-10094:** the ui/tracking, ui/aftermath and ui/settings rows overlap (all point to `trainingtracker/ui/`, 209,906 LoC), and about 18 packages are missing.
- **S-05 → ATT-10110 (in Final Review (Human)):** Rule 1.4 has no exemption for the Rule 2.2 `chore(baseline): record manifest` commits, 10 of which have no ATT key in the window. Amend before acceptance.
- **S-06 → ATT-10111:** the NewApi item at `PolarOnlineStreamingBridge.kt:629` was meanwhile `@SuppressLint`-ed by ATT-10118 (gated at `:593`). Refresh the scope.

### 5.2 Observations (no ticket)
- **O-01:** ATT-9525's Jira status `Implementation` (unassigned, no branch or commits) contradicts its last comment ("reset to Zu erledigen"). Correct the status on the ticket itself.
- **O-02:** ATT-10059 and ATT-10060 are Jira status `Zu erledigen`, while the split comment says "routed to 453". Confirm their board placement.
- **O-03:** `tier_changes.jsonl` has 29/78 entries with `actor_role=agent1`, while Rule 8.3 says `set-tier --as coordinator`. 0 downgrades, so there is no integrity breach.

---

## 6. Recommendations (priority order)
1. **R-01 (C49-01/02):** Make the verifier collect all results with no short-circuit, and add a `--weekly` mode that defaults to the ISO-week start SHA. Fix REQ attribution to walk back to the nearest `### REQ-` heading in the working-tree file, not just the 3 diff context lines. Then audit the remaining 18 modified REQs in the window for archaeology, and open a corrective bump for `req_process_stability_part1.md` under ATT-9938's follow-up.
2. **R-02 (C49-03):** The weekly baseline must refuse a dirty tree, record `git rev-parse HEAD` after all commits, run on the integrated sprint tip after the last product merge, record first-run failures in the JSON, and be hashed into the pillar manifest.
3. **R-03 (C49-04):** Publish the effective ceiling actually applied for NFR-005 (or run it in a clean process). Reclassify NFR-008 as "design-constant check", or measure wall-clock failover.
4. **R-04 (SUP.1):** Raise the QA sample to ≥ 5% of tickets, stratified by tier, with tier-c included, chosen by a reproducible seeded algorithm the reviewer can see.
5. **R-05 (Wochen Retro ATT-9947):** Triage QA observations (b)–(g) from §3.1.
6. **R-06:** Close the C49-05 loophole (block `--advance-jira` with `--skip-tests` when prod/test files changed; derive the tier from Jira). Resolve the C49-06 contradictions in one pass, alongside ATT-10108.
7. **R-07:** Before V5.0.0 rc1 (2026-12-13): ATT-10059/10060 rotation (RISK-012), ATT-10105 retro reviews, and SYS.5 sessions.

---

## 7. Limitations
- I re-ran no Gradle, Kover or emulator jobs. Test, coverage and sweep numbers are taken from the committed artifacts.
- Jira counts depend on labels and the custom tier field. I counted 49 tier-a tickets via `labels = tier-a AND resolved >= 2026-11-29`; the process sub-audit counted 41 by Stage 6 timestamp ≥ 11-29. Both are reported with their definitions.
- C49-13 rests on QA evidence that I did not re-measure.
- The M402 vendor identity is unverified by tooling (§0).
