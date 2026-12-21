# Baseline Content Manifest: sprint/2026-12-19_03_Nacht

- **Baseline Tag**: `sprint/2026-12-19_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `96972d89a2b6ad169d5e1f3b429bc4ae9bcd74c4` — Merge branch 'sprint/2026-12-19_03_Nacht' into develop (2026-12-20T05:10:34+01:00)
- **Generated (UTC)**: `2026-12-20T04:11:56Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Governance Failure Diagnostics**:
  - `ERROR: Commit fdf5991e ('ATT-9882: Remove ASPICE wording from README Sponsors bullet') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
  - `ERROR: Commit 5b708e67 ('ATT-9882: Add GitHub Sponsors FUNDING.yml and README link') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
- **Governance Disposition**: `accepted-deviation:ATT-9882`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-19_02_Spät` (19 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1625 | 1487 | 116 | 1 |
| `docs/tests.md` | 1638 | 1595 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (2 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-19_02_Spät/manifest.md` (`sprint/2026-12-19_02_Spät`, PASS (1002/1002 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 2
  - `ATT-10623`: `docs/engineering/test_evidence/tickets/ATT-10623/` — PASS (SHA-256 verified @ badda71e)
  - `ATT-10720`: `docs/engineering/test_evidence/tickets/ATT-10720/` — PASS (SHA-256 verified @ d58fab99)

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
  - Governance verification failed (FAIL (exit 1)): ERROR: Commit fdf5991e ('ATT-9882: Remove ASPICE wording from README Sponsors bullet') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).
