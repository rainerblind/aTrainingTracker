# Baseline Content Manifest: sprint/2026-12-20_02_Spät

- **Baseline Tag**: `sprint/2026-12-20_02_Spät` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `d9e3ec5ff932eedad2da0427256453b77fa71ed6` — Merge branch 'sprint/2026-12-20_02_Spät' into develop (2026-12-20T23:02:46+01:00)
- **Generated (UTC)**: `2026-12-20T22:04:10Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Governance Failure Diagnostics**:
  - `ERROR: Per-ticket evidence manifest missing: docs/engineering/test_evidence/tickets/ATT-10533/manifest.json`
- **Governance Disposition**: `fixed-by:2d4d7241`
- **Tier-2 Mode**: `Daily Tier-2 Gate`
- **Cumulative Diff Base**: `sprint/2026-12-19_02_Spät` (114 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1629 | 1491 | 116 | 1 |
| `docs/tests.md` | 1642 | 1599 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-20_02_Spät.md`
- **Test Evidence Summary**: PASS (840/840 passed, 0 failures, 0 errors)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-19_02_Spät/manifest.md` (`sprint/2026-12-19_02_Spät`, PASS (1002/1002 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 10
  - `ATT-10777`: `docs/engineering/test_evidence/tickets/ATT-10777/` — PASS (SHA-256 verified @ cca60eb3)
  - `ATT-10624`: `docs/engineering/test_evidence/tickets/ATT-10624/` — PASS (SHA-256 verified @ d7465cac)
  - `ATT-10632`: `docs/engineering/test_evidence/tickets/ATT-10632/` — PASS (SHA-256 verified @ 8974627f)
  - `ATT-10704`: `docs/engineering/test_evidence/tickets/ATT-10704/` — PASS (SHA-256 verified @ 766309e3)
  - `ATT-10699`: `docs/engineering/test_evidence/tickets/ATT-10699/` — PASS (SHA-256 verified @ d8b0041c)
  - `ATT-10701`: `docs/engineering/test_evidence/tickets/ATT-10701/` — PASS (SHA-256 verified @ 22fb0025)
  - `ATT-10653`: `docs/engineering/test_evidence/tickets/ATT-10653/` — PASS (SHA-256 verified @ f2270c19)
  - `ATT-10762`: `docs/engineering/test_evidence/tickets/ATT-10762/` — PASS (SHA-256 verified @ 2f8d4677)
  - `ATT-10778`: `docs/engineering/test_evidence/tickets/ATT-10778/` — PASS (SHA-256 verified @ d1fcc329)
  - `ATT-10700`: `docs/engineering/test_evidence/tickets/ATT-10700/` — PASS (SHA-256 verified @ 3f583ea0)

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
- **Open Release Deviations**: 2
  - Governance verification failed (FAIL (exit 1)): ERROR: Per-ticket evidence manifest missing: docs/engineering/test_evidence/tickets/ATT-10533/manifest.json
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 60 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `60` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
