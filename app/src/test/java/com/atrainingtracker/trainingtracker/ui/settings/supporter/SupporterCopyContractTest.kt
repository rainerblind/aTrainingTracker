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

import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

/**
 * Architectural and copy contract test for supporter and jubilee support appeals
 * (REQ-SET-086, REQ-SET-085, REQ-REV-003, REQ-UI-502, TST-SET-086, TST-SET-085, TST-REV-003,
 * TST-REV-005, TST-UI-502 / ATT-5659, ATT-6290, ATT-9808, ATT-9858).
 * Refactored to LocalizationTestCache per docs/coding_standards.md §5.4 and REQ-PRO-049.
 */
// Linked test specs: TST-SET-086, TST-SET-085, TST-UI-516, TST-SET-117
class SupporterCopyContractTest {

    private val supportedLocales = listOf("", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")

    private val targetStringKeys = listOf(
        "supporter_screen_subtitle",
        "supporter_active_tier_thank_you",
        "supporter_core_invariant_title",
        "supporter_core_invariant_body",
        "jubilee_supporter_appeal_title",
        "jubilee_supporter_appeal_message"
    )

    private fun extractStringTagRawContent(locale: String, stringKey: String): String? {
        val dirName = if (locale.isEmpty()) "values" else "values-$locale"
        return LocalizationTestCache.getStrings(dirName, "strings.xml")[stringKey]
    }

    private fun unescapeXml(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("\\'", "'")
            .replace("\\\"", "\"")
            .replace("%%", "%")
            .trim()
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.7")
    fun testAllFiveKeysExistInAllNineLocalesWithZeroFormatArguments() {
        val formatArgPattern = Pattern.compile("%(?:\\d+\\$)?[sdfoxXeEgGaA]")

        for (locale in supportedLocales) {
            for (key in targetStringKeys) {
                val rawValue = extractStringTagRawContent(locale, key)
                assertNotNull("String key '$key' must exist in locale '$locale'", rawValue)
                assertFalse("String key '$key' must not be blank in locale '$locale'", rawValue!!.trim().isEmpty())

                // Invariant: Zero dynamic format arguments in all 5 keys
                val matcher = formatArgPattern.matcher(rawValue)
                assertFalse(
                    "String key '$key' in locale '$locale' must not contain format specifiers (found in '$rawValue')",
                    matcher.find()
                )
            }
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.7")
    fun testZeroDecorativeEmojisInAllNineLocales() {
        val emojiPattern = Pattern.compile("[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]")

        for (locale in supportedLocales) {
            for (key in targetStringKeys) {
                val rawValue = extractStringTagRawContent(locale, key) ?: continue
                val matcher = emojiPattern.matcher(rawValue)
                assertFalse(
                    "String key '$key' in locale '$locale' must not contain decorative emojis per ATT-5400 (found in '$rawValue')",
                    matcher.find()
                )
            }
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.7")
    fun testForbiddenMarketingBuzzwordsEliminatedFromAllNineLocales() {
        val forbiddenBuzzwords = listOf(
            "15+ Jahre", "15+ years", "15+ ans", "15+ jaar", "15+ lat", "15+ anos",
            "15年以上", "oltre 15 anni", "más de 15 años",
            "indie", "seit 2011", "since 2011", "depuis 2011", "dal 2011", "sinds 2011", "od 2011", "2011年",
            "datenschutz", "privacy", "privacité", "privacidad", "プライバシー",
            "unabhängig", "independent", "indépendan", "indipendente", "onafhankelijk", "niezależn", "independente"
        )

        for (locale in supportedLocales) {
            for (key in targetStringKeys) {
                val rawValue = extractStringTagRawContent(locale, key) ?: continue
                val lower = rawValue.lowercase()

                for (buzzword in forbiddenBuzzwords) {
                    assertFalse(
                        "String key '$key' in locale '$locale' must NOT contain buzzword '$buzzword' (content: '$rawValue')",
                        lower.contains(buzzword.lowercase())
                    )
                }
            }
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.7")
    fun testGermanAppreciativeCopyExactMatch() {
        assertEquals(
            "Unterstütze die Weiterentwicklung von aTrainingTracker.",
            unescapeXml(extractStringTagRawContent("de", "supporter_screen_subtitle")!!)
        )
        assertEquals(
            "Danke, dass du die Entwicklung von aTrainingTracker unterstützt!",
            unescapeXml(extractStringTagRawContent("de", "supporter_active_tier_thank_you")!!)
        )
        assertEquals(
            "100% Kostenlose Kernfunktionen",
            unescapeXml(extractStringTagRawContent("de", "supporter_core_invariant_title")!!)
        )
        assertEquals(
            "Trainingsaufzeichnung, Kartenanzeige, alle Smartphone-Sensoren (GPS, ATT-Fused, Barometer), 1 externer Sensor (BLE/ANT+) und Offline-GPX/TCX/FIT-Exporte sind 100% kostenlos und werbefrei. Jeder Beitrag als Unterstützer schaltet unbegrenzt viele externe Sensoren frei und fließt direkt in die laufende Weiterentwicklung, Pflege und Verbesserung von aTrainingTracker – danke, dass du hilfst, die App weiter voranzubringen!",
            unescapeXml(extractStringTagRawContent("de", "supporter_core_invariant_body")!!)
        )
        assertEquals(
            "Weiterentwicklung unterstützen",
            unescapeXml(extractStringTagRawContent("de", "jubilee_supporter_appeal_title")!!)
        )
        assertEquals(
            "Außerdem kannst du die Weiterentwicklung von aTrainingTracker auch finanziell unterstützen:",
            unescapeXml(extractStringTagRawContent("de", "jubilee_supporter_appeal_message")!!)
        )
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.7")
    fun testEnglishAppreciativeCopyExactMatch() {
        assertEquals(
            "Support the ongoing development of aTrainingTracker.",
            unescapeXml(extractStringTagRawContent("", "supporter_screen_subtitle")!!)
        )
        assertEquals(
            "Thank you for supporting the development of aTrainingTracker!",
            unescapeXml(extractStringTagRawContent("", "supporter_active_tier_thank_you")!!)
        )
        assertEquals(
            "100% Free Core",
            unescapeXml(extractStringTagRawContent("", "supporter_core_invariant_title")!!)
        )
        assertEquals(
            "Core workout recording, map display, all smartphone sensors (GPS, ATT-Fused, barometer), 1 external sensor (BLE/ANT+), and offline GPX/TCX/FIT export are 100% free and ad-free. Every Supporter contribution unlocks unlimited external sensors and goes directly toward the ongoing development, maintenance, and improvement of aTrainingTracker—thank you for helping keep the app moving forward!",
            unescapeXml(extractStringTagRawContent("", "supporter_core_invariant_body")!!)
        )
        assertEquals(
            "Support Development",
            unescapeXml(extractStringTagRawContent("", "jubilee_supporter_appeal_title")!!)
        )
        assertEquals(
            "You can also financially support the ongoing development of aTrainingTracker:",
            unescapeXml(extractStringTagRawContent("", "jubilee_supporter_appeal_message")!!)
        )
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.7")
    fun testSupporterCoreInvariantBodyClarifiesSmartphoneAndExternalSensorScopeAcrossAllNineLocales() {
        for (locale in supportedLocales) {
            val body = unescapeXml(extractStringTagRawContent(locale, "supporter_core_invariant_body")!!)
            assertTrue(
                "supporter_core_invariant_body in '$locale' must list GPS",
                body.contains("GPS")
            )
            assertTrue(
                "supporter_core_invariant_body in '$locale' must list ATT-Fused",
                body.contains("ATT-Fused")
            )
            assertTrue(
                "supporter_core_invariant_body in '$locale' must clarify 1 external sensor (BLE/ANT+)",
                body.contains("BLE/ANT+") && body.contains("1")
            )
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.7")
    fun testSupporterCoreInvariantBodyOmitsPermanentFreePromiseAcrossAllNineLocales() {
        val forbiddenPermanentTerms = listOf(
            "forever", "dauerhaft", "voor altijd", "今後もずっと",
            "pour toujours", "toujours", "siempre", "per sempre", "para sempre", "na zawsze",
            "remain", "bleiben", "restent", "rimangono", "permanecem", "pozostają", "blijven"
        )
        for (locale in supportedLocales) {
            val body = unescapeXml(extractStringTagRawContent(locale, "supporter_core_invariant_body")!!)
            val lower = body.lowercase()
            for (term in forbiddenPermanentTerms) {
                assertFalse(
                    "supporter_core_invariant_body in '$locale' must NOT promise permanent free tier via '$term' (ATT-10564, content: '$body')",
                    lower.contains(term.lowercase())
                )
            }
        }
    }

    @Test
    @Tst("TST-SET-086", "TST-SET-086.10", "TST-SET-085")
    fun testPioneerBadgeLabelsOmitRedundantStarPrefixAcrossAllNineLocales() {
        val emojiPattern = Pattern.compile("[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]")
        for (locale in supportedLocales) {
            val label = unescapeXml(extractStringTagRawContent(locale, "pioneer_badge_label")!!)
            val labelWithYear = unescapeXml(extractStringTagRawContent(locale, "pioneer_badge_label_with_year")!!)

            assertFalse("pioneer_badge_label in '$locale' must not be blank", label.isBlank())
            assertFalse("pioneer_badge_label_with_year in '$locale' must not be blank", labelWithYear.isBlank())
            assertFalse(
                "pioneer_badge_label in '$locale' must omit literal '★' prefix (found '$label')",
                label.contains("★")
            )
            assertFalse(
                "pioneer_badge_label_with_year in '$locale' must omit literal '★' prefix (found '$labelWithYear')",
                labelWithYear.contains("★")
            )
            assertFalse(
                "pioneer_badge_label in '$locale' must contain zero decorative emojis",
                emojiPattern.matcher(label).find()
            )
            assertFalse(
                "pioneer_badge_label_with_year in '$locale' must contain zero decorative emojis",
                emojiPattern.matcher(labelWithYear).find()
            )
            assertTrue(
                "pioneer_badge_label_with_year in '$locale' must preserve positional %1\$d specifier",
                labelWithYear.contains("%1\$d")
            )
        }

        assertEquals("Pioneer", unescapeXml(extractStringTagRawContent("", "pioneer_badge_label")!!))
        assertEquals("Pioneer (Since %1\$d)", unescapeXml(extractStringTagRawContent("", "pioneer_badge_label_with_year")!!))
        assertEquals("Pioneer", unescapeXml(extractStringTagRawContent("de", "pioneer_badge_label")!!))
        assertEquals("Pioneer (Seit %1\$d)", unescapeXml(extractStringTagRawContent("de", "pioneer_badge_label_with_year")!!))
    }

    @Test
    fun testPioneerThankYouBodyEliminatesAntPlusAndMatchesExactCopy() {
        val formatArgPattern = Pattern.compile("%(?:\\d+\\$)?[sdfoxXeEgGaA]")
        val emojiPattern = Pattern.compile("[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]")

        for (locale in supportedLocales) {
            val rawValue = extractStringTagRawContent(locale, "pioneer_thank_you_body")
            assertNotNull("pioneer_thank_you_body must exist in locale '$locale'", rawValue)
            assertFalse("pioneer_thank_you_body must not be blank in locale '$locale'", rawValue!!.trim().isEmpty())

            assertFalse(
                "pioneer_thank_you_body in locale '$locale' must not contain format specifiers (found in '$rawValue')",
                formatArgPattern.matcher(rawValue).find()
            )

            assertFalse(
                "pioneer_thank_you_body in locale '$locale' must not contain decorative emojis per ATT-5400 (found in '$rawValue')",
                emojiPattern.matcher(rawValue).find()
            )

            assertFalse(
                "pioneer_thank_you_body in locale '$locale' must NOT contain 'ANT+' reference (found in '$rawValue')",
                rawValue.lowercase().contains("ant+")
            )
        }

        assertEquals(
            "Danke, dass du bereits mit einer früheren Version von aTrainingTracker deine Trainings aufgezeichnet hast! " +
                "Unbegrenzte Sensoren und alle zukünftigen Funktionen sind für dich dauerhaft freigeschaltet. " +
                "Über eine freiwillige finanzielle Unterstützung für die Weiterentwicklung würden wir uns trotzdem sehr freuen.",
            unescapeXml(extractStringTagRawContent("de", "pioneer_thank_you_body")!!)
        )

        assertEquals(
            "Thank you for recording your workouts with an earlier version of aTrainingTracker! " +
                "Unlimited sensors and all future features are permanently unlocked for you. " +
                "Nevertheless, we would still be very happy about voluntary financial support for ongoing development.",
            unescapeXml(extractStringTagRawContent("", "pioneer_thank_you_body")!!)
        )
    }

    @Test
    @Tst("TST-SET-085", "TST-SET-085.8")
    fun testPioneerPreCutoffBodyNineLocaleParityAndHygiene() {
        val formatArgPattern = Pattern.compile("%(?:\\d+\\$)?[sdfoxXeEgGaA]")
        val emojiPattern = Pattern.compile("[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]")
        val dateVariants = listOf("2027-01-31", "31.01.2027", "31/01/2027", "31-01-2027", "2027年1月31日")

        for (locale in supportedLocales) {
            val rawValue = extractStringTagRawContent(locale, "pioneer_pre_cutoff_body")
            assertNotNull("pioneer_pre_cutoff_body must exist in locale '$locale'", rawValue)
            val text = unescapeXml(rawValue!!)
            assertFalse("pioneer_pre_cutoff_body must not be blank in locale '$locale'", text.isEmpty())
            assertFalse(
                "pioneer_pre_cutoff_body in '$locale' must not contain format specifiers",
                formatArgPattern.matcher(rawValue).find()
            )
            assertFalse(
                "pioneer_pre_cutoff_body in '$locale' must not contain decorative emojis (ATT-5400)",
                emojiPattern.matcher(rawValue).find()
            )
            assertFalse(
                "pioneer_pre_cutoff_body in '$locale' must not contain 'ANT+'",
                text.lowercase().contains("ant+")
            )
            assertTrue(
                "pioneer_pre_cutoff_body in '$locale' must state the 2027-01-31 cutoff date (found '$text')",
                dateVariants.any { text.contains(it) }
            )
            assertTrue(
                "pioneer_pre_cutoff_body in '$locale' must mention 1 workout (found '$text')",
                text.contains("1")
            )
        }
    }

    @Test
    fun testPersonaSubtitlesAndGarageMatchBadgeNineLocaleParityAndHygiene() {
        // TST-SET-117.5
        val keys = listOf(
            "supporter_plan_subtitle_bronze_monthly",
            "supporter_plan_subtitle_bronze_yearly",
            "supporter_plan_subtitle_silver_yearly",
            "supporter_plan_subtitle_gold_yearly",
            "supporter_plan_subtitle_diamond_yearly",
            "supporter_garage_match_badge",
            "supporter_free_trial_badge",
            "supporter_trial_dialog_hint",
            "supporter_billing_purchase_pending",
            "supporter_billing_unavailable",
            "supporter_billing_purchase_error"
        )
        val renewalKey = "supporter_trial_renewal_subtitle"
        val activatedKey = "supporter_billing_purchase_activated"
        val formatArgPattern = Pattern.compile("%(?:\\d+\\$)?[sdfoxXeEgGaA]")
        val emojiPattern = Pattern.compile("[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]")
        val forbiddenBuzzwords = listOf(
            "15+ Jahre", "15+ years", "indie", "seit 2011", "since 2011",
            "datenschutz", "privacy", "unabhängig", "independent"
        )

        for (locale in supportedLocales) {
            val dirName = if (locale.isEmpty()) "values" else "values-$locale"
            val strings = com.atrainingtracker.testing.LocalizationTestCache.getStrings(
                dirName,
                "strings_monetization.xml"
            )
            for (key in keys) {
                val rawValue = strings[key]
                assertNotNull("Key '$key' must exist in $dirName/strings_monetization.xml", rawValue)
                assertFalse("Key '$key' must not be blank in $dirName", rawValue!!.trim().isEmpty())
                assertFalse(
                    "Key '$key' in $dirName must not contain format specifiers",
                    formatArgPattern.matcher(rawValue).find()
                )
                assertFalse(
                    "Key '$key' in $dirName must not contain emojis (ATT-5400)",
                    emojiPattern.matcher(rawValue).find()
                )
                val lower = rawValue.lowercase()
                for (buzzword in forbiddenBuzzwords) {
                    assertFalse(
                        "Key '$key' in $dirName must not contain buzzword '$buzzword'",
                        lower.contains(buzzword.lowercase())
                    )
                }
            }
            val activatedValue = strings[activatedKey]
            assertNotNull("Key '$activatedKey' must exist in $dirName/strings_monetization.xml", activatedValue)
            assertFalse("Key '$activatedKey' must not be blank in $dirName", activatedValue!!.trim().isEmpty())
            assertTrue(
                "Key '$activatedKey' in $dirName must include positional '%1\$s' placeholder",
                activatedValue.contains("%1\$s")
            )
            assertFalse(
                "Key '$activatedKey' in $dirName must not contain emojis (ATT-5400)",
                emojiPattern.matcher(activatedValue).find()
            )
            val renewalValue = strings[renewalKey]
            assertNotNull("Key '$renewalKey' must exist in $dirName/strings_monetization.xml", renewalValue)
            assertFalse("Key '$renewalKey' must not be blank in $dirName", renewalValue!!.trim().isEmpty())
            org.junit.Assert.assertTrue(
                "Key '$renewalKey' in $dirName must include positional '%1\$s' placeholder",
                renewalValue.contains("%1\$s")
            )
            assertFalse(
                "Key '$renewalKey' in $dirName must not contain emojis (ATT-5400)",
                emojiPattern.matcher(renewalValue).find()
            )
            val renewalLower = renewalValue.lowercase()
            for (buzzword in forbiddenBuzzwords) {
                assertFalse(
                    "Key '$renewalKey' in $dirName must not contain buzzword '$buzzword'",
                    renewalLower.contains(buzzword.lowercase())
                )
            }
        }
    }

    @Test
    @Tst("TST-UI-2811.3")
    fun testOpenSourceStringsNineLocaleParityZeroEmojisAndPlayPolicyGuard_tstUi2811_3() {
        val openSourceKeys = listOf(
            "supporter_tier_open_source",
            "launcher_icon_open_source",
            "sporting_journey_tier_open_source",
            "supporter_open_source_title",
            "supporter_open_source_body",
            "supporter_open_source_sponsors_body",
            "supporter_open_source_sponsors_cta"
        )
        val formatArgPattern = Pattern.compile("%(?:\\d+\\$)?[sdfoxXeEgGaA]")
        val emojiPattern = Pattern.compile("[\\x{1F300}-\\x{1F64F}\\x{1F680}-\\x{1F6FF}\\x{2600}-\\x{26FF}\\x{2700}-\\x{27BF}]")
        val forbiddenTerms = listOf(
            "15+ Jahre", "15+ years", "indie", "seit 2011", "since 2011",
            "datenschutz", "privacy", "unabhängig", "independent",
            "github apk", "free apk", "kostenlose apk", "sideload"
        )

        for (locale in supportedLocales) {
            val dirName = if (locale.isEmpty()) "values" else "values-$locale"
            val strings = LocalizationTestCache.getStrings(dirName, "strings_monetization.xml")
            for (key in openSourceKeys) {
                val rawValue = strings[key]
                assertNotNull("Key '$key' must exist in $dirName/strings_monetization.xml", rawValue)
                assertFalse("Key '$key' must not be blank in $dirName", rawValue!!.trim().isEmpty())
                assertFalse("Key '$key' in $dirName must not contain format specifiers", formatArgPattern.matcher(rawValue).find())
                assertFalse("Key '$key' in $dirName must not contain decorative emojis", emojiPattern.matcher(rawValue).find())
                val lower = rawValue.lowercase()
                for (term in forbiddenTerms) {
                    assertFalse("Key '$key' in $dirName must not contain '$term'", lower.contains(term))
                }
            }
            // Play flavor strings in strings.xml must never mention GitHub Sponsors or free GitHub APK
            for (playKey in targetStringKeys) {
                val playVal = extractStringTagRawContent(locale, playKey)?.lowercase() ?: continue
                assertFalse("Play string '$playKey' in '$locale' must never mention github", playVal.contains("github"))
                assertFalse("Play string '$playKey' in '$locale' must never mention apk", playVal.contains("apk"))
            }
        }
    }
}
