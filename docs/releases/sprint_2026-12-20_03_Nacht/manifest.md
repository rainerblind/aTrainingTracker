# Baseline Content Manifest: sprint/2026-12-20_03_Nacht

- **Baseline Tag**: `sprint/2026-12-20_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `6446624736c212d0958e0679b724c99709779e4c` — Merge branch 'sprint/2026-12-20_03_Nacht' into develop (2026-12-21T05:18:24+01:00)
- **Generated (UTC)**: `2026-12-21T04:18:58Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-20_02_Spät` (55 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1629 | 1491 | 116 | 1 |
| `docs/tests.md` | 1642 | 1599 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (4 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-20_02_Spät/manifest.md` (`sprint/2026-12-20_02_Spät`, PASS (840/840 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 4
  - `ATT-10692`: `docs/engineering/test_evidence/tickets/ATT-10692/` — PASS (SHA-256 verified @ 3aaaa7ba)
  - `ATT-10702`: `docs/engineering/test_evidence/tickets/ATT-10702/` — PASS (SHA-256 verified @ 453ac54c)
  - `ATT-10634`: `docs/engineering/test_evidence/tickets/ATT-10634/` — PASS (SHA-256 verified @ 3fb74336)
  - `ATT-10776`: `docs/engineering/test_evidence/tickets/ATT-10776/` — PASS (SHA-256 verified @ 05374145)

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
- **Open Release Deviations**: 1
  - **OPEN DEVIATION**: Weekly PO Decision Session `2026-KW51` — `NOT_PERFORMED` (PO session not performed (missing weekly record)) [missing_prior_week] (ATT-9516 / SUP.8)
