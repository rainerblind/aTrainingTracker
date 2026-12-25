# Living Test Specification: Settings, Profiles & Localization

**Document ID**: `DOC-TST-SET`  
**Version**: 1.0.164  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Domain**: `settings_profiles`  
**Prefixes**: `LOC`, `MON`, `PRI`, `SET`  
**Scope**: Athlete settings, bike/sensor profiles, privacy zones, data stores, monetization, and 9-locale parity.  
**Total Tests**: 145

---

### TST-SET-031: **Unified Spatial Markers** [Verified]
- **Requirement(s)**: `REQ-SET-041`
- **Component**: **Unified Spatial Markers**
- **Test Description**: 1. Open Workout Details, Period Map, and Route Heatmap. 2. Inspect Start/End markers.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `UnifiedSpatialMarkersTest.kt` (`UnifiedSpatialMarkersTest.createSensorMarker_rendersUnifiedStartEndAndApexMarkers_TST_SET_031`)

### TST-SET-001: **Workout Learning Engine** [Verified]
- **Requirement(s)**: `REQ-SET-006`, `REQ-SET-007`, `REQ-SET-008`
- **Component**: **Workout Learning Engine**
- **Test Description**: 1. Track a route. 2. Name it \"Park Loop\" and set sport to \"Running\". 3. Track the same route again.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.learnFromWorkout_learnsFingerprintRefinesCentroidAndPreservesCustomName_TST_SET_001`)

### TST-SET-002: **Favorite Tracks Heatmap** [Verified]
- **Requirement(s)**: `REQ-SET-009`
- **Component**: **Favorite Tracks Heatmap**
- **Test Description**: 1. Navigate to \"Workout Clusters\" drawer. 2. Select a recurring path.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersViewModelTest.kt` (`WorkoutClustersViewModelTest.selectCluster_whenClusterSelected_updatesClusterWorkoutsState`)

### TST-SET-003: **Cluster Tuning** [Verified]
- **Requirement(s)**: `REQ-SET-010`, `REQ-SET-011`
- **Component**: **Cluster Tuning** (`ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `WorkoutClusterRepository.kt`)
- **Test Description**: 1. Open Route Clustering tuning controls (`ClusterTuningContent` / Advanced Settings `ClusterTuningSection` per `REQ-SET-075`). 2. Adjust the master sensitivity slider. 3. Optionally toggle detailed controls and adjust individual tolerances / score threshold. 4. Tap \"Recalculate All Clusters\" and confirm recalculation.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `ClusterTuningUiBehaviorTest.kt` (`ClusterTuningUiBehaviorTest.clusterTuningSection_masterSliderDetailsToggleAndRecalculateConfirm_TST_SET_003`)

### TST-SET-004: **Workout Cluster Item Map** [Verified]
- **Requirement(s)**: `REQ-SET-012`
- **Component**: **Workout Cluster Item Map**
- **Test Description**: 1. Navigate to \"Workout Clusters\". 2. Inspect list items.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `ClusterItemThumbnailComposeTest.kt` (`ClusterItemThumbnailComposeTest.clusterItem_renders175x120ThumbnailWith12dpGapAndHandlesClicksOn411dp`)

### TST-SET-005: **Name-Aware Clustering** [Verified]
- **Requirement(s)**: `REQ-SET-013`
- **Component**: **Name-Aware Clustering**
- **Test Description**: 1. Identify two workouts with same name but high spatial drift. 2. Trigger recalculation.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.calculateSimilarity_appliesHalfScoreBonusForMatchingNormalizedName_TST_SET_005`)

### TST-SET-006: **Auto-Dismiss Tuning** [Implemented]
- **Requirement(s)**: `REQ-SET-014`
- **Component**: **Auto-Dismiss Tuning**
- **Test Description**: 1. Open Tuning screen. 2. Tap \"Recalculate All Clusters\". 3. Wait for completion. *(Superseded by `REQ-SET-075` / `TST-SET-077` under `ATT-3452`: header tuning removed from Favorite Routes and centralized in Advanced Settings without auto-dismissal; retained `[Implemented]`.)*

### TST-SET-007: **Unique Cluster Naming** [Verified]
- **Requirement(s)**: `REQ-SET-015`
- **Component**: **Unique Cluster Naming**
- **Test Description**: 1. Create a cluster named \"Home\". 2. Create a spatially distinct route and also name it \"Home\".
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.learnFromWorkout_appendsVariantCounterForDistinctRoutesWithSameName_TST_SET_007`)

### TST-SET-008: **Edit Cluster Identity** [Verified]
- **Requirement(s)**: `REQ-SET-016`
- **Component**: **Edit Cluster Identity**
- **Test Description**: 1. Select a workout cluster. 2. Tap Edit Icon in TopAppBar. 3. Enter new name and select a different sport. 4. Save.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterDialogsUiTest.kt` (`WorkoutClusterDialogsUiTest.editWorkoutClusterIdentityDialog_renamesChangesSportAndTogglesCounter_TST_SET_008`)

### TST-SET-009: **Manual Workout Reassignment** [Verified]
- **Requirement(s)**: `REQ-SET-017`
- **Component**: **Manual Workout Reassignment**
- **Test Description**: 1. Open a Workout Heatmap. 2. Tap a specific workout polyline. 3. Select a different cluster from the candidate list. 4. Save.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterDialogsUiTest.kt` (`WorkoutClusterDialogsUiTest.workoutClusterSelectionDialog_displaysSyncedHitCountAndSelectsCandidate_TST_SET_009_TST_SET_044`)

### TST-SET-010: **Edit Workout Suggestions** [Verified]
- **Requirement(s)**: `REQ-SET-018`
- **Component**: **Edit Workout Suggestions**
- **Test Description**: 1. Edit a workout. 2. Tap the \"My Locations\" icon in the Name field. 3. Select a suggested cluster.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterDialogsUiTest.kt` (`WorkoutClusterDialogsUiTest.editWorkoutClusterDialog_displaysCandidatesAndInvokesOnSelectCluster_TST_SET_010`)

### TST-SET-011: **Manual Cluster Creation** [Implemented]
- **Requirement(s)**: `REQ-SET-019`
- **Component**: **Manual Cluster Creation**
- **Test Description**: 1. Navigate to \"Workout Clusters\". 2. Tap \"+\" FAB. 3. Fill in name and distance. 4. Tap map to set 3 points. 5. Save.
- **Verification Status Note**: *(Bucket C — retained `[Implemented]` pending instrumented `GoogleMap(onMapClick)` 3-point map tap verification in `ManualClusterScreen`.)*

### TST-SET-012: **Workout Peek & Move** [Verified]
- **Requirement(s)**: `REQ-SET-020`
- **Component**: **Workout Peek & Move**
- **Test Description**: 1. Open a Workout Heatmap. 2. Tap a specific workout track. 3. Observe the Bottom Sheet peek. 4. Tap the \"Move\" FAB in the peek.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterDialogsUiTest.kt` (`WorkoutClusterDialogsUiTest.workoutHeader_onChangeClusterButton_triggersClusterMoveDialog_TST_SET_012`)

### TST-SET-013: **Manual Fingerprint Edit** [Implemented]
- **Requirement(s)**: `REQ-SET-021`
- **Component**: **Manual Fingerprint Edit**
- **Test Description**: 1. Open a Workout Heatmap. 2. Tap a signature marker (Start/End/Apex). 3. Select \"Edit Position\". 4. Tap map to set new position. 5. Save.
- **Verification Status Note**: *(Bucket C — retained `[Implemented]` pending instrumented `GoogleMap` `Marker` drag verification in `WorkoutClusterHeatmapScreen`.)*

### TST-SET-014: **Workout Markers in Cluster** [Verified]
- **Requirement(s)**: `REQ-SET-022`
- **Component**: **Workout Markers in Cluster**
- **Test Description**: 1. Open a Workout Heatmap. 2. Observe the distribution of markers for all members. 3. Tap a specific workout track OR any marker. 4. Inspect markers in the peek.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersViewModelTest.kt` (`WorkoutClustersViewModelTest.selectCluster_whenClusterSelected_updatesClusterWorkoutsState`, `WorkoutClustersViewModelTest.selectWorkoutForPeek_afterSelectCluster_resolvesWorkoutAndLoadsTrackAndMarkers`)

### TST-SET-015: **Imperial Units in Clusters** [Verified]
- **Requirement(s)**: `REQ-SET-023`
- **Component**: **Imperial Units in Clusters**
- **Test Description**: 1. Switch to Imperial. 2. Add manual cluster (miles). 3. View tuning details (mile).
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `ClusterImperialAndLocaleUiTest.kt` (`ClusterImperialAndLocaleUiTest.clusterTuningContent_andSubtitleFormatter_renderImperialMiles_TST_SET_015`)

### TST-SET-016: **Cluster Equipment Determination** [Verified]
- **Requirement(s)**: `REQ-SET-024`
- **Component**: **Cluster Equipment Determination**
- **Test Description**: 1. Open a Workout Cluster. 2. Verify the associated equipment list (→).
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClusterDetails_displaysEquipmentArrowNotation_andTriggersHitCountClick_TST_SET_016_TST_SET_041`)

### TST-SET-017: **Workout Cluster Collapsing Header** [Verified]
- **Requirement(s)**: `REQ-SET-025`
- **Component**: **Workout Cluster Collapsing Header**
- **Test Description**: 1. Navigate to \"Workout Clusters\". 2. Scroll the list downwards. 3. Observe the TopAppBar behavior.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `CollapsingAppBarNestedScrollConnectionTest.kt` (`CollapsingAppBarNestedScrollConnectionTest.testUpwardScroll_consumesInPreScroll_andCollapses`, `CollapsingAppBarNestedScrollConnectionTest.testDownwardScroll_consumesInPreScroll_andExpandsImmediately`); `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClustersTabsScreen_rendersTabsFabFiltersAndUnclusteredNavigation_TST_SET_017_018_020_029_040`)

### TST-SET-018: **Workout Cluster Tabbed Layout** [Verified]
- **Requirement(s)**: `REQ-SET-026`
- **Component**: **Workout Cluster Tabbed Layout**
- **Test Description**: 1. Navigate to \"Workout Clusters\". 2. Observe the tabs at the top. 3. Swipe between tabs (All, Bike, Run, Other).
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClustersTabsScreen_rendersTabsFabFiltersAndUnclusteredNavigation_TST_SET_017_018_020_029_040`)

### TST-SET-019: **Workout Cluster Scroll Persistence** [Verified]
- **Requirement(s)**: `REQ-SET-027`
- **Component**: **Workout Cluster Scroll Persistence**
- **Test Description**: 1. Scroll down the \"All\" tab. 2. Select a cluster to open its heatmap. 3. Navigate back.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClustersTabsScreen_preservesHoistedScrollStateAcrossDetailToggle_TST_SET_019`)

### TST-SET-020: **Unified FAB Layout** [Verified]
- **Requirement(s)**: `REQ-SET-028`
- **Component**: **Unified FAB Layout**
- **Test Description**: 1. Navigate to \"Workout Clusters\". 2. Observe FAB position and styling. 3. Compare with \"Sport Types\" and \"Equipment\" FABs.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClustersTabsScreen_rendersTabsFabFiltersAndUnclusteredNavigation_TST_SET_017_018_020_029_040`)

### TST-SET-021: **Identity Arbitration** [Verified]
- **Requirement(s)**: `REQ-SET-029`, `REQ-SET-030`
- **Component**: **Identity Arbitration** (`EquipmentAndSportTypeDiscoveryManager.kt`, `PostWorkoutFinalizer.kt`, `PostTrimMetadataRecomputer.kt`, `WorkoutClusterEngine.kt`)
- **Test Description**: 1. Link a single sport (`{Rennrad}`) to a bike and match a cluster with disjoint `probableSportId = Einkaufen`: verify hardware sovereignty vetoes cluster sport while keeping `equipmentId`. 2. Link `>= 2` sports (`{Radeln, Einkaufen}`) to a bike and match a cluster with `probableSportId = Einkaufen` (in-set) vs disjoint `probableSportId = MTB` across `EquipmentAndSportTypeDiscoveryManager`, `PostWorkoutFinalizer`, `PostTrimMetadataRecomputer`, and `WorkoutClusterEngine`: verify intersection selects `Einkaufen` (preserving `equipmentId`) while disjoint cluster leaves hardware identity untouched. 3. Repeat multi-sport intersection with explicit user pre-selection (`explicitUserSportId = Radeln`): verify `Radeln` wins verbatim (`REQ-TRK-104.3`).
- **Verification Evidence**: Verified (`ATT-10778`, `150/150 PASS` across 12 targeted Tier-1 suites via `--verify-warm`): `EquipmentDiscoveryTest.kt` (`resolveIdentity_multiSportEquipment_intersectsMatchingClusterAndPreservesVetoes_TST_SET_021`), `PostWorkoutFinalizerTest.kt` (`finalizeLiveSession_multiSportHardwareIntersectsClusterAndRespectsVetoes_TST_SET_021`, `recomputeMetadataAfterTailTrim_multiSportHardwareIntersectsClusterAndRespectsVetoes_TST_SET_021`), `WorkoutClusterEngineLearningTest.kt` (`assignClusterToWorkout_multiSportHardwareIntersectsClusterSportAndPreservesDisjointVeto_TST_SET_021`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-10778/`.

### TST-SET-022: **Route-to-Cluster Matching** [Verified]
- **Requirement(s)**: `REQ-SET-031`
- **Component**: **Route-to-Cluster Matching**
- **Test Description**: 1. Import a GPX Route. 2. Navigate to \"Workout Clusters\".
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineRouteSyncTest.kt` (`WorkoutClusterEngineRouteSyncTest.learnFromRoute_andSyncRouteNameChange_createAndRenameLinkedCluster_TST_SET_022`)

### TST-SET-023: **Reference Route in Heatmap** [Verified]
- **Requirement(s)**: `REQ-SET-032`
- **Component**: **Reference Route in Heatmap**
- **Test Description**: 1. Open a Workout Cluster that is linked to an explicit Route. 2. Observe the heatmap visualization.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersViewModelTest.kt` (`WorkoutClustersViewModelTest.selectCluster_withLinkedRoute_populatesLinkedRouteStateFlow_TST_SET_023`)

### TST-SET-024: **Workout Cluster Deletion** [Verified]
- **Requirement(s)**: `REQ-SET-033`
- **Component**: **Workout Cluster Deletion**
- **Test Description**: 1. Open a Workout Cluster detail view. 2. Long-click the header. 3. Select \"Delete\". 4. Confirm deletion.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterDeleteTest.kt` (`WorkoutClusterDeleteTest.deleteCluster_clearsWorkoutAndRouteLinksWhilePreservingWorkouts_TST_SET_024`, `WorkoutClusterDeleteTest.summaryHeader_longClickOpensDeleteMenuAndInvokesCallback_TST_SET_024`)

### TST-SET-025: **Stable Cluster Naming** [Verified]
- **Requirement(s)**: `REQ-SET-034`
- **Component**: **Stable Cluster Naming**
- **Test Description**: 1. Identify a cluster named \"Park Loop\". 2. Track a workout matching this cluster.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.assignClusterToWorkout_preservesBaseClusterNameWithoutCounterSuffix_TST_SET_025`)

### TST-SET-026: **Preview Heatmap** [Verified]
- **Requirement(s)**: `REQ-SET-035`
- **Component**: **Preview Heatmap**
- **Test Description**: 1. Open the Favorite Tracks list. 2. Observe the mini-map in a list item.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.assignClusterToWorkout_capsPreviewPathsAtFiveTracks_TST_SET_026`); `ClusterItemThumbnailComposeTest.kt` (`ClusterItemThumbnailComposeTest.clusterItem_renders175x120ThumbnailWith12dpGapAndHandlesClicksOn411dp`)

### TST-SET-027: **Persistent DB Connection** [Verified]
- **Requirement(s)**: `REQ-SET-036`
- **Component**: **Persistent DB Connection** (`WorkoutClusterDatabaseManager.kt`)
- **Test Description**: 1. Exercise `WorkoutClusterDatabaseManager.getDatabase()` across sequential reads and writes (`insertCluster`, `getAllClusters`, `updateCluster`) and verify `isOpen` remains `true` without premature closure, and auto-reopens cleanly if closed externally. 2. (Optional IDE check: open Android Studio Database Inspector while app runs.)
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterDatabaseConnectionTest.kt` (`WorkoutClusterDatabaseConnectionTest.getDatabase_remainsOpenAcrossSequentialOperationsAndReopensIfClosed_TST_SET_027`)

### TST-SET-028: **Hit Count Synchronization** [Verified]
- **Requirement(s)**: `REQ-SET-037`
- **Component**: **Hit Count Synchronization**
- **Test Description**: 1. Identify a cluster with hit count > 0. 2. Use Database Inspector to manually clear `clusterId` for its workouts. 3. Open Favorite Tracks list.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `EditWorkoutClusterTest.kt` (`EditWorkoutClusterTest.testAssignClusterToWorkout_usesAuthoritativeCountFromWorkoutSummaries`, `EditWorkoutClusterTest.testGetClusterScores_reconcilesStaleHitCountAgainstWorkoutSummaries`)

### TST-SET-029: **Unclustered Tab Verification** [Verified]
- **Requirement(s)**: `REQ-SET-040`
- **Component**: **Unclustered Tab Verification**
- **Test Description**: 1. Navigate to Favorite Tracks. 2. Open 'Offen' tab. 3. Tap a workout.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClustersTabsScreen_rendersTabsFabFiltersAndUnclusteredNavigation_TST_SET_017_018_020_029_040`)

### TST-SET-030: **Locale-Aware Distance Input** [Verified]
- **Requirement(s)**: `REQ-SET-039`
- **Component**: **Locale-Aware Distance Input**
- **Test Description**: 1. Set device locale to German. 2. Open 'Add Workout Cluster' flow. 3. Enter '5,5' in the distance field.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `ClusterImperialAndLocaleUiTest.kt` (`ClusterImperialAndLocaleUiTest.manualClusterScreen_acceptsGermanCommaDecimalDistanceInput_TST_SET_030`)

### TST-SET-032: **Markers & Framing in Previews** [Verified]
- **Requirement(s)**: `REQ-SET-042`
- **Component**: **Markers & Framing in Previews**
- **Jira**: ``ATT-390``
- **Test Description**: 1. Open Workout History, Routes, and My Locations lists. 2. Observe the mini-maps.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `PathPreviewMapBoundsTest.kt` (`PathPreviewMapBoundsTest.pathPreviewMap_rendersSafelyInsideIntrinsicSizeMinWithoutSubcomposeCrash`, `PathPreviewMapBoundsTest.resolvePreviewBounds_prioritizesTargetThenPathThenCompositePoints`)

### TST-SET-033: **Fingerprint Parity** [Verified]
- **Requirement(s)**: `REQ-SET-043`
- **Component**: **Fingerprint Parity**
- **Test Description**: 1. Import a Route. 2. Record a workout on that exact route. 3. Navigate to Favorite Tracks.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.learnFromRoute_andWorkoutOnSamePolyline_produceIdenticalFingerprint_TST_SET_033`)

### TST-SET-034: **Sport-Aware Clustering** [Verified]
- **Requirement(s)**: `REQ-SET-010`, `REQ-SET-043`
- **Component**: **Sport-Aware Clustering**
- **Jira**: ``ATT-399``
- **Test Description**: 1. Navigate to My Locations -> Tuning. 2. Toggle 'Take Sport Type into account' to ON. 3. Recalculate clusters. 4. Verify that Runs and Rides on the same path remain in separate clusters. 5. Toggle to OFF and recalculate. 6. Verify they merge into one cluster.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.suggestCluster_respectsSportAwareClusteringToggle_TST_SET_034`)

### TST-SET-035: **Sport Mismatch with UNKNOWN** [Verified]
- **Requirement(s)**: `REQ-SET-043`
- **Component**: **Sport Mismatch with UNKNOWN**
- **Jira**: ``ATT-427``
- **Test Description**: 1. Ensure Tuning toggle is ON. 2. Record a 'Running' workout on a path that currently has an 'UNKNOWN' cluster.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.calculateSimilarity_appliesTwoPointPenaltyForRunVsUnknownCluster_TST_SET_035`)

### TST-SET-040: **Unclustered Workout Navigation** [Verified]
- **Requirement(s)**: `REQ-SET-056`
- **Component**: **Unclustered Workout Navigation**
- **Jira**: ``ATT-278``
- **Test Description**: 1. Open 'Unclustered' tab in My Locations. 2. Verify layout parity with clusters (mini-map exists). 3. Tap a workout. 4. Verify navigation to map. 5. Tap 'Move to Cluster' icon.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClustersTabsScreen_rendersTabsFabFiltersAndUnclusteredNavigation_TST_SET_017_018_020_029_040`)

### TST-SET-041: **Cluster Member Listing** [Verified]
- **Requirement(s)**: `REQ-SET-057`
- **Component**: **Cluster Member Listing**
- **Jira**: ``ATT-280``
- **Test Description**: 1. Open 'Clusters' tab. 2. Click on the \"X recordings\" text for a cluster. 3. Verify navigation to a list containing only those recordings.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersTabsUiTest.kt` (`WorkoutClustersTabsUiTest.workoutClusterDetails_displaysEquipmentArrowNotation_andTriggersHitCountClick_TST_SET_016_TST_SET_041`)

### TST-SET-042: **Workout Session Naming Isolation** [Verified]
- **Requirement(s)**: `REQ-SET-034`, `REQ-SET-044`
- **Component**: **Workout Session Naming Isolation**
- **Jira**: ``ATT-317``
- **Test Description**: 1. Track a workout matching cluster 'Park Loop'. 2. Open 'Edit Workout' screen. 3. Change name to 'Morning Run'. 4. Save.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutRepositorySaveClusteringTest.kt` (`WorkoutRepositorySaveClusteringTest.testSaveWorkout_whenClustered_updatesCentroidsWithoutReassigningCluster`)

### TST-SET-043: **Cluster Visibility & Re-clustering** [Verified]
- **Requirement(s)**: `REQ-SET-058`, `REQ-SET-059`
- **Component**: **Cluster Visibility & Re-clustering**
- **Jira**: ``ATT-395``
- **Test Description**: 1. Open the Workout History list. 2. Verify each item displays its Cluster Name with the leading route icon at the very left below the workout name. 3. Edit a workout and manually re-assign it to a different cluster. 4. Save and verify the update in the list.

### TST-SET-044: **Selection Dialog Hit Count Accuracy** [Verified]
- **Requirement(s)**: `REQ-SET-038`
- **Component**: **Selection Dialog Hit Count Accuracy**
- **Jira**: ``ATT-429``
- **Test Description**: 1. Identify a cluster with 5 associated workouts. 2. Open a workout for manual re-clustering or trigger a TCX import interaction. 3. Open the "Select Existing Route" dialog.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterDialogsUiTest.kt` (`WorkoutClusterDialogsUiTest.workoutClusterSelectionDialog_displaysSyncedHitCountAndSelectsCandidate_TST_SET_009_TST_SET_044`)

### TST-SET-045: **Selectable Cluster Markers** [Verified]
- **Requirement(s)**: `REQ-SET-060`
- **Component**: **Selectable Cluster Markers**
- **Jira**: ``ATT-463``
- **Test Description**: 1. Open a Workout Cluster heatmap. 2. Tap the Marker Options button. 3. Uncheck "Start Point". 4. Verify that all green pins (signature and member distribution) disappear. 5. Re-check and Verify reappearance. 6. Re-check persistence after app restart.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClustersSelectableMarkersTest.kt` (`WorkoutClustersSelectableMarkersTest.setClusterMarkerTypeEnabled_persistsAcrossInstancesAndIsolatesPeriodPrefs_TST_SET_045`)

### TST-SET-046: **Reactive Editor Suggestions** [Verified]
- **Requirement(s)**: `REQ-SET-018`
- **Component**: **Reactive Editor Suggestions**
- **Jira**: ``ATT-447``
- **Test Description**: 1. Edit a 'Running' workout on a 'Cycling' path. 2. Observe high similarity score (> 5.0) for 'Cycling' cluster in suggestions. 3. Change workout sport to 'Cycling'. 4. Verify score drops below 1.0 (penalty removed).
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `EditWorkoutViewModelTest.kt` (`EditWorkoutViewModelTest.testUpdateSportName_reactivelyRefreshesClusterSuggestionsAndDropsScore_TST_SET_046`)

### TST-SET-047: **Idempotent Route Cluster Creation** [Verified]
- **Requirement(s)**: `REQ-SET-061`
- **Component**: **Idempotent Route Cluster Creation**
- **Jira**: ``ATT-543``
- **Test Description**: 1. Import multiple TCX workout files that follow the same route name (e.g. "Route A"). 2. Verify cluster assignment.
- **Verification Evidence**: Verified (`ATT-8328`, SHA `2a149eca`, Gate 4 `119/119` PASS across 22 suites): `WorkoutClusterEngineLearningTest.kt` (`WorkoutClusterEngineLearningTest.learnFromWorkout_reusesExistingNormalizedNameWithoutCreatingDuplicate_TST_SET_047`)

### TST-SET-048: **Automatic Zero-Workout Cluster Purging** [Verified]
- **Requirement(s)**: `REQ-SET-062`
- **Component**: **Automatic Zero-Workout Cluster Purging**
- **Jira**: ``ATT-544``
- **Test Description**: 1. Trigger a TCX import or cluster refresh. 2. Inspect the cluster list and database for orphan clusters with 0 assigned workouts and no linked Route. 3. Import an explicit Route with 0 workouts.

### TST-SET-049: **Route Cluster Apex Arithmetic Mean & Live Tracking Synchronization** [Verified]
- **Requirement(s)**: `REQ-SET-063`
- **Component**: **Route Cluster Apex Arithmetic Mean & Live Tracking Synchronization**
- **Jira**: ``ATT-1138``
- **Test Description**: 1. Assign or learn workouts into a Workout Cluster. 2. Verify that the cluster's `maxDispLat` and `maxDispLng` are the exact arithmetic mean of the member workouts' maximum displacement coordinates. 3. Delete or move a member workout and verify the moving average reverses accurately. 4. Select/inspect the cluster in `WorkoutClustersViewModel` and verify that the cluster's apex in SQLite is NOT mutated or overwritten. 5. Verify `WorkoutClusterEngine.onWorkoutFinished` propagates `maxDisplacementLatLng` instead of `startLatLng`. 6. Verify `SpeedAndLocationDevice` clears `mStartLocation` upon reset.

### TST-SET-050: **Explicit Cluster Selection (No Cluster, New Cluster) in Edit Workout** [Verified]
- **Requirement(s)**: `REQ-SET-059`
- **Component**: **Explicit Cluster Selection (No Cluster, New Cluster) in Edit Workout**
- **Jira**: ``ATT-666``
- **Test Description**: 1. Open the Workout History list and tap a workout to open `EditWorkoutScreen`. 2. Verify an explicit Cluster Assignment field is rendered directly below the Workout Name input, displaying the route icon (`my_locations`), label ("Route Assignment" / "Selected Route"), and current cluster name (or "Unclustered" / "Leave Unclustered"). 3. Tap the Cluster Assignment field to launch the assignment dialog (harmonized with `RouteClusterNamingDialog`). 4. Select "Leave Unclustered" / "Kein Cluster" and save the workout: verify that the workout is unassigned (`clusterId = -1L`), its previous cluster hit count is decremented, and the workout header displays "Unclustered". 5. Re-open editor, tap the Cluster Assignment field, select "Create New..." / enter a new route name, and save: verify a new cluster is generated from the workout's spatial fingerprint and assigned to the workout. 6. Re-open editor, tap the Cluster Assignment field, select an existing cluster candidate: verify the workout is reassigned, hit counts are updated atomically, and the new cluster name is displayed.

### TST-SET-051: **Speed-Based Multi-Sport Cluster Discovery & Identity Resolution** [Verified]
- **Requirement(s)**: `REQ-SET-064`
- **Component**: **Speed-Based Multi-Sport Cluster Discovery & Identity Resolution**
- **Jira**: ``ATT-773``
- **Test Description**: 1. Create/seed a Workout Cluster with `BSportType.BIKE` for a known route geometry. 2. Simulate/record a workout following the identical route geometry with average speed 3.0 m/s without paired cadence/power sensors and without user pre-selection (speed suggests both `RUN` and `BIKE`). 3. Verify that `suggestCluster` identifies the existing bike cluster with 0.0 sport penalty and links the workout to it, adopting `BSportType.BIKE`. 4. Repeat with explicit user pre-selection of `BSportType.RUN`: verify the bike cluster receives +5.0 penalty and is rejected. 5. Repeat with high-confidence cadence sensor active: verify candidate sports are strictly `{BIKE}`.

### TST-SET-052: **Altitude Extrema-Aware Cluster Matching, Migration & Fingerprint Relocation** [Verified]
2. 3D altitude-aware scoring distinguishes routes with distinct vertical profiles.
3. Flat/sensorless routes degrade gracefully.
4. Interactive map markers display and relocate altitude extrema anchors reliably.]
- **Requirement(s)**: `REQ-SET-065`
- **Component**: **Altitude Extrema-Aware Cluster Matching, Migration & Fingerprint Relocation**
- **Jira**: `ATT-502`, `ATT-9791`
- **Test Description**:
  1. Seed existing database with clusters and verify schema migration from v9 to v10 with automated backfill of member workout altitude centroids.
  2. Evaluate similarity of workout against existing cluster with matching Start, End, Apex, and Distance, but differing Min/Max altitude positions (> 400m apart): verify score >= 1.0 (rejected match).
  3. Evaluate workout with matching Min/Max altitude positions: verify score < 1.0 (matching cluster).
  4. Verify fallback to 4-term matching with zero penalty when altitude is null or preference disabled.
  5. Open Cluster Heatmap: verify Min and Max Altitude markers are rendered and toggleable in options menu.
  6. Enter fingerprint editing: drag Min and Max Altitude markers, save, and verify persisted coordinates.
  7. *Vertical Relief Gate (`25.0 m`), Bounded Hit-Count Tie-Breaker & Distance Drift (`ATT-9791`, `WorkoutClusterEngineTest`)*:
  • `WorkoutClusterEngineTest#verticalReliefGate_skipsAltitudeTermsBelow25mAndUsesFourTermWeights_TST_SET_052`: verify `< 25.0 m` relief (e.g., `10.0 m`, `24.9 m`) gates off altitude extrema and yields exact 4-term `0.25` scoring.
  • `WorkoutClusterEngineTest#verticalReliefGate_zumBaeckerFlatLoopBeatsOneHitDetourDespiteAltitudeNoise_TST_SET_052`: verify 63-hit flat loop (~10 m relief) beats 1-hit detour despite ~110 m altitude centroid drift.
  • `WorkoutClusterEngineTest#verticalReliefGate_hillyRouteAtOrAbove25mPreserves3dAltitudeDiscrimination_TST_SET_052`: verify `>= 25.0 m` relief (`25.0 m` boundary & `320 m`) preserves full 3D discrimination (`score >= 1.0`).
  • `WorkoutClusterEngineTest#verticalReliefGate_guardsNanPartialNullInvertedAndNegativeSentinelAltitudes_TST_SET_052`: verify `NaN`, `Infinity`, partial null, inverted (`max < min`), and `-9999 m` sentinels fall back cleanly to 4-term scoring, while `-10..+30 m` (`40 m` relief) and `null/null` preserve 3D.
  • `WorkoutClusterEngineTest#hitCountTieBreaker_breaksMarginalTiesWithoutForcingUnrelatedMatches_TST_SET_052`: verify bounded (`<= 0.06`, `hitCount > 5`, `baseScore < 0.85`) tie-breaker breaks marginal ties without forcing unrelated matches.
  • `WorkoutClusterEngineTest#distanceDriftRobustness_adaptsToRecentDriftAndClampsSingleOutlier_TST_SET_052`: verify EWMA (`alpha >= 0.10`) adapts to recent distance drift (`< 2000 m`), `±35%` clamping limits single spikes, and `hitCount = 1` exact mean (`6000.0`) holds.
  • `WorkoutClusterEngineTest#learnFromWorkout_withFlatReliefAndNoOverride_forwardsAltitudeBoundsToSuggestCluster_TST_SET_052`: verify `learnFromWorkout()` forwards `minAltValue`/`maxAltValue` to `suggestCluster()` when `clusterIdOverride == -1L` so a 63-hit flat loop (~10 m relief) beats a 1-hit detour.
- **Verification Evidence**: Verified (`ATT-9791`, `674/674 PASS` across `111` targeted JUnit XML suites via `auto_gate.py` including `WorkoutClusterEngineTest` `7/7`, `WorkoutClusterAutoNamingTest` `8/8`, `AltitudeAwareClusterMatchingTest` `7/7`, `WorkoutClusterApexTest` `9/9`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, `RepositoryEngineCleanlinessContractTest` `15/15`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9791/`).

### TST-SET-053: **Workout Cluster Auto-Naming Counter Ergonomics Verification** [Verified]
- **Requirement(s)**: `REQ-SET-066`, `REQ-SET-004`
- **Component**: **Workout Cluster Auto-Naming Counter Ergonomics Verification**
- **Jira**: ``ATT-785``
- **Test Description**:
  1. Unit test `WorkoutClusterEngine.formatClusterWorkoutName`:
  • Test with `hitCount = 0` (or `1`): verify returned string is exactly `clusterName` without `"#1"` or any suffix.
  • Test with `hitCount = 2`: verify returned string is `clusterName + " #2"`.
  • Test with `hitCount = 5`: verify returned string is `clusterName + " #5"`.
  2. Initial Cluster Assignment:
  • Assign a workout to an empty cluster (`hitCount = 0`): verify workout name in database is set to `cluster.name` (NOT `cluster.name + " #1"`).
  3. Subsequent Cluster Assignment:
  • Assign a second workout to the same cluster: verify second workout name is set to `cluster.name + " #2"`.
  4. Live Tracking Auto-Naming (`TrackerService`):
  • Finish live tracking with high-confidence sensors matching a cluster with 0 hits: verify autoName is `suggestion.getName()`.
  • Finish live tracking matching a cluster with 1 hit: verify autoName is `suggestion.getName() + " #2"`.
  5. Workout Editor Selection (`EditWorkoutViewModel`):
  • Apply a cluster with `hitCount = 0`: verify proposed workout name in UI is `cluster.name`.
  • Apply a cluster with `hitCount = 1`: verify proposed workout name in UI is `cluster.name + " #2"`.
  6. Normalization & Deduplication Invariants:
  • Verify `stripHitCount` and `normalizeName` return identical base outputs for names with and without `"#1"`.

### TST-SET-054: **Optional Route Cluster Counter Verification** [Verified]
- **Requirement(s)**: `REQ-SET-067`
- **Component**: **Optional Route Cluster Counter Verification**
- **Jira**: ``ATT-714``
- **Test Description**:
  1. Database Schema & Migration Verification:
  • Seed database with v10 schema and clusters lacking `has_counter`.
  • Trigger migration to v11: verify column `has_counter` is added with default value 1.
  • Query all clusters: verify `hasCounter == true` for existing entries.
  2. Unit test `WorkoutClusterEngine.formatClusterWorkoutName`:
  • Test with `hasCounter = true, hitCount = 1`: verify returned name is `clusterName`.
  • Test with `hasCounter = true, hitCount = 3`: verify returned name is `clusterName + " #3"`.
  • Test with `hasCounter = false, hitCount = 1`: verify returned name is `clusterName` (no suffix).
  • Test with `hasCounter = false, hitCount = 3`: verify returned name is `clusterName` (no suffix).
  • Test with `hasCounter = false, hitCount = 10`: verify returned name is `clusterName` (no suffix).
  3. Cluster Identity Modification:
  • Open `EditWorkoutClusterIdentityDialog` for a cluster: toggle "Activity Counter" to off (`false`) and save.
  • Verify database persists `has_counter = 0`.
  • Assign subsequent workouts to this cluster: verify workout names do not receive `#<count>`.
  4. Live Tracking & Editor Verification:
  • Live tracking completion with cluster suggestion having `hasCounter = false`: verify suggested workout name has no suffix.
  • Edit workout applying cluster with `hasCounter = false`: verify proposed workout name has no suffix.
  5. Invariant Verification:
  • Verify cluster hitCount in database continues to increment regardless of `hasCounter` setting.

### TST-SET-055: **Workout Cluster Performance & Volume Statistics Verification** [Verified]
- **Requirement(s)**: `REQ-SET-068`
- **Component**: **Workout Cluster Performance & Volume Statistics Verification**
- **Jira**: ``ATT-221``
- **Test Description**:
  1. Database Aggregation Unit Tests (`WorkoutClusterStatsTest.kt`):
  • Zero Workouts: Query cluster with 0 sessions; verify `workoutCount = 0`, `bestDurationSec = null`, and safe default values without crashes.
  • Single Workout: Verify Best Time equals Average Time equals workout duration; Total Distance equals workout distance; Total Ascent equals workout ascent.
  • Multiple Workouts: Seed cluster with sessions of durations [2400s, 2100s, 2700s], distances [10000m, 10200m, 9800m], ascents [150m, 200m, 180m]; verify Best Time is 2100s, Average Time is 2400s, Total Distance is 30000m, Total Ascent is 530m.
  • Unfinished Workout Filter: Include unfinished workout (`finished = 0`) with shorter duration; verify it is excluded from Best Time calculation.
  2. Recency & Relative Time Formatting:
  • Test `lastHitRelativeFormatted` for sessions logged today ("Today"), yesterday ("Yesterday"), 4 days ago ("4 days ago"), and 3 weeks ago ("3 weeks ago").
  3. Presentation, Layout & Sport-Adaptive Verification:
  • Running Sport: Verify velocity formats as Pace (e.g., `min/km`).
  • Cycling Sport: Verify velocity formats as Speed (e.g., `km/h`).
  • Detail Screen Split Pane (`WorkoutClusterHeatmapScreen`): Verify `MapDetailLayout.header` renders only the compact 2-line header, and `MapDetailLayout.analyticsContent` renders the 3-tier dashboard below `SplitPaneDivider`.
  • Bottom Tabs: Verify Tab 1 renders 3-tier performance & volume metrics, and Tab 2 renders `WorkoutClusterTrendChartCard` when valid workout count $N \ge 2$.
  • List Card (`ClusterItem`): Verify Best Time, Total Distance, and Last Hit render cleanly without clipping the 100x100 preview map.
  4. Localization & Parity Check:
  • Verify 100% translation coverage for all new stat labels across all 9 supported languages (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  5. Invariant & Regression Check:
  • Full regression suite (`./gradlew testDebugUnitTest`) passes with 0 failures; spatial clustering and sorting remain 100% intact.

### TST-SET-056: **Multi-Sport Candidate Clustering & Cost Minimization in Workout Editor & Tracker** [Verified]
- **Requirement(s)**: `REQ-SET-064`
- **Component**: **Multi-Sport Candidate Clustering & Cost Minimization in Workout Editor & Tracker**
- **Jira**: `ATT-820`, `ATT-10778`
- **Test Description**:
  1. *Unit Test `EditWorkoutViewModel.fetchClusterSuggestions` with multi-sport candidate evaluation*:
  • Create a workout with `bSportType = BSportType.UNKNOWN`, avg speed ~10 km/h (2.78 m/s). Speed matches both `RUN` (Running) and `BIKE` (custom sport `Einkaufen`, 7–15 km/h).
  • Provide two candidate clusters: Cluster A (`BIKE`, geometric score 0.25) and Cluster B (`RUN`, geometric score 0.40).
  • Verify that `fetchClusterSuggestions` applies 0.0 sport penalty to both clusters and ranks Cluster A first (cost 0.25 < 0.40).
  • Verify that when `bSportType` was initially guessed as `RUN`, candidate sports are derived from average speed so that Cluster A (`BIKE`) is NOT artificially penalized with +5.0 mismatch penalty.
  2. *Unit Test `EditWorkoutViewModel.updateSuggestedSportTypeNames` across equipment & cluster scenarios*:
  • `0` linked sports (sensorless): verify dropdown includes speed-based suggestions across matching base sports (`Running`, `Einkaufen`), any assigned cluster `probableSportId` sport, `data.sportName`, and `+ Alle Sportarten +`.
  • `>= 2` linked sports on sensor-detected equipment (`{Radeln, Einkaufen}`) with speed outside `Einkaufen`: verify dropdown contains ONLY `{Radeln, Einkaufen}` (with `data.sportName`) + `+ Alle Sportarten +`, excluding unrelated `BIKE` sports.
  • `1` linked sport on sensor-detected equipment (`{Rennrad}`) + assigned cluster `probableSportId`: verify dropdown contains union(linked sport, cluster sport, speed-based suggestions, `data.sportName`) + `+ Alle Sportarten +`.
  • Verify `_sportTypeNames` refreshes in `applyAsyncPostProcessingRefresh()` on `equipmentName` / `clusterId` changes and in `applyClusterIdentity()`.
  3. *Unit Test `SportTypeDatabaseManager` speed query with `UNKNOWN`*:
  • Query speed at ~7 km/h (1.94 m/s) with `BSportType.UNKNOWN`. Verify both `Running` and `Einkaufen` are returned without low-speed walking fallback blocking candidate sports.
  4. *Unit Test Live Tracking Multi-Sport Resolution (`TrackerService.java` & `WorkoutClusterEngine.suggestCluster`)*:
  • End a live tracking session with speed ~10 km/h and no sensors/pre-selection.
  • Verify that cluster similarity cost is evaluated across all candidate sports before locking sport identity, and the lowest cost cluster is selected.
  5. *Invariant & Precedence Verification*:
  • Explicit user pre-selection (`RUN`): verify `BIKE` cluster receives +5.0 penalty and is rejected.
  • High-confidence cadence sensor: candidate sports are strictly `{BIKE}`.
- **Verification Evidence**: Verified (`ATT-10778`, `150/150 PASS` across 12 targeted Tier-1 suites via `--verify-warm`): `EditWorkoutClusteringTest.kt` (`updateSuggestedSportTypeNames_multiSportEquipment_showsOnlyLinkedSportsAndCurrentSport_TST_SET_056`, `updateSuggestedSportTypeNames_singleAndZeroLinkedSports_unionsClusterAndSpeedSuggestions_TST_SET_056`, `updateSuggestedSportTypeNames_refreshesOnPostProcessingAndClusterSelection_TST_SET_056`), `SpeedBasedClusterMatchingTest.kt`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10778/`.

### TST-SET-057: **Direct Navigation from Workout to Linked Workout Cluster Verification** [Verified]
2. Tapping the cluster button immediately routes to the linked cluster heatmap without triggering edit mode.
3. Unclustered workouts display neutral non-interactive text.
4. Back navigation returns reliably to the originating workout view.]
- **Requirement(s)**: `REQ-SET-058`
- **Component**: **Direct Navigation from Workout to Linked Workout Cluster Verification**
- **Jira**: ``ATT-503``
- **Test Description**:
  1. *Compose Unit Test for `WorkoutHeader`*:
  • Render `WorkoutHeader` with `clusterId = 42`, `clusterName = "Morning Run"`, and `onClusterClick` callback.
  • Verify an interactive `Button` is displayed with subtle primary tint colors, containing the `my_locations` icon and `"Morning Run"`.
  • Click the cluster button: verify `onClusterClick` receives `42L`.
  • Click outside the button on the header surface: verify `onClicked` (edit workout) is invoked without triggering `onClusterClick`.
  • Render `WorkoutHeader` with `clusterId = -1L, clusterName = null`: verify the neutral, non-clickable "Unclustered" text is displayed and clicks do not trigger `onClusterClick`.
  2. *Unit Test for Navigation Flow (`WorkoutNavigationEvents` & `WorkoutClustersViewModel`)*:
  • Trigger `WorkoutNavigationEvents.triggerCluster(42L)`: verify event is emitted on `navigateToClusterLiveData`.
  • Test `WorkoutClustersViewModel.selectClusterById(42L)`: verify target cluster is selected and its map state/workouts are loaded.
  3. *Integration & Manual Test Procedure*:
  • Open Workout History (`WorkoutSummariesTabbedFragment`).
  • Locate a workout associated with a cluster: tap the cluster button: verify direct navigation to `WorkoutClustersFragment` displaying `WorkoutClusterHeatmapScreen` for that cluster.
  • Tap top app bar back arrow or system Back button: verify navigation returns directly to Workout History.
  • Open a workout in `TrackOnMapScreen`: tap the cluster button: verify direct navigation to the cluster heatmap.

### TST-SET-058: **Workout, Route & Segment Bottom Scaffold Status Bar Boundary & Peek Verification** [Implemented]
2. Background maps render edge-to-edge under the status bar.
3. Workout popup displays both header and track map.
4. Initial popups display compact drag handles and unclipped header information.
5. All unit tests pass.]
- **Requirement(s)**: `REQ-SET-069`
- **Component**: **Workout, Route & Segment Bottom Scaffold Status Bar Boundary & Peek Verification**
- **Jira**: ``ATT-832``
- **Test Description**:
  1. *Unit / Architectural Verification*:
  • Verify that `PeriodMapScreen.kt`, `MapFragmentWithTrack.kt`, and `WorkoutClusterHeatmapScreen.kt` wrap `BottomSheetScaffold` in `BoxWithConstraints` and constrain `sheetContent` height to `maxHeight - statusBarHeight`.
  • Verify that the background map continues to draw edge-to-edge behind/underneath the system status bar.
  • Verify that `TrackOnMapScreen.kt` passes `Modifier.fillMaxWidth()` to `WorkoutHeader` so the workout popup map container is not squashed.
  • Verify that `MinimumDragHandle` retains its standard height (~24 dp) and minimal padding.
  2. *Initial Popup (Peek) Verification*:
  • Open a period map (`PeriodMapScreen`) and tap a workout: verify the initial workout popup peeks cleanly at the bottom with all key header details and map visible.
  • Open `MapFragmentWithTrack` and tap a segment or route: verify the initial peek is compact and unobtrusive.
  • Open a cluster heatmap (`WorkoutClusterHeatmapScreen`) and tap a workout: verify the initial workout peek displays properly with map visible.
  3. *Full Expansion Verification*:
  • Drag the bottom sheet in `PeriodMapScreen` all the way to the top (`SheetValue.Expanded`): verify the sheet top boundary stops cleanly below the system status bar (clock, battery, Wi-Fi).
  • Drag the bottom sheet in `MapFragmentWithTrack` all the way to the top: verify the top boundary stops below the status bar.
  • Drag the bottom sheet in `WorkoutClusterHeatmapScreen` all the way to the top: verify the top boundary stops below the status bar.
  4. *Regression Verification*:
  • Run full clean-room unit test suite (`./gradlew testDebugUnitTest`) to ensure zero regressions across all modules.
- **Verification Status Note**: *(Bucket C — retained `[Implemented]` pending real-window inset / `SheetValue.Expanded` drag verification against Android system status bar icons.)*

### TST-SET-059: **Workout Popup Direct Edit & Header Button Layout Verification** [Verified]
2. Tapping the edit button or header opens `EditWorkoutScreen` without crashing or losing map state.
3. Returning from editor updates workout details cleanly.
4. All unit tests pass.]
- **Requirement(s)**: `REQ-SET-070`
- **Component**: **Workout Popup Direct Edit & Header Button Layout Verification**
- **Jira**: ``ATT-506``
- **Test Description**:
  1. *Unit & Layout Verification*:
  • Verify `WorkoutHeader` renders `ic_table_edit` on the very right when `onEditWorkout` is provided.
  • Verify `ClusterSummaryHeader` renders `EditLocationAlt` on the left and `ic_table_edit` on the very right.
  • Verify clicking either the edit icon button or the header surface invokes `onEditWorkout(workoutId)`.
  2. *Period Map Popup Navigation Verification*:
  • Open a period map in `PeriodsFragment`.
  • Tap a workout to display the peek popup.
  • Tap the edit button on the very right: verify `EditWorkoutScreen` opens with the workout's details.
  • Change a detail (e.g. name or sport) and press back: verify view returns to `PeriodMapScreen` with the updated detail reflected.
  3. *Cluster Heatmap Popup Navigation Verification*:
  • Open a favorite track in `WorkoutClustersFragment`.
  • Tap a member workout in the heatmap to peek its details.
  • Verify the header displays the cluster transfer icon (`SwapHoriz`) on the left and the edit icon (`ic_table_edit`) on the very right.
  • Tap the edit button: verify `EditWorkoutScreen` opens.
  • Press back: verify view returns to `WorkoutClusterHeatmapScreen`.
  4. *Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` to ensure zero regressions across all modules.

### TST-SET-060: **Workout Card Click-to-Map Navigation & Dedicated Header Edit Action Verification** [Verified]
2. Tapping the dedicated edit button in the header (before the 3-dots) reliably opens `EditWorkoutScreen`.
3. Tapping the edit button within `TrackOnMapScreen` immediately opens `EditWorkoutScreen`, returning to `TrackOnMapScreen` upon dismissal.
4. Cluster button, export status badge, and export menu function independently without navigation conflicts.
5. All unit tests pass.]
- **Requirement(s)**: `REQ-SET-071`
- **Component**: **Workout Card Click-to-Map Navigation & Dedicated Header Edit Action Verification**
- **Jira**: ``ATT-850``
- **Test Description**:
  1. *Unit & Interaction Verification (`WorkoutSummaryTest.kt` / `WorkoutHeaderTest.kt`)*:
  • Verify that clicking `WorkoutHeader` surface invokes `onClicked` (routed to `onMapClick`).
  • Verify that clicking `WorkoutDescription`, `WorkoutDetails`, and `WorkoutExtrema` invokes `onMapClick`.
  • Verify that `WorkoutHeader` renders `ic_table_edit` before the `more_vert` export button (after `actions()` and before `more_vert`).
  • Verify that clicking `ic_table_edit` invokes `onEditWorkout`.
  • Verify that clicking the cluster button invokes `onClusterClick` and does not invoke `onMapClick` or `onEditWorkout`.
  • Verify that tapping the 3-dots export button opens the dropdown and does not invoke `onMapClick`.
  2. *Integration / Manual Workflow in Workout History & Map View*:
  • Open Workout History (`WorkoutSummariesTabbedFragment` / `WorkoutSummariesListFragment`).
  • Tap the header, description, metrics, or extrema of a workout card: verify immediate navigation to `TrackOnMapScreen`.
  • In `TrackOnMapScreen`, tap the edit button (`ic_table_edit`): verify immediate opening of `EditWorkoutScreen` without requiring back navigation.
  • Save or dismiss `EditWorkoutScreen`: verify return directly to `TrackOnMapScreen`.
  • Press back from `TrackOnMapScreen`: verify return to the workout list at the same scroll position.
  • Tap the edit button (`ic_table_edit`) in the workout list header (situated before the 3-dots button): verify immediate opening of `EditWorkoutScreen`.
  • Save or dismiss the editor: verify return to the workout list with updated details reflected.
  • Tap the cluster button on a clustered workout: verify direct navigation to the cluster heatmap.
  • Tap the export status badge: verify the export details dialog opens.
  3. *Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` to ensure zero regressions across all modules.

### TST-SET-061: **Edit Workout New Cluster Creation & Name Synchronization Verification** [Verified]
- **Requirement(s)**: `REQ-SET-072`
- **Component**: `EditWorkoutViewModel.kt`, `WorkoutRepository.kt`, `WorkoutClusterEngine.kt`, `EditWorkoutClusterDialog`
- **Jira**: `ATT-956`, `ATT-10915`
- **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Unit Test `EditWorkoutClusterDialog` Pre-fill*:
  • Open dialog with `initialWorkoutName = "Hausrunde #3"`: verify text field initializes with `"Hausrunde"` (`stripHitCount`).
  • Open dialog with unnumbered name `initialWorkoutName = "Hausrunde"`: verify text field initializes with `"Hausrunde"`.
  2. *Unit Test `WorkoutClusterEngine.createNewClusterFromWorkout` Database Persistence*:
  • Create new cluster from workout with existing `WORKOUT_NAME = "Hausrunde #3"`, custom cluster name `"Neue Runde"`, and `customWorkoutName = null`: verify `WORKOUT_NAME` in SQLite updates to `"Neue Runde"`.
  • Create new cluster with `customWorkoutName = "Einkaufstour Heiligabend"`: verify `WORKOUT_NAME` in SQLite persists `"Einkaufstour Heiligabend"` and `CLUSTER_ID` updates to the new cluster ID.
  3. *Unit Test `EditWorkoutViewModel.createNewCluster` UI State & Manual Name Sovereignty*:
  • Unmodified name case (`userManuallyChangedWorkoutName == false`): call `createNewCluster("Neue Runde")`. Verify `_workoutData` immediately reflects `clusterName = "Neue Runde"`, `workoutName = "Neue Runde"`, and passes `customWorkoutName = null`.
  • User-typed custom name case (`userManuallyChangedWorkoutName == true`): type `"Einkaufstour Heiligabend"` (`updateWorkoutName(...)`), then call `createNewCluster("Stadt-Runde")`. Verify `_workoutData` reflects `clusterName = "Stadt-Runde"`, preserves `workoutName = "Einkaufstour Heiligabend"` and `userManuallyChangedWorkoutName == true`, passes `customWorkoutName = "Einkaufstour Heiligabend"` to `repository.createNewClusterFromWorkout`, and survives SQLite/repository reload.
- **Verification Evidence**: Verified (`ATT-10915`, `80/80 PASS` across 8 targeted suites): `EditWorkoutNewClusterSyncTest#editWorkoutClusterDialog_prefillsStrippedHitCountOnCreateNew_TST_SET_061`, `EditWorkoutNewClusterSyncTest#createNewClusterFromWorkout_updatesSqliteNameAndDecrementsOldCluster_TST_SET_061`, `EditWorkoutNewClusterSyncTest#assignAndCreateClusterWithCustomWorkoutName_preservesCustomTitleInSqlite_TST_SET_061`, `EditWorkoutViewModelTest#testCreateNewCluster_preservesManualNameAndUpdatesUnmodifiedName_TST_SET_061`.

### TST-SET-062: **Advanced Tuning Preferences Clamping, Persistence, and Reset Verification** [Verified]
2. Atomic factory reset restores all defaults.
3. Active services adopt parameters reactively.
4. All unit and contract tests pass.]
- **Requirement(s)**: `REQ-SET-073`
- **Component**: **Advanced Tuning Preferences Clamping, Persistence, and Reset Verification**
- **Jira**: ``ATT-1304``
- **Test Description**:
  1. *Unit Tests (`TuningPreferencesDataStoreTest.kt`)*:
  • Default values: Verify initial flow emissions match factory defaults.
  • Clamping verification: Pass values outside bounds (e.g., brightness -0.1f and 1.5f, min speed 0.0f, accuracy 5m); verify values are clamped safely to specified min/max bounds.
  • Consistency invariants: Verify full dimming factor cannot exceed medium dimming factor, and flat slope cutoff cannot exceed steep slope cutoff.
  • Reset-to-defaults verification: Mutate multiple preferences, invoke `resetToDefaults()`, and verify all values revert to factory defaults.
  2. *Component & Dynamic Reactive Tests (`BatterySaverDynamicTuningTest.kt`)*:
  • Initialize `BatterySaverController` / `BatterySaverStateMachine`.
  • Update battery saver tuning parameters dynamically.
  • Verify state machine uses updated thresholds and dimming factors immediately without controller re-instantiation.
  3. *Navigation & UI Verification*:
  • Verify drawer item `R.id.drawer_advanced_tuning` triggers `SettingsBottomSheetType.ADVANCED_TUNING`.
  • Verify link in `DisplaySettingsDialog` triggers `SettingsBottomSheetType.ADVANCED_TUNING`.
  • Verify Reset to Defaults button resets UI state and triggers toast/feedback.
  4. *Regression Verification*:
  • Full test suite execution `./gradlew testDebugUnitTest`.

### TST-SET-063: **Expert Settings Navigation Drawer Grouping, Localization and 50m GPS Default Verification** [Verified]
2. General settings no longer includes advanced tuning.
3. Default GPS accuracy tolerance defaults to 50.0m across data structures and resets.
4. 100% 9-language translation parity.
5. All unit tests pass.]
- **Requirement(s)**: `REQ-SET-074`
- **Component**: **Expert Settings Navigation Drawer Grouping, Localization and 50m GPS Default Verification**
- **Jira**: ``ATT-1646``
- **Test Description**:
  1. *Unit Tests (`AppNavigationDrawerTest.kt`)*:
  • Drawer group partitioning: Verify that `groups.last()` has `titleRes == R.string.drawer__expert_settings` and contains `R.id.drawer_advanced_tuning`.
  • General settings isolation: Verify `drawer__settings` group no longer contains `R.id.drawer_advanced_tuning`.
  2. *Defaults Verification (`TuningConfigTest.kt`)*:
  • Assert `TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M == 50.0f`.
  • Assert `TuningConfig().gpsAccuracyThresholdMeters == 50.0f`.
  3. *Localization Audit*:
  • Verify string resources `drawer__expert_settings`, `advanced_tuning_title`, and `advanced_tuning_open` exist in all 9 supported locales (values, values-de, values-es, values-fr, values-it, values-ja, values-nl, values-pl, values-pt).
  4. *Regression Verification*:
  • Full test suite execution `./gradlew testDebugUnitTest`.

### TST-SET-064: **Favorite Route Icon Disambiguation for Clusters in Workout Header and Editor** [Verified]
- **Requirement(s)**: `REQ-SET-058`, `REQ-SET-059`
- **Component**: **Favorite Route Icon Disambiguation for Clusters in Workout Header and Editor**
- **Jira**: ``ATT-3277``
- **Test Description**:
  1. *Visual & AST Contract Unit Test (`WorkoutClusterIconVisualContractTest.kt`)*:
  • Verify `WorkoutHeader.kt` renders `R.drawable.ic_favorite_route` for both clustered (`clusterId > 0`) and unclustered cluster rows.
  • Verify `WorkoutHeader.kt` preserves `R.drawable.my_locations` for start and destination known location rows (`startLoc`, `endLoc`).
  • Verify `EditWorkoutScreen.kt` renders `R.drawable.ic_favorite_route` as the leading icon of the selected route input field.
  • Verify vector drawable `ic_favorite_route.xml` exists and contains valid path data.
  2. *Regression Suite*:
  • Execute clean-room unit test suite `./gradlew testDebugUnitTest` to ensure zero regressions across all modules.

### TST-SET-076: **Red Cluster Recalculate Button and Direct Advanced Settings Deep-Link from Favorite Routes Verification** [Verified]
- **Requirement(s)**: `REQ-SET-076`
- **Component**: **Red Cluster Recalculate Button and Direct Advanced Settings Deep-Link from Favorite Routes Verification**
- **Jira**: ``ATT-3492``
- **Test Description**:
  1. *Recalculate Button Styling Contract Tests (`ClusterTuningContractTest.kt`)*:
  • Verify `ClusterTuningSection.kt` styles the recalculate button with `ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError, disabledContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.6f), disabledContentColor = MaterialTheme.colorScheme.onError)`.
  • Verify `CircularProgressIndicator` uses `color = MaterialTheme.colorScheme.onError` ensuring WCAG 2.1 contrast.
  2. *9-Language Localization Audit (`ClusterInfoDialogTest.kt`)*:
  • Verify string resource `cluster_info_open_advanced_tuning` exists and is non-blank across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  • Verify updated `cluster_info_tuning_desc` mentions Advanced Settings across all 9 locales.
  3. *Deep-Link Action & Navigation Contract Tests (`ClusterInfoDialogContractTest.kt`)*:
  • Verify `ClusterInfoDialog.kt` requires parameter `onNavigateToAdvancedSettings: () -> Unit`.
  • Verify Section 4 renders a button referencing `R.string.cluster_info_open_advanced_tuning` with icon `Icons.Default.Tune`.
  • Verify tapping button triggers `onDismissRequest()` strictly before `onNavigateToAdvancedSettings()`.
  • Verify zero Activity casts inside `ClusterInfoDialog.kt`.
  • Verify `WorkoutClustersTabsScreen.kt` and `WorkoutClustersScreen.kt` forward `onNavigateToAdvancedSettings`.
  4. *Modularity Limit Audit (`AdvancedTuningModularityTest.kt`)*:
  • Verify all files in `ui.settings.tuning` remain strictly `< 400` lines.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-SET-077: **Standardized Route Clustering Form Controls, Score Threshold & Favorite-Locations Minimum-Starts Verification** [Verified]
- **Requirement(s)**: `REQ-SET-075`, `REQ-SET-077`
- **Component**: **Standardized Route Clustering Form Controls via TuningFormControls Verification**
- **Jira**: `ATT-3365`, `ATT-5559`, `ATT-10326`
- **Test Description**:
  1. *Unit & Parameter Tests (`TuningFormControlsTest.kt`)*:
  • Verify `TuningSliderItem` accepts optional `enabled: Boolean` and `onValueChangeFinished: (() -> Unit)?`.
  • Verify `TuningToggleItem` accepts optional `enabled: Boolean`.
  • Verify binary compatibility with default argument callers across all 15+ existing call sites.
  • Negative Interaction / Callback Gating: Verify that when `enabled = false`, `Slider` and `Switch` enter disabled mode, preventing `onValueChange` and `onValueChangeFinished` from mutating state.
  • Disabled Alpha Verification: Verify `TTAlpha.Disabled` is applied to title, value text, and toggle labels when `enabled = false`.
  2. *Architectural Contract & Consumer Tests (`ClusterTuningContractTest.kt`)*:
  • Verify `ClusterTuningContent.kt` delegates all toggles to `TuningToggleItem` and sliders to `TuningSliderItem`.
  • Verify legacy `TuningSlider` composable is annotated with `@Deprecated` containing fully-qualified `ReplaceWith(..., imports = ["com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem"])`.
  • Verify `ClusterTuningSection.kt` and `ClusterTuningScreen.kt` propagate `enabled` state consistently down to all form controls.
  • Verify altitude tolerance slider gating logic: asserts `enabled = enabled && useAltitudePosForClustering` across all state combinations.
  3. *Visual & Existing Tuning Section Regression Tests (`AdvancedTuningVisualContractTest.kt`)*:
  • Verify all existing callers in `NavigationSection`, `SensorsGpsFilterSection`, `CockpitTypographySection`, etc., maintain intact rendering and behavior without modification.
  4. *Cluster Score Threshold Persistence, Evaluation & UI Coupling Tests (`WorkoutClusterEngineTest.kt`, `TuningPreferencesDataStoreTest.kt`, `ClusterTuningContractTest.kt`, `TranslationParityTest.kt`)*:
  • Verify `TuningPreferencesDefaults.CLUSTER_SCORE_THRESHOLD` defaults to `1.2f` with range `0.5f..2.5f` and step `0.1f`.
  • Verify `TuningPreferencesDataStore` persists `cluster_score_threshold` to DataStore and `TrainingApplication.setClusterScoreThreshold` synchronously on save.
  • Verify `TrainingApplication.getClusterScoreThreshold()` returns default `1.2f` when unset and reads persisted float.
  • Verify `WorkoutClusterEngine.suggestCluster` accepts candidate clusters when similarity score `< scoreThreshold` (e.g. score `1.15` matches when threshold is `1.2`, rejected when threshold is `1.0`).
  • Verify defensive fallback `runCatching { TrainingApplication.getClusterScoreThreshold().toDouble() }.getOrDefault(1.2)` executes safely under un-stubbed static mocks.
  • Verify `ClusterTuningContent.kt` incorporates score threshold into derived master sensitivity average and renders a dedicated `TuningSliderItem`.
  • Verify 100% 9-language translation parity for `cluster_tuning_score_threshold_label` and `cluster_tuning_score_threshold_helper` across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  5. *Shared Favorite-Locations Minimum-Starts Threshold & Slider Verification (`ATT-10326`, `TuningPreferencesDataStoreClusterTest.kt`, `ClusterTuningContractTest.kt`, `ClusterTuningUiBehaviorTest.kt`, `TranslationParityTest.kt`)*:
  • Verify `TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS == 5`, clamping `1..20`, `KEY_KNOWN_LOCATIONS_MIN_STARTS` in `ALL_KEYS`, persistence via `updateKnownLocationsMinStarts` / `saveTuningConfig`, and atomic restoration to `5` on `resetToDefaults()`.
  • Verify via Robolectric `createComposeRule()` in `ClusterTuningUiBehaviorTest` that `ClusterTuningSection` renders the `TuningSliderItem` (`1..20`, step `1`), updates integer value cleanly on slider semantics action, and displays localized labels with zero clipping/orphan breaks in `en` & `de`/`pl`.
  • Verify `TranslationParityTest` passes 100% across all 9 locales with zero inline emojis for all new/updated strings.
  6. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-PRI-002: **Contextual Just-in-Time Permission Flow, Zero-Friction Cold Start, Background Location Escalation & Battery Optimization Verification** [Verified]
- **Requirement(s)**: `REQ-PRI-003`, `REQ-PRI-001`
- **Component**: **Contextual Just-in-Time Permission Flow, Zero-Friction Cold Start, Background Location Escalation & Battery Optimization Verification**
- **Jira**: `ATT-2075`, `ATT-10636`
- **Verification Evidence**: Verified (`ATT-10636`, `77/77 PASS` across 8 targeted suites): `BackgroundReliabilityPromptTest#permissionRationaleContent_backgroundAndBattery_renderDistinctNonDuplicatedCopyAndSettingsGuides`, `PermissionRationaleSheetContractTest` (`6/6`), `ControlTrackingPermissionTest` (`14/14`), `TrackingDesignGuidelineComplianceUiTest#permissionRationaleSheet_appModalBottomSheetWrapper_rendersHeaderAndStackedGermanActions` (`11/11`), `TranslationParityTest` (`12/12`), evidence bundle `docs/engineering/test_evidence/tickets/ATT-10636/`.
- **Test Description**:
  1. *Cold-Start Freedom Test (`MainActivityStartupPermissionContractTest.kt`)*:
  • Verify `MainActivityWithNavigation.onCreate()` does not invoke blocking `AlertDialog.show()` for permissions or battery optimizations on cold start.
  • Verify GPS provider access remains shielded per `REQ-STB-008`.
  2. *Progressive JIT State Machine & Escalation Tests (`ControlTrackingPermissionTest.kt`)*:
  • Verify tapping Start when foreground location is missing triggers foreground rationale sheet.
  • Verify granting foreground location on API 29+ transitions to background location rationale sheet when `ACCESS_BACKGROUND_LOCATION` is missing.
  • Verify when location permissions are granted but battery optimization is active, system transitions to battery optimization rationale sheet.
  • Verify `ControlTrackingButton` displays amber warning badge when location permissions are missing.
  • Verify `ON_RESUME` re-evaluates all permission states reactively.
  3. *Fail-Safe OEM Intent Contract Test (`ControlTrackingPermissionTest.kt` / `PermissionRationaleSheetContractTest.kt`)*:
  • Verify battery optimization intent launch handles `ActivityNotFoundException` and `SecurityException` with fallback to settings without crashing.
  4. *9-Language Localization Audit*:
  • Verify background location and battery optimization titles and descriptions exist across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  5. *Clean-Room Full Suite Regression Execution*:
  • Run `./gradlew testDebugUnitTest` asserting 100% pass rate.
  6. *Non-Duplicated Rationale Copy & Guided Permanently-Denied App-Info Instructions (`TST-PRI-002.6`, `ATT-10636`, `BackgroundReliabilityPromptTest.kt` / `TrackingDesignGuidelineComplianceUiTest.kt`)*:
  • Render `PermissionRationaleContent` for `BACKGROUND_LOCATION` and `BATTERY_OPTIMIZATION` via `createComposeRule()`: assert subtitle and value-card descriptions are distinct (zero duplicated body strings).
  • Render `PermissionRationaleContent` with `isPermanentlyDenied = true` for `FOREGROUND` and `BACKGROUND_LOCATION`: assert localized step-by-step App-Info path instructions and explicit `"Open Settings"` CTA render cleanly within `360dp` in German and English.

### TST-PRI-003: **Precise Location Gating and Dynamic Sensor Device Instantiation Verification** [Verified]
- **Requirement(s)**: `REQ-PRI-004`
- **Component**: **Precise Location Gating and Dynamic Sensor Device Instantiation Verification**
- **Jira**: ``ATT-2357``
- **Test Description**:
  1. *Precise Location Gating Unit Tests (`ControlTrackingPermissionTest.kt`)*:
  • Verify that when `ACCESS_COARSE_LOCATION` is granted but `ACCESS_FINE_LOCATION` is denied, `checkHasLocation()` returns `false`.
  • Verify that tapping Start in coarse-only state transitions to `RationaleStep.FOREGROUND` with precise location explanation.
  • Verify that `ControlTrackingButton` displays permission warning badge in coarse-only state.
  • Verify that granting `ACCESS_FINE_LOCATION` satisfies the location check (`checkHasLocation() == true`) and clears the warning badge.
  2. *Dynamic Device Instantiation Unit Tests (`DeviceManagerLocationInitTest.kt`)*:
  • Verify that `DeviceManager.checkOrInitializeLocationDevices()` creates `SpeedAndLocationDevice_GPS` when `ACCESS_FINE_LOCATION` is granted during an active service session.
  • Verify that `checkOrInitializeLocationDevices()` is idempotent and does not recreate or duplicate an already active device.
  • Verify `BANALService.checkOrInitializeLocationDevices()` delegates properly.
  3. *9-Language Localization Audit (`PermissionLocalizationTest.kt`)*:
  • Verify `permission_rationale_precise_location_explanation` exists and is non-empty across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  4. *Clean-Room Full Suite Regression Execution*:
  • Run `./gradlew testDebugUnitTest` asserting 100% pass rate.

### TST-PRI-004: **Proactive Background Energy Warning Banner, Start Badge Integration & Cascade Decoupling Verification** [Verified]
- **Requirement(s)**: `REQ-PRI-005`
- **Component**: **Proactive Background Energy Warning Banner, Start Badge Integration & Cascade Decoupling Verification**
- **Jira**: ``ATT-2621``
- **Test Description**:
  1. *Proactive Warning Banner Contract Tests (`BatteryOptimizationWarningBannerTest.kt`)*:
  • Verify `BatteryOptimizationWarningBanner` renders when `isIgnoringBatteryOptimizations == false` and `isBannerDismissed == false`.
  • Verify tapping banner action button dispatches `launchBatteryOptimizationIntent`.
  • Verify tapping dismiss button sets `isBannerDismissed = true` and collapses banner.
  • Verify banner does not render when `isIgnoringBatteryOptimizations == true`.
  2. *ControlTrackingScreen State & Start Badge Unit Tests (`ControlTrackingScreenBatteryTest.kt`)*:
  • Verify `hasPermissionWarning` evaluates to true when location is granted but battery optimization is missing.
  • Verify `proceedAfterPermissions` advances to `RationaleStep.BATTERY_OPTIMIZATION` when background location is skipped.
  • Verify `ON_RESUME` re-evaluates `checkIsIgnoringBatteryOptimizations` and triggers `onStart()` if `pendingStartAfterBatteryExemption == true`.
  3. *9-Language Localization Parity Audit (`BatteryOptimizationBannerLocalizationTest.kt`)*:
  • Verify `battery_optimization_warning_banner_title`, `battery_optimization_warning_banner_desc`, and `battery_optimization_action_fix` exist, are non-empty, and contain zero unescaped format tokens across `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`.
  4. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with 0 regressions.

### TST-SET-078: **Workout Cluster Historical Effort Trend Chart, Dual-Metric Inversion, Outlier-Resilient Y-Scaling, X/Y Axis Scale Labels, and 9-Language Parity Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-078`
- **Component**: **Workout Cluster Historical Effort Trend Chart, Dual-Metric Inversion, Outlier-Resilient Y-Scaling, X/Y Axis Scale Labels, and 9-Language Parity Verification Suite**
- **Jira**: ``ATT-4067`, `ATT-4287``
- **Test Description**:
  1. *Chronological Sorting & Cleansing Test (`TST-SET-078.1`, `WorkoutClusterTrendMathTest.kt`)*:
  • Provide member workouts in arbitrary order with positive and non-positive durations.
  • Verify output points are sorted ascending by `startTimeS`, non-positive durations and velocities are filtered out, and normalized coordinates lie within $[0, 1]$.
  2. *Faster-Is-Higher Coordinate Inversion Test (`TST-SET-078.2`, `WorkoutClusterTrendMathTest.kt`)*:
  • In Duration mode, verify faster time produces higher normalized $Y$ (`normY(fast) > normY(slow)`).
  • In Pace mode, verify faster pace produces higher normalized $Y$.
  • In Speed mode, verify higher speed produces higher normalized $Y$.
  3. *Boundary & Edge Case Resilience Test (`TST-SET-078.3`, `WorkoutClusterTrendMathTest.kt`)*:
  • Test with $N = 0$, $N = 1$, and identical durations (min == max).
  • Verify safe handling without division-by-zero, NaN, or exceptions; identical values clamp safely to $Y = 0.5f$.
  4. *PR Determination & Direct Touch Selection Test (`TST-SET-078.4`, `WorkoutClusterTrendMathTest.kt`)*:
  • Verify PR index corresponds to minimum duration effort.
  • Verify nearest-point touch detection identifies points within radius $R$ and returns null beyond $R$.
  • Verify point touch hit triggers `onSelectWorkout(workoutId)` directly without requiring or rendering a bottom callout card.
  5. *9-Language Localization & Format Audit (`TST-SET-078.5`, `WorkoutClusterTrendLocalizationTest.kt`)*:
  • Verify all 6 trend keys (`cluster_trend_title`, `cluster_trend_duration`, `cluster_trend_speed`, `cluster_trend_pace`, `cluster_trend_pr`, `cluster_trend_avg`) exist across all 9 application locales.
  6. *Clean-Room Regression Suite Execution (`TST-SET-078.6`)*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% pass rate with zero regressions.
  7. *Tukey IQR Outlier Fencing & Resilient Scaling Test (`TST-SET-078.7`, `WorkoutClusterTrendMathTest.kt`)*:
  • Provide cluster workout series ($N \ge 4$) containing an extreme duration outlier (e.g. 115 min vs normal 32–38 min).
  • Assert that IQR is positive and scale domain clamps to $[Q_1 - 1.5 \times \text{IQR}, Q_3 + 1.5 \times \text{IQR}]$.
  • Assert that normal workouts span the full vertical dynamic range ($[0f, 1f]$) and the outlier is clamped to $\text{normY} = 0f$ with `isClampedOutlier = true`.
  • Verify safe fallback to min/max when $N < 4$ or $\text{IQR} == 0$.
  8. *X-Axis and Y-Axis Scale Bounds Calculation & Formatting Test (`TST-SET-078.8`, `WorkoutClusterTrendMathTest.kt`)*:
  • Verify `yAxisTopLabel` matches the formatted value of the fastest scale boundary across Duration, Speed, and Pace modes.
  • Verify `yAxisBottomLabel` matches the formatted value of the slowest scale boundary across all modes.
  • Verify `xAxisStartLabel` and `xAxisEndLabel` match formatted short dates of earliest and latest member workouts.
  9. *Density-Adaptive Point Sizing & Outlier Representation Contract Test (`TST-SET-078.9`, `WorkoutClusterTrendLayoutAndVisibilityTest.kt`)*:
  • Verify that when $N > 20$, standard non-PR point radius evaluates to $2\text{ dp}$ (vs. standard $4\text{ dp}$ for $N \le 20$).
  • Verify PR point retains gold $6\text{ dp}$ and selected point retains $5\text{ dp}$ + $9\text{ dp}$ ring.
  • Verify clamped outlier points are rendered with distinct visual cue.
  • Verify removal of redundant selected-workout bottom callout card banner from `WorkoutClusterTrendChartCard`.
  • Verify `WorkoutClusterTrendChartCard` is hosted within Tab 2 (*Leistungsverlauf*) of `MapDetailLayout.analyticsContent`.
  10. *9-Language Localization Parity for Outlier String (`TST-SET-078.10`, `WorkoutClusterTrendLocalizationTest.kt` / `TranslationParityTest.kt`)*:
  • Verify string key `cluster_trend_outlier` exists and is non-empty across all 9 application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  11. *Clean-Room Regression Suite Execution (`TST-SET-078.11`)*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% pass rate with zero regressions.

### TST-PRI-005: **Decoupled Multi-Permission Cascade, Contextual Bluetooth & Notification Gating, Sensor Discovery Permission Handling, and Legacy Code Retirement Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRI-006`
- **Component**: **Decoupled Multi-Permission Cascade, Contextual Bluetooth & Notification Gating, Sensor Discovery Permission Handling, and Legacy Code Retirement Verification Suite**
- **Jira**: ``ATT-3998`, `ATT-4449``
- **Test Description**:
  1. *Decoupled Multi-Permission Cascade Unit Tests (`TST-PRI-005.1`, `ControlTrackingPermissionTest.kt`)*:
  • Location missing (`checkHasLocation() == false`): verify transition to `RationaleStep.FOREGROUND`.
  • Location granted, notification missing on API 33+ (`checkHasLocation() == true`, `checkHasNotification() == false`): verify transition to `RationaleStep.NOTIFICATION` (or request `POST_NOTIFICATIONS`).
  • Location granted, paired BLE sensors, Bluetooth connect missing on API 31+ (`checkHasLocation() == true`, `hasPairedBluetoothSensors == true`, `checkHasBluetoothConnect() == false`): verify transition to `RationaleStep.BLUETOOTH` (or request `BLUETOOTH_CONNECT`).
  • Optional dismissal ("Not Now"): verify dismissing notification or Bluetooth rationale advances gracefully to background location / battery optimization / tracking start without infinite loops.
  • All granted: verify `onStart()` is invoked cleanly.
  2. *Sensor Discovery Just-in-Time Permission Gating Tests (`TST-PRI-005.2`, `ControlTrackingScreenSensorSearchTest.kt` / `DevicesTabbedPermissionContractTest.kt`)*:
  • On Android 12+, calling sensor search in `ControlTrackingScreen` when `BLUETOOTH_SCAN` is missing triggers permission request and withholds search broadcast until granted.
  • On Android 12+, opening `DevicesTabbedScreen` or initiating BLE pairing scan when `BLUETOOTH_SCAN` is missing requests permission; if denied, displays `bluetooth_permission_scan_required` with `grant_permission` action rather than running a silent dead search.
  3. *Legacy Permission Method Retirement & Contract Safety Tests (`TST-PRI-005.3`, `MainActivityStartupPermissionContractTest.kt`)*:
  • Verify `MainActivityWithNavigation` no longer declares `getPermissions()` or `showBackgroundLocationDialog()`.
  • Verify `onCreate` does not invoke blocking `AlertDialog` on cold start (`REQ-PRI-003`).
  • Verify GPS provider access remains shielded per `REQ-STB-008`.
  4. *9-Language Localization & Format Specifier Audit (`TST-PRI-005.4`, `PermissionLocalizationParityTest.kt`)*:
  • Verify string resources `bluetooth_permission_scan_required`, `grant_permission`, `permission_rationale_notification_subtitle`, and `permission_rationale_bluetooth_subtitle` exist with 100% translation parity and zero missing entries across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  5. *Clean-Room Full Regression Suite Execution (`TST-PRI-005.5`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions across the full test suite.

### TST-SET-079: **Non-Blocking DataStore Architecture, Reactive In-Memory StateFlow Caching, Pure Parameter Passing & Hot Path Decoupling Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-079`
- **Component**: **Non-Blocking DataStore Architecture, Reactive In-Memory StateFlow Caching, Pure Parameter Passing & Hot Path Decoupling Verification Suite**
- **Jira**: ``ATT-3999``
- **Test Description**:
  1. *In-Memory Reactive Caching & Non-Blocking Synchronous Query Contract Unit Tests (`TST-SET-079.1`, `SettingsDataStoreJavaHelperNonBlockingTest.kt`)*:
  • Verify `TuningPreferencesDataStore.getInstance(context).tuningConfigStateFlow.value` updates immediately when preferences change.
  • Verify `SettingsDataStoreJavaHelper.getZoneMax`, `getTuningConfig`, `getFtp`, `getAthleteWeightKg`, `getCpWatts`, `getWPrimeKj`, and `getAutoPauseConfig` return expected values synchronously without parking caller threads.
  • Verify `setAthleteWeightKg` persists asynchronously without blocking caller thread.
  • Verify that mutating settings through `TuningPreferencesDataStore` or `SettingsDataStore` propagates immediately to the in-memory cache without application restart.
  2. *Pure BatterySaverModel Zone Index Calculation Unit Tests (`TST-SET-079.2`, `BatterySaverModelPureTest.kt`)*:
  • Verify `calculateZoneIndex(value, cutoffs)` returns zone 1..5 for HR cutoffs and 1..7 for Power cutoffs across edge cases (below Z1, boundary equality, intermediate zones, above ceiling, negative/zero values).
  • Verify backward-compatible overload `calculateZoneIndex(context, zoneType, value)` delegates to non-blocking helper.
  3. *Hot Path UI & Sensor Thread Decoupling Architecture Contract Tests (`TST-SET-079.3`, `DataStoreHotPathContractTest.kt`)*:
  • Verify `TrackingViewModel` computes `calculateZoneColor` and `calculateZoneGaugeState` using in-memory state without calling `runBlocking`.
  • Verify `SpeedAndLocationDevice` and `VerticalSpeedAndSlopeDevice` access thresholds via non-blocking helper without thread parking.
  • Verify `TelemetryZoneMath.loadHeartRateThresholds` and `loadPowerThresholds` execute non-blocking memory reads.
  • Verify `mockkStatic(SettingsDataStoreJavaHelper::class)` continues to pass in `TelemetryZoneMathTest.kt`.
  • Verify `SettingsDataStore.kt` contains zero `runBlocking` calls and `getSummary` is removed.
  • Verify `LocationNameResolver.resolveLocationNameBlocking` has `@WorkerThread` annotation.
  4. *Clean-Room Full Suite Regression Execution (`TST-SET-079.4`)*:
  • Verify `./gradlew testDebugUnitTest` runs with 100% pass rate across the full project test suite.

### TST-PRI-006: **Zero-Friction First Launch, Minimal Start #1 Cascade, Settings On-Demand Onboarding, Post-Workout Reliability Prompt & 9-Language Localization Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRI-007`
- **Component**: **Zero-Friction First Launch, Minimal Start #1 Cascade, Settings On-Demand Onboarding, Post-Workout Reliability Prompt & 9-Language Localization Verification Suite**
- **Jira**: `ATT-4455`, `ATT-9638`, `ATT-10682`, `ATT-10636`
- **Verification Evidence**: Verified (`ATT-10636`, `77/77 PASS` across 8 targeted suites): `BackgroundReliabilityPromptTest#resolveNextReliabilityStep_walksStrictlyThroughMissingPermissionsAcrossApiLevels`, `BackgroundReliabilityPromptTest#isReliabilityStepPermanentlyDenied_tracksForegroundAndBackgroundIndependently`, `BackgroundReliabilityPromptTest#postWorkoutReliabilityBannerHost_missingFineLocation_invokesRuntimeFineLauncherBeforeSettings`, `BackgroundReliabilityPromptTest#postWorkoutReliabilityBannerHost_whenBgLocationImmediatelyDenied_showsGuidedAppInfoBeforeOpeningSettings`, `BackgroundReliabilityPromptTest#postWorkoutReliabilityBannerHost_skippingBgLocationRationale_advancesToBatteryOptimizationRationale`, `BackgroundReliabilityPromptTest#captureReliabilityRationaleScreenshots_deAndEn_lightAndDark` (`20/20`), `OnboardingStepDedupTest#resolveOnboardingLocationGuidance_showsAllowAllTheTimeAndGuidedSettingsStates`, `OnboardingStepDedupTest#locationStep_withBackgroundGuidanceOrSettingsFallback_rendersWithoutDuplicateTextAndDispatchesOpenSettings` (`7/7`), `PermissionOnboardingSheetContractTest` (`4/4`), `PermissionOnboardingLocalizationTest` (`3/3`), `TranslationParityTest` (`12/12`); 4 `Rule 8.5` PNGs (`de`/`en` Light/Dark) visually verified via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10636/`.
- **Test Description**:
  1. *DataStore Preference Flow & Persistence Unit Tests (`TST-PRI-006.1`, `TuningPreferencesDataStoreOnboardingTest.kt`)*:
  • Verify default value of `hasCompletedPermissionOnboardingFlow` is `false` (`DEFAULT_HAS_COMPLETED_PERMISSION_ONBOARDING`) and updates reactively.
  • Verify default value of `hasDismissedBackgroundReliabilityPromptFlow` is `false` (`DEFAULT_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT`), `KEY_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT` is registered in `ALL_KEYS`, and `setHasDismissedBackgroundReliabilityPrompt(true)` persists across reads and resets cleanly via `resetToDefaults()`.
  2. *Zero-Popup Cold Start & Settings On-Demand Launch Tests (`TST-PRI-006.2`, `PermissionOnboardingLaunchContractTest.kt`)*:
  • Verify `ATrainingTrackerAppKt` does not reference or auto-launch `PermissionOnboardingSheet` on clean-install cold start (`REQ-PRI-007.1`).
  • Render `AdvancedTuningScreen` via Robolectric `createComposeRule()`: verify `settings_permissions_reliability_card` is displayed, `PermissionOnboardingSheet` is closed initially, tapping the card opens `PermissionOnboardingSheet` on Step 1, and tapping *Skip Setup* closes it cleanly while keeping `AdvancedTuningScreen` mounted.
  3. *PermissionOnboardingSheet Modularity & Step Contract Tests (`TST-PRI-006.3`, `PermissionOnboardingSheetContractTest.kt`)*:
  • Verify `OnboardingStep` maintains all 4 canonical steps (`LOCATION`, `BLUETOOTH`, `NOTIFICATION`, `BATTERY_OPTIMIZATION`) with valid non-zero drawable/string resources and `PermissionOnboardingSheet.kt` remains strictly `< 400` lines.
  4. *Minimal Start #1 Cascade & Contextual BLE JIT Tests (`TST-PRI-006.4`, `ControlTrackingPermissionTest.kt` / `DevicesTabbedPermissionContractTest.kt` / `BackgroundReliabilityPromptTest.kt`)*:
  • Verify `resolveNextStartPermissionStep(...)` requests strictly Location (only when `hasActiveLocationSensor == true`), Notification (API 33+, non-blocking if declined), and Bluetooth (ONLY when `hasPairedBluetoothSensors == true`, non-blocking if declined) — starting Workout #1 with ZERO Bluetooth, Background Location, or Battery Optimization System Settings detours on default smartphone installs.
  • Verify `DevicesTabbedScreen` contextual BLE scan/pairing JIT remains intact (`REQ-PRI-006.3`).
  5. *Post-Workout Deferred Reliability Prompt & Modal Non-Collision Tests (`TST-PRI-006.5`, `BackgroundReliabilityPromptTest.kt`)*:
  • Verify `shouldShowPostWorkoutReliabilityPrompt(...)` suppresses on Day-0 (`finishedWorkoutCount == 0`), during DataStore loading (`hasDismissedPrompt == null`), after persisted dismissal (`hasDismissedPrompt == true`), whenever Jubilee/Quota/Garage modals are active, and when both Background Location and Battery Optimization are granted.
  • Render `ControlTrackingScreen` via `createComposeRule()`: verify Day-0 shows zero reliability/battery banners and minimal Location-only rationale on Start; verify `finishedWorkoutCount == 1` displays `BackgroundReliabilityPromptCard` with dismiss callback; verify `isExternalModalActive == true` suppresses the card.
  6. *9-Language Localization Parity Audit (`TST-PRI-006.6`, `PermissionOnboardingLocalizationTest.kt` / `TranslationParityTest.kt`)*:
  • Verify all 24 onboarding, Settings entry, and background reliability string keys exist across all 9 canonical locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with matching format specifiers (`%1$d`, `%2$d`) and zero inline emojis or literal `"+ "` prefixes.
  7. *Live Emulator Verification (`TST-PRI-006.7`)*:
  • Verify live on `emulator-5554` (`Rule 8.5` / `Rule 9.3`) that cold launch opens directly into the main cockpit with zero blocking permission sheet, Settings *Permissions & Background Reliability* opens `PermissionOnboardingSheet` on demand, `logcat` reports zero crashes, and captured PNG screenshots pass the 4-point Visual Self-Inspection Checklist via `read_file`.
  8. *Guided Per-Permission Reliability Rationale Flow & Permanently-Denied Fallback (`TST-PRI-006.8`, `ATT-10636`, `BackgroundReliabilityPromptTest.kt`)*:
  • Verify `resolveNextReliabilityStep(...)` across all API 22/23/28/29/34 permission matrices (`FOREGROUND_LOCATION -> BACKGROUND_LOCATION -> BATTERY_OPTIMIZATION -> NONE`, plus `skipBackgroundLocation = true`).
  • Render `PostWorkoutReliabilityBannerHost` via `createComposeRule()`: assert tapping *"Aktivieren"* when `!hasFineLocation` opens the in-app Foreground Location rationale sheet (`0` Settings redirects, `0` premature OS prompts), Continue triggers `RequestMultiplePermissions(FINE, COARSE)`, Fine grant advances to Background Location rationale showing *"Allow all the time"* / *"Immer zulassen"*, Continue triggers `RequestPermission(ACCESS_BACKGROUND_LOCATION)`, Background grant or skip advances to Battery Optimization rationale, and Continue triggers direct `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
  • Assert that immediate/permanent denial keeps the rationale sheet open with localized App-Info path instructions and only opens App-Info when the user explicitly taps `"Open Settings"`.
  9. *`PermissionOnboardingSheet` Deduplication, `"Allow all the time"` Guidance & Guided Settings Fallback (`TST-PRI-006.9`, `ATT-10682`, `ATT-10636`, `OnboardingStepDedupTest.kt`, `PermissionOnboardingSheetContractTest.kt`)*:
  • Verify all 4 onboarding steps render their description paragraph exactly once across all 9 locales, `PermissionOnboardingSheet.kt` stays `< 400` lines, `OnboardingStep.LOCATION` displays explicit *"Allow all the time"* / *"Immer zulassen"* guidance before requesting Background Location, and permanently-denied states show in-sheet App-Info instructions instead of silently opening App-Info.
  10. *9-Language Localization Parity & `Rule 8.5` Visual Inspection (`TST-PRI-006.10`, `ATT-10636`, `TranslationParityTest.kt`, `BackgroundReliabilityPromptTest.kt`)*:
  • Verify all new `strings_permissions.xml` keys across all 9 canonical locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) via `TranslationParityTest`.
  • Capture and visually inspect via `read_file` compressed (`<= 720px`, `<= 250 KB`) PNG screenshots in German (`de`) and English (`en`), Light and Dark themes, confirming zero mid-word wrapping, zero below-the-fold truncation, and clean M3 touch ergonomics.

### TST-PRI-007: **V5.0.0 Privacy Policy Completeness & 9-Locale `url_privacy` Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PRI-008`
- **Component**: `privacy.md`, `res/values*/strings.xml`, `PrivacyPolicyAndUrlContractTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-10167`, `ATT-10813`, `ATT-10860`
- **Status**: Verified
- **Verification Evidence**: Verified (`ATT-10860`, `134/134 PASS` across 17 targeted suites + `:app:detekt` `0` issues, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10860/`): `PrivacyPolicyAndUrlContractTest` (`4/4`: `PrivacyPolicyAndUrlContractTest#privacyMd_disclosesAllManifestHealthConnectPermissionsAndLimitedUse_tstPri007_1` [15 declared Health Connect permissions], `PrivacyPolicyAndUrlContractTest#privacyMd_disclosesV5ServicesAndBillingWithoutStaleFreeOnlyClaim_tstPri007_1`, `PrivacyPolicyAndUrlContractTest#urlPrivacy_pointsToMasterAcrossAllNineLocalesWithZeroDevelopReferences_tstPri007_2`, `PrivacyPolicyAndUrlContractTest#privacyMd_disclosesDataRetentionAndDeletionProcess_tstPri007_3`), `TranslationParityTest` (`12/12`).
- **Test Description**:
  1. *V5.0.0 `privacy.md` Completeness & Truthfulness Contract (`TST-PRI-007.1`, `PrivacyPolicyAndUrlContractTest.kt`)*:
  • Parse `AndroidManifest.xml` for all `android.permission.health.*` permissions (`15` total: `12 WRITE_*` incl. `WRITE_HEART_RATE_VARIABILITY`, `WRITE_RESTING_HEART_RATE`, `WRITE_SLEEP` + `3 READ_*`) and assert every permission/data category is explicitly documented in `privacy.md` with write/read purpose mapping and local-only storage guarantees.
  • Assert `privacy.md` contains Google's mandatory verbatim Health Connect Limited Use compliance statement (*"The use of information received from Health Connect will adhere to the Health Connect Permissions policy, including the Limited Use requirements."*).
  • Assert `privacy.md` reflects optional Google Play Billing Supporter tiers (removing sole *"at no cost"* claim) and discloses Strava, Dropbox, Google Drive (`drive.file`), Google Play Services, standalone Firebase Crashlytics (explicitly zero behavioral/marketing analytics or AdServices tracking), Open-Meteo / AWS `skadi` DEM elevation, Mapsforge / Freizeitkarte offline maps, and local System Photo Picker workout photos.
  2. *9-Locale `url_privacy` Master Unification Contract (`TST-PRI-007.2`, `PrivacyPolicyAndUrlContractTest.kt`, `TranslationParityTest.kt`)*:
  • Parse all 9 `app/src/main/res/values*/strings.xml` files via XML DOM and assert every locale resolves `url_privacy` identically to `https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md` with zero residual `blob/develop/privacy.md` references.
  3. *Data Retention & Deletion Process Contract (`TST-PRI-007.3`, `PrivacyPolicyAndUrlContractTest.kt`, `ATT-10813`)*:
  • Assert `privacy.md` contains `## Data Retention and Deletion` and `### How to Submit a Data Deletion Request`, covering local data deletion (`Clear storage`, uninstall), Health Connect revocation/deletion, third-party integration disconnection, anonymized Crashlytics retention & explicit no-manual-deletion statement, and `rainer.blind@gmail.com` deletion request instructions (`30 days`).

---

### TST-SET-080: **Dedicated Auto-Pause Settings Cockpit & Navigation Drawer Entry Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-080`
- **Component**: `AutoPauseTabsScreen.kt`, `AutoPauseViewModel.kt`, `AdvancedTuningAccordion.kt`, `AutoPauseTabsScreenContractTest.kt`, `AutoPauseTabsScreenUiTest.kt`, `AdvancedTuningAccordionTest.kt`
- **Jira**: `ATT-4836`, `ATT-4924`, `ATT-5820`, `ATT-10539`, `ATT-10632`
- **Status**: Verified
- **Verification Evidence**: Verified (`ATT-10632`, `35/35 PASS` across 6 targeted suites, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10632/`): `AutoPauseTabsScreenUiTest` (`7/7`, incl. `sportTabContent_omitsRedundantTopSubtitle_andStartsCardCleanlyBelowTabRow`, `enabledSportTab_rendersThreeSlidersDirectlyWithoutAccordion_andKeepsGlobalCardAboveTabs`, `disabledSportTab_hidesAllThreeSlidersAndShowsOnlyEnableToggle`, `switchingSportTabs_reflectsPerSportDirectSliderVisibility`, `sportTabRow_eliminatesLeftGapAndRendersSingleLineAcrossNarrowStressLocales`, `sportTabRow_rendersSingleLineAt130PercentFontScaleAcrossStressLocales`, `captureVisualEvidenceScreenshots_lightDarkEnabledDisabledDeStress`), `AutoPauseTabsScreenContractTest` (`6/6`, incl. `testAutoPauseRedundantTopSubtitleString_isRemovedAcrossAllLocales`), `AutoPauseViewModelTest` (`6/6`), `AutoPauseRetirementContractTest` (`2/2`), `AutoPauseNavigationTest` (`2/2`), `TranslationParityTest` (`12/12`); 4 Robolectric (`de`/`en`, Light/Dark, enabled/disabled) PNGs (`<= 720px`, `<= 250 KB`) visually verified via `read_file`. (Prior `ATT-10539` evidence bundle: `49/49 PASS` across 7 suites + `AdvancedTuningAccordionTest` `16/16`.)
- **Test Description**:
  1. *Navigation Drawer & Route Resolution Contract Test (`TST-SET-080.1`, `AutoPauseNavigationTest.kt`)*:
  • Verify `NavRoutes.toRoute(R.id.drawer_auto_pause)` returns `NavRoutes.AUTO_PAUSE`.
  • Verify `NavRoutes.toDrawerItemId(NavRoutes.AUTO_PAUSE)` returns `R.id.drawer_auto_pause`.
  • Verify `AppNavigationDrawer.kt` includes `DrawerItemConfig(R.id.drawer_auto_pause, R.drawable.ic_pause_circle, R.string.auto_pause_title)` in the Settings group directly below `drawer_sport_types`.
  2. *AutoPauseViewModel State & Persistence Contract Test (`TST-SET-080.2`, `AutoPauseViewModelTest.kt`)*:
  • Verify `AutoPauseViewModel` exposes reactive `tuningConfig: StateFlow<TuningConfig>`.
  • Verify updating bike, run, and other sport toggles and sliders persists values to `TuningPreferencesDataStore`.
  • Verify resetting preferences for a sport restores default thresholds and debounces.
  3. *Single Canonical Configuration Surface Retirement Contract Test (`TST-SET-080.3`, `AutoPauseRetirementContractTest.kt`)*:
  • Verify `SensorsGpsFilterSection.kt` no longer binds `autoPause*` parameters.
  • Verify `AdvancedTuningScreen.kt` and `AdvancedTuningDialog.kt` no longer render auto-pause toggles or sliders.
  4. *Fixed Header, Global Card & Unused Resource/Formatter Cleanup Contract Test (`TST-SET-080.4`, `AutoPauseTabsScreenContractTest.kt`, `AdvancedTuningAccordionTest.kt`)*:
  • Verify `AutoPauseTabsScreen` exposes its public composable and `AutoPauseSportTabContent` does not receive global `startInAutoPause`.
  • Verify global `tuning_auto_pause_start_in_auto_pause_title`/`_desc` and dedicated `tuning_auto_pause_enable_title` + 3 slider title/description resources exist.
  • Verify superseded accordion strings (`tuning_auto_pause_custom_thresholds_title`, `tuning_auto_pause_subtitle_format`) and redundant top-of-tab subtitle (`tuning_auto_pause_desc`) are absent across all 9 locales and `TuningSubtitleFormatter` no longer declares `formatAutoPauseSubtitle`.
  5. *9-Language Localization Parity (`TST-SET-080.5`, `TranslationParityTest.kt`)*:
  • Verify 100% 9-locale parity across `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/` with zero orphaned or mismatched Auto-Pause string keys.
  6. *Clean-Room Regression Execution (`TST-SET-080.6`)*:
  • Execute targeted unit tests (`AutoPauseTabsScreenContractTest`, `AutoPauseTabsScreenUiTest`, `AutoPauseViewModelTest`, `AutoPauseRetirementContractTest`, `AutoPauseNavigationTest`, `TranslationParityTest`) with 100% success.
  7. *Direct Slider Rendering, Aligned 3-Sport Tab Row & Stress-Locale Visual Verification (`TST-SET-080.7`, `AutoPauseTabsScreenUiTest.kt`)*:
  • Render `AutoPauseTabsScreen` via Robolectric `createComposeRule()`: verify the sport tab `Card` starts directly `16.dp` below the sport tab row without the redundant top-of-tab subtitle (`sportTabContent_omitsRedundantTopSubtitle_andStartsCardCleanlyBelowTabRow`), and verify when `enabled == true`, all 3 calibration sliders (`Speed Threshold`, `Pause Debounce Delay`, `Resume Debounce Delay`) are immediately visible directly inside the sport tab card below the enable toggle without expanding any accordion, while the global *"Start in Auto-Paused"* card remains visible above the tabs.
  • Verify when `enabled == false`, all 3 calibration sliders are hidden and only the enable toggle is shown.
  • Verify via `StressLocaleComposeTestHelper` at `360.dp` width (`de`, `pl`, `es`, `fr`, `ja`) that the leftmost tab starts at `0.dp` (no `52.dp` dead left gap) and every sport tab renders on strictly 1 line with zero mid-word wrapping, zero clipping, and zero ellipsis.
  • Capture compressed PNG visual evidence (`<= 720px`, `<= 250 KB`, Light + Dark, enabled + disabled, DE stress locale) and inspect every PNG via `read_file` against the `Rule 8.5` 4-point Visual Self-Inspection Checklist plus live `emulator-5554` verification.


---

### TST-SET-081: **Preservation of Unclustered Status on Workout Edits & Explicit Cluster Management Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-081`
- **Component**: **WorkoutRepository / EditWorkoutClustering / WorkoutClusterEngine**
- **Jira**: ``ATT-4862``
- **Test Description**:
  1. *Unclustered Workout Name Edit Test (`TST-SET-081.1`, `EditWorkoutClusteringTest.kt`)*:
  • Given an unclustered workout (`clusterId == -1L`, "Offen"),
  • When the workout name is updated to a custom non-empty string and `saveWorkout()` is called,
  • Verify `clusterEngine.learnFromWorkout()` is NOT called, no cluster is created in `WorkoutClusters.db`, and `clusterEngine.assignClusterToWorkout()` is NOT called.
  • Verify the saved workout in memory and SQLite preserves `clusterId == -1L`.
  2. *Unclustered Selection ("Offen") Persistence Test (`TST-SET-081.2`, `EditWorkoutClusteringTest.kt`)*:
  • Given a previously clustered workout (`clusterId > 0`),
  • When the user unassigns the cluster via `unassignCluster()` (selecting "Offen") and subsequently edits the workout name and saves,
  • Verify the workout strictly remains unclustered (`clusterId == -1L`) and `saveWorkout()` does not reassign or create any cluster.
  3. *Clustered Workout Centroid Update Test (`TST-SET-081.3`, `EditWorkoutClusteringTest.kt`)*:
  • Given a clustered workout (`clusterId == 10L`),
  • When saving a name or sport edit via `saveWorkout()`,
  • Verify `clusterEngine.learnFromWorkout(..., clusterIdOverride = 10L)` is invoked to update the cluster's centroids and sport.
  • Verify `assignClusterToWorkout()` is NOT called to override cluster assignment.
  4. *Clean-Room Regression Execution (`TST-SET-081.4`)*:
  • Execute targeted unit tests in `EditWorkoutClusteringTest`, `EditWorkoutClusterTest`, and `ThemeColorCentralizationAuditTest` with 100% pass rate.

### TST-SET-082: **Timestamped Zone Boundary Snapshots & Historical Workout Resolution Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-082`, `REQ-SET-001`
- **Component**: **AthleteMetricsDatabaseManager / AthleteMetricsRepository / WorkoutRepository / TelemetryMetricGraph / ZonesSettingsViewModel**
- **Jira**: `ATT-4844`, `ATT-5399`
- **Test Description**:
  1. *SQLite Schema Migration, Parity & Registry Contract Test (`TST-SET-082.1`, `AthleteMetricsRealSqliteMigrationTest.kt`)*:
  • Verify `AthleteMetricsDbHelper` upgrades from `DB_VERSION = 1` to `2` by creating the `zone_history` table and `idx_zone_history_type_time` index.
  • Verify `onCreate` vs incremental `onUpgrade` produce 100% identical schemas (Rule 64).
  • Verify `DatabaseSchemaRegistry.getMaxSupportedVersion("AthleteMetrics.db")` matches `AthleteMetricsDbHelper.DB_VERSION` (Rule 62).
  2. *Zone Snapshot CRUD, Monotonicity & Symmetric DTO Mapping Test (`TST-SET-082.2`, `AthleteMetricsZoneSnapshotTest.kt`)*:
  • Verify insertion, retrieval of effective snapshot at given timestamp, update, and deletion of snapshots for `HR_RUN`, `HR_BIKE`, and `PWR_BIKE`.
  • Verify validation rejects non-monotonic cutoffs ($Z_{i+1} \le Z_i$) and invalid boundary counts (must be 4 for HR, 6 for Power).
  • Verify single-row `fromCursor` and batch `fromCursorBatch` symmetric mapping (Rule 20).
  3. *Unidirectional SettingsDataStore Projection Test (`TST-SET-082.3`, `AthleteMetricsRepositorySyncTest.kt`)*:
  • Verify that inserting a new latest snapshot automatically updates `SettingsDataStore` zone preference keys.
  • Verify that deleting the latest snapshot rolls back `SettingsDataStore` to the next most recent historical snapshot.
  4. *Historical Workout Zone Distribution & Telemetry Graph Resolution Test (`TST-SET-082.4`, `WorkoutRepositoryHistoricalZoneTest.kt`)*:
  • Given historical workouts with different start times, verify `getHeartRateZoneDistribution` and `getPowerZoneDistribution` resolve against the snapshot valid at workout start time rather than current preferences.
  • Verify `TelemetryMetricGraph` and `MapDetailLayout` receive effective historical thresholds.
  5. *9-Language Localization & Format Specifier Parity Test (`TST-SET-082.5`, `TranslationParityTest.kt`)*:
  • Verify all zone history UI strings are present in all 9 supported locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with matching positional specifiers (`%1$s`).

### TST-SET-083: **External-Only Free Core Sensor Quota Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-083`
- **Component**: `SensorQuotaReconciliationManager.kt`, `DevicesDatabaseManager.java`, `DeviceDataRepository.kt`, `DeviceListViewModel.kt`, `ProFeatureManager.kt`
- **Jira**: `ATT-51`, `ATT-9931`
- **Test Description**:
1. Verify `MAX_FREE_EXTERNAL_PAIRED_DEVICES == 1` and `SensorQuotaReconciliationManager.isExternalProtocol` classifies strictly `Protocol.BLUETOOTH_LE` and `Protocol.ANT_PLUS` as external while excluding `Protocol.SMARTPHONE`, `Protocol.ALL`, and `null` (`SensorQuotaReconciliationManagerTest#testIsExternalProtocol_positiveAllowlist_TST_SET_083`, `DeviceDataRepositoryQuotaTest#testGetPairedExternalDevices_filtersStrictlyToPairedBleAndAntPlus_TST_SET_083`).
2. Verify `ProFeatureManager.isDevicePairingAllowed(0) == true` and `isDevicePairingAllowed(1) == false` on Free tier (`true` for all Pro/Pioneer tiers) (`ProFeatureManagerTest#testDevicePairingAllowedQuotaRules_TST_SET_083`).
3. Verify on Free tier with multiple internal smartphone sensors (`GPS`, `Google Fused`, `ATT_FUSED`, `Barometer`) paired, toggling internal sensors or pairing the 1st external BLE/ANT+ sensor (including combo `BIKE_SPEED_AND_CADENCE`) succeeds without interception; attempting a 2nd external sensor (even with 0 internal sensors paired indoors) is intercepted (`DeviceListViewModelQuotaTest#testInternalSmartphoneSensorsAndFirstExternalSensor_pairFreelyWithoutDialog_TST_SET_083`, `DeviceListViewModelQuotaTest#testInternalSensorToggle_neverIntercepted_evenWhenExternalQuotaFull_TST_SET_084`, `DeviceListViewModelQuotaTest#testQuotaInterception_emitsSwapOrUpgradeDialogEvent_onSecondExternalSensorEvenIndoors_TST_SET_084`).

### TST-SET-084: **External Sensor Swap-or-Upgrade & Downgrade Reconciliation Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-084`
- **Component**: `SensorQuotaReconciliationManager.kt`, `DeviceListViewModel.kt`, `ControlTrackingViewModel.kt`, `DeviceManager.java`, `ATrainingTrackerApp.kt`, `MainActivityWithNavigation.kt`, `SwapOrUpgradeDialog.kt`, `SwapOrUpgradeDialogContractTest.kt`, `KeepExternalSensorBottomSheet.kt`, `QuotaDialogsUiTest.kt`, `DeviceDataRepository.kt`
- **Jira**: `ATT-51`, `ATT-5399`, `ATT-5398`, `ATT-5469`, `ATT-5470`, `ATT-5490`, `ATT-5661`, `ATT-5657`, `ATT-9637`, `ATT-9931`
- **Test Description**:
1. Trigger pairing of a 2nd external BLE/ANT+ sensor in Free tier (with 0 or multiple internal sensors); verify `swapOrUpgradeDialogEvent` is emitted listing ONLY paired external sensors and never internal smartphone sensors (`DeviceListViewModelQuotaTest#testQuotaInterception_emitsSwapOrUpgradeDialogEvent_onSecondExternalSensorEvenIndoors_TST_SET_084`).
2. Verify `determineRecommendedUnpairDeviceId` filters strictly to external sensors and prioritizes disconnected first, oldest parsed `lastSeen` timestamp (`TST-DAT-044.3`) second, list order third (`SensorQuotaReconciliationManagerTest#testDetermineRecommendedUnpairDeviceId_externalOnlyAndLeastActiveFirst_TST_SET_084`, `SensorQuotaReconciliationManagerTest#testParseLastSeenTimestamp_underNonUtcTimezoneRanksUtcIsoStrictlyAboveOlderLegacyLocal_TST_DAT_044_3`).
3. Execute "Swap & Pair"; assert atomic swap and pre-swap multi-sensor external hardening (`executeSwapAndPair` invokes `reconcilePairedDevices(setOf(unpairDeviceId, candidateDeviceId))` strictly BEFORE `swapPairedDevice(unpairDeviceId, candidateDeviceId)` via `coVerifyOrder`, keeping `<= 1` external sensor while preserving all paired internal smartphone sensors) (`DeviceListViewModelQuotaTest#testExecuteSwapAndPair_invokesRepositorySwap_andClearsDialogEvent_TST_SET_084`, `DeviceListViewModelQuotaTest#testMultiSensorSwap_reconcilesExcessExternalStrictlyBeforeSwap_coVerifyOrder_TST_SET_084`).
4. Verify "Support Development" (*"Entwicklung unterstützen"*) button navigates to `NavRoutes.SUPPORTER` and eligibility-gated 30-day free trial hint (`REQ-SET-115.5`) renders strictly when eligible (`QuotaDialogsUiTest#swapOrUpgradeDialog_rendersExternalCandidateAndDispatchesSwap_behavioral_TST_SET_084_8`, `SupporterTrialUiTest`).
5. *Subscription Downgrade External-Only Reconciliation Test (`TST-SET-084.9`, `SensorQuotaReconciliationManagerTest.kt`)*: Verify `checkDowngradeReconciliation()` triggers iff `!isProActive() && !isTracking() && pairedExternalDevices.size > 1`; emits `KeepExternalSensorDialogEvent` listing ONLY external devices with `1` default keep ID (`testCheckDowngradeReconciliation_triggers_whenFreeTierAndPairedExternalGreaterThanOne_TST_SET_084_9`, `testCheckDowngradeReconciliation_doesNotTrigger_withManyInternalAndOneExternal_TST_SET_084_9`, `testCheckDowngradeReconciliation_suppressed_duringActiveTracking_TST_SET_084_9`, `testCheckDowngradeReconciliation_doesNotTrigger_whenProTierActive_TST_SET_084_9`, `testDetermineDefaultKeepDeviceIds_selectsSingleMostActiveExternalIgnoringInternal_TST_SET_084_9`).
6. *Non-Destructive External-Only Pruning Test*: Verify `DeviceDataRepository.reconcilePairedDevices(keepIds)` unpairs ONLY unselected external devices (`PAIRED = 0`), never unpairs `Protocol.SMARTPHONE` sensors, and preserves names, calibration, and equipment links (`DeviceDataRepositoryQuotaTest#testReconcilePairedDevices_neverUnpairsInternalSmartphoneSensors_TST_SET_084`, `SensorQuotaReconciliationManagerTest#testConfirmKeepExternalSensor_clampsToSingleId_andClearsEvent_TST_SET_084_9`, `SensorQuotaReconciliationManagerTest#testDismissKeepExternalSensor_reconcilesSingleDefaultId_toPreventBypass_TST_SET_084_9`).
7. *Pre-Tracking Quota Interception Test (`TST-SET-084.11`, `ControlTrackingViewModelQuotaTest.kt`)*: Verify start tracking / sensor search blocks and triggers reconciliation when `checkDowngradeReconciliation() == true` (`testOnStartTracking_suppressesBroadcast_whenReconciliationTriggered`, `testOnSearchClicked_suppressesSearch_whenReconciliationTriggered`).
8. *BANALService Free Quota Remote Clamping & Discovery Auto-Pairing Gate Test (`TST-SET-084.12`, `DeviceManagerQuotaClampingTest.kt`, `DeviceManagerDiscoveryTest.kt`)*: Verify Free-tier `startSearchForPairedDevices()`, `createPairedRemoteDevices()`, and remote `pairingChanged()` clamp remote BLE/ANT+ devices to `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1` (Pro unclamped), internal smartphone sensors remain unclamped, `REQ-SEN-020` first-sensor & Pro discovery auto-pairing insert `paired=true`, and 2nd-sensor Free discovery (`hasPairedRemoteDevices() == true`) inserts `paired=false` without calling `pairingChanged(id, true)` (`DeviceManagerQuotaClampingTest#testStartSearchForPairedDevices_clampsSearchQueueToOne_whenFreeTier_TST_SET_084_12`, `testStartSearchForPairedDevices_doesNotClampSearchQueue_whenProTier_TST_SET_084_12`, `testPairingChanged_clampsSecondRemoteDevice_whenFreeTier_TST_SET_084_12`, `DeviceManagerDiscoveryTest#testAntDiscovery_freeTierGatesSecondRemote_whileProTierAutoPairs_TST_SET_084_12`, `testBtDiscovery_freeTierWithExistingPairedRemote_insertsUnpairedWithoutBypass_TST_SET_084_12`).
9. *Rule 73 Stacked CTA Layout, Stress-Locale `de`/`pl` UI & 9-Locale Copy Parity (`TST-SET-084.8`, `TST-SET-084.13`, `SwapOrUpgradeDialogContractTest.kt`, `QuotaDialogsUiTest.kt`, `SupporterTrialUiTest.kt`, `TranslationParityTest.kt`)*: Verify all 10 quota strings across all 9 locales state 1 external sensor (`1/1`) with appreciative base-version copy, exact `%1$s` / `%1$d/%2$d` placeholders, and zero emojis (`SwapOrUpgradeDialogContractTest#testSwapAndKeepSensorsStrings_existAcrossAll9LocalesWithPlaceholderParity_TST_SET_084_13`, `testSwapAndKeepSensorsStrings_appreciativeExternalQuotaWordingGermanAndEnglish_TST_SET_084_13`, `QuotaDialogsUiTest#keepExternalSensorBottomSheet_singleSelectRadioAndCallbacks_behavioral_TST_SET_084_8`, `captureQuotaDialogsComparisonScreenshot_en_TST_SET_084_13`, `captureQuotaDialogsComparisonScreenshot_de_TST_SET_084_13`, `captureQuotaDialogsComparisonScreenshot_pl_TST_SET_084_13`).

### TST-SET-085: **Lifetime Pioneer Early Adopter Recognition Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-085`
- **Component**: `WorkoutSummariesDatabaseManager.java`, `SettingsDataStore.kt`, `ProFeatureManager.kt`, `WorkoutRepository.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `ATrainingTrackerApp.kt`, `DevicesTabbedScreen.kt`, `AppNavigationDrawer.kt`, `WorkoutSummariesDatabaseManagerPioneerTest.kt`, `ProFeatureManagerTest.kt`, `SupporterScreenLayoutUiTest.kt`, `SupporterTrialUiTest.kt`, `SupporterCopyContractTest.kt`
- **Test Description**:
1. Seed a workout on or before `2027-01-31 23:59:59`; verify `hasWorkoutBefore()` / `hasPioneerEarlyAdopterWorkout()` returns `true` and `isPioneerEarlyAdopter` is persisted as `true`.
2. Seed a workout on `2027-02-01 00:00:00` or later (or blank `TIME_START = ""`) with no prior workouts; verify `hasPioneerEarlyAdopterWorkout()` returns `false` and `isPioneerEarlyAdopter` remains `false`.
3. Verify Pioneer status grants `isProActive() == true` and permits unlimited external sensor pairing beyond Free Core (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`).
4. Verify Pioneer badge appears in UI and voluntary supporter upgrade is accessible.
5. Seed historical workouts across multiple years (e.g. 2018); verify `getEarliestWorkoutYear()` returns 2018; verify `PioneerStatusBanner` formats dynamic string `"Pioneer (Seit 2018)"` / `"Pioneer (Since 2018)"` alongside `ic_supporter_emblem_pioneer` without redundant `"★ "` prefix (`ATT-9858`). When no workouts exist, verify fallback to `"Pioneer"`.
6. *Real-SQLite Pioneer Cutoff & Blank-Timestamp Boundary Suite (`TST-SET-085.6`, `WorkoutSummariesDatabaseManagerPioneerTest.kt`, `ATT-6291`)*: Verify real Robolectric SQLite queries for `"2027-01-31 23:59:59"` (`true`), `"2027-02-01 00:00:00"` (`false`), empty DB (`false`), empty/whitespace `""`/`"   "` `TIME_START` (`false`), and `getEarliestWorkoutYear()` returning the valid earliest year even when a blank `TIME_START = ""` row coexists (and `null` on empty DB).
7. *Deterministic Clock-Injected Pre-Cutoff Window, Delayed Persistence & UI Alignment (`TST-SET-085.7`, `ProFeatureManagerTest.kt`, `SupporterScreenLayoutUiTest.kt`, `SupporterTrialUiTest.kt`, `ATT-10826`)*: Verify with injected `nowMillisProvider`: (a) before cutoff + `0` workouts -> `effectiveTier == PIONEER` from cold start (no `FREE` flash), `isPioneerActive == true`, `isPioneerEarlyAdopter` NOT persisted `true`, `PioneerStatusBanner` displays plain `"Pioneer"` and suppresses `"30 days free"` / `"30 Tage kostenlos"` trial badges; (b) before cutoff + 1st workout -> `isPioneerEarlyAdopter` persisted `true` and `pioneerSinceYear` cached; (c) after cutoff (`> 2027-01-31 23:59:59 UTC`) + `0` workouts -> `effectiveTier == FREE`, `isPioneerActive == false`, 1-sensor quota applies; (d) after cutoff + persisted `isPioneerEarlyAdopter == true` -> `effectiveTier == PIONEER`, `isPioneerActive == true`; (e) before cutoff + `FORCE_FREE` in debug -> `effectiveTier == FREE`, `isPioneerActive == false`; (f) before cutoff + active `SILVER` subscription -> `effectiveTier == SILVER`, reverting to `PIONEER` on expiry.
8. *Permanent vs. Temporary Pre-Cutoff Pioneer State & 9-Locale Banner Copy (`TST-SET-085.8`, `ProFeatureManagerTest.kt`, `SupporterScreenLayoutUiTest.kt`, `SupporterTrialUiTest.kt`, `SupporterCopyContractTest.kt`, `TranslationParityTest`, `ATT-10841`)*: Verify `ProFeatureManager` `hydratedIsPermanentPioneer` starts `null` on Frame 0 before hydration completes (zero wrong-copy flash), resolves to `false` when pre-cutoff with `0` workouts (`isPioneerActive == true`, `isPermanentPioneer == false`), resolves to `true` once workout-backed (`isPioneerEarlyAdopter == true` or `hasPioneerEarlyAdopterWorkout()`), and respects `FORCE_FREE` (`false`) / `FORCE_PIONEER` (`true`) in debug builds; verify `PioneerStatusBanner` renders `pioneer_pre_cutoff_body` (track >= 1 workout before `2027-01-31`) when `!isPermanentPioneer` and `pioneer_thank_you_body` unchanged when `isPermanentPioneer == true` across Light/Dark & `en`/`de` `360dp` without clipping or mid-word wrapping; verify 9-locale parity, zero emojis, zero `"ANT+"`, and localized `2027-01-31` date in `pioneer_pre_cutoff_body`.
- **Verification Evidence**: Verified (`ATT-10841`, `72/72 PASS` across 5 targeted suites): `ProFeatureManagerTest` (`19/19`), `SupporterScreenLayoutUiTest` (`23/23`), `SupporterTrialUiTest` (`6/6`), `SupporterCopyContractTest` (`12/12`), `TranslationParityTest` (`12/12`); 4 Robolectric `en`/`de` Light/Dark `360dp` + 1 live `emulator-5554` PNG verified via `read_file`, `CRASH_LOGCAT_COUNT=0`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10841/`.

### TST-SET-086: **Five-Tier Google Play Supporter Subscriptions Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-086`
- **Component**: `SupporterScreen.kt`, `SupporterComponents.kt`, `SupporterTier.kt`, `SupporterOfferSelector.kt`, `SupporterPurchaseProcessor.kt`, `SupporterBillingClient.kt`, `ProFeatureManager.kt`, `MainActivityWithNavigation.kt`, `AppNavigationDrawer.kt`, `SupporterOfferSelectorTest.kt`, `SupporterPurchaseProcessorTest.kt`, `SupporterBillingClientTest.kt`, `SupporterCopyContractTest.kt`, `SupporterPlanCardHierarchyTest.kt`, `SupporterScreenLayoutUiTest.kt`, `PlayStoreListingContractTest.kt`, `docs/store_presence/*.md`, `docs/guide/{en,de}/09-export-cloud-sync.md`
- **Jira**: `ATT-51`, `ATT-5371`, `ATT-5659`, `ATT-9637`, `ATT-9808`, `ATT-9858`, `ATT-6291`, `ATT-10018`, `ATT-10564`, `ATT-10684`, `ATT-10823`
- **Test Description**:
1. Verify `SupporterBasePlan.PRODUCT_ID == "att_suppoerter_sub"` (`ATT-6291`) and 5 base plan IDs in exact Silver-first order (`silver-yearly`, `gold-yearly`, `diamond-yearly`, `bronze-yearly`, `bronze-monthly`) mapped to correct `SupporterTier` enums and unchanged prices (`ATT-9637`).
2. Verify `silver-yearly` is visually highlighted as Recommended with optional badges arranged cleanly across full width inside a `FlowRow` below the inline `[30.dp Emblem + Title]` top header (`ATT-9637`, `ATT-9858`).
3. Verify `SupporterPlanCard` action buttons enforce `maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis` to guarantee single-line rendering without text wrapping (`Rule 38`).
4. Verify drawer header reflects active supporter tier and drawer contains Supporter destination.
5. Verify `HardwareVotingSection` and hardware acquisition promises are completely removed.
6. Verify `supporter_screen_subtitle` renders `100%` (single percent sign) across all locales and zero hardcoded user-facing strings in supporter UI components.
7. *Appreciative Wording, Factual Free Core Sensor Scope, Zero-Permanence Guard & Buzzword Elimination Audit (`TST-SET-086.7`, `SupporterCopyContractTest`, `PlayStoreListingContractTest`, `TranslationParityTest`, `ATT-10564`)*: Verify via `@Tst("TST-SET-086", "TST-SET-086.7")` (`testGermanAppreciativeCopyExactMatch`, `testEnglishAppreciativeCopyExactMatch`, `testSupporterCoreInvariantBodyClarifiesSmartphoneAndExternalSensorScopeAcrossAllNineLocales`, `testSupporterCoreInvariantBodyOmitsPermanentFreePromiseAcrossAllNineLocales`) and `PlayStoreListingContractTest` (`fullDescriptionsContainMandatoryV5Features` + zero-permanence Free Core check across all 9 `docs/store_presence/*.md`) that `supporter_core_invariant_body` across all 9 locales, all 9 Play Store listings, and `docs/guide/{en,de}/09-export-cloud-sync.md` explicitly state in factual present tense (*"are 100% free and ad-free"* / *"sind 100% kostenlos und werbefrei"*) that all smartphone sensors (`GPS`, `ATT-Fused`, barometer) + `1` external sensor (`BLE/ANT+`) + offline GPX/TCX/FIT export are 100% free and ad-free with zero permanent promises (`forever`, `dauerhaft`, `voor altijd`, `今後もずっと`, `pour toujours`, `siempre`, `per sempre`, `na zawsze`, `para sempre`), while Supporter unlocks unlimited external sensors and directly funds development, `pioneer_thank_you_body` remains untouched, with zero decorative emojis (`ATT-5400`) and zero forbidden buzzwords (`ATT-5659`, `ATT-9808`, `ATT-9858`).
8. *30-Day Free Trial Offer Selection, Base-Plan Fallback & Suppression (`TST-SET-086.8`, `SupporterOfferSelectorTest.kt`, `ATT-9637`, `ATT-6291`)*: Verify pure-JVM `SupporterOfferSelector.selectPreferredOffer(...)` detects finite single-cycle (`billingCycleCount == 1`) 0-price `P30D`/`P1M` free-trial phases with paid recurring renewal on yearly plans for Free non-Pioneer users (preferring `free-trial-30d` when multiple match), extracts unified `formattedRenewalPrice` & trial `offerToken`, rejects multi-cycle free offers (`billingCycleCount > 1`), paid intro discounts, all-zero offers, and `bronze-monthly`, suppresses trial eligibility for Pro (`BRONZE..DIAMOND`), Pioneer, Frame-0 `null` hydration (`Rule 82`), and empty/non-trial Play Billing offers (preferring `offerId == null` base plan and never returning a trial token), and passes live `ProductDetails` + `offerToken` for `att_suppoerter_sub` via PBL `9.1.0` `SupporterBillingClient.launchSubscriptionFlow` / injectable `handlePlanSelection`.
9. *Trophy Vault Card Removal & 100% Free Core Placement Above Plans (`TST-SET-086.9`, `SupporterScreenLayoutUiTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `emulator-5554`, `ATT-9808`)*: Verify via behavioral Robolectric Compose UI tests (`supporterScreenBody_enDark_omitsTrophyVaultAndPlacesFreeCoreAbovePlans_TST_SET_086_9`, `supporterScreenBody_deLight_pioneerInlineHeaderAndOptionAPlanCards_TST_SET_086_10`) and live `emulator-5554` scrolled screenshots (`de` Light & `en` Dark) that `SupporterScreen` completely omits the Trophy Vault / *Die Schatzkammer* card (and removes the 2 Supporter-only string keys with 9/9 parity in `strings_sporting_journey.xml`), renders `SupporterCorePromiseCard` strictly above the *"Pay what you want"* heading and first plan card (`coreCard.bottom <= plansHeader.top < firstPlan.top`), and exhibits zero wrapping defects or crashes.
10. *Unified Option A Inline Top-Header Icon Geometry, Star Prefix Removal & Multi-Theme/Stress-Locale Verification (`TST-SET-086.10`, `SupporterScreenLayoutUiTest.kt`, `SupporterCopyContractTest.kt`, `SupporterPlanCardHierarchyTest.kt`, `emulator-5554`, `ATT-9858`)*: Verify via `@Tst("TST-SET-086", "TST-SET-086.10")` (`supporterScreenBody_deLight_pioneerInlineHeaderAndOptionAPlanCards_TST_SET_086_10`, `supporterScreenBody_enAmoled_activeTierBannerAndOptionAPlanCards_TST_SET_086_10`, `supporterScreenBody_plLight130Pct_optionANoCrampingOrWrap_TST_SET_086_10`, `supporterScreenBody_deDark130Pct_optionAPioneerAndPlans_TST_SET_086_10`, `testPioneerBadgeLabelsOmitRedundantStarPrefixAcrossAllNineLocales`) and live `emulator-5554` DE Light & EN Dark captures (top + scrolled bottom) that `PioneerStatusBanner`, `ActiveTierBanner`, `SupporterCorePromiseCard`, and all 5 `SupporterPlanCard`s align on the unified Option A inline `[Icon + Title]` left spine with full-width body/details below (`icon.left == body/details.left`, `header.bottom <= body/details.top`, `details.right <= cta.left`), single-line CTAs with crisp AMOLED/Dark `Active` contrast, zero `"★ "` prefix across all 9 locales, and zero mid-word wrapping in `de-rDE-w360dp` and `pl` at `130%` font scale.
11. *Live Purchase Verification, 3-Day Acknowledgment, Cold-Start Cache, `WITHOUT_PRORATION` Switching, Silent Restoration & 9-Locale Billing Feedback (`TST-SET-086.11`, `SupporterPurchaseProcessorTest.kt`, `SupporterBillingClientTest.kt`, `SupporterPlanCardHierarchyTest.kt`, `SupporterCopyContractTest.kt`, `SupporterTrialUiTest.kt`, `TranslationParityTest.kt`, `ATT-6291`, `ATT-10823`)*: Verify pure-JVM `SupporterPurchaseProcessor` (`att_suppoerter_sub` filtering, `plan:<basePlanId>` encode/decode, `PURCHASED && !isSuspended`, `PENDING`/`isSuspended` rejection, cold-start fallback preserving paid tier when `lastKnownToken == null || matches`, highest-rank tie-break, same-plan `shouldAttachSubscriptionUpdate == false`, `selectReplacementMode(...)` returning `REPLACEMENT_MODE_WITHOUT_PRORATION` [`3`] and never `WITH_TIME_PRORATION` [`1`] for upgrades and downgrades/cadence switches); verify `SupporterBillingClient` (single-flight dual `pendingOfferRefresh`+`pendingPurchaseRefresh` drain, `launchSubscriptionFlow` in-app handling on `ITEM_ALREADY_OWNED`/`USER_CANCELED`/error with zero browser fallback, `WITHOUT_PRORATION` / non-`WITH_TIME_PRORATION` in `SubscriptionProductReplacementParams` for upgrade and downgrade/cadence switches, and `pendingLaunchedBasePlanId` cleanup, silent `refreshPurchases()` vs `onPurchasesUpdated(OK)`/`PENDING->PURCHASED` events on `extraBufferCapacity=8` `SharedFlow`, dual `inFlightAckTokens`+`acknowledgedTokens` dedup & failure retry, `"supporter_billing_cache"` cold-start persistence, Release vs Debug `hadPlayPurchase` empty-`OK` downgrade, offline cached-tier preservation, lazy `() -> SettingsDataStore`); verify Bronze sibling `"Switch"` + mismatched override guard, 9-locale parity & hygiene for the 4 `supporter_billing_*` strings, and `SupporterScreen` `SnackbarHost` feedback rendering.
12. *Mutually Exclusive Fuhrpark Primary Recommendation Highlight (`TST-SET-086.12`, `SupporterPlanCardHierarchyTest.kt`, `SupporterScreenLayoutUiTest.kt`, `emulator-5554`, `ATT-10018`)*: Verify exhaustively across all `(GarageLeague, SupporterTier)` pairs via `SupporterPlanCardHierarchyTest#testMutuallyExclusivePrimaryRecommendationHighlightAcrossAllLeaguesAndTiers` and `testRecommendationBadgeSuppressionLogic` that at most one plan resolves to `PlanCardHighlightTier.PRIMARY_RECOMMENDATION` (`gold-yearly` when `GOLD` & `rank < GOLD`, `diamond-yearly` when `DIAMOND` & `rank < DIAMOND`, `silver-yearly` when `NONE` & `rank < SILVER`, none otherwise); verify via behavioral Robolectric Compose UI tests (`supporterScreenBody_deLight_freeWithGoldGarage_promotesGoldAndSuppressesSilverRecommended_TST_SET_086_12`, `supporterScreenBody_deDark_freeWithDiamondGarage_promotesDiamondAndSuppressesSilverRecommended_TST_SET_086_12`, `supporterScreenBody_deLight_freeWithoutGarageMatch_preservesSilverRecommended_TST_SET_086_12`, `supporterScreenBody_goldWithGoldGarage_suppressesBothRecommendationBadges_TST_SET_086_12`) and live `emulator-5554` scrolled screenshots (`de` & `en`) that the promoted Fuhrpark card renders the full primary highlight (`1.5.dp primary` border, `primaryContainer @ 0.4f`, primary *Passend zu deinem Fuhrpark* / *Matches your garage* badge) while suppressing Silver's *Empfehlung* / *Recommended* badge and highlight, with `GarageLeagueDetector.queryGarageStats()` unchanged.
13. *Paired Non-PII Per-Install Obfuscated Account & Profile Identifiers & Reinstall Restore (`TST-SET-086.13`, `SupporterPurchaseProcessorTest.kt`, `SupporterBillingClientTest.kt`, `ATT-10684`)*: Verify pure-JVM `SupporterPurchaseProcessor` (`generateObfuscatedAccountId()` produces unique non-blank non-PII UUID v4 strings `<= 64` chars, `isValidObfuscatedAccountId()` rejects blank/`> 64`-char/PII-email/whitespace inputs, `buildBillingIdentifiers()` always pairs valid `obfuscatedAccountId` with `"plan:<basePlanId>"` `<= 64` chars, and `decodeBasePlanId()` resolves every base plan cleanly); verify `SupporterBillingClient` & `SharedPreferencesSupporterBillingCache` (`launchSubscriptionFlow` / `buildBillingFlowParams` always invokes both `.setObfuscatedAccountId(...)` and `.setObfuscatedProfileId("plan:<basePlanId>")` on `BillingFlowParams.Builder` across initial purchases and same-subscription switches, reuses the same persisted UUID across calls/restarts and across `clearActivePreservingHistory()`, persists off Main Thread without touching `SettingsDataStore` or executing on `isOpenSourceBuild`, and restores exact `SupporterTier` + `basePlanId` from `purchase.accountIdentifiers?.obfuscatedProfileId` after `pm clear`/reinstall even when the new install has a different `obfuscatedAccountId`).
- **Verification Evidence**: Verified (`ATT-10823`, Stage 5 Tier 1 `PlayDebug` `30/30` + `OpensourceDebug` `15/15`, `0` fail/err/skip; prior `ATT-10684` full suite `99/99`): `SupporterPurchaseProcessorTest#subscriptionUpdatePolicy_guardsSamePlanAndUsesWithoutProration` (`9/9` Play & `9/9` Opensource), `SupporterBillingClientTest#launchSubscriptionFlow_handlesItemAlreadyOwnedSamePlanGuardAndWithoutProrationSwitchInApp` + `SupporterBillingClientTest#testSupporterPurchaseProcessor_constantsMatchPlayBillingSdk_tstBld004_3` (`21/21` Play), `OpensourceFlavorIsolationTest` (`6/6` Opensource); evidence bundle `docs/engineering/test_evidence/tickets/ATT-10823/`.

### TST-SET-087: **Debug Supporter Tier Override & Pro Feature Manager Governance Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-087`
- **Component**: `ProFeatureManager.kt`, `DeveloperMenuScreen.kt`, `AppNavigationDrawer.kt`, `AdvancedTuningScreen.kt`, `SettingsDataStore.kt`
- **Test Description**:
1. In debug build, set `supporterTierOverride` to `BRONZE`, `SILVER`, `GOLD`, `DIAMOND`; verify `ProFeatureManager.effectiveTier` and `isProActive()` immediately reflect override.
2. Verify setting override to `NONE` falls back to Pioneer or Subscription status.
3. *Developer Menu Navigation & Release Isolation (`TST-SET-087.3`)*: Verify `DeveloperMenuScreen` is accessible in the navigation drawer via `R.id.drawer_developer_menu` inside `drawer__settings` directly below `R.id.drawer_advanced_tuning` (and absent from `drawer__info_support`) in debug builds (`BuildConfig.DEBUG == true`), and that the drawer item, route, and debug overrides are completely absent in release builds (`BuildConfig.DEBUG == false`).
4. *Clean AdvancedTuningScreen (`TST-SET-087.4`)*: Verify `AdvancedTuningScreen` contains zero developer or supporter tier override controls, having relocated them cleanly to `DeveloperMenuScreen`.

### TST-SET-088: **Supporter N+1 Garage Detector & Upgrade Prompts Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-088`
- **Component**: `GarageLeagueDetector.kt`, `GarageDetectorDialog.kt`, `GarageUpgradeNudgeDialog.kt`, `GarageUpgradeNudgeDialogContractTest.kt`, `TrainingApplication.java`, `StravaHelper.kt`, `StravaEquipmentSynchronizeThread.java`, `StravaDataPurgeManager.kt`, `DeviceListViewModel.kt`, `EquipmentViewModel.kt`, `SettingsDataStore.kt`, `SupporterDebugSection.kt`
- **Jira**: `ATT-5299`, `ATT-5400`, `ATT-5399`, `ATT-5468`, `ATT-5570`
- **Test Description**:
1. Verify `GarageLeagueDetector.evaluateLeague()` resolves to `DIAMOND` when bikes $\ge 4$, sensors $\ge 8$, or power meters $\ge 2$, taking precedence over Gold criteria.
2. Verify `GarageLeagueDetector.evaluateLeague()` resolves to `GOLD` when bikes $\ge 3$, shoes $\ge 4$, sensors $\ge 5$, or power meters $\ge 1$.
3. Verify counts below thresholds resolve to `NONE`.
4. Assert tier monotonicity: when effective tier is already `GOLD`, Gold League prompt is suppressed; when effective tier is `DIAMOND`, both Gold and Diamond prompts are suppressed.
5. Verify non-spam persistence: when `hasShownGoldGarageNudge` or `hasShownDiamondGarageNudge` is true, subsequent nudges for that league are suppressed.
6. Verify debug preview triggers in `SupporterDebugSection` render respective dialogs and reset button clears DataStore flags.
7. Verify 9-language localization audit (`ATT-5400`): all 4 `garage_detector_dialog_*` string resources across all 9 locales contain zero decorative inline Unicode emojis (`🚴‍♂️`, `💎`, `✨`, `😉`) while strictly preserving positional format specifiers (`%1$d`..`%5$s`).
8. *Rule 73 Stacked Button Layout Contract (`TST-SET-088.7`, `GarageUpgradeNudgeDialogContractTest.kt`)*: Verify `GarageUpgradeNudgeDialog` (and `GarageDetectorDialog`) renders primary 'Upgrade' `Button` stacked full-width in sheet content, and a single full-width 'Später / Weiter zum Training' `TextButton` in `actions`, eliminating broken 2–3 line button word wrapping on German and localized mobile screens.
9. *Strava Subscriber League Qualification & Ingestion (`TST-SET-088.1`, `ATT-5570`)*: Verify `GarageLeagueDetector.evaluateLeague()` resolves to `GOLD` when athlete is a Strava subscriber even with 0 hardware; resolves to `DIAMOND` when athlete has Gold hardware AND is a Strava subscriber; verify `StravaHelper.storeJSONData` and `StravaEquipmentSynchronizeThread.fillDbFromJsonObject` ingest `summit`/`premium`; verify `StravaDataPurgeManager` and `TrainingApplication.deleteStravaToken` reset subscriber status.
10. *Strava-Specific Dialog Copy & 9-Language Parity (`TST-SET-088.5`, `ATT-5570`)*: Verify `garage_detector_dialog_message_gold_strava` and `garage_detector_dialog_message_diamond_strava` are used when `isStravaSubscriber == true`, contain 0 emojis, retain all positional specifiers, and maintain 100% parity across all 9 locales.

### TST-LOC-001: **Monetization & Supporter 9-Language Localization Parity Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-083`, `REQ-SET-084`, `REQ-SET-085`, `REQ-SET-086`, `REQ-SET-087`, `REQ-SET-088`, `REQ-UI-445`, `REQ-UI-446`, `REQ-UI-455`, `REQ-UI-456`
- **Component**: `res/values*/strings.xml`, `TranslationParityTest.kt`
- **Test Description**:
1. Run `TranslationParityTest` verifying all 9 locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) have identical key sets and parameter specifiers for all new monetization strings.

### TST-SET-089: **Workout Cluster Merge & Similarity-Ranked Target Selection Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-089`
- **Component**: `WorkoutClusterComponents.kt`, `WorkoutClustersScreen.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterEngine.kt`, `WorkoutSummariesDatabaseManager.java`, `RoutesDatabaseManager.kt`, `WorkoutClusterMergeTest.kt`
- **Jira**: `ATT-5666`, `ATT-5824`
- **Test Description**:
  1. *Engine Mathematical & Database Reassignment Unit Tests (`TST-SET-089.1`, `WorkoutClusterMergeTest.kt`)*:
  • Create source cluster `A` ($N_A = 2$) and target cluster `B` ($N_B = 4$).
  • Execute `WorkoutClusterEngine.mergeClusters(A.id, B.id)`.
  • Verify all workouts previously assigned to `A` have `CLUSTER_ID == B.id`.
  • Verify `B`'s new centroid coordinates match the weighted average $\frac{\text{coord}_B \cdot 4 + \text{coord}_A \cdot 2}{6}$.
  • Verify `B`'s hit count is updated to 6.
  • Verify cluster `A` is deleted from `WorkoutClusterDatabaseManager`.
  2. *Similarity Ranking Candidate Selection Unit Tests (`TST-SET-089.2`, `WorkoutClustersViewModelTest.kt`)*:
  • Given source cluster `A`, verify candidate list excludes `A`, computes similarity scores via `scoreClusters`, and orders candidates ascending (lowest score = highest similarity at index 0).
  3. *Two-Step Transition State Independence Contract Test (`TST-SET-089.3`, `WorkoutClusterMergeDialogContractTest.kt`)*:
  • In `WorkoutClustersScreen`, verify selecting candidate cluster `B` in `WorkoutClusterSelectionDialog` transitions to merge confirmation dialog immediately on the first attempt even when `onDismiss` executes immediately upon selection.
  • Verify that dismissing the selection dialog (`onDismiss`) without selection resets state cleanly and does not open confirmation dialog.
  • Verify that confirming or dismissing the confirmation dialog resets `pendingMergePair` to `null`.
  4. *9-Language Localization & Positional Specifier Audit (`TST-SET-089.4`, `TranslationParityTest.kt`)*:
  • Verify `cluster_menu_merge`, `cluster_merge_dialog_title`, `cluster_merge_dialog_message` (`%1$s`, `%2$d`, `%3$s`), and `cluster_merge_action` exist across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero inline emojis (`ATT-5400`).
  5. *Clean-Room Targeted Regression Execution (`TST-SET-089.5`)*:
  • Execute targeted test suites (`com.atrainingtracker.trainingtracker.database.*`, `com.atrainingtracker.trainingtracker.ui.clusters.*`, `com.atrainingtracker.trainingtracker.localization.*`, `com.atrainingtracker.trainingtracker.build.*`) asserting 100% pass rate.

### TST-SET-095: **Known Locations Merge, Hybrid Geofence Geometry & Database Reconciliation Suite** [Verified]
- **Requirement(s)**: `REQ-SET-095`
- **Component**: `KnownLocationsScreen.kt`, `KnownLocationsViewModel.kt`, `KnownLocationsRepository.kt`, `KnownLocationsDatabaseManager.java`, `KnownLocationsGeometryMath.kt`, `KnownLocationsMergeTest.kt`
- **Jira**: `ATT-5889`
- **Test Description**:
  1. *Hybrid Geofence Geometry Mathematical Unit Tests (`TST-SET-095.1`, `KnownLocationsGeometryMathTest.kt`)*:
  • Given two unlocked, non-home locations $S$ and $T$ with $r_S = 200\text{ m}$, $r_T = 200\text{ m}$ at distance $d = 200\text{ m}$, verify center moves to midpoint and radius equals $300\text{ m}$.
  • Given enclosing circles ($d + r_S \le r_T$), verify larger circle is adopted without center drift.
  • Given target $T$ with `isHome == true` or `isLocked == true`, verify target center remains pinned and radius expands to $\max(r_T, \lceil d + r_S \rceil)$.
  2. *Database Transaction & Reconciliation Unit Tests (`TST-SET-095.2`, `KnownLocationsDatabaseManagerTest.kt`)*:
  • Given location $S$ and target $T$ in `StartLocation2Altitude.db`, execute `mergeLocations(sourceId, targetId)`.
  • Verify atomic update of $T$ with new coordinates, radius, consolidated `isHome`, and altitude precedence.
  • Verify $S$ is deleted from SQLite.
  • Verify `reconcileHitCountsWithWorkoutSummaries` correctly tallies workout starts within merged geofence without double-counting.
  3. *Candidate Filtering & Sorting ViewModel Unit Tests (`TST-SET-095.3`, `KnownLocationsViewModelTest.kt`)*:
  • Given source $S$, verify `getCandidateLocationsForMerge(S)` filters out $S$, excludes locations with $d > 2\,000\text{ m}$, and sorts remaining candidates ascending by raw numeric distance primitive (`ATT-3324`).
  • Verify empty list is returned when no candidates exist within $2\,000\text{ m}$.
  4. *Two-Step Merge Dialog UI Contract Tests (`TST-SET-095.4`, `KnownLocationsMergeDialogContractTest.kt`)*:
  • Verify context menu item *"Mit anderem Ort zusammenführen…"* triggers candidate picker dialog.
  • Verify candidate selection opens confirmation dialog with radius preview and pinned target notice.
  • Verify confirming merge calls `viewModel.mergeLocations(source, target)` and clears dialog state.
  • Verify cancelling either dialog resets merge state cleanly.
  5. *9-Language Localization & Positional Specifier Audit (`TST-SET-095.5`, `TranslationParityTest.kt`)*:
  • Verify `known_locations_menu_merge`, `known_locations_merge_select_target_title`, `known_locations_merge_distance_away` (`%1$s`), `known_locations_merge_no_candidates`, `known_locations_merge_dialog_title`, `known_locations_merge_dialog_message` (`%1$s`, `%2$s`, `%3$s`), `known_locations_merge_pinned_notice` (`%1$s`), and `known_locations_merge_action` exist across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero inline emojis (`ATT-5400`).

### TST-SET-096: **Workout Cluster Split & Sub-Corridor Detection Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-096`
- **Component**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterSplitSheet.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterCorridorDetector.kt`, `WorkoutClusterSplitTest.kt`
- **Jira**: `ATT-5900`
- **Test Description**:
  1. *Sub-Corridor Detection Algorithm Unit Tests (`TST-SET-096.1`, `WorkoutClusterCorridorDetectorTest.kt`)*:
  • Verify polyline station sampling at fractional distances 15%, 30%, 50%, 70%, 85%.
  • Verify pairwise corridor deviation metric correctly separates two parallel corridors diverging by > 500 m while grouping nearly identical tracks.
  • Verify threshold sensitivity modulation: tighter threshold (250 m) produces finer sub-groups; wider threshold (1500 m) merges into fewer groups.
  • Verify that identical tracks yield a deviation distance of 0.0 m.
  2. *Transactional Database Split & Centroid Reconciliation Unit Tests (`TST-SET-096.2`, `WorkoutClusterSplitTest.kt`)*:
  • Given cluster with 10 member workouts (6 on Corridor A, 4 on Corridor B), execute split for Corridor B.
  • Verify new `WorkoutCluster` created with `hitCount == 4`, centroid matching Corridor B member workouts, and correct spatial bounds.
  • Verify original cluster updated with `hitCount == 6` and centroid matching Corridor A member workouts.
  • Verify all 4 Corridor B workouts in `WorkoutSummaries` have `CLUSTER_ID == newClusterId`.
  • Verify member workouts renamed according to new cluster name when `renameWorkouts == true`.
  • Verify `WorkoutClusterStats` recalculated for both original and new clusters.
  3. *UI & Interaction Contract Tests (`TST-SET-096.3`, `WorkoutClusterSplitDialogContractTest.kt`)*:
  • In `WorkoutClusterHeatmapScreen`, verify `CallSplit` button appears in header when `hitCount >= 2` and is hidden when `hitCount < 2`.
  • Verify clicking `CallSplit` opens `WorkoutClusterSplitSheet`.
  • Verify slider adjustment updates detected variant groups and associated map polyline colors.
  • Verify variant checkbox toggling and editable cluster name field pre-filled with unique candidate name.
  • Verify confirm button disabled when no secondary variant is selected or when only 1 group is detected.
  4. *9-Language Localization & Positional Specifier Audit (`TST-SET-096.4`, `TranslationParityTest.kt`)*:
  • Verify `cluster_split_action`, `cluster_split_dialog_title`, `cluster_split_corridor_threshold` (`%1$s`), `cluster_split_no_variants`, `cluster_split_primary_label` (`%1$d`, `%2$s`), `cluster_split_variant_label` (`%1$d`, `%2$d`, `%3$s`), `cluster_split_rename_workouts`, and `cluster_split_action_confirm` exist across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero inline emojis (`ATT-5400`).
  5. *Clean-Room Targeted Regression Execution (`TST-SET-096.5`)*:
  • Execute targeted test suites (`com.atrainingtracker.trainingtracker.database.*`, `com.atrainingtracker.trainingtracker.ui.clusters.*`, `com.atrainingtracker.trainingtracker.localization.*`, `com.atrainingtracker.trainingtracker.build.*`) asserting 100% pass rate.

### TST-SET-097: **Point-to-Point Route Corridor Discrimination & Bipolar Product Apex Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-097`
- **Component**: `WorkoutClusterEngine.kt`, `PostWorkoutFinalizer.kt`, `EditWorkoutViewModel.kt`, `WorkoutClusterRepository.kt`, `StreamSummaryCalculator.kt`, `TrackerService.java`, `WorkoutClusterCorridorDetector.kt`, `WorkoutRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `MapScreenWithTrack.kt`
- **Jira**: `ATT-5899`, `ATT-6686`, `ATT-7315`, `ATT-9790`
- **Test Description**:
  1. *Bipolar Product Apex Calculation Unit Tests (`TST-SET-097.1`, `WorkoutClusterPointToPointApexTest.kt`)*:
  • Verify that for an A -> B route with lateral deflection (e.g. northern arc between Sindelfingen and Schönaich), the apex is located at the point of maximum $d(\text{start}, P) \times d(P, \text{end})$, separated from `end` by > 1.5 km.
  • Verify that for straight A -> B lines, the apex falls on the exact midpoint ($D/2$) and eliminates endpoint overshoot degeneracy.
  • Verify that for routes with longitudinal overshoots (e.g. Bike2Work #2063 telemetry), the overshoot points yield near-zero products and are never selected.
  • Verify that for closed loops ($d(\text{start}, \text{end}) < 150\text{ m}$), apex coordinates are 100% identical to legacy `findApexFromPoints(start, points, null)`.
  2. *Parallel Corridor Scoring & Discrimination Tests (`TST-SET-097.2`, `WorkoutClusterCorridorScoringTest.kt`)*:
  • Given two clusters sharing identical start (Sindelfingen) and end (Schönaich) coordinates with similar distance (~9.4 km) but separated laterally by 1.5 km (forest corridor vs. city corridor).
  • When a new workout matching the forest corridor is evaluated by `scoreClusters()`, verify that the forest cluster achieves a significantly lower similarity cost and is suggested over the city corridor cluster.
  • When a new workout matching the city corridor is evaluated, verify that the city cluster is suggested.
  3. *TrackerService Integration & Persistence Audit (`TST-SET-097.3`)*:
  • Verify that session finalization in `TrackerService` passes `endPos` into `findApexFromPoints()` and persists non-degenerate apex coordinates into `WorkoutSummaries`.
  4. *Differentiated Map Marker Labeling Test (`TST-SET-097.5`, `WorkoutClusterPointToPointApexTest.kt`)*:
  • Verify that `WorkoutCluster.isPointToPoint` and `WorkoutData.isPointToPoint` evaluate to `true` when $d(\text{start}, \text{end}) \ge 150\text{ m}$ and `false` when $d(\text{start}, \text{end}) < 150\text{ m}$.
  • Verify that `WorkoutRepository.getMapMarkerList()` assigns `R.string.route_apex` ("Scheitelpunkt" / "Apex") for point-to-point workouts and `R.string.max_line_distance` ("weiteste Entfernung" / "furthest away") for closed-loop workouts.
  • Verify that `TranslationParityTest` passes across all 9 localized languages for string resource `route_apex`.
  5. *Clean-Room Targeted Regression Execution (`TST-SET-097.4`)*:
  • Run targeted unit tests (`com.atrainingtracker.trainingtracker.clusters.*`, `com.atrainingtracker.trainingtracker.database.WorkoutCluster*`, `com.atrainingtracker.trainingtracker.ui.clusters.*`) ensuring zero regressions.
  6. *Caller Polyline & Configured Score Threshold Wiring (`TST-SET-097.6`, `ATT-9790`)*:
  • Verify `PostWorkoutFinalizer` passes `liveSession.sampledLatLngs` (falling back to decoded `repository.getWorkoutPolyline(workoutId)`) as `workoutPolyline` and `TrainingApplication.getClusterScoreThreshold().toDouble()` as `scoreThreshold` into `suggestCluster()`, discriminating ~185 m mid-route detours sharing start/end/apex.
  • Verify `EditWorkoutViewModel.fetchClusterSuggestions()`, `WorkoutClusterRepository.getCandidateClustersForWorkout()`, and `WorkoutClusterEngine.learnFromWorkout()` / `migrateHistory()` forward decoded `workoutPolyline` coordinates for corridor discrimination while safely returning `null` for blank/malformed polylines.
  - **Verification Evidence**: Verified (`ATT-9790`, SHA `87e54551`, `auto_gate.py` `630/630` PASS across `98` JUnit XML suites + `185/185` PASS across 19 targeted suites): `PostWorkoutFinalizerTest.kt` (`finalizeLiveSession_discriminatesDetourViaPolylineAndPersistedFallback_TST_SET_097`, `finalizeLiveSession_respectsConfiguredClusterScoreThreshold_TST_SET_097`), `EditWorkoutClusteringTest.kt` (`fetchClusterSuggestions_decodesWorkoutPolylineToDiscriminateMidRouteDetour_TST_SET_097`), `TrackOnMapClusterActionViewModelTest.kt` (`getCandidateClustersForWorkout_forwardsDecodedPolylineToClusterScoring_TST_SET_097`), and `WorkoutClusterEngineTest.kt` (`learnFromWorkout_withoutOverride_discriminatesMidRouteDetourViaPolyline_TST_SET_097`, `migrateHistory_forwardsDecodedWorkoutPolylineToSuggestCluster_TST_SET_097`).

### TST-SET-098: **Equipment Lookup Normalization, Strava Ingestion & Deduplication Reconciliation Suite** [Verified]
- **Requirement(s)**: `REQ-SET-098`, `REQ-SET-002`
- **Component**: `EquipmentDbHelper.java`, `StravaBulkExportImporter.kt`, `StravaEquipmentSynchronizeThread.java`, `WorkoutSummariesDatabaseManager.java`, `SportTypeEquipmentLinkManager.kt`
- **Jira**: `ATT-6215`
- **Test Description**:
  1. *Case-Insensitive & Trimmed Lookup Unit Tests (`TST-SET-098.1`, `EquipmentDbHelperNormalizationTest.kt`)*:
  • Verify `getEquipmentId` matches `'Endurance'`, `'endurance '`, `' ENDURANCE '` to the same ID.
  • Verify `addOrUpdateStravaGear` matches existing gear regardless of case or whitespace and preserves existing user-customized `Name`.
  2. *Strava Bulk Import Gear Ingestion Audit (`TST-SET-098.2`, `StravaBulkExportImporterGearTest.kt`)*:
  • Verify importing `bikes.csv` and `shoes.csv` leaves `StravaId` as `null` and populates `StravaName`.
  • Verify subsequent Strava API sync successfully matches and enriches the bulk-imported items without creating duplicates.
  3. *Strava Equipment Synchronize Thread Contract Tests (`TST-SET-098.3`, `StravaEquipmentSyncTest.kt`)*:
  • Verify that syncing remote gear with trailing whitespace or lowercase characters links to existing uppercase local equipment without overwriting `Name`.
  4. *Real SQLite Deduplication & Cascade Reconciliation Migration Tests (`TST-SET-098.4`, `EquipmentDeduplicationMigrationTest.kt`)*:
  • Seed SQLite with duplicate bike/shoe rows (including name-polluted `StravaId`), linked sensors in `Links`, sport associations in `SportTypeLinks.db`, and workouts in `WorkoutSummaries.db`.
  • Execute migration/reconciliation.
  • Assert that surviving row retains capitalized name and valid Strava ID, workouts are repointed to surviving ID, links are consolidated without primary key errors, and duplicate rows are deleted.
  5. *Tier 1 Targeted Regression Suite (`TST-SET-098.5`)*:
  • Run targeted test suites (`com.atrainingtracker.trainingtracker.database.*`, `com.atrainingtracker.trainingtracker.migration.*`, `com.atrainingtracker.trainingtracker.onlinecommunities.strava.*`, `com.atrainingtracker.trainingtracker.build.*`) asserting 100% pass rate.

### TST-SET-099: **Paired BLE Peripheral Scan-Assisted Connection & Public/Random MAC Address Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-099`
- **Component**: `MyBTLEDevice.java`, `MyBTLEDeviceAddressAndSearchTest.kt`
- **Jira**: `ATT-6245`
- **Test Description**:
  1. *Public IEEE MAC (0xC0..0xFC OUI) Scan Discovery & Connection Unit Test (`TST-SET-099.1`, `MyBTLEDeviceAddressAndSearchTest.kt`)*:
  • Verify that a peripheral with Public IEEE MAC having OUI in `0xC0..0xFC` (e.g. `D0:C6:37:33:67:AA`) is discovered via scan assistance and connects via `result.getDevice().connectGatt(...)` during `State.SEARCHING`.
  2. *Random Static MAC Scan Discovery & Connection Unit Test (`TST-SET-099.2`, `MyBTLEDeviceAddressAndSearchTest.kt`)*:
  • Verify that a peripheral with Random Static MAC (e.g. `C6:CC:E3:F5:F0:37`) is discovered via scan assistance and connects via `result.getDevice().connectGatt(...)` during `State.SEARCHING`.
  3. *Active Speculative GATT Supersede & Stale Callback Guard Unit Test (`TST-SET-099.3`, `MyBTLEDeviceAddressAndSearchTest.kt`)*:
  • Verify that when `onScanResult()` fires with an existing non-null `mBluetoothGatt` handle, the prior GATT is closed and replaced with `result.getDevice().connectGatt(...)`.
  • Verify that `onConnectionStateChange` ignores callbacks from non-current GATT instances (`gatt != mBluetoothGatt`).
  4. *Scan Fallback Direct Connect Unit Test (`TST-SET-099.4`, `MyBTLEDeviceAddressAndSearchTest.kt`)*:
  • Verify that when scan assistance cannot be started (e.g. missing scan permission or null scanner), `startSearching()` falls back to direct `connectGatt(...)`.
  5. *Tier 1 Targeted BLE Regression Suite (`TST-SET-099.5`)*:
  • Run targeted test suites (`com.atrainingtracker.banalservice.devices.bluetooth_le.*`, `com.atrainingtracker.trainingtracker.build.*`) asserting 100% pass rate.

### TST-SET-100: **Health Connect Client Availability, Permission & Rationale UI Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-100`
- **Component**: `HealthConnectManager.kt`, `HealthConnectSettingsDialog.kt`, `HealthConnectRationaleSheet.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `AndroidManifest.xml`, `HealthConnectAvailabilityTest.kt`, `HealthConnectSettingsDialogTest.kt`, `MainActivityIntentLifecycleTest.kt`, `HealthConnectRationaleSheetTest.kt`
- **Jira**: `ATT-3052`, `ATT-6711`, `ATT-10167`, `ATT-10324`, `ATT-10860`
- **Status**: Verified
- **Verification Evidence**: Verified (`ATT-10860`, `134/134 PASS` across 17 targeted suites + `:app:detekt` `0` issues, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10860/`): `HealthConnectAvailabilityTest` (`4/4`, incl. `HealthConnectAvailabilityTest#testManifestPermissionsAndAliasDeclaration` [15 Health Connect permissions + `MORNING_CHECK_WRITE_PERMISSIONS`], `HealthConnectAvailabilityTest#testRequiredPermissionsCompleteness`, `HealthConnectAvailabilityTest#testPermissionInspectionContract`), `HealthConnectSettingsDialogTest` (`9/9`), `HealthConnectRationaleSheetTest` (`4/4`), `ArchitectureConformanceContractTest` (`16/16`), `TranslationParityTest` (`12/12`). Prior OS intent routing verified in `ATT-10167` (`MainActivityIntentLifecycleTest` `14/14`).
- **Test Description**:
  1. *SDK Status Contract Tests (`TST-SET-100.1`, `HealthConnectAvailabilityTest.kt`)*:
  • Verify `HealthConnectClient.getSdkStatus()` correctly routes `SDK_AVAILABLE`, `SDK_UNAVAILABLE`, and `SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED`.
  2. *Permission Contract & Non-Overlapping Manifest Alias Verification (`TST-SET-100.2`, `HealthConnectAvailabilityTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
  • Verify all 15 Health Connect permissions (`12 WRITE_*` incl. `WRITE_ELEVATION_GAINED`, `WRITE_STEPS`, `WRITE_HEART_RATE_VARIABILITY`, `WRITE_RESTING_HEART_RATE`, `WRITE_SLEEP` + `3 READ_*`: `READ_HEART_RATE_VARIABILITY`, `READ_RESTING_HEART_RATE`, `READ_SLEEP`) are declared in `AndroidManifest.xml` and match `REQUIRED_PERMISSIONS`, `MORNING_CHECK_WRITE_PERMISSIONS`, `HRV_READ_PERMISSIONS`, and `SLEEP_READ_PERMISSIONS`.
  • Verify `AndroidManifest.xml` retains 8 `<activity-alias>` entries total, `.trainingtracker.HealthConnectRationaleActivity` declares strictly `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` without `START_VIEW_PERMISSION_USAGE`, and `ViewPermissionUsageActivity` declares strictly `android.intent.action.VIEW_PERMISSION_USAGE` + `android.intent.category.HEALTH_PERMISSIONS` with `android.permission.START_VIEW_PERMISSION_USAGE`.
  3. *Tier 1 Targeted Unit Tests (`TST-SET-100.3`)*:
  • Run targeted test suites (`com.atrainingtracker.trainingtracker.cloud.healthconnect.*`, `com.atrainingtracker.trainingtracker.ui.settings.healthconnect.*`, `com.atrainingtracker.trainingtracker.activities.MainActivityIntentLifecycleTest`, `com.atrainingtracker.trainingtracker.build.*`) asserting 100% pass rate.
  4. *Cold/Warm Rationale Intent Routing & Behavioral Compose Sheet Tests (`TST-SET-100.4`, `MainActivityIntentLifecycleTest.kt`, `HealthConnectRationaleSheetTest.kt`)*:
  • Verify `MainActivityWithNavigation` handles `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` and `android.intent.action.VIEW_PERMISSION_USAGE` (strictly with category `android.intent.category.HEALTH_PERMISSIONS`) on both cold `onCreate` and warm `onNewIntent`, ignores `VIEW_PERMISSION_USAGE` lacking `HEALTH_PERMISSIONS` and normal `ACTION_MAIN`, consumes the handled rationale action, and preserves `showHealthConnectRationaleSheet` across `onSaveInstanceState`/recreation.
  • Render `HealthConnectRationaleSheet` via Robolectric `createComposeRule()` in EN and German (`de`, `360dp`) locales: verify write/read/Limited Use content renders, tapping `Open Privacy Policy` dispatches `Intent(ACTION_VIEW, url_privacy)` safely (no crash on `ActivityNotFoundException`), and tapping `Close` invokes `onDismiss`.
  5. *9-Locale Health Connect Rationale String Parity & Live Emulator Verification (`TST-SET-100.5`, `TranslationParityTest.kt`, `emulator-5554`)*:
  • Verify all rationale and trigger keys in `values*/strings_health_connect.xml` pass `TranslationParityTest` (`0` missing keys, `0` inline emojis).
  • Verify live on `emulator-5554` (`Navigation Drawer -> Synchronisation -> Health Connect -> Privacy & Data Usage -> HealthConnectRationaleSheet -> Close` in `en` + `de` stress locale) with `read_file` PNG visual inspection (Rule 8.5) and `0` crashes in `logcat`.
  6. *In-App Rationale Trigger & Stress-Locale Compose UI Verification (`TST-SET-100.6`, `HealthConnectSettingsDialogTest.kt`)*:
  • Render `HealthConnectSettingsDialog` via Robolectric `createComposeRule()` in both `SDK_AVAILABLE` and `SDK_UNAVAILABLE` states: verify the Privacy & Data Usage `OutlinedButton` (`health_connect_show_rationale_button`) is displayed with `>= 48.dp` height, tapping it invokes `onShowRationale` and opens `HealthConnectRationaleSheet` without unmounting `HealthConnectSettingsDialog`, and dismissing `HealthConnectRationaleSheet` returns cleanly with unsaved toggle state intact.
  • Verify single-line non-wrapping, zero clipping, and zero ellipsizing across all 9 locales (explicitly including `en`, `de`, `pl`) at `360.dp` width and `1.3x` font scale using `StressLocaleComposeTestHelper`.

### TST-SET-101: **Exercise Session & Telemetry Record Mapping Unit Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-101`
- **Component**: `HealthConnectRecordMapper.kt`, `HealthConnectRecordMapperTest.kt`, `HealthConnectManager.kt`
- **Jira**: `ATT-3052`, `ATT-6711`, `ATT-7668`
- **Status**: Verified
- **Test Description**:
  1. *Sport Type to Exercise Type Mapping Test (`TST-SET-101.1`)*:
  • Assert `BSportType.BIKE` -> `EXERCISE_TYPE_BIKING`, `BSportType.RUN` -> `EXERCISE_TYPE_RUNNING`, trainer -> `EXERCISE_TYPE_BIKING_STATIONARY`, treadmill -> `EXERCISE_TYPE_RUNNING_TREADMILL`, and unknown -> `EXERCISE_TYPE_OTHER_WORKOUT`.
  2. *Sensor Telemetry Series Transformation Tests (`TST-SET-101.2`)*:
  • Verify GPS track conversion to `ExerciseRoute` with correct timestamps and lat/lon/alt.
  • Verify HR samples converted to `HeartRateRecord.Sample` with valid bpm.
  • Verify power samples converted to `PowerRecord.Sample` with Watts.
  • Verify speed, distance, elevation gained, and calories series mapping.
  • Verify cadence samples converted to `CyclingPedalingCadenceRecord` (cycling) and `StepsCadenceRecord` (running).
  • Verify route permission gating: When `WRITE_EXERCISE_ROUTE` is not in granted permissions, `ExerciseSessionRecord` is constructed with `exerciseRoute = null` and no `SecurityException` is thrown.
  3. *Timestamp Boundary & Numerical Calorie Invariant Test (`TST-SET-101.3`)*:
  • Verify all sample timestamps fall strictly within `[session.startTime, session.endTime]`.
  • Verify `TotalCaloriesBurnedRecord` derives from numerical `WorkoutData.calories` without UI string parsing.
  4. *IPC Series Sample Chunking Test (`TST-SET-101.4`)*:
  • Verify series with >2,000 samples are partitioned into chunks containing $\le 2,000$ samples each.
  5. *Repository Layering Architecture Test (`TST-SET-101.5`)*:
  • Verify `HealthConnectRecordMapper` accesses samples via `WorkoutSamplesRepository`.
  6. *Route Timestamp Monotonicity & Boundary Test (`TST-SET-101.6`)*:
  • Verify multiple GPS sample rows with duplicate whole-second timestamps are deduplicated and strictly ascending (`sortedRoute[i].time < sortedRoute[i+1].time`), ensuring `ExerciseRoute` constructs without `IllegalArgumentException`.
  • Verify workouts with GPS points at or beyond `startTime + durationSec` extend `sessionRecord.endTime` so `maxRouteTime < sessionRecord.endTime` holds, preventing `ExerciseSessionRecord` time range violation (`ATT-7668`).

### TST-SET-102: **Trackless Indoor Workout Export Unit Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-102`
- **Component**: `HealthConnectRecordMapper.kt`, `HealthConnectManager.kt`, `HealthConnectRecordMapperTest.kt`
- **Jira**: `ATT-3052`
- **Status**: Verified
- **Test Description**:
  1. *Trackless Session Construction Test (`TST-SET-102.1`)*:
  • Verify `ExerciseSessionRecord` is built with `exerciseRoute = null` when workout contains no GPS fixes.
  2. *Non-Spatial Series Persistence Test (`TST-SET-102.2`)*:
  • Verify `PowerRecord`, `HeartRateRecord`, and `TotalCaloriesBurnedRecord` are mapped and exported without errors when route is null.
  3. *Null Safety & Boundary Guard Test (`TST-SET-102.3`)*:
  • Verify zero NPEs or illegal argument exceptions when processing workouts with missing or partial telemetry channels.

### TST-SET-103: **Health Connect Settings UI & Idempotent Sync Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-103`
- **Component**: `HealthConnectSettingsDialog.kt`, `HealthConnectManager.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `WorkoutHeader.kt`, `EditWorkoutScreen.kt`, `HealthConnectSyncTest.kt`, `strings_health_connect.xml`
- **Jira**: `ATT-3052`, `ATT-6712`, `ATT-6711`
- **Status**: Verified
- **Test Description**:
  1. *Settings Toggle State Persistence Test (`TST-SET-103.1`)*:
  • Verify toggle state binds to `TrainingApplication` / `SharedPreferences` preferences.
  2. *Client Record ID Determinism & Idempotency Test (`TST-SET-103.2`)*:
  • Verify `clientRecordId` generation is deterministic based on workout `fileBaseName` for sessions and sub-records.
  3. *9-Locale Translation Parity Verification (`TST-SET-103.3`)*:
  • Verify 100% parity across `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/` for all planned strings via `TranslationParityTest`.
  4. *Navigation Drawer Wiring & Route Mapping Test (`TST-SET-103.4`)*:
  • Verify `drawer_health_connect` exists in `ids.xml`, is configured in `AppNavigationDrawer.kt` under `prefsOnlineCommunities` with Last Sync timestamp, and maps to `SettingsBottomSheetType.HEALTH_CONNECT` in `NavRoutes.toBottomSheetType()`.
  5. *Manual Sync & Edit Workout Dialog Lifecycle Test (`TST-SET-103.5`)*:
  • Verify `WorkoutHeader.onSyncHealthConnect` is wired and invokes `HealthConnectManager.syncWorkout(context, workoutData, force = true)`.
  • Verify `HealthConnectManager.syncWorkout(..., force = true)` succeeds when global auto-sync is disabled.
  • Verify `EditWorkoutScreen` does not trigger sync on checkbox toggle, but executes sync upon Save when checked.

### TST-SET-153: **Opt-In Morning Check Health Connect Export (HRV, Resting HR & Sleep) Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-153`
- **Component**: `HealthConnectManager.kt`, `HealthConnectMorningCheckMapper.kt`, `HealthConnectMorningCheckExporter.kt`, `HealthConnectHrvImporter.kt`, `HrvReadinessRepository.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `HealthConnectSettingsDialog.kt`, `AndroidManifest.xml`, `strings_health_connect.xml`, `HealthConnectMorningCheckMapperTest.kt`, `HealthConnectMorningCheckExporterTest.kt`, `HealthConnectSettingsDialogTest.kt`, `HealthConnectHrvImporterTest.kt`, `HrvReadinessRepositoryTest.kt`, `MorningHrvSleepViewModelTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-10860`
- **Status**: Verified
- **Verification Evidence**: Verified (`ATT-10860`, `135/135 PASS` across 17 targeted suites + `:app:detekt` `0` issues, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10860/`): `HealthConnectMorningCheckMapperTest` (`4/4`: `HealthConnectMorningCheckMapperTest#buildRecords_mapsValidHrvAndRestingHrWithExactOffsetAndDeterministicIds_tstSet153_2`, `HealthConnectMorningCheckMapperTest#buildRecords_omitsInvalidOutOfRangeAndNonFiniteHrvAndRhrCleanly_tstSet153_2`, `HealthConnectMorningCheckMapperTest#buildRecords_mapsOvernightBedtimeWakeRolloverSameDayAndDstAccurately_tstSet153_3`, `HealthConnectMorningCheckMapperTest#buildRecords_handlesDurationOnlyEqualClockTimesInvalidTzDateAndReusableSnapshot_tstSet153_3`), `HealthConnectMorningCheckExporterTest` (`5/5`: `HealthConnectMorningCheckExporterTest#exportEntry_whenDisabled_emitsZeroHealthConnectCalls_tstSet153_4`, `HealthConnectMorningCheckExporterTest#exportEntry_partialGrantPublishesOnlyPermittedRecordsAndHandlesUnavailableOrErrors_tstSet153_4`, `HealthConnectMorningCheckExporterTest#exportEntry_onRepeatedEdit_usesIdenticalClientRecordIdAndStrictlyMonotonicVersion_tstSet153_5`, `HealthConnectMorningCheckExporterTest#exportEntryAsync_backToBackEditsWithDelayedFirstInsert_preservesFifoOrderAndStrictVersionMonotonicity_tstSet153_5`, `HealthConnectMorningCheckExporterTest#exportEntry_skipsHealthConnectOriginatedEntriesAndExternalSleepPrefill_tstSet153_6`), `HealthConnectSettingsDialogTest` (`9/9`, incl. `HealthConnectSettingsDialogTest#morningCheckExportSwitch_requestsPermissionsHandlesPartialGrantDenialAndSaveCancelConsistency_tstSet153_1`, `HealthConnectSettingsDialogTest#morningCheckPermissionsButton_allNineLocalesAt360dpAnd130PercentFontScale_singleLineZeroOverflow_tstSet153_1`, `HealthConnectSettingsDialogTest#healthConnectSettingsDialog_optionalVisualSnapshotCapture_enAndDe_tstSet153_1`), `HealthConnectHrvImporterTest` (`9/9`, incl. `HealthConnectHrvImporterTest#testImportHrvRange_ignoresOwnPackageOriginRecordsToPreventEchoLoop_tstSet153_6`), `HrvReadinessRepositoryTest` (`6/6`, incl. `HrvReadinessRepositoryTest#insertAndUpdateEntry_invokeOnEntryPersistedWithAssignedRowIdAndSleepExportFlag_tstSet153_4`), `MorningHrvSleepViewModelTest` (`9/9`, incl. `MorningHrvSleepViewModelTest#testExternalHealthConnectSleepPrefill_suppressesSleepExportUntilManualEdit_tstSet153_6`), `AthleteProfileViewModelHrvTest` (`18/18`), `TranslationParityTest` (`12/12`), `InterfaceSignatureDriftContractTest` (`3/3`), `SystemContextContractTest` (`7/7`), `ArchitectureConformanceContractTest` (`16/16`); EN Dark & DE Light `Rule 8.5` PNGs (`ATT-10860_health_connect_settings_{en,de}.png`, `720px`, `127 KB`) visually verified via `read_file`.
- **Test Description**:
  1. *Opt-In Settings Switch, Permission Request & 9-Locale Parity (`TST-SET-153.1`, `HealthConnectSettingsDialogTest.kt`, `TranslationParityTest.kt`)*:
  • Render `HealthConnectSettingsDialog` via Robolectric `createComposeRule()`: verify the Morning Check export switch defaults to OFF, requests `MORNING_CHECK_WRITE_PERMISSIONS` on enable, stays ON on full or partial (`>= 1`) grant, reverts to OFF when all 3 write permissions are denied, persists state on Save, and renders cleanly across all 9 locales at `360.dp`/`1.3x` font scale (`0` emojis, `TranslationParityTest` PASS).
  2. *HRV & Resting HR Record Mapping & Range Bounds (`TST-SET-153.2`, `HealthConnectMorningCheckMapperTest.kt`)*:
  • Verify valid `rmssdMs` (`1.0..200.0 ms`) maps to `HeartRateVariabilityRmssdRecord` and valid `restingHrBpm` (`1..300 bpm`) maps to `RestingHeartRateRecord` at exact `timestampMs` & `timezoneId` offset; verify `null`, `NaN`, `Infinity`, `< 1.0`, `> 200.0` RMSSD and `0`/`< 1`/`> 300` RHR are omitted cleanly without exceptions.
  3. *Sleep Session Mapping — Bedtime+Wake, Overnight Rollover, DST & Duration-Only (`TST-SET-153.3`, `HealthConnectMorningCheckMapperTest.kt`)*:
  • Verify bedtime > wake time (e.g. `23:15 -> 06:45`) rolls bedtime to `wakeDate.minusDays(1)` in `timezoneId` (including DST transition offsets); verify same-day sleep (`01:00 -> 07:30`), equal bedtime==wake guard (`startTime < endTime`), duration-only fallback (`end = timestampMs`, `start = end - durationMin`), and optional non-blank user notes.
  4. *Repository Async Trigger, Partial-Permission Filter & Error Resilience (`TST-SET-153.4`, `HealthConnectMorningCheckExporterTest.kt`, `HrvReadinessRepositoryTest.kt`)*:
  • Verify `HrvReadinessRepository.insertEntry` / `updateEntry` triggers off-main-thread export when enabled and emits zero Health Connect calls when disabled; verify partial permission grant (HRV + RHR granted, Sleep denied) publishes only HRV & RHR; verify `SDK_UNAVAILABLE` and client `RuntimeException`/`SecurityException` leave local SQLite persistence succeeded without crashing.
  5. *Deterministic `clientRecordId` & Strictly Monotonic `clientRecordVersion` Upserts (`TST-SET-153.5`, `HealthConnectMorningCheckExporterTest.kt`)*:
  • Verify saving and subsequently editing the same Morning Check entry produces identical deterministic `clientRecordId` per record type with strictly increasing `clientRecordVersion` (`v2 > v1`) across rapid same-ms edits and simulated restarts without duplicate IDs.
  6. *Bidirectional Echo-Loop Prevention & Live Emulator Verification (`TST-SET-153.6`, `HealthConnectMorningCheckExporterTest.kt`, `HealthConnectHrvImporterTest.kt`, `MorningHrvSleepViewModelTest.kt`, `emulator-5554`)*:
  • Verify entries with `HrvPosture.OVERNIGHT_WEARABLE` or `notes` starting with `"HealthConnect"` trigger zero Health Connect writes; verify unedited external Health Connect sleep prefill skips `SleepSessionRecord` export while still exporting HRV/RHR (and exports sleep once user edits sleep); verify `HealthConnectHrvImporter` ignores records whose `dataOrigin.packageName == context.packageName`; verify live `HealthConnectSettingsDialog` EN + DE Light/Dark on `emulator-5554` (`Rule 8.5` PNG inspection, `0` crashes).

### TST-SET-104: **Move Workout Dialog Unassignment and State Synchronization** [Verified]
- **Requirement(s)**: `REQ-SET-059`
- **Component**: `WorkoutClusterComponents.kt`, `WorkoutClustersViewModel.kt`, `WorkoutRepository.kt`, `WorkoutClustersScreen.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Jira**: `ATT-7754`
- **Status**: Verified
- **Test Description**:
  1. *Selection Dialog Unassign Action Test (`TST-SET-104.1`)*:
  • Verify `WorkoutClusterSelectionDialog` renders "Keiner Route zuordnen" when `onUnassign` is non-null.
  • Verify clicking unassign card triggers `onUnassign()` and `onDismiss()`.
  2. *ViewModel Unassign and Flow Refresh Test (`TST-SET-104.2`)*:
  • Verify `WorkoutClustersViewModel.unassignWorkout` calls `WorkoutRepository.unassignClusterFromWorkout` and `refreshClusters()`.
  • Verify `_clusterWorkouts` and `_unclusteredWorkouts` are updated.
  3. *Repository Refresh Integration Test (`TST-SET-104.3`)*:
  • Verify `WorkoutRepository.unassignClusterFromWorkout` calls `WorkoutClusterRepository.refreshClusters()`.
  4. *9-Locale Translation Parity Verification (`TST-SET-104.4`)*:
  • Verify `cluster_naming__leave_unclustered` and `cluster_naming__create_new` parity across all 9 locales.
  5. *Inspected Workout Reactive Update Test (`TST-SET-104.5`)*:
  • Verify `inspectedWorkout` in `WorkoutClustersScreen` updates when cluster assignment changes or upon return from editing.

### TST-SET-105: **Workout Name Synchronization & Manual Sovereignty on Route Cluster Change** [Verified]
- **Requirement(s)**: `REQ-SET-059`
- **Component**: `EditWorkoutViewModel.kt`, `EditWorkoutClusterNamingHelper.kt`, `EditWorkoutScreen.kt`, `WorkoutRepository.kt`, `WorkoutClusterEngine.kt`
- **Jira**: `ATT-7667`, `ATT-10915`
- **Target Release**: `V5.0.0`
- **Status**: Verified
- **Test Description**:
  1. *Non-Customized Cluster Selection Adoption (`TST-SET-105.1`)*:
  • With `userManuallyChangedWorkoutName == false`, verify `applyClusterIdentity(cluster)` updates `workoutName` to the cluster-formatted name, keeps `userManuallyChangedWorkoutName == false`, and adopts repository reload emissions.
  2. *Manual Name Sovereignty on Existing Cluster Selection (`TST-SET-105.2`)*:
  • After `updateWorkoutName("Einkaufstour Heiligabend")` (`userManuallyChangedWorkoutName == true`), verify `applyClusterIdentity(cluster)` updates `clusterId`/`clusterName`, keeps `workoutName == "Einkaufstour Heiligabend"` and `userManuallyChangedWorkoutName == true`, passes `customWorkoutName = "Einkaufstour Heiligabend"` to `repository.assignClusterToWorkout`, and survives SQLite/repository reload.
  3. *Manual Name Sovereignty on "Offen" (`TST-SET-105.3`)*:
  • After `updateWorkoutName("Einkaufstour Heiligabend")`, verify `unassignCluster()` sets `clusterId = -1L`, `clusterName = null`, preserves `workoutName == "Einkaufstour Heiligabend"` and `userManuallyChangedWorkoutName == true`, and saves cleanly to SQLite.
  4. *Off-Main-Thread Lieblingsorte Fallback & FileBaseName Fallback on "Offen" (`TST-SET-105.4`)*:
  • With `userManuallyChangedWorkoutName == false` and auto-assigned `"Hausrunde #12"` (`clusterName = "Hausrunde"`), verify `unassignCluster()` resolves *Lieblingsorte* auto-name off Main thread via `KnownLocationsRepository` + `WorkoutAutoNamingHelper.generateWorkoutName` (or `fileBaseName` when unrecognized), protects against stale `initialWorkoutLoaded` reload emissions, and cancels/ignores stale IO results if the athlete types or selects a cluster concurrently.
  5. *Distinct Persisted Custom Name Preservation on "Offen" (`TST-SET-105.5`)*:
  • With `userManuallyChangedWorkoutName == false` and previously saved distinct custom `workoutName = "Weihnachtseinkauf"` (`clusterName = "Hausrunde"`), verify `unassignCluster()` clears cluster fields while preserving `"Weihnachtseinkauf"` across UI state and background reload emissions.
- **Verification Evidence**: Verified (`ATT-10915`, `80/80 PASS` across 8 targeted suites): `EditWorkoutViewModelTest#testApplyClusterIdentity_whenNotManuallyEdited_updatesWorkoutName_TST_SET_105_1`, `EditWorkoutViewModelTest#testRepositoryEmission_whenManualFlagFalse_preservesNewClusterName`, `EditWorkoutViewModelTest#testApplyClusterIdentity_whenManuallyEdited_preservesCustomNameAndSurvivesReload_TST_SET_105_2`, `EditWorkoutViewModelTest#testUnassignCluster_whenManuallyEdited_preservesCustomNameAndManualFlag_TST_SET_105_3`, `EditWorkoutViewModelTest#testUnassignCluster_autoNamedWorkout_resolvesLieblingsorteOffMainAndFallsBackToFileBaseName_TST_SET_105_4`, `EditWorkoutViewModelTest#testUnassignCluster_concurrentUserEditCancelsInFlightLieblingsorteLookup_TST_SET_105_4`, `EditWorkoutViewModelTest#testUnassignCluster_previouslySavedDistinctCustomName_isPreserved_TST_SET_105_5`, `EditWorkoutNewClusterSyncTest#editWorkoutScreen_customNamePreservedAcrossOffen_capturesBeforeAfterPng_TST_SET_105_3`, `EditWorkoutClusteringTest` (`10/10`), `WorkoutRepositoryExtremaAndClusterTest` (`5/5`), `EditWorkoutClusterTest` (`13/13`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`).

### TST-SET-106: **Polar H10 Internal RR Recording & GATT Arbitration Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-104`
- **Component**: `PolarH10OfflineController.kt`, `DevicesDatabaseManager.java`, `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`, `TrackerService.java`
- **Jira**: `ATT-7762`
- **Status**: Verified
- **Test Description**:
  1. *PolarH10OfflineController Arming & Clock Sync Lifecycle Test (`TST-SET-106.1`)*:
  • Verify that starting internal recording invokes clock synchronization (`setLocalTime`), removes stale exercise slots, and triggers `startRecording(SampleType.RR)`.
  • Verify that subsequent calls during an active workout session are ignored (fringe-flap invariant).
  2. *GATT Arbitration & Connection Hand-off Test (`TST-SET-106.2`)*:
  • Verify clean GATT arbitration between standard 0x180D BLE streaming in `BTLEHeartRateDevice` and Polar BLE SDK PFTP operations without GATT collision or resource deadlock.
  3. *Android 8–12 Compatibility & Runtime API Guard Test (`TST-SET-106.3`)*:
  • Verify that on devices with `Build.VERSION.SDK_INT < 33`, Polar BLE SDK classes are not invoked, and standard BLE heart rate acquisition functions without runtime crashes.
  4. *DevicesDbHelper Version 13 Migration Parity Test (`TST-SET-106.4`)*:
  • Verify that upgrading a database from `DB_VERSION = 12` to `13` adds column `polarH10OfflineRecording` with `DEFAULT 1`.
  • Verify that a fresh database initialized via `onCreate()` contains the identical table schema, column types, and constraints as an upgraded database.
  5. *EditDeviceDialog & ViewModel Toggle Integration Test (`TST-SET-106.5`)*:
  • Verify that the "Polar H10 Backup Recording" switch is displayed strictly for devices of type `HRM` matching Polar H10 identifiers.
  • Verify that toggling the switch updates `EditDeviceViewModel` state and persists changes to `DevicesDatabaseManager`.
  6. *9-Language Localization Parity Audit (`TST-SET-106.6`)*:
  • Verify 100% presence and parity for all Polar H10 backup recording strings across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

### TST-SET-107: **Polar H10 Offline HR/RR Workout Stop Backfill & Export Gating Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-105`
- **Component**: `PolarH10OfflineController.kt`, `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutRrDatabaseManager.kt`, `HrvPostWorkoutRecomputer.kt`, `ExportManager.java`
- **Jira**: `ATT-7918`
- **Status**: Verified (ATT-7918)
- **Test Description**:
  1. *Zero-Gap Fast Path Evaluation Test (`TST-SET-107.1`)*:
  • Verify that when live BLE 0x180D telemetry has zero missing seconds and zero `ARTIFACT_GAP` entries, `PolarH10OfflineController.stopAndBackfillWorkout()` stops and removes the H10 exercise without executing a multi-second PFTP sample download.
  2. *Stop & Fetch Backfill Integration Test (`TST-SET-107.2`)*:
  • Verify that when gaps exist, `PolarH10OfflineController` pauses `MyBTLEDevice` GATT, fetches stored RR intervals via `fetchExercise()`, anchors them to start time, reconstructs 1-Hz HR samples (`round(60000.0 / rrMs)`), and patches missing seconds in `WorkoutSamples.db` and beats in `WorkoutRr.db` idempotently.
  3. *Post-Backfill Recomputation & Slot Cleanup Test (`TST-SET-107.3`)*:
  • Verify that `HrvPostWorkoutRecomputer.recomputeWorkoutBlocking()` updates `WorkoutSummaries.db` extrema upon successful backfill, and `removeExercise()` on the H10 is invoked strictly after SQLite commit.
  4. *Export Pipeline Gating Test (`TST-SET-107.4`)*:
  • Verify that `ExportManager.workoutFinished()` and automated file/cloud exports are deferred in `TrackerService.endWorkout()` until backfill completes, ensuring exported files contain complete HR/HRV data.
  5. *Bounded Timeout Fallback Test (`TST-SET-107.5`)*:
  • Verify that a 30-second bounded timeout gracefully terminates the backfill attempt, resumes GATT, and releases downstream exports with partial live data if the strap is powered off or unreachable.
  6. *9-Language Localization Audit (`TST-SET-107.6`)*:
  • Verify 100% presence and parity for all Polar H10 sync notification strings across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

### TST-SET-108: **Polar H10 Aftermath Retry Sync Banner Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-106`
- **Component**: `WorkoutSummariesDatabaseManager.java`, `PolarH10OfflineController.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `TrackOnMapScreen.kt`, `PolarH10RetrySyncBanner.kt`, `WorkoutRepository.kt`, `ExportManager.java`
- **Jira**: `ATT-7919`
- **Status**: Verified (ATT-7919)
- **Test Description**:
  1. *Stop-Time Fallback & Pending Metadata Persistence (`TST-SET-108.1`)*:
  • Verify that when `PolarH10OfflineController.stopAndBackfillWorkout()` times out or fails, `TrackerService` records `polarSyncPending = 1` and exercise metadata in `WorkoutSummaries.db` without crashing or blocking finalization.
  2. *Database v31 Migration & Parity Test (`TST-SET-108.2`)*:
  • Verify that upgrading `WorkoutSummaries.db` from v30 to v31 adds pending sync columns with `DEFAULT 0` for `polarSyncPending`, matching fresh `onCreate()` schema.
  3. *M3 Aftermath Retry Banner Rendering & 9-Locale Parity (`TST-SET-108.3`)*:
  • Verify that `PolarH10RetrySyncBanner` is displayed in `TrackOnMapScreen` when `polarSyncPending == 1`.
  • Verify 100% presence and parity for all banner strings across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) without emojis.
  4. *Deferred Wake, Backfill & Re-Export Integration (`TST-SET-108.4`)*:
  • Verify that tapping "Sync Now" wakes the strap, executes PFTP fetch for the matching exercise ID, patches `WorkoutSamples.db` and `WorkoutRr.db`, recomputes HRV summaries, clears `polarSyncPending = 0`, calls `removeExercise()` on the strap strictly after DB commit, and triggers `ExportManager.exportWorkout()`.
  5. *Dismiss Banner Action Test (`TST-SET-108.5`)*:
  • Verify that tapping "Dismiss" updates `WorkoutSummaries.db` setting `polarSyncPending = 0` and does NOT invoke `removeExercise()` on the strap.








### TST-SET-109: **Swimming SportType Template, Expert Activation, Pool Length & FIT Export Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-107`
- **Component**: `SportTypeDatabaseManager.java`, `SportTypesRepository.kt`, `DatabaseSchemaRegistry.kt`, `TuningPreferencesDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `SwimmingSection.kt`, `FitFileWriter.java`, `res/values*/strings_swimming.xml`
- **Jira**: `ATT-7999`
- **Status**: Verified (ATT-7999)
- **Test Description**:
  1. *Fresh DB Cleanliness & Zero Walk Collision (`TST-SET-109.1`)*:
  • Verify fresh `SportType.db` v3 `onCreate()` seeds strictly 5 defaults (no `Swimming`), and `DatabaseSchemaRegistry` references `SportTypeDbHelper.DB_VERSION`.
  • Verify with active `SWIM` row (`minSpeed = 0.0, maxSpeed = 0.0`), `getSportTypesIdList(BSportType.UNKNOWN, 1.4)` and `0.0` never return the `SWIM` row ID.
  2. *Idempotent `ensureSwimSportTypeExists()` & Locale Mapping (`TST-SET-109.2`)*:
  • Verify calling `ensureSwimSportTypeExists()` creates one `SWIM` row (`stravaName = "Swim"`, `gcName = "swim"`, `tcxName = "Other"`, `minSpeed = 0.0`, `maxSpeed = 0.0`, `is_placeholder = 0`) and subsequent calls return the same ID without duplicates.
  • Verify existing user rows with `stravaName = "Swim"` or `gcName = "swim"` are reused without duplication.
  3. *Expert Settings DataStore, UI Contract & 9-Locale Parity (`TST-SET-109.3`)*:
  • Verify `TuningConfig` defaults (`25.0f`, `PoolLengthUnit.METERS`), clamping (`10f..100f`), `ALL_KEYS` membership, and `resetToDefaults()`.
  • Verify `TuningDesignGuidelinesContractTest`, `AdvancedTuningAccordionTest`, `AdvancedTuningScreenTest`, and `TranslationParityTest` pass across all 9 locales with zero emojis.
  4. *FIT `Sport.SWIMMING`, `SubSport.LAP_SWIMMING` & Pool Length Export (`TST-SET-109.4`)*:
  • Verify `FitFileWriter` round-trip decode encodes `Sport.SWIMMING`, `SubSport.LAP_SWIMMING`, `pool_length` (`25.0f` / `22.86f`), and `pool_length_unit` (`METRIC` / `STATUTE`) when `tcxName = "Other"` and `stravaName = "Swim"` or `gcName = "swim"`.
  5. *On-Device / Emulator UI Render Check (`TST-SET-109.5`)*:
  • Capture screenshot on `emulator-5554` verifying Expert Settings `Swimming` accordion displays Material 3 activation toggle, pool length segmented presets (`25 m`, `50 m`, `25 yd`, custom), and clean layout.

---

### TST-SET-110: **Polar Verity Sense Offline HR Recording Controller & EditDeviceDialog Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-108`
- **Component**: `PolarOfflineGattCoordinator.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOfflineCapabilityStore.kt`, `EditDeviceDialog.kt`, `TrackerService.java`, `res/values*/strings_devices.xml`
- **Jira**: `ATT-7923`
- **Status**: Verified (ATT-7923)
- **Test Description**:
  1. *Device Detection & API Level Guards (`TST-SET-110.1`)*:
  • Verify `isPolarVeritySenseDevice()` matches `"Polar Sense ..."`, `"Verity Sense"`, `"Polar Verity Sense"`, `"Polar OH1"`, and cached PFTP offline capability without misclassifying Polar H10.
  • Verify `PolarVeritySenseOfflineController` returns immediately without SDK calls when API < 33 or `polarH10OfflineRecording == false`.
  2. *SDK Arming Sequence & Pre-Existing HR Cleanup (`TST-SET-110.2`)*:
  • Verify `onWorkoutStarted()` pauses GATT, awaits `FEATURE_POLAR_OFFLINE_RECORDING` & `FEATURE_POLAR_DEVICE_TIME_SETUP`, calls `setLocalTime()`, inspects `getOfflineRecordingStatus()` (invoking `stopOfflineRecording(..., HR)` first if `HR` is active), calls `startOfflineRecording(id, HR, null, null)`, and always invokes `resumeGattOperations()`.
  3. *Mid-Workout Fringe-Flap Invariant & `SYSTEM_BUSY` Resilience (`TST-SET-110.3`)*:
  • Verify repeated `onWorkoutStarted()` while `isArmed == true` makes zero additional PFTP/SDK calls until `onWorkoutStopped()`.
  • Verify `BlePsFtpUtils.PftpResponseError(PbPFtpError.SYSTEM_BUSY)` never throws, resets `isArmed = false`, records diagnostic error, and resumes standard GATT.
  4. *Stop, Fetch & Remove Coroutine API (`TST-SET-110.4`)*:
  • Verify `stopAndFetchOfflineHr()` stops `HR`, collects `listOfflineRecordings()`, resolves `PolarOfflineRecordingData.HrOfflineRecording`, and `removeOfflineRecord()` delegates `api.removeOfflineRecord()`.
  5. *`EditDeviceDialog` UI, 9-Locale Parity & Screenshot (`TST-SET-110.5`)*:
  • Verify `EditDeviceDialog` Compose test confirms Verity Sense displays HR-only toggle (default ON on API 33+, disabled with hint on `< 33`), `TranslationParityTest` passes with zero emojis across all 9 locales, and screenshot on `emulator-5554` verifies layout.

---

### TST-SET-111: **Polar Verity Sense Stop-Time HR Backfill & Aftermath Retry Sync Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-109`
- **Component**: `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `TrackerService.java`, `PolarH10RetrySyncBanner.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `res/values*/strings_devices.xml`
- **Jira**: `ATT-7924`
- **Status**: Verified (ATT-7924)
- **Test Description**:
  1. *Stop-Time Backfill, 1-Hz Alignment & Gap-Only Patching (`TST-SET-111.1`)*:
  • Verify `stopAndBackfillWorkout()` preserves existing valid live `HR > 0`, GPS, cadence, and power samples while patching ONLY missing `HR` rows in `WorkoutSamples.db` using `HrOfflineRecording.startTime` + 1-Hz `samples` timestamps.
  • Verify `onWorkoutStopped()` preserves armed state for `TrackerService.endWorkout()` and `stopAndBackfillWorkout()` clears `isRecordingArmed()` in `finally` before exports run.
  2. *Zero-Gap Fast Path (`TST-SET-111.2`)*:
  • Verify when `hasMissingHeartRateSamples()` is `false`, `shouldBackfill()` returns `false`, `getOfflineRecord()` is NOT invoked, active `HR` stops, and matched flash entry is removed.
  3. *Strict HRV Integrity Invariant (`TST-SET-111.3`)*:
  • Verify `WorkoutRr.db` (`WorkoutRrRepository`) receives zero inserts and `HrvPostWorkoutRecomputer` is NEVER triggered during stop-time or deferred Verity backfill.
  4. *HR Summary Recomputation & Single-Entry Flash Safety (`TST-SET-111.4`)*:
  • Verify `SensorType.HR` extrema (`MIN`, `MAX`, `AVG`) update in `WorkoutSummaries.db` (`TABLE_EXTREMA_VALUES`) and `removeOfflineRecord()` deletes ONLY the matched `PolarOfflineRecordingEntry` strictly AFTER SQLite commit (skipping deletion if commit throws and preserving unrelated flash entries).
  5. *Aftermath Retry Pending, Copy, 9-Locale Parity & UI Screenshot (`TST-SET-111.5`)*:
  • Verify unreachable Verity Sense persists `setPolarSyncPending` with `verity:` tag, `PolarH10RetrySyncBanner` renders optical Blue Sensor Mode copy across all 9 locales (zero emojis), *Sync Now* executes `PolarVeritySenseOfflineController.syncPendingWorkout()` cleanly, and visual screenshot on `emulator-5554` verifies UI.

---

### TST-SET-112: **Polar Verity Sense Swim Mode Session Reader, Turn Extraction & SYSTEM_BUSY Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-110`
- **Component**: `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `PolarH10RetrySyncBanner.kt`, `res/values*/strings_devices.xml`
- **Jira**: `ATT-8000`
- **Status**: Verified (ATT-8000)
- **Test Description**:
  1. *Deterministic Swim Session Parsing & 1-Hz HR Extraction (`TST-SET-112.1`)*:
  • Verify `PolarTrainingSession` with `PbSportIdentifier == 103` is parsed as pool swimming (`isPoolSwimSession = true`), yielding 1-Hz `heartRateSamples` and wall turn timestamps.
  2. *FTU Initialization for Factory-Fresh Sensor (`TST-SET-112.2`)*:
  • Verify when `isFtuDone()` returns `false`, `doFirstTimeUse()` is invoked before reading training sessions.
  3. *SYSTEM_BUSY Mode-Switch Guidance & Tagged Pending State (`TST-SET-112.3`)*:
  • Verify when `SYSTEM_BUSY` is thrown during stop or sync, pending state `verity:swim_busy:<targetId>` is saved, and `PolarH10RetrySyncBanner` renders localized button-exit instructions in 9 locales (zero emojis).
  4. *Post-Commit Flash Session Removal & Unrelated Session Preservation (`TST-SET-112.4`)*:
  • Verify `deleteTrainingSession()` is invoked strictly AFTER SQLite commit and only for the matched session reference, leaving unrelated sessions on flash untouched.
  5. *9-Locale Localization Parity & Tier 1 Unit Regression (`TST-SET-112.5`)*:
  • Verify `TranslationParityTest` passes with zero missing keys and zero emojis across all 9 locales, and targeted unit test suite passes cleanly.

---

### TST-SET-113: **Polar Verity Sense Swim Mode Backfill, Auto SportType & Aftermath Adjustment Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-111`
- **Component**: `PolarVeritySenseOfflineController.kt`, `SportTypesRepository.kt`, `LapsDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutDetailTabbedContent.kt`, `res/values*/strings_swimming.xml`
- **Jira**: `ATT-8001`
- **Status**: Verified (ATT-8001)
- **Test Description**:
  1. *Automatic Swim SportType Provisioning & Assignment (`TST-SET-113.1`)*:
  • Verify `ensureSwimSportTypeExists()` creates/resolves the Swimming sport type and assigns `BSportType.SWIMMING` and its `sportId` to the workout summary during swim session backfill.
  2. *Pool-Length Distance, Speed & Lap SQLite Backfill (`TST-SET-113.2`)*:
  • Verify backfill calculates cumulative distance from `poolLengthMeters * turnCount`, writes `DISTANCE_m`, `SPEED_mps`, and `LAP_NR` samples into `WorkoutSamples.db`, and persists valid non-zero laps in `LapsDatabaseManager` (honoring ATT-896).
  3. *Export Hold & Summary Extrema Recalculation (`TST-SET-113.3`)*:
  • Verify `WorkoutSummariesDatabaseManager` updates total distance, average/max speed, and HR zone times before `ExportManager.workoutFinished()` is released, while `WorkoutRr.db` receives zero entries.
  4. *Aftermath Pool-Length & Turn Correction Recalculation (`TST-SET-113.4`)*:
  • Verify switching pool length (e.g. 25m to 50m) or adjusting length count (`+1`/`-1`) in `SwimWorkoutAdjustCard` recalculates workout total distance, pace, and lap splits in SQLite, refreshes `WorkoutRepository`, and triggers export invalidation.
  5. *9-Locale Localization Parity & Visual UI Inspection (`TST-SET-113.5`)*:
  • Verify `TranslationParityTest` passes with zero missing keys and zero emojis across all 9 locales for `SwimWorkoutAdjustCard`, and UI screenshot verifies layout on `emulator-5554`.

---

### TST-SET-114: **Polar Live IMU Streaming Bridge, Session Arbitration & Cadence Priority Test Suite** [Verified]
- **Requirement(s)**: `REQ-SET-112`
- **Component**: `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `DatabaseSchemaRegistry.kt`, `DeviceDataRepository.kt`, `EditDeviceDialog.kt`, `res/values*/strings_devices.xml`
- **Jira**: `ATT-8016`
- **Status**: Verified
- **Test Description**:
  1. *`Devices.db` v13->v14 Migration & Schema Registry Parity (`TST-SET-114.1`)*:
  • Verify `DevicesDbHelper.DB_VERSION == 14`, `onUpgrade(13, 14)` adds the live IMU column with `DEFAULT 0` without altering existing rows, `onCreate` matches `onUpgrade`, and `DatabaseSchemaRegistry.getMaxSupportedVersion("Devices.db") == 14`.
  2. *EditDeviceDialog `@RequiresApi(33)` Toggle & 9-Locale Parity (`TST-SET-114.2`)*:
  • Verify `EditDeviceDialog` shows the live IMU toggle only for Polar H10 / Verity Sense (API 33+ enabled, `< API 33` disabled with hint), persists opt-in via `DeviceDataRepository`, passes `TranslationParityTest` across all 9 locales, and passes Stage 4 PNG screenshot inspection (`Rule 8.5`).
  3. *Persistent Single-GATT Session, HR/RR & ACC/GYRO Streaming (`TST-SET-114.3`)*:
  • Verify `DeviceManager` routes enabled Polar H10 / Verity Sense to `PolarOnlineStreamingBridge` (and falls back to `BTLEHeartRateDevice` when disabled/`< API 33`), `PolarHrData` (`hr`, `rrsMs`, `rrAvailable`) dispatches `HR`, `RR_INTERVAL`, and `RrBeatSource` beats, and `startAccStreaming`/`startGyroStreaming` + `setAutomaticReconnection(true)` operate cleanly.
  4. *Offline Session Reuse & Verity Sense `ACC` Mutual Exclusion (`TST-SET-114.4`)*:
  • Verify `PolarOfflineGattCoordinator` reuses the active `PolarOnlineStreamingBridge` `PolarBleApi` session during offline PFTP start/stop/backfill without opening a second GATT client, and rejects concurrent `PolarOfflineRecordingApi` + `PolarOnlineStreamingApi` `ACC` activation on Verity Sense.
  5. *`BSportType.RUN` Gating & Cadence Priority Arbitration (`TST-SET-114.5`)*:
  • Verify `PolarOnlineStreamingBridge` publishes `CADENCE`/`STRIDES` only for `BSportType.RUN` (including `TTSportType.WALK`), emits zero cadence for `BSportType.BIKE`, and yields `SensorType.CADENCE` in `MySensorManager` whenever `RUN_SPEED`, `BIKE_CADENCE`, `BIKE_SPEED_AND_CADENCE`, or `BIKE_POWER` is active.

---

### TST-SET-115: **Expert Settings HRV Artifact Gate Relocation, Morning Checks Section & DFA α1 Info-Card Removal Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-113` (`REQ-SET-113.1`..`REQ-SET-113.4`)
- **Component**: `AdvancedTuningAccordionTest.kt`, `AdvancedTuningModularityTest.kt`, `AdvancedTuningScreenTest.kt`, `AdvancedTuningVisualContractTest.kt`, `PhysiologyModelsVisibilityContractTest.kt`, `TuningDesignGuidelinesContractTest.kt`, `TranslationParityTest.kt`, `AdvancedTuningSectionsScreenshotTest.kt`
- **Jira**: `ATT-8117`, `ATT-8468`
- **Status**: Verified
- **Test Description**:
  1. *HRV Artifact Gate Relocation, DataStore Key Invariance & DFA α1 Info-Card Removal (`TST-SET-115.1`, [Verified] ATT-8468, `PhysiologyModelsVisibilityContractTest.kt`)*:
  • Verify `PhysiologyModelsSection.kt` omits `tuning_hrv_artifact_gate_title` and all 7 Morning Check controls, and omits the static DFA α1 info-card (`R.string.tuning_physiology_hrv_zones_link`), redundant trailing divider, and unused `Card`/`CardDefaults` imports, while retaining `showRpeAndFeel`.
  • Verify `SensorsGpsFilterSection.kt` hosts `tuning_hrv_artifact_gate_title` (`3.0%..5.0%`) and both `AdvancedTuningScreen.kt` and `AdvancedTuningDialog.kt` wire `hrvArtifactGateThresholdPercent` without altering `TuningPreferencesDataStore` keys.
  • Verify `PhysiologyModelsVisibilityContractTest.kt` asserts `assertFalse` on `tuning_physiology_hrv_zones_link` in `PhysiologyModelsSection.kt`.
  2. *`TuningSection.MORNING_CHECK` & `MorningCheckSection` Wiring (`TST-SET-115.2`, `AdvancedTuningAccordionTest.kt`, `AdvancedTuningModularityTest.kt`, `AdvancedTuningScreenTest.kt`, `AdvancedTuningVisualContractTest.kt`)*:
  • Verify `TuningSection.values()` contains all 12 canonical entries including `MORNING_CHECK`.
  • Verify `TuningSubtitleFormatter.formatMorningCheckSubtitle(...)` produces deterministic live summaries and `MorningCheckSection` exists as a public composable mounted in both `AdvancedTuningScreen` and `AdvancedTuningDialog` with all 7 Morning Check controls.
  3. *Design Guidelines Contract Verification (`TST-SET-115.3`, `TuningDesignGuidelinesContractTest.kt`)*:
  • Verify `SensorsGpsFilterSection.kt`, `PhysiologyModelsSection.kt`, and `MorningCheckSection.kt` strictly use `TuningToggleItem`, `SubordinateTuningToggleItem`, `TuningSliderItem`, and `HorizontalDivider` with zero `FilterChip`, raw `Switch(`, or nested `ElevatedCard(`.
  4. *9-Language Localization Parity (`TST-SET-115.4`, `TranslationParityTest.kt`)*:
  • Verify 100% translation parity, matching format specifiers, and zero emojis across all 9 locales (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) after symmetric removal of `tuning_physiology_hrv_zones_link`.
  5. *Visual Compose Screenshot Verification (`TST-SET-115.5`, [Verified] ATT-8468, `AdvancedTuningSectionsScreenshotTest.kt`, Rule 8.5)*:
  • Render `SensorsGpsFilterSection`, `MorningCheckSection`, and `PhysiologyModelsSection` in Robolectric Compose, capture `docs/engineering/walkthroughs/img/ATT-8117_tuning_sections.png`, and inspect via `read_file` against the 4-point visual checklist verifying the clean layout without the DFA α1 info-card.

---

### TST-SET-117: **Supporter Tier Self-Selection Anchoring, 30-Day Free Trial UI & Post-Onboarding Garage Nudge Verification Suite** (`ATT-8108`, `ATT-9637`) [Verified]
- **Requirement(s)**: `REQ-SET-115` (`REQ-SET-115.1`..`REQ-SET-115.5`)
- **Component**: `GarageLeagueDetector.kt`, `SettingsDataStore.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `DevicesTabbedScreen.kt`, `SwapOrUpgradeDialog.kt`, `KeepExternalSensorBottomSheet.kt`, `SupporterTier.kt`, `SupporterOfferSelector.kt`, `SupporterBillingClient.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `SupporterDebugSection.kt`, `GarageLeagueDetectorTest.kt`, `SupporterPlanCardHierarchyTest.kt`, `SupporterCopyContractTest.kt`, `SupporterTrialUiTest.kt`, `SwapOrUpgradeDialogContractTest.kt`, `GarageUpgradeNudgeDialogContractTest.kt`, `TranslationParityTest.kt`, `SupporterCardsScreenshotTest.kt`
- **Jira**: `ATT-8108`, `ATT-9637`
- **Status**: Verified
- **Test Description**:
  1. *Warm-Engagement Workout Gate & Unconsumed Quota (`TST-SET-117.1`, `GarageLeagueDetectorTest.kt`)*:
  • Verify `GarageNudgeEvaluator.shouldTriggerNudge(...)` and `GarageLeagueDetector.evaluateNudge()` return `null` whenever `finishedWorkoutCount < 8` (e.g., `0` or `7`), even with Gold/Diamond hardware or Strava Pro, without incrementing nudge counts or setting cooldown timestamps, while `SensorQuotaReconciliationManager` continues enforcing the external-only 1-external-sensor free-tier quota (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`) truthfully.
  2. *Bounded Seasonal Cooldown & Legacy Flag Migration (`TST-SET-117.2`, `GarageLeagueDetectorTest.kt`)*:
  • Verify initial nudge triggers once `finishedWorkoutCount >= 8`; after dismissal, verify re-nudge stays suppressed when only `>= 180 days` OR only `>= 25` workouts have elapsed, triggers only when **both** `>= 180 days` AND `>= 25` additional finished workouts have passed, stops permanently once `nudgeCount >= 3`, migrates legacy `hasShownGoldGarageNudge`/`hasShownDiamondGarageNudge` safely, and resets cleanly via `SettingsDataStore.resetGarageNudgeFlags()`.
  3. *Post-Workout Evaluation & Jubilee / Quota Priority Suppression (`TST-SET-117.3`)*:
  • Verify post-workout `TRACKING_FINISHED_INTENT` nudge evaluation triggers for Day-0-paired hardware upon crossing `finishedWorkoutCount >= 8`, and strictly yields (remains `null`/suppressed) when `FirstJubileeCelebrationDialog` (`firstJubileeCelebrationState != null`) or `SensorQuotaReconciliationManager` (`keepExternalSensorEvent != null`) is active.
  4. *Silver-First Order, Persona Subtitles, Garage-Match Badge & Detekt Modularity (`TST-SET-117.4`, `SupporterPlanCardHierarchyTest.kt`, `SupporterCopyContractTest.kt`)*:
  • Verify all 5 `SupporterBasePlan.PLANS` appear in exact Silver-first order (`silver-yearly`, `gold-yearly`, `diamond-yearly`, `bronze-yearly`, `bronze-monthly`) with unchanged IDs/prices (`REQ-SET-086.1`), `SupporterScreen` resolves matching `GarageLeague` badge eligibility (`GOLD`/`DIAMOND` strictly above `effectiveTier`), `Rule 38` (`maxLines = 1, softWrap = false`) and `Rule 73` stacked dialog contracts hold, and `SupporterPlanCard` helper extraction resolves `LongMethod`.
  5. *9-Locale Localization Parity, Zero-Emoji Hygiene & Rule 8.5 Compose PNG (`TST-SET-117.5`, `TranslationParityTest.kt`, `SupporterCopyContractTest.kt`, `SwapOrUpgradeDialogContractTest.kt`)*:
  • Execute `TranslationParityTest`, `SupporterCopyContractTest`, and `SwapOrUpgradeDialogContractTest` asserting all 6 existing + 3 new free-trial `strings_monetization.xml` keys exist across all 9 locales with `%1$s` placeholder parity, zero decorative emojis (`ATT-5400`), zero defensive buzzwords (`ATT-5659`), and unchanged quota-sheet CTA strings.
  6. *30-Day Free Trial Behavioral Compose UI & EN/DE 360dp Screenshots (`TST-SET-117.6`, `SupporterTrialUiTest.kt`, `SupporterCardsScreenshotTest.kt`, `ATT-9637`)*:
  • Render `SupporterPlanCard`, `SwapOrUpgradeDialog`, and `KeepExternalSensorBottomSheet` via Robolectric `createComposeRule()` verifying free-trial badge, unified `formattedRenewalPrice` renewal subtitle (`softWrap = true`), and quota-dialog hints appear strictly for eligible Free non-Pioneer yearly offers (with `refreshOffers()` triggered on quota-sheet open) and are suppressed for Pro, Pioneer, Frame-0 `isPioneerState == null` (`Rule 82`), monthly, and no-offer states.
  • Render Light & Dark `en` + `de` (`360.dp`) Compose PNG screenshots of `SupporterPlanCard` (Silver-first order, trial badge & renewal subtitle, suppressed Pro state) and inspect via `read_file` against the 4-point visual checklist (`Rule 8.5`), alongside `:app:checkDebugDuplicateClasses`, `MergedManifestFgsAuditTest`, `ChipRowWrappingAuditContractTest`, `UiReflectionOnlyTestAuditContractTest`, and `SourceTextReadingAuditContractTest`.





---

### TST-SET-116: **Polar Live Running Cadence & Stride Counter Test Suite (`ATT-8017`)** [Verified]
- **Requirement(s)**: `REQ-SET-114`
- **Component**: `PolarLiveRunningCadenceEstimator.kt`, `PolarOnlineStreamingBridge.kt`, `FitFileWriter.kt`
- **Jira**: `ATT-8017`
- **Status**: Verified
- **Test Description**:
  1. *Polar H10 Sternum `ACC` Accuracy & Autocorrelation (`TST-SET-116.1`)*:
  • Verify `PolarLiveRunningCadenceEstimator` processes synthetic H10 `ACC` streams (50/100 Hz) across `60–100` strides/min (`120–200` steps/min) using `1.2–4.0 Hz` band-pass + adaptive peak + `5s` autocorrelation within `±2` strides/min without harmonic doubling/halving.
  2. *Polar Verity Sense `GYRO+ACC` Fusion & Rotation Invariance (`TST-SET-116.2`)*:
  • Verify `PolarLiveRunningCadenceEstimator` processes synthetic 52 Hz Verity Sense `ACC+GYRO` arm-swing streams (`0.6–2.0 Hz`) within `±2` strides/min across `60–100` strides/min and arbitrary 3D sensor rotations.
  3. *Standstill Zeroing & 1-Hz Emission (`TST-SET-116.3`)*:
  • Verify `SensorType.CADENCE` emits steady `1 Hz` updates during motion and drops cleanly to `0.0` within `>= 3s` of standstill via motion-energy gating.
  4. *First-Stride Baseline Seeding (`TST-SET-116.4`)*:
  • Verify `PolarOnlineStreamingBridge.syncCadenceSensorRegistration()` calls `mStridesSensor.accumulate(0)` on `BSportType.RUN` registration so stride `1` is counted immediately without baseline swallowing in `MyIntegerAccumulatorSensor`.
  5. *Canonical Strides/Min FIT Export Parity (`TST-SET-116.5`)*:
  • Verify `PolarOnlineStreamingBridge` emits half-step strides/min matching `ANTRunSpeedDevice`/`BTLERunSpeedDevice` and `FitFileWriter` (`RecordMesg.cadence`/`SessionMesg.avgCadence` `UINT8` serialization without scaling).
---

### TST-SET-118: **Polar H10 200 Hz Running Dynamics & FIT Export Test Suite (`ATT-8018`, `ATT-10386`)** [Verified]
- **Requirement(s)**: `REQ-SET-116`
- **Component**: `PolarH10RunningDynamicsEstimator.kt`, `PolarOnlineStreamingBridge.kt`, `FitFileWriter.kt`, `SensorType.java`
- **Jira**: `ATT-8018`, `ATT-10386`
- **Status**: Verified
- **Test Description**:
  1. *200 Hz Tilted-Axis Alignment, VO Double-Integration & GCT Accuracy (`TST-SET-118.1`)*:
  • Verify `PolarH10RunningDynamicsEstimator` aligns tilted trunk gravity (`~0.25 Hz` LPF), computes drift-free detrended rolling VO (`5.0..13.0 cm` over 6 steps), and detects `5 ms`-resolution GCT (`140..400 ms` across `150–195 spm`) within physiological plausibility bounds.
  2. *Walking VO & GCT Suppression, Recovery, Standstill Reset & 200 Hz PMD Activation (`TST-SET-118.2`, refined `ATT-10386`)*:
  • Verify `< 130.0 spm` (`< 65 strides/min`) walking suppresses **both** VO (`suppressVo()`) and GCT (`suppressGct()`) immediately to `null` (with and without `externalCadenceStepsPerMin`, exact `129.9` vs `130.0 spm` boundary, single `null` callback on active-to-suppressed transition without redundant `null` spam across consecutive walking steps), verify clean post-walk 6-step rolling window recovery at `>= 130.0 spm` without stale walking contamination, verify standstill (`>= 2.5 s`)/disconnect/low-rate resets, and verify `PolarOnlineStreamingBridge` negotiates `200 Hz` `ACC` exclusively for H10 in `BSportType.RUN` while leaving Verity Sense (`52 Hz`) and non-running sports unchanged.
  3. *SensorType, ActivityType Partition & 9-Language Localization Parity (`TST-SET-118.3`)*:
  • Verify `SensorType.VERTICAL_OSCILLATION` (`cm`), `SensorType.GROUND_CONTACT_TIME` (`ms`), `ActivityType.RUN_SPEED_AND_CADENCE`, `SensorCategoryAndSelectorContractTest`, and 9-locale `TranslationParityTest` (`EN, DE, ES, FR, IT, JA, NL, PL, PT`).
  4. *End-to-End Sample Persistence & Summary Extrema (`TST-SET-118.4`)*:
  • Verify `TrackerService`, `WorkoutDataMapper`, and `WorkoutRepository` (`streamSamples()` & `calculateAndSaveExtrema()`) persist 1-Hz `cm`/`ms` series and Aftermath `AVG`/`MIN`/`MAX` summaries with zero SQLite schema bumps.
  5. *FIT SDK `mm` (`cm * 10f`) & `ms` Record/Lap/Session Encoding (`TST-SET-118.5`)*:
  • Verify `FitFileWriterTest` decodes emitted FIT binaries and asserts exact `cm * 10f` (`mm`) `verticalOscillation`/`avgVerticalOscillation` and `ms` `stanceTime`/`avgStanceTime` across `RecordMesg`, `LapMesg`, and `SessionMesg`.
- **Verification Evidence**: Verified (`ATT-10386`): `111/111 PASS` (`0` fail/err/skip) across 6 targeted JVM & Contract suites + `:app:detekt` `0` issues + `:app:assembleDebug` PASS (`0` new Kotlin warnings); verbatim methods: `PolarH10RunningDynamicsEstimatorTest#testWalkingBelow130Spm_suppressesGctCleanly`, `PolarH10RunningDynamicsEstimatorTest#testWalkingBelow130Spm_withoutExternalCadence_suppressesVoAndGctCleanly_TST_SET_118_2`, `PolarH10RunningDynamicsEstimatorTest#testWalkingCadenceBoundary_129Point9SuppressesAnd130Point0PublishesVo_TST_SET_118_2`, `PolarH10RunningDynamicsEstimatorTest#testWalkToRunRecovery_clearsVoRollingWindowWithoutStaleWalkingSamples_TST_SET_118_2`, `PolarH10RunningDynamicsEstimatorTest#testRunningPaces_150To195Spm_yieldDriftFreeVoAnd5MsGctBounds`, `PolarH10RunningDynamicsEstimatorTest#testTiltedVerticalAlignment_recoversConsistentVoAndGctUnderChestRotation`, `PolarH10RunningDynamicsEstimatorTest#testStandstillAndLowRateFallback_clearsDynamicsWithoutPhantoms`, `PolarH10RunningDynamicsEstimatorTest#testResetForGap_afterLowRate100HzBurst_recoversOn200HzAsymmetricWaveform_TST_SET_124_3` (`8/8`), `PolarOnlineStreamingBridgeTest` (`81/81`), `PolarDualImuBoundedHeapStressTest` (`1/1`), `ArchitectureConformanceContractTest` (`15/15`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-10386/`.
---

### TST-SET-119: **Polar Raw Telemetry GZIP Sidecar Persistence & Rolling Retention Test Suite (`ATT-8019`)** [Verified]
- **Requirement(s)**: `REQ-SET-117` (`REQ-SET-117.1`..`REQ-SET-117.4`)
- **Component**: `PolarRawTelemetryRecorder.kt`, `PolarRawTelemetryReader.kt`, `PolarRawTelemetryPruner.kt`, `RawSensorRetentionPolicy.kt`, `PolarOnlineStreamingBridge.kt`, `PolarH10OfflineController.kt`, `TrackerService.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `TuningPreferencesDataStore.kt`, `SensorsGpsFilterSection.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-8019`
- **Status**: Verified
- **Test Description**:
  1. *Buffered GZIP Sidecar I/O, Bounded Channel & Empty Session Cleanup (`TST-SET-119.1`)*:
  • Verify `PolarRawTelemetryRecorder` writes valid GZIP-compressed CSV data to `files/raw_sensor/<fileBaseName>.polar_raw.csv.gz` via non-blocking bounded `Channel(capacity = 8192)` on `Dispatchers.IO` under simulated 200 Hz burst loads without callback stalling.
  • Verify empty or discarded workout sessions delete the partial sidecar and leave zero orphan files on disk.
  2. *Self-Describing Metadata Header & Round-Trip Replay Parsing (`TST-SET-119.2`)*:
  • Verify `PolarRawTelemetryRecorder` emits `# metadata: {...}` JSON header containing `schemaVersion`, `appVersion`, `sensorModel`, `streamMode`, and sampling rates, followed by column headers.
  • Verify `PolarRawTelemetryReader` parses metadata and reconstructs `ACC`, `GYRO`, `HR`, and `RR` frames with monotonic timestamps (`sensorTimestampNs`, `elapsedMs`), gracefully handling truncated or corrupted GZIP files.
  3. *Workout Cascade Deletion & Background Retention Pruning (`TST-SET-119.3`)*:
  • Verify `WorkoutSummariesDatabaseManager.deleteWorkout()` and `WorkoutRepository.deleteWorkoutCascade()` delete associated `.polar_raw.csv.gz` sidecars upon workout removal (`REQ-DAT-042`).
  • Verify `PolarRawTelemetryPruner` prunes sidecars according to `RawSensorRetentionPolicy` (`DAYS_30`, `DAYS_7`, `KEEP_ALL`, `OFF`) without touching workout summary database records.
  4. *TuningPreferencesDataStore Persistence & 9-Locale Translation Parity (`TST-SET-119.4`)*:
  • Verify `TuningPreferencesDataStore` persists and emits `RawSensorRetentionPolicy` choices with default `DAYS_30`.
  • Run `TranslationParityTest` verifying all 9 locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`) define all raw telemetry retention labels and summaries in `strings_devices.xml`.
  5. *Compose UI Ergonomics & Rule 8.5 Visual Screenshot (`TST-SET-119.5`)*:
  • Verify `SensorsGpsFilterSection` displays the retention selector using M3 components fitting 360dp widths across all 9 locales.
  • Verify Stage 4 generates `docs/engineering/walkthroughs/img/ATT-8019_raw_telemetry_settings.png` and passes 4-point visual inspection (`Rule 8.5`).

---

### TST-SET-120: **Process-Wide Ref-Counted `PolarBleApi` Singleton, Callback Multiplexing & Unworn-Sensor Gating Suite (`ATT-8690`)** [Verified]
- **Requirement(s)**: `REQ-SET-118` (`REQ-SET-118.1`..`REQ-SET-118.4`)
- **Component**: `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarOnlineStreamingBridgeTest.kt`, `PolarH10OfflineControllerTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`
- **Jira**: `ATT-8690`
- **Status**: Verified
- **Test Description**:
  1. *8-Feature Superset Singleton Reuse (`TST-SET-120.1`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarH10OfflineControllerTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`)*:
  • Verify with mocked `PolarBleApi` factory (`Rule 5`, offline) that `PolarOfflineGattCoordinator` initializes the shared `PolarBleApi` once with all 8 superset features and that `PolarOnlineStreamingBridge`, `PolarH10OfflineController` (`stopAndBackfillWorkout` & `syncPendingWorkout`), and `PolarVeritySenseOfflineController` reuse it without duplicate/subset `defaultImplementation()` calls.
  2. *Callback Multiplexing & Bidirectional MAC/8-Hex ID Filtering (`TST-SET-120.2`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarOnlineStreamingBridgeTest.kt`)*:
  • Verify concurrent `awaitFeaturesReady` callers and sibling `PolarOnlineStreamingBridge` callbacks register with the central multiplexer without overwriting `api.setApiCallback`, match `MAC` <-> `8-hex Polar ID` bidirectionally, and filter `deviceConnected`/`deviceDisconnected` events by target device.
  3. *Ref-Counted Lifecycle & Non-Destructive Release (`TST-SET-120.3`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarOnlineStreamingBridgeTest.kt`)*:
  • Verify `api.cleanup()` and `api.shutDown()` are never invoked while sibling controllers or bridges hold active references (`refCount > 0`), and `getActiveSession(polarId)` returns non-null while connected and `null` post-`shutDown()`.
  4. *Active-Device / Unworn-Sensor Gating & Relaxed-Mock Compatibility (`TST-SET-120.4`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarH10OfflineControllerTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`)*:
  • Verify `findEnabledPolarDevice()` skips unworn/disconnected Polar devices when another Polar HRM is actively receiving data in `DeviceManager`, while preserving existing test resolution under `null` `DeviceManager` or relaxed DB mocks.

---

### TST-SET-121: **Polar Aftermath Retry Sync Lifecycle Safety, Disconnected Stop-Time Fast-Fail & Typed Failure Feedback Suite (`ATT-8969`, refined `ATT-10382`)** [Verified]
- **Requirement(s)**: `REQ-SET-119` (`REQ-SET-119.1`..`REQ-SET-119.4`)
- **Component**: `PolarSyncOutcome.kt`, `PolarRetrySyncCoordinator.kt`, `PolarH10RetrySyncBanner.kt`, `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutSummariesListFragment.kt`, `PolarRetrySyncCoordinatorTest.kt`, `PolarH10RetrySyncBannerTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`, `PolarH10OfflineControllerTest.kt`, `TrackOnMapAftermathViewModelTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-8969`, `ATT-10382`
- **Status**: Verified
- **Verification Evidence**: `ATT-10382` (incl. Stage 6 Bounce 1/5 heal) Tier-1 run `122/122 PASS` (`0` fail, `0` err, `0` skip) across 7 suites (`PolarH10OfflineControllerTest` `33/33`, `PolarVeritySenseOfflineControllerTest` `36/36` incl. `testSyncPendingWorkoutResult_listOfflineRecordingsPftpErrorClassifiesProtocolErrorNotNoRecording_TST_SET_121_5` & `testStopAndBackfillWorkout_connectedPftpErrorAndForeignTimeoutRecordPendingAndCoordinatorReason_TST_SET_121_5`, `PolarRetrySyncCoordinatorTest` `7/7` incl. `testStateMapBoundedEviction_evictsOldestIdleEntriesWhilePreservingInFlightSyncs_TST_SET_121_6`, `PolarH10RetrySyncBannerTest` `13/13`, `EditWorkoutPolarRetrySyncUiTest` `6/6`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `15/15`); EN Light/Dark & DE `360.dp` Light/Dark PNGs visually verified via `read_file` (`Rule 8.5`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-10382/`.
- **Test Description**:
  1. *Non-Composition Retry Scope & Disposal Survival (`TST-SET-121.1`, `PolarRetrySyncCoordinatorTest.kt`, `PolarH10RetrySyncBannerTest.kt`)*:
  • Verify triggering *Sync Now* executes `syncPendingPolarWorkout` on the non-composition scope, deduplicates concurrent taps per `workoutId`, survives simulated composition disposal/re-entry without throwing `ForgottenCoroutineScopeException` or flickering state, and exposes reactive `isSyncing`/`errorMessage`/`failureReason`/`completion` state.
  2. *CancellationException Propagation (`TST-SET-121.2`, `PolarVeritySenseOfflineControllerTest.kt`, `PolarH10OfflineControllerTest.kt`)*:
  • Verify `CancellationException` thrown during `syncPendingWorkout` or `stopAndBackfillWorkout` is rethrown and never swallowed by `catch (t: Throwable)`.
  3. *Aftermath HR Telemetry Graph Refresh (`TST-SET-121.3`, `PolarRetrySyncCoordinatorTest.kt` / `TrackOnMapAftermathViewModelTest.kt`)*:
  • Verify completion of deferred Polar backfill emits completion / clears `polarSyncPending`, triggering `TrackOnMapAftermathViewModel.loadAftermathData(...)` to reload `telemetryPath` and `hrZoneDistribution` for the active workout.
  4. *Disconnected Stop-Time Fast-Fail & Bounded Connection Timeout (`TST-SET-121.4`, `PolarVeritySenseOfflineControllerTest.kt`, `PolarH10OfflineControllerTest.kt`)*:
  • Verify when `DeviceManager` confirms the target Polar sensor is disconnected (`!isReceivingData()` and `!isDeviceConnected`, `apiOverride == null` / test hook), `stopAndBackfillWorkout()` fast-fails without waiting on `api.waitForConnection()`, records `setPolarSyncPending()` when `needsBackfill == true`, and resets `isRecordingArmed()` to `false`.
  • Verify when `api.waitForConnection()` hangs during stop-time backfill, `STOP_CONNECTION_TIMEOUT_MS` (`5_000 ms`) aborts connection wait gracefully without waiting `30–45 s`, records `setPolarSyncPending()` when `needsBackfill == true`, and resumes GATT.
  5. *Typed Controller Failure Classification (`TST-SET-121.5`, `PolarH10OfflineControllerTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`)*:
  • Verify `PolarH10OfflineController.syncPendingWorkoutResult()` and `stopAndBackfillWorkoutResult()` (and `PolarVeritySenseOfflineController.syncPendingWorkoutResult()`) classify connection timeout / confirmed disconnect as `SENSOR_UNREACHABLE`, post-connection PFTP transfer timeout (`TimeoutCancellationException` / `withTimeoutOrNull`) as `TRANSFER_TIMEOUT`, PFTP error (`BlePsFtpUtils.PftpResponseError: Air packet lost! Error: 303`) as `PROTOCOL_ERROR`, empty flash listing as `NO_RECORDING_FOUND`, and preserve backwards-compatible `Boolean` wrappers.
  6. *Coordinator Reason State & Behavioral Compose Banner Rendering (`TST-SET-121.6`, `PolarRetrySyncCoordinatorTest.kt`, `PolarH10RetrySyncBannerTest.kt`)*:
  • Verify `PolarRetrySyncCoordinator` propagates distinct `PolarSyncFailureReason` values into `RetrySyncState`, supports `recordStopTimeFailure()` without DB migration, and clears failure state on retry/dismiss/success.
  • Verify `PolarPendingRetrySyncSection` & `PolarH10RetrySyncBanner` render transfer-timeout / protocol-error / no-recording copy (never *"Could not connect... wake the sensor"*) for `TRANSFER_TIMEOUT` / `PROTOCOL_ERROR` / `NO_RECORDING_FOUND`, preserve `polar_h10_retry_sync_failed` for `SENSOR_UNREACHABLE`, and ensure stop-time banner copy does not falsely claim the sensor was asleep.
  7. *9-Locale Parity & Visual Self-Inspection (`TST-SET-121.7`, `TranslationParityTest.kt`, `PolarH10RetrySyncBannerTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
  • Verify 100% key/placeholder/zero-emoji parity across all 9 locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) in `strings_devices.xml`, `PolarVeritySenseOfflineController.kt <= 1,500` LoC, and inspect captured Light/Dark + `de` stress-locale banner PNGs via `read_file` (`Rule 8.5`).

---

### TST-SET-122: **Polar Online Bridge Offline-Sync Yield & `deviceConnecting` Handshake Grace Suite (`ATT-9175`)** [Verified]
- **Requirement(s)**: `REQ-SET-120` (`REQ-SET-120.1`..`REQ-SET-120.4`)
- **Component**: `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarOnlineStreamingBridgeTest.kt`
- **Jira**: `ATT-9175`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Alias-Aware Ref-Counted Offline Yield & Sibling Isolation (`TST-SET-122.1`, `PolarOfflineGattCoordinatorCoexistenceTest#testWithGattYieldAndPolarApi_pausesAndResumesTargetAliasesWithoutHarmingSibling_TST_SET_122_1`, `PolarOfflineGattCoordinatorCoexistenceTest#testWithGattYieldAndPolarApi_nestedLeasesAndExceptionOrCancellationReleaseCleanly_TST_SET_122_1`, `PolarOfflineGattCoordinatorCoexistenceTest#testWithGattYieldAndPolarApi_aliasExpansionAcrossOverlappingLeases_transitionsPausedSetOnce_TST_SET_122_1`)*: Verify `withGattYieldAndPolarApi()` acquires per-device alias-aware (`MAC` <-> `8-hex`) lease tokens, tracks `pausedOfflineYieldListeners` membership across nested & alias-expanding overlapping leases strictly outside coordinator locks without pausing sibling Polar devices (`REQ-SET-118.3`), releases cleanly in `finally` (including exception & `CancellationException`), and resets in `resetForTesting()`.
  2. *Bridge Pause/Resume, Keep-Alive & Silent-HR Watchdog Deferral (`TST-SET-122.2`, `PolarOnlineStreamingBridgeTest#testOfflineGattYield_pausesReconnectSearchTimeoutAndSilentWatchdogThenResumes_TST_SET_122_2`, `PolarOnlineStreamingBridgeTest#testOfflineGattYield_whenSharedSessionConnectedDuringBackfill_syncsOpenSessionOnResume_TST_SET_122_2`, `PolarOnlineStreamingBridgeTest#testOfflineGattYield_deviceConnectedDuringYield_armsSilentWatchdogOnResumeUnlessDisarmedByHr_TST_SET_122_2`, `PolarOnlineStreamingBridgeTest#testOfflineGattYield_stalePauseCallDoesNotWedgeAndShouldKeepAliveInWaitingForStartMode_TST_SET_122_2`)*: Verify coordinator-backed `isOfflineGattYielded()` cancels active `reconnectJob`/`searchTimeoutJob`/`silentHrWatchdogJob`, blocks competing `connectToDevice()`/`disconnectFromDevice()`, keeps `shouldKeepAliveOnSearchTimeout() == true` in `WAITING_FOR_START` while yielded, ignores stale out-of-order `pauseForOfflineSync()`, arms deferred `silentHrWatchdog` on resume after mid-yield `deviceConnected` (unless disarmed by HR), and syncs already-open shared sessions or resumes reconnect cleanly.
  3. *Single-Shot Bounded `deviceConnecting()` Handshake Grace (`TST-SET-122.3`, `PolarOnlineStreamingBridgeTest#testDeviceConnecting_extendsSearchTimeoutOnceToHandshakeGraceAndPreserves5sAbsentTimeout_TST_SET_122_3`, `PolarOnlineStreamingBridgeTest#testDeviceConnecting_ignoresSiblingAndDuplicateCallbacksAndTimesOutAfterHandshakeGrace_TST_SET_122_3`)*: Verify `deviceConnecting()` for a matching Polar device extends `searchTimeoutJob` once per attempt from `5_000 ms` to `15_000 ms` (logging exact `timeoutMs`), ignores duplicate `deviceConnecting()` callbacks and sibling Polar devices, still times out cleanly after `15_000 ms` if the handshake stalls, and preserves `5_000 ms` timeout when `deviceConnecting()` never fires (`REQ-CON-045.1`).
  4. *Monolith Ceilings & Governance Contracts (`TST-SET-122.4`)*: Verify `ArchitectureConformanceContractTest` (`PolarOnlineStreamingBridge.kt <= 1,500`, `PolarOfflineGattCoordinator.kt <= 1,500`, `0` edits to `PolarVeritySenseOfflineController.kt`/`DeviceManager.java`), `InterfaceSignatureDriftContractTest`, `DeadCodeEliminationContractTest`, `DetailedDesignParityContractTest`, `SourceTextReadingAuditContractTest`, `SystemDataExchangeRequirementsContractTest`, and `SystemLiveTrackingRequirementsContractTest` (`Localization Parity: N/A`).
- **Verification Evidence**: Gate 4 Bounce 1 (`ATT-9384` @ `d2c4953f`, `Rule 7.5`, `0` `app/` drift) — `164/164 PASS` (`0` fail, `0` err, `0` skip) across 15 suites + `:app:assembleDebug` PASS + `0` new production Kotlin warnings (`9/9` verbatim `TST-SET-122` methods verified); `4/4` Python safety linters PASS; `--check-verified-evidence` EXIT `0`.

### TST-SET-123: **`TuningPreferencesDataStore` Round-Trip, `BoundedPref` & `SettingsDataStore` Zone Defaults Verification Suite (`ATT-6048`)** [Verified]
- **Requirement(s)**: `REQ-SET-121` (`REQ-SET-121.1`..`REQ-SET-121.4`)
- **Component**: `TuningPreferencesDataStore.kt`, `SettingsDataStore.kt`, `TuningPreferencesDataStoreRoundTripTest.kt`, `TuningPreferencesDataStoreAutoPauseTest.kt`, `TuningConfigTest.kt`, `SettingsDataStoreZoneAtomicTest.kt`, `DataStoreHotPathContractTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-6048`
- **Status**: Verified
- **Verification Evidence**: Verified (`ATT-6048`, SHA `2038d89b`, Gate 4 `167/167` PASS across 31 suites): `TuningPreferencesDataStoreRoundTripTest.kt` (`saveTuningConfig_roundTripsAllPersistedFieldsIncluding4AutoPauseKeys_TST_SET_123_1`, `boundedPref_dependentClampsZeroRuleAndLegacyMirrors_preserveExactBehavior_TST_SET_123_2`, `boundedPref_contractAndPrivateConstructor_verified_TST_SET_123_3`), `SettingsDataStoreZoneAtomicTest.kt` (`dataStore_centralizedZoneDefaults_matchAllReadAndResetPaths_TST_SET_123_2`), `DataStoreHotPathContractTest.kt` (`3/3`), `ArchitectureConformanceContractTest.kt` (`11/11`).
- **Test Description**:
  1. *Full `TuningConfig` Round-Trip Persistence (`TST-SET-123.1`)*:
  • Construct a `TuningConfig` where all non-derived, non-hardcoded fields (including `startInAutoPauseEnabled`, `autoPauseBikeResumeDebounceSec`, `autoPauseRunResumeDebounceSec`, `autoPauseOtherResumeDebounceSec`) differ from `TuningConfig()` defaults, keeping the 7 `REQ-MAP-050` `mapFollowMe*` fields at defaults, `autoPauseSpeedThresholdKmh`/`autoPauseDebounceSec` consistent with Bike values, and `radarAutoLightControl`/`radarSmartLightAutomation` consistent with `radarLightControlMode`.
  • Invoke `saveTuningConfig(config)`, read `tuningConfigFlow.first()`, and assert via Kotlin reflection over `TuningConfig` properties that every property round-trips identically.
  2. *`BoundedPref`, Dependent Clamps, `0 -> DEFAULT` & Legacy Mirror Characterization (`TST-SET-123.2`)*:
  • Verify out-of-range values clamp identically across `mapPreferencesToConfig`, `saveTuningConfig`, and `update*` via `BoundedPref` descriptors.
  • Verify dependent clamps (`mediumDimFactor < fullDimFactor` clamps `>= clampedFullDim`, `slopeSteepThreshold < slopeFlatThreshold` clamps `>= clampedSlopeFlat`, `dfaA1 T1/T2` gap enforcement), `navigationCueDismissDurationSec == 0 -> DEFAULT`, legacy fallbacks/mirrors (`KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH`, `KEY_AUTO_PAUSE_DEBOUNCE_SEC`, `KEY_PROFILE_X_AXIS_DOMAIN`, radar modes), `TrainingApplication` cluster sync, and existing `invalidateAutoPauseCache()` behavior remain unchanged.
  3. *Centralized `SettingsDataStore` Zone Defaults & Architectural Contracts (`TST-SET-123.3`)*:
  • Verify `SettingsSnapshot.DEFAULT`, `getDefaultValue`, `calculateProportionalPowerDefaults`, `mapSettingsSnapshot`, `checkAndMigratePowerZones`, and `resetToDefaults` return identical `HR_RUN` (`132, 145, 158, 171`), `HR_BIKE` (`127, 140, 153, 166`), and `PWR_BIKE` (`149, 203, 243, 284, 324, 405`) boundaries.
  • Run `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.settings.*"` and `ArchitectureConformanceContractTest` confirming `TuningPreferencesDataStore.kt <= 2,410` LoC, non-public constructor, and zero new `runBlocking` in `SettingsDataStore.kt`.

---

### TST-SET-124: **Polar H10 Dynamic `ACC` Rate Renegotiation, Lease/Teardown-Safe Coordinator Restart & Running Dynamics Verification Suite (`ATT-9346`)** [Verified]
- **Requirement(s)**: `REQ-SET-122` (`REQ-SET-122.1`..`REQ-SET-122.4`)
- **Component**: `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarH10RunningDynamicsEstimator.kt`, `PolarPmdStreamCoordinatorTest.kt`, `PolarOnlineStreamingBridgeTest.kt`, `PolarH10RunningDynamicsEstimatorTest.kt`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`
- **Jira**: `ATT-9346`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Dynamic H10 `100 <-> 200 Hz` Renegotiation, `STRIDES` Continuity & Unsupported-Rate/Verity Isolation (`TST-SET-124.1`, `PolarOnlineStreamingBridgeTest#testH10LateRunActivation_renegotiatesAcc100To200HzPreservesStridesAndEmitsVoGct_TST_SET_124_1`, `PolarOnlineStreamingBridgeTest#testH10RapidSportFlipDuringRenegotiation_convergesToLatestSport_andUnsupported200HzHasZeroLoop_TST_SET_124_1`)*:
     • Verify when Polar H10 connects in `BSportType.UNKNOWN` or `BIKE`, initial `startAccStreaming` negotiates `100 Hz`, and when `BSportType.RUN` subsequently activates (via `SPORT_TYPE_CHANGED_BY_USER_INTENT`, `MULTISPORT_TRANSITION_INTENT`, or Tier-3 inference observed inside `processAccData()`), `PolarOnlineStreamingBridge` triggers sibling-coroutine renegotiation, releases/re-acquires `ACC_OWNER_ONLINE`, invokes `stopStreaming(ACC)`, restarts `startAccStreaming` at `200 Hz` without self-cancellation, preserves cumulative `STRIDES` & `CADENCE`, and emits valid `VERTICAL_OSCILLATION` (`5.0..13.0 cm`) and `GROUND_CONTACT_TIME` (`140..400 ms`) registered in `MySensorManager` (`ProxySensor` + named H10 sensor).
     • Verify switching `RUN -> BIKE` unregisters VO/GCT/cadence sensors and downgrades H10 `ACC` cleanly from `200 Hz -> 100 Hz`, and rapid `UNKNOWN -> RUN -> BIKE` mid-renegotiation flips converge to `100 Hz`.
     • Verify when `requestStreamSettings` omits `200 Hz` (e.g., `50/100 Hz` only), `syncCadenceSensorRegistration(true)` + repeated `processAccData()` calls perform zero restart loops; verify Polar Verity Sense stays pinned at `52 Hz` without renegotiation or VO/GCT registration.
  2. *Coordinator Single-Flight Renegotiation, Linearizable `launchStream` `preAcquire`, Atomic `slotLock` Handoff, `ACC_OWNER_ONLINE` Lease & Post-Yield Recovery (`TST-SET-124.2`, `PolarPmdStreamCoordinatorTest#testRenegotiateSlot_siblingCoroutineSurvivesCollectorSelfTriggerReleasesAccLeaseAndDedupes_TST_SET_124_2`, `PolarPmdStreamCoordinatorTest#testRenegotiateSlot_cancelledByCancelAllRenegotiationsAndCancelAllStreamsPreventsLateRelaunch_TST_SET_124_2`, `PolarPmdStreamCoordinatorTest#testRenegotiateSlot_atomicSlotLockHandoffAndOnAbortedOnCancelOrYield_TST_SET_124_2`, `PolarPmdStreamCoordinatorTest#testLaunchStream_doesNotSpeculativelyActivateSlotDuringPreAcquire_TST_SET_124_2`, `PolarOnlineStreamingBridgeTest#testH10AccRenegotiation_cancelledOnDisconnectOfflineYieldAndShutdownWithoutLateRestart_TST_SET_124_2`, `PolarOnlineStreamingBridgeTest#testH10OfflineYieldMidStopStreaming_abortsWithoutRestartDuringYieldAndRecovers200HzVoGctOnResume_TST_SET_124_2`, `PolarOnlineStreamingBridgeTest#testH10FeatureReadyDuringOfflineYield_defersAccAndRecovers200HzVoGctOnResume_TST_SET_124_2`, `PolarOnlineStreamingBridgeTest#testH10StaleAbortedRenegotiationAndConcurrentYieldResume_respectsReplacementAndLinearizesPreAcquire_TST_SET_124_2`)*:
     • Verify `PolarPmdStreamCoordinator.launchStream()` never sets `state.active = true` speculatively before `preAcquire()` succeeds; verify `renegotiateSlot()` runs on a sibling `scope` coroutine, enforces single-flight dedup, invokes `onOldSlotCancelled` before `relaunch` (`ACC_OWNER_ONLINE` release/re-acquire), performs the relaunch check/clear/`relaunch()` atomically under `slotLock` (zero TOCTOU), invokes `onAborted` when aborted without interfering with a replacement renegotiation (`!isRenegotiating(ACC)`), and preserves `BufferOverflow.DROP_OLDEST` (`capacity = 64`) and `ERROR_ALREADY_IN_STATE` recovery (`ATT-9161`).
     • Verify `cancelAllStreams()`, `deviceDisconnected()`, `pauseForOfflineSync()` (`ATT-9175`), and `shutDown()` cancel any in-flight renegotiation coroutine immediately so `relaunch` / `startAccStreaming()` is never invoked post-disconnect or while offline PFTP yield is active; verify mid-`stopStreaming()` offline yield (`disconnectOnExit = false`) and one-shot `FEATURE_POLAR_ONLINE_STREAMING` arriving during offline yield both defer ACC while yielded (Dekker store-then-load) and automatically recover `200 Hz` `ACC`, `ACC_OWNER_ONLINE`, and `VO`/`GCT` on `resumeAfterOfflineSync()`.
  3. *Estimator `resetForGap()` Recovery & Realistic Waveform End-to-End Persistence (`TST-SET-124.3`, `PolarH10RunningDynamicsEstimatorTest#testResetForGap_afterLowRate100HzBurst_recoversOn200HzAsymmetricWaveform_TST_SET_124_3`, `PolarOnlineStreamingBridgeTest#testH10LateRunActivation_renegotiatesAcc100To200HzPreservesStridesAndEmitsVoGct_TST_SET_124_1`)*:
     • Verify feeding `100 Hz` (`dt = 10 ms`) followed by a `> 500 ms` gap (`resetForGap()`) and `200 Hz` (`dt = 5 ms`) running samples (including realistic asymmetric stance/flight sternum waveforms) resets `avgDtMs` and immediately emits drift-free `VO` (`5.0..13.0 cm`) and `GCT` (`140..400 ms`) while still suppressing sustained `50/100 Hz` streams and `< 130 spm` walking GCT.
     • Verify emitted `VO` and `GCT` samples propagate through `MySensorManager` / `ProxySensor` cleanly for `WorkoutSamples.db` / CSV / FIT consumption.
  4. *Monolith Ceiling & Governance Contracts (`TST-SET-124.4`)*:
     • Verify `ArchitectureConformanceContractTest` (`11/11`, `PolarOnlineStreamingBridge.kt` `1,492/1,500` LoC), `InterfaceSignatureDriftContractTest` (`3/3`, zero public JVM signature drift), and `verify_requirement_governance.py` (`Localization Parity: N/A`).
- **Verification Evidence**: Gate 4 Bounce 3 (`ATT-9462` @ `939725f4`, `Rule 7.5`, `0` `app/` drift) — `94/94 PASS` (`0` fail, `0` err, `0` skip) across 8 targeted suites (`PolarPmdStreamCoordinatorTest` `10/10`, `PolarOnlineStreamingBridgeTest` `49/49`, `PolarH10RunningDynamicsEstimatorTest` `5/5`, `PolarOfflineGattCoordinatorCoexistenceTest` `10/10`, `PolarDualImuBoundedHeapStressTest` `1/1`, `PolarLiveRunningCadenceEstimatorTest` `5/5`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`; `11/11` verbatim `TST-SET-124` methods verified, `0` new production Kotlin warnings); `3/3` Python safety linters PASS; `--check-verified-evidence` EXIT `0`.

---

### TST-SET-125: **Never-Connected BLE Passive Workout Convergence, Scan-Assist Gating & Queue Retry Deduplication Suite (`ATT-9243`)** [Verified]
- **Requirement(s)**: `REQ-SET-123` (`REQ-SET-123.1`..`REQ-SET-123.4`)
- **Component**: `MyBTLEDevice.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, `BLEReconnectRobustnessTest.kt`, `DeviceSearchPeriodicRetryCoordinatorTest.kt`, `DeviceManagerSearchQueueTest.kt`, `MyBTLEDeviceAddressAndSearchTest.kt`, `MyBTLEDeviceLifecycleTest.kt`, `BTLEHeartRateDeviceTest.kt`, `DetailedDesignParityContractTest.kt`, `SystemLiveTrackingRequirementsContractTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-9243`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Never-Connected Workout Passive Convergence, Multi-Sensor Quota & `READY -> TRACKING` Edge (`TST-SET-125.1`, `BLEReconnectRobustnessTest#testSearchTimeout_duringTrackingAndPaused_clearsSearchingAndReleasesQueueWhilePersistingReconnect`, `BLEReconnectRobustnessTest#testNeverConnectedThreeAbsentSensors_duringWorkout_convergePassiveAndUpgradeOnWakeUp_TST_SET_125_1`, `BLEReconnectRobustnessTest#testSearchTimeout_readyToTrackingEdge_replacesNonAutoConnectGattAndGuardsConcurrentRaces_TST_SET_125_1`)*:
     • Verify for `3` absent never-connected paired BLE sensors (`!mHasConnectedInSession`) during `TrackingMode.TRACKING` and `PAUSED` that initial `startSearching()` consumes `1` scan per device (`3 <= MAX_SCANS_IN_WINDOW = 4`, `0` scan-quota throttles), and upon `mSearchTimeoutRunnable` each sensor transitions `mState = State.DISCONNECTED`, clears `isSearching`, sets `mIsBackgroundReconnecting = true`, holds passive `connectGatt(..., autoConnect = true, ..., TRANSPORT_LE)`, cancels and does NOT schedule `mReconnectRunnable`, and broadcasts `SEARCHING_STOPPED_FOR_ONE_INTENT(false)`.
     • Verify the `READY -> TRACKING` transition edge: Try 1 starts in `TrackingMode.READY` (opening a direct `autoConnect = false` `BluetoothGatt`), `TrackingMode` changes to `TRACKING` before timeout, and `mSearchTimeoutRunnable` atomically closes/replaces the non-`autoConnect` handle with passive `connectGatt(..., autoConnect = true, ..., TRANSPORT_LE)` without scheduling `mReconnectRunnable` and guarding against concurrent `shutDown` / `STATE_CONNECTED`.
     • Verify mid-ride passive wake-up: once OS-managed `autoConnect = true` delivers `STATE_CONNECTED (GATT_SUCCESS)`, `mHasConnectedInSession` flips to `true`, `mCurrentReconnectDelayMs` resets to `1,000 ms`, and a subsequent mid-workout drop triggers full fast `1s -> 2s -> 4s -> 8s -> 16s` reconnect + active scan-assist.
  2. *Scan-Assist Gating, `attemptBackgroundReconnect` Timeout Skipping, Never-Connected Disconnect Floor & Silent-HR Preservation (`TST-SET-125.2`, `BLEReconnectRobustnessTest#testNeverConnectedWorkoutDisconnect_floorsDelay60sAndSkipsScanAssistAndTimeout_TST_SET_125_2`, `MyBTLEDeviceAddressAndSearchTest#testScanAssistance_onScanResult_connectsDuringDecoupledBackgroundReconnect`, `MyBTLEDeviceLifecycleTest#testResumeGattOperations_whileBackgroundReconnecting_preservesNonBlockingState`, `BTLEHeartRateDeviceTest`)*:
     • Verify a spurious `onConnectionStateChange(STATE_DISCONNECTED, status = 133/8)` on a never-connected sensor during `TRACKING`/`PAUSED` floors `mReconnectRunnable` delay at `>= 60_000 ms`, and running `attemptBackgroundReconnect()` (including via `resumeGattOperations()`) sets `mIsBackgroundReconnecting = true`, stays `State.DISCONNECTED` (`isSearching == false`), skips `mSearchTimeoutRunnable`, adds `0` scans to `sScanTimestamps`, and opens passive `connectGatt(..., autoConnect = true, ..., TRANSPORT_LE)`.
     • Verify a previously connected sensor (`mHasConnectedInSession == true`, including `BTLEHeartRateDevice` `BleHrmSilentConnectionWatchdog` `triggerSilentConnectionReconnect()`) retains `mSearchTimeoutRunnable`, active `startScanAssistance()`, and fast `1s -> 2s -> 4s -> 8s -> 16s -> ...` backoff.
     • Verify `TrackingMode.READY` (`!mHasConnectedInSession && !isMidSessionOrWorkoutActive()`) retains `mSearchTimeoutRunnable` in `attemptBackgroundReconnect()`, `1s -> 2s -> 4s -> ...` disconnect backoff, and clean `disconnectFromGatt()` termination on search timeout without scheduling `mReconnectRunnable`.
  3. *`DeviceSearchPeriodicRetryCoordinator` Keep-Alive Skip & `deviceTries` Cleanup (`TST-SET-125.3`, `DeviceSearchPeriodicRetryCoordinatorTest#testHandleSearchStopped_keepAliveDevice_removesDeviceTriesAndSkipsTries2ToN_TST_SET_125_3`, `DeviceManagerSearchQueueTest#testThreeAbsentKeepAliveDevices_withTries3_searchedOnceAndDeviceTriesCleared_TST_SET_125_3`)*:
     • Verify when `!success && current.shouldKeepAliveOnSearchTimeout() == true` with `tries = 3` (or `tries = 1`), `handleSearchStoppedForCurrentDevice()` removes `current` from `deviceTries`, does NOT re-enqueue `current` into `searchQueue`, does NOT schedule periodic re-search, does NOT call `detachAndGiveUpDevice`, and advances the queue immediately (`3` absent keep-alive BLE devices perform strictly `1` search per device, `0` tries `2..3` re-enqueues).
     • Verify when `current.shouldKeepAliveOnSearchTimeout() == false` (`READY` startup), `tries = 3 -> 2 -> 1` re-enqueue and `tries <= 1` periodic re-search / `detachAndGiveUpDevice` invariants remain unchanged.
  4. *Detailed Design Parity, System Traceability & Architecture Contracts (`TST-SET-125.4`, `DetailedDesignParityContractTest`, `SystemLiveTrackingRequirementsContractTest`, `ArchitectureConformanceContractTest`)*:
     • Verify `DetailedDesignParityContractTest` (`3/3`), `SystemLiveTrackingRequirementsContractTest` (`4/4`), `ArchitectureConformanceContractTest` (`11/11`; `DeviceManager.java <= 1,708` LoC and `PolarOnlineStreamingBridge.kt <= 1,500` LoC untouched; `MyBTLEDevice.MAX_RECONNECT_DELAY_MS == 16000L` and `isMidSessionOrWorkoutActive()` preserved), and `verify_requirement_governance.py --check-living-doc-layout` exit `0` (`Localization Parity: N/A`).
- **Verification Evidence**: Gate 4 (`ATT-9483` @ `85386e63`, `Rule 7.5`, `0` `app/` drift) — `88/88 PASS` (`0` fail, `0` err, `0` skip) across 9 Tier-1 targeted suites (`BLEReconnectRobustnessTest` `16/16`, `MyBTLEDeviceAddressAndSearchTest` `11/11`, `MyBTLEDeviceLifecycleTest` `14/14`, `BTLEHeartRateDeviceTest` `16/16`, `DeviceSearchPeriodicRetryCoordinatorTest` `6/6`, `DeviceManagerSearchQueueTest` `7/7`, `DetailedDesignParityContractTest` `3/3`, `SystemLiveTrackingRequirementsContractTest` `4/4`, `ArchitectureConformanceContractTest` `11/11`; `0` new production compiler warnings); `3/3` Python safety linters PASS; `--check-verified-evidence` EXIT `0`.

---

### TST-SET-126: **Shared `CscRevolutionTracker` & `UINT16` Event-Time Rollover Verification Suite** (`ATT-6042`) [Verified]
- **Requirement(s)**: `REQ-SET-124` (`REQ-SET-124.1`–`REQ-SET-124.4`)
- **Component**: `CscRevolutionTracker.kt`, `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`, `CscRevolutionTrackerTest.kt`, `BTLEMeasurementParsingTest.kt`, `HardwareHalIngestionIntegrationTest.kt`
- **Jira**: `ATT-6042` | **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Pure-JVM `CscRevolutionTracker` Rollover & Boundary Unit Tests (`TST-SET-126.1`, `CscRevolutionTrackerTest#testWheel_uint16EventTimeRollover_csc1024AndCps2048_computesWithoutDrop`, `CscRevolutionTrackerTest#testCrank_uint16EventTimeRollover_computesWithoutDrop`, `CscRevolutionTrackerTest#testWheel_uint32RevolutionWrap_andCumulativeDistance_preservesUnsignedDelta`, `CscRevolutionTrackerTest#testCrank_uint16RevolutionWrap_calculates120Rpm`, `CscRevolutionTrackerTest#testWheel_identicalTimestamps_zeroesSpeedAndNullsPaceOnFourthPacket_thenRecovers`, `CscRevolutionTrackerTest#testCrank_identicalTimestamps_zeroesCadenceOnFourthPacket_thenRecovers`, `CscRevolutionTrackerTest#testWheel_advancingTimeWithZeroRevolutions_omitsPaceUpdate`, `CscRevolutionTrackerTest#testCrank_implausibleCadenceOver250Rpm_isIgnoredAndUpdatesBaseline`, `CscRevolutionTrackerTest#testReset_clearsAllBaselinesAndIdenticalCounters`, `CscRevolutionTrackerTest#testConstructorValidation_rejectsNonPositiveWheelResolution`, `CscRevolutionTrackerTest#testConstructorValidation_rejectsNonPositiveMaxIdenticalTicks`)*:
     • Verify `UINT16` event-time rollover (`lastEventTime = 65000 -> eventTime = 500` yields `timeDiff = 1036`, and `0xFF00 -> 0x0100` yields `512`) for both `1024 Hz` (CSC wheel/crank) and `2048 Hz` (CPS wheel) without dropping the wrap sample.
     • Verify `UINT32` wheel revolution wrap (`0xFFFFFFFE -> 2`) and `UINT16` crank revolution wrap (`65535 -> 1` $\rightarrow$ `120.0 rpm` at `1024` ticks), `MAX_IDENTICAL = 4` identical-time coasting (`timeDiff == 0` zeroes speed + `null` pace / zeroes cadence on 4th identical packet), `revDiff == 0` advancing wheel time omitting pace update (no `Infinity`), `> 250.0` rpm rejection still updating baseline, and `reset()` restoring initial state.
  2. *Driver Delegation & Null-Sensor Parity Tests (`TST-SET-126.2`, `BTLEMeasurementParsingTest#testBikeDevice_uint16WheelAndCrankEventTimeRollover_computesSpeedDistanceCadenceAndNotifiesWheel`, `BTLEMeasurementParsingTest#testBikePower_uint16WheelAndCrankEventTimeRollover_computes2048HzSpeedCadenceAndOmitsNotifyWheel`, `BTLEMeasurementParsingTest#testBikeDevice_and_BikePower_identicalEventTimeZeroesAfterFourPackets`, `BTLEMeasurementParsingTest#testBikeSpeedOnly_and_BikeCadenceOnly_ignoreMissingSensorsWithoutCrash`)*:
     • Verify all existing `ATT-6162` (`TST-CON-024.1`–`.4`) and `TST-CON-005` tests pass unchanged; verify CSC (`BTLEBikeDevice` `1024 Hz`) and CPS (`BTLEBikePowerDevice` `2048 Hz`) `UINT16` wheel & crank event-time rollover tests (`lastEventTime = 65000 -> eventTime = 500`, `timeDiff = 1036`), `MAX_IDENTICAL = 4` identical-time zeroing, single-sensor subclass null-safety (`BTLEBikeSpeedDevice`, `BTLEBikeCadenceDevice`), and `notifyWheelRevolutions` parity (`BTLEBikeDevice` calls it, `BTLEBikePowerDevice` omits it).
  3. *Targeted Regression & Contract Hygiene (`TST-SET-126.3`)*:
     • Run `CscRevolutionTrackerTest`, `BTLEMeasurementParsingTest`, `HardwareHalIngestionIntegrationTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DeadCodeEliminationContractTest`, and `verify_requirement_governance.py` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Gate 4 (`ATT-9493` @ `a49ad12d`, `Rule 7.5`, `0` `app/` drift) — Stage 4 `55/55 PASS` (`0` fail, `0` err, `0` skip) across 6 suites (`CscRevolutionTrackerTest` `11/11`, `BTLEMeasurementParsingTest` `19/19`, `HardwareHalIngestionIntegrationTest` `5/5`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, `DeadCodeEliminationContractTest` `6/6`) + Gate 4 independent `35/35 PASS` (`--rerun`, `0` new warnings); Python safety & baseline checks PASS; `docs/engineering/walkthroughs/ATT-6042_walkthrough.md`.

---

### TST-SET-127: **Workout Details Polar Retry Sync Unpaired Sensor Guard, Hint & Reactivity Verification Suite** (`ATT-9509`) [Verified]
- **Requirement(s)**: `REQ-SET-125` (`REQ-SET-125.1`–`REQ-SET-125.4`)
- **Component**: `DeviceDataRepository.kt`, `PolarH10RetrySyncBanner.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `DeviceDataRepositoryPolarPairingTest.kt`, `PolarH10RetrySyncBannerTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-9509` | **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Test Description**:
  1. *Encapsulated `DeviceDataRepository.isPolarRetrySensorPaired(...)` Unit Tests (`TST-SET-127.1`, `DeviceDataRepositoryPolarPairingTest#pairedTargetVeritySensor_returnsTrue_byPolarIdAndMac`, `DeviceDataRepositoryPolarPairingTest#unpairedTargetSensor_withRetainedRowPairedZero_returnsFalse`, `DeviceDataRepositoryPolarPairingTest#deletedTargetSensor_returnsFalse`, `DeviceDataRepositoryPolarPairingTest#renamedPairedSensor_matchesPersistedPolarIdInCapabilityStore`, `DeviceDataRepositoryPolarPairingTest#siblingPolarIsolation_pairedH10DoesNotMaskUnpairedVeritySense`, `DeviceDataRepositoryPolarPairingTest#nullOrBlankPolarDeviceId_usesManufacturerAwareFamilyFallback`, `DeviceDataRepositoryPolarPairingTest#rePairingFlip_transitionsFromFalseToTrueImmediately`)*:
     • Verify paired target Polar Verity Sense / H10 (matched by 8-hex ID via `PolarOfflineCapabilityStore`, `extractPolarId`, MAC address, or device name) returns `true`.
     • Verify unpaired target (`PAIRED = 0`, row retained in `DevicesDatabaseManager`) returns `false` (explicitly checking `isPaired(dev.id)` rather than unfiltered cache rows).
     • Verify deleted target sensor (no matching row) returns `false`.
     • Verify sibling sensor isolation: unpaired Verity Sense + paired H10 returns `false` for the Verity Sense `polarDeviceId` (and vice versa).
     • Verify `null`/blank `polarDeviceId` falls back strictly to matching paired family passing `manufacturer` to `isPolarVeritySenseDevice`/`isPolarH10Device`.
     • Verify re-pairing flip (`PAIRED: 0 -> 1`) immediately transitions `isPolarRetrySensorPaired(...)` from `false` to `true`.
  2. *Behavioral Compose UI & Reactivity Tests (`TST-SET-127.2`, `PolarH10RetrySyncBannerTest#unpairedVeritySensor_disablesSyncNowKeepsDismissEnabledAndShowsHintOverStaleError`, `PolarH10RetrySyncBannerTest#unpairedH10Sensor_disablesSyncNowAndShowsH10UnpairedHint`, `PolarH10RetrySyncBannerTest#initialAsyncPairingCheck_avoidsFrame0FalseUnpairedFlicker_thenDisablesWhenUnpaired`, `PolarH10RetrySyncBannerTest#rePairingSensorOnResume_clearsHintReEnablesSyncNowAndLaunchesSync`, `PolarH10RetrySyncBannerTest#rePairingViaDeviceDataRepositoryAllDevices_reactivelyReEnablesSyncNow`, `PolarH10RetrySyncBannerTest#captureLightDarkUnpairedAndPairedBannerPng_rule85`)*:
     • Verify unpaired state (`isSensorPaired = false`) disables *"Jetzt synchronisieren"*, keeps *"Ignorieren"* (`Dismiss`) enabled, displays the model-specific localized unpaired hint (`polar_verity_retry_sync_unpaired_hint` / `polar_h10_retry_sync_unpaired_hint`), and gives the unpaired hint precedence over any stale generic `errorMessage`.
     • Verify paired state (`isSensorPaired = true`) enables *"Jetzt synchronisieren"* and hides the unpaired hint.
     • Verify `initialValue = null` async loading avoids Frame-0 false-unpaired flicker before the initial pairing check completes.
     • Verify re-pairing reactivity (`allDevices` update and `ON_RESUME` tick flipping `false -> true`) clears the unpaired hint, re-enables *"Jetzt synchronisieren"*, and executes `PolarRetrySyncCoordinator.startSync(...)` on tap.
     • Verify existing `PolarH10RetrySyncBannerTest` tests (`syncNow_survivesBannerLeavingAndReenteringCompositionWithoutForgottenScopeException`, `syncNow_failureDisplaysLocalizedErrorMessage`, `syncNow_completionEmitsWorkoutIdForTelemetryRefresh`) pass cleanly with explicit paired state (`isSensorPairedOverride = true`).
  3. *9-Locale Parity & Architecture Contracts (`TST-SET-127.3`)*:
     • Run `TranslationParityTest` verifying `polar_h10_retry_sync_unpaired_hint` & `polar_verity_retry_sync_unpaired_hint` across all 9 `values*/strings_devices.xml` locales (`EN, DE, ES, FR, IT, JA, NL, PL, PT`, zero inline emojis).
     • Run `ArchitectureConformanceContractTest`, `UiReflectionOnlyTestAuditContractTest`, and `verify_requirement_governance.py --check-repo-encapsulation` confirming zero direct DB imports in `ui/aftermath/`, zero `*DatabaseManager`/`Cursor` getters, and untouched monoliths (`DevicesDatabaseManager.java`, `WorkoutRepository.kt`).
  4. *Visual Screenshot & Live Emulator Verification (`TST-SET-127.4`, `Rule 8.5` & `emulator-5554`)*:
     • Capture Light & Dark mode PNG screenshots of the unpaired Polar Verity Sense & H10 retry sync banner states (`/tmp/att9509_verify/ATT-9509_unpaired_retry_banner_light_dark.png`), inspect via `read_file` against the 4-point Visual Self-Inspection Checklist, and verify live re-pair re-enabling on `emulator-5554` (`com.atrainingtracker.debug`).
- **Verification Evidence**: Gate 4 (`ATT-9562` @ `a336463f`, `Rule 7.5`, `0` `app/` drift) — `45/45 PASS` (`0` fail, `0` err, `0` skip) across 6 Tier-1 suites (`DeviceDataRepositoryPolarPairingTest` `7/7`, `PolarH10RetrySyncBannerTest` `9/9`, `PolarRetrySyncCoordinatorTest` `3/3`, `TranslationParityTest` `11/11`, `ArchitectureConformanceContractTest` `11/11`, `UiReflectionOnlyTestAuditContractTest` `4/4`; `0` new production warnings); `4/4` Python safety linters & governance checks PASS; `--check-verified-evidence` EXIT `0`; `Rule 8.5` Light/Dark PNG (`/tmp/att9509_verify/ATT-9509_unpaired_retry_banner_light_dark.png`) certified via `read_file`; live `emulator-5554` deployment & screencap audit scheduled in Stage 6 Cold Neon Visual Review (`Rule 3.3`); `docs/engineering/walkthroughs/ATT-9509_walkthrough.md`.

---

### TST-SET-128: **Polar Verity Sense Workout PPI Gating, Stale/Flatline HR/RR Clearing & Primary HR Arbitration Verification Suite** (`ATT-9345`) [Verified]
- **Requirement(s)**: `REQ-SET-126` (`REQ-SET-126.1`–`REQ-SET-126.4`)
- **Component**: `PolarHrStreamHealthMonitor.kt`, `PrimaryHrSensorArbitrator.kt`, `HrSensorHealthProvider.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `MySensorManager.java`, `BTLEHeartRateDevice.java`, `my_btle_device.md`, `PolarHrStreamHealthMonitorTest.kt`, `PrimaryHrSensorArbitratorTest.kt`, `PolarOnlineStreamingBridgeTest.kt`, `MySensorManagerPriorityTest.kt`, `BTLEHeartRateDeviceTest.kt`
- **Jira**: `ATT-9345` | **Priority**: Critical | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Pure-JVM `PolarHrStreamHealthMonitorTest` (`TST-SET-128.1`)*:
     • Verify `hr <= 0` or lost contact (`contactStatusSupported && !contactStatus`) NEVER counts as a valid HR packet (does not disarm `silentHrWatchdog`) and transitions to `shouldClearHr = true` (`null`) after the bounded zero/no-contact window (`10 s`).
     • Verify HR staleness timeout (`> 15 s` since last valid `hr > 0`) clears HR & RR to `null` (no infinite latching of `79 bpm` or `659 ms`).
     • Verify sustained `ARTIFACT_GAP`-only PPI/RR bursts (`>= 10 s` without `ARTIFACT_NORMAL`) signal `shouldClearRr = true` (`null`).
     • Verify constant-value HR flatline (`>= 60 s` identical `hr > 0`, e.g., `79 bpm`) and rolling `>= 95%` optical artifact saturation mark the sensor degraded, emit cooldown-bounded recovery action (stop Verity PPI + re-subscribe HR), and automatically recover to `HEALTHY` as soon as dynamic HR (`±1 bpm` change) resumes.
  2. *Pure-JVM `PrimaryHrSensorArbitratorTest` & `MySensorManager` Arbitration (`TST-SET-128.2`, `PrimaryHrSensorArbitratorTest`, `MySensorManagerPriorityTest`)*:
     • Verify healthy Polar H10 (ECG) beats healthy Polar Verity Sense (optical PPG) regardless of registration order (including Verity Sense registering first).
     • Verify healthy Polar Verity Sense (optical PPG) beats stale, null, or degraded Polar H10 (failover on H10 drop/staleness).
     • Verify healthy Polar H10 beats frozen/flatlined (`79 bpm`) or `100%`-artifact-rate Polar Verity Sense, and re-arbitrates immediately via `MySensorManager.reevaluatePrimaryHrSensor()` without holding `MySensorManager.this` during `ProxySensor.setSourceSensor(...)` (`REQ-SEN-021.3`).
     • Verify when ALL registered HR sensors are `STALE_OR_NULL`, the highest-modality sensor remains bound to `ProxySensor` (preventing spurious `mSensorsSensor` drop while emitting `null`).
     • Verify ANT+ HRM ranks between ECG BLE and Optical PPG (`ECG < ANT+ < Optical PPG < Other`).
  3. *`PolarOnlineStreamingBridgeTest` & `BTLEHeartRateDeviceTest` Lifecycle Integration (`TST-SET-128.3`)*:
     • Verify Verity Sense `startPpiStreaming` runs in `TrackingMode.READY`/`IDLE` (`ATT-9176` regression preserved), is skipped when connecting in `TRACKING`/`PAUSED`, and is explicitly stopped via `api.stopStreaming(sessionId, PmdMeasurementType.PPI)` on `READY -> TRACKING` (`TRACKING_STATE_CHANGED`) without interrupting `HR`, `ACC`, or `GYRO`.
     • Verify `processHrData` with `sample.hr == 0` / lost contact does NOT disarm `silentHrWatchdog`, clears `mHeartRateSensor` to `null` after bounded persistence, and triggers `reevaluatePrimaryHrSensor()`.
     • Verify `BTLEHeartRateDevice` `heartRate == 0` does not disarm `mSilentHrWatchdog` and clears stale HR cleanly.
  4. *Monolith, Signature, Detailed-Design Parity & Emulator Verification (`TST-SET-128.4`)*:
     • Run `ArchitectureConformanceContractTest` (`PolarOnlineStreamingBridge.kt <= 1,500`, `DeviceManager.java`/`TrackerService.java`/`DevicesDatabaseManager.java`/`PolarVeritySenseOfflineController.kt` untouched), `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest` (`my_btle_device.md`), `BleHrmSilentConnectionWatchdogTest`, `PolarPpiStreamProcessorTest`, and verify APK install/runtime stability on `emulator-5554` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Gate 4 Bounce 1 (`ATT-9575` @ `1099f4a9`, `Rule 7.5`, `0` `app/` drift) — `130/130 PASS` (`0` fail, `0` err, `0` skip) across 11 Tier-1 suites (`PolarHrStreamHealthMonitorTest` `7/7` [`shouldStreamVerityPpi_allowsRestingModesAndBlocksWorkoutModes`, `onHrSample_zeroAndLostContactRejectedAndClearedAfterTenSeconds`, `evaluateStaleness_clearsHrAndRrAfterFifteenSecondsSilenceWithBoundedRecovery`, `onRrSample_clearsLatchedRrAfterTenSecondsOfArtifactOnlyBeatsAndResetsOnCleanBeat`, `onHrSample_flatlineRequiresBothDurationAndMinSamplesAndSuppressesRestingSteadyHr`, `resetRrAndOpticalArtifactState_clearsPreRunOpticalSaturation`, `nextCheckDelayMs_shrinksAcrossConsecutiveInvalidPacketsWithoutDrift`], `PrimaryHrSensorArbitratorTest` `6/6` [`selectBestHrSensor_prefersHealthyEcgOverHealthyOpticalRegardlessOfRegistrationOrder`, `selectBestHrSensor_failsOverToHealthyVerityWhenH10IsStaleOrDegraded`, `selectBestHrSensor_prefersHealthyH10OverDegradedOrFlatlinedVerity`, `selectBestHrSensor_enforcesFullModalityOrderEcgAntOpticalOther`, `selectBestHrSensor_retainsHighestModalityWhenAllCandidatesAreStaleOrNull`, `selectBestHrSensor_handlesNonRelaxedMockStubsWithoutThrowing`], `PolarOnlineStreamingBridgeTest` `56/56` [`testVeritySensePpi_gatedToRestingAndExplicitlyStoppedOnWorkoutEntryWithoutInterruptingImu`, `testProcessHrData_zeroOrLostContactDoesNotDisarmWatchdogAndClearsAfterTenSeconds`, `testProcessPpiData_sustainedArtifactGapClearsLatchedRrSensor`, `testProcessPpiData_droppedInTrackingModeWithoutReLatchingRr`, `testRecoverHrStreamAndWorkoutConnect_forceStopsOrphanedFirmwarePpiEvenWhenNotLocallyStreaming`, `testStartPpiCollection_abortsIfTrackingStartsAcrossGetAvailableOnlineStreamDataTypes`, `testHrStalenessTimer_rearmsAfterOfflineYieldResume`], `PolarPmdStreamCoordinatorTest` `11/11` [`testOneShotTimer_supersededTimerNeverInvokesStaleOnElapsed`], `MySensorManagerPriorityTest` `8/8` [`hrPriority_prefersHealthyEcgOverOpticalRegardlessOfRegistrationAndSwitchesDynamicallyOutsideLock`], `BTLEHeartRateDeviceTest` `18/18` [`testParseHeartRateMeasurement_zeroAndLostContactPreserveWatchdogClearAfterTenSecondsAndReevaluatePrimaryHr`, `testParseHeartRateMeasurement_lostContactOrZeroWithRrFlagClearsRrAndDoesNotDispatchRrBeats`], `BleHrmSilentConnectionWatchdogTest` `3/3`, `PolarPpiStreamProcessorTest` `4/4`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, `DetailedDesignParityContractTest` `3/3`; `0` new production warnings); `4/4` Python safety linters PASS; `--check-verified-evidence` EXIT `0`; independent live `emulator-5554` verification scheduled in Stage 6 Cold Neon Review (`Rule 3.3`); `docs/engineering/walkthroughs/ATT-9345_walkthrough.md`.

---

### TST-SET-129: **`EditWorkoutScreen` Polar Pending Retry Sync Banner, Dismiss & Refresh Verification Suite** (`ATT-9174`) [Verified]
- **Requirement(s)**: `REQ-SET-127` (`REQ-SET-127.1`–`REQ-SET-127.3`)
- **Component**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `PolarH10RetrySyncBanner.kt`, `EditWorkoutPolarRetrySyncUiTest.kt`, `EditWorkoutViewModelTest.kt`
- **Jira**: `ATT-9174` | **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Test Description**:
  1. *Behavioral Compose UI Tests (`TST-SET-129.1`, `EditWorkoutPolarRetrySyncUiTest#editWorkout_whenPolarSyncPendingFalse_hidesBanner`, `EditWorkoutPolarRetrySyncUiTest#editWorkout_whenPolarSyncPendingTrue_rendersVerityBannerTriggersCoordinatorAndRefreshesOnCompletion`, `EditWorkoutPolarRetrySyncUiTest#editWorkout_whenStopTimeFastFailMarksPolarPendingAfterOpen_reactivelyMountsBanner`, `EditWorkoutPolarRetrySyncUiTest#editWorkout_dismissPolarBanner_hidesBannerClearsCoordinatorAndPersistsDismiss`, `EditWorkoutPolarRetrySyncUiTest#editWorkout_unpairedPolarSensor_showsUnpairedHintDisablesSyncNowAndKeepsDismissEnabled`, `EditWorkoutPolarRetrySyncUiTest#editWorkout_captureLightDarkPolarRetryBannerPng_rule85`)*:
     • Verify banner is hidden when `polarSyncPending == false`, renders flush inside `EditWorkoutScreen` when `polarSyncPending == true`, and reactively mounts when post-processing fast-fail flips `polarSyncPending` to `true` after `EditWorkoutScreen` opens.
     • Verify tapping **"Sync Now"** launches `PolarRetrySyncCoordinator`, disables controls while syncing, triggers `repository.refreshWorkout(workoutId)` on completion, hides the banner when `polarSyncPending` becomes `false`, and preserves unsaved user edits.
     • Verify tapping **"Dismiss"** hides the banner immediately, persists `repository.dismissPolarSyncPending(workoutId)`, and ignores stale `allWorkouts` snapshots.
     • Verify unpaired Polar sensor state renders `ATT-9509` unpaired hint, disables **"Sync Now"**, and keeps **"Dismiss"** enabled.
  2. *`EditWorkoutViewModel` Dismiss & Completion Refresh Unit Tests (`TST-SET-129.2`, `TST-SET-129.3`, `EditWorkoutViewModelTest#testDismissPolarSyncPending_clearsStatePersistsAndSurvivesStaleRefresh_tstSet129_2`, `EditWorkoutViewModelTest#testPolarRetrySyncCompletion_refreshesMatchingWorkoutAndPreservesUserEdits_tstSet129_3`)*:
     • Verify `dismissPolarSyncPending()` updates `_workoutData`, delegates to `WorkoutRepository`, and prevents stale `allWorkouts` refresh resurrection.
     • Verify `PolarRetrySyncCoordinator.completedWorkoutEvents` refreshes only matching `workoutId`, updates summary stats, hides the banner, and preserves all user edits.
  3. *Visual Screenshot & Live `emulator-5554` Verification (`TST-SET-129.4`, `Rule 8.5` & `Rule 9.3`)*:
     • Capture Light/Dark Compose PNG (`ATT-9174_edit_workout_polar_retry_banner_light_dark.png`) and live `emulator-5554` screencaps before and after Dismiss (`ATT-9174_emulator_edit_workout_banner.png`, `ATT-9174_emulator_edit_workout_after_dismiss.png`), inspect all via `read_file`, verify DB persistence (`polarSyncPending = 0`) and clean `logcat`.
- **Verification Evidence**: `65/65 PASS` (`0` fail, `0` err, `0` skip) across 10 Tier-1 suites (`EditWorkoutPolarRetrySyncUiTest` `6/6`, `EditWorkoutViewModelTest` `16/16`, `PolarH10RetrySyncBannerTest` `9/9`, `PolarRetrySyncCoordinatorTest` `3/3`, `EditWorkoutLayoutContractTest` `1/1`, `EditWorkoutClassificationLayoutContractTest` `3/3`, `EditWorkoutFieldsLayoutTest` `3/3`, `ArchitectureConformanceContractTest` `11/11`, `UiReflectionOnlyTestAuditContractTest` `4/4`, `RepositoryUiCleanlinessContractTest` `9/9`); Light/Dark Compose PNG and live `emulator-5554` before/after Dismiss screenshots verified via `read_file`; evidence bundle under `docs/engineering/test_evidence/tickets/ATT-9174/` and deliverable `docs/engineering/tickets/ATT-9174.md`.

---

### TST-SET-130: **Preference/DataStore Singleton Encapsulation, Scope Reuse & Fallback Isolation Verification Suite** (`ATT-8121`) [Verified]
- **Requirement(s)**: `REQ-SET-128` (`REQ-SET-128.1`–`REQ-SET-128.4`)
- **Component**: `SettingsDataStore.kt`, `MyPreferenceManager.kt`, `ProFeatureManager.kt`, `ATrainingTrackerMap.kt`, `PreferenceSingletonsLifecycleTest.kt`
- **Jira**: `ATT-8121` | **Priority**: High | **Type**: Non-Functional | **Verification Method**: Unit
- **Test Description**:
  1. *Constructor Privatization & `applicationContext` Normalization (`TST-SET-130.1`, `PreferenceSingletonsLifecycleTest#testSettingsDataStore_constructorIsPrivateAndNormalizesActivityContext`, `PreferenceSingletonsLifecycleTest#testMyPreferenceManager_constructorIsPrivateSharesProcessScopeAndReusesSingleton`, `PreferenceSingletonsLifecycleTest#testProFeatureManager_constructorIsPrivateNormalizesActivityContextAndPreservesJvmStatic`)*:
     • Reflectively assert zero non-synthetic public constructors on `SettingsDataStore`, `MyPreferenceManager`, and `ProFeatureManager`, and preserve `@JvmStatic` on `ProFeatureManager.getInstance`.
     • Invoke `getInstance(mockActivity)` and `getInstance(mockApplication)` and assert identical singleton identity (`assertSame`) and `applicationContext` normalization (never retaining `Activity`).
  2. *`MyPreferenceManager` Shared Scope Reuse & Test-Scope Cancellation (`TST-SET-130.2`, `PreferenceSingletonsLifecycleTest#testMyPreferenceManager_constructorIsPrivateSharesProcessScopeAndReusesSingleton`, `PreferenceSingletonsLifecycleTest#testSettingsDataStore_createForTestingNormalizesContextAndSupportsTestScopeCancellation`, `WorkoutClustersSelectableMarkersTest`, `TelemetryChartStackVisibilityTest`)*:
     • Assert repeated `MyPreferenceManager.getInstance`/`createForTesting` invocations share one process-wide default `CoroutineScope`/`SupervisorJob` without allocating orphaned scopes, and verify injected test `CoroutineScope` cancellation via `createForTesting`.
  3. *`InMemoryPreferencesDataStore` Fallback Upgrade & `setInstanceForTesting` Pinning (`TST-SET-130.3`, `PreferenceSingletonsLifecycleTest#testHasRealFilesDir_rejectsNullEmptyAndThrowingAndAcceptsRealDirectory`, `PreferenceSingletonsLifecycleTest#testSettingsDataStore_fallbackSingletonUpgradesOnRealFilesDirCancelsDiscardedScopeAndRespectsOverride`, `PreferenceSingletonsLifecycleTest#testMyPreferenceManager_fallbackSingletonUpgradesOnRealFilesDirWithoutCancellingSharedScope`)*:
     • Assert `hasRealFilesDir` rejects `null`, `File("")`, and throwing mocks; assert an auto-created unmocked-JVM `InMemoryPreferencesDataStore` singleton upgrades cleanly when a real `filesDir` context calls `getInstance` (cancelling discarded `SettingsDataStore` fallback scope while preserving `MyPreferenceManager.sharedAppScope`), and explicit `setInstanceForTesting(custom)` overrides remain pinned until reset to `null`.
  4. *Dead Collector Audit & Migrated Suite Regression (`TST-SET-130.4`, `TuningPreferencesDataStoreLifecycleTest`, `DataStoreHotPathContractTest#testSettingsDataStore_readsDoNotContainRunBlocking`, `ArchitectureConformanceContractTest`)*:
     • Verify `ATrainingTrackerMap.kt` contains zero dead `TuningPreferencesDataStore` collector references and run targeted Gradle tests across all 34 suites plus live `emulator-5554` smoke verification.
- **Verification Evidence**: Tier-1 targeted run `231/231 PASS` (`0` fail, `0` err, `0` skip) across 34 suites (`PreferenceSingletonsLifecycleTest` `7/7`, `TuningPreferencesDataStoreLifecycleTest` `2/2`, `DataStoreHotPathContractTest#testSettingsDataStore_readsDoNotContainRunBlocking` `1/1`, `ArchitectureConformanceContractTest` `11/11`, `ProFeatureManagerTest` `7/7`, `GarageLeagueDetectorTest` `16/16`, `SettingsDataStoreZoneAtomicTest` `11/11`, `SettingsDataStoreJavaHelperNonBlockingTest` `7/7`, `SettingsDataStorePowerZonesTest` `6/6`, `SettingsDataStoreWeightTest` `6/6`, `SettingsDataStoreZoneGaugeTest` `2/2`, `SettingsDataStoreBaselinesTest` `8/8`, `SettingsDataStoreConfiguredTest` `8/8`, `BatterySaverModelPureTest` `5/5`, `AthleteMetricsRepositorySyncTest` `3/3`, `TrackingViewModelMapStateTest` `6/6`, `TrackingViewModelGridTest` `7/7`, `TrackingViewModelHrvTest` `4/4`, `TrackingTabConfigZoneDisplayTest` `3/3`, `RoutesViewModelTest` `6/6`, `RoutesViewModelFilterTest` `6/6`, `PeriodsViewModelTest` `16/16`, `PeriodPrimaryRegionSelectionTest` `4/4`, `WorkoutSummariesViewModelFilterTest` `11/11`, `EditWorkoutViewModelTest` `16/16`, `SegmentListViewModelTest` `4/4`, `WorkoutClustersViewModelTest` `19/19`, `WorkoutClustersSelectableMarkersTest` `1/1`, `TrackOnMapClusterActionViewModelTest` `4/4`, `TrackOnMapViewModelTelemetryTest` `2/2`, `TrackOnMapAftermathViewModelTest` `10/10`, `TrackOnMapAftermathViewModelFallbackTest` `2/2`, `TelemetryChartStackVisibilityTest` `7/7`, `ViewModelRepositoryIntegrationTest` `3/3`; `0` new Kotlin warnings); live `emulator-5554` `:app:installDebug` + `MainActivityWithNavigation` launch (`CRASH_LOGCAT_CLEAN`, screenshot `docs/engineering/test_evidence/tickets/ATT-8121/screenshots/att8121_emulator_smoke.png` verified via `read_file`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-8121/` and `docs/engineering/walkthroughs/ATT-8121_walkthrough.md`.

---

### TST-SET-131: **Polar Retry Sync Linearizable Yield Quiescence, Mid-Wait Disconnect Recovery & Mid-Discovery Parity Suite (`ATT-9612`)** [Verified]
- **Requirement(s)**: `REQ-SET-129` (`REQ-SET-129.1`..`REQ-SET-129.4`)
- **Component**: `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `PolarOnlineStreamingBridgeTest.kt`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`, `PolarH10OfflineControllerTest.kt`
- **Jira**: `ATT-9612`
- **Priority**: Critical | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Linearizable `PolarOnlineStreamingBridge` Yield Quiescence (`TST-SET-131.1`, `PolarOnlineStreamingBridgeTest#testPauseForOfflineSync_quiescesInFlightSearchTimeoutAndPreventsPostYieldTeardown_TST_SET_131_1`)*:
     • Verify via latch-synchronized concurrency test that when `onSearchTimeout()` races with `withGattYieldAndPolarApi()` / `pauseForOfflineSync()`, `gattActionLock` quiesces any in-flight teardown before `block(api)` begins, blocks late bridge `disconnectFromDevice()` while yielded, and clears `connectingDeviceIds` via `clearConnectingState()`.
  2. *Managed `connectWithinTimeout()` Mid-Wait Disconnect Recovery & In-Flight Reuse (`TST-SET-131.2`, `PolarOfflineGattCoordinatorCoexistenceTest#testConnectWithinTimeout_recoversFromMidWaitDisconnectAndIsolatesSiblingDisconnect_TST_SET_131_2`, `PolarOfflineGattCoordinatorCoexistenceTest#testConnectWithinTimeout_reusesConnectedAndInFlightConnectingSessionsAndClearsStateOnRelease_TST_SET_131_2`, `PolarOfflineGattCoordinatorCoexistenceTest#testConnectWithinTimeout_coalescesConnectedThenDisconnectedBurstBeforeSelectAndDuringBackoff_TST_SET_131_2`)*:
     • Verify sibling H10 `deviceDisconnected` does not cancel Verity Sense's wait, while target `deviceDisconnected` cancels wedged `waitForConnection()`, delays `connectRetryBackoffMs`, re-issues `api.connectToDevice(polarId)`, and completes on Attempt 1, and `[CONNECTED, DISCONNECTED]` bursts before `select` or during retry backoff coalesce to `DISCONNECTED` and trigger retry instead of falsely returning `true`.
     • Verify fast-path `true` with `0` duplicate `connectToDevice()` calls when `isDeviceConnected(polarId)`, awaiting without duplicate `connectToDevice()` when `isDeviceConnecting(polarId)`, blank `polarId` guard, and leak-proof `connectingDeviceIds` clear on `deviceConnected`, `deviceDisconnected`, `clearConnectingState`, and `releasePolarApi` `1->0`.
  3. *Alias-Aware `20 s` `awaitFeaturesReady()` & Verity Sense / H10 Sibling Parity (`TST-SET-131.3`, `PolarOfflineGattCoordinatorCoexistenceTest#testAwaitFeaturesReady_uses20sDefaultAndResolvesMacHexAliases_TST_SET_131_3`, `PolarVeritySenseOfflineControllerTest#testSyncPendingWorkout_recoversFromMidWaitDisconnectAndMidDiscoveryDelayedFeature_TST_SET_131_3`, `PolarH10OfflineControllerTest#testSyncPendingWorkout_managedApiRecoversFromMidWaitDisconnectAndAwaitsFeatureReady_TST_SET_131_3`)*:
     • Verify `FEATURE_READY_TIMEOUT_MS == 20_000L`, MAC/8-hex alias-aware `isFeatureReady`, and single-attempt Verity Sense & Polar H10 `syncPendingWorkout()` completion across mid-wait disconnect + asynchronous mid-discovery `bleSdkFeatureReady`.
  4. *Monolith Ceilings, Public Signature Pin & Detailed Design Contracts (`TST-SET-131.4`)*:
     • Verify `ArchitectureConformanceContractTest` (`11/11`), `InterfaceSignatureDriftContractTest` (`3/3`), `DeadCodeEliminationContractTest` (`6/6`), `DetailedDesignParityContractTest` (`3/3`), `SourceTextReadingAuditContractTest` (`6/6`), `SystemDataExchangeRequirementsContractTest` (`4/4`), and `SystemLiveTrackingRequirementsContractTest` (`4/4`) (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Tier-1 targeted run `233/233 PASS` (`0` fail, `0` err, `0` skip) across 24 suites (`PolarOnlineStreamingBridgeTest` `58/58`, `PolarVeritySenseOfflineControllerTest` `30/30`, `PolarH10OfflineControllerTest` `26/26`, `PolarOfflineGattCoordinatorCoexistenceTest` `14/14`, `PolarPmdStreamCoordinatorTest` `11/11`, `PolarRawTelemetryRecorderTest` `9/9`, `PolarHrStreamHealthMonitorTest` `7/7`, `PolarOfflineCapabilityStoreTest` `7/7`, `PolarRawTelemetryPrunerTest` `6/6`, `PolarRawTelemetryReaderTest` `6/6`, `PolarH10RunningDynamicsEstimatorTest` `5/5`, `PolarLiveRunningCadenceEstimatorTest` `5/5`, `PolarPpiStreamProcessorTest` `4/4`, `PolarRetrySyncCoordinatorTest` `3/3`, `BleHrmSilentConnectionWatchdogTest` `3/3`, `PolarDualImuBoundedHeapStressTest` `1/1`, `WorkoutSamplesHrBackfillTest` `1/1`, plus 7 Contract suites `37/37`; `7/7` verbatim `TST-SET-131` methods verified, `0` new production Kotlin warnings); `:app:assembleDebug` PASS; evidence bundle `docs/engineering/test_evidence/tickets/ATT-9612/` and `docs/engineering/walkthroughs/ATT-9612_walkthrough.md`.

---

### TST-SET-132: **Polar Offline HR UTC Timestamp Alignment, Bounded Gap Matching & Commit-Gated Flash Cleanup Suite (`ATT-9611`)** [Verified]
- **Requirement(s)**: `REQ-SET-130` (`REQ-SET-130.1`..`REQ-SET-130.4`)
- **Component**: `PolarOfflineHrTimestampAligner.kt`, `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, `WorkoutSamplesDatabaseManager.java`, `PolarOfflineHrTimestampAlignerTest.kt`, `WorkoutSamplesHrBackfillTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`, `PolarH10OfflineControllerTest.kt`
- **Jira**: `ATT-9611`
- **Priority**: Critical | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Pure-JVM UTC Anchor & Timezone Alignment (`TST-SET-132.1`, `PolarOfflineHrTimestampAlignerTest#testResolveHrOfflineAnchorMs_interpretsStartTimeAsUtcRegardlessOfSystemTimezone_TST_SET_132_1`, `PolarOfflineHrTimestampAlignerTest#testParsePbLocalDateTimeMs_honorsValidOffsetAndGuardsOutOfRangeWithoutException_TST_SET_132_1`, `PolarOfflineHrTimestampAlignerTest#testSelectMatchingHrEntry_handlesDstFallBackTwoOffsetsAndUtcFallbackWithoutCollision_TST_SET_132_1`, `PolarOfflineHrTimestampAlignerTest#testAlignHrSamplesAndFormatBackfillDiagnostics_filtersBoundsAndReportsMinMaxSpan_TST_SET_132_1`)*:
     • Verify across `UTC`, `Europe/Berlin` (`CET +1` / `CEST +2`, including DST fall-back 2-offset overlap hour via `zoneId.rules.getValidOffsets()`), `America/New_York` (`EST -5`), and `Asia/Tokyo` that `resolveHrOfflineAnchorMs()` interprets Polar SDK `HrOfflineRecording.startTime` strictly as UTC, falls back only when null / year `< 2020`, aligns valid 1-Hz HR samples (`25..250 bpm`), honors `Types.PbLocalDateTime.timeZoneOffset` inside `-1080..1080` while safely falling back on out-of-range offsets without throwing `DateTimeException`, selects `PolarOfflineRecordingEntry` local-first with UTC fallback only when no local entry matches, and formats structured diagnostic summaries.
  2. *Bounded Nearest-Sample SQLite Patching (`TST-SET-132.2`, `WorkoutSamplesHrBackfillTest#testPatchMissingHeartRateSamples_rejectsOneHourTimezoneShiftWithoutConstantClamping_TST_SET_132_2`, `WorkoutSamplesHrBackfillTest#testPatchMissingHeartRateSamples_enforcesExact5000MsBoundaryAndPatchesAuthenticDynamicGaps_TST_SET_132_2`)*:
     • Reproduce Workout `2430` (`CET +1` 1-hour shifted offline HR series) and verify `patchMissingHeartRateSamples()` returns `0` with zero `106 bpm` flat-line clamping; verify exact `5_000 ms` boundary acceptance vs. `5_001 ms` rejection; verify authentic dynamic multi-sample gap patching across initial and mid-workout gaps while preserving existing live HR/GPS/Power rows and the `totalRows == 0` empty-table swim insert path.
  3. *Commit-Gated Flash Cleanup, Complete-HR Fast Path & Verity/H10 Diagnostics Parity (`TST-SET-132.3`, `PolarVeritySenseOfflineControllerTest#testStopAndBackfill_nonUtcJvmTimezone_alignsUtcStartTimeWithoutHourShift_TST_SET_132_3`, `PolarVeritySenseOfflineControllerTest#testBackfillZeroPatchedWithMissingHr_rejectsCommitPreservesFlashAndPendingState_TST_SET_132_3`, `PolarVeritySenseOfflineControllerTest#testPendingSyncAlreadyCompleteHr_fastPathsAndDefenseInDepthWithoutLivelock_TST_SET_132_3`, `PolarH10OfflineControllerTest#testStopAndPendingBackfill_preservesRrOnlyBackfillWhenPatchedHrRowsZeroAndLogsDiagnostics_TST_SET_132_3`)*:
     • Verify Verity Sense `stopAndBackfillWorkout()` and `syncPendingWorkout()` under `Europe/Berlin` align UTC `HrOfflineRecording.startTime` accurately; verify BOTH `patchedCount == 0` branches (missing-HR rejection preserving flash/pending vs. already-complete-HR fast path & defense-in-depth without livelock); verify post-commit single-entry removal when `patchedCount > 0` and H10 sibling parity (preserving RR-only backfill when `patchedHrRows == 0 && intervals.isNotEmpty()`).
  4. *Monolith Ceilings, Pinned Signatures & Governance Contracts (`TST-SET-132.4`)*:
     • Verify `ArchitectureConformanceContractTest` (`11/11`), `InterfaceSignatureDriftContractTest` (`3/3`), `DeadCodeEliminationContractTest` (`6/6`), `SourceTextReadingAuditContractTest` (`6/6`), and `SystemDataExchangeRequirementsContractTest` (`4/4`) (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Tier-1 targeted run `250/250 PASS` (`0` fail, `0` err, `0` skip) across 24 suites (`PolarOfflineHrTimestampAlignerTest` `4/4`, `WorkoutSamplesHrBackfillTest` `3/3`, `PolarVeritySenseOfflineControllerTest` `33/33`, `PolarH10OfflineControllerTest` `27/27`, `PolarOfflineGattCoordinatorCoexistenceTest` `14/14`, `PolarOnlineStreamingBridgeTest` `58/58`, `PolarPmdStreamCoordinatorTest` `11/11`, `PolarRawTelemetryRecorderTest` `9/9`, `PolarHrStreamHealthMonitorTest` `7/7`, `PolarOfflineCapabilityStoreTest` `7/7`, `PolarRawTelemetryPrunerTest` `6/6`, `PolarRawTelemetryReaderTest` `6/6`, `PolarH10RunningDynamicsEstimatorTest` `5/5`, `PolarLiveRunningCadenceEstimatorTest` `5/5`, `PolarPpiStreamProcessorTest` `4/4`, `PolarRetrySyncCoordinatorTest` `3/3`, `PolarDualImuBoundedHeapStressTest` `1/1`, `WorkoutSamplesDatabaseManagerTest` `11/11`, `WorkoutSamplesDatabaseManagerEscapingTest` `6/6`, plus 5 Contract suites `30/30`; `10/10` verbatim `TST-SET-132` methods verified, `0` production compiler warnings); `:app:assembleDebug` PASS; evidence bundle `docs/engineering/test_evidence/tickets/ATT-9611/` and `docs/engineering/walkthroughs/ATT-9611_walkthrough.md`.

### TST-SET-133: **Zero-`runBlocking`, Cold-Start-Safe Smartphone Raw Telemetry Opt-In Verification Suite** [Verified]
- **Requirement(s)**: `REQ-SET-131`
- **Component**: `TuningPreferencesDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `SmartphoneRawTelemetryRecorder.kt`, `DataStoreHotPathContractTest.kt`
- **Jira**: `ATT-9578`
- **Priority**: Critical | **Type**: Non-Functional | **Verification Method**: Unit / Review
- **Test Description**:
  1. *Robolectric Cold-Start Opt-In, Update, Reset & Upgrade Backfill Parity (`TST-SET-133.1`, `SensorsGpsFilterSectionTest#coldStartFreshInstance_isEnabledImmediatelyReturnsTrueAfterPersistedOptIn_TST_EXP_045_1`, `SensorsGpsFilterSectionTest#coldStartFreshInstance_updateAndResetMirrorParity_TST_SET_133_1`)*:
     • Verify persisting `recordSmartphoneRawTelemetryEnabled = true` via `saveTuningConfig` and via `updateRecordSmartphoneRawTelemetryEnabled(true)` survives a simulated cold launch (`TuningPreferencesDataStore.setInstanceForTesting(null)`), with both `SmartphoneRawTelemetryRecorder.isEnabled(context)` and `SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(context)` returning `true` immediately without `runBlocking`.
     • Verify `resetToDefaults()` followed by cold launch immediately returns `false`, and verify upgrade-path backfill populates the cold-start mirror when DataStore holds `true` and the `SharedPreferences` key is absent.
  2. *Non-Blocking $O(1)$ Bridge & `dataStoreOverride` Isolation (`TST-SET-133.2`, `SettingsDataStoreJavaHelperNonBlockingTest#testIsRecordSmartphoneRawTelemetryEnabled_readsNonBlockingAndSyncsImmediately_TST_SET_133_2`)*:
     • Verify `SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(context)` defaults to `false` on mocked `TuningPreferencesDataStore` (`getTuningConfig()`) and synchronously reflects `updateRecordSmartphoneRawTelemetryEnabled(true/false)` and `resetToDefaults()` on `InMemoryPreferencesDataStore` (`dataStoreOverride != null`) without touching `SharedPreferences`.
  3. *Recorder Delegation & `mockkStatic` Compatibility (`TST-SET-133.3`, `SmartphoneRawTelemetryRecorderTest#isEnabled_delegatesToSettingsDataStoreJavaHelperWithoutRunBlocking_TST_SET_133_3`)*:
     • Verify `SmartphoneRawTelemetryRecorder.isEnabled(context)` delegates to `SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(context)` (honoring `mockkStatic` stubs), reflects `InMemoryPreferencesDataStore` mutations synchronously, and safely returns `false` on `null` context or thrown exception.
  4. *Hot-Path Zero-`runBlocking` & Governance Contracts (`TST-SET-133.4`, `DataStoreHotPathContractTest#testHotPathFiles_containZeroRunBlockingCalls`, `DataStoreHotPathContractTest#testSmartphoneRawTelemetryRecorder_dataStoreReadsDoNotContainRunBlocking_TST_SET_133_4`)*:
     • Verify zero `runBlocking` in `SettingsDataStoreJavaHelper.kt` and zero `runBlocking` outside `stopBlocking` in `SmartphoneRawTelemetryRecorder.kt`; verify `ArchitectureConformanceContractTest` (`TuningPreferencesDataStore.kt <= 2,410` LoC), `SourceTextReadingAuditContractTest`, and `InterfaceSignatureDriftContractTest` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Tier-1 targeted run `122/122 PASS` (`0` fail, `0` err, `0` skip) across 24 suites (`DataStoreHotPathContractTest` `4/4`, `SettingsDataStoreJavaHelperNonBlockingTest` `8/8`, `SensorsGpsFilterSectionTest` `4/4`, `SmartphoneRawTelemetryRecorderTest` `12/12`, `TuningPreferencesDataStore*` 14 suites `71/71`, `AdvancedTuningErtsContractTest` `1/1`, `AdvancedTuningScreenTest` `1/1`, `StopTrackingCoachmarkTest` `1/1`, `ArchitectureConformanceContractTest` `11/11`, `SourceTextReadingAuditContractTest` `6/6`, `InterfaceSignatureDriftContractTest` `3/3`; `0` new production warnings); `3/3` Python safety linters PASS; live `emulator-5554` (`Pixel_8_Android_15`) `installDebug` + cold launch smoke PASS (`CRASH_LOGCAT_CLEAN`, screenshot `docs/engineering/walkthroughs/img/ATT-9578_emulator_smoke.png` `read_file`-verified); SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9578/` and `docs/engineering/walkthroughs/ATT-9578_walkthrough.md`.

---

### TST-SET-134: **Reactive Sport-Type List & Picker Refresh on Swimming Activation Verification Suite (`ATT-8445`)** [Verified]
- **Requirement(s)**: `REQ-SET-134`
- **Component**: `SportTypesRepository.kt`, `SportTypeDatabaseManager.java`, `SportTypeReconciliationHelper.kt`, `SportTypeViewModel.kt`, `SportTypesTabsScreen.kt`, `SportTypesComposeHelpers.kt`, `EditWorkoutViewModel.kt`, `EquipmentViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `ManualClusterScreen.kt`, `ImportBackupTabsScreen.kt`
- **Jira**: `ATT-8445`
- **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Test Description**:
  1. *Repository Mutation Signal & Idempotency (`TST-SET-134.1`, `SportTypeSwimTemplateTest#testEnsureSwimSportTypeExists_updateAndDelete_emitSportTypesChangedStrictlyOnMutation_TST_SET_134_1`, `SportTypeSwimTemplateTest#testReconcileOrphanSportTypes_emitsSportTypesChangedStrictlyWhenInserted_TST_SET_134_1`)*:
     • Verify `SportTypeDatabaseManager.ensureSwimSportTypeExists()`, `updateSportType()`, `delete()`, and `SportTypeReconciliationHelper.reconcileOrphanSportTypes()` emit `SportTypesRepository.sportTypesChanged` strictly on actual SQLite mutations (`insertedCount > 0`, while second idempotent calls and protected system-sport deletes emit zero events) and `resetForTesting()` resets the stream.
  2. *`SportTypeViewModel` & `SportTypesTabsScreen` Live Refresh (`TST-SET-134.2`, `SportTypeViewModelRefreshTest#testEnsureSwimSportTypeExists_immediatelyRefreshesExistingViewModelWithoutRestart_TST_SET_134_2`, `SportTypeViewModelRefreshTest#testSportTypeViewModel_preservesApplicationReflectionConstructor_TST_SET_134_2`, `SportTypesTabsScreenComposeTest#testSportTypesTabsScreen_showsSwimmingImmediatelyOnActivationAndTabSwitch_TST_SET_134_2`, `SportTypesTabsScreenComposeTest#testSportTypesTabsScreen_onResumeTriggersReload_TST_SET_134_2`)*:
     • Verify `SportTypeViewModel` reacts immediately to `ensureSwimSportTypeExists()` / `sportTypesChanged` by reloading `_sportTypes` with Swimming, and `SportTypesTabsScreen` invokes `viewModel.loadSportTypes()` on `ON_RESUME` and displays Swimming in `All` and `Other` tabs without restart.
  3. *Downstream Pickers & Architecture Contracts (`TST-SET-134.3`, `EditWorkoutViewModelTest#testSportTypesChanged_refreshesSportTypeNamesWithoutRestart_TST_SET_134_3`, `EquipmentViewModelLifecycleTest#testSportTypesChanged_refreshesBikeRunSportTypesAndReloadsEquipment_TST_SET_134_3`, `SportTypesComposeHelpersTest#testRememberSportTypesList_recomposesImmediatelyOnSportTypesChanged_TST_SET_134_3`)*:
     • Verify `EditWorkoutViewModel`, `EquipmentViewModel`, and `rememberSportTypesList` Compose pickers update immediately when `sportTypesChanged` emits, and `RepositoryUiCleanlinessContractTest` (`9/9`), `ArchitectureConformanceContractTest` (`11/11`), `AndroidViewModelReflectionContractTest` (`2/2`), and `UiReflectionOnlyTestAuditContractTest` (`4/4`) pass (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Tier-1 targeted `:app:testDebugUnitTest --rerun` `69/69 PASS` (`0` fail, `0` err, `0` skip) across 12 suites (`SportTypeSwimTemplateTest` `7/7`, `SportTypeViewModelRefreshTest` `2/2`, `SportTypeViewModelRetiredTest` `3/3`, `SportTypesTabsScreenComposeTest` `2/2`, `SportTypesTabsScreenContractTest` `3/3`, `SportTypesComposeHelpersTest` `1/1`, `EditWorkoutViewModelTest` `19/19`, `EquipmentViewModelLifecycleTest` `6/6`, `RepositoryUiCleanlinessContractTest` `9/9`, `ArchitectureConformanceContractTest` `11/11`, `AndroidViewModelReflectionContractTest` `2/2`, `UiReflectionOnlyTestAuditContractTest` `4/4`; `0` new compiler warnings); live `emulator-5554` (`Pixel_8_Android_15`) verification PASS (`ATT-8445_sport_types_before.png` -> Expert Settings Swimming activation -> `ATT-8445_sport_types_after.png` without app restart, `CRASH_COUNT=0` in `logcat`, `Rule 8.5` PNGs inspected via `read_file`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-8445/`.

---

### TST-SET-135: **Unified Sport-Specific Physiological Thresholds Storage, History & hrTSS/HRV Sync Verification Suite (`ATT-9628`)** [Verified]
- **Requirement(s)**: `REQ-SET-135`
- **Component**: `ZoneCalculationMath.kt`, `AthleteMetricsDatabaseManager.kt`, `SettingsDataStore.kt`, `AthleteMetricsRepository.kt`, `PowerPhysiologyCalculator.kt`, `WorkoutSummariesDatabaseManager.java`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `HrvThresholdSummaryCard.kt`, `ZoneSettingsScreen.kt`
- **Jira**: `ATT-9628`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Extended `AthleteMetricType` Bounds, Unknown Enum Safety & Upgrade Seeding (`TST-SET-135.1`, `AthleteMetricsDtoAndMathTest#sport-specific AthleteMetricType bounds and unknown token batch skip (TST-SET-135_1)`, `AthleteMetricsRepositorySyncTest#legacy KEY_HR_MAX seeds HR_MAX_RUN and HR_MAX_BIKE idempotently even when athlete_metrics_seeded is true (TST-SET-135_1)`, `AthleteMetricsRealSqliteMigrationTest`)*:
     • Verify exact min/max canonical bounds for `HR_MAX_RUN_BPM` (`80..240`), `HR_MAX_BIKE_BPM` (`80..240`), `LTHR_RUN_BPM` (`80..230`), `LTHR_BIKE_BPM` (`80..230`), `LT1_HR_RUN_BPM` (`60..220`), `LT1_HR_BIKE_BPM` (`60..220`), and `LT1_PWR_BIKE_WATTS` (`30..500`); verify `fromCursorBatch` skips unknown future enum tokens cleanly.
     • Verify `ensureSeededFromDataStore` seeds `HR_MAX_RUN_BPM = 188` and `HR_MAX_BIKE_BPM = 188` from legacy `KEY_HR_MAX = 188` even when `KEY_ATHLETE_METRICS_SEEDED == true`, produces 0 duplicates on subsequent calls, and never resurrects deleted rows; verify `AthleteMetricsDbHelper.DB_VERSION == 2` and `DatabaseSchemaRegistry` parity.
  2. *Atomic `SettingsDataStore` Projection, `hrMaxFlow` Fallback, Non-Blocking Snapshot & Historical Lookup (`TST-SET-135.2`, `AthleteMetricsRepositorySyncTest#all 7 sport threshold types sync atomically to DataStore and resolve historically via getEffectiveThresholdsAt (TST-SET-135_2)`, `SettingsDataStoreBaselinesTest#sportSpecificThresholdKeys_syncHrMaxFallbackAndSnapshotGetters_TST_SET_135_2`, `DataStoreHotPathContractTest`)*:
     • Verify add, backdated add, update, and delete across all 7 new threshold types project latest entries to `SettingsDataStore` and clear keys on last delete; verify `hrMaxFlow` resolves `max(hr_max_run, hr_max_bike)` falling back to `KEY_HR_MAX`; verify `SettingsSnapshot` $O(1)$ sync getters & zero `runBlocking`; verify `getEffectiveThresholdsAt(sportType, timestampMs)` resolves historical thresholds at/before `timestampMs` with `null` `lthrBpm` when unset.
  3. *Sport-Specific Historical `hrTSS` & PMC Resolution (`TST-SET-135.3`, `PowerPhysiologyCalculatorTest#calculateHrTss_usesConfiguredSportLthrAndPreservesBitForBit85PctHrrFallback_TST_SET_135_3`, `AthleteProfileTabFlowIsolationTest#testNonPmcChipToggles_triggerZeroPmcRecomputations_andHrMaxFlowUpdatesReactively_tstUi2803_3`)*:
     • Verify `calculateHrTss(3600.0, 172.0, 50.0, 190.0, lthrBpm = 172.0) == 100.0`; verify `lthrBpm = null` matches legacy `85% HRR` result bit-for-bit (`Double.doubleToRawLongBits`); verify `computePerformanceManagementChart` with `thresholdResolver` uses `LTHR_RUN_BPM = 172` and `HR_MAX_RUN_BPM = 190` effective `2026-10-01` for a `2026-10-15` run; verify `AthleteProfileViewModel` recomputes PMC on sport threshold updates while preserving 0 recomputations on `WEIGHT_KG` or tab chip toggles.
  4. *Aftermath HRV Threshold Acceptance Persistence & 9-Locale Parity (`TST-SET-135.4`, `TrackOnMapAftermathViewModelTest#updateHrZones_persistsHeartRateZonesAndUpdatesUiState`, `TrackOnMapAftermathViewModelTest#updateHrZonesAndFtp_persistSportSpecificHrvThresholdsAndOptionalZoneRecalc_TST_SET_135_4`, `HrvThresholdSummaryCardTest`, `TranslationParityTest`)*:
     • Verify `updateHrZones(142, 168)` on `BIKE` persists `LT1_HR_BIKE_BPM = 142` and `LTHR_BIKE_BPM = 168` (and `RUN` persists `LT1_HR_RUN_BPM`/`LTHR_RUN_BPM`) in `AthleteMetricsRepository` + `SettingsDataStore`, and verify `recalculateZones = false` skips overwriting zones; verify `updateFtp(280, lt1PowerWatts = 210)` persists `FTP_WATTS` and `LT1_PWR_BIKE_WATTS`; verify 9/9 locale parity for `strings_athlete_thresholds.xml`.
  5. *`.attbackup` Full Round-Trip & Governance Contracts (`TST-SET-135.5`, `AthleteThresholdsBackupRoundTripTest#attbackupRoundTrip_preservesAllSportSpecificThresholdsAndIgnoresUnknownFutureEnumTokens_TST_SET_135_5`, `ArchitectureConformanceContractTest`)*:
     • Robolectric `BackupManager.createBackup` -> wipe -> `MigrationEngine.performFullRestore` round-trip asserting identical timestamped histories across all 7 new `AthleteMetricType` types + all 7 `SettingsDataStore` keys, unknown future enum resilience, and `ArchitectureConformanceContractTest` LoC/layering ceilings (`SettingsDataStore <= 1,500`, `AthleteProfileScreen <= 1,975`, `WorkoutSummariesDatabaseManager <= 3,148`).
- **Verification Evidence**: Tier-1 targeted `:app:testDebugUnitTest --rerun` `149/149 PASS` (`0` fail, `0` err, `0` skip) across 20 suites (`AthleteMetricsRealSqliteMigrationTest` `3/3`, `AthleteMetricsDtoAndMathTest` `11/11`, `AthleteMetricsRepositorySyncTest` `5/5`, `AthleteProfileContractAndLocalizationTest` `8/8`, `AthleteProfileTabFlowIsolationTest` `2/2`, `AthleteProfileViewModelCardioPowerTest` `6/6`, `AthleteProfileViewModelHrvTest` `5/5`, `AthleteProfileViewModelPmcDeletionTest` `6/6`, `CardioPowerTrendsCardTest` `3/3`, `CardioPowerTrendsPlotMathTest` `6/6`, `PerformanceManagementChartCardTest` `8/8`, `PowerPhysiologyCalculatorTest` `19/19`, `DataStoreHotPathContractTest` `4/4`, `SettingsDataStoreBaselinesTest` `9/9`, `SettingsDataStoreConfiguredTest` `8/8`, `TrackOnMapAftermathViewModelTest` `12/12`, `HrvThresholdSummaryCardTest` `11/11`, `AthleteThresholdsBackupRoundTripTest` `1/1`, `TranslationParityTest` `11/11`, `ArchitectureConformanceContractTest` `11/11`; `0` new compiler warnings); live `emulator-5554` (`Pixel_8_Android_15`) `installDebug` + Fitness & Physiology navigation smoke PASS (`CRASH_COUNT=0`, screenshot visually verified via `read_file`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-9628/` and `docs/engineering/walkthroughs/ATT-9628_walkthrough.md`.

---

### TST-SET-136: **Unified Expert-Gated Threshold Editor in Zones Tabs & Fitness Hub Separation Verification Suite (`ATT-9627`, refined `ATT-9767`, `ATT-9793`, `ATT-9807`, `ATT-10229`)** [Verified]
- **Requirement(s)**: `REQ-SET-136`
- **Component**: `PhysiologicalThresholdsCard.kt`, `ZonesSettingsViewModel.kt`, `ZoneSettingsScreen.kt`, `ZoneCalculatorDialog.kt`, `ZoneCalculationMath.kt`, `ZoneValidator.kt`, `ZoneNumberParser.kt`, `LocaleNumberParser.kt`, `AthleteMetricsPlotMath.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`
- **Jira**: `ATT-9627`, `ATT-9767`, `ATT-9793`, `ATT-9807`, `ATT-10229`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Ascending Field Ordering, Decoupled Coherent `LTHR`/`AeT (LT1)`/`LTHR (LT2)` Visibility & Labeling, Info Text & 2-Point Estimator (`TST-SET-136.1`, `PhysiologicalThresholdsCardTest#resolveVisibleThresholdFields_respectsAscendingOrderAndDecouplesFromAerobicEfficiency_TST_SET_136_1`, `PhysiologicalThresholdsCardTest#hrCard_pmcDefault_neverOrphansLt2_andExpandsCoherentLt1Lt2PairWithInfo_TST_SET_136_1`, `PhysiologicalThresholdsCardTest#allTabs_collapseAeTLt1ByDefaultWhenUnset_andAutoExpandOnlyWhenAeTLt1Set_TST_SET_136_1`, `PhysiologicalThresholdsCardTest#hrTabs_lthrOnlySetWithPmcDisabled_showsPlainLthrAndKeepsAeTLt1Collapsed_TST_SET_136_1`, `PhysiologicalThresholdsCardTest#powerCard_ascendingLt1BeforeFtp_andDecoupledFromAerobicEfficiency_TST_SET_136_1`, `PhysiologicalThresholdsCardTest#powerCard_hidesCpAndEstimatorWhenDisabled_andShowsImmediatelyWhenToggledOn_TST_SET_136_1`)*: Verify `resolveVisibleThresholdFields`, `resolveThresholdFieldLabelRes`, and Compose layout bounds for `PWR_BIKE`, `HR_RUN`, and `HR_BIKE` asserting strictly ascending left-to-right ordering (`HRrest < HRmax`, `AeT (LT1) < LTHR (LT2)`, `AeT (LT1) < FTP`, `CP < W'`), full decoupling from `enableAerobicEfficiencyModel`, consistent **`AeT (LT1)`** and **`LTHR (LT2)`** parenthetical labels across fields, toggle, inline info banner, and `?` `ThresholdsInfoBottomSheet` (zero legacy slash labels), strict default-collapsed `AeT (LT1)` across all 3 tabs when `LT1` is unset (including keeping `AeT (LT1)` collapsed while showing plain `"LTHR"` when only `LTHR` is set with `enablePmcModel = false`), auto-expansion only when `LT1` is set, zero orphaned `"LT2"` label, and Expert-gated `CP` / `W'` / 2-Point Estimator visibility.
  2. *Decoupled Threshold Persistence & Cross-Field Invariants (`TST-SET-136.2`, `PhysiologicalThresholdsCardTest#hrAndPowerCards_validateInvariantsAndEmitValidEditsOnly_TST_SET_136_2`, `PhysiologicalThresholdsCardTest#zonesSettingsViewModel_savePhysiologicalThreshold_persistsWithoutOverwritingCustomZones_TST_SET_136_2`, `PhysiologicalThresholdsCardTest#crossFieldRecovery_andUnifiedWPrimeBounds_flushBothRecoveredFieldsWithoutSavingErrors_TST_SET_136_2`, `PhysiologicalThresholdsCardTest#zonesSettingsViewModel_flushesPendingDebouncedThresholdsOnCleared_TST_SET_136_2`, `ZoneCalculationMathTest#zoneValidator_enforcesCrossFieldPhysiologicalInvariants_TST_SET_136_2`, `ZoneValidatorTest`, `ZoneNumberParserTest`, `LocaleNumberParserTest`)*: Verify `ZoneValidator` enforces bounds (`Z6 < 2500 W` in `validatePowerZoneStack`, `HRmax - HRrest >= 20 bpm` in `validateHeartRateThresholds` and `validateHrBaselines`) and `HRrest < LT1 < LTHR < HRmax` / `LT1_W < FTP`; verify `ZoneNumberParser` delegates to `LocaleNumberParser` with thousands-grouping (`"1,200"`, `"1.200"`, `"1,234.5"`) and decimal rounding (`"250,5"`, `"250.9"`); verify `ZonesSettingsViewModel.savePhysiologicalThreshold` persists to `AthleteMetricsRepository` without mutating custom `Z1..Zn` cutoffs.
  3. *Upgraded 4-Model HR + Coggan Power Zone Recalculation & `zone_history` Snapshot (`TST-SET-136.3`, `ZoneCalculationMathTest#calculateLthrAnchoredHeartRateZones_validInputs_computesStrictAscendingFrielCutoffs_TST_SET_136_3`, `ZoneCalculationMathTest#calculateLthrAnchoredHeartRateZones_invalidInputs_throws_TST_SET_136_3`, `ZoneCalculatorDialogContractTest#hrLthrAndThresholdAnchoredModels_prefillValidateAndCalculateZones_TST_SET_136_3`, `PhysiologicalThresholdsCardTest#zoneCalculatorDialog_overwriteConfirmation_preservesLthrAndThresholdAnchoredMethods_TST_SET_136_3`)*: Verify `calculateLthrAnchoredHeartRateZones` monotonic cutoffs, `ZoneCalculatorStateHolder` across `MAX_HR`, `KARVONEN`, `LTHR`, `THRESHOLD_ANCHORED`, and `PWR_BIKE`, overwrite confirmation preservation, and `saveRecalculatedZonesSnapshot` recording `zone_history`.
  4. *Fitness & Physiology Option 1 Separation, Grouped HR-above-Power Card Layout & Direct Navigation (`TST-SET-136.4`, refined `ATT-9793`, `AthleteProfileThresholdsSeparationTest#resolveZonesTabForPlotMetric_mapsEveryMetricToAuthoritativeZonesTab_TST_SET_136_4`, `AthleteProfileThresholdsSeparationTest#plotMath_filtersSportSpecificHrMaxAndLthrSeriesChronologically_TST_SET_136_4`, `AthleteProfileThresholdsSeparationTest#athleteProfileContent_keepsWeightEditable_andRoutesEditInZonesToMatchingTab_TST_SET_136_4`, `AthleteProfileThresholdsSeparationTest#athleteProfileContent_groupsHrSummaryCardsAbovePowerBlock_andAlignsProgressionChips_TST_SET_136_4`, `AthleteProfileThresholdsSeparationTest#athleteProfileContent_germanStressLocale_rendersGroupedHrBlockAbovePowerWithoutOverlap_TST_SET_136_4`, `AthleteProfileThresholdsSeparationTest#athleteProfileContent_omitsUnconfiguredHrAndCpRowsCleanly_TST_SET_136_4`, `PhysiologyModelsVisibilityContractTest#TST-UI-366_4 and 366_6 AthleteProfile plot and history filters respect enableCriticalPowerModel`)*: Verify Body Weight remains directly editable (`+`), summary cards group cardiovascular metrics above Power (`Row 1: Weight | Resting HR`, conditional `Row 2: HRmax Run | HRmax Bike`, conditional `Row 3: LTHR Run | LTHR Bike`, `Row 4: FTP | W/kg`, conditional `Row 5: CP | W'`) including German stress-locale layout and clean conditional omission, Progression metric filter chips align left-to-right (`Weight`, `Resting HR`, `FTP`, `W/kg`, conditional `CP`, `W'`), threshold summary cards omit duplicate `+` creation triggers and route **"Edit in Zones"** directly to `0` (`HR Run`), `1` (`HR Bike`), or `2` (`Power Bike`), `HRmax`/`LTHR` trends plot cleanly, and history backdating/edit/delete remain intact.
  5. *9-Locale Parity & Visual/Contract Verification (`TST-SET-136.5`, `TranslationParityTest`, `ZonesSettingsHeaderContractTest`, `ZonesSettingsPreviewPillsContractTest`, `ZonesSettingsPreviewLayoutTest`, `PhysiologyModelsVisibilityContractTest`, `AthleteProfileContractAndLocalizationTest`, `ArchitectureConformanceContractTest`)*: Verify 9/9 locale parity in `strings_athlete_thresholds.xml`, zero contract regressions, and live `emulator-5554` visual verification in `en` (Light) and stress locale `de` (Dark) (`Rule 8.5`).
- **Verification Evidence**: `ATT-9807` Tier-1 targeted `:app:testDebugUnitTest --rerun --tests "*PhysiologicalThresholds*" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest"` `23/23 PASS` (`0` fail, `0` err, `0` skip) across `PhysiologicalThresholdsCardTest` (`11/11`) and `TranslationParityTest` (`12/12`), `0` compiler warnings on modified production files, live `emulator-5554` (`Pixel_8_Android_15`) `installDebug` + live Training Zones (`Run HR` default/expanded/`?` sheet, `Bike HR` default, `Bike Power` default/expanded/`?` sheet) verified in `en` and `de` (`CRASH_LOG_LINES=0`, all `14` screenshots visually verified via `read_file` per `Rule 8.5`), evidence bundle `docs/engineering/test_evidence/tickets/ATT-9807/` and `docs/engineering/tickets/ATT-9807.md` (extending `ATT-9767` baseline `103/103 PASS`).

---

### TST-SET-137: Graphical Threshold Markers on Zone Bar & Configurable Display Option (`ATT-9626`) [Verified]
- **Requirement(s)**: `REQ-SET-137`
- **Component**: `ZoneDisplayOptions`, `SettingsDataStore`, `ZoneDisplayOptionsControls`, `ZoneGaugeMath`, `ZoneGaugeBar`, `ZonePreviewComponents`, `ZoneSettingsScreen`, `TrackingViewModel`
- **Test Description**:
  1. *Per-Profile `showThresholdMarkers` Model & DataStore Persistence (`TST-SET-137.1`, `ZoneDisplayOptionsTest#showThresholdMarkers_copyAndEquality_TST_SET_137_1`, `SettingsDataStoreZoneGaugeTest#saveZoneDisplayOptions_andApplyToAll_persistShowThresholdMarkersIndependently_TST_SET_137_1`, `EditSensorFieldZoneDisplayTest#testEditSensorFieldDialog_showsZoneDisplayForZoneCapableMetrics_andHidesForNonZone`)*: Verify `ZoneDisplayOptions.showThresholdMarkers` defaults to `false`, persists independently across `HR_RUN`, `HR_BIKE`, and `PWR_BIKE` in `SettingsDataStore` (`getZoneDisplayOptionsFlow`, `snapshotFlow`, `saveZoneProfile`, `saveAllZoneDisplayOptions`), propagates cleanly through `ZoneDisplayOptionsDraft.applyToAllFrom` without disturbing `HRV_DFA_A1.showGauge`, and appears in `EditSensorFieldDialog` / `ZoneDisplayConfigSection` for HR/Power profiles only.
  2. *Pure-JVM Expert-Gated Marker Math, Clamping & Collision-Free Layout (`TST-SET-137.2`, refined `ATT-9767`, `ZoneGaugeMathTest#calculateThresholdMarkers_powerExpertGatingLinearFractionAndClamping_TST_SET_137_2`, `ZoneGaugeMathTest#calculateThresholdMarkers_hrSportSpecificGatingAndSnapshotResolution_TST_SET_137_2`, `ZoneGaugeMathTest#resolveMarkerLabelPlacements_combinesCloseMarkersWithin5PercentAndStaggersMediumProximity_TST_SET_137_2`)*: Verify `ZoneGaugeMath.calculateThresholdMarkers` linear `[X_min, X_max]` placement, gating (`Power`: `FTP` <- `enableCogganPowerMetrics`, `CP` <- `enableCriticalPowerModel`, `LT1` <- `enableCogganPowerMetrics || enableCriticalPowerModel`; `HR`: `LT1`, `LTHR`, `HRmax` whenever configured `> 0`, decoupled from `enableAerobicEfficiencyModel`), `[0.0f, 1.0f]` out-of-range clamping without segment weight distortion, monotonic ordering, and `resolveMarkerLabelPlacements` close-marker combination (`<= 5%`) + lane staggering.
  3. *AMOLED-Safe `ZoneGaugeBar`, Overview Bar, Live Preview & Cockpit Wiring (`TST-SET-137.3`, `ZoneThresholdMarkersUiTest#zoneGaugeBar_rendersThresholdMarkersOnlyWhenNonEmpty_withAccessibilityDescription_TST_SET_137_3`, `ZoneThresholdMarkersUiTest#zoneThresholdOverviewBar_combinesCloseFtpCpAndDisplaysProportionalSegments_TST_SET_137_3`, `ZoneThresholdMarkersUiTest#settingsScreenContent_overviewBarAlwaysVisible_andToggleUpdatesLivePreviewMarkers_TST_SET_137_3`, `ZoneThresholdMarkersUiTest#cockpitZoneGaugeState_respectsShowThresholdMarkersAndExpertGating_TST_SET_137_3`, `ZoneThresholdMarkersUiTest#trackingViewModel_liveCockpitZoneGauge_togglesThresholdMarkersAndExpertGating_TST_SET_137_3`)*: Verify `ZoneGaugeBar` renders threshold ticks with accessibility description when non-empty and renders zero ticks when empty, `ZoneThresholdOverviewBar` displays proportional segments + labeled markers, Zones Live Preview toggles markers immediately with `showThresholdMarkers`, and `TrackingViewModel` respects `showThresholdMarkers` and Expert flags.
  4. *9-Locale Parity & Visual/Contract Verification (`TST-SET-137.4`, `TranslationParityTest`, `ZoneDisplayLocalizationTest`, `ZonesSettingsPreviewPillsContractTest`, `ZonesSettingsHeaderContractTest`, `ArchitectureConformanceContractTest`, `DataStoreHotPathContractTest`)*: Verify 9/9 locale parity in `strings_athlete_thresholds.xml`, zero contract regressions, and live `emulator-5554` visual verification (`Rule 8.5`).
- **Verification Evidence**: Tier-1 targeted `:app:testDebugUnitTest --rerun` `100/100 PASS` (`0` fail, `0` err, `0` skip) across 16 suites (`ZoneThresholdMarkersUiTest` `5/5`, `ZoneGaugeMathTest` `12/12`, `ZoneDisplayOptionsTest` `5/5`, `SettingsDataStoreZoneGaugeTest` `3/3`, `SettingsDataStoreZoneAtomicTest`, `SensorFieldZoneGaugeTest`, `PhysiologicalThresholdsCardTest`, `EditSensorFieldZoneDisplayTest`, `TrackingTabConfigZoneDisplayTest`, `ZonesSettingsHeaderContractTest`, `ZonesSettingsPreviewPillsContractTest`, `ZonesSettingsPreviewLayoutTest`, `ZoneDisplayLocalizationTest`, `TranslationParityTest` `11/11`, `ArchitectureConformanceContractTest` `11/11`, `DataStoreHotPathContractTest`; `0` production compiler warnings); live `emulator-5554` (`Pixel_8_Android_15`) `installDebug` + Training Zones Bike Power **Zone & Threshold Overview** (`att9626_zone_overview.png`) & **Zone Visualization -> Threshold markers on bar** + Live Preview (`att9626_zone_markers.png`) verified via `read_file` (`CRASH_COUNT=0`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-9626/` and `docs/engineering/tickets/ATT-9626.md`.

---

### TST-SET-138: Fitness & Physiology Interactive Mean-Maximal Power (MMP) Curve Tab (`ATT-9721`, refined `ATT-9792`, `ATT-10012`, `ATT-10431`) [Verified]
- **Requirement(s)**: `REQ-SET-138`
- **Component**: `AthleteMmpBenchmarkQueries`, `WorkoutRepository`, `AthleteMmpCurveCard`, `AthleteMmpMath`, `AthleteProfileViewModel`, `AthleteProfileScreen`, `NavRoutes`, `ATrainingTrackerApp`, `WorkoutSummariesTabbedScreen`
- **Test Description**:
  1. *Real-SQLite Time-Windowed MMP Query, Spike Filtering & Tie-Breaking (`TST-SET-138.1`, `AthleteMmpBenchmarkQueriesTest#queryBenchmarks_filtersWindows42dYtd12mAllTime_andEnforcesSpikeGuard_TST_SET_138_1`, `AthleteMmpBenchmarkQueriesTest#queryBenchmarks_breaksExactWattTiesDeterministicallyByLatestWorkoutThenId_TST_SET_138_1`, `AthleteMmpBenchmarkQueriesTest#queryBenchmarks_emptyDbAndClosedDbReturnEmptyCleanly_TST_SET_138_1`)*: Verify `42d`, `YTD`, `12m`, and `ALL_TIME` window cutoffs against real SQLite `WorkoutSummaries` + `ExtremumValues`, `0 < value <= 2500 W` spike & `MAX`-only filtering, deterministic tie-breaking (latest workout then highest `workoutId`), and clean empty/closed DB handling.
  2. *Pure-JVM CP/W' Hyperbola Unit Conversion, Omission & Overlay Guards (`TST-SET-138.2`, `AthleteMmpMathTest#computeCpHyperbolaWatts_usesKilojoulesToJoulesConversion_TST_SET_138_2`, `AthleteMmpMathTest#sampleCpHyperbolaCurve_omitsWhenDisabledOrUnset_andSamplesMonotonicallyWhenValid_TST_SET_138_2`, `AthleteMmpMathTest#computeBenchmarkWPerKg_andAllTimeOverlayGuard_TST_SET_138_2`, `AthleteMmpCurveCardTest#athleteMmpCurveCard_omitsCpLegendWhenDisabledOrUnset_andOmitsDuplicateAllTimeLegendOnAllTime_TST_SET_138_2`)*: Verify $P(t) = \text{CP} + (W'_{\text{kJ}} \times 1000)/t$ unit math, non-finite/non-positive guards, clean omission when CP/W' is disabled or unset, `W/kg` calculation, and suppression of duplicate dashed All-Time curves when `ALL_TIME` is selected.
  3. *Behavioral Compose UI, Dedicated Conditional MMP Tab, Tab Stability, Window Switching & Tap-to-Workout Attribution (`TST-SET-138.3`, refined `ATT-9792`, `ATT-10012`, `ATT-10431`, `AthleteMmpCurveCardTest#athleteProfileContent_hidesMmpCardWhenNoPowerWorkouts_TST_SET_138_3`, `AthleteMmpCurveCardTest#athleteProfileContent_showsMmpCardAndHandlesWindowSwitchAndTapToWorkout_TST_SET_138_3`, `AthleteMmpCurveCardTest#athleteProfileContent_preservesSelectedTabWhenMmpTabAppearsAndClampsWhenRemoved_TST_SET_138_3`, `AthleteMmpCurveCardTest#athleteProfileContent_germanStressLocale_rendersDedicatedMmpTabCleanly_TST_SET_138_3`)*: Verify `fitness_hub_tab_mmp` and `AthleteMmpCurveCard` are cleanly omitted when `hasMmpBenchmarks == false`, *Body & Thresholds* stays uncluttered when `hasMmpBenchmarks == true`, `fitness_hub_tab_mmp` renders directly after `fitness_hub_tab_body` inside daily-workflow order `[PMC, HRV, Wellness, Body, MMP, Cardio-Power]`, selecting the dedicated MMP tab renders `AthleteMmpCurveCard` with 4 time-window pills + legend + 4 benchmark tiles, preserves active tab selection when `hasMmpBenchmarks` toggles dynamically (and clamps safely on removal), renders cleanly in German stress locale (`de-rDE-w360dp-h900dp`), dispatches window selection, and invokes `onNavigateToWorkoutDetail(workoutId)` on benchmark tap.
  4. *Navigation Backwards Compatibility, 9-Locale Parity & Contract/Visual Verification (`TST-SET-138.4`, `AthleteMmpMathTest#navRoutesWorkouts_preservesBackwardsCompatibilityAndEncodesWorkoutId_TST_SET_138_4`, `AthleteMmpCurveCardTest#rendersLightDarkAndAmoledPreviewPngForVisualInspection_TST_SET_138_4`, `SingleActivityNavigationTest`, `WorkoutSummariesTabbedScreenTest`, `AthleteProfileContractAndLocalizationTest`, `AthleteProfileTabFlowIsolationTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `TryWithResourcesCursorAuditTest`)*: Verify backwards-compatible `NavRoutes.workouts(...)`, all 8 `resolveFitnessHubTabs` permutations, 9/9 locale parity for `fitness_tab_mmp` in `strings_athlete_thresholds.xml`, zero architectural/color/cursor violations, Light/Dark/AMOLED Compose preview PNG, and live `emulator-5554` verification (`Rule 8.5`).
- **Verification Evidence**: `ATT-9792` Tier-1 targeted `:app:testDebugUnitTest --rerun` `106/106 PASS` (`0` fail, `0` err, `0` skip) across `ui.athleteprofile.*`, `TranslationParityTest` (`12/12`), and `ArchitectureConformanceContractTest` (`11/11`) incl. `AthleteMmpCurveCardTest` (`6/6`), `AthleteProfileContractAndLocalizationTest` (`8/8`), `AthleteProfileThresholdsSeparationTest` (`6/6`); live `emulator-5554` (`Pixel_8_Android_15`) DE Light & EN Dark Tab 0 + dedicated MMP tab (`ATT-9792_de_light_tab0_body.png`, `ATT-9792_de_light_tab_mmp.png`, `ATT-9792_en_dark_tab0_body.png`, `ATT-9792_en_dark_tab_mmp.png`) inspected via `read_file` + live 1-tap PR workout detail (`VO2max Intervals`) -> System Back to `Fitness & Physiologie` (`CRASH_LINES=0`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-9792/` (extending `ATT-9721` baseline `105/105 PASS`).

---

### TST-LOC-003: **Android 13+ Per-App Language Configuration & Settings Entry Suite (`ATT-9737`, `ATT-10496`)** [Verified]
- **Requirement(s)**: `REQ-LOC-003`
- **Component**: `locales_config.xml`, `AndroidManifest.xml`, `values*/strings.xml`, `AppLanguageSettingsHelper.kt`, `AdvancedTuningScreen.kt`, `PeriodsViewModel.kt`, `PeriodsScreen.kt`, `PeriodsTabsScreen.kt`
- **Test Description**:
  1. *Manifest & `locales_config.xml` 9-Locale Parity (`TST-LOC-003.1`, `TranslationParityTest#testLocaleConfig_matchesManifestAndSupportedValuesDirectories_TST_LOC_003_1`, `ManifestAndBuildConfigContractTest`)*: Parse `app/src/main/res/xml/locales_config.xml`, `app/src/main/AndroidManifest.xml`, and `app/src/main/res/values*` directories; assert `android:localeConfig="@xml/locales_config"` on `<application>` and exact set equality `{"en", "de", "es", "fr", "it", "ja", "nl", "pl", "pt"}` with zero extra/missing locales.
  2. *API 33+ Gating, Intent Dispatch & `ActivityNotFoundException` Guard (`TST-LOC-003.2`, `AppLanguageSettingsContractTest#apiGating_returnsFalseBelowTiramisuAndTrueAtAndAboveTiramisu_TST_LOC_003_2`, `AppLanguageSettingsContractTest#appLanguageCard_hiddenBelowApi33_andDispatchesIntentOnApi33Plus_TST_LOC_003_2`, `AppLanguageSettingsContractTest#advancedTuningScreen_displaysAppLanguageCardAndLaunchesActionAppLocaleSettings_TST_LOC_003_2`, `AppLanguageSettingsContractTest#launchAppLanguageSettings_catchesActivityNotFoundExceptionAndShowsToast_TST_LOC_003_2`)*: Verify `isAppLanguageSettingsSupported(32)` returns `false` and `isAppLanguageSettingsSupported(33)` returns `true`; verify `AdvancedTuningScreen` hides `settings_app_language_card` on API `< 33` and renders + dispatches `Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", packageName, null))` on API 33+, gracefully catching `ActivityNotFoundException` with localized Toast fallback.
  3. *German/Polish/Japanese Runtime Locale Switch & Regression Parity (`TST-LOC-003.3`, `AppLanguageSettingsContractTest#advancedTuningScreen_rendersAppLanguageCardCleanlyInGerman_TST_LOC_003_3`, `AppLanguageSettingsContractTest#advancedTuningScreen_rendersAppLanguageCardCleanlyInPolish_TST_LOC_003_3`, `TrackingTabLocaleSwitchRobolectricTest`, `PeriodsScreenLocaleSwitchTest`)*: Render `AdvancedTuningScreen` under German (`de`) and Polish (`pl`) qualifiers verifying card visibility and zero crashes; verify `PeriodsScreen` with a single retained `PeriodsViewModel` dynamically updates all 4 tab titles (`workout_periods__days/weeks/months/years`) across runtime `de -> pl -> ja` locale switches without stale German labels and renders single-line tab text without mid-word wrapping or clipping across `de`, `pl`, and `ja` at `360.dp`/`1.3f`; verify `TrackingTabLocaleSwitchRobolectricTest` and `ManifestAndBuildConfigContractTest` stay 100% green.
- **Verification Evidence**: `ATT-9737` (`TranslationParityTest` `12/12`, `ManifestAndBuildConfigContractTest` `7/7`, `AppLanguageSettingsContractTest` `6/6`, `TrackingTabLocaleSwitchRobolectricTest` `2/2`, live `emulator-5554` verification); extended by `ATT-10496` (`40/40 PASS`, `0` fail, `0` err, `0` skip across 7 targeted suites: `PeriodsScreenLocaleSwitchTest` `5/5` [`periodsViewModel_exposesExpectedResourceIdsInCanonicalOrder_tstLoc003_3`, `periodsScreen_retainedViewModel_updatesTabsAcrossRuntimeLocaleSwitch_deToPlAndJa_tstLoc003_3`, `periodsScreen_stressLocales_renderAllTabsSingleLineWithoutWrappingOrClipping_tstLoc003_3`, `periodsScreen_capturePolishStressLocaleScreenshot_tstLoc003_3`, `periodsScreen_captureGerman360dpFontScale1_3Screenshot_tstLoc003_3`], `PeriodsScreenComposeNavigationTest` `2/2`, `PeriodsViewModelTest` `17/17`, `PeriodsProgressAndEmptyStateUiTest` `3/3`, `AftermathDesignGuidelineComplianceUiTest` `8/8`, `TrackingTabLocaleSwitchRobolectricTest` `3/3`, `AndroidViewModelReflectionContractTest` `2/2`; `Rule 8.5` PNGs `periods_screen_pl.png` & `periods_screen_de_360dp_1_3x.png` inspected via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10496/`).

---

### TST-LOC-004: Static Chip-Row Wrapping Audit & Multi-Locale Compact-Width Overflow Verification (`ATT-9742`) [Verified]
- **Requirement(s)**: `REQ-LOC-004`
- **Component**: `ChipRowWrappingAuditContractTest`, `SourceTextReadingAuditContractTest`, `StressLocaleComposeTestHelper`, `StressLocaleComposeTestHelperTest`, `OfflineMapLayerSwitcherUiTest`, `TrackingTabLocaleSwitchRobolectricTest`, `MorningHrvCheckScreenTest`
- **Priority**: Medium | **Type**: Non-Functional | **Verification Method**: Unit, Inspection
- **Test Description**:
  1. *Static Chip-Row Wrapping Contract & Negative Self-Tests (`TST-LOC-004.1`, `ChipRowWrappingAuditContractTest`)*: Scan all `app/src/main/` `.kt` files asserting 0 multi-chip groups (`FilterChip`/`AssistChip`/`InputChip` >= 3 or iterated) inside fixed non-wrapping `Row` containers (exempting `horizontalScroll` rows, `FlowRow`, and `LazyRow`), and prove via negative self-tests that synthetic fixed `Row` snippets with 4 localized `FilterChip`s or `forEach` loops fail deterministically while `FlowRow`/`LazyRow`/`horizontalScroll` pass.
  2. *Reusable Multi-Locale Compact-Width Overflow Helper & Wired UI Suites (`TST-LOC-004.2`, `StressLocaleComposeTestHelperTest`, `OfflineMapLayerSwitcherUiTest`, `TrackingTabLocaleSwitchRobolectricTest`, `MorningHrvCheckScreenTest`)*: Execute `StressLocaleComposeTestHelper.runAcrossStressLocales` at `360.dp` width and `fontScale = 1.3f` across `de`, `pl`, `es`, `fr` asserting single-line zero-overflow `GetTextLayoutResult` and bounds on chips, segmented buttons, and tracking tabs, and prove deterministically that a fixed `Row` with 4 localized `FilterChip`s (`Krank`, `Alkohol`, `Reise`, `Ruhetag` / `de`, `pl`) fails the overflow assertion.
- **Verification Evidence**: Tier-1 targeted `:app:testDebugUnitTest --rerun` `62/62 PASS` (`0` fail, `0` err, `0` skip) across 11 suites (`ChipRowWrappingAuditContractTest` `4/4`, `StressLocaleComposeTestHelperTest` `4/4`, `MorningHrvCheckScreenTest` `20/20`, `OfflineMapLayerSwitcherUiTest` `5/5`, `TrackingTabLocaleSwitchRobolectricTest` `3/3`, `SourceTextReadingAuditContractTest` `6/6`, `UiReflectionOnlyTestAuditContractTest` `4/4`, `SportingJourneyComponentsTest` `3/3`, `WorkoutClusterTrendCardPolishTest` `4/4`, `WorkoutClusterTrendLayoutAndVisibilityTest` `5/5`, `EditSensorFieldDialogOrderTest` `4/4`); live `emulator-5554` (`Pixel_8_Android_15`) `:app:installDebug` + `EditSensorFieldDialog` `FlowRow` verification (`docs/engineering/walkthroughs/img/ATT-9742_emulator_flowrow_ui.png`, `0` crashes in `logcat -b crash -d`) inspected via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-9742/` and `docs/engineering/tickets/ATT-9742.md`.

---

### TST-SET-139: Authoritative Workout Cluster Centroid & `preview_paths` Reconciliation Verification (`ATT-9789`) [Verified]
- **Requirement(s)**: `REQ-SET-139`
- **Component**: `WorkoutClusterCentroidReconciliationTest`, `WorkoutClusterPreviewPersistenceTest`, `WorkoutClusterDeleteTest`, `EditWorkoutClusterTest`, `WorkoutClusterApexTest`, `WorkoutClusterRepositoryTest`, `MainActivityLifecycleTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *1-Hit, Multi-Hit & Create-New Reassignment Reconciliation (`TST-SET-139.1`, `WorkoutClusterCentroidReconciliationTest#reassignFromOneHitAndMultiHitCluster_restoresExactSourceAndUpdatesTarget_tstSet139_1`, `#createNewClusterFromMisassignedWorkout_healsPreviousCluster_tstSet139_1`)*: In real Robolectric SQLite (`RouteClusters.db` + `WorkoutSummaries.db`), poison a 1-hit cluster (`Bäcker und Bank`) via live finish with a misclassified workout (`w999`) including partial altitude extrema, then reassign `w999` to a multi-hit target cluster (`Zum Bäcker`) via `assignClusterToWorkout`, `moveWorkoutToCluster`, and `createNewClusterFromWorkout`. Assert source restores exact surviving centroid, independent `minAlt`/`maxAlt` means, bounds, sport (`sportId > 0L`), `hitCount`, and `previewPaths` (zero phantom polylines), target incorporates `w999`, and moving the sole remaining member leaves `hitCount = 0`, `previewPaths = emptyList()`, and row preserved (`REQ-SET-037`).
  2. *Unassignment, Deletion, Sport Change, Retention-Pruned `ATT-296` & Idempotent Live Finish (`TST-SET-139.2`, `WorkoutClusterCentroidReconciliationTest#unassignAndDeleteWorkout_recomputesExactSurvivingCentroidAndStripsPhantomPreviews_tstSet139_2`, `#liveFinishAndRetentionPrunedCluster_preservesLifetimeHitCountAndAvoidsDoubleCounting_tstSet139_2`, `#onWorkoutSportChanged_updatesMajoritySportWithoutHitCountInflationOrCentroidDrift_tstSet139_2`)*: Unassign (`unassignClusterFromWorkout`), delete (`onWorkoutDeleted`), change sport (`onWorkoutSportChanged`), move out, and finish workouts on 2-hit, 1-hit, and `ATT-296` retention-pruned (`hitCount = 63`, `21` surviving summaries) clusters across both high-confidence (`updateWorkoutClusterId` + `onWorkoutFinished`) and low-confidence (`assignClusterToWorkout` + `onWorkoutFinished`) paths, asserting exact surviving centroids, zero phantom `previewPaths`, zero double-counting on low-confidence finish, `63 -> 64` increment on high-confidence finish, `64 -> 63` preservation on move/delete, and majority sport update with zero `hitCount` inflation or centroid drift on sport change.
  3. *One-Time Mutex-Serialized Startup & Refresh Self-Healing Migration (`TST-SET-139.3`, `WorkoutClusterCentroidReconciliationTest#healDriftedClustersIfPending_repairsIdempotentlyAndSerializesConcurrentRefresh_tstSet139_3`)*: Seed drifted `RouteClusters.db` rows (poisoned 1-hit with 5 phantom previews, 2-hit with 3 previews, 0-member with stale previews, and `ATT-296` retention-pruned `hitCount = 25` cluster) with `SP_KEY_LAST_CENTROID_PREVIEW_REPAIR = 0`; run `triggerDriftedClusterHealIfPending()` / `healDriftedClustersIfPending()` concurrently with `refreshClusters()`; assert `centroidRepairMutex` serialization publishes healed `_allClusters`, `ATT-296` `hitCount == 25` preservation, pref set to `1` strictly on clean completion (stays `0` on failure), and zero writes on second run. Verify `WorkoutClusterPreviewPersistenceTest`, `WorkoutClusterDeleteTest`, and `MainActivityLifecycleTest` isolation.
  4. *Architecture, LoC Budgets, ABI & Detekt Contracts (`TST-SET-139.4`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `:app:detekt`)*: Verify `WorkoutClusterEngine.kt <= 1,635` LoC (`0` `.ui.*` imports, baseline ratcheted if `<= 1,500`), `WorkoutRepository.kt <= 5,117` LoC, `WorkoutClusterReconciler.kt <= 1,500` LoC, `0` ABI drift, `RouteClusters.db` v11 & `WorkoutSummaries.db` v33 parity, and `0` new Detekt findings.
- **Verification Evidence**: Verified (`ATT-9789`, SHA `d659ae91`, `212/212 PASS` across `28/28` targeted suites, `0` new Detekt findings, live `emulator-5554` cold-start smoke `CRASH_LOGCAT_CLEAN` + `Rule 8.5` PNG `docs/engineering/walkthroughs/img/ATT-9789_emulator_smoke.png`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9789/`): `WorkoutClusterCentroidReconciliationTest.kt` (`WorkoutClusterCentroidReconciliationTest#reassignFromOneHitAndMultiHitCluster_restoresExactSourceAndUpdatesTarget_tstSet139_1`, `WorkoutClusterCentroidReconciliationTest#createNewClusterFromMisassignedWorkout_healsPreviousCluster_tstSet139_1`, `WorkoutClusterCentroidReconciliationTest#unassignAndDeleteWorkout_recomputesExactSurvivingCentroidAndStripsPhantomPreviews_tstSet139_2`, `WorkoutClusterCentroidReconciliationTest#liveFinishAndRetentionPrunedCluster_preservesLifetimeHitCountAndAvoidsDoubleCounting_tstSet139_2`, `WorkoutClusterCentroidReconciliationTest#onWorkoutSportChanged_updatesMajoritySportWithoutHitCountInflationOrCentroidDrift_tstSet139_2`, `WorkoutClusterCentroidReconciliationTest#healDriftedClustersIfPending_repairsIdempotentlyAndSerializesConcurrentRefresh_tstSet139_3`), `WorkoutClusterPreviewPersistenceTest` (`2/2`), `WorkoutClusterDeleteTest` (`2/2`), `EditWorkoutClusterTest` (`13/13`), `WorkoutClusterApexTest` (`9/9`), `WorkoutClusterImportIntegrityTest` (`3/3`), `WorkoutRepositoryStressTest` (`1/1`), `MainActivityLifecycleTest` (`16/16`), `ArchitectureConformanceContractTest` (`13/13`), `InterfaceSignatureDriftContractTest` (`3/3`), `DetailedDesignParityContractTest` (`3/3`), `DatabaseSchemaRegistryParityContractTest` (`2/2`).

---

### TST-SET-140: Longitudinal MMP Peak-Density Heatmap & P50 Median Verification (`ATT-9821`) [Verified]
- **Requirement(s)**: `REQ-SET-140`
- **Component**: `AthleteMmpBenchmarkQueriesTest`, `AthleteMmpCurveCardTest`, `AthleteProfileTabFlowIsolationTest`, `MmpDensityCalculatorTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`
- **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Test Description**:
  1. *Longitudinal SQLite Peak Distribution, `>= 3` Distinct-Workout Gate & All 4 Windows (`TST-SET-140.1`, `AthleteMmpBenchmarkQueriesTest#queryDensityGrid_enforcesMinimum3DistinctWorkoutsAndDeduplicatesSameWorkoutRows_TST_SET_140_1`, `#queryDensityGrid_concentratesPeakDensityAround240WClusterBelow340WOutlier_andRespectsAll4Windows_TST_SET_140_1`)*: In real Robolectric SQLite (`WorkoutSummaries.db`), verify `< 3` distinct workouts (even with duplicate rows for one workout and invalid `> 2500 W` / non-`MAX` / `<= 0` rows) return `isAvailable == false`; verify `10` rides clustering around `240 W` at `5m` + `1` standout peak at `340 W` in `42d` yield `isAvailable == true`, `sampleCounts == 11`, exact P50 median `240 W`, peak KDE intensity near `240 W` (`> 0.85`) far above `340 W` (`< 0.35`), strictly increasing sample counts across `42d -> YTD -> 12m -> All-Time`, and safe `EMPTY` on closed DB.
  2. *Interactive Toggle Pill, Graceful Fallback & Non-Trapping Tap/Long-Press Scrub vs. `HorizontalPager` Sliding (`TST-SET-140.2`, updated `ATT-10037`, `AthleteMmpCurveCardTest#athleteMmpCurveCard_densityToggleAndScrubReadout_workAndResetOnWindowChange_TST_SET_140_2`, `#athleteMmpCurveCard_hidesDensityToggleAndLegendsWhenUnavailable_TST_SET_140_2`, `#athleteProfileContent_horizontalSwipeOnMmpCanvasSlidesHorizontalPager_TST_SET_140_2`, `#athleteProfileContent_mmpCanvasTapTogglesAndLongPressDragScrubsWithoutPaging_TST_SET_140_2`, `AthleteMmpMathTest#resolveNextTapDuration_selectsNewDurationAndTogglesOffOnRepeatTap_TST_SET_140_2`)*: Verify Density toggle ON/OFF updates selection state, invokes callback, hides/shows `Median (P50)` and `Density` legends; verify short tap opens the above-Canvas scrub readout bar displaying Duration, Max, Median, `W/kg`, and workout sample count `11 rides` while re-tapping the same spot toggles it off cleanly; verify normal horizontal swipes left and right directly across `athlete_mmp_chart_canvas` slide `AthleteProfileContent`'s `HorizontalPager` cleanly to adjacent tabs (`PMC` / `Body & Thresholds`) without triggering scrub readout; verify long-press-and-drag scrubs smoothly across durations (`5s -> 20m`) while keeping `HorizontalPager` anchored on the MMP tab; verify toggling Density OFF hides Median, dismiss button clears the bar, switching windows clears stale scrub state, and `MmpDensityGrid.EMPTY` hides the toggle cleanly.
  3. *Theme/Locale Visual Parity, Isolation & Architecture Contracts (`TST-SET-140.3`, `AthleteMmpCurveCardTest#athleteMmpCurveCard_rendersLongitudinalDensityLightAndAmoledPreviewPng_TST_SET_140_3`, `#athleteMmpCurveCard_germanLocale360dpDark_rendersDensityAndScrubWithoutClipping_TST_SET_140_3`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `AthleteProfileTabFlowIsolationTest`)*: Verify Light, AMOLED Dark, and German `360.dp` Dark preview renders (written to gitignored `app/build/outputs/test_previews/`), 9-locale parity (`athlete_profile_mmp_scrub_samples`), zero inline hex colors, `WorkoutRepository.kt <= 5,117` LoC, zero PMC recomputations, and live `emulator-5554` Light/Dark/scrub/toggle visual inspection (`Rule 8.5`).
- **Verification Evidence**: Verified (`ATT-9821` & `ATT-10037`, `68/68 PASS` across 9 targeted MMP/AthleteProfile suites + `:app:detekt` `0` findings + `0` new Kotlin warnings, live `emulator-5554` `de` + `en` tap/repeat-tap-toggle/swipe-left/swipe-right `CRASH_COUNT=0` + 3 PNGs inspected via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10037/`): `AthleteMmpCurveCardTest.kt` (`12/12`: `AthleteMmpCurveCardTest#athleteProfileContent_horizontalSwipeOnMmpCanvasSlidesHorizontalPager_TST_SET_140_2`, `AthleteMmpCurveCardTest#athleteProfileContent_mmpCanvasTapTogglesAndLongPressDragScrubsWithoutPaging_TST_SET_140_2`, `AthleteMmpCurveCardTest#athleteMmpCurveCard_densityToggleAndScrubReadout_workAndResetOnWindowChange_TST_SET_140_2`, `AthleteMmpCurveCardTest#athleteMmpCurveCard_hidesDensityToggleAndLegendsWhenUnavailable_TST_SET_140_2`, `AthleteMmpCurveCardTest#athleteMmpCurveCard_rendersLongitudinalDensityLightAndAmoledPreviewPng_TST_SET_140_3`, `AthleteMmpCurveCardTest#athleteMmpCurveCard_germanLocale360dpDark_rendersDensityAndScrubWithoutClipping_TST_SET_140_3`), `AthleteMmpMathTest` (`6/6`: incl. `AthleteMmpMathTest#resolveNextTapDuration_selectsNewDurationAndTogglesOffOnRepeatTap_TST_SET_140_2`, `AthleteMmpMathTest#resolveScrubReadout_anchorSnapZoneReturnsExactAnchorMaxMedianAndSampleCount_TST_SET_140_2`), `AthleteMmpBenchmarkQueriesTest` (`7/7`), `AthleteProfileContractAndLocalizationTest` (`8/8`), `AthleteProfileTabFlowIsolationTest` (`4/4`), `AthleteProfileThresholdsSeparationTest` (`6/6`), `AthleteProfileViewModelCardioPowerTest` (`6/6`), `AthleteProfileViewModelHrvTest` (`12/12`), `AthleteProfileViewModelPmcDeletionTest` (`7/7`).

---

### TST-SET-141: Polar H10 Offline Backfill Multi-Column RR_INTERVAL & Per-Device HR/RR/HRV Verification Suite (`ATT-10007`) [Verified]
- **Requirement(s)**: `REQ-SET-141`
- **Component**: `WorkoutSamplesHrBackfillTest`, `PolarH10OfflineControllerTest`, `HrvPostWorkoutRecomputerTest`, `WorkoutPostProcessingCoordinatorTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`, `SystemDataExchangeRequirementsContractTest`
- **Jira**: `ATT-10007`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Multi-Column Gap-Only SQLite Patching, Exact Cell Counting, SQL Quoting & Idempotency (`TST-SET-141.1`, `WorkoutSamplesHrBackfillTest`)*:
     • Dual-HRM dropout: verify non-null live main `HR` (Verity Sense) and non-H10 columns (`"HR (Polar Verity Sense)"`, `POWER`, `LATITUDE`) are strictly preserved while `NULL`/`<= 0` cells in main `RR_INTERVAL`, `"HR (Polar H10)"`, and `"RR_INTERVAL (Polar H10)"` within `<= 5_000 ms` are populated from anchored offline beats; out-of-window rows (`> 5_000 ms`) stay `NULL`; verify candidate missingness-flag projection skips no-op rows and computes exact `patchedRowCount`/`hrCellsPatched`/`rrCellsPatched`, `COALESCE(?, col)` never writes `0` over `NULL`, `!hasRrData` omits RR columns, and distinct-name `Set<String>` unique fallback runs strictly when exact `deviceName` matched `0` columns (skipping ambiguous 2-H10 fallback).
     • Single-H10 dropout, zero-gap `hasMissingPerDeviceOrRrSamples() == false` on absent RR/H10 columns, empty-table swim path (with exact `HR` + `RR_INTERVAL` counts), absent per-device column non-fabrication, SQL identifier escaping (`Rainer's "H10"`), and 2nd-run idempotency (`0` patched rows).
  2. *Stop-Time vs. Deferred `syncPendingWorkout` Parity, Dual-HRM Tail-Dropout `shouldBackfill` & `AccumulatedSensors` (`TST-SET-141.2`, `PolarH10OfflineControllerTest`)*:
     • Verify both `stopAndBackfillWorkout()` and `syncPendingWorkout()` resolve H10 `deviceName`, preserve `buildAnchoredSamples()` signature, update existing `PolarH10OfflineControllerTest` mocks for `patchMissingHrAndRrSamples()`, conditionally upsert `SensorType.HR` / `SensorType.RR_INTERVAL` (`REQ-TRK-084.4`), and delete flash strictly after commit.
     • Verify `@JvmOverloads` `shouldBackfill(..., deviceName)` (3-arg & 4-arg with `targetDevice.name`) returns `true` when main `HR` is 100% populated (Verity Sense) and `WorkoutRr.db` has no `ARTIFACT_GAP` yet `RR_INTERVAL` or `"HR (<H10>)"` has `NULL` tail-dropout rows, while preserving Zero-Gap Fast Path when columns are absent or complete.
  3. *Composite & Disambiguated Per-Device H10 `HRV_*` Recomputation & `CSVFileWriter` Export Parity (`TST-SET-141.3`, `HrvPostWorkoutRecomputerTest`)*:
     • Verify `HrvPostWorkoutRecomputer.recomputeWorkout()` populates composite `HRV_DFA_A1`, `HRV_RMSSD`, `HRV_ARTIFACT_RATE`, centered 120s `HRV_SDNN` (+ preserved `sessionSdnn` extrema) AND existing `"HRV_* (Polar H10)"` (and custom-named H10 via `DevicesDatabaseManager`) across the dropout window without overwriting `"HRV_* (Garmin HRM-Pro)"`; verify multi-H10 disambiguation (`2` paired H10s in `Devices.db` / `1` in table updates that `1`; `2` distinct H10s in same table logs warning & updates composite only), confirmed non-H10 GATT device named `"Polar H10"` in `Devices.db` excluded without `isPolarH10Name` fallback, and `CSVFileWriter` exports continuous non-empty `RR_INTERVAL`, `"HR (Polar H10)"`, `"RR_INTERVAL (Polar H10)"`, and `"HRV_* (Polar H10)"` cells across the gap.
  4. *LoC Ceilings, ABI Signatures, Cursor Leak & Governance Contracts (`TST-SET-141.4`)*:
     • Verify `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`, and `SystemDataExchangeRequirementsContractTest` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10007`, Tier-1 targeted `:app:testDebugUnitTest --rerun` `310/310 PASS` across `28` suites, `0` failures, `0` skips, `0` new compiler warnings, `N/A - 0 string changes`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10007/`): `WorkoutSamplesHrBackfillTest` (`5/5`: `WorkoutSamplesHrBackfillTest#testPatchMissingHrAndRrSamples_dualHrmPreservesLiveMainHrAndFillsRrAndPerDeviceIdempotently_TST_SET_141_1`, `WorkoutSamplesHrBackfillTest#testPatchMissingHrAndRrSamples_quotingAbsentColsHrOnlyFallbackAndEmptyTable_TST_SET_141_1`), `PolarH10OfflineControllerTest` (`29/29`: `PolarH10OfflineControllerTest#testStopAndBackfill_dualHrmTailDropout_detectsMissingRrAndPassesDeviceName_TST_SET_141_2`, `PolarH10OfflineControllerTest#testSyncPendingWorkout_resolvesH10DeviceNameAndRecordsHrAndRrAccumulatedSensors_TST_SET_141_2`), `HrvPostWorkoutRecomputerTest` (`16/16`: `HrvPostWorkoutRecomputerTest#testRecomputeWorkout_populatesCompositeSdnnAndSingleH10PerDeviceHrvAndCsvExport_TST_SET_141_3`, `HrvPostWorkoutRecomputerTest#testRecomputeWorkout_multiH10DisambiguationAndAuthoritativeDevicesDbExclusion_TST_SET_141_3`), `PolarVeritySenseOfflineControllerTest` (`33/33`), `WorkoutPostProcessingCoordinatorTest` (`10/10`), `WorkoutSamplesDatabaseManagerTest` (`12/12`), `WorkoutSamplesDatabaseManagerEscapingTest` (`6/6`), `ArchitectureConformanceContractTest` (`14/14`), `InterfaceSignatureDriftContractTest` (`3/3`), `DetailedDesignParityContractTest` (`3/3`), `TryWithResourcesCursorAuditTest` (`5/5`), `SystemDataExchangeRequirementsContractTest` (`4/4`), plus 16 sibling `banalservice.devices.bluetooth_le.polar.*` suites (`170/170`).

---

### TST-SET-142: Built-in Gravel & Hike SportType Seeding, Non-Destructive v4 Migration & 9-Locale Parity (`ATT-10052`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement**: `REQ-SET-142`
- **Type**: Unit, Integration
- **Component**: `SportTypeDatabaseManager.java`, `res/values*/strings.xml`
- **Test Description**:
  1. *Fresh v4 Seeding, Schema Parity & Null-Safe Strava Enum Fallback (`TST-SET-142.1`, `SportTypeRealSqliteMigrationTest`, `SqliteSchemaParityContractTest`, `SportTypeDatabaseManagerStravaTest`)*:
     • Verify fresh `SportType.db` v4 `onCreate()` seeds 7 built-in defaults (`Other`, `Run`, `Bike`, `Walk`, `MTB`, `Gravel`, `Hike`) with exact `BSportType` (`BIKE`/`RUN`), speed bands (`4.75..8.75 m/s`, `0.1..2.0 m/s`), export names (`GravelRide`/`gravel`/`Biking`/`Cycling`/`Bike` and `Hike`/`hike`/`Walking`/`Hiking`/`Walk`), `is_placeholder = 0`, and `canDelete(6) == true`, `canDelete(7) == true`.
     • Verify `SqliteSchemaParityContractTest#testSportTypeDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032` and `PRAGMA table_info(SportTypes)` match 100% between fresh v4 `onCreate()` and upgraded `v1 -> v4` / `v3 -> v4` (`Rule 64`).
     • Verify `SportTypeDatabaseManagerStravaTest` enum-fallback `getBSportTypeFromStravaName` resolves `"GravelRide"` -> `BIKE`, `"Hike"` -> `RUN`, and unknown Strava name -> `UNKNOWN` with zero NPE.
  2. *Non-Destructive Upgrade, Custom ID Preservation, Unicode Dedup, Placeholder Non-Interference & Inverted Prefs (`TST-SET-142.2`, `SportTypeRealSqliteMigrationTest`, `SportTypeDatabaseUpgradeTest`)*:
     • Verify `v3 -> v4` with user custom sports occupying `_id = 6` (`Rollerblading`) and `_id = 7` (`Kayaking`) preserves IDs `6` and `7` untouched and inserts `Gravel` and `Hike` via `AUTOINCREMENT` at `_id >= 8`.
     • Verify `v3 -> v4` Java Unicode-safe deduplication (`COALESCE(is_placeholder, 0) = 0`) across `"gravel"` (`stravaName = "Ride"`), `"Wandern"`, non-ASCII uppercase `"RANDONNÉE"` (fr) / `"WĘDRÓWKA"` (pl), Strava `"GravelRide"` / `"Hike"` on custom-named rows, and `is_placeholder IS NULL` active rows; verify `is_placeholder = 1` placeholder row does NOT suppress active Gravel/Hike seeding; blank/null names do not falsely match; re-running `onUpgrade` inserts `0` rows.
     • Verify inverted/non-finite speed prefs (`maxRun >= maxMtb`, `maxMtb >= maxBike`, `minWalk >= maxWalk`, `NaN`/negative) fall back via `resolveSpeedBand()` to `[4.75, 8.75]` (Gravel) and `[0.1, 2.0]` (Hike); chained `v1 -> v4` runs atomically; step calls `onUpgrade(db, 1, 3)` / `(2, 3)` skip v4; `onDowngrade(db, 4, 3)` throws `SQLiteException` without data loss.
  3. *Swimming, Schema Registry, Backup Cycle, Speed Priors & Compose UI (`TST-SET-142.3`, `SportTypeSwimTemplateTest`, `SportTypeViewModelRefreshTest`, `SportTypesTabsScreenComposeTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest`, `SportSpeedPriorsLoaderTest`)*:
     • Verify fresh DB seeds 7 defaults without `Swimming` (activating `Swimming` yields 8 rows with `swimId > SYSTEM_SPORT_ID_THRESHOLD`), built-in `"GravelRide"` resolves to seeded Gravel `_id = 6L` while custom-sport round-trip with a non-seeded Strava type (`"TrailRun"` / `"EMountainBikeRide"`) preserves `TST-INT-003`, all 3 Robolectric setups stub `sport_type_gravel`/`sport_type_hike`, `DatabaseSchemaRegistry.getMaxSupportedVersion("SportType.db") == 4` and rejects v5, `.attbackup` backup/restore cycle passes, `SportSpeedPriors` bounds stay unchanged, and `SportTypeViewModel`/`SportTypesTabsScreen` display `Gravel` (Bike tab) & `Hike` (Run tab).
  4. *9-Language Localization Parity & Code Hygiene Contracts (`TST-SET-142.4`, `TranslationParityTest`, `TryWithResourcesCursorAuditTest`, `ArchitectureConformanceContractTest`)*:
     • Verify 100% 9/9 locale parity for `sport_type_gravel` and `sport_type_hike` with zero emojis, zero cursor leaks, and `SportTypeDatabaseManager.java <= 1,150` LoC.
- **Verification Evidence**: Verified (`ATT-10052`, Tier-1 targeted `:app:testDebugUnitTest --rerun` `88/88 PASS` across `16` suites, `0` failures, `0` skips, `:app:detekt` PASS, `:app:pmdMain` `0` violations in `SportTypeDatabaseManager.java`, `9/9` locale parity, live `emulator-5554` v3->v4 upgrade `user_version=4` + `CRASH_LOGCAT_CLEAN` + 3 visually inspected PNGs, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10052/`): `SportTypeRealSqliteMigrationTest` (`6/6`: `SportTypeRealSqliteMigrationTest#testFreshV4OnCreate_seedsSevenDefaultsWithGravelAndHikeAndSchemaParity_TST_SET_142_1`, `SportTypeRealSqliteMigrationTest#testUpgradeV3ToV4_preservesCustomIds6And7AndAppendsGravelAndHike_TST_SET_142_2`, `SportTypeRealSqliteMigrationTest#testUpgradeV3ToV4_deduplicatesUnicodeAndStravaAndIgnoresPlaceholdersAndInvertedPrefs_TST_SET_142_2`), `SqliteSchemaParityContractTest` (`6/6`: `SqliteSchemaParityContractTest#testSportTypeDbHelper_onCreateAndOnUpgradeParity_TST_DAT_032`), `SportTypeDatabaseUpgradeTest` (`11/11`: `SportTypeDatabaseUpgradeTest#testResolveSpeedBand_guardsInvertedNegativeAndNonFiniteBounds_TST_SET_142_2`), `SportTypeDatabaseManagerStravaTest` (`5/5`: `SportTypeDatabaseManagerStravaTest#testGetBSportTypeFromStravaName_enumFallbackResolvesGravelHikeAndUnknownSafely_TST_SET_142_1`), `SportTypeSwimTemplateTest` (`7/7`: `SportTypeSwimTemplateTest#testFreshDatabase_seedsSevenBuiltInDefaultsWithoutSwimming`, `SportTypeSwimTemplateTest#testStravaSportTypeMapping_noUploadAndGravelRideRoundTrip_TST_INT_002_TST_INT_003`), `SportTypeViewModelRefreshTest` (`2/2`), `SportTypesTabsScreenComposeTest` (`2/2`), `SportTypesTabsScreenContractTest` (`3/3`), `SportTypeViewModelRetiredTest` (`3/3`), `EditSportTypeDialogContractTest` (`2/2`), `SportSpeedPriorsLoaderTest` (`2/2`), `DatabaseSchemaRegistryParityContractTest` (`2/2`), `BackupMigrationCycleTest` (`6/6`), `TranslationParityTest` (`12/12`), `TryWithResourcesCursorAuditTest` (`5/5`), `ArchitectureConformanceContractTest` (`14/14`).

---

### TST-SET-143: Preserve Non-Empty Live `.polar_raw.csv.gz` Sidecar on Polar H10 Offline RR Backfill (`ATT-10008`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-SET-117`
- **Component**: `PolarRawTelemetryReader.kt`, `PolarRawTelemetryRecorder.kt`, `PolarH10OfflineController.kt`
- **Jira**: `ATT-10008`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *O(1) Pure-JVM Sidecar Probe (`TST-SET-143.1`, `PolarRawTelemetryReaderTest`)*: Verify `probeFile()`/`probeStream()` returns `hasValidDataRow = true, isNonEmptyLiveSidecar = true` for Schema v1/v2 `"LIVE"` sidecars (incl. `\r\n`), crash-truncated live `.tmp` streams, and valid-row files with missing/corrupt `# metadata:` (fail-safe live), returns `isNonEmptyLiveSidecar = false` for `"OFFLINE"`, missing, 0-byte, corrupt non-GZIP, and header-only (0 valid rows) files, and short-circuits on the first valid row without consuming large streams.
  2. *Live Sidecar, Salvageable `.tmp`, Concurrency & Degenerate-File Guards (`TST-SET-143.2`, `PolarRawTelemetryRecorderTest`)*: Verify `@Synchronized recordOfflineExercise()` preserves finalized live `.polar_raw.csv.gz` and crash-truncated salvageable live `.polar_raw.csv.gz.tmp` byte-for-byte untouched (preserving `PolarRawSidecarRecovery.recoverAbandonedTmpToFinal()`), skips when `activeRecorder?.fileBaseName == fileBaseName` while allowing offline writes for a different `fileBaseName`, serializes safely against concurrent `stopActiveSession()`, writes Schema v2 `"OFFLINE"` via isolated `.offline.tmp` (zero orphans) for absent/0-byte/corrupt/header-only/prior-`"OFFLINE"` files, filters `rr <= 0`, and guards blank `fileBaseName`, `RawSensorRetentionPolicy.OFF`, and blank `filesDir.path`.
  3. *Stop-Time & Deferred Aftermath Backfill Parity (`TST-SET-143.3`, `PolarH10OfflineControllerTest`)*: Preserving `REQ-SET-105`, `REQ-SET-117`, and `REQ-EXP-053` with real temp `filesDir`, verify `stopAndBackfillWorkout()` and `syncPendingWorkout()` both preserve existing live `.polar_raw.csv.gz` byte-for-byte while committing RR intervals to `WorkoutRr.db`, patching `WorkoutSamples.db`, and removing strap flash, and write `"OFFLINE"` `.polar_raw.csv.gz` strictly when no live sidecar exists.
  4. *Regression & Architecture Contracts (`TST-SET-143.4`)*: Verify `PolarRawTelemetryPrunerTest`, `RawSensorFileExporterTest`, `PolarDualImuBoundedHeapStressTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, and `DetailedDesignParityContractTest` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10008`, Tier-1 targeted `:app:testDebugUnitTest --rerun` `289/289 PASS` across `25` suites, `0` fail, `0` err, `0` skip, `0` new compiler warnings, `N/A - 0 string changes`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10008/`): `PolarRawTelemetryReaderTest` (`9/9`: `PolarRawTelemetryReaderTest#probeFile_classifiesLiveOfflineTruncatedMissingMetadataAndDegenerateFiles_TST_SET_143_1`, `PolarRawTelemetryReaderTest#probeStream_shortCircuitsOnFirstValidRowWithoutReadingFullLargeArchive_TST_SET_143_1`), `PolarRawTelemetryRecorderTest` (`17/17`: `PolarRawTelemetryRecorderTest#recordOfflineExercise_preservesFinalizedLiveSidecarAndSalvageableLiveTmpByteForByte_TST_SET_143_2`, `PolarRawTelemetryRecorderTest#recordOfflineExercise_guardsActiveRecorderConcurrencyAndDegenerateFiles_TST_SET_143_2`), `PolarH10OfflineControllerTest` (`31/31`: `PolarH10OfflineControllerTest#testStopAndBackfill_preservesExistingLiveSidecarByteForByteWhileWritingOfflineWhenAbsent_TST_SET_143_3`, `PolarH10OfflineControllerTest#testSyncPendingWorkout_preservesExistingLiveSidecarAndWritesOfflineWhenAbsent_TST_SET_143_3`), `PolarRawTelemetryPrunerTest` (`6/6`), `PolarDualImuBoundedHeapStressTest` (`1/1`), `RawSensorFileExporterTest` (`6/6`), `WorkoutPostProcessingCoordinatorTest` (`10/10`), `ArchitectureConformanceContractTest` (`14/14`), `InterfaceSignatureDriftContractTest` (`3/3`), `DetailedDesignParityContractTest` (`3/3`), plus 15 sibling `banalservice.devices.bluetooth_le.polar.*` suites (`189/189`).

---

### TST-SET-144: Configurable Golden Cheetah SubSport Persistence, Override Precedence, UI & 9-Locale Parity (`ATT-10080`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-SET-143`
- **Component**: `SportTypeDatabaseManager.java`, `SportTypesRepository.kt`, `ExportSportMapper.kt`, `GCFileWriter.java`, `SportTypeViewModel.kt`, `EditSportTypeDialog.kt`, `SportTypesTabsScreen.kt`, `res/values*/strings_export.xml`
- **Jira**: `ATT-10080`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *`SportType.db` v5 -> v6 Schema Parity, Built-In Default Seeding, Non-Clobbering Backfill & Repository CRUD (`TST-SET-144.1`, `SportTypeRealSqliteMigrationTest`, `SportTypeDatabaseUpgradeTest`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest`, `SportTypeSwimTemplateTest`)*:
     • Verify fresh v6 `onCreate()` creates 13 columns (`gcSubSport text DEFAULT ''`), seeds `MTB -> "Mountain"`, `Gravel -> "Gravel Cycling"`, `Hike -> "Hiking"`, and `""` for `Other`/`Run`/`Bike`/`Walk` (keeping `Swim` unseeded).
     • Verify `v1 -> v4`, `v1 -> v6`, `v3 -> v6`, and `v5 -> v6` upgrades succeed without `no column named gcSubSport` errors (proving `buildDefaultSportContentValues()` remains v4-safe), yield 100% identical `PRAGMA table_info(SportTypes)` as fresh `onCreate()` (`Rule 64`, `SqliteSchemaParityContractTest`), backfill `MTB` (`BIKE`, incl. `_id = 5L` only when `BIKE`), `Gravel` (`BIKE`), and `Hike` (`RUN`) across English, German, and Japanese fixtures, preserve pre-existing non-blank user `gcSubSport`, `osmRenderTheme`, custom sports, and placeholder rows (`is_placeholder = 1`), stay idempotent on repeat `onUpgrade`, and strictly throw `SQLiteException` on `onDowngrade(6, 5)`.
     • Verify `getGcSubSport(id)` returns `""` for `<= 0` or missing IDs (never row `1` `OTHER`), `updateGcSubSport` & `updateSportTypeWithGcSubSport` trim/persist `gcSubSport`, preserve `osmRenderTheme`, and emit `sportTypesChanged` strictly on mutation, legacy 8-arg & 9-arg `osmRenderTheme` overloads preserve `gcSubSport`, `DatabaseSchemaRegistry` tracks `DB_VERSION = 6`, and `.attbackup` round-trip preserves `gcSubSport`.
  2. *`ExportSportMapper` & `GCFileWriter` Override Precedence, Blank Fallback & FIT Isolation (`TST-SET-144.2`, `ExportSportMapperTest`, `GCFileWriterTest`, `FitFileWriterTest`)*:
     • Verify explicit non-blank `configuredGcSubSport` overrides outdoor default/inferred SubSport across `Bike` (`"Road"`), `MTB` (`"Cross Country"`), `Gravel` (`"Cyclocross"`), `Run` (`"Trail"`), `Walk` (`"Nordic Walking"`), `Hike` (`"Mountaineering"`), `Swim` (`"Open Water"` even with pool length > 0), `VirtualRide` (`"Virtual Activity"`), custom sports, and `OTHER` (`""` Sport + `"Indoor Rowing"` SubSport).
     • Verify `indoorTrainerSession == true` takes precedence over static `configuredGcSubSport` on indoor-capable disciplines (`Bike`/`MTB`/`Gravel -> "Indoor Cycling"`, `Run -> "Treadmill"`, `Walk -> "Indoor Walking"`, `Swim -> "Lap Swimming"`), while `Hike`/`OTHER` preserve configured `gcSubSport`.
     • Verify null/blank `configuredGcSubSport` falls back identically to `ATT-10079` defaults (and omits `"SubSport"` when `null`), `GCFileWriter` parses authentic JSON `RIDE.TAGS`, and `FitFileWriterTest` confirms FIT export is unaffected.
  3. *Behavioral Compose UI & ViewModel Integration (`TST-SET-144.3`, `EditSportTypeDialogComposeTest`, `SportTypesTabsScreenComposeTest`, `SportTypeViewModelRefreshTest`)*:
     • Verify `EditSportTypeDialog` renders the editable `ExposedDropdownMenuBox` for `gcSubSport` inside *Advanced Options* for both locked base sports (`Bike`, `Run`, `Other`) and editable sports (`MTB`, `Gravel`, `Custom`), keeps the dropdown chevron visible alongside a compact conditional clear action within the `~240.dp` inner width, previews indoor automatic fallback via `isIndoorSportType` (e.g. `"Spinning"` -> `"Automatic: Indoor Cycling"`), allows selecting *"Automatic (Default)"*, selecting a sport-relevant preset, typing a custom SubSport, clearing via trailing icon, resetting on `onBaseTypeChanged`, and saving trimmed value through `SportTypeViewModel.saveSportType` without clobbering `osmRenderTheme`.
     • Verify `SportTypesTabsScreen` (`SportTypeCard`) displays `GC: <gc> / <subSport>` (and `GC: <subSport>` when `gcName` blank on `OTHER`) and suppresses GC when both are blank (`REQ-UI-475.1`).
     • Verify zero mid-word wrapping or clipping across `en`, `de`, `pl` at `360.dp` / `fontScale = 1.3f` (`StressLocaleComposeTestHelper`, `Rule 8.5`) plus live `emulator-5554` Light/Dark verification.
  4. *9-Language Localization & Architecture Contracts (`TST-SET-144.4`, `TranslationParityTest`, `TryWithResourcesCursorAuditTest`, `ArchitectureConformanceContractTest`, `UiReflectionOnlyTestAuditContractTest`)*:
     • Verify 9/9 `values*/strings_export.xml` parity with zero emojis and indexed positional specifiers, zero cursor leaks, `SportTypeDatabaseManager.java <= 1,500` LoC, zero unallowlisted UI-to-DB references, and zero reflection-only UI tests.
- **Verification Evidence**:
  - `TST-SET-144.1`: `SportTypeRealSqliteMigrationTest#testFreshV6OnCreate_seedsGcSubSportDefaultsAndSchemaParity`, `SportTypeRealSqliteMigrationTest#testUpgradeV1ToV4AndV1ToV6AndV5ToV6_migrationOrderingLocalizedBackfillWithoutClobberingAndDowngradeGuard`, `SportTypeRealSqliteMigrationTest#testManagerCrud_gcSubSportMissingIdReturnsEmptyAndPreservesOsmRenderTheme`, `SportTypeDatabaseUpgradeTest`, `SportTypeSwimTemplateTest`, `SportTypeDatabaseManagerStravaTest`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest#testFullBackupRestore_preservesConfiguredGcSubSport_tstSet144_1`.
  - `TST-SET-144.2`: `ExportSportMapperTest#configuredGcSubSport_overridesOutdoorAndRespectsIndoorSessionPrecedence_andBlankFallback`, `GCFileWriterTest#testGCFileWriter_configuredGcSubSportOverride_indoorPrecedence_andOtherSport`, `FitFileWriterTest`.
  - `TST-SET-144.3`: `EditSportTypeDialogComposeTest#editSportTypeDialog_lockedBaseBike_editsAndSavesTrimmedGcSubSportPreservingOsmTheme`, `EditSportTypeDialogComposeTest#editSportTypeDialog_indoorNamePreview_presetSelection_clearButton_andBaseTypeReset`, `EditSportTypeDialogComposeTest#goldenCheetahSubSportDropdown_stressLocales360dp_130pct_fitsNarrowAccordionWithoutOverflow`, `SportTypesTabsScreenComposeTest#testSportTypeCard_displaysGcSubSportAndPreservesEmptyOtherSuppression`, `SportTypeViewModelRefreshTest`, `SportTypeViewModelRetiredTest`, `EditSportTypeDialogContractTest`, `SportTypesTabsScreenContractTest`; plus live `emulator-5554` EN + DE verification (`CRASH_LOGCAT_COUNT=0`, 4 PNGs inspected via `read_file`).
  - `TST-SET-144.4`: `TranslationParityTest`, `TryWithResourcesCursorAuditTest`, `ArchitectureConformanceContractTest`, `UiReflectionOnlyTestAuditContractTest#testNoNewReflectionOnlyUiTests`, `:app:detekt` (`0` issues); evidence bundle `docs/engineering/test_evidence/tickets/ATT-10080/`.

---

### TST-SET-145: Polar GATT & ACC Concurrency, Alias-Aware ACC Mutex, Lease/Multiplexer Isolation & Paired-Only Target Verification Suite (`ATT-10113`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-SET-144`
- **Component**: `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `my_btle_device.md`, `PolarOfflineGattCoordinatorCoexistenceTest.kt`, `PolarOnlineStreamingBridgeTest.kt`, `PolarH10OfflineControllerTest.kt`, `PolarVeritySenseOfflineControllerTest.kt`
- **Jira**: `ATT-10113`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *`PolarOnlineStreamingBridge` Dynamic Sensor & RR State Concurrency (`TST-SET-145.1`, `PolarOnlineStreamingBridgeTest`)*:
     • Verify concurrent stress execution of `processHrData` (`dispatchRrSamples`), `processPpiData` (clean & artifact samples), `processAccData`, and `syncCadenceSensorRegistration(true/false)` racing `deviceDisconnected()` / `unregisterSensors()` / `shutDown()` across worker threads leaves `0` ghost dynamic OR `HRV_*` (`CADENCE`, `STRIDES`, `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `RR_INTERVAL`, `HRV_RMSSD`, `HRV_DFA_A1`, `HRV_ARTIFACT_RATE`, `HRV_SDNN`) sensors in `MySensorManager` and leaves `lastBeatTimestampMs`/`packetCounter` reset cleanly after teardown.
     • Verify reconnect (`deviceConnected()` -> `registerSensors()`) cleanly clears `sensorsDetached = false` so dynamic sensors re-register on subsequent `BSportType.RUN` / HR-RR / PPI packets while preserving pre-activated `mStridesSensor` across intra-workout reconnects (`REQ-FIL-038`) and direct unit-test calls prior to disconnect.
  2. *`PolarOfflineGattCoordinator` Alias-Aware ACC Mutex, Atomic Alias Merges & Multiplexer Exception Isolation (`TST-SET-145.2`, `PolarOfflineGattCoordinatorCoexistenceTest`)*:
     • Verify `tryAcquireAccChannel` / `getAccChannelOwner` / `releaseAccChannel` enforce mutual exclusion across `MAC <-> 8-hex Polar ID` aliases both when aliases are registered beforehand AND when aliases are registered after the first acquire (late alias discovery), reject blank IDs, and allow cross-alias release by the owning role while rejecting release by a non-owner.
     • Verify concurrent multi-threaded `registerDeviceAliases(A, B)` + `registerDeviceAliases(B, C)` + `registerDeviceAliases(C, D)` merges always yield 100% symmetric transitive alias sets (`matchesDeviceIdentifier(A, D) == true` and identical closures for all members).
     • Verify a throwing listener (`RuntimeException`) registered first in `callbackListeners` does NOT starve sibling sensor listeners or `connectWithinTimeout` / `awaitFeaturesReady` across `deviceConnected`, `deviceDisconnected`, `deviceConnecting`, `bleSdkFeatureReady`, `batteryLevelReceived`, `blePowerStateChanged`, `hrNotificationReceived`, `disInformationReceived`, and `htsNotificationReceived`.
  3. *Atomic `acquirePolarApi` Callback Wiring & `releasePolarApi` In-Lock State Cleanup (`TST-SET-145.3`, `PolarOfflineGattCoordinatorCoexistenceTest`)*:
     • Verify using a deterministic barrier inside `apiFactory` / `setApiCallback` that a second concurrent `acquirePolarApi()` caller NEVER receives `sharedApi` before `setApiCallback(multiplexerCallback)` completes, verify synchronous `blePowerStateChanged` during `setApiCallback` completes without deadlock, and verify a fatal JVM `Error` thrown by `bleLoggerDisabler` or `setApiCallback` propagates leaving `sharedApi == null` and `activeLeaseCount == 0`.
     • Verify using a deterministic barrier inside `api1.shutDown()` that `releasePolarApi(api1)` (`1 -> 0`) clears `connectedDeviceIds`, `connectingDeviceIds`, and `batteryCache` strictly BEFORE releasing `apiLock`, so a racing `acquirePolarApi()` creating `api2` and populating `connectedDeviceIds`/`batteryCache` NEVER has its live state wiped by `api1`'s teardown.
  4. *Paired-Only `findEnabledPolarDevice()` Gate, Test-Stub Sync & Architecture Contracts (`TST-SET-145.4`, `PolarOfflineGattCoordinatorCoexistenceTest`, `PolarH10OfflineControllerTest`, `PolarVeritySenseOfflineControllerTest`, Contracts)*:
     • Verify `findEnabledPolarDevice()` returns `null` for an unpaired Polar H10 or Verity Sense row (`isPaired == false`, `isPolarH10OfflineRecordingEnabled == true`) and resolves only paired rows when both paired and unpaired rows coexist, while preserving `DeviceManager == null` fallback and existing offline controller tests (updating relaxed `isPaired` stubs).
     • Verify `PolarOfflineGattCoordinator.kt <= 1,490` LoC, `PolarOnlineStreamingBridge.kt <= 1,496` LoC, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest` (`my_btle_device.md`), `:app:detekt`, and `verify_requirement_governance.py` pass 100% (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10113`): `289/289 PASS` (`0` fail/err/skip) across 24 targeted Polar & Contract JVM suites + `:app:detekt` `0` issues + `:app:assembleDebug` PASS (`0` compiler warnings on modified production files); verbatim methods: `PolarOnlineStreamingBridgeTest#testConcurrentDynamicSensorAndHrvRegistrationVsDisconnectAndShutdown_zeroGhostSensors_TST_SET_145_1` (`81/81`), `PolarOfflineGattCoordinatorCoexistenceTest#testAccChannelMutex_enforcesAliasClosureForPreAndLateAliasesAndBlankRejection_TST_SET_145_2`, `PolarOfflineGattCoordinatorCoexistenceTest#testRegisterDeviceAliases_concurrentTransitiveMergesProduceSymmetricClosure_TST_SET_145_2`, `PolarOfflineGattCoordinatorCoexistenceTest#testMultiplexerCallback_isolatesThrowingListenerAcrossAllOverridesAndConnectAwait_TST_SET_145_2`, `PolarOfflineGattCoordinatorCoexistenceTest#testAcquireAndReleasePolarApi_atomicCallbackInstallErrorRethrowAndInLockCleanup_TST_SET_145_3`, `PolarOfflineGattCoordinatorCoexistenceTest#testFindEnabledPolarDevice_excludesUnpairedRowsAndResolvesPairedRows_TST_SET_145_4` (`20/20`), `PolarH10OfflineControllerTest` (`31/31`), `PolarVeritySenseOfflineControllerTest` (`33/33`), `ArchitectureConformanceContractTest` (`14/14`), `InterfaceSignatureDriftContractTest` (`3/3`), `DetailedDesignParityContractTest` (`3/3`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-10113/`.

---

### TST-SET-146: Polar Verity Sense Stationary Arm-Motion Spike Suppression, Periodicity Gate & Real-Run Replay Verification Suite (`ATT-10295`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-SET-145`
- **Component**: `PolarLiveRunningCadenceEstimator.kt`, `PolarLiveRunningCadenceEstimatorTest.kt`, `PolarOnlineStreamingBridgeTest.kt`, `PolarDualImuBoundedHeapStressTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`
- **Jira**: `ATT-10295`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *GYRO-Absent-Only `H10` Fallback, Mid-Run `GYRO`-Dropout Fallback, Stationary ACC Tap Stride Guard & Quiet-Noise Rejection (`TST-SET-146.1`, `PolarLiveRunningCadenceEstimatorTest`)*:
     • Verify when `Mode.VERITY_SENSE_ARM` receives active `52 Hz` `GYRO` + `ACC` with non-periodic/quiet motion (including `< 30 mG` scalar ringing noise and repeated `>= 100 mG` stationary phone taps under active quiet `GYRO`), `estimateH10CadenceFromAcf()` and `detectH10StepPeak()` are NOT invoked, emitted cadence stays `0.0`, and `getTotalStrides()` stays `0` (also verifying `h10StepCount` resets cleanly on `triggerStandstillZero()`).
     • Verify when `GYRO` is genuinely absent (`ACC`-only Verity stream at `170 steps/min`), `estimateH10CadenceFromAcf()` fallback activates after `VERITY_STREAM_LEAD_GRACE_MS` and converges to `85.0 ± 1.5 strides/min`, and when `GYRO` drops out mid-run (`> 1.5 s` silence after locking `90 spm`), stale `gyroVecRing` is ignored and live `ACC` tracks a speed shift (`90 -> 70 spm`) and subsequent standstill (`0.0`) cleanly; verify quiet `< 30 mG` ringing noise on `Mode.H10_CHEST` is rejected cleanly.
  2. *Multi-Cycle `R(2T)` Periodicity, Cold-Start Confirmation & Full Speed-Range Preservation (`TST-SET-146.2`, `PolarLiveRunningCadenceEstimatorTest`)*:
     • Verify stationary transient arm gestures (`1.0–2.5` cycles at `60 spm` [`1.0–2.5 s`] and `1.0–3.0` cycles at `96 spm` [`0.62–1.88 s`] across `40–120 deg/s`) from standstill emit `0.0` cadence and `0` phantom strides (`getTotalStrides() == 0`).
     • Verify steady running/walking across slow walk (`50 spm`), low-amplitude slow jog (`65 spm`, `70 spm`), normal run (`90 spm`), and fast sprint (`105 spm`) under rotated 3D armband axes converges within `±1.5 strides/min`, preserves `12..16` strictly monotonic `+1` strides over `10 s` at `90 spm` via pending-stride flush, and keeps all existing `TST-SET-116` tests passing.
  3. *Bounded Hold (`MAX_ACF_HOLD_MISSES = 2`), Watch-Glance Bridging & Restart Latency (`TST-SET-146.3`, `PolarLiveRunningCadenceEstimatorTest`)*:
     • Verify post-run continuous non-periodic arm fidgeting (which keeps `lastMotionTsMs` fresh) drops cadence cleanly to `0.0` on the 3rd consecutive non-periodic ACF miss (`<= 3` miss ticks after buffer clears) rather than holding indefinitely, and discards unconfirmed `pendingVerityStrides`.
     • Verify a brief `1.4 s` mid-run watch glance bridges cleanly without dropping to `0.0`, and restarting active `80–85 spm` running after a stationary stop re-locks accurately within `<= 4.5 s`.
  4. *Archived `2026-12-07_173436` Full-Session Raw Replay & Architecture Contracts (`TST-SET-146.4`, `PolarLiveRunningCadenceEstimatorTest`, Regression & Contracts)*:
     • Conditional on `/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-12-07_173436.polar_raw.csv.gz` existing locally (`Assume.assumeTrue`), replay `INW4J` `24825632` (`Mode.VERITY_SENSE_ARM`) and Polar H10 `250FA637` (`Mode.H10_CHEST`) end-to-end via `PolarRawTelemetryReader` and assert: `0` non-zero Verity emissions in `t = 2214..2260 s` (`0` spikes `> 90 spm`), `0` Verity stride increments in `t = 2214..2260 s`, Verity session max `<= 88.0 strides/min`, and active-running agreement vs Polar H10 `MAE <= 0.50 strides/min` across `n > 3,400 s`.
     • Verify `PolarOnlineStreamingBridgeTest`, `PolarDualImuBoundedHeapStressTest`, `OfflineTelemetryReplayHarnessTest`, `ArchitectureConformanceContractTest` (`PolarLiveRunningCadenceEstimator.kt <= 575 / 1,500` LoC; `PolarOnlineStreamingBridge.kt` & `ImuCadenceDsp.kt` untouched), `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `:app:detekt`, and `verify_requirement_governance.py` pass `100%` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10295` @ `e26618da`): `111/111 PASS` (`0` fail/err/skip) across 6 targeted JVM & Contract suites + `:app:detekt` `0` issues (`0` compiler warnings on modified files); verbatim methods: `PolarLiveRunningCadenceEstimatorTest#testVeritySense_activeGyroSuppressesFallbackAndAccTapLeaksAndMidRunDropoutFallsBack_TST_SET_146_1`, `PolarLiveRunningCadenceEstimatorTest#testVeritySense_stationaryArmGesturesRejectedAndFullSpeedRangePreserved_TST_SET_146_2`, `PolarLiveRunningCadenceEstimatorTest#testCadenceBoundedHold_dropsOnPostRunFidgetingBridgesWatchGlanceAndRecoversOnRestart_TST_SET_146_3`, `PolarLiveRunningCadenceEstimatorTest#testVeritySense_archived20261207ForestRun_rejectsPhoneHandlingSpikesAndPreservesH10Mae_TST_SET_146_4` (`9/9`, incl. all 5 `TST-SET-116` tests + archived `2026-12-07_173436.polar_raw.csv.gz` full replay: `0` stop spikes & `0` stop strides in `2214..2260 s`, `V_max = 85.4 <= 88.0`, `MAE = 0.266 <= 0.50` across `n = 3,533 > 3,400 s`), `PolarOnlineStreamingBridgeTest` (`81/81`), `PolarDualImuBoundedHeapStressTest` (`1/1`), `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`); evidence bundle `docs/engineering/test_evidence/tickets/ATT-10295/`.

---

### TST-SET-147: banalservice/ Threading, SQLite Hygiene & §2.5 Repository Encapsulation Verification (`ATT-10115`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirements**: `REQ-SET-147`
- **Priority**: High
- **Test Type**: Unit, Integration
- **Test Procedure**:
  1. *Off-Main-Thread SQLite, Cleanup & Atomic StateFlow (`TST-SET-147.1`, `BanalServiceOffMainDbTest`, `DeviceDataRepositoryDeletionAndAtomicityTest`, `SportTypeViewModelEncapsulationTest`, `CyclingPowerMetricsDeviceLiveHrDriftTest`)*:
     • Verify `BANALService.onCreate()`, `BANALServiceComm.setUserSelectedSportTypeId()` (including out-of-order generation discard & post-`onDestroy` bailout), `DeviceManager` constructor (`startSearchForPairedDevices`), `checkOrInitializeLocationDevices()`, `mPairingChangedReceiver`/`mPolarLiveImuChangedReceiver`, `onLiveImuTeardownComplete()`, `requeueStrandedNewlyFoundDevices()`, and `CyclingPowerMetricsDevice` constructor execute zero SQLite queries on the calling thread and dispatch DB reads onto the injected background executor; verify late async baseline completions in `CyclingPowerMetricsDevice` are discarded after `resetSession()`, `attemptInRideCalibration()`, `setCurrentBaseline()`, or `shutDown()`; verify `SportTypesRepository.isIndoorSportType(id)` performs exactly `1` DB query.
     • Verify `DeviceDataRepository.deleteDevice(id)` runs all DB operations on `ioDispatcher`, removes `EquipmentDbHelper` links + emits `EquipmentRepository.equipmentLinksChanged(null)` and deletes `bikePowerSensorFlagsTable` rows, and concurrent `deviceBatteryUpdates` + `refreshDeviceFromDb` preserve both updates via `_allDevices.update`.
     • Verify `SportTypeViewModel.availableEquipment()` & `getDetailedStats()` execute on `ioDispatcher` and `deleteSportType(systemId)` does not wipe equipment links when `canDelete(systemId) == false`.
  2. *Dedicated `HandlerThread` IMU Listener Dispatch & Teardown (`TST-SET-147.2`, `ImuHandlerThreadDispatchTest`, `AttFusedDeviceHardwareHelperTest`, `SmartBrakeLightDetectorTest`)*:
     • Verify `AttFusedHardwareBinder` (IMU + pressure, preserving default `handler = null` for legacy callers), `SmartBrakeLightDetector.startListening()`, and `SpeedAndLocationDevice.registerAccelerometer()` invoke 4-arg `registerListener(listener, sensor, delay, handler)` with a non-Main `HandlerThread` `Handler`, unregister listeners BEFORE `quitSafely()`, skip starting a `HandlerThread` when `SmartBrakeLightDetector` sees both sensors null, and roll back + `quitSafely()` on partial registration failure without leaking threads or joining under lock.
  3. *Lock-Free Raw Telemetry Stop, Same-File Barrier, Atomic Rename & `CancellationException` (`TST-SET-147.3`, `RawTelemetryRecorderConcurrencyTest`, `SmartphoneRawTelemetryRecorderTest`, `PolarRawTelemetryRecorderTest`)*:
     • Verify a concurrent caller entering `startActiveSession()`/`stopActiveSession()` for a different `fileBaseName` on `SmartphoneRawTelemetryRecorder` and `PolarRawTelemetryRecorder` is NOT blocked on `sessionLock`/companion monitor while a slow prior `writeJob` drains inside `runBlocking`, whereas a same-`fileBaseName` start waits outside lock until drain finishes without clobbering `.tmp`/`.gz`, and `PolarRawTelemetryRecorder.recordOfflineExercise()` preserves an in-flight draining live sidecar (`ATT-10008`).
     • Verify `SmartphoneRawTelemetryRecorder.drainLoop()` rethrows `CancellationException` while still flushing/closing streams, and failed replacement in both recorders preserves an existing `targetFile` instead of deleting it before rename.
  4. *`Cursor` Leak Guards, Real-SQLite `v3 -> v18` Migration Parity & `SportType` Guards (`TST-SET-147.4`, `DevicesDatabaseManagerMigrationV3Test`, `DevicesDatabaseManagerTest`, `SportTypeDatabasePlaceholderAndNullTest`)*:
     • Verify `DevicesDatabaseManager.getAllDevicesForCache()` closes `Cursor` when an exception is thrown mid-iteration and `isPaired()` handles `null` `Cursor` and exception paths without leaking or throwing NPE.
     • Robolectric real-SQLite `DevicesDbHelper` test: create a real v3 `Devices` table populated with ANT+ sensors (including an unknown device-type byte and a NUL-byte name), execute `onUpgrade(db, 3, 18)`, and assert: zero `SQLiteException`, valid ANT+ rows migrated and sanitized, unknown byte skipped safely, `Devices` (`DEVICES_V3`) dropped, exactly 3 smartphone location rows (no duplicates), and 100% table/column parity against fresh `onCreate(db)` (`Rule 64`).
     • Verify `SportTypeDatabaseManager.getSportTypes()` excludes `IS_PLACEHOLDER = 1` rows while including `NULL` and `0` (`COALESCE(is_placeholder, 0) = 0`), and `TTSportType.toString()` returns non-null fallback when `TrainingApplication.getAppContext() == null`.
  5. *§2.5 Encapsulation, Batch N+1 Elimination & Layer-Inversion Contracts (`TST-SET-147.5`, `RawDeviceDataProviderBatchTest`, `ArchitectureConformanceContractTest`, `TryWithResourcesCursorAuditTest`, `DetailedDesignParityContractTest`, `PolarH10OfflineControllerTest`, `PolarVeritySenseOfflineControllerTest`)*:
     • Verify `RawDeviceDataProvider` batch snapshot executes `O(1)` queries per table across `N = 12` devices (vs `>= 40` N+1 queries) while yielding identical `DeviceRawData` (including wheel positions & conflicts).
     • Verify inside `ArchitectureConformanceContractTest` (zero new source-reading guard files per `SourceTextReadingAuditContractTest` `23/23` cap): `SportTypeViewModel.kt`, `EditSportTypeDialog.kt`, and `EquipmentSensorOrdering.kt` have zero `*DatabaseManager`/`*DbHelper`/`Cursor` references (`BASELINE_ALLOWED_UI_DB_CALLERS` ratcheted `20 -> 17`), `DeviceDataRepository.kt` has zero `.database.update`/`.query`, `DevicesDatabaseManager.java`, `PolarOfflineGattCoordinator.kt`, `DeviceManager.java`, and `BANALService.java` have zero `ui.*` imports/references, all LoC budgets hold (`TrainingApplication.java <= 2,050`), `TryWithResourcesCursorAuditTest` passes, and `DetailedDesignParityContractTest` passes (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10115`, Stage 5 Tier 1 `233/233` PASS across 30 suites; `N/A - 0 string changes`): `BanalServiceOffMainDbTest#testBanalService_setUserSelectedSportTypeId_offloadsDbAndDiscardsStaleGeneration`, `BanalServiceOffMainDbTest#testBanalService_updateIndoorMode_bailsOutAfterDestroy`, `BanalServiceOffMainDbTest#testDeviceManager_offloadsStartupAndSearchDbQueriesAndBailsAfterShutdown`, `BanalServiceOffMainDbTest#testSportTypesRepository_isIndoorSportType_usesSingleQueryWithoutFullScan`, `BanalServiceOffMainDbTest#testCyclingPowerMetricsDevice_asyncBaselineHydration_andGenerationDiscard`, `DeviceDataRepositoryDeletionAndAtomicityTest#testDeleteDevice_runsOffMainRemovesEquipmentLinksAndNotifiesEquipmentRepository`, `DeviceDataRepositoryDeletionAndAtomicityTest#testConcurrentBatteryUpdateAndDeviceRefresh_preserveBothMutationsAtomically`, `SportTypeViewModelEncapsulationTest#testDeleteSportType_preservesEquipmentLinksWhenCanDeleteIsFalse`, `SportTypeViewModelEncapsulationTest#testAvailableEquipmentAndDetailedStats_dispatchOnIoDispatcher`, `ImuHandlerThreadDispatchTest#testAttFusedHardwareBinder_registersImuOnDedicatedHandlerThreadAndCleansUp`, `ImuHandlerThreadDispatchTest#testSmartBrakeLightDetector_dispatchesOnHandlerThread_skipsNullSensors_andRollsBackOnFailure`, `ImuHandlerThreadDispatchTest#testSpeedAndLocationDevice_registersAccelerometerOnDedicatedHandlerThread`, `RawTelemetryRecorderConcurrencyTest#testRawSidecarAtomicFileMover_replacesTargetAndPreservesExistingOnFailure`, `RawTelemetryRecorderConcurrencyTest#testSmartphoneRawTelemetryRecorder_sameFileAndCrossFileTransitionsProduceValidGzip`, `RawTelemetryRecorderConcurrencyTest#testPolarRawTelemetryRecorder_activeAndDrainingLiveSessionPreservedAgainstOfflineOverwrite`, `RawTelemetryRecorderConcurrencyTest#testPolarRawTelemetryRecorder_stopFinalizesValidGzipAtomically`, `DevicesDatabaseManagerMigrationV3Test#testOnUpgradeV3ToV18_migratesValidRowsSanitizesNulSkipsUnknownAndMatchesFreshOnCreateParity`, `DevicesDatabaseManagerMigrationV3Test#testCursorHygiene_getAllDevicesForCacheAndIsPaired_closeCursorOnExceptionAndHandleNull`, `DevicesDatabaseManagerMigrationV3Test#testDeleteDevice_deletesBikePowerFlagsAndDeviceRowAtomically`, `SportTypeDatabasePlaceholderAndNullTest#testGetSportTypes_excludesPlaceholdersWhileKeepingZeroAndNull`, `SportTypeDatabasePlaceholderAndNullTest#testTtSportTypeToString_onCreateSucceedsWithNonNullNamesWhenAppContextIsNull`, `RawDeviceDataProviderBatchTest#testCreateBatchSnapshot_executesO1QueriesFor12DevicesAndMatchesSingleRowParity`, `ArchitectureConformanceContractTest#testBanalServiceLayerDecoupling_noUpwardUiImportsOrRawRepositoryDbUpdates`, `ArchitectureConformanceContractTest#testBaseline_containsExpectedCount`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`. Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10115/`.

---

### TST-SET-149: Polar H10 200 Hz 3D Sternum Live `GROUND_CONTACT_BALANCE` & Capability Gating Verification Suite (`ATT-10359`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-SET-149` (`REQ-SET-149.1`–`.4`)
- **Component**: `PolarH10GroundContactBalanceTracker.kt`, `PolarH10RunningDynamicsEstimator.kt`, `PolarOnlineStreamingBridge.kt`, `HrmSensorCapabilityHelper.kt`, `DeviceType.java`
- **Jira**: `ATT-10359`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Synthetic 3D Asymmetric L/R Accuracy & SO(3) Orientation Invariance (`TST-SET-149.1`, `PolarH10RunningDynamicsEstimatorTest`)*:
     • Feed deterministic 200 Hz 3D sternum waveforms (`50/50`, `52/48`, `48/52` L/R GCT splits at `170 spm`) in upright, `35°+25°` tilted/twisted, and `180°` upside-down orientations; assert `latestGroundContactBalancePct` converges within `±0.5%` of ground truth (`50.0%`, `52.0%`, `48.0%`) with `<= 0.1%` tilt/inversion delta and zero regression to `VO`/`GCT` or `ATT-10361` sub-sample `IC`/`TO` precision.
  2. *SNR/Orientation Hysteresis, Walking `< 130 spm`, Standstill/Gap Suppression & Archived `2026-12-07_173436` Forest-Run Replay (`TST-SET-149.2`, `PolarH10RunningDynamicsEstimatorTest`)*:
     • Verify 1D vertical-only waveforms, low lateral SNR (`< 0.25 m/s²`), ambiguous sagittal orientation, `< 130.0 spm` walking, `>= 2.5 s` standstill, `> 500 ms` gaps, and `reset()` suppress `GROUND_CONTACT_BALANCE` cleanly to `null` (emitting `null` at most once per active-to-suppressed transition, zero redundant `null` spam) and recover cleanly without stale walking contamination.
     • Conditional on `/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-12-07_173436.polar_raw.csv.gz` existing locally (`Assume.assumeTrue`), replay Polar H10 `250FA637` (`738,180` samples) via `PolarRawTelemetryReader` and assert: active running emits `> 8,000` balance samples with `mean` in `48.0..52.0% L` and `stdev <= 2.0%`, `0` emissions during `2218..2260 s` stop, and `180°` upside-down replay matches upright mean within `<= 0.05%`.
  3. *Dynamic `PolarOnlineStreamingBridge` Registration, Teardown & Bounded Heap (`TST-SET-149.3`, `PolarOnlineStreamingBridgeTest`, `PolarDualImuBoundedHeapStressTest`)*:
     • Verify Polar H10 in `BSportType.RUN` dynamically registers `SensorType.GROUND_CONTACT_BALANCE`, publishes valid `(0.0, 100.0]` values from 200 Hz 3D ACC frames, and unregisters/resets cleanly on sport switch (`RUN -> BIKE`), `unregisterSensors()`, and `shutDown()`; verify Verity Sense (`isVeritySense == true`) and non-running sports never register `GROUND_CONTACT_BALANCE`, and `PolarDualImuBoundedHeapStressTest` stays bounded.
  4. *H10-Only Capability Gating, `DeviceType` Mapping & Governance Contracts (`TST-SET-149.4`, `HrmSensorCapabilityHelperTest`, `DeviceTypeSensorMappingTest`, `RunningDynamicsFormattersAndMathTest`, `SensorSourceDialogPriorityTest`, Contracts)*:
     • Verify `HrmSensorCapabilityHelper.requiresPolarLiveImu(GROUND_CONTACT_BALANCE) == true` and `isSensorSupported()` admits ONLY opted-in Android 13+ BLE Polar H10 (excluding Verity Sense, ANT+, non-Polar/H9, API `< 33`, and `polarLiveImuEnabled == false`).
     • Verify `DeviceType.getDeviceTypeList(GROUND_CONTACT_BALANCE)` includes `DeviceType.HRM` while `STEP_LENGTH`/`VERTICAL_RATIO` exclude `DeviceType.HRM`, `SensorSourceDialog` lists only opted-in paired H10 for `GROUND_CONTACT_BALANCE`, and `ArchitectureConformanceContractTest` (`PolarOnlineStreamingBridge.kt <= 1,496 / 1,500` LoC), `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `:app:detekt`, and `verify_requirement_governance.py` pass `100%` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10359`, `141/141 PASS` across 10 targeted Tier-1 & governance suites incl. Stage 6 Bounce 1/5 heal, `0` new Kotlin warnings, `N/A - 0 string changes`): `PolarH10RunningDynamicsEstimatorTest` (`13/13`, incl. `testGroundContactBalance_asymmetric3DWaveformsAndSo3OrientationInvariance_TST_SET_149_1`, `testGroundContactBalance_snrAndAllFiveSuppressionPathsEmitSingleNullAndRecover_TST_SET_149_2`, `testGroundContactBalance_sagittalAmplitudeDipUnlocksOnceAndDoesNotPairStalePreUnlockStep_TST_SET_149_2`, `testGroundContactBalance_archived20261207ForestRun_stableAndInversionInvariant_TST_SET_149_2`, and `ATT-10361` `subSampleCrossingInterpolation_eliminates5MsQuantizationWhilePreservingCalibratedGct_tstFil079_1`), `PolarOnlineStreamingBridgeTest` (`83/83`, incl. `testH10Running200HzActivation_publishesGroundContactBalance_andCleansUpOnSwitchAndShutdown_TST_SET_149_3`, `testOnAccumulatorsReset_whileConnectedOnRun_clearsDynamicsAndPreventsWorkoutCarryover_TST_SET_149_3`), `PolarDualImuBoundedHeapStressTest` (`1/1`), `HrmSensorCapabilityHelperTest` (`5/5`, incl. `testPolarLiveImuOptInAndAndroid13PlusGating_TST_CON_064_1`), `DeviceTypeSensorMappingTest` (`5/5`, incl. `testGroundContactBalanceMapping_includesHrmAndAttFused_TST_SET_149_4`), `RunningDynamicsFormattersAndMathTest` (`5/5`), `SensorSourceDialogPriorityTest` (`8/8`), `ArchitectureConformanceContractTest` (`15/15`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`); evidence bundle at `docs/engineering/test_evidence/tickets/ATT-10359/`.

---

### TST-SET-148: Polar H10 Offline RR Backfill PMD Quiescence, Decoupled Fetch Budget & PFTP Error 303 Recovery Verification (`ATT-10383`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirements**: `REQ-SET-148`
- **Priority**: High
- **Test Type**: Unit, Integration
- **Test Procedure**:
  1. *PMD Quiescence During Offline Yield & Demand-Gated Resume (`TST-SET-148.1`, `PolarOnlineStreamingBridgeTest`, `PolarPmdStreamCoordinatorTest`)*:
     • Verify `PolarOnlineStreamingBridge.pauseForOfflineSync()` cancels active H10 200 Hz `ACC` (and Verity Sense `ACC`/`GYRO`/`PPI`) collector jobs, releases `ACC_OWNER_ONLINE`, invokes `api.stopStreaming(sessionId, ...)` strictly for `activeSlotsStopped` (proving `0` duplicate `stopStreaming()` deadlock when cancelling an in-flight renegotiation), suppresses `PolarPmdStreamWarning`, skips workout-mode `forceStopFirmwarePpi` during active yield, keeps live 1 Hz `HR` (`0x2A37`) and sibling Polar sensors unaffected, and defers both late `FEATURE_POLAR_ONLINE_STREAMING` arrivals and in-flight slots aborting mid-`resolveAccSetting()` (lost-resume race).
     • Verify `resumeAfterOfflineSync()` restores paused PMD slots and re-acquires `ACC_OWNER_ONLINE` when connected + `isStreamingDemanded() == true`, retains deferred resume flags when connected + `isStreamingDemanded() == false` (resuming on rising demand directly in `onLiveConsumerDemandChanged(true)` and prior to `isBridgeInactiveForLifecycle()` in `onTrackingModeChangedForLifecycle()`), migrates `onAccRenegotiationAborted()`, aligns `TST-SET-124.2` (`PolarOnlineStreamingBridgeTest.kt:3394`) to active demand, and clears cleanly on disconnect/`shutDown()`.
  2. *Decoupled Long-Workout Fetch Budget & Post-Yield Processing (`TST-SET-148.2`, `PolarH10OfflineControllerTest`)*:
     • Verify `PolarH10OfflineController.FETCH_EXERCISE_TIMEOUT_MS >= 120_000L` and `PFTP_CLEANUP_TIMEOUT_MS >= 25_000L` (`30_000L`) are decoupled from `stopConnectionTimeoutMs` (`5_000L`), `pendingConnectionTimeoutMs` (`30_000L`), and `featureTimeoutMs` (`20_000L`) while honoring lowered `@VisibleForTesting backfillTimeoutMs` overrides.
     • Verify during both `stopAndBackfillWorkoutResult()` and `syncPendingWorkoutResult()` (including the empty-`hrSamples` path across Phases `2 -> 3a -> 3b` and Phase 3a `pmdStopSettleDelayMs` on shared sessions) that SQLite patching (`WorkoutSamples.db`, `WorkoutRr.db`), `PostWorkoutPhysiologyRecomputer`, `HrvPostWorkoutRecomputer`, `WorkoutRepository.refreshWorkout()`, and `ExportManager` execute strictly while `PolarOfflineGattCoordinator.isOfflineGattYieldActive(...) == false` and outside the BLE timeout wrapper (even when post-fetch SQLite/recompute delay exceeds `fetchExerciseTimeoutMs`).
  3. *Bounded PFTP `Error: 303` / Stalled-Link Recovery & Transactional Flash Cleanup (`TST-SET-148.3`, `PolarH10OfflineControllerTest`, `PolarRetrySyncCoordinatorTest`)*:
     • Verify `PolarSyncFailureClassifier.isRecoverablePftpSequenceError()` identifies `BlePsFtpUtils.PftpResponseError(303)` and wrapped cause chains.
     • Verify `Error: 303` in `requestRecordingStatus()`, `listExercises()`, or `fetchExercise()` (and stalled `fetchExercise()` timeout in `syncPendingWorkoutResult()`) triggers at most `1` bounded clean disconnect-reconnect recovery cycle (`forceDisconnectDevice(..., clearRegistrations = false)` on managed APIs / `disconnectFromDevice` on unmanaged mocks) and succeeds on attempt 2 without premature `removeExercise()`.
     • Verify persistent `Error: 303` exhausts recovery cleanly (`PROTOCOL_ERROR`, `0` `removeExercise()` calls), SQLite commit failure prevents `removeExercise()`, and successful SQLite commit invokes `clearPolarSyncPending` before post-commit `removeExercise()` (reusing already-connected managed session without re-awaiting `bleSdkFeatureReady`).
  4. *Wrapped `TimeoutCancellationException`, Armed-Token Safety, Zero-Gap Fast Path & Contract Parity (`TST-SET-148.4`, `PolarH10OfflineControllerTest`, Contracts)*:
     • Verify plain `Exception(TimeoutCancellationException)` during `fetchExercise()` classifies as `PolarSyncFailureReason.TRANSFER_TIMEOUT`, persists `polarSyncPending = 1`, leaves flash intact, preserves subsequent workout's armed token (`REQ-TRK-091.1`), propagates genuine parent `CancellationException`, and keeps the zero-gap fast path (`needsBackfill == false`) unchanged.
     • Verify `ArchitectureConformanceContractTest` (`PolarOnlineStreamingBridge.kt <= 1,490`, `PolarVeritySenseOfflineController.kt` & `PolarOfflineGattCoordinator.kt` untouched, all `<= 1,500` LoC), `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `SystemDataExchangeRequirementsContractTest`, `:app:detekt`, and `verify_requirement_governance.py` pass `100%` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10383`, incl. Stage 6 Bounce 1/5 heal, `:app:detekt` `0` issues, `0` compiler warnings on modified production files, `N/A - 0 string changes`): `PolarPmdStreamCoordinatorTest#testPausePmdSlotsForYield_distinguishesActiveVsRenegotiatingAndLaunchYieldAwareClosesLostResumeRace_TST_SET_148_1`, `PolarPmdStreamCoordinatorTest#testCollectPmdWithAlreadyInStateRecovery_yieldExitCallsStopStreamingOnceWithoutRetryOrWarning_TST_SET_148_1`, `PolarOnlineStreamingBridgeTest#testOfflineGattYield_pausesLivePmdAccGyroPpiWithoutWarningAndResumesOnDemandOrRisingDemand_TST_SET_148_1`, `PolarOnlineStreamingBridgeTest#testH10StaleAbortedRenegotiationAndConcurrentYieldResume_respectsReplacementAndLinearizesPreAcquire_TST_SET_124_2`, `PolarH10OfflineControllerTest#testDecoupledFetchTimeoutAndPostYieldProcessing_runsSqliteRecomputeAndExportOutsideYield_TST_SET_148_2`, `PolarH10OfflineControllerTest#testColdNonBridgeAftermathPhase3a_honorsPendingConnectionTimeoutOver5sStopCap_TST_SET_148_2`, `PolarH10OfflineControllerTest#testBoundedPftpError303AndStalledLinkRecovery_reconnectsOnceAndCommitsBeforeRemoveExercise_TST_SET_148_3`, `PolarRetrySyncCoordinatorTest#testPolarSyncFailureClassifier_isRecoverablePftpSequenceErrorDetectsDirectAndWrapped303_TST_SET_148_3`, `PolarH10OfflineControllerTest#testWrappedTimeoutCancellationException_classifiesTransferTimeoutPreservesArmedTokenAndZeroGapFastPath_TST_SET_148_4`, `PolarH10OfflineControllerTest#testCleanupCommittedExercises_wrappedParentCancellationInRemoveExercisePropagates_TST_SET_148_4`, `ArchitectureConformanceContractTest` (`15/15`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `SystemArchitectureDesignContractTest` (`10/10`), `SystemDataExchangeRequirementsContractTest` (`5/5`). Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10383/`.

---

### TST-SET-150: Hydration-Gated Sensor Quota Reconciliation, Off-Main Monetization I/O, Cancellation Hygiene & Pending Billing Plan Verification (`ATT-10212`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirements**: `REQ-SET-150`
- **Priority**: Critical
- **Test Type**: Unit, Integration
- **Test Procedure**:
  1. *Hydration-Gated Cold-Start Quota Reconciliation (`TST-SET-150.1`, `SensorQuotaReconciliationManagerTest`, `ProFeatureManagerTest`, `DeviceListViewModelQuotaTest`, `ControlTrackingViewModelQuotaTest`)*:
     • Verify `ProFeatureManager` starts with single atomic `hydratedEffectiveTier == null`, joins `initialPioneerCheckJob` and ORs `isPioneer || checkedPioneer` (`_pioneerCheckState`) so first-boot V5.0.0 Pioneers resolve `SupporterTier.PIONEER` atomically without two-flow races, and emits non-null `hydratedEffectiveTier` only after both DataStore and non-cancelled Pioneer check complete.
     • Verify cold-start `SensorQuotaReconciliationManager.checkDowngradeReconciliation()` reads `hydratedEffectiveTier.value` atomically (`null` -> schedules async check & returns `false`; `.isPro` -> clears event & returns `false`), `checkDowngradeReconciliationSuspended()` / `triggerDowngradeReconciliationCheck()` awaits `awaitHydratedIsProActive()` on `ioDispatcher` (zero false prompts for Pro/Pioneer; prompts confirmed Free), and in-app Pro activation clears any open `KeepExternalSensorBottomSheet`.
  2. *Off-Main Reconciliation Execution, `reconciliationMutex`, Safe Context & Pro-Safe Confirm/Dismiss Guard (`TST-SET-150.2`, `SensorQuotaReconciliationManagerTest`)*:
     • Verify constructing `SensorQuotaReconciliationManager` with a non-`Application` `Context` succeeds without `ClassCastException`.
     • Verify `reconciliationMutex` serializes concurrent check/confirm/dismiss calls (reading `_keepExternalSensorDialogEvent` inside the lock on dismiss), `confirmKeepExternalSensor()` and `dismissKeepExternalSensor()` dispatch `reconcilePairedDevices(...)` on injected `ioDispatcher`, recover cleanly from repository exceptions (still clearing `_keepExternalSensorDialogEvent`), propagate `CancellationException`, and skip `reconcilePairedDevices(...)` symmetrically on both confirm and dismiss whenever `awaitHydratedIsProActive()` returns `true`.
  3. *`ProFeatureManager` & `GarageLeagueDetector` Off-Main SQLite, Cancellation & Hydration Hygiene (`TST-SET-150.3`, `ProFeatureManagerTest`, `GarageLeagueDetectorTest`, `ExceptionHandlingHygieneTest`)*:
     • Verify `ProFeatureManager.checkAndPersistPioneerEligibility()` executes SQLite queries on injected `ioDispatcher` (never `Dispatchers.Default`), rethrows `CancellationException` leaving `_pioneerCheckState == null` (`hydratedEffectiveTier == null`), and logs/survives non-cancellation DB exceptions.
     • Verify `GarageLeagueDetector.evaluateQualifiedLeague()`, `evaluateNudge()`, and `markNudgeShown()` propagate `CancellationException` and `AssertionError`/`Error` (never swallowed), `evaluateNudge()` awaits `proFeatureManager.awaitHydratedEffectiveTier()` (suppressing false Gold/Diamond nudges before hydration), and `markNudgeShown()` executes `finishedWorkoutCount` on `ioDispatcher`.
  4. *`SupporterBillingClient` Coroutine Exception Safety, Cancellation Hygiene & `PENDING` Plan Retention (`TST-SET-150.4`, `SupporterBillingClientTest`, `SupporterPurchaseProcessorTest`, `ArchitectureConformanceContractTest`)*:
     • Verify launching `"gold-yearly"` -> `PENDING` -> subsequent `PURCHASED` with `obfuscatedProfileId = null` preserves `pendingLaunchedBasePlanId` and resolves `SupporterTier.GOLD` + `"gold-yearly"` (never `SupporterTier.BRONZE`), while authoritative empty query after `PENDING` clears `pendingLaunchedBasePlanId` so later unrelated untagged purchases do not inherit stale plans.
     • Verify `SupporterBillingClient` propagates `CancellationException` out of `readPersistedTierSafely()` and `writePersistedTierSafely()` and handles unexpected coroutine exceptions via `CoroutineExceptionHandler` without crashing; verify `ArchitectureConformanceContractTest` LoC ceilings (`<= 1,500`) and `verify_requirement_governance.py` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10212`, `112/112 PASS` across 11 targeted JVM/Contract suites, live `emulator-5554` cold-start/resume/All Sensors smoke verification with `0` crashes/StrictMode/exceptions, `N/A - 0 string changes`): `ProFeatureManagerTest#testHydratedEffectiveTier_startsNullAndResolvesFirstBootPioneerAtomicallyWithoutTransientFree`, `ProFeatureManagerTest#testCheckAndPersistPioneerEligibility_usesInjectedIoDispatcherAndPropagatesCancellation`, `ProFeatureManagerTest#testCreateForTesting_defaultsIoDispatcherToScopeContinuationInterceptor` (`11/11`), `SensorQuotaReconciliationManagerTest#testCheckDowngradeReconciliation_whenUnhydrated_returnsFalseAndDoesNotPromptProOrPioneerOnColdStart`, `SensorQuotaReconciliationManagerTest#testCheckDowngradeReconciliationSuspended_whenProActivates_clearsOpenDialogEvent`, `SensorQuotaReconciliationManagerTest#testConstructor_acceptsNonApplicationContextWithoutClassCastException`, `SensorQuotaReconciliationManagerTest#testConfirmAndDismiss_runOnIoDispatcherSerializeViaMutexRecoverFromErrorsAndSkipUnpairingWhenPro` (`14/14`), `GarageLeagueDetectorTest#evaluateNudge_awaitsHydratedEffectiveTier_suppressingColdStartGoldNudgeForGoldUser`, `GarageLeagueDetectorTest#garageLeagueDetector_propagatesCancellationAndErrorAndRunsMarkNudgeShownOffMain` (`18/18`), `SupporterBillingClientTest#pendingToUntaggedPurchased_preservesPendingLaunchedBasePlanIdAndResolvesGoldNotBronze`, `SupporterBillingClientTest#pendingFollowedByAuthoritativeEmpty_clearsPendingLaunchedBasePlanId`, `SupporterBillingClientTest#persistedTierHelpers_propagateCancellationException_andDefaultScopeInstallsExceptionHandler` (`16/16`), `DeviceListViewModelQuotaTest` (`11/11`), `ControlTrackingViewModelQuotaTest` (`4/4`), `SupporterOfferSelectorTest` (`6/6`), `SupporterPurchaseProcessorTest` (`7/7`), `GarageUpgradeNudgeStringsAuditTest` (`2/2`), `ExceptionHandlingHygieneTest` (`8/8`), `ArchitectureConformanceContractTest` (`15/15`). Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10212/`.

---

### TST-SET-151: **Open Source Product Flavor, Side-by-Side Manifest, `SupporterTier.OPEN_SOURCE` Entitlement & Play Billing No-Op Verification (`ATT-10384`)** [Verified]
- **Requirement(s)**: `REQ-SET-151`
- **Component**: `app/build.gradle`, `AndroidManifest.xml`, `app/src/opensource/AndroidManifest.xml`, `SupporterTier.kt`, `ProFeatureManager.kt`, `SupporterPurchaseProcessor.kt`, `SupporterBillingClient.kt`, `SupporterOfferSelector.kt`, `GarageLeagueDetector.kt`
- **Jira**: `ATT-10384`
- **Test Procedure**:
  1. *Gradle Product Flavors, Crashlytics/GoogleServices Isolation & Compatibility Aliases (`TST-SET-151.1`, `ManifestAndBuildConfigContractTest`, `ReleaseCiAndLintConfigContractTest`)*:
     • Assert `app/build.gradle` declares `flavorDimensions += "distribution"`, `play` (`isDefault = true`, `IS_OPEN_SOURCE_BUILD = false`), `opensource` (`applicationIdSuffix = ".opensource"`, `IS_OPEN_SOURCE_BUILD = true`), disables `Opensource` `*GoogleServices*`/`*Crashlytics*` tasks, wires Robolectric-safe `testDebugUnitTest` (`inputs.files` + `generatePlayDebugUnitTestConfig`), lazy Kover/compile/lint aliases, and `finalizedBy` output/lint mirrors without re-registering AGP aggregate tasks.
     • Execute `:app:testDebugUnitTest --rerun --tests ...`, `:app:testOpensourceDebugUnitTest --rerun --tests ...`, `:app:assembleDebug`, `:app:assembleOpensourceDebug`, `:app:compileDebugUnitTestKotlin`, `:app:lintDebug -PskipTestSourceLint=true`, and `:app:lintVitalOpensourceRelease`.
  2. *Side-by-Side Manifest Authority Scoping & Flavor Overlay (`TST-SET-151.2`, `ManifestAndBuildConfigContractTest`, `SupporterBadgeContractTest`, Live Emulator)*:
     • Verify all `<provider>` `android:authorities` in `AndroidManifest.xml` use `${applicationId}` placeholders (`FileProvider`, `InitializationProvider`), `MainActivityOpenSource` is declared with `enabled="false"` in `main`, and the `opensource` manifest overlay flips `MainActivityOpenSource` `enabled="true"`, `MainActivityStandard` `enabled="false"`, and `firebase_crashlytics_collection_enabled=false`.
     • Install both `playDebug` (`com.atrainingtracker.debug`) and `opensourceDebug` (`com.atrainingtracker.opensource.debug`) simultaneously on `emulator-5554` confirming zero `INSTALL_FAILED_CONFLICTING_PROVIDER` errors and clean launch with zero crash logcat entries.
  3. *`SupporterTier.OPEN_SOURCE` Entitlement, `SupporterPurchaseProcessor` & Garage Nudge Suppression (`TST-SET-151.3`, `ProFeatureManagerTest`, `SupporterPurchaseProcessorTest`, `GarageLeagueDetectorTest`)*:
     • Verify `ProFeatureManager.resolveEffectiveTier` returns `OPEN_SOURCE` (`isPro == true`) when `isOpenSourceBuild == true` (and `AUTO` override), honors `FORCE_OPEN_SOURCE` / `FORCE_FREE` when `isDebug == true`, rejects persisted `OPEN_SOURCE` back to `FREE` when `isOpenSourceBuild == false`, allows unlimited external sensor pairing (`isDevicePairingAllowed(10) == true`), verifies `SupporterPurchaseProcessor` excludes `OPEN_SOURCE` from `isPaidPersisted` (falling back to `BRONZE` on untagged purchase), and verifies `GarageLeagueDetector.shouldTriggerNudge` returns `null` for `OPEN_SOURCE`.
  4. *`SupporterBillingClient` No-Op & Trial Offer Suppression (`TST-SET-151.4`, `SupporterBillingClientTest`, `SupporterOfferSelectorTest`)*:
     • Verify `SupporterBillingClient` configured with `isOpenSourceBuild = true` invokes `billingClientFactory` `0` times across `refreshOffers()`, `refreshPurchases()`, and `launchSubscriptionFlow(...)` (returning `false` with `0` `PurchaseError` emissions), and verify `SupporterOfferSelector.isTrialEligibleUser(OPEN_SOURCE, false) == false` and `selectPreferredOffer` / `hasAnyEligibleYearlyTrial` suppress all trial offers.
- **Verification Evidence**: Verified (`ATT-10384`, `333/333 PASS` on `:app:testDebugUnitTest` across 37 targeted suites + `79/79 PASS` on `:app:testOpensourceDebugUnitTest`, `:app:detekt` `0` findings, `:app:assemblePlayDebug` + `:app:mirrorPlayDebugApk` + `:app:assembleOpensourceDebug` PASS, live side-by-side install of `com.atrainingtracker.debug` + `com.atrainingtracker.opensource.debug` on `emulator-5554` with `0` provider collisions & `CRASH_LOGCAT_COUNT=0`): `ManifestAndBuildConfigContractTest#testBuildGradle_openSourceDistributionFlavorAndCompatibilityAliasesContract_tstSet151_1`, `ManifestAndBuildConfigContractTest#testManifest_openSourceFlavorOverlayAndApplicationIdScopedAuthorities_tstSet151_2` (`12/12`), `ProFeatureManagerTest#testOpenSourceBuildResolvesOpenSourceTierAndSanitizesPlayFlavor_tstSet151_3` (`12/12`), `SupporterPurchaseProcessorTest#resolveEntitlement_untaggedPurchaseWithPersistedOpenSource_fallsBackToBronzeNotOpenSource_tstSet151_3` (`8/8`), `SupporterBillingClientTest#openSourceBuild_isCleanNoOp_zeroBillingClientCreationOrErrors_tstSet151_4` (`17/17`), `SupporterOfferSelectorTest#openSourceTier_suppressesFreeTrialEligibilityAndSelection_tstSet151_4` (`7/7`), `GarageLeagueDetectorTest#shouldTriggerNudge_suppressedForOpenSourceTier_tstSet151_4` (`19/19`). Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10384/`.

### TST-SET-152: **Expert Settings Running Dynamics Section, Per-Metric Display Toggles, Info Sheet & 4-Surface Reactive Gating Verification (`ATT-10486`)** [Verified]
- **Requirement(s)**: `REQ-SET-152`
- **Component**: `TuningPreferencesDefaults.kt`, `TuningPreferencesDataStore.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `RunningDynamicsSection.kt`, `WorkoutDataMapper.kt`, `LiveWorkoutCardOverlay.kt`, `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutDetailTabConfig.kt`, `RunningDynamicsSummary.kt`, `RunningDynamicsSummaryCard.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapOverlay.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `EditSensorFieldViewModel.kt`
- **Jira**: `ATT-10486`
- **Test Procedure**:
  1. *Preferences Defaults, Persistence Round-Trip & Factory Reset (`TST-SET-152.1`, `RunningDynamicsSettingsAndGatingTest`)*:
     • Verify fresh `TuningConfig()` defaults (`showStepLength == true`, `showVerticalOscillation == true`, `showGroundContactTime == false`, `showVerticalRatio == false`, `showGroundContactBalance == false`), round-trip persistence via `TuningPreferencesDataStore.saveTuningConfig(...)`, and restoration of exact factory defaults via `resetToDefaults()`.
  2. *Expert Settings Accordion, Inline Summaries, Info Sheet & Design Guidelines (`TST-SET-152.2`, `RunningDynamicsSettingsAndGatingTest`, `AdvancedTuningAccordionTest`, `TuningDesignGuidelinesContractTest`)*:
     • Render `RunningDynamicsSection` & `TuningAccordionSection(TuningSection.RUNNING_DYNAMICS)` via Robolectric `createComposeRule()`: verify collapsed dynamic header subtitle (`TuningSubtitleFormatter.formatRunningDynamicsSubtitle`), 5 `TuningToggleItem` switches with 1-sentence inline summaries, interactive toggle callbacks, tapping each `(i)` info button opening `RunningDynamicsMetricInfoSheet` with measurement/ranges/trends/display-only notice, and `TuningDesignGuidelinesContractTest` passing with 0 raw `Switch(`/FilterChip/ElevatedCard violations.
  3. *4-Surface Reactive Display Gating & Existing Cockpit Tile Safety (`TST-SET-152.3`, `RunningDynamicsSettingsAndGatingTest`, `RunningDynamicsSummaryCardUiTest`)*:
     • Verify (a) Extrema table filtering (`filterRunningDynamicsExtremaRows`, `LiveWorkoutCardOverlay.applyLiveSnapshot`, `WorkoutDetailTabbedContent`) hides disabled RD rows under defaults, reveals GCT & GCT Balance immediately on toggle ON, and removes all RD rows when all 5 are OFF; (b) `RunningDynamicsSummary.filterVisible` & `RunningDynamicsSummaryCard` & `WorkoutDetailSectionAvailability` show only enabled metrics and completely hide the card/section when 0 enabled metrics have data; (c) `availableTelemetryChartKinds`, `TelemetryChartStack`, `TelemetryChartsConfigSheet`, `resolveAvailableScrubberMetrics`, and `FullScreenWorkoutMapScrubberPanel` exclude disabled RD kinds/metrics; (d) `shouldIncludeSensorType` excludes disabled RD sensors for new Cockpit fields while preserving a pre-existing saved tile (`type == initialSensorType`).
  4. *9-Locale Parity, `en` & `de` Stress Screenshots (`360.dp`, `1.3x`) & Live Emulator Verification (`TST-SET-152.4`, `TranslationParityTest`, `RunningDynamicsSettingsAndGatingTest`, Live `emulator-5554`)*:
     • Run `TranslationParityTest` verifying `strings_running_dynamics.xml` parity across all 9 locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) with zero emojis.
     • Capture & visually inspect via `read_file` PNG screenshots of the expanded Running Dynamics section and open `(i)` info sheet in `en` and stress locale `de` (`360.dp`, `1.3x` font scale), plus live `emulator-5554` smoke verification (`0` crash logcat lines).
- **Verification Evidence**: Verified (`ATT-10486`, rebased onto `sprint/2026-12-14_02_Spät` `8b2ff536`, `127/127 PASS` across 15 targeted unit/Compose/contract/localization suites, `:app:assembleDebug` PASS, live `emulator-5554` smoke verification `CRASHES_COUNT=0` / `FATAL_COUNT=0`, all 5 Robolectric & live emulator PNGs visually verified via `read_file`): `RunningDynamicsSettingsAndGatingTest#tuningConfigDefaults_persistenceRoundTripAndFactoryReset_honorRunningDynamicsDefaults`, `RunningDynamicsSettingsAndGatingTest#expertSettingsRunningDynamicsSection_displaysDefaultsSummariesTogglesAndInfoSheets`, `RunningDynamicsSettingsAndGatingTest#fourSurfaces_reactivelyGateRunningDynamicsAcrossDefaultsTogglingAndAllOff`, `RunningDynamicsSettingsAndGatingTest#aftermathComposeUi_reactsImmediatelyWhenRunningDynamicsTogglesChange`, `RunningDynamicsSettingsAndGatingTest#workoutDetailTabbedContent_hidesExtremaRdRowsAndRdCardWhenAllOff`, `RunningDynamicsSettingsAndGatingTest#captureRunningDynamicsSettingsScreenshot_enLight360dp`, `RunningDynamicsSettingsAndGatingTest#captureRunningDynamicsSettingsScreenshot_deStress360dp130pct`, `RunningDynamicsSettingsAndGatingTest#captureRunningDynamicsSettingsScreenshot_deDark360dp` (`8/8`), `AdvancedTuningAccordionTest` (`17/17`), `TuningDesignGuidelinesContractTest` (`5/5`), `AdvancedTuningModularityTest` (`2/2`), `AdvancedTuningScreenTest` (`6/6`), `TuningPreferencesDataStoreRoundTripTest` (`5/5`), `RunningDynamicsSummaryCardUiTest` (`4/4`), `WorkoutDataMapperExtremaTest` (`3/3`), `WorkoutExtremaUiTest` (`4/4`), `LiveWorkoutCardStateStoreTest` (`7/7`), `RunningDynamicsTelemetryChartsTest` (`9/9`), `AftermathExtendedTelemetryChartsTest` (`6/6`), `FullScreenWorkoutScrubberModelsTest` (`9/9`), `EditSensorFieldViewModelTest` (`30/30`), `TranslationParityTest` (`12/12`). Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10486/`.

### TST-SET-154: **Polar Verity Sense Fresh-Connection Feature Readiness, Dynamic Swim PFTP Fallback & Initial BLE HR Startup Grace Verification (`ATT-10858`)** [Verified]
- **Requirement(s)**: `REQ-SET-154`
- **Component**: `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSamplesHrRrBackfillHelper.kt`
- **Jira**: `ATT-10858`
- **Test Procedure**:
  1. *Fresh BLE Connection Feature Readiness Without `FEATURE_POLAR_TRAINING_DATA` Callback (`TST-SET-154.1`, `PolarVeritySenseOfflineControllerTest`)*:
     • Simulate fresh BLE connections (managed shared API & `apiOverride`, zero pre-existing bridge PFTP) where `bleSdkFeatureReady` emits ONLY `FEATURE_POLAR_OFFLINE_RECORDING` (never `FEATURE_POLAR_TRAINING_DATA`, matching authentic `polar-ble-sdk-8.6.0` `"sense"` / `"oh1"` capabilities).
     • Verify `stopAndBackfillWorkout()`, `syncPendingWorkoutResult()`, `stopAndFetchOfflineHr()`, and `removeOfflineRecord()` succeed promptly without `TRANSFER_TIMEOUT`, clear pending state / remove matched flash entry post-commit, and preserve `FEATURE_POLAR_TRAINING_DATA` in `PolarOfflineGattCoordinator.ALL_POLAR_FEATURES`.
  2. *Dynamic Pool-Swim PFTP Fallback Preservation (`TST-SET-154.2`, `PolarVeritySenseOfflineControllerTest`)*:
     • Simulate fresh BLE connection on a White Swimming Mode pool-swim workout where `listOfflineRecordings()` is empty, `bleSdkFeatureReady` emits only `FEATURE_POLAR_OFFLINE_RECORDING`, and synchronous `isFeatureReady` reports `FEATURE_POLAR_FILE_TRANSFER` (or `FEATURE_POLAR_TRAINING_DATA`) ready once PFTP connects.
     • Verify `getTrainingSessionReferences()`, `getTrainingSession()`, swim HR/lap/distance commit, and post-commit `deleteTrainingSession()` succeed cleanly; verify `getTrainingSessionReferences()` is skipped cleanly without crash when neither PFTP training feature is ready.
  3. *Callback-Driven Synchronous Readiness Re-Check (`TST-SET-154.3`, `PolarOfflineGattCoordinatorCoexistenceTest`)*:
     • Call `PolarOfflineGattCoordinator.awaitFeaturesReady()` with `{FEATURE_POLAR_OFFLINE_RECORDING, FEATURE_POLAR_TRAINING_DATA}` on both managed (`isManagedApi`) and unmanaged (`apiOverride`) APIs where `isFeatureReady` initially returns `false` and transitions to `true` for `FEATURE_POLAR_TRAINING_DATA` (keyed by MAC alias) when `bleSdkFeatureReady(verityPolarId, FEATURE_POLAR_OFFLINE_RECORDING)` arrives (never emitting `FEATURE_POLAR_TRAINING_DATA` callback).
     • Verify `awaitFeaturesReady()` resolves `true` immediately without waiting for timeout, while genuinely unready features still time out cleanly.
  4. *Initial BLE HR Startup Grace vs. Genuine Dropout Detection & Contracts (`TST-SET-154.4`, `WorkoutSamplesHrBackfillTest`, `PolarH10OfflineControllerTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`)*:
     • Verify real Robolectric SQLite `WorkoutSamplesDatabaseManager.hasMissingHeartRateSamples()`: returns `false` for `1` leading null row (`2026-12-22_175232` repro) and `5` leading null/zero rows spanning `<= 5 s` followed by continuous valid `HR > 0`; returns `true` for `6` leading null rows (`> 5`), `1` leading null row spanning `> 5 s` elapsed (sparse table), `0` valid HR rows (all-null/empty/missing-column table), and ANY single `NULL` or `0` HR row strictly after the first valid HR row (mid-workout or trailing dropout, with or without leading warm-up null rows).
     • Verify `ArchitectureConformanceContractTest` (LoC ceilings: `PolarVeritySenseOfflineController.kt <= 1,495/1,500`, `PolarOfflineGattCoordinator.kt <= 1,480/1,485`, `WorkoutSamplesDatabaseManager.java <= 1,490/1,500`, `WorkoutSamplesHrRrBackfillHelper.kt <= 400/1,500`), `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`, `:app:detekt`, and `verify_requirement_governance.py` pass `100%` (`Localization Parity: N/A - 0 string changes`).
- **Verification Evidence**: Verified (`ATT-10858`, rebased onto `sprint/2026-12-22_03_Nacht`, `134/134 PASS` across 8 targeted Tier-1 & contract suites, `:app:detekt` `0` issues, `N/A - 0 string changes`): `PolarVeritySenseOfflineControllerTest#testFreshBleConnection_onlyOfflineRecordingCallbackReady_succeedsWithoutTrainingDataCallback_TST_SET_154_1`, `PolarVeritySenseOfflineControllerTest#testDynamicPoolSwimPftpFallback_succeedsViaFileTransferAndSkipsWhenUnready_TST_SET_154_2` (`39/39`), `PolarOfflineGattCoordinatorCoexistenceTest#awaitFeaturesReady_rechecksIsFeatureReadyAcrossAliasesOnAnyCallback_bothManagedAndApiOverride_tstSet154_3` (`23/23`), `WorkoutSamplesHrBackfillTest#testHasMissingHeartRateSamples_initialBleStartupGraceVsGenuineDropouts_TST_SET_154_4` (`6/6`), `PolarH10OfflineControllerTest` (`39/39`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `TryWithResourcesCursorAuditTest` (`5/5`). Walkthrough: `docs/engineering/walkthroughs/ATT-10858_walkthrough.md`; Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10858/`.

### TST-SET-155: **Independent Polar Verity Sense Optical PPI Toggle, Bridge Selection, Stream Gating & Consolidated Notice Verification Suite (`ATT-10903`)** [Verified]
- **Requirement(s)**: `REQ-SET-155` (`REQ-SET-155.1`–`REQ-SET-155.6`), `REQ-HRV-051`, `REQ-SET-112`, `REQ-SET-126`, `REQ-CON-050`
- **Component**: `DevicesDatabaseManager.java`, `DevicesDatabaseMigrationV21Helper.kt`, `DatabaseSchemaRegistry.kt`, `DeviceRegistryGateway.kt`, `DevicesDbRegistryAdapter.kt`, `DeviceData.kt`, `RawDeviceDataProvider.kt`, `DeviceDataRepository.kt`, `BANALService.java`, `DeviceManager.java`, `PolarOnlineStreamingBridge.kt`, `PolarBridgeStreamPolicy.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`, `EditDevicePolarSection.kt`, `res/values*/strings_devices.xml`
- **Jira**: `ATT-10903`
- **Test Procedure**:
  1. *`Devices.db` v20 -> v21 Migration, Fresh Insert Default & Backup Parity (`TST-SET-155.1`, `DevicesDatabaseMigrationV21Test`, `DevicesDatabaseMigrationV20Test`, `DatabaseSchemaRegistryParityContractTest`)*:
     • Verify `DevicesDbHelper.DB_VERSION == 21`, `DatabaseSchemaRegistry.getMaxSupportedVersion("Devices.db") == 21`, and forward version `22` rejected.
     • Verify `onUpgrade(20, 21)` matches fresh `onCreate()` column schema 1:1, backfills `polarPpiEnabled = 1` for paired/known Bluetooth LE Verity Sense rows (name-based & DIS/capability-store renamed) while keeping Polar H10, non-Polar HRM, and smartphone rows at `0`, preserves explicit user `0` opt-outs on repeated `onUpgrade`, sets `polarPpiEnabled = 1` on fresh BLE Verity Sense inserts (`0` for H10/others), and preserves single vs. batch `RawDeviceDataProvider` DTO symmetry.
  2. *Android 13+ Bridge Selection Matrix & Capability Isolation (`TST-SET-155.2`, `DeviceManagerTeardownTest`, `EditDevicePolarLiveImuTest`)*:
     • Verify `DevicesDbRegistryAdapter` / `DeviceDataRepository` and `DeviceManager.createNewBluetoothLEDevice()` instantiate `PolarOnlineStreamingBridge` on API 33+ for Verity Sense when `(ppi=true, imu=false)`, `(ppi=false, imu=true)`, or `(ppi=true, imu=true)`, and instantiate `BTLEHeartRateDevice` when `(ppi=false, imu=false)`, on API 32, or for non-Polar HRMs; verify Polar H10 ignores `polarPpiEnabled` and `HrmSensorCapabilityHelper` keeps IMU metrics gated strictly on `polarLiveImuEnabled`.
  3. *Independent Optical PPI vs. ACC/GYRO Stream Gating (`TST-SET-155.3`, `PolarOnlineStreamingBridgeTest`)*:
     • Verify Verity Sense `(ppi=true, imu=false)` starts optical `PPI` in `READY`/Morning HRV without starting `ACC`/`GYRO` or registering `CADENCE`/`STRIDES` in `BSportType.RUN`, and stops `PPI` on entering `TRACKING`/`PAUSED` while `HR` continues (`REQ-SET-126.1`).
     • Verify Verity Sense `(ppi=false, imu=true)` runs `ACC`/`GYRO` normally without probing or starting `PPI` (across connect, `syncAlreadyOpenSessionIfReady`, late DIS, offline yield resume, and `READY` transitions), and Polar H10 never probes/starts `PPI`.
  4. *Atomic Broadcast & Ordered Live Toggle Teardown/Recreate (`TST-SET-155.4`, `DeviceManagerTeardownTest`, `EditDevicePolarLiveImuTest`)*:
     • Verify `DeviceDataRepository.updateDevice()` emits one `POLAR_LIVE_IMU_CHANGED` broadcast carrying both `POLAR_LIVE_IMU_ENABLED` and `POLAR_PPI_ENABLED` on PPI-only, IMU-only, or simultaneous dual-toggle edits (and zero broadcasts on non-Polar edits).
     • Verify `DeviceManager` tears down and recreates cleanly across `BTLE <-> Bridge` AND `Bridge(ppi-only) <-> Bridge(ppi+imu)` transitions without sensor leaks or blocking teardown, while short-circuiting no-op broadcasts when config already matches.
  5. *Behavioral Compose UI Placement, Single Consolidated Notice, Draft Safety & Live Emulator Check (`TST-SET-155.5`, `EditDevicePolarLiveImuTest`, `EditDeviceViewModelTest`, Live `emulator-5554`)*:
     • Render `PolarOfflineDeviceSectionContent` via Robolectric `createComposeRule()`: assert Verity Sense renders `polar_optical_ppi_card` strictly above `polar_live_imu_card` (`ppiBounds.bottom <= imuBounds.top`) with exactly one `polar_verity_streaming_notice` (API 33+ guidance vs. API 32 Android 13+ hint; zero duplicate hints), Polar H10 and ANT+ hide `polar_optical_ppi_card`, `de-rDE-w360dp @ 130%` has zero text/switch overlap, `EditDeviceViewModel` stages/saves/discards `polarPpiEnabled` cleanly, and Light/Dark Compose PNGs + live `emulator-5554` screencaps pass visual audit (`Rule 8.5`).
  6. *9-Locale Localization & Architectural Contracts (`TST-SET-155.6`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`)*:
     • Verify 100% 9-locale parity and zero emojis for all 3 new keys in `values*/strings_devices.xml`, all LoC ceilings (`DevicesDatabaseManager <= 1,671`, `DeviceManager <= 1,708`, `BANALService <= 1,499`, `PolarOnlineStreamingBridge <= 1,460/1,500`, `EditDeviceDialog <= 1,350/1,500`), unchanged `@JvmOverloads` ABI, and SWE.3 detailed-design parity.
- **Verification Evidence**: Verified (`ATT-10903`, `230/230 PASS` across 16 targeted Tier-1, migration, Compose UI, 9-locale parity, and architectural contract suites, `Rule 8.5` Light/Dark & `de-rDE-w360dp @ 130%` PNGs visually inspected via `read_file`): `DevicesDatabaseMigrationV21Test#devicesDbV20ToV21_onUpgradeMatchesFreshOnCreate_backfillsVerityOnlyAndPreservesOptOut`, `DevicesDatabaseMigrationV21Test#freshBleInsertDefaults_rawProviderSingleVsBatchSymmetry_andMockedContextFallback`, `DevicesDatabaseMigrationV20Test`, `DatabaseSchemaRegistryParityContractTest`, `DeviceManagerTeardownTest#testCreateNewBluetoothLEDevice_verityPpiAndImuBridgeSelectionMatrix_tstSet155_2`, `DeviceManagerTeardownTest#testPolarToggle_bridgeToBridgeConfigFlipTearsDownAndRecreates_whileMatchingConfigIsNoOp_tstSet155_4`, `PolarOnlineStreamingBridgeTest#veritySensePpiOnlyMode_streamsPpiWithoutAccGyroOrCadence_andStopsPpiInTracking_tstSet155_3`, `PolarOnlineStreamingBridgeTest#veritySenseImuOnlyMode_streamsAccGyroAndNeverProbesStartsOrStopsPpi_tstSet155_3`, `EditDevicePolarLiveImuTest#testPolarBridgeEligibilityMatrix_andHrmCapabilityImuOnlyInvariant_tstSet155_2`, `EditDevicePolarLiveImuTest#testUpdateDevice_polarPpiAndDualToggleEmitSingleAtomicBroadcast_tstSet155_4`, `EditDevicePolarLiveImuTest#testVeritySection_ppiAboveLiveImuWithSingleConsolidatedNotice_andH10HidesPpi_tstSet155_5`, `EditDevicePolarLiveImuTest#testCaptureAtt10903PolarVerityAndH10Screenshots_enLightDark_tstSet155_5`, `EditDevicePolarLiveImuTest#testCaptureAtt10903PolarVerityGerman130FontScale_zeroOverlap_tstSet155_5`, `EditDeviceViewModelTest#testEditDeviceViewModel_stagesPolarPpiInDraftSaveAndDiscardsOnCancel_tstSet155_5`, `HrmSensorCapabilityHelperTest`, `PolarPmdStreamCoordinatorTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`, `TryWithResourcesCursorAuditTest`, `UiReflectionOnlyTestAuditContractTest`. Walkthrough: `docs/engineering/walkthroughs/ATT-10903_walkthrough.md`; Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10903/`.

### TST-SET-156: **Cloud Backup Non-Clobber & Destructive Disconnect, Health Connect Save/Cancel & Non-UI HRV Backfill, and Off-Main-Thread Cloud/Strava Settings Verification Suite (`ATT-10252`)** [Verified]
- **Requirement(s)**: `REQ-SET-156` (`REQ-SET-156.1`–`REQ-SET-156.5`)
- **Component**: `BackupWorker.kt`, `CloudDisconnectConfirmationDialog.kt`, `CloudProviderSettingsContent.kt`, `DropboxSettingsDialog.kt`, `GoogleDriveSettingsDialog.kt`, `GoogleDriveAuthManager.kt`, `HealthConnectSettingsDialog.kt`, `HealthConnectHrvImporter.kt`, `HealthConnectManager.kt`, `StravaSettingsDialog.kt`, `ExportManager.java`, `res/values*/strings.xml`
- **Jira**: `ATT-10252`
- **Test Procedure**:
  1. *Derived `BackupWorker` Active State & Sibling-Safe Cloud Backup Persistence (`TST-SET-156.1`, `BackupWorkerTest`, `DropboxSettingsDialogTest`, `GoogleDriveSettingsDialogTest`)*:
     • Verify `BackupWorker.isAutomatedBackupActive` returns `true` when `automated_backups = false` if Dropbox OR Google Drive backup is connected and enabled, returns `true` for local-only backups when `automated_backups = true` and no cloud is connected, and returns `false` only when `automated_backups = false` and neither cloud backup is active.
     • Render `DropboxSettingsDialog` and `GoogleDriveSettingsDialog` via Robolectric `createComposeRule()`: disable Dropbox `uploadBackup` and tap Save while Google Drive backup is active and assert `"automated_backups"` is not clobbered to `false` and `BackupWorker.schedule` runs; enable Google Drive `uploadBackup` when `"automated_backups"` was `false` and tap Save and assert `"automated_backups"` becomes `true` and `BackupWorker.schedule` runs.
  2. *Canonical Red Destructive Cloud Disconnect Dialogs, Worker Reschedule & `try/finally` Loading Reset (`TST-SET-156.2`, `DropboxSettingsDialogTest`, `GoogleDriveSettingsDialogTest`, `GlobalDeleteContextMenuAuditTest`)*:
     • Render connected `DropboxSettingsDialog` and `GoogleDriveSettingsDialog` via `createComposeRule()`: tap Disconnect and assert credentials remain intact until confirming the red `REQ-UI-2807` `AlertDialog`; assert Cancel dismisses confirmation without disconnecting; assert Confirm revokes credentials, calls `BackupWorker.schedule`, and resets `isLoading = false` even when `GoogleDriveAuthManager.disconnect` throws an exception; verify `GlobalDeleteContextMenuAuditTest` passes and capture `Rule 8.5` Light/Dark + `de-rDE-w360dp @ 130%` Compose PNGs.
  3. *Health Connect Transactional Save/Cancel, Permission-Gated Save, Non-UI 60-Day HRV Backfill & Typed IPC Handling (`TST-SET-156.3`, `HealthConnectSettingsDialogTest`, `HealthConnectHrvImporterTest`)*:
     • Render `HealthConnectSettingsDialog` via `createComposeRule()`: toggle HRV import ON (with and without pre-granted permissions) and tap Cancel -> assert `TrainingApplication.isHealthConnectHrvImportEnabled()` stays `false` and zero HRV backfills launch.
     • Grant HRV permission and tap Save -> assert `isHealthConnectHrvImportEnabled()` persists `true` and 60-day HRV backfill launches via non-UI application scope surviving dialog unmount (`onDismiss()`).
     • Attempt Save with workout sync / HRV / Morning Check toggled ON while respective permissions are denied -> assert permissionless flags persist `false` while partial Morning Check grants (`TST-SET-153.1`) still persist `true`; inject `SecurityException` / `IllegalStateException` in IPC permission queries -> assert dialog renders cleanly without crash and fails closed; assert `CancellationException` propagates through `HealthConnectManager` and `HealthConnectHrvImporter`.
  4. *Off-Main-Thread Google Drive Recovery, Async Strava Repo Hydration, Application-Context Thread Safety & Connected-Only Worker Scheduling (`TST-SET-156.4`, `GoogleDriveSettingsDialogTest`, `StravaSettingsDialogComposeTest`)*:
     • Trigger `GoogleDriveSettingsDialog` Save and sign-in success -> assert `ExportManager.recoverStuckGoogleDriveExports` runs strictly on a non-Main thread (`!Looper.getMainLooper().isCurrentThread`), survives `onDismiss()`, and rethrows `CancellationException`.
     • Render `StravaSettingsDialog` via `createComposeRule()`: verify repository hydration completes asynchronously off the Main Thread, verify manual equipment sync passes `context.applicationContext` (not Activity) to `StravaEquipmentSynchronizeThread`, and verify tapping Save while `!isConnected` invokes zero `Strava{Segments,Routes,Equipment}SyncWorker.schedule` calls while Save when `isConnected` invokes all 3.
  5. *9-Locale Cloud Disconnect Localization & Contract Parity (`TST-SET-156.5`, `TranslationParityTest`, `UiReflectionOnlyTestAuditContractTest`)*:
     • Verify 100% 9-locale parity, zero decorative emojis, and clean `de-rDE-w360dp @ 130%` rendering for all 5 new disconnect dialog string keys in `values*/strings.xml`, plus behavioral Compose test audit compliance.
- **Verification Evidence**: Verified (`ATT-10252`, `106/106` PlayDebug targeted unit/Compose/contract/9-locale tests PASS across 12 executed JUnit suites + `6/6` `OpensourceFlavorIsolationTest` PASS = `112/112` PASS; `4` `Rule 8.5` PNGs visually verified via `read_file`: `ATT-10252_dropbox_disconnect_en_light.png`, `ATT-10252_google_drive_disconnect_en_dark.png`, `ATT-10252_dropbox_disconnect_de_360dp_130pct.png`, `ATT-10252_emulator_live.png`; live `emulator-5554` verification across Dropbox, Google Drive, Health Connect, and Strava settings dialogs with `CRASH_LOGCAT_COUNT=0 ANR_COUNT=0`): `BackupWorkerTest#testIsAutomatedBackupActive_derivesFromLocalMasterOrConnectedCloudBackup_tstSet156_1`, `BackupWorkerTest#testDoWork_whenLegacyAutomatedBackupsFalseButGoogleDriveActive_executesCloudBackup_tstSet156_1`, `DropboxSettingsDialogTest#dropboxSettingsDialog_disablingBackupPreservesAutomatedBackups_andDisconnectedSaveDoesNotReenable_tstSet156_1`, `DropboxSettingsDialogTest#dropboxSettingsDialog_disconnectedSaveDoesNotReenableDisabledAutomatedBackups_tstSet156_1`, `DropboxSettingsDialogTest#dropboxSettingsDialog_disconnectShowsConfirmationCancelPreservesAndConfirmRevokesAndReschedules_tstSet156_2`, `DropboxSettingsDialogTest#cloudDisconnectConfirmationDialog_visualSnapshots_lightDarkAndGermanStress_tstSet156_2`, `DropboxSettingsDialogTest#cloudDisconnectConfirmationDialog_allNineLocalesAt360dpAnd130PercentFontScale_singleLineConfirmCta_tstSet156_5`, `GoogleDriveSettingsDialogTest#googleDriveSettingsDialog_connectedSaveEnablesAutomatedBackups_disconnectedSaveDoesNot_tstSet156_1`, `GoogleDriveSettingsDialogTest#googleDriveSettingsDialog_disconnectedSaveDoesNotReenableDisabledAutomatedBackups_tstSet156_1`, `GoogleDriveSettingsDialogTest#googleDriveSettingsDialog_disconnectConfirms_resetsIsLoadingOnError_andReschedulesOnSuccess_tstSet156_2`, `GoogleDriveSettingsDialogTest#googleDriveSettingsDialog_saveRunsExportRecoveryOffMainThreadAndSurvivesDismiss_tstSet156_4`, `HealthConnectSettingsDialogTest#hrvToggleAndCancel_doesNotPersistOrBackfill_andSavePersistsBeforeLaunchingNonUiBackfill_tstSet156_3`, `HealthConnectSettingsDialogTest#savePreferences_gatesOnPermissions_andIpcSecurityExceptionFailsClosedWithoutCrash_tstSet156_3`, `HealthConnectHrvImporterTest#importHrvRange_rethrowsCancellationException_andHealthConnectManagerRethrowsCancellation_tstSet156_3`, `StravaSettingsDialogComposeTest#stravaSettingsDialog_disconnectedSaveSkipsPeriodicWorkerScheduling_connectedSaveSchedulesAllThree_tstSet156_4`, `StravaSettingsDialogComposeTest#stravaSettingsDialog_connectedSaveSchedulesAllThreeWorkersWithAppContext_tstSet156_4`, `StravaSettingsDialogComposeTest#stravaSettingsDialog_hydratesRepositoriesOffMainThread_tstSet156_4`, `BackupWorkerDropboxGatingTest`, `BackupWorkerGoogleDriveTest`, `StravaSettingsDialogContractTest`, `GlobalDeleteContextMenuAuditTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `OpensourceFlavorIsolationTest`. Walkthrough: `docs/engineering/walkthroughs/ATT-10252_walkthrough.md`; Evidence bundle: `docs/engineering/test_evidence/tickets/ATT-10252/`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-TST-SET` work-product control header and Change History. |
| `1.0.1` | 2026-11-17 | AI Agent (`ATT-8690`) | `ATT-8690` | Added `TST-SET-120` (offline mocked verification suite for `REQ-SET-118`). |
| `1.0.2` | 2026-11-17 | AI Agent (`ATT-8690`) | `ATT-8690` | Promoted `TST-SET-120` to `[Implemented]` following Stage 4 test implementation. |
| `1.0.3` | 2026-11-17 | AI Agent (`ATT-8690`) | `ATT-8690` | Promoted `TST-SET-120` to `[Verified]` following Stage 5 unit verification. |
| `1.0.4` | 2026-11-19 | AI Agent (`ATT-8969`) | `ATT-8969` | Added `TST-SET-121` (`[Planned]` verification suite for `REQ-SET-119`). |
| `1.0.6` | 2026-11-19 | AI Agent (`ATT-8969`) | `ATT-8969` | Promoted `TST-SET-121` to `[Implemented]` following Stage 4 test implementation. |
| `1.0.7` | 2026-11-19 | AI Agent (`ATT-8969`) | `ATT-8969` | Promoted `TST-SET-121` to `[Verified]` following Stage 5 verification. |
| `1.0.8` | 2026-11-20 | AI Agent (`ATT-8328`) | `ATT-8328` | Reconciled legacy test descriptions (`TST-SET-003`, `TST-SET-006`, `TST-SET-027`) via Chesterton's Fence audit; all 43 triage TSTs remain `[Implemented]` pending Stage 4/5 execution. |
| `1.0.9` | 2026-11-20 | AI Agent (`ATT-8328`) | `ATT-8328` | Promoted 39 verified `TST-SET-*` specifications to `[Verified]` following Gate 4 (`2a149eca`, `119/119` PASS across 22 suites); retained Bucket C (`TST-SET-006`, `011`, `013`, `058`) at `[Implemented]`. |
| `1.0.10` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Added `TST-SET-122` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-120`) covering alias-aware ref-counted offline yield, `PolarOnlineStreamingBridge` pause/resume + watchdog deferral, single-shot bounded `deviceConnecting` handshake grace, and architecture/governance contracts (`N/A - no UI strings`). |
| `1.0.11` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Promoted `TST-SET-122` to `[Implemented]` with all `6/6` verbatim `TestClass#testMethod` citations across `PolarOfflineGattCoordinatorCoexistenceTest` and `PolarOnlineStreamingBridgeTest`. |
| `1.0.12` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Promoted `TST-SET-122` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9378` @ `cbe8ef29`, `Rule 7.5`, `0` `app/` drift) `161/161 PASS` across 15 suites + `:app:assembleDebug` + `0` new production Kotlin warnings (`6/6` verbatim `TST-SET-122` methods verified), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9175_walkthrough.md`. |
| `1.0.13` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Stage 6 Bounce 1/3 heal: added 3 regression tests (`9/9` verbatim `TST-SET-122` methods covering overlapping-lease alias expansion, mid-yield `deviceConnected` silent-HR watchdog deferral/resume, `shouldKeepAliveOnSearchTimeout()` in `WAITING_FOR_START`, and stale out-of-order `pauseForOfflineSync()` non-wedge) and set `[Implemented]` pending Gate 4 / Stage 5 re-verification. |
| `1.0.14` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Promoted `TST-SET-122` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9384` @ `d2c4953f`, `Rule 7.5`, `0` `app/` drift) `164/164 PASS` across 15 suites + `:app:assembleDebug` + `0` new production Kotlin warnings (`9/9` verbatim `TST-SET-122` methods verified), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9175_walkthrough.md`. |
| `1.0.15` | 2026-11-21 | Lane B Flash (`ATT-6048`, `--as agent1`) | `ATT-6048` | Added and verified `TST-SET-123` (`TuningPreferencesDataStoreRoundTripTest.kt`, `SettingsDataStoreZoneAtomicTest.kt`, `167/167` PASS @ `2038d89b`, Stage 6 PASS). |
| `1.0.16` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Added `TST-SET-124` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-122`) covering dynamic H10 `100 <-> 200 Hz` `ACC` renegotiation, sibling-coroutine/`ACC_OWNER_ONLINE`-safe/teardown-safe `PolarPmdStreamCoordinator.renegotiateSlot()`, `PolarH10RunningDynamicsEstimator.resetForGap()` recovery, and monolith/signature contracts (`N/A - no UI strings`). |
| `1.0.17` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `TST-SET-124` to `[Implemented]` with all `6/6` verbatim `TestClass#testMethod` citations (`89/89 PASS` across 8 suites including `ArchitectureConformanceContractTest` `11/11` and `InterfaceSignatureDriftContractTest` `3/3`). |
| `1.0.18` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `TST-SET-124` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9448` @ `1f92ed6c`, `Rule 7.5`, `0` `app/` drift) `89/89 PASS` across 8 suites (`6/6` verbatim `TST-SET-124` methods verified), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.19` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Stage 6 Bounce 1/3 heal: added 2 regression tests (`8/8` verbatim `TST-SET-124` methods covering atomic `slotLock` relaunch handoff, `onAborted` invocation, and mid-`stopStreaming()` offline yield post-resume `200 Hz` `ACC`/VO/GCT recovery; `91/91 PASS` across 8 suites) and set `[Implemented]` pending Gate 4 / Stage 5 Bounce 1 re-verification. |
| `1.0.20` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `TST-SET-124` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9453` @ `522726b7`, `Rule 7.5`, `0` `app/` drift) `91/91 PASS` across 8 suites (`8/8` verbatim `TST-SET-124` methods verified), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.21` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Stage 6 Bounce 2/3 heal: added regression test `testH10FeatureReadyDuringOfflineYield_defersAccAndRecovers200HzVoGctOnResume_TST_SET_124_2` (`9/9` verbatim `TST-SET-124` methods; `92/92 PASS` across 8 suites) covering Dekker offline-yield deferral for one-shot `FEATURE_POLAR_ONLINE_STREAMING` and `onAccRenegotiationAborted()`, and set `[Implemented]` pending Gate 4 / Stage 5 Bounce 2 re-verification. |
| `1.0.22` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `TST-SET-124` to `[Verified]` in Stage 5 Bounce 2 reusing Gate 4 Bounce 2 (`ATT-9459` @ `8d7a449f`, `Rule 7.5`, `0` `app/` drift) `92/92 PASS` across 8 suites (`9/9` verbatim `TST-SET-124` methods verified), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.23` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Stage 6 Bounce 3/3 final heal: added 2 regression tests (`testLaunchStream_doesNotSpeculativelyActivateSlotDuringPreAcquire_TST_SET_124_2` and `testH10StaleAbortedRenegotiationAndConcurrentYieldResume_respectsReplacementAndLinearizesPreAcquire_TST_SET_124_2`; `11/11` verbatim `TST-SET-124` methods, `94/94 PASS` across 8 suites) and set `[Implemented]` pending Gate 4 / Stage 5 Bounce 3 re-verification. |
| `1.0.24` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `TST-SET-124` to `[Verified]` in Stage 5 Bounce 3 reusing Gate 4 Bounce 3 (`ATT-9462` @ `939725f4`, `Rule 7.5`, `0` `app/` drift) `94/94 PASS` across 8 suites (`11/11` verbatim `TST-SET-124` methods verified), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.25` | 2026-11-21 | Single-Lane Author (`ATT-9243`, `--as agent1`) | `ATT-9243` | Added `TST-SET-125` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-123`) covering never-connected BLE passive workout convergence (`READY -> TRACKING` edge), scan-assist gating & `attemptBackgroundReconnect` timeout skipping, `>= 60 s` disconnect floor, `DeviceSearchPeriodicRetryCoordinator` keep-alive `deviceTries` cleanup, and design/governance parity (`N/A - no UI strings`). |
| `1.0.26` | 2026-11-21 | Single-Lane Author (`ATT-9243`, `--as agent1`) | `ATT-9243` | Promoted `TST-SET-125` to `[Implemented]` with verbatim `TestClass#testMethod` citations (`88/88 PASS` across 9 Tier-1 suites including `DetailedDesignParityContractTest` `3/3`, `SystemLiveTrackingRequirementsContractTest` `4/4`, and `ArchitectureConformanceContractTest` `11/11`; `3/3` Python safety linters PASS). |
| `1.0.27` | 2026-11-21 | Single-Lane Author (`ATT-9243`, `--as agent1`) | `ATT-9243` | Promoted `TST-SET-125` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9483` @ `85386e63`, `Rule 7.5`, `0` `app/` drift) `88/88 PASS` across 9 Tier-1 suites (`0` new production compiler warnings), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9243_walkthrough.md`. |
| `1.0.28` | 2026-11-21 | Lane 2 Author (`ATT-6042`, `--as agent1`) | `ATT-6042` | Added `TST-SET-126` `[Planned]` covering pure-JVM `CscRevolutionTracker` wrap/coasting/reset math, `BTLEBikeDevice` (`1024 Hz`) & `BTLEBikePowerDevice` (`2048 Hz`) rollover delegation, null-sensor guards, and `ATT-6162` parity. |
| `1.0.29` | 2026-11-21 | Lane 2 Author (`ATT-6042`, `--as agent1`) | `ATT-6042` | Promoted `TST-SET-126` to `[Implemented]` with all `11/11` `CscRevolutionTrackerTest` + `4/4` new `BTLEMeasurementParsingTest` verbatim method citations. |
| `1.0.30` | 2026-11-21 | Lane 2 Author (`ATT-6042`, `--as agent1`) | `ATT-6042` | Promoted `TST-SET-126` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9493` @ `a49ad12d`, `Rule 7.5`, `0` `app/` drift): Stage 4 `55/55 PASS` across 6 suites + Gate 4 independent `35/35 PASS`, safety/baseline checks PASS, and `docs/engineering/walkthroughs/ATT-6042_walkthrough.md`. |
| `1.0.31` | 2026-11-21 | Lane 1 Author (`ATT-9509`, `--as agent1`) | `ATT-9509` | Added `TST-SET-127` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-125`) covering `DeviceDataRepository` pairing detection (paired, `PAIRED=0`, deleted, sibling isolation, `manufacturer` fallback, re-pair flip), `PolarH10RetrySyncBannerTest` Compose UI & reactivity, 9-locale `TranslationParityTest`, architecture contracts, and `Rule 8.5` Light/Dark PNG + `emulator-5554` verification. |
| `1.0.32` | 2026-11-21 | Lane 1 Author (`ATT-9509`, `--as agent1`) | `ATT-9509` | Promoted `TST-SET-127` to `[Implemented]` with all `13/13` verbatim `TestClass#testMethod` citations (`DeviceDataRepositoryPolarPairingTest` `7/7`, `PolarH10RetrySyncBannerTest` `9/9`, total `45/45 PASS` across 6 Tier-1 suites + `Rule 8.5` Light/Dark PNG verified). |
| `1.0.33` | 2026-11-21 | Lane 1 Author (`ATT-9509`, `--as agent1`) | `ATT-9509` | Promoted `TST-SET-127` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9562` @ `a336463f`, `Rule 7.5`, `0` `app/` drift): `45/45 PASS` across 6 Tier-1 suites (`13/13` verbatim methods verified), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, `Rule 8.5` Light/Dark PNG certified, and `docs/engineering/walkthroughs/ATT-9509_walkthrough.md`. |
| `1.0.34` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Added `TST-SET-128` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-126`) covering `PolarHrStreamHealthMonitorTest`, `PrimaryHrSensorArbitratorTest`, `PolarOnlineStreamingBridgeTest` (Verity workout PPI gating & explicit `stopStreaming(PPI)` + `hr=0`/stale/flatline clearing), `MySensorManagerPriorityTest`, `BTLEHeartRateDeviceTest`, and monolith/signature/detailed-design contracts (`N/A - 0 string changes`). |
| `1.0.35` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Promoted `TST-SET-128` to `[Implemented]` with all `17/17` new verbatim `TestClass#testMethod` citations (`123/123 PASS` across 11 Tier-1 suites including `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, `DetailedDesignParityContractTest` `3/3`; aligned resting mode prose to `READY`/`IDLE`). |
| `1.0.36` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Promoted `TST-SET-128` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9573` @ `36870006`, `Rule 7.5`, `0` `app/` drift): `123/123 PASS` across 11 Tier-1 suites (`17/17` verbatim new methods verified, `0` new production warnings), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9345_walkthrough.md`. |
| `1.0.37` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Stage 6 Bounce 1/3 heal: added `+7` regression tests (`24/24` verbatim new methods, `130/130 PASS` across 11 Tier-1 suites) covering `BTLEHeartRateDevice` `0x10` RR gate on lost contact/zero HR, `PolarOnlineStreamingBridge` Verity PPI TOCTOU + `processPpiData` workout drop + `forceStopFirmwarePpi` on workout connect & recovery + `resumeAfterOfflineSync`/`evaluateHrStaleness` re-arming, `OneShotTimer` superseding guard, and drift-free `nextCheckDelayMs` + optical reset tier re-sync; set `[Implemented]` pending Gate 4 / Stage 5 Bounce 1 re-verification. |
| `1.0.38` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Promoted `TST-SET-128` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9575` @ `1099f4a9`, `Rule 7.5`, `0` `app/` drift): `130/130 PASS` across 11 Tier-1 suites (`24/24` verbatim new methods verified, `0` new production warnings), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9345_walkthrough.md`. |
| `1.0.39` | 2026-11-22 | Lane 3 Author (`ATT-9174`, `--as agent1`) | `ATT-9174` | Added and verified `TST-SET-129` (`EditWorkoutPolarRetrySyncUiTest` `6/6` + `EditWorkoutViewModelTest` `+2` new methods; `65/65 PASS` across 10 Tier-1 suites, Light/Dark Compose PNG + live `emulator-5554` before/after Dismiss verified via `read_file`). |
| `1.0.40` | 2026-11-22 | Lane 3 Author (`ATT-8121`, `--as agent1`) | `ATT-8121` | Added `TST-SET-130` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-128`) covering constructor privatization, `applicationContext` normalization, `MyPreferenceManager` shared `SupervisorJob` scope reuse, `InMemoryPreferencesDataStore` -> real-`filesDir` singleton upgrade guard, `ATrainingTrackerMap` dead-collector removal, and migrated test suites. |
| `1.0.41` | 2026-11-22 | Lane 3 Author (`ATT-8121`, `--as agent1`) | `ATT-8121` | Promoted `TST-SET-130` to `[Verified]` with verbatim `PreferenceSingletonsLifecycleTest` `7/7` method citations, `231/231 PASS` across 34 targeted suites, live `emulator-5554` smoke screenshot (`read_file` verified, `CRASH_LOGCAT_CLEAN`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-8121/`. |
| `1.0.43` | 2026-11-23 | Lane 2 Author (`ATT-9612`, `--as agent1`) | `ATT-9612` | Added `TST-SET-131` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-129`) covering `gattActionLock` yield quiescence, managed `connectWithinTimeout()` disconnect recovery & in-flight handshake reuse, alias-aware `20 s` `awaitFeaturesReady()` across Verity Sense & H10, and monolith/signature/detailed-design contracts (`N/A - 0 string changes`). |
| `1.0.44` | 2026-11-23 | Lane 2 Author (`ATT-9612`, `--as agent1`) | `ATT-9612` | Promoted `TST-SET-131` to `[Verified]` with all `6/6` verbatim `TestClass#testMethod` citations (`232/232 PASS` across 24 Polar/BLE/Contract suites, `:app:assembleDebug` PASS, `0` production Kotlin warnings, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9612/`). |
| `1.0.45` | 2026-11-23 | Lane 2 Author (`ATT-9612`, `--as agent1`) | `ATT-9612` | Stage 6 Bounce 1/5 heal: added `testConnectWithinTimeout_coalescesConnectedThenDisconnectedBurstBeforeSelectAndDuringBackoff_TST_SET_131_2` (`7/7` verbatim `TST-SET-131` methods, `233/233 PASS` across 24 suites), suppressed `OVERRIDE_DEPRECATION` warning on `PolarOfflineGattCoordinator`, and updated `my_btle_device.md` (`v1.0.13`) lock DAG. |
| `1.0.46` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Added `TST-SET-132` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-130`) covering pure-JVM UTC anchor & timezone alignment (`PolarOfflineHrTimestampAlignerTest`), `<= 5_000 ms` bounded SQLite gap matching (`WorkoutSamplesHrBackfillTest`), commit-gated flash cleanup & H10 sibling parity (`PolarVeritySenseOfflineControllerTest`, `PolarH10OfflineControllerTest`), and monolith/signature/system contracts (`N/A - 0 string changes`). |
| `1.0.47` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Gate 3 (`ATT-9661`) revision: added DST fall-back `getValidOffsets()` & malformed `timeZoneOffset` range-guard tests (`TST-SET-132.1`), plus both `patchedCount == 0` branches (missing-HR rejection vs. already-complete-HR fast-path & defense-in-depth livelock guard in `TST-SET-132.3`). |
| `1.0.48` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Promoted `TST-SET-132` to `[Verified]` with all `10/10` verbatim `TestClass#testMethod` citations (`250/250 PASS` across 24 Polar/`WorkoutSamples`/Contract suites, `:app:assembleDebug` PASS, `0` production compiler warnings, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9611/`). |
| `1.0.49` | 2026-11-24 | Lane 2 Author (`ATT-9578`, `--as agent1`) | `ATT-9578` | Added `TST-SET-133` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-131`) covering Robolectric cold-start opt-in/update/reset/upgrade-backfill parity (`SensorsGpsFilterSectionTest`), non-blocking $O(1)$ bridge & `dataStoreOverride` isolation (`SettingsDataStoreJavaHelperNonBlockingTest`), `SmartphoneRawTelemetryRecorder.isEnabled` delegation & `mockkStatic` parity (`SmartphoneRawTelemetryRecorderTest`), and hot-path zero-`runBlocking` contract enforcement (`DataStoreHotPathContractTest`, `N/A - 0 string changes`). |
| `1.0.50` | 2026-11-24 | Lane 2 Author (`ATT-9578`, `--as agent1`) | `ATT-9578` | Promoted `TST-SET-133` to `[Verified]` with verbatim method citations (`122/122 PASS` across 24 suites, `0` new production warnings, `3/3` safety linters PASS, live `emulator-5554` smoke `CRASH_LOGCAT_CLEAN`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9578/`). |
| `1.0.51` | 2026-11-25 | Lane 2 Author (`ATT-8445`, `--as agent1`) | `ATT-8445` | Added `TST-SET-134` (`[Planned]`, `.1`–`.3`, strictly symmetric `REQ-SET-134`) covering `SportTypesRepository.sportTypesChanged` emission/idempotency, `SportTypeViewModel`/`SportTypesTabsScreen` live Swimming refresh, downstream picker reactivity, and architecture/reflection contracts (`N/A - 0 string changes`). |
| `1.0.52` | 2026-11-25 | Lane 2 Author (`ATT-8445`, `--as agent1`) | `ATT-8445` | Promoted `TST-SET-134` to `[Verified]` with verbatim `TestClass#testMethod` citations (`68/68 PASS` across 12 suites, `0` new compiler warnings, live `emulator-5554` Swimming activation & immediate Sport Types refresh `CRASH_COUNT=0`, `Rule 8.5` before/after PNGs inspected, evidence bundle `docs/engineering/test_evidence/tickets/ATT-8445/`). |
| `1.0.53` | 2026-11-25 | Lane 2 Author (`ATT-8445`, `--as agent1`) | `ATT-8445` | Stage 6 Bounce 1/5 heal: added `testReconcileOrphanSportTypes_emitsSportTypesChangedStrictlyWhenInserted_TST_SET_134_1` verifying `reconcileOrphanSportTypes()` mutation-gated `sportTypesChanged` emission (`insertedCount > 0` vs `0`). |
| `1.0.55` | 2026-11-25 | Lane 1 Author (`ATT-9628`, `--as agent1`) | `ATT-9628` | Added `TST-SET-135` (`[Planned]`, `.1`–`.5`, symmetric `REQ-SET-135`) covering 7 new `AthleteMetricType` bounds & unknown-token skip, `KEY_SPORT_HR_MAX_SEEDED` upgrade seeding, atomic `SettingsDataStore` + `SettingsSnapshot` sync & historical lookup, sport-specific `hrTSS` (with bit-for-bit 85% HRR fallback) & PMC resolution, Aftermath HRV threshold persistence, 9-locale `strings_athlete_thresholds.xml`, and `.attbackup` round-trip verification. |
| `1.0.56` | 2026-11-25 | Lane 1 Author (`ATT-9628`, `--as agent1`) | `ATT-9628` | Promoted `TST-SET-135` to `[Verified]` with verbatim `TestClass#testMethod` citations (`149/149 PASS` across 20 targeted unit/Robolectric/contract suites, `0` new compiler warnings, live `emulator-5554` Athlete Profile verification `CRASH_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9628/`). |
| `1.0.57` | 2026-11-25 | Lane 1 Author (`ATT-9627`, `--as agent1`) | `ATT-9627` | Added `TST-SET-136` (`[Planned]`, `.1`–`.5`, symmetric `REQ-SET-136`) covering Expert-gated Zones threshold card visibility & 2-Point Estimator, decoupled threshold persistence & invariants, 4-model HR + Coggan Power recalculation & `zone_history` snapshots, Fitness & Physiology Option 1 separation & direct **"Edit in Zones"** navigation, and 9-locale/visual/contract verification. |
| `1.0.58` | 2026-11-25 | Lane 1 Author (`ATT-9627`, `--as agent1`) | `ATT-9627` | Promoted `TST-SET-136` to `[Verified]` with verbatim `TestClass#testMethod` citations (`101/101 PASS` across 14 targeted suites, `0` production warnings, live `emulator-5554` verification & `Rule 8.5` visual inspection PASS, `CRASH_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9627/`). |
| `1.0.59` | 2026-11-25 | Lane 1 Author (`ATT-9626`, `--as agent1`) | `ATT-9626` | Added and verified `TST-SET-137` (`[Verified]`, `.1`–`.4`, symmetric `REQ-SET-137`) with verbatim `TestClass#testMethod` citations (`100/100 PASS` across 16 targeted suites including `ZoneThresholdMarkersUiTest` `5/5`, `ZoneGaugeMathTest` `12/12`, `TranslationParityTest` `11/11`, `ArchitectureConformanceContractTest` `11/11`, `0` production warnings, live `emulator-5554` verification & `Rule 8.5` visual inspection PASS, `CRASH_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9626/`). |
| `1.0.61` | 2026-11-26 | Lane 2 Author (`ATT-9721`, `--as agent1`) | `ATT-9721` | Added and verified `TST-SET-138` (`[Verified]`, `.1`–`.4`, symmetric `REQ-SET-138`) with verbatim `TestClass#testMethod` citations (`105/105 PASS` across 18 targeted suites including `AthleteMmpBenchmarkQueriesTest` `3/3`, `AthleteMmpMathTest` `4/4`, `AthleteMmpCurveCardTest` `4/4`, `MmpCurveChartMathTest` `7/7`, `SingleActivityNavigationTest` `16/16`, `TranslationParityTest` `11/11`, `ThemeColorCentralizationAuditTest` `5/5`, `ArchitectureConformanceContractTest` `11/11`, `TryWithResourcesCursorAuditTest` `5/5`; `0` new production warnings; live `emulator-5554` verification + tap-to-workout detail & `Rule 8.5` visual inspection PASS, `CRASH_LOG_LEN=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9721/`). |
| `1.0.62` | 2026-11-26 | Lane 2 Author (`ATT-9737`, `--as agent1`) | `ATT-9737` | Added and verified `TST-LOC-003` (`[Verified]`, `.1`–`.3`, symmetric `REQ-LOC-003`) covering `locales_config.xml`/Manifest/values* parity, API 33+ gating & `ACTION_APP_LOCALE_SETTINGS` Intent/fallback guard, German/Polish layout, and live `emulator-5554` verification. |
| `1.0.63` | 2026-11-26 | Lane 2 Author (`ATT-9742`, `--as agent1`) | `ATT-9742` | Added and verified `TST-LOC-004` (`[Verified]`, `.1`–`.2`, symmetric `REQ-LOC-004`): `62/62 PASS` across 11 targeted suites (`ChipRowWrappingAuditContractTest` `4/4`, `StressLocaleComposeTestHelperTest` `4/4`, `MorningHrvCheckScreenTest` `20/20`, `OfflineMapLayerSwitcherUiTest` `5/5`, `TrackingTabLocaleSwitchRobolectricTest` `3/3`, `SourceTextReadingAuditContractTest` `6/6`, `UiReflectionOnlyTestAuditContractTest` `4/4`, `SportingJourneyComponentsTest` `3/3`, `WorkoutClusterTrendCardPolishTest` `4/4`, `WorkoutClusterTrendLayoutAndVisibilityTest` `5/5`, `EditSensorFieldDialogOrderTest` `4/4`) + live `emulator-5554` verification & `Rule 8.5` screenshot (`ATT-9742_emulator_flowrow_ui.png`), evidence bundle `docs/engineering/test_evidence/tickets/ATT-9742/`. |
| `1.0.64` | 2026-11-27 | Lane 3 Author (`ATT-9767`, `--as agent1`) | `ATT-9767` | Refined and verified `TST-SET-136` (`TST-SET-136.1`, `TST-SET-136.5`, `[Verified]`) with verbatim `PhysiologicalThresholdsCardTest` method citations for ascending left-to-right layout bounds, decoupling from `enableAerobicEfficiencyModel`, zero orphaned `"LT2"` label invariant, collapsible Advanced Thresholds inline hint + `?` `ThresholdsInfoBottomSheet`, and 9/9 locale parity (`103/103 PASS` across 33 suites, `0` production warnings, live `emulator-5554` EN Light & DE Dark verification `CRASH_LOG_LINES=0`, `8` screenshots visually verified via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9767/`). |
| `1.0.65` | 2026-11-27 | Lane 3 Author (`ATT-9767`, `--as agent1`) | `ATT-9767` | Stage 6 Bounce 1/5 heal: updated `TST-SET-137.2` (`ZoneGaugeMathTest` `10/10`, `ZoneThresholdMarkersUiTest` `5/5`) for `ZoneGaugeMath` decoupling of `LT1`/`LTHR` from `enableAerobicEfficiencyModel` and `TST-SET-136.1` (`PhysiologicalThresholdsCardTest` `9/9`, `TranslationParityTest` `12/12`) asserting Power `?` sheet title `Thresholds (LT1 & FTP)` with zero `"LT2"`; `36/36 PASS` + 4 additional live `emulator-5554` screenshots (`12` total visually verified via `read_file`, `CRASH_LOG_LINES=0`). |
| `1.0.66` | 2026-11-27 | Lane 1 Author (`ATT-9637`, `--as agent1`) | `ATT-9637` | Updated `TST-SET-086` (`TST-SET-086.8`) and `TST-SET-117` (`TST-SET-117.4`–`.6`) to `[Planned]` covering Silver-first `SupporterBasePlan.PLANS` ordering, pure-JVM `SupporterOfferSelectorTest`, Play Billing `offerToken` launch wiring, 9-locale `strings_monetization.xml` parity, behavioral Robolectric Compose `SupporterTrialUiTest`, and `Rule 8.5` EN/DE `360.dp` Light/Dark screenshots. |
| `1.0.67` | 2026-11-27 | Lane 1 Author (`ATT-9637`, `--as agent1`) | `ATT-9637` | Promoted `TST-SET-086` and `TST-SET-117` to `[Verified]` with `99/99 PASS` across 16 suites (`SupporterOfferSelectorTest` `6/6`, `SupporterBillingClientTest` `5/5`, `SupporterPlanCardHierarchyTest` `8/8`, `SupporterCopyContractTest` `7/7`, `SupporterTrialUiTest` `4/4`, `SupporterCardsScreenshotTest` `2/2`, `SwapOrUpgradeDialogContractTest` `3/3`, `ProFeatureManagerTest` `8/8`, `TranslationParityTest` `12/12`, plus 7 architecture/manifest/wrapping contract suites `44/44`), `:app:checkDebugDuplicateClasses` PASS, `Rule 8.5` EN/DE `360.dp` + live `emulator-5554` verification, and evidence bundle `docs/engineering/test_evidence/tickets/ATT-9637/`. |
| `1.0.68` | 2026-11-27 | Lane 1 Author (`ATT-9791`, `--as agent1`) | `ATT-9791` | Updated `TST-SET-052` (`[Verified]`) with `6/6` verbatim `WorkoutClusterEngineTest` methods covering `MIN_VERTICAL_RELIEF_M = 25.0` flat-route gating (`10 m` / `24.9 m` / *Zum Bäcker* vs 1-hit detour), `>= 25.0 m` 3D discrimination, `NaN`/partial-null/inverted/sentinel altitude guards, bounded (`<= 0.06`, `hitCount > 5`, `baseScore < 0.85`) tie-breaking, and outlier-clamped (`±35%`) EWMA (`alpha >= 0.10`) `refDistance` robustness (`356/356 PASS` across 62 targeted suites, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9791/`). |
| `1.0.69` | 2026-11-27 | Lane 1 Author (`ATT-9791`, `--as agent1`) | `ATT-9791` | Stage 6 Bounce 2/5 heal: added 7th verbatim test method `WorkoutClusterEngineTest#learnFromWorkout_withFlatReliefAndNoOverride_forwardsAltitudeBoundsToSuggestCluster_TST_SET_052` (`7/7`), extracted `EXACT_NAME_MATCH_MULTIPLIER`, added `@Suppress("UnusedPrivateMember")` on `WorkoutClusterEngine.normalizeName` (`1,635/1,635` LoC), and synced post-heal counts (`674/674 PASS` across `111` JUnit XML suites via `auto_gate.py` + `WorkoutClusterAutoNamingTest` `8/8`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9791/`). |
| `1.0.70` | 2026-11-27 | Lane 1 Author (`ATT-9790`, `--as agent1`) | `ATT-9790` | Updated `TST-SET-097` (`TST-SET-097.6`, `[Verified]`) with `6` verbatim test methods across `PostWorkoutFinalizerTest`, `EditWorkoutClusteringTest`, `TrackOnMapClusterActionViewModelTest`, and `WorkoutClusterEngineTest` verifying ~185 m detour discrimination, persisted polyline fallback, and configured `TrainingApplication.getClusterScoreThreshold()` (`630/630 PASS` across `98` JUnit XML suites via `auto_gate.py` + `185/185 PASS` across `19` targeted suites, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9790/`). |
| `1.0.71` | 2026-11-27 | Lane 2 Author (`ATT-9793`, `--as agent1`) | `ATT-9793` | Refined and verified `TST-SET-136` (`TST-SET-136.4`, `[Verified]`): added 3 behavioral Robolectric Compose tests in `AthleteProfileThresholdsSeparationTest` (`6/6`) + tightened `PhysiologyModelsVisibilityContractTest` verifying grouped HR-above-Power 5-row layout geometry, German stress-locale rendering, conditional row omission, and aligned Progression chip ordering (`102/102 PASS` across targeted suites, `0` new production warnings, live `emulator-5554` DE Light & EN Dark screenshots inspected via `read_file`, `CRASH_LINES=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9793/`). |
| `1.0.72` | 2026-11-28 | Lane 2 Author (`ATT-9792`, `--as agent1`) | `ATT-9792` | Refined and verified `TST-SET-138` (`TST-SET-138.3`, `TST-SET-138.4`, `[Verified]`): updated `AthleteMmpCurveCardTest` (`6/6`, adding dynamic tab-identity preservation/clamping & German stress-locale tests) and `AthleteProfileContractAndLocalizationTest` (`8/8`, all 8 `resolveFitnessHubTabs` permutations & 9-locale `fitness_tab_mmp` parity), `106/106 PASS` incl. `TranslationParityTest` (`12/12`) & `ArchitectureConformanceContractTest` (`11/11`), live `emulator-5554` DE Light & EN Dark + 1-tap PR workout detail & System Back verified (`CRASH_LINES=0`), evidence bundle `docs/engineering/test_evidence/tickets/ATT-9792/`. |
| `1.0.73` | 2026-11-27 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Added `TST-SET-139` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-139`) covering 1-hit/multi-hit/create-new cluster reassignment, unassignment/deletion/live-finish idempotency, one-time idempotent startup/refresh self-healing (`SP_KEY_LAST_CENTROID_PREVIEW_REPAIR`), and architecture/LoC/ABI/Detekt contracts (`N/A - 0 string changes`). |
| `1.0.74` | 2026-11-27 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Gate 3 (`ATT-9826`) revision of `TST-SET-139`: added retention-pruned `ATT-296` finish/move/delete assertions (`TST-SET-139.2`), `centroidRepairMutex` concurrent `refreshClusters()` serialization (`TST-SET-139.3`), and `WorkoutClusterPreviewPersistenceTest`, `WorkoutClusterDeleteTest`, and `MainActivityLifecycleTest` regression isolation coverage. |
| `1.0.75` | 2026-11-28 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Promoted `TST-SET-139` to `[Verified]` with all `5/5` verbatim `WorkoutClusterCentroidReconciliationTest` method citations (`210/210 PASS` across `27/27` targeted suites, `0` new Detekt findings, live `emulator-5554` smoke `CRASH_LOGCAT_CLEAN` + `Rule 8.5` PNG `ATT-9789_emulator_smoke.png`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9789/`). |
| `1.0.76` | 2026-11-28 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Stage 6 Bounce 1/5 heal: added 6th verbatim test `WorkoutClusterCentroidReconciliationTest#onWorkoutSportChanged_updatesMajoritySportWithoutHitCountInflationOrCentroidDrift_tstSet139_2` (`6/6`), verified `212/212 PASS` across `28/28` targeted suites (incl. `WorkoutRepositoryStressTest` `1/1`, `0` new Detekt findings). |
| `1.0.77` | 2026-11-28 | Lane 1 Author (`ATT-9807`, `--as agent1`) | `ATT-9807` | Refined and verified `TST-SET-136` (`TST-SET-136.1`, `TST-SET-136.5`, `[Verified]`): added `allTabs_collapseAeTLt1ByDefaultWhenUnset_andAutoExpandOnlyWhenAeTLt1Set_TST_SET_136_1` and `hrTabs_lthrOnlySetWithPmcDisabled_showsPlainLthrAndKeepsAeTLt1Collapsed_TST_SET_136_1` in `PhysiologicalThresholdsCardTest` (`11/11 PASS`), verified 9/9 locale parity in `TranslationParityTest` (`12/12 PASS`), `0` compiler warnings on modified production files, live `emulator-5554` EN & DE verification (`14` PNGs inspected via `read_file`, `CRASH_LOG_LINES=0`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-9807/`. |
| `1.0.78` | 2026-11-28 | Lane 2 Author (`ATT-9808`, `--as agent1`) | `ATT-9808` | Updated `TST-SET-086` (`TST-SET-086.7`, added `TST-SET-086.9`, `[Verified]`): added `SupporterScreenLayoutUiTest` (`2/2`: `supporterScreenBody_enDark_omitsTrophyVaultAndPlacesFreeCoreAbovePlans_TST_SET_086_9`, `supporterScreenBody_deLight_omitsTrophyVaultAndPlacesFreeCoreAbovePlans_TST_SET_086_9`) verifying Trophy Vault absence & layout bounds above plans, updated `SupporterCopyContractTest` (`7/7`) for refined 9-locale title & motivating funding copy, verified `73/73 PASS` across 16 suites (`TranslationParityTest` `12/12`, `SportingJourneyLocalizationContractTest` `2/2`, `SecondaryTabbedHeadersContractTest` `8/8`, `DeadCodeEliminationContractTest` `6/6`), and inspected 6 Robolectric + live `emulator-5554` DE Light & EN Dark top/bottom PNGs via `read_file` (`CRASH_LOGCAT_CLEAN=0`). |
| `1.0.79` | 2026-11-28 | Lane 2 Author (`ATT-9821`, `--as agent1`) | `ATT-9821` | Added and verified `TST-SET-140` (`[Verified]`, `.1`–`.3`, symmetric `REQ-SET-140`) with verbatim `AthleteMmpBenchmarkQueriesTest` (`5/5`) & `AthleteMmpCurveCardTest` (`10/10`) citations (`69/69 PASS` across 9 targeted suites incl. `MmpDensityCalculatorTest` `8/8`, `AthleteProfileTabFlowIsolationTest` `4/4`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `5/5`, `ArchitectureConformanceContractTest` `13/13`; `0` new Kotlin compiler warnings; 6 Robolectric & live `emulator-5554` PNGs visually verified via `read_file`, `LOGCAT_CRASHES: NONE`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9821/`). |
| `1.0.80` | 2026-12-01 | Lane 1 Author (`ATT-9931`, `--as agent1`) | `ATT-9931` | Updated `TST-SET-083` and `TST-SET-084` to `[Planned]` covering external-only `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1` counting, internal smartphone sensor exclusion across pairing/swap/reconciliation/`DeviceManager` clamping, `KeepExternalSensorBottomSheet` single-select `RadioButton` + Rule 73 stacked CTAs, 9-locale zero-emoji copy parity, and `en`/`de`/`pl` stress-locale Compose UI verification (`QuotaDialogsUiTest`). |
| `1.0.81` | 2026-12-01 | Lane 1 Author (`ATT-9931`, `--as agent1`) | `ATT-9931` | Gate 3 (`ATT-9988`) Rev 2 refinement of `TST-SET-084`: added `coVerifyOrder` pre-swap reconciliation ordering check and Free-tier discovery auto-pairing gate tests (`DeviceManagerDiscoveryTest` / `DeviceManagerQuotaClampingTest`). |
| `1.0.82` | 2026-12-01 | Lane 1 Author (`ATT-9931`, `--as agent1`) | `ATT-9931` | Promoted `TST-SET-083` and `TST-SET-084` to `[Verified]` with verbatim passing test method citations across `118/118 PASS` in 21 Tier-1 unit/Compose/contract suites (`SensorQuotaReconciliationManagerTest` `10/10`, `ProFeatureManagerTest` `8/8`, `DeviceDataRepositoryQuotaTest` `2/2`, `DeviceListViewModelQuotaTest` `11/11`, `DeviceManagerQuotaClampingTest` `3/3`, `DeviceManagerDiscoveryTest` `7/7`, `QuotaDialogsUiTest` `5/5`, `SwapOrUpgradeDialogContractTest` `3/3`, `ControlTrackingViewModelQuotaTest` `4/4`, `SupporterTrialUiTest` `4/4`, `TranslationParityTest` `12/12`, plus device-list/architecture/UI contract suites), synced `TST-SET-117` citations, inspected `Rule 8.5` EN/DE/PL `360.dp` + live `emulator-5554` screenshots, and recorded evidence bundle `docs/engineering/test_evidence/tickets/ATT-9931/`. |
| `1.0.83` | 2026-12-02 | Lane 2 Author (`ATT-9858`, `--as agent1`) | `ATT-9858` | Updated `TST-SET-086` (`TST-SET-086.7`, added `TST-SET-086.10`, `[Verified]`) and aligned `TST-SET-085`: added `@Tst("TST-SET-086")` annotations across `SupporterScreenLayoutUiTest` (`5/5`), `SupporterCopyContractTest` (`9/9`), and `SupporterPlanCardHierarchyTest` (`8/8`), verifying unified Option A inline top-header icon geometry across Light/Dark/AMOLED + `de-rDE-w360dp` + `pl` `130%` font scale, 9-locale `"★ "` removal, and 9-locale smartphone + 1 external sensor Free Core copy (`83/83 PASS` across 16 suites + `:app:detekt`, 5 Robolectric + 4 live `emulator-5554` DE Light & EN Dark top/bottom PNGs visually verified via `read_file`, `CRASH_LOGCAT_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9858/`). |
| `1.0.84` | 2026-12-03 | Lane 3 Author (`ATT-10012`, `--as agent1`) | `ATT-10012` | Aligned `TST-SET-138.3` (`[Verified]`): updated `AthleteProfileContractAndLocalizationTest` and `AthleteMmpCurveCardTest` (`fitness_hub_tab_body` < `fitness_hub_tab_mmp` < `fitness_hub_tab_pmc` bounds check) verifying *Power Curve (MMP)* sits at index `1` directly after *Body & Thresholds*. |
| `1.0.85` | 2026-12-03 | Lane 3 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Added `TST-SET-141` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-141`) covering dual-HRM & single-H10 multi-column SQLite patching + SQL quoting + idempotency (`WorkoutSamplesHrBackfillTest`), stop-time & deferred `syncPendingWorkout` parity + dual-HRM tail-dropout `shouldBackfill` + `AccumulatedSensors` (`PolarH10OfflineControllerTest`), composite & per-device `"HRV_* (<H10>)"` recomputation + `CSVFileWriter` export parity (`HrvPostWorkoutRecomputerTest`), and LoC/ABI/cursor/system contracts (`N/A - 0 string changes`). |
| `1.0.86` | 2026-12-03 | Lane 3 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Gate 3 (`ATT-10030`) Rev 1 refinement of `TST-SET-141.1`–`.3`: added explicit coverage for `hasMissingPerDeviceOrRrSamples() == false` on absent RR/H10 columns, exact cell counting/no-op skip + `COALESCE(?, col)` + `!hasRrData` RR omission + distinct-`Set<String>` fallback, multi-H10 disambiguation (`2` in `Devices.db` / `1` in table vs `2` in same table + confirmed non-H10 GATT exclusion), and updating existing `PolarH10OfflineControllerTest` mocks while preserving `buildAnchoredSamples()`. |
| `1.0.87` | 2026-12-03 | Lane 2 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Promoted `TST-SET-141` to `[Verified]` with all `6/6` verbatim `TestClass#testMethod` citations (`310/310 PASS` across `28` targeted Polar/Database/HRV/Contract suites incl. `WorkoutSamplesHrBackfillTest` `5/5`, `PolarH10OfflineControllerTest` `29/29`, `HrvPostWorkoutRecomputerTest` `16/16`, `WorkoutPostProcessingCoordinatorTest` `10/10`, `TryWithResourcesCursorAuditTest` `5/5`, `ArchitectureConformanceContractTest` `14/14`, `0` new warnings, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10007/`). |
| `1.0.88` | 2026-12-04 | Lane 2 Author (`ATT-10052`, `--as agent1`) | `ATT-10052` | Added `TST-SET-142` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-142`) covering fresh `SportType.db` v4 seeding (7 defaults) & `onCreate`/`onUpgrade` `PRAGMA table_info` parity (`SportTypeRealSqliteMigrationTest`), non-destructive v3->v4 / v1->v4 migration with custom IDs `6..7` preservation & case-insensitive localized/English/Strava deduplication (`SportTypeDatabaseUpgradeTest`), Swimming/Registry/Backup/SpeedPriors/Compose parity, and 9/9 locale `TranslationParityTest` + cursor/LoC contracts. |
| `1.0.89` | 2026-12-04 | Lane 2 Author (`ATT-10052`, `--as agent1`) | `ATT-10052` | Gate 3 (`ATT-10063`) Rev 1 refinement of `TST-SET-142.1`–`.3`: added `SqliteSchemaParityContractTest`, `SportTypeDatabaseManagerStravaTest` enum-fallback (`"GravelRide"`/`"Hike"`/unknown zero-NPE), Unicode dedup (`"RANDONNÉE"`/`"WĘDRÓWKA"`), `is_placeholder = 1` non-interference & `IS NULL` handling, inverted/non-finite `resolveSpeedBand()` fallback test, `SportTypeSwimTemplateTest` seeded `"GravelRide"` + non-seeded Strava round-trip (`TST-INT-003`), and 3 Robolectric spy stub updates. |
| `1.0.90` | 2026-12-04 | Lane 2 Author (`ATT-10052`, `--as agent1`) | `ATT-10052` | Promoted `TST-SET-142` to `[Verified]` with all verbatim `TestClass#testMethod` citations (`88/88 PASS` across 16 targeted suites incl. `SportTypeRealSqliteMigrationTest` `6/6`, `SqliteSchemaParityContractTest` `6/6`, `SportTypeDatabaseUpgradeTest` `11/11`, `SportTypeDatabaseManagerStravaTest` `5/5`, `SportTypeSwimTemplateTest` `7/7`, `SportTypesTabsScreenComposeTest` `2/2`, `BackupMigrationCycleTest` `6/6`, `TranslationParityTest` `12/12`, `TryWithResourcesCursorAuditTest` `5/5`, `ArchitectureConformanceContractTest` `14/14`, `:app:detekt` PASS, `:app:pmdMain` `0` findings in `SportTypeDatabaseManager.java`, live `emulator-5554` v3->v4 upgrade + 3 PNGs inspected via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10052/`). |
| `1.0.91` | 2026-12-04 | Lane 3 Author (`ATT-6291`, `--as agent1`) | `ATT-6291` | Updated `TST-SET-085` (added `TST-SET-085.6` real-SQLite `WorkoutSummariesDatabaseManagerPioneerTest` covering `2027-01-31 23:59:59`, `2027-02-01 00:00:00`, empty DB, blank `TIME_START`, and `getEarliestWorkoutYear()`) and `TST-SET-086` (`att_suppoerter_sub`, added `TST-SET-086.11` for pure-JVM `SupporterPurchaseProcessorTest`, Robolectric/MockK `SupporterBillingClientTest` ack/sync/proration/restore/offline-safety, `bronze-monthly`/`bronze-yearly` switching, and 9-locale `supporter_billing_*` `SnackbarHost` parity; `[Planned]`). |
| `1.0.92` | 2026-12-04 | Lane 3 Author (`ATT-6291`, `--as agent1`) | `ATT-6291` | Gate 3 (`ATT-10067`) Rev 1 refinement of `TST-SET-085.6` & `TST-SET-086.11`: added blank-row `getEarliestWorkoutYear()` parity test, cold-start `"supporter_billing_cache"` & untagged paid-tier preservation test, `ITEM_ALREADY_OWNED`/error no-browser-fallback + `pendingLaunchedBasePlanId` cleanup + same-plan guard tests, silent `refreshPurchases()` vs `onPurchasesUpdated`/`PENDING->PURCHASED` event tests, dual `inFlightAckTokens`+`acknowledgedTokens` tests, Debug `hadPlayPurchase` empty-`OK` tests, single-flight dual refresh drain test, lazy `() -> SettingsDataStore` test, and Bronze sibling `"Switch"` + override mismatch guard tests. |
| `1.0.93` | 2026-12-04 | Lane 3 Author (`ATT-6291`, `--as agent1`) | `ATT-6291` | Promoted `TST-SET-085` and `TST-SET-086` to `[Verified]` with verbatim passing test coverage (`121/121 PASS` across 17 suites: `WorkoutSummariesDatabaseManagerPioneerTest` `3/3` [`emptyDatabase_returnsFalseAndNullEarliestYear`, `cutoffBoundary_includesExactCutoffTimestampAndExcludesPostCutoff`, `blankAndWhitespaceTimestamps_neverGrantPioneerOrPoisonEarliestYear`], `SupporterPurchaseProcessorTest` `6/6`, `SupporterBillingClientTest` `11/11`, `SupporterOfferSelectorTest` `6/6`, `ProFeatureManagerTest` `8/8`, `SensorQuotaReconciliationManagerTest` `10/10`, `SupporterPlanCardHierarchyTest` `8/8`, `SupporterCopyContractTest` `9/9`, `SupporterScreenLayoutUiTest` `5/5`, `SupporterTrialUiTest` `5/5`, `SupporterCardsScreenshotTest` `2/2`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `14/14`, plus Garage suites `22/22`; live `emulator-5554` EN & DE top/bottom PNGs visually verified via `read_file`, `CRASH_LOGCAT_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-6291/`). |
| `1.0.94` | 2026-12-04 | Lane 3 Author (`ATT-10008`, `--as agent1`) | `ATT-10008` | Added `TST-SET-143` (`[Planned]`, `.1`–`.4`, linked to preserved `REQ-SET-117` / `REQ-SET-105` / `REQ-EXP-053`) covering O(1) pure-JVM `PolarRawTelemetryReader.probeFile()`, live `.polar_raw.csv.gz` & salvageable `.tmp` preservation + concurrency/degenerate-file guards in `PolarRawTelemetryRecorder.recordOfflineExercise()`, stop-time & deferred `syncPendingWorkout()` parity in `PolarH10OfflineController`, and architecture/ABI contracts (`N/A - 0 string changes`). |
| `1.0.95` | 2026-12-04 | Lane 3 Author (`ATT-10008`, `--as agent1`) | `ATT-10008` | Promoted `TST-SET-143` to `[Verified]` with all `6/6` verbatim `TestClass#testMethod` citations (`289/289 PASS` across `25` targeted Polar/Exporter/Post-Processing/Contract suites incl. `PolarRawTelemetryReaderTest` `9/9`, `PolarRawTelemetryRecorderTest` `17/17`, `PolarH10OfflineControllerTest` `31/31`, `ArchitectureConformanceContractTest` `14/14`, `InterfaceSignatureDriftContractTest` `3/3`, `DetailedDesignParityContractTest` `3/3`, `0` fail/err/skip, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10008/`). |
| `1.0.96` | 2026-12-05 | Lane 1 Author (`ATT-10018`, `--as agent1`) | `ATT-10018` | Updated `TST-SET-086` (`TST-SET-086.12`, `[Verified]`): added exhaustive `(GarageLeague, SupporterTier)` mutual-exclusivity unit test (`SupporterPlanCardHierarchyTest#testMutuallyExclusivePrimaryRecommendationHighlightAcrossAllLeaguesAndTiers`, `9/9`) and 4 behavioral Compose UI tests (`SupporterScreenLayoutUiTest`, `9/9`: Gold/Diamond Fuhrpark promotion suppressing Silver *Empfehlung*/*Recommended*, `NONE` default Silver preservation, `GOLD`/`GOLD` dual suppression), verified `48/48 PASS` across 5 targeted suites (`GarageLeagueDetectorTest` `16/16`, `SupporterCopyContractTest` `9/9`, `SupporterPlanCardHierarchyTest` `9/9`, `SupporterScreenLayoutUiTest` `9/9`, `SupporterTrialUiTest` `5/5`), inspected 3 Robolectric `de-rDE-w360dp` + 4 live `emulator-5554` DE Light & EN Dark top/bottom PNGs via `read_file` (`CRASH_LOGCAT_COUNT=0`), and wrote evidence bundle `docs/engineering/test_evidence/tickets/ATT-10018/`. |
| `1.0.97` | 2026-12-05 | Lane 3 Author (`ATT-10037`, `--as agent1`) | `ATT-10037` | Updated `TST-SET-140.2` (`[Verified]`): added `AthleteMmpCurveCardTest#athleteProfileContent_horizontalSwipeOnMmpCanvasSlidesHorizontalPager_TST_SET_140_2`, `AthleteMmpCurveCardTest#athleteProfileContent_mmpCanvasTapTogglesAndLongPressDragScrubsWithoutPaging_TST_SET_140_2`, and `AthleteMmpMathTest#resolveNextTapDuration_selectsNewDurationAndTogglesOffOnRepeatTap_TST_SET_140_2`, verified `68/68 PASS` across 9 targeted MMP/AthleteProfile suites + `:app:detekt` `0` findings + `0` new Kotlin warnings, live `emulator-5554` `de` + `en` tap/repeat-tap-toggle/swipe-left/swipe-right verified (`CRASH_COUNT=0`, 3 PNGs inspected via `read_file`), and generated evidence bundle `docs/engineering/test_evidence/tickets/ATT-10037/`. |
| `1.0.98` | 2026-12-07 | Lane 1 Author (`ATT-10167`, `--as agent1`) | `ATT-10167` | Added `TST-PRI-007` (`[Planned]`, `.1`–`.2`, linked to `REQ-PRI-008`) for `privacy.md` completeness/Limited Use/V5.0.0 integration contract and 9-locale `url_privacy` `master` XML DOM verification (`PrivacyPolicyAndUrlContractTest`); updated `TST-SET-100` (`[Planned]`, `.2`, added `.4`–`.5`) for 12 Health Connect manifest permissions, non-overlapping manifest aliases, cold/warm `MainActivityWithNavigation` intent routing, Robolectric `createComposeRule()` `HealthConnectRationaleSheet` tests (`en` + `de`), 9-locale `strings_health_connect.xml` parity, and `emulator-5554` verification. |
| `1.0.99` | 2026-12-07 | Lane 1 Author (`ATT-10167`, `--as agent1`) | `ATT-10167` | Promoted `TST-PRI-007` and `TST-SET-100` to `[Verified]` with verbatim method citations (`61/61 PASS` across 7 targeted suites incl. `PrivacyPolicyAndUrlContractTest` `3/3`, `HealthConnectAvailabilityTest` `4/4`, `MainActivityIntentLifecycleTest` `14/14`, `HealthConnectRationaleSheetTest` `4/4` `createComposeRule()`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `14/14`, `ManifestAndBuildConfigContractTest` `10/10`, `0` fail/err/skip), live `emulator-5554` EN + DE rationale verification (`CRASH_LOGCAT_COUNT=0`, 2 PNGs visually verified via `read_file`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-10167/`. |
| `1.0.100` | 2026-12-08 | Lane 2 Author (`ATT-10324`, `--as agent1`) | `ATT-10324` | Updated `TST-SET-100` (`[Planned]`, extended `.5`, added `.6`) with behavioral `createComposeRule()` verification of the in-app `HealthConnectSettingsDialog` rationale trigger (available & unavailable states, round-trip open/dismiss preserving host & unsaved state, 9-locale `360.dp`/`1.3x` overflow checks via `StressLocaleComposeTestHelper`) and live `emulator-5554` EN + DE drawer-to-rationale verification. |
| `1.0.101` | 2026-12-08 | Lane 2 Author (`ATT-10324`, `--as agent1`) | `ATT-10324` | Promoted `TST-SET-100` to `[Verified]` with verbatim method citations (`59/59 PASS` across 8 targeted suites incl. `HealthConnectSettingsDialogTest` `6/6` `createComposeRule()` across all 9 locales at `360.dp`/`1.3x`, `HealthConnectRationaleSheetTest` `4/4`, `HealthConnectAvailabilityTest` `4/4`, `HealthConnectHrvImporterTest` `8/8`, `HealthConnectRecordMapperTest` `10/10`, `HealthConnectSyncTest` `8/8`, `HealthConnectWorkoutSyncWorkerTest` `7/7`, `TranslationParityTest` `12/12`, `:app:detekt` `0` unbaselined issues), live `emulator-5554` EN + DE drawer-to-rationale round-trip (`CRASH_LOGCAT_COUNT=0`, 4 PNGs visually inspected via `read_file`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-10324/`. |
| `1.0.102` | 2026-12-08 | Lane 1 Author (`ATT-10326`, `--as agent1`) | `ATT-10326` | Refined and verified `TST-SET-077` (`[Verified]`): `TuningPreferencesDataStoreClusterTest#knownLocationsMinStarts_persistsClampsAndResetsToDefault` (`5/5`), `ClusterTuningContractTest` (`11/11`), `ClusterTuningUiBehaviorTest#clusterTuningSection_knownLocationsMinStartsSliderUpdatesIntegerThreshold` (`2/2` `createComposeRule()`), `TranslationParityTest` (`12/12`), `:app:detekt` `0` issues, live `emulator-5554` DE & EN PNGs inspected via `read_file` (`CRASH_LOGCAT_COUNT=0`), evidence bundle `docs/engineering/test_evidence/tickets/ATT-10326/`. |
| `1.0.103` | 2026-12-08 | Lane 2 Author (`ATT-10080`, `--as agent1`) | `ATT-10080` | Added `TST-SET-144` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-143`) covering `SportType.db` `v5 -> v6` migration & `onCreate`/`onUpgrade` parity, `SportTypesRepository` CRUD & `osmRenderTheme` preservation, `ExportSportMapper`/`GCFileWriter` 3-tier override & indoor precedence, behavioral Compose UI (`EditSportTypeDialogComposeTest`, `SportTypesTabsScreenComposeTest`) across `en`/`de`/`pl` `360.dp`/`1.3x`, and 9/9 `strings_export.xml` & architecture contracts. |
| `1.0.104` | 2026-12-08 | Lane 2 Author (`ATT-10080`, `--as agent1`) | `ATT-10080` | Gate 3 (`ATT-10331`) Rev 1 refinement of `TST-SET-144.1`/`.3`: added `v1 -> v4` / `v3 -> v6` non-crash migration ordering & `BSportType`-guarded `_id = 5L` / `RUN` Hike backfill assertions, plus chevron + compact clear `~240.dp` width & indoor-name `supportingText` preview assertions. |
| `1.0.105` | 2026-12-08 | Lane 2 Author (`ATT-10080`, `--as agent1`) | `ATT-10080` | Promoted `TST-SET-144` (`.1`–`.4`) to `[Verified]` with verbatim `TestClass#testMethod` citations (`101/101 PASS` across 20 targeted unit/Compose/contract suites + `:app:detekt` `0` issues), live `emulator-5554` EN + DE verification (`CRASH_LOGCAT_COUNT=0`, 4 PNGs inspected via `read_file`), and machine-generated evidence bundle `docs/engineering/test_evidence/tickets/ATT-10080/`. |
| `1.0.106` | 2026-12-09 | Lane 2 Author (`ATT-10113`, `--as agent1`) | `ATT-10113` | Added `TST-SET-145` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-144`) covering `PolarOnlineStreamingBridge` dynamic-sensor/RR concurrency races (`G-02`), `PolarOfflineGattCoordinator` alias-aware ACC mutex + atomic alias merges + per-listener multiplexer exception isolation (`G-03`), barrier-tested `acquirePolarApi`/`releasePolarApi` atomicity (`CON-07`), and paired-only `findEnabledPolarDevice()` exclusion (`G-17`, `N/A - 0 string changes`). |
| `1.0.107` | 2026-12-09 | Lane 2 Author (`ATT-10113`, `--as agent1`) | `ATT-10113` | Gate 3 (`ATT-10337`) Rev 1 refinement of `TST-SET-145.1`/`.3`: added 4-sensor `HRV_*` ghost-sensor exclusion assertions (clean & artifact PPI/RR racing `unregisterSensors()`/`onDisconnect()`) and fatal JVM `Error` propagation check in `acquirePolarApi()` leaving `sharedApi == null` / `activeLeaseCount == 0`. |
| `1.0.108` | 2026-12-09 | Lane 2 Author (`ATT-10113`, `--as agent1`) | `ATT-10113` | Promoted `TST-SET-145` (`.1`–`.4`) to `[Verified]` with all `6/6` verbatim `TestClass#testMethod` citations (`289/289 PASS` across 24 targeted Polar & Contract suites + `:app:detekt` `0` issues + `:app:assembleDebug` PASS, `0` compiler warnings on modified production files, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10113/`). |
| `1.0.109` | 2026-12-09 | Lane 2 Author (`ATT-10295`, `--as agent1`) | `ATT-10295` | Added `TST-SET-146` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-145`) covering GYRO-absent-only `H10` fallback & energy gate, multi-cycle `R(2T)` periodicity & cold-start confirmation across `50–105 spm` + `1.0–3.5` cycle stationary arm gestures, bounded `MAX_ACF_HOLD_MISSES = 2` fidget drop + watch-glance bridging + phantom stride suppression, and conditional `2026-12-07_173436.polar_raw.csv.gz` full-session replay regression (`N/A - 0 string changes`). |
| `1.0.110` | 2026-12-09 | Lane 2 Author (`ATT-10295`, `--as agent1`) | `ATT-10295` | Gate 3 (`ATT-10343`) Rev 1 refinement of `TST-SET-146.1`/`.2`: added stationary ACC tap (`>= 100 mG`) under active quiet GYRO stride-leak assertions, mid-run `GYRO`-dropout (`> 1.5 s`) live-ACC fallback tracking assertions, and aligned transient gesture bounds to `1.0–2.5` cyc @ `60 spm` & `1.0–3.0` cyc @ `96 spm` across `40–120 deg/s`. |
| `1.0.111` | 2026-12-09 | Lane 2 Author (`ATT-10295`, `--as agent1`) | `ATT-10295` | Promoted `TST-SET-146` (`.1`–`.4`) to `[Verified]` with all `4/4` verbatim `PolarLiveRunningCadenceEstimatorTest` method citations (`111/111 PASS` across 6 targeted JVM/Contract suites + `:app:detekt` `0` issues, `0` compiler warnings on modified files, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10295/`). |
| `1.0.112` | 2026-12-09 | Lane 3 Author (`ATT-10115`, `--as agent1`) | `ATT-10115` | Added `TST-SET-147` (`[Planned]`, `.1`–`.5`, strictly symmetric `REQ-SET-147`) covering off-Main SQLite + atomic `_allDevices.update` + `deleteDevice`/`deleteSportType` guards, dedicated `HandlerThread` IMU dispatch/teardown, lock-free raw telemetry stop + atomic rename + `CancellationException` rethrow, `DevicesDatabaseManager` cursor safety + real-SQLite `v3 -> v18` schema parity + `SportType` placeholder/null guards, and §2.5 encapsulation + N+1 batch hydration + `banalservice/` -> `ui/` decoupling (`N/A - 0 string changes`). |
| `1.0.113` | 2026-12-09 | Lane 3 Author (`ATT-10115`, `--as agent1`) | `ATT-10115` | Gate 3 (`ATT-10347`) Rev 1 refinement of `TST-SET-147.1`–`.5`: added full `DeviceManager` off-Main DB paths + `BANALService` selection generation guard + `CyclingPowerMetricsDevice` 4-point baseline race tests, same-file drain barrier & `ATT-10008` offline-overwrite protection tests, `SmartBrakeLightDetector` null-sensor/non-joining lock check, `COALESCE(is_placeholder, 0) = 0`, `notifyEquipmentLinksChanged(null)`, and moved layering checks into `ArchitectureConformanceContractTest` (preserving `SourceTextReadingAuditContractTest` `23/23` cap). |
| `1.0.114` | 2026-12-09 | Lane 3 Author (`ATT-10115`, `--as agent1`) | `ATT-10115` | Promoted `TST-SET-147` (`.1`–`.5`) to `[Verified]` with verbatim test evidence (`233/233` PASS across 30 targeted suites; evidence bundle at `docs/engineering/test_evidence/tickets/ATT-10115/`). |
| `1.0.115` | 2026-12-10 | Lane 2 Author (`ATT-10386`, `--as agent1`) | `ATT-10386` | Refined `TST-SET-118` (`TST-SET-118.2`, `[Implemented]`, linked to `REQ-SET-116`): added walking `< 130.0 spm` Polar H10 VO suppression verification (with & without `externalCadenceStepsPerMin`, exact `129.9` vs `130.0 spm` boundary, single-null non-spam emission, clean post-walk 6-step rolling window recovery, standstill/running invariance; `N/A - 0 string changes`). |
| `1.0.116` | 2026-12-10 | Lane 2 Author (`ATT-10386`, `--as agent1`) | `ATT-10386` | Promoted `TST-SET-118` (`TST-SET-118.2`) to `[Verified]` with verbatim `PolarH10RunningDynamicsEstimatorTest#*` citations (`111/111 PASS` across 6 targeted Polar/Contract suites, `:app:detekt` `0` issues, `:app:assembleDebug` PASS, `0` new Kotlin warnings, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10386/`). |
| `1.0.117` | 2026-12-10 | Lane 3 Author (`ATT-10382`, `--as agent1`) | `ATT-10382` | Refined `TST-SET-121` (`[Planned]`, added `TST-SET-121.5`–`.7`, symmetric `REQ-SET-119.4`): added typed controller failure classification tests (`SENSOR_UNREACHABLE`, `TRANSFER_TIMEOUT`, `PROTOCOL_ERROR`, `NO_RECORDING_FOUND`, `UNKNOWN`), coordinator/banner truthful copy & stop-time honesty verification, 9-locale `TranslationParityTest`, `PolarVeritySenseOfflineController.kt <= 1,500` LoC check, and Light/Dark + `de` stress-locale `Rule 8.5` visual verification. |
| `1.0.118` | 2026-12-10 | Lane 3 Author (`ATT-10382`, `--as agent1`) | `ATT-10382` | Promoted `TST-SET-121` (`TST-SET-121.5`–`.7`) to `[Verified]` with verbatim passing test citations (`119/119 PASS` across 7 targeted suites incl. `PolarH10OfflineControllerTest` `33/33`, `PolarVeritySenseOfflineControllerTest` `34/34`, `PolarRetrySyncCoordinatorTest` `6/6`, `PolarH10RetrySyncBannerTest` `13/13`, `EditWorkoutPolarRetrySyncUiTest` `6/6`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `15/15`; EN & DE `360.dp` Light/Dark PNGs inspected via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10382/`). |
| `1.0.119` | 2026-12-10 | Lane 3 Author (`ATT-10382`, `--as agent1`) | `ATT-10382` | Stage 6 Bounce 1/5 heal: added Verity Sense stop-time failure recording + foreign `TimeoutCancellationException` handling, listing PFTP error classification (`PROTOCOL_ERROR` vs `NO_RECORDING_FOUND`), `PolarRetrySyncCoordinator` `MAX_STATE_ENTRIES = 64` bounded eviction test, and `appContext` capture in `PolarPendingRetrySyncSection` (`122/122` targeted Tier-1 PASS). |
| `1.0.120` | 2026-12-10 | Lane 2 Author (`ATT-10359`, `--as agent1`) | `ATT-10359` | Added `TST-SET-149` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-149`) covering 3D synthetic asymmetric L/R & SO(3) orientation invariance, SNR/walk/standstill/gap suppression + conditional archived `2026-12-07_173436.polar_raw.csv.gz` full-session replay, dynamic `PolarOnlineStreamingBridge` registration/teardown/bounded-heap verification, and H10-only `HrmSensorCapabilityHelper`/`DeviceType`/`SensorSourceDialog` gating & contracts (`N/A - 0 string changes`). |
| `1.0.121` | 2026-12-10 | Lane 1 Author (`ATT-10359`, `--as agent1`) | `ATT-10359` | Promoted `TST-SET-149` (`.1`–`.4`) to `[Verified]` with verbatim passing citations (`139/139 PASS` across 10 targeted Tier-1 & contract suites incl. `PolarH10RunningDynamicsEstimatorTest` `12/12`, `PolarOnlineStreamingBridgeTest` `82/82`, `PolarDualImuBoundedHeapStressTest` `1/1`, `HrmSensorCapabilityHelperTest` `5/5`, `DeviceTypeSensorMappingTest` `5/5`, `RunningDynamicsFormattersAndMathTest` `5/5`, `SensorSourceDialogPriorityTest` `8/8`, `ArchitectureConformanceContractTest` `15/15`, `DetailedDesignParityContractTest` `3/3`, `InterfaceSignatureDriftContractTest` `3/3`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10359/`). |
| `1.0.122` | 2026-12-10 | Lane 1 Author (`ATT-10359`, `--as agent1`) | `ATT-10359` | Stage 6 Bounce 1/5 heal: wired `resetCadenceEstimators()` inside `PolarOnlineStreamingBridge.onAccumulatorsReset()`, switched `PolarH10RunningDynamicsEstimator.reset()` to symmetrical `suppressVo()`/`suppressGct()`/`balanceTracker.suppress()`, cleared stale pre-unlock step state via `clearPrevStep()` on sagittal/cross-norm unlocks in `PolarH10GroundContactBalanceTracker` (`228/230` LoC), and added 2 targeted regression tests (`141/141 PASS` across 10 targeted Tier-1 & contract suites). |
| `1.0.123` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Added `TST-SET-148` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-148`) covering offline-yield PMD (`ACC`/`GYRO`/`PPI`) quiescence + demand-gated resume, decoupled `>= 120 s` H10 `fetchExercise()` budget + post-yield SQLite/HRV/export execution, bounded `Error: 303` / stalled-link disconnect-reconnect recovery + post-commit `removeExercise()`, and wrapped `TimeoutCancellationException` + zero-gap fast path parity (`N/A - 0 string changes`). |
| `1.0.124` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Gate 3 (`ATT-10418`) Rev 2 refinement of `TST-SET-148.1`/`.2`/`.4`: added `activeSlotsStopped`-only `stopStreaming()` deadlock check, lost-resume mid-`resolveAccSetting()` race check, `forceStopFirmwarePpi` mid-yield check, rising-demand hook & `TST-SET-124.2` alignment, `PFTP_CLEANUP_TIMEOUT_MS >= 25_000L` (`30_000L`) + Phase 3a settle + empty-`hrSamples` Phase `2 -> 3a -> 3b` checks, and `PolarOnlineStreamingBridge.kt <= 1,490` LoC ceiling. |
| `1.0.125` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Promoted `TST-SET-148` (`.1`–`.4`) to `[Verified]` with verbatim passing test method citations (`700/700 PASS` across 77 `auto_gate.py` Android suites + `25/25` Python tests; `:app:detekt` `0` issues; `0` production warnings; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10383/`). |
| `1.0.126` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Stage 6 Bounce 1/5 heal & rebase onto `ATT-10359`: added 3 regression unit tests covering yield-exit `stopStreaming()` in `PolarPmdStreamCoordinator.collectPmdWithAlreadyInStateRecovery()`, wrapped parent `CancellationException` propagation in `cleanupCommittedExercisesOnStrap()`, and cold non-bridge Aftermath Phase 3a `pendingConnectionTimeoutMs` vs stop-time `5 s` cap. |
| `1.0.127` | 2026-12-11 | Lane 3 Author (`ATT-10431`, `--as agent1`) | `ATT-10431` | Aligned `TST-SET-138.3` (`[Verified]`): updated `AthleteMmpCurveCardTest` behavioral tab-order and swipe assertions to match daily-workflow order `[PMC, HRV, Wellness, Body, MMP, Cardio-Power]` with `fitness_hub_tab_mmp` directly after `fitness_hub_tab_body`. |
| `1.0.128` | 2026-12-11 | Lane 3 Author (`ATT-10212`, `--as agent1`) | `ATT-10212` | Added `TST-SET-150` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-150`) covering cold-start Pro/Pioneer hydration gating, off-Main `SensorQuotaReconciliationManager` dispatch + safe `Context` + Pro-safe dismiss guard, `ProFeatureManager`/`GarageLeagueDetector` `ioDispatcher` + cancellation/hydration hygiene, and `SupporterBillingClient` `CoroutineExceptionHandler` + `runCatchingCancellable` + `PENDING` `pendingLaunchedBasePlanId` preservation (`N/A - 0 string changes`). |
| `1.0.129` | 2026-12-11 | Lane 3 Author (`ATT-10212`, `--as agent1`) | `ATT-10212` | Gate 3 (`ATT-10456`) Rev 1 alignment of `TST-SET-150.1`/`.2`: added atomic single-flow `hydratedEffectiveTier` (`_pioneerCheckState`), in-app Pro activation sheet clearing, `reconciliationMutex` concurrent serialization with in-lock dismiss read, and symmetric Pro-safe confirm/dismiss verification. |
| `1.0.130` | 2026-12-11 | Lane 2 Author (`ATT-10212`, `--as agent1`) | `ATT-10212` | Promoted `TST-SET-150` (`.1`–`.4`) to `[Verified]` with verbatim passing `TestClass#testMethod` citations (`112/112 PASS` across 11 targeted JVM/Contract suites; live `emulator-5554` cold-start/resume/All Sensors verification + `read_file` PNG inspection; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10212/`). |
| `1.0.131` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Added `TST-SET-151` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-151`) covering Gradle `distribution` flavors + AGP 9 compatibility aliases, side-by-side `playDebug` + `opensourceDebug` emulator co-installation, `ProFeatureManager`/`GarageLeagueDetector` `OPEN_SOURCE` entitlement, and `SupporterBillingClient`/`SupporterOfferSelector` no-op & trial suppression. |
| `1.0.132` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Gate 3 (`ATT-10527`) Rev 2 alignment on `TST-SET-151.1`/`.3`: added Robolectric-safe `testDebugUnitTest`/`finalizedBy`/`lintVitalOpensourceRelease` verification and `SupporterPurchaseProcessorTest` `isPaidPersisted` `OPEN_SOURCE` exclusion. |
| `1.0.133` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Promoted `TST-SET-151` (`.1`–`.4`) to `[Verified]` with verbatim passing `TestClass#testMethod` citations (`333/333 PASS` on `:app:testDebugUnitTest`, `79/79 PASS` on `:app:testOpensourceDebugUnitTest`, `:app:detekt` `0` findings, side-by-side live `emulator-5554` verification `CRASH_LOGCAT_COUNT=0`). |
| `1.0.134` | 2026-12-14 | Lane 1 Author (`ATT-10486`, `--as agent1`) | `ATT-10486` | Added `TST-SET-152` (`[Planned]`, `.1`–`.4`, strictly symmetric `REQ-SET-152`) covering DataStore defaults/reset, Expert Settings accordion + `(i)` info sheet + design guidelines, 4-surface reactive display gating, 9-locale parity, `en`/`de` `360.dp`/`1.3x` screenshots, and live `emulator-5554` smoke verification. |
| `1.0.135` | 2026-12-14 | Lane 1 Author (`ATT-10486`, `--as agent1`) | `ATT-10486` | Promoted `TST-SET-152` (`.1`–`.4`) to `[Verified]` with all verbatim `RunningDynamicsSettingsAndGatingTest#*` citations (`127/127 PASS` across 15 targeted suites + `:app:assembleDebug` PASS, 3 Robolectric `en`/`de` `360.dp`/`1.3x` Light/Dark + 2 live `emulator-5554` PNGs visually verified via `read_file`, `CRASHES_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10486/`). |
| `1.0.136` | 2026-12-15 | Lane 2 Author (`ATT-10496`, `--as agent1`) | `ATT-10496` | Extended and verified `TST-LOC-003.3` (`[Verified]`, linked to preserved `REQ-LOC-003`) with `PeriodsScreenLocaleSwitchTest` (`5/5 PASS`) proving retained `PeriodsViewModel` runtime locale switch (`de -> pl -> ja`) and `de`/`pl`/`ja` stress-locale single-line tab rendering (`40/40 PASS` across 7 targeted suites, `Rule 8.5` PNGs `periods_screen_pl.png` & `periods_screen_de_360dp_1_3x.png` verified via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10496/`). |
| `1.0.137` | 2026-12-15 | Lane 3 Author (`ATT-10539`, `--as agent1`) | `ATT-10539` | Refined `TST-SET-080` (`[Planned]`, `.4`/`.7`): replaced accordion contract with behavioral `AutoPauseTabsScreenUiTest` (`createComposeRule()` + `StressLocaleComposeTestHelper`) verifying direct 3-slider visibility when enabled, hidden sliders when disabled, aligned `edgePadding = 0.dp` single-line 3-sport tab row at `360.dp`, dead formatter/string removal, and `Rule 8.5` Light/Dark/DE visual PNG & emulator checks. |
| `1.0.138` | 2026-12-16 | Lane 3 Author (`ATT-10539`, `--as agent1`) | `ATT-10539` | Promoted `TST-SET-080` (`.1`–`.7`) to `[Verified]` with verbatim `AutoPauseTabsScreenUiTest` citations (`49/49 PASS` across 7 targeted suites + `:app:assemblePlayDebug` PASS, 4 Robolectric + 2 live `emulator-5554` PNGs visually verified via `read_file`, `CRASHES_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10539/`). |
| `1.0.139` | 2026-12-16 | Lane 3 Author (`ATT-10564`, `--as agent1`) | `ATT-10564` | Updated and verified `TST-SET-086` (`TST-SET-086.7`, `[Verified]`) for PO Option 2 (`ATT-10246`): verified 9-locale `supporter_core_invariant_body`, 9-locale `docs/store_presence/*.md`, and `docs/guide/{en,de}/09-export-cloud-sync.md` factual present-tense Free Core wording plus 9-locale zero-permanence assertions (`SupporterCopyContractTest` `11/11`, `SupporterScreenLayoutUiTest` `17/17`, `PlayStoreListingContractTest` `10/10`, `TranslationParityTest` `12/12` — `50/50 PASS`; `pioneer_thank_you_body` preserved; Robolectric PNGs visually inspected; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10564/`). |
| `1.0.140` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Refined `TST-SET-136` (`[Planned]`, `TST-SET-136.2`, symmetric with `REQ-SET-136` `v1.0.136`): added `ZoneValidator` `< 2500 W` / `MIN_KARVONEN_RESERVE = 20` invariants and `ZoneNumberParser` / `LocaleNumberParser` thousands-grouping + rounding tests. |
| `1.0.141` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Promoted `TST-SET-136` to `[Verified]` (`ZoneNumberParserTest` `5/5`, `LocaleNumberParserTest` `3/3`, `ZoneValidatorTest` `15/15`, `ZoneCalculationMathTest` `17/17`, `PhysiologicalThresholdsCardTest` `11/11` within `200/200` Tier-1 PASS; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10229/`). |
| `1.0.142` | 2026-12-18 | Lane 2 Author (`ATT-10684`, `--as agent1`) | `ATT-10684` | Refined `TST-SET-086` (`[Planned]`, added `TST-SET-086.13`, symmetric with `REQ-SET-086.10` `v1.0.139`): pure-JVM `obfuscatedAccountId` UUID v4 / PII / `<= 64`-char validation, `BillingFlowParams.Builder` paired `setObfuscatedAccountId` + `setObfuscatedProfileId("plan:<basePlanId>")` assertions, persistence across calls/restarts/`clearActivePreservingHistory`, off-Main persistence, `isOpenSourceBuild` no-op, and reinstall restore decoupling (`N/A - 0 string changes`). |
| `1.0.143` | 2026-12-18 | Lane 2 Author (`ATT-10684`, `--as agent1`) | `ATT-10684` | Promoted `TST-SET-086` (`TST-SET-086.13`) to `[Verified]` (`99/99 PASS` across 8 targeted monetization & contract suites incl. `SupporterBillingClientTest` `20/20` & `SupporterPurchaseProcessorTest` `9/9`, `:app:detekt` `0` issues, `:app:assemblePlayDebug` PASS, live `emulator-5554` smoke verification `CRASH_LOGCAT_COUNT=0` + persisted UUID v4 across cold restarts; SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10684/`). |
| `1.0.144` | 2026-12-20 | Lane 3 Author (`ATT-10778`, `--as agent1`) | `ATT-10778` | Refined `TST-SET-021` (`[Planned]`, symmetric `REQ-SET-030`) and `TST-SET-056` (`[Planned]`, symmetric `REQ-SET-064`) for multi-sport equipment x cluster intersection, explicit/single-sport/disjoint vetoes, 3-tier `EditWorkoutViewModel.updateSuggestedSportTypeNames()` dropdown rules, and post-processing/cluster refresh triggers (`N/A - 0 string changes`). |
| `1.0.145` | 2026-12-20 | Lane 3 Author (`ATT-10778`, `--as agent1`) | `ATT-10778` | Promoted `TST-SET-021` and `TST-SET-056` to `[Verified]` with verbatim passing `TestClass#method` citations (`150/150 PASS` across 12 targeted Tier-1 suites via `--verify-warm`, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10778/`). |
| `1.0.146` | 2026-12-20 | Lane 3 Author (`ATT-10632`, `--as agent1`) | `ATT-10632` | Updated `[Verified]` `TST-SET-080` (`TST-SET-080.4`/`.7`): added `AutoPauseTabsScreenContractTest#testAutoPauseRedundantTopSubtitleString_isRemovedAcrossAllLocales` (9/9 locales) and `AutoPauseTabsScreenUiTest#sportTabContent_omitsRedundantTopSubtitle_andStartsCardCleanlyBelowTabRow` (`16.dp` top spacing directly below tab row across Bike/Running/Other); verified `35/35 PASS` across 6 targeted suites + 4 Robolectric `de`/`en` Light/Dark PNGs visually verified via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10632/`. |
| `1.0.147` | 2026-12-21 | Interactive Fix (`ATT-10813`) | `ATT-10813` | Extended `[Verified]` `TST-PRI-007` (`TST-PRI-007.3`, symmetric with `REQ-PRI-008.5` `v1.0.144`): added `PrivacyPolicyAndUrlContractTest#privacyMd_disclosesDataRetentionAndDeletionProcess_tstPri007_3` (`4/4 PASS`) verifying Play Store User Data retention/deletion disclosures in `privacy.md`. |
| `1.0.148` | 2026-12-21 | Lane 1 Author (`ATT-10826`, `--as agent1`) | `ATT-10826` | Updated and promoted `TST-SET-085` (`[Verified]`, added `TST-SET-085.7`, symmetric with `REQ-SET-085` `v1.0.145`): deterministic clock-injected `ProFeatureManagerTest` (`18/18`), `WorkoutSummariesDatabaseManagerPioneerTest` (`4/4`), `SupporterScreenLayoutUiTest` (`19/19`), `SupporterTrialUiTest` (`5/5`), `SupporterOfferSelectorTest` (`7/7`), `SupporterPlanCardHierarchyTest` (`9/9`), `SupporterCopyContractTest` (`11/11`), `SensorQuotaReconciliationManagerTest` (`14/14`), and `PreferenceSingletonsLifecycleTest` (`6/6`) — `93/93 PASS` covering all 6 scenarios `(a)-(f)`, cold-start no-`FREE`-flash, `WorkoutRepository` persistence trigger, plain `"Pioneer"` banner (`pioneerSinceYear == null`), trial-badge suppression, `SupporterScreen` / `ATrainingTrackerApp` / `DevicesTabbedScreen` alignment, and Robolectric `de` Light `360dp` visual screenshot (`N/A - 0 string changes`). |
| `1.0.149` | 2026-12-22 | Lane 2 Author (`ATT-10823`, `--as agent1`) | `ATT-10823` | Updated `TST-SET-086` (`TST-SET-086.11`, `[Planned]`, symmetric with `REQ-SET-086.9` `v1.0.146`): assert `WITHOUT_PRORATION` (`3`) and explicitly guard against `WITH_TIME_PRORATION` (`1`) in `SupporterPurchaseProcessorTest` and `SupporterBillingClientTest` for both same-subscription (`att_suppoerter_sub`) upgrades and downgrades/cadence switches (`N/A - 0 string changes`). |
| `1.0.150` | 2026-12-22 | Lane 2 Author (`ATT-10823`, `--as agent1`) | `ATT-10823` | Promoted `TST-SET-086` (`TST-SET-086.11`) to `[Verified]` with verbatim `TestClass#testMethod` citations (`SupporterBillingClientTest` `21/21`, `SupporterPurchaseProcessorTest` `9/9` Play + `9/9` Opensource, `OpensourceFlavorIsolationTest` `6/6`; `N/A - 0 string changes`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10823/`). |
| `1.0.151` | 2026-12-22 | Lane 2 Author (`ATT-10636`, `--as agent1`) | `ATT-10636` | Refined `TST-PRI-002` (`[Planned]`, added `TST-PRI-002.6`, symmetric `REQ-PRI-003.3`) and `TST-PRI-006` (`[Planned]`, added `TST-PRI-006.8`–`.10`, symmetric `REQ-PRI-007.13`–`.17`): `resolveNextReliabilityStep` matrix, guided in-app `PermissionRationaleSheet` flow on `"Aktivieren"`, guided permanently-denied App-Info fallback, `PermissionOnboardingSheet` deduplication + `"Allow all the time"` guidance, 9-locale `strings_permissions.xml` parity, and `Rule 8.5` Light/Dark `de`/`en` visual inspection. |
| `1.0.152` | 2026-12-22 | Lane 3 Author (`ATT-10636`, `--as agent1`) | `ATT-10636` | Promoted `TST-PRI-002` (`TST-PRI-002.6`) and `TST-PRI-006` (`TST-PRI-006.8`–`.10`) to `[Verified]` with verbatim passing `TestClass#method` citations (`80/80 PASS` across 8 targeted suites incl. `BackgroundReliabilityPromptTest` `20/20`, `OnboardingStepDedupTest` `10/10` with Bounce 1/5 `ON_RESUME` Fine-grant & `>= 500 ms` permanent-denial parity tests, `PermissionOnboardingSheetContractTest` `4/4`, `TranslationParityTest` `12/12`, `TrackingDesignGuidelineComplianceUiTest` `11/11`; 4 `Rule 8.5` `de`/`en` Light/Dark PNGs visually verified via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10636/`). |
| `1.0.153` | 2026-12-22 | Lane 1 Author (`ATT-10860`, `--as agent1`) | `ATT-10860` | Added `TST-SET-153` (`[Planned]`, `.1`–`.6`, strictly symmetric with `REQ-SET-153`) and updated `TST-SET-100` (`TST-SET-100.2`) & `TST-PRI-007` (`TST-PRI-007.1`) to `[Planned]` (`12 -> 15` Health Connect manifest & `privacy.md` permissions) covering Morning Check export toggle/9-locale Compose UI, HRV/RHR/Sleep mapping, partial-permission & error resilience, deterministic `clientRecordId` + monotonic `clientRecordVersion` upserts, bidirectional echo-loop suppression, and live `emulator-5554` EN+DE visual verification. |
| `1.0.154` | 2026-12-22 | Lane 1 Author (`ATT-10860`, `--as agent1`) | `ATT-10860` | Promoted `TST-SET-153` (`.1`–`.6`), `TST-SET-100` (`.2`), and `TST-PRI-007` (`.1`) to `[Verified]` with verbatim passing `TestClass#method` citations (`134/134 PASS` across 17 targeted suites + `:app:detekt` `0` issues, EN Dark + DE Light `Rule 8.5` PNGs visually verified via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10860/`). |
| `1.0.155` | 2026-12-22 | Lane 2 Author (`ATT-10858`, `--as agent1`) | `ATT-10858` | Added `TST-SET-154` (`[Planned]`, `.1`–`.4`, strictly symmetric with `REQ-SET-154`) covering Verity Sense fresh-connection `FEATURE_POLAR_OFFLINE_RECORDING`-only sync, dynamic pool-swim PFTP fallback, callback-driven `isFeatureReadyAcrossAliases()` re-check, and Robolectric SQLite `<= 5 s`/`<= 5`-row BLE startup grace vs. genuine HR dropout boundaries (`N/A - 0 string changes`). |
| `1.0.156` | 2026-12-22 | Lane 2 Author (`ATT-10858`, `--as agent1`) | `ATT-10858` | Promoted `TST-SET-154` (`.1`–`.4`) to `[Verified]` with verbatim passing `TestClass#testMethod` citations (`134/134 PASS` across 8 targeted Polar/SQLite/contract suites + `:app:detekt` `0` issues; `N/A - 0 string changes`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10858/`). |
| `1.0.157` | 2026-12-24 | Lane 1 Author (`ATT-10841`, `--as agent1`) | `ATT-10841` | Refined `TST-SET-085` (`[Planned]`, added `TST-SET-085.8`, symmetric with `REQ-SET-085.12` `v1.0.154`): verify Frame-0 `hydratedIsPermanentPioneer == null`, pre-cutoff 0-workout `false` vs. workout-backed `true`, `FORCE_FREE`/`FORCE_PIONEER` override behavior, `PioneerStatusBanner` conditional `pioneer_pre_cutoff_body` vs. unchanged `pioneer_thank_you_body`, 9-locale string parity, Light/Dark & `en`/`de` `360dp` screenshots, and live `emulator-5554` verification. |
| `1.0.158` | 2026-12-24 | Lane 1 Author (`ATT-10841`, `--as agent1`) | `ATT-10841` | Promoted `TST-SET-085` (`TST-SET-085.8`) to `[Verified]` (`72/72 PASS` across `ProFeatureManagerTest` `19/19`, `SupporterScreenLayoutUiTest` `23/23`, `SupporterTrialUiTest` `6/6`, `SupporterCopyContractTest` `12/12`, `TranslationParityTest` `12/12`; 4 Robolectric `en`/`de` Light/Dark `360dp` + 1 live `emulator-5554` PNG visually inspected via `read_file`, `CRASH_LOGCAT_COUNT=0`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10841/`). |
| `1.0.159` | 2026-12-24 | Lane 1 Author (`ATT-10903`, `--as agent1`) | `ATT-10903` | Added `TST-SET-155` (`[Planned]`, `.1`–`.6`, symmetric with `REQ-SET-155` and refined `REQ-HRV-051`, `REQ-SET-112`, `REQ-SET-126`, `REQ-CON-050`) covering `Devices.db` v20->v21 migration & backup parity, Android 13+ bridge selection matrix, independent optical PPI vs. ACC/GYRO stream gating, ordered live toggle handoff, Verity-only UI placement & single consolidated notice, and 9-locale/architecture/ABI contracts. |
| `1.0.160` | 2026-12-24 | Lane 1 Author (`ATT-10903`, `--as agent1`) | `ATT-10903` | Promoted `TST-SET-155` (`.1`–`.6`) to `[Verified]` with verbatim passing `TestClass#method` citations (`230/230 PASS` across 16 targeted suites, `Rule 8.5` PNG audit of `ATT-10903_polar_ppi_en_light_dark.png` & `ATT-10903_polar_ppi_de_360dp_130pct.png` via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10903/`). |
| `1.0.161` | 2026-12-25 | Lane 2 Author (`ATT-10915`, `--as agent1`) | `ATT-10915` | Refined `TST-SET-105` (`.1`–`.5`, `[Planned]`) and `TST-SET-061` (`[Planned]`) symmetrically with `REQ-SET-059` (`.6`–`.9`) & `REQ-SET-072` (`.3`–`.6`) covering top-to-bottom custom name sovereignty across *Offen*/Create New/existing selection, off-Main-thread *Lieblingsorte* vs. `fileBaseName` fallback, concurrency cancellation, and distinct persisted custom name preservation (`Target Release: V5.0.0`). |
| `1.0.162` | 2026-12-25 | Lane 2 Author (`ATT-10915`, `--as agent1`) | `ATT-10915` | Promoted `TST-SET-105` (`.1`–`.5`) and `TST-SET-061` to `[Verified]` with verbatim passing `TestClass#method` citations (`80/80 PASS` across 8 targeted unit, Robolectric SQLite/Compose, and contract suites + before/after PNG `ATT-10915_edit_workout_custom_name_offen.png` inspected via `read_file`; `:app:detekt` `0` new violations; `N/A - 0 string changes`). |
| `1.0.163` | 2026-12-25 | Lane 1 Author (`ATT-10252`, `--as agent1`) | `ATT-10252` | Added `TST-SET-156` (`[Planned]`, `.1`–`.5`, symmetric with `REQ-SET-156`) covering derived `BackupWorker` active state & sibling-safe cloud save, canonical red `REQ-UI-2807` Dropbox/Google Drive disconnect confirmations + `try/finally` + reschedule, Health Connect transactional Save/Cancel + permission-gated persistence + non-UI 60-day HRV backfill + typed IPC handling, off-Main-thread Google Drive recovery & Strava repo hydration + `applicationContext` thread passing + connected-only worker scheduling, and 9-locale/screenshot/contract verification. |
| `1.0.164` | 2026-12-25 | Lane 1 Author (`ATT-10252`, `--as agent1`) | `ATT-10252` | Promoted `TST-SET-156` (`.1`–`.5`) to `[Verified]` with verbatim passing `TestClass#method` citations (`106/106` PlayDebug + `6/6` `OpensourceFlavorIsolationTest` = `112/112` PASS, `4` `Rule 8.5` PNGs visually verified via `read_file`, live `emulator-5554` verification across all 4 settings dialogs with `CRASH_LOGCAT_COUNT=0 ANR_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10252/`). |
