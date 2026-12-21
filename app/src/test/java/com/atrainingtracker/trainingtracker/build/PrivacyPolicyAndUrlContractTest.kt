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

package com.atrainingtracker.trainingtracker.build

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Contract test suite verifying V5.0.0 `privacy.md` completeness (including Google Play User Data
 * retention & deletion disclosures) and 9-locale `url_privacy` master-branch unification
 * (REQ-PRI-008, TST-PRI-007, ATT-10167, ATT-10813).
 */
class PrivacyPolicyAndUrlContractTest {

    companion object {
        private const val EXPECTED_PRIVACY_URL =
            "https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md"
        private const val MANDATORY_LIMITED_USE_STATEMENT =
            "The use of information received from Health Connect will adhere to the " +
                "Health Connect Permissions policy, including the Limited Use requirements."
        private val ALL_LOCALES = listOf(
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
    }

    private fun findRepoFile(repoRelativePath: String, appRelativePath: String): File {
        val candidates = listOf(
            File(repoRelativePath),
            File(appRelativePath),
            File("../$repoRelativePath"),
            File("../$appRelativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $repoRelativePath from ${File(".").absolutePath}")
    }

    @Tst("TST-PRI-007.1")
    @Test
    fun privacyMd_disclosesAllManifestHealthConnectPermissionsAndLimitedUse_tstPri007_1() {
        val manifestFile = findRepoFile("app/src/main/AndroidManifest.xml", "src/main/AndroidManifest.xml")
        val privacyFile = findRepoFile("privacy.md", "../privacy.md")
        val privacyText = privacyFile.readText()

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifestFile)
        val usesPermissions = doc.getElementsByTagName("uses-permission")
        val healthPermissions = (0 until usesPermissions.length)
            .map { (usesPermissions.item(it) as Element).getAttribute("android:name") }
            .filter { it.startsWith("android.permission.health.") }
            .toSet()

        assertEquals(
            "Expected exactly 12 Health Connect permissions in AndroidManifest.xml",
            12,
            healthPermissions.size
        )
        for (perm in healthPermissions) {
            assertTrue(
                "privacy.md must disclose declared Health Connect permission $perm (REQ-PRI-008.1)",
                privacyText.contains(perm)
            )
        }

        assertTrue(
            "privacy.md must contain Google's mandatory verbatim Health Connect Limited Use statement",
            privacyText.contains(MANDATORY_LIMITED_USE_STATEMENT)
        )
    }

    @Tst("TST-PRI-007.1")
    @Test
    fun privacyMd_disclosesV5ServicesAndBillingWithoutStaleFreeOnlyClaim_tstPri007_1() {
        val privacyText = findRepoFile("privacy.md", "../privacy.md").readText()

        assertFalse(
            "privacy.md must not claim the service is provided solely 'at no cost'",
            privacyText.contains("at no cost", ignoreCase = true)
        )

        val requiredDisclosures = listOf(
            "Google Play Billing",
            "Supporter",
            "Strava",
            "Dropbox",
            "Google Drive",
            "https://www.googleapis.com/auth/drive.file",
            "Google Play Services",
            "Firebase Crashlytics",
            "firebase-analytics",
            "Open-Meteo",
            "skadi",
            "Mapsforge",
            "Freizeitkarte",
            "System Photo Picker"
        )
        for (token in requiredDisclosures) {
            assertTrue(
                "privacy.md must disclose V5.0.0 service/guarantee '$token' (REQ-PRI-008.1)",
                privacyText.contains(token)
            )
        }
    }

    @Tst("TST-PRI-007.2")
    @Test
    fun urlPrivacy_pointsToMasterAcrossAllNineLocalesWithZeroDevelopReferences_tstPri007_2() {
        val factory = DocumentBuilderFactory.newInstance()
        for (localeDir in ALL_LOCALES) {
            val stringsFile = findRepoFile(
                "app/src/main/res/$localeDir/strings.xml",
                "src/main/res/$localeDir/strings.xml"
            )
            val rawText = stringsFile.readText()
            assertFalse(
                "$localeDir/strings.xml must not reference blob/develop/privacy.md",
                rawText.contains("blob/develop/privacy.md")
            )

            val doc = factory.newDocumentBuilder().parse(stringsFile)
            val strings = doc.getElementsByTagName("string")
            var resolvedUrl: String? = null
            for (i in 0 until strings.length) {
                val elem = strings.item(i) as Element
                if (elem.getAttribute("name") == "url_privacy") {
                    resolvedUrl = elem.textContent.trim()
                    break
                }
            }
            assertEquals(
                "$localeDir/strings.xml url_privacy must point to master branch (REQ-PRI-008.2)",
                EXPECTED_PRIVACY_URL,
                resolvedUrl
            )
        }
    }

    @Tst("TST-PRI-007.3")
    @Test
    fun privacyMd_disclosesDataRetentionAndDeletionProcess_tstPri007_3() {
        val privacyText = findRepoFile("privacy.md", "../privacy.md").readText()

        val requiredDeletionTokens = listOf(
            "## Data Retention and Deletion",
            "### How to Submit a Data Deletion Request",
            "Clear storage",
            "uninstalling the app",
            "Android Health Connect Data",
            "Optional Third-Party Integrations",
            "Firebase Crashlytics Diagnostics",
            "no manual user-specific deletion process",
            "rainer.blind@gmail.com",
            "Data Deletion Request",
            "30 days"
        )
        for (token in requiredDeletionTokens) {
            assertTrue(
                "privacy.md must disclose data retention & deletion requirement '$token' (REQ-PRI-008.5)",
                privacyText.contains(token)
            )
        }
    }
}
