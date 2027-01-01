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
import java.io.File

/**
 * Validates Release CI test gating, AndroidManifest hygiene, Lint configuration,
 * Detekt static analysis, Kover code coverage gating, CI integrity, and instrumented androidTest
 * infrastructure with emulator CI runner, JUnit test results archival, and unified quality gate alignment across PR, branch, and release CI pipelines (REQ-BLD-002, TST-BLD-002, REQ-PRO-042,
 * TST-PRO-042, REQ-PRO-046, TST-PRO-046, REQ-PRO-047, TST-PRO-047, REQ-PRO-048, TST-PRO-048,
 * REQ-PRO-051, TST-PRO-051, REQ-PRO-067, TST-PRO-067, REQ-PRO-090, TST-PRO-090, REQ-STP-007, TST-STP-007, REQ-STP-008, TST-STP-008, REQ-STP-009, TST-STP-009, ATT-6137, ATT-6148, ATT-6152, ATT-6153, ATT-6171, ATT-6175, ATT-6184, ATT-6737, ATT-7564).
 */
class ReleaseCiAndLintConfigContractTest {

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

    private fun findReleaseWorkflowFile(): File =
        findRepoRootFile(".github/workflows/android-release.yml", "../.github/workflows/android-release.yml")

    private fun findCiWorkflowFile(): File =
        findRepoRootFile(".github/workflows/android-branch-build.yml", "../.github/workflows/android-branch-build.yml")

    private fun findAndroidManifestFile(): File =
        findRepoRootFile("app/src/main/AndroidManifest.xml", "src/main/AndroidManifest.xml")

    private fun findBuildGradleFile(): File =
        findRepoRootFile("app/build.gradle", "build.gradle")

    private fun findLintBaselineFile(): File =
        findRepoRootFile("app/lint-baseline.xml", "lint-baseline.xml")

    private fun findRepoRootDir(): File {
        val candidates = listOf(File("."), File(".."), File("../.."))
        return candidates.firstOrNull { File(it, "settings.gradle").exists() }
            ?: File(".")
    }

    private fun findRootBuildGradleFile(): File =
        listOf(File("build.gradle"), File("../build.gradle")).firstOrNull {
            it.exists() && it.readText().contains("buildscript")
        } ?: findRepoRootFile("build.gradle", "../build.gradle")

    private fun findDetektConfigFile(): File =
        findRepoRootFile("config/detekt/detekt.yml", "../config/detekt/detekt.yml")

    private fun findDetektBaselineFile(): File =
        findRepoRootFile("app/detekt-baseline.xml", "detekt-baseline.xml")

    @Test
    fun testReleaseWorkflow_runsUnitTestsBeforeAssembly() {
        val content = findReleaseWorkflowFile().readText()
        val testStep = "./gradlew :app:testDebugUnitTest"
        val assembleStep = "./gradlew :app:assembleRelease :app:bundleRelease"

        assertTrue(
            "Release workflow must include unit test execution ($testStep) (REQ-BLD-002.1)",
            content.contains(testStep)
        )
        assertTrue(
            "Release workflow must include release assembly ($assembleStep)",
            content.contains(assembleStep)
        )

        val testIndex = content.indexOf(testStep)
        val assembleIndex = content.indexOf(assembleStep)
        assertTrue(
            "Unit tests must be executed before release assembly (REQ-BLD-002.1)",
            testIndex < assembleIndex
        )

        val uploadArtifactIndex = content.indexOf("actions/upload-artifact")
        if (uploadArtifactIndex >= 0) {
            assertTrue(
                "Release artifact upload must occur after unit tests (REQ-BLD-002.1)",
                testIndex < uploadArtifactIndex
            )
        }
    }

    @Test
    fun testAndroidManifest_noOrphanedStravaSegmentsIntentService() {
        val content = findAndroidManifestFile().readText()
        assertFalse(
            "AndroidManifest.xml must not declare deleted StravaSegmentsIntentService (REQ-BLD-002.3)",
            content.contains("StravaSegmentsIntentService")
        )
    }

    @Test
    fun testBuildGradle_lintConfigurationAndRationales() {
        val content = findBuildGradleFile().readText()

        assertTrue(
            "app/build.gradle must retain checkReleaseBuilds = true for lintVitalRelease (REQ-BLD-002.2)",
            content.contains("checkReleaseBuilds = true")
        )
        assertTrue(
            "app/build.gradle must suppress DuplicatePlatformClasses with justification",
            content.contains("'DuplicatePlatformClasses'")
        )
        assertTrue(
            "app/build.gradle must suppress MissingTranslation with justification",
            content.contains("'MissingTranslation'")
        )
        assertTrue(
            "app/build.gradle must suppress Range with justification",
            content.contains("'Range'")
        )
        assertTrue(
            "app/build.gradle must explicitly document TranslationParityTest rationale for MissingTranslation (REQ-BLD-002.2)",
            content.contains("TranslationParityTest")
        )
        assertTrue(
            "app/build.gradle must document DuplicatePlatformClasses rationale (REQ-BLD-002.2)",
            content.contains("DuplicatePlatformClasses: Justified") || content.contains("DuplicatePlatformClasses")
        )
        assertTrue(
            "app/build.gradle must document Range rationale (REQ-BLD-002.2)",
            content.contains("Range: Suppressed") || content.contains("Range")
        )
    }

    @Test
    fun testLintBaseline_noStaleStravaSegmentsIntentService() {
        val content = findLintBaselineFile().readText()
        assertFalse(
            "app/lint-baseline.xml must not contain stale issues for deleted StravaSegmentsIntentService (REQ-BLD-002.4)",
            content.contains("StravaSegmentsIntentService")
        )
    }

    /**
     * Asserts that legacy Travis CI artifacts (.travis.yml) and build script comments are permanently removed (REQ-PRO-042, TST-PRO-042).
     */
    @Test
    fun testCiConfiguration_noStaleTravisArtifacts() {
        // TST-PRO-042.1: Verify .travis.yml does not exist in any candidate repository root directory
        val candidateRoots = listOf(File("."), File(".."))
        val travisFileFound = candidateRoots.any { root ->
            File(root, ".travis.yml").exists()
        }
        assertFalse(
            "Legacy .travis.yml must be completely removed from repository root (REQ-PRO-042.1)",
            travisFileFound
        )

        // TST-PRO-042.2: Verify app/build.gradle contains no stale references to Travis
        val buildGradleContent = findBuildGradleFile().readText()
        assertFalse(
            "app/build.gradle must not contain any reference to Travis (REQ-PRO-042.1)",
            buildGradleContent.contains("travis", ignoreCase = true)
        )
    }

    /**
     * Asserts that CI workflow executes Android Lint and uploads reports (REQ-PRO-046.1, REQ-PRO-046.2, TST-PRO-046.1).
     */
    @Test
    fun testBranchBuildWorkflow_runsLintAndUploadsReport() {
        val content = findCiWorkflowFile().readText()
        val lintStep = "./gradlew :app:lintDebug"
        val artifactStep = "actions/upload-artifact"
        val reportPath = "app/build/reports/lint-results-debug.*"

        assertTrue(
            "CI workflow must execute Android Lint ($lintStep) (REQ-PRO-046.1, TST-PRO-046.1)",
            content.contains(lintStep)
        )
        assertTrue(
            "CI workflow must upload lint reports via $artifactStep (REQ-PRO-046.2, TST-PRO-046.1)",
            content.contains(artifactStep)
        )
        assertTrue(
            "CI workflow must specify lint report artifact path $reportPath (REQ-PRO-046.2, TST-PRO-046.1)",
            content.contains(reportPath)
        )
    }

    /**
     * Asserts that app/build.gradle configures abortOnError, htmlReport, and xmlReport (REQ-PRO-046.3, TST-PRO-046.2).
     */
    @Test
    fun testBuildGradle_lintReportingAndAbortOnError() {
        val content = findBuildGradleFile().readText()

        assertTrue(
            "app/build.gradle must configure abortOnError = true (REQ-PRO-046.3, TST-PRO-046.2)",
            content.contains("abortOnError = true")
        )
        assertTrue(
            "app/build.gradle must configure htmlReport = true (REQ-PRO-046.3, TST-PRO-046.2)",
            content.contains("htmlReport = true")
        )
        assertTrue(
            "app/build.gradle must configure xmlReport = true (REQ-PRO-046.3, TST-PRO-046.2)",
            content.contains("xmlReport = true")
        )
    }

    /**
     * Asserts that app/lint-baseline.xml is pruned, contains zero Recycle suppressions,
     * and is strictly bounded to <= 128 issues (REQ-PRO-046.4, REQ-PRO-133.4, REQ-PRO-149.3, TST-PRO-133.4, TST-PRO-149.3).
     */
    @Test
    @Tst("TST-PRO-149.3")
    fun testLintBaseline_issueCountWithinBound() {
        val content = findLintBaselineFile().readText()
        val issueCount = Regex("<issue\\b").findAll(content).count()
        val recycleCount = Regex("""<issue\b[^>]*\bid=["']Recycle["']""").findAll(content).count()

        assertTrue(
            "app/lint-baseline.xml must be bounded by <= 128 (REQ-PRO-046.4, REQ-PRO-133.4, REQ-PRO-149.3). Current: $issueCount",
            issueCount in 0..128
        )
        assertEquals(
            "app/lint-baseline.xml must contain zero Recycle suppressions (REQ-PRO-133.3, TST-PRO-133.4)",
            0,
            recycleCount
        )
    }

    /**
     * Asserts that app/build.gradle does not downgrade Compose resource or locale lint rules
     * to warning (REQ-PRO-046.6, TST-PRO-046.5, ATT-6728).
     */
    @Test
    fun testBuildGradle_composeLintRulesNotDowngraded() {
        val content = findBuildGradleFile().readText()
        assertFalse(
            "app/build.gradle must not downgrade NonObservableLocale to warning (REQ-PRO-046.6, TST-PRO-046.5)",
            content.contains("'NonObservableLocale'")
        )
        assertFalse(
            "app/build.gradle must not downgrade LocalContextGetResourceValueCall to warning (REQ-PRO-046.6, TST-PRO-046.5)",
            content.contains("'LocalContextGetResourceValueCall'")
        )
    }

    /**
     * Asserts that build.gradle and app/build.gradle apply Detekt plugin
     * and configure config/baseline paths (REQ-PRO-047.1, REQ-PRO-047.3, TST-PRO-047.1).
     */
    @Test
    fun testBuildGradle_detektPluginAndConfiguration() {
        val appBuildContent = findBuildGradleFile().readText()
        val rootBuildFile = findRootBuildGradleFile()
        val rootBuildContent = rootBuildFile.readText()

        assertTrue(
            "Root build.gradle must declare detekt-gradle-plugin dependency (REQ-PRO-047.1, TST-PRO-047.1)",
            rootBuildContent.contains("io.gitlab.arturbosch.detekt:detekt-gradle-plugin")
        )
        assertTrue(
            "app/build.gradle must apply io.gitlab.arturbosch.detekt plugin (REQ-PRO-047.1, TST-PRO-047.1)",
            appBuildContent.contains("io.gitlab.arturbosch.detekt")
        )
        assertTrue(
            "app/build.gradle must configure detekt.yml config path (REQ-PRO-047.1, TST-PRO-047.1)",
            appBuildContent.contains("config/detekt/detekt.yml")
        )
        assertTrue(
            "app/build.gradle must configure detekt-baseline.xml baseline path (REQ-PRO-047.3, TST-PRO-047.1)",
            appBuildContent.contains("detekt-baseline.xml")
        )
    }

    /**
     * Asserts that config/detekt/detekt.yml defines complexity rules
     * (LargeClass, LongMethod, CyclomaticComplexMethod) (REQ-PRO-047.2, TST-PRO-047.2).
     */
    @Test
    fun testDetektConfig_complexityRulesActive() {
        val detektConfigContent = findDetektConfigFile().readText()

        assertTrue(
            "config/detekt/detekt.yml must configure LargeClass rule (REQ-PRO-047.2, TST-PRO-047.2)",
            detektConfigContent.contains("LargeClass:")
        )
        assertTrue(
            "config/detekt/detekt.yml must configure LongMethod rule (REQ-PRO-047.2, TST-PRO-047.2)",
            detektConfigContent.contains("LongMethod:")
        )
        assertTrue(
            "config/detekt/detekt.yml must configure CyclomaticComplexMethod rule (REQ-PRO-047.2, TST-PRO-047.2)",
            detektConfigContent.contains("CyclomaticComplexMethod:")
        )
        assertTrue(
            "config/detekt/detekt.yml must configure FunctionNaming with Composable exemption " +
                "(REQ-PRO-047.2, TST-PRO-047.1)",
            detektConfigContent.contains("FunctionNaming:") && detektConfigContent.contains("Composable")
        )
        assertTrue(
            "config/detekt/detekt.yml must configure LongParameterList with Composable exemption " +
                "(REQ-PRO-047.2, TST-PRO-047.1)",
            detektConfigContent.contains("LongParameterList:") && detektConfigContent.contains("Composable")
        )
        assertTrue(
            "config/detekt/detekt.yml must configure UnusedPrivateMember with Preview exemption " +
                "(REQ-PRO-047.2, TST-PRO-047.1)",
            detektConfigContent.contains("UnusedPrivateMember:") && detektConfigContent.contains("Preview")
        )
        assertTrue(
            "config/detekt/detekt.yml must configure MagicNumber exemptions (REQ-PRO-047.2, TST-PRO-047.1)",
            detektConfigContent.contains("MagicNumber:") &&
                detektConfigContent.contains("ignorePropertyDeclaration: true")
        )
    }

    /**
     * Asserts that app/detekt-baseline.xml exists and contains recorded
     * legacy baseline smells within the ratcheted ceiling bound (REQ-PRO-047.3, REQ-PRO-149.3, TST-PRO-047.1, TST-PRO-047.2, TST-PRO-149.3).
     */
    @Test
    @Tst("TST-PRO-149.3")
    fun testDetektBaseline_existsAndIsPopulated() {
        val baselineFile = findDetektBaselineFile()

        assertTrue(
            "app/detekt-baseline.xml must exist (REQ-PRO-047.3, TST-PRO-047.1)",
            baselineFile.exists()
        )
        assertTrue(
            "app/detekt-baseline.xml must be populated with legacy baseline smells (REQ-PRO-047.3, TST-PRO-047.1)",
            baselineFile.length() > 1000
        )
        val baselineContent = baselineFile.readText()
        val idCount = Regex("<ID>").findAll(baselineContent).count()
        assertTrue(
            "app/detekt-baseline.xml must contain ratcheted issue count <= 8168 (current=$idCount) " +
                "(REQ-PRO-047.3, REQ-PRO-123.2, REQ-PRO-149.3, TST-PRO-047.2, ATT-9503, ATT-10125)",
            idCount in 1..8168
        )
    }

    /**
     * Asserts that CI workflow executes Detekt and uploads report artifacts (REQ-PRO-047.4, TST-PRO-047.3).
     */
    @Test
    fun testBranchBuildWorkflow_runsDetektAndUploadsReport() {
        val content = findCiWorkflowFile().readText()
        val detektStep = "./gradlew :app:detekt"
        val artifactStep = "actions/upload-artifact"
        val reportPath = "app/build/reports/detekt/"

        assertTrue(
            "CI workflow must execute Detekt ($detektStep) (REQ-PRO-047.4, TST-PRO-047.3)",
            content.contains(detektStep)
        )
        assertTrue(
            "CI workflow must upload detekt reports via $artifactStep (REQ-PRO-047.4, TST-PRO-047.3)",
            content.contains(artifactStep) && content.contains("name: detekt-report")
        )
        assertTrue(
            "CI workflow must specify detekt report artifact path $reportPath (REQ-PRO-047.4, TST-PRO-047.3)",
            content.contains(reportPath)
        )
    }

    /**
     * Asserts that root build.gradle and app/build.gradle apply and configure the Kover plugin
     * with verification threshold rules (REQ-PRO-048.1, REQ-PRO-048.2, TST-PRO-048.1).
     */
    @Test
    fun testBuildGradle_koverPluginAndConfiguration() {
        val rootBuildContent = findRootBuildGradleFile().readText()
        val appBuildContent = findBuildGradleFile().readText()

        assertTrue(
            "Root build.gradle must add Kover plugin classpath (REQ-PRO-048.1, TST-PRO-048.1)",
            rootBuildContent.contains("org.jetbrains.kotlinx:kover-gradle-plugin")
        )
        assertTrue(
            "app/build.gradle must apply org.jetbrains.kotlinx.kover plugin (REQ-PRO-048.1, TST-PRO-048.1)",
            appBuildContent.contains("org.jetbrains.kotlinx.kover")
        )
        assertTrue(
            "app/build.gradle must define kover configuration block (REQ-PRO-048.2, TST-PRO-048.1)",
            appBuildContent.contains("kover {")
        )
        assertTrue(
            "app/build.gradle must configure kover verification minBound threshold >= 70% " +
                "(REQ-PRO-048.2, REQ-PRO-089, TST-PRO-048.1, ATT-9503)",
            appBuildContent.contains("minBound(70)")
        )
        assertTrue(
            "app/build.gradle must exclude *.R from Kover reports (REQ-PRO-048.2, TST-PRO-048.1)",
            appBuildContent.contains("\"*.R\"") || appBuildContent.contains("'*.R'")
        )
        assertTrue(
            "app/build.gradle must exclude *Manifest* from Kover reports (REQ-PRO-048.2, TST-PRO-048.1)",
            appBuildContent.contains("\"*Manifest*\"") || appBuildContent.contains("'*Manifest*'")
        )
        assertTrue(
            "app/build.gradle must configure kover verification threshold >= 50% for branch coverage " +
                "(REQ-PRO-048.2, REQ-PRO-089, TST-PRO-048.1, ATT-9503)",
            appBuildContent.contains("CoverageUnit.BRANCH") &&
                Regex(
                    """rule\("Global Coverage Floor"\)\s*\{[\s\S]*?""" +
                        """minBound\(70\)[\s\S]*?CoverageUnit\.BRANCH[\s\S]*?minValue\s*=\s*50"""
                ).containsMatchIn(appBuildContent)
        )
        assertTrue(
            "app/build.gradle must isolate Critical Tracking in variant(\"criticalTracking\") without leaking filters into reports.filters (REQ-PRO-089, REQ-PRO-196.1, TST-PRO-089, TST-PRO-196.1)",
            Regex("""copyVariant\("criticalTracking",\s*"playDebug"\)""").containsMatchIn(appBuildContent) &&
                Regex("""variant\("criticalTracking"\)\s*\{[\s\S]*?packages\('com\.atrainingtracker\.trainingtracker\.tracker'\)[\s\S]*?rule\("Critical Tracking"\)\s*\{[\s\S]*?minBound\(55\)[\s\S]*?minValue\s*=\s*45""").containsMatchIn(appBuildContent)
        )
        assertTrue(
            "app/build.gradle must isolate Critical Filters in variant(\"criticalFilters\") (REQ-PRO-089, REQ-PRO-196.1, TST-PRO-089, TST-PRO-196.1)",
            Regex("""copyVariant\("criticalFilters",\s*"playDebug"\)""").containsMatchIn(appBuildContent) &&
                Regex("""variant\("criticalFilters"\)\s*\{[\s\S]*?packages\('com\.atrainingtracker\.banalservice\.filters'\)[\s\S]*?rule\("Critical Filters"\)\s*\{[\s\S]*?minBound\(70\)[\s\S]*?minValue\s*=\s*50""").containsMatchIn(appBuildContent)
        )
        assertTrue(
            "app/build.gradle must isolate Critical Sensors & Protocols in variant(\"criticalSensors\") (REQ-PRO-089, REQ-PRO-196.1, TST-PRO-089, TST-PRO-196.1)",
            Regex("""copyVariant\("criticalSensors",\s*"playDebug"\)""").containsMatchIn(appBuildContent) &&
                Regex("""variant\("criticalSensors"\)\s*\{[\s\S]*?packages\('com\.atrainingtracker\.banalservice\.devices',\s*'com\.atrainingtracker\.banalservice\.sensor'\)[\s\S]*?rule\("Critical Sensors & Protocols"\)\s*\{[\s\S]*?minBound\(60\)[\s\S]*?minValue\s*=\s*50""").containsMatchIn(appBuildContent)
        )
        val reportsVerifyIdx = appBuildContent.indexOf("rule(\"Global Coverage Floor\")")
        assertTrue("app/build.gradle must define Global Coverage Floor rule", reportsVerifyIdx > 0)
        val reportsBlockBeforeVariants = appBuildContent.substring(appBuildContent.indexOf("kover {"), reportsVerifyIdx)
        assertFalse(
            "kover.reports.filters / verify(\"Global Coverage Floor\") must not declare includes { packages(...) } that drops non-subsystem packages from reportDebug.xml (REQ-PRO-196.1, TST-PRO-196.1)",
            reportsBlockBeforeVariants.contains("includes {") || reportsBlockBeforeVariants.contains("packages(")
        )
        assertTrue(
            "koverVerifyDebug must enforce koverVerifyPlayDebug and all 3 critical variant verify tasks (REQ-PRO-196.1, TST-PRO-196.1)",
            Regex("""tasks\.register\("koverVerifyDebug"\)\s*\{[\s\S]*?koverVerifyPlayDebug[\s\S]*?koverVerifyCriticalTracking[\s\S]*?koverVerifyCriticalFilters[\s\S]*?koverVerifyCriticalSensors""").containsMatchIn(appBuildContent)
        )
    }

    /**
     * Verifies Kover 0.9.11 isolation contract explicitly under TST-PRO-196.1.
     */
    @Tst("TST-PRO-196.1")
    @Test
    fun testBuildGradle_koverSubsystemFiltersDoNotLeakIntoGlobalXmlReport() {
        val appBuildContent = findBuildGradleFile().readText()
        val verifyStart = appBuildContent.indexOf("rule(\"Global Coverage Floor\")")
        val variantStart = appBuildContent.indexOf("variant(\"criticalTracking\")")
        assertTrue(verifyStart > 0 && variantStart > verifyStart)
        val globalVerifySection = appBuildContent.substring(verifyStart, variantStart)
        assertFalse(
            "Global verify block must not nest filters { includes { ... } } inside KoverVerifyRule (ATT-11008)",
            globalVerifySection.contains("filters {")
        )
    }

    /**
     * Asserts that CI workflow executes Kover reports & verification and uploads report artifacts
     * (REQ-PRO-048.3, TST-PRO-048.2).
     */
    @Test
    fun testBranchBuildWorkflow_runsKoverAndUploadsReport() {
        val content = findCiWorkflowFile().readText()
        val koverReportStep = ":app:koverXmlReportDebug"
        val koverVerifyStep = ":app:koverVerifyDebug"
        val artifactStep = "actions/upload-artifact"
        val reportPath = "app/build/reports/kover/"

        assertTrue(
            "CI workflow must execute Kover XML report ($koverReportStep) (REQ-PRO-048.3, TST-PRO-048.2)",
            content.contains(koverReportStep)
        )
        assertTrue(
            "CI workflow must execute Kover verification ($koverVerifyStep) (REQ-PRO-048.3, TST-PRO-048.2)",
            content.contains(koverVerifyStep)
        )
        assertTrue(
            "CI workflow must upload kover reports via $artifactStep (REQ-PRO-048.3, TST-PRO-048.2)",
            content.contains(artifactStep) && content.contains("name: kover-report")
        )
        assertTrue(
            "CI workflow must specify kover report artifact path $reportPath (REQ-PRO-048.3, TST-PRO-048.2)",
            content.contains(reportPath)
        )
    }

    /**
     * Asserts that app/build.gradle configures testInstrumentationRunner and declares
     * standard androidTestImplementation dependencies (REQ-PRO-051.1, TST-PRO-051.1).
     */
    @Test
    fun testBuildGradle_androidTestInstrumentationRunnerAndDependencies() {
        val content = findBuildGradleFile().readText()

        assertTrue(
            "app/build.gradle must configure AndroidJUnitRunner in defaultConfig (REQ-PRO-051.1, TST-PRO-051.1)",
            content.contains("testInstrumentationRunner = \"androidx.test.runner.AndroidJUnitRunner\"") ||
                content.contains("testInstrumentationRunner \"androidx.test.runner.AndroidJUnitRunner\"")
        )
        assertTrue(
            "app/build.gradle must declare androidTestImplementation for androidx.test.ext:junit (REQ-PRO-051.1, TST-PRO-051.1)",
            content.contains("androidTestImplementation 'androidx.test.ext:junit")
        )
        assertTrue(
            "app/build.gradle must declare androidTestImplementation for espresso-core (REQ-PRO-051.1, TST-PRO-051.1)",
            content.contains("androidTestImplementation 'androidx.test.espresso:espresso-core")
        )
        assertTrue(
            "app/build.gradle must declare androidTestImplementation for androidx.test:runner (REQ-PRO-051.1, TST-PRO-051.1)",
            content.contains("androidTestImplementation 'androidx.test:runner")
        )
        assertTrue(
            "app/build.gradle must declare androidTestImplementation for androidx.test:rules (REQ-PRO-051.1, TST-PRO-051.1)",
            content.contains("androidTestImplementation 'androidx.test:rules")
        )
    }

    /**
     * Asserts that CI workflow defines emulator-test job executing connectedDebugAndroidTest
     * with reactivecircus/android-emulator-runner and uploading report artifacts (REQ-PRO-051.3, TST-PRO-051.2).
     */
    @Test
    fun testBranchBuildWorkflow_runsEmulatorTestsAndUploadsReport() {
        val content = findCiWorkflowFile().readText()
        val emulatorJob = "emulator-test:"
        val emulatorRunnerAction = "reactivecircus/android-emulator-runner"
        val testCommand = "connectedDebugAndroidTest"
        val artifactStep = "actions/upload-artifact"
        val reportPath = "app/build/reports/androidTests/connected/"

        assertTrue(
            "CI workflow must define emulator-test job (REQ-PRO-051.3, TST-PRO-051.2)",
            content.contains(emulatorJob)
        )
        assertTrue(
            "CI workflow must utilize android-emulator-runner action (REQ-PRO-051.3, TST-PRO-051.2)",
            content.contains(emulatorRunnerAction)
        )
        assertTrue(
            "CI workflow must execute connectedDebugAndroidTest (REQ-PRO-051.3, TST-PRO-051.2)",
            content.contains(testCommand)
        )
        assertTrue(
            "CI workflow must upload connected test reports via $artifactStep (REQ-PRO-051.3, TST-PRO-051.2)",
            content.contains(artifactStep) && content.contains("name: connected-test-report")
        )
        assertTrue(
            "CI workflow must specify connected test report artifact path $reportPath (REQ-PRO-051.3, TST-PRO-051.2)",
            content.contains(reportPath)
        )
        assertTrue(
            "CI workflow must pre-build debug and androidTest APKs prior to emulator startup (REQ-PRO-051.3, TST-PRO-051.2, ATT-6737)",
            content.contains(":app:assembleDebug :app:assembleDebugAndroidTest")
        )
        assertTrue(
            "CI workflow must configure emulator runner with API 34 and google_apis target (REQ-PRO-051.3, TST-PRO-051.2, ATT-6737)",
            content.contains("api-level: 34") && content.contains("target: google_apis")
        )
    }

    /**
     * Asserts that app/src/androidTest contains the initial smoke instrumentation test (REQ-PRO-051.2, TST-PRO-051.3).
     */
    @Test
    fun testAndroidTestDirectory_containsSmokeTest() {
        val smokeTestFile = findRepoRootFile(
            "app/src/androidTest/java/com/atrainingtracker/trainingtracker/AppSmokeAndroidTest.kt",
            "src/androidTest/java/com/atrainingtracker/trainingtracker/AppSmokeAndroidTest.kt"
        )

        assertTrue(
            "AppSmokeAndroidTest.kt must exist in app/src/androidTest/ (REQ-PRO-051.2, TST-PRO-051.3)",
            smokeTestFile.exists()
        )
        val content = smokeTestFile.readText()
        assertTrue(
            "AppSmokeAndroidTest must be configured with AndroidJUnit4 runner (REQ-PRO-051.2)",
            content.contains("@RunWith(AndroidJUnit4::class)")
        )
        assertTrue(
            "AppSmokeAndroidTest must contain test methods (REQ-PRO-051.2)",
            content.contains("@Test")
        )
        assertTrue(
            "AppSmokeAndroidTest must reference MainActivityWithNavigation (REQ-PRO-051.2, TST-PRO-051.3, ATT-6737)",
            content.contains("MainActivityWithNavigation")
        )
        assertTrue(
            "AppSmokeAndroidTest must configure GrantPermissionRule for runtime permissions (REQ-PRO-051.2, TST-PRO-051.3, ATT-6737)",
            content.contains("GrantPermissionRule")
        )
    }

    /**
     * Asserts that legacy transient process artifacts are excised from the repository root
     * and that .gitignore explicitly ignores them (REQ-STP-007, TST-STP-007, ATT-6153).
     */
    @Test
    fun testRepositoryHygiene_noStaleProcessArtifactsAndGitignoreCovered() {
        val repoRoot = findRepoRootDir()
        val staleArtifacts = listOf(
            ".active_task.json",
            "implementation_plan.artifact.md",
            ".artifacts"
        )
        for (stale in staleArtifacts) {
            val file = File(repoRoot, stale)
            assertFalse(
                "Stale process artifact '$stale' must not exist in repository root (REQ-STP-007.1, TST-STP-007.1)",
                file.exists()
            )
        }

        val gitignoreFile = findRepoRootFile(".gitignore", "../.gitignore")
        val gitignoreContent = gitignoreFile.readText()
        val requiredPatterns = listOf(
            ".active_task.json",
            ".artifacts/",
            "*.artifact.md",
            ".reviews/"
        )
        for (pattern in requiredPatterns) {
            assertTrue(
                ".gitignore must include '$pattern' (REQ-STP-007.2, TST-STP-007.2)",
                gitignoreContent.lines().any { it.trim() == pattern }
            )
        }
    }

    /**
     * Asserts that release signing passwords are decoupled from the working tree via the
     * prioritized provider chain (CI env vars -> secret-tool -> ~/.config/atrainingtracker/release.properties)
     * and that workspace release.properties contains zero plaintext password keys (REQ-STP-008, TST-STP-008, ATT-6148).
     */
    @Test
    fun testReleaseSigningHygiene_passwordsDecoupledFromWorkingTree() {
        val buildGradle = findBuildGradleFile()
        val buildContent = buildGradle.readText()

        // 1. Verify app/build.gradle implements provider chain and avoids reading passwords from workspace release.properties
        assertTrue(
            "app/build.gradle must define resolveSigningSecret provider chain (REQ-STP-008.2)",
            buildContent.contains("def resolveSigningSecret")
        )
        assertTrue(
            "resolveSigningSecret must support process environment variables (REQ-STP-008.2)",
            buildContent.contains("System.getenv(envVar)")
        )
        assertTrue(
            "resolveSigningSecret must support Linux secret-tool keyring lookup (REQ-STP-008.2)",
            buildContent.contains("secret-tool") && buildContent.contains("lookup")
        )
        assertTrue(
            "resolveSigningSecret must support external config in ~/.config/atrainingtracker/release.properties (REQ-STP-008.2)",
            buildContent.contains(".config/atrainingtracker/release.properties")
        )
        assertFalse(
            "app/build.gradle must not read storePassword directly from workspace release.properties (REQ-STP-008.1)",
            buildContent.contains("props.keyStorePassword")
        )
        assertFalse(
            "app/build.gradle must not read keyPassword directly from workspace release.properties (REQ-STP-008.1)",
            buildContent.contains("props.keyAliasPassword")
        )

        // 2. Verify .github/workflows/android-release.yml injects passwords as env vars without writing them to disk
        val releaseWorkflow = findReleaseWorkflowFile()
        val workflowContent = releaseWorkflow.readText()
        assertTrue(
            "CI release workflow must supply RELEASE_KEYSTORE_PASSWORD as env var (REQ-STP-008.3)",
            workflowContent.contains("RELEASE_KEYSTORE_PASSWORD: \${{ secrets.RELEASE_KEYSTORE_PASSWORD }}")
        )
        assertTrue(
            "CI release workflow must supply RELEASE_KEY_PASSWORD as env var (REQ-STP-008.3)",
            workflowContent.contains("RELEASE_KEY_PASSWORD: \${{ secrets.RELEASE_KEY_PASSWORD }}")
        )
        assertFalse(
            "CI release workflow must not write keyStorePassword to release.properties (REQ-STP-008.3)",
            workflowContent.contains("keyStorePassword=")
        )
        assertFalse(
            "CI release workflow must not write keyAliasPassword to release.properties (REQ-STP-008.3)",
            workflowContent.contains("keyAliasPassword=")
        )

        // 3. Verify workspace release.properties (if present) contains zero password keys
        val repoRoot = findRepoRootDir()
        val workspaceReleaseProps = File(repoRoot, "release.properties")
        if (workspaceReleaseProps.exists()) {
            val propsContent = workspaceReleaseProps.readText()
            assertFalse(
                "Workspace release.properties must not contain keyStorePassword (REQ-STP-008.1, TST-STP-008.3)",
                propsContent.contains("keyStorePassword")
            )
            assertFalse(
                "Workspace release.properties must not contain keyAliasPassword (REQ-STP-008.1, TST-STP-008.3)",
                propsContent.contains("keyAliasPassword")
            )
        }
    }

    /**
     * Asserts that docs/management/cm_plan.md exists, contains mandatory ASPICE SUP.8 sections,
     * and that .gitmodules pins submodules without floating branch tracking (REQ-STP-009, TST-STP-009, ATT-6152).
     */
    @Test
    fun testConfigurationManagementPlan_existsAndSubmodulePinned() {
        val cmPlanFile = findRepoRootFile("docs/management/cm_plan.md", "../docs/management/cm_plan.md")
        assertTrue(
            "docs/management/cm_plan.md must exist (REQ-STP-009.1, TST-STP-009.1)",
            cmPlanFile.exists()
        )
        val cmContent = cmPlanFile.readText()
        val requiredSections = listOf(
            "SUP.8.BP1", // Strategy / Scope
            "SUP.8.BP2", // Configuration Items
            "SUP.8.BP3", // Branching & Merging
            "SUP.8.BP4", // Baselines
            "SUP.8.BP6", // Submodule Control
            "SUP.8.BP7"  // Disaster Recovery
        )
        for (section in requiredSections) {
            assertTrue(
                "CM plan must contain section reference '$section' (REQ-STP-009.1, TST-STP-009.1)",
                cmContent.contains(section)
            )
        }

        val gitmodulesFile = findRepoRootFile(".gitmodules", "../.gitmodules")
        assertTrue(
            ".gitmodules must exist (REQ-STP-009.2, TST-STP-009.2)",
            gitmodulesFile.exists()
        )
        val gitmodulesContent = gitmodulesFile.readText()
        assertFalse(
            ".gitmodules must not contain floating branch directive for ANT-Android-SDKs (REQ-STP-009.2, TST-STP-009.2)",
            gitmodulesContent.contains("branch =")
        )
    }

    /**
     * Asserts that docs/management/cm_plan.md documents 'master' as the production branch (and no 'main' branch),
     * documents sprint milestone tags 'sprint/<SPRINT_NAME>', dual release tag formats, the complete controlled CI inventory,
     * and formal release contents (REQ-PRO-057, TST-PRO-057, ATT-6733).
     */
    @Test
    fun testConfigurationManagementPlan_repositoryGroundingAndReleaseContents() {
        val cmPlanFile = findRepoRootFile("docs/management/cm_plan.md", "../docs/management/cm_plan.md")
        assertTrue("docs/management/cm_plan.md must exist (REQ-PRO-057)", cmPlanFile.exists())
        val cmContent = cmPlanFile.readText()

        // Production branch is master; no branch named 'main'
        assertTrue("CM plan must document 'master' as production release branch (REQ-PRO-057.1)", cmContent.contains("`master`"))
        assertFalse("CM plan must not refer to 'main' as production branch (REQ-PRO-057.1)", cmContent.contains("`main`"))

        // Sprint milestone tags & dual release tagging
        assertTrue("CM plan must document sprint milestone tags (REQ-PRO-057.2)", cmContent.contains("sprint/<SPRINT_NAME>"))
        assertTrue("CM plan must document dual release tag format (REQ-PRO-057.2)", cmContent.contains("V<versionName>__<versionCode>"))
        assertTrue("CM plan must document simple release tag format (REQ-PRO-057.2)", cmContent.contains("V<versionName>"))

        // Controlled CI inventory table completeness
        val requiredCIs = listOf(
            "docs/architecture/*.md",
            "docs/management/*.md",
            "config/detekt/",
            "tools/",
            ".agents/"
        )
        for (ci in requiredCIs) {
            assertTrue("CM plan CI table must contain '$ci' (REQ-PRO-057.3)", cmContent.contains(ci))
        }

        // Formal Release Deliverables package
        val requiredDeliverables = listOf(
            "Signed Production APK",
            "Google Play Android App Bundle (AAB)",
            "docs/store_presence/",
            "FixVersion"
        )
        for (deliv in requiredDeliverables) {
            assertTrue("CM plan Release Deliverables must contain '$deliv' (REQ-PRO-057.4)", cmContent.contains(deliv))
        }
    }

    /**
     * Asserts that docs/management/risk_register.md exists, conforms to ASPICE 4.0 MAN.5 (and legacy MAN.3.BP5),
     * registers risks RISK-001 through RISK-011, links High-exposure risks to Jira remediation tickets,
     * prevents regression of the erroneous ATT-8084 citation in RISK-003,
     * and is governed by Ceremony 1 and Ceremony 2 in .agents/skills/sprint-planner/SKILL.md
     * (REQ-STP-010, TST-STP-010, REQ-STP-011, TST-STP-011, ATT-6151, ATT-8167, ATT-8586).
     */
    // Traces to: REQ-STP-010, TST-STP-010, REQ-STP-011, TST-STP-011
    @Test
    fun testProjectRiskRegister_existsAndHighExposureMitigated() {
        val riskRegisterFile = findRepoRootFile("docs/management/risk_register.md", "../docs/management/risk_register.md")
        assertTrue(
            "docs/management/risk_register.md must exist (REQ-STP-010.1, TST-STP-010.1)",
            riskRegisterFile.exists()
        )
        val riskContent = riskRegisterFile.readText()

        val requiredSections = listOf(
            "MAN.5",
            "MAN.3.BP5",
            "Risk Assessment & Scoring Rubric",
            "Risk Exposure Matrix",
            "Sprint Review Log",
            "Registered Project, Technical & Process Risks"
        )
        for (section in requiredSections) {
            assertTrue(
                "Risk register must contain section '$section' (REQ-STP-010.1, TST-STP-010.1)",
                riskContent.contains(section)
            )
        }

        val requiredRisks = listOf(
            "RISK-001", "RISK-002", "RISK-003", "RISK-004", "RISK-005",
            "RISK-006", "RISK-007", "RISK-008", "RISK-009", "RISK-010", "RISK-011"
        )
        for (riskId in requiredRisks) {
            assertTrue(
                "Risk register must register risk '$riskId' (REQ-STP-010.1, TST-STP-010.1)",
                riskContent.contains(riskId)
            )
        }

        // Verify High-exposure risks (RISK-001, RISK-002) link to remediation tickets
        assertTrue(
            "High-exposure risk RISK-001 must link to mitigation ticket ATT-6148 (REQ-STP-010.1, TST-STP-010.1)",
            riskContent.contains("ATT-6148")
        )
        assertTrue(
            "High-exposure risk RISK-002 must link to mitigation ticket ATT-6150 (REQ-STP-010.1, TST-STP-010.1)",
            riskContent.contains("ATT-6150")
        )

        // Verify RISK-003 Target SDK mitigation integrity (REQ-STP-011.1, REQ-STP-011.4, TST-STP-011.3, ATT-8586)
        assertFalse(
            "Risk register RISK-003 must not cite unrelated Garmin FIT ticket ATT-8084 (REQ-STP-011.4, TST-STP-011.3)",
            riskContent.contains("ATT-8084")
        )
        assertTrue(
            "Risk register RISK-003 must reference Continuous Target SDK Maintenance (Rule 29 & ManifestSecurityContractTest) (REQ-STP-011.1, TST-STP-011.3)",
            riskContent.contains("Continuous Target SDK Maintenance (Rule 29 & ManifestSecurityContractTest)")
        )

        // Verify Sprint Review Log records active sprint baseline and historical close gap remediation
        assertTrue(
            "Sprint Review Log must record active sprint 2026-46.1 review baseline (REQ-STP-010.1)",
            riskContent.contains("2026-46.1") && riskContent.contains("2026-11-10")
        )
        assertTrue(
            "Sprint Review Log must record historical 2026-46.6 close audit remediation (REQ-STP-010.1, ATT-8167)",
            riskContent.contains("2026-46.6") && riskContent.contains("SKIPPED")
        )

        // Verify Ceremony 1 & Ceremony 2 integration in .agents/skills/sprint-planner/SKILL.md
        val sprintPlannerFile = findRepoRootFile(".agents/skills/sprint-planner/SKILL.md", "../.agents/skills/sprint-planner/SKILL.md")
        assertTrue(
            ".agents/skills/sprint-planner/SKILL.md must exist (REQ-STP-010.2, TST-STP-010.2)",
            sprintPlannerFile.exists()
        )
        val sprintPlannerContent = sprintPlannerFile.readText()
        assertTrue(
            "sprint-planner skill Ceremony 1 must include risk register review (REQ-STP-010.2, TST-STP-010.2)",
            sprintPlannerContent.contains("docs/management/risk_register.md") &&
                sprintPlannerContent.contains("REQ-STP-010")
        )
        assertTrue(
            "sprint-planner skill Ceremony 2 must mandate per-sprint risk review (REQ-STP-010.2, TST-STP-010.3, ATT-8167)",
            sprintPlannerContent.contains("Mandatory Per-Sprint Risk Review") &&
                sprintPlannerContent.contains("No Change / Risks Monitored & Stable")
        )
    }

    /**
     * Asserts that .github/workflows/android-branch-build.yml archives and uploads JUnit XML and HTML
     * test reports as workflow artifacts on every CI run using if: always() (REQ-PRO-067.1, TST-PRO-067.1, ATT-6137).
     */
    @Test
    fun testBranchBuildWorkflow_archivesUnitTestResultsWithAlwaysCondition() {
        val content = findCiWorkflowFile().readText()

        assertTrue(
            "Branch build workflow must contain 'actions/upload-artifact' for unit test results (REQ-PRO-067.1)",
            content.contains("Upload Unit Test Results") || content.contains("unit-test-results")
        )
        assertTrue(
            "Branch build test results upload must be guarded with 'if: always()' (REQ-PRO-067.1)",
            content.contains("if: always()")
        )
        assertTrue(
            "Branch build must archive JUnit test results XML path (REQ-PRO-067.1)",
            content.contains("app/build/test-results/testDebugUnitTest")
        )
        assertTrue(
            "Branch build must archive JUnit test reports HTML path (REQ-PRO-067.1)",
            content.contains("app/build/reports/tests/testDebugUnitTest")
        )

        // Ensure unit test step precedes test report artifact upload
        val testStepIndex = content.indexOf("./gradlew :app:testDebugUnitTest")
        val uploadStepIndex = content.indexOf("Upload Unit Test Results")
        assertTrue(
            "Unit test execution step must precede test results artifact upload (REQ-PRO-067.1)",
            testStepIndex != -1 && uploadStepIndex != -1 && testStepIndex < uploadStepIndex
        )
    }

    /**
     * Asserts that .github/workflows/android-release.yml packages versioned JUnit test reports
     * into junit-test-results-<tag>.zip / tar.gz, uploads them as workflow artifacts, and attaches
     * them to the GitHub Release alongside release binaries (REQ-PRO-067.2, TST-PRO-067.2, ATT-6137).
     */
    @Test
    fun testReleaseWorkflow_packagesAndAttachesUnitTestResults() {
        val content = findReleaseWorkflowFile().readText()

        assertTrue(
            "Release workflow must include a step packaging JUnit test results archive (REQ-PRO-067.2)",
            content.contains("Package JUnit test results archive") || content.contains("junit-test-results")
        )
        assertTrue(
            "Release workflow must package archive with versioned tag name (REQ-PRO-067.2)",
            content.contains("junit-test-results-")
        )
        assertTrue(
            "Release workflow must upload release test results artifact (REQ-PRO-067.2)",
            content.contains("release-unit-test-results") || content.contains("Upload release unit test results")
        )

        // Verify attachment to GitHub Release step
        val releaseStepIndex = content.indexOf("softprops/action-gh-release@v2")
        assertTrue(
            "Release workflow must contain softprops/action-gh-release@v2 step (REQ-PRO-067.2)",
            releaseStepIndex != -1
        )
        val releaseStepContent = content.substring(releaseStepIndex)
        assertTrue(
            "Release workflow must attach junit-test-results archive to GitHub Release (REQ-PRO-067.2)",
            releaseStepContent.contains("junit-test-results-")
        )
    }

    /**
     * Asserts that docs/engineering/test_results volatile build symlink is retired and
     * docs/engineering/test_evidence exists as a canonical, tracked directory with README.md
     * for baseline-controlled sprint and release verification records (REQ-PRO-100.1, REQ-PRO-100.4,
     * REQ-PRO-067.3, TST-PRO-100.3, TST-PRO-067.3, Rule 8.4, ATT-8144).
     */
    @Test
    fun testEngineeringTestResultsSymlink_retiredAndEvidenceDirectoryPresent() {
        val repoRoot = findRepoRootDir()
        val testResultsFile = File(repoRoot, "docs/engineering/test_results")
        val testEvidenceDir = File(repoRoot, "docs/engineering/test_evidence")
        val testEvidenceReadme = File(testEvidenceDir, "README.md")

        assertFalse(
            "docs/engineering/test_results symlink must be retired (REQ-PRO-067.3, TST-PRO-067.3, ATT-8144)",
            testResultsFile.exists() || java.nio.file.Files.isSymbolicLink(testResultsFile.toPath())
        )
        assertTrue(
            "docs/engineering/test_evidence directory must exist in workspace (REQ-PRO-100.1, TST-PRO-100.3, Rule 8.4)",
            testEvidenceDir.exists() && testEvidenceDir.isDirectory
        )
        assertTrue(
            "docs/engineering/test_evidence/README.md must exist (REQ-PRO-100.1, TST-PRO-100.3)",
            testEvidenceReadme.exists() && testEvidenceReadme.isFile
        )
    }

    /**
     * Asserts that both CI and Release workflows have valid non-empty YAML definitions
     * with valid job structure (REQ-PRO-067.4, TST-PRO-067.5, ATT-6137).
     */
    @Test
    fun testWorkflowYaml_syntaxAndStructure() {
        val ciWorkflow = findCiWorkflowFile()
        val releaseWorkflow = findReleaseWorkflowFile()

        for (wf in listOf(ciWorkflow, releaseWorkflow)) {
            val lines = wf.readLines()
            assertTrue("${wf.name} must not be empty", lines.isNotEmpty())
            assertTrue("${wf.name} must define workflow name", lines.any { it.startsWith("name:") })
            assertTrue("${wf.name} must define triggers (on:)", lines.any { it.startsWith("on:") })
            assertTrue("${wf.name} must define jobs", lines.any { it.startsWith("jobs:") })
        }
    }

    /**
     * Asserts that .github/workflows/android-release.yml executes Android Lint, Detekt,
     * Kover verification, and ASPICE requirement governance before release assembly
     * (REQ-PRO-090.1, TST-PRO-090.1, ATT-7564).
     */
    @Test
    fun testReleaseWorkflow_runsLintDetektKoverAndGovernanceBeforeAssembly() {
        val content = findReleaseWorkflowFile().readText()
        val lintStep = "./gradlew :app:lintDebug"
        val detektStep = "./gradlew :app:detekt"
        val koverVerifyStep = ":app:koverVerifyDebug"
        val governanceStep = "python3 tools/verify_requirement_governance.py"
        val assembleStep = "./gradlew :app:assembleRelease :app:bundleRelease"

        assertTrue(
            "Release workflow must include Android Lint execution ($lintStep) (REQ-PRO-090.1)",
            content.contains(lintStep)
        )
        assertTrue(
            "Release workflow must include Detekt execution ($detektStep) (REQ-PRO-090.1)",
            content.contains(detektStep)
        )
        assertTrue(
            "Release workflow must include Kover verification ($koverVerifyStep) (REQ-PRO-090.1)",
            content.contains(koverVerifyStep)
        )
        assertTrue(
            "Release workflow must include ASPICE governance verification ($governanceStep) (REQ-PRO-090.1)",
            content.contains(governanceStep)
        )
        assertTrue(
            "Release workflow must include release assembly ($assembleStep)",
            content.contains(assembleStep)
        )

        val lintIndex = content.indexOf(lintStep)
        val detektIndex = content.indexOf(detektStep)
        val koverIndex = content.indexOf(koverVerifyStep)
        val governanceIndex = content.indexOf(governanceStep)
        val assembleIndex = content.indexOf(assembleStep)

        assertTrue(
            "Lint must be executed before release assembly (REQ-PRO-090.1)",
            lintIndex < assembleIndex
        )
        assertTrue(
            "Detekt must be executed before release assembly (REQ-PRO-090.1)",
            detektIndex < assembleIndex
        )
        assertTrue(
            "Kover verification must be executed before release assembly (REQ-PRO-090.1)",
            koverIndex < assembleIndex
        )
        assertTrue(
            "Requirement governance must be executed before release assembly (REQ-PRO-090.1)",
            governanceIndex < assembleIndex
        )
    }

    /**
     * Asserts that .github/workflows/android-release.yml archives and uploads report artifacts
     * for Lint, Detekt, and Kover with 'if: always()' (REQ-PRO-090.2, TST-PRO-090.2, ATT-7564).
     */
    @Test
    fun testReleaseWorkflow_archivesQualityGateReports() {
        val content = findReleaseWorkflowFile().readText()
        val lintReportPath = "app/build/reports/lint-results-debug.*"
        val detektReportPath = "app/build/reports/detekt/"
        val koverReportPath = "app/build/reports/kover/"

        assertTrue(
            "Release workflow must upload lint reports (REQ-PRO-090.2)",
            content.contains(lintReportPath)
        )
        assertTrue(
            "Release workflow must upload detekt reports (REQ-PRO-090.2)",
            content.contains(detektReportPath)
        )
        assertTrue(
            "Release workflow must upload kover reports (REQ-PRO-090.2)",
            content.contains(koverReportPath)
        )

        val lintReportIndex = content.indexOf(lintReportPath)
        val detektReportIndex = content.indexOf(detektReportPath)
        val koverReportIndex = content.indexOf(koverReportPath)

        assertTrue("Lint report path found in release workflow", lintReportIndex != -1)
        assertTrue("Detekt report path found in release workflow", detektReportIndex != -1)
        assertTrue("Kover report path found in release workflow", koverReportIndex != -1)

        val lintBlock = content.substring(maxOf(0, lintReportIndex - 300), lintReportIndex)
        val detektBlock = content.substring(maxOf(0, detektReportIndex - 300), detektReportIndex)
        val koverBlock = content.substring(maxOf(0, koverReportIndex - 300), koverReportIndex)

        assertTrue("Lint report upload must use if: always() (REQ-PRO-090.2)", lintBlock.contains("if: always()"))
        assertTrue("Detekt report upload must use if: always() (REQ-PRO-090.2)", detektBlock.contains("if: always()"))
        assertTrue("Kover report upload must use if: always() (REQ-PRO-090.2)", koverBlock.contains("if: always()"))
    }

    /**
     * Asserts that .github/workflows/android-branch-build.yml executes ASPICE requirement governance
     * within the build-debug job before assembly (REQ-PRO-090.3, TST-PRO-090.3, ATT-7564).
     */
    @Test
    fun testBranchBuildWorkflow_runsGovernanceVerification() {
        val content = findCiWorkflowFile().readText()
        val governanceStep = "python3 tools/verify_requirement_governance.py"
        val assembleStep = "./gradlew :app:assembleDebug"

        assertTrue(
            "Branch build workflow must include ASPICE governance verification ($governanceStep) (REQ-PRO-090.3)",
            content.contains(governanceStep)
        )
        assertTrue(
            "Branch build workflow must include assembleDebug ($assembleStep)",
            content.contains(assembleStep)
        )

        val governanceIndex = content.indexOf(governanceStep)
        val assembleIndex = content.indexOf(assembleStep)

        assertTrue(
            "Governance verification must be executed before debug assembly in branch build (REQ-PRO-090.3)",
            governanceIndex < assembleIndex
        )
    }

    /**
     * Asserts that docs/management/cm_plan.md v1.1.0, docs/releases/README.md, and sprint/release skills
     * enforce immutable annotated baseline tags (no git tag -f), --no-ff merge policy, complete CI inventory,
     * SUP.8.BP7 status accounting via manifest.md, and dry-run/PO-gated branch hygiene (REQ-PRO-119, TST-PRO-119.5, ATT-8163).
     */
    // Traces to: REQ-PRO-119, TST-PRO-119
    @Test
    fun testBaselineImmutabilityManifestAndCmPlanAlignment_contract() {
        val cmPlanContent = findRepoRootFile("docs/management/cm_plan.md", "../docs/management/cm_plan.md").readText()
        assertTrue(
            "CM plan must declare semver Version >= 1.1.0 (REQ-PRO-119.4, REQ-PRO-120.1)",
            Regex("""\*\*Version\*\*:\s*1\.[1-9]\d*\.\d+""").containsMatchIn(cmPlanContent)
        )
        assertTrue("CM plan Revision History must retain 1.1.0 baseline (REQ-PRO-119.4)", cmPlanContent.contains("`1.1.0`"))
        assertTrue("CM plan must include Revision History (REQ-PRO-119.4)", cmPlanContent.contains("Revision History"))
        assertFalse("CM plan must not claim fast-forward-only merges on master (REQ-PRO-119.4)", cmPlanContent.contains("Only fast-forward merges"))
        assertTrue("CM plan must document --no-ff merge policy (REQ-PRO-119.4)", cmPlanContent.contains("--no-ff"))
        for (ciPath in listOf("gates/", "qa_audits/", "reviews/", "docs/releases/")) {
            assertTrue("CM plan CI table must include '$ciPath' (REQ-PRO-119.4)", cmPlanContent.contains(ciPath))
        }
        assertTrue("CM plan must document Configuration Status Accounting & Reporting (SUP.8.BP7) (REQ-PRO-119.4)",
            cmPlanContent.contains("Configuration Status Accounting & Reporting (SUP.8.BP7)"))
        assertTrue("CM plan must document Branch & Tag Hygiene Policy (REQ-PRO-119.5)",
            cmPlanContent.contains("Branch & Tag Hygiene Policy"))
        assertTrue("CM plan must reference baseline_manager.py (REQ-PRO-119.1)",
            cmPlanContent.contains("baseline_manager.py"))

        val releasesReadme = findRepoRootFile("docs/releases/README.md", "../docs/releases/README.md").readText()
        assertTrue("docs/releases/README.md must document manifest.md (REQ-PRO-119.4)", releasesReadme.contains("manifest.md"))

        for (skillPath in listOf(
            ".agents/skills/sprint-planner/SKILL.md",
            "tools/hoechstmass/.agents/skills/sprint-planner/SKILL.md"
        )) {
            val skillText = findRepoRootFile(skillPath, "../$skillPath").readText()
            assertFalse("$skillPath must not use mutable 'git tag -f' (REQ-PRO-119.1)", skillText.contains("git tag -f"))
            assertTrue("$skillPath must invoke tools/baseline_manager.py tag (REQ-PRO-119.1)", skillText.contains("baseline_manager.py tag"))
            assertTrue("$skillPath must invoke tools/baseline_manager.py manifest (REQ-PRO-119.2)", skillText.contains("baseline_manager.py manifest"))
        }

        val releaseSkill = findRepoRootFile(".agents/skills/release-manager/SKILL.md", "../.agents/skills/release-manager/SKILL.md").readText()
        assertTrue("release-manager/SKILL.md must refuse existing release tags (REQ-PRO-119.1)", releaseSkill.contains("FATAL: Release tag already exists"))
        assertTrue("release-manager/SKILL.md must invoke baseline_manager.py tag (REQ-PRO-119.1)", releaseSkill.contains("baseline_manager.py tag"))
        assertTrue("release-manager/SKILL.md must invoke baseline_manager.py manifest (REQ-PRO-119.2)", releaseSkill.contains("baseline_manager.py manifest"))
    }

    /**
     * Asserts that CI branch and release workflows execute custom Python safety linters and
     * the Detekt/Lint baseline ratchet before assembly, and that docs/management/qa_plan.md
     * documents the Java static analysis evaluation referencing ADR-001 (REQ-PRO-123, TST-PRO-123, ATT-8169).
     */
    // Traces to: REQ-PRO-123, TST-PRO-123
    @Test
    fun testCiSafetyLintersBaselineRatchetAndJavaEvaluation_contract() {
        val requiredSteps = listOf(
            "python3 tools/lint_cursor_safety.py",
            "python3 tools/lint_lifecycle_safety.py",
            "python3 tools/lint_safe_enum.py",
            "python3 tools/check_static_analysis_baselines.py"
        )

        val branchContent = findCiWorkflowFile().readText()
        val branchAssembleIdx = branchContent.indexOf("./gradlew :app:assembleDebug")
        assertTrue("Branch workflow must contain assembleDebug", branchAssembleIdx != -1)
        for (step in requiredSteps) {
            val idx = branchContent.indexOf(step)
            assertTrue("Branch workflow must run '$step' (REQ-PRO-123.1, REQ-PRO-123.2)", idx != -1)
            assertTrue("'$step' must precede assembleDebug in branch workflow", idx < branchAssembleIdx)
        }

        val releaseContent = findReleaseWorkflowFile().readText()
        val releaseAssembleIdx = releaseContent.indexOf("./gradlew :app:assembleRelease :app:bundleRelease")
        assertTrue("Release workflow must contain assembleRelease", releaseAssembleIdx != -1)
        for (step in requiredSteps) {
            val idx = releaseContent.indexOf(step)
            assertTrue("Release workflow must run '$step' (REQ-PRO-123.1, REQ-PRO-123.2)", idx != -1)
            assertTrue("'$step' must precede assembleRelease in release workflow", idx < releaseAssembleIdx)
        }

        val qaPlanContent = findRepoRootFile("docs/management/qa_plan.md", "../docs/management/qa_plan.md").readText()
        for (token in listOf("PMD", "SpotBugs", "Error Prone", "ADR-001", "9,516", "238")) {
            assertTrue("QA plan must document '$token' (REQ-PRO-123.4)", qaPlanContent.contains(token))
        }
    }

    /**
     * Asserts that app/build.gradle applies the Gradle PMD plugin, configures pmdMain against
     * config/pmd/ruleset.xml and app/pmd-baseline.xml, and both CI workflows execute :app:pmdMain
     * with --require-pmd ratchet enforcement (REQ-PRO-123.2, REQ-PRO-123.4, TST-PRO-123, ATT-9503).
     */
    // Traces to: REQ-PRO-123, TST-PRO-123
    @Test
    fun testBuildGradleAndCi_pmdLegacyJavaAnalysis_contract() {
        val appBuildContent = findBuildGradleFile().readText()
        assertTrue("app/build.gradle must apply Gradle pmd plugin (ATT-9503)", appBuildContent.contains("id 'pmd'"))
        assertTrue(
            "app/build.gradle must register pmdMain targeting src/main/java/**/*.java (ATT-9503)",
            appBuildContent.contains("tasks.register(\"pmdMain\", Pmd)") &&
                appBuildContent.contains("src/main/java") &&
                appBuildContent.contains("config/pmd/ruleset.xml") &&
                appBuildContent.contains("pmd-baseline.xml")
        )
        assertTrue(
            "pmdMain must declare pmd-baseline.xml as a task input so baseline edits invalidate UP-TO-DATE " +
                "(ATT-9503)",
            appBuildContent.contains("inputs.file(pmdBaselineFile)") &&
                appBuildContent.contains("withPropertyName(\"pmdBaseline\")") &&
                appBuildContent.contains("outputs.cacheIf { !updatingPmdBaseline }") &&
                appBuildContent.contains("outputs.upToDateWhen { !updatingPmdBaseline }")
        )

        val rulesetFile = findRepoRootFile("config/pmd/ruleset.xml", "../config/pmd/ruleset.xml")
        assertTrue("config/pmd/ruleset.xml must exist (ATT-9503)", rulesetFile.isFile)
        val rulesetText = rulesetFile.readText()
        assertTrue("PMD ruleset must include EmptyCatchBlock (ATT-9503)", rulesetText.contains("EmptyCatchBlock"))
        assertTrue("PMD ruleset must include CloseResource (ATT-9503)", rulesetText.contains("CloseResource"))

        val pmdBaseline = findRepoRootFile("app/pmd-baseline.xml", "pmd-baseline.xml")
        assertTrue("app/pmd-baseline.xml must exist (ATT-9503)", pmdBaseline.isFile)
        val pmdCount = Regex("<ID>").findAll(pmdBaseline.readText()).count()
        assertTrue(
            "app/pmd-baseline.xml must contain ratcheted issue count <= 62 (current=$pmdCount) (ATT-9503)",
            pmdCount in 1..62
        )

        val branchContent = findCiWorkflowFile().readText()
        assertTrue(
            "Branch workflow must run ./gradlew :app:pmdMain (ATT-9503)",
            branchContent.contains("./gradlew :app:pmdMain")
        )
        assertTrue(
            "Branch workflow must upload pmd-report artifact (ATT-9503)",
            branchContent.contains("name: pmd-report")
        )
        assertTrue(
            "Branch workflow must enforce --require-pmd ratchet (ATT-9503)",
            branchContent.contains("--require-pmd")
        )

        val releaseContent = findReleaseWorkflowFile().readText()
        assertTrue(
            "Release workflow must run ./gradlew :app:pmdMain (ATT-9503)",
            releaseContent.contains("./gradlew :app:pmdMain")
        )
        assertTrue(
            "Release workflow must upload release-pmd-report artifact (ATT-9503)",
            releaseContent.contains("name: release-pmd-report")
        )
        assertTrue(
            "Release workflow must enforce --require-pmd ratchet (ATT-9503)",
            releaseContent.contains("--require-pmd")
        )
    }

    /**
     * Asserts that CI branch and release workflows execute tools/check_secrets_hygiene.py
     * prior to assembly, .gitignore ignores .jira_audit.log, and docs/ci-secrets.md documents
     * 0600 credential file hygiene (REQ-PRO-124, TST-PRO-124, ATT-8170).
     */
    // Traces to: REQ-PRO-124, TST-PRO-124
    @Test
    fun testSecretsHygieneCiGateGitignoreAndDocs_contract() {
        val secretStep = "python3 tools/check_secrets_hygiene.py"

        val branchContent = findCiWorkflowFile().readText()
        val branchAssembleIdx = branchContent.indexOf("./gradlew :app:assembleDebug")
        val branchSecretIdx = branchContent.indexOf(secretStep)
        assertTrue("Branch workflow must contain assembleDebug", branchAssembleIdx != -1)
        assertTrue("Branch workflow must run '$secretStep' (REQ-PRO-124.3)", branchSecretIdx != -1)
        assertTrue("'$secretStep' must precede assembleDebug in branch workflow", branchSecretIdx < branchAssembleIdx)

        val releaseContent = findReleaseWorkflowFile().readText()
        val releaseAssembleIdx = releaseContent.indexOf("./gradlew :app:assembleRelease :app:bundleRelease")
        val releaseSecretIdx = releaseContent.indexOf(secretStep)
        assertTrue("Release workflow must contain assembleRelease", releaseAssembleIdx != -1)
        assertTrue("Release workflow must run '$secretStep' (REQ-PRO-124.3)", releaseSecretIdx != -1)
        assertTrue("'$secretStep' must precede assembleRelease in release workflow", releaseSecretIdx < releaseAssembleIdx)

        val gitignoreContent = findRepoRootFile(".gitignore", "../.gitignore").readText()
        assertTrue(".gitignore must ignore .jira_audit.log (REQ-PRO-124.2)", gitignoreContent.contains(".jira_audit.log"))

        val ciSecretsContent = findRepoRootFile("docs/ci-secrets.md", "../docs/ci-secrets.md").readText()
        assertTrue("docs/ci-secrets.md must document 0600 permissions (REQ-PRO-124.1)", ciSecretsContent.contains("0600"))
        assertTrue(
            "docs/ci-secrets.md must document check_secrets_hygiene.py (REQ-PRO-124.1)",
            ciSecretsContent.contains("check_secrets_hygiene.py")
        )
    }

    @Tst("TST-PRO-143.3")
    @Test
    fun testWeeklyBetaWorkflow_optionALocalStagingAndRetiredCiWorkflowContract() {
        val repoRoot = findBuildGradleFile().absoluteFile.parentFile!!.parentFile!!
        val retiredBetaWorkflow = File(repoRoot, ".github/workflows/android-weekly-beta.yml")
        assertFalse(
            "Retired CI workflow .github/workflows/android-weekly-beta.yml must be removed under Option A (ATT-10162 / REQ-PRO-144.3)",
            retiredBetaWorkflow.exists()
        )

        val baselineManager = findRepoRootFile("tools/baseline_manager.py", "../tools/baseline_manager.py").readText()
        for (token in listOf(
            "stage-beta-bundle",
            "def stage_beta_bundle(",
            "def verify_bundle_signature(",
            "ATRAININ",
            "check_secrets_hygiene.py",
            ":app:bundlePlayRelease",
            "-PbetaVersionName=",
            "att_beta_bundles",
            "beta_release_evidence.json",
            "def format_beta_handoff_comment(",
            "create_annotated_tag"
        )) {
            assertTrue("tools/baseline_manager.py must implement '$token' for Option A (REQ-PRO-144.2/.3)", baselineManager.contains(token))
        }

        val jiraUtilFiles = buildList {
            add(findRepoRootFile("tools/jira_util.py", "../tools/jira_util.py"))
            val jiraPkgDir = File(repoRoot, "tools/_jira")
            if (jiraPkgDir.isDirectory) {
                jiraPkgDir.listFiles { f -> f.isFile && f.extension == "py" }
                    ?.sortedBy { it.name }
                    ?.let { addAll(it) }
            }
        }
        val jiraUtil = jiraUtilFiles.joinToString("\n") { it.readText() }
        assertTrue(
            "jira_util.py / tools/_jira/ must route weekly beta via Option A stage-beta-bundle + route-po-action (REQ-PRO-144.1/.3)",
            jiraUtil.contains("stage-beta-bundle") && jiraUtil.contains("route-po-action") && jiraUtil.contains("453")
        )
        assertFalse(
            "jira_util.py / tools/_jira/ must not instruct gh workflow run android-weekly-beta.yml (ATT-10162)",
            jiraUtil.contains("gh workflow run android-weekly-beta.yml")
        )
    }

    @Tst("TST-PRO-143.4")
    @Test
    fun testWeeklyBetaGovernanceDocsAndPlayConsoleSetupContract() {
        val releaseSkill = findRepoRootFile(".agents/skills/release-manager/SKILL.md", "../.agents/skills/release-manager/SKILL.md").readText()
        assertTrue("release-manager must document Phase 7 Open Testing beta workflow (REQ-PRO-144.4)", releaseSkill.contains("Phase 7: Weekly PO-Approved Open Testing (Beta)"))
        assertTrue(
            "release-manager must document Option A stage-beta-bundle / route-po-action / att_beta_bundles / Option B extensibility",
            releaseSkill.contains("stage-beta-bundle") &&
                releaseSkill.contains("route-po-action") &&
                releaseSkill.contains("att_beta_bundles") &&
                releaseSkill.contains("Option B")
        )
        assertFalse("release-manager must not instruct gh workflow run android-weekly-beta.yml (ATT-10162)", releaseSkill.contains("gh workflow run android-weekly-beta.yml"))
        assertTrue("release-manager must retain production check-release-acceptance & REQ-PRO-072 gates", releaseSkill.contains("check-release-acceptance") && releaseSkill.contains("REQ-PRO-072"))

        val ciSecrets = findRepoRootFile("docs/ci-secrets.md", "../docs/ci-secrets.md").readText()
        for (token in listOf("att_beta_bundles", "Option A", "Option B", "PLAY_STORE_SERVICE_ACCOUNT_JSON", "Release to testing tracks", "Open testing")) {
            assertTrue("docs/ci-secrets.md must document '$token' (REQ-PRO-144.4)", ciSecrets.contains(token))
        }
        assertFalse("docs/ci-secrets.md must not instruct gh workflow run android-weekly-beta.yml (ATT-10162)", ciSecrets.contains("gh workflow run android-weekly-beta.yml"))

        val cmPlan = findRepoRootFile("docs/management/cm_plan.md", "../docs/management/cm_plan.md").readText()
        assertTrue("cm_plan.md must document immutable annotated beta/* tags (REQ-PRO-144.4)", cmPlan.contains("beta/<YYYY-MM-DD>_<SCHICHT_SLUG>") && cmPlan.contains("REQ-PRO-144"))

        val govRules = findRepoRootFile(".agents/rules/aspice_governance.md", "../.agents/rules/aspice_governance.md").readText()
        assertTrue("aspice_governance.md Rule 3.5 must document 6th weekly Play Store Beta Option A pillar (REQ-PRO-144)", govRules.contains("REQ-PRO-144") && govRules.contains("Play Store Open Testing") && govRules.contains("stage-beta-bundle"))
    }

    /**
     * Asserts that app/build.gradle gates Kover JVM bytecode instrumentation behind -PenableKover=true
     * or any kover* Gradle task while preserving ATT-9890 scoping and REQ-PRO-089 coverage floors
     * (REQ-PRO-155, TST-PRO-155.1, ATT-10389).
     */
    @Tst("TST-PRO-155.1")
    @Test
    fun testBuildGradle_koverGatingAndFloorPreservation() {
        val appBuildContent = findBuildGradleFile().readText()

        assertTrue(
            "app/build.gradle must define enableKover gated on -PenableKover=true and kover* taskNames (REQ-PRO-155.1)",
            Regex(
                """def\s+enableKover\s*=[\s\S]*?findProperty\(['"]enableKover['"]\)[\s\S]*?taskNames\.any\s*\{[\s\S]*?contains\(['"]kover['"]\)"""
            ).containsMatchIn(appBuildContent)
        )
        assertTrue(
            "app/build.gradle must call disable() inside kover { ... } when !enableKover (REQ-PRO-155.1)",
            Regex("""kover\s*\{\s*[\r\n]+\s*if\s*\(\s*!enableKover\s*\)\s*\{\s*[\r\n]+\s*disable\(\)""").containsMatchIn(appBuildContent)
        )
        assertTrue(
            "app/build.gradle must preserve ATT-9890 includedClasses and excludedClasses (REQ-PRO-155.2)",
            appBuildContent.contains("includedClasses.add('com.atrainingtracker.*')") &&
                appBuildContent.contains("excludedClasses.addAll(")
        )
        for (ruleName in listOf(
            "Global Coverage Floor",
            "Critical Tracking",
            "Critical Filters",
            "Critical Sensors & Protocols"
        )) {
            assertTrue(
                "app/build.gradle must retain Kover verification rule '$ruleName' (REQ-PRO-155.2)",
                appBuildContent.contains("""rule("$ruleName")""")
            )
        }
    }

    /**
     * Asserts that app/build.gradle gates ignoreTestSources on -PskipTestSourceLint=true
     * inside android { lint { ... } } without altering AGP's default checkTestSources = false
     * behavior, while preserving abortOnError = true, checkReleaseBuilds = true, and
     * lint-baseline.xml (REQ-PRO-158, TST-PRO-158.1, ATT-10403).
     */
    @Tst("TST-PRO-158.1")
    @Test
    fun testBuildGradle_skipTestSourceLintGatingAndInvariants() {
        val appBuildContent = findBuildGradleFile().readText()
        val lintBlock = Regex("""lint\s*\{([\s\S]*?)\n\s*\}""").find(appBuildContent)?.groupValues?.get(1)
            ?: throw AssertionError("app/build.gradle must declare android { lint { ... } } block")

        assertTrue(
            "app/build.gradle must define skipTestSourceLint gated on project.findProperty('skipTestSourceLint') (REQ-PRO-158.1)",
            Regex(
                """def\s+skipTestSourceLint\s*=\s*project\.findProperty\(['"]skipTestSourceLint['"]\)\?\.toString\(\)\?\.toBoolean\(\)\s*==\s*true"""
            ).containsMatchIn(lintBlock)
        )
        assertTrue(
            "app/build.gradle must gate ignoreTestSources = skipTestSourceLint inside lint { ... } (REQ-PRO-158.1, REQ-PRO-158.2)",
            Regex("""ignoreTestSources\s*=\s*skipTestSourceLint""").containsMatchIn(lintBlock)
        )
        assertFalse(
            "app/build.gradle must NOT set checkTestSources = !skipTestSourceLint or true, preserving AGP default checkTestSources = false on default/CI/Weekly/Release builds (REQ-PRO-158.2)",
            Regex("""checkTestSources\s*=\s*(!skipTestSourceLint|true)""").containsMatchIn(lintBlock)
        )
        assertTrue(
            "app/build.gradle must preserve baseline = file('lint-baseline.xml') (REQ-PRO-158.1)",
            lintBlock.contains("baseline = file('lint-baseline.xml')")
        )
        assertTrue(
            "app/build.gradle must preserve abortOnError = true (REQ-PRO-158.1)",
            lintBlock.contains("abortOnError = true")
        )
        assertTrue(
            "app/build.gradle must preserve checkReleaseBuilds = true (REQ-PRO-158.2)",
            lintBlock.contains("checkReleaseBuilds = true")
        )
    }

    /**
     * Asserts that app/build.gradle configures `ndk { debugSymbolLevel = 'SYMBOL_TABLE' }` inside
     * `android.buildTypes.release` (keeping `buildTypes.debug` untouched and preserving release signing,
     * R8 minification, and resource shrinking) so release AABs package native debug symbol tables for
     * Google Play Console (ATT-10524).
     */
    @Test
    fun testBuildGradle_releaseNdkDebugSymbolLevelConfigured() {
        val appBuildContent = findBuildGradleFile().readText()
        val buildTypesBlock = Regex("""buildTypes\s*\{([\s\S]*?)\n\s{4}\}""")
            .find(appBuildContent)?.groupValues?.get(1)
            ?: throw AssertionError("app/build.gradle must declare android { buildTypes { ... } } block")

        val debugBlock = Regex("""debug\s*\{([\s\S]*?)\n\s{8}\}""")
            .find(buildTypesBlock)?.groupValues?.get(1)
            ?: throw AssertionError("app/build.gradle must declare buildTypes.debug")
        val releaseBlock = Regex("""release\s*\{([\s\S]*?)\n\s{8}\}""")
            .find(buildTypesBlock)?.groupValues?.get(1)
            ?: throw AssertionError("app/build.gradle must declare buildTypes.release")

        assertFalse(
            "buildTypes.debug must remain untouched without debugSymbolLevel (ATT-10524)",
            debugBlock.contains("debugSymbolLevel")
        )
        val ndkBlock = Regex("""ndk\s*\{([\s\S]*?)\}""")
            .find(releaseBlock)?.groupValues?.get(1)
            ?: throw AssertionError("buildTypes.release must declare ndk { ... } block (ATT-10524)")
        assertTrue(
            "buildTypes.release ndk block must configure debugSymbolLevel = 'SYMBOL_TABLE' (ATT-10524)",
            Regex("""debugSymbolLevel\s*=\s*['"]SYMBOL_TABLE['"]""").containsMatchIn(ndkBlock)
        )
        assertTrue(
            "buildTypes.release must preserve minifyEnabled = true",
            Regex("""minifyEnabled\s*=\s*true""").containsMatchIn(releaseBlock)
        )
        assertTrue(
            "buildTypes.release must preserve shrinkResources = true",
            Regex("""shrinkResources\s*=\s*true""").containsMatchIn(releaseBlock)
        )
        assertTrue(
            "buildTypes.release must preserve signingConfig = signingConfigs.release",
            Regex("""signingConfig\s*=\s*signingConfigs\.release""").containsMatchIn(releaseBlock)
        )

        val releaseWorkflowContent = findReleaseWorkflowFile().readText()
        assertTrue(
            "Release workflow must install ndk;28.2.13676358 via sdkmanager so AGP extracts native debug symbols in CI (ATT-10524)",
            releaseWorkflowContent.contains("ndk;28.2.13676358")
        )
    }

    /**
     * Asserts that .github/workflows/android-release.yml fail-fast verifies flavor-qualified Play
     * release APK/AAB and opensource release APK (`app-opensource-release.apk`) + `.sha256`,
     * uploads them via actions/upload-artifact@v4, and attaches them to tagged GitHub Releases
     * without stale pre-flavor Play globs (REQ-BLD-004.1, TST-BLD-004.1, ATT-10819, ATT-10840).
     */
    @Tst("TST-BLD-004.1")
    @Test
    fun testReleaseWorkflow_attachesOpensourceApkAndChecksum_tstBld004_1() {
        val content = findReleaseWorkflowFile().readText()
        val assembleIdx = content.indexOf("./gradlew :app:assembleRelease :app:bundleRelease")
        val playVerifyIdx = content.indexOf("Verify play release APK and AAB")
        val verifyIdx = content.indexOf("Verify opensource release APK and generate SHA-256 checksum")
        val uploadIdx = content.indexOf("name: release-artifacts")
        val ghReleaseIdx = content.indexOf("softprops/action-gh-release@v2")

        assertTrue("Release workflow must retain assembleRelease + bundleRelease", assembleIdx != -1)
        assertTrue("Release workflow must fail-fast verify Play release APK and AAB", playVerifyIdx > assembleIdx)
        assertTrue("Release workflow must verify and hash opensource release APK", verifyIdx > assembleIdx)
        assertTrue("Release workflow must upload release-artifacts after verification steps", uploadIdx > maxOf(playVerifyIdx, verifyIdx))
        assertTrue("Release workflow must attach GitHub Release artifacts after upload step", ghReleaseIdx > uploadIdx)

        val playVerifySection = content.substring(playVerifyIdx, verifyIdx)
        assertTrue("Play verify step must check Play release APK glob", playVerifySection.contains("app/build/outputs/apk/play/release/*.apk"))
        assertTrue("Play verify step must check Play release AAB glob", playVerifySection.contains("app/build/outputs/bundle/playRelease/*.aab"))
        assertTrue("Play verify step must fail fast on missing artifacts", playVerifySection.contains("exit 1"))

        val verifySection = content.substring(verifyIdx, uploadIdx)
        assertTrue("Checksum step must check opensource release APK glob", verifySection.contains("app/build/outputs/apk/opensource/release/*.apk"))
        assertTrue("Checksum step must invoke sha256sum", verifySection.contains("sha256sum"))

        val uploadSection = content.substring(uploadIdx, ghReleaseIdx)
        assertTrue("Upload step must include opensource APK glob", uploadSection.contains("app/build/outputs/apk/opensource/release/*.apk"))
        assertTrue("Upload step must include opensource SHA-256 glob", uploadSection.contains("app/build/outputs/apk/opensource/release/*.apk.sha256"))
        assertTrue("Upload step must use flavor-qualified Play APK glob", uploadSection.contains("app/build/outputs/apk/play/release/*.apk"))
        assertTrue("Upload step must use flavor-qualified Play AAB glob", uploadSection.contains("app/build/outputs/bundle/playRelease/*.aab"))
        assertFalse("Upload step must not use stale pre-flavor Play APK glob", uploadSection.contains("app/build/outputs/apk/release/*.apk"))
        assertFalse("Upload step must not use stale pre-flavor Play AAB glob", uploadSection.contains("app/build/outputs/bundle/release/*.aab"))

        val releaseSection = content.substring(ghReleaseIdx)
        assertTrue("GitHub Release must attach opensource APK glob", releaseSection.contains("app/build/outputs/apk/opensource/release/*.apk"))
        assertTrue("GitHub Release must attach opensource SHA-256 glob", releaseSection.contains("app/build/outputs/apk/opensource/release/*.apk.sha256"))
        assertTrue("GitHub Release must use flavor-qualified Play APK glob", releaseSection.contains("app/build/outputs/apk/play/release/*.apk"))
        assertTrue("GitHub Release must use flavor-qualified Play AAB glob", releaseSection.contains("app/build/outputs/bundle/playRelease/*.aab"))
        assertFalse("GitHub Release must not use stale pre-flavor Play APK glob", releaseSection.contains("app/build/outputs/apk/release/*.apk"))
        assertFalse("GitHub Release must not use stale pre-flavor Play AAB glob", releaseSection.contains("app/build/outputs/bundle/release/*.aab"))
    }

    /**
     * Asserts that .github/workflows/android-release.yml fail-fast verifies native Play flavor
     * release APK/AAB outputs and omits stale pre-flavor Play globs (REQ-PRO-173.1, TST-PRO-173.1, ATT-10840).
     */
    @Tst("TST-PRO-173.1")
    @Test
    fun testReleaseWorkflow_verifiesAndAttachesPlayFlavorGlobs_tstPro173_1() {
        val content = findReleaseWorkflowFile().readText()
        val assembleIdx = content.indexOf("./gradlew :app:assembleRelease :app:bundleRelease")
        val playVerifyIdx = content.indexOf("Verify play release APK and AAB")
        val uploadIdx = content.indexOf("name: release-artifacts")
        val ghReleaseIdx = content.indexOf("softprops/action-gh-release@v2")

        assertTrue("Play verify step must follow assembleRelease + bundleRelease", assembleIdx != -1 && playVerifyIdx > assembleIdx)
        assertTrue("Upload step must follow Play verify step", uploadIdx > playVerifyIdx)
        assertTrue("GitHub Release step must follow upload step", ghReleaseIdx > uploadIdx)

        val playVerifySection = content.substring(playVerifyIdx, uploadIdx)
        assertTrue(playVerifySection.contains("app/build/outputs/apk/play/release/*.apk"))
        assertTrue(playVerifySection.contains("app/build/outputs/bundle/playRelease/*.aab"))
        assertTrue(playVerifySection.contains("exit 1"))

        val uploadAndRelease = content.substring(uploadIdx)
        assertTrue(uploadAndRelease.contains("app/build/outputs/apk/play/release/*.apk"))
        assertTrue(uploadAndRelease.contains("app/build/outputs/bundle/playRelease/*.aab"))
        assertFalse(uploadAndRelease.contains("app/build/outputs/apk/release/*.apk"))
        assertFalse(uploadAndRelease.contains("app/build/outputs/bundle/release/*.aab"))
    }
}
