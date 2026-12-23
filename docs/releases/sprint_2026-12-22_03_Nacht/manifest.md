# Baseline Content Manifest: sprint/2026-12-22_03_Nacht

- **Baseline Tag**: `sprint/2026-12-22_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `2e3e0d877d277db4e0c30c5583269c3304545b76` — Merge branch 'sprint/2026-12-22_03_Nacht' into develop (2026-12-23T05:18:25+01:00)
- **Generated (UTC)**: `2026-12-23T04:19:04Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-22_02_Spät` (48 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1643 | 1505 | 116 | 1 |
| `docs/tests.md` | 1656 | 1613 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (4 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-22_02_Spät/manifest.md` (`sprint/2026-12-22_02_Spät`, PASS (1515/1515 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 4
  - `ATT-10836`: `docs/engineering/test_evidence/tickets/ATT-10836/` — PASS (SHA-256 verified @ f3233bc5)
  - `ATT-10859`: `docs/engineering/test_evidence/tickets/ATT-10859/` — PASS (SHA-256 verified @ a20968f4)
  - `ATT-10858`: `docs/engineering/test_evidence/tickets/ATT-10858/` — PASS (SHA-256 verified @ 2ebf4bf0)
  - `ATT-10860`: `docs/engineering/test_evidence/tickets/ATT-10860/` — PASS (SHA-256 verified @ ed2683e4)

## 3. Open Risks & Deviations
- **Active High/Medium Risks (`docs/management/risk_register.md`)**: 9
  - RISK-001 (Medium, E=12): Single Human Release & Key Bottleneck
  - RISK-002 (Medium, E=12): AI Model Drift & Context Compaction Errors
  - RISK-003 (Medium, E=8): Google Play Policy & Foreground Service Restrictions
  - RISK-004 (Medium, E=9): Bluetooth LE & ANT+ Peripheral Fragmentation
  - RISK-006 (Medium, E=10): SQLite Schema Migration Incompatibilities
  - RISK-008 (Medium, E=12): Human Product Owner Review & M4 Field-Test Bottleneck
  - RISK-009 (Medium, E=12): Quality Gate Rubber-Stamping & Lack of Adversarial Scrutiny
  - RISK-011 (Medium, E=8): AI Provider Rate Limits, Quota Exhaustion & Model API Shifts
  - RISK-013 (Medium, E=12): V5.0.0 GA Schedule Slip Risk (`2026-12-28` Target)
- **Open Release Deviations**: 0
