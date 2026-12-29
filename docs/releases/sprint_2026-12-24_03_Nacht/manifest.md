# Baseline Content Manifest: sprint/2026-12-24_03_Nacht

- **Baseline Tag**: `sprint/2026-12-24_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `0bd777913f77389ee9d7b441eb54d0c51bacbf34` — Merge branch 'sprint/2026-12-24_03_Nacht' into develop (2026-12-25T05:15:05+01:00)
- **Generated (UTC)**: `2026-12-25T04:15:42Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-24_02_Spät` (43 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1658 | 1520 | 116 | 1 |
| `docs/tests.md` | 1671 | 1628 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (7 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-24_02_Spät/manifest.md` (`sprint/2026-12-24_02_Spät`, PASS (1411/1411 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 7
  - `ATT-10915`: `docs/engineering/test_evidence/tickets/ATT-10915/` — PASS (SHA-256 verified @ b5b8f7c0)
  - `ATT-10914`: `docs/engineering/test_evidence/tickets/ATT-10914/` — PASS (SHA-256 verified @ 6644a812)
  - `ATT-10926`: `docs/engineering/test_evidence/tickets/ATT-10926/` — PASS (SHA-256 verified @ 890ed6eb)
  - `ATT-10890`: `docs/engineering/test_evidence/tickets/ATT-10890/` — PASS (SHA-256 verified @ b6b4f8df)
  - `ATT-10888`: `docs/engineering/test_evidence/tickets/ATT-10888/` — PASS (SHA-256 verified @ 9bc2064d)
  - `ATT-10887`: `docs/engineering/test_evidence/tickets/ATT-10887/` — PASS (SHA-256 verified @ 96363b86)
  - `ATT-10886`: `docs/engineering/test_evidence/tickets/ATT-10886/` — PASS (SHA-256 verified @ 925e83a5)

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
