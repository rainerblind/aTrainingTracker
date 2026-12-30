# Stage 5 Verification & Walkthrough — ATT-10407: Move App Device Testing & Sensor Simulator Scripts from `tools/` to `device_testing/`

**Ticket**: [ATT-10407](https://rainerblind.atlassian.net/browse/ATT-10407) (`2 SP`, `Verbesserung`, `tier-a`) | **Epic**: [ATT-10406](https://rainerblind.atlassian.net/browse/ATT-10406) (Wave 1.5) | **Target Release**: `V5.0.1`  
**Branch**: `feature/ATT-10407` (rebased onto `sprint/2026-12-30_02_Spät @ e3c67aa5`) | **Gate 3**: `ATT-11048` (`GATE_PASSED`)  
**Requirements / Tests**: `REQ-PRO-192` (`.1`–`.4`) / `TST-PRO-192` (`.1`–`.4`) — `[Verified]`  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10407/manifest.json`](../test_evidence/tickets/ATT-10407/manifest.json) | **Date**: 2026-12-30

---

## 1. Summary of Implemented Changes
1. **24-File Atomic Relocation & Zero Behavioral Cuts (`REQ-PRO-192.1`)**: Moved all `12` Android app device/sensor simulator scripts (`agent_emulator.py`, `replay_workout.py`, `simulate_kill.py`, `ble_hr_simulator.py`, `ble_power_simulator.py`, `ble_radar_simulator.py`, `fake_gps.py`, `run_multi_os_emulator_sweep.py`, `run_sys4_apk_integration.py`, `run_simulator_self_tests.py`, `extract_pixel_field_evidence.py`, `generate_promo_video.py`), all `11` matching `test_*.py` suites, and `sample_workout.tcx` via `git mv` from `tools/` to `device_testing/`, adding `device_testing/__init__.py` (`1` line) with `0` copies left in `tools/` and `0` behavioral cuts.
2. **Self-Contained Imports & Relative Paths (`REQ-PRO-192.2`)**: Updated cross-imports to `device_testing.*`, resolved `../tools/auto_gate.py` in `device_testing/agent_emulator.py`, updated default `device_testing/sample_workout.tcx` paths, and added `REPO_ROOT/tools` to `sys.path` in `@tst`-annotated moved suites so standalone `python3 -m unittest discover -s device_testing -p 'test_*.py'` passes without pre-set `PYTHONPATH`.
3. **Governance, Auto-Gate, Evidence & Lock Discovery Parity (`REQ-PRO-192.3`)**: Extended `tools/_governance/{tst_evidence_extract,tst_evidence_verify,living_docs_and_orphans,commit_hygiene,gate_and_audit_checks}.py`, `tools/auto_gate.py`, `tools/generate_test_evidence.py` (preserving `ATT-10140`'s `database`/`database.hrv` Kover additions cleanly), `tools/baseline_manager.py`, and `tools/parallel_sprint_lock.py` to discover, `@tst`-index, gate, and execute `device_testing/*.py` & `device_testing/test_*.py` alongside `tools/`.
4. **Active Reference Sync & `<= 15 KB` Rulebook Cap (`REQ-PRO-192.4`)**: Updated active references across `.agents/` (`7` files; `.agents/rules/aspice_governance.md` = **`15,110` B** `<= 15,360` B), `tools/` (`4` non-moved scripts/tests), `docs/management/` (`4` files incl. `tooling_and_doc_inventory.md` `v1.0.6` §2.2), active `docs/` (`9` files incl. `docs/system/sys_integration_tests.md`), `app/src/test/.../PromoVideoAssetsContractTest.kt`, and `app/src/androidTest/.../SystemInterfaceIntegrationAndroidTest.kt`. Left `tools/hoechstmass/` and immutable historical `docs/engineering/` & `docs/releases/V5.0.0/` records untouched.

---

## 2. Acceptance Criteria & Verification Matrix
| AC / Test ID | Scope & Verification Result | Status |
| :--- | :--- | :---: |
| `TST-PRO-192.1` (AC-1) | `0` moved simulator scripts/tests remain in `tools/`; all `24` files + `device_testing/__init__.py` exist in `device_testing/` (`generate_promo_video.py` executable bit preserved); verified via `tools/test_doc_and_system_contracts.py` (`@tst("TST-PRO-192.1")`) | **PASS** |
| `TST-PRO-192.2` (AC-3) | **Standalone `device_testing/` unittest suite (`11` modules)**: `python3 -m unittest discover -s device_testing -p 'test_*.py'` -> **`215/215` tests PASS** (`12.18s`, `0` failed, `0` skipped, `@tst("TST-PRO-192.2")`) | **PASS** |
| `TST-PRO-192.3` (Discovery) | **Full `tools/` unittest suite**: `python3 -m unittest discover -s tools -p 'test_*.py'` -> **`1,050/1,050` tests PASS** (`0` failed, `0` skipped), including `@tst("TST-PRO-192.3")` parity tests in `test_auto_gate.py`, `test_verify_requirement_governance.py`, `test_generate_test_evidence.py`, and `test_flock_serialization.py` (`1,265/1,265` combined Python tests PASS) | **PASS** |
| `TST-PRO-192.4` (AC-2 & Kotlin) | `git grep` confirms `0` stale active `tools/<simulator>.py` refs across `.agents/`, `.github/`, `app/src/`, `tools/`, `device_testing/`, `docs/management/`, and active `docs/`; `wc -c .agents/rules/aspice_governance.md` = **`15,110` B** (`<= 15,360` B); `verify_skills.py` **`13/13` PASS**; **Tier-1 Targeted Kotlin/Gradle Scope**: `:app:testPlayDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.build.PromoVideoAssetsContractTest"` (**`3/3` PASS**, `0.157s`) + `:app:compilePlayDebugAndroidTestKotlin` (**PASS**). | **PASS** |

---

## 3. Living Docs, Localization & Hardware Scope
* **Living Docs**: `REQ-PRO-192` (`docs/requirements/req_process_stability_part3.md` `v1.0.169`) and `TST-PRO-192` (`docs/tests/tst_process_stability_part2.md` `v1.0.295`) promoted to `[Verified]`; `docs/requirements.md` & `docs/tests.md` synchronized via `--sync-indexes`.
* **Localization / UI / Device**: `N/A — 0 UI, string, or app/src/main/ changes` (`device_testing/agent_emulator.py check-install-required` confirms non-UI/non-runtime diff; `0` new `tools/*.py` scripts; `0` `tools/hoechstmass/` edits; `ANT-Android-SDKs` intact at `160000`).
* **Branch State**: Committed cleanly on `feature/ATT-10407` with verified SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10407/manifest.json`); kept intact (not merged to `sprint/2026-12-30_02_Spät`) for Stage 6 Cold Review.
