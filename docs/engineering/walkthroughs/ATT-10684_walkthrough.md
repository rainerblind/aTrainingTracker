# Stage 5 Walkthrough & Verification: ATT-10684

**Ticket**: `ATT-10684` (`tier-a`, `severity-critical`, `2 SP`, Parent Epic `ATT-355`)  
**Target Release**: `V5.0.0` (verified `ACTIVE/UNRELEASED`; parent `Lösungsversion` remains `None` per Core Rule 8)  
**Gate 3 Sub-Task**: `ATT-10697` (`GATE_PASSED` prior to Stage 4 implementation)  
**Requirements & Tests Verified**: `REQ-SET-086` (`.9`, `.10`), `TST-SET-086` (`.13`) — promoted `[Planned]` -> `[Verified]`  
**Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10684/manifest.json`

## 1. Summary of Implemented Fix & Gate 3 Guardrails
- **Per-Install Non-PII `obfuscatedAccountId` Validation & Cache (`SupporterPurchaseProcessor.kt`, `265 / 270` LoC)**:
  - Extended `CachedBillingSnapshot` with defaulted `val obfuscatedAccountId: String? = null`, added `writeObfuscatedAccountId(obfuscatedAccountId: String)` to `SupporterBillingCache`, and persisted `KEY_OBFUSCATED_ACCOUNT_ID = "obfuscated_account_id"` in `SharedPreferencesSupporterBillingCache` (`supporter_billing_cache`), left untouched by `clearActivePreservingHistory()` so the install UUID survives subscription churn while keeping `SettingsDataStore.kt` completely untouched (`0` edits).
  - Added `BillingFlowIdentifiers`, `MAX_OBFUSCATED_ID_LENGTH = 64`, `generateObfuscatedAccountId()` (36-char RFC 4122 UUID v4, non-PII, unique per install), `isValidObfuscatedAccountId()` (rejects null/blank/`> 64` chars/PII `@`/spaces/control chars), and `buildBillingIdentifiers()` while preserving `PROFILE_ID_PREFIX = "plan:"` unchanged for backward-compatible `decodeBasePlanId()` reinstall restoration.
- **Paired Checkout Identifiers & Off-Main Convergence (`SupporterBillingClient.kt`, `614 / 620` LoC)**:
  - Added `@Volatile private var cachedObfuscatedAccountId`, strict leaf lock `accountIdLock` (zero I/O, `billingCache`, `BillingClient`, or coroutine dispatch inside the lock), and `@VisibleForTesting` `billingFlowParamsBuilderFactory` (default `{ BillingFlowParams.newBuilder() }`).
  - Hydrates `cachedObfuscatedAccountId` in `init` (gated on `!isOpenSourceBuild`) and launches `ensurePersistedObfuscatedAccountId()` on `coroutineScope` (`Dispatchers.IO`) when absent. Enforces Gate 3 Guardrail #1 single-UUID convergence (checking `cachedObfuscatedAccountId` first under `accountIdLock` and skipping redundant disk writes when `fromDisk == resolved`), with zero Main-Thread disk I/O in `getOrCreateObfuscatedAccountId()`.
  - `buildBillingFlowParams()` unconditionally pairs `.setObfuscatedAccountId(identifiers.obfuscatedAccountId)` and `.setObfuscatedProfileId(identifiers.obfuscatedProfileId)` across initial purchases and `WITH_TIME_PRORATION` plan switches.
- **Scope Boundary**: Zero UI/Compose/layout/string changes (`Localization Parity: N/A - 0 string changes`), zero SQLite schema changes, `isOpenSourceBuild` stays strict no-op (`TST-SET-151.4`).

## 2. Verification Evidence & Test Results
- **Tier-1 Targeted Unit & Contract Suite (`--rerun`, `99 / 99` PASS, `0` failed, `0` skipped across 8 suites)**:
  - `SupporterPurchaseProcessorTest` (`9/9`, incl. `@Tst("TST-SET-086", "TST-SET-086.13")` `obfuscatedAccountIdGenerationValidationAndIdentifierPairing_enforcePlayLimits_tstSet086_13`).
  - `SupporterBillingClientTest` (`20/20`, incl. `@Tst("TST-SET-086", "TST-SET-086.13")` `launchSubscriptionFlow_alwaysSetsPairedPersistedObfuscatedAccountAndProfileIds_tstSet086_13`, `sharedPreferencesBillingCache_persistsObfuscatedAccountIdAcrossRestartsAndClearHistory_tstSet086_13`, `reinstallRestore_decodesProfileIdIndependentlyOfNewInstallObfuscatedAccountId_tstSet086_13`; Gate 3 Guardrail #2 `InMemoryBillingCache.writeActive` copy parity verified).
  - Regression suites: `SupporterOfferSelectorTest` (`7/7`), `ProFeatureManagerTest` (`12/12`), `SensorQuotaReconciliationManagerTest` (`14/14`), `GarageLeagueDetectorTest` (`19/19`), `GarageUpgradeNudgeStringsAuditTest` (`2/2`), `ArchitectureConformanceContractTest` (`16/16`).
- **Static Analysis & Build**: `:app:detekt` (`0` issues) and `:app:assemblePlayDebug` PASS (`0` compiler warnings on modified files).
- **Live Emulator Smoke Verification (`emulator-5554`, `com.atrainingtracker.debug`, `INSTALL_REQUIRED=true`)**:
  - Installed `app-play-debug.apk` inside `tools/agent_emulator.py exec --ensure`, cold-launched `MainActivityWithNavigation`, navigated via drawer (`Info & Support` -> `Supporter & Pro`) to `SupporterScreen` (visually verified clean layout via `read_file`), verified `shared_prefs/supporter_billing_cache.xml` persisted `obfuscated_account_id` (`574dc2ed-fe63-45d2-9d73-a05d21292fbc`, 36-char UUID v4) identically across `am force-stop` cold restart, and confirmed `CRASH_LOGCAT_COUNT=0`.
- **Automated Gate & Governance**: `verify_requirement_governance.py` (`--sync-indexes` + full governance checks) PASS; `tools/auto_gate.py --ticket ATT-10684 --tier tier-a --base sprint/2026-12-18_01_Früh --write-bundle --advance-jira` archived SHA-256 bundle under `docs/engineering/test_evidence/tickets/ATT-10684/manifest.json` and advanced Jira to `Final Review (Agent)`.
- **Branch Integrity**: Preserved `feature/ATT-10684` intact for Stage 6 Cold Review (`sprint/2026-12-18_01_Früh` untouched).

## 3. Acceptance Criteria Traceability
| AC | Requirement / Test | Verified Behavior |
| :--- | :--- | :--- |
| **AC 1** | `REQ-SET-086.10` / `TST-SET-086.13` | `buildBillingFlowParams()` sets both persisted non-PII per-install `obfuscatedAccountId` (`<= 64` chars, UUID v4) and `obfuscatedProfileId = "plan:<basePlanId>"` on initial purchases (`silver-yearly`, `bronze-monthly`) & prorated switches (preserving `"plan:"` prefix per Chesterton's Fence). |
| **AC 2** | `REQ-SET-086.10` / `ATT-10057` | Exact `BillingFlowParams.Builder` paired contract verified via real `spyk(BillingFlowParams.newBuilder())` + live `emulator-5554` smoke persistence; Play Console License Tester sandbox checkout on Pixel 10 (`5.0.0-beta`) ready for PO verification per `Rule 7.6`. |
| **AC 3** | `REQ-SET-086.9`/`.10` / `TST-SET-086.13` | Reinstall / `pm clear` restore with a different new-install `obfuscatedAccountId` decodes `purchase.accountIdentifiers?.obfuscatedProfileId` independently and unlocks the exact `SupporterTier` (`BRONZE`, `SILVER`, `GOLD`, `DIAMOND`) & `basePlanId`. |
