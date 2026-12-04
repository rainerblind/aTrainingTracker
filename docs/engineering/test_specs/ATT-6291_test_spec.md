# Stage 2: Requirement & Test Specification - ATT-6291: Monetization & Live Play Billing Flow (Rev 1)

**Ticket**: [ATT-6291](https://atrainingtracker.atlassian.net/browse/ATT-6291) | **Parent Epic**: [ATT-355](https://atrainingtracker.atlassian.net/browse/ATT-355) (*Global UI & Design System*)
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-04_02_Spät` | **Branch**: `feature/ATT-6291` | **Risk Tier**: `tier-a`
**Requirement Mapping**: `REQ-SET-085`, `REQ-SET-086` (`REQ-SET-086.1`, `.6`, `.9`) | **Test Spec ID**: `TST-SET-085`, `TST-SET-086`, `TST-LOC-001`
**Author**: AI Agent 1 (Implementer) | **Date**: 2026-12-04

## 1. Requirement Specification (`REQ-SET-085`, `REQ-SET-086`)

### 1.1 Attributes
- **Priority**: High | **Type**: Functional / Non-Functional | **Verification Method**: Unit, Integration, On-Device Manual (Emulator)

### 1.2 Functional & Architectural Requirements
1. **Pioneer Cutoff Retention & Blank-Timestamp SQL Parity (`REQ-SET-085.1`–`.3`)**:
   - Retain `WorkoutSummariesDatabaseManager.PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"` (PO Decision 2026-12-04).
   - Both `hasWorkoutBefore(cutoffTimestamp)` and `getEarliestWorkoutYear()` MUST require `TRIM(TIME_START) != ''` so blank/whitespace/null timestamps never falsely grant Pioneer status or poison `MIN(TIME_START)`.
2. **Active Play Console Subscription Product ID (`REQ-SET-086.1`, `REQ-SET-086.6`)**:
   - `SupporterBasePlan.PRODUCT_ID` SHALL be `"att_suppoerter_sub"` (PO Play Console setup `ATT-5374`), retaining all 5 base plans in exact Silver-first order (`silver-yearly` 25 €, `gold-yearly` 50 €, `diamond-yearly` 100 €, `bronze-yearly` 10 €, `bronze-monthly` 2 €) and `free-trial-30d` on the 4 yearly plans.
3. **Live Purchase Verification, 3-Day Acknowledgment, Proration, Cold-Start Cache & Restoration (`REQ-SET-086.9`)**:
   - `SupporterBillingClient.launchSubscriptionFlow(...)` SHALL attach `setObfuscatedProfileId("plan:<basePlanId>")` (non-PII, $\le 64$ chars) and persist `{purchaseToken, basePlanId, tier, hadPlayPurchase}` in a private injectable `SharedPreferences` cache (`"supporter_billing_cache"`, 0 LoC on `SettingsDataStore.kt`).
   - `SupporterPurchaseProcessor.resolveEntitlement(...)` MUST grant Pro entitlement and schedule acknowledgment strictly for `Purchase.PurchaseState.PURCHASED` records matching `"att_suppoerter_sub"` with non-blank `purchaseToken` and `!isSuspended`. `PENDING` and `isSuspended` purchases MUST NOT unlock Pro or acknowledge.
   - Tier resolution SHALL cascade: (a) valid `plan:<basePlanId>` from `obfuscatedProfileId`, (b) active session `pendingLaunchedBasePlanId`, (c) `previouslyPersistedTier` (paid `BRONZE..DIAMOND`) when `lastKnownPurchaseToken == null || lastKnownPurchaseToken == purchase.purchaseToken`, (d) minimum paid tier `SupporterTier.BRONZE`. Multiple valid purchases select highest `tier.rank` (tie-break newest `purchaseTime`). `pendingLaunchedBasePlanId` MUST be cleared on `launchBillingFlow != OK`, `USER_CANCELED`, error, and consumption.
   - Unacknowledged valid purchases SHALL be acknowledged via `acknowledgePurchase` using dual sets (`inFlightAckTokens` cleared on failure for 3-day retry; `acknowledgedTokens` suppressing duplicate acks across `onPurchasesUpdated` + `onResume` races).
   - `launchSubscriptionFlow` SHALL return `false` strictly when Play Billing is unavailable / no offer loaded (fallback), and `true` whenever `launchBillingFlow` was invoked or handled in-app (`OK`, `ITEM_ALREADY_OWNED` $\rightarrow$ `refreshPurchases()` + feedback, `USER_CANCELED`, or Play error $\rightarrow$ `PurchaseError`, never opening Play Store URL). When an active non-suspended `purchaseToken` exists for a different `basePlanId`, attach `SubscriptionUpdateParams(oldPurchaseToken, WITH_TIME_PRORATION)`; skip redundant replacement onto the identical active `basePlanId`.
   - `SupporterBillingOfferProvider` exposes `refreshPurchases()`, `activeBasePlanId`, and `billingEvents` (`replay=0, extraBufferCapacity=8, DROP_OLDEST`) with single-flight draining of both `pendingOfferRefresh` & `pendingPurchaseRefresh` on `onBillingSetupFinished(OK)` and lazy `() -> SettingsDataStore` resolution (coding standards §5.5).
   - `MainActivityWithNavigation.onResume()` and `SupporterScreen` invoke silent `refreshPurchases()` (emitting `PurchaseActivated` only on `onPurchasesUpdated(OK)` or `PENDING -> PURCHASED` transitions, never spamming on resume); authoritative `OK` with zero valid purchases downgrades `SettingsDataStore.supporterTier` to `FREE` unconditionally in Release and strictly when `hadPlayPurchase == true` in Debug (preserving local Debug shortcut on `.debug`), never clearing cached entitlements on offline/Play errors.
   - `getPlanCardHierarchyState(..., activeBasePlanId: String? = null)` maps sibling Bronze base plan to `LOWER_TIER` (`"Switch"`) only when `fromBasePlanId(activeBasePlanId)?.tier == effectiveTier` (ignoring mismatched debug overrides); `SupporterScreen` renders 9-locale `SnackbarHost` feedback (`strings_monetization.xml`, 0 emojis, 0 buzzwords).

### 1.3 Acceptance Criteria (Given-When-Then)
* **AC1 (Pioneer Cutoff & Blank Parity)**: *Given* a DB with `"2027-01-31 23:59:59"`, *When* `hasPioneerEarlyAdopterWorkout()` runs, *Then* `true`; *Given* `"2027-02-01 00:00:00"` or `""`, *Then* `false`; *Given* `""` alongside `"2018-05-01 08:00:00"`, *When* `getEarliestWorkoutYear()` runs, *Then* `2018`.
* **AC2 (Purchase + Dual Ack + Cold-Start Cache)**: *Given* an unacknowledged `PURCHASED` record for `"att_suppoerter_sub"` tagged `"plan:silver-yearly"`, *When* processed, *Then* `acknowledgePurchase` runs once (no duplicate on immediate `onResume()`), `SettingsDataStore.supporterTier` & `"supporter_billing_cache"` persist `SILVER`; an untagged cold-start restore preserves `SILVER` instead of downgrading to `BRONZE`.
* **AC3 (In-App Handling, Pending/Suspended & Proration)**: *Given* `ITEM_ALREADY_OWNED` or Play error from `launchBillingFlow`, *When* tapping a plan, *Then* NO Play Store browser redirect occurs and `ITEM_ALREADY_OWNED` triggers `refreshPurchases()`; `PENDING`/`isSuspended` never unlock Pro or acknowledge; switching base plans attaches `SubscriptionUpdateParams(oldPurchaseToken, WITH_TIME_PRORATION)`.
* **AC4 (Silent Restore, Offline & Debug Safety)**: *Given* `onResume()` runs `refreshPurchases()` for an active subscriber, *Then* zero duplicate activation snackbars fire; *Given* `BILLING_UNAVAILABLE`, *Then* cached tier is preserved; *Given* authoritative `OK` empty list, *Then* Release reverts to `FREE` while Debug clears only if `hadPlayPurchase == true`.

### 1.4 System Invariants
Irrevocable Pioneer status; `PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"`; `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`; all 5 base plans/prices/order; zero `Activity` retention; zero `SettingsDataStore.kt` / `WorkoutSummariesDatabaseManager.java` LoC budget breaches; 9-locale parity (`TranslationParityTest`).

### Requirement Archaeology & Chesterton's Fence Audit
* **Original Requirement ID & Target**: `REQ-SET-085` (`WorkoutSummariesDatabaseManager.java`) and `REQ-SET-086` (`REQ-SET-086.1`, `.6`, adding `.9` across `SupporterTier.kt`, `SupporterPurchaseProcessor.kt`, `SupporterBillingClient.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `MainActivityWithNavigation.kt`, `strings_monetization.xml`).
* **Historical Origin & Commit Trace**: `ATT-51` (initial Pioneer/Supporter), `1b2ee321` (cutoff `2027-01-31 23:59:59`), `58c281e6` (`bronze-monthly` `2 €`), `8438cfc1` (`ATT-9637` PBL `9.1.0` offer/trial query), `09d35deb` (`ATT-9931` 1-external-sensor quota), `2e1c755a` (`ATT-9858` Option A layout).
* **Root Reason for Existing Formulation**: `"att_supporter_sub"` predated immutable Play Console ID `"att_suppoerter_sub"` (`ATT-5374`), `ATT-9637` deferred post-purchase ack/entitlement/proration/restore to `ATT-6291`, and SQLite `TIME_START <= ?` / `MIN(TIME_START)` match blank `""` without `TRIM(TIME_START) != ''`.
* **Preservation of Core Invariants**: Retains `PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"`, irrevocable Pioneer status, `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`, all 5 base plans/prices/Silver-first order, fail-closed 30-day free-trial suppression, and `BuildConfig.DEBUG` override precedence.

## 2. Test Specification (`TST-SET-085`, `TST-SET-086`, `TST-LOC-001`)
* **`TST-SET-085.6` (`WorkoutSummariesDatabaseManagerPioneerTest.kt`)**: Real Robolectric SQLite tests for `hasWorkoutBefore`/`hasPioneerEarlyAdopterWorkout` (`"2027-01-31 23:59:59"` $\rightarrow$ `true`, `"2027-02-01 00:00:00"` $\rightarrow$ `false`, empty DB $\rightarrow$ `false`, blank `""` / `"   "` $\rightarrow$ `false`) and `getEarliestWorkoutYear()` (valid year returned even when a blank `""` row coexists; empty DB $\rightarrow$ `null`).
* **`TST-SET-086.11a` (`SupporterPurchaseProcessorTest.kt`)**: Pure-JVM tests for `PRODUCT_ID == "att_suppoerter_sub"`, `plan:<basePlanId>` encode/decode, `PURCHASED && !isSuspended`, `PENDING`/`isSuspended` rejection, cold-start fallback preserving paid tier when `lastKnownToken == null || matches`, highest-rank tie-break, same-plan `shouldAttachSubscriptionUpdate == false`, and `WITH_TIME_PRORATION`.
* **`TST-SET-086.11b` (`SupporterBillingClientTest.kt`)**: Robolectric + MockK tests verifying `"att_suppoerter_sub"` query, single-flight dual drain (`pendingOfferRefresh` + `pendingPurchaseRefresh`), `launchSubscriptionFlow` in-app handling (`ITEM_ALREADY_OWNED` $\rightarrow$ `refreshPurchases()` + no browser fallback, `USER_CANCELED`/error clearing `pendingLaunchedBasePlanId`), silent `refreshPurchases()` vs `onPurchasesUpdated(OK)` & `PENDING -> PURCHASED` events, `inFlightAckTokens` + `acknowledgedTokens` dedup & failure retry, `"supporter_billing_cache"` cold-start persistence, Release vs Debug empty-`OK` downgrade, offline cached-tier preservation, and lazy `() -> SettingsDataStore`.
* **`TST-SET-086.11c` (`SupporterPlanCardHierarchyTest.kt`, `SupporterCopyContractTest.kt`, `SupporterTrialUiTest.kt`, `TranslationParityTest.kt`)**: Verify Bronze sibling `"Switch"` + mismatched override guard, 9-locale parity & hygiene for the 4 `supporter_billing_*` strings (`EN/DE/ES/FR/IT/JA/NL/PL/PT`), and Compose `SnackbarHost` feedback rendering.

## 3. Traceability Matrix

| Test Case | Scope | Method / Class Under Test | Requirement | Status |
| :--- | :--- | :--- | :--- | :--- |
| `TST-SET-085.6` | Robolectric SQLite | `WorkoutSummariesDatabaseManager` (`hasWorkoutBefore`, `getEarliestWorkoutYear`) | `REQ-SET-085` | Specified |
| `TST-SET-086.11a` | Pure-JVM Unit | `SupporterTier`, `SupporterPurchaseProcessor` | `REQ-SET-086.1`, `.9` | Specified |
| `TST-SET-086.11b` | Robolectric/MockK | `SupporterBillingClient`, `SupporterBillingCache`, `handlePlanSelection` | `REQ-SET-086.6`, `.9` | Specified |
| `TST-SET-086.11c` | UI & 9-Locale | `SupporterScreen`, `SupporterComponents`, `TranslationParityTest` | `REQ-SET-086.9`, `REQ-UI-106` | Specified |
