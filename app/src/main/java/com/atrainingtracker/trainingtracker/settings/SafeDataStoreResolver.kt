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

package com.atrainingtracker.trainingtracker.settings

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import java.io.File

/**
 * Logs DataStore failures via [Log.w], ignoring plain-JVM `"not mocked"` [RuntimeException]s.
 */
@Suppress("TooGenericExceptionCaught")
internal fun safeLogDataStoreWarn(tag: String, message: String, throwable: Throwable) {
    try {
        Log.w(tag, message, throwable)
    } catch (e: RuntimeException) {
        if (e.message?.contains("not mocked") != true) throw e
    }
}

/**
 * Creates a supervised [CoroutineScope] for DataStore background work whose exception handler logs
 * real production failures via [Log.w], ignoring only plain-JVM `"not mocked"` [RuntimeException]s.
 */
internal fun safeDataStoreScope(dispatcher: CoroutineDispatcher, tag: String): CoroutineScope =
    CoroutineScope(
        SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, throwable ->
            safeLogDataStoreWarn(tag, "Uncaught DataStore coroutine exception", throwable)
        }
    )

/**
 * Returns `true` only when [context] exposes a real non-empty [Context.getFilesDir] whose [File]
 * constructor accepts child paths without throwing (`coding_standards.md` §5.5 & §5.9).
 */
internal fun hasUsableFilesDir(context: Context): Boolean {
    val appContext = context.applicationContext ?: context
    return runCatching {
        val dir = appContext.filesDir
        dir != null && !dir.path.isNullOrEmpty() && File(dir, "datastore").path.isNotEmpty()
    }.getOrDefault(false)
}

/**
 * Wraps [DataStore.data] with a defensive `.catch` handler that logs unexpected failures via
 * [safeLogDataStoreWarn] and falls back to [emptyPreferences] rather than crashing background scopes.
 */
internal fun DataStore<Preferences>.safeData(tag: String): Flow<Preferences> =
    data.catch { throwable ->
        if (throwable is CancellationException) throw throwable
        safeLogDataStoreWarn(tag, "Error collecting DataStore preferences", throwable)
        emit(emptyPreferences())
    }

/**
 * Resolves [realProvider] only when [hasUsableFilesDir] holds for [context].
 *
 * In plain-JVM unit tests using relaxed MockK [Context] instances, `filesDir` yields an
 * uninitialized `File` proxy (`parent.path == null`) that would poison the process-wide
 * `preferencesDataStore` singleton delegate and throw asynchronous `NullPointerException`s on
 * `Dispatchers.Default`/`Dispatchers.IO`. Falling back to a fresh in-memory [DataStore] isolates
 * mocked tests while preserving identical disk-backed behavior on real Android and Robolectric.
 */
internal fun resolveSafePreferencesDataStore(
    context: Context,
    realProvider: (Context) -> DataStore<Preferences>
): DataStore<Preferences> {
    val appContext = context.applicationContext ?: context
    return if (hasUsableFilesDir(appContext)) realProvider(appContext) else FallbackInMemoryPreferencesDataStore()
}

private class FallbackInMemoryPreferencesDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}
