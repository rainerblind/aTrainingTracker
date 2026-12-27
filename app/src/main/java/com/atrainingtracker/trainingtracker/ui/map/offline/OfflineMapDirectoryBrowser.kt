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

import android.content.Context
import android.util.Log
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Single `.map` file entry parsed from an official Mapsforge v5 Apache directory listing
 * (`REQ-MAP-072.2`, `ATT-9771`).
 */
data class ParsedMapsforgeFile(
    val fileName: String,
    val approxSizeMb: Int,
    val lastModified: String = ""
)

/**
 * Parsed result of a Mapsforge v5 directory listing containing validated child folders and `.map`
 * files (`REQ-MAP-072.2`).
 */
data class ParsedMapsforgeDirectory(
    val relativeDir: String,
    val subdirectories: List<String>,
    val files: List<ParsedMapsforgeFile>,
    val fetchedAtMs: Long = 0L
)

/**
 * Data source indicator for the currently displayed catalog (`REQ-MAP-072.2`).
 */
enum class OfflineMapCatalogSource {
    BUNDLED_STATIC,
    CACHED_REMOTE,
    LIVE_REMOTE
}

/**
 * Merged catalog snapshot combining the bundled static fallback/bounding-box index with any
 * dynamically browsed & cached official Mapsforge v5 directories (`REQ-MAP-072.2`).
 */
data class OfflineMapCatalogSnapshot(
    val regions: List<OfflineMapRegion>,
    val knownSubfolders: List<OfflineMapCountryFolderDescriptor>,
    val loadedSubfolderPaths: Set<String>,
    val source: OfflineMapCatalogSource
)

/**
 * Dynamic, cached HTTPS directory browser for `https://download.mapsforge.org/maps/v5/`
 * (`REQ-MAP-072.2`, `ATT-9771`).
 *
 * Enforces:
 * - Strict HTTPS-only mirror allowlist (`OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl` +
 *   `OfflineMapCatalog.isTrustedMapsforgeUrl`), `.followSslRedirects(false)`, and all-hops HTTPS
 *   redirect verification.
 * - Resilient Apache `mod_autoindex` HTML parsing that ignores `.map.old`, parent links, query
 *   sort links, external URLs, and path-traversal segments.
 * - In-memory + JSON disk cache (`cacheDir/offline_map_catalog_cache.json`, 24 h TTL) with
 *   graceful stale-cache and bundled-static fallback whenever offline.
 */
object OfflineMapDirectoryBrowser {
    private const val TAG = "OfflineMapDirBrowser"
    private const val USER_AGENT = "aTrainingTracker/5.0 (OfflineMapsCatalog)"
    private const val CACHE_FILE_NAME = "offline_map_catalog_cache.json"
    private const val MAX_HTML_BYTES = 512 * 1024
    private const val READ_BUFFER_BYTES = 8 * 1024
    private const val BYTES_PER_KIB = 1024.0
    private const val TABLE_ROW_SIZE_GROUP = 3
    const val DEFAULT_CACHE_TTL_MS: Long = 24L * 60L * 60L * 1000L

    /** Top-level regional directories published on `https://download.mapsforge.org/maps/v5/`. */
    val TOP_LEVEL_DIRECTORIES: List<String> = listOf(
        "europe/",
        "asia/",
        "north-america/",
        "central-america/",
        "south-america/",
        "africa/",
        "australia-oceania/",
        "russia/"
    )

    private val SAFE_SUBDIR_REGEX = Regex("^[a-z0-9_-]+/$")
    private val SAFE_MAP_FILE_REGEX = Regex("^[a-z0-9_-]+\\.map$")

    // Matches standard Apache mod_autoindex <tr> rows carrying href, date, and human size
    private val TABLE_ROW_REGEX = Regex(
        """<a\s+href="([^"]+)"[^>]*>[^<]*</a>\s*</td>\s*<td[^>]*>([^<]*)</td>\s*<td[^>]*>([^<]*)</td>""",
        setOf(RegexOption.IGNORE_CASE)
    )
    // Fallback anchor extraction for <pre> or simplified HTML indexes
    private val ANCHOR_REGEX = Regex(
        """<a\s+href="([^"]+)"[^>]*>""",
        setOf(RegexOption.IGNORE_CASE)
    )
    // Size token matcher (e.g. "43M", "2.4M", "1.6G", "433K", "512")
    private val SIZE_REGEX = Regex("""^\s*(\d+(?:\.\d+)?)\s*([KMG]?)\s*$""", RegexOption.IGNORE_CASE)

    internal fun isAllRedirectHopsTrusted(response: Response, isTrustedHop: (HttpUrl) -> Boolean): Boolean =
        generateSequence(response) { it.priorResponse }.all { isTrustedHop(it.request.url) }

    internal fun createTrustedHostNetworkInterceptor(isTrustedHop: (HttpUrl) -> Boolean): Interceptor =
        Interceptor { chain ->
            val url = chain.request().url
            if (!isTrustedHop(url)) throw SecurityException("Refused untrusted or non-HTTPS redirect hop: $url")
            chain.proceed(chain.request())
        }

    internal val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .addNetworkInterceptor(
                createTrustedHostNetworkInterceptor { OfflineMapCatalog.isTrustedMapRedirectUrl(it.scheme, it.host) }
            )
            .build()
    }

    private val directoryCache = ConcurrentHashMap<String, ParsedMapsforgeDirectory>()
    private val freizeitkarteSizesMb = ConcurrentHashMap<String, Int>()
    private val diskLock = Any()

    @Volatile
    private var freizeitkarteFetchedAtMs: Long = 0L

    @Volatile
    private var diskLoadedForPath: String? = null

    @Volatile
    private var dynamicRegionsById: Map<String, OfflineMapRegion> = emptyMap()

    @Volatile
    private var dynamicRegionsByFileName: Map<String, OfflineMapRegion> = emptyMap()

    /**
     * Parses an Apache directory index HTML page for [baseRelativeDir] (e.g. `""`, `"europe/"`,
     * `"asia/china/"`) into strictly validated child subdirectories and `.map` files.
     *
     * Rejects parent links (`../`), query links (`?C=N;O=D`), absolute/external links, `.map.old`
     * archive files, non-`.map` extensions, and path-traversal tokens.
     */
    @JvmStatic
    fun parseDirectoryIndexHtml(
        html: String,
        baseRelativeDir: String,
        fetchedAtMs: Long = System.currentTimeMillis()
    ): ParsedMapsforgeDirectory {
        val normalizedDir = normalizeRelativeDir(baseRelativeDir)
        val subdirs = LinkedHashSet<String>()
        val filesByName = LinkedHashMap<String, ParsedMapsforgeFile>()

        for (match in TABLE_ROW_REGEX.findAll(html)) {
            val href = match.groupValues[1].trim()
            val lastMod = match.groupValues[2].trim().replace("&nbsp;", "").trim()
            val rawSize = match.groupValues[TABLE_ROW_SIZE_GROUP].trim().replace("&nbsp;", "").trim()
            acceptHref(
                href = href,
                normalizedDir = normalizedDir,
                lastMod = lastMod,
                rawSize = rawSize,
                subdirs = subdirs,
                filesByName = filesByName
            )
        }

        // Fallback pass for non-table HTML indexes (e.g. <pre> listings)
        if (subdirs.isEmpty() && filesByName.isEmpty()) {
            for (match in ANCHOR_REGEX.findAll(html)) {
                val href = match.groupValues[1].trim()
                acceptHref(
                    href = href,
                    normalizedDir = normalizedDir,
                    lastMod = "",
                    rawSize = "",
                    subdirs = subdirs,
                    filesByName = filesByName
                )
            }
        }

        return ParsedMapsforgeDirectory(
            relativeDir = normalizedDir,
            subdirectories = subdirs.sorted(),
            files = filesByName.values.sortedBy { it.fileName },
            fetchedAtMs = fetchedAtMs
        )
    }

    private fun isUnsafeRelativeHref(href: String): Boolean =
        href.isEmpty() ||
            href.startsWith("/") ||
            href.startsWith("?") ||
            href.startsWith("#") ||
            href.contains("://") ||
            href.contains("..")

    private fun acceptHref(
        href: String,
        normalizedDir: String,
        lastMod: String,
        rawSize: String,
        subdirs: MutableSet<String>,
        filesByName: MutableMap<String, ParsedMapsforgeFile>
    ) {
        if (isUnsafeRelativeHref(href)) {
            return
        }
        val lower = href.lowercase(Locale.ROOT)
        if (SAFE_SUBDIR_REGEX.matches(lower)) {
            val fullDirUrl = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$normalizedDir$lower"
            if (OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(fullDirUrl)) {
                subdirs.add(lower)
            }
        } else if (SAFE_MAP_FILE_REGEX.matches(lower)) {
            val fullFileUrl = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$normalizedDir$lower"
            if (OfflineMapCatalog.isTrustedMapsforgeUrl(fullFileUrl)) {
                val sizeMb = parseApacheSizeToMb(rawSize)
                filesByName[lower] = ParsedMapsforgeFile(
                    fileName = lower,
                    approxSizeMb = sizeMb,
                    lastModified = lastMod
                )
            }
        }
    }

    /**
     * Parses the Apache `mod_autoindex` HTML listing of `https://download.freizeitkarte-osm.de/android/latest/`
     * into validated `archiveFileName -> approxSizeMb` entries (`REQ-MAP-072.2`, `ATT-10045`).
     */
    @JvmStatic
    fun parseFreizeitkarteIndexHtml(html: String): Map<String, Int> {
        val result = LinkedHashMap<String, Int>()
        for (match in TABLE_ROW_REGEX.findAll(html)) {
            val href = match.groupValues[1].trim().lowercase(Locale.ROOT)
            val rawSize = match.groupValues[TABLE_ROW_SIZE_GROUP].trim().replace("&nbsp;", "").trim()
            val fullUrl = "${OfflineMapCatalog.FREIZEITKARTE_LATEST_BASE_URL}$href"
            if (OfflineMapCatalog.isTrustedFreizeitkarteUrl(fullUrl)) {
                val mb = parseApacheSizeToMb(rawSize)
                if (mb > 0) {
                    result[href] = mb
                }
            }
        }
        return result
    }

    /** Parses Apache `mod_autoindex` size strings (`43M`, `2.4M`, `1.6G`, `433K`) to approximate MB. */
    @JvmStatic
    fun parseApacheSizeToMb(rawSize: String?): Int {
        val trimmed = rawSize?.trim().orEmpty()
        val match = if (trimmed.isNotEmpty() && trimmed != "-") SIZE_REGEX.matchEntire(trimmed) else null
        val value = match?.groupValues?.get(1)?.toDoubleOrNull()
        val unit = match?.groupValues?.get(2)?.uppercase(Locale.ROOT).orEmpty()
        val mb = if (value == null) {
            0.0
        } else {
            when (unit) {
                "G" -> value * BYTES_PER_KIB
                "M" -> value
                "K" -> value / BYTES_PER_KIB
                else -> value / (BYTES_PER_KIB * BYTES_PER_KIB)
            }
        }
        return if (mb <= 0.0) 0 else mb.roundToInt().coerceAtLeast(1)
    }

    /**
     * Converts a [ParsedMapsforgeDirectory] into [OfflineMapRegion] entries, reusing static
     * catalog metadata (stable `id`, canonical `displayName`, `fileName`, WGS84 `boundingBox`)
     * whenever `relativePath` matches `OfflineMapCatalog.ALL_REGIONS`.
     */
    @JvmStatic
    fun buildRegionsFromDirectory(directory: ParsedMapsforgeDirectory): List<OfflineMapRegion> {
        val dir = normalizeRelativeDir(directory.relativeDir)
        val segments = dir.trimEnd('/').split('/').filter { it.isNotEmpty() }
        val continent = segments.firstOrNull()?.let(::mapTopDirToContinent)
        return if (dir.isEmpty() || continent == null) {
            emptyList()
        } else {
            directory.files.map { file -> buildRegionForFile(dir, segments, continent, file) }
        }
    }

    private fun buildRegionForFile(
        dir: String,
        segments: List<String>,
        continent: OfflineMapContinent,
        file: ParsedMapsforgeFile
    ): OfflineMapRegion {
        val relativePath = "$dir${file.fileName}"
        val staticMatch = OfflineMapCatalog.findByRelativePath(relativePath)
        val slug = file.fileName.removeSuffix(".map")
        return when {
            staticMatch != null -> resolveStaticMatchRegion(staticMatch, file)
            segments.size == 1 && segments[0] == "russia" ->
                buildRussiaRegion(slug, relativePath, file, continent)
            segments.size == 1 && segments[0] == "north-america" && slug.startsWith("us-") ->
                buildUsMacroRegion(slug, relativePath, file, continent)
            segments.size == 1 ->
                buildTopLevelCountryRegion(slug, relativePath, file, continent)
            else ->
                buildSubfolderRegion(segments[1], slug, relativePath, file, continent)
        }
    }

    private fun buildRussiaRegion(
        slug: String,
        relativePath: String,
        file: ParsedMapsforgeFile,
        continent: OfflineMapContinent
    ): OfflineMapRegion = OfflineMapRegion(
        id = dynamicRegionId(relativePath),
        displayName = "Russia — ${humanizeSlug(slug)}",
        continent = continent,
        country = "Russia",
        relativePath = relativePath,
        fileName = "russia-${file.fileName}",
        approxSizeMb = file.approxSizeMb.coerceAtLeast(1),
        boundingBox = OfflineMapBounds.UNKNOWN,
        countryIsoCode = "RU",
        isFullCountryPack = false
    )

    private fun buildUsMacroRegion(
        slug: String,
        relativePath: String,
        file: ParsedMapsforgeFile,
        continent: OfflineMapContinent
    ): OfflineMapRegion = OfflineMapRegion(
        id = dynamicRegionId(relativePath),
        displayName = "USA — ${humanizeSlug(slug.removePrefix("us-"))}",
        continent = continent,
        country = "United States",
        relativePath = relativePath,
        fileName = file.fileName,
        approxSizeMb = file.approxSizeMb.coerceAtLeast(1),
        boundingBox = OfflineMapBounds.UNKNOWN,
        countryIsoCode = "US",
        isFullCountryPack = false
    )

    private fun buildTopLevelCountryRegion(
        slug: String,
        relativePath: String,
        file: ParsedMapsforgeFile,
        continent: OfflineMapContinent
    ): OfflineMapRegion {
        val baseCountrySlug = slug.replace(Regex("-\\d+$"), "")
        val iso = OfflineMapCatalog.resolveCountryIsoForSlug(baseCountrySlug)
        val canonicalCountry = canonicalCountryNameForSlug(baseCountrySlug, iso)
        val isSplitPart = slug != baseCountrySlug
        val isTerritorialSubRegion = OfflineMapCatalog.isTerritorialSubRegionSlug(baseCountrySlug)
        val displayName = if (isSplitPart) {
            "$canonicalCountry — ${humanizeSlug(slug)}"
        } else {
            humanizeSlug(slug)
        }
        return OfflineMapRegion(
            id = dynamicRegionId(relativePath),
            displayName = displayName,
            continent = continent,
            country = canonicalCountry,
            relativePath = relativePath,
            fileName = file.fileName,
            approxSizeMb = file.approxSizeMb.coerceAtLeast(1),
            boundingBox = OfflineMapBounds.UNKNOWN,
            countryIsoCode = iso,
            isFullCountryPack = !isSplitPart && !isTerritorialSubRegion
        )
    }

    private fun buildSubfolderRegion(
        countrySlug: String,
        slug: String,
        relativePath: String,
        file: ParsedMapsforgeFile,
        continent: OfflineMapContinent
    ): OfflineMapRegion {
        val iso = OfflineMapCatalog.resolveCountryIsoForSlug(countrySlug)
        val canonicalCountry = canonicalCountryNameForSlug(countrySlug, iso)
        val prefix = if (countrySlug == "us") "USA" else canonicalCountry
        val safePrefixedFileName = if (file.fileName.startsWith("$countrySlug-")) {
            file.fileName
        } else {
            "$countrySlug-${file.fileName}"
        }
        return OfflineMapRegion(
            id = dynamicRegionId(relativePath),
            displayName = "$prefix — ${humanizeSlug(slug)}",
            continent = continent,
            country = canonicalCountry,
            relativePath = relativePath,
            fileName = safePrefixedFileName,
            approxSizeMb = file.approxSizeMb.coerceAtLeast(1),
            boundingBox = OfflineMapBounds.UNKNOWN,
            countryIsoCode = iso,
            isFullCountryPack = false
        )
    }

    private fun resolveStaticMatchRegion(
        staticMatch: OfflineMapRegion,
        file: ParsedMapsforgeFile
    ): OfflineMapRegion = if (staticMatch.provider == OfflineMapProvider.FREIZEITKARTE) {
        applyLiveFreizeitkarteSize(staticMatch)
    } else {
        val updatedMb = if (file.approxSizeMb > 0) file.approxSizeMb else staticMatch.approxSizeMb
        staticMatch.copy(approxSizeMb = updatedMb)
    }

    private fun applyLiveFreizeitkarteSize(region: OfflineMapRegion): OfflineMapRegion {
        val liveZipMb = if (region.provider == OfflineMapProvider.FREIZEITKARTE) {
            region.archiveFileName?.let { freizeitkarteSizesMb[it] }
        } else {
            null
        }
        return if (liveZipMb != null && liveZipMb > 0) region.copy(approxSizeMb = liveZipMb) else region
    }

    private fun registerDiscoveredSubfolders(
        normalizedDir: String,
        segments: List<String>,
        listing: ParsedMapsforgeDirectory,
        subfoldersByRelDir: MutableMap<String, OfflineMapCountryFolderDescriptor>
    ) {
        if (segments.size != 1) return
        val continent = mapTopDirToContinent(segments[0]) ?: return
        for (sub in listing.subdirectories) {
            val subPath = normalizeRelativeDir("$normalizedDir$sub")
            if (subPath !in subfoldersByRelDir) {
                val countrySlug = sub.trimEnd('/')
                val iso = OfflineMapCatalog.resolveCountryIsoForSlug(countrySlug)
                val canonical = canonicalCountryNameForSlug(countrySlug, iso)
                subfoldersByRelDir[subPath] = OfflineMapCountryFolderDescriptor(
                    relativeDir = subPath,
                    continent = continent,
                    canonicalCountry = canonical,
                    countryIsoCode = iso
                )
            }
        }
    }

    /**
     * Loads any persisted disk cache into memory and returns the current merged catalog snapshot
     * (static fallback + all cached dynamic directories). Safe to call offline or from plain JVM.
     */
    fun getMergedCatalogSnapshot(
        context: Context?,
        cacheFileOverride: File? = null,
        sourceOverride: OfflineMapCatalogSource? = null
    ): OfflineMapCatalogSnapshot {
        ensureDiskCacheLoaded(context, cacheFileOverride)

        val mergedByRelPath = LinkedHashMap<String, OfflineMapRegion>()
        for (region in OfflineMapCatalog.ALL_REGIONS) {
            val effectiveRegion = applyLiveFreizeitkarteSize(region)
            mergedByRelPath[effectiveRegion.relativePath.lowercase(Locale.ROOT)] = effectiveRegion
        }

        val subfoldersByRelDir = LinkedHashMap<String, OfflineMapCountryFolderDescriptor>()
        for (desc in OfflineMapCatalog.KNOWN_COUNTRY_SUBFOLDERS) {
            subfoldersByRelDir[normalizeRelativeDir(desc.relativeDir)] = desc
        }

        val loadedSubfolders = LinkedHashSet<String>()
        var hasDynamicData = false

        for ((dirKey, listing) in directoryCache.entries) {
            hasDynamicData = true
            val normalizedDir = normalizeRelativeDir(dirKey)
            val segments = normalizedDir.trimEnd('/').split('/').filter { it.isNotEmpty() }

            if (segments.size >= 2 || normalizedDir == "russia/") {
                loadedSubfolders.add(normalizedDir)
            }
            registerDiscoveredSubfolders(normalizedDir, segments, listing, subfoldersByRelDir)

            for (region in buildRegionsFromDirectory(listing)) {
                mergedByRelPath[region.relativePath.lowercase(Locale.ROOT)] = region
            }
        }

        val resolvedSource = sourceOverride ?: if (hasDynamicData) {
            OfflineMapCatalogSource.CACHED_REMOTE
        } else {
            OfflineMapCatalogSource.BUNDLED_STATIC
        }

        return OfflineMapCatalogSnapshot(
            regions = mergedByRelPath.values.toList(),
            knownSubfolders = subfoldersByRelDir.values.toList(),
            loadedSubfolderPaths = loadedSubfolders,
            source = resolvedSource
        )
    }

    /** O(1) lookup of a region by [id] across static catalog and indexed dynamic directories. */
    fun findKnownRegionById(id: String?): OfflineMapRegion? {
        if (id.isNullOrBlank()) return null
        return OfflineMapCatalog.findById(id) ?: dynamicRegionsById[id]
    }

    /** O(1) lookup of a region by [fileName] across static catalog and indexed dynamic directories. */
    fun findKnownRegionByFileName(fileName: String?): OfflineMapRegion? {
        if (fileName.isNullOrBlank()) return null
        return OfflineMapCatalog.findByFileName(fileName)
            ?: dynamicRegionsByFileName[fileName.lowercase(Locale.ROOT)]
    }

    private fun rebuildDynamicRegionIndexes() {
        val byId = HashMap<String, OfflineMapRegion>()
        val byFile = HashMap<String, OfflineMapRegion>()
        for (listing in directoryCache.values) {
            for (region in buildRegionsFromDirectory(listing)) {
                byId[region.id] = region
                byFile[region.fileName.lowercase(Locale.ROOT)] = region
            }
        }
        dynamicRegionsById = byId
        dynamicRegionsByFileName = byFile
    }

    /**
     * Fetches and caches top-level continent directories from `download.mapsforge.org/maps/v5/`
     * when missing or expired past [cacheTtlMs] (or unconditionally when [forceRefresh] is `true`).
     *
     * Never throws; returns the best merged snapshot (live, cached, or bundled static fallback).
     */
    fun syncTopLevelDirectories(
        context: Context?,
        forceRefresh: Boolean = false,
        cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
        nowMs: Long = System.currentTimeMillis(),
        cacheFileOverride: File? = null,
        htmlFetcher: (String) -> String? = ::fetchTrustedDirectoryHtml
    ): OfflineMapCatalogSnapshot {
        ensureDiskCacheLoaded(context, cacheFileOverride)
        var fetchedAnyLive = false

        for (dir in TOP_LEVEL_DIRECTORIES) {
            val existing = directoryCache[dir]
            val isFresh = !forceRefresh && existing != null && (nowMs - existing.fetchedAtMs) < cacheTtlMs
            if (isFresh) continue

            val url = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$dir"
            val html = runCatching { htmlFetcher(url) }
                .onFailure { t -> Log.w(TAG, "Failed to fetch Mapsforge directory $dir: ${t.message}") }
                .getOrNull()
            if (!html.isNullOrBlank()) {
                val parsed = parseDirectoryIndexHtml(html, dir, fetchedAtMs = nowMs)
                if (parsed.files.isNotEmpty() || parsed.subdirectories.isNotEmpty()) {
                    directoryCache[dir] = parsed
                    fetchedAnyLive = true
                }
            }
        }

        if (syncFreizeitkarteIndexIfStale(forceRefresh, cacheTtlMs, nowMs, htmlFetcher)) {
            fetchedAnyLive = true
        }

        if (fetchedAnyLive) {
            rebuildDynamicRegionIndexes()
            persistDiskCache(context, cacheFileOverride)
        }

        return getMergedCatalogSnapshot(
            context = context,
            cacheFileOverride = cacheFileOverride,
            sourceOverride = if (fetchedAnyLive) OfflineMapCatalogSource.LIVE_REMOTE else null
        )
    }

    private fun syncFreizeitkarteIndexIfStale(
        forceRefresh: Boolean,
        cacheTtlMs: Long,
        nowMs: Long,
        htmlFetcher: (String) -> String?
    ): Boolean {
        val isFresh = !forceRefresh &&
            freizeitkarteFetchedAtMs > 0L &&
            (nowMs - freizeitkarteFetchedAtMs) < cacheTtlMs
        val parsedSizes = if (isFresh) {
            emptyMap()
        } else {
            fetchFreizeitkarteSizes(htmlFetcher)
        }
        val updated = parsedSizes.isNotEmpty()
        if (updated) {
            freizeitkarteSizesMb.putAll(parsedSizes)
            freizeitkarteFetchedAtMs = nowMs
        }
        return updated
    }

    private fun fetchFreizeitkarteSizes(htmlFetcher: (String) -> String?): Map<String, Int> {
        val fkHtml = try {
            htmlFetcher(OfflineMapCatalog.FREIZEITKARTE_LATEST_BASE_URL)
        } catch (e: IOException) {
            Log.w(TAG, "Failed to fetch Freizeitkarte catalog index: ${e.message}")
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "Blocked untrusted Freizeitkarte catalog index: ${e.message}")
            null
        }
        return if (!fkHtml.isNullOrBlank()) parseFreizeitkarteIndexHtml(fkHtml) else emptyMap()
    }

    /**
     * Fetches and caches a specific country subfolder (e.g. `"asia/china/"`, `"europe/france/"`,
     * `"north-america/us/"`) on demand when expanded by the user (`REQ-MAP-072.2`).
     */
    fun syncCountrySubfolder(
        context: Context?,
        relativeDir: String,
        forceRefresh: Boolean = false,
        cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
        nowMs: Long = System.currentTimeMillis(),
        cacheFileOverride: File? = null,
        htmlFetcher: (String) -> String? = ::fetchTrustedDirectoryHtml
    ): OfflineMapCatalogSnapshot {
        ensureDiskCacheLoaded(context, cacheFileOverride)
        val normalized = normalizeRelativeDir(relativeDir)
        val url = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$normalized"
        if (!OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(url)) {
            return getMergedCatalogSnapshot(context, cacheFileOverride)
        }

        val existing = directoryCache[normalized]
        val isFresh = !forceRefresh && existing != null && (nowMs - existing.fetchedAtMs) < cacheTtlMs
        var fetchedLive = false
        if (!isFresh) {
            val html = runCatching { htmlFetcher(url) }
                .onFailure { t -> Log.w(TAG, "Failed to fetch Mapsforge subfolder $normalized: ${t.message}") }
                .getOrNull()
            if (!html.isNullOrBlank()) {
                val parsed = parseDirectoryIndexHtml(html, normalized, fetchedAtMs = nowMs)
                if (parsed.files.isNotEmpty() || parsed.subdirectories.isNotEmpty()) {
                    directoryCache[normalized] = parsed
                    fetchedLive = true
                    rebuildDynamicRegionIndexes()
                    persistDiskCache(context, cacheFileOverride)
                }
            }
        }

        return getMergedCatalogSnapshot(
            context = context,
            cacheFileOverride = cacheFileOverride,
            sourceOverride = if (fetchedLive) OfflineMapCatalogSource.LIVE_REMOTE else null
        )
    }

    /**
     * Fetches any uncached known country subfolders so worldwide sub-region search (e.g. `"Texas"`,
     * `"Bretagne"`, `"Beijing"`, `"Hokkaido"`) returns complete hits without manual expansion.
     */
    fun syncUncachedSubfolders(
        context: Context?,
        cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
        nowMs: Long = System.currentTimeMillis(),
        cacheFileOverride: File? = null,
        htmlFetcher: (String) -> String? = ::fetchTrustedDirectoryHtml
    ): OfflineMapCatalogSnapshot {
        val current = getMergedCatalogSnapshot(context, cacheFileOverride)
        var fetchedAny = false

        for (desc in current.knownSubfolders) {
            if (fetchSubfolderIfStale(desc.relativeDir, cacheTtlMs, nowMs, htmlFetcher)) {
                fetchedAny = true
            }
        }

        if (fetchedAny) {
            rebuildDynamicRegionIndexes()
            persistDiskCache(context, cacheFileOverride)
        }

        return getMergedCatalogSnapshot(
            context = context,
            cacheFileOverride = cacheFileOverride,
            sourceOverride = if (fetchedAny) OfflineMapCatalogSource.LIVE_REMOTE else null
        )
    }

    private fun fetchSubfolderIfStale(
        relativeDir: String,
        cacheTtlMs: Long,
        nowMs: Long,
        htmlFetcher: (String) -> String?
    ): Boolean {
        val normalized = normalizeRelativeDir(relativeDir)
        val existing = directoryCache[normalized]
        val isStale = existing == null || (nowMs - existing.fetchedAtMs) >= cacheTtlMs
        val url = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$normalized"
        val html = if (isStale && OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(url)) {
            runCatching { htmlFetcher(url) }
                .onFailure { t -> Log.w(TAG, "Failed to fetch Mapsforge subfolder $normalized: ${t.message}") }
                .getOrNull()
        } else {
            null
        }
        val parsed = html?.takeIf { it.isNotBlank() }?.let {
            parseDirectoryIndexHtml(it, normalized, fetchedAtMs = nowMs)
        }
        val updated = parsed != null && (parsed.files.isNotEmpty() || parsed.subdirectories.isNotEmpty())
        if (updated) {
            directoryCache[normalized] = parsed
        }
        return updated
    }

    /**
     * Strictly HTTPS-only OkHttp fetch for an official Mapsforge v5 directory listing.
     * Enforces [OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl] before connecting, disables
     * cross-scheme SSL redirects, and validates every redirect hop stayed on HTTPS.
     */
    fun fetchTrustedDirectoryHtml(url: String): String? {
        if (!OfflineMapCatalog.isTrustedMapsforgeDirectoryUrl(url)) {
            return null
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return sharedHttpClient.newCall(request).execute().use { response ->
            val allHopsTrusted = isAllRedirectHopsTrusted(response) { hop ->
                OfflineMapCatalog.isTrustedMapRedirectUrl(hop.scheme, hop.host)
            }
            val body = response.body
            val validResponse = allHopsTrusted && response.isSuccessful && body.contentLength() <= MAX_HTML_BYTES
            if (validResponse) {
                body.byteStream().use { stream -> readBoundedUtf8(stream, MAX_HTML_BYTES) }
            } else {
                null
            }
        }
    }

    /**
     * Incrementally reads UTF-8 text from [inputStream] strictly bounded to [maxBytes], aborting
     * immediately if a chunked or unknown-length response exceeds `maxBytes` without buffering
     * unbounded memory (`ATT-9771` Bounce 1/5).
     */
    internal fun readBoundedUtf8(
        inputStream: InputStream,
        maxBytes: Int = MAX_HTML_BYTES
    ): String? {
        val limit = maxBytes.coerceAtLeast(1)
        val buffer = ByteArray(READ_BUFFER_BYTES)
        val out = ByteArrayOutputStream()
        var total = 0
        var overflow = false
        var read = inputStream.read(buffer)
        while (read >= 0 && !overflow) {
            total += read
            if (total > limit) {
                overflow = true
            } else {
                if (read > 0) {
                    out.write(buffer, 0, read)
                }
                read = inputStream.read(buffer)
            }
        }
        return if (overflow) null else out.toString(Charsets.UTF_8.name())
    }

    internal fun serializeCacheToJson(entries: Map<String, ParsedMapsforgeDirectory>): String =
        OfflineMapDirectoryCacheCodec.serialize(entries)

    internal fun deserializeCacheFromJson(rawJson: String): Map<String, ParsedMapsforgeDirectory> =
        OfflineMapDirectoryCacheCodec.deserialize(rawJson)

    private fun resolveCacheFile(context: Context?, cacheFileOverride: File?): File? {
        val resolved = cacheFileOverride ?: runCatching { context?.cacheDir }
            .getOrNull()
            ?.takeIf { it.path.isNotEmpty() }
            ?.let { File(it, CACHE_FILE_NAME) }
        return resolved
    }

    private fun ensureDiskCacheLoaded(context: Context?, cacheFileOverride: File?) {
        val file = resolveCacheFile(context, cacheFileOverride) ?: return
        val path = file.absolutePath
        if (diskLoadedForPath != path) {
            synchronized(diskLock) {
                if (diskLoadedForPath != path) {
                    diskLoadedForPath = path
                    loadDiskCacheFromFileLocked(file)
                }
            }
        }
    }

    private fun loadDiskCacheFromFileLocked(file: File) {
        if (!file.isFile) return
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            val parsed = deserializeCacheFromJson(raw)
            var loadedAny = false
            for ((k, v) in parsed) {
                if (directoryCache.putIfAbsent(k, v) == null) {
                    loadedAny = true
                }
            }
            if (loadedAny) {
                rebuildDynamicRegionIndexes()
            }
        }.onFailure { t ->
            Log.w(TAG, "Ignoring corrupt offline map catalog cache: ${t.message}")
        }
    }

    private fun persistDiskCache(context: Context?, cacheFileOverride: File?) {
        val file = resolveCacheFile(context, cacheFileOverride) ?: return
        synchronized(diskLock) {
            runCatching {
                file.parentFile?.mkdirs()
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeText(serializeCacheToJson(directoryCache), Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                    tmp.delete()
                }
            }.onFailure { t ->
                Log.w(TAG, "Unable to persist offline map catalog cache: ${t.message}")
            }
        }
    }

    internal fun resetForTesting() {
        directoryCache.clear()
        freizeitkarteSizesMb.clear()
        freizeitkarteFetchedAtMs = 0L
        dynamicRegionsById = emptyMap()
        dynamicRegionsByFileName = emptyMap()
        diskLoadedForPath = null
    }

    internal fun registerDynamicRegionsForTesting(regions: List<OfflineMapRegion>) {
        dynamicRegionsById = dynamicRegionsById + regions.associateBy { it.id }
        dynamicRegionsByFileName = dynamicRegionsByFileName + regions.associateBy { it.fileName.lowercase(Locale.ROOT) }
    }

    internal fun mapTopDirToContinent(topDir: String): OfflineMapContinent? =
        when (topDir.trimEnd('/').lowercase(Locale.ROOT)) {
        "europe", "russia" -> OfflineMapContinent.EUROPE
        "north-america", "central-america" -> OfflineMapContinent.NORTH_AMERICA
        "south-america" -> OfflineMapContinent.SOUTH_AMERICA
        "asia" -> OfflineMapContinent.ASIA
        "africa" -> OfflineMapContinent.AFRICA
        "australia-oceania" -> OfflineMapContinent.OCEANIA
        else -> null
    }

    internal fun normalizeRelativeDir(raw: String): String {
        val trimmed = raw.trim().trimStart('/').lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) return ""
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }

    private fun dynamicRegionId(relativePath: String): String =
        "dyn_" + relativePath.removeSuffix(".map")
            .lowercase(Locale.ROOT)
            .replace('/', '_')
            .replace('-', '_')

    private fun canonicalCountryNameForSlug(slug: String, iso: String): String {
        if (iso.length == 2) {
            val english = Locale.Builder().setRegion(iso).build().getDisplayCountry(Locale.ENGLISH)
            if (english.isNotBlank() && !english.equals(iso, ignoreCase = true)) {
                return english
            }
        }
        return humanizeSlug(slug)
    }

    internal fun humanizeSlug(slug: String): String {
        val cleaned = slug.removeSuffix(".map")
            .replace(Regex("[_-]+"), " ")
            .trim()
        if (cleaned.isEmpty()) return slug
        return cleaned.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                when (word.lowercase(Locale.ROOT)) {
                    "and", "of", "de", "du", "la", "le", "des" -> word.lowercase(Locale.ROOT)
                    "us", "usa", "uk", "gcc", "dc" -> word.uppercase(Locale.ROOT)
                    else -> word.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
                    }
                }
            }
            .replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
    }
}
