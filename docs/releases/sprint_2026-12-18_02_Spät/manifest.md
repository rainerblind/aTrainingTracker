# Baseline Content Manifest: sprint/2026-12-18_02_Spät

- **Baseline Tag**: `sprint/2026-12-18_02_Spät` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `2e6992873807b0241a33cdf6db9c9799149e97bb` — Merge branch 'sprint/2026-12-18_02_Spät' into develop (2026-12-18T22:47:47+01:00)
- **Generated (UTC)**: `2026-12-18T21:48:21Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Daily Tier-2 Gate`
- **Cumulative Diff Base**: `sprint/2026-12-17_02_Spät` (140 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1619 | 1481 | 116 | 1 |
| `docs/tests.md` | 1632 | 1589 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-18_02_Spät.md`
- **Test Evidence Summary**: PASS (747/747 passed, 0 failures, 0 errors)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-17_02_Spät/manifest.md` (`sprint/2026-12-17_02_Spät`, PASS (952/952 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 4
  - `ATT-10710`: `docs/engineering/test_evidence/tickets/ATT-10710/` — PASS (SHA-256 verified @ 348bb236)
  - `ATT-10621`: `docs/engineering/test_evidence/tickets/ATT-10621/` — PASS (SHA-256 verified @ 0860f10f)
  - `ATT-10706`: `docs/engineering/test_evidence/tickets/ATT-10706/` — PASS (SHA-256 verified @ 6f3bc6e6)
  - `ATT-10709`: `docs/engineering/test_evidence/tickets/ATT-10709/` — PASS (SHA-256 verified @ f8926562)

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
- **Open Release Deviations**: 1
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 55 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `55` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
