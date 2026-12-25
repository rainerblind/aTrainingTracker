# Stage 5 Walkthrough & Verification: ATT-10664 — Streamline Per-Schicht Ceremony Cadence (21x/wk -> Weekly) & Compact `risk_register.md`

**Ticket**: [ATT-10664](https://rainerblind.atlassian.net/browse/ATT-10664) (`3 SP`, `Verbesserung`, `tier-a`) | **Epic**: `ATT-10406` (Wave 1.2) | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10664` | **Gate 3 Subtask**: `ATT-10938` (`Erledigt` / `GATE_PASSED`) | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10664/`](../test_evidence/tickets/ATT-10664/)  
**Living Traceability**: `REQ-PRO-177` (`.1`–`.5`) `[Verified]` $\leftrightarrow$ `TST-PRO-177` (`.1`–`.5`) `[Verified]` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-25

---

## 1. Summary of Implemented Changes
1. **Lightweight Per-`Schicht` Handoff CLI (`tools/jira_util.py`, `REQ-PRO-177.1`)**:
   - Added `format_schicht_handoff_comment()`, `post_schicht_handoff()`, and CLI `post-schicht-handoff` posting an idempotent `<= 15`-line `[Schicht-Handoff: <SCHICHT>]` comment onto rolling `Wochen Review & Retro - <YYYY>-KW<ww>` using paginated `find_weekly_rollup_comment()` deduplication and clean overflow summarization.
   - Retained `ensure-retro`, `close-retro`, `post-weekly-rollup`, `export-gates`, `sprint-metrics`, and `record-review` 100% backwards-compatible for weekly/release ceremonies and active `2026-12-25_01_Früh` closeout.
2. **Host-Local Daily Tier-2 Recency State & `weekly/YYYY-KWww` `SUP.8` Baselines (`tools/baseline_manager.py`, `REQ-PRO-177.2`–`.3`)**:
   - Added `record_tier2_pass()` / CLI `record-tier2-pass` writing atomic JSON to `~/.cache/att_schicht_apks/tier2_state.json`, threading `state_file` (`--state-file` / `ATT_TIER2_STATE_FILE`) across `record_tier2_pass()`, `find_latest_daily_tier2_baseline()`, `determine_tier2_gate_mode()`, `check_tier2_mode()`, and `generate_baseline_manifest()`.
   - Guarded default host-cache auto-writes in `generate_baseline_manifest()` strictly to `os.path.realpath(repo_root) == os.path.realpath(REPO_ROOT)`, added `exclude_baseline` state filtering + `_ref_exists(commit_sha)` foreign-repo isolation, enabled `weekly/*` -> `Type: weekly` manifests + `_parse_manifest_metadata()` `is_daily_tier2 = True` derivation, and added hyphen-to-underscore normalization (`weekly_YYYY-KWww` -> `weekly_YYYY_KWww`) in `_collect_test_evidence()`.
3. **Weekly Stratified `>= 5%` QA Audit & Governance Verifier (`tools/jira_util.py`, `tools/verify_requirement_governance.py`, `REQ-PRO-177.3`–`.4`)**:
   - Extended `qa_audit()` / `parse_qa_audit_cli_args()` with `--weekly <YYYY-KWww>` aggregating across ISO-week Schichten, reusing `select_stratified_weekly_qa_sample(sample_rate=0.05, min_sample=2)`, formatting `>= 5%` markdown, and writing non-colliding `docs/engineering/qa_audits/weekly_audit_<YYYY>_<KWww>.md` (preserving Pillar 5 `weekly_qa_*.md` untouched).
   - Registered `"risk_register_archive_2026.md"` in `ALLOWED_ENGINEERING_ENTRIES` and `RETRO_PROTECTED_EXACT`, extended `_collect_develop_commits_since_prior_baseline()` across both `refs/tags/sprint/*` and `refs/tags/weekly/*`, added hyphen-to-underscore `weekly_YYYY-KWww` -> `weekly_YYYY_KWww` normalization in `verify_test_evidence()`, and enabled `weekly_audit_*.md` (`>= 5%`) validation in `verify_qa_audits()` / `_validate_single_qa_audit()`.
4. **`risk_register.md` Compaction & Governing Docs/Skills Sync (`REQ-PRO-177.4`–`.5`)**:
   - Archived all `246` historical 2026 Sprint Review Log rows and `209` Change History rows (`v1.1.0`–`v1.3.155`) verbatim into `docs/engineering/risk_register_archive_2026.md` (`473` lines, `719,859` bytes).
   - Compacted `docs/management/risk_register.md` from `726 KiB` (`743 KB`) to **`26,914` bytes (`26.3 KB <= 30 KB`, `111` lines)** retaining `DOC-MGT-RISK` (`v1.4.0`), 5×5 rubric, `RISK-001`..`RISK-013`, baseline anchors (`2026-46.1`, `2026-46.6`/`SKIPPED`), and `1.2.0` (`Rule 3.4 / Rule 83`).
   - Synchronized `.agents/rules/aspice_governance.md` (`v1.0.59`), `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, and `docs/management/schichtbetrieb.md` (`v1.2.0`, preserving `Status: Approved` & `Working-Tip-State: Reviewed (delta since d05af810)`). Zero new standalone `tools/*.py` scripts (`Rule 8.10`).

---

## 2. Verification Results & LoC Budget Compliance
| Check / Suite | Result | Details |
| :--- | :---: | :--- |
| Full Python Suite (`python3 -m unittest discover -s tools -p 'test_*.py'`) | **PASS** | **`1,131 / 1,131`** tests PASS (`0` failures, `0` errors; includes `@tst("TST-PRO-177.1"`–`.5")`) |
| Android Contract Suite (`ReleaseCiAndLintConfigContractTest`) | **PASS** | **`41 / 41`** tests PASS (`0` skipped/failures/errors; `testProjectRiskRegister_existsAndHighExposureMitigated` green) |
| Skills & Templates (`python3 tools/verify_skills.py`) | **PASS** | **`12 / 12`** skills & templates verified |
| Governance (`verify_requirement_governance.py --base-ref sprint/2026-12-25_01_Früh`) | **PASS** | Exit `0`, `0` violations across `1,662` REQs (`Q1–Q5`), `74` governed docs, `34` shards |
| `docs/management/risk_register.md` Size Cap (`<= 30 KB`) | **PASS** | **`26,914` bytes** (`<= 30,720` bytes; `96.4%` reduction; `473`-line verbatim archive) |
| Target LoC Budgets (`REQ-PRO-129.2`) | **PASS** | `baseline_manager.py` `4,193/4,210`; `jira_util.py` `13,456/13,540`; `verify_requirement_governance.py` `13,515/13,540`; governing docs `801/835`; `0` new `tools/*.py` |
| Emulator / UI / Localization Scope | **N/A** | `0` `app/src/main/` or `strings*.xml` edits; non-UI process/tooling change |
| Machine Evidence Bundle (`tools/auto_gate.py --write-bundle`) | **PASS** | Verified SHA-256 `manifest.json` in `docs/engineering/test_evidence/tickets/ATT-10664/` |
