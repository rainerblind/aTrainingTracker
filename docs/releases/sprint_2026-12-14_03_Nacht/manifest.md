# Baseline Content Manifest: sprint/2026-12-14_03_Nacht

- **Baseline Tag**: `sprint/2026-12-14_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `d3b48378632220059d82374dc341d41fb9758aad` — Merge branch 'sprint/2026-12-14_03_Nacht' into develop (2026-12-15T05:30:16+01:00)
- **Generated (UTC)**: `2026-12-15T04:31:40Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-14_02_Spät` (60 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1593 | 1458 | 120 | 1 |
| `docs/tests.md` | 1606 | 1563 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (9 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-14_02_Spät/manifest.md` (`sprint/2026-12-14_02_Spät`, PASS (1266/1266 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 13
  - `ATT-10518`: `docs/engineering/test_evidence/tickets/ATT-10518/` — PASS (SHA-256 verified @ 9a6d4b4e)
  - `ATT-10557`: `docs/engineering/test_evidence/tickets/ATT-10557/` — PASS (SHA-256 verified @ c55765f6)
  - `ATT-10522`: `docs/engineering/test_evidence/tickets/ATT-10522/` — PASS (SHA-256 verified @ ea79a90d)
  - `ATT-9525`: `docs/engineering/test_evidence/tickets/ATT-9525/` — PASS (SHA-256 verified @ b7de46f8)
  - `ATT-10532`: `docs/engineering/test_evidence/tickets/ATT-10532/` — PASS (SHA-256 verified @ 33ce23fe)
  - `ATT-10480`: `docs/engineering/test_evidence/tickets/ATT-10480/` — PASS (SHA-256 verified @ 65f88c92)
  - `ATT-10537`: `docs/engineering/test_evidence/tickets/ATT-10537/` — PASS (SHA-256 verified @ 83fe1c2c)
  - `ATT-10547`: `docs/engineering/test_evidence/tickets/ATT-10547/` — PASS (SHA-256 verified @ 32dcf65e)
  - `ATT-10560`: `docs/engineering/test_evidence/tickets/ATT-10560/` — INVALID (verdict=FAIL)
  - `ATT-10561`: `docs/engineering/test_evidence/tickets/ATT-10561/` — INVALID (verdict=FAIL)
  - `ATT-10562`: `docs/engineering/test_evidence/tickets/ATT-10562/` — INVALID (verdict=FAIL)
  - `ATT-10563`: `docs/engineering/test_evidence/tickets/ATT-10563/` — INVALID (verdict=FAIL)
  - `ATT-10484`: `docs/engineering/test_evidence/tickets/ATT-10484/` — PASS (SHA-256 verified @ 4a5e9bd7)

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
