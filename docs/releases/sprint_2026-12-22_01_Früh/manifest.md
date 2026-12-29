# Baseline Content Manifest: sprint/2026-12-22_01_Früh

- **Baseline Tag**: `sprint/2026-12-22_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `96d7b670fac95e35bb501ba80272a9c6ff21e247` — Merge branch 'sprint/2026-12-22_01_Früh' into develop (ATT-10839) (2026-12-22T15:20:05+01:00)
- **Generated (UTC)**: `2026-12-22T14:20:45Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-21_02_Spät` (46 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1638 | 1500 | 116 | 1 |
| `docs/tests.md` | 1651 | 1608 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (2 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-21_02_Spät/manifest.md` (`sprint/2026-12-21_02_Spät`, PASS (1051/1051 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 2
  - `ATT-10636`: `docs/engineering/test_evidence/tickets/ATT-10636/` — PASS (SHA-256 verified @ 92c3bd44)
  - `ATT-10753`: `docs/engineering/test_evidence/tickets/ATT-10753/` — PASS (SHA-256 verified @ 66a43b36)

## 3. Open Risks & Deviations
- **Active High/Medium Risks (`docs/management/risk_register.md`)**: 9
  - RISK-001 (Medium, E=12): Single Human Release & Key Bottleneck
  - RISK-002 (Medium, E=12): AI Model Drift & Context Compaction Errors
  - RISK-003 (Medium, E=8): Google Play Policy & Foreground Service Restrictions
  - RISK-004 (Medium, E=9): Bluetooth LE & ANT+ Peripheral Fragmentation
  - RISK-006 (Medium, E=10): SQLite Schema Migration Incompatibilities
  - RISK-008 (Medium, E=12): Human Product Owner Review & M4 Field-Test Bottleneck
  - RISK-009 (Medium, E=12): Quality Gate Rubber-Stamping & Lack of Adversarial Scrutiny
  - RISK-011 (Medium, E=8): AI Provider Rate Limits, Quota Exhaustion & Model API Shifts
  - RISK-013 (Medium, E=12): V5.0.0 GA Schedule Slip Risk (`2026-12-28` Target)
- **Open Release Deviations**: 1
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 52 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `52` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
