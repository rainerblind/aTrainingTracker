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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.GarageLeagueDetector
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.ResolvedPlanOffer
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
import com.atrainingtracker.trainingtracker.monetization.SupporterOfferSelector
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.sportingjourney.SportingJourneySheet
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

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
    val settingsDataStore = remember { SettingsDataStore.getInstance(context) }
    val proFeatureManager = remember { ProFeatureManager.getInstance(context) }
    val billingOfferProvider = remember(context) { SupporterBillingClient.getInstance(context) }

    LaunchedEffect(billingOfferProvider) {
        billingOfferProvider.refreshOffers()
    }

    val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
    // Fail-closed Frame-0 Pioneer hydration (Rule 82 / docs/coding_standards.md §5.10)
    val isPioneerState by settingsDataStore.isPioneerEarlyAdopter.collectAsState(initial = null)
    val isPioneerBanner = isPioneerState == true
    val isPioneerForTrial = isPioneerState ?: true
    val pioneerSinceYear by proFeatureManager.pioneerSinceYear.collectAsState()
    val subscriptionOffers by billingOfferProvider.subscriptionOffers.collectAsState()
    val resolvedOffers = remember(subscriptionOffers, effectiveTier, isPioneerForTrial) {
        SupporterOfferSelector.resolveAllPlanOffers(
            plans = SupporterBasePlan.PLANS,
            offers = subscriptionOffers,
            effectiveTier = effectiveTier,
            isPioneer = isPioneerForTrial
        )
    }
    val qualifiedLeague by produceState(initialValue = GarageLeague.NONE, context) {
        value = GarageLeagueDetector(context).evaluateQualifiedLeague()
    }

    Scaffold(
        topBar = {
            SupporterTopBar(
                onNavigateBack = onNavigateBack,
                onOpenDrawer = onOpenDrawer
            )
        }
    ) { innerPadding ->
        SupporterScreenBody(
            modifier = Modifier.padding(innerPadding),
            effectiveTier = effectiveTier,
            isPioneerBanner = isPioneerBanner,
            isPioneerForTrial = isPioneerForTrial,
            pioneerSinceYear = pioneerSinceYear,
            qualifiedLeague = qualifiedLeague,
            resolvedOffers = resolvedOffers,
            preSelectedPlanId = preSelectedPlanId,
            onSelectPlan = { plan ->
                handlePlanSelection(
                    context = context,
                    plan = plan,
                    settingsDataStore = settingsDataStore,
                    effectiveTier = effectiveTier,
                    isPioneer = isPioneerForTrial,
                    billingOfferProvider = billingOfferProvider
                )
            }
        )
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

@Composable
private fun SupporterScreenBody(
    modifier: Modifier,
    effectiveTier: SupporterTier,
    isPioneerBanner: Boolean,
    isPioneerForTrial: Boolean,
    pioneerSinceYear: Int?,
    qualifiedLeague: GarageLeague,
    resolvedOffers: Map<String, ResolvedPlanOffer>,
    preSelectedPlanId: String?,
    onSelectPlan: (SupporterBasePlan) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = stringResource(R.string.supporter_screen_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (isPioneerBanner || effectiveTier == SupporterTier.PIONEER) {
            PioneerStatusBanner(sinceYear = pioneerSinceYear)
            Spacer(modifier = Modifier.height(16.dp))
        } else if (effectiveTier.isPro) {
            ActiveTierBanner(tier = effectiveTier)
            Spacer(modifier = Modifier.height(16.dp))
        }

        var showSportingJourneySheet by remember { mutableStateOf(false) }
        SupporterSportingJourneyCard(onClick = { showSportingJourneySheet = true })
        Spacer(modifier = Modifier.height(16.dp))
        if (showSportingJourneySheet) {
            SportingJourneySheet(onDismissRequest = { showSportingJourneySheet = false })
        }

        Text(
            text = stringResource(R.string.supporter_screen_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(8.dp))

        SupporterBasePlan.PLANS.forEach { plan ->
            SupporterPlanCard(
                plan = plan,
                isCurrentTier = effectiveTier == plan.tier,
                effectiveTier = effectiveTier,
                isPioneer = isPioneerForTrial,
                isPreSelected = plan.basePlanId == preSelectedPlanId,
                isGarageMatch = isGarageMatchForPlan(plan, qualifiedLeague, effectiveTier),
                resolvedOffer = resolvedOffers[plan.basePlanId],
                onSelectPlan = { onSelectPlan(plan) }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        Spacer(modifier = Modifier.height(16.dp))
        SupporterTransparencyFooter()
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun SupporterSportingJourneyCard(onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = TTColor.VaultCardBackground),
        border = BorderStroke(1.dp, TTColor.VaultCardBorder)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "🏆",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(end = 12.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.sporting_journey_entry_supporter_screen),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.sporting_journey_entry_supporter_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = TTColor.VaultAmber
            )
        }
    }
}

@Composable
private fun SupporterTransparencyFooter() {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.supporter_core_invariant_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.supporter_core_invariant_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
