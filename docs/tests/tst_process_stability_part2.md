# Living Test Specification: Engineering Process, Stability & Architecture (Part 2 of 2)

**Document ID**: `DOC-TST-PRO-P2`  
**Version**: 1.0.298  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `process_stability_part2`  
**Prefixes**: `ARC`, `BLD`, `BUG`, `INT`, `LIV`, `LOG`, `MAN`, `NFR`, `PRO`, `REG`, `SEC`, `STB`, `STR`, `TOOL`, `TST`  
**Scope**: ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools.  
**Total Tests**: 197
**Total Tests**: 169

---

### TST-PRO-063: **Problem Severity Classification & Defect Trend Metrics Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-063`
- **Component**: `tools/jira_util.py`, `tools/sprint_metrics.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, `tools/test_jira_accounts.py`, `tools/test_sprint_metrics.py`, `tools/hoechstmass/tools/test_sprint_metrics.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`
- **Jira**: `ATT-6156`
- **Test Description**:
  1. *Bug Creation Severity Mandate (`TST-PRO-063.1`, tools/test_jira_accounts.py & tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
  • Test creating a Bug without severity fails with exit code 1; test creating a Bug with `--severity=critical` attaches `severity-critical` label and succeeds.
  • Test non-bug issue types (Features, Improvements) can be created without severity.
  2. *Defect Trend Metrics Extraction (`TST-PRO-063.2`, tools/test_sprint_metrics.py & tools/hoechstmass/tools/test_sprint_metrics.py)*:
  • Process sprint issues containing bugs with severity labels; verify `parse_sprint_gate_metrics()` aggregates bug counts by severity, open vs closed, and calculates defect escape/resolution rates.
  3. *Metrics Markdown Reporting & Schema Validation (`TST-PRO-063.3`, tools/test_sprint_metrics.py & tools/test_verify_requirement_governance.py)*:
  • Verify `format_metrics_markdown()` includes the "Problem Trends & Defect Severity" section; verify `verify_sprint_metrics()` accepts `problem_trends` schema fields.
  4. *Counterpart Parity & Tooling Integration (`TST-PRO-063.4`, tools/hoechstmass/tools/test_hoechstmass_tools.py & tools/hoechstmass/tools/test_sprint_metrics.py)*:
  • Assert Höchstmaß mirror tools maintain 100% functional parity for bug severity enforcement and metrics extraction.

### TST-PRO-064: **Change-Request Impact Analysis Governance Verification Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-064`
- **Component**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, `tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`
- **Jira**: `ATT-6157`
- **Test Description**:
  1. *Impact Analysis Section Validation (`TST-PRO-064.1`, tools/test_verify_requirement_governance.py & tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
  • Test `validate_impact_analysis_section()` against valid markdown containing all 4 dimensions (Requirements, Architecture, Tests, Risks) and assert True.
  • Test invalid markdown (missing section, missing dimension, empty or placeholder text) and assert False / failure diagnostics.
  2. *Governance CLI `--check-impact` Flag (`TST-PRO-064.2`, tools/test_verify_requirement_governance.py)*:
  • Test `verify_stage1_impact_analysis(analysis_file)` and CLI invocation `--check-impact [FILE]` verifying exit code 0 on valid deliverables and exit code 1 with actionable errors on invalid files.
  3. *Gate 1 Impact Analysis Verification (`TST-PRO-064.3`, tools/test_jira_accounts.py & tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
  • Test `gate-verdict` on `[Analysis]` subtask with missing/incomplete impact analysis fails with error; test valid deliverable passes Gate 1.
  • Test non-analysis subtasks (Gates 2..5) proceed normally without triggering Stage 1 impact analysis check.
  4. *Counterpart Parity & Template Verification (`TST-PRO-064.4`, tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
  • Assert both `.agents/skills/stage1-analysis/templates/analysis_template.md` and `tools/hoechstmass/templates/analysis_template.md` contain the standardized Change Impact Analysis section.
  • Assert Höchstmaß mirror tools maintain 100% functional parity with root tooling.

### TST-PRO-065: **Living Documentation Sharding Code-Span Pipe Splitting & Master Index Safety Guard Verification Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-065`
- **Component**: `tools/shard_living_docs.py`, `tools/test_shard_living_docs.py`
- **Jira**: `ATT-6124`
- **Test Description**:
  1. *Code-Span Pipe Splitting & Pre-Fix Reproduction (`TST-PRO-065.1`, tools/test_shard_living_docs.py)*:
  • Test `split_markdown_table_row()` against single backticks (`...`), double backticks (``...``), escaped pipes (`\|`), and code snippets containing `||` (e.g. `REQ-EXP-021` snippet).
  • Assert reproduction: demonstrate that naive `row.split("|")` splits into 9 parts corrupting `Tests`, whereas `split_markdown_table_row()` preserves exact 7 columns with intact `Tests = TST-EXP-018`.
  2. *6-Column and 7-Column Requirement Parsing (`TST-PRO-065.2`, tools/test_shard_living_docs.py)*:
  • Parse synthetic requirements table with both 6-column and 7-column rows, verifying Title, Description, Rationale, Implementation, Tests, and Status are correctly populated without index shifts.
  3. *Master Index Overwrite Safety Guard (`TST-PRO-065.3`, tools/test_shard_living_docs.py)*:
  • Invoke `shard_living_docs.py` against a directory where `docs/requirements.md` is a Master Index; verify process exits with code 1 and existing shards are preserved.
  • Test `--force` bypass allowing overwrite when explicitly requested.
  4. *Clean Execution & Parity Verification (`TST-PRO-065.4`, tools/test_shard_living_docs.py)*:
  • Verify `--verify-only` succeeds on current repository living documentation shards.

### TST-PRO-066: **Living Documentation Unique Requirement & Test Identifier Governance Verification Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-066`
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-6120`, `ATT-6123`
- **Test Description**:
  1. *Duplicate Heading ID Detection & Detailed Reporting (`TST-PRO-066.1`, tools/test_verify_requirement_governance.py)*:
  • Create synthetic requirements and test shards in a temporary directory containing duplicated IDs.
  • Verify `verify_unique_ids()` detects each duplicated ID and formats error diagnostics reporting the exact identifier, filename, and line numbers of all occurrences.
  2. *Legacy Duplicate Baseline Tolerance & New Duplicate Rejection (`TST-PRO-066.2`, tools/test_verify_requirement_governance.py)*:
  • Verify that duplicate IDs present in `legacy_allowlist` produce warnings but return `success = True` in standard verification mode.
  • Verify that adding any single new duplicate outside the allowlist causes `verify_unique_ids()` to return `success = False` and triggers exit code 1.
  3. *Strict Uniqueness Enforcement Option (`TST-PRO-066.3`, tools/test_verify_requirement_governance.py)*:
  • Verify that when `fail_on_duplicates=True` (or CLI `--enforce-unique`), duplicates trigger `success = False` and exit code 1.
  4. *Clean Repository Governance Parity (`TST-PRO-066.4`, tools/test_verify_requirement_governance.py)*:
  • Verify that running `verify_unique_ids()` and `verify_unique_ids(fail_on_duplicates=True)` against the authentic repository passes cleanly with 0 duplicates and zero warnings.

### TST-PRO-067: **JUnit Test Results Archival & Evidence Integrity Contract Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-067`
- **Component**: `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `docs/engineering/test_results`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-6137`
- **Test Description**:
  1. *CI Branch Build Workflow Archival Test (`TST-PRO-067.1`, ReleaseCiAndLintConfigContractTest.kt)*:
  • Inspect `.github/workflows/android-branch-build.yml`.
  • Assert presence of an artifact upload step configured with `if: always()` and step name indicating unit test report archival.
  • Assert artifact paths include `app/build/test-results/testDebugUnitTest/` and `app/build/reports/tests/testDebugUnitTest/`.
  2. *Release Workflow Test Results Packaging & Attachment Test (`TST-PRO-067.2`, ReleaseCiAndLintConfigContractTest.kt)*:
  • Inspect `.github/workflows/android-release.yml`.
  • Assert presence of step packaging `junit-test-results-<tag>.zip` (or `.tar.gz`) from unit test report directories.
  • Assert that release assets attached via `softprops/action-gh-release@v2` include the versioned test results archive pattern.
  • Assert workflow artifact upload for release test results.
  3. *Test Results Symlink Retirement & Evidence Directory Contract Test (`TST-PRO-067.3`, ReleaseCiAndLintConfigContractTest.kt & tools/verify_requirement_governance.py)*:
  • Assert `docs/engineering/test_results` symlink to transient build output is retired.
  • Assert `docs/engineering/test_evidence/` is established as canonical directory in living docs and governance scripts.
  4. *Governance Tooling Integration (`TST-PRO-067.4`, tools/test_verify_requirement_governance.py)*:
  • Assert `verify_engineering_directory_structure()` in `tools/verify_requirement_governance.py` validates canonical `test_evidence/` layout and rejects obsolete symlink.
  5. *Workflow YAML Syntax Validation (`TST-PRO-067.5`, tools/test_verify_requirement_governance.py & ReleaseCiAndLintConfigContractTest.kt)*:
  • Parse `.github/workflows/android-branch-build.yml` and `.github/workflows/android-release.yml` with YAML parser and assert zero syntax errors.

### TST-PRO-068: **Developer Sensor Simulator Self-Test Harness Contract Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-068`
- **Component**: `docs/system/sys_integration_tests.md`, `tools/run_simulator_self_tests.py`, `tools/test_simulator_self_tests.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemIntegrationTestContractTest.kt`
- **Jira**: `ATT-6166`, `ATT-8157`
- **Test Description**:
  1. *System Integration Boundary & Gap Disclosure (`TST-PRO-068.1`, SystemIntegrationTestContractTest.kt)*:
  • Assert `docs/system/sys_integration_tests.md` exists, contains required metadata header, and explicitly discloses that Python simulators do not execute the Android APK or physical hardware.
  • Assert documentation covers external system interfaces (`SYS-IF-01` BLE, `SYS-IF-02` ANT+, `SYS-IF-03` GNSS, `SYS-IF-05` Cloud) and honest allocation across `INT-SWE-01..08`, `AppSmokeAndroidTest.kt`, and manual `SYS.5`.
  2. *System Requirements Bidirectional Traceability (`TST-PRO-068.2`, SystemIntegrationTestContractTest.kt)*:
  • Assert interface specifications trace to system requirements (`SYSREQ-TRK-*`, `SYSREQ-DEX-*`) and system elements (`SYS-EL-01`..`05`).
  3. *Simulator Self-Test Runner Execution (`TST-PRO-068.3`, tools/test_simulator_self_tests.py)*:
  • Execute `tools/run_simulator_self_tests.py` against real simulator modules (`ble_hr_simulator.py`, `ble_power_simulator.py`, `ble_radar_simulator.py`) and verify JSON report schema via `--output`, explicit simulator-only metadata, and exit code 0.
  4. *Simulator Self-Test Unit Suite (`TST-PRO-068.4`, tools/test_simulator_self_tests.py)*:
  • Verify `unittest` suite for simulator handlers, targeted filtering, CLI `--output` arguments, and pure Python 3 stdlib compliance passes cleanly.

### TST-PRO-069: **System Verification Protocol & Hardware Reference Specification Contract Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-069`
- **Component**: `docs/system/sys_verification_protocol.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemVerificationProtocolContractTest.kt`, `docs/architecture.md`
- **Jira**: `ATT-6167`
- **Test Description**:
  1. *Protocol Structural Integrity & Metadata Header (`TST-PRO-069.1`, SystemVerificationProtocolContractTest.kt)*:
  • Assert `docs/system/sys_verification_protocol.md` exists and contains required metadata header referencing ASPICE SYS.5, REQ-PRO-069, and TST-PRO-069.
  • Assert protocol contains Mermaid workflow and system verification topology diagrams.
  2. *Hardware Reference & Environmental Conditions Matrices (`TST-PRO-069.2`, SystemVerificationProtocolContractTest.kt)*:
  • Assert protocol specifies hardware matrix with Google Pixel reference family, BLE HRM (Polar H10/Garmin HRM-Pro), Cycling Power (Favero Assioma/Stages/Wahoo), Garmin Varia Radar (RTL515), and Barometric Altimeter / GNSS.
  • Assert protocol specifies 5 environmental test matrices (Urban, Rural, Climb, Indoor, Longevity).
  3. *System Verification Cases & SYSREQ Traceability (`TST-PRO-069.3`, SystemVerificationProtocolContractTest.kt)*:
  • Assert protocol specifies formal test cases (`SYS-VRF-001` through `SYS-VRF-008`).
  • Assert bidirectional coverage of all system requirements (`SYSREQ-TRK-001`..`006` and `SYSREQ-DEX-001`..`006`) with zero dangling IDs.
  4. *Objective Pass/Fail Criteria & Release Record Template (`TST-PRO-069.4`, SystemVerificationProtocolContractTest.kt)*:
  • Assert protocol defines pass/fail thresholds for FIT/TCX integrity, Strava/Dropbox sync, RF reconnection, sample loss $\le 1\%$, and battery drain $\le 8\%$/hr.
  • Assert protocol includes release sign-off record template with signature fields for release governance.

### TST-PRO-070: **Living Documentation Bidirectional Reference Integrity Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-070`
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-6121`
- **Test Description**:
  1. *Dangling TST Detection in Requirements (`TST-PRO-070.1`, tools/test_verify_requirement_governance.py)*:
  • Assert that `find_dangling_references()` detects unresolvable `TST-*` IDs cited in `- **Tests**:` fields of REQs, reporting source file, line number, and target ID.
  2. *Dangling REQ Detection in Tests (`TST-PRO-070.2`, tools/test_verify_requirement_governance.py)*:
  • Assert that `find_dangling_references()` detects unresolvable `REQ-*` IDs cited in `- **Requirement(s)**:` fields of TSTs, reporting source file, line number, and target ID.
  3. *Legacy Allowlist Tolerance & New Reference Rejection (`TST-PRO-070.3`, tools/test_verify_requirement_governance.py)*:
  • Assert that `verify_dangling_references()` emits warnings and returns success (`True`) for known allowlisted legacy dangling links.
  • Assert that any net-new dangling link outside the allowlist fails verification (`False`) with error diagnostics.
  4. *Strict Enforcement Mode (`TST-PRO-070.4`, tools/test_verify_requirement_governance.py)*:
  • Assert that passing `--enforce-links` / `--fail-on-dangling` (or `fail_on_dangling=True`) returns failure (`False`) when any dangling reference is present.
  5. *Clean Repository Resolution (`TST-PRO-070.5`, tools/test_verify_requirement_governance.py)*:
  • Assert that verification passes cleanly when all cited IDs resolve to valid headings.

### TST-PRO-071: **Living Documentation Bidirectional REQ-TST Traceability & Code Coverage Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-071`
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-6122`
- **Test Description**:
  1. *Category 1 Calculation (REQs without TST) (`TST-PRO-071.1`, tools/test_verify_requirement_governance.py)*:
  • Assert that requirements with missing, empty, or 'None' `Tests` fields are correctly categorized and quantified.
  2. *Category 2 Calculation (TSTs without Test Code) (`TST-PRO-071.2`, tools/test_verify_requirement_governance.py)*:
  • Assert that TST headings lacking corresponding test code tags in test directories are detected and quantified.
  3. *Category 3 Calculation (Code Tags without Spec) (`TST-PRO-071.3`, tools/test_verify_requirement_governance.py)*:
  • Assert that code tags referencing test IDs not defined in living doc headings are detected and reported.
  4. *Category 4 Calculation (TSTs not Cited Back by REQs) (`TST-PRO-071.4`, tools/test_verify_requirement_governance.py)*:
  • Assert that TST specifications whose cited REQs do not include them in the `Tests` field are identified.
  5. *Report Output Formatting (`TST-PRO-071.5`, tools/test_verify_requirement_governance.py)*:
  • Assert that Markdown and JSON coverage reports format counts, totals, and percentages accurately.
  6. *Threshold Gate Ratcheting (`TST-PRO-071.6`, tools/test_verify_requirement_governance.py)*:
  • Assert that verifier fails with exit code 1 when coverage metrics fall below configured minimum thresholds, and passes when thresholds are met.

### TST-NFR-001: **Deterministic EKF Timing Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-NFR-001`
- **Component**: `UnicycleOdometryEkf.kt`, `KinematicAltitudeSlopeEkf.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured JVM EKF Timing & Delta-T Benchmark (`TST-NFR-001.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: JIT warmup completed; high-frequency synthetic IMU hardware timestamps with simulated thread arrival jitter.
  3. *Action*: Run `UnicycleOdometryEkf` / `KinematicAltitudeSlopeEkf` motion predict/update loops measuring elapsed step latency (`System.nanoTime`) and hardware-timestamp Delta-T deviation, emitting JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Delta-T jitter <= 2.0 ms and measured EKF cycle p95 latency <= 2.0 ms.

### TST-NFR-002: **Stationary Pinning Drift Prevention Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-NFR-002`
- **Component**: `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_ATTFused.kt`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured Stationary Replay Simulation (`TST-NFR-002.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Robolectric replay with stationary GNSS jitter within deadband + IMU rest state on `SpeedAndLocationDevice`.
  3. *Action*: Replay 30-minute (1,800-tick) stationary window followed by movement resumption, measuring horizontal drift (m/min), unpin latency (s), and replay runtime, emitting JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Accumulated horizontal drift < 0.5 m/min; coordinate unpinning <= 1.0 s upon movement resumption.

### TST-NFR-003: **Periodic Tick Latency Budget Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration
- **Requirement(s)**: `REQ-NFR-003`
- **Component**: `TrackerService.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured `TrackerService` 1-Hz Tick Latency Integration Benchmark (`TST-NFR-003.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Active `TrackerService` Robolectric recording session after JIT warmup.
  3. *Action*: Measure >= 200 consecutive 1-Hz tick cycles via `System.nanoTime`, compute p95/p99/max execution duration, and emit JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Tick p99 execution duration < 50 ms on 1000 ms cycle (>= 950 ms headroom).

### TST-NFR-004: **CPU Consumption Ceiling Verification** [Planned]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: On-Device Manual
- **Requirement(s)**: `REQ-NFR-004`
- **Component**: `TrackerService.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Attested On-Device Manual Protocol — `simpleperf` / `dumpsys cpuinfo` (`TST-NFR-004.1`).
  2. *Preconditions*: Physical Pixel reference device; active 30-minute background tracking session with screen off, GNSS 1 Hz, and 2 BLE sensors connected.
  3. *Action*: Execute `adb shell dumpsys cpuinfo` / Android Studio CPU Profiler capture across the 30-minute session and record attestation (device model, Android build, date, operator, measured % single-core CPU, PASS/FAIL). Never falsely satisfied by JVM unit tests.
  4. *Expected Result*: Attested average single-core CPU consumption < 5.0%.

### TST-NFR-005: **Dedicated Heap Footprint Ceiling Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration
- **Requirement(s)**: `REQ-NFR-005`
- **Component**: `TrackerService.java`, `LiveWorkoutSession.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured Endurance Heap Footprint Benchmark (`TST-NFR-005.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Warmed JVM/Robolectric `TrackerService` / `LiveWorkoutSession` session with post-GC baseline heap recorded.
  3. *Action*: Replay 3,600+ 1-Hz multi-sensor telemetry ticks, invoke GC, measure retained heap delta (`MB`) and total heap (`MB`), and emit JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Dedicated retained heap delta < 40 MB; total heap RAM <= 150 MB.

### TST-NFR-006: **Tracking Battery Drain Ceiling Verification** [Planned]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: On-Device Manual
- **Requirement(s)**: `REQ-NFR-006`
- **Component**: `TrackerService.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Attested On-Device Manual Protocol — Battery Historian / `dumpsys batterystats` (`TST-NFR-006.1`).
  2. *Preconditions*: Physical Pixel reference device unplugged at >= 90% SoC; active GNSS + paired BLE/ANT+ sensors.
  3. *Action*: Reset `adb shell dumpsys batterystats --reset`, run 60-minute screen-off tracking and 60-minute screen-on cockpit map tracking (50% brightness), dump `batterystats`, and record attested discharge rates (%/h), device, build, date, operator, and verdict.
  4. *Expected Result*: Attested battery drain <= 5.0%/h screen off; <= 12.0%/h screen on with cockpit map.

### TST-NFR-007: **Sensor Dispatch Latency Budget Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration
- **Requirement(s)**: `REQ-NFR-007`
- **Component**: `BANALService.java`, `ProxySensor.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured Sensor Dispatch Latency Benchmark (`TST-NFR-007.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Warmed Robolectric `BANALService` / `ProxySensor` pipeline with active subscribers.
  3. *Action*: Dispatch >= 1,000 synthetic sensor events, measure timestamp delta (`System.nanoTime`) to subscriber delivery, and emit p99/max latency (ms) to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Measured p99 dispatch latency < 25 ms with zero dropped packets.

### TST-NFR-008: **Sensor Connection Failover Timeout Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-NFR-008`
- **Component**: `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `MyBTLEDevice.java`, `BANALService.java`, `ProxySensor.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured Disconnect/Watchdog Failover Benchmark (`TST-NFR-008.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Active radar/BLE/proxy sensor state with `WATCHDOG_TIMEOUT_MS = 3500L` and secondary source or reconnect handler.
  3. *Action*: Simulate abrupt packet starvation, advance/observe watchdog & failover dispatch timing, measure elapsed failover/reconnect initiation latency (`ms`), and emit JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Measured failover/reconnect initiation <= 3.5 s (`3500 ms`) observing §4.8 priority hierarchy.

### TST-NFR-009: **Tracking WakeLock Bounding Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration
- **Requirement(s)**: `REQ-NFR-009`
- **Component**: `TrackerService.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6735`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured `ShadowPowerManager` WakeLock Lifecycle Test (`TST-NFR-009.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Robolectric `TrackerService` lifecycle driving `onCreate` -> `onStartCommand(START_NORMAL)` -> `PAUSED` -> `TRACKING` -> `ACTION_STOP` -> `onDestroy`.
  3. *Action*: Assert `ShadowPowerManager` WakeLock `isHeld()` for `aTrainingTracker:TrackingLock` across every transition, measure release latency (`ms`), and emit JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: WakeLock held throughout active tracking and pause monitoring; released immediately (`0` leaked WakeLocks) upon `ACTION_STOP` / `onDestroy` finalization.

### TST-NFR-010: **Database Sample Write Latency Budget Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration
- **Requirement(s)**: `REQ-NFR-010`
- **Component**: `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6735`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured SQLite WAL Write Latency Benchmark (`TST-NFR-010.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Real Robolectric SQLite database in WAL mode after warmup inserts on a background executor (`mDbExecutor` semantics).
  3. *Action*: Measure per-row `SQLiteDatabase.insertOrThrow` latency over >= 1,000 consecutive 1-Hz workout sample rows, verify non-main-thread execution, and emit p95/p99/max ms to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Measured p99 write latency < 30 ms per sample with zero operations on the Android main thread.

### TST-NFR-011: **Telemetry Storage Growth Rate Ceiling Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration
- **Requirement(s)**: `REQ-NFR-011`
- **Component**: `WorkoutSamplesDatabaseManager.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured SQLite Storage Progression Integration Test (`TST-NFR-011.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Real Robolectric SQLite workout samples table with WAL checkpoint baseline size measured.
  3. *Action*: Insert 3,600 consecutive 1-Hz multi-sensor rows (1-hour workout), run `PRAGMA wal_checkpoint(TRUNCATE)`, measure `.db` file byte delta (`KB/h`), and emit JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Measured storage growth <= 360 KB/h (~100 bytes/sample).

### TST-NFR-012: **Cockpit Frame Render Budget Verification** [Planned]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: On-Device Manual
- **Requirement(s)**: `REQ-NFR-012`
- **Component**: `SensorGridScreen.kt`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Attested On-Device Manual Protocol — AndroidX Macrobenchmark `FrameTimingMetric` / `dumpsys gfxinfo` (`TST-NFR-012.1`).
  2. *Preconditions*: Physical Pixel device rendering `SensorGridScreen` live 1-Hz telemetry cards for 60 seconds.
  3. *Action*: Collect `adb shell dumpsys gfxinfo com.atrainingtracker.trainingtracker framestats` (or Macrobenchmark `FrameTimingMetric`) and record attested p95 frame time (ms), device, build, date, operator, and verdict.
  4. *Expected Result*: Attested 95th-percentile frame render duration < 16.6 ms (sustaining >= 60 FPS).

### TST-NFR-013: **Map Polyline Update Latency Budget Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-NFR-013`
- **Component**: `MapLayers.kt`, `ATrainingTrackerMap.kt`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured Map Polyline Decimation Benchmark (`TST-NFR-013.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: Warmed JVM benchmark with a 10,000-point synthetic GPS `LatLng` track.
  3. *Action*: Execute `IncrementalTrackDecimator` / `decimateLiveTrack` (`MapLayers.kt`) across incremental coordinate appends, measure elapsed `System.nanoTime` (ms), and emit p95/max ms to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: Measured polyline geometry update latency < 30 ms.

### TST-NFR-014: **Cockpit Telemetry Emission Rate Throttling Verification** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-NFR-014`
- **Component**: `BANALServiceRepository.kt`, `TrackingTabsViewModel.kt`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-6181`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Measured Coroutine `TestScope` 1-Hz Emission Throttling Test (`TST-NFR-014.1`, `MeasuredNfrBenchmarkTest.kt`).
  2. *Preconditions*: High-frequency (> 4 Hz) mock sensor updates feeding `BANALServiceRepository` / `TrackingTabsViewModel`.
  3. *Action*: Advance virtual time over 5.0 seconds (`5,000 ms`), count distinct `allFilteredSensorData` / `StateFlow` periodic emissions, verify rate <= 1.0 Hz, and emit measured emission count & interval to `app/build/reports/nfr/nfr_measurements.json`.
  4. *Expected Result*: <= 5 distinct periodic UI emissions over 5.0 seconds (throttled to <= 1.0 Hz).

### TST-NFR-015: **Cold Start Startup Latency Budget Verification** [Planned]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: On-Device Manual
- **Requirement(s)**: `REQ-NFR-015`
- **Component**: `MainActivityWithNavigation.kt`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Attested On-Device Manual Protocol — Cold Start `am start -W` / Macrobenchmark `StartupMode.COLD` (`TST-NFR-015.1`).
  2. *Preconditions*: Physical Pixel device with app force-stopped before each of >= 5 cold launches.
  3. *Action*: Measure TTID (`TotalTime`) and TTFD (`reportFullyDrawn`) via `adb shell am start -W` / Macrobenchmark and record attested median/p95 ms, device, build, date, operator, and verdict.
  4. *Expected Result*: Attested TTID <= 1200 ms; TTFD <= 1500 ms.

### TST-NFR-016: **GNSS Horizontal Trajectory Accuracy Verification** [Planned]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: On-Device Manual
- **Requirement(s)**: `REQ-NFR-016`
- **Component**: `MySensorManager.java`, `SpeedAndLocationDevice_ATTFused.kt`, `docs/architecture.md` §4.8
- **Jira**: `ATT-6139`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Attested On-Device Manual Protocol — Open-Sky Field Track vs Surveyed Reference (`TST-NFR-016.1`).
  2. *Preconditions*: Open-sky field course with surveyed RTK/ground-truth polyline on physical Pixel device.
  3. *Action*: Record workout track, export GPX, compute orthogonal cross-track error against reference polyline, and record attested p95 error (m), RMSE (m), device, build, date, operator, and verdict.
  4. *Expected Result*: Attested 95th-percentile horizontal error <= 5.0 m; cross-track RMSE <= 3.0 m.

### TST-NFR-017: **Production Crash-Free Session Stability Verification** [Planned]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: On-Device Manual
- **Requirement(s)**: `REQ-NFR-017`
- **Component**: `TrainingApplication.java`, `docs/architecture.md`
- **Jira**: `ATT-6139`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Attested On-Device Manual Protocol — Play Console Android Vitals Crash Rate (`TST-NFR-017.1`).
  2. *Preconditions*: Production/staging release telemetry accumulated in Google Play Console Android Vitals over rolling 30-day window.
  3. *Action*: Export rolling 30-day crash-free session rate from Play Console / Crashlytics and record attested percentage, release version, date, operator, and verdict.
  4. *Expected Result*: Attested production crash-free session rate >= 99.5% (staging >= 99.0%).

### TST-NFR-018: **Application Not Responding (ANR) Rate Ceiling Verification** [Planned]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: On-Device Manual
- **Requirement(s)**: `REQ-NFR-018`
- **Component**: `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `docs/architecture.md` §4.9
- **Jira**: `ATT-6139`, `ATT-8158`
- **Test Description**:
  1. *Scope*: Attested On-Device Manual Protocol — Play Console Android Vitals ANR Rate & StrictMode (`TST-NFR-018.1`).
  2. *Preconditions*: Production release monitored in Google Play Console Android Vitals plus on-device StrictMode session audit.
  3. *Action*: Export rolling 30-day user-perceived ANR rate from Play Console, inspect StrictMode/Perfetto logs, and record attested ANR rate (%), release version, date, operator, and verdict.
  4. *Expected Result*: Attested production ANR rate <= 0.05% (threshold 0.47%); zero main-thread blocking I/O violations.

### TST-PRO-072: **Release Manager System Verification Evidence Integration & Release Gating Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-072`
- **Component**: `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseManagerSystemEvidenceContractTest.kt`, `docs/architecture.md`
- **Jira**: `ATT-6169`, `ATT-8157`
- **Test Description**:
  1. *Skill System Evidence Gate Specification Contract Test (`TST-PRO-072.1`, ReleaseManagerSystemEvidenceContractTest.kt)*:
  • Assert that `.agents/skills/release-manager/SKILL.md` exists, mandates unit/`INT-SWE-01..08` + `SYS.5` (`sys_verification_record.md`) + `verification_summary.md` release gates, and does NOT mandate `system_integration_results.json` or invalid `--output-json` as a blocking SYS.4 gate.
  2. *Release Tag Blocking Logic Contract Test (`TST-PRO-072.2`, ReleaseManagerSystemEvidenceContractTest.kt)*:
  • Assert that the release checklist and step-by-step procedures explicitly block tag creation and Play Store distribution if `sys_verification_record.md` or `verification_summary.md` is missing, failing, or has unapproved deviations.
  3. *Release Template & Directory Structure Contract Test (`TST-PRO-072.3`, ReleaseManagerSystemEvidenceContractTest.kt)*:
  • Assert that `docs/releases/` `README.md` and `TEMPLATE.md` specify `docs/releases/<tag>/` layout, `SYS.5` sign-off criteria, and non-gating simulator self-test status.
  4. *Contract Test Suite Execution & Governance Parity (`TST-PRO-072.4`, ReleaseManagerSystemEvidenceContractTest.kt & tools/verify_requirement_governance.py)*:
  • Assert `ReleaseManagerSystemEvidenceContractTest.kt` passes cleanly under Gradle and `python3 tools/verify_requirement_governance.py` confirms 100% living documentation parity.

### TST-PRO-073: **Evidence-Based Requirement Status Model and Master Index Parity Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-073`
- **Scope**: Contract Tests & Tooling Unit Tests
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`
- **Jira**: `ATT-6126`
- **Test Description**:
  1. *Headings Standardization (`TST-PRO-073.1`, AspiceSweAuditContractTest.kt)*:
     • Assert that all living requirement and test headings end with standard status tokens: `[Verified]`, `[Implemented]`, `[Planned]`, or `[Open]`.
  2. *4-Column Master Table Parity (`TST-PRO-073.2`, AspiceSweAuditContractTest.kt)*:
     • Assert that master tables in `docs/requirements.md` and `docs/tests.md` have 4 numeric columns (Total, Verified, Implemented, Planned/Open) matching shard counts with 100% mathematical parity.
  3. *Verifier 4-Column Sync & Parity (`TST-PRO-073.3`, tools/test_verify_requirement_governance.py)*:
     • Assert that `verify_master_table_parity()` and `recalculate_master_index_tables()` correctly calculate and output 4-column master table records.
  4. *Evidence Status Verification Rule (`TST-PRO-073.4`, tools/test_verify_requirement_governance.py)*:
     • Assert that requirements claiming `[Verified]` without an existing TST ID fail verification, while requirements citing existing TST IDs pass cleanly.

### TST-PRO-074: **Release Verification Summary Generator Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-074`
- **Component**: `tools/generate_release_verification_summary.py`, `tools/test_generate_release_verification_summary.py`, `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseManagerSystemEvidenceContractTest.kt`
- **Jira**: `ATT-6138`, `ATT-8157`, `ATT-8200`, `ATT-9495`, `ATT-10796`
- **Test Description**:
  1. *CLI Argument Parsing, Tag Normalization & Default Output Path Test (`TST-PRO-074.1` [Verified (ATT-8200)], test_generate_release_verification_summary.py)*:
  • Verify CLI accepts `--tag`, `--commit`, `--out`, `--check-release-gate`, and coverage threshold flags, normalizing canonical `V<versionName>__<versionCode>` tags (e.g. `V5.0.0__273`) to dossier directory `docs/releases/V5.0.0/` (unless `docs/releases/<raw_tag>/` explicitly exists) while recording raw tag, `versionCode`, and dossier path in the generated summary header.
  2. *Unit Test Report Parsing & Raw/Normalized Archival Link Test (`TST-PRO-074.2` [Verified (ATT-10796)], test_generate_release_verification_summary.py)*:
  • Verify parsing of JUnit XML reports across `testDebugUnitTest/` and flavor-qualified `testPlayDebugUnitTest/`, versioned archive lookup checking raw-tag `build-evidence/junit-test-results-<raw_tag>.zip` first with fallback to `build-evidence/junit-test-results-<dossier_tag>.zip`, and fail-closed committed `docs/engineering/test_evidence/` JSON fallback (`<raw_tag>.json`, `<dossier_tag>.json`, or latest `weekly_*.json`, rejecting `total <= 0` or `FAIL`/`failures > 0`).
  3. *Coverage JSON Key Parity, `ERROR:`/`FAIL:` Gate Detection & Subprocess Fallback Test (`TST-PRO-074.3` [Verified (ATT-8200)], test_generate_release_verification_summary.py)*:
  • Verify `collect_coverage_summary()` catches `"ERROR: Gate violated: ..."` diagnostics (and non-empty fallback when `gate_ok=False`), parses `stdout` JSON even on non-zero subprocess exit, extracts exact non-zero `category_3_code_tags_without_spec` and `category_4_tsts_not_cited_back` dicts, renders `[ FAIL ]` / `BLOCKED`, and returns exit code `1` under `--fail-on-deviations`.
  4. *SYS.5 Normalized Dossier Gate, QA Sign-Off Placeholder Rejection & Non-Blocking Legacy Simulator Summary Test (`TST-PRO-074.4` [Verified (ATT-9495)], test_generate_release_verification_summary.py)*:
  • Verify `collect_sys5_summary()` and `collect_sys4_summary()` resolve `docs/releases/V5.0.0/` cleanly when invoked with `--tag V5.0.0__273`, while missing/legacy `system_integration_results.json` raises zero blocking deviations; verify both distinct formal QA roles (`System Verification Engineer` and `Quality Gatekeeper`) require concrete signer names + `YYYY-MM-DD` dates, rejecting blank, short-underscore, missing-`Date:`, template, duplicate-role, `[AWAITING...]`, and case-insensitive `[PENDING...]` lines with `has_signoff=False`.
  5. *End-to-End Markdown Summary Generation, `--check-release-gate`, Contract & Governance Parity Test (`TST-PRO-074.5` [Verified (ATT-9495)], test_generate_release_verification_summary.py, ReleaseManagerSystemEvidenceContractTest.kt & tools/verify_requirement_governance.py)*:
  • Verify end-to-end generation of `verification_summary.md` under normalized tag, `--check-release-gate` (including `>=7`-char hex `--commit` validation, `docs/releases/`-only ancestor sign-off diffs vs non-dossier code-change rejection, `--fresh-summary` live-deviation `[x]` coverage, unchecked-deviation rejection on `PASS`, `--require-signed-deviations` rejecting stale `PASS` summaries, and anchored Section 7 role matching), `ReleaseManagerSystemEvidenceContractTest` (`README.md` / `TEMPLATE.md` invariants), and 100% living documentation governance parity (`Localization Parity: N/A - no UI strings`).

### TST-PRO-075: **Requirement Tests Field Format & Traceability Governance Verifier Test Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-075`
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-6125`
- **Test Description**:
  1. *Conforming Syntax Acceptance Test (`TST-PRO-075.1`, test_verify_requirement_governance.py)*:
  • Assert that single and multiple backticked test IDs (e.g. `` `TST-CON-001` ``, `` `TST-CON-001`, `TST-CON-002` ``) and valid placeholders (`None`, `Planned`, `Review`, `Manual inspection`) pass validation with 0 errors.
  2. *Corrupted Sentence Fragment Rejection Test (`TST-PRO-075.2`, test_verify_requirement_governance.py)*:
  • Assert that unclosed backticks, dangling boolean expressions (e.g. `code == 201 check...`), and trailing pipe metadata (e.g. `| **Tickets**: ATT-...`) are detected as violations.
  3. *Misplaced Source File Rejection Test (`TST-PRO-075.3`, test_verify_requirement_governance.py)*:
  • Assert that Kotlin/Java/XML filenames in `Tests:` fields are detected as violations.
  4. *Clean-Room Shard Audit & Governance Parity (`TST-PRO-075.4`, verify_requirement_governance.py)*:
  • Assert `tools/verify_requirement_governance.py` passes with exit code 0 across all 9 shards and master index tables match with 100% parity.

### TST-PRO-076: **System-to-Software Requirement Traceability & Governance Verification Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-076`
- **Scope**: Tooling Unit Tests, Contract Tests & Governance Integration
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system/system_software_traceability.md`, `docs/project_governance.md`
- **Jira**: `ATT-6163`
- **Test Description**:
  1. *SYSREQ Citation Integrity Unit Test (`TST-PRO-076.1`, test_verify_requirement_governance.py)*:
  • Verify that `verify_system_software_traceability()` passes when all cited `SYSREQ-*` IDs exist in `docs/system/sysreq_*.md`, and fails with descriptive errors when an ungrounded or dangling `SYSREQ-XXX` is cited.
  2. *SYSREQ Coverage by Software Requirements Test (`TST-PRO-076.2`, test_verify_requirement_governance.py)*:
  • Verify that 100% of declared system requirements (`SYSREQ-TRK-001`..`006`, `SYSREQ-DEX-001`..`006`) are refined by software requirements, and flag missing coverage if any system requirement is unrefined.
  3. *Domain & Prefix Tailoring Governance Rule Test (`TST-PRO-076.3`, test_verify_requirement_governance.py)*:
  • Verify that software requirements belonging to tailored prefix families (`UI`, `UNT`, `PRO`, etc.) are recognized as software-derived (`[SWE-Derived]`) with valid architectural rationale.
  4. *CLI Integration & Living Documentation Parity Test (`TST-PRO-076.4`, tools/verify_requirement_governance.py & AspiceSweAuditContractTest.kt)*:
  • Verify end-to-end execution of `python3 tools/verify_requirement_governance.py --verify-sys-trace` and assert 100% master index parity across all living documentation shards.

### TST-PRO-077: **Requirement Attributes Governance Verification Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-077`
- **Scope**: Tooling Unit Tests, Contract Tests & Governance Integration
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `.agents/skills/stage2-req-test-spec/SKILL.md`, `templates/test_spec_template.md`, `docs/requirements.md`
- **Jira**: `ATT-6136`
- **Test Description**:
  1. *Requirement Attribute Presence & Domain Validation Unit Test (`TST-PRO-077.1`, test_verify_requirement_governance.py)*:
  • Verify that `verify_requirement_attributes()` passes when all three attributes (Priority, Type, Verification Method) are present and valid, and fails when any attribute is missing, empty, or has an invalid value.
  2. *Git Diff Enforcement & Legacy Tolerance Unit Test (`TST-PRO-077.2`, test_verify_requirement_governance.py)*:
  • Verify that diff-based checking enforces all three attributes on newly added or modified requirements while emitting warnings for untouched legacy requirements.
  3. *Strict CLI Enforcement Flag Test (`TST-PRO-077.3`, test_verify_requirement_governance.py)*:
  • Verify that `--enforce-attributes` / `--fail-on-missing-attributes` fails with exit code 1 if any requirement in the repository lacks valid attributes.
  4. *Template & Living Documentation Parity Audit (`TST-PRO-077.4`, tools/verify_requirement_governance.py)*:
  • Verify that Stage 2 skill template, deliverable template, and `docs/requirements.md` contain standardized attribute fields and living documentation master tables maintain 100% parity.

### TST-PRO-079: **Aftermath Reviews Test Evidence Backfill & Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-079`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/requirements/req_aftermath_reviews.md`, `docs/tests/tst_aftermath_reviews.md`, `ZoneDistributionCardTest.kt`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-6128`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 (100% REQs with TST), 0 gaps in Category 2 for TST-REV (100% TSTs with code), 0 gaps in Category 3 for TST-REV, and 0 gaps in Category 4 for TST-REV (100% bidirectional citation).
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links` and `--check-evidence` asserting zero dangling references and zero ungrounded Verified statuses in `aftermath_reviews`.
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all 12 `REQ-REV-*` requirements define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionCardTest"` asserting 100% pass rate.

### TST-PRO-078: **Tracking Cockpit Verification & Bidirectional Traceability Verification Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-078`
- **Scope**: Tooling Unit Tests, Contract Tests & Governance Integration
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/requirements/req_tracking_cockpit.md`, `docs/tests/tst_tracking_cockpit.md`
- **Jira**: `ATT-6127`
- **Test Description**:
  1. *Tracking Cockpit Domain Coverage Test (`TST-PRO-078.1`, test_verify_requirement_governance.py)*:
  • Verify that `calculate_traceability_coverage()` across `req_tracking_cockpit.md` and `tst_tracking_cockpit.md` yields $\ge 95\%$ Category 1 coverage and $\ge 95\%$ Category 4 bidirectional coverage with zero ungrounded [Verified] claims.
  2. *Zero Dangling Reference Verification Test (`TST-PRO-078.2`, verify_requirement_governance.py)*:
  • Verify that `find_dangling_references()` detects zero dangling references in `req_tracking_cockpit.md` and `tst_tracking_cockpit.md` after removing `TST-FUSION-001`..`003` and `REQ-TRK-035` from legacy allowlists.
  3. *Living Documentation Master Table Parity Test (`TST-PRO-078.3`, AspiceSweAuditContractTest.kt)*:
  • Verify 100% mathematical parity across all 4 columns of `docs/requirements.md` and `docs/tests.md` via `verify_master_table_parity()` and `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.AspiceSweAuditContractTest"`.

### TST-PRO-080: **Aftermath Periods Test Evidence Backfill & Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-080`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/requirements/req_aftermath_periods.md`, `docs/tests/tst_aftermath_periods.md`, `PeriodBarGraphTest.kt`, `WorkoutShareBottomSheetContractTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyViewModelTest.kt`, `SportingJourneyCalculatorTest.kt`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-6129`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 for aftermath_periods (100% REQs with TST), 0 gaps in Category 4 for aftermath_periods, and 0 Category 3 tags for SPT.
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links` and `--check-evidence` asserting zero dangling references and zero ungrounded Verified statuses in `aftermath_periods`.
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all 41 requirements in `req_aftermath_periods.md` define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `./gradlew testDebugUnitTest --tests "*PeriodBarGraph*" --tests "*SportingJourney*"` asserting 100% pass rate.

### TST-PRO-081: **Maps and Navigation Test Evidence Backfill & Bidirectional Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-081`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Scope**: Governance Verification, Coverage Analysis & Unit Tests
- **Component**: `docs/requirements/req_maps_navigation.md`, `docs/tests/tst_maps_navigation.md`, `WaypointBadgeMarkerTest.kt`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-6131`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 for maps_navigation (100% REQs with TST), resolution of `TST-MAP-038` in Category 3, and 100% bidirectional citation for all MAP and NAV test specifications in Category 4.
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links` and `--check-evidence` asserting zero dangling references in `maps_navigation` (pruning `REQ-MAP-037` from legacy allowlist) and zero ungrounded Verified statuses.
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all 75 requirements in `req_maps_navigation.md` define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.map.WaypointBadgeMarkerTest"` asserting 100% pass rate.

### TST-PRO-082: **Settings and Profiles Test Evidence Backfill & Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-082`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/requirements/req_settings_profiles.md`, `docs/tests/tst_settings_profiles.md`, `WorkoutClusterCounterTest.kt`, `WorkoutClusterStatsTest.kt`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-6133`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 for settings_profiles (100% REQs with TST), 0 gaps in Category 4 for settings_profiles, and 0 Category 3 tags for SET.
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links` and `--check-evidence` asserting zero dangling references and zero ungrounded Verified statuses in `settings_profiles`.
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all 102 requirements in `req_settings_profiles.md` define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `./gradlew testDebugUnitTest --tests "*Cluster*" --tests "*Setting*"` asserting 100% pass rate.

### TST-PRO-083: **Data Migration and Export Test Evidence Backfill & Bidirectional Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-083`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Scope**: Governance Verification, Coverage Analysis & Unit Tests
- **Component**: `docs/requirements/req_data_migration_export.md`, `docs/tests/tst_data_migration_export.md`, `WorkoutDeletionHelperTest.kt`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-6134`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 for data_migration_export (100% REQs with TST), resolution of `REQ-DAT-010` ungrounded claim, and 100% bidirectional citation for all DAT, EXP, EXT, and MIG test specifications in Category 4.
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links` and `--check-evidence` asserting zero dangling references in `data_migration_export` and zero ungrounded Verified statuses (pruning `REQ-DAT-010` from `LEGACY_UNGROUNDED_VERIFIED_REQS`).
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all 130 requirements in `req_data_migration_export.md` define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.database.WorkoutDeletionHelperTest"` asserting 100% pass rate.

### TST-PRO-084: **Store Presence Test Evidence Backfill & Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-084`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/requirements/req_store_presence.md`, `docs/tests/tst_store_presence.md`, `PlayStoreListingContractTest.kt`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-6135`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 for store_presence (100% REQs with TST), 0 gaps in Category 2 for store_presence (10/10 TSTs tagged in code), and 0 gaps in Category 4 for store_presence.
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links` and `--check-evidence` asserting zero dangling references and zero ungrounded Verified statuses in `store_presence`.
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all 10 requirements in `req_store_presence.md` define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.*"` asserting 100% pass rate.

### TST-PRO-085: **UI Design System Test Evidence Backfill & Bidirectional Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-085`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Scope**: Governance Verification, Coverage Analysis & Unit Tests
- **Component**: `docs/requirements/req_ui_design_system.md`, `docs/tests/tst_ui_design_system.md`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-6132`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 for ui_design_system (100% REQs with TST), 0 ungrounded claims, and 100% bidirectional citation for all UI and UNT test specifications in Category 4.
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links`, `--check-evidence`, and `--enforce-unique` asserting zero dangling references and zero ungrounded Verified statuses in `ui_design_system` (pruning all UI items from legacy allowlists).
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all 452 requirements in `req_ui_design_system.md` define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.theme.ThemeColorCentralizationAuditTest" --tests "com.atrainingtracker.banalservice.sensor.formater.TimeFormatterTest"` asserting 100% pass rate.

### TST-PRO-086: **Process Stability Test Evidence Backfill & Traceability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-086`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/requirements/req_process_stability.md`, `docs/tests/tst_process_stability.md`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-6130`
- **Test Description**:
  1. *Coverage & Existence Matrix Verification*: Run `python3 tools/verify_requirement_governance.py --coverage` asserting 0 gaps in Category 1 for process_stability (100% REQs with TST), zero dangling references originating from this domain, and >= 95% Category 4 bidirectional parity.
  2. *Dangling Link & Evidence Audit*: Run `python3 tools/verify_requirement_governance.py --check-links` and `--check-evidence` asserting zero dangling references and zero ungrounded Verified statuses in `process_stability`.
  3. *Attribute Compliance Check*: Run `python3 tools/verify_requirement_governance.py --check-attributes` asserting all requirements in `req_process_stability.md` and test specifications in `tst_process_stability.md` define valid Priority, Type, and Verification Method attributes.
  4. *Targeted Unit Test Verification*: Execute `python3 -m unittest tools/test_verify_requirement_governance.py` asserting 100% pass rate across all governance verifier unit tests.

### TST-PRO-087: **Machine-Verified Bidirectional Traceability & Ratchet Baseline Verification Suite** [Verified]
- **Verifies**: `REQ-PRO-087`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/traceability_baseline.json`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-7561`
- **Test Description**:
  1. *Bidirectional Orphan Verification*: Run `python3 tools/verify_requirement_governance.py` asserting all declared REQs have verifying TSTs and all TSTs declare valid REQs, or are recorded in `tools/traceability_baseline.json`.
  2. *Baseline Ratchet Monotonicity Test*: Execute unit tests in `tools/test_verify_requirement_governance.py` simulating addition of new unlinked REQs and baseline growth, verifying immediate CI failure.
  3. *Syntax Flexibility & Shorthand Normalization*: Verify parser supports `Verifies:` and legacy `Requirement(s):` syntax, and confirm normalized links for `TST-MIG-001`, `TST-UI-310`, and the 6 historical unreferenced requirements.
  4. *Targeted Unit Test Verification*: Execute `python3 -m unittest tools/test_verify_requirement_governance.py` asserting 100% pass rate.

---

### TST-PRO-088: **System Verification Protocol Sign-Off & Release Gating Verification Suite** [Planned]
- **Verifies**: `REQ-PRO-088`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/releases/V5.0.0/sys_verification_record.md`, `tools/run_system_integration_tests.py`, `.github/workflows/android-release.yml`, `tools/test_generate_release_verification_summary.py`, `tools/test_system_integration_tests.py`
- **Jira**: `ATT-7560`, `ATT-8141`
- **Test Description**:
  1. *SYS.5 Verification Record & Release Gating Contract*: Verify that `docs/releases/V5.0.0/sys_verification_record.md` exists, defines all 8 `SYS-VRF-001`..`008` cases, validates absence of synthetic placeholder serials (`*-REF-*`), and enforces human PO attestation prior to release qualification.
  2. *System Integration Runner & Wire Protocol Alignment*: Execute `tools/run_system_integration_tests.py` verifying all 6 cases (`SYS-INT-001`..`006`) pass cleanly including `SYS-INT-003`.
  3. *Release Verification Summary Gating*: Run `tools/generate_release_verification_summary.py --tag V5.0.0 --fail-on-deviations` asserting that unbacked or placeholder verification records correctly yield `BLOCKED` and missing human attestation prevents release candidate authorization.
  4. *Targeted Regression Test Execution*: Run unit tests in `tools/test_generate_release_verification_summary.py` and `tools/test_system_integration_tests.py` asserting 100% pass rate.


---

### TST-PRO-089: **Kover Verification Gate Execution and Multi-Package Rule Audit** [Verified]
- **Verifies**: `REQ-PRO-089`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/build.gradle`, `ReleaseCiAndLintConfigContractTest.kt`, `docs/tests.md`, `docs/coding_standards.md`
- **Jira**: `ATT-7563`, `ATT-9503`
- **Test Description**:
  1. *Test Suite Hygiene Verification*: Execute `./gradlew testDebugUnitTest` and assert all unit tests pass (100% pass rate; KW47 archived snapshot `weekly_2026_KW47.md` measured `86.38%` global line / `64.96%` global branch coverage).
  2. *Kover Global Rule Verification*: Verify `app/build.gradle` `Global Coverage Floor` via `ReleaseCiAndLintConfigContractTest.testBuildGradle_koverPluginAndConfiguration` enforces line coverage $\ge 70\%$ (`minBound(70)`) and branch coverage $\ge 50\%$ (`CoverageUnit.BRANCH`, `minValue = 50`).
  3. *Kover Subsystem Rule Verification*: Verify bounded rules for `tracker`, `filter`, and `devices`/`sensor` packages pass in `koverVerifyDebug`.
  4. *Negative Mutation Verification*: Artificially elevate bounds (e.g., line 99%) and assert build failure, verifying gate enforcement.
  5. *Documentation Parity*: Confirm `docs/tests.md` and `docs/coding_standards.md` reflect ratcheted figures (`70%` / `50%`).

---

### TST-PRO-090: **Unified CI & Release Quality Gates Contract Verification Suite** [Verified]
- **Verifies**: `REQ-PRO-090`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `.github/workflows/android-release.yml`, `.github/workflows/android-branch-build.yml`
- **Jira**: `ATT-7564`
- **Test Description**:
  1. *Release Workflow Gate Presence & Ordering Contract*: Execute `ReleaseCiAndLintConfigContractTest.testReleaseWorkflow_runsLintDetektKoverAndGovernanceBeforeAssembly` verifying that `android-release.yml` executes `lintDebug`, `detekt`, `koverVerifyDebug`, and `verify_requirement_governance.py` prior to `assembleRelease :app:bundleRelease`.
  2. *Release Workflow Report Artifact Archiving Contract*: Execute `ReleaseCiAndLintConfigContractTest.testReleaseWorkflow_archivesQualityGateReports` verifying that `android-release.yml` uploads artifacts for lint, detekt, and kover reports with `if: always()`.
  3. *Branch Build Governance Step Contract*: Execute `ReleaseCiAndLintConfigContractTest.testBranchBuildWorkflow_runsGovernanceVerification` verifying that `android-branch-build.yml` executes `python3 tools/verify_requirement_governance.py`.
  4. *Governance Script Validation*: Run `python3 tools/verify_requirement_governance.py` asserting exit code 0 and zero governance violations across all shards.

---

### TST-PRO-091: **Independent ASPICE SUP.1 QA Auditing, Representative Sampling & Corrective Action Verification Suite** [Verified]
- **Verifies**: `REQ-PRO-091`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/`, `tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `docs/engineering/qa_audits/`
- **Jira**: `ATT-7558`, `ATT-8152`, `ATT-8153`, `ATT-9500`, `ATT-9517`
- **Evidence**: Verified by `test_tst_pro_091_7_living_doc_shard_resolution`, `test_tst_pro_091_8_issue_description_ingestion`, `test_tst_pro_091_9_account_id_role_separation`, `test_tst_pro_091_10_seeded_random_sampling`, `test_tst_pro_091_11_dedicated_corrective_action_creation_and_deduplication`, `test_tst_pro_091_13_ceremony2_retrospective_qa_tracking_protocol`, `TestAtt9500AuditAndMetricsGuards`, and `TestATT9517QaIndependenceAndTierStrings` in `tools/test_jira_accounts.py`, `TestATT9517QaAuditCliEnforcement` in `tools/test_jira_util.py`, `test_scenario_76_tst_pro_091_12_verifier_rejects_self_referential_corrective_actions` and `test_scenario_85_att_9517_weekly_qa_sample_and_post_cutoff_role_guard` in `tools/test_verify_requirement_governance.py`, and full Python test suite pass.
- **Test Description**:
  1. *QA Auditor Role Independence, Controlled Provenance, Tier-Aware Strings & Detached/Behind-HEAD Guard (`TST-PRO-091.1`, ATT-9500, ATT-9517)*: Test in `test_jira_accounts.py` and `test_jira_util.py` that `qa_audit` executes exclusively under `role="qa"` and rejects `role="coordinator"`, `role="agent1"`, and `role="agent2"`; verify `submit_stage`, `submit_tier_c`, `gate_verdict`, and `final_review_verdict` reject `role="qa"`; verify controlled provenance (`Account Provisioning`, `Account Isolation`, `Model`, `Vendor`, `Independence Status`) accurately distinguishes dedicated `JIRA_QA_*` credentials from provisional fallback credentials without hard-coded independence claims; verify KW48 `E-01` tier-aware strings for `tier-a`, `tier-b`, and `tier-c`; verify `qa_audit` and `cmd_sprint_metrics` support `--repo-root`, fail closed on detached HEAD or behind-target-sprint branches unless `--allow-detached` is set, and derive browse URLs via `get_jira_browse_base_url()` defaulting to `https://atrainingtracker.atlassian.net`.
  2. *Representative Sample Size Dynamic Scaling*: Test in `test_jira_accounts.py` that `qa_audit` samples $\ge 10\%$ when population exceeds 20 tickets (e.g. 25 tickets $\rightarrow \ge 3$ sampled).
  3. *Corrective Action Link Validation in Verifier*: Test in `test_verify_requirement_governance.py` that `verify_qa_audits` rejects `NON-COMPLIANT` reports lacking Jira issue keys in Section 4 and accepts reports with linked corrective actions.
  4. *Auditor Independence Verification in Verifier*: Test in `test_verify_requirement_governance.py` that `verify_qa_audits` rejects reports with `Auditor Role: coordinator`.
  5. *Counterpart Mirror Parity*: Verify parity in Höchstmaß mirror tooling (`test_hoechstmass_tools.py`).
  6. *Governance Script Validation*: Run `python3 tools/verify_requirement_governance.py` verifying exit code 0.
  7. *Living Document Shard Resolution (`TST-PRO-091.7`, tools/test_jira_accounts.py)*: Verify `qa_audit` resolves requirement references across all living requirement shards (`docs/requirements/req_*.md`) and passes compliant tickets.
  8. *Issue Description Ingestion (`TST-PRO-091.8`, tools/test_jira_accounts.py)*: Verify `fetch_all_sprint_issues` requests and parses the `description` field for requirement references.
  9. *AccountId Role Separation (`TST-PRO-091.9`, tools/test_jira_accounts.py)*: Verify `qa_audit` checks comment author `accountId` against `ROLE_ACCOUNT_IDS`, correctly evaluating independent reviews.
  10. *Seeded Random Sampling (`TST-PRO-091.10`, tools/test_jira_accounts.py)*: Verify `qa_audit` uses seeded pseudo-random sampling and records the random seed and sampled keys in the markdown header.
  11. *Dedicated Corrective Action Ticket Creation & Deduplication (`TST-PRO-091.11`, tools/test_jira_accounts.py)*: Verify `qa_audit` creates or links distinct dedicated corrective action tickets in raw Backlog (`add_to_sprint=False`, `rank_top=True`), deduplicated by non-conformance category, ensuring `ca_key != audited_key` in Section 4.
  12. *Self-Reference Rejection in Verifier (`TST-PRO-091.12`, tools/test_verify_requirement_governance.py)*: Verify `verify_qa_audits` rejects reports where corrective action links match the audited ticket key (`ca_key == audited_key`) for active/current sprints while grandfathering legacy historical audits prior to `2026-11-16_02_Spät`.
  13. *Ceremony 2 Retrospective QA Tracking & Multi-Sprint PO Escalation (`TST-PRO-091.13`, .agents/skills/sprint-planner/SKILL.md)*: Verify Ceremony 2 instructions require a dedicated 'QA Findings & Corrective Actions' section in the Retrospective and explicit PO escalation when an unclosed corrective action remains open for > 2 sprints.

### TST-PRO-092: **Process Metrics Credibility, Bug Severity Rubric & Downstream Escape Verification Suite** [Verified]
- **Verifies**: `REQ-PRO-092`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/hoechstmass/`, `tools/test_sprint_metrics.py`, `tools/test_jira_accounts.py`, `tools/hoechstmass/tools/test_sprint_metrics.py`, `docs/project_governance.md`
- **Jira**: `ATT-7559`
- **Test Description**:
  1. *Jira API Issue Field Query & Severity Extraction*: Test that `collect_sprint_metrics_for_id` requests `labels` and `description` and that `parse_sprint_gate_metrics` correctly detects `severity-critical` and `severity-major` labels without defaulting to Minor.
  2. *Atlassian Document Format (ADF) Comment Parsing*: Test that `parse_verdicts_from_comments` and `parse_final_review_agent_verdicts_from_comments` correctly extract text and parse PASS / REVISION / BOUNCE from ADF dict structures without throwing `AttributeError` or `TypeError`.
  3. *Segregation of Unverified Gate Subtasks*: Test that gate subtasks in `Erledigt` status without verdict comments increment `unverified` and do NOT increment `passed_first_time` or inflate FTPR.
  4. *Downstream Defect Escape Accounting*: Test that Stage 6 bounces are incorporated into upstream gate escape metrics, yielding non-zero escape probabilities for gates with downstream defects.
  5. *Plausibility Warning Thresholds*: Test that `parse_sprint_gate_metrics` generates a plausibility warning when FTPR is 100% across $\ge 20$ gate subtasks without rejections.
  6. *Bug Severity Rubric Enforcement*: Test in `test_jira_accounts.py` that `create_issue` enforces valid severities and flags crash/ANR origin bugs when submitted with sub-Major severity without justification.


---

### TST-PRO-093: **Governance Rules Normative Structure and Shard Size Capping Enforcement Test** [Verified]
- **Verifies**: `REQ-PRO-093`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/shard_living_docs.py`, `tools/test_shard_living_docs.py`, `.agents/rules/aspice_governance.md`, `docs/engineering/rule_history_archive.md`
- **Jira**: `ATT-7565`
- **Test Description**:
  1. *Shard Size Verification Test (`tools/test_shard_living_docs.py`)*: Assert `check_shard_sizes()` flags temporary shards exceeding `max_lines` and passes for shards within limits.
  2. *Oversized Shard Splitting Test (`tools/test_shard_living_docs.py`)*: Verify `split_oversized_shard()` partitions an oversized shard into sub-shards with zero ID loss or format corruption.
  3. *Governance Contract Preservation*: Run `test_verify_requirement_governance.py`, `test_agent_emulator.py`, and `AspiceSweAuditContractTest.kt`, asserting all tests pass without regression.
  4. *Living Documentation Parity*: Execute `python3 tools/verify_requirement_governance.py` confirming 100% master table parity and zero dangling references.


---

### TST-PRO-094: **Legacy Requirement Attribute Backfill and Strict Verification Gate Suite** [Verified]
- **Verifies**: `REQ-PRO-094`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/requirements/`
- **Jira**: `ATT-7562`
- **Test Description**:
  1. *Missing Attribute Discovery*: Assert `find_missing_requirement_attributes()` returns 0 defective requirements.
  2. *Strict Verifier Execution*: Run `verify_requirement_attributes(enforce_attributes=True)` and assert pass with message `PASS: 100% of living requirements define valid Priority, Type, and Verification Method attributes.`
  3. *Negative Mutation Verification*: In `tools/test_verify_requirement_governance.py`, assert that any requirement without attributes fails verification.
  4. *Governance Parity Verification*: Execute `python3 tools/verify_requirement_governance.py` and confirm 100% parity with zero warnings.


---

### TST-PRO-095: **Weekly Dual-Vendor Code Review Governance and Automation Verification** [Verified]
- **Verifies**: `REQ-PRO-095`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/test_jira_accounts.py`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/engineering/code_reviews/`
- **Jira**: `ATT-8213`, `ATT-10089`, `ATT-10095`
- **Test Description**:
  1. *Canonical Directory Registration Test (`tools/test_verify_requirement_governance.py`)*: Assert `code_reviews` is recognized in `ALLOWED_ENGINEERING_ENTRIES` and `verify_canonical_engineering_entries()` passes with `docs/engineering/code_reviews/` present.
  2. *Subsystem Coverage Matrix Parsing & 3-Tier Slice Selection Test (`tools/test_jira_accounts.py`, `tools/test_jira_util.py`, [Verified] ATT-8426, ATT-10095)*: Assert `get_next_review_subsystem()` parses `coverage_matrix.md` with extended package mapping (`repositories/`, `cloud/`, `onlinecommunities/`, `segments/`, `climbs/`) and enforces strict 3-tier priority: `UNREVIEWED` first $\to$ oldest `AUDITED_GEMINI_ONLY` by `Last Audited Date` once zero `UNREVIEWED` rows remain $\to$ oldest `AUDITED` by `Last Audited Date` (including date sorting, tie-breaking, and empty/missing date handling).
  3. *Weekly Review Ticket Creation & Deduplication Test (`tools/test_jira_accounts.py`, `tools/test_jira_util.py`, [Verified] ATT-8426, ATT-9567, ATT-10089, ATT-10095)*: Mock Jira API and verify `ensure_weekly_review_ticket()` checks `is_weekly_review_overdue()` first (skipping Jira queries when `< 3` days), creates a ticket with generic "current top model" specification, `PENDING / EXTERNAL HANDOFF REQUIRED` fallback when non-quota unavailable, and `swarm(action="models", all=true)` `0%` $\to$ `Claude Model: SKIPPED (claude_quota_exhausted)` + `Status: AUDITED_GEMINI_ONLY` closure path, `add_to_sprint=False`, and `rank_top=True` under `ATT-232` when overdue, and skips creation when an active review ticket already exists.
  4. *3-Day Cadence & Decoupled Release Gate Test (`tools/test_jira_accounts.py`, [Verified] ATT-8426, ATT-9567, ATT-10089)*: In `test_is_weekly_review_overdue`, verify that `is_weekly_review_overdue()` (default `days_threshold=3`) returns `False` at 2 days even when other subsystems remain `UNREVIEWED` (preventing release gating deadlock) and `True` at 3+ days.
  5. *Governance Documentation, Model Mandate & Claude Non-Simulation Protocol Review (`[Verified] ATT-8426`, `ATT-10095`)*: Verify generic model formulation, strict Claude non-simulation handoff protocol, and `ATT-9546`-aligned `0%` quota-verified `AUDITED_GEMINI_ONLY` closure across `docs/coding_standards.md`, `release_plan.md`, `coverage_matrix.md`, `aspice_governance.md` (`Rule 3.5`), and `template_dual_vendor_code_review.md`.
  6. *Living Documentation Master Parity*: Run `python3 tools/verify_requirement_governance.py` confirming 100% parity across `docs/requirements.md` and `docs/tests.md`.


---

### TST-PRO-096: **ASPICE 4.0 SUP.1 QA Governance, Audit Evidence Store, and Automation Verification** [Verified]
- **Verifies**: `REQ-PRO-096`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/management/qa_plan.md`, `tools/jira_util.py`, `tools/test_jira_accounts.py`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/engineering/aspice_audits/`
- **Jira**: `ATT-8212`, `ATT-9517`, `ATT-10089`, `ATT-10095`
- **Test Description**:
  1. *Canonical Directory Registration Test (`tools/test_verify_requirement_governance.py`)*: Assert `aspice_audits` is recognized in `ALLOWED_ENGINEERING_ENTRIES` and `verify_canonical_engineering_entries()` passes with `docs/engineering/aspice_audits/` present.
  2. *ASPICE Audit Currency & Overdue Check Test (`tools/test_jira_accounts.py`, ATT-9567, ATT-10089)*: Assert `is_weekly_aspice_audit_overdue()` correctly evaluates elapsed days at default `days_threshold=5` (`4` days fresh vs. `5` days overdue) against records in `docs/engineering/aspice_audits/`.
  3. *Weekly ASPICE Audit Ticket Creation & Deduplication Test (`tools/test_jira_accounts.py`, `tools/test_jira_util.py`, ATT-9567, ATT-10095)*: Mock Jira API and verify `ensure_weekly_aspice_audit_ticket()` evaluates overdue first, creates a ticket with `add_to_sprint=False` and `rank_top=True` under `ATT-232` when overdue documenting both strict Claude non-simulation (`PENDING / EXTERNAL HANDOFF REQUIRED`) and quota-verified (`swarm(action="models", all=true)` `0%`) `AUDITED_GEMINI_ONLY` closure (`Claude Model: SKIPPED (claude_quota_exhausted)`), and skips creation when an active ticket already exists.
  4. *SUP.1.BP1–BP7 PAM 4.0 QA Plan Governance & Weekly QA Sample Verifier (`tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, ATT-9517)*: Verify `docs/management/qa_plan.md` & `docs/engineering/aspice_audits/README.md` cite `SUP.1.BP1`–`BP7` without erroneous `GP 2.1.6` QA-independence citations, document `--as qa qa-audit` & Pillar 5 Weekly QA Sample, and verify `verify_qa_audits()` validates `weekly_qa_*.md` provenance (`test_scenario_85`).
  5. *Living Documentation Parity*: Run `python3 tools/verify_requirement_governance.py` confirming 100% parity across `docs/requirements.md` and `docs/tests.md`.


---

### TST-PRO-097: **Capacity-Bound Bin-Packing, V5.0.0 Release Plan, and FixVersion Governance Verification** [Verified]
- **Verifies**: `REQ-PRO-097`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/management/release_plan.md`, `tools/jira_util.py`, `tools/test_jira_accounts.py`, `tools/test_jira_util.py`, `sprint-planner/SKILL.md`, `release-manager/SKILL.md`, `.agents/rules/aspice_governance.md`
- **Jira**: `ATT-8162`, `ATT-10560`, `ATT-10901`
- **Test Description**:
  1. *Multi-Lane Capacity Bin-Packing Test (`tools/test_jira_accounts.py`)*: Assert `select_greedy_bin_pack_tickets()` packs candidate tickets in strict `ORDER BY rank ASC` across disjoint Epics, respects `max_sp_per_lane` / capacity bounds, and preserves excess tickets of saturated Epics for subsequent sprints.
  2. *FixVersion Warning Suppression Test (`tools/test_jira_accounts.py`)*: Assert `show_issue()` does not emit FixVersion missing warnings when tickets are in non-terminal statuses (`Zu erledigen`, `In Bearbeitung`, `In Überprüfung`), but alerts when status is `Erledigt` and `fixVersions` is empty.
  3. *Release Plan Structure, Field Test Path & Pseudo-Sprint Review (`[Verified] ATT-8426`)*: Inspect `docs/management/release_plan.md` confirming full coverage of `V5.0.0` milestone epics, 12h continuous cadence, synchronization with `docs/releases/V5.0.0/sys_verification_record.md` (Section 3), and reference to pseudo-sprint `Bereit für PO Systemtest` (ID 454).
  4. *Governance & Lifecycle Parity Review*: Verify consistency across `.agents/rules/aspice_governance.md` (Rule 8.3 & Rule 85), `sprint-planner/SKILL.md`, and `release-manager/SKILL.md`.
  5. *Living Documentation Parity*: Execute `python3 tools/verify_requirement_governance.py` confirming 100% parity across `docs/requirements.md` and `docs/tests.md`.
  6. *V5.0.0 Release Project Plan, `-- Release VX.Y --` Burn-Up, High-DPI PNG & Weekly Retro Upload (`TST-PRO-097.6`, [Verified] ATT-9524)*: Execute offline unit tests in `tools/test_method_scorecard.py` (`test_v5_release_scope_cutline_burnup_and_png_rendering`), `tools/test_jira_util.py` (`test_sync_weekly_method_scorecard_triggers_v5_burnup_and_replace_attachment`), and `tools/test_verify_requirement_governance.py` (`test_scenario_84_att_9524_v5_roadmap_burnup_png_retro_allowlisted`), verifying cut-line parsing, valid `1600×980` PNG rendering, weekly retro comment + attachment hook, `RETRO_ALLOWLIST_PATTERNS` allowlisting, and `read_file` visual inspection of live `docs/management/v5_0_0_roadmap_burnup.png`.
  7. *Held Human-Assigned & Unresolved-Blocker Lane Occupancy Exclusion (`TST-PRO-097.7`, [Verified] ATT-10560)*: Execute `tools/test_jira_util.py` (`TestAtt10560HeldBlockedLaneOccupancy`) verifying `get_active_sprint_lane_occupancy()` requests `assignee` and `issuelinks`, excludes `human`-assigned and unresolved-`Blocks`-linked non-terminal tickets from `occupied_lanes` while retaining their Parent Epics in `active_epics`, counts resolved (`Erledigt`/`Done`/`Abgebrochen`) and outward-`blocks`/`Relates` links normally, and enables `pack_sprint_from_po_queue(..., max_lanes=3)` to fill free lanes without same-Epic collisions. Tag `@tst("TST-PRO-097.7")`.
  8. *Release-Cut `pack-barrier` Fence & Active-Sprint Lock (`TST-PRO-097.8`, [Verified] ATT-10901)*: Execute `tools/test_jira_util.py` (`TestAtt10901PackBarrierSupport`) verifying all 5 `pack-barrier` cases: (1) higher-ranked eligible tickets in `447` (selected, Epic-colliding, or upstream-blocked) block the barrier and lower-ranked tickets while ineligible items do not; (2) in-flight WIP or `Final Review (Human)` non-ceremony tickets in the target sprint block the barrier and lower-ranked tickets; (3) clean sprint + 0 eligible above barrier pulls strictly only the barrier ticket; (4) active non-terminal barrier in target sprint blocks all lower-ranked pulls; and (5) post-barrier unlock resumes 3-lane JIT pulling. Tag `@tst("TST-PRO-097.8")`.


---

### TST-PRO-098: **Human-Attested Field Evidence Extractor, Release Guarding and Governance Verification Suite** [Verified]
- **Verifies**: `REQ-PRO-098`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/extract_pixel_field_evidence.py`, `tools/generate_release_verification_summary.py`, `tools/test_generate_release_verification_summary.py`, `docs/releases/TEMPLATE.md`, `docs/releases/V5.0.0/sys_verification_record.md`, `.agents/rules/aspice_governance.md`
- **Jira**: `ATT-8141`
- **Test Description**:
  1. *Placeholder Serial & Synthetic Data Rejection Test*: In `tools/test_generate_release_verification_summary.py`, verify that `collect_sys5_summary()` detects placeholder serials (`P8-REF-2024-001`, `P6-REF-2022-044`, `*-REF-*`) and treats them as blocking deviations.
  2. *Human PO Attestation Gating Test*: In `tools/test_generate_release_verification_summary.py`, assert that missing human PO attestation (missing signature, date, or build SHA) reports `BLOCKED` under `generate_release_verification_summary.py`.
  3. *Pixel Telemetry Extractor & Gap Coach Test (`TST-PRO-098.3`, [Verified] ATT-8427)*: In `tools/test_extract_pixel_field_evidence.py`, verify that `tools/extract_pixel_field_evidence.py` parses authentic `WorkoutSummaries` and `ExtremumValues` schema, extracts genuine sensor signals, reports `None` for unmeasured metrics, correctly parses TCX XML files without synthetic values, and outputs prioritized gap recommendations for unexercised sensor combinations.
  4. *V5.0.0 Protocol & Template Schema Audit*: Verify `docs/releases/TEMPLATE.md` and `docs/releases/V5.0.0/sys_verification_record.md` contain the Human PO Attestation block and zero synthetic assertions.
  5. *Agent Governance Rule Verification*: Assert that `.agents/rules/aspice_governance.md` mandates `human-execution` labeling and forbids autonomous agents from fabricating physical test evidence.
  6. *Living Documentation Parity*: Execute `python3 tools/verify_requirement_governance.py` confirming 100% parity across `docs/requirements.md` and `docs/tests.md`.


---

### TST-PRO-099: **Test Result-Driven Verification Status & Evidence Gating Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-099`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/test_verify_requirement_governance.py`, `tools/test_jira_accounts.py`, `.agents/skills/stage5-verification/SKILL.md`
- **Jira**: `ATT-8143`
- **Test Description**:
  1. *JUnit XML Result Ingestion & TST Mapping Test (`tools/test_verify_requirement_governance.py`)*: Assert parser extracts testcases from JUnit XML files (`TEST-*.xml`), maps method names and code tags to `TST-XXX` IDs, and aggregates pass/fail/error counts.
  2. *Failing Test Result Evidence Gate Test (`tools/test_verify_requirement_governance.py`)*: Assert `verify_verified_test_evidence()` rejects `[Verified]` status with exit code 1 when a mapped test has `<failure>` or `<error>` in JUnit XML.
  3. *Unbacked TST Rejection & Ratchet Baseline Test (`tools/test_verify_requirement_governance.py`)*: Assert net-new `[Verified]` TST without passing test evidence fails, while legacy baseline items within `LEGACY_UNBACKED_VERIFIED_TSTS` pass with warning.
  4. *Stage 5 Evidence-Gated Promotion Test (`tools/test_jira_accounts.py`)*: Assert `auto_verify_living_docs_on_stage5()` checks test results before flipping status, promoting only items with passing evidence and keeping unbacked/failing items as `[Implemented]`.
  5. *Clean Worktree Default Verification Safety Test*: Assert default `verify_requirement_governance.py` passes cleanly in fresh worktree without requiring pre-existing build artifacts.
  6. *Living Documentation Parity*: Execute `python3 tools/verify_requirement_governance.py` confirming 100% parity across `docs/requirements.md` and `docs/tests.md`.

---

### TST-PRO-100: **Versioned Test and Coverage Evidence Contract & Gating Suite** [Verified]
- **Requirement(s)**: `REQ-PRO-100`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/generate_test_evidence.py`, `tools/test_generate_test_evidence.py`, `tools/jira_util.py`, `tools/test_jira_accounts.py`, `tools/hoechstmass/tools/generate_test_evidence.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/HoechstmassToolingContractTest.kt`, `docs/management/cm_plan.md`, `.agents/rules/aspice_governance.md`
- **Jira**: `ATT-8144`, `ATT-8875`
- **Test Description**:
  1. *Test Evidence Generator, Cross-Tool Import Isolation & Mirror Parity Suite (`TST-PRO-100.1` [Verified (ATT-8875)], tools/test_generate_test_evidence.py, tools/test_jira_accounts.py & tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
  • Assert parser extracts JUnit XML test results and calculates total, passed, failed, error, and skipped counts.
  • Assert parser correlates test cases to `TST-XXX` IDs and produces structured pass/fail mapping.
  • Assert parser parses Kover XML report and extracts global and per-package line and branch coverage percentages.
  • Assert generator produces valid, readable `docs/engineering/test_evidence/<target>.md` and `.json` files.
  • Assert `tools/jira_util.py export_test_evidence()` resolves sibling `tools/generate_test_evidence.py` even when `sys.modules["generate_test_evidence"]` is pre-populated by `tools/hoechstmass/tools/generate_test_evidence.py` (or a function lacking `skip_kover`), without raising `TypeError`.
  • Assert `tools/hoechstmass/tools/jira_util.py export_test_evidence(..., skip_kover=True)` and `tools/hoechstmass/tools/generate_test_evidence.py` support `skip_kover` / `--no-kover` cleanly and pass `HoechstmassToolingContractTest`.
  2. *Governance Gating & Directory Structure Test (`TST-PRO-100.2`, tools/test_verify_requirement_governance.py)*:
  • Assert `verify_engineering_directory_structure()` allows `docs/engineering/test_evidence/` and rejects `docs/engineering/test_results` symlink.
  • Assert `verify_requirement_governance.py --check-test-evidence` validates presence, format, and non-empty status of sprint and release evidence files.
  3. *Release CI Contract & CM Plan Verification (`TST-PRO-100.3`, ReleaseCiAndLintConfigContractTest.kt)*:
  • Assert `ReleaseCiAndLintConfigContractTest.kt` verifies retirement of `docs/engineering/test_results` symlink and presence of `docs/engineering/test_evidence/`.
  • Assert `docs/management/cm_plan.md` registers `docs/engineering/test_evidence/` under controlled Configuration Items.
  4. *Living Documentation Parity*:
  • Execute `python3 tools/verify_requirement_governance.py` confirming 100% parity across `docs/requirements.md` and `docs/tests.md`.

---

### TST-PRO-101: **Unbacked Status Triage, Test-Tag Reconciliation & Ratchet Reduction Suite (ATT-8145)** [Verified]
- **Requirement(s)**: `REQ-PRO-101`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/HoechstmassToolingContractTest.kt`, `docs/engineering/test_evidence/ATT-8145_unbacked_triage.csv`
- **Jira**: `ATT-8145`
- **Test Description**:
  1. *Deterministic Unbacked Triage & CSV Ledger Test (`TST-PRO-101.1`, tools/test_verify_requirement_governance.py)*:
  • Verify `--triage-unbacked` classifies unbacked `[Verified]` TSTs across all shards into `unit-test-backed`, `UI/manual-only`, `obsolete/duplicate`, and `missing test code`, flags stale already-backed `LEGACY_UNBACKED_VERIFIED_TSTS` entries, and writes `docs/engineering/test_evidence/ATT-8145_unbacked_triage.csv` cleanly under `ALLOWED_ENGINEERING_ENTRIES`.
  2. *Test-Tag Reconciliation & Evidence Verification Test (`TST-PRO-101.2`, tools/test_verify_requirement_governance.py & targeted Gradle unit tests)*:
  • Verify `extract_test_code_tags()` detects newly added `TST-*` tags across `*Test.kt`, `*Test.java`, and `tools/test_*.py` suites for `unit-test-backed` specs, and targeted Gradle / Python unit tests pass.
  3. *Truthful Downgrade, Orphan & Heading Suffix Compliance Test (`TST-PRO-101.3`, AspiceSweAuditContractTest.kt & verify_requirement_governance.py)*:
  • Verify downgraded `UI/manual-only` (incl. `TST-MIG-006`), `obsolete/duplicate`, `missing test code`, `14` `[Verified]` orphans, and unbacked REQs use standard `[Verified|Implemented|Planned|Open]` suffixes (`testLivingDocShards_allHeadingsStandardized`), and `--sync-indexes` maintains 100% master table parity (`testMasterTableParity_matchesDomainShards`).
  4. *Ratchet Reduction & Scenario 60/61 Fixture Test (`TST-PRO-101.4`, tools/test_verify_requirement_governance.py)*:
  • Verify `LEGACY_UNBACKED_VERIFIED_TSTS` ratchet reduction passes `--check-verified-evidence` with exit code `0`, and `test_scenario_60` / `test_scenario_61` validate ratchet enforcement and clean-worktree safety using parameterized `baseline_allowlist` / reconciled fixtures.
  5. *Höchstmaß Mirror Parity Contract Test (`TST-PRO-101.5`, HoechstmassToolingContractTest.kt & tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
  • Verify `HoechstmassToolingContractTest` and `python3 -m unittest discover` in `tools/hoechstmass/tools/` pass with zero hardcoded `ATT` project/user IDs.

---

### TST-PRO-102: **Boundary-Safe SYSREQ Traceability & Bidirectional Coverage Verification Suite (ATT-8146)** [Verified]
- **Requirement(s)**: `REQ-PRO-102`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-8146`
- **Test Description**:
  1. *SYSREQ Boundary False-Positive Rejection Test (`TST-PRO-102.1`, tools/test_verify_requirement_governance.py)*:
  • Verify a document containing only `SYSREQ-DEX-001` or `SYSREQ-TRK-001` does NOT extract `REQ-DEX-001` / `REQ-TRK-001` into `sys_to_swe` or `_collect_test_file_index()`, while valid standalone `REQ-*` references still match cleanly.
  2. *Derived Prefix Exclusion Test (`TST-PRO-102.2`, tools/test_verify_requirement_governance.py)*:
  • Verify `REQ-PRO-*` (and other `SWE_DERIVED_PREFIXES`) mentioning `SYSREQ-*` are excluded from `sys_to_swe` and `swe_refinement_total_count`.
  3. *Bidirectional Coverage & Live CLI Invariant Verification Test (`TST-PRO-102.3`, [Verified] ATT-8437, tools/test_verify_requirement_governance.py)*:
  • Verify `report` exposes accurate `swe_refinement_total_count`, `swe_refinement_covered_count`, `swe_refinement_coverage_pct`, and `swe_to_sys_map`; verify live `--verify-sys-trace --report-sys-coverage` prints `12/12` (`100.0%`) forward and reverse `System-Refinement` coverage with exit code `0`, and `test_scenario_68` asserts structural invariants: exact forward parity `covered_count == sysreq_count == 12`, lower-bound floors `swe_refinement_total_count >= 362`, `swe_refinement_covered_count >= 346`, `swe_refinement_coverage_pct >= 95.0`, and zero `REQ-DEX-*` / `REQ-PRO-*` pollution.

---

### TST-PRO-103: **Complete Bidirectional SYS-to-SWE Traceability & System-Refinement Classification Suite (ATT-8147)** [Verified]
- **Requirement(s)**: `REQ-PRO-103`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemLiveTrackingRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemDataExchangeRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemRequirementsSpecificationContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemVerificationProtocolContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`
- **Jira**: `ATT-8147`
- **Test Description**:
  1. *System Requirement(s) Attribute & Derived (SW-only) Parser Test (`TST-PRO-103.1`, tools/test_verify_requirement_governance.py)*:
  • Verify `verify_system_software_traceability()` parses `- **System Requirement(s)**:` for both `SYSREQ-*` links and `Derived (SW-only)` rationales, classifies `RAD`/`CLM` prefixes cleanly, and rejects unclassified `SYSTEM_REFINED_PREFIXES` REQs under `--check-reverse-sys-trace` / `fail_on_unclassified_swe=True`.
  2. *Live Repository 100% Bidirectional Classification & Invariant Test (`TST-PRO-103.2`, [Verified] ATT-8437, tools/test_verify_requirement_governance.py)*:
  • Verify `--check-reverse-sys-trace` and `--verify-sys-trace --report-sys-coverage` pass on the live repository with `12/12` (`100.0%`) forward coverage, and `test_scenario_70` asserts structural invariants: `reverse_classified_count == swe_refinement_total_count`, `swe_refinement_covered_count + swe_derived_sw_only_count == swe_refinement_total_count`, `unclassified_swe_refinement_reqs == []`, `swe_refinement_total_count >= 362`, and `reverse_classified_pct == 100.0`.
  3. *System Contract & Fixture Compatibility Test (`TST-PRO-103.3`, System*ContractTest.kt & tools/test_verify_requirement_governance.py)*:
  • Verify `SystemLiveTrackingRequirementsContractTest`, `SystemDataExchangeRequirementsContractTest`, `SystemRequirementsSpecificationContractTest`, `SystemVerificationProtocolContractTest`, `AspiceSweAuditContractTest`, and synthetic fixtures (`test_scenario_40..43`, `test_scenario_66..68`) all pass with exit code `0`.

---

### TST-PRO-104: **Code-to-Doc Orphan Guard, Shard Header Count Sync & REQ Description Governance Suite (ATT-8148)** [Verified]
- **Requirement(s)**: `REQ-PRO-104`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-8148`
- **Test Description**:
  1. *Code-to-Shard Orphan Detection & Typo Resolution Test (`TST-PRO-104.1`, tools/test_verify_requirement_governance.py)*:
  • Verify `verify_code_traceability_orphans()` scans `app/src/main`, `app/src/test`, `app/src/androidTest`, and `tools/`, flags undeclared `REQ-*` and `TST-*` tokens, passes cleanly with 0 orphans on the live repo after restoring missing specs and fixing `REQ-UI-314` and `REQ-MIG-053` typos, and validates synthetic orphan injection failure.
  2. *Living Doc Shard Header Synchronization & Audit Test (`TST-PRO-104.2`, tools/test_verify_requirement_governance.py)*:
  • Verify `recalculate_master_index_tables()` parses and writes exact header counts across all 18 shards in `docs/requirements/` and `docs/tests/`, and verify governance check rejects any shard with divergent `**Total Requirements**` or `**Total Tests**` headers.
  3. *Description Field Ratchet & Field Coverage Reporting Test (`TST-PRO-104.3`, tools/test_verify_requirement_governance.py)*:
  • Verify `--check-req-description` enforces `- **Description**:` on non-baselined requirements (including `REQ-PRO-104`), rejects new REQs lacking description, and verify `--report-req-field-coverage` outputs accurate percentages for Description, Acceptance Criteria, and Allocation fields.
  4. *Restored Requirement Governance & Evidence Cross-Check Test (`TST-PRO-104.4`, tools/test_verify_requirement_governance.py)*:
  • Verify all restored requirements in `SYSTEM_REFINED_PREFIXES` define valid `- **System Requirement(s)**:`, no restored test is marked `[Verified]` without test code evidence, and `--check-verified-evidence` and `--check-reverse-sys-trace` exit `0`.

---

### TST-PRO-105: **Explicit PO Approval & Changelog Provenance for Agent-Originated Change Requests Suite (ATT-8166)** [Verified]
- **Requirement(s)**: `REQ-PRO-105`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/test_jira_accounts.py`
- **Jira**: `ATT-8166`
- **Test Description**:
  1. *Agent Backlog Placement & Direct Sprint Block Test (`TST-PRO-105.1`, tools/test_jira_accounts.py)*:
  • Verify `create_issue` creates issues in raw Backlog without sprint assignment and rejects `--add-to-sprint` when invoked under agent roles (`agent1`, `agent2`, `coordinator`).
  2. *Backlog-to-PO-Queue Two-Way Guard Test (`TST-PRO-105.2`, tools/test_jira_accounts.py)*:
  • Verify moving issues from raw Backlog into `Vom PO Freigegeben` (ID 447) or an active sprint is hard-rejected for all agent roles, while Coordinator `pack-sprint` (`447 -> active_sprint`) and `return-unstarted` (`active_sprint -> 447`) continue to function.
  3. *PO Changelog Provenance & QA Audit Dimension 6 Test (`TST-PRO-105.3`, tools/test_jira_accounts.py)*:
  • Verify `verify_po_approval_changelog()` parses Jira changelog history, passes issues moved to ID 447 or created by human PO `accountId`, rejects unapproved agent-originated issues, and asserts `qa_audit()` integrates Dimension 6 (`po_approval_pass`) while exempting ceremony tickets.
  4. *Historical Exception Disposition & Living Doc Parity Test (`TST-PRO-105.4`, Jira / tools/test_jira_accounts.py)*:
  • Verify `ATT-7902` disposition record confirms tests-only PO authorization, and verify all living doc shards pass governance checks with Description field ratchet compliance.

---

### TST-PRO-106: **Atomic REQ and TST ID Reservation Across Parallel Sprint Lanes Suite (ATT-8149)** [Verified]
- **Requirement(s)**: `REQ-PRO-106`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/test_jira_accounts.py`
- **Jira**: `ATT-8149`
- **Test Description**:
  1. *Atomic Cross-Worktree ID Reservation Test (`TST-PRO-106.1`, tools/test_jira_accounts.py)*:
  • Verify `reserve_id()` locks `/tmp/att_id_reservation.lock`, persists reservations to `$(git rev-parse --git-common-dir)/att_id_reservations.json`, guarantees cross-worktree visibility across simulated parallel worktrees, and prevents duplicate allocations under concurrent threads/processes.
  2. *Monotonic Next-ID Calculation with Active Reservation Awareness Test (`TST-PRO-106.2`, tools/test_jira_accounts.py)*:
  • Verify next ID selection considers both living documentation files and active ledger reservations, correctly producing `max(committed, reserved) + 1` for single and multi-count allocations.
  3. *Gate 2 Reservation Provenance Verification Test (`TST-PRO-106.3`, tools/test_jira_accounts.py)*:
  • Verify `gate-verdict` on Stage 2 subtasks passes when all new REQ/TST IDs match the parent ticket reservation and rejects with a governance error when an unreserved ID is detected.
  4. *Reservation Hygiene, Expiration & Code Orphan Parity Test (`TST-PRO-106.4`, tools/test_jira_accounts.py)*:
  • Verify reservation release on ticket lifecycle completion, ledger cleanup, and verify `verify_requirement_governance.py --check-code-orphans` reports zero false positives.

---

### TST-PRO-107: **Separated Gate Review Authorship, Evidence Checklists & Zero-Revision Alerts Suite (ATT-8150)** [Verified]
- **Requirement(s)**: `REQ-PRO-107`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/sprint_metrics.py`, `tools/test_jira_accounts.py`
- **Jira**: `ATT-8150`
- **Test Description**:
  1. *Separated Authorship Enforcement Test (`TST-PRO-107.1`, tools/test_jira_accounts.py)*:
  • Verify `submit_stage` detects if the caller actor matches the Gate N reviewer on the same parent ticket, rejects self-review handoffs with an error, and permits valid alternating author submissions.
  2. *Evidence-Backed Gate 1–5 Checklist Validation Test (`TST-PRO-107.2`, tools/test_jira_accounts.py)*:
  • Verify `gate_verdict` accepts verdicts with structured checklists and verifiable evidence anchors (`file:line`, commit SHA, test execution hashes), rejects unstructured or anchorless text, and flags rapid reviews.
  3. *Multi-Sprint 100% FTPR Rubber-Stamping Alert Test (`TST-PRO-107.3`, tools/test_jira_accounts.py)*:
  • Verify `sprint_metrics` inspects historical sprint metrics, triggers a Rubber-Stamping Warning when consecutive sprints exhibit 100.0% FTPR, and verifies integration into retro comments.
  4. *Rule & Living Documentation Parity Test (`TST-PRO-107.4`, tools/test_jira_accounts.py)*:
  • Verify updated rules in `aspice_governance.md` and `jira-workflow/SKILL.md` conform to separated pair reviews and all living doc shards pass governance checks with zero code orphans.

---

### TST-PRO-108: **Technical Role Separation for Agent Credentials & Git Commit Identity Suite (ATT-8151, ATT-8876)** [Verified]
- **Requirement(s)**: `REQ-PRO-108`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/parallel_sprint_lock.py`, `tools/hoechstmass/tools/parallel_sprint_lock.py`, `tools/test_jira_accounts.py`, `tools/test_flock_serialization.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`
- **Jira**: `ATT-8151`, `ATT-8876`
- **Test Description**:
  1. *Subagent Identity & Role Binding Enforcement Test (`TST-PRO-108.1`, tools/test_jira_accounts.py)*:
  • Verify that when `JIRA_ACTOR` is set in the environment (e.g. `agent1`), passing a mismatched `--as` flag (e.g. `--as agent2`) raises a SystemExit role mismatch error. Verify that matching `--as agent1` succeeds, and verify that when `JIRA_ACTOR` is unset, `--as coordinator` and manual role invocations continue to succeed without rejection.
  2. *Dedicated QA Role Credential Mapping & Account Independence Test (`TST-PRO-108.2`, tools/test_jira_accounts.py)*:
  • Verify that `resolve_account("qa")` resolves `JIRA_QA_USER` and `JIRA_QA_TOKEN`, verify that `get_config(role="qa")` isolates QA credentials, and verify validation rejects configurations where `agent2` and `qa` share identical account IDs.
  3. *Producing Agent Identity, Reviewer Git Commit Trailers & Cross-Directory Isolation Test (`TST-PRO-108.3`, tools/test_jira_accounts.py, tools/test_flock_serialization.py & tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
  • Verify that both `tools/parallel_sprint_lock.py` and `tools/hoechstmass/tools/parallel_sprint_lock.py` (`format_commit_with_trailers`, `validate_commit_trailers`, `_merge_ticket_impl`) format and validate standard git trailers (`Agent-Role:`, `Agent-Model:`, `Reviewed-by:`) using project-agnostic defaults preserving `HoechstmassToolingContractTest`.
  • Verify via explicit `sys.modules["parallel_sprint_lock"]` poisoning / `sys.path` shadowing tests that `test_tst_pro_108_3_git_commit_trailers_formatting` and `tools/test_flock_serialization.py` deterministically resolve sibling `tools/parallel_sprint_lock.py` without raising `AttributeError`.
  4. *Single-OS User Residual Risk Review Test (`TST-PRO-108.4`, docs/management/risk_register.md)*:
  • Verify that `docs/management/risk_register.md` contains an approved entry documenting the residual risk and defense-in-depth controls for co-located subagent execution under a single OS account.

---

### TST-PRO-109: **Stage Transition Precondition Enforcement, Impl-Plan Gate Validation & Bypass Prevention Suite (ATT-8154)** [Verified]
- **Requirement(s)**: `REQ-PRO-109`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/test_jira_accounts.py`
- **Jira**: `ATT-8154`
- **Test Description**:
  1. *Predecessor Stage Precondition Enforcement in `submit-stage` Test (`TST-PRO-109.1`, tools/test_jira_accounts.py)*:
  • Verify that calling `submit_stage` with stage 4 on a parent ticket in `Analysis` raises SystemExit with non-zero exit code. Verify that Stage 1 allows transition from `zu erledigen` to `analysis`, and Stages 2..5 succeed when the parent is in the expected stage.
  2. *Stage 6 Gate 5 Prerequisite Enforcement in `final-review-verdict` Test (`TST-PRO-109.2`, tools/test_jira_accounts.py)*:
  • Verify that `final_review_verdict` raises SystemExit with non-zero exit code when called on a parent ticket whose status is not `Final Review (Agent)`. Verify that `--bounce-target` healing flow back to `Implementation` or `Analysis` continues to succeed.
  3. *Strict Subtask & Impl-Plan Summary Validation in `check-gate` Test (`TST-PRO-109.3`, tools/test_jira_accounts.py)*:
  • Verify that `check_gate` raises SystemExit with exit code 1 when passed a non-subtask issue key or a subtask with summary `[Analysis]` even if its status is `Erledigt`. Verify that it passes (exit code 0) only when the issue is a sub-task, its summary matches `[Impl-Plan]`, and its status is `Erledigt`.
  4. *Structured Pros/Cons & Recommendation Validation Test (`TST-PRO-109.4`, tools/test_jira_accounts.py)*:
  • Verify that `final_review_verdict` rejects plain keyword-stuffed unstructured text on `PASS`, and successfully accepts structured reports matching `stage6-final-review/SKILL.md` sections with bullets or structured options tables.
  5. *Sanctioned Coordinator Workflow Invariants Test (`TST-PRO-109.5`, tools/test_jira_accounts.py)*:
  • Verify that Coordinator operations (`pack_sprint`, `return_unstarted`, `carryover_wip`, `archive_po_acceptance`, `defer_to_systemtest_queue`), `ATT-8153` QA non-conformance ticket generation, and `ATT-8426` decoupled 7-day review currency checks remain 100% functional.

---

### TST-PRO-110: **Integration Verification Test Strategy & Evidence Integrity Suite (ATT-8155)** [Verified]
- **Requirement(s)**: `REQ-PRO-110`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `tools/generate_test_evidence.py`
- **Jira**: `ATT-8155`
- **Test Description**:
  1. *Architecture Integration Sequence Parity Test (`TST-PRO-110.1`, build/AspiceSweAuditContractTest.kt)*:
  • Verify that `AspiceSweAuditContractTest` asserts 100% bidirectional traceability between `INT-SWE-01..04`, `IF-SWE-01..04`, and executable integration test classes.
  2. *Robolectric Level 1 Execution & Fast Feedback Test (`TST-PRO-110.2`, integration/*.kt)*:
  • Verify that all four integration test suites execute under `./gradlew testDebugUnitTest` within fast turnaround bounds (<= 30s) without requiring emulator or physical hardware.
  3. *Machine-Readable Test Evidence & JUnit XML Archival Test (`TST-PRO-110.3`, tools/generate_test_evidence.py)*:
  • Verify that `tools/generate_test_evidence.py` and `tools/jira_util.py export-test-evidence` parse JUnit XML results for `INT-SWE-01..04` and archive versioned evidence under `docs/engineering/test_evidence/`.
  4. *Living Documentation & Shard Parity Test (`TST-PRO-110.4`, tools/verify_requirement_governance.py)*:
  • Verify that all living documentation shards pass governance checks with zero dangling references and zero code orphans.

---

### TST-PRO-111: **INT-SWE-05..08 Integration Verification & Strategy Parity Suite (ATT-8156)** [Verified]
- **Requirement(s)**: `REQ-PRO-111`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `docs/architecture/integration_strategy.md`
- **Jira**: `ATT-8156`
- **Test Description**:
  1. *Integration Test Suite & Spec Lock (`TST-PRO-111.1`, build/AspiceSweAuditContractTest.kt)*:
  • Verify `DomainCalculatorsIntegrationTest.kt`, `PersistenceSqliteIntegrationTest.kt`, `FileExportersIntegrationTest.kt`, and `CloudHealthConnectIntegrationTest.kt` exist on disk, use `RobolectricTestRunner` (`sdk = [34]`), and cite `TST-INT-013..016`.
  2. *Integration Strategy Factual Sync (`TST-PRO-111.2`, docs/architecture/integration_strategy.md)*:
  • Verify `integration_strategy.md` reflects authentic `sprint_455.md` / `ATT-8500` metrics (`6,540` tests, `1,119` suites, `29m 21s` Tier-2 / `2,635.73s` sum), Level 1 `INT-SWE-01..08` scope, and `emulator-5554` policy.
  3. *Machine-Readable Evidence & Governance (`TST-PRO-111.3`, tools/verify_requirement_governance.py)*:
  • Verify JUnit XML captures `TST-INT-013..016` and `TST-PRO-111`, and living documentation shards pass governance checks with zero dangling references or code orphans.

---

### TST-PRO-112: **Simulator Self-Test Scoping & Release Gate Honesty Test Suite (ATT-8157)** [Verified]
- **Requirement(s)**: `REQ-PRO-112`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemIntegrationTestContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseManagerSystemEvidenceContractTest.kt`, `tools/test_generate_release_verification_summary.py`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-8157`
- **Test Description**:
  1. *Simulator Self-Test Rename & Purity Test (`TST-PRO-112.1`, tools/test_simulator_self_tests.py & SystemIntegrationTestContractTest.kt)*:
  • Verify `tools/run_simulator_self_tests.py` (`SimulatorSelfTestRunner`) tests `ble_hr_simulator.py`, `ble_power_simulator.py`, and `ble_radar_simulator.py` without fake Android/constant-arithmetic claims, `--output` JSON export succeeds, legacy `run_system_integration_tests.py` is removed, and `SystemIntegrationTestContractTest.kt` passes.
  2. *Non-Blocking Release Gate Removal Test (`TST-PRO-112.2`, tools/test_generate_release_verification_summary.py & ReleaseManagerSystemEvidenceContractTest.kt)*:
  • Verify `collect_sys4_summary()` in `tools/generate_release_verification_summary.py` raises zero deviations when `system_integration_results.json` is absent, does not falsely emit `[ PASS ]` SYS.4 app integration status, and `ReleaseManagerSystemEvidenceContractTest.kt` asserts `SKILL.md` / `docs/releases/` / `docs/architecture.md` gate strictly on unit/`INT-SWE-01..08`, `SYS.5`, and `verification_summary.md`.
  3. *Honest Documentation & V5.0.0 Reclassification Audit (`TST-PRO-112.3`, tools/verify_requirement_governance.py)*:
  • Verify `docs/architecture.md` (§6.2, §6.4), `docs/system/sys_integration_tests.md`, `docs/releases/V5.0.0/` (`verification_summary.md`, `system_integration_results.json`), and living docs explicitly state simulator-only scope, `INT-SWE-01..08` + `AppSmokeAndroidTest.kt` + manual `SYS.5` boundaries, and pass `verify_requirement_governance.py` with exit 0.

---

### TST-PRO-113: **Measured NFR Verification, Manual Protocol & Evidence Ingestion Suite (ATT-8158)** [Verified]
- **Requirement(s)**: `REQ-PRO-113`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/NonFunctionalRequirementsContractTest.kt`, `docs/engineering/test_evidence/nfr_manual_protocol_template.md`, `tools/generate_test_evidence.py`, `tools/test_generate_test_evidence.py`, `tools/verify_requirement_governance.py`
- **Jira**: `ATT-8158`
- **Test Description**:
  1. *Measured JVM/Robolectric NFR Benchmark Execution (`TST-PRO-113.1`, MeasuredNfrBenchmarkTest.kt)*:
  • Verify that the 11 measurable NFR benchmarks (`TST-NFR-001, 002, 003, 005, 007, 008, 009, 010, 011, 013, 014`) run warmup + measured passes, assert documented budgets, and emit structured JSON metrics to `app/build/reports/nfr/nfr_measurements.json`.
  2. *Manual Protocol Classification & Anti-False-Green Guard (`TST-PRO-113.2`, NonFunctionalRequirementsContractTest.kt)*:
  • Verify that `NonFunctionalRequirementsContractTest.kt` checks authentic benchmark/evidence artifacts and enforces `On-Device Manual` + non-`[Verified]` status for unattested hardware NFRs (`004, 006, 012, 015, 016, 017, 018`) instead of raw doc-string presence.
  3. *Test Evidence Ingestion & Governance Parity (`TST-PRO-113.3`, tools/test_generate_test_evidence.py & verify_requirement_governance.py)*:
  • Verify that `tools/generate_test_evidence.py` ingests `app/build/reports/nfr/nfr_measurements.json` and manual protocol status into `docs/engineering/test_evidence/<target>.{md,json}`, and `verify_requirement_governance.py` passes with exit 0.

---

### TST-PRO-114: **Living Detailed Design & Code-Parity Verification Suite (ATT-8159)** [Verified]
- **Requirement(s)**: `REQ-PRO-114`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/DetailedDesignParityContractTest.kt`, `docs/architecture/detailed_design/tracker_service.md`, `docs/architecture/detailed_design/banal_service.md`, `docs/architecture/detailed_design/my_btle_device.md`, `docs/architecture.md`, `.agents/skills/stage3-impl-plan/SKILL.md`
- **Jira**: `ATT-8159`
- **Test Description**:
  1. *Detailed Design Structural & Mermaid Completeness Test (`TST-PRO-114.1`, DetailedDesignParityContractTest.kt)*:
  • Verify that `docs/architecture/detailed_design/tracker_service.md`, `banal_service.md`, and `my_btle_device.md` exist, each declare `stateDiagram-v2`, event/guard/transition tables, interface/threading/error-handling sections, and reference authentic `ATT-7902` characterisation and unit test classes.
  2. *Code-Parity Symbol & State Existence Verification (`TST-PRO-114.2`, DetailedDesignParityContractTest.kt)*:
  • Verify that every documented enum/state constant (`TrackingMode`, `AutoPauseState`, `TrackerService.StartType`, `MyBTLEDevice.State`), key lifecycle/concurrency field & method symbol, and cited test class resolves verbatim against `app/src/main/` and `app/src/test/` with zero drift.
  3. *SWE.2 Cross-Reference, Stage 3 Governance & Living Doc Parity (`TST-PRO-114.3`, DetailedDesignParityContractTest.kt & verify_requirement_governance.py)*:
  • Verify `docs/architecture.md` cross-references `docs/architecture/detailed_design/`, `.agents/skills/stage3-impl-plan/SKILL.md` mandates living detailed-design updates for the 3 core units in Stage 3 plans/reviews, and `verify_requirement_governance.py` exits `0`.

---

### TST-PRO-115: **Architecture & Interface Drift Remediation and JVM-Reflection Signature Contract Suite (ATT-8160)** [Verified]
- **Requirement(s)**: `REQ-PRO-115`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/InterfaceSignatureDriftContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `docs/architecture.md`, `docs/architecture/interfaces.md`
- **Jira**: `ATT-8160`
- **Test Description**:
  1. *JVM-Reflection Interface Signature Drift Verification (`TST-PRO-115.1`, InterfaceSignatureDriftContractTest.kt)*:
  • Parse operation/method signatures in `docs/architecture/interfaces.md` (`IF-SWE-01`..`IF-SWE-08`) and resolve provider classes via `Class.forName` without reading `app/src/main/` source files (`REQ-PRO-049`).
  • Verify via `declaredMethods` that every documented method/property exists with matching parameter count (arity), parameter types, return type, and nullability (`@Nullable`/`@NotNull` or Kotlin nullable signature parity), including `evaluateTick` (7 params), `calculateNormalizedPower` (nullable `Double?` return and `List<Double?>`), `PowerHrDynamicsCalculator.calculate` (5 params), `suggestCluster` (11 params), `detectClimbs` (6 params), `recordLiveSample` (8 params returning `Boolean`), `updateExtremaValue` (5/6 params), `syncWorkout` (3 params), `importRecentHrv` (4 params), and `BANALServiceComm` generic/raw return types.
  2. *Symbol Anchor, Allocation Prefix & ASPICE 4.0 BP Conformance (`TST-PRO-115.2`, ArchitectureConformanceContractTest.kt & AspiceSweAuditContractTest.kt)*:
  • Verify `docs/architecture.md` §4.9 references `TrackerService#acquireWakeLock` / `releaseWakeLock` (zero brittle `:line` citations), `ArchitectureConformanceContractTest.testArchitectureDoc_definesResourceAndTimingBudgets` enforces symbol anchors alongside `PARTIAL_WAKE_LOCK`, `mScheduler`, `mDbExecutor`, and `REQ-NFR-003`..`014`, Section 2 includes `SPT`, `HRV`, `RAD`, `WKO`, `CLM`, and SWE.2 BP headings align to ASPICE 4.0 (`BP1`–`BP5`).
  3. *Source-Reading Audit & Governance Parity (`TST-PRO-115.3`, SourceTextReadingAuditContractTest.kt & verify_requirement_governance.py)*:
  • Verify `SourceTextReadingAuditContractTest` remains 100% green (new test makes zero `src/main` file reads) and `verify_requirement_governance.py` exits `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-116: **Retrospective Architecture Decision Records (ADR-002..ADR-007) & Reflection Contract Suite (ATT-8161)** [Verified]
- **Requirement(s)**: `REQ-PRO-116`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/AdrCompletenessContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/architecture/JavaCoreMigrationStrategyContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `docs/architecture.md`, `docs/architecture/adr_002_foreground_tracking_service.md`, `docs/architecture/adr_003_banal_sensor_bus.md`, `docs/architecture/adr_004_sqlite_managers_vs_room.md`, `docs/architecture/adr_005_hybrid_preferences_datastore.md`, `docs/architecture/adr_006_incremental_compose_navigation.md`, `docs/architecture/adr_007_ble_ant_sensor_abstraction.md`
- **Jira**: `ATT-8161`
- **Test Description**:
  1. *ADR Structural, Alternatives & Honest PO Sign-Off Verification (`TST-PRO-116.1`, AdrCompletenessContractTest.kt)*:
  • Verify `docs/architecture/adr_002..007_*.md` all exist and contain `ADR-001` sections (`Context & Problem Statement`, `Decision Drivers & Evaluated Alternatives`, `Decision Outcome`, `Architectural Consequences & Trade-offs`), `>= 2` evaluated alternatives (`Rejected`/`Selected`), honest `Pending PO Sign-Off` status/decider fields, and zero phantom class tokens (`TrackPointsDatabaseManager`, `ANTDevice`, `BTLEDevice`).
  2. *JVM-Reflection Production Class Grounding & Index Parity (`TST-PRO-116.2`, AdrCompletenessContractTest.kt & AspiceSweAuditContractTest.kt)*:
  • Verify via `Class.forName` (zero `app/src/main/` file reading per `REQ-PRO-049`) that core classes cited in `ADR-002`..`ADR-007` (`TrackerService`, `BANALService`, `BANALServiceRepository`, `WorkoutSamplesDatabaseManager`, `WorkoutSummariesDatabaseManager`, `WorkoutRepository`, `SettingsDataStore`, `TuningPreferencesDataStore`, `MainActivityWithNavigation`, `MyDevice`, `MyRemoteDevice`, `MyANTDevice`, `MyBTLEDevice`, `PolarOnlineStreamingBridge`, `DeviceManager`) exist in compiled bytecode, and `docs/architecture.md` links `ADR-001`..`ADR-007`.
  3. *ADR-001 Preservation, Source-Reading & Governance Parity (`TST-PRO-116.3`, JavaCoreMigrationStrategyContractTest.kt, SourceTextReadingAuditContractTest.kt, verify_requirement_governance.py)*:
  • Verify `JavaCoreMigrationStrategyContractTest` stays green (`ADR-001` untouched), `SourceTextReadingAuditContractTest` flags zero `ATT-8161` reads, and `verify_requirement_governance.py` exits `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-117: **Autonomous Schicht Retro Write-Allowlist & Protected Governance Boundary Suite (ATT-8584)** [Verified]
- **Requirement(s)**: `REQ-PRO-117`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/HoechstmassCoreFrameworkContractTest.kt`
- **Jira**: `ATT-8584`
- **Localization Parity**: N/A - no UI strings
- **Test Description**:
  1. *Python Unit Tests for `verify_retro_write_allowlist()` (`TST-PRO-117.1`, tools/test_verify_requirement_governance.py)*:
     • Execute `python3 -m unittest tools/test_verify_requirement_governance.py` covering: (a) allowlisted `chore(ceremony2)` file set (`retros/Sprint_Review_and_Retro_*.md`, `gates/*`, `qa_audits/*`, `reviews/*`, `test_evidence/*`, `metrics/process_metrics.jsonl`, `metrics/method_scorecard.jsonl`, `metrics/tier_changes.jsonl`, `docs/management/risk_register.md`) passes; (b) unauthorized edits to protected paths (`.agents/rules/**`, `.agents/skills/**`, `docs/coding_standards.md`, `docs/design_guidelines.md`, `docs/project_governance.md`, `docs/project_protocol.md`, `docs/engineering/rule_history_archive.md`, `tools/**`) or `app/src/**` during `chore(ceremony2)` fail cleanly; (c) post-cutoff `app/src/**` modifications committed under `Review & Retro` ceremony ticket keys (`test_scenario_79b_att_9898_reject_product_edits_under_ceremony_ticket_keys`) fail even when the commit subject lacks a `chore(ceremony2)` prefix (`ATT-9898`); and (d) dedicated ticket-backed commits (`ATT-8584`, `ATT-9898`), interactive PO-authorized commits (`Interactive-PO: true`), and pre-cutoff historical commits (`8aa881df`, `dbb6400e`) pass without false positives.
  2. *Kotlin Contract & Parity Tests (`TST-PRO-117.2`, AspiceSweAuditContractTest.kt & HoechstmassCoreFrameworkContractTest.kt)*:
     • Execute `./gradlew :app:testDebugUnitTest --tests "*.AspiceSweAuditContractTest" --tests "*.HoechstmassCoreFrameworkContractTest"` verifying `.agents/rules/aspice_governance.md` and `.agents/skills/sprint-planner/SKILL.md` codify the autonomous Retro write-allowlist, protected paths, and `Wochen Review & Retro` proposal routing while preserving `sprint-metrics --record --post-to-retro`, `PA 4.2`, `PA 5.2`, and `REQ-STP-010.2`.
  3. *CLI & Living-Doc Governance Parity (`TST-PRO-117.3`, verify_requirement_governance.py)*:
     • Execute `python3 tools/verify_requirement_governance.py`, `python3 tools/verify_requirement_governance.py --check-retro-allowlist`, and `python3 tools/verify_requirement_governance.py --check-ticket-evidence` confirming exit code `0` (`ATT-9896`). (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-118: **qa-audit Corrective Action Creation, Synthetic ATT-CA Guard & Heuristic Parity Suite (ATT-8559)** [Verified]
- **Requirement(s)**: `REQ-PRO-118`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, `docs/engineering/qa_audits/sprint_2026-11-16_03_nacht.md`
- **Jira**: `ATT-8559`
- **Localization Parity**: N/A - no UI strings
- **Test Description**:
  1. *Mocked Cloud v3 CA Search & `10008` Creation (`TST-PRO-118.1`, tools/test_jira_accounts.py)*:
     • Execute mocked unit test (`Rule 5`: zero live Jira API calls) verifying `qa_audit()` queries CA duplicates via `get_search_endpoint` / `paged_jql_search` (`/rest/api/3/search/jql`), creates CA issues with `issuetype_id="10008"` (`Verbesserung`) under `ATT-8138`, and builds browse links from `config['JIRA_URL']`.
  2. *Fail-Loud CA Error Handling (`TST-PRO-118.2`, tools/test_jira_accounts.py)*:
     • Execute mocked unit test verifying Jira CA search/create exceptions propagate loudly instead of silently generating `ATT-CA-*` placeholder keys.
  3. *4-Augen Gate Verdict Recognition (`TST-PRO-118.3`, tools/test_jira_accounts.py)*:
     • Execute mocked unit test verifying `qa_audit()` passes `role_sep_pass` for `agent2` comments using `Gate 1 PASS` / `Gate 2 Audit PASS` headers as well as `GATE_VERDICT: PASS`, while failing `agent1`-authored verdicts.
  4. *Commit Hygiene & Wildcard Parity (`TST-PRO-118.4`, tools/test_jira_accounts.py)*:
     • Execute mocked unit test verifying `[ATT-XXXX]`, `fix(ATT-XXXX):`, `...(ATT-XXXX)`, and `Ticket: ATT-XXXX` satisfy `commit_pass`, and wildcard `REQ-FIL-*` in deliverables is excluded so `living_doc_pass` succeeds when real IDs resolve.
  5. *Verifier Synthetic `ATT-CA-*` Guard (`TST-PRO-118.5`, tools/test_verify_requirement_governance.py)*:
     • Execute unit tests verifying `_validate_single_qa_audit()` rejects `ATT-CA-*` placeholders on current/post-cutoff non-compliant reports, accepts real `ATT-\d+` keys, and cleanly handles grandfathered/re-audited reports so `--check-qa-audits` exits `0`.
  6. *Re-Audit & Full Governance Validation (`TST-PRO-118.6`, sprint_2026-11-16_03_nacht.md)*:
     • Re-run `qa-audit --as agent2` for Sprint `2026-11-16_03_Nacht`, verify `python3 tools/verify_requirement_governance.py` and `--check-qa-audits` exit `0`, and confirm `tools/test_jira_accounts.py` + `tools/test_verify_requirement_governance.py` pass 100% offline. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-119: **Immutable Annotated Baselines, Content Manifest & CM Plan Alignment Suite (ATT-8163)** [Verified]
- **Requirement(s)**: `REQ-PRO-119`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/baseline_manager.py`, `tools/test_baseline_manager.py`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/management/cm_plan.md`, `docs/releases/README.md`, `.agents/skills/sprint-planner/SKILL.md`, `tools/hoechstmass/.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/release-manager/SKILL.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-8163`
- **Test Description**:
  1. *Immutable Annotated Tagging & Collision Refusal (`TST-PRO-119.1`, tools/test_baseline_manager.py)*:
     • Execute offline unit tests against isolated temporary Git repositories verifying `baseline_manager.py tag` creates an annotated tag (`git cat-file -t <tag> == "tag"`), refuses with non-zero exit when the tag already exists (no `-f` overwrite), and refuses when a same-named branch ref (`refs/heads/<tag>`) exists.
  2. *Baseline Content Manifest Generation & Hardening (`TST-PRO-119.2`, tools/test_baseline_manager.py)*:
     • Execute unit tests verifying `baseline_manager.py manifest` writes `docs/releases/<baseline>/manifest.md` containing baseline tag, resolved commit SHA, REQ/TST counts from living-doc indexes, linked `docs/engineering/test_evidence/` file & verdict (resolving case-insensitive `sprint_<name>.md`/`.json` and `sprint_<id>.md`/`.json`), open risks/deviations, and governance status deterministically — and exits non-zero without emitting a manifest when governance fails or test evidence is `NONE` (`test_att_9500_resolve_case_insensitive_name_and_sprint_id_evidence`, `test_att_9500_manifest_refuses_failed_governance_and_missing_evidence`).
  3. *Dry-Run Branch/Tag Hygiene & PO Gate (`TST-PRO-119.3`, tools/test_baseline_manager.py)*:
     • Execute unit tests verifying `baseline_manager.py cleanup-audit` lists merged branches and lightweight tags in dry-run mode with zero ref mutations, refuses `--execute` without `--confirm-po`, and deletes only explicitly targeted merged local branches when both `--execute` and `--confirm-po` are supplied.
  4. *Ceremony 2 Manifest Allowlist Parity (`TST-PRO-119.4`, tools/test_verify_requirement_governance.py)*:
     • Execute unit tests verifying `verify_retro_write_allowlist()` accepts `docs/releases/<baseline>/manifest.md` in `chore(ceremony2)` commits while still rejecting protected skill/rule/tool edits (`REQ-PRO-117.2`).
  5. *CM Plan, Skills & Governance Contract Suite (`TST-PRO-119.5`, ReleaseCiAndLintConfigContractTest.kt & verify_requirement_governance.py)*:
     • Execute targeted JVM contract tests (`./gradlew :app:testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest" --tests "com.atrainingtracker.trainingtracker.build.ReleaseManagerSystemEvidenceContractTest" --tests "com.atrainingtracker.trainingtracker.build.AspiceSweAuditContractTest" --tests "com.atrainingtracker.trainingtracker.build.HoechstmassCoreFrameworkContractTest"`) asserting `--no-ff` merge policy, complete CI inventory (`gates/`, `qa_audits/`, `reviews/`, `releases/`), `SUP.8.BP7` status accounting, Revision History, `manifest.md` in `docs/releases/README.md`, zero `git tag -f` in `sprint-planner` skills, and `python3 tools/verify_requirement_governance.py` exit `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-120: **Work-Product Header, Human-Only Approval Guard & Governance Reconciliation Suite (ATT-8164)** [Verified]
- **Requirement(s)**: `REQ-PRO-120`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `tools/jira_util.py`, `docs/coding_standards.md`, `docs/management/`, `docs/architecture/`, `docs/system/`, `docs/requirements/`, `docs/tests/`, `.agents/rules/`, `tools/hoechstmass/`, `AspiceSweAuditContractTest.kt`, `ReleaseCiAndLintConfigContractTest.kt`, `JavaCoreMigrationStrategyContractTest.kt`
- **Jira**: `ATT-8164`
- **Test Description**:
  1. *Standardized Header Coverage (`TST-PRO-120.1`, tools/test_verify_requirement_governance.py & AspiceSweAuditContractTest.kt)*:
     • Execute offline unit tests and Kotlin contract tests verifying all governed files (`docs/management/`, `docs/architecture/` + `detailed_design/`, `docs/system/`, `docs/requirements.md` + 9 shards, `docs/tests.md` + 9 shards, `.agents/rules/`, root governance docs) declare `Document ID` (`DOC-*`), semver `Version`, valid `Status`, `Approver`, and `Change History` table, and that zero `Approved` docs carry AI/Pending `Approver` values.
  2. *Human-Only Approval & Version-Bump Enforcement (`TST-PRO-120.2`, tools/test_verify_requirement_governance.py)*:
     • Execute offline unit tests using isolated temporary Git repositories (`Rule 5`: zero live Jira calls) verifying `verify_work_product_headers()` rejects: (a) missing header fields, (b) governed body edits without a monotonic semver `Version` bump, and (c) setting or retaining `Status: Approved` without `Human-Approved:` / `Interactive-PO:` trailer and non-agent `Approver`; and accepts (d) `Approved` -> `Reviewed` resets with version bump, (e) `Human-Approved:` commits, and (f) pre-cutoff historical commits.
  3. *Contradiction Reconciliation & `tools/hoechstmass/` Parity (`TST-PRO-120.3`, AspiceSweAuditContractTest.kt & HoechstmassCoreFrameworkContractTest.kt)*:
     • Execute Gradle contract tests verifying `9 Core Rules` across `.agents/rules/aspice_governance.md`, `docs/project_protocol.md`, `tools/jira_util.py`, and `tools/hoechstmass/.agents/rules/aspice_governance.md`; `Rules 1–85+` in `project_protocol.md`; `6-Stage` lifecycle phrasing; `max 3` / `2 active` lane concurrency reconciliation; and `Rule 3.4 / Rule 83` in `docs/management/risk_register.md` (with zero `app/src/main/` reads per `REQ-PRO-049.1`).
  4. *Full Contract & Governance Regression (`TST-PRO-120.4`)*:
     • Execute `python3 tools/test_verify_requirement_governance.py`, `python3 tools/verify_requirement_governance.py`, and `./gradlew :app:testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.build.*" --tests "com.atrainingtracker.architecture.JavaCoreMigrationStrategyContractTest"` and confirm 100% pass rate (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-121: **Problem Resolution Hardening, Bug Trend Metrics, Resolution/Fix Verification, Commit/Conflict Guards & Process-Escape Suite (ATT-8165)** [Verified]
- **Requirement(s)**: `REQ-PRO-121`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `.githooks/commit-msg`, `.githooks/pre-commit`, `.github/workflows/android-branch-build.yml`, `tools/test_sprint_metrics.py`, `tools/test_verify_requirement_governance.py`, `tools/test_jira_accounts.py`
- **Jira**: `ATT-8165`
- **Test Description**:
  1. *Bug Metrics, Open Age & Multi-Sprint Trend Chart (`TST-PRO-121.1`, tools/test_sprint_metrics.py)*:
     • *Given* mocked Jira sprint issues including `Bug` (`10006`) tickets across `Critical`/`Major`/`Minor`/`Cosmetic` severities with `created`, `resolution`, `resolutiondate`, and `Final Review (Human)` vs `Erledigt` statuses plus multi-sprint `process_metrics.jsonl` history, *When* `parse_sprint_gate_metrics()` and `format_metrics_markdown()` execute, *Then* `open_bug_age_days` (`avg`, `max`, `gt_7d`), `fixed_awaiting_human`, and a multi-sprint Bug Trend table/ASCII chart render accurately while `verify_sprint_metrics()` accepts both legacy and extended JSONL lines.
  2. *Bug Resolution States & Fix-Verification Gate (`TST-PRO-121.2`, tools/test_jira_accounts.py)*:
     • *Given* offline mocked Jira REST API responses (including `/rest/api/3/resolution` returning only `id=10000` `Fertig`), *When* `resolve-bug` executes for `rejected`, `duplicate` (with `--duplicate-of`), `cannot-reproduce`, and `fixed`, *Then* standardized `resolution-*` labels and comments are recorded without failing on missing global Jira resolutions, `Erledigt` transitions remain blocked for agents (`REQ-PRO-016`), and advancing a `Bug` to `Final Review (Human)` without fix-verification evidence is rejected.
  3. *Commit Hygiene, Conflict-Marker CI Gate & Git Hooks (`TST-PRO-121.3`, tools/test_verify_requirement_governance.py)*:
     • *Given* isolated temporary Git repositories (`tempfile.TemporaryDirectory`), *When* `verify_conflict_markers()` scans tracked files with `<<<<<<<`/`=======`/`>>>>>>>` and `verify_commit_hygiene()` inspects post-cutoff non-merge commits on `develop` without `ATT-\d+`, *Then* both exit `1`, while clean tracked files, merge commits, and pre-cutoff commits (`<= cutoff_ts`) exit `0`; and `.githooks/commit-msg` and `.githooks/pre-commit` reject invalid commits/markers locally.
  4. *Deduplicated `process-escape` Bug Creation (`TST-PRO-121.4`, tools/test_jira_accounts.py)*:
     • *Given* offline HTTP mocks for Cloud v3 `paged_jql_search` and `create_issue`, *When* `create_process_escape_bug()` / `gate-verdict REVISION --file-escape-bug` / `file-process-escape` runs once for a new gate or Tier-2 failure and again for an already-open identical summary, *Then* the first creates a `Bug` (`10006`) labeled `process-escape` + `severity-*` and the second returns the existing key without creating a duplicate (`Rule 5`: zero live Jira mutations). (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-122: **Sprint Metrics Statistical Correctness, Mirror Parity & CL3–CL5 Claim Suspension Suite (ATT-8168)** [Verified]
- **Requirement(s)**: `REQ-PRO-122`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/sprint_metrics.py`, `tools/test_sprint_metrics.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `docs/project_protocol.md`, `tools/hoechstmass/docs/project_protocol.md`, `tools/hoechstmass/README.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/HoechstmassCoreFrameworkContractTest.kt`
- **Jira**: `ATT-8168`
- **Test Description**:
  1. *SPC Percentage Bounds & `process_version` Reset (`TST-PRO-122.1`, tools/test_sprint_metrics.py)*:
     • *Given* `process_metrics.jsonl`-shaped histories with high percentage variance and mixed `process_version` eras, *When* `calculate_spc_limits()` runs, *Then* percentage `lcl`/`ucl` satisfy `0.0 <= lcl <= ucl <= 100.0` (binomial p-chart / clamped bounds) and limits reflect only records matching the active `process_version`.
  2. *Truthful Human Acceptance vs. Completion (`TST-PRO-122.2`, tools/test_sprint_metrics.py)*:
     • *Given* mocked sprint issues in `Erledigt`, `Final Review (Human)`, `Final Review (Agent)`, and `In Progress`, *When* `parse_sprint_gate_metrics()` executes, *Then* `human_acceptance_rate_percent` counts only terminal human-accepted tickets (`Erledigt`/`Done`/`Closed`) and differs from `completion_rate_percent` when tickets await final review.
  3. *No Fabricated `p = 0.02` Escape Floor (`TST-PRO-122.3`, tools/test_sprint_metrics.py)*:
     • *Given* sprint gates with `0` upstream revisions, *When* `parse_sprint_gate_metrics()` computes Swiss Cheese escape fields, *Then* no `0.02` synthetic floor is substituted and `theoretical_cumulative_escape_prob` does not report fabricated `10^-8`–`10^-11` probabilities.
  4. *Unmasked Gate 1–5 Plausibility Warning (`TST-PRO-122.4`, tools/test_sprint_metrics.py)*:
     • *Given* $\ge 20$ Gate 1–5 subtasks with `100.0%` Gate 1–5 FTPR (`0` Gate 1–5 revisions) alongside non-zero Gate 6 `revisions` and `bounces`, *When* `parse_sprint_gate_metrics()` runs, *Then* `plausibility_warnings` contains the `PA 4.1 Plausibility Warning`.
  5. *Höchstmaß Mirror Parity (`TST-PRO-122.5`, tools/hoechstmass/tools/test_hoechstmass_tools.py)*:
     • *Given* equivalent test fixtures run against `tools/hoechstmass/tools/sprint_metrics.py`, *When* `calculate_spc_limits()` and `parse_sprint_gate_metrics()` execute, *Then* all `[0, 100]` SPC bounds, `process_version` resets, acceptance separation, zero-floor removal, and Gate 1–5 plausibility warnings match `tools/sprint_metrics.py`.
  6. *CL3–CL5 Suspension & Matrix Contract Regression (`TST-PRO-122.6`, HoechstmassCoreFrameworkContractTest.kt & verify_requirement_governance.py)*:
     • *Given* updated `docs/project_protocol.md`, `tools/hoechstmass/docs/project_protocol.md`, `tools/hoechstmass/README.md`, and `sprint_metrics.py` docstrings, *When* `HoechstmassCoreFrameworkContractTest` and `python3 tools/verify_requirement_governance.py` execute, *Then* CL3–CL5 claims are explicitly `[Target / Not Yet Claimed]`, all `"Level 1..5"` / `"PA 1.1..5.2"` contract assertions pass, and governance exits `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-123: **CI Custom Safety Guards, Baseline Ratcheting & Legacy Java PMD Gating Suite (ATT-8169, ATT-9503)** [Verified]
- **Requirement(s)**: `REQ-PRO-123`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `app/build.gradle`, `config/pmd/ruleset.xml`, `app/pmd-baseline.xml`, `app/detekt-baseline.xml`, `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, `tools/lint_safe_enum.py`, `tools/check_static_analysis_baselines.py`, `tools/test_check_static_analysis_baselines.py`, `tools/sprint_metrics.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `docs/management/qa_plan.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-8169`, `ATT-9503`
- **Test Description**:
  1. *Custom Python Safety Guards Execution & CI Wiring (`TST-PRO-123.1`, tools/lint_*.py & workflows)*:
     • *Given* `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, and `tools/lint_safe_enum.py`, *When* executed on `HEAD` and inspected in `.github/workflows/android-branch-build.yml` + `android-release.yml`, *Then* all three exit `0` on `HEAD`, run prior to `:app:assembleDebug` / `:app:assembleRelease`, and fail CI on any non-zero violation exit.
  2. *Base-Ref Baseline Ratcheting, Burn-Down & Sprint Metrics Parity (`TST-PRO-123.2`, tools/test_*.py, tools/test_sprint_metrics.py & test_hoechstmass_tools.py)*:
     • *Given* Detekt (`9,153` `<ID>`, burned down `-356` from `9,509`), Lint (`216` `<issue>`), and PMD (`62` `<ID>`) baseline XML fixtures compared against base ref / ceilings (`--require-pmd`), *When* the ratchet helper and `sprint_metrics.py` (+ mirror) execute, *Then* equal or reduced baselines pass, any increase or missing `app/pmd-baseline.xml` fails non-zero, and `sprint_metrics.py` + `tools/hoechstmass/tools/sprint_metrics.py` report current baseline counts and deltas.
  3. *CI, PMD & Lint Contract Test Regression (`TST-PRO-123.3`, ReleaseCiAndLintConfigContractTest.kt)*:
     • *Given* `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `app/build.gradle`, `config/pmd/ruleset.xml`, `app/pmd-baseline.xml`, `app/detekt-baseline.xml`, and `app/lint-baseline.xml`, *When* `./gradlew :app:pmdMain` and `./gradlew :app:testDebugUnitTest --tests "*ReleaseCiAndLintConfigContractTest*"` execute, *Then* `:app:pmdMain` exits `0` against `app/pmd-baseline.xml` and all existing pinned assertions plus PMD and lowered Detekt (`<= 9153`) contract assertions pass.
  4. *Java Static Analysis Evaluation & Governance Parity (`TST-PRO-123.4`, verify_requirement_governance.py)*:
     • *Given* the documented PMD vs. SpotBugs vs. Error Prone evaluation (referencing `ADR-001` for retained `.java` files on Gradle `9.6.0` / AGP `9.4.0` / JDK `21`) and active PMD/Detekt/Lint burn-down schedule, *When* `python3 tools/verify_requirement_governance.py` runs, *Then* all governance checks (headers, attributes, traceability, architecture lock) exit `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-124: **Secret Hygiene, Local Credential Permissions & CI Secret-Pattern Scan Suite (ATT-8170)** [Verified]
- **Requirement(s)**: `REQ-PRO-124`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/check_secrets_hygiene.py`, `tools/test_check_secrets_hygiene.py`, `.gitignore`, `docs/ci-secrets.md`, `docs/engineering/walkthroughs/ATT-4004_walkthrough.md`, `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-8170`
- **Test Description**:
  1. *Local Credential File `0600` Permission Enforcement (`TST-PRO-124.1`, tools/test_check_secrets_hygiene.py & local workspace)*:
     • *Given* isolated temporary credential fixtures (`.env.claude`, `.env.gemini`, `secrets.properties`, `release.properties`, `.env.jira*`) with `0644`/`0664` modes and live workstation credential files, *When* `tools/check_secrets_hygiene.py --check-local-perms` and `--fix-local-perms` execute, *Then* permissive files fail with non-zero exit code prior to remediation and exit `0` once tightened to `0600`, matching `docs/ci-secrets.md`.
  2. *Git Ignore & Tracked Leak Redaction (`TST-PRO-124.2`, .gitignore & ATT-4004_walkthrough.md)*:
     • *Given* updated `.gitignore` and `docs/engineering/walkthroughs/ATT-4004_walkthrough.md`, *When* inspected via `git check-ignore .jira_audit.log` and `tools/check_secrets_hygiene.py`, *Then* `.jira_audit.log` is ignored, `ATT-4004_walkthrough.md:L78-L81` contains redacted placeholders instead of real `BuildConfig.java` credentials, and an explicit PO key-rotation notice is logged.
  3. *Deterministic Offline Secret-Pattern CI Scan & Allowlist (`TST-PRO-124.3`, tools/test_check_secrets_hygiene.py)*:
     • *Given* offline `tempfile` fixtures containing synthetic real-looking credentials (`AIza...`, `AKIA...`, `ghp_...`, `ATATT3x...`, PEM private keys, non-placeholder `STRAVA_CLIENT_SECRET`) vs. allowlisted fixtures (`secrets.defaults.properties`, `app/build.gradle`, `ATT-4004_plan.md`, `StravaHelperTest.kt`, `tools/test_jira_accounts.py`), *When* `tools/check_secrets_hygiene.py` runs across both fixtures and live `git ls-files`, *Then* synthetic real secrets fail with exit code `1` while allowlisted placeholders/test fixtures and clean tracked files exit `0` (`Rule 5`: zero live API calls).
  4. *CI Workflow Contract & Governance Regression (`TST-PRO-124.4`, ReleaseCiAndLintConfigContractTest.kt & verify_requirement_governance.py)*:
     • *Given* `.github/workflows/android-branch-build.yml` and `.github/workflows/android-release.yml`, *When* `./gradlew testDebugUnitTest --tests "*ReleaseCiAndLintConfigContractTest*"` (`REQ-PRO-049.1`: zero `app/src/main/` reads) and `python3 tools/verify_requirement_governance.py` execute, *Then* `check_secrets_hygiene.py` precedes assembly in both workflows, preserved pins (`REQ-SEC-042`, `REQ-STP-008`, `REQ-PRO-123`) pass, and governance exits `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-125: **Post-Stage-6 Atomic Sprint Integration, Evidence Reconciliation, Branch-Diff Audit & BOUNCE Subtask Reuse Suite (ATT-8207, ATT-10512, ATT-11029)** [Verified]
- **Requirement(s)**: `REQ-PRO-125`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/parallel_sprint_lock.py`, `tools/locked_build_merge.py`, `tools/test_jira_accounts.py`, `tools/test_flock_serialization.py`, `tools/test_parallel_sprint_lock.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/parallel_sprint_lock.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/{stage5-verification,stage6-final-review,sprint-planner}/SKILL.md`, `docs/management/cm_plan.md`
- **Jira**: `ATT-8207`, `ATT-10512`, `ATT-11029`
- **Test Description**:
  1. *Post-Stage-6 Atomic Squash-Merge, Evidence Reconciliation, Rebase & Post-Squash Compile Smoke Under `flock` (`TST-PRO-125.1`, tools/test_flock_serialization.py, tools/test_parallel_sprint_lock.py)*:
     • *Given* an isolated temporary multi-worktree Git repository with `sprint/<SPRINT>` and `feature/<KEY>` (including concurrent sibling commits + `docs/requirements.md` / `docs/tests.md` index updates landed on `sprint/<SPRINT>` while `<KEY>` waited in Stage 6, plus staged per-ticket `docs/engineering/test_evidence/tickets/<KEY>/` and/or `weekly_*.{json,md,manifest.json}` evidence bundles), *When* `parallel_sprint_lock.py --merge-ticket <KEY>` executes post-`PASS`, *Then* `feature/<KEY>` rebases cleanly without conflict, `--sync-indexes` reconciles counters, staged per-ticket and weekly evidence bundles are stamped with ancestral `integrated_commit` (`sprint_sha`), `integrated_source_tree_sha`, weekly `drift_since_baseline`, and refreshed SHA-256 manifests prior to commit, when Kotlin/Java files changed, if `merge-base(sprint_ref, feature_ref) == sprint_sha` and Stage 6 verdict verification was not skipped then `--merge-ticket` skips Gradle with explicit fast-path log, otherwise `./gradlew :app:compilePlayDebugUnitTestKotlin --max-workers=1` runs incrementally (never `--rerun-tasks`, never `-PstampGitHash=true`) with `--cmd-timeout > ATT_POST_SQUASH_COMPILE_TIMEOUT > 900.0s` validated timeout precedence (rolling back index/working tree cleanly and preserving `sprint/<SPRINT>` and `feature/<KEY>` on compile failure or timeout; skipping `./gradlew` on non-Kotlin/Java changes), `sprint/<SPRINT>` receives strictly one squashed atomic commit with `REQ-PRO-108.3` trailers, and `feature/<KEY>` is deleted (`ATT-9898`, `ATT-10512`, `ATT-11029`). Tag `@tst("TST-PRO-125.1")`.
  2. *Zero-Build / Zero-Lock Stage 6 Branch-Diff Audit (`TST-PRO-125.2`, skills/rules/cm_plan review & grep)*:
     • *Given* updated `.agents/rules/aspice_governance.md` (`Rule 3.3`, `Rule 8.2`), `.agents/skills/{stage5-verification,stage6-final-review,sprint-planner}/SKILL.md`, and `docs/management/cm_plan.md`, *When* reviewed, *Then* Gate 5 `PASS` keeps `feature/<KEY>` intact, Stage 6 audits `git diff sprint/<SPRINT_NAME>...feature/<KEY>` strictly read-only (zero `./gradlew` and zero `/tmp/att_build_merge.lock` calls during review), and `--merge-ticket` triggers strictly post-`PASS`.
  3. *Subtask Reuse & Reopening on `final-review-verdict BOUNCE` (`TST-PRO-125.3`, tools/test_jira_accounts.py)*:
     • *Given* mocked Jira REST state (`Rule 5`: zero live API calls) for a parent ticket in `Final Review (Agent)` with `Erledigt` `[Implementation]` and `[Test]` subtasks, *When* `final_review_verdict(..., "BOUNCE", ...)` executes across 1–2 bounces followed by `submit_stage(..., 4)` and `submit_stage(..., 5)`, *Then* existing `[Implementation]` and `[Test]` subtasks are reopened and reused with zero duplicate subtask creation, and `REQ-PRO-107.1` separated-authorship validation continues to hold across healing cycles.
  4. *`tools/hoechstmass/` Mirror Parity & Governance Verification (`TST-PRO-125.4`, tools/hoechstmass/tools/test_hoechstmass_tools.py & verify_requirement_governance.py)*:
     • *Given* updated `tools/hoechstmass/` tooling and skill mirrors, *When* `python3 -m unittest discover -s tools -p "test_*.py"`, `python3 -m unittest discover -s tools/hoechstmass/tools -p "test_*.py"`, and `python3 tools/verify_requirement_governance.py` execute, *Then* all unit tests, `HoechstmassToolingContractTest` decoupling invariants, and governance checks exit `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-126: **SensorTypeUnitsContractTest Source-Reading Elimination & Governance Javadoc Verification Suite (ATT-8631)** [Verified]
- **Requirement(s)**: `REQ-PRO-126`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/banalservice/sensor/SensorTypeUnitsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-8631`
- **Test Description**:
  1. *`SourceTextReadingAuditContractTest` `4/4` & `LEGITIMATE_GOVERNANCE_GUARDS` Integrity (`TST-PRO-126.1`, SourceTextReadingAuditContractTest.kt)*:
     • *Given* updated `SensorTypeUnitsContractTest.kt` containing zero `app/src/main/` references and zero read invocations (`readText`/`readLines`/`readString`/`useLines`/`bufferedReader`), *When* `./gradlew :app:testDebugUnitTest --tests com.atrainingtracker.trainingtracker.build.SourceTextReadingAuditContractTest` executes, *Then* all `4/4` tests pass (`0` unallowlisted readers, `LEGITIMATE_GOVERNANCE_GUARDS.size == 22`, `baseline.size == 105`, `0` stale entries).
  2. *`SensorTypeUnitsContractTest` JVM Reflection & Architecture Parity (`TST-PRO-126.2`, SensorTypeUnitsContractTest.kt)*:
     • *Given* `SensorType.values()` via JVM reflection, `docs/architecture/sensor_units.md`, and `docs/architecture.md`, *When* `./gradlew :app:testDebugUnitTest --tests com.atrainingtracker.banalservice.sensor.SensorTypeUnitsContractTest` executes, *Then* `allSensorTypes_haveValidInternalUnit()` and `sensorUnitsDoc_matchesAllSensorTypesBidirectionally_andArchitectureLinksIt()` pass `2/2` (`0` failures, `0` skipped).
  3. *Offline `verify_sensor_type_javadocs()` Python Unit Tests (`TST-PRO-126.3`, tools/test_verify_requirement_governance.py)*:
     • *Given* isolated `tempfile` fixtures containing synthetic `SensorType.java` enums (valid Javadoc + `"Internal unit:"` + matching unit, missing Javadoc block, missing `"Internal unit:"`, and mismatched unit vs constructor literal/`sensor_units.md`), *When* `python3 -m unittest tools/test_verify_requirement_governance.py` runs, *Then* all positive and negative unit tests pass offline (`Rule 5`).
  4. *Full Governance Gate Verification (`TST-PRO-126.4`, tools/verify_requirement_governance.py)*:
     • *Given* synchronized living documentation shards, master indexes, and live `SensorType.java`, *When* `python3 tools/verify_requirement_governance.py` and `--check-doc-headers --check-commit-hygiene --check-conflict-markers` execute, *Then* all governance checks including `verify_sensor_type_javadocs()` exit `0`. (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-127: **Symmetric REQ-TST Edge Parity, Tag Scanner Audit & Oversized Shard Splitting Suite (ATT-8206)** [Verified]
- **Requirement(s)**: `REQ-PRO-127`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/verify_requirement_governance.py`, `tools/shard_living_docs.py`, `tools/test_verify_requirement_governance.py`, `tools/test_shard_living_docs.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/NonFunctionalRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemRequirementsSpecificationContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt`
- **Jira**: `ATT-8206`
- **Test Description**:
  1. *Symmetric `REQ <-> TST` Edge Parity & Baseline Ratchet (`TST-PRO-127.1`, `tools/test_verify_requirement_governance.py`)*:
     • *Given* `tempfile` shard fixtures with symmetric `REQ<->TST` citations vs asymmetric `REQ->TST` or `TST->REQ` links outside `traceability_baseline.json`, *When* `find_traceability_orphans()` / `verify_traceability_orphans()` execute, *Then* symmetric fixtures pass (`15` baseline orphans tolerated without regression) and asymmetric fixtures fail with deterministic mismatch diagnostics; live `--coverage` reports `0` Cat-4 gaps.
  2. *`androidTest/` & `tools/test_*.py` Tag Scanner Verification (`TST-PRO-127.2`, `tools/test_verify_requirement_governance.py`)*:
     • *Given* `tempfile` test trees under `app/src/androidTest/` and `tools/test_*.py`, *When* `extract_test_code_tags()` runs, *Then* valid `TST-*` tags across all 3 test roots are extracted under `L2954-2957` allowlist rules and `5` Cat-3 tags are audited cleanly.
  3. *Oversized Shard Split, Header Parity & Kotlin Contract Suite (`TST-PRO-127.3`, `tools/test_shard_living_docs.py` & Gradle contract tests)*:
     • *Given* all `5` split living-doc shards (`<= 4,000` lines each), synced `docs/requirements.md` / `docs/tests.md` (`RAD`, `HRV`, `WKO`, `CLM` prefixes), and updated `*_process_stability*.md` lookups, *When* `python3 -m unittest tools/test_shard_living_docs.py`, `python3 tools/shard_living_docs.py --check-size --strict`, and `./gradlew :app:testDebugUnitTest --tests ...AspiceSweAuditContractTest --tests ...NonFunctionalRequirementsContractTest --tests ...SystemRequirementsSpecificationContractTest --tests ...SystemArchitectureDesignContractTest` run, *Then* every test passes `100%` (`0` lost IDs, valid `DOC-*` + `Change History` on every sub-shard).
  4. *CI Workflow `--check-size --strict` & Governance Gate (`TST-PRO-127.4`, `tools/verify_requirement_governance.py` & `.github/workflows/`)*:
     • *Given* `.github/workflows/android-branch-build.yml` and `android-release.yml` wiring `shard_living_docs.py --check-size --strict` and `verify_requirement_governance.py --check-size`, *When* `ReleaseCiAndLintConfigContractTest` and `verify_requirement_governance.py` execute, *Then* all governance and CI config checks exit `0` (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-128: **Verdict Parsing, End-to-End FTPR, Risk & Bug Status Parity, and Stage Subtask Closure Guard Suite (ATT-8205)** [Verified]
- **Requirement(s)**: `REQ-PRO-128`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `tools/test_sprint_metrics.py`, `tools/test_jira_accounts.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`
- **Jira**: `ATT-8205`
- **Test Description**:
  1. *Extended Verdict Synonyms, ADF Extraction & Zero-Comment `unverified` Parity (`TST-PRO-128.1`, `tools/test_sprint_metrics.py` & `tools/test_jira_accounts.py`)*:
     • *Given* plain-text and Jira v3 ADF subtask comments containing `APPROVED`/`FREIGABE`/`REWORK`/`FAIL` plus zero-comment `Erledigt` subtasks and untagged comments, *When* `parse_verdicts_from_comments()` and `extract_sprint_gate_records()` execute, *Then* synonym verdicts map to `PASS`/`REVISION`, untagged non-reviewer comments are not defaulted to `agent2`, and zero-comment subtasks record `unverified` without fabricated `PASS` entries. Tag test docstrings with `TST-PRO-128` / `TST-PRO-128.1` for `verify_requirement_governance.py --check-verified-evidence`.
  2. *Additive `end_to_end_ftpr_percent` & Gate 1–5 `overall_ftpr_percent` Preservation (`TST-PRO-128.2`, `tools/test_sprint_metrics.py`)*:
     • *Given* sprint fixtures with `>= 20` 100%-FTPR Gate 1–5 subtasks and Stage 6 bounces/revisions, *When* `parse_sprint_gate_metrics()` and `format_metrics_markdown()` execute, *Then* `overall_ftpr_percent` remains 100.0% (emitting `PA 4.1 Plausibility Warning`) while `end_to_end_ftpr_percent` includes Gate 6 (`< 100.0%`). Tag tests with `TST-PRO-128.2`.
  3. *Multi-Signal Risk Distribution (`TST-PRO-128.3`, `tools/test_sprint_metrics.py`)*:
     • *Given* issues with `severity-*` labels, `[Highest]`/`[High]`/`[Low]` summary tags, Stage 1 `Risk Rating`, and `Medium` priority fallback, *When* `parse_sprint_gate_metrics()` runs, *Then* `risk_distribution` classifies each bucket accurately instead of flattening to `100% Medium`. Tag tests with `TST-PRO-128.3`.
  4. *Extended German/English Bug Statuses & Höchstmaß Parity (`TST-PRO-128.4`, `tools/test_sprint_metrics.py` & `tools/hoechstmass/tools/test_hoechstmass_tools.py`)*:
     • *Given* bugs in `abgelehnt`, `rejected`, `geschlossen`, `resolved`, and `Final Review (Human)` statuses, *When* `parse_sprint_gate_metrics()` runs in root and `tools/hoechstmass/tools/sprint_metrics.py`, *Then* `closed_bugs`, `fixed_awaiting_human`, and `resolution_rate_percent` match symmetrically. Tag tests with `TST-PRO-128.4`.
  5. *Zero-Comment Stage Subtask Closure Guard (`TST-PRO-128.5`, `tools/test_jira_accounts.py`)*:
     • *Given* mocked `transition_issue(..., "freigabe")` calls (`Rule 5`) for a `[Analysis]`..`[Test]` subtask without an `agent2` `PASS` comment vs a summary-less subtask (`ATT-9999` at `:312`), *When* executed, *Then* stage subtasks exit non-zero while summary-less subtasks succeed (`Localization Parity: N/A - no UI strings`). Tag tests with `TST-PRO-128.5`.

---

### TST-PRO-129: **ADR-001 Reconciliation, Two-Tier Monolith LoC Governance, Anti-Semicolon-Packing Guard, WorkoutRepository SWE.3 Design & Living-Doc Layout Enforcement Suite (ATT-8203, ATT-10656)** [Verified]
- **Requirement(s)**: `REQ-PRO-129`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/architecture/JavaCoreMigrationStrategyContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AuditBaselineRatchet.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/DetailedDesignParityContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `docs/architecture/adr_001_java_core_services_migration.md`, `docs/architecture.md`, `docs/architecture/detailed_design/workout_repository.md`, `tools/auto_gate.py`, `tools/test_auto_gate.py`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `tools/shard_living_docs.py`
- **Jira**: `ATT-8203`, `ATT-10656`
- **Test Description**:
  1. *ADR-001 `Keep`-vs-`Migrate` Consistency & `120` `.java` Count Verification (`TST-PRO-129.1`, `JavaCoreMigrationStrategyContractTest.kt`)*:
     • *Given* updated `docs/architecture/adr_001_java_core_services_migration.md` (§§1–8, `120` remaining `.java` `<= 149`, `29` migrated `.kt` with `ATT-7903`/`7905`/`7906` `Completed`, `V5.0.0`, `Status: Reviewed`) and `docs/architecture.md` (§5.3, §5.5), *When* `./gradlew :app:testDebugUnitTest --tests com.atrainingtracker.architecture.JavaCoreMigrationStrategyContractTest` executes, *Then* all decision-consistency assertions (`Keep`-vs-`Migrate` across §§2–8, `120` `.java` count reconciliation, `3` child tickets) pass `100%`. Tag test with `TST-PRO-129.1`.
  2. *Two-Tier Monolith LoC Governance (`1,501..3,000` Advisory / `> 3,000` Hard Ceiling) & `WorkoutRepository` SWE.3 Detailed Design Parity (`TST-PRO-129.2`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt` & `tools/test_auto_gate.py`)*:
     • *Given* production files across `app/src/{main,play,opensource}/java/` (using `play/` and `opensource/` prefixes) in `1,501..3,000` LoC, synthetic net-new files `> 3,000` LoC, absent-contract tempdir default `(1500, 3000, {})`, upward growth on grandfathered `> 3,000` LoC baseline files (`<= 3` entries: `WorkoutRepository.kt`, `TrackerService.java`, `WorkoutSummariesDatabaseManager.java`), and `docs/architecture/detailed_design/workout_repository.md` linked in `docs/architecture.md` §3.5 (`4` detailed-design docs), *When* `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `SourceTextReadingAuditContractTest`, `AspiceSweAuditContractTest`, and `python3 -m unittest tools/test_auto_gate.py` execute, *Then* `1,501..3,000` LoC passes while printing a non-blocking `ADVISORY / WARN` cohesion reminder, net-new `> 3,000` LoC files and grandfathered upward growth fail deterministically, shrunk/removed grandfathered entries emit `INFO` ratchet suggestions, and `WorkoutRepository` parity & `LEGITIMATE_GOVERNANCE_GUARDS` pass `100%`. Tag tests with `TST-PRO-129.2`.
  3. *Fail-Closed Requirements/Tests Directory Layout Enforcement (`TST-PRO-129.3`, `tools/test_verify_requirement_governance.py`)*:
     • *Given* isolated `tempfile` fixtures containing valid `req_*.md`/`tst_*.md` shards vs misplaced `SCRUM-123_plan.md` / non-`req_*.md` in `docs/requirements/` or non-`tst_*.md` in `docs/tests/`, plus the live repository, *When* `python3 -m unittest tools/test_verify_requirement_governance.py` runs (`Rule 5`), *Then* misplaced files fail closed deterministically while the live repository passes `0` misplaced files. Tag test docstrings with `TST-PRO-129.3`.
  4. *Living Doc Shard Split & Full Governance Parity (`TST-PRO-129.4`, `tools/shard_living_docs.py` & `tools/verify_requirement_governance.py`)*:
     • *Given* `docs/tests/tst_process_stability_part{1,2}.md` and synchronized `docs/requirements.md` / `docs/tests.md`, *When* `python3 tools/shard_living_docs.py --check-size --strict` and `python3 tools/verify_requirement_governance.py --repo-root .` execute, *Then* every shard is `<= 4,000` lines and governance exits `0` (`Localization Parity: N/A - no UI strings`).
  5. *Fail-Closed Anti-Semicolon-Packing Lexical Guard & 6-File Cleanup Regression (`TST-PRO-129.5`, `ArchitectureConformanceContractTest.kt`, `tools/test_auto_gate.py` & Tier-1 Package Suites)*:
     • *Given* synthetic Kotlin/Java snippets covering semicolon-packed statements (`val a = 1; val b = 2`, `"${a(); b()}"`, collapsed `try/catch`, collapsed `if/else`, `; private set`), Kotlin `${...}` string-template nesting (`"$tagKey:${parts.joinToString(";")}"`, `"${s.count { it == '"' }}"`, raw-string `${...}`), valid Java `for (...; ...; ...)` & `try (...; ...)` headers (single-line and multi-line), string/char/raw `"""..."""` literals, `//` and nested `/* ... */` comments, single-line `{ return x; }` getters, Kotlin enum body `;`, and working-tree merge-base diff scoping across staged, unstaged, untracked net-new (`git cat-file -e`), and renamed (`-M`) files, plus the 6 reformatted target production files (`AdvancedTuningScreen.kt`, `PolarOnlineStreamingBridge.kt`, `MyBTLEDevice.java`, `BANALServiceRepository.kt`, `AttFusedHorizontalController.kt`, `TrackerService.java`), *When* `ArchitectureConformanceContractTest`, `python3 -m unittest tools/test_auto_gate.py`, `:app:detekt`, and Tier-1 unit tests for all 6 modified packages execute, *Then* packed statements fail cleanly with zero false positives on valid constructs, all 6 reformatted files report `0` semicolon-packed lines and `0` new Detekt issues (`app/detekt-baseline.xml` untouched), and all existing package unit/contract suites pass `100%`. Tag tests with `TST-PRO-129.5`.

---

### TST-PRO-130: **SWE.2 Heap/Cache/Map Budgets, Bounded HRV Threshold Cache, Subsystem Parity & IF-SWE-05 Upward-Import Ratchet Suite (ATT-8202)** [Verified]
- **Requirement(s)**: `REQ-PRO-130`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/architecture.md`, `docs/architecture/interfaces.md`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/ClusterWorkoutDataAdapter.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/ClusterWorkoutDataPort.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/InterfaceSignatureDriftContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/NonFunctionalRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepositoryHrvConsensusTest.kt`
- **Jira**: `ATT-8202`
- **Test Description**:
  1. *SWE.2 Heap, Cache, Vertex & GoogleMap Budgets + Bounded `recentHrvThresholdsCache` (`TST-PRO-130.1`, `WorkoutRepository*Test` & Contract Tests)*:
     • *Given* `docs/architecture.md` §4.9 documenting quantitative bounds and lifecycle cleanup for `WorkoutRepository` (`MAX_OVERLAY_POINTS = 800`, lazy track loading, bounded `recentHrvThresholdsCache`), `PeriodsRepository`/`PeriodMapUtils` (`MAX_SUMMARY_THUMBNAIL_TRACKS = 8`, `<= 5` spatial anchors, `recentlyFinishedWorkoutIds <= 50`, `LruCache(64)`, `2_000`/`8_000` vertices, empty `workoutIdToPathMap`/`workoutIdToAllPolylinesMap`), `RadarStateRepository` (`<= 4` `RadarSource`), `WorkoutClusterRepository` (`extraBufferCapacity = 16`), and `GoogleMap` (`liteMode(true)` thumbnails + `beyondViewportPageCount = 0` GL isolation), *When* behavioral unit tests (`WorkoutRepository*Test`) insert beyond the cache cap or delete/refresh workouts and `ArchitectureConformanceContractTest`, `NonFunctionalRequirementsContractTest`, and `SystemArchitectureDesignContractTest` run, *Then* `recentHrvThresholdsCache` evicts deterministically without OOM, `WorkoutRepository.kt <= 5,117` LoC holds, and all §4.9 / `REQ-NFR-003`..`014` contract assertions pass `100%`. Tag tests with `TST-PRO-130.1`.
  2. *Swim/RadarLight/TPMS/Polar PFTP Coverage & Truthful `IF-SWE-05` Parity (`TST-PRO-130.2`, `InterfaceSignatureDriftContractTest.kt` & `AspiceSweAuditContractTest.kt`)*:
     • *Given* `docs/architecture.md` (§2, §5.1) and `docs/architecture/interfaces.md` documenting Swim, RadarLight, TPMS, Polar PFTP, and truthful `IF-SWE-05` boundaries (distinguishing `Context`/SQLite-backed `WorkoutClusterEngine` `<= 1,635` LoC from pure-JVM calculators), *When* `InterfaceSignatureDriftContractTest` and `AspiceSweAuditContractTest` execute, *Then* `100%` of documented signatures match compiled bytecode via JVM reflection with zero `src/main/` text reads. Tag tests with `TST-PRO-130.2`.
  3. *Full `.ui.*` Database Upward-Import Ratchet & Tripwire (`TST-PRO-130.3`, `ArchitectureConformanceContractTest.kt`)*:
     • *Given* `ArchitectureConformanceContractTest` scanning `trainingtracker/database/` and `banalservice/database/` using `\bcom\.atrainingtracker\..*\.ui\b` against the ratcheted legacy baseline (excluding decoupled `WorkoutClusterEngine -> WorkoutRepository`), *When* executed against the live tree and a negative tripwire importing `com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository`, *Then* the live tree passes with `0` unallowlisted upward imports (`actual <= baseline <= 10`, emitting `INFO` ratchet hint if `< baseline`), `banalservice/database/` == `0`, and the tripwire detects `ui.aftermath` deterministically. Tag tests with `TST-PRO-130.3`.
  4. *Monolith Ceiling, Governance & Shard-Size Invariants (`TST-PRO-130.4`, `SourceTextReadingAuditContractTest` & `verify_requirement_governance.py`)*:
     • *Given* `WorkoutRepository.kt <= 5,117` LoC, `WorkoutClusterEngine.kt <= 1,635` LoC, `LEGITIMATE_GOVERNANCE_GUARDS == 22`, `app/source-reading-baseline.txt == 105`, and all `28` living-doc shards `<= 4,000` lines, *When* `SourceTextReadingAuditContractTest`, `shard_living_docs.py --check-size --strict`, and `verify_requirement_governance.py` execute, *Then* all invariants pass and governance exits `0` (`Localization Parity: N/A - no UI strings`).

---

### TST-PRO-131: **SYS.2/SYS.3 Capability Synchronization, Protocol Reconciliation, `GRANDFATHERED_SYSREQS` Removal & Skill Impact Gate Suite (ATT-8201)** [Verified]
- **Requirement(s)**: `REQ-PRO-131`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system_requirements.md`, `docs/system/system_context.md`, `docs/system/system_architecture.md`, `docs/system/sys_verification_protocol.md`, `docs/system/system_software_traceability.md`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `.agents/skills/stage1-analysis/SKILL.md`, `.agents/skills/stage2-req-test-spec/SKILL.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemContextContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemLiveTrackingRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemDataExchangeRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemRequirementsSpecificationContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemVerificationProtocolContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/HoechstmassCoreFrameworkContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/NonFunctionalRequirementsContractTest.kt`
- **Jira**: `ATT-8201`
- **Test Description**:
  1. *Net-New `SYSREQ-*` Specifications & Traceability Parity (`TST-PRO-131.1`, `SystemLiveTrackingRequirementsContractTest.kt`, `SystemDataExchangeRequirementsContractTest.kt`, `SystemRequirementsSpecificationContractTest.kt`)*:
     • *Given* `SYSREQ-TRK-007..013` in `docs/system/sysreq_live_tracking.md`, `SYSREQ-DEX-007..008` in `docs/system/sysreq_data_exchange.md`, updated `docs/system_requirements.md`, and `docs/system/system_software_traceability.md`, *When* the `SYS.2` contract suites and `verify_requirement_governance.py` execute, *Then* all `21` `SYSREQ-*` requirements define mandatory attributes, reference authentic files on disk, and achieve `100%` `SYSREQ->REQ` coverage (`0` dangling IDs). Tag tests with `TST-PRO-131.1`.
  2. *`SYS.3` & `system_context.md` Synchronization (`TST-PRO-131.2`, `SystemContextContractTest.kt` & `SystemArchitectureDesignContractTest.kt`)*:
     • *Given* synchronized `docs/system/system_context.md` and `docs/system/system_architecture.md` (`v1.2.0`) covering Smartphone IMU sensors, all `6` context elements, bidirectional `SYS-IF-01`/`SYS-IF-02`, §4.2 30s Polar PFTP backfill on `mDbExecutor`, and `100%` allocation of all `21` `SYSREQ-*` IDs, *When* `SystemContextContractTest` and `SystemArchitectureDesignContractTest` execute, *Then* `declaredSysreqs == allocatedSysreqs == 21` and all code/symbol grounding assertions pass `100%`. Tag tests with `TST-PRO-131.2`.
  3. *`SYS.5` Varia UUID Fix & Battery Budget Reconciliation (`TST-PRO-131.3`, `SystemVerificationProtocolContractTest.kt` & `NonFunctionalRequirementsContractTest.kt`)*:
     • *Given* `docs/system/sys_verification_protocol.md` citing `6a4e3200-667b-11e3-949a-0800200c9a66` at `:66` and reconciled battery budgets (`< 5.0%/h` screen-off per `REQ-NFR-006`, `<= 8.0%/h` mixed `E5`, `<= 12.0%/h` screen-on), *When* `SystemVerificationProtocolContractTest` and `NonFunctionalRequirementsContractTest` execute, *Then* both pass while `REQ-NFR-006` remains `On-Device Manual` `[Implemented]`. Tag tests with `TST-PRO-131.3`.
  4. *`GRANDFATHERED_SYSREQS` Purge & Governance Check (`TST-PRO-131.4`, `tools/test_verify_requirement_governance.py` & `tools/verify_requirement_governance.py`)*:
     • *Given* emptied/removed `GRANDFATHERED_SYSREQS` in `tools/verify_requirement_governance.py` and offline `tempfile` fixtures citing obsolete `SYSREQ-PER/ACQ/ENV-*` IDs, *When* `python3 -m unittest tools/test_verify_requirement_governance.py` and `python3 tools/verify_requirement_governance.py --repo-root .` execute, *Then* phantom citations fail closed in fixtures and live governance + `--check-size --strict` (`<= 4,000` lines on every shard) exit `0`. Tag test docstrings with `TST-PRO-131.4`.
  5. *`SYS.2`/`SYS.3` Skill Impact Gate & Parity (`TST-PRO-131.5`, `AspiceSweAuditContractTest.kt` & `HoechstmassCoreFrameworkContractTest.kt`)*:
     • *Given* `.agents/skills/stage1-analysis/SKILL.md` and `.agents/skills/stage2-req-test-spec/SKILL.md` updated with the `SYS.2/SYS.3` impact check while preserving `"Documentation Code-Grounding"`, *When* `AspiceSweAuditContractTest` and `HoechstmassCoreFrameworkContractTest` execute, *Then* all assertions pass `100%` (`Localization Parity: N/A - no UI strings`). Tag tests with `TST-PRO-131.5`.

---

### TST-PRO-132: **Behavioral Compose UI Testing Mandate, Reflection-Only UI Test Ratchet & `RadarSettingsSectionTest` / `ElevationProfileGradeColorTest` Remediation Suite (ATT-8198, ATT-9179, ATT-10515, ATT-10285)** [Verified]
- **Requirement(s)**: `REQ-PRO-132`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/UiReflectionOnlyTestAuditContractTest.kt`, `app/ui-reflection-baseline.txt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/settings/radar/RadarSettingsSectionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/ElevationProfileGradeColorTest.kt`, `docs/coding_standards.md`, `.agents/skills/stage4-implementation/SKILL.md`, `.agents/skills/stage5-verification/SKILL.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`
- **Verification Evidence**: `UiReflectionOnlyTestAuditContractTest#testUiReflectionAudit_noUnallowlistedReflectionOnlyUiTests`, `UiReflectionOnlyTestAuditContractTest#testBaseline_containsOnlyExpectedLegacyCount`, `UiReflectionOnlyTestAuditContractTest#testOneDirectionalBaselineTolerance_passesWithRatchetHintAndFailsAboveBaseline`, `UiReflectionOnlyTestAuditContractTest#testEvasionTripwires_nonUiPathsVariableIndirectionAndCommentedCreateComposeRule`, `UiReflectionOnlyTestAuditContractTest#testParserHardening_nestedCommentsCharLiteralsRawStringsAliasingAndLoopScoping`, `UiReflectionOnlyTestAuditContractTest#testRatchetingTripwire_andLegitimateReflectionProtections`, `UiReflectionOnlyTestAuditContractTest#testBehavioralComposeMandate_codingStandardsAndSkillsAligned` (`7/7` PASS), `SourceTextReadingAuditContractTest` (`7/7` PASS), `StaticTestHygieneContractTest` (`5/5` PASS) (`ATT-10285`; bundle `docs/engineering/test_evidence/tickets/ATT-10285/`)
- **Jira**: `ATT-8198`, `ATT-9179`, `ATT-10285`
- **Test Description**:
  1. *Reflection-Only UI Test Ratchet, Blind-Spot Evasion Tripwires & One-Directional Baseline Enforcement (`TST-PRO-132.1`, `UiReflectionOnlyTestAuditContractTest.kt`)*:
     • *Given* `app/src/test/java/` scanned across all non-`build/` packages and sorted `app/ui-reflection-baseline.txt` (`<= 113` entries ceiling), *When* `UiReflectionOnlyTestAuditContractTest` executes against the live repository and synthetic evasion fixtures (non-`ui/` `Class.forName("...Kt")`, variable/collection `Class.forName(cls)` & `listOf("...Kt").forEach { Class.forName(it) }` indirection, commented `// createComposeRule()` & `/* createComposeRule() */` / string-literal bypass attempts, vs. `actual < baseline`), *Then* `0` unallowlisted reflection-only UI tests exist, all evasion tripwires are caught deterministically, `actual < baseline` passes with an `INFO` ratchet suggestion without failing Tier-2, and `actual > baseline` fails deterministically. Tag tests with `@Tst("TST-PRO-132.1")`.
  2. *Legitimate Reflection Guard Preservation (`TST-PRO-132.2`, `UiReflectionOnlyTestAuditContractTest.kt`, `AndroidViewModelReflectionContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `AdrCompletenessContractTest.kt`, `SystemArchitectureDesignContractTest.kt`)*:
     • *Given* `build/` reflection contract tests (including `SystemArchitectureDesignContractTest` `*Kt` checks), non-`*Kt` classpath/decoupling checks (`CoreDependencyAlignmentTest`, `WorkoutRepositoryDeleteTest`, `DatabaseSchemaRegistryParityContractTest`), and `createComposeRule()` / `createAndroidComposeRule()` + signature tests (`RadarLightQuickSwitchSheetTest`, `SensorSourceDialogContractTest`, `PermissionOnboardingLaunchContractTest`), *When* `UiReflectionOnlyTestAuditContractTest` and the `build/` suites run, *Then* all pass with `0` false positives and `SourceTextReadingAuditContractTest` (`23` guards, `64` baseline/ceiling) passes `100%`. Tag tests with `@Tst("TST-PRO-132.2")`.
  3. *Coding Standard & Stage 4/5 Behavioral Compose Mandate Parity (`TST-PRO-132.3`, `AspiceSweAuditContractTest.kt` & `UiReflectionOnlyTestAuditContractTest.kt`)*:
     • *Given* `docs/coding_standards.md` §5.4, `.agents/skills/stage4-implementation/SKILL.md`, and `.agents/skills/stage5-verification/SKILL.md` updated with the mandatory `createComposeRule()` rule while preserving existing governance markers, *When* `AspiceSweAuditContractTest` and governance marker assertions execute, *Then* all assertions pass `100%` (`Localization Parity: N/A - no UI strings`). Tag tests with `TST-PRO-132.3`.
  4. *`RadarSettingsSectionTest` Robolectric Compose Remediation (`TST-PRO-132.4`, `RadarSettingsSectionTest.kt`, strengthening `TST-CON-031.5b` & `TST-TRK-062.5`)*:
     • *Given* `RadarSettingsSection` composed via `@RunWith(RobolectricTestRunner::class)` + `createComposeRule()` with isolated `TuningPreferencesDataStore` / mocked `TrainingApplication` and stale `RadarLightControlMode` tautologies retired, *When* `./gradlew :app:testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.settings.radar.RadarSettingsSectionTest"` runs, *Then* Overlay Mode (`Compact Strip | Smart Overlay`) and Screen Edge (`Left Edge | Right Edge`) remain interactive while retired Clear State Display controls (`ATT-10655`), `RadarLightControlMode`, and simulator controls remain absent, `radarSpatialAudioEnabled` toggles `radar_traffic_orientation_title` / `radar_lane_change_tick_title`, `radar_brake_light_title` is displayed and interactive, DataStore callbacks fire on click, and all preserved 9-locale XML checks pass with `0` `src/main/` reads. Tag tests with `TST-PRO-132.4`.

### TST-STB-020: **Live Tracking 1-Hz Heap/OOM Churn Elimination, Discrete Lifecycle Edges & Consumer Filtering Verification Suite (ATT-8999)** [Verified]
- **Requirement(s)**: `REQ-STB-020`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/LiveWorkoutBroadcastTrackerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/TrackerServiceStateMachineCharacterisationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepositorySyncTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileViewModelCardioPowerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/knownlocations/KnownLocationsViewModelTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/DetailedDesignParityContractTest.kt`
- **Jira**: `ATT-8999`
- **Test Description**:
  1. *1-Hz Zero-Broadcast / Zero-Cloning & Discrete Lifecycle Edge Verification (`TST-STB-020.1`, `TrackerServiceStateMachineCharacterisationTest.kt`)*:
     • *Given* `TrackerService` in `TRACKING` mode executing repeated 1-Hz `sampleAndWriteToDb()` ticks with changing sensor `MIN`/`MAX`/`AVG` values, *When* `60+` ticks execute, *Then* `mWorkoutRepository.updateExtremaValueInMemory` receives `0` calls, `0` steady-state `WORKOUT_UPDATED_INTENT` local broadcasts occur, and `recordLiveSample` / `LiveWorkoutSession` stats persist normally. Tag tests with `TST-STB-020.1`.
     • *Given* `TrackerService` transitioning `TRACKING -> PAUSED` then executing steady-state `PAUSED` ticks, followed by `PAUSED -> TRACKING`, `mLapSummaryReceiver` (`saveLap`), sport change, altitude correction, and `endWorkout()`, *When* each executes, *Then* `WORKOUT_UPDATED_INTENT` fires strictly once on the initial `PAUSED` edge, `0` times on subsequent steady-state `PAUSED` ticks (while `updateWorkoutTotalTime` runs every tick), once on resume/lap/sport/altitude edges, and `endWorkout()` emits `TRACKING_FINISHED_INTENT` without duplicate `saveLap` broadcasts.
  2. *`PeriodsRepository` Unfinished-Workout Filtering (`TST-STB-020.2`, `PeriodsRepositorySyncTest.kt`)*:
     • *Given* `workoutRepo.allWorkouts` emitting historical finished workouts plus an active `!finished` workout incrementing `activeTimeSec`, `totalTimeSec`, `totalDistance`, and `mapPolyline`, *When* `PeriodsRepository` collects `allWorkouts`, *Then* `0` `dbManager.getPeriodsByType` / `loadFromDatabase` rebuilds execute, `precalculateGroups` excludes `!finished`, `toPeriodProjectionKey()` still differentiates `finished = false` (`:282`), and flipping `finished = true` triggers period sync cleanly. Tag tests with `TST-STB-020.2`.
  3. *`AthleteProfileViewModel` & `KnownLocationsViewModel` `!finished` Guards (`TST-STB-020.3`, `AthleteProfileViewModelCardioPowerTest.kt`, `KnownLocationsViewModelTest.kt`)*:
     • *Given* `AthleteProfileViewModelCardioPowerTest` (`:265` updated with `finished = true` & distinct non-default `id`) and `KnownLocationsViewModelTest` (`:228-246` lines `232-236` & `:256-305` updated with `finished = true`), *When* `!finished` workout updates emit at high frequency vs. `finished = true` additions/updates/deletions, *Then* `!finished` emissions trigger `0` redundant `getCardioPowerDynamicsFitnessTrendSamples` / `getWorkoutTrainingLoadRecords` queries and `0` redundant `groupSportStartsByLocation` runs, while `finished = true` mutations update UI state immediately. Tag tests with `TST-STB-020.3`.
  4. *Sustained 3,600-Tick OOM-Churn & Contract Verification (`TST-STB-020.4`, `TrackerService` / `WorkoutRepository` / `PeriodsRepository` / `build/*`)*:
     • *Given* `2,200` historical workouts in `WorkoutRepository._allWorkouts` and `3,600` simulated 1-Hz active ticks (1-hour workout replay), *When* executed with downstream `PeriodsRepository` / `AthleteProfileViewModel` / `KnownLocationsViewModel` active, *Then* steady-state ticks produce `0` `_allWorkouts` list clones, `0` `reloadWorkoutData` calls, and `0` downstream historical rebuilds (`REQ-NFR-005`).
     • *Given* `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `SourceTextReadingAuditContractTest`, and `verify_requirement_governance.py`, *When* executed, *Then* `TrackerService.java <= 3,559` LoC, `WorkoutRepository.kt <= 5,117` LoC (`:1970-2650` untouched), `0` new `src/main/` test reads, `Localization Parity: N/A - no UI strings`, and governance exits `0`. Tag tests with `TST-STB-020.4`.

### TST-STB-021: **Bulk Import OOM Prevention, Zero-Split Lazy `Climbs.db` Deduplication & Cached `DateFormat` Verification Suite (ATT-9018)** [Verified]
- **Requirement(s)**: `REQ-STB-021`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/database/ClimbsDatabaseManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/LiveClimbsRepositoryTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/ClimbDetectorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/migration/TcxImportPeriodAndClusterIntegrationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/migration/StravaBulkExportImporterTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/migration/BackupRestoreViewModelFitTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/migration/BackupRestoreViewModelGoogleDriveTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/migration/AutoImportManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutClimbIngestionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutHistoricalClimbBackfillTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/database/DevicesDatabaseManagerTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/database/DevicesDatabaseManagerLastActiveTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/DetailedDesignParityContractTest.kt`
- **Jira**: `ATT-9018`
- **Test Description**:
  1. *Zero-Split Deserialization, Lazy Metadata Deduplication & Sublist Detachment (`TST-STB-021.1`, `ClimbsDatabaseManagerTest.kt`, `ClimbDetectorTest.kt`)*:
     • *Given* `path_polyline` fixtures including `"null"` altitudes, whitespace, trailing semicolons, and multi-thousand-point tracks, *When* `ClimbsDatabaseManager.deserializePathPoints` parses them, *Then* round-trip coordinates/altitudes/distances match identically without `String.split` intermediate allocations. Tag tests with `TST-STB-021.1`.
     • *Given* `Climbs.db` containing non-overlapping distant climbs, endpoint-proximity matches, and a curved/switchback corridor candidate whose `[start, end]` box alone would miss the overlapping subsegment without triangle-inequality ellipse slack, *When* `insertClimbsWithDeduplicationBatch`, `insertClimbWithDeduplication`, and `deduplicateExistingClimbs` run, *Then* distant climbs and endpoint matches never query `COLUMN_PATH_POLYLINE`, while the curved overlapping candidate lazily hydrates `COLUMN_PATH_POLYLINE` for both climbs and deduplicates accurately; verify `ClimbDetector.detectClimbs` returns detached `pathPoints` lists independent of the full input list.
  2. *`LiveClimbsRepository` List Sharing & Serialized Refresh (`TST-STB-021.2`, `LiveClimbsRepositoryTest.kt`)*:
     • *Given* `LiveClimbsRepository.refreshClimbs(null)` and `applyFormula(ClimbScoringFormula.FIETS)`, *When* climbs are loaded in free-ride mode (`activeRouteId == null`), *Then* `_allStoredClimbs.value === _allClimbs.value` (identical deduplicated list reference), no redundant `.copy(...)` allocations occur when category matches, and concurrent `refreshClimbs()` calls execute serialized. Tag tests with `TST-STB-021.2`.
  3. *Single-File Immediacy, Zero Duplicate `reloadWorkoutData` & Bulk Batch Deferral (`TST-STB-021.3`, `TcxImportPeriodAndClusterIntegrationTest.kt`, `StravaBulkExportImporterTest.kt`, `BackupRestoreViewModelFitTest.kt`, `BackupRestoreViewModelGoogleDriveTest.kt`, `AutoImportManagerTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`, `WorkoutClimbIngestionTest.kt`)*:
     • *Given* a single-file import via `LegacyImportEngine.importFromTcx`, *When* `recalculateStats` completes with `app != null`, *Then* `workoutRepo.reloadWorkoutData(workoutId)` and `WorkoutClusterRepository.refreshClusters()` execute strictly `1` time and `0` `WORKOUT_UPDATED_INTENT` broadcasts trigger a duplicate reload (`TST-MIG-023` preserved). Tag tests with `TST-STB-021.3`.
     • *Given* a `200+`-workout bulk import via `StravaBulkExportImporter.importArchive`, multi-file `BackupRestoreViewModel.importWorkoutFilesInternal`, `bulkRecoverFromDropbox`, `bulkRecoverFromGoogleDrive`, `AutoImportManager`, and `backfillHistoricalClimbs`, *When* executed end-to-end, *Then* per-workout `reloadWorkoutData` & `refreshClusters` run `0` times inside the loop, climbs still persist per workout via `WorkoutClimbIngestionCoordinator`, and post-batch `loadAllWorkouts()`, `syncPeriodsIfDiscrepancy()`, `refreshClusters()`, and conditional `LiveClimbsRepository.refreshClimbs()` (`<= 1` time) run once on completion with bounded heap (`REQ-NFR-005`).
  4. *`ThreadLocal` `DateFormat` Caching, Layering & Monolith LoC Verification (`TST-STB-021.4`, `DevicesDatabaseManagerTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`)*:
     • *Given* repeated calls to `DevicesDatabaseManager.setLastActive()` / `LastActiveDateFormatter` across threads and locale/timezone switches, *When* executed and parsed back via `DateFormat.getDateTimeInstance().parse(...)`, *Then* formatter instances are reused per `(thread, locale, timezone)`, locale/timezone updates invalidate cleanly, and parsing parity holds. Tag tests with `TST-STB-021.4`.
     • *Given* `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, and `verify_requirement_governance.py`, *When* executed, *Then* `WorkoutRepository.kt <= 4,973` LoC, `DevicesDatabaseManager.java <= 1,671` LoC, `BASELINE_ALLOWED_UI_DB_CALLERS == 22`, `BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS <= 10`, `banalservice/database/` stays at `0` `.ui.*` imports, `0` new `src/main/` test reads, `Localization Parity: N/A - no UI strings`, and governance exits `0`.

### TST-PRO-133: **Evasion-Resistant Source-Text Reading Audit, Bytecode Cleanliness & `Recycle` Lint Baseline Remediation Suite (ATT-8199)** [Verified]
- **Requirement(s)**: `REQ-PRO-133`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/RepositoryServiceCleanlinessContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemContextContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `app/lint-baseline.xml`, `app/build.gradle`, `tools/check_static_analysis_baselines.py`, `tools/test_check_static_analysis_baselines.py`
- **Jira**: `ATT-8199`
- **Test Description**:
  1. *Evasion-Resistant Scanner & Synthetic Tripwire Matrix (`TST-PRO-133.1`, `SourceTextReadingAuditContractTest.kt`)*:
     • *Given* synthetic test snippets combining concatenation (`"src" + "/main/"`), Kotlin templates (`"$dir/main"`), `listOf("app", "src", "main").joinToString(...)`, `Paths.get`/`Path.of`/`File(...).resolve(...)`, multiline strings (`"""..."""`), `StringBuilder`, and read APIs (`readText`, `readLines`, `readString`, `readAllLines`, `Files.lines`, `readAllBytes`, `useLines`, `bufferedReader`, `newBufferedReader`, `FileReader`, `Scanner`, `InputStreamReader`, `FileInputStream`), *When* the `SourceTextReadingAuditContractTest` scanner evaluates them and the live `app/src/test/java/` tree, *Then* every evasion pattern triggers detection while `JavaCoreMigrationStrategyContractTest`, `SystemArchitectureDesignContractTest`, non-`src/main` I/O tests, `LEGITIMATE_GOVERNANCE_GUARDS` (`22`), and `app/source-reading-baseline.txt` (`105`) incur `0` false positives. Tag tests with `TST-PRO-133.1`.
  2. *Bytecode & Merged-Manifest Migration Verification (`TST-PRO-133.2`, `RepositoryServiceCleanlinessContractTest.kt`, `SystemContextContractTest.kt`)*:
     • *Given* `RepositoryServiceCleanlinessContractTest` migrated to JVM `.class` bytecode/constant-pool & reflection inspection (`TrackerService`, `BANALService`, `DeviceManager`) and `SystemContextContractTest` migrated off raw `AndroidManifest.xml` `.readText()`, *When* both suites and `SourceTextReadingAuditContractTest` run, *Then* all cleanliness and manifest grounding assertions pass with `0` `app/src/main/` file reads. Tag tests with `TST-PRO-133.2`.
  3. *`Recycle` Leak Verification, `lint-baseline.xml` Pruning & Conditional `'Range'` Check (`TST-PRO-133.3`, `:app:lintDebug`, `app/lint-baseline.xml`, `app/build.gradle`, `ReleaseCiAndLintConfigContractTest.kt`)*:
     • *Given* `:app:lintDebug` executed after verifying `@CursorProvider` returns (`DevicesDatabaseManager.java:885`, `PebbleDatabaseManager.java:83`) and any remaining resource sites, *When* `app/lint-baseline.xml` is pruned and `'Range'` suppression is evaluated, *Then* `:app:lintDebug` reports `0` active `Recycle` leaks, `app/lint-baseline.xml` contains `0` `<issue id="Recycle">` entries (`<= 216` total issues), and `'Range'` in `app/build.gradle:111` is either re-enabled (with `ReleaseCiAndLintConfigContractTest.kt:135,147` updated) or retained with a documented burn-down ratchet if out-of-scope legacy `Range` hits remain. Tag tests with `TST-PRO-133.3`.
  4. *Monotonic Baseline Ratchet & Zero-`Recycle` CI Enforcement (`TST-PRO-133.4`, `tools/test_check_static_analysis_baselines.py`, `ReleaseCiAndLintConfigContractTest.kt`)*:
     • *Given* tightened `DEFAULT_LINT_CEILING <= 216` and an explicit `<issue id="Recycle">` prohibition in `tools/check_static_analysis_baselines.py` + `ReleaseCiAndLintConfigContractTest.kt`, *When* `python3 -m unittest tools/test_check_static_analysis_baselines.py` and `:app:testDebugUnitTest --tests "*.ReleaseCiAndLintConfigContractTest"` execute against live and synthetic inflated/Recycle-containing baseline fixtures, *Then* live baselines pass `exit 0` and any baseline count increase or `Recycle` entry fails deterministically (`Localization Parity: N/A - no UI strings`). Tag tests with `TST-PRO-133.4`.

### TST-PRO-134: **qa-audit Merged-Only Sampling, SUP.9 Non-Code Exemption, Plan Variant & Verifier Parity Suite (ATT-9071)** [Verified]
- **Requirement(s)**: `REQ-PRO-134`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Component**: `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, `tools/test_jira_accounts.py` (`TestSup9ProblemResolution.test_tst_pro_134_1_and_2_qa_audit_merged_only_and_zero_wip_fallback`, `TestSup9ProblemResolution.test_tst_pro_134_3_and_4_sup9_non_code_exemption_and_impl_plan_variant`), `tools/test_verify_requirement_governance.py` (`TestGrandfatheredSysreqsRemoved.test_scenario_88_tst_pro_134_5_qa_audit_verifier_zero_and_single_merged`), `tools/hoechstmass/tools/test_hoechstmass_tools.py` (`TestHoechstmassPostStage6MergeAndBounceParity.test_hoechstmass_qa_audit_tst_pro_134_parity_and_verifier`)
- **Jira**: `ATT-9071`
- **Test Description**:
  1. *Merged-Only Sampling & Zero WIP Fallback (`TST-PRO-134.1`, `TST-PRO-134.2`, `tools/test_jira_accounts.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`)*:
     • *Given* mocked Jira sprints mixing `Final Review (Human)` with `Final Review (Agent)` and `Implementation`/`Analysis` WIP tickets (plus `1` merged + `2` WIP and `0` merged + `2` WIP fixtures), *When* `qa_audit()` executes offline (`Rule 5`), *Then* `"final review (agent)"` and WIP tickets are excluded, `min_sample`/`total_tickets` reflect `len(completed_parents)`, and `0`-merged sprints emit a `COMPLIANT` `N/A (0 merged tickets in sprint)` report with `0` CA creations. Tag tests with `TST-PRO-134.1` and `TST-PRO-134.2`.
  2. *SUP.9 Non-Code Resolution Exemption & `labels` Query Parity (`TST-PRO-134.3`, `tools/test_jira_accounts.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`)*:
     • *Given* Jira issue query inspection and mocked merged tickets carrying `resolution-duplicate`, `resolution-rejected`, or `resolution-cannot-reproduce` with `0` commits/subtasks/deliverables, *When* `qa_audit()` executes, *Then* Jira queries include `labels` (and `description` in Höchstmaß), code checks record `N/A (SUP.9 non-code resolution)` with PO provenance verified, and `0` non-compliances or CA tickets are created. Tag tests with `TST-PRO-134.3`.
  3. *Plan Filename Variant Support (`TST-PRO-134.4`, `tools/test_jira_accounts.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`)*:
     • *Given* merged tickets with `docs/engineering/plans/<KEY>_plan.md` and `docs/engineering/plans/<KEY>_impl_plan.md`, *When* `qa_audit()` runs Lifecycle Deliverables checks, *Then* both variants pass. Tag tests with `TST-PRO-134.4`.
  4. *Governance Verifier Compatibility (`TST-PRO-134.5`, `tools/test_verify_requirement_governance.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`)*:
     • *Given* `N/A (0 merged tickets in sprint)` and `1 / 1` low-completion QA audit markdown fixtures alongside under-sampled `N >= 2` fixtures, *When* `_validate_single_qa_audit()` runs, *Then* valid low/zero-merged audits pass while under-sampled `N >= 2` audits still fail (`Localization Parity: N/A - Python tooling only`). Tag tests with `TST-PRO-134.5`.

### TST-PRO-135: **Weekly & Pre-Release Multi-OS and 9-Language Emulator Sweep Suite (ATT-8222, ATT-9319, ATT-9743, ATT-10130)** [Verified]
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-PRO-135` (`REQ-PRO-135.1`–`REQ-PRO-135.7`)
- **Component**: `tools/agent_emulator.py`, `tools/run_multi_os_emulator_sweep.py`, `tools/auto_gate.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/test_agent_emulator.py`, `tools/test_run_multi_os_emulator_sweep.py`, `tools/test_auto_gate.py`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, `app/src/androidTest/`, `app/src/test/java/com/atrainingtracker/trainingtracker/Api26To30PermissionBoundaryMatrixTest.kt`, `docs/management/qa_plan.md`, `docs/management/cm_plan.md`, `.agents/skills/release-manager/SKILL.md`
- **Jira**: `ATT-8222`, `ATT-9319`, `ATT-9743`, `ATT-10130`
- **Test Description**:
  1. *Serial Multi-OS, `--test-apk`, Multi-Screen/Dark-Mode Sweep Plan (`>= 28` States), Pre-Test Hygiene & API-Aware Locale Execution (`TST-PRO-135.1`, `tools/test_agent_emulator.py`, `tools/test_run_multi_os_emulator_sweep.py`)*:
     • *Given* mocked `avdmanager`/`emulator`/`adb` subprocesses across `3+` AVDs (including API < 33 `Pixel_5_Android_12` and API >= 33 `Pixel_8_Android_15`/`Pixel_7_Android_36`), `--apk`, `--test-apk`, all `9` locales (`en..pt`), and fail-closed multi-screen stress definitions modeling real `AppNavigationDrawer` collapsible `Settings` group expansion, localized `en`/`de`/`pl`/`ja` drawer labels (`Workouts`, `Periods`, `Fitness & Physiology` -> `Measure Morning HRV`, `Expert Settings`, `Display`/`Ekran`/`画面`, `Training Zones`), scrolled cards, and Dark mode, *When* `build_multi_screen_sweep_plan()`, `prepare_emulator_pre_test_hygiene()`, `execute_multi_screen_sweep_steps()`, and `run_sweep()` execute, *Then* pre-test hygiene runs `pm clear` + `configure_app` + ANR dialog dismissal strictly on `emulator-*`, missing drawer/CTA labels fail closed (`passed == False`, `nav_matched == False`), `--apk` & `--test-apk` install sequentially, `set_app_locale()` uses `cmd locale set-app-locales`/`get-app-locales` on API >= 33 and `adb root` (`uid=0`) + `persist.sys.locale` + `system_locales` + runtime restart + `am force-stop` on API < 33, `am instrument` passes with `OK (`, `am start -W` brings App UI to foreground prior to non-empty non-launcher `uiautomator dump` + non-empty PNG `screencap`, planned/captured sweep states reach `>= 28`, `adb emu kill` runs in `finally` on failure, and `YYYY-MM-DD_sweep.md` is written cleanly. Tag with `TST-PRO-135.1`.
  2. *Physical-Device Refusal, Fail-Closed ADB/Instrument/Launcher & Logcat/Bounds Defect Detection (`TST-PRO-135.2`, `tools/test_run_multi_os_emulator_sweep.py`, `tools/test_agent_emulator.py`)*:
     • *Given* physical serial `66020DLCR002FL`, failing `adb install`, failing `am instrument` (`returncode != 0`, `FAILURES!!!`, `INSTRUMENTATION_FAILED`, or missing `OK (`), launcher/empty `uiautomator` XML (`nexuslauncher` / `launcher3` / `""`), failed PNG `screencap`, synthetic `logcat` errors, and clipped/overlapping XML bounds, *When* offline helpers/probes execute, *Then* physical serial raises `RuntimeError` (including `prepare_emulator_pre_test_hygiene` and `set_night_mode`), failed install/instrument/launcher/empty-XML/missing-PNG fail closed (`passed == False` / raises `RuntimeError`), and defect parsers flag every crash and layout defect cleanly. Tag with `TST-PRO-135.2`.
  3. *Governance Directory Allow-List & CM Registration (`TST-PRO-135.3`, `tools/test_verify_requirement_governance.py`)*:
     • *Given* `"emulator_sweeps"` under `docs/engineering/` and `docs/management/cm_plan.md`, *When* `verify_engineering_directory_structure()` runs, *Then* `emulator_sweeps` passes without error. Tag with `TST-PRO-135.3`.
  4. *Weekly Cadence, 4-Pillar `ensure_weekly_reviews()`, Sweep Protocol Template, QA Plan & Release Gate (`TST-PRO-135.4`, `tools/test_jira_accounts.py`, `tools/test_jira_util.py`, ATT-9567, ATT-10089, ATT-10130)*:
     • *Given* offline mocked Jira API responses, `docs/engineering/emulator_sweeps/` fixtures (`empty`, `>= 5 days` with `develop` commits vs fresh `4 days < 5d`), and updated `test_ensure_weekly_reviews_coordinates_both_pillars`, *When* `is_weekly_emulator_sweep_overdue()`, `ensure_weekly_emulator_sweep_ticket()`, and `ensure_weekly_reviews()` execute, *Then* overdue sweeps check local overdue first and create deduplicated `rank_top=True` tickets under `ATT-232` whose protocol includes pre-test hygiene, `>= 28`-state multi-screen/dark-mode sweep, API 26–30 boundary check, and `auto_gate.py --write-bundle --android-test-results-dir`, and `qa_plan.md` + `release-manager/SKILL.md` currency gate checks pass (`Localization Parity: N/A - no UI strings`). Tag with `TST-PRO-135.4`.
  5. *Instrumented Click-Through & Local `emulator-5554` Smoke Execution (`TST-PRO-135.5`, `app/src/androidTest/` & `tools/run_multi_os_emulator_sweep.py`)*:
     • *Given* `MultiLocaleUiSweepAndroidTest.kt` and a booted local `emulator-5554` AVD (`REQ-TST-004`, never physical `66020DLCR002FL`), *When* `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest` and a targeted smoke run of `run_multi_os_emulator_sweep.py` with `--apk` and `--test-apk` execute against `emulator-5554` (explicitly scrolling scrollable screens such as `MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc. when inspecting `de`/`pl`/`es`/`fr`/`pt` per `ATT-9743`), *Then* `am instrument` passes with `OK (`, `uiautomator dump` confirms target app package UI (not launcher), and captured PNG screenshots render active App UI including below-the-fold chip/button rows without mid-word orphan breaks. Tag with `TST-PRO-135.5`.
  6. *API 26–30 (`minSdk 26`) AVD Inspection & Robolectric Boundary Matrix (`TST-PRO-135.6`, `tools/test_agent_emulator.py`, `Api26To30PermissionBoundaryMatrixTest`)*:
     • *Given* installed AVD/system-image directory fixtures (with and without API 26–30) and Robolectric matrix across `SDK_INT` `26, 28, 30, 31, 34`, *When* `inspect_api_26_30_coverage()` and `Api26To30PermissionBoundaryMatrixTest` run, *Then* missing API 26–30 AVDs trigger the Robolectric fallback matrix cleanly while API 28/30 AVDs are prioritized when present, and `checkAreAllPermissionsGranted()`, `isStepPermissionGranted()`, `checkHasBackgroundLocationPermission()`, and `PolarSearchPreScanCoordinator` enforce Android 8–11 vs Android 12+ permission/runtime boundaries accurately. Tag with `TST-PRO-135.6`.
  7. *Hashed `connectedDebugAndroidTest` JUnit Evidence Ingestion (`TST-PRO-135.7`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`)*:
     • *Given* sample `connected/**.xml` suites (pass, fail, and stale pre-`HEAD` files) via `--android-test-results-dir` or automatic post-`HEAD` `app/build/outputs/androidTest-results/connected/` discovery alongside JVM-only bundles without connected XMLs, *When* `auto_gate.py --write-bundle` and `verify_ticket_evidence_bundle()` run, *Then* pre-`HEAD` connected XMLs are ignored, post-`HEAD` or explicit connected suites are SHA-256 hashed into `android_test_junit_summary.json` and unified `junit_summary.json` + `manifest.json`, failed connected XMLs fail the gate, tampered or missing `android_test_junit_summary.json` (including `summary["connected_android_test_summary"]`-only claims) fail verification, and normal JVM-only bundles remain identical when no connected results exist. Tag with `TST-PRO-135.7`.

### TST-STB-022: **Headless Debug Heap Watchdog, Backup Exclusions & Device Hygiene Verification Suite (ATT-9352)** [Verified]
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-022` (`REQ-STB-022.1`–`REQ-STB-022.4`)
- **Component**: `DebugHeapWatchdogTest.kt`, `TrackerServiceHeapWatchdogTest.kt`, `TrackerServiceStateMachineCharacterisationTest.kt`, `BackupRulesXmlValidationTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `SourceTextReadingAuditContractTest.kt`, `tools/verify_skills.py`, `tools/test_agent_emulator.py`
- **Jira**: `ATT-9352`
- **Test Description**:
  1. *Release-Build Zero-Overhead No-Op & Headless Guard (`TST-STB-022.1`, `DebugHeapWatchdogTest.kt`, `TrackerServiceHeapWatchdogTest.kt`)*:
     • *Given* `isDebug = false` (`BuildConfig.DEBUG == false`), *When* `DebugHeapWatchdog` start/tick/stop methods or `TrackerService` watchdog hooks execute, *Then* zero background executors are allocated, zero files or directories (`debug_heap`/`debug_hprof`) are created, zero notifications/UI/strings are emitted, and `TrackerService.java <= 3,559` LoC holds (`ArchitectureConformanceContractTest`). Tag with `TST-STB-022.1`.
  2. *Periodic 30 s CSV Telemetry & Latest-20 Pruning (`TST-STB-022.2`, `DebugHeapWatchdogTest.kt`, `TrackerServiceHeapWatchdogTest.kt`)*:
     • *Given* `isDebug = true` and simulated ticks across `30 s` intervals (plus deferred `mBaseFileName` on `RESUME_SERVICE_RECREATION`), *When* `DebugHeapWatchdog` runs on its background executor, *Then* `files/debug_heap/<fileBaseName>.heap.csv` appends header + `timestamp,elapsedSec,javaUsedMb,javaMaxMb,javaPct,nativeAllocatedMb,activeSensorCount` rows every `30 s` cleanly off UI/`mDbExecutor` threads, and creating `21+` `.heap.csv` files auto-prunes oldest logs to `<= 20`. Tag with `TST-STB-022.2`.
  3. *One-Shot `.hprof` Capture, Consecutive-Check Debounce, Disk Guard, Exception Shielding & Latest-2 Pruning (`TST-STB-022.3`, `DebugHeapWatchdogTest.kt`)*:
     • *Given* injected memory/disk/dumper doubles under: (a) transient single `>= 70%` spike, (b) `2` consecutive `>= 70%` checks with `>= 1 GB` free space, (c) additional high-water checks in the same session or after `RESUME_SERVICE_RECREATION` with an existing `<fileBaseName>_*.hprof`, (d) `< 1 GB` free space, (e) dumper throwing `RuntimeException` / `OutOfMemoryError`, and (f) `> 2` `.hprof` files in `files/debug_hprof/`, *When* evaluated, *Then* transient spikes do NOT dump, sustained checks dump exactly `1` `<fileBaseName>_<usedMb>MB.hprof`, restarts do not re-dump, low disk skips safely, `Throwable` is caught without crashing tracking, and `files/debug_hprof/` retains at most `2` newest `.hprof` files. Tag with `TST-STB-022.3`.
  4. *Backup Exclusion XMLs, Agent Hygiene Rules & Emulator Live Smoke (`TST-STB-022.4`, `BackupRulesXmlValidationTest.kt`, `tools/verify_skills.py`, `tools/test_*.py`, `emulator-5554`)*:
     • *Given* `data_extraction_rules.xml`, `full_backup_content.xml`, `.agents/rules/aspice_governance.md`, and `.agents/skills/sprint-planner/SKILL.md`, *When* `BackupRulesXmlValidationTest`, `verify_skills.py`, `test_agent_emulator.py`, `test_jira_accounts.py`, and a live `emulator-5554` tracking smoke check execute, *Then* both backup XMLs exclude `debug_heap` and `debug_hprof` (preserving `auth_credentials_prefs.xml`), rules/skills document Pixel 10 inspect/Bug-file/delete hygiene, and `emulator-5554` creates `<fileBaseName>.heap.csv` cleanly (`Localization Parity: N/A - no UI strings`). Tag with `TST-STB-022.4`.

### TST-STB-023: **Dual Polar Live-IMU & ATT Fused Bounded-Heap / Drop-Oldest Backpressure Suite (`ATT-9343`)** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Requirement(s)**: `REQ-STB-023` (`REQ-STB-023.1`–`REQ-STB-023.5`)
- **Component**: `SpeedAndLocationDevice_ATTFused.kt`, `UnicycleOdometryEkf.kt`, `PolarOfflineGattCoordinator.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarRawTelemetryRecorder.kt`, `RawTelemetryRow.kt`, `UnicycleOdometryEkfTest.kt`, `SpeedAndLocationDevice_ATTFusedTest.kt`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarRawTelemetryRecorderTest.kt`, `PolarPmdStreamCoordinatorTest.kt`, `PolarDualImuBoundedHeapStressTest.kt`
- **Jira**: `ATT-9343`
- **Test Description**:
  1. *Zero Live EKF Snapshot Leak, Bounded `UnicycleOdometryEkf` Ring & Throttled `setLastActive()` (`TST-STB-023.1`, `UnicycleOdometryEkfTest`, `SpeedAndLocationDevice_ATTFusedTest`)*:
     • *Given* `SpeedAndLocationDevice_ATTFused` receiving `60 min` of `50 Hz` gyro + `1 Hz` GNSS updates (`180,000` predicts) and a standalone `UnicycleOdometryEkf(recordSnapshots = true)` receiving `> 4,096` predicts, *When* executed, *Then* `device.ekf.getSnapshots()` remains empty (`0`), `setLastActive()` DB updates are throttled to `>= 5,000 ms`, and the snapshot-recording EKF caps `getSnapshots().size` at `MAX_SNAPSHOTS` (`4096`) retaining newest entries while preserving `@JvmOverloads` & small-run snapshot tests. Tag with `TST-STB-023.1`.
  2. *Polar SDK `BleLogger` Hex Churn Elimination (`TST-STB-023.2`, `PolarOfflineGattCoordinatorCoexistenceTest`)*:
     • *Given* `PolarOfflineGattCoordinator.acquirePolarApi()` creating a new shared `PolarBleApi` singleton, *When* acquired, *Then* `BleLogger.setLoggerInterface(null)` is invoked once per newly created singleton (preventing `BleLogger.d_hex` hex serialization & mutex contention) while preserving ref-counting and `ATT-9175` offline yield. Tag with `TST-STB-023.2`.
  3. *`DROP_OLDEST` Backpressure, `onUndeliveredElement` Drop Accounting, Zero-`String.format` CSV & Scope Teardown (`TST-STB-023.3`, `PolarRawTelemetryRecorderTest`, `PolarPmdStreamCoordinatorTest`)*:
     • *Given* `PolarRawTelemetryRecorder` receiving `> 8,192` rows while drain is stalled and `PolarPmdStreamCoordinator` under slow downstream collection (`> 64` bursts), *When* executed, *Then* `DROP_OLDEST` retains newest frames, `getDroppedFrameCount()` matches exact evicted count via `onUndeliveredElement`, `RawTelemetryRow.appendCsvLine()` matches `toCsvLine()` byte-for-byte across ACC/GYRO/HR/RR edge cases, `stop()` cancels the internal `CoroutineScope`, and `ATT-9161` recovery remains intact. Tag with `TST-STB-023.3`.
  4. *60-Min Dual Polar Live-IMU Stress & Architecture Contracts (`TST-STB-023.4`, `PolarDualImuBoundedHeapStressTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`)*:
     • *Given* `60 min` simulated dual Polar streaming (`200 Hz` H10 ACC + `52 Hz` Verity ACC/GYRO + `1 Hz` PPI + `PolarRawTelemetryRecorder` + `HrvRollingEngine`), *When* replayed end-to-end, *Then* retained estimator/HRV/recorder footprint stays strictly flat/bounded without OOM, `SpeedAndLocationDevice_ATTFused.kt <= 1,500` LoC, `PolarOnlineStreamingBridge.kt <= 1,500` LoC, and `InterfaceSignatureDriftContractTest` passes (`Localization Parity: N/A - no UI strings`). Tag with `TST-STB-023.4`.

### TST-STB-024: **PebbleService Unsupported-Host Teardown & PebbleView.db Connection Closure Verification Suite (ATT-9244)** [Verified]
- **Requirement(s)**: `REQ-STB-024`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/LegacyPackageDecommissioningTest.kt` (Pebble subsystem & `PebbleView.db` fully decommissioned in `ATT-8130`), `app/src/test/java/com/atrainingtracker/architecture/LifecycleServiceReceiverSafetyAuditTest.kt`, `app/src/test/java/com/atrainingtracker/architecture/TryWithResourcesCursorAuditTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/LegacyPackageDecommissioningTest.kt::LegacyPackageDecommissioningTest::testDecommissionedScreensHelpersOpenCsvAndPebble_absentFromClasspath_TST_UI_2802_1` (`ATT-8130`)
- **Jira**: `ATT-9244`
- **Test Description**:
  1. *Unsupported-Host Immediate Exit & Crash-Free `onDestroy()` (`TST-STB-024.1`, `PebbleServiceLifecycleTest.kt`)*:
     • *Given* a Robolectric `PebbleService` instance where `PebbleKit.areAppMessagesSupported` returns `false`, *When* `onCreate()`, `onStartCommand(...)`, and `onDestroy()` execute, *Then* `stopSelf()` is triggered, `onStartCommand` returns `Service.START_NOT_STICKY`, `BANALService` is never bound, `mUpdatePebbleReceiver` / base / PebbleKit receivers are never registered, `PebbleView.db` is never opened, and `onDestroy()` completes without throwing `IllegalArgumentException` (including mid-session support loss inside `startPebbleWatchApp()`). Tag tests with `TST-STB-024.1`.
  2. *Supported-Host Lifecycle, Singleton `updateSensorTypeList()`, `mRows` Parity & Teardown Reset (`TST-STB-024.2`, `PebbleServiceLifecycleTest.kt`)*:
     • *Given* a Robolectric `PebbleService` instance where `PebbleKit.areAppMessagesSupported` returns `true` and `PebbleView.db` contains configured rows, *When* `onCreate()`, `onStartCommand(...)`, `updateSensorTypeList()`, `stopPebbleWatchApp()`, and `onDestroy()` execute, *Then* `onStartCommand` returns `Service.START_STICKY`, `mSensorTypeList` & `mRows` populate via `PebbleDatabaseManager.getSensorTypeList(mViewId)` without raw `PebbleDbHelper` leaks, `stopPebbleWatchApp()` resets `mReceiversRegistered = false` (and skips `closeAppOnPebble()` when unregistered), and `onDestroy()` unbinds, unregisters, and invokes `PebbleDatabaseManager.closeIfInitialized()`. Tag tests with `TST-STB-024.2`.
  3. *`PebbleDatabaseManager` Clean Closure & Transparent Reopen (`TST-STB-024.3`, `PebbleDatabaseManagerTest.kt`)*:
     • *Given* real Robolectric SQLite `PebbleView.db` initialized via `PebbleDatabaseManager.getInstance(context)`, *When* `close()` / `closeIfInitialized()` runs and subsequently `ConfigPebbleViews*` callers (`getName()`, `getSensorTypeList()`, `getFirstViewId()`) query the manager, *Then* open `SQLiteDatabase` handles are closed (`isOpen == false`), subsequent queries transparently reopen `PebbleView.db` via `isOpen()` check without `IllegalStateException`, and final `close()` leaves zero open handles. Tag tests with `TST-STB-024.3`.
  4. *Architecture & Static Contract Parity (`TST-STB-024.4`, `LifecycleServiceReceiverSafetyAuditTest.kt`, `TryWithResourcesCursorAuditTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • *Given* `LifecycleServiceReceiverSafetyAuditTest`, `TryWithResourcesCursorAuditTest`, `ArchitectureConformanceContractTest`, and `verify_requirement_governance.py`, *When* executed, *Then* `0` unshielded `startService`/`unregisterReceiver` calls exist, `0` unclosed `Cursor` leaks exist in `smartwatch/pebble/`, `TrainingApplication.java` remains `<= 2,135` LoC, `Localization Parity: N/A - no UI strings`, and governance exits `0`. Tag tests with `TST-STB-024.4`.

### TST-STB-025: **Mid-Workout Crash-Recovery Lap Continuity, Polar Raw `.tmp` Salvage, and Barometer Reset ERTS Resilience Suite (`ATT-9344`)** [Verified]
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Requirement(s)**: `REQ-STB-025` (`REQ-STB-025.1`–`REQ-STB-025.4`)
- **Component**: `MyAccumulatorSensor.java`, `WorkoutRepository.kt`, `TrackerService.java`, `BANALService.java`, `PolarRawSidecarRecovery.kt`, `PolarRawTelemetryRecorder.kt`, `RawSensorFileExporter.kt`, `AltitudeFromPressureDevice.java`, `AltitudeAndSlopeDevice_ATTFused.kt`, `KinematicAltitudeSlopeEkf.kt`, `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `MyAccumulatorSensorTest.kt`, `TrackerServiceCrashRecoveryCharacterisationTest.kt`, `PolarRawTelemetryRecorderTest.kt`, `RawSensorFileExporterTest.kt`, `AltitudeFromPressureDeviceTest.kt`, `AltitudeAndSlopeDevice_ATTFusedTest.kt`, `ErtsPostWorkoutRecomputerTest.kt`, `ExtendedRtsAltitudeSlopeSmootherTest.kt`
- **Jira**: `ATT-9344`
- **Test Description**:
  1. *Seamless `LAP_NR` Continuity Across Crash & User Resume (`TST-STB-025.1`, `MyAccumulatorSensorTest`, `TrackerServiceCrashRecoveryCharacterisationTest`)*:
     • *Given* `MyIntegerAccumulatorSensor(SensorType.LAP_NR, zeroValue = 1)` and `TrackerService.applyResumedState()` for both `RESUME_SERVICE_RECREATION` and `RESUME_BY_USER`, *When* restored with `lapNr = 1`, `lapNr = 3`, or clamped `lapNr = 0`, *Then* `getValue()` equals exact `1`/`3`/`1` (never `2`/`4`), subsequent `newLap()` increments to `2`/`4`, `reset()` returns `1`, and `zeroValue == 0` accumulators remain unchanged. Tag with `TST-STB-025.1`.
  2. *Truncated `.polar_raw.csv.gz.tmp` Salvage, Resume & Export Fallback (`TST-STB-025.2`, `PolarRawTelemetryRecorderTest`, `RawSensorFileExporterTest`)*:
     • *Given* a crash-truncated `.polar_raw.csv.gz.tmp` (chopped mid-deflate stream with incomplete final line), *When* `resumeOrStartActiveSession()` salvages pre-crash rows, appends post-crash rows, and `stop()` runs (or `RawSensorFileExporter.doExport()` encounters an abandoned `.tmp`), *Then* a valid `.polar_raw.csv.gz` is produced containing preserved `# metadata:` + all complete pre-crash rows + post-crash rows (partial trailing line dropped via `RawTelemetryRow.fromCsvLine`) readable by `PolarRawTelemetryReader`, and corrupt/empty `.tmp` leaves zero orphans. Tag with `TST-STB-025.2`.
  3. *Silent Live Barometer Re-Anchoring on Resume (`TST-STB-025.3`, `AltitudeFromPressureDeviceTest`, `AltitudeAndSlopeDevice_ATTFusedTest`)*:
     • *Given* restarted `AltitudeFromPressureDevice` (both before and after first `TYPE_PRESSURE` event) and `AltitudeAndSlopeDevice_ATTFused` re-anchored via `lastAltitudeM = 430.6 m` while raw ISA pressure reads `450.8 m`, *When* pressure arrives, *Then* both publish `~430.6 m` without `+20.2 m` step, zero `ALTITUDE_CORRECTION_INTENT` broadcast is emitted, and ascent/descent accumulators do not jump. Tag with `TST-STB-025.3`.
  4. *Pre-Slew Sustained Barometer Step Detection, ERTS Re-Anchor & LoC Contracts (`TST-STB-025.4`, `ErtsPostWorkoutRecomputerTest`, `ExtendedRtsAltitudeSlopeSmootherTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`)*:
     • *Given* a raw barometer series containing a sustained `+20.2 m` reset step at `t = 920` (across a `4 s` restart gap), *When* `ErtsPostWorkoutRecomputer.resolveCarriageModesAndFilterBaro()` and `ExtendedRtsAltitudeSlopeSmoother.smooth()` execute, *Then* `|slopePercent| < 5%` across `t = 915..945` (zero `+35%` spike), transient 2-sample `+25 m` pocket spikes stay rejected (`REQ-TRK-057.1`), genuine `10%` climbs remain unattenuated (`REQ-FIL-033.2`), and `TrackerService.java <= 3,559` LoC & `WorkoutRepository.kt <= 5,117` LoC hold (`Localization Parity: N/A - no UI strings`). Tag with `TST-STB-025.4`.

---

### TST-STB-026: **`ANTBikePowerDevice.onNewCalculatedWheelSpeed` Null Guard & Standstill Pace Verification (`ATT-6176`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-STB-026` (`REQ-STB-026.1`, `REQ-STB-026.2`)
- **Component**: `ANTBikePowerDevice.java`
- **Jira**: `ATT-6176`
- **Test Type**: Unit
- **Verification Method**: Unit
- **Test Description**:
  1. *Null Callback Early-Return Before Sensor/DB Creation (`TST-STB-026.1` — `ANTBikePowerDeviceTest.testANTBikePower_nullCalculatedWheelSpeed_returnsWithoutCreatingSensorsOrMutatingDb`)*:
     - Capture `CalculatedWheelSpeedReceiver` via `mockPcc.subscribeCalculatedWheelSpeedEvent(...)`; invoke `onNewCalculatedWheelSpeed(..., null)` on a freshly subscribed `TestANTBikePowerDevice`. Verify zero exceptions, `getSpeedSensor() == null`, `getPaceSensor() == null`, and `mockDevicesDb.putBikePowerSensorFlags(...)` is never called (`verify(exactly = 0)`).
  2. *Standstill `null` Pace, Finite Positive Pace & `SPEED_THRESHOLD` Decay (`TST-STB-026.2` — `ANTBikePowerDeviceTest.testANTBikePower_initialZeroWheelSpeed_setsZeroSpeedAndNullPace`, `testANTBikePower_positiveWheelSpeed_computesMetersPerSecondAndFinitePace`, `testANTBikePower_zeroWheelSpeedAfterMotion_decaysPaceToNullAtThreshold`)*:
     - Invoke `onNewCalculatedWheelSpeed(..., BigDecimal.ZERO)` initially; verify `getSpeedSensor()?.value == 0.0` and `getPaceSensor()?.value == null` (never `Double.POSITIVE_INFINITY`).
     - Invoke `onNewCalculatedWheelSpeed(..., BigDecimal("36.0"))` (`10.0 m/s`); verify `getSpeedSensor()?.value == 10.0` and `getPaceSensor()?.value == 0.1` (finite `1.0 / 10.0`).
     - Deliver `8` (`SPEED_THRESHOLD`) consecutive `BigDecimal.ZERO` updates; verify `getSpeedSensor()?.value == 0.0` and `getPaceSensor()?.value == null` (never `Double.POSITIVE_INFINITY`).
  3. *Architecture Contract & Parity (`TST-STB-026.3` — `ArchitectureConformanceContractTest`)*:
     - Run `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.ant_plus.ANTBikePowerDeviceTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"` (`ANTBikePowerDevice.java <= 1,500` LoC); confirm `0` string edits (`Localization Parity: N/A`).

---

### TST-PRO-136: **Weekly Full Test Suite 4th Pillar & Tiered Weekly Cadence Verification Suite (`ATT-9567`, `ATT-10089`)** [Verified]
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-136` (`REQ-PRO-136.1`–`REQ-PRO-136.3`)
- **Component**: `tools/jira_util.py`, `tools/test_jira_accounts.py`, `.agents/skills/release-manager/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/rules/aspice_governance.md`, `docs/management/qa_plan.md`
- **Jira**: `ATT-9567`, `ATT-10089`
- **Test Description**:
  1. *3-Day Code Review & 5-Day Pillar Threshold Overdue Parsing (`TST-PRO-136.1`, `tools/test_jira_accounts.py`: `test_tst_pro_136_1_is_weekly_full_test_suite_overdue`, `test_is_weekly_review_overdue`, `test_is_weekly_aspice_audit_overdue`, `test_is_weekly_qa_sample_overdue`, `test_tst_pro_135_4_weekly_emulator_sweep_cadence_and_gate_docs`)*:
     • *Given* isolated temporary `docs/engineering/` fixtures for missing/empty dirs, fresh `2`-day Code Review and `4`-day artifacts (`weekly_YYYY_KWww.md` with embedded ISO `Timestamp`, `weekly_YYYY-MM-DD.md`, audit/sweep/QA files), and stale `3+`-day Code Review and `5+`-day artifacts (`weekly_YYYY_KWww.{md,json}` with stale UTC ISO timestamp despite fresh filesystem mtime), *When* `is_weekly_review_overdue()` runs with default `days_threshold=3` and the remaining overdue checks run with default `days_threshold=5`, *Then* day-2 Code Review and day-4 pillar artifacts return `False` while day-3+ Code Review and day-5+ pillar artifacts return `True` (gated by `has_new_commits_fn` for emulator sweep and full test suite). Tag with `TST-PRO-136.1`.
  2. *Overdue-First Jira Deduplication, 4th Pillar Ticket Creation & 4-Pillar Coordination (`TST-PRO-136.2`, `tools/test_jira_accounts.py`: `test_tst_pro_136_2_ensure_weekly_full_test_suite_ticket_overdue_first_and_dedup`, `test_ensure_weekly_reviews_coordinates_both_pillars`)*:
     • *Given* mocked `get_config`, `paged_jql_search`, and `create_issue`, *When* any of the 4 `ensure_weekly_*_ticket()` helpers is called while not overdue, *Then* `paged_jql_search` and `create_issue` are NOT called and `None` is returned; *When* `ensure_weekly_full_test_suite_ticket()` is overdue with no open ticket, *Then* it creates a `Verbesserung` under `ATT-232` (`add_to_sprint=False`, `rank_top=True`, `points=3.0`, `priority="High"`, labels `["process", "verification", "weekly-test-suite", "weekly-review", "tier-c"]`, canonical KW checklist); *When* an open `weekly-test-suite` ticket exists, *Then* it returns the open key without duplicating; and `ensure_weekly_reviews()` returns all 4 pillar keys (`code_review`, `aspice_audit`, `emulator_sweep`, `full_test_suite`). Tag with `TST-PRO-136.2`.
  3. *Governance, Release Gate & QA Plan Synchronization (`TST-PRO-136.3`, `tools/verify_requirement_governance.py`, `tools/verify_skills.py`)*:
     • *Given* updated `.agents/skills/release-manager/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/rules/aspice_governance.md`, and `docs/management/qa_plan.md`, *When* `verify_requirement_governance.py`, `verify_skills.py`, and `auto_gate.py --ticket ATT-9567 --tier tier-c` run, *Then* all governance, skill frontmatter, work-product version bumps, and SHA-256 evidence checks pass (`Localization Parity: N/A - Python tooling & governance docs only`). Tag with `TST-PRO-136.3`.

### TST-SIM-001: Developer BLE Heart Rate & HRV Simulator Verification Suite (`tools/test_ble_hr_simulator.py`) [Verified]
- **Requirement(s)**: `REQ-SIM-001`
- **Component**: `tools/ble_hr_simulator.py`, `tools/test_ble_hr_simulator.py`
- **Jira**: `ATT-6675`
- **Test Description**: Verifies BLE 0x2A37 byte packing & `--no-rr` contract (`TST-SIM-001.1`), phase-locked beat accumulator drift (`TST-SIM-001.2`), AR(1) DFA alpha-1 / rMSSD regimes (`TST-SIM-001.3`), artifact & gap injection (`TST-SIM-001.4`), and Python stdlib AST compliance (`TST-SIM-001.5`).

### TST-SIM-002: Developer BLE Garmin Varia / RearVue 820 Radar Simulator Verification Suite (`tools/test_ble_radar_simulator.py`) [Verified]
- **Requirement(s)**: `REQ-SIM-002` (`REQ-SIM-002.1`–`.5`)
- **Component**: `tools/ble_radar_simulator.py`, `tools/test_ble_radar_simulator.py`
- **Jira**: `ATT-6676`, `ATT-7541`, `ATT-7737`, `ATT-10427`, `ATT-10651`
- **Test Description**: Verifies V2 binary threat stream with authentic Garmin `byte[1]` threat-class enum (`36/26/23/16/13/4`), `byte[5]`/`byte[6]` physical dimensions, & 24-bit coordinate packing (`TST-SIM-002.1`), V1 sequence header (`TST-SIM-002.2`), tail-light control & RearVue 820 6a4e2f00 (`TST-SIM-002.3`), 5 Hz kinematics, unique preset target IDs, & off-corridor phantom preset `'g'` (`TST-SIM-002.4`), watchdog starvation & 31-byte PDU budget (`TST-SIM-002.5`), Python stdlib AST compliance (`TST-SIM-002.6`), CLI pairing/security flags & V2 encrypted characteristic flags (`TST-SIM-002.7`, `@tst("TST-SIM-002.7")`), `Adapter1.Pairable` save/restore & headless `NoInputNoOutput` `Agent1` lifecycle (`TST-SIM-002.8`, `@tst("TST-SIM-002.8")`), and `--reset-bond` MAC normalization & `RemoveDevice` / `DoesNotExist` handling (`TST-SIM-002.9`, `@tst("TST-SIM-002.9")`).

### TST-SIM-003: Developer Workout Replay BLE HRV & Radar Verification Suite (`tools/test_replay_workout.py`) [Verified]
- **Requirement(s)**: `REQ-SIM-003`
- **Component**: `tools/replay_workout.py`, `tools/test_replay_workout.py`
- **Jira**: `ATT-6677`, `ATT-9795`, `ATT-9810`, `ATT-10651`
- **Test Description**: Verifies BLE 0x2A37 Bit 4 RR packing & Auto-HRV intensity mapping (`TST-SIM-003.1`, `.2`), Garmin Varia UUIDs & authentic V2 `byte[1]` threat-class + `byte[5]`/`byte[6]` payload serialization, legacy `6a4e3202` write/notify, RearVue 820 `6a4e2f11`/`6a4e2f14` write/indicate/notify, `0x2A24` hardware profiles (`rtl515`, `rtl516` StVZO clamping, `rearvue820`, `rvr315` omission), capability-based `6a4e3204` V2 characteristic and preset gating (`ATT-9810`), bidirectional simulator mode push, transition history recording & headless event log formatting (`TST-SIM-003.3`), 5 Hz kinematics presets & overtake removal (`TST-SIM-003.4`), and PyQt6 visual light GUI controls, initial/live-switch profile enable/disable widget states across all 4 profiles (`rtl515`, `rtl516`, `rearvue820`, `rvr315`) plus `--no-radar`, CLI argument parsing & stdlib compliance (`TST-SIM-003.5`).

---

### TST-PRO-137: **Geodesic Consolidation, Mappable ViewModel & `ui/util` Unification, and Calculator/Accumulator Deduplication Verification (`ATT-6035`)** [Verified]
- **Priority**: Low
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-PRO-137` (`REQ-PRO-137.1`–`REQ-PRO-137.3`)
- **Component**: `GeoUtils`, `AndroidGeoDistance`, `WorkoutClusterEngine`, `SpatialRegionEngine`, `RouteAutoDetector`, `CropWorkoutMath`, `IndirectTpmsEstimator`, `KnownLocationsGeometryMath`, `BaseMappableListViewModel`, `WorkoutClustersViewModel`, `KnownLocationsViewModel`, `ui.util`, `PowerPhysiologyCalculator`, `BikeBellAudioSynthesizer`, `MyAccumulatorSensor`
- **Jira**: `ATT-6035`
- **Test Description**:
  1. *Geodesic Golden-Value & Ellipsoidal Fallback (`TST-PRO-137.1`, `GeoUtilsTest`, `AndroidGeoDistanceTest`, `CropWorkoutMathTest`, `KnownLocationsGeometryMathTest`, `SpatialRegionEngineTest`, `RouteAutoDetectorTest`, `IndirectTpmsEstimatorTest`)*:
     • *Given* reference WGS-84 coordinates, custom `earthRadiusMeters = 6371009.0`, coincident/near-coincident points (`< 1e-6 m`), and unmocked vs. mocked `Location.distanceBetween`, *When* `GeoUtils.haversineDistanceMeters` and `AndroidGeoDistance.ellipsoidalDistanceMeters` (plus all 6 delegated callers) execute, *Then* outputs match Golden-Value baselines within `< 1e-6 m` and `GeoUtils.kt` declares zero Android imports. Tag with `TST-PRO-137.1`.
  2. *ViewModel Unification, Declarative `combine(...)` & `ui/util` Consolidation (`TST-PRO-137.2`, `WorkoutClustersViewModelTest`, `KnownLocationsViewModelTest`, `KnownLocationsViewModelRoutesTest`, `CollapsingAppBarNestedScrollConnectionTest`, `NumericalEncodingUtilsTest`, `StreamSummaryCalculatorTest`, `MapDetailLayoutCollapsingHeaderContractTest`, `ArchitectureConformanceContractTest`)*:
     • *Given* `WorkoutClustersViewModel` and `KnownLocationsViewModel` extending `BaseMappableListViewModel`, live `locationsFlow`/`allClusters`/`allWorkouts`/`currentLocation` emissions, and `ui.util` package migrations, *When* sorting, filtering, unfinished-workout churn, and class/contract checks run, *Then* declarative `combine(...)` avoids `.value` cross-reads and redundant dispatches, `ui.util` classes resolve cleanly, and `ArchitectureConformanceContractTest` passes. Tag with `TST-PRO-137.2`.
  3. *Calculator, Synthesizer & Accumulator Parity (`TST-PRO-137.3`, `PowerPhysiologyCalculatorTest`, `BikeBellAudioSynthesizerTest`, `MyAccumulatorSensorTest`, `MyAccumulatorSensorResetToTest`, `SensorAndDeviceConcurrencyStressTest`)*:
     • *Given* power/speed/HR decoupling streams, W' balance series with gaps, 5-mode strike vs. roll synthesis samples, and double/integer/1-based `LAP_NR` accumulators under single- and multi-threaded increments, *When* deduplicated helpers and `BinaryOperator<N>` constructors execute, *Then* outputs match exact pre-refactor numerical parity and concurrent stress tests pass. Tag with `TST-PRO-137.3`.

---

### TST-PRO-138: **Baseline Manifest Emulator Sweep Deviation Surfacing Verification Suite (`ATT-9498`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-PRO-138`
- **Component**: `tools/baseline_manager.py`, `tools/test_baseline_manager.py`
- **Jira**: `ATT-9498`
- **Test Description**:
  1. *Latest Sweep `FAIL` / Fail-Closed / `PASS`-Supersede Manifest Unit Tests (`TST-PRO-138.1`, `tools/test_baseline_manager.py`)*:
     • Verified via `TestBaselineManager#test_tst_pro_138_1_latest_fail_sweep_surfaces_open_release_deviation`: latest `2026-11-21_sweep.md` (`**Verdict**: \`FAIL\``, `8/12` failed rows) yields `- **Open Release Deviations**: 1` citing the sweep path, `FAIL`, and `8/12`.
     • Verified via `TestBaselineManager#test_tst_pro_138_1_malformed_missing_verdict_sweep_fails_closed`: malformed latest sweep lacking `**Verdict**:` fails closed as an `Open Release Deviation`.
     • Verified via `TestBaselineManager#test_tst_pro_138_1_newer_pass_sweep_supersedes_older_fail_and_ignores_non_sweep_files`: newer `2026-11-22_sweep.md` (`PASS`) supersedes older `FAIL` yielding `0` deviations while non-matching `README.md` / `img/` entries are ignored.

### TST-STB-027: **Live Map Recomposition Isolation, Memory-Pressure Cache Trimming & Sawtooth Heap Watchdog Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-027`
- **Component**: `ATrainingTrackerMap.kt`, `MapLayers.kt`, `MapUtils.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `RadarPassMarkerMath.kt`, `MapMemoryTrimHelper.kt`, `TrainingApplication.java`, `TrackingTabsScreen.kt`, `DebugHeapWatchdog.kt`, `MapMemoryChurnAndZoomIsolationTest.kt`, `MapsforgeOfflineTileProviderTest.kt`, `MapMemoryTrimHelperTest.kt`, `TrackingTabsScreenWakeupIsolationTest.kt`, `DebugHeapWatchdogTest.kt`
- **Jira**: `ATT-9734`
- **Test Description**:
  1. *Quantized Zoom Isolation & Decoration Memoization (`TST-STB-027.1`, `MapMemoryChurnAndZoomIsolationTest.kt`)*:
     • Verify `quantizeMapZoomForLayers(zoom)` emits `0` changes across constant-zoom pan/bearing frames, preserves all `MapLayers` zoom thresholds (`13f`/`14f`/`15f`/`15.5f`/`16f`/`17f`) and `resolveRadarPassZoomBucket`, and memoized route/segment decoration builders reuse computed geometry without per-frame reallocation.
  2. *In-Place User Location Marker Updates (`TST-STB-027.2`, `MapMemoryChurnAndZoomIsolationTest.kt`)*:
     • Verify sequential 1-Hz GPS updates mutate user-location marker position in place (`rememberUpdatedMarkerState`) without recreating marker state instances and without triggering camera-pan `contentRevision` churn.
  3. *Safe Non-Blocking Memory-Pressure Cache Trimming & Dynamic Memory-Bounded Tile LRU (`TST-STB-027.3`, `MapsforgeOfflineTileProviderTest.kt`, `MapMemoryTrimHelperTest.kt`)*:
     • Verify `MapsforgeOfflineTileProvider.computeDynamicCacheBytes(...)` enforces `4–16 MiB` (`<= 8 MiB` on `isLowRamDevice`) in `256x256` mode or when `memoryClass < 256`, scales to `24–32 MiB` ONLY in `512x512` HiDPI mode with `!isLowRamDevice && memoryClass >= 256`, and that `MapsforgeOfflineTileProvider.trimMemory()` evicts both `256x256` and `512x512` `tileCache` entries immediately without blocking the Android Main Thread (returns in `< 500 ms` via non-blocking `stateLock.writeLock().tryLock()` even while a background `getTile()` thread holds `stateLock.readLock()`), preserves singleton identity (`===`), open map count, and live `RenderThemeFuture` (`0` `AndroidGraphicFactory.clearResourceMemoryCache()` invocations while `activeEngine != null`), and clears resource bitmaps ONLY on `close()` or when idle (`activeEngine == null && installedMapCount == 0`).
     • Verify `MapMemoryTrimHelper.trimMemory(level)` and `onLowMemory()` safely evict tile & marker caches (`MapUtils.clearSensorMarkerCache()`, `RadarPassMarkerIconCache.clear()` in `RadarPassMarkerMath.kt:351`) on `TRIM_MEMORY_RUNNING_LOW`/`TRIM_MEMORY_RUNNING_CRITICAL`/`TRIM_MEMORY_UI_HIDDEN`/`TRIM_MEMORY_BACKGROUND` with zero JVM/uninitialized crashes.
  4. *Cockpit Live-Segment Wakeup Isolation (`TST-STB-027.4`, `TrackingTabsScreenWakeupIsolationTest.kt`)*:
     • Verify via `createComposeRule()` that `ObserveLiveSegmentWakeup` triggers `batterySaverController.onWakeupEvent()` on transitions into `APPROACHING`, `ON_SEGMENT`, and `FINISHED` while 60 consecutive 1-Hz `liveSegments` emissions cause `0` extra parent recompositions.
  5. *Sawtooth-Aware Heap Watchdog Capture (`TST-STB-027.5`, `DebugHeapWatchdogTest.kt`)*:
     • Replay the `2026-11-25_204623.heap.csv` sawtooth (`69.4%` -> `45.9%` -> `70.3%` -> `52.2%` -> `70.2%`) and assert exactly `1` `.hprof` dump on the 3rd crossing (`>= 70%`), verify all 4 reset paths (`startSession`, `stopSession`, `shutdown`, and `activeFileBaseName != safeName` auto-rebind) clear the 10-sample deque, and assert existing `TST-STB-022.3` (`70.3%` -> `48.8%` -> `70.3%` = `0` dumps) and all 1-per-session / disk / release guards pass unchanged.

---

### TST-PRO-139: **Guarded Per-Schicht `Review & Retro` Auto-Close, Bare Title Normalization & Anchored Ceremony Detection Suite (`ATT-9800`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-139` (`REQ-PRO-139.1`–`REQ-PRO-139.3`)
- **Component**: `tools/jira_util.py`, `tools/sprint_metrics.py`, `tools/test_jira_accounts.py`, `tools/test_sprint_metrics.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/jira-workflow/SKILL.md`
- **Jira**: `ATT-9800`
- **Test Description**:
  1. *Guarded `close-retro` Allow/Deny Matrix & `Rule 3.1` Preservation (`TST-PRO-139.1`, `tools/test_jira_accounts.py`: `TestATT9800RetroLifecycle`)*:
     • *Given* offline mocked Jira REST responses and temporary `Sprint_Review_and_Retro_<KEY>.md` fixtures, *When* `close_retro_ticket()` runs as `coordinator` on a valid per-Schicht `Review & Retro` (`Feature` or `Verbesserung`) with scorecard comment, retro file, and matching `[Schicht-Retro-Rollup: ...]` on open `Wochen Review & Retro`, *Then* it transitions to `Erledigt`.
     • *When* invoked as `agent1`/`agent2`/`qa`, on product tickets (`ATT-9800`-style titles, `Feature`/`Verbesserung`/`Bug`), subtasks, Epics, rolling weekly retros (`Wochen Review & Retro`, `weekly-retro` label, `KW\d+`), or missing/stale rollup evidence, *Then* it exits non-zero without calling `/transitions`.
     • *When* `transition_issue(..., "erledigt", ...)` executes directly (`move` default `allow_retro_close=False`, or `allow_retro_close=True` on non-per-Schicht tickets or non-coordinator roles), *Then* `Rule 3.1` blocks the transition. Tag with `TST-PRO-139.1`.
  2. *Bare Summary Normalization & Anchored Ceremony Classification (`TST-PRO-139.2`, `tools/test_jira_accounts.py`, `tools/test_sprint_metrics.py`)*:
     • *Given* bare Jira-automation titles (`"Review & Retro"`, `"Review & Retro "`, `"Sprint Review & Retrospective"`) vs. already-named titles (`"Review & Retro - Schicht 2026-11-27_01_Früh ..."`), *When* `ensure_retro_ticket()` executes, *Then* bare titles update idempotently to `Review & Retro - Schicht <SPRINT_NAME>` while named titles perform zero summary updates.
     • *Given* product tickets mentioning `"Review & Retro"` mid-title alongside ceremony tickets, *When* `ensure_retro_ticket()`, `select_greedy_bin_pack_tickets()`, `archive_po_acceptance()`, and `sprint_metrics.refresh_human_acceptance_rates()` run, *Then* product tickets are preserved and ceremony tickets are accurately filtered. Tag with `TST-PRO-139.2`.
  3. *Governance, Skills & Living-Doc Parity (`TST-PRO-139.3`, `tools/verify_skills.py`, `tools/test_aspice_swe_audit.py`, `tools/verify_requirement_governance.py`)*:
     • *Given* updated `.agents/rules/aspice_governance.md` (`v1.0.24`), `sprint-planner/SKILL.md`, `schicht-orchestrator/SKILL.md`, `jira-workflow/SKILL.md`, and living docs, *When* `verify_skills.py`, `test_aspice_swe_audit.py`, and `verify_requirement_governance.py` execute, *Then* all governance/allowlist/skill/index checks pass (`Localization Parity: N/A - Python tooling & governance docs only`). Tag with `TST-PRO-139.3`.

---

### TST-PRO-140: **Real APK ASPICE SYS.4 System Interface Integration & Unified Traceability Suite (`ATT-9520`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration / Unit
- **Requirement(s)**: `REQ-PRO-140` (`REQ-PRO-140.1`–`REQ-PRO-140.4`)
- **Component**: `app/src/androidTest/java/com/atrainingtracker/trainingtracker/SystemInterfaceIntegrationAndroidTest.kt`, `tools/run_sys4_apk_integration.py`, `tools/test_sys4_apk_integration.py`, `tools/test_doc_and_system_contracts.py`, `tools/test_generate_release_verification_summary.py`, `SystemLiveTrackingRequirementsContractTest.kt`, `SystemDataExchangeRequirementsContractTest.kt`, `SystemArchitectureDesignContractTest.kt`
- **Jira**: `ATT-9520`
- **Test Description**:
  1. *Real APK Per-Interface Integration Execution (`TST-PRO-140.1`, `SystemInterfaceIntegrationAndroidTest.kt`, `tools/test_sys4_apk_integration.py`)*:
     • *Given* `com.atrainingtracker.debug` installed on `emulator-5554`, *When* `SystemInterfaceIntegrationAndroidTest` executes `sysInt001`..`sysInt006` via `tools/run_sys4_apk_integration.py`, *Then* all 6 measures (`SYS-INT-001`..`SYS-INT-006` for `SYS-IF-01`..`SYS-IF-06`) pass with clean logcat and archive commit-SHA-bound JSON (`executes_android_app: true`). Tag with `TST-PRO-140.1`.
  2. *INT Traceability & Evidence Schema (`TST-PRO-140.2`, `tools/test_doc_and_system_contracts.py`, `tools/test_sys4_apk_integration.py`)*:
     • *Given* all 9 `app/src/test/.../integration/*.kt` suites, `AppSmokeAndroidTest.kt`, and `SystemInterfaceIntegrationAndroidTest.kt`, *When* contract and runner tests execute, *Then* every INT suite contains explicit `SYS-IF-*` and `SYSREQ-*` tags, and fail-closed evidence schema checks reject missing/failing measures or dirty logcat. Tag with `TST-PRO-140.2`.
  3. *SYSREQ Verification Method Honesty (`TST-PRO-140.3`, `SystemLiveTrackingRequirementsContractTest.kt`, `SystemDataExchangeRequirementsContractTest.kt`, `SystemArchitectureDesignContractTest.kt`, `tools/test_doc_and_system_contracts.py`)*:
     • *Given* `docs/system_requirements.md`, `sysreq_live_tracking.md`, `sysreq_data_exchange.md`, and `system_architecture.md`, *When* document consistency tests execute, *Then* all 21 `SYSREQ-*` Verification Method fields cite `SYS-INT-*`/`SYS-VRF-*` and zero fields cite doc-lint `RequirementsContractTest` classes while preserving 21==21 bidirectional `SYS.2` $\leftrightarrow$ `SYS.3` parity. Tag with `TST-PRO-140.3`.
  4. *Unified ID Scheme & Release Summary Compatibility (`TST-PRO-140.4`, `tools/test_doc_and_system_contracts.py`, `tools/test_simulator_self_tests.py`, `tools/test_generate_release_verification_summary.py`)*:
     • *Given* `docs/system/sys_integration_tests.md`, `tools/run_simulator_self_tests.py`, and `tools/generate_release_verification_summary.py`, *When* unit/contract tests execute, *Then* `SYS-INT-001..006` map 1:1 to `SYS-IF-01..06`, `SIM-*` remain pure-Python non-gating self-tests (`executes_android_app: false`), and `collect_sys4_summary()` distinguishes real APK SYS.4 evidence from legacy simulator records (`Localization Parity: N/A - Test harness, tooling & system docs only`). Tag with `TST-PRO-140.4`.

---

### TST-STB-028: **Bounded MapView Teardown, Viewport Overlay Culling, Bounded Climb Overview & Inactive-Tab Map Flow Gating Suite (`ATT-9827`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-028` (`REQ-STB-028.1`–`REQ-STB-028.5`)
- **Component**: `CleanupMapView.kt`, `ATrainingTrackerMap.kt`, `MapContentScope.kt`, `MapLayers.kt`, `MapModels.kt`, `MapFragmentWithTrackViewModel.kt`, `MapScreenWithTrack.kt`, `PathPreviewMap.kt`, `ClimbsDatabaseManager.kt`, `LiveClimbsRepository.kt`, `TrackingMapStateFlowBuilder.kt`, `TrackingViewModel.kt`, `WorkoutClusterSimilarityMath.kt`, `WorkoutClusterCorridorDetector.kt`, `CleanupMapViewTest.kt`, `MapOverlayViewportCullingTest.kt`, `LiveClimbsBoundedOverviewTest.kt`, `TrackingViewModelMapLifecycleTest.kt`, `WorkoutClusterSimilarityMathTest.kt`
- **Jira**: `ATT-9827`
- **Test Description**:
  1. *Pre-Destroy `CleanupMapView` Teardown (`TST-STB-028.1`, `CleanupMapViewTest.kt`, `MapPreviewLiteModeTest.kt`)*:
     • Verify `MapViewTeardownCoordinator`/`CleanupMapView.onDestroy()` invokes `map.clear()` -> `map.mapType = MAP_TYPE_NONE` -> `onLowMemory()` -> `super.onDestroy()` -> `removeAllViews()` in order, handles repeated `onDestroy()` idempotently, drops late post-destroy `getMapAsync` callbacks after clearing, and preserves `GoogleMapOptions().liteMode(true)` across preview call sites.
  2. *Viewport Overlay, Null-Island & Keyed Direction-Arrow Culling (`TST-STB-028.2`, `MapOverlayViewportCullingTest.kt`, `MapMemoryChurnAndZoomIsolationTest.kt`)*:
     • Verify `MapViewportBounds.intersects(...)` (normal, disjoint, touching, antimeridian wrap), Null-Island `(0.0, 0.0)` and `minLat > maxLat` rejection in `MappablePath.resolveViewportBounds()`, `MapSegment` `minLat..maxLng` population from `SegmentSummary`, off-screen culling of `MapSegment`, non-active `MapRoute` (preserving `isActiveNavigation` and `visibleBounds == null` fallback), and `ClimbHighlightData`, plus `filterVisibleDirectionArrows(..., maxVisible = 30)`, `key(arrow.position)` slot stability on pan, and zero Follow-Me zoom recomposition regressions.
  3. *Extrema-Preserving Climb Overview & Dual Lazy Hydration (`TST-STB-028.3`, `LiveClimbsBoundedOverviewTest.kt`, `ClimbsDatabaseManagerTest.kt`, `LiveClimbsRepositoryTest.kt`)*:
     • Verify `downsampleClimbPathForOverview(points, 24)` preserves `points[0]`, `points[1]` heading, `points.last().altitude`, exact `minAlt`/`maxAlt` extrema across `0..4,000` points with `Climb.resolveCategory()` and switchback `ClimbDeduplicator.deduplicateForDisplay()` 40 m corridor parity; verify `getAllClimbsOverview()` bounds stored climbs while `getAllClimbs()`/`getClimbById()` keep full 1-Hz resolution; verify `LiveClimbsRepository` active hydration resets `lastSegmentIndex = null`, re-resolves `category`, and deduplicates via `hydratedClimbId`/`inFlightHydrationId` on `<= 24`-pt climbs; verify `MapFragmentWithTrackViewModel.loadFullClimb(id)` hydrates full 1-Hz `ClimbOnMapScreen` detail.
  4. *3-Mode `TrackingViewModel` Gating & `showElevationProfile` Parity (`TST-STB-028.4`, `TrackingViewModelMapLifecycleTest.kt`)*:
     • Verify `TrackingMapStateFlowBuilder` / `observeMapState()` emits empty `mapSegments`/`mapRoutes` (0 upstream flows) when `!isUiActive || (!showMap && !showElevationProfile)`, emits ONLY `listOfNotNull(activeNavigatedRoute)` (0 segments, 0 non-active routes, 0 1-Hz telemetry) when `isUiActive && !showMap && showElevationProfile`, and restores full live overlays immediately on `(isUiActive && showMap)`.
  5. *Pre-Compiled Regex, LoC Ceilings & Live Emulator Smoke (`TST-STB-028.5`, `WorkoutClusterSimilarityMathTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify `TRAILING_VARIANT_REGEX` normalization parity across `#N`/`var N` variants, `TrackingViewModel.kt <= 1,500` LoC and all contract tests, plus live `emulator-5554` tab-swipe, non-map elevation-profile tab, `ClimbOnMapScreen` detail, & workout-list scroll smoke (`0` crashes, clean logcat) and follow-up Pixel 10 `DebugHeapWatchdog` `.heap.csv` field confirmation.

---

### TST-STB-029: **Google Maps Availability Guard, Startup Initializer Safety & Graceful Fallback Suite (`ATT-9880`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-029` (`REQ-STB-029.1`–`REQ-STB-029.4`)
- **Component**: `GoogleMapsAvailabilityGuard.kt`, `TrainingApplication.java`, `MainActivityWithNavigation.kt`, `CleanupMapView.kt`, `MapUtils.kt`, `ATrainingTrackerMap.kt`, `PathPreviewMap.kt`, `TrackOnMapScreen.kt`, `PeriodsScreen.kt`, `PeriodSummaryCard.kt`, `RacesAndEpicsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutClustersScreen.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`, `GoogleMapsAvailabilityGuardTest.kt`, `GoogleMapsAvailabilityGuardComposeTest.kt`, `CleanupMapViewTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-9880`
- **Test Description**:
  1. *GMS Resource Probe, Transient-Status Recovery, Caching & Concurrency (`TST-STB-029.1`, `GoogleMapsAvailabilityGuardTest.kt`)*:
     • Verify healthy Play Services + `getResourcesForApplication("com.google.android.gms")` returns `true` and caches after 1 probe (including concurrent threads); verify `SUCCESS` + `NullPointerException` (GrapheneOS `gmscompat`) catches cleanly, invokes non-fatal reporter once, and latches `false`; verify transient non-`SUCCESS` statuses (`SERVICE_UPDATING`, `SERVICE_VERSION_UPDATE_REQUIRED`, `SERVICE_MISSING`) return `false` without probing resources or permanently poisoning `cachedReady` and recover automatically to `true` once `SUCCESS` is returned without reset; verify `recordFailureAndMarkUnavailable`, `invalidateCache()`, and `resetForTesting()` reset/update state cleanly.
  2. *Safe `@MainThread` Startup Initializer, `CleanupMapView.onStart()` & `MapUtils` (`TST-STB-029.2`, `GoogleMapsAvailabilityGuardTest.kt`, `CleanupMapViewTest.kt`, `MainActivityLifecycleTest.kt`, `MainActivityIntentLifecycleTest.kt`, `MainActivityGoogleDriveStartupRecoveryTest.kt`, `PeriodsNavigationFilterTest.kt`)*:
     • Verify `safeInitialize(context)` invokes `MapsInitializer.initialize(..., Renderer.LATEST, ...)` once on healthy devices, does not poison `cachedReady` on off-main-thread calls (`SDK_INT != 0`), catches `RuntimeException`/`NullPointerException` and latches `false`, returns `false` without permanent cache poisoning on transient non-`SUCCESS` `MapsInitializer` status (recovering on subsequent `SUCCESS`), and skips `MapsInitializer` when resource probe fails; verify `CleanupMapView.onStart()` catches `Throwable` and marks unavailable; verify `MapUtils.vectorToBitmap` catches `BitmapDescriptorFactory` NPE; verify `MainActivityWithNavigation` startup and `REQUEST_INSTALL_GOOGLE_PLAY_SERVICE` re-init.
  3. *Compose Fallback Rendering, CameraUpdate, Lap Card & Snapshot Safety (`TST-STB-029.3`, `GoogleMapsAvailabilityGuardComposeTest.kt`, `ClusterImperialAndLocaleUiTest.kt`, `ClusterThumbnailPathPreviewDelegationTest.kt`, `ClusterNamingDialogPathPreviewTest.kt`, `KnownLocationCardComposeUiTest.kt`)*:
     • Verify that with `isGoogleMapsReady == false`, `ATrainingTrackerMap` renders `GoogleMapsUnavailablePlaceholder` and triggers `onSnapshotError` when `shouldTakeSnapshot = true`, `ManualClusterScreen` with non-null `currentLocation` renders placeholder without `CameraUpdateFactory` crash, `LapEditBottomSheet` with GPS polyline renders placeholder inside `200.dp` card (not `NoGpsTrackCard`), `PathPreviewMap` & `LocationMiniMap` render Canvas fallbacks, and `GoogleMapsUnavailablePlaceholder` renders cleanly in Light & Dark themes.
  4. *9-Language Localization Parity, Contracts & Live Active-Workout Emulator Smoke (`TST-STB-029.4`, `TranslationParityTest.kt`, `MapPreviewLiteModeTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify 9-locale parity for `google_maps_unavailable`, LoC budgets (`<= 1,500` / monolith baseline), `CleanupMapView`/`liteMode(true)` preservation, and live `emulator-5554` active replayed workout Map tab verification (`0` crashes, inspected non-idle PNG).

---

### TST-STB-030: **Guarded `TuningPreferencesDataStore` Mock-Context Isolation & Test Singleton Teardown Suite (`ATT-9846`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-STB-030` (`REQ-STB-030.1`–`REQ-STB-030.3`)
- **Component**: `SafeDataStoreResolver.kt`, `TuningPreferencesDataStore.kt`, `SettingsDataStore.kt`, `TuningPreferencesDataStoreIsolationTest.kt`, `TuningPreferencesDataStoreLifecycleTest.kt`
- **Jira**: `ATT-9846`
- **Test Description**:
  1. *Relaxed MockK `Context` & Uncaught `Dispatchers.Default` Isolation (`TST-STB-030.1`, `TuningPreferencesDataStoreIsolationTest.kt`)*:
     • *Given* a relaxed MockK `Context` (`mockk<Context>(relaxed = true)` whose `filesDir` yields an uninitialized proxy / empty path) passed to `TuningPreferencesDataStore.getInstance(mockContext)` (and `SettingsDataStore.getInstance(mockContext)`), *When* subsequent `runTest` blocks execute on the same JVM worker, *Then* zero uncaught `NullPointerException`s leak from `Dispatchers.Default` (`UncaughtExceptionsBeforeTest` never fires) and `isRealDataStore` remains `false`.
     • *Given* a throwing `DataStore.data` flow passed via `TuningPreferencesDataStore.createForTesting(...)` without a custom `testScope`, *When* `init` collects `dataStore.safeData(...)` on `safeDataStoreScope`, *Then* the error is absorbed cleanly without leaking onto `Dispatchers.Default` into subsequent `runTest` blocks.
  2. *Real Disk Persistence & `hasUsableFilesDir` Parity (`TST-STB-030.2`, `TuningPreferencesDataStoreIsolationTest.kt`, `TuningPreferencesDataStoreLifecycleTest.kt`)*:
     • *Given* a `Context` with a valid `TemporaryFolder` `filesDir`, *When* reading and writing tuning preferences via `TuningPreferencesDataStore.getInstance(context)`, *Then* `hasUsableFilesDir(context)` is `true` and disk-backed DataStore persistence behaves identically.
  3. *Cross-Test Singleton Teardown & LoC Compliance (`TST-STB-030.3`, `HrvDfaA1RangeSliderGestureTest.kt`, `ZoneThresholdMarkersUiTest.kt`, `EditSensorFieldZoneDisplayTest.kt`, `TrackingTabConfigZoneDisplayTest.kt`, `WorkoutMmpCurveCardUiTest.kt`, `TrackingViewsRealSqliteMigrationTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify all 6 audited test suites reset `setInstanceForTesting(null)` in `@After` and pass alongside `RoutesRepositorySyncTest`, `DeviceDataRepositoryEquipmentSyncTest`, `PolarH10OfflineControllerTest`, `DeviceManagerDiscoveryTest`, and `ArchitectureConformanceContractTest` (`TuningPreferencesDataStore.kt <= 2,410` LoC, `SettingsDataStore.kt <= 1,500` LoC).

---

### TST-STB-031: **Async External-Storage Pre-Warm & Reactive Google Maps Readiness Gate Suite (`ATT-9903`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-031` (`REQ-STB-031.1`–`REQ-STB-031.4`)
- **Component**: `GoogleMapsAvailabilityGuard.kt`, `TrainingApplication.java`, `MainActivityWithNavigation.kt`, `ATrainingTrackerMap.kt`, `PathPreviewMap.kt`, `TrackOnMapScreen.kt`, `PeriodsScreen.kt`, `PeriodSummaryCard.kt`, `RacesAndEpicsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutClustersScreen.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`, `GoogleMapsAvailabilityGuardTest.kt`, `GoogleMapsAvailabilityGuardComposeTest.kt`, `CleanupMapViewTest.kt`
- **Jira**: `ATT-9903`
- **Test Description**:
  1. *Off-Main-Thread Pre-Warm Sequencing, Off-Lock Single Probe & Deduplication (`TST-STB-031.1`, `GoogleMapsAvailabilityGuardTest.kt`)*:
     • Verify `prewarmAndInitializeAsync(context)` executes `storagePrewarmer` off-main-thread strictly before posting `safeInitialize` (`probeAlreadyPassed = true`) via `mainThreadPoster`, deduplicates concurrent startup/Compose invocations (`1` pre-warm, strictly `1×` GMS probe off `probeLock`, `1` `MapsInitializer` call), keeps `readinessState == WARMING_UP` with `0` `MapsInitializer` calls while pre-warm is blocked, and emits `MapsReadinessState.READY` upon completion.
  2. *Resilient Storage I/O Errors, Generation Fencing, Silent Transient Recovery & Startup Lifecycle (`TST-STB-031.2`, `GoogleMapsAvailabilityGuardTest.kt`, `MainActivityLifecycleTest.kt`, `MainActivityIntentLifecycleTest.kt`, `MainActivityGoogleDriveStartupRecoveryTest.kt`, `PeriodsNavigationFilterTest.kt`)*:
     • Verify throwing `storagePrewarmer` (`SecurityException`/`IOException`) logs gracefully and still reaches `READY`; verify stale in-flight background callbacks are dropped when `invalidateCache()`, `recordFailureAndMarkUnavailable()`, or `resetForTesting()` bumps `stateGeneration`; verify `isGoogleMapsReady` latching `false` syncs `_readinessState = UNAVAILABLE`; verify silent transient non-`SUCCESS` auto-recovery (`UNAVAILABLE -> READY` with zero `WARMING_UP` flicker); verify GrapheneOS `gmscompat` NPE latches `UNAVAILABLE` without posting `MapsInitializer`; verify `MainActivityWithNavigation` startup and `REQUEST_INSTALL_GOOGLE_PLAY_SERVICE` recovery run cleanly without synchronous `MapsInitializer` blocking.
  3. *Reactive Compose Static Warmup Placeholder, Snapshot Safety & State Transitions (`TST-STB-031.3`, `GoogleMapsAvailabilityGuardComposeTest.kt`, `ClusterImperialAndLocaleUiTest.kt`, `ClusterThumbnailPathPreviewDelegationTest.kt`, `KnownLocationCardComposeUiTest.kt`, `ClusterNamingDialogPathPreviewTest.kt`)*:
     • With `backgroundExecutor = {}` pinning `WARMING_UP`, verify `waitForIdle()` succeeds immediately on static `GoogleMapsWarmingUpPlaceholder`, `ATrainingTrackerMap` (`shouldTakeSnapshot = true`) displays `GoogleMapsWarmingUpPlaceholder` without unavailable copy or premature `onSnapshotError`, `ManualClusterScreen` (non-null `currentLocation`) displays warming-up placeholder without `CameraUpdateFactory` crash, `LapEditBottomSheet` maps `WARMING_UP` / `!isPlayServiceAvailable || UNAVAILABLE` cleanly (never `NoGpsTrackCard`), `PathPreviewMap` & `LocationMiniMap` render Canvas fallbacks, live `WARMING_UP -> UNAVAILABLE` reactively switches to `GoogleMapsUnavailablePlaceholder` and fires `onSnapshotError`, and Compose transient `UNAVAILABLE -> READY` auto-recovery succeeds. Capture and inspect Light/Dark warming-up + unavailable PNG.
  4. *Contracts, Robolectric/JVM Isolation & Live Emulator Smoke (`TST-STB-031.4`, `CleanupMapViewTest.kt`, `MapPreviewLiteModeTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify `CleanupMapView` teardown & `onStart()` guard, `liteMode(true)` preservation, LoC ceilings (`GoogleMapsAvailabilityGuard.kt <= 420` / monolith baselines), zero `UncaughtExceptionsBeforeTest`/Robolectric thread races, and live `emulator-5554` cold start + Map screen smoke verification (`0` ANRs/crashes, inspected PNG).

---

### TST-STB-032: **Map Tab Camera Position Preservation Across `CleanupMapView` Teardown Suite (`ATT-9907`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-032` (`REQ-STB-032.1`–`REQ-STB-032.4`)
- **Component**: `MapCameraPersistence.kt`, `ATrainingTrackerMap.kt`, `MapBehaviors.kt`, `TrackingViewModel.kt`, `TrackingTabGridContent.kt`, `SensorGridScreen.kt`, `MapCameraPersistenceTest.kt`, `CleanupMapViewTest.kt`, `SensorGridMapDecouplingComposeTest.kt`, `TrackingViewModelMapLifecycleTest.kt`
- **Jira**: `ATT-9907`
- **Test Description**:
  1. *Camera Validation & Initial Camera Resolution (`TST-STB-032.1`, `MapCameraPersistenceTest.kt`)*:
     • Verify `isPersistableCameraPosition` rejects null, `(0, 0)` Null Island, `zoom <= 0f`, and non-finite coordinates/zoom/tilt/bearing while accepting valid positions; verify `resolveInitialCameraPosition` restores saved positions verbatim when telemetry is unchanged or non-Follow-Me, seeds directly at live `currentLocation` + preserved/Follow-Me zoom/tilt/bearing when moving or on first Follow-Me open (never zoom `14.0f`), preserves `EXPLICIT_BOUNDS` (`null`), and seeds `createInitialGoogleMapOptions(pos).camera` identically.
  2. *Per-Tab `TrackingViewModel` Retention & Zero-Recomposition Isolation (`TST-STB-032.2`, `MapCameraPersistenceTest.kt`, `SensorGridMapDecouplingComposeTest.kt`)*:
     • Verify `TrackingViewModel.updateSavedMapCameraState` persists valid `SavedMapCameraState` across `setUiActive(false) -> setUiActive(true)` cycles without modifying `uiState`/`mapState` references, ignores invalid `(0, 0) zoom 0` captures, and `SensorGridScreen` preserves zero parent recompositions on 1-Hz GPS updates.
  3. *Follow-Me Instant First Snap & Manual-Pan Preservation (`TST-STB-032.3`, `MapCameraPersistenceTest.kt`, `TrackingViewModelMapStateTest.kt`, `FollowMeCameraZoomTest.kt`)*:
     • Verify `SavedMapCameraState.matchesFollowMeInputs` distinguishes unchanged stationary inputs from moved GPS/speed/bearing or null->non-null GPS lock; verify `followMeController` skips re-animation when restored inputs match, uses `move(...)` on first live Follow-Me sync, and uses `animate(..., 400)` on subsequent live GPS updates.
  4. *`CleanupMapView` Teardown, Offline OSM Parity, Contracts & Live Emulator Smoke (`TST-STB-032.4`, `CleanupMapViewTest.kt`, `TrackingViewModelMapLifecycleTest.kt`, `ATrainingTrackerMapOfflineModeTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify `CleanupMapView.onDestroy()` & inactive-tab flow gating (`REQ-STB-028`), Offline OSM `TileOverlay` parity (`REQ-MAP-071.4`), LoC budgets, and live `emulator-5554` Map tab -> other tab -> Map tab switch verification (`0` crashes/ANRs, before/after PNGs inspected via `read_file`).

### TST-STB-033: **Non-Blocking Android 16 Cold Start, O(N) Bike Bell Synthesis & Sweep Timeout Detection Suite (`ATT-9893`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-033` (`REQ-STB-033.1`–`REQ-STB-033.4`)
- **Component**: `BikeBellAudioSynthesizer.kt`, `TrackingTabsViewModel.kt`, `MainActivityWithNavigation.kt`, `TrainingApplication.java`, `tools/run_multi_os_emulator_sweep.py`, `BikeBellAudioSynthesizerTest.kt`, `TrackingTabsViewModelTest.kt`, `MainActivityLifecycleTest.kt`, `tools/test_run_multi_os_emulator_sweep.py`
- **Jira**: `ATT-9893`
- **Test Description**:
  1. *O(N) Complex-Phasor & Wavetable PCM Fidelity + Speed (`TST-STB-033.1`, `BikeBellAudioSynthesizerTest.kt`, `:app:detekt`)*:
     • Compare every 16-bit PCM sample of `synthesizeDoubleStrikePcm(48000)`, `synthesizeRollPcm(48000)`, and non-integer-stride `synthesizeRollPcm(44100)` against the analytical `calculateStrikeSample` / `calculateRollStrikeSample` reference (`maxAbsPcmDiff <= 1` LSB), assert combined `48 kHz` synthesis completes in `< 500 ms` on JVM, verify `:app:detekt` clean (`<= 8` params via `taus: DoubleArray`, named constants), and retain all 11 existing `REQ-UI-421.4` / `TST-PRO-137.3` assertions (`1e-12` parity).
  2. *Lazy & Off-Main-Thread Bike Bell Lifecycle & Dual-Race Concurrency (`TST-STB-033.2`, `TrackingTabsViewModelTest.kt`, `TrackingTabsViewModelLocationTest.kt`, `TrackingTabsViewModelInteropTest.kt`, `StopTrackingCoachmarkTest.kt`)*:
     • With injected counting `bellSynthesizerFactory` and `StandardTestDispatcher`: assert `0` factory invocations during `<init>`, `stopBellRoll()`, and `onCleared()` when `showBikeBell == false`; assert `trackingViews` emitting `showBikeBell == true` triggers a single async pre-warm on `bellPrewarmDispatcher` (catching/logging non-`CancellationException` factory failures without crashing `viewModelScope` and clearing `bellPrewarmJob`) reused by `triggerBellRing()` / `triggerBellRoll()`; assert on-demand `triggerBellRing()` works before pre-warm; assert **both** concurrency races close late/losing instances outside `bellSynthesizerLock` with zero `AudioTrack` leak: (a) `onCleared()` racing with in-flight creation, and (b) concurrent pre-warm + `triggerBellRing()` duplicate creation.
  3. *Isolated Async GMS Check, Single Staging Purge & Static/Contract Gates (`TST-STB-033.3`, `MainActivityLifecycleTest.kt`, `BackupImportSecurityTest.kt`, `FullRestoreValidationSecurityTest.kt`, `ArchitectureConformanceContractTest.kt`, `:app:detekt`, `:app:pmdMain`)*:
     • Verify `MainActivityWithNavigation.onCreate()` invokes `GooglePlayServicesUtil.isGooglePlayServicesAvailable` in its own isolated `lifecycleScope.launch(ioDispatcher)` coroutine (decoupled from repository backfill triggers), skips `getErrorDialog` on `SUCCESS`, constructs/shows error dialog on main when non-`SUCCESS` and active, and skips dialog when destroyed; verify `:app:detekt` & `:app:pmdMain` (`0` new issues on `BikeBellAudioSynthesizer.kt` / `TrainingApplication.java`), `RestoreJournalManager` staging purge, and LoC contracts (`TrainingApplication.java <= 1,995`).
  4. *Sweep Settle/Timeout Unit Tests & Live `Pixel_7_Android_36` Verification (`TST-STB-033.4`, `tools/test_run_multi_os_emulator_sweep.py`, `Pixel_7_Android_36`)*:
     • Assert `resolve_post_boot_settle_seconds(35) == 15.0`, `resolve_post_boot_settle_seconds(36) == 30.0`, `run_sweep` SDK-aware settle call, and `run_ui_probe` `RuntimeError` on `Status: timeout`. Execute live `Pixel_7_Android_36` (`fr`) cold `am start -W` (`Status: ok`, `< 10 s`, `0` ANRs/crashes) + `MultiLocaleUiSweepAndroidTest` + `Rule 8.5` PNG inspection.

### TST-TST-005: **Extended Deterministic On-Device `androidTest` Suite (Golden E2E, Lifecycle Resilience, Deep Multi-Locale Compose UI & Weekly Execution) (`ATT-9922`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-TST-005` (`REQ-TST-005.1`–`REQ-TST-005.4`)
- **Component**: `app/build.gradle`, `GoldenWorkoutE2eAndroidTest.kt`, `ActivityLifecycleResilienceAndroidTest.kt`, `MultiLocaleUiSweepAndroidTest.kt`, `ComposeLayoutAuditHelper.kt`, `DeepSubscreensMultiLocaleComposeAndroidTest.kt`, `DialogsMultiLocaleComposeAndroidTest.kt`, `docs/management/qa_plan.md`, `docs/engineering/emulator_sweeps/README.md`, `tools/jira_util.py`, `tools/test_jira_accounts.py`
- **Jira**: `ATT-9922`
- **Test Description**:
  1. *Golden E2E Workout Lifecycle Instrumented Verification (`TST-TST-005.1`, `GoldenWorkoutE2eAndroidTest.kt`)*:
     • On `emulator-5554`, launch `MainActivityWithNavigation`, execute Start → sample recording → Pause (`TrackingMode.PAUSED`) → Resume (`TrackingMode.TRACKING`) → additional sample recording → Stop (with `WorkoutPostProcessingCoordinator` drain), assert persisted `WorkoutSummaries` (`FINISHED = 1`) and `WorkoutSamples` row count `> 0`, navigate to `R.id.drawer_workouts` verifying the workout appears, open `NavRoutes.workouts(workoutId = id)` verifying Workout Detail renders cleanly without crashes/ANRs, and clean up strictly the synthetic workout in `finally`.
  2. *Config-Change, Locale-Switch & Background/Foreground Lifecycle Resilience (`TST-TST-005.2`, `ActivityLifecycleResilienceAndroidTest.kt`)*:
     • On `emulator-5554`, verify active tracking (`TrackerService.isRunning()`, `TrainingApplication.isTracking()`, identical `activeWorkoutId`) survives `scenario.recreate()`, Portrait↔Landscape rotation, runtime locale switching (`en` → `de` → restore), and `Lifecycle.State.RESUMED → CREATED → RESUMED` background/foreground transitions while preserving the active navigation destination without crashes or ANRs.
  3. *Expanded Multi-Locale Drawer Sweep & Deep Sub-Screen/Dialog/Landscape Compose Audit (`TST-TST-005.3`, `MultiLocaleUiSweepAndroidTest.kt`, `DeepSubscreensMultiLocaleComposeAndroidTest.kt`)*:
     • On `emulator-5554`, execute extended drawer navigation (`Races & Epics`, `Clusters`, `Routes`, `Equipment`, `Advanced Tuning`, `Morning HRV`, `Offline Maps`) and real Compose layout audits in stress locales `de` and `pl` across Portrait and Landscape for `Workout Detail` / `Track-on-Map` / Telemetry charts, `Races & Epics`, `Clusters`, `Routes` / `Offline Maps`, `Equipment` / `EditEquipmentDialog`, `Advanced Tuning` expanded categories, `PairingProtocolBottomSheet` / `EditDeviceDialog`, `LapEditBottomSheet`, and Landscape layouts, asserting zero crashes, zero single-line mid-word/orphan wrapping, zero clipping, and zero status-bar overlap, plus visual PNG inspection (`Rule 8.5`).
  4. *Repeated 0-Flake Emulator Stability & Weekly Cadence Integration (`TST-TST-005.4`, `tools/test_jira_accounts.py`, `emulator-5554`)*:
     • Execute full `./gradlew connectedDebugAndroidTest` repeatedly (at least `2×` consecutive runs) inside `python3 tools/agent_emulator.py exec --ensure -- ...` on `emulator-5554`, confirming `100% PASS` and `0` flakes across all instrumented suites; verify weekly execution guidance updates in `docs/management/qa_plan.md`, `docs/engineering/emulator_sweeps/README.md`, and `tools/jira_util.py` pass `tools/test_jira_accounts.py` and `verify_requirement_governance.py`.

### TST-STB-034: **LiveWorkoutSession Numerical/Snapshot Integrity, AutoPauseManager Lock-Free IPC & Non-Paused RR Capture, and SampleClockSynchronizer FIFO/Shutdown Safety Suite (`ATT-9942`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-034` (`REQ-STB-034.1`–`REQ-STB-034.4`)
- **Component**: `LiveWorkoutSession.java`, `AutoPauseManager.kt`, `SampleClockSynchronizer.kt`, `TrackerService.java`, `MultisportLapCoordinator.kt`, `LiveWorkoutSessionTest.kt`, `LiveWorkoutSessionAltitudeDriftTest.kt`, `AutoPauseManagerTest.kt`, `ClockTrackerSynchronizationTest.kt`, `TrackerServiceRrOpticalIsolationTest.kt`, `TrackerServiceRrFlushTest.kt`, `TrackerServiceAsyncInitTest.kt`, `TrackerServiceFinalizationTest.kt`, `MultisportLapCoordinatorTest.kt`
- **Jira**: `ATT-9942`
- **Test Description**:
  1. *`LiveWorkoutSession` Numerical Bounds, Case A `last` Shift & Immutable Snapshots (`TST-STB-034.1`, `LiveWorkoutSessionTest.kt`, `LiveWorkoutSessionAltitudeDriftTest.kt`)*:
     • Assert `addSample()` and `RunningStats.addValue()` reject `Double.NaN`, `+Infinity`, and `-Infinity` without poisoning `min`/`max`/`avg`/`last`; assert `recordStreamPoint()` rejects out-of-range/non-finite first altitude when `sampledAltitudes.isEmpty()` while holding last valid on subsequent invalid samples; assert `applyRetroactiveAltitudeCorrection()` rejects `NaN` offset and shifts `altStats.last` in unbounded Case A; assert `getSensorStats()` returns detached snapshots throwing `UnsupportedOperationException` on `addValue`/`rehydrate` and unaffected by later mutations.
  2. *Non-Paused RR Capture Gating, Single-Read Snapshot, Atomic Flush & Stop Detachment (`TST-STB-034.2`, `TrackerServiceRrOpticalIsolationTest.kt`, `TrackerServiceRrFlushTest.kt`, `TrackerServiceFinalizationTest.kt`)*:
     • Assert ECG RR beats queue and `maybeFlushLiveRrQueue()` flushes in `TRACKING`, `SENSOR_LOST`, and `PAUSE_DEBOUNCE_PENDING`, while dropping in `AUTO_PAUSED`, `MANUAL_PAUSED`, `isOpticalPpi == true`, and `mIsStopping == true`; verify `mLastRrFlushTimeMs` uses `AtomicLong`, `stopTrackingControllersAndTransientState()` detaches `mRrBeatListener`, and rapid `onStartCommand()` re-attaches when `mBanalService != null`.
  3. *`AutoPauseManager` `@Volatile` Visibility & Lock-Free Audio IPC (`TST-STB-034.3`, `AutoPauseManagerTest.kt`)*:
     • Verify via reflection that `AutoPauseManager.currentState` is JVM `volatile` and `AutoPauseState.isPaused()` matches all 5 states; inject an `AutoPauseAudioNotifier` asserting `!Thread.holdsLock(autoPauseManager)` during both `AUTO_PAUSE` and `AUTO_RESUME` `playTone()` invocations while concurrent `onManualResume()`/`setState()` never blocks behind tone IPC.
  4. *`SampleClockSynchronizer` Per-Future Lock-Free FIFO, Executor Rejection & Static/Contract Gates (`TST-STB-034.4`, `ClockTrackerSynchronizationTest.kt`, `TrackerServiceAsyncInitTest.kt`, `TrackerServiceResumeTest.kt`, `TrackerServiceWorkoutStartTest.kt`, `MultisportLapCoordinatorTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `:app:pmdMain`, `:app:detekt`)*:
     • Assert two overlapping incomplete futures in `enqueueAfterInit()` drain independently with zero orphaning; assert Window A & Window B strict FIFO while `dbExecutor.execute()` executes strictly outside `pendingInitLock`; assert `RejectedExecutionException` routes to `onInitFailure` without aborting remaining drained entries; assert `REQUEST_PAUSE_TRACKING`, altitude correction, sport-type updates, and multisport transitions wait FIFO behind `mTableInitializationFuture` and survive shut-down `mDbExecutor`; verify `TrackerService.java <= 3,220` LoC, `DetailedDesignParityContractTest`, `:app:pmdMain`, and `:app:detekt` clean.

---

### TST-PRO-141: **Unreleased `develop` Baseline, `Erledigt`-Only Release Gate, Automatic REQ/TST Revert & Weekly PO Deviation Surfacing Suite (`ATT-9516`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-142` (`REQ-PRO-142.1`–`REQ-PRO-142.3`)
- **Component**: `tools/jira_util.py`, `tools/baseline_manager.py`, `tools/verify_requirement_governance.py`, `tools/po_weekly_session.py`, `tools/method_scorecard.py`, `tools/sprint_metrics.py`, `tools/test_baseline_manager.py`, `tools/test_jira_util.py`, `tools/test_po_weekly_session.py`, `tools/test_verify_requirement_governance.py`, `tools/test_sprint_metrics.py`, `tools/test_method_scorecard.py`, `.agents/rules/aspice_governance.md`, `docs/management/cm_plan.md`, `.agents/skills/release-manager/SKILL.md`
- **Jira**: `ATT-9516`
- **Test Description**:
  1. *`Erledigt`-Only Release Acceptance Gate & Baseline Docs (`TST-PRO-141.1`, `tools/test_baseline_manager.py`, `tools/test_jira_util.py`, `tools/verify_skills.py`)*:
     • Verify `check_release_acceptance()` in temporary Git repos with mocked Jira issues: blocks (`exit 1`) when any product ticket in `<from_ref>..<to_ref>` is in `Final Review (Human)`, `Implementation`, `Abgelehnt`, or missing in Jira; ignores ceremony `Review & Retro` / `Wochen Review & Retro` tickets (`is_ceremony_retro_ticket`) and cross-referenced keys inside `ATT-XXXX: ...` subjects; passes (`exit 0`) when all product tickets are `Erledigt`. Verify `aspice_governance.md`, `cm_plan.md`, and `release-manager/SKILL.md` pass `verify_skills.py` and `--check-doc-headers`. Tag method(s) with `@tst("TST-PRO-141.1")`.
  2. *Automatic REQ/TST Revert on Major/Critical Follow-Up Bug & PO Rejection (`TST-PRO-141.2`, `tools/test_verify_requirement_governance.py`, `tools/test_jira_util.py`)*:
     • Verify `find_specs_for_ticket()` and `revert_verified_specs_for_ticket()` locate owning `REQ-*`/`TST-*` specs (without touching unrelated rationales), rewrite `[Verified]` $\rightarrow$ `[Implemented] (Reverted: <BUG_KEY>)`, insert `- **Reverted By**:`, bump headers, and sync master indexes. Verify `create_issue(..., follow_up_of=...)` auto-reverts on `severity-major`/`severity-critical` `Bug` within `14` days (and skips minor bugs / stale tickets > `N` days) and `transition_issue()` auto-reverts on PO rejection from `Final Review (Human)`/`Erledigt`. Tag method(s) with `@tst("TST-PRO-141.2")`.
  3. *Weekly PO Decision Cadence & Visible `NOT PERFORMED` Open Deviations (`TST-PRO-141.3`, `tools/test_po_weekly_session.py`, `tools/test_verify_requirement_governance.py`, `tools/test_baseline_manager.py`, `tools/test_sprint_metrics.py`, `tools/test_method_scorecard.py`)*:
     • Verify `po_weekly_session.collect_open_review_deviations()` (`check-deviations`), `verify_independent_reviews()` (`--check-reviews`), `baseline_manager._collect_open_risks_and_deviations()`, `method_scorecard`, and `sprint_metrics` surface `NOT_PERFORMED` / `SKIPPED` weekly PO sessions and missing prior-week sessions as `OPEN DEVIATION` entries while keeping `Scenario 17` schema checks green (`Localization Parity: N/A - Python tooling & governance docs only`). Tag method(s) with `@tst("TST-PRO-141.3")`.

---

### TST-STB-035: **WorkoutRecordingErrorCollector UTF-8 JSON Truncation, 64-Key Map Cap & 9-Language Email Localization Suite (`ATT-9941`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-STB-035` (`REQ-STB-035.1`–`REQ-STB-035.3`)
- **Component**: `WorkoutRecordingErrorCollector.kt`, `WorkoutDiagnosticBottomSheet.kt`, `WorkoutDiagnosticCollectorTest.kt`, `WorkoutDiagnosticBottomSheetTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-9941`
- **Test Description**:
  1. *Exact UTF-8 Byte-Budgeted Valid JSON Round-Trip (`TST-STB-035.1`, `WorkoutDiagnosticCollectorTest.kt`)*:
     • Populate `WorkoutRecordingErrorCollector` with >8 KB of both ASCII errors and multibyte UTF-8 characters (e.g., emojis / CJK / umlauts); assert `toJson()!!.toByteArray(Charsets.UTF_8).size <= MAX_PAYLOAD_BYTES` (`8192`), `JSONArray(json)` parses cleanly without throwing `JSONException`, `fromJson(json)` recovers valid `DiagnosticErrorEntry` objects (no `UnparseablePayloadException`) plus the structured `DiagnosticPayloadTruncated` summary (`truncated = true`, `omittedCount > 0`), and `resolvePrimaryCauseCategory()` remains consistent. Tag methods with `@Tst("TST-STB-035.1")`.
  2. *64-Key `errorMap` Cap & Overflow Aggregation (`TST-STB-035.2`, `WorkoutDiagnosticCollectorTest.kt`)*:
     • Record `> 64` distinct error keys (e.g., `100` distinct messages/IDs); verify distinct entries remain bounded at `64` + `1` `DiagnosticOverflowSummary` entry with accurate aggregated `count`, `firstTimestampMs`, updated `lastTimestampMs`, and latest sample context; verify repeated hits to an existing key among the first `64` increment that key without hitting overflow, and `clear()` resets both map and overflow state. Tag methods with `@Tst("TST-STB-035.2")`.
  3. *9-Language Localized `formatEmailBody()` & Static Gates (`TST-STB-035.3`, `WorkoutDiagnosticCollectorTest.kt`, `WorkoutDiagnosticBottomSheetTest.kt`, `TranslationParityTest.kt`, `:app:detekt`)*:
     • Verify `formatEmailBody(context, ...)` emits localized English vs. German labels (and zero hardcoded German strings in English locale), verify `TranslationParityTest` passes across all 9 locales for all new `workout_diagnostic_email_*` keys, and verify `:app:detekt` reports `0` unbaselined weighted issues on modified files with `app/detekt-baseline.xml` untouched. Tag methods with `@Tst("TST-STB-035.3")`.

---

### TST-PRO-142: **`tracker/` Architecture Decoupling, Dead Code Excision & Real-SUT Behavioral Verification Suite (`ATT-9944`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-143` (`REQ-PRO-143.1`–`REQ-PRO-143.4`)
- **Component**: `TrackerServiceExportGatingTest.kt`, `TrackerServiceErtsFinalizationTest.kt`, `TrackerServiceDecoupledSummaryTest.kt`, `TrackerServiceDeviceNameQuotingTest.kt`, `TrackerServiceResumeTest.kt`, `TrackerServiceFinalizationTest.kt`, `TrackerServiceResilienceTest.kt`, `WorkoutPostProcessingCoordinatorTest.kt`, `ClockTrackerSynchronizationTest.kt`, `TrackerServiceRrFlushTest.kt`, `MergedManifestFgsAuditTest.kt`, `LiveWorkoutCardStateStoreTest.kt`, `WorkoutSummaryLiveUpdateUiTest.kt`, `VehicleDrivingStopTrimCoordinatorTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`
- **Jira**: `ATT-9944`
- **Test Description**:
  1. *Real-SUT Export Gating, ERTS Toggle & Decoupled Summary Suite (`TST-PRO-142.1`, `TrackerServiceExportGatingTest.kt`, `TrackerServiceErtsFinalizationTest.kt`, `TrackerServiceDecoupledSummaryTest.kt`)*:
     • Verify real `TrackerService.endWorkout()` $\rightarrow$ `WorkoutPostProcessingCoordinator.enqueueFromEndWorkout()` $\rightarrow$ real `DefaultPostProcessingSteps` ordering (Polar H10 backfill $\rightarrow$ physiology/HRV/ERTS recompute $\rightarrow$ `WorkoutRepository.reloadWorkoutData` $\rightarrow$ `ExportManager.workoutFinished` / deferred `exportWorkout`), fault isolation, ERTS disabled vs. enabled toggle gating, and real SQLite `WorkoutRepository.recordLiveSample()` decoupled summary commit + post-transaction `LiveWorkoutCardStateStore` update. Bind methods with `@Tst("TST-PRO-142.1")`.
  2. *Live `WorkoutRepository.recordLiveSample()` Schema-Healing & Dead Member Excision Suite (`TST-PRO-142.2`, `TrackerServiceDeviceNameQuotingTest.kt`, `TrackerServiceResumeTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify live `WorkoutRepository.recordLiveSample()` / `handleMissingColumns()` self-heals missing sample tables/quoted columns and propagates unrecoverable `SQLException`s to `TrackerService`'s rate-limited failure telemetry; verify via reflection that `TrackerService` no longer declares `handleMissingColumns`, `hasColumnInCursor`, `mTrackerHandle`, or `mDeferHrPhysiologyToPostProcessing`. Bind methods with `@Tst("TST-PRO-142.2")`.
  3. *Deterministic Real-`endWorkout`, `ClockTickSnapshot`, Latch-Synchronized & XML-DOM Manifest Suite (`TST-PRO-142.3`, `TrackerServiceFinalizationTest.kt`, `TrackerServiceResilienceTest.kt`, `WorkoutPostProcessingCoordinatorTest.kt`, `ClockTrackerSynchronizationTest.kt`, `TrackerServiceRrFlushTest.kt`, `MergedManifestFgsAuditTest.kt`)*:
     • Verify `TrackerServiceFinalizationTest` executes real `endWorkout()` by default, `TrackerServiceResilienceTest` exercises `runSamplingTick(ClockTickSnapshot)`, all four concurrency suites synchronize via `CountDownLatch`/thread-state barriers with `0` `Thread.sleep` calls, and `MergedManifestFgsAuditTest` parses `AndroidManifest.xml` (and reordered attribute fixtures) via `DocumentBuilderFactory` XML DOM. Bind methods with `@Tst("TST-PRO-142.3")`.
  4. *Acyclic `tracker.model` Boundary, UI Overlay Relocation & Post-Processing Assembly Suite (`TST-PRO-142.4`, `ArchitectureConformanceContractTest.kt`, `LiveWorkoutCardStateStoreTest.kt`, `WorkoutSummaryLiveUpdateUiTest.kt`, `WorkoutPostProcessingCoordinatorTest.kt`, `VehicleDrivingStopTrimCoordinatorTest.kt`, `DetailedDesignParityContractTest.kt`)*:
     • Verify `ArchitectureConformanceContractTest` enforces zero `ui/aftermath -> tracker` (non-model) imports, zero `tracker/model -> ui/compose/tracker` imports, zero `tracker -> compose/ui.components/ui.util` imports, and absence of `VehicleDrivingStopTrimCoordinator.enqueuePostProcessing`; verify `WorkoutPostProcessingCoordinator.enqueueFromEndWorkout()` assembles Polar/ERTS requests, `ui.aftermath.applyLiveSnapshot` overlays live card state cleanly, and `:app:pmdMain` / `:app:detekt` report `0` new violations. Bind methods with `@Tst("TST-PRO-142.4")`.

---

### TST-STB-036: **TrackerService & WorkoutPostProcessingService FGS Promotion Fallback, START_NOT_STICKY Failure Handling, and Receiver/WakeLock Lifecycle Suite (`ATT-9940`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-036` (`REQ-STB-036.1`–`REQ-STB-036.4`)
- **Component**: `TrackerService.java`, `TrackerServiceLifecycleHelper.kt`, `WorkoutPostProcessingService.kt`, `WorkoutPostProcessingNotificationManager.kt`, `TrackerServiceResilienceTest.kt`, `WorkoutPostProcessingServiceTest.kt`, `WorkoutPostProcessingNotificationManagerTest.kt`
- **Jira**: `ATT-9940`
- **Test Description**:
  1. *`TrackerService` FGS Fallback Promotion & `START_NOT_STICKY` Fatal Abort (`TST-STB-036.1`, `TrackerServiceResilienceTest.kt`, `TrackerServiceFGSTypeTest.kt`, `TrackerServiceResumeTest.kt`, `TrackerServiceAsyncInitTest.kt`, `TrackerServiceCrashRecoveryCharacterisationTest.kt`)*:
     • Verify `promoteForegroundForStart()` builds and passes a non-null fallback notification to `performStartForeground()` when `mTrainingApplication` is `null`, returns `null`, or throws `RuntimeException` from `getSearchingAndTrackingNotification()`; verify fallback/FGS failure aborts cleanly and returns `Service.START_NOT_STICKY`; verify missing background location on `intent == null` and `SecurityException`/`IllegalStateException` during `performStartForeground()` return `Service.START_NOT_STICKY` while healthy `START_NORMAL`/`RESUME_*` sessions retain `Service.START_STICKY`. Tag methods with `@Tst("TST-STB-036.1")`.
  2. *`WorkoutPostProcessingService` Try-Guarded Notification Build, Locked `stopService()`, and `pendingFgsGeneration` Cleanup/TTL (`TST-STB-036.2`, `WorkoutPostProcessingServiceTest.kt`, `WorkoutPostProcessingCoordinatorTest.kt`)*:
     • Verify `buildProgressNotification()` throwing `RuntimeException` in `tryPromoteForeground()` clears `pendingFgsGeneration`/`pendingFgsTimestampMs`, calls `performStopSelf(startId)`, returns `START_NOT_STICKY`, and allows subsequent `startForPostProcessing()` calls; verify `stopIfRunning()` invokes `stopper` while holding `lifecycleLock` (blocking concurrent `startForPostProcessing()` until `stopper` returns); verify `onDestroy()` clears unpromoted stranded `pendingFgsGeneration` (`!handledStartCommand`) while a delayed `onDestroy()` of a prior failed-promotion, `ACTION_STOP`, or promoted instance NEVER wipes a newer `pendingFgsGeneration = N+1`; verify `PENDING_FGS_TTL_MS` (`15_000 ms`) expiry via `monotonicClockMsProvider` (incl. `0`/negative timestamps) self-heals a dropped start. Tag methods with `@Tst("TST-STB-036.2")`.
  3. *`WorkoutPostProcessingNotificationManager` Null-Safe `applicationContext` Fallback (`TST-STB-036.3`, `WorkoutPostProcessingNotificationManagerTest.kt`)*:
     • Verify `WorkoutPostProcessingNotificationManager(context)` succeeds without NPE when `context.applicationContext` returns `null`, invoking `NotificationManagerCompat.from(context)` with `context`. Tag methods with `@Tst("TST-STB-036.3")`.
  4. *`TrackerService` Atomic Receiver Rollback, Synchronized Bounded WakeLock, `mTrainingApplication` Null Guard & Static/Contract Gates (`TST-STB-036.4`, `TrackerServiceResilienceTest.kt`, `MeasuredNfrBenchmarkTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `:app:pmdMain`, `:app:detekt`)*:
     • Verify `registerTransientReceivers()` rolls back prior registered receivers in reverse order via `LifecycleUtils.safeUnregisterReceiver(...)` when receiver `k` throws and leaves `mReceiversRegistered == false` (and succeeds cleanly on retry); verify `acquireWakeLock()` carries `Modifier.SYNCHRONIZED`, configures `setReferenceCounted(false)` + `acquire(86_400_000L)`, and passes `MeasuredNfrBenchmarkTest`; verify `mBanalConnection.onServiceConnected()` with `mTrainingApplication == null` and auto-pause startup sets `AUTO_PAUSED` without NPE; verify `TrackerService.java <= 3,220` LoC, `DetailedDesignParityContractTest`, `:app:pmdMain`, and `:app:detekt` pass with `0` new issues (`Localization Parity: N/A - 0 UI string changes`). Tag methods with `@Tst("TST-STB-036.4")`.

---

### TST-PRO-143: **Weekly PO-Approved Play Store Open Testing (Beta) Release Workflow & Governance Suite (`ATT-9982`, `ATT-10162`, `ATT-10320`, `ATT-10525`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-144` (`REQ-PRO-144.1`–`REQ-PRO-144.4`)
- **Component**: `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, `tools/test_baseline_manager.py`, `ManifestAndBuildConfigContractTest.kt`, `ReleaseCiAndLintConfigContractTest.kt`, `tools/check_secrets_hygiene.py`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`, `tools/shard_living_docs.py`
- **Jira**: `ATT-9982`, `ATT-10162`, `ATT-10525`
- **Test Description**:
  1. *Weekly Play Store Open Testing Backlog Pillar & `pack-sprint` Eligibility Suite (`TST-PRO-143.1`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`)*:
     • Verify `_get_latest_beta_tag_info()`, `_has_substantive_commits_since_tag()` (filtering both `chore(beta|baseline): bump versionCode` and `ATT-*: bump versionCode`), and `is_weekly_play_store_beta_overdue()` (`>= 5` days / new ISO week + substantive commits); verify `ensure_weekly_play_store_beta_ticket()` overdue-first short-circuit, open + closed ISO-week dedup, `add_to_sprint=False`, `parent="ATT-232"`, `tier="tier-a"`, **zero `human-execution` label at creation** (confirming `pack-sprint` pulls it once moved to `447`), Option A runbook (worktree-safe `develop` checkout + `parallel_sprint_lock.py`-wrapped `stage-beta-bundle`, structured Jira comment, `route-po-action` to `453`), and `ensure_weekly_reviews()` dispatch.
  2. *Gradle `-PbetaVersionName` Override & `baseline_manager.py` `stage-beta-bundle` Suite (`TST-PRO-143.2`, `tools/test_baseline_manager.py`, `ManifestAndBuildConfigContractTest.kt`)*:
     • Verify `beta-release-plan`, `bump-version-code`, `generate-beta-notes` (filtering `chore(release):`, `chore(ceremony1):`, `chore(ceremony2):`, `chore(baseline):`, `chore(beta):`, generic `chore:`/`chore(...):`, `wip:`/`wip(...):`, `ATT-<N>: bump versionCode`, and `Merge` commits while preserving user-facing `ATT-<N>:` commits, deduplication, `<= 500`-char cap, and fallback line), `verify_bundle_signature` (`ATRAININ.(RSA|SF)` present vs. missing/unsigned failure), `format_beta_handoff_comment`, and `stage-beta-bundle` (clean `develop` / dirty-tree guard, `check_secrets_hygiene.py`, fail-closed rejection when `secrets.properties` is missing, empty, byte-identical to `secrets.defaults.properties`, or contains only default values, fail-closed rejection when `app/google-services.json`, `release.properties`, or resolved `keyStore` is missing/empty, linked secondary `git worktree` hydration from primary worktree via `--git-common-dir` with `0600` permissions + relative `keyStore` resolution and `finally:` cleanup leaving `git status --porcelain` empty on both success and build failure, `--dry-run` zero-mutation preview, `bundleRelease` failure rollback restoring `app/build.gradle`, local `<TICKET_KEY>: bump versionCode to <VC> for <BETA_TAG>` commit + immutable annotated `beta/*` tag, atomic archiving of `app-release.aab`, `mapping.txt`, `whatsnew-en-US`, and `beta_release_evidence.json` under `~/.cache/att_beta_bundles/` with `latest` symlink + old-archive pruning); verify `app/build.gradle` `-PbetaVersionName` regex validation.
  3. *Retired CI Workflow & Option A Local Staging Contract Suite (`TST-PRO-143.3`, `ReleaseCiAndLintConfigContractTest.kt`, `tools/check_secrets_hygiene.py`)*:
     • Verify `.github/workflows/android-weekly-beta.yml` is removed, `tools/baseline_manager.py` exposes `stage-beta-bundle` + `verify_bundle_signature` (`ATRAININ`) + `check_secrets_hygiene.py` + `att_beta_bundles` + `beta_release_evidence.json`, `tools/jira_util.py` documents Option A `stage-beta-bundle` + `route-po-action` (`453`) without `gh workflow run android-weekly-beta.yml`, and `check_secrets_hygiene.py` passes cleanly.
  4. *ASPICE Separation, Option B Extensibility & Living-Doc Governance Suite (`TST-PRO-143.4`, `ReleaseCiAndLintConfigContractTest.kt`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`, `tools/shard_living_docs.py`)*:
     • Verify `.agents/skills/release-manager/SKILL.md` separates weekly `develop -> beta` Option A from `REQ-PRO-072`/`REQ-PRO-142.1` production gates and documents `stage-beta-bundle`, `route-po-action`, `~/.cache/att_beta_bundles/`, and Option B extensibility; verify `docs/ci-secrets.md`, `docs/management/cm_plan.md`, and `.agents/rules/aspice_governance.md` (`Rule 3.5`) align with Option A + `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` tags; verify `verify_skills.py`, `verify_requirement_governance.py`, and `shard_living_docs.py --check-size --strict` exit `0` (`Localization Parity: N/A - 0 UI string changes`).

---

### TST-STB-037: **Per-Session TrackerService Isolation, Stop & Trim Anchor Preservation, Degraded Rehydrate Protection & Init-Failure Compensation Suite (`ATT-9939`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-037` (`REQ-STB-037.1`–`REQ-STB-037.5`)
- **Component**: `TrackerSessionContext.kt`, `TrackerService.java`, `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertStateRepository.kt`, `LiveWorkoutSession.java`, `WorkoutRecordingErrorCollector.kt`, `PostWorkoutFinalizer.kt`, `WorkoutRepository.kt`, `VehicleDrivingAlertManagerTest.kt`, `VehicleDrivingStopTrimCoordinatorTest.kt`, `TrackerServiceFinalizationTest.kt`, `TrackerServiceResumeTest.kt`, `TrackerServiceAsyncInitTest.kt`, `PostWorkoutFinalizerTest.kt`, `WorkoutDiagnosticCollectorTest.kt`, `TrackerServiceIntegrationTest.kt`
- **Jira**: `ATT-9939`
- **Test Description**:
  1. *Stop & Trim Anchor Survival Across `close()` / `onDestroy()` (`TST-STB-037.1`, `VehicleDrivingAlertManagerTest.kt`, `VehicleDrivingStopTrimCoordinatorTest.kt`, `TrackerServiceFinalizationTest.kt`)*:
     • Verify `VehicleDrivingAlertManager.close()` and `TrackerService.onDestroy()` preserve an armed Stop & Trim anchor until queued `endWorkout()` consumes it, while explicit `"Stop Tracking"`/`"I'm not driving"` still clear active anchors and interrupted `finally` publishes `FallbackUnmodified`. Tag `@Tst("TST-STB-037.1")`.
  2. *Overlapping Stop$\rightarrow$Start `TrackerSessionContext` Isolation & Separated Generations (`TST-STB-037.2`, `TrackerServiceFinalizationTest.kt`, `TrackerServiceRrFlushTest.kt`, `TrackerServiceMultisportMonotonicLapTest.kt`, `TrackerServiceLapTest.kt`, `TrackerServiceRrOpticalIsolationTest.kt`)*:
     • Verify latch-held session 1 finalization executes strictly against its captured `TrackerSessionContext` (`MultisportLapCoordinator`, `liveRrQueue`, `WorkoutRecordingErrorCollector`, `activeSessionDeviceIds`) without wipe/bleed from concurrent session 2 `START_NORMAL`, and verify pause/resume (`RESUME_BY_USER`/`RESUME_AUTOMATICALLY`) increments `mLifecycleGeneration` (suppressing stale stop teardown) without advancing `mSessionGeneration` or pruning prior `< gen - 1` trim anchors. Tag `@Tst("TST-STB-037.2")`.
  3. *`DiagnosticStage.REHYDRATE` & Fail-Closed Degraded-Rehydrate Protection (`TST-STB-037.3`, `TrackerServiceResumeTest.kt`, `PostWorkoutFinalizerTest.kt`, `WorkoutDiagnosticCollectorTest.kt`)*:
     • Verify stream-decode and repository/SQLite failures in `rehydrateLiveSession()` record `DiagnosticStage.REHYDRATE` (round-tripped in JSON) and set degraded flags on `LiveWorkoutSession`; verify live ticks suppress un-anchored extrema/stream increments; verify `PostWorkoutFinalizer` preserves non-empty persisted polyline/altitude/distance streams, `START`, `AVG`, `LINE_DISTANCE_m` `MAX`, and tighter `MIN`/`MAX` extrema (and fails closed when persisted reads fail). Tag `@Tst("TST-STB-037.3")`.
  4. *Init-Failure Compensation, `notifyTrackingStarted()` Isolation & `WHERE FINISHED = 0` Resume Filter (`TST-STB-037.4`, `TrackerServiceAsyncInitTest.kt`, `TrackerServiceResumeTest.kt`, `TrackerServiceIntegrationTest.kt`)*:
     • Verify failures in `ExportManager.newWorkout()` or `createSamplesTable()` after `createNewTrackedWorkout()` delete the orphaned row (or persist `INIT` errors + mark `FINISHED = 1` if delete fails) and reset `mWorkoutID == -1L`; verify throwing `notifyTrackingStarted()` post-`initFuture.complete(null)` does not abort healthy tracking; verify real SQLite `WorkoutRepository.getResumedWorkoutState()` enforces `WHERE FINISHED = 0`. Tag `@Tst("TST-STB-037.4")`.
  5. *Atomic `consumeTrimFeedback()` & Static/Contract Gates (`TST-STB-037.5`, `VehicleDrivingStopTrimCoordinatorTest.kt`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `DetailedDesignParityContractTest.kt`, `:app:pmdMain`, `:app:detekt`)*:
     • Verify concurrent `publishTrimFeedback()` / `consumeTrimFeedback()` calls execute atomically via `getAndUpdate { null }` with zero duplicate reads or dropped updates; verify LoC ceilings, `DetailedDesignParityContractTest`, `:app:pmdMain`, and `:app:detekt` pass cleanly. Tag `@Tst("TST-STB-037.5")`.

---

### TST-PRO-144: **Weekly Read-Only Reddit Community & Product-Idea Scan Pillar Suite (`ATT-10061`, `ATT-10109`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-145`
- **Component**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, `docs/engineering/community/README.md`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `docs/management/cm_plan.md`, `docs/management/qa_plan.md`, `docs/management/tooling_and_doc_inventory.md`
- **Jira**: `ATT-10061`, `ATT-10109`
- **Test Description**:
  1. *5-Day Overdue Detection, Timestamp Parsing & Subreddit Configurability (`TST-PRO-144.1`, `tools/test_jira_util.py`, ATT-10089)*:
     • Verify `is_weekly_reddit_scan_overdue()` returns `True` for missing/empty `docs/engineering/community/` (ignoring `README.md`/`template_*.md`), `False` for `< 5` days (`| **Date** | ... |`, `weekly_reddit_YYYY-MM-DD.md`, or current `weekly_reddit_YYYY-KWww.md`), and `True` at `>= 5` days; verify `_resolve_weekly_reddit_subreddits()` includes all 11 default subreddits (`r/cycling`, `r/bicycling`, `r/velo`, `r/running`, `r/triathlon`, `r/strava`, `r/garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid`) and honors `ATT_WEEKLY_REDDIT_SUBREDDITS` / `subreddits=` overrides.
  2. *Overdue-First Creation, ISO-Week Deduplication, Upgraded Section A/B Template & 8-Pillar Dispatch (`TST-PRO-144.2`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, ATT-10109)*:
     • Verify `ensure_weekly_reddit_scan_ticket()` skips Jira queries when `< 5` days (`force=False`), creates a `Verbesserung` ticket under Epic `ATT-2273` (`tier="tier-c"`, `add_to_sprint=False`, `rank_top=True`, `points=2.0`, labels `tier-c`, `weekly-reddit-scan`) with all 11 subreddits, strictly read-only non-goals (NEVER post/comment/upvote/login or auto-create backlog tickets), JSON/RSS + `site:reddit.com` + top-comment methodology, upgraded Section A (`Subreddit + Title + Date + Direct URL`, `Reddit Discussion / Topic`, `App Solution / Highlight`, `Draft Reply`) and Section B (`Source(s)` with `Subreddit + Title + Date + Direct URL`, mandatory `app/src/main/` Codebase-First Gap Check moving fully implemented items to Section A and splitting partial items into `What Already Exists` vs. `What's Missing`) required in both `weekly_reddit_YYYY-KWnn.md` and the Jira summary comment, deduplicates open or same-ISO-week tickets without calling `create_issue`, and dispatches as `"reddit_scan"` in `ensure_weekly_reviews()`.
  3. *Canonical Directory Registration & Governance Parity (`TST-PRO-144.3`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `"community"` is permitted in `ALLOWED_ENGINEERING_ENTRIES` (`verify_engineering_directory_structure`) and registered across `cm_plan.md`, `qa_plan.md`, `tooling_and_doc_inventory.md`, and `aspice_governance.md` (`Rule 3.5` / `Rule 8.4`), and verify `verify_requirement_governance.py`, `verify_skills.py`, and `shard_living_docs.py --check-size --strict` exit `0`.

---

### TST-PRO-145: **Unified Rolling `Wochen Review & Retro` + Monday PO Decision Session Suite (`ATT-10137`, `ATT-10163`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-146` (`REQ-PRO-146.1`–`REQ-PRO-146.3`)
- **Component**: `tools/jira_util.py`, `tools/po_weekly_session.py`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, `tools/test_po_weekly_session.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`
- **Jira**: `ATT-10137`, `ATT-10163`
- **Test Description**:
  1. *Mon–Sun Backlog Retention & Active Sunday `03_Nacht` Guard (`TST-PRO-145.1`, `tools/test_jira_util.py`)*:
     • Verify `ensure_weekly_retro_ticket()` embeds the unified PO Decision Session runbook (`po_weekly_session.py generate-digest --week <week_label>` + `record-session --week <week_label>`) in `Wochen Review & Retro - <YYYY>-KW<ww>` without `human-execution` (`add_to_sprint=False`).
     • Verify `ensure_weekly_po_session_ticket(force=False)` does NOT route the active Mon–Sun week (even on Saturday/Sunday `>= 5` days after prior PO session), does NOT create a second `Weekly PO Decision Session` ticket, and does NOT route `<YYYY>-KW<prev>` while an active sprint belonging to `<YYYY>-KW<prev>` (e.g., Sunday `03_Nacht` prior to Monday `05:00` closeout) is still active. Tag `@tst("TST-PRO-145.1")`.
  2. *Monday Completed-ISO-Week Routing to `453` + `human` & 8-Pillar Dispatch (`TST-PRO-145.2`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`)*:
     • Verify on Monday (`ticket_iso_week < current_iso_week`, Sunday `03_Nacht` closed) or with `force=True`, `ensure_weekly_po_session_ticket()` creates zero second ticket, ensures the `po_weekly_session.py` runbook, idempotently adds `weekly-po-session` + `human-execution` labels, routes `<YYYY>-KW<prev>` via `route_to_po_action_queue()` to `Bereit für PO Abnahme` (`453`) assigned to `human`, does not auto-invoke `subprocess.run`, skips redundant mutations when already routed, allows `ensure_weekly_retro_ticket()` to open `KW<current>` in Product Backlog, and dispatches as `"po_session"` in 8-pillar `ensure_weekly_reviews()`. Tag `@tst("TST-PRO-145.2")`.
  3. *`pack-sprint` Isolation & `--post-jira` Target-Week Resolution (`TST-PRO-145.3`, `tools/test_jira_util.py`, `tools/test_po_weekly_session.py`)*:
     • Verify `pack-sprint` (`select_greedy_bin_pack_tickets`) skips `weekly-retro` and `weekly-po-session` tickets regardless of queue placement/labels, and `po_weekly_session.py record-session --week <YYYY>-KW<prev> --post-jira` resolves and posts onto `Wochen Review & Retro - <YYYY>-KW<prev>` rather than `KW<current>`. Tag `@tst("TST-PRO-145.3")`.

---

### TST-PRO-147: **Flake Register Detection, JSONL Persistence & Repeat-Offender Scorecard Suite (`ATT-10107`, `ATT-10515`, `ATT-10561`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-147` (`REQ-PRO-147.1`–`REQ-PRO-147.3`)
- **Component**: `tools/auto_gate.py`, `tools/method_scorecard.py`, `tools/verify_requirement_governance.py`, `tools/test_auto_gate.py`, `tools/test_method_scorecard.py`, `tools/test_verify_requirement_governance.py`, `docs/engineering/metrics/flake_register.jsonl`, `.agents/rules/aspice_governance.md`
- **Jira**: `ATT-10107`
- **Test Description**:
  1. *Same-Commit `FAIL->PASS`, Non-Test Wrapper Filtering & Overridden Failing XML Detection (`TST-PRO-147.1`, `tools/test_auto_gate.py`)*:
     • Verify `auto_gate.py` extracts failing JUnit class/method names from matched `TEST-{tc}.xml`, nested `TEST-{tc}$*.xml`, fresh failing `TEST-*.xml` files in `xml_dir`, and Gradle console lines (`Class > method FAILED`, JUnit4 `method(cls)`, resolving simple names against batch FQCNs), records `FAIL` runs in `app/build/auto_gate_runs.jsonl`, filters out non-test wrapper/gate diagnostic messages (`Gradle ... exited non-zero`, `Missing diff-added/modified runnable test class`, XML parse/runner/blocked banners without a concrete JUnit/unittest test case) via `is_authentic_flake_test_id()` while still recording authentic JUnit (`ClassName#methodName` / `pkg.Class.method`) and Python (`file::Class.method` / `module.Class.test_method`) test cases on same-commit `FAIL->PASS` (and overridden failing XMLs), suppresses duplicate entries on repeated `PASS`, and surfaces a visible notice in markdown output. Tag `@tst("TST-PRO-147.1")`.
  2. *Scorecard Repeat-Offender Surfacing & `not_a_flake`/`closed` Exclusion (`TST-PRO-147.2`, `tools/test_method_scorecard.py`)*:
     • Verify `summarize_flake_register()`, `compute_scorecard()`, and `render_scorecard_markdown()` aggregate weekly/total flake counts, exclude `not_a_flake` and `closed` rows from open and repeat-offender counts (and `not_a_flake` from total/weekly counts), and surface authentic repeat offenders (`>= 2` entries) sorted deterministically while preserving compatibility when `flake_register.jsonl` is absent. Tag `@tst("TST-PRO-147.2")`.
  3. *Rule 2.7 Allowlist & Seeded Register Schema (`TST-PRO-147.3`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `RETRO_ALLOWLIST_PATTERNS` permits `docs/engineering/metrics/flake_register.jsonl` during autonomous Ceremony 2 closes and verify the live seeded `flake_register.jsonl` parses cleanly with all Q49-06 and `ATT-10050` S-02 entries. Tag `@tst("TST-PRO-147.3")`.

---

### TST-PRO-148: **Structured Python Evidence, Failure Parser & Ratchet Burn-Down Verification Suite (`ATT-10106`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-148` (`REQ-PRO-148.1`–`REQ-PRO-148.3`)
- **Component**: `tools/auto_gate.py`, `tools/generate_test_evidence.py`, `tools/verify_requirement_governance.py`, `tools/method_scorecard.py`, `tools/verified_tst_ratchet_baseline.json`, `docs/management/qa_plan.md`, `tools/test_auto_gate.py`, `tools/test_generate_test_evidence.py`, `tools/test_verify_requirement_governance.py`, `tools/test_method_scorecard.py`
- **Jira**: `ATT-10106`
- **Test Description**:
  1. *Structured `unittest.TestResult` Parser & SHA-256 `python_junit_summary.json` Bundle (`TST-PRO-148.1`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `auto_gate.run_python_tests()` ignores `ERROR:` lines printed to stdout/stderr by code-under-test and captures exact `test_id`, `classname`, `name`, `status` (`PASS`/`FAIL`/`ERROR`/`SKIP`), `duration_s`, and `message` from `unittest.TestResult`; verify `build_evidence_bundle()` writes `python_junit_summary.json` and records its SHA-256 hash in `manifest.json`; verify `verify_ticket_evidence_bundle()` validates `python_junit_summary.json` integrity, provenance, and `ran` cross-check while preserving `ATT-10107` flake logging. Tag `@tst("TST-PRO-148.1")`.
  2. *Weekly Baseline Python `@tst(...)` Correlation (`TST-PRO-148.2`, `tools/test_generate_test_evidence.py`)*:
     • Verify `generate_test_evidence.py` ingests structured Python testcases (via `--python-results-json`, staged `python_junit_summary.json`, or `weekly_*` runner), correlates Python `@tst(...)` methods into `tst_results` and `passed_methods`, and enables `verify_verified_test_evidence()` to verify Python-linked `[Verified]` TSTs cleanly against C-01 AC 2. Tag `@tst("TST-PRO-148.2")`.
  3. *Legacy `[Verified]` TST Ratchet Burn-Down Tracking (`TST-PRO-148.3`, `tools/test_verify_requirement_governance.py`, `tools/test_method_scorecard.py`)*:
     • Verify `compute_verified_tst_ratchet_burndown()` and `--ratchet-burndown` compute accurate per-domain counts and progress against `tools/verified_tst_ratchet_baseline.json` `burn_down_milestones`, verify `method_scorecard.py` surfaces ratchet burn-down progress without breaking schema compatibility, and verify `docs/management/qa_plan.md` documents the domain-sliced burn-down plan. Tag `@tst("TST-PRO-148.3")`.

---

### TST-STB-038: **Aftermath Off-Main-Thread Queries & Sorting, Filter Race, Swim Rollback, Structured Cancellation & Demand-Driven Period Sharing Suite (`ATT-10154`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-038` (`REQ-STB-038.1`–`REQ-STB-038.5`)
- **Component**: `CoroutineSafety.kt`, `WorkoutClimbIngestionCoordinator.kt`, `EditWorkoutViewModel.kt`, `WorkoutSummariesViewModel.kt`, `SwimWorkoutAdjustCard.kt`, `WorkoutRepository.kt`, `PeriodsRepository.kt`, `PeriodsViewModel.kt`, `TrackOnMapScreen.kt`, `EditWorkoutThreadingAndCacheTest.kt`, `WorkoutSummariesViewModelFilterTest.kt`, `SwimWorkoutAdjustCardRollbackUiTest.kt`, `CoroutineSafetyAndCancellationTest.kt`, `WorkoutRepositoryConcurrencyTest.kt`, `PeriodsRepositorySyncTest.kt`, `PeriodsViewModelTest.kt`, `PeriodReactiveProjectionTest.kt`, `TcxImportPeriodAndClusterIntegrationTest.kt`
- **Jira**: `ATT-10154`
- **Test Description**:
  1. *Off-Main-Thread `EditWorkoutViewModel` DB/Spatial Execution, Coordinated Snapshots & Cancellable Scoring (`TST-STB-038.1`, `EditWorkoutThreadingAndCacheTest.kt`, `EditWorkoutViewModelTest.kt`, `EditWorkoutEquipmentTest.kt`, `EditWorkoutClusteringTest.kt`)*:
     • Verify constructor, `loadWorkoutData`, `updateSportName`, `showAllSportTypes`, `applyClusterIdentity`, `getSportName`/`getBSportType`, and debounced `fetchClusterSuggestions` perform zero DB/polyline/cluster-scoring calls on `Dispatchers.Main` (executing strictly on injected `ioDispatcher`), `ensureSnapshotsLoaded()` prevents wiping valid equipment under delayed IO hydration, Compose `mutableStateOf` sport map recomposes cleanly, `collectLatest` cancels superseded scoring, hydrated `showAllBikes`/`showAllShoes` stay synchronous, and equipment snapshots refresh. Tag `@Tst("TST-STB-038.1")`.
  2. *Off-Main-Thread `WorkoutSummariesViewModel` Sort/Filter, Self-Echo Race Guard & Cancellation (`TST-STB-038.2`, `WorkoutSummariesViewModelFilterTest.kt`)*:
     • Verify `workouts` and `getFilteredWorkouts` execute filtering/sorting on injected `defaultDispatcher`, sequential writes A $\to$ B drop stale self-echo A and delayed initial restores without overwriting newer edits, empty clear persists via `setWorkoutFilterCriteria`, external clears propagate when idle, and `saveAsRoute()` rethrows `CancellationException`. Tag `@Tst("TST-STB-038.2")`.
  3. *`SwimWorkoutAdjustCard` Optimistic Rollback Compose UI Verification (`TST-STB-038.3`, `SwimWorkoutAdjustCardRollbackUiTest.kt`)*:
     • Render `SwimWorkoutAdjustCard` via Robolectric `createComposeRule()`, trigger pool-length and `+1`/`-1` adjustments with `onAdjust` returning `false`, throwing a non-cancellation exception, and throwing `CancellationException`, and verify `selectedPoolLength`/`selectedLengths` revert cleanly (and `CancellationException` rethrows) with `isRecalculating` reset to `false` (plus persistence on `true`). Tag `@Tst("TST-STB-038.3")`.
  4. *Shared `CoroutineSafety`, `WorkoutRepository` / `TrackOnMapScreen` Cancellation Propagation & Receiver Teardown (`TST-STB-038.4`, `CoroutineSafetyAndCancellationTest.kt`, `WorkoutRepositoryConcurrencyTest.kt`)*:
     • Verify `runCatchingCancellable` and `rethrowIfCancellation` rethrow `CancellationException` across `WorkoutRepository` (`suspend` + `launch` + `runCatching`) and `TrackOnMapScreen` (`:394`, `:801`, `:830`), verify `WorkoutRepository.resetForTesting()` cleanly unregisters both receivers and `init` tolerates partial registration failure, verify `WorkoutClimbIngestionCoordinator` cleanup/dedup delegation, and verify LoC ceilings (`WorkoutRepository.kt <= 5,115`), `:app:detekt`, & `DetailedDesignParityContractTest`. Tag `@Tst("TST-STB-038.4")`.
  5. *Demand-Driven `PeriodsRepository` & `PeriodsViewModel` Sharing & Cancellation Safety (`TST-STB-038.5`, `PeriodsRepositorySyncTest.kt`, `PeriodsViewModelTest.kt`, `PeriodReactiveProjectionTest.kt`, `TcxImportPeriodAndClusterIntegrationTest.kt`)*:
     • Verify `allWorkouts` emissions trigger `0` `buildGroupedPeriods` recomputations when `groupedPeriods` and `filteredGroupedPeriods` have zero active subscribers (including after unsubscribing past timeout), immediate 4-granularity projection upon subscription, and `CancellationException` propagation. Tag `@Tst("TST-STB-038.5")`.

---

### TST-PRO-149: **`auto_gate` `--skip-tests --advance-jira` Closure, Jira Tier Cross-Check, Baseline Ratchet & Lint Ingress Suite (`ATT-10125`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-149` (`REQ-PRO-149.1`–`REQ-PRO-149.4`)
- **Component**: `tools/auto_gate.py`, `tools/check_static_analysis_baselines.py`, `tools/test_auto_gate.py`, `tools/test_check_static_analysis_baselines.py`, `app/lint-baseline.xml`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-10125`
- **Test Description**:
  1. *`--skip-tests --advance-jira` Bypass Closure (`TST-PRO-149.1`, `tools/test_auto_gate.py`)*:
     • Verify `run_automated_gates()` and `auto_gate.main()` set `skip_tests_blocked = True` and `verdict = "FAIL"` when `--skip-tests --advance-jira` is passed without `--write-bundle` for changed prod/test files (including `--reuse-junit-xmls` with Python changes or `0` reused Android XMLs), preventing `advance_jira_after_auto_gate()`, while preserving plain `--skip-tests` dry runs. Tag `@tst("TST-PRO-149.1")`.
  2. *Jira Risk-Tier Anti-Downgrade Cross-Check (`TST-PRO-149.2`, `tools/test_auto_gate.py`)*:
     • Verify `auto_gate` rejects `--tier tier-c` (or `--tier tier-b`) when Jira `customfield_10206` or `labels` declares `tier-a`/`tier-b` and `advance_jira=True` (blocking Jira advancement and exiting `1`), permits exact matches and upward escalations, and safely skips network lookup when `.env.jira*` is absent in isolated temp repos. Tag `@tst("TST-PRO-149.2")`.
  3. *Ratcheted Detekt/Lint Ceilings & Pruned Baseline (`TST-PRO-149.3`, `tools/test_check_static_analysis_baselines.py`, `ReleaseCiAndLintConfigContractTest.kt`)*:
     • Verify `DEFAULT_DETEKT_CEILING == 8168`, `DEFAULT_LINT_CEILING == 128` matching the pruned `app/lint-baseline.xml` issue count (`216 -> 128`, `0` `Recycle`, `0` `:app:lintDebug` errors), and `ReleaseCiAndLintConfigContractTest` enforces `1..8168` and `0..128`. Tag `@tst("TST-PRO-149.3")`.
  4. *Android Lint Ingress Gate (`TST-PRO-149.4`, `tools/test_auto_gate.py`, `tools/test_check_static_analysis_baselines.py`)*:
     • Verify `auto_gate.py` runs `static_analysis_baselines` ratchet automatically when baseline XMLs are present (failing on baseline growth or `Recycle`), `parse_lint_xml()` / `run_lint_check()` fast-skip on non-Android edits and detect errors in modified Android files, and Tier-2 `Schichtwechsel` docs include `:app:lintDebug`. Tag `@tst("TST-PRO-149.4")`.

---

### TST-STB-039: **Aftermath Crop State Freshness, Null-Island/§2.4 Crop Apex Parity, JSON Backup & Numerical NaN/OOM Resilience Suite (`ATT-10153`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-039` (`REQ-STB-039.1`–`REQ-STB-039.5`)
- **Component**: `CropWorkoutModels.kt`, `CropWorkoutViewModel.kt`, `CropWorkoutScreen.kt`, `WorkoutRepository.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutClusterEngine.kt`, `TelemetryHistogramCalculator.kt`, `HrvThresholdEstimator.kt`, `HrvZoneComparisonMath.kt`, `HrvThresholdSummaryCard.kt`, `CardioPowerDynamicsCard.kt`, `PeriodBarGraph.kt`, `AltitudeFormatter.kt`, `CropWorkoutViewModelTest.kt`, `CropWorkoutScreenUiTest.kt`, `WorkoutCropExtremaRecomputerTest.kt`, `TelemetryHistogramCalculatorTest.kt`, `HrvThresholdEstimatorTest.kt`, `HrvThresholdSummaryCardNonFiniteUiTest.kt`, `CardioPowerDynamicsCardTest.kt`, `PeriodBarGraphTest.kt`, `PeriodBarGraphNonFiniteUiTest.kt`
- **Jira**: `ATT-10153`
- **Test Description**:
  1. *Fresh `CropWorkoutViewModel` Reopen Reload & Actual `BSportType` Preview (`TST-STB-039.1`, `CropWorkoutViewModelTest.kt`, `CropWorkoutScreenUiTest.kt`)*:
     • Verify reopening `CropWorkoutScreen` (toggle visible -> dismiss after cancel OR after successful crop -> reopen with same `workoutId` & cached VM) triggers `reloadIfStale()`, clears stale `points`/`startIndex`/`endIndex`, reloads fresh post-crop sample points with `0..lastIndex`, preserves active `isCropping` guard, resolves actual `BSportType` (`RUN`/`BIKE`/`UNKNOWN`) onto `CropWorkoutUiState`, and renders `CropWorkoutScreen` via Robolectric `createComposeRule()` passing non-BIKE `BSportType` to `MapTrack`. Tag `@Tst("TST-STB-039.1")`.
  2. *`getCropSamplePoints` Null-Island Filtering, `§2.4` Bipolar Crop Apex Parity & `JSONObject` Backup (`TST-STB-039.2`, `WorkoutCropExtremaRecomputerTest.kt`)*:
     • Verify `WorkoutRepository.getCropSamplePoints()` returns `latLng == null` for `(0.0, 0.0)`, near-zero (`1e-6`), `NaN`/`Infinity`, and out-of-range coordinates while keeping valid fixes and row order intact; verify `WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema()` and end-to-end `cropWorkout()` on a point-to-point $A \to B$ workout (`d(start, end) >= 150 m`) persist `LINE_DISTANCE_m` `MAX` apex matching `WorkoutClusterEngine.findApexFromPoints(start, validLatLngs, end)` (midpoint/detour apex, NOT `end`) while closed loops remain unchanged; verify crop backup JSON serialization via `JSONObject` round-trips special characters (`"`, `\`, newlines) cleanly. Tag `@Tst("TST-STB-039.2")`.
  3. *`TelemetryHistogramCalculator` Non-Finite Rejection & Bounded Bin Allocation (`TST-STB-039.3`, `TelemetryHistogramCalculatorTest.kt`)*:
     • Verify `calculateGradeHistogram()` ignores `NaN`/`+/-Infinity`/`dt <= 0L` and caps allocated bins at `<= MAX_HISTOGRAM_BINS` (`1_000`) on extreme finite grades (`-1e9`, `+1e9`, `Double.MAX_VALUE`) with zero OOM or `NegativeArraySizeException`; verify `computeLinearMarginalHistogram()` rejects `Double.NaN`/`Infinity` values (zero bin-0 pollution), rejects non-finite bounds, and caps huge `numBins`; verify `calculateHistogram()` bounds bins on `Int.MAX_VALUE` power spikes. Tag `@Tst("TST-STB-039.3")`.
  4. *`HrvThresholdEstimator`, `HrvZoneComparisonMath` & `HrvThresholdSummaryCard` Non-Finite Safety (`TST-STB-039.4`, `HrvThresholdEstimatorTest.kt`, `HrvThresholdSummaryCardTest.kt`)*:
     • Verify `HrvThresholdEstimator.estimateThresholds()` filters `NaN`/`Infinity` `hrvDfaA1`, `hrvArtifactRate`, and `speedMps`/`intensity`, never emitting `NaN`/`Infinity` thresholds, slope, intercept, or `rSquared`; verify `HrvZoneComparisonMath` and Robolectric `createComposeRule()` rendering of `HrvThresholdSummaryCard` tolerate injected `NaN`/`Infinity` `intensity`, `rSquared`, and `percentHrMax` with zero `IllegalArgumentException` crashes. Tag `@Tst("TST-STB-039.4")`.
  5. *`CardioPowerDynamicsCard`, `PeriodBarGraph` & `AltitudeFormatter` Non-Finite Guarding (`TST-STB-039.5`, `CardioPowerDynamicsCardTest.kt`, `PeriodBarGraphTest.kt`)*:
     • Verify Robolectric `createComposeRule()` rendering of `CardioPowerDynamicsCard` with `NaN`/`+/-Infinity` fields (`hr200Start`, `tauStart`, `hr200End`, `tauEnd`, `deltaHr200`, `deltaTau`, `rmseStart`, `r2Start`, `aerobicSlope*`) never throws and shows safe fallback; verify `PeriodBarGraph` (`formatMetricValue`, `calculateSportSegments`, Compose rendering with `NaN`/`Infinity` `distanceMeters`) and `AltitudeFormatter.formatCompactWithUnits(Double.MAX_VALUE, MyUnits.IMPERIAL)` never crash. Tag `@Tst("TST-STB-039.5")`.

---

### TST-PRO-150: **Schichtwechsel Memory Hygiene, `language_server` RSS Boundary Guard, Master Rotation Telemetry & Opt-In Chat Pruning Suite (`ATT-10241`, `ATT-10350`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-150` (`REQ-PRO-150.1`–`REQ-PRO-150.5`)
- **Component**: `tools/agent_emulator.py`, `tools/host_memory_hygiene.py`, `tools/archive_schicht_chats.py`, `tools/test_agent_emulator.py`, `tools/test_host_memory_hygiene.py`, `tools/test_archive_schicht_chats.py`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/rules/aspice_governance.md`, `docs/management/tooling_and_doc_inventory.md`
- **Jira**: `ATT-10241`, `ATT-10350`
- **Test Description**:
  1. *Emulator Shutdown Subcommand & Physical-Phone Isolation (`TST-PRO-150.1`, `tools/test_agent_emulator.py`)*:
     • Verify `agent_emulator.py shutdown` acquires `/tmp/att_emulator.lock`, invokes `adb -s <emu> emu kill` only on `emulator-*` serials with graceful fallback when `emu kill` fails/times out, exits `0` cleanly when no emulator is running, and never targets physical USB serials. Tag `@tst("TST-PRO-150.1")`.
  2. *`language_server` RSS+Swap Boundary Guard, Non-Blocking Continue & Deduplicated Jira PO Alert (`TST-PRO-150.2`, `tools/test_host_memory_hygiene.py`)*:
     • Verify `/proc/<pid>/status` `VmRSS` + `VmSwap` multi-PID summation, zero swap, missing `/proc` / non-Linux graceful handling, `MemAvailable` parsing from `/proc/meminfo`, invalid threshold (`<= 0`) rejection, below-threshold exit `0` with zero trigger writes, above-threshold atomic `restart_requested.json` write when external helper marker/systemd is detected, always-continue exit `0` (`notify_continue`) + create-once vs. comment-update + `rank-top` deduplication for `host-memory-hygiene-alert` (`Verbesserung`, `ATT-232`, `human-execution,host-memory-hygiene-alert,tier-c`, assigned `human`, `add_to_sprint=False`) when no helper is installed, fail-open `stderr` warning + exit `0` on Jira outages, `--no-jira` / `--dry-run` suppression, and non-zero refusal with zero trigger writes when any `sprint/*` branch exists or `schicht_master_state.json` is non-`IDLE` or corrupted. Tag `@tst("TST-PRO-150.2")`.
  3. *Master Transcript Rotation Telemetry & Deduplicated Jira PO Alert (`TST-PRO-150.3`, `tools/test_host_memory_hygiene.py`)*:
     • Verify step count and byte-size extraction on sample transcript files (including missing/empty transcripts), emission of rotation/`/compact` advisory when `steps > 500` or weekly boundary is signaled, create-once vs. comment-update + `rank-top` deduplication for `master-transcript-rotation-alert` (`Verbesserung`, `ATT-232`, `human-execution,master-transcript-rotation-alert,tier-c`, assigned `human`, `add_to_sprint=False`), fail-open exit `0` on Jira error, and `--no-jira` / `--dry-run` behavior. Tag `@tst("TST-PRO-150.3")`.
  4. *Opt-In Archived Conversation Pruning & Safety Invariants (`TST-PRO-150.4`, `tools/test_archive_schicht_chats.py`)*:
     • Verify default invocation without `--prune-archived-older-than-days` never calls `DeleteConversation`; verify `--prune-archived-older-than-days <N>` rejects `N < 1`, respects `--dry-run` with zero deletes, and deletes strictly `archived == true` + `RUN_STATE_IDLE` + `schicht`/`stage6` allowlisted chats older than `N` days while preserving Master, pinned, starred, current `ANTIGRAVITY_CONVERSATION_ID`, unmatched PO chats, and non-older archived chats (plus unreachable `ConversationService` best-effort handling). Tag `@tst("TST-PRO-150.4")`.
  5. *Governance, Skills & Rule 8.10 Inventory Contracts (`TST-PRO-150.5`, `tools/test_host_memory_hygiene.py`, `tools/verify_skills.py`)*:
     • Verify `sprint-planner/SKILL.md`, `schicht-orchestrator/SKILL.md` (Phase C Step 3 always-continue + Jira notification contract), `aspice_governance.md` (resilient version check `>= 1.0.44` + `Rule 2.2`), and `tooling_and_doc_inventory.md` (`host_memory_hygiene.py` registered citing the 2026-12-06/07 OOM outage) pass skill and governance checks alongside stdlib-only AST enforcement. Tag `@tst("TST-PRO-150.5")`.

---

### TST-STB-040: **`ui/tracking/` ViewModel Leak, Off-Screen 1-Hz Gating, Off-Main SQLite, Edit-Cache & Null-Safety Suite (`ATT-10149`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-040` (`REQ-STB-040.1`–`REQ-STB-040.4`)
- **Component**: `TrackingViewModel.kt`, `SensorFieldState.kt`, `TrackingTabGridContent.kt`, `EditSensorFieldViewModel.kt`, `EditSensorFieldDialog.kt`, `TrackingTabsViewModel.kt`, `ControlTrackingViewModel.kt`, `ControlTrackingScreen.kt`, `TrackingTabsScreen.kt`, `SensorGridScreen.kt`, `BANALServiceRepository.kt`, `TrackingViewModelLifecycleAndConcurrencyTest.kt`, `TrackingTabGridContentLifecycleTest.kt`, `EditSensorFieldViewModelTest.kt`, `EditSensorFieldZoneDisplayTest.kt`, `TrackingTabsViewModelLocationTest.kt`, `TrackingTabsViewModelTest.kt`, `ControlTrackingViewModelTest.kt`, `ControlTrackingPermissionTest.kt`, `UiTrackingSafetyContractTest.kt`
- **Jira**: `ATT-10149`
- **Test Description**:
  1. *`TrackingViewModel` Sparkline Unregistration, `_isUiActive` Gating & Concurrency (`TST-STB-040.1`, `TrackingViewModelLifecycleAndConcurrencyTest.kt`, `TrackingViewModelSparklineTest.kt`, `TrackingViewModelMmpTest.kt`, `TrackingViewModelHrvTest.kt`)*:
     • Verify `removeSparklineBuffer(id)` is called when a `showGraph` tile is removed/toggled off and for all owned IDs on `onCleared()`; verify `_isUiActive == false` halts 1-Hz telemetry/sparkline/W'-heartbeat/elevation processing and cancels `wPrimeStaleJob` while keeping 0-Hz config sparkline registration alive, and `_isUiActive == true` resumes cleanly; verify reactive `activityType` updates zone resolution; verify structural key equality separates colliding 32-bit hashes; verify `"Best Sensor"` (`deviceName == null`) `HRV_ARTIFACT_RATE` gating uses non-null sentinel in `ConcurrentHashMap` with zero NPE; verify serialized `ioDispatcher` benchmarks, single HRV provider lookup/tick, and unswallowed `CancellationException` across all 5 catch sites. Tag `@Tst("TST-STB-040.1")`.
  2. *`EditSensorFieldViewModel` Dialog-Scoped Teardown, Save Survival, Reopen Reset & Null-Safe `initialConfig` (`TST-STB-040.2`, `TrackingTabGridContentLifecycleTest.kt`, `EditSensorFieldViewModelTest.kt`, `EditSensorFieldZoneDisplayTest.kt`)*:
     • Verify Robolectric `createComposeRule()` mounting/dismissing `EditSensorFieldDialog` in `TrackingTabGridContent` clears its dialog-scoped `ViewModelStore` (`onCleared()` executes, zero Activity-store retention); verify `saveChanges()` followed immediately by `store.clear()` completes delayed SQLite (`updateSensorFieldConfig`/`insertSensorFieldConfig`) and DataStore (`ZoneDisplayOptionsDraft`) persistence intact (`UNDISPATCHED` + `NonCancellable`); verify cancel+reopen on a reused `EditSensorFieldViewModel` resets `sensorType`, `viewSize`, `device`, `filter`, `showGraph`, and `zoneDisplayDraft`; verify calling `onFilterConfigDismissed()` before async `loadInitialState()` completes never throws `UninitializedPropertyAccessException`. Tag `@Tst("TST-STB-040.2")`.
  3. *`TrackingTabsViewModel` Pure `combine` -> Sequential `.map`, Safe `calibrateAltitude` & Off-Main Cold Bell (`TST-STB-040.3`, `TrackingTabsViewModelLocationTest.kt`, `TrackingTabsViewModelTest.kt`)*:
     • Verify `locationCalibrationStatus` uses pure 6-flow `combine(...)` -> sequential `.map` reacting to `trackingMode` and `currentAltitude` changes and emitting fresh post-calibration `isCalibrated == true` without holding `calibrationLock` across `calibrateAltimeter()`; verify `calibrateAltitude(Double.NaN)` / `Infinity` no-ops, repo exceptions are contained, and `CancellationException` propagates; verify cold `triggerBellRing()` / `triggerBellRoll()` dispatches synthesis to `bellPrewarmDispatcher` (zero Main-thread synthesis), warm taps ring synchronously, and quick-release `stopBellRoll()` cancels pending roll. Tag `@Tst("TST-STB-040.3")`.
  4. *Off-Main SQLite (`emptyList()`-Safe), Dead-Code Removal & Force-Unwrap Elimination (`TST-STB-040.4`, `ControlTrackingViewModelTest.kt`, `ControlTrackingPermissionTest.kt`, `ControlTrackingDeadPairingRemovalTest.kt`, `UiTrackingSafetyContractTest.kt`, `RepositoryUiCleanlinessContractTest.kt`)*:
     • Verify `ControlTrackingViewModel` constructor and `onStartTracking()` execute zero SQLite queries on `Dispatchers.Main` (unified injected `ioDispatcher` with `AtomicBoolean` double-tap guard), initial `allDevices == emptyList()` never clobbers async seeded `true` values (`hasPairedRemoteDevices`, `hasPairedLocationSensors`), `dismissBackgroundReliabilityPrompt()` propagates `CancellationException`, dead `vehicleDrivingAlertState` + 3 methods are absent, `checkOrInitializeLocationDevices()` delegates to `BANALServiceRepository`, `ControlTrackingScreen` uses `androidx.preference.PreferenceManager`/`findActivity()`/`onLocationPermissionGranted`, and `SensorGridScreen`/`TrackingTabGridContent`/`EditSensorFieldDialog` contain zero cited `!!` or public `dummyLocationFlow`/`dummySegmentsFlow` fields. Tag `@Tst("TST-STB-040.4")`.

---

### TST-PRO-151: **Dependency-Based Regression Test Selection, Tiered `<= 80`-Suite Hub Fan-Out Cap, `--reuse-junit-xmls` Freshness & Un-Gated Fix-Up Guard Suite (`ATT-9518`, `ATT-10319`, `ATT-10334`, `C-04`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-151` (`REQ-PRO-151.1`–`REQ-PRO-151.4`)
- **Component**: `tools/auto_gate.py`, `tools/verify_requirement_governance.py`, `tools/parallel_sprint_lock.py`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_parallel_sprint_lock.py`, `tools/sprint_metrics.py`, `tools/method_scorecard.py`
- **Jira**: `ATT-9518`, `ATT-10319`, `ATT-10334`
- **Test Description**:
  1. *Dependency-Based Regression Test Selection & Bounded 1-Hop Hub Fan-Out (`TST-PRO-151.1`, `tools/test_auto_gate.py`)*:
     • Verify `select_dependent_tests()` discovers Kotlin/Java tests referencing modified top-level declarations, same-package callers without explicit imports, explicit/wildcard imports across packages, 1-hop `main -> main` transitive callers, shared-infrastructure (`TrainingApplication`, `TrackerService`, `BANALService`, `BaseDatabaseManager`, `DatabaseSchemaRegistry`, `SensorType.java`), `docs/system/*.md`, `app/build.gradle`/`AndroidManifest.xml`, and `strings*.xml` escalations, and transitive AST reverse-dependency Python tests (`tools/*.py` -> `tools/test_*.py`).
     • Verify hub-file selection enforces the 3-tier `<= max(80, len(tier0))` budget under default `MAX_ANDROID_SUITES_PER_TICKET = 80`: Tier 0 (modified tests, same-package `<Stem>*Test` / `*<Stem>*Test`, and mandatory contract/localization/integration escalations) is 100% untruncated even when `len(tier0) > 80`; Tier 1 (same-package before subpackage direct callers) precedes Tier 2 (direct cross-package -> `DATABASE_INFRA`/`SHARED_INFRA` subtree -> 1-hop `main -> main` transitive callers, lexical FQCN tie-breaker); tightened `stem_pat.search(text)` restricts raw stem substring matching to package-less/same-package tests (rejecting cross-package comment/fixture mentions); `--max-android-suites`, `--no-suite-cap`, and `0` retain 100% of direct + transitive suites; and `evidence_summary.json` + gate report markdown record `suites_capped`, `tier0_count`, `tier1_count`, `tier2_selected_count`, `deferred_direct_hub_suite_count`, and `deferred_transitive_suite_count` (alongside `transitive_suites_capped` & `deferred_transitive_suites_count`). Tag `@tst("TST-PRO-151.1")`.
  2. *Un-Gated Fix-Up & `chore(...)` Smuggling Refusal (`TST-PRO-151.2`, `tools/test_verify_requirement_governance.py`, `tools/test_parallel_sprint_lock.py`)*:
     • Verify `verify_commit_hygiene()` rejects un-ticketed fix-ups and `chore(...)` commits smuggling `app/src/`, `tools/`, `app/build.gradle`, or test files (even when `chore(baseline):` or mentioning a ceremony `ATT-*` key) while preserving legitimate `chore(ceremony1|ceremony2|metrics|baseline)` non-code commits and `Interactive-PO:` overrides; verify `parallel_sprint_lock.py --merge-ticket` refuses non-`ATT-*` keys, `chore(...)` code/test merges, and non-numeric `ATT-*` Stage-6 bypasses when Jira env is present. Tag `@tst("TST-PRO-151.2")`.
  3. *Gate Defect Yield Metric Parity (`TST-PRO-151.3`, `tools/test_auto_gate.py`, `tools/test_method_scorecard.py`, `tools/test_sprint_metrics.py`)*:
     • Verify `sprint_metrics.py` & `method_scorecard.py` gate-yield metrics (`gate_3` revision rate, Stage 6 bounce rate, `process-escape` count) pass without regression. Tag `@tst("TST-PRO-151.3")`.
  4. *`--reuse-junit-xmls` Commit-SHA & Mtime Freshness (`TST-PRO-151.4`, `tools/test_auto_gate.py`)*:
     • Verify `_find_reusable_junit_xmls()`, `collect_reused_junit_xmls()`, and `run_android_tests(..., reuse_junit_xmls=True)` reject cached JUnit XMLs predating `HEAD` commit timestamp, modified source/test `mtime`, or recorded `auto_gate_junit_stamp.json` commit SHA (including same-second commit advances), falling back cleanly to Gradle execution or failing loudly under `--skip-tests`, while reusing genuinely fresh XMLs written after the current `HEAD` commit & edits. Tag `@tst("TST-PRO-151.4")`.

---

### TST-PRO-152: **Stakeholder Requirements (`SYS.1`), Pure Black-Box `SYS.2`, Bidirectional `SYS <-> SWE` & `SYS.3` State/Rationale Contract Suite (`ATT-9521`, `C-07`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-152` (`REQ-PRO-152.1`–`REQ-PRO-152.4`)
- **Component**: `docs/system/stakeholder_requirements.md`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system/system_architecture.md`, `docs/system/system_context.md`, `docs/system/system_software_traceability.md`, `docs/system_requirements.md`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `tools/test_doc_and_system_contracts.py`, `SystemLiveTrackingRequirementsContractTest.kt`, `SystemDataExchangeRequirementsContractTest.kt`, `SystemArchitectureDesignContractTest.kt`, `SystemContextContractTest.kt`
- **Jira**: `ATT-9521`
- **Test Description**:
  1. *Stakeholder Requirements & `STK <-> SYSREQ` Bidirectional Traceability (`TST-PRO-152.1`, `tools/test_verify_requirement_governance.py`, `tools/test_doc_and_system_contracts.py`)*:
     • Verify `docs/system/stakeholder_requirements.md` (`DOC-SYS-STK`, `Status: Reviewed`, `Approver: Pending PO Sign-Off`) declares `STK-001`..`STK-012`, every `SYSREQ-*` traces upward to `>= 1` declared `STK-*`, every `STK-*` is refined by `>= 1` `SYSREQ-*`, and dangling/missing `STK-*` citations fail closed in `verify_system_software_traceability()`. Tag `@tst("TST-PRO-152.1")`.
  2. *Pure Black-Box `SYS.2` Statements & `BP3` Analysis (`TST-PRO-152.2`, `SystemLiveTrackingRequirementsContractTest.kt`, `SystemDataExchangeRequirementsContractTest.kt`, `tools/test_doc_and_system_contracts.py`)*:
     • Verify all 21 `SYSREQ-*` statements contain zero `.kt`/`.java`/`.xml` filenames or internal executor/constant leaks (`ScheduledExecutorService`, `mDbExecutor`, `INITIAL_RECONNECT_DELAY_MS`, `WATCHDOG_TIMEOUT_MS`, etc.), declare `* **Stakeholder Requirement(s)**:` and `* **Analysis**:` (Feasibility, Risk, Interdependencies), and preserve grounded component links in `* **Traced Software Components**:` / matrices. Tag `@Tst("TST-PRO-152.2")` / `@tst("TST-PRO-152.2")`.
  3. *Meaningful Pruned `SYS <-> SWE` Allocation & Explicit Per-Prefix Tailoring Rationale (`TST-PRO-152.3`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `SYSREQ-TRK-004` is semantically pruned (zero unrelated map styling / aftermath showcase links), forward `SYS -> SWE` tables match reverse `- **System Requirement(s)**:` links 100% (`0` reverse-only or forward-only mismatches), and `SWE_DERIVED_PREFIX_RATIONALES` documents every non-`SYSTEM_REFINED_PREFIXES` prefix in parity with `docs/system/system_software_traceability.md` §3.1 (failing closed on undocumented prefixes or empty rationales). Tag `@tst("TST-PRO-152.3")`.
  4. *`SYS.3` State Model, Architectural Rationale & Contradiction Resolution (`TST-PRO-152.4`, `SystemArchitectureDesignContractTest.kt`, `SystemContextContractTest.kt`)*:
     • Verify `docs/system/system_architecture.md` declares a Mermaid `stateDiagram-v2` covering all system operating modes (`IDLE`, `PRE_WORKOUT_ARMED`, `ACTIVE_RECORDING`, `AUTO_PAUSED`, `MANUAL_PAUSED`, `CRASH_RECOVERY_PENDING`, `POST_PROCESSING_FINALIZATION`, `OFFLINE_SYNC_DEFERRED`), host HW/HAL vs. OS split, Architectural Design Rationale & Alternatives Considered, and unified `<= 500 ms` safety alert latency matching `SYS-VRF-006`, while `system_context.md` & `system_architecture.md` carry zero stale `health` FGS / `Firebase Analytics` contradictions and pass `Rule 8.7` code-grounding. Tag `@Tst("TST-PRO-152.4")`.

---

### TST-STB-041: **`ui/tracking/` Snapshot-State Purity, Fallback Recovery Dialog & Numerical/Concurrency Resilience Suite (`ATT-10147`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-041` (`REQ-STB-041.1`–`REQ-STB-041.4`)
- **Component**: `TrackingTabsScreen.kt`, `TrackingTabsPageResolver.kt`, `ControlTrackingViewModel.kt`, `ZoneGaugeBar.kt`, `PedalPowerBalanceBar.kt`, `RadarEdgeOverlay.kt`, `RadarTopDownVehicleMarker.kt`, `LocationCalibrationBadge.kt`, `LiveSparklineBuffer.kt`, `TrackingTabsPageResolverTest.kt`, `TrackingTabsFallbackAndPurityUiTest.kt`, `ControlTrackingViewModelTest.kt`, `ZoneGaugeAndPedalBalanceResilienceUiTest.kt`, `RadarEdgeOverlayTest.kt`, `RadarTopDownVehicleMarkerTest.kt`, `LocationCalibrationBadgeUiTest.kt`, `LiveSparklineBufferTest.kt`, `LiveSparklineBufferSpanTest.kt`
- **Jira**: `ATT-10147`
- **Test Description**:
  1. *Snapshot-State Composition Purity (`TST-STB-041.1`, `TrackingTabsPageResolverTest.kt`, `TrackingTabsFallbackAndPurityUiTest.kt`)*:
     • Verify `PagerTransitionHolder` resolves and commits identical `REQ-UI-435` initial page indices across `TRACKING`/`CONFIGURATION`/`PREVIEW`, tab count mutations, and `activityType` switches without overwriting `lastKnownPage` on unchanged-key recompositions; verify via Robolectric Compose + `Snapshot.observe(writeObserver = ...)` that zero `MutableState` snapshot writes occur inside `remember {}` during composition. Tag `@Tst("TST-STB-041.1")`.
  2. *Non-Blocking, Context-Safe Fallback Recovery Dialog (`TST-STB-041.2`, `ControlTrackingViewModelTest.kt`, `TrackingTabsFallbackAndPurityUiTest.kt`)*:
     • Verify `ControlTrackingViewModel.loadFallbackRecoveryDiagnosis()` invokes `killReasonResolver` strictly on injected `ioDispatcher`, caches across recomposition/rotation, cancels in-flight jobs on `clearFallbackRecoveryDiagnosis()`, and falls back to `KillReason.GENERIC_UNFINISHED` on non-cancellation exceptions; verify `chooseStartRecovery()` sets `resumeFromCrash=false` and dispatches `discardOrFinishUnfinishedWorkout()` to `ioDispatcher`, and `chooseResumeRecovery()` guards `isTracking()` & `hasUnfinishedWorkout()` before setting `resumeFromCrash=true` and dispatching package-scoped `REQUEST_START_TRACKING`; verify Robolectric Compose `TrackingTabsScreen` fallback recovery dialog with `mainActivity == null` loads diagnosis off-Main and executes Start New & Resume actions. Tag `@Tst("TST-STB-041.2")`.
  3. *Narrow-Width & Non-Finite Guards in Gauges, Radar & Calibration Badge (`TST-STB-041.3`, `ZoneGaugeAndPedalBalanceResilienceUiTest.kt`, `RadarEdgeOverlayTest.kt`, `RadarTopDownVehicleMarkerTest.kt`, `LocationCalibrationBadgeUiTest.kt`)*:
     • Verify `calculateClampedNeedleCenterX` and Robolectric `createComposeRule()` rendering of `ZoneGaugeBar` & `PedalPowerBalanceBar` at `0.dp`, `1.dp`, `2.dp` widths (high density `3f`) and with `NaN`/`±Infinity` `needleFraction`, `indicatorFraction`, `segmentWeights`, and `thresholdMarkers` throw zero exceptions and use `LocalDensity`; verify `RadarOverlayMath` and Robolectric Compose rendering of `RadarEdgeOverlay` (Compact Strip, Smart Overlay Compact Badge, Smart Overlay Top-Down), `RadarTopDownVehicleMarker`, and `LocationCalibrationBadge` tolerate `NaN`/`±Infinity` `rangeMeters`, `maxRangeMeters`, `lateralOffsetMeters`, viewport dimensions, and `referenceAltitude` with zero crash (and `LocationCalibrationBadge` falls back cleanly to `"--"` preserving `ATT-10151` calibrated format parity). Tag `@Tst("TST-STB-041.3")`.
  4. *Non-Finite Rejection & Deadlock-Free `LiveSparklineBuffer.transferFrom()` (`TST-STB-041.4`, `LiveSparklineBufferTest.kt`, `LiveSparklineBufferSpanTest.kt`)*:
     • Verify `addSample(Float.NaN / +Inf / -Inf)` and `backfillHistoricalSamples(...)` with mixed non-finite entries ignore invalid values without mutating stored samples or `currentSpanSeconds`; verify `decimateFullWorkout()` with `Float.MAX_VALUE` pairs remains finite; verify `buffer.transferFrom(buffer)` is a safe no-op; verify multi-threaded concurrent bidirectional `a.transferFrom(b)` / `b.transferFrom(a)` stress test completes within timeout with zero deadlock. Tag `@Tst("TST-STB-041.4")`.

---

### TST-PRO-153: **Weekly Baseline Clean-Tree Binding, Ancestry Enforcement, Drift Reporting, `PASS (reconciled)` Labeling, SHA-256 Manifest & KW48 `INVALID` Annotation Suite (`ATT-10124`, `ATT-10512`, `C49-03`/`C49-12`/`C50-01`/`C50-02`/`C50-08`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-153` (`REQ-PRO-153.1`–`REQ-PRO-153.3`)
- **Component**: `tools/generate_test_evidence.py`, `tools/verify_requirement_governance.py`, `tools/parallel_sprint_lock.py`, `tools/auto_gate.py`, `tools/method_scorecard.py`, `tools/jira_util.py`, `tools/test_generate_test_evidence.py`, `tools/test_verify_requirement_governance.py`, `tools/test_auto_gate.py`, `tools/test_method_scorecard.py`, `docs/engineering/test_evidence/weekly_2026_KW48.md`, `docs/engineering/test_evidence/weekly_2026_KW48.json`
- **Jira**: `ATT-10124`, `ATT-10512`
- **Test Description**:
  1. *Clean-Tree Guard, Commit Reachability, Drift Summary, `PASS (reconciled)` Enum, Scorecard Consumption & SHA-256 Manifest (`TST-PRO-153.1`, `tools/test_generate_test_evidence.py`, `tools/test_method_scorecard.py`)*:
     • Verify `generate_test_evidence` / CLI rejects dirty git trees on `weekly_*` targets (non-zero exit / `ValueError`), permits explicit `--allow-dirty-non-baseline` while recording `"non_baseline_dirty_tree": true`, captures `HEAD` SHA + branch/reachability metadata on clean commits, emits `drift_since_baseline` (`app/src/main` and `app/src/test` changed files) in JSON & Markdown, persists `--first-run-failures` / `--targeted-rerun-suites` / `--rerun-note` in JSON (`rerun_provenance`) & Markdown, labels `overall_result` as `"PASS (reconciled)"` when `first_run_failures > 0` unless `--single-full-green-run` passes on the integrated SHA, writes `weekly_YYYY_KWww.manifest.json` with verified SHA-256 digests of `.json` and `.md`, ensures `load_archived_baseline_test_results()` ignores `*.manifest.json`, and verifies `method_scorecard.py` consumes `PASS (reconciled)`. Tag `@tst("TST-PRO-153.1")`.
  2. *KW48 Kover `INVALID` Retro-Annotation Parity (`TST-PRO-153.2`, `tools/test_generate_test_evidence.py`)*:
     • Verify `docs/engineering/test_evidence/weekly_2026_KW48.md` and `docs/engineering/test_evidence/weekly_2026_KW48.json` both contain explicit `INVALID (worker OOM — ATT-9890)` banner/status and `invalid_reason` while strictly preserving original raw metrics (`40.2%`/`40.2`, `29.13%`/`29.13`, `8,806` tests, critical subsystem percentages). Tag `@tst("TST-PRO-153.2")`.
  3. *Commit/Integration Ancestry Enforcement & `auto_gate` Integrated Commit Binding (`TST-PRO-153.3`, `tools/test_verify_requirement_governance.py`, `tools/test_auto_gate.py`)*:
     • Verify `verify_ticket_evidence_bundle()` and `verify_test_evidence()` fail on post-cutoff / `integrated_commit`-carrying / `require_ancestry=True` bundles when neither `commit`/`commit_sha` nor `integrated_commit` is an ancestor of `HEAD` on sprint/develop refs, pass when an ancestral `integrated_commit` is present, validate `weekly_*.manifest.json` hashes, and preserve pre-cutoff historical KW48–KW50 compatibility; verify `auto_gate.build_evidence_bundle()` stamps `integrated_commit` on `sprint/*`/`develop` runs. Tag `@tst("TST-PRO-153.3")`.

---

### TST-PRO-154: Non-Fail-Fast Governance Aggregation, `--weekly` Mode & Working-Tree REQ Heading Attribution Suite [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-154` (`REQ-PRO-154.1`–`REQ-PRO-154.4`)
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/requirements/req_process_stability_part1.md`, `docs/requirements/req_ui_design_system_part4.md`, `docs/requirements/req_aftermath_periods.md`
- **Jira**: `ATT-10123`
- **Test Description**:
  1. *Non-Fail-Fast `verify_governance()` & `verify_retro_write_allowlist()` (`TST-PRO-154.1`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `verify_governance()` collects and surfaces errors from multiple failing checks in a single run without aborting on the first failure, and `verify_retro_write_allowlist()` evaluates all ceremony commits in range and reports all failing commits together. Tag `@tst("TST-PRO-154.1")`.
  2. *`--weekly` ISO-Week Base Resolution & Fallback (`TST-PRO-154.2`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `--weekly` / `_resolve_weekly_base_ref()` resolves Monday `00:00:00` pre-week commit SHA when prior-week commits exist and falls back cleanly when no pre-week commits exist, and propagates into CLI checks (`--weekly`, `--weekly --check-retro-allowlist`). Tag `@tst("TST-PRO-154.2")`.
  3. *Working-Tree Enclosing `### REQ-` Heading Attribution (`TST-PRO-154.3`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `parse_diff_requirements()` walks backward to the nearest `### REQ-` heading in the working-tree file even when the diff hunk is >3 lines (e.g., 10–30 lines) below the heading (matching `REQ-STB-019.2`), ignores Change History edits without false REQ attribution, and preserves 1-arg synthetic-diff fallback. Tag `@tst("TST-PRO-154.3")`.
  4. *KW49 Unbumped REQ Remediation Verification (`TST-PRO-154.4`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `req_process_stability_part1.md`, `req_ui_design_system_part4.md`, and `req_aftermath_periods.md` headers and Change History entries document `ATT-9938` (`334ce444`) and `ATT-10004` (`3ab77399`) and pass `verify_work_product_headers()`. Tag `@tst("TST-PRO-154.4")`.

---

### TST-STB-042: **`repositories/` `BatchMetadataLoader` Symmetry & Chunking, `WorkoutCropExtremaRecomputer` Sanitization, `WorkoutPauseRepository` Projection & `closePause` Integrity Suite (`ATT-10144`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-STB-042` (`REQ-STB-042.1`–`REQ-STB-042.4`)
- **Component**: `BatchMetadataLoader.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutPauseRepository.kt`, `WorkoutPauseStore.kt`, `BatchMetadataLoaderTest.kt`, `WorkoutCropExtremaRecomputerTest.kt`, `WorkoutPauseRepositoryTest.kt`
- **Jira**: `ATT-10144`
- **Test Description**:
  1. *`BatchMetadataLoader` 9-Map Parity, `> 999` Chunking, Finite Guards & `safeCall` (`TST-STB-042.1`, `BatchMetadataLoaderTest.kt`)*:
     • Verify `loadForSingleWorkout()` populates all 9 `BatchMetadata` maps (`extrema`, `stravaData`, `clusterNames`, `laps`, `sportTypes`, `equipmentNames`, `locationNames`, `athleteMetrics`, `cardioPowerDynamics`) and sets `hasEquipmentNames = true`, `hasLocationNames = true`, `hasCardioPowerDynamics = true` identically to `loadForSnapshots()`.
     • Verify `loadForSnapshots()` with `> 999` (`1,250`) snapshots splits `getExtremaForWorkouts`, `getStravaActivityDataForWorkouts`, `getClusterNamesForIds`, `getLapsForWorkouts`, and `getCardioPowerDynamicsForWorkouts` into `<= 500`-item chunks and merges all results; verify `NaN`/`Infinity`/`1e39` FTP/weight entries fall back cleanly; verify `safeCall` swallows `Exception` while re-throwing `CancellationException` and `Error`. Tag `@Tst("TST-STB-042.1")`.
  2. *`WorkoutCropExtremaRecomputer` Null-Island & Non-Finite Stream Filtering (`TST-STB-042.2`, `WorkoutCropExtremaRecomputerTest.kt`)*:
     • Verify `computeRetainedStats()` over sample rows with Null-Island `(0.0, 0.0)` / `NaN` GPS and `NaN` / `±Infinity` `SPEED_mps`, `HR`, and `POWER` filters out non-finite values and Null-Island coordinates cleanly without throwing or propagating `NaN`/`Infinity` into `extremaRecords` or `CardioPowerDynamicsRecord`, while preserving `tsSec` alignment for valid neighbors. Tag `@Tst("TST-STB-042.2")`.
  3. *`WorkoutPauseRepository` 6-Column Projection & `isFinite()` Guard (`TST-STB-042.3`, `WorkoutPauseRepositoryTest.kt`)*:
     • Verify `WorkoutPauseRepository.getInstance(context)` retroactive sample loading queries strictly the 6 required existing columns (never `SELECT *` over 30+ columns, and tolerating indoor tables missing GPS columns) and converts `NaN`/`Infinity` `latitude`/`longitude`/`distanceM` to `null`. Tag `@Tst("TST-STB-042.3")`.
  4. *`WorkoutPauseStore.closePause` Persisted `START_TIME_MS` Duration Integrity (`TST-STB-042.4`, `WorkoutPauseRepositoryTest.kt`)*:
     • Verify `closePause(pauseId, callerStartTimeMs, endTimeMs)` computes `DURATION_SEC` strictly from the persisted `START_TIME_MS` column (guarded `>= 0`) even when the caller passes an inaccurate/mismatched `callerStartTimeMs` (or negative persisted `START_TIME_MS`), and returns `false` for non-existent or already-closed rows. Tag `@Tst("TST-STB-042.4")`.

---

### TST-STB-043: Repository Persistence Atomicity Suite (`WorkoutSensorMergeRepository`, `RaceResultsStore`, `WorkoutDeletionCoordinator`, `EquipmentRepository`) [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-043` (`REQ-STB-043.1`–`REQ-STB-043.4`)
- **Component**: `WorkoutSensorMergeRepository.kt`, `RaceResultsStore.kt`, `WorkoutDeletionCoordinator.kt`, `EquipmentRepository.kt`, `EquipmentDbHelper.java`, `WorkoutSensorMergeRepositoryTest.kt`, `RaceResultsStoreTest.kt`, `WorkoutDeletionCoordinatorTest.kt`, `EquipmentRepositoryWheelPositionTest.kt`, `EquipmentRepositorySyncTest.kt`
- **Jira**: `ATT-10143`
- **Test Description**:
  1. *`WorkoutSensorMergeRepository` Single-Pass Deadlock-Free Transaction, Missing-Table/Empty-Projection Guard, Valid Timestamp Matching, Cluster Lock & Finite Guards (`TST-STB-043.1`, `WorkoutSensorMergeRepositoryTest.kt`, `WorkoutSensorMergeIntegrationTest.kt`)*:
     • Verify `recomputeMergedSummaries()` computes `MIN`/`MAX`/`AVG` for multiple eligible sensors (incl. `SPEED_mps` distance/time `AVG` and derived `PACE_spm` `1 / speed`) in `<= 1` sample-table aggregate scan, handles missing sample table and empty-projection tables cleanly without SQL errors (still deriving `SPEED_mps` `AVG` & `PACE_spm`), writes `AccumulatedSensors` directly on `txDb` without calling `synchronized` `summariesManager.saveAccumulatedSensorTypes` (deadlock-free), commits summary/extrema/accumulated-sensors inside one `WorkoutSummaries.db` transaction (rolling back completely on mid-transaction failure), rejects non-finite `Double` (`NaN`/`±Infinity` -> `NULL` in `applyMergedSamplesAtomically` and skipped `maxDisp`), skips unparseable timestamps in `queryClosestWindowTarget()` so a valid window match beats a corrupt row (and unparseable target returns `null`), and serializes `assignClusterPreservingMetadata()` under `clusterLock` (checking cluster existence before mutating `CLUSTER_ID`). Tag `@Tst("TST-STB-043.1")`.
  2. *`RaceResultsStore` Standalone-to-Workout In-Place Linking & Cancellation-Safe Exception Handling (`TST-STB-043.2`, `RaceResultsStoreTest.kt`, `WorkoutSummariesRaceResultsMigrationTest.kt`)*:
     • Verify linking an existing standalone row (`id = A > 0L, workoutId = null`) to `workoutId = W` updates row `A` in-place (preserving `_id = A`, total row count = `1`, `0` orphan standalone rows); verify linking standalone `A` to `workoutId = W` when `W` already owns row `B` updates `B` and atomically removes orphaned standalone `A` (total row count = `1`, no `SQLiteConstraintException`); verify `upsertRaceResult` catches SQLite exceptions returning `-1L` while propagating `CancellationException`. Tag `@Tst("TST-STB-043.2")`.
  3. *`WorkoutDeletionCoordinator` Primary Failure Guard, Secondary Step Isolation, Cancellation Safety & Legacy Filename Cleanup (`TST-STB-043.3`, `WorkoutDeletionCoordinatorTest.kt`, `WorkoutDeletionCascadeIntegrationTest.kt`)*:
     • Verify `deleteWorkoutCascade()` and `deleteOldWorkoutsCascade()` return `false` without purging secondary stores, calling `onRemoveFromAllWorkouts(emptySet())`, or emitting `WorkoutMutationEvent` when `summariesManager.deleteWorkout()` returns `false` or throws; verify throwing `lapsDatabaseManager.deleteWorkout()` or `samplesManager.deleteWorkout()` after summary deletion does NOT abort `ExportStatus`/`StravaUpload`/`PolarRawTelemetryPruner`/cache eviction/cluster sync/`WorkoutMutationEvent.Deleted` emission; verify legacy non-blank `fileBaseName` failing `isValidFileBaseName` still triggers `StravaUpload`/sidecar/sample cleanup attempts cleanly and both `CancellationException` and JVM `Error`s propagate. Tag `@Tst("TST-STB-043.3")`.
  4. *`EquipmentRepository` / `EquipmentDbHelper` Atomic Non-Throwing Wheel Swap, Dual Post-Commit Notification, Isolated `deleteEquipment` & Clean `resetForTesting()` (`TST-STB-043.4`, `EquipmentRepositoryWheelPositionTest.kt`, `EquipmentRepositorySyncTest.kt`, `EquipmentDbHelperResilienceTest.kt`)*:
     • Verify `setWheelSensorLink()` / `EquipmentDbHelper.setWheelSensorLinkAtomic()` executes swap + link atomically (zero duplicate `FRONT`/`REAR` slots under concurrent calls, atomic rollback returning `false` on mid-transaction failure without throwing uncaught exceptions, and emitting BOTH `notifyEquipmentLinksChanged(swappedSensorId)` and `notifyEquipmentLinksChanged(sensorId)` strictly post-commit and zero notifications on rollback); verify `deleteEquipment()` isolates throwing `SportTypeEquipmentLinkManager`/`ItpmsCalibrationCarryOverStore` steps and emits `circumferenceHistoryChanged(equipmentId)`; verify `resetForTesting()` cancels the previous instance's `SupervisorJob` (`previous !== newInstance`, preserving same-instance `job`) and resets `_isSyncing` to `false` under lock. Tag `@Tst("TST-STB-043.4")`.

---

### TST-STB-044: `KnownLocationsRepository` Concurrency/Executor Ownership & `RoutesRepository` Paginated Strava Sync, Safe Persistence, Stream Parsing & Off-Main-Thread Lifecycle Suite (`ATT-10142`) [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-044` (`REQ-STB-044.1`–`REQ-STB-044.4`)
- **Component**: `KnownLocationsRepository.kt`, `KnownLocationsDatabaseManager.java`, `RoutesRepository.kt`, `ClimbsDatabaseManager.kt`, `KnownLocationsRepositoryTest.kt`, `RoutesRepositorySyncTest.kt`, `RoutesRepositoryActiveNavigationTest.kt`, `ClimbsDatabaseManagerTest.kt`, `StravaRoutesSyncWorkerTest.kt`
- **Jira**: `ATT-10142`
- **Test Description**:
  1. *`KnownLocationsRepository` Non-Starving DB Thread, Owned-Executor Cleanup, Cancellation & Guarded `mergeLocations` (`TST-STB-044.1`, `KnownLocationsRepositoryTest.kt`, `PersistenceSqliteIntegrationTest.kt`)*:
     • Verify `refreshDem()` blocked inside `elevationService.fetchElevation()` on `ioDispatcher` allows concurrent `loadLocations()` / `updateLocation()` on `dbDispatcher` to complete without blocking; verify `healLegacyNames()` runs `LocationNameResolver.resolveLocationName` on `ioDispatcher` and skips overwriting a location edited or deleted concurrently on `dbDispatcher`.
     • Verify default-constructed `KnownLocationsRepository` (`dbDispatcher = null`) shuts down its owned `"KnownLocationsDB-Thread"` executor on `cancelScopeForTesting()` and `resetForTesting()`, while caller-injected `dbDispatcher` remains open after `cancelScopeForTesting()`; verify `CancellationException` propagates out of `reconcileHitCounts()` / `healLegacyNames()` / `mergeLocations()`; verify `mergeLocations()` returns `false` without DB mutation on `source.id == target.id` / non-positive IDs / DB exception, and `true` on valid merge. Tag `@Tst("TST-STB-044.1")`.
  2. *`RoutesRepository` Multi-Page Strava Pagination, Fail-Closed Orphan Pruning & Reused Token with 401 Retry (`TST-STB-044.2`, `RoutesRepositorySyncTest.kt`, `StravaRouteSyncTest.kt`)*:
     • Verify `syncRoutesFromStrava()` with 150 Strava routes across 2 pages (`page=1` 100 items, `page=2` 50 items) fetches both pages, preserves all 150 IDs in `pruneOrphanStravaRoutes(activeExtIds)`, and calls `StravaHelper.getRefreshedAccessToken()` strictly once across pagination + stream fetches; verify exact-100 boundary fetches `page=2` (`[]`) before pruning.
     • Verify mid-pagination failure (`page=1` 100 items, `page=2` HTTP 500 or `IOException`) returns `false` with `0` calls to `pruneOrphanStravaRoutes(...)`; verify safety-cap hit (`MAX_STRAVA_ROUTE_PAGES` full pages) skips `pruneOrphanStravaRoutes(...)`; verify HTTP `401` triggers at most 1 token refresh + retry when a distinct token is returned. Tag `@Tst("TST-STB-044.2")`.
  3. *`RoutesRepository` `-1L` Insert Guard, Active-Nav & Climb Cleanup on `deleteRoute`, Safe Stream JSON & `null` Polyline Altitude (`TST-STB-044.3`, `RoutesRepositorySyncTest.kt`, `RoutesRepositoryActiveNavigationTest.kt`, `ClimbsDatabaseManagerTest.kt`)*:
     • Verify `insertRoute()` and `syncRoutesFromStrava()` returning `-1L` from `routesDb.insertRoute()` never invoke `WorkoutClusterEngine.learnFromRoute`, `routesDb.updateRouteSummary`, `ClimbDetector.detectClimbs`, or `climbsDb.insertClimbsWithDeduplicationBatch`; verify successful paths use injected `climbsDb`.
     • Verify `deleteRoute(routeId)` calls `climbsDb.deleteClimbsForRoute(routeId)` (with `ClimbsDatabaseManagerTest` real-SQLite test), clears `_activeNavigatedRouteId` and `_isRouteAutoSelected` when deleting the active route while preserving unrelated active routes, and remains resilient if climb deletion throws.
     • Verify `parseStravaRouteStreams()` / `fetchRouteStreams()` skips `JsonNull`, non-array entries, `< 2`-element coords, non-numeric/`NaN`/`Infinity` values, and Null-Island `(0.0, 0.0)` without throwing, retains valid points with `null` altitude when altitude is missing/malformed, and falls back to polyline with `altitude = null` (never `0.0`) when streams are absent or empty. Tag `@Tst("TST-STB-044.3")`.
  4. *`RoutesRepository` Off-Main-Thread `init`/`pruneExpiredRoutes`, Injected `ioDispatcher`, Serialized `refreshRoutes()` with Hoisted DataStore Read & Cancellation (`TST-STB-044.4`, `RoutesRepositorySyncTest.kt`, `RouteClimbsRepositoryTest.kt`, `StravaRoutesSyncWorkerTest.kt`)*:
     • Verify constructing `RoutesRepository` performs `0` synchronous `routesDb.pruneExpiredStravaRoutes()` calls on the caller thread and runs `pruneExpiredStravaRoutes()` strictly on `ioDispatcher` before initial `getAllRoutes()`; verify `suspend pruneExpiredRoutes()` runs on `ioDispatcher` and `StravaRoutesSyncWorkerTest` verifies via `coVerify`.
     • Verify `getRoutePath`, `getRouteById`, `getRouteByClusterId`, `duplicateRouteAsLocal`, `insertRoute`, `getWaypointsForRoute`, `getClimbsForRoute`, `toggleRouteSelection`, `deleteRoute`, and `syncRoutesFromStrava` all execute on injected `ioDispatcher` (zero hardcoded `Dispatchers.IO`).
     • Verify concurrent `refreshRoutes()` calls serialize cleanly under `refreshMutex` without stale `_allRoutes` overwrites, read `TuningPreferencesDataStore.getTuningConfig()` strictly once per refresh across multi-route lists (not N+1), and propagate `CancellationException` unswallowed. Tag `@Tst("TST-STB-044.4")`.

---

### TST-STB-045: `BANALServiceRepository` & `ItpmsSessionCoordinator` Concurrency, Resilience & Numerical Integrity Suite (`ATT-10141`) [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-045` (`REQ-STB-045.1`–`REQ-STB-045.4`)
- **Component**: `BANALServiceRepository.kt`, `BANALServiceModels.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepositoryResilienceTest.kt`, `BANALServiceRepositoryReceiverCleanupRobolectricTest.kt`, `ItpmsSessionCoordinatorResilienceTest.kt`, `BANALServiceRepositoryTest.kt`, `BANALServiceRepositoryHotpathTest.kt`, `BANALServiceRepositorySparklineTest.kt`, `BANALServiceRepositoryItpmsWiringTest.kt`, `BANALServiceRepositoryMultiWheelTpmsTest.kt`
- **Jira**: `ATT-10141`
- **Test Description**:
  1. *1-Hz Observation Loop Isolation & Generation-Fenced Deduplicated Rehydration (`TST-STB-045.1`, `BANALServiceRepositoryResilienceTest.kt`, `BANALServiceRepositoryTest.kt`)*:
     • Verify a runtime exception thrown by `binder.allFilteredSensorData` or `binder.createFilter` on tick 1 is isolated without killing `_serviceBinder.collectLatest`, failed `pendingFilters` entries retry and succeed at the top of tick 2, `delay(1000)` executes strictly outside `try/catch` (zero CPU spin on persistent error), subsequent disconnect/reconnect sessions resume telemetry normally, and unbind cancels immediately.
     • Verify concurrent `checkAndTriggerRehydration()` calls execute strictly once via `AtomicBoolean.compareAndSet`, `clearBreadcrumbs()` / `TrackingMode.READY` occurring either between `checkAndTriggerRehydration()` launch and IO start or during IO / sparkline backfill (`trackLock`-synchronized with `clearSparklineBuffers()`) resurrects zero `_currentTrack` / `_currentPathPoints` / `sparklineBuffers` / `cachedRehydrationSamples` entries, and overlapping historical + live tracks deduplicate cleanly via `mergeRehydratedTrack()` while filtering Null-Island samples. Tag `@Tst("TST-STB-045.1")`.
  2. *`connectionLock` Bind/Unbind Rollback & 6-Receiver Cleanup (`TST-STB-045.2`, `BANALServiceRepositoryResilienceTest.kt`, `BANALServiceRepositoryReceiverCleanupRobolectricTest.kt`, `BANALServiceRepositoryHotpathTest.kt`)*:
     • Verify `bindToBANALService()` decrements `bindReferenceCount` and clears `isBinding` (`if (!bound && !isBoundToBanalService)`) when `bindService()` returns `false` or throws `SecurityException`, enabling subsequent binds and clean unbind-to-zero; verify concurrent `unbindFromBANALService()` and `bindToBANALService()` serialize strictly under `connectionLock` so late `unbindService()` never detaches a newly established binding.
     • Verify under Robolectric (`SDK_INT >= 34`) that `BANALServiceRepository.getInstance(app)` registers all 6 `BroadcastReceiver`s and `resetForTesting(null)` unregisters all 6 cleanly via `LifecycleUtils.safeUnregisterReceiver` (and remains null-safe on Objenesis/MockK instances). Tag `@Tst("TST-STB-045.2")`.
  3. *Atomic Wheel-Cache Swap, Generation-Fenced Refreshes, GPS/Sparkline/Altitude Guards & Thread-Safe `clearLapEvent` (`TST-STB-045.3`, `BANALServiceRepositoryResilienceTest.kt`, `BANALServiceRepositorySparklineTest.kt`, `BANALServiceRepositoryHotpathTest.kt`)*:
     • Verify concurrent `refreshWheelPositionsCache()` never exposes an empty map to `onDualWheelClockTick()` / `resolveCachedWheelPosition()`, `setCachedWheelPosition()` under `wheelCacheLock` bumps `wheelPositionsRefreshGeneration` so an in-flight `init` refresh cannot wipe seeded positions, older out-of-order `refreshWheelPositionsCache()` and `refreshActiveSportTypeId()` (including `force = true` ABA AND synchronous `userLocked` / `activeIds.isEmpty()` fast-path transitions) completions cannot overwrite newer results, and `CancellationException` propagates out of both refresh paths.
     • Verify live GPS rejects `NaN`, `±Infinity`, out-of-range, and Null-Island `(0.0, 0.0)` without mutating `_currentLocation`/`_currentTrack`/`_currentPathPoints`; verify `updateSparklineBuffers()` and `registerSparklineBuffer()` reject `NaN`/`±Infinity` (zero spurious `_sparklineTick`) and never cross-route samples on crafted 32-bit `Objects.hash` collisions; verify `applyRetroactiveAltitudeCorrection()` Case B leaves points `<= t0Ms` untouched, interpolates linearly inside `(t0Ms, t1Ms)`, shifts points `>= t1Ms` by `deltaOffset`, and rejects non-finite/`> 500m` offsets; verify `clearLapEvent()` succeeds from a background thread via `postValue(null)`. Tag `@Tst("TST-STB-045.3")`.
  4. *`ItpmsSessionCoordinator` Cancellation, Post-Persist Snapshot Clearing & Finite Telemetry Guards (`TST-STB-045.4`, `ItpmsSessionCoordinatorResilienceTest.kt`, `BANALServiceRepositoryItpmsWiringTest.kt`, `BANALServiceRepositoryMultiWheelTpmsTest.kt`)*:
     • Verify cancelling `loadAndApplyBaseline()` while suspended in `carryOverClearDevice` propagates `CancellationException` unswallowed.
     • Verify `persistConvergedCircumferences()` preserves pending locked/partial/fallback snapshots when `equipmentId == null` (persisting on subsequent retry with resolved equipment), on DB exception, or on `-1L` insert return; verify partial failure (device 1 succeeds, device 2 throws) clears strictly device 1 so retry persists only device 2 with zero duplicates; verify when BOTH per-device estimator and fallback `itpmsEstimator` are locked prior to `clearBreadcrumbs()`, first `persistConvergedCircumferences(eqId)` persists per-device rows and clears the superseded `pendingPersistFallbackMeters` so a repeat call returns `emptyList()` with zero duplicate `UNSPECIFIED` fallback insert; verify a newer `sessionGeneration` is never clobbered.
     • Verify `NaN`/`±Infinity` in `dist`/`fDist`/`rDist` (and Null-Island GPS) are rejected in single-wheel ticks and break the dual-wheel segment cleanly without corrupting estimator state. Tag `@Tst("TST-STB-045.4")`.

---

### TST-STB-046: `database/` Coroutine Cancellation Safety, Chunked SQLite `IN`-Clauses & Hot-Path `PRAGMA`/N+1 Regression Suite (`ATT-10138`) [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-046` (`REQ-STB-046.1`–`REQ-STB-046.4`)
- **Component**: `SqliteSchemaUtils.kt`, `SettingsDataStore.kt`, `MilestoneAutoNamingManager.kt`, `WorkoutSamplesRepository.kt`, `WorkoutPhotoManager.kt`, `WorkoutClusterRepository.kt`, `ErtsPostWorkoutRecomputer.kt`, `HrvPostWorkoutRecomputer.kt`, `DatabaseBackfillManager.kt`, `RoutesDatabaseManager.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutClusterDatabaseManager.kt`, `TrackingViewsDatabaseManager.java`, `WorkoutMmpBenchmarkQueries.kt`, `ClusterWorkoutDataPort.kt`, `WorkoutClusterReconciler.kt`, `SportTypeEquipmentLinkManager.kt`, `DatabaseStabilityAndBatchQueryTest.kt`, `SqliteSchemaParityContractTest.kt`, `MilestoneAutoNamingManagerTest.kt`, `EditWorkoutClusterTest.kt`, `WorkoutClusterRepositoryTest.kt`, `WorkoutClusterSplitTest.kt`
- **Jira**: `ATT-10138`
- **Test Description**:
  1. *Cancellation Propagation, Zero Dead `runBlocking` & Singleton `CoroutineScope` Reuse (`TST-STB-046.1`, `DatabaseStabilityAndBatchQueryTest.kt`, `MilestoneAutoNamingManagerTest.kt`)*:
     • Verify `CancellationException` propagates unswallowed from `WorkoutSamplesRepository.getSamples`, `WorkoutPhotoManager.addPhoto`, `WorkoutClusterRepository` (`loadAllClustersLightweight`, `notifyWorkoutRepository`/`notifyRoutesRepository`, `recalculateClustersAsync`), `ErtsPostWorkoutRecomputer.recomputeWorkout`, and `HrvPostWorkoutRecomputer.recomputeWorkout`.
     • Verify `ErtsPostWorkoutRecomputer` and `HrvPostWorkoutRecomputer` no longer declare `recomputeWorkoutBlocking` via reflection, `MilestoneAutoNamingManager.evaluateAndApplyMilestone` reads `hasShownFirstJubileePromptSync()` cleanly without `runBlocking`, and repeated `WorkoutClusterRepository.getInstance(context)` calls reuse the identical singleton `CoroutineScope` while `resetForTesting()` cancels owned scopes cleanly. Tag `@Tst("TST-STB-046.1")`.
  2. *Chunked `<= 500`-Arg SQLite `IN (?, ...)` Queries for `> 1,000` IDs (`TST-STB-046.2`, `DatabaseStabilityAndBatchQueryTest.kt`)*:
     • Seed real Robolectric SQLite tables with `1,250` IDs (spanning 3 chunks of `<= 500` plus duplicate IDs and empty collections) and execute `WorkoutSummariesDatabaseManager.getExtremaForWorkouts`, `WorkoutSummariesDatabaseManager.getCardioPowerDynamicsForWorkouts`, and `WorkoutClusterDatabaseManager.getClusterNamesForIds`.
     • Assert zero `SQLiteException`, exact row/map completeness across all 3 chunks, zero duplicate `ExtremaRecord` rows, empty-input fast-path returning empty collections with `0` queries, and `SqliteSchemaUtils.chunkLongIdsAsStrings` bounding every chunk to `<= 500`. Tag `@Tst("TST-STB-046.2")`.
  3. *Hot-Path `PRAGMA table_info` Caching & Collapsed MMP Snapshot Query Count (`TST-STB-046.3`, `DatabaseStabilityAndBatchQueryTest.kt`, `WorkoutMmpBenchmarkQueriesTest.kt`)*:
     • Spy/count `PRAGMA table_info` queries across repeated `TrackingViewsDatabaseManager.updateSensorView` / `insertSensorFieldAt` calls and verify at most 1 `PRAGMA table_info(Rows)` per `(db, version)` with clean invalidation on `resetForTesting()` / DB version change.
     • Verify `WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot` caches `excludeFromPrs` column checks per `(db, version)` (0 repeat `PRAGMA`s on second call), produces identical All-Time / 42d / 90d / 12m PR maps, and reduces `ExtremumValues JOIN WorkoutSummaries` scans from 4 to 1. Tag `@Tst("TST-STB-046.3")`.
  4. *Batched Cluster Queries & `SportTypeEquipmentLinkManager` `v2` Index + `CONFLICT_IGNORE` (`TST-STB-046.4`, `DatabaseStabilityAndBatchQueryTest.kt`, `SqliteSchemaParityContractTest.kt`, `EditWorkoutClusterTest.kt`)*:
     • Verify `SummariesManagerClusterWorkoutDataPort.getWorkoutRouteBounds` executes 1 SQL query (not 4), `WorkoutClusterReconciler.recomputeClusterFromMembers` on multi-member clusters executes `<= 2` SQL queries total (not `7 * N`) with exact centroid/altitude/bounds/preview parity, and `WorkoutClusterRepository.refreshClusters` Phase 2 batches route-link & preview lookups cleanly.
     • Verify `SportTypeEquipmentLinkManager` creates `idx_sport_type_equipment_link_equipment_id` symmetrically in `onCreate` and `onUpgrade(1 -> 2)` (`SqliteSchemaParityContractTest`), matches `DatabaseSchemaRegistry` (`DB_VERSION = 2`), and handles duplicate IDs in `updateLinksForSportType` / `updateLinksForEquipment` without constraint errors under `CONFLICT_IGNORE`. Tag `@Tst("TST-STB-046.4")`.

---

### TST-STB-047: `database/` SQL Safety, Photo EXIF Concurrency, Manager TOCTOU/Migration & Integrity/Locale Regression Suite (`ATT-10136`) [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-047` (`REQ-STB-047.1`–`REQ-STB-047.4`)
- **Component**: `WorkoutSummariesDatabaseManager.java`, `WorkoutSummariesSchemaAndAltitudeHelper.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutPhotoManager.kt`, `RoutesDatabaseManager.kt`, `ClimbsDatabaseManager.kt`, `EquipmentDbHelper.java`, `EquipmentReconciliationHelper.kt`, `EquipmentViewModel.kt`, `ImportEngine.kt`, `DatabaseBackfillManager.kt`, `ElevationCacheDatabaseManager.kt`, `KnownLocationsDatabaseManager.java`, `HrvReadinessCalculator.kt`, `EquipmentAndSportTypeDiscoveryManager.kt`, `WorkoutSource.kt`, `WheelPosition.kt`, `WorkoutClusterSimilarityMath.kt`, `WorkoutClusterRepository.kt`, `DatabaseIntegrityConcurrencyAndLocaleTest.kt`, `SqliteSchemaParityContractTest.kt`, `WorkoutSummariesAltitudeShiftTest.kt`, `DatabaseMigrationIndexTest.kt`, `EquipmentDeduplicationMigrationTest.kt`, `ItpmsCalibrationCarryOverStoreTest.kt`, `ElevationCacheDatabaseManagerTest.kt`, `ClimbsDatabaseManagerTest.kt`, `HrvReadinessCalculatorTest.kt`, `EquipmentViewModelRetiredTest.kt`
- **Jira**: `ATT-10136`
- **Test Description**:
  1. *SQLite Numeric Epoch Comparisons & Parameterized/Allowlisted SQL (`TST-STB-047.1`, `DatabaseIntegrityConcurrencyAndLocaleTest.kt`)*:
     • Seed real Robolectric `WorkoutSummaries.db` with workouts spanning epoch digit boundaries (e.g. `2001-09-09 01:46:39` = `999999999` vs `2001-09-09 01:46:40` = `1000000000`) and verify `getWorkoutsInRangeCursor` and `getStatsForPeriod` return exact numeric range matches (not lexicographical mismatches).
     • Verify `getStartTime` binds `timeZone` safely (rejecting SQL injection strings like `"localtime') UNION SELECT 'hack'--"`, handling null inputs safely), `getStatsForPeriod` rejects non-allowlisted `column` names with `IllegalArgumentException`, and `WorkoutSamplesDatabaseManager.applyAltitudeDriftCorrection` validates/quotes `samplesTable`, rejects blank/`> 64`-char/non-finite inputs, and executes drift shifts cleanly with bound parameters. Tag `@Tst("TST-STB-047.1")`.
  2. *Thread-Safe EXIF `DateTimeFormatter` & `destFile` Rollback Cleanup (`TST-STB-047.2`, `DatabaseIntegrityConcurrencyAndLocaleTest.kt`)*:
     • Execute concurrent multi-threaded `WorkoutPhotoManager.parseExifDateTime` calls across multiple dates and verify `ZoneId.systemDefault()` changes take effect immediately with zero parse corruption/exceptions.
     • Simulate `registerPhotoFile` failure/exception and stream-copy failure inside `WorkoutPhotoManager.addPhoto` and assert zero leaked `photo_*.jpg` files remain in `workout_photos/<id>/`. Tag `@Tst("TST-STB-047.2")`.
  3. *Concurrency, Transactions, `v37->v38` / `v5->v6` `UNIQUE` Migrations & Marker-Race Fencing (`TST-STB-047.3`, `DatabaseIntegrityConcurrencyAndLocaleTest.kt`, `SqliteSchemaParityContractTest.kt`, `DatabaseMigrationIndexTest.kt`, `EquipmentDeduplicationMigrationTest.kt`, `ItpmsCalibrationCarryOverStoreTest.kt`, `ClimbsDatabaseManagerTest.kt`)*:
     • Verify `RoutesDatabaseManager.mDatabase` is `@Volatile` (reflection `Modifier.isVolatile`) and `deleteRoute` deletes waypoints + route atomically inside a transaction (rollback on failure preserves both).
     • Verify `ClimbsDatabaseManager` constructor is non-public (`internal`), normalizes to `applicationContext`, and executes `insertClimbWithDeduplication`/`deduplicateExistingClimbs` atomically inside SQLite transactions.
     • Verify `EquipmentDbHelper` `v5 -> v6` trims whitespace `StravaId` values, deduplicates legacy duplicate `Links(EquipmentId, ANTDeviceId)` and duplicate non-empty `Equipment(StravaId)` rows before creating symmetric `UNIQUE` indexes (`SqliteSchemaParityContractTest` + `PRAGMA index_list`), `EquipmentReconciliationHelper.reconcileDuplicates` succeeds on v6 without `SQLiteConstraintException` (deletes dup rows before canonical update, `CONFLICT_IGNORE` links), `updateEquipment` propagates DB failures without calling `notifyEquipmentLinksChanged` while `EquipmentViewModel.updateEquipment` catches DB failures without crashing (and rethrows `CancellationException`), `updateEquipment`/`addEquipment` tolerate duplicate `linkedDeviceIds` under `CONFLICT_REPLACE`, `addDeviceLink` & `addOrUpdateStravaGear` (including 2+ unlinked same-name rows) produce zero duplicates/constraint crashes, `setEquipmentLinks` skips unknown names (zero `EQUIPMENT_ID = -1` rows) while preserving wheel positions transactionally, and `addEquipment` with out-of-range `frameType` (e.g. `-1`, `99`) persists `BSportType.UNKNOWN.name()`.
     • Verify `WorkoutSummariesDbHelper` `v37 -> v38` deduplicates legacy `ExtremumValues` rows (keeping `MAX(_id)`) and upgrades `idx_extrema_workout_sensor_extrema` to `UNIQUE` symmetrically (`SqliteSchemaParityContractTest`), `updateExtremaValue` preserves untouched `LATITUDE`/`LONGITUDE`/`COUNT` without inserting duplicates, and `ImportEngine.copyRelatedRows` cleanly imports legacy pre-v38 duplicate extrema rows into v38 under `CONFLICT_REPLACE`.
     • Verify `DatabaseBackfillManager` atomically coordinates `isPowerPeakBackfillRunning`, `powerPeakBackfillRequestGeneration`, and marker deletion under `markerLock` so a post-restore marker arriving mid-scan or at scan completion is never dropped or skipped. Tag `@Tst("TST-STB-047.3")`.
  4. *Data Integrity, Bounded Seeding, Non-Finite Guards & `Locale("tr", "TR")` Regression (`TST-STB-047.4`, `DatabaseIntegrityConcurrencyAndLocaleTest.kt`, `WorkoutSummariesAltitudeShiftTest.kt`, `ElevationCacheDatabaseManagerTest.kt`, `HrvReadinessCalculatorTest.kt`)*:
     • Verify `ElevationCacheDatabaseManager.putBatchElevations` preserves `DEM_CACHE > ROUTE_SEED > SEGMENT_SEED` priority via SQLite 3.19-safe conditional `UPDATE` + `CONFLICT_IGNORE`, `toE5` throws `IllegalArgumentException` on `NaN`/`±Infinity`/`|coord| > 180` while `putElevation`/`putElevationE5`/`getElevationItem`/`putBatchElevations` safely return `-1L`/`null`/skip without crashing or writing Null-Island `0`, and `seedFromRoutes`/`seedFromSegments` stream cleanly in bounded batches skipping 2D routes and non-finite points.
     • Verify `WorkoutSummariesDatabaseManager.shiftAltitudeData` Case B interpolates strictly over `[t0Ms, t1Ms]` anchored to `TIME_START` (leaving points `<= t0Ms` unshifted and points `>= t1Ms` shifted by `+offset`) and recomputes `MIN`/`MAX`/`AVG`; `migrateOneWorkout` populates streams for `< 20s` (e.g. 5-row) workouts starting at row `0`; `deleteWorkout` checks `dbSummaries` open before `getBaseFileName` and returns `false` while preserving photo files when closed.
     • Verify `KnownLocationsDatabaseManager` (`learnLocation`, `recordWorkoutStart`) rejects `±Infinity` altitudes (never persisting `Long.MAX_VALUE`), `HrvReadinessCalculator` filters `NaN`/`±Infinity` `lnRmssd` (returning `CALIBRATING`, never `OPTIMAL`), and `EquipmentAndSportTypeDiscoveryManager.resolveSportType` returns default sport ID on empty sport lists without `NoSuchElementException` and calls `getLinkedSportTypeIds` only once.
     • Execute under `Locale.setDefault(Locale("tr", "TR"))` (restored in `finally`) verifying `WorkoutSource.fromString("fit") == FIT`, `WheelPosition.fromString("front") == FRONT`, `WheelPosition.fromString("unspecified") == UNSPECIFIED`, `WorkoutClusterSimilarityMath.normalizeComparisonName("BIKE Ride #2") == "bike ride"`, `EquipmentReconciliationHelper` Strava ID filtering on `"BIKE"/"bike"`, and `WorkoutClusterRepository.getCandidateClustersForWorkout` sorting without Turkish dotted-I corruption. Tag `@Tst("TST-STB-047.4")`.

---

### TST-STB-048: **`database/` SQLiteStatement Closure, Lock-Free Geocoder, Off-Upgrade Equipment Reconciliation & Cross-DB Cluster/ERTS Atomicity Suite** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-048` (`REQ-STB-048.1`–`REQ-STB-048.4`)
- **Component**: `WorkoutSamplesDatabaseManager.java`, `ErtsPostWorkoutRecomputer.kt`, `ErtsRunningDynamicsRecomputer.kt`, `WorkoutRrDatabaseManager.kt`, `KnownLocationsDatabaseManager.java`, `WorkoutClusterEngine.kt`, `EquipmentDbHelper.java`, `EquipmentReconciliationHelper.kt`, `DatabaseBackfillManager.kt`, `TrainingApplication.java`
- **Jira**: `ATT-10135`
- **Test Description**:
  1. *Deterministic `SQLiteStatement` Closure Across All 7 Sites (`TST-STB-048.1`, `DatabaseResourceLockAndAtomicityTest.kt`)*:
     • Verify `stmt.close()` executes `exactly = 1` time on both success and thrown-exception paths in `WorkoutSamplesDatabaseManager` (`incrementLapNumbersFromSample`, `decrementLapNumbersAbove`, `updateLapNumberForSampleRange`, `applySwimKinematicsIntervals` update & insert branches), `ErtsPostWorkoutRecomputer.writeStreamsToSamplesDb`, and `WorkoutRrDatabaseManager.insertIntervals`. Tag `@Tst("TST-STB-048.1")`.
  2. *Lock-Free & Transaction-Free Geocoder RPCs and Deferred Cluster Start Anchors (`TST-STB-048.2`, `DatabaseResourceLockAndAtomicityTest.kt`, `KnownLocationsDatabaseManagerTest.kt`, `WorkoutClusterEngineLocationSeedTest.kt`)*:
     • Assert `!Thread.holdsLock(manager)` and `!db.inTransaction()` inside `LocationNameResolver.resolveLocationNameBlocking` during `learnLocation` (new & placeholder), `recordWorkoutStart` (new & placeholder), and `healLegacyLocations`, verify 0 Geocoder RPCs for existing named locations (single-read fast path), and verify `healLegacyLocationsAsync` dispatches outside lock/tx.
     • Assert `WorkoutClusterEngine.migrateHistory`, `recalculateHistory`, `learnFromWorkout`, and `createAutoClusterFromImport` invoke `ensureStartingLocationAnchor(start)` strictly after `clusterLock` and all DB transactions commit (never nested inside `WorkoutSummaries.db`/`Routes.db`/`RouteClusters.db` transactions). Tag `@Tst("TST-STB-048.2")`.
  3. *Off-Upgrade Equipment Reconciliation, `WHEEL_POSITION` & `WheelCircumferenceHistory` Migration & Referencing-First Cross-DB Compensation (`TST-STB-048.3`, `DatabaseResourceLockAndAtomicityTest.kt`, `EquipmentDeduplicationMigrationTest.kt`, `DatabaseBackfillManagerTest.kt`)*:
     • Verify `EquipmentDbHelper.onUpgrade(db, 2, 6)` opens zero external DBs (`WorkoutSummaries.db`/`SportTypeLinks.db`) and writes the durable pending backfill marker via `DatabaseBackfillManager.markEquipmentReconciliationRequired` (plus null/empty `filesDir` JVM safety per `§5.9`).
     • Verify `DatabaseBackfillManager.reconcileEquipmentDuplicatesIfPending` enforces `isEquipmentReconciliationRunning` + `equipmentReconciliationGeneration` under `markerLock`, preserves `WHEEL_POSITION` (including upgrading canonical `UNSPECIFIED` when a duplicate holds `FRONT`/`REAR`, plus legacy v2 schema compatibility), migrates `WheelCircumferenceHistory.equipment_id` to `canonicalId`, emits `EquipmentRepository.notifyCircumferenceHistoryChanged(null)`, aborts with `hadFailures = true` when a secondary DB fails to open, clears the marker strictly on error-free completion, and executes Referencing-First order (`SportTypeLinks.db` Phase 1a $\rightarrow$ `WorkoutSummaries.db` Phase 1b $\rightarrow$ `Equipment.db` Phase 2 FINAL COMMIT) compensating cleanly (leaving `dupIds` alive in `Equipment.db`, zero orphan pointers, and retry marker retained) when Phase 1a, 1b, or 2 throws. Tag `@Tst("TST-STB-048.3")`.
  4. *Atomic Cluster Rebuild/Merge/Split, `insertCluster > 0` Guards & ERTS Summary Transaction (`TST-STB-048.4`, `DatabaseResourceLockAndAtomicityTest.kt`, `WorkoutClusterMergeTest.kt`, `WorkoutClusterSplitTest.kt`, `ErtsPostWorkoutRecomputerTest.kt`, `ErtsRunningDynamicsRecomputerTest.kt`)*:
     • Verify `WorkoutClusterEngine.recalculateHistory` executes `deleteAllClusters()` inside `clusterLock` + canonical transactions so a mid-rebuild exception restores all prior clusters; verify `mergeClusters` rejects `sourceId == targetId` and rolls back all 3 DBs on mid-merge failure (keeping `RoutesRepository.runInTransaction(block: () -> Unit)` ABI); verify `splitCluster` rolls back both `WorkoutSummaries.db` and `RouteClusters.db` on `insertCluster <= 0L` or mid-split failure; verify `learnFromWorkout`, `createNewClusterFromWorkout` (`createClusterFromMetadata`), and `createAutoClusterFromImport` never call `assignClusterToWorkout` or mutate caches when `insertCluster <= 0L`.
     • Verify `ErtsPostWorkoutRecomputer.updateWorkoutSummary` commits `updateMapAndStreams`, scalar summary updates, `updateExtrema`, and `ErtsRunningDynamicsRecomputer.persistSummaryExtrema` in one `summariesDb.inTransaction`, rolling back all summary changes without mutating `Laps.db` on failure. Tag `@Tst("TST-STB-048.4")`.

---

### TST-STB-049: **`database/` TrackingViews Isolation & Atomicity, v4 Upgrade, Fail-Fast `onUpgrade` DDL & Schema Migration Parity Suite** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-049` (`REQ-STB-049.1`–`REQ-STB-049.4`)
- **Component**: `TrackingViewsDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `RaceResultsSchema.kt`, `LapsDatabaseManager.java`, `RoutesDatabaseManager.kt`, `ActiveDevicesDbHelper.java`
- **Jira**: `ATT-10134`
- **Test Description**:
  1. *Cross-`ActivityType` Layout Isolation & Transactional `TrackingViewsDatabaseManager` Mutations (`TST-STB-049.1`, `DatabaseSchemaMigrationAndLayoutIntegrityTest.kt`, `TrackingViewsDatabaseManagerTest.kt`)*:
     • Seed real SQLite `ViewsTable` with tabs across two distinct `ActivityType` profiles (`BIKE_POWER`, `RUN_SPEED_AND_CADENCE`); verify `addEmptyTabView` (before & after) and `deleteTabView` shift `LayoutNr` strictly within the target `ActivityType` while leaving the other sport's `LayoutNr` untouched; verify missing `viewId` and `layoutNr < 0` perform zero mutations; verify mid-transaction failure in `addEmptyTabView` and `deleteSensorField` rolls back all row/divider/tab changes atomically. Tag `@Tst("TST-STB-049.1")`.
  2. *`TrackingViewsDbHelper` v3$\rightarrow$latest Upgrade Without Duplicate Corrupt Rows (`TST-STB-049.2`, `DatabaseSchemaMigrationAndLayoutIntegrityTest.kt`, `SqliteSchemaParityContractTest.kt`)*:
     • Scaffold real SQLite v3 `ViewsTable` + `LayoutRowsTable` with multi-view tiles, run `onUpgrade(db, 3, DB_VERSION)`, and assert exact original row count (zero `NULL`-`ViewId`/`SensorType` duplicate rows), contiguous `RowNr`/`ColNr`, preserved `SensorType`/`ViewId`, and 100% table/column parity with fresh `onCreate()`. Tag `@Tst("TST-STB-049.2")`.
  3. *Fail-Fast `onUpgrade` DDL Rollback Across All 4 Database Helpers (`TST-STB-049.3`, `DatabaseSchemaMigrationAndLayoutIntegrityTest.kt`)*:
     • Trigger authentic SQLite DDL failures (missing prerequisite table or read-only/faulted DB state) inside `SQLiteOpenHelper` upgrade paths for `WorkoutSummariesDbHelper` (incl. `addColumnIfNotExists`, v26/v27/v29, and `RaceResultsSchema.migrateToV37`), `LapsDbHelper` (v2/v3/v4), `RoutesDbHelper` (v7–v11), and `TrackingViewsDbHelper` (v10–v14), asserting that the `SQLiteException` propagates out of `onUpgrade` and `PRAGMA user_version` remains rolled back at `oldVersion` (while valid re-runs remain idempotent via `PRAGMA table_info` / `IF NOT EXISTS`). Tag `@Tst("TST-STB-049.3")`.
  4. *Non-Destructive `RoutesDbHelper` v4$\rightarrow$v11, `ActiveDevicesDbHelper` v1$\rightarrow$v2 `UNIQUE` Index & `WorkoutSummariesDbHelper` v8$\rightarrow$v38 Parity (`TST-STB-049.4`, `DatabaseSchemaMigrationAndLayoutIntegrityTest.kt`, `SqliteSchemaParityContractTest.kt`, `RoutesDatabaseManagerTTLTest.kt`, `TrackingViewsDatabaseManagerTest.kt`, `ActiveDevicesDbHelperTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`)*:
     • Verify `RoutesDbHelper` v4$\rightarrow$v11 preserves existing `routes` and `route_points` rows non-destructively, populates `description` and `cluster_id` (`DEFAULT -1`), and matches `onCreate()` columns, indexes, and `cluster_id` `dflt_value == "-1"`, while `RoutesDatabaseManagerTTLTest` verifies `< 3` (`v2->11`) early-return (`TST-DAT-044.4`) and 2-arg parameterized v9 `UPDATE`; verify `ActiveDevicesDbHelper` `DB_VERSION == 2` upgrades v1$\rightarrow$v2 non-destructively, collapses duplicate `(workoutID, deviceDbId)` rows retaining `MIN(_id)`, creates `UNIQUE idx_active_devices_workout_device`, enforces SQLite uniqueness & `EXPLAIN QUERY PLAN` index usage on `workoutID`, and matches `onCreate()` + `DatabaseSchemaRegistry`; verify `WorkoutSummariesDbHelper` v8$\rightarrow$v38 in `SqliteSchemaParityContractTest` (surviving pre-v11 column set: exact table/column/index parity, zero `WorkoutNamePatterns`) AND genuine v8-with-legacy-`sport` column in `DatabaseSchemaMigrationAndLayoutIntegrityTest` (table-set parity, fresh column superset, `sport -> sportId/bSport` migration, idempotent `< 4` DDL), with `SettingsDataStore.setInstanceForTesting(null)` teardown in `SqliteSchemaParityContractTest`. Tag `@Tst("TST-STB-049.4")`.

---

### TST-STB-050: **Auto-Pause Split-Brain Prevention, Self-Healing & Immediate Moving-Wheel Cold-Start Unpinning Suite** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-050` (`REQ-STB-050.1`–`REQ-STB-050.3`)
- **Component**: `AutoPauseBroadcastCoordinator.kt`, `TrackerService.java`, `WheelSpeedFreshnessTracker.kt`, `AttFusedColdStartHelper.kt`, `AttFusedHorizontalController.kt`, `AttFusedDevice.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `SpeedAndLocationDevice.java`
- **Jira**: `ATT-10323`
- **Test Description**:
  1. *Delayed `mDbExecutor` Auto-Pause Race, Stale-Pause Cancellation & Post-Dispatch Resume Ordering (`TST-STB-050.1`, `AutoPauseBroadcastCoordinatorTest.kt`, `TrackerServiceStateMachineCharacterisationTest.kt`)*:
     • Simulate `AutoPauseManager` transitioning `PAUSE_DEBOUNCE_PENDING -> AUTO_PAUSED` (`triggerPause = true`) on Tick $N$ while `mDbExecutor` holds the queued `REQUEST_PAUSE_TRACKING` runnable on a manual barrier across Tick $N+1$ (and Tick $N+2$); verify (a) Tick $N+1$ with `!TrainingApplication.isAutoPaused()` NEVER calls `onManualResume()` and retains `AUTO_PAUSED`, (b) when `mDbExecutor` drains before resume, `REQUEST_PAUSE_TRACKING` fires once and subsequent `6.0 m/s` ticks cleanly emit `REQUEST_RESUME_FROM_PAUSED` within `bikeResumeDebounceSec = 2`, (c) when motion resumes (`triggerResume = true`) *before* `mDbExecutor` drains, the queued `REQUEST_PAUSE_TRACKING` lambda is cancelled (0 pause broadcasts, 0 spurious resume broadcasts), (d) when `mDbExecutor` already called `sendBroadcast(REQUEST_PAUSE_TRACKING)` (`pauseDispatchedToMain == true`) before `clockSnapshot` / `TrainingApplication` observed `PAUSED`, `triggerResume = true` still dispatches `REQUEST_RESUME_FROM_PAUSED`, and (e) `notifyManualResume()`, manual pause lock (`MANUAL_PAUSED`), `onStartCommand()`, `stopTrackingControllersAndTransientState()`, and `enqueueAfterInit` init-failure handler all invalidate/cancel queued pause broadcasts cleanly. Tag `@Tst("TST-STB-050.1")`.
  2. *Bidirectional Self-Healing & Symmetric Resume-Race Grace (`TST-STB-050.2`, `AutoPauseBroadcastCoordinatorTest.kt`, `TrackerServiceStateMachineCharacterisationTest.kt`)*:
     • Force external desynchronization (`TrainingApplication.isAutoPaused() == true`, `!manualPauseLocked`, `mAutoPauseManager.currentState == AutoPauseState.TRACKING`); invoke `evaluateAutoPauseTick` / `sampleAndWriteToDb` across `sportResumeDebounceSec = 2` ticks at `6.0 m/s` and verify Tick 1 reconciles `mAutoPauseManager` to `AUTO_PAUSED` and Tick 2 emits `REQUEST_RESUME_FROM_PAUSED`. Verify the symmetric resume race: after dispatching `REQUEST_RESUME_FROM_PAUSED`, a 1-tick Main-Looper lag (`TrainingApplication.isAutoPaused()` still `true` on Tick $K+1$) consumes the 1-tick grace without immediately duplicating `REQUEST_RESUME_FROM_PAUSED`, whereas persistent `isAutoPaused() == true` on Tick $K+2$ self-heals and re-emits `REQUEST_RESUME_FROM_PAUSED`. Verify `!hasPendingPause()` still honors `REQ-TRK-037.4` `onManualResume(manualPauseLocked)`. Tag `@Tst("TST-STB-050.2")`.
  3. *Immediate Moving-Wheel Cold-Start Unpinning, Unhalved Fused Speed & Preserved Stationary Vetoes (`TST-STB-050.3`, `WheelSpeedFreshnessTrackerTest.kt`, `AttFusedColdStartHelperTest.kt`, `AttFusedDeviceTest.kt`, `SpeedAndLocationDevice_ATTFusedTest.kt`, `SpeedAndLocationDeviceIndoorAndRestCouplingTest.kt`)*:
     • Verify `WheelSpeedFreshnessTracker.evaluateAt()` reports `maxFreshWheelSpeedMps` as the maximum speed across active freshly moving slots (and `0.0` when stationary/stale).
     • Verify `AttFusedColdStartHelper.evaluateStep()` releases `shouldReleasePin = true` on Tick 1 when `isWheelMoving && freshWheelSpeedMps >= 1.5 m/s`, requires `>= 2` fixes for `< 1.5 m/s` slow wheel nudges, and preserves `directedProgression` anti-oscillation for indoor GPS wander without a moving wheel (`isWheelMoving = false`).
     • Verify end-to-end in `AttFusedDeviceTest` and `SpeedAndLocationDevice_ATTFusedTest` that after stationary startup pinning (`acc = 10–23 m`, `distFromAnchor < 5.2 m` deadband, with residual `accelAtRest = true` from prior 2 s standstill), fresh BLE wheel speed `1.76 m/s` (`>= 1.5 m/s`) unpins on the very next 1-Hz GNSS tick and publishes unhalved fused speed (`> 1.5 m/s`, not `0.0 m/s` or `0.88 m/s`), while `mIsIndoorMode = true` (`REQ-TRK-077.1`), stationary wheel `0.0 m/s` (`REQ-TRK-077.2`), no-wheel `accelAtRest` (`REQ-TRK-077.3`), and standalone `GPS` (`trustsFusedLocationSpeed() == false`) remain 100% unchanged; verify `ArchitectureConformanceContractTest` (`TrackerService.java <= 3,220` LoC, `AttFusedHorizontalController.kt <= 850` LoC), `DetailedDesignParityContractTest`, `:app:pmdMain`, and `:app:detekt`. Tag `@Tst("TST-STB-050.3")`.

---

### TST-STB-051: **`CyclingPowerMetricsDevice` Reset, `ANTBikeRadarDevice` Registration/Shutdown, Android 8–11 BLE Gate & Periodic Scheduler Hardening Suite** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-STB-051` (`REQ-STB-051.1`–`REQ-STB-051.4`)
- **Component**: `CyclingPowerMetricsDevice.java`, `ANTBikeRadarDevice.kt`, `BANALService.java`, `MyBTLEDevice.java`, `VerticalSpeedAndSlopeDevice.java`, `HRVMetricsDevice.kt`, `PerDeviceHrvController.kt`
- **Jira**: `ATT-10111`
- **Test Description**:
  1. *Cross-Workout `CyclingPowerMetricsDevice` Reset via `RESET_ACCUMULATORS_INTENT` (`TST-STB-051.1`, `CyclingPowerMetricsDeviceTest.kt`)*:
     • Capture the `BroadcastReceiver` registered by `MyDevice` for `BANALService.RESET_ACCUMULATORS_INTENT`, accumulate Workout #1 cycling power (`NP`, `IF`, `TSS`, `Work kJ`, depleted `W'bal`, `5s`/`1m`/`5m`/`20m` MMP averages & peaks, `mActivePowerDurationSec`, in-ride HR-drift calibration samples & `LIVE_HR_DRIFT`), invoke `receiver.onReceive(context, intent)`, and verify all 15 `MySensor`s clear to `null` (preserving Rule 52 zero-phantom `W'bal`), all internal accumulators/calibration flags reset (`isInRideCalibrated == false`, `inRidePowerSamplesCount == 0`, MMP peaks `null`), and Workout #2 starts fresh without Workout #1 leakage. Tag `@Tst("TST-STB-051.1")`.
  2. *`ANTBikeRadarDevice` 6-Sensor Registration, Watchdog Re-Registration & Shutdown Channel Safety (`TST-STB-051.2`, `ANTBikeRadarDeviceTest.kt`)*:
     • Verify first valid target/metadata packet invokes `MySensorManager.registerSensors(...)` once with all 6 `RADAR_*` scalar sensors (`RADAR_THREAT_COUNT`, `RADAR_CLOSEST_DISTANCE_m`, `RADAR_APPROACH_SPEED_mps`, `RADAR_VEHICLE_COUNT`, `RADAR_PASSING_DISTANCE_m`, `RADAR_LARGE_VEHICLE_COUNT`) and activates all 6 (`isActivated == true`), subsequent packets do not re-broadcast `SENSORS_CHANGED`, `onWatchdogTimeout()` unregisters them cleanly, and a subsequent packet re-registers and re-activates them before publishing 1-Hz scalar values.
     • Verify `isShutDown` field carries `Modifier.VOLATILE`, `shutDown()` invokes `antChannel.release()` inside `finally` even when `antChannel.close()` throws `RuntimeException`, and late `serviceConnection.onServiceConnected` / `onChannelAcquired` callbacks arriving after `shutDown()` close & release the channel without assigning `antChannel`, calling `open()`, or spawning `ANTBikeLightDevice`. Tag `@Tst("TST-STB-051.2")`.
  3. *Android 8–11 (API 26–30) vs Android 12+ (API 31+) `BLUETOOTH_CONNECT` Gate (`TST-STB-051.3`, `BANALServiceLifecycleTest.kt`, `MyBTLEDeviceLifecycleTest.kt`)*:
     • With `ContextCompat.checkSelfPermission(..., BLUETOOTH_CONNECT)` returning `PERMISSION_DENIED` and `FEATURE_BLUETOOTH_LE == true`, verify `BANALService.isProtocolSupported(context, BLUETOOTH_LE, sdkInt)` returns `true` for `sdkInt` in `{26, 28, 30}` and `false` for `sdkInt` in `{31, 34}` (returning `true` on `31`/`34` once granted).
     • On `MyBTLEDevice`, verify with `testSdkInt` in `{26, 30}` and `BLUETOOTH_CONNECT == PERMISSION_DENIED` that all 6 GATT paths (`triggerGattConnect`, `onScanResult` connect, `discoverServices`, `closeGattSafely`, `processNextGattOperation`, `readNextCharacteristic` -> `configureServices`) execute normally, while `testSdkInt = 31` (`Build.VERSION_CODES.S`) blocks cleanly on denial (updating existing denial tests at `MyBTLEDeviceLifecycleTest.kt:361, 409` to `Build.VERSION_CODES.S`) and `ArchitectureConformanceContractTest` verifies `MyBTLEDevice.java <= 1,500` LoC. Tag `@Tst("TST-STB-051.3")`.
  4. *Deterministic Zero-`Thread.sleep` Periodic Scheduler Hardening (`TST-STB-051.4`, `ScheduledMetricsDeviceHardeningTest.kt`)*:
     • Across `CyclingPowerMetricsDevice`, `VerticalSpeedAndSlopeDevice`, `HRVMetricsDevice`, and `PerDeviceHrvController`, invoke the scheduled tick runnable deterministically (zero `Thread.sleep`) with a transient `RuntimeException` on Tick 1 followed by valid telemetry on Tick 2, asserting Tick 1 does not propagate/kill the scheduler and Tick 2 publishes fresh sensor output; verify all 4 schedulers spawn named daemon threads (`isDaemon == true`) via `Future.get(2, TimeUnit.SECONDS)`; verify `VerticalSpeedAndSlopeDevice.shutDown()` invokes `shutdownNow()`; verify SWE.3 `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `SystemLiveTrackingRequirementsContractTest`, `:app:pmdMain`, and `:app:detekt`. Tag `@Tst("TST-STB-051.4")`.

---

### TST-STB-052: **`ui/map/` Marginal Zone Bar Alignment, Non-Finite/Loop/OOM Chart Math Resilience & `MapDetailLayout` State Safety Suite (`ATT-10235`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-052` (`REQ-STB-052.1`, `REQ-STB-052.2`, `REQ-STB-052.3.1`, `REQ-STB-052.3.2`, `REQ-STB-052.3.3`, `REQ-STB-052.4`)
- **Component**: `TelemetryMetricGraph.kt`, `ElevationSmoothingMath.kt`, `ElevationProfile.kt`, `TelemetryMetricUtils.kt`, `TelemetryChartCacheHelpers.kt`, `TelemetryZoneMath.kt`, `TelemetryChartCanvasHelpers.kt`, `RunningDynamicsChartMath.kt`, `ElevationProfileZoomMath.kt`, `MapDetailViewportMath.kt`, `FullScreenWorkoutScrubberModels.kt`, `ProfileDomainMath.kt`, `ActivityCarriageSyncBar.kt`, `MapDetailLayout.kt`, `TelemetryChartsConfigSheet.kt`
- **Jira**: `ATT-10235`
- **Test Description**:
  1. *Marginal Zone Bar & Label `zoneIndex` Alignment (`TST-STB-052.1`, `TelemetryZoneMathTest.kt`, `TelemetryMetricGraphZoneColorUiTest.kt`)*:
     • Verify `TelemetryZoneMath.findZoneBandForEntry(zoneBands, entry.zoneIndex)` resolves exact `band.zoneIndex == entry.zoneIndex` (and `null` for filtered-out `Z1`) when `dataMin > z1Max` on both 5-zone HR and 7-zone Power bands plus inverted 3-zone DFA a1 bands.
     • Render `TelemetryMetricGraph` (Portrait) and `AlignedMarginalZoneDistribution` (Landscape) via Robolectric `createComposeRule()` with `dataMin > z1Max`, verify zero crashes, correct pixel/color vertical alignment for `Z2..Z5` (upper zones visible, `Z1` absent), and capture `Rule 8.5` PNG screenshots for visual inspection. Tag `@Tst("TST-STB-052.1")`.
  2. *Elevation Smoothing & Bounds Non-Finite Resilience (`TST-STB-052.2`, `ElevationSmoothingMathTest.kt`, `ElevationProfileBoundsTest.kt`)*:
     • Verify `ElevationSmoothingMath.smoothAltitudes` with `sigma <= 0.0` (`0.0`, `-5.0`, `NaN`, `Infinity`), `cutoff <= 0.0`, single-point `NaN`/`Infinity`, and `±Infinity` samples returns 100% finite altitudes (passthrough of sanitized values for `sigma <= 0`) and `calculateGrade` returns `0.0` on non-finite inputs.
     • Verify `calculateElevationBounds` rejects `±Infinity`/`NaN` altitudes & min/max overrides (both empty-stream fallback and normal clamp paths) and `calculateElevationProfileHeight(NaN)` returns `70.dp`. Tag `@Tst("TST-STB-052.2")`.
  3. *Chart Lookup, Skia Path Finiteness, Bounded Loops & Non-Finite Clamping (`TST-STB-052.3`, `TelemetryMetricUtilsTest.kt`, `TelemetryChartGesturesAndCacheTest.kt`, `TelemetryZoneMathTest.kt`, `TelemetryChartCanvasHelpersTest.kt`, `ElevationProfileBoundsTest.kt`, `RunningDynamicsTelemetryChartsTest.kt`, `ElevationProfileZoomMathTest.kt`, `MapDetailLayoutCrossDomainPanTest.kt`, `FullScreenWorkoutScrubberModelsTest.kt`, `ProfileDomainMathTest.kt`, `ActivityCarriageSyncBarUiTest.kt`)*:
     • Verify `findNearestPoint`/`findNearestSourceValue` return safely without `IOOBE` on `NaN` targets and non-monotonic paths; verify `hasSpeedData`/`hasWPrimeBalData`/`hasHrv*Data` reject `NaN`/`±Infinity`; verify `buildCachedTelemetryCurveGeometry` & `buildCachedElevationCurveGeometry` emit zero non-finite points/paths.
     • Verify `calculateNiceIntermediateTicks`, `computeXAxisTickValues`, `drawXAxisTicks`, `computeElevationGridAltitudes`, and `RunningDynamicsChartMath` (`snapPaddedBounds`) terminate rapidly with bounded tick counts on `1e16`/`Double.MAX_VALUE`/tiny-step/non-finite inputs.
     • Verify `NaN`/`±Infinity` inputs to `ElevationProfileZoomMath`, `MapDetailViewportMath`, `FullScreenWorkoutScrubberModels.interpolateScrubAltitude`, `ProfileDomainMath`, `ActivityCarriageBarMath`, and `TelemetryZoneMath.mapTelemetryValueToY` always produce finite, clamped results. Tag `@Tst("TST-STB-052.3")`.
  4. *`MapDetailLayout` Threshold Reactivity, Safe Cast, Pure Draw Pass & `TelemetryChartsConfigSheet` Reconciliation (`TST-STB-052.4`, `MapDetailLayoutOffscreenHeaderUiTest.kt`, `TelemetryChartOrderAndSheetTest.kt`)*:
     • Render `MapDetailLayout` with `hrZoneThresholds = null` -> async non-null update (and `powerZoneThresholds`), verifying updated historical thresholds take effect without recreating the composable; verify photo loading inside a non-`Application` `ContextWrapper` degrades cleanly without `ClassCastException`; verify `showHeader = false` offscreen snapshot capture (`TST-REV-016`) succeeds with zero `MutableState` writes inside `drawWithContent`.
     • Render `TelemetryChartsConfigSheetBody` with a no-op/mismatching `onChartOrderChange`, verify subsequent external `chartOrder` changes reconcile cleanly without permanent `pendingOrder` latching while preserving normal drag-reorder anti-flicker (`TST-REV-022`). Verify `ArchitectureConformanceContractTest` LoC ceilings. Tag `@Tst("TST-STB-052.4")`.

---

### TST-STB-053: **`ui/map/` Follow-Me Camera Hang/NaN, Null-Island/Antimeridian/0x0 Resilience, Native Bitmap/Cache Reclamation & Aftermath ViewModel State Safety Suite (`ATT-10234`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-053` (`REQ-STB-053.1`, `REQ-STB-053.2.1`, `REQ-STB-053.2.2`, `REQ-STB-053.3`, `REQ-STB-053.4`)
- **Component**: `MapBehaviors.kt`, `ATrainingTrackerMap.kt`, `LapSegmentUtils.kt`, `MapInitialLocationResolver.kt`, `PathPreviewMap.kt`, `offline/OfflineOsmPreviewCanvas.kt`, `MapScreenWithTrack.kt`, `PolylineHeatmapTileProvider.kt`, `MapUtils.kt`, `WorkoutPhotoMapLayer.kt`, `WorkoutShareBottomSheet.kt`, `WorkoutPauseMapLayer.kt`, `RadarPassMarkerMath.kt`, `MapModels.kt`, `MapMemoryTrimHelper.kt`, `MapDetailLayout.kt`, `TrackOnMapAftermathViewModel.kt`
- **Jira**: `ATT-10234`
- **Test Description**:
  1. *Follow-Me Camera `O(1)` Angle Wrapping, Non-Finite Sanitization & Cancellation (`TST-STB-053.1`, `FollowMeSmoothingTest.kt`, `FollowMeCameraTargetTest.kt`, `MapBehaviorsTest.kt`)*:
     • Verify `stepFollowMeSmoothing` terminates immediately on `targetBearing = 1e20f` / `-1e20f` / `NaN` / `±Infinity` and `targetSpeed = NaN` / `±Infinity` with finite normalized bearing `[0, 360)`, finite speed `>= 0f`, and finite zoom; verify `calculateFollowMeTargetZoom` and `calculateFollowMeCameraTarget` never return `NaN`/`±Infinity`.
     • Verify `CancellationException` propagates uncaught from `MapBehaviors` camera update helper / `LaunchedEffect` wrappers. Tag `@Tst("TST-STB-053.1")`.
  2. *Null-Island, Antimeridian, Polar, `0x0` Layout, Heatmap & Utility Resilience (`TST-STB-053.2`, `MapBehaviorsTest.kt`, `LapSegmentUtilsTest.kt`, `MapInitialLocationResolverTest.kt`, `PathPreviewMapBoundsTest.kt`, `OfflineOsmPreviewCanvasComposeTest.kt`, `PolylineHeatmapTileProviderTest.kt`, `WorkoutPhotoMapLayerTest.kt`, `MapStabilityAndGeometryResilienceTest.kt`)*:
     • Verify `§5.9` Null-Island `(0.0, 0.0)` / `(1e-6, 1e-6)` and `NaN`/`±Infinity` rejection across `MapBoundsController` bounds builder, `ScrubberController` antimeridian safe-viewport helper, `LapSegmentUtils`, `MapInitialLocationResolver`, `PathPreviewMap`, `OfflineOsmPreviewCanvas` path/marker preparation, `MapScreenWithTrack` bounds helpers, and `PolylineHeatmapTileProvider`; verify `ATrainingTrackerMap` pre-layout `0x0` `IllegalStateException` tolerance.
     • Verify `PolylineHeatmapTileProvider` `try/finally` `bitmap.recycle()` and `Int`-overflow/`NaN`/antimeridian rasterization guards; verify `MapUtils` `.coerceAtLeast(1)` bitmap sizing, polar `calculateOrthogonalLine`, and capped `densifyPath` (`maxDistanceMeters <= 0` / huge gap); verify `WorkoutPhotoMapLayer` antimeridian `lerpLatLng` & circular-mean centroid across `±179.9°`. Tag `@Tst("TST-STB-053.2")`.
  3. *Native-Heap Bitmap Reclamation, Density-Safe Caching & Bounded Cluster Cache (`TST-STB-053.3`, `WorkoutShareBottomSheetContractTest.kt`, `WorkoutPauseMapUiTest.kt`, `RadarPassMarkerMathTest.kt`, `MapModelsTest.kt`, `MapMemoryTrimHelperTest.kt`, `MapDetailLayoutSnapshotContractTest.kt`)*:
     • Verify `WorkoutShareBottomSheet` recycles decoded photo after overlay composition, clears `isComposing = false` in `finally` on failure/cancellation, recycles overwritten/dismissed `composedBitmap` and `UriThumbnailGridItem` bitmaps on disposal without recycling actively rendered or in-flight shared bitmaps.
     • Verify `WorkoutPausePillIconCache` and `RadarPassMarkerIconCache` recycle intermediate bitmaps in `try/finally` after `fromBitmap()`, and `RadarPassMarkerIconCache` rejects stale-density writes under concurrent density change.
     • Verify `MapModels` `ClusterLatLngCache` enforces `<= 128` LRU cap and clears via `MapMemoryTrimHelper.trimMemory()` / `onLowMemory()`.
     • Verify `MapDetailLayout.executeSnapshotCaptureAndShare` recycles captured bitmaps on success, failure, and cancellation, and propagates JVM `Error` instead of swallowing `Throwable`. Tag `@Tst("TST-STB-053.3")`.
  4. *`TrackOnMapAftermathViewModel` Cancellation, Safe Decode, Atomic State & Index-Based Simplification (`TST-STB-053.4`, `TrackOnMapAftermathViewModelTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify `CancellationException` and JVM `Error` propagate uncaught across all ViewModel coroutine paths; verify malformed `mapPolyline` / altitude / distance streams degrade cleanly without aborting Phases 3–8.
     • Verify concurrent `climbs`/`knownLocations` emissions are never overwritten by `updateFtp`, `updateHrZones`, or error `isLoading = false` updates.
     • Verify `simplifyPathPoints` on `> 800`-point tracks containing duplicate/stationary/out-and-back/closed-loop coordinates preserves exact telemetry `PathPoint`s and satisfies LoC budgets (`ArchitectureConformanceContractTest`). Tag `@Tst("TST-STB-053.4")`.

---

### TST-STB-054: **Idle `BANALService` Immediate Background Teardown, Balanced Binding Ref-Counting & Non-Sticky Lifecycle Suite (`ATT-10622`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-054` (`REQ-STB-054.1`, `REQ-STB-054.2`, `REQ-STB-054.3`, `REQ-STB-054.4`)
- **Component**: `BanalServiceLifecycleCoordinator.kt`, `BANALServiceRepository.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `BANALService.java`, `MorningHrvCheckViewModel.kt`, `HrvRampTestViewModel.kt`
- **Jira**: `ATT-10622`
- **Test Description**:
  1. *Balanced Ref-Counting, Repository Foreground Host Lease & Leak Elimination (`TST-STB-054.1`, `MainActivityLifecycleTest.kt`, `MorningHrvCheckViewModelTest.kt`, `HrvRampTestViewModelTest.kt`, `BANALServiceRepositoryResilienceTest.kt`)*:
     • Simulate repeated `MainActivityWithNavigation` `onResume()`/`onPause()`/`onStop()` cycles (5+ iterations) and assert `BANALServiceRepository` `bindReferenceCount` never leaks upward (`<= 1` via `acquireForegroundHostBinding()`, `0` after `onStop` when idle — regression guard for `count=5`), and rolls back `foregroundHostLeaseActive` on failed `bindService`.
     • Verify `MorningHrvCheckViewModel.onCleared()` and `HrvRampTestViewModel.onCleared()` each invoke `unbindFromBANALService()`, returning reference count to `0` after screen exit.
     • Verify cross-epoch lease floor (2b): after background `forceUnbindFromBANALService()` + foreground `acquireForegroundHostBinding()` (`count=1`, `foregroundHostLeaseActive=true`), a stale HRV ViewModel `onCleared()` calling `unbindFromBANALService()` clamps at `minCount = 1` and NEVER drops live foreground sensors; also verify background notification stop (`forceUnbindFromBANALService()` resetting `foregroundHostLeaseActive=false`) followed by foreground `onResume()` rebinds cleanly (2a). Tag `@Tst("TST-STB-054.1")`.
  2. *Bound-Only `START_NOT_STICKY` Service Ownership (`TST-STB-054.2`, `BANALServiceLifecycleTest.kt`, `BANALServiceRepositoryResilienceTest.kt`)*:
     • Verify `BANALService.onStartCommand(...)` returns `Service.START_NOT_STICKY`.
     • Verify `BANALServiceRepository.bindToBANALService()` binds via `BIND_AUTO_CREATE` without calling `startService`, and `unbindFromBANALService()`/`forceUnbindFromBANALService()` stops `BANALService` defensively when `!isTracking()` while never stopping it when `isTracking() == true`. Tag `@Tst("TST-STB-054.2")`.
  3. *Immediate Background, Unconditional `mBanalConnection` Unbind & Post-Tracking Idle Teardown (`TST-STB-054.3`, `BanalServiceLifecycleCoordinatorTest.kt`, `MainActivityLifecycleTest.kt`, `BANALServiceRepositoryResilienceTest.kt`)*:
     • Verify `MainActivityWithNavigation.onPause()` does NOT schedule a 5-minute delayed disconnect runnable, and `onStop()` (`!isChangingConfigurations`) unconditionally unbinds `mBanalConnection` regardless of `isTracking()` (handling in-flight binds via `mIsBanalServiceBoundByActivity || mBanalServiceComm != null` and rejecting late `onServiceConnected()` when `!mIsBanalServiceBoundByActivity` via immediate `unbindService`), while immediately unbinding `BANALServiceRepository` (`bindReferenceCount == 0`, `_serviceBinder == null`, 1-Hz loop cancelled, `_isSearchingForNewDevices == false`, `_searchingForDevice == null` synchronously inside `releaseServiceConnectionLocked`) when `!isTracking()`.
     • Verify `ProcessLifecycleOwner` registration/detachment dispatches safely onto Main Looper when `BANALServiceRepository.getInstance()` is invoked off-Main (re-checking `@Volatile detached` before `addObserver`), and both `ProcessLifecycleOwner.onStop()` and background `TrackingMode.READY` (notification `ACTION_STOP` while backgrounded) trigger immediate idle teardown.
     • Verify normalized route matching (`route.trim().substringBefore("?").substringBefore("/")`) tears down immediately on `WORKOUTS`/non-sensor routes while idle without disturbing WorkManager exports. Tag `@Tst("TST-STB-054.3")`.
  4. *Foreground Live-Sensor Continuity, Rotation Survival & Contract Parity (`TST-STB-054.4`, `BanalServiceLifecycleCoordinatorTest.kt`, `MainActivityLifecycleTest.kt`, `BANALServiceRepositoryTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`)*:
     • Verify live-sensor routes (`START_TRACKING`, `SENSORS`, `MORNING_HRV*`, `HRV_TEST`, `MAP*`, `START_LOCATIONS`, incl. query/path variants) keep `BANALService` bound in foreground, survive `onPause()` (translucent permission dialog) and `isChangingConfigurations == true` (screen rotation), and immediately rebind upon returning from background or navigating back from `WORKOUTS`.
     • Verify active `TrackingMode.TRACKING` / `PAUSED` keeps `BANALServiceRepository` bound across `onStop()` and route changes (while Activity's `mBanalConnection` unbinds cleanly in `onStop()` and rebinds on `onResume()`).
     • Verify LoC ceilings (`BANALServiceRepository.kt <= 1,498 / 1,500`, `MainActivityWithNavigation.kt <= 1,500`, `BANALService.java <= 1,500`) and SWE.3 `banal_service.md` parity. Tag `@Tst("TST-STB-054.4")`.

---

### TST-STB-055: **Task-Safe Launcher Alias Switching, Device-Local Permission Backup Exclusion & Runtime-First Permission Detour Suite (`ATT-10635`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-055` (`REQ-STB-055.1`, `REQ-STB-055.2`, `REQ-STB-055.3`, `REQ-STB-055.4.1`, `REQ-STB-055.4.2`)
- **Component**: `LauncherIconManager.kt`, `MainActivityWithNavigation.kt`, `DeviceLocalPermissionPrefs.kt`, `ControlTrackingScreen.kt`, `BackgroundReliabilityPromptCard.kt`, `PermissionOnboardingSheet.kt`, `DevicesTabbedScreen.kt`, `ProcessExitReasonHelper.kt`, `BackupManager.kt`, `data_extraction_rules.xml`, `full_backup_content.xml`
- **Jira**: `ATT-10635`
- **Test Description**:
  1. *Task-Stack Guard & Chained External-Navigation Suppression Lifecycle (`TST-STB-055.1`, `LauncherIconManagerTest.kt`, `MainActivityLifecycleTest.kt`)*:
     • Verify `LauncherIconManager.onStop()` runs zero Main-thread Binder IPC and defers component mutation on `ioDispatcher` (`0` `setComponentEnabledSetting` calls) whenever `appTasks` reports `numActivities > 1` or `topActivity.packageName != context.packageName` (while preserving strict `mockk<Context>()` tests when `getSystemService` throws/returns `null`).
     • Verify `ExternalNavState` (`IDLE` / `ARMED_IN_FOREGROUND` / `PENDING_STOP`) preserves suppression across Android's chained `onPause -> deliverResults/arm -> onResume -> onPause -> onStop` sequence (and `onResume -> checkPreferences -> StravaHelper`), while clearing non-chained returns on `onHostActivityResumed()` / `onStart()` so a subsequent clean Home `onStop()` executes the swap.
     • Verify foreground / `ProcessLifecycleOwner` `STARTED` re-check inside `componentMutationLock` aborts a queued `ioDispatcher` swap if the app returns to foreground or `isTracking` becomes `true` before execution. Tag `@Tst("TST-STB-055.1")`.
  2. *Synchronized Enable-Before-Disable Ordering & Dual-Flavor `COMPONENT_ENABLED_STATE_DEFAULT` No-Op (`TST-STB-055.2`, `LauncherIconManagerTest.kt`)*:
     • Verify switching from manifest-default `STANDARD` (`COMPONENT_ENABLED_STATE_DEFAULT`) to `PIONEER` (or `GOLD`) calls `setComponentEnabledSetting(PIONEER, ENABLED, DONT_KILL_APP)` strictly **before** `setComponentEnabledSetting(STANDARD, DISABLED, DONT_KILL_APP)` via MockK `verifyOrder`, skips already-disabled manifest-default aliases, and aborts disabling others if enabling target throws.
     • Verify flavor-independent default-state matching (`STANDARD` on Play, `OPEN_SOURCE` on Open Source) with `COMPONENT_ENABLED_STATE_DEFAULT` executes `0` `setComponentEnabledSetting` calls and returns `false`. Tag `@Tst("TST-STB-055.2")`.
  3. *Device-Local Permission State Exclusion in Auto Backup & `.attbackup` (`TST-STB-055.3`, `BackupRulesXmlValidationTest.kt`, `BackupManagerCredentialExclusionTest.kt`, `BackgroundReliabilityPromptTest.kt`)*:
     • Parse `data_extraction_rules.xml` (`<cloud-backup>` and `<device-transfer>`) and `full_backup_content.xml` via XML DOM and assert `<exclude domain="sharedpref" path="device_local_permission_state.xml" />` is declared in all three sections alongside existing `auth_credentials_prefs.xml` / debug exclusions.
     • Verify `BackupManager` excludes `device_local_permission_state.xml` from staged `.attbackup` archives, and verify `ControlTrackingScreen` and `PostWorkoutReliabilityBannerHost` share `DeviceLocalPermissionPrefs` so restored legacy `pref_has_requested_foreground_perms = true` in default `SharedPreferences` does NOT mark location permanently denied on reinstall. Tag `@Tst("TST-STB-055.3")`.
  4. *Guarded Settings Launch, `ContextWrapper` Unwrapping, 3-Tier Battery Rollback & Runtime-First Fine Location Flow (`TST-STB-055.4`, `BackgroundReliabilityPromptTest.kt`, `ControlTrackingPermissionTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify `openAppPermissionSettings(context)` catches `ActivityNotFoundException` and rolls back suppression, and `launchBatteryOptimizationIntent` / `ProcessExitReasonHelper.openBatteryOptimizationSettings` arm suppression without constructing `ProFeatureManager` (§5.5) and clear suppression ONLY when all 3 fallback tiers throw.
     • Verify `PostWorkoutReliabilityBannerHost` unwraps `ContextWrapper` via `context.findActivity()`, invokes Android's native runtime `ACCESS_FINE_LOCATION` launcher FIRST (`0` premature Settings launches) when `finishedWorkoutCount >= 1` and `!hasFineLocation`, cascades to `ACCESS_BACKGROUND_LOCATION` once fine location is granted, and falls back to Settings only on permanent denial or immediate OS auto-denial. Tag `@Tst("TST-STB-055.4")`.
- **Verification Evidence**: Verified (`ATT-10635`, `103/103 PASS` across 10 Tier-1 unit/Robolectric/Compose/contract suites + `:app:detekt` `0` unbaselined issues, `@Tst("TST-STB-055.1"`–`.4")` across `LauncherIconManagerTest`, `MainActivityLifecycleTest`, `BackupRulesXmlValidationTest`, `BackupManagerCredentialExclusionTest`, `BackgroundReliabilityPromptTest`, `ControlTrackingPermissionTest`). Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10635/`.

---

### TST-STB-056: **Launcher Icon Exception/Concurrency, App Shell Coroutine/Route Hardening & Off-Main UI I/O Suite (`ATT-10259`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-056` (`REQ-STB-056.1`–`REQ-STB-056.5`)
- **Component**: `LauncherIconManager.kt`, `ATrainingTrackerApp.kt`, `NavRoutes.kt`, `FirstJubileeCelebrationDialog.kt`, `PlayInAppReviewLauncher.kt`, `SensorDiagnosticShareSheet.kt`, `WorkoutHeader.kt`, `SportTypesComposeHelpers.kt`, `ManualClusterScreen.kt`, `WorkoutClusterHeatmapHeaderAndDashboard.kt`, `strings_export.xml`
- **Jira**: `ATT-10259`
- **Test Description**:
  1. *Launcher Icon Concurrency Serialization & Narrowed Exception Safety (`TST-STB-056.1`, `LauncherIconManagerTest.kt`)*:
     • Verify concurrent multi-thread invocations of `applyLauncherIcon()` and `applyDesiredLauncherIconForBackgroundStop()` serialize cleanly under `componentMutationLock` with zero overlapping `PackageManager` mutations and target-enable strictly before disabling other aliases.
     • Verify non-fatal `Exception` (`SecurityException`/`RuntimeException`) returns `false` while fatal JVM `Error` (`AssertionError`) and `CancellationException` propagate unhandled out of `applyLauncherIcon()`. Tag `@Tst("TST-STB-056.1")`.
  2. *Jubilee Parent-Scope `NonCancellable` Persistence & Guarded `AntAlertDialogsOverlay` Store Launch (`TST-STB-056.2`, `AppShellAndNavRoutesHardeningTest.kt`)*:
     • Verify cancelling a child dialog scope or clearing `firstJubileeCelebrationState = null` immediately upon all 4 actions still completes `settingsDataStore.setHasShownFirstJubileePrompt(true)` via parent scope + `NonCancellable`.
     • Verify `launchPlayStorePackageSafely(context, packageName)` tries `market://` first, falls back to `https://play.google.com/...`, and catches `ActivityNotFoundException` on both intents without crashing. Tag `@Tst("TST-STB-056.2")`.
  3. *`NavRoutes` Query Encoding, Drawer Mapping & `PlayInAppReviewLauncher` Activity Lifecycle Guard (`TST-STB-056.3`, `AppShellAndNavRoutesHardeningTest.kt`, `NavRoutesZoneTest.kt`, `PlayInAppReviewLauncherTest.kt`)*:
     • Verify `NavRoutes.supporter(planId, pushed)`, `NavRoutes.trainingZones(initialTab, promptReason, pushed)`, and `NavRoutes.athleteProfile(tab)` percent-encode `&`, `=`, `?`, `#`, `/`, and spaces into `%26`, `%3D`, `%3F`, `%23`, `%2F`, `%20` in plain JVM tests while preserving clean tokens (`hr_paired`, `pwr_paired`, `hrv`), and verify `toDrawerItemId()` maps `SPORTING_JOURNEY` (and `?pushed=true`) to `R.id.drawer_periods` and `HRV_TEST` to `R.id.drawer_training_zones`.
     • Verify `PlayInAppReviewLauncher.launch(activity, onFallback)` skips `launchReviewFlow()` and `onFallback()` when `activity.isFinishing` or `activity.isDestroyed` is `true` both before requesting and asynchronously when `requestReviewFlow()` completes. Tag `@Tst("TST-STB-056.3")`.
  4. *`SensorDiagnosticShareSheet` `try/catch/finally`, Share Failure Recovery & 9-Language Parity (`TST-STB-056.4`, `SensorDiagnosticShareSheetHardeningTest.kt`, `TranslationParityTest.kt`)*:
     • Verify `isPackaging` always resets to `false` in `finally` on success, packaging failure, unexpected exception, and coroutine cancellation (with `CancellationException` re-thrown).
     • Verify `FileProvider.getUriForFile` (`IllegalArgumentException`) and `startActivity(chooser)` (`ActivityNotFoundException`) failures are caught, emit localized `diagnostic_bundle_share_failed` Toast, do NOT invoke `onDismiss()`, and verify `diagnostic_bundle_create_failed` / `diagnostic_bundle_create_failed_generic` / `diagnostic_bundle_share_failed` pass `TranslationParityTest` across all 9 locales. Tag `@Tst("TST-STB-056.4")`.
  5. *Off-Main `WorkoutHeader` Sidecar Check & `rememberSportTypesList` Async IO + Caller Hydration (`TST-STB-056.5`, `WorkoutHeaderSidecarOffMainTest.kt`, `SportTypesComposeHelpersTest.kt`)*:
     • Verify `WorkoutHeader` invokes `PolarRawTelemetryPruner.hasSidecar` strictly on `ioDispatcher` (never Main thread) when the overflow menu opens and renders the diagnostic menu item once `true` resolves.
     • Verify `rememberSportTypesList` executes `SportTypesRepository` queries strictly off the Main thread on initial load and on `sportTypesChanged` recomposition, and verify `ManualClusterScreen` / `EditWorkoutClusterIdentityDialog` hydrate `selectedSportName` as soon as the async list emits. Tag `@Tst("TST-STB-056.5")`.
- **Verification Evidence**: Verified (`ATT-10259`, `75/75 PASS` across 10 Tier-1 unit/Robolectric/Compose/contract suites — `LauncherIconManagerTest` `15/15`, `AppShellAndNavRoutesHardeningTest` `4/4`, `NavRoutesZoneTest` `5/5`, `PlayInAppReviewLauncherTest` `5/5`, `FirstJubileeCelebrationDialogTest` `10/10`, `SensorDiagnosticShareSheetHardeningTest` `3/3`, `WorkoutHeaderSidecarOffMainTest` `2/2`, `SportTypesComposeHelpersTest` `3/3`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `16/16` — plus `:app:compileOpensourceDebugKotlin` & `:app:assemblePlayDebug` PASS, live `emulator-5554` smoke `0` crashes). Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10259/`.

---

### TST-STB-057: **`ui/clusters/` Marker Descriptor Caching, Off-Main Metadata & Dialog Scoring, Loading/Split-Load Concurrency Safety & Reactive State Hydration Suite (`ATT-10274`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-057` (`REQ-STB-057.1`–`REQ-STB-057.5`)
- **Component**: `ClusterData.kt`, `WorkoutClustersViewModel.kt`, `MyPreferenceManager.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterHeatmapHeaderAndDashboard.kt`, `WorkoutClusterComponents.kt`, `WorkoutClustersScreen.kt`, `WorkoutClusterSplitSheet.kt`, `ManualClusterScreen.kt`, `WorkoutClusterDialogs.kt`, `MapScreenWithTrack.kt`
- **Jira**: `ATT-10274`
- **Test Description**:
  1. *Bounded Per-Type Cluster Member Marker Descriptor Caching (`TST-STB-057.1`, `WorkoutClusterHeatmapMarkerCacheTest.kt`)*:
     • Verify building member and fingerprint `LocationMarker`s for `50` member workouts (`250` `ClusterPeakMarker`s across all 5 `ClusterMarkerType`s) via the shared helper used by `WorkoutClusterHeatmapScreen` and `ClusterOnMapSheet` invokes the descriptor factory `0` times when `!isGoogleMapsReady` and `<= 5` times once `READY` (never caching `null` descriptors across `WARMING_UP -> READY`) and shares identical `BitmapDescriptor` references per type; verify filtered subsets invoke `<= enabledMarkerTypes.size` times. Tag `@Tst("TST-STB-057.1")`.
  2. *Off-Main Cluster Metadata, Equipment & Candidate Dialog Loading (`TST-STB-057.2`, `WorkoutClustersViewModelTest.kt`, `ClusterItemAndFilterPolishTest.kt`, `ClusterItemThumbnailComposeTest.kt`, `WorkoutClusterTrendLayoutAndVisibilityTest.kt`, `WorkoutClusterDeleteTest.kt`, `WorkoutClusterSplitDialogContractTest.kt`, `WorkoutClusterDialogsUiTest.kt`, `WorkoutClusterSelectionDialogTest.kt`, `WorkoutClusterMergeDialogContractTest.kt`)*:
     • Verify `availableEquipment`, `sportMetadataById`, `clusterLocationNames` (including `_selectedCluster`), `loadCandidateClustersForCluster`, and `loadCandidateClustersForWorkout` execute strictly on the injected `ioDispatcher` with zero `knownLocationsRepo.getMyLocation` SQLite calls, Frame 0 falls back cleanly to `cluster.bSportType`, and Compose list items, heatmap header/dashboard, and merge/move candidate dialogs render preloaded metadata and async candidates with zero Main-thread SQLite blocking. Tag `@Tst("TST-STB-057.2")`.
  3. *Guaranteed Loading Reset & Malformed-Polyline Resilience (`TST-STB-057.3`, `WorkoutClustersViewModelTest.kt`)*:
     • Verify overlapping `recalculateClusters()` calls are blocked by atomic re-entrancy guard and exceptions, cancellation, or a pre-cancelled scope reset `_isRecalculating = false` before completion events (`Rule 74`).
     • Verify `selectCluster()` increments `selectionGeneration` on entry (including `null`) and resets `_mapState.isLoading = false` on DB failure without clobbering a superseding selection's `isLoading = true`, and verify a corrupt `mapPolyline` skips only the invalid track while sibling tracks still decode and render. Tag `@Tst("TST-STB-057.3")`.
  4. *Tracked Cancellable Split-Preview Loading & Cancellation Propagation (`TST-STB-057.4`, `WorkoutClustersViewModelTest.kt`, `WorkoutClusterSplitMapPreviewTest.kt`, `ClusterImperialAndLocaleUiTest.kt`)*:
     • Verify `closeSplitPreview()` cancels an in-flight `openSplitPreview(cluster)` load job so `_detectedVariants` cannot repopulate after dismissal, and verify opening `WorkoutClusterSplitSheet` from `WorkoutClusterHeatmapScreen` invokes `openSplitPreview` once per open.
     • Verify `CancellationException` propagates out of `handleClusterSplitEvent` and `ManualClusterScreen` camera move, and verify `moveWorkout`, `unassignWorkout`, and `createNewClusterFromWorkout` run on injected `ioDispatcher`. Tag `@Tst("TST-STB-057.4")`.
  5. *Reactive Tuning/Filter Observation, Keyed Sport/Navigation State & Scoped Post-Edit Peek (`TST-STB-057.5`, `WorkoutClustersViewModelTest.kt`, `WorkoutClusterDialogsUiTest.kt`, `SportTypesComposeHelpersTest.kt`, `ClusterImperialAndLocaleUiTest.kt`, `WorkoutClustersScreenStateTest.kt`)*:
     • Verify `WorkoutClustersViewModel` reactively updates all 7 clustering tuning properties (`clusterUseSportType`, `clusterUseAltitudePos`, tolerances, threshold) from `TuningPreferencesDataStore.tuningConfigFlow` and synchronizes with `MyPreferenceManager.clusterFilterCriteriaFlow` and `clusterFilterResetEvents` (skipping no-op `unackedFilterWrites`, adopting external non-empty filters, resetting external Drawer/Back clear to `minHitCount = 5` per `REQ-UI-467.1` even when key was absent, and preserving local `clearFilterCriteria()` -> `minHitCount = null` per `REQ-UI-467.2`).
     • Verify `EditWorkoutClusterIdentityDialog` keys form state on `cluster.id` and hydrates async `rememberSportTypesList()`, `ManualClusterScreen` hydrates async sport list safely, `WorkoutClustersScreen` keys `targetClusterId` on `initialClusterId`, and returning from `EditWorkoutScreen` opened from `WorkoutList` does not invoke `selectWorkoutForPeek`. Tag `@Tst("TST-STB-057.5")`.

---

### TST-STB-058: **KnownLocations Imperial/State/Null-Island Hardening & `LatLngBounds`/ZoomMath/TrendMath/LiveClimb/`roundToInt` Non-Finite Safety Suite (`ATT-10275`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-058` (`REQ-STB-058.1`–`REQ-STB-058.5`)
- **Component**: `SafeLatLngBounds.kt`, `NumericSafety.kt`, `KnownLocationsUnitConversions.kt`, `KnownLocationsFilterBottomSheet.kt`, `KnownLocationsViewModel.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`, `KnownLocationMergeDialogs.kt`, `KnownLocationZoomMath.kt`, `RouteOnMapScreen.kt`, `RouteProximityRanker.kt`, `ForkDecisionCard.kt`, `TurnPromptBanner.kt`, `RouteSegmentsBreakdownSection.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterMapThumbnail.kt`, `WorkoutClusterSplitSheet.kt`, `WorkoutClusterTrendMath.kt`, `ManualClusterScreen.kt`, `ClusterTuningContent.kt`, `SegmentOnMapScreen.kt`, `SegmentRoutesSection.kt`, `ClimbDetailSheet.kt`, `ClimbOnMapScreen.kt`, `LiveClimbSheet.kt`, `values*/strings_filters.xml`
- **Jira**: `ATT-10275`
- **Test Description**:
  1. *Imperial Altitude Bounds, Non-Finite Formatting & Filter Clear-All Reset (`TST-STB-058.1`, `KnownLocationsUnitConversionTest.kt`, `KnownLocationsFilterUiTest.kt`)*:
     • Verify `KnownLocationsUnitConversions.parseInputToMeters` accepts valid imperial elevations `10000`, `29527`, and `-1640` ft (converting before checking `[-500.0, 9000.0]` m) and rejects `29528`, `-1641`, `NaN`, and `Infinity`; verify `formatAltitude` returns `"--"` and `formatAltitudeForEdit` returns `""` on `NaN`/`±Infinity` (with `toLong()` avoiding 32-bit truncation), and `metersToFeet` returns `0L` on non-finite meters.
     • Verify `KnownLocationsFilterBottomSheet` Clear All resets draft and applied `minStarts` to `null` (`alwaysShowManualLocations = false`, `query = ""`). Tag `@Tst("TST-STB-058.1")`.
  2. *Null-Island-Free Creation, Frame-0 Loading, Linearizable Reactive Units/Merge & Keyed 9-Locale Editor (`TST-STB-058.2`, `KnownLocationsViewModelTest.kt`, `KnownLocationsScreenTest.kt`, `EditKnownLocationDialogTest.kt`, `EditKnownLocationSheetComposeTest.kt`, `TranslationParityTest.kt`)*:
     • Verify `openCreateDialog()` sets `showMap = true` and guards non-finite `defaultAltitude`, `createLocation()`/`updateLocation(id = 0L)`/`updateEditingCoordinates()` reject `(0.0, 0.0)` / non-finite coordinates, and `EditKnownLocationSheetContent` disables Save on Null-Island until a valid coordinate is selected via map picker (passing `selectedLatLng` to `resolveFinalKnownLocationName` & `LocationMiniMap`, and `emptyList()` to `rememberOfflineBaseMapState` while invalid).
     • Verify `KnownLocationsListContent` renders a loading indicator instead of the empty state when `isLoading = true`; verify reactive `isMetricFlow` updates `uiState.isMetric` while preserving `initialIsMetric` precedence; verify linearizable `UiInputs` prevents dual-write clobbering and multi-field tearing; verify `loadCandidateLocationsForMerge` executes on `defaultDispatcher` filtering finite `dist <= 2000.0` without swallowing cancellation; verify `EditKnownLocationSheetContent` resets on `location.id`/`isMetric` change, keys `selectedLatLng` on `(location.id, location.latLng)`, and displays 9-locale localized `known_location_invalid_altitude_error` / `known_location_coordinates_required_error` passing `TranslationParityTest`. Tag `@Tst("TST-STB-058.2")`.
  3. *Shared Validated `LatLngBounds` Construction & Null-Island Filtering (`TST-STB-058.3`, `SafeLatLngBoundsAndNumericSafetyTest.kt`, `ClimbDetailSheetContractTest.kt`, `WorkoutClusterSplitMapPreviewTest.kt`)*:
     • Verify `buildValidatedLatLngBounds` and all 6 in-scope map viewport builders (`RouteOnMapScreen`, `WorkoutClusterHeatmapScreen`, `WorkoutClusterMapThumbnail`, `WorkoutClusterSplitSheet`, `SegmentOnMapScreen`, `ClimbDetailSheet`) return `null` without throwing on `minLat > maxLat`, `NaN`/`Infinity`, out-of-range coordinates, or Null-Island `(0.0, 0.0)`, fall back from invalid explicit box bounds to valid start/end/apex in thumbnail and split sheet, preserve antimeridian wraps (`minLng > maxLng`), validate `zeroAreaPadDeg`, clamp polar zero-area climb padding to `[-90.0, 90.0]`, and wrap longitude to `[-180.0, 180.0)`. Tag `@Tst("TST-STB-058.3")`.
  4. *Finite-Value Protection Across Zoom, Trend, Live-Climb, Proximity, Manual-Cluster & Tuning (`TST-STB-058.4`, `KnownLocationZoomMathTest.kt`, `WorkoutClusterTrendMathTest.kt`, `RouteProximityRankerTest.kt`, `ClusterTuningUiBehaviorTest.kt`, `ManualClusterValidationTest.kt`, `TurnPromptAndLiveClimbSafetyTest.kt`)*:
     • Verify `KnownLocationZoomMath` returns finite zoom within `[MIN_ZOOM, MAX_ZOOM]` on `NaN`/`Infinity` latitude or `thumbnailHeightDp <= 0`; verify `WorkoutClusterTrendMath` excludes `Double.POSITIVE_INFINITY` and subnormal overflow speeds, guards `avgSpeed`/`avgPace`/`scaleMax - scaleMin` overflow, and guards all `findNearestPoint` inputs/point coords/distances; verify `LiveClimbSheet` passes `null` (not `NaN`) on non-finite `currentProgressFraction`; verify `RouteProximityRanker.filterAndRankRoutes` rejects invalid/Null-Island coordinates and non-finite/negative radii; verify `ManualClusterScreen` rejects `<= 0.0`/`NaN`/`Infinity` distances and Null-Island coordinates via `LocaleNumberParser`; verify `ClusterTuningContent` clamps `currentMasterValue` and all 5 sub-sliders before `TuningSliderItem` and `String.format`. Tag `@Tst("TST-STB-058.4")`.
  5. *Safe Finite Rounding & Climb Telemetry Sanitization (`TST-STB-058.5`, `SafeLatLngBoundsAndNumericSafetyTest.kt`, `ForkDecisionCardTest.kt`, `TurnPromptAndLiveClimbSafetyTest.kt`, `ClimbDetailSheetContractTest.kt`)*:
     • Verify `safeRoundToInt` / `safeCoerceIn` (including non-finite or `min > max` bounds) across finite, overflow, `NaN`, and `±Infinity` inputs; verify `ForkDecisionCard`, `TurnPromptBanner` (turn + off-route + `overlayAlpha`), `RouteSegmentsBreakdownSection`, `SegmentRoutesSection`, `ClimbOnMapScreen` (`NaN` grades/altitudes), and `EditKnownLocationDialog` render cleanly on non-finite inputs without throwing `IllegalArgumentException` or emitting `"NaN"`/`"Infinity"` strings. Tag `@Tst("TST-STB-058.5")`.
- **Verification Evidence**: `162/162` Tier-1 targeted unit/Compose/contract tests PASS across `26` suites (`:app:testPlayDebugUnitTest`, including `TranslationParityTest` `12/12` and `ArchitectureConformanceContractTest` `17/17`), `:app:detekt` `0` issues, `:app:assemblePlayDebug` PASS, live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNGs in `docs/engineering/walkthroughs/img/ATT-10275_*.png`), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10275/`.

---

### TST-STB-059: **`HrvRampTestViewModel` & `HrvRampTestScreen` Concurrency, Physics, Leaks & UI Hardening Suite (`ATT-10263`)** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Requirement(s)**: `REQ-STB-059` (`REQ-STB-059.1`–`REQ-STB-059.4`)
- **Component**: `HrvRampTestViewModel.kt`, `HrvRampTestConfig.kt`, `HrvRampTestStateMachine.kt`, `HrvRampTestScreen.kt`, `HrvRampTestActiveCard.kt`, `HrvRampTestPreviews.kt`, `HrvRampTestViewModelTest.kt`, `HrvRampTestScreenTest.kt`, `HrvRampTestScreenComposeTest.kt`, `HrvRampTestScreenScreenshotTest.kt`, `values*/strings_hrv.xml`
- **Jira**: `ATT-10263`
- **Verification Evidence**: Tier-1 targeted & contract PASS `72/72` (`HrvRampTestViewModelTest 23/23` `@Tst("TST-STB-059.1"`–`.3")`, `HrvRampTestScreenTest 6/6`, `HrvRampTestScreenComposeTest 7/7` incl. `de`/`pl` `StressLocaleComposeTestHelper` & observable locale recomposition `@Tst("TST-STB-059.4")`, `HrvRampTestScreenScreenshotTest 4/4` `@Tst("TST-STB-059.4")`, `TranslationParityTest 12/12`, `ArchitectureConformanceContractTest 18/18`, `GoldenScreenshotOutputContractTest 2/2`), `:app:detekt` `0` unbaselined issues, `0` `Locale.getDefault()` in `ui/hrv/HrvRampTest*.kt`, live `emulator-5554` smoke (`0` crashes) + `Rule 8.5` EN/DE PNGs inspected via `read_file`, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10263/`.
- **Test Description**:
  1. *Off-Main Workout Tagging, Pure CAS Transitions & Running Ramp Physics (`TST-STB-059.1`, `HrvRampTestViewModelTest.kt`)*:
     • Verify `tagActiveWorkoutWithProtocol()` executes `updateWorkoutSummary`/`updateWorkoutName` strictly on injected `ioDispatcher` (zero execution on Main `dispatcher`), deduplicates overlapping 1-Hz ticks, and completes pending tag writes before dispatching `REQUEST_STOP_TRACKING` on `finishTest()` and `COOLDOWN -> FINISHED` when `workoutId > 0`.
     • Verify `processTick()` dispatches `REQUEST_NEW_LAP`/`REQUEST_STOP_TRACKING` strictly once outside `_uiState.update` and ramps `HrvTestSport.RUNNING` `GUIDED_RAMP` target at `+0.25 km/h/min` (`8.0 -> 8.25 -> 8.50 km/h` over 2 min) while `CYCLING` retains `+15.0 W/min`. Tag `@Tst("TST-STB-059.1")`.
  2. *ViewModel Lifecycle Cleanup & Authentic Smoothed-Stream Pre-Flight Gating (`TST-STB-059.2`, `HrvRampTestViewModelTest.kt`)*:
     • Verify `onCleared()` cancels `tuningJob` (stopping `dfaA1ThresholdT2Flow` collection) alongside `timerJob`, `telemetryJob`, `rrBeatListener` removal, and `unbindFromBANALService()` (`TST-STB-054.1`).
     • Verify `SMOOTHED_STREAM` and `QUANTIZED_SYNTHETIC` from `BANALServiceRepository.resolveHrvDeviceStatus(null)` AND from `>= 30` synthetic quantized `RrBeatEvent`s resolve to `SensorQualityTier.UNSUITABLE` with `canStartTest = false`, while valid physiological ECG beats yield `HIGH` and `canStartTest = true`. Tag `@Tst("TST-STB-059.2")`.
  3. *Clean Cancel Teardown, Synchronized Bounded RR Buffer, Disconnect Telemetry Clearing & Canonical Speed Conversion (`TST-STB-059.3`, `HrvRampTestViewModelTest.kt`)*:
     • Verify `cancelTest()` during active phases broadcasts `REQUEST_STOP_TRACKING` when tracking, clears `bufferedBeats`, and resets `isWorkoutTagged = false` and step/elapsed counters.
     • Verify concurrent multi-thread `rrBeatListener` bursts exceeding `180` beats remain synchronized and bounded `<= 180` without exceptions; verify sensor disconnect (`emptyList()`) clears `currentHr`, `currentPower`, `currentSpeedMps`, `currentSpeedKmh`, `currentDfaA1`, and `currentArtifactRate` to `null` and reverts `CONFIG` to `UNSUITABLE`; verify canonical `MyHelper.mps2userUnit()` conversion. Tag `@Tst("TST-STB-059.3")`.
  4. *Behavioral Compose UI, Back Confirmation, Finished Copy, Touch Targets, Unit/Locale Formatting & 9-Locale Parity (`TST-STB-059.4`, `HrvRampTestScreenComposeTest.kt`, `HrvRampTestScreenTest.kt`, `TranslationParityTest.kt`)*:
     • Render `HrvRampTestContent` via Robolectric `createComposeRule()` verifying: active-phase Back (top-bar & `BackHandler`) opens the `AppDialogActions.DestructiveConfirmButton` confirmation dialog (Abort invokes `cancelTest` + `onNavigateBack`; Stay dismisses without cancelling), while `CONFIG`/`FINISHED` Back navigates directly; `ProtocolFinishedCard` displays `hrv_test_finished_title` & `hrv_test_btn_done`; all 6 action buttons measure `>= 48.dp`; `SegmentedButton` labels render single-line (`softWrap = false`) in DE `360.dp`; Imperial mode renders `mph` via `SpeedFormatter`; Light/Dark/AMOLED `@Preview`s render cleanly; `TranslationParityTest` passes 100% across all 9 locales with zero CE/EU MDR/FDA/"medical-grade"/diagnostic terms. Tag `@Tst("TST-STB-059.4")`.

---

### TST-STB-060: **`database/` Fail-Fast Migrations, Explicit WAL & `busy_timeout`, Backfill Concurrency/Durability & Transaction Lock Hardening Suite (`ATT-10977`)** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-060` (`REQ-STB-060.1`–`REQ-STB-060.4`)
- **Component**: `BaseDatabaseManager.kt`, `TrackingSQLiteOpenHelper.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `LapsDatabaseManager.java`, `KnownLocationsDatabaseManager.java`, `WorkoutClusterDatabaseManager.kt`, `EquipmentDbHelper.java`, `HrvReadinessDatabaseManager.kt`, `RoutesDatabaseManager.kt`, `DistanceOffsetBackfillHelper.kt`, `PowerOutlierBackfillHelper.kt`, `DatabaseBackfillManager.kt`, `TrackingViewsDatabaseManager.java`, `ElevationCacheDatabaseManager.kt`, `WorkoutClusterRepository.kt`, `ErtsPostWorkoutRecomputer.kt`, `ErtsFootPodOdometryHelper.kt`, `FootPodPostWorkoutCalibrator.kt`, `HrvPostWorkoutRecomputer.kt`
- **Jira**: `ATT-10977`
- **Test Description**:
  1. *Fail-Fast `onUpgrade`, Schema Default Parity, Aligned Stream Migration & Fail-Closed `onDowngrade` (`TST-STB-060.1`, `DatabaseMigrationWalAndConcurrencyHardeningTest.kt`, `RoutesRealSqliteMigrationTest.kt`, `WorkoutClusterRealSqliteMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`)*:
     • Trigger forced SQLite failures during `onUpgrade` in `WorkoutClusterDbHelper`, `WorkoutSummariesDbHelper` (v11), `EquipmentDbHelper`, and `HrvReadinessDbHelper` via Robolectric real SQLite, asserting `SQLiteException` propagates and `PRAGMA user_version` does not advance.
     • Verify idempotent re-execution when columns already exist in `WorkoutClusterDbHelper`, `EquipmentDbHelper`, and `HrvReadinessDbHelper`, verify `RouteClusters.b_sport_type` `dflt_value == "'UNKNOWN'"` in both `onCreate` and `onUpgrade`, verify `WorkoutSummariesDbHelper` `oldVersion == 8` with legacy `WorkoutNamePatterns` adds `counter` (while absent `WorkoutNamePatterns` is never created), verify `RoutesDbHelper` v5$\rightarrow$v11 populates exact bounds via single-pass SQL `GROUP BY`, verify `migrateOneWorkout` produces equal-length aligned `(altitude, distance)` streams when rows contain partial `NULL`s, and verify `onDowngrade(db, newVersion + 1, newVersion)` throws `SQLiteException` across `TrackingSQLiteOpenHelper` and direct `database/` helpers while `StravaUploadDbHelper.onDowngrade` remains dual-format compatible. Tag `@Tst("TST-STB-060.1")`.
  2. *Explicit WAL & `PRAGMA busy_timeout = 5000` Across Open & `ATT-289` Quiescence Reopen (`TST-STB-060.2`, `DatabaseMigrationWalAndConcurrencyHardeningTest.kt`, `BaseDatabaseManagerTest.kt`)*:
     • Open file-backed primary databases via `BaseDatabaseManager` (`WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `LapsDatabaseManager`) and `TrackingSQLiteOpenHelper` (`WorkoutClusterDatabaseManager`, `RoutesDatabaseManager`, `EquipmentDbHelper`, `HrvReadinessDatabaseManager`) in Robolectric real SQLite; assert `PRAGMA journal_mode` equals `"wal"` and `PRAGMA busy_timeout` equals `5000`.
     • Quiesce and close handles via `DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)`, reopen via `getDatabase()`, and re-assert `journal_mode == "wal"`, `busy_timeout == 5000`, passive `WorkoutSummariesDbHelper.onOpen`, and zero regressions in `BaseDatabaseManagerTest` (relaxed MockK) and `WorkoutDeletionCascadeIntegrationTest` (`PRAGMA foreign_keys` unchanged on `WorkoutSummaries.db`). Tag `@Tst("TST-STB-060.2")`.
  3. *Backfill Shared-Lock Exclusion, Durable Marker Ordering & Mid-Loop Reopen Resilience (`TST-STB-060.3`, `DatabaseMigrationWalAndConcurrencyHardeningTest.kt`, `DistanceOffsetBackfillHelperTest.kt`, `PowerOutlierBackfillTest.kt`, `DatabaseBackfillManagerTest.kt`)*:
     • Hold the in-flight lock via a concurrent backfill pass and verify `DistanceOffsetBackfillHelper.backfillSynchronous` and `PowerOutlierBackfillHelper.backfillSynchronous` return `emptyList()` immediately without racing, and release the lock cleanly in `finally` on exception.
     • Simulate `doneFile` write failure (e.g., `doneFile` path occupied by a non-empty directory) during `DistanceOffsetBackfillHelper` and `PowerOutlierBackfillHelper` runs and assert `restoreFile` is NOT deleted and the backfill loop terminates immediately (`isRunning == false`) so the next launch retries without spinning.
     • Simulate `DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections = true)` between batches during `DatabaseBackfillManager`, `DistanceOffsetBackfillHelper`, and `PowerOutlierBackfillHelper` multi-batch loops and assert per-batch handle re-fetch recovers via `ATT-289` without `IllegalStateException`. Tag `@Tst("TST-STB-060.3")`.
  4. *Transaction-Scoped TOCTOU Fixes, Pre-Tx DataStore Load, Lock/Cursor Hygiene, `ioDispatcher` Repair, Static UTC Parser & FootPod Dual-DB Rollback (`TST-STB-060.4`, `DatabaseMigrationWalAndConcurrencyHardeningTest.kt`, `TrackingViewsDatabaseManagerTest.kt`, `ElevationCacheDatabaseManagerTest.kt`, `ErtsPostWorkoutRecomputerTest.kt`, `FootPodPostWorkoutCalibratorTest.kt`, `HrvPostWorkoutRecomputerTest.kt`)*:
     • Verify `TrackingViewsDatabaseManager.moveTabView` & `copyTabViewToActivityTypes`, `WorkoutSummariesDatabaseManager.applyInferredIdentity` & `reassignWorkoutsToCluster`, and `HrvPostWorkoutRecomputer` durability extrema execute reads + writes atomically inside a single transaction (rolling back completely on mid-tx failure and preserving explicit `UPLOAD_TO_STRAVA` opt-out `0`).
     • Verify `TrackingViewsDbHelper` v18 upgrade pre-loads DataStore zone preferences in `onConfigure` strictly while `!db.inTransaction()` (`0 < version < 18`, zero DataStore I/O on `v >= 18`); verify `ElevationCacheDatabaseManager.seedFromRoutes`/`seedFromSegments` close external cursors before writing `ElevationCache.db` in bounded `<= SEED_BATCH_SIZE` (`500`) chunks without holding manager monitors across external scans; verify `WorkoutClusterRepository.repairClusterMetadata` dispatches onto injected `ioDispatcher` (not `Dispatchers.Default`); verify `ErtsPostWorkoutRecomputer` performs zero cross-DB queries while `WorkoutSamples.db` cursor is open and `parseTimestampMs` parses all supported UTC formats identically via static `DateTimeFormatter`s; and verify `FootPodPostWorkoutCalibrator` restores prior `Devices.db` `calibrationFactor`, skips `CALIBRATION_FACTOR_CHANGED` broadcast, and aborts (`return false`/rethrow) if `EquipmentRepository.recordFootPodCalibration` throws or returns `-1L`. Tag `@Tst("TST-STB-060.4")`.

---

### TST-STB-061: **`database/` Context Normalization, Cancellation/Error Propagation, `saveLap` Return & Operational Hygiene Suite (`ATT-10978`)** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-061` (`REQ-STB-061.1`–`REQ-STB-061.3`)
- **Component**: `TrackingSQLiteOpenHelper.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `EquipmentDbHelper.java`, `TrackingViewsDatabaseManager.java`, `LapsDatabaseManager.java`, `WorkoutClusterRepository.kt`, `WorkoutPhotoManager.kt`, `FootPodPostWorkoutCalibrator.kt`, `ErtsFootPodOdometryHelper.kt`, `ErtsRunningDynamicsRecomputer.kt`, `EquipmentAndSportTypeDiscoveryManager.kt`, `MilestoneAutoNamingManager.kt`, `EquipmentReconciliationHelper.kt`, `HrvPostWorkoutRecomputer.kt`, `WorkoutRrRepository.kt`, `ClusterWorkoutDataPort.kt`, `WorkoutRepository.kt`
- **Jira**: `ATT-10978`
- **Test Description**:
  1. *Application-Context Normalization & `WorkoutClusterRepository` Scope Guard (`TST-STB-061.1`, `DatabaseContextExceptionAndHygieneHardeningTest.kt`, `TrackOnMapClusterActionViewModelTest.kt`)*:
     • Wrap an application `Context` in a distinct Activity-like `ContextWrapper` and instantiate `WorkoutSamplesDbHelper`, `WorkoutSamplesDatabaseManager`, `EquipmentDbHelper`, `TrackingViewsDbHelper`, `WorkoutSummariesDbHelper`, `KnownLocationsDbHelper`, `LapsDbHelper`, and `TrackingSQLiteOpenHelper` subclasses; assert the retained `mContext` / normalized context equals `applicationContext` (never the wrapper) and falls back cleanly when `applicationContext == null`.
     • Verify `FootPodPostWorkoutCalibrator` (`estimateRefinedFactorInMemory`, `calibratePostWorkout`) and `ErtsFootPodOdometryHelper` (`buildPass1FootPodAggregation`) operate without `NullPointerException` when `context.applicationContext` returns `null`.
     • Verify `WorkoutClusterRepository.getInstance(context, scopeA)` returns the same instance when re-invoked with `scopeA`, and throws `IllegalStateException` when re-invoked with a distinct `scopeB` without `resetForTesting(null)`. Tag `@Tst("TST-STB-061.1")`.
  2. *`CancellationException` / JVM `Error` Propagation & `LapsDatabaseManager.saveLap` Status Surfacing (`TST-STB-061.2`, `DatabaseContextExceptionAndHygieneHardeningTest.kt`, `LapsDatabaseManagerTest.kt`, `WorkoutPhotoManagerTest.kt`)*:
     • Inject a `CancellationException` inside `WorkoutPhotoManager.importStravaPhotos` and assert cancellation propagates uncaught instead of being swallowed and returning `0`.
     • Inject `CancellationException` and JVM `AssertionError` / `OutOfMemoryError` into narrowed `database/` catch sites (`ErtsRunningDynamicsRecomputer`, `EquipmentAndSportTypeDiscoveryManager`, `MilestoneAutoNamingManager`, `WorkoutClusterRepository.syncClusterAfterWorkoutDeletion`, `WorkoutSamplesDatabaseManager.resolveBarometricDeviceNames`/`getTableName`, `EquipmentReconciliationHelper`, `HrvPostWorkoutRecomputer`, `WorkoutRrRepository.getInstance`, `WorkoutSummariesDatabaseManager.deleteWorkout`) and assert `CancellationException` and `Error` propagate uncaught while recoverable `Exception`s degrade gracefully.
     • Verify `LapsDatabaseManager.saveLap(...)` returns `true` on valid SQLite insert, `false` on zero-duration/zero-distance rejection (`REQ-TRK-002`), and `false` when `SQLiteDatabase.insertOrThrow` throws `SQLiteException`. Tag `@Tst("TST-STB-061.2")`.
  3. *Dead-Code Removal, Transactional `createNewTable`, `MAX_TABLE_NAME_LENGTH = 64` & `getCursorForAllWorkouts*` Column Projections (`TST-STB-061.3`, `DatabaseContextExceptionAndHygieneHardeningTest.kt`, `WorkoutSummariesDatabaseManagerSanitizationTest.kt`, `WorkoutSamplesDatabaseManagerEscapingTest.kt`)*:
     • Assert via reflection that `sanitizeCorruptedAltitudeWorkouts` no longer exists on `WorkoutSummariesDatabaseManager` and `vacuumIfFragmented` no longer exists on `WorkoutSamplesDatabaseManager`, while `WorkoutSummariesDbHelper.onOpen` remains passive (`REQ-CON-017`).
     • Verify `WorkoutSamplesDatabaseManager.createNewTable` wraps `DROP` + `CREATE` in a SQLite transaction: when `CREATE TABLE` fails on a pre-existing table, the `DROP` rolls back so existing rows survive intact and `WorkoutSamplesColumnCache` is invalidated; verify `MAX_TABLE_NAME_LENGTH == 64` contract remains green.
     • Query real Robolectric `WorkoutSummaries.db` via `getCursorForAllWorkouts()` and `getCursorForAllWorkoutsAsc()`: assert `getCursorForAllWorkouts()` returns all 41 columns required by `WorkoutDataMapper.readCursorSnapshot(cursor)` while omitting `GC_DATA`, `B_SPORT`, `LAPS`, and `EXTREMA_VALUES_CALCULATED`, and assert `getCursorForAllWorkoutsAsc()` returns strictly the 10 columns required by `ClusterWorkoutCandidateDto.fromCursor(cursor)` (omitting `ALTITUDE_STREAM`, `DISTANCE_STREAM`, `GC_DATA`, `DESCRIPTION`, `RECORDING_ERRORS`). Tag `@Tst("TST-STB-061.3")`.

---

### TST-STB-062: **Non-Monolithic Short-Batch Cluster History Migration, Resumability & Startup Short-Circuit Suite (`ATT-11015`)** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-062` (`REQ-STB-062.1`–`REQ-STB-062.3`)
- **Component**: `WorkoutClusterEngine.kt`, `WorkoutClusterHistoryMigrator.kt`, `WorkoutClusterMigrationSeedLoader.kt`, `ClusterWorkoutDataPort.kt`, `TrainingApplication.java`
- **Jira**: `ATT-11015`
- **Test Description**:
  1. *Non-Monolithic Bounded Chunk Commits, Lock/Tx-Free Decode/Scoring & Crash-Safe Recalculation (`TST-STB-062.1`, `WorkoutClusterMigrationBatchingAndResumabilityTest.kt`, `DatabaseResourceLockAndAtomicityTest.kt`, `WorkoutClusterEngineTest.kt`)*:
     • Seed `32` unclustered GPS workouts (`> 2 * MIGRATION_BATCH_SIZE`) in real Robolectric SQLite behind an instrumented `ClusterWorkoutDataPort` recording `runInTransaction` counts and asserting `!Thread.holdsLock(clusterLock)` and `!summariesDb.inTransaction()` during `getWorkoutPolyline`, `getExtremaPosition`, `getClusterExtremaPositionsForWorkouts`, and `onPhase2Progress`.
     • Execute `migrateHistory(context)` and assert `>= 3` bounded short `WorkoutSummaries` transactions commit (never 1 monolithic transaction), all 32 workouts receive valid clusters, concurrent `WorkoutSummaries.db` reads succeed between batches, `ensureStartingLocationAnchor` runs strictly post-commit (`TST-STB-048.2`), and `recalculateHistory(context, failingListener)` preserves pre-existing `RouteClusters` on Phase 1/2 exception (`TST-STB-048.4`). Tag `@Tst("TST-STB-062.1")`.
  2. *Incremental Resumability, Already-Migrated Fast Skip & Orphan Healing (`TST-STB-062.2`, `WorkoutClusterMigrationBatchingAndResumabilityTest.kt`)*:
     • Simulate an interrupted migration by seeding 20 GPS workouts where workouts 1–10 already carry valid `clusterId > 0L` present in `RouteClusters.db` and workouts 11–20 carry `clusterId = -1L`; run `migrateHistory(context)` (`clearExistingClusters = false`) asserting 0 polyline decodes and 0 updates for workouts 1–10 while workouts 11–20 cluster cleanly without duplicating clusters.
     • Seed a 100% migrated DB alongside indoor workouts (missing GPS endpoints) and a short (`50 m`) workout; execute `migrateHistory(context)` and assert `0` write transactions and unchanged clusters.
     • Seed a workout carrying an orphaned `clusterId = 9999L` absent from `RouteClusters.db`; verify `migrateHistory(context)` re-clusters and heals its `clusterId` to a valid row. Tag `@Tst("TST-STB-062.2")`.
  3. *Startup Short-Circuit Guard, Pref Persistence & Null/Exception Safety (`TST-STB-062.3`, `WorkoutClusterMigrationBatchingAndResumabilityTest.kt`, `TrainingApplicationTrackingTest.kt`)*:
     • Assert `WorkoutClusterEngine.hasPendingHistoryMigration(context)` returns `false` on empty DB and already-migrated DB (including indoor/short workouts), and `true` when any unclustered eligible GPS workout or valid route exists.
     • Invoke `TrainingApplication.executeWorkoutClusterMigrationIfPending()` with `migration_workout_clusters_v2 = false` across four cases: (a) already-migrated DB short-circuits and sets pref `true` without calling `migrateHistory`, (b) pending DB runs `migrateHistory` and sets pref `true` on clean completion, (c) exception thrown during `migrateHistory` is caught/logged leaving pref `false` for retry on next launch, and (d) `cSharedPreferences == null` returns safely without NPE. Tag `@Tst("TST-STB-062.3")`.

---

### TST-STB-063: **`repositories/` Residual Stability Hardening Suite (`ATT-11001`)** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-063` (`REQ-STB-063.1`–`REQ-STB-063.4`)
- **Component**: `RoutesRepository.kt`, `FootPodCalibrationSessionCoordinator.kt`, `BANALServiceRepository.kt`, `TrainingLoadThresholdResolver.kt`, `KnownLocationsRepository.kt`, `RepositoriesResidualStabilityHardeningTest.kt`
- **Jira**: `ATT-11001`
- **Test Description**:
  1. *`RoutesRepository` Scope Handler & Uncaught Async Launch Isolation (`TST-STB-063.1`, `RepositoriesResidualStabilityHardeningTest.kt`, `RoutesRepositorySyncTest.kt`)*:
     • Verify `RoutesRepository.repositoryScope` carries a `CoroutineExceptionHandler` without private-field reflection and isolates uncaught coroutine failures without terminating sibling tasks.
     • Trigger `SQLiteException`/runtime exceptions in `refreshRoutes()`, failing `syncRoutesFromStravaAsync(onComplete)` (verifying `onComplete(false)`, `isSyncing == false`, and `Log.e`), and throwing `onComplete` callbacks (verifying `Log.w` and zero uncaught crash), plus verify `CancellationException` propagates cleanly without invoking `onComplete`. Tag `@Tst("TST-STB-063.1")`.
  2. *`FootPodCalibrationSessionCoordinator` Managed Scope & Cancellation (`TST-STB-063.2`, `RepositoriesResidualStabilityHardeningTest.kt`, `FootPodCalibrationSessionCoordinatorTest.kt`)*:
     • Enqueue multiple `syncFactorForDeviceAsync` and `syncActiveFactorsAsync` tasks on a `StandardTestDispatcher` **without** calling `startObserving()`, invoke `stopObservingAndReset()`, advance the scheduler, and assert all queued tasks were cancelled with zero DB/broadcast execution (proving zero per-call orphan scopes).
     • Verify tasks launched without `startObserving()` still complete normally when `stopObservingAndReset()` is not called, and verify `startObserving()` -> `stopObservingAndReset()` -> `startObserving()` lifecycle restart works cleanly. Tag `@Tst("TST-STB-063.2")`.
  3. *`BANALServiceRepository` `bindService(false)` Unbind & Rollback (`TST-STB-063.3`, `RepositoriesResidualStabilityHardeningTest.kt`, `BANALServiceRepositoryResilienceTest.kt`, `BANALServiceRepositoryHotpathTest.kt`)*:
     • Verify `bindToBANALService()` and `acquireForegroundHostBinding()` invoke `appContext.unbindService(conn)` once when `bindService(...)` returns `false`, recover cleanly if `unbindService` throws `IllegalArgumentException`, and roll back state so a subsequent bind retries cleanly.
     • Verify throwing `SecurityException` propagates without calling `unbindService`, and synchronous re-entrant `onServiceConnected` retains binding without calling `unbindService` (all without private-field reflection or `Thread.sleep`). Tag `@Tst("TST-STB-063.3")`.
  4. *`TrainingLoadThresholdResolver` & `KnownLocationsRepository` Narrowed Logged Exception Guards (`TST-STB-063.4`, `RepositoriesResidualStabilityHardeningTest.kt`, `KnownLocationsRepositoryTest.kt`)*:
     • Exercise all 6 catch sites in `TrainingLoadThresholdResolver` (`readSettingsFallbacks`, `resolveEffectiveFtpAndWeight` FTP & weight, `resolveAfterEdit` extrema & DB, `loadHrMetricEntries` `safeQuery`) and the 3 narrowed catch sites + `init` in `KnownLocationsRepository` (`summariesDbManager`, `routesDbManager`, `getInstance` `applicationContext`): assert recoverable `Exception`s degrade safely with `Log.w` called while `CancellationException` and JVM `Error` (`AssertionError`) propagate uncaught. Tag `@Tst("TST-STB-063.4")`.

---

### TST-STB-064: **`database/` Finalization Propagation, Crop Baseline Integrity, Cache-Synced DDL & Query/Sentinel Hardening Suite (`ATT-10976`)** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-064` (`REQ-STB-064.1`–`REQ-STB-064.5`)
- **Component**: `WorkoutSummariesDatabaseManager.java`, `WorkoutSummariesClusterStatsQueries.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSamplesCropHelper.kt`, `WorkoutSamplesHrRrBackfillHelper.kt`, `ErtsRunningDynamicsRecomputer.kt`, `ErtsSummaryPersistenceHelper.kt`, `hrv/HrvPostWorkoutRecomputer.kt`, `RoutesDatabaseManager.kt`, `KnownLocationsDatabaseManager.java`, `TrackingViewsDefaultLayoutSeeder.kt`, `TrackingViewsGridMutationHelper.kt`, `hrv/WorkoutRrDatabaseManager.kt`, `WorkoutClusterCorridorDetector.kt`, `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterSimilarityMath.kt`, `repositories/KnownLocationsGeometryMath.kt`, `WorkoutMmpBenchmarkQueries.kt`, `EquipmentDbHelper.java`, `WorkoutRepository.kt`, `MainActivityWithNavigation.kt`, `WorkoutPauseStore.kt`, `WorkoutPauseRepository.kt`, `DatabaseFinalizationCropAndIntegrityHardeningTest.kt`
- **Jira**: `ATT-10976`
- **Test Description**:
  1. *Workout Finalization Status Propagation & Active-Recording Exclusion (`TST-STB-064.1`, `DatabaseFinalizationCropAndIntegrityHardeningTest.kt`, `WorkoutSummariesDatabaseManagerTest.kt`, `WorkoutSummariesPauseMigrationTest.kt`)*:
     • Verify on real SQLite and failing mocked DB that `setWorkoutFinished(workoutId)` returns `true` on updated row, `false` on missing/`<= 0` ID, throws `IllegalStateException` on closed/null DB, and propagates `SQLiteException` rather than swallowing; verify `WorkoutRepository.markWorkoutFinished` does NOT flip in-memory `finished = true` or emit `WorkoutMutationEvent.Finalized` on failure.
     • Verify `discardOrFinishUnfinishedWorkout(activeId)` updates only stale unfinished rows (`FINISHED IS NULL OR FINISHED = 0`), returns exact updated row count, leaves `activeId` (`FINISHED = 0`) and its open `workout_pauses` row untouched, preserves exact 0-arg `whereClause` when `excludeWorkoutId == null`, and propagates SQLite exceptions. Tag `@Tst("TST-STB-064.1")`.
  2. *Crop `pruneAndShiftSamples` NULL/Missing Baselines, Bind Parameters, Non-GPS `LINE_DISTANCE_m` & Post-Conditions (`TST-STB-064.2`, `DatabaseFinalizationCropAndIntegrityHardeningTest.kt`, `WorkoutSamplesDatabaseManagerTest.kt`)*:
     • Exercise real SQLite sample tables covering: (a) absent `startRowId` throwing `IllegalStateException` with full rollback leaving all rows intact; (b) `NULL` cumulative columns at `startRowId` rebasing cleanly from the first non-null retained value while preserving SQL `NULL` cells and all-`NULL` columns; (c) retained non-GPS rows (`LATITUDE/LONGITUDE IS NULL`) clearing stale pre-crop `LINE_DISTANCE_m` to `NULL` while GPS rows compute Haversine distance; (d) single-`PRAGMA` schema lookup preserved (`TST-DAT-044.2`) and post-conditions rejecting mismatched `MIN(_id)`/`MAX(_id)` or negative rebased cumulatives. Tag `@Tst("TST-STB-064.2")`.
  3. *Cache-Synchronized `WorkoutSamples.db` Dynamic DDL, Failure Gating & Sorted HRV Anchor (`TST-STB-064.3`, `DatabaseFinalizationCropAndIntegrityHardeningTest.kt`, `WorkoutSamplesColumnCacheTest.kt`, `WorkoutSamplesHrBackfillTest.kt`, `ErtsRunningDynamicsRecomputerTest.kt`, `HrvPostWorkoutRecomputerTest.kt`)*:
     • Verify `WorkoutSamplesDatabaseManager.ensureColumnExists` updates `WorkoutSamplesColumnCache` (`getCachedTableColumnsForTesting`) across `WorkoutSamplesHrRrBackfillHelper`, `ErtsRunningDynamicsRecomputer`, `WorkoutSamplesSwimAndStatsHelper`, and `HrvPostWorkoutRecomputer`, and invalidates cache + returns `false` on DDL failure without compiling broken `UPDATE` SQL.
     • Verify `HrvPostWorkoutRecomputer` anchors unparseable sample timestamps to `sortedBeats.first().beatTimestampMs` when raw `beats` are out of chronological order. Tag `@Tst("TST-STB-064.3")`.
  4. *Checked `-1L` Inserts, Null-Safe Sentinels, Polyline Decode & Math Guards (`TST-STB-064.4`, `DatabaseFinalizationCropAndIntegrityHardeningTest.kt`, `RrBeatTimestampReconstructionTest.kt`)*:
     • Verify `RoutesDatabaseManager.saveOrUpdateRoute`/`insertWaypointsInternal`, `TrackingViewsDefaultLayoutSeeder.addDefaultActivity`/`insertDefaultRowData`, `TrackingViewsGridMutationHelper.insertClonedChildren`, and `WorkoutRrDatabaseManager.insertIntervals` abort/roll back on `insert() == -1L` with zero orphan `-1` child rows, and `KnownLocationsDatabaseManager.addNewLocation` returns `null` on `-1L`.
     • Verify `RoutesDatabaseManager.mapCursorToRouteSummary` maps SQL `NULL` `cluster_id` to `-1L`; `ClusterPreviewStationCache.getOrCompute` degrades cleanly on corrupt polylines; `WorkoutClusterDatabaseManager.mapCursorToCluster`/`getClusterNamesForIds` guard SQL `NULL` `COLUMN_NAME`; `WorkoutClusterEngine` & `WorkoutClusterSimilarityMath.computeDistanceRatio` return finite scores for `tol <= 0`; `KnownLocationsGeometryMath.interpolateGeodesic` returns finite `LatLng` for antipodal coordinates `(0, 0) <-> (0, 180)`; and re-run `RrBeatTimestampReconstructionTest` verifying 32-bit `Int` overflow clamp regression (`ATT-10139`). Tag `@Tst("TST-STB-064.4")`.
  5. *Divider-Synced `moveSensorField`, Numeric `MAX(CAST(strftime))`, `INNER JOIN` MMP PRs, `EquipmentDbHelper` & DB-First Photo Deletion (`TST-STB-064.5`, `DatabaseFinalizationCropAndIntegrityHardeningTest.kt`, `TrackingViewsDatabaseManagerTest.kt`, `WorkoutMmpBenchmarkQueriesTest.kt`)*:
     • Verify on real SQLite `TrackingViews.db` that `moveSensorField` rejects `targetRow < 1` / invalid `targetCol` as safe no-op, and shifts consecutive `SECTION_DIVIDERS_TABLE` rows (`UNIQUE(ViewId, RowNr) ON CONFLICT REPLACE`) collision-free across both origin-row collapse and `targetCol == -1` new-row insertion without wiping adjacent dividers.
     • Verify `WorkoutSummariesClusterStatsQueries` returns numeric max epoch (`2025` > `2001` despite `"999..." > "170..."`); `WorkoutMmpBenchmarkQueries.queryHistoricalPowerBenchmarks` excludes orphaned `ExtremumValues` lacking a `WorkoutSummaries` parent in `ALL_TIME` mode; `EquipmentDbHelper` matches `Retired IS NULL` in `getWheelPositionForDevice(long)`, handles `EQUIPMENT_ID > Int.MAX_VALUE` in `getLinkedEquipmentFromDeviceId`, and notifies `EquipmentMutationNotifier` on `setEquipmentRetired` & `unlinkAllStravaEquipment`; and `WorkoutSummariesDatabaseManager.deletePhotosForWorkout` preserves physical photo files when `db.delete` throws and deletes them after DB deletion succeeds. Tag `@Tst("TST-STB-064.5")`.

---

### TST-STB-065: **Locale-Preserving Application-Context Normalization for `SportTypeDbHelper` & `SportTypeDatabaseManager` Suite (`ATT-11043`)** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Requirement(s)**: `REQ-STB-065` (`REQ-STB-065.1`–`REQ-STB-065.2`)
- **Component**: `TrackingSQLiteOpenHelper.kt`, `SportTypeDatabaseManager.java`, `DatabaseContextExceptionAndHygieneHardeningTest.kt`, `SportTypeRealSqliteMigrationTest.kt`
- **Jira**: `ATT-11043`
- **Test Description**:
  1. *`SqliteConnectionConfig.normalizeLocalizedApplicationContext` Leak-Safety, Locale Preservation & Null/JVM Fallback (`TST-STB-065.1`, `DatabaseContextExceptionAndHygieneHardeningTest.kt`)*:
     • Assert `normalizeLocalizedApplicationContext(null) == null`, `normalizeLocalizedApplicationContext(appContext) === appContext`, `normalizeLocalizedApplicationContext(ActivityLikeContextWrapper(appContext)) === appContext` (no wrapper retained), and `normalizeLocalizedApplicationContext(NullAppContextWrapper(appContext)) === nullAppWrapper` (no NPE).
     • Wrap a `Locale.FRENCH` configuration context inside `ActivityLikeContextWrapper` and assert `normalizeLocalizedApplicationContext(frActivityWrapper)` returns a distinct `Context` (`!== frActivityWrapper`, `applicationContext === appContext`) whose `getString(R.string.sport_type_hike)` resolves `"Randonnée"`, while `normalizeApplicationContext(frActivityWrapper)` continues returning `appContext` directly. Tag `@Tst("TST-STB-065.1")`.
  2. *`SportTypeDbHelper` & `SportTypeDatabaseManager` Localized Migration Deduplication & Leak-Safety (`TST-STB-065.2`, `SportTypeRealSqliteMigrationTest.kt`, `DatabaseContextExceptionAndHygieneHardeningTest.kt`, `SportTypeDatabaseUpgradeTest.kt`)*:
     • Verify `SportTypeRealSqliteMigrationTest` (`TST-SET-142.2`, `TST-MAP-082.1`, `TST-SET-144.1`) passes 100%, including French `"RANDONNÉE"` & Polish `"WĘDRÓWKA"` v3$\rightarrow$v4 deduplication without duplicate `Hike` seeding and German/Japanese localized v4$\rightarrow$v5 / v5$\rightarrow$v6 backfills (including a custom-named localized row without English/Strava fallback).
     • Instantiate `SportTypeDbHelper` with both `ActivityLikeContextWrapper(appContext)` and `ActivityLikeContextWrapper(frConfigContext)` and assert retained `mContext` never equals the Activity wrapper (`!== wrapper`) while preserving French `getString(R.string.sport_type_hike) == "Randonnée"`. Tag `@Tst("TST-STB-065.2")`.

---

### TST-PRO-155: **Conditional Kover JVM Instrumentation Gating & Report Preservation Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-155` (`REQ-PRO-155.1`–`REQ-PRO-155.3`)
- **Component**: `app/build.gradle`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `.agents/rules/aspice_governance.md`
- **Jira**: `ATT-10389`
- **Test Description**:
  1. *Build Script Conditional Kover Gating & Floor Preservation Contract (`TST-PRO-155.1`, `ReleaseCiAndLintConfigContractTest.kt`)*:
     • Assert `app/build.gradle` defines `enableKover` checking both `project.findProperty('enableKover')` and `gradle.startParameter.taskNames` (`contains('kover')`), calls `disable()` when `!enableKover`, and retains `includedClasses.add('com.atrainingtracker.*')`, `excludedClasses`, and all 4 `verify` coverage floor rules (`70%`/`50%`, `55%`/`45%`, `70%`/`50%`, `60%`/`50%`). Tag `@Tst("TST-PRO-155.1")`.
  2. *Routine `:app:testDebugUnitTest` Agent Absence & Speedup Verification (`TST-PRO-155.2`, Gradle `--info` + 5-suite `banalservice` benchmark)*:
     • Run `./gradlew :app:testDebugUnitTest --rerun --tests ... --info` without `-PenableKover=true` and assert zero `-javaagent:...kover-jvm-agent...` occurrences in `Gradle Test Executor` launch commands, 100% pass rate, and measurable wall-clock speedup vs. pre-change `119.21s` baseline across the 5-suite `banalservice` benchmark.
  3. *Opt-In `-PenableKover=true` & `koverXmlReportDebug` Verification (`TST-PRO-155.3`, Gradle `--info` + Kover XML check + governance)*:
     • Run `./gradlew :app:testDebugUnitTest -PenableKover=true --rerun --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest" --info` and verify `kover-jvm-agent-0.9.11.jar` is attached; verify `:app:koverXmlReportDebug` (scoped/targeted) generates a valid non-empty `app/build/reports/kover/reportDebug.xml`, and verify `verify_requirement_governance.py` exits `0`.

---

### TST-PRO-156: **Process-Group Signal Cleanup, Repo-Scoped Orphaned Gradle Reaper & Pre-Ceremony-2 Wiring Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-156` (`REQ-PRO-156.1`–`REQ-PRO-156.3`)
- **Component**: `tools/parallel_sprint_lock.py`, `tools/test_flock_serialization.py`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/rules/aspice_governance.md`
- **Jira**: `ATT-10390`
- **Test Description**:
  1. *Process-Group `SIGTERM` Propagation & Handler Restoration (`TST-PRO-156.1`, `tools/test_flock_serialization.py`)*:
     • Launch a subprocess spawning a grandchild via `parallel_sprint_lock.py` (`run_locked` / CLI), send `SIGTERM` to the wrapper, and assert both child and grandchild terminate cleanly (`ProcessLookupError` on `os.kill(pid, 0)`), flock is released, and prior `SIGTERM`/`SIGINT` handlers are restored after `_run_subprocess` returns or raises. Tag `@tst("TST-PRO-156.1")`.
  2. *Repo-Scoped `--cleanup-orphaned-gradle` Scanner, Immunity & Daemon Stop (`TST-PRO-156.2`, `tools/test_flock_serialization.py`)*:
     • Build a deterministic mocked `/proc` tree containing: (a) repo-scoped Gradle wrapper/worker/test-executor processes (`att_wt_verify_warm`, `aTrainingTracker`, `.gemini/antigravity/worktrees/...`), (b) unrelated system `java` and non-Gradle processes, (c) caller `os.getpid()` and ancestor PIDs whose cmdlines also mention the repo. Assert `--cleanup-orphaned-gradle` (and `--dry-run`) terminates strictly the repo-scoped Gradle processes (`SIGTERM` + `SIGKILL` fallback when stubborn), invokes `./gradlew --stop` under `/tmp/att_build_merge.lock`, never signals caller/ancestors/unrelated Java processes, and emits valid JSON summary. Tag `@tst("TST-PRO-156.2")`.
  3. *Pre-Ceremony-2 Ordering & Skill/Governance Contract (`TST-PRO-156.3`, `tools/test_flock_serialization.py`, `tools/verify_skills.py`)*:
     • Assert `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, and `.agents/rules/aspice_governance.md` (`Rule 2.2`) place `parallel_sprint_lock.py --cleanup-orphaned-gradle` and `agent_emulator.py shutdown` strictly after `kill_all` and before Lean Tier-2 Gate (`:app:lintDebug`) while preserving `REQ-PRO-150.1` assertions (`test_host_memory_hygiene.py`), and verify `verify_skills.py` passes. Tag `@tst("TST-PRO-156.3")`.

---

### TST-PRO-157: **Per-Ticket & Commit-SHA Persistent JUnit XML Cache Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-157` (`REQ-PRO-157.1`–`REQ-PRO-157.3`)
- **Component**: `tools/auto_gate.py`, `tools/test_auto_gate.py`
- **Jira**: `ATT-10405`
- **Test Description**:
  1. *Atomic Per-Ticket/SHA Batch Persistence (`TST-PRO-157.1`, `tools/test_auto_gate.py`)*:
     • Run multi-batch `run_android_tests()` where Batch 1 passes and Batch 2 fails, and assert Batch 1's passing `TEST-*.xml` files and `cache_meta.json` (with full `commit_sha`, `short_sha`, `xml_sha256`, `xml_mtime`, `tests`) are atomically persisted under `<junit_cache_dir>/<KEY>/<SHORT_SHA>/` (with zero lingering `.tmp` files and failed Batch 2 suites excluded); verify `ATT_AUTO_GATE_XML_CACHE_DIR` / `--junit-cache-dir` overrides and clean skip on non-git/unkeyed runs. Tag `@tst("TST-PRO-157.1")`.
  2. *Cross-Lane Overwrite Immunity & `ATT-10319` Freshness Enforcement (`TST-PRO-157.2`, `tools/test_auto_gate.py`)*:
     • Simulate Ticket A completing Batch 1 at `<SHA_A>`, Ticket B subsequently deleting/overwriting `app/build/test-results/testDebugUnitTest/` and `auto_gate_junit_stamp.json` (including writing Ticket B's own XMLs for shared suite names), and Ticket A retrying with `--reuse-junit-xmls` (both `run_android_tests` and `--skip-tests --reuse-junit-xmls` via `collect_reused_junit_xmls` / `run_automated_gates`). Assert Ticket A reuses Batch 1 exclusively from `<KEY_A>/<SHORT_SHA_A>/` without re-running Batch 1; verify stale `<OLD_SHA>` commits, newer dirty source edits, corrupted `xml_sha256` / mismatched `cache_meta.json`, and failing cached XMLs are strictly rejected. Tag `@tst("TST-PRO-157.2")`.
  3. *Bounded LRU Cache Pruning (`TST-PRO-157.3`, `tools/test_auto_gate.py`)*:
     • Populate `<junit_cache_dir>` above `junit_cache_max_entries` (`ATT_AUTO_GATE_XML_CACHE_MAX_ENTRIES` / `--junit-cache-max-entries`, plus `< 1` validation), trigger a cache reuse on an older entry to bump its LRU recency, and persist a new batch. Assert only the least-recently-used inactive `<KEY>/<SHORT_SHA>/` entries (and empty `<KEY>/` parents) are pruned to stay `<= max_entries` while the active and recently reused entries remain intact. Tag `@tst("TST-PRO-157.3")`.

---

### TST-PRO-158: **Conditional `-PskipTestSourceLint=true` Lint Gating & Ceremony 2 Non-Android Skip Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-158` (`REQ-PRO-158.1`–`REQ-PRO-158.3`)
- **Component**: `app/build.gradle`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/stage5-verification/SKILL.md`
- **Jira**: `ATT-10403`
- **Test Description**:
  1. *Build Script `-PskipTestSourceLint=true` Gating & Production Lint Invariants (`TST-PRO-158.1`, `ReleaseCiAndLintConfigContractTest.kt`)*:
     • Assert `app/build.gradle` gates `ignoreTestSources` on `project.findProperty('skipTestSourceLint')` (`ignoreTestSources = skipTestSourceLint`) inside `android { lint { ... } }`, does NOT set `checkTestSources = !skipTestSourceLint` or `true` (preserving AGP default `checkTestSources = false` on default/CI/Weekly/Release builds), and preserves `abortOnError = true`, `checkReleaseBuilds = true`, `baseline = file('lint-baseline.xml')`, `htmlReport = true`, `xmlReport = true`, and `0` `Recycle` entries. Tag `@Tst("TST-PRO-158.1")`.
  2. *Gradle `--dry-run` Task Graph & Empirical Production-Only Lint Runtime (`TST-PRO-158.2`, Gradle CLI)*:
     • Compare `./gradlew :app:lintDebug --dry-run` vs. `./gradlew :app:lintDebug -PskipTestSourceLint=true --dry-run`, verifying `:app:lintAnalyzeDebugUnitTest` and `:app:lintAnalyzeDebugAndroidTest` are present by default and omitted ONLY when `-PskipTestSourceLint=true` while `:app:lintAnalyzeDebug` remains scheduled.
     • Measure live wall-clock runtime of `./gradlew :app:lintDebug -PskipTestSourceLint=true --max-workers=2`, confirming `:app:lintAnalyzeDebug` executes production analysis, `:app:lintAnalyzeDebugUnitTest` is skipped, and record the measured wall-clock duration transparently.
  3. *Governance, Skill Parity & Python Contract Suite (`TST-PRO-158.3`, `tools/verify_skills.py`, `tools/test_auto_gate.py`, `tools/test_flock_serialization.py`, `tools/verify_requirement_governance.py`)*:
     • Verify `.agents/rules/aspice_governance.md` (`Rule 7.5` + version bump + Change History), `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, and `.agents/skills/stage5-verification/SKILL.md` specify `-PskipTestSourceLint=true` for Ceremony 2 `:app:lintDebug` when `app/` changed and skip `:app:lintDebug` when `git diff --name-only develop...HEAD` touches zero `app/` files, and pass `verify_skills.py`, `test_auto_gate.py`, `test_flock_serialization.py`, and `verify_requirement_governance.py`.

---

### TST-PRO-159: **Concurrent Wall-Clock NFR Benchmark Fan-Out Deferral, Direct-Edit Override & Audit Metadata Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-159` (`REQ-PRO-159.1`–`REQ-PRO-159.3`)
- **Component**: `tools/auto_gate.py`, `tools/test_auto_gate.py`
- **Jira**: `ATT-10404`
- **Test Description**:
  1. *Transitive/Hub Fan-Out Deferral & Functional-Method Preservation (`TST-PRO-159.1`, `tools/test_auto_gate.py`)*:
     • Verify `select_dependent_tests()` on `BANALService.java` and `UnicycleOdometryEkf.kt` (without modifying `MeasuredNfrBenchmarkTest.kt` or `ExtendedRtsOdometrySmootherTest.kt`, both in synthetic temp repos and against live `REPO_ROOT`) excludes `MeasuredNfrBenchmarkTest` from `android_tests` and records it in `deferred_suites` and `deferred_wall_clock_benchmarks`.
     • Verify `ExtendedRtsOdometrySmootherTest` remains in `android_tests` when `UnicycleOdometryEkf.kt` changes, `ExtendedRtsOdometrySmootherTest#testPerformanceBenchmark_14400Samples_executesUnder100Ms` is recorded in `deferred_wall_clock_benchmarks`, and `run_android_tests()` expands Gradle `--tests` arguments to all non-benchmark `@Test` functional methods (including methods annotated with `@Tst(...)` between `@Test` and `fun`) while omitting `testPerformanceBenchmark_14400Samples_executesUnder100Ms`. Tag `@tst("TST-PRO-159.1")`.
  2. *Direct-Edit Override (`TST-PRO-159.2`, `tools/test_auto_gate.py`)*:
     • Verify that when `MeasuredNfrBenchmarkTest.kt` (or `ExtendedRtsOdometrySmootherTest.kt`) is directly included in `changed_files`, `select_dependent_tests()` includes it in `android_tests` (`tier0_count >= 1`) with zero benchmark deferral for that file, and `run_android_tests()` invokes the full suite directly including `testPerformanceBenchmark_14400Samples_executesUnder100Ms`. Tag `@tst("TST-PRO-159.2")`.
  3. *Transparent `evidence_summary.json` / Gate Report Audit & Tier-2/Weekly Preservation (`TST-PRO-159.3`, `tools/test_auto_gate.py`)*:
     • Run `run_automated_gates()`, `build_evidence_bundle()`, and `render_gate_report_markdown()` with mocked Gradle on hub edits (`BANALService.java` / `UnicycleOdometryEkf.kt`), asserting `evidence_summary.json` and the markdown report record `deferred_suites`, `deferred_wall_clock_benchmarks`, and `deferred_wall_clock_benchmark_count` accurately.
     • Verify `defer_wall_clock_benchmarks=False` / `--include-wall-clock-benchmarks` preserves full benchmark execution and verify `MeasuredNfrBenchmarkTest.kt` & `ExtendedRtsOdometrySmootherTest.kt` remain untouched (no weakened latency thresholds, Tier-2 & Weekly Full Suite intact). Tag `@tst("TST-PRO-159.3")`.

---

### TST-PRO-160: **Stage 6 Second-Vendor Resilience — 3-Min Parallel Sonnet+Opus Probe, 60-Min Circuit Breaker, 0%-Quota Fast-Path & Probe Reuse Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-160` (`REQ-PRO-160.1`–`REQ-PRO-160.5`)
- **Component**: `tools/jira_util.py`, `tools/method_scorecard.py`, `tools/test_jira_story_points.py`, `tools/test_jira_util.py`, `tools/test_method_scorecard.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/stage6-final-review/SKILL.md`, `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`
- **Jira**: `ATT-10105`, `ATT-10502`, `ATT-10563`
- **Test Description**:
  1. *Symmetric `MODEL_PLACEHOLDER_M402` Mapping & Mismatch Blocking (`TST-PRO-160.1`, `tools/test_jira_story_points.py`, `tools/test_method_scorecard.py`)*:
     • Assert `KNOWN_STAGE6_PLAN_MODEL_VENDORS` in `jira_util.py` and `method_scorecard.py` are identical and include `"MODEL_PLACEHOLDER_M402": "anthropic"`.
     • Verify `final_review_verdict()` accepts `vendor=anthropic, model=claude-opus-5-5-high, plan_model=MODEL_PLACEHOLDER_M402` (both explicit and `agentapi`-resolved), rejects `vendor=google` claiming `MODEL_PLACEHOLDER_M402`, and `compute_independent_stage6_metrics()` counts `M402` + `anthropic` as verified independent second-vendor review while rejecting `M402` + `google`. Tag `@tst("TST-PRO-160.1")`.
  2. *Rule 3.3 & Stage 6 Skill Governance Contract (`TST-PRO-160.2`, `tools/test_jira_story_points.py`, `tools/test_jira_util.py`, `tools/verify_skills.py`)*:
     • Verify `.agents/rules/aspice_governance.md` (Version `>= 1.0.51`, `Rule 3.3`) and `.agents/skills/stage6-final-review/SKILL.md` document the `0%`-quota zero-wait fast-path (`0s` wait, zero probe conversations), `3-minute` parallel Sonnet (`M405`) + Opus (`M402`) outage probe, `60-minute` circuit breaker (`--circuit-breaker --probe-ts`), forward-looking-only `anthropic_upstream_outage` (non-retroactive), PO deviation visibility, and `post_hoc_claude_rereview_queue.md`. Tag `@tst("TST-PRO-160.2")`.
  3. *Controlled Fallback-Reason Enum, 0%-Quota Fast-Path & 60-Min Circuit-Breaker Enforcement (`TST-PRO-160.3`, `tools/test_jira_story_points.py`, `tools/test_jira_util.py`)*:
     • Verify `final_review_verdict()` on `tier-a` same-vendor fallbacks rejects arbitrary free-text `--fallback-reason` and missing `--fallback-reason`/`--quota-probe`/`--reviewer-conv-id`/`--plan-model`, accepts `0%`-quota `claude_quota_exhausted` fast-path without `--probe-conv-id` (rejecting `--circuit-breaker` with `claude_quota_exhausted`), auto-stamps `probe_ts` on originating `anthropic_upstream_outage` probes, accepts `<= 60 min` (`<= 3600s` boundary) `--circuit-breaker --probe-ts` citations across tickets and on same-ticket re-reviews, and exits `1` on `--probe-conv-id == --reviewer-conv-id`, `> 60 min` expired probes, invalid/future `--probe-ts`, or un-timestamped probe reuse. Tag `@tst("TST-PRO-160.3")`.
  4. *KW49 Post-Hoc Claude Re-Review Queue & Time-Bounded Scorecard Reuse Detection (`TST-PRO-160.4`, `tools/test_method_scorecard.py`)*:
     • Verify `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md` parses cleanly via `read_post_hoc_rereview_queue()`, contains KW49 `tier-a` same-vendor fallback tickets with `P0` priority items (`ATT-9939`, `ATT-9943`, `ATT-9940`, `ATT-9949`, `ATT-10052`), and verify `compute_independent_stage6_metrics()` / `compute_scorecard()` / `render_scorecard_markdown()` expose `tier_a_fallback_by_reason`, recognize valid `<= 60 min` (`3600s` boundary) circuit-breaker citations in `circuit_breaker_probe_reuse_count` (`0` stale reuse), and flag `> 60 min` (`3601s`), missing-`comment_created`, forged-`probe_ts`, or untagged cross-ticket reuse in `stale_probe_reuse_count`/`reused_probe_ids` (excluding intra-ticket bounce double-counting). Tag `@tst("TST-PRO-160.4")`.
  5. *ADF-Safe `quota_probe` Key-Boundary Parsing & Bare-Hex KW50 Probe Extraction (`TST-PRO-160.5`, `tools/test_method_scorecard.py`, `tools/test_jira_util.py`)*:
     • Verify `parse_stage6_provenance_from_comments()` and `extract_stage6_probe_ids()` preserve `quota_probe=...` containing literal spaces and embedded `=` up to the next canonical provenance `key=` boundary or closing `]`, capture `probe_ts`, `circuit_breaker`, and `comment_created`, match bare 8-hex `*_probe_<hex>` / `step0_<hex>` / `M405_<hex>` / `M402_<hex>` / `<hex>_stalled` / truncated-UUID tokens normalized identically to full UUID prefixes, ignore unrelated 8-hex git SHAs, and detect real KW50 ADF probe reuse across multi-tag tickets (`Q50-02`). Tag `@tst("TST-PRO-160.5")`.

---

### TST-PRO-161: **Feature-Structured Requirement Quality Linter, Diff-Scoped Auto-Gate Wiring, Retirement Lifecycle & Pilot Domain Verification Suite (`ATT-9522`, Finding `C-08`)** [Verified]
- **Target Release**: `V5.1.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-161` (`REQ-PRO-161.1`–`REQ-PRO-161.5`)
- **Component**: `docs/coding_standards.md`, `tools/verify_requirement_governance.py`, `tools/auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_auto_gate.py`, `tools/test_aspice_swe_audit.py`, `docs/requirements/req_tracking_cockpit_part2.md`, `docs/requirements/req_ui_design_system_part1.md`..`part6.md`
- **Jira**: `ATT-9522`, `ATT-10447`
- **Test Description**:
  1. *Requirement-Quality Standard & Q1–Q5 Rule Unit Tests (`TST-PRO-161.1`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `docs/coding_standards.md` §5.14 documents Rules `Q1`–`Q5` and the retirement/supersession protocol.
     • Unit-test `verify_requirement_quality()` against synthetic diffs covering: missing description (`Q1`), invalid status (`Q1`), un-subdivided multi-`SHALL` REQ (`Q2`), sub-REQ bundling `> 1` `SHALL` (`Q2`), compliant single-`SHALL` atomic and numbered sub-REQ specs (`Q2` PASS), implementation-detail and process-constraint leakage in product REQs (`Q3`), unverifiable/placeholder wording (`Q4`), and `[Retired]`/`[Superseded]` validation requiring `- **Retired By**:` / `- **Superseded By**:` while blocking `(Retired...) [Verified]` (`Q5`). Tag `@tst("TST-PRO-161.1")`.
  2. *Diff-Scoping Isolation & `auto_gate.py` Integration (`TST-PRO-161.2`, `tools/test_verify_requirement_governance.py`, `tools/test_auto_gate.py`)*:
     • Verify untouched legacy REQs violating `Q1`–`Q5` in the same or other shards are ignored when not modified in the diff, while newly added or modified REQs in the diff are strictly linted.
     • Verify `run_automated_gates()` in `tools/auto_gate.py` executes `requirement_quality` whenever `docs/requirements/` is modified, records PASS/FAIL cleanly in `checks`, and blocks verdict `PASS` on quality violations. Tag `@tst("TST-PRO-161.2")`.
  3. *`[Retired]` / `[Superseded]` Master-Index Parity & Audit Contract (`TST-PRO-161.3`, `tools/test_verify_requirement_governance.py`, `tools/test_aspice_swe_audit.py`)*:
     • Verify `verify_master_table_parity()`, `recalculate_master_index_tables()`, and `test_aspice_swe_audit.py` accept `[Retired]` and `[Superseded]` REQ headings deterministically without corrupting `Total | Verified | Implemented | Planned / Open` parity or creating dangling `@Req`/`TST-*`/`SYSREQ-*` links. Tag `@tst("TST-PRO-161.3")`.
  4. *Pilot Domain (`req_tracking_cockpit_part2.md`) End-to-End Verification (`TST-PRO-161.4`, `tools/test_verify_requirement_governance.py`, `tools/verify_requirement_governance.py`)*:
     • Verify `docs/requirements/req_tracking_cockpit_part2.md` passes `verify_requirement_quality()` on all `50` restructured REQs with `0` violations, formally marks `REQ-CON-029` `[Retired]` and consolidated bug-fix deltas `[Superseded]` with traceable pointers, stays `<= 4,000` lines, and passes full `verify_requirement_governance.py` with `0` broken `@Req`/`TST-*`/`SYSREQ-*` references. Tag `@tst("TST-PRO-161.4")`.
  5. *Wave 4 Completion & Repo-Wide `Q1`–`Q5` Activation Verification (`TST-PRO-161.5`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `LEGACY_MISSING_DESCRIPTION_REQS` is completely removed from `tools/verify_requirement_governance.py`, `verify_req_descriptions(fail_on_missing=True)` reports `missing_count == 0` and `baseline_count == 0`, `verify_requirement_quality(check_all=True)` / CLI `--check-req-quality --all` / default `--check-req-quality` detect violations across untouched shards in temp repos while passing with `0` violations across all live `docs/requirements/req_*.md` shards (`1,601` REQs across `20` shards). Tag `@tst("TST-PRO-161.5")`.

---

### TST-PRO-162: **Two-Mode Ceremony 2 Gate Cadence, Cumulative Diff Rollover & Merge-Safety SUP.8 Manifest Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-162` (`REQ-PRO-162.1`–`REQ-PRO-162.5`)
- **Component**: `tools/baseline_manager.py`, `tools/jira_util.py`, `tools/generate_test_evidence.py`, `tools/verify_requirement_governance.py`, `tools/test_baseline_manager.py`, `tools/test_jira_util.py`, `tools/test_generate_test_evidence.py`, `tools/test_verify_requirement_governance.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/stage5-verification/SKILL.md`
- **Jira**: `ATT-10424`, `ATT-10562`
- **Test Description**:
  1. *Two-Mode Gate Selection, Cumulative Diff & Skipped-`02_Spät` Rollover (`TST-PRO-162.1`, `tools/test_baseline_manager.py`)*:
     • Test `determine_tier2_gate_mode()`, `check_tier2_mode()`, and `check-tier2-mode` CLI across temp git repos: (a) `01_Früh`/`03_Nacht` within `24h` of a completed Daily Tier-2 baseline selects `merge-safety`, reporting conditional `run_translation_parity` (`values*/strings*.xml`) and `run_python_tests` (`tools/`/`.agents/`) flags; (b) `02_Spät` selects `daily` even when `02_Spät` itself is docs-only if `app/` files changed in earlier `Schichten` since the latest Daily Tier-2 baseline (while skipping Android Daily tasks when cumulative `app/` diff is empty); (c) skipped `02_Spät` (`> 24h` elapsed with `app/` commits since latest Daily baseline) rolls `daily` over onto the next closing `01_Früh`/`03_Nacht` `Schicht`. Tag `@tst("TST-PRO-162.1")`.
  2. *SUP.8 Manifest Generation for Merge-Safety Gate & Fail-Closed Guards (`TST-PRO-162.2`, `tools/test_baseline_manager.py`)*:
     • Test `generate_baseline_manifest()` and `manifest` CLI under Merge-Safety Gate (`01_Früh`/`03_Nacht` without `sprint_<name>.json`/.md): verify `manifest.md` records `Tier-2 Mode: Merge-Safety Gate`, `Cumulative Diff Base`, `Latest Daily Tier-2 Baseline`, and verified per-ticket SHA-256 bundles (`docs/engineering/test_evidence/tickets/<KEY>/`), while continuing to refuse manifest emission on failed governance or when neither sprint evidence nor Merge-Safety Gate evidence exists. Verify Daily Tier-2 manifests record `Tier-2 Mode: Daily Tier-2 Gate` (or rollover reason) and sprint test evidence. Tag `@tst("TST-PRO-162.2")`.
  3. *Verifier `--check-test-evidence` Merge-Safety Gate Recognition & Rejection (`TST-PRO-162.3`, `tools/test_verify_requirement_governance.py`)*:
     • Test `verify_test_evidence(target_id=...)` against a `Merge-Safety Gate` `docs/releases/<baseline>/manifest.md` referencing passing per-ticket SHA-256 bundles and/or a passing Daily Tier-2 baseline: verify `PASS` without synthetic sprint XMLs, failure when a referenced ticket bundle has failing tests or invalid manifest, and failure when a target has neither sprint evidence nor a Merge-Safety Gate manifest. Tag `@tst("TST-PRO-162.3")`.
  4. *Governance Rules, Skill Parity & Full Tooling Contract Verification (`TST-PRO-162.4`, `tools/test_baseline_manager.py`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`)*:
     • Verify `.agents/rules/aspice_governance.md` (`Rule 2.2`, `Rule 7.5`), `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, and `.agents/skills/stage5-verification/SKILL.md` codify Two-Mode Ceremony 2 Gate Cadence, cumulative diff on `02_Spät`/skipped-`02_Spät` rollover, and pre-existing `file-process-escape` vs. blocking `02_Spät` failure policies while preserving all existing contract tests (`test_flock_serialization.py`, `test_auto_gate.py`, `test_doc_and_system_contracts.py`, `verify_skills.py`, `verify_requirement_governance.py`). Tag `@tst("TST-PRO-162.4")`.
  5. *`export-test-evidence` & `generate_test_evidence.py` Merge-Safety Fast-Exit Guard (`TST-PRO-162.5`, `tools/test_jira_util.py`, `tools/test_generate_test_evidence.py`, `tools/test_baseline_manager.py`)*:
     • Verify `jira_util.export_test_evidence()` / `export-test-evidence` CLI and `generate_test_evidence.py` CLI invoke `baseline_manager.check_tier2_mode(...)` for `--sprint <SPRINT>` without `--force`, fast-exiting cleanly (`exit 0`, zero files written, stdout instructing `baseline_manager.py --tier2-mode auto`) under `merge-safety` while preserving full evidence export for `daily` (`02_Spät`), `--release`, `--target weekly_*`, and explicit `--force` overrides. Tag `@tst("TST-PRO-162.5")`.

---

### TST-PRO-163: **SPL.2 Management Release Approval, Candidate-SHA Cut-Off & Residual-Risk Waiver Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-163` (`REQ-PRO-163.1`–`REQ-PRO-163.4`)
- **Component**: `tools/baseline_manager.py`, `tools/test_baseline_manager.py`, `.agents/skills/release-manager/SKILL.md`, `docs/management/release_plan.md`, `docs/management/cm_plan.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`
- **Jira**: `ATT-10381`
- **Test Description**:
  1. *Candidate-SHA Preparation Preview & Hard/Waivable Gate Inspection (`TST-PRO-163.1`, `tools/test_baseline_manager.py`)*:
     • Test `prepare_release_approval()` and `prepare-release-approval` CLI in an isolated temp git repo where `develop` `HEAD` holds a newer unaccepted `Final Review (Human)` commit while closed candidate tag `<TARGET_REF>` holds exclusively `Erledigt` commits: verify `<TARGET_REF>` passes `check-release-acceptance` with exact `accepted_sp` from `customfield_10016`, candidate-SHA governance evaluates inside a clean detached worktree at `target_sha` (cleaned in `finally`), unknown `--target-ref` / unsafe release path segments fail closed (`exit 1`), open unmerged tickets across `447`, `453`, `454`, Active `Schicht` (excluding merged `<TARGET_REF>` keys), and Product Backlog above exact `--cutline-key` (`ATT-5314`; never dumping `V5.1+` backlog when missing) are grouped by severity/priority/tier/queue, overdue weekly timers and open PO review deviations are reported, and Markdown/JSON preview emits zero fabricated approval. Tag `@tst("TST-PRO-163.1")`.
  2. *Fail-Closed Hard-Gate Rejection & Signed Approval Artifact Emission (`TST-PRO-163.2`, `tools/test_baseline_manager.py`)*:
     • Test `record_release_approval()` and `record-release-approval` CLI fail-closed (`exit 1`, zero approval files written) on: (a) any non-`Erledigt` product commit inside `<from_ref>..<target_ref>`, (b) failed candidate-SHA governance parity, (c) missing/unapproved `SYS.5` record when `--require-sys5` is active, (d) failing `verification_summary.md` when `--require-verification-summary` is active, (e) non-human `--approver` (`agent1`/`coordinator`/`claude`/`gemini`/`pending`), and (f) empty, `< 15`-char, or placeholder (`TBD`/`TODO`/`N/A`) rationale. Verify valid `APPROVED` execution atomically co-locates `docs/releases/<dossier_tag>/management_release_approval.md` and `.json` (via `normalize_release_tag`) containing candidate SHA, included `Erledigt` count/SP, Deferred Known Issues snapshot table, waived timers/deviations, approver, UTC/local timestamps, and rationale (including `@FILE` rationale loading). Tag `@tst("TST-PRO-163.2")`.
  3. *`447` Non-Disruption, Strict `--advance-cutline` Ranking & Two-Phase Jira Truthfulness (`TST-PRO-163.3`, `tools/test_baseline_manager.py`)*:
     • Verify `record_release_approval()` never invokes sprint mutation APIs on `447`/`453`/`454` or `Erledigt` parent transitions; verify `--advance-cutline` fails closed pre-write if `<MARKER_KEY>` is missing or in `447`/`453`/`454`; verify strict `PUT /rest/agile/1.0/issue/rank` + deduplicated commenting (`1` comment when `--release-ticket == --advance-cutline`, `2` when distinct); verify `Exception`/`SystemExit` during ranking or commenting exits `1` and leaves truthful two-phase `management_release_approval.{md,json}` (`cutline_advanced: false` when rank fails); verify `REJECTED` never advances cut-line. Tag `@tst("TST-PRO-163.3")`.
  4. *Release Governance Docs, `Rule 8.10` & Contract Test Preservation (`TST-PRO-163.4`, `tools/test_baseline_manager.py`, `tools/test_doc_and_system_contracts.py`, `tools/test_jira_accounts.py`, `ReleaseCiAndLintConfigContractTest`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`)*:
     • Verify `.agents/skills/release-manager/SKILL.md`, `docs/management/release_plan.md`, `docs/management/cm_plan.md`, `docs/releases/README.md`, and `docs/releases/TEMPLATE.md` document candidate-SHA branching, non-waivable vs. waivable gates, `prepare-release-approval`/`record-release-approval`, and `management_release_approval.md` while keeping `0` new `tools/*.py` files and passing `tools/test_doc_and_system_contracts.py`, `tools/test_jira_accounts.py`, `ReleaseCiAndLintConfigContractTest`, `tools/verify_skills.py`, and `tools/verify_requirement_governance.py`. Tag `@tst("TST-PRO-163.4")`.

---

### TST-PRO-164: **`--weekly` Governance Noise Elimination — Commit-Attributed Sign-Off, Post-Codification `Q1`–`Q5` Scoping, Archaeology Skip & Summary Table Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-164` (`REQ-PRO-164.1`–`REQ-PRO-164.4`)
- **Component**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-10513`
- **Test Description**:
  1. *Commit-Attributed PO Sign-Off Followed by Autonomous Edits (`TST-PRO-164.1`, `tools/test_verify_requirement_governance.py`)*:
     • Verify in an isolated temporary Git repo that a PO baseline commit carrying `Human-Approved:` / `Interactive-PO:` setting `Last-Approved-Baseline` / `Status: Approved` followed by autonomous doc edits updating `Working-Tip-State` passes `verify_work_product_headers()` and `--weekly` cleanly. Tag `@tst("TST-PRO-164.1")`.
  2. *Autonomous Tampering Rejection Preservation (`TST-PRO-164.2`, `tools/test_verify_requirement_governance.py`)*:
     • Verify that any autonomous commit (even when preceded or followed by other commits) or dirty edit that adds/modifies `Status: Approved`, `Last-Approved-Baseline`, `Approver`, or `APPROVED` `po_sessions.jsonl` rows without a valid `Human-Approved:` / `Interactive-PO:` trailer is STILL caught and rejected (`exit 1`). Tag `@tst("TST-PRO-164.2")`.
  3. *`--weekly` Post-Codification & Metadata-Only `Q1`–`Q5` Scoping (`TST-PRO-164.3`, `tools/test_verify_requirement_governance.py`)*:
     • Verify that `--weekly` exempts pre-codification (`<= 2026-12-10` / `ATT-9522`) and metadata-only `REQ-*` line edits (`System Requirement(s)`, `Status`, `Jira`, `Tests`, `Last-Approved-Baseline`) on legacy requirements while still enforcing `Q1`–`Q5` strictly on post-codification substantive requirement additions/edits — and verify non-weekly per-ticket `verify_requirement_quality()` remains strictly enforced on all touched `REQ-*` blocks. Tag `@tst("TST-PRO-164.3")`.
  4. *`--weekly` Archaeology Skip & Grouped Error-Class Summary Table (`TST-PRO-164.4`, `tools/test_verify_requirement_governance.py`)*:
     • Verify that `--weekly` skips the single-deliverable `--text-file` archaeology error on multi-commit requirement modifications when no deliverable text is supplied, prints a grouped `Error Class -> Count` summary table at the end of `stdout`, and passes cleanly in a multi-commit temporary repo while still validating archaeology when `weekly=False` or `--text-file` is provided. Tag `@tst("TST-PRO-164.4")`.

---

### TST-PRO-165: **Git-Backed PO Session Authenticity, Trailer/Ancestry Verification, Append-Only `po_sessions.jsonl` & Signed-Commit Verification Suite (`ATT-10506`, Finding `Q50-07`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-165` (`REQ-PRO-165.1`–`REQ-PRO-165.4`)
- **Component**: `tools/verify_requirement_governance.py`, `tools/po_weekly_session.py`, `tools/method_scorecard.py`, `tools/test_verify_requirement_governance.py`, `tools/test_po_weekly_session.py`, `tools/test_method_scorecard.py`
- **Jira**: `ATT-10506`
- **Test Description**:
  1. *Synthetic SHA, Ancestry, Mandatory-`baseline=` Trailer, Replay & Agent-Contamination Rejection (`TST-PRO-165.1`, `tools/test_verify_requirement_governance.py`)*:
     • Verify in isolated temporary Git repos and against the live repo that `_is_authentic_po_session_record()` and `verify_po_sessions_ledger()` reject: (a) synthetic/nonexistent `baseline_sha` (`deadbeefdeadbeef`) even with default `repo_root=None`, (b) missing-`baseline=` trailer hijacking (e.g., `Human-Approved: Rainer Blind (PO) 2026-12-07` without `baseline=<sha>`), `Interactive-PO:` in `human_approved_trailer`, and multi-line trailers, (c) real `baseline_sha` with no commit carrying the matching `Human-Approved:` trailer or mismatched approver/`baseline=<other_sha>`, (d) trailer commit whose ancestry excludes `baseline_sha`, (e) cross-week replay reusing a backing `session_sha` across distinct weeks outside pinned `KW48`/`KW49` on `9341a99f` or a non-legacy `session_sha` not recording that `iso_week`, (f) hidden forged historical `APPROVED` rows and malformed JSON lines (while skipping git checks on `NOT_PERFORMED` rows), (g) autonomous-agent-contaminated commits (`Agent-Role:`, `Agent-Model:`, `AI-Role:`, `Jira-Actor:` without human-verified `Interactive-PO:`), (h) legacy KW47/KW48 approver mismatch, and (i) non-finite/non-positive `minutes`, while PASSing valid git-backed commits and live KW47/KW48/KW49 records. Tag `@tst("TST-PRO-165.1")`.
  2. *Append-Only `po_sessions.jsonl` Persistence, Deletion & Diff-Guard Enforcement (`TST-PRO-165.2`, `tools/test_po_weekly_session.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `save_po_session_record()` / `record_po_session()` preserve prior `NOT_PERFORMED` lines byte-for-byte verbatim (including bare relative filenames), append superseding `APPROVED` rows with `supersedes_recorded_at`/`supersedes_status`, reject unbacked `baseline_sha` on `performed=True`, keep `ensure_weekly_session_truthfulness()` idempotent on existing `NOT_PERFORMED`, and verify `verify_work_product_headers()` catches `po_sessions.jsonl` deletion, post-cutoff in-place overwrites/deletions/reorderings (even when `not governed` and when combined with forged `APPROVED` rows in the same step), while accepting appended superseding rows with valid `Human-Approved:` commit trailers. Tag `@tst("TST-PRO-165.2")`.
  3. *Latest-Row-Per-Week Reader Parity (`TST-PRO-165.3`, `tools/test_po_weekly_session.py`, `tools/test_method_scorecard.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify that when `po_sessions.jsonl` contains multiple appended rows for the same `iso_week` (`NOT_PERFORMED` -> `APPROVED`, or `APPROVED` `30.0` min -> superseding `APPROVED` `35.0` min), `load_authentic_po_sessions()`, `get_last_approved_baseline_sha()`, `collect_open_po_session_deviations()`, `ensure_weekly_session_truthfulness()`, and `method_scorecard.read_po_minutes()` resolve the latest row per week cleanly without false open deviations or double-counted minutes (`35.0`, not `65.0`). Tag `@tst("TST-PRO-165.3")`.
  4. *Opt-In Signed-Commit Enforcement & `--check-reviews` Unsigned Advisory (`TST-PRO-165.4`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `_is_authentic_po_session_record(..., require_signed=True)`, `verify_independent_reviews(..., require_signed=True)`, `verify_work_product_headers(..., require_signed=True)`, and CLI `--require-signed-po-commits` (forwarded into `verify_governance()`, `--check-reviews`, and `--check-doc-headers`) fail closed on unsigned (`%G? == N`) or bad-signature commits and pass when git signature check returns `G`/`U` (mocked git output in offline unit tests), while default `require_signed=False` passes valid git-backed commits and emits a transparent unsigned-commit advisory in `--check-reviews`. Tag `@tst("TST-PRO-165.4")`.

---

### TST-PRO-166: **Post-Hoc Claude Re-Review Queue Backfill, Governance/Scorecard Cross-Check & Atomic `final-review-verdict` Enqueueing Suite (`ATT-10501`, `Q50-01`/`Q50-03`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-166` (`REQ-PRO-166.1`–`REQ-PRO-166.4`)
- **Component**: `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`, `tools/verify_requirement_governance.py`, `tools/method_scorecard.py`, `tools/jira_util.py`, `tools/parallel_sprint_lock.py`, `tools/test_verify_requirement_governance.py`, `tools/test_method_scorecard.py`, `tools/test_jira_story_points.py`, `tools/test_parallel_sprint_lock.py`
- **Jira**: `ATT-10501`
- **Test Description**:
  1. *KW50 32-Ticket Queue Backfill & `Q50-03` Deviation Integrity (`TST-PRO-166.1`, `tools/test_method_scorecard.py`)*:
     • Verify `read_post_hoc_rereview_queue()` and `parse_post_hoc_rereview_queue_rows()` parse all `78` unique rows (`36` KW49 + `32` KW50 backfill + `10` KW50 forward) in `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`, including all `32` newly backfilled KW50 keys (`ATT-9813`..`ATT-10433`) with accurate `P0` (`10` `severity-critical` + `5` KW49 + `4` KW50 forward = `19` total) / `P1` / `P2` counts and `Q50-03` deviation note. Tag `@tst("TST-PRO-166.1")`.
  2. *Offline Governance Queue Completeness Cross-Check (`TST-PRO-166.2`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `verify_post_hoc_rereview_queue_completeness()` (and `verify_governance()`) passes on the live repo and on temp fixtures where every post-`2026-11-29` `tier-a` `Gate 6` `independent=false` ticket exists uniquely in `post_hoc_claude_rereview_queue.md`, while failing deterministically when any `tier-a` `independent=false` ticket is missing or duplicated (and ignoring `tier-b`/`tier-c` `independent=false` `fallback=none` rows and pre-`2026-11-29` historical files). Tag `@tst("TST-PRO-166.2")`.
  3. *Live Jira Scorecard Cross-Check & Markdown Alert (`TST-PRO-166.3`, `tools/test_method_scorecard.py`)*:
     • Verify `compute_independent_stage6_metrics(..., queue_path=...)` and `compute_scorecard()` report `missing_from_rereview_queue_count` and `missing_from_rereview_queue_keys` when any `tier-a` `[STAGE6-PROVENANCE] independent=false` ticket is absent from the queue, and verify `render_scorecard_markdown()` emits the `Stage 6 Re-Review Queue Cross-Check Violation` alert when non-zero. Tag `@tst("TST-PRO-166.3")`.
  4. *Atomic `final-review-verdict` Queue Append/Stage & Merge-Ticket Compatibility (`TST-PRO-166.4`, `tools/test_jira_story_points.py`, `tools/test_parallel_sprint_lock.py`)*:
     • Verify `final_review_verdict()` on `tier-a` same-vendor fallback `PASS` (and 5-bounce `ESCALATED`) atomically appends a `P0`/`P1`/`P2` row to `post_hoc_claude_rereview_queue.md` (idempotent on repeated calls, skipping `tier-a` `independent=true` and `tier-b`/`tier-c`, staging via `git add` in a git repo, and never mutating the live repo queue during mocked unit tests without explicit `queue_path`/`repo_root`), and verify `--merge-ticket` cleanly merges cross-worktree when `post_hoc_claude_rereview_queue.md` is staged. Tag `@tst("TST-PRO-166.4")`.

---

### TST-PRO-167: **Diff-Added/Modified `*Test*.kt` Coverage Enforcement in `auto_gate.py` & `verify_ticket_evidence_bundle()` Suite (`ATT-10504`, `Q50-05`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-167` (`REQ-PRO-167.1`–`REQ-PRO-167.3`)
- **Component**: `tools/auto_gate.py`, `tools/verify_requirement_governance.py`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-10504`
- **Test Description**:
  1. *Runnable Diff Test-Class Extraction & Exclusion Suite (`TST-PRO-167.1`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `extract_runnable_test_classes_from_jvm_file()` and `discover_required_diff_test_classes()` extract single-class, multi-class, and nested `$` inner test suites with `@Test` under `app/src/test/`, while excluding `app/src/androidTest/`, `abstract`/`private` classes, non-`@Test` helper classes, and explicitly deferred wall-clock `MeasuredNfrBenchmarkTest`. Tag `@tst("TST-PRO-167.1")`.
  2. *`auto_gate.py` `junit_summary.json` Completeness & Multi-XML Suite (`TST-PRO-167.2`, `tools/test_auto_gate.py`)*:
     • Verify positive pass when diff-added/modified `*Test*.kt` suites execute (`>= 1` executed test), deterministic failure in `run_automated_gates()` and `build_evidence_bundle()` when a diff-added `*Test*.kt` suite is omitted or all-skipped (`0` executed), clean pass when only `androidTest/` or abstract/helper classes changed, and multi-class/`@Nested` sibling XML collection without overwrite. Tag `@tst("TST-PRO-167.2")`.
  3. *`verify_ticket_evidence_bundle()` Diff-Test Verification Suite (`TST-PRO-167.3`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `verify_ticket_evidence_bundle()` and `verify_post_cutoff_ticket_evidence_bundles()` pass when every diff-added/modified runnable `*Test*.kt` class is present in `junit_summary.json` with `>= 1` executed test, fail deterministically when missing or `0`-executed (including multi-class and nested-class cases), exclude `androidTest/` and abstract/helper files, isolate per-ticket diffs across multi-ticket sprint branches, and grandfather historical pre-`ATT-10504` bundles by default. Tag `@tst("TST-PRO-167.3")`.

---

### TST-PRO-168: **Dual-Flavor (`play` & `opensource`) Build, Release Staging & Daily Schicht Tooling Suite (`ATT-10385`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-168` (`REQ-PRO-168.1`–`REQ-PRO-168.4`)
- **Component**: `tools/baseline_manager.py`, `tools/auto_gate.py`, `tools/test_baseline_manager.py`, `tools/test_auto_gate.py`, `.agents/skills/release-manager/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/rules/aspice_governance.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-10385`
- **Test Description**:
  1. *Flavor-Qualified `archive-apk` & `stage-beta-bundle` Defaults (`TST-PRO-168.1`, `tools/test_baseline_manager.py`)*:
     • Verify `archive_schicht_apk()` resolves `app/build/outputs/apk/play/debug/app-play-debug.apk` by default (while falling back cleanly to `app/build/outputs/apk/debug/app-debug.apk` when only the mirrored path exists and failing closed on explicit missing paths).
     • Verify `stage_beta_bundle()` invokes `:app:bundlePlayRelease` and stages `app/build/outputs/bundle/playRelease/app-play-release.aab` + `app/build/outputs/mapping/playRelease/mapping.txt` (with fallback to mirrored legacy paths), updating `ReleaseCiAndLintConfigContractTest` accordingly. Tag `@tst("TST-PRO-168.1")`.
  2. *Dual-Artifact Formal Release Staging & Fail-Closed Guards (`TST-PRO-168.2`, `tools/test_baseline_manager.py`)*:
     • Test `stage_release_artifacts()` and `stage-release-artifacts` CLI with mocked Gradle/apksigner/aapt2 runners: verify it builds `:app:bundlePlayRelease` and `:app:assembleOpensourceRelease`, verifies `ATRAININ.(RSA|SF)` on `app-play-release.aab` + `mapping.txt`, verifies `apksigner`, `applicationId == com.atrainingtracker.opensource`, and `IS_OPEN_SOURCE_BUILD == true` on `app-opensource-release.apk`, stages `app-play-release.aab`, `mapping.txt`, `aTrainingTracker-v<VERSION>-opensource.apk`, `.sha256`, and `release_artifacts.json`, and records dual artifacts in `generate_baseline_manifest()`.
     • Verify fail-closed errors on unsigned AAB, failing `apksigner`, wrong `applicationId`, or `IS_OPEN_SOURCE_BUILD != true`. Tag `@tst("TST-PRO-168.2")`.
  3. *`auto_gate.py` Flavor Source, Lint Report & JUnit XML Resolution (`TST-PRO-168.3`, `tools/test_auto_gate.py`)*:
     • Verify `has_android_prod_or_test_changes()`, `discover_modified_kotlin_files()`, `discover_modified_lint_files()`, `run_lint_check()`, and `_find_reusable_junit_xmls()` detect `app/src/play/` & `app/src/opensource/` sources, resolve `lint-results-playDebug.xml` (and fallback `lint-results-debug.xml`), and reuse fresh JUnit XMLs from `testPlayDebugUnitTest/` as well as `testDebugUnitTest/`. Tag `@tst("TST-PRO-168.3")`.
  4. *Skill, Governance & Contract Parity (`TST-PRO-168.4`, `tools/test_baseline_manager.py`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`)*:
     • Verify `.agents/skills/release-manager/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, and `.agents/rules/aspice_governance.md` codify dual `playRelease` AAB + `opensourceRelease` APK formal releases and `playDebug` daily/beta defaults while passing `verify_skills.py`, `verify_requirement_governance.py`, `test_doc_and_system_contracts.py`, `test_flock_serialization.py`, and `test_auto_gate.py`. Tag `@tst("TST-PRO-168.4")`.

---

### TST-PRO-169: **`KotlinCompileDaemon` Heap/G1GC Sizing & Thrashing/Orphan Guard Suite (`ATT-10578`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-169` (`REQ-PRO-169.1`–`REQ-PRO-169.4`)
- **Component**: `gradle.properties`, `gradlew`, `tools/parallel_sprint_lock.py`, `tools/test_parallel_sprint_lock.py`, `tools/test_jira_accounts.py`, `.agents/rules/aspice_governance.md`
- **Jira**: `ATT-10578`
- **Test Description**:
  1. *`gradle.properties`, `gradlew` & `Rule 8.6` Config Parity (`TST-PRO-169.1`, `tools/test_parallel_sprint_lock.py`, `tools/test_jira_accounts.py`)*:
     • Verify `gradle.properties` configures `kotlin.daemon.jvmargs=-Xmx6144m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError` and consistent `-Dkotlin.daemon.jvm.options` inside `org.gradle.jvmargs`, `Rule 8.6` documents `-Xmx6144m` + G1GC, and `gradlew` warns when user `gradle.properties` overrides below `6144m`. Tag `@tst("TST-PRO-169.1")`.
  2. *Orphaned `KotlinCompileDaemon` Detection, Reaping & Unrelated JVM Immunity (`TST-PRO-169.2`, `tools/test_parallel_sprint_lock.py`)*:
     • Build a mocked `/proc` tree containing a healthy `KotlinCompileDaemon` (parented by a live `GradleDaemon`), an orphaned `KotlinCompileDaemon` (`PPID == 1` or reparented to non-Gradle PID), caller/ancestor PIDs, and unrelated host JVMs: verify only the orphaned `KotlinCompileDaemon` is reaped (`SIGTERM` + `SIGKILL` fallback) while healthy and unrelated JVMs remain untouched. Tag `@tst("TST-PRO-169.2")`.
  3. *`jstat -gcutil` Full-GC Thrash Detection, Watchdog & Fail-Open Handling (`TST-PRO-169.3`, `tools/test_parallel_sprint_lock.py`)*:
     • Verify `jstat` parsing (both dot and German comma decimals, ParallelGC and G1GC `-` fields), thrash classification (`O >= 98.0%` across consecutive samples with rising `FGC` and `FGCT` vs. transient single-GC recovery), watchdog termination of a thrashing daemon during a locked Gradle command, and clean fail-open when `jstat` is missing or fails. Tag `@tst("TST-PRO-169.3")`.
  4. *Full Lock, Tooling & Build-Contract Regression Verification (`TST-PRO-169.4`, `tools/test_parallel_sprint_lock.py`, `tools/test_flock_serialization.py`, `tools/test_jira_accounts.py`, `ManifestAndBuildConfigContractTest.kt`)*:
     • Verify `test_parallel_sprint_lock.py`, `test_flock_serialization.py`, `test_jira_accounts.py`, `ManifestAndBuildConfigContractTest`, `verify_requirement_governance.py`, and `./gradlew --version` / help smoke check pass cleanly without touching live host daemons. Tag `@tst("TST-PRO-169.4")`.

---

### TST-PRO-170: **V5.0.0 SYS.5 Evidence Reconciliation & `Erledigt` `human-execution` Systemtest Drift Guard Suite (`ATT-10792`, Findings `Q51-05`/`Q51-06`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-170` (`REQ-PRO-170.1`–`REQ-PRO-170.3`)
- **Component**: `docs/releases/V5.0.0/sys_verification_record.md`, `docs/releases/V5.0.0/verification_summary.md`, `tools/verify_requirement_governance.py`, `tools/jira_util.py`, `tools/baseline_manager.py`, `tools/test_verify_requirement_governance.py`, `tools/test_jira_util.py`, `tools/test_baseline_manager.py`, `tools/test_generate_release_verification_summary.py`
- **Jira**: `ATT-10792`
- **Test Description**:
  1. *V5.0.0 SYS.5 Dossier Parity & Zero-Fabrication Verification (`TST-PRO-170.1`, `tools/generate_release_verification_summary.py`, `tools/test_generate_release_verification_summary.py`)*:
     • Verify `collect_sys5_summary()` against `docs/releases/V5.0.0/sys_verification_record.md` reports `SYS-VRF-002`, `003`, `004`, `005`, `006`, `007` as `PASS` and `SYS-VRF-001`, `008` as `OPEN` (`overall_verdict == 'OPEN'`, `has_po_attestation == False`), and verify regenerated `docs/releases/V5.0.0/verification_summary.md` matches 1:1 with `2` open `SYS.5 test case non-pass` deviations (`SYS-VRF-001`, `SYS-VRF-008`) plus `Q51-06` protocol deviation notes. Tag `@tst("TST-PRO-170.1")`.
  2. *Offline-Safe `verify_sys_verification_record_sync()` Positive, Negative & Offline Verification (`TST-PRO-170.2`, `tools/test_verify_requirement_governance.py`)*:
     • Verify in isolated temp repositories with injectable `issue_fetcher` that `verify_sys_verification_record_sync()` (and `verify_governance()`) fails (`False`) when an `OPEN` `SYS-VRF-*` row references an `Erledigt` `human-execution` ticket, passes (`True`) when the row is `PASS` or when the `OPEN` ticket is `Zu erledigen` (or when an unrelated `Erledigt` ticket for another `SYS-VRF-*` is cited as cross-reference), and skips cleanly (`True` with `INFO`) when `offline=True` or no Jira credentials exist in `repo_root`. Tag `@tst("TST-PRO-170.2")`.
  3. *`check-release-acceptance` Integration & CLI `--offline` Verification (`TST-PRO-170.3`, `tools/test_jira_util.py`, `tools/test_baseline_manager.py`)*:
     • Verify `jira_util.check_release_acceptance()` and `baseline_manager.py check-release-acceptance` block (`rc=1`, `passed=False`) when `sys_verification_record.md` leaves an `Erledigt` `human-execution` systemtest ticket `OPEN`, pass (`rc=0`, `passed=True`) once reconciled to `PASS`, and honor `--offline` skipping for the Jira sync check without network failures. Tag `@tst("TST-PRO-170.3")`.

---

### TST-PRO-171: **`--weekly` First-Parent Sign-Off Lineage, Post-Baseline TST Timing Tolerance, `Rule 1.5` PO Commit Helper & `FAIL` Manifest Disposition Suite (`ATT-10795`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-171` (`REQ-PRO-171.1`–`REQ-PRO-171.4`)
- **Component**: `tools/verify_requirement_governance.py`, `tools/baseline_manager.py`, `tools/po_weekly_session.py`, `.gitmessage-interactive-po`, `.agents/rules/aspice_governance.md`, `docs/engineering/reviews/po_deviation_ATT-9882.md`, `tools/test_verify_requirement_governance.py`, `tools/test_baseline_manager.py`, `tools/test_po_weekly_session.py`
- **Jira**: `ATT-10795`
- **Test Description**:
  1. *First-Parent Sign-Off Lineage Regression (`TST-PRO-171.1`, `tools/test_verify_requirement_governance.py`)*:
     • Simulate in a temp git repo: (a) a pre-week `KW49` baseline on `develop`, (b) a parallel sprint branch carrying the stale `KW49` header, (c) a signed PO baseline commit on `develop` (`Human-Approved:` + `Interactive-PO:`) updating `Last-Approved-Baseline` to `KW50`, and (d) `--no-ff` merge of the sprint branch into `develop` retaining `KW50`; verify `verify_work_product_headers()` and `--weekly` pass (`exit 0`) with zero oscillation false positives, while unauthorized `Approved`/`Last-Approved-Baseline` tampering on a branch or merge still fails. Tag `@tst("TST-PRO-171.1")`.
  2. *`--weekly` Post-Baseline `[Verified]` TST Tolerance (`TST-PRO-171.2`, `tools/test_verify_requirement_governance.py`)*:
     • Simulate in a temp git repo an archived weekly baseline JSON followed by a new post-baseline `[Verified]` TST whose test file was modified/added after `baseline_commit` alongside unrelated live JUnit XMLs: verify `verify_verified_test_evidence(..., weekly=True)` passes (`pending baseline rerun`) mirroring default mode, while still failing if the TST's own linked class ran in live XMLs without passing or if unlinked/pre-baseline. Tag `@tst("TST-PRO-171.2")`.
  3. *`Rule 1.3` Deviation Record & `Rule 1.5` PO Commit Template / Helper (`TST-PRO-171.3`, `tools/test_po_weekly_session.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `.gitmessage-interactive-po` exists with `Interactive-PO:` and `Agent-Model:` placeholders, verify `po_weekly_session.py po-commit` formats/commits valid `Interactive-PO:` + `Agent-Model:` (+ optional `Verification:`) trailers passing `verify_commit_hygiene(require_trailers=True)` and rejects synthetic/missing PO identities, and verify `Rule 1.3` SHA-pinned exemption applies exclusively to documented deviation commits without weakening arbitrary trailerless commits. Tag `@tst("TST-PRO-171.3")`.
  4. *`FAIL` Manifest Disposition Validation & Emission (`TST-PRO-171.4`, `tools/test_baseline_manager.py`)*:
     • Verify `generate_baseline_manifest()` and `baseline_manager.py manifest --governance-disposition` accept canonical `accepted-deviation:<KEY>` / `fixed-by:<sha>`, reject invalid/placeholder dispositions fail-closed (`exit 1`), record `Governance Disposition` in `manifest.md` whenever `Governance Status` is `FAIL`, and verify KW51 `FAIL` manifests carry valid recorded dispositions. Tag `@tst("TST-PRO-171.4")`.

---

### TST-PRO-172: **Platform State-Machine Testing Standards, Queue `P0` Re-Prioritization & `method_scorecard.py` Escaped-Regression Counter Suite (`ATT-10788`, Finding `Q51-01`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-172` (`REQ-PRO-172.1`–`REQ-PRO-172.3`)
- **Component**: `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md`, `docs/coding_standards.md`, `.agents/skills/stage6-final-review/SKILL.md`, `tools/method_scorecard.py`, `tools/test_method_scorecard.py`
- **Jira**: `ATT-10788`
- **Test Description**:
  1. *Queue `P0` Re-Prioritization Verification (`TST-PRO-172.1`, `tools/test_method_scorecard.py`)*:
     • Verify `read_post_hoc_rereview_queue()` and `jira_util.get_next_post_hoc_rereview_items()` against live `docs/engineering/qa_audits/post_hoc_claude_rereview_queue.md` classify `ATT-10218` and all `PENDING` rows with linked `Follow-up` / `po-review-followup` `Bug`s (`ATT-10167`, `ATT-10478`, `ATT-10483`, `ATT-10551`, `ATT-10606`, `ATT-10705`) as `P0` ahead of `P1`/`P2` rows with zero duplicate ticket keys. Tag `@tst("TST-PRO-172.1")`.
  2. *Coding Standards & Stage 6 State-Machine Checklist Verification (`TST-PRO-172.2`, `tools/test_method_scorecard.py`, `tools/verify_skills.py`)*:
     • Verify `docs/coding_standards.md` (`Status: Reviewed`, bumped `Version`) and `.agents/skills/stage6-final-review/SKILL.md` explicitly require real platform state-machine tests or explicit on-device smoke verification for `AudioTrack`, `BluetoothGatt`, and `Sensor`/`SensorManager` validators, and verify `tools/verify_skills.py` exits `0`. Tag `@tst("TST-PRO-172.2")`.
  3. *`method_scorecard.py` Escaped-Regression Counter Suite (`TST-PRO-172.3`, `tools/test_method_scorecard.py`)*:
     • Verify `collect_escaped_regressions()`, `collect_jira_metrics()`, `compute_scorecard()`, and `render_scorecard_markdown()` detect `ATT-10647`-style `'Regression from ATT-xxxx'` markers (in Jira summary, ADF description, and local `docs/engineering/analysis/*_analysis.md`) plus linked `po-review-followup` / `Follow-up` `Bug` tickets, deduplicate multi-signal matches and overlapping `process-escape` keys, report `escaped_regressions_count`, `escaped_regression_bug_keys`, `escaped_regression_source_keys`, and `total_process_escapes_count` in JSONL & Markdown, and preserve existing 4-query `paged_jql_search` mocks. Tag `@tst("TST-PRO-172.3")`.

---

### TST-PRO-173: **GitHub Releases CI Native `play` Flavor Artifact Globs & Fail-Fast Verification Suite (`ATT-10840`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-173` (`REQ-PRO-173.1`)
- **Component**: `.github/workflows/android-release.yml`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-10840`
- **Test Description**:
  1. *GitHub Releases CI Native `play` Flavor Globs & Fail-Fast Check (`TST-PRO-173.1`, `ReleaseCiAndLintConfigContractTest.kt`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `.github/workflows/android-release.yml` executes a fail-fast `Verify play release APK and AAB` step (`exit 1` if missing) for `app/build/outputs/apk/play/release/*.apk` and `app/build/outputs/bundle/playRelease/*.aab`, uses those exact flavor-qualified globs alongside `app/build/outputs/apk/opensource/release/*.apk` and `*.apk.sha256` in `actions/upload-artifact@v4` and `softprops/action-gh-release@v2`, and omits stale `app/build/outputs/apk/release/*.apk` and `app/build/outputs/bundle/release/*.aab` globs. Tag `@Tst("TST-PRO-173.1")` and `@tst("TST-PRO-173.1")`.

---

### TST-PRO-176: **1-of-3 Process-Lane Cap, CL1/CL2 Audit Pragmatism Filter & Advisory Efficiency Health Signals Suite (`ATT-10666`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-176` (`REQ-PRO-176.1`–`REQ-PRO-176.4`)
- **Component**: `tools/jira_util.py`, `tools/method_scorecard.py`, `tools/sprint_metrics.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `tools/test_jira_util.py`, `tools/test_method_scorecard.py`, `tools/test_sprint_metrics.py`
- **Jira**: `ATT-10666`
- **Test Description**:
  1. *1-of-3 Process-Lane Capacity Cap Verification (`TST-PRO-176.1`, `tools/test_jira_util.py`)*:
     • Verify `pack_sprint_from_po_queue(..., max_lanes=3)` and `select_greedy_bin_pack_tickets()` pack at most 1 process ticket (across `ATT-232`, `ATT-10406`, `ATT-9494`, `ATT-6142`..`ATT-6145`, `ATT-8138`, `ATT-10843`) and at least 2 Android product tickets when `447` leads with 3 process tickets followed by product tickets, including when 1 process lane is already active in-sprint (`get_active_sprint_lane_occupancy()`) and while preserving `pack-barrier`, upstream-blocker, and disjoint-Epic invariants. Tag `@tst("TST-PRO-176.1")`.
  2. *Product-Empty Fallback Verification (`TST-PRO-176.2`, `tools/test_jira_util.py`)*:
     • Verify `pack_sprint_from_po_queue(..., max_lanes=3)` and `select_greedy_bin_pack_tickets()` fall back to filling open lanes with eligible disjoint-Epic process tickets when zero eligible product tickets remain in `447` (or ahead of `pack-barrier`) and log the fallback explicitly to `stdout`. Tag `@tst("TST-PRO-176.2")`.
  3. *CL1/CL2 Pragmatism Filter & Advisory Health Signals Verification (`TST-PRO-176.3`, `tools/test_jira_util.py`, `tools/test_method_scorecard.py`, `tools/test_sprint_metrics.py`, `tools/verify_skills.py`)*:
     • Verify `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `ensure_weekly_aspice_audit_ticket()`, and `build_weekly_qa_sample_description()` enforce the CL1/CL2 pragmatism filter (auto-filing Jira tickets only for real defects or hard CL1/CL2 blockers; routing CL3–CL5 nits to 1-line `Wochen Review & Retro` observations until 3-Strikes), and verify `method_scorecard.py` & `sprint_metrics.py` emit non-blocking advisory warnings for `CommitProd% < 65%` and `Tier-A Gate 3` revision rate `>= 35%` (and omit warnings when healthy). Tag `@tst("TST-PRO-176.3")`.

---

### TST-PRO-175: **Behavioral Unit Test Assertions, `@Tst` Annotation Ratchet & Test Suite Hygiene Verification Suite (`ATT-10287`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-175` (`REQ-PRO-175.1`–`REQ-PRO-175.4`)
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/StaticTestHygieneContractTest.kt`, `app/tst-annotation-baseline.txt`, `DarkMapStyleTest.kt`, `ProcessStabilityComposeUiTest.kt`, `MorningHrvCheckViewModelTest.kt`, `WorkoutSummaryMapMemoizationTest.kt`, `UiTrackingSafetyContractTest.kt`, `ANTBikeRadarDeviceTest.kt`, `DeviceManagerTeardownTest.kt`, `AftermathDesignGuidelineComplianceUiTest.kt`, `SupporterCardsScreenshotTest.kt`, `QuotaDialogsUiTest.kt`, `WorkoutPauseMapUiTest.kt`, `EditDeviceFusedSourcesUiTest.kt`, `RadarLightQuickSwitchSheetTest.kt`, `TimeFormatterTest.kt`
- **Jira**: `ATT-10287`
- **Test Description**:
  1. *Behavioral Assertions in G-08 Unit & Compose Tests (`TST-PRO-175.1`)*:
     • Verify `DarkMapStyleTest.testParseStyleJsonInvalidReturnsNull` asserts `assertNull(result)` and handles invalid JSON deterministically; verify `ProcessStabilityComposeUiTest` checks populated `MapContentScopeImpl.tracks` and `MorningHrvCheckViewModelTest` verifies `assertFalse(workoutDbFile.exists())` / zero workouts without `assertTrue(..., true)`; verify `WorkoutSummaryMapMemoizationTest`, `UiTrackingSafetyContractTest`, `ANTBikeRadarDeviceTest`, `DeviceManagerTeardownTest`, and the 6 screenshot-capture suites assert semantic UI/device/teardown outcomes. Tag `@Tst("TST-PRO-175.1")` where applicable alongside domain `@Tst` tags.
  2. *Zero New Tautological Assertions Contract (`TST-PRO-175.2`, `StaticTestHygieneContractTest.kt`)*:
     • Verify `StaticTestHygieneContractTest` finds 0 tautological `assertTrue(..., true)` / `assertFalse(..., false)` calls across `app/src/test/` and deterministically rejects synthetic `assertTrue("msg", true)` and `assertFalse(false)` snippets. Tag `@Tst("TST-PRO-175.2")`.
  3. *Downward-Ratcheting `@Tst` Annotation Baseline (`TST-PRO-175.3`, `StaticTestHygieneContractTest.kt`, `app/tst-annotation-baseline.txt`)*:
     • Verify `StaticTestHygieneContractTest` enforces `AuditBaselineRatchet.assertOneDirectionalSetBaseline` against `app/tst-annotation-baseline.txt`, passes with an `INFO` ratchet hint when untagged files shrink below baseline, and fails deterministically when an unallowlisted `@Test` file lacks `@Tst(...)` or exceeds the ratcheted ceiling. Tag `@Tst("TST-PRO-175.3")`.
  4. *Test Suite Maintainability Alignment (`TST-PRO-175.4`, `TimeFormatterTest.kt`, Robolectric SDK alignment)*:
     • Verify `TimeFormatterTest.kt` passes all formatting and signed-delta cases with `TimeFormatterTest.java` deleted, all 12 `@Config(sdk = [33])` outliers align to `sdk=34` (`robolectric.properties`) while `SensorSourceDialogContractTest` retains `@Config(sdk = [31])`, top safe empty `catch` blocks are remediated, and the `>= 1,200` LoC split plan is documented in `docs/engineering/tickets/ATT-10287.md`. Tag `@Tst("TST-PRO-175.4")`.

---

### TST-PRO-174: **Höchstmaß IEC 62304 MedTech Engineering Profile, Crosswalk & Opt-In Skill Hooks Verification Suite (`ATT-10844`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-174` (`REQ-PRO-174.1`, `REQ-PRO-174.2`, `REQ-PRO-174.3`, `REQ-PRO-174.4`)
- **Component**: `docs/engineering/medtech/iec62304_profile.md`, `tools/verify_requirement_governance.py`, `.agents/skills/stage1-analysis/SKILL.md`, `.agents/skills/stage2-req-test-spec/SKILL.md`, `.agents/skills/stage3-impl-plan/SKILL.md`, `.agents/skills/stage6-final-review/SKILL.md`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-10844`
- **Test Description**:
  1. *IEC 62304 Crosswalk Completeness (`TST-PRO-174.1`, `tools/test_verify_requirement_governance.py`)*:
     • Parse `docs/engineering/medtech/iec62304_profile.md` and assert `DOC-PRO-MEDTECH` metadata header, `## Change History`, and explicit mappings for Clauses `4.3`, `5.1`–`5.8`, `6`, `7`, `8`, and `9` tagged exclusively with `COVERED_BY_ASPICE`, `EXTENDED_BY_MEDTECH_PROFILE`, or `OUT_OF_SCOPE_REGULATORY_QMS`. Tag `@tst("TST-PRO-174.1")`.
  2. *Safety Class Mapping & DSP Segregation (`TST-PRO-174.2`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `iec62304_profile.md` maps `Class A`/`B`/`C` to `tier-c`/`tier-b`/`tier-a`, defines required opt-in MedTech artifacts (Hazard, SOUP, Use-Error, Verification Dossier), and specifies pure-JVM DSP decoupling boundaries (`hrv/`, `physiology/`, ECG R-peak/EDR) from Android UI/BLE/Export layers. Tag `@tst("TST-PRO-174.2")`.
  3. *Non-Medical Boundary & Opt-In Skill Hooks (`TST-PRO-174.3`, `tools/test_verify_requirement_governance.py`, `tools/verify_skills.py`)*:
     • Verify `iec62304_profile.md` enforces the non-medical sports & wellness boundary (`🐞` disclaimer, zero CE/EU MDR/FDA/diagnostic claims), verify Stage `1`/`2`/`3`/`6` `SKILL.md` files include opt-in MedTech hooks scoped strictly to `medtech-profile` or physiological ECG/HRV/respiration tickets, and verify `tools/verify_skills.py` passes. Tag `@tst("TST-PRO-174.3")`.
  4. *Canonical `medtech/` Allowlist Registration (`TST-PRO-174.4`, `tools/test_verify_requirement_governance.py`)*:
     • Assert `"medtech"` is in `ALLOWED_ENGINEERING_ENTRIES` and `verify_engineering_directory_structure()` passes on a workspace containing `docs/engineering/medtech/iec62304_profile.md` with zero new `tools/*.py` scripts added. Tag `@tst("TST-PRO-174.4")`.

---

### TST-PRO-177: **Streamlined Per-Schicht Handoff, Host-Local Tier-2 State, Weekly Formal Ceremony & Compacted `risk_register.md` Verification Suite (`ATT-10664`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-177` (`REQ-PRO-177.1`, `REQ-PRO-177.2`, `REQ-PRO-177.3`, `REQ-PRO-177.4`, `REQ-PRO-177.5`)
- **Component**: `tools/baseline_manager.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `docs/management/schichtbetrieb.md`, `docs/management/risk_register.md`, `docs/engineering/risk_register_archive_2026.md`, `tools/test_baseline_manager.py`, `tools/test_jira_util.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-10664`
- **Test Description**:
  1. *Lightweight Per-`Schicht` Handoff CLI (`TST-PRO-177.1`, `tools/test_jira_util.py`)*:
     • Verify `post_schicht_handoff()` / `post-schicht-handoff` formats an append-only `[Schicht-Handoff: <SCHICHT>]` comment strictly `<= 15` non-empty lines (including overflow truncation when >10 tickets delivered), posts directly onto the rolling `Wochen Review & Retro` ticket without creating per-`Schicht` retro tickets or files, checks duplicates via paginated `find_weekly_rollup_comment()`, and preserves existing `ensure-retro`/`close-retro`/`post-weekly-rollup` behavior. Tag `@tst("TST-PRO-177.1")`.
  2. *Host-Local Daily Tier-2 Recency State, Isolation & `weekly_*` Parsing (`TST-PRO-177.2`, `tools/test_baseline_manager.py`)*:
     • Verify `state_file` (`--state-file` / `ATT_TIER2_STATE_FILE`) threading across `record_tier2_pass()`, `find_latest_daily_tier2_baseline()`, `determine_tier2_gate_mode()`, `check_tier2_mode()`, and `generate_baseline_manifest()`; verify `generate_baseline_manifest()` on a temp repo does NOT pollute host `~/.cache/att_schicht_apks/tier2_state.json`; verify `exclude_baseline` filtering on `tier2_state.json`; verify `Merge-Safety Gate` within `24h` and `Daily Tier-2 Gate` rollover past `24h` via `commit_sha`; verify foreign-repo SHA isolation and `_parse_manifest_metadata()` deriving `weekly/` + `is_daily_tier2 = True` for `weekly_*/manifest.md`. Tag `@tst("TST-PRO-177.2")`.
  3. *Weekly `SUP.8` Baseline, `weekly_audit_*` Stratified `>= 5%` QA Audit, `verify_test_evidence()` Normalization & `weekly/*` First-Parent Audit (`TST-PRO-177.3`, `tools/test_baseline_manager.py`, `tools/test_jira_util.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `baseline_manager.py tag weekly/2026-KW52` and `manifest weekly/2026-KW52` emit `Type: weekly` at `docs/releases/weekly_2026-KW52/manifest.md` bridging `weekly_2026_KW52.{json,md}`, and `verify_test_evidence("weekly/2026-KW52")` / `verify_test_evidence("weekly_2026-KW52")` resolves `weekly_2026_KW52.json`; verify `qa_audit(..., weekly="2026-KW52")` reuses `select_stratified_weekly_qa_sample(..., sample_rate=0.05, min_sample=2)`, writes non-colliding `docs/engineering/qa_audits/weekly_audit_2026_KW52.md`, and `verify_qa_audits()` validates `weekly_audit_*.md` (`>= 5%`) while keeping `weekly_qa_*.md` exclusively on Pillar 5 `_validate_weekly_qa_sample()`; verify `_collect_develop_commits_since_prior_baseline()` resolves the chronologically newest tag across both `refs/tags/sprint/*` and `refs/tags/weekly/*`. Tag `@tst("TST-PRO-177.3")`.
  4. *Compacted `risk_register.md` (`<= 30 KB`), Archive Allowlist & Contract Parity (`TST-PRO-177.4`, `tools/test_verify_requirement_governance.py`, `ReleaseCiAndLintConfigContractTest.kt`)*:
     • Verify `docs/management/risk_register.md` is `<= 30 KB`, preserves `DOC-MGT-RISK`, `RISK-001`..`RISK-013`, `2026-46.1`/`2026-11-10`, `2026-46.6`/`SKIPPED`, and `Rule 3.4 / Rule 83`; verify `docs/engineering/risk_register_archive_2026.md` is non-empty, preserves historical rows, is allowlisted in `ALLOWED_ENGINEERING_ENTRIES`, and is protected in `RETRO_PROTECTED_EXACT`. Tag `@tst("TST-PRO-177.4")`.
  5. *Governance Rules, Skills & `schichtbetrieb.md` Synchronization (`TST-PRO-177.5`, `tools/test_baseline_manager.py`, `tools/test_aspice_swe_audit.py`, `tools/verify_skills.py`)*:
     • Verify `.agents/rules/aspice_governance.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, and `docs/management/schichtbetrieb.md` (preserving `Status: Approved`, `Approver: Rainer Blind (PO)`, `Last-Approved-Baseline`, and `Working-Tip-State: Reviewed (delta since d05af810)`) document `post-schicht-handoff`, `record-tier2-pass`, and `weekly/YYYY-KWww` weekly formal cadence while passing `verify_skills.py`, full `tools/test_*.py` discovery (`test_jira_accounts.py`, `test_auto_gate.py`, `test_flock_serialization.py`, `test_host_memory_hygiene.py`, `test_po_weekly_session.py`, `test_aspice_swe_audit.py`, `test_baseline_manager.py`, `test_doc_and_system_contracts.py`), and `ReleaseCiAndLintConfigContractTest` with zero new `tools/*.py` scripts. Tag `@tst("TST-PRO-177.5")`.

---

### TST-PRO-178: **Stage 6 Dual Sonnet+Opus Probe IDs, `probe_ts`/Circuit-Breaker Hygiene & Canonical `--model` Enum Suite (`ATT-10789`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-178` (`REQ-PRO-178.1`, `REQ-PRO-178.2`, `REQ-PRO-178.3`)
- **Component**: `tools/jira_util.py`, `tools/method_scorecard.py`, `tools/test_jira_util.py`, `tools/test_jira_story_points.py`, `tools/test_method_scorecard.py`
- **Jira**: `ATT-10789`
- **Test Description**:
  1. *Dual Sonnet+Opus Probe IDs, `agentapi` `M402`/`0`-Step Validation & 400-Char `quota_probe` Cap (`TST-PRO-178.1`, `tools/test_jira_util.py`, `tools/test_jira_story_points.py`)*:
     • Verify `final_review_verdict()` / CLI `--sonnet-probe-conv-id` & `--opus-probe-conv-id` (plus `--probe-conv-id` Sonnet alias) emit `sonnet_probe_conv_id=` and `opus_probe_conv_id=` in `[STAGE6-PROVENANCE ...]`, reject `anthropic_upstream_outage` verdicts missing either probe ID, identical Sonnet/Opus IDs, or reachable `agentapi`/`transcript.jsonl` Opus metadata with wrong `planModel` (`!= M402`) or `planner_steps > 0`, fail open cleanly when `agentapi` is absent/empty, and preserve `>= 320`-char `quota_probe` UUIDs without truncation (`ATT-10503`). Tag `@tst("TST-PRO-178.1")`.
  2. *Mandatory `probe_ts`, `circuit_breaker` Window Consistency & Canonical `--model` Enum (`TST-PRO-178.2`, `tools/test_jira_util.py`, `tools/test_jira_story_points.py`)*:
     • Verify `final_review_verdict()` rejects omitted `--probe-ts` on `anthropic_upstream_outage`, rejects omitting `--circuit-breaker` when `probe_ts` is `> 5 min` (`> 300s`) old (e.g. `47.8 min`), rejects `> 60 min` (`> 3600s`) stale probes, and enforces canonical `--model` enum (`CANONICAL_STAGE6_MODELS`, accepting `ATT-10767` Option A models while rejecting `gemini-2.5-flash`, `gemini-flash`, and vendor/model mismatches). Tag `@tst("TST-PRO-178.2")`.
  3. *`method_scorecard.py` Dual-Probe Verification & Pre-Cutoff Legacy Distinction (`TST-PRO-178.3`, `tools/test_method_scorecard.py`)*:
     • Verify `compute_independent_stage6_metrics()` and `render_scorecard_markdown()` verify both Sonnet (`M405`, `0` steps) and Opus (`M402`, `0` steps) via `agentapi` metadata resolver, flag wrong-model or `> 0`-step probe failures, and cleanly distinguish historical pre-cutoff single-probe rows without crashing. Tag `@tst("TST-PRO-178.3")`.

---

### TST-PRO-179: **Coordinator Authorship, Full Section Body & `cmd_move` Guard in `post-weekly-rollup` and `close-retro` Suite (`ATT-10791`, Finding `Q51-04`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-179` (`REQ-PRO-179.1`, `REQ-PRO-179.2`, `REQ-PRO-179.3`, `REQ-PRO-179.4`)
- **Component**: `tools/jira_util.py`, `tools/test_retro_rollup.py`, `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, `docs/engineering/retros/Sprint_Review_and_Retro_ATT-10614.md`
- **Jira**: `ATT-10791`
- **Test Description**:
  1. *`post-weekly-rollup` Role Guard & Full 4-Section Extraction (`TST-PRO-179.1`, `tools/test_retro_rollup.py`)*:
     • Verify `post_weekly_retro_rollup()` rejects `agent1`, `agent2`, and `qa` roles (`SystemExit`), extracts full non-empty bodies for Delivery Summary (`ATT-10507`), Proposals, QA Findings, and Risk Review, fails loudly when the retro file or any required section is missing/empty/placeholder-only, supports `--weekly-key` / `--no-scorecard`, and ignores prior `Agent 1` / stub markers so Coordinator backfill succeeds. Tag `@tst("TST-PRO-179.1")`.
  2. *`close-retro` Coordinator Authorship & Section-Body Validation (`TST-PRO-179.2`, `tools/test_retro_rollup.py`)*:
     • Verify `close_retro_ticket()` rejects `[Schicht-Retro-Rollup: ...]` comments authored by `AI Agent 1 (Implementer)` or non-coordinator accounts (even with spoofed body text), rejects `< 300`-char stubs (`ATT-10614` 195-char pattern) and heading-only/missing Proposals, QA Findings, or Risk Review sections, and accepts a valid Coordinator-authored full rollup comment (even when an older `Agent 1` stub precedes it, across paginated comments). Tag `@tst("TST-PRO-179.2")`.
  3. *`cmd_move` `Final Review (Human)` Guard (`TST-PRO-179.3`, `tools/test_retro_rollup.py`)*:
     • Verify `cmd_move()` blocks `agent1` (and `qa`) from moving a ticket directly to `Final Review (Human)` (including aliases `"final review"`, `"human_review"`, `"i.o."`) while allowing `coordinator` and `agent2` (`final-review-verdict PASS`). Tag `@tst("TST-PRO-179.3")`.
  4. *`ATT-10614` Backfill, `tools/jira_util.py` LoC Ceiling & Governance Parity (`TST-PRO-179.4`, `tools/test_retro_rollup.py`, `tools/verify_requirement_governance.py`, `tools/check_static_analysis_baselines.py`)*:
     • Verify `Sprint_Review_and_Retro_ATT-10614.md` passes `extract_retro_highlights_markdown()` with all 4 non-empty sections, `tools/jira_util.py <= 13,540` LoC, `verify_requirement_governance.py --base-ref sprint/2026-12-25_01_Früh` passes, and live `ATT-10536` shows the Coordinator-authored `2026-12-16_02_Spät` rollup. Tag `@tst("TST-PRO-179.4")`.

---

### TST-PRO-180: **ASPICE Governance Gate Hardening — Role Separation, Worktree `.env.jira`/`auto_gate` & Hardware/PO Evidence Integrity Suite (`ATT-10278`, Findings `G-01`/`G-02`/`G-03`, Folded `ATT-10435`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-180` (`REQ-PRO-180.1`, `REQ-PRO-180.2`, `REQ-PRO-180.3`, `REQ-PRO-180.4`)
- **Component**: `tools/jira_util.py`, `tools/auto_gate.py`, `tools/verify_requirement_governance.py`, `tools/baseline_manager.py`, `tools/extract_pixel_field_evidence.py`, `tools/po_weekly_session.py`, `tools/run_sys4_apk_integration.py`, `tools/test_jira_accounts.py`, `tools/test_jira_util.py`, `tools/test_retro_rollup.py`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_baseline_manager.py`, `tools/test_extract_pixel_field_evidence.py`, `tools/test_po_weekly_session.py`, `tools/test_sys4_apk_integration.py`
- **Jira**: `ATT-10278`
- **Test Description**:
  1. *G-01 Role Separation, Fail-Closed Transitions & Credential Isolation (`TST-PRO-180.1`, `tools/test_jira_accounts.py`, `tools/test_jira_util.py`, `tools/test_retro_rollup.py`)*:
     • Verify `gate_verdict()`, `final_review_verdict()`, and their CLI entrypoints reject `agent1`, `coordinator`, and `qa` with non-zero `SystemExit`; verify `transition_issue()` exits `1` on unavailable transitions, uses explicit `force=False` (not `sys.argv`), and blocks `Feature`/`Verbesserung` moving to `Final Review (Human)` without Stage 6 PASS/ESCALATED; verify `submit_stage()` blocks `agent1` `--bypass-authorship`; AST-verify zero role-accepting functions in `tools/jira_util.py` call bare `get_config()` and zero `except BaseException:` handlers remain. Tag `@tst("TST-PRO-180.1")`.
  2. *G-02 Worktree `.env.jira*`, `auto_gate` Bundle Enforcement, Scoped `--skip-tripwires` & Baseline Base (`TST-PRO-180.2`, `tools/test_jira_accounts.py`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_baseline_manager.py`)*:
     • Verify `resolve_jira_env_paths()` and `auto_gate.resolve_jira_risk_tier()` discover primary-repo `.env.jira*` via `--git-common-dir` from a linked worktree (while still skipping cleanly offline when absent); verify `auto_gate` runs `check_tier_against_jira()` on `--write-bundle` and fails closed on `--write-bundle`/`--advance-jira` + `--skip-detekt` with modified `.kt` files; AST-verify `repo_root` propagation across all `verify_governance()` checks and verify `skip_tripwires=True` still runs the 11 non-tripwire gates; verify `baseline_manager._resolve_governance_status` omits `--base-ref HEAD` by default. Tag `@tst("TST-PRO-180.2")`.
  3. *G-03 Hardware, PO Approval & SYS.4 Evidence Integrity (`TST-PRO-180.3`, `tools/test_extract_pixel_field_evidence.py`, `tools/test_po_weekly_session.py`, `tools/test_sys4_apk_integration.py`)*:
     • Verify `extract_pixel_field_evidence.py` exits `1` on 0 ADB sessions, rejects `--mock` without `--dry-run`, omits hardcoded `< 0.2%`/`zero NaN`/`HTTP 201`/`BP2A.250305.002` claims, and closes `sqlite3.Connection` on exception; verify `po_weekly_session.py` rejects `agent1`/`agent2`/`qa`, `JIRA_ACTOR`, generic `"Human PO"`, and unconfirmed CLI `record-session`/`stamp-baseline` without `--confirm-human-po`; verify `run_sys4_apk_integration.py` rejects physical serials and requires `--commit-sha` + `--logcat-file` in `--from-xml` mode. Tag `@tst("TST-PRO-180.3")`.
  4. *Folded `ATT-10435` Weekly ASPICE Audit Template & `jira_util.py` LoC Ceiling (`TST-PRO-180.4`, `tools/test_jira_accounts.py`, `tools/verify_requirement_governance.py`)*:
     • Verify `ensure_weekly_aspice_audit_ticket()` emits `--weekly`, `<YYYY-MM-DD>_dual_vendor_aspice_audit.md`, `REQ-PRO-146` Monday PO cadence note, and `tier="tier-c"`, and assert `wc -l tools/jira_util.py <= 13,540` with `0` new non-test `tools/*.py` scripts and `verify_requirement_governance.py` exit `0`. Tag `@tst("TST-PRO-180.4")`.

---

### TST-PRO-181: **Tooling Concurrency, Flock/Lock Safety, HTTP/Subprocess Timeouts, Atomic JSONL & CEST Timezone Hardening Suite (`ATT-10279`, Findings `G-04`/`G-05`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Requirement(s)**: `REQ-PRO-181` (`REQ-PRO-181.1`, `REQ-PRO-181.2`, `REQ-PRO-181.3`, `REQ-PRO-181.4`)
- **Component**: `tools/parallel_sprint_lock.py`, `tools/agent_emulator.py`, `tools/jira_util.py`, `tools/run_multi_os_emulator_sweep.py`, `tools/baseline_manager.py`, `tools/sprint_metrics.py`, `tools/method_scorecard.py`, `tools/verify_requirement_governance.py`, `tools/auto_gate.py`, `tools/review_tool.py`, `tools/test_flock_serialization.py`, `tools/test_parallel_sprint_lock.py`, `tools/test_agent_emulator.py`, `tools/test_run_multi_os_emulator_sweep.py`, `tools/test_jira_util.py`, `tools/test_jira_datacenter.py`, `tools/test_baseline_manager.py`, `tools/test_sprint_metrics.py`, `tools/test_method_scorecard.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-10279`
- **Test Description**:
  1. *G-04 PID-Bound Lock Re-Entrancy, `0o600` Lock Permissions & Daemon Isolation (`TST-PRO-181.1`, dedicated `TestAtt10279*` classes in `tools/test_flock_serialization.py`, `tools/test_agent_emulator.py`, `tools/test_run_multi_os_emulator_sweep.py`, `tools/test_jira_util.py`)*:
     • Verify `sprint_lock()` and `emulator_session_lock()` compare resolved `os.path.realpath`, scope `ATT_*_LOCK_HELD`/`OWNER_PID`/`PATH` exports strictly to default lock paths, reject bare/stale/unrelated owner-PID env vars while allowing same-PID and active-ancestor live-flock re-entrancy (preserving `./gradlew:212` `ATT_SPRINT_LOCK_HELD=1` for synchronous children), verify shared `agent_emulator.sanitized_daemon_env()` strips `ATT_*_LOCK_*` at BOTH `agent_emulator.py:690` and `run_multi_os_emulator_sweep.py:596`, verify `0o600` mode on all 3 lock files, and verify `agent_emulator.py` skips `flock(LOCK_UN)` when `acquired_at is None`. Tag `@tst("TST-PRO-181.1")`.
  2. *G-04 Merge Smoke Safety, Audited Overrides & Emulator Sweep Lock (`TST-PRO-181.2`, dedicated `TestAtt10279*` classes in `tools/test_parallel_sprint_lock.py`, `tools/test_run_multi_os_emulator_sweep.py`)*:
     • Verify post-squash compile smoke passes `timeout=`, `stdin=DEVNULL`, and `start_new_session=True` with process-group teardown on timeout; verify `--sync-indexes` uses bounded `timeout=` and fails closed on non-zero exit; verify `.env.jira.{agent1,agent2,coordinator,qa}` in `WARM_CONFIG_SYMLINKS`; verify `ATT_SKIP_MERGE_*` fails closed without `ATT_SKIP_MERGE_REASON` and emits an audited stderr warning + `Merge-Bypass:` trailer when provided; verify squash commit message check enforces exact `\b<clean_key>\b`; verify `run_sweep()` acquires `emulator_session_lock` and CLI supports `--no-strict-multi-screen`. Tag `@tst("TST-PRO-181.2")`.
  3. *G-05 HTTP/Subprocess Timeouts, Bearer-Safe Sanitized Attachments & TLS Warning (`TST-PRO-181.3`, dedicated `TestAtt10279*` classes in `tools/test_jira_util.py`, `tools/test_jira_datacenter.py`, `tools/test_baseline_manager.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify bounded `timeout=` on both `jira_util.py` `urlopen()` calls; verify `upload_attachment()` uses `get_headers()` auth (Bearer PAT + Basic), sanitizes CRLF/quote filenames in `Content-Disposition`, and redacts tokens in error logs/exceptions via `sanitize_secrets()`; verify `get_ssl_context()` warns to `stderr` when `JIRA_SSL_VERIFY=false`; verify `baseline_manager.py` `adb install -r` bounded `timeout=` + `TimeoutExpired` handling; AST-verify `0` unbounded `subprocess.{run,check_output,call}` calls across all 8 tools (`140` sites, incl. `76` in `verify_requirement_governance.py` and `>= 120s` in `parallel_sprint_lock.git_cmd`) and `wc -l tools/jira_util.py <= 13,540` with `0` new non-test `tools/*.py` scripts. Tag `@tst("TST-PRO-181.3")`.
  4. *G-05 Atomic JSONL Persistence, Corrupt-Line Safety & DST-Aware CEST / Single-Source Vendor Map (`TST-PRO-181.4`, dedicated `TestAtt10279*` classes in `tools/test_sprint_metrics.py`, `tools/test_method_scorecard.py`)*:
     • Verify `record_sprint_metrics()` and `refresh_human_acceptance_rates()` write via temp-file + `os.fsync` + `os.replace`, leave original file intact on simulated write crash, warn to `stderr`, and preserve malformed raw JSONL lines; verify `method_scorecard.aggregate_process_metrics()` (`:253`) warns to `stderr` and skips corrupt lines without crashing while `verify_requirement_governance.py:2464` `--check-metrics` stays strict; verify `collect_git_metrics()` emits `+01:00` for CET winter weeks and `+02:00` for CEST summer weeks via `ZoneInfo("Europe/Berlin")` and `method_scorecard.KNOWN_STAGE6_PLAN_MODEL_VENDORS is jira_util.KNOWN_STAGE6_PLAN_MODEL_VENDORS` across both import paths. Tag `@tst("TST-PRO-181.4")`.

---

### TST-PRO-182: **Kover-Instrumented & Parallel-Fork Unit Test Isolation, WAL Pragma Resilience & Coordinator Drain Suite (`ATT-10493`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-PRO-182` (`REQ-PRO-182.1`, `REQ-PRO-182.2`, `REQ-PRO-182.3`)
- **Component**: `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/WorkoutPostProcessingCoordinator.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/devices/hrv/RrArtifactFilterPerformanceEquivalenceTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/odometry/ExtendedRtsOdometrySmootherTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/WorkoutPostProcessingCoordinatorTest.kt`
- **Jira**: `ATT-10493`
- **Test Description**:
  1. *Robolectric SQLite WAL Isolation & Retry (`TST-PRO-182.1`, `MeasuredNfrBenchmarkTest.kt`)*:
     • Verify `MeasuredNfrBenchmarkTest` uses `Application::class` isolation, closes tracked open DBs via `OpenDatabaseTracker` in `cleanupAllDatabases()`, retries transient `SQLiteDatabaseLockedException` on `PRAGMA journal_mode=WAL` (`enableWalWithRetry`) with `PRAGMA busy_timeout=5000`, and passes both `TST-NFR-003` and `TST-NFR-010` normally and with `-PenableKover=true`. Tag `@Tst("TST-PRO-182.1")`.
  2. *Instrumentation-Aware Latency Benchmark Calibration (`TST-PRO-182.2`, `RrArtifactFilterPerformanceEquivalenceTest.kt`, `ExtendedRtsOdometrySmootherTest.kt`)*:
     • Verify `RrArtifactFilterPerformanceEquivalenceTest` and `ExtendedRtsOdometrySmootherTest` pass under both normal and `-PenableKover=true` runs using instrumentation detection and multi-sample median latency while retaining strict `< 250 ms` and `< 1000 ms` uninstrumented budgets and all bit-exact equivalence / concurrency / output assertions. Tag `@Tst("TST-PRO-182.2")`.
  3. *Deterministic `supervisorJob` Child Cancellation & Drain (`TST-PRO-182.3`, `WorkoutPostProcessingCoordinatorTest.kt`)*:
     • Verify `WorkoutPostProcessingCoordinator.resetForTesting()` deterministically cancels and drains active/in-flight `supervisorJob` children before returning so subsequent tests observe zero leaked coroutines or stale override invocations, and verify `testFaultIsolation_stageExceptionContinuesPipelineClearsActiveStateAndPostsWarning_tstTrk091_1` passes cleanly normally and with `-PenableKover=true`. Tag `@Tst("TST-PRO-182.3")`.

---

### TST-PRO-183: **Non-Vacuous `androidTest/` Verification, Clean Device Hygiene & `@Tst` Traceability Suite (`ATT-10283`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration, On-Device Manual
- **Requirement(s)**: `REQ-PRO-183` (`REQ-PRO-183.1`, `REQ-PRO-183.2`, `REQ-PRO-183.3`)
- **Component**: `app/src/androidTest/java/com/atrainingtracker/trainingtracker/AndroidTestHarness.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/testing/Tst.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/GoldenWorkoutE2eAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/DeepSubscreensMultiLocaleComposeAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/MultiLocaleUiSweepAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/ActivityLifecycleResilienceAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/AppSmokeAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/ComposeLayoutAuditHelper.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/DialogsMultiLocaleComposeAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/SystemInterfaceIntegrationAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/banalservice/ui/devices/editdevice/EditDevicePolarBackupAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/ui/aftermath/PolarRetrySyncBannerAndroidTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/ui/aftermath/SwimWorkoutAdjustCardAndroidTest.kt`
- **Jira**: `ATT-10283`
- **Test Description**:
  1. *Fail-Closed E2E Live Sample Persistence (`TST-PRO-183.1`, `GoldenWorkoutE2eAndroidTest.kt`)*:
     • Run `GoldenWorkoutE2eAndroidTest` on `emulator-5554` and verify `TrackerService` live 1-Hz sampling creates and populates real workout sample rows before pause and after resume within bounded `waitUntil` polling without any synthetic SQLite table/row fallback. Tag `@Tst("TST-PRO-183.1")`.
  2. *Fail-Closed Multi-Locale Sweep, Tab, Tuning Category & Locale Checks (`TST-PRO-183.2`, `DeepSubscreensMultiLocaleComposeAndroidTest.kt`, `MultiLocaleUiSweepAndroidTest.kt`, `ActivityLifecycleResilienceAndroidTest.kt`)*:
     • Verify `DeepSubscreensMultiLocaleComposeAndroidTest` explicitly fails if the Map & Graphs tab or any of the 4 Advanced Tuning categories is missing; verify `MultiLocaleUiSweepAndroidTest` invokes `ComposeLayoutAuditHelper.assertComposeScreenHealthy(...)` across drawer/Offline Maps destinations and asserts `TrackingMode.PAUSED` after `REQUEST_PAUSE_TRACKING`; verify `ActivityLifecycleResilienceAndroidTest` asserts `configuration.locales[0].language == "de"`. Tag `@Tst("TST-PRO-183.2")`.
  3. *Instrumented Harness Hygiene, Bitmap Lifecycle, Teardown & `@Tst` Traceability (`TST-PRO-183.3`, all `androidTest/` files)*:
     • Verify zero `/sdcard/Pictures/` writes and zero empty `catch` blocks across `androidTest/`, `try/finally` null-checked `Bitmap.recycle()`, bounded `waitUntil`/idling waits replacing fixed sleeps, real Compose semantics & callback checks on `EditDevicePolarBackupAndroidTest`, `PolarRetrySyncBannerAndroidTest`, and `SwimWorkoutAdjustCardAndroidTest`, `WorkoutPostProcessingCoordinator.hasActiveWork()` drain before workout deletion, elevation cache & `auth_credentials_prefs.xml` cleanup in `SystemInterfaceIntegrationAndroidTest`, shared `GrantPermissionRule` helper, and `@Tst(...)` on 100% of `@Test` methods across Play and Opensource debug `androidTest` builds. Tag `@Tst("TST-PRO-183.3")`.

---

### TST-PRO-184: **Untracked `GoldenScreenshotOutput` Migration & Direct-`docs/` PNG Contract Guard Suite (`ATT-10284`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-184` (`REQ-PRO-184.1`, `REQ-PRO-184.2`, `REQ-PRO-184.3`)
- **Component**: `app/src/test/java/com/atrainingtracker/testing/GoldenScreenshotOutput.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/GoldenScreenshotOutputContractTest.kt`, and all 49 migrated Robolectric UI test files under `app/src/test/`
- **Jira**: `ATT-10284`
- **Test Description**:
  1. *Default Untracked Screenshot Routing (`TST-PRO-184.1`, migrated Robolectric UI test suites & `GoldenScreenshotOutputContractTest.kt`)*:
     • Run representative migrated Robolectric screenshot suites (`./gradlew :app:testDebugUnitTest --rerun --tests ...`) without `-DupdateGoldenScreenshots=true` and verify `git status --short docs/` shows zero modified or untracked files while PNGs land under `app/build/outputs/test-screenshots/`. Tag `@Tst("TST-PRO-184.1")`.
  2. *Explicit `-DupdateGoldenScreenshots=true` Opt-In Parity (`TST-PRO-184.2`, `GoldenScreenshotOutputTest.kt`, `GoldenScreenshotOutputContractTest.kt`)*:
     • Verify `GoldenScreenshotOutputTest` and `GoldenScreenshotOutputContractTest` confirm `-DupdateGoldenScreenshots=true` resolves tracked `docs/` paths and zero custom `-Datt.exportScreenshots` bypasses remain. Tag `@Tst("TST-PRO-184.2")`.
  3. *Deterministic Direct-`docs/` PNG Write Rejection (`TST-PRO-184.3`, `GoldenScreenshotOutputContractTest.kt`)*:
     • Execute `GoldenScreenshotOutputContractTest` across the full `app/src/test/` corpus (`testNoDirectDocsPngWritesInUnitTests`) and against synthetic positive/negative fixtures (`testContractDetector_flagsDirectDocsPngWritesAndAllowsGoldenOutput`), verifying deterministic failure on direct `docs/` PNG writes or custom bypass flags and clean pass on `GoldenScreenshotOutput` usage and read-only `docs/` checks. Tag `@Tst("TST-PRO-184.3")`.

---

### TST-PRO-185: **Gate & Governance Control-Plane `tier-a` Auto-Classification Suite (`ATT-10509`, `Q50-11`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-185` (`REQ-PRO-185.1`, `REQ-PRO-185.2`, `REQ-PRO-185.3`)
- **Component**: `tools/auto_gate.py`, `tools/jira_util.py`, `.agents/rules/aspice_governance.md`, `tools/test_auto_gate.py`, `tools/test_jira_util.py`
- **Jira**: `ATT-10509`
- **Test Description**:
  1. *Exact Control-Plane Path Escalation & Non-Control-Plane Preservation (`TST-PRO-185.1`, `tools/test_auto_gate.py`)*:
     • Verify `detect_control_plane_touches()` and `run_automated_gates()` escalate edits to `tools/auto_gate.py`, `tools/po_weekly_session.py`, `tools/verify_requirement_governance.py`, and `.agents/rules/aspice_governance.md` from `tier-c`/`tier-b` to `tier-a`, while keeping non-control-plane edits at their original tier. Tag `@tst("TST-PRO-185.1")`.
  2. *`tools/jira_util.py` Verdict-Hunk Matching Without False Positives (`TST-PRO-185.2`, `tools/test_auto_gate.py`)*:
     • Verify `_diff_touches_jira_verdict_paths()` and `detect_control_plane_touches()` escalate diffs touching `gate_verdict`, `final_review_verdict`, CLI `"gate-verdict"`/`"final-review-verdict"` dispatch, or deletion hunks inside verdict functions, while keeping unrelated `tools/jira_util.py` edits (`set_story_points`) unescalated. Tag `@tst("TST-PRO-185.2")`.
  3. *End-to-End Evidence Bundle, Jira Escalation/Advancement & `qa-audit` Origin-Tier Compatibility (`TST-PRO-185.3`, `tools/test_auto_gate.py`, `tools/test_jira_util.py`)*:
     • Verify `build_evidence_bundle()`, `advance_jira_after_auto_gate()`, `_classify_commit_ticket_tier_offline()`, and `jira_util.qa_audit()` persist `"risk_tier": "tier-a"` + `auto_escalated_to_tier_a=true`, escalate Jira to `tier-a`, advance passing tickets to `'Final Review (Agent)'`, allow re-runs cleanly, and evaluate auto-escalated `tier-c`/`tier-b` origin deliverables cleanly in `qa-audit`. Tag `@tst("TST-PRO-185.3")`.

---

### TST-PRO-186: **Weekly QA Sample Frame (`resolved`, Numeric Issue-Type IDs), Ceremony Exclusion & Full Candidate Pool / Issue-Type Persistence Suite (`ATT-10505`, `Q50-06`; `ATT-11002`, `Q52-01`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-186` (`REQ-PRO-186.1`, `REQ-PRO-186.2`, `REQ-PRO-186.3`)
- **Component**: `tools/jira_util.py`, `tools/_jira/weekly_pillars_tail.py`, `tools/_jira/cli.py`, `tools/test_jira_util.py`
- **Jira**: `ATT-10505`, `ATT-11002`
- **Test Description**:
  1. *Audit-Time / Post-Week-Close Sample Frame & Numeric Issue-Type IDs (`TST-PRO-186.1`, `tools/test_jira_util.py`)*:
     • Verify `_build_weekly_qa_pool_jql()`, `ensure_weekly_qa_sample_ticket()`, and `draw_weekly_qa_sample()` query `issuetype in (10006, 10007, 10008)` aligned with `ISSUE_TYPE_ALIASES` (never bare localized `Verbesserung` in `_build_weekly_qa_pool_jql()` or any non-test sibling JQL under `tools/`), query `status = "Erledigt" AND resolved >= ... AND resolved < ...` plus `status = "Final Review (Human)" AND updated >= ... AND updated < ...` (never `Erledigt` by `updated`), mark creation-time previews provisional, include `--ticket <KEY>` in both `N>0` and `N=0` brief commands, reject invalid `--week` values, `--persist` without `--ticket`, and conflicting `--out-meta`/`--no-meta` flags, and finalize at audit time via `draw-weekly-qa-sample` CLI. Tag `@tst("TST-PRO-186.1")`.
  2. *Ceremony Exclusion & Separate Compliance Tracking (`TST-PRO-186.2`, `tools/test_jira_util.py`)*:
     • Verify `select_stratified_weekly_qa_sample()` excludes `Review & Retro` and `Wochen Review & Retro` ceremony tickets from `population_size`, `tier_counts`, `issue_type_counts`, `unlabeled`, and `selected` while tracking `ceremony_pool` and deterministic `ceremony_sample` separately without altering product stratum RNG draws. Tag `@tst("TST-PRO-186.2")`.
  3. *Full Candidate Pool & Per-Issue-Type Counts Persistence (`TST-PRO-186.3`, `tools/test_jira_util.py`)*:
     • Verify `select_stratified_weekly_qa_sample()`, `build_weekly_qa_sample_description()`, `draw_weekly_qa_sample()`, and `_run_draw_weekly_qa_sample_cli()` persist every candidate key + tier + `issuetype` (`candidate_pool`) and canonical `issue_type_counts` (including `Verbesserung`, `Improvement`, and `id=10008` items, flagging missing expected types when `0` in typed pools) in the Jira brief/update, CLI brief output, and metadata JSON (`weekly_qa_<YYYY>_KW<ww>_pool.json`) without falling back to `selected` when `candidate_pool` is absent/incomplete, and confirm re-running `select_stratified_weekly_qa_sample()` from persisted pool data reproduces identical `selected_keys` and `issue_type_counts` (including `Bug` items with ceremony-like summaries) within `tools/jira_util.py <= 13,540` LoC. Tag `@tst("TST-PRO-186.3")`.

---

### TST-PRO-187: **Static Safety Linters, Skill Verification, Secrets Hygiene & XML Baseline Unit Test Suite (`ATT-10281`, `G-08`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-187` (`REQ-PRO-187.1`, `REQ-PRO-187.2`, `REQ-PRO-187.3`, `REQ-PRO-187.4`, `REQ-PRO-187.5`, `REQ-PRO-187.6`)
- **Component**: `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, `tools/lint_safe_enum.py`, `tools/verify_skills.py`, `tools/check_secrets_hygiene.py`, `tools/check_static_analysis_baselines.py`, `tools/test_lint_cursor_safety.py`, `tools/test_lint_lifecycle_safety.py`, `tools/test_lint_safe_enum.py`, `tools/test_verify_skills.py`, `tools/test_check_secrets_hygiene.py`, `tools/test_check_static_analysis_baselines.py`
- **Jira**: `ATT-10281`
- **Test Description**:
  1. *Cursor Safety Linter Suite (`TST-PRO-187.1`, `tools/test_lint_cursor_safety.py`)*:
     • Verify `lint_cursor_safety.py` catches unshielded Java/Kotlin queries, non-closing chained calls (`.moveToFirst()`), expired suppressions, string-literal `'{'`/`'}'` brace skew, and unrelated closed `try (...)` false negatives while passing `.use`/`?.use`/`.mapRows`, `@CursorProvider`, valid `@SuppressCursorAudit`, and live `HEAD`. Tag `@tst("TST-PRO-187.1")`.
  2. *Lifecycle Safety Linter Suite (`TST-PRO-187.2`, `tools/test_lint_lifecycle_safety.py`)*:
     • Verify `lint_lifecycle_safety.py` catches unguarded `startService`, `startForegroundService`, `ContextCompat.startForegroundService`, and `unregisterReceiver` while ignoring multiline `/* ... */` comments without leading `*`, allowing `safe*` / `try-catch` / `runCatching` guards, and passing live `HEAD`. Tag `@tst("TST-PRO-187.2")`.
  3. *Safe Enum Linter Suite (`TST-PRO-187.3`, `tools/test_lint_safe_enum.py`)*:
     • Verify `lint_safe_enum.py` catches inline and unguarded 2-line external-input `Enum.valueOf(...)` (`cursor`/`c`/`cur`, `intent`, `prefs`/`sp`, `arguments`/`bundle`, `json`/`obj` with `getString`/`optString`) while ignoring comments/strings, allowing `try/catch`/`runCatching`/`EnumUtils`, and passing live `HEAD`. Tag `@tst("TST-PRO-187.3")`.
  4. *Skill Verifier Suite (`TST-PRO-187.4`, `tools/test_verify_skills.py`)*:
     • Verify `verify_skills.py` checks all 13 skills including `stage6-final-review`, detects unregistered skill directories, detects missing `SKILL.md`-referenced templates (`templates/tier_b_ticket_template.md`), and passes live `HEAD`. Tag `@tst("TST-PRO-187.4")`.
  5. *Secrets Hygiene Hardening (`TST-PRO-187.5`, `tools/test_check_secrets_hygiene.py`)*:
     • Verify `check_secrets_hygiene.py` detects `sk-ant-`, `sk-`, and non-prose `Bearer` tokens, rejects embedded benign substrings (`example`/`dummy`/`supersecret123` outside path-scoped allowlist), preserves legitimate placeholders/test-fixture allowlists, and passes live `HEAD`. Tag `@tst("TST-PRO-187.5")`.
  6. *XML DOM Baseline Parsing (`TST-PRO-187.6`, `tools/test_check_static_analysis_baselines.py`)*:
     • Verify `check_static_analysis_baselines.py` ignores commented-out `<ID>`/`<issue>`/`<issue id="Recycle">` XML elements across Detekt, Lint, and PMD counters and passes `--require-pmd --base-ref` on live `HEAD`. Tag `@tst("TST-PRO-187.6")`.

---

### TST-PRO-188: **Governance Tooling Modularization, Drift Reconciliation & Python Test Suite Stabilization Suite (`ATT-10282`, Findings `G-09`/`G-10`/`G-11`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-188` (`REQ-PRO-188.1`, `REQ-PRO-188.2`, `REQ-PRO-188.3`, `REQ-PRO-188.4`, `REQ-PRO-188.5`)
- **Component**: `tools/jira_util.py`, `tools/_jira/`, `tools/verify_requirement_governance.py`, `tools/_governance/`, `tools/check_secrets_hygiene.py`, `tools/review_agent.py`, `tools/jira_created_vs_resolved.py`, `tools/auto_gate.py`, `tools/archive/repair_requirement_shards.py`, `tools/archive/resample_high_density_drawables.py`, `tools/test_jira_util.py`, `tools/test_verify_requirement_governance.py`, `tools/test_flock_serialization.py`, `tools/test_jira_accounts.py`, `tools/test_check_secrets_hygiene.py`, `tools/test_aspice_swe_audit.py`, `tools/test_method_scorecard.py`, `tools/test_auto_gate.py`, `tools/test_jira_created_vs_resolved.py`
- **Jira**: `ATT-10282`
- **Test Description**:
  1. *Modular Facades, Zero Silent `except: pass`, Control-Plane & Stdlib Purity (`TST-PRO-188.1`, `tools/test_jira_util.py`, `tools/test_verify_requirement_governance.py`, `tools/test_auto_gate.py`, `tools/test_host_memory_hygiene.py`)*:
     • Verify AST audit reports `0` silent `except ...: pass` blocks across `tools/jira_util.py`, `tools/_jira/*.py`, `tools/verify_requirement_governance.py`, and `tools/_governance/*.py`, every new submodule is `<= 1,500` LoC, `tools/_governance/*.py` imports strictly stdlib + `_governance`, `TST-PRO-181.3` recursively audits `tools/_jira/*.py` & `tools/_governance/*.py` timeouts, dual-alias `_facade()` + `_facade_file()` + synthetic `__main__` (`test_host_memory_hygiene.py:619`) pass `100%`, `auto_gate` escalates `tools/_jira/{stage_gates,qa_audit,cli,diagnostics}.py` + `tools/_governance/` and traverses 2-hop internal deps, and `test_auto_gate.py:5499,5817` + `TST-PRO-180.2` (`:10304`) pass unmodified. Tag `@tst("TST-PRO-188.1")`.
  2. *`hoechstmass`, `archive` & `review_agent` Reconciliation (`TST-PRO-188.2`, `tools/test_auto_gate.py`, `tools/test_jira_accounts.py`)*:
     • Verify `auto_gate.select_dependent_tests()` discovers all `tools/hoechstmass/tools/test_*.py` (`64/64` PASS) for any `tools/hoechstmass/**` change (including `hoechstmass_config.json`, `locked_build_merge.py`, `docs/`), both `tools/archive/*.py` scripts resolve `shard_living_docs` and `app/src/main/res` cleanly, and `review_agent.py` aligns `GATE_DEFINITIONS["Gate 3"]` & deprecation notice to `Rule 7.1`/`Rule 7.2` while preserving `AUDITOR_ROLE == "agent2"`, `"Gate 1".."Gate 5"`, and CLI exit code `1`. Tag `@tst("TST-PRO-188.2")`.
  3. *Deterministic `flock` Synchronization & Pinned Test Clocks (`TST-PRO-188.3`, `tools/test_flock_serialization.py`, `tools/test_jira_accounts.py`, `tools/test_jira_util.py`)*:
     • Verify `test_fair_blocking_flock_prevents_poll_starvation` uses deterministic readiness synchronization without brittle `< 0.15s` wall-clock thresholds (passing `>= 5` consecutive runs under parallel load), `0` unpinned `datetime.now()` calls remain in `test_jira_accounts.py` (`11` sites) and `test_jira_util.py` (`3` sites), and `test_live_coverage_matrix_full_package_coverage_and_no_overlaps` passes `ATT-10208` 3-tier assertions. Tag `@tst("TST-PRO-188.3")`.
  4. *Python Test Bottleneck & Hot-Path Optimization (`TST-PRO-188.4`, `tools/test_check_secrets_hygiene.py`, `tools/test_aspice_swe_audit.py`, `tools/test_method_scorecard.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify mechanically derived `SECRET_PATTERNS` `_COMBINED_PREFILTER_RE` equivalence (all 11 rules + monkeypatch identity fallback + full live-repo scan), `test_aspice_swe_audit.py` non-backtracking regex & cached-source parity, O(log N) `_line_of` & isolated synthetic fixtures in `test_method_scorecard.py` (retaining `test_live_repo_flake_register_parses_q49_06_and_s02_entries` + live `REPO_ROOT` ratchet-burndown test) and `test_verify_requirement_governance.py` (retaining `test_scenario_64`/`_75`), and measured `< 60s` wall-clock runtime for every individual `tools/test_*.py` module. Tag `@tst("TST-PRO-188.4")`.
  5. *Minor Tooling Polish & Stdlib `unittest` Contract (`TST-PRO-188.5`, `tools/test_jira_created_vs_resolved.py`, `tools/test_auto_gate.py`, `tools/test_jira_util.py`)*:
     • Verify `jira_created_vs_resolved.build_summary()` counts mixed `"In Arbeit"` + `"In Progress"` WIP issues in a single pass, `0` `/home/rainer/` paths exist in `tools/test_auto_gate.py`, and `0` `pytest` commands appear in `tools/` or `.agents/`. Tag `@tst("TST-PRO-188.5")`.

---

### TST-PRO-189: **Unit Test Isolation Hygiene, `StaticTestHygieneContractTest` MockK Guard, Deterministic Sync & Pinned Clocks Suite (`ATT-10286`, `G-06`/`G-07`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-189` (`REQ-PRO-189.1`, `REQ-PRO-189.2`, `REQ-PRO-189.3`, `REQ-PRO-189.4`)
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/StaticTestHygieneContractTest.kt` and remediated `G-06`/`G-07` test suites under `app/src/test/`
- **Jira**: `ATT-10286`
- **Test Description**:
  1. *Static, Locale & Singleton Teardown Verification (`TST-PRO-189.1`)*:
     • Verify `ClimbDeduplicatorTest`, `RouteAutoDetectorTest`, `RouteProximityRankerTest`, `RouteSelectorViewModelTest`, `FirstJubileeCelebrationDialogTest`, `RadarTrafficSummaryFormatterTest`, `StravaUploaderRadarSummaryTest`, `PeriodsProgressAndEmptyStateUiTest`, and `ClimbTitleLocalizationScreenshotTest` restore `unmockkAll()`/`unmockk*()`, original `Locale.getDefault()`, and `TrainingApplication.setUnitForTesting(null)` in `@After` / `try/finally` and pass `:app:testDebugUnitTest --rerun`. Tag `@Tst("TST-PRO-189.1")` where applicable.
  2. *Static MockK Teardown Hygiene Contract Verification (`TST-PRO-189.2`, `StaticTestHygieneContractTest.kt`)*:
     • Execute `StaticTestHygieneContractTest` across the full `app/src/test/` corpus (`testZeroUncleanedMockkGlobalMocksInUnitTests`) and synthetic positive/negative fixtures (uncleaned `mockkStatic`/`mockkObject`/`mockkConstructor` vs. `@After`/`try-finally` `unmockk*` and comment mentions), confirming deterministic failure on uncleaned global MockK mocks and 100% pass across the repo. Tag `@Tst("TST-PRO-189.2")`.
  3. *Dispatcher Isolation & Deterministic Barrier Verification (`TST-PRO-189.3`)*:
     • Execute `TrackingRobustnessTest`, `PolarPmdStreamCoordinatorTest`, `LegacyImportEngineCloudRecoveryTest`, `GarageLeagueDetectorTest`, `WorkoutRepositoryConcurrencyTest`, and all remediated `Thread.sleep` test suites under `:app:testDebugUnitTest --rerun`, verifying `StandardTestDispatcher`/`TestScope`/`CountDownLatch`/`CompletableDeferred`/`waitUntil` deterministic completion with zero blind `Thread.sleep` barriers outside explicitly justified NFR/wall-clock sites. Tag `@Tst("TST-PRO-189.3")`.
  4. *Pinned Wall-Clock Date Anchor Verification (`TST-PRO-189.4`)*:
     • Execute `AthleteProfileViewModelHrvTest`, `MorningHrvAutoSaveAndWellnessDecouplingTest`, `PolarVeritySenseOfflineControllerTest`, `CloudHealthConnectIntegrationTest`, `PeriodCacheResyncTest`, `PolarH10OfflineControllerTest`, `HealthConnectHrvImporterTest`, and `TryWithResourcesCursorAuditTest` (with explicit `referenceDate` on synthetic tests and live `LocalDate.now()` preserved on repo audit), confirming deterministic pass with pinned date anchors. Tag `@Tst("TST-PRO-189.4")`.

---

### TST-PRO-190: **Async-First PO Governance, Explicit `PO_AWAY` Vacation Mode & Milestone-Scoped Baseline Stamping Verification Suite (`ATT-10665`)** [Verified]
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-190` (`REQ-PRO-190.1`, `REQ-PRO-190.2`, `REQ-PRO-190.3`, `REQ-PRO-190.4`)
- **Component**: `tools/test_po_weekly_session.py`, `tools/test_baseline_manager.py`, `tools/test_method_scorecard.py`, `tools/test_sprint_metrics.py`, `tools/test_jira_util.py`, `tools/test_verify_requirement_governance.py`
- **Jira**: `ATT-10665`
- **Test Description**:
  1. *Async-First Weekly PO Oversight Verification (`TST-PRO-190.1`, `tools/test_po_weekly_session.py`, `tools/test_method_scorecard.py`, `tools/test_sprint_metrics.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify that an ISO week with `>= 1` async PO ticket acceptance (`Erledigt` with PO comment) and no standalone weekly PO meeting emits zero `NOT_PERFORMED` deviations across `collect_open_po_session_deviations()`, `method_scorecard.compute_scorecard()` / `render_scorecard_markdown()`, `sprint_metrics.parse_sprint_gate_metrics()` / `format_metrics_markdown()`, and `ensure_weekly_session_truthfulness()`, reports `po_session_status == "ASYNC_ACTIVE"` / active `SUP.10` oversight with zero synthetic `APPROVED` fields, and still raises `NOT_PERFORMED` when `0` async acceptances and no `PLANNED_ABSENCE` exist. Tag `@tst("TST-PRO-190.1")`.
  2. *Explicit `PO_AWAY` Planned Absence Verification (`TST-PRO-190.2`, `tools/test_baseline_manager.py`, `tools/test_po_weekly_session.py`, `tools/test_jira_util.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify `baseline_manager.py po-away set|status|clear` appends valid `PLANNED_ABSENCE` / `PLANNED_ABSENCE_CLEARED` records preserving prior `po_sessions.jsonl` bytes verbatim (`REQ-PRO-165.2`), rejects invalid date ranges or synthetic approval fields in `verify_po_sessions_ledger()`, suppresses `NOT_PERFORMED` deviations and Monday `ensure_weekly_po_session_ticket()` routing (`force=False`) during the active window (while preserving early-return historical coverage and allowing `force=True` override), annotates `post_schicht_handoff` truthfully (`<= 15` lines), and leaves `archive_po_acceptance` (`453`) intact. Tag `@tst("TST-PRO-190.2")`.
  3. *Milestone-Scoped `Last-Approved-Baseline` Stamping & Header Contract Verification (`TST-PRO-190.3`, `tools/test_po_weekly_session.py`, `tools/test_baseline_manager.py`, `tools/test_verify_requirement_governance.py`)*:
     • Verify milestone stamping (`V5.0.0-rc1 @ <sha>` and `<YYYY-KWww> @ <sha>`) via `po_weekly_session.py` and `baseline_manager.py stamp-baseline` updates governed `DOC-*` headers cleanly (`Working-Tip-State: Clean`), passes `verify_work_product_headers()` and `bump_work_product_header_on_edit()`, rejects non-human/unconfirmed/unanchored/tampered milestone stamps fail-closed, and passes the fixed `test_governance_skills_and_schichtbetrieb_streamlined_cadence_contracts` in `tools/test_baseline_manager.py:2937`. Tag `@tst("TST-PRO-190.3")`.
  4. *Governing Docs & Regression Suite Verification (`TST-PRO-190.4`, `tools/test_baseline_manager.py`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`)*:
     • Verify updated `.agents/rules/aspice_governance.md`, `docs/management/schichtbetrieb.md`, and `docs/management/cm_plan.md` document async-first oversight, `PO_AWAY`, and milestone-scoped stamping with valid `REQ-PRO-120` headers, zero new standalone `tools/*.py` scripts, and 100% pass across targeted Python test suites, `verify_skills.py`, and `verify_requirement_governance.py`. Tag `@tst("TST-PRO-190.4")`.

---

### TST-PRO-191: **Condensed Governance Rulebook (`<= 15 KB`), Archive Integrity, 3-Strikes Tooling Cap & `tools/` Testing Policy Verification Suite (`ATT-10410`)** [Verified]
- **Target Release**: `V5.0.1`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-191` (`REQ-PRO-191.1`, `REQ-PRO-191.2`, `REQ-PRO-191.3`, `REQ-PRO-191.4`)
- **Component**: `tools/test_aspice_swe_audit.py`, `tools/test_verify_requirement_governance.py`, `tools/test_agent_emulator.py`, `tools/test_baseline_manager.py`, `tools/test_flock_serialization.py`, `tools/test_host_memory_hygiene.py`, `tools/test_jira_accounts.py`, `tools/test_jira_story_points.py`, `tools/test_jira_util.py`, `tools/test_parallel_sprint_lock.py`, `tools/test_auto_gate.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Jira**: `ATT-10410`
- **Test Description**:
  1. *15 KB Byte Budget & ASPICE CL1/CL2 Core Invariants Verification (`TST-PRO-191.1`, `tools/test_aspice_swe_audit.py`)*:
     • Assert `os.path.getsize(".agents/rules/aspice_governance.md") <= 15360`, valid `REQ-PRO-120` `DOC-GOV-RULES` header (`Version >= 1.0.63`, `Status: Approved`, `Approver: Rainer Blind (PO)`, `Last-Approved-Baseline`, `Working-Tip-State`, `## Change History`), presence of all 9 Core Rules (`Rule 1`–`Rule 9`), ASPICE CL1/CL2 invariants (Code Lock, Tier-A Gate 3, Stage 6 Cold Review + Claude, Human Decision Gate `Erledigt`, 3-`Schicht` cadence, weekly dual-vendor audits), Wave 1.1–1.3 rules, and KW52 hardening rules. Tag `@tst("TST-PRO-191.1")`.
  2. *Zero-Loss Archive Integrity Verification (`TST-PRO-191.2`, `tools/test_aspice_swe_audit.py`)*:
     • Assert `docs/engineering/rule_history_archive.md` preserves Legacy Rules `1–85+` AND contains the archived `v1.0.0`–`v1.0.62` `DOC-GOV-RULES` Change History section (including key milestones `1.0.0`, `1.0.15`, `1.0.44`, `1.0.46`, `1.0.51`, `1.0.57`–`1.0.62`). Tag `@tst("TST-PRO-191.2")`.
  3. *Rule 8.10 3-Strikes, Hard Cap & `tools/` Testing Policy Sync Verification (`TST-PRO-191.3`, `tools/test_aspice_swe_audit.py`)*:
     • Assert `Rule 8.10` in `.agents/rules/aspice_governance.md` and synchronized references in `.agents/skills/brainstormer/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, and `docs/management/tooling_and_doc_inventory.md` explicitly specify the 3-Strikes & Rule-First Policy (`>= 3` recurrences), hard process tooling cap (`<= 10` non-test scripts and `<= 25,000` LoC total post-`ATT-10406`), and `tools/` Testing Policy (prohibiting live-markdown/PO-status/historical-retro assertions). Tag `@tst("TST-PRO-191.3")`.
  4. *Full Python, Kotlin & Governance Contract Regression Verification (`TST-PRO-191.4`, `tools/test_*.py`, `ReleaseCiAndLintConfigContractTest.kt`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`)*:
     • Run all 11 affected Python test suites (with Group B assertions cleanly scoped to authoritative `SKILL.md` / `rule_history_archive.md` files), `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.build.ReleaseCiAndLintConfigContractTest"`, `python3 tools/verify_skills.py`, and `python3 tools/verify_requirement_governance.py`, confirming 100% PASS with zero regressions and `0` new `tools/*.py` scripts. Tag `@tst("TST-PRO-191.4")`.

---

### TST-PRO-192: **Device Testing & Sensor Simulator Relocation (`tools/` -> `device_testing/`), Discovery Parity & Reference Hygiene Verification Suite (`ATT-10407`)** [Verified]
- **Target Release**: `V5.0.1`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-PRO-192` (`REQ-PRO-192.1`, `REQ-PRO-192.2`, `REQ-PRO-192.3`, `REQ-PRO-192.4`)
- **Component**: `device_testing/test_*.py` (11 suites), `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_generate_test_evidence.py`, `tools/test_doc_and_system_contracts.py`, `tools/test_aspice_swe_audit.py`, `tools/test_flock_serialization.py`, `tools/test_host_memory_hygiene.py`, `tools/test_jira_accounts.py`
- **Jira**: `ATT-10407`
- **Test Description**:
  1. *24-File Relocation & `tools/` Isolation Verification (`TST-PRO-192.1`, `tools/test_doc_and_system_contracts.py`)*:
     • Assert zero of the 12 simulator scripts, 11 test suites, or `sample_workout.tcx` remain in `tools/`, and assert all 24 files plus `device_testing/__init__.py` exist in `device_testing/` with `generate_promo_video.py` retaining executable bit. Tag `@tst("TST-PRO-192.1")`.
  2. *Standalone `device_testing/` Unittest Discovery & Import Integrity Verification (`TST-PRO-192.2`, `device_testing/test_*.py`)*:
     • Execute `python3 -m unittest discover -s device_testing -p 'test_*.py'` from repo root without pre-set `PYTHONPATH`, asserting 100% pass rate across all 11 moved simulator test suites (including `agent_emulator.py` `../tools/auto_gate.py` resolution, `replay_workout.py` `device_testing/sample_workout.tcx` default, AST stdlib compliance, and `@tst` imports). Tag `@tst("TST-PRO-192.2")`.
  3. *Governance `@tst`, `auto_gate.py`, `generate_test_evidence.py` & `parallel_sprint_lock.py` Discovery Parity Verification (`TST-PRO-192.3`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_generate_test_evidence.py`)*:
     • Verify `_collect_test_files_for_scanning()` & `_collect_test_file_index()` discover `device_testing/test_*.py` `@tst` decorators, `find_code_traceability_orphans()` scans `device_testing/`, `_is_gated_code_or_test_path()` & `_validate_merge_commit_hygiene()` gate `device_testing/`, `auto_gate.select_dependent_tests(["device_testing/agent_emulator.py"])` selects `device_testing/test_agent_emulator.py` (and `has_python_changes` returns `True`), and `generate_test_evidence.discover_python_test_files()` includes `device_testing/test_*.py`. Tag `@tst("TST-PRO-192.3")`.
  4. *Active Reference Synchronization & `<= 15 KB` Rulebook Regression Verification (`TST-PRO-192.4`, `tools/test_doc_and_system_contracts.py`, `tools/test_aspice_swe_audit.py`, `tools/verify_skills.py`, `tools/verify_requirement_governance.py`)*:
     • Verify zero stale active `tools/<simulator>.py` references remain across `.agents/`, `tools/`, `.github/workflows/`, `docs/management/`, and active `docs/`, verify `os.path.getsize(".agents/rules/aspice_governance.md") <= 15360`, verify `docs/management/tooling_and_doc_inventory.md` reflects the `device_testing/` relocation, and confirm `verify_skills.py`, `verify_requirement_governance.py`, and all affected `tools/test_*.py` suites pass `100%`. Tag `@tst("TST-PRO-192.4")`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.277` | 2026-12-28 | Lane 3 Author (`ATT-10286`, `--as agent1`) | `ATT-10286` | Stage 6 Bounce 1/5 heal on `TST-PRO-189` (`.1`–`.4`, symmetric with `REQ-PRO-189` `v1.0.151`): added regression tests for `'"'`/`/* /* */ */` lexer edges & `@After`/`finally`-scoped kind+target MockK leaks in `StaticTestHygieneContractTest.kt`, hardened `DropboxUploaderTest`/`StravaHelperTest` contention barriers + `LauncherIconManagerTest`/`MapsforgeOfflineTileProviderTest` deadline assertions, and cleaned `TST-PRO-189.1` scope (`Rule 8.7`). |
| `1.0.276` | 2026-12-28 | Lane 3 Author (`ATT-10286`, `--as agent1`) | `ATT-10286` | Promoted `TST-PRO-189` (`TST-PRO-189.1`–`.4`) to `[Verified]` after targeted `:app:testDebugUnitTest --rerun` PASS (`0` failures, `0` skipped), including `StaticTestHygieneContractTest` (`7/7`, `@Tst("TST-PRO-189.2")`) and all `G-06`/`G-07` suites. |
| `1.0.275` | 2026-12-28 | Lane 3 Author (`ATT-10286`, `--as agent1`) | `ATT-10286` | Added `[Planned]` `TST-PRO-189` (`TST-PRO-189.1`–`.4`, `ATT-10173` Findings `G-06`/`G-07`) covering `@After` static/locale/unit teardown verification, `StaticTestHygieneContractTest` MockK cleanup guard, `StandardTestDispatcher`/`CountDownLatch`/`waitUntil` synchronization, and pinned date anchors. |
| `1.0.273` | 2026-12-27 | Lane 2 Author (`ATT-10263`, `--as agent1`) | `ATT-10263` | Stage 6 Bounce 1/5 heal on `TST-STB-059` (`.4`, symmetric with `REQ-STB-059` `v1.0.148`): added observable `LocalConfiguration` recomposition & sport-aware `hrv_test_con_ramp_running` assertions, `StressLocaleComposeTestHelper` (`de`/`pl`, `360.dp`) overflow/uniform-height assertions across `SegmentedButton`s, active pacing buttons, exit-confirmation dialog, and Finished card, plus `HrvRampTestScreenScreenshotTest` (`4/4` EN/DE Light/Dark/AMOLED PNGs inspected via `read_file`) and `0` `Locale.getDefault()` in `ui/hrv/HrvRampTest*.kt` (`72/72` PASS). |
| `1.0.272` | 2026-12-27 | Lane 2 Author (`ATT-10263`, `--as agent1`) | `ATT-10263` | Promoted `TST-STB-059` (`TST-STB-059.1`–`.4`, `@Tst`-linked across `HrvRampTestViewModelTest` & `HrvRampTestScreenComposeTest`, symmetric with `REQ-STB-059` `v1.0.147` & `TST-TRK-072` `v1.0.314`) to `[Verified]` following `64/64` Tier-1 targeted/Compose/contract PASS (`HrvRampTestViewModelTest 23/23`, `HrvRampTestScreenTest 6/6`, `HrvRampTestScreenComposeTest 5/5`, `TranslationParityTest 12/12`, `ArchitectureConformanceContractTest 18/18`), `:app:detekt` (`0`), live `emulator-5554` smoke (`0` crashes + `2` `Rule 8.5` PNGs inspected via `read_file`), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10263/` (`9/9` locales). |
| `1.0.271` | 2026-12-27 | Lane 2 Author (`ATT-10263`, `--as agent1`) | `ATT-10263` | Added `[Planned]` `TST-STB-059` (`TST-STB-059.1`–`.4`) verifying `HrvRampTestViewModel` off-Main tagging (`REQ-NFR-018`), pure CAS transitions, `+0.25 km/h/min` running ramp physics, `tuningJob` cancellation & authentic smoothed-stream gating (`REQ-TRK-072.3`), clean `cancelTest()` stop/buffer/tag reset, synchronized bounded `ArrayDeque`, disconnect telemetry clearing, canonical `MyHelper`/`SpeedFormatter` formatting, and `createComposeRule()` behavioral UI tests for Back confirmation (`REQ-UI-2807`), localized Finished/Done copy (9 locales), `>= 48.dp` buttons, `softWrap = false`, and Light/Dark/AMOLED `@Preview`s. |
| `1.0.270` | 2026-12-27 | Lane 3 Author (`ATT-10275`, `--as agent1`) | `ATT-10275` | Promoted `TST-STB-058` (`TST-STB-058.1`–`.5`, `@Tst`-linked across `SafeLatLngBoundsAndNumericSafetyTest`, `ManualClusterValidationTest`, `TurnPromptAndLiveClimbSafetyTest`, `KnownLocationsUnitConversionTest`, `KnownLocationsFilterUiTest`, `KnownLocationsViewModelTest`, `KnownLocationsScreenTest`, `EditKnownLocationSheetComposeTest`, `KnownLocationZoomMathTest`, `WorkoutClusterTrendMathTest`, `RouteProximityRankerTest`) to `[Verified]` after Stage 6 Bounce 1–2 healing (snapshot-safe `LaunchedEffect`, legacy Null-Island edit + VM map-pick E2E tests, `LiveClimbSheet` KDoc fix, `TurnPromptBanner` non-deprecated alpha fallback), `:app:detekt` `0` issues, live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNGs), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10275/`. |
| `1.0.269` | 2026-12-27 | Lane 3 Author (`ATT-10275`, `--as agent1`) | `ATT-10275` | Gate 3 (`ATT-10974`) Rev 1 hardening of `[Planned]` `TST-STB-058`: removed `PathPreviewMap.kt`/`MapScreenWithTrack.kt` from scope (`ATT-10950` cross-lane isolation), added create-mode `selectedLatLng`/offline-map-empty-targets, linearizable `UiInputs`, bounds box-to-points fallback, and `safeCoerceIn`/TrendMath overflow assertions. |
| `1.0.268` | 2026-12-27 | Lane 3 Author (`ATT-10275`, `--as agent1`) | `ATT-10275` | Added `[Planned]` `TST-STB-058` (`TST-STB-058.1`–`.5`) verifying KnownLocations imperial altitude bounds, non-finite formatting, Clear-All `minStarts = null`, Null-Island-free interactive creation, Frame-0 loading state, single-projection reactive ViewModel with off-Main merge discovery, keyed 9-locale `EditKnownLocationDialog`, shared validated `LatLngBounds` across 6 map builders, non-finite math guards (ZoomMath, TrendMath, LiveClimb, ProximityRanker, ManualCluster, ClusterTuning), and finite-safe `.roundToInt()` / climb telemetry guards. |
| `1.0.267` | 2026-12-27 | Lane 1 Author (`ATT-10282`, `--as agent1`) | `ATT-10282` | Promoted `TST-PRO-188` (`TST-PRO-188.1`–`.5`, `@tst`-linked across `test_jira_util.py`, `test_verify_requirement_governance.py`, `test_auto_gate.py`, `test_jira_accounts.py`, `test_flock_serialization.py`, `test_check_secrets_hygiene.py`, `test_method_scorecard.py`, `test_jira_created_vs_resolved.py`) to `[Verified]` after `42/42` `tools/test_*.py` modules (`1,234` tests, all `< 60s`) + `64/64` `tools/hoechstmass/tools/test_*.py` PASS and `auto_gate.py` SHA-256 bundle PASS. |
| `1.0.266` | 2026-12-26 | Lane 1 Author (`ATT-10282`, `--as agent1`) | `ATT-10282` | Gate 3 (`ATT-10973`) Rev 1 hardening of `[Planned]` `TST-PRO-188` (`.1`, `.2`, `.4`): added control-plane & 2-hop reverse-dep selection coverage, dual-alias `_facade()` + `_facade_file()` + `test_host_memory_hygiene.py:619` CLI exec + `TST-PRO-181.3` recursive timeout audit, `test_auto_gate.py:5499,5817` & `TST-PRO-180.2` preservation, mechanical `SECRET_PATTERNS` `_COMBINED_PREFILTER_RE` equivalence, retained live-repo `test_method_scorecard` coverage, and full `tools/hoechstmass/**` discovery. |
| `1.0.265` | 2026-12-26 | Lane 1 Author (`ATT-10282`, `--as agent1`) | `ATT-10282` | Added `[Planned]` `TST-PRO-188` (`TST-PRO-188.1`–`.5`) covering modular `_jira/` & `_governance/` facades with zero silent `except: pass`, `hoechstmass`/`archive`/`review_agent` parity, deterministic `flock` & pinned clocks, `< 60s` per-module test performance, and minor tooling polish (`G-09`/`G-10`/`G-11`). |
| `1.0.263` | 2026-12-26 | Lane 2 Author (`ATT-10274`, `--as agent1`) | `ATT-10274` | Promoted `TST-STB-057` (`TST-STB-057.1`–`.5`, `@Tst`-linked in `WorkoutClusterHeatmapMarkerCacheTest`, `WorkoutClustersViewModelTest`, `WorkoutClustersScreenStateTest`) to `[Verified]` after `96/96` Tier-1 tests PASS across `19` suites, `:app:assemblePlayDebug` PASS, live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNGs), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10274/`. |
| `1.0.262` | 2026-12-26 | Lane 2 Author (`ATT-10274`, `--as agent1`) | `ATT-10274` | Added `[Planned]` `TST-STB-057` (`TST-STB-057.1`–`.5`) verifying `ui/clusters/` (and sister `ClusterOnMapSheet`) `<= 5` marker descriptor caching, off-Main metadata/equipment/candidate dialog loading, guaranteed loading resets & malformed-polyline resilience, tracked cancellable split-preview loading & cancellation propagation, and reactive tuning/filter/sport/navigation state hydration preserving `REQ-UI-467`. |
| `1.0.261` | 2026-12-26 | Lane 1 Author (`ATT-10281`, `--as agent1`) | `ATT-10281` | Promoted `TST-PRO-187` (`TST-PRO-187.1`–`.6`, `@tst`-linked across all 6 Python linter suites) to `[Verified]` after `28/28` Python tests PASS and all `6/6` hardened linters exit `0` on `HEAD`. |
| `1.0.260` | 2026-12-26 | Lane 1 Author (`ATT-10281`, `--as agent1`) | `ATT-10281` | Added `[Planned]` `TST-PRO-187` (`TST-PRO-187.1`–`.6`) covering positive/negative regression suites for all 6 hardened `tools/*.py` utilities (`G-08`). |
| `1.0.259` | 2026-12-26 | Lane 2 Author (`ATT-10505`, `--as agent1`) | `ATT-10505` | Added and promoted `[Verified]` `TST-PRO-186` (`TST-PRO-186.1`–`.3`, `@tst`-linked in `tools/test_jira_util.py`) covering `resolved` + `Final Review (Human)` weekly QA sample frame and `draw-weekly-qa-sample` CLI, `Review & Retro` / `Wochen Review & Retro` ceremony exclusion from product strata, and full candidate pool persistence & reproducibility within `tools/jira_util.py <= 13,540` LoC. |
| `1.0.257` | 2026-12-25 | Lane 1 Author (`ATT-10284`, `--as agent1`) | `ATT-10284` | Promoted `TST-PRO-184` (`TST-PRO-184.1`–`.3`, `@Tst`-linked in `GoldenScreenshotOutputContractTest`) to `[Verified]` after `GoldenScreenshotOutputContractTest` (`2/2`), `GoldenScreenshotOutputTest` (`2/2`), `StaticTestHygieneContractTest` (`5/5`), `RadarSettingsSectionTest` (`33/33`), `SportingJourneyInsightsUiTest` (`6/6`), `TelemetryMetricGraphHrvUiTest` (`5/5`), and all migrated Robolectric suites passed with `0` modified/untracked files under `docs/`. |
| `1.0.258` | 2026-12-26 | Lane 2 Author (`ATT-10509`, `--as agent1`) | `ATT-10509` | Added and promoted `[Verified]` `TST-PRO-185` (`TST-PRO-185.1`–`.3`, `@tst`-linked in `tools/test_auto_gate.py` & `tools/test_jira_util.py`) covering exact control-plane path auto-escalation, `tools/jira_util.py` verdict-hunk vs unrelated-edit matching, evidence bundle + Jira `tier-a` escalation/advancement, and `qa-audit` origin-tier compatibility. |
| `1.0.256` | 2026-12-25 | Lane 3 Author (`ATT-10284`, `--as agent1`) | `ATT-10284` | Added `[Planned]` `TST-PRO-184` (`TST-PRO-184.1`–`.3`) covering untracked `app/build/outputs/test-screenshots/` routing across all 49 migrated Robolectric UI tests, `-DupdateGoldenScreenshots=true` opt-in parity, and `GoldenScreenshotOutputContractTest` corpus & synthetic fixture verification under `build/`. |
| `1.0.255` | 2026-12-25 | Lane 3 Author (`ATT-10283`, `--as agent1`) | `ATT-10283` | Promoted `TST-PRO-183` (`TST-PRO-183.1`–`.3`, `@Tst`-linked across all 10 `app/src/androidTest/` test classes / `18/18` `@Test` methods) to `[Verified]` after dual-flavor `androidTest` Kotlin compilation PASS, `18/18` `:app:connectedPlayDebugAndroidTest` PASS on `emulator-5554` (`0` `/sdcard/Pictures/ATT-*.png` pollution), and `11/11` `tools/test_doc_and_system_contracts.py` PASS. |
| `1.0.254` | 2026-12-25 | Lane 3 Author (`ATT-10283`, `--as agent1`) | `ATT-10283` | Added `[Planned]` `TST-PRO-183` (`TST-PRO-183.1`–`.3`) covering fail-closed E2E live 1-Hz sampling, strict UI sweep / tuning categories / pause / locale checks, `/sdcard/Pictures/` & Bitmap leak remediation, bounded waits, Compose semantics assertions, teardown hygiene, shared `GrantPermissionRule`, and 100% `@Tst(...)` coverage across `app/src/androidTest/`. |
| `1.0.253` | 2026-12-25 | Lane 1 Author (`ATT-10259`, `--as agent1`) | `ATT-10259` | Promoted `TST-STB-056` (`TST-STB-056.1`–`.5`, `@Tst`-linked across 6 unit/Compose suites + `TranslationParityTest` + `ArchitectureConformanceContractTest`) to `[Verified]` after `75/75` Tier-1 tests PASS, `:app:compileOpensourceDebugKotlin` & `:app:assemblePlayDebug` PASS, live `emulator-5554` smoke (`0` crashes), and `auto_gate.py --write-bundle` PASS (`docs/engineering/test_evidence/tickets/ATT-10259/`). |
| `1.0.252` | 2026-12-25 | Lane 1 Author (`ATT-10259`, `--as agent1`) | `ATT-10259` | Added `[Planned]` `TST-STB-056` (`TST-STB-056.1`–`.5`, `@Tst`-targeted across `LauncherIconManagerTest`, `AppShellAndNavRoutesHardeningTest`, `PlayInAppReviewLauncherTest`, `SensorDiagnosticShareSheetHardeningTest`, `WorkoutHeaderSidecarOffMainTest`, `SportTypesComposeHelpersTest`, `TranslationParityTest`) covering `G-04`/`G-05`/`G-06` fixes. |
| `1.0.251` | 2026-12-25 | Lane 3 Author (`ATT-10493`, `--as agent1`) | `ATT-10493` | Promoted `TST-PRO-182` (`TST-PRO-182.1`–`.3`, `@Tst`-linked in `MeasuredNfrBenchmarkTest`, `RrArtifactFilterPerformanceEquivalenceTest`, `ExtendedRtsOdometrySmootherTest`, `WorkoutPostProcessingCoordinatorTest`) to `[Verified]` after `96/96` normal and `94/94` `-PenableKover=true` (`testPlayDebugUnitTest.ic`) targeted unit/contract test runs passed with `0` failures. |
| `1.0.250` | 2026-12-25 | Lane 3 Author (`ATT-10493`, `--as agent1`) | `ATT-10493` | Added `[Planned]` `TST-PRO-182` (`TST-PRO-182.1`–`.3`) covering `MeasuredNfrBenchmarkTest` Robolectric WAL retry/isolation, `RrArtifactFilterPerformanceEquivalenceTest` & `ExtendedRtsOdometrySmootherTest` instrumentation-aware benchmark calibration, and `WorkoutPostProcessingCoordinator.resetForTesting()` deterministic `supervisorJob` child drain under normal and `-PenableKover=true` runs. |
| `1.0.249` | 2026-12-25 | Lane 3 Author (`ATT-10279`, `--as agent1`) | `ATT-10279` | Promoted `TST-PRO-181` (`TST-PRO-181.1`–`.4`, `@tst`-linked across dedicated `TestAtt10279*` classes in 10 Python test suites) to `[Verified]` after `18/18` dedicated `TestAtt10279*` + `1,177/1,177` full `tools/test_*.py` PASS, `tools/jira_util.py` = `13,459 <= 13,540` LoC, and `verify_requirement_governance.py` / `auto_gate.py --write-bundle` PASS. |
| `1.0.248` | 2026-12-25 | Lane 3 Author (`ATT-10279`, `--as agent1`) | `ATT-10279` | Added `[Planned]` `TST-PRO-181` (`TST-PRO-181.1`–`.4`, Findings `G-04`/`G-05`) specifying dedicated `TestAtt10279*` test classes (`ATT-9515 AC 2`) covering PID-bound default-path `flock` re-entrancy & `0o600` lock modes, shared `sanitized_daemon_env()` (`agent_emulator.py:690` + `run_multi_os_emulator_sweep.py:596`), PTY/timeout-safe post-squash smoke check & audited `ATT_SKIP_MERGE_*` overrides, `run_multi_os_emulator_sweep.py` lock + `--no-strict-multi-screen`, bounded HTTP/`140` subprocess timeouts (`76` in `verify_requirement_governance.py`) & Bearer-safe sanitized `upload_attachment()`, atomic `process_metrics.jsonl` writes + `method_scorecard.py:253` corrupt-line warn/skip, and `ZoneInfo("Europe/Berlin")` DST bounds + dual-path single-source `KNOWN_STAGE6_PLAN_MODEL_VENDORS`. |
| `1.0.247` | 2026-12-25 | Lane 2 Author (`ATT-10278`, `--as agent1`) | `ATT-10278` | Promoted `TST-PRO-180` (`TST-PRO-180.1`–`.4`, `@tst`-linked across 7 Python test suites) to `[Verified]` after `616/616` targeted Python unit tests PASS, `tools/jira_util.py` = `13,434 <= 13,540` LoC, and `verify_requirement_governance.py` PASS. |
| `1.0.246` | 2026-12-25 | Lane 2 Author (`ATT-10278`, `--as agent1`) | `ATT-10278` | Added `[Planned]` `TST-PRO-180` (`TST-PRO-180.1`–`.4`, Findings `G-01`/`G-02`/`G-03` + folded `ATT-10435`) covering role separation, fail-closed transitions & `get_config(role=role)`, worktree `--git-common-dir` `.env.jira*` & `auto_gate`/`--skip-tripwires`/`baseline_manager`, hardware/PO/SYS.4 evidence integrity, and weekly ASPICE audit template parity + `jira_util.py <= 13,540` LoC ceiling. |
| `1.0.245` | 2026-12-25 | Lane 2 Author (`ATT-10791`, `--as agent1`) | `ATT-10791` | Promoted `TST-PRO-179` (`TST-PRO-179.1`–`.4`, `@tst`-linked in `tools/test_retro_rollup.py`) to `[Verified]` after `test_retro_rollup.py` (`7/7`), `test_jira_util.py`, `test_jira_accounts.py`, and `ATT-10536` backfill + idempotency checks passed. |
| `1.0.244` | 2026-12-25 | Lane 2 Author (`ATT-10791`, `--as agent1`) | `ATT-10791` | Added `[Planned]` `TST-PRO-179` (`TST-PRO-179.1`–`.4`, `Q51-04`) covering `post-weekly-rollup` role/4-section extraction & stub supersession, `close-retro` Coordinator authorship & section-body enforcement, `cmd_move` `Final Review (Human)` `agent1` guard, and `ATT-10614` backfill + LoC ceiling verification. |
| `1.0.243` | 2026-12-25 | Lane 2 Author (`ATT-10789`, `--as agent1`) | `ATT-10789` | Promoted `TST-PRO-178` (`TST-PRO-178.1`–`.3`, `@tst`-linked across `tools/test_jira_util.py`, `tools/test_jira_story_points.py`, and `tools/test_method_scorecard.py`) to `[Verified]` after `213/213` Python unit tests PASS across all 4 suites (`0` fail, `0` err, `0` skip) and governance checks PASS. |
| `1.0.242` | 2026-12-25 | Lane 2 Author (`ATT-10789`, `--as agent1`) | `ATT-10789` | Added `[Planned]` `TST-PRO-178` (`TST-PRO-178.1`–`.3`) covering dual Sonnet+Opus probe IDs & `0`-step `M402` validation, `400`-char `quota_probe` cap (`ATT-10503`), mandatory `probe_ts` & `> 5 min` `--circuit-breaker` hygiene, canonical `--model` enum (`Q51-09`), and `method_scorecard.py` dual-probe verification. |
| `1.0.241` | 2026-12-25 | Lane 2 Author (`ATT-10664`, `--as agent1`) | `ATT-10664` | Promoted `TST-PRO-177` (`TST-PRO-177.1`–`.5`, `@tst`-linked across `tools/test_jira_util.py`, `tools/test_baseline_manager.py`, and `tools/test_verify_requirement_governance.py`) to `[Verified]` after `1,131/1,131` full Python discovery PASS, `41/41` `ReleaseCiAndLintConfigContractTest` PASS, `12/12` `verify_skills.py` PASS, and `auto_gate.py --write-bundle` PASS (`docs/engineering/test_evidence/tickets/ATT-10664/`). |
| `1.0.240` | 2026-12-25 | Lane 2 Author (`ATT-10664`, `--as agent1`) | `ATT-10664` | Added `[Planned]` `TST-PRO-177` (`TST-PRO-177.1`–`.5`, incl. Gate 3 Rev 1 hardening) covering paginated `<= 15`-line `post-schicht-handoff`, host-local `tier2_state.json` `state_file` threading/isolation + `weekly_*/manifest.md` parsing, `weekly/YYYY-KWww` SUP.8 baseline + `verify_test_evidence()` normalization + `weekly_audit_<YYYY>_<KWww>.md` stratified `>= 5%` QA audit + `refs/tags/weekly/*` audit, `<= 30 KB` `risk_register.md` compaction + archive allowlist, and full governance/skill/doc contract suite. |
| `1.0.236` | 2026-12-25 | Lane 1 Author (`ATT-10666`, `--as agent1`) | `ATT-10666` | Added `[Planned]` `TST-PRO-176` (`TST-PRO-176.1`–`.3`) covering 1-of-3 process-lane capacity cap, product-empty fallback logging, CL1/CL2 audit pragmatism filter, and advisory `CommitProd%` / `Gate 3` revision rate warnings. |
| `1.0.237` | 2026-12-25 | Lane 1 Author (`ATT-10666`, `--as agent1`) | `ATT-10666` | Promoted `TST-PRO-176` (`TST-PRO-176.1`–`.3`, `@tst`-linked in `tools/test_jira_util.py`, `tools/test_method_scorecard.py`, and `tools/test_sprint_metrics.py`) to `[Verified]` after targeted Python suites, `verify_skills.py`, `check_secrets_hygiene.py`, and governance verification PASS. |
| `1.0.237` | 2026-12-25 | Lane 2 Author (`ATT-10287`, `--as agent1`) | `ATT-10287` | Promoted `TST-PRO-175` (`TST-PRO-175.1`–`.4`) to `[Verified]` after all targeted unit/Compose/contract suites passed (`StaticTestHygieneContractTest` `5/5`, G-08/G-10 suites) and `verify_requirement_governance.py` passed. |
| `1.0.236` | 2026-12-25 | Lane 2 Author (`ATT-10287`, `--as agent1`) | `ATT-10287` | Added `[Planned]` `TST-PRO-175` (`TST-PRO-175.1`–`.4`) covering G-08 behavioral assertion fixes, G-09 `StaticTestHygieneContractTest` zero-tautology & `@Tst` ratchet, and G-10 `TimeFormatterTest.kt` + `sdk=34` alignment + empty-catch cleanup + monolith split plan. |
| `1.0.236` | 2026-12-25 | Lane 3 Author (`ATT-10844`, `--as agent1`) | `ATT-10844` | Added and promoted `[Verified]` `TST-PRO-174` (`TST-PRO-174.1`–`.4`, `@tst`-linked in `tools/test_verify_requirement_governance.py`) covering `docs/engineering/medtech/iec62304_profile.md` Clause `4.3`–`9` crosswalk, Safety Class `A/B/C` mapping & DSP segregation, non-medical boundary + opt-in Stage `1`/`2`/`3`/`6` skill hooks, and `medtech` allowlist registration. |
| `1.0.233` | 2026-12-21 | Lane 2 Author (`ATT-10788`, `--as agent1`) | `ATT-10788` | Promoted `TST-PRO-172` (`TST-PRO-172.1`–`.3`, `@tst`-linked in `tools/test_method_scorecard.py`) to `[Verified]` after `33/33` `test_method_scorecard.py` PASS and `verify_skills.py` (`12/12`) PASS. |
| `1.0.232` | 2026-12-21 | Lane 2 Author (`ATT-10788`, `--as agent1`) | `ATT-10788` | Added `[Planned]` `TST-PRO-172` (`TST-PRO-172.1`–`.3`) covering `post_hoc_claude_rereview_queue.md` `P0` follow-up-bug re-prioritization, `docs/coding_standards.md` & `stage6-final-review/SKILL.md` real platform state-machine testing checks, and `tools/method_scorecard.py` escaped-regression tracking (`Q51-01`). |
| `1.0.231` | 2026-12-21 | Lane 2 Author (`ATT-10795`, `--as agent1`) | `ATT-10795` | Added and promoted `[Verified]` `TST-PRO-171` (`TST-PRO-171.1`–`.4`, `@tst`-linked in `tools/test_verify_requirement_governance.py`, `tools/test_po_weekly_session.py`, and `tools/test_baseline_manager.py`) covering first-parent sign-off lineage regression, `--weekly` post-baseline `[Verified]` TST tolerance, `Rule 1.3` `ATT-9882` deviation + `Rule 1.5` PO commit helper/template, and `FAIL` manifest disposition. |
| `1.0.229` | 2026-12-21 | Lane 1 Author (`ATT-10792`, `--as agent1`) | `ATT-10792` | Promoted `TST-PRO-170` (`TST-PRO-170.1`–`.3`) to `[Verified]` following `147/147` PASS (`test_jira_util.py`, `test_baseline_manager.py`, `test_generate_release_verification_summary.py`), `test_verify_requirement_governance.py` `TestSysVerificationRecordSyncGuard` + `test_scenario_5` PASS, and live `verify_sys_verification_record_sync()` PASS. |
| `1.0.228` | 2026-12-21 | Lane 1 Author (`ATT-10792`, `--as agent1`) | `ATT-10792` | Added `[Planned]` `TST-PRO-170` (`TST-PRO-170.1`–`.3`) covering V5.0.0 `sys_verification_record.md` / `verification_summary.md` reconciliation parity, offline-safe `verify_sys_verification_record_sync()` positive/negative/offline cases, and `check-release-acceptance` integration (`Q51-05`/`Q51-06`). |
| `1.0.218` | 2026-12-16 | Lane 2 Author (`ATT-10234`, `--as agent1`) | `ATT-10234` | Promoted `TST-STB-053` (`TST-STB-053.1`–`.4`, `@Tst`-linked across `MapStabilityAndGeometryResilienceTest`, `WorkoutShareBottomSheetContractTest`, `MapDetailLayoutSnapshotContractTest`, `TrackOnMapAftermathViewModelTest`) to `[Verified]` after `181/181` Tier-1 tests PASS (`19` suites), live `emulator-5554` Map tab smoke (`0` crashes, `0` recycled-bitmap errors), `Rule 8.5` PNG audit (`ATT-10234_emulator_map.png`), and `auto_gate.py` bundle PASS. |
| `1.0.217` | 2026-12-16 | Lane 2 Author (`ATT-10234`, `--as agent1`) | `ATT-10234` | Added `[Planned]` `TST-STB-053` (`TST-STB-053.1`–`.4`) covering Follow-Me camera `O(1)` wrapping/`NaN`/cancellation (`G-11`), Null-Island/antimeridian/`0x0`/polar/OOM/overflow map guards (`G-12`), native `Bitmap` lifecycle & bounded cluster cache reclamation (`G-13`), and `TrackOnMapAftermathViewModel` cancellation/decode/atomic-state/index-based simplification (`G-14`). |
| `1.0.216` | 2026-12-16 | Lane 2 Author (`ATT-10235`, `--as agent1`) | `ATT-10235` | Promoted `TST-STB-052` (`TST-STB-052.1`–`.4`, `@Tst`-linked across `TelemetryZoneMathTest`, `TelemetryMetricGraphZoneColorUiTest`, `ElevationSmoothingMathTest`, `ElevationProfileBoundsTest`, `TelemetryChartGesturesAndCacheTest`, `TelemetryChartNumericalResilienceTest`, `MapDetailLayoutOffscreenHeaderUiTest`, `TelemetryChartOrderAndSheetTest`) to `[Verified]` after `177/177` Tier-1 tests PASS (`18` suites), `Rule 8.5` PNG audit, live `emulator-5554` smoke (`0` crashes), and `auto_gate.py` bundle PASS. |
| `1.0.215` | 2026-12-16 | Lane 1 Author (`ATT-10235`, `--as agent1`) | `ATT-10235` | Added `[Planned]` `TST-STB-052` (`TST-STB-052.1`–`.4`) covering `TelemetryMetricGraph` marginal zone bar alignment (`G-15`), `ElevationSmoothingMath`/`ElevationProfile` non-finite resilience (`G-16`), chart lookup/path/tick/loop/clamping hardening (`G-17`), and `MapDetailLayout`/`TelemetryChartsConfigSheet` threshold/context/draw/latch safety (`G-18`). |
| `1.0.213` | 2026-12-15 | Lane 3 Author (`ATT-10578`, `--as agent1`) | `ATT-10578` | Promoted `TST-PRO-169` (`TST-PRO-169.1`–`.4`, `@tst`-linked in `tools/test_parallel_sprint_lock.py`) to `[Verified]` after `test_parallel_sprint_lock.py` (`17/17`), `test_flock_serialization.py` (`33/33`), `test_jira_accounts.py` (`147/147`), `test_baseline_manager.py` (`38/38`), `verify_skills.py` (`12/12`), and `check_secrets_hygiene.py` PASS. |
| `1.0.212` | 2026-12-15 | Lane 3 Author (`ATT-10578`, `--as agent1`) | `ATT-10578` | Added `[Planned]` `TST-PRO-169` (`TST-PRO-169.1`–`.4`) covering `gradle.properties`/`gradlew`/`Rule 8.6` config parity, mocked `/proc` orphaned `KotlinCompileDaemon` reaping, `jstat -gcutil` Full-GC thrash detection + watchdog + fail-open handling, and unrelated host JVM immunity. |
| `1.0.208` | 2026-12-14 | Lane 1 Author (`ATT-10563`, `--as agent1`) | `ATT-10563` | Updated `[Verified]` `TST-PRO-160` (`.2`–`.5`) covering the `0%`-quota zero-wait fast-path, `3-minute` parallel Sonnet+Opus outage probe, `60-minute` (`3600s`) circuit-breaker boundary vs. `> 60 min` stale-probe rejection in `tools/test_jira_util.py` and `tools/test_method_scorecard.py`. |
| `1.0.207` | 2026-12-14 | Lane 2 Author (`ATT-10385`, `--as agent1`) | `ATT-10385` | Promoted `TST-PRO-168` (`TST-PRO-168.1`–`.4`, `@tst`-linked in `tools/test_baseline_manager.py` and `tools/test_auto_gate.py`) to `[Verified]` after `318/318` Python tests PASS, `50/50` Android build contract tests (`ReleaseCiAndLintConfigContractTest` `38/38`, `ManifestAndBuildConfigContractTest` `12/12`) PASS, `verify_skills.py` (`12/12`) PASS, and `verify_requirement_governance.py` PASS. |
| `1.0.206` | 2026-12-14 | Lane 2 Author (`ATT-10385`, `--as agent1`) | `ATT-10385` | Added `[Planned]` `TST-PRO-168` (`TST-PRO-168.1`–`.4`) covering `play`-flavor `archive-apk` & `stage-beta-bundle` defaults, dual `playRelease` AAB + `opensourceRelease` APK release staging and fail-closed verification, `auto_gate.py` flavor source/lint/JUnit support, and governance/skill contract parity. |
| `1.0.205` | 2026-12-14 | Lane 2 Author (`ATT-10504`, `--as agent1`) | `ATT-10504` | Promoted `TST-PRO-167` (`TST-PRO-167.1`–`.3`, `@tst`-linked in `tools/test_auto_gate.py` and `tools/test_verify_requirement_governance.py`) to `[Verified]` after `658/658` dependent Python unit tests PASS across 13 suites (`0` failures, `0` errors) and governance checks PASS. |
| `1.0.204` | 2026-12-14 | Lane 2 Author (`ATT-10504`, `--as agent1`) | `ATT-10504` | Added `[Planned]` `TST-PRO-167` (`TST-PRO-167.1`–`.3`) covering runnable test class extraction (`androidTest/` & abstract/helper exclusions, multi-class/nested handling), `auto_gate.py` gate/bundle completeness, and `verify_ticket_evidence_bundle()` per-ticket diff verification. |
| `1.0.203` | 2026-12-14 | Lane 2 Author (`ATT-10502`, `--as agent1`) | `ATT-10502` | Amended and promoted `TST-PRO-160` (`[Verified]`, `TST-PRO-160.3`–`.5`) covering bare 8-hex `*_probe_<hex>` / KW50 probe token normalization, unrelated git SHA exclusion, ADF-safe `quota_probe=...` key-boundary parsing, multi-row scorecard reuse detection, and intra-ticket bounce deduplication (`Q50-02`). |
| `1.0.202` | 2026-12-13 | Lane 2 Author (`ATT-10501`, `--as agent1`) | `ATT-10501` | Promoted `TST-PRO-166` (`TST-PRO-166.1`–`.4`, `@tst`-linked across `tools/test_method_scorecard.py`, `tools/test_verify_requirement_governance.py`, `tools/test_jira_story_points.py`, and `tools/test_parallel_sprint_lock.py`) to `[Verified]` after `237/237` Python tests PASS and `verify_requirement_governance.py` PASS. |
| `1.0.201` | 2026-12-13 | Lane 2 Author (`ATT-10501`, `--as agent1`) | `ATT-10501` | Added `[Planned]` `TST-PRO-166` (`TST-PRO-166.1`–`.4`) covering the 32-ticket KW50 queue backfill (`78` total), offline `verify_requirement_governance.py` queue completeness cross-check, live Jira `method_scorecard.py` missing-queue alert, and atomic `final_review_verdict()` append/stage + cross-worktree `--merge-ticket` compatibility. |
| `1.0.200` | 2026-12-13 | Lane 2 Author (`ATT-10506`, `--as agent1`) | `ATT-10506` | Promoted `TST-PRO-165` (`TST-PRO-165.1`–`.4`, `@tst`-linked in `tools/test_verify_requirement_governance.py`, `tools/test_po_weekly_session.py`, and `tools/test_method_scorecard.py`) to `[Verified]` after full `tools/test_*.py` (`996/996` PASS) and governance verification PASS. |
| `1.0.199` | 2026-12-13 | Lane 2 Author (`ATT-10506`, `--as agent1`) | `ATT-10506` | Added `[Planned]` `TST-PRO-165` (`TST-PRO-165.1`–`.4`) covering synthetic-SHA/ancestry/trailer/agent-contamination rejection, append-only `po_sessions.jsonl` persistence & diff guard, latest-row-per-week reader parity (`read_po_minutes` non-doubling), and opt-in signed-commit verification + unsigned advisory. |
| `1.0.198` | 2026-12-13 | Lane 2 Author (`ATT-10513`, `--as agent1`) | `ATT-10513` | Promoted `TST-PRO-164` (`TST-PRO-164.1`–`.4`, `@tst`-linked in `tools/test_verify_requirement_governance.py`) to `[Verified]` after full Python verification and `--weekly` / `--base-ref` governance checks PASS. |
| `1.0.197` | 2026-12-13 | Lane 2 Author (`ATT-10513`, `--as agent1`) | `ATT-10513` | Added `[Planned]` `TST-PRO-164` (`TST-PRO-164.1`–`.4`) covering commit-attributed `REQ-PRO-120.2` sign-off followed by autonomous edits, autonomous tampering rejection, `--weekly` post-codification & metadata-only `Q1`–`Q5` scoping vs. strict non-weekly enforcement, and `--weekly` archaeology skip + grouped `stdout` summary table. |
| `1.0.194` | 2026-12-11 | Lane 1 Author (`ATT-10381`, `--as agent1`) | `ATT-10381` | Promoted `TST-PRO-163` (`TST-PRO-163.1`–`.4`, `@tst`-linked in `tools/test_baseline_manager.py`) to `[Verified]` after `190/190` Python tests, `ReleaseCiAndLintConfigContractTest`, `verify_skills.py`, and `verify_requirement_governance.py` PASS. |
| `1.0.193` | 2026-12-11 | Lane 1 Author (`ATT-10381`, `--as agent1`) | `ATT-10381` | Added `[Planned]` `TST-PRO-163` (`TST-PRO-163.1`–`.4`) covering candidate-SHA `prepare-release-approval` preview, fail-closed `record-release-approval` hard-gate rejections + signed `management_release_approval.{md,json}` emission, `447` non-disruption + `--advance-cutline ATT-5314` + Jira commenting, and release doc/contract parity. |
| `1.0.191` | 2026-12-10 | Lane 3 Author (`ATT-10424`, `--as agent1`) | `ATT-10424` | Promoted `TST-PRO-162` (`TST-PRO-162.1`–`.4`, `@tst`-linked in `tools/test_baseline_manager.py` & `tools/test_verify_requirement_governance.py`) to `[Verified]` after full Python & governance verification PASS. |
| `1.0.190` | 2026-12-10 | Lane 3 Author (`ATT-10424`, `--as agent1`) | `ATT-10424` | Added `[Planned]` `TST-PRO-162` (`TST-PRO-162.1`–`.4`) covering Two-Mode Ceremony 2 Gate selection + skipped-`02_Spät` >24h cumulative rollover, SUP.8 Merge-Safety `manifest.md` generation + fail-closed guards, `verify_test_evidence` Merge-Safety manifest recognition, and governance/skill contract parity. |
| `1.0.189` | 2026-12-10 | Lane 2 Author (`ATT-9522`, `--as agent1`) | `ATT-9522` | Promoted `TST-PRO-161` (`TST-PRO-161.1`–`.4`, `@tst`-linked in `tools/test_verify_requirement_governance.py` and `tools/test_auto_gate.py`) to `[Verified]` after Python unittest verification (`956/956` PASS, `0` failures) and `verify_requirement_governance.py` exit `0`. |
| `1.0.188` | 2026-12-10 | Lane 2 Author (`ATT-9522`, `--as agent1`) | `ATT-9522` | Added `[Planned]` `TST-PRO-161` (`TST-PRO-161.1`–`.4`) covering Q1–Q5 requirement-quality rules, diff-scoped `verify_requirement_governance.py` / `auto_gate.py` enforcement, `[Retired]`/`[Superseded]` master-table parity, and the `req_tracking_cockpit_part2.md` pilot restructuring. |
| `1.0.187` | 2026-12-10 | Lane 1 Author (`ATT-10105`, `--as agent1`) | `ATT-10105` | Promoted `TST-PRO-160` (`TST-PRO-160.1`–`.4`, `@tst`-linked in `tools/test_jira_story_points.py` & `tools/test_method_scorecard.py`) to `[Verified]` after `62/62` targeted tests PASS (`test_jira_story_points.py`, `test_method_scorecard.py`, `test_host_memory_hygiene.py`), `verify_skills.py` `12/12` PASS, `check_secrets_hygiene.py` PASS, and `verify_requirement_governance.py` PASS. |
| `1.0.186` | 2026-12-10 | Lane 1 Author (`ATT-10105`, `--as agent1`) | `ATT-10105` | Added `[Planned]` `TST-PRO-160` (`TST-PRO-160.1`–`.4`) covering symmetric `MODEL_PLACEHOLDER_M402` vendor mapping, `Rule 3.3` & `stage6-final-review/SKILL.md` Opus-before-Gemini + non-retroactive outage contract, controlled `--fallback-reason` enum + mandatory Tier-A fallback provenance & fresh-probe guard, and 36-ticket KW49 retro-review queue + `method_scorecard.py` PO visibility. |
| `1.0.185` | 2026-12-10 | Lane 2 Author (`ATT-10404`, `--as agent1`) | `ATT-10404` | Stage 6 Bounce 1/5 heal: added `@tst("TST-PRO-159.1")` single-line `@Tst(...) @Test` assertion, `@tst("TST-PRO-159.2")` direct-edit `run_android_tests()` verification, and partial cached/local XML rejection + non-overwrite guard tests (`58/58` `test_auto_gate.py` PASS). |
| `1.0.184` | 2026-12-10 | Lane 2 Author (`ATT-10404`, `--as agent1`) | `ATT-10404` | Promoted `TST-PRO-159` (`TST-PRO-159.1`–`.3`, `@tst`-linked in `tools/test_auto_gate.py`) to `[Verified]` after `57/57` `test_auto_gate.py` PASS (`0` fail, `0` err, `0` skip) and dependent Python/governance verification. |
| `1.0.183` | 2026-12-10 | Lane 2 Author (`ATT-10404`, `--as agent1`) | `ATT-10404` | Added `[Planned]` `TST-PRO-159` (`TST-PRO-159.1`–`.3`) covering fan-out deferral on `BANALService.java`/`UnicycleOdometryEkf.kt` with preserved `ExtendedRtsOdometrySmootherTest` functional methods, direct-edit override, and transparent `evidence_summary.json` + gate report auditing. |
| `1.0.181` | 2026-12-10 | Lane 2 Author (`ATT-10403`, `--as agent1`) | `ATT-10403` | Added `[Planned]` `TST-PRO-158` (`TST-PRO-158.1`–`.3`) covering `ReleaseCiAndLintConfigContractTest` `-PskipTestSourceLint=true` contract, `--dry-run` task-graph differential + empirical wall-clock runtime, and Ceremony 2 skill/governance parity. |
| `1.0.182` | 2026-12-10 | Lane 2 Author (`ATT-10403`, `--as agent1`) | `ATT-10403` | Stage 6 Bounce 1/5 heal & re-verification (`[Verified]`): updated `TST-PRO-158.1`/`.3` for `ignoreTestSources`-only gating (no `checkTestSources = !skipTestSourceLint` / `true`) and `.agents/skills/stage5-verification/SKILL.md:32` parity, preserving empirical `23m 21s` (`1,403,152 ms`) production lint finding. |
| `1.0.180` | 2026-12-10 | Lane 2 Author (`ATT-10405`, `--as agent1`) | `ATT-10405` | Stage 6 Bounce 2/5 heal: added `@tst("TST-PRO-157.2")` dirty Android build-input cache-poisoning prevention test (`test_tst_pro_157_2_dirty_android_tree_skips_cache_persistence_while_non_android_dirty_persists`, `54/54` `test_auto_gate.py` PASS). |
| `1.0.179` | 2026-12-10 | Lane 2 Author (`ATT-10405`, `--as agent1`) | `ATT-10405` | Stage 6 Bounce 1/5 heal: added `@tst("TST-PRO-157.2")` missing/malformed `xml_sha256` & unsafe `xml_file` rejection tests and `@tst("TST-PRO-157.3")` cross-process `.cache.lock` `fcntl.flock` concurrency + vanished-dir prune resilience tests (`53/53` `test_auto_gate.py` PASS). |
| `1.0.178` | 2026-12-10 | Lane 2 Author (`ATT-10405`, `--as agent1`) | `ATT-10405` | Promoted `TST-PRO-157` (`TST-PRO-157.1`–`.3`, `@tst`-linked in `tools/test_auto_gate.py`) to `[Verified]` after `51/51` `test_auto_gate.py` PASS, `test_generate_test_evidence.py` & `test_jira_util.py` PASS, and `verify_requirement_governance.py` PASS. |
| `1.0.177` | 2026-12-10 | Lane 2 Author (`ATT-10405`, `--as agent1`) | `ATT-10405` | Added `[Planned]` `TST-PRO-157` (`TST-PRO-157.1`–`.3`) covering per-ticket/SHA atomic JUnit XML batch caching, cross-lane overwrite immunity under `--reuse-junit-xmls`, `ATT-10319` commit-SHA/mtime/SHA-256 freshness rejection, and bounded LRU pruning. |
| `1.0.176` | 2026-12-10 | Lane 3 Author (`ATT-10390`, `--as agent1`) | `ATT-10390` | Stage 6 Bounce 1/5 heal: added `@tst("TST-PRO-156.1")` stubborn-grandchild `pgid` `SIGKILL` regression test and `@tst("TST-PRO-156.2")` lock-holder-reap-before-lock & tightened executable/JVM matcher tests (`test_flock_serialization.py` `32/32` PASS). |
| `1.0.175` | 2026-12-10 | Lane 3 Author (`ATT-10390`, `--as agent1`) | `ATT-10390` | Promoted `TST-PRO-156` (`TST-PRO-156.1`–`.3`, `@tst`-linked in `tools/test_flock_serialization.py`) to `[Verified]` after `test_flock_serialization.py` (`29/29` PASS), `test_parallel_sprint_lock.py` (`9/9` PASS), `test_host_memory_hygiene.py` (`11/11` PASS), `verify_skills.py` (`12/12` PASS), and `check_secrets_hygiene.py` PASS. |
| `1.0.174` | 2026-12-10 | Lane 3 Author (`ATT-10390`, `--as agent1`) | `ATT-10390` | Added `[Planned]` `TST-PRO-156` (`TST-PRO-156.1`–`.3`) covering process-group `SIGTERM` propagation, mocked `/proc` repo-scoped orphan reaping + non-repo Java/caller/ancestor immunity + `./gradlew --stop`, and pre-Ceremony-2 skill/governance ordering contracts. |
| `1.0.173` | 2026-12-10 | Lane 3 Author (`ATT-10389`, `--as agent1`) | `ATT-10389` | Promoted `TST-PRO-155` (`TST-PRO-155.1`–`.3`, `@Tst("TST-PRO-155.1")` in `ReleaseCiAndLintConfigContractTest.kt` `37/37` PASS) to `[Verified]` after empirical `--info` zero-`kover-jvm-agent` verification, 5-suite `banalservice` timing comparison (`119.21s -> 112.70s`), `-PenableKover=true` agent proof, `:app:koverXmlReportDebug` (`reportDebug.xml` `2.5M`), `test_auto_gate.py -k kover`, and `verify_requirement_governance.py` PASS. |
| `1.0.172` | 2026-12-09 | Lane 3 Author (`ATT-10389`, `--as agent1`) | `ATT-10389` | Added `[Planned]` `TST-PRO-155` (`TST-PRO-155.1`–`.3`) covering `ReleaseCiAndLintConfigContractTest` conditional Kover gating contract, zero-`kover-jvm-agent` `--info` & timing speedup verification, and `-PenableKover=true` / `:app:koverXmlReportDebug` validation. |
| `1.0.169` | 2026-12-09 | Lane 2 Author (`ATT-10111`, `--as agent1`) | `ATT-10111` | Promoted `TST-STB-051` (`TST-STB-051.1`–`.4`, `@Tst`-linked across `CyclingPowerMetricsDeviceTest` `27/27`, `ANTBikeRadarDeviceTest` `24/24`, `BANALServiceLifecycleTest` `6/6`, `MyBTLEDeviceLifecycleTest` `17/17`, `ScheduledMetricsDeviceHardeningTest` `1/1`) to `[Verified]` after `188/188` Tier-1 targeted & contract tests PASS across `17` suites (`0` fail, `0` err, `0` skip), `:app:detekt` `0` issues, `:app:pmdMain` `0` new violations, and `auto_gate.py --write-bundle` (`docs/engineering/test_evidence/tickets/ATT-10111/`). |
| `1.0.168` | 2026-12-09 | Lane 2 Author (`ATT-10111`, `--as agent1`) | `ATT-10111` | Added `[Planned]` `TST-STB-051` (`TST-STB-051.1`–`.4`) covering `CyclingPowerMetricsDevice` cross-workout reset via `RESET_ACCUMULATORS_INTENT`, `ANTBikeRadarDevice` 6-sensor registration/re-registration & `@Volatile`/`try/finally` shutdown channel safety, Android 8–11 (API 26–30) vs API 31+ `BLUETOOTH_CONNECT` boundary in `BANALService` & `MyBTLEDevice`, and zero-`Thread.sleep` periodic scheduler exception containment, named daemon threads & `shutdownNow()` (`ATT-10088` *G-14*/*G-15*/*G-08*/*G-16*/*G-09*). |
| `1.0.167` | 2026-12-09 | Lane 1 Author (`ATT-10323`, `--as agent1`) | `ATT-10323` | Promoted `TST-STB-050` (`TST-STB-050.1`–`.3`, `@Tst`-linked across `AutoPauseBroadcastCoordinatorTest` `2/2`, `TrackerServiceStateMachineCharacterisationTest` `11/11`, `WheelSpeedFreshnessTrackerTest` `4/4`, `AttFusedColdStartHelperTest` `5/5`, `AttFusedDeviceTest` `17/17`, `SpeedAndLocationDevice_ATTFusedTest` `51/51`, `SpeedAndLocationDeviceIndoorAndRestCouplingTest` `12/12`) to `[Verified]` after `161/161` Tier-1 targeted tests PASS across 12 suites (`0` fail, `0` err, `0` skip), `:app:pmdMain` `0` new violations, `:app:detekt` `0` findings, and `auto_gate.py --write-bundle` (`docs/engineering/test_evidence/tickets/ATT-10323/`). |
| `1.0.166` | 2026-12-09 | Lane 1 Author (`ATT-10323`, `--as agent1`) | `ATT-10323` | Added `[Planned]` `TST-STB-050` (`TST-STB-050.1`–`.3`) covering delayed `mDbExecutor` Auto-Pause broadcast race & stale-pause cancellation, bidirectional self-healing & symmetric resume-race grace, and immediate moving-wheel (`>= 1.5 m/s`) cold-start unpinning with unhalved fused speed & preserved indoor/stationary-wheel/no-wheel-IMU-rest vetoes (`ATT-10323`). |
| `1.0.165` | 2026-12-09 | Lane 1 Author (`ATT-10134`, `--as agent1`) | `ATT-10134` | Promoted `TST-STB-049` (`TST-STB-049.1`–`.4`, `@Tst`-linked across `DatabaseSchemaMigrationAndLayoutIntegrityTest.kt` `7/7` PASS & `SqliteSchemaParityContractTest.kt` `13/13` PASS) to `[Verified]` after `159/159` Tier-1 targeted tests PASS across `23` suites (`0` fail, `0` err, `0` skip), `:app:detekt` `0` findings, `:app:pmdMain` `0` unbaselined violations, and `auto_gate.py --write-bundle` (`docs/engineering/test_evidence/tickets/ATT-10134/`). |
| `1.0.164` | 2026-12-09 | Lane 1 Author (`ATT-10134`, `--as agent1`) | `ATT-10134` | Gate 3 (`ATT-10341`) Rev 2 refinement of `[Planned]` `TST-STB-049.4`: aligned `RoutesDatabaseManagerTTLTest` (`TST-DAT-044.4` `< 3` early-return + parameterized v9 `UPDATE`), `TrackingViewsDatabaseManagerTest` (4 `;`-free `SqliteSchemaUtils` SQL matchers), split `WorkoutSummariesDbHelper` v8$\rightarrow$v38 parity vs legacy-`sport` tests, and `SettingsDataStore` teardown hygiene in `SqliteSchemaParityContractTest`. |
| `1.0.163` | 2026-12-09 | Lane 1 Author (`ATT-10134`, `--as agent1`) | `ATT-10134` | Added `[Planned]` `TST-STB-049` (`TST-STB-049.1`–`.4`) covering `TrackingViewsDatabaseManager` cross-`ActivityType` isolation & atomic rollback, `TrackingViewsDbHelper` v3$\rightarrow$latest zero-duplicate upgrade, fail-fast `onUpgrade` DDL rollback across all 4 DB helpers, and non-destructive schema/parity checks for `RoutesDbHelper`, `ActiveDevicesDbHelper` v2, and `WorkoutSummariesDbHelper` (`ATT-10093` *G-01*/*G-02*/*G-05*/*G-11*/*G-12*). |
| `1.0.162` | 2026-12-09 | Lane 1 Author (`ATT-10135`, `--as agent1`) | `ATT-10135` | Promoted `TST-STB-048` (`TST-STB-048.1`–`.4`, `@Tst`-linked in `DatabaseResourceLockAndAtomicityTest.kt` `9/9` PASS) to `[Verified]` after `164/164` Tier-1 targeted tests PASS across `18` suites (including `WorkoutSamplesDatabaseManagerTest` `12/12`, `WorkoutRrDatabaseManagerTest` `8/8`, `ErtsPostWorkoutRecomputerTest` `30/30`, `ErtsRunningDynamicsRecomputerTest` `7/7`, `KnownLocationsDatabaseManagerTest` `18/18`, `WorkoutClusterMergeTest` `2/2`, `WorkoutClusterSplitTest` `4/4`, `WorkoutClusterEngineLocationSeedTest` `2/2`, `WorkoutClusterEngineOptimizationTest` `4/4`, `WorkoutClusterRepositoryTest` `14/14`, `EquipmentDeduplicationMigrationTest` `3/3`, `DatabaseBackfillManagerTest` `9/9`, `DatabaseIntegrityConcurrencyAndLocaleTest` `13/13`, `SqliteSchemaParityContractTest` `9/9`, `ArchitectureConformanceContractTest` `14/14`, `DetailedDesignParityContractTest` `3/3`, `InterfaceSignatureDriftContractTest` `3/3`), `:app:detekt` `0` findings, and `auto_gate.py --write-bundle` (`docs/engineering/test_evidence/tickets/ATT-10135/`). |
| `1.0.161` | 2026-12-09 | Lane 1 Author (`ATT-10135`, `--as agent1`) | `ATT-10135` | Gate 3 (`ATT-10336`) Rev 2 hardening of `[Planned]` `TST-STB-048` (`.3`–`.4`): added verification for Referencing-First ordering (`sDb` Phase 1a $\rightarrow$ `wDb` Phase 1b $\rightarrow$ `eDb` Phase 2 FINAL), pre-flight secondary-DB open failure abort, `DatabaseBackfillManager` `markerLock` generation fencing & null/empty-`filesDir` JVM guard, and corrected `createNewClusterFromWorkout` (`createClusterFromMetadata`) + `RoutesRepository.runInTransaction` ABI preservation. |
| `1.0.160` | 2026-12-09 | Lane 1 Author (`ATT-10135`, `--as agent1`) | `ATT-10135` | Added `[Planned]` `TST-STB-048` (`TST-STB-048.1`–`.4`) covering deterministic `SQLiteStatement` closure across 7 sites, lock/tx-free Geocoder & deferred cluster start-anchor seeding, off-upgrade equipment reconciliation with `WHEEL_POSITION`/`WheelCircumferenceHistory` preservation & non-nested cross-DB compensation, and atomic cluster rebuild/merge/split + ERTS summary persistence with `insertCluster > 0` guards (`ATT-10093` *G-03*/*G-04*/*G-06*/*G-10*). |
| `1.0.159` | 2026-12-08 | Lane 1 Author (`ATT-10136`, `--as agent1`) | `ATT-10136` | Promoted `TST-STB-047` (`TST-STB-047.1`–`.4`, `@Tst`-linked in `DatabaseIntegrityConcurrencyAndLocaleTest.kt` `13/13` PASS) to `[Verified]` after `140/140` Tier-1 targeted tests PASS across `19` suites (including `SqliteSchemaParityContractTest` `9/9`, `DatabaseMigrationIndexTest` `7/7`, `EquipmentDeduplicationMigrationTest` `3/3`, `ItpmsCalibrationCarryOverStoreTest` `4/4`, `EquipmentViewModelRetiredTest` `5/5`, `DatabaseBackfillManagerTest` `9/9`, `ElevationCacheDatabaseManagerTest` `14/14`, `ClimbsDatabaseManagerTest` `11/11`, `HrvReadinessCalculatorTest` `7/7`, `ArchitectureConformanceContractTest` `14/14`, `DetailedDesignParityContractTest` `3/3`, `DatabaseSchemaRegistryParityContractTest` `2/2`), and `auto_gate.py --write-bundle` (`docs/engineering/test_evidence/tickets/ATT-10136/`). |
| `1.0.158` | 2026-12-08 | Lane 1 Author (`ATT-10136`, `--as agent1`) | `ATT-10136` | Gate 3 (`ATT-10332`) Rev 2 hardening of `[Planned]` `TST-STB-047` (`.3`–`.4`): added verification for v6 `EquipmentReconciliationHelper.reconcileDuplicates` delete-before-update, multi-unlinked-row `addOrUpdateStravaGear`, `CONFLICT_REPLACE` `LINKS` & `ImportEngine.copyRelatedRows` pre-v38 duplicate extrema merge, `EquipmentViewModel.updateEquipment` failure containment, `deleteWorkout` pre-`getBaseFileName` closed-DB guard, `toE5` `IllegalArgumentException` vs caller pre-validation, SQLite 3.19-safe `putBatchElevations`, and atomic `markerLock` release/re-check in `DatabaseBackfillManager`. |
| `1.0.157` | 2026-12-08 | Lane 1 Author (`ATT-10136`, `--as agent1`) | `ATT-10136` | Added `[Planned]` `TST-STB-047` (`TST-STB-047.1`–`.4`) covering SQLite numeric epoch comparisons & SQL allowlisting/binding, thread-safe `DateTimeFormatter` + `destFile` rollback cleanup, `@Volatile`/transactional/`v37->v38` & `v5->v6` `UNIQUE` index migrations + `DatabaseBackfillManager` marker-race fencing, and `ElevationCache`/`shiftAltitudeData`/`migrateOneWorkout`/`deleteWorkout`/`KnownLocations`/`HrvReadinessCalculator`/`EquipmentAndSportTypeDiscoveryManager`/`Locale("tr", "TR")` regression tests (`ATT-10093` *G-07*/*G-08*/*G-11*/*G-12*). |
| `1.0.158` | 2026-12-09 | Lane 3 Author (`ATT-10334`, `--as agent1`) | `ATT-10334` | Promoted `TST-PRO-151` (`TST-PRO-151.1`–`.4`, `@tst`-linked in `tools/test_auto_gate.py`) to `[Verified]` after `48/48` `test_auto_gate.py` PASS, `77/77` `test_generate_test_evidence.py` + `test_jira_util.py` PASS, and `verify_requirement_governance.py` `100%` PASS. |
| `1.0.157` | 2026-12-09 | Lane 3 Author (`ATT-10334`, `--as agent1`) | `ATT-10334` | Refined `[Planned]` `TST-PRO-151.1` covering the 3-tier `<= max(80, len(tier0))` cap across Tier 0/Tier 1/Tier 2 (including `SHARED_INFRA`/`DATABASE_INFRA` subtree and cross-package direct callers), tightened `stem_pat` comment/fixture isolation, `--no-suite-cap`/`0` override, and per-tier/deferred telemetry in `evidence_summary.json` & gate report markdown. |
| `1.0.156` | 2026-12-08 | Lane 3 Author (`ATT-10138`, `--as agent1`) | `ATT-10138` | Promoted `TST-STB-046` (`TST-STB-046.1`–`.4`, `@Tst`-linked in `DatabaseStabilityAndBatchQueryTest.kt` & `SqliteSchemaParityContractTest.kt`) to `[Verified]` after `190/190` targeted tests PASS across 18 suites, `:app:detekt` `0` unbaselined issues, and `auto_gate.py --write-bundle`. |
| `1.0.155` | 2026-12-08 | Lane 3 Author (`ATT-10138`, `--as agent1`) | `ATT-10138` | Added `[Planned]` `TST-STB-046` (`TST-STB-046.1`–`.4`) covering `database/` `CancellationException` propagation, singleton scope reuse, `> 1,000`-ID chunked `IN` queries, `PRAGMA table_info` caching + collapsed MMP scans, batched cluster refresh/reconciler/bounds queries, and `SportTypeEquipmentLinkManager` `v2` `equipment_id` index parity + `CONFLICT_IGNORE` (`ATT-10093` *G-09*/*G-14*). |
| `1.0.152` | 2026-12-08 | Lane 2 Author (`ATT-10319`, `--as agent1`) | `ATT-10319` | Rebased onto `sprint/2026-12-08_01_Früh` (`9c364163`) and promoted `TST-PRO-151` (`TST-PRO-151.1`–`.4`, `@tst`-linked in `tools/test_auto_gate.py`) to `[Verified]` after `auto_gate.py` (`272/272` Python tests PASS) and `verify_requirement_governance.py` `100%` PASS. |
| `1.0.153` | 2026-12-08 | Lane 2 Author (`ATT-10320`, `--as agent1`) | `ATT-10320` | Refined `[Planned]` `TST-PRO-143` (`TST-PRO-143.1`–`.2`) covering fail-closed `secrets.properties` / `google-services.json` / `release.properties` / `keyStore` validation, linked secondary `git worktree` `0600` hydration + `finally:` cleanup on success & failure, and worktree-safe `develop` + `parallel_sprint_lock.py` runbook checks. |
| `1.0.154` | 2026-12-08 | Lane 2 Author (`ATT-10320`, `--as agent1`) | `ATT-10320` | Promoted `TST-PRO-143` (`TST-PRO-143.1`–`.2`, `@tst`-linked in `tools/test_baseline_manager.py` and `tools/test_jira_util.py`) to `[Verified]` after `85/85` Python unit tests PASS (`26/26` + `59/59`), `check_secrets_hygiene.py` PASS, and `verify_requirement_governance.py` exit `0`. |
| `1.0.151` | 2026-12-08 | Lane 2 Author (`ATT-10319`, `--as agent1`) | `ATT-10319` | Refined `[Planned]` `TST-PRO-151` (`TST-PRO-151.1` & `TST-PRO-151.4`) covering hub-file 1-hop transitive cap (`MAX_ANDROID_SUITES_PER_TICKET = 80`), 100% direct/escalated preservation (including direct `> 80`), same-package -> subpackage -> lexical FQCN priority, `--max-android-suites` / `--no-suite-cap` / `0`, `evidence_summary.json` & gate report telemetry, and `--reuse-junit-xmls` commit-SHA/`HEAD`/`mtime` freshness. |
| `1.0.150` | 2026-12-08 | Lane 1 Author (`ATT-10141`, `--as agent1`) | `ATT-10141` | Promoted `TST-STB-045` (`TST-STB-045.1`–`.4`, `@Tst`-linked across `BANALServiceRepositoryResilienceTest` `14/14`, `BANALServiceRepositoryReceiverCleanupRobolectricTest` `1/1`, `ItpmsSessionCoordinatorResilienceTest` `5/5`, plus `82/82` across 10 adjacent repository & contract suites) to `[Verified]` after `102/102` PASS, `:app:detekt` `0` issues, and `auto_gate.py --write-bundle` PASS (`docs/engineering/test_evidence/tickets/ATT-10141/`). |
| `1.0.149` | 2026-12-08 | Lane 1 Author (`ATT-10141`, `--as agent1`) | `ATT-10141` | Gate 3 (`ATT-10316`) Rev 2 hardening of `[Planned]` `TST-STB-045` (`.1`–`.4`): added superseded-fallback zero-duplicate repeat test, top-of-loop `pendingFilters` retry + no-spin `delay(1000)` test, pre-launch `expectedGen` + `trackLock`-synchronized `clearSparklineBuffers()`/backfill test, `userLocked`/empty-IDs fast-path & `setCachedWheelPosition()` generation-fence tests, and `LifecycleUtils.safeUnregisterReceiver` verification. |
| `1.0.148` | 2026-12-08 | Lane 1 Author (`ATT-10141`, `--as agent1`) | `ATT-10141` | Added `[Planned]` `TST-STB-045` (`TST-STB-045.1`–`.4`) covering `BANALServiceRepository` 1-Hz loop/filter error isolation, atomic/generation-fenced dedup rehydration, `connectionLock` bind/unbind rollback & 6-receiver cleanup, atomic wheel-cache swap & generation guards, Null-Island GPS, sparkline hash-collision immunity + `isFinite()`, Case B `[t0Ms, t1Ms]` altitude drift, off-Main `clearLapEvent()`, and `ItpmsSessionCoordinator` cancellation, post-persist snapshot clearing & `isFinite()` guards (`ATT-10092` *G-01*/*G-04*). |
| `1.0.147` | 2026-12-07 | Lane 2 Author (`ATT-10142`, `--as agent1`) | `ATT-10142` | Promoted `TST-STB-044` (`TST-STB-044.1`–`.4`, `@Tst`-linked across `KnownLocationsRepositoryTest`, `PersistenceSqliteIntegrationTest`, `RoutesRepositorySyncTest`, `RoutesRepositoryActiveNavigationTest`, `ClimbsDatabaseManagerTest`) to `[Verified]` after `123/123` Tier-1 tests PASS across 13 suites, `:app:detekt` `0` issues, `:app:pmdMain` `0` new violations, and `auto_gate.py --write-bundle` PASS. |
| `1.0.146` | 2026-12-07 | Lane 2 Author (`ATT-10142`, `--as agent1`) | `ATT-10142` | Added `[Planned]` `TST-STB-044` (`TST-STB-044.1`–`.4`) covering `KnownLocationsRepository` non-starving DB thread, owned-executor shutdown, cancellation & guarded `mergeLocations`, and `RoutesRepository` multi-page Strava sync + fail-closed orphan pruning, `-1L` insert guard, active-nav/climb cleanup, safe stream JSON + `null` altitude, off-Main `init`/`pruneExpiredRoutes`, injected `ioDispatcher`/`climbsDb`, and serialized `refreshRoutes()` (`ATT-10092` *G-02*/*G-03*). |
| `1.0.145` | 2026-12-07 | Lane 2 Author (`ATT-10143`, `--as agent1`) | `ATT-10143` | Added and promoted `TST-STB-043` (`TST-STB-043.1`–`.4`, `@Tst`-linked across `WorkoutSensorMergeRepositoryTest`, `RaceResultsStoreTest`, `WorkoutDeletionCoordinatorTest`, `EquipmentRepositoryWheelPositionTest`, `EquipmentRepositorySyncTest`, rebased onto `c2d2d1bb`) to `[Verified]` after `auto_gate.py` PASS (`2,483` Android + `15` Python tests, `0` Detekt findings) and Stage 6 Cold Review PASS. |
| `1.0.143` | 2026-12-07 | Lane 3 Author (`ATT-10162`, `--as agent1`) | `ATT-10162` | Updated `[Verified]` `TST-PRO-143` (`TST-PRO-143.1`–`.4`) for Option A local signed AAB staging (`stage-beta-bundle`, `verify_bundle_signature`, `~/.cache/att_beta_bundles/` + `latest` symlink), `pack-sprint` eligibility without premature `human-execution`, retired `android-weekly-beta.yml`, and Option B governance parity. |
| `1.0.142` | 2026-12-07 | Lane 2 Author (`ATT-10144`, `--as agent1`) | `ATT-10144` | Promoted `TST-STB-042` (`TST-STB-042.1`–`.4`, `@Tst`-linked) to `[Verified]` after `73/73` targeted unit tests PASS across `12` suites (`BatchMetadataLoaderTest` `6/6`, `WorkoutCropExtremaRecomputerTest` `11/11`, `WorkoutPauseRepositoryTest` `5/5`, `WorkoutPauseRecorderTest` `5/5`, `WorkoutSummariesPauseMigrationTest` `6/6`, `WorkoutDataMappingSymmetryTest` `12/12`, `WorkoutDataMapperLocationTest` `5/5`, `WorkoutPauseModelsAndDetectorTest` `5/5`, `WorkoutPauseStatisticsTest` `6/6`, `WorkoutPauseMapUiTest` `9/9`, `RadarLightControllerTest` `2/2`, `RadarSnoozeControllerTest` `1/1`), `0` new compiler warnings, and `verify_requirement_governance.py` exit `0`. |
| `1.0.141` | 2026-12-07 | Lane 2 Author (`ATT-10144`, `--as agent1`) | `ATT-10144` | Added `[Planned]` `TST-STB-042` (`TST-STB-042.1`–`.4`) covering `BatchMetadataLoader` 9-map single/batch parity & `> 999` SQLite chunking & `Infinity`/`NaN`/`CancellationException` guards, `WorkoutCropExtremaRecomputer` Null-Island/non-finite stream filtering, `WorkoutPauseRepository` 6-column projection + `isFinite()`, and `WorkoutPauseStore.closePause` persisted `START_TIME_MS` duration integrity (`ATT-10092` *G-08*). |
| `1.0.139` | 2026-12-07 | Lane 3 Author (`ATT-10123`, `--as agent1`) | `ATT-10123` | Added `[Planned]` `TST-PRO-154` (`TST-PRO-154.1`–`.4`) covering non-fail-fast governance/allowlist error aggregation, `--weekly` ISO-week base resolution & fallback, working-tree `### REQ-` heading attribution >3 lines below heading, and KW49 unbumped REQ Change History verification (`C49-01`/`C49-02`). |
| `1.0.140` | 2026-12-07 | Lane 3 Author (`ATT-10123`, `--as agent1`) | `ATT-10123` | Promoted `TST-PRO-154` (`TST-PRO-154.1`–`.4`, `@tst`-linked in `tools/test_verify_requirement_governance.py`) to `[Verified]` (`204/204` PASS across `test_verify_requirement_governance.py` + `test_jira_util.py`). |
| `1.0.138` | 2026-12-07 | Lane 2 Author (`ATT-10124`, `--as agent1`) | `ATT-10124` | Promoted `TST-PRO-153` (`TST-PRO-153.1`–`.2`, `@tst`-linked in `tools/test_generate_test_evidence.py`) to `[Verified]` (`18/18` PASS, `0` warnings). |
| `1.0.137` | 2026-12-07 | Lane 2 Author (`ATT-10124`, `--as agent1`) | `ATT-10124` | Added `[Planned]` `TST-PRO-153` (`TST-PRO-153.1`–`.2`) covering weekly dirty-tree rejection, `--allow-dirty-non-baseline` opt-in, commit reachability, rerun provenance, SHA-256 companion manifest hashing/discovery exclusion, and KW48 `INVALID (worker OOM — ATT-9890)` annotation parity (`C49-03`/`C49-12`). |
| `1.0.136` | 2026-12-07 | Lane 3 Author (`ATT-10147`, `--as agent1`) | `ATT-10147` | Promoted `TST-STB-041` (`TST-STB-041.1`–`.4`, `@Tst`-linked) to `[Verified]` after `173/173` targeted JVM/Robolectric Compose/contract tests PASS across `15` suites (`TrackingTabsPageResolverTest` `12/12`, `TrackingTabsFallbackAndPurityUiTest` `2/2`, `TrackingTabsScreenWakeupIsolationTest` `1/1`, `ControlTrackingViewModelTest` `27/27`, `LocationCalibrationBadgeUiTest` `1/1`, `LocationCalibrationBadgeTest` `2/2`, `ZoneGaugeAndPedalBalanceResilienceUiTest` `3/3`, `ZoneGaugeMathTest` `10/10`, `PedalPowerBalanceMathTest` `6/6`, `SensorFieldZoneGaugeTest` `13/13`, `LiveSparklineBufferTest` `13/13`, `LiveSparklineBufferSpanTest` `9/9`, `RadarEdgeOverlayTest` `53/53`, `RadarTopDownVehicleMarkerTest` `7/7`, `ArchitectureConformanceContractTest` `14/14`), `:app:detekt` `0` issues, live `emulator-5554` verification (`0` crashes + `Rule 8.5` PNGs), and `verify_requirement_governance.py` PASS. |
| `1.0.135` | 2026-12-07 | Lane 3 Author (`ATT-10147`, `--as agent1`) | `ATT-10147` | Added `[Planned]` `TST-STB-041` (`TST-STB-041.1`–`.4`) covering `TrackingTabsScreen` snapshot-state composition purity, non-blocking context-safe fallback recovery dialog (`mainActivity == null`), narrow-width & `NaN`/`±Infinity` resilience across `ZoneGaugeBar`/`PedalPowerBalanceBar`/`RadarEdgeOverlay`/`RadarTopDownVehicleMarker`/`LocationCalibrationBadge`, and `LiveSparklineBuffer` non-finite rejection + deadlock-free `transferFrom()` (`ATT-10091` *G-01*/*G-02*). |
| `1.0.133` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Added `[Planned]` `TST-PRO-152` (`TST-PRO-152.1`–`.4`) covering `SYS.1` stakeholder requirements & `STK <-> SYSREQ` traceability, pure black-box `SYS.2` statements + `BP3` analysis, pruned exact bidirectional `SYS <-> SWE` parity + explicit per-prefix tailoring rationale, and `SYS.3` state model, design rationale & contradiction resolution (`C-07`). |
| `1.0.134` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Promoted `TST-PRO-152` (`TST-PRO-152.1`–`.4`, `@Tst`/`@tst`-linked across `SystemLiveTrackingRequirementsContractTest`, `SystemDataExchangeRequirementsContractTest`, `SystemArchitectureDesignContractTest`, `SystemContextContractTest`, `test_verify_requirement_governance.py`, and `test_doc_and_system_contracts.py`) to `[Verified]` after `48/48` Android contract tests + `148/148` Python tests PASS and `verify_requirement_governance.py` exit `0`. |
| `1.0.128` | 2026-12-06 | Lane 3 Author (`ATT-10149`, `--as agent1`) | `ATT-10149` | Added `[Planned]` `TST-STB-040` (`TST-STB-040.1`–`.4`) covering `TrackingViewModel` sparkline unregistration & `_isUiActive` gating/concurrency, `EditSensorFieldViewModel` dialog-scoped cleanup/reset/null-safe `initialConfig`, `TrackingTabsViewModel` pure `combine`/off-Main bell, and `ControlTrackingViewModel` off-Main SQLite/dead-code/force-unwrap elimination (`ATT-10091` *G-04*/*G-06*). |
| `1.0.130` | 2026-12-07 | Lane 3 Author (`ATT-10149`, `--as agent1`) | `ATT-10149` | Promoted `TST-STB-040` (`TST-STB-040.1`–`.4`, `@Tst`-linked) to `[Verified]` after `787/787` targeted unit/Compose/contract tests PASS across `117` suites (`TrackingViewModelLifecycleAndConcurrencyTest` `7/7`, `TrackingTabGridContentLifecycleTest` `4/4`, `UiTrackingSafetyContractTest` `4/4`, `RepositoryUiCleanlinessContractTest` `9/9`, `ProxySensorAndFilterManagerIdKeyTest` `5/5`, `TrackingTabsViewModelLocationTest` `16/16`, `TrackingTabsViewModelTest` `20/20`, `ControlTrackingViewModelTest` `24/24`, `EditSensorFieldViewModelTest` `30/30`, `EditSensorFieldZoneDisplayTest` `6/6`), live `emulator-5554` verification (`0` crashes + `Rule 8.5` PNGs), and `verify_requirement_governance.py` PASS. |
| `1.0.129` | 2026-12-06 | Lane 3 Author (`ATT-10149`, `--as agent1`) | `ATT-10149` | Gate 3 (`ATT-10210`) Rev 2 hardening of `[Planned]` `TST-STB-040` (`.1`–`.4`): added Save + immediate `store.clear()` persistence test, `"Best Sensor"` `deviceName == null` HRV artifact-rate NPE guard test, fresh post-calibration `isCalibrated == true` assertion, and cold-start `emptyList()` non-clobbering assertion. |
| `1.0.124` | 2026-12-06 | Lane 3 Author (`ATT-10125`, `--as agent1`) | `ATT-10125` | Added `[Planned]` `TST-PRO-149` (`TST-PRO-149.1`–`.4`) for `auto_gate` `--skip-tests --advance-jira` closure, `--tier` Jira cross-check, ratcheted Detekt/Lint ceilings, and Android Lint ingress gate (`C49-05` / `C49-09`). |
| `1.0.125` | 2026-12-06 | Lane 3 Author (`ATT-10125`, `--as agent1`) | `ATT-10125` | Promoted `TST-PRO-149` (`TST-PRO-149.1`–`.4`, `@tst`/`@Tst`-linked) to `[Verified]` (`test_auto_gate.py` `39/39`, `test_check_static_analysis_baselines.py` `8/8`, `ReleaseCiAndLintConfigContractTest` PASS, `:app:lintDebug` `0` errors / `128` baselined, `verify_skills.py` `12/12`, `verify_requirement_governance.py` exit `0`). |
| `1.0.54` | 2026-11-22 | Lane 1 Author (`ATT-6035`, `--as agent1`) | `ATT-6035` | Added `[Planned]` `TST-PRO-137` (`TST-PRO-137.1`–`.3`) for geodesic golden values, ViewModel & `ui/util` unification, and calculator/accumulator parity. |
| `1.0.55` | 2026-11-22 | Lane 1 Author (`ATT-6035`, `--as agent1`) | `ATT-6035` | Promoted `TST-PRO-137` (`TST-PRO-137.1`–`.3`) to `[Verified]` (`179/179` targeted tests PASS across 20 suites, `0` warnings, live `emulator-5554` smoke). |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Split oversized `tst_process_stability.md` into compliant sub-shard (<= 4,000 lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`, `REQ-PRO-129.4`). |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Added `[Planned]` `TST-PRO-129` test specifications (`ATT-8203_test_spec.md`). |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Promoted `TST-PRO-129` to `[Implemented]` in Stage 4 (`JavaCoreMigrationStrategyContractTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `tools/test_verify_requirement_governance.py`). |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Promoted `TST-PRO-129` to `[Verified]` after Stage 5 verification (`35/35` Gradle contract tests across 6 suites, `TestLivingDocDirectoryLayout` `4/4` PASS, `28/28` shards `<= 4,000` lines, `TST-PRO-129` evidence `True`, governance `exit 0`). |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Added `[Planned]` `TST-PRO-130` test specifications (`ATT-8202_test_spec.md`: SWE.2 heap/cache/map budgets & bounded `recentHrvThresholdsCache`, Swim/RadarLight/TPMS/Polar PFTP & `IF-SWE-05` parity, full `.ui.*` upward-import ratchet, monolith & governance invariants). |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Promoted `TST-PRO-130` to `[Implemented]` in Stage 4 (`WorkoutRepositoryHrvConsensusTest.kt`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `WorkoutCluster*Test`). |
| `1.0.6` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Promoted `TST-PRO-130` to `[Verified]` after Stage 5 verification (`47/47` targeted contract & component XML suites `242/242` PASS; `DeadCodeEliminationContractTest` `4/5` with pre-existing `EditDeviceDialog.kt` `internal @Preview`; `:app:lintDebug` `0` errors). |
| `1.0.7` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Added `[Planned]` `TST-PRO-131` test specifications (`ATT-8201_test_spec.md`: `21` `SYSREQ-*` & `100%` `SYSREQ->REQ` traceability, `SYS.3` & `system_context.md` sync, Varia UUID & battery reconciliation, `GRANDFATHERED_SYSREQS` removal, Stage 1/2 `SYS.2/SYS.3` skill impact gate). |
| `1.0.8` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Promoted `TST-PRO-131` to `[Implemented]` in Stage 4 (`tools/test_verify_requirement_governance.py` `TestGrandfatheredSysreqsRemoved`, `SystemContextContractTest`, `SystemArchitectureDesignContractTest`, `SystemLiveTrackingRequirementsContractTest`, `SystemDataExchangeRequirementsContractTest`, `SystemRequirementsSpecificationContractTest`, `SystemVerificationProtocolContractTest`). |
| `1.0.9` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Promoted `TST-PRO-131` to `[Verified]` after Stage 5 verification (`13/13` Gradle contract suites `79/79` PASS, `test_hoechstmass_tools.py` `37/37` OK, `TST-PRO-131` verified evidence `True`, `28/28` shards `<= 4,000` lines, governance `exit 0`). |
| `1.0.10` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Refined `TST-PRO-074` (`[Planned]`, `TST-PRO-074.1`–`.5`) covering `ERROR: Gate violated:` blocking, `category_3_code_tags_without_spec` / `category_4_tsts_not_cited_back` keys, subprocess non-zero JSON parsing, and `V5.0.0__273` tag normalization + JUnit archive lookup. |
| `1.0.11` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Promoted `TST-PRO-074` to `[Implemented]` in Stage 4 (`tools/test_generate_release_verification_summary.py` `22/22` OK, `ReleaseManagerSystemEvidenceContractTest` `4/4` PASS). |
| `1.0.12` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Promoted `TST-PRO-074` to `[Verified]` after Stage 5 verification (`tools.test_generate_release_verification_summary` `22/22` OK, `ReleaseManagerSystemEvidenceContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.13` | 2026-11-18 | AI Agent (`ATT-8875`) | `ATT-8875` | Refined `TST-PRO-100` (`[Planned]`, `TST-PRO-100.1`) adding `sys.modules["generate_test_evidence"]` collision isolation test and Höchstmaß `skip_kover` / `--no-kover` mirror parity test. |
| `1.0.14` | 2026-11-18 | AI Agent (`ATT-8875`) | `ATT-8875` | Promoted `TST-PRO-100` to `[Implemented]` in Stage 4 (`tools.test_jira_accounts` `exit 0`, `tools/hoechstmass/tools` `62/62` OK, `HoechstmassToolingContractTest` PASS). |
| `1.0.15` | 2026-11-18 | AI Agent (`ATT-8875`) | `ATT-8875` | Promoted `TST-PRO-100` to `[Verified]` after Stage 5 verification (`tools.test_jira_accounts` `102/102` OK, `tools/hoechstmass/tools` `62/62` OK, `tools.test_generate_test_evidence` `8/8` OK, `HoechstmassToolingContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.16` | 2026-11-18 | AI Agent (`ATT-8876`) | `ATT-8876` | Refined `TST-PRO-108` (`[Planned]`, `TST-PRO-108.3`) adding cross-directory `sys.modules["parallel_sprint_lock"]` poisoning isolation test and Höchstmaß `parallel_sprint_lock.py` trailer parity test. |
| `1.0.17` | 2026-11-18 | AI Agent (`ATT-8876`) | `ATT-8876` | Promoted `TST-PRO-108` to `[Implemented]` in Stage 4 (`tools.test_jira_accounts`, `tools.test_flock_serialization`, `tools.test_jira_datacenter`, `tools/hoechstmass/tools`, `HoechstmassToolingContractTest`). |
| `1.0.18` | 2026-11-18 | AI Agent (`ATT-8876`) | `ATT-8876` | Promoted `TST-PRO-108` to `[Verified]` after Stage 5 verification (`136/136` root suites OK, `63/63` Hoechstmass OK, `78/78` poisoned-cache cross-dir OK, `HoechstmassToolingContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.19` | 2026-11-18 | AI Agent (`ATT-8198`) | `ATT-8198` | Added `[Planned]` `TST-PRO-132` test specifications (`ATT-8198_test_spec.md`: `189`-entry `(?:^\|/)ui/` `*Kt` reflection ratchet across `trainingtracker/ui/` + `banalservice/ui/`, `build/` & non-`*Kt` reflection guard preservation, `docs/coding_standards.md` §5.4 + Stage 4/5 skill parity, and `RadarSettingsSectionTest` Robolectric `createComposeRule()` remediation). |
| `1.0.20` | 2026-11-18 | AI Agent (`ATT-8198`) | `ATT-8198` | Promoted `TST-PRO-132` to `[Implemented]` in Stage 4 (`UiReflectionOnlyTestAuditContractTest.kt`, `app/ui-reflection-baseline.txt`, `docs/coding_standards.md` v`1.0.1`, Stage 4/5 `SKILL.md`s, `RadarSettingsSectionTest.kt`). |
| `1.0.21` | 2026-11-18 | AI Agent (`ATT-8198`) | `ATT-8198` | Promoted `TST-PRO-132` to `[Verified]` after Stage 5 verification (`UiReflectionOnlyTestAuditContractTest` `4/4`, `SourceTextReadingAuditContractTest` `4/4`, `AspiceSweAuditContractTest` `13/13`, `AndroidViewModelReflectionContractTest` `2/2`, `RadarSettingsSectionTest` `8/8`, governance `exit 0`). |
| `1.0.22` | 2026-11-18 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Added `[Planned]` `TST-STB-020` (`TST-STB-020.1`–`TST-STB-020.4`: 1-Hz zero-broadcast/zero-cloning + discrete edges, `PeriodsRepository` `!finished` guard, `AthleteProfileViewModel` / `KnownLocationsViewModel` filtering & relaxed-mock updates, 3,600-tick OOM-churn & LoC/contract verification). |
| `1.0.23` | 2026-11-18 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Promoted `TST-STB-020` to `[Implemented]` in Stage 4 (`LiveWorkoutBroadcastTrackerTest.kt`, `TrackerServiceStateMachineCharacterisationTest.kt`, `PeriodsRepositorySyncTest.kt`, `AthleteProfileViewModelCardioPowerTest.kt`, `KnownLocationsViewModelTest.kt`). |
| `1.0.24` | 2026-11-19 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Stage 4 Bounce 1/3 heal: updated `AthleteProfileViewModel.kt` deprecation cleanup (`getShortName`) and reset `TST-STB-020` to `[Implemented]` pending Stage 5 re-verification. |
| `1.0.25` | 2026-11-19 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Promoted `TST-STB-020` (`TST-STB-020.1`–`TST-STB-020.4`) to `[Verified]` after Stage 5 Bounce 1 verification (`470/470` `--rerun-tasks` across `74` suites, `0` compiler warnings, live `emulator-5554` smoke; `ATT-8999_walkthrough.md`). |
| `1.0.26` | 2026-11-19 | AI Agent (`ATT-9018`, `--as agent1`) | `ATT-9018` | Added `[Planned]` `TST-STB-021` (`TST-STB-021.1`–`TST-STB-021.4`: zero-split lazy `Climbs.db` dedup & curved ellipse slack, `LiveClimbsRepository` list sharing, bulk deferral + zero duplicate `reloadWorkoutData` + `200+`-workout heap test, `ThreadLocal` `DateFormat` & LoC/layering contracts). |
| `1.0.27` | 2026-11-19 | AI Agent (`ATT-9018`, `--as agent1`) | `ATT-9018` | Promoted `TST-STB-021` (`TST-STB-021.1`–`TST-STB-021.4`) to `[Implemented]` in Stage 4 (`ClimbsDatabaseManagerTest`, `ClimbDetectorTest`, `LiveClimbsRepositoryTest`, `WorkoutHistoricalClimbBackfillTest`, `TcxImportPeriodAndClusterIntegrationTest`, `StravaBulkExportImporterTest`, `BackupRestoreViewModelFitTest`, `AutoImportManagerTest`, `DevicesDatabaseManagerLastActiveTest`). |
| `1.0.28` | 2026-11-19 | AI Agent (`ATT-9018`, `--as agent1`) | `ATT-9018` | Promoted `TST-STB-021` (`TST-STB-021.1`–`TST-STB-021.4`) to `[Verified]` after Stage 4 (`105` suites / `517/517`) & Gate 4 (`14` suites / `110/110`, `0` warnings) verification (`ATT-9018_walkthrough.md`). |
| `1.0.29` | 2026-11-19 | Lane A Flash (`ATT-8199`, `--as agent1`) | `ATT-8199` | Added `[Planned]` `TST-PRO-133` (`TST-PRO-133.1`–`TST-PRO-133.4`: evasion-resistant scanner tripwire matrix, `RepositoryServiceCleanlinessContractTest` & `SystemContextContractTest` migration, `22` `Recycle` verification/pruning, conditional `'Range'` check, & monotonic baseline ratchet). |
| `1.0.30` | 2026-11-19 | Lane A Flash (`ATT-8199`, `--as agent1`) | `ATT-8199` | Promoted `TST-PRO-133` to `[Implemented]` in Stage 4 (`63/63` targeted contract tests PASS, `6/6` `test_check_static_analysis_baselines.py` OK, `lint-baseline.xml` `216` / `0` `Recycle`). |
| `1.0.31` | 2026-11-19 | Lane A Flash (`ATT-8199`, `--as agent1`) | `ATT-8199` | Promoted `TST-PRO-133` (`TST-PRO-133.1`–`TST-PRO-133.4`) to `[Verified]` in Stage 5 (`ATT-8199_walkthrough.md`, `Rule 7.5` reused Gate 4 evidence). |
| `1.0.32` | 2026-11-19 | Lane A Flash (`ATT-9071`, `--as agent1`) | `ATT-9071` | Added `[Planned]` `TST-PRO-134` (`TST-PRO-134.1`–`TST-PRO-134.5`: merged-only sampling, zero WIP fallback & 0/1-merged handling, SUP.9 non-code exemption + `labels` fetch, `_impl_plan.md` variant, verifier parity). |
| `1.0.33` | 2026-11-19 | Lane A Flash (`ATT-9071`, `--as agent1`) | `ATT-9071` | Promoted `TST-PRO-134` (`TST-PRO-134.1`–`TST-PRO-134.5`) to `[Implemented]` in Stage 4 (`tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`). |
| `1.0.34` | 2026-11-19 | Lane A Flash (`ATT-9071`, `--as agent1`) | `ATT-9071` | Promoted `TST-PRO-134` (`TST-PRO-134.1`–`TST-PRO-134.5`) to `[Verified]` in Stage 5 with exact test class/method citations (`ATT-9071_walkthrough.md`, `Rule 7.5` reused Gate 4 evidence). |
| `1.0.35` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Added `[Planned]` `TST-PRO-135` (`TST-PRO-135.1`–`TST-PRO-135.5`: serial Multi-OS & 9-language mocked sweep + `finally` cleanup, `66020DLCR002FL` physical-phone refusal + logcat/bounds checks, `ALLOWED_ENGINEERING_ENTRIES` + `cm_plan.md`, weekly 3-pillar `ensure_weekly_reviews` + `qa_plan`/`release-manager` gate, `:app:compileDebugAndroidTestKotlin`). |
| `1.0.36` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Promoted `TST-PRO-135` (`TST-PRO-135.1`–`TST-PRO-135.5`) to `[Implemented]` in Stage 4 (`tools/test_run_multi_os_emulator_sweep.py` `2/2`, `tools/test_jira_accounts.py` `111/111`, `tools/test_verify_requirement_governance.py -k tst_pro_135` `1/1`, `verify_skills.py` `11/11`, `:app:compileDebugAndroidTestKotlin` BUILD SUCCESSFUL). |
| `1.0.37` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Promoted `TST-PRO-135` (`TST-PRO-135.1`–`TST-PRO-135.5`) to `[Verified]` in Stage 5 with verbatim test citations (`ATT-8222_walkthrough.md`, `Rule 7.5` reused Gate 4 evidence at SHA `de14d362`). |
| `1.0.38` | 2026-11-20 | Lane C Flash (`ATT-9179`, `--as agent1`) | `ATT-9179` | Set `TST-PRO-132` (`TST-PRO-132.1`) to `[Planned]` for `ATT-9179`: ratchet `app/ui-reflection-baseline.txt` and `LEGACY_BASELINE_CEILING` `189 -> 188` (`trainingtracker/ui/` `178 -> 177`) upon migrating `ElevationProfileGradeColorTest.kt` to `createComposeRule()`. |
| `1.0.39` | 2026-11-20 | Lane C Flash (`ATT-9179`, `--as agent1`) | `ATT-9179` | Promoted `TST-PRO-132` to `[Verified]` in Stage 5 with verbatim test evidence (`ATT-9179_walkthrough.md`, `Rule 7.5` Gate 4 `ATT-9342` @ `10bde5ec`, `24/24 PASS` across 5 suites). |
| `1.0.40` | 2026-11-20 | Lane C Flash (`ATT-9319`, `--as agent1`) | `ATT-9319` | Set `TST-PRO-135` (`TST-PRO-135.1`, `.2`, `.5`) to `[Planned]` for `ATT-9319`: added `--test-apk`, fail-closed `adb install` / `am instrument` / launcher & empty XML / missing PNG assertions, API < 33 `adb root` + `uid=0` + `persist.sys.locale` tests, and `emulator-5554` smoke verification. |
| `1.0.41` | 2026-11-20 | Lane C Flash (`ATT-9319`, `--as agent1`) | `ATT-9319` | Promoted `TST-PRO-135` to `[Verified]` in Stage 5 (`ATT-9319_walkthrough.md`, `Rule 7.5` Gate 4 `ATT-9369` @ `06623b57`): `TestMultiOsEmulatorSweep` `4/4` OK (`test_tst_pro_135_1_serial_multi_os_and_9_locale_sweep_and_cleanup_on_failure`, `test_tst_pro_135_1_api31_locale_fallback_and_non_rootable_error`, `test_tst_pro_135_2_fail_closed_install_instrument_launcher_and_screencap`, `test_tst_pro_135_2_physical_device_refusal_and_logcat_and_bounds_defects`), `530/530` `tools/test_*.py` OK, live `Pixel_5_Android_12` smoke verified. |
| `1.0.42` | 2026-11-20 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Added `[Planned]` `TST-STB-022` (`TST-STB-022.1`–`TST-STB-022.4`: release no-op & headless guard, 30 s CSV + 20-file prune, one-shot `>= 70%` 2-sample `.hprof` + `>= 1 GB` disk + `Throwable` isolation + 2-file prune, backup XML exclusions, rules/skills hygiene & `emulator-5554` smoke). |
| `1.0.43` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Promoted `TST-STB-022` to `[Implemented]` in Stage 4 (`DebugHeapWatchdogTest.kt`, `TrackerServiceHeapWatchdogTest.kt`, `BackupRulesXmlValidationTest.kt`, `tools/test_agent_emulator.py`). |
| `1.0.44` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Promoted `TST-STB-022` (`TST-STB-022.1`–`TST-STB-022.4`) to `[Verified]` in Stage 5 (`ATT-9352_walkthrough.md`, `Rule 7.5` Gate 4 `ATT-9402` @ `7feb5c06`): `41/41` targeted Gradle tests across 7 suites (`DebugHeapWatchdogTest` `7/7`, `TrackerServiceHeapWatchdogTest` `2/2`, `TrackerServiceStateMachineCharacterisationTest` `8/8`, `BackupRulesXmlValidationTest` `4/4`, `ArchitectureConformanceContractTest` `11/11`, `DetailedDesignParityContractTest` `3/3`, `SourceTextReadingAuditContractTest` `6/6`), `11/11` `verify_skills.py`, `21/21` `test_agent_emulator.py`, `4/4` linters, governance `exit 0`. |
| `1.0.45` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Stage 6 Bounce 1/3 heal: added `DebugHeapWatchdogTest.onTickBanalService_queriesActiveDevicesOnlyOncePer30Seconds` (`TST-STB-022.2`); reset `TST-STB-022` to `[Implemented]` pending Stage 5 re-verification. |
| `1.0.46` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Promoted `TST-STB-022` (`TST-STB-022.1`–`TST-STB-022.4`) to `[Verified]` in Stage 5 Bounce 1 (`ATT-9352_walkthrough.md`, `Rule 7.5` Gate 4 Bounce 1 `ATT-9404` @ `c4035319`): `21/21` targeted Gradle tests (`DebugHeapWatchdogTest` `8/8` incl. `onTickBanalService_queriesActiveDevicesOnlyOncePer30Seconds`, `TrackerServiceHeapWatchdogTest` `2/2`, `ArchitectureConformanceContractTest` `11/11`) plus unchanged `7feb5c06` suites (`TrackerServiceStateMachineCharacterisationTest` `8/8`, `BackupRulesXmlValidationTest` `4/4`, `DetailedDesignParityContractTest` `3/3`, `SourceTextReadingAuditContractTest` `6/6`), `11/11` `verify_skills.py`, `21/21` `test_agent_emulator.py`, `4/4` linters, governance `exit 0`. |
| `1.0.47` | 2026-11-21 | Lane A Neon (`ATT-9343`, `--as agent1`) | `ATT-9343` | Added and verified `TST-STB-023` (`TST-STB-023.1`–`TST-STB-023.4`, `141/141` PASS across 11 suites incl. `PolarDualImuBoundedHeapStressTest` @ `344ad639`, Stage 6 PASS). |
| `1.0.48` | 2026-11-21 | Lane C Flash (`ATT-9244`, `--as agent1`) | `ATT-9244` | Added and verified `TST-STB-024` (`TST-STB-024.1`–`TST-STB-024.4`, `PebbleServiceLifecycleTest` + `PebbleDatabaseManagerTest`, `23/23` PASS @ `146eb843`, Stage 6 PASS). |
| `1.0.49` | 2026-11-21 | Lane A Neon (`ATT-9344`, `--as agent1`) | `ATT-9344` | Added and verified `TST-STB-025` (`TST-STB-025.1`–`TST-STB-025.4`, `130/130` PASS across 18 suites @ `a98d0157`, live `am crash` recovery verified on `emulator-5554`, Stage 6 PASS). |
| `1.0.50` | 2026-11-21 | Lane 2 Author (`ATT-6176`, `--as agent1`) | `ATT-6176` | Added `[Planned]` `TST-STB-026` (`TST-STB-026.1`..`TST-STB-026.3`) for `REQ-STB-026` verifying `ANTBikePowerDevice.onNewCalculatedWheelSpeed` null early-return, standstill `null` pace + `SPEED_THRESHOLD = 8` decay, finite positive pace, and `ArchitectureConformanceContractTest` parity. |
| `1.0.51` | 2026-11-21 | Lane 2 Author (`ATT-6176`, `--as agent1`) | `ATT-6176` | Promoted `TST-STB-026` to `[Implemented]` in Stage 4 (`ANTBikePowerDeviceTest`: `testANTBikePower_nullCalculatedWheelSpeed_returnsWithoutCreatingSensorsOrMutatingDb`, `testANTBikePower_initialZeroWheelSpeed_setsZeroSpeedAndNullPace`, `testANTBikePower_positiveWheelSpeed_computesMetersPerSecondAndFinitePace`, `testANTBikePower_zeroWheelSpeedAfterMotion_decaysPaceToNullAtThreshold`). |
| `1.0.52` | 2026-11-21 | Lane 2 Author (`ATT-6176`, `--as agent1`) | `ATT-6176` | Promoted `TST-STB-026` to `[Verified]` in Stage 5 (`Rule 7.5` doc-only fast path reusing Gate 4 `ATT-9566` @ `8d76a1f4`: `21/21` targeted Gradle tests PASS [`ANTBikePowerDeviceTest` `10/10`, `ArchitectureConformanceContractTest` `11/11`], `4/4` linters PASS; `ATT-6176_walkthrough.md`). |
| `1.0.53` | 2026-11-22 | Lane 2 Author (`ATT-9567`, `--as agent1`) | `ATT-9567` | Added `[Verified]` `TST-PRO-136` (`TST-PRO-136.1`–`.3`: Weekly Full Test Suite 4th pillar, overdue-first Jira deduplication, and unified `days_threshold=6` unit tests) and aligned `TST-PRO-095`, `TST-PRO-096`, and `TST-PRO-135.4` to the 6-day cadence. |
| `1.0.56` | 2026-11-22 | Lane 1 Author (`ATT-9498`, `--as agent1`) | `ATT-9498` | Added `[Planned]` `TST-PRO-138` (`TST-PRO-138.1`, strictly symmetric `REQ-PRO-138`, `N/A - Python tooling only`) verifying `tools/baseline_manager.py` surfaces latest `FAIL`/unknown emulator sweeps as `Open Release Deviations` and clears them on newer `PASS` sweeps. |
| `1.0.57` | 2026-11-22 | Lane 1 Author (`ATT-9498`, `--as agent1`) | `ATT-9498` | Promoted `TST-PRO-138` (`TST-PRO-138.1`) to `[Verified]` with verbatim `tools/test_baseline_manager.py` citations (`7/7` PASS, `47/47` total Python tooling tests PASS, governance `exit 0`). |
| `1.0.58` | 2026-11-23 | Sprint Coordinator (`ATT-9648`) | `ATT-9648` | Tier-2 evidence grounding: updated `TST-STB-024` citation to `LegacyPackageDecommissioningTest.kt` following Pebble subsystem decommissioning (`ATT-8130`, `TST-PRO-101`). |
| `1.0.60` | 2026-11-26 | Lane 2 Author (`ATT-9743`, `--as agent1`) | `ATT-9743` | Updated `TST-PRO-135.5` Weekly 9-Language Emulator Sweep Protocol to mandate scrolling scrollable screens (`MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc.) when inspecting `de`/`pl`/`es`/`fr`/`pt` so below-the-fold chip/button rows and mid-word orphan breaks are caught. |
| `1.0.61` | 2026-11-26 | Lane 1 Author (`ATT-9734`, `--as agent1`) | `ATT-9734` | Added `[Planned]` `TST-STB-027` (`TST-STB-027.1`–`.5`) verifying quantized map zoom isolation, decoration memoization, in-place user-location marker updates, `onTrimMemory`/`onLowMemory` tile & marker cache eviction, `ObserveLiveSegmentWakeup` Compose isolation, and sawtooth `DebugHeapWatchdog` `.hprof` capture. |
| `1.0.62` | 2026-11-26 | Lane 1 Author (`ATT-9734`, `--as agent1`) | `ATT-9734` | Promoted `TST-STB-027` (`TST-STB-027.1`–`.5`) to `[Verified]` (`69/69` PASS across 13 suites: `MapMemoryChurnAndZoomIsolationTest` `4/4`, `MapMemoryTrimHelperTest` `3/3`, `MapsforgeOfflineTileProviderTest` `11/11`, `TrackingTabsScreenWakeupIsolationTest` `1/1`, `DebugHeapWatchdogTest` `10/10`, 5 adjacent map/radar suites `19/19`, 3 contract suites `21/21`, live `emulator-5554` smoke + SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9734/`). |
| `1.0.63` | 2026-11-26 | Lane 1 Author (`ATT-9734`, `--as agent1`) | `ATT-9734` | Stage 6 Bounce 1/5 heal: made `MapsforgeOfflineTileProvider.trimMemory()` non-blocking (`tileCache.evictAll()` + `stateLock.writeLock().tryLock()`) and `OfflineMapTileProviderManager.trimMemory()` lock-free (`@Volatile providerInstance`), added non-blocking read-lock contention test (`MapsforgeOfflineTileProviderTest` `12/12`, `70/70` total), and removed non-existent test-file citation (`Rule 8.7`). |
| `1.0.64` | 2026-11-27 | Lane 1 Author (`ATT-9795`, `--as agent1`) | `ATT-9795` | Updated and verified `TST-SIM-003` (`72/72` `tools/test_replay_workout.py`, `9/9` `tools/test_ble_radar_simulator.py`) covering legacy `6a4e3202` write/notify, RearVue 820 `6a4e2f11`/`6a4e2f14`, `0x2A24` hardware profiles (`rtl515`, `rtl516`, `rearvue820`, `rvr315`), bidirectional simulator push, PyQt6 thread-safe visual light display & log, and headless CLI light-event logging. |
| `1.0.65` | 2026-11-27 | Lane 3 Author (`ATT-9800`, `--as agent1`) | `ATT-9800` | Added `[Implemented]` `TST-PRO-139` (`TST-PRO-139.1`–`.3`) covering `close-retro` allow/deny matrix, `Rule 3.1` preservation, `ensure-retro` bare-title normalization, anchored ceremony detection, and governance/skill alignment. |
| `1.0.66` | 2026-11-27 | Lane 2 Author (`ATT-9495`, `--as agent1`) | `ATT-9495` | Updated `TST-PRO-074.1`/`.4`/`.5` covering case-insensitive `[AWAITING`/`[PENDING` QA sign-off placeholder rejection (`test_collect_sys5_summary_awaiting_and_pending_qa_signoff_blocked`) and `--check-release-gate` validation (`test_check_release_gate_modes`). |
| `1.0.67` | 2026-11-27 | Lane 2 Author (`ATT-9500`, `--as agent1`) | `ATT-9500` | Updated `TST-PRO-119.2` and `TST-PRO-091.1` covering `test_att_9500_resolve_case_insensitive_name_and_sprint_id_evidence`, `test_att_9500_manifest_refuses_failed_governance_and_missing_evidence`, and `TestAtt9500AuditAndMetricsGuards` (`qa_audit`/`cmd_sprint_metrics` detached/behind-HEAD guards, `--repo-root`, and standardized `atrainingtracker.atlassian.net` browse URLs). |
| `1.0.68` | 2026-11-27 | Lane 2 Author (`ATT-9503`, `--as agent1`) | `ATT-9503` | Updated `TST-PRO-089` (Kover global floor `70%`/`50%`) and `TST-PRO-123` (Gradle `:app:pmdMain` + `config/pmd/ruleset.xml` + `app/pmd-baseline.xml` at `62` entries + Detekt burn-down `9,509 -> 9,153`). |
| `1.0.69` | 2026-11-27 | Lane 2 Author (`ATT-9520`, `--as agent1`) | `ATT-9520` | Added and verified `TST-PRO-140` (`TST-PRO-140.1`–`.4`): real-APK `SystemInterfaceIntegrationAndroidTest` `6/6 PASS` on `emulator-5554` (`d4858b88`, `executes_android_app=true`, `logcat_clean=true`), `53/53` Python tests (`test_sys4_apk_integration.py`, `test_doc_and_system_contracts.py`, `test_simulator_self_tests.py`, `test_generate_release_verification_summary.py`), and all 5 `System*ContractTest` suites passing. |
| `1.0.70` | 2026-11-28 | Lane 1 Author (`ATT-9822`, `--as agent1`) | `ATT-9822` | Updated & verified `TST-STB-027.3` (`MapsforgeOfflineTileProviderTest` `15/15 PASS`, `MapMemoryTrimHelperTest` `3/3 PASS`) covering dynamic `memoryClass`-bounded `ByteBoundedTileLruCache` calculation across low/mid/high heaps & `256`/`512` modes plus `512x512` `trimMemory()` eviction. |
| `1.0.71` | 2026-11-28 | Lane 1 Author (`ATT-9810`, `--as agent1`) | `ATT-9810` | Updated & verified `TST-SIM-003` (`tools/test_replay_workout.py` `74/74 PASS`, `tools/test_ble_radar_simulator.py` `9/9 PASS`) covering profile-based `6a4e3204` V2 characteristic and preset gating plus PyQt6 enable/disable widget states across `rtl515`, `rtl516`, `rearvue820`, `rvr315`, and `--no-radar`. |
| `1.0.72` | 2026-11-28 | Lane 3 Author (`ATT-9827`, `--as agent1`) | `ATT-9827` | Added `[Planned]` `TST-STB-028` (`TST-STB-028.1`–`.5`) covering `CleanupMapView` pre-destroy teardown, viewport overlay & direction-arrow culling, bounded climb overview & lazy hydration, inactive/non-map `TrackingViewModel` gating, pre-compiled `TRAILING_VARIANT_REGEX`, LoC ceilings, and live `emulator-5554` smoke. |
| `1.0.73` | 2026-11-28 | Lane 3 Author (`ATT-9827`, `--as agent1`) | `ATT-9827` | Gate 3 Rev 2 hardening on `TST-STB-028.2/.3/.4`: added Null-Island bounds & `key(arrow.position)` pan tests, `minAlt`/`maxAlt` + switchback `ClimbDeduplicator` parity + `lastSegmentIndex = null`/`hydratedClimbId`/`ClimbOnMapScreen` hydration tests, and 3-mode `showElevationProfile` gating tests. |
| `1.0.74` | 2026-11-28 | Lane 3 Author (`ATT-9827`, `--as agent1`) | `ATT-9827` | Promoted `TST-STB-028` (`TST-STB-028.1`–`.5`) to `[Verified]` (`75/75 PASS` across 12 targeted suites: `CleanupMapViewTest` `4/4`, `MapOverlayViewportCullingTest` `5/5`, `MapMemoryChurnAndZoomIsolationTest` `4/4`, `MapPreviewLiteModeTest` `6/6`, `LiveClimbsBoundedOverviewTest` `3/3`, `LiveClimbsRepositoryTest` `20/20`, `ClimbsDatabaseManagerTest` `10/10`, `TrackingViewModelMapLifecycleTest` `1/1`, `TrackingViewModelMapStateTest` `6/6`, `SensorGridMapDecouplingComposeTest` `2/2`, `WorkoutClusterSimilarityMathTest` `1/1`, `ArchitectureConformanceContractTest` `13/13`; `emulator-5554` live verification + SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9827/`). |
| `1.0.75` | 2026-11-28 | Lane 1 Author (`ATT-9846`, `--as agent1`) | `ATT-9846` | Added `[Planned]` `TST-STB-030` (`TST-STB-030.1`–`.3`) covering relaxed MockK `Context` / throwing flow `Dispatchers.Default` isolation, real `filesDir` persistence parity, `@After` singleton teardown across 6 audited suites, and LoC contracts. |
| `1.0.76` | 2026-11-28 | Lane 1 Author (`ATT-9846`, `--as agent1`) | `ATT-9846` | Promoted `TST-STB-030` (`TST-STB-030.1`–`.3`) to `[Verified]` (`143/143 PASS` across 19 targeted suites including `TuningPreferencesDataStoreIsolationTest` `3/3`, `RoutesRepositorySyncTest` `9/9`, `DeviceDataRepositoryEquipmentSyncTest` `8/8`, `PolarH10OfflineControllerTest` `27/27`, `DeviceManagerDiscoveryTest` `5/5`, and all 6 teardown-updated Robolectric suites). |
| `1.0.77` | 2026-11-28 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Added `[Planned]` `TST-STB-029` (`TST-STB-029.1`–`.4`) covering `GoogleMapsAvailabilityGuard` GMS resource probe/caching/concurrency, safe startup `MapsInitializer`, Compose fallback & `onSnapshotError` rendering, 9-language `google_maps_unavailable` parity, and live `emulator-5554` verification. |
| `1.0.78` | 2026-11-28 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Gate 3 (`ATT-9884`) Rev 2 hardening on `TST-STB-029.1`–`.4`: off-main-thread `safeInitialize` non-poisoning, `CleanupMapView.onStart()` catch, `MapUtils.vectorToBitmap` NPE guard, `ManualClusterScreen` non-null `currentLocation`, `LapEditBottomSheet` GPS placeholder vs `NoGpsTrackCard`, `LocationMiniMap`, and added `MainActivityIntentLifecycleTest`, `MainActivityGoogleDriveStartupRecoveryTest`, `ClusterThumbnailPathPreviewDelegationTest`. |
| `1.0.79` | 2026-11-28 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Promoted `TST-STB-029` (`TST-STB-029.1`–`.4`) to `[Verified]` (`96/96 PASS` across 14 targeted suites: `GoogleMapsAvailabilityGuardTest` `11/11`, `GoogleMapsAvailabilityGuardComposeTest` `5/5`, `CleanupMapViewTest` `5/5`, `MapPreviewLiteModeTest` `6/6`, `MainActivityLifecycleTest` `16/16`, `MainActivityIntentLifecycleTest` `10/10`, `MainActivityGoogleDriveStartupRecoveryTest` `3/3`, `PeriodsNavigationFilterTest` `1/1`, `ClusterImperialAndLocaleUiTest` `2/2`, `ClusterThumbnailPathPreviewDelegationTest` `4/4`, `KnownLocationCardComposeUiTest` `4/4`, `ClusterNamingDialogPathPreviewTest` `4/4`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `13/13`; live `emulator-5554` Map smoke + Light/Dark/`de` PNGs + SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9880/`). |
| `1.0.80` | 2026-11-29 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Stage 6 BOUNCE 1/5 healing on `TST-STB-029.1`/`.2`/`.4`: added transient non-`SUCCESS` Play Services / `MapsInitializer` auto-recovery unit tests (`GoogleMapsAvailabilityGuardTest` `12/12 PASS`) and recaptured `ATT-9880_emulator_map.png` during an active replayed workout. |
| `1.0.81` | 2026-11-29 | Lane 3 Author (`ATT-9903`, `--as agent1`) | `ATT-9903` | Added `[Planned]` `TST-STB-031` (`TST-STB-031.1`–`.4`) covering off-main-thread storage pre-warm sequencing, deduplication, generation-fenced cancellation, resilient I/O error recovery, reactive Compose warming-up placeholder & snapshot safety, LoC contracts, and live `emulator-5554` cold-start Map smoke. |
| `1.0.82` | 2026-11-29 | Lane 3 Author (`ATT-9903`, `--as agent1`) | `ATT-9903` | Gate 3 (`ATT-9920`) Rev 2 hardening on `TST-STB-031.1`–`.4`: added `1×` single-probe off-lock assertion, `isGoogleMapsReady` latch sync, silent transient `UNAVAILABLE -> READY` Compose/JVM recovery, `backgroundExecutor = {}` `waitForIdle()` static-placeholder Compose checks, `LapEditBottomSheet` precedence, and inline Robolectric/JVM isolation. |
| `1.0.83` | 2026-11-29 | Lane 3 Author (`ATT-9903`, `--as agent1`) | `ATT-9903` | Promoted `TST-STB-031` (`TST-STB-031.1`–`.4`) to `[Verified]` (`118/118` PASS across 15 targeted suites: `GoogleMapsAvailabilityGuardTest` `19/19`, `GoogleMapsAvailabilityGuardComposeTest` `11/11`, `CleanupMapViewTest` `5/5`, `MapPreviewLiteModeTest` `6/6`, `OfflineRouteCoverageCheckerTest` `12/12`, `OfflineRouteCoverageUiTest` `8/8`, `MainActivityLifecycleTest` `16/16`, `MainActivityIntentLifecycleTest` `10/10`, `MainActivityGoogleDriveStartupRecoveryTest` `3/3`, `PeriodsNavigationFilterTest` `1/1`, `ClusterImperialAndLocaleUiTest` `2/2`, `ClusterThumbnailPathPreviewDelegationTest` `4/4`, `KnownLocationCardComposeUiTest` `4/4`, `ClusterNamingDialogPathPreviewTest` `4/4`, `ArchitectureConformanceContractTest` `13/13`; `:app:pmdMain` clean; live `emulator-5554` cold start + Map PNGs + SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9903/`). |
| `1.0.84` | 2026-11-29 | Lane 3 Author (`ATT-9907`, `--as agent1`) | `ATT-9907` | Added `[Planned]` `TST-STB-032` (`TST-STB-032.1`–`.4`) covering camera validation & Frame-0 `GoogleMapOptions` seeding, per-tab `TrackingViewModel` retention & zero-recomposition isolation, Follow-Me instant `move()` / unchanged-snapshot skip, `CleanupMapView` + Offline OSM parity, and live `emulator-5554` tab-switch verification. |
| `1.0.85` | 2026-11-29 | Lane 3 Author (`ATT-9907`, `--as agent1`) | `ATT-9907` | Promoted `TST-STB-032` (`TST-STB-032.1`–`.4`) to `[Verified]` (`103/103` PASS across 15 targeted suites: `MapCameraPersistenceTest` `8/8`, `CleanupMapViewTest` `5/5`, `MapBehaviorsTest` `6/6`, `FollowMeCameraZoomTest` `8/8`, `FollowMeCameraTargetTest` `10/10`, `FollowMeUnifiedAnchorContractTest` `2/2`, `MapMemoryChurnAndZoomIsolationTest` `4/4`, `ATrainingTrackerMapOfflineModeTest` `4/4`, `GoogleMapsAvailabilityGuardTest` `19/19`, `GoogleMapsAvailabilityGuardComposeTest` `11/11`, `SensorGridMapDecouplingComposeTest` `2/2`, `TrackingViewModelMapStateTest` `6/6`, `TrackingViewModelMapLifecycleTest` `2/2`, `TrackingMapIsolationContractTest` `3/3`, `ArchitectureConformanceContractTest` `13/13`; `0` new Detekt/compiler warnings; live `emulator-5554` before/after tab-switch PNGs inspected via `read_file`). |
| `1.0.86` | 2026-11-29 | Lane 3 Author (`ATT-9893`, `--as agent1`) | `ATT-9893` | Added `[Planned]` `TST-STB-033` (`TST-STB-033.1`–`.4`) covering O(N) complex-phasor/wavetable 1-LSB fidelity & `< 500 ms` speed, lazy/off-main-thread `TrackingTabsViewModel` bell lifecycle & `onCleared()` race safety, async GMS check & `:app:pmdMain`, and API 36 sweep settle/`Status: timeout` + live `Pixel_7_Android_36` verification. |
| `1.0.87` | 2026-11-29 | Lane 3 Author (`ATT-9893`, `--as agent1`) | `ATT-9893` | Gate 3 (`ATT-9932`) Rev 2 hardening on `TST-STB-033.1`–`.3`: added concurrent pre-warm + `triggerBellRing()` duplicate-close & pre-warm error-containment assertions to `TST-STB-033.2`, added `:app:detekt` + 4 adjacent suites (`FullRestoreValidationSecurityTest`, `TrackingTabsViewModelLocationTest`, `TrackingTabsViewModelInteropTest`, `StopTrackingCoachmarkTest`), and aligned isolated GMS coroutine check. |
| `1.0.88` | 2026-11-30 | Lane 3 Author (`ATT-9893`, `--as agent1`) | `ATT-9893` | Promoted `TST-STB-033` (`TST-STB-033.1`–`.4`) to `[Verified]` (`138/138` PASS across 14 targeted suites: `BikeBellAudioSynthesizerTest` `14/14`, `TrackingTabsViewModelTest` `19/19`, `TrackingTabsViewModelLocationTest` `14/14`, `TrackingTabsViewModelInteropTest` `5/5`, `StopTrackingCoachmarkTest` `9/9`, `MainActivityLifecycleTest` `19/19`, `MainActivityIntentLifecycleTest` `10/10`, `MainActivityGoogleDriveStartupRecoveryTest` `3/3`, `PeriodsNavigationFilterTest` `1/1`, `LegacyUiDecommissioningComposeTest` `4/4`, `AntMissingAdapterDialogComposeTest` `4/4`, `BackupImportSecurityTest` `15/15`, `FullRestoreValidationSecurityTest` `8/8`, `ArchitectureConformanceContractTest` `13/13`; `tools/test_run_multi_os_emulator_sweep.py` `9/9` OK; `:app:pmdMain` clean; live `emulator-5554` cold `am start -W` `Status: ok` `6.73s`/`7.87s`, `0` crashes/ANRs, `ATT-9893_cold_start.png` inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9893/`). |
| `1.0.89` | 2026-11-30 | Lane 3 Author (`ATT-9898`, `--as agent1`) | `ATT-9898` | Updated & verified `TST-PRO-125.1` (`tools/test_parallel_sprint_lock.py` `7/7`, `tools/test_flock_serialization.py` `17/17`) and `TST-PRO-117.1` (`tools/test_verify_requirement_governance.py` `112/112`) covering post-squash incremental `:app:compileDebugUnitTestKotlin` smoke check + clean rollback in `--merge-ticket` and ceremony-ticket `app/src/**` rejection in `verify_retro_write_allowlist()`. |
| `1.0.90` | 2026-11-30 | Lane 2 Author (`ATT-9896`, `--as agent1`) | `ATT-9896` | Updated `TST-PRO-117.1`/`.3` for `docs/engineering/metrics/tier_changes.jsonl` allowlist and `--check-ticket-evidence` compact/legacy evidence bundle provenance & existence verification. |
| `1.0.91` | 2026-11-30 | Lane 3 Author (`ATT-9524`, `--as agent1`) | `ATT-9524` | Added `TST-PRO-097.6` (`ATT-9524` / Finding C-10): offline unit verification of `-- Release VX.Y --` cut-line burn-up calculation, `1600×980` Gantt + Burn-Up PNG rendering, weekly retro upload hook, and `RETRO_ALLOWLIST_PATTERNS` allowlisting. |
| `1.0.92` | 2026-11-30 | Lane 3 Author (`ATT-9517`, `--as agent1`) | `ATT-9517` | Updated `TST-PRO-091.1` & `TST-PRO-096.4` (`TestATT9517QaIndependenceAndTierStrings`, `TestATT9517QaAuditCliEnforcement`, `test_scenario_85_att_9517_weekly_qa_sample_and_post_cutoff_role_guard`) covering exclusive `--as qa` enforcement, `qa` blocking on authoring/gates/Stage-6, controlled provenance, KW48 `E-01` tier-aware strings, `weekly_qa_*.md` verifier, and PAM 4.0 `SUP.1.BP1`–`BP7` migration. |
| `1.0.93` | 2026-11-30 | Lane 3 Author (`ATT-9922`, `--as agent1`) | `ATT-9922` | Added `[Planned]` `TST-TST-005` (`TST-TST-005.1`–`.4`) covering Golden E2E workout lifecycle, real Android config-change/background-foreground resilience, deep multi-locale (`de`/`pl`) Compose UI/dialog/detail/landscape layout audit, and repeated 0-flake `connectedDebugAndroidTest` + weekly cadence integration. |
| `1.0.94` | 2026-11-30 | Lane 3 Author (`ATT-9922`, `--as agent1`) | `ATT-9922` | Promoted `TST-TST-005` (`TST-TST-005.1`–`.4`) to `[Verified]` after 2× consecutive `18/18 PASS` (`0` flakes, `0` crashes) `./gradlew :app:connectedDebugAndroidTest` runs on `emulator-5554` (`Pixel_8_Android_15`), `146/146` `tools/test_jira_accounts.py` PASS, `0` Detekt findings, and `Rule 8.5` inspection of 5 authentic `de`/Landscape PNG screenshots. |
| `1.0.95` | 2026-11-30 | Lane 1 Author (`ATT-9516`, `--as agent1`) | `ATT-9516` | Added and verified `TST-PRO-141` (`TST-PRO-141.1`–`.3`, `[Verified]`, `@tst`-linked): `check-release-acceptance` gate, automatic `[Verified]`$\rightarrow$`[Implemented]` REQ/TST revert on PO rejection / major-critical follow-up bug, and visible `NOT PERFORMED` open deviation surfacing. |
| `1.0.96` | 2026-11-30 | Lane 3 Author (`ATT-9942`, `--as agent1`) | `ATT-9942` | Added `[Planned]` `TST-STB-034` (`TST-STB-034.1`–`.4`) covering `LiveWorkoutSession` NaN/Infinity/initial-altitude/Case-A/immutable-snapshot guards, non-paused ECG RR capture/flush/detach/re-attach, `AutoPauseManager` `@Volatile` & lock-free `playTone()`, and `SampleClockSynchronizer` per-future FIFO/rejection & `TrackerService` init-barrier routing. |
| `1.0.97` | 2026-11-30 | Lane 3 Author (`ATT-9942`, `--as agent1`) | `ATT-9942` | Promoted `TST-STB-034` (`TST-STB-034.1`–`.4`) to `[Verified]` (`170/170 PASS` across 15 targeted suites, `:app:pmdMain` `0` issues, `:app:detekt` `0` issues on touched files, live `emulator-5554` Start/Pause/Resume/Stop smoke `0` crashes/ANRs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9942/`). |
| `1.0.98` | 2026-11-30 | Lane 3 Author (`ATT-9941`, `--as agent1`) | `ATT-9941` | Added `[Planned]` `TST-STB-035` (`TST-STB-035.1`–`.3`) covering exact UTF-8 byte-budgeted JSON truncation round-trip, 64-key `errorMap` cap with overflow aggregator, 9-language `formatEmailBody()` localization, `TranslationParityTest`, and `:app:detekt`. |
| `1.0.99` | 2026-11-30 | Lane 3 Author (`ATT-9941`, `--as agent1`) | `ATT-9941` | Promoted `TST-STB-035` (`TST-STB-035.1`–`.3`) to `[Verified]` (`44/44 PASS` across 5 targeted suites: `WorkoutDiagnosticCollectorTest` `10/10`, `WorkoutDiagnosticBottomSheetTest` `5/5`, `PostWorkoutFinalizerTest` `9/9`, `TranslationParityTest` `12/12`, `HardcodedStringsAndUnitsContractTest` `8/8`; `:app:detekt` `0` unbaselined issues; Compose UI screenshot + evidence bundle `docs/engineering/test_evidence/tickets/ATT-9941/`). |
| `1.0.100` | 2026-11-30 | Lane 1 Author (`ATT-9944`, `--as agent1`) | `ATT-9944` | Added `[Planned]` `TST-PRO-142` (`TST-PRO-142.1`–`.4`, `@Tst`-linked): real-SUT export/ERTS/decoupled-summary tests, live `WorkoutRepository.recordLiveSample()` retargeting + dead-member reflection guard, deterministic real-`endWorkout`/`ClockTickSnapshot`/latch/XML-DOM tests, and `tracker.model` cycle-breaking contract checks. |
| `1.0.101` | 2026-11-30 | Lane 3 Author (`ATT-9944`, `--as agent1`) | `ATT-9944` | Promoted `TST-PRO-142` (`TST-PRO-142.1`–`.4`, `@Tst`-linked) to `[Verified]` after targeted unit & architecture contract suites (`0` failures, `0` skipped), `:app:detekt` `0` unbaselined issues, and `:app:pmdMain` `0` new Java issues. |
| `1.0.102` | 2026-11-30 | Lane 1 Author (`ATT-9940`, `--as agent1`) | `ATT-9940` | Added `[Planned]` `TST-STB-036` (`TST-STB-036.1`–`.4`) covering `TrackerService` FGS fallback notification & `START_NOT_STICKY` fatal aborts, `WorkoutPostProcessingService` try-guarded build / locked `stopService()` / `onDestroy()` + `15_000 ms` TTL cleanup, `WorkoutPostProcessingNotificationManager` null-safe `applicationContext`, and atomic receiver rollback / synchronized 24h-bounded `acquireWakeLock()` / `mTrainingApplication` guards. |
| `1.0.103` | 2026-11-30 | Lane 1 Author (`ATT-9940`, `--as agent1`) | `ATT-9940` | Gate 3 (`ATT-9974`) Rev 2 hardening on `TST-STB-036.2`: added negative regression vector verifying delayed `onDestroy()` after failed promotion or `ACTION_STOP` never wipes newer `pendingFgsGeneration = N+1` and verified `pendingFgsTimestampMs` reset + `0`/negative clock TTL expiry. |
| `1.0.104` | 2026-12-01 | Lane 1 Author (`ATT-9940`, `--as agent1`) | `ATT-9940` | Promoted `TST-STB-036` (`TST-STB-036.1`–`.4`) to `[Verified]` (`146/146 PASS` across 14 targeted suites incl. `@Tst("TST-STB-036.*")` methods in `TrackerServiceResilienceTest` `10/10`, `WorkoutPostProcessingServiceTest` `11/11`, `WorkoutPostProcessingNotificationManagerTest` `4/4`; `:app:pmdMain` `0` issues; `:app:detekt` `0` unbaselined issues; live `emulator-5554` Start/FGS smoke `0` crashes/errors + `ATT-9940_emulator_smoke.png` inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9940/`). |
| `1.0.105` | 2026-12-01 | Lane 3 Author (`ATT-9982`, `--as agent1`) | `ATT-9982` | Added `[Planned]` `TST-PRO-143` (`TST-PRO-143.1`–`.4`) covering weekly Play Store Open Testing backlog pillar, `-PbetaVersionName` + `baseline_manager.py` beta helpers, SHA-pinned failure-safe `android-weekly-beta.yml` workflow contract, and ASPICE/Play Console setup governance. |
| `1.0.106` | 2026-12-01 | Lane 3 Author (`ATT-9982`, `--as agent1`) | `ATT-9982` | Gate 3 (`ATT-9984`) Rev 2 hardening on `TST-PRO-143.1`–`.4`: non-deprecated `tracks: beta` + `serviceAccountJsonPlainText`/`releaseFiles`/`mappingFile`, substantive commit filtering, `max(origin_vc, uploaded_vc)` reconciliation, annotated `beta/*` tags via `baseline_manager.py tag`, `(status != "Erledigt" OR summary ~ "<week_label>")` + `tier="tier-a"`, and `jira_comment_posted` closing audit runbook. |
| `1.0.107` | 2026-12-01 | Lane 3 Author (`ATT-9982`, `--as agent1`) | `ATT-9982` | Promoted `TST-PRO-143` (`TST-PRO-143.1`–`.4`, `@Tst`-linked) to `[Verified]` (`ManifestAndBuildConfigContractTest` `9/9`, `ReleaseCiAndLintConfigContractTest` `36/36`, `:app:detekt` clean, live `-PbetaVersionName` validation PASS, `test_baseline_manager.py` `21/21`, `test_jira_accounts.py` `TST-PRO-143.1` PASS, `verify_skills.py` `12/12`, `check_secrets_hygiene.py` PASS, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9982/`). |
| `1.0.108` | 2026-12-01 | Lane 1 Author (`ATT-9939`, `--as agent1`) | `ATT-9939` | Added `[Planned]` `TST-STB-037` (`TST-STB-037.1`–`.5`) covering Stop & Trim anchor survival across `close()`/`onDestroy()`, overlapping stop$\rightarrow$start `TrackerSessionContext` isolation & separated generations, `DiagnosticStage.REHYDRATE` + fail-closed degraded-rehydrate protection, init-failure compensation + `notifyTrackingStarted()` isolation + `WHERE FINISHED = 0` resume filter, and atomic `consumeTrimFeedback()`. |
| `1.0.109` | 2026-12-01 | Lane 1 Author (`ATT-9939`, `--as agent1`) | `ATT-9939` | Gate 3 (`ATT-9976`) Rev 2 alignment: verified 4-arg `endWorkout` override hook preservation (`TrackerServiceFinalizationTest`, `TrackerServiceResilienceTest`), `mLastRrFlushTimeMs` volatile alias (`TrackerServiceRrOpticalIsolationTest`), `LINE_DISTANCE_m MAX` loop+apex non-overwrite (`PostWorkoutFinalizerTest`), and `VehicleDrivingAlertManagerTest:632-634` update. |
| `1.0.110` | 2026-12-01 | Lane 1 Author (`ATT-9939`, `--as agent1`) | `ATT-9939` | Promoted `TST-STB-037` (`TST-STB-037.1`–`.5`) to `[Verified]` (`160/160 PASS` across 16 targeted suites incl. 13 `@Tst("TST-STB-037.*")` methods: `testClosePreservesArmedStopAndTrimAnchorForAsyncEndWorkout`, `testOnDestroyWithVehicleDrivingAlertManager_preservesArmedStopTrimAnchorUntilEndWorkout`, `testOverlappingStopAndStart_isolatesTrackerSessionContextEndToEnd`, `testPauseResumeIntents_incrementLifecycleGenerationWithoutAdvancingSessionGenerationOrPruningTrimAnchor`, `testRehydrateStageRecordsRoundTripsAndResolvesSummaryStageUnderTruncation`, `finalizeLiveSession_degradedRehydratePreservesPersistedStreamsAndExtremaAndBlocksLineDistanceOverwrite`, `finalizeLiveSession_degradedRehydrateFailsClosedWhenPersistedReadsNullOrThrow`, `testRehydrateLiveSessionFailure_recordsRehydrateDiagnosticSetsDegradedFlagsAndSuppressesLiveOverwrites`, `testCreateSamplesTableFailure_compensatesOrphanSummaryByDeleteAndResetsWorkoutId`, `testCreateSamplesTableFailure_whenDeleteFails_persistsInitErrorsAndMarksOrphanFinished`, `testNotifyTrackingStartedThrowing_doesNotAbortInitializedWorkout`, `testGetResumedWorkoutState_filtersStrictlyUnfinishedWorkoutsInRealSqlite`, `testConsumeTrimFeedback_isAtomicUnderConcurrentPublishAndConsume`; `:app:pmdMain` `0` new violations; `:app:detekt` `0` unbaselined issues; live `emulator-5554` Start/FGS smoke `0` crashes + `ATT-9939_emulator_smoke.png` inspected via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9939/`). |
| `1.0.111` | 2026-12-04 | Lane 2 Author (`ATT-10061`, `--as agent1`) | `ATT-10061` | Added `[Verified]` `TST-PRO-144` (`TST-PRO-144.1`–`.3`) covering 6-day overdue detection, configurable 11-subreddit list, ISO-week deduplication, `ATT-2273`/`tier-c`/`rank_top=True` creation, strictly read-only non-goals, 7-pillar `ensure_weekly_reviews()` dispatch, and canonical `docs/engineering/community/` governance parity. |
| `1.0.112` | 2026-12-05 | Lane 1 Author (`ATT-10095`, `--as agent1`) | `ATT-10095` | Updated `[Verified]` `TST-PRO-095` & `TST-PRO-096` (`tools/test_jira_accounts.py`, `tools/test_jira_util.py`) covering 3-tier `UNREVIEWED` $\to$ oldest `AUDITED_GEMINI_ONLY` $\to$ oldest `AUDITED` matrix selection (including tie-breaking and missing-date handling) and quota-verified (`0%`) `AUDITED_GEMINI_ONLY` weekly review & ASPICE cross-audit ticket description templates. |
| `1.0.113` | 2026-12-05 | Lane 3 Author (`ATT-10089`, `--as agent1`) | `ATT-10089` | Updated `[Verified]` `TST-PRO-095`, `TST-PRO-096`, `TST-PRO-135.4`, `TST-PRO-136.1`, `TST-PRO-143.1`, and `TST-PRO-144.1/.2` (`tools/test_jira_accounts.py`, `tools/test_jira_util.py`) with 2/3-day Code Review and 4/5-day remaining 6 weekly pillar boundary tests. |
| `1.0.114` | 2026-12-05 | Lane 1 Author (`ATT-10137`, `--as agent1`) | `ATT-10137` | Added `[Verified]` `TST-PRO-145` (`TST-PRO-145.1`–`.2`, `@tst`-linked in `tools/test_jira_util.py` and `tools/test_jira_accounts.py`) covering 5-day `po_sessions.jsonl` overdue detection (`APPROVED` & `NOT_PERFORMED`), Jira deduplication, `Bereit für PO Abnahme` (`453`) + `human` routing, no auto-digest, and 8-pillar `ensure_weekly_reviews()` dispatch. |
| `1.0.115` | 2026-12-05 | Lane 1 Author (`ATT-10109`, `--as agent1`) | `ATT-10109` | Updated `[Verified]` `TST-PRO-144.2` (`tools/test_jira_util.py`) for Section A (`Subreddit + Title + Date + Direct URL`, `Reddit Discussion / Topic`, `App Solution / Highlight`, `Draft Reply`), Section B (`Source(s)`), and `app/src/main/` Codebase-First Gap Check (`What Already Exists` vs. `What's Missing`) in both report and Jira summary comment. |
| `1.0.116` | 2026-12-05 | Lane 1 Author (`ATT-10107`, `--as agent1`) | `ATT-10107` | Added `[Planned]` `TST-PRO-147` (`TST-PRO-147.1`–`.3`) covering `auto_gate` same-commit `FAIL->PASS` & overridden-XML flake detection, `method_scorecard.py` repeat-offender surfacing, and `Rule 2.7` allowlisting for `docs/engineering/metrics/flake_register.jsonl`. |
| `1.0.117` | 2026-12-06 | Lane 1 Author (`ATT-10107`, `--as agent1`) | `ATT-10107` | Promoted `TST-PRO-147` (`TST-PRO-147.1`–`.3`, `@tst`-linked) to `[Verified]` (`test_auto_gate.py`, `test_method_scorecard.py`, `test_verify_requirement_governance.py`: `182/182` OK; `repositories.*`: `118/118` PASS incl. `WorkoutCropExtremaRecomputerTest` `5/5` `@Tst("TST-WKO-041.3")`; `verify_requirement_governance.py` exit `0`). |
| `1.0.118` | 2026-12-06 | Lane 1 Author (`ATT-10106`, `--as agent1`) | `ATT-10106` | Added `[Planned]` `TST-PRO-148` (`TST-PRO-148.1`–`.3`) covering structured `unittest.TestResult` parsing & SHA-256 `python_junit_summary.json` bundles, weekly baseline Python `@tst(...)` correlation, and legacy `[Verified]` TST ratchet burn-down tracking (`Q49-04`/`Q49-05`). |
| `1.0.119` | 2026-12-06 | Lane 1 Author (`ATT-10106`, `--as agent1`) | `ATT-10106` | Promoted `TST-PRO-148` (`TST-PRO-148.1`–`.3`, `@tst`-linked across `test_auto_gate.py`, `test_generate_test_evidence.py`, `test_verify_requirement_governance.py`, `test_method_scorecard.py`) to `[Verified]` (`64/64` + `139/139` = `203/203` Python tests OK, `32/32` shards `<= 4,000` lines, `check_secrets_hygiene.py` PASS). |
| `1.0.120` | 2026-12-06 | Lane 2 Author (`ATT-10130`, `--as agent1`) | `ATT-10130` | Promoted `TST-PRO-135` (`TST-PRO-135.1`–`.7`, `@Tst`/`@tst`-linked, `C49-11`) to `[Verified]` after passing `Api26To30PermissionBoundaryMatrixTest` (3/3 PASS) and Python suites (`test_agent_emulator.py`, `test_run_multi_os_emulator_sweep.py`, `test_auto_gate.py`, `test_jira_util.py`, `test_verify_requirement_governance.py`). |
| `1.0.121` | 2026-12-06 | Lane 1 Author (`ATT-10154`, `--as agent1`) | `ATT-10154` | Added `[Planned]` `TST-STB-038` (`TST-STB-038.1`–`.5`) covering off-main-thread `EditWorkoutViewModel` & `WorkoutSummariesViewModel`, filter-race guard, `SwimWorkoutAdjustCard` rollback Compose UI test, shared `CoroutineSafety` / `WorkoutRepository` / `TrackOnMapScreen` cancellation & receiver teardown, and demand-driven `PeriodsRepository` sharing (`ATT-10090` *G-03*/*G-04*). |
| `1.0.122` | 2026-12-06 | Lane 1 Author (`ATT-10154`, `--as agent1`) | `ATT-10154` | Gate 3 (`ATT-10164`) Rev 2 hardening of `[Planned]` `TST-STB-038` (`.1`–`.5`): added `ensureSnapshotsLoaded()` / `mutableStateOf` / `collectLatest` tests, `PeriodsViewModelTest` collector & `WhileSubscribed` check, `ArrayDeque` self-echo suppression tests, `WorkoutClimbIngestionCoordinator` delegation & 4 `launch` catch checks, and `SwimWorkoutAdjustCard` `CancellationException` rollback assertion. |
| `1.0.123` | 2026-12-06 | Lane 1 Author (`ATT-10154`, `--as agent1`) | `ATT-10154` | Promoted `TST-STB-038` (`.1`–`.5`, `@Tst`-linked across `EditWorkoutThreadingAndCacheTest`, `WorkoutSummariesViewModelFilterTest`, `SwimWorkoutAdjustCardRollbackUiTest`, `CoroutineSafetyAndCancellationTest`, `PeriodsRepositorySyncTest`, `PeriodsViewModelTest`) to `[Verified]` (`173/173` PASS across 28 targeted suites, `:app:detekt` `0` unbaselined issues, live `emulator-5554` Aftermath & Periods smoke `0` crashes + `Rule 8.5` PNGs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10154/`). |
| `1.0.126` | 2026-12-06 | Lane 1 Author (`ATT-10153`, `--as agent1`) | `ATT-10153` | Added `[Planned]` `TST-STB-039` (`TST-STB-039.1`–`.5`) covering `CropWorkoutViewModel`/`CropWorkoutScreen` reopen reload & `BSportType` preview, `getCropSamplePoints` Null-Island filtering, `§2.4` bipolar crop apex parity, `JSONObject` backup round-trip, and bounded non-finite numerical tests across `TelemetryHistogramCalculator`, `HrvThresholdEstimator`, `HrvZoneComparisonMath`, `HrvThresholdSummaryCard`, `CardioPowerDynamicsCard`, `PeriodBarGraph`, and `AltitudeFormatter`. |
| `1.0.127` | 2026-12-06 | Lane 1 Author (`ATT-10153`, `--as agent1`) | `ATT-10153` | Promoted `TST-STB-039` (`.1`–`.5`, `@Tst`-linked across `CropWorkoutViewModelTest`, `CropWorkoutScreenUiTest`, `WorkoutCropExtremaRecomputerTest`, `TelemetryHistogramCalculatorTest`, `HrvThresholdEstimatorTest`, `HrvThresholdSummaryCardNonFiniteUiTest`, `CardioPowerDynamicsCardTest`, `PeriodBarGraphTest`, `PeriodBarGraphNonFiniteUiTest`) to `[Verified]` (`290/290` PASS across `50` targeted suites, `ArchitectureConformanceContractTest` `14/14`, `DetailedDesignParityContractTest` `3/3`, live `emulator-5554` Aftermath & Periods smoke `0` crashes + `Rule 8.5` PNGs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10153/`). |
| `1.0.128` | 2026-12-07 | Lane 2 Author (`ATT-10241`, `--as agent1`) | `ATT-10241` | Added `[Planned]` `TST-PRO-150` (`TST-PRO-150.1`–`.5`) covering `agent_emulator.py shutdown`, `host_memory_hygiene.py` RSS+swap boundary guard & Master transcript telemetry, `archive_schicht_chats.py` opt-in pruning invariants, and governance/skill/Rule 8.10 contracts. |
| `1.0.129` | 2026-12-07 | Lane 2 Author (`ATT-10241`, `--as agent1`) | `ATT-10241` | Promoted `TST-PRO-150` (`TST-PRO-150.1`–`.5`, `@tst`-linked across `test_host_memory_hygiene.py`, `test_archive_schicht_chats.py`, `test_agent_emulator.py`) to `[Verified]` (`62/62` Python unit tests PASS, `verify_skills.py` `12/12` PASS, `verify_requirement_governance.py` PASS). |
| `1.0.130` | 2026-12-07 | Lane 1 Author (`ATT-9518`, `--as agent1`) | `ATT-9518` | Added `[Planned]` `TST-PRO-151` (`TST-PRO-151.1`–`.3`) for `auto_gate` dependency-based test selection, un-gated/chore-smuggled fix-up refusal in `verify_requirement_governance.py` & `parallel_sprint_lock.py`, and AC 3 gate-yield parity (`C-04`). |
| `1.0.131` | 2026-12-07 | Lane 1 Author (`ATT-9518`, `--as agent1`) | `ATT-9518` | Promoted `TST-PRO-151` (`TST-PRO-151.1`–`.3`, `@tst`-linked across `test_auto_gate.py`, `test_verify_requirement_governance.py`, `test_parallel_sprint_lock.py`) to `[Verified]` after `324/324` Python tests PASS across 7 suites (`181/181` in `test_auto_gate`, `test_parallel_sprint_lock`, `test_jira_util`, `test_sprint_metrics`, `test_method_scorecard`, `test_flock_serialization` + `143/143` in `test_verify_requirement_governance`), `verify_requirement_governance.py` exit `0`, and `auto_gate.py --write-bundle` PASS (`docs/engineering/test_evidence/tickets/ATT-9518/`). |
| `1.0.144` | 2026-12-07 | Lane 3 Author (`ATT-10163`, `--as agent1`) | `ATT-10163` | Updated `TST-PRO-145` (`TST-PRO-145.1`–`.3`, `@tst`-linked across `tools/test_jira_util.py`, `tools/test_jira_accounts.py`, `tools/test_po_weekly_session.py`) to `[Verified]` (`364/364` Python tests PASS across 4 suites, `verify_skills.py` `12/12` PASS). |
| `1.0.145` | 2026-12-09 | Lane 2 Author (`ATT-10350`, `--as agent1`) | `ATT-10350` | Refined `[Planned]` `TST-PRO-150.2`, `.3`, `.5` for always-continue exit `0`, deduplicated top-of-Product-Backlog Jira alerts (`host-memory-hygiene-alert`, `master-transcript-rotation-alert`), fail-open Jira resilience, and resilient `aspice_governance.md` version verification. |
| `1.0.146` | 2026-12-09 | Lane 2 Author (`ATT-10350`, `--as agent1`) | `ATT-10350` | Promoted `TST-PRO-150` (`TST-PRO-150.1`–`.5`, `@tst`-linked across `test_host_memory_hygiene.py`, `test_archive_schicht_chats.py`, `test_agent_emulator.py`) to `[Verified]` (`19/19` `test_host_memory_hygiene.py` + `test_host_hygiene_watchdog.py` PASS, `verify_skills.py` `12/12` PASS, `verify_requirement_governance.py` PASS). |
| `1.0.147` | 2026-12-11 | Lane 3 Author (`ATT-10427`, `--as agent1`) | `ATT-10427` | Updated `[Verified]` `TST-SIM-002` (`TST-SIM-002.7`–`.9`, `@tst`-linked in `tools/test_ble_radar_simulator.py`) covering CLI pairable/encryption flag selection (`['encrypt-notify']` / `['secure-notify']` on V2, `['notify']` on V1), `Adapter1.Pairable`/`PairableTimeout` restore + `JustWorksAgent` (`NoInputNoOutput`) registration/unregistration, and `--reset-bond` MAC normalization + `DoesNotExist` handling (`12/12` PASS). |
| `1.0.195` | 2026-12-13 | Lane 2 Author (`ATT-10515`, `--as agent1`) | `ATT-10515` | Updated and promoted `TST-PRO-129`, `TST-PRO-130`, `TST-PRO-132` (`5/5` PASS), and `TST-PRO-147` (`60/60` `test_auto_gate.py` PASS) to `[Verified]` (`C50-05`/`G50-05`). |
| `1.0.196` | 2026-12-13 | Lane 2 Author (`ATT-10512`, `--as agent1`) | `ATT-10512` | Updated and promoted `TST-PRO-125.1` and `TST-PRO-153` (`.1`, `.3`) to `[Verified]` (`@tst`-linked across `test_generate_test_evidence.py`, `test_auto_gate.py`, `test_verify_requirement_governance.py`, `test_parallel_sprint_lock.py`, and `test_method_scorecard.py`). |
| `1.0.209` | 2026-12-15 | Lane 1 Author (`ATT-10562`, `--as agent1`) | `ATT-10562` | Updated `[Verified]` `TST-PRO-162` adding `TST-PRO-162.5` (`@tst`-linked in `tools/test_jira_util.py`, plus `tools/test_generate_test_evidence.py` and `tools/test_baseline_manager.py`) covering `merge-safety` fast-exit (`exit 0`, zero synthetic files), `daily` execution, `--release` / `--target weekly_*` bypass, and `--force` override. |
| `1.0.210` | 2026-12-15 | Lane 1 Author (`ATT-10561`, `--as agent1`) | `ATT-10561` | Updated `[Verified]` `TST-PRO-147` (`.1`–`.2`, `@tst`-linked in `tools/test_auto_gate.py` and `tools/test_method_scorecard.py`) verifying non-test Gradle wrapper / missing-class diagnostics are never logged to `flake_register.jsonl`, authentic JUnit/unittest tests still record cleanly, and `not_a_flake`/`closed` rows are excluded from open and repeat-offender scorecard counts. |
| `1.0.211` | 2026-12-15 | Lane 1 Author (`ATT-10560`, `--as agent1`) | `ATT-10560` | Updated `[Verified]` `TST-PRO-097` adding `TST-PRO-097.7` (`@tst`-linked in `tools/test_jira_util.py` `TestAtt10560HeldBlockedLaneOccupancy`) covering `human`-assigned and unresolved-`Blocks` held-ticket exclusion from `occupied_lanes`, Parent Epic retention in `active_epics`, resolved/outward-`blocks` counting, and end-to-end `pack_sprint_from_po_queue(..., max_lanes=3)`. |
| `1.0.214` | 2026-12-16 | Lane 1 Author (`ATT-10525`, `--as agent1`) | `ATT-10525` | Updated `[Verified]` `TST-PRO-143.2` (`tools/test_baseline_manager.py`) covering `generate-beta-notes` filtering of `chore(release):`, `chore(ceremony1):`, generic `chore:`/`chore(...):`, `wip:`/`wip(...):`, `ATT-<N>: bump versionCode`, and `Merge` commits while retaining user-facing `ATT-<N>:` commits, deduplication, `<= 500`-char cap, and fallback line. |
| `1.0.215` | 2026-12-16 | Lane 3 Author (`ATT-10447`, `--as agent1`) | `ATT-10447` | Updated `[Verified]` `TST-PRO-161` adding `TST-PRO-161.5` (`@tst`-linked in `tools/test_verify_requirement_governance.py`) covering Wave 4 completion, `LEGACY_MISSING_DESCRIPTION_REQS` removal (`0` exemptions), and full-repository `Q1`–`Q5` activation (`--check-req-quality --all` / default repo-wide mode). |
| `1.0.219` | 2026-12-17 | Lane 3 Author (`ATT-10622`, `--as agent1`) | `ATT-10622` | Added `[Planned]` `TST-STB-054` (`TST-STB-054.1`–`.4`) covering balanced `BANALServiceRepository` ref-counting (`count=5` leak regression), bound-only `START_NOT_STICKY` `BANALService` ownership, immediate `onStop`/background/post-tracking idle teardown, and foreground live-route + rotation continuity. |
| `1.0.220` | 2026-12-17 | Lane 3 Author (`ATT-10622`, `--as agent1`) | `ATT-10622` | Gate 3 (`ATT-10667`) Rev 1 hardening of `[Planned]` `TST-STB-054` (`.1`, `.3`, `.4`): added repository-owned `foregroundHostLeaseActive` rebind-after-background-stop (2a) & cross-epoch HRV `onCleared()` `minCount=1` floor (2b) tests, unconditional `mBanalConnection` `onStop()` unbind + late `onServiceConnected()` rejection, off-Main `ProcessLifecycleOwner` Main-Looper dispatch + `@Volatile detached` fence, normalized route parsing, and synchronous searching-flow reset inside `releaseServiceConnectionLocked`. |
| `1.0.221` | 2026-12-17 | Lane 3 Author (`ATT-10622`, `--as agent1`) | `ATT-10622` | Promoted `TST-STB-054` (`TST-STB-054.1`–`.4`, `@Tst`-linked across `BanalServiceLifecycleCoordinatorTest`, `BANALServiceRepositoryResilienceTest`, `MainActivityLifecycleTest`, `BANALServiceLifecycleTest`, `MorningHrvCheckViewModelTest`, `HrvRampTestViewModelTest`) to `[Verified]` (`179/179` Tier-1 targeted tests PASS across 10 suites, `:app:detekt` `0` unbaselined issues, live `emulator-5554` smoke `14 ms` `onStop -> BANALService.onDestroy()` / `NO_ACTIVE_SERVICES` / `0` crashes, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10622/`). |
| `1.0.222` | 2026-12-19 | Lane 1 Author (`ATT-10651`, `--as agent1`) | `ATT-10651` | Amended `TST-SIM-002` (`.1`, `.4`) and `TST-SIM-003` (`.3`) (`[Planned]`, symmetric with `REQ-SIM-002` `v1.0.127`) for authentic Garmin V2 `byte[1]` threat-class enum (`36/26/23/16/13/4`), `byte[5]`/`byte[6]` physical dimensions, off-corridor phantom preset `'g'`, and `replay_workout.py` authentic V2 payload verification. |
| `1.0.223` | 2026-12-19 | Lane 1 Author (`ATT-10651`, `--as agent1`) | `ATT-10651` | Promoted `TST-SIM-002` & `TST-SIM-003` (symmetric with `REQ-SIM-002` `v1.0.128`) to `[Verified]` following `87/87` Python unittest PASS across `tools/test_ble_radar_simulator.py` and `tools/test_replay_workout.py` (`docs/engineering/test_evidence/tickets/ATT-10651/`). |
| `1.0.224` | 2026-12-20 | Lane 3 Author (`ATT-10655`, `--as agent1`) | `ATT-10655` | Updated `TST-PRO-132.4` description in-place for retired `radar_overlay_clear_mode` selector in `RadarSettingsSectionTest` (`ATT-10655`). |
| `1.0.225` | 2026-12-21 | Lane 3 Author (`ATT-10635`, `--as agent1`) | `ATT-10635` | Added `[Planned]` `TST-STB-055` (`TST-STB-055.1`–`.4`) covering `LauncherIconManager` `appTasks` & external-navigation suppression deferral, enable-before-disable & `COMPONENT_ENABLED_STATE_DEFAULT` no-op ordering, `device_local_permission_state.xml` Auto Backup / `.attbackup` exclusion, guarded Settings launch, and runtime-first fine location flow in `PostWorkoutReliabilityBannerHost`. |
| `1.0.226` | 2026-12-21 | Lane 3 Author (`ATT-10635`, `--as agent1`) | `ATT-10635` | Gate 3 (`ATT-10809`) Rev 1 hardening of `[Planned]` `TST-STB-055`: added chained `onActivityResult -> onResume -> onStop` suppression test, off-Main `appTasks` & `STARTED` re-check + strict-mock / dual-flavor tests, `ContextWrapper` `findActivity()`, and 3-tier battery rollback verification. |
| `1.0.227` | 2026-12-21 | Lane 3 Author (`ATT-10635`, `--as agent1`) | `ATT-10635` | Promoted `TST-STB-055` (`TST-STB-055.1`–`.4`, `@Tst`-linked across `LauncherIconManagerTest`, `MainActivityLifecycleTest`, `BackupRulesXmlValidationTest`, `BackupManagerCredentialExclusionTest`, `BackgroundReliabilityPromptTest`, `ControlTrackingPermissionTest`) to `[Verified]` (`103/103 PASS` across 10 Tier-1 suites, `:app:detekt` `0` unbaselined issues, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10635/`). |
| `1.0.230` | 2026-12-21 | Lane 1 Author (`ATT-10796`, `--as agent1`) | `ATT-10796` | Refined and verified `TST-PRO-074.2` (`[Verified]`, `@tst`-linked in `tools/test_generate_release_verification_summary.py`) covering `testPlayDebugUnitTest/` discovery and fail-closed committed `docs/engineering/test_evidence/` JSON fallback (`<raw_tag>.json`, `<dossier_tag>.json`, latest `weekly_*.json`). |
| `1.0.234` | 2026-12-24 | Lane 3 Author (`ATT-10840`, `--as agent1`) | `ATT-10840` | Added and verified `TST-PRO-173` (`TST-PRO-173.1`, `[Verified]`, `@Tst`/`@tst`-linked in `ReleaseCiAndLintConfigContractTest.kt` and `tools/test_verify_requirement_governance.py`) verifying native Play release APK/AAB globs and fail-fast existence checks in `.github/workflows/android-release.yml`. |
| `1.0.235` | 2026-12-24 | Lane 1 Author (`ATT-10901`, `--as agent1`) | `ATT-10901` | Updated `[Verified]` `TST-PRO-097` adding `TST-PRO-097.8` (`@tst`-linked in `tools/test_jira_util.py` `TestAtt10901PackBarrierSupport`) verifying all 5 `pack-barrier` release-cut fence, active-sprint lock, clean-cut single pull, and post-barrier 3-lane unlock scenarios. |
| `1.0.268` | 2026-12-27 | Lane 1 Author (`ATT-10656`, `--as agent1`) | `ATT-10656` | Amended `TST-PRO-129` (`TST-PRO-129.2` updated for two-tier `1,501..3,000` advisory / `> 3,000` hard LoC governance across all 3 flavor source roots, stdout emission & absent-contract fallback; added `TST-PRO-129.5` for fail-closed anti-semicolon-packing lexical guard incl. Kotlin `${...}` template nesting, staged/unstaged/untracked/renamed git diff scoping & 6-file cleanup regression; Gate 3 `ATT-10979` Rev 1 hardened) to `[Planned]`, symmetric with `REQ-PRO-129` `v1.0.131`. |
| `1.0.274` | 2026-12-28 | Lane 2 Author (`ATT-10285`, `--as agent1`) | `ATT-10285` | Amended and promoted `TST-PRO-132` (`TST-PRO-132.1`–`.2`) to `[Verified]`, symmetric with `REQ-PRO-132` `v1.0.132`, after `19/19 PASS` across `UiReflectionOnlyTestAuditContractTest` (`7/7`), `SourceTextReadingAuditContractTest` (`7/7`), and `StaticTestHygieneContractTest` (`5/5`) (`docs/engineering/test_evidence/tickets/ATT-10285/`). |
| `1.0.278` | 2026-12-28 | Lane 1 Author (`ATT-10977`, `--as agent1`) | `ATT-10977` | Added `[Planned]` `TST-STB-060` (`TST-STB-060.1`–`.4`, symmetric with `REQ-STB-060` `v1.0.152`) covering fail-fast idempotent `onUpgrade`, schema parity & fail-closed `onDowngrade`, explicit WAL + `PRAGMA busy_timeout = 5000` across open & `ATT-289` quiesce/reopen, backfill shared-lock/marker-durability/batch-reopen safety, and TOCTOU/pre-tx DataStore/cross-DB cursor-lock/`ioDispatcher`/static UTC parser/FootPod rollback verification. |
| `1.0.279` | 2026-12-28 | Lane 1 Author (`ATT-10977`, `--as agent1`) | `ATT-10977` | Gate 3 (`ATT-11009`) Rev 2 alignment of `[Planned]` `TST-STB-060.3`–`.4`: added `!db.inTransaction()` `onConfigure` pre-load assertion for `TrackingViewsDbHelper` v18, explicit `<= SEED_BATCH_SIZE` (`500`) chunking assertion for `seedFromSegments`, loop-termination assertion on `doneFile` failure, and skipped `CALIBRATION_FACTOR_CHANGED` broadcast assertion on FootPod rollback. |
| `1.0.280` | 2026-12-28 | Lane 1 Author (`ATT-10977`, `--as agent1`) | `ATT-10977` | Promoted `TST-STB-060` (`TST-STB-060.1`–`.4`, symmetric with `REQ-STB-060` `v1.0.154`, `@Tst`-linked in `DatabaseMigrationWalAndConcurrencyHardeningTest.kt`) to `[Verified]` after `204/204 PASS` across `20` targeted JVM/Robolectric/contract suites (`0` failed, `0` skipped), `:app:detekt` `0` unbaselined issues, `0` new PMD violations on touched Java files, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10977/`. |
| `1.0.281` | 2026-12-28 | Lane 1 Author (`ATT-10978`, `--as agent1`) | `ATT-10978` | Added `[Planned]` `TST-STB-061` (`TST-STB-061.1`–`.3`, symmetric with `REQ-STB-061` `v1.0.155`) covering application-context normalization across `database/` helpers & fail-fast `WorkoutClusterRepository.getInstance(context, scope)`, `CancellationException`/`Error` propagation & `boolean` `LapsDatabaseManager.saveLap`, removal of `@Deprecated sanitizeCorruptedAltitudeWorkouts` & dead `vacuumIfFragmented`, transactional `createNewTable` (`MAX_TABLE_NAME_LENGTH = 64`), and explicit column projections in `getCursorForAllWorkouts*`. |
| `1.0.282` | 2026-12-28 | Lane 1 Author (`ATT-10978`, `--as agent1`) | `ATT-10978` | Promoted `TST-STB-061` (`TST-STB-061.1`–`.3`, symmetric with `REQ-STB-061` `v1.0.156`, `@Tst`-linked in `DatabaseContextExceptionAndHygieneHardeningTest.kt`, corrected `WORKOUT_LIST_COLUMNS` count `35 -> 41`) to `[Verified]` after `220/220 PASS` across `25` targeted JVM/Robolectric/contract suites (`0` failed, `0` skipped), `:app:detekt` `0` unbaselined issues, `check_static_analysis_baselines.py --require-pmd` PASS, Python safety linters PASS, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10978/`. |
| `1.0.283` | 2026-12-29 | Lane 1 Author (`ATT-11015`, `--as agent1`) | `ATT-11015` | Added `[Planned]` `TST-STB-062` (`TST-STB-062.1`–`.3`, symmetric with `REQ-STB-062` `v1.0.157`) verifying non-monolithic short-batch cluster history commits, lock/tx-free polyline decode & scoring, crash-safe `recalculateHistory`, incremental resumability / orphan healing (`clearExistingClusters == false`), and `TrainingApplication` startup short-circuit / exception / null-prefs safety. |
| `1.0.284` | 2026-12-29 | Lane 1 Author (`ATT-11015`, `--as agent1`) | `ATT-11015` | Promoted `TST-STB-062` (`TST-STB-062.1`–`.3`, symmetric with `REQ-STB-062` `v1.0.158`, `@Tst`-linked in `WorkoutClusterMigrationBatchingAndResumabilityTest.kt`) to `[Verified]` after `210/210 PASS` across `32` targeted JVM/Robolectric/contract suites (`0` failed, `0` skipped), `:app:detekt` `0` unbaselined issues, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-11015/`. |
| `1.0.285` | 2026-12-29 | Lane 1 Author (`ATT-11001`, `--as agent1`) | `ATT-11001` | Added `[Planned]` `TST-STB-063` (`TST-STB-063.1`–`.4`, symmetric with `REQ-STB-063` `v1.0.159`) verifying `RoutesRepository` scope handler & uncaught async launch isolation, `FootPodCalibrationSessionCoordinator` managed scope cancellation without orphan scopes, `BANALServiceRepository.bindLocked()` guarded `unbindService` on `bindService(...) == false`, and `TrainingLoadThresholdResolver`/`KnownLocationsRepository` narrowed logged `Exception` guards propagating `CancellationException` and JVM `Error`. |
| `1.0.286` | 2026-12-29 | Lane 1 Author (`ATT-11001`, `--as agent1`) | `ATT-11001` | Promoted `TST-STB-063` (`TST-STB-063.1`–`.4`, symmetric with `REQ-STB-063` `v1.0.160`, `@Tst`-linked in `RepositoriesResidualStabilityHardeningTest.kt`) to `[Verified]` after `84/84 PASS` across `7` targeted JVM/Robolectric/contract suites (`0` failed, `0` skipped), `:app:detekt` `0` unbaselined issues, live `emulator-5554` smoke verification (`ZERO_FATAL_EXCEPTIONS`, inspected `01_emulator_smoke.png`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-11001/`. |
| `1.0.287` | 2026-12-30 | Lane 3 Author (`ATT-10665`, `--as agent1`) | `ATT-10665` | Added `[Planned]` `TST-PRO-190` (`TST-PRO-190.1`–`.4`, symmetric with `REQ-PRO-190` `v1.0.161`) covering async-first `SUP.10` PO oversight, append-only `PO_AWAY` (`PLANNED_ABSENCE`) vacation mode, milestone-scoped `Last-Approved-Baseline` batch stamping (`V*` & `YYYY-KWww`) + `test_baseline_manager.py:2937` header contract fix, and governance/management doc sync. |
| `1.0.288` | 2026-12-30 | Lane 3 Author (`ATT-10665`, `--as agent1`) | `ATT-10665` | Promoted `TST-PRO-190` (`TST-PRO-190.1`–`.4`, symmetric with `REQ-PRO-190` `v1.0.162`, `@tst`-linked across `test_po_weekly_session.py`, `test_baseline_manager.py`, `test_method_scorecard.py`, `test_sprint_metrics.py`, `test_jira_util.py`, `test_verify_requirement_governance.py`) to `[Verified]` after `473/473` Python tests PASS (`0` failed, `0` skipped) and `verify_skills.py` `13/13` PASS. |
| `1.0.289` | 2026-12-30 | Lane 3 Author (`ATT-10410`, `--as agent1`) | `ATT-10410` | Added `[Planned]` `TST-PRO-191` (`TST-PRO-191.1`–`.4`, symmetric with `REQ-PRO-191` `v1.0.163`) verifying `.agents/rules/aspice_governance.md` `<= 15,360 B` budget + ASPICE CL1/CL2 invariants, `docs/engineering/rule_history_archive.md` zero-loss archival (`v1.0.0`–`v1.0.62`), `Rule 8.10` 3-Strikes / `<= 10` scripts / `<= 25,000` LoC cap / `tools/` Testing Policy sync, and 100% Python + Kotlin (`ReleaseCiAndLintConfigContractTest`) + `verify_skills.py` + `verify_requirement_governance.py` regression parity. |
| `1.0.290` | 2026-12-30 | Lane 3 Author (`ATT-10410`, `--as agent1`) | `ATT-10410` | Promoted `TST-PRO-191` (`TST-PRO-191.1`–`.4`, symmetric with `REQ-PRO-191` `v1.0.164`, `@tst`-linked in `tools/test_aspice_swe_audit.py`) to `[Verified]` after `789/789` Python unit tests PASS across all `11` suites (`0` failed, `0` skipped) and `verify_skills.py` `13/13` PASS. |
| `1.0.291` | 2026-12-30 | Lane 3 Author (`ATT-10976`, `--as agent1`) | `ATT-10976` | Added `[Planned]` `TST-STB-064` (`TST-STB-064.1`–`.5`, symmetric with `REQ-STB-064` `v1.0.165`) covering workout finalization status/error propagation & active-ID exclusion (`M-2`), crop NULL/missing baseline rebasing, bind args, non-GPS `LINE_DISTANCE_m` & post-conditions (`M-6`/`G-15`), cache-synchronized dynamic `WorkoutSamples.db` DDL & sorted HRV anchor (`G-03`/`G-08`), checked `-1L` inserts / sentinels / polyline / math guards (`G-06`), and collision-free divider-synced `moveSensorField`, numeric `MAX(CAST(strftime))`, `INNER JOIN` MMP PRs, `EquipmentDbHelper` integrity & DB-first photo deletion (`G-08`). |
| `1.0.292` | 2026-12-30 | Lane 3 Author (`ATT-10976`, `--as agent1`) | `ATT-10976` | Promoted `TST-STB-064` (`TST-STB-064.1`–`.5`, symmetric with `REQ-STB-064` `v1.0.166`, `@Tst`-linked in `DatabaseFinalizationCropAndIntegrityHardeningTest.kt`) to `[Verified]` after `216/216 PASS` across `18` targeted JVM/Robolectric/contract suites (`0` failed, `0` skipped), `:app:detekt` `0` unbaselined issues, `4/4` Python safety linters PASS, `check_static_analysis_baselines.py --require-pmd` PASS, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10976/`. |
| `1.0.293` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Added `[Planned]` `TST-PRO-192` (`TST-PRO-192.1`–`.4`, symmetric with `REQ-PRO-192` `v1.0.167`) verifying 24-file relocation to `device_testing/`, standalone `python3 -m unittest discover -s device_testing -p 'test_*.py'` pass, governance/`auto_gate`/`generate_test_evidence`/`parallel_sprint_lock` `device_testing/` discovery parity, zero stale active references, and `.agents/rules/aspice_governance.md <= 15,360 B`. |
| `1.0.294` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Advanced `TST-PRO-192` (`TST-PRO-192.1`–`.4`, symmetric with `REQ-PRO-192` `v1.0.168`, `@tst`-linked across `device_testing/test_agent_emulator.py`, `tools/test_doc_and_system_contracts.py`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_generate_test_evidence.py`) to `[Implemented]` pending `ATT-11045` Kotlin unblock for `PromoVideoAssetsContractTest`. |
| `1.0.295` | 2026-12-30 | Lane 3 Author (`ATT-10407`, `--as agent1`) | `ATT-10407` | Promoted `TST-PRO-192` (`TST-PRO-192.1`–`.4`, symmetric with `REQ-PRO-192` `v1.0.169`, `@tst`-linked across `device_testing/test_agent_emulator.py`, `tools/test_doc_and_system_contracts.py`, `tools/test_auto_gate.py`, `tools/test_verify_requirement_governance.py`, `tools/test_generate_test_evidence.py`) to `[Verified]` after `215/215` `device_testing/` + `1,050/1,050` `tools/` (`1,265/1,265` Python) tests PASS, `PromoVideoAssetsContractTest` `3/3` PASS + `:app:compilePlayDebugAndroidTestKotlin` PASS, `verify_skills.py` `13/13` PASS, and `auto_gate.py --write-bundle`. |
| `1.0.296` | 2026-12-30 | Lane 1 Author (`ATT-11043`, `--as agent1`) | `ATT-11043` | Added and verified `TST-STB-065` (`TST-STB-065.1`–`.2`, symmetric with `REQ-STB-065` `v1.0.170`, `@Tst`-linked in `DatabaseContextExceptionAndHygieneHardeningTest.kt` & `SportTypeRealSqliteMigrationTest.kt`) after `81/81` Tier-1 targeted/contract tests + `auto_gate.py` PASS (`0` failed, `0` skipped), `:app:detekt` `0`, live `emulator-5554` smoke (`ATT-11043_emulator_smoke.png`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-11043/`. |
| `1.0.297` | 2026-12-30 | Lane 1 Author (`ATT-11029`, `--as agent1`) | `ATT-11029` | Updated `[Verified]` `TST-PRO-125.1` (symmetric with `REQ-PRO-125` `v1.0.133`, `@tst`-linked in `tools/test_parallel_sprint_lock.py` & `tools/test_flock_serialization.py`) covering unchanged-sprint-HEAD fast-path skip, `:app:compilePlayDebugUnitTestKotlin --max-workers=1`, and `900.0s`/`--cmd-timeout`/`ATT_POST_SQUASH_COMPILE_TIMEOUT` precedence + rollback. |
| `1.0.298` | 2027-01-01 | Lane 3 Author (`ATT-11002`, `--as agent1`) | `ATT-11002` | Updated `[Verified]` `TST-PRO-186` (`TST-PRO-186.1`, `TST-PRO-186.3`, symmetric with `REQ-PRO-186` in `req_process_stability_part3.md` `v1.0.197`, `@tst`-linked in `tools/test_jira_util.py` `TestAtt10505WeeklyQaSampleFrame`) verifying numeric issue-type IDs `(10006, 10007, 10008)`, zero bare `Verbesserung` sibling JQL filters across `tools/`, `Verbesserung`/`Improvement`/`10008` inclusion & `issue_type_counts` persistence/brief/CLI output, lossless roundtrip reproducibility, and missing-type warnings (`126/126` `tools/test_jira_util.py` PASS). |
