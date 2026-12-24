# Baseline Content Manifest: sprint/2026-12-24_01_Früh

- **Baseline Tag**: `sprint/2026-12-24_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `9d0db8862f0da6e14e13fac4e476487da8220f53` — Merge branch 'sprint/2026-12-24_01_Früh' into develop (2026-12-24T15:29:20+01:00)
- **Generated (UTC)**: `2026-12-24T14:29:59Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-23_02_Spät` (149 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1655 | 1517 | 116 | 1 |
| `docs/tests.md` | 1668 | 1625 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (11 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-23_02_Spät/manifest.md` (`sprint/2026-12-23_02_Spät`, PASS (924/924 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 11
  - `ATT-10869`: `docs/engineering/test_evidence/tickets/ATT-10869/` — PASS (SHA-256 verified @ 9ec5f409)
  - `ATT-10903`: `docs/engineering/test_evidence/tickets/ATT-10903/` — PASS (SHA-256 verified @ d97b2712)
  - `ATT-10893`: `docs/engineering/test_evidence/tickets/ATT-10893/` — PASS (SHA-256 verified @ 9434d3df)
  - `ATT-10904`: `docs/engineering/test_evidence/tickets/ATT-10904/` — PASS (SHA-256 verified @ 8bbbc0dd)
  - `ATT-10905`: `docs/engineering/test_evidence/tickets/ATT-10905/` — PASS (SHA-256 verified @ ddc29307)
  - `ATT-10892`: `docs/engineering/test_evidence/tickets/ATT-10892/` — PASS (SHA-256 verified @ 352c6848)
  - `ATT-10906`: `docs/engineering/test_evidence/tickets/ATT-10906/` — PASS (SHA-256 verified @ 021e9728)
  - `ATT-10901`: `docs/engineering/test_evidence/tickets/ATT-10901/` — PASS (SHA-256 verified @ 15b662fc)
  - `ATT-10840`: `docs/engineering/test_evidence/tickets/ATT-10840/` — PASS (SHA-256 verified @ 9f5b8543)
  - `ATT-10841`: `docs/engineering/test_evidence/tickets/ATT-10841/` — PASS (SHA-256 verified @ 065cef12)
  - `ATT-10895`: `docs/engineering/test_evidence/tickets/ATT-10895/` — PASS (SHA-256 verified @ 9c5e214e)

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
