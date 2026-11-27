# Stage 2 Requirement & Test Specification: `ATT-9637`

**Ticket**: `ATT-9637` (`3 SP`, `tier-a`) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-SET-086`, `REQ-SET-115` | **Tests**: `TST-SET-086`, `TST-SET-117`
**System Requirement(s)**: `Derived (SW-only)` (`SET` domain; Play Billing SDK `billing-ktx:9.1.0` documented in `docs/system/system_context.md` §3.4 item 7)
**Localization Parity**: 3 new keys across all 9 locales in `res/values*/strings_monetization.xml` (`values/`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)

## 1. Formal Requirement Deltas (`[Planned]`)
- **`REQ-SET-086.1` (Silver-First Plan Card Order & Unchanged 5 SKUs)** — *Priority: High | Type: Functional | Verification: Unit, Integration*:
  `SupporterBasePlan.PLANS` and `SupporterScreen` SHALL present the 5 unchanged base plans under `att_supporter_sub` in exact Silver-first order:
  1. `silver-yearly` (`25 € / year`, `isRecommended = true`),
  2. `gold-yearly` (`50 € / year`),
  3. `diamond-yearly` (`100 € / year`),
  4. `bronze-yearly` (`10 € / year`),
  5. `bronze-monthly` (`2 € / month`).
- **`REQ-SET-086.6` (PBL 9.1.0 30-Day Free Trial Offer Selection, Base-Plan Fallback & Strict Suppression)** — *Priority: High | Type: Functional | Verification: Unit, Integration*:
  `SupporterOfferSelector.selectPreferredOffer(...)` and `SupporterBillingClient` (`com.android.billingclient:billing-ktx:9.1.0`, `PendingPurchasesParams`, `enableAutoServiceReconnection()`, `QueryProductDetailsResult.productDetailsList`) SHALL query `ProductDetails.subscriptionOfferDetails` for `att_supporter_sub` and, strictly when `!effectiveTier.isPro && !isPioneer` (with fail-closed Frame-0 DataStore hydration `isPioneerState ?: true` per `Rule 82`) AND `plan.isYearly` (`period == "year"`) AND Play Billing returns an offer whose first `PricingPhase` satisfies `priceAmountMicros == 0L`, `billingPeriod in {"P30D", "P1M"}`, AND `billingCycleCount == 1`, followed by a paid recurring renewal phase (`pricingPhases.drop(1).lastOrNull { it.priceAmountMicros > 0L } != null`), SHALL select that trial `offerToken` (preferring `offerId == "free-trial-30d"` if multiple match) and pass it with live `ProductDetails` to `BillingClient.launchBillingFlow` on the main thread. Multi-cycle free trials (`billingCycleCount > 1`), paid intro discounts (`phase0.priceAmountMicros > 0L`), and all-zero offers MUST be rejected. Whenever `effectiveTier.isPro`, `isPioneer`, `plan.period == "month"`, or Play Billing returns no eligible trial offer, the system MUST return `hasEligibleFreeTrial = false`, prefer the standard base-plan offer (`offerId == null`) over any promo/trial offer (NEVER returning a trial `offerToken`), and suppress all free-trial UI.
- **`REQ-SET-115.3` / `REQ-SET-115.5` (Transparent Trial Badge, Price-Parity Renewal Subtitle & Quota Dialog Hint)** — *Priority: Medium | Type: Functional | Verification: Unit, Integration*:
  - On `SupporterPlanCard`, eligible yearly cards (`hasEligibleFreeTrial == true` for Free non-Pioneer users) SHALL display a `FlowRow`-wrapped single-line `"30 days free"` / `"30 Tage kostenlos"` badge (`supporter_free_trial_badge`) above the title alongside existing badges without overflow, and a transparent post-trial renewal subtitle (`supporter_trial_renewal_subtitle`, `softWrap = true`, no `maxLines = 1` truncation) formatted with the unified `displayPrice = resolvedOffer?.formattedRenewalPrice ?: plan.priceFormatted` (identical price authority used for non-trial price display).
  - `SwapOrUpgradeDialog` (wired in `DevicesTabbedScreen` with `LaunchedEffect(swapDialogEvent != null) { refreshOffers() }`) and `KeepTwoSensorsBottomSheet` (wired in `ATrainingTrackerApp` with `LaunchedEffect(keepTwoSensorsEvent != null) { refreshOffers() }`) SHALL display a subtle trial hint (`supporter_trial_dialog_hint`) strictly when `SupporterOfferSelector.hasAnyEligibleYearlyTrial(...) == true`, without altering existing CTA labels (`swap_dialog_action_unlock` / `keep_two_sensors_action_unlock`) or `Rule 73` layout.
  - All 3 new keys SHALL maintain 9-locale parity in `strings_monetization.xml`, zero inline emojis (`ATT-5400`), zero marketing buzzwords (`ATT-5659`), and `Rule 38` (`maxLines = 1, softWrap = false`) action buttons.

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Amends `REQ-SET-086` (`REQ-SET-086.1`, `.4`, adds `.6`) and `REQ-SET-115` (`REQ-SET-115.3`, `.4`, adds `.5`).
2. **Historical Origin & Commit Trace**: `d287b0f6` (`ATT-5398`), `e5f5c754` (`ATT-5496`), `a8055680` (`ATT-5659`), `7d72425c` (`ATT-6286`), `ce23a85e` (`ATT-8108`).
3. **Root Reason for Existing Formulation**: Ascending order matched Play Console SKU enumeration prior to conversion anchoring; live `BillingClient` offer selection was deferred pending Play Console setup.
4. **Preservation of Core Invariants**: 5 base plan IDs/prices, `REQ-UI-501` tier states (`Active`/`Switch`/`Support`), `ATT-8108` persona subtitles & garage-match badge, `Rule 38`/`Rule 73`, `ATT-5400` zero emojis, `ATT-5659` appreciative copy, `SwapOrUpgradeDialogContractTest` strings, and `PIONEER_CUTOFF_TIMESTAMP` remain 100% preserved.

## 3. Acceptance Criteria (Given-When-Then)
- **AC-1 (Silver-First Order)**: *Given* any athlete opens `SupporterScreen`, *When* the 5 plan cards render, *Then* they appear in exact order `silver-yearly`, `gold-yearly`, `diamond-yearly`, `bronze-yearly`, `bronze-monthly` with `Rule 38` single-line buttons.
- **AC-2 (Eligible Trial Display, Quota Refresh & `offerToken` Launch)**: *Given* a Free non-Pioneer user (`isPioneerState == false`) and Play Billing `subscriptionOfferDetails` exposing a single-cycle (`billingCycleCount == 1`) 0-price `P30D` or `P1M` trial phase + paid renewal on yearly plans, *When* viewing `SupporterScreen`, `SwapOrUpgradeDialog`, or `KeepTwoSensorsBottomSheet` and tapping a yearly CTA, *Then* `refreshOffers()` executes on sheet/screen open, eligible yearly cards show the trial badge and unified-price renewal subtitle across all 9 locales, quota dialogs show the trial hint, and `launchSubscriptionFlow` passes live `ProductDetails` + trial `offerToken` to `BillingClient.launchBillingFlow`.
- **AC-3 (Strict Suppression & Multi-Phase Rejection)**: *Given* a user with active Pro tier, `isPioneerState == true`, unhydrated `isPioneerState == null` (Frame 0), monthly plan (`bronze-monthly`), multi-cycle free offer (`billingCycleCount > 1`), paid intro discount, all-zero offer, or empty Play Billing offers, *When* resolving offers and rendering UI, *Then* zero free-trial UI appears and ineligible fallback prefers the base-plan offer (`offerId == null`) and NEVER returns a trial `offerToken`.
- **AC-4 (9-Locale Parity & Visual Hygiene)**: *Given* all 9 locales (`en` + stress locale `de` at `360.dp`, Light & Dark), *When* tests and `SupporterCardsScreenshotTest` execute, *Then* zero missing keys, zero emojis, zero buzzwords, zero mid-word wraps (`Rule 8.5`), and all contract/manifest/duplicate-class checks pass 100%.

## 4. Verification Matrix (`TST-SET-086`, `TST-SET-117` `[Planned]`)
| Test ID | Target Suite | Scope & Assertions |
| :--- | :--- | :--- |
| `TST-SET-086.8` | `SupporterOfferSelectorTest.kt` (new pure-JVM) | Single-cycle `P30D`/`P1M` (`billingCycleCount == 1`) + paid renewal detection, `free-trial-30d` tie-break, multi-cycle/paid-intro/all-zero rejection, monthly/Pro/Pioneer/null-hydration suppression, base-plan (`offerId == null`) preference (never returning trial token when ineligible), `hasAnyEligibleYearlyTrial`, and `handlePlanSelection` `offerToken` dispatch + Debug/URL fallback. |
| `TST-SET-117.4` | `SupporterPlanCardHierarchyTest.kt` | Exact Silver-first `PLANS` order (`silver-yearly`..`bronze-monthly`), unchanged SKUs/prices/subtitles, hierarchy & garage-match invariants. |
| `TST-SET-117.5` | `SupporterCopyContractTest.kt`, `TranslationParityTest.kt`, `SwapOrUpgradeDialogContractTest.kt` | 9-locale parity, `%1$s` placeholder check on `supporter_trial_renewal_subtitle`, zero emojis (`ATT-5400`), zero buzzwords (`ATT-5659`), existing dialog copy intact. |
| `TST-SET-117.6` | `SupporterTrialUiTest.kt` (new Robolectric Compose) & `SupporterCardsScreenshotTest.kt` | Behavioral Compose assertions for trial badge, unified `formattedRenewalPrice` subtitle (`softWrap = true`), Frame-0 `isPioneerState == null` suppression, `SwapOrUpgradeDialog` & `KeepTwoSensorsBottomSheet` trial hints, plus `Rule 8.5` Light/Dark `en` & `de` `360.dp` PNG screenshots. |

## 5. 9-Locale String Resource Contract (`res/values*/strings_monetization.xml`)
| Key | Format Args | EN (`values/`) | DE (`values-de/`) |
| :--- | :---: | :--- | :--- |
| `supporter_free_trial_badge` | `0` | `30 days free` | `30 Tage kostenlos` |
| `supporter_trial_renewal_subtitle` | `%1$s` | `30 days free, then %1$s / year — cancel anytime in Google Play` | `30 Tage kostenlos, danach %1$s / Jahr – jederzeit in Google Play kündbar` |
| `supporter_trial_dialog_hint` | `0` | `Yearly Supporter plans include a 30-day free trial — cancel anytime in Google Play.` | `Jährliche Unterstützer-Abos enthalten 30 Tage kostenloses Testen – jederzeit in Google Play kündbar.` |
