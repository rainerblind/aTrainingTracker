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

package com.atrainingtracker.testing

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import java.util.Locale
import kotlin.math.abs

/**
 * Reusable Robolectric Jetpack Compose verification helper for stress-testing chips, segmented
 * buttons, and tabs at compact phone width (`360.dp`) and `1.3x` font scale across verbose locales
 * (`de`, `pl`, `es`, `fr`) (`REQ-LOC-004.2`, `TST-LOC-004.2`, `Rule 8.5`, `ATT-9742`).
 */
object StressLocaleComposeTestHelper {

    val DEFAULT_STRESS_LOCALES: List<String> = listOf("de", "pl", "es", "fr")
    val COMPACT_WIDTH_DP: Dp = 360.dp
    const val STRESS_FONT_SCALE: Float = 1.3f

    /**
     * Creates a configuration-scoped [Context] with [languageTag] and [fontScale] applied.
     */
    fun createLocalizedContext(
        baseContext: Context,
        languageTag: String,
        fontScale: Float = STRESS_FONT_SCALE
    ): Context {
        val locale = Locale.forLanguageTag(languageTag)
        val config = Configuration(baseContext.resources.configuration).apply {
            setLocale(locale)
            this.fontScale = fontScale
        }
        return baseContext.createConfigurationContext(config)
    }

    /**
     * Renders [content] inside a bounded [widthDp] container across every locale in [locales]
     * with [fontScale] applied to both [LocalConfiguration] and [LocalDensity], invoking [verify]
     * once Compose settles for each locale.
     */
    fun runAcrossStressLocales(
        composeRule: ComposeContentTestRule,
        baseContext: Context,
        locales: List<String> = DEFAULT_STRESS_LOCALES,
        widthDp: Dp = COMPACT_WIDTH_DP,
        fontScale: Float = STRESS_FONT_SCALE,
        content: @Composable (localeTag: String, localizedContext: Context) -> Unit,
        verify: (localeTag: String, localizedContext: Context) -> Unit
    ) {
        require(locales.isNotEmpty()) { "locales must not be empty" }
        var activeLocale by mutableStateOf(locales.first())

        composeRule.setContent {
            val localizedContext = createLocalizedContext(baseContext, activeLocale, fontScale)
            val localizedConfig = localizedContext.resources.configuration
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)
            ) {
                Box(modifier = Modifier.width(widthDp)) {
                    content(activeLocale, localizedContext)
                }
            }
        }

        for (localeTag in locales) {
            composeRule.runOnIdle { activeLocale = localeTag }
            composeRule.waitForIdle()
            val expectedContext = createLocalizedContext(baseContext, localeTag, fontScale)
            verify(localeTag, expectedContext)
        }
    }

    /**
     * Asserts that [node] (a chip, segmented button, tab, or text node) renders on a single line
     * without mid-word wrapping, horizontal/vertical text overflow, ellipsis truncation, or
     * horizontal escape outside [containerBounds].
     */
    fun assertNodeSingleLineNoOverflow(
        node: SemanticsNodeInteraction,
        label: String,
        expectedText: String? = null,
        containerBounds: DpRect? = null,
        boundsToleranceDp: Dp = 1.dp
    ): SemanticsNode {
        val semanticsNode = node.fetchSemanticsNode()
        if (containerBounds != null) {
            val nodeBounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "[$label] Left bound (${nodeBounds.left}) must fit within container left (${containerBounds.left})",
                nodeBounds.left >= containerBounds.left - boundsToleranceDp
            )
            assertTrue(
                "[$label] Right bound (${nodeBounds.right}) must not overflow container right (${containerBounds.right})",
                nodeBounds.right <= containerBounds.right + boundsToleranceDp
            )
        }

        val textNodes = collectTextLayoutNodes(semanticsNode)
        assertTrue(
            "[$label] Expected at least one semantics node exposing GetTextLayoutResult",
            textNodes.isNotEmpty()
        )

        val targetNode = if (expectedText != null) {
            textNodes.firstOrNull { extractTextLayout(it)?.layoutInput?.text?.text == expectedText }
                ?: textNodes.first()
        } else {
            textNodes.first()
        }

        val layout = extractTextLayout(targetNode)
        assertNotNull("[$label] Missing TextLayoutResult", layout)
        layout!!

        val renderedText = layout.layoutInput.text.text
        if (expectedText != null) {
            assertEquals("[$label] Rendered text mismatch", expectedText, renderedText)
        }
        assertEquals(
            "[$label] Text '$renderedText' must render on strictly 1 line (no mid-word wrap)",
            1,
            layout.lineCount
        )
        assertFalse(
            "[$label] Text '$renderedText' must not overflow height",
            layout.didOverflowHeight
        )
        assertFalse(
            "[$label] Text '$renderedText' must not ellipsize",
            layout.isLineEllipsized(0)
        )
        assertEquals(
            "[$label] All characters of '$renderedText' must be visible",
            renderedText.length,
            layout.getLineEnd(0, visibleEnd = true)
        )
        val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
        assertTrue(
            "[$label] Text '$renderedText' lineWidth ($lineWidth px) exceeds maxWidth (${layout.layoutInput.constraints.maxWidth} px)",
            lineWidth <= layout.layoutInput.constraints.maxWidth + 1f
        )
        assertTrue(
            "[$label] Text '$renderedText' lineWidth ($lineWidth px) exceeds layout width (${layout.size.width} px)",
            lineWidth <= layout.size.width + 1f
        )
        return semanticsNode
    }

    /**
     * Asserts all [nodes] share uniform single-line height within [tolerancePx].
     */
    fun assertNodesUniformSingleLineHeight(
        nodes: List<SemanticsNode>,
        label: String,
        tolerancePx: Float = 2f
    ) {
        if (nodes.size < 2) return
        val heights = nodes.map { it.boundsInRoot.height }
        val baseline = heights.first()
        heights.forEachIndexed { index, height ->
            assertTrue(
                "[$label] Uniform single-line height violated at index=$index: heights=$heights",
                abs(height - baseline) <= tolerancePx
            )
        }
    }

    private fun collectTextLayoutNodes(root: SemanticsNode): List<SemanticsNode> {
        val result = mutableListOf<SemanticsNode>()
        fun visit(node: SemanticsNode) {
            if (node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action != null) {
                result.add(node)
            }
            for (child in node.children) {
                visit(child)
            }
        }
        visit(root)
        return result
    }

    private fun extractTextLayout(node: SemanticsNode): TextLayoutResult? {
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return null
        val out = mutableListOf<TextLayoutResult>()
        val ok = action.invoke(out)
        return if (ok && out.isNotEmpty()) out.first() else null
    }
}
