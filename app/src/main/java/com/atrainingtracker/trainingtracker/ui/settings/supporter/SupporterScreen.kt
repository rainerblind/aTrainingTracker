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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.GarageLeagueDetector
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.ResolvedPlanOffer
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingEvent
import com.atrainingtracker.trainingtracker.monetization.SupporterOfferSelector
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore

/**
 * "Pay what you want" Supporter screen offering 5 subscription base plans
 * and Pioneer recognition (REQ-SET-086).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupporterScreen(
    onNavigateBack: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    preSelectedPlanId: String? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val settingsDataStore = remember { SettingsDataStore.getInstance(context) }
    val proFeatureManager = remember { ProFeatureManager.getInstance(context) }
    val billingOfferProvider = remember(context) { SupporterBillingClient.getInstance(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
    val showOpenSourceEdition = (BuildConfig.IS_OPEN_SOURCE_BUILD || BuildConfig.DEBUG) &&
        effectiveTier == SupporterTier.OPEN_SOURCE
    if (!showOpenSourceEdition && !BuildConfig.IS_OPEN_SOURCE_BUILD) {
        SupporterBillingLifecycleEffects(billingOfferProvider, snackbarHostState)
    }

    // Fail-closed Frame-0 Pioneer hydration aligned with ProFeatureManager pre-cutoff window (Rule 82, REQ-SET-085.10)
    val hydratedEffectiveTier by proFeatureManager.hydratedEffectiveTier.collectAsState()
    val isPioneerActive by proFeatureManager.isPioneerActive.collectAsState()
    val hydratedIsPermanentPioneer by proFeatureManager.hydratedIsPermanentPioneer.collectAsState()
    val isPioneerForTrial = if (hydratedEffectiveTier == null) true else isPioneerActive
    val pioneerSinceYear by proFeatureManager.pioneerSinceYear.collectAsState()
    val subscriptionOffers by billingOfferProvider.subscriptionOffers.collectAsState()
    val activeBasePlanId by billingOfferProvider.activeBasePlanId.collectAsState()
    val resolvedOffers = remember(subscriptionOffers, effectiveTier, isPioneerForTrial) {
        SupporterOfferSelector.resolveAllPlanOffers(
            SupporterBasePlan.PLANS, subscriptionOffers, effectiveTier, isPioneerForTrial
        )
    }
    val qualifiedLeague = rememberQualifiedGarageLeague(context, showOpenSourceEdition)

    val layoutDirection = LocalLayoutDirection.current
    Scaffold(
        topBar = { SupporterTopBar(onNavigateBack = onNavigateBack, onOpenDrawer = onOpenDrawer) },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        SupporterScreenBody(
            modifier = Modifier.padding(
                start = innerPadding.calculateStartPadding(layoutDirection),
                top = innerPadding.calculateTopPadding(),
                end = innerPadding.calculateEndPadding(layoutDirection)
            ),
            effectiveTier = effectiveTier,
            isPioneerBanner = isPioneerActive,
            isPermanentPioneer = hydratedIsPermanentPioneer,
            isPioneerForTrial = isPioneerForTrial,
            pioneerSinceYear = pioneerSinceYear,
            qualifiedLeague = qualifiedLeague,
            resolvedOffers = resolvedOffers,
            activeBasePlanId = activeBasePlanId,
            preSelectedPlanId = preSelectedPlanId,
            showOpenSourceEdition = showOpenSourceEdition,
            onOpenGitHubSponsors = {
                if (BuildConfig.IS_OPEN_SOURCE_BUILD || BuildConfig.DEBUG) openGitHubSponsorsPage(context)
            },
            onSelectPlan = { plan ->
                handlePlanSelection(
                    context, plan, settingsDataStore, effectiveTier, isPioneerForTrial, billingOfferProvider,
                    coroutineScope = coroutineScope
                )
            }
        )
    }
}

@Composable
private fun rememberQualifiedGarageLeague(
    context: android.content.Context,
    showOpenSourceEdition: Boolean
): GarageLeague {
    val league by produceState(
        initialValue = GarageLeague.NONE,
        context,
        showOpenSourceEdition
    ) {
        value = if (showOpenSourceEdition || BuildConfig.IS_OPEN_SOURCE_BUILD) {
            GarageLeague.NONE
        } else {
            GarageLeagueDetector(context).evaluateQualifiedLeague()
        }
    }
    return league
}

@Composable
private fun SupporterBillingLifecycleEffects(
    billingOfferProvider: com.atrainingtracker.trainingtracker.monetization.SupporterBillingOfferProvider,
    snackbarHostState: SnackbarHostState
) {
    val resources = LocalResources.current
    LaunchedEffect(billingOfferProvider) {
        billingOfferProvider.refreshOffers()
        billingOfferProvider.refreshPurchases()
    }
    LaunchedEffect(billingOfferProvider, resources) {
        billingOfferProvider.billingEvents.collect { event ->
            val message = when (event) {
                is SupporterBillingEvent.PurchaseActivated -> resources.getString(
                    R.string.supporter_billing_purchase_activated,
                    resources.getString(event.tier.titleRes)
                )
                SupporterBillingEvent.PurchasePending ->
                    resources.getString(R.string.supporter_billing_purchase_pending)
                SupporterBillingEvent.PurchaseError ->
                    resources.getString(R.string.supporter_billing_purchase_error)
            }
            snackbarHostState.showSnackbar(message)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SupporterTopBar(
    onNavigateBack: () -> Unit,
    onOpenDrawer: (() -> Unit)?
) {
    TopAppBar(
        title = {
            Text(
                text = stringResource(R.string.supporter_screen_title),
                fontWeight = FontWeight.Bold
            )
        },
        navigationIcon = {
            if (onOpenDrawer != null) {
                IconButton(onClick = onOpenDrawer) {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = stringResource(R.string.navigation_drawer_open)
                    )
                }
            } else {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back)
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    )
}

/**
 * Scrollable body of [SupporterScreen] (REQ-SET-086.5, REQ-SET-086.7):
 * presents the subtitle, optional active Pioneer/Supporter banner, the 100% Free Core promise
 * card above the "Pay what you want" heading, and the 5 Silver-first subscription plan cards.
 */
@Composable
internal fun SupporterScreenBody(
    modifier: Modifier = Modifier,
    effectiveTier: SupporterTier,
    isPioneerBanner: Boolean,
    isPermanentPioneer: Boolean? = true,
    isPioneerForTrial: Boolean,
    pioneerSinceYear: Int?,
    qualifiedLeague: GarageLeague,
    resolvedOffers: Map<String, ResolvedPlanOffer>,
    activeBasePlanId: String? = null,
    preSelectedPlanId: String?,
    showOpenSourceEdition: Boolean = false,
    onOpenGitHubSponsors: () -> Unit = {},
    onSelectPlan: (SupporterBasePlan) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("supporter_screen_body")
    ) {
        if (showOpenSourceEdition) {
            OpenSourceSupporterHeroCard(onOpenGitHubSponsors = onOpenGitHubSponsors)
            Spacer(modifier = Modifier.height(24.dp))
        } else {
            Text(
                text = stringResource(R.string.supporter_screen_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (isPioneerBanner || effectiveTier == SupporterTier.PIONEER) {
                PioneerStatusBanner(
                    sinceYear = pioneerSinceYear,
                    isPermanentPioneer = isPermanentPioneer
                )
                Spacer(modifier = Modifier.height(16.dp))
            } else if (effectiveTier.isPro) {
                ActiveTierBanner(tier = effectiveTier)
                Spacer(modifier = Modifier.height(16.dp))
            }

            SupporterCorePromiseCard()
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.supporter_screen_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("supporter_plans_section_header")
            )
            Spacer(modifier = Modifier.height(8.dp))

            val hasGarageRecommendation = hasActiveGarageMatch(qualifiedLeague, effectiveTier)
            SupporterBasePlan.PLANS.forEach { plan ->
                SupporterPlanCard(
                    plan = plan,
                    isCurrentTier = effectiveTier == plan.tier,
                    effectiveTier = effectiveTier,
                    isPioneer = isPioneerForTrial,
                    activeBasePlanId = activeBasePlanId,
                    isPreSelected = plan.basePlanId == preSelectedPlanId,
                    isGarageMatch = isGarageMatchForPlan(plan, qualifiedLeague, effectiveTier),
                    suppressDefaultRecommendation = hasGarageRecommendation,
                    resolvedOffer = resolvedOffers[plan.basePlanId],
                    modifier = Modifier.testTag("supporter_plan_card_${plan.basePlanId}"),
                    onSelectPlan = { onSelectPlan(plan) }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SupporterCorePromiseCard() {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("supporter_core_promise_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(20.dp)
                        .testTag("supporter_core_icon")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.supporter_core_invariant_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("supporter_core_title")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.supporter_core_invariant_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("supporter_core_body")
            )
        }
    }
}
