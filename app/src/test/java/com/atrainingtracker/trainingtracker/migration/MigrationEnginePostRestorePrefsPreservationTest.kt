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
import android.content.IntentFilter
import android.content.SharedPreferences
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.provider.BaseColumns
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.climbs.LiveClimbsRepository
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies clobber-free pre-swap DOM XML sanitization, `*.xml.bak` handling, XXE/malformed XML
 * fail-closed guards, disk-only PeriodSummaries purge, and durable climbs backfill marker semantics
 * (`REQ-MIG-066.1`, `REQ-MIG-066.2`, `TST-MIG-066.1`, `TST-MIG-066.2`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MigrationEnginePostRestorePrefsPreservationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var originalAppRestarter: (Context) -> Unit
    private var restarterCalled = false

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalAppRestarter = MigrationEngine.appRestarter
        restarterCalled = false
        MigrationEngine.appRestarter = { restarterCalled = true }
        MigrationEngine.usableSpaceProvider = { Long.MAX_VALUE }
        MigrationEngine.directoryCopier = { src, dst -> src.copyRecursively(dst, overwrite = true) }
        DatabaseBackfillManager.clearClimbsBackfillAfterRestoreMarker(context)
        RestoreJournalManager.clearJournal(context)
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
    }

    @After
    fun tearDown() {
        MigrationEngine.appRestarter = originalAppRestarter
        MigrationEngine.usableSpaceProvider = { it.usableSpace }
        MigrationEngine.directoryCopier = { src, dst -> src.copyRecursively(dst, overwrite = true) }
        DatabaseBackfillManager.clearClimbsBackfillAfterRestoreMarker(context)
        RestoreJournalManager.clearJournal(context)
        ArchTaskExecutor.getInstance().setDelegate(null)
        Dispatchers.resetMain()
        WorkoutRepository.resetForTesting(null)
        ClimbsDatabaseManager.resetForTesting(null)
        ElevationCacheDatabaseManager.resetForTesting(null)
        LiveClimbsRepository.resetForTesting(null)
        AuthCredentialsStore.documentBuilderFactoryProvider = { DocumentBuilderFactory.newInstance() }
        unmockkAll()
    }

    private fun createValidWorkoutSummariesDb(name: String = "WorkoutSummaries.db"): File {
        val dbFile = tempFolder.newFile(name)
        val db = context.openOrCreateDatabase(dbFile.absolutePath, Context.MODE_PRIVATE, null)
        db.version = 1
        db.execSQL("CREATE TABLE IF NOT EXISTS workouts (_id INTEGER PRIMARY KEY);")
        db.close()
        return dbFile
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

    private fun dataDir(): File =
        context.applicationInfo?.dataDir?.let { File(it) } ?: context.filesDir.parentFile!!

    @Test
    @Tst("TST-MIG-066.1")
    fun performFullRestore_preservesRestoredOnDiskXmlWithoutInMemoryCacheClobber_andPurgesPeriodSummaries() {
        // Seed stale live SharedPreferences in memory before restore
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit()
            .putString("athlete_name", "OldDeviceUser")
            .putString("ftp_watts", "190")
            .putBoolean("stale_only_in_memory", true)
            .commit()

        val dbBytes = createValidWorkoutSummariesDb("ws_preserve.db").readBytes()
        val periodLegacyDbBytes = createValidWorkoutSummariesDb("PeriodSummaries.db").readBytes()
        val defaultPrefsFileName = "${context.packageName}_preferences.xml"
        val restoredXml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="athlete_name">RestoredRainer</string>
                <string name="ftp_watts">325</string>
                <string name="stravaToken">multi
            line
            secret</string>
                <boolean name="uploadToDropbox" value="true" />
                <boolean name="uploadToGoogleDrive" value="true" />
                <boolean name="${WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1}" value="true" />
            </map>
        """.trimIndent()

        val archive = buildArchive(
            entries = mapOf(
                "databases/WorkoutSummaries.db" to dbBytes,
                "databases/PeriodSummaries.db" to periodLegacyDbBytes,
                "shared_prefs/auth_credentials_prefs.xml" to "<map><string name=\"stravaToken\">secret</string></map>".toByteArray(),
                "shared_prefs/$defaultPrefsFileName" to restoredXml.toByteArray(),
                "shared_prefs/$defaultPrefsFileName.bak" to "<map><string name=\"stravaToken\">bak_secret</string></map>".toByteArray()
            ),
            archiveName = "clobber_free_restore.attbackup"
        )

        val success = MigrationEngine.performFullRestore(context, archive)
        assertTrue("Full restore should succeed", success)
        assertTrue("appRestarter must be invoked", restarterCalled)

        val restoredPrefsDir = File(dataDir(), "shared_prefs")
        assertFalse("auth_credentials_prefs.xml must be purged", File(restoredPrefsDir, "auth_credentials_prefs.xml").exists())
        assertFalse("Stale .xml.bak must be deleted to prevent resurrection", File(restoredPrefsDir, "$defaultPrefsFileName.bak").exists())

        val diskXml = File(restoredPrefsDir, defaultPrefsFileName).readText()
        assertTrue("Restored athlete_name must survive on disk", diskXml.contains("RestoredRainer"))
        assertTrue("Restored ftp_watts must survive on disk", diskXml.contains("325"))
        assertFalse("Stale live athlete_name must not overwrite restored disk XML", diskXml.contains("OldDeviceUser"))
        assertFalse("Stale live key must not overwrite restored disk XML", diskXml.contains("stale_only_in_memory"))
        assertFalse("Multiline stravaToken must be stripped", diskXml.contains("stravaToken"))
        assertFalse("Multiline secret value must be stripped", diskXml.contains("secret"))
        assertTrue("uploadToDropbox must be reset to false", diskXml.contains("name=\"uploadToDropbox\" value=\"false\""))
        assertTrue("uploadToGoogleDrive must be reset to false", diskXml.contains("name=\"uploadToGoogleDrive\" value=\"false\""))
        assertFalse("climbs_workout_backfill_v1 must be stripped when Climbs.db is absent", diskXml.contains(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1))

        val restoredDatabasesDir = File(dataDir(), "databases")
        assertFalse("Obsolete PeriodSummaries.db must be purged on disk before swap", File(restoredDatabasesDir, "PeriodSummaries.db").exists())
        assertTrue("Core WorkoutSummaries.db must be installed", File(restoredDatabasesDir, "WorkoutSummaries.db").exists())
        assertTrue("Durable climbs backfill marker must exist when Climbs.db was absent", DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore(context))
    }

    @Test
    @Tst("TST-MIG-066.1")
    fun sanitizeStagedPreferencesDirectory_promotesOrphanBak_preservesUnmodifiedBytes_andRejectsXxeAndMalformedXml() {
        val dir = tempFolder.newFolder("staging_prefs_unit")

        // 1. Orphan .xml.bak promoted and sanitized
        val orphanBak = File(dir, "orphan_prefs.xml.bak")
        orphanBak.writeText("<map><string name=\"stravaToken\">leak</string><string name=\"keep\">ok</string></map>")

        // 2. Unmodified XML stays byte-identical
        val unmodifiedContent = "<map><string name=\"athlete\">ExactMatch</string></map>"
        val unmodifiedXml = File(dir, "clean_prefs.xml")
        unmodifiedXml.writeText(unmodifiedContent)

        // 2b. Empty 0-byte XML (e.g. captured mid-SharedPreferencesImpl write) is safely purged without aborting restore
        val emptyXml = File(dir, "empty_transient_prefs.xml")
        emptyXml.writeBytes(ByteArray(0))

        AuthCredentialsStore.sanitizeStagedPreferencesDirectory(dir)

        assertFalse("Empty 0-byte staged XML should be purged cleanly", emptyXml.exists())
        assertFalse("Orphan .xml.bak must be deleted after promotion", orphanBak.exists())
        val promotedXml = File(dir, "orphan_prefs.xml")
        assertTrue("Promoted .xml must exist", promotedXml.exists())
        val promotedContent = promotedXml.readText()
        assertFalse("Promoted .xml must have stravaToken stripped", promotedContent.contains("stravaToken"))
        assertTrue("Promoted .xml must retain regular key", promotedContent.contains("ExactMatch").not() && promotedContent.contains("ok"))
        assertEquals("Unmodified XML must remain byte-for-byte identical", unmodifiedContent, unmodifiedXml.readText())

        // 3. XXE <!DOCTYPE> rejected with SecurityException
        val xxeDir = tempFolder.newFolder("staging_prefs_xxe")
        File(xxeDir, "evil.xml").writeText(
            "<?xml version=\"1.0\"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><map><string name=\"a\">&xxe;</string></map>"
        )
        var xxeCaught = false
        try {
            AuthCredentialsStore.sanitizeStagedPreferencesDirectory(xxeDir)
        } catch (_: SecurityException) {
            xxeCaught = true
        }
        assertTrue("XXE DOCTYPE/ENTITY XML must throw SecurityException", xxeCaught)

        // 4. Malformed XML rejected with IOException
        val badDir = tempFolder.newFolder("staging_prefs_bad")
        File(badDir, "broken.xml").writeText("<map><string name=\"unclosed\">broken")
        var ioCaught = false
        try {
            AuthCredentialsStore.sanitizeStagedPreferencesDirectory(badDir)
        } catch (_: IOException) {
            ioCaught = true
        }
        assertTrue("Malformed XML must throw IOException", ioCaught)
    }

    @Test
    @Tst("TST-MIG-066.1")
    fun performFullRestore_whenArchiveContainsXxeXml_abortsPreSwapLeavingLivePrefsUntouched() {
        val livePrefsDir = File(dataDir(), "shared_prefs").apply { mkdirs() }
        val livePrefsFile = File(livePrefsDir, "${context.packageName}_preferences.xml")
        val originalLiveXml = "<map><string name=\"live_sentinel\">untouched</string></map>"
        livePrefsFile.writeText(originalLiveXml)

        val dbBytes = createValidWorkoutSummariesDb("ws_xxe.db").readBytes()
        val xxeXml = "<!DOCTYPE map [<!ENTITY x SYSTEM \"file:///etc/hosts\">]><map><string name=\"k\">&x;</string></map>"
        val archive = buildArchive(
            entries = mapOf(
                "databases/WorkoutSummaries.db" to dbBytes,
                "shared_prefs/${context.packageName}_preferences.xml" to xxeXml.toByteArray()
            ),
            archiveName = "xxe_restore.attbackup"
        )

        val success = MigrationEngine.performFullRestore(context, archive)
        assertFalse("Restore must fail closed when staged XML contains XXE", success)
        assertFalse("appRestarter must not be called on failed restore", restarterCalled)
        assertEquals("Live shared_prefs must remain untouched when XXE fails pre-swap", originalLiveXml, livePrefsFile.readText())
    }

    @Test
    @Tst("TST-MIG-066.2")
    fun workoutRepository_backfillHistoricalClimbs_honorsDurableMarker_andClearsStrictlyWhenNoFailure() = runBlocking {
        val testDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        val markerDir = tempFolder.newFolder("repo_files_dir")
        val mockApp = mockk<Application>(relaxed = true)
        every { mockApp.applicationContext } returns mockApp
        every { mockApp.filesDir } returns markerDir

        mockkConstructor(IntentFilter::class)
        every { anyConstructed<IntentFilter>().addAction(any()) } returns Unit
        mockkStatic(LocalBroadcastManager::class)
        every { LocalBroadcastManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        val mockPrefs = mockk<SharedPreferences>(relaxed = true)
        val mockEditor = mockk<SharedPreferences.Editor>(relaxed = true)
        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any<Context>()) } returns mockPrefs
        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putBoolean(any(), any()) } returns mockEditor
        // Pretend pref flag is ALREADY true (e.g., stale or restored true) while marker is pending!
        every { mockPrefs.getBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1, false) } returns true
        every { mockPrefs.getBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_CLEANUP_V2, false) } returns true
        every { mockPrefs.getBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3, false) } returns true

        val mockSummariesDb = mockk<WorkoutSummariesDatabaseManager>(relaxed = true)
        val mockSqliteDb = mockk<SQLiteDatabase>(relaxed = true)
        mockkStatic(WorkoutSummariesDatabaseManager::class)
        every { WorkoutSummariesDatabaseManager.getInstance(any()) } returns mockSummariesDb
        every { mockSummariesDb.database } returns mockSqliteDb
        every { mockSqliteDb.isOpen } returns true

        val mockSamplesDb = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        mockkStatic(WorkoutSamplesDatabaseManager::class)
        every { WorkoutSamplesDatabaseManager.getInstance(any()) } returns mockSamplesDb

        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        val mockElevationCache = mockk<ElevationCacheDatabaseManager>(relaxed = true)
        every { mockElevationCache.getElevation(any(), any(), any()) } returns null
        val mockLiveClimbsRepo = mockk<LiveClimbsRepository>(relaxed = true)
        ClimbsDatabaseManager.resetForTesting(mockClimbsDb)
        ElevationCacheDatabaseManager.resetForTesting(mockElevationCache)
        LiveClimbsRepository.resetForTesting(mockLiveClimbsRepo)

        val constructor = WorkoutRepository::class.java.getDeclaredConstructor(Application::class.java)
        constructor.isAccessible = true
        val repository = spyk(constructor.newInstance(mockApp))

        // Write durable marker before running backfill
        DatabaseBackfillManager.markClimbsBackfillRequiredAfterRestore(mockApp)
        assertTrue("Marker must be pending before backfill", DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore(mockApp))

        // Case A: Per-workout extraction throws -> marker MUST be retained and pref NOT marked complete
        val failingCursor = MatrixCursor(arrayOf(BaseColumns._ID)).apply { addRow(arrayOf(42L)) }
        every {
            mockSqliteDb.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                arrayOf(BaseColumns._ID),
                any(),
                null,
                null,
                null,
                "${BaseColumns._ID} ASC"
            )
        } returns failingCursor
        coEvery { repository.getWorkoutTrackPoints(42L, TrackType.BEST) } throws IllegalStateException("Simulated transient I/O error")

        repository.backfillHistoricalClimbs()
        assertTrue(
            "Marker must be retained when climb backfill encounters a failure",
            DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore(mockApp)
        )
        verify(exactly = 0) { mockEditor.putBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1, true) }

        // Case B: Subsequent retry succeeds -> marker MUST be cleared and pref set to true
        val okCursor = MatrixCursor(arrayOf(BaseColumns._ID)).apply { addRow(arrayOf(42L)) }
        every {
            mockSqliteDb.query(
                WorkoutSummariesDatabaseManager.WorkoutSummaries.TABLE,
                arrayOf(BaseColumns._ID),
                any(),
                null,
                null,
                null,
                "${BaseColumns._ID} ASC"
            )
        } returns okCursor
        val climbPoints = (0..20).map { i ->
            val dist = i * 50.0
            PathPoint(distance = dist, latLng = LatLng(47.5 + (i * 0.0005), 10.0), altitude = 200.0 + dist * 0.08)
        }
        coEvery { repository.getWorkoutTrackPoints(42L, TrackType.BEST) } returns climbPoints
        coEvery { mockClimbsDb.insertClimbsWithDeduplicationBatch(any(), thresholdMeters = 50.0f) } returns listOf(7L)
        coEvery { mockLiveClimbsRepo.refreshClimbs() } returns Unit

        val persisted = repository.backfillHistoricalClimbs()
        assertEquals("Retry should persist 1 climb even while pref was already true", 1, persisted)
        assertFalse(
            "Marker must be cleared strictly after failure-free completion",
            DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore(mockApp)
        )
        verify(exactly = 1) {
            mockEditor.putBoolean(WorkoutRepository.PREF_CLIMBS_WORKOUT_BACKFILL_V1, true)
            mockEditor.apply()
        }
        coVerify(atLeast = 1) { mockLiveClimbsRepo.refreshClimbs() }
    }

    @Test
    @Tst("TST-MIG-066.7")
    fun sanitizeStagedPreferencesDirectory_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection() {
        val xIncludeCalls = mutableListOf<Boolean>()
        val appliedFeatures = mutableListOf<Pair<String, Boolean>>()
        val delegateRef = arrayOfNulls<DocumentBuilderFactory>(1)
        var throwOnXInclude = true

        fun createSimulatedFactory(): DocumentBuilderFactory {
            val delegate = DocumentBuilderFactory.newInstance()
            delegateRef[0] = delegate
            return object : DocumentBuilderFactory() {
                override fun setNamespaceAware(awareness: Boolean) {
                    delegate.isNamespaceAware = awareness
                }
                override fun isNamespaceAware(): Boolean = delegate.isNamespaceAware
                override fun setExpandEntityReferences(expandEntityRef: Boolean) {
                    delegate.isExpandEntityReferences = expandEntityRef
                }
                override fun isExpandEntityReferences(): Boolean = delegate.isExpandEntityReferences
                override fun setXIncludeAware(state: Boolean) {
                    xIncludeCalls.add(state)
                    if (throwOnXInclude) {
                        throw UnsupportedOperationException(
                            "This parser does not support specification \"Unknown\" version \"0.0\""
                        )
                    }
                    delegate.isXIncludeAware = state
                }
                override fun isXIncludeAware(): Boolean = delegate.isXIncludeAware
                override fun newDocumentBuilder(): DocumentBuilder = delegate.newDocumentBuilder()
                override fun setAttribute(name: String, value: Any?) = delegate.setAttribute(name, value)
                override fun getAttribute(name: String): Any? = delegate.getAttribute(name)
                override fun setFeature(name: String, value: Boolean) {
                    appliedFeatures.add(name to value)
                    delegate.setFeature(name, value)
                }
                override fun getFeature(name: String): Boolean = delegate.getFeature(name)
            }
        }

        AuthCredentialsStore.documentBuilderFactoryProvider = { createSimulatedFactory() }
        try {
            // 1. Simulated Android libcore: setXIncludeAware(false) throws UnsupportedOperationException
            val dir = tempFolder.newFolder("libcore_staging_prefs")
            File(dir, AuthCredentialsStore.PREFS_FILE_NAME).writeText(
                "<map><string name=\"stravaToken\">secret</string></map>"
            )
            val prefsFile = File(dir, "com.atrainingtracker_preferences.xml")
            prefsFile.writeText(
                """
                <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <map>
                    <string name="athlete_name">Pixel10User</string>
                    <string name="stravaToken">legacy_secret</string>
                    <boolean name="uploadToDropbox" value="true" />
                    <boolean name="uploadToGoogleDrive" value="true" />
                </map>
                """.trimIndent()
            )

            AuthCredentialsStore.sanitizeStagedPreferencesDirectory(dir, resetGoogleDrive = true)

            assertFalse("auth_credentials_prefs.xml must be deleted", File(dir, AuthCredentialsStore.PREFS_FILE_NAME).exists())
            val sanitized = prefsFile.readText()
            assertTrue("Regular preference must survive libcore sanitization", sanitized.contains("Pixel10User"))
            assertFalse("Legacy credential must be stripped", sanitized.contains("stravaToken"))
            assertTrue("uploadToDropbox must be reset to false", sanitized.contains("name=\"uploadToDropbox\" value=\"false\""))
            assertTrue("uploadToGoogleDrive must be reset to false", sanitized.contains("name=\"uploadToGoogleDrive\" value=\"false\""))
            assertEquals("setXIncludeAware(false) must be attempted", listOf(false), xIncludeCalls)
            assertTrue(
                "All 4 XXE setFeature flags must still be applied after setXIncludeAware throws",
                appliedFeatures.containsAll(
                    listOf(
                        "http://apache.org/xml/features/disallow-doctype-decl" to true,
                        "http://xml.org/sax/features/external-general-entities" to false,
                        "http://xml.org/sax/features/external-parameter-entities" to false,
                        "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false
                    )
                )
            )

            // 2. XXE payload still fails closed with SecurityException even when setXIncludeAware throws
            val xxeDir = tempFolder.newFolder("libcore_staging_xxe")
            File(xxeDir, "evil.xml").writeText(
                "<?xml version=\"1.0\"?><!DOCTYPE map [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><map><string name=\"a\">&xxe;</string></map>"
            )
            var xxeCaught = false
            try {
                AuthCredentialsStore.sanitizeStagedPreferencesDirectory(xxeDir)
            } catch (_: SecurityException) {
                xxeCaught = true
            }
            assertTrue("XXE payload must still throw SecurityException under simulated libcore", xxeCaught)

            // 3. Supporting parser (Xerces) still receives isXIncludeAware = false
            xIncludeCalls.clear()
            throwOnXInclude = false
            val xercesDir = tempFolder.newFolder("xerces_staging_prefs")
            File(xercesDir, "clean.xml").writeText("<map><string name=\"k\">v</string></map>")
            AuthCredentialsStore.sanitizeStagedPreferencesDirectory(xercesDir)
            assertEquals("Supporting parser must receive setXIncludeAware(false)", listOf(false), xIncludeCalls)
            assertFalse("Delegate factory must have isXIncludeAware == false", delegateRef[0]!!.isXIncludeAware)
        } finally {
            AuthCredentialsStore.documentBuilderFactoryProvider = { DocumentBuilderFactory.newInstance() }
        }
    }
}
