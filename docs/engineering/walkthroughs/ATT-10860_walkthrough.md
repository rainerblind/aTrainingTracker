# Stage 5 Verification Walkthrough: ATT-10860 — Export Morning Check Values (HRV, Resting HR & Sleep) to Health Connect

**Ticket**: [ATT-10860](https://rainerblind.atlassian.net/browse/ATT-10860) | **Parent Epic**: [ATT-162](https://rainerblind.atlassian.net/browse/ATT-162) | **Risk Tier**: `tier-a` (`5 SP`, `Feature`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-22_03_Nacht` | **Branch**: `feature/ATT-10860` | **Author**: Lane 1 Author (`--as agent1`) | **Date**: 2026-12-22  
**Machine Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10860/`](../test_evidence/tickets/ATT-10860/manifest.json)

---

## 1. Implemented Changes & Architectural Summary
- **Manifest, Permissions & Privacy Disclosure (`REQ-SET-100.5`, `REQ-PRI-008.1`)**: Declared `WRITE_HEART_RATE_VARIABILITY`, `WRITE_RESTING_HEART_RATE`, and `WRITE_SLEEP` in `AndroidManifest.xml` (`12 -> 15` Health Connect permissions); documented all 15 permissions in `privacy.md` and updated `health_connect_rationale_write_body` across all 9 `values*/strings_health_connect.xml` locales (`0` decorative emojis).
- **Reusable Mapper & Async Exporter (`REQ-SET-153.2`–`.5`)**:
  - `HealthConnectMorningCheckMapper.kt` (`289` LoC): Pure-JVM `HealthConnectWellnessSnapshot` + mapper (directly reusable by `ATT-9616` Polar Loop) validating RMSSD (`1.0..200.0 ms`), Resting HR (`1..300 bpm`), and Sleep (`startTime < endTime` with DST-accurate `ZonedDateTime` overnight rollover, duration-only fallback, defensive `ZoneId`/`LocalDate` parsing, and optional non-HC user notes).
  - `HealthConnectMorningCheckExporter.kt`: Default-OFF opt-in toggle and `@Synchronized` strictly monotonic `clientRecordVersion` persisted in default `SharedPreferences` (`TrainingApplication.java` `+0` LoC), synchronous short-circuit, atomic version allocation + FIFO `Channel` queue drained sequentially on `Dispatchers.IO.limitedParallelism(1)` (Stage 6 Bounce 1/5 fix preventing out-of-order `clientRecordVersion` races across back-to-back async edits), deterministic `att_morning_check_entry_<id>_{hrv|rhr|sleep}` IDs, partial-permission filtering, and fault-isolated `insertRecords`/`updateRecords` upserts.
- **Repository & Bidirectional Echo-Loop Suppression (`REQ-SET-153.4`, `REQ-SET-153.6`)**:
  - `HrvReadinessRepository.kt` (`191` LoC): Passes `entry.copy(id = rowId)` on insert (ensuring insert & subsequent edit share identical `clientRecordId`) and preserves exact 1-arg `insertEntry`/`updateEntry` signatures alongside 2-arg `(entry, skipHealthConnectSleepExport)` overloads.
  - `HealthConnectHrvImporter.kt` (`292` LoC): Filters out own-package `dataOrigin.packageName == context.packageName` on HRV & RHR reads.
  - `MorningHrvSleepCoordinator.kt` (`248` LoC), `MorningHrvUiState.kt` (`217` LoC), `MorningHrvWellnessPersistenceHelper.kt` (`299` LoC), `HealthConnectManager.kt` (`402` LoC): Track `sourcePackageName` on `HealthConnectSleepSession` and suppress sleep re-export for unedited external Health Connect sleep prefills until manual edit.
- **Health Connect Settings UI (`REQ-SET-153.1`)**: Added `HealthConnectMorningCheckExportSection` in `HealthConnectSettingsDialog.kt` (`606` LoC) with `MORNING_CHECK_WRITE_PERMISSIONS` launcher, partial-grant retention (`>= 1` keeps ON; `0` reverts OFF), concise 9-locale `health_connect_grant_permissions_cta` button, and Save/Cancel consistency. Grounded in `docs/architecture.md` (`v1.0.129`), `docs/architecture/interfaces.md` (`v1.0.6`), and `docs/system/system_context.md` (`v1.3.11`).

## 2. Tier 1 Targeted Verification Evidence (`135/135 PASS`, `:app:detekt` `0` Issues)
Executed incrementally under `parallel_sprint_lock.py` (`./gradlew :app:testDebugUnitTest --rerun --tests ... :app:detekt`):

| Test Suite | Passed / Total | Coverage Scope (`@Tst`) |
| :--- | :---: | :--- |
| `HealthConnectMorningCheckMapperTest` (JVM) | `4 / 4` | `TST-SET-153.2`, `TST-SET-153.3` (HRV/RHR bounds, overnight/DST/duration sleep, malformed TZ/date, reusable snapshot) |
| `HealthConnectMorningCheckExporterTest` (Robolectric) | `5 / 5` | `TST-SET-153.4`, `.5`, `.6` (disabled=0 IPC, partial grant, unavailable/error resilience, monotonic upsert, FIFO async ordering under delayed insert, HC provenance skip) |
| `HealthConnectSettingsDialogTest` (`createComposeRule()`) | `9 / 9` | `TST-SET-153.1`, `TST-SET-100.6` (switch, permission launcher, partial/all-denied, Save vs Cancel, 9-locale `360.dp`/`1.3x`) |
| `HealthConnectHrvImporterTest` + `MorningHrvSleepViewModelTest` | `18 / 18` | `TST-SET-153.6` (own-package import ignore, external HC sleep prefill suppression vs manual edit override) |
| `HrvReadinessRepositoryTest` + `AthleteProfileViewModelHrvTest` | `24 / 24` | `TST-SET-153.4` (`entry.copy(id = rowId)` callback, 1-arg MockK arity preservation) |
| `HealthConnectAvailabilityTest`, `Sync`, `RecordMapper`, `Worker`, `RationaleSheet` | `33 / 33` | `TST-SET-100.2` (15 manifest perms + `MORNING_CHECK_WRITE_PERMISSIONS`) & regression parity |
| `PrivacyPolicyAndUrl`, `SystemContext`, `ArchitectureConformance`, `InterfaceSignatureDrift` | `30 / 30` | `TST-PRI-007.1` (15 perms in `privacy.md`), `IF-SWE-08` reflection parity, LoC monolith ratchet (`TrainingApplication` `+0`) |
| `TranslationParityTest` | `12 / 12` | 9/9 locales (`values*/strings_health_connect.xml`), `0` missing keys, `0` emojis |

## 3. Visual Self-Inspection (`Rule 8.5` / `docs/design_guidelines.md §5.21`)
Captured and visually verified via `read_file` at `360.dp` width (`720px`, `127 KB` each, distinct MD5s):
- **EN Dark**: [`ATT-10860_health_connect_settings_en.png`](img/ATT-10860_health_connect_settings_en.png) — Clean M3 Dark layout, `"Export Morning Check to Health Connect"` switch ON, crisp error prompt, single-line `"Grant permissions"` & `"Privacy & Data Usage"` buttons, balanced `"Cancel"`/`"Save"` bar.
- **DE Light (Stress Locale)**: [`ATT-10860_health_connect_settings_de.png`](img/ATT-10860_health_connect_settings_de.png) — `"Morgen-Check an Health Connect senden"` wraps cleanly on word boundary, `"Berechtigungen erteilen"` & `"Datenschutz & Nutzung"` render single-line with zero clipping, mid-word breaks, or ellipsizing; `StressLocaleComposeTestHelper` verified all 9 locales at `360.dp`/`1.3x`.
