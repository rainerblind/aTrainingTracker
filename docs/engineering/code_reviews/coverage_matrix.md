# Codebase Audit Coverage Matrix: Weekly Dual-Vendor Code & Architecture Reviews

**Document ID**: `DOC-REV-CODE-MATRIX`  
**Version**: `1.0.5`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3`  
**Governing Ticket**: [ATT-8213](https://rainerblind.atlassian.net/browse/ATT-8213) | **Requirement**: `REQ-PRO-095`  
**Cadence**: Weekly ("in der Regel wöchentlich", $\le 7$ days)  
**Dual Vendors**: Current Top Model of Google Gemini + Current Top Model of Anthropic Claude (REQ-PRO-095.1 / ATT-8426)  
**Scope**: Full subsystem / package slice audits of the existing codebase alongside recent git diffs until 100% of packages are reviewed end-to-end (cycling continuously).

---

## Subsystem Package Coverage Matrix

| Subsystem Domain | Target Path(s) | Last Audited Date | Audited Commit SHA | Gemini Model | Claude Model | Status | Active / Next Target |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `tracker/` | `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/` | 2026-11-30 | `597e2032` | Gemini 4 Neon High | Claude Sonnet 5.5 High | `AUDITED` | - |
| `banalservice/` | `app/src/main/java/com/atrainingtracker/banalservice/` | 2026-12-05 | `8bc972cf` | Gemini 4 Neon High | Claude Opus 5.5 High | `AUDITED` | - |
| `database/` | `app/src/main/java/com/atrainingtracker/trainingtracker/database/` | 2026-12-05 | `8ba2a9ab` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |
| `repositories/` | `app/src/main/java/com/atrainingtracker/trainingtracker/repositories/` | 2026-12-05 | `d09cf20c` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |
| `ui/tracking/` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/` | 2026-12-05 | `6bd2029e` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |
| `ui/aftermath/` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/` | 2026-12-05 | `66c9b556` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |
| `exporter, cloud & onlinecommunities` | `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/`, `app/src/main/java/com/atrainingtracker/trainingtracker/cloud/`, `app/src/main/java/com/atrainingtracker/trainingtracker/onlinecommunities/` | 2026-12-06 | `3241b367` | Gemini 4 Neon High | PENDING / EXTERNAL HANDOFF REQUIRED (claude-opus-5-5-high conv 025bfdb5 stalled at step_index=0 despite 100% quota) | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |
| `segments & climbs` | `app/src/main/java/com/atrainingtracker/trainingtracker/segments/`, `app/src/main/java/com/atrainingtracker/trainingtracker/climbs/` | - | - | - | - | `UNREVIEWED` | `NEXT` |
| `ui/map/` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/` | 2026-12-07 | `6d69ed70` | Gemini 4 Neon High | PENDING / EXTERNAL HANDOFF REQUIRED (claude-opus-5-5-high probe 9df38fd0-72b6-4270-b013-a98502107de8 stalled at step_index=0 >10m despite 100% quota) | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |
| `ui/settings/` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/` | - | - | - | - | `UNREVIEWED` | - |
| `migration & tcx` | `app/src/main/java/com/atrainingtracker/trainingtracker/migration/`, `app/src/main/java/com/atrainingtracker/trainingtracker/tcx/` | 2026-12-06 | `9cccc9e3` | Gemini 4 Neon High | PENDING / EXTERNAL HANDOFF REQUIRED (M405 7b948c13, M402 9d965cab, M402 025bfdb5 stalled at step_index=0 despite 100% quota) | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |
| `routes, domain, physiology & geo` | `app/src/main/java/com/atrainingtracker/trainingtracker/routes/`, `app/src/main/java/com/atrainingtracker/trainingtracker/domain/`, `app/src/main/java/com/atrainingtracker/trainingtracker/physiology/`, `app/src/main/java/com/atrainingtracker/trainingtracker/zones/`, `app/src/main/java/com/atrainingtracker/trainingtracker/elevation/`, `app/src/main/java/com/atrainingtracker/trainingtracker/geo/`, `app/src/main/java/com/atrainingtracker/trainingtracker/location/` | 2026-12-06 | `659807d5` | Gemini 4 Neon High | PENDING / EXTERNAL HANDOFF REQUIRED (Claude Sonnet 5.5 High probe 42580ee8-d2f2-4777-ad0a-1cfbdb121204 & Opus probe 5ccb7bb6 stalled at step_index=0 despite 100% quota) | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |
| `app-core, settings & monetization` | `app/src/main/java/com/atrainingtracker/database/`, `app/src/main/java/com/atrainingtracker/util/`, `app/src/main/java/com/atrainingtracker/trainingtracker/MyHelper.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/MyPreferenceManager.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/MyUnits.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/TrackingMode.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/TrainingApplication.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/activities/`, `app/src/main/java/com/atrainingtracker/trainingtracker/settings/`, `app/src/main/java/com/atrainingtracker/trainingtracker/monetization/`, `app/src/main/java/com/atrainingtracker/trainingtracker/audio/`, `app/src/main/java/com/atrainingtracker/trainingtracker/batterysaver/`, `app/src/main/java/com/atrainingtracker/trainingtracker/notifications/`, `app/src/main/java/com/atrainingtracker/trainingtracker/security/`, `app/src/main/java/com/atrainingtracker/trainingtracker/helpers/`, `app/src/main/java/com/atrainingtracker/trainingtracker/util/`, `app/src/main/java/com/atrainingtracker/trainingtracker/dialogs/`, `app/src/main/java/com/atrainingtracker/trainingtracker/fragments/`, `app/src/main/java/com/atrainingtracker/trainingtracker/views/` | 2026-12-06 | `cc44dc88` | Gemini 4 Neon High | PENDING / EXTERNAL HANDOFF REQUIRED (Claude Opus 5.5 High probe 5ccb7bb6-680d-4482-8825-4b57fb832ccb stalled at step_index=0 despite 100% quota) | `PENDING / EXTERNAL HANDOFF REQUIRED` | - |
| `ui/components, common & shell` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/WorkoutNavigationEvents.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/common/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/theme/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/dialogs/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/util/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/navigation/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/onboarding/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/help/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/branding/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/ant/` | - | - | - | - | `UNREVIEWED` | - |
| `ui/athleteprofile & hrv` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/hrv/` | - | - | - | - | `UNREVIEWED` | - |
| `ui/sportingjourney & equipment` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/equipment/` | - | - | - | - | `UNREVIEWED` | - |
| `ui/routes, clusters, segments & locations` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/knownlocations/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/segments/`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/climbs/` | - | - | - | - | `UNREVIEWED` | - |
| `tools/` | `tools/` | - | - | - | - | `UNREVIEWED` | - |
| `test/` | `app/src/test/`, `app/src/androidTest/` | - | - | - | - | `UNREVIEWED` | - |

---

## Review Lifecycle & Status Transition
1. **Target Selection**: Automated tooling (`jira_util.py ensure-weekly-reviews` $\to$ `get_next_review_subsystem()`) scans this matrix in 3-tier priority order: (a) the first `UNREVIEWED` subsystem (so all packages receive an initial review pass first), (b) once zero `UNREVIEWED` rows remain, the `AUDITED_GEMINI_ONLY` subsystem with the oldest `Last Audited Date` (so slices missed by Claude receive priority on the next cycle), or (c) otherwise the `AUDITED` subsystem with the oldest `Last Audited Date`. The selected target is designated `NEXT` and pre-populated into the generated review ticket.
2. **Review Execution & Claude Non-Simulation Protocol**: Gemini and Claude conduct independent blind reviews covering:
   - Concurrency & Thread Safety (coroutine scopes, dispatchers, synchronized blocks)
   - Resource & Memory Leaks (SQLite cursors, broadcast receivers, SensorManager listeners)
   - Architectural Boundaries & Monolith Complexity (DRY, single responsibility, repository encapsulation)
   - Error Handling & Defensive Fallbacks (no silent exception swallowing)
   - Behavioral Test Coverage & Assertion Validity
   - **Claude Non-Simulation Mandate (`ATT-8426`, `ATT-10095`)**: Antigravity agents running on Google models SHALL NEVER simulate or fabricate Claude reviews (Finding K2 evidence integrity). If Anthropic Claude weekly quota is verified at `0%` via `swarm(action="models", all=true)` (`ATT-9546` / `ATT-10095`), Gemini may complete the full review alone, record `Claude Model: SKIPPED (claude_quota_exhausted)` and `Status: AUDITED_GEMINI_ONLY` in the review report and this matrix, and close the review ticket cleanly without simulating Claude. Otherwise, if external Claude execution is pending or unavailable without verified `0%` quota exhaustion, mark Claude review as `PENDING / EXTERNAL HANDOFF REQUIRED`. Subsystems may be marked `AUDITED` only when both vendor evaluations are completed.
3. **Reconciliation & Ticket Filing**: Findings are reconciled, documented in `YYYY-MM-DD_dual_vendor_code_review.md`, and filed into Jira as Backlog Bug/Improvement tickets (`ATT-*`).
4. **Matrix Update**: The reviewed row is updated to `AUDITED` (both vendor evaluations complete) or `AUDITED_GEMINI_ONLY` (when Claude quota was verified at `0%`, with `Claude Model` recorded as `SKIPPED (claude_quota_exhausted)`), updating `Last Audited Date`, `Audited Commit SHA`, and executed model versions.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-05 | AI Agent (`ATT-10090`) | `ATT-10090` | Initial KW49 coverage matrix updates through `ui/aftermath/`. |
| `1.0.1` | 2026-12-06 | Lane 3 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10185` | Added `DOC-REV-CODE-MATRIX` governance header and updated `exporter, cloud & onlinecommunities` row (`3241b367`, Gemini 4 Neon High complete; Anthropic Claude Opus 5.5 High `025bfdb5` truthfully recorded as `PENDING / EXTERNAL HANDOFF REQUIRED` after upstream stall at `step_index=0` despite `100%` quota); advanced `NEXT` to `segments & climbs`. |
| `1.0.2` | 2026-12-06 | Lane 3 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10181` | Updated `migration & tcx` row (`9cccc9e3`, Gemini 4 Neon High complete across 40/40 production files and 84/84 test files; Anthropic Claude truthfully recorded as `PENDING / EXTERNAL HANDOFF REQUIRED` citing sustained `RISK-011` upstream stalls `M405 7b948c13`, `M402 9d965cab`, `M402 025bfdb5` at `step_index=0` despite `100%` quota). |
| `1.0.3` | 2026-12-06 | Lane 2 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10179` | Updated `app-core, settings & monetization` row (`cc44dc88`, Gemini 4 Neon High complete across 61/61 production files and 91/91 direct test files; Anthropic Claude Opus 5.5 High probe `5ccb7bb6-680d-4482-8825-4b57fb832ccb` truthfully recorded as `PENDING / EXTERNAL HANDOFF REQUIRED` after stalling at `step_index=0` despite `100%` quota under sustained `RISK-011` outage). |
| `1.0.4` | 2026-12-06 | Lane 2 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10180` | Updated `routes, domain, physiology & geo` row (`659807d5`, Gemini 4 Neon High complete across 51/51 production files and 59/59 direct test files; Anthropic Claude Sonnet 5.5 High probe `42580ee8-d2f2-4777-ad0a-1cfbdb121204` & Opus probe `5ccb7bb6` truthfully recorded as `PENDING / EXTERNAL HANDOFF REQUIRED` after stalling at `step_index=0` despite `100%` quota under sustained `RISK-011` outage). |
| `1.0.5` | 2026-12-07 | Lane 2 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10183` | Updated `ui/map/` row (`6d69ed70`, Gemini 4 Neon High complete across 81/81 production files / `42,966 LoC` and 146/146 direct test files / `43,534 LoC`; Anthropic Claude truthfully recorded as `PENDING / EXTERNAL HANDOFF REQUIRED` after live Opus 5.5 High probe `9df38fd0-72b6-4270-b013-a98502107de8` stalled at `step_index=0` `> 10m` despite `100%` quota under sustained `RISK-011` outage). |
