# ASPICE 4.0 KW48 Delta Audit — Second-Vendor Pass (ATT-9783)

**Document ID**: `DOC-AUD-20261128-C`  
**Version**: 1.0.0  
**Status**: Draft  
**Approver**: Pending PO Sign-Off  

> [!NOTE]
> **Coordinator-Verified Second-Vendor Runtime Provenance (`ATT-8426`)**: Conversation `f171fa2a-a108-4b3e-9310-22eee7774ef9` was spawned via `agentapi new-conversation --model=claude-sonnet-5-5-high` and verified by the Schicht Coordinator to execute on runtime model enum **`planModel == MODEL_PLACEHOLDER_M405`** (Anthropic Claude Sonnet 5.5 High — identical to verified Claude Stage 6 `ATT-9880` `3873eca0-2cd9-4c73-a694-2e14c2f9fef3` and distinct from Google Gemini 4 Neon High `MODEL_PLACEHOLDER_M532`). Claude's original §0 self-check noting `requestedModel: null` and all findings/verdicts below are preserved verbatim without alteration.


| Field | Value |
|---|---|
| **Audit ID** | `ATT-9783-CLAUDE-KW48` (deliverable 1 of 2; companion: `/tmp/att9783_claude_weekly_qa_2026_KW48.md`) |
| **Date / Week** | 2026-11-29 / 2026-KW48 (window 2026-11-23 .. 2026-11-29) |
| **Vendor / Model (as assigned in the dispatch brief)** | Anthropic / `claude-sonnet-5-5-high` |
| **Provenance attestation (`ATT-8426`)** | **UNVERIFIED — see §0.** |
| **Audited baseline** | branch `sprint/2026-11-29_01_Früh` @ `dbb6400e` (read-only; `develop` used for KW48 line statistics) |
| **Governing rules** | `.agents/rules/aspice_governance.md` v1.0.24 (Lean AAA v2), `REQ-PRO-096`, `Rule 3.5`, `ATT-9546` |
| **Prior baselines** | `docs/engineering/aspice_audits/2026-11-21_dual_vendor_aspice_audit.md`, `.../2026-11-21_claude_aspice_audit.md` |
| **Method** | Read-only: `jira_util.py show/search`, `git log/show/diff`, `verify_requirement_governance.py`, `method_scorecard.py --no-jira` (no `--record`, no `--post`), file inspection. No git mutation, no Jira write, no ticket creation. |

## 0. Provenance caveat (`ATT-8426` Claude Non-Simulation Protocol)

The brief names this auditor as Anthropic `claude-sonnet-5-5-high`. The executing runtime cannot independently prove that. `agentapi get-conversation-metadata f171fa2a-a108-4b3e-9310-22eee7774ef9` returns `requestedModel: null` and `planModel: MODEL_PLACEHOLDER_M405` (no pinned model). Per `ATT-8426` the Coordinator/Lane 1 Author SHALL verify the model pin before counting this report as independent second-vendor evidence. If the pin cannot be verified, label this report `PENDING / EXTERNAL HANDOFF REQUIRED` for the second-vendor status. The factual findings below are tool-verifiable and stand regardless of the vendor label.

## 1. Executive summary

* **Lean AAA v2 is operating and mostly conformant.** All 19 KW48 `tier-a` tickets have an `Erledigt` Gate 3 (`Impl-Plan`) subtask and a Stage 6 PASS with a controlled `[STAGE6-PROVENANCE]` tag. 64 of 66 completed KW48 tickets carry a SHA-256-verifiable evidence bundle.
* **Second-vendor Stage 6 has been real only since 2026-11-28.** 6 of 19 tier-a reviews (31.6%) are independent Anthropic. The other 13 (68.4%) are Gemini fallback tagged `claude_quota_exhausted`. The tag is agent-attested only (N-05).
* **Remediation since 2026-11-21 is 12 of 22 `ATT-9494` children Erledigt (54.5%).** Open: `ATT-9502` (M13) and C-01..C-04, C-07, C-08, C-10, C-11, C-12. `ATT-9526` (C-12, exposed Strava/Dropbox credentials, human action) is still untouched after 8 days.
* **Five genuinely new findings (N-01..N-05, no duplicates).** N-01 is evidence-bundle line churn (54.1% of all lines added in KW48). N-02 is evidence-bundle controls that check integrity but not provenance or existence. N-03 is a missing post-squash integration check, with a gate-less fix-up commit. N-04 is weekly rollups routed to the closed KW47 ticket. N-05 is the unverifiable Stage 6 fallback attestation. Three further items extend existing tickets (§6).
* **Traceability is green.** `verify_requirement_governance.py` is 100% PASS (SYS↔SWE 21/21 SYSREQs, REQ↔TST bidirectional, 0 orphans). The weekly full suite is 8,806/8,806 PASS, but the Kover section is invalid (OOM) and is published without a caveat (§5).

## 2. Lean AAA v2 tailoring compliance (`ATT-9537`)

Retired Gate 1/2/4/5 prose subtasks are **not** flagged, per the brief.

### 2.1 Tier-A Gate 3 and Stage 6 provenance (all KW48 `tier-a` tickets)

| Ticket | Gate 3 subtask | Stage 6 provenance | Bounces | Verdict |
|---|---|---|---|---|
| ATT-9748..9753 (6) | Erledigt | google `gemini-4-neon-high`, fallback=`claude_quota_exhausted` | 9752: 1 | PASS (fallback) |
| ATT-9770, 9778 | Erledigt | google fallback | 1 each | PASS (fallback) |
| ATT-9785..9789 (5) | Erledigt | google fallback | 9787, 9788, 9789: 1 | PASS (fallback) |
| ATT-9814 | Erledigt | **anthropic** `claude-sonnet-5-5-high`, independent=true | 1 | PASS |
| ATT-9817 | ATT-9832 Erledigt | **anthropic** | 1 | PASS (§ QA file) |
| ATT-9827 | ATT-9868 Erledigt | **anthropic** | 1 | PASS |
| ATT-9834 | ATT-9885 Erledigt | **anthropic** | 0 | PASS |
| ATT-9857 | ATT-9887 Erledigt | **anthropic** | 0 | PASS |
| ATT-9880 | ATT-9884 Erledigt | **anthropic** | 1 | PASS |

* **Gate 3 enforcement: PASS (19/19).** The ATT-9817 code lock was verified against git. The plan commit `908a9c64` was at 10:54, Gate 3 REVISION at 10:59, Rev 2 `c73c9ebb` at 11:03, and PASS at 11:05:48. The first `app/src` commit `34d72ce9` was at 13:32.
* **Stage 6 role separation (`REQ-PRO-107.1`): PASS.** Every verdict is posted by `Agent 2 (Reviewer)`, distinct from the `Agent 1 (Implementer)` author. The provenance field `author_vendor=google` is present everywhere.
* **Independence ratio: 6/19 = 31.6%.** The fallback is a documented, tagged mode under `ATT-9546` (not a non-conformance). It is not independently verifiable, and the PO flagged it on `ATT-9740` on 2026-11-27 19:35 (*"…reviews have never been done with a claude model"*). See **N-05**.
* **Early H2 signal (n is tiny).** Stage 6 bounce rate on tier-a is 4/6 (67%) for Claude and 6/13 (46%) for fallback. Claude reviews found classes the automated gates do not cover: added-line Detekt violations (ATT-9817 D1), a `TrackingViewModel` init race (R1), and a swallowed `CancellationException` (R3).

### 2.2 `auto_gate.py` SHA-256 evidence bundles (`ATT-9544`)

* **Coverage: 64/66 done KW48 tickets (≥ `ATT-9741`).** The missing two are `ATT-9828` and `ATT-9829`, both weekly-pillar `tier-c` tickets. See **N-02**.
* `verify_ticket_evidence_bundle()` re-hashed `ATT-9817` (379 files), `ATT-9819` (15) and `ATT-9833` (9): all PASS.
* **Bundle quality is uneven.** ATT-9819's `evidence_summary.json` is not tool-formatted (**N-02**).

### 2.3 Risk-tier integrity (`ATT-9540`)

* The only explicit escalation trail in the 19 inspected tier-a tickets is `ATT-9817` (`tier-b → tier-a`, schema migration, per Rule 8.3). No silent-downgrade evidence was found in comment trails.
* **Limitation:** JQL `labels WAS …` is rejected by Jira (HTTP 400) and `jira_util.py show` does not expose label history, so a true downgrade audit was not possible. The recommended `set-tier` audit log is folded into N-02.
* **Observation (not a finding).** `ATT-9833` is `tier-b` with the rationale "zero DB schema migration". Stage 6 bounced it for exactly a persistence-class defect: auto-saving `INSUFFICIENT_DATA` readings corrupts the 60-day readiness baseline, and dropped Discard/Save SQLite mutations. Rule 8.3 lists "persistence … data loss" under `tier-a`. It was reviewed by Gemini `neon-high`, with no Gate 3 and no second vendor. This is a borderline classification signal for `ATT-9548`, not a silent downgrade. Its tier label was also set by `AI Agent 1 (Implementer)` (changelog 2026-11-28 12:17:43), whereas `ATT-9817` and `ATT-9819` were labelled by `AI Coordinator`. Rule 8.3 expects `set-tier` to be run `--as coordinator`, so for ATT-9833 the author classified the risk of their own work.

### 2.4 Empirical signals toward the 2-week evaluation (`ATT-9548`, window 2026-11-22 → 2026-12-06)

`method_scorecard.py --week 2026-KW48 --no-jira --ref develop` (read-only):

| Hypothesis / metric | KW47 baseline | KW48 measured | Target | Reading |
|---|---:|---:|---:|---|
| H1 prod-code share of added lines | 18.6% | 14.5% | ≥ 25% | **Not met, but confounded (N-01)** |
| H1 commits touching `app/src/main` | 52.3% | 64.7% | ≥ 65% | Essentially met |
| H1 per-ticket doc lines | 13.2% | 2.5% | −50% | **Met** (tier-b/c deliverable shrink works) |
| H2 Stage 6 bounce rate | 34.5% | 47.1% | non-inferior | Reviews still catching defects (no blindness) |
| H2 `process-escape` bugs | 5 | 3 (`ATT-9681`, `ATT-9701`, `ATT-9729`) | ≤ 5/wk | Met |
| H2 "Gates 1–5 revision rate" | 6.16% | 59.38% | n/a | **Metric no longer comparable**: baseline is prose-gate revisions, current counts `auto_gate` FAIL runs. ATT-9817 alone had 9 FAIL runs from rotating, apparently flaky or infrastructure failures before PASS. |
| H3 PO minutes / week | null | **not logged** | 30–60 | `po_sessions.jsonl` has 1 record (KW47, 10 min); KW48 session not yet recorded |
| H3 docs `Approver: Pending PO Sign-Off` | 93 | 85 (grep of `docs/`, `.agents/`) | decreasing | Slow; ATT-9501 promoted 24, rule file edited 10× since |
| Completed tickets / SP | 160 / 313 | 171 / 380 | — | Throughput up |

* `docs/engineering/metrics/method_scorecard.jsonl` **does not exist** (never committed). The scorecard is generated only through `po_weekly_session.py digest`, which depends on a PO session. Without `--record` there is no time series to evaluate H1–H3 on 2026-12-06. This is an input to `ATT-9548` and should be actioned before then (§6, E-03).
* Abort criteria (Field regression / Verification blindness / PO overhead >90 min): none triggered.

## 3. Remediation delta since 2026-11-21 (`ATT-9494`, `ATT-9537`)

Statuses were read live (`jira_util.py search … parent IN (ATT-9494, ATT-9537)`).

| Group | Landed (Erledigt) | Still open |
|---|---|---|
| `ATT-9494` K/M/m (`ATT-9495..9504`) | 9495 K1-R, 9496 K2-R, 9497 K3, 9498 M11, 9499 M14/15, 9500 M16, 9501 M12, 9503 M17, 9504 m2 (9/10) | **9502 M13** (Claude cross-audit completion and overdue `ATT-8313`) |
| `ATT-9494` C-01..C-12 | 9519 C-05, 9520 C-06, 9523 C-09 (3/12) | 9515 C-01, 9516 C-02, 9517 C-03, 9518 C-04, 9521 C-07, 9522 C-08, 9524 C-10, **9525 C-11 (Implementation)**, **9526 C-12** |
| `ATT-9537` (`9538..9547`, `9723`) | 11/11 | **9548** (evaluation, `Zu erledigen`), **9549** (publication, `Zu erledigen`) |

Spot checks of landed fixes:

| Fix | Evidence | Holds? |
|---|---|---|
| `ATT-9520` C-06 SYS.4 on the real APK | `docs/engineering/test_evidence/sys4_integration_results.json`: `executes_android_app: true`, `release_gate: true`, 6/6 PASS, logcat clean, 2026-11-27T13:05Z, `d4858b88` | Yes. The result is bound to a commit that is no longer HEAD; re-run before the V5.0.0 gate. |
| `ATT-9519` C-05 truncated or backticked verdicts | All 19 tier-a Stage 6 verdicts read in full, with complete pros/cons and a recommendation | Yes |
| `ATT-9523` C-09 architecture re-alignment | commit `a71a8965` (2026-11-27). The KW47 PO session held 10 docs at `Reviewed` because of open `ATT-9523` (and 9517/9521/9524) | Landed, but **the held docs are not yet promoted** (§6, E-04) |
| `ATT-9503` M17 PMD, Kover floors, Detekt burn-down | Floors 70/50 are wired. `:app:detekt` is still red repo-wide with 10,094 unbaselined weighted issues (`ATT-9891`) and Kover is unmeasurable (`ATT-9890`) | **Partially effective** (§5) |
| `ATT-9500` M16 baseline manifest guard | `chore(baseline)` manifests are produced per Schicht (e.g. `7549e045`) | Plausible |
| `ATT-9495`, `ATT-9496`, `ATT-9497`, `ATT-9499` | Jira status only; no contradicting evidence found | Not re-verified at code level |

* **`ATT-9525` C-11 is evidenced as still failing in KW48.** Every sampled commit is authored `Rainer Blind <rainer.blind@gmail.com>` with only `Agent-Role` / `Agent-Model: flash` / `Reviewed-by: Agent 2 (Reviewer)` trailers: `145038ff` (ATT-9817), `65e2950c` (ATT-9819), `8b99cc5f` (ATT-9829), `2d3dab74` (ATT-9880). The trailer `Agent-Model: flash` also appears on tier-a work whose second-vendor reviewer is not recorded in git at all, so provenance lives only in Jira.
* **`ATT-9502` M13 is open but its main deliverable exists** (`2026-11-21_claude_aspice_audit.md`). The remaining scope is the overdue `ATT-8313` KW47 holistic code review (`tracker/`), still `Zu erledigen` (see E-05).
* **Priority escalation: `ATT-9526` C-12 (credential rotation).** This is a human action that has not been started; the exposure window is now ≥ 8 days.

## 4. Traceability and governance verification

`python3 tools/verify_requirement_governance.py` (17.9 s, read-only) is **all PASS**:

* REQ↔TST: 100% bidirectional, 0 legacy orphans, unique IDs, shard line limits OK.
* SYS.2↔SYS.3: 21/21 SYSREQs covered; 464/485 SYSREQ-linked, 21 derived, 485/485 classified, 0 dangling.
* Zero ungrounded `[Verified]` requirements (but see C-01 `ATT-9515`: the check is still ID-string based).
* Commit hygiene (20 post-cutoff commits) and work-product headers PASS.
* Rule 2.7 allowlist: the default `develop..HEAD` scan reported "0 ceremony2 commits checked" (vacuous: only 6 commits in range). A scoped re-run (`--base-ref 51e27353 --check-retro-allowlist`) checked **18 ceremony2 commits: PASS**. An independent NUL-safe path audit of the same 18 commits found 0 violations. The default invocation should be scoped to the week in the audit template (E-06).

## 5. Weekly full suite and Kover diagnostic (`weekly_2026_KW48.md` / `.json`, reused from `ATT-9829`)

* **8,806/8,806 PASS** (1,422 suites, 0 failures/errors/skipped, 6,484 s), 1,305 correlated TSTs PASS, NFR Group A 11/11 PASS. Group B (7 NFR on-device protocols: 004, 006, 012, 015, 016, 017, 018) is `PENDING MANUAL` with `<TBD>` device and `<NOT MEASURED>` values. Known SYS.5 carry-over; not new.
* **Kover section is invalid and published without caveat.** The Markdown says `Status: Measured`, Global 40.2% line / 29.13% branch (KW47: 86.38% / 64.96%), and three subsystem rows FAIL (Critical Filters 12.93%/8.55%, Critical Sensors & Protocols 30.51%/21.72%). `grep -c "ATT-9890\|OOM"` on both `weekly_2026_KW48.md` and `.json` returns **0**. The OOM (`ClassData.mergeLines` / `CoverageReport.save()` in 768m workers, `forkEvery=80`) lives only in ticket `ATT-9890`. A reader of the evidence file cannot tell that the numbers are artefacts. Per brief, Kover is read strictly as a scenario-gap diagnostic: today it diagnoses the tooling, not the scenarios. The coverage-gap reading is **not usable** for KW48. Extend `ATT-9890` (E-02).
* **Static analysis.** `ATT-9891`: 10,094 unbaselined Detekt weighted issues versus a locked baseline of 9,153 IDs. This is consistent with the Stage 6 observation on `ATT-9817` (10,145 repo-wide findings, 0 on added lines). `ATT-9845` (diff-scoped Detekt) is the compensating control, but it is whole-file scoped and was bypassed with `--skip-detekt` on ATT-9817, and on all four Kotlin tickets of Sprint 491 per the retro.
* **The weekly PASS describes a pre-integration tree.** The suite ran on `48a9e5dc` (05:47, the feature-branch merge). Afterwards `ATT-9857`, `ATT-9880` and `ATT-9843` were integrated, and a test-source compile break appeared on sprint HEAD (N-03). The 8,806 PASS therefore does not attest to the integrated KW48 state.

## 6. Genuinely new findings (deduplicated) and extensions of existing tickets

Dedup method: Jira searches on rollup, Wochen Review, evidence bundle, fallback/Stage 6, Claude, PO session, Kover, Detekt, PMD, hunk, lock fairness, GoldenScreenshotOutput and detekt_diff. Existing keys are referenced, never re-filed.

### 6.1 New (recommend filing as Backlog; parent shown)

| ID | Sev | Finding | Evidence | Parent |
|---|---|---|---|---|
| **N-01** | **Major** | **Per-ticket evidence bundles dominate repository churn and confound H1.** `docs/engineering/test_evidence/tickets/**` accounts for **285,895 of 528,197 lines added (54.1%)** to `develop` in KW48, plus 28,846 (5.5%) for sprint/weekly evidence. A tier-a bundle is ~374 JUnit XMLs, rewritten by every gate run that passes `--write-bundle` (ATT-9817 had 11 gate runs; the bundle was re-committed at least in `be557c53`, "Refresh SHA-256 auto_gate evidence bundle"). `method_scorecard.py` classes this as "process tooling / other docs" (67.4%), so the H1 target (prod ≥ 25%) cannot be met by construction, and the `ATT-9547` diet intent is in tension with the `ATT-9544` bundle design. | `git log develop --no-merges --since=2026-11-23 --numstat` aggregation; scorecard run above | `ATT-232`. Also add a comment to `ATT-9548` to amend the H1 definition (separate machine evidence from authored docs). Candidate fix: commit manifest + `evidence_summary.json` only; keep JUnit XML as a CI artifact or `.gitignore`d with hash-only records. |
| **N-02** | **Medium** | **Evidence-bundle controls verify integrity, not existence or provenance.** (a) `ATT-9829` (tier-c) changed 5 production Kotlin files + 1 test (`8b99cc5f`), but Jira has **no `[auto-gate:…]` report**, `tickets/ATT-9829/manifest.json` is missing (`verify_ticket_evidence_bundle` → `False`), and the `submit-tier-c` body is empty (`"-"`). `ATT-9828` likewise. Nothing in `verify_requirement_governance.py` asserts "every completed ticket has a bundle". (b) `ATT-9819` (tier-b): the gate table and `evidence_summary.json` carry free text `"61/61 PASS across 8 targeted … (Stage 6 Bounce 1 heal, 0 warnings, clean working tree)"` and `"15/15 PASS (tools/test_aspice_swe_audit.py)"` (an unrelated Python suite). This deviates from the deterministic formatter (`auto_gate.py:587`, `:844`) and contradicts Rule 3.2 "strictly tool-generated". The counts are real (the 8 JUnit XMLs total 61 tests, 0 failures), but the table was composed by hand, plausibly to work around the fan-out OOM that `ATT-9844` fixed later that day. The SHA-256 manifest proves immutability only. (c) No audit log for `set-tier` downgrades is queryable (§2.3). | §2.2; `evidence_summary.json` of `ATT-9819` vs `ATT-9833` / `ATT-9817` | `ATT-232`. Add: a per-ticket bundle-presence check, a regenerate-and-compare check of `evidence_summary` against JUnit totals, a `generated_by`/tool-SHA field, and a tier-change event log. |
| **N-03** | **Medium** | **No post-squash integration smoke; gate-less fix-up commit.** `--merge-ticket` squash of `ATT-9880` (`2d3dab74`, 09:38) re-added `override fun getApplicationContext()` to `TrainingApplicationLapTest.kt`, which `ATT-9829` (`8b99cc5f`, 09:11) already contained, leaving a duplicate-overload test-source compile error on sprint HEAD. It stayed until `dbb6400e` (10:00:50) removed it. That fix-up is authored under **ceremony ticket `ATT-9889`** (`Review & Retro - Schicht 2026-11-29_01_Früh`) with no `Agent-Role` / `Reviewed-by` trailers, no auto_gate, no Stage 6, no evidence. Both squashed tickets had a Stage 6 PASS on their own feature branch, and the weekly suite ran before either merge (§5). Related but not duplicate: C-04 `ATT-9518` ("fix-ups bypass gates") covers regression selection, not post-merge compile integrity. | `git show 2d3dab74 -- …TrainingApplicationLapTest.kt`; `git show dbb6400e` | `ATT-9494` (extend `ATT-9518` with this evidence) **or** new ticket under `ATT-232`: "post-squash `compileDebugUnitTestKotlin` smoke in `--merge-ticket`, and forbid product-source edits under ceremony tickets" |
| **N-04** | **Medium** | **Weekly rollups are not routed at the ISO-week boundary.** 15 KW48 Schicht rollup pairs (`2026-11-23_01_Früh` … `2026-11-27_03_Nacht`, posted until 2026-11-28 05:26) were written to the **KW47 ticket `ATT-8223`** (now `Erledigt`). The KW48 ticket `ATT-9740` (it carries PO comments from 2026-11-26) received only the last 3 (`2026-11-28_01..03`, from 2026-11-28 15:31). `ensure_weekly_retro_ticket()` (`jira_util.py:4350-4381`) returns the first open "Wochen Review" ticket and has no ISO-week rollover. Two open rolling tickets existed in parallel, and the root cause of the selection could not be reproduced after `ATT-8223` closed. Impact: the PO's KW48 review on `ATT-9740` and the `ATT-9548` evaluation inputs are split across two tickets, and `close-retro` passes its "rollup present" check against whichever ticket was resolved. | `grep "Rollup: 2026-11-2[3-7]" ATT-8223` vs `ATT-9740` comments | `ATT-232` |
| **N-05** | **Medium** | **Stage 6 fallback is agent-attested; independent coverage was 31.6%.** 13/19 tier-a reviews carry `fallback=claude_quota_exhausted` (every tier-a ticket from `ATT-9748` through `ATT-9789`). No quota probe or evidence is stored with the tag, so `ATT-9546`'s "measure independent-vendor benefit" cannot separate real quota exhaustion from a skipped spawn. The PO raised exactly this on 2026-11-27. The metadata of this audit run itself shows `requestedModel: null`. Related, not duplicate: C-03 `ATT-9517` (QA independence) and `ATT-9548`. | §2.1; `ATT-9740` PO comment; §0 | Fold into `ATT-9517` / `ATT-9548` as a scope comment, **or** new ticket under `ATT-232`: record `quota_probe` plus verified `agentapi` model metadata in `[STAGE6-PROVENANCE]`, and add an "independent-Stage-6 rate" metric to the scorecard |

### 6.2 Extend existing tickets (comment only; do not file new)

| ID | Target | Addition |
|---|---|---|
| **E-01** | `ATT-9517` (C-03) | The `qa-audit` report text is tier-blind (`jira_util.py:6234-6235`). It prints `PASS (analysis, specs, plan, walkthrough in docs/engineering/)` and `PASS (sequential subtask progression verified)` for tier-b/c tickets that have neither (sprint 490 audit of `ATT-9819`; sprint 491 audit of `ATT-9833`, which has `Sub-tasks: None`). This is false assurance in SUP.1 evidence, in the same family as the hard-coded "independent" claim. |
| **E-02** | `ATT-9890` | `generate_test_evidence.py` should detect `app/build/kover/bin-reports/coverage-error.log` and publish `Kover: INVALID (worker OOM)` instead of `Measured` with FAIL floors. KW48 shows no trace of the OOM in the evidence file. |
| **E-03** | `ATT-9548` | Run `method_scorecard.py --week 2026-KW48 --record` (and KW49) so `method_scorecard.jsonl` exists, and redefine "Gates 1–5 revision rate" for `auto_gate` runs (or split FAIL-by-flake from FAIL-by-defect). |
| **E-04** | `ATT-9501` follow-up / KW48 PO session | `ATT-9523` is Erledigt, so the 10 DOC-* held at `Reviewed` for open audit tickets can be re-offered to the PO session (still held by 9517/9521/9524). |
| **E-05** | `ATT-8313` / `ATT-9502` | The KW47 holistic code review of `tracker/` is `Zu erledigen` and overdue (>7 days), now overlapping KW48's pillar. Schedule or close with rationale. |
| **E-06** | `ATT-9850` (audit template) | The audit template should call `--check-retro-allowlist` with `--base-ref <week start>` (the default scan is vacuous on a freshly rolled sprint branch). |
| — | `ATT-9888` (open; QA corrective-action ticket) | It comes from a `qa-audit` false positive on `ATT-9834` (living-docs commit lookup masked by a follow-up fix commit). The retro (`ATT-9883` §4 #5) proposes the fix, but **retro proposals #1–#5 (PMD in `auto_gate`, hunk-level `detekt_diff`, lock fairness, `GoldenScreenshotOutput` migration, living-docs lookup) have no Jira keys**. File after the PO decision; do not duplicate `ATT-9845`. |

## 7. Compliance verdicts

| Area | Verdict |
|---|---|
| Tier-A Gate 3 enforcement | **PASS** (19/19) |
| Stage 6 role separation (`REQ-PRO-107.1`) | **PASS** |
| Stage 6 second-vendor independence (`ATT-9546`) | **PARTIAL** (31.6%, attestation unverifiable → N-05) |
| `auto_gate` bundles present and hash-valid | **PARTIAL** (64/66; provenance gaps → N-02) |
| Risk-tier integrity (`ATT-9540`) | **PASS with limitation** (history not queryable) |
| REQ↔TST and SYS↔SWE traceability | **PASS** |
| Rule 2.7 autonomous-close allowlist | **PASS** (18/18, independently re-derived) |
| Weekly full suite (`REQ-PRO-136`) | **PASS** (tests), **INVALID** (Kover → `ATT-9890`) |
| Remediation progress (`ATT-9494`) | 12/22 landed; `ATT-9526` credential rotation is the overdue priority |
| Weekly rollup integrity | **FINDING** (N-04) |
| Measurement readiness for `ATT-9548` | **FINDING** (N-01, E-03) |

## Change History

| Version | Date | Author | Ticket | Summary |
|---|---|---|---|---|
| `1.0.0` | 2026-11-29 | Second-vendor audit pass (vendor attribution unverified, see §0) | `ATT-9783` | Initial KW48 delta audit. 5 new findings (N-01..N-05) and 6 extensions of existing tickets. |
