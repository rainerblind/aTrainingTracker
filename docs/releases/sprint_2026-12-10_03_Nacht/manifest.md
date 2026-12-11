# Baseline Content Manifest: sprint/2026-12-10_03_Nacht

- **Baseline Tag**: `sprint/2026-12-10_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `0e550c7bf2a1c745b6119b299cc5f04bfa5d5d69` — Merge branch 'sprint/2026-12-10_03_Nacht' into develop (2026-12-11T05:15:37+01:00)
- **Generated (UTC)**: `2026-12-11T04:18:10Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-10_02_Spät` (59 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1554 | 1419 | 120 | 1 |
| `docs/tests.md` | 1567 | 1524 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (9 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-10_02_Spät/manifest.md` (`sprint/2026-12-10_02_Spät`, CHECK (383/386 passed, 3 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 9
  - `ATT-10383`: `docs/engineering/test_evidence/tickets/ATT-10383/` — PASS (SHA-256 verified @ 40f5280f)
  - `ATT-9522`: `docs/engineering/test_evidence/tickets/ATT-9522/` — PASS (SHA-256 verified @ 8325c5d7)
  - `ATT-10388`: `docs/engineering/test_evidence/tickets/ATT-10388/` — PASS (SHA-256 verified @ 958b1a0a)
  - `ATT-10424`: `docs/engineering/test_evidence/tickets/ATT-10424/` — PASS (SHA-256 verified @ 27fd5294)
  - `ATT-10427`: `docs/engineering/test_evidence/tickets/ATT-10427/` — PASS (SHA-256 verified @ d6f63252)
  - `ATT-10428`: `docs/engineering/test_evidence/tickets/ATT-10428/` — PASS (SHA-256 verified @ d6ac7196)
  - `ATT-10431`: `docs/engineering/test_evidence/tickets/ATT-10431/` — PASS (SHA-256 verified @ 8e904944)
  - `ATT-10433`: `docs/engineering/test_evidence/tickets/ATT-10433/` — PASS (SHA-256 verified @ defef615)
  - `ATT-10430`: `docs/engineering/test_evidence/tickets/ATT-10430/` — PASS (SHA-256 verified @ 0d1a4116)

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
