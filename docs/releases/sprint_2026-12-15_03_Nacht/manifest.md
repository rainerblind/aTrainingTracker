# Baseline Content Manifest: sprint/2026-12-15_03_Nacht

- **Baseline Tag**: `sprint/2026-12-15_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `d8c67af67bd8f295dfde693d31be29d6b7d102e0` — Merge branch 'sprint/2026-12-15_03_Nacht' into develop (2026-12-16T05:16:16+01:00)
- **Generated (UTC)**: `2026-12-16T04:16:44Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-15_02_Spät` (25 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1599 | 1464 | 120 | 1 |
| `docs/tests.md` | 1612 | 1569 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (6 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-15_02_Spät/manifest.md` (`sprint/2026-12-15_02_Spät`, PASS (802/802 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 6
  - `ATT-10559`: `docs/engineering/test_evidence/tickets/ATT-10559/` — PASS (SHA-256 verified @ 9c6bbf49)
  - `ATT-10568`: `docs/engineering/test_evidence/tickets/ATT-10568/` — PASS (SHA-256 verified @ e16bba6c)
  - `ATT-10583`: `docs/engineering/test_evidence/tickets/ATT-10583/` — PASS (SHA-256 verified @ 08ace3a1)
  - `ATT-10579`: `docs/engineering/test_evidence/tickets/ATT-10579/` — PASS (SHA-256 verified @ 89c6e822)
  - `ATT-10539`: `docs/engineering/test_evidence/tickets/ATT-10539/` — PASS (SHA-256 verified @ 004c00ac)
  - `ATT-10581`: `docs/engineering/test_evidence/tickets/ATT-10581/` — PASS (SHA-256 verified @ 2e6d5819)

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
