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

package com.atrainingtracker.trainingtracker.ui.ant

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * 9-language runtime resource resolution & German typo regression tests for ANT alert dialogs
 * (REQ-UI-323 / TST-UI-283.4). Uses Android `Resources` per locale without reading `src/main` files.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AntDialogLocalizationTest {

    private val locales = listOf(
        Locale.ENGLISH,
        Locale.GERMAN,
        Locale("es"),
        Locale.FRENCH,
        Locale.ITALIAN,
        Locale.JAPANESE,
        Locale("nl"),
        Locale("pl"),
        Locale("pt")
    )

    private val requiredResIds = listOf(
        R.string.ant_missing_adapter_title,
        R.string.ant_missing_adapter_message,
        R.string.ant_missing_dependency_title,
        R.string.ant_missing_dependency_message,
        R.string.ant_dialog_view_status,
        R.string.ant_dialog_dismiss
    )

    private fun localizedContext(locale: Locale): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }

    @Test
    @Tst("TST-UI-283.4")
    fun testAntDialogStringsParityAcrossAll9Locales() {
        for (locale in locales) {
            val ctx = localizedContext(locale)
            for (resId in requiredResIds) {
                val value = if (resId == R.string.ant_missing_dependency_message) {
                    ctx.getString(resId, "ANT Radio Service")
                } else {
                    ctx.getString(resId)
                }
                assertTrue(
                    "Resolved string for locale '${locale.language}' must not be blank",
                    value.isNotBlank()
                )
            }
        }
    }

    @Test
    @Tst("TST-UI-283.4")
    fun testGermanTypoCorrection_installiert() {
        val deCtx = localizedContext(Locale.GERMAN)
        val dependencyMessage = deCtx.getString(R.string.ant_missing_dependency_message, "ANT Radio Service")
        val adapterMessage = deCtx.getString(R.string.ant_missing_adapter_message)
        val combined = "$dependencyMessage $adapterMessage"

        assertTrue(
            "German ANT dialog strings must use correctly spelled 'installiert': $combined",
            combined.contains("installiert", ignoreCase = true)
        )
        assertFalse(
            "German ANT dialog strings must not contain typo 'intalliert'",
            combined.contains("intalliert", ignoreCase = true)
        )
    }
}
