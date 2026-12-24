# Baseline Content Manifest: sprint/2026-12-23_03_Nacht

- **Baseline Tag**: `sprint/2026-12-23_03_Nacht` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `819b3b177008225e6d1a200ae4fa8a56a521ca55` — Merge branch 'sprint/2026-12-23_03_Nacht' into develop (2026-12-24T05:15:32+01:00)
- **Generated (UTC)**: `2026-12-24T04:17:12Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Governance Failure Diagnostics**:
  - `ERROR: Commit e861348e ('docs(nfr): ATT-10434 attest all 7 SWE.6 Group B on-device NFRs on Pixel 10') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
- **Governance Disposition**: `accepted-deviation:ATT-10434`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-23_02_Spät` (45 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1652 | 1514 | 116 | 1 |
| `docs/tests.md` | 1665 | 1622 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (3 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-23_02_Spät/manifest.md` (`sprint/2026-12-23_02_Spät`, PASS (924/924 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 3
  - `ATT-10686`: `docs/engineering/test_evidence/tickets/ATT-10686/` — PASS (SHA-256 verified @ 2a538e8d)
  - `ATT-10894`: `docs/engineering/test_evidence/tickets/ATT-10894/` — PASS (SHA-256 verified @ 0660f1a5)
  - `ATT-10896`: `docs/engineering/test_evidence/tickets/ATT-10896/` — PASS (SHA-256 verified @ ece86c36)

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
- **Open Release Deviations**: 2
  - Governance verification failed (FAIL (exit 1)): ERROR: Commit e861348e ('docs(nfr): ATT-10434 attest all 7 SWE.6 Group B on-device NFRs on Pixel 10') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11). [disposition: accepted-deviation:ATT-10434]
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 60 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `60` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
