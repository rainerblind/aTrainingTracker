# Baseline Content Manifest: sprint/2026-12-01_03_Nacht

- **Baseline Tag**: `sprint/2026-12-01_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `bd45b31de0768172855993593e3f92596d02266d` — Merge branch 'sprint/2026-12-01_03_Nacht' into develop (2026-12-02T05:30:30+01:00)
- **Generated (UTC)**: `2026-12-02T04:30:51Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1472 | 1349 | 122 | 1 |
| `docs/tests.md` | 1480 | 1436 | 36 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-01_03_Nacht.md`
- **Test Evidence Summary**: PASS (2691/2691 passed, 0 failures, 0 errors)

## 3. Open Risks & Deviations
- **Active High/Medium Risks (`docs/management/risk_register.md`)**: 9
  - RISK-001 (Medium, E=12): Single Human Release & Key Bottleneck
  - RISK-002 (Medium, E=12): AI Model Drift & Context Compaction Errors
  - RISK-003 (Medium, E=12): Google Play Policy & Foreground Service Restrictions
  - RISK-004 (Medium, E=9): Bluetooth LE & ANT+ Peripheral Fragmentation
  - RISK-006 (Medium, E=10): SQLite Schema Migration Incompatibilities
  - RISK-008 (Medium, E=12): Human Product Owner Review & M4 Field-Test Bottleneck
  - RISK-009 (Medium, E=8): Quality Gate Rubber-Stamping & Lack of Adversarial Scrutiny
  - RISK-011 (Medium, E=9): AI Provider Rate Limits, Quota Exhaustion & Model API Shifts
  - RISK-012 (High, E=15): Historical Git Credential Exposure (`e1a030ac`: Strava / Dropbox / Google Maps)
- **Open Release Deviations**: 2
  - **DEVIATION**: Latest emulator sweep `docs/engineering/emulator_sweeps/2026-11-29_sweep.md` verdict is `FAIL` (1/12 runs failed) — see sweep report for diagnostics (REQ-PRO-135 / SUP.9)
  - **OPEN DEVIATION**: Weekly PO Decision Session `2026-KW48` — `NOT_PERFORMED` (PO session not performed (missing weekly record)) [missing_prior_week] (ATT-9516 / SUP.8)
