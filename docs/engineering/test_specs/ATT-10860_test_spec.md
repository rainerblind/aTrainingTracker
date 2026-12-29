# Stage 2 Requirements & Test Spec: ATT-10860 — Export Morning Check Values (HRV, Resting HR & Sleep) to Health Connect

**Ticket**: [ATT-10860](https://rainerblind.atlassian.net/browse/ATT-10860) | **Parent Epic**: [ATT-162](https://rainerblind.atlassian.net/browse/ATT-162) | **Risk Tier**: `tier-a` (`5 SP`, `Feature`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-22_02_Spät` | **Branch**: `feature/ATT-10860` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-22

---

## 1. Formal Requirements (`REQ-SET-153` & Amendments — `[Planned]`)
Updated `docs/requirements/req_settings_profiles.md` (`v1.0.150`, `REQ-PRO-161` Q1–Q5 compliant; `SET`/`PRI` prefixes outside `SYSTEM_REFINED_PREFIXES`; external Health Connect interface `SYS-IF-05`/`system_context.md` updated in Stage 4/5):
- **Attributes (`REQ-SET-153`)**: `Priority: High` | `Type: Functional` | `Verification Method: Unit, Integration, On-Device Manual` | `Target Release: V5.0.0` | `Localization Parity: 9/9 locales (strings_health_connect.xml, 0 emojis)`.
- **`REQ-SET-153.1` (Opt-In Toggle & Runtime Write Permissions)**: Default-OFF Morning Check export toggle in Health Connect settings (9 locales, `0` emojis), requests `WRITE_HEART_RATE_VARIABILITY`, `WRITE_RESTING_HEART_RATE`, and `WRITE_SLEEP` on enable, stays ON on full or partial (`>= 1`) grant (reverts OFF on total denial), and emits zero writes when OFF.
- **`REQ-SET-153.2` (HRV & Resting HR Mapping)**: Maps finite `rmssdMs` in `1.0..200.0 ms` to `HeartRateVariabilityRmssdRecord` and `restingHrBpm` in `1..300 bpm` to `RestingHeartRateRecord` at `timestampMs` with `timezoneId` offset, omitting null/non-finite/out-of-range values cleanly.
- **`REQ-SET-153.3` (Sleep Session Mapping)**: Maps `SleepSessionRecord` (`startTime < endTime`) using exact local bedtime + wake time in `timezoneId` (rolling bedtime to `wakeDate.minusDays(1)` when `bed > wake`, DST-accurate offsets) or duration-only (`end = timestampMs`, `start = end - durationMin`) when only `sleepDurationMin > 0` is present, with optional non-blank user notes.
- **`REQ-SET-153.4` (Async Publish & Partial-Permission Resilience)**: Automatically publishes strictly permitted record types asynchronously off the main thread on `HrvReadinessRepository` insert/update so local saves always succeed immediately and unavailable/denied/error states never block or crash.
- **`REQ-SET-153.5` (Deterministic Idempotent Upserts)**: Assigns deterministic per-entry & per-record-type `clientRecordId` with strictly monotonically increasing `clientRecordVersion` so edits update Health Connect records in place without duplicates.
- **`REQ-SET-153.6` (Bidirectional Echo-Loop Prevention)**: Skips write-back for Health Connect-originated entries (`OVERNIGHT_WEARABLE` or `"HealthConnect"` notes), skips sleep-only write-back for unedited external Health Connect sleep prefills (still exporting locally measured HRV/RHR), and ignores own-package `dataOrigin` records in `HealthConnectHrvImporter`.
- **Amended `REQ-SET-100.5` & `REQ-PRI-008.1` (`[Planned]`)**: Extend declared Health Connect permissions in `AndroidManifest.xml` and `privacy.md` from `12` (`9 WRITE_*` + `3 READ_*`) to `15` (`12 WRITE_*` + `3 READ_*`).

## 2. Acceptance Criteria (`Given-When-Then`) & System Invariants
- **AC-1 (Opt-In Toggle & Permissions)**: *Given* Health Connect is available, *When* the user enables the Morning Check export switch, *Then* write permissions for HRV, Resting HR, and Sleep are requested; when OFF, zero Morning Check records are written.
- **AC-2 (Publish on Save)**: *Given* export is ON and write permissions are granted, *When* a Morning Check entry with RMSSD HRV, Resting HR, and Sleep (bedtime+wake or duration-only) is saved, *Then* corresponding `HeartRateVariabilityRmssdRecord`, `RestingHeartRateRecord`, and `SleepSessionRecord` are published with accurate timestamps/offsets.
- **AC-3 (Idempotent Update on Edit)**: *Given* an entry was published, *When* edited and saved, *Then* the same deterministic `clientRecordId` + strictly greater `clientRecordVersion` updates Health Connect in place with zero duplicates.
- **AC-4 (No Echo Loop)**: *Given* both HRV import and Morning Check export are ON, *When* `HealthConnectHrvImporter` imports records or `MorningHrvSleepCoordinator` prefills unedited external sleep, *Then* zero Health Connect-originated records are written back and own-package exports are ignored on import.
- **AC-5 (Partial Permission & Error Resilience)**: *Given* HRV+RHR granted and Sleep denied (or HC unavailable/throwing), *When* saved, *Then* local SQLite save succeeds immediately, only permitted records are written, and zero crashes occur.
- **Invariants**: `HrvReadiness.db` schema stays `DB_VERSION = 4`; `TrainingApplication.java` `+0` LoC; `HrvReadinessRepository` 1-arg `insertEntry`/`updateEntry` signatures preserved; no automatic historical backfill; `0` emojis in 9-locale strings.

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
- **Original Requirement ID & Target**: Amends `REQ-SET-100.5` & `REQ-PRI-008.1` (`AndroidManifest.xml`, `privacy.md`) and adds net-new `REQ-SET-153`.
- **Historical Origin & Commit Trace**: `ATT-3052` (`8a09a58f`), `ATT-4981`/`ATT-7034` (HRV/RHR/Sleep read), `ATT-10167` (`7611fc60`, 12-permission manifest/privacy guard), `ATT-10324` (in-app rationale button).
- **Root Reason for Existing Formulation**: Prior scope exported workouts only; 12-permission set kept manifest and Play `privacy.md` disclosures 1:1.
- **Preservation of Core Invariants**: All 9 workout write + 3 recovery read permissions, 8 `<activity-alias>` entries, verbatim Limited Use statement, 9-locale `url_privacy` master URL, and `OVERNIGHT_WEARABLE` cohort isolation stay intact.

## 4. 9-Language Localization Audit (`values*/strings_health_connect.xml`)
Add 3 net-new keys (`health_connect_morning_check_export_title`, `health_connect_morning_check_export_summary`, `health_connect_morning_check_permissions_needed`) and update `health_connect_rationale_write_body` to disclose optional Morning Check (HRV, resting heart rate, sleep) writes across all 9 locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`), zero decorative emojis, zero unindexed specifiers, literal `\n` only.

## 5. Test Specification (`TST-SET-153`, `TST-SET-100.2`, `TST-PRI-007.1`) & Traceability Matrix
Updated `docs/tests/tst_settings_profiles.md` (`v1.0.153`):

| Requirement ID | Test Spec ID | Target Test Class / Verification Measure | `@Tst` Method Target |
| :--- | :--- | :--- | :--- |
| `REQ-SET-100.5` | `TST-SET-100.2` | `HealthConnectAvailabilityTest` | `testManifestPermissionsAndAliasDeclaration` (15 HC perms + `MORNING_CHECK_WRITE_PERMISSIONS`) |
| `REQ-PRI-008.1` | `TST-PRI-007.1` | `PrivacyPolicyAndUrlContractTest` | `privacyMd_disclosesAllManifestHealthConnectPermissionsAndLimitedUse_tstPri007_1` (15 perms) |
| `REQ-SET-153.1` | `TST-SET-153.1` | `HealthConnectSettingsDialogTest` (`createComposeRule()`) + `TranslationParityTest` | `@Tst("TST-SET-153.1")` (default OFF, permission request, partial/all-denied handling, 9-locale `360.dp`/`1.3x`) |
| `REQ-SET-153.2` | `TST-SET-153.2` | `HealthConnectMorningCheckMapperTest` (pure JVM) | `@Tst("TST-SET-153.2")` (valid/boundary/invalid `rmssdMs` & `restingHrBpm`, timezone offset) |
| `REQ-SET-153.3` | `TST-SET-153.3` | `HealthConnectMorningCheckMapperTest` (pure JVM) | `@Tst("TST-SET-153.3")` (overnight rollover, same-day, DST, duration-only, equal-time guard, notes) |
| `REQ-SET-153.4` | `TST-SET-153.4` | `HealthConnectMorningCheckExporterTest` + `HrvReadinessRepositoryTest` | `@Tst("TST-SET-153.4")` (repo async trigger, disabled=0 calls, partial grant filter, unavailable/error resilience) |
| `REQ-SET-153.5` | `TST-SET-153.5` | `HealthConnectMorningCheckExporterTest` | `@Tst("TST-SET-153.5")` (deterministic `clientRecordId` + strictly monotonic `clientRecordVersion` on edit) |
| `REQ-SET-153.6` | `TST-SET-153.6` | `HealthConnectMorningCheckExporterTest`, `HealthConnectHrvImporterTest`, `MorningHrvSleepViewModelTest`, `emulator-5554` | `@Tst("TST-SET-153.6")` (HC import skip, external sleep prefill skip vs manual override, own-package import ignore, EN+DE UI PNGs) |
