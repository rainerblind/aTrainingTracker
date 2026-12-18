# Stage 1: Problem Domain & Root Cause Analysis - ATT-10684: Pair Obfuscated Account & Profile IDs in Play Billing Checkout

**Ticket**: `ATT-10684` (`2 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-355` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_03_Nacht` | **Branch**: `feature/ATT-10684` (base `sprint/2026-12-17_03_Nacht`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-18

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
* **Observed Production Defect (Pixel 10 `66020DLCR002FL`, V5.0.0 Beta `5.0.0-beta.2026-12-13` `vc 274`, `ATT-10057`)**: 100% of subscription checkout attempts (`silver-yearly` with `free-trial-30d` and `bronze-monthly`) fail inside Google Play's native billing sheet (`com.android.vending`) with *"Something went wrong on our end"* (`Finsky: [2] id: e`) despite valid Play Console configuration (`att_suppoerter_sub`, 5 active base plans, active License Testers).
* **Forensic Codebase Root Cause (`SupporterBillingClient.kt:288-290`)**:
  * `buildBillingFlowParams()` calls `.setObfuscatedProfileId(SupporterPurchaseProcessor.encodeProfileId(plan.basePlanId))` **without** calling `.setObfuscatedAccountId(...)`.
  * Per Google Play Billing Library `9.1.0` contract for `BillingFlowParams.Builder.setObfuscatedProfileId(String)`: *"Setting this field requests the user's obfuscated account id to be passed via `setObfuscatedAccountId(String)`."* Play's backend rejects unpaired `obfuscatedProfileId` requests with generic server error `id: e`.
* **Call-Site Audit (`app/src/main/`)**: Single checkout path: `SupporterComponents.kt:690` (`handlePlanSelection`) -> `SupporterBillingClient.launchSubscriptionFlow()` (`:236-264`) -> `buildBillingFlowParams()` (`:266-299`). Singleton consumers: `MainActivityWithNavigation.kt:666`, `SupporterScreen.kt:91`, `SupporterComponents.kt:686`, `ATrainingTrackerApp.kt:1055`, `DevicesTabbedScreen.kt:742`.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
* **Critical Finding 1 — Preserve `"plan:<basePlanId>"` Prefix**: Ticket AC #1 casually mentions `att_plan:<basePlanId>`, whereas live production (`SupporterPurchaseProcessor.kt:122`), `REQ-SET-086.9`, `SupporterPurchaseProcessorTest.kt`, and `SupporterBillingClientTest.kt` all enforce `PROFILE_ID_PREFIX = "plan:"` (`"plan:diamond-yearly"` = `19 <= 64` chars). Changing the prefix would break backward-compatible restore decoding; `"plan:"` MUST be preserved.
* **Critical Finding 2 — Persist in `SharedPreferencesSupporterBillingCache`, NOT `SettingsDataStore.kt`**: `SettingsDataStore.kt` is at `1,498 / 1,500` LoC (near the monolith ratchet) and `SupporterBillingClientTest#createForTesting_doesNotEagerlyTouchSettingsDataStore_andFailsClosedSafely` (`coding_standards.md §5.5`) prohibits eager `SettingsDataStore` access. Existing `SupporterBillingCache` / `SharedPreferencesSupporterBillingCache` (`SupporterPurchaseProcessor.kt:57-107`, `222` LoC, private `MODE_PRIVATE` `"supporter_billing_cache"`) already stores cold-start billing metadata with `0` LoC on `SettingsDataStore.kt`, keeps `clearActivePreservingHistory()` non-destructive for install-scoped keys, and is cleanly injectable in tests (`InMemoryBillingCache`).
* **Critical Finding 3 — Off-Main-Thread UUID Generation & Persistence**: `getInstance()` and `launchSubscriptionFlow()` run on the Main Thread while `launchBillingFlow` requires synchronous `BillingFlowParams`. Pre-warming/generating and persisting a RFC 4122 v4 UUID (`36 <= 64` chars, `[0-9a-f-]`, zero PII, unique per install) on `coroutineScope` (`Dispatchers.IO`) during `init` (skipped on `isOpenSourceBuild`), paired with a leaf-synchronized in-memory fast fallback + async `Dispatchers.IO` write if `launchSubscriptionFlow` races ahead of `init`, guarantees zero Main-Thread disk writes and single-UUID convergence across threads.
* **Critical Finding 4 — `BillingFlowParams` Bytecode & Non-Fragile Testability**: Direct inspection of `billing-9.1.0.aar` confirms `BillingFlowParams` has no public `getObfuscatedAccountId`/`getObfuscatedProfileId` getters (fields are obfuscated `zzb`/`zzc`), explaining why `SupporterBillingClientTest.kt:501` captured `paramsSlot` without checking its identifiers. Adding pure-JVM `SupporterPurchaseProcessor.buildBillingIdentifiers(...)` plus an injectable `@VisibleForTesting` `billingFlowParamsBuilderFactory: () -> BillingFlowParams.Builder = { BillingFlowParams.newBuilder() }` enables deterministic verification of exact `.setObfuscatedAccountId(...)` and `.setObfuscatedProfileId(...)` calls on real `BillingFlowParams.Builder` without fragile obfuscated-field reflection.
* **Critical Finding 5 — `pm clear` / Reinstall Restore Decoupling**: `SupporterPurchaseProcessor.decodeBasePlanId(record.obfuscatedProfileId)` MUST stay independent of `obfuscatedAccountId` so restoring an active subscription after `pm clear` or device migration (where the new install generates a fresh UUID) still unlocks the exact `SupporterTier` and `basePlanId`.
* **Critical Finding 6 — Open Source Build & Detekt Baselines**: When `isOpenSourceBuild == true`, `init` and `launchSubscriptionFlow` stay strict no-ops (`TST-SET-151.4`). `SupporterBillingClient.kt` (`563` LoC) has `3` pre-existing entries in `app/detekt-baseline.xml` (`0` new Detekt/PMD issues allowed).

---

## 3. Scope Grounding, Non-Goals & Complexity Audit
* **In-Scope**: (1) Per-install UUID v4 generation/validation + `BillingFlowIdentifiers` + `obfuscatedAccountId` field/writer in `SupporterPurchaseProcessor.kt` (`SupporterBillingCache` / `SharedPreferencesSupporterBillingCache`); (2) off-Main-Thread pre-warm/persistence & paired `.setObfuscatedAccountId(...)` + `.setObfuscatedProfileId(...)` in `SupporterBillingClient.kt`; (3) unit tests in `SupporterBillingClientTest.kt` & `SupporterPurchaseProcessorTest.kt`; (4) living `REQ-SET-086` / `TST-SET-086` update.
* **Out-of-Scope / Non-Goals**: Editing `SettingsDataStore.kt`, `ProFeatureManager.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, Play Console configuration, or `strings*.xml` (`0` string changes).
* **Sizing & Risk Tier**: `2 SP` confirmed (`<= 5 SP` Fibonacci ceiling); **`tier-a`** (`severity-critical` live Google Play Billing checkout & persistence) confirmed per Rule 8.3 (Code Lock until Gate 3 PASS).

---

## 4. Chesterton's Fence & Preserved System Invariants
### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: Amends `REQ-SET-086` (`REQ-SET-086.9` cache metadata & adds atomic `REQ-SET-086.10`) in `docs/requirements/req_settings_profiles.md`. Targets `SupporterBillingClient.kt` and `SupporterPurchaseProcessor.kt`.
2. **Historical Origin & Commit Trace**: `e7604e49` (`ATT-6291`, live Play Billing checkout & `"plan:<basePlanId>"` `obfuscatedProfileId`), `4ea59f0b` (`ATT-10212`, `CoroutineExceptionHandler` / `runCatchingCancellable` / `PENDING` retention), `699c4c2e` (`ATT-10384`, `isOpenSourceBuild` no-op).
3. **Root Reason for Existing Formulation**: `ATT-6291` attached `obfuscatedProfileId = "plan:<basePlanId>"` so restored purchases recover the exact tier (`SILVER`/`GOLD`/`DIAMOND`/`BRONZE`) without a backend server, inadvertently omitting the paired `obfuscatedAccountId` required by Play Billing Library's server-side validation.
4. **Preservation of Core Invariants**: `"plan:<basePlanId>"` encoding/decoding, `att_suppoerter_sub` product ID, 30-day free trial offer selection (`REQ-SET-086.6`), 3-day acknowledgment dedup, `WITH_TIME_PRORATION` switching, offline cached-tier protection, lazy `SettingsDataStore`, and `isOpenSourceBuild` no-op (`REQ-SET-151.4`) remain 100% intact.

---

## 5. Change-Request Impact Analysis (`REQ-PRO-064` / ASPICE `SUP.10`)
* **Affected Requirements & `SYS.2`/`SYS.3` Impact**: Amends `REQ-SET-086` (`REQ-SET-086.9` + new `REQ-SET-086.10`) and `TST-SET-086` (`TST-SET-086.13`). **SYS.2/SYS.3 Impact**: None — Google Play Billing `9.1.0` (`att_suppoerter_sub`) is already documented in `docs/system/system_context.md` (§3.4 item 7); zero new external interfaces, permissions, FGS types, or `SYS-EL-*`/`SYS-IF-*` changes.
* **Affected Architecture Elements**: `SupporterPurchaseProcessor.kt` (`SupporterBillingCache`, `SharedPreferencesSupporterBillingCache`, `SupporterPurchaseProcessor`) and `SupporterBillingClient.kt` (no new subsystem/repository/monolith -> `docs/architecture.md` unchanged).
* **Verification Impact & Test Surface**: Extended `SupporterPurchaseProcessorTest.kt` & `SupporterBillingClientTest.kt` plus regression runs on `SupporterOfferSelectorTest`, `ProFeatureManagerTest`, `SupporterPlanCardHierarchyTest`, `ArchitectureConformanceContractTest`, `:app:detekt`, and `:app:assemblePlayDebug` (followed by PO Beta Play sandbox verification on Pixel 10 per AC #2).
* **Risk Assessment & Invariants**: **HIGH (`tier-a`, `severity-critical`)** — Invalid/PII/`> 64`-char IDs or Main-Thread disk races could break Play checkout or cause StrictMode stalls; changing `PROFILE_ID_PREFIX` or coupling restore to `obfuscatedAccountId` could break reinstall restoration. Mitigated by pure-JVM ID validation, single-UUID synchronized + `Dispatchers.IO` persistence, real `BillingFlowParams.Builder` spy verification, and Gate 3 + Stage 6 Claude Cold Review.
