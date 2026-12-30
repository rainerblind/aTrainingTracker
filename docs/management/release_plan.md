# V5.0.0 Product Release Plan & Project Plan

**Document ID**: `DOC-MGT-REL`  
**Version**: 2.2.5  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  
**Project**: aTrainingTracker (ATT)  
**Target Release**: `V5.0.0` (Target GA Date: **`2026-12-28` / `2026-12-29`**; Jira Version ID `10372` — see §2.1 RBAC note)  
**Configuration Item**: `docs/management/release_plan.md` (ASPICE 4.0 `MAN.3 BP2–BP8`, `SUP.8`, `SUP.10`)  
**Parent Epic**: `ATT-8138` (*ASPICE 4.0 Audit Remediation 2026-11*), `ATT-9494` (*ASPICE 4.0 Audit Remediation 2026-11-21*)  
**Associated Ticket**: `ATT-8162`, `ATT-8164`, `ATT-9494`, `ATT-9524`, `ATT-10381`, `ATT-10246`, `ATT-10514`, `ATT-10518`, `ATT-10536`, `ATT-10798`, `ATT-10812`  
**Baseline Date**: 2026-12-28  

---

## 1. Release Goals, Scope Freeze & Authoritative Cut-Line (`MAN.3.BP2`)

Release `V5.0.0` represents the production milestone for aTrainingTracker, completing the transition to ASPICE 4.0 CL2 process governance, multi-sensor ANT+/BLE telemetry stabilization, unified `ATT-Fused` 3D kinematics, FitFileWriter v2 export, and verified on-device physical reliability on Google Pixel 10 (`66020DLCR002FL`).

### 1.1 Big Feature Freeze (`2026-11-29`) & Authoritative `-- Release VX.Y --` Backlog Cut-Line
Per Product Owner decision (`2026-11-29`, documented on `ATT-9524`), **`V5.0.0` entered Big Feature Freeze on `2026-11-29`**. Ongoing scope partitioning in the Jira Product Backlog is governed exclusively by the rank-ordered **`-- Release VX.Y --`** marker tickets (`ORDER BY rank ASC`):
* **Authoritative `V5.0.0` Cut-Line**: Jira marker **`ATT-5314` (`-- Release V5.0.0 --`)**. Everything already accepted under `fixVersion = V5.0.0`, all tickets in active/protected execution & PO queues (Active Schicht, `Vom PO Freigegeben` ID `447`, `Bereit für PO Abnahme` ID `453`, `Bereit für PO Systemtest` ID `454`), and backlog items ranked **above** `ATT-5314` are **IN Scope for `V5.0.0`**.
* **Next Release Cut-Line (`V5.1.0`)**: Backlog items ranked between `ATT-5314` (`-- Release V5.0.0 --`) and `ATT-3932` (`-- Release V5.1 --`), plus subsequent `-- Release V5.2..V6.0 --` markers (`ATT-3933`, `ATT-4671`, `ATT-4938`, `ATT-5108`, `ATT-5113`, `ATT-6071`, `ATT-3935`), are **OUT of Scope for `V5.0.0`** (deferred to `V5.1.0+`).

### 1.2 In-Scope (`V5.0.0`) vs. Out-of-Scope (`V5.1.0+`) Snapshot (`2026-12-21`)

| Partition | Status / Queue | Tickets | Est. SP | Scope Contents |
| :--- | :--- | ---: | ---: | :--- |
| **IN Scope — Completed** | `Erledigt` (`fixVersion = V5.0.0`, excl. ceremony retros) | **1,335** | **2,990.0** | Core V5.0.0 features, `ATT-8138` CL2 baseline, `ATT-235` telemetry/cycling dynamics, `ATT-5910` FitFileWriter v2 & Polar/BLE stabilization, `ATT-166` unified `ATT-Fused` 3D sensor, `ATT-9494` (`34/34` child items `Erledigt` incl. `ATT-10792`/`ATT-10796`), `ATT-9537` (`13/13` Epic closed), KW50 audit (`ATT-10512`–`10518` `Erledigt`), `ATT-9526`/`8883`/`5374` (`Erledigt`), `6/8` core `SYS-VRF` (`ATT-8428`–`8433` `Erledigt`) |
| **IN Scope — Active Engineering** | Active Schicht (`591`) + `Vom PO Freigegeben` (`447`) + Backlog > `ATT-5314` | **60** | **139.0** | Active Schicht `591` (`9` work items / `21.0` SP), PO-approved queue `447` (`44` work items / `113.0` SP excl. `ATT-10500` cut-line marker), Backlog > `ATT-5314` (`7` / `5.0` SP incl. `ATT-10810` KW52 Beta) |
| **IN Scope — PO Acceptance & Release Prep** | `Bereit für PO Abnahme` (`453`) | **6** | **7.0** | Open PO items (`ATT-8084`, `ATT-3925`, `ATT-10`, `ATT-10555`, `ATT-10554`, `ATT-10415`); `ATT-5374`, `ATT-8883`, `ATT-9526`, `ATT-6291`, `ATT-10491`, `ATT-10240`, `ATT-10536` (`2026-KW51` PO Decision Session) are all `Erledigt` |
| **IN Scope — Physical `SYS.5` Verification** | `Bereit für PO Systemtest` (`454`) | **9** | **2.0** | `6/8` core `SYS-VRF` cases `Erledigt` (`ATT-8428`–`8433`); **`4` hard GA blockers** (`ATT-8423` `SYS-VRF-001`, `ATT-8434` `SYS-VRF-008` `.attbackup` restore, `ATT-10434` Group B NFRs, `ATT-10057` Play Billing) + `4` `SPL.2`-deferrable feature field tests (`ATT-9317`, `ATT-8435`, `ATT-10685`, `ATT-9624`) + `ATT-7573` |
| **Total `V5.0.0` Scope** | **Completed + Remaining** | **1,410** | **3,138.0** | **`94.7%` of work tickets / `95.3%` of estimated SP complete** |
| **OUT of Scope — Deferred `V5.1.0`** | Backlog between `ATT-5314` & `ATT-3932` | *114* | *313.0* | Swimming IMU (`ATT-8008` / `ATT-8009`–`ATT-8013`, `ATT-9933`–`ATT-9935`), Polar Cloud AccessLink (`ATT-8021`), Polar Loop/360 (`ATT-9614` / `ATT-9622`–`ATT-9623`), plus deferred post-freeze & KW51 non-GA items (`ATT-10789`–`10791`, `ATT-10799`) |
| **OUT of Scope — Deferred `V5.2.0–V6.0+`** | Backlog below `ATT-3932` | *221* | *488.0* | E-Bike LEV (`ATT-9754`), Intervals.icu (`ATT-163`), Adaptive Training Plan Coach (`ATT-9869`), BRouter (`ATT-8185`), Garmin Running Dynamics (`ATT-8190`), Athlete Energy/Fueling (`ATT-4785`), 3-Domain Load (`ATT-9376`), Structured Workouts (`ATT-6064`), Sporting Journey 2.0 (`ATT-9838`) |
| **Total Deferred Out-of-Scope** | **Post-`V5.0.0` Horizon** | **335** | **801.0** | Frozen out of `V5.0.0` unless explicitly promoted above `ATT-5314` by PO |

*Snapshot Notes (`2026-12-21`)*: Derived directly from `tools/method_scorecard.py` (`collect_v5_release_burnup` on `2026-12-21`, Jira `V5.0.0.releaseDate = 2026-12-28`). `M3` Beta 1 Cut was met on `2026-12-13` via `ATT-10244` (`Erledigt`, tag `beta/2026-12-13_2026-12-13_01_Frueh`, `vc 274`), `ATT-10514` closed `Erledigt` (`FixVersion=V5.0.0`), and KW51 Beta 2 (`ATT-10533` `Erledigt`, tag `beta/2026-12-20_2026-12-20_02_Spaet`, `vc 275`) was staged on `2026-12-20`. During the `2026-KW51` PO Decision Session (`ATT-10536`, `Erledigt`, `30.0 min`, `baseline=d05af810`, tag `po-approved/2026-KW51`), the PO backfilled `FixVersion=V5.0.0` on `ATT-10514`, `ATT-10400`, and `ATT-8428`–`8433`, closed verified-fixed `ATT-10240`/`ATT-10491` (`ATT-10798` added `tier-c` to `ATT-10491`; `ATT-10499` already carries `tier-c`), and confirmed `2026-12-28` GA with explicit `2026-12-24` contingency trigger (`RISK-013`).

---

## 2. Target Release Date, Milestones & Visual Roadmap (`MAN.3.BP3`)

### 2.1 Target Date & Jira Version Alignment
* **Target `V5.0.0` Production Release Date**: **`2026-12-28`** (Monday, ISO `2026-KW53`).
* **Jira Version Tracking (`V5.0.0`, Version ID `10372`)**: Per ASPICE `SUP.1` role separation, automated agent accounts (`agent1`, `coordinator`) intentionally lack Jira Project Administrator permissions (`PUT /rest/api/3/version/10372` returns HTTP `400` requiring Project Admin). Upon PO review of `ATT-9524`, the PO sets `releaseDate = 2026-12-28` on Jira version `V5.0.0` (`id=10372`) in Jira Releases. `tools/method_scorecard.py` reads Jira `V5.0.0.releaseDate` live once populated and falls back transparently to `2026-12-28` from this baseline until then.

### 2.2 Release Milestones (`M1` – `M5`)

| Milestone | Window / Target Date | ISO Weeks | Entry / Exit Criteria & Key Deliverables |
| :--- | :--- | :---: | :--- |
| **M1 — Big Feature Freeze** | **`2026-11-29`** *(Active / Done)* | KW48 | All untouched large feature Epics deferred below `-- Release V5.0.0 --` (`ATT-5314`). Only `V5.0.0` scope, CL2 audit fixes, `Critical`/`Major` bugs, and PO follow-ups enter execution. |
| **M2 — Stabilization, Audit Remediation & App Polish** | **`2026-11-30` – `2026-12-13`** *(2 weeks)* | KW49–KW50 | Drain remaining `72` engineering tickets (`495` + `447` + Backlog > `ATT-5314`), complete `ATT-9494` audit items, close `Critical`/`Major` defects, refresh 9-locale Play Store & User Guide assets, and keep weekly dual-vendor audits green. |
| **M3 — Beta Cut (`5.0.0-beta.2026-12-13`)** | **`2026-12-13`** *(Met — Beta 1 Cut)* | End KW50 | Option A signed Play Store Open Testing beta cut on `2026-12-13` (`ATT-10244` `Erledigt`, tag `beta/2026-12-13_2026-12-13_01_Frueh`, `v5.0.0-beta.2026-12-13 / vc 274`). Per PO decision (`2026-12-14`, `ATT-10246` / `ATT-10514`), non-product test/tooling review items (`ATT-10278`–`10284`) are downgraded to `severity-major` and deferred below `-- Release V5.0.0 --` (`ATT-5314`), user-observable V5.0.0 must-haves are bounded by PO cut-line `ATT-10500`, theoretical unobserved code-review findings will not destabilize M4, and remaining unmerged scope is governed via `SPL.2` (`ATT-10381`). Full `docs/releases/V5.0.0/` SYS.4 & `verification_summary.md` refresh completes ahead of M5 GA. |
| **M4 — Focused Physical Field Testing (`SYS.5`)** | **`2026-12-14` – `2026-12-27`** *(2 weeks)* | KW51–KW52 | Execute `SYS-VRF-001`..`008` (`ATT-8423`, `ATT-8428`–`ATT-8434`) on `Pixel 10` via `device_testing/extract_pixel_field_evidence.py`, drain `Bereit für PO Systemtest` (`454`), rotate historical credentials (`ATT-9526`, due `2026-12-20`), and complete Play Console setup (`ATT-5374`). **Blocker/regression fixes only.** |
| **M5 — Target `V5.0.0` Production Release** | **`2026-12-28`** | KW53 | Signed APK/AAB built via `release-manager`, `docs/releases/V5.0.0/sys_verification_record.md` signed by PO, all §6 exit criteria satisfied, GitFlow release tagged and published. |
| **V5.1.0+ Horizon** | **`2026-12-29+`** | 2027-KW01+ | Unfreeze backlog below `-- Release V5.0.0 --` starting with `V5.1` (`ATT-5314..ATT-3932`: Swim IMU, Polar Cloud, Polar Loop/360). |

### 2.3 Milestone Timeline Diagram (Mermaid) & Graphical Roadmap + Burn-Up

```mermaid
flowchart LR
    M1["M1: Big Feature Freeze<br/>2026-11-29 (Done)"] --> M2["M2: Stabilization & Audit Fixes<br/>2026-11-30 .. 2026-12-13 (KW49-KW50)"]
    M2 --> M3["M3: 5.0.0-beta.2026-12-13 Cut<br/>2026-12-13"]
    M3 --> M4["M4: Pixel 10 SYS.5 Field Testing<br/>2026-12-14 .. 2026-12-27 (KW51-KW52)<br/>ATT-8423, ATT-8428..8434"]
    M4 --> M5["M5: Target V5.0.0 Release<br/>2026-12-28"]
    M5 --> V51["V5.1.0+ Horizon<br/>2026-12-29+ (Deferred 165 tkts)"]
```

![V5.0.0 Release Roadmap & Scope Burn-Up](v5_0_0_roadmap_burnup.png)

*Live visual roadmap and scope burn-up generated automatically by `tools/method_scorecard.py` (`docs/management/v5_0_0_roadmap_burnup.png`) and uploaded weekly as an attachment to every rolling `Wochen Review & Retro` Jira ticket.*

---

## 3. Effort, Capacity Estimate, Feasibility & Deviation Tracking (`MAN.3.BP4`, `BP7`, `BP8`)

### 3.1 Historical Velocity & Quantitative Capacity Model
Grounded directly in `docs/engineering/metrics/process_metrics.jsonl` (`aaa-v2` Lean AAA v2 3-Schicht cadence, `N = 25` completed Schichten through `2026-11-29_03_Nacht`):
* **Mean `aaa-v2` Throughput**: **`9.36 tickets / Schicht`** (`21.32 SP / Schicht`) across 3 parallel disjoint-Epic lanes.
* **Rolling Last 7 Days (`21` Schichten)**: **`192 tickets / week`** (`434.0 SP / week`; `9.14 tickets / 20.67 SP` per Schicht).
* **Remaining `V5.0.0` Engineering Demand**: `72` open engineering tickets (`189.0` estimated SP; `9` in active Schicht `495`, `46` in `447`, `17` in Backlog > `ATT-5314`) plus a conservative **30% stabilization discovery buffer** (`~22` newly discovered polish/bugfix tickets = `~94 tickets / ~246 SP` total M2 demand).
* **M2 Engineering Capacity (`2026-11-30` – `2026-12-13`, 2 weeks = 42 Schichten)**: At conservative 2–3 lane utilization (`120–180 tickets / week`, `280–400 SP / week`), M2 provides `~240–360 tickets` (`~560–800 SP`) of engineering capacity — **`2.5× to 3.8×` headroom** above projected remaining engineering demand.

### 3.2 Feasibility Assessment & Critical Path
* **Verdict (`2026-12-28` PO Decision — `ATT-10812`)**: **READY FOR FINAL VALIDATION & RELEASE (`2026-12-28` / `2026-12-29`)** — the `2026-12-24` contingency slip to `2027-01-04` (`RISK-013`) is **NOT invoked**.
* **True Critical Path (Final Physical Check & Store Publication)**:
  1. **M4 Outdoor Physical Field Testing (`7/8` Core `SYS-VRF` `Erledigt`)**: **`ATT-10057`** (Play Billing `SYS.5`), **`ATT-10434`** (Group B NFRs on R8 Beta `vc=276` via 7-hour Rothenburg walk), and **`ATT-8423`** (`SYS-VRF-001` multi-sensor ride) are now **`Erledigt`** (`FixVersion=V5.0.0`), alongside **`ATT-10810`**, **`ATT-6077`**, and backported ride fixes **`ATT-10989`/`10991`/`10992`/`10993`**. Only **`ATT-8434`** (`SYS-VRF-008` `.attbackup` restore + `ATT-10990`) remains for final Pixel 10 validation on signed `V5.0.0` (`vc=276`), while `ATT-7573`, `ATT-8435`, `ATT-9317`, `ATT-10685`, `ATT-9624`, `ATT-2274` (Promo Video), `ATT-11010` (walk distance follow-up), and KW52 audit/escape items `ATT-11005`–`11008`/`10971`/`11003` are explicitly deferred post-`V5.0.0`.
  2. **Pre-Release Human PO Actions (`453` — `0` Open)**: **`Bereit für PO Abnahme` (`453`)** is completely drained (`0` open items), and all 6 KW52 ceremony tickets (`ATT-10933`/`10934`/`10935`/`10984`/`10985`/`10955`) plus resolved zombie `ATT-10980` are **`Erledigt`**.
  3. **Weekly PO Acceptance Pace (`30–60 min/week` per `ATT-9545`)**: `2026-KW52` PO Decision Session (`ATT-10812`, `40.0 min`, `baseline=5c891d1c`, tag `po-approved/2026-KW52`) is **`APPROVED`** (`0` open weekly PO deviations).

### 3.3 Weekly Release Progress Reporting (`MAN.3.BP7`)
* Every weekly `Wochen Review & Retro` sync (`tools/jira_util.py --as coordinator post-weekly-rollup` / `sync_weekly_method_scorecard` / `tools/method_scorecard.py --post-v5-burnup`) automatically:
  1. Computes live `V5.0.0` completed vs. remaining tickets & SP above `ATT-5314` (`-- Release V5.0.0 --`),
  2. Posts/updates the idempotent `[v5-release-burnup:YYYY-KWnn]` progress table on the open rolling `Wochen Review & Retro` ticket,
  3. Regenerates `docs/management/v5_0_0_roadmap_burnup.png` (allowlisted in `RETRO_ALLOWLIST_PATTERNS` in `tools/verify_requirement_governance.py`) and attaches/replaces it on the weekly retro ticket.

### 3.4 Schicht Timebox-Overrun Deviation Tracking (`MAN.3.BP8`)
* **Empirical Baseline (`process_metrics.jsonl`, last 25 `aaa-v2` Schichten)**: `18 / 25` Schichten (`72%`) recorded closeout timestamps `> 15 min` past the nominal `05:00` / `15:00` / `22:00` CET boundary (range `+21` to `+48 min`, median `~31 min`) because Ceremony 2 Tier-2 Gradle checks, QA audit, and `--no-ff` merge begin at the nominal close signal rather than 30 minutes prior.
* **Deviation Policy**: Any Schicht whose Ceremony 2 `recorded_at` timestamp exceeds the nominal `Schichtwechsel` boundary (`05:00` / `15:00` / `22:00` local time) by **`> 30 minutes`** (`05:30` / `15:30` / `22:30`) SHALL be logged as an explicit **`MAN.3.BP8` Schedule Timebox Deviation** in `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md` (noting root cause: e.g., Tier-2 test duration, late merge conflict, or subagent drain delay) and rolled up into the weekly `Wochen Review & Retro` ticket.

---

## 4. Sprint Cadence & Continuous Delivery Architecture
In accordance with `Rule 2.2` / `Rule 7.2` / `Rule 9.1` (`docs/management/schichtbetrieb.md`, `ATT-8030` evolved, `ATT-8162`), `V5.0.0` is constructed through three PO-aligned continuous **`Schicht` windows**:

### 4.1 Cadence Windows & Naming
* **Schicht Windows (Local Time)**:
  - **`01_Früh`**: `05:00 – 15:00` (10 h)
  - **`02_Spät`**: `15:00 – 22:00` (7 h)
  - **`03_Nacht`**: `22:00 – 05:00` (7 h)
* **Sprint Naming**: Sequential per calendar day and shift: `YYYY-MM-DD_0x_Schichtname` (e.g. `2026-11-30_01_Früh`).

### 4.2 Capacity Envelope & JIT Multi-Lane Execution
* **Source Queue**: Exclusively pulled from the PO-curated pseudo-sprint `Vom PO Freigegeben` (ID `447`) in strict `ORDER BY rank ASC`.
* **Disjoint Lane Allocation**: Up to 3 parallel Agent-Pair Lanes (`1..3`) using Rule 9.1 Just-in-Time (JIT) Pull (`pack-sprint --lanes 3`, strictly 1 highest-ranked disjoint-Epic ticket per free lane) so lanes never collide on shared domains.
* **Direct Next-`Schicht` Rollover (`05:00` / `15:00` / `22:00`)**: At each `Schichtwechsel`, merges freeze on `sprint/<CLOSING_SCHICHT>`, completed Stage-6-verified items archive into `Bereit für PO Abnahme` (ID `453`), active WIP carries seamlessly (`carryover-wip`) into the next `Schicht`, and untouched tickets return to `Vom PO Freigegeben`.
* **Best-Effort USB Pixel 10 Deployment**: Following Lean Tier-2 checks and `--no-ff` merge to `develop`, `installDebug -PstampGitHash=true` deploys the commit-stamped build (`5.0.0-dev-<sha>`) when the Pixel 10 is connected (non-blocking if unplugged per `REQ-TST-004`).

---

## 5. Physical Field Verification Integration (`ATT-8141`) & FixVersion Governance (`Rule 8.3`)
In compliance with ASPICE 4.0 `SWE.6` / `SYS.5` and Finding `K1`:
* Every pre-release beta build merged into `develop` is installed best-effort on the PO's Google Pixel 10 (`66020DLCR002FL`).
* Real-world outdoor workout sessions verify real sensor pairing, GPS route tracking, UI readability under sunlight, and battery endurance across `SYS-VRF-001`..`008` (`ATT-8423`, `ATT-8428`–`ATT-8434`).
* Authentic field verification evidence is recorded in `docs/releases/V5.0.0/sys_verification_record.md` (replacing deprecated `docs/engineering/field_tests/`), documenting actual device serial numbers, session timestamps, and human PO attestation prior to `V5.0.0` release authorization.
* On-device field verification and human-execution tickets are staged in protected pseudo-sprint `Bereit für PO Systemtest` (ID `454`, `ATT-8423`) to ensure active development sprints remain uncluttered.
* **FixVersion Governance (`Rule 8.3`)**: During active sprints, tickets legitimately maintain `fixVersions` as `None`. Sub-tasks never receive a `fixVersions` value. The target release version `V5.0.0` is stamped on parent issues strictly upon final human PO acceptance (`Erledigt`) or release creation.

---

## 6. Release Quality Gate & Exit Criteria (`SPL.2` / `SUP.9` — `REQ-PRO-163`)
Release `V5.0.0` (and subsequent production releases) may branch from an explicit PO-accepted candidate `<TARGET_REF>` without halting continuous 3-`Schicht` delivery on `develop`. Exit criteria are partitioned into **Non-Waivable Hard Invariants** and **Management-Waivable Residual Risks**:

### 6.1 Strictly Non-Waivable Hard Invariants (Hard Block)
1. **100% Human-Accepted Included Scope (`REQ-PRO-142.1`)**: Every product ticket merged inside `<LAST_RELEASE_TAG>..<TARGET_REF>` MUST be `Erledigt` (`check-release-acceptance --to-ref <TARGET_REF>`).
2. **Full Regression, Static Analysis & Signed Artifacts (`REQ-PRO-074`)**: Clean `./gradlew testDebugUnitTest :app:lintDebug :app:detekt`, signed APK/AAB, and passing `docs/releases/V5.0.0/verification_summary.md` (`--check-release-gate`).
3. **Authentic Physical `SYS.5` Sign-Off (`REQ-PRO-072`, `REQ-PRO-098`)**: `docs/releases/V5.0.0/sys_verification_record.md` attested by PO (`Rainer Blind`) on `Pixel 10`.
4. **Candidate-SHA Living Documentation Parity (`REQ-PRO-163.1`)**: `verify_requirement_governance.py` passes (`exit 0`) on `<TARGET_REF>` with 100% master-index parity.

### 6.2 Management-Waivable Residual Risks (`SPL.2` Cut-Off Gate — `ATT-10381`)
1. **Unmerged Open Defects/Backlog in `V5.0.0` Queues**: Open unmerged tickets (including `Critical`/`High`/`Major`/`Minor` review/audit findings) in `Vom PO Freigegeben` (`447`), `453`, `454`, Active `Schicht`, or Product Backlog above `ATT-5314` MUST be either resolved prior to cut-off OR formally snapshotted as **Deferred Known Issues** (`V5.0.1`/`V5.1.0`) in `docs/releases/V5.0.0/management_release_approval.md` via `tools/baseline_manager.py prepare-release-approval` / `record-release-approval` with explicit PO rationale — leaving `447` 100% untouched for ongoing `Schichten` and advancing `-- Release V5.0.0 --` (`ATT-5314`) cleanly.
2. **Weekly 4-Pillar Timers & Historical PO Review Deviations**: Overdue 3-day/5-day weekly pillars (`REQ-PRO-095`/`096`/`135`/`136`) or historical `NOT_PERFORMED` weekly PO session deviations MUST either be current or explicitly documented and waived in `management_release_approval.md`.

---

## 7. Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `2.2.5` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Updated `extract_pixel_field_evidence.py` path from `tools/` to `device_testing/` (`REQ-PRO-192`). |
| `2.2.4` | 2026-12-28 | Rainer Blind (PO) (`ATT-10812`) | `ATT-10812` | Recorded PO `2026-KW52` Decision Session (`baseline=5c891d1c`, `40.0 min`, tag `po-approved/2026-KW52`): `V5.0.0` GA shipping **`2026-12-28`/`2026-12-29`** after final `ATT-8434` (`SYS-VRF-008`) validation (`2027-01-04` contingency slip NOT invoked); `ATT-10057`, `ATT-10434`, `ATT-8423`, `ATT-10810`, `ATT-6077`, `ATT-10989`/`10991`/`10992`/`10993`, and KW52 ceremonies `ATT-10933`–`10935`/`10984`/`10985`/`10955` closed `Erledigt` (`FixVersion=V5.0.0`), zombie `ATT-10980` closed, `453` drained to `0` open; deferred `ATT-2274` (Promo Video), `ATT-11010` (walk distance follow-up), and `ATT-11003`/`11005`–`11008`/`10971` post-`V5.0.0`. |
| `2.2.3` | 2026-12-21 | Lane 2 Author (`ATT-10798`, `--as agent1`) | `ATT-10798` | KW51 Dual-Vendor Audit remediation (`G51-05`/`G51-06`/`C51-03`): refreshed §1.2 snapshot (`2026-12-21`: `1,335/1,410` tickets = `94.7%`, `2,990.0/3,138.0` SP = `95.3%`; `453`=`6`, `454`=`9`, `447`=`44`, Active `591`=`9`, Backlog=`7`, `335` deferred), updated §3.2 closed pre-release PO actions (`ATT-9526`/`8883`/`5374` `Erledigt`) and `6/8` `SYS-VRF` (`ATT-8428`–`8433` `Erledigt`) vs. 4 hard `454` GA blockers + `2026-12-24` contingency trigger (`RISK-013`), and documented `2026-KW51` PO metadata disposition (`FixVersion=V5.0.0` backfilled on `ATT-10514`/`10400`/`8428`–`8433`; `tier-c` verified on `ATT-10491`/`10499`). |
| `2.2.2` | 2026-12-21 | Rainer Blind (PO) (`ATT-10536`) | `ATT-10536` | Recorded PO 2026-KW51 decision: Target `V5.0.0` GA **`2026-12-28`** remains on track (with documented `2026-12-24` contingency trigger to `2027-01-04`); confirmed hard `454` GA blockers (`ATT-8423`, `ATT-8434`, `ATT-10434`, `ATT-10057`) vs. `SPL.2`-deferrable feature field tests (`ATT-9317`, `ATT-8435`, `ATT-10685`, `ATT-9624`); confirmed Pillar 2 code reviews intentionally paused post-`V5.0.0` until existing findings are fixed; deferred `ATT-10789`/`10790`/`10791`/`10799` below `ATT-5314`. |
| `2.2.0` | 2026-12-14 | Rainer Blind (PO) (`ATT-10246`, `ATT-10514`) | `ATT-10246`, `ATT-10514` | Recorded PO 2026-KW50 decision: M3 Beta Cut met on `2026-12-13` (`ATT-10244` / `beta/2026-12-13_2026-12-13_01_Frueh`), M4 (`2026-12-14`–`2026-12-27`) and M5 Target GA (`2026-12-28`) unchanged, non-product tooling findings deferred below `ATT-5314`, and user-observable must-haves bounded by `ATT-10500` with `SPL.2` cut-off governance (`ATT-10381`). |
| `2.1.0` | 2026-12-11 | Lane 1 Author (`ATT-10381`, `--as agent1`) | `ATT-10381` | Partitioned §6 Exit Criteria into Strictly Non-Waivable Hard Invariants (§6.1) vs. ASPICE `SPL.2`/`SUP.9` Management-Waivable Residual Risks (§6.2) via `baseline_manager.py prepare-release-approval` / `record-release-approval`, candidate-SHA branching without freezing `develop`, `447` continuity, and `ATT-5314` cut-line advancement (`REQ-PRO-163`). |
| `2.1.1` | 2026-12-15 | Lane 1 Author (`ATT-10518`, `--as agent1`) | `ATT-10518` | Refreshed §1.2 snapshot counts against live Jira `2026-12-15` state (`1,190/1,298` tickets = `91.7%`, `2,657.0/2,861.0` SP = `92.9%`; `453`=`11`, `454`=`18`, `447`=`61`, `285` deferred) and recorded `M3` Beta Cut completion (`ATT-10244`/`ATT-10514` `Erledigt`, `beta/2026-12-13_2026-12-13_01_Frueh`) and remaining KW50 audit fixes (`ATT-10517`/`ATT-10518`) (`G50-05(b)`). |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-MGT-REL` work-product control header and Change History (`ATT-8162` baseline). |
| `1.1.0` | 2026-11-21 | Independent ASPICE Auditor (Gemini) | `ATT-9494` | Reconciled §2 cadence and §5 exit criteria with live 3-`Schicht` cadence (`05:00`/`15:00`/`22:00`, `max_sp 8`, `YYYY-MM-DD_0x_Schichtname`, `schichtbetrieb.md`) and Stage 6 Cold Final Review + `REQ-PRO-135` emulator sweep (`Finding m1`). |
| `2.0.0` | 2026-11-30 | Lane 3 Author (`ATT-9524`, `--as agent1`) | `ATT-9524` | Upgraded to full ASPICE 4.0 `MAN.3` release-level project plan (`Finding C-10`): codified PO `2026-11-29` Big Feature Freeze & authoritative `-- Release VX.Y --` Jira cut-line (`ATT-5314`/`ATT-3932`), target GA date `2026-12-28` (`V5.0.0` `id=10372` + RBAC note), milestones `M1`–`M5`, Mermaid roadmap & automated weekly Gantt + Burn-Up PNG (`docs/management/v5_0_0_roadmap_burnup.png`), velocity-grounded effort/capacity estimate & feasibility verdict, and `MAN.3.BP8` Schicht timebox-overrun (`>30 min`) deviation tracking policy. |
