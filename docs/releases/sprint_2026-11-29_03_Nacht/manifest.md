# Baseline Content Manifest: sprint/2026-11-29_03_Nacht

- **Baseline Tag**: `sprint/2026-11-29_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `0b03cca31ca11427b07dddb02eef47ae3f2f00e9` — Merge branch 'sprint/2026-11-29_03_Nacht' into develop (2026-11-30T05:51:09+01:00)
- **Generated (UTC)**: `2026-11-30T04:54:49Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1453 | 1328 | 124 | 1 |
| `docs/tests.md` | 1461 | 1417 | 36 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-11-29_03_Nacht.md`
- **Test Evidence Summary**: PASS (3142/3142 passed, 0 failures, 0 errors)

## 3. Open Risks & Deviations
- **Active High/Medium Risks (`docs/management/risk_register.md`)**: 10
  - RISK-001 (High, E=16): Single Human Release & Key Bottleneck
  - RISK-002 (High, E=16): AI Model Drift & Context Compaction Errors
  - RISK-003 (Medium, E=12): Google Play Policy & Foreground Service Restrictions
  - RISK-004 (Medium, E=9): Bluetooth LE & ANT+ Peripheral Fragmentation
  - RISK-006 (Medium, E=10): SQLite Schema Migration Incompatibilities
  - RISK-008 (Medium, E=12): Human Product Owner Review Bottleneck & Acceptance Backlog
  - RISK-009 (Medium, E=12): Quality Gate Rubber-Stamping & Lack of Adversarial Scrutiny
  - RISK-010 (Medium, E=9): Governance Rule Churn & Multi-Agent Divergence
  - RISK-011 (Medium, E=12): AI Provider Rate Limits, Quota Exhaustion & Model API Shifts
  - RISK-012 (High, E=15): Historical Git Credential Exposure (`e1a030ac`: Strava / Dropbox / Google Maps)
- **Open Release Deviations**: 1
  - **DEVIATION**: Latest emulator sweep `docs/engineering/emulator_sweeps/2026-11-29_sweep.md` verdict is `FAIL` (1/12 runs failed) — see sweep report for diagnostics (REQ-PRO-135 / SUP.9)
