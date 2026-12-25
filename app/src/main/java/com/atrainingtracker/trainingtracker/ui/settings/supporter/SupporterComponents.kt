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
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.ResolvedPlanOffer
import com.atrainingtracker.trainingtracker.monetization.SupporterBasePlan
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingClient
import com.atrainingtracker.trainingtracker.monetization.SupporterBillingOfferProvider
import com.atrainingtracker.trainingtracker.monetization.SupporterOfferSelector
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.monetization.findActivity
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.branding.LauncherIconVariant
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor
import kotlinx.coroutines.launch

/**
 * Modular subcomposables supporting [SupporterScreen] (REQ-SET-086, Rule 23).
 */
@Composable
internal fun OpenSourceSupporterHeroCard(
    onOpenGitHubSponsors: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
    val containerColor =
        if (isDark) TTColor.OpenSourceEmeraldContainerDark else TTColor.OpenSourceEmeraldContainerLight
    val borderColor =
        if (isDark) TTColor.OpenSourceEmeraldBorderDark else TTColor.OpenSourceEmeraldBorderLight
    val onContainerColor =
        if (isDark) TTColor.OpenSourceEmeraldOnContainerDark else TTColor.OpenSourceEmeraldOnContainerLight

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth().testTag("open_source_supporter_hero_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            OpenSourceHeroHeader(onContainerColor = onContainerColor)
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.supporter_open_source_body),
                style = MaterialTheme.typography.bodyMedium,
                color = onContainerColor.copy(alpha = 0.9f),
                modifier = Modifier.testTag("open_source_hero_body")
            )
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = borderColor.copy(alpha = 0.35f))
            Spacer(modifier = Modifier.height(12.dp))
            OpenSourceSponsorsSection(
                borderColor = borderColor,
                onContainerColor = onContainerColor,
                onOpenGitHubSponsors = onOpenGitHubSponsors
            )
        }
    }
}

@Composable
private fun OpenSourceHeroHeader(onContainerColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().testTag("open_source_hero_header")
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_supporter_emblem_open_source),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(28.dp).testTag("open_source_hero_icon")
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.supporter_open_source_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = onContainerColor,
            modifier = Modifier.weight(1f).testTag("open_source_hero_title")
        )
    }
}

@Composable
private fun OpenSourceSponsorsSection(
    borderColor: Color,
    onContainerColor: Color,
    onOpenGitHubSponsors: () -> Unit
) {
    Text(
        text = stringResource(R.string.supporter_open_source_sponsors_body),
        style = MaterialTheme.typography.bodySmall,
        color = onContainerColor.copy(alpha = 0.85f),
        modifier = Modifier.testTag("open_source_sponsors_body")
    )
    Spacer(modifier = Modifier.height(12.dp))
    OutlinedButton(
        onClick = onOpenGitHubSponsors,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = onContainerColor),
        modifier = Modifier.fillMaxWidth().testTag("open_source_sponsors_cta")
    ) {
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            tint = borderColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.supporter_open_source_sponsors_cta),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun openGitHubSponsorsPage(
    context: Context,
    allowExternalSponsorLink: Boolean = BuildConfig.IS_OPEN_SOURCE_BUILD || BuildConfig.DEBUG
) {
    if (!allowExternalSponsorLink) return
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/sponsors/rainerblind"))
        )
    } catch (_: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.supporter_open_source_sponsors_cta),
            Toast.LENGTH_SHORT
        ).show()
    }
}

@Composable
internal fun PioneerStatusBanner(
    sinceYear: Int? = null,
    isPermanentPioneer: Boolean? = true
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pioneer_status_banner")
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pioneer_banner_header")
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_supporter_emblem_pioneer),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier
                        .size(28.dp)
                        .testTag("pioneer_banner_icon")
                )
                Spacer(modifier = Modifier.width(8.dp))
                val bannerTitle = if (sinceYear != null) {
                    stringResource(R.string.pioneer_badge_label_with_year, sinceYear)
                } else {
                    stringResource(R.string.pioneer_badge_label)
                }
                Text(
                    text = bannerTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pioneer_banner_title")
                )
            }
            val bodyRes = when (isPermanentPioneer) {
                true -> R.string.pioneer_thank_you_body
                false -> R.string.pioneer_pre_cutoff_body
                null -> null
            }
            if (bodyRes != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(bodyRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier.testTag("pioneer_banner_body")
                )
            }
        }
    }
}

@Composable
internal fun ActiveTierBanner(tier: SupporterTier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_tier_banner")
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_tier_banner_header")
            ) {
                val emblemRes = LauncherIconVariant.fromTier(tier).emblemRes
                if (emblemRes != null) {
                    Icon(
                        painter = painterResource(id = emblemRes),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("active_tier_banner_icon")
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .size(28.dp)
                            .testTag("active_tier_banner_icon")
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.supporter_active_tier_prefix, stringResource(tier.titleRes)),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("active_tier_banner_title")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.supporter_active_tier_thank_you),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                modifier = Modifier.testTag("active_tier_banner_body")
            )
        }
    }
}

/**
 * Visual hierarchy states for supporter subscription plan cards (REQ-UI-501.1).
 */
internal enum class PlanCardHierarchyState {
    LOWER_TIER,
    CURRENT_TIER,
    UPGRADE_TIER
}

internal fun getPlanCardHierarchyState(
    plan: SupporterBasePlan,
    effectiveTier: SupporterTier,
    activeBasePlanId: String? = null
): PlanCardHierarchyState {
    val activePlanMatchesTier = activeBasePlanId != null &&
        SupporterBasePlan.fromBasePlanId(activeBasePlanId)?.tier == effectiveTier
    return when {
        plan.tier == effectiveTier && activePlanMatchesTier && plan.basePlanId != activeBasePlanId ->
            PlanCardHierarchyState.LOWER_TIER
        plan.tier == effectiveTier -> PlanCardHierarchyState.CURRENT_TIER
        effectiveTier.isPro && effectiveTier != SupporterTier.PIONEER && plan.tier.rank < effectiveTier.rank ->
            PlanCardHierarchyState.LOWER_TIER
        else -> PlanCardHierarchyState.UPGRADE_TIER
    }
}

internal fun hasActiveGarageMatch(
    qualifiedLeague: GarageLeague,
    effectiveTier: SupporterTier
): Boolean = when (qualifiedLeague) {
    GarageLeague.GOLD -> effectiveTier.rank < SupporterTier.GOLD.rank
    GarageLeague.DIAMOND -> effectiveTier.rank < SupporterTier.DIAMOND.rank
    GarageLeague.NONE -> false
}

internal fun isGarageMatchForPlan(
    plan: SupporterBasePlan,
    qualifiedLeague: GarageLeague,
    effectiveTier: SupporterTier
): Boolean = when (qualifiedLeague) {
    GarageLeague.GOLD -> plan.tier == SupporterTier.GOLD && effectiveTier.rank < SupporterTier.GOLD.rank
    GarageLeague.DIAMOND -> plan.tier == SupporterTier.DIAMOND && effectiveTier.rank < SupporterTier.DIAMOND.rank
    GarageLeague.NONE -> false
}

internal fun shouldShowDefaultRecommendation(
    plan: SupporterBasePlan,
    effectiveTier: SupporterTier,
    suppressDefaultRecommendation: Boolean = false
): Boolean = !suppressDefaultRecommendation &&
    plan.isRecommended &&
    effectiveTier.rank < SupporterTier.SILVER.rank

/**
 * Semantic container/border highlight tier for [SupporterPlanCard] (REQ-SET-086.4, ATT-10018).
 */
internal enum class PlanCardHighlightTier {
    PRE_SELECTED,
    CURRENT_TIER,
    PRIMARY_RECOMMENDATION,
    NEUTRAL
}

internal fun resolvePlanCardHighlightTier(
    state: PlanCardHierarchyState,
    isPreSelected: Boolean,
    showRecommendation: Boolean,
    showGarageMatch: Boolean
): PlanCardHighlightTier = when {
    isPreSelected -> PlanCardHighlightTier.PRE_SELECTED
    state == PlanCardHierarchyState.CURRENT_TIER -> PlanCardHighlightTier.CURRENT_TIER
    state == PlanCardHierarchyState.UPGRADE_TIER && (showRecommendation || showGarageMatch) ->
        PlanCardHighlightTier.PRIMARY_RECOMMENDATION
    else -> PlanCardHighlightTier.NEUTRAL
}

@Composable
internal fun SupporterPlanCard(
    plan: SupporterBasePlan,
    isCurrentTier: Boolean = false,
    effectiveTier: SupporterTier = if (isCurrentTier) plan.tier else SupporterTier.FREE,
    isPioneer: Boolean = false,
    activeBasePlanId: String? = null,
    isPreSelected: Boolean = false,
    isGarageMatch: Boolean = false,
    suppressDefaultRecommendation: Boolean = false,
    resolvedOffer: ResolvedPlanOffer? = null,
    modifier: Modifier = Modifier,
    onSelectPlan: () -> Unit
) {
    val state = getPlanCardHierarchyState(plan, effectiveTier, activeBasePlanId)
    val showGarageMatch = isGarageMatch && state == PlanCardHierarchyState.UPGRADE_TIER
    val showRecommendation = shouldShowDefaultRecommendation(
        plan = plan,
        effectiveTier = effectiveTier,
        suppressDefaultRecommendation = suppressDefaultRecommendation || showGarageMatch
    )
    val highlightTier = resolvePlanCardHighlightTier(
        state = state,
        isPreSelected = isPreSelected,
        showRecommendation = showRecommendation,
        showGarageMatch = showGarageMatch
    )
    val showFreeTrial = resolvedOffer?.hasEligibleFreeTrial == true &&
        plan.isYearly &&
        SupporterOfferSelector.isTrialEligibleUser(effectiveTier, isPioneer)

    Card(
        colors = CardDefaults.cardColors(
            containerColor = supporterPlanCardContainerColor(highlightTier)
        ),
        shape = RoundedCornerShape(12.dp),
        border = supporterPlanCardBorder(highlightTier),
        modifier = modifier.fillMaxWidth()
    ) {
        val contentAlpha = if (state == PlanCardHierarchyState.LOWER_TIER) 0.85f else 1f
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            SupporterPlanCardHeaderRow(plan = plan, contentAlpha = contentAlpha)
            if (showRecommendation || showGarageMatch || showFreeTrial) {
                Spacer(modifier = Modifier.height(8.dp))
                SupporterPlanHeaderBadges(showRecommendation, showGarageMatch, showFreeTrial)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f).alpha(contentAlpha)
                        .testTag("supporter_plan_details_${plan.basePlanId}")
                ) {
                    SupporterPlanPriceAndSubtitle(plan, resolvedOffer, showFreeTrial)
                }
                Spacer(modifier = Modifier.width(12.dp))
                SupporterPlanActionButton(state = state, planId = plan.basePlanId, onSelectPlan = onSelectPlan)
            }
        }
    }
}

@Composable
private fun supporterPlanCardContainerColor(
    highlightTier: PlanCardHighlightTier
): Color = when (highlightTier) {
    PlanCardHighlightTier.PRE_SELECTED -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    PlanCardHighlightTier.CURRENT_TIER -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)
    PlanCardHighlightTier.PRIMARY_RECOMMENDATION -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    PlanCardHighlightTier.NEUTRAL -> MaterialTheme.colorScheme.surface
}

@Composable
private fun supporterPlanCardBorder(
    highlightTier: PlanCardHighlightTier
): BorderStroke = when (highlightTier) {
    PlanCardHighlightTier.PRE_SELECTED -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    PlanCardHighlightTier.CURRENT_TIER -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    PlanCardHighlightTier.PRIMARY_RECOMMENDATION -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    PlanCardHighlightTier.NEUTRAL -> BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SupporterPlanCardHeaderRow(
    plan: SupporterBasePlan,
    contentAlpha: Float
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(contentAlpha)
            .testTag("supporter_plan_header_${plan.basePlanId}")
    ) {
        val emblemRes = LauncherIconVariant.fromTier(plan.tier).emblemRes
        if (emblemRes != null) {
            Icon(
                painter = painterResource(id = emblemRes),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier
                    .size(30.dp)
                    .testTag("supporter_plan_icon_${plan.basePlanId}")
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = stringResource(plan.tier.titleRes),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .testTag("supporter_plan_title_${plan.basePlanId}")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SupporterPlanHeaderBadges(
    showRecommendation: Boolean,
    showGarageMatch: Boolean,
    showFreeTrial: Boolean
) {
    if (!showRecommendation && !showGarageMatch && !showFreeTrial) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showRecommendation) {
            SupporterPrimaryBadgePill(
                text = stringResource(R.string.supporter_recommended_badge),
                tag = "supporter_recommended_badge"
            )
        }
        if (showGarageMatch) {
            SupporterPrimaryBadgePill(
                text = stringResource(R.string.supporter_garage_match_badge),
                tag = "supporter_garage_match_badge"
            )
        }
        if (showFreeTrial) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer
            ) {
                Text(
                    text = stringResource(R.string.supporter_free_trial_badge),
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun SupporterPrimaryBadgePill(
    text: String,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.testTag(tag)
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SupporterPlanPriceAndSubtitle(
    plan: SupporterBasePlan,
    resolvedOffer: ResolvedPlanOffer?,
    showFreeTrial: Boolean
) {
    val displayPrice = resolvedOffer?.formattedRenewalPrice ?: plan.priceFormatted
    if (showFreeTrial) {
        Text(
            text = stringResource(R.string.supporter_trial_renewal_subtitle, displayPrice),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            softWrap = true
        )
    } else {
        val periodString = if (plan.period == "month") {
            stringResource(R.string.supporter_period_month)
        } else {
            stringResource(R.string.supporter_period_year)
        }
        Text(
            text = stringResource(R.string.supporter_price_per_period, displayPrice, periodString),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = stringResource(plan.subtitleRes()),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun SupporterPlanActionButton(
    state: PlanCardHierarchyState,
    planId: String,
    onSelectPlan: () -> Unit
) {
    val buttonContentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    when (state) {
        PlanCardHierarchyState.CURRENT_TIER -> {
            OutlinedButton(
                onClick = {},
                enabled = false,
                shape = RoundedCornerShape(8.dp),
                contentPadding = buttonContentPadding,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    disabledContentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                ),
                modifier = Modifier.testTag("supporter_plan_cta_$planId")
            ) {
                Text(
                    text = stringResource(R.string.supporter_plan_button_active),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        PlanCardHierarchyState.LOWER_TIER -> {
            OutlinedButton(
                onClick = onSelectPlan,
                shape = RoundedCornerShape(8.dp),
                contentPadding = buttonContentPadding,
                modifier = Modifier.testTag("supporter_plan_cta_$planId")
            ) {
                Text(
                    text = stringResource(R.string.supporter_plan_button_switch),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        PlanCardHierarchyState.UPGRADE_TIER -> {
            Button(
                onClick = onSelectPlan,
                shape = RoundedCornerShape(8.dp),
                contentPadding = buttonContentPadding,
                modifier = Modifier.testTag("supporter_plan_cta_$planId")
            ) {
                Text(
                    text = stringResource(R.string.supporter_plan_button_support),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

internal fun handlePlanSelection(
    context: Context,
    plan: SupporterBasePlan,
    settingsDataStore: SettingsDataStore,
    effectiveTier: SupporterTier = SupporterTier.FREE,
    isPioneer: Boolean = false,
    billingOfferProvider: SupporterBillingOfferProvider = SupporterBillingClient.getInstance(context),
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    coroutineScope: kotlinx.coroutines.CoroutineScope? = null
) {
    val activity = context.findActivity()
    if (activity != null && billingOfferProvider.launchSubscriptionFlow(activity, plan, effectiveTier, isPioneer)) {
        return
    }
    if (isDebugBuild) {
        val targetScope = coroutineScope ?: (activity as? LifecycleOwner)?.lifecycleScope
        val appContext = context.applicationContext ?: context
        targetScope?.launch {
            settingsDataStore.setSupporterTier(plan.tier)
            Toast.makeText(
                appContext,
                "Debug: Switched to ${plan.tier.name} tier",
                Toast.LENGTH_SHORT
            ).show()
        }
    } else {
        try {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/account/subscriptions")
            )
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.supporter_billing_unavailable),
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}

@Preview(name = "SupporterPlanCard - Lower Tier (Bronze with Active Silver)")
@Composable
private fun SupporterPlanCardLowerTierPreview() {
    ATrainingTrackerTheme {
        SupporterPlanCard(
            plan = SupporterBasePlan.PLANS.first { it.basePlanId == "bronze-yearly" },
            effectiveTier = SupporterTier.SILVER,
            onSelectPlan = {}
        )
    }
}

@Preview(name = "SupporterPlanCard - Current Tier (Silver Active - Dark)")
@Composable
private fun SupporterPlanCardCurrentTierPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        SupporterPlanCard(
            plan = SupporterBasePlan.PLANS.first { it.basePlanId == "silver-yearly" },
            effectiveTier = SupporterTier.SILVER,
            onSelectPlan = {}
        )
    }
}

@Preview(name = "SupporterPlanCard - Upgrade Tier (Gold - AMOLED)")
@Composable
private fun SupporterPlanCardUpgradeTierPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        SupporterPlanCard(
            plan = SupporterBasePlan.PLANS.first { it.basePlanId == "gold-yearly" },
            effectiveTier = SupporterTier.SILVER,
            isGarageMatch = true,
            onSelectPlan = {}
        )
    }
}

@Preview(name = "PioneerStatusBanner - Inline Top-Header")
@Composable
private fun PioneerStatusBannerPreview() {
    ATrainingTrackerTheme {
        PioneerStatusBanner(sinceYear = 2018, isPermanentPioneer = true)
    }
}

@Preview(name = "PioneerStatusBanner - Pre-Cutoff 0-Workout Light")
@Composable
private fun PioneerStatusBannerPreCutoffLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        PioneerStatusBanner(sinceYear = null, isPermanentPioneer = false)
    }
}

@Preview(name = "PioneerStatusBanner - Pre-Cutoff 0-Workout Dark")
@Composable
private fun PioneerStatusBannerPreCutoffDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        PioneerStatusBanner(sinceYear = null, isPermanentPioneer = false)
    }
}

@Preview(name = "ActiveTierBanner - Inline Top-Header Dark")
@Composable
private fun ActiveTierBannerPreview() = ATrainingTrackerTheme(darkTheme = true) {
    ActiveTierBanner(SupporterTier.SILVER)
}

@Preview(name = "OpenSourceSupporterHeroCard - Light")
@Composable
private fun OpenSourceSupporterHeroCardLightPreview() =
    ATrainingTrackerTheme(darkTheme = false) { OpenSourceSupporterHeroCard(onOpenGitHubSponsors = {}) }

@Preview(name = "OpenSourceSupporterHeroCard - Dark")
@Composable
private fun OpenSourceSupporterHeroCardDarkPreview() =
    ATrainingTrackerTheme(darkTheme = true) { OpenSourceSupporterHeroCard(onOpenGitHubSponsors = {}) }

@Preview(name = "OpenSourceSupporterHeroCard - AMOLED")
@Composable
private fun OpenSourceSupporterHeroCardAmoledPreview() =
    ATrainingTrackerTheme(darkTheme = true, amoled = true) { OpenSourceSupporterHeroCard(onOpenGitHubSponsors = {}) }

