# Stage 2: Requirement & Test Specification - ATT-10684: Pair Obfuscated Account & Profile IDs in Play Billing Checkout

**Ticket**: `ATT-10684` (`2 SP`, `Bug`, `tier-a`, `severity-critical`) | **Parent Epic**: `ATT-355` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-17_03_Nacht` | **Branch**: `feature/ATT-10684` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-18

---

## 1. Formal Requirement Specification (`REQ-SET-086`, `[Planned]`)
Amended owning feature requirement `REQ-SET-086` in `docs/requirements/req_settings_profiles.md` (`v1.0.139`, `DOC-REQ-SET`) and synchronized `TST-SET-086` in `docs/tests/tst_settings_profiles.md` (`v1.0.142`, `DOC-TST-SET`) + master indexes via `verify_requirement_governance.py --sync-indexes`. **Attributes (`REQ-PRO-077`, `REQ-PRO-161` Q1–Q5)**: `Priority: High`, `Type: Functional`, `Verification Method: Unit, Integration`, `Target Release: V5.0.0`, `Localization Parity: N/A - 0 string changes`.
* **`REQ-SET-086.9` (Cold-Start Cache Metadata Extension)**: Extends private `"supporter_billing_cache"` persisted metadata from `{purchaseToken, basePlanId, tier, hadPlayPurchase}` to `{purchaseToken, basePlanId, tier, hadPlayPurchase, obfuscatedAccountId}` while keeping all existing verification, acknowledgment, proration, and offline-safety obligations intact.
* **`REQ-SET-086.10` (Paired Non-PII Per-Install Obfuscated Account & Profile Identifiers)**: Whenever Google Play Billing checkout attaches an `obfuscatedProfileId` (`"plan:<basePlanId>"`), the billing adapter SHALL also attach a non-blank, non-PII, per-installation persisted `obfuscatedAccountId` (random UUID v4, at most `64` characters, generated once and persisted off the main thread in private billing storage, distinct from any static cross-user constant) while continuing to decode `purchase.accountIdentifiers?.obfuscatedProfileId` independently of `obfuscatedAccountId` so reinstall or app-data-clear restorations still resolve the exact paid `SupporterTier` and `basePlanId`.

---

## 2. Acceptance Criteria (`Given-When-Then`) & Invariants
* **AC-1 (Paired Checkout Identifiers — `REQ-SET-086.10`)**: *Given* a Free (non-Pioneer) user taps *Fördern* on any Supporter plan (`silver-yearly` with `free-trial-30d`, `bronze-monthly`, or prorated plan switch), *When* `SupporterBillingClient.buildBillingFlowParams()` constructs `BillingFlowParams`, *Then* BOTH `.setObfuscatedAccountId(accountId)` (non-blank, non-PII, per-install UUID v4, `<= 64` chars, persisted across repeated calls/restarts) AND `.setObfuscatedProfileId("plan:<basePlanId>")` (`<= 64` chars) are invoked on `BillingFlowParams.Builder`.
* **AC-2 (Play Sandbox Sheet Rendering — PO Beta Verification, `ATT-10057`)**: *Given* a signed Release/Beta build containing this fix installed from Google Play on a License Tester device, *When* the user taps *Fördern* on `silver-yearly` or `bronze-monthly`, *Then* Google Play renders the native subscription checkout sheet with *"Test card, always approves"* and the 30-day free trial (for yearly plans) without *"Something went wrong on our end"* (`Finsky: [2] id: e`). *(Hardware/Play sandbox verification is executed by the human PO on Pixel 10 per `Rule 7.6`; automated unit tests deterministically verify the exact `BillingFlowParams.Builder` contract.)*
* **AC-3 (`pm clear` / Reinstall Restore Parity — `REQ-SET-086.10`)**: *Given* a completed Play purchase tagged with `obfuscatedProfileId = "plan:silver-yearly"` (or `gold-yearly`/`diamond-yearly`/`bronze-monthly`) is restored after `pm clear` / reinstall where the fresh install generated a brand-new `obfuscatedAccountId`, *When* `SupporterBillingClient` / `SupporterPurchaseProcessor` processes `purchase.accountIdentifiers?.obfuscatedProfileId`, *Then* the exact `SupporterTier` (`SILVER`/`GOLD`/`DIAMOND`/`BRONZE`) and `basePlanId` unlock automatically.
* **Invariants**: `PROFILE_ID_PREFIX = "plan:"` preserved (never changed to `"att_plan:"`); `SettingsDataStore.kt` untouched (`0` LoC added, lazy resolution preserved); `clearActivePreservingHistory()` retains `obfuscatedAccountId`; `isOpenSourceBuild` remains a clean no-op (`TST-SET-151.4`); `0` `strings*.xml` edits.

---

## 3. Bidirectional Traceability Matrix (`REQ-SET-086` <-> `TST-SET-086`) & Archaeology
| Requirement | Test Spec | Planned Automated Test Suites & `@Tst` Targets |
| :--- | :--- | :--- |
| `REQ-SET-086.10` | `TST-SET-086.13` | `SupporterPurchaseProcessorTest#obfuscatedAccountIdGenerationValidationAndIdentifierPairing_enforcePlayLimits_tstSet086_13` |
| `REQ-SET-086.10` | `TST-SET-086.13` | `SupporterBillingClientTest#launchSubscriptionFlow_alwaysSetsPairedPersistedObfuscatedAccountAndProfileIds_tstSet086_13` |
| `REQ-SET-086.9`/`.10` | `TST-SET-086.13` | `SupporterBillingClientTest#sharedPreferencesBillingCache_persistsObfuscatedAccountIdAcrossRestartsAndClearHistory_tstSet086_13` |
| `REQ-SET-086.10` | `TST-SET-086.13` | `SupporterBillingClientTest#reinstallRestore_decodesProfileIdIndependentlyOfNewInstallObfuscatedAccountId_tstSet086_13` |

* **9-Language Localization Parity**: `N/A - 0 string changes` (`0` edits to `app/src/main/res/values*/strings*.xml`).

### Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: `REQ-SET-086` (`REQ-SET-086.9` + new `REQ-SET-086.10`) targeting `SupporterBillingClient.kt` & `SupporterPurchaseProcessor.kt`.
2. **Historical Origin & Commit Trace**: `e7604e49` (`ATT-6291`), `4ea59f0b` (`ATT-10212`), `699c4c2e` (`ATT-10384`), `ATT-10564`, Beta Systemtest `ATT-10057`.
3. **Root Reason for Existing Formulation**: `ATT-6291` passed `obfuscatedProfileId = "plan:<basePlanId>"` for serverless tier restoration without pairing `obfuscatedAccountId` as required by Play Billing `9.1.0`.
4. **Preservation of Core Invariants**: `"plan:<basePlanId>"` prefix, `att_suppoerter_sub`, 30-day free trial selection, 3-day acknowledgment dedup, `WITH_TIME_PRORATION`, offline tier retention, lazy `SettingsDataStore`, and `isOpenSourceBuild` no-op remain 100% preserved.
