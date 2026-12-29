# Baseline Content Manifest: sprint/2026-12-11_03_Nacht

- **Baseline Tag**: `sprint/2026-12-11_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `6b261ce28a71075f3530a34532234b4ab9118021` — Merge branch 'sprint/2026-12-11_03_Nacht' into develop (2026-12-12T05:17:15+01:00)
- **Generated (UTC)**: `2026-12-12T04:17:56Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-11_02_Spät` (51 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1566 | 1431 | 120 | 1 |
| `docs/tests.md` | 1579 | 1536 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (6 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-11_02_Spät/manifest.md` (`sprint/2026-12-11_02_Spät`, PASS (1283/1283 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 6
  - `ATT-10458`: `docs/engineering/test_evidence/tickets/ATT-10458/` — PASS (SHA-256 verified @ 5dc8d866)
  - `ATT-10297`: `docs/engineering/test_evidence/tickets/ATT-10297/` — PASS (SHA-256 verified @ 34953c00)
  - `ATT-10199`: `docs/engineering/test_evidence/tickets/ATT-10199/` — PASS (SHA-256 verified @ 19a5ce8e)
  - `ATT-10212`: `docs/engineering/test_evidence/tickets/ATT-10212/` — PASS (SHA-256 verified @ f0c36b5b)
  - `ATT-10459`: `docs/engineering/test_evidence/tickets/ATT-10459/` — PASS (SHA-256 verified @ fa439ffb)
  - `ATT-10054`: `docs/engineering/test_evidence/tickets/ATT-10054/` — PASS (SHA-256 verified @ 3990ceba)

## 3. Open Risks & Deviations
- **Active High/Medium Risks (`docs/management/risk_register.md`)**: 8
  - RISK-001 (Medium, E=12): Single Human Release & Key Bottleneck
  - RISK-002 (Medium, E=12): AI Model Drift & Context Compaction Errors
  - RISK-003 (Medium, E=12): Google Play Policy & Foreground Service Restrictions
  - RISK-004 (Medium, E=9): Bluetooth LE & ANT+ Peripheral Fragmentation
  - RISK-006 (Medium, E=10): SQLite Schema Migration Incompatibilities
  - RISK-008 (Medium, E=12): Human Product Owner Review & M4 Field-Test Bottleneck
  - RISK-009 (Medium, E=8): Quality Gate Rubber-Stamping & Lack of Adversarial Scrutiny
  - RISK-011 (Medium, E=9): AI Provider Rate Limits, Quota Exhaustion & Model API Shifts
- **Open Release Deviations**: 0
