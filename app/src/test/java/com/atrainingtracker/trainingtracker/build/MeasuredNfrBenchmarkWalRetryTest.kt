package com.atrainingtracker.trainingtracker.build

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseLockedException
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Dedicated sibling regression test for ATT-10493 (`TST-PRO-182.1`), keeping
 * [MeasuredNfrBenchmarkTest] strictly at its 11-method 1:1 `TST-NFR-*` contract (`ATT-9515 AC 4`).
 */
class MeasuredNfrBenchmarkWalRetryTest {

    @Test
    @Tst("TST-PRO-182.1")
    fun testWalPragmaRetry_recoversFromTransientSqliteBusy_tstPro182_1() {
        val mockDb = mockk<SQLiteDatabase>(relaxed = true)
        val okCursor = mockk<Cursor>(relaxed = true)
        every { okCursor.moveToFirst() } returns true
        every { mockDb.rawQuery("PRAGMA busy_timeout=5000", null) } returns okCursor
        var walAttempts = 0
        every { mockDb.rawQuery("PRAGMA journal_mode=WAL", null) } answers {
            walAttempts++
            if (walAttempts < 3) {
                throw SQLiteDatabaseLockedException(
                    "database is locked (code 5 SQLITE_BUSY): , while compiling: PRAGMA journal_mode"
                )
            }
            okCursor
        }

        MeasuredNfrBenchmarkTest().enableWalWithRetry(mockDb)
        assertEquals(3, walAttempts)
    }
}
