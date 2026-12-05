# Verification Walkthrough: ATT-10053 — Sport-Specific Offline OSM Render Theme Hierarchy, Persistence, Auto-Detection & Map Integration

**Jira**: `ATT-10053` (Epic `ATT-8171`, `tier-a`, `5 SP`) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-10053`
**Requirements**: `REQ-MAP-082` (`REQ-MAP-082.1`..`REQ-MAP-082.6`) `[Verified]` | **Tests**: `TST-MAP-082` (`TST-MAP-082.1`..`TST-MAP-082.6`) `[Verified]`

## 1. Summary of Implemented Changes
1. **`SportType.db` v4 -> v5 & Repository Encapsulation (`REQ-MAP-082.1`)**:
   - Bumped `SportTypeDbHelper.DB_VERSION` `4 -> 5`, added nullable `SportType.OSM_RENDER_THEME` (`osmRenderTheme text`) symmetrically in `onCreate()` and idempotent `onUpgrade(oldVersion < 5 && newVersion >= 5)` while keeping `buildDefaultSportContentValues()` strictly v4-safe for `onUpgrade(1, 4)`/`(1, 5)`.
   - Seeded/backfilled Smart Defaults (`Bike` -> `"MAPSFORGE_BIKER"`, `MTB` -> `"HIKING_TRAIL"`, `Gravel` -> `"CYCLING_GRAVEL"`, `Run`/`Walk`/`Hike`/`Other`/custom sports -> `NULL`) via locale-independent SQL predicate guarded by `osmRenderTheme IS NULL AND COALESCE(is_placeholder, 0) = 0 AND baseSportType = 'BIKE'`.
   - Added `getOsmRenderTheme(id)` (returns `null` for missing ID), `updateOsmRenderTheme(id, theme)` (emits `SportTypesRepository.notifySportTypesChanged()`), preserved legacy 8-arg `updateSportType`, and exposed repository methods in `SportTypesRepository.kt` (`0` `.ui.*` DB imports, `0` UI `*DatabaseManager` callers).
2. **Tier-2 `BSportType` Persistence & 3-Tier `OfflineMapThemeResolver` (`REQ-MAP-082.2`)**:
   - Added `OfflineMapRenderTheme.safeValueOfOrNull(raw)` and `"INHERIT"` sentinel; extended `OfflineMapPreferences` with per-`BSportType` defaults (`BIKE -> CYCLING_GRAVEL`, `RUN -> HIKING_TRAIL`, `UNKNOWN -> null`) and reactive `observeBSportRenderThemes`.
   - Created `OfflineMapThemeResolver.kt` resolving strictly `Session Override -> SportType (Tier 1) -> BSportType (Tier 2, skipping CONFLICT) -> Global (Tier 3)` with cached `Dispatchers.IO` lookup and `rememberResolvedOfflineRenderTheme(...)` returning `null` while cold IO is pending (`Rule 82`).
3. **Live Tracking Auto-Detection (`REQ-MAP-082.3`)**:
   - Exposed `EquipmentAndSportTypeDiscoveryManager.resolveLiveLinkedSportTypeId(...)`, created pure-JVM `LiveSportTypeDetector.kt`, and wired `BANALServiceRepository.activeSportTypeId` into `TrackingMapState`, `TrackingMapStateFlowBuilder` (`Rule 39`), `SensorGridScreen`, and `MapFragmentWithTrackViewModel` (`+0` LoC in `BANALService.java`/`TrackerService.java`).
4. **Tile Cache Key Isolation, Frame-0 Guard & Map Surfaces (`REQ-MAP-082.4`, `REQ-MAP-082.5`)**:
   - Moved `MapsforgeOfflineTileProvider.packTileKey(...)` inside `stateLock.read` isolating bits `56` (`isMuted`), `57..60` (`themeOrdinal`), `61` (`isDark`), `62` (`hillshading`); updated `OfflineMapTileProviderManager` (`syncRenderTheme` / `getOrCreateProvider`) keeping Period muted slot isolated (`REQ-MAP-073.5`).
   - Updated `OfflineBaseMapHelper` (`isThemePending` holds `isThemeReady = false` until cold IO resolves), `ATrainingTrackerMap`, `MapDetailLayout`, `TrackOnMapScreen`, `WorkoutDetailTabbedContent`, `FullScreenWorkoutMapOverlay` (`sportTypeId` + `renderThemeOverride`), `RouteOnMapScreen`, `MapScreenWithTrack` (peek-dismiss `themeReSyncTrigger`), and `SensorGridScreen`.
5. **Session-Only Inline 6-Preset Override Picker & SWE.2 Docs (`REQ-MAP-082.6`)**:
   - Added collapsible inline 6-preset picker (`OfflineMapSessionStylePicker`, zero nested `Popup`s, `ATT-10043` hairline dividers & selected highlight, `rememberSaveable(key)` rotation persistence, zero persistence mutation) to `OfflineMapLayerSwitcher.kt` with 9-locale `offline_map_session_style_hint`.
   - Registered `OfflineMapThemeResolver` & `LiveSportTypeDetector` in `docs/architecture.md` (`v1.0.94`, `Rule 8.8`).

## 2. Automated Verification Evidence
- **Static Analysis & Compiler**: `:app:detekt` **0 findings**; `:app:compileDebugKotlin` & `:app:compileDebugJavaWithJavac` **0 new compiler warnings**; all LoC caps honored (all non-monolith files `<= 1,442` LoC; `SensorGridScreen.kt` `1,873 <= 1,953` LoC).
- **Targeted Unit, Compose UI & Contract Suites (`106/106 PASS`, `0` failed, `0` skipped)**:
  - `SportTypeRealSqliteMigrationTest` (`10/10`), `SportTypeDatabaseUpgradeTest` (`11/11`), `SqliteSchemaParityContractTest` (`6/6`), `DatabaseSchemaRegistryParityContractTest` (`2/2`)
  - `OfflineMapSportThemeResolutionTest` (`5/5`), `LiveSportTypeDetectorTest` (`5/5`), `MapsforgeOfflineTileProviderTest` (`18/18`), `OfflineMapPeriodMutedThemeTest` (`5/5`), `OfflineHillshadingTest` (`3/3`)
  - `OfflineMapSessionStyleSwitcherUiTest` (`3/3`, incl. `de`/`pl` `360.dp @ 1.3x`), `OfflineMapLayerSwitcherUiTest` (`7/7`), `TranslationParityTest` (`12/12`), `TryWithResourcesCursorAuditTest` (`5/5`), `ArchitectureConformanceContractTest` (`14/14`)
  - Additional adjacent suites verified `100% PASS` on identical production code: `BackupMigrationCycleTest`, `ThemeColorCentralizationAuditTest`, `OfflineMapPreferencesAndStorageTest`, `SecondaryInteractiveMapsOfflineOsmTest`, `TrackOnMapLayersUiTest`, `FullScreenWorkoutMapUiTest`, `WorkoutPauseMapUiTest`, `OfflineMapThemeManagerTest`.

## 3. Live Emulator Verification (`emulator-5554`, `CRASH_COUNT=0`)
- **Live German `SportType.db` v4 -> v5 Upgrade**: Verified `PRAGMA user_version = 5`; `3|Radeln|BIKE -> MAPSFORGE_BIKER`, `5|MTB|BIKE -> HIKING_TRAIL`, `14|Gravel|BIKE -> CYCLING_GRAVEL`; all Run/Walk/Hike/Other & custom user sports (`trail runing`, `time trial`, `Einkaufen`, `auto fahrn`, `Schwimmen`) remained `NULL`.
- **Visual Audit (`Rule 8.5` — all 3 PNGs inspected via `read_file`)**:
  - ![EN Light Collapsed](img/ATT-10053_en_light_layers_collapsed.png) — Offline OSM Monaco tiles auto-resolved to `Hiking & Trail Running`; crisp `"This session only"` card, zero clipping.
  - ![EN Light Expanded](img/ATT-10053_en_light_layers_expanded.png) — Inline 6-preset list expands cleanly with 5 hairline dividers, tonal selected row + checkmark, zero nested popups, zero mid-word wrapping.
  - ![DE Dark Collapsed](img/ATT-10053_de_dark_layers_collapsed.png) — German stress locale (`"Wandern & Trail"` / `"Nur für diese Sitzung"`) on AMOLED Dark map, high contrast, zero overflow.
- **Crash Audit**: `adb logcat -b crash -d` confirmed `0` crashes (`ZERO_CRASHES_VERIFIED`).
