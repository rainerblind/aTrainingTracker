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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Validates AndroidManifest component security, GPX intent filter scoping, and build configuration invariants
 * (REQ-BLD-003, TST-BLD-003).
 */
class ManifestAndBuildConfigContractTest {

    private fun findRepoRootFile(relativePath: String, appRelativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File(appRelativePath),
            File("../$relativePath"),
            File("../$appRelativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $relativePath in working directory: ${File(".").absolutePath}")
    }

    private fun findAndroidManifestFile(): File =
        findRepoRootFile("app/src/main/AndroidManifest.xml", "src/main/AndroidManifest.xml")

    private fun findGradlePropertiesFile(): File =
        findRepoRootFile("gradle.properties", "../gradle.properties")

    private fun findAppBuildGradleFile(): File =
        findRepoRootFile("app/build.gradle", "build.gradle")

    private fun parseManifestDocument(): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        val builder = factory.newDocumentBuilder()
        return builder.parse(findAndroidManifestFile())
    }

    @Test
    fun testConfigPebbleViewsActivity_notExported() {
        val doc = parseManifestDocument()
        val activities: NodeList = doc.getElementsByTagName("activity")
        var pebbleActivity: Element? = null

        for (i in 0 until activities.length) {
            val element = activities.item(i) as Element
            val name = element.getAttribute("android:name")
            if (name.contains("ConfigPebbleViewsActivity")) {
                pebbleActivity = element
                break
            }
        }

        assertEquals(
            "Decommissioned ConfigPebbleViewsActivity must be removed from AndroidManifest.xml (REQ-UI-2802 / ATT-8130)",
            null,
            pebbleActivity
        )

        val services: NodeList = doc.getElementsByTagName("service")
        for (i in 0 until services.length) {
            val element = services.item(i) as Element
            val name = element.getAttribute("android:name")
            assertFalse(
                "Decommissioned Pebble service must be removed from AndroidManifest.xml: $name",
                name.contains("PebbleService")
            )
        }
    }

    @Test
    fun testGpxImportActivity_intentFiltersHardened() {
        val doc = parseManifestDocument()
        val activities = doc.getElementsByTagName("activity")
        var gpxActivity: Element? = null

        for (i in 0 until activities.length) {
            val element = activities.item(i) as Element
            val name = element.getAttribute("android:name")
            if (name.contains("GpxImportActivity")) {
                gpxActivity = element
                break
            }
        }

        assertNotNull("GpxImportActivity must be declared in AndroidManifest.xml (REQ-BLD-003.2)", gpxActivity)

        val intentFilters = gpxActivity!!.getElementsByTagName("intent-filter")
        assertTrue("GpxImportActivity must declare intent filters", intentFilters.length > 0)

        for (i in 0 until intentFilters.length) {
            val filter = intentFilters.item(i) as Element
            val dataElements = filter.getElementsByTagName("data")

            var hasHostWildcard = false
            var hasFileScheme = false
            var hasOctetStream = false
            var hasPathPatternOrSuffix = false

            for (j in 0 until dataElements.length) {
                val data = dataElements.item(j) as Element
                val host = data.getAttribute("android:host")
                val scheme = data.getAttribute("android:scheme")
                val mimeType = data.getAttribute("android:mimeType")
                val pathPattern = data.getAttribute("android:pathPattern")
                val pathSuffix = data.getAttribute("android:pathSuffix")

                if (host == "*") hasHostWildcard = true
                if (scheme == "file") hasFileScheme = true
                if (mimeType == "application/octet-stream") hasOctetStream = true
                if (pathPattern.isNotEmpty() || pathSuffix.isNotEmpty()) hasPathPatternOrSuffix = true
            }

            assertFalse(
                "GpxImportActivity intent-filter must not use invalid/redundant android:host=\"*\" (REQ-BLD-003.2)",
                hasHostWildcard
            )
            assertFalse(
                "GpxImportActivity intent-filter must not use obsolete android:scheme=\"file\" (REQ-BLD-003.2)",
                hasFileScheme
            )
            if (hasOctetStream) {
                assertTrue(
                    "application/octet-stream in GpxImportActivity must be scoped with .gpx path pattern or suffix (REQ-BLD-003.2)",
                    hasPathPatternOrSuffix
                )
            }
        }
    }

    @Test
    fun testManifest_permissionAndMemoryInvariantsPreserved() {
        val doc = parseManifestDocument()

        // 1. Verify ACCESS_BACKGROUND_LOCATION is actively declared (REQ-TRK-015 / REQ-BLD-003.3)
        val permissions = doc.getElementsByTagName("uses-permission")
        var hasBackgroundLocation = false
        for (i in 0 until permissions.length) {
            val element = permissions.item(i) as Element
            if (element.getAttribute("android:name") == "android.permission.ACCESS_BACKGROUND_LOCATION") {
                hasBackgroundLocation = true
                break
            }
        }
        assertTrue(
            "AndroidManifest.xml must declare android.permission.ACCESS_BACKGROUND_LOCATION for Android 14+ FGS recovery (REQ-TRK-015, REQ-BLD-003.3)",
            hasBackgroundLocation
        )

        // 2. Verify largeHeap="true" is preserved (REQ-PER-012 / REQ-BLD-003.4)
        val applications = doc.getElementsByTagName("application")
        assertTrue("AndroidManifest.xml must declare <application>", applications.length > 0)
        val app = applications.item(0) as Element
        assertEquals(
            "Application must retain android:largeHeap=\"true\" for period heatmap memory budget (REQ-PER-012, REQ-BLD-003.4)",
            "true",
            app.getAttribute("android:largeHeap")
        )
    }

    @Test
    fun testManifest_modifyAudioSettingsPermissionDeclared() {
        val doc = parseManifestDocument()
        val permissions = doc.getElementsByTagName("uses-permission")
        var hasModifyAudioSettings = false
        for (i in 0 until permissions.length) {
            val element = permissions.item(i) as Element
            if (element.getAttribute("android:name") == "android.permission.MODIFY_AUDIO_SETTINGS") {
                hasModifyAudioSettings = true
                break
            }
        }
        assertTrue(
            "AndroidManifest.xml must declare android.permission.MODIFY_AUDIO_SETTINGS for Bike Bell speaker routing and volume boost (REQ-UI-421.4c, TST-UI-384.9)",
            hasModifyAudioSettings
        )
    }

    @Tst("TST-UI-455.3", "TST-BLD-003.4")
    @Test
    fun testManifest_omitsBroadMediaAndUnusedFgsPermissions_tstUi455_3() {
        val doc = parseManifestDocument()
        val permissions = doc.getElementsByTagName("uses-permission")
        val declared = mutableSetOf<String>()
        for (i in 0 until permissions.length) {
            val element = permissions.item(i) as Element
            declared.add(element.getAttribute("android:name"))
        }
        val prohibited = listOf(
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.FOREGROUND_SERVICE_HEALTH",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
            "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
            "android.permission.ACCESS_ADSERVICES_AD_ID"
        )
        for (perm in prohibited) {
            assertFalse(
                "AndroidManifest.xml must NOT declare $perm (REQ-UI-455.3 / REQ-BLD-003.6 / ATT-10168)",
                declared.contains(perm)
            )
        }
        assertTrue(
            "AndroidManifest.xml must retain FOREGROUND_SERVICE_LOCATION",
            declared.contains("android.permission.FOREGROUND_SERVICE_LOCATION")
        )
    }

    @Tst("TST-BLD-003.4")
    @Test
    fun testBuildGradle_omitsFirebaseAnalyticsAndRetainsCrashlytics_tstBld003_4() {
        val content = findAppBuildGradleFile().readText()
        assertFalse(
            "app/build.gradle must NOT include com.google.firebase:firebase-analytics (REQ-BLD-003.6 / ATT-10168)",
            content.contains("com.google.firebase:firebase-analytics")
        )
        assertTrue(
            "app/build.gradle must retain com.google.firebase:firebase-crashlytics",
            content.contains("com.google.firebase:firebase-crashlytics")
        )
        assertTrue(
            "app/build.gradle must retain com.google.firebase:firebase-bom",
            content.contains("com.google.firebase:firebase-bom:")
        )
    }

    @Test
    fun testManifest_backgroundLocationRationaleCommentDocumented() {
        val content = findAndroidManifestFile().readText()

        assertFalse(
            "AndroidManifest.xml must NOT contain misleading stale comment claiming background location is not necessary (REQ-BLD-003.3)",
            content.contains("Not necessary since we track within a background service")
        )
        assertTrue(
            "AndroidManifest.xml comment must document Android 14+ FGS START_STICKY recovery contract (REQ-TRK-015, REQ-BLD-003.3)",
            content.contains("START_STICKY") && content.contains("REQ-TRK-015")
        )
    }

    @Test
    fun testGradleProperties_agp9OptOutFlagsDocumented() {
        val content = findGradlePropertiesFile().readText()

        assertTrue(
            "gradle.properties must document AGP 9 deprecation flags retention (REQ-BLD-003.4)",
            content.contains("REQ-BLD-003.4")
        )
        assertTrue(
            "gradle.properties must retain android.newDsl=false for Secrets Gradle Plugin compatibility",
            content.contains("android.newDsl=false")
        )
        assertTrue(
            "gradle.properties must retain android.builtInKotlin=false",
            content.contains("android.builtInKotlin=false")
        )
        assertTrue(
            "gradle.properties must enable android.nonFinalResIds=true for incremental Kotlin compilation (REQ-BLD-003.4, ATT-9365)",
            content.contains("android.nonFinalResIds=true")
        )
        assertTrue(
            "gradle.properties must enable android.enableAppCompileTimeRClass=true to isolate R.jar on resource edits (REQ-BLD-003.4, ATT-9365)",
            content.contains("android.enableAppCompileTimeRClass=true")
        )
    }

    @Test
    fun testBuildGradle_schichtStampingAndCacheStableDebugSuffix() {
        val content = findAppBuildGradleFile().readText()

        assertTrue(
            "app/build.gradle must define normalizeSchichtName helper for ASCII umlaut normalization (ATT-9960)",
            content.contains("def normalizeSchichtName")
        )
        for (umlautMapping in listOf(
            "replace(\"ä\", \"ae\")",
            "replace(\"Ä\", \"Ae\")",
            "replace(\"ö\", \"oe\")",
            "replace(\"Ö\", \"Oe\")",
            "replace(\"ü\", \"ue\")",
            "replace(\"Ü\", \"Ue\")",
            "replace(\"ß\", \"ss\")"
        )) {
            assertTrue(
                "app/build.gradle normalizeSchichtName must include $umlautMapping (ATT-9960)",
                content.contains(umlautMapping)
            )
        }
        assertTrue(
            "app/build.gradle must sanitize non-[A-Za-z0-9._-] characters (ATT-9960)",
            content.contains("[^A-Za-z0-9._-]")
        )
        assertTrue(
            "app/build.gradle must support optional -PstampSchichtName property (ATT-9960)",
            content.contains("project.findProperty('stampSchichtName')")
        )
        assertTrue(
            "app/build.gradle must keep default debug versionNameSuffix cache-stable unless stampGitHash or stampSchichtName is provided (Rule 8.6, ATT-9960)",
            content.contains("versionNameSuffix = debugVersionNameSuffix")
        )

        val releaseBlockMatch = Regex("""release\s*\{[\s\S]*?\n\s{8}\}""").find(content)
        assertNotNull("app/build.gradle must define buildTypes.release", releaseBlockMatch)
        assertFalse(
            "buildTypes.release must NOT apply debug versionNameSuffix stamping (ATT-9960)",
            releaseBlockMatch!!.value.contains("versionNameSuffix")
        )
    }

    @Tst("TST-PRO-143.2")
    @Test
    fun testBuildGradle_betaVersionNameOverrideContract() {
        val content = findAppBuildGradleFile().readText()

        assertTrue(
            "app/build.gradle must preserve literal versionName = \"5.0.0-dev\" in defaultConfig (REQ-PRO-144.2)",
            Regex("""versionName\s*=\s*"\d+\.\d+(\.\d+)?-dev"""").containsMatchIn(content)
        )
        assertTrue(
            "app/build.gradle must support optional -PbetaVersionName property (REQ-PRO-144.2, ATT-9982)",
            content.contains("project.findProperty('betaVersionName')")
        )
        assertTrue(
            "app/build.gradle must validate -PbetaVersionName against <base>-beta.<YYYY-MM-DD> and throw GradleException (REQ-PRO-144.2)",
            content.contains("""-beta\.[0-9]{4}-[0-9]{2}-[0-9]{2}""") &&
                content.contains("throw new GradleException")
        )
        assertTrue(
            "app/build.gradle defaultConfig must apply betaVersionNameProp only when provided (REQ-PRO-144.2)",
            content.contains("if (betaVersionNameProp)") &&
                content.contains("versionName = betaVersionNameProp")
        )
    }

    @Tst("TST-SET-151.1")
    @Test
    fun testBuildGradle_openSourceDistributionFlavorAndCompatibilityAliasesContract_tstSet151_1() {
        val content = findAppBuildGradleFile().readText()

        assertTrue("app/build.gradle must declare distribution flavor dimension", content.contains("flavorDimensions += \"distribution\""))
        assertTrue("app/build.gradle must declare play default flavor", content.contains("isDefault = true") && content.contains("IS_OPEN_SOURCE_BUILD\", \"false\""))
        assertTrue("app/build.gradle must declare opensource flavor with .opensource suffix", content.contains("applicationIdSuffix \".opensource\"") && content.contains("IS_OPEN_SOURCE_BUILD\", \"true\""))
        assertTrue("app/build.gradle must disable Opensource GoogleServices/Crashlytics tasks", content.contains(".name.contains(\"Opensource\")") && content.contains("GoogleServices") && content.contains("Crashlytics"))
        assertTrue("app/build.gradle must define Robolectric-safe testDebugUnitTest compatibility task", content.contains("tasks.register(\"testDebugUnitTest\", Test)") && content.contains("generatePlayDebugUnitTestConfig") && content.contains("playUnitTest.inputs.files"))
        for (alias in listOf(
            "compileDebugUnitTestKotlin",
            "compileDebugAndroidTestKotlin",
            "installDebug",
            "checkDebugDuplicateClasses",
            "lintDebug",
            "koverXmlReportDebug"
        )) {
            assertTrue("app/build.gradle must preserve compatibility task alias '$alias'", content.contains("tasks.register(\"$alias\")"))
        }
        for (mirror in listOf("mirrorPlayDebugApk", "mirrorPlayReleaseBundleAndMapping", "mirrorPlayReleaseApkAndMapping", "mirrorLintPlayDebugReports", "mirrorKoverReportPlayDebug")) {
            assertTrue("app/build.gradle must wire finalizedBy mirror '$mirror'", content.contains(mirror))
        }
    }

    @Tst("TST-SET-151.2")
    @Test
    fun testManifest_openSourceFlavorOverlayAndApplicationIdScopedAuthorities_tstSet151_2() {
        val mainDoc = parseManifestDocument()
        val providers = mainDoc.getElementsByTagName("provider")
        assertTrue("Main manifest must declare at least one <provider>", providers.length > 0)
        for (i in 0 until providers.length) {
            val provider = providers.item(i) as Element
            val authorities = provider.getAttribute("android:authorities")
            assertTrue(
                "Every <provider> android:authorities must use \${applicationId} for side-by-side co-installation, found '$authorities'",
                authorities.contains("\${applicationId}")
            )
        }

        val opensourceManifest = findRepoRootFile("app/src/opensource/AndroidManifest.xml", "src/opensource/AndroidManifest.xml")
        assertTrue("app/src/opensource/AndroidManifest.xml must exist", opensourceManifest.exists())
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val osDoc = factory.newDocumentBuilder().parse(opensourceManifest)

        val appEl = osDoc.getElementsByTagName("application").item(0) as Element
        assertEquals("@mipmap/ic_launcher_open_source", appEl.getAttribute("android:icon"))
        assertEquals("@mipmap/ic_launcher_open_source_round", appEl.getAttribute("android:roundIcon"))

        val metaNodes = osDoc.getElementsByTagName("meta-data")
        var hasCrashlyticsOptOut = false
        for (i in 0 until metaNodes.length) {
            val meta = metaNodes.item(i) as Element
            if (meta.getAttribute("android:name") == "firebase_crashlytics_collection_enabled" &&
                meta.getAttribute("android:value") == "false"
            ) {
                hasCrashlyticsOptOut = true
            }
        }
        assertTrue("Opensource manifest must disable Crashlytics collection", hasCrashlyticsOptOut)

        val aliases = osDoc.getElementsByTagName("activity-alias")
        val aliasEnabled = mutableMapOf<String, String>()
        for (i in 0 until aliases.length) {
            val el = aliases.item(i) as Element
            aliasEnabled[el.getAttribute("android:name")] = el.getAttribute("android:enabled")
        }
        assertEquals("false", aliasEnabled[".trainingtracker.activities.MainActivityStandard"])
        assertEquals("true", aliasEnabled[".trainingtracker.activities.MainActivityOpenSource"])
    }

    @Tst("TST-BLD-004.2")
    @Test
    fun testBuildGradle_scopesProprietaryDepsToPlayImplementationAndDocumentsMapsBlocker_tstBld004_2() {
        val content = findAppBuildGradleFile().readText()
        val playOnlyDeps = listOf(
            "com.google.android.gms:play-services-location:21.4.0",
            "com.google.android.gms:play-services-auth:21.3.0",
            "com.google.android.play:review-ktx:2.0.2",
            "com.android.billingclient:billing-ktx:9.1.0",
            "com.google.firebase:firebase-bom:34.18.0",
            "com.google.firebase:firebase-crashlytics"
        )
        for (dep in playOnlyDeps) {
            val escaped = Regex.escape(dep)
            assertTrue(
                "app/build.gradle must declare '$dep' under playImplementation (REQ-BLD-004.2)",
                Regex("""playImplementation[\s(]+(?:platform\()?['"]$escaped['"]""").containsMatchIn(content)
            )
            assertFalse(
                "app/build.gradle must NOT declare '$dep' under unconditional implementation (REQ-BLD-004.2)",
                Regex("""(?<![A-Za-z])implementation[\s(]+(?:platform\()?['"]$escaped['"]""").containsMatchIn(content)
            )
        }
        assertTrue(
            "app/build.gradle must document the deferred Maps SDK F-Droid blocker (REQ-BLD-004.4)",
            content.contains("REQ-BLD-004.4") && content.contains("play-services-maps:20.0.0")
        )
    }
}
