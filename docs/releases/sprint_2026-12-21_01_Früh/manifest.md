# Baseline Content Manifest: sprint/2026-12-21_01_Früh

- **Baseline Tag**: `sprint/2026-12-21_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `aeb363d070006171f093934000b47a500dcb9beb` — Merge branch 'sprint/2026-12-21_01_Früh' into develop (ATT-10811) (2026-12-21T15:39:44+01:00)
- **Generated (UTC)**: `2026-12-21T14:40:29Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-20_02_Spät` (99 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1632 | 1494 | 116 | 1 |
| `docs/tests.md` | 1645 | 1602 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (7 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-20_02_Spät/manifest.md` (`sprint/2026-12-20_02_Spät`, PASS (840/840 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 7
  - `ATT-10796`: `docs/engineering/test_evidence/tickets/ATT-10796/` — PASS (SHA-256 verified @ a3f7b560)
  - `ATT-10792`: `docs/engineering/test_evidence/tickets/ATT-10792/` — PASS (SHA-256 verified @ e1253c6b)
  - `ATT-10751`: `docs/engineering/test_evidence/tickets/ATT-10751/` — PASS (SHA-256 verified @ 4a6ce65c)
  - `ATT-10732`: `docs/engineering/test_evidence/tickets/ATT-10732/` — PASS (SHA-256 verified @ 1a7652a1)
  - `ATT-10635`: `docs/engineering/test_evidence/tickets/ATT-10635/` — PASS (SHA-256 verified @ 499a8285)
  - `ATT-10754`: `docs/engineering/test_evidence/tickets/ATT-10754/` — PASS (SHA-256 verified @ 3cdc67fe)
  - `ATT-10719`: `docs/engineering/test_evidence/tickets/ATT-10719/` — PASS (SHA-256 verified @ 0f3fa2c2)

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
