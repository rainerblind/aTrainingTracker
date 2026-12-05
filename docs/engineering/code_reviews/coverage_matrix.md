# Codebase Audit Coverage Matrix: Weekly Dual-Vendor Code & Architecture Reviews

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
| `exporter/` | `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/` | - | - | - | - | `UNREVIEWED` | `NEXT` |
| `cloud/` | `app/src/main/java/com/atrainingtracker/trainingtracker/cloud/` | - | - | - | - | `UNREVIEWED` | - |
| `onlinecommunities/` | `app/src/main/java/com/atrainingtracker/trainingtracker/onlinecommunities/` | - | - | - | - | `UNREVIEWED` | - |
| `segments/` | `app/src/main/java/com/atrainingtracker/trainingtracker/segments/` | - | - | - | - | `UNREVIEWED` | - |
| `climbs/` | `app/src/main/java/com/atrainingtracker/trainingtracker/climbs/` | - | - | - | - | `UNREVIEWED` | - |
| `ui/tracking/` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/` (cockpit, telemetry) | 2026-12-05 | `6bd2029e` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |
| `ui/aftermath/` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/` (detail, summary, charts) | 2026-12-05 | `66c9b556` | Gemini 4 Neon High | SKIPPED (claude_quota_exhausted) | `AUDITED_GEMINI_ONLY` | - |
| `ui/settings/` | `app/src/main/java/com/atrainingtracker/trainingtracker/ui/` (settings, pairing) | - | - | - | - | `UNREVIEWED` | - |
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
