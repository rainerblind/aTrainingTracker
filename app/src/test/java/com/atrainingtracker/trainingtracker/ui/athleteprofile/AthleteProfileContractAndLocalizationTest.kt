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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes
import com.atrainingtracker.trainingtracker.ui.navigation.createDrawerGroups
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract & 9-Language Localization Parity tests for `ATT-3704` (`REQ-UI-391.1`, `REQ-UI-391.5`, `TST-UI-354.3`).
 */
// Linked test specs: TST-UI-359, TST-UI-368
class AthleteProfileContractAndLocalizationTest {

    private fun resolveModuleRoot(): File {
        val userDir = File(System.getProperty("user.dir") ?: ".")
        return if (File(userDir, "src/main/res").exists()) {
            userDir
        } else {
            File(userDir, "app")
        }
    }

    @Test
    fun `NavRoutes and AppNavigationDrawer map drawer_athlete_profile bidirectionally`() {
        assertEquals(NavRoutes.ATHLETE_PROFILE, NavRoutes.fromDrawerItemId(R.id.drawer_athlete_profile))
        assertEquals(R.id.drawer_athlete_profile, NavRoutes.toDrawerItemId(NavRoutes.ATHLETE_PROFILE))

        val groups = createDrawerGroups(R.string.tab_start)
        val trainingGroup = groups.first { it.titleRes == R.string.drawer__training }
        assertTrue(
            "drawer__training group must contain drawer_athlete_profile as its 4th item above drawer_races_epics (REQ-UI-513.1, ATT-9774)",
            trainingGroup.items.getOrNull(3)?.let {
                it.id == R.id.drawer_athlete_profile &&
                    it.iconRes == R.drawable.ic_athlete_profile &&
                    it.titleRes == R.string.drawer_athlete_profile
            } == true
        )
    }

    @Test
    fun `ic_athlete_profile vector drawable exists and uses true curved geometric primitives (Rule 37)`() {
        val drawableFile = File(resolveModuleRoot(), "src/main/res/drawable/ic_athlete_profile.xml")
        assertTrue("ic_athlete_profile.xml must exist", drawableFile.exists())
        val xml = drawableFile.readText()
        assertTrue("ic_athlete_profile.xml must be a <vector>", xml.contains("<vector"))
        assertTrue(
            "ic_athlete_profile.xml must use curved SVG primitives (A or C) per Rule 37",
            Regex("""[ACac]\s*[\d.-]""").containsMatchIn(xml)
        )
    }

    @Test
    fun `all 9 locales contain Athlete Profile strings with matching positional format specifiers`() {
        val locales = listOf(
            "values",
            "values-de",
            "values-es",
            "values-fr",
            "values-it",
            "values-ja",
            "values-nl",
            "values-pl",
            "values-pt"
        )
        val requiredKeys = listOf(
            "drawer_athlete_profile",
            "drawer_fitness_physiology",
            "fitness_tab_pmc",
            "fitness_tab_hrv",
            "fitness_tab_body",
            "fitness_tab_cardio_power",
            "pmc_disabled_guidance",
            "athlete_profile_title",
            "athlete_profile_tab_profile",
            "athlete_profile_add_entry",
            "athlete_profile_edit_entry",
            "athlete_profile_metric_weight",
            "athlete_profile_metric_hr_rest",
            "athlete_profile_metric_ftp",
            "athlete_profile_metric_w_per_kg",
            "athlete_profile_chart_title",
            "athlete_profile_range_1m",
            "athlete_profile_range_3m",
            "athlete_profile_range_6m",
            "athlete_profile_range_1y",
            "athlete_profile_range_all",
            "athlete_profile_history_title",
            "athlete_profile_filter_all",
            "athlete_profile_empty_chart",
            "athlete_profile_empty_history",
            "athlete_profile_date_label",
            "athlete_profile_value_label",
            "athlete_profile_delete_title",
            "athlete_profile_delete_message",
            "w_prime_bal",
            "w_prime_bal_short",
            "athlete_profile_metric_cp",
            "athlete_profile_metric_w_prime",
            "athlete_profile_cp_estimator_title",
            "athlete_profile_cp_estimator_short_power",
            "athlete_profile_cp_estimator_short_sec",
            "athlete_profile_cp_estimator_long_power",
            "athlete_profile_cp_estimator_long_sec",
            "athlete_profile_cp_estimator_apply",
            "workout_w_prime_bal_min_format",
            "workout_w_prime_empty_tank",
            "efficiency_factor_short",
            "aerobic_decoupling_short",
            "workout_ef_pwhr_format",
            "workout_ef_pahr_format",
            "workout_ef_only_pw_format",
            "workout_ef_only_pa_format",
            "workout_decoupling_coupled",
            "workout_decoupling_drift",
            "athlete_profile_pmc_title",
            "athlete_profile_pmc_ctl_label",
            "athlete_profile_pmc_atl_label",
            "athlete_profile_pmc_tsb_label",
            "athlete_profile_pmc_acwr_label",
            "athlete_profile_pmc_ramp_label",
            "athlete_profile_pmc_ramp_format",
            "athlete_profile_pmc_ramp_warning",
            "athlete_profile_pmc_zone_fresh",
            "athlete_profile_pmc_zone_neutral",
            "athlete_profile_pmc_zone_optimal",
            "athlete_profile_pmc_zone_fatigue",
            "athlete_profile_pmc_acwr_under",
            "athlete_profile_pmc_acwr_sweet_spot",
            "athlete_profile_pmc_acwr_caution",
            "athlete_profile_pmc_acwr_danger",
            "athlete_profile_pmc_acwr_building_base",
            "athlete_profile_pmc_empty",
            "workout_power_metrics_np_format",
            "workout_power_metrics_if_format",
            "workout_power_metrics_tss_format",
            "workout_power_metrics_work_format",
            "workout_power_metrics_wkg_format",
            "workout_power_metrics_vi_format"
        )

        val root = resolveModuleRoot()
        for (locale in locales) {
            val file = File(root, "src/main/res/$locale/strings.xml")
            assertTrue("Missing strings.xml for $locale", file.exists())
            val content = file.readText()
            for (key in requiredKeys) {
                assertTrue(
                    "Missing string key '$key' in $locale/strings.xml",
                    content.contains("""name="$key"""")
                )
            }
            // Verify positional specifiers in athlete_profile_delete_message
            val deleteMsgRegex = Regex("""<string name="athlete_profile_delete_message">([^<]+)</string>""")
            val match = deleteMsgRegex.find(content)
            assertTrue("athlete_profile_delete_message not matched in $locale", match != null)
            val text = match!!.groupValues[1]
            assertTrue("$locale athlete_profile_delete_message must contain %1\$s", text.contains("%1\$s"))
            assertTrue("$locale athlete_profile_delete_message must contain %2\$s", text.contains("%2\$s"))
            assertTrue("$locale athlete_profile_delete_message must contain %3\$s", text.contains("%3\$s"))

            // Verify positional specifiers in workout_w_prime_bal_min_format
            val wPrimeFmtRegex = Regex("""<string name="workout_w_prime_bal_min_format">([^<]+)</string>""")
            val wPrimeMatch = wPrimeFmtRegex.find(content)
            assertTrue("workout_w_prime_bal_min_format not matched in $locale", wPrimeMatch != null)
            val wPrimeText = wPrimeMatch!!.groupValues[1]
            assertTrue("$locale workout_w_prime_bal_min_format must contain %1\$.1f", wPrimeText.contains("%1\$.1f"))
            assertTrue("$locale workout_w_prime_bal_min_format must contain %2\$.0f", wPrimeText.contains("%2\$.0f"))

            // Verify positional specifiers in workout_ef_pwhr_format and workout_ef_pahr_format
            for (efKey in listOf("workout_ef_pwhr_format", "workout_ef_pahr_format")) {
                val efRegex = Regex("""<string name="$efKey">([^<]+)</string>""")
                val efMatch = efRegex.find(content)
                assertTrue("$efKey not matched in $locale", efMatch != null)
                val efText = efMatch!!.groupValues[1]
                assertTrue("$locale $efKey must contain %1\$.2f", efText.contains("%1\$.2f"))
                assertTrue("$locale $efKey must contain %2\$.1f", efText.contains("%2\$.1f"))
            }

            // Verify positional specifier in athlete_profile_pmc_ramp_format
            val rampRegex = Regex("""<string name="athlete_profile_pmc_ramp_format">([^<]+)</string>""")
            val rampMatch = rampRegex.find(content)
            assertTrue("athlete_profile_pmc_ramp_format not matched in $locale", rampMatch != null)
            val rampText = rampMatch!!.groupValues[1]
            assertTrue("$locale athlete_profile_pmc_ramp_format must contain %1\$+.1f", rampText.contains("%1\$+.1f"))

            // Verify positional specifiers in workout_power_metrics_*
            for (intPwrKey in listOf("workout_power_metrics_np_format", "workout_power_metrics_tss_format", "workout_power_metrics_work_format")) {
                val pwrRegex = Regex("""<string name="$intPwrKey">([^<]+)</string>""")
                val pwrMatch = pwrRegex.find(content)
                assertTrue("$intPwrKey not matched in $locale", pwrMatch != null)
                assertTrue("$locale $intPwrKey must contain %1\$.0f", pwrMatch!!.groupValues[1].contains("%1\$.0f"))
            }
            for (decPwrKey in listOf("workout_power_metrics_if_format", "workout_power_metrics_wkg_format", "workout_power_metrics_vi_format")) {
                val pwrRegex = Regex("""<string name="$decPwrKey">([^<]+)</string>""")
                val pwrMatch = pwrRegex.find(content)
                assertTrue("$decPwrKey not matched in $locale", pwrMatch != null)
                assertTrue("$locale $decPwrKey must contain %1\$.2f", pwrMatch!!.groupValues[1].contains("%1\$.2f"))
            }
        }
    }

    @Test
    fun `AthleteProfileScreen applies WindowInsets navigationBars to LazyColumn bottom contentPadding and hosts 4 Profile and Zones tabs (Rule 41, REQ-UI-397)`() {
        val screenFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileScreen.kt"
        )
        assertTrue("AthleteProfileScreen.kt must exist", screenFile.exists())
        val source = screenFile.readText()

        assertTrue(
            "AthleteProfileScreen.kt must import WindowInsets",
            source.contains("import androidx.compose.foundation.layout.WindowInsets")
        )
        assertTrue(
            "AthleteProfileScreen.kt must import asPaddingValues",
            source.contains("import androidx.compose.foundation.layout.asPaddingValues")
        )
        assertTrue(
            "AthleteProfileScreen.kt must import navigationBars",
            source.contains("import androidx.compose.foundation.layout.navigationBars")
        )
        assertTrue(
            "AthleteProfileContent must compute navBarBottomPadding from WindowInsets.navigationBars",
            source.contains("val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()")
        )
        assertTrue(
            "AthleteProfileContent LazyColumn must apply bottom = 16.dp + navBarBottomPadding in contentPadding (Rule 41)",
            source.contains("bottom = 16.dp + navBarBottomPadding")
        )
        assertTrue(
            "AthleteProfileContent header row must retain .statusBarsPadding()",
            source.contains(".statusBarsPadding()")
        )
        assertTrue(
            "AthleteProfileContent must host PrimaryScrollableTabRow and HorizontalPager for Fitness & Physiology hub tabs (REQ-UI-513.4)",
            source.contains("PrimaryScrollableTabRow(") && source.contains("HorizontalPager(")
        )
        assertTrue(
            "AthleteProfileContent must include all 5 analytical hub tab titles (Body, PMC, HRV, MMP, Cardio-Power) (REQ-UI-513.4, REQ-SET-138.2)",
            source.contains("R.string.fitness_tab_pmc") &&
                source.contains("R.string.fitness_tab_hrv") &&
                source.contains("R.string.fitness_tab_body") &&
                source.contains("R.string.fitness_tab_mmp") &&
                source.contains("R.string.fitness_tab_cardio_power")
        )
        val collectorsFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileTabCollectors.kt"
        )
        assertTrue("AthleteProfileTabCollectors.kt must exist", collectorsFile.exists())
        val combinedHubSource = source + "\n" + collectorsFile.readText()
        assertTrue(
            "AthleteProfileContent must embed HrvReadinessTrendCard and Morning HRV measurement CTA (REQ-UI-513.4)",
            combinedHubSource.contains("HrvReadinessTrendCard(") &&
                combinedHubSource.contains("R.string.hrv_measure_morning_cta") &&
                combinedHubSource.contains("R.string.hrv_empty_onboarding_title")
        )
        val zonesFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/settings/zones/ZoneSettingsScreen.kt"
        )
        assertTrue("ZonesSettingsActivity.kt must exist", zonesFile.exists())
        val zonesSource = zonesFile.readText()
        assertTrue(
            "ZoneSettingsScreen must embed ZoneProfileTabContent for HR_RUN, HR_BIKE, and PWR_BIKE (REQ-UI-513.5)",
            zonesSource.contains("ZoneProfileTabContent(") &&
                zonesSource.contains("ZoneType.HR_RUN") &&
                zonesSource.contains("ZoneType.HR_BIKE") &&
                zonesSource.contains("ZoneType.PWR_BIKE")
        )
        val pmcCardFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/PerformanceManagementChartCard.kt"
        )
        assertTrue("PerformanceManagementChartCard.kt must exist (REQ-UI-2791.6)", pmcCardFile.exists())
        val pmcCardSource = pmcCardFile.readText()
        assertTrue(
            "AthleteProfileScreen.kt must invoke PerformanceManagementChartCard and PerformanceManagementChartCard.kt must define it alongside PerformanceManagementChartCanvas (REQ-UI-401.3, REQ-UI-2791.6)",
            source.contains("PerformanceManagementChartCard(") &&
                pmcCardSource.contains("fun PerformanceManagementChartCard(") &&
                pmcCardSource.contains("fun PerformanceManagementChartCanvas(")
        )

        val detailsFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/components/workoutdetails/WorkoutDetails.kt"
        )
        assertTrue("WorkoutDetails.kt must exist", detailsFile.exists())
        val detailsSource = detailsFile.readText()
        assertTrue(
            "WorkoutDetails.kt must render Section 5.10 grouped rows without FlowRow pill badges (REQ-UI-402.2, REQ-UI-404)",
            !detailsSource.contains("FlowRow(") &&
                !detailsSource.contains("surfaceContainerHighest") &&
                detailsSource.contains("fun WorkoutDomainRow(") &&
                detailsSource.contains("PowerTrainingMetricsSection(") &&
                detailsSource.contains("AerobicEfficiencyRow(") &&
                detailsSource.contains("AnaerobicBatteryRow(") &&
                detailsSource.contains("R.string.workout_power_value_watts_format") &&
                detailsSource.contains("R.string.workout_power_value_if_format") &&
                detailsSource.contains("R.string.workout_power_value_tss_format") &&
                detailsSource.contains("R.string.workout_power_metrics_vi_format") &&
                !detailsSource.contains("R.string.workout_power_value_work_format") &&
                !detailsSource.contains("R.string.workout_power_metrics_wkg_format")
        )
    }

    @Test
    fun `AthleteProfileScreen adheres to REQ-UI-495 layout, localization, and PMC height contracts (TST-UI-495)`() {
        val screenFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileScreen.kt"
        )
        assertTrue("AthleteProfileScreen.kt must exist", screenFile.exists())
        val source = screenFile.readText()

        // TST-UI-495.1: Proportional pill weighting & 3.dp padding
        assertTrue(
            "Filter pills must use proportional length weighting to prevent truncation",
            source.contains("Modifier.weight(label.length.coerceIn(3, 9).toFloat())")
        )
        assertTrue(
            "CompactSelectorPill must bound horizontal padding to 3.dp",
            source.contains("modifier = Modifier.padding(horizontal = 3.dp, vertical = 6.dp)")
        )

        val pmcCardFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/PerformanceManagementChartCard.kt"
        )
        assertTrue("PerformanceManagementChartCard.kt must exist", pmcCardFile.exists())
        val pmcSource = pmcCardFile.readText()

        // TST-UI-495.2: Locale.getDefault() / currentLocale formatting without hardcoded Locale.US
        assertFalse(
            "AthleteProfileScreen and PerformanceManagementChartCard must not hardcode Locale.US for decimal number display",
            source.contains("Locale.US") || pmcSource.contains("Locale.US")
        )
        assertTrue(
            "AthleteProfileScreen must use Locale.getDefault() for value formatting",
            source.contains("Locale.getDefault()")
        )

        // TST-UI-495.3: Uniform PMC stat badge heights via IntrinsicSize.Min and .fillMaxHeight()
        assertTrue(
            "PMC stat badge rows must apply Modifier.height(IntrinsicSize.Min)",
            pmcSource.contains("height(IntrinsicSize.Min)")
        )
        assertTrue(
            "PmcStatBadge root Surface must apply fillMaxHeight()",
            pmcSource.contains("modifier.fillMaxHeight()")
        )

        // TST-UI-495.4: Dedicated PMC time-range selector
        assertTrue(
            "PerformanceManagementChartCard must render dedicated time-range selector",
            pmcSource.contains("selectedPmcTimeRange: MetricsTimeRange") &&
                pmcSource.contains("onSelectPmcTimeRange: (MetricsTimeRange) -> Unit")
        )
        val defaultUiState = AthleteProfileUiState()
        assertEquals(
            "AthleteProfileUiState must default selectedPmcTimeRange to THREE_MONTHS",
            MetricsTimeRange.THREE_MONTHS,
            defaultUiState.selectedPmcTimeRange
        )
        assertEquals(
            "AthletePmcTabUiState must default selectedPmcTimeRange to THREE_MONTHS",
            MetricsTimeRange.THREE_MONTHS,
            AthletePmcTabUiState().selectedPmcTimeRange
        )
        assertEquals(
            "Body & Thresholds selectedTimeRange default must remain ALL",
            MetricsTimeRange.ALL,
            defaultUiState.selectedTimeRange
        )
        assertEquals(
            "Cardio-Power selectedCardioTimeRange default must remain ALL",
            MetricsTimeRange.ALL,
            defaultUiState.selectedCardioTimeRange
        )
    }

    @Test
    fun `all 9 locales contain Morning HRV and empty state strings in strings_hrv (REQ-UI-513_6)`() {
        val locales = listOf(
            "values",
            "values-de",
            "values-es",
            "values-fr",
            "values-it",
            "values-ja",
            "values-nl",
            "values-pl",
            "values-pt"
        )
        val requiredHrvKeys = listOf(
            "hrv_measure_morning_cta",
            "hrv_empty_onboarding_title",
            "hrv_empty_onboarding_desc",
            "hrv_delete_entry_title",
            "hrv_delete_entry_confirm",
            "hrv_history_title",
            "fitness_tab_wellness",
            "wellness_log_morning_cta",
            "wellness_trend_title",
            "wellness_range_7d",
            "wellness_range_14d",
            "wellness_range_28d"
        )

        val root = resolveModuleRoot()
        for (locale in locales) {
            val file = File(root, "src/main/res/$locale/strings_hrv.xml")
            assertTrue("Missing strings_hrv.xml for $locale", file.exists())
            val content = file.readText()
            for (key in requiredHrvKeys) {
                assertTrue(
                    "Missing string key '$key' in $locale/strings_hrv.xml",
                    content.contains("""name="$key"""")
                )
            }
        }
    }

    @Test
    fun `resolveFitnessHubTabs resolves exact tab ordering and conditional presence for all permutations (REQ-UI-513_4, REQ-SET-138_2, REQ-HRV-056_1, TST-UI-513_3a)`() {
        // Permutations without MMP benchmarks (default hasMmpBenchmarks = false)
        assertEquals(
            listOf(
                R.string.fitness_tab_pmc,
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body,
                R.string.fitness_tab_cardio_power
            ),
            resolveFitnessHubTabs(enablePmcModel = true, enableCardioPowerDynamics = true)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body,
                R.string.fitness_tab_cardio_power
            ),
            resolveFitnessHubTabs(enablePmcModel = false, enableCardioPowerDynamics = true)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_pmc,
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body
            ),
            resolveFitnessHubTabs(enablePmcModel = true, enableCardioPowerDynamics = false)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body
            ),
            resolveFitnessHubTabs(enablePmcModel = false, enableCardioPowerDynamics = false)
        )

        // Permutations with MMP benchmarks (hasMmpBenchmarks = true -> MMP directly after Body & Thresholds)
        assertEquals(
            listOf(
                R.string.fitness_tab_pmc,
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body,
                R.string.fitness_tab_mmp,
                R.string.fitness_tab_cardio_power
            ),
            resolveFitnessHubTabs(enablePmcModel = true, enableCardioPowerDynamics = true, hasMmpBenchmarks = true)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body,
                R.string.fitness_tab_mmp,
                R.string.fitness_tab_cardio_power
            ),
            resolveFitnessHubTabs(enablePmcModel = false, enableCardioPowerDynamics = true, hasMmpBenchmarks = true)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_pmc,
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body,
                R.string.fitness_tab_mmp
            ),
            resolveFitnessHubTabs(enablePmcModel = true, enableCardioPowerDynamics = false, hasMmpBenchmarks = true)
        )
        assertEquals(
            listOf(
                R.string.fitness_tab_hrv,
                R.string.fitness_tab_wellness,
                R.string.fitness_tab_body,
                R.string.fitness_tab_mmp
            ),
            resolveFitnessHubTabs(enablePmcModel = false, enableCardioPowerDynamics = false, hasMmpBenchmarks = true)
        )
    }

    @Test
    fun `AthleteProfileScreen adheres to REQ-UI-513_4 and REQ-SET-138_2 hub tab ordering, pure helper binding, and dynamic clamping (TST-UI-513_3b)`() {
        val screenFile = File(
            resolveModuleRoot(),
            "src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileScreen.kt"
        )
        assertTrue("AthleteProfileScreen.kt must exist", screenFile.exists())
        val source = screenFile.readText()

        // Tab resolution delegated to resolveFitnessHubTabs pure helper with all 3 conditional state keys
        assertTrue(
            "AthleteProfileContent must remember tabTitleResIds using resolveFitnessHubTabs keyed on enablePmcModel, enableCardioPowerDynamics, and hasMmpBenchmarks",
            source.contains("uiState.enablePmcModel") &&
                source.contains("uiState.enableCardioPowerDynamics") &&
                source.contains("uiState.hasMmpBenchmarks") &&
                source.contains("resolveFitnessHubTabs(")
        )

        // Pager state must preserve active tab identity and clamp dynamically on tab contraction
        assertTrue(
            "AthleteProfileContent must safely preserve/clamp pagerState.currentPage on tabTitleResIds change",
            source.contains("LaunchedEffect(tabRequestKey, tabTitleResIds)") &&
                source.contains("currentPage > tabTitleResIds.lastIndex") &&
                source.contains("tabTitleResIds.lastIndex") &&
                source.contains("scrollToPageIfChanged(")
        )

        // Selected tab index in PrimaryScrollableTabRow must be coerced to avoid IndexOutOfBoundsException during dynamic contraction
        assertTrue(
            "PrimaryScrollableTabRow must clamp selectedTabIndex to valid tab bounds",
            source.contains("currentPage.coerceIn(0, (tabTitleResIds.size - 1).coerceAtLeast(0))")
        )

        // Add action button shown when viewing bodyTabIndex
        assertTrue(
            "Add action button must be conditioned on pagerState.currentPage == bodyTabIndex",
            source.contains("showAddWeightButton = pagerState.currentPage == bodyTabIndex")
        )

        // Dead pmc_disabled_guidance fallback card removed from HorizontalPager
        assertFalse(
            "AthleteProfileContent must not render dead pmc_disabled_guidance placeholder inside PMC page",
            source.contains("stringResource(R.string.pmc_disabled_guidance)")
        )

        // 9-locale parity for fitness_tab_mmp in strings_athlete_thresholds.xml
        val locales = listOf("values", "values-de", "values-es", "values-fr", "values-it", "values-ja", "values-nl", "values-pl", "values-pt")
        val root = resolveModuleRoot()
        for (locale in locales) {
            val file = File(root, "src/main/res/$locale/strings_athlete_thresholds.xml")
            assertTrue("Missing strings_athlete_thresholds.xml for $locale", file.exists())
            assertTrue(
                "Missing string key 'fitness_tab_mmp' in $locale/strings_athlete_thresholds.xml",
                file.readText().contains("""name="fitness_tab_mmp"""")
            )
        }
    }
}


