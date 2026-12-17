# Baseline Content Manifest: sprint/2026-12-17_01_Früh

- **Baseline Tag**: `sprint/2026-12-17_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `1522ba669e1c528e42f1ef1bd30ec49002c7f7bb` — Merge branch 'sprint/2026-12-17_01_Früh' into develop (2026-12-17T15:33:09+01:00)
- **Generated (UTC)**: `2026-12-17T14:33:50Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-16_02_Spät` (69 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1612 | 1474 | 116 | 1 |
| `docs/tests.md` | 1625 | 1582 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (5 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-16_02_Spät/manifest.md` (`sprint/2026-12-16_02_Spät`, PASS (1245/1245 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 5
  - `ATT-10650`: `docs/engineering/test_evidence/tickets/ATT-10650/` — PASS (SHA-256 verified @ 09da6303)
  - `ATT-10639`: `docs/engineering/test_evidence/tickets/ATT-10639/` — PASS (SHA-256 verified @ 80dc02e9)
  - `ATT-10606`: `docs/engineering/test_evidence/tickets/ATT-10606/` — PASS (SHA-256 verified @ 3b390250)
  - `ATT-10630`: `docs/engineering/test_evidence/tickets/ATT-10630/` — PASS (SHA-256 verified @ f7f5b49a)
  - `ATT-10625`: `docs/engineering/test_evidence/tickets/ATT-10625/` — PASS (SHA-256 verified @ a1d184d1)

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
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 80 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `80` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
