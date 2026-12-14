# Baseline Content Manifest: sprint/2026-12-14_01_Früh

- **Baseline Tag**: `sprint/2026-12-14_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `fd5ce2c93187e947cb379b71f71425077fa7c1dc` — Merge branch 'sprint/2026-12-14_01_Früh' into develop (2026-12-14T15:31:05+01:00)
- **Generated (UTC)**: `2026-12-14T15:01:10Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Daily Tier-2 Gate`
- **Cumulative Diff Base**: `sprint/2026-12-13_02_Spät` (192 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1589 | 1454 | 120 | 1 |
| `docs/tests.md` | 1602 | 1559 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-14_01_Früh.md`
- **Test Evidence Summary**: PASS (768/768 passed, 0 failures, 0 errors)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-13_02_Spät/manifest.md` (`sprint/2026-12-13_02_Spät`, PASS (616/616 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 12
  - `ATT-10482`: `docs/engineering/test_evidence/tickets/ATT-10482/` — PASS (SHA-256 verified @ e2d1cdaa)
  - `ATT-10478`: `docs/engineering/test_evidence/tickets/ATT-10478/` — PASS (SHA-256 verified @ 78293499)
  - `ATT-10473`: `docs/engineering/test_evidence/tickets/ATT-10473/` — PASS (SHA-256 verified @ 3be7226a)
  - `ATT-8976`: `docs/engineering/test_evidence/tickets/ATT-8976/` — PASS (SHA-256 verified @ b7b30cad)
  - `ATT-10487`: `docs/engineering/test_evidence/tickets/ATT-10487/` — PASS (SHA-256 verified @ cd06ab8b)
  - `ATT-10385`: `docs/engineering/test_evidence/tickets/ATT-10385/` — PASS (SHA-256 verified @ 2ec55bfa)
  - `ATT-10481`: `docs/engineering/test_evidence/tickets/ATT-10481/` — PASS (SHA-256 verified @ 93a36fbc)
  - `ATT-10490`: `docs/engineering/test_evidence/tickets/ATT-10490/` — PASS (SHA-256 verified @ a9f98d6e)
  - `ATT-10477`: `docs/engineering/test_evidence/tickets/ATT-10477/` — PASS (SHA-256 verified @ 273a6f18)
  - `ATT-8977`: `docs/engineering/test_evidence/tickets/ATT-8977/` — PASS (SHA-256 verified @ 296405e9)
  - `ATT-10521`: `docs/engineering/test_evidence/tickets/ATT-10521/` — INVALID (verdict=FAIL)
  - `ATT-10384`: `docs/engineering/test_evidence/tickets/ATT-10384/` — PASS (SHA-256 verified @ 9eee4915)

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
- **Open Release Deviations**: 1
  - **OPEN DEVIATION**: Weekly PO Decision Session `2026-KW50` — `NOT_PERFORMED` (PO session not performed) (ATT-9516 / SUP.8)
