# Baseline Content Manifest: sprint/2026-12-20_01_Früh

- **Baseline Tag**: `sprint/2026-12-20_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `8ca808b1a8074721eba405afd90bb3699a9f0e68` — Merge branch 'sprint/2026-12-20_01_Früh' into develop (2026-12-20T15:10:52+01:00)
- **Generated (UTC)**: `2026-12-20T14:12:13Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Governance Failure Diagnostics**:
  - `ERROR: Commit fdf5991e ('ATT-9882: Remove ASPICE wording from README Sponsors bullet') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
- **Governance Disposition**: `accepted-deviation:ATT-9882`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-19_02_Spät` (67 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1627 | 1489 | 116 | 1 |
| `docs/tests.md` | 1640 | 1597 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (6 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-19_02_Spät/manifest.md` (`sprint/2026-12-19_02_Spät`, PASS (1002/1002 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 6
  - `ATT-10654`: `docs/engineering/test_evidence/tickets/ATT-10654/` — PASS (SHA-256 verified @ 08d8539e)
  - `ATT-10755`: `docs/engineering/test_evidence/tickets/ATT-10755/` — PASS (SHA-256 verified @ 14e7ba65)
  - `ATT-10691`: `docs/engineering/test_evidence/tickets/ATT-10691/` — PASS (SHA-256 verified @ 2e8ed203)
  - `ATT-10761`: `docs/engineering/test_evidence/tickets/ATT-10761/` — PASS (SHA-256 verified @ a3705761)
  - `ATT-10655`: `docs/engineering/test_evidence/tickets/ATT-10655/` — PASS (SHA-256 verified @ d3e3d7e8)
  - `ATT-10718`: `docs/engineering/test_evidence/tickets/ATT-10718/` — PASS (SHA-256 verified @ ba9ec04e)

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
