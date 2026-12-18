# Baseline Content Manifest: sprint/2026-12-17_03_Nacht

- **Baseline Tag**: `sprint/2026-12-17_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `4dd858377e2c59987ad77dd5be012d4c804a63a5` — Merge branch 'sprint/2026-12-17_03_Nacht' into develop (2026-12-18T05:17:20+01:00)
- **Generated (UTC)**: `2026-12-18T04:17:54Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-17_02_Spät` (54 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1615 | 1477 | 116 | 1 |
| `docs/tests.md` | 1628 | 1585 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (6 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-17_02_Spät/manifest.md` (`sprint/2026-12-17_02_Spät`, PASS (952/952 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 6
  - `ATT-10690`: `docs/engineering/test_evidence/tickets/ATT-10690/` — PASS (SHA-256 verified @ 94ac1b95)
  - `ATT-10683`: `docs/engineering/test_evidence/tickets/ATT-10683/` — PASS (SHA-256 verified @ e18a9309)
  - `ATT-10628`: `docs/engineering/test_evidence/tickets/ATT-10628/` — PASS (SHA-256 verified @ b578d68c)
  - `ATT-10681`: `docs/engineering/test_evidence/tickets/ATT-10681/` — PASS (SHA-256 verified @ 9b03a97d)
  - `ATT-10682`: `docs/engineering/test_evidence/tickets/ATT-10682/` — PASS (SHA-256 verified @ c3869b06)
  - `ATT-10629`: `docs/engineering/test_evidence/tickets/ATT-10629/` — PASS (SHA-256 verified @ 54e0529c)

## 3. Open Risks & Deviations
- **Active High/Medium Risks (`docs/management/risk_register.md`)**: 8
  - RISK-001 (Medium, E=12): Single Human Release & Key Bottleneck
  - RISK-002 (Medium, E=12): AI Model Drift & Context Compaction Errors
  - RISK-003 (Medium, E=12): Google Play Policy & Foreground Service Restrictions
  - RISK-004 (Medium, E=9): Bluetooth LE & ANT+ Peripheral Fragmentation
  - RISK-006 (Medium, E=10): SQLite Schema Migration Incompatibilities
  - RISK-008 (Medium, E=12): Human Product Owner Review & M4 Field-Test Bottleneck
  - RISK-009 (Medium, E=8): Quality Gate Rubber-Stamping & Lack of Adversarial Scrutiny
  - RISK-011 (Medium, E=8): AI Provider Rate Limits, Quota Exhaustion & Model API Shifts
- **Open Release Deviations**: 0
