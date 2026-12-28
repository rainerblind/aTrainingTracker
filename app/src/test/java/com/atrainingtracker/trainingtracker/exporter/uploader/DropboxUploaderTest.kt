/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.exporter.uploader

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dropbox.core.DbxException
import com.dropbox.core.NetworkIOException
import com.dropbox.core.RetryException
import com.dropbox.core.ServerException
import com.dropbox.core.oauth.DbxCredential
import com.dropbox.core.oauth.DbxOAuthError
import com.dropbox.core.oauth.DbxOAuthException
import com.dropbox.core.v2.DbxClientV2
import com.dropbox.core.v2.files.DbxUserFilesRequests
import com.dropbox.core.v2.files.FileMetadata
import com.dropbox.core.v2.files.UploadBuilder
import com.dropbox.core.v2.files.WriteMode
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Unit tests verifying file existence validation, OAuth credential checking,
 * client initialization, upload dispatching, and error handling in [DropboxUploader]
 * (REQ-TST-001.4, TST-TST-001.4-6).
 */
class DropboxUploaderTest {

    private lateinit var tempDir: File
    private lateinit var mockContext: Context
    private lateinit var uploader: DropboxUploader

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.setDropboxLastSyncTimestamp(any()) } just runs
        every { TrainingApplication.storeDropboxCredential(any()) } just runs

        tempDir = Files.createTempDirectory("dropbox_uploader_test").toFile()
        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns tempDir

        uploader = DropboxUploader(mockContext)
    }

    @After
    fun tearDown() {
        unmockkAll()
        tempDir.deleteRecursively()
    }

    private fun createLocalFile(relativePath: String, content: String): File {
        val file = File(tempDir, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
        return file
    }

    @Test
    fun testDoExport_missingLocalFile_returnsError() {
        // Given: ExportInfo referencing a non-existent file in filesDir
        val exportInfo = ExportInfo("missing_file", FileFormat.CSV, ExportType.DROPBOX)

        // When: doExport runs
        val result = uploader.doExport(exportInfo)

        // Then:
        assertFalse("Export must fail when file does not exist", result.success())
        assertTrue("Error message must mention missing file", result.answer().contains("Dropbox file does not exist"))
    }

    @Test
    fun testDoExport_nullCredential_returnsError() {
        // Given: Local file exists, but Dropbox credential is null
        val exportInfo = ExportInfo("workout_test", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "sample data")

        every { TrainingApplication.readDropboxCredential() } returns null

        // When: doExport runs
        val result = uploader.doExport(exportInfo)

        // Then:
        assertFalse("Export must fail when credential is null", result.success())
        assertTrue("Error message must indicate null credential", result.answer().contains("Dropbox credential is null"))
    }

    @Test
    fun testDoExport_successfulUpload() {
        // Given: Local file exists and valid credential returned
        val exportInfo = ExportInfo("workout_success", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "TIME_TOTAL,SPEED\n1,5.0\n")

        val mockCredential = mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.readDropboxCredential() } returns mockCredential

        mockkConstructor(DbxClientV2::class)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        val mockUploadBuilder = mockk<UploadBuilder>(relaxed = true)
        val mockMetadata = mockk<FileMetadata>(relaxed = true)

        every { anyConstructed<DbxClientV2>().files() } returns mockFiles
        every { mockFiles.uploadBuilder("/" + exportInfo.shortPath) } returns mockUploadBuilder
        every { mockUploadBuilder.withMode(WriteMode.OVERWRITE) } returns mockUploadBuilder
        every { mockUploadBuilder.uploadAndFinish(any<InputStream>()) } returns mockMetadata

        // When: doExport runs
        val result = uploader.doExport(exportInfo)

        // Then:
        assertTrue("Export must succeed on clean upload", result.success())
        assertTrue("Success message must confirm upload", result.answer().contains("successfully uploaded"))
    }

    @Test
    fun testDoExport_dbxException_returnsError() {
        // Given: Local file and credential exist, but Dropbox client throws DbxException
        val exportInfo = ExportInfo("workout_error_dbx", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "sample content")

        val mockCredential = mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.readDropboxCredential() } returns mockCredential

        mockkConstructor(DbxClientV2::class)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        val mockUploadBuilder = mockk<UploadBuilder>(relaxed = true)

        every { anyConstructed<DbxClientV2>().files() } returns mockFiles
        every { mockFiles.uploadBuilder(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.withMode(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.uploadAndFinish(any<InputStream>()) } throws NetworkIOException(IOException("Connection reset"))

        // When: doExport runs
        val result = uploader.doExport(exportInfo)

        // Then:
        assertFalse("Export must fail when DbxException is thrown", result.success())
        assertTrue("Message must mention DropboxException", result.answer().contains("DropboxException"))
        assertTrue("Transient NetworkIOException should set shallRetry = true", result.shallRetry())
    }

    @Test
    fun testDoExport_retryException_returnsShallRetryTrue() {
        val exportInfo = ExportInfo("workout_retry", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "sample content")

        val mockCredential = mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.readDropboxCredential() } returns mockCredential

        mockkConstructor(DbxClientV2::class)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        val mockUploadBuilder = mockk<UploadBuilder>(relaxed = true)

        every { anyConstructed<DbxClientV2>().files() } returns mockFiles
        every { mockFiles.uploadBuilder(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.withMode(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.uploadAndFinish(any<InputStream>()) } throws RetryException("req_1", "Backoff required")

        val result = uploader.doExport(exportInfo)

        assertFalse(result.success())
        assertTrue("Transient RetryException should set shallRetry = true", result.shallRetry())
    }

    @Test
    fun testDoExport_serverException_returnsShallRetryTrue() {
        val exportInfo = ExportInfo("workout_server_err", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "sample content")

        val mockCredential = mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.readDropboxCredential() } returns mockCredential

        mockkConstructor(DbxClientV2::class)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        val mockUploadBuilder = mockk<UploadBuilder>(relaxed = true)

        every { anyConstructed<DbxClientV2>().files() } returns mockFiles
        every { mockFiles.uploadBuilder(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.withMode(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.uploadAndFinish(any<InputStream>()) } throws ServerException("req_2", "Internal 500 error")

        val result = uploader.doExport(exportInfo)

        assertFalse(result.success())
        assertTrue("Transient ServerException should set shallRetry = true", result.shallRetry())
    }

    @Test
    fun testDoExport_genericDbxException_returnsShallRetryFalse() {
        val exportInfo = ExportInfo("workout_generic_dbx", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "sample content")

        val mockCredential = mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.readDropboxCredential() } returns mockCredential

        mockkConstructor(DbxClientV2::class)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        val mockUploadBuilder = mockk<UploadBuilder>(relaxed = true)

        every { anyConstructed<DbxClientV2>().files() } returns mockFiles
        every { mockFiles.uploadBuilder(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.withMode(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.uploadAndFinish(any<InputStream>()) } throws DbxException("Invalid request format")

        val result = uploader.doExport(exportInfo)

        assertFalse(result.success())
        assertFalse("Generic non-transient DbxException should set shallRetry = false", result.shallRetry())
    }

    @Test
    fun testDoExport_ioException_returnsError() {
        // Given: Local file and credential exist, but stream upload throws IOException
        val exportInfo = ExportInfo("workout_error_io", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "sample content")

        val mockCredential = mockk<DbxCredential>(relaxed = true)
        every { TrainingApplication.readDropboxCredential() } returns mockCredential

        mockkConstructor(DbxClientV2::class)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        val mockUploadBuilder = mockk<UploadBuilder>(relaxed = true)

        every { anyConstructed<DbxClientV2>().files() } returns mockFiles
        every { mockFiles.uploadBuilder(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.withMode(any()) } returns mockUploadBuilder
        every { mockUploadBuilder.uploadAndFinish(any<InputStream>()) } throws IOException("Disk read error")

        // When: doExport runs
        val result = uploader.doExport(exportInfo)

        // Then:
        assertFalse("Export must fail when IOException is thrown", result.success())
        assertTrue("Message must mention IOException", result.answer().contains("IOException"))
        assertTrue("IOException should set shallRetry = true", result.shallRetry())
    }

    @Test
    @Tst("TST-EXP-058.1")
    fun testConcurrentDoExport_serializesRefreshOnceAndReusesRefreshedToken() {
        val workerCount = 6
        val expiredCredential = DbxCredential(
            "expired_access_token",
            System.currentTimeMillis() - 60_000L,
            "valid_refresh_token",
            "test_app_key"
        )
        val futureExpiry = System.currentTimeMillis() + 4 * 3_600_000L
        val storedCredential = AtomicReference(expiredCredential)
        val refreshCount = AtomicInteger(0)
        val storeCount = AtomicInteger(0)
        val tokensUsedByUploads = CopyOnWriteArrayList<String>()

        every { TrainingApplication.readDropboxCredential() } answers { storedCredential.get() }
        every { TrainingApplication.storeDropboxCredential(any()) } answers {
            storedCredential.set(firstArg())
            storeCount.incrementAndGet()
        }

        val readyLatch = CountDownLatch(workerCount)
        val startBarrier = CountDownLatch(1)
        val uploadOverlapBarrier = CountDownLatch(workerCount)
        val workerThreads = CopyOnWriteArrayList<Thread>()

        val executor = Executors.newFixedThreadPool(workerCount)
        try {
            val futures = (1..workerCount).map { idx ->
                val exportInfo = ExportInfo("concurrent_workout_$idx", FileFormat.CSV, ExportType.DROPBOX)
                createLocalFile(exportInfo.shortPath, "TIME,SPEED\n$idx,5.0\n")

                executor.submit(Callable {
                    val workerUploader = object : DropboxUploader(mockContext) {
                        override fun refreshCredential(credential: DbxCredential): DbxCredential {
                            val invocation = refreshCount.incrementAndGet()
                            val current = Thread.currentThread()
                            val deadline = System.currentTimeMillis() + 5_000L
                            while (
                                (workerThreads.size < workerCount ||
                                    workerThreads.any { it !== current && it.state != Thread.State.BLOCKED }) &&
                                System.currentTimeMillis() < deadline
                            ) {
                                Thread.onSpinWait()
                            }
                            assertTrue(
                                "All peer workers must block on TOKEN_REFRESH_LOCK while refresh is in flight",
                                workerThreads.size == workerCount &&
                                    workerThreads.filter { it !== current }.all { it.state == Thread.State.BLOCKED }
                            )
                            return DbxCredential(
                                "fresh_access_token_$invocation",
                                futureExpiry,
                                credential.refreshToken,
                                credential.appKey
                            )
                        }

                        override fun createDbxClient(credential: DbxCredential): DbxClientV2 {
                            tokensUsedByUploads.add(credential.accessToken)
                            val mockClient = mockk<DbxClientV2>(relaxed = true)
                            val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
                            val mockBuilder = mockk<UploadBuilder>(relaxed = true)
                            every { mockClient.files() } returns mockFiles
                            every { mockFiles.uploadBuilder(any()) } returns mockBuilder
                            every { mockBuilder.withMode(WriteMode.OVERWRITE) } returns mockBuilder
                            every { mockBuilder.uploadAndFinish(any<InputStream>()) } answers {
                                // Proves TOKEN_REFRESH_LOCK is released before upload I/O begins.
                                uploadOverlapBarrier.countDown()
                                assertTrue(
                                    "All 6 uploads must run concurrently outside refresh lock",
                                    uploadOverlapBarrier.await(5, TimeUnit.SECONDS)
                                )
                                mockk<FileMetadata>(relaxed = true)
                            }
                            return mockClient
                        }
                    }

                    workerThreads.add(Thread.currentThread())
                    readyLatch.countDown()
                    assertTrue(startBarrier.await(5, TimeUnit.SECONDS))
                    workerUploader.doExport(exportInfo)
                })
            }

            assertTrue(readyLatch.await(5, TimeUnit.SECONDS))
            startBarrier.countDown()

            val results = futures.map { it.get(10, TimeUnit.SECONDS) }
            assertEquals(workerCount, results.size)
            results.forEach { res ->
                assertTrue("Expected concurrent upload success, got: ${res.answer()}", res.success())
            }
            assertEquals("OAuth token refresh must run strictly once across 6 concurrent workers", 1, refreshCount.get())
            assertEquals("Refreshed credential must be persisted strictly once", 1, storeCount.get())
            assertEquals("fresh_access_token_1", storedCredential.get().accessToken)
            assertEquals(workerCount, tokensUsedByUploads.size)
            assertTrue(
                "All 6 workers must reuse the refreshed access token",
                tokensUsedByUploads.all { it == "fresh_access_token_1" }
            )
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    @Tst("TST-EXP-058.2")
    fun testDoExport_proactiveAndLazyRefreshPersistenceAndMonotonicGuards() {
        val futureExpiry = System.currentTimeMillis() + 4 * 3_600_000L
        val newerExpiry = futureExpiry + 3_600_000L

        // 1. Proactive refresh persists updated credential and passes it to createDbxClient.
        val exportInfo1 = ExportInfo("workout_proactive_persist", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo1.shortPath, "csv")
        val expiredCred = DbxCredential("old_tok", System.currentTimeMillis() - 10_000L, "ref_tok", "app_key")
        val backingStore = AtomicReference<DbxCredential?>(expiredCred)
        val persistedTokens = mutableListOf<String>()

        every { TrainingApplication.readDropboxCredential() } answers { backingStore.get() }
        every { TrainingApplication.storeDropboxCredential(any()) } answers {
            val saved = firstArg<DbxCredential>()
            backingStore.set(saved)
            persistedTokens.add(saved.accessToken)
        }

        val clientTokens = mutableListOf<String>()
        val proactiveUploader = object : DropboxUploader(mockContext) {
            override fun refreshCredential(credential: DbxCredential): DbxCredential {
                return DbxCredential("proactive_new_tok", futureExpiry, credential.refreshToken, credential.appKey)
            }

            override fun createDbxClient(credential: DbxCredential): DbxClientV2 {
                clientTokens.add(credential.accessToken)
                return createSuccessfulMockClient()
            }
        }

        val res1 = proactiveUploader.doExport(exportInfo1)
        assertTrue(res1.success())
        assertEquals(listOf("proactive_new_tok"), persistedTokens)
        assertEquals(listOf("proactive_new_tok"), clientTokens)

        // 2. Subsequent export with already-fresh credential does NOT refresh or re-store.
        persistedTokens.clear()
        val exportInfo2 = ExportInfo("workout_fresh_skip_store", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo2.shortPath, "csv")
        val res2 = proactiveUploader.doExport(exportInfo2)
        assertTrue(res2.success())
        assertTrue("Fresh token must not trigger redundant credential writes", persistedTokens.isEmpty())

        // 3. Lazy SDK refresh during upload persists updated token in finally.
        val exportInfo3 = ExportInfo("workout_lazy_refresh", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo3.shortPath, "csv")
        val currentToken = AtomicReference("initial_tok")
        val currentExpiry = AtomicReference(futureExpiry)
        val lazyCred = mockk<DbxCredential>(relaxed = true)
        every { lazyCred.accessToken } answers { currentToken.get() }
        every { lazyCred.expiresAt } answers { currentExpiry.get() }
        every { lazyCred.refreshToken } returns "ref_tok"
        every { lazyCred.aboutToExpire() } returns false
        backingStore.set(DbxCredential("initial_tok", futureExpiry, "ref_tok", "app_key"))

        every { TrainingApplication.readDropboxCredential() } returnsMany listOf(
            lazyCred,
            DbxCredential("initial_tok", futureExpiry, "ref_tok", "app_key")
        )
        val lazyUploader = object : DropboxUploader(mockContext) {
            override fun createDbxClient(credential: DbxCredential): DbxClientV2 {
                val mockClient = mockk<DbxClientV2>(relaxed = true)
                val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
                val mockBuilder = mockk<UploadBuilder>(relaxed = true)
                every { mockClient.files() } returns mockFiles
                every { mockFiles.uploadBuilder(any()) } returns mockBuilder
                every { mockBuilder.withMode(WriteMode.OVERWRITE) } returns mockBuilder
                every { mockBuilder.uploadAndFinish(any<InputStream>()) } answers {
                    // Simulate DbxClientV2 refreshing the credential lazily on 401.
                    currentToken.set("lazy_refreshed_tok")
                    currentExpiry.set(newerExpiry)
                    mockk<FileMetadata>(relaxed = true)
                }
                return mockClient
            }
        }
        val res3 = lazyUploader.doExport(exportInfo3)
        assertTrue(res3.success())
        assertEquals(listOf("lazy_refreshed_tok"), persistedTokens)

        // 4. Disconnected account (read returns null in finally) must NOT resurrect credential.
        persistedTokens.clear()
        currentToken.set("initial_tok_4")
        currentExpiry.set(futureExpiry)
        every { TrainingApplication.readDropboxCredential() } returnsMany listOf(lazyCred, null)
        val res4 = lazyUploader.doExport(exportInfo3)
        assertTrue(res4.success())
        assertTrue("Disconnected account must not have credential resurrected", persistedTokens.isEmpty())

        // 5. Even newer stored credential must NOT be overwritten by older lazy-refreshed token.
        persistedTokens.clear()
        currentToken.set("initial_tok_5")
        currentExpiry.set(futureExpiry)
        val muchNewerStored = DbxCredential("even_newer_tok", newerExpiry + 10_000L, "ref_tok", "app_key")
        every { TrainingApplication.readDropboxCredential() } returnsMany listOf(lazyCred, muchNewerStored)
        val res5 = lazyUploader.doExport(exportInfo3)
        assertTrue(res5.success())
        assertTrue("Older token must not overwrite newer persisted credential", persistedTokens.isEmpty())
    }

    @Test
    @Tst("TST-EXP-058.2")
    fun testDoExport_disconnectMidProactiveRefresh_abortsWithoutPersistingOrUploading() {
        val exportInfo = ExportInfo("workout_disconnect_mid_refresh", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "csv")

        val futureExpiry = System.currentTimeMillis() + 4 * 3_600_000L
        val expiredCred = DbxCredential("acct_a_old", System.currentTimeMillis() - 60_000L, "ref_A", "app_key")
        val backingStore = AtomicReference<DbxCredential?>(expiredCred)
        val persistedTokens = mutableListOf<String>()
        var clientCreated = false

        every { TrainingApplication.readDropboxCredential() } answers { backingStore.get() }
        every { TrainingApplication.storeDropboxCredential(any()) } answers {
            val saved = firstArg<DbxCredential>()
            backingStore.set(saved)
            persistedTokens.add(saved.accessToken)
        }

        val uploaderUnderTest = object : DropboxUploader(mockContext) {
            override fun refreshCredential(credential: DbxCredential): DbxCredential {
                // Simulate DropboxSettingsDialog.deleteDropboxCredential() concurrently while refresh runs.
                backingStore.set(null)
                return DbxCredential("acct_a_refreshed", futureExpiry, credential.refreshToken, credential.appKey)
            }

            override fun createDbxClient(credential: DbxCredential): DbxClientV2 {
                clientCreated = true
                return createSuccessfulMockClient()
            }
        }

        val result = uploaderUnderTest.doExport(exportInfo)
        assertFalse("Disconnected mid-refresh must abort export", result.success())
        assertFalse("Disconnected mid-refresh must not retry", result.shallRetry())
        assertTrue(result.answer().contains("Dropbox credential is null"))
        assertTrue("Must not resurrect disconnected credential", persistedTokens.isEmpty())
        assertEquals(null, backingStore.get())
        assertFalse("Must not upload to disconnected account", clientCreated)
    }

    @Test
    @Tst("TST-EXP-058.2")
    fun testDoExport_accountSwitchMidRefresh_andNullExpiryGuards() {
        val exportInfo = ExportInfo("workout_acct_switch", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "csv")

        val baseExpiry = System.currentTimeMillis() + 3_600_000L
        val accountANewerExpiry = baseExpiry + 7_200_000L
        val accountBCred = DbxCredential("acct_b_tok", baseExpiry, "ref_B", "app_key")
        val persistedTokens = mutableListOf<String>()

        // 1. Account switch A -> B mid-proactive-refresh must NOT overwrite Account B or upload with Account A.
        val backingStore = AtomicReference<DbxCredential?>(
            DbxCredential("acct_a_expired", System.currentTimeMillis() - 60_000L, "ref_A", "app_key")
        )
        var proactiveClientCreated = false
        every { TrainingApplication.readDropboxCredential() } answers { backingStore.get() }
        every { TrainingApplication.storeDropboxCredential(any()) } answers {
            val saved = firstArg<DbxCredential>()
            backingStore.set(saved)
            persistedTokens.add(saved.accessToken)
        }

        val proactiveSwitchUploader = object : DropboxUploader(mockContext) {
            override fun refreshCredential(credential: DbxCredential): DbxCredential {
                // User re-links to Account B (even with an earlier expiresAt than Account A's refreshed token).
                backingStore.set(accountBCred)
                return DbxCredential("acct_a_refreshed", accountANewerExpiry, "ref_A", "app_key")
            }

            override fun createDbxClient(credential: DbxCredential): DbxClientV2 {
                proactiveClientCreated = true
                return createSuccessfulMockClient()
            }
        }

        val proactiveRes = proactiveSwitchUploader.doExport(exportInfo)
        assertFalse("Account switch mid-proactive-refresh must abort stale account upload", proactiveRes.success())
        assertFalse(proactiveRes.shallRetry())
        assertTrue("Account A must not overwrite Account B", persistedTokens.isEmpty())
        assertEquals("acct_b_tok", backingStore.get()?.accessToken)
        assertEquals("ref_B", backingStore.get()?.refreshToken)
        assertFalse("Must not upload using Account A after switch to Account B", proactiveClientCreated)

        // 2. Account switch A -> B mid-lazy-refresh during upload must NOT overwrite Account B in finally.
        val lazyToken = AtomicReference("acct_a_initial")
        val lazyExpiry = AtomicReference(baseExpiry)
        val lazyAccountACred = mockk<DbxCredential>(relaxed = true)
        every { lazyAccountACred.accessToken } answers { lazyToken.get() }
        every { lazyAccountACred.expiresAt } answers { lazyExpiry.get() }
        every { lazyAccountACred.refreshToken } returns "ref_A"
        every { lazyAccountACred.aboutToExpire() } returns false

        every { TrainingApplication.readDropboxCredential() } returnsMany listOf(
            lazyAccountACred,
            accountBCred
        )
        val lazySwitchUploader = object : DropboxUploader(mockContext) {
            override fun createDbxClient(credential: DbxCredential): DbxClientV2 {
                val mockClient = mockk<DbxClientV2>(relaxed = true)
                val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
                val mockBuilder = mockk<UploadBuilder>(relaxed = true)
                every { mockClient.files() } returns mockFiles
                every { mockFiles.uploadBuilder(any()) } returns mockBuilder
                every { mockBuilder.withMode(WriteMode.OVERWRITE) } returns mockBuilder
                every { mockBuilder.uploadAndFinish(any<InputStream>()) } answers {
                    lazyToken.set("acct_a_lazy_newer")
                    lazyExpiry.set(accountANewerExpiry)
                    mockk<FileMetadata>(relaxed = true)
                }
                return mockClient
            }
        }
        val lazyRes = lazySwitchUploader.doExport(exportInfo)
        assertTrue(lazyRes.success())
        assertTrue("Account A lazy refresh must not overwrite Account B", persistedTokens.isEmpty())

        // 3. Direct shouldPersistOver() null-expiry and refresh-token identity guards.
        val nullExpCandidate = mockk<DbxCredential>(relaxed = true)
        every { nullExpCandidate.accessToken } returns "candidate_tok"
        every { nullExpCandidate.expiresAt } returns null
        every { nullExpCandidate.refreshToken } returns "ref_A"

        val trackedCurrent = DbxCredential("current_tok", baseExpiry, "ref_A", "app_key")
        assertFalse(
            "Null candidate expiresAt must never overwrite non-null current expiresAt",
            DropboxUploader.shouldPersistOver(nullExpCandidate, trackedCurrent)
        )

        val nullExpCurrent = mockk<DbxCredential>(relaxed = true)
        every { nullExpCurrent.accessToken } returns "other_tok"
        every { nullExpCurrent.expiresAt } returns null
        every { nullExpCurrent.refreshToken } returns "ref_A"
        assertFalse(
            "Null candidate expiresAt must return false",
            DropboxUploader.shouldPersistOver(nullExpCandidate, nullExpCurrent)
        )

        val newerSameAcct = DbxCredential("newer_tok", accountANewerExpiry, "ref_A", "app_key")
        assertTrue(
            "Newer expiresAt for same refreshToken must persist",
            DropboxUploader.shouldPersistOver(newerSameAcct, trackedCurrent)
        )
        assertTrue(
            "Non-null expiresAt upgrading null current expiresAt for same refreshToken must persist",
            DropboxUploader.shouldPersistOver(newerSameAcct, nullExpCurrent)
        )
        assertFalse(
            "Different refreshToken must never overwrite even with newer expiresAt",
            DropboxUploader.shouldPersistOver(newerSameAcct, accountBCred)
        )
        assertFalse(
            "Null current (disconnected) must return false",
            DropboxUploader.shouldPersistOver(newerSameAcct, null)
        )
    }

    @Test
    @Tst("TST-EXP-058.3")
    fun testDoExport_dbxOAuthException_classifiesTransientVsPermanent() {
        val exportInfo = ExportInfo("workout_oauth_classify", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "csv")

        val expiredCred = DbxCredential("old_tok", System.currentTimeMillis() - 60_000L, "ref_tok", "app_key")
        every { TrainingApplication.readDropboxCredential() } returns expiredCred

        // 1. Transient unknown OAuth error during proactive refresh -> shallRetry = true
        val transientRefreshUploader = object : DropboxUploader(mockContext) {
            override fun refreshCredential(credential: DbxCredential): DbxCredential {
                throw DbxOAuthException("req_transient_1", DbxOAuthError(DbxOAuthError.UNKNOWN, null))
            }
        }
        val transientRefreshRes = transientRefreshUploader.doExport(exportInfo)
        assertFalse(transientRefreshRes.success())
        assertTrue("Transient DbxOAuthException during refresh must retry", transientRefreshRes.shallRetry())

        // 2. Permanent invalid_grant during proactive refresh -> shallRetry = false
        val revokedRefreshUploader = object : DropboxUploader(mockContext) {
            override fun refreshCredential(credential: DbxCredential): DbxCredential {
                throw DbxOAuthException("req_revoked_1", DbxOAuthError(DbxOAuthError.INVALID_GRANT, null))
            }
        }
        val revokedRefreshRes = revokedRefreshUploader.doExport(exportInfo)
        assertFalse(revokedRefreshRes.success())
        assertFalse("Permanent invalid_grant must fail fast without retry", revokedRefreshRes.shallRetry())

        // 3. Transient OAuth error during upload -> shallRetry = true
        val freshCred = DbxCredential("fresh_tok", System.currentTimeMillis() + 3_600_000L, "ref_tok", "app_key")
        every { TrainingApplication.readDropboxCredential() } returns freshCred
        val transientUploadUploader = uploaderThrowingOnUpload(
            DbxOAuthException("req_temp_2", DbxOAuthError("temporarily_unavailable", "Please retry later"))
        )
        val transientUploadRes = transientUploadUploader.doExport(exportInfo)
        assertFalse(transientUploadRes.success())
        assertTrue("Transient OAuth error during upload must retry", transientUploadRes.shallRetry())

        // 4. Permanent invalid_grant with description during upload -> shallRetry = false
        val revokedUploadUploader = uploaderThrowingOnUpload(
            DbxOAuthException("req_revoked_2", DbxOAuthError(DbxOAuthError.INVALID_GRANT, "refresh token is invalid or revoked"))
        )
        val revokedUploadRes = revokedUploadUploader.doExport(exportInfo)
        assertFalse(revokedUploadRes.success())
        assertFalse("Permanent invalid_grant during upload must fail fast", revokedUploadRes.shallRetry())

        // 5. Permanent unsupported_grant_type -> shallRetry = false
        val unsupportedGrantUploader = uploaderThrowingOnUpload(
            DbxOAuthException("req_unsup", DbxOAuthError(DbxOAuthError.UNSUPPORTED_GRANT_TYPE, null))
        )
        val unsupportedRes = unsupportedGrantUploader.doExport(exportInfo)
        assertFalse(unsupportedRes.success())
        assertFalse("unsupported_grant_type must fail fast", unsupportedRes.shallRetry())

        // 6. Permanent invalid_request with missing refresh token -> shallRetry = false
        val legacyNoRefreshCred = DbxCredential("legacy_access_only")
        every { TrainingApplication.readDropboxCredential() } returns legacyNoRefreshCred
        val noRefreshUploader = uploaderThrowingOnUpload(
            DbxOAuthException(null, DbxOAuthError(DbxOAuthError.INVALID_REQUEST, "Cannot refresh becasue there is no refresh token"))
        )
        val noRefreshRes = noRefreshUploader.doExport(exportInfo)
        assertFalse(noRefreshRes.success())
        assertFalse("Missing refresh token invalid_request must fail fast", noRefreshRes.shallRetry())

        val noRefreshNullDescUploader = uploaderThrowingOnUpload(
            DbxOAuthException("req_norefresh", DbxOAuthError(DbxOAuthError.INVALID_REQUEST, null))
        )
        val noRefreshNullDescRes = noRefreshNullDescUploader.doExport(exportInfo)
        assertFalse(noRefreshNullDescRes.success())
        assertFalse("invalid_request without refresh token must fail fast", noRefreshNullDescRes.shallRetry())
    }

    @Test
    @Tst("TST-EXP-058.4")
    fun testDoExport_nullMessageExceptions_formatNonNullDiagnosticMessages() {
        val exportInfo = ExportInfo("workout_diag_msg", FileFormat.CSV, ExportType.DROPBOX)
        createLocalFile(exportInfo.shortPath, "csv")
        val freshCred = DbxCredential("fresh_tok", System.currentTimeMillis() + 3_600_000L, "ref_tok", "app_key")
        every { TrainingApplication.readDropboxCredential() } returns freshCred

        // 1. DbxOAuthException with null error_description (e.message == null) -> never "DropboxException: null"
        val nullDescTransient = DbxOAuthException("req_null_1", DbxOAuthError(DbxOAuthError.UNKNOWN, null))
        val res1 = uploaderThrowingOnUpload(nullDescTransient).doExport(exportInfo)
        assertNotNull(res1.answer())
        assertFalse("Must never emit 'DropboxException: null'", res1.answer().contains("DropboxException: null"))
        assertTrue("Must include DbxOAuthException class name", res1.answer().contains("DbxOAuthException"))
        assertTrue("Must include OAuth error code", res1.answer().contains("error=unknown"))
        assertTrue("Must include requestId", res1.answer().contains("requestId=req_null_1"))

        // 2. Permanent invalid_grant with null description -> actionable reconnect diagnostic
        val nullDescRevoked = DbxOAuthException(null, DbxOAuthError(DbxOAuthError.INVALID_GRANT, null))
        val res2 = uploaderThrowingOnUpload(nullDescRevoked).doExport(exportInfo)
        assertNotNull(res2.answer())
        assertFalse(res2.answer().contains("DropboxException: null"))
        assertTrue(res2.answer().contains("DbxOAuthException"))
        assertTrue(res2.answer().contains("error=invalid_grant"))
        assertTrue("Must give actionable reconnect guidance", res2.answer().contains("reconnect Dropbox"))

        // 3. Generic DbxException with null message
        val genericNullMsg = DropboxUploader.formatDbxErrorMessage(DbxException(null as String?))
        assertFalse(genericNullMsg.contains("DropboxException: null"))
        assertTrue(genericNullMsg.startsWith("DropboxException:"))
        assertTrue(genericNullMsg.contains("request failed"))

        // 4. IOException with null message
        val ioNullMsg = DropboxUploader.formatIoErrorMessage(IOException(null as String?))
        assertFalse(ioNullMsg.contains("IOException: null"))
        assertTrue(ioNullMsg.startsWith("IOException"))
        assertTrue(ioNullMsg.contains("I/O failure"))
    }

    private fun createSuccessfulMockClient(): DbxClientV2 {
        val mockClient = mockk<DbxClientV2>(relaxed = true)
        val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
        val mockBuilder = mockk<UploadBuilder>(relaxed = true)
        every { mockClient.files() } returns mockFiles
        every { mockFiles.uploadBuilder(any()) } returns mockBuilder
        every { mockBuilder.withMode(WriteMode.OVERWRITE) } returns mockBuilder
        every { mockBuilder.uploadAndFinish(any<InputStream>()) } returns mockk<FileMetadata>(relaxed = true)
        return mockClient
    }

    private fun uploaderThrowingOnUpload(ex: DbxException): DropboxUploader {
        return object : DropboxUploader(mockContext) {
            override fun createDbxClient(credential: DbxCredential): DbxClientV2 {
                val mockClient = mockk<DbxClientV2>(relaxed = true)
                val mockFiles = mockk<DbxUserFilesRequests>(relaxed = true)
                val mockBuilder = mockk<UploadBuilder>(relaxed = true)
                every { mockClient.files() } returns mockFiles
                every { mockFiles.uploadBuilder(any()) } returns mockBuilder
                every { mockBuilder.withMode(WriteMode.OVERWRITE) } returns mockBuilder
                every { mockBuilder.uploadAndFinish(any<InputStream>()) } throws ex
                return mockClient
            }
        }
    }
}
