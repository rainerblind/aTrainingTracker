# Baseline Content Manifest: sprint/2026-12-16_03_Nacht

- **Baseline Tag**: `sprint/2026-12-16_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `9a4b4726c319a81da3d952aa309a4f190f149539` — Merge branch 'sprint/2026-12-16_03_Nacht' into develop (2026-12-17T05:07:55+01:00)
- **Generated (UTC)**: `2026-12-17T04:08:29Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-16_02_Spät` (14 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1608 | 1470 | 116 | 1 |
| `docs/tests.md` | 1621 | 1578 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (3 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-16_02_Spät/manifest.md` (`sprint/2026-12-16_02_Spät`, PASS (1245/1245 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 3
  - `ATT-10626`: `docs/engineering/test_evidence/tickets/ATT-10626/` — PASS (SHA-256 verified @ 166fa7f8)
  - `ATT-10607`: `docs/engineering/test_evidence/tickets/ATT-10607/` — PASS (SHA-256 verified @ 0909a0ea)
  - `ATT-10249`: `docs/engineering/test_evidence/tickets/ATT-10249/` — PASS (SHA-256 verified @ aa6b1315)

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
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 67 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `67` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
