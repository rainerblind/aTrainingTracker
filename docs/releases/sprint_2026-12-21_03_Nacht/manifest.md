# Baseline Content Manifest: sprint/2026-12-21_03_Nacht

- **Baseline Tag**: `sprint/2026-12-21_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `ede0ee72097e409bd320e3306cda9cd538e8c728` — Merge branch 'sprint/2026-12-21_03_Nacht' into develop (ATT-10837) (2026-12-22T05:20:05+01:00)
- **Generated (UTC)**: `2026-12-22T04:20:42Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-21_02_Spät` (21 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1638 | 1500 | 116 | 1 |
| `docs/tests.md` | 1651 | 1608 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (3 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-21_02_Spät/manifest.md` (`sprint/2026-12-21_02_Spät`, PASS (1051/1051 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 3
  - `ATT-10823`: `docs/engineering/test_evidence/tickets/ATT-10823/` — PASS (SHA-256 verified @ c43a5908)
  - `ATT-10831`: `docs/engineering/test_evidence/tickets/ATT-10831/` — PASS (SHA-256 verified @ 4d71c807)
  - `ATT-10793`: `docs/engineering/test_evidence/tickets/ATT-10793/` — PASS (SHA-256 verified @ 36a3a5be)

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
