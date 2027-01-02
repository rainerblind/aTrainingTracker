# Stage 2 Requirement & Test Specification: ATT-10999 — Fail-Closed `chore(weekly)` Per-Ticket Evidence Exemption & Offline Rolling-Retro Key Discovery

**Ticket**: [ATT-10999](https://rainerblind.atlassian.net/browse/ATT-10999) | **Parent Epic**: [ATT-232](https://rainerblind.atlassian.net/browse/ATT-232) (Process) | **Target Release**: `V5.0.1` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-PRO-201` (`.1`–`.2`), `TST-PRO-201` (`.1`–`.2`) | **Localization Parity**: `N/A - 0 UI/string changes`  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-02

---

## 1. Formal Requirement Specification (`REQ-PRO-201`)
- **Title**: Fail-Closed `chore(weekly)` Per-Ticket Evidence Exemption & Offline Rolling-Retro Key Discovery (`ATT-10999`, `ATT-10985`) `[Planned]`
- **Priority**: High | **Type**: Non-Functional | **Verification Method**: Unit, Review
- **Living Shards**: `docs/requirements/req_process_stability_part3.md` (`v1.0.198`), `docs/tests/tst_process_stability_part3.md` (`v1.0.25`)

### Normative Clauses (`REQ-PRO-161` `Q1`–`Q5` Single-`SHALL` Atomic)
1. **Fail-Closed Non-Code `chore(weekly)` Evidence Exemption (`REQ-PRO-201.1`, `tools/_governance/gate_and_audit_checks.py`, `tools/_governance/commit_hygiene.py`, `tools/verify_requirement_governance.py`)**: `verify_post_cutoff_ticket_evidence_bundles()` SHALL exempt post-cutoff commits whose subject matches `^(?:ATT-\d+\s*:\s*)?chore\s*\(\s*weekly\s*\)(?:\s*:|\s|$)` (case-insensitive) from per-ticket `manifest.json` verification strictly when `git diff-tree` succeeds with a non-empty changed-file list in which every path satisfies `_is_retro_allowlisted_path()` and zero paths satisfy `_is_gated_code_or_test_path()` or `_is_retro_protected_path()`, failing closed (blocking both `ceremony_keys` and keyless fallthrough even when referencing a known ceremony ticket key) whenever a `chore(weekly)` or `chore(metrics)` commit violates its path guard.
2. **Safe Offline Rolling-Retro Discovery & Submodule Cap Compliance (`REQ-PRO-201.2`, `tools/_governance/commit_hygiene.py`, `tools/verify_requirement_governance.py`)**: `_collect_retro_ceremony_ticket_keys()` SHALL discover rolling `Wochen Review & Retro` ticket keys offline prior to `Sprint_Review_and_Retro_<KEY>.md` creation from (a) `chore(weekly)` git commits (excluding `_NON_RETRO_BASELINE_RE`) strictly after verifying their changed files pass the non-code allowlist guard, extracting only the owning ceremony key via `_extract_ceremony_subject_ticket_keys()` (trailing `(ATT-N)` precedence, zero product-key pollution), and (b) explicit `Wochen Review & Retro` / `rolling weekly retro` markers inside `docs/engineering/reviews/po_deviation_<YYYY>-KW<ww>.md` files (excluding `po_deviation_ATT-*.md` and generic references such as `ATT-9545`), while keeping both `gate_and_audit_checks.py` and `commit_hygiene.py` at `<= 1,500` LoC (`TST-PRO-188.1`) with zero net-new `tools/*.py` scripts (`Rule 8.10.2`).

### Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-PRO-201` (`.1`–`.2`) refining `[Verified]` `REQ-PRO-117` (`ATT-8584`/`ATT-9898`) and `REQ-PRO-151.2` (`ATT-9896`/`ATT-10104`/`ATT-10800`).
2. **Historical Origin & Commit Trace**: `ATT-9896` added `verify_post_cutoff_ticket_evidence_bundles()`; `ATT-9898` added `_collect_retro_ceremony_ticket_keys()`; `ATT-10104` added fail-closed `chore(metrics)` exemption; `ATT-10521` hardened `_extract_ceremony_subject_ticket_keys()` against product-key pollution; `ATT-10282` (`cd0936c7`) modularized `_governance/` under `<= 1,500` LoC/submodule (`TST-PRO-188.1`).
3. **Root Reason for Existing Formulation**: Per-ticket evidence bundle checks fail closed by default so product commits cannot bypass SHA-256 manifests; `chore(weekly)` truthfulness commits were adopted operationally without updating the chore exemption regex or offline retro-key collector.
4. **Preservation of Core Invariants**: Retains fail-closed rejection on product commits and spoofed `chore(weekly)`/`chore(metrics)` commits touching `app/src/**`, `tools/**`, `device_testing/**`, build/test, protected governance, or non-allowlisted paths; retains zero product-key pollution (`ATT-10521`/`ATT-10104`); retains `<= 1,500` LoC/submodule (`TST-PRO-188.1`), stdlib-only `_governance/`, `0` new `tools/*.py` (`Rule 8.10.2`), and synthetic-tempdir-only tests (`Rule 8.10.3`).

---

## 2. 9-Language Localization Parity Audit
`N/A - 0 UI/string changes` (offline Python governance verifier, living specs, and synthetic-tempdir Python unit tests only; zero `app/src/main/res/values*/strings*.xml` edits).

---

## 3. Acceptance Criteria (Given-When-Then) & Test Traceability Matrix (`TST-PRO-201`)
| Test ID | Target Suite | Given-When-Then Verification Scope (`@tst("TST-PRO-201.*")`, `Rule 8.10.3` synthetic tempdirs) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-PRO-201.1` | `tools/test_verify_requirement_governance.py` (`TestATT10999WeeklyChoreExemptionAndRetroDiscovery`) | **AC-1 Fail-Closed `chore(weekly)` Exemption**: Given synthetic git repos with post-cutoff `chore(weekly)` commits touching only `docs/engineering/reviews/po_deviation_2026-KW52.md` & `po_sessions.jsonl` (referencing `ATT-10812` without `manifest.json`), vs spoofed `chore(weekly)` commits touching `app/src/**`, `tools/**`, `device_testing/**`, `app/build.gradle`, `.agents/rules/**`, or `README.md` (with unknown key OR known ceremony key `ATT-10812`), vs regular product commits citing `chore(weekly)`, When `verify_post_cutoff_ticket_evidence_bundles()` runs, Then valid non-code `chore(weekly)` commits pass (`ok=True`) while every spoofed or product commit fails closed (`ok=False`). | `REQ-PRO-201.1` |
| `TST-PRO-201.2` | `tools/test_verify_requirement_governance.py` (`TestATT10999WeeklyChoreExemptionAndRetroDiscovery` + `TST-PRO-188.1`) | **AC-2 Safe Offline Rolling-Retro Discovery & Cap Parity**: Given synthetic git repos containing non-code `chore(weekly)` commits (`(ATT-10812)`, outer/inner lead), `po_deviation_2026-KW52.md` (explicit rolling-retro marker + `ATT-9545`), `po_deviation_ATT-9882.md` (`ATT-9882`/`ATT-10795`), product-citing `chore(weekly)` subjects, and spoofed code-touching `chore(weekly)` commits prior to `Sprint_Review_and_Retro_<KEY>.md`, When `_collect_retro_ceremony_ticket_keys()` and `TST-PRO-188.1` run, Then rolling retro keys are discovered, zero product/spoofed keys pollute `ceremony_keys`, and both submodules remain `<= 1,500` LoC with `0` silent `except: pass`. | `REQ-PRO-201.2` |
