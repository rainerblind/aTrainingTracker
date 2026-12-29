# Baseline Content Manifest: sprint/2026-12-16_02_Spät

- **Baseline Tag**: `sprint/2026-12-16_02_Spät` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `a1a5972bbed142c9ef5d97f5ac61c9964cf500fa` — Merge branch 'sprint/2026-12-16_02_Spät' into develop (2026-12-16T23:17:17+01:00)
- **Generated (UTC)**: `2026-12-16T22:17:53Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Daily Tier-2 Gate`
- **Cumulative Diff Base**: `sprint/2026-12-15_02_Spät` (216 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1606 | 1468 | 116 | 1 |
| `docs/tests.md` | 1619 | 1576 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-16_02_Spät.md`
- **Test Evidence Summary**: PASS (1245/1245 passed, 0 failures, 0 errors)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-15_02_Spät/manifest.md` (`sprint/2026-12-15_02_Spät`, PASS (802/802 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 7
  - `ATT-10234`: `docs/engineering/test_evidence/tickets/ATT-10234/` — PASS (SHA-256 verified @ 695bfd85)
  - `ATT-10250`: `docs/engineering/test_evidence/tickets/ATT-10250/` — PASS (SHA-256 verified @ e5fb7df8)
  - `ATT-10247`: `docs/engineering/test_evidence/tickets/ATT-10247/` — PASS (SHA-256 verified @ 9ef3826f)
  - `ATT-10232`: `docs/engineering/test_evidence/tickets/ATT-10232/` — PASS (SHA-256 verified @ 1fe0595e)
  - `ATT-10235`: `docs/engineering/test_evidence/tickets/ATT-10235/` — PASS (SHA-256 verified @ e70ec33f)
  - `ATT-10292`: `docs/engineering/test_evidence/tickets/ATT-10292/` — PASS (SHA-256 verified @ 8db6ad42)
  - `ATT-10447`: `docs/engineering/test_evidence/tickets/ATT-10447/` — PASS (SHA-256 verified @ 9d7ae298)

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
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 59 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `59` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
