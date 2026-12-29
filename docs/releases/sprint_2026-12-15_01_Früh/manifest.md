# Baseline Content Manifest: sprint/2026-12-15_01_Früh

- **Baseline Tag**: `sprint/2026-12-15_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `ef09d116a37f510c6c3f1a17719513ea3b772ad6` — Merge branch 'sprint/2026-12-15_01_Früh' into develop (2026-12-15T15:18:11+01:00)
- **Generated (UTC)**: `2026-12-15T14:18:39Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-14_02_Spät` (107 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1596 | 1461 | 120 | 1 |
| `docs/tests.md` | 1609 | 1566 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (8 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-14_02_Spät/manifest.md` (`sprint/2026-12-14_02_Spät`, PASS (1266/1266 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 8
  - `ATT-10549`: `docs/engineering/test_evidence/tickets/ATT-10549/` — PASS (SHA-256 verified @ 15a3d042)
  - `ATT-10498`: `docs/engineering/test_evidence/tickets/ATT-10498/` — PASS (SHA-256 verified @ e863fecd)
  - `ATT-10545`: `docs/engineering/test_evidence/tickets/ATT-10545/` — PASS (SHA-256 verified @ e1af64bb)
  - `ATT-10541`: `docs/engineering/test_evidence/tickets/ATT-10541/` — PASS (SHA-256 verified @ e2540621)
  - `ATT-10548`: `docs/engineering/test_evidence/tickets/ATT-10548/` — PASS (SHA-256 verified @ 56f055d6)
  - `ATT-10546`: `docs/engineering/test_evidence/tickets/ATT-10546/` — PASS (SHA-256 verified @ 3897fb89)
  - `ATT-10553`: `docs/engineering/test_evidence/tickets/ATT-10553/` — PASS (SHA-256 verified @ 92ec6b3b)
  - `ATT-10517`: `docs/engineering/test_evidence/tickets/ATT-10517/` — PASS (SHA-256 verified @ 2dfa2e9b)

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
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 81 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `81` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
