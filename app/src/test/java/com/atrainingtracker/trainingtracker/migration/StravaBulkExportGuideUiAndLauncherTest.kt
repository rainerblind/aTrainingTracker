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

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.net.Uri
import androidx.browser.customtabs.CustomTabsService
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * Behavioral Compose UI, browser-only intent guard, fallback Toast, localization parity,
 * and Rule 8.5 screenshot tests for the guided Strava Bulk Export workflow (`REQ-MIG-071`,
 * `TST-MIG-071`, `ATT-10637`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class StravaBulkExportGuideUiAndLauncherTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        ShadowToast.reset()
    }

    @Tst("TST-MIG-071.1")
    @Test
    fun testImportTab_rendersStravaGuideButtonAndOpensSheet_tstMig071_1() {
        val vm = BackupRestoreViewModel(app)
        composeRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                ImportBackupTabsScreen(
                    viewModel = vm,
                    initialTab = ImportBackupTabIndex.IMPORT
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_button))
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_BUTTON_TAG)
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_guide_title))
            .assertIsDisplayed()
        composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_REASSURANCE_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_OPEN_BROWSER_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_CLOSE_TAG).performClick()
        composeRule.waitForIdle()

        // Host Import tab remains mounted and intact after dismissing the modal sheet (Rule 47).
        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_button))
            .assertIsDisplayed()
    }

    @Tst("TST-MIG-071.1")
    @Test
    fun testImportTab_guideButtonRemainsUsableWhileBusy_tstMig071_1() {
        var guideClicks = 0
        composeRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                ImportTabContent(
                    isBusy = true,
                    isDropboxConnected = false,
                    onLocalImportClick = {},
                    onFolderImportClick = {},
                    onDropboxScanClick = {},
                    onStravaArchiveClick = {},
                    onStravaArchiveGuideClick = { guideClicks++ }
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_button))
            .assertIsNotEnabled()
        composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_BUTTON_TAG)
            .assertIsEnabled()
            .performClick()
        assertEquals(1, guideClicks)
    }

    @Tst("TST-MIG-071.2")
    @Test
    fun testGuideBottomSheet_displaysThreeStepsNonDeletionNoteAndInvokesCtas_tstMig071_2() {
        var openBrowserClicks = 0
        var dismissClicks = 0
        composeRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                StravaBulkExportGuideBottomSheet(
                    onOpenBrowser = { openBrowserClicks++ },
                    onDismiss = { dismissClicks++ }
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_guide_title))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_guide_step1))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_guide_step2))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_guide_reassurance))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_guide_step3))
            .assertIsDisplayed()

        // Verify key reassurance and navigation cues exist in English copy.
        val step2 = context.getString(R.string.import_strava_archive_guide_step2)
        val reassurance = context.getString(R.string.import_strava_archive_guide_reassurance)
        assertTrue(step2.contains("Download or Delete Your Account"))
        assertTrue(step2.contains("Get Started"))
        assertTrue(step2.contains("Request Your Archive"))
        assertTrue(reassurance.contains("does not delete", ignoreCase = true))

        composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_OPEN_BROWSER_TAG)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals(1, openBrowserClicks)

        composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_CLOSE_TAG)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals(1, dismissClicks)
    }

    @Suppress("DEPRECATION")
    @Tst("TST-MIG-071.3")
    @Test
    fun testBrowserLauncher_excludesStravaAppAndLaunchesBrowserOrCustomTab_tstMig071_3() {
        assertTrue(StravaBulkExportBrowserLauncher.isExcludedPackage("com.strava"))
        assertTrue(StravaBulkExportBrowserLauncher.isExcludedPackage("com.strava.beta"))
        assertFalse(StravaBulkExportBrowserLauncher.isExcludedPackage("com.android.chrome"))
        assertEquals(
            "https://www.strava.com/account",
            StravaBulkExportBrowserLauncher.STRAVA_ACCOUNT_SETTINGS_URL
        )

        val shadowPm = Shadows.shadowOf(context.packageManager)

        // Register Strava as an App Link handler for strava.com AND even neutral HTTPS probe.
        val stravaResolve = buildResolveInfo("com.strava", "com.strava.DeepLinkActivity")
        val stravaUriIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(StravaBulkExportBrowserLauncher.STRAVA_ACCOUNT_SETTINGS_URL)
        ).addCategory(Intent.CATEGORY_BROWSABLE)
        shadowPm.addResolveInfoForIntent(stravaUriIntent, stravaResolve)

        val neutralProbe = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(StravaBulkExportBrowserLauncher.NEUTRAL_HTTPS_PROBE_URL)
        ).addCategory(Intent.CATEGORY_BROWSABLE)
        val chromeResolve = buildResolveInfo("com.android.chrome", "com.google.android.apps.chrome.Main")
        shadowPm.addResolveInfoForIntent(neutralProbe, stravaResolve)
        shadowPm.addResolveInfoForIntent(neutralProbe, chromeResolve)

        val appBrowserIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        shadowPm.addResolveInfoForIntent(appBrowserIntent, chromeResolve)

        // Register Chrome Custom Tabs service.
        val customTabsServiceIntent = Intent(CustomTabsService.ACTION_CUSTOM_TABS_CONNECTION)
            .setPackage("com.android.chrome")
        val serviceInfo = ResolveInfo().apply {
            serviceInfo = android.content.pm.ServiceInfo().apply {
                packageName = "com.android.chrome"
                name = "org.chromium.chrome.browser.customtabs.CustomTabsConnectionService"
            }
        }
        shadowPm.addResolveInfoForIntent(customTabsServiceIntent, serviceInfo)

        val candidates = StravaBulkExportBrowserLauncher.resolveNonStravaBrowserPackages(context)
        assertEquals(listOf("com.android.chrome"), candidates)
        assertFalse("com.strava must never be returned as a browser candidate", candidates.contains("com.strava"))

        // 1. Custom Tabs path succeeds with non-Strava browser package.
        var launchedCustomTabPkg: String? = null
        var launchedCustomTabUri: Uri? = null
        val customTabMode = StravaBulkExportBrowserLauncher.openStravaAccountSettingsInBrowser(
            context = context,
            customTabsLauncher = { _, uri, pkg ->
                launchedCustomTabUri = uri
                launchedCustomTabPkg = pkg
            },
            intentStarter = { _, _ -> error("Should not fall through when Custom Tabs succeeds") }
        )
        assertEquals(StravaBulkExportBrowserLauncher.LaunchMode.CUSTOM_TAB, customTabMode)
        assertEquals("com.android.chrome", launchedCustomTabPkg)
        assertEquals(
            "https://www.strava.com/account",
            launchedCustomTabUri?.toString()
        )

        // 2. If Custom Tabs throws ActivityNotFoundException, falls back to explicit non-Strava browser intent.
        var capturedIntent: Intent? = null
        val explicitMode = StravaBulkExportBrowserLauncher.openStravaAccountSettingsInBrowser(
            context = context,
            customTabsLauncher = { _, _, _ -> throw ActivityNotFoundException("No custom tab") },
            intentStarter = { _, intent -> capturedIntent = intent }
        )
        assertEquals(StravaBulkExportBrowserLauncher.LaunchMode.EXPLICIT_BROWSER, explicitMode)
        val launchedExplicit = requireNotNull(capturedIntent)
        assertEquals("com.android.chrome", launchedExplicit.`package`)
        assertNotEquals("com.strava", launchedExplicit.`package`)
        assertEquals(Intent.ACTION_VIEW, launchedExplicit.action)
        assertEquals(
            "https://www.strava.com/account",
            launchedExplicit.dataString
        )
        assertTrue(launchedExplicit.hasCategory(Intent.CATEGORY_BROWSABLE))
    }

    @Suppress("DEPRECATION")
    @Tst("TST-MIG-071.3")
    @Test
    fun testBrowserLauncher_selectorFallbackAndStravaOnlyBlock_tstMig071_3() {
        val shadowPm = Shadows.shadowOf(context.packageManager)
        val stravaResolve = buildResolveInfo("com.strava", "com.strava.DeepLinkActivity")
        val stravaUriIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(StravaBulkExportBrowserLauncher.STRAVA_ACCOUNT_SETTINGS_URL)
        ).addCategory(Intent.CATEGORY_BROWSABLE)
        shadowPm.addResolveInfoForIntent(stravaUriIntent, stravaResolve)

        // 1. When no explicit browser is returned, selector intent with CATEGORY_APP_BROWSER is attempted first.
        var capturedSelectorIntent: Intent? = null
        val selectorMode = StravaBulkExportBrowserLauncher.openStravaAccountSettingsInBrowser(
            context = context,
            customTabsLauncher = { _, _, _ -> error("No custom tab candidate expected") },
            intentStarter = { _, intent -> capturedSelectorIntent = intent }
        )
        assertEquals(StravaBulkExportBrowserLauncher.LaunchMode.BROWSER_SELECTOR, selectorMode)
        val launchedSelector = requireNotNull(capturedSelectorIntent)
        assertEquals(
            "https://www.strava.com/account",
            launchedSelector.dataString
        )
        val innerSelector = requireNotNull(launchedSelector.selector)
        assertTrue(innerSelector.hasCategory(Intent.CATEGORY_APP_BROWSER))

        // 2. If selector fails and generic ACTION_VIEW resolves exclusively to com.strava, block com.strava and show Toast!
        val launchedIntents = mutableListOf<Intent>()
        val blockedMode = StravaBulkExportBrowserLauncher.openStravaAccountSettingsInBrowser(
            context = context,
            customTabsLauncher = { _, _, _ -> error("No custom tab candidate expected") },
            intentStarter = { _, intent ->
                launchedIntents.add(intent)
                throw ActivityNotFoundException("No browser installed")
            }
        )
        assertEquals(StravaBulkExportBrowserLauncher.LaunchMode.FAILED_NO_BROWSER, blockedMode)
        assertEquals(
            "Only the selector intent should be attempted when generic fallback resolves to com.strava",
            1,
            launchedIntents.size
        )
        assertEquals(
            context.getString(R.string.import_strava_archive_guide_no_browser_toast),
            ShadowToast.getTextOfLatestToast()
        )
    }

    @Tst("TST-MIG-071.4")
    @Test
    fun testBrowserLauncher_handlesActivityNotFoundAndSecurityExceptionWithLocalizedToast_tstMig071_4() {
        val expectedToast = context.getString(R.string.import_strava_archive_guide_no_browser_toast)

        // 1. ActivityNotFoundException across all launch attempts
        val anfeMode = StravaBulkExportBrowserLauncher.openStravaAccountSettingsInBrowser(
            context = context,
            customTabsLauncher = { _, _, _ -> throw ActivityNotFoundException("none") },
            intentStarter = { _, _ -> throw ActivityNotFoundException("none") }
        )
        assertEquals(StravaBulkExportBrowserLauncher.LaunchMode.FAILED_NO_BROWSER, anfeMode)
        assertEquals(expectedToast, ShadowToast.getTextOfLatestToast())

        // 2. SecurityException across all launch attempts
        ShadowToast.reset()
        val secMode = StravaBulkExportBrowserLauncher.openStravaAccountSettingsInBrowser(
            context = context,
            customTabsLauncher = { _, _, _ -> throw SecurityException("denied") },
            intentStarter = { _, _ -> throw SecurityException("denied") }
        )
        assertEquals(StravaBulkExportBrowserLauncher.LaunchMode.FAILED_NO_BROWSER, secMode)
        assertEquals(expectedToast, ShadowToast.getTextOfLatestToast())
    }

    @Tst("TST-MIG-071.5")
    @Test
    fun testNineLocaleLocalizationParity_andZeroInlineEmojis_tstMig071_5() {
        val newKeys = listOf(
            "import_strava_archive_guide_button",
            "import_strava_archive_guide_title",
            "import_strava_archive_guide_intro",
            "import_strava_archive_guide_step1",
            "import_strava_archive_guide_step2",
            "import_strava_archive_guide_reassurance",
            "import_strava_archive_guide_step3",
            "import_strava_archive_guide_open_browser",
            "import_strava_archive_guide_no_browser_toast"
        )
        val expectedLocales = listOf(
            "values", "values-de", "values-es", "values-fr",
            "values-it", "values-ja", "values-nl", "values-pl", "values-pt"
        )
        for (locale in expectedLocales) {
            val strings = LocalizationTestCache.getStrings(locale, "strings_migration.xml")
            for (key in newKeys) {
                val value = strings[key].orEmpty().trim()
                assertTrue("Key '$key' must be present and non-blank in $locale", value.isNotEmpty())
                assertFalse(
                    "Key '$key' in $locale must not contain inline emojis: '$value'",
                    value.any { Character.isSurrogate(it) || it.code in 0x2600..0x27BF }
                )
            }
            val step1 = strings["import_strava_archive_guide_step1"].orEmpty()
            assertTrue("step1 in $locale must point to strava.com/account", step1.contains("strava.com/account"))
            assertFalse("step1 in $locale must not contain /settings/account", step1.contains("strava.com/settings/account"))
            val noBrowserToast = strings["import_strava_archive_guide_no_browser_toast"].orEmpty()
            assertTrue(
                "no_browser_toast in $locale must point to https://www.strava.com/account",
                noBrowserToast.contains("https://www.strava.com/account")
            )
            assertFalse(
                "no_browser_toast in $locale must not contain /settings/account",
                noBrowserToast.contains("strava.com/settings/account")
            )
        }
    }

    @Tst("TST-MIG-071.5")
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    fun testVisualScreenshot_englishLight_cardAndGuideSheet_tstMig071_5() {
        captureCardAndSheetScreenshot(
            fileName = "01_strava_guide_en_light_360dp.png",
            fontScale = 1.0f
        )
    }

    @Tst("TST-MIG-071.5")
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "de-w360dp-h840dp-xhdpi")
    fun testVisualScreenshot_germanStressLocale_130FontScale_cardAndGuideSheet_tstMig071_5() {
        captureCardAndSheetScreenshot(
            fileName = "02_strava_guide_de_stress_130_360dp.png",
            fontScale = 1.3f,
            scrollStep3IntoView = true
        )
    }

    private fun captureCardAndSheetScreenshot(
        fileName: String,
        fontScale: Float,
        scrollStep3IntoView: Boolean = false
    ) {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale)
            ) {
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Column(
                        modifier = Modifier
                            .width(360.dp)
                            .padding(8.dp)
                            .testTag("strava_guide_screenshot_root")
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            AppBottomSheetContent(
                                title = stringResource(R.string.import_strava_archive_guide_title),
                                icon = Icons.AutoMirrored.Outlined.HelpOutline,
                                onDismissRequest = {},
                                modifier = Modifier.testTag(STRAVA_ARCHIVE_GUIDE_SHEET_TAG),
                                actions = {
                                    StravaBulkExportGuideActions(
                                        onOpenBrowser = {},
                                        onDismiss = {}
                                    )
                                }
                            ) {
                                StravaBulkExportGuideStepsContent()
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
        composeRule.waitForIdle()
        if (scrollStep3IntoView) {
            composeRule.onNodeWithText(context.getString(R.string.import_strava_archive_guide_step3))
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.waitForIdle()
        }

        // Assert Primary CTA renders cleanly on a single line without ellipsis even in DE 1.3x.
        val openBtnNode = composeRule.onNodeWithTag(STRAVA_ARCHIVE_GUIDE_OPEN_BROWSER_TAG)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        val action = openBtnNode.config[SemanticsActions.GetTextLayoutResult].action
        assertTrue("Primary CTA must expose GetTextLayoutResult", action?.invoke(layouts) == true)
        assertTrue("Primary CTA must produce a TextLayoutResult", layouts.isNotEmpty())
        assertEquals("Primary CTA must remain single-line", 1, layouts.first().lineCount)
        assertFalse("Primary CTA must not ellipsize", layouts.first().isLineEllipsized(0))

        val bitmap = composeRule.onNodeWithTag("strava_guide_screenshot_root")
            .captureToImage()
            .asAndroidBitmap()
        val outFile = saveCompressedScreenshot(bitmap, fileName)
        assertTrue("Screenshot $fileName must exist and be non-empty", outFile.exists() && outFile.length() > 0L)
        assertTrue(
            "Screenshot $fileName must stay <= 250 KB (Rule 8.4), was ${outFile.length()} bytes",
            outFile.length() <= 250_000L
        )
    }

    private fun saveCompressedScreenshot(bitmap: Bitmap, fileName: String): File {
        val repoRoot = if (File("..", "app/build.gradle").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/att10637_screenshots/$fileName")
        outFile.parentFile?.mkdirs()
        val scaled = if (bitmap.width > 720) {
            val targetHeight = (bitmap.height * (720f / bitmap.width)).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, 720, targetHeight, true)
        } else {
            bitmap
        }
        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return outFile
    }

    private fun buildResolveInfo(packageName: String, activityName: String): ResolveInfo {
        return ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                this.name = activityName
                exported = true
            }
            filter = IntentFilter(Intent.ACTION_VIEW)
            priority = 0
        }
    }
}
