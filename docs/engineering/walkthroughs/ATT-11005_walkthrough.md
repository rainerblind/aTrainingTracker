# Stage 5 Verification Walkthrough: ATT-11005 — Honor Explicit `--base-ref` & Add `--week` / Monday Prior-Week Lookback in `verify_requirement_governance.py --weekly`

**Ticket**: [ATT-11005](https://rainerblind.atlassian.net/browse/ATT-11005) (`tier-a`, `1 SP`, `Bug`, `severity-major`) | **Epic**: [ATT-232](https://rainerblind.atlassian.net/browse/ATT-232) | **Target Release**: `V5.0.1`  
**Branch**: `feature/ATT-11005` (rebased onto `sprint/2027-01-01_01_Früh` @ `e6add7c9`) | **Gate 3**: `ATT-11116` (`PASS`)  
**Requirements & Tests**: `REQ-PRO-198` (`.1`–`.3`), `TST-PRO-198` (`.1`–`.3`) `[Verified]` | **Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2027-01-01

---

## 1. Implementation Summary & Gate 3 Guardrails (G1–G5)
* **`tools/_governance/diff_archaeology.py` (`983 <= 990` LoC)**:
  * Added `_ISO_WEEK_RE = re.compile(r"^(\d{4})-KW(\d{2})\Z")` and `parse_iso_week(week_str)` validating `isinstance(..., str)`, strict `\Z` end anchor (**G1**), and authentic ISO weeks via `datetime.date.fromisocalendar(year, week, 1)`.
  * Extended `resolve_weekly_base_ref(repo_root=None, now=None, week=None)`: honors explicit `week` without lookback; applies Monday `< 24h` (`0 <= ref_dt - cur_week_start < 24h`) prior-week lookback via `(cur_week_start - timedelta(days=7)).isocalendar()` (safe across 53-week ISO year rollovers); preserves naive local vs tz-aware UTC/offset cutoffs with `-1s` (`Sunday 23:59:59`) strict `< Monday 00:00:00` boundary; preserves existing fallback chain (`root -> develop -> HEAD`).
* **`tools/verify_requirement_governance.py` (`808 <= 815` LoC)**: Re-exported `_ISO_WEEK_RE` and `parse_iso_week`.
* **`tools/_governance/cli.py` (`973 <= 980` LoC)**:
  * Added `--week <YYYY-KWww>` option and updated `--weekly` help text (**G3**); validates `--week` immediately via `gov.parse_iso_week()` (`parser.error`, exit `2`) even when `--base-ref` is explicit.
  * Enforced strict precedence (`--base-ref` > `--week` > `--weekly` Monday lookback > `"develop"`), preserving `weekly=True` multi-commit semantics and gating all `INFO:` prints on `not getattr(args, "coverage_json", False)` (**G2**).
  * Added `and not week_explicit` to `run_all_quality` (`cli.py:617`) so standalone `--week <YYYY-KWww> --check-req-quality` stays diff-scoped (**G4**).
* **`tools/test_verify_requirement_governance.py` (`10,857 <= 10,880` LoC, `+142 <= +165` net LoC — G5)**: Updated `TST-PRO-154.2` mid-week date to Tuesday `2026-12-08 15:00` and added `TestATT11005WeeklyBaseRefAndWeekSelector` (`@tst("TST-PRO-198.1"`–`.3")`, `Rule 8.10.3` synthetic tempdirs only, `0` net-new `tools/*.py` scripts per `Rule 8.10.2`).

---

## 2. Verification Results & Traceability Matrix
| Check / Test Scope | Result | Evidence / Details |
| :--- | :---: | :--- |
| `python3 -m unittest -v tools/test_verify_requirement_governance.py` | **PASS** | **`201/201` tests PASS** (`0` failures, `0` skipped, `63.53s`), incl. `TST-PRO-198.1`, `TST-PRO-198.2` (**G1**, **G2**, **G4**), `TST-PRO-198.3` (Monday `<24h` naive+UTC, Tuesday `>=24h`, strict `00:00:00`, `2027-KW01 -> 2026-KW53`), and `TST-PRO-154.2`. |
| `python3 device_testing/agent_emulator.py check-install-required --base sprint/2027-01-01_01_Früh --head HEAD` | **PASS** | `INSTALL_REQUIRED=false` (non-UI/non-runtime Python tooling & living docs diff; `0` `app/src/**` or `strings*.xml` edits). |
| `python3 tools/verify_requirement_governance.py --sync-indexes` | **PASS** | `100%` master-table & shard parity (`1,734` REQs / `1,747` TSTs); `REQ-PRO-198` & `TST-PRO-198` `[Verified]`. |
| `python3 tools/verify_requirement_governance.py --weekly --week 2026-KW52 --offline --check-retro-allowlist` | **VERIFIED** | Printed `INFO: --weekly resolved base-ref to 2026-KW52 (pre-2026-12-21 commit 0905dcb8).` and audited full KW52 ceremony range (surfacing pre-existing `1bc12e9f`). |
| `python3 tools/auto_gate.py --ticket ATT-11005 --tier tier-a --base-ref sprint/2027-01-01_01_Früh --write-bundle --advance-jira --as agent1` | **PASS** | Automated governance, diff-scoped tests & SHA-256 evidence bundle archived at [`docs/engineering/test_evidence/tickets/ATT-11005/`](../test_evidence/tickets/ATT-11005/). |

---

## 3. Full KW52 Range Re-Verification (`4d948cba..HEAD`, Acceptance Criterion 4)
Executed `python3 tools/verify_requirement_governance.py --weekly --base-ref 4d948cba --offline` over the full `374`-commit range since `4d948cba` (`2026-12-21 07:53 +0100`, KW51 baseline) on `feature/ATT-11005`:
* **Base-Ref Honored**: Line 1 emitted `INFO: --weekly honoring explicit --base-ref '4d948cba'.` (restoring `100%` coverage across `374` commits, `167` new `@Composable`s, `443` governed PNGs, `76` work-product headers, `1,734` requirements passing `Q1`–`Q5`, and `104` modified REQs with multi-commit archaeology skip).
* **Outcome (`EXIT_CODE=1`, `0` errors from `ATT-11005`; `22` pre-existing historical findings surfaced across `4d948cba..HEAD`)**:

| Error Class (Grouped `--weekly` Summary Table) | Count | Pre-Existing Historical Causes Surfaced (Out of Scope for `ATT-11005`) |
| :--- | ---: | :--- |
| Other Governance Errors | 7 | `TST-PRO-190`/`191`/`192`/`197` pending weekly Python baseline rerun (`4`) + pre-existing `V5.0.0` release/backport trailer checks (`3`). |
| Commit Hygiene (`REQ-PRO-121.3` / `REQ-PRO-151.2`) | 5 | `chore(release): ATT-5314` (`508173c9`) + `V5.0.0` cherry-pick/backport commits (`62524568`, `a0d743a9`, `bd4b53db`, `4e0e12e3`, `88d9f3fa`). |
| Ticket Evidence Bundles | 5 | `d32d68c1` (`ATT-10554`), `ATT-10139`, `ATT-5314`, `ATT-10434`. |
| Architecture / System Spec Grounding | 4 | `docs/architecture/detailed_design/persistence_managers.md` (`*_preferences.xml`, `${context.packageName}_preferences.xml`). |
| Repository Encapsulation (`Rule 81`) | 1 | `HrvReadinessRepository.kt` non-private `val previousManagedDb`. |
| **Total Errors** | **22** | *(Plus pre-existing `Commit 1bc12e9f: ERROR:` retro-allowlist violation on `ATT-10975`.)* |

---

## 4. Machine Evidence Bundle & Branch State
* **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-11005/`](../test_evidence/tickets/ATT-11005/) (`evidence_summary.json`, `python_junit_summary.json`, SHA-256 `manifest.json`).
* **Branch Preservation (`REQ-PRO-125`)**: All changes committed cleanly on `feature/ATT-11005`; `sprint/2027-01-01_01_Früh` untouched pending Stage 6 Cold Final Review `PASS`.
