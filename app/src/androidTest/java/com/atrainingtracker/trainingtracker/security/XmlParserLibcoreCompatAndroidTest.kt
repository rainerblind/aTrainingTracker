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

package com.atrainingtracker.trainingtracker.security

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.atrainingtracker.trainingtracker.migration.MigrationEngine
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapThemeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Real Android ART `libcore` instrumented compatibility verification for XML DOM hardening in
 * [AuthCredentialsStore] and [OfflineMapThemeManager] (`ATT-10990`, `REQ-MIG-066.6`,
 * `REQ-MAP-073.6`, `TST-MIG-066.7`, `TST-MAP-076.6`, `docs/coding_standards.md` §5.1a).
 *
 * Unlike JVM/Robolectric (Apache Xerces), Android `libcore` `DocumentBuilderFactoryImpl` throws
 * `UnsupportedOperationException` on `setXIncludeAware(false)`. These tests run against the real
 * platform XML stack on `emulator-5554`.
 */
@RunWith(AndroidJUnit4::class)
class XmlParserLibcoreCompatAndroidTest {

    @Test
    @Tst("TST-MIG-066.7")
    fun authCredentialsStore_sanitizesAndSerializesStagedXmlOnRealAndroidLibcore() {
        val rawException = runCatching {
            DocumentBuilderFactory.newInstance().isXIncludeAware = false
        }.exceptionOrNull()
        assertTrue(
            "Non-vacuous check: real Android libcore DocumentBuilderFactory must throw UnsupportedOperationException on setXIncludeAware(false), got: $rawException",
            rawException is UnsupportedOperationException
        )

        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val rootDir = File(appContext.cacheDir, "att10990_libcore_test_${System.nanoTime()}")
        assertTrue("Failed to create temp test dir", rootDir.mkdirs())
        try {
            val stagingDir = File(rootDir, "shared_prefs").apply { mkdirs() }
            val credFile = File(stagingDir, AuthCredentialsStore.PREFS_FILE_NAME)
            val credBakFile = File(stagingDir, "${AuthCredentialsStore.PREFS_FILE_NAME}.bak")
            credFile.writeText("<map><string name=\"stravaToken\">secret_cred</string></map>")
            credBakFile.writeText("<map><string name=\"stravaToken\">secret_bak</string></map>")

            val prefsFile = File(stagingDir, "${appContext.packageName}_preferences.xml")
            prefsFile.writeText(
                """
                <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="athlete_name">RestoredOnRealAndroid</string>
                    <string name="stravaToken">legacy_token_to_strip</string>
                    <string name="googleDriveAuthToken">drive_token_to_strip</string>
                    <boolean name="uploadToDropbox" value="true" />
                    <boolean name="uploadToGoogleDrive" value="true" />
                </map>
                """.trimIndent()
            )

            val unmodifiedXml = "<map><string name=\"untouched_key\">exact_bytes</string></map>"
            val cleanFile = File(stagingDir, "clean_unmodified.xml").apply { writeText(unmodifiedXml) }

            AuthCredentialsStore.sanitizeStagedPreferencesDirectory(
                stagingPrefsDir = stagingDir,
                resetGoogleDrive = true
            )

            assertFalse("auth_credentials_prefs.xml must be deleted", credFile.exists())
            assertFalse("auth_credentials_prefs.xml.bak must be deleted", credBakFile.exists())

            val sanitized = prefsFile.readText()
            assertTrue("Regular preference must be preserved", sanitized.contains("RestoredOnRealAndroid"))
            assertFalse("stravaToken must be stripped", sanitized.contains("stravaToken"))
            assertFalse("googleDriveAuthToken must be stripped", sanitized.contains("googleDriveAuthToken"))
            assertTrue("uploadToDropbox must be reset to false", sanitized.contains("name=\"uploadToDropbox\" value=\"false\""))
            assertTrue("uploadToGoogleDrive must be reset to false", sanitized.contains("name=\"uploadToGoogleDrive\" value=\"false\""))
            assertEquals("Unmodified XML must remain byte-identical", unmodifiedXml, cleanFile.readText())

            // Verify XXE DOCTYPE/ENTITY still throws SecurityException on real Android libcore
            val xxeDir = File(rootDir, "xxe_prefs").apply { mkdirs() }
            File(xxeDir, "evil.xml").writeText(
                "<?xml version=\"1.0\"?><!DOCTYPE map [<!ENTITY xxe SYSTEM \"file:///etc/hosts\">]><map><string name=\"k\">&xxe;</string></map>"
            )
            var xxeCaught = false
            try {
                AuthCredentialsStore.sanitizeStagedPreferencesDirectory(xxeDir)
            } catch (_: SecurityException) {
                xxeCaught = true
            }
            assertTrue("XXE payload must throw SecurityException on real Android libcore", xxeCaught)
        } finally {
            rootDir.deleteRecursively()
        }
    }

    @Test
    @Tst("TST-MAP-076.6")
    fun offlineMapThemeManager_validatesBundledThemesOnRealAndroidLibcore() {
        val rawException = runCatching {
            DocumentBuilderFactory.newInstance().isXIncludeAware = false
        }.exceptionOrNull()
        assertTrue(
            "Non-vacuous check: real Android libcore DocumentBuilderFactory must throw UnsupportedOperationException on setXIncludeAware(false), got: $rawException",
            rawException is UnsupportedOperationException
        )

        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val bundledAssets = listOf(
            OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO,
            OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK,
            OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL,
            OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED,
            OfflineMapThemeManager.ASSET_PERIOD_MUTED_LIGHT,
            OfflineMapThemeManager.ASSET_PERIOD_MUTED_DARK
        )

        for (asset in bundledAssets) {
            val bytes = appContext.assets
                .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$asset")
                .use { it.readBytes() }
            assertTrue(
                "Bundled Mapsforge theme asset $asset must validate true on real Android libcore",
                OfflineMapThemeManager.validateThemeXml(bytes)
            )
        }

        val xxePayload = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE rendertheme [<!ENTITY xxe SYSTEM "file:///etc/hosts">]>
            <rendertheme version="5"><rule e="way" k="highway" v="&xxe;"/></rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        assertFalse(
            "XXE DOCTYPE/ENTITY theme XML must validate false on real Android libcore",
            OfflineMapThemeManager.validateThemeXml(xxePayload)
        )
    }

    @Test
    @Tst("TST-DAT-056.3")
    fun migrationEngine_remapsCrossVariantDefaultPrefsAndSanitizesOnRealAndroidLibcore() {
        val rawException = runCatching {
            DocumentBuilderFactory.newInstance().isXIncludeAware = false
        }.exceptionOrNull()
        assertTrue(
            "Non-vacuous check: real Android libcore DocumentBuilderFactory must throw UnsupportedOperationException on setXIncludeAware(false), got: $rawException",
            rawException is UnsupportedOperationException
        )

        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val rootDir = File(appContext.cacheDir, "att11014_cross_variant_art_${System.nanoTime()}")
        val tempDataDir = File(rootDir, "data").apply { mkdirs() }
        val tempFilesDir = File(tempDataDir, "files").apply { mkdirs() }
        val tempCacheDir = File(tempDataDir, "cache").apply { mkdirs() }
        val originalRestarter = MigrationEngine.appRestarter
        var restarterCalled = false

        val isolatedContext = object : ContextWrapper(appContext) {
            override fun getApplicationContext(): Context = this
            override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo(super.getApplicationInfo()).apply {
                dataDir = tempDataDir.absolutePath
            }
            override fun getFilesDir(): File = tempFilesDir
            override fun getCacheDir(): File = tempCacheDir
            override fun getPackageName(): String = "com.atrainingtracker.debug"
        }

        try {
            val dbFile = File(rootDir, "WorkoutSummaries.db")
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
                db.version = 1
                db.execSQL("CREATE TABLE IF NOT EXISTS workouts (_id INTEGER PRIMARY KEY);")
            }

            val sourcePrefsXml = """
                <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="athlete_name">Pixel10CrossVariant</string>
                    <boolean name="migration_workout_clusters_v2" value="true" />
                    <string name="stravaToken">art_secret_token</string>
                    <boolean name="uploadToDropbox" value="true" />
                    <boolean name="uploadToGoogleDrive" value="true" />
                </map>
            """.trimIndent()

            val archiveFile = File(rootDir, "cross_variant_art.attbackup")
            ZipOutputStream(BufferedOutputStream(FileOutputStream(archiveFile))).use { zos ->
                zos.putNextEntry(ZipEntry("databases/WorkoutSummaries.db"))
                zos.write(dbFile.readBytes())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("shared_prefs/com.atrainingtracker_preferences.xml"))
                zos.write(sourcePrefsXml.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("shared_prefs/com.atrainingtracker_preferences.xml.bak"))
                zos.write("<map><string name=\"stale\">bak</string></map>".toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("shared_prefs/${AuthCredentialsStore.PREFS_FILE_NAME}"))
                zos.write("<map><string name=\"stravaToken\">cred_secret</string></map>".toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }

            MigrationEngine.appRestarter = { restarterCalled = true }
            val restored = MigrationEngine.performFullRestore(isolatedContext, archiveFile)
            assertTrue("Cross-variant full restore must succeed on real Android ART", restored)
            assertTrue("appRestarter must be invoked after restore", restarterCalled)

            val livePrefsDir = File(tempDataDir, "shared_prefs")
            val remappedFile = File(livePrefsDir, "com.atrainingtracker.debug_preferences.xml")
            assertTrue("Remapped target preferences file must exist", remappedFile.exists())
            assertFalse("Stale source-variant XML must be deleted", File(livePrefsDir, "com.atrainingtracker_preferences.xml").exists())
            assertFalse("Stale source-variant .bak must be deleted", File(livePrefsDir, "com.atrainingtracker_preferences.xml.bak").exists())
            assertFalse("auth_credentials_prefs.xml must be purged", File(livePrefsDir, AuthCredentialsStore.PREFS_FILE_NAME).exists())

            val remappedXml = remappedFile.readText(StandardCharsets.UTF_8)
            assertTrue("User preference must survive cross-variant restore", remappedXml.contains("Pixel10CrossVariant"))
            assertTrue("One-shot migration flag must survive cross-variant restore", remappedXml.contains("migration_workout_clusters_v2"))
            assertFalse("Legacy stravaToken must be stripped on real ART", remappedXml.contains("stravaToken"))
            assertTrue("uploadToDropbox must be reset to false", remappedXml.contains("name=\"uploadToDropbox\" value=\"false\""))
            assertTrue("uploadToGoogleDrive must be reset to false", remappedXml.contains("name=\"uploadToGoogleDrive\" value=\"false\""))
        } finally {
            MigrationEngine.appRestarter = originalRestarter
            rootDir.deleteRecursively()
        }
    }
}
