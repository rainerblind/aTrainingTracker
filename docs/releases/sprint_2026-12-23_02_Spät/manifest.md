# Baseline Content Manifest: sprint/2026-12-23_02_Spät

- **Baseline Tag**: `sprint/2026-12-23_02_Spät` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `6e49ae5738a2d72bb500734c0553e2b3f8de6a20` — Merge branch 'sprint/2026-12-23_02_Spät' into develop (2026-12-23T23:00:58+01:00)
- **Generated (UTC)**: `2026-12-23T22:02:36Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Governance Failure Diagnostics**:
  - `ERROR: Commit e861348e ('docs(nfr): ATT-10434 attest all 7 SWE.6 Group B on-device NFRs on Pixel 10') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
- **Governance Disposition**: `accepted-deviation:ATT-10434`
- **Tier-2 Mode**: `Daily Tier-2 Gate`
- **Cumulative Diff Base**: `sprint/2026-12-22_02_Spät` (183 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1650 | 1512 | 116 | 1 |
| `docs/tests.md` | 1663 | 1620 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/engineering/test_evidence/sprint_2026-12-23_02_Spät.md`
- **Test Evidence Summary**: PASS (924/924 passed, 0 failures, 0 errors)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-22_02_Spät/manifest.md` (`sprint/2026-12-22_02_Spät`, PASS (1515/1515 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 7
  - `ATT-10870`: `docs/engineering/test_evidence/tickets/ATT-10870/` — PASS (SHA-256 verified @ 9673f191)
  - `ATT-10738`: `docs/engineering/test_evidence/tickets/ATT-10738/` — PASS (SHA-256 verified @ ce4ba592)
  - `ATT-10689`: `docs/engineering/test_evidence/tickets/ATT-10689/` — PASS (SHA-256 verified @ 6fbe64c1)
  - `ATT-10687`: `docs/engineering/test_evidence/tickets/ATT-10687/` — PASS (SHA-256 verified @ f0929c86)
  - `ATT-10737`: `docs/engineering/test_evidence/tickets/ATT-10737/` — PASS (SHA-256 verified @ b2c0f7a9)
  - `ATT-10871`: `docs/engineering/test_evidence/tickets/ATT-10871/` — PASS (SHA-256 verified @ ed5ed280)
  - `ATT-10735`: `docs/engineering/test_evidence/tickets/ATT-10735/` — PASS (SHA-256 verified @ e1ebd9a8)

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
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 53 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `53` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
