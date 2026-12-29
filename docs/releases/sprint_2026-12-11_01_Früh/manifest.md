# Baseline Content Manifest: sprint/2026-12-11_01_Früh

- **Baseline Tag**: `sprint/2026-12-11_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `bd50ef295d7f68acf22a31e8cf72ccbbfc9aea8c` — Merge branch 'sprint/2026-12-11_01_Früh' into develop (2026-12-11T15:16:13+01:00)
- **Generated (UTC)**: `2026-12-11T14:18:06Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-10_02_Spät` (96 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1560 | 1425 | 120 | 1 |
| `docs/tests.md` | 1573 | 1530 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (11 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-10_02_Spät/manifest.md` (`sprint/2026-12-10_02_Spät`, CHECK (383/386 passed, 3 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 11
  - `ATT-10112`: `docs/engineering/test_evidence/tickets/ATT-10112/` — PASS (SHA-256 verified @ becafdee)
  - `ATT-10436`: `docs/engineering/test_evidence/tickets/ATT-10436/` — PASS (SHA-256 verified @ baa686be)
  - `ATT-10423`: `docs/engineering/test_evidence/tickets/ATT-10423/` — PASS (SHA-256 verified @ 69682b8d)
  - `ATT-10437`: `docs/engineering/test_evidence/tickets/ATT-10437/` — PASS (SHA-256 verified @ 0022b52c)
  - `ATT-10105`: `docs/engineering/test_evidence/tickets/ATT-10105/` — PASS (SHA-256 verified @ 740c485e)
  - `ATT-10448`: `docs/engineering/test_evidence/tickets/ATT-10448/` — PASS (SHA-256 verified @ 37fcb098)
  - `ATT-10381`: `docs/engineering/test_evidence/tickets/ATT-10381/` — PASS (SHA-256 verified @ 7904b2d5)
  - `ATT-10425`: `docs/engineering/test_evidence/tickets/ATT-10425/` — PASS (SHA-256 verified @ 26558627)
  - `ATT-10397`: `docs/engineering/test_evidence/tickets/ATT-10397/` — PASS (SHA-256 verified @ c55d22a4)
  - `ATT-10115`: `docs/engineering/test_evidence/tickets/ATT-10115/` — PASS (SHA-256 verified @ 32530cfe)
  - `ATT-10429`: `docs/engineering/test_evidence/tickets/ATT-10429/` — PASS (SHA-256 verified @ eb9e7fd0)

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
