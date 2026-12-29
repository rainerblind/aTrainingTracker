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

package com.atrainingtracker.trainingtracker.ui.map.offline

import java.util.concurrent.CountDownLatch

/**
 * Pure-JVM, thread-safe, reference-counted bounded LRU pool for compiled Mapsforge render-theme
 * handles (`RenderThemeFuture` in production; arbitrary fakes in pure-JVM tests) (`REQ-MAP-085.3`,
 * `REQ-MAP-085.4`, `ATT-10055`).
 *
 * Design guarantees:
 * 1. Keeps at most [maxEntries] concurrently retained secondary render themes (`2` on low-RAM
 *    devices, `3` on standard devices) so mixed-sport lists spanning 4+ themes stay strictly
 *    memory-bounded.
 * 2. Executes [factory] outside [lock] with per-key single-flight deduplication so XML theme
 *    parsing never blocks Main-Thread `onTrimMemory()` / `onLowMemory()` calls (`REQ-STB-027.3`),
 *    never blocks concurrent compilation of distinct sport themes, and never compiles the same
 *    cold theme twice simultaneously.
 * 3. Acquires a caller reference via [onAcquireRef] under [lock] before returning and releases
 *    evicted pool references via [onReleaseRef] outside [lock], ensuring an in-flight
 *    `DatabaseRenderer.executeJob(...)` never observes a destroyed `RenderThemeFuture`.
 */
internal class BoundedRenderThemePool<T>(
    private val maxEntries: Int,
    private val onAcquireRef: (T) -> Unit = {},
    private val onReleaseRef: (T) -> Unit = {}
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, T>(maxEntries + 1, LRU_LOAD_FACTOR, true)
    private val inFlight = HashMap<String, CountDownLatch>()
    private var closed: Boolean = false

    init {
        require(maxEntries > 0) { "maxEntries must be positive, was $maxEntries" }
    }

    fun capacity(): Int = maxEntries

    fun size(): Int = synchronized(lock) { entries.size }

    fun containsKey(key: String): Boolean = synchronized(lock) { entries.containsKey(key) }

    /**
     * Borrows a cached handle for [key] or invokes [factory] off-lock (with per-key single-flight
     * deduplication) to build and retain one, evicting the eldest LRU entries when exceeding
     * [maxEntries].
     *
     * Every non-null return MUST be paired with [releaseBorrowed] inside a `finally` block.
     * Returns `null` when the pool is closed.
     */
    fun borrowOrCreate(key: String, factory: () -> T): T? {
        var result: T? = null
        var done = false
        while (!done) {
            var waitLatch: CountDownLatch? = null
            var ownLatch: CountDownLatch? = null
            val cached: T? = synchronized(lock) {
                when {
                    closed -> null
                    entries.containsKey(key) -> entries[key]?.also { onAcquireRef(it) }
                    inFlight.containsKey(key) -> {
                        waitLatch = inFlight[key]
                        null
                    }
                    else -> {
                        ownLatch = CountDownLatch(1).also { inFlight[key] = it }
                        null
                    }
                }
            }
            when {
                cached != null -> {
                    result = cached
                    done = true
                }
                waitLatch != null -> {
                    if (!awaitInFlight(waitLatch)) {
                        done = true
                    }
                }
                ownLatch != null -> {
                    result = createAndPublish(key, ownLatch, factory)
                    done = true
                }
                else -> done = true
            }
        }
        return result
    }

    private fun awaitInFlight(latch: CountDownLatch): Boolean = try {
        latch.await()
        true
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private fun createAndPublish(key: String, latch: CountDownLatch, factory: () -> T): T? {
        var created: T? = null
        var published = false
        try {
            created = factory()
            val winner = insertCreatedLocked(key, latch, created)
            published = true
            return winner
        } finally {
            if (!published) {
                synchronized(lock) {
                    if (inFlight[key] === latch) {
                        inFlight.remove(key)
                    }
                }
                if (created != null) {
                    releaseAllSafely(listOf(created))
                }
            }
            latch.countDown()
        }
    }

    private fun insertCreatedLocked(key: String, latch: CountDownLatch, created: T): T? {
        var winner: T? = null
        val toRelease = mutableListOf<T>()
        synchronized(lock) {
            if (inFlight[key] === latch) {
                inFlight.remove(key)
            }
            val raced = if (closed) null else entries[key]
            when {
                closed -> toRelease.add(created)
                raced != null -> {
                    onAcquireRef(raced)
                    winner = raced
                    toRelease.add(created)
                }
                else -> {
                    entries[key] = created
                    onAcquireRef(created)
                    winner = created
                    trimEldestLocked(toRelease)
                }
            }
        }
        releaseAllSafely(toRelease)
        return winner
    }

    /** Releases a caller's borrowed reference acquired via [borrowOrCreate]. */
    fun releaseBorrowed(handle: T) {
        runCatching { onReleaseRef(handle) }
    }

    /**
     * Evicts all currently retained handles immediately without closing the pool (used on
     * `MapMemoryTrimHelper.trimMemory` / `onLowMemory`).
     *
     * @return Number of evicted pool entries.
     */
    fun evictAll(): Int {
        val evicted = synchronized(lock) {
            if (entries.isEmpty()) {
                emptyList()
            } else {
                entries.values.toList().also { entries.clear() }
            }
        }
        releaseAllSafely(evicted)
        return evicted.size
    }

    /** Permanently closes the pool and releases all retained handles. */
    fun close(): Int {
        val evicted = synchronized(lock) {
            closed = true
            if (entries.isEmpty()) {
                emptyList()
            } else {
                entries.values.toList().also { entries.clear() }
            }
        }
        releaseAllSafely(evicted)
        return evicted.size
    }

    private fun trimEldestLocked(toRelease: MutableList<T>) {
        val iterator = entries.entries.iterator()
        while (entries.size > maxEntries && iterator.hasNext()) {
            val eldest = iterator.next()
            toRelease.add(eldest.value)
            iterator.remove()
        }
    }

    private fun releaseAllSafely(handles: List<T>) {
        for (handle in handles) {
            runCatching { onReleaseRef(handle) }
        }
    }

    companion object {
        const val LOW_RAM_MAX_PREVIEW_THEMES: Int = 2
        const val STANDARD_MAX_PREVIEW_THEMES: Int = 3
        private const val STANDARD_MEMORY_CLASS_MB: Int = 256
        private const val LRU_LOAD_FACTOR: Float = 0.75f

        /**
         * Selects the bounded multi-theme preview LRU cap (`2` on low-RAM / `< 256 MB` devices,
         * `3` on standard devices) (`REQ-MAP-085.3`, `ATT-10055`).
         */
        @JvmStatic
        fun computeMaxPreviewRenderThemes(memoryClassMb: Int, isLowRamDevice: Boolean): Int =
            if (!isLowRamDevice && memoryClassMb >= STANDARD_MEMORY_CLASS_MB) {
                STANDARD_MAX_PREVIEW_THEMES
            } else {
                LOW_RAM_MAX_PREVIEW_THEMES
            }
    }
}
