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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.migration

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Verifies deterministic cross-variant default `SharedPreferences` remapping, same-variant no-op
 * preservation, stale other-variant `.xml`/`.xml.bak` removal, and pre-swap credential/XXE
 * sanitization parity in [MigrationEngine] (`REQ-DAT-056`, `TST-DAT-056`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationEngineCrossVariantPrefsRemapTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var baseContext: Context
    private lateinit var originalAppRestarter: (Context) -> Unit
    private var restarterCalled = false
    @Before
    fun setUp() {
        baseContext = ApplicationProvider.getApplicationContext()
        originalAppRestarter = MigrationEngine.appRestarter
        restarterCalled = false
        MigrationEngine.appRestarter = { restarterCalled = true }
        MigrationEngine.usableSpaceProvider = { Long.MAX_VALUE }
        MigrationEngine.directoryCopier = { src, dst -> src.copyRecursively(dst, overwrite = true) }
        DatabaseBackfillManager.clearClimbsBackfillAfterRestoreMarker(baseContext)
        RestoreJournalManager.clearJournal(baseContext)
    }

    @After
    fun tearDown() {
        MigrationEngine.appRestarter = originalAppRestarter
        MigrationEngine.usableSpaceProvider = { it.usableSpace }
        MigrationEngine.directoryCopier = { src, dst -> src.copyRecursively(dst, overwrite = true) }
        DatabaseBackfillManager.clearClimbsBackfillAfterRestoreMarker(baseContext)
        RestoreJournalManager.clearJournal(baseContext)
        File(dataDir(), "shared_prefs").deleteRecursively()
        File(dataDir(), "databases").deleteRecursively()
    }
    private fun dataDir(): File =
        baseContext.applicationInfo?.dataDir?.let { File(it) } ?: baseContext.filesDir.parentFile!!

    private fun contextForPackage(targetPackageName: String): Context =
        object : ContextWrapper(baseContext) { override fun getPackageName(): String = targetPackageName }
    private fun createValidWorkoutSummariesDb(name: String): ByteArray {
        val dbFile = tempFolder.newFile(name)
        baseContext.openOrCreateDatabase(dbFile.absolutePath, Context.MODE_PRIVATE, null).use { db ->
            db.version = 1
            db.execSQL("CREATE TABLE IF NOT EXISTS workouts (_id INTEGER PRIMARY KEY);")
        }
        return dbFile.readBytes()
    }
    private fun buildArchive(entries: Map<String, ByteArray>, archiveName: String): File {
        val archiveFile = tempFolder.newFile(archiveName)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(archiveFile))).use { zos ->
            entries.forEach { (path, bytes) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return archiveFile
    }

    @Test
    @Tst("TST-DAT-056.1")
    fun performFullRestore_remapsCrossVariantMatrix_preservingSettingsAndMigrationFlags() {
        val matrix = listOf(
            "com.atrainingtracker.debug" to "com.atrainingtracker",
            "com.atrainingtracker" to "com.atrainingtracker.opensource",
            "com.atrainingtracker.opensource" to "com.atrainingtracker",
            "com.atrainingtracker.opensource.debug" to "com.atrainingtracker"
        )
        val dbBytes = createValidWorkoutSummariesDb("ws_matrix.db")

        matrix.forEachIndexed { idx, (sourcePkg, targetPkg) ->
            File(dataDir(), "shared_prefs").deleteRecursively()
            restarterCalled = false
            val sourceXml = """
                <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="athlete_name">Athlete_$idx</string>
                    <boolean name="migration_workout_clusters_v2" value="true" />
                </map>
            """.trimIndent()
            val archive = buildArchive(
                entries = mapOf(
                    "databases/WorkoutSummaries.db" to dbBytes,
                    "shared_prefs/${sourcePkg}_preferences.xml" to sourceXml.toByteArray(),
                    "shared_prefs/${sourcePkg}_preferences.xml.bak" to "<map><string name=\"stale\">old</string></map>".toByteArray()
                ),
                archiveName = "matrix_$idx.attbackup"
            )

            val ok = MigrationEngine.performFullRestore(contextForPackage(targetPkg), archive)
            assertTrue("Restore $sourcePkg -> $targetPkg must succeed", ok)
            assertTrue("appRestarter must run for $sourcePkg -> $targetPkg", restarterCalled)

            val livePrefsDir = File(dataDir(), "shared_prefs")
            val targetFile = File(livePrefsDir, "${targetPkg}_preferences.xml")
            assertTrue("Remapped ${targetFile.name} must exist", targetFile.exists())
            assertFalse("Source ${sourcePkg}_preferences.xml must be removed", File(livePrefsDir, "${sourcePkg}_preferences.xml").exists())
            assertFalse("Source ${sourcePkg}_preferences.xml.bak must be removed", File(livePrefsDir, "${sourcePkg}_preferences.xml.bak").exists())

            val xmlText = targetFile.readText()
            assertTrue("User setting must survive remap", xmlText.contains("Athlete_$idx"))
            assertTrue("One-shot migration flag must survive remap", xmlText.contains("migration_workout_clusters_v2"))
        }
    }

    @Test
    @Tst("TST-DAT-056.1")
    fun remapCrossVariantDefaultPreferences_enforcesDeterministicPriority_promotesOrphanBak_overwritesEmptyTarget_andGuardsUnsafePkg() {
        // 1. Multi-variant archive follows fixed canonical priority (play.debug > opensource > opensource.debug when target is play)
        val multiDir = tempFolder.newFolder("multi_variant")
        File(multiDir, "com.atrainingtracker.opensource.debug_preferences.xml").writeText("<map><string name=\"src\">oss_dbg</string></map>")
        File(multiDir, "com.atrainingtracker.opensource_preferences.xml").writeText("<map><string name=\"src\">oss</string></map>")
        File(multiDir, "com.atrainingtracker.debug_preferences.xml").writeText("<map><string name=\"src\">play_dbg</string></map>")

        MigrationEngine.remapCrossVariantDefaultPreferences(multiDir, "com.atrainingtracker")

        val playTarget = File(multiDir, "com.atrainingtracker_preferences.xml")
        assertTrue(playTarget.exists())
        assertTrue("Highest-priority canonical variant (debug) must win deterministically", playTarget.readText().contains("play_dbg"))
        assertFalse(File(multiDir, "com.atrainingtracker.debug_preferences.xml").exists())
        assertFalse(File(multiDir, "com.atrainingtracker.opensource_preferences.xml").exists())
        assertFalse(File(multiDir, "com.atrainingtracker.opensource.debug_preferences.xml").exists())

        // 2. Orphan other-variant .xml.bak promotes when target is absent or 0-byte
        val bakDir = tempFolder.newFolder("orphan_bak_variant")
        File(bakDir, "com.atrainingtracker_preferences.xml").writeBytes(ByteArray(0))
        File(bakDir, "com.atrainingtracker.debug_preferences.xml.bak").writeText("<map><string name=\"from_bak\">recovered</string></map>")

        MigrationEngine.remapCrossVariantDefaultPreferences(bakDir, "com.atrainingtracker")

        val promotedTarget = File(bakDir, "com.atrainingtracker_preferences.xml")
        assertTrue("0-byte target must be overwritten by non-empty other-variant .bak", promotedTarget.readText().contains("recovered"))
        assertFalse(File(bakDir, "com.atrainingtracker.debug_preferences.xml.bak").exists())

        // 3. Unsafe targetPackageName (null, blank, traversal, control char) is safely ignored without mutation
        val guardDir = tempFolder.newFolder("unsafe_pkg_guard")
        val debugPref = File(guardDir, "com.atrainingtracker.debug_preferences.xml").apply {
            writeText("<map><string name=\"k\">v</string></map>")
        }
        listOf(null, "", "   ", "../evil", "a/b", "a\\b", "bad\u0000pkg").forEach { unsafe ->
            MigrationEngine.remapCrossVariantDefaultPreferences(guardDir, unsafe)
        }
        assertTrue("Unsafe target package inputs must no-op without deleting files", debugPref.exists())
    }

    @Test
    @Tst("TST-DAT-056.2")
    fun performFullRestore_sameVariantNoOp_preservesTargetAndNonCanonical_andDeletesStaleOtherVariants() {
        val dbBytes = createValidWorkoutSummariesDb("ws_same_variant.db")
        val exactTargetXml = "<map><string name=\"athlete_name\">SameVariantUser</string></map>"
        val nonCanonicalXml = "<map><string name=\"map_theme\">outdoor</string></map>"
        val thirdPartyXml = "<map><string name=\"other\">keep_me</string></map>"

        val archive = buildArchive(
            entries = mapOf(
                "databases/WorkoutSummaries.db" to dbBytes,
                "shared_prefs/com.atrainingtracker_preferences.xml" to exactTargetXml.toByteArray(),
                "shared_prefs/com.atrainingtracker.debug_preferences.xml" to "<map><string name=\"athlete_name\">StaleDebug</string></map>".toByteArray(),
                "shared_prefs/com.atrainingtracker.debug_preferences.xml.bak" to "<map><string name=\"athlete_name\">StaleDebugBak</string></map>".toByteArray(),
                "shared_prefs/offline_map_prefs.xml" to nonCanonicalXml.toByteArray(),
                "shared_prefs/com.other.app_preferences.xml" to thirdPartyXml.toByteArray()
            ),
            archiveName = "same_variant_cleanup.attbackup"
        )

        val ok = MigrationEngine.performFullRestore(contextForPackage("com.atrainingtracker"), archive)
        assertTrue(ok)

        val livePrefsDir = File(dataDir(), "shared_prefs")
        assertEquals(exactTargetXml, File(livePrefsDir, "com.atrainingtracker_preferences.xml").readText())
        assertEquals(nonCanonicalXml, File(livePrefsDir, "offline_map_prefs.xml").readText())
        assertEquals(thirdPartyXml, File(livePrefsDir, "com.other.app_preferences.xml").readText())
        assertFalse(File(livePrefsDir, "com.atrainingtracker.debug_preferences.xml").exists())
        assertFalse(File(livePrefsDir, "com.atrainingtracker.debug_preferences.xml.bak").exists())

        val targetBakDir = tempFolder.newFolder("target_bak_priority")
        File(targetBakDir, "com.atrainingtracker_preferences.xml.bak").writeText("<map><string name=\"who\">TargetBak</string></map>")
        File(targetBakDir, "com.atrainingtracker.debug_preferences.xml").writeText("<map><string name=\"who\">OtherVariant</string></map>")
        MigrationEngine.remapCrossVariantDefaultPreferences(targetBakDir, "com.atrainingtracker")
        AuthCredentialsStore.sanitizeStagedPreferencesDirectory(targetBakDir)
        assertTrue(File(targetBakDir, "com.atrainingtracker_preferences.xml").readText().contains("TargetBak"))
        assertFalse(File(targetBakDir, "com.atrainingtracker.debug_preferences.xml").exists())
    }

    @Test
    @Tst("TST-DAT-056.3")
    fun performFullRestore_sanitizesRemappedXml_andFailsClosedPreSwapOnXxeMalformedAndUnremovableStale() {
        val dbBytes = createValidWorkoutSummariesDb("ws_sanitize_remap.db")
        val debugXmlWithSecrets = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="athlete_name">RainerPlay</string>
                <boolean name="migration_workout_clusters_v2" value="true" />
                <string name="stravaToken">secret_debug_token</string>
                <boolean name="uploadToDropbox" value="true" />
                <boolean name="uploadToGoogleDrive" value="true" />
                <boolean name="${WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1}" value="true" />
            </map>
        """.trimIndent()

        val validArchive = buildArchive(
            entries = mapOf(
                "databases/WorkoutSummaries.db" to dbBytes,
                "shared_prefs/auth_credentials_prefs.xml" to "<map><string name=\"stravaToken\">cred_secret</string></map>".toByteArray(),
                "shared_prefs/com.atrainingtracker.debug_preferences.xml" to debugXmlWithSecrets.toByteArray()
            ),
            archiveName = "remap_and_sanitize.attbackup"
        )

        assertTrue(MigrationEngine.performFullRestore(contextForPackage("com.atrainingtracker"), validArchive))
        val livePrefsDir = File(dataDir(), "shared_prefs")
        assertFalse(File(livePrefsDir, AuthCredentialsStore.PREFS_FILE_NAME).exists())
        assertFalse(File(livePrefsDir, "com.atrainingtracker.debug_preferences.xml").exists())
        val sanitizedText = File(livePrefsDir, "com.atrainingtracker_preferences.xml").readText()
        assertTrue(sanitizedText.contains("RainerPlay"))
        assertTrue(sanitizedText.contains("migration_workout_clusters_v2"))
        assertFalse("stravaToken must be stripped post-remap", sanitizedText.contains("stravaToken"))
        assertTrue(sanitizedText.contains("name=\"uploadToDropbox\" value=\"false\""))
        assertTrue(sanitizedText.contains("name=\"uploadToGoogleDrive\" value=\"false\""))
        assertFalse(sanitizedText.contains(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1))

        // Fail-closed XXE & malformed XML on cross-variant source leaves live prefs untouched
        val sentinelLive = "<map><string name=\"live_sentinel\">preserve_me</string></map>"
        val liveTargetFile = File(livePrefsDir, "com.atrainingtracker_preferences.xml").apply { writeText(sentinelLive) }

        val xxeArchive = buildArchive(
            entries = mapOf(
                "databases/WorkoutSummaries.db" to dbBytes,
                "shared_prefs/com.atrainingtracker.debug_preferences.xml" to
                    "<!DOCTYPE map [<!ENTITY x SYSTEM \"file:///etc/hosts\">]><map><string name=\"a\">&x;</string></map>".toByteArray()
            ),
            archiveName = "remap_xxe.attbackup"
        )
        restarterCalled = false
        assertFalse("XXE cross-variant restore must fail closed", MigrationEngine.performFullRestore(contextForPackage("com.atrainingtracker"), xxeArchive))
        assertFalse(restarterCalled)
        assertEquals(sentinelLive, liveTargetFile.readText())

        val malformedArchive = buildArchive(
            entries = mapOf(
                "databases/WorkoutSummaries.db" to dbBytes,
                "shared_prefs/com.atrainingtracker.debug_preferences.xml" to "<map><string name=\"broken\">unclosed".toByteArray()
            ),
            archiveName = "remap_malformed.attbackup"
        )
        assertFalse("Malformed cross-variant restore must fail closed", MigrationEngine.performFullRestore(contextForPackage("com.atrainingtracker"), malformedArchive))
        assertEquals(sentinelLive, liveTargetFile.readText())

        // Fail-closed IOException when stale canonical entry cannot be deleted
        val stuckDir = tempFolder.newFolder("unremovable_stale")
        File(stuckDir, "com.atrainingtracker_preferences.xml").writeText("<map><string name=\"k\">v</string></map>")
        val blockingDir = File(stuckDir, "com.atrainingtracker.debug_preferences.xml").apply { mkdirs() }
        File(blockingDir, "child.txt").writeText("blocks delete")
        assertTrue(
            "Unremovable stale canonical entry must throw IOException",
            runCatching { MigrationEngine.remapCrossVariantDefaultPreferences(stuckDir, "com.atrainingtracker") }.exceptionOrNull() is IOException
        )

        // Symlink source preference file is ignored rather than followed
        val symDir = tempFolder.newFolder("symlink_pref")
        val outsideSecret = tempFolder.newFile("outside_secret.xml").apply { writeText("<map><string name=\"s\">secret</string></map>") }
        Files.createSymbolicLink(File(symDir, "com.atrainingtracker.debug_preferences.xml").toPath(), outsideSecret.toPath())
        MigrationEngine.remapCrossVariantDefaultPreferences(symDir, "com.atrainingtracker")
        assertFalse(File(symDir, "com.atrainingtracker_preferences.xml").exists())
        assertTrue(outsideSecret.exists())
    }
}
