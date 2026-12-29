# Baseline Content Manifest: sprint/2026-12-19_02_Spät

- **Baseline Tag**: `sprint/2026-12-19_02_Spät` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `2d8e8957670dff535cbb798a1bdcd4fe60bd02ff` — Merge branch 'sprint/2026-12-19_02_Spät' into develop (2026-12-19T22:53:16+01:00)
- **Generated (UTC)**: `2026-12-19T21:54:40Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Governance Failure Diagnostics**:
  - `ERROR: Commit fdf5991e ('ATT-9882: Remove ASPICE wording from README Sponsors bullet') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
  - `ERROR: Commit 5b708e67 ('ATT-9882: Add GitHub Sponsors FUNDING.yml and README link') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
  - `ERROR: Per-ticket evidence manifest missing: docs/engineering/test_evidence/tickets/ATT-9882/manifest.json`
- **Governance Disposition**: `accepted-deviation:ATT-9882`
- **Tier-2 Mode**: `Daily Tier-2 Gate`
- **Cumulative Diff Base**: `sprint/2026-12-18_02_Spät` (95 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1623 | 1485 | 116 | 1 |
| `docs/tests.md` | 1636 | 1593 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-19_02_Spät.md`
- **Test Evidence Summary**: PASS (1002/1002 passed, 0 failures, 0 errors)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-18_02_Spät/manifest.md` (`sprint/2026-12-18_02_Spät`, PASS (747/747 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 2
  - `ATT-10651`: `docs/engineering/test_evidence/tickets/ATT-10651/` — PASS (SHA-256 verified @ 9fa1e1dc)
  - `ATT-10745`: `docs/engineering/test_evidence/tickets/ATT-10745/` — PASS (SHA-256 verified @ 0e1ce14f)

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
