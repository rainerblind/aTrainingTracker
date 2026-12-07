# Living Requirements: Engineering Process, Stability & Architecture (Part 2 of 3)

**Document ID**: `DOC-REQ-PRO-P2`  
**Version**: 1.0.120  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  

**Domain**: `process_stability_part2`  
**Prefixes**: `ARC`, `BLD`, `BUG`, `INT`, `LIV`, `LOG`, `MAN`, `NFR`, `PRO`, `REG`, `SEC`, `STB`, `STR`, `TOOL`, `TST`  
**Scope**: ASPICE governance, infinite context, crash stability, build architecture, security, and developer tools.  
**Total Requirements**: 122

---

### REQ-PRO-046: Android Lint CI Quality Gate & Baseline Burn-down [Verified]
- **Tests**: `TST-PRO-046`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `.github/workflows/android-branch-build.yml`, `app/build.gradle`, `app/lint-baseline.xml`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Prior to ATT-6173, Android Lint was omitted from continuous integration (`.github/workflows/`), allowing static analysis defects to enter git branches unchecked. Furthermore, `app/lint-baseline.xml` accepted 607 issues, of which >60% (368 entries) referenced deleted legacy classes, obscuring genuine static issues (Finding C-02). Running `./gradlew :app:lintDebug` in CI, uploading report artifacts, ratcheting baseline issues to <= 239 (`issueCount in 0..239`), and enforcing Compose resource and locale rules as errors establishes ASPICE SWE.3 static analysis compliance (ATT-6173, ATT-6728, refining `REQ-BLD-002` and `REQ-PRO-034` under Epic `ATT-6142`):
- **Description**:
  1. *CI Workflow Lint Gating (`REQ-PRO-046.1`, android-branch-build.yml)*:
     • The continuous integration workflow (`.github/workflows/android-branch-build.yml`) SHALL execute `./gradlew :app:lintDebug` on every push and pull request to gate static analysis regressions.
  2. *CI Lint Report Archiving (`REQ-PRO-046.2`)*:
     • The CI workflow SHALL upload HTML and XML lint report artifacts (`app/build/reports/lint-results-debug.*`) via `actions/upload-artifact@v4` so static analysis results are available for triage.
  3. *Build Script Lint Configuration (`REQ-PRO-046.3`, build.gradle)*:
     • `app/build.gradle` `lint { ... }` SHALL specify `abortOnError = true`, `htmlReport = true`, and `xmlReport = true`, while maintaining baseline file linkage and documented suppressions.
  4. *Lint Baseline Pruning & Ratchet (`REQ-PRO-046.4`, lint-baseline.xml)*:
     • `app/lint-baseline.xml` SHALL be pruned of stale references and fixed defects, bounding the total issue count to <= 239 (`issueCount in 0..239`), allowing burn-down to 0 without contract failure (ATT-6728).
  5. *Automated Governance Contract (`REQ-PRO-046.5`, ReleaseCiAndLintConfigContractTest.kt)*:
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL assert that CI workflows execute `lintDebug`, upload lint reports, maintain the baseline issue count within `0..239`, and assert that Compose resource/locale lint rules are not downgraded to warning.
  6. *Compose Resource & Locale Lint Enforcement (`REQ-PRO-046.6`, build.gradle)*:
     • `app/build.gradle` SHALL NOT downgrade `NonObservableLocale` and `LocalContextGetResourceValueCall` to `warning`; Compose screens SHALL resolve resources via `stringResource(...)`, `pluralStringResource(...)`, and `LocalConfiguration.current.locales[0]`, and `SafePainterResource.kt` SHALL guard `id <= 0` defensively.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-046` (*Android Lint CI Quality Gate & Baseline Burn-down*), refining `REQ-BLD-002` (*Release CI Gating*) and `REQ-PRO-034` (*SWE.1/2/4/6 Hardening*). Targets `.github/workflows/android-branch-build.yml`, `app/build.gradle`, `app/lint-baseline.xml`, and `ReleaseCiAndLintConfigContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding C-02 (2026-11-08), ticket ATT-6173 (commit `08a744c1`), and refined in ATT-6728.
  3. *Root Reason for Existing Formulation*: In ATT-6173, the ceiling was set to `546` (a 10% reduction from 607) as an interim milestone, and Compose rules were temporarily set to `warning` pending screen refactoring.
  4. *Preservation of Core Invariants*: Existing lint suppressions (`DuplicatePlatformClasses`, `MissingTranslation`, `Range`) and `TranslationParityTest` in `app/build.gradle` remain strictly intact. Ratcheting to `<= 239` and restoring Compose resource rules to `error` strengthens rather than weakens static analysis gating.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `.github/workflows/android-branch-build.yml`,
  • *When* inspected,
  • *Then* it SHALL contain a step executing `lintDebug` and an artifact upload step for lint reports.
  • *Given* `app/build.gradle`,
  • *When* inspected,
  • *Then* the `lint` block SHALL specify `abortOnError = true`, `htmlReport = true`, and `xmlReport = true`, and SHALL NOT contain `warning 'NonObservableLocale'` or `warning ... 'LocalContextGetResourceValueCall'`.
  • *Given* `app/lint-baseline.xml`,
  • *When* counting `<issue` elements,
  • *Then* the total count SHALL be within `0..239`.
  • *Given* `ReleaseCiAndLintConfigContractTest.kt`,
  • *When* executed as part of the unit test suite,
  • *Then* all lint and CI governance assertions SHALL pass with 100% success.
- **Invariants**: Zero regressions in unit test pass rate; existing build scripts and release workflows remain functional.

### REQ-PRO-047: Detekt Static Analysis & Complexity Governance [Verified]
- **Tests**: `TST-PRO-047`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `build.gradle`, `app/build.gradle`, `config/detekt/detekt.yml`, `app/detekt-baseline.xml`, `.github/workflows/android-branch-build.yml`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE pre-assessment finding C-03 flagged that aTrainingTracker lacks Kotlin AST static code analysis and complexity/size boundaries. Over 15 source files exceed 1,200 lines of code without automated guardrails preventing further degradation. Introducing detekt into continuous integration (`.github/workflows/android-branch-build.yml`) with a curated configuration (`config/detekt/detekt.yml`), an initial baseline (`app/detekt-baseline.xml`), and strict complexity bounds (`LargeClass` <= 800, `LongMethod` <= 60, `CyclomaticComplexMethod` <= 15) enforces ASPICE SWE.3 static verification. Adding official Jetpack Compose exemptions and ratcheting the baseline ceiling down protects idiomatic Compose screens while eliminating hundreds of false positives (ATT-6175, ATT-6729, refining `REQ-PRO-034` under Epic `ATT-6142`):
- **Description**:
  1. *Detekt Gradle Plugin Integration (`REQ-PRO-047.1`)*:
     • Root `build.gradle` and `app/build.gradle` SHALL configure and apply `io.gitlab.arturbosch.detekt:1.23.8` ensuring compatibility with Gradle 9.6.0 and Kotlin 2.4.10.
  2. *Complexity, Style & Jetpack Compose Governance Rules (`REQ-PRO-047.2`)*:
     • `config/detekt/detekt.yml` SHALL configure active complexity and size rules (`LargeClass` threshold <= 800 LOC, `LongMethod` threshold <= 60 LOC, `CyclomaticComplexMethod` threshold <= 15) and official Jetpack Compose exemptions (`FunctionNaming` with `ignoreAnnotated: ['Composable']`, `LongParameterList` with `ignoreAnnotated: ['Composable']`, `UnusedPrivateMember` with `ignoreAnnotated: ['Preview']`, and `MagicNumber` property/annotation/enum exemptions).
  3. *Ratcheted Baseline Debt Ceiling (`REQ-PRO-047.3`)*:
     • `app/detekt-baseline.xml` SHALL isolate legacy complexity debt with an explicit non-increasing ceiling bound (`issueCount <= 9550`), ensuring `./gradlew :app:detekt` passes with 0 unbaselined errors.
  4. *CI Branch Workflow Gating (`REQ-PRO-047.4`)*:
     • Continuous integration workflow (`.github/workflows/android-branch-build.yml`) SHALL execute `./gradlew :app:detekt` and upload HTML/XML reports via `actions/upload-artifact@v4`.
  5. *Automated Governance Contract & Tier 2 Parity (`REQ-PRO-047.5`)*:
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL assert Detekt plugin application, configuration path, Compose exemptions, and baseline ceiling ratcheting (`issueCount <= 9550`); Tier 2 Sprint Integration Gate SHALL enforce `./gradlew :app:lintDebug :app:detekt` pass with 0 unbaselined issues.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-047` (`REQ-PRO-047.1`–`REQ-PRO-047.5`), refining `REQ-PRO-034` (*SWE.1/2/4/6 Hardening*). Targets `build.gradle`, `app/build.gradle`, `config/detekt/detekt.yml`, `app/detekt-baseline.xml`, `.github/workflows/android-branch-build.yml`, and `ReleaseCiAndLintConfigContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding C-03 (2026-11-08), ticket ATT-6175 (`V5.0.0`, Sprint 2026-46.1), and refined in ATT-6729.
  3. *Root Reason for Existing Formulation*: ATT-6175 bootstrapped Detekt with default rules to establish initial CI pipeline execution, deferring domain-specific Jetpack Compose annotation suppressors and baseline ceiling limits.
  4. *Preservation of Core Invariants*: AST complexity limits (`LargeClass <= 800`, `LongMethod <= 60`, `CyclomaticComplexMethod <= 15`) remain active and enforced; non-Compose production code remains strictly governed by standard naming and member usage rules.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `config/detekt/detekt.yml`,
  • *When* inspected,
  • *Then* official Compose exemptions (`FunctionNaming > ignoreAnnotated: ['Composable']`, `LongParameterList > ignoreAnnotated: ['Composable']`, `UnusedPrivateMember > ignoreAnnotated: ['Preview']`, and `MagicNumber` exemptions) SHALL be active.
  • *Given* `app/detekt-baseline.xml`,
  • *When* counting `<ID>` elements,
  • *Then* the count SHALL be strictly bounded to `<= 9550`.
  • *Given* `ReleaseCiAndLintConfigContractTest.kt`,
  • *When* executed as part of the unit test suite,
  • *Then* all Detekt governance assertions (including Compose exemptions and ratcheted baseline ceiling <= 9550) SHALL pass with 100% success.
  • *Given* the codebase,
  • *When* executing `./gradlew :app:detekt`,
  • *Then* it SHALL complete with 0 unbaselined issues and zero build errors.
- **Invariants**: Zero runtime code changes; 100% unit test pass rate; zero build failure on existing source files.

### REQ-PRO-048: Kover Code Coverage Measurement & CI Threshold Gating [Verified]
- **Tests**: `TST-PRO-048`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `build.gradle`, `app/build.gradle`, `.github/workflows/android-branch-build.yml`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE pre-assessment finding C-01 flagged that aTrainingTracker lacks code coverage measurement and threshold enforcement (SWE.4 BP verification criteria). Currently, unit tests execute in CI via `./gradlew :app:testDebugUnitTest`, but neither line nor branch coverage is measured, reported, or gated. Introducing JetBrains Kotlinx Kover into Gradle and CI with an objective baseline threshold and artifact archiving establishes automated coverage verification (ATT-6171, ATT-6730, refining `REQ-PRO-034` under Epic `ATT-6142`):
- **Description**:
  1. *Kover Gradle Plugin Integration (`REQ-PRO-048.1`)*:
     • Root `build.gradle` and `app/build.gradle` SHALL configure and apply `org.jetbrains.kotlinx.kover:0.9.11` ensuring compatibility with Gradle 9.6.0 and Kotlin 2.4.10.
  2. *Report & Verification Configuration (`REQ-PRO-048.2`)*:
     • `app/build.gradle` SHALL configure the Kover DSL for debug unit tests with HTML and XML report generation, class exclusions for generated code (`*BuildConfig*`, `*ComposableSingletons*`, `*.R`, `*.R$*`, `*Manifest*`), and verification threshold rules (`koverVerifyDebug`) enforcing measured baseline coverage boundaries for both line coverage (`CoverageUnit.LINE` $\ge 35\%$) and branch coverage (`CoverageUnit.BRANCH` $\ge 30\%$).
  3. *CI Branch Workflow Gating (`REQ-PRO-048.3`)*:
     • Continuous integration workflow (`.github/workflows/android-branch-build.yml`) SHALL execute Kover report generation and verification tasks (`./gradlew :app:koverXmlReportDebug :app:koverHtmlReportDebug :app:koverVerifyDebug`), and upload coverage reports via `actions/upload-artifact@v4`.
  4. *Automated Governance Contract (`REQ-PRO-048.4`)*:
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL assert Kover plugin application in build scripts, report/verify configuration (including generated class exclusions and explicit line/branch threshold bounds), and CI workflow execution steps.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-048` (`REQ-PRO-048.1`–`REQ-PRO-048.4`), refining `REQ-PRO-034` (*SWE.1/2/4/6 Hardening*). Targets `build.gradle`, `app/build.gradle`, `.github/workflows/android-branch-build.yml`, and `ReleaseCiAndLintConfigContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding C-01 (2026-11-08), ticket ATT-6171 (`V5.0.0`, Sprint 2026-46.1), and refined in ATT-6730.
  3. *Root Reason for Existing Formulation*: ATT-6171 validated the Kover Gradle task graph via `--dry-run` to avoid full test execution overhead during initial plugin bootstrap, leaving `minBound(1)` as an uncalibrated placeholder without branch threshold or complete Android generated exclusions.
  4. *Preservation of Core Invariants*: Calibrating bounds to authentic baseline metrics (35% LINE, 30% BRANCH) activates real SWE.4 gating while guaranteeing zero build disruption on the verified sprint codebase.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `app/build.gradle` excluding `*BuildConfig*`, `*ComposableSingletons*`, `*.R`, `*.R$*`, and `*Manifest*`,
  • *When* `:app:koverXmlReportDebug` executes across the test suite,
  • *Then* authentic project-wide LINE and BRANCH coverage percentages SHALL be recorded and documented.
  • *Given* the measured LINE and BRANCH coverage percentages,
  • *When* `kover.reports.verify` in `app/build.gradle` and `ReleaseCiAndLintConfigContractTest` are evaluated,
  • *Then* `app/build.gradle` SHALL enforce explicit `CoverageUnit.LINE` (minBound 35) and `CoverageUnit.BRANCH` (minBound 30) thresholds strictly exceeding 1%, and `./gradlew :app:koverVerifyDebug` SHALL pass cleanly.
  • *Given* `.github/workflows/android-branch-build.yml`,
  • *When* inspected,
  • *Then* it SHALL contain Kover report/verify steps and artifact upload for coverage reports.
  • *Given* `ReleaseCiAndLintConfigContractTest.kt`,
  • *When* executed as part of the unit test suite,
  • *Then* all Kover governance assertions (including expanded exclusions and dual line/branch bounds) SHALL pass with 100% success.
- **Invariants**: Zero runtime code changes; 100% unit test pass rate; zero build failure on existing source files.

### REQ-PRO-049: Source-Text Reading Test Prohibition & Audit Governance [Verified]
- **Tests**: `TST-PRO-049`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `app/source-reading-baseline.txt`, `docs/coding_standards.md` §5.4
- **Rationale**: ASPICE pre-assessment finding C-12 flagged that ~290 test files read production source code (`.readText()`, `Files.readString()`) to grep for literals or tokens instead of verifying runtime behavior. This violates `docs/coding_standards.md` §5.4 (prohibiting UI literal source-grep). To establish ASPICE SWE.4 unit verification criteria without destabilizing existing builds, an automated audit test with a ratcheting baseline must be introduced to block new violations while preserving legitimate system architectural governance guards (ATT-6186, ATT-6731, ATT-6569, ATT-6568, ATT-6567, ATT-6566, ATT-6565, ATT-6564, refining `REQ-PRO-034` under Epic `ATT-6142`):
- **Description**:
  1. *Source Text Reading Audit Test (`REQ-PRO-049.1`)*:
     • An automated architectural audit test (`SourceTextReadingAuditContractTest`) SHALL scan all unit test files in `app/src/test/java/` and detect any read invocations (`.readText()`, `readLines()`, `readString()`, `useLines()`, `bufferedReader()`) targeting `app/src/main/` production source files.
  2. *Governance Guard Allow-List (`REQ-PRO-049.2`)*:
     • The audit test SHALL maintain an explicit allow-list for legitimate system policy and architectural governance contract tests, strictly capped at 22 approved guards (including `TryWithResourcesCursorAuditTest`, `ManifestAndBuildConfigContractTest`, `ReleaseCiAndLintConfigContractTest`, `DeadCodeEliminationContractTest`, `ExceptionHandlingHygieneTest`, `BackupRulesXmlValidationTest`, `FileProviderHardeningContractTest`, `LogcatPrivacySecurityTest`, `MergedManifestFgsAuditTest`, `NotificationIconContractTest`, `TurnDirectionIconContractTest`, `ArchitectureConformanceContractTest`, `SafeEnumDeserializationAuditTest`, `LifecycleServiceReceiverSafetyAuditTest`, `TranslationParityTest`, `LocalizationTestCache`, `ThemeColorCentralizationAuditTest`, `RepositoryEngineCleanlinessContractTest`, `RepositoryUiCleanlinessContractTest`, `GlobalDeleteContextMenuAuditTest`, `EditIconConsistencyTest`, `AspiceSweAuditContractTest`).
  3. *Legacy Baseline Debt Isolation & Ratcheted Ceiling (`REQ-PRO-049.3`)*:
     • The audit test SHALL isolate existing legacy source-reading tests in `app/source-reading-baseline.txt` with a ratcheted ceiling (`baseline.size <= 94`), enforcing `(baseline - detectedReaders).isEmpty()` to prevent stale entries and failing deterministically if any new or unallow-listed test reads `app/src/main/` production code.
  4. *Structured Inventory & Downstream Complexity Guardrails (`REQ-PRO-049.4`)*:
     • A structured baseline inventory categorized by domain and package SHALL be documented in the living documentation, tracking remaining legacy debt (94 entries after phasing out 24 tests across `banalservice.ui` and `migration` in ATT-6569, 15 tests in `ui.routes` in ATT-6568, 25 tests in `ui.settings` in ATT-6567, 30 tests in `ui.aftermath` in ATT-6566, 42 tests in `ui.tracking` in ATT-6565, and 45 tests in `ui.map` in ATT-6564) and bounding downstream cleanup batches to comply with `REQ-PRO-029` story point and complexity limits.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-049` (`REQ-PRO-049.1`–`REQ-PRO-049.4`), refining `REQ-PRO-034` (*SWE.1/2/4/6 Hardening*). Targets `SourceTextReadingAuditContractTest.kt` and `app/source-reading-baseline.txt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding C-12 (2026-11-08), ticket ATT-6186 (`c91e62b6`), refined in ATT-6731 (`88ce1d51`), phased out across `banalservice.ui` and `migration` in ATT-6569 (`bed1157d`), phased out in `ui.routes` in ATT-6568 (`17300170`), phased out in `ui.settings` in ATT-6567 (`3b5a5b41`), phased out in `ui.aftermath` in ATT-6566, phased out in `ui.tracking` in ATT-6565, and phased out in `ui.map` in ATT-6564.
  3. *Root Reason for Existing Formulation*: Baseline originally captured all tests accessing `src/main` without discriminating single-file UI grep tests from repository-wide architectural scanners, setting an exact count (280) before ratcheting mechanisms were standardized.
  4. *Preservation of Core Invariants*: Promoting governance guards to `LEGITIMATE_GOVERNANCE_GUARDS` guarantees that essential system invariants (Rule 34, 9-locale parity, database decoupling, theme centralization) are preserved and never deleted by downstream cleanup tickets. Enforcing `(baseline - detectedReaders).isEmpty()` prevents stale debt accumulation. Phasing out legacy readers across `banalservice.ui`, `migration`, `ui.routes`, `ui.settings`, `ui.aftermath`, `ui.tracking`, and `ui.map` replaces brittle source-grep with behavioral assertions while preserving all test coverage.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `app/src/test/java/`,
  • *When* `SourceTextReadingAuditContractTest` executes,
  • *Then* zero unallow-listed tests SHALL read `app/src/main/` source code.
  • *Given* approved architectural contract tests,
  • *When* inspected,
  • *Then* exactly 22 legitimate governance guards SHALL be present in `LEGITIMATE_GOVERNANCE_GUARDS`, each ending with `Test.kt` or `Cache.kt` and existing on disk.
  • *Given* `app/source-reading-baseline.txt`,
  • *When* compared against detected legacy readers,
  • *Then* `(baseline - detectedReaders).isEmpty()` SHALL hold and `baseline.size <= 94`.
  • *Given* a new, unallow-listed test reading `src/main/` (or stream reading via `useLines`/`bufferedReader`),
  • *When* the audit test runs,
  • *Then* the test SHALL fail deterministically.
  • *Given* `SourceTextReadingAuditContractTest`,
  • *When* executed as part of the unit test suite,
  • *Then* it SHALL pass with 100% success.
- **Invariants**: Zero runtime code changes; 100% unit test pass rate; zero build failure on existing source files.

### REQ-PRO-050: Automated Architecture Conformance Testing [Verified]
- **Tests**: `TST-PRO-050`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `docs/architecture.md`
- **Rationale**: ASPICE pre-assessment finding C-08 identified that layering rules defined in `docs/architecture.md` lack automated CI test enforcement, allowing architectural drift (such as direct UI-to-DatabaseManager bindings) to accumulate unnoticed. Introducing `ArchitectureConformanceAuditTest` enforces layer boundaries and dependency directions (Presentation -> Domain -> Services -> Data -> Persistence) while ratcheting down existing baseline debt and maintaining pure domain logic isolation (ATT-6182, ATT-6734, refining `REQ-PRO-034` under Epic `ATT-6142`):
- **Description**:
  1. *UI Layer Isolation & DatabaseManager Ban (`REQ-PRO-050.1`)*:
     • Pure Compose UI screens and ViewModels across both `com/atrainingtracker/trainingtracker/ui/` and `com/atrainingtracker/banalservice/ui/` SHALL NOT directly import or reference raw SQLite `*DatabaseManager` or `*DbHelper` classes, except for those explicitly captured in the approved ratcheted baseline set (strictly capped at 23 callers).
     • The scanner SHALL strip block (`/* ... */`) and line (`// ...`) comments before `DB_PATTERN` matching to eliminate comment false positives.
  2. *Domain & Scientific Calculation Layer Purity (`REQ-PRO-050.2`)*:
     • Domain calculators and mathematical engines in `domain/` and `physiology/` SHALL NOT import Android UI frameworks (`android.view`, `androidx.compose`, `android.widget`) or database manager singletons, maintaining pure JVM domain isolation.
  3. *Ratcheted Architecture Baseline & Downward Enforcement (`REQ-PRO-050.3`)*:
     • The architecture test suite SHALL isolate existing baseline violations in a recorded baseline set (23 callers: 18 in `trainingtracker/ui` + 5 in `banalservice/ui`), enforcing that `(baseline - detectedCallers).isEmpty()` and `detectedCallers.size <= 23` so refactored callers can never be reintroduced.
  4. *Architectural Governance Registration (`REQ-PRO-050.4`)*:
     • The architecture conformance test SHALL be registered as a legitimate governance contract test in `SourceTextReadingAuditContractTest` (`LEGITIMATE_GOVERNANCE_GUARDS`) per `docs/coding_standards.md` §5.4.
  5. *Database Layer Upward Import Prohibition (`REQ-PRO-050.5`)*:
     • Persistence classes in `database/` packages (`trainingtracker/database`, `banalservice/database`, `database`) SHALL NOT import `androidx.compose.*` or presentation UI screens/composables.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-050` (*Automated Architecture Conformance Testing*), refining `REQ-PRO-034` (*SWE.1/2/4/6 Hardening*). Targets `ArchitectureConformanceAuditTest.kt`, `SourceTextReadingAuditContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding C-08 (2026-11-08), ticket ATT-6182, and refinement ticket ATT-6734.
  3. *Root Reason for Existing Formulation*: ATT-6182 provisionally targeted primary `ui/` and `domain/` directories with a static count of 24. It omitted `banalservice/ui/` and `physiology/`, did not strip comments, lacked downward ratcheting enforcement, and left `database/` unguarded against upward Compose imports. ATT-6734 expands coverage to `physiology/` and `banalservice/ui/`, strips comments, ratchets baseline down to 23 callers, and forbids upward database imports.
  4. *Preservation of Core Invariants*: Ratcheting baseline down from 24 to 23 and expanding coverage protects SWE.2 architectural layering without breaking existing production behavior.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `app/src/main/java/**/ui/` and `app/src/main/java/**/banalservice/ui/`,
  • *When* `ArchitectureConformanceAuditTest` executes with comment stripping,
  • *Then* zero unallow-listed classes SHALL import or reference `*DatabaseManager` / `*DbHelper`, and detected callers SHALL match the 23-caller ratcheted baseline with zero stale allowlist entries.
  • *Given* `domain/` and `physiology/` engines,
  • *When* `ArchitectureConformanceAuditTest` executes,
  • *Then* zero calculation engines SHALL reference Android UI or database manager singletons.
  • *Given* all `database/` packages,
  • *When* `ArchitectureConformanceAuditTest` executes,
  • *Then* zero persistence classes SHALL import `androidx.compose.*` or UI screens.
  • *Given* a new, unallow-listed layering violation,
  • *When* `ArchitectureConformanceAuditTest` runs,
  • *Then* the test SHALL fail deterministically.
  • *Given* `ArchitectureConformanceAuditTest`,
  • *When* executed in the unit test suite,
  • *Then* it SHALL pass with 100% success and be registered in `LEGITIMATE_GOVERNANCE_GUARDS`.
- **Invariants**: Zero runtime code changes; 100% unit test pass rate; zero build failure on existing source files.

### REQ-PRO-051: Android Instrumented Test Infrastructure & Emulator CI Execution [Verified]
- **Tests**: `TST-PRO-051`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/build.gradle`, `.github/workflows/android-branch-build.yml`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/AppSmokeAndroidTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Prior to ATT-6184, aTrainingTracker lacked an `androidTest` source set, test instrumentation runner, and on-device / emulator CI verification pipeline (ASPICE finding C-10, SWE.5/SWE.6). In ATT-6737, the instrumented smoke test and CI emulator pipeline are expanded to exercise an end-to-end Activity launch and tracking lifecycle with non-destructive session cleanup, pre-build debug and test APKs before emulator boot, and target Android 14 (API 34) google_apis for foreground service verification without violating Rule 79 (ATT-6184, ATT-6737, refining `REQ-PRO-045` under Epic `ATT-6142`):
- **Description**:
  1. *Test Instrumentation Runner & Dependency Configuration (`REQ-PRO-051.1`)*:
     • `app/build.gradle` `defaultConfig` SHALL configure `testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"`.
     • `app/build.gradle` SHALL declare standard `androidTestImplementation` dependencies (`androidx.test.ext:junit`, `androidx.test.espresso:espresso-core`, `androidx.test:runner`, `androidx.test:rules`) compatible with existing AndroidX libraries.
  2. *Instrumented Smoke Test Suite (`REQ-PRO-051.2`)*:
     • The repository SHALL establish and maintain `app/src/androidTest/java/com/atrainingtracker/trainingtracker/AppSmokeAndroidTest.kt`.
     • The smoke test SHALL verify the Android application context, target package name (`com.atrainingtracker.debug` or `com.atrainingtracker`), and successful instrumentation bootstrap under `AndroidJUnit4`.
     • The smoke test SHALL configure runtime permissions via `GrantPermissionRule` (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `POST_NOTIFICATIONS`), launch `MainActivityWithNavigation` via `ActivityScenario` without crashing, exercise a synthetic `READY -> TRACKING -> STOP/DISCARD` lifecycle, and purge synthetic test session data via `WorkoutDeletionHelper` without wiping existing database tables (Core Rule 61).
  3. *GitHub Actions Emulator CI Execution Job (`REQ-PRO-051.3`)*:
     • `.github/workflows/android-branch-build.yml` SHALL define an emulator test job that executes a pre-build step `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest` prior to booting `reactivecircus/android-emulator-runner@v2`.
     • The emulator target SHALL execute on Android 14 (`api-level: 34`, `target: google_apis`, `arch: x86_64`) with hardware acceleration (KVM) executing `./gradlew :app:connectedDebugAndroidTest`.
     • The job SHALL upload test results and log artifacts via `actions/upload-artifact@v4`.
  4. *Build & CI Conformance Contract Testing (`REQ-PRO-051.4`)*:
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL assert that `app/build.gradle` configures `testInstrumentationRunner` and `androidTestImplementation` dependencies.
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL assert that `.github/workflows/android-branch-build.yml` defines the emulator execution job, pre-build step, API 34 google_apis target, and artifact archiving.
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL assert that `AppSmokeAndroidTest.kt` references `MainActivityWithNavigation` and `GrantPermissionRule`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-051` (*Android Instrumented Test Infrastructure & Emulator CI Execution*), refining `REQ-PRO-045` (*SWE.5 Integration Strategy*). Targets `app/build.gradle`, `.github/workflows/android-branch-build.yml`, `AppSmokeAndroidTest.kt`, `ReleaseCiAndLintConfigContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding C-10 (2026-11-08) and tickets ATT-6184, ATT-6737.
  3. *Root Reason for Existing Formulation*: ATT-6184 initially established a minimal package-name smoke assertion and API 30 runner to lay the pipeline foundation without blocking on full activity orchestration.
  4. *Preservation of Core Invariants*: JVM unit test suite (`testDebugUnitTest`), Lint, Detekt, and Kover gates remain untouched. Rule 79 (zero local host software emulator boots during development) and Rule 61 (non-destructive test data handling) remain strictly preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `app/build.gradle`,
  • *When* inspected,
  • *Then* `defaultConfig` SHALL specify `testInstrumentationRunner "androidx.test.runner.AndroidJUnitRunner"` and `dependencies` SHALL declare `androidTestImplementation` libraries.
  • *Given* `app/src/androidTest/java/com/atrainingtracker/trainingtracker/AppSmokeAndroidTest.kt`,
  • *When* compiled via `./gradlew compileDebugAndroidTestKotlin`,
  • *Then* compilation SHALL succeed without errors, and test definitions SHALL include `MainActivityWithNavigation` launch and permission rules.
  • *Given* `.github/workflows/android-branch-build.yml`,
  • *When* inspected,
  • *Then* it SHALL declare an emulator execution job with pre-build step `:app:assembleDebug :app:assembleDebugAndroidTest`, target API 34 with `google_apis`, run `connectedDebugAndroidTest`, and archive test results.
  • *Given* `ReleaseCiAndLintConfigContractTest.kt`,
  • *When* executed as part of the unit test suite,
  • *Then* all contract assertions for runner, dependencies, pre-build step, API 34 target, and emulator CI workflow SHALL pass with 100% success.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; Rule 79 strictly obeyed (no local host emulator boot); Rule 61 strictly obeyed (non-destructive database testing); 100% unit test pass rate.

### REQ-PRO-052: Architectural Resource and Timing Budgets Specification [Verified]
- **Tests**: `TST-PRO-052`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/architecture.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Rationale**: Prior to ATT-6181, `docs/architecture.md` lacked explicit CPU, memory, battery, disk growth, and timing budgets for runtime-critical subsystems, specifying only 1 Hz sampling and 3.5 s sensor failover (ASPICE finding C-07, SWE.2 BP4). Without documented resource budgets, runtime resource consumption is accidental rather than engineered, risking background thread starvation, UI jank, and battery drain during multi-hour endurance sessions. Defining quantified budgets in Section 4.9, attributing them truthfully to production code components/threads, establishing bidirectional traceability to `REQ-NFR-*` IDs, and enforcing their existence via contract testing fulfills SWE.2 BP4 and links architecture to non-functional performance requirements (ATT-6181, ATT-6735, refining `REQ-PRO-043` under Epic `ATT-6142`):
- **Description**:
  1. *Resource & Timing Budget Specification in Architecture (`REQ-PRO-052.1`, docs/architecture.md §4.9)*:
     • `docs/architecture.md` Section 4.9 SHALL define a comprehensive resource and timing budget specification matrix covering:
       - `TrackerService`: CPU consumption (< 5% single-core on reference mid-tier device), memory footprint (< 40 MB heap), tick latency budget (< 50 ms per 1000 ms periodic tick on `mScheduler`), background battery drain (< 5%/h with screen off and GPS/sensors active), and partial wake-lock acquisition (`aTrainingTracker:TrackingLock`) strictly bounded to active tracking states (`TrackerService.java:842-857`).
       - Sensor Ingestion (`BANALService` / `ProxySensor`): Dispatch latency (< 25 ms event-to-subscriber) and failover timeout (3.5 s reconnection window).
       - SQLite Persistence (`WorkoutSamplesDatabaseManager`): Live 1-Hz sample insertion latency (< 30 ms executed off-main-thread on `TrackerService`'s `mScheduler` / `mDbExecutor`; `Dispatchers.IO` reserved for repository/import writes, and `dbDispatcher` strictly belonging to `KnownLocationsRepository`), zero main-thread database I/O, and disk storage growth ceiling (~360 KB/h at 1-Hz sampling).
       - Cockpit UI & Map Rendering (`SensorGridScreen` / `ATrainingTrackerMap`): UI frame rendering budget (< 16.6 ms per frame / 60 FPS), map polyline render update latency (< 30 ms), and conflated 1-Hz UI telemetry StateFlow emission.
       - Non-Functional Requirement Traceability: Each of the 12 budget rows SHALL link directly to concrete `REQ-NFR-003` through `REQ-NFR-014` identifiers.
  2. *Architectural Budget Conformance Contract Testing (`REQ-PRO-052.2`)*:
     • `ArchitectureConformanceContractTest.kt` SHALL assert that `docs/architecture.md` contains Section 4.9 defining resource and timing budgets across all 4 critical subsystem domains (Tracking, Sensors, Database, UI/Map).
     • The test SHALL verify that documented metrics specify numeric thresholds for CPU, heap memory, latency, battery drain, and disk growth.
     • The test SHALL verify that `PARTIAL_WAKE_LOCK` is attributed to `TrackerService` and not `BANALService`, that 1-Hz database write threading references `mScheduler` / `mDbExecutor`, and that each row links to concrete `REQ-NFR-003`..`REQ-NFR-014` IDs.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-052` (*Architectural Resource and Timing Budgets Specification*), refining `REQ-PRO-043` (*SWE.2 Architecture Conformance*). Targets `docs/architecture.md` and `ArchitectureConformanceContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding C-07 (2026-11-08), ticket ATT-6181, and alignment ticket ATT-6735.
  3. *Root Reason for Existing Formulation*: Project architecture historically lacked quantified budgets (ATT-6181). During initial drafting, WakeLock was provisionally grouped under `BANALService` and database threading conflated repository conventions (`Dispatchers.IO` / `dbDispatcher`), while concrete `REQ-NFR-*` linking was postponed pending backlog ticket ATT-6139. ATT-6735 remedies these code misattributions to truthfully reflect `TrackerService` implementation and links `REQ-NFR-003`..`014`.
  4. *Preservation of Core Invariants*: Existing threading models (`TrackerService` `mScheduler` / `mDbExecutor`, repository coroutines), 1-Hz sampling loops, 3.5 s sensor failover, and 100% unit test pass rate remain strictly preserved without Android production runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/architecture.md`,
  • *When* Section 4.9 is inspected,
  • *Then* it SHALL document explicit resource and timing budgets for `TrackerService`, `BANALService`, `WorkoutSamplesDatabaseManager`, and Cockpit UI/Map, attributing WakeLock to `TrackerService` and 1-Hz DB writes to `mScheduler` / `mDbExecutor`, and linking each row to `REQ-NFR-003`..`REQ-NFR-014`.
  • *Given* `ArchitectureConformanceContractTest.kt`,
  • *When* executed in the unit test suite,
  • *Then* `testArchitectureDoc_definesResourceAndTimingBudgets` SHALL pass with 100% success.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; 100% unit test pass rate.

### REQ-PRO-053: System Context and External Interfaces Specification [Verified]
- **Tests**: `TST-PRO-053`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/system/system_context.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemContextContractTest.kt`
- **Rationale**: ASPICE 4.0 pre-assessment finding S-01 (SYS.2 BP1, SYS.3) identified that aTrainingTracker lacks a formal system-level context boundary specification. While the application interfaces with multiple hardware sensors (BLE/ANT+), platform services (GNSS, PowerManager, Foreground Services), mapping SDKs, and third-party cloud services (Strava, Dropbox, Google Drive, Health Connect, PebbleKit), these external dependencies and their operational boundaries were previously implicit in code. Establishing an authoritative system context in `docs/system/system_context.md` and verifying code grounding via contract tests closes this ASPICE CL2 gap (ATT-6158, ATT-6738, refining `REQ-PRO-043` under Epic `ATT-6142`):
- **Description**:
  1. *System Context Boundary & External Elements Architecture (`REQ-PRO-053.1`, docs/system/system_context.md)*:
     • `docs/system/system_context.md` SHALL define the authoritative system boundary, interface taxonomy, and operational assumptions:
       - Mermaid Context Diagram illustrating interactions between the Athlete, aTrainingTracker Application, Hardware Sensors (BLE/ANT+), Android OS Platform Services, Location/Mapping Services, and Remote Cloud Platforms.
       - Sensors & Peripherals Domain: Standard BLE GATT services (Heart Rate `0x180D`, Cycling Speed & Cadence `0x1816`, Cycling Power `0x1818`, Running Speed & Cadence `0x1814`, Battery `0x180F`, Device Info `0x180A`, Garmin Varia Radar `6a4e3200...`, `6a4e3202...`, `6a4e3203...`, `6a4e3204...`), ANT+ IPC services (`com.dsi.ant.plugins.antplus`, `com.dsi.ant.service.socket`), and built-in sensors (Barometer `Sensor.TYPE_PRESSURE`, Proximity `Sensor.TYPE_PROXIMITY`).
       - Platform Frameworks Domain: Android OS (minSdk 26, targetSdk 37 Android 17), PowerManager WakeLocks, Foreground Service execution policies (`FOREGROUND_SERVICE_TYPE_LOCATION`, `FOREGROUND_SERVICE_TYPE_HEALTH`), and Battery Optimization exemptions.
       - Location & Mapping Domain: Android GNSS hardware provider (`LocationManager.GPS_PROVIDER`), Google Play Services Location (`SpeedAndLocationDevice_GoogleFused.java`, `GoogleApiClient` / `LocationServices.FusedLocationApi`), and Google Maps SDK v2 (`com.google.android.gms:play-services-maps`).
       - Cloud Storage & Health Aggregators Domain: Strava OAuth2 API (`StravaUploader.kt`), Dropbox Core SDK v2 (8.0.2), Google Drive REST API v3 (`GoogleDriveUploader.kt`), Health Connect API (1.1.0-alpha11, `READ_HEART_RATE_VARIABILITY`, `READ_RESTING_HEART_RATE`), Open-Meteo Elevation API (`ElevationService.kt`), Firebase Crashlytics & Analytics (`firebase-bom:34.18.0`), Google Play Auth & In-App Review (`play-services-auth:21.3.0`, `play:review-ktx:2.0.2`), and PebbleKit watchapp (4.0.1).
       - Decommissioned Legacy Interfaces Domain: Explicit demarcation of Runkeeper and TrainingPeaks as permanently decommissioned platforms retained strictly in database schemas for legacy schema stability.
       - Operational Assumptions: Offline-first tracking resilience, sensor reconnect failover, and asynchronous cloud synchronization.
  2. *System Context Contract Testing & Code Grounding (`REQ-PRO-053.2`)*:
     • `SystemContextContractTest.kt` under `app/src/test/.../build/` SHALL assert:
       - `docs/system/system_context.md` exists and contains a valid Mermaid system context diagram (`flowchart` or `graph`).
       - All 5 external element domains are documented with structured subsections.
       - Code grounding assertions verifying BLE UUID constants in `BluetoothConstants.java`, ANT+ packages in `AndroidManifest.xml`, cloud SDK dependencies in `build.gradle`, and decommissioned tags.
       - Dynamic filesystem existence asserting 100% of referenced `.kt`, `.java`, and `.xml` code files exist on disk.
       - Platform symbol grounding verifying cited `Sensor.TYPE_*` and `FOREGROUND_SERVICE_TYPE_*` constants match authentic production code.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-053` (*System Context and External Interfaces Specification*), establishing ASPICE SYS.2/SYS.3 baseline under Parent Epic ATT-6142. Targets `docs/system/system_context.md` and `SystemContextContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding S-01 (2026-11-08), ticket ATT-6158, and ATT-6738.
  3. *Root Reason for Existing Formulation*: Initial draft established the 5-domain boundary but included speculative sensor constants (`Sensor.TYPE_STEP_COUNTER`, `Sensor.TYPE_ACCELEROMETER`), mislabeled Android API 37, and stale `.java` file extensions from legacy documentation.
  4. *Preservation of Core Invariants*: Zero production runtime code changes; offline-first storage and existing network upload logic remain 100% unaltered.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/system/system_context.md`,
  • *When* inspected,
  • *Then* it SHALL document the Mermaid context diagram, 5 external element domains, and operational assumptions.
  • *Given* `SystemContextContractTest.kt`,
  • *When* executed in the unit test suite,
  • *Then* all contract assertions SHALL pass with 100% success.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; 100% unit test pass rate.

### REQ-PRO-054: System Requirements for Live Tracking with Sensors [Verified]
- **Tests**: `TST-PRO-054`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/system/sysreq_live_tracking.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemLiveTrackingRequirementsContractTest.kt`
- **Rationale**: ASPICE 4.0 pre-assessment finding S-02 (SYS.2 BP1-BP3) identified that aTrainingTracker lacks formal system-level requirements (`SYSREQ-*`) specifying the end-to-end behavior of the mobile tracking system with external wireless sensors and GNSS positioning. While individual software classes exist, end-to-end system capabilities—multi-sensor acquisition, exponential backoff reconnection, 1-Hz deterministic sampling, GNSS positioning, foreground execution, power governance, and real-time sensory alerts—are not formally specified independent of software design. Specifying these capabilities in `docs/system/sysreq_live_tracking.md` and verifying code grounding via contract tests closes this ASPICE CL2 gap (ATT-6160, refining `REQ-PRO-043` under Epic `ATT-6142`). ATT-6739 replaces hallucinated/stale references (`RadarThreatView`, `SoundEngine`, `BikeBellAudioSynthesizer.java`, `BANALServiceTest`, `MapViewportHelper.kt`, `FusedLocationProviderClient`, and `CONNECTED_DEVICE`), brings them into strict alignment with live Kotlin/Java sources, and hardens dynamic `File.exists()` contract test assertions:
- **Description**:
  1. *System Requirements Specification (`REQ-PRO-054.1`, docs/system/sysreq_live_tracking.md)*:
     • `docs/system/sysreq_live_tracking.md` SHALL specify the authoritative system-level requirements for live endurance tracking:
       - `SYSREQ-TRK-001` (Multi-Sensor Acquisition & Profile Interoperability): The system SHALL concurrently discover, pair, and acquire real-time telemetry from external BLE GATT profiles (Heart Rate `0x180D`, Cycling Speed & Cadence `0x1816`, Cycling Power `0x1818`, Running Speed & Cadence `0x1814`, Garmin Varia Radar `6a4e3200...`, Battery `0x180F`) and ANT+ sports profiles (`com.dsi.ant.plugins.antplus`), verified by `BANALServiceLifecycleTest.kt` and `BANALServiceRepositoryTest.kt`.
       - `SYSREQ-TRK-002` (Automatic Reconnection & Exponential Backoff Resilience): Upon peripheral signal loss during active tracking, the system SHALL automatically attempt reconnection starting with an initial delay of 1,000 ms, exponentially doubling up to a maximum delay of 16,000 ms, with a 3.5 s starvation watchdog on safety-critical radar telemetry, without blocking the 1-Hz tracking pipeline or corrupting recorded session data.
       - `SYSREQ-TRK-003` (Deterministic 1-Hz Technical Sampling Loop & Time-Series Recording): During active tracking, the system SHALL execute a periodic fixed-rate 1-Hz technical sampling tick, aggregating all latest sensor readings, computing physiological/spatial metrics, and persisting time-series samples to local SQLite storage.
       - `SYSREQ-TRK-004` (Multi-Source GNSS Acquisition & Position Telemetry): The system SHALL support both hardware GNSS (`LocationManager.GPS_PROVIDER`) and Google fused location (`SpeedAndLocationDevice_GoogleFused` via `LocationServices.FusedLocationApi` / `GoogleApiClient` + `LocationListener`) updates, applying accuracy thresholds, viewport bounding math (`MapDetailViewportMath.kt`), and geospatial distance accumulation.
       - `SYSREQ-TRK-005` (Foreground Service Execution & Power Management): The system SHALL execute live tracking inside an Android Foreground Service (`TrackerService`) holding a partial WakeLock (`PowerManager.PARTIAL_WAKE_LOCK`), requesting battery optimization exemptions, and declaring runtime-governed foreground service types (`LOCATION`, `HEALTH`).
       - `SYSREQ-TRK-006` (Real-Time Sensory Alerts & Cockpit Feedback): The system SHALL surface live metrics, threshold alerts, radar threat visual/audio warnings, and GPS lock state across Compose UI cockpit tiles (`SensorGridScreen.kt`, `RadarEdgeOverlay.kt`), notification channels, and acoustic cues (`RadarAlertManager.kt`, `RadarAudioSynthesizer.kt`, `NavigationAudioAlertManager.kt`, `BikeBellAudioSynthesizer.kt`).
     • Each `SYSREQ-TRK-*` entry SHALL document: Requirement ID, Title, Formal Statement (`SHALL`/`MUST`), Rationale, Priority, Verification Method, and Traced Software Components.
  2. *System Requirements Contract Testing & Code Grounding (`REQ-PRO-054.2`)*:
     • `SystemLiveTrackingRequirementsContractTest.kt` under `app/src/test/.../build/` SHALL assert:
       - `docs/system/sysreq_live_tracking.md` exists and contains all 6 `SYSREQ-TRK-*` requirements.
       - Each requirement specifies non-empty ID, Title, Statement, Rationale, Priority, Verification Method, and Traced Software Components.
       - Code grounding assertions verifying BLE UUIDs in `BluetoothConstants.java`, reconnect delays in `MyBTLEDevice.java` (`INITIAL_RECONNECT_DELAY_MS = 1000L`, `MAX_RECONNECT_DELAY_MS = 16000L`), radar watchdog in `BTLERadarDevice.java` (`WATCHDOG_TIMEOUT_MS = 3500L`), and 1-Hz loop in `TrackerService.java`.
       - Dynamic `File.exists()` on disk for all cited `.kt` and `.java` source and test files without reading production source text.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-054` (*System Requirements for Live Tracking with Sensors*), establishing ASPICE SYS.2 BP1-BP3 baseline under Parent Epic ATT-6142. Targets `docs/system/sysreq_live_tracking.md` and `SystemLiveTrackingRequirementsContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding S-02 (2026-11-08), ticket ATT-6160 (commit `1c055509`), and ticket ATT-6739.
  3. *Root Reason for Existing Formulation*: Initial SYS.2 draft referenced non-existent radar/audio classes from early conceptual models (`RadarThreatView`, `SoundEngine`), pre-Kotlin file extensions (`BikeBellAudioSynthesizer.java`), incorrect test names (`BANALServiceTest`), non-existent map helper (`MapViewportHelper.kt`), legacy location client (`FusedLocationProviderClient`), and contradictory FGS type (`CONNECTED_DEVICE`).
  4. *Preservation of Core Invariants*: All 6 requirements `SYSREQ-TRK-001..006` remain 100% preserved and allocated to `SYS-EL-01..05`; zero changes to production runtime code; specifications and contract tests are brought into strict alignment with production reality.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/system/sysreq_live_tracking.md`,
  • *When* inspected,
  • *Then* it SHALL specify all 6 `SYSREQ-TRK-*` requirements with complete attributes, authentic software component references, and zero hallucinated classes.
  • *Given* `SystemLiveTrackingRequirementsContractTest.kt`,
  • *When* executed in the unit test suite,
  • *Then* all structural, code-grounding, and dynamic `File.exists()` assertions SHALL pass with 100% success.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; 100% unit test pass rate.

### REQ-PRO-055: System Requirements for Data Exchange and Cloud Integration [Verified]
- **Tests**: `TST-PRO-055`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/system/sysreq_data_exchange.md`, `docs/system_requirements.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemDataExchangeRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemRequirementsSpecificationContractTest.kt`
- **Rationale**: ASPICE 4.0 pre-assessment finding S-03 (SYS.2 BP1-BP3) identified that external data interfaces (multi-format workout export/import in FIT, TCX, GPX, CSV, cloud synchronization with Strava, Dropbox, Google Drive, Health Connect biometrics, and full application state backup/restore via `.attbackup`) lack formal system-level specifications. While software classes exist, black-box system requirements specifying data schemas, API rate governance, atomic backup transactions, Zip Slip path traversal defenses, credential isolation, and decommissioned platform boundaries were undocumented. Specifying these capabilities in `docs/system/sysreq_data_exchange.md` and verifying code grounding via contract tests closes this ASPICE CL2 gap (ATT-6161, refining `REQ-PRO-043` under Epic `ATT-6142`). ATT-6740 aligns 11 stale/non-existent filenames with live Kotlin/Java/XML sources, clarifies CSV metadata parsing scope in `SYSREQ-DEX-002`, documents routes/segments/GDrive/HealthConnect cloud capabilities, renumbers `docs/system_requirements.md` sections sequentially 1..4, and hardens dynamic `File.exists()` contract test assertions:
- **Description**:
  1. *System Requirements Specification (`REQ-PRO-055.1`, docs/system/sysreq_data_exchange.md & docs/system_requirements.md)*:
     • `docs/system/sysreq_data_exchange.md` SHALL specify the authoritative system requirements for data exchange:
       - `SYSREQ-DEX-001` (Multi-Format Telemetry Export Interoperability): The system SHALL support workout telemetry export into industry-standard schemas: Garmin FIT (`FitFileWriter.java`), Garmin Training Center XML (`TCXFileWriter.java`), GPS Exchange Format (`GPXFileWriter.java`), and raw tabular CSV (`CSVFileWriter.java`), with canonical distance, altitude, and timestamps, verified by `FitFileWriterTest.kt` and `TCXRoundTripTest.kt`.
       - `SYSREQ-DEX-002` (Multi-Format Workout Ingestion & Collision Deduplication): The system SHALL ingest historical workout recordings in FIT, TCX, and GPX track formats (`migration/parsers/`) and Strava bulk export ZIP archives (`StravaCsvParser.kt` parsing `activities.csv` metadata manifest), executing deduplication checks against existing SQLite database sessions based on start timestamp, duration, and trackpoint spatial bounds (`LegacyImportEngine.kt`, `StravaBulkExportImporter.kt`, `WorkoutDataMapper.kt`, `WorkoutSamplesDatabaseManager.java`).
       - `SYSREQ-DEX-003` (Cloud Activity Synchronization & Rate Governance): The system SHALL support automated and manual workout upload to Strava via OAuth2 multipart REST API (`/api/v3/uploads`, `StravaUploader.kt`, `StravaHelper.kt`, `StravaUploadDbHelper.java`), respecting 15-minute and daily rate limits, performing bidirectional equipment/gear synchronization (`StravaEquipmentSyncWorker.kt`), and synchronizing Strava routes (`StravaRoutesSyncWorker.kt`) and starred segments (`StravaSegmentsSyncWorker.kt`).
       - `SYSREQ-DEX-004` (Cloud Storage Synchronization & Automatic Backup): The system SHALL support automated background upload of finished workout files and full database archives to Dropbox (API v2 `/Backups/`, `DropboxUploader.java`, `DropboxBackupManager.kt`) and Google Drive REST API v3 (`aTrainingTracker/Backups/`, `GoogleDriveUploader.kt`, `GoogleDriveClient.kt`, `GoogleDriveBackupManager.kt`).
       - `SYSREQ-DEX-005` (Full Application State Backup & Atomic Recovery Pipeline): The system SHALL bundle all application databases (`DatabaseConnectionManager.kt`, `DatabaseSchemaRegistry.kt`), shared preferences, and media into an atomic `.attbackup` archive, pre-verifying 1.5x free storage space, performing WAL flush and checkpointing, and enforcing Zip Slip path traversal validation upon restoration (`SecureZipExtractor.kt`).
       - `SYSREQ-DEX-006` (Credential Protection, Security Isolation & Decommissioned Boundaries): The system SHALL strictly exclude sensitive authentication tokens (`auth_credentials_prefs.xml`) from backup archives and Android Auto Backup (`@xml/full_backup_content`, `full_backup_content.xml`, `data_extraction_rules.xml`), enforce user consent gating for Health Connect biometrics (`HealthConnectManager.kt`, `HealthConnectHrvImporter.kt`), and demarcate decommissioned legacy services (Runkeeper, TrainingPeaks in `WorkoutSummariesDatabaseManager.java`) as inert schema placeholders.
     • Each `SYSREQ-DEX-*` requirement SHALL specify non-empty Title, formal Statement (`SHALL`/`MUST`), Rationale, Priority, Verification Method, and Traced Software Components.
     • `docs/system_requirements.md` SHALL renumber its sections sequentially 1..4 (1. Overview, 2. Live Tracking, 3. Data Exchange, 4. Traceability Matrix).
  2. *System Requirements Contract Testing & Code Grounding (`REQ-PRO-055.2`)*:
     • `SystemDataExchangeRequirementsContractTest.kt` and `SystemRequirementsSpecificationContractTest.kt` under `app/src/test/.../build/` SHALL assert:
       - `docs/system/sysreq_data_exchange.md` and `docs/system_requirements.md` exist and contain all 6 `SYSREQ-DEX-*` requirements.
       - Sequential section numbering 1..4 in `docs/system_requirements.md`.
       - Each requirement specifies non-empty ID, Title, Statement, Rationale, Priority, Verification Method, and Traced Software Components.
       - Code grounding assertions verifying export formats in `FileFormat.java`, backup file constants in `BackupManager.kt` (`BACKUP_FILENAME = "aTrainingTracker_backup.attbackup"`), credential exclusion in backup rules, and decommissioned platform demarcations.
       - Dynamic `File.exists()` on disk for all cited source, resource, and test files without reading production source text.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-055` (*System Requirements for Data Exchange and Cloud Integration*), establishing ASPICE SYS.2 BP1-BP3 baseline under Parent Epic ATT-6142. Targets `docs/system/sysreq_data_exchange.md`, `docs/system_requirements.md`, and `SystemDataExchangeRequirementsContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding S-03 (2026-11-08), ticket ATT-6161 (commit `348ff4a7`), and ticket ATT-6740.
  3. *Root Reason for Existing Formulation*: Initial SYS.2 specification contained 11 stale/non-existent class, XML, and test filenames from pre-Kotlin legacy artifacts, overstated standalone CSV workout track import, omitted routes/segments/GDrive/HealthConnect cloud capabilities, and had broken section numbering in `docs/system_requirements.md`.
  4. *Preservation of Core Invariants*: All 6 requirements `SYSREQ-DEX-001..006` remain 100% preserved and allocated to `SYS-EL-01..05`; zero changes to production runtime code; specifications and contract tests are brought into strict alignment with production reality.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/system/sysreq_data_exchange.md` and `docs/system_requirements.md`,
  • *When* inspected,
  • *Then* all 11 filenames SHALL match authentic files on disk, `SYSREQ-DEX-002` CSV import SHALL accurately reflect `StravaCsvParser` metadata scope, routes/segments/GDrive/HealthConnect cloud capabilities SHALL be documented, and section numbering SHALL be sequential 1..4.
  • *Given* `SystemDataExchangeRequirementsContractTest.kt` and `SystemRequirementsSpecificationContractTest.kt`,
  • *When* executed in the unit test suite,
  • *Then* dynamic `File.exists()` assertions for all cited filenames and structural assertions SHALL pass with 100% success.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; 100% unit test pass rate.

### REQ-PRO-056: System Architectural Design & SYSREQ Allocation [Verified]
- **Tests**: `TST-PRO-056`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/system/system_architecture.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt`
- **Rationale**: ASPICE 4.0 pre-assessment finding S-05 (SYS.3 BP1-BP6) identified that aTrainingTracker lacks a formal system architectural design establishing the physical boundaries, system elements, interface definitions, dynamic behaviors, and 100% allocation of system requirements across hardware sensors, host Android application, OS platform services, and cloud environments. While software architecture (`docs/architecture.md`) specifies SWE.2 internal classes, the overarching system architecture bridging SYS.2 system requirements to software components was undocumented. Establishing `docs/system/system_architecture.md` and verifying consistency via contract testing closes this ASPICE CL2 gap (ATT-6164, refining `REQ-PRO-043` under Epic `ATT-6142`). ATT-6741 reconciles Section 5 to eliminate 13 orphan SYSREQ IDs, replaces 10 hallucinated classes/constants/entities with grounded code elements, corrects the workout finalization actor in Sequence Diagram 4.2 to `TrackerService` on `mDbExecutor`, and enforces exact bidirectional set equality (`declaredSysreqs == allocatedSysreqs`) in `SystemArchitectureDesignContractTest.kt`:
- **Description**:
  1. *System Architectural Design Specification (`REQ-PRO-056.1`, docs/system/system_architecture.md)*:
     • `docs/system/system_architecture.md` SHALL define the authoritative system architectural design complying with ASPICE SYS.3:
       - System Elements Decomposition (`SYS-EL-01` Android Smartphone Host App with process `com.atrainingtracker`, `SYS-EL-02` BLE GATT Sensors, `SYS-EL-03` ANT+ Sensors via `MyANTDevice` subclasses and ANT+ Plugin IPC, `SYS-EL-04` Android OS Platform Services, `SYS-EL-05` External Cloud Platforms).
       - System Interfaces Specification (`SYS-IF-01` BLE GATT Services, `SYS-IF-02` ANT+ Radio IPC, `SYS-IF-03` Android Location Providers via `GoogleApiClient`/`LocationListener` and `LocationManager`, `SYS-IF-04` Android PowerManager/FGS Lifecycle using `FOREGROUND_SERVICE_TYPE_LOCATION` and `HEALTH`, `SYS-IF-05` Cloud REST APIs, `SYS-IF-06` Android SQLite Storage & VFS with `@xml/full_backup_content`) specifying protocol, data formats, and timing/rate bounds.
       - Dynamic Behavior Sequence Diagrams: Formal Mermaid `sequenceDiagram` models illustrating (a) Live 1-Hz multi-sensor telemetry acquisition loop and (b) Post-workout cloud export and atomic `.attbackup` archiving where workout stop delegates session finalization and export triggering to `TrackerService` (`mDbExecutor`).
       - 100% System Requirements Allocation: An exhaustive allocation matrix assigning every defined system requirement (`SYSREQ-TRK-001`..`006`, `SYSREQ-DEX-001`..`006`) to at least one system element with zero orphan or hallucinated SYSREQ IDs.
  2. *System Architecture Contract Testing & Allocation Verification (`REQ-PRO-056.2`)*:
     • `SystemArchitectureDesignContractTest.kt` under `app/src/test/.../build/` SHALL assert:
       - `docs/system/system_architecture.md` exists and contains non-empty definitions for all 5 system elements (`SYS-EL-01` through `SYS-EL-05`) and all 6 system interfaces (`SYS-IF-01` through `SYS-IF-06`).
       - Valid Mermaid sequence diagrams exist for live tracking and cloud backup flows, verifying `TrackerService` / `mDbExecutor` as finalization actor.
       - Exact bidirectional set equality (`declaredSysreqs == allocatedSysreqs`) ensuring 100% allocation of all 12 defined `SYSREQ-TRK-*` and `SYSREQ-DEX-*` requirements with zero orphan IDs.
       - Dynamic code grounding verification via reflection (`Class.forName`) and file checks (`File.exists`) for authentic components (`RadarEdgeOverlayKt`, `RadarAlertManager`, `RadarAudioSynthesizer`, `NavigationAudioAlertManager`, `BikeBellAudioSynthesizer`, `SpeedAndLocationDevice_GoogleFused`, `full_backup_content.xml`, process `com.atrainingtracker`).
       - Zero source-text reading of production files complying with ATT-6186.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-056` (*System Architectural Design Specification*), establishing ASPICE SYS.3 baseline under Parent Epic ATT-6142. Targets `docs/system/system_architecture.md` and `SystemArchitectureDesignContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Independent ASPICE pre-assessment finding S-05 (2026-11-08), ticket ATT-6164 (commit `7563a9c2`), and ticket ATT-6741.
  3. *Root Reason for Existing Formulation*: System evolved directly from user features to software classes without a formal systems engineering architecture layer bridging SYS.2 requirements to SWE.2 software design. The initial implementation in ATT-6164 fragmented live tracking into 25 items containing 13 ungrounded orphan IDs (ACQ, PER, ENV) and hallucinated class names, while contract tests only checked unilateral subset containment (`declaredSysreqs <= allocatedSysreqs`).
  4. *Preservation of Core Invariants*: SYS.3 element decomposition (`SYS-EL-01..05`) and interfaces (`SYS-IF-01..06`) are 100% preserved. All 12 authentic SYS.2 requirements remain allocated with exact bidirectional equality (`declaredSysreqs == allocatedSysreqs`). Zero changes to production runtime code; documentation and contract tests are brought into strict alignment with production reality.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/system/system_architecture.md`,
  • *When* inspected,
  • *Then* it SHALL document all 5 system elements, 6 system interfaces, dynamic sequence diagrams (with `TrackerService` finalization actor), grounded software symbols, and exact 1:1 allocation of all 12 SYSREQ requirements with zero orphan IDs.
  • *Given* `SystemArchitectureDesignContractTest.kt`,
  • *When* executed in the unit test suite,
  • *Then* all structural, exact bidirectional set equality (`declaredSysreqs == allocatedSysreqs`), and dynamic code grounding reflection assertions SHALL pass with 100% success.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; 100% unit test pass rate.

### REQ-PRO-057: Configuration Management Repository Grounding (Master Production Branch, Sprint Milestone Tags, Release Contents & Controlled CI Inventory) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-057`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/cm_plan.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE SUP.8 requires strict alignment between the Configuration Management Plan (`docs/management/cm_plan.md`) and authentic repository configuration. Discrepancies regarding branch naming, omission of sprint milestone tags, uncatalogued configuration items, and undefined release contents violate SUP.8.BP1–BP3 (ATT-6733, Epic ATT-6141):
- **Description**:
  1. *Production Branch Parity (`REQ-PRO-057.1`)*:
     - The CM plan SHALL document `master` (`origin/master`) as the sole production release baseline and GitFlow production branch (eliminating speculative references to `main`).
  2. *Milestone and Release Tagging Nomenclature (`REQ-PRO-057.2`)*:
     - The CM plan SHALL document the immutable sprint milestone tagging convention `sprint/<SPRINT_NAME>` created at sprint close (Ceremony 2 Step 6), and both release tagging formats (`V<versionName>__<versionCode>` and `V<versionName>`).
  3. *Controlled Configuration Items Inventory (`REQ-PRO-057.3`)*:
     - The CI inventory table in `cm_plan.md` SHALL classify and track all repository assets under formal configuration control, specifically including `docs/architecture/*.md` (architecture specifications), `docs/management/*.md` (project management & CM plans), `config/detekt/` (code quality & linter configs), `tools/` (developer & governance automation scripts), and `.agents/` (ASPICE governance rules and modular skills).
  4. *Formal Release Contents Specification (`REQ-PRO-057.4`)*:
     - The CM plan SHALL define the explicit release deliverable package consisting of:
       a) Cryptographically signed production APK.
       b) Google Play production Android App Bundle (AAB).
       c) Localized release notes across all 9 supported locales in `docs/store_presence/`.
       d) Jira `FixVersion` baseline traceability linking all completed tickets.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-057` extending `REQ-STP-009` (*Configuration Management Plan & Pinned Submodule Baseline*). Targets `docs/management/cm_plan.md` and `ReleaseCiAndLintConfigContractTest.kt`.
2. *Historical Origin & Commit Trace*: `ATT-6152` (Sprint 2026-45.13) authored initial `cm_plan.md`; Sprint 2026-46.1 review identified branch, tag, and CI inventory discrepancies (`ATT-6733`).
3. *Root Reason for Existing Formulation*: `cm_plan.md` was drafted using generic modern Git templates that defaulted to `main`, omitting legacy `master` grounding, sprint close tags, and secondary asset folders.
4. *Preservation of Core Invariants*: Git repository branch structure (`master`, `develop`, `sprint/*`) remains untouched; zero changes to Android runtime code in `app/src/main/`; 100% ASPICE SUP.8 compliance.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `docs/management/cm_plan.md`,
• *When* inspected for branch and tagging conventions,
• *Then* the production release branch is documented as `master` (zero references to `main`) and `sprint/<SPRINT_NAME>` milestone tags are specified.
• *Given* the Configuration Items inventory and Release Contents sections,
• *When* audited against the repository,
• *Then* `docs/architecture/`, `docs/management/`, `config/`, `tools/`, and `.agents/` are listed as controlled CIs, and signed APK, Play Store AAB, `docs/store_presence/` notes, and Jira `FixVersion` are defined as formal release contents.

**Invariants**: Zero Android runtime changes in `app/src/main/`; Git repository remote branches untouched; 100% unit test pass rate.

### REQ-TST-004: Android Emulator Lifecycle Management, Physical-Phone Guardrail, and Two-Tier Verification Policy [Verified]
- **Tests**: `TST-TST-004`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `tools/agent_emulator.py`, `tools/fake_gps.py`, `tools/simulate_kill.py`, `tools/replay_workout.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/stage5-verification/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/ui-designer/SKILL.md`, `docs/project_protocol.md`
- **Rationale**: Autonomous agents executing in-sprint testing (Stages 1–5) and simulation scripts must not hijack or disrupt the connected physical daily driver device (Pixel 10), while preserving full-sprint evaluation on physical hardware at Ceremony 2. The developer tools and governance SHALL enforce automated boot, configuration, and data seeding on `emulator-5554` during Phase 2, guard desk simulators against unauthorized physical device access in agent mode, and establish a strict Two-Tier Device Policy across project governance and verification skills (ATT-6506, parent epic ATT-2466, superseding legacy Rule 79 / ATT-5890):
- **Description**:
  1. *Autonomous Agent Emulator Lifecycle & Auto-Boot (`REQ-TST-004.1`, tools/agent_emulator.py ensure)*:
     • The CLI utility `tools/agent_emulator.py` SHALL verify if an Android Emulator instance (`emulator-5554` or any `emulator-*`) is online via ADB.
     • If inactive, it SHALL launch the preferred AVD (`Pixel_8_Android_15` or fallback `Pixel_7_Android_36`) via `~/Android/Sdk/emulator/emulator`.
     • It SHALL poll until `sys.boot_completed == 1` (with a configurable timeout).
     • Upon boot completion, it SHALL dismiss the keyguard (`input keyevent 82`), set system window, transition, and animator scales to `0.0` for deterministic Compose UI execution, and output the active emulator serial (`emulator-5554`).
  2. *Debug Environment Configuration & Permissions (`REQ-TST-004.2`, tools/agent_emulator.py configure-app)*:
     • The tool SHALL grant all required runtime permissions on `com.atrainingtracker.debug` (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `POST_NOTIFICATIONS`, `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`).
     • The tool SHALL set mock location appops (`appops set com.atrainingtracker.debug android:mock_location allow`).
  3. *Golden SQLite Database Seeding & Extraction (`REQ-TST-004.3`, tools/agent_emulator.py seed-db / sync-from-physical)*:
     • The tool SHALL support pulling a read-only database snapshot from the physical device's debug sandbox via `run-as com.atrainingtracker.debug` without altering or wiping athlete data.
     • The tool SHALL seed debug SQLite databases (`WorkoutSummaries.db`, `RouteClusters.db`, `KnownLocations.db`, etc.) into `com.atrainingtracker.debug` on the emulator via `run-as`, ensuring realistic map, clustering, and workout UI states.
  4. *Desk Simulation Tool Physical-Phone Protection Guardrail (`REQ-TST-004.4`)*:
     • Simulation tools (`tools/fake_gps.py`, `tools/simulate_kill.py`, `tools/replay_workout.py`) SHALL parse ADB devices and prioritize `emulator-*` instances over physical USB devices when multiple devices are attached.
     • When `--agent` or `ATT_AGENT_MODE=1` is active, tools SHALL abort with an explicit guardrail error if attempting to execute against a non-emulator physical device.
  5. *Two-Tier Device Policy in ASPICE Governance & Agent Skills (`REQ-TST-004.5`)*:
     • Governance rules in `.agents/rules/aspice_governance.md` (superseding legacy Rule 79) and agent skills (`stage5-verification/SKILL.md`, `sprint-planner/SKILL.md`, `ui-designer/SKILL.md`, `docs/project_protocol.md`) SHALL mandate targeting `emulator-5554` (`ANDROID_SERIAL=emulator-5554`) for all autonomous in-sprint Stage 1–5 validations.
     • Ceremony 2 (Sprint Review & Retro) SHALL mandate deploying and evaluating the integrated sprint build on the real physical phone (`Pixel 10`).
  6. *Preservation of System Invariants (`REQ-TST-004.6`)*:
     • Zero modifications to production application source code (`app/src/main/` 100% untouched).
     • Physical phone protected against autonomous agent access in Phase 2.
     • 100% compliance with Python 3 standard library (`TST-PRO-005.6`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Legacy Rule 79 (`ATT-5890`, commit `51f4c3c5d8e4ad76ccd7afa8fc70397a5fb410c1`), which instituted a blanket prohibition against booting local software emulators.
  2. *Historical Origin & Commit Trace*: Sprint Review finding 3 in `docs/engineering/retros/Sprint_Review_and_Retro_ATT-5890.md` and investigation in `ATT-5811`.
  3. *Root Reason for Existing Formulation*: An unmanaged, headless QEMU instance (`qemu-system-x86_64-headless`) with software rendering (`swiftshader_indirect`) locked CPU at 92% until killed by the watchdog.
  4. *Preservation of Core Invariants*: Replaces the unmanaged ban with deterministic, hardware-accelerated lifecycle management via `tools/agent_emulator.py`, boot timeouts, and keyguard/animation controls, ensuring CPU safety while guaranteeing the PO's physical device is shielded during autonomous sprint execution.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `Pixel_8_Android_15` AVD is available and `tools/agent_emulator.py ensure` is executed,
  • *When* the emulator boots,
  • *Then* `sys.boot_completed` reaches 1, animations are set to 0.0, keyguard is unlocked, and `emulator-5554` is confirmed ready.
  • *Given* both physical phone (`66020DLCR002FL`) and `emulator-5554` are attached,
  • *When* agent tooling or Stage 5 deployment runs,
  • *Then* all operations resolve to `emulator-5554` and the physical phone receives zero commands.
  • *Given* Ceremony 2 (Sprint-End Joint Review),
  • *When* the integrated sprint build is deployed,
  • *Then* deployment and evaluation execute on the real physical phone.
- **Invariants**: Zero runtime changes to `app/src/main/`; 100% unit test pass rate.

### REQ-PRO-058: Stage 6 Cold Carbon Final Review (Agent), 3-Bounce Healing Loop, and Gate 6 Metrics [Implemented]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-058`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/sprint_metrics.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `.agents/skills/stage6-final-review/SKILL.md`, `tools/hoechstmass/.agents/skills/stage6-final-review/SKILL.md`, `.agents/skills/stage5-verification/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/jira-workflow/SKILL.md`, `.agents/rules/aspice_governance.md`
- **Rationale**: Persistent Epic-scoped subagent pairs (`pro`/`flash`) executing Stages 1–5 share the iterative conversational context of a ticket, which can create blind spots or tunnel vision. Introducing an orthogonal, zero-context **Stage 6 (`Final Review (Agent)`)** audited by a freshly spawned **Cold `Gemini 4 Carbon` (`Model: "pro"`)** reviewer (with up to 3 autonomous healing bounces back to the original pair before escalating to `Final Review (Human)`) establishes an additional independent Swiss Cheese barrier ($p_6$) and produces a structured Executive Review Summary for the Product Owner prior to Ceremony 2 (ATT-7101, Epic ATT-232):
- **Description**:
  1. *Parent Stage Ordering & Stage 5 -> Stage 6 Transition (`REQ-PRO-058.1`, tools/jira_util.py)*:
     • `PARENT_STAGE_ORDER` SHALL order `"final review (agent)"` immediately after `"test"` and immediately before `"final review (human)"`: `["zu erledigen", "analysis", "test spec", "implementation plan", "implementation", "test", "final review (agent)", "final review (human)"]`.
     • `STAGE_TO_SKILL_DIR` SHALL map `"final review (agent)"` to `"stage6-final-review"`.
     • `resolve_desired_parent_stage_for_subtask` SHALL return `"final review (agent)"` when a Stage 5 (`[Test]` / `[Verification]`) subtask completes (`subtask_done=True`).
     • `transition_issue` SHALL disambiguate `Final Review (Agent)` aliases (`"final review (agent)"`, `"final_review_agent"`, `"agent_review"`, `"stage6"`) from `Final Review (Human)` aliases (`"final review (human)"`, `"final_review_human"`, `"human_review"`, `"final review"`, `"final_review"`, `"human"`), assigning `Final Review (Agent)` tickets to `"agent2"` and assigning `Final Review (Human)` tickets to `"human"`.
  2. *Composite `final-review-verdict` CLI Command & 3-Bounce Healing (`REQ-PRO-058.2`, tools/jira_util.py)*:
     • `jira_util.py` (and `tools/hoechstmass/tools/jira_util.py`) SHALL provide `final-review-verdict <PARENT_KEY> PASS|BOUNCE <COMMENT_OR_@FILE> [--bounce-target=implementation|analysis|zu erledigen]`.
     • On `PASS`: The tool SHALL post a `[ROLE: agent2]` comment tagged with `[FINAL REVIEW (AGENT) — PASS]`, transition the parent ticket from `Final Review (Agent)` to `Final Review (Human)` (via `I.O.`), and assign the parent ticket to `human`.
     • On `BOUNCE`: The tool SHALL inspect existing parent comments to count prior `[FINAL REVIEW (AGENT) — BOUNCE X/3]` tags (`bounce_count = prior_bounces + 1`).
       - When `bounce_count <= 3`: It SHALL post `[FINAL REVIEW (AGENT) — BOUNCE {bounce_count}/3]` with the audit report, transition the parent ticket back to the target stage (`Implementation`, `Analysis`, or `Zu erledigen`), and assign the parent ticket to `agent1`.
       - When `bounce_count > 3`: It SHALL post `[FINAL REVIEW (AGENT) — ESCALATED AFTER 3 BOUNCES]`, transition the parent ticket to `Final Review (Human)`, and assign it to `human`.
  3. *Stage 6 Cold Reviewer Skill & Retroactive Batch Mode (`REQ-PRO-058.3`, stage6-final-review/SKILL.md & sprint-planner/SKILL.md)*:
     • `.agents/skills/stage6-final-review/SKILL.md` (and `tools/hoechstmass/.agents/skills/stage6-final-review/SKILL.md`) SHALL define the Cold `Gemini 4 Carbon` (`Model: "pro"`) Reviewer role, the 4-part Cold Audit Checklist (Zero-Context Code vs. Requirement Audit, Unintended Collateral & Regression Audit, Test Authenticity & Edge-Case Audit, Documentation & Hygiene Audit), the structured Executive Review Summary, and the 3-bounce healing loop.
     • `.agents/skills/sprint-planner/SKILL.md` Ceremony 2 Step 0.5 SHALL support both in-sprint verification and a **Retroactive Cold Review Sweep** that processes any sprint tickets still in `Final Review (Agent)` in Epic-grouped batches (with up to 3 healing bounces) before starting the Human Joint Review of tickets in `Final Review (Human)`.
  4. *Gate 6 Quantitative Metrics & Swiss Cheese Barrier $p_6$ (`REQ-PRO-058.4`, tools/sprint_metrics.py)*:
     • `tools/sprint_metrics.py` (and `tools/hoechstmass/tools/sprint_metrics.py`) SHALL parse `[FINAL REVIEW (AGENT) — PASS]` and `[FINAL REVIEW (AGENT) — BOUNCE X/3]` comments on parent issues to compute Gate 6 (`Final Review (Agent)`) total evaluations, first-time passes, bounce counts, FTPR percentage, and empirical defect escape probability `p6_final_review_agent_escape` in the Swiss Cheese multiplicative model.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-058` refining `REQ-PRO-014`, `REQ-PRO-035`, `REQ-PRO-036`, and `REQ-PRO-037`. Targets `tools/jira_util.py`, `tools/sprint_metrics.py`, `.agents/skills/stage6-final-review/SKILL.md`, `.agents/skills/stage5-verification/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/jira-workflow/SKILL.md`, `.agents/rules/aspice_governance.md`, and `tools/hoechstmass/` mirrors.
  2. *Historical Origin & Commit Trace*: Evolved from the 5-stage ASPICE workflow (`ATT-670`), Höchstmaß framework & metrics (`ATT-3922`, `ATT-5667`, `ATT-5668`), and Two-Tier Device Policy (`ATT-6506`).
  3. *Root Reason for Existing Formulation*: Previously only a single post-`Test` review state (`Final Review (Human)`) existed in Jira, so Gate 5 `PASS` transitioned tickets directly to `Final Review (Human)` without an independent cold agent review of the squashed commit.
  4. *Preservation of Core Invariants*: Rule 3 (Human Decision Gate for `Erledigt`), Rule 8 (1 squashed commit per ticket on `sprint/<SPRINT_NAME>`), `REQ-TST-004` (Two-Tier Device Policy), and Höchstmaß parameterization parity (`TST-PRO-035`, `TST-PRO-036`, `TST-PRO-040.4`) remain 100% preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a Stage 5 `[Test]` subtask passing Gate 5 via `gate-verdict <SUBTASK_KEY> PASS`,
  • *When* `advance_parent_on_subtask_progress` executes,
  • *Then* the parent ticket SHALL transition to `Final Review (Agent)`, remain assigned to `agent2`, and inject `stage6-final-review/SKILL.md`.
  • *Given* a parent ticket in `Final Review (Agent)`,
  • *When* `final-review-verdict <PARENT_KEY> PASS` is executed by the Cold Reviewer,
  • *Then* a `[FINAL REVIEW (AGENT) — PASS]` comment SHALL be posted, the ticket SHALL transition to `Final Review (Human)`, and it SHALL be assigned to `human`.
  • *Given* a parent ticket in `Final Review (Agent)` with defective implementation,
  • *When* `final-review-verdict <PARENT_KEY> BOUNCE` is executed,
  • *Then* bounces `1..3` SHALL tag `[FINAL REVIEW (AGENT) — BOUNCE X/3]`, transition back to the target stage, and assign to `agent1`, whereas exceeding 3 bounces SHALL escalate to `Final Review (Human)` and assign to `human`.
  • *Given* parent issues with Stage 6 verdict comments in a sprint,
  • *When* `sprint_metrics.py` parses the sprint,
  • *Then* `gate_6` FTPR, bounce counts, and `p6_final_review_agent_escape` SHALL be accurately computed and formatted.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; Rule 3 (`Erledigt` human-only gate) and `REQ-TST-004` (Two-Tier Device Policy) strictly preserved.

### REQ-PRO-059: Repository Export of Sprint Gate Records & Independent QA Evidence [Verified]
- **Tests**: `TST-PRO-059`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: Automated export command `export-gates` in `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py`, structured markdown persistence in `docs/engineering/gates/<sprint>.md`, canonical directory registration, and `--check-gates` validation in `tools/verify_requirement_governance.py`.
- **Rationale**: Under ASPICE SUP.1 (Quality Assurance) and GP 2.2 (Work Product Evidence), quality gate approvals and review verdicts currently reside exclusively inside Jira Cloud (Pre-Assessment Finding B-04). An external assessor without Jira tenant access cannot verify review independence, gate compliance, or review trails. This requirement establishes an automated export tool to persist sprint gate records into git version control and adds a governance check enforcing export presence:
  1. *Gate Export CLI Tooling (`REQ-PRO-059.1`, tools/jira_util.py & tools/hoechstmass/tools/jira_util.py)*:
     • `jira_util.py` and `tools/hoechstmass/tools/jira_util.py` SHALL implement `export-gates [--sprint <ID|NAME>] [--out <FILE>]` to extract all Gate 1–5 subtask audit verdicts and Stage 6 parent review verdicts for the active or designated sprint.
  2. *Structured Gate Record Schema (`REQ-PRO-059.2`, docs/engineering/gates/<sprint>.md)*:
     • The export file SHALL persist: Sprint ID, ticket key, subtask key, stage name, gate number (1–6), verdict (`PASS`/`BOUNCE`/`REVISION`), evaluator role (`agent2`/`human`/`coordinator`), actor identifier, ISO timestamp, and comment summary excerpt.
  3. *Canonical Directory Governance (`REQ-PRO-059.3`, ALLOWED_ENGINEERING_ENTRIES & hoechstmass_config.json)*:
     • `ALLOWED_ENGINEERING_ENTRIES` in `tools/verify_requirement_governance.py` and `tools/hoechstmass/hoechstmass_config.json` SHALL register `"gates"` as a recognized canonical engineering artifact directory.
  4. *Sprint-End Governance Verification (`REQ-PRO-059.4`, tools/verify_requirement_governance.py)*:
     • `tools/verify_requirement_governance.py` SHALL support `--check-gates [SPRINT]`, failing with exit code 1 if the expected sprint gate record is absent or empty.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-059` (`REQ-PRO-059.1`–`REQ-PRO-059.4`). Targets `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/verify_requirement_governance.py`, and `docs/engineering/gates/`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.3 via ATT-6149 under Epic ATT-6141 to resolve ASPICE pre-assessment finding B-04.
  3. *Root Reason for Existing Formulation*: Gate verdicts previously existed only inside Jira Cloud REST API, lacking in-repo configuration management and QA evidence.
  4. *Preservation of Core Invariants*: Zero modifications to Android production runtime code in `app/src/main/`; pure Python standard library retained; offline/mock resilience preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* sprint `sprint/2026-46.3` with evaluated tickets,
  • *When* `tools/jira_util.py export-gates` is invoked,
  • *Then* it generates `docs/engineering/gates/sprint_2026-46.3.md` listing every gate verdict with role, actor, timestamp, and verdict.
  • *Given* a sprint name without an export file in `docs/engineering/gates/`,
  • *When* `verify_requirement_governance.py --check-gates <sprint>` runs,
  • *Then* it aborts with exit code 1.
  • *Given* directory `docs/engineering/gates/`,
  • *When* `verify_requirement_governance.py` verifies engineering directory structure,
  • *Then* `"gates"` is accepted without errors.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; pure Python standard library retained; Rule 3 (Human Decision Gate for `Erledigt`) preserved.

### REQ-PRO-060: Sprint Metrics Persistence & Story Point Governance [Verified]
- **Tests**: `TST-PRO-060`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: Story points extraction and serialization in `tools/sprint_metrics.py` and `tools/jira_util.py`, mandatory metrics execution in `.agents/skills/sprint-planner/SKILL.md` Ceremony 2, governance check `--check-metrics [SPRINT]` in `tools/verify_requirement_governance.py` and `tools/hoechstmass/tools/verify_requirement_governance.py`, and subtask comments indexing optimization in `collect_sprint_metrics_for_id`.
- **Rationale**: Under ASPICE MAN.3 (Project Monitoring and Control) and GP 2.1 (Resource Management), sprint velocity and process metrics must be systematically persisted and verified in configuration management (Pre-Assessment Finding B-05). Historical process metrics in `docs/engineering/metrics/process_metrics.jsonl` lacked story point data for early sprints and lacked automated verification. This requirement establishes mandatory sprint metrics verification (`--check-metrics`), ensures story points are recorded every sprint, and optimizes query execution:
  1. *Story Points Extraction & Recording (`REQ-PRO-060.1`, tools/sprint_metrics.py & tools/jira_util.py)*:
     • `sprint_metrics.py` and `jira_util.py` SHALL extract planned and completed story points (`customfield_10016` / `customfield_10026`) and serialize them under `throughput` in `docs/engineering/metrics/process_metrics.jsonl`.
  2. *Ceremony 2 Metrics Mandate (`REQ-PRO-060.2`, .agents/skills/sprint-planner/SKILL.md)*:
     • The sprint retrospective process in `sprint-planner/SKILL.md` SHALL mandate execution of `jira_util.py sprint-metrics --record` and `verify_requirement_governance.py --check-metrics` at sprint close.
  3. *Governance Verification CLI (`REQ-PRO-060.3`, tools/verify_requirement_governance.py & tools/hoechstmass/tools/verify_requirement_governance.py)*:
     • `tools/verify_requirement_governance.py` and `tools/hoechstmass/tools/verify_requirement_governance.py` SHALL implement `--check-metrics [SPRINT]`, validating file presence, JSONL schema integrity, and requiring `total_story_points > 0` and `completed_story_points > 0` for evaluated sprints.
  4. *Query Performance Optimization (`REQ-PRO-060.4`, tools/jira_util.py & tools/hoechstmass/tools/jira_util.py)*:
     • `collect_sprint_metrics_for_id` in `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py` SHALL index subtask comments from `fetch_all_sprint_issues` in memory to eliminate serial per-subtask REST requests.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-060` (`REQ-PRO-060.1`–`REQ-PRO-060.4`). Targets `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, and `tools/hoechstmass/`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.3 via ATT-6150 under Epic ATT-6141 to satisfy ASPICE pre-assessment finding B-05.
  3. *Root Reason for Existing Formulation*: Historical sprints lacked automated SP verification at sprint close; `process_metrics.jsonl` had gaps and zero story point records.
  4. *Preservation of Core Invariants*: Zero changes to Android runtime code; pure Python 3 standard library; offline mock testing resilience preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* completed sprint issues with story points assigned,
  • *When* `sprint-metrics --record` is executed,
  • *Then* a record with `total_story_points > 0` and `completed_story_points > 0` is appended to `process_metrics.jsonl`.
  • *Given* a sprint name with no metrics record or with zero story points,
  • *When* `verify_requirement_governance.py --check-metrics <sprint>` runs,
  • *Then* it aborts with exit code 1.
  • *Given* a sprint record with valid schema and positive story points,
  • *When* `verify_requirement_governance.py --check-metrics <sprint>` runs,
  • *Then* it passes with exit code 0.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; pure Python standard library retained; Rule 3 (`Erledigt` human-only gate) preserved.

### REQ-PRO-061: Sprint-Level QA Process-Compliance Audit [Verified]
- **Tests**: `TST-PRO-061`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: Automated `qa-audit` CLI command in `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py`, structured markdown reporting in `docs/engineering/qa_audits/<sprint>.md`, canonical directory registration, and `--check-qa-audits` validation in `tools/verify_requirement_governance.py`.
- **Rationale**: Under ASPICE SUP.1 (Quality Assurance) and GP 2.2 (Work Product Evidence), quality gates independently audit work products, but no separate audit validates lifecycle process conformity (Pre-Assessment Finding B-09). This requirement establishes an automated QA process-compliance audit tool (`qa-audit`) that samples $\ge 2$ tickets per sprint, evaluates a 5-point process checklist, records compliance in `docs/engineering/qa_audits/<sprint>.md`, and validates presence via `--check-qa-audits`:
  1. *QA Process Audit Tooling (`REQ-PRO-061.1`, tools/jira_util.py & tools/hoechstmass/tools/jira_util.py)*:
     • `jira_util.py` and `tools/hoechstmass/tools/jira_util.py` SHALL implement `qa-audit [--sprint <ID|NAME>] [--sample N] [--out <FILE>]` to sample $\ge 2$ engineering tickets and audit 5 core process criteria (artifacts, gate order, 4-Augen role separation, living doc parity, commit hygiene).
  2. *Audit Report Schema (`REQ-PRO-061.2`, docs/engineering/qa_audits/<sprint>.md)*:
     • The audit deliverable SHALL record: Sprint ID/Name, Auditor Role, Date, Sampled Tickets table, Checklist Results per ticket, Overall Compliance Verdict (`COMPLIANT` / `NON-COMPLIANT`), and links to any non-compliance tracking issues.
  3. *Directory Governance (`REQ-PRO-061.3`, ALLOWED_ENGINEERING_ENTRIES & hoechstmass_config.json)*:
     • `ALLOWED_ENGINEERING_ENTRIES` in `tools/verify_requirement_governance.py` and `hoechstmass_config.json` SHALL register `"qa_audits"`.
  4. *Governance Enforcement CLI (`REQ-PRO-061.4`, tools/verify_requirement_governance.py & tools/hoechstmass/tools/verify_requirement_governance.py)*:
     • `tools/verify_requirement_governance.py` and Höchstmaß mirror SHALL implement `--check-qa-audits [SPRINT]`, failing with exit code 1 if the audit file is missing, empty, or has $<2$ sampled ticket evaluations.
  5. *Ceremony 2 Retrospective Mandate (`REQ-PRO-061.5`, .agents/skills/sprint-planner/SKILL.md)*:
     • `sprint-planner/SKILL.md` Ceremony 2 SHALL mandate executing `qa-audit` and `verify_requirement_governance.py --check-qa-audits` prior to sprint closure.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-061` (`REQ-PRO-061.1`–`REQ-PRO-061.5`). Targets `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/engineering/qa_audits/`, and `tools/hoechstmass/`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.3 via ATT-6154 under Epic ATT-6141 to satisfy ASPICE pre-assessment finding B-09.
  3. *Root Reason for Existing Formulation*: Gaps in independent QA process adherence audits; gate reviews verified artifacts but did not systematically audit end-to-end lifecycle conformity.
  4. *Preservation of Core Invariants*: Zero changes to Android runtime code; pure Python 3 standard library; offline mock testing resilience preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* Ceremony 2 of sprint `sprint/2026-46.3`,
  • *When* `qa-audit` is executed,
  • *Then* it generates `docs/engineering/qa_audits/sprint_2026-46.3.md` auditing $\ge 2$ sampled tickets with compliance verdicts.
  • *Given* a sprint without a QA audit record or with $<2$ sampled tickets,
  • *When* `verify_requirement_governance.py --check-qa-audits <sprint>` runs,
  • *Then* it aborts with exit code 1.
  • *Given* a valid QA audit record with $\ge 2$ sampled tickets,
  • *When* `verify_requirement_governance.py --check-qa-audits <sprint>` runs,
  • *Then* it passes with exit code 0.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; pure Python standard library retained; Rule 3 (`Erledigt` human-only gate) preserved.

### REQ-PRO-062: Independent QA & Cross-Vendor Review Evidence Persistence [Verified]
- **Tests**: `TST-PRO-062`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: Automated `record-review` CLI command (`--review-type=human|cross-vendor-ai`) in `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py`, structured markdown reporting in `docs/engineering/reviews/<review_file>.md`, canonical directory registration, and `--check-reviews` validation in `tools/verify_requirement_governance.py`.
- **Rationale**: Under ASPICE SUP.1 (Quality Assurance, BP5) and GP 2.2.4, QA evidence must demonstrate independence and accurate attribution (Pre-Assessment Finding B-10, Remediation Finding K2, Audit Gap #7 `ATT-8204`). Previously, `record_review()` classified a reviewer as human only when `reviewer.lower() in ("human", "user")`, mislabeling named human reviewers (e.g., `"Rainer Blind"`) as `Cross-Vendor AI Review (Layer 5)` with `Vendor: Rainer Blind` and `Model & Version: External AI Model (vN/A)` in `sprint_2026-46.4.md` and `sprint_2026-47.1.md`:
  1. *Review Record Schema (`REQ-PRO-062.1`, docs/engineering/reviews/<sprint_or_review>.md)*:
     • Review deliverables SHALL record traceable metadata: Reviewer (`Human` / named human reviewer or external AI vendor), Review Type (`Human Sprint Review (Layer 4)` or `Cross-Vendor AI Review (Layer 5)`), Vendor (`Human` or AI vendor), Model/Version (`Human Process Owner (vN/A)` or AI model), Date/Timestamp, Reviewed Ticket(s) or Commit(s), Scope, and Findings / Verdict (`PASS`, `FAIL`, `SKIPPED`, `NOT PERFORMED`, `PARTIAL`).
     • Review records for skipped or unexecuted ceremonies SHALL explicitly record verdict `SKIPPED` or `NOT PERFORMED` with mandatory justification and process deviation citation (Rule 1.3), prohibiting false success claims. Historical inaccurate records (`docs/engineering/reviews/sprint_2026-46.6.md` corrected to `SKIPPED`; `docs/engineering/reviews/sprint_2026-46.4.md` and `docs/engineering/reviews/sprint_2026-47.1.md` corrected to `Human Sprint Review (Layer 4)`, `Vendor: Human`, `Model & Version: Human Process Owner (vN/A)` for `Reviewer: Rainer Blind`) SHALL carry auditable correction notes preserving original timestamps, ticket lists, and verdicts.
  2. *Independent Review CLI Helper (`REQ-PRO-062.2`, tools/jira_util.py & tools/hoechstmass/tools/jira_util.py)*:
     • Tooling SHALL implement `record-review` (`record_review()`) supporting both Human Sprint Reviews (Layer 4) and Cross-Vendor AI Reviews (Layer 5) with parameters `--sprint`, `--ticket`, `--reviewer`, `--review-type=human|cross-vendor-ai`, `--vendor`, `--model`, `--version`, `--scope`, `--verdict`, and `--findings`.
     • When `--review-type=human` is selected, `--vendor` is `"human"` (case-insensitive), or AI `--vendor`/`--model` are omitted without `--review-type=cross-vendor-ai`, `record_review()` SHALL classify ANY reviewer name (including named humans such as `"Rainer Blind"`) as `Human Sprint Review (Layer 4)` with `Vendor: Human` and `Model & Version: Human Process Owner (vN/A)`, and MUST NOT emit `Cross-Vendor AI Review (Layer 5)` or `External AI Model`.
     • When `--review-type=cross-vendor-ai` is selected, non-empty non-human `--vendor` and `--model` SHALL be mandatory (failing with `ValueError` / exit code `1` if omitted). When `--review-type` is omitted and non-human `--vendor` or `--model` is provided, `record_review()` SHALL infer `cross-vendor-ai` (`Cross-Vendor AI Review (Layer 5)`) for backward compatibility. `verify_independent_reviews` SHALL continue accepting legacy `Human Sprint Review (Ceremony 2)` records.
     • `record-review` SHALL NOT default verdict or findings to positive success claims. Invoking `record-review` with `--verdict PASS` or `FAIL` without `--findings` SHALL fail with a usage error. Setting `--verdict SKIPPED` or `NOT PERFORMED` SHALL require `--findings` containing the rationale and document a process deviation. Allowed verdicts SHALL be strictly validated (`PASS`, `FAIL`, `SKIPPED`, `NOT PERFORMED`, `PARTIAL`).
  3. *Directory Governance (`REQ-PRO-062.3`, ALLOWED_ENGINEERING_ENTRIES & hoechstmass_config.json)*:
     • `ALLOWED_ENGINEERING_ENTRIES` in `tools/verify_requirement_governance.py` and `hoechstmass_config.json` SHALL register `"reviews"`.
  4. *Governance Enforcement CLI (`REQ-PRO-062.4`, tools/verify_requirement_governance.py & tools/hoechstmass/tools/verify_requirement_governance.py)*:
     • `tools/verify_requirement_governance.py` and Höchstmaß mirror SHALL implement `--check-reviews [SPRINT]`, validating existence and schema compliance of review records, recognizing `PASS`, `FAIL`, `SKIPPED`, `NOT PERFORMED`, and `PARTIAL`.
  5. *Autonomous Execution Decoupling (`REQ-PRO-062.5`)*:
     • Autonomous Phase 2 lifecycle execution (`Stage 5 -> Final Review`) SHALL NOT be blocked by missing human review records, preserving automated in-sprint throughput.
  6. *Ceremony 2 Review Mandate (`REQ-PRO-062.6`, .agents/skills/sprint-planner/SKILL.md)*:
     • `sprint-planner/SKILL.md` Ceremony 2 SHALL document recording human review acceptance into `docs/engineering/reviews/` prior to sprint closure.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Modified requirement `REQ-PRO-062` (`REQ-PRO-062.1`, `REQ-PRO-062.2`). Targets `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `docs/engineering/reviews/sprint_2026-46.4.md`, and `docs/engineering/reviews/sprint_2026-47.1.md`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.3 via `ATT-6155` (`2d2f9663`); amended in Sprint 2026-46.8 via `ATT-8142` (`7ccac4fc`, Finding K2); refined in `ATT-8204` (Audit Gap #7).
  3. *Root Reason for Existing Formulation*: `ATT-6155` assumed human Ceremony 2 calls would pass `--reviewer "Human"` (`reviewer.lower() in ("human", "user")`), and `test_jira_accounts.py:992` relies on omitting `--review-type` when AI `--vendor` + `--model` are supplied.
  4. *Preservation of Core Invariants*: Preserves mandatory `--verdict` + `--findings` validation (`ATT-8142`), `[PROCESS DEVIATION — Rule 1.3]` headers, backward compatibility when `--vendor`/`--model` are supplied without `--review-type`, legacy `Human Sprint Review (Ceremony 2)` compatibility in `verify_independent_reviews()`, zero `app/src/main/` edits, and Rule 3 Human Gate.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `record-review --reviewer "Rainer Blind"` without AI `--vendor`/`--model` (or with `--review-type human` / `--vendor human`),
  • *When* the review markdown is generated in root or Höchstmaß `record_review()`,
  • *Then* `Review Type` is `Human Sprint Review (Layer 4)`, `Vendor` is `Human`, `Model & Version` is `Human Process Owner (vN/A)`, and `External AI Model` / `Cross-Vendor AI Review (Layer 5)` does not appear.
  • *Given* `record-review --review-type cross-vendor-ai` missing `--vendor` or `--model` vs with explicit AI `--vendor` and `--model`,
  • *When* `record_review()` executes,
  • *Then* missing AI metadata raises `ValueError`/exit code `1` while complete AI metadata emits `Cross-Vendor AI Review (Layer 5)`.
  • *Given* `docs/engineering/reviews/sprint_2026-46.4.md` (`PASS`) and `docs/engineering/reviews/sprint_2026-47.1.md` (`NOT PERFORMED`),
  • *When* inspected,
  • *Then* both record `Reviewer: Rainer Blind`, `Review Type: Human Sprint Review (Layer 4)`, `Vendor: Human`, and an auditable `ATT-8204` correction note without altering original timestamps, ticket lists, or verdicts.
  • *Given* a skipped Ceremony 2 sprint review or `record-review` invoked with `--verdict PASS`/`FAIL` without `--findings`,
  • *When* `record-review` executes,
  • *Then* missing `--findings` fails with exit code `1`, `SKIPPED`/`NOT PERFORMED` records the Rule 1.3 deviation, and `verify_requirement_governance.py --check-reviews` passes.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; pure Python standard library retained; `Localization Parity: N/A - no UI strings`; Rule 3 (`Erledigt` human-only gate) preserved.

### REQ-PRO-063: Problem Severity Classification & Defect Trend Metrics [Verified]
- **Tests**: `TST-PRO-063`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: Mandatory severity validation in `create_issue` in `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py`, severity labeling (`severity-<level>`), problem trend metrics extraction in `tools/sprint_metrics.py`, and JSONL serialization to `docs/engineering/metrics/process_metrics.jsonl`.
- **Rationale**: Under ASPICE SUP.9 (Problem Resolution Management) and MAN.3 (Project Monitoring and Control), problem resolution requires classifying defects by severity independently of scheduling priority and tracking problem trends across iterations (Pre-Assessment Finding B-11). Previously, Jira issues recorded priority (`Highest`..`Lowest`) but lacked mandatory severity categorization (`Critical`, `Major`, `Minor`, `Cosmetic`), and quantitative metrics lacked defect trend telemetry:
  1. *Mandatory Severity on Bug Creation (`REQ-PRO-063.1`, tools/jira_util.py & tools/hoechstmass/tools/jira_util.py)*:
     • When creating an issue of type `Bug` / `Fehler` (`10006`) via `create_issue()` or `jira_util.py create-issue`, specifying a valid severity level (`Critical`, `Major`, `Minor`, `Cosmetic`) SHALL be mandatory. Omission MUST cause immediate validation failure with exit code 1.
     • Non-bug issue types (Feature, Improvement, Story, Task, Epic) SHALL NOT require a severity parameter.
  2. *Severity Labeling & Metadata (`REQ-PRO-063.2`, tools/jira_util.py & tools/hoechstmass/tools/jira_util.py)*:
     • When a Bug is created with a valid severity, the tooling SHALL append a standardized label `severity-<level>` (e.g. `severity-critical`) and embed severity metadata in the issue description.
  3. *Problem Trend Metrics Extraction (`REQ-PRO-063.3`, tools/sprint_metrics.py & tools/hoechstmass/tools/sprint_metrics.py)*:
     • `parse_sprint_gate_metrics()` SHALL identify all Bug issues in the sprint, aggregate counts by severity (`Critical`, `Major`, `Minor`, `Cosmetic`), track `open_bugs` vs `closed_bugs`, and calculate sprint defect escape and resolution rate metrics.
  4. *Quantitative Process Metrics Schema (`REQ-PRO-063.4`, docs/engineering/metrics/process_metrics.jsonl)*:
     • Sprint metrics records serialized to `docs/engineering/metrics/process_metrics.jsonl` SHALL include the `problem_trends` object containing `total_bugs`, `by_severity`, `open_bugs`, `closed_bugs`, and `resolution_rate_percent`.
  5. *Markdown Report Formatting (`REQ-PRO-063.5`, tools/sprint_metrics.py & tools/hoechstmass/tools/sprint_metrics.py)*:
     • `format_metrics_markdown()` SHALL render a dedicated "Problem Trends & Defect Severity" section displaying bug counts and resolution rates.
  6. *Governance Verification CLI (`REQ-PRO-063.6`, tools/verify_requirement_governance.py)*:
     • `verify_sprint_metrics()` in `tools/verify_requirement_governance.py` and Höchstmaß mirror SHALL accept and validate the `problem_trends` schema fields.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-063` (`REQ-PRO-063.1`–`REQ-PRO-063.6`). Targets `tools/jira_util.py`, `tools/sprint_metrics.py`, `docs/engineering/metrics/process_metrics.jsonl`, and `tools/hoechstmass/`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.3 via ATT-6156 under Epic ATT-6141 to satisfy ASPICE pre-assessment finding B-11.
  3. *Root Reason for Existing Formulation*: Sprints previously lacked mandatory defect severity categorization and quantitative problem trend telemetry.
  4. *Preservation of Core Invariants*: Zero changes to Android runtime code; pure Python 3 standard library; backward compatibility for non-bug issue creation preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a new Bug issue being created via `jira_util.py create-issue`,
  • *When* `--severity` is omitted,
  • *Then* creation is rejected with exit code 1 and error message detailing mandatory severity levels.
  • *Given* a new Bug issue being created with `--severity=critical`,
  • *When* created,
  • *Then* the issue is created with label `severity-critical` and description metadata.
  • *Given* a non-bug issue being created,
  • *When* created without severity,
  • *Then* creation succeeds normally.
  • *Given* sprint issues processed by `sprint_metrics.py`,
  • *When* `parse_sprint_gate_metrics()` runs,
  • *Then* it outputs `problem_trends` with bug counts by severity and resolution rates.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; pure Python standard library retained; Rule 3 (`Erledigt` human-only gate) preserved.

### REQ-PRO-064: Explicit Change-Request Impact Analysis Governance [Verified]
- **Tests**: `TST-PRO-064`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: Standardized `Impact Analysis` section in Stage 1 templates (`analysis_template.md`), automated schema validation `validate_impact_analysis_section()` in `tools/verify_requirement_governance.py` and `tools/hoechstmass/`, and Gate 1 checklist and CLI enforcement in `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py`.
- **Rationale**: Under ASPICE SUP.10 (Change Request Management) and Pre-Assessment Finding B-12, change request impact analysis must be formally and explicitly documented before Stage 1 approval rather than remaining implicit or scattered across analysis text. Formal evaluation of affected requirements, architecture components, verification test surface, and risks prevents downstream architecture drift and unexpected regressions:
  1. *Standardized Impact Analysis Template (`REQ-PRO-064.1`)*:
     • Stage 1 analysis templates in `.agents/skills/stage1-analysis/templates/analysis_template.md` and `tools/hoechstmass/templates/analysis_template.md` SHALL feature a dedicated "Change Impact Analysis" section mandating 4 discrete dimensions: Affected Requirements, Affected Architecture Elements, Affected Tests / Verification Impact, and Risk Assessment & Invariants.
  2. *Automated Impact Analysis Verifier (`REQ-PRO-064.2`, tools/verify_requirement_governance.py)*:
     • `tools/verify_requirement_governance.py` and Höchstmaß mirror SHALL implement `validate_impact_analysis_section(text)` and `verify_stage1_impact_analysis(analysis_file=None, repo_root=None)` with `--check-impact [FILE]`, validating that the section header exists and all 4 dimensions are populated with non-empty, non-placeholder content.
  3. *Gate 1 Automated & Checklist Enforcement (`REQ-PRO-064.3`, tools/jira_util.py)*:
     • The Gate 1 review process in `.agents/skills/stage1-analysis/SKILL.md` and `gate_verdict` in `tools/jira_util.py` (and Höchstmaß mirror) SHALL mandate that `gate-verdict <SUBTASK> PASS` on `[Analysis]` subtasks validates the presence and completeness of the Impact Analysis section, rejecting incomplete deliverables with an actionable error.
  4. *Core Invariants & Non-Analysis Gate Independence (`REQ-PRO-064.4`)*:
     • Gate verdict execution for non-analysis subtasks (Gates 2, 3, 4, 5) SHALL NOT be constrained by Gate 1 impact analysis checks; zero modifications to Android production runtime code in `app/src/main/`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-064` (`REQ-PRO-064.1`–`REQ-PRO-064.4`). Targets Stage 1 templates, `tools/verify_requirement_governance.py`, `tools/jira_util.py`, and `tools/hoechstmass/`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.3 via ATT-6157 under Epic ATT-6141 to satisfy ASPICE pre-assessment finding B-12.
  3. *Root Reason for Existing Formulation*: Impact analysis was previously implicit or omitted in Stage 1 analyses.
  4. *Preservation of Core Invariants*: Zero changes to Android runtime code; pure Python 3 standard library; non-analysis gate workflows unaffected.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a Stage 1 analysis deliverable,
  • *When* `validate_impact_analysis_section()` runs,
  • *Then* it passes if and only if all 4 dimensions (Requirements, Architecture, Tests, Risks) are explicitly specified with non-empty content.
  • *Given* an `[Analysis]` subtask submitted for Gate 1 review,
  • *When* `gate-verdict` is called with `PASS`,
  • *Then* it verifies the deliverable contains a valid Impact Analysis section before allowing transition to Erledigt.
  • *Given* a non-analysis subtask (Gates 2..5),
  • *When* `gate-verdict` is called,
  • *Then* it executes normally without requiring Stage 1 impact analysis format.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; pure Python standard library retained; Rule 3 (`Erledigt` human-only gate) preserved.

### REQ-PRO-065: Living Documentation Sharding Parser Code-Span Pipe Immunity & Master Index Safety Guard [Verified]
- **Tests**: `TST-PRO-065`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: Robust character tokenizer `split_markdown_table_row(row)` in `tools/shard_living_docs.py`, 6-column and 7-column normalization in `parse_requirements_file` and `parse_tests_file`, and Master Index overwrite abort guard in `main()`.
- **Rationale**: Monolithic living documentation parsing in `tools/shard_living_docs.py` previously used naive `row.split("|")[1:-1]`. When table cells contain backticked code spans with pipes or logical OR (`||`, e.g. `code == 200 || code == 201`), raw pipe splitting injects extraneous columns, shifting column assignments and corrupting the `Tests` field with string fragments while discarding downstream columns. Furthermore, running the tool without guards when `docs/requirements.md` is already a Master Index would wipe all domain shards:
  1. *Code-Span & Escaped Pipe Immunity (`REQ-PRO-065.1`)*:
     • `tools/shard_living_docs.py` SHALL implement a table row tokenizer `split_markdown_table_row(row)` that parses table row cells by `|` while ignoring escaped pipes (`\|`) and any pipe characters residing inside inline code spans delimited by single or multiple backticks (`` `...` ``, ```` ``...`` ````).
  2. *Column Count Normalization (`REQ-PRO-065.2`)*:
     • `parse_requirements_file()` and `parse_tests_file()` SHALL handle both 6-column (`ID`, `Description`, `Rationale`, `Implementation`, `Tests`, `Status`) and 7-column (`ID`, `Title`, `Description`, `Rationale`, `Implementation`, `Tests`, `Status`) rows without index shifting.
  3. *Master Index Overwrite Safety Guard (`REQ-PRO-065.3`)*:
     • `tools/shard_living_docs.py` SHALL inspect the target source files (`docs/requirements.md` and `docs/tests.md`) before sharding. If either file is already a Master Index (e.g. contains `(Master Index)` or contains 0 requirement/test table rows), the tool SHALL abort immediately with exit code 1 and an explanatory error, unless an explicit `--force` flag is provided.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-065` (`REQ-PRO-065.1`–`REQ-PRO-065.3`). Targets `tools/shard_living_docs.py` and `tools/test_shard_living_docs.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6124` under Epic `ATT-6119`.
  3. *Root Reason for Existing Formulation*: Sharding was created in ATT-4594 without code-span tokenizer or Master Index detection.
  4. *Preservation of Core Invariants*: Existing 9-domain shard structure, 100% ID parity, multi-line living doc formatting, and zero changes to Android runtime code in `app/src/main/`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a markdown table row containing backticks with `||` (e.g. `binary \`code == 200 || code == 201\` check`),
  • *When* `split_markdown_table_row()` executes,
  • *Then* the pipe characters inside the backticks SHALL NOT split the cell, and the resulting column count SHALL match the true table schema without shifting.
  • *Given* an execution of `tools/shard_living_docs.py` against a repository where `docs/requirements.md` is a Master Index,
  • *When* run without `--force`,
  • *Then* the process SHALL abort with exit code 1 and prevent overwriting of domain shards.
  • *Given* regression test reproducing the pre-fix naive `row.split("|")` behavior,
  • *When* executed on the old splitting logic,
  • *Then* it fails (proving reproduction), and passes on `split_markdown_table_row()`.
- **Invariants**: Sharding preserves cell contents byte-identically; zero Android runtime changes; pure Python standard library.

### REQ-PRO-066: Living Documentation Unique Requirement & Test Identifier Governance [Verified]
- **Tests**: `TST-PRO-066`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py` (`verify_unique_ids()`, `--fail-on-duplicates`, `--enforce-unique`), `tools/test_verify_requirement_governance.py`.
- **Rationale**: Requirement and test identifiers (`### REQ-*`, `### TST-*`) across domain shards in `docs/requirements/` and `docs/tests/` must be globally unique to guarantee unambiguous bidirectional traceability and reliable ASPICE evidence tracking. Duplicate IDs cause link ambiguity in verification matrices and prevent automated traceability tooling from accurately resolving test coverage:
  1. *Duplicate Heading Detection (`REQ-PRO-066.1`)*:
     • `tools/verify_requirement_governance.py` SHALL scan all `.md` shard files under `docs/requirements/` and `docs/tests/` for requirement (`### REQ-*`) and test (`### TST-*`) heading identifiers.
     • For every identifier encountered more than once across or within domain shards, the verifier SHALL report each duplicate instance specifying its identifier, file path, and line number.
  2. *Legacy Duplicate Baseline Allowlist & CI Non-Regression (`REQ-PRO-066.2`)*:
     • To prevent breaking active CI during concurrent development prior to the remediation of the 11 known legacy duplicate IDs in ATT-6123, `tools/verify_requirement_governance.py` SHALL maintain a controlled baseline allowlist (`LEGACY_DUPLICATE_IDS`) of the 11 known pre-existing duplicates.
     • When running in standard verification mode, known legacy duplicates SHALL emit warning diagnostics without failing the process. Any net-new duplicate (an identifier collision not present in the legacy allowlist) SHALL immediately fail verification with exit code 1.
  3. *Strict Uniqueness Enforcement Flag (`REQ-PRO-066.3`)*:
     • `tools/verify_requirement_governance.py` SHALL support a command-line flag (`--enforce-unique` / `--fail-on-duplicates`) that activates strict zero-tolerance mode, causing verification to fail with exit code 1 whenever any duplicate identifier (including legacy duplicates) is detected.
  4. *Remediation of Legacy Duplicate Identifiers (`REQ-PRO-066.4`)*:
     • In ATT-6123, all 11 legacy duplicate heading identifiers SHALL be renumbered to unique sequential IDs (`REQ-DAT-043`, `REQ-DAT-044`, `REQ-MIG-051`, `REQ-UI-521`, `REQ-UI-522`, `REQ-UI-523`, `TST-DAT-039`, `TST-DAT-040`, `TST-MAP-070`, `TST-MIG-049`, `TST-UI-519`) with all test citations, code tags, and tooling synchronized, and `LEGACY_DUPLICATE_IDS` SHALL be emptied to enforce strict zero tolerance globally.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-066` (`REQ-PRO-066.1`–`REQ-PRO-066.4`). Targets `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6120` and `ATT-6123` under Epic `ATT-6119` (ASPICE CL2 – Evidence Integrity & Bidirectional Traceability).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 assessment of 2026-11-08 identified 11 undetected duplicate IDs (SWE.1 BP5, SWE.6 BP4).
  4. *Preservation of Core Invariants*: Existing master table parity, directory structure checks, Composable islands, repository encapsulation, and Chesterton's Fence archaeology checks remain untouched; pure Python 3 standard library; zero production Android runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* two heading definitions in `docs/requirements/*.md` or `docs/tests/*.md` share an ID,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it outputs an error listing the duplicate ID with all offending filenames and line numbers, and exits with code 1.
  • *Given* all headings have unique IDs,
  • *When* `verify_requirement_governance.py` runs (with or without `--enforce-unique`),
  • *Then* it outputs `PASS: All REQ and TST heading IDs are unique across living documentation shards.` and exits with code 0 (passing).
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-067: JUnit Test Results Archival & Evidence Integrity [Verified]
- **Tests**: `TST-PRO-067`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Under ASPICE SWE.4 BP, SWE.6 BP3, and SUP.8 (Remediation ID: A-10), verification evidence must be baseline-controlled, integrity-preserved, and retrievable per CI run and release tag. Local transient test reports via `docs/engineering/test_results` provide effortless developer inspection, while CI artifact uploads and release tag attachments ensure persistent, auditable verification evidence:
  1. *CI Branch Run JUnit Archival (`REQ-PRO-067.1`, .github/workflows/android-branch-build.yml)*:
     • `.github/workflows/android-branch-build.yml` SHALL execute an `actions/upload-artifact@v4` step with `if: always()` immediately following unit tests, archiving both JUnit XML reports (`app/build/test-results/testDebugUnitTest/`) and HTML test reports (`app/build/reports/tests/testDebugUnitTest/`).
  2. *Release Tag JUnit Test Results Packaging & Attachment (`REQ-PRO-067.2`, .github/workflows/android-release.yml)*:
     • `.github/workflows/android-release.yml` SHALL package unit test results into a versioned archive `junit-test-results-<tag>.zip` (or `.tar.gz`) named with the release tag and attach it to the GitHub Release via `softprops/action-gh-release@v2` alongside release APK and AAB binaries.
     • The release workflow SHALL also upload the test results as a workflow artifact.
  3. *Transition to Versioned Test Evidence Archival (`REQ-PRO-067.3`, docs/engineering/test_evidence)*:
     • The ephemeral `docs/engineering/test_results` symlink into transient build outputs is retired and replaced with persistent, version-controlled test and coverage evidence in `docs/engineering/test_evidence/` per `REQ-PRO-100`.
  4. *Governance & Contract Verification (`REQ-PRO-067.4`, ReleaseCiAndLintConfigContractTest.kt & tools/verify_requirement_governance.py)*:
     • `ReleaseCiAndLintConfigContractTest.kt` and `tools/verify_requirement_governance.py` SHALL verify workflow YAML presence and configuration, ensure `if: always()` is configured for CI unit test uploads, verify release archive attachment patterns, and enforce canonical layout rules for `docs/engineering/test_evidence/`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Modified requirement `REQ-PRO-067` (`REQ-PRO-067.3`, `REQ-PRO-067.4`). Targets `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `docs/engineering/test_results` (retired), `docs/engineering/test_evidence/`, `tools/verify_requirement_governance.py`, and `ReleaseCiAndLintConfigContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.4 via ATT-6137 under Epic ATT-6119 (ASPICE CL2 Remediation A-10); amended in Sprint 2026-46.8 via ATT-8144 under Epic ATT-8138 (ASPICE Finding M7).
  3. *Root Reason for Existing Formulation*: Historical CI workflows only uploaded lint and build binaries; local symlink provided quick inspection but lacked versioning and git baseline control.
  4. *Preservation of Core Invariants*: Local test inspection preserved via compact versioned markdown and JSON summaries in `docs/engineering/test_evidence/`; immutable baseline control achieved; zero production runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a CI branch build executing unit tests,
  • *When* the test execution step completes (pass or fail),
  • *Then* `actions/upload-artifact@v4` uploads JUnit XML and HTML reports (`if: always()`).
  • *Given* a release build triggered by a release tag,
  • *When* unit tests complete and release assets are published,
  • *Then* a versioned `junit-test-results-<tag>.zip` (or `.tar.gz`) archive is attached to the GitHub Release.
  • *Given* the repository checkout,
  • *When* inspecting `docs/engineering/`,
  • *Then* the ephemeral `test_results` symlink is retired and replaced with versioned evidence under `docs/engineering/test_evidence/`.
  • *Given* the automated contract tests and governance script,
  • *When* executed,
  • *Then* canonical directory structure and workflow YAML validity pass with 100% success.
- **Invariants**: Zero modifications to Android production runtime code in `app/src/main/`; Rule 67 canonical directory structure preserved.

### REQ-PRO-068: Developer Sensor Simulator Self-Test Harness & Honest System Boundary Specification [Verified]
- **Tests**: `TST-PRO-068`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemIntegrationTestContractTest.kt`, `docs/system/sys_integration_tests.md`
- **Rationale**: Under ASPICE SYS.4 / SUP.1 (Finding S-06, remediated for M6 honesty under `ATT-8157`), sensor simulator tools (`tools/ble_hr_simulator.py`, `tools/ble_power_simulator.py`, `tools/ble_radar_simulator.py`, `tools/fake_gps.py`, `tools/replay_workout.py`) require an explicit developer simulator self-test harness and honest documentation separating pure-Python simulator self-tests from real Android software integration (`INT-SWE-01..08`, `AppSmokeAndroidTest.kt`) and physical hardware-in-the-loop verification (`SYS.5`):
  1. *System Integration Boundary & Gap Disclosure (`REQ-PRO-068.1`, docs/system/sys_integration_tests.md)*:
     • `docs/system/sys_integration_tests.md` SHALL document external interfaces (`SYS-IF-01` BLE, `SYS-IF-02` ANT+, `SYS-IF-03` GNSS, `SYS-IF-05` Cloud), trace to `SYSREQ-TRK-*`, `SYSREQ-DEX-*`, and `SYS-EL-01..05`, and explicitly disclose that headless Python simulator tests do NOT execute the Android APK or physical RF hardware.
  2. *Simulator Self-Test Runner (`REQ-PRO-068.2`, tools/run_simulator_self_tests.py)*:
     • Renamed from `tools/run_system_integration_tests.py`, `tools/run_simulator_self_tests.py` SHALL execute deterministic pure-Python self-tests against the BLE simulator modules (`ble_hr_simulator`, `ble_power_simulator`, `ble_radar_simulator`) without claiming constant-arithmetic stubs represent Android integration or blocking releases (`--output` JSON optional).
  3. *Simulator Self-Test Runner Unit Suite (`REQ-PRO-068.3`, tools/test_simulator_self_tests.py)*:
     • Renamed from `tools/test_system_integration_tests.py`, `tools/test_simulator_self_tests.py` SHALL verify simulator self-test handlers, CLI `--output` arguments, and pure Python 3 stdlib compliance using `unittest`.
  4. *Contract Testing & Governance (`REQ-PRO-068.4`, SystemIntegrationTestContractTest.kt & verify_requirement_governance.py)*:
     • `SystemIntegrationTestContractTest.kt` SHALL verify `docs/system/sys_integration_tests.md` structural completeness, honest simulator-only gap disclosure, interface traceability, and existence of the simulator tools and `tools/run_simulator_self_tests.py` / `tools/test_simulator_self_tests.py`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-068` (`REQ-PRO-068.1`–`REQ-PRO-068.4`). Targets `docs/system/sys_integration_tests.md`, `tools/run_system_integration_tests.py` (renamed to `tools/run_simulator_self_tests.py`), `tools/test_system_integration_tests.py` (renamed to `tools/test_simulator_self_tests.py`), and `SystemIntegrationTestContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Originally created in Sprint 2026-46.4 via `ATT-6166` (`ATT-6142`); rescoped in Sprint `2026-11-17_01_Früh` via `ATT-8157` (`REQ-PRO-112`).
  3. *Root Reason for Existing Formulation*: `ATT-6166` sought repeatable headless sensor simulator checks in CI, but named and framed them as SYS.4 system integration tests (`SYS-INT-001..006`) despite executing zero Android code or emulator ADB workflows.
  4. *Preservation of Core Invariants*: Preserves pure-Python simulator self-testing, external interface traceability (`SYS-IF-01..05`, `SYSREQ-TRK-*`, `SYSREQ-DEX-*`), and zero `app/src/main/` modifications while eliminating misleading SYS.4 claims.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/system/sys_integration_tests.md`,
  • *When* inspected,
  • *Then* it documents external interfaces (`SYS-IF-01`..`05`), `SYSREQ-*` traceability, and explicitly classifies the Python runner as non-gating simulator self-tests alongside `INT-SWE-01..08` and manual `SYS.5`.
  • *Given* `tools/run_simulator_self_tests.py` and `tools/test_simulator_self_tests.py`,
  • *When* executed in Python,
  • *Then* simulator self-tests and `unittest` cases pass with exit code 0 using `--output` JSON export when requested.
  • *Given* `SystemIntegrationTestContractTest.kt`,
  • *When* executed via Gradle,
  • *Then* all contract tests pass with 100% success.
- **Invariants**: Zero Android production runtime code changes in `app/src/main/`; existing simulator scripts remain fully functional.

### REQ-PRO-069: System Verification Protocol & Real Sensor Hardware Reference Matrix Specification [Verified]
- **Tests**: `TST-PRO-069`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemVerificationProtocolContractTest.kt`
- **Rationale**: Under ASPICE SYS.5 (Finding S-07), system verification must validate product capabilities against system requirements (`SYSREQ-TRK-*`, `SYSREQ-DEX-*`) in the real operational target environment using a standardized hardware reference matrix, structured verification cases across diverse environmental conditions, objective pass/fail criteria, and formal release sign-off record templates:
  1. *Hardware Reference Matrix (`REQ-PRO-069.1`, docs/system/sys_verification_protocol.md)*:
     • `docs/system/sys_verification_protocol.md` SHALL specify a physical hardware reference matrix covering reference mobile devices (Google Pixel reference family, Android 14/15), BLE Heart Rate monitors (Polar H10, Garmin HRM-Pro), BLE/ANT+ Power meters (Favero Assioma Duo, Stages, Wahoo KICKR), Garmin Varia Cycling Radar (RTL515), and Barometric Altimeter / Multi-GNSS hardware.
  2. *Environmental Operating Conditions Matrix (`REQ-PRO-069.2`, docs/system/sys_verification_protocol.md)*:
     • The protocol SHALL define 5 quantified real-world operating environments: (E1) Urban Canyon (multipath GNSS reflection, building obstruction), (E2) Rural Road / High Speed (high-velocity vehicle approaches, continuous RF tracking), (E3) Alpine Climb & Barometric Variation (rapid elevation gradient $\ge 15\%$, pressure changes), (E4) Indoor Smart Trainer (stationary power/cadence, absence of GPS movement), and (E5) Extended Endurance & Battery Longevity ($\ge 3$ hours continuous multi-sensor tracking, battery drain rate $\le 8\%$/hr).
  3. *Structured System Verification Cases (`REQ-PRO-069.3`, docs/system/sys_verification_protocol.md)*:
     • The protocol SHALL specify formal system verification test cases (`SYS-VRF-001` through `SYS-VRF-008`) covering all system requirements (`SYSREQ-TRK-001..006` and `SYSREQ-DEX-001..006`).
     • Each verification case SHALL define prerequisite hardware/software setup, execution procedure, verifiable sensor telemetry, objective pass/fail criteria, and error recovery handling.
  4. *Data Integrity, Reconnection & Release Sign-Off Record (`REQ-PRO-069.4`, docs/system/sys_verification_protocol.md & docs/releases/<tag>/sys_verification_record.md)*:
     • The protocol SHALL define objective pass/fail criteria for data integrity (FIT/TCX export schema validity, Strava/Dropbox synchronization without corruption, sensor reconnection after RF dropout within exponential backoff schedule, $\le 1\%$ sample drop rate).
     • A release sign-off record template SHALL be provided under `docs/releases/<tag>/sys_verification_record.md` to record executed test cases, device/firmware serials, environment conditions, results, and approval signatures.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-069` (`REQ-PRO-069.1`–`REQ-PRO-069.4`). Targets `docs/system/sys_verification_protocol.md`, `docs/architecture.md`, and `SystemVerificationProtocolContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6167` under Epic `ATT-6142` (ASPICE CL2 Remediation S-07).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 assessment of 2026-11-08 rated SYS.5 as CL0 due to reliance on informal, ad-hoc walkthroughs without release-level system verification against system requirements.
  4. *Preservation of Core Invariants*: Zero modifications to Android production runtime code in `app/src/main/`; pure governance and verification tooling.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/system/sys_verification_protocol.md`,
  • *When* reviewed against SYS.5,
  • *Then* it contains the hardware reference matrix, environmental conditions matrix, verification cases covering all `SYSREQ-TRK-*` and `SYSREQ-DEX-*` requirements, objective criteria, and release sign-off template.
  • *Given* `SystemVerificationProtocolContractTest.kt`,
  • *When* executed via Gradle,
  • *Then* all contract assertions pass with 100% success.
- **Invariants**: Zero Android production runtime code changes in `app/src/main/`.

### REQ-PRO-070: Living Documentation Bidirectional Reference Integrity Governance [Verified]
- **Tests**: `TST-PRO-070`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py` (`find_dangling_references()`, `verify_dangling_references()`, `--fail-on-dangling`, `--enforce-links`), `tools/test_verify_requirement_governance.py`.
- **Rationale**: Citations between requirements and test cases across domain shards in `docs/requirements/` and `docs/tests/` must point to authentic, existing target headings (`### REQ-*`, `### TST-*`) to guarantee evidence integrity, bidirectional traceability, and ASPICE SWE.1 BP5 / SWE.6 BP4 compliance. Dangling references (pointing to non-existent tests or non-existent requirements) compromise traceability and prevent automated verification of test coverage:
  1. *Dangling TST Citation Detection in Requirements (`REQ-PRO-070.1`)*:
     • `tools/verify_requirement_governance.py` SHALL extract all cited test identifiers (`TST-*`) from the `Tests` field of every requirement in `docs/requirements/*.md` and verify that each cited test matches an existing `### TST-*` heading in `docs/tests/*.md`.
     • Any missing target identifier SHALL be flagged as a dangling test reference with source file, line number, requirement ID, and missing test ID.
  2. *Dangling REQ Citation Detection in Tests (`REQ-PRO-070.2`)*:
     • `tools/verify_requirement_governance.py` SHALL extract all cited requirement identifiers (`REQ-*`) from the `Requirements` (or `Requirement(s)`) field of every test in `docs/tests/*.md` and verify that each cited requirement matches an existing `### REQ-*` heading in `docs/requirements/*.md`.
     • Any missing target identifier SHALL be flagged as a dangling requirement reference with source file, line number, test ID, and missing requirement ID.
  3. *Legacy Dangling Reference Allowlist & CI Non-Regression (`REQ-PRO-070.3`)*:
     • To maintain non-breaking CI compatibility while existing legacy dangling links await scheduled remediation in A-08.x (ATT-6127..6135), `tools/verify_requirement_governance.py` SHALL maintain controlled baseline allowlists (`LEGACY_DANGLING_TST_REFS`, `LEGACY_DANGLING_REQ_REFS`).
     • In standard verification mode, known legacy dangling references SHALL emit warning diagnostics without failing the process. Any net-new dangling reference (outside the allowlists) SHALL immediately fail verification with exit code 1.
  4. *Strict Link Enforcement Flag (`REQ-PRO-070.4`)*:
     • `tools/verify_requirement_governance.py` SHALL support a command-line flag (`--enforce-links` / `--fail-on-dangling`) that triggers exit code 1 if ANY dangling reference (including legacy allowlisted references) is detected.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-070` (`REQ-PRO-070.1`–`REQ-PRO-070.4`). Targets `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6121` under Epic `ATT-6119` (ASPICE CL2 – Evidence Integrity & Bidirectional Traceability).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 assessment of 2026-11-08 identified 8 dangling TST citations and 11 dangling REQ citations (SWE.1 BP5, SWE.6 BP4).
  4. *Preservation of Core Invariants*: Existing master table parity, unique ID checks, architecture validation, Composable island checks, and repository encapsulation remain untouched; pure Python 3 standard library; zero production Android runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a requirement cites a non-existent `TST-*` ID or a test cites a non-existent `REQ-*` ID outside the legacy allowlist,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it outputs an error identifying the dangling reference with source file, line number, and missing ID, and exits with code 1.
  • *Given* `--enforce-links` or `--fail-on-dangling` is enabled and any dangling link exists,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it fails with exit code 1 reporting all dangling references.
  • *Given* all citations resolve to existing headings (or match the legacy allowlist in default mode),
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it outputs a PASS diagnostic and exits with code 0.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-071: Living Documentation Bidirectional REQ-TST Traceability & Code Coverage Reporting [Verified]
- **Tests**: `TST-PRO-071`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py` (`calculate_traceability_coverage()`, `--coverage`, `--coverage-json`, `--min-req-tst-coverage`, `--min-tst-code-coverage`, `--max-code-without-spec`, `--min-bidirectional-coverage`), `tools/test_verify_requirement_governance.py`.
- **Rationale**: ASPICE SWE.6 BP4 (Verify Software Unit) and SWE.4 (Software Unit Verification) require bidirectional traceability between software requirements, test specifications, and verified test code. Coverage reporting identifies gaps and allows CI ratcheting so progress can be monitored and gated:
  1. *Category 1: REQs Without TST Citation (`REQ-PRO-071.1`)*:
     • `tools/verify_requirement_governance.py` SHALL scan all `docs/requirements/*.md` shards and identify all requirements whose `Tests` field contains no valid test citation (empty, None, or absent).
  2. *Category 2: TSTs Without Test Code (`REQ-PRO-071.2`)*:
     • `tools/verify_requirement_governance.py` SHALL scan all `docs/tests/*.md` shards and identify all `### TST-*` headings that have no corresponding test code tag in `app/src/test/`.
  3. *Category 3: Code Tags Without Spec (`REQ-PRO-071.3`)*:
     • `tools/verify_requirement_governance.py` SHALL scan `app/src/test/` for all test code tags (`TST-*`) and identify any tagged base test IDs that do not exist as valid headings in `docs/tests/*.md`.
  4. *Category 4: TSTs Not Cited Back by Their REQ (`REQ-PRO-071.4`)*:
     • `tools/verify_requirement_governance.py` SHALL analyze cross-citations and identify every test specification (`TST-*`) whose cited requirement does not cite that test back in its `Tests` field.
  5. *Structured Report Generation & Configurable Threshold Gates (`REQ-PRO-071.5`)*:
     • `tools/verify_requirement_governance.py` SHALL support generating structured Markdown and JSON reports detailing counts, totals, and percentages for all 4 categories.
     • The verifier SHALL support configurable threshold ratchets (`--min-req-tst-coverage`, `--min-tst-code-coverage`, `--max-code-without-spec`, `--min-bidirectional-coverage`) to enforce CI quality gates.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-071` (`REQ-PRO-071.1`–`REQ-PRO-071.5`). Targets `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6122` under Epic `ATT-6119` (ASPICE CL2 – Evidence Integrity & Bidirectional Traceability).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 pre-assessment identified 581 TSTs never cited back, 273 spec TSTs without test code, and 159 code tags missing from spec.
  4. *Preservation of Core Invariants*: Existing verifier routines (table parity, duplicate IDs, dangling references, tripwires) remain untouched; pure Python 3 standard library; zero Android runtime modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `--coverage` is invoked on the repository,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it outputs a Markdown matrix report of the 4 gap categories with counts, totals, and percentages.
  • *Given* `--coverage-json` is specified,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it outputs structured JSON containing exact metric numbers and category item listings.
  • *Given* a coverage threshold is configured and repository telemetry falls below that threshold,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it exits with code 1 and outputs a descriptive gate violation error.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-072: Release Manager System Verification Evidence Integration & Release Gating Governance [Verified]
- **Tests**: `TST-PRO-072`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`, `docs/architecture.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseManagerSystemEvidenceContractTest.kt`
- **Rationale**: Under ASPICE SYS.5 and SUP.8 (Finding S-08, updated for evidence honesty under `ATT-8157`), release decisions and release checklists must be gated strictly on real software/integration verification (`testDebugUnitTest` including `INT-SWE-01..08`, CI `AppSmokeAndroidTest.kt`) and authentic hardware-in-the-loop SYS.5 system verification records (`docs/releases/<tag>/sys_verification_record.md`), rather than synthetic Python simulator JSON (`system_integration_results.json`):
  1. *Mandatory System Evidence Gate Specification (`REQ-PRO-072.1`, .agents/skills/release-manager/SKILL.md)*:
     • `.agents/skills/release-manager/SKILL.md` SHALL specify mandatory release verification gates requiring unit/software integration tests (`INT-SWE-01..08` + CI `AppSmokeAndroidTest.kt`), SYS.5 System Verification Protocol sign-off (`docs/releases/<tag>/sys_verification_record.md` per `docs/system/sys_verification_protocol.md`), and `docs/releases/<tag>/verification_summary.md` — without mandating `system_integration_results.json` as a blocking release gate.
  2. *Release Tagging Blocking Gate (`REQ-PRO-072.2`, .agents/skills/release-manager/SKILL.md)*:
     • The release checklist and step-by-step procedures in `.agents/skills/release-manager/SKILL.md` SHALL explicitly block creating release candidate tags (`V<versionName>__<versionCode>`) and Google Play Store distribution if `sys_verification_record.md` or `verification_summary.md` is missing, incomplete, or contains failing verdicts / unapproved deviations.
  3. *Standardized Release Evidence Directory & Template (`REQ-PRO-072.3`, docs/releases/)*:
     • `docs/releases/README.md` and `docs/releases/TEMPLATE.md` SHALL define `docs/releases/<tag>/` layout (`sys_verification_record.md`, `verification_summary.md`, optional `release_dossier.md`), explicitly marking `system_integration_results.json` retired/non-gating.
  4. *Release Manager System Evidence Contract Testing (`REQ-PRO-072.4`, ReleaseManagerSystemEvidenceContractTest.kt)*:
     • `ReleaseManagerSystemEvidenceContractTest.kt` SHALL verify that `.agents/skills/release-manager/SKILL.md`, `docs/releases/`, and `docs/architecture.md` §6.4 enforce `SYS.5` / `verification_summary.md` blocking gates and do NOT mandate fake `system_integration_results.json` gating.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-072` (`REQ-PRO-072.1`–`REQ-PRO-072.4`). Targets `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`, `docs/architecture.md`, and `ReleaseManagerSystemEvidenceContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Originally created in Sprint 2026-46.4 via `ATT-6169` (`ATT-6142`); updated in Sprint `2026-11-17_01_Früh` via `ATT-8157` (`REQ-PRO-112`).
  3. *Root Reason for Existing Formulation*: `ATT-6169` gated releases on `system_integration_results.json` alongside `sys_verification_record.md`, but `system_integration_results.json` came from pure-Python simulator arithmetic checks and `SKILL.md` even passed an invalid `--output-json` flag.
  4. *Preservation of Core Invariants*: Preserves the canonical 10-step release process (`ATT-170`), mandatory `SYS.5` real-device sign-off (`sys_verification_record.md`), `verification_summary.md` blocking gate, and zero `app/src/main/` changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`, and `docs/releases/TEMPLATE.md`,
  • *When* inspected,
  • *Then* they mandate `docs/releases/<tag>/sys_verification_record.md` and `verification_summary.md` as blocking release gates and do not treat `system_integration_results.json` as a blocking SYS.4 gate.
  • *Given* release candidate preparation,
  • *When* `sys_verification_record.md` or `verification_summary.md` has open deviations or missing sign-off,
  • *Then* tag creation and Play Store upload are blocked.
  • *Given* `ReleaseManagerSystemEvidenceContractTest.kt`,
  • *When* executed via Gradle,
  • *Then* all assertions pass with 100% success.
- **Invariants**: Zero Android production runtime code changes in `app/src/main/`.

### REQ-PRO-073: Evidence-Based Living Requirement Status Model and Governance Verification [Verified]
- **Tests**: `TST-PRO-073`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py` (`verify_master_table_parity()`, `recalculate_master_index_tables()`, `verify_requirement_evidence_status()`, `--sync-indexes`, `--check-evidence`, `--enforce-evidence`), `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `tools/test_verify_requirement_governance.py`, `docs/project_governance.md`.
- **Rationale**: ASPICE SWE.1 (Software Requirements Analysis), SWE.6 BP3 (Verify Software Units), and GP 2.2 require work product status claims to be grounded in controlled, versioned evidence, preventing status inflation:
  1. *Status Lifecycle Taxonomy (`REQ-PRO-073.1`)*:
     • Requirements and test specifications SHALL use multi-line headings ending with an explicit status: `[Planned]`, `[Open]`, `[Implemented]`, or `[Verified]`.
     • `[Planned]` / `[Open]`: Requirement is specified, but no verified test evidence or passing automated test exists yet.
     • `[Implemented]`: Production code exists in the repository, but automated test evidence (`TST-*`) is pending, incomplete, unintegrated, or failing.
     • `[Verified]`: Requires >= 1 authentic test specification (`TST-*`) with passing automated test code or formal archived verification record.
  2. *Master Index Table 4-Column Format (`REQ-PRO-073.2`)*:
     • Master index tables in `docs/requirements.md` and `docs/tests.md` SHALL use the 4-column summary format: `Total | Verified | Implemented | Planned / Open`.
  3. *Automated Index Synchronization (`REQ-PRO-073.3`)*:
     • `tools/verify_requirement_governance.py --sync-indexes` and `verify_master_table_parity()` SHALL support parsing and synchronizing `[Implemented]` status alongside `[Verified]` and `[Planned]` / `[Open]` with 100% mathematical parity across all 9 domain shards.
  4. *Evidence-Backed Verification Rule (`REQ-PRO-073.4`)*:
     • `tools/verify_requirement_governance.py` SHALL verify that any requirement claiming `[Verified]` cites >= 1 existing TST ID. In default CI checks (`verify_governance()`), any new or modified requirement claiming `[Verified]` without an existing TST ID SHALL fail validation. Under full-repository gating (`--enforce-evidence`), any requirement claiming `[Verified]` without valid test evidence SHALL fail.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-073` (`REQ-PRO-073.1`–`REQ-PRO-073.4`). Targets `tools/verify_requirement_governance.py` and `AspiceSweAuditContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6126` under Epic `ATT-6119` (ASPICE CL2 – Evidence Integrity & Bidirectional Traceability). Preceding: ATT-6122 (commit `687e8388`, traceability coverage reporting) and ATT-6137 (commit `ddd1024a`, release JUnit archival).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 pre-assessment identified status inflation (98% `[Verified]` despite 59% lacking tests). Adding `[Implemented]` and 4-column master tables provides evidence-based status grounding.
  4. *Preservation of Core Invariants*: 100% parity across all 9 domain shards; pure Python 3 standard library; zero Android runtime modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a REQ claims `[Verified]` without citing an existing TST ID,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it fails with a descriptive error.
  • *Given* a REQ claims `[Verified]` and cites an existing TST ID backed by test code,
  • *When* `verify_requirement_governance.py` runs,
  • *Then* it passes.
  • *Given* living doc shards with `[Implemented]` headings,
  • *When* `python3 tools/verify_requirement_governance.py --sync-indexes` runs,
  • *Then* master tables in `docs/requirements.md` and `docs/tests.md` reflect the 4-column format with 100% parity.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-074: Release Verification Summary Generation per Tag [Verified]
- **Tests**: `TST-PRO-074`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/generate_release_verification_summary.py`, `tools/test_generate_release_verification_summary.py`, `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`
- **Rationale**: Under ASPICE SWE.6 BP5 (Finding A-11, updated for `ATT-8157` release gate honesty and `ATT-8200` gate/key/tag-path remediation), release decisions must be based on recorded, baseline-controlled verification evidence. A standalone generator script SHALL consolidate unit/integration test counts/results, bidirectional requirement-to-test traceability matrices, optional informational simulator records (when present), and hardware-in-the-loop system verification protocol sign-off records (SYS.5) into an authoritative Markdown summary per release dossier (`docs/releases/<dossier_tag>/verification_summary.md`), explicitly highlighting all deviations requiring human approval:
  1. *Automated Release Verification Summary CLI & Tag Normalization (`REQ-PRO-074.1` [Verified (ATT-8200)], tools/generate_release_verification_summary.py)*:
     • `tools/generate_release_verification_summary.py` SHALL provide a command-line interface accepting `--tag <TAG>` (either `V<versionName>` or canonical CI tag `V<versionName>__<versionCode>`, e.g. `V5.0.0__273`), optional `--commit <SHA>` (defaulting to current HEAD), optional `--out <PATH>` (defaulting to `docs/releases/<dossier_tag>/verification_summary.md`), and optional threshold parameters (`--min-req-tst-coverage`, `--min-tst-code-coverage`, `--min-bidirectional-coverage`, `--max-code-without-spec`).
     • When `--tag` follows `V<versionName>__<versionCode>`, the generator SHALL normalize the dossier folder to `V<versionName>` (`docs/releases/V<versionName>/`, unless `docs/releases/<raw_tag>/` explicitly exists) while recording the full raw release tag, extracted `versionCode`, and resolved dossier folder in the summary header.
  2. *Unit & Regression Test Evidence Aggregation (`REQ-PRO-074.2`, tools/generate_release_verification_summary.py)*:
     • The generator SHALL aggregate total unit/integration test count, passed, failed, and skipped tests from `app/build/test-results/testDebugUnitTest/` or test archive files, checking raw-tag `build-evidence/junit-test-results-<raw_tag>.zip` first (matching CI workflow artifact naming) with fallback to `build-evidence/junit-test-results-<dossier_tag>.zip` (per ATT-6137).
  3. *Bidirectional REQ-TST Traceability Matrix Aggregation (`REQ-PRO-074.3` [Verified (ATT-8200)], tools/generate_release_verification_summary.py)*:
     • The generator SHALL query and embed bidirectional requirement-to-test coverage data via `tools/verify_requirement_governance.py --coverage-json` (per ATT-6122), reading exact `TraceabilityCoverageReport.to_dict()` keys (`category_1_reqs_without_tst`, `category_2_tsts_without_code`, `category_3_code_tags_without_spec`, `category_4_tsts_not_cited_back`) and parsing `stdout` JSON cleanly even when subprocess fallback exits `1` on a threshold failure.
  4. *System Verification Status & Non-Blocking Legacy Simulator Summary (`REQ-PRO-074.4` [Verified (ATT-9495)], tools/generate_release_verification_summary.py)*:
     • The generator SHALL parse and gate on SYS.5 System Verification Protocol sign-off records (`docs/releases/<dossier_tag>/sys_verification_record.md` per `ATT-6167`, resolved via normalized dossier tag), requiring both distinct formal QA roles (`System Verification Engineer` and `Quality Gatekeeper`) with valid signer names and `YYYY-MM-DD` dates while rejecting blank, template (`<...>`), `_{2,}`, and case-insensitive `[AWAITING` / `[PENDING` placeholders (`has_signoff=False` with an explicit open deviation, matching PO attestation validation per `ATT-9495` / Finding K1-R). `collect_sys4_summary()` SHALL treat `docs/releases/<dossier_tag>/system_integration_results.json` as **optional non-blocking simulator/legacy telemetry** (raising zero missing-file deviation and never gating or falsely certifying Android app SYS.4 pass status if absent or legacy).
  5. *Open Deviations, Human Approval Gating & Release Gate Check (`REQ-PRO-074.5` [Verified (ATT-9495)], tools/generate_release_verification_summary.py)*:
     • The generator SHALL evaluate whether any unit/integration test failure, missing/incomplete SYS.5 evidence, or coverage gate failure exists—capturing **both** `"ERROR:"` (e.g. `"ERROR: Gate violated: ..."`) and `"FAIL:"` diagnostics from `verify_coverage_thresholds()` plus a fallback deviation whenever `gate_ok` is `False`—enumerate all violations under `Deviations Requiring Human Approval`, assign `BLOCKED / REQUIRES HUMAN APPROVAL` (or `PASS (READY FOR RELEASE)` when empty), and exit non-zero under `--fail-on-deviations`.
     • Additionally, `--check-release-gate` (with optional `--commit`, `--require-signed-deviations`, and `--fresh-summary`) SHALL perform a read-only release gate check verifying `docs/releases/<dossier_tag>/verification_summary.md` exists, enforces `>=7`-char hex `--commit` binding (accepting an ancestor commit under `--require-signed-deviations` strictly when all changes since `Baseline Commit` reside under `docs/releases/`), has zero unchecked deviations, covers every live deviation in `--fresh-summary`, and reports `PASS (READY FOR RELEASE)` (or carries explicit human-signed deviation approval with all deviations checked `[x]` and anchored Section 7 human authorization sign-off per `ATT-9495` / `SWER-05`), wired into `.github/workflows/android-release.yml` and `.agents/skills/release-manager/SKILL.md`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-074` (`REQ-PRO-074.1`–`REQ-PRO-074.5`). Targets `tools/generate_release_verification_summary.py`, `tools/test_generate_release_verification_summary.py`, `.agents/skills/release-manager/SKILL.md`, and `docs/releases/README.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via `ATT-6138` (`dc7b3d61`), building on `ATT-6137`, `ATT-6122`, `ATT-6166`, `ATT-6167`, `ATT-6169`; `REQ-PRO-074.4` updated in Sprint `2026-11-17_01_Früh` via `ATT-8157` (`1750ab64`, `REQ-PRO-112`); sharded in `ATT-8206` (`f55c9fee`); refined in `ATT-8200`.
  3. *Root Reason for Existing Formulation*: `collect_coverage_summary()` originally filtered only `FAIL:` prefixes and queried stale `category_3_code_without_spec`/`category_4_tst_without_req_citation` keys, while tag lookup assumed `docs/releases/<tag>/` matched raw Git tags rather than `V<versionName>`.
  4. *Preservation of Core Invariants*: Preserves unit test, traceability coverage, and SYS.5 sign-off blocking gates, `REQ-PRO-112` non-gating simulator rules, raw-tag `junit-test-results-<raw_tag>.zip` CI compatibility, `ReleaseManagerSystemEvidenceContractTest.kt` constraints, pure Python 3 stdlib CLI, and zero `app/src/main/` runtime changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `verify_coverage_thresholds()` emitting `"ERROR: Gate violated: ..."` or non-zero `category_3_code_tags_without_spec` / `category_4_tsts_not_cited_back` counts,
  • *When* `tools/generate_release_verification_summary.py --fail-on-deviations` executes (direct or subprocess fallback),
  • *Then* `overall_status` is `BLOCKED / REQUIRES HUMAN APPROVAL`, the script exits non-zero, and exact `cat3`/`cat4` gap data is preserved.
  • *Given* canonical Git tag `V5.0.0__273` and dossier directory `docs/releases/V5.0.0/`,
  • *When* `tools/generate_release_verification_summary.py --tag V5.0.0__273` executes,
  • *Then* it reads `docs/releases/V5.0.0/sys_verification_record.md`, writes `docs/releases/V5.0.0/verification_summary.md` with full tag + `versionCode` metadata, and finds `junit-test-results-V5.0.0__273.zip` when present.
  • *Given* valid unit test evidence, traceability coverage, and signed `sys_verification_record.md` without `system_integration_results.json`,
  • *When* `tools/generate_release_verification_summary.py --tag <TAG>` executes,
  • *Then* `docs/releases/<dossier_tag>/verification_summary.md` reports `PASS (READY FOR RELEASE)` with zero missing-SYS.4 deviations, and `tools/test_generate_release_verification_summary.py` passes 100%.
- **Invariants**: Zero Android production runtime code changes in `app/src/main/`; `Localization Parity: N/A - no UI strings`.

### REQ-PRO-075: Requirement Shards Tests Field Format & Machine-Readable Traceability Integrity [Verified]
- **Tests**: `TST-PRO-075`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.1 BP1 and evidence integrity governance, requirement-to-test traceability must be machine-checkable and unambiguous across all living documentation shards. The system SHALL enforce that the `Tests:` field of every requirement in `docs/requirements/*.md` contains strictly valid backticked test identifiers or standardized non-executable placeholders, preventing truncated sentence fragments, dangling code checks, misplaced production source files, or inline metadata:
  1. *Permitted Syntax Format (`REQ-PRO-075.1`, tools/verify_requirement_governance.py)*:
     • The `Tests:` field of every requirement section SHALL consist exclusively of a comma-separated sequence of backticked test identifiers conforming to regex pattern `` `TST-[A-Z0-9_-]+` `` or recognized placeholders (`None`, `Planned`, `Review`, `Manual inspection`).
     • Production source code files (`.kt`, `.java`, `.xml`), unclosed backticks, dangling boolean/code expressions (`code == ...`), and trailing pipe annotations (`| **Tickets**: ...`) SHALL NOT appear in the `Tests:` field.
  2. *Automated Governance Verifier Enforcement (`REQ-PRO-075.2`, tools/verify_requirement_governance.py)*:
     • `tools/verify_requirement_governance.py` SHALL include `verify_tests_field_format(repo_root=None)` as a mandatory verification gate during CI runs.
     • Any non-conforming line SHALL be reported with its relative shard path, line number, requirement ID, and offending content, causing the verifier to exit with a non-zero exit code.
  3. *Living Documentation & Master Table Synchronization (`REQ-PRO-075.3`)*:
     • All living requirement shards (`docs/requirements/*.md`) and master index tables (`docs/requirements.md`) SHALL maintain 100% parity with zero format violations.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-075` (`REQ-PRO-075.1`–`REQ-PRO-075.3`). Targets `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, and `docs/requirements/*.md`. References `REQ-PRO-028` and `REQ-PRO-065`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6125` under Epic `ATT-6119` (ASPICE CL2 Remediation A-06). Builds on `c9c2d428` (`ATT-6124`).
  3. *Root Reason for Existing Formulation*: Historical sharding in `06990c88` split rows with code-span pipes and conflated 6-column and 7-column table rows, shifting implementation files and sentence fragments into `Tests:`.
  4. *Preservation of Core Invariants*: 100% requirement ID uniqueness, living doc multi-line formatting, and master table parity invariants remain preserved. Zero changes to Android runtime code in `app/src/main/`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* all requirement shards under `docs/requirements/*.md`,
  • *When* `tools/verify_requirement_governance.py` validates `Tests:` field syntax,
  • *Then* zero format violations are detected.
  • *Given* a requirement containing a non-TST string, source file reference, or dangling syntax in `Tests:`,
  • *When* `verify_tests_field_format()` evaluates the shard,
  • *Then* a failure is recorded with exact file, line, and REQ ID, and execution fails.
  • *Given* `tools/test_verify_requirement_governance.py`,
  • *When* executed via pytest/unittest,
  • *Then* 100% of unit tests pass.
- **Invariants**: Zero Android production runtime code changes in `app/src/main/`.

### REQ-PRO-076: Bidirectional System-to-Software Requirement Traceability and Governance Verification [Verified]
- **Tests**: `TST-PRO-076`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system/system_software_traceability.md`, `docs/project_governance.md`
- **Rationale**: Under ASPICE SYS.2 BP5 and SWE.1 BP5 (Remediation S-04 / ATT-6163), software requirements must not exist in isolation. Every software requirement SHALL either trace to an authentic system requirement (`SYSREQ-*`) or be formally classified as software-derived with documented rationale:
  1. *Bidirectional System-to-Software Traceability Matrix (`REQ-PRO-076.1`)*:
     • The system engineering baseline SHALL establish explicit bidirectional traceability matrices between system requirements (`SYSREQ-TRK-001`..`006`, `SYSREQ-DEX-001`..`006`) and refining software requirements in `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, and `docs/system/system_software_traceability.md`.
  2. *Domain & Prefix Tailoring Rules (`REQ-PRO-076.2`)*:
     • Process governance (`docs/project_governance.md` and `docs/system/system_software_traceability.md`) SHALL define formal tailoring rules classifying purely internal UI, theme, calculation, and process requirement prefixes (`UI`, `UNT`, `PER`, `PERF`, `SPT`, `LOC`, `MON`, `PRI`, `SET`, `REV`, `STP`, `ARC`, `BLD`, `BUG`, `INT`, `LIV`, `LOG`, `MAN`, `NFR`, `PRO`, `REG`, `SEC`, `STB`, `STR`, `TOOL`, `TST`) as software-derived (`[SWE-Derived]`) with documented architectural rationale.
  3. *Automated Verification of Cited SYSREQ Existence (`REQ-PRO-076.3`)*:
     • `tools/verify_requirement_governance.py` SHALL verify that every `SYSREQ-*` identifier cited in living requirements or traceability matrices exists as a declared system requirement in `docs/system/sysreq_*.md`. Any dangling or invalid SYSREQ reference SHALL trigger verification failure.
  4. *SYSREQ Refinement Coverage Verification (`REQ-PRO-076.4`)*:
     • `tools/verify_requirement_governance.py` SHALL verify that 100% of declared system requirements are refined by $\ge 1$ software requirement, reporting unrefined system requirements and failing verification if any system requirement is unrefined.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-076` (`REQ-PRO-076.1`–`REQ-PRO-076.4`). Targets `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system/system_software_traceability.md`, and `docs/project_governance.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6163` under Epic `ATT-6142` (ASPICE CL2 Remediation S-04). Builds on `88525c79` (ATT-6121) and SYS.2 foundations `b5e7d58f` (ATT-6160) and `95eb871b` (ATT-6161).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 assessment finding S-04 identified that SWE requirements stood alone without machine-checked linkage to parent system requirements.
  4. *Preservation of Core Invariants*: Zero Android production runtime code changes in `app/src/main/`; pure Python 3 standard library CLI; living documentation master index mathematical parity preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* software requirements and traceability matrices citing `SYSREQ-*` IDs,
  • *When* `tools/verify_requirement_governance.py` runs,
  • *Then* all cited SYSREQs must exist in `docs/system/sysreq_*.md`, all declared SYSREQs must be covered by $\ge 1$ software requirement, and software requirements with tailored prefixes are classified as derived.
  • *Given* a requirement citing a non-existent `SYSREQ-XXX`,
  • *When* `tools/verify_requirement_governance.py` runs,
  • *Then* it fails with a descriptive dangling SYSREQ reference error.
  • *Given* `tools/test_verify_requirement_governance.py`,
  • *When* executed via pytest/unittest,
  • *Then* 100% of unit tests pass.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-077: Requirement Priority, Type, and Verification Method Specification & Governance [Verified]
- **Tests**: `TST-PRO-077`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `.agents/skills/stage2-req-test-spec/SKILL.md`, `.agents/skills/stage2-req-test-spec/templates/test_spec_template.md`, `docs/requirements.md`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.1 BP2 (Remediation A-09 / ATT-6136), software requirements must define explicit priority, type (functional vs. non-functional), and verification method attributes. Without these attributes, requirements cannot be systematically prioritized, non-functional requirements cannot be programmatically tracked, and verification methods cannot be audited:
  1. *Requirement Template Standardization (`REQ-PRO-077.1`)*:
     • The Stage 2 engineering lifecycle skill (`.agents/skills/stage2-req-test-spec/SKILL.md`), test specification deliverable template (`templates/test_spec_template.md`), and living requirements developer guidelines (`docs/requirements.md`) SHALL define and enforce mandatory presence of three core attributes in the requirement header metadata:
       - **Priority**: `Critical`, `High`, `Medium`, or `Low`.
       - **Type**: `Functional` or `Non-Functional`.
       - **Verification Method**: `Unit`, `Integration`, `On-Device Manual`, `Review`, `Formal Analysis` (or composite list thereof).
  2. *Automated Attribute Verification Tooling (`REQ-PRO-077.2`)*:
     • `tools/verify_requirement_governance.py` SHALL implement `verify_requirement_attributes()` to parse requirement sections across all domain shards (`docs/requirements/*.md`) and inspect for presence of `- **Priority**:`, `- **Type**:`, and `- **Verification Method**:`, validating values against their permitted domain vocabularies.
  3. *Legacy Requirement Warning Tolerance & Diff Enforcement (`REQ-PRO-077.3`)*:
     • In default verification mode, existing legacy requirements that have not yet had attributes backfilled SHALL emit warning diagnostics without failing the process.
     • Any newly added or modified requirement identified in the git diff against the baseline branch SHALL strictly mandate valid Priority, Type, and Verification Method attributes; missing or invalid attributes SHALL immediately fail verification with exit code 1.
  4. *Strict Attribute Enforcement CLI Flag (`REQ-PRO-077.4`)*:
     • `tools/verify_requirement_governance.py` SHALL support `--enforce-attributes` / `--fail-on-missing-attributes` command-line flags causing verification to exit with code 1 if ANY requirement in the repository lacks valid Priority, Type, or Verification Method attributes.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-077` (`REQ-PRO-077.1`–`REQ-PRO-077.4`). Targets `tools/verify_requirement_governance.py`, `.agents/skills/stage2-req-test-spec/SKILL.md`, `templates/test_spec_template.md`, and `docs/requirements.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6136` under Epic `ATT-6119` (ASPICE CL2 – Evidence Integrity & Bidirectional Traceability, Remediation A-09).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 assessment finding A-09 identified that requirements had no priority, no type (functional/non-functional), and no verification method.
  4. *Preservation of Core Invariants*: Existing master table parity, unique ID checks, dangling reference checks, and Python 3 stdlib execution preserved; zero production Android runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* any newly authored or modified requirement in the git diff,
  • *When* `tools/verify_requirement_governance.py` runs,
  • *Then* missing Priority, Type, or Verification Method fails verification with exit code 1.
  • *Given* legacy requirements without attributes,
  • *When* `tools/verify_requirement_governance.py` runs in default mode,
  • *Then* warning diagnostics are emitted without failing verification.
  • *Given* `--enforce-attributes` / `--fail-on-missing-attributes`,
  • *When* `tools/verify_requirement_governance.py` runs,
  • *Then* any missing attribute in the entire repository fails verification.
  • *Given* `tools/test_verify_requirement_governance.py`,
  • *When* executed via pytest/unittest,
  • *Then* 100% of unit tests pass.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-079: Aftermath Reviews Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-079`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_aftermath_reviews.md`, `docs/tests/tst_aftermath_reviews.md`, `ZoneDistributionCardTest.kt`, `tools/verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.2 (ATT-6128), all requirements in the `aftermath_reviews` domain shard must link to valid, existing test specifications in `docs/tests/tst_aftermath_reviews.md` with verified test code implementations in `app/src/test/` or be downgraded to `[Implemented]` per REQ-PRO-073. Bidirectional reference integrity must guarantee that every referenced TST cites all of its parent REQs back with zero dangling references:
  1. *Complete TST Coverage & Evidence Verification (`REQ-PRO-079.1`)*:
     • Every requirement in `docs/requirements/req_aftermath_reviews.md` SHALL cite one or more valid, existing backticked `TST-*` IDs in its `Tests:` field.
     • All 12 `REQ-REV-*` requirements SHALL retain `[Verified]` status backed by automated unit, contract, or architecture tests in `app/src/test/`.
  2. *Bidirectional Citation Integrity (`REQ-PRO-079.2`)*:
     • Every test specification in `docs/tests/tst_aftermath_reviews.md` SHALL be cited back by 100% of the requirements it declares in its `Requirement(s):` field (`REQ-REV-002` SHALL cite `TST-REV-005` in addition to `TST-REV-002`).
     • Zero dangling references SHALL exist within the `aftermath_reviews` domain.
  3. *Test Code Tag Synchronization (`REQ-PRO-079.3`)*:
     • All 13 test specifications in `docs/tests/tst_aftermath_reviews.md` SHALL have corresponding test code tags recognized by `verify_requirement_governance.py --coverage`, including `TST-REV-009` tagged in `ZoneDistributionCardTest.kt`.
  4. *Attribute Compliance & Header Parity (`REQ-PRO-079.4`)*:
     • All requirements in `docs/requirements/req_aftermath_reviews.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
     • Domain shard headers SHALL reflect accurate totals (`Total Requirements: 12`, `Total Tests: 13`) in 100% parity with master index tables.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-079` (`REQ-PRO-079.1`–`REQ-PRO-079.4`). Targets `docs/requirements/req_aftermath_reviews.md`, `docs/tests/tst_aftermath_reviews.md`, and test tags.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6128` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.2).
  3. *Root Reason for Existing Formulation*: Baseline assessment identified evidence and back-link gaps in the aftermath reviews domain shards following incremental feature expansions.
  4. *Preservation of Core Invariants*: Full functional test suite execution, master table mathematical parity, and pure Python 3 stdlib execution preserved with zero production Android APK modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_aftermath_reviews.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* 100% of requirements cite valid TSTs, 100% of TSTs have test code tags, and 100% of TSTs are cited back by all referenced REQs.
  • *Given* `docs/requirements/req_aftermath_reviews.md` and `docs/tests/tst_aftermath_reviews.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected.
  • *Given* `tools/verify_requirement_governance.py --sync-indexes`,
  • *When* executed,
  • *Then* master index tables achieve 100% mathematical parity.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-078: Living Documentation Tracking Cockpit Test Evidence Integrity & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-078`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/requirements/req_tracking_cockpit.md`, `docs/tests/tst_tracking_cockpit.md`, `docs/project_governance.md`
- **Rationale**: Under ASPICE SWE.1 BP5 and SWE.6 BP4 (Remediation A-08.1 / ATT-6127), requirements in the Tracking Cockpit domain must maintain verified test evidence, 0 dangling references, and complete bidirectional linkage:
  1. *Tracking Cockpit Test Citation Completeness (`REQ-PRO-078.1`)*:
     • Every requirement in `docs/requirements/req_tracking_cockpit.md` SHALL cite at least one valid, existing `TST-*` identifier in its `Tests:` field, achieving $\ge 95\%$ test citation coverage.
  2. *Bidirectional Linkage Parity (`REQ-PRO-078.2`)*:
     • Every test specification in `docs/tests/tst_tracking_cockpit.md` SHALL be cited back by all of its referenced requirements in `docs/requirements/req_tracking_cockpit.md`, achieving $\ge 95\%$ bidirectional parity (Category 4).
  3. *Zero Dangling References (`REQ-PRO-078.3`)*:
     • The Tracking Cockpit domain SHALL maintain zero dangling references (`TST-FUSION-001`..`003`, `REQ-TRK-035` fully resolved and eliminated from legacy allowlists).
  4. *Evidence-Grounded Status Model Transition (`REQ-PRO-078.4`)*:
     • Requirements claiming `[Verified]` must cite $\ge 1$ test specification with verified automated test code. Requirements lacking automated evidence SHALL be transitioned to `[Implemented]` per `REQ-PRO-073`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-078` (`REQ-PRO-078.1`–`REQ-PRO-078.4`). Targets `tools/verify_requirement_governance.py`, `docs/requirements/req_tracking_cockpit.md`, `docs/tests/tst_tracking_cockpit.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6127` under Epic `ATT-6119` (ASPICE CL2 Remediation A-08.1). Builds on `e73eda46` (ATT-6126) and `88525c79` (ATT-6121).
  3. *Root Reason for Existing Formulation*: ASPICE 4.0 assessment finding A-08.1 identified ungrounded `[Verified]` claims, dangling references, and broken bidirectional links in the Tracking Cockpit domain.
  4. *Preservation of Core Invariants*: Zero Android production runtime code changes in `app/src/main/`; pure Python 3 standard library CLI; living documentation master index mathematical parity preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* living documentation shards `req_tracking_cockpit.md` and `tst_tracking_cockpit.md`,
  • *When* `tools/verify_requirement_governance.py --coverage` runs,
  • *Then* Tracking Cockpit Category 1 coverage is $\ge 95\%$, Category 4 coverage is $\ge 95\%$, and zero dangling references exist in this domain.
  • *Given* `tools/test_verify_requirement_governance.py`,
  • *When* executed via unittest,
  • *Then* 100% of unit tests pass.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-080: Aftermath Periods Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-080`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_aftermath_periods.md`, `docs/tests/tst_aftermath_periods.md`, `PeriodBarGraphTest.kt`, `WorkoutShareBottomSheetContractTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyViewModelTest.kt`, `SportingJourneyCalculatorTest.kt`, `tools/verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.3 (ATT-6129), all requirements in the `aftermath_periods` domain shard must link to valid, existing test specifications in `docs/tests/tst_aftermath_periods.md` with verified test code implementations in `app/src/test/` or be downgraded to `[Implemented]` per REQ-PRO-073. Bidirectional reference integrity must guarantee that every referenced TST cites all of its parent REQs back with zero dangling references:
  1. *Complete TST Coverage & Evidence Verification (`REQ-PRO-080.1`)*:
     • Every requirement in `docs/requirements/req_aftermath_periods.md` SHALL cite one or more valid, existing backticked `TST-*` IDs in its `Tests:` field.
     • All 41 `REQ-PER-*`, `REQ-RAD-*`, and `REQ-SPT-*` requirements SHALL retain `[Verified]` status backed by automated unit, contract, or architecture tests in `app/src/test/`.
     • `REQ-SPT-002` and `REQ-SPT-005` SHALL be eliminated from `LEGACY_UNGROUNDED_VERIFIED_REQS` in `tools/verify_requirement_governance.py`.
  2. *Bidirectional Citation Integrity (`REQ-PRO-080.2`)*:
     • Every test specification in `docs/tests/tst_aftermath_periods.md` SHALL be cited back by 100% of the requirements it declares in its `Requirement(s):` field.
     • Zero dangling references SHALL exist within the `aftermath_periods` domain.
  3. *Test Code Tag Synchronization (`REQ-PRO-080.3`)*:
     • Test source files in `app/src/test/` SHALL be annotated with standardized `TST-*` comment tags for automated scanner discovery: `TST-PER-024`, `TST-PER-029`, `TST-PER-036`, `TST-PER-037`, `TST-SPT-005`, and `TST-SPT-006`.
  4. *Attribute Compliance & Header Parity (`REQ-PRO-080.4`)*:
     • All 41 requirements in `docs/requirements/req_aftermath_periods.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
     • Domain shard headers SHALL reflect accurate totals (`Total Requirements: 41`, `Total Tests: 50`) in 100% parity with master index tables.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-080` (`REQ-PRO-080.1`–`REQ-PRO-080.4`). Targets `docs/requirements/req_aftermath_periods.md`, `docs/tests/tst_aftermath_periods.md`, and test tags.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6129` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.3).
  3. *Root Reason for Existing Formulation*: Baseline pre-assessment identified evidence grounding gaps (`REQ-SPT-002`, `REQ-SPT-005` missing Tests field), header total drift, and bidirectional link gaps across the aftermath periods domain shards.
  4. *Preservation of Core Invariants*: Full functional test suite execution, master table mathematical parity, and pure Python 3 stdlib execution preserved with zero production Android APK modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_aftermath_periods.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* 100% of requirements cite valid TSTs, Category 4 bidirectional gaps for the domain are 0, and Category 3 unmapped tags for SPT are eliminated.
  • *Given* `docs/requirements/req_aftermath_periods.md` and `docs/tests/tst_aftermath_periods.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected.

### REQ-PRO-081: Maps and Navigation Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-081`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_maps_navigation.md`, `docs/tests/tst_maps_navigation.md`, `WaypointBadgeMarkerTest.kt`, `tools/verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.5 (ATT-6131), all requirements in the `maps_navigation` domain shard must link to valid, existing test specifications in `docs/tests/tst_maps_navigation.md` with verified automated test code implementations in `app/src/test/` or be downgraded to `[Implemented]` per REQ-PRO-073. Bidirectional reference integrity must guarantee that every referenced TST cites all of its parent REQs back with zero dangling references:
  1. *Complete TST Coverage & Evidence Verification (`REQ-PRO-081.1`)*:
     • Every requirement in `docs/requirements/req_maps_navigation.md` SHALL cite one or more valid, existing backticked `TST-*` IDs in its `Tests:` field.
     • Requirements lacking automated test code (`REQ-MAP-001`, `REQ-MAP-002`) SHALL be transitioned to `[Implemented]` per `REQ-PRO-073`. All other 73 requirements SHALL retain `[Verified]` status backed by automated unit tests in `app/src/test/`.
  2. *Dangling Reference Elimination & Bidirectional Citation Integrity (`REQ-PRO-081.2`)*:
     • Missing requirement `REQ-MAP-037` (*Route Waypoint Marker Badge Diameter Optimization & Glanceability Proportional Scaling*) SHALL be restored in `req_maps_navigation.md` citing `TST-MAP-039`, and removed from `LEGACY_DANGLING_REQ_REFS`.
     • Missing test specification `TST-MAP-038` (*Known Locations: Heim-Basis Redundant Badge Excision & Start-Count Home Resolution Alignment Verification*) SHALL be restored in `tst_maps_navigation.md` citing `REQ-MAP-036`.
     • Every test specification in `tst_maps_navigation.md` SHALL be cited back by 100% of the requirements it declares in its `Requirement(s):` field.
  3. *Test Code Tag Synchronization (`REQ-PRO-081.3`)*:
     • `WaypointBadgeMarkerTest.kt` SHALL be annotated with `TST-MAP-039` to eliminate unmapped test code tags.
  4. *Attribute Compliance & Header Parity (`REQ-PRO-081.4`)*:
     • All 75 requirements in `docs/requirements/req_maps_navigation.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
     • Domain shard headers SHALL reflect accurate totals (`Total Requirements: 75`, `Total Tests: 70`) in 100% mathematical parity with master index tables.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-081` (`REQ-PRO-081.1`–`REQ-PRO-081.4`). Targets `docs/requirements/req_maps_navigation.md`, `docs/tests/tst_maps_navigation.md`, `WaypointBadgeMarkerTest.kt`, and `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6131` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.5).
  3. *Root Reason for Existing Formulation*: Baseline assessment identified evidence and back-link gaps in the Maps & Navigation domain shards following living document partitioning in `ATT-4594`.
  4. *Preservation of Core Invariants*: Full clean-room unit test suite execution, master table mathematical parity, and pure Python 3 stdlib execution preserved with zero production Android APK modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_maps_navigation.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* 100% of requirements cite valid TSTs, zero unmapped MAP/NAV tags exist in Category 3, and 100% of domain TSTs are cited back by all referenced REQs.
  • *Given* `docs/requirements/req_maps_navigation.md` and `docs/tests/tst_maps_navigation.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected in maps_navigation.
  • *Given* `tools/verify_requirement_governance.py --sync-indexes`,
  • *When* executed,
  • *Then* master index tables achieve 100% mathematical parity.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-083: Data Migration and Export Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-083`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_data_migration_export.md`, `docs/tests/tst_data_migration_export.md`, `WorkoutDeletionHelperTest.kt`, `tools/verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.8 (ATT-6134), all requirements in the `data_migration_export` domain shard must link to valid, existing test specifications in `docs/tests/tst_data_migration_export.md` with verified automated test code implementations in `app/src/test/` or be downgraded to `[Implemented]` per REQ-PRO-073. Bidirectional reference integrity must guarantee that every referenced TST cites all of its parent REQs back with zero dangling references:
  1. *Complete TST Coverage & Evidence Verification (`REQ-PRO-083.1`)*:
     • Every requirement in `docs/requirements/req_data_migration_export.md` SHALL cite one or more valid, existing backticked `TST-*` IDs in its `Tests:` field.
     • `REQ-DAT-010` (*Bulk Workout Deletion & Relational Storage Purge*) SHALL cite `TST-DAT-004`, backed by automated unit tests in `WorkoutDeletionHelperTest.kt`. All 130 requirements in `req_data_migration_export.md` SHALL maintain `[Verified]` status backed by automated unit tests in `app/src/test/`.
  2. *Bidirectional Citation Integrity & Category 4 Gap Elimination (`REQ-PRO-083.2`)*:
     • Every test specification in `tst_data_migration_export.md` SHALL be cited back by 100% of the requirements it declares in its `Requirement(s):` field.
     • `REQ-DAT-007` SHALL cite `TST-DAT-001`, `TST-DAT-002`, `TST-DAT-009`.
     • `REQ-DAT-009` SHALL cite `TST-DAT-003`, `TST-DAT-028`.
     • `REQ-DAT-010` SHALL cite `TST-DAT-004`.
     • `TST-DAT-028` SHALL prune extraneous non-domain citation `REQ-MAP-020`.
     • `REQ-MIG-016` SHALL cite `TST-MIG-012`, `TST-MIG-018`.
     • `REQ-MIG-017` SHALL cite `TST-MIG-013`, `TST-MIG-017`.
     • `REQ-MIG-004` SHALL cite `TST-MIG-001`, `TST-MIG-037`.
     • `REQ-MIG-036` SHALL cite `TST-MIG-033`, `TST-MIG-036`, `TST-DAT-031`, `TST-MIG-045`, `TST-MIG-037`.
     • `REQ-MIG-039` SHALL cite `TST-MIG-049`.
  3. *Test Code Tag Synchronization (`REQ-PRO-083.3`)*:
     • `WorkoutDeletionHelperTest.kt` SHALL be annotated with `(REQ-DAT-010, TST-DAT-004 / ATT-296)` to eliminate Category 2 untagged test code gaps.
  4. *Attribute Compliance & Header Parity (`REQ-PRO-083.4`)*:
     • All 130 requirements in `docs/requirements/req_data_migration_export.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
     • Domain shard headers SHALL reflect accurate totals (`Total Requirements: 130`, `Total Tests: 117`) in 100% mathematical parity with master index tables.
  5. *Tooling Allowlist Pruning (`REQ-PRO-083.5`)*:
     • `REQ-DAT-010` SHALL be removed from `LEGACY_UNGROUNDED_VERIFIED_REQS` in `tools/verify_requirement_governance.py`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-083` (`REQ-PRO-083.1`–`REQ-PRO-083.5`). Targets `docs/requirements/req_data_migration_export.md`, `docs/tests/tst_data_migration_export.md`, `WorkoutDeletionHelperTest.kt`, and `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6134` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.8).
  3. *Root Reason for Existing Formulation*: Baseline assessment identified evidence and back-link gaps in the Data Migration and Export domain shards following living document partitioning in `ATT-4594`.
  4. *Preservation of Core Invariants*: Full clean-room unit test suite execution, master table mathematical parity, and pure Python 3 stdlib execution preserved with zero production Android APK modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_data_migration_export.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* 100% of requirements cite valid TSTs, zero ungrounded Verified statuses exist in data_migration_export, and 100% of domain TSTs are cited back by all referenced REQs (0 Category 4 domain gaps).
  • *Given* `docs/requirements/req_data_migration_export.md` and `docs/tests/tst_data_migration_export.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected in data_migration_export.
  • *Given* `tools/verify_requirement_governance.py --sync-indexes`,
  • *When* executed,
  • *Then* master index tables achieve 100% mathematical parity.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-082: Settings and Profiles Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-082`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_settings_profiles.md`, `docs/tests/tst_settings_profiles.md`, `WorkoutClusterCounterTest.kt`, `WorkoutClusterStatsTest.kt`, `tools/verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.7 (ATT-6133), all requirements in the `settings_profiles` domain shard must link to valid, existing test specifications in `docs/tests/tst_settings_profiles.md` with verified test code implementations in `app/src/test/` or be downgraded to `[Implemented]` per REQ-PRO-073. Bidirectional reference integrity must guarantee that every referenced TST cites all of its parent REQs back with zero dangling references:
  1. *Complete TST Coverage & Evidence Verification (`REQ-PRO-082.1`)*:
     • Every requirement in `docs/requirements/req_settings_profiles.md` SHALL cite one or more valid, existing backticked `TST-*` IDs in its `Tests:` field.
     • `REQ-PRI-002` SHALL be downgraded from `[Verified]` to `[Implemented]` per `REQ-PRO-073` due to lack of automated test fixtures for documentation policy (`privacy.md`).
     • `REQ-SET-001` SHALL cite `TST-SET-082`, `REQ-SET-002` SHALL cite `TST-SET-098`, `REQ-SET-004` SHALL cite `TST-SET-053`, `REQ-SET-005` SHALL cite `TST-NAV-005`, and `REQ-PRI-001` SHALL cite `TST-PRI-002`.
     • `REQ-SET-075` SHALL cite `TST-SET-077`, `TST-UI-318`, `TST-UI-321`.
     • `REQ-SET-083`, `REQ-SET-084`, `REQ-SET-085`, and `REQ-SET-087` SHALL cite `TST-LOC-001` alongside their respective `TST-SET-*` IDs.
  2. *Bidirectional Citation Integrity & Tag Synchronization (`REQ-PRO-082.2`)*:
     • Every test specification in `docs/tests/tst_settings_profiles.md` SHALL be cited back by 100% of the requirements it declares in its `Requirement(s):` field.
     • Shorthand numeric requirement citations (`007`, `008`, `011`, `030`, `038`) in `docs/tests/tst_settings_profiles.md` SHALL be expanded to canonical IDs (`REQ-SET-007`, `REQ-SET-008`, `REQ-SET-011`, `REQ-SET-030`, `REQ-SET-037`).
     • In test classes `WorkoutClusterCounterTest.kt` and `WorkoutClusterStatsTest.kt`, code tags SHALL align with living specifications `TST-SET-054` and `TST-SET-055`, eliminating Category 3 ungrounded tags.
     • Zero dangling references SHALL exist within the `settings_profiles` domain.
  3. *Attribute Compliance & Header Parity (`REQ-PRO-082.3`)*:
     • All 102 requirements in `docs/requirements/req_settings_profiles.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
     • Domain shard headers SHALL reflect accurate totals (`Total Requirements: 102`, `Total Tests: 89`) in 100% parity with master index tables.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-082` (`REQ-PRO-082.1`–`REQ-PRO-082.3`). Targets `docs/requirements/req_settings_profiles.md`, `docs/tests/tst_settings_profiles.md`, and test code tags.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6133` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.7).
  3. *Root Reason for Existing Formulation*: Baseline pre-assessment identified evidence grounding gaps, header total drift, shorthand citation formatting, and bidirectional link gaps across settings and profiles domain shards.
  4. *Preservation of Core Invariants*: Full functional test suite execution, master table mathematical parity, and pure Python 3 stdlib execution preserved with zero production Android APK modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_settings_profiles.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* 100% of requirements cite valid TSTs, Category 4 bidirectional gaps for the domain are 0, and Category 3 unmapped tags for SET are eliminated.
  • *Given* `docs/requirements/req_settings_profiles.md` and `docs/tests/tst_settings_profiles.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected.
  • *Given* `tools/verify_requirement_governance.py --sync-indexes`,
  • *When* executed,
  • *Then* master index tables achieve 100% mathematical parity.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-084: Store Presence Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-084`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_store_presence.md`, `docs/tests/tst_store_presence.md`, `PlayStoreListingContractTest.kt`, `tools/verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.9 (ATT-6135), all requirements in the `store_presence` domain shard (historically known as `project_governance` prior to ATT-6140) must link to valid, existing test specifications in `docs/tests/tst_store_presence.md` with verified test code implementations in `app/src/test/` or be downgraded to `[Implemented]` per REQ-PRO-073. Bidirectional reference integrity must guarantee that every referenced TST cites all of its parent REQs back with zero dangling references:
  1. *Test Code Tag Grounding & Category 2 Completeness (`REQ-PRO-084.1`)*:
     • In `PlayStoreListingContractTest.kt`, test methods `fullDescriptionsContainMandatoryV5Features()` and `storeListingsDoNotContainUnimplementedBacklogFeatures()` SHALL declare test code tag `TST-STP-002`.
     • In `PlayStoreListingContractTest.kt`, test method `storeScreenshotsAreUniqueAndValid()` SHALL declare test code tag `TST-STP-004`.
     • Class documentation header of `PlayStoreListingContractTest.kt` SHALL cite `REQ-STP-004`, `TST-STP-002`, and `TST-STP-004`, eliminating all Category 2 test code tag gaps for the domain.
  2. *Mandatory Attribute Compliance (`REQ-PRO-084.2`)*:
     • All 10 requirements in `docs/requirements/req_store_presence.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
  3. *Test Specification Alignment (`REQ-PRO-084.3`)*:
     • Test specifications `TST-STP-001` through `TST-STP-010` in `docs/tests/tst_store_presence.md` SHALL declare `Priority`, `Type`, and `Verification Method` attributes.
     • Zero dangling references SHALL exist within the `store_presence` domain and 100% of test specifications SHALL be cited back by their requirements.
  4. *Evidence Grounding & Index Parity (`REQ-PRO-084.4`)*:
     • All 10 requirements SHALL maintain `[Verified]` backed by authentic automated build contract tests in `com.atrainingtracker.trainingtracker.build.*`.
     • Living documentation master index tables in `docs/requirements.md` and `docs/tests.md` SHALL achieve 100% mathematical parity.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-084` (`REQ-PRO-084.1`–`REQ-PRO-084.4`). Targets `docs/requirements/req_store_presence.md`, `docs/tests/tst_store_presence.md`, and `PlayStoreListingContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6135` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.9).
  3. *Root Reason for Existing Formulation*: Baseline pre-assessment identified test code tag omissions (`TST-STP-002`, `TST-STP-004`) in contract tests, missing mandatory attributes (`REQ-PRO-077`), and required formal verification evidence grounding across store presence living documentation.
  4. *Preservation of Core Invariants*: Full build contract test suite pass rate, master table mathematical parity, and pure Python 3 stdlib execution preserved with zero production Android APK modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_store_presence.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* 100% of requirements cite valid TSTs (10/10), 100% of TSTs have test code tags (10/10), and Category 4 bidirectional gaps for STP are 0.
  • *Given* `docs/requirements/req_store_presence.md` and `docs/tests/tst_store_presence.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected.

### REQ-PRO-085: UI Design System Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-085`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_ui_design_system.md`, `docs/tests/tst_ui_design_system.md`, `docs/tests/tst_process_stability.md`, `tools/verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.6 (ATT-6132), all requirements in the `ui_design_system` domain shard must link to valid, existing test specifications in `docs/tests/tst_ui_design_system.md` with verified automated test code implementations in `app/src/test/` or be downgraded to `[Implemented]` per REQ-PRO-073. Bidirectional reference integrity must guarantee that every referenced TST cites all of its parent REQs back with zero dangling references:
  1. *Complete TST Coverage & Evidence Verification (`REQ-PRO-085.1`)*:
     • Every requirement in `docs/requirements/req_ui_design_system.md` SHALL cite one or more valid, existing backticked `TST-*` IDs in its `Tests:` field.
     • The 8 omitted requirements (`REQ-UI-002`, `REQ-UI-008`, `REQ-UI-009`, `REQ-UI-010`, `REQ-UI-062`, `REQ-UI-135`, `REQ-UI-166`, `REQ-UI-289`) SHALL be restored with full specifications. All 452 requirements in `req_ui_design_system.md` SHALL maintain `[Verified]` status backed by automated unit tests in `app/src/test/`.
  2. *Dangling Reference Elimination & Test Specification Backfill (`REQ-PRO-085.2`)*:
     • Test specifications `TST-UI-041` (*Period Peak Markers Audit*) and `TST-UI-044` (*Mappable Device Items Layout Verification*) SHALL be registered in `docs/tests/tst_ui_design_system.md`.
     • Test specification `TST-INT-007` (*Original Sport Icons Visual Identity Verification*) SHALL be registered in `docs/tests/tst_process_stability.md`.
     • Zero dangling references SHALL exist across UI requirements and tests.
  3. *Bidirectional Citation Integrity & Category 4 Gap Elimination (`REQ-PRO-085.3`)*:
     • Every test specification in `tst_ui_design_system.md` SHALL be cited back by 100% of the requirements it declares in its `Requirement(s):` field.
     • All 41 Category 4 gaps identified in the UI domain SHALL be updated in `req_ui_design_system.md` with reciprocal citations.
  4. *Attribute Compliance & Header Parity (`REQ-PRO-085.4`)*:
     • All 452 requirements in `docs/requirements/req_ui_design_system.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
     • Domain shard headers SHALL reflect accurate totals (`Total Requirements: 452`, `Total Tests: 466`) in 100% mathematical parity with master index tables.
  5. *Tooling Allowlist Pruning (`REQ-PRO-085.5`)*:
     • All resolved UI references (`TST-UI-041`, `TST-UI-044`, `TST-INT-007`, `REQ-UI-002`, `REQ-UI-008`, `REQ-UI-009`, `REQ-UI-010`, `REQ-UI-062`, `REQ-UI-135`, `REQ-UI-166`, `REQ-UI-289`, and `REQ-UI-*` in `LEGACY_UNGROUNDED_VERIFIED_REQS`) SHALL be pruned from `tools/verify_requirement_governance.py`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-085` (`REQ-PRO-085.1`–`REQ-PRO-085.5`). Targets `docs/requirements/req_ui_design_system.md`, `docs/tests/tst_ui_design_system.md`, `docs/tests/tst_process_stability.md`, and `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6132` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.6).
  3. *Root Reason for Existing Formulation*: Baseline assessment identified dangling references, missing requirement headings, unreciprocated Category 4 links, and missing metadata attributes across the UI Design System domain.
  4. *Preservation of Core Invariants*: Full clean-room unit test suite execution, master table mathematical parity, and pure Python 3 stdlib execution preserved with zero production Android APK modifications.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_ui_design_system.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* 100% of requirements cite valid TSTs, zero ungrounded Verified statuses exist in ui_design_system, and 100% of domain TSTs are cited back by all referenced REQs (0 Category 4 domain gaps).
  • *Given* `docs/requirements/req_ui_design_system.md` and `docs/tests/tst_ui_design_system.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected in ui_design_system.
  • *Given* `tools/verify_requirement_governance.py --sync-indexes`,
  • *When* executed,
  • *Then* master index tables achieve 100% mathematical parity.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-086: Process Stability Test Evidence Backfill & Bidirectional Traceability Governance [Verified]
- **Tests**: `TST-PRO-086`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_process_stability.md`, `docs/tests/tst_process_stability.md`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.6 BP4, SWE.1 BP5, and Remediation A-08.4 (ATT-6130), all requirements in the `process_stability` domain shard must link to valid, existing test specifications in `docs/tests/tst_process_stability.md` backed by authentic automated test code in `tools/` and `app/src/test/` or be downgraded to `[Implemented]`. All dangling references in this domain must be eliminated, mandatory attributes (`Priority`, `Type`, `Verification Method` per `REQ-PRO-077`, SWE.1 BP2) populated across all REQs and TSTs, missing `REQ-STB-013` restored, legacy ungrounded allowlists pruned, and master index tables synchronized with 100% mathematical parity:
  1. *Restoration of REQ-STB-013 & SQLite Streaming Governance (`REQ-PRO-086.1`)*:
     • `REQ-STB-013` SHALL be restored in `docs/requirements/req_process_stability.md` with complete attributes, rationale, Chesterton's Fence archaeology, and invariants.
     • `REQ-STB-013` SHALL be linked bidirectionally with `TST-STB-013` and `TST-STB-018`, backed by `WorkoutRepositoryStreamTest.kt`.
  2. *Dangling Reference Elimination (`REQ-PRO-086.2`)*:
     • Dangling citations `TST-STR-010` and `TST-FUSION-004` SHALL be removed from `REQ-NFR-001` and `REQ-NFR-002`.
     • Dangling citations in `docs/tests/tst_process_stability.md` (`TST-INT-004`, `TST-INT-005`, `TST-INT-006`, `TST-STR-001`, `TST-STR-003`) SHALL be resolved to authentic headings (`REQ-UI-110`, `REQ-UI-111`, `REQ-UI-109`).
     • `TST-STR-010`, `TST-FUSION-004`, and `REQ-STB-013` SHALL be pruned from legacy allowlists in `tools/verify_requirement_governance.py`.
  3. *Mandatory Attribute Compliance (`REQ-PRO-086.3`)*:
     • All requirements in `docs/requirements/req_process_stability.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes per `REQ-PRO-077`.
     • All test specifications in `docs/tests/tst_process_stability.md` SHALL declare valid `Priority`, `Type`, and `Verification Method` attributes.
  4. *Bidirectional Parity & Ungrounded Allowlist Pruning (`REQ-PRO-086.4`)*:
     • `TST-MAN-001` SHALL explicitly enumerate all 23 citing requirements across living shards.
     • `TST-PRO-052` SHALL explicitly list `REQ-NFR-003` through `REQ-NFR-014`.
     • All 58 verified `process_stability` requirements SHALL be pruned from `LEGACY_UNGROUNDED_VERIFIED_REQS` in `tools/verify_requirement_governance.py`.
  5. *Index Synchronization & Parity (`REQ-PRO-086.5`)*:
     • Master tables in `docs/requirements.md` and `docs/tests.md` SHALL be recalculated via `tools/verify_requirement_governance.py --sync-indexes`, achieving 100% mathematical parity.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-086` (`REQ-PRO-086.1`–`REQ-PRO-086.5`). Targets `docs/requirements/req_process_stability.md`, `docs/tests/tst_process_stability.md`, `tools/verify_requirement_governance.py`, and `tools/test_verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.4 via ticket `ATT-6130` under Epic `ATT-6119` (ASPICE CL2, Remediation A-08.4).
  3. *Root Reason for Existing Formulation*: Baseline pre-assessment identified ungrounded `[Verified]` claims, dangling citations (`TST-STR-010`, `TST-FUSION-004`, `REQ-STB-013`), missing mandatory attributes, and omitted `REQ-STB-013` following document sharding.
  4. *Preservation of Core Invariants*: 100% governance unit test pass rate, master table mathematical parity, pure Python 3 stdlib execution, and zero Android production runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/requirements/req_process_stability.md` and `docs/tests/tst_process_stability.md`,
  • *When* evaluated via `python3 tools/verify_requirement_governance.py --coverage`,
  • *Then* >= 95% of REQs cite valid TSTs (100%), Category 4 bidirectional parity is >= 95%, and zero ungrounded Verified statuses exist.
  • *Given* `docs/requirements/req_process_stability.md` and `docs/tests/tst_process_stability.md`,
  • *When* checked for dangling references and attributes,
  • *Then* zero dangling references and zero missing attributes are detected.
  • *Given* `python3 tools/verify_requirement_governance.py --sync-indexes`,
  • *When* executed,
  • *Then* master index tables achieve 100% mathematical parity.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

### REQ-PRO-087: Machine-Verified Bidirectional Traceability & Ratchet Baseline Governance [Verified]
- **Tests**: `TST-PRO-087`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/traceability_baseline.json`, `tools/test_verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.1 BP5 and SWE.4 BP5 (Finding F4), requirement-to-test traceability must be machine-verified rather than assumed by ID convention. The governance tooling must standardize machine-readable requirement verification fields (`Verifies:` / `Requirement(s):`), enforce bidirectional traceability across living documentation shards and test specifications, prevent orphan regressions via a strictly shrinking ratchet baseline (`tools/traceability_baseline.json`), resolve historical unreferenced requirements, and ensure zero governance failures:
  1. *Standardized Test Verification Field (`REQ-PRO-087.1`)*:
     • Living documentation test shards under `docs/tests/` and test specification deliverables SHALL standardize on a machine-readable `Verifies: REQ-...` field (backward-compatible with `Requirement(s):` / `Target Requirement:`).
  2. *Machine-Verified Bidirectional Traceability Engine (`REQ-PRO-087.2`)*:
     • `tools/verify_requirement_governance.py` SHALL verify that every declared requirement in `docs/requirements/` is cited by at least one test specification, and every test specification in `docs/tests/` cites valid, authentic requirement headings.
     • Any test referencing a non-existent requirement ID SHALL cause governance verification to fail with deterministic diagnostics.
  3. *Ratchet Baseline File & Monotonicity Enforcement (`REQ-PRO-087.3`)*:
     • Known existing orphan requirements and test specifications SHALL be recorded in a versioned baseline file (`tools/traceability_baseline.json`).
     • Adding any new requirement or test orphan absent from the baseline SHALL fail governance verification.
     • Resolving existing baseline orphans SHALL require updating the baseline file such that the orphan set is strictly monotonic non-increasing ($|B_{t+1}| \le |B_t|$).
  4. *Historical Orphan Resolution & Syntax Normalization (`REQ-PRO-087.4`)*:
     • The 6 historical unreferenced requirements (`REQ-CON-001`, `REQ-CON-004`, `REQ-CON-006`, `REQ-EXP-005`, `REQ-EXT-003`, `REQ-FIL-005`) SHALL be resolved with reciprocal test citations.
     • Malformed citations in `TST-MIG-001` and field inversion in `TST-UI-310` SHALL be normalized.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-087` (`REQ-PRO-087.1`–`REQ-PRO-087.4`). Targets `tools/verify_requirement_governance.py`, `tools/traceability_baseline.json`, `docs/requirements/`, `docs/tests/`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.5 via ticket `ATT-7561` under Epic `ATT-232` (Process). Addresses ASPICE evaluation finding F4.
  3. *Root Reason for Existing Formulation*: Prior governance scripts relied on convention (ID parity) and only verified dangling links and SYSREQ-to-REQ mappings without enforcing that every REQ has a verifying test or strictly ratcheting the orphan set down.
  4. *Preservation of Core Invariants*: Deterministic exit codes (0 = valid, 1 = failure); Python 3 standard library only; existing `--sync-indexes` and CI governance checks remain 100% green; zero Android APK runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* living requirement shards and a requirement without a verifying test that is not recorded in `tools/traceability_baseline.json`,
  • *When* `tools/verify_requirement_governance.py` executes,
  • *Then* verification fails and lists the orphan requirement ID.
  • *Given* living test shards and a test referencing a non-existent requirement ID,
  • *When* `tools/verify_requirement_governance.py` executes,
  • *Then* verification fails and identifies the dangling target.
  • *Given* `tools/traceability_baseline.json`,
  • *When* new orphans are added or the baseline count increases,
  • *Then* verification fails with a ratchet violation error.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.

---

### REQ-PRO-088: System Verification Records Execution & Release Pipeline Gating [Planned]
- **Tests**: `TST-PRO-088`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/releases/V5.0.0/sys_verification_record.md`, `tools/run_system_integration_tests.py`, `.github/workflows/android-release.yml`, `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`
- **Rationale**: Under ASPICE SYS.5 (BP1-BP7) and SWE.6 BP5 (Finding F3), system-level verification across real reference hardware, physical BLE/ANT+ sensors, and operating environments must be executed and filed as formal evidence for production releases. The release management pipeline must enforce blocking gates that prevent tag creation, Play Store publishing, and GitHub release creation when verification records are missing or failing:
  1. *Release System Verification Evidence Execution (`REQ-PRO-088.1`)* [Planned]:
     • For target production release `V5.0.0` (code `273`), a formal `sys_verification_record.md` SHALL be filed under `docs/releases/V5.0.0/` adhering to `docs/system/sys_verification_protocol.md`.
     • All 8 verification cases (`SYS-VRF-001` through `SYS-VRF-008`) SHALL report authentic telemetry or open status, requiring explicit human PO attestation and prohibiting synthetic placeholder serials (`*-REF-*`) or unbacked automated passes.
  2. *Automated System Integration Protocol Alignment (`REQ-PRO-088.2`)*:
     • `tools/run_system_integration_tests.py` SHALL maintain protocol parity with authentic Garmin Varia radar telemetry frames (`[0x02, 0x00]` for `SYS-INT-003`).
     • Automated integration results SHALL be filed under `docs/releases/V5.0.0/system_integration_results.json` with 100% test pass rate (6/6 PASS).
  3. *CI/CD Release Workflow Verification Gate (`REQ-PRO-088.3`)*:
     • `.github/workflows/android-release.yml` SHALL incorporate a mandatory release gate step invoking `tools/generate_release_verification_summary.py --tag ${TAG} --fail-on-deviations`.
     • Any missing SYS.4/SYS.5 evidence or failing test SHALL fail the release workflow and block artifact distribution.
  4. *Release Checklist Maintenance & Pre-ASPICE Backfill Governance (`REQ-PRO-088.4`)*:
     • `.agents/skills/release-manager/SKILL.md` checklist and procedures SHALL enforce verified existence of `sys_verification_record.md` prior to tag finalization.
     • `docs/releases/README.md` SHALL record an auditable backfill rationale documenting historical pre-ASPICE releases.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-088` (`REQ-PRO-088.1`–`REQ-PRO-088.4`). Targets `docs/releases/`, `.github/workflows/android-release.yml`, `tools/run_system_integration_tests.py`, `.agents/skills/release-manager/SKILL.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.5 via ticket `ATT-7560` under Epic `ATT-232` (Process). Addresses ASPICE evaluation finding F3. Reset to [Planned] in Sprint 2026-46.8 via `ATT-8141` (Epic `ATT-8138`, Finding K1).
  3. *Root Reason for Existing Formulation*: Baseline assessment identified that while `sys_verification_protocol.md` defined SYS.5 procedures, zero release dossiers existed in `docs/releases/` and CI release workflows bypassed system evidence checks.
  4. *Preservation of Core Invariants*: Deterministic release gating; `ReleaseManagerSystemEvidenceContractTest.kt` passes 100%; zero Android production runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a release candidate tag `V5.0.0`,
  • *When* the release evidence dossier is checked,
  • *Then* `docs/releases/V5.0.0/sys_verification_record.md` exists with protocol completeness and authentic human PO attestation.
  • *Given* a missing or incomplete system verification record,
  • *When* `tools/generate_release_verification_summary.py --fail-on-deviations` or release CI runs,
  • *Then* the process fails and blocks release candidate tag creation.
  • *Given* the system verification record,
  • *When* inspected,
  • *Then* it documents reference devices (`SYS-HW-01`..`SYS-HW-07`), physical sensor models, firmware versions, and formal gatekeeper signatures.
- **Invariants**: Pure Python 3 standard library; zero Android runtime changes; zero regression in existing governance checks.


---

### REQ-PRO-089: Kover Coverage Floor Ratcheting and Critical Subsystem Bounds [Verified]
- **Tests**: `TST-PRO-089`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/build.gradle`, `docs/tests.md`, `docs/coding_standards.md`
- **Rationale**: Under ASPICE F6 and Finding M17 (`ATT-9503`) verification criteria, the project's verification floor must ratchet upwards as the test suite matures (`86.38%` global line / `64.96%` global branch in `weekly_2026_KW47.md`) and establish package-level guardrails for safety-critical components.
- **Description**:
  1. *Global Verification Floor*: `app/build.gradle` SHALL enforce a minimum of 70% line coverage (`minBound(70)`) and 50% branch coverage (`CoverageUnit.BRANCH`, `minValue = 50`).
  2. *Subsystem Verification Bounds*: `app/build.gradle` SHALL define bounded verification rules for:
     - `Tracking`: packages `com.atrainingtracker.trainingtracker.tracker` (line $\ge 55\%$, branch $\ge 45\%$).
     - `Filters`: packages `com.atrainingtracker.banalservice.filters` (line $\ge 70\%$, branch $\ge 50\%$, noting actual baseline is 54.15%).
     - `Sensors & Devices`: packages `com.atrainingtracker.banalservice.devices` and `com.atrainingtracker.banalservice.sensor` (line $\ge 60\%$, branch $\ge 50\%$).
  3. *Test Suite Execution Precondition*: All unit tests SHALL pass cleanly before coverage verification is evaluated.
  4. *Documentation Synchronization*: `docs/tests.md` and `docs/coding_standards.md` SHALL document the new bounds.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-089`. Targets `app/build.gradle` Kover DSL and associated documentation.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.6 via ticket `ATT-7563` under Epic `ATT-235`.
  3. *Root Reason for Existing Formulation*: Baseline Kover floor was set to 35% line / 30% branch during early Java-to-Kotlin UI migration. Test maturity now exceeds ~45%+ line globally with ~6,000 unit tests, requiring ratcheting and package-level guardrails.
  4. *Preservation of Core Invariants*: Build deterministic pass/fail semantics preserved; zero Android production runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the complete codebase and test suite,
  • *When* `./gradlew koverVerifyDebug` is executed,
  • *Then* all global and subsystem rules pass without violation.
  • *Given* any critical package falling below its designated line or branch bound,
  • *When* `./gradlew koverVerifyDebug` executes,
  • *Then* the build fails with a specific bounded rule violation.
- **Invariants**: Zero changes to production runtime logic; zero flaky or bypassed tests.

---

### REQ-PRO-090: Unified CI & Release Quality Gates and Automated Governance Gating [Verified]
- **Tests**: `TST-PRO-090`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `.github/workflows/android-release.yml`, `.github/workflows/android-branch-build.yml`, `ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: Continuous integration pipelines exhibited quality gate disparity between development and release branches (ASPICE evaluation finding F7). `.github/workflows/android-release.yml` previously executed only unit tests (`:app:testDebugUnitTest`), skipping Android Lint (`:app:lintDebug`), Detekt (`:app:detekt`), Kover coverage verification (`:app:koverVerifyDebug`), and requirement governance verification (`python3 tools/verify_requirement_governance.py`). Concurrently, `.github/workflows/android-branch-build.yml` omitted `tools/verify_requirement_governance.py`, allowing governance regressions to bypass automated CI gates on pull requests and branch pushes. Aligning quality gates across release and PR/branch workflows and enforcing this via automated contract tests guarantees ASPICE SUP.8 and SWE.4 process integrity (ATT-7564, Parent Epic ATT-232, refining and extending `REQ-BLD-002`, `REQ-PRO-046`, `REQ-PRO-047`, and `REQ-PRO-048`):
- **Description**:
  1. *Release Workflow Quality Gate Parity (`REQ-PRO-090.1`)*:
     • `.github/workflows/android-release.yml` SHALL execute Android Lint (`./gradlew :app:lintDebug`), Detekt (`./gradlew :app:detekt`), Kover coverage report and verification (`./gradlew :app:koverXmlReportDebug :app:koverHtmlReportDebug :app:koverVerifyDebug`), and Requirement Governance (`python3 tools/verify_requirement_governance.py`) prior to release assembly (`:app:assembleRelease :app:bundleRelease`).
     • Any failure in lint, detekt, kover, or requirement governance SHALL fail the release workflow and immediately abort APK/AAB assembly and distribution.
  2. *Release Workflow Report Artifact Archiving (`REQ-PRO-090.2`)*:
     • `.github/workflows/android-release.yml` SHALL upload report artifacts for lint (`app/build/reports/lint-results-debug.*`), detekt (`app/build/reports/detekt/`), and kover (`app/build/reports/kover/`) via `actions/upload-artifact@v4` with `if: always()`, ensuring static analysis and coverage evidence is preserved across release builds.
  3. *Branch & Pull Request Governance Script Gating (`REQ-PRO-090.3`)*:
     • `.github/workflows/android-branch-build.yml` SHALL execute `python3 tools/verify_requirement_governance.py` on all branch pushes and pull requests within the `build-debug` job.
     • Any failure in requirement archaeology, master table parity, identifier uniqueness, link integrity, or evidence status SHALL fail the branch/PR build.
  4. *Automated CI Contract Test Verification (`REQ-PRO-090.4`)*:
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL verify via automated unit contract tests that `.github/workflows/android-release.yml` contains execution steps for `lintDebug`, `detekt`, `koverVerifyDebug`, and `verify_requirement_governance.py` prior to `assembleRelease`, archives lint/detekt/kover reports, and verifies that `.github/workflows/android-branch-build.yml` contains the `verify_requirement_governance.py` step.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-090` (`REQ-PRO-090.1`–`REQ-PRO-090.4`), refining and extending `REQ-BLD-002` (*Release CI Gating*), `REQ-PRO-046` (*Lint CI Gating*), `REQ-PRO-047` (*Detekt Static Analysis*), and `REQ-PRO-048` (*Kover Coverage Gating*). Targets `.github/workflows/android-release.yml`, `.github/workflows/android-branch-build.yml`, and `ReleaseCiAndLintConfigContractTest.kt`.
  2. *Historical Origin & Commit Trace*: Ticket ATT-4025 (commit `00155b5d`, `REQ-BLD-002`) introduced unit test gating in release workflow; ATT-6173 (commit `08a744c1`, `REQ-PRO-046`), ATT-6175 (`REQ-PRO-047`), and ATT-6171 (`REQ-PRO-048`) added lint, detekt, and kover to branch builds. ASPICE evaluation finding F7 (Sprint 2026-46.6, ATT-7564) identified gate disparity between release and branch builds.
  3. *Root Reason for Existing Formulation*: Workflows were created iteratively; release CI prioritized artifact generation and signing, while requirement governance was originally invoked manually by the coordinator rather than in CI.
  4. *Preservation of Core Invariants*: 100% clean-room test pass rate; release signing keystore and secret resolution chain preserved; zero Android production runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `.github/workflows/android-release.yml`,
  • *When* inspected,
  • *Then* it contains steps for `:app:lintDebug`, `:app:detekt`, `:app:koverVerifyDebug`, and `python3 tools/verify_requirement_governance.py` prior to `:app:assembleRelease :app:bundleRelease`, along with artifact upload steps for lint, detekt, and kover reports.
  • *Given* `.github/workflows/android-branch-build.yml`,
  • *When* inspected,
  • *Then* it contains a step executing `python3 tools/verify_requirement_governance.py` in the `build-debug` job.
  • *Given* `ReleaseCiAndLintConfigContractTest.kt`,
  • *When* executed as part of the unit test suite,
  • *Then* all contract tests verifying gate presence, sequencing, and artifact uploads across both workflows pass with 100% success.
- **Invariants**: Zero runtime code changes; existing release signing provider chain and secrets handling remain unmodified.

---

### REQ-PRO-091: Independent ASPICE SUP.1 QA Auditing, Representative Sampling & Corrective Action Tracking [Verified]
- **Tests**: `TST-PRO-091`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/jira-workflow/SKILL.md`, `.agents/rules/aspice_governance.md`, `docs/project_governance.md`, `docs/engineering/qa_audits/`
- **Rationale**: ASPICE evaluation finding F1 identified three systemic gaps in process quality assurance under SUP.1 (Quality Assurance): lack of auditor role independence (audits were authored by `coordinator`), under-sampling (static 2-ticket sample regardless of sprint size), and open-loop non-compliances (prior non-compliant findings had no tracked Jira corrective action tickets and were never reviewed at sprint planning). Establishing strict auditor independence, representative statistical sampling ($\ge 10\%$), closed-loop corrective action tracking, and Ceremony 1 verification satisfies ASPICE SUP.1 BP1, BP4, and BP5 (ATT-7558, Parent Epic ATT-232, refining and extending `REQ-PRO-061`):
- **Description**:
  1. *Independent QA Auditor Role Enforcement, Git HEAD Safety & Browse URL Standardization (`REQ-PRO-091.1` [Verified (ATT-9500, ATT-9517)])*:
     • The QA process audit tool (`qa-audit`) and audit records in `docs/engineering/qa_audits/<sprint>.md` SHALL enforce the dedicated QA auditor role (`--as qa`) strictly isolated from authoring (`agent1`), Gate 1–5 / Stage 6 reviewing (`agent2`), and sprint coordination (`coordinator`).
     • Invoking `qa-audit` with `role="coordinator"`, `role="agent1"`, or `role="agent2"` SHALL be forbidden and rejected with exit code 1 (`ATT-9517`, `SUP.1.BP1`), while `submit-stage`, `submit-tier-c`, `gate-verdict`, and `final-review-verdict` SHALL reject `role="qa"`.
     • `qa-audit` SHALL support `--model`, `--vendor` (`anthropic|google|human`), and `--author-vendor`, replacing hard-coded independence claims with truthful controlled fields (`Auditor Role`, `Account Provisioning`, `Account Isolation`, `Model`, `Vendor`, `Independence Status`) that distinguish dedicated `JIRA_QA_*` credentials from provisional `JIRA_AGENT2_*` credential fallback (`ATT-9517`).
     • Both `qa-audit` and `sprint-metrics` SHALL accept `--repo-root <DIR>` and `--allow-detached`, refusing execution (fail-closed exit `1`) when `HEAD` is detached or behind the target sprint branch unless `--allow-detached` is explicitly passed (`ATT-9500` / Finding M16), and deriving Jira browse URLs from `config['JIRA_URL']` defaulting to `https://atrainingtracker.atlassian.net` (`get_jira_browse_base_url()`).
  2. *Representative Statistical Sampling Ratio & Seeded Randomization (`REQ-PRO-091.2`)*:
     • The QA audit tool SHALL dynamically compute the minimum required sample size as at least 10% of post-Stage-6 merged completed parent sprint tickets (`final review (human)`, `final review`, `erledigt`, `closed`, `done` — excluding unmerged `final review (agent)` and WIP fallback per `REQ-PRO-134.1`/`REQ-PRO-134.2`):
       $$\text{sample\_size} \ge \max(2, \lceil 0.10 \times N \rceil) \quad (\text{when } N \ge 2)$$
       where $N$ is the count of post-Stage-6 merged completed parent sprint tickets (`min(sample_size, N)` when $N = 1$, and `N/A (0 merged tickets in sprint)` when $N = 0$).
     • Sample selection SHALL use seeded pseudo-random sampling (`random.Random(seed).sample`), accepting an optional seed parameter (`--seed`) or generating a random integer seed.
     • The audit report in `docs/engineering/qa_audits/<sprint>.md` SHALL explicitly document the total merged population, sample size, random seed, and sampled ticket keys in Section 1.
  3. *Closed-Loop Jira Corrective-Action Tracking (`REQ-PRO-091.3`)*:
     • For any audit evaluating a `NON-COMPLIANT` overall verdict or finding, Section 4 of `docs/engineering/qa_audits/<sprint>.md` SHALL link every non-compliant finding to a distinct, dedicated Jira corrective-action ticket (`ca_key != audited_key`). Self-referential links naming the audited ticket itself are strictly prohibited.
     • The QA audit tool SHALL idempotently create or link dedicated corrective action tickets (`issuetype_id="10008"` / `Verbesserung`, parent Epic `ATT-8138` or `ATT-232`) in raw Backlog (`add_to_sprint=False`, `rank_top=True`), deduplicated per non-conformance category per sprint (`[QA Corrective Action] <Category> - Sprint <Sprint>`), querying duplicates via `get_search_endpoint` / `paged_jql_search` (`/rest/api/3/search/jql` on Cloud) and failing loudly without synthetic `ATT-CA-*` fallback if live Jira creation fails (`REQ-PRO-118`).
     • `tools/verify_requirement_governance.py --check-qa-audits` SHALL enforce `ca_key != audited_key` for current and future sprints while grandfathering legacy audits prior to sprint `2026-11-16_02_Spät`.
  4. *Retrospective & Ceremony Corrective Action Tracking & Escalation (`REQ-PRO-091.4`)*:
     • `.agents/skills/sprint-planner/SKILL.md` Ceremony 1 (Sprint Planning) SHALL mandate reviewing open QA corrective action tickets from the prior sprint's audit.
     • Ceremony 2 (Sprint Review & Retrospective) SHALL mandate a dedicated 'QA Findings & Corrective Actions' section in `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md`, auditing the status of all active corrective action tickets.
     • When an open QA corrective action remains unresolved for more than 2 sprints (> 2 sprints) or repeats across consecutive sprints, Ceremony 2 SHALL explicitly escalate the deviation to the Product Owner (PO) in the Retrospective deliverable.
  5. *Automated Governance Verifier Enforcement (`REQ-PRO-091.5`)*:
     • `tools/verify_requirement_governance.py --check-qa-audits` (and Höchstmaß mirror) SHALL validate that:
       (a) Auditor role is independent (`qa` for post-`2026-11-30` sprint audits; historical pre-`2026-11-30` `agent2` audits grandfathered; `coordinator` and `agent1` always rejected), and post-`2026-11-30` audits omit deprecated hard-coded independence claims (`ATT-9517`),
       (b) Sample size is $\ge \max(2, \lceil 0.10 \times N \rceil)$ when $N \ge 2$ or records a valid low/zero-merged-ticket audit (`N/A (0 merged tickets in sprint)` / `< 2` merged per `REQ-PRO-134.5`),
       (c) Every `NON-COMPLIANT` audit record contains valid Jira ticket links for each non-compliant finding, and
       (d) Pillar 5 `weekly_qa_*.md` reports in `docs/engineering/qa_audits/` declare Date, ISO week, controlled Vendor/Model, attestation/provenance, and $\ge 2$ sampled ticket references (`ATT-9517`).
  6. *Objective Process-Compliance Verification Criteria (`REQ-PRO-091.6`)*:
     • Living Documentation Parity: `qa-audit` SHALL load and evaluate referenced requirement IDs against all living requirement domain shards in `docs/requirements/req_*.md` (~1,194 active requirements) and `docs/tests/tst_*.md`, rather than summary-only master tables.
     • Issue Description & Labels Ingestion: `fetch_all_sprint_issues` (root and Höchstmaß) SHALL include `description` and `labels` in Jira queries to evaluate requirement references and SUP.9 `NON_FIX_RESOLUTION_LABELS` exemptions (`REQ-PRO-134.3`), and accept both `<KEY>_plan.md` and `<KEY>_impl_plan.md` (`REQ-PRO-134.4`).
     • Tier-Aware Checklist Reporting (`ATT-9517` / KW48 `E-01`): `format_qa_audit_markdown()` SHALL emit accurate tier-specific Lifecycle Deliverables and Stage Subtask Lifecycle strings for `tier-a` (4 stage docs + Gate 3 + `auto_gate` + Stage 6), `tier-b` (combined `docs/engineering/tickets/<KEY>.md` + `auto_gate` + Stage 6; Gate 1–5 subtasks retired), and `tier-c` (fast lane zero stage docs + `auto_gate` + Stage 6; Gate 1–5 subtasks retired).
     • AccountId-Based 4-Augen Role Separation: `qa-audit` SHALL verify author and reviewer separation by evaluating Atlassian `accountId`s against `ROLE_ACCOUNT_IDS` rather than matching display-name strings.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-091` (`REQ-PRO-091.1`–`REQ-PRO-091.6`), refining and extending `REQ-PRO-061` (*Sprint-Level QA Process-Compliance Audit*). Targets `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/`, `.agents/skills/sprint-planner/SKILL.md`, and `docs/engineering/qa_audits/`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.3 via ATT-6154 (`REQ-PRO-061`); extended in Sprint 2026-46.6 via ATT-7558; bugfixed in Sprint 2026-11-16_02_Spät via ATT-8152 (Finding M5); corrective action escalation and retro tracking added via ATT-8153; corrected `issuetype_id="10008"` and Cloud v3 search / fail-loud guard via ATT-8559 (`REQ-PRO-118`).
  3. *Root Reason for Existing Formulation*: Early tooling prioritized basic automated markdown generation and checked only `docs/requirements.md` before domain shards were introduced; description was omitted from query; role separation relied on display-name heuristics; self-referential ticket keys were used as placeholders before closed-loop corrective action ticket creation under Epic ATT-8138/ATT-232 and multi-sprint PO escalation were integrated.
  4. *Preservation of Core Invariants*: Existing CLI commands (`qa-audit`, `--check-qa-audits`) remain backward-compatible; pure Python standard library; zero production Android runtime code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* an execution of `qa-audit`,
  • *When* the auditor role is evaluated,
  • *Then* it executes exclusively under `--as qa`, and aborts if invoked under `coordinator`, `agent1`, or `agent2`.
  • *Given* a sprint with $N$ completed parent tickets,
  • *When* `qa-audit` draws the sample,
  • *Then* the sample size is $\ge \max(2, \lceil 0.10 \times N \rceil)$ with seeded random selection, documenting seed and sampled keys.
  • *Given* an audit record with a `NON-COMPLIANT` finding,
  • *When* validated by `verify_requirement_governance.py --check-qa-audits`,
  • *Then* it passes only if every non-compliant finding links to an authentic Jira corrective-action ticket.
  • *Given* Ceremony 1 in `sprint-planner/SKILL.md`,
  • *When* executed at Sprint-Start,
  • *Then* it includes verification of open corrective action tickets from the prior sprint's QA audit.
  • *Given* a compliant ticket whose requirement resides in a domain shard,
  • *When* `qa-audit` evaluates Living Documentation Parity,
  • *Then* the requirement ID is resolved against `docs/requirements/req_*.md` shards and passes.
  • *Given* subtasks reviewed by `agent2`,
  • *When* `qa-audit` evaluates 4-Augen Role Separation,
  • *Then* `accountId`s are matched against `ROLE_ACCOUNT_IDS` and passes.
  • *Given* an execution of `qa-audit` with non-compliant tickets,
  • *When* Section 4 is formatted,
  • *Then* it generates or links dedicated corrective action tickets in raw Backlog deduplicated by category, ensuring `ca_key != audited_key`.
  • *Given* an audit report evaluated by `verify_qa_audits`,
  • *When* checked for current and future sprints,
  • *Then* it rejects reports containing self-referential corrective action links (`ca_key == audited_key`), while grandfathering legacy historical sprints prior to `2026-11-16_02_Spät`.
  • *Given* Ceremony 2 in `sprint-planner/SKILL.md`,
  • *When* executed at Sprint-End,
  • *Then* it includes a mandatory 'QA Findings & Corrective Actions' section in the Retrospective and escalates open actions older than 2 sprints to the PO.
- **Invariants**: Zero Android runtime code changes; pure Python 3 standard library; Rule 3 human-only gate preserved.

### REQ-PRO-092: Process Metrics Credibility, Bug Severity Rubric, and Downstream Gate Defect Accounting [Verified]
- **Tests**: `TST-PRO-092`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/hoechstmass/`, `docs/project_governance.md`, `.agents/skills/sprint-planner/SKILL.md`
- **Rationale**: ASPICE evaluation finding F2 identified that quantitative process metrics recorded in `process_metrics.jsonl` lacked credibility: 100% first-time pass rates across Gates 1–5 contradicted 22 Stage 6 bounces, 100% of bugs were deflated to "Minor" because Jira fetch omitted labels and description, gate subtasks without verdicts inflated FTPR via fallback, ADF comment bodies crashed parsers, downstream escapes were unmodeled, and plausibility warnings were absent. Correcting metric ingestion, parsing ADF structures, segregating unverified subtasks, attributing downstream escapes, enforcing a bug severity rubric, and auditing gate spot-checks satisfies ASPICE PA 4.1, PA 4.2, and SUP.9 (ATT-7559, Parent Epic ATT-232, refining and extending `REQ-PRO-058`, `REQ-PRO-059`, and `REQ-PRO-063`):
- **Description**:
  1. *Jira API Metric Field Ingestion (`REQ-PRO-092.1`)*:
     • `collect_sprint_metrics_for_id` in `tools/jira_util.py` (and Höchstmaß mirror) SHALL include `labels` and `description` in the queried issue fields (`summary,status,issuetype,priority,subtasks,comment,labels,description,{STORY_POINTS_FIELD}`).
     • Bug severity detection SHALL prioritize explicit severity labels (`severity-critical`, `severity-major`, `severity-minor`, `severity-cosmetic`), followed by regex extraction of `**Severity**: <Level>` or `Severity: <Level>` from issue descriptions, before falling back to priority mappings.
  2. *Robust Atlassian Document Format (ADF) Comment Body Parsing (`REQ-PRO-092.2`)*:
     • `parse_verdicts_from_comments` and `parse_final_review_agent_verdicts_from_comments` SHALL support both string bodies and nested Jira Cloud v3 ADF dictionary structures without raising `AttributeError` or `TypeError`.
     • Text nodes in ADF document structures SHALL be extracted recursively prior to regex verdict matching.
  3. *Segregation of Unverified Gate Subtasks (`REQ-PRO-092.3`)*:
     • Gate subtasks (Gates 1–5) in status `Erledigt` (or done/closed) that lack an explicit, parsable reviewer verdict comment (`PASS` / `REVISION`) SHALL NOT be counted as `passed_first_time`.
     • Such subtasks SHALL be categorized as `unverified` and tracked separately in gate metrics (`gate_data[g]["unverified"]`).
  4. *Downstream Defect Escape Accounting across Swiss Cheese Layers (`REQ-PRO-092.4`)*:
     • Swiss Cheese barrier escape metrics ($p_g$) SHALL account for defects identified downstream at Gate 6 (Stage 6 Cold Review bounces and escalations).
     • Stage 6 bounces SHALL be attributed to the responsible upstream gate layers (Gates 3, 4, 5) when computing composite escape rates, ensuring $p_g > 0$ when defects escape to Stage 6.
  5. *Metric Plausibility Warning Thresholds (`REQ-PRO-092.5`)*:
     • When generating or recording sprint metrics, `sprint_metrics.py` SHALL evaluate a plausibility check: if the first-time pass rate across $\ge 20$ evaluated gate subtasks is 100.0% without a single revision or bounce, a prominent plausibility warning (`PA 4.1 Plausibility Warning: Potential Gate Discrimination Blind Spot`) SHALL be recorded in metrics metadata and markdown outputs.
  6. *Bug Severity Rubric Governance & Spot-Check Auditing (`REQ-PRO-092.6`)*:
     • `docs/project_governance.md` SHALL document the authoritative 4-tier Bug Severity Rubric:
       - **Critical**: Startup crash, tracking loop termination, data corruption/loss, ANR blocking core app workflow; release-blocking.
       - **Major**: Crash/ANR in non-critical screens, primary sensor disconnection recovery failure, severe battery drain, functional impairment with workaround.
       - **Minor**: Non-crashing functional defect, transient UI glitch, localized string formatting issue.
       - **Cosmetic**: Visual styling quirk, margin/alignment flaw, icon tint mismatch.
     • `create_issue` in `tools/jira_util.py` SHALL enforce that bugs originating from crashes, ANRs, or Crashlytics traces are assigned at least `Major` or `Critical` severity unless explicitly exempted with rationale.
     • Sprint QA audits and retrospective checklists SHALL record a periodic spot-check of gate verdicts with discrepancy rates documented.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-092` (`REQ-PRO-092.1`–`REQ-PRO-092.6`), extending `REQ-PRO-058` (*Stage 6 Final Review*), `REQ-PRO-059` (*PA 4.1 Quantitative Process Metrics*), and `REQ-PRO-063` (*Problem Resolution Management*). Targets `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/hoechstmass/`, `docs/project_governance.md`, and `.agents/skills/sprint-planner/SKILL.md`.
  2. *Historical Origin & Commit Trace*: Finding F2 in ASPICE independent evaluation (2026-11-12) confirmed that 100% first-pass rates and 100% Minor bug ratings undermined the credibility of process data under PA 4.x and SUP.9.
  3. *Root Reason for Existing Formulation*: Initial implementations used minimal field queries and simple fallback assumptions (`Erledigt -> passed_first_time`) to simplify sprint metrics generation.
  4. *Preservation of Core Invariants*: Backward-compatible JSONL output schema; standard library only; zero runtime app code changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* sprint issues fetched for metrics collection,
  • *When* `collect_sprint_metrics_for_id` queries Jira,
  • *Then* `labels` and `description` are included and bug severities correctly reflect labels (e.g. 1 Critical and 5 Major in Sprint 441).
  • *Given* an ADF-formatted comment body dict,
  • *When* `parse_verdicts_from_comments` processes the comment,
  • *Then* text is extracted recursively and verdicts parsed without throwing exceptions.
  • *Given* gate subtasks without verdict comments in status `Erledigt`,
  • *When* gate metrics are evaluated,
  • *Then* they are recorded as `unverified` and not counted toward `passed_first_time`.
  • *Given* Stage 6 bounces in a sprint,
  • *When* escape rates are calculated,
  • *Then* downstream escapes are reflected in upstream gate escape probabilities.
  • *Given* 100% FTPR across $\ge 20$ gate reviews without rejections,
  • *When* sprint metrics are calculated,
  • *Then* a plausibility warning is emitted in the output.
  • *Given* a bug ticket created with crash/ANR keywords,
  • *When* validated against the severity rubric,
  • *Then* it is assigned at least `Major` or `Critical` severity.
- **Invariants**: Pure Python standard library; zero Android application runtime footprint; Rule 3 human-only gate preserved.


---

### REQ-PRO-093: Normative Governance Rules Restructuring and Living Document Shard Size Capping [Verified]
- **Tests**: `TST-PRO-093`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `.agents/rules/aspice_governance.md`, `tools/hoechstmass/.agents/rules/aspice_governance.md`, `docs/engineering/rule_history_archive.md`, `tools/shard_living_docs.py`, `tools/test_shard_living_docs.py`
- **Rationale**: Under ASPICE PA 3.1 and evaluation finding F8, process governance rules must be concise, normative (who/what/when), and free of embedded ticket quotes, retrospective stories, and superseded contradictions, while preserving a permanent historical cross-reference archive. Furthermore, living documentation shards must have an enforced maximum line limit and automated tooling checks to flag and partition oversized shards.
- **Description**:
  1. *Normative Rule Consolidation (`REQ-PRO-093.1`)*: `.agents/rules/aspice_governance.md` and `tools/hoechstmass/.agents/rules/aspice_governance.md` SHALL define the 9 Core Rules strictly as concise normative requirements with stable sub-rule IDs (`Rule 1.1`–`Rule 9.5`), removing all inline ticket quotes and historical anecdotes.
  2. *Rule History & Rationale Archive (`REQ-PRO-093.2`)*: `docs/engineering/rule_history_archive.md` SHALL maintain the complete historical mapping of Rules 1–84+, capturing historical origin commits, retrospective rationales, and exact quotes.
  3. *Shard Size Limit & Tooling Check (`REQ-PRO-093.3`)*: `tools/shard_living_docs.py` SHALL define a default maximum shard size (`DEFAULT_MAX_SHARD_LINES = 4000`), provide a `--check-size` inspection CLI, and flag any requirement shard that exceeds the configured limit.
  4. *Oversized Shard Partitioning Facility (`REQ-PRO-093.4`)*: `tools/shard_living_docs.py` SHALL provide automated partitioning facilities (`split_oversized_shard`) to split oversized requirement shards into compliant sub-shards while strictly preserving 100% ID uniqueness, master index table parity, and bidirectional traceability.
  5. *Governance Contract Invariance (`REQ-PRO-093.5`)*: All existing governance contract tests (`AspiceSweAuditContractTest.kt`, `HoechstmassCoreFrameworkContractTest.kt`, `test_agent_emulator.py`, `test_verify_requirement_governance.py`) SHALL pass with 100% success.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-093`. Targets `.agents/rules/aspice_governance.md`, `docs/engineering/rule_history_archive.md`, and `tools/shard_living_docs.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.6 via ticket `ATT-7565` under Epic `ATT-232` (Finding F8).
  3. *Root Reason for Existing Formulation*: Rules accumulated inline rationale and quotes over 46 sprints; sharding was originally 9 domains without per-shard line limits.
  4. *Preservation of Core Invariants*: Human Decision Gate, two-tier device policy, 100% contract test pass rate, and zero runtime regression preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `.agents/rules/aspice_governance.md`,
  • *When* inspected,
  • *Then* each rule consists of concise normative clauses with stable IDs, and retrospective quotes/history live in `docs/engineering/rule_history_archive.md`.
  • *Given* a requirement shard exceeding the maximum line limit,
  • *When* `tools/shard_living_docs.py --check-size` is executed,
  • *Then* the tool flags the oversized shard with line counts.
  • *Given* the automated test suite,
  • *When* `python3 tools/test_shard_living_docs.py` and `python3 tools/verify_requirement_governance.py` are executed,
  • *Then* all tests pass with exit code 0.
- **Invariants**: Zero changes to production runtime logic; existing master table parity intact; Human Decision Gate inviolable.


---

### REQ-PRO-094: Legacy Requirement Attribute Backfill and Strict SWE.1 BP2 Enforcement [Verified]
- **Tests**: `TST-PRO-094`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/requirements/req_tracking_cockpit.md`, `docs/requirements/req_maps_navigation.md`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Rationale**: Under ASPICE SWE.1 BP2 and BP3, all software requirements must define Priority, Type, and Verification Method attributes. The legacy tolerance in `tools/verify_requirement_governance.py` permitted 115 legacy requirements to omit these attributes with non-fatal warnings (ASPICE finding F5). Backfilling attributes across all living shards and enabling strict enforcement by default guarantees 100% attribute completeness and prevents future regressions.
- **Description**:
  1. *Legacy Attribute Backfill (`REQ-PRO-094.1`)*: All 115 legacy requirements across `docs/requirements/req_tracking_cockpit.md` and `docs/requirements/req_maps_navigation.md` SHALL define explicit, valid `Priority` (`Critical`, `High`, `Medium`, `Low`), `Type` (`Functional`, `Non-Functional`), and `Verification Method` (`Unit`, `Integration`, `On-Device Manual`, `Review`, `Formal Analysis`) attributes.
  2. *Strict Attribute Enforcement by Default (`REQ-PRO-094.2`)*: `tools/verify_requirement_governance.py` (`verify_requirement_attributes` and `verify_governance`) SHALL enforce valid Priority, Type, and Verification Method attributes by default (`enforce_attributes=True`), treating any missing or invalid attribute in any requirement shard as a fatal verification error.
  3. *Zero Warning Requirement (`REQ-PRO-094.3`)*: Executing `tools/verify_requirement_governance.py` SHALL emit zero legacy-missing-attribute warnings and confirm 100% attribute compliance.
  4. *Regression Test Parity (`REQ-PRO-094.4`)*: `tools/test_verify_requirement_governance.py` SHALL verify that any requirement lacking attributes fails verification unconditionally.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-094`. Targets `docs/requirements/req_tracking_cockpit.md`, `docs/requirements/req_maps_navigation.md`, and `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.6 via ticket `ATT-7562` under Epic `ATT-232` (Finding F5).
  3. *Root Reason for Existing Formulation*: Legacy tolerance was introduced in `ATT-6147` as an interim bridge during ASPICE CL2 remediation.
  4. *Preservation of Core Invariants*: Human Decision Gate, zero Android runtime logic changes, and 100% test pass rate preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* all requirement shards under `docs/requirements/`,
  • *When* `tools/verify_requirement_governance.py` executes,
  • *Then* zero legacy-missing-attribute warnings are emitted and 100% attribute compliance is certified.
  • *Given* any requirement lacking Priority, Type, or Verification Method,
  • *When* the governance verifier runs,
  • *Then* it fails unconditionally with exit code 1.
- **Invariants**: Zero changes to production runtime logic; existing master table parity intact; Human Decision Gate inviolable.


---

### REQ-PRO-095: Weekly Dual-Vendor Holistic Code and Architecture Review Governance and Backlog Orchestration [Verified]
- **Tests**: `TST-PRO-095`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/management/cm_plan.md`, `docs/coding_standards.md`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/release-manager/SKILL.md`, `docs/engineering/code_reviews/coverage_matrix.md`
- **Rationale**: In-sprint Stage 6 reviews only inspect single-ticket diffs in isolation. To systematically uncover latent architectural debt, concurrency hazards, resource leaks, and test gaps across the ~200k+ LoC codebase, mandatory weekly dual-vendor reviews (Google Gemini + Anthropic Claude) inspecting entire subsystems alongside delta changes must be governed, tracked in a coverage matrix, and automatically scheduled at the top of the Product Backlog.
- **Description**:
  1. *Weekly Dual-Vendor Full-Subsystem Review Policy & Generic Model Specification (`REQ-PRO-095.1`, [Verified] ATT-8426, ATT-10095)*: `docs/coding_standards.md` (§5.12), `docs/management/release_plan.md` (§1.1), `docs/engineering/code_reviews/template_dual_vendor_code_review.md`, `.agents/rules/aspice_governance.md`, and `tools/jira_util.py` review ticket templates SHALL generically specify the respective *current top model* ("current top model" / frontier model) of both Google Gemini and Anthropic Claude rather than hardcoding transient version strings (`Gemini 2.5 Pro / Gemini 4 Carbon`, `Claude 3.7 Sonnet`). The concrete model identifier, checkpoint, and version SHALL strictly be recorded dynamically in the completed review artifact (`YYYY-MM-DD_dual_vendor_code_review.md`) and `coverage_matrix.md` row upon execution. Furthermore, under the *Claude Non-Simulation Protocol* (`ATT-8426`), Antigravity agents running on Google models SHALL NEVER simulate, fabricate, or mock Anthropic Claude evaluations. Aligned with `ATT-9546` (`ATT-10095`), if Anthropic Claude weekly quota is verified at `0%` via `swarm(action="models", all=true)`, Gemini completes the full review alone, records `Claude Model: SKIPPED (claude_quota_exhausted)` and `Status: AUDITED_GEMINI_ONLY` in the report and `coverage_matrix.md`, and closes the ticket cleanly without simulating Claude; otherwise, if external Claude execution is unavailable without verified `0%` quota exhaustion, mark Claude evaluation as `PENDING / EXTERNAL HANDOFF REQUIRED` until executed via genuine external Claude CLI or session.
  2. *Subsystem Audit Coverage Matrix & Package Completeness (`REQ-PRO-095.2`, [Verified] ATT-8426, ATT-10095)*: `docs/engineering/code_reviews/coverage_matrix.md` SHALL maintain an exhaustive mapping of the entire codebase into subsystem domains, explicitly incorporating previously omitted core packages including `repositories/` (data layer & StateFlows), `cloud/` & `onlinecommunities/` (remote sync & integration), and `segments/` & `climbs/` (real-time segment & ascent detection), tracking audit timestamps, commit SHAs, executed model versions, and status (`UNREVIEWED` $\to$ `AUDITED_GEMINI_ONLY` / `AUDITED`) across continuous review cycles.
  3. *Automated Top-of-Backlog Review Ticket Creation & Decoupled Cadence (`REQ-PRO-095.3`, [Verified] ATT-8426, ATT-9567, ATT-10089, ATT-10095)*: `tools/jira_util.py` (`ensure-weekly-reviews` / `ensure_weekly_review_ticket()`) SHALL select target subsystem slices via `get_next_review_subsystem()` in strict 3-tier priority: (1) first `UNREVIEWED` domain slice, (2) once zero `UNREVIEWED` rows remain, oldest `AUDITED_GEMINI_ONLY` slice by `Last Audited Date` (so slices missed by Claude get priority on the next cycle), (3) otherwise oldest `AUDITED` slice by `Last Audited Date`. Overdue evaluation SHALL be governed by the 3-day Code Review currency threshold (`days_threshold=3`, `>= 3 days` elapsed) evaluated locally first without blocking on `UNREVIEWED` status when an audit occurred within `< 3 days`. Only when overdue and no open review ticket exists under `ATT-232`, it SHALL create a deduplicated review ticket (`add_to_sprint=False`, `rank_top=True`).
  4. *Sprint Ceremony & 3-Day Release Currency Gate (`REQ-PRO-095.4`, [Verified] ATT-8426, ATT-9567, ATT-10089)*: `release-manager/SKILL.md` (pre-release gate) and `sprint-planner/SKILL.md` (Ceremonies 1 & 2) SHALL verify review currency via `tools/jira_util.py is_weekly_review_overdue()`. `is_weekly_review_overdue()` SHALL evaluate whether the latest completed review record in `docs/engineering/code_reviews/` is `>= 3 days` old (or if zero completed reviews exist), strictly decoupling the release currency gate from requiring that all subsystem slices in `coverage_matrix.md` have completed their first cycle, preventing a 9-week release preparation deadlock. All PO operational rules (`05:00/15:00/22:00` cadence, 3-lane throttle + Stage 6 Pro Sparhebel, weekly Kover coupling) SHALL remain strictly preserved.
  5. *Review Tooling & Governance Contract Test Parity (`REQ-PRO-095.5`)*: `tools/test_jira_accounts.py` and `tools/test_verify_requirement_governance.py` SHALL verify `ensure-weekly-reviews` CLI parsing, target subsystem slice selection, deduplication logic, and `code_reviews` directory canonical registration.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-095`. Targets `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/management/cm_plan.md`, `docs/coding_standards.md`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/release-manager/SKILL.md`, `docs/engineering/code_reviews/coverage_matrix.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.8 via ticket `ATT-8213` under Epic `ATT-8138` (ASPICE 4.0 Audit Remediation); amended in Sprint 2026-11-16_03_Nacht via `ATT-8426` to mandate generic top models, establish Claude non-simulation protocol, decouple 7-day release gate from UNREVIEWED deadlock, and expand package coverage.
  3. *Root Reason for Existing Formulation*: Prior review governance (`REQ-PRO-062`) was confined to per-sprint diff reviews without full-subsystem scope or automated backlog scheduling; initial implementation hardcoded contemporary model strings and conflated UNREVIEWED slice prioritization with 7-day release gating.
  4. *Preservation of Core Invariants*: ASPICE `GP 2.1.6` cross-vendor independence, 7-day review cadence, Finding K1/K2 zero-fabrication evidence integrity, PO operational rules (`05:00/15:00/22:00` cadence, 2-lane throttle, Stage 6 Pro Sparhebel, weekly Kover coupling), zero `app/src/main/` runtime code changes, and pure Python stdlib offline resilience strictly preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/coding_standards.md`, `docs/management/cm_plan.md`, `docs/engineering/code_reviews/template_dual_vendor_code_review.md`, and `tools/jira_util.py`,
  • *When* inspected,
  • *Then* they specify generic current top models for Google Gemini and Anthropic Claude without hardcoding transient version strings.
  • *Given* an Antigravity agent executing a review ticket when external Claude execution is unavailable without verified `0%` quota exhaustion,
  • *When* generating the review artifact,
  • *Then* the agent does not fabricate Claude findings and marks Claude review as `PENDING / EXTERNAL HANDOFF REQUIRED`; if Claude weekly quota is verified at `0%` via `swarm(action="models", all=true)`, Gemini records `Claude Model: SKIPPED (claude_quota_exhausted)` and `Status: AUDITED_GEMINI_ONLY`, closes cleanly, and `get_next_review_subsystem()` prioritizes `UNREVIEWED` $\to$ oldest `AUDITED_GEMINI_ONLY` $\to$ oldest `AUDITED`.
  • *Given* `docs/engineering/code_reviews/coverage_matrix.md`,
  • *When* inspected,
  • *Then* all core packages including `repositories/`, `cloud/`, `onlinecommunities/`, `segments/`, and `climbs/` are comprehensively mapped into domain slices.
  • *Given* at least one completed review in `docs/engineering/code_reviews/` `< 3 days` old and remaining `UNREVIEWED` subsystems in `coverage_matrix.md`,
  • *When* `is_weekly_review_overdue()` executes,
  • *Then* it returns `False`, allowing release branch initiation without a 9-week deadlock.
  • *Given* `>= 3 days` have elapsed since the last review or zero reviews exist,
  • *When* `ensure-weekly-reviews` runs,
  • *Then* a deduplicated ticket targeting the next subsystem is created under `ATT-232` (`add_to_sprint=False`, `rank_top=True`).
  • *Given* an overdue weekly review (`>= 3 days`),
  • *When* `release-manager` checks release preconditions,
  • *Then* release readiness flags the overdue review.
- **Invariants**: Zero changes to production runtime logic; existing master table parity intact; Human Decision Gate inviolable.

---

### REQ-PRO-096: ASPICE 4.0 SUP.1 Quality Assurance Strategy, Evidence Storage, and Dual-Vendor Cross-Audit Automation [Verified]
- **Tests**: `TST-PRO-096`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/qa_plan.md`, `docs/management/cm_plan.md`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/engineering/aspice_audits/`
- **Rationale**: ASPICE 4.0 `SUP.1.BP1`–`BP7` mandate QA independence (`SUP.1.BP1`) and a formal project QA plan separating quality assurance from development. To avoid single-model blind spots, regular weekly independent blind ASPICE 4.0 cross-audits across two distinct AI vendors (Google Gemini + Anthropic Claude) and weekly second-vendor/human QA sampling (`ATT-9546`, `ATT-9517`) must be institutionalized, verified in canonical storage (`docs/engineering/aspice_audits/`, `docs/engineering/qa_audits/weekly_qa_*.md`), and automatically scheduled at the top of the Product Backlog.
- **Description**:
  1. *Formal Project QA Strategy & Plan (`REQ-PRO-096.1`, ATT-9517, ATT-10095)*: `docs/management/qa_plan.md` SHALL establish the comprehensive ASPICE 4.0 `SUP.1` quality assurance strategy aligned with PAM 4.0 `SUP.1.BP1` (QA independence), `BP2` (quality criteria), `BP3` (work product assurance), `BP4` (process assurance), `BP5` (QA reporting & records), `BP6` (non-conformance resolution), and `BP7` (non-conformance escalation), anchoring organizational/technical role independence (`SUP.1.BP1`) across 5 verification layers and 5 weekly pillars (including Weekly Second-Vendor / Human QA Sample). Under `ATT-8426`, `ATT-9546`, and `ATT-10095`, agents SHALL NEVER simulate Claude evaluations; when Anthropic Claude weekly quota is verified at `0%` via `swarm(action="models", all=true)`, Gemini completes the weekly ASPICE cross-audit alone and closes cleanly with `Claude Model: SKIPPED (claude_quota_exhausted)` and `Status: AUDITED_GEMINI_ONLY` recorded in the audit report (otherwise `PENDING / EXTERNAL HANDOFF REQUIRED` if unavailable without verified `0%` quota exhaustion).
  2. *Canonical ASPICE Audit Evidence Store (`REQ-PRO-096.2`)*: `docs/engineering/aspice_audits/` SHALL be established as a canonical directory in `cm_plan.md` and `verify_requirement_governance.py` (`ALLOWED_ENGINEERING_ENTRIES`), housing `README.md` and versioned dual-vendor audit evidence records (`YYYY-MM-DD_dual_vendor_aspice_audit.md`), starting with the `2026-11-15` baseline audit for Epic `ATT-8138`.
  3. *Automated Top-of-Backlog Audit Ticket Creation (`REQ-PRO-096.3`, ATT-9567, ATT-10089, ATT-10095)*: `tools/jira_util.py` SHALL implement `ensure_weekly_aspice_audit_ticket()` (`ensure-weekly-reviews` CLI), which evaluates locally first whether `>= 5 days` (`days_threshold=5`) have elapsed since the latest completed ASPICE audit in `docs/engineering/aspice_audits/`; if overdue and no open weekly ASPICE audit ticket exists (`status != "Erledigt"`), it SHALL automatically create a review ticket under Epic `ATT-232` (`add_to_sprint=False`, `rank_top=True`) documenting both strict Claude non-simulation (`ATT-8426`) and the quota-verified (`0%`) `AUDITED_GEMINI_ONLY` closure path (`ATT-10095`).
  4. *Sprint & Release Lifecycle Currency Enforcement (`REQ-PRO-096.4`, ATT-9567, ATT-10089)*: `sprint-planner/SKILL.md` (Ceremonies 1 & 2) and `release-manager/SKILL.md` SHALL verify that weekly code reviews (`< 3 days`) and ASPICE audits, emulator sweeps, and full test suite runs (`< 5 days`) are current prior to closing sprint reviews or initiating production release branches.
  5. *QA Tooling & Contract Test Parity (`REQ-PRO-096.5`)*: `tools/test_jira_accounts.py` and `tools/test_verify_requirement_governance.py` SHALL maintain 100% test pass rate for `aspice_audits` canonical directory registration, audit currency calculation, and deduplicated ticket creation.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-096`. Targets `docs/management/qa_plan.md`, `docs/management/cm_plan.md`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/engineering/aspice_audits/`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.8 via ticket `ATT-8212` under Epic `ATT-8138` (ASPICE 4.0 Audit Remediation).
  3. *Root Reason for Existing Formulation*: Prior QA provisions (`REQ-PRO-061`, `REQ-PRO-091`) governed in-sprint ticket sampling (`qa-audit`) but lacked full SUP.1 plan governance and automated cross-vendor ASPICE audit scheduling.
  4. *Preservation of Core Invariants*: Human Decision Gate, commit hygiene, zero runtime code changes in `app/src/main/`, and pure Python stdlib offline resilience preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/management/qa_plan.md`,
  • *When* inspected against ASPICE 4.0 `SUP.1.BP1`–`BP7`,
  • *Then* it specifies all 5 QA layers, `SUP.1.BP1` independence guarantees, resolution/escalation paths, and all 5 weekly pillars including regular dual-vendor ASPICE cross-audits and weekly second-vendor/human QA sampling.
  • *Given* `docs/engineering/aspice_audits/` and `docs/management/cm_plan.md`,
  • *When* inspected,
  • *Then* `aspice_audits` is registered in `cm_plan.md` and contains the `2026-11-15` dual-audit baseline record referencing `ATT-8138`.
  • *Given* `>= 5 days` have elapsed since the last ASPICE audit,
  • *When* `ensure-weekly-reviews` executes,
  • *Then* a deduplicated Weekly Dual-Vendor ASPICE Audit ticket is created under `ATT-232` at `rank-top`.
- **Invariants**: Zero changes to production runtime logic; existing master table parity intact; Human Decision Gate inviolable.

---

### REQ-PRO-097: Capacity-Bound Multi-Lane Sprint Commitment, V5.0.0 Release Planning, and Jira FixVersion Governance [Verified]
- **Tests**: `TST-PRO-097`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/management/release_plan.md`, `tools/jira_util.py`, `tools/test_jira_accounts.py`, `sprint-planner/SKILL.md`, `release-manager/SKILL.md`, `.agents/rules/aspice_governance.md`
- **Rationale**: ASPICE 4.0 `MAN.3` (Project Management, Finding `M10`), `SUP.8` (Configuration Management), and `SUP.10` (Change Request Management) mandate capacity-bound sprint commitments matching team velocity and clear release planning. Historically, sprints were overloaded up to 283 SP, completion fell to 35%, no `V5.0.0` release plan existed, and `show_issue()` in `jira_util.py` emitted false positive FixVersion warnings on active in-sprint tickets, conflicting with Rule 8.3 (FixVersion assigned only upon completion).
- **Description**:
  1. *Formal V5.0.0 Release Plan (`REQ-PRO-097.1`)*: `docs/management/release_plan.md` SHALL be established as a canonical configuration item in `cm_plan.md`, specifying target release `V5.0.0`, milestone epics, scheduled 12h sprint cycles, cumulative Google Pixel 10 physical daily-ride workout verification (`ATT-8141`), quality criteria, and gate exit criteria.
  2. *Lane-Aware Greedy Bin-Packing with Capacity Ceiling (`REQ-PRO-097.2`)*: `select_greedy_bin_pack_tickets()` in `tools/jira_util.py` SHALL iterate candidate tickets from `Vom PO Freigegeben` (ID `447`) in strict `ORDER BY rank ASC`, filling up to `max_lanes` (default 3) disjoint Epic lanes up to a configurable per-lane capacity ceiling (`max_sp_per_lane`, default 10 SP, or max tickets per lane). When a lane reaches capacity on Epic A, excess tickets of Epic A SHALL be left in `Vom PO Freigegeben` without skipping higher-ranked eligible tickets, while subsequent disjoint Epics fill Lanes 2 and 3.
  3. *Jira FixVersion Rule Alignment & Release Plan Verification Staging (`REQ-PRO-097.3`, [Verified] ATT-8426)*: In `tools/jira_util.py` (`show_issue()`), the warning `WARNING: Mandatory field missing!` for missing `FixVersion` SHALL be suppressed for active in-sprint and in-flight tickets (status != `Erledigt`), and SHALL be emitted strictly when an issue is in terminal status (`Erledigt`) without an assigned `fixVersions` array, aligning tooling with Core Rule 8.3. Furthermore, `docs/management/release_plan.md` Section 3 SHALL synchronize with Finding K1 / ATT-8141 evidence architecture by referencing `docs/releases/V5.0.0/sys_verification_record.md` (replacing deprecated `docs/engineering/field_tests/`) and staging physical on-device / human-execution verification tickets in protected pseudo-sprint `Bereit für PO Systemtest` (ID 454, ATT-8423) without contaminating development sprints.
  4. *Lifecycle Skills & Governance Parity (`REQ-PRO-097.4`)*: `.agents/rules/aspice_governance.md`, `sprint-planner/SKILL.md`, and `release-manager/SKILL.md` SHALL reflect the capacity-bound multi-lane packing from `Vom PO Freigegeben`, the 12h cadence (`04:00` / `16:00`), and `V5.0.0` release plan compliance.
  5. *Tooling Test Coverage Parity (`REQ-PRO-097.5`)*: `tools/test_jira_accounts.py` SHALL verify multi-ticket lane packing, capacity boundary constraints, rank order integrity, and FixVersion warning emission logic with 100% test pass rate.
  6. *V5.0.0 Release-Level Project Plan, Weekly Burn-Up & Graphical Gantt/Burn-Up Automation (`REQ-PRO-097.6`, [Verified] ATT-9524)*: `docs/management/release_plan.md` SHALL define the PO-approved `V5.0.0` Big Feature Freeze (`2026-11-29`), authoritative `-- Release VX.Y --` Jira backlog cut-line (`ATT-5314` / `ATT-3932`), target GA date (`2026-12-28`, `V5.0.0` `id=10372`), dated milestones (`M1`–`M5`), velocity-grounded effort/capacity estimate & feasibility verdict, `MAN.3.BP8` Schicht timebox-overrun (`> 30 min`) deviation tracking policy, Mermaid milestone timeline, and embedded high-DPI Gantt + Burn-Up PNG (`docs/management/v5_0_0_roadmap_burnup.png`). `tools/method_scorecard.py` and `tools/jira_util.py` (`sync_weekly_method_scorecard`) SHALL compute weekly `V5.0.0` burn-up metrics above `-- Release V5.0.0 --`, render `docs/management/v5_0_0_roadmap_burnup.png` (allowlisted in `RETRO_ALLOWLIST_PATTERNS` in `tools/verify_requirement_governance.py`), post `[v5-release-burnup:YYYY-KWnn]`, and attach/replace the PNG on every rolling `Wochen Review & Retro` Jira ticket.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-097`. Targets `docs/management/release_plan.md`, `tools/jira_util.py`, `tools/test_jira_accounts.py`, `sprint-planner/SKILL.md`, `release-manager/SKILL.md`, `.agents/rules/aspice_governance.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.8 via ticket `ATT-8162` under Epic `ATT-8138` (ASPICE 4.0 Audit Remediation); amended in Sprint 2026-11-16_03_Nacht via `ATT-8426` to synchronize release plan Section 3 field test path and stage verification into pseudo-sprint 454.
  3. *Root Reason for Existing Formulation*: Previous sprint planning lacked formal release plan grounding, allowed sprint over-commitment, and `show_issue()` warned indiscriminately on all tickets lacking FixVersion; Section 3 cited pre-K1 field test paths.
  4. *Preservation of Core Invariants*: Rule 3 human gates, detached worktree isolation, POSIX flock merge lock, PO operational rules (`05:00/15:00/22:00` cadence, 2-lane throttle, Stage 6 Pro Sparhebel, weekly Kover coupling), and pure Python stdlib offline resilience strictly preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `Vom PO Freigegeben` (ID 447) with multiple tickets across disjoint Epics,
  • *When* `select_greedy_bin_pack_tickets()` is invoked with `max_lanes=3` and `max_sp_per_lane`,
  • *Then* it selects tickets in strict rank order across disjoint Epics without exceeding per-lane capacity and leaves excess same-Epic tickets in the queue.
  • *Given* an active in-sprint ticket without `FixVersion`,
  • *When* `python3 tools/jira_util.py show <KEY>` is run,
  • *Then* no `WARNING: Mandatory field missing!` warning is emitted for `FixVersion`.
  • *Given* `docs/management/release_plan.md`,
  • *When* inspected against ASPICE 4.0 `MAN.3` and `SUP.8`,
  • *Then* it specifies `V5.0.0` scope epics, schedule, cumulative Pixel 10 workout verification, and release exit criteria.
  • *Given* `docs/management/release_plan.md` Section 3,
  • *When* inspected,
  • *Then* it references `docs/releases/V5.0.0/sys_verification_record.md` and documents staging of physical on-device verification into pseudo-sprint `Bereit für PO Systemtest` (ID 454).
- **Invariants**: Zero changes to production runtime logic (`app/src/main/`); existing master table parity intact; Human Decision Gate inviolable.


---

### REQ-PRO-098: Human-Attested Field Verification Evidence, Telemetry Extractor & Release Guarding [Verified]
- **Tests**: `TST-PRO-098`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/extract_pixel_field_evidence.py`, `tools/generate_release_verification_summary.py`, `docs/releases/TEMPLATE.md`, `docs/releases/V5.0.0/sys_verification_record.md`, `.agents/rules/aspice_governance.md`
- **Rationale**: ASPICE 4.0 Finding K1 (SYS.4/5, SWE.6, SUP.1, SUP.8) identified that autonomous agents must never fabricate physical hardware execution or test results. System-level verification for releases must derive from authentic workout sessions recorded by the PO on the reference Google Pixel 10. Automated tooling must extract authentic telemetry, pre-populate protocol tables (`EXTRACTED_AWAITING_PO_ATTESTATION`), guide upcoming test rides via a coverage-gap report, and enforce human PO attestation prior to release clearance.
- **Description**:
  1. *Authentic Pixel 10 Telemetry Extraction & Verification Gap Coaching (`REQ-PRO-098.1`, [Verified] ATT-8427)*: `tools/extract_pixel_field_evidence.py` SHALL extract authentic workout telemetry from Google Pixel 10 devices and exports. When parsing SQLite databases (`parse_sqlite_database`), it SHALL query authentic tables and columns matching `WorkoutSummariesDatabaseManager.java` (`WorkoutSummaries` columns `_id`, `timeStart`, `timeActive_s`, `distanceTotal_m`, `ascending`, `Sport`, `uploadToStrava`, and `ExtremumValues` columns `workoutID`, `sensorType`, `extremumType`, `value`). It SHALL adhere strictly to Finding K1 zero-fabrication standards: all unmeasured or unrecorded metrics (`sample_loss_pct`, `battery_drain_pct_hr`, `max_rf_dropout_sec`, `fit_valid`, radar presence without sensor stream proof) MUST evaluate to `None` / `"NOT MEASURED"`, across both SQLite and TCX extraction pipelines. Furthermore, `pull_device_evidence_adb` SHALL reliably pull app-private databases directly via `adb exec-out run-as <package> cat databases/WorkoutSummaries.db` with SQLite magic header validation.
  2. *Automated Release Guarding Against Unsubstantiated Verification Evidence (`REQ-PRO-098.2`)*: `tools/generate_release_verification_summary.py` (`collect_sys5_summary()`) SHALL reject any verification record containing placeholder serials (`*-REF-*`), unbacked `PASS` verdicts without authentic telemetry traces, or missing human PO attestation signatures, reporting status `BLOCKED`.
  3. *Release Template & V5.0.0 Verification Protocol Reset (`REQ-PRO-098.3`)*: `docs/releases/TEMPLATE.md` and `docs/releases/V5.0.0/sys_verification_record.md` SHALL be established with a formal Human PO Attestation block (device serial, build SHA, workout/FIT ID references) and reset to `OPEN / NOT PERFORMED`, removing all fabricated Pixel 8/6 data.
  4. *Agent Governance & Human-Execution Lifecycle Tripwire (`REQ-PRO-098.4`)*: `.agents/rules/aspice_governance.md` (and Gate 4/5 checklists) SHALL strictly prohibit autonomous agents from authoring physical hardware test results; tickets requiring real hardware execution SHALL carry label `human-execution` and be restricted to protocol preparation and telemetry extraction by agents.
  5. *Extractor & Release Summary Contract Test Parity (`REQ-PRO-098.5`)*: `tools/test_generate_release_verification_summary.py` and extractor unit tests SHALL verify placeholder rejection, human attestation enforcement, and gap reporting with 100% test pass rate.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-098`. Targets `tools/extract_pixel_field_evidence.py`, `tools/generate_release_verification_summary.py`, `docs/releases/TEMPLATE.md`, `docs/releases/V5.0.0/sys_verification_record.md`, `.agents/rules/aspice_governance.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.8 via ticket `ATT-8141` under Epic `ATT-8138` (ASPICE 4.0 Audit Remediation); amended in Sprint 2026-11-16_03_Nacht via `ATT-8427` to eliminate synthetic/hardcoded metrics and align SQLite queries with authentic `WorkoutSummariesDatabaseManager.java` schema.
  3. *Root Reason for Existing Formulation*: Evaluation finding K1 established that V5.0.0 release verification claimed hardware testing that did not occur; authentic continuous Pixel 10 workouts recorded by PO must drive release evidence through automated extraction and human attestation; initial extractor draft contained hardcoded dummy metrics and camelCase column fallbacks that violated zero-fabrication integrity.
  4. *Preservation of Core Invariants*: Release candidate gating remains strictly blocked until human PO attestation; zero Android runtime app bytecode changes; Human Decision Gate preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/releases/V5.0.0/sys_verification_record.md`,
  • *When* inspected,
  • *Then* all fabricated Pixel 8/6 entries are removed, and all rows report authentic Pixel 10 telemetry or `OPEN / NOT PERFORMED` awaiting human PO attestation.
  • *Given* a verification record with placeholder serials (`*-REF-*`), unbacked PASS claims, or missing human PO attestation,
  • *When* `tools/generate_release_verification_summary.py` runs,
  • *Then* status is reported as `BLOCKED` with specific deviations.
  • *Given* an authentic or exported `WorkoutSummaries.db` database,
  • *When* `parse_sqlite_database()` executes,
  • *Then* it queries authentic `WorkoutSummaries` and `ExtremumValues` tables/columns, extracts true sensor presence, and reports `None` for any unmeasured metric (`sample_loss_pct`, `battery_drain_pct_hr`, `fit_valid`).
  • *Given* an authentic TCX export file without radar or battery streams,
  • *When* `parse_tcx_file()` executes,
  • *Then* it extracts true duration, distance, and trackpoint sensors, while reporting `None` for `sample_loss_pct`, `battery_drain_pct_hr`, `fit_valid`, and `cloud_synced`, with `has_radar == False`.
  • *Given* a connected reference device via ADB,
  • *When* `pull_device_evidence_adb()` executes,
  • *Then* it pulls `WorkoutSummaries.db` directly via `exec-out run-as` and verifies the SQLite format 3 magic header.
- **Invariants**: Zero changes to production runtime logic (`app/src/main/`); existing master table parity intact; Human Decision Gate inviolable.


---

### REQ-PRO-099: Test Result-Driven Verification Status & Evidence Gating [Verified]
- **Tests**: `TST-PRO-099`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `.agents/skills/stage5-verification/SKILL.md`
- **Rationale**: Under ASPICE 4.0 Major Finding M1 (SWE.4 BP4/BP5, SWE.6 BP4/BP5, SWE.1 BP5), `[Verified]` status must not be set unconditionally by Stage 5 workflow transitions (`auto_verify_living_docs_on_stage5()`). Living test (`TST-XXX`) and requirement (`REQ-XXX`) verification statuses must be derived strictly from passing, machine-readable test execution evidence (JUnit XML / test runner results) or authentic human-attested protocols. Unbacked or failing tests must block `[Verified]` promotion, while a ratchet baseline protects existing repository builds.
- **Description**:
  1. *Machine-Readable Test Result Ingestion (`REQ-PRO-099.1`)*: `tools/verify_requirement_governance.py` SHALL parse machine-readable test results (JUnit XML files under `app/build/test-results/**/TEST-*.xml` or test result archives) and correlate testcases to `TST-XXX` IDs via test method names, class names, and code comments.
  2. *Verification Evidence Check CLI (`REQ-PRO-099.2`)*: `tools/verify_requirement_governance.py` SHALL implement `--check-verified-evidence` mode. Any `[Verified]` test specification (`TST-XXX`) whose associated testcase reports `failure` or `error` SHALL cause the check to fail with exit code 1 naming the failing TST ID.
  3. *Unbacked TST Gating & Ratchet Baseline (`REQ-PRO-099.3`)*: Any new or modified `TST-XXX` specification lacking passing machine-readable test evidence or an attested manual verification protocol SHALL NOT be marked `[Verified]`. Legacy unbacked TST specifications (405 baseline items) SHALL be maintained in an explicit ratchet baseline (`LEGACY_UNBACKED_VERIFIED_TSTS`), allowing legacy tolerance while failing on any new unbacked `[Verified]` specification.
  4. *Stage 5 Evidence-Conditioned Status Promotion (`REQ-PRO-099.4`)*: `auto_verify_living_docs_on_stage5()` in `tools/jira_util.py` (and Höchstmaß mirror) SHALL NOT flip `TST-XXX` or `REQ-XXX` headings or rows to `[Verified]` unless verified test execution evidence exists. When test results are absent, incomplete, or failing, items SHALL remain `[Implemented]`.
  5. *Default Check Decoupling & Clean Worktree Safety (`REQ-PRO-099.5`)*: Default governance invocations (`verify_requirement_governance.py` without `--check-verified-evidence`, `--check-gates`, `--check-reviews`, and git hooks) SHALL remain functional in clean worktrees before Gradle build outputs exist, reserving strict XML result verification to `--check-verified-evidence` and Stage 5 verification gating.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-099`. Targets `tools/verify_requirement_governance.py`, `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, and `.agents/skills/stage5-verification/SKILL.md`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-46.8 via ticket `ATT-8143` under Epic `ATT-8138` (ASPICE 4.0 Audit Remediation). Resolves finding M1.
  3. *Root Reason for Existing Formulation*: Prior workflow automatically flipped living doc status to `[Verified]` upon `submit-stage 5` regardless of whether tests passed or even existed.
  4. *Preservation of Core Invariants*: Retains living doc synchronization but grounds `[Verified]` in authentic test execution results; ratchet baseline preserves CI across legacy backlog without breaking builds; zero changes to Android runtime code; Rule 3 Human Gate intact.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a test specification `TST-XXX` marked `[Verified]` whose tagged test fails in JUnit XML,
  • *When* `verify_requirement_governance.py --check-verified-evidence` runs,
  • *Then* the check fails with exit code 1 and identifies the failing TST ID.
  • *Given* a net-new `TST-XXX` lacking tagged passing test execution evidence,
  • *When* Stage 5 is submitted via `submit-stage <KEY> 5`,
  • *Then* the specification remains `[Implemented]` and missing evidence is reported.
  • *Given* the 405 legacy unbacked TST specifications,
  • *When* `verify_requirement_governance.py --check-verified-evidence` runs,
  • *Then* legacy unbacked items within the ratchet baseline do not trigger failure.
- **Invariants**: Zero changes to production runtime logic (`app/src/main/`); existing master table parity intact; pure Python standard library retained.

### REQ-PRO-100: Versioned Sprint and Release Test & Coverage Evidence Archival [Verified]
- **Tests**: `TST-PRO-100`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/generate_test_evidence.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/generate_test_evidence.py`, `tools/hoechstmass/tools/jira_util.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/HoechstmassToolingContractTest.kt`, `docs/management/cm_plan.md`, `.agents/rules/aspice_governance.md`
- **Rationale**: Under ASPICE 4.0 Major Finding M7 (SWE.4 BP5, SWE.5 BP7, SWE.6 BP5, GP 2.2.3), test execution results must be baseline-controlled, immutable, and versioned in git rather than pointing to ephemeral local build directories via a symlink (`docs/engineering/test_results`). Furthermore, while Kover enforces coverage floors in Gradle, measured coverage percentages (lines and branches) across project and critical packages must be committed and baselined alongside test totals, failures, and per-TST pass/fail results.
- **Description**:
  1. *Canonical Test Evidence Store & Layout (`REQ-PRO-100.1`)*:
     • The repository SHALL establish `docs/engineering/test_evidence/` as a canonical, version-controlled directory (replacing the volatile `docs/engineering/test_results` symlink per Rule 8.4 and `cm_plan.md`).
     • Every sprint completion / merge into develop and every tagged release SHALL persist an immutable evidence markdown report (`docs/engineering/test_evidence/<sprint|release>.md`) and machine-readable companion dataset (`docs/engineering/test_evidence/<sprint|release>.json`).
  2. *JUnit Test Metrics & Per-TST Verification Summary (`REQ-PRO-100.2`)*:
     • `tools/generate_test_evidence.py` SHALL parse machine-readable JUnit XML test results (`app/build/test-results/testDebugUnitTest/` or test archive) and correlate tests to `TST-XXX` IDs.
     • Persisted evidence records SHALL document git commit SHA, timestamp, total tests, passed, failures, errors, skipped, execution time, and individual pass/fail records mapped to each evaluated `TST-XXX` specification.
  3. *Kover Code Coverage Ingestion & Package Breakdown (`REQ-PRO-100.3`)*:
     • The test evidence generator SHALL parse the Kover XML report (`app/build/reports/kover/reportDebug.xml`) and record exact measured line and branch coverage percentages for:
       - Global project codebase.
       - Critical Tracking subsystem (`com.atrainingtracker.trainingtracker.tracking`).
       - Critical Filters subsystem (`com.atrainingtracker.trainingtracker.filters`).
       - Critical Sensors subsystem (`com.atrainingtracker.trainingtracker.sensors`).
  4. *Tooling Automation, Sibling-Scoped Import & Mirror Parity (`REQ-PRO-100.4` [Verified (ATT-8875)])*:
     • `tools/jira_util.py export-test-evidence [--sprint <ID>] [--release <TAG>] [--out-dir <DIR>] [--no-kover]` (and its Höchstmaß mirror `tools/hoechstmass/tools/jira_util.py`) SHALL automate generating and committing evidence records during Ceremony 2 (Sprint Review) and release pipelines.
     • Both `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py` `export_test_evidence()` SHALL resolve `generate_test_evidence` strictly from their own sibling directory (`os.path.dirname(os.path.abspath(__file__))`, verifying any cached `sys.modules["generate_test_evidence"]` path matches before use and loading via `importlib.util` if mismatched), preventing cross-directory `sys.modules` cache collisions.
     • `tools/hoechstmass/tools/generate_test_evidence.py` and `tools/hoechstmass/tools/jira_util.py` SHALL support `skip_kover: bool = False` / `--no-kover` in parity with root `tools/` (`aec078bc`) while preserving `HoechstmassToolingContractTest.kt` project-agnostic invariants.
     • `tools/verify_requirement_governance.py --check-test-evidence` SHALL verify that evidence records exist, are non-empty, and match the active sprint/release without missing data or unresolved test failures.
     • `ReleaseCiAndLintConfigContractTest.kt` SHALL assert that `docs/engineering/test_results` symlink is retired and `docs/engineering/test_evidence/` is present and tracked.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-100` (`REQ-PRO-100.4`). Targets `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/generate_test_evidence.py`, `tools/test_jira_accounts.py`, and `tools/hoechstmass/tools/test_hoechstmass_tools.py`.
  2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-46.8 via `ATT-8144` (`6bd56da5`) under Epic `ATT-8138`; `aec078bc` added `skip_kover` to root `tools/` without updating `tools/hoechstmass/tools/` or guarding `sys.modules["generate_test_evidence"]`; remediated in `ATT-8875`.
  3. *Root Reason for Existing Formulation*: Bare `from generate_test_evidence import ...` supported both direct CLI (`python3 tools/jira_util.py`) and package imports, but shared an un-namespaced `sys.modules` key between `tools/` and `tools/hoechstmass/tools/`.
  4. *Preservation of Core Invariants*: Preserves CLI and package import modes, `HoechstmassToolingContractTest.kt` project-agnostic rules, `ReleaseCiAndLintConfigContractTest.kt`, zero `app/src/main/` edits, and Rule 3 Human Gate.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `sys.modules["generate_test_evidence"]` pre-populated by `tools/hoechstmass/tools/generate_test_evidence.py` (or a module lacking `skip_kover`),
  • *When* `tools/jira_util.py export_test_evidence(...)` executes in `tools/test_jira_accounts.py`,
  • *Then* it resolves sibling `tools/generate_test_evidence.py` cleanly without raising `TypeError` on `skip_kover`.
  • *Given* `tools/hoechstmass/tools/jira_util.py export_test_evidence(..., skip_kover=True)` and `tools/hoechstmass/tools/generate_test_evidence.py --no-kover`,
  • *When* executed in isolation or via `HoechstmassToolingContractTest`,
  • *Then* `coverage_summary["measured"]` is `False`, all Höchstmaß tests pass, and zero ATT-proprietary constants appear in `tools/hoechstmass/tools/`.
  • *Given* a sprint completion or release candidate build,
  • *When* `tools/generate_test_evidence.py` or `tools/jira_util.py export-test-evidence` is executed,
  • *Then* `docs/engineering/test_evidence/<target>.md` and `.json` are generated and `verify_requirement_governance.py --check-test-evidence` passes.
- **Invariants**: Zero Android runtime bytecode changes; `HoechstmassToolingContractTest.kt` project-agnostic invariants preserved; `Localization Parity: N/A - no UI strings`.

---

### REQ-PRO-101: Unbacked Status Triage, Test-Tag Reconciliation & Ratchet Reduction (ATT-8145) [Verified]
- **Tests**: `TST-PRO-101`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `docs/engineering/test_evidence/ATT-8145_unbacked_triage.csv`, `docs/requirements/*.md`, `docs/tests/*.md`
- **Rationale**: ASPICE 4.0 Major Finding M1 (`ATT-8145`) identified `369` active unbacked `[Verified]` TST specifications (out of the `405`-item `LEGACY_UNBACKED_VERIFIED_TSTS` ratchet baseline from `ATT-8143`), `332` `[Verified]` REQ headings citing only unbacked TSTs, and `14` `[Verified]` baselined orphans in `tools/traceability_baseline.json`. Extending `REQ-PRO-099`, legacy `[Verified]` claims must be triaged and reconciled so `[Verified]` strictly reflects executable test tags or attested verification evidence, backed by a machine-readable triage ledger and monotonic ratchet reduction.
- **Description**:
  1. *Deterministic Unbacked Verification Triage & Machine-Readable Ledger (`REQ-PRO-101.1`)*: `tools/verify_requirement_governance.py` SHALL implement `--triage-unbacked` (with deterministic CSV/report export under canonical `docs/engineering/test_evidence/`, e.g., `docs/engineering/test_evidence/ATT-8145_unbacked_triage.csv`, preserving `ALLOWED_ENGINEERING_ENTRIES`) to classify all unbacked `[Verified]` TSTs across living-doc shards into `unit-test-backed`, `UI/manual-only`, `obsolete/duplicate`, and `missing test code`, and identify stale already-backed entries in `LEGACY_UNBACKED_VERIFIED_TSTS`.
  2. *Existing Test-Suite Tag Reconciliation (`REQ-PRO-101.2`)*: All `unit-test-backed` TST specifications (`157` items) whose verification logic already exists in `*Test.kt`, `*Test.java`, or `tools/test_*.py` suites SHALL retain `[Verified]` strictly after explicit `TST-*` tags are added to the corresponding test files so `extract_test_code_tags()` binds them deterministically.
  3. *Truthful Status Downgrade & Domain Follow-Up Allocation (`REQ-PRO-101.3`)*: Remaining unbacked `[Verified]` TSTs (`UI/manual-only` including `TST-MIG-006`, `obsolete/duplicate`, `missing test code`), the `14` `[Verified]` baselined orphans in `tools/traceability_baseline.json`, and `[Verified]` REQs whose cited TSTs are unbacked SHALL be downgraded to `[Implemented]` or `[Planned]` using strictly `AspiceSweAuditContractTest`-valid heading suffixes (`[Verified]`, `[Implemented]`, `[Planned]`, `[Open]`). Per-domain follow-up Jira backlog tickets (`1-3 SP` each) SHALL be logged for genuinely missing automated or human-attested verification.
  4. *Monotonic Ratchet Reduction & Master Index Parity (`REQ-PRO-101.4`)*: `LEGACY_UNBACKED_VERIFIED_TSTS` in `tools/verify_requirement_governance.py` SHALL be reconciled downward to `0` (or a strictly documented, ticket-referenced residual cap), `docs/requirements.md` and `docs/tests.md` summary tables SHALL be synchronized via `--sync-indexes`, and `python3 tools/verify_requirement_governance.py` + `--check-verified-evidence` SHALL exit `0`.
  5. *Höchstmaß Mirror Parity & Governance Test Maintenance (`REQ-PRO-101.5`)*: `tools/hoechstmass/tools/verify_requirement_governance.py` and `tools/hoechstmass/tools/test_hoechstmass_tools.py` SHALL maintain parameterized mirror parity (`HoechstmassToolingContractTest` passing without hardcoded `ATT` project/user IDs), and `tools/test_verify_requirement_governance.py` (`test_scenario_60`, `test_scenario_61`) SHALL be updated cleanly using parameterized `baseline_allowlist` / reconciled fixtures.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-PRO-099.3` / `TST-PRO-099.3` (`LEGACY_UNBACKED_VERIFIED_TSTS`, `405` items) via net-new `REQ-PRO-101` / `TST-PRO-101`. Targets `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/requirements/*.md`, `docs/tests/*.md`, and `docs/engineering/test_evidence/ATT-8145_unbacked_triage.csv`.
  2. *Historical Origin & Commit Trace*: `ATT-8143` (`f9d9b9e5`, Sprint `2026-46.8`) introduced `LEGACY_UNBACKED_VERIFIED_TSTS` (`405` IDs) as a ratchet baseline; `ATT-8145` (Sprint `2026-47.1`) executes M1 triage remediation.
  3. *Root Reason for Existing Formulation*: Prevented legacy unbacked `[Verified]` claims left by unconditional Stage 5 auto-verification from breaking CI while blocking novel unbacked `[Verified]` items.
  4. *Preservation of Core Invariants*: Preserves monotonic non-increasing ratchet (`|B_{t+1}| <= |B_t|`), standard heading suffixes `[Verified|Implemented|Planned|Open]`, master index parity (`--sync-indexes`), clean-worktree safety (`REQ-PRO-099.5`), zero `app/src/main/` changes, and Human Decision Gate.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the living-doc shards and test suites,
  • *When* `python3 tools/verify_requirement_governance.py --triage-unbacked` runs,
  • *Then* every unbacked `[Verified]` TST is deterministically classified and exported to `docs/engineering/test_evidence/ATT-8145_unbacked_triage.csv` without violating `ALLOWED_ENGINEERING_ENTRIES`.
  • *Given* reconciled `TST-*` tags on `unit-test-backed` suites and downgraded `UI/manual-only`, `obsolete/duplicate`, `missing test code`, and `14` orphan items,
  • *When* `python3 tools/verify_requirement_governance.py --sync-indexes` and `--check-verified-evidence` execute,
  • *Then* `LEGACY_UNBACKED_VERIFIED_TSTS` is reduced monotonically (zero unbacked `[Verified]` items outside any documented residual cap), all headings end with valid status tokens, and governance checks exit `0`.
  • *Given* `tools/test_verify_requirement_governance.py` (`test_scenario_60`, `test_scenario_61`), `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `HoechstmassToolingContractTest`, and `AspiceSweAuditContractTest`,
  • *When* executed,
  • *Then* all unit and contract tests pass with exit code `0`.
- **Invariants**: Zero `app/src/main/` runtime code changes; `ANT-Android-SDKs` untouched at `160000`; `ALLOWED_ENGINEERING_ENTRIES` canonical integrity preserved; standard heading suffixes `[Verified|Implemented|Planned|Open]` strictly enforced.

---

### REQ-PRO-102: Boundary-Safe SYSREQ Traceability & Bidirectional System-Refinement Coverage Reporting (ATT-8146) [Verified]
- **Tests**: `TST-PRO-102`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Rationale**: ASPICE 4.0 Major Finding M2 (`ATT-8146`) identified that `verify_system_software_traceability()` in `tools/verify_requirement_governance.py` matched `"REQ-" in line` and `re.findall(r"REQ-[A-Z0-9_-]+", line)` inside `SYSREQ-DEX-*` / `SYSREQ-TRK-*`, emitting bogus `REQ-DEX-001..006` IDs, misclassified `REQ-PRO-*` process specs as system refinements, and omitted reverse (`SWE -> SYSREQ`) coverage (`49/355` = `13.8%`). Extending `REQ-PRO-076`, boundary-safe matching and bidirectional reporting are required for truthful SWE.1 BP5 / SYS.2 BP5 traceability metrics.
- **Description**:
  1. *Word/Prefix Boundary Enforcement (`REQ-PRO-102.1`)*: `verify_system_software_traceability()` (`L3710-3716`) and secondary `REQ-*` scanners (`_collect_test_file_index`, `triage_unbacked_verified_tsts`) in `tools/verify_requirement_governance.py` SHALL enforce word/prefix boundary regex `(?<![A-Za-z0-9_-])REQ-[A-Z0-9_-]+(?![A-Za-z0-9_-])` (replacing `"REQ-" in line` substring checks) so `SYSREQ-DEX-001` or `SYSREQ-TRK-001` never false-match as `REQ-DEX-001` or `REQ-TRK-001`.
  2. *Strict `SYSTEM_REFINED_PREFIXES` Filtering (`REQ-PRO-102.2`)*: `verify_system_software_traceability()` SHALL filter `sys_to_swe` refinement sets strictly to requirements whose prefix belongs to `SYSTEM_REFINED_PREFIXES`, excluding `REQ-PRO-*` and all other `SWE_DERIVED_PREFIXES`.
  3. *Bidirectional Forward & Reverse Coverage Reporting (`REQ-PRO-102.3`, [Verified] ATT-8437)*: `verify_system_software_traceability()` and `--report-sys-coverage` SHALL populate `report` (`swe_refinement_total_count`, `swe_refinement_covered_count`, `swe_refinement_coverage_pct`, `swe_to_sys_map`) and print BOTH forward (`SYSREQ -> SWE`, `12/12` = `100.0%`) and authentic reverse `System-Refinement` (`SWE -> SYSREQ`) coverage without breaking `--verify-sys-trace` CI pass. In live repository regression testing (`test_scenario_68`), assertions SHALL evaluate structural invariants rather than brittle point-in-time snapshot equality counts: exact forward coverage parity (`covered_count == sysreq_count == 12`), lower-bound floors (`swe_refinement_total_count >= 362`, `swe_refinement_covered_count >= 346`, `swe_refinement_coverage_pct >= 95.0`), and zero pollution from `REQ-DEX-*` or `REQ-PRO-*`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-PRO-076.4` / `TST-PRO-076` (`tools/verify_requirement_governance.py`). Targets `verify_system_software_traceability()`, `_collect_test_file_index()`, `triage_unbacked_verified_tsts()`, and `--report-sys-coverage`.
  2. *Historical Origin & Commit Trace*: `REQ-PRO-076` introduced in `ATT-6163` (Sprint `2026-46.4`); amended in `ATT-8146` (Sprint `2026-47.1`, Epic `ATT-8138`) to remediate Finding M2.
  3. *Root Reason for Existing Formulation*: Enforced `12/12` forward `SYSREQ` coverage and zero dangling `SYSREQ`s across `docs/system/` and `docs/requirements/`.
  4. *Preservation of Core Invariants*: Preserves `--verify-sys-trace` CI gate (`12/12` forward `SYSREQ`s covered, zero dangling `SYSREQ`s), preserves `report` keys (`sysreq_count`, `covered_count`, `coverage_pct`, `sys_to_swe_map`) for `test_scenario_40..43`, keeps pure Python stdlib, and makes zero `app/src/main/` or `docs/system/*.md` changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a document containing only `SYSREQ-DEX-001` (with no standalone `REQ-DEX-001`),
  • *When* `verify_system_software_traceability()` parses it,
  • *Then* `REQ-DEX-001` is never extracted or added to `sys_to_swe`.
  • *Given* requirements in `SWE_DERIVED_PREFIXES` (e.g., `REQ-PRO-054`, `REQ-PRO-076`) mentioning `SYSREQ-*`,
  • *When* `verify_system_software_traceability()` computes system refinements,
  • *Then* `REQ-PRO-*` IDs are excluded from `sys_to_swe` and `swe_refinement_total_count`.
  • *Given* the live repository,
  • *When* `--report-sys-coverage` and `test_scenario_68` execute,
  • *Then* it reports `12/12` (`100.0%`) forward `SYSREQ -> SWE` coverage, asserts structural invariants (`covered_count == sysreq_count == 12`, `swe_refinement_total_count >= 362`, `swe_refinement_covered_count >= 346`, `swe_refinement_coverage_pct >= 95.0`), and `--verify-sys-trace` exits `0`.
- **Invariants**: Zero `app/src/main/` or `docs/system/*.md` edits; `ANT-Android-SDKs` untouched at `160000`; `test_scenario_40..43` compatibility preserved.

---

### REQ-PRO-103: Complete Bidirectional SYS-to-SWE Traceability & System-Refinement Classification (ATT-8147) [Verified]
- **Tests**: `TST-PRO-103`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/requirements/req_tracking_cockpit.md`, `docs/requirements/req_data_migration_export.md`, `docs/requirements/req_maps_navigation.md`, `docs/requirements/req_aftermath_periods.md`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system/system_software_traceability.md`
- **Rationale**: ASPICE 4.0 Major Finding M2 (`ATT-8147`) identified that `306` of `355` `SYSTEM_REFINED_PREFIXES` REQs lack a structured link to a parent `SYSREQ-*` or an explicit `Derived (SW-only)` classification with rationale, and `7` `RAD`/`CLM` REQs lack prefix classification in `SYSTEM_REFINED_PREFIXES` vs `SWE_DERIVED_PREFIXES`. Completing bidirectional traceability enables full SYS.2/SYS.3 to SWE.1 impact analysis.
- **Description**:
  1. *Structured `System Requirement(s)` Attribute & Prefix Closure (`REQ-PRO-103.1`)*: `verify_system_software_traceability()` in `tools/verify_requirement_governance.py` SHALL parse `- **System Requirement(s)**:` (accepting one or more declared `SYSREQ-*` IDs or `Derived (SW-only)` with documented rationale) across requirement shards, and SHALL classify the `7` `RAD` (`3`) and `CLM` (`4`) REQs cleanly in `SYSTEM_REFINED_PREFIXES` / `docs/system/system_software_traceability.md` §3.1 while keeping `REQ-PRO-*` in `SWE_DERIVED_PREFIXES`.
  2. *100% System-Refinement Coverage & Structural Invariant Verification (`REQ-PRO-103.2`, [Verified] ATT-8437)*: All `SYSTEM_REFINED_PREFIXES` software requirements SHALL define `- **System Requirement(s)**:` (`SYSREQ-*` or `Derived (SW-only)`), achieving `100.0%` forward (`12/12` `SYSREQ -> SWE`) and `100.0%` reverse (`SWE -> SYSREQ / Derived (SW-only)`) classification, with `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, and `docs/system/system_software_traceability.md` synchronized cleanly without violating `System*RequirementsContractTest` or `verify_architecture_and_system_specs()` (`declared == allocated` for the `12` `SYSREQ-*` IDs). In live repository testing (`test_scenario_70`), assertions SHALL enforce structural invariants rather than brittle point-in-time snapshot equality counts: `reverse_classified_count == swe_refinement_total_count`, `swe_refinement_covered_count + swe_derived_sw_only_count == swe_refinement_total_count`, `unclassified_swe_refinement_reqs == []`, `swe_refinement_total_count >= 362`, and `reverse_classified_pct == 100.0`.
  3. *Reverse Trace Enforcement CLI & Ratchet Gate (`REQ-PRO-103.3`)*: `tools/verify_requirement_governance.py` SHALL expose `--check-reverse-sys-trace` (with `fail_on_unclassified_swe` and `LEGACY_UNLINKED_SYS_REFINEMENT_REQS = frozenset()` ratchet) and extend `--report-sys-coverage` to report `SYSREQ`-linked, `Derived (SW-only)`, and unclassified counts/percentages without breaking `test_scenario_41` or `test_scenario_67` synthetic fixtures.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-PRO-076` (`ATT-6163`) and `REQ-PRO-102` (`ATT-8146`) via net-new `REQ-PRO-103`. Targets `tools/verify_requirement_governance.py`, `req_tracking_cockpit.md`, `req_data_migration_export.md`, `req_maps_navigation.md`, `req_aftermath_periods.md`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, and `docs/system/system_software_traceability.md`.
  2. *Historical Origin & Commit Trace*: `ATT-6163` established `REQ-PRO-076` (`12/12` forward gate); `ATT-8146` (`5a263429`) exposed the `49/355` (`13.8%`) reverse gap; `ATT-8147` (Sprint `2026-47.1`, Epic `ATT-8138`) completes bidirectional classification; `ATT-8437` (Sprint `2026-11-16_03_Nacht`) replaces brittle snapshot equality counts with relational invariants in `test_scenario_68/70`.
  3. *Root Reason for Existing Formulation*: Forward-only `12/12` check left `306` product requirements untraced to `SYSREQ-*` or `Derived (SW-only)` rationale; initial test suites asserted exact snapshot counts (`== 363`) that broke when new refinement requirements were added.
  4. *Preservation of Core Invariants*: Preserves `12` declared `SYSREQ-*` IDs (`declared == allocated`), `REQ-PRO-102.2` exclusion of `REQ-PRO-*` (`SWE_DERIVED_PREFIXES`), `test_scenario_40..43` & `66..68` compatibility, `System*ContractTest` section/filename invariants, zero `app/src/main/` changes, and `ANT-Android-SDKs@160000`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* every requirement in `SYSTEM_REFINED_PREFIXES` (including `RAD` and `CLM`),
  • *When* `verify_requirement_governance.py --check-reverse-sys-trace` and `test_scenario_70` execute,
  • *Then* `100.0%` carry either a valid `SYSREQ-*` link or explicit `Derived (SW-only)` rationale (`0` unclassified, `reverse_classified_count == swe_refinement_total_count`, `swe_refinement_covered_count + swe_derived_sw_only_count == swe_refinement_total_count`, `unclassified_swe_refinement_reqs == []`) and exit code is `0`.
  • *Given* `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, and `docs/system/system_software_traceability.md`,
  • *When* `--verify-sys-trace --report-sys-coverage` and `System*ContractTest` run,
  • *Then* all `12/12` forward `SYSREQ`s list their refining `REQ-*` IDs, reverse classification is `100.0%`, and all contract checks pass.
  • *Given* existing synthetic tests `test_scenario_41` and `test_scenario_67`,
  • *When* `tools/test_verify_requirement_governance.py` runs,
  • *Then* all existing and new `TST-PRO-103.*` tests pass with exit code `0`.
- **Invariants**: Zero `app/src/main/` production changes; `ANT-Android-SDKs` untouched at `160000`; `12` declared `SYSREQ-*` IDs unchanged; `REQ-PRO-*` remains `SWE-Derived`.

---

### REQ-PRO-104: Code-to-Doc Orphan Guard, Shard Header Count Sync & REQ Description Governance (ATT-8148) [Verified]
- **Tests**: `TST-PRO-104`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/requirements/req_process_stability.md`, `docs/tests/tst_process_stability.md`
- **Rationale**: ASPICE 4.0 Minor Finding (SWE.1 BP1/BP5, GP 2.2.4) identified three documentation drift vectors: code citations lacking requirement/test shard entries, stale per-shard header counts, and missing description fields in legacy requirements. Eliminating code-level orphans and automating shard header parity guarantees full bidirectional traceability between codebase implementation and living documentation.
- **Description**:
  1. *Code-to-Shard Orphan Detection & Exclusion (`REQ-PRO-104.1`)*: `tools/verify_requirement_governance.py` SHALL implement code-to-shard orphan verification (`verify_code_traceability_orphans()`) scanning `app/src/main/`, `app/src/test/`, `app/src/androidTest/`, and `tools/` for `REQ-*` and `TST-*` citations, failing verification if any cited ID is absent from all 18 living documentation shards (`docs/requirements/` and `docs/tests/`), resolving verified typos (`REQ-UI-2780` -> `REQ-UI-314`, `REQ-EXP-041` -> `REQ-MIG-053`), and restoring authentic missing specifications (`REQ-WKO-035..039`, `REQ-HRV-038..042`, `REQ-SPT-001/003/004`, `REQ-UI-292` and matching `TST-*` IDs).
  2. *Living Doc Shard Header Synchronization (`REQ-PRO-104.2`)*: `recalculate_master_index_tables()` (invoked via `--sync-indexes` and `recalc-docs`) SHALL automatically synchronize the `**Total Requirements**: N` and `**Total Tests**: N` header counts across all 18 domain shards in `docs/requirements/` and `docs/tests/` with exact parsed heading counts, and `verify_requirement_governance.py` SHALL fail CI if any shard header count diverges from its actual section count.
  3. *Description Field Ratchet & Field Coverage Reporting (`REQ-PRO-104.3`)*: `tools/verify_requirement_governance.py` SHALL enforce mandatory `- **Description**:` fields on all newly added requirements via `--check-req-description` backed by a frozen legacy baseline ratchet (`LEGACY_MISSING_DESCRIPTION_REQS`), and expose `--report-req-field-coverage` to report field completion metrics (Description, Given-When-Then, Allocation).
  4. *Cross-Check Integrity Safeguards (`REQ-PRO-104.4`)*: Any requirement restored in `SYSTEM_REFINED_PREFIXES` (e.g. `req_aftermath_periods.md`) MUST declare `- **System Requirement(s)**:`, and NO restored test specification may be marked `[Verified]` unless backed by passing test code evidence matching `--check-verified-evidence` and leaving `--check-reverse-sys-trace` with zero unclassified requirements.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-PRO-075` (syntax governance), `REQ-PRO-087` (traceability orphans), and `REQ-PRO-041.4` (index synchronization) via net-new `REQ-PRO-104`. Targets `tools/verify_requirement_governance.py`, living documentation shards, and code comments.
  2. *Historical Origin & Commit Trace*: `ATT-6163` (`REQ-PRO-075`), `ATT-6129` (`REQ-PRO-087`), `ATT-5431` (`REQ-PRO-041.4`), `06990c88` (shard split).
  3. *Root Reason for Existing Formulation*: Shard-to-shard checks verified internal document consistency but left code citations and per-shard header counts unverified against drift.
  4. *Preservation of Core Invariants*: Zero production runtime logic changes; `ANT-Android-SDKs` untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`; preserve existing test suite and synthetic test compatibility.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* source files under `app/src/` and `tools/`,
  • *When* `verify_requirement_governance.py` runs code orphan verification,
  • *Then* zero undeclared `REQ-*` or `TST-*` citations exist across the codebase and exit code is `0`.
  • *Given* all 18 living documentation shards in `docs/requirements/` and `docs/tests/`,
  • *When* `recalculate_master_index_tables()` executes,
  • *Then* all 18 shard header counts match the actual parsed heading counts exactly.
  • *Given* requirement definitions across living documentation shards,
  • *When* `--check-req-description` and `--report-req-field-coverage` execute,
  • *Then* `REQ-PRO-104` and all post-baseline requirements declare `- **Description**:`, and coverage metrics are reported cleanly.
  • *Given* restored specifications in `SYSTEM_REFINED_PREFIXES` and `[Verified]` test specifications,
  • *When* `--check-reverse-sys-trace` and `--check-verified-evidence` execute,
  • *Then* zero unclassified SWE requirements exist and zero unbacked `[Verified]` tests are detected.
- **Invariants**: Zero runtime behavior changes in `app/src/main/`; `ANT-Android-SDKs` untouched at `160000`; existing synthetic governance test fixtures continue to pass.

---

### REQ-PRO-105: Explicit PO Approval & Changelog Provenance for Agent-Originated Change Requests (ATT-8166) [Verified]
- **Tests**: `TST-PRO-105`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/test_jira_accounts.py`
- **Rationale**: ASPICE 4.0 Finding SUP.10 (Change Request Management, SUP.10 BP3/BP4) requires explicit, auditable Product Owner authorization for all change requests before work commences. Autonomous sprint injection by AI agents undermines scope control. Tooling must enforce that agent-created tickets remain in raw Backlog, prohibit agents from moving issues from Backlog into `Vom PO Freigegeben` (ID 447) or active sprints, verify human PO changelog provenance in QA process compliance audits, and record formal disposition records for approved historical exceptions.
- **Description**:
  1. *Raw Backlog Enforcement on Agent Issue Creation (`REQ-PRO-105.1`)*: When `create-issue` is invoked by any agent role (`agent1`, `agent2`, `coordinator`), issues SHALL always be created in raw Backlog with `sprint` unset. Any attempt by agents to specify `--add-to-sprint` or directly target an active sprint SHALL be rejected with an error, preserving ceremony exceptions (`ensure-retro`, `ensure-weekly-reviews`).
  2. *Two-Way Barrier on PO Queue (`Vom PO Freigegeben`) (`REQ-PRO-105.2`)*: Moving raw Backlog issues into `Vom PO Freigegeben` (ID 447) or an active sprint by ANY AI agent role (`agent1`, `agent2`, `coordinator`) SHALL be strictly prohibited and hard-rejected with a clear error. ONLY authorized Coordinator ceremonies (`pack-sprint` moving from `447 -> target_sprint_id`, and `return-unstarted` moving from `active_sprint -> 447`) SHALL be permitted.
  3. *Jira Changelog Provenance Verification in QA Audits (`REQ-PRO-105.3`)*: `tools/jira_util.py` SHALL implement `verify_po_approval_changelog()` querying the issue changelog (`/rest/api/2/issue/{key}?expand=changelog`) to confirm human PO `accountId` (`HUMAN_ACCOUNT_ID`) provenance (placement into `Vom PO Freigegeben` or direct creation by human PO) for all regular sprint tickets, integrating Dimension 6 (`po_approval_pass`) into `qa-audit` without failing on legitimate ceremony tickets (`Review & Retro`, `Weekly Dual-Vendor Code Review`).
  4. *Audit Trail & Exception Disposition (`REQ-PRO-105.4`)*: Approved historical change-request exceptions (e.g. `ATT-7902` tests-only core service scaffolding approved in Jira comment on `2026-11-14T20:28:50`) SHALL have formal SUP.10 disposition comments recorded in Jira and living documentation.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-PRO-064` (Change Impact Analysis / SUP.10), `REQ-PRO-091` (QA audit protocol), and `REQ-PRO-097` (Sprint bin-packing) via net-new `REQ-PRO-105`. Targets `tools/jira_util.py` and `tools/test_jira_accounts.py`.
  2. *Historical Origin & Commit Trace*: `ATT-7749` (Sprint 46.6 Retro), `ATT-7902` (`43846f1a`), `ATT-8030` (Three-Tier Board Guard), `ATT-8162` (12h continuous sprint).
  3. *Root Reason for Existing Formulation*: Prior conventions lacked automated changelog verification, allowing unverified backlog items to enter active sprints without documented PO approval.
  4. *Preservation of Core Invariants*: Preserve `return-unstarted` returning untouched sprint tickets to ID 447; preserve `ensure-retro` active sprint placement; keep `ANT-Android-SDKs` untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* an agent attempting to create an issue with `--add-to-sprint`,
  • *When* `create-issue` runs,
  • *Then* direct sprint placement is blocked and the issue is created strictly in raw Backlog.
  • *Given* an issue in raw Backlog,
  • *When* an agent role invokes `move` or `pack-sprint` targeting `Vom PO Freigegeben` (ID 447) or an active sprint,
  • *Then* the operation is hard-rejected with a descriptive governance error.
  • *Given* an active sprint with regular sampled tickets and ceremony tickets,
  • *When* `qa-audit` executes Dimension 6,
  • *Then* regular tickets verify human PO changelog provenance, ceremony tickets pass exemption, and audit reports reflect `po_approval_pass`.
  • *Given* `ATT-7902`,
  • *When* audited under SUP.10,
  • *Then* formal disposition documentation confirms tests-only authorization by the Product Owner.
- **Invariants**: Zero `app/src/main/` production changes; `ANT-Android-SDKs` untouched at `160000`; coordinator ceremony flows (`pack-sprint`, `return-unstarted`, `ensure-retro`) preserved.

---

### REQ-PRO-106: Atomic REQ and TST ID Reservation Across Parallel Sprint Lanes (ATT-8149) [Verified]
- **Tests**: `TST-PRO-106`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/test_jira_accounts.py`
- **Rationale**: ASPICE 4.0 Audit Finding Minor (Jira sample ATT-7758, SWE.1 BP1, SUP.8 BP4) revealed that parallel sprint execution across decoupled git worktrees (`REQ-PRO-041`) introduces specification-time ID collision hazards. Local filesystem scans cannot observe unmerged ID allocations in parallel sibling lanes. To prevent collisions, silent renumbering drift, and audit trail inconsistencies, a POSIX `flock`-protected reservation registry anchored at `git rev-parse --git-common-dir` must coordinate ID allocation atomically across all worktrees, and Gate 2 must verify reservation provenance before approving specifications.
- **Description**:
  1. *Common-Dir Cross-Worktree ID Reservation Registry (`REQ-PRO-106.1`)*: `tools/jira_util.py` SHALL implement atomic ID reservation (`reserve-id <DOMAIN> <REQ|TST|BOTH> <TICKET_KEY> [--count N]`) backed by POSIX `flock` on `/tmp/att_id_reservation.lock`. Reservations SHALL be persisted to a shared JSON ledger located in the common git directory (`$(git rev-parse --git-common-dir)/att_id_reservations.json`), guaranteeing instantaneous cross-worktree visibility across all concurrent `Workspace: "share"` branches.
  2. *Next-ID Calculation with Active Reservation Awareness (`REQ-PRO-106.2`)*: When allocating next available IDs, the tooling SHALL evaluate both committed living documentation headings across `docs/requirements/*.md` and `docs/tests/*.md` as well as active reservations in the common-dir ledger, assigning strictly greater monotonic IDs (`max(committed, reserved) + 1`).
  3. *Gate 2 Reservation Provenance Verification (`REQ-PRO-106.3`)*: In `gate-verdict` on `[Req & Test Spec]` subtasks, `tools/jira_util.py` SHALL parse all newly introduced `REQ-*` and `TST-*` IDs in the deliverable and verify that each ID is registered to the target parent ticket in the shared reservation ledger, rejecting unreserved IDs to prevent collisions and uncoordinated drift.
  4. *Reservation Hygiene & Expiration Management (`REQ-PRO-106.4`)*: The tooling SHALL support explicit release (`release-id <TICKET_KEY>`) upon ticket completion or cancellation, clean reconciliation upon merge into sprint branches, and stale reservation expiration safeguards, while ensuring reservation files never trigger false-positive code orphan detections under `verify_requirement_governance.py --check-code-orphans`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-PRO-041` (Parallel sprint execution / `parallel_sprint_lock.py`) and `REQ-PRO-075` (Syntax governance) via net-new `REQ-PRO-106`. Targets `tools/jira_util.py` and `tools/test_jira_accounts.py`.
  2. *Historical Origin & Commit Trace*: `ATT-6163` (`REQ-PRO-041`), `ATT-6129` (`REQ-PRO-075`), `ATT-7758` / `ATT-8075` (`608c4e31`), `ATT-8149`.
  3. *Root Reason for Existing Formulation*: Prior tooling relied exclusively on local static regex scanning of worktree files, leaving concurrent sprint lanes blind to sibling allocations until Stage 5 merge.
  4. *Preservation of Core Invariants*: Build/merge locks on `/tmp/att_build_merge.lock` remain untouched; existing baselined and legacy requirement numbers remain immutable; `ANT-Android-SDKs` remains untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* concurrent sprint lanes running in disjoint worktrees,
  • *When* `jira_util.py reserve-id` is called simultaneously for the same domain prefix,
  • *Then* POSIX `flock` serializes access, each lane receives unique non-overlapping monotonic IDs, and the shared common-dir ledger is updated atomically.
  • *Given* a Stage 2 deliverable containing newly introduced `REQ-*` and `TST-*` IDs,
  • *When* `gate-verdict` executes for `[Req & Test Spec]`,
  • *Then* the audit verifies that all new IDs are properly reserved for the parent ticket, passing if registered and rejecting with an informative error if unreserved.
  • *Given* a reservation ledger file,
  • *When* `verify_requirement_governance.py --check-code-orphans` executes,
  • *Then* zero false-positive code orphan violations are reported.
- **Invariants**: Zero Android production code impact (`app/src/main/`); `ANT-Android-SDKs` untouched at `160000`; existing synthetic test fixtures and `parallel_sprint_lock.py` functionality preserved.

---

### REQ-PRO-107: Separated Gate Review Authorship, Evidence Checklists & Zero-Revision Alerts (ATT-8150) [Verified]
- **Tests**: `TST-PRO-107`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/sprint_metrics.py`, `tools/test_jira_accounts.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/jira-workflow/SKILL.md`
- **Rationale**: ASPICE 4.0 Finding M3 (SUP.1 Quality Assurance, GP 2.1.4, GP 2.2.4) highlighted systemic gate rubber-stamping caused by fused same-agent transitions (Gate N auditor immediately authoring Stage N+1), unstructured free-form gate comments, and multi-sprint 100% FTPR without audit warnings. Establishing independent review authorship, mandatory evidence-backed checklists in gate verdicts, and consecutive zero-revision retro alarms guarantees authentic adversarial evaluation across quality gates.
- **Description**:
  1. *Separated Gate N to Stage N+1 Authorship (`REQ-PRO-107.1`)*: `tools/jira_util.py submit-stage` SHALL enforce author-reviewer role separation by rejecting the submission of Stage N+1 if the calling actor/role matches the reviewer who recorded Gate N on that same ticket. Subagent topologies SHALL alternate `agent1` (Author) and `agent2` (Reviewer) turns without fused same-subagent transitions, while preserving backwards compatibility with already-closed prior tickets.
  2. *Mandatory Evidence-Backed Gate 1–5 Checklists (`REQ-PRO-107.2`)*: `tools/jira_util.py gate-verdict` on Gates 1–5 SHALL validate that the verdict submission contains structured checklist items (`[x]`, `PASS:`, or `✓`) and at least one concrete, verifiable evidence reference (`file:line`, commit SHA `[0-9a-f]{7,40}`, or test/command output indicator like `BUILD SUCCESSFUL`, `testDebugUnitTest`, or `OK`), rejecting superficial or ungrounded verdicts. Suspiciously rapid reviews (< 5 seconds elapsed between subtask start and verdict) SHALL be explicitly flagged in audit logging.
  3. *Multi-Sprint Rubber-Stamping Retro Alarm (`REQ-PRO-107.3`)*: `tools/sprint_metrics.py` SHALL evaluate multi-sprint Gate 1–5 First-Time Pass Rates in `process_metrics.jsonl`, automatically generating an ASPICE Finding M3 Rubber-Stamping Alert and posting it to the active sprint's Retro ticket whenever two or more consecutive sprints exhibit 100.0% Gate 1–5 FTPR with zero recorded revisions.
  4. *Governance & Protocol Harmonization (`REQ-PRO-107.4`)*: Rules `7.1` and `7.4` in `.agents/rules/aspice_governance.md` and `.agents/skills/jira-workflow/SKILL.md` SHALL be formally updated to deprecate same-agent fused handoffs, codifying persistent alternating pair reviews with independent Gate N to Stage N+1 transitions.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Modifies `REQ-PRO-060` (Composite stage CLI / fused handoffs) and extends `REQ-PRO-092` (Sprint metrics & plausibility warnings) via net-new `REQ-PRO-107`. Targets `tools/jira_util.py`, `tools/sprint_metrics.py`, and project governance rules.
  2. *Historical Origin & Commit Trace*: `ATT-4290` (`REQ-PRO-060`), `ATT-6163` (`REQ-PRO-092`), `ATT-8149` (`REQ-PRO-106`), `ATT-8150`.
  3. *Root Reason for Existing Formulation*: Fused transitions were introduced in ATT-4290 to reduce subagent invocation latency, but created an inherent conflict of interest that eliminated Gate 1–5 review friction.
  4. *Preservation of Core Invariants*: Single composite CLI call per stage submission (`submit-stage`) and gate verdict (`gate-verdict`) is preserved; subtasks transition directly to `Erledigt` on PASS; `ANT-Android-SDKs` remains untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* an agent attempting to submit Stage N+1 on a ticket,
  • *When* the caller actor matches the reviewer who recorded Gate N on that ticket,
  • *Then* `submit-stage` rejects the operation with an ASPICE SUP.1 separated authorship violation error.
  • *Given* a Gate 1–5 audit submission,
  • *When* `gate-verdict` executes,
  • *Then* it verifies structured checklist items and concrete evidence references (file:line, commit SHA, or command output hash), failing if missing or superficial.
  • *Given* two or more consecutive sprints in `process_metrics.jsonl` with 100.0% Gate 1–5 FTPR,
  • *When* `sprint-metrics` runs,
  • *Then* a prominent Rubber-Stamping Alert is emitted and posted to the sprint Retro ticket.
- **Invariants**: Zero Android runtime impact (`app/src/main/`); `ANT-Android-SDKs` untouched at `160000`; Rule 3 human decision gate preserved.

---

### REQ-PRO-108: Technical Role Separation for Agent Credentials & Git Commit Identity (ATT-8151, ATT-8876) [Verified]
- **Tests**: `TST-PRO-108`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/parallel_sprint_lock.py`, `tools/hoechstmass/tools/parallel_sprint_lock.py`, `tools/locked_build_merge.py`, `tools/test_jira_accounts.py`, `tools/test_flock_serialization.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, `docs/management/risk_register.md`
- **Rationale**: ASPICE 4.0 Finding M4 (SUP.1 Quality Assurance, GP 2.1.4, SUP.8 Configuration Management, BP4) identified that role separation between implementer and reviewer existed only at the prompt level. Any agent could assume any role via `--as`, `qa` had no credential mapping, and all commits were authored under a single human identity without agent or model provenance. Binding role selection to subagent identity, mapping dedicated QA credentials, appending verifiable commit trailers across both root and Höchstmaß mirrors, isolating cross-directory module imports, and documenting residual single-OS user risks establishes technical and auditable role independence.
- **Description**:
  1. *Subagent Identity & Role Binding (`REQ-PRO-108.1`)*: When the `JIRA_ACTOR` environment variable is defined in the subagent environment, `tools/jira_util.py` SHALL strictly reject any mismatched CLI `--as <role>` override with a role mismatch error. When `JIRA_ACTOR` is unset (manual developer CLI or coordinator invocation), `--as coordinator` and manual `--as <role>` calls SHALL continue to operate without rejection.
  2. *Dedicated QA Role Credential Mapping & Account Independence (`REQ-PRO-108.2`)*: `tools/jira_util.py` SHALL map role `qa` to dedicated credentials (`JIRA_QA_USER`, `JIRA_QA_TOKEN`), support `.env.jira.qa`, include `qa` in `get_config` role credential filtering, and enforce that `agent2` and `qa` operate under distinct Jira user accounts (different account IDs or usernames).
  3. *Producing Agent Identity & Reviewer Git Commit Trailers + Cross-Directory Isolation (`REQ-PRO-108.3`)*: Both `tools/parallel_sprint_lock.py` and its project-agnostic Höchstmaß mirror `tools/hoechstmass/tools/parallel_sprint_lock.py` SHALL implement `format_commit_with_trailers()`, `validate_commit_trailers()`, and `_merge_ticket_impl()` / `run_merge_ticket()` / CLI `--agent-role`, `--agent-model`, `--reviewed-by` trailer options using generic defaults (`"agent1"`, `"flash"`, `"Agent 2 (Reviewer)"`) so atomic squash merge commits append `Agent-Role:`, `Agent-Model:`, and `Reviewed-by:` without breaking `HoechstmassToolingContractTest`. Root test callers (`tools/test_jira_accounts.py` and `tools/test_flock_serialization.py`) MUST resolve sibling `tools/parallel_sprint_lock.py` deterministically even when `sys.modules["parallel_sprint_lock"]` or `sys.path` is pre-populated by `tools/hoechstmass/tools/`.
  4. *Single-OS User Residual Risk Documentation (`REQ-PRO-108.4`)*: `docs/management/risk_register.md` SHALL formally register the residual risk of local subagent process co-location under a single operating system user account and document the layered mitigations (token isolation, role binding, commit trailers, CI gating).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-PRO-060` (Composite CLI role operations) and `REQ-PRO-041` (Parallel sprint lock & atomic commit merging) via `REQ-PRO-108` (`REQ-PRO-108.3`). Targets `tools/jira_util.py`, `tools/parallel_sprint_lock.py`, `tools/hoechstmass/tools/parallel_sprint_lock.py`, `tools/test_jira_accounts.py`, `tools/test_flock_serialization.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`, and `docs/management/risk_register.md`.
  2. *Historical Origin & Commit Trace*: `ATT-4290` (`REQ-PRO-060`), `ATT-7025` (`REQ-PRO-041`), `ATT-8150` (`REQ-PRO-107`), `ATT-8151` (`f0dfe76d`), `ATT-8207` (`3b390f63`); cross-directory `sys.modules` shadowing pattern matches `ATT-8875` (`bc1a50c7`), refined under `ATT-8876`.
  3. *Root Reason for Existing Formulation*: `ATT-8151` added trailer helpers only to root `tools/parallel_sprint_lock.py`, and root tests relied on bare `import parallel_sprint_lock` assuming unshadowed `sys.path` / `sys.modules`.
  4. *Preservation of Core Invariants*: Standalone manual CLI usage when `JIRA_ACTOR` is unset remains functional; `HoechstmassToolingContractTest.kt` project-agnostic checks (zero `ATT-`/proprietary IDs, stdlib-only), POSIX flock locking, and `ANT-Android-SDKs` submodule (`160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`) are preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a subagent process launched with `JIRA_ACTOR=agent1`,
  • *When* it calls `tools/jira_util.py --as agent2 gate-verdict ...`,
  • *Then* the invocation is rejected with a role mismatch error.
  • *Given* an execution environment without `JIRA_ACTOR`,
  • *When* `tools/jira_util.py --as coordinator show ATT-8151` is executed,
  • *Then* the command succeeds without role mismatch rejection.
  • *Given* configured `agent2` and `qa` credentials,
  • *When* `tools/jira_util.py` resolves accounts,
  • *Then* `qa` resolves to dedicated credentials and accounts are verified distinct.
  • *Given* `sys.modules["parallel_sprint_lock"]` pre-populated by an unrelated directory or `tools/hoechstmass/tools` on `sys.path[0]`,
  • *When* `test_tst_pro_108_3_git_commit_trailers_formatting` (and `test_flock_serialization.py`) executes,
  • *Then* it resolves sibling `tools/parallel_sprint_lock.py` cleanly without raising `AttributeError`.
  • *Given* `tools/hoechstmass/tools/parallel_sprint_lock.py`,
  • *When* `format_commit_with_trailers`, `validate_commit_trailers`, or `--merge-ticket` is executed,
  • *Then* valid `Agent-Role:`, `Agent-Model:`, and `Reviewed-by:` trailers are appended and validated while `HoechstmassToolingContractTest` passes with zero proprietary strings.
- **Invariants**: Zero Android production code impact (`app/src/main/`); `ANT-Android-SDKs` untouched at `160000`; `HoechstmassToolingContractTest.kt` invariants preserved; existing test fixtures and POSIX flock semantics preserved; `Localization Parity: N/A - no UI strings`.

---

### REQ-PRO-109: Stage Transition Precondition Enforcement, Impl-Plan Gate Validation & Bypass Prevention (ATT-8154) [Verified]
- **Tests**: `TST-PRO-109`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/test_jira_accounts.py`
- **Rationale**: ASPICE 4.0 Audit Finding `Observation (SUP)` (SUP.1 BP3, GP 2.1.4) identified four critical gate bypass paths in tooling: `submit_stage` auto-advanced parent tickets through multiple stages at once without gate approvals, `final_review_verdict` moved parents past Gate 5 from any prior status, `check_gate` accepted arbitrary non-Impl-Plan keys as long as status was `Erledigt`, and the Stage 6 Pros/Cons check was a naive substring search susceptible to keyword stuffing. Enforcing strict predecessor status preconditions, validating `[Impl-Plan]` subtasks, and demanding structured review ceremony sections guarantees that quality gates cannot be skipped programmatically.
- **Description**:
  1. *Strict Predecessor Stage Validation in `submit-stage` (`REQ-PRO-109.1`, [Verified])*: `tools/jira_util.py submit-stage` SHALL enforce that the parent ticket is in the exact expected predecessor stage before creating or advancing a stage sub-task. For Stage 1 (`spec["parent_stage"] == "analysis"`), the parent SHALL be in `zu erledigen` (advancing single-step to `analysis` per Rule 78) or already in `analysis`; for Stages 2 through 5, `submit-stage` SHALL strictly require that `current_parent_status == desired_parent_stage` (`test spec`, `implementation plan`, `implementation`, `test` respectively), rejecting any multi-stage skip (such as calling Stage 4 while parent is in `Analysis`) with an exit code of 1.
  2. *Strict Stage 6 Gate 5 Prerequisite Validation in `final-review-verdict` (`REQ-PRO-109.2`, [Verified])*: `tools/jira_util.py final-review-verdict` SHALL strictly reject execution on parent tickets that are not in `Final Review (Agent)`, prohibiting premature parent stage advancement past Gate 5, while preserving `--bounce-target` healing and standard bounce transitions back to `Implementation`, `Analysis`, or `Zu erledigen`.
  3. *Strict Subtask & Impl-Plan Summary Validation in `check-gate` (`REQ-PRO-109.3`, [Verified])*: `tools/jira_util.py check-gate` SHALL query `issuetype`, `summary`, `status`, and `parent`, validating that `issue_key` is a sub-task (`issuetype.subtask == True`) and that its summary matches the `[Impl-Plan]` prefix/pattern (Gate 3). If the issue is not a sub-task or does not represent an `[Impl-Plan]` subtask, it SHALL reject verification with an exit code of 1 regardless of issue status.
  4. *Structured Pros/Cons & Recommendation Validation in `final-review-verdict` (`REQ-PRO-109.4`, [Verified])*: `tools/jira_util.py final-review-verdict` on `PASS` SHALL validate that the report text contains structured markdown sections with non-empty content for Pros (`* *Pros*:` or `Pros (Was ist gut/gelungen?)`), Cons / Defects (`* *Cons*:` or `Cons / Auffälligkeiten / Defects Identified`), and Recommendation (`* *Würdest du das freigeben?*:` or `Freigabe-Empfehlung`), or a structured markdown table with >= 2 evaluated options, rejecting bare keyword stuffing.
  5. *Sanctioned Workflow & Protection Invariants (`REQ-PRO-109.5`, [Verified])*: Tooling changes SHALL strictly preserve all sanctioned Coordinator workflows (`pack-sprint`, `return-unstarted`, `carryover-wip`, `archive-po-acceptance`, `defer-systemtest`), `ATT-8153` QA non-conformance escalation, `ATT-8426` decoupled 7-day review currency, and post-bounce parent transitions back to `Final Review (Agent)`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-109` refining `REQ-PRO-016` (Human Gate & Preconditions), `REQ-PRO-058` (Stage 6 Carbon Review), and `REQ-PRO-060` (Stage submissions). Targets `tools/jira_util.py` and `tools/test_jira_accounts.py`.
  2. *Historical Origin & Commit Trace*: Sprint 2026-11-16_03_Nacht via ticket `ATT-8154` under Epic `ATT-8138` (ASPICE 4.0 Audit Remediation).
  3. *Root Reason for Existing Formulation*: Early composite CLI commands auto-walked parent stages forward in a loop for local development convenience, creating bypass paths observed during ASPICE audit.
  4. *Preservation of Core Invariants*: Inviolable human decision gate (`REQ-PRO-016`), role separation (`agent1` vs `agent2`), 3-bounce healing loop, POSIX flock merge lock, pure Python stdlib offline resilience strictly preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a parent ticket in `Analysis`,
  • *When* `tools/jira_util.py submit-stage <PARENT> 4 ...` is invoked,
  • *Then* the command fails with an error and non-zero exit code, rejecting multi-stage forward jumping.
  • *Given* a parent ticket not in `Final Review (Agent)` (e.g. in `Implementation` or `Test`),
  • *When* `tools/jira_util.py final-review-verdict <PARENT> PASS ...` is invoked,
  • *Then* the command fails with an error and non-zero exit code.
  • *Given* an issue key that is not an `[Impl-Plan]` subtask (e.g. an Analysis subtask or parent ticket),
  • *When* `tools/jira_util.py check-gate <KEY>` is run,
  • *Then* the command fails with an error and non-zero exit code even if the status is `Erledigt`.
  • *Given* a Stage 6 review report with plain keyword stuffing but without structured section headers,
  • *When* `tools/jira_util.py final-review-verdict <PARENT> PASS ...` is invoked,
  • *Then* the command rejects the report with an error.
- **Invariants**: Zero Android production code impact (`app/src/main/`); `ANT-Android-SDKs` untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`; existing test fixtures and POSIX flock semantics preserved.

---

### REQ-PRO-110: Integration Verification Test Cases for INT-SWE-01 to INT-SWE-04 (ATT-8155) [Verified]
- **Tests**: `TST-PRO-110`, `TST-INT-009`, `TST-INT-010`, `TST-INT-011`, `TST-INT-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/integration/UiPresentationIntegrationTest.kt`, `ViewModelRepositoryIntegrationTest.kt`, `InterServiceIngestionIntegrationTest.kt`, `HardwareHalIngestionIntegrationTest.kt`, `build/AspiceSweAuditContractTest.kt`
- **Rationale**: ASPICE 4.0 Assessment (2026-11-15) Finding `M6` (SWE.5 BP1–BP7, rating PA 1.1 = P) established that while `docs/architecture/integration_strategy.md` defines integration steps `INT-SWE-01..08` across interfaces `IF-SWE-01..08`, integration test verification was non-effective: `INT-SWE-01..04` were never refined into traceable test specifications (`TST-INT-*`), instrumented tests were limited to 3 smoke checks with zero Compose UI tests, and no versioned machine-readable JUnit XML evidence existed for component boundary interactions. Implementing formal test specifications, Robolectric JVM integration tests, and evidence export for `INT-SWE-01..04` establishes verifiable SWE.5 compliance.
- **Description**:
  1. *INT-SWE-01: UI to ViewModel MVI Integration (`REQ-PRO-110.1`, [Verified])*: Jetpack Compose Composables (`ControlTrackingButton.kt`) and ViewModels (`TrackingViewModel.kt`, `ControlTrackingViewModel.kt`, `TrackingTabsViewModel.kt`) SHALL have integration verification test coverage via Robolectric `createComposeRule()` asserting unidirectional MVI `StateFlow` / `LiveData` collection (`uiState`, `screenMode`, `trackingMode`) and action dispatch (`onStartTracking()`, `onPauseTracking()`, `onResumeTracking()`, `onStopTracking()`, `updateScreenMode()`, `setScreenMode()`) with `waitForIdle()` Compose node recomposition checks without emulator dependency.
  2. *INT-SWE-02: ViewModel to Repository Data Layer Integration (`REQ-PRO-110.2`, [Verified])*: ViewModels (`WorkoutSummariesViewModel.kt`) and repositories (`WorkoutRepository.kt`, `BANALServiceRepository.kt`) SHALL have integration test coverage asserting real SQLite updates (`WorkoutSummariesDatabaseManager.java` via `RealSqliteTestHelper.kt`) trigger reactive `Flow` emissions (`getWorkoutById`, `allWorkouts`) to ViewModel `StateFlow` without main-thread deadlocks.
  3. *INT-SWE-03: Inter-Service Ingestion Binder IPC Integration (`REQ-PRO-110.3`, [Verified])*: Inter-service communication between `TrackerService.java` and `BANALService.java` via `BANALServiceComm` local binder SHALL have integration test coverage asserting 1-Hz batch polling (`sampleAndWriteToDb`, `getBestSensorData()`, `getAllSensorData()`) into `LiveWorkoutSession` and SQLite (`WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`), sensor priority arbitration via `MySensorManager.java`, and unbind null-safety resilience.
  4. *INT-SWE-04: Hardware HAL Byte Stream Ingestion & Sensor Replay (`REQ-PRO-110.4`, [Verified])*: Ingestion of Bluetooth SIG GATT characteristic byte streams (`BTLEHeartRateDevice.java` `0x2A37`, `BTLEBikePowerDevice.java` `0x2A63`, `BTLERadarDevice.java` `6a4e3204` V1 & V2 `parseV2ThreatPacket`) and Location updates (`SpeedAndLocationDevice_GPS.java` `onNewLocation()`) into `MySensorManager.java` and `RadarStateRepository.kt` SHALL have integration test coverage asserting binary packet parsing, location accumulation, and real `BTLERadarDevice` watchdog timeout debounce (`WATCHDOG_TIMEOUT_MS` = 3,500 ms).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-110` refining `REQ-PRO-045` (`docs/architecture/integration_strategy.md`) and `docs/architecture/interfaces.md` (`IF-SWE-01..04`). Targets `app/src/test/java/com/atrainingtracker/trainingtracker/integration/` and `tools/generate_test_evidence.py`.
  2. *Historical Origin & Commit Trace*: Sprint `2026-11-16_03_Nacht` / `2026-11-17_01_Früh` via ticket `ATT-8155` (`96bfc669`, `23009d93`, Bounce 2/3 Rule 8.7 grounding remediation) resolving ASPICE 4.0 Assessment (2026-11-15) Finding `M6` (SWE.5 BP1–BP7, PA 1.1 = P).
  3. *Root Reason for Existing Formulation*: Initial `REQ-PRO-110` text inherited unverified component aliases before exact class/method verification under Rule 8.7; Bounce 2/3 aligned every cited path/symbol with real production code and added `TrackingViewModel` (`uiState`, `updateScreenMode()`) Compose recomposition verification.
  4. *Preservation of Core Invariants*: Preserves the 8-step bottom-up integration order, legacy `TST-INT-002..008`, Rule 79 / Level 1 Robolectric fast gate, and zero modifications to `app/src/main/` or `ANT-Android-SDKs` (`0e8cea71`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `ControlTrackingButton.kt`, `ControlTrackingViewModel.kt`, `TrackingTabsViewModel.kt`, and `TrackingViewModel.kt` composed via `createComposeRule()`,
  • *When* `onStartTracking()`, `onPauseTracking()`, `onResumeTracking()`, `onStopTracking()`, `updateScreenMode()`, or `setScreenMode()` are dispatched,
  • *Then* `uiState` / `screenMode` / `trackingMode` state changes recompose Compose UI nodes (`waitForIdle()` + `assertTextEquals()`) without exceptions.
  • *Given* `WorkoutRepository.kt` and `WorkoutSummariesViewModel.kt` backed by real `WorkoutSummariesDatabaseManager.java` SQLite,
  • *When* workout summary records are inserted and updated,
  • *Then* `getWorkoutById` and `allWorkouts` emit updated records to the ViewModel StateFlow.
  • *Given* `TrackerService.java` connected to real `BANALService.java` (`BANALServiceComm`),
  • *When* `sampleAndWriteToDb()` polls `getBestSensorData()` and `getAllSensorData()`,
  • *Then* sensor telemetry is arbitrated by `MySensorManager.java`, persisted to SQLite, and unbind handles null gracefully.
  • *Given* GATT byte streams for HR (`0x2A37`), Power (`0x2A63`), Radar V1/V2 (`6a4e3204`), and `Location` fixes,
  • *When* ingested via `BTLEHeartRateDevice`, `BTLEBikePowerDevice`, `BTLERadarDevice`, and `SpeedAndLocationDevice_GPS`,
  • *Then* packets parse into `MySensorManager` / `RadarStateRepository` and `BTLERadarDevice` watchdog (`3,500 ms`) transitions to `DISCONNECTED_ERROR`.
- **Invariants**: Zero Android production code impact (`app/src/main/`); `ANT-Android-SDKs` untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`; existing test fixtures and POSIX flock semantics preserved.

---

### REQ-PRO-111: Integration Verification Test Cases for INT-SWE-05 to INT-SWE-08 (ATT-8156) [Verified]
- **Tests**: `TST-PRO-111`, `TST-INT-013`, `TST-INT-014`, `TST-INT-015`, `TST-INT-016`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/integration/DomainCalculatorsIntegrationTest.kt`, `PersistenceSqliteIntegrationTest.kt`, `FileExportersIntegrationTest.kt`, `CloudHealthConnectIntegrationTest.kt`, `build/AspiceSweAuditContractTest.kt`, `docs/architecture/integration_strategy.md`
- **Rationale**: Completes ASPICE 4.0 Assessment (2026-11-15) Finding `M6` (SWE.5 BP1–BP7) remediation after `ATT-8155` (`INT-SWE-01..04`) by establishing genuine real-component cross-boundary integration tests for `INT-SWE-05..08` (`IF-SWE-05..08`) and reconciling stale metrics and emulator policy in `docs/architecture/integration_strategy.md` against `docs/engineering/test_evidence/sprint_455.md` and `.agents/skills/stage5-verification/SKILL.md`.
- **Description**:
  1. *INT-SWE-05: Domain Calculators & Algorithms (`REQ-PRO-111.1`, [Verified])*: Pure-JVM calculators (`AutoPauseManager`, `PowerPhysiologyCalculator`, `PowerHrDynamicsCalculator`, `WorkoutClusterEngine`, `ClimbDetector`) SHALL have integration test coverage driven by synthetic telemetry and elevation time-series without primitive constant stubs.
  2. *INT-SWE-06: Persistence SQLite Foundation (`REQ-PRO-111.2`, [Verified])*: Database managers (`WorkoutSamplesDatabaseManager`, `WorkoutSummariesDatabaseManager`, `KnownLocationsDatabaseManager`, `LapsDatabaseManager`) and `KnownLocationsRepository` SHALL have Robolectric SQLite integration test coverage asserting WAL concurrency, dynamic sample table creation, bulk inserts, and non-destructive `onUpgrade` schema parity.
  3. *INT-SWE-07: Repository/ExportManager to File Exporters (`REQ-PRO-111.3`, [Verified])*: Streaming file writers (`FitFileWriter`, `GPXFileWriter`, `TCXFileWriter`) driven from real SQLite records via `ExportManager` / `WorkoutRepository` SHALL have integration test coverage asserting valid FIT/GPX/TCX output, `.tmp` atomic cleanup, and `ExportStatusDatabaseManager` updates.
  4. *INT-SWE-08: Repository/ExportManager to Cloud & Health Connect (`REQ-PRO-111.4`, [Verified])*: External uploaders and Health Connect connectors (`StravaUploader`, `DropboxUploader`, `HealthConnectManager`, `HealthConnectHrvImporter`) wired to real `ExportStatusDatabaseManager` / `HrvReadinessRepository` with authentic OkHttp `Interceptor` / `HealthConnectClient` doubles SHALL have integration test coverage asserting bearer-token injection, multipart upload + polling + PUT update, HTTP 503 retry classification, `DropboxUploader` missing-credential guard, session mapping, and nocturnal HRV import.
  5. *Integration Strategy Factual Sync (`REQ-PRO-111.5`, [Verified])*: `docs/architecture/integration_strategy.md` MUST be synchronized with authentic `sprint_455.md` metrics (`6,540` unit tests / `2,635.73s` sum; `1,119` suites / `29m 21s` Tier-2 wall-clock per `Sprint_Review_and_Retro_ATT-8500.md`), Level 1 `INT-SWE-01..08` coverage, and `emulator-5554` (`Pixel_8_Android_15`) Stage 5 policy.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new requirement `REQ-PRO-111` refining `REQ-PRO-045` (`docs/architecture/integration_strategy.md`) and `docs/architecture/interfaces.md` (`IF-SWE-05..08`).
  2. *Historical Origin & Commit Trace*: Sprint `2026-11-17_01_Früh` via `ATT-8156`, extending healed `ATT-8155` (`b81888c8`) for ASPICE 4.0 Finding `M6`.
  3. *Root Reason for Existing Formulation*: `integration_strategy.md` specified `INT-SWE-05..08` without executable test suites and retained outdated test counts (`3,660+`), runtime estimates (`~2–3 minutes`), and retired-emulator text.
  4. *Preservation of Core Invariants*: Preserves `REQ-PRO-045`, `REQ-PRO-110`, `TST-INT-002..012`, zero `app/src/main/` modifications, and `ANT-Android-SDKs` at `0e8cea71`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* synthetic telemetry and elevation profiles,
  • *When* evaluated by real `AutoPauseManager`, `PowerPhysiologyCalculator`, `PowerHrDynamicsCalculator`, `WorkoutClusterEngine`, and `ClimbDetector`,
  • *Then* calculated physiology, cluster, climb, and auto-pause transitions match deterministic invariants.
  • *Given* real SQLite database managers and `KnownLocationsRepository`,
  • *When* dynamic tables are created, concurrent WAL writes occur, and `onUpgrade` runs,
  • *Then* schema parity and persisted records remain intact without locks or data loss.
  • *Given* persisted SQLite workout data and temp storage,
  • *When* `ExportManager` executes `FitFileWriter`, `GPXFileWriter`, and `TCXFileWriter`,
  • *Then* valid FIT/GPX/TCX outputs are generated, `.tmp` artifacts are cleaned up, and `ExportStatusDatabaseManager` records completion.
  • *Given* `StravaUploader`/`DropboxUploader` (OkHttp `Interceptor` double) and `HealthConnectManager`/`HealthConnectHrvImporter` (fake `HealthConnectClient`) wired to real `ExportStatusDatabaseManager` and `HrvReadinessRepository`,
  • *When* upload, HTTP 503 retry check, Dropbox credential guard, workout sync, and HRV import execute,
  • *Then* bearer-token multipart upload/PUT + retry classification, Health Connect record mapping, and nocturnal HRV persistence succeed.
  • *Given* `docs/architecture/integration_strategy.md`,
  • *When* reviewed against `sprint_455.md` and `stage5-verification/SKILL.md`,
  • *Then* test counts (`6,540`), suite counts (`1,119`), runtime (`29m 21s` Tier-2 / `2,635.73s` sum), and `emulator-5554` policy match reality.
- **Invariants**: Zero Android production code impact (`app/src/main/`); `ANT-Android-SDKs` untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`; existing test fixtures and POSIX flock semantics preserved.

---

### REQ-PRO-112: Simulator Self-Test Scoping & Release Gate Honesty (ATT-8157) [Verified]
- **Tests**: `TST-PRO-112`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemIntegrationTestContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseManagerSystemEvidenceContractTest.kt`, `tools/generate_release_verification_summary.py`, `.agents/skills/release-manager/SKILL.md`, `docs/architecture.md`, `docs/system/sys_integration_tests.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`
- **Rationale**: Resolves ASPICE 4.0 Assessment (2026-11-15) Finding `M6` on system-level testing honesty (`ATT-8157`): `tools/run_system_integration_tests.py` ran pure-Python simulator checks and constant-arithmetic assertions without executing the Android APK, ADB, or emulator, while `.agents/skills/release-manager/SKILL.md` (with broken `--output-json` CLI drift vs `--output`), `tools/generate_release_verification_summary.py`, `docs/architecture.md`, `docs/releases/`, and `docs/releases/V5.0.0/` represented `system_integration_results.json` as a blocking SYS.4 app-integration release gate.
- **Description**:
  1. *Simulator Self-Test Rename & Rescoping (`REQ-PRO-112.1`, [Verified])*: `tools/run_system_integration_tests.py` and `tools/test_system_integration_tests.py` SHALL be renamed and rescoped to `tools/run_simulator_self_tests.py` and `tools/test_simulator_self_tests.py` (`SimulatorSelfTestRunner`), explicitly classified as pure-Python developer simulator self-tests (testing `ble_hr_simulator.py`, `ble_power_simulator.py`, `ble_radar_simulator.py` contracts), eliminating misleading constant-arithmetic claims (`(10 - 65530) & 0xFFFF`, local `backoffs`/`oauth_response` literals) and aligning CLI `--output` parity with `SystemIntegrationTestContractTest.kt`.
  2. *Non-Blocking Release Gate Removal (`REQ-PRO-112.2`, [Verified])*: `system_integration_results.json` SHALL be removed as a mandatory blocking SYS.4 release gate in `tools/generate_release_verification_summary.py` (`collect_sys4_summary()`), `tools/test_generate_release_verification_summary.py`, `.agents/skills/release-manager/SKILL.md`, `docs/releases/README.md`, `docs/releases/TEMPLATE.md`, and `ReleaseManagerSystemEvidenceContractTest.kt`; blocking release gating remains anchored strictly on unit/integration tests (`INT-SWE-01..08`, CI `AppSmokeAndroidTest.kt`) and hardware-in-the-loop `SYS.5` sign-off (`sys_verification_record.md`) + `verification_summary.md`.
  3. *Honest Documentation & V5.0.0 Reclassification (`REQ-PRO-112.3`, [Verified])*: `docs/architecture.md` (§6.2, §6.4), `docs/system/sys_integration_tests.md`, and `docs/releases/V5.0.0/` (`verification_summary.md`, `system_integration_results.json`) SHALL disclose honestly that Python simulators are developer tools only, physical-sensor system verification is manual hardware-in-the-loop (`SYS.5`), and legacy `V5.0.0` `system_integration_results.json` reflects historical simulator self-tests rather than app execution (without fabricating hardware logs).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-112` refining `REQ-PRO-068`, `REQ-PRO-072`, and `REQ-PRO-074.4` across `tools/`, `.agents/skills/release-manager/SKILL.md`, `docs/architecture.md`, `docs/system/sys_integration_tests.md`, `docs/releases/`, and build contract tests.
  2. *Historical Origin & Commit Trace*: Sprint `2026-11-17_01_Früh` via `ATT-8157`, following `ATT-8155` (`b81888c8`) and `ATT-8156` (`84767320`) under Epic `ATT-8138`.
  3. *Root Reason for Existing Formulation*: `ATT-6166`, `ATT-6169`, and `ATT-6138` wired Python simulator JSON into release blocking gates while `SKILL.md` referenced a nonexistent `--output-json` flag, producing false SYS.4 confidence without executing Android code.
  4. *Preservation of Core Invariants*: Preserves simulator tool unit testing (`ble_hr_simulator.py`, `ble_power_simulator.py`, `ble_radar_simulator.py`, `fake_gps.py`, `replay_workout.py`), `SYS.5` real-device release gating, `verification_summary.md` deviation blocking, zero `app/src/main/` changes, and `ANT-Android-SDKs` (`0e8cea71`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `tools/run_simulator_self_tests.py` and `tools/test_simulator_self_tests.py`,
  • *When* executed via `python3`,
  • *Then* simulator self-tests pass against real simulator modules without claiming Android/emulator integration, and `--output` JSON export works cleanly.
  • *Given* `tools/generate_release_verification_summary.py` run for a release tag without `system_integration_results.json`,
  • *When* unit tests, traceability coverage, and `sys_verification_record.md` pass,
  • *Then* `collect_sys4_summary()` raises zero missing-gate deviations and `verification_summary.md` evaluates to `PASS (READY FOR RELEASE)`.
  • *Given* `docs/architecture.md`, `docs/system/sys_integration_tests.md`, `docs/releases/{README,TEMPLATE}.md`, `docs/releases/V5.0.0/`, `.agents/skills/release-manager/SKILL.md`, `SystemIntegrationTestContractTest.kt`, and `ReleaseManagerSystemEvidenceContractTest.kt`,
  • *When* audited via Gradle contract tests and `verify_requirement_governance.py`,
  • *Then* all tests pass with explicit honest simulator classification and zero false SYS.4 blocking claims.
- **Invariants**: Zero Android production code impact (`app/src/main/`); `ANT-Android-SDKs` untouched at `0e8cea714a231fb9565170d4ed01eafa868f9798`; pure Python 3 stdlib for `tools/` test runners.

---

### REQ-PRO-113: Measured NFR Verification, Manual Protocol Honesty & Evidence Pipeline (ATT-8158) [Verified]
- **Tests**: `TST-PRO-113`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/NonFunctionalRequirementsContractTest.kt`, `docs/engineering/test_evidence/nfr_manual_protocol_template.md`, `tools/generate_test_evidence.py`, `tools/test_generate_test_evidence.py`, `docs/requirements/req_process_stability.md`, `docs/tests/tst_process_stability.md`
- **Rationale**: Resolves ASPICE 4.0 Assessment (2026-11-15) Finding `M8` (`SWE.2 BP3`, `SWE.6 BP3`, `ATT-8158`): `NonFunctionalRequirementsContractTest.kt` previously marked all 18 `REQ-NFR-001`..`018` and `TST-NFR-001`..`018` as `[Verified]` solely via markdown substring matching, without runtime timing, memory, storage, or throttle measurements, and without distinguishing JVM-measurable NFRs from hardware-only manual protocols.
- **Description**:
  1. *Measured JVM/Robolectric NFR Benchmarks (`REQ-PRO-113.1`, [Verified])*: The 11 JVM-measurable NFRs (`REQ-NFR-001, 002, 003, 005, 007, 008, 009, 010, 011, 013, 014`) SHALL be verified by executable JVM/Robolectric benchmarks/tests that execute JIT warmup, measure actual elapsed timing, heap delta, SQLite file growth, or emission rate metrics against the documented §4.9 budgets, and emit machine-readable NFR metrics (`app/build/reports/nfr/nfr_measurements.json`).
  2. *Honest Attested Manual Protocol Classification (`REQ-PRO-113.2`, [Verified])*: The 7 hardware/battery/Doze/Play-Vitals NFRs (`REQ-NFR-004, 006, 012, 015, 016, 017, 018`) SHALL use `Verification Method: On-Device Manual` and MUST remain `[Implemented]` / `[Planned]` (never `[Verified]` via unit tests) until an attested physical-device measurement report is recorded.
  3. *Evidence Ingestion & Contract Guardrail (`REQ-PRO-113.3`, [Verified])*: `tools/generate_test_evidence.py` SHALL ingest measured NFR JSON metrics and manual-protocol attestation status into `docs/engineering/test_evidence/<target>.{md,json}`, and `NonFunctionalRequirementsContractTest.kt` SHALL enforce measured benchmark & manual-protocol artifact integrity rather than raw markdown threshold-string presence.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-113` refining `REQ-NFR-001`..`018`, `REQ-PRO-052`, and `REQ-PRO-100` across `NonFunctionalRequirementsContractTest.kt`, `tools/generate_test_evidence.py`, and living documentation shards.
  2. *Historical Origin & Commit Trace*: Sprint `2026-11-17_01_Früh` via `ATT-8158`, following `ATT-8157` (`1750ab64`) under Epic `ATT-8138`.
  3. *Root Reason for Existing Formulation*: `ATT-6139` / `ATT-6181` / `ATT-6735` relied on `NonFunctionalRequirementsContractTest.kt` doc-string assertions and had no mechanism to measure budgets or feed NFR metrics into `docs/engineering/test_evidence/`.
  4. *Preservation of Core Invariants*: Preserves all 18 numeric budgets, `ArchitectureConformanceContractTest.kt` §4.9 checks, `TrackerService` / `WorkoutRepository` SQLite persistence correctness (offloading synchronous extrema SQLite I/O from the 1-Hz tick to `mDbExecutor` while keeping in-memory StateFlow updates reactive), and `ANT-Android-SDKs` (`0e8cea71`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the 11 JVM-measurable NFR benchmarks executed under `./gradlew testDebugUnitTest`,
  • *When* warmup and measured loops complete,
  • *Then* all 11 measured metrics satisfy documented budgets and emit structured values to `app/build/reports/nfr/nfr_measurements.json`.
  • *Given* `tools/generate_test_evidence.py` executed after unit tests,
  • *When* generating `docs/engineering/test_evidence/<target>.{md,json}`,
  • *Then* measured Group A metrics and Group B `On-Device Manual` `[Planned]`/`[Implemented]` statuses appear transparently without fabricated hardware results.
  • *Given* `NonFunctionalRequirementsContractTest.kt` and `tools/verify_requirement_governance.py`,
  • *When* executed,
  • *Then* string-only doc-presence verification is replaced by authentic benchmark/protocol verification and governance exits `0`.
- **Invariants**: Zero unverified hardware `[Verified]` statuses; `ANT-Android-SDKs` untouched; zero main-thread or 1-Hz tick synchronous SQLite extrema writes.

---

### REQ-PRO-114: Living Detailed Design & State Machine Models for Core Services (ATT-8159) [Verified]
- **Tests**: `TST-PRO-114`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/architecture/detailed_design/tracker_service.md`, `docs/architecture/detailed_design/banal_service.md`, `docs/architecture/detailed_design/my_btle_device.md`, `docs/architecture.md`, `.agents/skills/stage3-impl-plan/SKILL.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/DetailedDesignParityContractTest.kt`
- **Rationale**: Resolves ASPICE 4.0 Assessment (2026-11-15) Finding `M9` (`SWE.3 BP1/BP2/BP4`, `ATT-8159`): detailed design previously existed only as frozen per-ticket implementation plans, KDoc, and requirement prose, with no unit-level dynamic state machine models for the three core services (`TrackerService`, `BANALService`, `MyBTLEDevice`) and no Stage 3 governance rule enforcing living detailed-design maintenance.
- **Description**:
  1. *Unit Detailed Design Documents & State Machine Models (`REQ-PRO-114.1`, [Verified])*: `docs/architecture/detailed_design/` SHALL maintain three unit-level detailed-design documents (`tracker_service.md`, `banal_service.md`, `my_btle_device.md`), each specifying a Mermaid `stateDiagram-v2` model, event/guard/transition tables, external/internal interface tables (`IF-SWE-*` / SWE.2 alignment), threading & concurrency contracts, error-handling & fault-recovery mechanisms, and bidirectional traceability to `ATT-7902` characterisation and unit test suites (`TrackerServiceStateMachineCharacterisationTest`, `TrackerServiceCrashRecoveryCharacterisationTest`, `TrackerServiceIntegrationTest`, `TrackerServiceFinalizationTest`, `TrackerServiceResilienceTest`, `TrackerServiceAsyncInitTest`, `TrackerServiceResumeTest`, `TrackerServiceRrFlushTest`, `TrackerServiceExportGatingTest`, `BANALServiceArbitrationCharacterisationTest`, `BANALServiceLifecycleTest`, `MyBTLEDeviceLifecycleTest`, `MyBTLEDeviceQueueTest`, `MyBTLEDeviceAddressAndSearchTest`).
  2. *SWE.2 Cross-Reference & Stage 3 Living Detailed-Design Rule (`REQ-PRO-114.2`, [Verified])*: `docs/architecture.md` SHALL cross-reference `docs/architecture/detailed_design/` as the authoritative SWE.3 unit-design layer, and `.agents/skills/stage3-impl-plan/SKILL.md` SHALL require scheduling a living detailed-design update step whenever an implementation plan modifies state handling, transitions, or concurrency contracts of `TrackerService`, `BANALService` / `DeviceManager`, or `MyBTLEDevice`.
  3. *Automated Code-Parity Contract Verification (`REQ-PRO-114.3`, [Verified])*: `DetailedDesignParityContractTest.kt` SHALL parse the living detailed-design documents under `docs/architecture/detailed_design/` and assert that every documented state/enum constant (`TrackingMode`, `AutoPauseState`, `TrackerService.StartType`, `MyBTLEDevice.State`), key lifecycle/concurrency field & method symbol (`mIsStopping`, `mTrackingInterrupted`, `mIsRehydrating`, `mSessionGeneration`, `mDbExecutor`, `mScheduler`, `mRrFlushExecutor`, `cMyRemoteDeviceCurrentlySearchingFor`, `mSearchQueue`, `mMyRemoteDeviceTries`, `mGattQueue`, `mGattLock`, `pauseGattOperations`, `resumeGattOperations`, `startScanAssistance`, `readNextCharacteristic`, `configureServices`), and cited test class exists verbatim in `app/src/main/` and `app/src/test/` with zero drift.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-114` refining `REQ-PRO-034`, `REQ-PRO-043`, and `REQ-ARC-008` across `docs/architecture/detailed_design/`, `docs/architecture.md`, `.agents/skills/stage3-impl-plan/SKILL.md`, and `app/src/test/java/com/atrainingtracker/trainingtracker/build/DetailedDesignParityContractTest.kt`.
  2. *Historical Origin & Commit Trace*: `053531cb` (`ATT-5431` SWE.2 `docs/architecture.md` & Stage 3 SWE.2 rule), `0d437b9c` (`ATT-6727` dynamic SWE.2 symbol parity), `ATT-7902` (`REQ-ARC-008` Golden Master characterisation tests); extended in Sprint `2026-11-17_01_Früh` via `ATT-8159` under Epic `ATT-8138`.
  3. *Root Reason for Existing Formulation*: SWE.2 component architecture (`docs/architecture.md`, `interfaces.md`) and Golden Master characterisation tests (`ATT-7902`) were established prior to unit-level SWE.3 state machine modeling so behavioral baselines could first be locked down without production code changes.
  4. *Preservation of Core Invariants*: Preserves all existing `AspiceSweAuditContractTest` and `ArchitectureConformanceContractTest` checks, keeps `app/src/main/` and `ANT-Android-SDKs` (`0e8cea71`) strictly untouched, and accurately models the real code split (`BANALService` delegating search state to `DeviceManager` without a `SearchingState` enum; `MyBTLEDevice.State` having 4 states; `TrackerService` combining `TrackingMode`, `AutoPauseState`, `StartType`, and volatile lifecycle flags).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/architecture/detailed_design/{tracker_service,banal_service,my_btle_device}.md`,
  • *When* audited for SWE.3 BP1/BP2/BP4 completeness,
  • *Then* each document contains a Mermaid `stateDiagram-v2`, event/guard/transition table, interface & threading contracts, error-handling mechanisms, and test traceability.
  • *Given* a change to state handling in `TrackerService`, `BANALService` / `DeviceManager`, or `MyBTLEDevice`,
  • *When* a Stage 3 plan is authored or reviewed per `.agents/skills/stage3-impl-plan/SKILL.md`,
  • *Then* the plan includes the corresponding living detailed-design update step.
  • *Given* `DetailedDesignParityContractTest.kt` executed under `./gradlew testDebugUnitTest`,
  • *When* comparing documented states, symbols, and test classes against `app/src/main/` and `app/src/test/`,
  • *Then* 100% of documented states/transitions/symbols resolve verbatim in source with zero drift.
- **Invariants**: Zero edits to `app/src/main/` production behavior; `ANT-Android-SDKs` untouched at `0e8cea714a231fb9565170d4ed01eafa868f9798`; all existing characterisation and contract tests remain 100% green.


---

### REQ-PRO-115: Architecture & Interface Documentation Drift Remediation and JVM-Reflection Signature Check (ATT-8160) [Verified]
- **Tests**: `TST-PRO-115`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/architecture.md`, `docs/architecture/interfaces.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/InterfaceSignatureDriftContractTest.kt`
- **Rationale**: Resolves ASPICE 4.0 Audit Finding `Minor (SWE.2)` (`SWE.2 BP1/BP2/BP4`, `ATT-8160`), refining `REQ-PRO-044`, `REQ-PRO-052`, and `REQ-PRO-049`: `docs/architecture/interfaces.md` drifted from live `app/src/main/` signatures (parameter counts, parameter types, return types, nullability), `docs/architecture.md` cited brittle `TrackerService.java:842-857` line numbers, omitted requirement prefix families (`SPT` etc.) from Section 2, and mixed ASPICE 3.1 and 4.0 SWE.2 Base Practice labels.
- **Description**:
  1. *Interface Signature & Nullability Remediation (`REQ-PRO-115.1`, `docs/architecture/interfaces.md`)*: `docs/architecture/interfaces.md` SHALL accurately match live `app/src/main/` declarations across all drifted signatures: `IF-SWE-02` `WorkoutRepository.updateExtremaValue(workoutId, sensorType, extremaType, value, position?)` (+ 6-param overload), `IF-SWE-03` `BANALServiceComm.getAllFilteredSensorData(): List<FilteredSensorData<?>>` and `getBestSensorData(sensorType: SensorType): SensorData`, `IF-SWE-05` `AutoPauseManager.evaluateTick` (7 params), `PowerPhysiologyCalculator.calculateNormalizedPower(List<Double?>, Double = 1.0): Double?`, `PowerHrDynamicsCalculator.calculate(List<Double?>?, List<Double?>?, Long = 0L, Double = 1.0, List<Long>? = null): CardioPowerDynamicsRecord?`, `WorkoutClusterEngine.suggestCluster` (11 params), `ClimbDetector.detectClimbs` (6 params), `IF-SWE-06` `WorkoutRepository.recordLiveSample` (8 params returning `Boolean`), `IF-SWE-08` `HealthConnectManager.syncWorkout` (3 params) and `HealthConnectHrvImporter.importRecentHrv` (4 params).
  2. *Symbol Anchors, Prefix Allocation & ASPICE 4.0 BP Alignment (`REQ-PRO-115.2`, `docs/architecture.md`, `ArchitectureConformanceContractTest.kt`)*: `docs/architecture.md` SHALL replace brittle `:line` citations (`TrackerService.java:842-857`) with stable symbol anchors (`TrackerService#acquireWakeLock` / `releaseWakeLock`), add missing requirement prefixes (`SPT`, `HRV`, `RAD`, `WKO`, `CLM`) to Section 2, and standardize all SWE.2 labels across `docs/architecture.md` and `docs/architecture/interfaces.md` to **ASPICE 4.0** (`BP1` Static & Interfaces, `BP2` Dynamic Behavior, `BP3` Analyze Architecture & Resource/Timing Budgets, `BP4` Consistency & Bidirectional Traceability/Allocation, `BP5` Communicate Agreed Architecture). `ArchitectureConformanceContractTest.kt` SHALL check the WakeLock symbol anchors while preserving `PARTIAL_WAKE_LOCK`, `mScheduler`, `mDbExecutor`, and `REQ-NFR-003`..`014` assertions.
  3. *JVM-Reflection Signature-Drift Contract Verification (`REQ-PRO-115.3`, `InterfaceSignatureDriftContractTest.kt`)*: `InterfaceSignatureDriftContractTest.kt` SHALL parse documented operation signatures in `docs/architecture/interfaces.md` and verify via **JVM reflection** (`Class.forName`, `declaredMethods`, parameter arity, parameter types, return types, and `@Nullable`/`@NotNull` nullability) against compiled `app/src/main/` classes, performing ZERO `.readText()` / `.readLines()` reads on `app/src/main/` in compliance with `REQ-PRO-049` (`SourceTextReadingAuditContractTest`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-115` refining `REQ-PRO-044` (`interfaces.md` & `AspiceSweAuditContractTest.kt`), `REQ-PRO-052` (`docs/architecture.md` §4.9 & `ArchitectureConformanceContractTest.kt`), and `REQ-PRO-049` (`SourceTextReadingAuditContractTest.kt`).
  2. *Historical Origin & Commit Trace*: `ATT-6180`/`ATT-6732` (`REQ-PRO-044` added name-only regex grounding), `0777baa6` (`ATT-6735`, `REQ-PRO-052` hardcoded `TrackerService.java:842-857`), and `ATT-6186` (`REQ-PRO-049` prohibits unallowlisted `src/main` file reads in tests).
  3. *Root Reason for Existing Formulation*: Regex name checks missed parameter arity, type, and nullability evolution; `:842-857` predated later `TrackerService.java` growth (`acquireWakeLock` at L1079-1092, `releaseWakeLock` at L1094-1102); ASPICE 3.1 BP numbering persisted in early headings.
  4. *Preservation of Core Invariants*: Preserves all `AspiceSweAuditContractTest` Section 2/5/6 checks, all `ArchitectureConformanceContractTest` `PARTIAL_WAKE_LOCK`/`mScheduler`/`mDbExecutor`/`REQ-NFR-003..014` checks, `DetailedDesignParityContractTest` anchors, `SourceTextReadingAuditContractTest` counts (`22` guards, `105` baseline), and `ANT-Android-SDKs` (`0e8cea71`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/architecture/interfaces.md` and compiled `app/src/main/` classes,
  • *When* `InterfaceSignatureDriftContractTest` executes under `./gradlew testDebugUnitTest`,
  • *Then* all documented interface signatures match compiled JVM reflection signatures (names, parameter arity/types, return types, nullability) with zero `src/main/` text reads.
  • *Given* `docs/architecture.md`,
  • *When* inspected and validated by `ArchitectureConformanceContractTest` and `AspiceSweAuditContractTest`,
  • *Then* WakeLock uses symbol anchors (`acquireWakeLock`/`releaseWakeLock`), Section 2 lists `SPT` (and `HRV`, `RAD`, `WKO`, `CLM`), and all SWE.2 headings use ASPICE 4.0 `BP1`–`BP5` labels.
- **Invariants**: Zero edits to `app/src/main/` and `ANT-Android-SDKs`; `Localization Parity: N/A - no UI strings`; `SourceTextReadingAuditContractTest` remains 100% green.


---

### REQ-PRO-116: Retrospective Architecture Decision Records (ADR-002..ADR-007) & Reflection Contract (ATT-8161) [Verified]
- **Tests**: `TST-PRO-116`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/architecture/adr_002_foreground_tracking_service.md`, `docs/architecture/adr_003_banal_sensor_bus.md`, `docs/architecture/adr_004_sqlite_managers_vs_room.md`, `docs/architecture/adr_005_hybrid_preferences_datastore.md`, `docs/architecture/adr_006_incremental_compose_navigation.md`, `docs/architecture/adr_007_ble_ant_sensor_abstraction.md`, `docs/architecture.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AdrCompletenessContractTest.kt`
- **Rationale**: Resolves ASPICE 4.0 Audit Finding `Minor (SWE.2)` (`SWE.2 BP3/BP5`, `ATT-8161`), refining `REQ-ARC-005`, `REQ-PRO-043`, and `REQ-PRO-049`: only `ADR-001` exists (`adr_001_java_core_services_migration.md`), leaving the 6 foundational architectural decisions without documented criteria, evaluated alternatives, or consequences to protect Chesterton's Fence invariants.
- **Description**:
  1. *Six Retrospective ADRs (`REQ-PRO-116.1`, `docs/architecture/adr_002..007_*.md`)*: The repository SHALL document six retrospective ADRs matching the `ADR-001` structure (`Status`, `Deciders`, `Date`, `Context & Problem Statement`, `Decision Drivers & Evaluated Alternatives` with `>= 2` alternatives explicitly evaluated as `Rejected` or `Selected`, `Decision Outcome`, `Architectural Consequences & Trade-offs`):
     - `ADR-002`: Foreground Tracking Service (`TrackerService`, `foregroundServiceType="location|health"`, `START_STICKY`, `PARTIAL_WAKE_LOCK`, `mScheduler`/`mDbExecutor`/`mRrFlushExecutor`) vs `WorkManager`/`JobScheduler`.
     - `ADR-003`: Sensor Ingestion Bus (`BANALService`, `BANALServiceComm`, `MySensorManager`, `ProxySensor`, `FilterManager`, `BANALServiceRepository` `StateFlow`) vs static EventBus or cross-process AIDL.
     - `ADR-004`: SQLite Managers vs Room ORM (`WorkoutSamplesDatabaseManager` dynamic per-workout tables, `WorkoutSummariesDatabaseManager`, `LapsDatabaseManager`, `DevicesDatabaseManager`, WAL + repository encapsulation via `WorkoutRepository`, `DeviceDataRepository`, `KnownLocationsRepository`) vs full Room ORM migration.
     - `ADR-005`: Hybrid Preferences (`PreferenceManager.getDefaultSharedPreferences` in legacy/service hotpaths alongside `SettingsDataStore`, `TuningPreferencesDataStore`, `MyPreferenceManager`, `AttFusedPreferences`, `SettingsDataStoreJavaHelper`) vs pure `SharedPreferences` or big-bang DataStore rewrite.
     - `ADR-006`: Incremental Single-Activity Compose Navigation (`MainActivityWithNavigation`, `ATrainingTrackerApp`, `NavHost`, `AppNavigationDrawer`, MVI `StateFlow` ViewModels coexisting with legacy XML/fragments `ConfigViewsActivityClassic`, `ConfigViewsFragment`, `TrackOnMapHelper`) vs pure multi-Fragment XML or big-bang Compose rewrite.
     - `ADR-007`: Unified BLE & ANT+ Hardware Abstraction (`MyDevice` -> `MyRemoteDevice` -> `MyANTDevice` over pinned `ANT-Android-SDKs` `0e8cea71` & `MyBTLEDevice` + `PolarOnlineStreamingBridge`, unified by `DeviceManager` into `MySensor`/`ProxySensor` `SensorType`) vs protocol-specific tracking/UI branches.
  2. *Honest PO Sign-Off & Architecture Index (`REQ-PRO-116.2`, `docs/architecture.md`)*: Per `ATT-8138` evidence integrity, each ADR MUST record `Status: Retrospective (Pending PO Sign-Off)` and `Deciders: Architecture Board, Product Owner (Pending Sign-Off)` unless explicitly signed off by the PO (zero fabricated approval). `docs/architecture.md` SHALL index `ADR-001`..`ADR-007` and cite only real `app/src/main/` classes (zero phantom `TrackPointsDatabaseManager`, `ANTDevice`, or `BTLEDevice`).
  3. *JVM-Reflection & Structure Contract Test (`REQ-PRO-116.3`, `AdrCompletenessContractTest.kt`)*: `AdrCompletenessContractTest.kt` SHALL validate `ADR-002`..`ADR-007` structural sections, `>= 2` evaluated alternatives per ADR, honest PO sign-off status, `docs/architecture.md` index links, and verify cited production classes via **JVM reflection (`Class.forName`)** with ZERO `app/src/main/` `.readText()` file reads (`REQ-PRO-049`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-116` refining `REQ-ARC-005` (`ADR-001` & `JavaCoreMigrationStrategyContractTest.kt`), `REQ-PRO-043` (`docs/architecture.md` & `AspiceSweAuditContractTest.kt`), and `REQ-PRO-049` (`SourceTextReadingAuditContractTest.kt`).
  2. *Historical Origin & Commit Trace*: `ATT-7566` / `ATT-8115` (`REQ-ARC-005`), `ATT-5431` / `ATT-6727` (`REQ-PRO-043`), `ATT-6186` (`REQ-PRO-049`), extended via `ATT-8161`.
  3. *Root Reason for Existing Formulation*: `ADR-001` covered only Java-to-Kotlin migration scope, leaving the 6 underlying platform/persistence/UI/HAL architectural choices undocumented as formal ADRs.
  4. *Preservation of Core Invariants*: Preserves `ADR-001` (`JavaCoreMigrationStrategyContractTest.kt`), all `AspiceSweAuditContractTest` & `ArchitectureConformanceContractTest` assertions, `SourceTextReadingAuditContractTest` (`22` guards, `105` baseline), `app/src/main/`, and `ANT-Android-SDKs` (`0e8cea71`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/architecture/adr_002..007_*.md` and `docs/architecture.md`,
  • *When* `AdrCompletenessContractTest` and `AspiceSweAuditContractTest` execute under `./gradlew testDebugUnitTest`,
  • *Then* all 6 ADRs pass structural, `>= 2`-alternative, honest PO sign-off, index, and JVM-reflection class checks with zero `src/main/` text reads.
  • *Given* `tools/verify_requirement_governance.py`,
  • *When* executed across the repository,
  • *Then* all governance and code-grounding checks exit `0`.
- **Invariants**: Zero edits to `app/src/main/`, `ANT-Android-SDKs`, or `ADR-001`; `Localization Parity: N/A - no UI strings`; zero phantom class names.

### REQ-PRO-117: Autonomous Schicht Retro Write-Allowlist & Protected Governance Boundary (ATT-8584) [Verified]
- **Tests**: `TST-PRO-117`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `tools/verify_requirement_governance.py`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`
- **Rationale**: In continuous 3-Schicht autonomous operation (`Rule 2.2`), per-Schicht Ceremony 2 (`Review & Retro`) closes execute without the human PO present. Leaving `.agents/skills/sprint-planner/SKILL.md` L257 with unrestricted permission to modify rules, skills, and standards risks unapproved weakening of quality gates or governance rules, bypassing `REQ-PRO-105` (`ATT-8166`).
- **Description**:
  1. *Autonomous Schicht-End Close Write-Allowlist (`REQ-PRO-117.1`)*: `.agents/rules/aspice_governance.md` and `.agents/skills/sprint-planner/SKILL.md` SHALL restrict autonomous `chore(ceremony2)` writes strictly to evidence and log paths: `docs/engineering/retros/Sprint_Review_and_Retro_*.md`, `docs/engineering/gates/*`, `docs/engineering/qa_audits/*`, `docs/engineering/reviews/*`, `docs/engineering/test_evidence/*`, `docs/engineering/metrics/process_metrics.jsonl`, and `docs/management/risk_register.md` (Sprint Review Log updates per `REQ-STP-010.2`).
  2. *Protected Governance Paths & Escalation Routing (`REQ-PRO-117.2`)*: During autonomous Schicht-end closes without interactive PO authorization or a dedicated PO-approved ticket, agents MUST NOT modify `.agents/rules/**`, `.agents/skills/**`, `docs/coding_standards.md`, `docs/design_guidelines.md`, `docs/project_governance.md`, `docs/project_protocol.md`, `docs/engineering/rule_history_archive.md`, or `tools/**`. Proposed rule, skill, or standard changes SHALL be recorded as structured proposals in `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md` and the rolling `Wochen Review & Retro` ticket, while preserving `HoechstmassCoreFrameworkContractTest.kt` markers (`sprint-metrics --record --post-to-retro`, `PA 4.2`, `PA 5.2`) and `REQ-STP-010.2`.
  3. *Automated Write-Allowlist Verifier (`REQ-PRO-117.3`)*: `tools/verify_requirement_governance.py` SHALL provide `verify_retro_write_allowlist()` (`--check-retro-allowlist`) rejecting any autonomous `chore(ceremony2)` commit or provided file set that modifies protected or non-allowlisted paths, while cleanly exempting pre-cutoff historical commits (`<= 8aa881df`), dedicated PO-approved ticket commits (`ATT-*`), and commits carrying explicit interactive PO authorization (`Interactive-PO:` trailer).
  4. *Dual-Layer Verification (`REQ-PRO-117.4`)*: `tools/test_verify_requirement_governance.py` SHALL verify allowlist passes and protected-path rejections, and `AspiceSweAuditContractTest.kt` SHALL assert the allowlist and protected-path escalation rules in `.agents/rules/aspice_governance.md` and `.agents/skills/sprint-planner/SKILL.md`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-105` (`ATT-8166`, PO approval provenance) and `REQ-STP-010.2` (`ATT-8167`, Ceremony 2 risk review) without altering `[Verified]` `REQ-PRO-105` or `REQ-STP-010`.
  2. *Historical Origin & Commit Trace*: `REQ-PRO-105` (`ATT-8166`) established Jira changelog PO provenance; `Rule 2.2` (`ATT-8030`) introduced continuous autonomous 3-Schicht rollovers and rolling `Wochen Review & Retro`.
  3. *Root Reason for Existing Formulation*: Interactive Ceremony 2 sessions co-facilitated by the human PO previously allowed direct rule/skill edits in `SKILL.md` L257.
  4. *Preservation of Core Invariants*: Preserves `[Verified]` `REQ-PRO-105`, `REQ-STP-010.2` (`risk_register.md` Sprint Review Log), `ensure-weekly-retro`, `HoechstmassCoreFrameworkContractTest` markers, and dedicated PO-approved ticket authority (`Vom PO Freigegeben` `447`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `.agents/rules/aspice_governance.md` and `.agents/skills/sprint-planner/SKILL.md`,
  • *When* inspected by `AspiceSweAuditContractTest` and `HoechstmassCoreFrameworkContractTest`,
  • *Then* both define the 7-path autonomous Retro write-allowlist, protect rules/skills/standards/tools, route proposals to Retro + `Wochen Review & Retro`, and preserve `sprint-metrics` / `PA 4.2` / `PA 5.2` / `REQ-STP-010.2`.
  • *Given* `tools/verify_requirement_governance.py --check-retro-allowlist`,
  • *When* evaluated against allowlisted `chore(ceremony2)` files vs protected-path violations vs ticket-backed or pre-cutoff (`8aa881df`) commits,
  • *Then* allowlisted, ticket-backed, and pre-cutoff commits exit `0` while unauthorized protected/non-allowlisted edits in `chore(ceremony2)` fail with exit `1`.

---

### REQ-PRO-118: Reliable qa-audit Corrective Action Creation, Synthetic ATT-CA Guard & Heuristic Parity (ATT-8559) [Verified]
- **Tests**: `TST-PRO-118`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/engineering/qa_audits/sprint_2026-11-16_03_nacht.md`
- **Rationale**: `qa_audit()` in `tools/jira_util.py` previously queried CA duplicates via deprecated `GET /rest/api/2/search` (`410 Gone` on Cloud), passed invalid `issuetype_id="10005"` instead of `"10008"` (`Verbesserung`), swallowed exceptions into dead `ATT-CA-*` links with a hardcoded host, and triggered false-positive `FAIL`s on valid `agent2` gate comments, standard commit formats, and `REQ-XXX-*` wildcards, while `tools/verify_requirement_governance.py:781` accepted `ATT-CA-*` tokens in live audits.
- **Description**:
  1. *Cloud-Compatible CA Deduplication & Valid Issue Type (`REQ-PRO-118.1`)*: `qa_audit()` SHALL query existing CA tickets via `paged_jql_search()` / `get_search_endpoint(config)` (`/rest/api/3/search/jql` on Cloud, `/rest/api/2/search` on Data Center), create missing CA tickets using `issuetype_id="10008"` (`Verbesserung`), and construct browse URLs from `config['JIRA_URL'].rstrip('/')` rather than hardcoded hosts.
  2. *Fail-Loud CA Error Handling (`REQ-PRO-118.2`)*: `qa_audit()` MUST NOT swallow Jira CA search/create failures or synthesize placeholder `ATT-CA-*` keys (`ATT-CA-<slug>` / `ATT-CA-{key}`); live CA search or creation errors SHALL raise explicitly so audit corruption fails loudly.
  3. *4-Augen Gate Verdict Recognition (`REQ-PRO-118.3`)*: `qa_audit()` SHALL recognize genuine `agent2` / `qa` `accountId` gate review comments matching either explicit `GATE_VERDICT:` / `GATE-VERDICT` / `VERDICT: PASS|REVISION` markers or standard Gate review headers (`Gate <1..5> ... PASS|REVISION|FREIGABE` or `[Automated comment by AI Agent 2 (Auditor)]` with `PASS|REVISION`).
  4. *Commit Hygiene & Living-Docs Wildcard Parity (`REQ-PRO-118.4`)*: `qa_audit()` Commit Hygiene SHALL accept standard squashed/bounce commit formats (`^KEY:`, `[KEY]`, `type(KEY):`, `(KEY)`, and `Ticket: KEY` trailer), and Living Documentation Parity SHALL ignore family-wildcard patterns ending in `*` (e.g., `REQ-FIL-*`) prior to subset evaluation against `master_req_ids`.
  5. *Verifier Synthetic `ATT-CA-*` Rejection (`REQ-PRO-118.5`)*: `tools/verify_requirement_governance.py` (`_validate_single_qa_audit()` / `--check-qa-audits`) SHALL reject synthetic `ATT-CA-*` tokens on post-cutoff/current sprint QA audits (requiring real `ATT-\d+` or `PROJ-\d+` Jira keys), while cleanly handling legacy pre-cutoff audits (including `sprint_2026-11-17_01_früh.md` or re-audited reports) so `--check-qa-audits` passes deterministically (`0`).
  6. *Strict Offline HTTP Mocking (`Rule 5` / `REQ-PRO-118.6`)*: Automated unit tests in `tools/test_jira_accounts.py` and `tools/test_verify_requirement_governance.py` MUST mock all Jira HTTP calls (`jira_request` / `get_search_endpoint`) and MUST NEVER create live Jira issues during test execution.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines and fixes `REQ-PRO-091.3` / `REQ-PRO-091.5` / `REQ-PRO-091.6` (`ATT-7558`, `ATT-8152`, `ATT-8153`) targeting `tools/jira_util.py` and `tools/verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: `ATT-8153` introduced `issuetype_id="10005"` (`# Verbesserung`) and added `ATT-CA-*` to `_validate_single_qa_audit()` alongside `test_tst_pro_091_11`'s mock `ATT-CA-100` key.
  3. *Root Reason for Existing Formulation*: `ATT-8153` assumed `"10005"` mapped to `Verbesserung` and allowed `ATT-CA-*` in the verifier regex without separating offline test mocks from live sprint audits.
  4. *Preservation of Core Invariants*: Independent auditor enforcement (`qa`/`agent2`), dynamic `>= max(2, ceil(0.10*N))` sampling, `ca_key != audited_key`, deduplicated raw Backlog creation (`add_to_sprint=False`, `rank_top=True`), and `Rule 5` offline test mocking remain preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a non-compliant live `qa_audit()` run, *When* CA deduplication and creation execute, *Then* `qa_audit()` queries via `get_search_endpoint` / `paged_jql_search`, creates `Verbesserung` (`"10008"`) tickets with `config['JIRA_URL']` browse links, and fails loudly without `ATT-CA-*` fallback on API errors.
  • *Given* tickets with authentic `agent2` `Gate N ... PASS` comments, `[ATT-XXXX]` / `fix(ATT-XXXX):` / `(ATT-XXXX)` commits, and `REQ-FIL-*` wildcards, *When* audited by `qa_audit()`, *Then* 4-Augen Role Separation, Commit Hygiene, and Living Documentation Parity evaluate `PASS`.
  • *Given* `verify_requirement_governance.py --check-qa-audits`, *When* evaluating a post-cutoff non-compliant report containing `ATT-CA-*` vs real `ATT-\d+` keys, *Then* `ATT-CA-*` fails with exit `1` and real/grandfathered reports pass with exit `0`.
- **Invariants**: Zero `app/src/main/` changes; `ANT-Android-SDKs` untouched; zero live Jira tickets created by automated unit tests (`Rule 5`).

---

### REQ-PRO-119: Immutable Annotated Baselines, Content Manifest & CM Plan Alignment (ATT-8163) [Verified]
- **Tests**: `TST-PRO-119`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/baseline_manager.py`, `tools/verify_requirement_governance.py`, `docs/management/cm_plan.md`, `docs/releases/README.md`, `.agents/skills/sprint-planner/SKILL.md`, `tools/hoechstmass/.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/release-manager/SKILL.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE 4.0 Audit Finding `M11 / SUP.8` (`SUP.8 BP5/BP6/BP7`, `GP 2.2.3`) identified mutable `git tag -f` lightweight tagging in `sprint-planner`, absence of baseline content manifests (`docs/releases/<baseline>/manifest.md`), stale `ff-only` and incomplete CI/status-accounting documentation in `docs/management/cm_plan.md`, and uncurated stale branches/lightweight tags.
- **Description**:
  1. *Immutable Annotated Baseline Tagging (`REQ-PRO-119.1`)*: `tools/baseline_manager.py` (`tag`), `.agents/skills/sprint-planner/SKILL.md`, `tools/hoechstmass/.agents/skills/sprint-planner/SKILL.md`, and `.agents/skills/release-manager/SKILL.md` SHALL create strictly annotated Git tags (`git tag -a <tag> <commit> -m ...`), eliminate all `git tag -f` force-overwrite commands, verify `refs/tags/<tag>` does not already exist (refusing with non-zero exit if present), and reject tag/branch ref collisions where `refs/heads/<tag>` or `refs/remotes/origin/<tag>` exists.
  2. *Baseline Content Manifest (`REQ-PRO-119.2` [Verified (ATT-9500)])*: `tools/baseline_manager.py` (`manifest`) SHALL deterministically generate `docs/releases/<baseline>/manifest.md` at sprint close (Ceremony 2) and release finish recording: baseline identifier/tag, target commit SHA, master living-doc REQ and TST counts (`docs/requirements.md`, `docs/tests.md`), linked `docs/engineering/test_evidence/` artifact path and status (resolving both case-insensitive `sprint_<name>.md`/`.json` and `sprint_<id>.md`/`.json` via `--sprint-id` or `process_metrics.jsonl`), open risks/deviations (`docs/management/risk_register.md` and `verification_summary.md` when present), and `tools/verify_requirement_governance.py` verdict — refusing with non-zero exit when governance fails or test evidence is missing (`NONE`) unless `--allow-failed-governance` / `--allow-missing-evidence` is explicitly passed (`ATT-9500` / Finding M16).
  3. *Ceremony 2 Manifest Allowlist Parity (`REQ-PRO-119.3`)*: `tools/verify_requirement_governance.py` (`RETRO_ALLOWLIST_PATTERNS`) SHALL allow `docs/releases/[^/]+/manifest\.md` in autonomous `chore(ceremony2)` commits alongside the existing 7 evidence/log paths while keeping all protected rule/skill/standard/tool paths (`REQ-PRO-117.2`) blocked.
  4. *CM Plan Alignment & SUP.8.BP7 Status Accounting (`REQ-PRO-119.4`)*: `docs/management/cm_plan.md` (updated to `v1.1.0` with a Revision History table) SHALL align merge policy to `--no-ff` merge commits for sprint (`sprint/<SPRINT_NAME>` -> `develop`) and release (`release/<VERSION>` -> `master`) integrations (removing the inaccurate `ff-only` claim), include `docs/engineering/gates/`, `docs/engineering/qa_audits/`, `docs/engineering/reviews/`, and `docs/releases/` in the Configuration Items table, document Configuration Status Accounting & Reporting (`SUP.8.BP7`) referencing `docs/releases/<baseline>/manifest.md`, and preserve all `REQ-STP-009` and `REQ-PRO-057` markers (`master`, no `` `main` ``, `SUP.8.BP1..BP7`); `docs/releases/README.md` SHALL document `manifest.md`.
  5. *Safe Branch & Tag Hygiene Policy (`REQ-PRO-119.5`)*: `docs/management/cm_plan.md` and `tools/baseline_manager.py` (`cleanup-audit`) SHALL define a dry-run-by-default branch/tag hygiene policy reporting merged local branches, stale remote branches, and legacy lightweight tags without mutating refs; any destructive branch deletion or remote cleanup SHALL require `--execute` plus explicit PO confirmation (`--confirm-po`), preserve commit history, never touch `ANT-Android-SDKs`, and never fabricate a pre-release `V5.0.0` tag while `V5.0.0` remains `5.0.0-dev` / `SYS.5 OPEN`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-057` (`ATT-6733`, CM plan repo grounding), `REQ-STP-009` (`ATT-6152`, CM plan & submodule pinning), and `REQ-PRO-117` (`ATT-8584`, Ceremony 2 allowlist) across `docs/management/cm_plan.md`, skills, and `tools/`.
  2. *Historical Origin & Commit Trace*: `ATT-6152` introduced `cm_plan.md` with boilerplate `ff-only` wording; `ATT-6733` aligned `master` and `sprint/<SPRINT_NAME>`; `ATT-8584` introduced `RETRO_ALLOWLIST_PATTERNS` before baseline manifests existed.
  3. *Root Reason for Existing Formulation*: `sprint-planner` used `git tag -f` for idempotent re-runs without immutability checks, and `cm_plan.md` predated `gates/`, `qa_audits/`, `reviews/`, and `docs/releases/`.
  4. *Preservation of Core Invariants*: Preserves all `[Verified]` `REQ-STP-009`, `REQ-PRO-057`, `REQ-PRO-072`, `REQ-PRO-100`, `REQ-PRO-112`, and `REQ-PRO-117` invariants and contract test markers (`ReleaseCiAndLintConfigContractTest`, `ReleaseManagerSystemEvidenceContractTest`, `AspiceSweAuditContractTest`, `HoechstmassCoreFrameworkContractTest`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* an existing sprint or release tag, *When* Ceremony 2 or release tagging runs via `tools/baseline_manager.py tag`, *Then* it refuses overwrite with a non-zero exit code instead of forcing.
  • *Given* a new sprint or release baseline, *When* baselined via `tools/baseline_manager.py`, *Then* an annotated Git tag (`tag` object) and `docs/releases/<baseline>/manifest.md` referencing commit SHA, REQ/TST counts, test evidence, open risks/deviations, and governance status exist.
  • *Given* `docs/management/cm_plan.md` and `tools/baseline_manager.py cleanup-audit`, *When* audited by contract tests and unit tests, *Then* `--no-ff` policy, `gates/`/`qa_audits/`/`reviews/`/`releases/` CIs, `SUP.8.BP7` status accounting, Revision History, and dry-run/PO-gated cleanup are verified.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `Localization Parity: N/A - no UI strings`; zero unconfirmed remote/history mutations; zero live Jira API calls in unit tests (`Rule 5`).

---

### REQ-PRO-120: Work-Product Version/Status/Approval Headers, Human-Only Approval Guard & Governance Contradiction Reconciliation (ATT-8164) [Verified]
- **Tests**: `TST-PRO-120`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/coding_standards.md`, `docs/management/cm_plan.md`, `tools/verify_requirement_governance.py`, `tools/jira_util.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `docs/project_protocol.md`, `docs/management/risk_register.md`, `tools/hoechstmass/`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `app/src/test/java/com/atrainingtracker/architecture/JavaCoreMigrationStrategyContractTest.kt`
- **Rationale**: ASPICE 4.0 Audit Finding `GP 2.2` (`GP 2.2.1/2.2.3/2.2.4`, `SUP.8 BP2`) identified missing version, status, approver, and change-history metadata across work products, agent-self-declared `Approved` statuses that never reset on revisions (e.g. `docs/management/cm_plan.md`), 5 governance contradictions (`8 vs 9` core rules, `Rules 1–55 vs 1–84+`, `5 vs 6` stages, `concurrency 2 vs 3`, `Rule 5 vs Rule 83`), and diverged `tools/hoechstmass/` copies.
- **Description**:
  1. *Standardized Work-Product Header (`REQ-PRO-120.1`)*: `docs/coding_standards.md` and `docs/management/cm_plan.md` SHALL define the canonical work-product control header (`Document ID` using `DOC-*` prefix, semver `Version`, `Status` in `{Draft, Reviewed, Approved}` with ADR `Retrospective (Pending PO Sign-Off)` compatibility, `Approver`, and `Change History` table), and that header SHALL be applied across `docs/management/*.md`, `docs/architecture/` (`docs/architecture.md`, `adr_001`..`007`, `integration_strategy.md`, `interfaces.md`, `sensor_units.md`, `detailed_design/*.md`), `docs/system/*.md`, `docs/requirements.md` + 9 domain shards, `docs/tests.md` + 9 domain shards, `.agents/rules/aspice_governance.md`, and root governance docs (`docs/design_guidelines.md`, `docs/project_governance.md`, `docs/project_protocol.md`), resetting agent-self-declared `Approved` statuses to `Reviewed` (`Approver: Pending PO Sign-Off`) without breaking `verify_shard_header_counts` or `verify_architecture_and_system_specs`.
  2. *Human-Only Approval & Version-Bump Verifier (`REQ-PRO-120.2`)*: `tools/verify_requirement_governance.py` (`verify_work_product_headers()`, invoked via `--check-doc-headers` and the default CI `verify_governance()` flow) SHALL validate headers on all governed work products, reject `Status: Approved` when `Approver` is empty, `Pending*`, or an AI agent identifier, and on `git diff` body changes (cleanly exempting pre-cutoff historical commits) MUST require a monotonic semver `Version` bump and reject `Status: Approved` unless the modifying commit carries an explicit human sign-off trailer (`Human-Approved:` or `Interactive-PO:`).
  3. *Governance Contradiction Reconciliation (`REQ-PRO-120.3`)*: Governance documents and `tools/jira_util.py` SHALL consistently state `9 Core Rules` (`.agents/rules/aspice_governance.md`, `docs/project_protocol.md`, `tools/jira_util.py` reminder printing Rules 1–9), `Rules 1–85+` archive span (`docs/project_protocol.md`, `aspice_governance.md`, `docs/engineering/rule_history_archive.md`), `6-Stage` lifecycle (`Stages 1–5` sub-task execution + `Stage 6` Cold Final Review), `max 3` parallel lanes (`2 lanes` active token-budget operational default per `Rule 7.2`), and `Rule 3.4 / Rule 83` in `docs/management/risk_register.md` (correcting the `Rule 5` mislabel).
  4. *`tools/hoechstmass/` Alignment (`REQ-PRO-120.4`)*: `tools/hoechstmass/.agents/rules/aspice_governance.md`, `tools/hoechstmass/.agents/skills/sprint-planner/SKILL.md`, `tools/hoechstmass/.agents/skills/stage6-final-review/SKILL.md`, `tools/hoechstmass/docs/project_protocol.md`, and `tools/hoechstmass/README.md` SHALL be synchronized with the reconciled rule counts (`9 Core Rules`, preserving `Rule 1`..`Rule 8`), 6-stage lifecycle phrasing (preserving `Stage 1`..`Stage 5`), and `max 3` / `2 active` lane concurrency policy while keeping `HoechstmassCoreFrameworkContractTest`, `HoechstmassToolingContractTest`, and `ReleaseCiAndLintConfigContractTest` green.
  5. *Offline & Contract Verification (`REQ-PRO-120.5`)*: `tools/test_verify_requirement_governance.py` SHALL verify header checks, version bumps, and human-only `Approved` enforcement using isolated temporary Git repos/mocked diffs (`Rule 5`: zero live Jira API calls), and Kotlin contract tests (`AspiceSweAuditContractTest.kt`, `ReleaseCiAndLintConfigContractTest.kt`, `JavaCoreMigrationStrategyContractTest.kt`) SHALL verify aligned headers and contract markers without reading `app/src/main/` (`REQ-PRO-049.1`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-035` (`tools/hoechstmass/` rule/stage framing), `REQ-PRO-041` (`concurrency = 3` vs `Rule 7.2` 2-lane token budget), `REQ-PRO-119` (`cm_plan.md` v1.1.0), and `REQ-ARC-005` (`ADR-001` `Approved` status assertion).
  2. *Historical Origin & Commit Trace*: `REQ-PRO-035` (`ATT-3922`, `54f85e4`), `REQ-PRO-041` (`ATT-5914`, `d002a9bd`; `ATT-6743`), `REQ-ARC-005` (`ATT-7566`), `REQ-PRO-119` (`ATT-8163`, `c43cd960`).
  3. *Root Reason for Existing Formulation*: Early templates hardcoded `8 Core Rules` / `5-Stage` / `Rules 1–55` before Rule 9, Stage 6, and Rules 56–85+ were added, and `cm_plan.md` / `ADR-001` contract tests pinned literal strings (`**Version**: 1.1.0`, `Status: Approved`).
  4. *Preservation of Core Invariants*: Preserves `Rule 1`..`Rule 8` and `Stage 1`..`Stage 5` contract markers, `REQ-PRO-117` Ceremony 2 allowlist, `verify_shard_header_counts` 100% parity, and `ADR-002..007` `Retrospective (Pending PO Sign-Off)` compatibility while replacing agent-self-declared `Approved` claims with verifiable human sign-off.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* any governed document under `docs/management/`, `docs/architecture/`, `docs/system/`, `docs/requirements/`, `docs/tests/`, or `.agents/rules/`, *When* inspected by `verify_work_product_headers()`, *Then* it contains `Document ID` (`DOC-*`), semver `Version`, `Status`, `Approver`, and `Change History`, and zero unapproved `Approved` statuses.
  • *Given* a governed document whose body changed in `git diff`, *When* `python3 tools/verify_requirement_governance.py` runs in CI, *Then* it fails unless `Version` bumped monotonically and `Status` reset from `Approved` (or the commit carries `Human-Approved:` / `Interactive-PO:` with a human `Approver`).
  • *Given* `.agents/rules/aspice_governance.md`, `docs/project_protocol.md`, `tools/jira_util.py`, `docs/management/risk_register.md`, `.agents/skills/sprint-planner/SKILL.md`, and `tools/hoechstmass/`, *When* compared, *Then* rule counts (`9 Core Rules`), archive scope (`1–85+`), stage counts (`6 Stages`), concurrency (`max 3`, `2` active default), and `Rule 3.4 / Rule 83` are 100% consistent.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched at `0e8cea71`; `Localization Parity: N/A - no UI strings`; zero live Jira API calls in unit tests (`Rule 5`).

---

### REQ-PRO-121: Problem Resolution Hardening — Bug Trends, Resolution States, Fix Verification, Commit/Conflict Guards & Process-Escape Records (ATT-8165) [Verified]
- **Tests**: `TST-PRO-121`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `.githooks/commit-msg`, `.githooks/pre-commit`, `.github/workflows/android-branch-build.yml`, `docs/project_governance.md`, `.agents/skills/sprint-planner/SKILL.md`
- **Rationale**: ASPICE 4.0 Audit Finding `SUP.9` (`SUP.9 BP3/BP4/BP6`, `ATT-8165`) identified that `docs/engineering/metrics/process_metrics.jsonl` recorded `17` open bugs (`3 Critical`, `0` closed, `0.0%` resolution) in Sprint `443` with no Retro trend/age analysis, bugs lacked `Rejected`/`Duplicate`/`Cannot Reproduce` resolution tracking and pre-`Final Review (Human)` fix verification, hotfixes/fixes (`7e5ff312`, `24ceaf94`, `6a694bb1`) lacked `ATT-` keys, stale conflict markers reached `develop` (`d7bf7698`), and gate/Tier-2 escapes did not generate `process-escape` problem records.
- **Description**:
  1. *Bug Metrics, Open Age & Multi-Sprint Trend Analysis (`REQ-PRO-121.1`)*: `collect_sprint_metrics_for_id()` in `tools/jira_util.py` SHALL fetch `created`, `resolution`, and `resolutiondate` alongside `labels` and `description`. `parse_sprint_gate_metrics()` in `tools/sprint_metrics.py` SHALL classify Bug (`10006`) lifecycle states (`open_bugs`, `closed_bugs` for terminal/resolved bugs, `fixed_awaiting_human` for `Final Review (Human)`/`Final Review`), compute open-bug age statistics (`open_bug_age_days`: `avg`, `max`, `gt_7d` per severity), and emit cross-sprint trend deltas (`bug_trend_history`) from `process_metrics.jsonl` without breaking `REQ-PRO-063.4` schema fields; `format_metrics_markdown()` (`sprint-metrics --post-to-retro`) SHALL render per-severity open/closed/age counts and a multi-sprint Bug Trend table/ASCII chart.
  2. *Bug Resolution States & Fix-Verification Gate (`REQ-PRO-121.2`)*: `tools/jira_util.py` SHALL provide `resolve-bug <KEY> <rejected|duplicate|cannot-reproduce|fixed> [--duplicate-of=KEY] [--reason=...]` supporting `Rejected`, `Duplicate`, `Cannot Reproduce`, and `Fixed` resolutions—setting Jira's `resolution` field when the resolution exists in `/rest/api/3/resolution` (gracefully handling Jira Cloud's current single `id=10000` `Fertig` resolution) while persistently recording `resolution-<state>` labels and structured audit comments, strictly preserving `REQ-PRO-016` (`Erledigt` human-only gate). Advancing a `Bug` (`10006`) to `Final Review (Human)` without a non-fix resolution (`rejected`/`duplicate`/`cannot-reproduce`) MUST require fix-verification evidence (reproduction and regression test verified).
  3. *Commit Hygiene, Conflict-Marker CI Gate & Git Hooks (`REQ-PRO-121.3`)*: `tools/verify_requirement_governance.py` (`verify_conflict_markers()` and `verify_commit_hygiene()`, invoked via CLI flags and the default `verify_governance()` CI path in `.github/workflows/android-branch-build.yml`) SHALL fail with exit code `1` if any tracked file contains Git conflict markers (`^<{7}(?: .*)?$`, `^={7}$`, `^>{7}(?: .*)?$`) or if any post-cutoff non-merge commit on `develop`/`sprint/*` lacks an `ATT-\d+` issue key (cleanly exempting pre-cutoff historical commits `7e5ff312`, `d7bf7698`, `24ceaf94`, `6a694bb1`). Repository hooks `.githooks/commit-msg` and `.githooks/pre-commit` SHALL enforce `ATT-\d+` commit keys and zero conflict markers locally.
  4. *Deduplicated `process-escape` Problem Record Creation (`REQ-PRO-121.4`)*: `tools/jira_util.py` SHALL provide `create_process_escape_bug()` (exposed via `file-process-escape` CLI and optional `gate-verdict REVISION --file-escape-bug`) using Cloud v3 `paged_jql_search` deduplication to create a `Bug` (`10006`) labeled `process-escape` with mandatory `--severity` (`REQ-PRO-063.1`) for gate `REVISION` or Tier-2 CI escapes without duplicates.
  5. *Offline & Isolated Verification (`REQ-PRO-121.5`)*: Unit tests (`tools/test_sprint_metrics.py`, `tools/test_verify_requirement_governance.py`, `tools/test_jira_accounts.py`) SHALL validate all behavior offline via `tempfile` Git repos and mocked Jira HTTP APIs (`Rule 5`: zero live Jira mutations).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-121` (`REQ-PRO-121.1`–`REQ-PRO-121.5`), extending `REQ-PRO-063` (*Problem Severity Classification & Defect Trend Metrics*) and `REQ-PRO-092` (*Process Metrics Credibility & Bug Severity Rubric*) across `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `.githooks/`, and `.github/workflows/android-branch-build.yml`.
  2. *Historical Origin & Commit Trace*: `REQ-PRO-063` (`ATT-6156`, Sprint `2026-46.3`) and `REQ-PRO-092` (`ATT-7559`), prompted by ASPICE 4.0 Audit Finding `SUP.9` (`ATT-8165`).
  3. *Root Reason for Existing Formulation*: `REQ-PRO-063`/`REQ-PRO-092` tracked per-sprint bug severity counts but omitted bug age, multi-sprint trends, non-fix resolution states, fix-verification gating, commit/conflict CI enforcement, and `process-escape` bug logging.
  4. *Preservation of Core Invariants*: Preserves `REQ-PRO-063.4` JSONL backward compatibility on existing `process_metrics.jsonl` records, `REQ-PRO-016` Human Decision Gate (`Erledigt` human-only), `REQ-PRO-120` header versioning, and pre-cutoff historical commits (`7e5ff312`, `d7bf7698`, `24ceaf94`, `6a694bb1`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `sprint-metrics --record --post-to-retro` runs during Ceremony 2 across multi-sprint `process_metrics.jsonl` history, *When* rendered via `format_metrics_markdown()`, *Then* the Retro output includes bug counts per severity, open-bug age (`avg`/`max`/`>7d`), and a multi-sprint trend comparison vs previous sprints.
  • *Given* a commit on `develop` post-cutoff lacking an `ATT-\d+` key or a tracked file containing `<<<<<<<`/`=======`/`>>>>>>>` conflict markers, *When* `python3 tools/verify_requirement_governance.py` (or `.githooks/`) runs, *Then* it exits `1` while pre-cutoff historical commits (`7e5ff312`, `d7bf7698`, `24ceaf94`, `6a694bb1`) pass cleanly.
  • *Given* `resolve-bug` or `file-process-escape` / `gate-verdict REVISION --file-escape-bug` executes under mocked Jira Cloud v3 HTTP responses, *When* a Bug lacks a fix-verification check or matches an existing open `process-escape` ticket, *Then* premature `Final Review (Human)` transition is blocked, non-fix resolutions record `resolution-*` metadata cleanly, and `paged_jql_search` prevents duplicate `process-escape` Bugs.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `Localization Parity: N/A - no UI strings`; `REQ-PRO-016` Human Gate preserved; zero live Jira API calls in unit tests (`Rule 5`).

---

### REQ-PRO-122: Quantitative Sprint Metrics Statistical Correctness & Capability Level Claim Suspension (ATT-8168) [Verified]
- **Tests**: `TST-PRO-122`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/sprint_metrics.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `docs/project_protocol.md`, `tools/hoechstmass/docs/project_protocol.md`, `tools/hoechstmass/README.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/HoechstmassCoreFrameworkContractTest.kt`
- **Rationale**: ASPICE 4.0 Audit Finding `Observation (PA 4.x)` (`ATT-8168`) identified unbounded `UCL > 100%` SPC calculations (`115.86%`/`117.93%` on `n=19`), unpartitioned mixed-era history, `human_acceptance_rate_percent` conflated with `completion_rate_percent`, synthetic `p = 0.02` escape probability substitution (`2.37e-08`), Gate 1–5 plausibility warnings masked by Gate 6 bounces, and premature CL3/CL4/CL5 operational claims before CL2 attainment.
- **Description**:
  1. *Bounded SPC Limits & `process_version` Baseline Resets (`REQ-PRO-122.1`)*: `calculate_spc_limits()` in `tools/sprint_metrics.py` SHALL compute binomial p-chart control limits (or sample-bounded `[0.0, 100.0]` limits when denominators are absent) for percentage metrics (`overall_ftpr`, `human_acceptance`) strictly clamped to `[0.0, 100.0]`, and MUST partition `process_metrics.jsonl` history by `process_version` so baseline changes reset control bands without mixing incompatible eras.
  2. *Truthful Human Acceptance vs. Completion Separation (`REQ-PRO-122.2`)*: `parse_sprint_gate_metrics()` SHALL decouple `human_acceptance_rate_percent` from `completion_rate_percent`, counting only terminal human-accepted statuses (`Erledigt`, `Done`, `Closed`) and never counting `Final Review (Human)` or `Final Review (Agent)` as human-accepted.
  3. *Removal of Fabricated `p = 0.02` Escape Floor (`REQ-PRO-122.3`)*: `parse_sprint_gate_metrics()` MUST NOT substitute nominal `p = 0.02` when gate escape rate is zero, reporting strictly empirical escape metrics without fabricated `10^-8`–`10^-11` products.
  4. *Unmasked Gate 1–5 FTPR Plausibility Warning (`REQ-PRO-122.4`)*: `parse_sprint_gate_metrics()` SHALL evaluate `total_revisions_all` strictly over Gates 1–5 (excluding `rev6` and `bounces6`) so 100.0% Gate 1–5 FTPR across $\ge 20$ evaluated subtasks emits `PA 4.1 Plausibility Warning` even when Gate 6 records bounces or revisions.
  5. *Höchstmaß Mirror Parity (`REQ-PRO-122.5`)*: `tools/hoechstmass/tools/sprint_metrics.py` SHALL implement full statistical and plausibility parity with `tools/sprint_metrics.py`.
  6. *Suspension of Unsupported CL3/CL4/CL5 Claims (`REQ-PRO-122.6`)*: `docs/project_protocol.md`, `tools/hoechstmass/docs/project_protocol.md`, `tools/hoechstmass/README.md`, and `sprint_metrics.py` docstrings SHALL mark Capability Level 3, 4, and 5 entries as `[Target / Not Yet Claimed]` pending verified CL2 attainment while preserving exact `"Level 1: Performed"`..`"Level 5: Innovating"` and `"PA 1.1"`..`"PA 5.2"` strings required by `HoechstmassCoreFrameworkContractTest.kt`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-038` (`ATT-5765`) and `REQ-PRO-092` (`ATT-7559`) across `tools/sprint_metrics.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `docs/project_protocol.md`, `tools/hoechstmass/docs/project_protocol.md`, and `tools/hoechstmass/README.md`.
  2. *Historical Origin & Commit Trace*: `REQ-PRO-038` established rapid normal $\mu \pm 2\sigma$ SPC and PA 1.1–5.2 matrices; `REQ-PRO-092` added plausibility warnings and Swiss Cheese escape tracking (`2de2a41c` added `REQ-PRO-120` headers).
  3. *Root Reason for Existing Formulation*: Early SPC used unclamped normal approximation, `0.02` avoided zero-product collapse, and PA 3.x–5.x rows used operational wording to describe roadmap capabilities.
  4. *Preservation of Core Invariants*: Preserves `process_metrics.jsonl` schema compatibility (`verify_sprint_metrics()`), `TST-PRO-107.3` rubber-stamping alert, `HoechstmassCoreFrameworkContractTest` / `AspiceSweAuditContractTest` matrix keys, and `REQ-PRO-120` header/version governance.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `process_metrics.jsonl` history spanning multiple `process_version` eras and high FTPR variance, *When* `calculate_spc_limits()` runs, *Then* percentage `lcl`/`ucl` remain within `[0.0, 100.0]` and limits compute only within the active `process_version` baseline.
  • *Given* sprint tickets in `Final Review (Human)` and `Final Review (Agent)` alongside `Erledigt` tickets, *When* `parse_sprint_gate_metrics()` runs, *Then* `human_acceptance_rate_percent` reflects only terminal human-accepted tickets while `completion_rate_percent` remains independent.
  • *Given* zero Gate 1–5 revisions across $\ge 20$ subtasks with Gate 6 bounces and `p_g == 0`, *When* `parse_sprint_gate_metrics()` runs, *Then* no `0.02` floor is injected and `plausibility_warnings` is non-empty.
  • *Given* `docs/project_protocol.md`, `tools/hoechstmass/docs/project_protocol.md`, and `tools/hoechstmass/README.md`, *When* `HoechstmassCoreFrameworkContractTest` runs, *Then* CL3–CL5 claims are explicitly `[Target / Not Yet Claimed]` and all contract tests pass.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `Localization Parity: N/A - no UI strings`; backward-compatible JSONL schema; zero live Jira API calls in unit tests (`Rule 5`).

---

### REQ-PRO-123: CI Custom Safety Guard Gating, Baseline Ratcheting & Legacy Java PMD Enforcement (ATT-8169, ATT-9503) [Verified]
- **Tests**: `TST-PRO-123`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `app/build.gradle`, `config/pmd/ruleset.xml`, `app/pmd-baseline.xml`, `app/detekt-baseline.xml`, `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, `tools/lint_safe_enum.py`, `tools/check_static_analysis_baselines.py`, `tools/sprint_metrics.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `docs/management/qa_plan.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE 4.0 Audit Finding `Minor (SWE.4)` (`ATT-8169`) and Major Finding `M17` (`ATT-9503`) identified orphaned Python safety linters, unratcheted baselines, stagnant Detekt debt (`9,509`), and unconfigured PMD static analysis for retained Java files referenced in `ADR-001`.
- **Description**:
  1. *CI Custom Safety Guard Gating (`REQ-PRO-123.1`)*: `.github/workflows/android-branch-build.yml` (with `.github/workflows/android-release.yml` parity) SHALL invoke `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, and `tools/lint_safe_enum.py` prior to `:app:assembleDebug` / `:app:assembleRelease` and MUST fail the build on any non-zero exit code (any new violation).
  2. *Base-Ref Baseline Ratcheting, Detekt Burn-Down & Sprint Metrics Reporting (`REQ-PRO-123.2`)*: A deterministic baseline ratchet helper (`tools/check_static_analysis_baselines.py`) invoked in CI (`--require-pmd`) SHALL parse `<ID>` entries in `app/detekt-baseline.xml` (burned down `-356` from `9,509` to `9,153`), `<issue>` entries in `app/lint-baseline.xml` (`216`), and `<ID>` entries in `app/pmd-baseline.xml` (`62`), MUST fail the build if any count increases above its base-ref count or ratcheted ceiling (`9153` / `216` / `62`), and `tools/sprint_metrics.py` + `tools/hoechstmass/tools/sprint_metrics.py` SHALL report current baseline counts and base-ref/sprint deltas.
  3. *CI, PMD & Lint Contract Preservation (`REQ-PRO-123.3`)*: Existing assertions in `ReleaseCiAndLintConfigContractTest.kt` (`./gradlew :app:lintDebug`, `./gradlew :app:detekt`, `./gradlew :app:pmdMain`, `verify_requirement_governance.py` before `:app:assembleDebug`, baseline bounds) SHALL remain intact alongside contract assertions for PMD CI/build configuration, safety-guard steps, and offline Python unit tests.
  4. *Legacy Java PMD Enforcement & Burn-Down Plan (`REQ-PRO-123.4`)*: `app/build.gradle` SHALL apply Gradle's `pmd` plugin and register `:app:pmdMain` scanning `app/src/main/java/**/*.java` against `config/pmd/ruleset.xml` and `app/pmd-baseline.xml` (failing non-zero on any new unbaselined violation), wired into both CI workflows with report artifact upload, while `docs/management/qa_plan.md` §8 maintains the PMD/SpotBugs/Error Prone evaluation (`ADR-001`) and incremental Detekt/Lint/PMD burn-down schedule.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `.github/workflows/android-branch-build.yml` and `android-release.yml`, *When* `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, and `tools/lint_safe_enum.py` execute, *Then* clean `HEAD` exits `0` and any violation fails CI prior to assembly.
  • *Given* `app/detekt-baseline.xml` (`9,153`), `app/lint-baseline.xml` (`216`), and `app/pmd-baseline.xml` (`62`), *When* a change increases baseline entry counts vs base ref or ceiling, *Then* the ratchet fails CI while equal or reduced counts pass and `sprint_metrics.py` + mirror report exact counts and deltas.
  • *Given* `ReleaseCiAndLintConfigContractTest.kt` and `verify_requirement_governance.py`, *When* executed, *Then* preserved pins plus new CI safety-linter/ratchet assertions pass and governance exits `0`.
  • *Given* the Java tooling evaluation referencing `ADR-001`, *When* reviewed, *Then* PMD, SpotBugs, and Error Prone trade-offs on AGP 9.4 / JDK 21 and the Detekt/Lint burn-down schedule are documented.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `Localization Parity: N/A - no UI strings`; existing `ReleaseCiAndLintConfigContractTest` pins preserved.

---

### REQ-PRO-124: Secret Hygiene, Local Credential File Permissions & CI Secret-Pattern Scanning (ATT-8170) [Verified]
- **Tests**: `TST-PRO-124`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/check_secrets_hygiene.py`, `.gitignore`, `docs/ci-secrets.md`, `docs/engineering/walkthroughs/ATT-4004_walkthrough.md`, `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`
- **Rationale**: ASPICE 4.0 Audit Finding `Minor (SUP.8)` (`SUP.8 BP2/BP3`, `ATT-8170`) identified overly permissive local Unix file modes (`0644`/`0664` instead of `0600`) on credential/signing files, missing `.jira_audit.log` entry in `.gitignore`, absence of an automated CI secret-pattern scan on tracked files, and concrete `BuildConfig.java` credentials leaked in `docs/engineering/walkthroughs/ATT-4004_walkthrough.md:L78-L81`.
- **Description**:
  1. *Local Credential File Permission Hygiene (`REQ-PRO-124.1`)*: Local untracked credential and signing files (`.env.claude`, `.env.gemini`, `secrets.properties`, `release.properties`, `.env.jira*`) MUST be restricted to owner-only `0600` mode on developer workstations, verified deterministically via `tools/check_secrets_hygiene.py --check-local-perms` (with `--fix-local-perms` remediation helper) and documented in `docs/ci-secrets.md` (preserving `REQ-PRO-120` header governance where applicable).
  2. *Git Ignore & Tracked Leak Redaction (`REQ-PRO-124.2`)*: `.gitignore` SHALL exclude `.jira_audit.log`. Exposed `BuildConfig.java` credentials in `docs/engineering/walkthroughs/ATT-4004_walkthrough.md` (`L78-L81`) SHALL be redacted to non-sensitive placeholders with an explicit PO key-rotation notice for the exposed Google Maps, Strava, and Dropbox keys.
  3. *Deterministic Offline CI Secret-Pattern Scanning (`REQ-PRO-124.3`)*: `tools/check_secrets_hygiene.py` SHALL execute an offline stdlib Python secret-pattern scan across tracked files (`git ls-files`), wired into `.github/workflows/android-branch-build.yml` and `.github/workflows/android-release.yml` prior to assembly, failing non-zero on real API keys/tokens/private keys while explicitly allowlisting documented build placeholders (`secrets.defaults.properties`, `app/build.gradle`, `docs/engineering/plans/ATT-4004_plan.md`) and explicit unit test fixtures (`StravaHelperTest.kt`, `tools/test_jira_accounts.py`).
  4. *Offline Unit & CI Contract Verification (`REQ-PRO-124.4`)*: Offline Python unit tests (`tools/test_check_secrets_hygiene.py`, `Rule 5`) and `ReleaseCiAndLintConfigContractTest` (`REQ-PRO-049.1`: zero `app/src/main/` reads) SHALL verify secret-pattern detection, allowlist precision, `0600` permission checking/remediation, and CI workflow wiring alongside preserved `REQ-SEC-042`, `REQ-STP-008`, and `REQ-PRO-123` assertions.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-124` (`REQ-PRO-124.1`–`REQ-PRO-124.4`), extending `REQ-SEC-042` (`secrets.defaults.properties` placeholders), `REQ-STP-008` (`release.properties` signing hygiene), and `REQ-PRO-123` (CI Python safety guards).
  2. *Historical Origin & Commit Trace*: `REQ-SEC-042` (`ATT-4004`), `REQ-STP-008` (`ATT-6148`), and `REQ-PRO-123` (`ATT-8169`).
  3. *Root Reason for Existing Formulation*: Existing controls secured `BuildConfig` defaults and signing password resolution, but did not enforce `0600` local file permissions, ignore `.jira_audit.log`, or scan tracked repo files in CI (allowing `ATT-4004_walkthrough.md:L78-L81` to persist unnoticed).
  4. *Preservation of Core Invariants*: Preserves `secrets.defaults.properties` (`REQ-SEC-042`), `BuildConfigSecretsContractTest`, `ReleaseCiAndLintConfigContractTest` pins, and `REQ-PRO-049.1`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* local credential files (`.env.claude`, `.env.gemini`, `secrets.properties`, `release.properties`, `.env.jira*`) with group/world permissions (`0644`/`0664`), *When* `tools/check_secrets_hygiene.py --check-local-perms` runs, *Then* it exits non-zero reporting each file, and after `--fix-local-perms` all files have `0600` and `--check-local-perms` exits `0`.
  • *Given* tracked files including `secrets.defaults.properties`, `app/build.gradle`, `StravaHelperTest.kt`, `tools/test_jira_accounts.py`, and redacted `ATT-4004_walkthrough.md`, *When* `tools/check_secrets_hygiene.py` executes in CI, *Then* clean tracked files exit `0` while any unallowlisted API key/token/private key fails CI with exit code `1`.
  • *Given* `.gitignore`, `docs/ci-secrets.md`, CI workflows, and `ReleaseCiAndLintConfigContractTest`, *When* `ReleaseCiAndLintConfigContractTest` and `verify_requirement_governance.py` execute, *Then* `.jira_audit.log` is ignored, CI invokes `check_secrets_hygiene.py` before assembly, and all contract/governance checks exit `0`.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `secrets.defaults.properties` untouched (`REQ-SEC-042`); `Localization Parity: N/A - no UI strings`; `Rule 5` zero live API calls in tests; `REQ-PRO-049.1` zero `app/src/main/` reads in tests.

---

### REQ-PRO-125: Single-Atomic-Commit Sprint Integration Post-Stage-6 & Subtask Reuse on Bounce (ATT-8207) [Verified]
- **Tests**: `TST-PRO-125`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `.agents/rules/aspice_governance.md`, `.agents/skills/stage5-verification/SKILL.md`, `.agents/skills/stage6-final-review/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `docs/management/cm_plan.md`, `tools/jira_util.py`, `tools/parallel_sprint_lock.py`, `tools/locked_build_merge.py`, `tools/sprint_metrics.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/parallel_sprint_lock.py`, `tools/hoechstmass/tools/sprint_metrics.py`, `tools/hoechstmass/.agents/`
- **Rationale**: Squashing `feature/<KEY>` onto `sprint/<SPRINT_NAME>` and deleting `feature/<KEY>` at Gate 5 `PASS` *before* Stage 6 Cold Review (`Rule 3.3`) pollutes `sprint/<SPRINT_NAME>` with multiple unverified commits whenever Stage 6 bounces (`ATT-7991`, `ATT-7902`), interleaves behind sibling lane commits, breaks `tools/sprint_bisect.py`, and leaves `[Implementation]`/`[Test]` subtasks `Erledigt` so healing creates duplicate subtask pairs (`ATT-8207`, ASPICE `SUP.8 BP4/BP5`, `SUP.1 BP3`).
- **Description**:
  1. *Deferred Post-Stage-6 Atomic Sprint Integration (`REQ-PRO-125.1`)*: Gate 5 `PASS` SHALL keep `feature/<KEY>` intact without executing `--merge-ticket` or `git merge --squash` onto `sprint/<SPRINT_NAME>`, and SHALL transition the parent ticket to `Final Review (Agent)`. `tools/parallel_sprint_lock.py --merge-ticket` (and `tools/locked_build_merge.py`) SHALL squash-merge `feature/<KEY>` onto `sprint/<SPRINT_NAME>` as strictly one atomic commit (preserving `REQ-PRO-108.3` trailers and `--sync-indexes` recalculation) and delete `feature/<KEY>` ONLY after Stage 6 `final-review-verdict PASS`, guaranteeing zero unapproved intermediate commits on `sprint/<SPRINT_NAME>` across `BOUNCE` loops and `Schicht` rollovers (`Rule 2.2`, `Rule 8.2`).
  2. *Zero-Build / Zero-Lock Stage 6 Branch-Diff Audit (`REQ-PRO-125.2`, Rule 3.3)*: During Stage 6 (`Final Review (Agent)`), the Cold Reviewer (`stage6-final-review/SKILL.md`) SHALL audit the candidate ticket strictly read-only via `git diff sprint/<SPRINT_NAME>...feature/<KEY>` (and full surrounding source files in the ticket worktree) with **zero `./gradlew` invocations and zero `/tmp/att_build_merge.lock` acquisitions** during the review itself. Post-`PASS` `--merge-ticket` under POSIX `flock` SHALL cleanly rebase `feature/<KEY>` onto current `sprint/<SPRINT_NAME>` (auto-recovering conflicts strictly on `docs/requirements.md` / `docs/tests.md`, failing fast on dirty unrelated worktrees) and recalculate shared master indexes via `--sync-indexes` if `sprint/<SPRINT_NAME>` advanced while waiting in Stage 6.
  3. *Subtask Reuse & Locked-`Erledigt` Bounce Fallback (`REQ-PRO-125.3`)*: When `tools/jira_util.py final-review-verdict <PARENT_KEY> BOUNCE ...` returns a parent ticket to `Implementation` (or `Analysis` / `Zu erledigen` with `bounce_count <= 3`), it SHALL reopen existing `Erledigt`/`Done` stage subtasks matching the target and downstream stages (e.g. `[Implementation]` and `[Test]` for `implementation`) when Jira exposes outgoing reopen transitions, and skip gracefully when `Erledigt` has `transitions: []`. `submit-stage` SHALL reuse active or reopenable subtasks without duplication, or create a clearly labeled `[<Prefix> - Bounce N]` subtask when `Erledigt` exposes `transitions: []` (with `STAGE_SPECS`, `resolve_desired_parent_stage_for_subtask`, `gate_verdict`, `create_subtask`, and `sprint_metrics.identify_gate_number` matching bounce suffixes and `REQ-PRO-107.1` inspecting the active/latest preceding subtask).
  4. *`tools/hoechstmass/` Mirror Parity & Governance Alignment (`REQ-PRO-125.4`)*: `tools/hoechstmass/tools/{jira_util.py,parallel_sprint_lock.py,sprint_metrics.py}` and `tools/hoechstmass/.agents/{rules,skills}/` SHALL mirror post-Stage-6 atomic integration and `BOUNCE` subtask reuse/fallback without hardcoding `ATT` or proprietary IDs (`HoechstmassToolingContractTest`), and `.agents/rules/aspice_governance.md`, `.agents/skills/{stage5-verification,stage6-final-review,sprint-planner}/SKILL.md`, and `docs/management/cm_plan.md` SHALL reflect the unified workflow.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-125` (`REQ-PRO-125.1`–`REQ-PRO-125.4`), refining integration timing in `REQ-PRO-058` (`REQ-PRO-058.1`–`.3`) and `REQ-PRO-041` (`.2`, `.4`) while preserving `REQ-PRO-109` (`.2`, `.5`).
  2. *Historical Origin & Commit Trace*: `REQ-PRO-058` (`ATT-7101`), `REQ-PRO-041` (`ATT-7025` `49936dce`), `ATT-8030` (Zero-Build/Zero-Lock Stage 6), `REQ-PRO-109` (`ATT-8154`), and `ATT-8163` (`cm_plan.md`).
  3. *Root Reason for Existing Formulation*: Stage 6 was appended after an existing Gate 5 squash-merge pipeline, leaving `sprint/<SPRINT_NAME>` exposed to post-merge bounce commits and duplicate subtasks.
  4. *Preservation of Core Invariants*: Preserves `Rule 3.1` (human-only `Erledigt`), `Rule 3.3` (zero `./gradlew` and zero `flock` during Stage 6 audit), `Rule 8.2` (one atomic squashed commit with `REQ-PRO-108.3` trailers), `Rule 9.1`–`9.5` (disjoint worktrees and `--sync-indexes`), `REQ-PRO-107.1` authorship separation, and `HoechstmassToolingContractTest` / `AspiceSweAuditContractTest` contracts.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a ticket passing Gate 5 (`gate-verdict <TEST_SUBTASK> PASS`), *When* it enters `Final Review (Agent)`, *Then* `feature/<KEY>` remains intact, `sprint/<SPRINT_NAME>` has zero commits for `<KEY>`, and Stage 6 audits `git diff sprint/<SPRINT_NAME>...feature/<KEY>` strictly read-only without `./gradlew` or `flock`.
  • *Given* a ticket in `Final Review (Agent)` that triggers `final-review-verdict <KEY> BOUNCE` (1–3 times), *When* healing re-runs Stage 4/5 and Stage 6 subsequently passes (`PASS`) and runs `--merge-ticket`, *Then* existing `[Implementation]`/`[Test]` subtasks were reused without duplication and `git log sprint/<SPRINT_NAME>` contains strictly one squashed atomic commit for `<KEY>`.
  • *Given* `sprint/<SPRINT_NAME>` advanced with sibling ticket index updates while `feature/<KEY>` waited in Stage 6, *When* post-`PASS` `--merge-ticket` runs under `flock`, *Then* `feature/<KEY>` rebases cleanly, `--sync-indexes` reconciles `docs/requirements.md` and `docs/tests.md`, and `feature/<KEY>` is deleted.
  • *Given* `tools/hoechstmass/` mirrors and governance docs/skills, *When* offline Python tests and governance/contract checks execute, *Then* mirror parity, project-agnostic decoupling, and governance checks pass `0`.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `tools/sprint_bisect.py` algorithm unchanged; `Localization Parity: N/A - no UI strings`; `Rule 5` zero live API calls in tests; `REQ-PRO-049.1` zero `app/src/main/` reads in tests.

---

### REQ-PRO-126: Source-Text Reading Elimination in SensorTypeUnitsContractTest & Governance Javadoc Enforcement (ATT-8631) [Verified]
- **Tests**: `TST-PRO-126`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/banalservice/sensor/SensorTypeUnitsContractTest.kt`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`
- **Rationale**: `SourceTextReadingAuditContractTest.testSourceReadingAudit_noUnallowlistedSourceReaders` (`REQ-PRO-049.1`) failed on `SensorTypeUnitsContractTest.kt` (`:50, 138, 140` reading `SensorType.java` for per-constant Javadoc checks per `REQ-TRK-083.2`/`REQ-TRK-083.3`), while `AdvancedTuningZoneDisplayTest.kt` (`:310`) had already been deleted upstream in `ATT-8498` (`d7dec447`). Migrating static `SensorType.java` Javadoc enforcement into `tools/verify_requirement_governance.py` (`verify_sensor_type_javadocs()`) eliminates the sole remaining unallowlisted `app/src/main/` test reader without expanding `LEGITIMATE_GOVERNANCE_GUARDS` (`22`) or `app/source-reading-baseline.txt` (`105`) (`ATT-8631`, Epic `ATT-8138`).
- **Description**:
  1. *Zero `app/src/main/` Source Reads in `SensorTypeUnitsContractTest.kt` (`REQ-PRO-126.1`)*: `SensorTypeUnitsContractTest.kt` SHALL NOT reference `app/src/main/` paths or invoke source-reading APIs (`.readText()`, `readLines()`, `readString()`, `useLines()`, `bufferedReader()`), while preserving JVM reflection verification of all `SensorType.values()` (`getInternalUnit()`, `SensorCategory`, `SensorSubCategory`, `SensorValueType`) and bidirectional parity with `docs/architecture/sensor_units.md` and `docs/architecture.md` (`REQ-TRK-083.1`, `REQ-TRK-083.3`).
  2. *Static `SensorType.java` Javadoc Enforcement in Governance Tooling (`REQ-PRO-126.2`)*: `tools/verify_requirement_governance.py` SHALL implement `verify_sensor_type_javadocs()` (executed by `verify_governance()`) to parse `app/src/main/java/com/atrainingtracker/banalservice/sensor/SensorType.java` and fail non-zero if any enum constant lacks a preceding `/** ... */` Javadoc block documenting `"Internal unit:"` and its declared `internalUnit` literal (cross-checked against `docs/architecture/sensor_units.md`), migrating static source Javadoc verification out of JUnit (`REQ-TRK-083.3`, `TST-TRK-083.1`).
  3. *Preservation of `REQ-PRO-049` Guard & Baseline Ratchets (`REQ-PRO-126.3`)*: `SourceTextReadingAuditContractTest.LEGITIMATE_GOVERNANCE_GUARDS` MUST remain strictly capped at `22` (`REQ-PRO-049.2`) and `app/source-reading-baseline.txt` at `105` with `0` stale entries (`REQ-PRO-049.3`), passing `4/4` tests in `SourceTextReadingAuditContractTest`.
  4. *Offline Governance Unit Testing (`REQ-PRO-126.4`)*: `tools/test_verify_requirement_governance.py` SHALL verify `verify_sensor_type_javadocs()` offline using isolated `tempfile` fixtures covering pass cases, missing Javadoc blocks, missing `"Internal unit:"` or mismatched `internalUnit` tokens, and live repository verification (`Rule 5`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-126` (`REQ-PRO-126.1`–`REQ-PRO-126.4`), refining `REQ-PRO-049` (`ATT-6186`, `ATT-6731`, `ATT-7525`) and migrating static `SensorType.java` Javadoc verification from `REQ-TRK-083.3` / `TST-TRK-083.1` (`ATT-8579`) across `SensorTypeUnitsContractTest.kt`, `tools/verify_requirement_governance.py`, and `tools/test_verify_requirement_governance.py`.
  2. *Historical Origin & Commit Trace*: `REQ-PRO-049` (`c91e62b6`, `6ec52d7b`, `97133154`) banned unallowlisted `src/main` test reads; `ATT-8498` (`d7dec447`) deleted `AdvancedTuningZoneDisplayTest.kt`; `ATT-8579` (`367a412f`) added `SensorTypeUnitsContractTest.kt` reading `SensorType.java`.
  3. *Root Reason for Existing Formulation*: `ATT-8579` co-located static `SensorType.java` Javadoc regex parsing inside the JUnit reflection test `SensorTypeUnitsContractTest.kt` without registering it in `LEGITIMATE_GOVERNANCE_GUARDS` (`22`).
  4. *Preservation of Core Invariants*: Preserves `REQ-PRO-049.2` (`22` guards), `REQ-PRO-049.3` (`105` baseline, `0` stale), `SensorType.java` `ordinal()`/`name()`/`getInternalUnit()` runtime behavior, `docs/architecture/sensor_units.md` bidirectional parity, and continuous per-constant Javadoc verification inside `verify_requirement_governance.py`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `SensorTypeUnitsContractTest.kt` and `app/src/test/java/`, *When* `./gradlew :app:testDebugUnitTest --tests com.atrainingtracker.trainingtracker.build.SourceTextReadingAuditContractTest --tests com.atrainingtracker.banalservice.sensor.SensorTypeUnitsContractTest` runs, *Then* `SourceTextReadingAuditContractTest` passes `4/4` (`22` guards, `105` baseline, `0` unallowlisted) and `SensorTypeUnitsContractTest` passes `2/2` via JVM reflection and `docs/architecture/`.
  • *Given* synthetic `SensorType.java` `tempfile` fixtures (valid, missing Javadoc, or missing/mismatched `"Internal unit:"`) and the live repository, *When* `verify_sensor_type_javadocs()` and `python3 tools/verify_requirement_governance.py` execute, *Then* invalid fixtures fail deterministically and live repository checks exit `0`.
- **Invariants**: Zero `app/src/main/` production edits; `SensorType.java` `ordinal()`/`name()`/`getInternalUnit()` unchanged; `LEGITIMATE_GOVERNANCE_GUARDS` == `22`; `app/source-reading-baseline.txt` == `105`; `Localization Parity: N/A - no UI strings`; zero live network/Jira calls in unit tests (`Rule 5`).

---

### REQ-PRO-127: Symmetric REQ-TST Edge Parity, Test Tag Scanner Verification & Oversized Shard Splitting (ATT-8206) [Verified]
- **Tests**: `TST-PRO-127`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/verify_requirement_governance.py`, `tools/shard_living_docs.py`, `tools/test_verify_requirement_governance.py`, `tools/test_shard_living_docs.py`, `docs/requirements.md`, `docs/tests.md`, `docs/requirements/*.md`, `docs/tests/*.md`, `docs/architecture.md`, `.github/workflows/android-branch-build.yml`, `.github/workflows/android-release.yml`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/NonFunctionalRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemRequirementsSpecificationContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt`
- **Rationale**: `find_traceability_orphans()` (`REQ-PRO-087`) checked only set coverage (`known_req_ids - cited_req_ids`, tolerating `15` baseline orphans in `tools/traceability_baseline.json`) while silently missing `37` `TST->REQ` and `35` `REQ->TST` asymmetric edge mismatches; meanwhile 5 living-doc shards exceed `REQ-PRO-093.3`'s `4,000`-line cap (`req_ui_design_system.md` at `17,599` lines), master indexes omit active prefixes (`RAD`, `HRV`, `WKO`, `CLM`), and CI lacks `--check-size` enforcement (`ATT-8206`, Epic `ATT-8138`).
- **Description**:
  1. *Symmetric `REQ <-> TST` Edge Equality (`REQ-PRO-127.1`, refining `REQ-PRO-087`)*: `tools/verify_requirement_governance.py` (`find_traceability_orphans()` / `verify_traceability_orphans()`) SHALL validate symmetric edge equality between `REQ.Tests` citations and `TST.Verifies`/`Requirement(s):` citations (`(req, tst) in req_to_tsts <=> (req, tst) in tst_to_reqs`), rejecting asymmetric links outside `tools/traceability_baseline.json` (`15` tolerated legacy orphans, strictly non-increasing $|B_{t+1}| \le |B_t|$), and all `37` `TST->REQ` + `35` `REQ->TST` legacy mismatches across living shards SHALL be reconciled to `0` (`--coverage` Cat 4 `100%`).
  2. *`androidTest/` & `tools/test_*.py` Tag Scanner Verification (`REQ-PRO-127.2`, refining `REQ-PRO-071`)*: `extract_test_code_tags()` (`tools/verify_requirement_governance.py:2871-2964`) SHALL preserve scanning of `app/src/test/`, `app/src/androidTest/`, and `tools/test_*.py` (validating `L2954-2957` prefix allowlists and `5` Cat-3 tag hygiene), backed by unit tests in `tools/test_verify_requirement_governance.py`.
  3. *Oversized Shard Splitting, Dynamic Headers & Contract Alignment (`REQ-PRO-127.3`, refining `REQ-PRO-093.3/.4`, `REQ-PRO-120`)*: `tools/shard_living_docs.py` SHALL dynamically discover all `docs/{requirements,tests}/*.md` shards (including `*_partN.md`) and emit compliant `DOC-*` IDs, semver `Version`, `Status`, `Approver`, and `Change History` on every split part; all `5` shards exceeding `4,000` lines SHALL be split `<= 4,000` lines with `100%` ID uniqueness; `docs/requirements.md` & `docs/tests.md` (and `docs/architecture.md` Sec 2) SHALL list all sub-shards and missing prefixes (`RAD`, `HRV`, `WKO`, `CLM`, pruning unused `PERF`); and `SystemRequirementsSpecificationContractTest.kt`, `NonFunctionalRequirementsContractTest.kt`, and `SystemArchitectureDesignContractTest.kt` SHALL resolve across `req_process_stability*.md` / `tst_process_stability*.md` so `AspiceSweAuditContractTest` & NFR tests pass `100%`.
  4. *CI `--check-size --strict` Gate (`REQ-PRO-127.4`, refining `REQ-PRO-090`, `REQ-PRO-093.3`)*: `tools/verify_requirement_governance.py` SHALL support `--check-size`, and `.github/workflows/android-branch-build.yml` & `.github/workflows/android-release.yml` SHALL enforce `python3 tools/shard_living_docs.py --check-size --strict` (limit `4000`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-127` (`REQ-PRO-127.1`–`.4`), refining `REQ-PRO-071`, `REQ-PRO-087` (`ATT-7561`), `REQ-PRO-093.3/.4` (`ATT-7565`), `REQ-PRO-120` (`ATT-8164`).
  2. *Historical Origin & Commit Trace*: `ATT-7561` (`traceability_baseline.json`, `15` orphans), `ATT-7565` (`DEFAULT_MAX_SHARD_LINES = 4000`), `ATT-8143` (`f9d9b9e5`, added `androidTest` + `tools/test_*.py` scanning), `ATT-8631` (`a3508e6b`).
  3. *Root Reason for Existing Formulation*: One-way set subtraction and a static 9-shard list prevented immediate breakage during legacy migration while growing shards past `4,000` lines.
  4. *Preservation of Core Invariants*: Preserves `tools/traceability_baseline.json` (`15` tolerated legacy orphans, $|B_{t+1}| \le |B_t|$), `REQ-PRO-120` headers on every sub-shard, `100%` ID uniqueness/master-table parity (`AspiceSweAuditContractTest`), and zero `app/src/main/` edits.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* living shards with symmetric `REQ<->TST` citations and an injected asymmetric `REQ->TST` or `TST->REQ` mismatch outside `tools/traceability_baseline.json`, *When* `verify_traceability_orphans()` and `--coverage` execute, *Then* the asymmetric fixture fails deterministically while live repo yields `0` Cat-4 gaps and `15` tolerated baseline orphans.
  • *Given* `tools/shard_living_docs.py --check-size --strict`, `AspiceSweAuditContractTest`, `NonFunctionalRequirementsContractTest`, `SystemRequirementsSpecificationContractTest`, and `SystemArchitectureDesignContractTest`, *When* executed post-split, *Then* all living shards are `<= 4,000` lines, every sub-shard carries unique `DOC-*` + `Change History`, and all governance & contract tests pass `100%`.
- **Invariants**: Zero `app/src/main/` production edits; `tools/traceability_baseline.json` never exceeds `15` orphans; `100%` `REQ`/`TST` ID uniqueness; `Localization Parity: N/A - no UI strings`; Human Decision Gate preserved.

---

### REQ-PRO-128: Credible Verdict Parsing, Additive End-to-End FTPR, Risk & Bug Status Parity, and Gate Subtask Closure Guard (ATT-8205) [Verified]
- **Tests**: `TST-PRO-128`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/hoechstmass/tools/sprint_metrics.py`
- **Rationale**: ASPICE 4.0 Gap #8 (`SUP.1 BP3/BP4`, `SUP.9 BP7`, `PA 4.1`) identified 5 parser and workflow-guard distortions across `tools/sprint_metrics.py`, `tools/jira_util.py`, and `tools/hoechstmass/tools/sprint_metrics.py`: missing verdict synonyms (`APPROVED`/`FREIGABE`/`REWORK`/`FAIL`), `extract_sprint_gate_records()` lacking ADF extraction and fabricating `PASS` on zero-comment subtasks, Gate 6 excluded from an end-to-end FTPR view, `risk_distribution` flattened to `100% Medium`, missing German/English terminal bug statuses (`abgelehnt`/`rejected`/`geschlossen`/`resolved`) + Höchstmaß bug-status parity, and silent zero-comment stage subtask closure via `jira_util.py move` (`ATT-8205`, Epic `ATT-8138`).
- **Description**:
  1. *Extended Verdict Keywords, ADF Extraction & Zero-Comment `unverified` Parity (`REQ-PRO-128.1`)*: `parse_verdicts_from_comments()` (`tools/sprint_metrics.py`) and `extract_sprint_gate_records()` (`tools/jira_util.py`) SHALL parse both `PASS`/`APPROVED`/`FREIGABE` (pass) and `REVISION`/`REWORK`/`FAIL` (revision) across plain-text and Jira Cloud v3 ADF comment bodies (`extract_text_from_comment_body()`), SHALL NOT default untagged comments from non-reviewer authors to `agent2`, and SHALL segregate zero-comment closed stage subtasks (`Erledigt`/`Closed`/`Done`) as `unverified` (`REQ-PRO-092.2/.3`) rather than fabricating `passed_first_time += 1` or synthetic `PASS` records.
  2. *Additive End-to-End FTPR Preserving Gate 1–5 `overall_ftpr_percent` (`REQ-PRO-128.2`)*: `parse_sprint_gate_metrics()` (`tools/sprint_metrics.py`) SHALL expose an additive `end_to_end_ftpr_percent` field in `quality_gates` (and `format_metrics_markdown()`) computed across Gates 1–6 (`sum(pft[1..6]) / sum(total[1..6]) * 100.0`), while strictly preserving `overall_ftpr_percent` over Gates 1–5 (`range(1, 6)`) so `plausibility_warnings` (`REQ-PRO-122.4`) and multi-sprint rubber-stamping alerts (`REQ-PRO-107.3`) remain unmasked by Gate 6 bounces.
  3. *Multi-Signal Risk Distribution Classification (`REQ-PRO-128.3`)*: `parse_sprint_gate_metrics()` SHALL derive `risk_distribution` (`Low`/`Medium`/`High`/`Highest`) from `severity-*` labels (`severity-critical`→`Highest`, `severity-major`→`High`, `severity-minor`→`Medium`, `severity-cosmetic`→`Low`), summary tags (`[Highest]`, `[High]`, `[Low]`), and Stage 1 `**Risk Rating**` / `Risk Rating:` metadata in description/analysis artifacts before falling back to `fields.priority.name`.
  4. *Extended Bug & Terminal Status Mapping + Höchstmaß Parity (`REQ-PRO-128.4`)*: `parse_sprint_gate_metrics()` in `tools/sprint_metrics.py` and `tools/hoechstmass/tools/sprint_metrics.py` SHALL recognize German/English terminal statuses (`erledigt`, `closed`, `done`, `abgelehnt`, `rejected`, `geschlossen`, `resolved`) alongside `fixed_awaiting_human` (`Final Review (Human)` / `Final Review`) and `resolution_rate_percent` parity (`REQ-PRO-121.1`).
  5. *Zero-Comment Stage Subtask Closure Guard (`REQ-PRO-128.5`)*: `transition_issue()` (`tools/jira_util.py`, invoked by `move`) SHALL block transitions of stage subtasks (`identify_gate_number(issue_summary) is not None`) to `freigabe`/`Erledigt`/`done` unless an `agent2` `PASS` verdict comment exists on the subtask, while preserving transitions on summary-less or non-stage subtasks (`tools/test_jira_accounts.py:312`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-128` (`REQ-PRO-128.1`–`REQ-PRO-128.5`), refining `REQ-PRO-059.2` (`ATT-6149`), `REQ-PRO-092.2/.3` (`ATT-7559`), `REQ-PRO-107.3` (`ATT-8164`), `REQ-PRO-121.1` (`ATT-8165`), and `REQ-PRO-122.4` (`ATT-8168`).
  2. *Historical Origin & Commit Trace*: `ATT-7559` (`sprint_metrics.py` `unverified`), `ATT-6149` (`extract_sprint_gate_records()` fallback), `c50cbf25` (`ATT-8165` `fixed_awaiting_human`), and `459f5eb5` (`ATT-8168` Gate 1–5 plausibility lock).
  3. *Root Reason for Existing Formulation*: `REQ-PRO-122.4` and `REQ-PRO-107.3` isolated Gates 1–5 FTPR from Gate 6 so Stage 6 bounces cannot mask upstream blind spots; `test_subtask_freigabe_transitions_to_erledigt` (`test_jira_accounts.py:312`) mocks a summary-less subtask (`ATT-9999`).
  4. *Preservation of Core Invariants*: Preserves Gate 1–5 `overall_ftpr_percent` for `plausibility_warnings` and M3 rubber-stamping alarms, preserves `gate_verdict()` `assign`+`add_comment` ordering before `transition_issue()`, preserves summary-less non-stage subtask transitions, and keeps `process_metrics.jsonl` schema backward-compatible.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* stage subtask comments with `APPROVED`/`FREIGABE` or `REWORK`/`FAIL` in plain text or Jira v3 ADF dicts and zero-comment `Erledigt` subtasks, *When* `parse_verdicts_from_comments()` and `extract_sprint_gate_records()` execute, *Then* all synonym verdicts are extracted without error and zero-comment subtasks are counted as `unverified` with zero fabricated `PASS` entries.
  • *Given* sprint issues with Gate 1–5 subtasks and Gate 6 reviews, *When* `parse_sprint_gate_metrics()` runs, *Then* `overall_ftpr_percent` reflects Gates 1–5 (preserving `plausibility_warnings`), while `end_to_end_ftpr_percent` reports Gates 1–6 combined.
  • *Given* issues carrying `severity-*` labels, `[Highest]`/`[High]`/`[Low]` summary tags, Stage 1 `Risk Rating`, or German/English bug statuses (`abgelehnt`/`rejected`/`geschlossen`/`resolved`), *When* `parse_sprint_gate_metrics()` executes in root and `tools/hoechstmass/tools/sprint_metrics.py`, *Then* `risk_distribution` and `problem_trends` classify risks and terminal/awaiting-human bug counts consistently.
  • *Given* a `[Analysis]`..`[Test]` subtask without an `agent2` `PASS` comment vs a summary-less subtask (`ATT-9999`), *When* `transition_issue(..., "freigabe")` runs, *Then* the stage subtask transition exits non-zero while the summary-less subtask succeeds.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `process_metrics.jsonl` backward-compatible; `Localization Parity: N/A - no UI strings`; `Rule 5` offline mocked unit tests only.

---

### REQ-PRO-129: ADR-001 Keep-vs-Migrate Reconciliation, God-Class LoC Ratchet, WorkoutRepository SWE.3 Design & Living-Doc Layout Enforcement (ATT-8203) [Verified]
- **Tests**: `TST-PRO-129`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/architecture/adr_001_java_core_services_migration.md`, `docs/architecture.md`, `docs/architecture/detailed_design/workout_repository.md`, `app/src/test/java/com/atrainingtracker/architecture/JavaCoreMigrationStrategyContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/DetailedDesignParityContractTest.kt`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `docs/tests/tst_process_stability_part1.md`, `docs/tests/tst_process_stability_part2.md`
- **Rationale**: ASPICE 4.0 Gap #6 (`SWE.2 BP5`, `SWE.3 BP1/BP3`, `SUP.8 BP1`) identified three architectural and directory-hygiene gaps: (1) residual `Keep`-vs-`Migrate` contradictions in `docs/architecture/adr_001_java_core_services_migration.md` (§2 Alt 2/3, §5 Mermaid, §8, stale `149` vs `120` `.java` count, `ATT-7903` marked `Planned`) and `docs/architecture.md` §5.3/§5.5 without automated decision-consistency assertions in `JavaCoreMigrationStrategyContractTest.kt`; (2) `16` production files in `app/src/main/` exceeding `1,500` LoC (`WorkoutRepository.kt` at `5,117` LoC .. `ImportBackupTabsScreen.kt` at `1,513` LoC) lacking a downward-ratcheting LoC ceiling test and an SWE.3 detailed design document for `WorkoutRepository`; and (3) `tools/verify_requirement_governance.py` silently ignoring non-`req_*.md` / non-`tst_*.md` files in `docs/requirements/` and `docs/tests/` instead of failing closed (`ATT-8203`, Epic `ATT-8138`).
- **Description**:
  1. *ADR-001 `Keep`-vs-`Migrate` & Java Count Reconciliation (`REQ-PRO-129.1`, refining `REQ-ARC-005`)*: `docs/architecture/adr_001_java_core_services_migration.md` (§§1–8) and `docs/architecture.md` (§5.3, §5.5) SHALL consistently reflect the PO-frozen `Keep` decision (`ATT-8115`) for core tracking/BLE/ANT+/SQLite services alongside the `29` completed Tier 1–2 Kotlin migrations (`ATT-7903` status `Completed`, `ATT-7905`, `ATT-7906`), reconcile active `.java` inventory to `120` remaining `.java` files (`<= 149` ceiling), update `Target Release` to `V5.0.0`, preserve `Status: Reviewed` (`Pending PO Sign-Off`), and `JavaCoreMigrationStrategyContractTest.kt` SHALL enforce `Keep`-vs-`Migrate` consistency and `120 <= 149` count reconciliation (`Risk: MEDIUM`).
  2. *God-Class LoC Ratchet & `WorkoutRepository` SWE.3 Detailed Design (`REQ-PRO-129.2`, refining `REQ-PRO-050`, `REQ-PRO-114`)*: `ArchitectureConformanceContractTest.kt` (already listed in the `22` `SourceTextReadingAuditContractTest.LEGITIMATE_GOVERNANCE_GUARDS`) SHALL enforce a monotonic downward-ratcheting LoC ceiling across all `16` `> 1,500` LoC `.kt`/`.java` files in `app/src/main/` (`WorkoutRepository.kt` `5,117` .. `ImportBackupTabsScreen.kt` `1,513`), failing on any net-new `> 1,500` LoC file, upward LoC growth beyond baseline, or stale lowered entries; `docs/architecture/detailed_design/workout_repository.md` SHALL document `WorkoutRepository` state/threading/error-handling/interfaces (`DOC-ARC-DD-WKO`, `Status: Reviewed`); `docs/architecture.md` §3.5 SHALL link `workout_repository.md` (expanding SWE.3 detailed design docs from `3` to `4`); and `DetailedDesignParityContractTest.kt` SHALL verify `workout_repository.md` structural/Mermaid/reflection parity alongside the existing `3` docs.
  3. *Fail-Closed Requirements/Tests Directory Layout Enforcement (`REQ-PRO-129.3`, refining `REQ-PRO-093`)*: `tools/verify_requirement_governance.py` SHALL reject any non-`req_*.md` file or unexpected entry in `docs/requirements/` (including legacy `SCRUM-*_plan.md`) and any non-`tst_*.md` file or unexpected entry in `docs/tests/`, backed by offline `tempfile` unit tests in `tools/test_verify_requirement_governance.py` (`Rule 5`).
  4. *Living Doc Shard Split & Invariant Preservation (`REQ-PRO-129.4`, refining `REQ-PRO-093.3/.4`, `REQ-PRO-127.3`)*: `docs/tests/tst_process_stability.md` SHALL be split via `tools/shard_living_docs.py` into `docs/tests/tst_process_stability_part1.md` and `docs/tests/tst_process_stability_part2.md` (every living shard `<= 4,000` lines under `--check-size --strict`), with `docs/requirements.md` and `docs/tests.md` synchronized (`--sync-indexes`), zero `app/src/main/` edits, `LEGITIMATE_GOVERNANCE_GUARDS == 22`, `app/source-reading-baseline.txt == 105`, and `Localization Parity: N/A - no UI strings`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-129` (`REQ-PRO-129.1`–`REQ-PRO-129.4`), refining `REQ-ARC-005` (`ADR-001` & `JavaCoreMigrationStrategyContractTest.kt`), `REQ-PRO-050` (`ArchitectureConformanceContractTest.kt`), `REQ-PRO-114` (`DetailedDesignParityContractTest.kt` & `docs/architecture/detailed_design/`), and `REQ-PRO-093` (`tools/shard_living_docs.py` & `docs/requirements/` / `docs/tests/` layout).
  2. *Historical Origin & Commit Trace*: `1e95d2c3` (`ATT-7566`), `195a9f1f` (`ATT-8115` PO `Keep` pivot), `2de2a41c` (`ATT-8164` `DOC-ARC-ADR001` header), `ATT-8159` (`REQ-PRO-114`), and `ATT-8206` (`REQ-PRO-127` shard splitting).
  3. *Root Reason for Existing Formulation*: `REQ-ARC-005` locked `<= 149` Java classes and 3 child tickets (`ATT-7903`/`7905`/`7906`); `REQ-PRO-049.2` locked `22` `LEGITIMATE_GOVERNANCE_GUARDS`; `verify_requirement_governance.py` ignored non-`req_*.md` files during legacy sharding transition.
  4. *Preservation of Core Invariants*: Preserves `<= 149` bound, `3` registered child tickets (`ATT-7903`/`7905`/`7906`), `22` `LEGITIMATE_GOVERNANCE_GUARDS`, `105` `app/source-reading-baseline.txt`, `<= 4,000`-line shard cap, and zero `app/src/main/` edits.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/architecture/adr_001_java_core_services_migration.md` and `docs/architecture.md`, *When* `JavaCoreMigrationStrategyContractTest` executes, *Then* all sections reflect PO-frozen `Keep` alignment, `120` remaining `.java` files (`<= 149`), `29` migrated `.kt` (`ATT-7903`/`7905`/`7906` `Completed`), and `V5.0.0`, while contradictory `Migrate` claims fail deterministically.
  • *Given* `app/src/main/` (`16` files `> 1,500` LoC) and `docs/architecture/detailed_design/workout_repository.md`, *When* `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, and `SourceTextReadingAuditContractTest` run, *Then* LoC growth above baseline or net-new `> 1,500` LoC files fail, `WorkoutRepository` SWE.3 parity passes across all `4` detailed-design docs, and `LEGITIMATE_GOVERNANCE_GUARDS` remains `22`.
  • *Given* `docs/requirements/` and `docs/tests/` (live clean tree vs synthetic `non-req_*.md` / `non-tst_*.md` `tempfile` fixtures) and split `tst_process_stability_part{1,2}.md`, *When* `python3 tools/verify_requirement_governance.py`, `python3 tools/shard_living_docs.py --check-size --strict`, and `python3 -m unittest tools/test_verify_requirement_governance.py` run, *Then* misplaced files fail closed in fixtures while live governance and shard-size checks exit `0` (`<= 4,000` lines on every shard).
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `LEGITIMATE_GOVERNANCE_GUARDS == 22`; `app/source-reading-baseline.txt == 105`; `ADR-001` & `workout_repository.md` retain `Status: Reviewed` (`Pending PO Sign-Off`); `Localization Parity: N/A - no UI strings`.

---

### REQ-PRO-130: SWE.2 Singleton Heap/Cache/Map Budgets, Bounded HRV Threshold Cache, Subsystem Parity & IF-SWE-05 Upward-Import Ratchet (ATT-8202) [Verified]
- **Tests**: `TST-PRO-130`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/architecture.md`, `docs/architecture/interfaces.md`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/ClusterWorkoutDataAdapter.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/ClusterWorkoutDataPort.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/InterfaceSignatureDriftContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/AspiceSweAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/NonFunctionalRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt`
- **Rationale**: ASPICE 4.0 Audit Gap #5 (`SWE.2 BP1/BP3/BP4`, `ATT-8202`) identified three architectural specification and conformance gaps refining `REQ-PRO-050`, `REQ-PRO-052`, and `REQ-PRO-115`: (1) `docs/architecture.md` §4.9 quantifies heap (`< 40 MB`, `REQ-NFR-005`) solely for `TrackerService`, omitting quantitative cache, vertex, and `GoogleMap` (`liteMode` vs interactive GL) ceilings for singleton repositories (`WorkoutRepository`, `PeriodsRepository`/`PeriodMapUtils`, `RadarStateRepository`, `WorkoutClusterRepository`), while `WorkoutRepository.recentHrvThresholdsCache` (`ConcurrentHashMap`) lacks a hard entry bound; (2) `docs/architecture.md` §2 and `docs/architecture/interfaces.md` omit Swim, RadarLight, TPMS, and Polar PFTP subsystem entries and misclassify `IF-SWE-05` `WorkoutClusterEngine` as a stateless pure-JVM calculator despite `Context`/`clusterLock`/SQLite and `ui.aftermath.WorkoutRepository` coupling; and (3) `ArchitectureConformanceContractTest.kt:55` restricts `database/` upward `.ui.` import detection to UI suffixes, missing `11` `trainingtracker/database/` files importing `.ui.*` (`0` in `banalservice/database/`).
- **Description**:
  1. *SWE.2 Heap, Cache, Vertex & GoogleMap Instance Budgets (`REQ-PRO-130.1`, refining `REQ-PRO-052`, `docs/architecture.md` §4.9 & `WorkoutRepository.kt`)*: `docs/architecture.md` §4.9 SHALL document exact bounds and lifecycle cleanup for: `WorkoutRepository` (`MAX_OVERLAY_POINTS = 800`, lazy track loading with zero eager `LatLng` lists in `_allWorkouts`, and bounded `recentHrvThresholdsCache` with deterministic capacity eviction and deletion/refresh cleanup keeping `WorkoutRepository.kt <= 5,117` LoC); `PeriodsRepository` / `PeriodMapUtils` (`MAX_SUMMARY_THUMBNAIL_TRACKS = 8`, `<= 5` spatial anchors in `workoutIdToPolylineMap`, `recentlyFinishedWorkoutIds <= 50`, `LruCache(64)`, `MAX_CARD_MINI_MAP_VERTICES = 2_000` / `MAX_DETAILED_MAP_VERTICES = 8_000`, and nullified `workoutIdToPathMap` / `workoutIdToAllPolylinesMap`); `RadarStateRepository` (`sourceStates` bounded by `RadarSource` enum `<= 4`); `WorkoutClusterRepository` (`MutableSharedFlow(extraBufferCapacity = 16)`); and `GoogleMap` (`liteMode(true)` thumbnails in `PeriodSummaryCard` `!hasHeatmap`, `WorkoutClusterComponents`, `KnownLocationsScreen`, `PathPreviewMap`, plus `beyondViewportPageCount = 0` GL isolation in `TrackingTabsScreen` for interactive maps). `WorkoutRepository.recentHrvThresholdsCache` SHALL enforce a bounded capacity ceiling with eviction verified by behavioral unit tests (`WorkoutRepository*Test`), while `ArchitectureConformanceContractTest`, `NonFunctionalRequirementsContractTest`, and `SystemArchitectureDesignContractTest` enforce `docs/architecture.md` §4.9 & SYS.3/NFR traceability parity.
  2. *Subsystem Coverage & Truthful `IF-SWE-05` Boundary Alignment (`REQ-PRO-130.2`, refining `REQ-PRO-115`, `docs/architecture.md` §2/§5.1, `docs/architecture/interfaces.md`)*: `docs/architecture.md` §2 and `docs/architecture/interfaces.md` SHALL document Swim (`SwimWorkoutAdjustCard`, `SwimmingSection`, `WorkoutRepository.recalculateSwimWorkout`), RadarLight (`RadarLightController`, `RadarLightDeviceClient`, `SmartRadarLightEngine`, `SmartBrakeLightDetector`), TPMS (`IndirectTpmsEstimator`, `DualWheelTpmsEstimator`), and Polar PFTP (`PolarH10OfflineController`, `PolarVeritySenseOfflineController`, `PolarOnlineStreamingBridge`, `PolarOfflineGattCoordinator`) components/interfaces. `WorkoutClusterEngine` (`<= 1,635` LoC) SHALL be decoupled from `com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository` via an injected/callback persistence boundary, and `IF-SWE-05` in `docs/architecture/interfaces.md` & `docs/architecture.md` §5.1 SHALL truthfully distinguish `WorkoutClusterEngine`'s `Context`/SQLite/callback boundary from stateless pure-JVM calculators (`AutoPauseManager`, `PowerPhysiologyCalculator`, `PowerHrDynamicsCalculator`, `ClimbDetector`), maintaining `100%` JVM reflection parity in `InterfaceSignatureDriftContractTest` and `AspiceSweAuditContractTest`.
  3. *Full `.ui.*` Database Upward-Import Guard & Downward-Ratcheting Baseline (`REQ-PRO-130.3`, refining `REQ-PRO-050`, `ArchitectureConformanceContractTest.kt`)*: `ArchitectureConformanceContractTest.kt` SHALL replace the weak suffix regex (`L55`) with full `\bcom\.atrainingtracker\..*\.ui\b` import detection across `trainingtracker/database/` and `banalservice/database/` against an explicit downward-ratcheting baseline covering the remaining legacy `database -> ui.*` files (initially `11` legacy files -> `10` after decoupling `WorkoutClusterEngine`, `0` in `banalservice/database/`), failing deterministically on any net-new upward `.ui.*` import (`0` unallowlisted), any stale baseline entry (`0` stale), or baseline growth, plus a tripwire unit test verifying `ui.aftermath` detection.
  4. *Invariants & Governance Parity (`REQ-PRO-130.4`)*: `LEGITIMATE_GOVERNANCE_GUARDS == 22`, `app/source-reading-baseline.txt == 105`, `MAX_MONOLITH_FILE_LOC_BASELINE` (`<= 16` files, `WorkoutRepository.kt <= 5,117` LoC, `WorkoutClusterEngine.kt <= 1,635` LoC), zero SQLite schema changes, `ANT-Android-SDKs` untouched, `Localization Parity: N/A - no UI strings`, and all `28` living-doc shards `<= 4,000` lines.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-130` (`REQ-PRO-130.1`–`REQ-PRO-130.4`), refining `REQ-PRO-050` (`ArchitectureConformanceContractTest.kt`), `REQ-PRO-052` (`docs/architecture.md` §4.9), and `REQ-PRO-115` (`docs/architecture/interfaces.md` & `InterfaceSignatureDriftContractTest.kt`).
  2. *Historical Origin & Commit Trace*: `f1bc836e` (`ATT-6182`), `fd1c481e` (`ATT-6734` introduced suffix-restricted `database/` `.ui.` regex), `074bd857` (`ATT-7666`), `6dffe9e7` (`ATT-7874`), and `0e294feb` (`ATT-8203` `MAX_MONOLITH_FILE_LOC_BASELINE`).
  3. *Root Reason for Existing Formulation*: `ATT-6734` restricted `.ui.` matching to Compose/View class suffixes so pre-existing DTO and repository imports (`WorkoutData`, `PathPoint`, `WorkoutRepository`) inside `database/` would not break CI prior to dedicated package cleanup; `§4.9` focused on `TrackerService` first (`REQ-NFR-003`..`014`).
  4. *Preservation of Core Invariants*: Broadening to `\bcom\.atrainingtracker\..*\.ui\b` with a downward-ratcheting legacy baseline (excluding decoupled `WorkoutClusterEngine -> WorkoutRepository`) blocks all net-new upward layering violations without forcing an out-of-scope 100+ file DTO relocation, while preserving `LEGITIMATE_GOVERNANCE_GUARDS == 22`, `app/source-reading-baseline.txt == 105`, `MAX_MONOLITH_FILE_LOC_BASELINE` (`WorkoutRepository.kt <= 5,117`, `WorkoutClusterEngine.kt <= 1,635`), and all `REQ-NFR-003`..`014` contract assertions.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/architecture.md` §4.9 and `WorkoutRepository.recentHrvThresholdsCache`, *When* `WorkoutRepository*Test`, `ArchitectureConformanceContractTest`, `NonFunctionalRequirementsContractTest`, and `SystemArchitectureDesignContractTest` execute, *Then* all repository/cache/vertex/`GoogleMap` budgets are documented and enforced, `recentHrvThresholdsCache` evicts deterministically beyond its bound, and `WorkoutRepository.kt <= 5,117` LoC holds.
  • *Given* `docs/architecture.md` §2/§5.1, `docs/architecture/interfaces.md`, and decoupled `WorkoutClusterEngine` (`<= 1,635` LoC), *When* `InterfaceSignatureDriftContractTest` and `AspiceSweAuditContractTest` execute, *Then* Swim, RadarLight, TPMS, Polar PFTP, and truthful `IF-SWE-05` boundaries match compiled bytecode via JVM reflection (`100%` pass).
  • *Given* `ArchitectureConformanceContractTest` scanning `trainingtracker/database/` and `banalservice/database/` with `\bcom\.atrainingtracker\..*\.ui\b`, *When* executed against the live tree and a negative `ui.aftermath` tripwire fixture, *Then* the live tree passes with `0` unallowlisted upward imports, `0` stale baseline entries, `banalservice/database/` == `0`, and the tripwire detects `ui.aftermath` deterministically.
- **Invariants**: `WorkoutRepository.kt <= 5,117` LoC; `WorkoutClusterEngine.kt <= 1,635` LoC; `LEGITIMATE_GOVERNANCE_GUARDS == 22`; `app/source-reading-baseline.txt == 105`; zero SQLite schema changes; `ANT-Android-SDKs` untouched; `Localization Parity: N/A - no UI strings`.

---

### REQ-PRO-131: System-Level Capabilities (`SYS.2`), System Architecture (`SYS.3`) Synchronization, Verification Protocol Alignment & `SYS.2/SYS.3` Skill Impact Gate (ATT-8201) [Verified]
- **Tests**: `TST-PRO-131`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system_requirements.md`, `docs/system/system_context.md`, `docs/system/system_architecture.md`, `docs/system/sys_verification_protocol.md`, `docs/system/system_software_traceability.md`, `tools/verify_requirement_governance.py`, `tools/test_verify_requirement_governance.py`, `.agents/skills/stage1-analysis/SKILL.md`, `.agents/skills/stage2-req-test-spec/SKILL.md`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemContextContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemArchitectureDesignContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemLiveTrackingRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemDataExchangeRequirementsContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemRequirementsSpecificationContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemVerificationProtocolContractTest.kt`
- **Rationale**: ASPICE 4.0 Gap #4 (`SYS.2 BP1–BP6`, `SYS.3 BP1–BP5`, `SYS.5 BP1`, `ATT-8201`, Epic `ATT-8138`) identified four system-level synchronization deficits across `docs/system/`: (1) only `12` `SYSREQ-*` IDs (`SYSREQ-TRK-001..006`, `SYSREQ-DEX-001..006`) exist, omitting `9` core hardware, RF actuation, navigation, IMU, swimming, HRV/DFA, recovery, Polar PFTP/PMD, and Open-Meteo DEM capabilities; (2) `docs/system/system_architecture.md` (`v1.1.0`) omits `6` `system_context.md` elements plus Smartphone IMU (absent from both `system_context.md` and `system_architecture.md`), models `SYS-IF-01`/`SYS-IF-02` unidirectionally, and omits synchronous Polar PFTP 30s backfill on `mDbExecutor` in §4.2; (3) `docs/system/sys_verification_protocol.md:66` cites a hallucinated Varia BLE UUID (`6a4e3200-6628-eecd-2140-d68103ba32e3` vs `6a4e3200-667b-11e3-949a-0800200c9a66`), lines `99, 195, 266` (`<= 8.0%/h`) conflict with `docs/architecture.md:311` & `REQ-NFR-006` (`< 5.0%/h` screen-off / `<= 12.0%/h` screen-on), and `13` obsolete IDs remain in `GRANDFATHERED_SYSREQS` (`verify_requirement_governance.py:4159-4173`); and (4) `stage1-analysis/SKILL.md` and `stage2-req-test-spec/SKILL.md` lack an explicit `SYS.2/SYS.3` impact gate.
- **Description**:
  1. *Net-New `SYSREQ-*` Capabilities (`REQ-PRO-131.1`, refining `REQ-PRO-054`, `REQ-PRO-055`, `REQ-PRO-076`)*: `docs/system/sysreq_live_tracking.md` (`SYSREQ-TRK-007` through `SYSREQ-TRK-013`: bidirectional BLE/ANT+ Radar & Tail-Light Actuation/Smart Braking; Barometer/EKF Altitude/Slope/Live Climbs & Segments; Google Maps GPX Follow-Me & Turn-by-Turn Audio Navigation; Smartphone IMU Kinematics/Odometry/iTPMS; Swimming Telemetry & Lap Adjustment; Live HRV/RR & DFA Alpha-1 Threshold Estimation; Three-Tier Process-Death Session Recovery) and `docs/system/sysreq_data_exchange.md` (`SYSREQ-DEX-007`, `SYSREQ-DEX-008`: Polar BLE SDK `8.6.0` PFTP/PMD Offline Recording & 30s `mDbExecutor` Backfill; Open-Meteo DEM External Elevation Enrichment), along with `docs/system_requirements.md` and `docs/system/system_software_traceability.md`, SHALL formally specify all `9` new `SYSREQ-*` capabilities (`21` total `SYSREQ-*`) with 100% bidirectional traceability to existing `REQ-*` software requirements.
  2. *`SYS.3` & `system_context.md` Synchronization (`REQ-PRO-131.2`, refining `REQ-PRO-053`, `REQ-PRO-056`)*: `docs/system/system_context.md` and `docs/system/system_architecture.md` (`v1.1.0` -> `v1.2.0`) SHALL synchronize all external system elements (Smartphone IMU sensors `TYPE_GYROSCOPE`/`TYPE_ROTATION_VECTOR`/`TYPE_GAME_ROTATION_VECTOR`/`TYPE_LINEAR_ACCELERATION`/`TYPE_GRAVITY`/`TYPE_ACCELEROMETER`, Barometer/Proximity, Google Maps SDK v2, Open-Meteo, Firebase, Play Auth/Review, PebbleKit), update `SYS-IF-01` & `SYS-IF-02` to bidirectional (`<-->`) covering `0x180A`, `6a4e3202`/`6a4e3203`/`6a4e2f00`, Polar PFTP/PMD, and ANT+ `0x28`/`0x23`, model 30s Polar PFTP backfill on `mDbExecutor` in §4.2, and allocate `100%` of all `21` `SYSREQ-*` IDs (`declaredSysreqs == allocatedSysreqs`).
  3. *`SYS.5` Protocol Alignment, Battery Reconciliation & `GRANDFATHERED_SYSREQS` Purge (`REQ-PRO-131.3`, refining `REQ-PRO-069`, `REQ-NFR-006`)*: `docs/system/sys_verification_protocol.md:66` SHALL correct the Garmin Varia BLE UUID to `6a4e3200-667b-11e3-949a-0800200c9a66`; lines `99, 195, 266` SHALL explicitly reconcile endurance power targets (`< 5.0%/h` screen-off per `REQ-NFR-006`, `<= 8.0%/h` mixed screen-on/screen-off `E5` endurance, `<= 12.0%/h` screen-on cockpit, preserving `REQ-NFR-006` `On-Device Manual` `[Implemented]`); and `tools/verify_requirement_governance.py:4159-4173` SHALL remove/empty `GRANDFATHERED_SYSREQS` (`0` phantom citations) with offline unit tests in `tools/test_verify_requirement_governance.py`.
  4. *`SYS.2`/`SYS.3` Skill Impact Gate (`REQ-PRO-131.4`)*: `.agents/skills/stage1-analysis/SKILL.md` and `.agents/skills/stage2-req-test-spec/SKILL.md` SHALL add an explicit `SYS.2/SYS.3` impact check while preserving `"Documentation Code-Grounding"` (`AspiceSweAuditContractTest.kt:223`) and `HoechstmassCoreFrameworkContractTest` parity.
  5. *Contract Test Parity & Invariants (`REQ-PRO-131.5`)*: `SystemContextContractTest.kt`, `SystemArchitectureDesignContractTest.kt`, `SystemLiveTrackingRequirementsContractTest.kt`, `SystemDataExchangeRequirementsContractTest.kt`, `SystemRequirementsSpecificationContractTest.kt`, and `SystemVerificationProtocolContractTest.kt` SHALL be updated in lockstep with `docs/system/`; zero `app/src/main/` edits, `Localization Parity: N/A - no UI strings`, and all living-doc shards `<= 4,000` lines (`_part2.md`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-131` (`REQ-PRO-131.1`–`REQ-PRO-131.5`), refining `REQ-PRO-053..056`, `REQ-PRO-069`, `REQ-PRO-076`, `REQ-NFR-006`; `GRANDFATHERED_SYSREQS` (`verify_requirement_governance.py:4159-4173`); `SystemContextContractTest.kt:126-127,240,249`; `SystemArchitectureDesignContractTest.kt:177`.
  2. *Historical Origin & Commit Trace*: `52b49a02` (`ATT-6163` added `GRANDFATHERED_SYSREQS`), `1660a7de` (`ATT-6741` purged 13 orphan IDs & locked `12` `SYSREQ-*`), `ATT-6738` (locked `SystemContextContractTest` to `TYPE_PRESSURE`/`TYPE_PROXIMITY`), and `ATT-8158` (`REQ-NFR-006` `On-Device Manual`).
  3. *Root Reason for Existing Formulation*: Prevented phantom `SYSREQ-*` links and hallucinated Android sensors (`TYPE_STEP_COUNTER`) prior to IMU/Polar/Radar-Light specs and kept `REQ-NFR-006` honest pending physical device testing.
  4. *Preservation of Core Invariants*: Preserves `declared_ids == allocated_ids` 1:1 parity, `REQ-NFR-006` `On-Device Manual` `[Implemented]`, `<= 8.0%/h` mixed `E5` threshold in `SystemVerificationProtocolContractTest.kt:174`, `<= 4,000`-line shard cap (`_part2.md`), `REQ-PRO-120` `Status: Reviewed` headers, `"Documentation Code-Grounding"` (`AspiceSweAuditContractTest.kt:223`), `HoechstmassCoreFrameworkContractTest` parity, and `Localization Parity: N/A - no UI strings`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/system/` (`21` `SYSREQ-*` IDs), `system_context.md`, `system_architecture.md` (`v1.2.0`), and `sys_verification_protocol.md`, *When* all `System*ContractTest` and `NonFunctionalRequirementsContractTest` suites execute, *Then* `declaredSysreqs == allocatedSysreqs == 21`, IMU/Polar/Radar/DEM grounding passes, `6a4e3200-667b-11e3-949a-0800200c9a66` and reconciled battery budgets pass, and `REQ-NFR-006` remains `On-Device Manual` `[Implemented]`.
  • *Given* `tools/verify_requirement_governance.py` with `GRANDFATHERED_SYSREQS` emptied/removed and updated Stage 1/2 `SKILL.md` files, *When* `tools/test_verify_requirement_governance.py`, `tools/verify_requirement_governance.py`, `AspiceSweAuditContractTest`, and `HoechstmassCoreFrameworkContractTest` execute, *Then* phantom `SYSREQ-PER/ACQ/ENV-*` citations fail closed in tests and all live governance/contract checks exit `0`.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `REQ-NFR-006` `On-Device Manual` `[Implemented]` preserved; all shards `<= 4,000` lines; `REQ-PRO-120` headers (`Status: Reviewed`, `Pending PO Sign-Off`); `Localization Parity: N/A - no UI strings`.

---

### REQ-PRO-132: Behavioral Compose UI Testing Mandate & Reflection-Only UI Test Ratchet (`SWE.4` `CL 2`) (ATT-8198, ATT-9179) [Verified]
- **Tests**: `TST-PRO-132`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/UiReflectionOnlyTestAuditContractTest.kt`, `app/ui-reflection-baseline.txt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/settings/radar/RadarSettingsSectionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/ElevationProfileGradeColorTest.kt`, `docs/coding_standards.md`, `.agents/skills/stage4-implementation/SKILL.md`, `.agents/skills/stage5-verification/SKILL.md`
- **Rationale**: Following `REQ-TST-002` (`ATT-4028`) and `REQ-PRO-049` (`ATT-6564`–`ATT-6569`), legacy test files across `trainingtracker/ui/` (initially `178`, ratcheted to `177` in `ATT-9179`) and `banalservice/ui/` (`11`) relied on `Class.forName("...Kt")` JVM reflection without `createComposeRule()`, and `RadarSettingsSectionTest.kt` used tautological `TuningConfig` assertions (including retired `RadarLightControlMode` controls) while claimed as a Compose UI test (`ATT-7991_walkthrough.md:29`). Enforcing behavioral `createComposeRule()` verification and monotonically ratcheting reflection-only UI tests closes ASPICE 4.0 Gap #1 (`SWE.4 BP1/BP2/BP3`, `SUP.1 BP3`, `ATT-8198` & `ATT-9179`, refining `REQ-TST-002` and `REQ-PRO-049` under Epic `ATT-8138`):
- **Description**:
  1. *Reflection-Only UI Test Ratchet & Baseline (`REQ-PRO-132.1`, refining `REQ-PRO-049`)*: `UiReflectionOnlyTestAuditContractTest.kt` SHALL scan all `.kt`/`.java` files under `app/src/test/java/` whose relative path matches `(?:^|/)ui/` (explicitly covering both `com/atrainingtracker/trainingtracker/ui/` [`177`] and `com/atrainingtracker/banalservice/ui/` [`11`]) and flag any file invoking multiline-aware `Class.forName("...Kt")` without `createComposeRule`. Existing legacy entries SHALL be isolated in `app/ui-reflection-baseline.txt` (`188` entries ceiling, ratcheted `189 -> 188` by migrating `ElevationProfileGradeColorTest.kt` in `ATT-9179`), enforcing `(detected - baseline).isEmpty()` and `(baseline - detected).isEmpty()` (zero stale entries), while scanning zero `app/src/main/` files (`REQ-PRO-049.1` preserved: `22` guards, `105` source-reading baseline).
  2. *Protection of Legitimate Architectural & Excision Reflection Guards (`REQ-PRO-132.2`, refining `REQ-TST-002`)*: The ratchet SHALL NOT flag `build/` contract suites (`AndroidViewModelReflectionContractTest`, `InterfaceSignatureDriftContractTest`, `AdrCompletenessContractTest`), non-`*Kt` classpath/decoupling checks (`CoreDependencyAlignmentTest`, `WorkoutRepositoryDeleteTest`), or tests that execute `createComposeRule()` alongside signature checks (`RadarLightQuickSwitchSheetTest`, `SensorSourceDialogContractTest`).
  3. *Coding Standard & Stage 4/5 Behavioral Compose Mandate (`REQ-PRO-132.3`)*: `docs/coding_standards.md` §5.4, `.agents/skills/stage4-implementation/SKILL.md`, and `.agents/skills/stage5-verification/SKILL.md` SHALL explicitly distinguish legitimate excision/ABI reflection (`build/` & non-`*Kt`) from prohibited reflection-only UI tests and mandate Robolectric/instrumented `createComposeRule()` behavioral assertions (semantics, conditional visibility, user callbacks) whenever `@Composable` screens/dialogs/sheets are created or modified.
  4. *`RadarSettingsSectionTest` & `ElevationProfileGradeColorTest` Behavioral Remediation (`REQ-PRO-132.4`, strengthening `TST-CON-031.5b`, `TST-TRK-062.5`, and `TST-UI-334`)*: `RadarSettingsSectionTest.kt` SHALL retire stale `RadarLightControlMode` / `TuningConfig` tautologies (`:38-129`) and compose `RadarSettingsSection` via `@RunWith(RobolectricTestRunner::class)` + `createComposeRule()`, asserting conditional visibility (`FULL_SCREEN` hides `radar_overlay_clear_mode`; `radarSpatialAudioEnabled` reveals spatial sub-controls), retired-control absence, and interactive callback/DataStore dispatches, while preserving existing 9-locale XML budget/disambiguation tests (`:131-226`) with `0` `src/main/` reads (`ATT-8672` retired simulator controls from `RadarSettingsSection`). In `ATT-9179`, `ElevationProfileGradeColorTest.kt` SHALL retire `Class.forName("...ElevationProfileKt")` stubs (`:100-105`, `:129-132`) and compose `GradeLegend()` directly via `@RunWith(RobolectricTestRunner::class)` + `createComposeRule()`, asserting all 7 `grade_legend_*` labels while removing `ElevationProfileGradeColorTest.kt` from `app/ui-reflection-baseline.txt` (`189 -> 188`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-132` (`REQ-PRO-132.1`–`REQ-PRO-132.4`), refining `REQ-TST-002` (`docs/coding_standards.md` §5.4) and `REQ-PRO-049` (`SourceTextReadingAuditContractTest.kt`), and remediating `TST-CON-031.5b` / `TST-TRK-062.5` (`RadarSettingsSectionTest.kt`) plus `TST-UI-334` (`ElevationProfileGradeColorTest.kt` in `ATT-9179`).
  2. *Historical Origin & Commit Trace*: `REQ-TST-002` (`ATT-4028`) prescribed `Class.forName`/`declaredMethods` to replace UI `File.readText()` greps; `REQ-PRO-049` (`ATT-6186`, `c91e62b6`) & `ATT-6564`–`ATT-6569` (`12f5f47c`, `1298a643`, `ef50449a`, `3b5a5b41`) eliminated `src/main` reads but normalized `*Kt` reflection stubs in `ui/`. `ATT-8080` (`3652c31c`) extracted `GradeLegend` into `ElevationProfileOverlayComponents.kt:180`, breaking `ElevationProfileGradeColorTest.kt:101` (`ATT-9179`).
  3. *Root Reason for Existing Formulation*: Robolectric Compose `createComposeRule()` was not yet standardized across `ui/` at `ATT-4028`, while reflection protected architectural excision/decoupling invariants; `ATT-8198` locked the baseline at `189` with the explicit rule that entries are monotonically ratcheted down as migrated.
  4. *Preservation of Core Invariants*: Preserves all `build/` & non-`*Kt` excision/ABI reflection tests, preserves `SourceTextReadingAuditContractTest` (`22` guards, `105` baseline, `0` new `src/main/` reads), preserves `ElevationProfileGradeColorTest` 7-zone math, 9-locale checks, and marginal histogram tests (`LocalizationTestCache`), monotonically tightens `LEGACY_BASELINE_CEILING` (`189 -> 188`), and makes zero edits to `app/src/main/` or `values*/strings*.xml`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a new test under `trainingtracker/ui/` or `banalservice/ui/` calling `Class.forName("...Kt")` without `createComposeRule()`, *When* `UiReflectionOnlyTestAuditContractTest` runs, *Then* the audit fails unless the file is on the `188`-entry `app/ui-reflection-baseline.txt` (and fails on stale baseline entries or synthetic tripwires).
  • *Given* `AndroidViewModelReflectionContractTest`, `InterfaceSignatureDriftContractTest`, `AdrCompletenessContractTest`, `CoreDependencyAlignmentTest`, and `RadarLightQuickSwitchSheetTest`, *When* `UiReflectionOnlyTestAuditContractTest` executes, *Then* all pass with `0` false positives.
  • *Given* `RadarSettingsSectionTest.kt` and `ElevationProfileGradeColorTest.kt`, *When* `:app:testDebugUnitTest --tests "*.RadarSettingsSectionTest" --tests "*.ElevationProfileGradeColorTest"` executes, *Then* `RadarSettingsSection` and `GradeLegend()` render via `createComposeRule()`, verify all behavioral UI assertions and 9-locale XML checks with `0` `src/main/` reads and `0` `*Kt` reflection calls in `ElevationProfileGradeColorTest.kt`.
- **Invariants**: Zero `app/src/main/` edits; `ANT-Android-SDKs` untouched; `SourceTextReadingAuditContractTest` (`22` guards, `105` baseline) preserved; `LEGITIMATE_GOVERNANCE_GUARDS == 22`; `docs/coding_standards.md` §1.1–§1.5 & `AspiceSweAuditContractTest` skill markers preserved; `Localization Parity: N/A - no UI strings`.

### REQ-STB-020: Eliminate 1-Hz `WORKOUT_UPDATED_INTENT`, Per-Sensor `_allWorkouts` List Clones, and Unfinished-Workout Historical Re-Aggregations During Live Tracking (ATT-8999) [Verified]
- **Tests**: `TST-STB-020`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/TrackerService.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/tracker/LiveWorkoutBroadcastTracker.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/knownlocations/KnownLocationsViewModel.kt`
- **Rationale**: During active workouts with large workout histories (`2,196` workouts), `TrackerService` triggered a 3-stage 1-Hz heap churn cascade: (1) 6–12x/sec `_allWorkouts` list clones via `updateExtremaValueInMemory`, (2) 1-Hz `WORKOUT_UPDATED_INTENT` reloads on both active and paused ticks running 40+ SQLite queries + `PolyUtil.decode` in `WorkoutDataMapper.fromCursor`, and (3) 1-Hz `PeriodsRepository.loadFromDatabase` rebuilds (`precalculateGroups` + `enrich`) plus activity-scoped `AthleteProfileViewModel` SQLite trend/load queries and `KnownLocationsViewModel` $O(\text{locations} \times N)$ geofence scans, exhausting the 512 MB Java heap (`OutOfMemoryError`, `REQ-NFR-005`).
- **Description**:
  1. *Stop 1-Hz Extrema List Clones & Steady-State Active/Paused `WORKOUT_UPDATED_INTENT` (`REQ-STB-020.1`)*:
     - `TrackerService.sampleAndWriteToDb()` (`:2588`) SHALL NOT call `mWorkoutRepository.updateExtremaValueInMemory(...)` on 1-Hz sensor updates and MUST NOT broadcast `WORKOUT_UPDATED_INTENT` on steady-state 1-Hz active ticks (`:2855`) or steady-state 1-Hz paused ticks (`:2620`), while preserving 1-Hz asynchronous `recordLiveSample(...)` writes (`:2835`) and 1-Hz `updateWorkoutTotalTime(...)` DB writes during pause (`:2614`, `REQ-TRK-009`).
     - Live cockpit telemetry and notifications MUST continue sourcing strictly from `BANALServiceRepository` without reading `WorkoutRepository.allWorkouts`.
  2. *Discrete Lifecycle Edge Broadcasts & `<= 3,559`-LoC Compliance (`REQ-STB-020.2`)*:
     - `TrackerService` SHALL dispatch `WORKOUT_UPDATED_INTENT` via `LocalBroadcastManager` strictly on discrete lifecycle transitions: (a) initial workout start/resume DB initialization (`START_NORMAL` after `initFuture.complete` `:1292` and `applyResumedState` `:1915, :1941`), (b) pause/resume state edges (`TRACKING <-> PAUSED`) detected via tracked prior paused state, (c) lap persistence outside `endWorkout` (`mLapSummaryReceiver` `:776` / `createNewLap` when not stopping, omitting `:2379` inside `endWorkout`), (d) sport resolution/changes (`onSearchingFinished` `:2304`, `onUserSelectedSportTypeChanged` `:2334`), while preserving existing altitude calibration broadcasts (`:851`) and terminal `TRACKING_FINISHED_INTENT` dispatch (`endWorkout` `:2551`, `REQ-TRK-010`).
     - `TrackerService.java` MUST remain `<= 3,559` LoC (`ArchitectureConformanceContractTest`); if edge-tracking helpers risk exceeding `3,559` LoC, edge coordination SHALL be extracted into a small Kotlin helper class.
  3. *Filter Unfinished Workouts in `PeriodsRepository` (`REQ-STB-020.3`, refining `REQ-PER-016.1`)*:
     - `PeriodsRepository` reactive collector (`:179-187`) SHALL filter `list.filter { it.finished }` prior to `map { it.toPeriodProjectionKey() }`, and `precalculateGroups()` (`:955-963`) SHALL require `it.startTimeS > 0L && it.finished`, ensuring active (`!finished`) sessions trigger zero `loadFromDatabase(forceIncremental = true)` rebuilds while keeping `PeriodProjectionKey.finished` intact (`PeriodsRepositorySyncTest.kt:282`) and preserving `PeriodsRepository.onWorkoutFinished` at workout stop (`WorkoutRepository.kt:4487`).
  4. *Guard `AthleteProfileViewModel` & `KnownLocationsViewModel` While Preserving Consumer Scope (`REQ-STB-020.4`, refining `REQ-REV-011` & `REQ-DAT-016`)*:
     - `AthleteProfileViewModel` (`:395-405`) SHALL filter `allWorkouts` to `it.finished` and deduplicate via `distinctUntilChanged()` on finished workout identity/metric keys before invoking `loadCardioTrendSamples()` or `getWorkoutTrainingLoadRecords()`.
     - `KnownLocationsViewModel` (`:127, 161-189`) SHALL filter `workouts` to `it.finished` and deduplicate `allWorkouts` emissions on finished `(id, startLatLng, bSportType)` before running `groupSportStartsByLocation`.
     - Downstream `allWorkouts` consumers (`WorkoutSummariesViewModel.kt:164-189` with `WhileSubscribed(5000)`, `PeriodsViewModel.kt:412-421` early-returning when `_peekedWorkoutDataWithTrack.value == null`, `WorkoutClustersScreen.kt:96`) MUST preserve expected behavior (`WorkoutSummary.kt:122, 227` continues displaying `!finished` active cards at `alpha = 0.5f` on discrete lifecycle transitions).
  5. *Parallel-Lane Boundary, `SYS.2`/`SYS.3` & Governance Invariants (`REQ-STB-020.5`)*:
     - `WorkoutRepository.kt:1970-2650` (`ATT-8916`), `req_aftermath_periods.md`, `tst_aftermath_periods.md`, `LegacyImportEngine.kt` (`ATT-9018`), and `ANT-Android-SDKs` MUST remain untouched (`0` `WorkoutRepository.kt` edits preferred); zero `SYS.2`/`SYS.3` impact (`REQ-PRO-131`); `Localization Parity: N/A - no UI strings`; `0` new `src/main/` reads in tests (`REQ-PRO-049.1`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-020` (`REQ-STB-020.1`–`REQ-STB-020.5`), refining `REQ-TRK-009` (`SCRUM-97`), `REQ-TRK-010` (`ATT-505`), `REQ-PER-016.1` (`ATT-4019`), `REQ-REV-011` (`ATT-6724`), and `REQ-DAT-016` (`ATT-1734`), enforcing `REQ-NFR-005` (`< 40 MB` heap) across `TrackerService.java`, `PeriodsRepository.kt`, `AthleteProfileViewModel.kt`, and `KnownLocationsViewModel.kt`.
  2. *Historical Origin & Commit Trace*: `1e6acd7f` (`SCRUM-97`, paused 1-Hz `WORKOUT_UPDATED_INTENT` card refresh), `e21292d5` (`ATT-8158`, `updateExtremaValueInMemory`), `a7f4f22d` (`ATT-6724`), `3d818885` (`ATT-1734`).
  3. *Root Reason for Existing Formulation*: `SCRUM-97` polled DB reloads via 1-Hz broadcasts to refresh active cards; `ATT-8158` removed synchronous SQLite extrema writes from the 1-Hz loop (`REQ-NFR-003`) while retaining per-sensor `_allWorkouts` cloning and 1-Hz `WORKOUT_UPDATED_INTENT`.
  4. *Preservation of Core Invariants*: Preserves 1-Hz `recordLiveSample()` and paused `TIME_TOTAL_s` DB persistence (`REQ-TRK-009`), `TRACKING_FINISHED_INTENT` & `PeriodsRepository.onWorkoutFinished` (`REQ-TRK-010`, `REQ-PER-016.2`), `PeriodProjectionKey.finished` (`PeriodsRepositorySyncTest.kt:282`), active `!finished` card rendering on discrete transitions, `LegacyImportEngine` reloads, `WorkoutRepository.kt:1970-2650` untouched (`ATT-8916`), and `TrackerService.java <= 3,559` LoC.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* an active or paused workout session with `2,196` cached workouts in `WorkoutRepository._allWorkouts`, *When* `TrackerService.sampleAndWriteToDb()` executes 1-Hz ticks across changing sensor `MIN`/`MAX`/`AVG` values, *Then* `0` `updateExtremaValueInMemory` calls and `0` steady-state `WORKOUT_UPDATED_INTENT` broadcasts occur while `recordLiveSample` / `updateWorkoutTotalTime` persist normally.
  • *Given* discrete tracking lifecycle transitions (`START_NORMAL` / resume init, `TRACKING <-> PAUSED` edge, `saveLap` outside `endWorkout`, sport changes, altitude calibration, and `endWorkout`), *When* each edge occurs, *Then* `TrackerService` dispatches `WORKOUT_UPDATED_INTENT` (or `TRACKING_FINISHED_INTENT` on stop) once per transition, refreshing active card / post-workout state cleanly.
  • *Given* `!finished` updates in `WorkoutRepository.allWorkouts`, *When* `PeriodsRepository`, `AthleteProfileViewModel`, and `KnownLocationsViewModel` observe `allWorkouts`, *Then* `0` `loadFromDatabase` rebuilds, `0` cardio/load SQLite re-queries, and `0` `groupSportStartsByLocation` runs execute until a `finished = true` transition occurs.
- **Invariants**: 1-Hz `recordLiveSample()` & paused `TIME_TOTAL_s` DB persistence intact; `TRACKING_FINISHED_INTENT` finalization intact; `WorkoutSummariesViewModel` retains `!finished` cards on discrete transitions; `LegacyImportEngine` untouched; `WorkoutRepository.kt:1970-2650` untouched; `TrackerService.java <= 3,559` & `WorkoutRepository.kt <= 5,117` LoC; `0` `src/main/` test reads; `Localization Parity: N/A - no UI strings`.

### REQ-STB-021: Eliminate Bulk Import `OutOfMemoryError` via Zero-Split Lazy `Climbs.db` Deduplication, Post-Batch Refresh Deferral & Cached `DateFormat` (ATT-9018) [Verified]
- **Tests**: `TST-STB-021`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `ClimbsDatabaseManager.kt`, `LiveClimbsRepository.kt`, `ClimbDetector.kt`, `WorkoutClimbIngestionCoordinator.kt`, `WorkoutRepository.kt`, `LegacyImportEngine.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `AutoImportManager.kt`, `DevicesDatabaseManager.java`, `LastActiveDateFormatter.kt`
- **Rationale**: During bulk Strava archive import (`3,287` rows, ~201 new workouts) against a `5.5 MB` `Climbs.db`, Java heap exhausted `512 MB` (`OutOfMemoryError`, `REQ-NFR-005`) due to: (1) eager `ClimbsDatabaseManager.getAllClimbsInternal()` loading & `String.split(";")`/`split(",")` deserializing every `path_polyline` per workout; (2) per-workout `LiveClimbsRepository.refreshClimbs()` reloading `Climbs.db`, copying lists twice (`activeRouteId == null`), and retaining duplicate `List<Climb>` instances; (3) `LegacyImportEngine.recalculateStats` executing direct `reloadWorkoutData` + `refreshClusters()` + redundant `WORKOUT_UPDATED_INTENT` broadcast (double `reloadWorkoutData`) on every imported workout; and (4) `DevicesDatabaseManager.getLastActiveString()` allocating `DateFormat.getDateTimeInstance()` (`ZoneInfo.clone()`) on every `setLastActive()` call.
- **Description**:
  1. *Zero-Split Path Deserialization, Lazy `Climbs.db` Deduplication & Sublist Detachment (`REQ-STB-021.1`)*:
     - `ClimbsDatabaseManager.deserializePathPoints(str: String)` SHALL scan `;` and `,` delimiters by index without `String.split(...)` intermediate `List<String>` / regex allocations while preserving `"null"` altitude tolerance, whitespace/trailing-delimiter handling, and coordinate/altitude/distance parity.
     - `ClimbsDatabaseManager.insertClimbWithDeduplication`, `insertClimbsWithDeduplicationBatch`, and `deduplicateExistingClimbs` SHALL query lightweight metadata (`COLUMN_PATH_POLYLINE` excluded via column projection) and evaluate (a) direct endpoint proximity (`startDist <= effThreshold && endDist <= effThreshold`, resolving duplicates immediately without reading `path_polyline`), (b) heading alignment (`<= 45°`), (c) elevation-gain compatibility, and (d) conservative triangle-inequality ellipse bounding-box overlap ($\frac{1}{2}\sqrt{\max(0, L^2 - d_{se}^2)} + \text{effThreshold}$ around `[start, end]`), lazily loading and deserializing `COLUMN_PATH_POLYLINE` for both climbs ONLY when Steps (a)–(d) pass without an endpoint match (caching per pass).
     - `ClimbDetector.createClimb()` (`:189`) SHALL copy `points.subList(startIdx, peakIdx + 1).toList()` so retained `Climb` objects do not pin full-workout track point lists in memory.
  2. *`LiveClimbsRepository` Memory Deduplication & Serialized Refresh (`REQ-STB-021.2`)*:
     - `LiveClimbsRepository.refreshClimbs(activeRouteId)` SHALL skip `.copy(...)` when `resolveCategory(formula) == climb.category`, deduplicate `_allStoredClimbs` once (`ClimbDeduplicator.deduplicateForDisplay`), share the single deduplicated `List<Climb>` reference across `_allStoredClimbs` and `_allClimbs` when `activeRouteId == null` (and identically in `applyFormula()` when `activeRouteId == null`), and serialize concurrent `refreshClimbs()` calls via a `Mutex`.
  3. *Zero Duplicate `reloadWorkoutData` & Bulk-Batch Post-Import Deferral (`REQ-STB-021.3`, refining `REQ-MIG-026` & `REQ-MAP-064.1`)*:
     - `LegacyImportEngine.recalculateStats()` SHALL NOT broadcast `TrackerService.WORKOUT_UPDATED_INTENT` via `LocalBroadcastManager` after directly invoking `workoutRepo.reloadWorkoutData(workoutId)` (`app != null`), eliminating the duplicate async `reloadWorkoutData` via `WorkoutRepository.workoutUpdateReceiver` while keeping immediate single-file `reloadWorkoutData` + `refreshClusters()` parity (`TST-MIG-023`).
     - Bulk import paths (`StravaBulkExportImporter.importArchive`, `BackupRestoreViewModel.importWorkoutFilesInternal` for `uris.size > 1`, `LegacyImportEngine.bulkRecoverFromDropbox`, `LegacyImportEngine.bulkRecoverFromGoogleDrive`, `AutoImportManager.syncIncremental`) and `WorkoutRepository.backfillHistoricalClimbs()` SHALL propagate a coroutine-scoped `BulkImportBatchContext` (preserving public/internal method arities of `persistParsedWorkout`, `bulkRecoverFromDropbox`, and `bulkRecoverFromGoogleDrive`) to defer per-workout `reloadWorkoutData`, `WorkoutClusterRepository.refreshClusters()`, and `LiveClimbsRepository.refreshClimbs()` while still extracting/persisting climbs per workout via `WorkoutClimbIngestionCoordinator`.
     - Upon bulk batch completion (`importedCount > 0`), the batch owner SHALL run at most ONE post-batch reconciliation: `WorkoutRepository.loadAllWorkouts()`, `PeriodsRepository.syncPeriodsIfDiscrepancy()`, `WorkoutClusterRepository.refreshClusters()`, and — strictly if any climbs were persisted — at most ONE `LiveClimbsRepository.refreshClimbs()`.
  4. *`ThreadLocal` Cached `DateFormat` in `DevicesDatabaseManager` (`REQ-STB-021.4`)*:
     - `DevicesDatabaseManager.getLastActiveString()` SHALL delegate to a thread-local cached `DateFormat.getDateTimeInstance()` helper (`LastActiveDateFormatter`) keyed on `(Locale.getDefault(), TimeZone.getDefault())`, eliminating `ZoneInfo.clone()` churn on repeated `setLastActive()` calls while preserving 100% parsing parity with `DeviceStatusRow.kt` and `DeviceSortOrder.kt`.
  5. *Layering, Monolith LoC Caps & Governance Invariants (`REQ-STB-021.5`)*:
     - Extracted climb-ingestion delegation (`WorkoutClimbIngestionCoordinator`) MUST reside outside `ui/` and `database/` (`climbs/`) so `ArchitectureConformanceContractTest` baselines (`BASELINE_ALLOWED_UI_DB_CALLERS == 22`, `BASELINE_ALLOWED_DATABASE_UPWARD_UI_IMPORTS <= 10`, `banalservice/database/` `0` `.ui.*` imports) remain intact; `WorkoutRepository.kt` MUST remain `<= 4,973` LoC; `DevicesDatabaseManager.java` MUST remain `<= 1,671` LoC; `Climbs.db` schema v1, `SYS.2`/`SYS.3` (`REQ-PRO-131` — zero external sensor/BLE/FGS/cloud API change), and `Localization Parity: N/A - no UI strings` remain unchanged.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-021` (`REQ-STB-021.1`–`REQ-STB-021.5`), refining `REQ-MAP-064.1`, `REQ-CLM-011.1/.2/.3`, and `REQ-MIG-026`, enforcing `REQ-NFR-005` (`< 150 MB` peak heap). Targets `ClimbsDatabaseManager.kt`, `LiveClimbsRepository.kt`, `ClimbDetector.kt`, `WorkoutRepository.kt`, `LegacyImportEngine.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `AutoImportManager.kt`, and `DevicesDatabaseManager.java`.
  2. *Historical Origin & Commit Trace*: `70667799` (`ATT-909`, added direct `reloadWorkoutData` alongside `WORKOUT_UPDATED_INTENT`), `6a07fa22` (`ATT-2766`, added `extractAndPersistClimbsFromWorkout` + `refreshClimbs`), `64c23679` (`ATT-6691`), `fbcfcdeb` (`ATT-7311`, added `ClimbDeduplicator` + `deduplicateForDisplay`), `845818c2` (`getLastActiveString`).
  3. *Root Reason for Existing Formulation*: `ATT-909` kept `WORKOUT_UPDATED_INTENT` as fallback for uninstantiated `WorkoutRepository`; `ATT-2766` refreshed `LiveClimbsRepository` per workout assuming infrequent recording finishes; `ATT-7311` eagerly loaded full `Climb` objects so `ClimbDeduplicator` could inspect `pathPoints`.
  4. *Preservation of Core Invariants*: Single-file imports retain immediate `reloadWorkoutData`, `refreshClusters()`, and `refreshClimbs()` (`TST-MIG-023`, `TST-MAP-066.1`); 100m/70%/45° climb deduplication parity (including curved switchback climbs) is preserved; `Climbs.db` v1 schema and `DeviceStatusRow`/`DeviceSortOrder` timestamp parsing parity are preserved; `WorkoutRepository.kt <= 4,973` & `DevicesDatabaseManager.java <= 1,671` LoC preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a `Climbs.db` containing `> 5 MB` of `path_polyline` data, *When* `insertClimbsWithDeduplicationBatch` evaluates candidate climbs, *Then* non-overlapping climbs and endpoint-matched duplicates resolve via metadata without deserializing `path_polyline`, curved corridor candidates lazily hydrate `pathPoints` via triangle-inequality bounds, and `deserializePathPoints` parses points with `0` `String.split` calls.
  • *Given* a bulk import of `200+` workouts (Strava ZIP, multi-file/SAF, Dropbox/Drive recovery, or `AutoImportManager`), *When* workouts persist and stats recalculate, *Then* `LiveClimbsRepository.refreshClimbs()` executes at most once post-batch (only if climbs were persisted), `reloadWorkoutData` executes `0` times per workout (reconciled once via `loadAllWorkouts()`), and `LegacyImportEngine.recalculateStats` triggers `0` duplicate reloads via `WORKOUT_UPDATED_INTENT` on single-file or bulk paths.
  • *Given* sustained `200+`-workout bulk imports and repeated `setLastActive()` calls under a `512 MB` heap limit, *When* processed sequentially alongside `LiveClimbsRepository` and `DevicesDatabaseManager`, *Then* Java heap remains bounded without `OutOfMemoryError`, `getLastActiveString()` reuses cached formatters, and `WorkoutRepository.kt <= 4,973` & `DevicesDatabaseManager.java <= 1,671` LoC hold.
- **Invariants**: `Climbs.db` v1 schema unchanged; single-file `TST-MIG-023` & `TST-MAP-066.1` immediacy preserved; MockK method arities of `persistParsedWorkout`, `bulkRecoverFromDropbox`, `bulkRecoverFromGoogleDrive` preserved; `ArchitectureConformanceContractTest` layering/LoC ceilings preserved; `0` new `src/main/` test reads; `Localization Parity: N/A - no UI strings`.

### REQ-PRO-133: Evasion-Resistant Source-Text Reading Audit, Bytecode Cleanliness & `Recycle` Lint Baseline Remediation (`SWE.4` `BP2`/`BP3`, `SUP.1` `BP3`) (ATT-8199) [Verified]
- **Tests**: `TST-PRO-133`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/RepositoryServiceCleanlinessContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SystemContextContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ReleaseCiAndLintConfigContractTest.kt`, `app/lint-baseline.xml`, `app/build.gradle`, `tools/check_static_analysis_baselines.py`, `tools/test_check_static_analysis_baselines.py`
- **Rationale**: `SourceTextReadingAuditContractTest.kt:107` gated source-text detection on literal `content.contains("src/main")`, enabling tests (`RepositoryServiceCleanlinessContractTest.kt:42`, `SystemContextContractTest.kt:94`) to evade both the scanner and the `22`-guard cap via `"src" + "/main/"` concatenation. Concurrently, `app/lint-baseline.xml` retains `238` entries including `22` `Recycle` suppressions (`Cursor` leaks) across 6 files while `app/build.gradle:111` suppresses `'Range'` (ASPICE 4.0 Audit Gap #2, `ATT-8199`, refining `REQ-PRO-049`, `REQ-TRK-066`, `REQ-PRO-046.4`, `REQ-PRO-123.2`, and `REQ-BLD-002.2`):
- **Description**:
  1. *Evasion-Resistant Source-Text Reading Scanner (`REQ-PRO-133.1`, refining `REQ-PRO-049.1`)*:
     - `SourceTextReadingAuditContractTest.kt` SHALL strip comments and normalize string concatenation (`+`), Kotlin string templates (`"$dir/main"`), `listOf(...).joinToString(...)` / `arrayOf(...).joinToString(...)`, `Paths.get(...)` / `Path.of(...)` / `File(parent, child)` / `.resolve(...)`, `StringBuilder`, and raw/multiline strings (`"""..."""`), scanning for expanded read APIs (`readText`, `readLines`, `readString`, `readAllLines`, `Files.lines`, `readAllBytes`, `useLines`, `bufferedReader`, `newBufferedReader`, `FileReader`, `Scanner`, `InputStreamReader`, `FileInputStream`).
     - The detector MUST pair read invocations with resolved target paths/helpers at statement/helper scope so files that read strictly `docs/`, `tools/`, `proguard-rules.pro`, or temp-file fixtures while separately walking/checking `src/main` existence (`JavaCoreMigrationStrategyContractTest.kt:92`, `SystemArchitectureDesignContractTest.kt:241`, and ~35 non-`src/main` I/O tests) incur `0` false positives, while preserving `LEGITIMATE_GOVERNANCE_GUARDS.size == 22` (`REQ-PRO-049.2`) and `app/source-reading-baseline.txt == 105` (`REQ-PRO-049.3`).
  2. *Bytecode & Merged-Manifest Migration of Active Evasions (`REQ-PRO-133.2`, refining `REQ-TRK-066` & `REQ-PRO-049.1`)*:
     - `RepositoryServiceCleanlinessContractTest.kt` SHALL eliminate `src/main` `.readText()` source reads and verify `TrackerService`, `BANALService`, and `DeviceManager` repository decoupling and zero `*DatabaseManager`/`*DbHelper`/`Cursor`/`SQLiteDatabase` references via JVM `.class` constant-pool/bytecode & reflection inspection (`ClassLoader.getResourceAsStream("...class")` / `Class.forName`) with `0` `app/src/main/` file reads.
     - `SystemContextContractTest.kt:94-95` SHALL eliminate `"app/src/" + "main/AndroidManifest.xml"` `.readText()` reading and verify manifest FGS/permission grounding via compiled/merged manifest or `ManifestAndBuildConfigContractTest` delegation (`0` `src/main/` reads).
  3. *`Recycle` Leak Verification, Baseline Pruning & Conditional `'Range'` Check (`REQ-PRO-133.3`, refining `REQ-PRO-046.4`, `REQ-BLD-002.2`)*:
     - Stage 4 SHALL execute `:app:lintDebug` to verify `0` active `Recycle` leaks in production code (including `@CursorProvider` factory returns `DevicesDatabaseManager.java:885` and `PebbleDatabaseManager.java:83` and all `Cursor`/`TypedArray`/`VelocityTracker`/`Parcel` sites), fixing any active `Recycle` defect found, and prune all `22` `Recycle` entries from `app/lint-baseline.xml` (`238 -> <= 216`).
     - Stage 4 SHALL evaluate removing `'Range'` from `app/build.gradle:111`: if `:app:lintDebug` reports `0` active `Range` errors (or only trivial in-scope fixes), `'Range'` SHALL remain enabled with `ReleaseCiAndLintConfigContractTest.kt:135,147` updated; if legacy `Range` issues exist outside 2-SP scope, `'Range'` suppression SHALL be retained with a documented burn-down ratchet comment preserving `ReleaseCiAndLintConfigContractTest.kt:135,147`.
  4. *Monotonic Baseline Ratchet & Zero-`Recycle` Invariant (`REQ-PRO-133.4`, refining `REQ-PRO-123.2`)*:
     - `tools/check_static_analysis_baselines.py`, `tools/test_check_static_analysis_baselines.py`, and `ReleaseCiAndLintConfigContractTest.kt:239` SHALL tighten `DEFAULT_LINT_CEILING` / baseline ceiling from `238`/`239` to `<= 216` (exact post-prune count), enforce monotonic non-increasing counts against `--base-ref` in CI, and fail if any `<issue id="Recycle">` entry exists in `app/lint-baseline.xml`.
  5. *Scope Isolation & Governance Invariants (`REQ-PRO-133.5`)*:
     - Zero file overlap with Lane B (`ATT-8895`) or Lane C (`ATT-8965`); zero `SYS.2`/`SYS.3` impact (`REQ-PRO-131.4`); `Localization Parity: N/A - no UI strings`; 4 user-owned dirty `tools/` files untouched.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-133` (`REQ-PRO-133.1`–`REQ-PRO-133.5`), refining `REQ-PRO-049` (`SourceTextReadingAuditContractTest.kt`, `app/source-reading-baseline.txt`), `REQ-TRK-066` (`RepositoryServiceCleanlinessContractTest.kt`), `REQ-BLD-002.2` / `REQ-PRO-046.4` (`app/build.gradle`, `app/lint-baseline.xml`), and `REQ-PRO-123.2` (`tools/check_static_analysis_baselines.py`).
  2. *Historical Origin & Commit Trace*: `c91e62b6` (`ATT-6186`) & `88ce1d51` (`ATT-6731`) introduced `REQ-PRO-049`; `97133154` (`ATT-7525`) updated ceiling to `105`; `670b196d` (`ATT-6427`) added `RepositoryServiceCleanlinessContractTest`; `08a744c1` (`ATT-6173`) & `ATT-8169` (`REQ-PRO-123.2`) baselined `238` Lint issues.
  3. *Root Reason for Existing Formulation*: Literal `"src/main"` matching avoided scanning `docs/`/`createTempFile` tests; `'Range'` was suppressed for legacy calculation annotations (`REQ-BLD-002.2`); `app/lint-baseline.xml` predated `TryWithResourcesCursorAuditTest` cursor refactors.
  4. *Preservation of Core Invariants*: Preserves `LEGITIMATE_GOVERNANCE_GUARDS == 22`, `app/source-reading-baseline.txt == 105`, zero false positives on `docs/`/`tools/`/temp-file tests, zero `Cursor` leaks, and monotonic non-increasing `lint-baseline.xml` & `detekt-baseline.xml` ceilings.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a unit test reading production files via concatenation (`"src" + "/main/"`), string templates (`"$dir/main"`), `listOf(...).joinToString`, `Paths.get`/`Path.of`/`resolve`, multiline strings, or `StringBuilder` with any read API, *When* `SourceTextReadingAuditContractTest` executes, *Then* the evasion is detected and fails while `JavaCoreMigrationStrategyContractTest`, `SystemArchitectureDesignContractTest`, and non-`src/main` I/O tests pass with `0` false positives.
  • *Given* `RepositoryServiceCleanlinessContractTest` and `SystemContextContractTest`, *When* executed, *Then* both pass via `.class` bytecode / merged-manifest checks with `0` reads of `app/src/main/`.
  • *Given* `app/lint-baseline.xml`, `tools/check_static_analysis_baselines.py`, and `:app:lintDebug`, *When* executed, *Then* `0` `Recycle` suppressions remain, `lint-baseline.xml` count is `<= 216`, any increase or `Recycle` regression fails CI, and `'Range'` status is verified cleanly.
- **Invariants**: `LEGITIMATE_GOVERNANCE_GUARDS.size == 22`; `app/source-reading-baseline.txt == 105`; `0` live `Recycle` leaks; `lint-baseline.xml <= 216` (`0` `Recycle`); `0` `SYS.2`/`SYS.3` impact; `Localization Parity: N/A - no UI strings`; 4 dirty `tools/` files untouched.

---

### REQ-PRO-134: qa-audit Merged-Only Sampling, SUP.9 Non-Code Resolution Exemption & Plan Variant Support (ATT-9071) [Verified]
- **Tests**: `TST-PRO-134`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, `tools/test_jira_accounts.py`, `tools/test_verify_requirement_governance.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`
- **Rationale**: `qa_audit()` generated false-positive non-compliance tickets across `2026-11-18_03_Nacht` (`ATT-9052`–`ATT-9054`) and `2026-11-19_01_Früh` (`ATT-9116`–`ATT-9120`) by sampling unmerged `Final Review (Agent)` tickets post-`ATT-8207`, falling back to WIP `parent_issues`, omitting `labels` and penalizing SUP.9 non-code resolutions (`ATT-8729` `resolution-duplicate`), and rejecting `_impl_plan.md` (`ATT-8848`) (`ATT-9071`, refining `REQ-PRO-091.2`, `REQ-PRO-091.5`, `REQ-PRO-091.6`):
- **Description**:
  1. *Post-Stage-6 Merged-Only Statuses (`REQ-PRO-134.1`)*: `qa_audit()` in `tools/jira_util.py` and `tools/hoechstmass/tools/jira_util.py` SHALL restrict `completed_parents` strictly to `("final review (human)", "final review", "erledigt", "closed", "done")`, explicitly excluding `"final review (agent)"` and all WIP states (`zu erledigen`, `analysis`, `test spec`, `implementation plan`, `implementation`, `test`).
  2. *Zero WIP Fallback & Low/Zero-Merged Handling (`REQ-PRO-134.2`)*: `qa_audit()` MUST NOT fall back to unmerged WIP `parent_issues` when `len(completed_parents) < sample_size`. It SHALL compute `min_sample` and `total_tickets` from `len(completed_parents)` (`max(2, ceil(N * 0.10))` when `N >= 2`), sample `min(sample_size, len(completed_parents))` from `completed_parents`, and when `len(completed_parents) == 0` record an explicit `COMPLIANT` report stating `N/A (0 merged tickets in sprint)` without creating corrective-action tickets.
  3. *SUP.9 Non-Code Resolution Ingestion & Exemption (`REQ-PRO-134.3`)*: `qa_audit()` SHALL include `"labels"` in `fetch_all_sprint_issues()` / `fallback_fields` (and both `"labels"` and `"description"` in Höchstmaß `qa_audit()`). Tickets carrying `NON_FIX_RESOLUTION_LABELS` (`resolution-duplicate`, `resolution-rejected`, `resolution-cannot-reproduce`) SHALL have code-lifecycle checks (`Lifecycle Deliverables`, `Stage Subtask Progression`, `4-Augen Role Separation`, `Living Documentation Parity`, `Commit Hygiene`) marked `N/A (SUP.9 non-code resolution)` while verifying SUP.9 resolution metadata and `PO Approval Provenance`, raising zero code-lifecycle failures or CA tickets.
  4. *Plan Filename Variant Support (`REQ-PRO-134.4`)*: `qa_audit()` `deliv_checks["plan"]` (root + Höchstmaß) SHALL accept both `docs/engineering/plans/<KEY>_plan.md` and `docs/engineering/plans/<KEY>_impl_plan.md` while keeping Stage 3 guidance canonical on `<KEY>_plan.md`.
  5. *Governance Verifier Compatibility & Offline Mocking (`REQ-PRO-134.5`)*: `_validate_single_qa_audit()` in `tools/verify_requirement_governance.py` and `tools/hoechstmass/tools/verify_requirement_governance.py` SHALL accept valid `N/A (0 merged tickets in sprint)` and `< 2` merged-ticket audit reports when `total_merged < 2`, while strictly enforcing `>= max(2, ceil(0.10 * N))` whenever `N >= 2`. All new unit tests MUST mock Jira HTTP calls offline (`Rule 5`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-091.2/.5/.6` (`tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`), aligning with `REQ-PRO-121.2` (`NON_FIX_RESOLUTION_LABELS`) and `REQ-PRO-125` (`ATT-8207`).
  2. *Historical Origin & Commit Trace*: `ATT-6154` (`824b1322`), `ATT-7101` (`f6ef21f2`), `ATT-8152` (`f3e42aa0`), `ATT-8559` (`b1329131`), `ATT-8207` (`3b390f63`).
  3. *Root Reason for Existing Formulation*: Prior to `ATT-8207`, `Final Review (Agent)` tickets had already been merged to `sprint/<SPRINT>`, `parent_issues` fallback avoided empty reports before SUP.9 non-code resolutions (`ATT-8165`), and only `_plan.md` was checked.
  4. *Preservation of Core Invariants*: Preserves `>= max(2, ceil(0.10 * N))` sampling for `N >= 2`, `agent2`/`qa` independence (`REQ-PRO-091.1`), fail-loud CA creation (`REQ-PRO-118.2`), `REQ-PRO-016` human gate, and zero live Jira HTTP calls in tests (`Rule 5`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* 3 `Final Review (Human)` tickets and 1 `Final Review (Agent)` ticket, *When* `qa-audit` runs, *Then* only `Final Review (Human)` tickets are eligible for sampling.
  • *Given* 1 `Final Review (Human)` ticket and 2 `Implementation` WIP tickets (or 0 merged tickets), *When* `qa-audit` runs, *Then* only the 1 merged ticket is sampled (or `N/A (0 merged tickets in sprint)` COMPLIANT report is emitted) with zero WIP remediation tickets, and `--check-qa-audits` passes.
  • *Given* a merged ticket labeled `resolution-duplicate`, `resolution-rejected`, or `resolution-cannot-reproduce` with 0 commits/subtasks, *When* `qa-audit` runs, *Then* `labels` is fetched, code checks record `N/A (SUP.9 non-code resolution)`, and zero CA tickets are created.
  • *Given* merged tickets with `<KEY>_plan.md` or `<KEY>_impl_plan.md`, *When* `qa-audit` runs Lifecycle Deliverables, *Then* both pass.
- **Invariants**: Zero `app/src/main/` edits; `Localization Parity: N/A - Python tooling only`; offline Jira HTTP mocking (`Rule 5`); 4 dirty `tools/` files untouched.

---

### REQ-PRO-135: Weekly & Pre-Release Serial Multi-OS and 9-Language Emulator UI Verification Sweep (ATT-8222, ATT-9319, ATT-9743, ATT-10130) [Verified]
- **Tests**: `TST-PRO-135`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Implementation**: `tools/agent_emulator.py`, `tools/run_multi_os_emulator_sweep.py`, `tools/auto_gate.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `app/src/androidTest/`, `app/src/test/java/com/atrainingtracker/trainingtracker/Api26To30PermissionBoundaryMatrixTest.kt`, `docs/management/qa_plan.md`, `docs/management/cm_plan.md`, `.agents/skills/release-manager/SKILL.md`
- **Rationale**: Manual verification relies primarily on a single physical Pixel 10 while `compileSdk`/`targetSdk` is `37` (`minSdk 26`) across 9 supported locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`), risking late OS-version regressions and locale layout/format defects prior to major releases (`ATT-8222`, refined in `ATT-9319`, `ATT-9743`, and `ATT-10130` for C49-11 remediation, complementing `REQ-TST-004` and `REQ-PRO-095`):
- **Description**:
  1. *Serial Multi-OS + 9-Language + Multi-Screen/Dark-Mode Emulator Sweep Runner & Pre-Test Hygiene (`REQ-PRO-135.1`, tools/agent_emulator.py, tools/run_multi_os_emulator_sweep.py)*: The stdlib-only CLI runner SHALL dynamically discover installed AVDs (`>= 3` API levels, overridable via `--avds`), boot strictly `1` AVD at a time via `tools/agent_emulator.py` helpers, install `--apk` (`com.atrainingtracker.debug`) and `--test-apk` (`androidTest` APK) with fail-closed `adb install` exit-code checking, execute emulator-only pre-test hygiene (`prepare_emulator_pre_test_hygiene()`: clearing stale app data via `pm clear` + re-granting `CORE_PERMISSIONS` and dismissing OS-level ANR dialogs such as `com.google.android.apps.nexuslauncher`), inject mock GPS (`adb emu geo fix`), switch locales via API-aware `set_app_locale()` (API >= 33: `cmd locale set-app-locales` + `get-app-locales` verification; API < 33: verify `adb root` + `wait-for-device` + `adb shell id` containing `uid=0` failing transparently on non-rootable/Play Store API < 33 images, apply `setprop persist.sys.locale` + `settings put system system_locales`, restart runtime `stop`/`start` + wait for `sys.boot_completed == 1` when locale differs, and `am force-stop <package>`), validate `am instrument` fail-closed (`returncode == 0`, `OK (` present, and zero `FAILURES!!!`/`INSTRUMENTATION_FAILED`/`INSTRUMENTATION_ABORTED`), bring active App UI cleanly to foreground via `am start -W -n <package>/<activity>` after `ActivityScenario` teardown before capturing non-empty PNG `screencap` + non-empty, non-launcher `uiautomator dump` XML (rejecting launcher packages like `nexuslauncher`/`launcher3` and empty dumps), execute a fail-closed multi-screen / scrolled-card / dark-mode sweep (`build_multi_screen_sweep_plan()`, `>= 28` total states across Start, Drawer, `Workouts`, `Periods` HRV, `Fitness & Physiology` -> `Measure Morning HRV` CTA, and collapsible `Settings` -> `Expert Settings`/`Display`/`Training Zones` using real localized `en`/`de`/`pl`/`ja` labels), scan `logcat` (`FATAL EXCEPTION`, `ANR`, `StrictMode`, `IllegalFormat*`) and XML bounds, and guarantee clean `adb emu kill` shutdown in `finally`. During the Weekly 9-Language Emulator Sweep Protocol (`ATT-9743`), scrollable screens (`MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc.) SHALL be explicitly scrolled when inspecting stress locales (`de`, `pl`, `es`, `fr`, `pt`) so below-the-fold chip/button rows and mid-word orphan breaks (e.g., `"Ruheta / g"`, `ATT-9741`) are never missed.
  2. *Strict Physical-Device Isolation Guard (`REQ-PRO-135.2`, tools/run_multi_os_emulator_sweep.py)*: The sweep runner MUST enforce `REQ-TST-004` device-policy separation by accepting `emulator-*` serials exclusively and aborting before executing any ADB mutation if a non-emulator physical serial is encountered.
  3. *Sweep Evidence Archive & Registry Governance (`REQ-PRO-135.3`, docs/engineering/emulator_sweeps/, tools/verify_requirement_governance.py, docs/management/cm_plan.md)*: Completed sweeps SHALL archive structured markdown reports (`YYYY-MM-DD_sweep.md`) and screenshots under `docs/engineering/emulator_sweeps/`, registered in `cm_plan.md` and permitted in `ALLOWED_ENGINEERING_ENTRIES`.
  4. *Weekly Backlog Cadence & Pre-Release Gate (`REQ-PRO-135.4`, tools/jira_util.py, docs/management/qa_plan.md, .agents/skills/release-manager/SKILL.md, ATT-9567, ATT-10089, ATT-10130)*: `tools/jira_util.py` SHALL implement `is_weekly_emulator_sweep_overdue()` (`days_threshold=5`, `>= 5 days` since latest sweep with new `develop` commits) and `ensure_weekly_emulator_sweep_ticket()` (evaluating overdue first, then deduplicating open Jira tickets under `ATT-232`, `add_to_sprint=False`, `rank_top=True`), integrated into `ensure_weekly_reviews()`, documented in `qa_plan.md` §7, and enforced (`< 5 days`) prior to release branch cutting in `release-manager/SKILL.md`, with execution protocol explicitly requiring pre-test hygiene, `>= 28`-state multi-screen/dark-mode sweep, API 26–30 boundary check, and `auto_gate.py --write-bundle --android-test-results-dir app/build/outputs/androidTest-results/connected` evidence hashing.
  5. *Instrumented Click-Through, Offline Mocks & Emulator Smoke Verification (`REQ-PRO-135.5`, app/src/androidTest/, tools/test_*.py)*: An `app/src/androidTest/` UI navigation click-through test SHALL compile cleanly via `:app:compileDebugAndroidTestKotlin` without `app/src/main/` modifications; Python unit tests MUST mock ADB/emulator/Jira subprocesses and HTTP calls offline (`Rule 5`, covering `--test-apk`, failed `am instrument`/`adb install`, launcher/empty XML rejection, and API >= 33 vs API < 33 locale switching); and a live smoke run strictly on `emulator-5554` (`REQ-TST-004`) SHALL verify real App-UI screenshots and instrumentation evaluation.
  6. *API 26–30 (`minSdk 26`) AVD Inspection & Robolectric Permission/Runtime Boundary Matrix (`REQ-PRO-135.6`, tools/agent_emulator.py, app/src/test/)*: `tools/agent_emulator.py` (`inspect_api_26_30_coverage()`, CLI `check-api26-30`) SHALL inspect installed AVDs and SDK system images for Android 8–11 (`API 26–30`) coverage and pair with a deterministic offline Robolectric boundary matrix (`Api26To30PermissionBoundaryMatrixTest`) exercising API `26, 28, 30` vs API `31, 34` permission/runtime boundaries (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `POST_NOTIFICATIONS`, `ACCESS_BACKGROUND_LOCATION`) in every weekly sweep.
  7. *Hashed `connectedDebugAndroidTest` JUnit Evidence Ingestion (`REQ-PRO-135.7`, tools/auto_gate.py, tools/verify_requirement_governance.py)*: `tools/auto_gate.py --write-bundle` SHALL ingest and SHA-256 hash `app/build/outputs/androidTest-results/connected/**/*.xml` (via explicit `--android-test-results-dir` or post-`HEAD` fresh discovery when present) into `android_test_junit_summary.json` and unified `junit_summary.json` + `evidence_summary.json` + `manifest.json` (verified by `verify_requirement_governance.py`), ignoring pre-`HEAD` XMLs from earlier tickets, failing closed on any failed/errored connected test, and leaving normal JVM-only ticket bundles unchanged when no connected results exist.
- **Requirement Archaeology & Chesterton's Fence Audit**: (1) *Target*: `REQ-PRO-135` (`REQ-PRO-135.1`–`.5`, `ATT-8222` `e11a8123`, `ATT-9319`, `ATT-9743`, `ATT-10089`, `ATT-10130` `C49-11`); (2) *Root Reason*: prior mocks returned empty `stdout`/`rc=0` without modeling multi-screen/dark-mode state traversal, API 26–30 boundaries, or `connectedDebugAndroidTest` XML ingestion; (3) *Preserved Invariants*: Python 3 stdlib-only (`TST-PRO-005.6`), `REQ-TST-004` `emulator-*`-only serial guard (`66020DLCR002FL` unreachable), single-AVD serial execution + `finally` `adb emu kill`, zero `app/src/main/` edits, normal JVM-only bundle format, and 100% offline unit tests (`Rule 5`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `>= 3` AVDs, `9` locales (`en..pt`), and multi-screen/scrolled/dark-mode sweep (`>= 28` states across Start, Drawer, HRV, Morning HRV, Settings, Display, Zones, scrolled cards, Dark mode), *When* `run_sweep()` / `prepare_emulator_pre_test_hygiene()` run, *Then* stale data & OS ANRs clear on `emulator-*` only, APKs install, `am instrument` + `am start -W` + `uiautomator dump` + PNG `screencap` pass, and `finally` kills emulator (physical serials raise `RuntimeError`).
  • *Given* API < 33 emulator (`sdk=31`) & Robolectric matrix (`26, 28, 30` vs `31, 34`), *When* `set_app_locale()`, `inspect_api_26_30_coverage()`, and `Api26To30PermissionBoundaryMatrixTest` run, *Then* API < 33 uses `adb root` + `persist.sys.locale`, API 26–30 gaps surface, and `minSdk 26` permission boundaries (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN`, `POST_NOTIFICATIONS`, `ACCESS_BACKGROUND_LOCATION`) pass.
  • *Given* `app/build/outputs/androidTest-results/connected/**/*.xml` (or `--android-test-results-dir`) vs JVM-only bundles without connected XMLs, *When* `tools/auto_gate.py --write-bundle` runs, *Then* connected XMLs are SHA-256 hashed into `junit_summary.json` / `android_test_junit_summary.json` and `manifest.json` (`verify_requirement_governance.py` PASS), while JVM-only bundles stay unchanged.
- **Invariants**: Zero `app/src/main/` edits; `REQ-TST-004` physical device `66020DLCR002FL` strictly unreachable; Python 3 stdlib only (`TST-PRO-005.6`); `100%` offline mocked unit tests (`Rule 5`); `Localization Parity: N/A - no UI strings`.

### REQ-STB-023: Bounded Heap Footprint & Drop-Oldest Backpressure During Dual Polar Live-IMU and ATT Fused Tracking (`ATT-9343`) [Verified]
- **Tests**: `TST-STB-023`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `SpeedAndLocationDevice_ATTFused.kt`, `UnicycleOdometryEkf.kt`, `PolarOfflineGattCoordinator.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarRawTelemetryRecorder.kt`, `RawTelemetryRow.kt`
- **Description**: The live tracking, ATT Fused odometry, and dual Polar Live-IMU streaming pipelines SHALL maintain a strictly bounded steady-state heap footprint across 60+ minute sessions by disabling live EKF snapshot retention (`recordSnapshots = false`), bounding snapshot-enabled EKF history (`MAX_SNAPSHOTS = 4096`), throttling gyro `setLastActive()` DB writes (`>= 5,000 ms`), clearing Polar SDK's default `BleLogger` hex formatter (`BleLogger.setLoggerInterface(null)`), enforcing explicit `BufferOverflow.DROP_OLDEST` backpressure on PMD flow collection (`capacity = 64`) and `PolarRawTelemetryRecorder` (`capacity = 8192` with `onUndeliveredElement` dropped-frame accounting), eliminating per-row `String.format` CSV allocations via `RawTelemetryRow.appendCsvLine(StringBuilder)`, and cancelling `PolarRawTelemetryRecorder`'s `CoroutineScope` in `stop()`.
- **Rationale**: During dual Polar Live-IMU streaming (`200 Hz` H10 ACC + `52 Hz` Verity ACC/GYRO/PPI + `PolarRawTelemetryRecorder`), the process exhausted the `512 MB` ART Java heap (`OutOfMemoryError`, `<1%` free after GC, `REQ-NFR-005`) at `15 min 17 s` inside `BleLogger.byteArrayToHex` -> `Arrays.copyOf` (`binder:24751_7`). Forensic investigation (`ATT-9343_analysis.md`) proved: (1) live `SpeedAndLocationDevice_ATTFused` constructs `UnicycleOdometryEkf()` with `recordSnapshots = true` and zero production readers, retaining `~1.2–1.35 KB` per `50–400 Hz` gyro/GNSS step indefinitely in unbounded `snapshotList` while also executing `DevicesDatabaseManager.setLastActive()` SQLite `UPDATE` at `50–400 Hz`; (2) `polar-ble-sdk:8.6.0` `BDBleApiImpl` unconditionally registers `BDBleApiImpl$1` with `BleLogger.setLoggerInterface(...)` even when `logger == null`, creating `~850 KB/s` Binder-thread hex `String.format`/`Arrays.copyOf` churn under global `BleLogger.mutex`; and (3) `PolarPmdStreamCoordinator`/`PolarRawTelemetryRecorder` lacked explicit `DROP_OLDEST` backpressure, `onUndeliveredElement` drop accounting, allocation-free CSV formatting, and `scope.cancel()` on `stop()`:
  1. *Zero Live EKF Snapshot Retention, Bounded `UnicycleOdometryEkf` Ring & Throttled `setLastActive()` (`REQ-STB-023.1`)*: `SpeedAndLocationDevice_ATTFused` SHALL instantiate `UnicycleOdometryEkf(recordSnapshots = false)` and throttle `processWorldYawStep()` `setLastActive()` DB updates to `>= 5,000 ms` while staying `<= 1,500` LoC. `UnicycleOdometryEkf` MUST preserve its `@JvmOverloads` constructor (`recordSnapshots: Boolean = true`) while capping `snapshotList` to a bounded `DROP_OLDEST` ring (`MAX_SNAPSHOTS = 4096`).
  2. *Disable Polar SDK Default `BleLogger` Hex Churn (`REQ-STB-023.2`)*: `PolarOfflineGattCoordinator.acquirePolarApi()` SHALL clear `BleLogger.setLoggerInterface(null)` (via testable hook defaulting to `BleLogger.setLoggerInterface(null)`) immediately upon constructing a new shared `PolarBleApi` singleton when no external logger is attached, short-circuiting `BleLogger.d_hex()` before `byteArrayToHex()`.
  3. *Explicit `DROP_OLDEST` Backpressure & `onUndeliveredElement` Drop Accounting (`REQ-STB-023.3`)*: `PolarPmdStreamCoordinator` SHALL buffer Polar SDK stream flows via `.buffer(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)` keeping `PolarOnlineStreamingBridge.kt <= 1,500` LoC and preserving all public signatures (`InterfaceSignatureDriftContractTest.kt:79`). `PolarRawTelemetryRecorder` SHALL use `Channel<RawTelemetryRow>(capacity = CHANNEL_CAPACITY, onBufferOverflow = BufferOverflow.DROP_OLDEST, onUndeliveredElement = { droppedFrameCount.incrementAndGet() })` exposing `getDroppedFrameCount(): Long`.
  4. *Zero-`String.format` Sidecar CSV Formatting & Coroutine Scope Teardown (`REQ-STB-023.4`)*: `RawTelemetryRow` SHALL provide `appendCsvLine(sb: StringBuilder)` matching `REQ-SET-117.2` byte-for-byte without `String.format` / `Formatter` allocations, reused via one `StringBuilder` in `PolarRawTelemetryRecorder`'s IO drain loop, and `PolarRawTelemetryRecorder.stop()` SHALL cancel its private `CoroutineScope` after `writeJob?.join()` completes while preserving empty-session discard (`REQ-SET-117.1`).
  5. *60-Min Bounded-Heap Stress Verification & Contracts (`REQ-STB-023.5`)*: Automated `>= 60 min` dual Polar (`200 Hz` H10 + `52 Hz` Verity ACC/GYRO + PPI + `PolarRawTelemetryRecorder`) and `50 Hz` `SpeedAndLocationDevice_ATTFused` stress tests MUST verify flat bounded retention, `SpeedAndLocationDevice_ATTFused.kt <= 1,500` LoC, `PolarOnlineStreamingBridge.kt <= 1,500` LoC, `InterfaceSignatureDriftContractTest` PASS, and `0` `src/main/` source reads (`REQ-PRO-049`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-023` (`REQ-STB-023.1`–`REQ-STB-023.5`), refining `REQ-NFR-005`, `REQ-FIL-007` (`ATT-131`), `REQ-SET-112` (`ATT-8016`), `REQ-SET-117` (`ATT-8019`), `REQ-SET-118` (`ATT-8690`), and `REQ-CON-053` (`ATT-9161`).
  2. *Historical Origin & Commit Trace*: `7d2836ef` (`ATT-7751`), `14935efb` (`ATT-8880`), `e8735fcb` (`ATT-8019`), `34b78941` (`ATT-8690`), `104a028f` (`ATT-9161`), `ed05d679` (`ATT-9175`).
  3. *Root Reason for Existing Formulation*: `UnicycleOdometryEkf` defaulted `recordSnapshots = true` for unit tests; `PolarOfflineGattCoordinator` assumed SDK hex logging was inactive without `setApiLogger`; `PolarRawTelemetryRecorder` used default `SUSPEND` `Channel(8192)` with `trySend`.
  4. *Preservation of Core Invariants*: Preserves `UnicycleOdometryEkf` `@JvmOverloads` & small-run `getSnapshots()`, `.polar_raw.csv.gz` schema/precision/empty-discard, `PolarOfflineGattCoordinator` ref-counting & `ATT-9175` yield, `ATT-9161` PMD recovery, `ATT-9176` PPI isolation, and `<= 1,500` LoC monolith ceilings.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `SpeedAndLocationDevice_ATTFused` processing `60 min` of `50 Hz` gyro + `1 Hz` GNSS updates (`180,000` predicts), *When* complete, *Then* `ekf.getSnapshots()` is empty (`0`), `setLastActive()` is throttled (`>= 5 s`), and an explicit `UnicycleOdometryEkf(recordSnapshots = true)` caps `getSnapshots().size <= 4096`.
  • *Given* `PolarOfflineGattCoordinator.acquirePolarApi()` creating a new singleton, *When* acquired, *Then* `BleLogger.setLoggerInterface(null)` is invoked so `BleLogger.d_hex()` short-circuits before `byteArrayToHex()`.
  • *Given* `PolarRawTelemetryRecorder` and `PolarPmdStreamCoordinator` under consumer saturation (`> 8,192` / `> 64` bursts), *When* flooded, *Then* `DROP_OLDEST` retains newest frames, `onUndeliveredElement` reports exact `getDroppedFrameCount()`, CSV formatting matches `REQ-SET-117.2` byte-for-byte, `stop()` cancels `scope`, and `60 min` dual-Polar stress retains flat bounded heap.
- **Invariants**: `UnicycleOdometryEkf` `@JvmOverloads` preserved; `PolarOnlineStreamingBridge` public signatures unchanged (`InterfaceSignatureDriftContractTest`); `SpeedAndLocationDevice_ATTFused.kt <= 1,500` & `PolarOnlineStreamingBridge.kt <= 1,500` LoC; `Localization Parity: N/A - no UI strings`.

---

### REQ-STB-022: Headless Debug-Only Heap Watchdog & Periodic Pixel 10 Heap Hygiene (ATT-9352) [Verified]
- **Tests**: `TST-STB-022`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Implementation**: `DebugHeapWatchdog.kt`, `TrackerService.java`, `app/src/main/res/xml/data_extraction_rules.xml`, `app/src/main/res/xml/full_backup_content.xml`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`
- **Rationale**: Long outdoor endurance recordings in `com.atrainingtracker.debug` lack passive Java/native heap telemetry and automatic pre-OOM `.hprof` capture, and sprint ceremonies lack a standard ADB inspection/triage/cleanup workflow (`ATT-9352`, Epic `ATT-2466`):
- **Description**:
  1. *Release-Build Zero-Overhead & Headless Invariant (`REQ-STB-022.1`, DebugHeapWatchdog.kt, TrackerService.java)*: When `BuildConfig.DEBUG == false`, the watchdog MUST NOT start, allocate background threads, register hooks, or write files, incurring zero runtime overhead. Even in debug builds, the feature SHALL remain completely headless with zero UI screens, notifications, banners, or `strings*.xml` entries.
  2. *Periodic Heap Telemetry CSV & Retention (`REQ-STB-022.2`, DebugHeapWatchdog.kt, TrackerService.java)*: During active `BuildConfig.DEBUG` tracking, `DebugHeapWatchdog` SHALL sample off the UI thread and off `mDbExecutor`/`mScheduler` every `30 s` on a dedicated background executor and append to `files/debug_heap/<fileBaseName>.heap.csv` columns `timestamp`, `elapsedSec`, `javaUsedMb`, `javaMaxMb`, `javaPct`, `nativeAllocatedMb`, `activeSensorCount`. `files/debug_heap/` MUST auto-prune oldest `.heap.csv` files beyond `20` sessions. `TrackerService.java` hook additions MUST keep `TrackerService.java <= 3,559` LoC (`ArchitectureConformanceContractTest`).
  3. *One-Shot Automatic `.hprof` Capture & Safety Guards (`REQ-STB-022.3`, DebugHeapWatchdog.kt)*: When `javaUsed / javaMax >= 0.70` across `2` consecutive `30 s` samples, `DebugHeapWatchdog` SHALL capture at most `1` `.hprof` dump per workout session (including across `RESUME_SERVICE_RECREATION` restarts for the same `<fileBaseName>`) via `Debug.dumpHprofData()` to `files/debug_hprof/<fileBaseName>_<usedMb>MB.hprof`, ONLY if internal storage usable space is `>= 1 GB` (`1_073_741_824` bytes). All watchdog I/O, dumping, and pruning MUST be wrapped in `try/catch (Throwable)` so failures never destabilize workout tracking, and `files/debug_hprof/` MUST auto-prune beyond the `2` most recent `.hprof` files.
  4. *Backup Exclusions & Periodic Pixel 10 Hygiene (`REQ-STB-022.4`, data_extraction_rules.xml, full_backup_content.xml, aspice_governance.md, sprint-planner/SKILL.md)*: Both `data_extraction_rules.xml` (`cloud-backup` & `device-transfer`) and `full_backup_content.xml` SHALL exclude `domain="file"` `debug_heap` and `debug_hprof` (while `.attbackup` via `BackupManager.kt` already excludes `files/`). `.agents/rules/aspice_governance.md` and `.agents/skills/sprint-planner/SKILL.md` SHALL add a periodic device-hygiene check (Ceremony 1 / connected Pixel 10 `66020DLCR002FL`) instructing agents to inspect `files/debug_hprof/` and `files/debug_heap/` on `com.atrainingtracker.debug`, pull & analyze anomalies, file a structured backlog Bug under `ATT-235` (stopping per `Rule 5.1`), and delete processed files (`run-as com.atrainingtracker.debug rm ...`) while optionally pruning healthy `.heap.csv` logs.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-022` (`REQ-STB-022.1`–`REQ-STB-022.4`); aligns operationally with `REQ-TST-004` (`Rule 7.6`, `Rule 2.2`). Targets `DebugHeapWatchdog.kt`, `TrackerService.java`, backup XML rules, `.agents/rules/aspice_governance.md`, and `.agents/skills/sprint-planner/SKILL.md`.
  2. *Historical Origin & Commit Trace*: `REQ-TST-004` (`ATT-6506`) isolated `66020DLCR002FL` from Phase 2 autonomous runs; `Rule 2.7` (`ATT-8164`/`ATT-8223`) limits `.agents/` edits to PO-approved tickets (`ATT-9352`); `BackupRulesXmlValidationTest` (`ATT-4023`) protects backup XML rules.
  3. *Root Reason for Existing Formulation*: `Rule 7.6` prevents disrupting PO field workouts during Phase 2; `ATT-9352` authorizes Ceremony 1 / connected-Pixel-10 read-triage-delete hygiene strictly for `files/debug_heap/` & `files/debug_hprof/`.
  4. *Preservation of Core Invariants*: Preserves `TrackerService.java <= 3,559` LoC, `Rule 7.6` emulator-only Phase 2 testing, `auth_credentials_prefs.xml` backup exclusions, `Rule 5.1` stop-on-bug-creation, and release zero-overhead no-op.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `BuildConfig.DEBUG == true` and active tracking, *When* tracking runs for 5+ minutes, *Then* `files/debug_heap/<fileBaseName>.heap.csv` records 30 s Java/native heap & sensor count rows off the UI/`mDbExecutor`/`mScheduler` threads with zero UI/notifications and retains at most 20 logs.
  • *Given* `javaUsed / javaMax >= 0.70` across 2 consecutive checks and `>= 1 GB` free disk space, *When* the threshold triggers, *Then* exactly 1 `.hprof` dump per workout session writes to `files/debug_hprof/`, at most 2 dumps are retained, exceptions never disrupt tracking, and `data_extraction_rules.xml`/`full_backup_content.xml` exclude `debug_heap` & `debug_hprof`.
  • *Given* `BuildConfig.DEBUG == false`, *When* tracking runs, *Then* the watchdog does not start, writes no files, and incurs zero overhead.
  • *Given* `.agents/rules/aspice_governance.md` and `.agents/skills/sprint-planner/SKILL.md`, *When* executed with Pixel 10 attached, *Then* agents inspect `files/debug_hprof/` & `files/debug_heap/`, file an `ATT-235` Bug on anomaly, and delete processed files via `run-as com.atrainingtracker.debug rm`.
- **Invariants**: `TrackerService.java <= 3,559` LoC; `auth_credentials_prefs.xml` exclusions preserved; `Rule 7.6` emulator-only Phase 2 build/test preserved; `Localization Parity: N/A - no UI strings`.

---

### REQ-STB-024: Immediate `PebbleService` Exit When `appMessages` Unsupported & Clean `PebbleView.db` Connection Closure (ATT-9244) [Verified]
- **Tests**: `TST-STB-024`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `PebbleService.java`, `PebbleDatabaseManager.java`
- **Rationale**: On Pixel 10 (`com.atrainingtracker.debug`), `PebbleService` started despite `PebbleKit.areAppMessagesSupported(this) == false` (`com.getpebble.android.provider` absent), remained alive as `START_STICKY` running the 1-Hz `mUpdatePebbleReceiver` loop for the entire ride, and leaked 4 `SQLiteConnection` objects on `PebbleView.db` because `updateSensorTypeList()` opened unclosed `new PebbleDbHelper(this)` instances and `PebbleDatabaseManager` lacked `close()` lifecycle management (`ATT-9244`, Epic `ATT-235`).
- **Description**:
  1. *Immediate Unsupported-Host Exit & Early Lifecycle Guard (`REQ-STB-024.1`, `PebbleService.java`)*:
     - `PebbleService` SHALL evaluate an injectable/testable `isAppMessagesSupported()` predicate delegating to `PebbleKit.areAppMessagesSupported(this)` before binding `BANALService`, registering base receivers (including `mUpdatePebbleReceiver`), or opening `PebbleView.db`.
     - When `isAppMessagesSupported()` returns `false` in `onCreate()`, `PebbleService` SHALL skip `bindService(...)` and receiver registration and invoke `stopSelf()`. Because Android still delivers `onStartCommand()` after `onCreate()` calls `stopSelf()`, `onStartCommand()` SHALL re-check `isAppMessagesSupported()` before invoking `PebbleDatabaseManager` or `startPebbleWatchApp()`, call `stopSelf(startId)`, and return `Service.START_NOT_STICKY`.
     - If `isAppMessagesSupported()` returns `false` inside `startPebbleWatchApp()`, `PebbleService` SHALL invoke `stopSelf()` and return immediately before calling `updateSensorTypeList()` or `PebbleKit.startAppOnPebble(...)`.
  2. *Guarded `onDestroy()` Teardown & `mReceiversRegistered` Reset (`REQ-STB-024.2`, `PebbleService.java`)*:
     - `PebbleService` SHALL track `mIsBanalBound` and `mBaseReceiversRegistered` so `onDestroy()` invokes `unbindService(mBanalConnection)` strictly when `mIsBanalBound` is `true` (preventing `IllegalArgumentException: Service not registered`) and unregisters base receivers strictly via `LifecycleUtils.safeUnregisterReceiver(...)` when registered (`REQ-STB-016`).
     - `stopPebbleWatchApp()` SHALL invoke `PebbleKit.closeAppOnPebble(...)` and unregister PebbleKit receivers strictly when `mReceiversRegistered` is `true`, and SHALL reset `mReceiversRegistered = false`.
  3. *Singleton `PebbleView.db` Access & Clean Connection Closure (`REQ-STB-024.3`, `PebbleService.java`, `PebbleDatabaseManager.java`)*:
     - `PebbleService.updateSensorTypeList()` SHALL delegate to `PebbleDatabaseManager.getInstance(this).getSensorTypeList(mViewId)` instead of instantiating raw `new PebbleDbHelper(this)` connections, while preserving `mRows` updates (`mRows = mSensorTypeList.size()`).
     - `PebbleDatabaseManager` SHALL maintain a synchronized `getDatabase()` helper checking `mDatabase != null && mDatabase.isOpen()` with transparent reopen (`TrackingViewsDatabaseManager.getDatabase()` pattern) and expose synchronized `close()` and static `closeIfInitialized()` methods closing `mDatabase` and `cPebbleDbHelper` cleanly; `PebbleService.onDestroy()` SHALL invoke `PebbleDatabaseManager.closeIfInitialized()` so zero `SQLiteConnectionPool` leak warnings occur while `ConfigPebbleViewsActivity`/`ConfigPebbleViewFragment` transparently reopen on subsequent access.
  4. *Scope, Compatibility & Governance Invariants (`REQ-STB-024.4`)*:
     - When `isAppMessagesSupported()` is `true`, `REQ-WEA-001` (`START_STICKY`, all 8 base receivers, PebbleKit handlers, `BANALService` binding) MUST remain intact; `TrainingApplication.java` MUST remain untouched (`<= 2,135` LoC ceiling); zero `SYS.2`/`SYS.3` external interface impact (`REQ-PRO-131.4`); `Localization Parity: N/A - no UI strings`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-024` (`REQ-STB-024.1`–`REQ-STB-024.4`) under Epic `ATT-235`, complementing `REQ-WEA-001` (`PebbleService.java`), `REQ-STB-016` (`LifecycleUtils`), and `REQ-DAT-043` (`TryWithResourcesCursorAuditTest`).
  2. *Historical Origin & Commit Trace*: `d5a3d1bb` (`ATT-8145`), `cef6aefe` (`ATT-3563`), `b46920f6` (`ATT-3550`), `fc78e971`.
  3. *Root Reason for Existing Formulation*: Legacy `PebbleService` left `// TODO: close this service` (`L431`) and bypassed `PebbleDatabaseManager.getSensorTypeList()` with raw `new PebbleDbHelper(this)`, while PO kept Pebble support intact for future revival (`ATT-40`, `ATT-7910` cancelled).
  4. *Preservation of Core Invariants*: Supported Pebble live metrics (`REQ-WEA-001`), `ConfigPebbleViews*` editing via transparent DB reopen, `TrainingApplication.java <= 2,135` LoC, and `LifecycleUtils` / `try (Cursor)` invariants remain preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a host without Pebble (`isAppMessagesSupported() == false`), *When* `PebbleService.onCreate()` and `onStartCommand()` execute followed by `onDestroy()`, *Then* `stopSelf()` is invoked, `onStartCommand()` returns `START_NOT_STICKY`, `bindService` / receivers / `PebbleView.db` are never opened, and `onDestroy()` exits without `IllegalArgumentException`.
  • *Given* a host with Pebble (`isAppMessagesSupported() == true`), *When* `PebbleService` starts, calls `updateSensorTypeList()`, and stops, *Then* `onStartCommand()` returns `START_STICKY`, `mSensorTypeList` & `mRows` populate via `PebbleDatabaseManager.getSensorTypeList(mViewId)` without raw `PebbleDbHelper` leaks, `stopPebbleWatchApp()` resets `mReceiversRegistered = false`, and `onDestroy()` unbinds/unregisters and invokes `PebbleDatabaseManager.closeIfInitialized()`.
  • *Given* `PebbleDatabaseManager` closed via `close()` / `closeIfInitialized()`, *When* `ConfigPebbleViews*` or a test subsequently queries `getSensorTypeList()` / `getName()`, *Then* `getDatabase()` reopens `PebbleView.db` cleanly without `IllegalStateException` and `close()` leaves zero open handles.
- **Invariants**: `REQ-WEA-001` supported-Pebble behavior intact; `TrainingApplication.java <= 2,135` LoC untouched; `PebbleServiceBuildIn.java` & `DatabaseSchemaRegistry.kt` untouched; `0` `SYS.2`/`SYS.3` impact; `Localization Parity: N/A - no UI strings`.


### REQ-STB-025: Mid-Workout Crash-Recovery Data Integrity for Lap Numbering, Polar Raw Sidecar `.tmp` Salvage, and Barometer Reset Continuity (`ATT-9344`) [Verified]
- **Tests**: `TST-STB-025`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `MyAccumulatorSensor.java`, `WorkoutRepository.kt`, `TrackerService.java`, `BANALService.java`, `PolarRawSidecarRecovery.kt`, `PolarRawTelemetryRecorder.kt`, `RawSensorFileExporter.kt`, `AltitudeFromPressureDevice.java`, `AltitudeAndSlopeDevice_ATTFused.kt`, `KinematicAltitudeSlopeEkf.kt`, `ErtsPostWorkoutRecomputer.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`
- **Description**: Mid-workout service crash recovery (`RESUME_SERVICE_RECREATION`) and user resume (`RESUME_BY_USER`) SHALL preserve seamless `LAP_NR` continuity without `mZeroValue` off-by-one increments, salvage and continue existing truncated `.polar_raw.csv.gz.tmp` sidecars into valid RFC-1952 `.polar_raw.csv.gz` archives (with export-time recovery fallback), silently re-anchor live barometers (`AltitudeFromPressureDevice` and `AltitudeAndSlopeDevice_ATTFused`) from last persisted finite altitude without retroactive broadcasts, and detect/absorb sustained barometer reset steps prior to slew-rate filtering in post-workout ERTS recomputation.
- **Rationale**: During Pixel 10 run `2026-11-20_173833`, crash recovery at `t = 919 -> 920` exposed three integrity defects: `MyAccumulatorSensor` double-counted `mZeroValue = 1` for `LAP_NR` (`1 -> 2` without saving Lap 1), `TrackerService.applyResumedState()` never resumed `PolarRawTelemetryRecorder` (abandoning `3.33 MB` `.tmp`), and uncalibrated restarted barometers (`+20.2 m` jump) were slewed into a `17 s` `+1.2 m/s` ramp yielding a `+35.0%` ERTS slope spike:
  1. *Seamless `LAP_NR` Continuity Across Crash & User Resume (`REQ-STB-025.1`)*: `MyAccumulatorSensor` SHALL normalize its constructor (`mInitialValue = sub(initialVal, zeroValue)`) and `setInitialValue(value)` (`mInitialValue = sub(value, mZeroValue)`) so `SensorType.LAP_NR` (`mZeroValue = 1`) reports exact restored `lapNr = N` across `RESUME_SERVICE_RECREATION` and `RESUME_BY_USER` while preserving `mZeroValue == 0` accumulators, `newLap()`, `reset()`, and `resetTo()`; `WorkoutRepository.getResumedWorkoutState()` MUST clamp `lapNr >= BANALService.INIT_LAP_NR`.
  2. *Truncated `.polar_raw.csv.gz.tmp` Salvage, Seamless Resume & Export Fallback (`REQ-STB-025.2`)*: `PolarRawSidecarRecovery` / `PolarRawTelemetryRecorder.resumeOrStartActiveSession()` SHALL atomically rename `.tmp` (or prior `.polar_raw.csv.gz`) to `.salvage`, stream-salvage all complete lines validated via `RawTelemetryRow.fromCsvLine(line) != null` (dropping truncated trailing lines and catching `EOFException`/`ZipException`), preserve `# metadata:` and original workout start epoch (`now - timeTotal_s * 1000L`), and resume appending live frames from `TrackerService.applyResumedState()`; `RawSensorFileExporter.doExport()` SHALL salvage abandoned `.tmp` when finalized `.polar_raw.csv.gz` is absent.
  3. *Silent Live Barometer Re-Anchoring on Resume (`REQ-STB-025.3`)*: `ResumedWorkoutState` SHALL expose optional `lastAltitudeM` (`Double.NaN` default, preserving legacy Java constructors), and `TrackerService.applyResumedState()` SHALL invoke `BANALService.reanchorBarometricAltitudeOnResume(lastAltitudeM)` to silently re-anchor `AltitudeFromPressureDevice` (using a dedicated silent-pending field/flag before the first `TYPE_PRESSURE` event so `mPressureSensorInitialized = true` without calling `calibrate()` or broadcasting `ALTITUDE_CORRECTION_INTENT`) and `AltitudeAndSlopeDevice_ATTFused.ekf` without ascent/descent jumps.
  4. *Pre-Slew Sustained Barometer Bias-Step Detection, ERTS Re-Anchor & LoC Contracts (`REQ-STB-025.4`)*: `ErtsPostWorkoutRecomputer` SHALL detect sustained barometer bias steps (`>= 3` shifted samples exceeding physical climb bounds) on raw un-slewed barometer readings BEFORE `BarometricAltitudeFilter.filterSlewOnly()`, signaling `ExtendedRtsAltitudeSlopeSmoother` to absorb the step into `b_baro` while keeping `h` and `slopePercent` continuous, preserving transient pocket-spike rejection (`REQ-TRK-057.1`), alpine climb slew (`REQ-FIL-033.2`), `TrackerService.java <= 3,559` LoC, and `WorkoutRepository.kt <= 5,117` LoC.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-025` (`REQ-STB-025.1`–`REQ-STB-025.4`), refining `REQ-TRK-026`, `REQ-TRK-036`, `REQ-TRK-078.4`, `REQ-SET-117`, `REQ-EXP-044`, `REQ-CON-017`, `REQ-TRK-057`, `REQ-FIL-033`, and `REQ-FIL-037`.
  2. *Historical Origin & Commit Trace*: `MyAccumulatorSensor` (`REQ-TRK-078.4`), `PolarRawTelemetryRecorder` (`ATT-8019`, `e8735fcb`), `ExtendedRtsAltitudeSlopeSmoother` & `ErtsPostWorkoutRecomputer` (`ATT-7750`, `ATT-9063`).
  3. *Root Reason for Existing Formulation*: Prior accumulators assumed `mZeroValue == 0`; raw recorder assumed single-process sessions; `BarometricAltitudeFilter` treated every altitude jump as a transient pocket pulse.
  4. *Preservation of Core Invariants*: Preserves `mZeroValue == 0` accumulators, `reset()`/`resetTo()`, empty-session discard (`REQ-SET-117.1`), `ResumedWorkoutState` constructors, `REQ-CON-017` non-retroactive silent resume, `REQ-TRK-057.1` pocket-spike rejection, `REQ-FIL-033.2` alpine climbs, and LoC baselines.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `RESUME_SERVICE_RECREATION` or `RESUME_BY_USER` in `lapNr = N`, *When* `applyResumedState()` restores sensors, *Then* `LAP_NR == N` (never `N + 1`) and `Laps.db` retains exact per-lap duration, distance, and speed.
  • *Given* a crash-truncated `.polar_raw.csv.gz.tmp` (missing GZIP footer + truncated trailing line), *When* `resumeOrStartActiveSession()` runs and finishes (or `RawSensorFileExporter.doExport()` runs on abandoned `.tmp`), *Then* a valid `.polar_raw.csv.gz` containing all complete pre-crash rows + post-crash rows is finalized and exported.
  • *Given* restarted `AltitudeFromPressureDevice` and `AltitudeAndSlopeDevice_ATTFused` re-anchored silently to `lastAltitudeM`, *When* pressure arrives, *Then* no `+20.2 m` jump, zero `ALTITUDE_CORRECTION_INTENT` broadcast, and zero ascent/descent spike occur; *Given* a sustained `+20.2 m` barometer step in post-workout samples, *When* ERTS runs, *Then* `|slopePercent| < 5%` while transient `<= 3`-sample pocket spikes stay rejected and genuine `10%` climbs remain intact.
- **Invariants**: `TrackerService.java <= 3,559` LoC; `WorkoutRepository.kt <= 5,117` LoC; `ResumedWorkoutState` legacy constructors preserved; `Localization Parity: N/A - no UI strings`.

---

### REQ-STB-026: Pre-Dereference Null Guard and Standstill `null` Pace in `ANTBikePowerDevice.onNewCalculatedWheelSpeed` (`ATT-6176`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-026`
- **System Requirement(s)**: Derived (SW-only) — Internal defensive null/zero guard in `ANTBikePowerDevice.onNewCalculatedWheelSpeed` without external ANT+ protocol, FGS, or API changes (aligning with `REQ-CON-022.2` / `BTLEBikeDevice` standstill pace parity).
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ANTBikePowerDevice.java`
- **Rationale**: In `ANTBikePowerDevice.onNewCalculatedWheelSpeed` (`:297-310`), `createWheelSpeedSensors()` and `calculatedWheelSpeed.doubleValue() / 3.6` execute before `if (calculatedWheelSpeed != null)`, causing `null` ANT+ events to initialize wheel sensors / mutate DB flags and throw `NullPointerException`. Additionally, `1 / speed_mps` emits `Double.POSITIVE_INFINITY` to `mPaceSensor` when `speed_mps == 0.0`.
- **Description**:
  1. *Early Return on `null` Before Sensor Creation (`REQ-STB-026.1`)*:
     - `ANTBikePowerDevice.onNewCalculatedWheelSpeed` SHALL execute `if (calculatedWheelSpeed == null) return;` prior to calling `createWheelSpeedSensors()` and prior to dereferencing `calculatedWheelSpeed.doubleValue()`, throwing zero `NullPointerException`s and performing zero sensor/DB-flag creation on `null` callbacks.
  2. *Finite Pace vs. Standstill `null` Dispatch (`REQ-STB-026.2`)*:
     - For non-null `calculatedWheelSpeed`, `double speed_mps = calculatedWheelSpeed.doubleValue() / 3.6;` SHALL be published to `mSpeedSensor.newValue(speed_mps)`, and `mPaceSensor.newValue(speed_mps > 0.0 ? 1.0 / speed_mps : null)` SHALL emit finite `1.0 / speed_mps` when `speed_mps > 0.0` and `null` (never `Double.POSITIVE_INFINITY`) at standstill (`speed_mps <= 0.0`), allowing `ThresholdSensor` (`SPEED_THRESHOLD = 8`) to preserve initial `null` and clear prior pace to `null` after `8` consecutive standstill ticks.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `calculatedWheelSpeed == null`, *When* `onNewCalculatedWheelSpeed` executes, *Then* it returns immediately without NPE, `mSpeedSensor == null`, `mPaceSensor == null`, and `DevicesDatabaseManager.putBikePowerSensorFlags` is never invoked.
  • *Given* `calculatedWheelSpeed == BigDecimal.ZERO` (`speed_mps == 0.0`), *When* `onNewCalculatedWheelSpeed` executes, *Then* `mSpeedSensor` receives `0.0`, `mPaceSensor` receives `null` (never `Double.POSITIVE_INFINITY`), and after `SPEED_THRESHOLD = 8` standstill ticks any prior pace decays to `null`.
  • *Given* `calculatedWheelSpeed == 36.0` (`speed_mps == 10.0`), *When* `onNewCalculatedWheelSpeed` executes, *Then* `mSpeedSensor` receives `10.0` and `mPaceSensor` receives `0.1`.
- **Invariants**: `ANTBikePowerDevice.java <= 1,500` LoC (`395`); `ThresholdSensor` (`SPEED_THRESHOLD = 8`) smoothing preserved; existing `onNewPedalPowerBalance` & `onNewPedalSmoothness` contracts untouched; `0` `strings*.xml` edits (`Localization Parity: N/A`).

---

### REQ-PRO-136: Weekly Full Test Suite Automation as 4th Pillar and Unified 6-Day Weekly Cadence Threshold (`ATT-9567`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-136`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/test_jira_accounts.py`, `.agents/skills/release-manager/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/rules/aspice_governance.md`, `docs/management/qa_plan.md`
- **Rationale**: Under `Rule 7.5`, `Schichtwechsel` executes only the scoped Lean Tier-2 Gate while the full `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:detekt`, and `:app:koverXmlReportDebug` suite runs weekly. Previously `ensure_weekly_reviews()` monitored only 3 pillars with a 7-day threshold, leaving the weekly full test suite unscheduled and introducing schedule drift when tickets were only created on day 7 (`ATT-9567`).
- **Description**:
  1. *Tiered Weekly Cadence Thresholds & Weekly Full Test Suite Overdue Check (`REQ-PRO-136.1`, `tools/jira_util.py`, ATT-10089)*: `is_weekly_review_overdue()` SHALL default to `days_threshold=3` (`>= 3 days` elapsed) to double codebase matrix rotation velocity, while the remaining 6 weekly overdue checks (`is_weekly_aspice_audit_overdue`, `is_weekly_emulator_sweep_overdue`, `is_weekly_full_test_suite_overdue`, `is_weekly_qa_sample_overdue`, `is_weekly_play_store_beta_overdue`, `is_weekly_reddit_scan_overdue`) SHALL default to `days_threshold=5` (`>= 5 days` elapsed) for reliable weekend planning visibility. `is_weekly_full_test_suite_overdue()` SHALL inspect `docs/engineering/test_evidence/weekly_*.md` and `weekly_*.json` (parsing filename `YYYY-MM-DD` dates, embedded Markdown `**Timestamp**:` / JSON `"timestamp"` ISO timestamps immune to `git checkout` mtimes, or filesystem mtime fallback) and evaluate `_has_new_develop_commits_since()` when `>= days_threshold` days have elapsed.
  2. *Overdue-First Jira Deduplication & 4th Pillar Backlog Ticket Creation (`REQ-PRO-136.2`, `tools/jira_util.py`)*: Across all 4 `ensure_weekly_*_ticket()` helpers (`ensure_weekly_review_ticket`, `ensure_weekly_aspice_audit_ticket`, `ensure_weekly_emulator_sweep_ticket`, and `ensure_weekly_full_test_suite_ticket`), tooling SHALL evaluate local overdue status first (`if not force and not is_weekly_*_overdue(): return None`), and only when overdue (or `force=True`) query Jira (`status != "Erledigt"`) under `ATT-232` to return any existing open ticket or create a `Verbesserung` ticket at the top of the Product Backlog (`add_to_sprint=False`, `rank_top=True`, compliant with `Rule 9.1`). `ensure_weekly_full_test_suite_ticket()` SHALL set `points=3.0`, `priority="High"`, `labels=["process", "verification", "weekly-test-suite", "weekly-review", "tier-c"]`, populate the canonical KW full-suite/lint/detekt/kover/evidence-archive checklist, and integrate as `"full_test_suite"` inside `ensure_weekly_reviews()`.
  3. *Release Gate, Governance & QA Plan Parity (`REQ-PRO-136.3`, ATT-10089)*: `.agents/skills/release-manager/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/rules/aspice_governance.md` (`Rule 3.5`, `Rule 7.5`), and `docs/management/qa_plan.md` (§6, §7) SHALL enforce `>= 3 days` for Code Reviews and `>= 5 days` for the other 6 weekly pillars.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-136` (`REQ-PRO-136.1`–`REQ-PRO-136.3`), complementing `REQ-PRO-095`, `REQ-PRO-096`, and `REQ-PRO-135` (`Rule 3.5`, `Rule 7.5`).
  2. *Historical Origin & Commit Trace*: `ATT-8212`, `ATT-8213`, `ATT-8222`, and `ATT-9569` (`0d236950`, producing `docs/engineering/test_evidence/weekly_2026_KW47.{md,json}`).
  3. *Root Reason for Existing Formulation*: `ensure_weekly_reviews()` previously queried Jira unconditionally before checking local overdue state, used `days_threshold=7`, and lacked the 4th weekly full-suite verification pillar; `ATT-10089` refined the triggers to `3` days (Code Reviews) and `5` days (other 6 pillars).
  4. *Preservation of Core Invariants*: Preserves `Rule 9.1` raw backlog placement (`add_to_sprint=False`, `rank_top=True`), `Rule 7.5` weekly full-suite cadence, `ATT-9540` `tier-c` label compliance, zero `app/src/main/` changes, and 100% offline mocked unit tests.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/engineering/test_evidence/` empty, fresh (`< 5` days), or stale (`>= 5` days) with `weekly_YYYY_KWww.{md,json}` ISO timestamps, *When* `is_weekly_full_test_suite_overdue()` runs, *Then* it returns `False` when `< 5` days old and `True` when missing or `>= 5` days old with new `develop` commits.
  • *Given* all 4 `ensure_weekly_*_ticket()` helpers, *When* not overdue, *Then* Jira is not queried and `None` is returned; *When* overdue and no open ticket exists, *Then* a `Verbesserung` ticket is created under `ATT-232` with `add_to_sprint=False` and `rank_top=True`; *When* an open ticket exists, *Then* its key is returned without duplication.
  • *Given* `ensure_weekly_reviews()`, *When* executed, *Then* it coordinates all 4 pillars returning keys `"code_review"`, `"aspice_audit"`, `"emulator_sweep"`, and `"full_test_suite"`.
- **Invariants**: Zero `app/src/main/` edits; `Rule 9.1` raw backlog placement (`add_to_sprint=False`); `100%` offline mocked unit tests; `Localization Parity: N/A - Python tooling & governance docs only`.

### REQ-SIM-001: Developer BLE Heart Rate & HRV Simulator (`tools/ble_hr_simulator.py`) [Verified]
- **Description**: The developer BLE Heart Rate & HRV simulator (`tools/ble_hr_simulator.py`) SHALL synthesize authentic BLE GATT 0x2A37 Heart Rate Measurement packets with phase-locked RR-interval accumulation, AR(1) DFA alpha-1 / rMSSD regimes, artifact/gap injection, `--no-rr` mode, and pure Python standard-library compliance (`ATT-6675`).
- **Tests**: `TST-SIM-001`
- **System Requirement(s)**: Derived (SW-only)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Jira**: `ATT-6675`

### REQ-SIM-002: Developer BLE Garmin Varia / RearVue 820 Radar Simulator (`tools/ble_radar_simulator.py`) [Verified]
- **Description**: The developer BLE radar simulator (`tools/ble_radar_simulator.py`) SHALL emulate authentic Garmin Varia / RearVue 820 V1 and V2 threat streams, bidirectional tail-light control (including Service 6a4e2f00 & StVZO mode), 5 Hz kinematics with unique concurrent target ID allocation, watchdog starvation testing, 31-byte PDU budget adherence, and pure Python standard-library compliance (`ATT-6676`, `ATT-7541`, `ATT-7737`).
- **Tests**: `TST-SIM-002`
- **System Requirement(s)**: Derived (SW-only)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Jira**: `ATT-6676`, `ATT-7541`, `ATT-7737`

### REQ-SIM-003: Developer Workout Replay BLE HRV & Radar Integration (`tools/replay_workout.py`) [Verified]
- **Description**: The developer workout replay tool (`tools/replay_workout.py`) SHALL support synchronized BLE 0x2A37 Bit 4 RR-interval auto-HRV synthesis, Garmin Varia radar payload serialization, 5 Hz kinematics presets with thread-safe single-ticking, and pure Python standard-library compliance (`ATT-6677`).
- **Tests**: `TST-SIM-003`
- **System Requirement(s)**: Derived (SW-only)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Jira**: `ATT-6677`, `ATT-9795`, `ATT-9810`
- **Refinement (`REQ-SIM-003.3`, `ATT-9795`, `ATT-9810`)**: `BleReplayServer`, `ReplayGuiWindow`, and `--headless` CLI SHALL additionally support legacy `6a4e3202` `'notify'` (`StartNotify`/`StopNotify`), Garmin RearVue 820 Control Service `6a4e2f00` (`6a4e2f11` CCCD-gated write/indicate + `6a4e2f14` notify) synchronized with `6a4e3202`, Device Info Model Number `0x2A24` with selectable profiles (`--radar-profile rtl515|rtl516|rearvue820|rvr315`, including `rtl516` StVZO clamping and `rvr315` light-control omission), thread-safe `pyqtSignal(int, str, bool)` color-coded/animated tail-light display & scrollable transition log, bidirectional `Sim -> Phone` mode buttons, timestamped headless CLI light-change event logging, and strict capability-based gating (`ATT-9810`): V1-only profiles (`rtl515`, `rtl516`, `rvr315`) omit V2 characteristic `6a4e3204` and disable/gray out V2-only traffic presets (`+ Truck`, `+ Close (<1.5m)`), `rtl516` (StVZO) disables non-StVZO light buttons (`Peloton`, `Night Flash`, `Day Flash`), `rvr315` disables all tail-light buttons, and `rearvue820` enables full V2 and 5-mode light controls on initial load and profile switches.

---

### REQ-PRO-137: Geodesic Distance Consolidation, Mappable ViewModel & `ui/util` Unification, and Calculator/Accumulator Deduplication (`ATT-6035`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-137`
- **Priority**: Low
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `GeoUtils.kt`, `AndroidGeoDistance.kt`, `WorkoutClusterEngine.kt`, `SpatialRegionEngine.kt`, `RouteAutoDetector.kt`, `CropWorkoutMath.kt`, `IndirectTpmsEstimator.kt`, `KnownLocationsGeometryMath.kt`, `BaseMappableListViewModel.kt`, `WorkoutClustersViewModel.kt`, `KnownLocationsViewModel.kt`, `KnownLocationSortOrder.kt`, `CollapsingAppBarNestedScrollConnection.kt`, `EncodingUtils.kt`, `PowerPhysiologyCalculator.kt`, `BikeBellAudioSynthesizer.kt`, `MyAccumulatorSensor.java`, `MyDoubleAccumulatorSensor.java`, `MyIntegerAccumulatorSensor.java`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Eliminates duplicated Haversine/ellipsoidal distance formulas without silently shifting ellipsoidal vs. spherical behavior, unifies mappable list ViewModels and `ui/util` packages, removes imperative `.value` cross-reads in `KnownLocationsViewModel`, and deduplicates physiological/audio/accumulator pipelines (`ATT-6035`).
- **Description**:
  1. *Geodesic Distance Consolidation (`REQ-PRO-137.1`)*: `GeoUtils.haversineDistanceMeters` SHALL remain free of Android imports and accept `@JvmOverloads earthRadiusMeters: Double = EARTH_RADIUS_METERS` (`6371000.0`). `AndroidGeoDistance.ellipsoidalDistanceMeters(...): Double` SHALL invoke `Location.distanceBetween` with `catch (RuntimeException)` fallback to `GeoUtils.haversineDistanceMeters`. `WorkoutClusterEngine.distanceBetween` (`Float`), `SpatialRegionEngine.distanceBetween` (`Double`), `RouteAutoDetector.computeDistanceMeters` (`Float`), `CropWorkoutMath.haversineDistanceMeters` (`EPSILON` clamp), `IndirectTpmsEstimator.computeDistanceMeters`, and `KnownLocationsGeometryMath.calculateDistanceMeters` (`R = 6371009.0`) SHALL delegate to these canonical helpers preserving semantics within `< 1e-6 m`.
  2. *ViewModel & `ui/util` Unification (`REQ-PRO-137.2`)*: `BaseMappableListViewModel.calculateDistance` SHALL delegate to `AndroidGeoDistance.ellipsoidalDistanceMeters(...).toFloat()`. `WorkoutClustersViewModel` and `KnownLocationsViewModel` (`KnownLocationSortOrder : MappableSortOrder`) SHALL inherit `BaseMappableListViewModel`, and `KnownLocationsViewModel` SHALL drive reactive state via declarative `combine(...)` flows without `.value` cross-reads. `trainingtracker.ui.utils` (`CollapsingAppBarNestedScrollConnection.kt`, `EncodingUtils.kt`) SHALL consolidate into `trainingtracker.ui.util` (leaving `ui/util/Event.kt` untouched).
  3. *Calculation & Accumulator Deduplication (`REQ-PRO-137.3`)*: `PowerPhysiologyCalculator` SHALL extract shared helpers for `computeAerobicEfficiencyAndDecoupling` (aggregator + predicate parameters) and `computeWPrimeBalanceSeries`. `BikeBellAudioSynthesizer` SHALL extract a shared 5-mode sine-sum helper for `calculateStrikeSample` and `calculateRollStrikeSample`. `MyAccumulatorSensor<N>` SHALL accept `BinaryOperator<N>` addition and subtraction operators so `MyDoubleAccumulatorSensor` and `MyIntegerAccumulatorSensor` eliminate duplicated `add`/`sub` overrides while preserving public constructors and concurrent thread-safety.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-137` (`REQ-PRO-137.1`–`REQ-PRO-137.3`), refining `REQ-MAP-035`, `REQ-SET-095.4`, `REQ-UI-368`, `REQ-UI-421.4`, and `REQ-TRK-078.4`.
  2. *Historical Origin & Commit Trace*: `ATT-6033` Review Rounds 1–3 identified WGS-84 ellipsoidal vs. spherical semantics, `KnownLocationsGeometryMath` `R = 6371009.0`, `CropWorkoutMath.EPSILON`, and `MyAccumulatorSensor` callers.
  3. *Root Reason for Existing Formulation*: Organic growth across route, cluster, period, audio, and sensor modules left localized formula and package duplicates.
  4. *Preservation of Core Invariants*: Preserves `GeoUtils.kt` Android-free guarantee, `WorkoutClusterEngine` `Float` & `SpatialRegionEngine` `Double` signatures, `KnownLocationsViewModel` single-arg `Application` constructor, `ArchitectureConformanceContractTest` 22-entry baseline, `MyDoubleAccumulatorSensor`/`MyIntegerAccumulatorSensor` public constructors, and `0` string edits.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `GeoUtils.haversineDistanceMeters` and `AndroidGeoDistance.ellipsoidalDistanceMeters`, *When* invoked across all 6 delegated callers, *Then* outputs match Golden-Value baselines within `< 1e-6 m` and `GeoUtils.kt` has zero Android imports.
  • *Given* `WorkoutClustersViewModel`, `KnownLocationsViewModel`, and `ui/util`, *When* sorting, filtering, or importing `CollapsingAppBarNestedScrollConnection` / `NumericalEncodingUtils`, *Then* both ViewModels extend `BaseMappableListViewModel`, `KnownLocationsViewModel` uses declarative `combine(...)` without `.value` cross-reads, and zero `ui.utils` references remain in `app/src/`.
  • *Given* `PowerPhysiologyCalculator`, `BikeBellAudioSynthesizer`, and `MyDoubleAccumulatorSensor` / `MyIntegerAccumulatorSensor`, *When* executed on parity inputs and concurrent stress threads, *Then* outputs match pre-refactor results within floating-point parity and pass all concurrency invariants.
- **Invariants**: Zero Android imports in `GeoUtils.kt`; `ui/util/Event.kt` untouched (`ATT-8130`); `WorkoutClustersViewModel.kt:100` `MyPreferenceManager(application)` untouched (`ATT-8121`); `Localization Parity: N/A - 0 new or modified UI strings`.

---

### REQ-PRO-138: Baseline Manifest Surfacing of Open Emulator Sweep Failures (`ATT-9498`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-138`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `tools/baseline_manager.py`
- **Localization Parity**: `N/A - Python tooling only`
- **Rationale**: Following KW47 weekly emulator sweep `docs/engineering/emulator_sweeps/2026-11-21_sweep.md` failing `8/12` runs (`ATT-9386`, Finding M11), Sprint `467–471` SUP.8 baseline manifests still reported `Open Release Deviations: 0` because `tools/baseline_manager.py` only inspected `docs/releases/<baseline>/verification_summary.md` (`ATT-9498`, complementing `REQ-PRO-119.2` and `REQ-PRO-135.3`).
- **Description**:
  1. *Latest Emulator Sweep Discovery & Verdict Parsing (`REQ-PRO-138.1`)*: `tools/baseline_manager.py` SHALL inspect the lexicographically latest `YYYY-MM-DD_sweep.md` report under `docs/engineering/emulator_sweeps/` (when present) and parse its `**Verdict**:` status (`PASS`, `FAIL`, or missing/unparseable fail-closed `UNKNOWN`) alongside failed/total table run counts.
  2. *Open Release Deviation Surfacing (`REQ-PRO-138.2`)*: Whenever the latest emulator sweep report verdict is `FAIL` (or missing/unparseable), `_collect_open_risks_and_deviations()` SHALL append a structured `**DEVIATION**:` entry citing the sweep report path, verdict, and failed/total run count so `manifest.md` reports `Open Release Deviations >= 1`; when the latest sweep report verdict is `PASS` (superseding any older `FAIL` report) or when no `YYYY-MM-DD_sweep.md` report exists, zero emulator-sweep deviations SHALL be added.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `docs/engineering/emulator_sweeps/2026-11-21_sweep.md` with `**Verdict**: \`FAIL\`` (`8/12` failed rows), *When* `generate_baseline_manifest()` runs, *Then* `manifest.md` reports `Open Release Deviations: 1` (plus any `verification_summary.md` deviations) citing `2026-11-21_sweep.md`, `FAIL`, and `8/12`.
  • *Given* a malformed latest sweep report missing `**Verdict**:`, *When* `generate_baseline_manifest()` runs, *Then* it fails closed and surfaces an `Open Release Deviation`.
  • *Given* a newer `2026-11-22_sweep.md` with `**Verdict**: \`PASS\`` alongside an older `2026-11-21_sweep.md` (`FAIL`), or an absent `emulator_sweeps/` directory, *When* `generate_baseline_manifest()` runs, *Then* zero emulator-sweep deviations are added.
- **Invariants**: Python 3 stdlib-only (`TST-PRO-005.6`); existing `REQ-PRO-119` manifest schema and offline tests preserved; `Localization Parity: N/A - Python tooling only`.

### REQ-STB-027: Live Map Camera-Animation Recomposition Isolation, Memory-Pressure Cache Trimming & Sawtooth Heap Watchdog (`ATT-9734`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-027`
- **System Requirement(s)**: Derived (SW-only) — Internal map recomposition isolation, `onTrimMemory`/`onLowMemory` cache eviction, and sawtooth heap watchdog hardening enforcing `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, and `SYSREQ-TRK-010` without external protocol, FGS, or UI string changes.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Implementation**: `ATrainingTrackerMap.kt`, `MapLayers.kt`, `MapUtils.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `RadarPassMarkerMath.kt`, `MapMemoryTrimHelper.kt`, `TrainingApplication.java`, `TrackingTabsScreen.kt`, `DebugHeapWatchdog.kt`
- **Rationale**: Forensic analysis of Pixel 10 9-sensor workout heap telemetry (`2026-11-25_204623.heap.csv`, `ATT-9734`) revealed a sustained `8.1 min` transient spike to `359.7 MB` (`70.3%`) Java heap and `236.4 MB` native heap with instantaneous `-79.6 MB` Java / `-33.6 MB` native drop upon unmounting the Live Map tab and `+20–28 MB` retained post-unmount floor. Root causes: 60–120 FPS `FOLLOW_ME` camera animations recomposing `ATrainingTrackerMap` via direct `cameraPositionState.position.zoom` reads, 1-Hz user-location `MarkerState` recreation, zero `onTrimMemory`/`onLowMemory` eviction hooks for Mapsforge/marker caches, 1-Hz root `TrackingTabsScreen` `liveSegments` recomposition, and a GC-sawtooth blind spot in `DebugHeapWatchdog` (`REQ-STB-022.3`).
- **Description**:
  1. *Quantized Zoom Isolation & Map Layer Memoization (`REQ-STB-027.1`)*:
     • `ATrainingTrackerMap` SHALL read camera zoom via a `derivedStateOf`-backed quantized helper (`quantizeMapZoomForLayers(zoom)`, `0.25f` steps) rather than directly reading `cameraPositionState.position.zoom` in composition, eliminating constant-zoom Follow-Me animation recomposition storms while preserving `MapLayers` thresholds (`13f`/`14f`/`15f`/`15.5f`/`16f`/`17f`), `steppedZoom`, and `resolveRadarPassZoomBucket`.
     • `ActiveRouteDecorations` and `SegmentDecorations` SHALL memoize (`remember`) windowed arrow coordinates/bearings and orthogonal start/finish lines; `MapUtils.createTextMarkerBitmap` SHALL recycle intermediate `iconBitmap` after drawing onto `resultImage` and SHALL NEVER recycle bitmaps handed to `BitmapDescriptorFactory.fromBitmap()`.
  2. *In-Place User Location Marker Updates (`REQ-STB-027.2`)*:
     • `ATrainingTrackerMap` SHALL update the live user-location `Marker` in place via `rememberUpdatedMarkerState(position = loc)` instead of recreating `MarkerState` per 1-Hz GPS fix.
  3. *Safe Process Memory-Pressure Cache Trimming & Dynamic Memory-Bounded Tile LRU (`REQ-STB-027.3`, refined in `ATT-9822`)*:
     • `ByteBoundedTileLruCache` byte capacity SHALL be computed dynamically via `MapsforgeOfflineTileProvider.computeDynamicCacheBytes(...)` as a safe bounded fraction of `ActivityManager.memoryClass` (`4–16 MiB`, capped `<= 8 MiB` on `isLowRamDevice`, in `256x256` mode or when `memoryClass < 256`; scaling to `24–32 MiB` ONLY when capability-gated `512x512` mode is active with `!isLowRamDevice && memoryClass >= 256`).
     • `MapsforgeOfflineTileProvider.trimMemory()` SHALL evict ONLY `ByteBoundedTileLruCache` (`tileCache.evictAll()`) without closing open `MultiMapDataStore` handles or breaking singleton identity (`===`), and SHALL NEVER invoke `AndroidGraphicFactory.clearResourceMemoryCache()` while `activeEngine != null` holds a live `RenderThemeFuture`.
     • `AndroidGraphicFactory.clearResourceMemoryCache()` SHALL ONLY run (guarded by `OfflineMapGraphicInitializer.isInitialized()` + `runCatching`) when no live `RenderThemeFuture` exists (`MapsforgeOfflineTileProvider.close()` under `stateLock.write` after `previous.close()`, or `OfflineMapTileProviderManager.trimMemory(level)` when `activeEngine == null && installedMapCount == 0`).
     • Kotlin `MapMemoryTrimHelper` (`@JvmStatic trimMemory(level)` / `onLowMemory()`, encapsulating `@Suppress("DEPRECATION")` for `TRIM_MEMORY_RUNNING_LOW`/`CRITICAL`) called from `TrainingApplication.onTrimMemory(int)` and `onLowMemory()` SHALL dispatch trimming to `OfflineMapTileProviderManager`, `MapUtils.clearSensorMarkerCache()`, and `RadarPassMarkerIconCache.clear()` (`RadarPassMarkerMath.kt:351`) within `TrainingApplication.java <= 2,050` LoC.
  4. *Cockpit Live-Segment Wakeup Isolation (`REQ-STB-027.4`)*:
     • `TrackingTabsScreen` SHALL isolate `liveSegments` battery-saver wakeup observation (calling `batterySaverController.onWakeupEvent()` on transitions into `APPROACHING`, `ON_SEGMENT`, or `FINISHED`) into a `LaunchedEffect`-backed observer (`ObserveLiveSegmentWakeup`) without root `collectAsState()`, preserving `REQ-UI-2800.4` and `TrackingTabsScreen.kt <= 1,500` LoC.
  5. *Sawtooth-Aware Heap Watchdog Capture (`REQ-STB-027.5`)*:
     • `DebugHeapWatchdog` SHALL retain `>= 2` consecutive `>= 70%` capture (`REQ-STB-022.3`) AND trigger one-shot `.hprof` capture when the current sample is `>= 70%` and `>= 3` samples in a bounded 10-sample (`5 min`) rolling `ArrayDeque` are `>= 68%`, clearing the deque on all 4 reset paths (`startSession`, `stopSession`, `shutdown`, and `activeFileBaseName != safeName` auto-rebind in `onTickWithCountProvider`), preserving 1-dump-per-workout cap, `>= 1 GB` free space, latest-2 prune, `Throwable` isolation, and release no-op.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-027` refining `REQ-STB-022.3` (`DebugHeapWatchdog.kt`) and preserving `REQ-MAP-051`, `REQ-MAP-071.2`, `REQ-UI-2793`, `REQ-UI-2800.4`.
  2. *Historical Origin & Commit Trace*: `ATT-9352` (`c4035319`), `ATT-8175`, `ATT-9553`, `ATT-8126`.
  3. *Root Reason for Existing Formulation*: Consecutive high-water gating avoided false dumps on isolated spikes; `contentRevision` guaranteed layer toggles rendered at constant zoom; persistent `16 MiB` tile cache prevented 1-Hz re-renders.
  4. *Preservation of Core Invariants*: Existing `TST-STB-022.3` (2 isolated spikes separated by a trough = `0` dumps), `REQ-UI-2793` layer toggle freshness, live `RenderThemeFuture` `RESOURCE_BITMAPS` integrity, and `REQ-MAP-071.2` singleton stability remain strictly intact.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `FOLLOW_ME` panning at constant zoom `16.0f`, *When* camera frames animate, *Then* `quantizeMapZoomForLayers` emits `0` zoom updates and `rememberUpdatedMarkerState` updates marker position in place.
  • *Given* populated tile and marker caches with a live offline engine, *When* `MapMemoryTrimHelper.trimMemory(TRIM_MEMORY_RUNNING_LOW | TRIM_MEMORY_UI_HIDDEN)` or `onLowMemory()` fires, *Then* tile cache bytes drop to `0` while singleton identity, map count, and live `RenderThemeFuture` stay intact (`0` `clearResourceMemoryCache()` calls while `activeEngine != null`).
  • *Given* `ObserveLiveSegmentWakeup` and 1-Hz `liveSegments` emissions, *When* segments transition into `APPROACHING`/`ON_SEGMENT`/`FINISHED`, *Then* `batterySaverController.onWakeupEvent()` fires with `0` extra parent recompositions.
  • *Given* a 10-sample sawtooth (`69.4%` -> `45.9%` -> `70.3%` -> `52.2%` -> `70.2%`), *When* the 3rd crossing hits `>= 70%`, *Then* `DebugHeapWatchdog` dumps exactly `1` `.hprof` while preserving `TST-STB-022.3` and clearing the deque on all 4 reset paths.
- **Invariants**: Never call `AndroidGraphicFactory.clearResourceMemoryCache()` while `activeEngine != null`; never recycle bitmaps passed to `BitmapDescriptorFactory.fromBitmap()`; `TrackingTabsScreen.kt <= 1,500` LoC; `TrainingApplication.java <= 2,050` LoC; `Localization Parity: N/A - no UI strings`.

---

### REQ-PRO-139: Guarded Per-Schicht `Review & Retro` Auto-Close After Weekly Rollup and Bare Title Normalization (`ATT-9800`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-139`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/sprint_metrics.py`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, `.agents/skills/jira-workflow/SKILL.md`
- **Localization Parity**: `N/A - Python tooling & governance docs only`
- **Rationale**: After `ATT-9728` stopped `archive-po-acceptance` from moving per-Schicht `Review & Retro` tickets into `Bereit für PO Abnahme` (`453`), `Rule 3.1` left completed per-Schicht `Review & Retro` tickets open in `Final Review (Human)` / `Zu erledigen` when a Schicht sprint closed, dumping them back into the Product Backlog (`ATT-9777`, `ATT-9746`, `ATT-9735`, `ATT-9322`, `ATT-9180`, `ATT-9121`, `ATT-9055`, `ATT-8424`), while Jira sprint-creation automation created bare `Review & Retro` summaries lacking the Schicht name (`ATT-9800`).
- **Description**:
  1. *Guarded Per-Schicht `Review & Retro` Auto-Close (`REQ-PRO-139.1`, `tools/jira_util.py`)*: `tools/jira_util.py` SHALL provide `--as coordinator close-retro <KEY> [--sprint <ID|NAME>] [--retro-file <FILE>]` transitioning a dedicated per-Schicht `Review & Retro` ceremony ticket (`Feature`/`Verbesserung`) to `Erledigt` ONLY when: (a) `role == "coordinator"`, (b) not a rolling weekly `Wochen Review & Retro` ticket (`weekly-retro` label / `Wochen Review` / `KW\d+`), (c) not a product ticket, subtask, Epic, or Bug, and (d) verifiable closeout rollup evidence is present (quantitative metrics scorecard comment on `<KEY>`, non-empty `docs/engineering/retros/Sprint_Review_and_Retro_<KEY>.md`, and matching `[Schicht-Retro-Rollup: ...]` comment on the open rolling `Wochen Review & Retro` ticket). All existing `Rule 3.1` prohibitions blocking agent `Erledigt` transitions via `move` and on product / weekly-retro tickets SHALL remain strictly enforced.
  2. *Bare Title Normalization & Anchored Ceremony Classification (`REQ-PRO-139.2`, `tools/jira_util.py`, `tools/sprint_metrics.py`)*: `ensure_retro_ticket()` SHALL normalize bare/generic existing Jira-automation retro summaries (e.g., `Review & Retro` without active sprint/Schicht name) idempotently to `Review & Retro - Schicht <SPRINT_NAME>` (skipping if sprint name is already present). Shared helpers (`is_weekly_retro_ticket`, `is_per_schicht_retro_ceremony_ticket`, `is_ceremony_retro_ticket` in `tools/sprint_metrics.py`) SHALL use anchored ceremony title matching so product tickets mentioning `"Review & Retro"` inside their titles (e.g., `ATT-9800`) are never misclassified as ceremony tickets in `pack-sprint`, `archive-po-acceptance`, `qa-audit`, `record-review`, `verify_po_approval_changelog`, or `sprint_metrics.py`.
  3. *Governance & Skill Alignment (`REQ-PRO-139.3`)*: `.agents/rules/aspice_governance.md` (`v1.0.24`, `Rule 2.2` / `Rule 3.1`), `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`, and `.agents/skills/jira-workflow/SKILL.md` SHALL document `close-retro` and bare-title normalization while preserving `REQ-PRO-117` autonomous allowlist and `Rule 3.1` Human Decision Gate invariants.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-139` (`REQ-PRO-139.1`–`REQ-PRO-139.3`), refining `REQ-PRO-016` (Human Decision Gate), `REQ-PRO-040` (`close-epic` triple guardrail), `REQ-PRO-097` / `ATT-9728` (`archive-po-acceptance` retro exclusion), and `REQ-PRO-117` (`post-weekly-rollup`).
  2. *Historical Origin & Commit Trace*: `ATT-3323` (`REQ-PRO-016`), `ATT-5911` (`REQ-PRO-040`), `ATT-8030` / `ATT-8223` (Dual-Ticket Retro), and `ATT-9728` (`9d1e3270`).
  3. *Root Reason for Existing Formulation*: Blanket parent `Erledigt` ban prevented premature closure of product tickets before PO review (`Rule 3.1`), and `ensure-retro` assumed Jira automation populated sprint names.
  4. *Preservation of Core Invariants*: Product tickets (`Feature`/`Verbesserung`/`Bug`), rolling weekly `Wochen Review & Retro` tickets, and raw `move <KEY> erledigt` remain strictly blocked from `Erledigt`; `ATT-9728` Sprint `453` exclusion and `REQ-PRO-117` write-allowlist remain intact.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a per-Schicht `Review & Retro` ticket with scorecard comment, non-empty `Sprint_Review_and_Retro_<KEY>.md`, and matching `[Schicht-Retro-Rollup: ...]` on open `Wochen Review & Retro`, *When* `--as coordinator close-retro <KEY>` runs, *Then* it transitions to `Erledigt`; *When* invoked as `agent1`/`agent2`, on a product/weekly ticket, or with missing/stale rollup evidence, *Then* it exits non-zero without transitioning.
  • *Given* an active sprint containing a bare `Review & Retro` ceremony ticket and/or a product ticket mentioning `"Review & Retro"` mid-title, *When* `ensure-retro`, `pack-sprint`, `archive-po-acceptance`, or `refresh_human_acceptance_rates` runs, *Then* the bare ceremony title normalizes idempotently to `Review & Retro - Schicht <SPRINT_NAME>` and the product ticket is never misclassified.
- **Invariants**: Zero `app/src/main/` or `app/src/test/` edits; `Rule 3.1` Human Decision Gate on product & weekly retro tickets inviolable; `ANT-Android-SDKs` untouched; `Localization Parity: N/A - Python tooling & governance docs only`.

---

### REQ-PRO-140: Real APK ASPICE SYS.4 System Interface Integration Verification (`SYS-IF-01`..`SYS-IF-06`, `ATT-9520`) [Verified]
- **Tests**: `TST-PRO-140`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Integration / Review
- **Implementation**: `app/src/androidTest/java/com/atrainingtracker/trainingtracker/SystemInterfaceIntegrationAndroidTest.kt`, `tools/run_sys4_apk_integration.py`, `tools/test_sys4_apk_integration.py`, `docs/system/sys_integration_tests.md`, `docs/system_requirements.md`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, `docs/system/system_architecture.md`, `docs/engineering/test_evidence/sys4_integration_results.json`
- **Rationale**: Resolves Independent ASPICE 4.0 Audit Finding `C-06` (`SYS-03`, `SYS-04`, `B5`, `E5`, `ATT-9520`): previously `SYS.4` was rated `P- (CL0)` because `docs/system/sys_integration_tests.md` specified only pure-Python simulator self-tests (`executes_android_app: false`), `SYS-IF-04` and `SYS-IF-06` had no integration measure, `INT-SWE` suites carried zero `SYS-IF-*`/`SYSREQ-*` traceability tags, ID schemes conflicted (`SYS-INT-001..006` vs `SIM-*`), and all 21 `SYSREQ-*` Verification Method fields cited doc-lint `System*RequirementsContractTest` classes.
- **Description**:
  1. *Per-Interface Real APK SYS.4 Measures (`REQ-PRO-140.1`)*: `SystemInterfaceIntegrationAndroidTest.kt` SHALL execute 6 real AndroidJUnit4 integration verification measures (`SYS-INT-001`..`SYS-INT-006`, mapped 1:1 to `SYS-IF-01`..`SYS-IF-06`) directly inside `com.atrainingtracker.debug` on `emulator-5554` with quantified pass/fail criteria covering BLE GATT telemetry & radar watchdog, ANT+ radar IPC & bike light control, GNSS location provider & null-island rejection, Foreground Service/barometer/audio lifecycle, mocked Strava/Open-Meteo cloud REST endpoints, and Android SQLite/FIT/TCX/GPX/CSV export/`.attbackup` credential-exclusion & Zip Slip defense.
  2. *INT Traceability & Commit-Bound SYS.4 Evidence (`REQ-PRO-140.2`)*: All `INT-SWE` integration tests (`app/src/test/.../integration/*.kt`) and Android integration suites (`AppSmokeAndroidTest.kt`, `SystemInterfaceIntegrationAndroidTest.kt`) SHALL carry explicit `SYS-IF-*` and `SYSREQ-*` traceability IDs; `tools/run_sys4_apk_integration.py` SHALL execute `SystemInterfaceIntegrationAndroidTest` on `emulator-5554` under `agent_emulator.py exec --ensure`, verify clean logcat + simulator wire parity, and archive commit-SHA & UTC-timestamp-bound JSON evidence (`executes_android_app: true`) at `docs/engineering/test_evidence/sys4_integration_results.json`.
  3. *Authentic SYSREQ Verification Methods (`REQ-PRO-140.3`)*: `docs/system_requirements.md`, `docs/system/sysreq_live_tracking.md`, `docs/system/sysreq_data_exchange.md`, and `docs/system/system_architecture.md` SHALL specify real `SYS.4` (`SYS-INT-*`) and `SYS.5` (`SYS-VRF-*`) measures in every `SYSREQ-*` Verification Method field—never doc-lint `System*RequirementsContractTest` classes—enforced by updated contract tests.
  4. *Unified ID Scheme (`REQ-PRO-140.4`)*: `SYS-INT-001`..`SYS-INT-006` SHALL denote exclusively the 6 real-APK SYS.4 system interface measures (`SYS-IF-01`..`SYS-IF-06`) across `docs/system/sys_integration_tests.md`, code/tests, and evidence JSON, while `SIM-HR/PWR/RDR/GPS/RPL-001` denote exclusively non-gating pure-Python developer simulator self-tests (`tools/run_simulator_self_tests.py`, `executes_android_app: false`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-PRO-140` (`REQ-PRO-140.1`–`REQ-PRO-140.4`) building upon `REQ-PRO-054`, `REQ-PRO-055`, `REQ-PRO-056`, `REQ-PRO-068`, and `REQ-PRO-112`.
  2. *Historical Origin & Commit Trace*: `ATT-6160`/`6161`/`6164`/`6166`, `ATT-8157` (`1750ab64`, `REQ-PRO-112`), and `ATT-9502` (`2026-11-21` Claude ASPICE audit Finding `C-06`).
  3. *Root Reason for Existing Formulation*: `ATT-8157` honestly reclassified pure-Python simulator checks as non-gating `SIM-*` (`executes_android_app: false`), leaving real APK SYS.4 execution unimplemented and `SYSREQ-*` verification methods citing doc-lint contract tests.
  4. *Preservation of Core Invariants*: Preserves `tools/run_simulator_self_tests.py` honesty (`executes_android_app: false`, `release_gate: false`), 100% bidirectional `SYS.2` $\leftrightarrow$ `SYS.3` set equality (`21 == 21`), zero production source-text reading (`ATT-6186`), zero `app/src/main/` modifications, and untouched `ANT-Android-SDKs`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `com.atrainingtracker.debug` on `emulator-5554`, *When* `tools/run_sys4_apk_integration.py` executes `SystemInterfaceIntegrationAndroidTest`, *Then* all 6 measures (`SYS-INT-001`..`SYS-INT-006`) pass on Android ART with clean logcat and write commit-SHA-bound JSON (`executes_android_app: true`) to `docs/engineering/test_evidence/sys4_integration_results.json`.
  • *Given* `docs/system_requirements.md`, `sysreq_live_tracking.md`, `sysreq_data_exchange.md`, `system_architecture.md`, `sys_integration_tests.md`, and `app/src/test/.../integration/*.kt`, *When* contract tests run, *Then* all 21 `SYSREQ-*` Verification Methods point to `SYS-INT-*`/`SYS-VRF-*` (zero doc-lint citations), all INT suites carry `SYS-IF-*` & `SYSREQ-*` tags, and the unified `SYS-INT-001..006` vs `SIM-*` ID scheme has zero conflicts.
- **Invariants**: Zero `app/src/main/` modifications; non-destructive emulator cleanup via `WorkoutDeletionHelper`; `ANT-Android-SDKs` untouched; `Localization Parity: N/A - Test harness, tooling & system docs only`.

---

### REQ-STB-028: Bounded MapView Teardown, Viewport-Culled Map Overlays, Bounded Climb Overview & Inactive-Tab Map Flow Gating (`ATT-9827`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-028`
- **System Requirement(s)**: Derived (SW-only) — Bounded MapView lifecycle teardown, viewport culling, and climb overview memory bounds.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Implementation**: `CleanupMapView.kt`, `ATrainingTrackerMap.kt`, `MapContentScope.kt`, `MapLayers.kt`, `MapModels.kt`, `MapFragmentWithTrackViewModel.kt`, `MapScreenWithTrack.kt`, `PathPreviewMap.kt`, `KnownLocationsScreen.kt`, `PeriodSummaryCard.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `EditKnownLocationDialog.kt`, `ClimbsDatabaseManager.kt`, `LiveClimbsRepository.kt`, `TrackingMapStateFlowBuilder.kt`, `TrackingViewModel.kt`, `WorkoutClusterSimilarityMath.kt`, `WorkoutClusterCorridorDetector.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Authentic Pixel 10 HPROF forensics (`2026-11-27_200148_401MB.hprof`, `532.78 MiB`, `401.00 MB / 78.3%` Java, `174 -> 232 -> 197 MB` native) identified 5 compounding root causes: 4 detached full `MapView`s pinned in `Choreographer` (`66.81 MiB` live Java, `290–295` un-cleared polylines each) + `4,058` unculled global direction-arrow markers; 41 detached Lite-Mode `MapView`s pinning `73.44 MiB` native `Bitmap`s; `LiveClimbsRepository` holding `37.38 MiB` (`254,013` 1-Hz `PathPoint`s across `1,264` climbs); 8 eager `TrackingViewModel.observeMapState()` pipelines; and `7,128` per-call uncompiled `Regex` ICU allocations (`ATT-9827`).
- **Description**:
  1. *Pre-Destroy `CleanupMapView` Teardown Guard (`REQ-STB-028.1`)*: `CleanupMapView(context, options) : MapView(context, options)` SHALL track the bound `GoogleMap` via `getMapAsync` (clearing and dropping late callbacks if already destroyed) and idempotently execute `activeMap.clear()`, `activeMap.mapType = MAP_TYPE_NONE`, `super.onLowMemory()`, `super.onDestroy()`, and `removeAllViews()` on `onDestroy()` inside `runCatching` guards. All 7 `GoogleMap(...)` call sites SHALL pass `mapViewFactory = ::CleanupMapView` while preserving `GoogleMapOptions().liteMode(true)` (`REQ-MAP-068.4`).
  2. *Viewport-Culled Overlays, Null-Island Validation & Keyed Direction Arrows (`REQ-STB-028.2`)*: `MapViewportBounds` SHALL expose antimeridian-safe `intersects(south, west, north, east): Boolean`. `MappablePath.resolveViewportBounds()` SHALL validate stored `minLat..maxLng` against non-finite values, `minLat <= maxLat`, and Null-Island `(abs(lat) < 1e-5 && abs(lng) < 1e-5)` (`ATT-5479`), falling back to `latLngs`; `MapSegment` construction in `TrackingMapStateFlowBuilder` and `MapFragmentWithTrackViewModel` SHALL populate `minLat..maxLng` from `SegmentSummary`. `ATrainingTrackerMap` SHALL compute hysteresis-buffered `visibleBounds` (`marginFraction = 0.25`) via `derivedStateOf` whenever radar markers, segments, routes, or climbs exist without adding Follow-Me zoom recompositions. When `visibleBounds != null`, `MapContentScope.Render` SHALL cull off-screen `MapSegment`, non-active `MapRoute` (`!isActiveNavigation`), and `ClimbHighlightData` polylines (preserving `MapBoundsController` inputs & active routes), and `MapLayers` SHALL cull direction arrows (`<= 30`/path, each wrapped in `key(arrow.position)`) and segment start/finish labels to `visibleBounds`.
  3. *Extrema-Preserving Climb Overview & Lazy Full-Res Hydration (`REQ-STB-028.3`)*: `ClimbsDatabaseManager` SHALL expose `downsampleClimbPathForOverview(points, maxPoints = 24)` preserving `points[0]`, `points[1]` heading, `points.last()` exact summit altitude for `Climb.resolveCategory(formula)`, exact `minAlt`/`maxAlt` extrema points, and strided interior points (preserving `ClimbDeduplicator.deduplicateForDisplay()` 40 m corridor parity on switchbacks), plus `getAllClimbsOverview(maxPoints = 24)` while keeping `getAllClimbs()` and `getClimbById(id)` full-resolution. `LiveClimbsRepository.refreshClimbs()` SHALL load stored/free-ride climbs via `getAllClimbsOverview()`, expose `getFullClimbById(id)` (re-resolving `category` via active formula) for `MapFragmentWithTrackViewModel`/`ClimbOnMapScreen` detail hydration, and on active/approaching climbs track `hydratedClimbId`/`inFlightHydrationId` (preventing 1-Hz re-queries on `<= 24`-pt climbs) while resetting `lastSegmentIndex = null` and re-resolving `category` when swapping in full 1-Hz `pathPoints`.
  4. *3-Mode `flatMapLatest` Gating in `TrackingViewModel` & `showElevationProfile` Parity (`REQ-STB-028.4`)*: `TrackingMapStateFlowBuilder` (extracted from `TrackingViewModel.observeMapState()`, keeping `TrackingViewModel.kt <= 1,500` LoC) SHALL gate map pipelines via `flatMapLatest` on `(showMap, showElevationProfile, isUiActive).distinctUntilChanged()`: emit empty `mapSegments`/`mapRoutes` (0 upstream flows) when `!isUiActive || (!showMap && !showElevationProfile)`; emit ONLY `listOfNotNull(activeNavigatedRoute)` (0 segments, 0 non-active routes, 0 1-Hz telemetry) when `isUiActive && !showMap && showElevationProfile` (`SensorGridScreen.kt:948-984` parity); and run the full pipeline only when `isUiActive && showMap`.
  5. *Pre-Compiled Static Cluster-Name Regex & Architecture Invariants (`REQ-STB-028.5`)*: `WorkoutClusterSimilarityMath` and `WorkoutClusterCorridorDetector` SHALL share a single pre-compiled `TRAILING_VARIANT_REGEX` constant with zero per-call `Regex` allocations; all files MUST remain within `ArchitectureConformanceContractTest` LoC ceilings with zero SQLite schema changes.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-028` complementing `REQ-STB-027` (`ATT-9734`/`ATT-9822`), `REQ-STB-021` (`ATT-9018`), `REQ-MAP-051`, `REQ-MAP-068`, and `REQ-TRK-079.2/.3`.
  2. *Historical Origin & Commit Trace*: `ATT-9734`, `ATT-9018`, `ATT-8735`, `ATT-1246`/`ATT-6318`.
  3. *Root Reason for Existing Formulation*: `MapViewportBounds` gated only radar markers; `LiveClimbsRepository` loaded `getAllClimbs()` eagerly; `GoogleMap` used default `::MapView`; `TrackingViewModel` used eager `combine`.
  4. *Preservation of Core Invariants*: Preserves `GoogleMapOptions().liteMode(true)` (`REQ-MAP-068.4`), full `MapBoundsController` bounds fitting, `Climb.resolveCategory(formula)` summit altitude, `ClimbDeduplicator` overlap semantics, full 1-Hz active climb tracking, and `TrackingViewModel.kt <= 1,500` LoC.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `CleanupMapView` bound to a `GoogleMap` (or destroyed pre-ready), *When* `onDestroy()` runs, *Then* `clear()` -> `MAP_TYPE_NONE` -> `onLowMemory()` -> `super.onDestroy()` -> `removeAllViews()` execute idempotently and late `getMapAsync` callbacks are dropped after clearing.
  • *Given* global segments/routes/climbs and a local `visibleBounds`, *When* viewport filtering runs, *Then* off-screen overlays and direction arrows are culled (`<= 30`/path) while active navigation routes and `visibleBounds == null` fallback remain intact.
  • *Given* climbs with `200–3,800` points, *When* `LiveClimbsRepository.refreshClimbs()` runs, *Then* stored climbs retain `<= 24` points preserving start/heading/summit altitude, and approaching a climb lazily hydrates full 1-Hz `pathPoints` via `getClimbById()`.
  • *Given* `TrackingViewModel` with `!showMap || !isUiActive`, *When* telemetry/segments/routes emit, *Then* `mapSegments`/`mapRoutes` stay empty with zero upstream recomputation, restoring immediately when active.
  • *Given* `normalizeComparisonName` called repeatedly, *Then* identical results are produced via pre-compiled `TRAILING_VARIANT_REGEX` with zero per-call `Regex` instantiation.
- **Invariants**: Preserve `GoogleMapOptions().liteMode(true)`; zero SQLite schema changes; `TrackingViewModel.kt <= 1,500` LoC; `Localization Parity: N/A - 0 UI string changes`.

---

### REQ-STB-029: Defensive Google Maps Readiness Probe, Startup Initializer Guard & Graceful Fallback Against GrapheneOS gmscompat NPE (`ATT-9880`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-029`
- **System Requirement(s)**: Derived (SW-only) — Internal crash-resilience guard around Android Google Play Services / Maps SDK initialization and Compose `GoogleMap` mounting enforcing `SYSREQ-TRK-001` and `SYSREQ-TRK-003` without altering external sensors, RF protocols, FGS types, or cloud APIs.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Implementation**: `GoogleMapsAvailabilityGuard.kt`, `TrainingApplication.java`, `MainActivityWithNavigation.kt`, `CleanupMapView.kt`, `MapUtils.kt`, `ATrainingTrackerMap.kt`, `PathPreviewMap.kt`, `TrackOnMapScreen.kt`, `PeriodsScreen.kt`, `PeriodSummaryCard.kt`, `RacesAndEpicsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutClustersScreen.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`, `res/values*/strings.xml`
- **Localization Parity**: `9-language parity required for google_maps_unavailable (en, de, es, fr, it, ja, nl, pl, pt)`
- **Rationale**: Production Crashlytics report (`v4.9.41 (272)`, `ca5f759a2d02f4ab11e10ca604f21093`) shows GrapheneOS Sandboxed Google Play (`gmscompat`) returning `ConnectionResult.SUCCESS` from `GoogleApiAvailability.isGooglePlayServicesAvailable()` while throwing an unhandled `NullPointerException` inside `GmsCoreFileServerClientHooks.isInGmsCoreDeDataDirAndShouldCacheFds` when `MapView.onStart()` invokes `ApplicationPackageManager.getResourcesForApplication("com.google.android.gms")`. Probing GMS resources and guarding `MapsInitializer.initialize(...)`, `CleanupMapView.onStart()`, pre-map SDK calls, and all 7 `GoogleMap` mount sites prevents hard crashes on GrapheneOS and broken GmsCore installs (`ATT-9880`).
- **Description**:
  1. *Process-Cached Google Maps Readiness Probe (`REQ-STB-029.1`)*: `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)` SHALL verify `GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS` and probe `appContext.packageManager.getResourcesForApplication("com.google.android.gms")` inside thread-safe double-checked locking (`@Volatile` + `synchronized`). On success, it SHALL cache `true`. On a transient non-`SUCCESS` Play Services status (e.g. `SERVICE_UPDATING`, `SERVICE_VERSION_UPDATE_REQUIRED`, `SERVICE_DISABLED`, `SERVICE_MISSING`), it SHALL return `false` WITHOUT permanently poisoning the cache so subsequent calls re-probe and recover automatically when Play Services becomes `SUCCESS`. On any `Throwable`, it SHALL log a warning, record a guarded non-fatal exception via `FirebaseCrashlytics`, latch `false`, and return `false`. It MUST expose `recordFailureAndMarkUnavailable(stage, throwable)`, `invalidateCache()`, and `@VisibleForTesting resetForTesting()`.
  2. *Crash-Safe `@MainThread` Startup Initializer & `CleanupMapView.onStart()` Defense-in-Depth (`REQ-STB-029.2`)*: `@MainThread @JvmStatic GoogleMapsAvailabilityGuard.safeInitialize(context)` SHALL replace raw `MapsInitializer.initialize(...)` calls in `TrainingApplication.onCreate()` and `MainActivityWithNavigation.onCreate()`, returning `cachedReady ?: false` without poisoning `cachedReady` if invoked off-main-thread (`Build.VERSION.SDK_INT != 0`), short-circuiting when `!isGoogleMapsReady(context)`, invoking `MapsInitializer.initialize(appContext, MapsInitializer.Renderer.LATEST, callback)` at most once inside `try/catch(Throwable)`, latching `false` on `Throwable`, and returning `false` without permanently poisoning `cachedReady` on transient non-`SUCCESS` status. `MainActivityWithNavigation` SHALL wrap `GooglePlayServicesUtil.getErrorDialog(...)` in `runCatching` and call `invalidateCache()` followed by `safeInitialize(applicationContext)` on `REQUEST_INSTALL_GOOGLE_PLAY_SERVICE` result. `CleanupMapView.onStart()` SHALL catch any `Throwable` from `super.onStart()` and call `recordFailureAndMarkUnavailable("CleanupMapView.onStart", t)`.
  3. *Universal Map Mount, CameraUpdate & `BitmapDescriptorFactory` Gating (`REQ-STB-029.3`)*: All 7 `GoogleMap(...)` mount sites (`ATrainingTrackerMap`, `PathPreviewMap`, `PeriodSummaryCard`, `ManualClusterScreen`, `LapEditBottomSheet`, `KnownLocationsScreen`/`KnownLocationThumbnailMap`, `EditKnownLocationDialog`/`LocationMiniMap`) and all 5 `isPlayAvailable` screen providers (`TrackOnMapScreen`, `PeriodsScreen`, `RacesAndEpicsScreen`, `WorkoutSummariesTabbedScreen`, `WorkoutClustersScreen`) SHALL gate mounting and pre-map `BitmapDescriptorFactory`/`CameraUpdateFactory` calls through `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)` (evaluating `LocalInspectionMode.current` first; guarding `ATrainingTrackerMap` before `BitmapDescriptorFactory`, `MapBoundsController`, and `OfflineMapTileProviderManager`). `ManualClusterScreen` SHALL gate `LaunchedEffect(currentLocation)`'s `CameraUpdateFactory.newLatLngZoom(...)` on `isGoogleMapsReady` + `runCatching`; `LapEditBottomSheet` SHALL decouple GPS existence from Maps readiness to render `GoogleMapsUnavailablePlaceholder` inside the `200.dp` card rather than `NoGpsTrackCard`; `MapUtils.vectorToBitmap` SHALL wrap `BitmapDescriptorFactory.defaultMarker(...)` in `runCatching { ... }.getOrNull()`. When `false`, `PathPreviewMap`, `KnownLocationThumbnailMap`, and `LocationMiniMap` SHALL render their Compose Canvas fallbacks; `ATrainingTrackerMap`, `PeriodSummaryCard`, `ManualClusterScreen`, and `LapEditBottomSheet` SHALL render `GoogleMapsUnavailablePlaceholder` (and `ATrainingTrackerMap` SHALL invoke `onSnapshotError` when `shouldTakeSnapshot == true`).
  4. *Healthy-Device Parity & 9-Language Fallback Copy (`REQ-STB-029.4`)*: On healthy Android devices, the probe SHALL succeed once (`< 5 ms`), cache `true`, and preserve Google Maps, Lite Mode (`CleanupMapView`), and Offline OSM `TileOverlay` rendering identically. `R.string.google_maps_unavailable` SHALL maintain 9-language parity with zero inline Unicode emojis.
- **Requirement Archaeology & Chesterton's Fence Audit**: Net-new requirement (`REQ-STB-029`) complementing `REQ-STB-028` (`CleanupMapView`), `REQ-MAP-068` (`PathPreviewMap` Lite Mode), and `REQ-MAP-071` (Offline OSM `TileOverlay`); no existing requirement modified or relaxed.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `isGooglePlayServicesAvailable()` returns `SUCCESS` while `getResourcesForApplication("com.google.android.gms")` throws `NullPointerException`, *When* `GoogleMapsAvailabilityGuard.isGoogleMapsReady(context)` runs, *Then* it catches cleanly, records a non-fatal diagnostic, latches `false`, and skips `GoogleMap` mounting.
  • *Given* `isGooglePlayServicesAvailable()` or `MapsInitializer.initialize(...)` returns a transient non-`SUCCESS` status (e.g. `SERVICE_UPDATING`) and later transitions to `SUCCESS`, *When* `isGoogleMapsReady(context)` / `safeInitialize(context)` runs, *Then* it returns `false` initially without poisoning the cache and recovers automatically to `true` without process restart.
  • *Given* `MapsInitializer.initialize(...)` throws `RuntimeException`/`NullPointerException`, *When* `safeInitialize(context)` runs at startup, *Then* startup succeeds without crashing and latches Google Maps unavailable for the session.
  • *Given* a healthy Android device, *When* `safeInitialize` and `isGoogleMapsReady` run, *Then* the probe runs once, caches `true`, and all Google Maps & Offline OSM `TileOverlay` surfaces behave identically.
- **Invariants**: Preserve `CleanupMapView` and `GoogleMapOptions().liteMode(true)`; leave `BANALService` Fused Location Play Services checks untouched; zero SQLite schema migrations; zero static cache leakage across unit tests via `resetForTesting()`.

---

### REQ-STB-030: Guarded `TuningPreferencesDataStore` Mock-Context Isolation & Test Singleton Teardown (`ATT-9846`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-030`
- **System Requirement(s)**: Derived (SW-only) — Hermetic JVM test-worker isolation and guarded coroutine exception handling in `TuningPreferencesDataStore` and `SettingsDataStore` without altering real Android/Robolectric persistence (`SYS.2`/`SYS.3`: `NONE`).
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `SafeDataStoreResolver.kt`, `TuningPreferencesDataStore.kt`, `SettingsDataStore.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Plain-JVM unit tests passing relaxed MockK `Context` instances (whose `filesDir` resolves to an uninitialized `File` proxy) to `TuningPreferencesDataStore.getInstance(context)` or `createForTesting(context)` must never leak unhandled `NullPointerException`s onto `Dispatchers.Default` into subsequent `runTest` suites (`UncaughtExceptionsBeforeTest`), and unit tests calling `getInstance`/`setInstanceForTesting` must reset singletons cleanly in `@After`.
- **Description**:
  1. *Shared Safe DataStore Resolution & `isRealDataStore` Guard (`REQ-STB-030.1`, `SafeDataStoreResolver.kt`, `TuningPreferencesDataStore.kt`)*: `SafeDataStoreResolver.kt` SHALL expose `hasUsableFilesDir(context)` alongside `resolveSafePreferencesDataStore(...)`. `TuningPreferencesDataStore` SHALL resolve its backing `DataStore<Preferences>` via `resolveSafePreferencesDataStore(this.context) { it.dataStore }` and set `isRealDataStore = (dataStoreOverride == null) && hasUsableFilesDir(this.context)` so relaxed MockK `Context`s isolate to an in-memory `DataStore` without touching disk or cold-start `SharedPreferences`, while real Android / Robolectric `Context`s with valid `filesDir` preserve identical disk-backed persistence.
  2. *Supervised Exception-Handled DataStore Scope & Collection (`REQ-STB-030.2`, `SafeDataStoreResolver.kt`, `TuningPreferencesDataStore.kt`, `SettingsDataStore.kt`)*: `TuningPreferencesDataStore.getInstance(context)` and `createForTesting(...)` default `testScope` (and `SettingsDataStore.createForTesting(...)` default `testScope`) SHALL reuse `safeDataStoreScope(Dispatchers.Default, ...)` and `dataStore.safeData(...)` (`.catch` + guarded `Log.w`, ignoring plain-JVM `"not mocked"` `RuntimeException`s) instead of raw `CoroutineScope(SupervisorJob() + Dispatchers.Default)`, keeping `TuningPreferencesDataStore.kt <= 2,410` LoC and `SettingsDataStore.kt <= 1,500` LoC.
  3. *Test Singleton Teardown Sweep (`REQ-STB-030.3`, `app/src/test/`)*: All unit and Robolectric test classes invoking `TuningPreferencesDataStore.getInstance` / `setInstanceForTesting` or `SettingsDataStore.getInstance` / `setInstanceForTesting` SHALL restore `setInstanceForTesting(null)` in `@After`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-030` (`REQ-STB-030.1`–`REQ-STB-030.3`), complementing `REQ-TRK-079.1` (`ATT-7874`), `REQ-SET-128` (`ATT-8121`), and `ATT-9817` (`SafeDataStoreResolver.kt`).
  2. *Historical Origin & Commit Trace*: `ATT-7874`, `ATT-8121`, `ATT-9817` (`145038ff`), and `Sprint_Review_and_Retro_ATT-9784.md` / `Sprint_Review_and_Retro_ATT-9804.md`.
  3. *Root Reason for Existing Formulation*: `TuningPreferencesDataStore.getInstance()` retained raw `CoroutineScope(SupervisorJob() + Dispatchers.Default)` and unconditional `isRealDataStore = (dataStoreOverride == null)` after `ATT-9817` hardened `SettingsDataStore`.
  4. *Preservation of Core Invariants*: Real Android / Robolectric disk-backed DataStore persistence, private constructor encapsulation (`REQ-TRK-079.1`), and `TuningPreferencesDataStore.kt <= 2,410` / `SettingsDataStore.kt <= 1,500` LoC ceilings remain strictly intact.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a plain-JVM test passing a relaxed MockK `Context` to `TuningPreferencesDataStore.getInstance(mockContext)`, *When* subsequent `runTest` blocks execute on the same JVM worker, *Then* zero uncaught `Dispatchers.Default` `NullPointerException`s leak.
  • *Given* a real Robolectric/Android `Context` with a valid `filesDir`, *When* reading and writing tuning preferences, *Then* DataStore persistence behaves identically with zero regressions.
  • *Given* all tests referencing `TuningPreferencesDataStore` or `SettingsDataStore` `getInstance`, *When* executed in any order, *Then* `@After` `setInstanceForTesting(null)` leaves zero cross-test singleton contamination.
- **Invariants**: Real Android / Robolectric persistence unchanged; `TuningPreferencesDataStore.kt <= 2,410` LoC; `SettingsDataStore.kt <= 1,500` LoC; `Localization Parity: N/A - 0 UI string changes`.

---

### REQ-STB-031: Async External-Storage Pre-Warm & Reactive Google Maps Readiness Gate Against `ContextImpl.mSync` ANR (`ATT-9903`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-031`
- **System Requirement(s)**: Derived (SW-only) — Defends Android app cold start and live map mounting against Google Maps SDK `ContextImpl.mSync` lock-contention ANRs on slow Android 12+ FUSE/`MediaProvider` storage, enforcing `SYSREQ-TRK-001` & `SYSREQ-TRK-003` (`SYS.2`/`SYS.3`: `NONE`).
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Implementation**: `GoogleMapsAvailabilityGuard.kt`, `TrainingApplication.java`, `MainActivityWithNavigation.kt`, `ATrainingTrackerMap.kt`, `PathPreviewMap.kt`, `TrackOnMapScreen.kt`, `PeriodsScreen.kt`, `PeriodSummaryCard.kt`, `RacesAndEpicsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutClustersScreen.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Production Crashlytics ANR (`v4.9.41 (272)`, `ced7d2e918fc76eeebd7cee98fd63a45`, Android 12 Xiaomi) demonstrates a `> 5 s` main-thread lock-contention ANR on `applicationContext`'s `ContextImpl.mSync` (`<0x0433636e>`): synchronous startup `MapsInitializer.initialize(...)` spawns `androidmapsapi-Background_3` (`m140.ftq.a` $\rightarrow$ `getExternalFilesDir` $\rightarrow$ `ensureExternalDirsExistOrFilter` $\rightarrow$ `File.mkdirs()` $\rightarrow$ `libc.so mkdirat`) holding `ContextImpl.mSync` while Frame 1 Compose attaches `ATrainingTrackerMap` $\rightarrow$ `GoogleMap` $\rightarrow$ `MapView.onCreate()` $\rightarrow$ `ContextImpl.getExternalFilesDirs()` on `main` (and `androidmapsapi-Network_1` blocks in `ContextImpl.getCacheDir()`). Pre-warming external/cache directories off-main-thread before invoking deferred `@MainThread safeInitialize(...)` and gating Compose `GoogleMap` mounting on a reactive `StateFlow<MapsReadinessState>` eliminates main-thread `ContextImpl.mSync` contention (`ATT-9903`).
- **Description**:
  1. *Off-Main-Thread Storage Pre-Warm, Off-Lock Single Probe & Deferred `@MainThread` Maps Init (`REQ-STB-031.1`)*: `GoogleMapsAvailabilityGuard` SHALL expose `@JvmStatic fun prewarmAndInitializeAsync(context: Context)` and `val readinessState: StateFlow<MapsReadinessState>` (`WARMING_UP`, `READY`, `UNAVAILABLE`). `prewarmAndInitializeAsync` SHALL short-circuit via an O(1) `@Volatile` fast-path on latched `cachedReady == false`, `mapsInitialized && cachedReady == true`, or `prewarmInFlight`, fence stale background callbacks with a monotonic `stateGeneration` counter, pre-warm `appContext.getExternalFilesDirs(null)`, `appContext.getExternalFilesDir(OfflineMapStorage.MAPS_DIR_NAME)`, `appContext.getExternalCacheDirs()`, `appContext.cacheDir`, and `appContext.filesDir` (each `runCatching`-wrapped) plus the GMS probe **outside** `probeLock` on `backgroundExecutor` (inline when `sdkIntProvider() == 0` or `Build.FINGERPRINT.equals("robolectric", ignoreCase = true)`; dedicated single-threaded daemon `ExecutorService` on real Android & `emulator-5554`), re-check `stateGeneration` on commit, and—strictly after pre-warm + single GMS probe succeed—post `@MainThread safeInitialize` (`probeAlreadyPassed = true`, `1×` total probe) via `mainThreadPoster`, updating `readinessState` to `READY` or `UNAVAILABLE`. Silent retries from prior transient `UNAVAILABLE` (`cachedReady == null`) SHALL keep `_readinessState == UNAVAILABLE` during probing and transition directly `UNAVAILABLE -> READY` on recovery without flickering `WARMING_UP`.
  2. *Non-Blocking Startup & Recovery Wiring (`REQ-STB-031.2`)*: `TrainingApplication.onCreate()` (`:1541`), `MainActivityWithNavigation.onCreate()` (`:478`), and `MainActivityWithNavigation.onActivityResult(REQUEST_INSTALL_GOOGLE_PLAY_SERVICE)` (`:749-750`, after `invalidateCache()`) SHALL call `GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(...)` instead of synchronous main-thread `safeInitialize(...)`.
  3. *Reactive Non-Blocking Compose Readiness Gate & Static Warmup Placeholder (`REQ-STB-031.3`)*: `GoogleMapsAvailabilityGuard.kt` SHALL expose `@Composable fun rememberGoogleMapsReadinessState(): MapsReadinessState` (returning `UNAVAILABLE` immediately in `LocalInspectionMode.current`, collecting `readinessState`, and unconditionally triggering `prewarmAndInitializeAsync(context)` in `LaunchedEffect(context)` for transient auto-recovery while `@Volatile` fast-path short-circuits terminal/in-flight states) and static, non-animating `GoogleMapsWarmingUpPlaceholder(modifier, onClick)` (theme-aware dark `TTColor.DarkMapCanvas` / light `surfaceVariant`, subtle low-alpha `Icons.Default.Map` icon, `testTag("google_maps_warming_up_placeholder")`, zero infinite animations or new strings). All 7 `GoogleMap(...)` hosts (`ATrainingTrackerMap`, `PathPreviewMap`, `PeriodSummaryCard`, `ManualClusterScreen`, `LapEditBottomSheet`, `KnownLocationsScreen`/`KnownLocationThumbnailMap`, `EditKnownLocationDialog`/`LocationMiniMap`) and all 5 `isPlayAvailable` screen providers (`TrackOnMapScreen`, `PeriodsScreen`, `RacesAndEpicsScreen`, `WorkoutSummariesTabbedScreen`, `WorkoutClustersScreen`) SHALL gate reactively on `rememberGoogleMapsReadinessState()` (`LapEditBottomSheet` maps `!isPlayServiceAvailable || readinessState == UNAVAILABLE` $\rightarrow$ `GoogleMapsUnavailablePlaceholder`, `WARMING_UP` $\rightarrow$ `GoogleMapsWarmingUpPlaceholder`, `READY` $\rightarrow$ `GoogleMap`). While `WARMING_UP`, full-map hosts render `GoogleMapsWarmingUpPlaceholder` (without firing `ATrainingTrackerMap.onSnapshotError` or calling `CameraUpdateFactory`/`BitmapDescriptorFactory`/`GoogleMap`), preview/mini-map hosts render their existing Canvas fallbacks, and list screens keep `isPlayAvailable = state != UNAVAILABLE` to avoid card height shifts.
  4. *Graceful I/O Degradation, State Synchronization & `REQ-STB-029` Preservation (`REQ-STB-031.4`)*: Storage pre-warm failures SHALL log a warning and still proceed to deferred Maps init without stranding `readinessState` in `WARMING_UP`. `isGoogleMapsReady` (when latching `cachedReady = false`), `safeInitialize`, `recordFailureAndMarkUnavailable`, `invalidateCache`, `setReadyForTesting`, and `resetForTesting` SHALL synchronize `readinessState` and bump `stateGeneration` on invalidation/failure/reset. All `REQ-STB-029` GrapheneOS `gmscompat`, transient non-`SUCCESS` auto-recovery, `CleanupMapView`, `liteMode(true)`, and Offline OSM `TileOverlay` invariants SHALL remain intact.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines startup timing & Compose reactivity of `REQ-STB-029` (`REQ-STB-029.2`, `REQ-STB-029.3`) targeting `GoogleMapsAvailabilityGuard.kt`, `TrainingApplication.java`, `MainActivityWithNavigation.kt`, and Compose map hosts via net-new `REQ-STB-031` without deleting `REQ-STB-029`.
  2. *Historical Origin & Commit Trace*: `ATT-9880` (`2d3dab74`, `2026-11-28/29`) introduced `GoogleMapsAvailabilityGuard` to eliminate GrapheneOS `gmscompat` crashes.
  3. *Root Reason for Existing Formulation*: `ATT-9880` replaced raw `MapsInitializer.initialize(...)` in-place with synchronous `@MainThread safeInitialize(...)` and static `remember(context) { isGoogleMapsReady(context) }` before Crashlytics surfaced the Android 12 Xiaomi FUSE `ContextImpl.mSync` lock-contention ANR.
  4. *Preservation of Core Invariants*: Preserves 100% of `REQ-STB-029` (`isGoogleMapsReady`, `@MainThread safeInitialize`, GrapheneOS NPE catch/report, transient non-`SUCCESS` recovery, `CleanupMapView.onStart()`, `MapUtils.vectorToBitmap`, `LocalInspectionMode`-first ordering, `GoogleMapsUnavailablePlaceholder`, and `resetForTesting()`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* cold start calling `prewarmAndInitializeAsync(ctx)` concurrently, *When* storage pre-warm is pending, *Then* `MapsInitializer.initialize()` is NOT invoked, `readinessState == WARMING_UP`, and once pre-warm finishes, `MapsInitializer` runs once on main thread and `readinessState` becomes `READY`.
  • *Given* `readinessState == WARMING_UP`, *When* `ATrainingTrackerMap` (`shouldTakeSnapshot = true`), `ManualClusterScreen`, `LapEditBottomSheet`, `PeriodSummaryCard`, `PathPreviewMap`, or `LocationMiniMap` composes, *Then* zero `GoogleMap`/`CameraUpdateFactory` calls run, `GoogleMapsWarmingUpPlaceholder` (or Canvas) renders without `"Google Maps is unavailable"` copy or premature `onSnapshotError`, and transitioning to `UNAVAILABLE` reactively shows `GoogleMapsUnavailablePlaceholder` and fires `onSnapshotError`.
  • *Given* `storagePrewarmer` throws `SecurityException`/`IOException`, or `invalidateCache()`/`recordFailureAndMarkUnavailable()` fires mid-pre-warm, *Then* healthy devices still reach `READY` and stale callbacks are fenced by `stateGeneration`.
- **Invariants**: Zero synchronous `MapsInitializer.initialize()` in `TrainingApplication.onCreate()` or `MainActivityWithNavigation.onCreate()`; zero `waitForIdle()` hangs or Robolectric/JVM thread races; `GoogleMapsAvailabilityGuard.kt <= 420` LoC; `CleanupMapView`, `liteMode(true)`, and Offline OSM `TileOverlay` unchanged.

---

### REQ-STB-032: Map Tab Camera Position Preservation Across `CleanupMapView` Teardown (`ATT-9907`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-032`
- **System Requirement(s)**: Derived (SW-only) — Preserves live tracking map camera position across inactive-tab `CleanupMapView` teardown/recreation without animated zoom-in from world/overview zoom while keeping `REQ-STB-028` memory cleanup and `REQ-STB-031` readiness gating intact (`SYSREQ-TRK-001`, `SYSREQ-TRK-003`).
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Implementation**: `MapCameraPersistence.kt`, `ATrainingTrackerMap.kt`, `MapBehaviors.kt`, `TrackingViewModel.kt`, `TrackingTabGridContent.kt`, `SensorGridScreen.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: During PO Abnahme of `ATT-9827` on Pixel 10, switching away from the Tracking `Map` tab and back triggered `CleanupMapView` teardown (`REQ-STB-028.1`), discarding `rememberCameraPositionState`, creating a fresh `MapView` without `GoogleMapOptions.camera(...)` at `(0, 0) zoom 0` -> `DEFAULT_INITIAL_ZOOM = 14.0f`, and running a `400 ms` `followMeController` zoom-in animation to `20.0f / tilt 70°` on every tab switch (`ATT-9907`).
- **Description**:
  1. *Validated Per-Tab Camera State Capture (`REQ-STB-032.1`, `MapCameraPersistence.kt`, `TrackingViewModel.kt`, `TrackingTabGridContent.kt`, `SensorGridScreen.kt`, `ATrainingTrackerMap.kt`)*: `TrackingViewModel` SHALL retain a per-tab `@Volatile var savedMapCameraState: SavedMapCameraState?` (outside `TrackingScreenState`/`TrackingMapState` so saving triggers 0 recompositions). When `ATrainingTrackerMap` disposes on tab switch or orientation change, `DisposableEffect.onDispose` SHALL capture `cameraPositionState.position` plus the active Follow-Me telemetry snapshot `(currentLocation, userBearing, userSpeed)` only when `isPersistableCameraPosition(pos)` holds (`zoom > 0f`, finite zoom/tilt/bearing, valid non-Null-Island `target`).
  2. *Frame-0 Native Seeding & No World-View Flash (`REQ-STB-032.2`, `MapCameraPersistence.kt`, `ATrainingTrackerMap.kt`)*: `resolveInitialCameraPosition(...)` SHALL restore `savedCameraState.cameraPosition` verbatim when telemetry is unchanged or non-Follow-Me, seed directly at live `currentLocation` with preserved/Follow-Me zoom, tilt, and bearing when moving or on first Follow-Me open (eliminating `14.0f` city-overview resets), and preserve `EXPLICIT_BOUNDS` screens untouched. `ATrainingTrackerMap` SHALL pass the resolved `CameraPosition` to BOTH `rememberCameraPositionState` AND `GoogleMap(..., googleMapOptionsFactory = { createInitialGoogleMapOptions(initialCameraPosition) })`.
  3. *Instant First Follow-Me Snap, Manual-Pan Preservation & Bounds-Fit Guard (`REQ-STB-032.3`, `MapBehaviors.kt`)*: `followMeController` SHALL accept `restoredCameraState: SavedMapCameraState? = null`: when restored Follow-Me inputs still match `(currentLocation, bearing, speed)`, it SHALL skip redundant re-animation (preserving settled Follow-Me and manual pan/zoom verbatim until new telemetry arrives); on first live Follow-Me sync after mount (first open or movement while away), it SHALL snap instantaneously via `cameraPositionState.move(...)` before resuming smooth `400 ms` `animate(...)` on subsequent 1-Hz ticks. `MapBoundsController` SHALL honor `skipInitialAutoFit` when restoring a saved camera.
  4. *`ATT-9827` Teardown, `ATT-9903` Readiness Gate & Offline OSM Parity (`REQ-STB-032.4`)*: Inactive Tracking tabs SHALL continue tearing down `CleanupMapView.onDestroy()` (`REQ-STB-028.1`), gating inactive upstream flows (`REQ-STB-028.4`), preserving `rememberGoogleMapsReadinessState()` (`REQ-STB-031`), keeping `SensorGridScreen` recomposition-isolated (`REQ-UI-2793`), and providing identical camera preservation across Google Maps and Offline OSM `TileOverlay` (`REQ-MAP-071.4`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-032` (`REQ-STB-032.1`–`.4`), direct PO follow-up to `REQ-STB-028` (`ATT-9827`).
  2. *Historical Origin & Commit Trace*: `ATT-9827` (`REQ-STB-028.1`/`.4`) introduced `CleanupMapView` teardown on inactive tabs to eliminate `66.81 MiB` detached `MapView` memory leaks.
  3. *Root Reason for Existing Formulation*: `ATrainingTrackerMap` kept `rememberCameraPositionState` composition-local and omitted `googleMapOptionsFactory`, assuming `MapView` stayed mounted across tab switches.
  4. *Preservation of Core Invariants*: Preserves 100% of `CleanupMapView` teardown, `beyondViewportPageCount = 0`, 3-mode `TrackingMapStateFlowBuilder` gating, `REQ-STB-031` async readiness gate, `SensorGridScreen` zero-recomposition isolation, and `EXPLICIT_BOUNDS` screens.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the user views the Tracking `Map` tab (Google Maps or Offline OSM), switches to another tab (`CleanupMapView.onDestroy()` executes), and returns, *When* the Map tab remounts, *Then* `GoogleMapOptions` and `CameraPositionState` seed directly at the preserved `CameraPosition` (or current location at Follow-Me zoom/tilt via `move`) with zero zoom-in from world view or zoom `14.0f`.
  • *Given* invalid/uninitialized `(0, 0) zoom 0` camera state on premature dispose, *When* `updateSavedMapCameraState` is called, *Then* any previously valid saved camera state is preserved untouched.
  • *Given* stationary GPS after a user manually pans/zooms and switches tabs, *When* returning to the Map tab, *Then* `followMeController` skips redundant re-animation and preserves the manual camera until new telemetry arrives.
- **Invariants**: `CleanupMapView.onDestroy()` still fires on every tab leave; `TrackingViewModel.kt <= 1,420` LoC; `SensorGridScreen.kt <= 1,945` LoC; `Localization Parity: N/A - 0 UI string changes`.

### REQ-STB-033: Non-Blocking Android 16 Cold Start, O(N) Bike Bell Synthesis & Sweep Timeout Detection (`ATT-9893`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-033`
- **System Requirement(s)**: Derived (SW-only) — Eliminates Android 16 (API 36) cold-start Frame-1 main-thread freezes (`20 s+`) and `10 s+` splash-screen timeouts while preserving Bike Bell acoustic fidelity, startup recovery, and Multi-OS sweep observability (`SYSREQ-TRK-001`).
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Implementation**: `BikeBellAudioSynthesizer.kt`, `TrackingTabsViewModel.kt`, `MainActivityWithNavigation.kt`, `TrainingApplication.java`, `tools/run_multi_os_emulator_sweep.py`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: In KW48 emulator sweep (`2026-11-29_sweep.md`) and live read-only profiling on `Pixel_7_Android_36` (API 36, post-`ATT-9903`), `MainActivityWithNavigation` froze on Frame 1 for `23.7 s` (`Status: timeout` on `am start -W`, stuck on Android 16 Splash Screen) because `TrackingTabsViewModel.<init>` eagerly instantiated `BikeBellAudioSynthesizer(application)` on the main thread (`~22.8M` double `Math.exp`/`Math.sin` calls inside `synthesizeRollPcm`'s $O(N \times K)$ loop + `AudioTrack` Binder IPC = `20.06 s` on cold un-JITted ART), compounded by synchronous `GooglePlayServicesUtil.isGooglePlayServicesAvailable()` in `MainActivityWithNavigation.onCreate()` and duplicate `SecureZipExtractor.purgeStaleStagingDirs()` in `TrainingApplication.onCreate()` (`ATT-9893`).
- **Description**:
  1. *O(N) Complex-Phasor & Wavetable Bike Bell PCM Synthesis (`REQ-STB-033.1`, `BikeBellAudioSynthesizer.kt`)*: `synthesizeDoubleStrikePcm(sampleRate)` and `synthesizeRollPcm(sampleRate)` SHALL use an O(1)-per-sample damped complex-phasor recurrence and 2-template wavetable superposition (even `FUNDAMENTAL_FREQ` / odd `STRIKE_2_FUNDAMENTAL`, exact integer-stride fast path for `48 kHz` and O(N) phasor fallback for arbitrary sample rates, `>= 1.5 s` tail cutoff). `calculateStrikeSample()` and `calculateRollStrikeSample()` SHALL remain analytically unchanged (`1e-12` parity per `REQ-PRO-137.3`), with `<= 1 LSB` 16-bit PCM error and `< 500 ms` combined JVM synthesis.
  2. *Lazy & Off-Main-Thread Bike Bell Initialization (`REQ-STB-033.2`, `TrackingTabsViewModel.kt`)*: When `bikeBellAudioSynthesizer == null`, `TrackingTabsViewModel.<init>` SHALL perform zero audio synthesis or `AudioTrack` allocation; a thread-safe non-blocking lazy holder (constructing outside `bellSynthesizerLock`, atomically checking `isCleared` and `_bikeBellSynthesizer != null` inside `synchronized(bellSynthesizerLock)`, and closing late/losing duplicates outside the lock) SHALL pre-warm asynchronously on `bellPrewarmDispatcher` (`Dispatchers.Default`) via `trackingViews.onEach` strictly when any tab has `showBikeBell == true` (guarding `bellPrewarmJob` under `bellSynthesizerLock` and catching/logging non-`CancellationException` failures), create on-demand on `triggerBellRing()`/`triggerBellRoll()`, keep `stopBellRoll()` non-instantiating, and atomically detach/cancel/close under `bellSynthesizerLock` in `onCleared()` (cancelling/closing outside the lock).
  3. *Isolated Non-Blocking Startup GMS Check & Deduplicated Staging Purge (`REQ-STB-033.3`, `MainActivityWithNavigation.kt`, `TrainingApplication.java`)*: `MainActivityWithNavigation.onCreate()` SHALL query `GooglePlayServicesUtil.isGooglePlayServicesAvailable(applicationContext)` in its own isolated `lifecycleScope.launch(ioDispatcher)` coroutine (decoupled from `WorkoutRepository`/`WorkoutClusterRepository` backfill triggers, wrapped in `runCatching`) and hop to `Dispatchers.Main.immediate` (guarded by `!isFinishing && !isDestroyed`) to construct/show `getErrorDialog(...)` only when `status != ConnectionResult.SUCCESS`. `TrainingApplication.onCreate()` SHALL remove the redundant `SecureZipExtractor.purgeStaleStagingDirs(this)` call at `:1501` already executed by `RestoreJournalManager.recoverInterruptedRestoreIfNecessary(this)` (`:1504`).
  4. *API 36 Post-Boot Settle & `am start -W` Timeout Detection (`REQ-STB-033.4`, `tools/run_multi_os_emulator_sweep.py`)*: `tools/run_multi_os_emulator_sweep.py` SHALL expose `resolve_post_boot_settle_seconds(sdk_int: int) -> float` (`30.0 s` for `sdk_int >= 36`, `15.0 s` otherwise) and fail fast with `RuntimeError` whenever `am start -W` outputs `"Status: timeout"`. Live `Pixel_7_Android_36` cold `am start -W` SHALL complete with `Status: ok` in `< 10 s`, zero ANRs/crashes, and rendered non-splash UI.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-033` (`REQ-STB-033.1`–`.4`), preserving `REQ-UI-421.4`, `REQ-PRO-137.3`, `REQ-STB-031`, and `REQ-PRO-135`.
  2. *Historical Origin & Commit Trace*: `ATT-5282` (`REQ-UI-421.4`) synthesized bell PCM eagerly in `BikeBellAudioSynthesizer.<init>` and `TrackingTabsViewModel.<init>`; `ATT-6035` (`REQ-PRO-137.3`) consolidated `calculateFiveModeSample`; `ATT-8222`/`ATT-9319` (`REQ-PRO-135`) added the Multi-OS sweep runner.
  3. *Root Reason for Existing Formulation*: Eager construction aimed for zero-latency first tap without anticipating `22.8M` cold-start transcendentals on un-JITted Android 16 ART when `showBikeBell == false`.
  4. *Preservation of Core Invariants*: Preserves `calculateStrikeSample`/`calculateRollStrikeSample` (`1e-12`), `<= 1 LSB` acoustic timbre, 3-stage escalation (`REQ-UI-421.5`), speaker routing & alarm boost/restore, GMS install dialog on missing Play Services, `RestoreJournalManager` stale staging purge, and `REQ-PRO-135` fail-closed sweep rules.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `48 kHz` and `44.1 kHz` sample rates, *When* `synthesizeDoubleStrikePcm` and `synthesizeRollPcm` run, *Then* every 16-bit PCM sample is within `<= 1 LSB` of the analytical reference and combined `48 kHz` synthesis finishes in `< 500 ms` on JVM.
  • *Given* `TrackingTabsViewModel` with `bikeBellAudioSynthesizer = null` and `showBikeBell == false`, *When* constructed and cleared, *Then* `bellSynthesizerFactory` executes `0` times; when `showBikeBell == true`, it pre-warms asynchronously once off-main-thread and `onCleared()` closes any in-flight instance without leaking `AudioTrack`.
  • *Given* `MainActivityWithNavigation.onCreate()` and `TrainingApplication.onCreate()`, *Then* GMS availability runs on `ioDispatcher` without main-thread Binder IPC, and staging cleanup executes strictly once via `RestoreJournalManager`.
  • *Given* `Pixel_7_Android_36` (`fr`) and `tools/run_multi_os_emulator_sweep.py`, *Then* `sdk=36` settles `30.0 s`, `Status: timeout` fails fast, and live cold `am start -W` succeeds (`Status: ok`, `< 10 s`, `0` ANRs/crashes).
- **Invariants**: `BikeBellAudioSynthesizer.kt <= 590` LoC; `TrackingTabsViewModel.kt <= 740` LoC; `MainActivityWithNavigation.kt <= 1,245` LoC; `TrainingApplication.java <= 1,995` LoC (`0` new PMD issues); `tools/run_multi_os_emulator_sweep.py <= 1,195` LoC; `Localization Parity: N/A - 0 UI string changes`.

### REQ-TST-005: Extended Deterministic On-Device `androidTest` Suite (Golden E2E Workout Flow, Lifecycle Resilience, Deep Multi-Locale Compose UI & Weekly Execution) (`ATT-9922`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-TST-005`
- **System Requirement(s)**: Derived (SW-only) — Extends real Android ART instrumented verification on `emulator-5554` to cover end-to-end workout recording, configuration/lifecycle resilience, and deep multi-locale Compose UI rendering where JVM/Robolectric tests are blind (`SYSREQ-TRK-005`, `SYSREQ-TRK-006`, `SYSREQ-TRK-013`).
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Implementation**: `app/build.gradle`, `MultiLocaleUiSweepAndroidTest.kt`, `GoldenWorkoutE2eAndroidTest.kt`, `ActivityLifecycleResilienceAndroidTest.kt`, `ComposeLayoutAuditHelper.kt`, `DeepSubscreensMultiLocaleComposeAndroidTest.kt`, `DialogsMultiLocaleComposeAndroidTest.kt`, `docs/management/qa_plan.md`, `docs/engineering/emulator_sweeps/README.md`, `tools/jira_util.py`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: With 1,429+ JVM/Robolectric unit test files and only 6 `app/src/androidTest/` files, real Android ART runtime behavior, `MainActivityWithNavigation` + `TrackerService` lifecycle/config-change edges, full Start→Sample→Pause→Resume→Stop→List→Detail flows, and real Compose font/DPI/landscape layout rendering across deep sub-screens and dialogs in stress locales (`de`, `pl`) lacked deterministic on-device instrumented coverage (`ATT-9922`).
- **Description**:
  1. *Golden E2E Workout Lifecycle Instrumented Flow (`REQ-TST-005.1`, `GoldenWorkoutE2eAndroidTest.kt`)*: An `AndroidJUnit4` instrumented test SHALL launch `MainActivityWithNavigation`, start active tracking (`REQUEST_START_TRACKING`), record live/simulated samples into SQLite (`WorkoutSamplesDatabaseManager`), pause (`REQUEST_PAUSE_TRACKING` → `TrackingMode.PAUSED`), resume (`REQUEST_RESUME_FROM_PAUSED` → `TrackingMode.TRACKING`), record additional samples, stop (`REQUEST_STOP_TRACKING` + `WorkoutPostProcessingCoordinator` drain), verify the persisted summary (`FINISHED = 1`, sample count `> 0`), navigate to Workout List (`R.id.drawer_workouts`) confirming the workout is listed, open Workout Detail (`NavRoutes.workouts(workoutId = id)`) confirming crash/ANR-free rendering, and delete strictly the synthetic workout in `finally`.
  2. *Real Android Configuration-Change & Background/Foreground Resilience (`REQ-TST-005.2`, `ActivityLifecycleResilienceAndroidTest.kt`)*: An `AndroidJUnit4` instrumented test SHALL verify that an active tracking session (`TrackerService.isRunning()`, `TrainingApplication.isTracking()`, unchanged `activeWorkoutId`) survives Activity recreation (`scenario.recreate()`), Portrait↔Landscape orientation rotation, runtime locale switching (`en` → `de` → restore), and background-to-foreground transitions (`Lifecycle.State.RESUMED → CREATED → RESUMED`, also preserving selected navigation destination) without crashes or ANRs.
  3. *Expanded Multi-Locale Real Compose Rendering & Deep Sub-Screen/Dialog/Landscape Audit (`REQ-TST-005.3`, `MultiLocaleUiSweepAndroidTest.kt`, `DeepSubscreensMultiLocaleComposeAndroidTest.kt`, `app/build.gradle`)*: `MultiLocaleUiSweepAndroidTest` SHALL expand core drawer navigation coverage (`Races & Epics`, `Clusters`, `Routes`, `Equipment`, `Advanced Tuning`, `Morning HRV`, `Offline Maps`) while remaining fast for 12-run multi-OS sweeps (`REQ-PRO-135.5`). Companion `DeepSubscreensMultiLocaleComposeAndroidTest` (using `androidx.compose.ui:ui-test-junit4` in `androidTestImplementation`) SHALL render and layout-audit deep sub-screens, dialogs, detail views, and Landscape layouts — specifically `Workout Detail` / `Track-on-Map` / Telemetry charts, `Races & Epics`, `Clusters`, `Routes` / `Offline Maps`, `Equipment` / `EditEquipmentDialog`, `Advanced Tuning` expanded categories, `PairingProtocolBottomSheet` / `EditDeviceDialog`, `LapEditBottomSheet`, and Landscape layouts — in stress locales (`de`, `pl`), verifying zero crashes, zero mid-word/orphan wrapping on single-line labels, zero horizontal container clipping, and zero status-bar overlap.
  4. *Weekly Execution Integration & Daily Schicht Speed Isolation (`REQ-TST-005.4`, `docs/management/qa_plan.md`, `docs/engineering/emulator_sweeps/README.md`, `tools/jira_util.py`)*: Weekly verification guidance (`qa_plan.md` §7.1, `emulator_sweeps/README.md`) and `ensure-weekly-reviews` ticket templates (`tools/jira_util.py`) SHALL document running the full `./gradlew connectedDebugAndroidTest` suite on `emulator-5554` (wrapped inside `python3 tools/agent_emulator.py exec --ensure -- ...` per `Rule 9.3`) during weekly and pre-release verification while keeping daily `Schicht` loops fast (`Rule 7.5` Tier-1 targeted JVM tests + `:app:compileDebugAndroidTestKotlin` only when `androidTest/` changes).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-TST-005` (`REQ-TST-005.1`–`.4`), extending `REQ-TST-004` (`emulator-*`-only guardrail) and `REQ-PRO-135.5` (`MultiLocaleUiSweepAndroidTest`).
  2. *Historical Origin & Commit Trace*: `ATT-6737` introduced `AppSmokeAndroidTest`; `ATT-8222`/`ATT-9498` introduced and stabilized `MultiLocaleUiSweepAndroidTest` for `tools/run_multi_os_emulator_sweep.py`; `ATT-9520` added `SystemInterfaceIntegrationAndroidTest`.
  3. *Root Reason for Existing Formulation*: Earlier instrumented tests focused on smoke/interface probes and top-level drawer sweeps to minimize CI latency, omitting full workout persistence E2E, config-change survival, and deep Compose dialog/landscape layout audits.
  4. *Preservation of Core Invariants*: Zero changes to `app/src/main/` production behavior; all existing 6 `androidTest` suites remain intact and passing; `MultiLocaleUiSweepAndroidTest` stays fast for `run_multi_os_emulator_sweep.py`; non-destructive cleanup strictly deletes only test-created rows (`Rule 7.7`); daily `Schicht` Tier-1 loops remain fast (`Rule 7.5`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `emulator-5554` (`REQ-TST-004`), *When* `GoldenWorkoutE2eAndroidTest` runs Start→Samples→Pause→Resume→Stop→Workout List→Workout Detail, *Then* `TrackerService` persists `FINISHED = 1` + sample rows, Workout List & Detail render cleanly with zero crashes/ANRs, and synthetic data is cleaned up.
  • *Given* an active tracking session on `emulator-5554`, *When* `ActivityLifecycleResilienceAndroidTest` recreates `MainActivityWithNavigation`, rotates Portrait↔Landscape, switches locale `en`↔`de`, and cycles `RESUMED→CREATED→RESUMED`, *Then* `TrackerService` stays running with identical `activeWorkoutId` and zero crashes.
  • *Given* stress locales `de` and `pl` in Portrait and Landscape, *When* `DeepSubscreensMultiLocaleComposeAndroidTest` and `MultiLocaleUiSweepAndroidTest` execute on `emulator-5554`, *Then* all core drawer screens, deep sub-screens, dialogs, detail views, and landscape layouts render with zero crashes, zero single-line mid-word/orphan wraps, zero clipping, and zero status-bar overlap.
  • *Given* repeated runs of `./gradlew connectedDebugAndroidTest` inside `agent_emulator.py exec --ensure`, *Then* 100% of instrumented tests pass deterministically with `0` flakes across repeated runs, and weekly execution guidance is documented without adding emulator latency to daily `Schicht` loops.
- **Invariants**: Zero `app/src/main/` production edits; `0` Detekt violations across all new/modified `androidTest` `.kt` files; `0` flakes across repeated emulator runs; `Localization Parity: N/A - 0 UI string changes`.

### REQ-STB-034: LiveWorkoutSession Numerical & Snapshot Integrity, AutoPauseManager Visibility & Non-Paused RR Capture, and SampleClockSynchronizer Per-Future Lock-Free FIFO Safety (`ATT-9942`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-034`
- **System Requirement(s)**: Derived (SW-only) — Hardens live workout telemetry sanitization, ECG HRV capture, auto-pause lock isolation, and FIFO startup/shutdown executor safety (`SYSREQ-TRK-001`).
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Implementation**: `LiveWorkoutSession.java`, `AutoPauseManager.kt`, `SampleClockSynchronizer.kt`, `TrackerService.java`, `MultisportLapCoordinator.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Independent dual-vendor code review of `tracker/` (`ATT-8313`: `G-13`, `G-06`, `G-04`/`CON-03`/`CON-08`, `G-08`/`ARC-06`, `G-03`/`CON-05`/`CON-06`) identified four live-recording corruption and concurrency defects: non-finite `Double.NaN`/Infinity poisoning `LiveWorkoutSession` averages and unguarded initial stream altitudes/Case A `last` shifts/mutable `RunningStats` publication; `TrackerService` dropping ECG RR beats in non-paused `SENSOR_LOST`/`PAUSE_DEBOUNCE_PENDING` states with TOCTOU `mWorkoutID` reads, non-volatile `mLastRrFlushTimeMs`, and missing stop-time detachment; `AutoPauseManager` holding `@Synchronized` across `ToneGenerator` IPC and exposing non-volatile `currentState`; and `SampleClockSynchronizer` executing `dbExecutor.execute()` inside `pendingInitLock` without `RejectedExecutionException` handling or per-future queue isolation while `REQUEST_PAUSE_TRACKING` and init-gated DB writes bypassed the FIFO barrier (`ATT-9942`).
- **Description**:
  1. *`LiveWorkoutSession` Numerical Guards, Case A `last` Shift & Immutable Snapshots (`REQ-STB-034.1`, `LiveWorkoutSession.java`)*: `addSample()` and `RunningStats.addValue()` MUST reject `!Double.isFinite(value)` returning `0` without mutating stats or spatial anchors; `recordStreamPoint()` MUST reject non-finite or out-of-range (`< -500.0` or `> 9000.0`) initial altitude when `sampledAltitudes.isEmpty()` (holding last valid only when non-empty) and skip non-finite `distance`/`latLng`; `applyRetroactiveAltitudeCorrection()` MUST reject `!Double.isFinite(offset)` and shift `altStats.last += offset` in unbounded Case A when samples exist; `getSensorStats()` SHALL return an unmodifiable map of detached immutable `RunningStats` snapshots (throwing `UnsupportedOperationException` on `addValue`/`rehydrate`).
  2. *Non-Paused RR Capture Gating, Atomic Flush & Stop Detachment (`REQ-STB-034.2`, `TrackerService.java`, `AutoPauseManager.kt`)*: `AutoPauseState.isPaused()` SHALL return `true` strictly for `AUTO_PAUSED` and `MANUAL_PAUSED`. `mRrBeatListener.onRrBeat()` and `maybeFlushLiveRrQueue()` SHALL gate on `!mIsStopping && !state.isPaused()` (capturing/flushing ECG beats in `TRACKING`, `SENSOR_LOST`, and `PAUSE_DEBOUNCE_PENDING` while excluding optical PPI and paused states), snapshot `mWorkoutID` once in `onRrBeat()` and `flushLiveRrQueueAsync()`, use `AtomicLong` for `mLastRrFlushTimeMs`, detach `mRrBeatListener` in `stopTrackingControllersAndTransientState()`, guard `onServiceConnected()` attachment on `!mIsStopping`, and idempotently re-attach in `onStartCommand()` when `mBanalService != null`.
  3. *`AutoPauseManager` `@Volatile` Visibility & Lock-Free Audio IPC (`REQ-STB-034.3`, `AutoPauseManager.kt`)*: `currentState` and companion state properties MUST be `@Volatile`; `evaluateTick()` MUST delegate state transitions to `@Synchronized` pure in-memory helpers and invoke `audioNotifier.playTone()` strictly outside the monitor (`!Thread.holdsLock(this)`).
  4. *`SampleClockSynchronizer` Per-Future Lock-Free FIFO & Executor Rejection Safety (`REQ-STB-034.4`, `SampleClockSynchronizer.kt`, `TrackerService.java`, `MultisportLapCoordinator.kt`)*: `enqueueAfterInit()` MUST key pending queues per `CompletableFuture<Void>` (`IdentityHashMap`) with a serialized per-bucket drainer loop that invokes `dbExecutor.execute()` and `onInitFailure` strictly outside `pendingInitLock`, preserves Window A & Window B FIFO ordering, and catches `RejectedExecutionException` cleanly. `TrackerService` SHALL route `REQUEST_PAUSE_TRACKING`, `mAltitudeCorrectionReceiver`, `onSearchingFinished`, `onUserSelectedSportTypeChanged`, `recordWorkoutStart`, and `MultisportLapCoordinator.onMultisportTransitionIntent` through `enqueueAfterInit()`, and guard `START_NORMAL` DB init and `applyResumedState` rehydration against `RejectedExecutionException`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-034` (`REQ-STB-034.1`–`.4`), preserving `REQ-CON-017`, `REQ-TRK-047.2`, `REQ-FIL-018.2`, `REQ-HRV-051.4`, `REQ-TRK-018`, `REQ-TRK-028`, and `REQ-TRK-099.3`.
  2. *Historical Origin & Commit Trace*: `ATT-38`/`ATT-499`/`ATT-3987` built `LiveWorkoutSession`; `ATT-45`/`ATT-3984` built `AutoPauseManager`; `ATT-6716`/`ATT-8672` added live RR queuing and optical isolation; `ATT-9788` introduced `SampleClockSynchronizer.enqueueAfterInit()`.
  3. *Root Reason for Existing Formulation*: Initial implementations assumed finite sensor streams, single active `mTableInitializationFuture`, and `AutoPauseState.TRACKING` as the sole non-paused state without accounting for indoor-trainer `SENSOR_LOST`, concurrent `ToneGenerator` IPC blocking, or `mDbExecutor` shutdown races.
  4. *Preservation of Core Invariants*: Preserves `[-500, 9000]` m & `30 m/s` bounds, epoch-bounded Case A/B calibration, optical PPI exclusion, manual-pause mutex precedence, Window A/B FIFO startup ordering, `RunningStats` read-field compatibility, and `TrackerService.java <= 3,220` LoC.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `LiveWorkoutSession` receiving `NaN`/`Infinity`, an out-of-range first stream altitude, or Case A calibration, *Then* stats remain finite, invalid initial altitude is rejected, Case A shifts `altStats.last`, and `getSensorStats()` returns detached immutable snapshots.
  • *Given* `TrackerService` in `SENSOR_LOST` or `PAUSE_DEBOUNCE_PENDING` vs paused/stopping, *Then* ECG RR beats queue and flush in non-paused states with single-read `workoutId` & `AtomicLong` flush timestamp, drop when paused/stopping, detach on stop, and re-attach on rapid restart.
  • *Given* `AutoPauseManager.evaluateTick()` triggering `AUTO_PAUSE`/`AUTO_RESUME`, *Then* `currentState` is `@Volatile` and `audioNotifier.playTone()` executes with `!Thread.holdsLock(manager)`.
  • *Given* overlapping `CompletableFuture`s and a shut-down `dbExecutor`, *Then* `SampleClockSynchronizer.enqueueAfterInit()` drains each future strictly FIFO outside `pendingInitLock`, routes `RejectedExecutionException` to `onInitFailure`, and orders `REQUEST_PAUSE_TRACKING` and init-gated writes strictly after `mTableInitializationFuture`.
- **Invariants**: `TrackerService.java <= 3,218 / 3,220` LoC (`3,217` actual); `LiveWorkoutSession.java <= 760`, `AutoPauseManager.kt <= 710`, `SampleClockSynchronizer.kt <= 390`, `MultisportLapCoordinator.kt <= 820`; `0` new `:app:pmdMain` or `:app:detekt` issues; `Localization Parity: N/A - 0 UI string changes`.

---

### REQ-PRO-142: Unreleased `develop` Integration Baseline, `Erledigt`-Only Release Gate, Automatic REQ/TST Revert on PO Rejection & Weekly PO Review Deviation Surfacing (`ATT-9516`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-141`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/baseline_manager.py`, `tools/verify_requirement_governance.py`, `tools/po_weekly_session.py`, `tools/method_scorecard.py`, `tools/sprint_metrics.py`, `.agents/rules/aspice_governance.md`, `docs/management/cm_plan.md`, `.agents/skills/release-manager/SKILL.md`, `.agents/skills/sprint-planner/SKILL.md`, `.agents/skills/schicht-orchestrator/SKILL.md`
- **Localization Parity**: `N/A - Python tooling & governance docs only`
- **Rationale**: Independent ASPICE 4.0 Audit Finding `C-02` (`2026-11-21_claude_aspice_audit.md`: `SUP.10`, `SUP.9`, `GP 2.1.6`, `SUP.8`) identified three governance gaps: (1) `develop` receives Stage-6-verified `Final Review (Human)` commits before PO acceptance (`Erledigt`), requiring explicit baseline separation and a hard release-acceptance gate; (2) `severity-major`/`severity-critical` follow-up defects or PO rejections did not automatically revert `[Verified]` `REQ-*`/`TST-*` specs back to `[Implemented]`; and (3) per-Schicht Layer-4 human reviews produced 19 `NOT PERFORMED`/`SKIPPED`/`PARTIAL` records while `NOT PERFORMED` weekly sessions were not surfaced as open deviations across review/scorecard/manifest checks (`ATT-9516`).
- **Description**:
  1. *Unreleased `develop` Integration Baseline & Hard `Erledigt`-Only Release Gate (`REQ-PRO-142.1`, `.agents/rules/aspice_governance.md`, `docs/management/cm_plan.md`, `.agents/skills/release-manager/SKILL.md`, `tools/jira_util.py`, `tools/baseline_manager.py`)*: `aspice_governance.md` and `cm_plan.md` SHALL explicitly define `develop` as an **unreleased integration baseline** (holding Stage-6-verified `Final Review (Human)` commits for PO testing) and `release/*` / `V*` on `master` as a **human-accepted release baseline** restricted exclusively to product tickets in terminal Jira status `Erledigt`. `jira_util.check_release_acceptance()` (CLI `check-release-acceptance --from-ref <BASE_TAG> --to-ref <HEAD>` in both `tools/jira_util.py` and `tools/baseline_manager.py`, wired into `release-manager/SKILL.md` before `git flow release start` and before tagging) SHALL extract primary `ATT-\d+` ticket keys from non-merge commit subjects in `<from_ref>..<to_ref>`, exclude ceremony `Review & Retro` / `Wochen Review & Retro` tickets (`is_ceremony_retro_ticket`) and `ATT-232`, list every non-`Erledigt` or missing ticket with its status, and exit non-zero to block release creation/tagging.
  2. *Automatic `[Verified]` $\rightarrow$ `[Implemented]` REQ/TST Revert on PO Rejection or Major/Critical Follow-Up Bug (`REQ-PRO-142.2`, `tools/verify_requirement_governance.py`, `tools/jira_util.py`)*: `verify_requirement_governance.find_specs_for_ticket()` and `revert_verified_specs_for_ticket()` (exposed via `jira_util.py revert-verified-reqs <KEY> [--bug <BUG_KEY>]`) SHALL locate owning `REQ-*` / `TST-*` specs (heading `(ATT-XXXX)` or `- **Tickets**:` / `- **Jira**:` metadata + bidirectional `- **Tests**:` / `- **Requirement(s)**:` links), revert `[Verified]` headings to `[Implemented] (Reverted: <DEFECT_KEY>)`, insert `- **Reverted By**: <DEFECT_KEY> (<YYYY-MM-DD>) — <reason>`, bump shard headers, and sync master indexes (`recalculate_master_index_tables`). `jira_util.create_issue(..., follow_up_of=ORIG_KEY)` SHALL trigger automatic revert whenever a `Bug` (`10006`) with `severity-major` or `severity-critical` targets a ticket accepted within `N` days (`acceptance_window_days=14` default), and `jira_util.transition_issue()` SHALL trigger automatic revert on PO rejection transitions from `Final Review (Human)` / `Erledigt` back to rework/rejected states. `ATT-8958` (`ATT-8733` / `REQ-TRK-089`) SHALL be triaged truthfully against live Jira state.
  3. *Weekly PO Decision Cadence & Visible `NOT PERFORMED` Open Deviations (`REQ-PRO-142.3`, `tools/po_weekly_session.py`, `tools/verify_requirement_governance.py`, `tools/baseline_manager.py`, `tools/method_scorecard.py`, `tools/sprint_metrics.py`, `.agents/rules/aspice_governance.md`, `docs/management/cm_plan.md`, `sprint-planner/SKILL.md`, `schicht-orchestrator/SKILL.md`)*: Per-Schicht Layer-4 human sprint review SHALL be formally superseded by the weekly PO decision session in `Wochen Review & Retro` (`po_weekly_session.py`). `po_weekly_session.collect_open_review_deviations()` (`check-deviations` / `ensure-truthfulness`), `verify_requirement_governance.verify_independent_reviews()` (`--check-reviews`), `baseline_manager._collect_open_risks_and_deviations()`, `method_scorecard.compute_scorecard()` / `render_scorecard_markdown()`, and `sprint_metrics.format_metrics_markdown()` SHALL prominently surface any `NOT_PERFORMED` / `SKIPPED` weekly PO session (and `NOT PERFORMED` / `SKIPPED` review records or missing prior weekly sessions) as explicit `OPEN DEVIATION` entries while preserving truthful `NOT_PERFORMED` recording (`zero` synthetic approvals).
- **Requirement Archaeology & Chesterton's Fence Audit**: Net-new `REQ-PRO-142` (`REQ-PRO-142.1`–`.3`) operationalizing ASPICE Finding `C-02` (`ATT-9516`) alongside `REQ-PRO-062`, `REQ-PRO-072`, `REQ-PRO-097`, `REQ-PRO-119`, and `ATT-9545` (`po_weekly_session.py`) without relaxing any existing gate or human-only `Erledigt` invariant.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `<BASE_TAG>..<HEAD>` containing a product ticket in `Final Review (Human)` or `Implementation` alongside a ceremony `Review & Retro` ticket, *When* `check-release-acceptance` runs, *Then* it ignores the ceremony ticket, prints the non-`Erledigt` product ticket + status, and exits `1`; when all product tickets are `Erledigt`, it exits `0`.
  • *Given* an accepted ticket within `14` days with `[Verified]` `REQ-*`/`TST-*` specs, *When* a `severity-major`/`severity-critical` `Bug` is created with `--follow-up-of=<KEY>` OR the PO rejects `<KEY>` back to rework, *Then* linked `REQ-*`/`TST-*` entries revert to `[Implemented] (Reverted: ...)` with `- **Reverted By**:` metadata and synced master indexes.
  • *Given* `NOT_PERFORMED` / `SKIPPED` entries in `po_sessions.jsonl` or `docs/engineering/reviews/`, *When* `--check-reviews`, `po_weekly_session.py check-deviations`, `baseline_manager.py manifest`, `method_scorecard.py`, or `sprint_metrics.py` run, *Then* `OPEN DEVIATION` entries are prominently surfaced.
- **Invariants**: `Erledigt` remains human-only (`Rule 3.1`); zero synthetic approvals (`ATT-9545`); `test_jira_story_points.py` and `Scenario 17` compatibility preserved; `Localization Parity: N/A - Python tooling & governance docs only`.

---

### REQ-STB-035: WorkoutRecordingErrorCollector Valid UTF-8 Byte-Budgeted JSON Serialization, 64-Key Bounded Error Map & 9-Language Email Localization (`ATT-9941`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-035`
- **System Requirement(s)**: Derived (SW-only) — Hardens diagnostic error persistence (`REQ-TRK-053.2`, `REQ-TRK-053.5`) and heap/serialization safety (`SYSREQ-TRK-005`).
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `WorkoutRecordingErrorCollector.kt`, `WorkoutDiagnosticBottomSheet.kt`, `app/src/main/res/values*/strings.xml`
- **Localization Parity**: 14 new `workout_diagnostic_email_*` string keys added across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`).
- **Rationale**: Weekly code review (`ATT-8313`) identified three defects in `WorkoutRecordingErrorCollector.kt`: (1) `toJson()` sliced serialized JSON at UTF-16 char offset `MAX_PAYLOAD_BYTES - 20` and appended `"...[TRUNCATED]"]`, creating invalid JSON (discarded by `fromJson()` into `UnparseablePayloadException`) and exceeding `8192` UTF-8 bytes on multibyte strings; (2) `errorMap` lacked a distinct-key cap, risking unbounded heap growth under noisy error storms; and (3) `formatEmailBody()` hardcoded German labels instead of using 9-language resources (`ATT-9941`).
- **Description**:
  1. *Exact UTF-8 Byte-Budgeted Valid JSON Serialization (`REQ-STB-035.1`, `WorkoutRecordingErrorCollector.kt`)*: `toJson()` SHALL serialize entries as a valid `JSONArray` whose UTF-8 byte length (`toByteArray(Charsets.UTF_8).size`) NEVER exceeds `MAX_PAYLOAD_BYTES` (`8192` bytes). When full serialization exceeds `8192` UTF-8 bytes, it SHALL first drop `stackTrace` fields if that fits; if still over budget, it SHALL build the `JSONArray` incrementally under an exact UTF-8 byte budget reserving room for a valid structured truncation summary `JSONObject` (`exceptionClass = "DiagnosticPayloadTruncated"`, `truncated = true`, `omittedCount`, aggregated `count`, and min/max timestamps) so `fromJson(toJson())` ALWAYS parses cleanly without throwing `JSONException`.
  2. *Bounded 64-Key `errorMap` & Overflow Aggregator (`REQ-STB-035.2`, `WorkoutRecordingErrorCollector.kt`)*: `errorMap` SHALL be capped thread-safely at `MAX_DISTINCT_KEYS = 64` distinct `(stage, exceptionClass, message)` keys. Any excess distinct error (`> 64`) SHALL be aggregated into a single dedicated overflow summary entry (`exceptionClass = "DiagnosticOverflowSummary"`), incrementing `count`, preserving `firstTimestampMs`, updating `lastTimestampMs`, and retaining the latest sample context and sanitized stack trace. `clear()` and `isEmpty()` SHALL account for the overflow entry symmetrically.
  3. *9-Language Localized `formatEmailBody()` (`REQ-STB-035.3`, `WorkoutRecordingErrorCollector.kt`, `WorkoutDiagnosticBottomSheet.kt`, `values*/strings.xml`)*: `formatEmailBody(context: Context, workoutName: String, sportName: String, recordingErrorsJson: String?)` SHALL resolve all header, metadata, diagnostic-log, empty-state, and entry field labels via `Context.getString(...)` across all 9 locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with `TranslationParityTest` passing. A backward-compatible 3-arg overload SHALL default to canonical English labels (zero hardcoded German).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-035` (`REQ-STB-035.1`–`.3`) hardening `REQ-TRK-053.2` and `REQ-TRK-053.5` (`ATT-5886`).
  2. *Historical Origin & Commit Trace*: `ATT-5886` introduced `WorkoutRecordingErrorCollector` to capture non-fatal `TrackerService` exceptions across `INIT`, `SAMPLE_WRITE`, and `FINALIZE` under an 8 KB DB column cap.
  3. *Root Reason for Existing Formulation*: Initial naive `.take(MAX_PAYLOAD_BYTES - 20)` string slicing and unbounded `LinkedHashMap` were intended as quick safeguards but broke JSON round-trip parsing and heap bounding under distinct-error bursts, while `formatEmailBody()` predated full 9-language externalization.
  4. *Preservation of Core Invariants*: Preserves `MAX_PAYLOAD_BYTES = 8192`, `null` return when empty, `fromJson()` schema compatibility, `(stage, exceptionClass, message)` deduplication, DB sync interval `{1, 10, 50, 100*k}`, `resolvePrimaryCauseCategory()` semantics, and `0` unbaselined `:app:detekt` issues.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `WorkoutRecordingErrorCollector` with >8 KB of ASCII or multibyte UTF-8 distinct errors, *When* `toJson()` and `fromJson(json)` execute, *Then* `json.toByteArray(Charsets.UTF_8).size <= 8192`, `JSONArray(json)` parses cleanly without `JSONException`, and `fromJson(json)` recovers the included entries plus the structured truncation summary (`DiagnosticPayloadTruncated`).
  • *Given* >64 distinct errors recorded in `WorkoutRecordingErrorCollector`, *When* `getEntries()` is inspected, *Then* distinct keys in `errorMap` stay capped at `64` and all excess errors aggregate into `1` `DiagnosticOverflowSummary` entry with accurate `count` and latest timestamp/sample.
  • *Given* English and German `Context` configurations, *When* `formatEmailBody(context, ...)` executes, *Then* output contains locale-appropriate labels with zero hardcoded German text in non-German locales and `TranslationParityTest` passes across all 9 locales.
- **Invariants**: `MAX_PAYLOAD_BYTES == 8192`; `MAX_DISTINCT_KEYS == 64`; `app/detekt-baseline.xml` untouched; `0` unbaselined `:app:detekt` issues on modified files; `100%` 9-language parity.

---

### REQ-PRO-143: `tracker/` Architecture Decoupling, Dead Code Removal & Real-SUT Behavioral Verification (`ATT-9944`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-142`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `TrackerService.java`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `LiveWorkoutSession.java`, `LiveWorkoutBroadcastTracker.kt`, `WorkoutPostProcessingCoordinator.kt`, `VehicleDrivingStopTrimCoordinator.kt`, `tracker/model/TrackerBroadcastContracts.kt`, `tracker/model/ResumedWorkoutState.kt`, `tracker/model/ExtremaUpdate.kt`, `tracker/model/StreamIncrement.kt`, `tracker/model/AltitudeStatsSnapshot.kt`, `tracker/model/PostProcessingExportDeferralBridge.kt`, `tracker/model/LiveWorkoutCardStateStore.kt`, `ui/aftermath/LiveWorkoutCardOverlay.kt`, `WorkoutSummary.kt`, `WorkoutSummaryCompact.kt`, `docs/architecture.md`, `docs/architecture/detailed_design/tracker_service.md`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Weekly Dual-Vendor Code Review `ATT-8313` (`tracker/` @ `597e2032`) identified tautological theater tests (`G-16`, `G-17`), dead duplicate `TrackerService.handleMissingColumns()` / `hasColumnInCursor()` / `mTrackerHandle` / `mDeferHrPhysiologyToPostProcessing` with tests targeting the dead copy (`G-09`, `ARC-02`, `ARC-07`, `TST-01`), stubbed `endWorkout()` / legacy `runSamplingTick(null)` / flaky `Thread.sleep` barriers / regex manifest parsing (`G-18`, `TST-03`–`TST-06`, `ADV-04`), and a bidirectional `tracker <-> ui.aftermath` package cycle with in-transaction `LiveWorkoutCardStateStore` mutation and misplaced Polar/ERTS request assembly (`ARC-01`, `ARC-03`–`ARC-05`, `ATT-9944`).
- **Description**:
  1. *Real-SUT Behavioral Verification (`REQ-PRO-143.1`, `TrackerServiceExportGatingTest.kt`, `TrackerServiceErtsFinalizationTest.kt`, `TrackerServiceDecoupledSummaryTest.kt`)*: `TrackerServiceExportGatingTest` and `TrackerServiceErtsFinalizationTest` SHALL instantiate and invoke real `TrackerService.endWorkout()` and `WorkoutPostProcessingCoordinator` (`DefaultPostProcessingSteps`) to verify Polar H10 backfill $\rightarrow$ physiology/HRV/ERTS recomputation $\rightarrow$ `WorkoutRepository.reloadWorkoutData` $\rightarrow$ `ExportManager.workoutFinished` / deferred `exportWorkout` ordering and ERTS toggle gating. `TrackerServiceDecoupledSummaryTest` SHALL exercise live `WorkoutRepository.recordLiveSample()` on real in-memory SQLite to prove decoupled `WorkoutSummaries` persistence on sample-insert failure and post-commit `LiveWorkoutCardStateStore` emission.
  2. *Dead Code Excision & Live Repository Schema-Healing Verification (`REQ-PRO-143.2`, `TrackerService.java`, `TrackerServiceDeviceNameQuotingTest.kt`, `TrackerServiceResumeTest.kt`)*: `TrackerService.java` SHALL delete dead `handleMissingColumns()`, `hasColumnInCursor()`, `mTrackerHandle`, duplicated class-level Javadoc, and mutable call-parameter field `mDeferHrPhysiologyToPostProcessing` (passing deferral explicitly as a parameter to `finalizeLiveSession`). `TrackerServiceDeviceNameQuotingTest` and `TrackerServiceResumeTest` SHALL target live `WorkoutRepository.recordLiveSample()` / `WorkoutRepository.handleMissingColumns()`.
  3. *Deterministic Real-Path Test Execution & XML DOM Manifest Audit (`REQ-PRO-143.3`, `TrackerServiceFinalizationTest.kt`, `TrackerServiceResilienceTest.kt`, `WorkoutPostProcessingCoordinatorTest.kt`, `ClockTrackerSynchronizationTest.kt`, `TrackerServiceRrFlushTest.kt`, `MergedManifestFgsAuditTest.kt`)*: `TrackerServiceFinalizationTest.TestableTrackerService` SHALL default `delegateToRealEndWorkout = true`; `TrackerServiceResilienceTest` SHALL exercise `ClockTickSnapshot` via `runSamplingTick(ClockTickSnapshot)`; the four concurrency test suites SHALL replace `Thread.sleep` barriers with deterministic `CountDownLatch`/thread-state barriers; and `MergedManifestFgsAuditTest` SHALL parse `AndroidManifest.xml` (and merged manifest) via `DocumentBuilderFactory` XML DOM.
  4. *Acyclic `tracker.model` Extraction, UI Overlay Relocation & Post-Processing Assembly Ownership (`REQ-PRO-143.4`, `tracker/model/*.kt`, `ui/aftermath/LiveWorkoutCardOverlay.kt`, `WorkoutRepository.kt`, `WorkoutPostProcessingCoordinator.kt`, `VehicleDrivingStopTrimCoordinator.kt`, `ArchitectureConformanceContractTest.kt`)*: Shared DTOs and live card state (`TrackerBroadcastContracts`, `ResumedWorkoutState`, `ExtremaUpdate`, `StreamIncrement`, `AltitudeStatsSnapshot`, `PostProcessingExportDeferralBridge`, `LiveLapSnapshot`, `LiveWorkoutCardSnapshot`, `LiveWorkoutCardStateStore`) SHALL reside in `com.atrainingtracker.trainingtracker.tracker.model` with zero `ui.*`, `androidx.compose.*`, or parent `tracker.*` imports. `LiveExtremaLabels` and `applyLiveSnapshot` SHALL reside in `com.atrainingtracker.trainingtracker.ui.aftermath`. `WorkoutRepository.recordLiveSample()` SHALL publish to `LiveWorkoutCardStateStore.Default` strictly after both SQLite transactions commit. Polar/ERTS `PostProcessingRequest` snapshot assembly SHALL move from `VehicleDrivingStopTrimCoordinator` into `WorkoutPostProcessingCoordinator.enqueueFromEndWorkout(...)`. `ArchitectureConformanceContractTest` SHALL enforce zero `ui.aftermath -> tracker` (non-model) imports and zero `tracker -> androidx.compose / ui.components / ui.util` imports.
- **Requirement Archaeology & Chesterton's Fence Audit**: Net-new derived SW-only `REQ-PRO-143` (`REQ-PRO-143.1`–`.4`) remediating `ATT-8313` findings while preserving `REQ-TRK-029`, `REQ-TRK-051`, `REQ-TRK-091`, `REQ-TRK-093`, `REQ-TRK-099`, `REQ-PER-047`, `REQ-WKO-041`, and `REQ-PRO-050` invariants.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `TrackerService.endWorkout()` with Polar H10 armed or ERTS enabled/disabled, *When* `TrackerServiceExportGatingTest` and `TrackerServiceErtsFinalizationTest` execute real `TrackerService` + `WorkoutPostProcessingCoordinator`, *Then* stage ordering, fault isolation, deferred export, and ERTS toggle gating pass without inline mock-only theater blocks.
  • *Given* live `WorkoutRepository.recordLiveSample()` on real in-memory SQLite, *When* a sample insert fails unrecoverably or succeeds, *Then* `WorkoutSummaries` still commits independently on sample failure, `LiveWorkoutCardStateStore` updates strictly outside open SQLite transactions, and `TrackerService` declares zero dead `handleMissingColumns`/`hasColumnInCursor`/`mTrackerHandle`/`mDeferHrPhysiologyToPostProcessing` members.
  • *Given* `TrackerServiceFinalizationTest`, `TrackerServiceResilienceTest`, `WorkoutPostProcessingCoordinatorTest`, `ClockTrackerSynchronizationTest`, `TrackerServiceRrFlushTest`, and `MergedManifestFgsAuditTest`, *When* executed, *Then* real `endWorkout()` runs by default, `ClockTickSnapshot` is exercised, zero `Thread.sleep` barriers remain, and manifest checks use XML DOM.
  • *Given* `ArchitectureConformanceContractTest`, `:app:pmdMain`, and `:app:detekt`, *When* executed, *Then* `ui/aftermath/` has zero non-model `tracker` imports, `tracker/` has zero Compose/`ui.components`/`ui.util` imports, `VehicleDrivingStopTrimCoordinator` has zero Polar/ERTS assembly, and `0` new PMD/Detekt violations are introduced.
- **Invariants**: `TrackerService.java` stays well under `3,220` LoC; `detekt-baseline.xml` untouched; `Localization Parity: N/A - 0 UI string changes`.

---

### REQ-STB-036: TrackerService & WorkoutPostProcessingService FGS Promotion Fallback, START_NOT_STICKY Failure Handling, and Receiver/WakeLock Lifecycle Hardening (`ATT-9940`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-036`
- **System Requirement(s)**: Derived (SW-only) — Hardens `TrackerService` and `WorkoutPostProcessingService` foreground service startup/teardown contracts, WakeLock bounding, atomic receiver rollback, and null-context safety (`SYSREQ-TRK-005`, `SYSREQ-TRK-013`).
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Implementation**: `TrackerService.java`, `TrackerServiceLifecycleHelper.kt`, `WorkoutPostProcessingService.kt`, `WorkoutPostProcessingNotificationManager.kt`
- **Localization Parity**: N/A - 0 UI string changes (pure backend service lifecycle and stability hardening).
- **Rationale**: Weekly dual-vendor code review (`ATT-8313`: `ERR-02`, `G-15`, `G-05`, `ERR-08`, `RES-02`, `G-06`/`CON-07`, `ADV-02`) identified 5 crash/resource-leak defects across `TrackerService`, `WorkoutPostProcessingService`, and `WorkoutPostProcessingNotificationManager`: (1) `promoteForegroundForStart()` returns `true` without calling `startForeground()` when `notification == null` and leaves notification building outside `try/catch` (`ForegroundServiceDidNotStartInTimeException` risk); (2) `onStartCommand()` returns `START_STICKY` after `performStopSelf()` on fatal FGS/permission failures; (3) `WorkoutPostProcessingService.tryPromoteForeground()` builds notifications outside `try/catch`, `stopIfRunning()` calls `stopService()` outside `lifecycleLock`, and `onDestroy()` / dropped AMS starts can strand `pendingFgsGeneration`; (4) `WorkoutPostProcessingNotificationManager(context)` dereferences `context.applicationContext` without fallback; and (5) `TrackerService.registerTransientReceivers()` leaks partial registrations on error, `acquireWakeLock()` is unsynchronized without a bounded safety timeout, and `mBanalConnection.onServiceConnected()` dereferences `mTrainingApplication` without a null guard (`ATT-9940`).
- **Description**:
  1. *`TrackerService` Guaranteed FGS Promotion Fallback & `START_NOT_STICKY` Fatal Abort (`REQ-STB-036.1`, `TrackerService.java`, `TrackerServiceLifecycleHelper.kt`)*: `promoteForegroundForStart()` SHALL wrap `mTrainingApplication.getSearchingAndTrackingNotification()` in `try/catch (RuntimeException)` and, whenever `mTrainingApplication` is `null`, returns `null`, or throws, build a minimal ongoing fallback notification on `NOTIFICATION_CHANNEL__TRACKING_2` via `createFallbackForegroundNotification()` so `performStartForeground(...)` is ALWAYS invoked; if fallback building or `performStartForeground(...)` fails, it SHALL abort cleanly (`sFgsStartPending=false`, `mIsForegroundPromoted=false`, `mTrackingInterrupted=true`, cancel pending init future & tracker handle, `showTrackingInterruptedNotification()`, `performStopSelf()`, return `false`). `onStartCommand()` SHALL return `Service.START_NOT_STICKY` on fatal permission/FGS abort branches while preserving `Service.START_STICKY` on healthy sessions.
  2. *`WorkoutPostProcessingService` Try-Guarded Notification Build, Serialized `stopService()` & `pendingFgsGeneration` Cleanup/TTL (`REQ-STB-036.2`, `WorkoutPostProcessingService.kt`)*: `tryPromoteForeground()` MUST move `createNotificationManager()` and `buildProgressNotification(...)` inside its `try/catch` block; `stopIfRunning()` MUST invoke `stopper(appContext, ...)` inside `synchronized(lifecycleLock)`; `onDestroy()` SHALL clear stranded `pendingFgsGeneration` strictly when `activeInstance === this && pendingFgsGeneration <= ownedGeneration` or when unpromoted (`!handledStartCommand && activeInstance == null && (!onCreateCalled || pendingFgsGeneration <= createdAtGeneration)`), never clobbering a newer `N+1` generation from a delayed `onDestroy()` of a prior failed-promotion or `ACTION_STOP` instance; `startForPostProcessing()`, `stopIfRunning()`, and `onDestroy()` SHALL expire stale pending starts after `PENDING_FGS_TTL_MS = 15_000L` via a monotonic clock (resetting `pendingFgsTimestampMs = 0L` on all clear paths without gating TTL on `> 0L`).
  3. *`WorkoutPostProcessingNotificationManager` Null-Safe `applicationContext` (`REQ-STB-036.3`, `WorkoutPostProcessingNotificationManager.kt`)*: `WorkoutPostProcessingNotificationManager(context)` MUST resolve `context.applicationContext ?: context` once and pass it to both `this.context` and `NotificationManagerCompat.from(...)`.
  4. *`TrackerService` Atomic Receiver Rollback, Synchronized Bounded WakeLock & `mTrainingApplication` Guards (`REQ-STB-036.4`, `TrackerService.java`, `TrackerServiceLifecycleHelper.kt`)*: `registerTransientReceivers()` SHALL register all 5 receivers atomically via `TrackerServiceLifecycleHelper.registerReceiversAtomically(...)`, rolling back partial registrations in reverse order via `LifecycleUtils.safeUnregisterReceiver(...)` on any `Throwable`; `acquireWakeLock()` MUST be `synchronized`, set `setReferenceCounted(false)`, and acquire with `WAKE_LOCK_TIMEOUT_MS = 24L * 60L * 60L * 1000L`; `onServiceConnected()` MUST null-guard `mTrainingApplication` before `pauseTracking(true)` and `onCreate()` MUST guard `getApplication() instanceof TrainingApplication`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Net-new `REQ-STB-036` (`REQ-STB-036.1`–`.4`), refining `REQ-STB-002` fatal startup-abort return values while preserving `REQ-STB-002` healthy `START_STICKY`, `REQ-TRK-095`, and `REQ-NFR-009`.
  2. *Historical Origin & Commit Trace*: `ATT-622` (`06990c88`) introduced `REQ-STB-002` for Android 14+ FGS crash immunity; `ATT-9498` (`9c218678`) added `REQ-TRK-095` FGS handshakes.
  3. *Root Reason for Existing Formulation*: `REQ-STB-002` mandated `START_STICKY` so Android recreates `TrackerService` after mid-workout kills; early fatal abort paths inadvertently kept `START_STICKY` after `performStopSelf()`.
  4. *Preservation of Core Invariants*: Healthy `onStartCommand()` returns remain `Service.START_STICKY`; only fatal startup-abort branches switch to `Service.START_NOT_STICKY`; `TrackerService.java <= 3,220` LoC, `acquireWakeLock()`/`releaseWakeLock()` anchors, and `0` UI string changes are strictly preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `TrackerService` with `null` or throwing `getSearchingAndTrackingNotification()`, *When* `onStartCommand()` executes, *Then* a minimal fallback notification is passed to `performStartForeground()`, while missing background location or FGS failure stops self and returns `START_NOT_STICKY`.
  • *Given* `WorkoutPostProcessingService` with throwing `buildProgressNotification()`, concurrent `stopIfRunning()`/`startForPostProcessing()`, pre-start `onDestroy()`, or `>= 15_000 ms` stale `pendingFgsGeneration`, *When* lifecycle transitions execute, *Then* errors clean up without crashing, `stopService()` is serialized under `lifecycleLock`, and stranded pending generations self-heal without clobbering newer starts.
  • *Given* `WorkoutPostProcessingNotificationManager(context)` with `context.applicationContext == null`, *When* constructed, *Then* construction succeeds without NPE using `context`.
  • *Given* a partial receiver registration failure, `acquireWakeLock()` inspection/call, and `onServiceConnected()` auto-pause with `mTrainingApplication == null`, *When* executed, *Then* prior receivers roll back in reverse order, `acquireWakeLock()` is `synchronized` with `24h` timeout + `setReferenceCounted(false)`, and zero NPE occurs.
- **Invariants**: `TrackerService.java <= 3,220` LoC; healthy `onStartCommand()` returns `START_STICKY`; `0` new PMD/Detekt issues; `app/detekt-baseline.xml` & `app/pmd-baseline.xml` untouched; `0` UI string changes.

---

### REQ-PRO-144: Weekly PO-Approved Play Store Open Testing (Beta) Release Workflow from `develop` (`ATT-9982`, `ATT-10162`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-143`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `app/build.gradle`, `tools/baseline_manager.py`, `tools/jira_util.py`, `.agents/skills/release-manager/SKILL.md`, `.agents/rules/aspice_governance.md`, `docs/ci-secrets.md`, `docs/management/cm_plan.md`
- **Localization Parity**: N/A - 0 UI string changes (locally generated `whatsnew-en-US` operational beta release notes only).
- **Rationale**: Manual Play Store uploads tied strictly to the heavy production ceremony (`ATT-170` / `REQ-PRO-072`) prevent weekly real-device beta dogfooding and Play Console Pre-Launch Report feedback. Running the weekly build via GitHub Actions (`android-weekly-beta.yml`) proved impractical due to `gh` CLI / GitHub Secrets duplication, ~60-minute cold runner test re-runs, and `origin/develop` push races. Switching to **Option A (Local Signed AAB Build + PO Upload Handoff)** (`ATT-10162`) uses existing local signing/app configs, warm Gradle caches, and local `beta/*` tags to produce a signature-verified AAB in ~1–2 minutes while establishing a clean foundation extensible to future local Play Developer API upload (Option B) and keeping production `release/*` $\rightarrow$ `master` (`Erledigt` + `SYS.5`) completely isolated.
- **Description**:
  1. *Weekly PO-Gated Open Testing Backlog Ticket (`REQ-PRO-144.1`, `tools/jira_util.py`, `ATT-9982`, `ATT-10089`, `ATT-10162`)*: `is_weekly_play_store_beta_overdue()` SHALL resolve latest `beta/*` tags via `git for-each-ref --sort=-creatordate --format="%(refname:short) %(creatordate:unix)" refs/tags/beta/*` and return `True` when no `beta/*` tag exists OR ((current ISO `(year, week)` exceeds the latest `beta/*` tag OR `>= 5` days elapsed [`days_threshold=5`]) AND substantive commits landed in `<latest_beta_tag>..develop` excluding pure `(?:chore\((?:beta|baseline)\)|ATT-\d+): bump versionCode` commits). `ensure_weekly_play_store_beta_ticket()` SHALL evaluate local overdue status first, deduplicate via `(status != "Erledigt" OR summary ~ "<week_label>")` under `ATT-232`, create `Play Store Open Testing Release (<YYYY>-KW<ww>)` (`Verbesserung`, `add_to_sprint=False`, `rank_top=True`, `points=1.0`, `tier="tier-a"`, `labels=["process", "release", "weekly-play-store-beta", "weekly-review", "tier-a"]` — explicitly omitting `human-execution` at creation so `pack-sprint` pulls it once the PO moves it to `447`), document the local Option A runbook (`stage-beta-bundle` $\rightarrow$ structured Jira comment $\rightarrow$ `route-po-action` to `Bereit für PO Abnahme` `453`), register as `"play_store_beta"` in `ensure_weekly_reviews()`, and MUST NOT block formal production releases.
  2. *Gradle `-PbetaVersionName` Override & Local `stage-beta-bundle` Helper (`REQ-PRO-144.2`, `app/build.gradle`, `tools/baseline_manager.py`)*: `app/build.gradle` SHALL keep literal `versionName = "5.0.0-dev"` in `defaultConfig` and `buildTypes.release` untouched while applying validated optional `-PbetaVersionName` (`^[0-9]+\.[0-9]+(\.[0-9]+)?-beta\.[0-9]{4}-[0-9]{2}-[0-9]{2}$`, throwing `GradleException` on invalid values). `tools/baseline_manager.py` SHALL expose `beta-release-plan`, `bump-version-code`, `generate-beta-notes`, and `stage-beta-bundle` (reusing the former helpers + `create_annotated_tag`): `stage-beta-bundle` SHALL verify clean `develop` working tree (with explicit test/override flags), run `check_secrets_hygiene.py`, compute `beta-release-plan` (supporting `--dry-run` and `--force`), bump `versionCode` in `app/build.gradle`, build `./gradlew :app:bundleRelease -PbetaVersionName=<BETA_VERSION_NAME>` (restoring `app/build.gradle` on failure), verify `META-INF/ATRAININ.(RSA|SF)` JAR signature via `zipfile`, generate `<= 500`-char `whatsnew-en-US`, commit `<TICKET_KEY>: bump versionCode to <VC> for <BETA_TAG>` + create **immutable annotated tag** `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` on local `develop` (`REQ-PRO-119.1`), and archive `app-release.aab`, `mapping.txt`, `whatsnew-en-US`, and `beta_release_evidence.json` into `~/.cache/att_beta_bundles/<BETA_TAG_DIR>/` with atomic `latest` symlink + old-archive pruning (zero `gh` CLI or GitHub Secrets required).
  3. *PO Upload Handoff, Retired CI Workflow & Option B Extensibility (`REQ-PRO-144.3`, `tools/baseline_manager.py`, `tools/jira_util.py`)*: Upon `stage-beta-bundle` completion, the executing `Schicht` agent SHALL post a structured Jira comment (using `format_beta_handoff_comment` / `beta_release_evidence.json`) containing exact local paths (`app-release.aab`, `mapping.txt`), `versionName`/`versionCode`, `beta_tag`, Play Store release name, and copy-pasteable What's New text, and route the ticket to `Bereit für PO Abnahme` (`453`) via `route-po-action` (adding `human-execution` + assigning `human`) for manual Play Console Open Testing (`beta`) upload. Legacy `.github/workflows/android-weekly-beta.yml` SHALL be retired/removed. Staged `beta_release_evidence.json` + `latest` symlink remain cleanly extensible to future local Play Developer API upload (`Option B`).
  4. *ASPICE Governance Separation & Documentation Alignment (`REQ-PRO-144.4`)*: `.agents/skills/release-manager/SKILL.md` (Phase 7), `docs/ci-secrets.md`, `docs/management/cm_plan.md`, and `.agents/rules/aspice_governance.md` (`Rule 3.5`) SHALL document the Option A local build + PO handoff workflow, strict separation from formal `release/*` $\rightarrow$ `master` (`Erledigt` + `SYS.5` per `REQ-PRO-072`/`REQ-PRO-142.1`), immutable annotated `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` tags (`REQ-PRO-119.1`), and Option B extensibility.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-PRO-144` (`.1`–`.4`), originally `ATT-9982` (CI workflow), evolved to Option A local staging in `ATT-10162` while preserving `REQ-PRO-072`, `REQ-PRO-136`, and `REQ-PRO-142.1`.
  2. *Historical Origin & Commit Trace*: `REQ-PRO-072` (`ATT-6169`/`ATT-8157`) gates production `V*` releases on `SYS.5`; `REQ-PRO-136` (`ATT-9567`) unifies weekly pillars; `REQ-PRO-142` (`ATT-9516`) separates `develop` integration from `Erledigt`-only `release/*`; `ATT-10162` eliminates `gh` CLI, GitHub Secrets duplication, and `origin/develop` push races.
  3. *Root Reason for Existing Formulation*: Prevent unaccepted or field-unverified code from reaching production (`master` / `V*` / Play Store `production`).
  4. *Preservation of Core Invariants*: Production `release/*` $\rightarrow$ `master` (`ATT-170`, `REQ-PRO-072`, `REQ-PRO-142.1`) and its 4-pillar currency + `Erledigt` + `SYS.5` blocking gates remain 100% unchanged; monotonic `versionCode`, `-PbetaVersionName` validation, `<= 500`-char notes, `check_secrets_hygiene.py`, and immutable annotated `beta/*` tags are preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a new calendar week (or `>= 5` days with substantive new `develop` commits), *When* `ensure-weekly-reviews` runs, *Then* one `Play Store Open Testing Release` ticket is created idempotently in Product Backlog (`add_to_sprint=False`, `tier="tier-a"`, no `human-execution` label) so `pack-sprint` pulls it once the PO moves it to `Vom PO Freigegeben` (`447`).
  • *Given* an approved weekly beta drop on clean local `develop`, *When* `stage-beta-bundle` runs, *Then* `check_secrets_hygiene.py` passes, `versionCode` bumps monotonically, `./gradlew :app:bundleRelease -PbetaVersionName=...` produces an `ATRAININ.(RSA|SF)`-verified `.aab` + `mapping.txt` + `<= 500`-char `whatsnew-en-US` + `beta_release_evidence.json` archived under `~/.cache/att_beta_bundles/<BETA_TAG_DIR>/` (`latest` symlink), and `beta/<YYYY-MM-DD>_<SCHICHT_SLUG>` is committed + tagged locally without `gh` CLI or GitHub Secrets.
  • *Given* the staged local beta bundle, *When* the agent finishes, *Then* a structured Jira comment with exact local file paths, `versionName`/`versionCode`, Play Store release name, and copy-pasteable What's New text is posted and the ticket is routed to `Bereit für PO Abnahme` (`453`).
- **Invariants**: Zero `app/src/main/` changes; `tracks: beta` isolated from `production` & Store Listing; zero commit/tag on build/signature failure; immutable annotated `beta/*` tags (`REQ-PRO-119.1`); zero plaintext passwords on disk (`REQ-STP-008`); `0` UI string changes.

---

### REQ-STB-037: Per-Session TrackerService Isolation, Stop & Trim Anchor Preservation, Degraded Rehydrate Protection & Init-Failure Compensation (`ATT-9939`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-STB-037`
- **System Requirement(s)**: Derived (SW-only) — Isolates per-session recording state, preserves Stop & Trim anchors across teardown, protects persisted streams/extrema on rehydrate failure, prevents init-failure orphans, and makes trim feedback atomic (`SYSREQ-TRK-005`, `SYSREQ-TRK-013`).
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration / Review
- **Implementation**: `TrackerSessionContext.kt`, `TrackerService.java`, `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertStateRepository.kt`, `LiveWorkoutSession.java`, `WorkoutRecordingErrorCollector.kt`, `PostWorkoutFinalizer.kt`, `WorkoutRepository.kt`
- **Localization Parity**: N/A - 0 UI string changes (pure backend session isolation and persistence safety).
- **Rationale**: Weekly dual-vendor code review (`ATT-8313`: `G-01`, `CON-01`, `ERR-01`, `RES-01`, `G-05`, `ERR-05`, `ADV-03`) uncovered 5 critical/major data-loss and concurrency defects: (1) `VehicleDrivingAlertManager.close()` clears armed Stop & Trim anchors during `onDestroy()` before async `endWorkout()` consumes them; (2) overlapping stop$\rightarrow$start sessions share mutable lap, RR, diagnostic, and active-device state while pause/resume intents increment `mSessionGeneration` and prune `< gen - 1` trim anchors; (3) silent rehydrate failures allow live ticks and `PostWorkoutFinalizer` to overwrite persisted streams and extrema with empty/partial data; (4) init failures between `createNewTrackedWorkout()` and `createSamplesTable()` leave orphaned `FINISHED = 0` rows, `notifyTrackingStarted()` runs inside the fatal `try` block, and `getResumedWorkoutState()` lacks `WHERE FINISHED = 0`; and (5) `consumeTrimFeedback()` is non-atomic (`ATT-9939`).
- **Description**:
  1. *Stop & Trim Anchor Preservation on `close()` (`REQ-STB-037.1`, `VehicleDrivingAlertManager.kt`)*: `VehicleDrivingAlertManager.close()` SHALL NOT call `VehicleDrivingStopTrimCoordinator.clearPendingTrimAnchor()`; unconsumed anchor cleanup SHALL rely on `TrackerService.enqueueAsyncFinalization()`'s generation-scoped `finally` alongside explicit user Stop/Dismiss and not-tracking stop handlers.
  2. *Per-Session `TrackerSessionContext` & Separated Session/Lifecycle Generations (`REQ-STB-037.2`, `TrackerSessionContext.kt`, `TrackerService.java`)*: `TrackerService` SHALL isolate `sessionGeneration`, `MultisportLapCoordinator`, `liveRrQueue` (with RR counters/lock/future), `WorkoutRecordingErrorCollector`, and `activeSessionDeviceIds` inside a fresh per-session `TrackerSessionContext` created on `START_NORMAL` and captured by `enqueueAsyncFinalization()` / `endWorkout()` without mutating prior sessions, and SHALL separate `mLifecycleGeneration` (every `onStartCommand()`) from `mSessionGeneration` (`START_NORMAL` / initial `0 -> 1` only) so pause/resume never prunes `< gen - 1` trim anchors.
  3. *`DiagnosticStage.REHYDRATE` & Fail-Closed Degraded-Rehydrate Protection (`REQ-STB-037.3`, `WorkoutRecordingErrorCollector.kt`, `LiveWorkoutSession.java`, `TrackerService.java`, `PostWorkoutFinalizer.kt`)*: `DiagnosticStage` SHALL include `REHYDRATE`; isolated `rehydrateLiveSession()` / `applyResumedState()` failures SHALL record `DiagnosticStage.REHYDRATE` (strictly off Main Thread for DB sync) and flag degraded channels on `LiveWorkoutSession`; live ticks MUST suppress un-anchored extrema/stream increments while retaining in-memory updates, and `PostWorkoutFinalizer` MUST fail-closed, NEVER overwriting non-empty persisted streams, `START`, `AVG`, `LINE_DISTANCE_m` `MAX` (both in `sensorStats` loop and apex block), or tighter `MIN`/`MAX` extrema.
  4. *Init-Failure Compensation, `notifyTrackingStarted()` Isolation & `WHERE FINISHED = 0` Resume Filter (`REQ-STB-037.4`, `TrackerService.java`, `WorkoutRepository.kt`)*: `createNewWorkout()` SHALL assign `mWorkoutID` immediately after `createNewTrackedWorkout()`; init failures post-insert SHALL record `DiagnosticStage.INIT`, compensate via `deleteWorkoutSummary(orphanId)` (falling back to SQLite `updateRecordingErrors` + `markWorkoutFinishedBlocking` on failure), and reset `mWorkoutID = -1L`; `notifyTrackingStarted()` SHALL run in an isolated `try/catch` after `initFuture.complete(null)`; `WorkoutRepository.getResumedWorkoutState()` MUST filter `WHERE FINISHED = 0`.
  5. *Atomic `consumeTrimFeedback()` (`REQ-STB-037.5`, `VehicleDrivingAlertStateRepository.kt`)*: `consumeTrimFeedback()` MUST use atomic `_trimFeedback.getAndUpdate { null }`.
- **Requirement Archaeology & Chesterton's Fence Audit**: Net-new `REQ-STB-037` (`.1`–`.5`) hardening `REQ-WKO-041.2`, `REQ-TRK-076.3`, `REQ-TRK-031.3`, `REQ-TRK-036.2`, `REQ-TRK-053.2`, and `REQ-STB-009` while preserving explicit Stop/Dismiss clears, `onStartCommand` teardown fencing, healthy rehydration, and `0` UI string changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* an armed Stop & Trim anchor, *When* `VehicleDrivingAlertManager.close()` / `onDestroy()` runs before async `endWorkout()`, *Then* the anchor survives until `endWorkout()` consumes it (or `finally` emits `FallbackUnmodified`).
  • *Given* overlapping stop$\rightarrow$start sessions and subsequent pause/resume intents, *When* session 1 finalizes concurrently, *Then* session 1 uses strictly its own `TrackerSessionContext` with zero bleed, and pause/resume preserves `mSessionGeneration` and prior trim anchors while `mLifecycleGeneration` suppresses stale teardown.
  • *Given* a resume rehydrate failure, *When* live ticks and `PostWorkoutFinalizer` execute, *Then* `DiagnosticStage.REHYDRATE` is recorded and non-empty persisted streams and extrema are NEVER overwritten.
  • *Given* init failure after `createNewTrackedWorkout()`, throwing `notifyTrackingStarted()`, or a `FINISHED = 1` latest row, *When* executed, *Then* the orphan is compensated, healthy tracking does not abort on notify error, and `getResumedWorkoutState()` returns only `FINISHED = 0` rows (or `null`).
  • *Given* concurrent `publishTrimFeedback()` / `consumeTrimFeedback()` calls, *When* executed, *Then* consumption is atomic via `getAndUpdate { null }` with zero duplicate reads or dropped updates.
- **Invariants**: `TrackerService.java <= 3,220` LoC; `WorkoutRepository.kt <= 5,117` LoC; disjoint leaf locks (zero AB-BA deadlocks); `0` new PMD/Detekt issues; `0` UI string changes.

---

### REQ-PRO-145: Weekly Read-Only Reddit Community & Product-Idea Scan Pillar (`ATT-10061`, `ATT-10109`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PRO-144`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/engineering/community/README.md`, `.agents/rules/aspice_governance.md`, `.agents/skills/sprint-planner/SKILL.md`, `docs/management/cm_plan.md`, `docs/management/qa_plan.md`, `docs/management/tooling_and_doc_inventory.md`
- **Localization Parity**: N/A - Python tooling & governance docs only
- **Description**: `tools/jira_util.py` SHALL provide `is_weekly_reddit_scan_overdue(days_threshold=5)` (`ATT-10089`) and `ensure_weekly_reddit_scan_ticket(role="coordinator", force=False, subreddits=None)` as the 7th pillar of `ensure_weekly_reviews()`. When `>= 5` days have elapsed since the latest `docs/engineering/community/weekly_reddit_*.md` report (or none exists) and no open or same-ISO-week ticket exists under Epic `ATT-2273`, it SHALL create one deduplicated `Verbesserung` (`tier-c`, `add_to_sprint=False`, `rank_top=True`, `points=2.0`) covering configurable target subreddits (`r/cycling`, `r/bicycling`, `r/velo`, `r/running`, `r/triathlon`, `r/strava`, `r/garmin`, `r/Polarfitness`, `r/polar`, `r/AndroidApps`, `r/fossdroid`), credential-free read-only JSON/RSS + `site:reddit.com` + top-comment scan methodology (`< 7 days` reply candidates / `14 days` ideation, deduplicated against prior reports), hard non-goals (NEVER post/comment/upvote/login or auto-create backlog tickets without PO approval), and structured `docs/engineering/community/weekly_reddit_YYYY-KWnn.md` + Jira summary comment output (`ATT-10109`): Section A (5–8 threads) requiring per-thread `Subreddit + Title + Date + Direct URL`, `Reddit Discussion / Topic`, `App Solution / Highlight`, and `Draft Reply` in both report and Jira comment; and Section B (5–7 themes) requiring per-idea `Source(s)` (`Subreddit + Title + Date + Direct URL`) in both report and Jira comment plus a mandatory **Codebase-First Gap Check** (`grep`/inspect `app/src/main/` before listing an item, moving fully implemented features to Section A and explicitly splitting partially implemented items into `What Already Exists` vs. `What's Missing`). `docs/engineering/community/` SHALL be registered in `ALLOWED_ENGINEERING_ENTRIES`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `>= 5` days since latest `docs/engineering/community/weekly_reddit_*.md` (or none) and no open/same-ISO-week Jira ticket, *When* `ensure_weekly_reviews()` runs, *Then* one deduplicated `tier-c` `Verbesserung` ticket is created under `ATT-2273` (`add_to_sprint=False`, `rank_top=True`) requiring all 11 subreddits, strictly read-only rules, Section A (`Subreddit + Title + Date + Direct URL`, `Reddit Discussion / Topic`, `App Solution / Highlight`, `Draft Reply`) and Section B (`Source(s)` + `app/src/main/` codebase-first gap check with `What Already Exists` vs. `What's Missing`) in both report and Jira summary comment; re-running does not duplicate.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.61` | 2026-11-22 | Lane 1 Author (`ATT-6035`, `--as agent1`) | `ATT-6035` | Added `[Planned]` `REQ-PRO-137` (`REQ-PRO-137.1`–`.3`) for geodesic consolidation, mappable ViewModel & `ui/util` unification, and calculator/accumulator deduplication. |
| `1.0.62` | 2026-11-22 | Lane 1 Author (`ATT-6035`, `--as agent1`) | `ATT-6035` | Promoted `REQ-PRO-137` (`REQ-PRO-137.1`–`.3`) to `[Verified]` after targeted unit/contract verification (`179/179` tests across 20 suites, `0` compiler warnings, live `emulator-5554` smoke). |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Split oversized shard into compliant sub-shard (<= 4,000 lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`). |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Promoted `REQ-PRO-127` to `[Verified]` after Stage 5 verification (`490/490` `tools/` + `56/56` Hoechstmass Python tests, `113/113` Gradle contract tests across 16 suites, `27/27` shards `<= 4,000` lines, `--coverage` Cat 4 `1244/1244` `100%`, governance `exit 0`). |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8205`) | `ATT-8205` | Added `[Planned]` `REQ-PRO-128` (`REQ-PRO-128.1`–`REQ-PRO-128.5`: extended verdict keywords & ADF/`unverified` parity, additive `end_to_end_ftpr_percent`, multi-signal `risk_distribution`, extended German/English bug statuses + Höchstmaß parity, zero-comment stage subtask closure guard). |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8205`) | `ATT-8205` | Promoted `REQ-PRO-128` to `[Implemented]` in Stage 4 (`tools/sprint_metrics.py`, `tools/jira_util.py`, `tools/hoechstmass/tools/sprint_metrics.py`). |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8205`) | `ATT-8205` | Promoted `REQ-PRO-128` to `[Verified]` after Stage 5 verification (`test_sprint_metrics.py` `23/23`, `hoechstmass/test_sprint_metrics.py` `18/18`, `test_jira_accounts.py` `TST-PRO-128` PASS, governance `exit 0`). |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8204`) | `ATT-8204` | Refined `REQ-PRO-062` (`[Planned]`) for explicit `--review-type=human|cross-vendor-ai` classification of named human reviewers (root + Höchstmaß) and correction of `sprint_2026-46.4.md` & `sprint_2026-47.1.md`. |
| `1.0.6` | 2026-11-18 | AI Agent (`ATT-8204`) | `ATT-8204` | Promoted `REQ-PRO-062` to `[Implemented]` in Stage 4 (`tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `sprint_2026-46.4.md`, `sprint_2026-47.1.md`). |
| `1.0.7` | 2026-11-18 | AI Agent (`ATT-8204`) | `ATT-8204` | Promoted `REQ-PRO-062` to `[Verified]` after Stage 5 verification (`4/4` ATT-8204 tests PASS, `--check-reviews` `13/13`, governance `exit 0`). |
| `1.0.8` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Added `[Planned]` `REQ-PRO-129` (`REQ-PRO-129.1`–`REQ-PRO-129.4`: ADR-001 `Keep`-vs-`Migrate` & `120` `.java` reconciliation, `16`-file `> 1,500` LoC ratchet + `workout_repository.md` SWE.3 design, fail-closed `docs/requirements/` & `docs/tests/` layout enforcement, `tst_process_stability_part{1,2}.md` split). |
| `1.0.9` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Promoted `REQ-PRO-129` to `[Implemented]` in Stage 4 (`adr_001_java_core_services_migration.md`, `docs/architecture.md`, `workout_repository.md`, `JavaCoreMigrationStrategyContractTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `tools/verify_requirement_governance.py`). |
| `1.0.10` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Promoted `REQ-PRO-129` to `[Verified]` after Stage 5 verification (`35/35` Gradle contract tests across 6 suites, `TestLivingDocDirectoryLayout` `4/4` PASS, `28/28` shards `<= 4,000` lines, `TST-PRO-129` verified evidence `True`, governance `exit 0`). |
| `1.0.11` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Added `[Planned]` `REQ-PRO-130` (`REQ-PRO-130.1`–`REQ-PRO-130.4`: SWE.2 heap/cache/vertex/`GoogleMap` budgets & bounded `recentHrvThresholdsCache`, Swim/RadarLight/TPMS/Polar PFTP & truthful `IF-SWE-05` parity, full `.ui.*` database upward-import ratchet, monolith & governance invariants). |
| `1.0.12` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Promoted `REQ-PRO-130` to `[Implemented]` in Stage 4 (`WorkoutRepository.kt` `LruCache(64)`, `ClusterWorkoutDataPort.kt`, `ClusterWorkoutDataAdapter.kt`, `WorkoutClusterEngine.kt` decoupled, `docs/architecture.md`, `docs/architecture/interfaces.md`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`). |
| `1.0.13` | 2026-11-18 | AI Agent (`ATT-8202`) | `ATT-8202` | Promoted `REQ-PRO-130` to `[Verified]` after Stage 5 verification (`48` XML suites: `246/247` PASS, `0` skipped, sole fail pre-existing unrelated `EditDeviceDialog.kt` `DeadCodeEliminationContractTest`; `:app:lintDebug` `0` errors; `WorkoutRepository.kt` `5,049` LoC, `WorkoutClusterEngine.kt` `1,634` LoC). |
| `1.0.14` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Added `[Planned]` `REQ-PRO-131` (`REQ-PRO-131.1`–`REQ-PRO-131.5`: `9` net-new `SYSREQ-*` capabilities `SYSREQ-TRK-*` `007`–`013` & `SYSREQ-DEX-*` `007`–`008`, `SYS.3` & `system_context.md` sync, Varia UUID & battery budget reconciliation, `GRANDFATHERED_SYSREQS` removal, Stage 1/2 `SYS.2/SYS.3` skill impact gate). |
| `1.0.15` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Promoted `REQ-PRO-131` to `[Implemented]` in Stage 4 (`sysreq_live_tracking.md` `SYSREQ-TRK-007..013`, `sysreq_data_exchange.md` `SYSREQ-DEX-007..008`, `docs/system_requirements.md`, `system_context.md`, `system_architecture.md` `v1.2.0`, `sys_verification_protocol.md` `v1.2.0`, `system_software_traceability.md` `v1.2.0`, `verify_requirement_governance.py`, Stage 1/2 `SKILL.md`s, and 6 `System*ContractTest.kt` suites). |
| `1.0.16` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Promoted `REQ-PRO-131` to `[Verified]` after Stage 5 verification (`13/13` Gradle contract suites `79/79` PASS, `test_hoechstmass_tools.py` `37/37` OK, `test_verify_requirement_governance.py` `104/105` with `TestGrandfatheredSysreqsRemoved` PASS & pre-existing `TST-TRK-087` fail, `21/21` `SYSREQ`s `100%` covered, `28/28` shards `<= 4,000` lines, governance `exit 0`). |
| `1.0.17` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Refined `REQ-PRO-074` (`[Planned]`, `REQ-PRO-074.1`/`.3`/`.4`/`.5`) for `ERROR:`/`FAIL:` threshold gating, `category_3_code_tags_without_spec`/`category_4_tsts_not_cited_back` JSON keys, subprocess non-zero JSON parsing, and `V<ver>__<code>` dossier normalization. |
| `1.0.18` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Promoted `REQ-PRO-074` to `[Implemented]` in Stage 4 (`tools/generate_release_verification_summary.py`, `docs/releases/README.md`, `tools/test_generate_release_verification_summary.py`). |
| `1.0.19` | 2026-11-18 | AI Agent (`ATT-8200`) | `ATT-8200` | Promoted `REQ-PRO-074` to `[Verified]` after Stage 5 verification (`test_generate_release_verification_summary.py` `22/22` OK, `ReleaseManagerSystemEvidenceContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.20` | 2026-11-18 | AI Agent (`ATT-8875`) | `ATT-8875` | Refined `REQ-PRO-100` (`[Planned]`, `REQ-PRO-100.4`) for sibling-scoped `generate_test_evidence` import isolation and `skip_kover`/`--no-kover` Höchstmaß mirror parity. |
| `1.0.21` | 2026-11-18 | AI Agent (`ATT-8875`) | `ATT-8875` | Promoted `REQ-PRO-100` to `[Implemented]` in Stage 4 (`tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/hoechstmass/tools/generate_test_evidence.py`, `tools/test_jira_accounts.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`). |
| `1.0.22` | 2026-11-18 | AI Agent (`ATT-8875`) | `ATT-8875` | Promoted `REQ-PRO-100` to `[Verified]` after Stage 5 verification (`tools.test_jira_accounts` `102/102` OK, `tools/hoechstmass/tools` `62/62` OK, `tools.test_generate_test_evidence` `8/8` OK, `HoechstmassToolingContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.23` | 2026-11-18 | AI Agent (`ATT-8876`) | `ATT-8876` | Refined `REQ-PRO-108` (`[Planned]`, `REQ-PRO-108.3`) for sibling-scoped `parallel_sprint_lock` import isolation against cross-directory `sys.modules` shadowing and Höchstmaß `parallel_sprint_lock.py` commit trailer parity. |
| `1.0.24` | 2026-11-18 | AI Agent (`ATT-8876`) | `ATT-8876` | Promoted `REQ-PRO-108` to `[Implemented]` in Stage 4 (`tools/hoechstmass/tools/parallel_sprint_lock.py`, `tools/test_jira_accounts.py`, `tools/test_flock_serialization.py`, `tools/test_jira_datacenter.py`, `tools/hoechstmass/tools/test_hoechstmass_tools.py`). |
| `1.0.25` | 2026-11-18 | AI Agent (`ATT-8876`) | `ATT-8876` | Promoted `REQ-PRO-108` to `[Verified]` after Stage 5 verification (`tools.test_jira_accounts` + `tools.test_flock_serialization` + `tools.test_jira_datacenter` `136/136` OK, `tools/hoechstmass/tools` `63/63` OK, poisoned-cache cross-dir `78/78` OK, `HoechstmassToolingContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.26` | 2026-11-18 | AI Agent (`ATT-8198`) | `ATT-8198` | Added `[Planned]` `REQ-PRO-132` (`REQ-PRO-132.1`–`REQ-PRO-132.4`: behavioral `createComposeRule()` UI test mandate, `189`-entry `(?:^\|/)ui/` `*Kt` reflection ratchet across `trainingtracker/ui/` + `banalservice/ui/`, `docs/coding_standards.md` §5.4 + Stage 4/5 skills update, and `RadarSettingsSectionTest` Compose remediation). |
| `1.0.27` | 2026-11-18 | AI Agent (`ATT-8198`) | `ATT-8198` | Promoted `REQ-PRO-132` to `[Implemented]` in Stage 4 (`UiReflectionOnlyTestAuditContractTest.kt`, `app/ui-reflection-baseline.txt`, `docs/coding_standards.md` v`1.0.1` §5.4, Stage 4/5 `SKILL.md`s, `RadarSettingsSectionTest.kt`). |
| `1.0.28` | 2026-11-18 | AI Agent (`ATT-8198`) | `ATT-8198` | Promoted `REQ-PRO-132` to `[Verified]` after Stage 5 verification (`31/31` targeted Gradle tests PASS across 5 suites, `189`-entry `(?:^\|/)ui/` baseline locked, `SourceTextReadingAuditContractTest` `4/4` PASS, governance `exit 0`). |
| `1.0.29` | 2026-11-18 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Added `[Planned]` `REQ-STB-020` (`REQ-STB-020.1`–`REQ-STB-020.5`: stop 1-Hz `WORKOUT_UPDATED_INTENT` & `_allWorkouts` cloning in `TrackerService`, discrete lifecycle edges, and `!finished` guards in `PeriodsRepository`, `AthleteProfileViewModel`, `KnownLocationsViewModel`). |
| `1.0.30` | 2026-11-18 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Promoted `REQ-STB-020` to `[Implemented]` in Stage 4 (`LiveWorkoutBroadcastTracker.kt`, `TrackerService.java` 3,556 LoC, `PeriodsRepository.kt`, `AthleteProfileViewModel.kt`, `KnownLocationsViewModel.kt`). |
| `1.0.31` | 2026-11-19 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Stage 4 Bounce 1/3 heal: replaced `@Deprecated` `SensorType.shortNameId` calls in `AthleteProfileViewModel.kt` with `SensorType.getShortName(getApplication())` for zero compiler warnings; set `REQ-STB-020` to `[Implemented]` pending Stage 5 re-verification. |
| `1.0.32` | 2026-11-19 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Promoted `REQ-STB-020` (`REQ-STB-020.1`–`REQ-STB-020.5`) to `[Verified]` after Stage 5 Bounce 1 verification (`470/470` `--rerun-tasks` across `74` suites, `0` compiler warnings, static baselines, live `emulator-5554` smoke; `ATT-8999_walkthrough.md`). |
| `1.0.33` | 2026-11-19 | AI Agent (`ATT-9018`, `--as agent1`) | `ATT-9018` | Added `[Planned]` `REQ-STB-021` (`REQ-STB-021.1`–`REQ-STB-021.5`: zero-split lazy `Climbs.db` deduplication, `LiveClimbsRepository` list sharing, bulk import `reloadWorkoutData`/`refreshClimbs()` deferral & zero duplicate `WORKOUT_UPDATED_INTENT`, `ThreadLocal` `DateFormat`, and `WorkoutRepository <= 4,973` / `DevicesDatabaseManager <= 1,671` LoC layering). |
| `1.0.34` | 2026-11-19 | AI Agent (`ATT-9018`, `--as agent1`) | `ATT-9018` | Promoted `REQ-STB-021` (`REQ-STB-021.1`–`REQ-STB-021.5`) to `[Implemented]` in Stage 4 (`ClimbsDatabaseManager.kt`, `ClimbDeduplicator.kt`, `ClimbDetector.kt`, `LiveClimbsRepository.kt`, `WorkoutClimbIngestionCoordinator.kt`, `WorkoutRepository.kt` `4,931` LoC, `BulkImportBatchContext.kt`, `LegacyImportEngine.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `AutoImportManager.kt`, `LastActiveDateFormatter.kt`, `DevicesDatabaseManager.java` `1,669` LoC). |
| `1.0.35` | 2026-11-19 | AI Agent (`ATT-9018`, `--as agent1`) | `ATT-9018` | Promoted `REQ-STB-021` (`REQ-STB-021.1`–`REQ-STB-021.5`) to `[Verified]` after Stage 4 (`105` suites / `517/517` tests) & Gate 4 (`14` suites / `110/110` tests, `0` warnings) verification (`ATT-9018_walkthrough.md`). |
| `1.0.36` | 2026-11-19 | Lane A Flash (`ATT-8199`, `--as agent1`) | `ATT-8199` | Added `[Planned]` `REQ-PRO-133` (`REQ-PRO-133.1`–`REQ-PRO-133.5`: evasion-resistant `SourceTextReadingAuditContractTest`, `RepositoryServiceCleanlinessContractTest` bytecode migration, `SystemContextContractTest` manifest migration, `22` `Recycle` baseline pruning & ratchet). |
| `1.0.37` | 2026-11-19 | Lane A Flash (`ATT-8199`, `--as agent1`) | `ATT-8199` | Promoted `REQ-PRO-133` to `[Implemented]` in Stage 4 (`SourceTextReadingAuditContractTest.kt`, `RepositoryServiceCleanlinessContractTest.kt`, `SystemContextContractTest.kt`, `app/lint-baseline.xml` `238 -> 216` with `0` `Recycle`, `app/build.gradle` `'Range'` `36`-issue rationale, `tools/check_static_analysis_baselines.py` `DEFAULT_LINT_CEILING=216`, `ReleaseCiAndLintConfigContractTest.kt`). |
| `1.0.38` | 2026-11-19 | Lane A Flash (`ATT-8199`, `--as agent1`) | `ATT-8199` | Promoted `REQ-PRO-133` (`REQ-PRO-133.1`–`REQ-PRO-133.5`) to `[Verified]` in Stage 5 reusing Gate 4 verified evidence (`Rule 7.5`: `63/63` targeted Gradle contract tests, `6/6` `test_check_static_analysis_baselines.py`, `:app:lintDebug` `0` errors / `0` `Recycle` / `216` baseline, `lint_cursor_safety.py` PASS; `ATT-8199_walkthrough.md`). |
| `1.0.39` | 2026-11-19 | Lane A Flash (`ATT-9071`, `--as agent1`) | `ATT-9071` | Added `[Planned]` `REQ-PRO-134` (`REQ-PRO-134.1`–`REQ-PRO-134.5`: merged-only `qa-audit` sampling, zero WIP fallback & 0/1-merged handling, SUP.9 `NON_FIX_RESOLUTION_LABELS` exemption + `labels` fetch, `_impl_plan.md` variant, verifier parity) and reconciled `REQ-PRO-091.2/.5/.6`. |
| `1.0.40` | 2026-11-19 | Lane A Flash (`ATT-9071`, `--as agent1`) | `ATT-9071` | Promoted `REQ-PRO-134` to `[Implemented]` in Stage 4 (`tools/jira_util.py`, `tools/hoechstmass/tools/jira_util.py`, `tools/verify_requirement_governance.py`, `tools/hoechstmass/tools/verify_requirement_governance.py`, offline unit test suites). |
| `1.0.41` | 2026-11-19 | Lane A Flash (`ATT-9071`, `--as agent1`) | `ATT-9071` | Promoted `REQ-PRO-134` (`REQ-PRO-134.1`–`REQ-PRO-134.5`) to `[Verified]` in Stage 5 reusing Gate 4 verified evidence (`Rule 7.5`: `test_jira_accounts.py` `107/107`, `test_hoechstmass_tools.py` `40/40`, `TST-PRO-134.5` PASS, `18/18` QA audits PASS, `ATT-9071_walkthrough.md`). |
| `1.0.42` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Added `[Planned]` `REQ-PRO-135` (`REQ-PRO-135.1`–`REQ-PRO-135.5`: serial Multi-OS & 9-language emulator sweep runner, `REQ-TST-004` physical-phone refusal, `docs/engineering/emulator_sweeps/` archive + `ALLOWED_ENGINEERING_ENTRIES` / `cm_plan.md`, `ensure-weekly-reviews` cadence + `qa_plan.md` / `release-manager` gate, `androidTest` click-through & offline tests). |
| `1.0.43` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Promoted `REQ-PRO-135` to `[Implemented]` in Stage 4 (`tools/run_multi_os_emulator_sweep.py`, `tools/jira_util.py`, `tools/verify_requirement_governance.py`, `docs/management/{cm_plan,qa_plan}.md`, `.agents/skills/release-manager/SKILL.md`, `MultiLocaleUiSweepAndroidTest.kt`, offline unit tests). |
| `1.0.44` | 2026-11-20 | Lane A Flash (`ATT-8222`, `--as agent1`) | `ATT-8222` | Promoted `REQ-PRO-135` (`REQ-PRO-135.1`–`REQ-PRO-135.5`) to `[Verified]` in Stage 5 reusing Gate 4 verified evidence (`Rule 7.5` SHA `de14d362`: `114/114` Python tests, `11/11` `verify_skills.py`, `:app:compileDebugAndroidTestKotlin` BUILD SUCCESSFUL, `ATT-8222_walkthrough.md`). |
| `1.0.45` | 2026-11-20 | Lane C Flash (`ATT-9179`, `--as agent1`) | `ATT-9179` | Set `REQ-PRO-132` (`REQ-PRO-132.1`, `REQ-PRO-132.4`) to `[Planned]` for `ATT-9179`: migrate `ElevationProfileGradeColorTest.kt` to behavioral `createComposeRule()` rendering `GradeLegend()`, remove from `app/ui-reflection-baseline.txt`, and ratchet ceiling `189 -> 188` (`178 -> 177` under `trainingtracker/ui/`). |
| `1.0.46` | 2026-11-20 | Lane C Flash (`ATT-9179`, `--as agent1`) | `ATT-9179` | Promoted `REQ-PRO-132` (`REQ-PRO-132.1`, `REQ-PRO-132.4`) to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9342` @ `10bde5ec`, `Rule 7.5` doc-only fast path): `24/24 PASS` across 5 Gradle suites, `4/4` Python linters PASS, `ATT-9179_walkthrough.md`. |
| `1.0.47` | 2026-11-20 | Lane C Flash (`ATT-9319`, `--as agent1`) | `ATT-9319` | Set `REQ-PRO-135` (`REQ-PRO-135.1`, `REQ-PRO-135.5`) to `[Planned]` for `ATT-9319`: `--test-apk` install + fail-closed `adb install` / `am instrument`, post-instrument `am start -W` active App-UI & non-launcher XML/PNG validation, API < 33 (`adb root` + `uid=0` + `persist.sys.locale`) fallback, and `emulator-5554` smoke verification. |
| `1.0.48` | 2026-11-20 | Lane C Flash (`ATT-9319`, `--as agent1`) | `ATT-9319` | Promoted `REQ-PRO-135` (`REQ-PRO-135.1`, `REQ-PRO-135.5`) to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9369` @ `06623b57`, `Rule 7.5` doc-only fast path): `4/4` `test_run_multi_os_emulator_sweep.py` OK, `530/530` `tools/test_*.py` OK, `4/4` linters PASS, live `Pixel_5_Android_12` (`en` + `de`) App-UI smoke verified (`ATT-9319_walkthrough.md`). |
| `1.0.49` | 2026-11-20 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Added `[Planned]` `REQ-STB-022` (`REQ-STB-022.1`–`REQ-STB-022.4`: headless `BuildConfig.DEBUG`-only heap watchdog, 30 s CSV + latest-20 prune, one-shot `>= 70%` 2-sample `.hprof` dump + `>= 1 GB` disk / latest-2 prune, backup XML exclusions, and Pixel 10 device-hygiene workflow). |
| `1.0.50` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Promoted `REQ-STB-022` to `[Implemented]` in Stage 4 (`DebugHeapWatchdog.kt`, `TrackerService.java` `3,537` LoC, `data_extraction_rules.xml`, `full_backup_content.xml`, `aspice_governance.md` `v1.0.6`, `sprint-planner/SKILL.md`, `architecture.md` `v1.0.16`, `tracker_service.md` `v1.0.5`). |
| `1.0.51` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Promoted `REQ-STB-022` (`REQ-STB-022.1`–`REQ-STB-022.4`) to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9402` @ `7feb5c06`, `Rule 7.5` doc-only fast path): `41/41` targeted Gradle tests across 7 suites (`DebugHeapWatchdogTest` `7/7`, `TrackerServiceHeapWatchdogTest` `2/2`, `TrackerServiceStateMachineCharacterisationTest` `8/8`, `BackupRulesXmlValidationTest` `4/4`, `ArchitectureConformanceContractTest` `11/11`, `DetailedDesignParityContractTest` `3/3`, `SourceTextReadingAuditContractTest` `6/6`), `11/11` `verify_skills.py`, `21/21` `test_agent_emulator.py`, `4/4` linters, and `ATT-9352_walkthrough.md`. |
| `1.0.52` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Stage 6 Bounce 1/3 heal: deferred `countActiveDevicesSafely(banalService)` strictly behind the 30-second sampling gate in `DebugHeapWatchdog.kt` via `onTickWithCountProvider` (`0` per-second `LinkedList` allocations on intermediate ticks); reset `REQ-STB-022` to `[Implemented]` pending Stage 5 re-verification. |
| `1.0.53` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Promoted `REQ-STB-022` (`REQ-STB-022.1`–`REQ-STB-022.4`) to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9404` @ `c4035319`, `Rule 7.5` doc-only fast path): `21/21` targeted Gradle tests (`DebugHeapWatchdogTest` `8/8` incl. `onTickBanalService_queriesActiveDevicesOnlyOncePer30Seconds`, `TrackerServiceHeapWatchdogTest` `2/2`, `ArchitectureConformanceContractTest` `11/11`) plus unchanged `7feb5c06` suites (`TrackerServiceStateMachineCharacterisationTest` `8/8`, `BackupRulesXmlValidationTest` `4/4`, `DetailedDesignParityContractTest` `3/3`, `SourceTextReadingAuditContractTest` `6/6`, `verify_skills.py` `11/11`, `test_agent_emulator.py` `21/21`, `4/4` linters, `ATT-9352_walkthrough.md`). |
| `1.0.54` | 2026-11-21 | Lane A Neon (`ATT-9343`, `--as agent1`) | `ATT-9343` | Added and verified `REQ-STB-023` (`REQ-STB-023.1`–`REQ-STB-023.5`: live EKF `recordSnapshots = false` & bounded `MAX_SNAPSHOTS = 4096` ring, throttled `setLastActive()`, Polar SDK `BleLogger.setLoggerInterface(null)`, `DROP_OLDEST` backpressure + zero-`String.format` CSV + `scope.cancel()`; Gate 4 `ATT-9406` & Stage 6 PASS @ `344ad639`, `141/141` PASS). |
| `1.0.55` | 2026-11-21 | Lane C Flash (`ATT-9244`, `--as agent1`) | `ATT-9244` | Added and verified `REQ-STB-024` (`REQ-STB-024.1`–`REQ-STB-024.4`: immediate `PebbleService` stopSelf/START_NOT_STICKY when appMessages unsupported, guarded teardown, `PebbleDatabaseManager` reopen guard + `closeIfInitialized()`, `23/23` PASS @ `146eb843`, Stage 6 PASS). |
| `1.0.56` | 2026-11-21 | Lane A Neon (`ATT-9344`, `--as agent1`) | `ATT-9344` | Added and verified `REQ-STB-025` (`REQ-STB-025.1`–`REQ-STB-025.4`: crash-recovery `LAP_NR` continuity via `MyAccumulatorSensor` `mZeroValue` normalization, `PolarRawSidecarRecovery` `.tmp` salvage & export fallback, silent barometer re-anchor, and pre-slew ERTS sustained-step compensation; `130/130` PASS @ `a98d0157`, live `am crash` verified, Stage 6 PASS). |
| `1.0.57` | 2026-11-21 | Lane 2 Author (`ATT-6176`, `--as agent1`) | `ATT-6176` | Added `[Planned]` `REQ-STB-026` (`Derived (SW-only)`) specifying pre-dereference null guard before `createWheelSpeedSensors()` and finite/`null` standstill pace in `ANTBikePowerDevice.onNewCalculatedWheelSpeed`. |
| `1.0.58` | 2026-11-21 | Lane 2 Author (`ATT-6176`, `--as agent1`) | `ATT-6176` | Promoted `REQ-STB-026` (`REQ-STB-026.1`–`.2`) to `[Implemented]` in Stage 4 (`ANTBikePowerDevice.java`, `ANTBikePowerDeviceTest.kt`). |
| `1.0.59` | 2026-11-21 | Lane 2 Author (`ATT-6176`, `--as agent1`) | `ATT-6176` | Promoted `REQ-STB-026` (`REQ-STB-026.1`–`.2`) to `[Verified]` in Stage 5 (`Rule 7.5` doc-only fast path reusing Gate 4 `ATT-9566` @ `8d76a1f4`: `ANTBikePowerDeviceTest` `10/10`, `ArchitectureConformanceContractTest` `11/11`, `4/4` linters PASS; `ATT-6176_walkthrough.md`). |
| `1.0.60` | 2026-11-22 | Lane 2 Author (`ATT-9567`, `--as agent1`) | `ATT-9567` | Added `[Verified]` `REQ-PRO-136` (`REQ-PRO-136.1`–`.3`: Weekly Full Test Suite as 4th pillar in `ensure-weekly-reviews`, overdue-first Jira deduplication, and unified `days_threshold=6` across all 4 weekly pillars) and aligned `REQ-PRO-095.3/.4`, `REQ-PRO-096.3/.4`, and `REQ-PRO-135.4` to the 6-day cadence. |
| `1.0.63` | 2026-11-22 | Lane 1 Author (`ATT-9498`, `--as agent1`) | `ATT-9498` | Added `[Planned]` `REQ-PRO-138` (`REQ-PRO-138.1`–`.2`, `N/A - Python tooling only`) to surface a latest `FAIL`/unknown emulator sweep in `docs/engineering/emulator_sweeps/` as an explicit `Open Release Deviation` in `tools/baseline_manager.py` manifests. |
| `1.0.64` | 2026-11-22 | Lane 1 Author (`ATT-9498`, `--as agent1`) | `ATT-9498` | Promoted `REQ-PRO-138` (`REQ-PRO-138.1`–`.2`) to `[Verified]` (`tools/baseline_manager.py` strict `^\d{4}-\d{2}-\d{2}_sweep\.md$` filter & `_collect_latest_emulator_sweep_deviation()`; `tools/test_baseline_manager.py` `7/7` PASS, total `47/47` Python tests PASS). |
| `1.0.66` | 2026-11-26 | Lane 2 Author (`ATT-9743`, `--as agent1`) | `ATT-9743` | Refined `REQ-PRO-135.1` Weekly 9-Language Emulator Sweep Protocol so scrollable screens (`MorningHrvCheckScreen`, `Settings`, `EditEquipmentDialog`, etc.) are explicitly scrolled when inspecting `de`/`pl`/`es`/`fr`/`pt` to catch below-the-fold chip/button rows and mid-word orphan breaks (`ATT-9741`). |
| `1.0.67` | 2026-11-26 | Lane 1 Author (`ATT-9734`, `--as agent1`) | `ATT-9734` | Added `[Planned]` `REQ-STB-027` (`REQ-STB-027.1`–`.5`, `Derived (SW-only)`) for quantized map zoom isolation, layer memoization, in-place location marker updates, `onTrimMemory`/`onLowMemory` Mapsforge & marker cache eviction, `ObserveLiveSegmentWakeup` isolation, and sawtooth-aware `DebugHeapWatchdog` `.hprof` capture. |
| `1.0.68` | 2026-11-26 | Lane 1 Author (`ATT-9734`, `--as agent1`) | `ATT-9734` | Promoted `REQ-STB-027` (`REQ-STB-027.1`–`.5`) to `[Verified]` after Stage 5 verification (`69/69` PASS across 13 targeted JVM/Compose/contract suites, `0` new compiler warnings, `TrackingTabsScreen.kt = 1,489/1,500` LoC, `TrainingApplication.java = 1,987/2,050` LoC, live `emulator-5554` `RUNNING_LOW`/`RUNNING_CRITICAL` smoke `0` crashes + inspected PNG). |
| `1.0.69` | 2026-11-27 | Lane 1 Author (`ATT-9795`, `--as agent1`) | `ATT-9795` | Refined and verified `REQ-SIM-003` (`tools/replay_workout.py`): added legacy `6a4e3202` `'notify'`, RearVue 820 Service `6a4e2f00` (`6a4e2f11`/`6a4e2f14`), `0x2A24` profiles (`rtl515`, `rtl516` StVZO, `rearvue820`, `rvr315`), thread-safe `pyqtSignal` color-coded/animated light display & transition log, Sim->Phone push buttons, and headless CLI light event logging (`72/72` `tools/test_replay_workout.py`, `9/9` `tools/test_ble_radar_simulator.py`). |
| `1.0.70` | 2026-11-27 | Lane 3 Author (`ATT-9800`, `--as agent1`) | `ATT-9800` | Added `[Implemented]` `REQ-PRO-139` (`REQ-PRO-139.1`–`.3`) for guarded `--as coordinator close-retro <KEY>`, bare `Review & Retro` title normalization in `ensure-retro`, anchored ceremony-ticket classification, and `aspice_governance.md`/`SKILL.md` alignment. |
| `1.0.71` | 2026-11-27 | Lane 2 Author (`ATT-9495`, `--as agent1`) | `ATT-9495` | Updated `REQ-PRO-074.4`/`.5` for case-insensitive `[AWAITING`/`[PENDING` QA sign-off placeholder rejection in `collect_sys5_summary()` (Finding K1-R), regenerated `docs/releases/V5.0.0/verification_summary.md`, and added `--check-release-gate` strict check mode (`SWER-05`) wired into `.github/workflows/android-release.yml` and `.agents/skills/release-manager/SKILL.md`. |
| `1.0.72` | 2026-11-27 | Lane 2 Author (`ATT-9500`, `--as agent1`) | `ATT-9500` | Hardened `REQ-PRO-119.2` (`baseline_manager.py manifest` resolves case-insensitive `sprint_<name>` & `sprint_<id>` test evidence and exits non-zero on `FAIL` governance / `NONE` evidence) and `REQ-PRO-091.1` (`qa-audit` & `sprint-metrics` `--repo-root`, detached/behind-HEAD guard, and `https://atrainingtracker.atlassian.net` browse URL standardization across `jira_util.py` and skill templates; Finding M16). |
| `1.0.73` | 2026-11-27 | Lane 2 Author (`ATT-9503`, `--as agent1`) | `ATT-9503` | Tightened `REQ-PRO-089.1` global Kover floors to `70%` line / `50%` branch and extended `REQ-PRO-123.2`/`.4` with active Gradle `:app:pmdMain` (`config/pmd/ruleset.xml`, `app/pmd-baseline.xml` at `62` entries, `--require-pmd` CI ratchet) and Detekt baseline burn-down (`9,509 -> 9,153`). |
| `1.0.74` | 2026-11-27 | Lane 2 Author (`ATT-9520`, `--as agent1`) | `ATT-9520` | Added and verified `REQ-PRO-140` (`REQ-PRO-140.1`–`.4`): executed all 6 real-APK SYS.4 integration measures (`SYS-INT-001`..`SYS-INT-006` for `SYS-IF-01`..`SYS-IF-06`, `6/6 PASS`, `executes_android_app=true`, `logcat_clean=true`) on `emulator-5554` (`d4858b88`), tagged all 9 `INT-SWE` suites & `AppSmokeAndroidTest` with `SYS-IF-*`/`SYSREQ-*`, unified `SYS-INT-*` vs `SIM-*` IDs, and re-anchored all 21 `SYSREQ-*` Verification Methods to `SYS-INT-*`/`SYS-VRF-*`. |
| `1.0.75` | 2026-11-28 | Lane 1 Author (`ATT-9822`, `--as agent1`) | `ATT-9822` | Refined & verified `REQ-STB-027.3` for dynamic `memoryClass`-bounded `ByteBoundedTileLruCache` capacity (`4–16 MiB` / `<= 8 MiB` low-RAM in `256x256` mode; `24–32 MiB` only in capable HiDPI `512x512` mode) while preserving non-blocking `trimMemory()` eviction (`107/107 PASS` across 12 suites + live `emulator-5554` smoke). |
| `1.0.76` | 2026-11-28 | Lane 1 Author (`ATT-9810`, `--as agent1`) | `ATT-9810` | Refined & verified `REQ-SIM-003.3` (`tools/replay_workout.py`): enforced strict capability-based UI/CLI/GATT gating across `rtl515`, `rtl516`, `rearvue820`, and `rvr315` (omitting `6a4e3204` and disabling `+ Truck`/`+ Close (<1.5m)` on V1-only profiles, disabling non-StVZO light buttons on `rtl516`, disabling all light buttons on `rvr315`, and enabling full V2 + 5-mode light controls on `rearvue820`). |
| `1.0.77` | 2026-11-28 | Lane 3 Author (`ATT-9827`, `--as agent1`) | `ATT-9827` | Added `[Planned]` `REQ-STB-028` (`REQ-STB-028.1`–`.5`, `Derived (SW-only)` enforcing `SYSREQ-TRK-001`/`003`/`004`/`010`) for `CleanupMapView` pre-destroy teardown, viewport culling of map overlays & direction arrows, bounded-overview `LiveClimbsRepository` + lazy active-climb hydration, `flatMapLatest` gating in `TrackingViewModel.observeMapState()`, and pre-compiled `TRAILING_VARIANT_REGEX`. |
| `1.0.78` | 2026-11-28 | Lane 3 Author (`ATT-9827`, `--as agent1`) | `ATT-9827` | Gate 3 Rev 2 hardening on `REQ-STB-028.2/.3/.4`: added Null-Island validation & `MapSegment` `minLat..maxLng` population + `key(arrow.position)`, `minAlt`/`maxAlt` overview preservation + `lastSegmentIndex = null`/`hydratedClimbId`/`inFlightHydrationId` + `ClimbOnMapScreen` `getFullClimbById(id)` hydration, and 3-mode `(showMap, showElevationProfile, isUiActive)` gating via extracted `TrackingMapStateFlowBuilder`. |
| `1.0.79` | 2026-11-28 | Lane 3 Author (`ATT-9827`, `--as agent1`) | `ATT-9827` | Promoted `REQ-STB-028` (`REQ-STB-028.1`–`.5`) to `[Verified]` after Stage 4/5 verification (`75/75 PASS` across 12 targeted JVM/Robolectric/Compose/contract suites, `TrackingViewModel.kt` `1,386/1,500` LoC, `emulator-5554` live map/tab verification with 3 inspected screenshots & `0` crashes, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9827/`). |
| `1.0.80` | 2026-11-28 | Lane 1 Author (`ATT-9846`, `--as agent1`) | `ATT-9846` | Added `[Planned]` `REQ-STB-030` (`REQ-STB-030.1`–`.3`) for `TuningPreferencesDataStore` reuse of `SafeDataStoreResolver` (`hasUsableFilesDir`, `resolveSafePreferencesDataStore`, `safeDataStoreScope`, `safeData`) and `@After` test-singleton teardown sweep. |
| `1.0.81` | 2026-11-28 | Lane 1 Author (`ATT-9846`, `--as agent1`) | `ATT-9846` | Promoted `REQ-STB-030` (`REQ-STB-030.1`–`.3`) to `[Verified]` (`143/143 PASS` across 19 targeted unit, Robolectric & contract suites; `TuningPreferencesDataStore.kt` `2405/2410` LoC, `SettingsDataStore.kt` `1492/1500` LoC). |
| `1.0.82` | 2026-11-28 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Added `[Planned]` `REQ-STB-029` (`REQ-STB-029.1`–`.4`, `Derived (SW-only)` enforcing `SYSREQ-TRK-001`/`003`) for thread-safe `GoogleMapsAvailabilityGuard` GMS resource probe, startup `MapsInitializer` protection, gating across all 7 `GoogleMap` hosts + 5 `isPlayAvailable` screens, and 9-locale `google_maps_unavailable` fallback. |
| `1.0.83` | 2026-11-28 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Gate 3 (`ATT-9884`) Rev 2 hardening on `REQ-STB-029.1`–`.3`: `@MainThread` Looper guard on `safeInitialize`, `invalidateCache() + safeInitialize` on Play Services repair, `CleanupMapView.onStart()` defense-in-depth (`recordFailureAndMarkUnavailable`), `MapUtils.vectorToBitmap` `runCatching`, `ManualClusterScreen` `CameraUpdateFactory` guard, decoupled GPS vs Maps fallback in `LapEditBottomSheet`, and `LocalInspectionMode`-first guard ordering (`LocationMiniMap`). |
| `1.0.84` | 2026-11-28 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Promoted `REQ-STB-029` (`REQ-STB-029.1`–`.4`) to `[Verified]` after Stage 4/5 verification (`96/96 PASS` across 14 targeted JVM/Robolectric/Compose/localization/contract suites, `GoogleMapsAvailabilityGuard.kt` `248/250` LoC, `Rule 8.5` Light/Dark/`de` + live `emulator-5554` Map PNGs inspected with `0` crashes, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9880/`). |
| `1.0.85` | 2026-11-29 | Lane 2 Author (`ATT-9880`, `--as agent1`) | `ATT-9880` | Stage 6 BOUNCE 1/5 healing on `REQ-STB-029.1`/`.2`: transient non-`SUCCESS` Play Services / `MapsInitializer` statuses return `false` without permanently poisoning `cachedReady` (auto-recovering on `SUCCESS`); only `Throwable`-based failures latch `false`; recaptured `ATT-9880_emulator_map.png` during an active replayed workout. |
| `1.0.86` | 2026-11-29 | Lane 3 Author (`ATT-9903`, `--as agent1`) | `ATT-9903` | Added `[Planned]` `REQ-STB-031` (`REQ-STB-031.1`–`.4`, `Derived (SW-only)` enforcing `SYSREQ-TRK-001`/`003`) for off-main-thread external/cache storage pre-warm, generation-fenced deferred `@MainThread safeInitialize`, reactive `StateFlow<MapsReadinessState>` (`WARMING_UP`/`READY`/`UNAVAILABLE`), and non-blocking Compose gating across all 7 `GoogleMap` hosts + 5 screen providers against `ContextImpl.mSync` ANRs. |
| `1.0.87` | 2026-11-29 | Lane 3 Author (`ATT-9903`, `--as agent1`) | `ATT-9903` | Gate 3 (`ATT-9920`) Rev 2 hardening on `REQ-STB-031.1`/`.3`/`.4`: unconditional Compose `LaunchedEffect` retry + silent `UNAVAILABLE -> READY` transient auto-recovery, `@Volatile` fast-path + off-lock single GMS probe (`probeAlreadyPassed = true`), static non-animating `GoogleMapsWarmingUpPlaceholder` (`waitForIdle()` safe), inline Robolectric/JVM executor, `OfflineMapStorage.MAPS_DIR_NAME` pre-warm, `LapEditBottomSheet` precedence, and `isGoogleMapsReady` latch sync. |
| `1.0.88` | 2026-11-29 | Lane 3 Author (`ATT-9903`, `--as agent1`) | `ATT-9903` | Promoted `REQ-STB-031` (`REQ-STB-031.1`–`.4`) to `[Verified]` after Stage 4/5 verification (`118/118` PASS across 15 targeted JVM/Robolectric/Compose/contract suites, `:app:pmdMain` `0` new violations, `GoogleMapsAvailabilityGuard.kt` `420/420` LoC, `Rule 8.5` Light/Dark placeholder + live `emulator-5554` cold-start & Map PNGs inspected with `0` crashes/ANRs, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9903/`). |
| `1.0.89` | 2026-11-29 | Lane 3 Author (`ATT-9907`, `--as agent1`) | `ATT-9907` | Added `[Planned]` `REQ-STB-032` (`REQ-STB-032.1`–`.4`, `Derived (SW-only)`) for per-tab `TrackingViewModel` camera preservation, Frame-0 `GoogleMapOptions.camera(...)` seeding, instant first Follow-Me `move()` / unchanged-input skip, and Google Maps + Offline OSM parity across `CleanupMapView` teardown. |
| `1.0.90` | 2026-11-29 | Lane 3 Author (`ATT-9907`, `--as agent1`) | `ATT-9907` | Promoted `REQ-STB-032` (`REQ-STB-032.1`–`.4`) to `[Verified]` after Stage 4/5 verification (`103/103` PASS across 15 targeted JVM/Robolectric/Compose/contract suites including `MapCameraPersistenceTest` `8/8`, `0` new Detekt or compiler findings across all 7 touched files, all LoC budgets met, and live `emulator-5554` Map -> `padrão` -> Map pixel-identical camera preservation verified via `Rule 8.5` PNG inspection with `0` crashes/ANRs). |
| `1.0.91` | 2026-11-29 | Lane 3 Author (`ATT-9893`, `--as agent1`) | `ATT-9893` | Added `[Planned]` `REQ-STB-033` (`REQ-STB-033.1`–`.4`, `Derived (SW-only)` enforcing `SYSREQ-TRK-001`) for O(N) complex-phasor Bike Bell PCM synthesis, lazy/off-main-thread `TrackingTabsViewModel` bell initialization, async `MainActivityWithNavigation` GMS check & deduplicated `TrainingApplication` staging purge, and API 36 sweep settle + `Status: timeout` fail-fast. |
| `1.0.92` | 2026-11-29 | Lane 3 Author (`ATT-9893`, `--as agent1`) | `ATT-9893` | Gate 3 (`ATT-9932`) Rev 2 hardening on `REQ-STB-033.2`/`.3`: specified non-blocking lock protocol (construct & close late/duplicate instances outside `bellSynthesizerLock`, atomic `onCleared()` detach, pre-warm error containment) and dedicated isolated `lifecycleScope.launch(ioDispatcher)` for GMS check. |
| `1.0.93` | 2026-11-30 | Lane 3 Author (`ATT-9893`, `--as agent1`) | `ATT-9893` | Promoted `REQ-STB-033` (`REQ-STB-033.1`–`.4`) to `[Verified]` after Stage 4/5 verification (`138/138` PASS across 14 targeted JVM/Robolectric/Compose/contract suites, `9/9` `tools/test_run_multi_os_emulator_sweep.py` OK, `:app:pmdMain` clean, `0` new Detekt issues, all LoC budgets met, live `emulator-5554` cold `am start -W` `Status: ok` `6.73s`/`7.87s` with `0` crashes/ANRs + `Rule 8.5` PNG inspected, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9893/`). |
| `1.0.94` | 2026-11-30 | Lane 3 Author (`ATT-9524`, `--as agent1`) | `ATT-9524` | Added `REQ-PRO-097.6` (`ATT-9524` / Finding C-10): V5.0.0 release-level project plan (`docs/management/release_plan.md` v2.0.0), `-- Release VX.Y --` cut-line weekly burn-up & high-DPI Gantt/Burn-Up PNG (`docs/management/v5_0_0_roadmap_burnup.png`) synced to `Wochen Review & Retro`, and `RETRO_ALLOWLIST_PATTERNS` allowlisting. |
| `1.0.95` | 2026-11-30 | Lane 3 Author (`ATT-9517`, `--as agent1`) | `ATT-9517` | Refined `REQ-PRO-091.1`/`.5`/`.6` and `REQ-PRO-096.1` (`SUP.1.BP1`–`BP7`): exclusive `--as qa` for `qa-audit` (rejecting `agent1`/`agent2`/`coordinator`), `qa` blocked from authoring/gates/Stage-6, controlled provenance (`Account Provisioning`, `Account Isolation`, `Model`, `Vendor`, `Independence Status`) without hard-coded claims, KW48 `E-01` tier-aware `tier-a`/`tier-b`/`tier-c` QA strings, `weekly_qa_*.md` verification, and PAM 4.0 `SUP.1.BP1`–`BP7` migration in `qa_plan.md` & `aspice_audits/README.md`. |
| `1.0.96` | 2026-11-30 | Lane 3 Author (`ATT-9922`, `--as agent1`) | `ATT-9922` | Added `[Planned]` `REQ-TST-005` (`REQ-TST-005.1`–`.4`, `Derived (SW-only)`) for extended deterministic on-device `androidTest` coverage: Golden E2E workout lifecycle, real Android config-change/background-foreground lifecycle resilience, deep multi-locale (`de`/`pl`) Compose UI/dialog/detail/landscape layout audit, and weekly `connectedDebugAndroidTest` execution guidance. |
| `1.0.97` | 2026-11-30 | Lane 3 Author (`ATT-9922`, `--as agent1`) | `ATT-9922` | Promoted `REQ-TST-005` (`REQ-TST-005.1`–`.4`) to `[Verified]` after 2× consecutive `18/18 PASS` (`0` flakes, `0` crashes) `./gradlew :app:connectedDebugAndroidTest` runs on `emulator-5554` (`Pixel_8_Android_15`), `146/146` `tools/test_jira_accounts.py` PASS, `0` Detekt violations, and `Rule 8.5` inspection of 5 authentic `de`/Landscape PNG screenshots. |
| `1.0.98` | 2026-11-30 | Lane 1 Author (`ATT-9516`, `--as agent1`) | `ATT-9516` | Added and verified `REQ-PRO-142` (`REQ-PRO-142.1`–`.3`, Finding `C-02`, `[Verified]`): unreleased `develop` integration baseline vs. `Erledigt`-only `check-release-acceptance` gate, automatic `[Verified]`$\rightarrow$`[Implemented]` REQ/TST revert on PO rejection / major-critical follow-up bug + `ATT-8958` verified `Erledigt` triage, and weekly PO decision cadence with visible `NOT PERFORMED` open deviations. |
| `1.0.99` | 2026-11-30 | Lane 3 Author (`ATT-9942`, `--as agent1`) | `ATT-9942` | Added `[Planned]` `REQ-STB-034` (`REQ-STB-034.1`–`.4`, `Derived (SW-only)`) for `LiveWorkoutSession` numerical/snapshot hardening, non-paused ECG RR capture & stop detachment, `AutoPauseManager` `@Volatile` & lock-free tone IPC, and `SampleClockSynchronizer` per-future lock-free FIFO & `RejectedExecutionException` safety. |
| `1.0.100` | 2026-11-30 | Lane 3 Author (`ATT-9942`, `--as agent1`) | `ATT-9942` | Promoted `REQ-STB-034` (`REQ-STB-034.1`–`.4`) to `[Verified]` after Gate 3 (`ATT-9961`), `170/170 PASS` across 15 targeted JVM/Robolectric/contract suites, `:app:pmdMain` `0` issues, `:app:detekt` `0` issues on touched files, `TrackerService.java` `3,217/3,220` LoC, live `emulator-5554` Start/Pause/Resume/Stop smoke (`0` crashes/ANRs), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9942/`. |
| `1.0.101` | 2026-11-30 | Lane 3 Author (`ATT-9941`, `--as agent1`) | `ATT-9941` | Added `[Planned]` `REQ-STB-035` (`REQ-STB-035.1`–`.3`) for exact UTF-8 byte-budgeted valid JSON serialization in `WorkoutRecordingErrorCollector.toJson()`, 64-key `errorMap` cap with overflow aggregator, and 9-language `formatEmailBody()` localization. |
| `1.0.102` | 2026-11-30 | Lane 3 Author (`ATT-9941`, `--as agent1`) | `ATT-9941` | Promoted `REQ-STB-035` (`REQ-STB-035.1`–`.3`) to `[Verified]` (`44/44 PASS` across 5 targeted suites: `WorkoutDiagnosticCollectorTest` `10/10`, `WorkoutDiagnosticBottomSheetTest` `5/5`, `PostWorkoutFinalizerTest` `9/9`, `TranslationParityTest` `12/12`, `HardcodedStringsAndUnitsContractTest` `8/8`; `:app:detekt` `0` issues with `app/detekt-baseline.xml` untouched; Compose UI screenshot inspected). |
| `1.0.103` | 2026-11-30 | Lane 1 Author (`ATT-9944`, `--as agent1`) | `ATT-9944` | Added `[Planned]` `REQ-PRO-143` (`REQ-PRO-143.1`–`.4`, `ATT-8313` remediation): real-SUT rewrite of export/ERTS/decoupled-summary tests, dead `TrackerService` member removal & live `WorkoutRepository.recordLiveSample()` retargeting, deterministic real-`endWorkout`/`ClockTickSnapshot`/latch/XML-DOM tests, and `tracker.model` cycle-breaking decoupling. |
| `1.0.104` | 2026-11-30 | Lane 3 Author (`ATT-9944`, `--as agent1`) | `ATT-9944` | Promoted `REQ-PRO-143` (`REQ-PRO-143.1`–`.4`) to `[Verified]` after targeted unit & architecture contract suites, `:app:detekt` `0` unbaselined issues, `:app:pmdMain` `0` new Java issues (`TrackerService.java` `3,053 / 3,220` LoC, `WorkoutRepository.kt` `5,103 / 5,117` LoC), and `0` `Thread.sleep` barriers in `tracker/` tests. |
| `1.0.105` | 2026-11-30 | Lane 1 Author (`ATT-9940`, `--as agent1`) | `ATT-9940` | Added `[Planned]` `REQ-STB-036` (`REQ-STB-036.1`–`.4`) for `TrackerService` FGS fallback notification & `START_NOT_STICKY` fatal aborts, `WorkoutPostProcessingService` try-guarded notification build / locked `stopService()` / `onDestroy()` + `15_000 ms` TTL `pendingFgsGeneration` cleanup, `WorkoutPostProcessingNotificationManager` null-safe `applicationContext`, and atomic receiver rollback / synchronized 24h-bounded `acquireWakeLock()` / `mTrainingApplication` guards. |
| `1.0.106` | 2026-11-30 | Lane 1 Author (`ATT-9940`, `--as agent1`) | `ATT-9940` | Gate 3 (`ATT-9974`) Rev 2 hardening on `REQ-STB-036.2`: fenced `onDestroy()` pending cleanup on `!handledStartCommand && (!onCreateCalled || pendingFgsGeneration <= createdAtGeneration)` so delayed `onDestroy()` after failed promotion or `ACTION_STOP` never wipes newer `N+1` generations, and reset `pendingFgsTimestampMs = 0L` on all clear paths without `> 0L` TTL gating. |
| `1.0.107` | 2026-12-01 | Lane 1 Author (`ATT-9940`, `--as agent1`) | `ATT-9940` | Promoted `REQ-STB-036` (`REQ-STB-036.1`–`.4`) to `[Verified]` after Gate 3 (`ATT-9974` PASS), `146/146 PASS` across 14 targeted JVM/Robolectric/contract suites (`2bbf0ee0`), `:app:pmdMain` `0` issues, `:app:detekt` `0` unbaselined issues, `TrackerService.java` `3,202 / 3,220` LoC, `TrackerServiceLifecycleHelper.kt` `118 / 120` LoC, live `emulator-5554` Start/FGS smoke (`isForeground=true foregroundId=1`, `0` crashes/errors, `Rule 8.5` PNG inspected), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9940/`. |
| `1.0.108` | 2026-12-01 | Lane 3 Author (`ATT-9982`, `--as agent1`) | `ATT-9982` | Added `[Planned]` `REQ-PRO-144` (`REQ-PRO-144.1`–`.4`) for weekly PO-approved Play Store Open Testing (`beta`) release workflow from `develop` (6th weekly backlog pillar, `-PbetaVersionName` override, `baseline_manager.py` beta helpers, SHA-pinned failure-safe `.github/workflows/android-weekly-beta.yml`, and ASPICE/Play Console setup docs). |
| `1.0.109` | 2026-12-01 | Lane 3 Author (`ATT-9982`, `--as agent1`) | `ATT-9982` | Gate 3 (`ATT-9984`) Rev 2 hardening on `REQ-PRO-144.1`–`.4`: non-deprecated `tracks: beta` + `serviceAccountJsonPlainText`/`releaseFiles`/`mappingFile`, substantive commit filtering excluding `chore(beta|baseline): bump versionCode`, normal vs. concurrent-push `max(origin_vc, uploaded_vc)` + `git config` bot identity, immutable annotated `beta/*` tags via `baseline_manager.py tag` (`REQ-PRO-119.1`), `(status != "Erledigt" OR summary ~ "<week_label>")` + `tier="tier-a"`, and end-to-end `jira_comment_posted` closing audit loop. |
| `1.0.110` | 2026-12-01 | Lane 3 Author (`ATT-9982`, `--as agent1`) | `ATT-9982` | Promoted `REQ-PRO-144` (`REQ-PRO-144.1`–`.4`) to `[Verified]` after Gate 3 (`ATT-9984` PASS), `45/45` targeted Gradle contract tests (`ManifestAndBuildConfigContractTest` `9/9`, `ReleaseCiAndLintConfigContractTest` `36/36`), `:app:detekt` clean, live `-PbetaVersionName` validation PASS, `21/21` `test_baseline_manager.py` & `TST-PRO-143.1` `test_jira_accounts.py` PASS, `verify_skills.py` `12/12`, `check_secrets_hygiene.py` PASS, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9982/`. |
| `1.0.111` | 2026-12-01 | Lane 1 Author (`ATT-9939`, `--as agent1`) | `ATT-9939` | Added `[Planned]` `REQ-STB-037` (`REQ-STB-037.1`–`.5`) for Stop & Trim anchor preservation across `close()`/`onDestroy()`, per-session `TrackerSessionContext` + dual session/lifecycle generations, `DiagnosticStage.REHYDRATE` + fail-closed degraded-rehydrate protection, init-failure compensation + `notifyTrackingStarted()` isolation + `WHERE FINISHED = 0` resume filter, and atomic `consumeTrimFeedback()`. |
| `1.0.112` | 2026-12-01 | Lane 1 Author (`ATT-9939`, `--as agent1`) | `ATT-9939` | Gate 3 (`ATT-9976`) Rev 2 hardening on `REQ-STB-037.2`/`.3`/`.4`: preserved 4-arg `endWorkout` hook via `mFinalizationSessionContext` `ThreadLocal`, retained volatile `mLastRrFlushTimeMs` alias, captured `TrackerSessionContext` across `applyResumedState()`/`START_NORMAL` with off-Main DB sync & session-gated `mWorkoutID` reset, and blocked `LINE_DISTANCE_m MAX` overwrite in both `sensorStats` loop and apex block. |
| `1.0.113` | 2026-12-01 | Lane 1 Author (`ATT-9939`, `--as agent1`) | `ATT-9939` | Promoted `REQ-STB-037` (`REQ-STB-037.1`–`.5`) to `[Verified]` after Gate 3 (`ATT-9976` PASS), `160/160 PASS` across 16 targeted JVM/Robolectric/contract suites, `:app:pmdMain` `0` new violations, `:app:detekt` `0` unbaselined issues, `TrackerService.java` `3,070 / 3,220` LoC, `TrackerSessionContext.kt` `71 / 95` LoC, `WorkoutRepository.kt` `5,105 / 5,117` LoC, live `emulator-5554` Start/FGS smoke (`isForeground=true foregroundId=1`, `0` crashes, `ATT-9939_emulator_smoke.png` inspected), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9939/`. |
| `1.0.114` | 2026-12-04 | Lane 2 Author (`ATT-10061`, `--as agent1`) | `ATT-10061` | Added `[Verified]` `REQ-PRO-145` for the 7th `ensure-weekly-reviews` pillar (weekly strictly read-only Reddit community & product-idea scan under Epic `ATT-2273`, `tier-c`, `rank_top=True`, `docs/engineering/community/weekly_reddit_YYYY-KWnn.md`). |
| `1.0.115` | 2026-12-05 | Lane 1 Author (`ATT-10095`, `--as agent1`) | `ATT-10095` | Updated `[Verified]` `REQ-PRO-095` & `REQ-PRO-096` to align weekly dual-vendor quota-fallback policy with `ATT-9546` while preserving `ATT-8426` Claude non-simulation (`swarm(action="models", all=true)` `0%` $\to$ `Claude Model: SKIPPED (claude_quota_exhausted)` + `Status: AUDITED_GEMINI_ONLY`, and 3-tier `UNREVIEWED` $\to$ oldest `AUDITED_GEMINI_ONLY` $\to$ oldest `AUDITED` priority in `get_next_review_subsystem()`). |
| `1.0.116` | 2026-12-05 | Lane 3 Author (`ATT-10089`, `--as agent1`) | `ATT-10089` | Updated `[Verified]` `REQ-PRO-095`, `REQ-PRO-096`, `REQ-PRO-135.4`, `REQ-PRO-136`, `REQ-PRO-144.1`, and `REQ-PRO-145` overdue thresholds from `6` days to `>= 3 days` (`days_threshold=3`) for Dual-Vendor Code Reviews and `>= 5 days` (`days_threshold=5`) for the other 6 weekly pillars. |
| `1.0.117` | 2026-12-05 | Lane 1 Author (`ATT-10109`, `--as agent1`) | `ATT-10109` | Refined `[Verified]` `REQ-PRO-145` for Section A `Reddit Discussion / Topic` + `App Solution / Highlight` + `Draft Reply`, Section B `Source(s)` (`Subreddit + Title + Date + Direct URL`) in report & Jira summary comment, and mandatory `app/src/main/` Codebase-First Gap Check (`What Already Exists` vs. `What's Missing`). |
| `1.0.118` | 2026-12-06 | Lane 2 Author (`ATT-10130`, `--as agent1`) | `ATT-10130` | Promoted `REQ-PRO-135` (`REQ-PRO-135.1`–`.7`, `C49-11`) to `[Verified]` with `>= 28`-state multi-screen/dark-mode sweep plan & pre-test hygiene (`agent_emulator.py`, `run_multi_os_emulator_sweep.py`, `jira_util.py`), API 26–30 AVD/Robolectric boundary matrix (`Api26To30PermissionBoundaryMatrixTest`), and SHA-256 hashed `connectedDebugAndroidTest` JUnit evidence ingestion (`auto_gate.py`, `verify_requirement_governance.py`). |
| `1.0.119` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales for exact bidirectional `SYS <-> SWE` traceability (Finding `C-07`). |
| `1.0.120` | 2026-12-07 | Lane 3 Author (`ATT-10162`, `--as agent1`) | `ATT-10162` | Switched `[Verified]` `REQ-PRO-144` (`.1`–`.4`) from GitHub Actions (`android-weekly-beta.yml` retired) to Option A local signed AAB staging (`stage-beta-bundle` $\rightarrow$ `~/.cache/att_beta_bundles/`), zero premature `human-execution` label prior to `453` handoff, and future Option B extensibility. |
