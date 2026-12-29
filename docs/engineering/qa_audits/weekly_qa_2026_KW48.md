# Weekly Second-Vendor QA Sample — 2026-KW48 (`ATT-9546` / `Rule 3.5`)

> [!NOTE]
> **Coordinator-Verified Second-Vendor Runtime Provenance (`ATT-8426`)**: Conversation `f171fa2a-a108-4b3e-9310-22eee7774ef9` was spawned via `agentapi new-conversation --model=claude-sonnet-5-5-high` and verified by the Schicht Coordinator to execute on runtime model enum **`planModel == MODEL_PLACEHOLDER_M405`** (Anthropic Claude Sonnet 5.5 High — identical to verified Claude Stage 6 `ATT-9880` `3873eca0-2cd9-4c73-a694-2e14c2f9fef3` and distinct from Google Gemini 4 Neon High `MODEL_PLACEHOLDER_M532`). Claude's original attestation table and all verdicts below are preserved verbatim without alteration.


| Field | Value |
|---|---|
| **Vendor (as assigned in the dispatch brief)** | Anthropic |
| **Model (as assigned in the dispatch brief)** | `claude-sonnet-5-5-high` |
| **Attestation (`ATT-8426`)** | **UNVERIFIED.** `agentapi get-conversation-metadata` for this run shows `requestedModel: null` (no pinned model). The Coordinator must verify the model pin before counting this sample as independent second-vendor evidence; otherwise treat it as `PENDING / EXTERNAL HANDOFF REQUIRED`. The tool-verifiable facts below hold either way. |
| **Date** | 2026-11-29 |
| **Week** | 2026-KW48 (2026-11-23 .. 2026-11-29) |
| **Governing ticket** | `ATT-9783` (archive target per ticket text: `docs/engineering/qa_audits/weekly_qa_2026_KW48.md`) |
| **Sample** | 2 completed KW48 tickets + 1 process check. Seed: not random; chosen to cover one `tier-a` and one `tier-b` (first picks from the brief: `ATT-9817`, `ATT-9819`) |
| **Method** | Read-only: Jira ticket text + REST changelog, `git show/diff/log`, `verify_ticket_evidence_bundle()`, JUnit XML re-count, `verify_requirement_governance.py`. No tests re-executed, no Jira/git writes. |

## Result summary

| # | Item | Verdict |
|---|---|---|
| 1 | `ATT-9817` (tier-a, MMP PR benchmark protection) | **PASS with 2 observations** (both map to existing tickets) |
| 2 | `ATT-9819` (tier-b, MMP density heatmap) | **PASS with 1 FINDING** (evidence table not tool-generated, new finding **N-02**) |
| 3 | Process check: Rule 2.7 autonomous close allowlist, `close-retro` rollup integrity, `po_sessions.jsonl` | **PASS** for allowlist (18/18); **FINDING** for rollup routing (**N-04**); `po_sessions` **PASS (1 record), KW48 pending** |

Findings reference the numbering in the companion audit `/tmp/att9783_claude_aspice_audit.md` (N-01..N-05, E-01..E-06).

---

## Sample 1 — `ATT-9817` (tier-a): *MMP PR Benchmarks (ATT-9720 Follow-up): Protect PRs against corrupted rides*

Jira: `ATT-9817` · status `Final Review (Human)` · labels `po-review-followup`, `tier-a` · Gate 3 subtask `ATT-9832` (`Erledigt`) · squash commit `145038ff` on `develop` (2026-11-28 22:36).

| Check | Evidence | Verdict |
|---|---|---|
| **PO queue provenance** | Changelog: PO account `Rainer Blind` moved it to `Vom PO Freigegeben` 2026-11-27 20:52:33. `Relates` link to `ATT-9720` present (REST `issuelinks`). Label `po-review-followup`. Description cites the PO's Pixel 10 review of `ATT-9720`. | **PASS** |
| **Risk tier** | `tier-b → tier-a` by `AI Coordinator` at 10:49:58, with comment "Adds SQLite schema migration on WorkoutSummaries.db … (Rule 8.3)". Escalation is logged and happened ~4 min after Analysis began. | **PASS** (no silent downgrade) |
| **Gate 3 + code lock** | Plan `908a9c64` (10:54) → `agent2` Gate 3 **REVISION** (10:59:45, audited vs `908a9c64`) → Rev 2 `c73c9ebb` (11:03) → Gate 3 **PASS** (11:05:14, `GATE_VERDICT: PASS` 11:05:48, "0 app/src/ edits"). First `app/src` commit `34d72ce9` at 13:32 (after PASS). Author/reviewer roles separated (`Agent 1` vs `Agent 2`). | **PASS** |
| **Diff vs deliverables** | `145038ff`: 459 files, +27,664/−257. Breakdown: 45 `app/src/main`, 19 `app/src/test`, 380 evidence-bundle files, 15 other (analysis, plan, test spec, walkthrough, REQ/TST shards, `docs/architecture.md`, 2 detailed-design docs). Production scope matches the Stage 1–3 deliverables (duration-aware ceilings, v33→v34 `excludeFromPrs`, rolling windows, 9 locales). | **PASS** |
| **REQ/TST** | `REQ-DAT-053` and `TST-DAT-053.x` added; `REQ-DAT-053 … [Verified]`. `verify_requirement_governance.py` is all PASS (0 orphans). | **PASS** |
| **`auto_gate.py` SHA-256 bundle** | `verify_ticket_evidence_bundle('ATT-9817')` → **PASS, 379 hashed files**. `manifest.json` `commit_sha = dcced414`. `git diff dcced414 be557c53 -- app/src tools` is empty, so the code that was gated is the code that was reviewed. The final tool-generated table: 2,387 Android + 15 Python tests PASS, formatted per `auto_gate.py`. | **PASS** |
| **Gate-run history** | 11 `auto_gate` runs: 9 FAIL, then PASS at `0e3342a1` and `dcced414`. Failures rotate between unrelated tests (`DatabaseBackfillManagerTest`, `BackupRestoreViewModelFitTest`, `AthleteProfileViewModelPmcDeletionTest`, `WorkoutPhotoUiContractTest` SQLITE_BUSY) plus Gradle non-zero exits, i.e. order-dependent or flaky tests under the fan-out. They were resolved, not suppressed, but they are not recorded in any flake register. | **OBSERVATION** → existing `ATT-9497` scope (flake tracking, K3), `ATT-9844` |
| **Stage 6 Cold Review** | `[STAGE6-PROVENANCE vendor=anthropic model=claude-sonnet-5-5-high author_vendor=google independent=true fallback=none]`, **Bounce 1/5** (2026-11-28 18:46) then **PASS** (22:34). Bounce 1 found D1: 25 new `MaxLineLength` findings on added lines, in breach of the ticket's own "zero new Detekt findings" criterion. Healed in `d5775b35` with R1–R3 (a `TrackingViewModel` init race, an unlogged exception swallow, a swallowed `CancellationException`). Reviewer records live `emulator-5554` verification on a seeded genuine v33 DB (upgrade to v34 confirmed, 0 FATAL/ANR) and `read_file` inspection of the 4 screenshots. Role separation (`REQ-PRO-107.1`) holds. | **PASS** |
| **Final gate table honesty** | The final PASS row `detekt_diff` reads `PASS | Skipped (--skip-detekt)` (run `dcced414`). A skipped check is shown as PASS. The compensating control was real: the implementer's diff-hunk audit comment (0 added-line findings across 45 `.kt` files) and the Stage 6 re-audit with a sanity-checked filter. The same `--skip-detekt` was needed on all four Kotlin tickets of Sprint 491, per `ATT-9883` retro §4 #2. | **OBSERVATION** → relates to `ATT-9845` (`Final Review (Human)`); the retro's hunk-level proposal has no Jira key yet (audit §6.2) |
| **Commit provenance** | `145038ff` is authored `Rainer Blind <rainer.blind@gmail.com>`; trailers are `Agent-Role: agent1`, `Agent-Model: flash`, `Reviewed-by: Agent 2 (Reviewer)`. Neither the Anthropic reviewer nor the model that wrote a `tier-a` change is visible in git; second-vendor evidence exists only in Jira. | **FINDING (existing)** → `ATT-9525` (C-11, `Implementation`) |
| **Integration vs acceptance** | The ticket is awaiting the PO (`Final Review (Human)`), yet it is already squashed into `develop` and its requirements read `[Verified]`. | **FINDING (existing)** → `ATT-9516` (C-02) |

**Verdict: PASS.** Functionally and procedurally conformant, with the strongest evidence trail in the sample. The three non-PASS rows all map to existing tickets (`ATT-9497`/`ATT-9844`, `ATT-9845`, `ATT-9525`, `ATT-9516`); none are new.

---

## Sample 2 — `ATT-9819` (tier-b): *Single-workout MMP power-duration density heatmap and shared density renderer*

Jira: `ATT-9819` · `Erledigt` · FixVersion `V5.0.0` · labels `sprint-2026-11-28_01_Früh`, `tier-b` · squash commit `65e2950c` (2026-11-28 07:21) · deliverable `docs/engineering/tickets/ATT-9819.md`.

| Check | Evidence | Verdict |
|---|---|---|
| **PO queue provenance** | `Rainer Blind`: `→ Vom PO Freigegeben` 2026-11-27 20:48:49; `AI Coordinator`: `→ 2026-11-28_01_Früh` 05:33:34. Created 2026-11-27 20:44:44, four minutes before the PO moved it to the queue; the follow-on `Blocks → ATT-9821` link is present. | **PASS** |
| **Tier + deliverable shape** | `tier-b` set by `AI Coordinator`. A single combined deliverable exists (`docs/engineering/tickets/ATT-9819.md`, `Risk Tier: tier-b`). No separate stage documents or Gate 1–5 subtasks, which is correct for Lean AAA v2. | **PASS** |
| **Commit diff vs deliverable** | `65e2950c`: 18 `app/src/main` (new `MmpDensityCalculator.kt` 860 lines, `MmpDensityHeatmapRenderer.kt`, `Color.kt` tokens, `SettingsDataStore.kt`, `WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, 9 locale string files), 4 tests, 16 evidence files, 6 docs (`docs/architecture.md`, `REQ-REV-024`/`TST-REV-024` shards). This equals the §2 "Files Touched" list of the deliverable; no out-of-scope files (`LiveMmpCurveChart.kt`, `TrackingViewModel.kt` untouched, as declared). | **PASS** |
| **REQ/TST** | `REQ-REV-024 … [Verified]` and `TST-REV-024 … [Verified]` present; governance verifier PASS. | **PASS** |
| **Stage 6** | Provenance `vendor=google model=gemini-4-neon-high independent=false fallback=none`. Correct for `tier-b` (second vendor mandatory only for `tier-a`, `Rule 3.3`). Bounce 1/5 (07:14:50: 2 new Kotlin compiler warnings; tests writing PNGs into the tracked tree), healed with a test-only delta (`git diff 30426128 4082fcd7 -- app/src/main` is empty; 2 test files changed), then PASS 07:20:38. 6 screenshots inspected via `read_file`. | **PASS** |
| **Human acceptance + FixVersion** | `Rainer Blind` moved `Final Review (Human) → Erledigt` 2026-11-28 19:20:52. `AI Coordinator` then set FixVersion `V5.0.0` at 19:21:07 with the PO comment "PO Review (2026-11-28, FixVersion V5.0.0): Checked on Pixel 10 … Accepted (i.O.)". The human gate was exercised by the human account, and the PO comment was persisted atomically (`Rule 3.1`, `1.0.17`/`1.0.21`). | **PASS** |
| **Evidence bundle integrity** | `verify_ticket_evidence_bundle('ATT-9819')` → **PASS, 15 SHA-256 files**. Re-counting the 8 JUnit XMLs gives **61 tests, 0 failures/errors/skips**, matching the stated 61/61. | **PASS (integrity)** |
| **Evidence bundle provenance** | `evidence_summary.json` and both Jira gate tables (markers `21a2d0e0`, `30426128`) contain free text: `"61/61 PASS across 8 targeted unit/Compose/contract suites (Stage 6 Bounce 1 heal, 0 warnings, clean working tree)."` and `"Python: 15/15 PASS (tools/test_aspice_swe_audit.py)"`. The deterministic formatter (`auto_gate.py:587`, `:844`) emits `"N Android unit tests passed (X JUnit XML, Y batch(es))"` / `"No Python tests selected."`, as in every other sampled ticket (`ATT-9833`, `ATT-9820`, `ATT-9765`, `ATT-9846`). The Python suite named is unrelated to a Compose feature. The `evidence_bundle` row claims machine generation, but the table was composed, not emitted by the tool (run predates the `ATT-9844` batching fix that landed 16:32 the same day). Numbers are correct; the claim "strictly tool-generated" (Rule 3.2, `ATT-9544`) is not satisfied, and the manifest SHA-256 cannot detect this. | **FINDING (new)** → **N-02** (parent `ATT-232`) |
| **Process-time observation** | Board transitions `Analysis → Test Spec → Implementation Plan → Implementation` are stamped within one second (05:41:26–27); `Implementation → Testing` follows 7 min later for an ~1,700-line change. Multi-hop stepping is allowed (`1.0.18`), but the stamps show the board is back-filled rather than live (`Rule 2.4`). | **OBSERVATION** (no ticket) |
| **Status at merge** | REQ/TST were `[Verified]` at the 07:21 squash, 12 h before the PO accepted. | **FINDING (existing)** → `ATT-9516` (C-02) |

**Verdict: PASS (product and process), with 1 new FINDING (N-02).** The delivered change is traceable end to end and human-accepted. The sole defect is the hand-composed gate table, which should be caught by a regenerate-and-compare check.

---

## Process check — Rule 2.7 autonomous close write-allowlist, `close-retro` rollup integrity, `po_sessions.jsonl`

### A. Rule 2.7 write-allowlist (REQ-PRO-117.3): PASS

* The 7-path allowlist from `Rule 2.7` was applied to all non-merge `chore(ceremony2)` commits since 2026-11-23: **18 commits, 0 violations**. Examples: `135ce4c3` (`ATT-9883`), `d8649708` (`ATT-9867`), `0de9247a` (`ATT-9830`), `bc1c3d1d` (`ATT-9825`). A first pass flagged violations only because git octal-quoted umlaut paths (`fr\303\274h`); a NUL-safe re-run (`diff-tree -z`) removed them.
* `python3 tools/verify_requirement_governance.py --base-ref 51e27353 --check-retro-allowlist` → `PASS … (18 ceremony2 commit(s) checked)`. The default invocation checks `develop..HEAD` (6 commits) and reports "0 checked", which is vacuous on a freshly rolled sprint branch (audit E-06).
* **Scope-leak spot check (not a ceremony2 violation).** `dbb6400e` ("ATT-9889: fix duplicate getApplicationContext() overload in TrainingApplicationLapTest after sprint merge", 2026-11-29 10:00) edits product test source under the per-Schicht ceremony ticket `ATT-9889`. It is not a `chore(ceremony2)` commit, so the allowlist verifier does not see it. It carries no `Agent-Role`/`Reviewed-by` trailers and no gate or review (audit N-03).

### B. `close-retro` rollup integrity: FINDING (N-04)

* Per-Schicht retros `ATT-9746`, `9777`, `9784`, `9804`, `9825`, `9830`, `9867`, `9883` are all `Erledigt`, and each has a retro file under `docs/engineering/retros/`. The `close-retro` guard (`jira_util.py:4611-4730`) requires a rollup marker on "the open rolling Wochen Review ticket".
* **The 15 Schicht rollups for `2026-11-23_01_Früh` … `2026-11-27_03_Nacht` sit on the closed KW47 ticket `ATT-8223`.** `ATT-9740` (KW48) has only the last 3 (`2026-11-28_01_Früh`, `_02_Spät`, `_03_Nacht`, first posted 2026-11-28 15:31). `ensure_weekly_retro_ticket()` takes the first open "Wochen Review" ticket and has no ISO-week rollover. Impact: the PO's KW48 review and the `ATT-9548` inputs are split; the guard passed against the wrong week's ticket.
* Positive: the posted rollups are idempotent (marker-deduplicated) and carry structured proposals. The latest (`ATT-9883` §4) lists five measured-problem proposals. Besides `ATT-9845`, those five have no Jira keys yet (to be filed after the PO decision).

### C. `po_sessions.jsonl` (`ATT-9545`, H3): PASS, KW48 pending

* 1 record: `iso_week 2026-KW47`, `approver Rainer Blind (PO)`, `minutes 10.0`, `status APPROVED`, `baseline_sha 15917fac…`, `Human-Approved:` trailer present, `deviation: null`, and the note names the 10 documents deliberately held at `Reviewed` for open audit tickets (`ATT-9517/9521/9523/9524`). The record is truthful and internally consistent. `ATT-9523` is now `Erledigt`, so that hold can be re-offered (audit E-04).
* **No KW48 record yet** (2026-11-29, 10:15). That is not a non-conformance until the week closes. If no session happens, `Rule 3.1` requires an explicit `PO session not performed` deviation record. Until then the scorecard has no PO-minutes input and `method_scorecard.jsonl` does not exist (audit §2.4, E-03).

**Process-check verdict: PASS (allowlist, `po_sessions`), FINDING N-04 (rollup routing).**

---

## Consolidated verdicts for the Lane 1 Author

| Item | Verdict | New vs existing |
|---|---|---|
| `ATT-9817` tier-a | PASS | Observations only: `ATT-9497`/`ATT-9844`, `ATT-9845`, `ATT-9525`, `ATT-9516` |
| `ATT-9819` tier-b | PASS + FINDING | **N-02 new** (hand-composed `auto_gate` evidence table); `ATT-9516` existing |
| Rule 2.7 allowlist | PASS | none |
| `close-retro` rollup routing | FINDING | **N-04 new** |
| `po_sessions.jsonl` | PASS (KW48 pending) | none |

*(Written read-only. No Jira tickets created, no git branches modified.)*
