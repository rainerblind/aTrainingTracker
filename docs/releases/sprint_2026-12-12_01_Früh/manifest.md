# Baseline Content Manifest: sprint/2026-12-12_01_Früh

- **Baseline Tag**: `sprint/2026-12-12_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `5198a155dcdb0a2c75548dcbcc22be5f30f583e7` — Merge branch 'sprint/2026-12-12_01_Früh' into develop (2026-12-12T15:14:10+01:00)
- **Generated (UTC)**: `2026-12-12T14:14:39Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-11_02_Spät` (143 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1571 | 1436 | 120 | 1 |
| `docs/tests.md` | 1584 | 1541 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (4 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-11_02_Spät/manifest.md` (`sprint/2026-12-11_02_Spät`, PASS (1283/1283 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 4
  - `ATT-10055`: `docs/engineering/test_evidence/tickets/ATT-10055/` — PASS (SHA-256 verified @ e68d1ef4)
  - `ATT-10200`: `docs/engineering/test_evidence/tickets/ATT-10200/` — PASS (SHA-256 verified @ 95c75b1f)
  - `ATT-8194`: `docs/engineering/test_evidence/tickets/ATT-8194/` — PASS (SHA-256 verified @ ab4e2117)
  - `ATT-10463`: `docs/engineering/test_evidence/tickets/ATT-10463/` — PASS (SHA-256 verified @ 0ce08d46)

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
