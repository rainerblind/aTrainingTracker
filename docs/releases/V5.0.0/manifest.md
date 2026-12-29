# Baseline Content Manifest: V5.0.0

- **Baseline Tag**: `V5.0.0` (Type: `release`, Git Tag Type: `tag`)
- **Baseline Commit**: `a5cc2c6ae2f65eeadd3bb90faca441a2e452b595` — ATT-5314: Merge branch 'release/V5.0.0__277' into master (Release V5.0.0) (2026-12-29T23:19:24+01:00)
- **Generated (UTC)**: `2026-12-29T22:23:05Z`
- **Governance Status (`verify_requirement_governance.py`)**: `FAIL (exit 1)`
- **Governance Failure Diagnostics**:
  - `ERROR: Tier-A commit 7231ea8a ('ATT-5314: Bump V5.0.0 versionCode 276 -> 277 (276 consumed by KW52 Play Beta)') has vendorless 'Reviewed-by' trailer 'Rainer Blind (PO)' (requires '<vendor>/<model>', e.g. 'anthropic/claude-sonnet-5-5-high...`
  - `ERROR: Commit 508173c9 ('chore(release): ATT-5314 finalize V5.0.0 verification summary, SPL.2 approval & contract test parity') modifies gated code/test/build path(s) inside a chore(...) commit without a dedicated ticket gate (REQ-PRO-15...`
  - `ERROR: Commit 62524568 ('ATT-11015: Non-monolithic short-batch WorkoutClusterEngine history migration, resumability & startup short-circuit guard (backport ed14fa9a onto release/V5.0.0__276)') is missing mandatory agent trailer(s): Agent...`
  - `ERROR: Commit a0d743a9 ('ATT-11010: Harden ATT_FUSED sport discriminator against non-hw BIKE flips & urban slow-walk pinning (cherry-pick 5ab07906 onto release/V5.0.0__276)') is missing mandatory agent trailer(s): Agent-Role:, Agent-Mode...`
  - `ERROR: Commit bd4b53db ('ATT-11014: MigrationEngine: Remap cross-variant *_preferences.xml to target packageName on .attbackup restore') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
  - `ERROR: Commit 4e0e12e3 ('ATT-10993: Adapt PedalPowerBalanceChartAndScrubberTest to pre-ATT-10238 release/V5.0.0__276 chart API') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
  - `ERROR: Commit 88d9f3fa ('ATT-5314: Release: Update version to 5.0.0') is missing mandatory agent trailer(s): Agent-Role:, Agent-Model:, Reviewed-by: (ATT-9525 / C-11).`
- **Governance Disposition**: `PENDING (requires accepted-deviation:<KEY> or fixed-by:<sha>)`

## 1. Living Documentation & Traceability Inventory

| Artifact | Total | Verified | Implemented | Planned |
| :--- | :---: | :---: | :---: | :---: |
| `docs/requirements.md` | 1664 | 1526 | 116 | 1 |
| `docs/tests.md` | 1677 | 1634 | 35 | 8 |

## 2. Verification & Test Evidence
- **Test Evidence Artifact**: `docs/releases/V5.0.0/verification_summary.md`
- **Test Evidence Summary**: Present
- **Release Verification Summary**: `docs/releases/V5.0.0/verification_summary.md`
- **SYS.5 Verification Record**: `docs/releases/V5.0.0/sys_verification_record.md`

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
  - **OPEN DEVIATION**: Weekly PO Decision Session `2026-KW52` — `NOT_PERFORMED` (PO session not performed (missing weekly record)) [missing_prior_week] (ATT-9516 / SUP.8)
  - Governance verification failed (FAIL (exit 1)): ERROR: Tier-A commit 7231ea8a ('ATT-5314: Bump V5.0.0 versionCode 276 -> 277 (276 consumed by KW52 Play Beta)') has vendorless 'Reviewed-by' trailer 'Rainer Blind (PO)' (requires '<vendor>/<model>', e.g. 'anthropic/claude-sonnet-5-5-high... [disposition: PENDING]
