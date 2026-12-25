# Baseline Content Manifest: sprint/2026-12-25_01_Früh

- **Baseline Tag**: `sprint/2026-12-25_01_Früh` (Type: `sprint`, Git Tag Type: `tag`)
- **Baseline Commit**: `9e02c817de4eee8733a5c6df2bb93f50a660e45f` — Merge branch 'sprint/2026-12-25_01_Früh' into develop (ATT-10936: 17 sprint tickets / 36.0 SP) (2026-12-25T15:22:02+01:00)
- **Generated (UTC)**: `2026-12-25T14:22:43Z`
- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`
- **Tier-2 Mode**: `Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)`
- **Cumulative Diff Base**: `sprint/2026-12-24_02_Spät` (276 `app/` file(s) changed)

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1667 | 1529 | 116 | 1 |
| `docs/tests.md` | 1680 | 1637 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `N/A (Merge-Safety Gate — per-ticket SHA-256 bundles + latest Daily Tier-2 baseline)`
- **Test Evidence Summary**: Merge-Safety Gate PASS (15 per-ticket bundle(s) verified)
- **Latest Daily Tier-2 Baseline**: `docs/releases/sprint_2026-12-24_02_Spät/manifest.md` (`sprint/2026-12-24_02_Spät`, PASS (1411/1411 passed, 0 failures, 0 errors))
- **Per-Ticket Evidence Bundles**: 15
  - `ATT-10799`: `docs/engineering/test_evidence/tickets/ATT-10799/` — PASS (SHA-256 verified @ a8061a77)
  - `ATT-10791`: `docs/engineering/test_evidence/tickets/ATT-10791/` — PASS (SHA-256 verified @ c73a2ff3)
  - `ATT-10254`: `docs/engineering/test_evidence/tickets/ATT-10254/` — PASS (SHA-256 verified @ 40f7a8d5)
  - `ATT-10277`: `docs/engineering/test_evidence/tickets/ATT-10277/` — PASS (SHA-256 verified @ 51988424)
  - `ATT-10790`: `docs/engineering/test_evidence/tickets/ATT-10790/` — PASS (SHA-256 verified @ 744aeb68)
  - `ATT-10789`: `docs/engineering/test_evidence/tickets/ATT-10789/` — PASS (SHA-256 verified @ 436294ac)
  - `ATT-10664`: `docs/engineering/test_evidence/tickets/ATT-10664/` — PASS (SHA-256 verified @ 561011eb)
  - `ATT-10252`: `docs/engineering/test_evidence/tickets/ATT-10252/` — PASS (SHA-256 verified @ d2f35c32)
  - `ATT-10767`: `docs/engineering/test_evidence/tickets/ATT-10767/` — PASS (SHA-256 verified @ 7319e65b)
  - `ATT-10307`: `docs/engineering/test_evidence/tickets/ATT-10307/` — PASS (SHA-256 verified @ 37bd45ca)
  - `ATT-10296`: `docs/engineering/test_evidence/tickets/ATT-10296/` — PASS (SHA-256 verified @ b61301ed)
  - `ATT-10299`: `docs/engineering/test_evidence/tickets/ATT-10299/` — PASS (SHA-256 verified @ a723525d)
  - `ATT-10844`: `docs/engineering/test_evidence/tickets/ATT-10844/` — PASS (SHA-256 verified @ 1aa18671)
  - `ATT-10287`: `docs/engineering/test_evidence/tickets/ATT-10287/` — PASS (SHA-256 verified @ 4710038c)
  - `ATT-10666`: `docs/engineering/test_evidence/tickets/ATT-10666/` — PASS (SHA-256 verified @ 5ce1da97)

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
  - origin/develop sync lag exceeds 50 commits: local 'develop' is 64 commit(s) ahead and 0 commit(s) behind 'origin/develop'.
- **Remote Sync Lag (`origin/develop`)**: `WARNING` — local `develop` is `64` commit(s) ahead (> `50` threshold) and `0` behind `origin/develop` (`git push origin develop` recommended).
