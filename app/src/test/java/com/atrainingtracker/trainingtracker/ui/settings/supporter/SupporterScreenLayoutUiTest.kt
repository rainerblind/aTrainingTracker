/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.settings.supporter

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.ResolvedPlanOffer
import com.atrainingtracker.trainingtracker.monetization.SubscriptionOfferCandidate
import com.atrainingtracker.trainingtracker.monetization.SubscriptionPricingPhase
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingEvent
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingOfferProvider
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.monetization.SupporterTierOverride
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Behavioral Robolectric Compose UI verification for `SupporterScreenBody` layout, unified
 * Option A inline top-header icon geometry, and copy refinements across Light, Dark, AMOLED,
 * and stress locales (`de-rDE-w360dp`, `pl` at `130%`)
 * (`REQ-SET-086.4`, `REQ-SET-086.5`, `REQ-SET-086.7`, `REQ-SET-086.8`,
 * `TST-SET-086.9`, `TST-SET-086.10`, `ATT-9808`, `ATT-9858`).
 */
// Linked test specs: TST-SET-086
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1550dp-xhdpi")
class SupporterScreenLayoutUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun saveScreenshot(
        bitmap: Bitmap,
        fileName: String,
        outputDir: String = "app/build/outputs/att9858_screenshots"
    ) {
        val repoRoot = if (File("..", "app/build.gradle").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "$outputDir/$fileName")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("Screenshot must exist: ${outFile.absolutePath}", outFile.exists())
        assertTrue("Screenshot must be non-empty: ${outFile.absolutePath}", outFile.length() > 1024L)
    }

    private fun assertBadgeInsidePlanCard(badgeTag: String, planId: String) {
        val badgeBounds = composeTestRule.onNodeWithTag(badgeTag).assertIsDisplayed().getUnclippedBoundsInRoot()
        val cardBounds = composeTestRule.onNodeWithTag("supporter_plan_card_$planId").getUnclippedBoundsInRoot()
        assertTrue(
            "Badge '$badgeTag' ($badgeBounds) must sit inside card '$planId' ($cardBounds)",
            badgeBounds.left >= cardBounds.left &&
                badgeBounds.right <= cardBounds.right &&
                badgeBounds.top >= cardBounds.top &&
                badgeBounds.bottom <= cardBounds.bottom
        )
    }

    private fun sampleTrialOffers(): Map<String, ResolvedPlanOffer> =
        SupporterBasePlan.PLANS.associate { plan ->
            plan.basePlanId to if (plan.isYearly) {
                ResolvedPlanOffer(
                    basePlanId = plan.basePlanId,
                    offerToken = "trial-${plan.basePlanId}",
                    hasEligibleFreeTrial = true,
                    trialPeriodIso = "P30D",
                    formattedRenewalPrice = plan.priceFormatted,
                    offerId = "free-trial-30d"
                )
            } else {
                ResolvedPlanOffer(
                    basePlanId = plan.basePlanId,
                    offerToken = "base-${plan.basePlanId}",
                    hasEligibleFreeTrial = false,
                    formattedRenewalPrice = plan.priceFormatted
                )
            }
        }

    private fun assertWithinTolerance(label: String, actual: Dp, expected: Dp, tolerance: Dp = 2.dp) {
        val delta = abs(actual.value - expected.value)
        assertTrue(
            "$label expected $expected ± $tolerance but was $actual (delta=${delta}dp)",
            delta <= tolerance.value
        )
    }

    private fun assertInlineBannerGeometry(prefix: String, expectedSpineLeft: Dp) {
        val iconBounds = composeTestRule.onNodeWithTag("${prefix}_icon").getUnclippedBoundsInRoot()
        val titleBounds = composeTestRule.onNodeWithTag("${prefix}_title").getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule.onNodeWithTag("${prefix}_header").getUnclippedBoundsInRoot()
        val bodyBounds = composeTestRule.onNodeWithTag("${prefix}_body").getUnclippedBoundsInRoot()

        assertWithinTolerance("$prefix icon left spine", iconBounds.left, expectedSpineLeft)
        assertWithinTolerance("$prefix body left aligns with icon left (full width)", bodyBounds.left, iconBounds.left)
        assertTrue(
            "$prefix icon right (${iconBounds.right}) must sit to left of title (${titleBounds.left})",
            iconBounds.right <= titleBounds.left + 1.dp
        )
        assertTrue(
            "$prefix header bottom (${headerBounds.bottom}) must sit above body top (${bodyBounds.top})",
            headerBounds.bottom <= bodyBounds.top + 1.dp
        )
    }

    private fun assertAllFivePlanCardsOptionAGeometry(expectedSpineLeft: Dp, maxCtaHeight: Dp = 64.dp) {
        SupporterBasePlan.PLANS.forEach { plan ->
            val id = plan.basePlanId
            val iconBounds = composeTestRule.onNodeWithTag("supporter_plan_icon_$id").getUnclippedBoundsInRoot()
            val titleBounds = composeTestRule.onNodeWithTag("supporter_plan_title_$id").getUnclippedBoundsInRoot()
            val headerBounds = composeTestRule.onNodeWithTag("supporter_plan_header_$id").getUnclippedBoundsInRoot()
            val detailsBounds = composeTestRule.onNodeWithTag("supporter_plan_details_$id").getUnclippedBoundsInRoot()
            val ctaBounds = composeTestRule.onNodeWithTag("supporter_plan_cta_$id").getUnclippedBoundsInRoot()

            assertWithinTolerance("Plan $id icon left spine", iconBounds.left, expectedSpineLeft)
            assertWithinTolerance(
                "Plan $id details left aligns with icon left (no side gutter)",
                detailsBounds.left,
                iconBounds.left
            )
            assertTrue(
                "Plan $id icon right (${iconBounds.right}) must sit to left of title (${titleBounds.left})",
                iconBounds.right <= titleBounds.left + 1.dp
            )
            assertTrue(
                "Plan $id header bottom (${headerBounds.bottom}) must sit above details top (${detailsBounds.top})",
                headerBounds.bottom <= detailsBounds.top + 1.dp
            )
            assertTrue(
                "Plan $id details right (${detailsBounds.right}) must sit to left of CTA button (${ctaBounds.left})",
                detailsBounds.right <= ctaBounds.left + 1.dp
            )
            assertTrue(
                "Plan $id CTA button height (${ctaBounds.height}) must remain single-line (<= $maxCtaHeight)",
                ctaBounds.height <= maxCtaHeight
            )
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.9", "TST-SET-086.10")
    fun supporterScreenBody_enDark_omitsTrophyVaultAndPlacesFreeCoreAbovePlans_TST_SET_086_9() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val coreTitle = context.getString(R.string.supporter_core_invariant_title)
        val coreBody = context.getString(R.string.supporter_core_invariant_body)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.FREE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.GOLD,
                        resolvedOffers = sampleTrialOffers(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        // 1. Trophy Vault card must be completely absent
        composeTestRule.onNodeWithText("Trophy Vault", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Sporting Journey", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("🏆", substring = true).assertDoesNotExist()

        // 2. Clarified 100% Free Core card sits strictly above plans header & Silver plan
        composeTestRule.onNodeWithText(coreTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(coreBody).assertIsDisplayed()

        val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
        val coreBodyBounds = composeTestRule.onNodeWithTag("supporter_core_body").getUnclippedBoundsInRoot()
        val coreBounds = composeTestRule.onNodeWithTag("supporter_core_promise_card").getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule.onNodeWithTag("supporter_plans_section_header").getUnclippedBoundsInRoot()
        val firstPlanBounds = composeTestRule
            .onNodeWithTag("supporter_plan_card_${SupporterBasePlan.PLANS.first().basePlanId}")
            .getUnclippedBoundsInRoot()

        assertWithinTolerance("Core body left aligns with core icon", coreBodyBounds.left, coreIconBounds.left)
        assertTrue(
            "100% Free Core card bottom (${coreBounds.bottom}) must sit above Pay What You Want header top (${headerBounds.top})",
            coreBounds.bottom <= headerBounds.top
        )
        assertTrue(
            "Pay What You Want header bottom (${headerBounds.bottom}) must sit above first plan card top (${firstPlanBounds.top})",
            headerBounds.bottom <= firstPlanBounds.top
        )

        // 3. All 5 SupporterPlanCards conform to Option A inline top-header geometry
        assertAllFivePlanCardsOptionAGeometry(expectedSpineLeft = coreIconBounds.left)

        // 4. Active Gold Fuhrpark match promotes Gold and suppresses Silver's Recommended badge (ATT-10018)
        composeTestRule.onNodeWithTag("supporter_recommended_badge").assertDoesNotExist()
        assertBadgeInsidePlanCard(badgeTag = "supporter_garage_match_badge", planId = "gold-yearly")

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-9858_robo_en_dark_free_trials_360dp.png")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.9", "TST-SET-086.10")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1550dp-xhdpi")
    fun supporterScreenBody_deLight_pioneerInlineHeaderAndOptionAPlanCards_TST_SET_086_10() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val coreTitle = context.getString(R.string.supporter_core_invariant_title)
        val coreBody = context.getString(R.string.supporter_core_invariant_body)
        val pioneerTitle = context.getString(R.string.pioneer_badge_label_with_year, 2026)
        assertFalse("German Pioneer banner title must omit '★' prefix", pioneerTitle.contains("★"))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.DIAMOND,
                        isPioneerBanner = true,
                        isPioneerForTrial = true,
                        pioneerSinceYear = 2026,
                        qualifiedLeague = GarageLeague.NONE,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        // 1. Trophy Vault absent & Pioneer title omits literal star prefix
        composeTestRule.onNodeWithText("Schatzkammer", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("★", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText(pioneerTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(coreTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(coreBody).assertIsDisplayed()

        // 2. Unified Option A spine across PioneerStatusBanner, SupporterCorePromiseCard, and all 5 plan cards
        val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
        assertInlineBannerGeometry(prefix = "pioneer_banner", expectedSpineLeft = coreIconBounds.left)
        assertAllFivePlanCardsOptionAGeometry(expectedSpineLeft = coreIconBounds.left)

        val coreBounds = composeTestRule.onNodeWithTag("supporter_core_promise_card").getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule.onNodeWithTag("supporter_plans_section_header").getUnclippedBoundsInRoot()
        assertTrue(coreBounds.bottom <= headerBounds.top)

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-9858_robo_de_light_pioneer_360dp.png")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.10")
    fun supporterScreenBody_enAmoled_activeTierBannerAndOptionAPlanCards_TST_SET_086_10() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.SILVER,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.DIAMOND,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
        assertInlineBannerGeometry(prefix = "active_tier_banner", expectedSpineLeft = coreIconBounds.left)
        assertAllFivePlanCardsOptionAGeometry(expectedSpineLeft = coreIconBounds.left)

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-9858_robo_en_amoled_active_silver_360dp.png")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.10", "TST-UI-504")
    @Config(sdk = [34], qualifiers = "pl-w360dp-h1850dp-xhdpi")
    fun supporterScreenBody_plLight130Pct_optionANoCrampingOrWrap_TST_SET_086_10() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        SupporterScreenBody(
                            effectiveTier = SupporterTier.FREE,
                            isPioneerBanner = false,
                            isPioneerForTrial = false,
                            pioneerSinceYear = null,
                            qualifiedLeague = GarageLeague.GOLD,
                            resolvedOffers = sampleTrialOffers(),
                            preSelectedPlanId = null,
                            onSelectPlan = {}
                        )
                    }
                }
            }
        }

        val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
        assertAllFivePlanCardsOptionAGeometry(expectedSpineLeft = coreIconBounds.left, maxCtaHeight = 72.dp)

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-9858_robo_pl_light_130pct_360dp.png")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.10")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1850dp-xhdpi")
    fun supporterScreenBody_deDark130Pct_optionAPioneerAndPlans_TST_SET_086_10() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        SupporterScreenBody(
                            effectiveTier = SupporterTier.SILVER,
                            isPioneerBanner = true,
                            isPioneerForTrial = true,
                            pioneerSinceYear = 2026,
                            qualifiedLeague = GarageLeague.DIAMOND,
                            resolvedOffers = emptyMap(),
                            preSelectedPlanId = null,
                            onSelectPlan = {}
                        )
                    }
                }
            }
        }

        val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
        assertInlineBannerGeometry(prefix = "pioneer_banner", expectedSpineLeft = coreIconBounds.left)
        assertAllFivePlanCardsOptionAGeometry(expectedSpineLeft = coreIconBounds.left, maxCtaHeight = 72.dp)

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-9858_robo_de_dark_130pct_360dp.png")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.12")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1550dp-xhdpi")
    fun supporterScreenBody_deLight_freeWithGoldGarage_promotesGoldAndSuppressesSilverRecommended_TST_SET_086_12() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recommendedText = context.getString(R.string.supporter_recommended_badge)
        val garageMatchText = context.getString(R.string.supporter_garage_match_badge)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.FREE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.GOLD,
                        resolvedOffers = sampleTrialOffers(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("supporter_recommended_badge").assertDoesNotExist()
        composeTestRule.onNodeWithText(recommendedText).assertDoesNotExist()
        composeTestRule.onNodeWithText(garageMatchText).assertIsDisplayed()
        assertBadgeInsidePlanCard(badgeTag = "supporter_garage_match_badge", planId = "gold-yearly")

        val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
        assertAllFivePlanCardsOptionAGeometry(expectedSpineLeft = coreIconBounds.left)

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-10018_robo_de_light_gold_garage_360dp.png", "app/build/outputs/att10018_screenshots")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.12")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1550dp-xhdpi")
    fun supporterScreenBody_deDark_freeWithDiamondGarage_promotesDiamondAndSuppressesSilverRecommended_TST_SET_086_12() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recommendedText = context.getString(R.string.supporter_recommended_badge)
        val garageMatchText = context.getString(R.string.supporter_garage_match_badge)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.BRONZE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.DIAMOND,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("supporter_recommended_badge").assertDoesNotExist()
        composeTestRule.onNodeWithText(recommendedText).assertDoesNotExist()
        composeTestRule.onNodeWithText(garageMatchText).assertIsDisplayed()
        assertBadgeInsidePlanCard(badgeTag = "supporter_garage_match_badge", planId = "diamond-yearly")

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-10018_robo_de_dark_diamond_garage_360dp.png", "app/build/outputs/att10018_screenshots")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.12")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1550dp-xhdpi")
    fun supporterScreenBody_deLight_freeWithoutGarageMatch_preservesSilverRecommended_TST_SET_086_12() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recommendedText = context.getString(R.string.supporter_recommended_badge)
        val garageMatchText = context.getString(R.string.supporter_garage_match_badge)

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.FREE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.NONE,
                        resolvedOffers = sampleTrialOffers(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("supporter_garage_match_badge").assertDoesNotExist()
        composeTestRule.onNodeWithText(garageMatchText).assertDoesNotExist()
        composeTestRule.onNodeWithText(recommendedText).assertIsDisplayed()
        assertBadgeInsidePlanCard(badgeTag = "supporter_recommended_badge", planId = "silver-yearly")

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-10018_robo_de_light_silver_default_360dp.png", "app/build/outputs/att10018_screenshots")
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.12")
    fun supporterScreenBody_goldWithGoldGarage_suppressesBothRecommendationBadges_TST_SET_086_12() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.GOLD,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.GOLD,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        onSelectPlan = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("supporter_recommended_badge").assertDoesNotExist()
        composeTestRule.onNodeWithTag("supporter_garage_match_badge").assertDoesNotExist()
    }

    @Test
    @Tst("TST-UI-2811.3")
    @Config(sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
    fun supporterScreenBody_openSourceEditionDark_rendersExclusiveHeroAndOmitsPlayPlans_tstUi2811_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var sponsorsClicked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.OPEN_SOURCE,
                        isPioneerBanner = true,
                        isPioneerForTrial = true,
                        pioneerSinceYear = 2020,
                        qualifiedLeague = GarageLeague.DIAMOND,
                        resolvedOffers = sampleTrialOffers(),
                        preSelectedPlanId = null,
                        showOpenSourceEdition = true,
                        onOpenGitHubSponsors = { sponsorsClicked = true },
                        onSelectPlan = {}
                    )
                }
            }
        }

        // 1. Exclusive Open Source Smaragd Hero Card + GitHub Sponsors CTA displayed
        composeTestRule.onNodeWithTag("open_source_supporter_hero_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("open_source_hero_icon").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.supporter_open_source_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.supporter_open_source_body)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.supporter_open_source_sponsors_body)).assertIsDisplayed()
        val ctaBounds = composeTestRule.onNodeWithTag("open_source_sponsors_cta").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("GitHub Sponsors CTA must remain single-line (height=${ctaBounds.height})", ctaBounds.height <= 64.dp)

        // 2. All Play-only UI elements MUST be completely absent
        composeTestRule.onNodeWithTag("pioneer_status_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("active_tier_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("supporter_core_promise_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("supporter_plans_section_header").assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.supporter_screen_subtitle)).assertDoesNotExist()
        SupporterBasePlan.PLANS.forEach { plan ->
            composeTestRule.onNodeWithTag("supporter_plan_card_${plan.basePlanId}").assertDoesNotExist()
        }

        // 3. Voluntary GitHub Sponsors button invokes callback
        composeTestRule.onNodeWithTag("open_source_sponsors_cta").performClick()
        assertTrue("Clicking GitHub Sponsors CTA must invoke callback", sponsorsClicked)

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-10384_supporter_open_source_en_dark_360dp.png", "app/build/outputs/att10384_screenshots")
    }

    @Test
    @Tst("TST-UI-2811.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h780dp-xhdpi")
    fun supporterScreenBody_openSourceEditionDeLight130Pct_singleLineCtaAndCleanWrap_tstUi2811_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        SupporterScreenBody(
                            effectiveTier = SupporterTier.OPEN_SOURCE,
                            isPioneerBanner = false,
                            isPioneerForTrial = false,
                            pioneerSinceYear = null,
                            qualifiedLeague = GarageLeague.NONE,
                            resolvedOffers = emptyMap(),
                            preSelectedPlanId = null,
                            showOpenSourceEdition = true,
                            onOpenGitHubSponsors = {},
                            onSelectPlan = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("open_source_supporter_hero_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.supporter_open_source_title)).assertIsDisplayed()
        val ctaBounds = composeTestRule.onNodeWithTag("open_source_sponsors_cta").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("German 130% CTA must remain single-line (height=${ctaBounds.height})", ctaBounds.height <= 72.dp)
        composeTestRule.onNodeWithTag("supporter_core_promise_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("supporter_plans_section_header").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-10384_supporter_open_source_de_light_130pct_360dp.png", "app/build/outputs/att10384_screenshots")
    }

    @Test
    @Tst("TST-UI-2811.3")
    @Config(sdk = [34], qualifiers = "pl-w360dp-h780dp-xhdpi")
    fun supporterScreenBody_openSourceEditionPlLight130Pct_singleLineCtaAndCleanWrap_tstUi2811_3() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        SupporterScreenBody(
                            effectiveTier = SupporterTier.OPEN_SOURCE,
                            isPioneerBanner = false,
                            isPioneerForTrial = false,
                            pioneerSinceYear = null,
                            qualifiedLeague = GarageLeague.NONE,
                            resolvedOffers = emptyMap(),
                            preSelectedPlanId = null,
                            showOpenSourceEdition = true,
                            onOpenGitHubSponsors = {},
                            onSelectPlan = {}
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("open_source_supporter_hero_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.supporter_open_source_title)).assertIsDisplayed()
        val ctaBounds = composeTestRule.onNodeWithTag("open_source_sponsors_cta").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Polish 130% CTA must remain single-line (height=${ctaBounds.height})", ctaBounds.height <= 72.dp)
        composeTestRule.onNodeWithTag("supporter_core_promise_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("supporter_plans_section_header").assertDoesNotExist()

        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-10384_supporter_open_source_pl_light_130pct_360dp.png", "app/build/outputs/att10384_screenshots")
    }

    @Test
    @Tst("TST-UI-2811.3")
    @Config(sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
    fun supporterScreenBody_openSourceEditionAmoled_andPlayModeGuardrail_tstUi2811_3() {
        // 1. AMOLED Open Source edition visual capture
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.OPEN_SOURCE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.NONE,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        showOpenSourceEdition = true,
                        onOpenGitHubSponsors = {},
                        onSelectPlan = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("open_source_supporter_hero_card").assertIsDisplayed()
        val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
        saveScreenshot(bmp, "ATT-10384_supporter_open_source_en_amoled_360dp.png", "app/build/outputs/att10384_screenshots")
    }

    @Test
    @Tst("TST-UI-2811.3")
    fun supporterScreenBody_playModeGuardrail_neverRendersOpenSourceCardOrGitHubSponsors_tstUi2811_3() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SupporterScreenBody(
                        effectiveTier = SupporterTier.FREE,
                        isPioneerBanner = false,
                        isPioneerForTrial = false,
                        pioneerSinceYear = null,
                        qualifiedLeague = GarageLeague.NONE,
                        resolvedOffers = emptyMap(),
                        preSelectedPlanId = null,
                        showOpenSourceEdition = false,
                        onOpenGitHubSponsors = {},
                        onSelectPlan = {}
                    )
                }
            }
        }
        composeTestRule.onNodeWithTag("open_source_supporter_hero_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("open_source_sponsors_cta").assertDoesNotExist()
        composeTestRule.onNodeWithText("GitHub", substring = true, ignoreCase = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("supporter_core_promise_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("supporter_plans_section_header").assertIsDisplayed()
    }

    @Test
    @Tst("TST-UI-2811.3")
    fun openGitHubSponsorsPage_playGuardrailDisallowed_neverStartsActivity_tstUi2811_3() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val startedIntents = mutableListOf<android.content.Intent>()
        val recordingContext = object : android.content.ContextWrapper(baseContext) {
            override fun startActivity(intent: android.content.Intent) {
                startedIntents.add(intent)
            }
        }

        openGitHubSponsorsPage(recordingContext, allowExternalSponsorLink = false)

        assertTrue(
            "Play guardrail (allowExternalSponsorLink = false) must perform 0 startActivity calls",
            startedIntents.isEmpty()
        )
    }

    @Test
    @Tst("TST-UI-2811.3")
    fun openGitHubSponsorsPage_allowed_launchesGitHubSponsorsViewIntent_tstUi2811_3() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val startedIntents = mutableListOf<android.content.Intent>()
        val recordingContext = object : android.content.ContextWrapper(baseContext) {
            override fun startActivity(intent: android.content.Intent) {
                startedIntents.add(intent)
            }
        }

        openGitHubSponsorsPage(recordingContext, allowExternalSponsorLink = true)

        assertEquals("Must start exactly one browser intent", 1, startedIntents.size)
        assertEquals(android.content.Intent.ACTION_VIEW, startedIntents.single().action)
        assertEquals("https://github.com/sponsors/rainerblind", startedIntents.single().data?.toString())
    }

    @Test
    @Tst("TST-UI-2811.3")
    fun openGitHubSponsorsPage_activityNotFound_showsToastFallbackWithoutCrashing_tstUi2811_3() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val throwingContext = object : android.content.ContextWrapper(baseContext) {
            override fun startActivity(intent: android.content.Intent) {
                throw android.content.ActivityNotFoundException("No browser installed")
            }
        }

        openGitHubSponsorsPage(throwingContext, allowExternalSponsorLink = true)

        assertEquals(
            baseContext.getString(R.string.supporter_open_source_sponsors_cta),
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
        )
    }

    private fun trialCapableOfferProvider(): SupporterBillingOfferProvider {
        val trialOffers = listOf(
            SubscriptionOfferCandidate(
                basePlanId = "silver-yearly",
                offerId = "free-trial-30d",
                offerToken = "trial-silver-token",
                pricingPhases = listOf(
                    SubscriptionPricingPhase(0L, "0,00 €", "P30D", billingCycleCount = 1),
                    SubscriptionPricingPhase(24_990_000L, "24,99 €", "P1Y", billingCycleCount = 0)
                )
            ),
            SubscriptionOfferCandidate(
                basePlanId = "silver-yearly",
                offerId = null,
                offerToken = "base-silver-token",
                pricingPhases = listOf(
                    SubscriptionPricingPhase(24_990_000L, "24,99 €", "P1Y", billingCycleCount = 0)
                )
            )
        )
        return object : SupporterBillingOfferProvider {
            override val subscriptionOffers = MutableStateFlow(trialOffers)
            override val activeBasePlanId = MutableStateFlow<String?>(null)
            override val billingEvents = MutableSharedFlow<SupporterBillingEvent>()
            override fun refreshOffers() = Unit
            override fun refreshPurchases() = Unit
            override fun launchSubscriptionFlow(
                activity: android.app.Activity,
                plan: SupporterBasePlan,
                effectiveTier: SupporterTier,
                isPioneer: Boolean
            ): Boolean = false
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1550dp-xhdpi")
    fun supporterScreen_preCutoffZeroWorkouts_showsPlainPioneerWithoutTrialAndWithoutPersisting_TST_SET_085_7() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns flowOf(false)
            every { pioneerSinceYear } returns flowOf(null)
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val mockDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true) {
            every { hasPioneerEarlyAdopterWorkout() } returns false
            every { getEarliestWorkoutYear() } returns null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val manager = ProFeatureManager.createForTesting(
            context = context,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = mockDb,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { 1801439999_000L } // 2027-01-31 23:59:59 UTC
        )
        SettingsDataStore.setInstanceForTesting(mockSettings)
        ProFeatureManager.setInstanceForTesting(manager)
        SupporterBillingClient.setInstanceForTesting(trialCapableOfferProvider())

        try {
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = false) {
                    SupporterScreen(onNavigateBack = {})
                }
            }

            composeTestRule.onNodeWithTag("pioneer_status_banner").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pioneer_banner_title").assertIsDisplayed()
            composeTestRule.onNodeWithText("Pioneer", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("Seit", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeTestRule.onNodeWithText("31.01.2027", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("früheren Version", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeTestRule.onNodeWithText("30 Tage kostenlos", substring = true).assertDoesNotExist()
            coVerify(exactly = 0) { mockSettings.setIsPioneerEarlyAdopter(true) }

            val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
            assertInlineBannerGeometry(prefix = "pioneer_banner", expectedSpineLeft = coreIconBounds.left)

            val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
            saveScreenshot(
                bmp,
                "ATT-10841_robo_de_light_pre_cutoff_pioneer_360dp.png",
                "app/build/outputs/att10841_screenshots"
            )
        } finally {
            scope.cancel()
            SupporterBillingClient.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            SettingsDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.8")
    @Config(sdk = [34], qualifiers = "w360dp-h1550dp-xhdpi")
    fun supporterScreen_preCutoffZeroWorkouts_enDark_showsTailoredCopyAndCapturesScreenshot_TST_SET_085_8() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns flowOf(false)
            every { pioneerSinceYear } returns flowOf(null)
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val mockDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true) {
            every { hasPioneerEarlyAdopterWorkout() } returns false
            every { getEarliestWorkoutYear() } returns null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val manager = ProFeatureManager.createForTesting(
            context = context,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = mockDb,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { 1801439999_000L } // 2027-01-31 23:59:59 UTC
        )
        SettingsDataStore.setInstanceForTesting(mockSettings)
        ProFeatureManager.setInstanceForTesting(manager)
        SupporterBillingClient.setInstanceForTesting(trialCapableOfferProvider())

        try {
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = true) {
                    SupporterScreen(onNavigateBack = {})
                }
            }

            composeTestRule.onNodeWithTag("pioneer_status_banner").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pioneer_banner_title").assertIsDisplayed()
            composeTestRule.onNodeWithText("Pioneer", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("2027-01-31", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("earlier version", substring = true, useUnmergedTree = true).assertDoesNotExist()
            composeTestRule.onNodeWithText("30 days free", substring = true).assertDoesNotExist()

            val coreIconBounds = composeTestRule.onNodeWithTag("supporter_core_icon").getUnclippedBoundsInRoot()
            assertInlineBannerGeometry(prefix = "pioneer_banner", expectedSpineLeft = coreIconBounds.left)

            val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
            saveScreenshot(
                bmp,
                "ATT-10841_robo_en_dark_pre_cutoff_pioneer_360dp.png",
                "app/build/outputs/att10841_screenshots"
            )
        } finally {
            scope.cancel()
            SupporterBillingClient.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            SettingsDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.8")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1550dp-xhdpi")
    fun supporterScreen_preCutoffZeroWorkouts_deDark_showsTailoredCopyAndCapturesScreenshot_TST_SET_085_8() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns flowOf(false)
            every { pioneerSinceYear } returns flowOf(null)
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val mockDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true) {
            every { hasPioneerEarlyAdopterWorkout() } returns false
            every { getEarliestWorkoutYear() } returns null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val manager = ProFeatureManager.createForTesting(
            context = context,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = mockDb,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { 1801439999_000L } // 2027-01-31 23:59:59 UTC
        )
        SettingsDataStore.setInstanceForTesting(mockSettings)
        ProFeatureManager.setInstanceForTesting(manager)
        SupporterBillingClient.setInstanceForTesting(trialCapableOfferProvider())

        try {
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = true) {
                    SupporterScreen(onNavigateBack = {})
                }
            }

            composeTestRule.onNodeWithTag("pioneer_status_banner").assertIsDisplayed()
            composeTestRule.onNodeWithText("31.01.2027", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("früheren Version", substring = true, useUnmergedTree = true).assertDoesNotExist()

            val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
            saveScreenshot(
                bmp,
                "ATT-10841_robo_de_dark_pre_cutoff_pioneer_360dp.png",
                "app/build/outputs/att10841_screenshots"
            )
        } finally {
            scope.cancel()
            SupporterBillingClient.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            SettingsDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.8")
    @Config(sdk = [34], qualifiers = "w360dp-h1550dp-xhdpi")
    fun supporterScreen_preCutoffZeroWorkouts_enLight_capturesScreenshot_andPermanentShowsThankYou_TST_SET_085_8() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns flowOf(false)
            every { pioneerSinceYear } returns flowOf(null)
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val mockDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true) {
            every { hasPioneerEarlyAdopterWorkout() } returns false
            every { getEarliestWorkoutYear() } returns null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val manager = ProFeatureManager.createForTesting(
            context = context,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = mockDb,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { 1801439999_000L } // 2027-01-31 23:59:59 UTC
        )
        SettingsDataStore.setInstanceForTesting(mockSettings)
        ProFeatureManager.setInstanceForTesting(manager)
        SupporterBillingClient.setInstanceForTesting(trialCapableOfferProvider())

        try {
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = false) {
                    SupporterScreen(onNavigateBack = {})
                }
            }

            composeTestRule.onNodeWithText("2027-01-31", substring = true, useUnmergedTree = true).assertIsDisplayed()
            val bmp = composeTestRule.onNodeWithTag("supporter_screen_body").captureToImage().asAndroidBitmap()
            saveScreenshot(
                bmp,
                "ATT-10841_robo_en_light_pre_cutoff_pioneer_360dp.png",
                "app/build/outputs/att10841_screenshots"
            )
        } finally {
            scope.cancel()
            SupporterBillingClient.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            SettingsDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.8")
    fun supporterScreen_permanentPioneer_preservesThankYouBodyCopy_TST_SET_085_8() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns flowOf(true)
            every { pioneerSinceYear } returns flowOf(2024)
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.AUTO)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val mockDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true) {
            every { hasPioneerEarlyAdopterWorkout() } returns true
            every { getEarliestWorkoutYear() } returns 2024
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val manager = ProFeatureManager.createForTesting(
            context = context,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = mockDb,
            coroutineScope = scope,
            isDebugBuild = false,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { 1801439999_000L }
        )
        SettingsDataStore.setInstanceForTesting(mockSettings)
        ProFeatureManager.setInstanceForTesting(manager)
        SupporterBillingClient.setInstanceForTesting(trialCapableOfferProvider())

        try {
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = false) {
                    SupporterScreen(onNavigateBack = {})
                }
            }

            composeTestRule.onNodeWithText("Pioneer (Since 2024)", useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("earlier version", substring = true, useUnmergedTree = true).assertIsDisplayed()
            composeTestRule.onNodeWithText("2027-01-31", substring = true, useUnmergedTree = true).assertDoesNotExist()
        } finally {
            scope.cancel()
            SupporterBillingClient.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            SettingsDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.7")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1550dp-xhdpi")
    fun supporterScreen_preCutoffDebugForceFree_overridesToFreeAndShowsTrialBadge_TST_SET_085_7() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mockSettings = mockk<SettingsDataStore>(relaxed = true) {
            every { isPioneerEarlyAdopter } returns flowOf(false)
            every { pioneerSinceYear } returns flowOf(null)
            every { supporterTierOverride } returns flowOf(SupporterTierOverride.FORCE_FREE)
            every { supporterTier } returns flowOf(SupporterTier.FREE)
        }
        val mockDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true) {
            every { hasPioneerEarlyAdopterWorkout() } returns false
            every { getEarliestWorkoutYear() } returns null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val manager = ProFeatureManager.createForTesting(
            context = context,
            settingsDataStore = mockSettings,
            workoutSummariesDatabaseManager = mockDb,
            coroutineScope = scope,
            isDebugBuild = true,
            ioDispatcher = Dispatchers.Unconfined,
            isOpenSourceBuild = false,
            nowMillisProvider = { 1801439999_000L } // 2027-01-31 23:59:59 UTC
        )
        SettingsDataStore.setInstanceForTesting(mockSettings)
        ProFeatureManager.setInstanceForTesting(manager)
        SupporterBillingClient.setInstanceForTesting(trialCapableOfferProvider())

        try {
            composeTestRule.setContent {
                ATrainingTrackerTheme(darkTheme = false) {
                    SupporterScreen(onNavigateBack = {})
                }
            }

            composeTestRule.onNodeWithTag("pioneer_status_banner").assertDoesNotExist()
            composeTestRule.onNodeWithText("30 Tage kostenlos", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            scope.cancel()
            SupporterBillingClient.setInstanceForTesting(null)
            ProFeatureManager.setInstanceForTesting(null)
            SettingsDataStore.setInstanceForTesting(null)
        }
    }

    @Test
    @Tst("TST-SET-088.7")
    fun garageUpgradeNudgeDialog_rendersStatsAndDispatchesUpgradeAndDismiss_tstSet088_7() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var upgradedPlanId: String? = null
        var dismissed = false
        val event = com.atrainingtracker.trainingtracker.monetization.GarageNudgeEvent(
            league = GarageLeague.GOLD,
            stats = com.atrainingtracker.trainingtracker.monetization.GarageStats(
                bikeCount = 3,
                shoeCount = 2,
                sensorCount = 5,
                powerMeterCount = 2,
                isStravaSubscriber = false
            ),
            recommendedPlanId = "gold-yearly",
            currentTier = SupporterTier.SILVER
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                GarageUpgradeNudgeDialog(
                    event = event,
                    onUpgrade = { upgradedPlanId = it },
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.garage_detector_dialog_title_gold))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.garage_detector_action_upgrade_gold))
            .performClick()
        composeTestRule.waitForIdle()
        org.junit.Assert.assertEquals("gold-yearly", upgradedPlanId)

        composeTestRule.onNodeWithText(context.getString(R.string.garage_detector_action_dismiss))
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }
}
