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

package com.atrainingtracker.database

import android.content.Context
import android.content.res.Configuration
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.util.WeakHashMap

/**
 * Process-wide weak-referenced tracker of currently open [SQLiteDatabase] handles across all
 * [BaseDatabaseManager] and [TrackingSQLiteOpenHelper] instances (`REQ-MIG-057.3`, `ATT-8122`).
 *
 * Allows `DatabaseConnectionManager.getActiveDatabases()` and `quiesceAllDatabases()` to
 * checkpoint/close every open SQLite database without eagerly instantiating singletons or
 * opening/creating closed `.db` files on disk.
 */
object OpenDatabaseTracker {

    private val lock = Any()
    private val managers = WeakHashMap<BaseDatabaseManager<*>, Boolean>()
    private val helpers = WeakHashMap<TrackingSQLiteOpenHelper, Boolean>()

    internal fun isDatabaseOpenSafely(db: SQLiteDatabase?): Boolean {
        if (db == null) return false
        return try {
            db.isOpen
        } catch (_: Throwable) {
            false
        }
    }

    fun register(manager: BaseDatabaseManager<*>) {
        synchronized(lock) {
            managers[manager] = true
        }
    }

    fun register(helper: TrackingSQLiteOpenHelper) {
        synchronized(lock) {
            helpers[helper] = true
        }
    }

    /**
     * Returns all currently open [SQLiteDatabase] handles (deduplicated) without triggering any
     * lazy database open or singleton creation.
     */
    @JvmStatic
    fun getOpenDatabases(): List<SQLiteDatabase> {
        val managerSnapshot: List<BaseDatabaseManager<*>>
        val helperSnapshot: List<TrackingSQLiteOpenHelper>
        synchronized(lock) {
            managerSnapshot = managers.keys.toList()
            helperSnapshot = helpers.keys.toList()
        }
        val result = LinkedHashSet<SQLiteDatabase>()
        for (manager in managerSnapshot) {
            val db = try {
                manager.getOpenDatabaseOrNull()
            } catch (_: Throwable) {
                null
            }
            if (isDatabaseOpenSafely(db)) {
                result.add(db!!)
            }
        }
        for (helper in helperSnapshot) {
            val db = try {
                helper.getOpenDatabaseOrNull()
            } catch (_: Throwable) {
                null
            }
            if (isDatabaseOpenSafely(db)) {
                result.add(db!!)
            }
        }
        return result.toList()
    }

    @VisibleForTesting
    internal fun clearForTesting() {
        synchronized(lock) {
            managers.clear()
            helpers.clear()
        }
    }
}

/**
 * Shared SQLite connection configuration helper enforcing explicit WAL mode, bounded
 * `PRAGMA busy_timeout`, and logged fail-closed downgrade rejection (`REQ-STB-060.1`, `REQ-STB-060.2`).
 */
object SqliteConnectionConfig {
    private const val TAG = "SqliteConnectionConfig"
    const val DEFAULT_BUSY_TIMEOUT_MS: Int = 5_000

    /** Enables WAL on file-backed [SQLiteOpenHelper] instances (no-op for in-memory/mocked helpers). */
    @JvmStatic
    fun enableWalIfFileBacked(helper: SQLiteOpenHelper?) {
        val dbName = try { helper?.databaseName } catch (_: Throwable) { null }
        if (helper == null || dbName.isNullOrBlank()) return
        runCatching { helper.setWriteAheadLoggingEnabled(true) }
            .onFailure { Log.w(TAG, "Failed enabling WAL on $dbName", it) }
    }

    /** Applies WAL (file-backed writable non-tx) and `PRAGMA busy_timeout = 5000` via `rawQuery`. */
    @JvmStatic
    fun configureConnection(db: SQLiteDatabase?) {
        if (db == null) return
        val path = try { db.path } catch (_: Throwable) { null }
        if (!path.isNullOrBlank() && path != ":memory:") {
            try {
                if (!db.isReadOnly && !db.inTransaction() && !db.isWriteAheadLoggingEnabled) {
                    db.enableWriteAheadLogging()
                }
            } catch (e: SQLiteException) {
                Log.w(TAG, "Failed enabling WAL on $path", e)
            }
        }
        try {
            val cursor: Cursor? = db.rawQuery("PRAGMA busy_timeout = $DEFAULT_BUSY_TIMEOUT_MS", null)
            cursor?.use { it.moveToFirst() }
        } catch (e: SQLiteException) {
            Log.w(TAG, "Failed setting PRAGMA busy_timeout on ${path ?: "<db>"}", e)
        }
    }

    /** Normalizes any Android [Context] to its process-wide application context (`REQ-STB-061.1`). */
    @JvmStatic
    fun normalizeApplicationContext(context: Context?): Context? {
        if (context == null) return null
        return try {
            context.applicationContext ?: context
        } catch (_: RuntimeException) {
            context
        }
    }

    /**
     * Normalizes [context] to an application-anchored [Context] that never retains an
     * `Activity`/`Service` reference (`REQ-STB-061.1`, `REQ-STB-065.1`), while preserving any
     * explicit caller locale override (e.g. `context.createConfigurationContext(cfg)`) by
     * re-anchoring the caller's differing `LocaleList` onto
     * `applicationContext.createConfigurationContext(...)`.
     */
    @JvmStatic
    fun normalizeLocalizedApplicationContext(context: Context?): Context? {
        if (context == null) return null
        val appContext = normalizeApplicationContext(context) ?: context
        return if (appContext === context) {
            appContext
        } else {
            reanchorLocaleOverride(context, appContext)
        }
    }

    private fun reanchorLocaleOverride(context: Context, appContext: Context): Context {
        return try {
            val callerLocales = context.resources?.configuration?.locales
            val appConfig = appContext.resources?.configuration
            if (callerLocales == null || callerLocales.isEmpty || appConfig == null) {
                appContext
            } else if (callerLocales == appConfig.locales) {
                appContext
            } else {
                val overrideConfig = Configuration(appConfig)
                overrideConfig.setLocales(callerLocales)
                appContext.createConfigurationContext(overrideConfig) ?: appContext
            }
        } catch (_: RuntimeException) {
            appContext
        }
    }

    /** Logs and rejects unsupported database schema downgrades fail-closed (`REQ-STB-060.1`). */
    @JvmStatic
    fun throwUnsupportedDowngrade(dbName: String?, oldVersion: Int, newVersion: Int): Nothing {
        val resolvedName = dbName?.takeIf { it.isNotBlank() } ?: "<in-memory>"
        val message = "Downgrade of $resolvedName from version $oldVersion to $newVersion is not supported"
        Log.e(TAG, message)
        throw SQLiteException(message)
    }
}

/**
 * Abstract [SQLiteOpenHelper] base class that passively records its live [SQLiteDatabase] handle
 * when opened, registers itself in [OpenDatabaseTracker] (`REQ-MIG-057.3`, `ATT-8122`), configures
 * WAL + `PRAGMA busy_timeout` (`REQ-STB-060.2`), and fails closed on downgrade (`REQ-STB-060.1`).
 */
abstract class TrackingSQLiteOpenHelper(
    context: Context?,
    name: String?,
    factory: SQLiteDatabase.CursorFactory?,
    version: Int
) : SQLiteOpenHelper(SqliteConnectionConfig.normalizeApplicationContext(context), name, factory, version) {

    @Volatile
    private var cachedDb: SQLiteDatabase? = null

    init {
        OpenDatabaseTracker.register(this)
        SqliteConnectionConfig.enableWalIfFileBacked(this)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        SqliteConnectionConfig.configureConnection(db)
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        SqliteConnectionConfig.throwUnsupportedDowngrade(databaseName, oldVersion, newVersion)
    }

    override fun getWritableDatabase(): SQLiteDatabase {
        val db = super.getWritableDatabase()
        if (cachedDb !== db) {
            SqliteConnectionConfig.configureConnection(db)
            cachedDb = db
        }
        OpenDatabaseTracker.register(this)
        return db
    }

    override fun getReadableDatabase(): SQLiteDatabase {
        val db = super.getReadableDatabase()
        if (cachedDb !== db) {
            SqliteConnectionConfig.configureConnection(db)
            cachedDb = db
        }
        OpenDatabaseTracker.register(this)
        return db
    }

    @Synchronized
    override fun close() {
        try {
            super.close()
        } finally {
            cachedDb = null
        }
    }

    /**
     * Returns the cached [SQLiteDatabase] handle iff already open, clearing the cache if closed
     * and never opening an unopened database.
     */
    fun getOpenDatabaseOrNull(): SQLiteDatabase? {
        val db = cachedDb ?: return null
        return if (OpenDatabaseTracker.isDatabaseOpenSafely(db)) {
            db
        } else {
            cachedDb = null
            null
        }
    }
}
