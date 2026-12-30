# Höchstmaß IEC 62304 MedTech Engineering Profile, ASPICE Crosswalk & Safety Class Mapping

**Document ID**: `DOC-PRO-MEDTECH`  
**Version**: 1.0.2  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Governing Epic**: `ATT-10843` | **Authoring Ticket**: `ATT-10844` | **Scope**: Opt-in MedTech software-engineering profile for physiological modules (`ATT-3539`, `ATT-10352`) under *Höchstmaß* Lean AAA v2 (`ATT-10406`).

---

## 1. Non-Medical Regulatory Boundary Invariant (Non-Negotiable)

> **STRICT INTENDED-PURPOSE GUARDRAIL**: ***aTrainingTracker* is strictly a non-medical sports & wellness application.** It is **NOT** a medical device and **SHALL NOT** be marketed, labeled, or documented as one.

* **Prohibited Claims**: Zero UI strings (`app/src/main/res/values*/strings*.xml`), Play Store listings (`docs/store_presence/`), PDF/EDF/FIT/CSV exports (`trainingtracker/exporter/`), `README.md`, or release notes may claim **CE marking**, **EU MDR 2017/745** certification, **FDA clearance/approval**, *"medical-grade"* accuracy, or **automated clinical diagnosis / medical therapy guidance**.
* **Mandatory ECG & HRV Wellness Disclaimers**:
  * All ECG-derived UI and export surfaces **MUST** retain the prominent non-medical **`🐞`** disclaimer (`ATT-10362` / `ATT-10394` / `ATT-10843`).
  * HRV and autonomic readiness surfaces **MUST** preserve non-medical athletic training framing (e.g., `hrv_info_disclaimer_desc` in `app/src/main/res/values/strings_hrv.xml`: athletic training guidance only, does not replace medical evaluation, arrhythmias/ectopic beats invalidate estimates).
* **Methodology Showcase Scope**: This profile adopts **software-engineering lifecycle rigor** (`IEC 62304`, `ISO 14971`, `IEC 62366-1`) as an opt-in engineering showcase for *Höchstmaß* and to harden physiological DSP reliability (`ATT-10352`). Legal QMS / regulatory placement artifacts remain `OUT_OF_SCOPE_REGULATORY_QMS`.

---

## 2. ASPICE 4.0 ↔ IEC 62304 Clause-by-Clause Crosswalk

Every IEC 62304 clause (`4.3`, `5.1–5.8`, `6`, `7`, `8`, `9`) is classified explicitly as:
* `COVERED_BY_ASPICE`: Satisfied by existing *Höchstmaß* ASPICE 4.0 artifacts, scripts, and gates.
* `EXTENDED_BY_MEDTECH_PROFILE`: Covered partially by ASPICE and extended by opt-in `docs/engineering/medtech/` artifacts & stage hooks.
* `OUT_OF_SCOPE_REGULATORY_QMS`: Legal medical-device QMS, Notified Body, or post-market regulatory obligations excluded by the Non-Medical Boundary.

| IEC 62304 Clause | Process / Activity | Status Tag | Concrete *Höchstmaß* Artifact / Gate Mapping or Exclusion Rationale |
| :--- | :--- | :---: | :--- |
| **§4.1** | Quality Management System (ISO 13485 legal QMS, Notified Body) | `OUT_OF_SCOPE_REGULATORY_QMS` | Non-medical app (`§1`); ISO 13485 QMS certification, PRRC, and EU MDR Annex II Notified Body audits are excluded. |
| **§4.2** | Risk Management (general QMS integration) | `EXTENDED_BY_MEDTECH_PROFILE` | ASPICE `MAN.3` `docs/management/risk_register.md` tracks project risks; software hazard management is extended via `§7` (`ATT-10843` ISO 14971 Hazard Matrix). |
| **§4.3** | Software Safety Classification (`Class A / B / C`) & Segregation | `EXTENDED_BY_MEDTECH_PROFILE` | Extends `tier-c / tier-b / tier-a` (`Rule 8.3`) with `Class A/B/C` mapping and mandatory DSP-vs-UI/BLE/Export architectural segregation (`§3` below). |
| **§5.1** | Software Development Planning | `COVERED_BY_ASPICE` | `Rule 2.2`, `docs/management/cm_plan.md`, `qa_plan.md`, `release_plan.md`, Ceremony 1/2, `stage3-impl-plan`, and `docs/engineering/tickets/<KEY>.md` / `plans/<KEY>_plan.md`. |
| **§5.2** | Software Requirements Analysis | `EXTENDED_BY_MEDTECH_PROFILE` | ASPICE `SYS.2`/`SWE.1` (`docs/system/sysreq_*.md`, `docs/requirements/req_*.md`, `Q1–Q5`, `stage2-req-test-spec`) extended with `REQ-SAF-*` hazard/use-error links for `medtech-profile` tickets. |
| **§5.3** | Software Architectural Design | `EXTENDED_BY_MEDTECH_PROFILE` | ASPICE `SYS.3`/`SWE.2` (`docs/architecture.md`, `docs/architecture/detailed_design/`, `ArchitectureConformanceContractTest`) extended with `§3` pure-JVM DSP isolation & SOUP boundary checks. |
| **§5.4** | Software Detailed Design | `COVERED_BY_ASPICE` | `docs/architecture/detailed_design/*.md` (`DetailedDesignParityContractTest`), `stage3-impl-plan`, and `tier-a` Gate 3 `agent2` pre-implementation review (`Rule 3.2`, `Rule 4.1`). |
| **§5.5** | Software Unit Implementation & Verification | `COVERED_BY_ASPICE` | `stage4-implementation`, `docs/coding_standards.md` (§5), `@Tst` / `@tst` method linkage, `tools/auto_gate.py` unit tests + Detekt/PMD/Lint, and Stage 6 Cold Review diff/test authenticity audit. |
| **§5.6** | Software Integration & Integration Testing | `COVERED_BY_ASPICE` | `stage5-verification`, `emulator-5554` + BLE/sensor simulators (`device_testing/ble_hr_simulator.py`, `device_testing/replay_workout.py`), `Daily Tier-2 Gate`, and Stage 6 live integration verification (`Rule 3.3`). |
| **§5.7** | Software System Testing | `EXTENDED_BY_MEDTECH_PROFILE` | ASPICE `SYS.4`/`SYS.5` (`docs/tests/`, `docs/system/`, `po_weekly_session.py`, `Bereit für PO Systemtest`) extended with PhysioNet/NeuroKit2 & Polar raw-trace Verification Dossier (`ATT-10843`). |
| **§5.8** | Software Release | `EXTENDED_BY_MEDTECH_PROFILE` | `release-manager/SKILL.md`, `generate_release_verification_summary.py`, `baseline_manager.py`, `check-release-acceptance`, and SHA-256 `manifest.md` extended with Known Residual Anomaly / SOUP summary check for physiological releases. |
| **§6 (6.1–6.3)** | Software Maintenance Process (Plan, Problem & Modification Analysis, Modification Implementation) | `EXTENDED_BY_MEDTECH_PROFILE` | ASPICE `SUP.8/9/10`, `stage1-analysis` Chesterton's Fence (`REQ-PRO-022`), and `revert-verified-reqs` (`ATT-9516`) cover maintenance engineering; **EU MDR PMS/PSUR/Vigilance reporting** (`6.1`/`6.2` legal obligations) is `OUT_OF_SCOPE_REGULATORY_QMS`. |
| **§7 (7.1–7.4)** | Software Risk Management Process (Hazard Analysis, Risk Control, Verification, Change Evaluation) | `EXTENDED_BY_MEDTECH_PROFILE` | Extends `docs/management/risk_register.md` with opt-in ISO 14971 `HAZ-XXX → REQ-SAF-XXX → TST-SAF-XXX` traceability matrix & Stage 1/2/3/6 checklist hooks (`ATT-10843` child deliverable). |
| **§8 (8.1–8.3)** | Software Configuration Management (Config ID, Change Control, Status Accounting, SOUP) | `EXTENDED_BY_MEDTECH_PROFILE` | ASPICE `SUP.8` (`cm_plan.md`, `verify_requirement_governance.py`, atomic `--merge-ticket`, `manifest.md`) covers source/doc CM; extended with IEC 62304 **SOUP Register & Anomaly Review** (`ATT-10843` child deliverable). |
| **§9 (9.1–9.8)** | Software Problem Resolution Process (Problem Reports, Investigation, Advising, Change Control, Trends) | `COVERED_BY_ASPICE` | ASPICE `SUP.9`/`SUP.10`: Jira `Bug` + `severity-*` (`REQ-PRO-063`), `po-review-followup`/`Follow-up`, `process-escape`, Stage 6 `1..5` Bounce healing, `sprint_metrics.py` defect trends, and `docs/management/release_plan.md` verification. *(External regulatory Field Safety Notices are `OUT_OF_SCOPE_REGULATORY_QMS`.)* |

---

## 3. Software Safety Classification (`Class A / B / C`) & Architectural Segregation (`IEC 62304 §4.3`)

### 3.1 Opt-In Safety Class ↔ *Höchstmaß* Risk Tier Mapping

For tickets carrying the `medtech-profile` label or modifying physiological ECG, HRV, or respiration/ventilatory-threshold modules, assign an explicit simulated **IEC 62304 Safety Class** alongside the canonical Jira Risk Tier (`Rule 8.3`):

| IEC 62304 Safety Class | Intended-Purpose Wellness Severity Analog | *Höchstmaß* Risk Tier | Typical Scope Examples | Required Opt-In MedTech Artifacts (`ATT-10843`) |
| :---: | :--- | :---: | :--- | :--- |
| **Class A** | No injury or wellness misinterpretation possible | `tier-c` | Pure UI copy/formatting, non-diagnostic visual polish, SOUP doc updates | Non-medical boundary check (`§1`); zero hazard/dossier ceremony unless user-visible values change. |
| **Class B** | Non-serious indirect wellness/training misguidance | `tier-b` *(or `tier-a` if BLE/FGS/DB/concurrency touched)* | Offline/post-workout HRV summaries, respiration rate / EDR DSP, `ATT-10352` Polar 130 Hz ECG & Breathing Frequency (`tier-a` when live BLE/service paths are touched) | **Hazard Matrix row** (`HAZ-XXX → REQ-SAF-XXX → TST-SAF-XXX`), **SOUP entry** (if 3rd-party SDK/codec touched), **Use-Error row** (if UI/alert/disclaimer touched), **Verification Dossier** entry (for DSP/algorithm changes). |
| **Class C** | Simulated high-criticality ceiling (serious-harm analog; **app stays non-medical**) | `tier-a` *(mandatory)* | Core live 130 Hz ECG / R-peak / sensor-fusion state machines, raw physiological persistence migrations, safety-critical threshold/alarm logic | Full **Gate 3** `agent2` architectural review + **Claude Stage 6 Cold Review** (`Rule 3.3`) + all `Class B` artifacts + deterministic fault-injection & benchmark tolerances in Verification Dossier. |

### 3.2 Architectural Segregation Rules (`IEC 62304 §4.3` & `§5.3`)

To keep potential failure domains bounded, deterministically testable on the JVM, and independently verifiable without hardware:
1. **Pure-JVM Physiological DSP Core**:
   * **Verified `android.*`-Free Existing & Target Classes**:
     * `com.atrainingtracker.banalservice.devices.hrv`: `DfaCalculator.kt`, `HrvRmssdCalculator.kt`, `HrvSignalQualityAnalyzer.kt`, `HrvSignalQualityResult.kt`, `HrvTelemetryProvider.kt`, `RrArtifactFilter.kt`.
     * `com.atrainingtracker.trainingtracker.physiology`: `PowerPhysiologyCalculator.kt`, `PowerHrDynamicsCalculator.kt`, `MmpDensityCalculator.kt`, `PowerOutlierClassifier.kt`, `SlidingWindowPowerAccumulator.kt`.
     * `com.atrainingtracker.trainingtracker.database.hrv`: `HrvReadinessCalculator.kt`, `RrBeatTimestampReconstructor.kt`, `HrvContextTagCodec.kt`, `HrvPosture.kt`, `HrvSensorModality.kt`, `ReadinessStatus.kt`.
     * **Planned `ATT-10352` Engines**: All new ECG R-peak, EDR, and respiration/ventilatory-threshold DSP engines (`respiration/`, ECG DSP packages).
   * **Legacy Android-Bridged HRV Engine (Boundary Note)**: `HrvRollingEngine.kt` (`banalservice/devices/hrv/`) is a legacy rolling engine/bridge carrying a nullable `private val context: Context?` (`android.content.Context`) for `TuningPreferencesDataStore` preference lookup, alongside device/controller wrappers `HRVMetricsDevice.kt` and `PerDeviceHrvController.kt`; new physiological DSP logic **MUST NOT** replicate that `Context` dependency and must remain strictly `android.*`-free.
   * **Segregation Constraint**: Strictly `android.*`-free pure-JVM DSP classes and all new `ATT-10352` ECG/EDR/respiration DSP engines **MUST NOT** import `android.*`, `androidx.*`, `BluetoothGatt` / `PolarBleApi`, SQLite `Cursor`/`SQLiteDatabase`, or `PdfDocument`/file I/O writers (`exporter/writer/`). All inputs are primitive/domain value streams (`DoubleArray`, `IntArray`, timestamps, `HrvSignalQualityResult`) with explicit `isFinite()` / empty-input / sampling-rate guards.
2. **BLE / Sensor Transport Layer**:
   * `banalservice/devices/bluetooth_le/polar/` (`PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `PolarRawTelemetryRecorder.kt`) handles GATT/PMD framing, reconnects, and raw telemetry capture, delegating pure sample arrays to the segregated DSP layer via narrow interfaces.
3. **UI, Persistence & Export Presentation Layer**:
   * `trainingtracker/ui/hrv/`, `ui/tracking/`, `ui/aftermath/`, `database/hrv/*DatabaseManager.kt`, and `exporter/writer/` render/persist DSP outputs, attach mandatory `🐞` non-medical disclaimers, and **MUST NOT** re-implement DSP filtering, R-peak detection, or artifact rejection inline.
4. **Segregation Enforcement**: Verified via pure-JVM unit tests (no Robolectric needed for DSP math) and `ArchitectureConformanceContractTest` / Stage 3 & Stage 6 architecture audits.

---

## 4. Opt-In Activation Scope (Zero Overhead on Ordinary Tickets)

* **Trigger Condition**: MedTech checklist hooks in `.agents/skills/stage1-analysis/SKILL.md`, `stage2-req-test-spec/SKILL.md`, `stage3-impl-plan/SKILL.md`, and `stage6-final-review/SKILL.md` apply **ONLY** when a Jira ticket carries the **`medtech-profile`** label OR modifies physiological **ECG, HRV, or respiration/ventilatory-threshold** modules (`hrv/`, `respiration/`, `physiology/`, Polar ECG/PPI streams).
* **Ordinary Tickets**: All non-physiological UI, map, equipment, database, and build tickets skip this profile completely (`0` extra deliverables, `0` extra gates).
* **Lean Tooling (`ATT-10406`)**: Enforced through this document, existing `verify_requirement_governance.py`, `auto_gate.py`, and Stage 6 Cold Reviews with **zero new Python compliance scripts**.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.2` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Updated BLE/workout simulator paths from `tools/` to `device_testing/` (`REQ-PRO-192`). |
| `1.0.1` | 2026-12-25 | Lane 3 Author (`ATT-10844`, `--as agent1`) | `ATT-10844` | Stage 6 Bounce 1 heal (`Rule 8.7`): verified `android.*`-free pure-JVM DSP class inventory across `banalservice/devices/hrv/`, `trainingtracker/physiology/`, and `trainingtracker/database/hrv/`, and reclassified `HrvRollingEngine.kt` accurately as a legacy `Context?` / `TuningPreferencesDataStore` bridge. |
| `1.0.0` | 2026-12-25 | Lane 3 Author (`ATT-10844`, `--as agent1`) | `ATT-10844` | Created *Höchstmaß* IEC 62304 MedTech engineering profile (`DOC-PRO-MEDTECH`): Clause `4.3`–`9` ASPICE crosswalk, Safety Class `A/B/C` ↔ `tier-c/b/a` mapping, pure-JVM DSP architectural segregation rules, non-medical boundary invariant (`🐞` disclaimer), and opt-in activation scope. |
