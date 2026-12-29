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

package com.atrainingtracker.trainingtracker.ui.navigation

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * 9-language runtime localization parity test for navigation drawer strings
 * (`equipment_management_title`, `drawer__info_support`, REQ-UI-422.3, TST-UI-385.3).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavigationDrawerLocalizationTest {

    private fun localizedString(locale: Locale, resId: Int): String {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val cfg = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(cfg).getString(resId)
    }

    @Test
    @Tst("TST-UI-385.3")
    fun testEquipmentManagementTitle_allLocalesParity() {
        val expected = mapOf(
            Locale.ENGLISH to "Bikes & Shoes",
            Locale.GERMAN to "Räder & Schuhe",
            Locale("es") to "Bicicletas y zapatillas",
            Locale.FRENCH to "Vélos et chaussures",
            Locale.ITALIAN to "Bici e scarpe",
            Locale.JAPANESE to "バイク＆シューズ",
            Locale("nl") to "Fietsen & schoenen",
            Locale("pl") to "Rowery i buty",
            Locale("pt") to "Bicicletas e calçado"
        )
        expected.forEach { (locale, expectedText) ->
            assertEquals(
                "Localized equipment_management_title mismatch for ${locale.language}",
                expectedText,
                localizedString(locale, R.string.equipment_management_title)
            )
        }
    }

    @Test
    @Tst("TST-UI-385.3")
    fun testInfoSupportTitle_allLocalesParity() {
        val expected = mapOf(
            Locale.ENGLISH to "Info & Support",
            Locale.GERMAN to "Info & Unterstützung",
            Locale("es") to "Información y asistencia",
            Locale.FRENCH to "Info et assistance",
            Locale.ITALIAN to "Info e supporto",
            Locale.JAPANESE to "情報とサポート",
            Locale("nl") to "Info & ondersteuning",
            Locale("pl") to "Informacje i wsparcie",
            Locale("pt") to "Informações e suporte"
        )
        expected.forEach { (locale, expectedText) ->
            assertEquals(
                "Localized drawer__info_support mismatch for ${locale.language}",
                expectedText,
                localizedString(locale, R.string.drawer__info_support)
            )
        }
    }
}
