# Baseline Content Manifest: sprint/2026-12-13_01_Früh

- **Baseline Tag**: `sprint/2026-12-13_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `c095a106c358032be31bd2e12a2741b24fc7e3cf` — Merge branch 'sprint/2026-12-13_01_Früh' into develop (2026-12-13T15:08:03+01:00)
- **Generated (UTC)**: `2026-12-13T14:10:12Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-12_02_Spät` (70 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1576 | 1441 | 120 | 1 |
| `docs/tests.md` | 1589 | 1546 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (9 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-12_02_Spät/manifest.md` (`sprint/2026-12-12_02_Spät`, PASS (625/625 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 9
  - `ATT-10400`: `docs/engineering/test_evidence/tickets/ATT-10400/` — PASS (SHA-256 verified @ 8e40f1d0)
  - `ATT-10472`: `docs/engineering/test_evidence/tickets/ATT-10472/` — PASS (SHA-256 verified @ 56b6bac0)
  - `ATT-10461`: `docs/engineering/test_evidence/tickets/ATT-10461/` — PASS (SHA-256 verified @ c5256e9a)
  - `ATT-10339`: `docs/engineering/test_evidence/tickets/ATT-10339/` — PASS (SHA-256 verified @ 3d37f60c)
  - `ATT-10470`: `docs/engineering/test_evidence/tickets/ATT-10470/` — PASS (SHA-256 verified @ 7acd25a9)
  - `ATT-10399`: `docs/engineering/test_evidence/tickets/ATT-10399/` — PASS (SHA-256 verified @ 81ae62ed)
  - `ATT-10398`: `docs/engineering/test_evidence/tickets/ATT-10398/` — PASS (SHA-256 verified @ 2bf03b9d)
  - `ATT-10438`: `docs/engineering/test_evidence/tickets/ATT-10438/` — PASS (SHA-256 verified @ 342221eb)
  - `ATT-10471`: `docs/engineering/test_evidence/tickets/ATT-10471/` — PASS (SHA-256 verified @ b72b4033)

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
