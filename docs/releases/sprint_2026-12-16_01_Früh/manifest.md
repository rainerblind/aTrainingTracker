# Baseline Content Manifest: sprint/2026-12-16_01_Früh

- **Baseline Tag**: `sprint/2026-12-16_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `b219a52130d4685da4878fbaa3344289a785006e` — Merge branch 'sprint/2026-12-16_01_Früh' into develop (2026-12-16T15:17:45+01:00)
- **Generated (UTC)**: `2026-12-16T14:18:24Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-15_02_Spät` (130 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1601 | 1464 | 116 | 1 |
| `docs/tests.md` | 1614 | 1571 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (17 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-15_02_Spät/manifest.md` (`sprint/2026-12-15_02_Spät`, PASS (802/802 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 17
  - `ATT-10229`: `docs/engineering/test_evidence/tickets/ATT-10229/` — PASS (SHA-256 verified @ 69cda1e8)
  - `ATT-10239`: `docs/engineering/test_evidence/tickets/ATT-10239/` — PASS (SHA-256 verified @ ee4631e9)
  - `ATT-10208`: `docs/engineering/test_evidence/tickets/ATT-10208/` — PASS (SHA-256 verified @ 3990cb4c)
  - `ATT-10226`: `docs/engineering/test_evidence/tickets/ATT-10226/` — PASS (SHA-256 verified @ f5fb1dec)
  - `ATT-10446`: `docs/engineering/test_evidence/tickets/ATT-10446/` — PASS (SHA-256 verified @ 4fa0ef03)
  - `ATT-10225`: `docs/engineering/test_evidence/tickets/ATT-10225/` — PASS (SHA-256 verified @ a6c8bac4)
  - `ATT-10223`: `docs/engineering/test_evidence/tickets/ATT-10223/` — PASS (SHA-256 verified @ cf46c0ec)
  - `ATT-10218`: `docs/engineering/test_evidence/tickets/ATT-10218/` — PASS (SHA-256 verified @ 77bb3c1c)
  - `ATT-10524`: `docs/engineering/test_evidence/tickets/ATT-10524/` — PASS (SHA-256 verified @ d181a0f8)
  - `ATT-10445`: `docs/engineering/test_evidence/tickets/ATT-10445/` — PASS (SHA-256 verified @ fcbf6072)
  - `ATT-10444`: `docs/engineering/test_evidence/tickets/ATT-10444/` — PASS (SHA-256 verified @ 6b7e9641)
  - `ATT-10551`: `docs/engineering/test_evidence/tickets/ATT-10551/` — PASS (SHA-256 verified @ 0dc3e45a)
  - `ATT-10525`: `docs/engineering/test_evidence/tickets/ATT-10525/` — PASS (SHA-256 verified @ 93bfb0dd)
  - `ATT-10558`: `docs/engineering/test_evidence/tickets/ATT-10558/` — PASS (SHA-256 verified @ 92a4e0e1)
  - `ATT-5484`: `docs/engineering/test_evidence/tickets/ATT-5484/` — PASS (SHA-256 verified @ 55ee91ff)
  - `ATT-10564`: `docs/engineering/test_evidence/tickets/ATT-10564/` — PASS (SHA-256 verified @ 5443958a)
  - `ATT-10566`: `docs/engineering/test_evidence/tickets/ATT-10566/` — PASS (SHA-256 verified @ a3990c65)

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
