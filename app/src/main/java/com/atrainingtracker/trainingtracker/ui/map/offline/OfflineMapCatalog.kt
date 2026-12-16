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

import java.text.Collator
import java.util.Locale

/**
 * Geographic continent grouping in the offline map catalog (`REQ-MAP-072.2`).
 */
enum class OfflineMapContinent {
    EUROPE,
    NORTH_AMERICA,
    SOUTH_AMERICA,
    ASIA,
    AFRICA,
    OCEANIA
}

/**
 * Source used to compute the top recommended regions / user country priority (`REQ-MAP-072.2`).
 */
enum class OfflineMapRecommendationSource {
    NONE,
    LOCATION,
    LOCALE
}

/**
 * Outcome of GPS-first -> device `Locale` fallback recommendation lookup (`REQ-MAP-072.2`).
 */
data class OfflineMapRecommendationResult(
    val regions: List<OfflineMapRegion>,
    val source: OfflineMapRecommendationSource,
    val prioritizedCountryIso: String?
)

/**
 * Metadata describing a known multi-region country folder on `download.mapsforge.org/maps/v5/`
 * so collapsible country groups can be browsed lazily on expand (`REQ-MAP-072.2`).
 */
data class OfflineMapCountryFolderDescriptor(
    val relativeDir: String,
    val continent: OfflineMapContinent,
    val canonicalCountry: String,
    val countryIsoCode: String
)

/**
 * Collapsible country grouping rendered in the Regional Catalog (`REQ-MAP-072.2`, `REQ-MAP-072.4`).
 *
 * Single-pack countries (`isCollapsibleGroup == false`) render as 1-tap downloadable rows;
 * multi-region countries (`isCollapsibleGroup == true`) collapse into scannable country cards.
 */
data class OfflineMapCountryGroup(
    val countryKey: String,
    val canonicalCountry: String,
    val displayCountry: String,
    val countryIsoCode: String,
    val continent: OfflineMapContinent,
    val regions: List<OfflineMapRegion>,
    val remoteSubfolderPath: String? = null,
    val isSubfolderLoaded: Boolean = true,
    val isPrioritizedForUser: Boolean = false
) {
    /** True when the country has multiple regions or a browsable remote sub-region folder. */
    val isCollapsibleGroup: Boolean
        get() = regions.size > 1 || remoteSubfolderPath != null
}

/**
 * Upstream HTTPS map mirror backing a downloadable regional pack (`REQ-MAP-072.2`, `ATT-10045`).
 */
enum class OfflineMapProvider {
    /** Contour-line-enabled Mapsforge `.map.zip` archives from Freizeitkarte (CC-BY-3.0 / Sonny). */
    FREIZEITKARTE,

    /** Worldwide Mapsforge v5 `.map` files from `download.mapsforge.org/maps/v5/`. */
    MAPSFORGE
}

/**
 * Immutable metadata entry for a downloadable Mapsforge regional `.map` / `.map.zip` pack
 * (`REQ-MAP-072.2`, `ATT-10045`).
 */
data class OfflineMapRegion(
    val id: String,
    val displayName: String,
    val continent: OfflineMapContinent,
    val country: String,
    val relativePath: String,
    val fileName: String,
    val approxSizeMb: Int,
    val boundingBox: OfflineMapBounds,
    val countryIsoCode: String = "",
    val isFullCountryPack: Boolean = false,
    val coveragePolygon: List<OfflineRouteGeoPoint> = OfflineMapCatalogPolygons.forRegionId(id),
    val provider: OfflineMapProvider = OfflineMapProvider.MAPSFORGE,
    val archiveFileName: String? = null,
    val approxExtractedSizeMb: Int = approxSizeMb
) {
    /** Canonical HTTPS mirror URL (Freizeitkarte `.map.zip` or Mapsforge v5 `.map`). */
    val downloadUrl: String
        get() = when (provider) {
            OfflineMapProvider.FREIZEITKARTE ->
                "${OfflineMapCatalog.FREIZEITKARTE_LATEST_BASE_URL}${archiveFileName.orEmpty()}"
            OfflineMapProvider.MAPSFORGE ->
                "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$relativePath"
        }

    /** True when this catalog pack includes embedded topographic contour vectors (`contour_ext`). */
    val hasContourLines: Boolean
        get() = provider == OfflineMapProvider.FREIZEITKARTE

    /** True when [downloadUrl] delivers a `.zip` archive requiring extraction to [fileName]. */
    val isZipArchive: Boolean
        get() = archiveFileName != null || OfflineMapZipExtractor.isZipUrl(downloadUrl)

    /** Estimated download size in bytes for pre-download disk-space checks. */
    val approxSizeBytes: Long
        get() = approxSizeMb.toLong() * 1024L * 1024L

    /** Estimated extracted `.map` size in bytes (used alongside [approxSizeBytes] for `.zip` packs). */
    val approxExtractedSizeBytes: Long
        get() = approxExtractedSizeMb.coerceAtLeast(approxSizeMb).toLong() * 1024L * 1024L

    /**
     * Returns `true` when ([lat], [lon]) lies inside this region's simplified boundary polygon
     * (when available), or inside its [boundingBox] for box-only regions (`REQ-MAP-074.2`,
     * `ATT-9863`).
     */
    fun containsPoint(lat: Double, lon: Double): Boolean {
        if (!boundingBox.isValid() || !boundingBox.contains(lat, lon)) {
            return false
        }
        return if (coveragePolygon.size >= MIN_POLYGON_VERTICES) {
            OfflineMapCatalogPolygons.containsPoint(lat, lon, coveragePolygon)
        } else {
            true
        }
    }

    /**
     * Effective geographic area in squared degrees using the polygon area when configured, falling
     * back to [OfflineMapBounds.areaDegSq] so narrow regional packs win tie-breaks accurately.
     */
    fun effectiveAreaDegSq(): Double =
        if (coveragePolygon.size >= MIN_POLYGON_VERTICES) {
            OfflineMapCatalogPolygons.polygonAreaDegSq(coveragePolygon)
                .takeIf { it > 0.0 } ?: boundingBox.areaDegSq()
        } else {
            boundingBox.areaDegSq()
        }

    private companion object {
        const val MIN_POLYGON_VERTICES = 3
    }

    /**
     * Clean sub-region display label when rendered nested inside its parent country accordion
     * (strips redundant prefixes like `"France — "`, `"USA — "`, `"Italy — "`, `"Canada — "`,
     * `"China — "`).
     */
    fun subRegionDisplayName(): String {
        val separators = listOf(" — ", " - ")
        for (sep in separators) {
            val idx = displayName.indexOf(sep)
            if (idx > 0 && idx + sep.length < displayName.length) {
                val prefix = displayName.substring(0, idx).trim()
                if (prefix.equals(country, ignoreCase = true) ||
                    (countryIsoCode.equals("US", ignoreCase = true) && prefix.equals("USA", ignoreCase = true)) ||
                    (countryIsoCode.equals("GB", ignoreCase = true) && prefix.equals("UK", ignoreCase = true))
                ) {
                    return displayName.substring(idx + sep.length).trim()
                }
            }
        }
        return displayName
    }
}

/**
 * Bundled static fallback catalog, WGS84 bounding-box index, URL mirror validator, localized
 * country grouping/sorting engine, and GPS -> Locale fallback recommender for official Mapsforge v5
 * vector `.map` regions (`REQ-MAP-072.2`, `ATT-8174`, `ATT-9771`).
 *
 * Works offline out-of-the-box and seamlessly merges with dynamically discovered entries from
 * [OfflineMapDirectoryBrowser] for full worldwide coverage on `https://download.mapsforge.org/maps/v5/`.
 */
object OfflineMapCatalog {
    const val MAPSFORGE_V5_BASE_URL = "https://download.mapsforge.org/maps/v5/"
    const val FREIZEITKARTE_LATEST_BASE_URL = OfflineMapFreizeitkarteSpecs.LATEST_BASE_URL

    private val ALLOWED_PATH_REGEX = Regex("^[a-z0-9/_-]+\\.map$")
    private val ALLOWED_DIR_PATH_REGEX = Regex("^([a-z0-9_-]+/){1,3}$")

    /**
     * Authoritative static regional registry retained as offline fallback and WGS84 bounding-box
     * index for GPS recommendations and pre-ride route coverage checks (`ATT-8172`, `ATT-10045`).
     * German federal states and covered European countries resolve to contour-line-enabled
     * Freizeitkarte `.map.zip` archives via [OfflineMapFreizeitkarteSpecs.applyContourOverrides].
     */
    val ALL_REGIONS: List<OfflineMapRegion> = OfflineMapFreizeitkarteSpecs.applyContourOverrides(listOf(
        // --- Europe: Germany (all 16 Bundeslaender) ---
        OfflineMapRegion(
            id = "de_baden_wuerttemberg",
            displayName = "Baden-Württemberg",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/baden-wuerttemberg.map",
            fileName = "baden-wuerttemberg.map",
            approxSizeMb = 440,
            boundingBox = OfflineMapBounds(47.53, 7.51, 49.79, 10.50),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_bayern",
            displayName = "Bayern",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/bayern.map",
            fileName = "bayern.map",
            approxSizeMb = 620,
            boundingBox = OfflineMapBounds(47.27, 8.97, 50.56, 13.84),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_berlin",
            displayName = "Berlin",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/berlin.map",
            fileName = "berlin.map",
            approxSizeMb = 65,
            boundingBox = OfflineMapBounds(52.34, 13.09, 52.68, 13.76),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_brandenburg",
            displayName = "Brandenburg",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/brandenburg.map",
            fileName = "brandenburg.map",
            approxSizeMb = 210,
            boundingBox = OfflineMapBounds(51.36, 11.27, 53.56, 14.77),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_bremen",
            displayName = "Bremen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/bremen.map",
            fileName = "bremen.map",
            approxSizeMb = 18,
            boundingBox = OfflineMapBounds(53.01, 8.48, 53.61, 8.99),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_hamburg",
            displayName = "Hamburg",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/hamburg.map",
            fileName = "hamburg.map",
            approxSizeMb = 38,
            boundingBox = OfflineMapBounds(53.39, 9.73, 53.74, 10.33),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_hessen",
            displayName = "Hessen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/hessen.map",
            fileName = "hessen.map",
            approxSizeMb = 260,
            boundingBox = OfflineMapBounds(49.39, 7.77, 51.66, 10.24),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_mecklenburg_vorpommern",
            displayName = "Mecklenburg-Vorpommern",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/mecklenburg-vorpommern.map",
            fileName = "mecklenburg-vorpommern.map",
            approxSizeMb = 120,
            boundingBox = OfflineMapBounds(53.11, 10.59, 54.68, 14.41),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_niedersachsen",
            displayName = "Niedersachsen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/niedersachsen.map",
            fileName = "niedersachsen.map",
            approxSizeMb = 390,
            boundingBox = OfflineMapBounds(51.29, 6.65, 53.89, 11.60),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_nordrhein_westfalen",
            displayName = "Nordrhein-Westfalen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/nordrhein-westfalen.map",
            fileName = "nordrhein-westfalen.map",
            approxSizeMb = 560,
            boundingBox = OfflineMapBounds(50.32, 5.87, 52.53, 9.46),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_rheinland_pfalz",
            displayName = "Rheinland-Pfalz",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/rheinland-pfalz.map",
            fileName = "rheinland-pfalz.map",
            approxSizeMb = 200,
            boundingBox = OfflineMapBounds(48.97, 6.11, 50.94, 8.51),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_saarland",
            displayName = "Saarland",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/saarland.map",
            fileName = "saarland.map",
            approxSizeMb = 45,
            boundingBox = OfflineMapBounds(49.11, 6.36, 49.64, 7.40),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_sachsen",
            displayName = "Sachsen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/sachsen.map",
            fileName = "sachsen.map",
            approxSizeMb = 205,
            boundingBox = OfflineMapBounds(50.17, 11.87, 51.68, 15.04),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_sachsen_anhalt",
            displayName = "Sachsen-Anhalt",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/sachsen-anhalt.map",
            fileName = "sachsen-anhalt.map",
            approxSizeMb = 130,
            boundingBox = OfflineMapBounds(50.94, 10.56, 53.04, 13.19),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_schleswig_holstein",
            displayName = "Schleswig-Holstein",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/schleswig-holstein.map",
            fileName = "schleswig-holstein.map",
            approxSizeMb = 155,
            boundingBox = OfflineMapBounds(53.36, 8.31, 55.06, 11.31),
            countryIsoCode = "DE"
        ),
        OfflineMapRegion(
            id = "de_thueringen",
            displayName = "Thüringen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/thueringen.map",
            fileName = "thueringen.map",
            approxSizeMb = 120,
            boundingBox = OfflineMapBounds(50.20, 9.88, 51.65, 12.65),
            countryIsoCode = "DE"
        ),

        // --- Europe: DACH & Major European Countries ---
        OfflineMapRegion(
            id = "eu_andorra",
            displayName = "Andorra",
            continent = OfflineMapContinent.EUROPE,
            country = "Andorra",
            relativePath = "europe/andorra.map",
            fileName = "andorra.map",
            approxSizeMb = 4,
            boundingBox = OfflineMapBounds(42.42, 1.41, 42.66, 1.79),
            countryIsoCode = "AD",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_austria",
            displayName = "Austria",
            continent = OfflineMapContinent.EUROPE,
            country = "Austria",
            relativePath = "europe/austria.map",
            fileName = "austria.map",
            approxSizeMb = 530,
            boundingBox = OfflineMapBounds(46.37, 9.53, 49.02, 17.16),
            countryIsoCode = "AT",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_switzerland",
            displayName = "Switzerland",
            continent = OfflineMapContinent.EUROPE,
            country = "Switzerland",
            relativePath = "europe/switzerland.map",
            fileName = "switzerland.map",
            approxSizeMb = 350,
            boundingBox = OfflineMapBounds(45.82, 5.96, 47.81, 10.49),
            countryIsoCode = "CH",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_liechtenstein",
            displayName = "Liechtenstein",
            continent = OfflineMapContinent.EUROPE,
            country = "Liechtenstein",
            relativePath = "europe/liechtenstein.map",
            fileName = "liechtenstein.map",
            approxSizeMb = 3,
            boundingBox = OfflineMapBounds(47.05, 9.47, 47.27, 9.64),
            countryIsoCode = "LI",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_monaco",
            displayName = "Monaco",
            continent = OfflineMapContinent.EUROPE,
            country = "Monaco",
            relativePath = "europe/monaco.map",
            fileName = "monaco.map",
            approxSizeMb = 1,
            boundingBox = OfflineMapBounds(43.72, 7.40, 43.76, 7.45),
            countryIsoCode = "MC",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_belgium",
            displayName = "Belgium",
            continent = OfflineMapContinent.EUROPE,
            country = "Belgium",
            relativePath = "europe/belgium.map",
            fileName = "belgium.map",
            approxSizeMb = 370,
            boundingBox = OfflineMapBounds(49.50, 2.54, 51.51, 6.41),
            countryIsoCode = "BE",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_netherlands",
            displayName = "Netherlands",
            continent = OfflineMapContinent.EUROPE,
            country = "Netherlands",
            relativePath = "europe/netherlands.map",
            fileName = "netherlands.map",
            approxSizeMb = 680,
            boundingBox = OfflineMapBounds(50.75, 3.36, 53.56, 7.23),
            countryIsoCode = "NL",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_luxembourg",
            displayName = "Luxembourg",
            continent = OfflineMapContinent.EUROPE,
            country = "Luxembourg",
            relativePath = "europe/luxembourg.map",
            fileName = "luxembourg.map",
            approxSizeMb = 25,
            boundingBox = OfflineMapBounds(49.45, 5.73, 50.18, 6.53),
            countryIsoCode = "LU",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_france_alps",
            displayName = "France — Rhône-Alpes",
            continent = OfflineMapContinent.EUROPE,
            country = "France",
            relativePath = "europe/france/rhone-alpes.map",
            fileName = "rhone-alpes.map",
            approxSizeMb = 520,
            boundingBox = OfflineMapBounds(44.12, 3.69, 46.52, 7.19),
            countryIsoCode = "FR"
        ),
        OfflineMapRegion(
            id = "eu_france_alsace",
            displayName = "France — Alsace",
            continent = OfflineMapContinent.EUROPE,
            country = "France",
            relativePath = "europe/france/alsace.map",
            fileName = "alsace.map",
            approxSizeMb = 140,
            boundingBox = OfflineMapBounds(47.42, 6.84, 49.08, 8.23),
            countryIsoCode = "FR"
        ),
        OfflineMapRegion(
            id = "eu_france_ile_de_france",
            displayName = "France — Île-de-France",
            continent = OfflineMapContinent.EUROPE,
            country = "France",
            relativePath = "europe/france/ile-de-france.map",
            fileName = "france-ile-de-france.map",
            approxSizeMb = 201,
            boundingBox = OfflineMapBounds(48.12, 1.45, 49.24, 3.56),
            countryIsoCode = "FR"
        ),
        OfflineMapRegion(
            id = "eu_france_paca",
            displayName = "France — Provence-Alpes-Côte d'Azur",
            continent = OfflineMapContinent.EUROPE,
            country = "France",
            relativePath = "europe/france/provence-alpes-cote-d-azur.map",
            fileName = "france-provence-alpes-cote-d-azur.map",
            approxSizeMb = 234,
            boundingBox = OfflineMapBounds(43.00, 4.23, 45.13, 7.65),
            countryIsoCode = "FR"
        ),
        OfflineMapRegion(
            id = "eu_italy_nord_est",
            displayName = "Italy — North-East (Alps / Dolomites)",
            continent = OfflineMapContinent.EUROPE,
            country = "Italy",
            relativePath = "europe/italy/nord-est.map",
            fileName = "italy-nord-est.map",
            approxSizeMb = 490,
            boundingBox = OfflineMapBounds(43.74, 9.20, 47.09, 13.92),
            countryIsoCode = "IT"
        ),
        OfflineMapRegion(
            id = "eu_italy_nord_ovest",
            displayName = "Italy — North-West",
            continent = OfflineMapContinent.EUROPE,
            country = "Italy",
            relativePath = "europe/italy/nord-ovest.map",
            fileName = "italy-nord-ovest.map",
            approxSizeMb = 440,
            boundingBox = OfflineMapBounds(43.78, 6.63, 46.63, 11.43),
            countryIsoCode = "IT"
        ),
        OfflineMapRegion(
            id = "eu_italy_centro",
            displayName = "Italy — Centro",
            continent = OfflineMapContinent.EUROPE,
            country = "Italy",
            relativePath = "europe/italy/centro.map",
            fileName = "italy-centro.map",
            approxSizeMb = 287,
            boundingBox = OfflineMapBounds(41.19, 9.69, 44.47, 13.92),
            countryIsoCode = "IT"
        ),
        OfflineMapRegion(
            id = "eu_italy_sud",
            displayName = "Italy — Sud",
            continent = OfflineMapContinent.EUROPE,
            country = "Italy",
            relativePath = "europe/italy/sud.map",
            fileName = "italy-sud.map",
            approxSizeMb = 325,
            boundingBox = OfflineMapBounds(37.92, 13.76, 42.90, 18.52),
            countryIsoCode = "IT"
        ),
        OfflineMapRegion(
            id = "eu_italy_isole",
            displayName = "Italy — Isole (Sicily / Sardinia)",
            continent = OfflineMapContinent.EUROPE,
            country = "Italy",
            relativePath = "europe/italy/isole.map",
            fileName = "italy-isole.map",
            approxSizeMb = 176,
            boundingBox = OfflineMapBounds(36.64, 8.13, 41.31, 15.66),
            countryIsoCode = "IT"
        ),
        OfflineMapRegion(
            id = "eu_spain",
            displayName = "Spain",
            continent = OfflineMapContinent.EUROPE,
            country = "Spain",
            relativePath = "europe/spain.map",
            fileName = "spain.map",
            approxSizeMb = 890,
            boundingBox = OfflineMapBounds(35.95, -9.30, 43.79, 4.33),
            countryIsoCode = "ES",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_portugal",
            displayName = "Portugal",
            continent = OfflineMapContinent.EUROPE,
            country = "Portugal",
            relativePath = "europe/portugal.map",
            fileName = "portugal.map",
            approxSizeMb = 210,
            boundingBox = OfflineMapBounds(36.96, -9.50, 42.15, -6.19),
            countryIsoCode = "PT",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_czech_republic",
            displayName = "Czech Republic",
            continent = OfflineMapContinent.EUROPE,
            country = "Czech Republic",
            relativePath = "europe/czech-republic.map",
            fileName = "czech-republic.map",
            approxSizeMb = 540,
            boundingBox = OfflineMapBounds(48.55, 12.09, 51.06, 18.86),
            countryIsoCode = "CZ",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_poland",
            displayName = "Poland",
            continent = OfflineMapContinent.EUROPE,
            country = "Poland",
            relativePath = "europe/poland.map",
            fileName = "poland.map",
            approxSizeMb = 1150,
            boundingBox = OfflineMapBounds(49.00, 14.12, 54.84, 24.15),
            countryIsoCode = "PL",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_denmark",
            displayName = "Denmark",
            continent = OfflineMapContinent.EUROPE,
            country = "Denmark",
            relativePath = "europe/denmark.map",
            fileName = "denmark.map",
            approxSizeMb = 290,
            boundingBox = OfflineMapBounds(54.56, 8.07, 57.75, 15.19),
            countryIsoCode = "DK",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_norway",
            displayName = "Norway",
            continent = OfflineMapContinent.EUROPE,
            country = "Norway",
            relativePath = "europe/norway.map",
            fileName = "norway.map",
            approxSizeMb = 760,
            boundingBox = OfflineMapBounds(57.96, 4.50, 71.19, 31.17),
            countryIsoCode = "NO",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_sweden",
            displayName = "Sweden",
            continent = OfflineMapContinent.EUROPE,
            country = "Sweden",
            relativePath = "europe/sweden.map",
            fileName = "sweden.map",
            approxSizeMb = 620,
            boundingBox = OfflineMapBounds(55.34, 10.96, 69.06, 24.17),
            countryIsoCode = "SE",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_slovenia",
            displayName = "Slovenia",
            continent = OfflineMapContinent.EUROPE,
            country = "Slovenia",
            relativePath = "europe/slovenia.map",
            fileName = "slovenia.map",
            approxSizeMb = 155,
            boundingBox = OfflineMapBounds(45.42, 13.38, 46.88, 16.61),
            countryIsoCode = "SI",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_croatia",
            displayName = "Croatia",
            continent = OfflineMapContinent.EUROPE,
            country = "Croatia",
            relativePath = "europe/croatia.map",
            fileName = "croatia.map",
            approxSizeMb = 150,
            boundingBox = OfflineMapBounds(42.39, 13.49, 46.55, 19.45),
            countryIsoCode = "HR",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_great_britain",
            displayName = "Great Britain",
            continent = OfflineMapContinent.EUROPE,
            country = "United Kingdom",
            relativePath = "europe/great-britain.map",
            fileName = "great-britain.map",
            approxSizeMb = 1120,
            boundingBox = OfflineMapBounds(49.96, -8.18, 60.86, 1.77),
            countryIsoCode = "GB",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_ireland",
            displayName = "Ireland & Northern Ireland",
            continent = OfflineMapContinent.EUROPE,
            country = "Ireland",
            relativePath = "europe/ireland-and-northern-ireland.map",
            fileName = "ireland-and-northern-ireland.map",
            approxSizeMb = 323,
            boundingBox = OfflineMapBounds(51.42, -10.48, 55.38, -5.43),
            countryIsoCode = "IE",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "eu_greece",
            displayName = "Greece",
            continent = OfflineMapContinent.EUROPE,
            country = "Greece",
            relativePath = "europe/greece.map",
            fileName = "greece.map",
            approxSizeMb = 215,
            boundingBox = OfflineMapBounds(34.80, 19.37, 41.75, 29.65),
            countryIsoCode = "GR",
            isFullCountryPack = true
        ),

        // --- North America ---
        OfflineMapRegion(
            id = "na_us_california",
            displayName = "USA — California",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/california.map",
            fileName = "california.map",
            approxSizeMb = 720,
            boundingBox = OfflineMapBounds(32.53, -124.41, 42.01, -114.13),
            countryIsoCode = "US"
        ),
        OfflineMapRegion(
            id = "na_us_colorado",
            displayName = "USA — Colorado",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/colorado.map",
            fileName = "colorado.map",
            approxSizeMb = 240,
            boundingBox = OfflineMapBounds(36.99, -109.06, 41.00, -102.04),
            countryIsoCode = "US"
        ),
        OfflineMapRegion(
            id = "na_us_florida",
            displayName = "USA — Florida",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/florida.map",
            fileName = "us-florida.map",
            approxSizeMb = 637,
            boundingBox = OfflineMapBounds(24.52, -87.63, 31.00, -80.03),
            countryIsoCode = "US"
        ),
        OfflineMapRegion(
            id = "na_us_new_york",
            displayName = "USA — New York",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/new-york.map",
            fileName = "new-york.map",
            approxSizeMb = 340,
            boundingBox = OfflineMapBounds(40.49, -79.76, 45.02, -71.85),
            countryIsoCode = "US"
        ),
        OfflineMapRegion(
            id = "na_us_texas",
            displayName = "USA — Texas",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/texas.map",
            fileName = "us-texas.map",
            approxSizeMb = 569,
            boundingBox = OfflineMapBounds(25.84, -106.65, 36.50, -93.51),
            countryIsoCode = "US"
        ),
        OfflineMapRegion(
            id = "na_us_washington",
            displayName = "USA — Washington",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/washington.map",
            fileName = "us-washington.map",
            approxSizeMb = 281,
            boundingBox = OfflineMapBounds(45.54, -124.76, 49.00, -116.92),
            countryIsoCode = "US"
        ),
        OfflineMapRegion(
            id = "na_ca_british_columbia",
            displayName = "Canada — British Columbia",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "Canada",
            relativePath = "north-america/canada/british-columbia.map",
            fileName = "british-columbia.map",
            approxSizeMb = 310,
            boundingBox = OfflineMapBounds(48.30, -139.06, 60.00, -114.05),
            countryIsoCode = "CA"
        ),
        OfflineMapRegion(
            id = "na_mexico",
            displayName = "Mexico",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "Mexico",
            relativePath = "north-america/mexico.map",
            fileName = "mexico.map",
            approxSizeMb = 686,
            boundingBox = OfflineMapBounds(14.53, -117.13, 32.72, -86.71),
            countryIsoCode = "MX",
            isFullCountryPack = true
        ),

        // --- South America ---
        OfflineMapRegion(
            id = "sa_argentina",
            displayName = "Argentina",
            continent = OfflineMapContinent.SOUTH_AMERICA,
            country = "Argentina",
            relativePath = "south-america/argentina.map",
            fileName = "argentina.map",
            approxSizeMb = 542,
            boundingBox = OfflineMapBounds(-55.06, -73.56, -21.78, -53.64),
            countryIsoCode = "AR",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "sa_brazil",
            displayName = "Brazil",
            continent = OfflineMapContinent.SOUTH_AMERICA,
            country = "Brazil",
            relativePath = "south-america/brazil.map",
            fileName = "brazil.map",
            approxSizeMb = 1280,
            boundingBox = OfflineMapBounds(-33.75, -73.99, 5.27, -34.79),
            countryIsoCode = "BR",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "sa_chile",
            displayName = "Chile",
            continent = OfflineMapContinent.SOUTH_AMERICA,
            country = "Chile",
            relativePath = "south-america/chile.map",
            fileName = "chile.map",
            approxSizeMb = 210,
            boundingBox = OfflineMapBounds(-55.98, -75.64, -17.50, -66.42),
            countryIsoCode = "CL",
            isFullCountryPack = true
        ),

        // --- Asia ---
        OfflineMapRegion(
            id = "as_china_beijing",
            displayName = "China — Beijing",
            continent = OfflineMapContinent.ASIA,
            country = "China",
            relativePath = "asia/china/beijing.map",
            fileName = "china-beijing.map",
            approxSizeMb = 34,
            boundingBox = OfflineMapBounds(39.44, 115.42, 41.06, 117.51),
            countryIsoCode = "CN"
        ),
        OfflineMapRegion(
            id = "as_china_shanghai",
            displayName = "China — Shanghai",
            continent = OfflineMapContinent.ASIA,
            country = "China",
            relativePath = "asia/china/shanghai.map",
            fileName = "china-shanghai.map",
            approxSizeMb = 28,
            boundingBox = OfflineMapBounds(30.67, 120.85, 31.87, 122.12),
            countryIsoCode = "CN"
        ),
        OfflineMapRegion(
            id = "as_china_guangdong",
            displayName = "China — Guangdong",
            continent = OfflineMapContinent.ASIA,
            country = "China",
            relativePath = "asia/china/guangdong.map",
            fileName = "china-guangdong.map",
            approxSizeMb = 169,
            boundingBox = OfflineMapBounds(20.22, 109.66, 25.52, 117.31),
            countryIsoCode = "CN"
        ),
        OfflineMapRegion(
            id = "as_india",
            displayName = "India",
            continent = OfflineMapContinent.ASIA,
            country = "India",
            relativePath = "asia/india.map",
            fileName = "india.map",
            approxSizeMb = 1552,
            boundingBox = OfflineMapBounds(6.75, 68.18, 35.51, 97.40),
            countryIsoCode = "IN",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "as_japan",
            displayName = "Japan",
            continent = OfflineMapContinent.ASIA,
            country = "Japan",
            relativePath = "asia/japan.map",
            fileName = "japan.map",
            approxSizeMb = 1480,
            boundingBox = OfflineMapBounds(24.04, 122.93, 45.55, 145.82),
            countryIsoCode = "JP",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "as_south_korea",
            displayName = "South Korea",
            continent = OfflineMapContinent.ASIA,
            country = "South Korea",
            relativePath = "asia/south-korea.map",
            fileName = "south-korea.map",
            approxSizeMb = 262,
            boundingBox = OfflineMapBounds(33.11, 125.07, 38.61, 129.58),
            countryIsoCode = "KR",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "as_taiwan",
            displayName = "Taiwan",
            continent = OfflineMapContinent.ASIA,
            country = "Taiwan",
            relativePath = "asia/taiwan.map",
            fileName = "taiwan.map",
            approxSizeMb = 145,
            boundingBox = OfflineMapBounds(21.89, 120.03, 25.30, 122.01),
            countryIsoCode = "TW",
            isFullCountryPack = true
        ),

        // --- Africa ---
        OfflineMapRegion(
            id = "af_south_africa",
            displayName = "South Africa & Lesotho",
            continent = OfflineMapContinent.AFRICA,
            country = "South Africa",
            relativePath = "africa/south-africa-and-lesotho.map",
            fileName = "south-africa-and-lesotho.map",
            approxSizeMb = 290,
            boundingBox = OfflineMapBounds(-34.84, 16.45, -22.13, 32.89),
            countryIsoCode = "ZA",
            isFullCountryPack = true
        ),

        // --- Australia & Oceania ---
        OfflineMapRegion(
            id = "oc_australia",
            displayName = "Australia",
            continent = OfflineMapContinent.OCEANIA,
            country = "Australia",
            relativePath = "australia-oceania/australia.map",
            fileName = "australia.map",
            approxSizeMb = 890,
            boundingBox = OfflineMapBounds(-43.64, 113.15, -10.68, 153.64),
            countryIsoCode = "AU",
            isFullCountryPack = true
        ),
        OfflineMapRegion(
            id = "oc_new_zealand",
            displayName = "New Zealand",
            continent = OfflineMapContinent.OCEANIA,
            country = "New Zealand",
            relativePath = "australia-oceania/new-zealand-1.map",
            fileName = "new-zealand-1.map",
            approxSizeMb = 220,
            boundingBox = OfflineMapBounds(-47.29, 166.43, -34.39, 178.57),
            countryIsoCode = "NZ",
            isFullCountryPack = true
        )
    ))

    /**
     * Known multi-region country folders published under `https://download.mapsforge.org/maps/v5/`.
     * Used as offline-known descriptors and lazy subfolder expansion targets (`REQ-MAP-072.2`).
     */
    val KNOWN_COUNTRY_SUBFOLDERS: List<OfflineMapCountryFolderDescriptor> = listOf(
        OfflineMapCountryFolderDescriptor("europe/france/", OfflineMapContinent.EUROPE, "France", "FR"),
        OfflineMapCountryFolderDescriptor("europe/germany/", OfflineMapContinent.EUROPE, "Germany", "DE"),
        OfflineMapCountryFolderDescriptor("europe/italy/", OfflineMapContinent.EUROPE, "Italy", "IT"),
        OfflineMapCountryFolderDescriptor("europe/netherlands/", OfflineMapContinent.EUROPE, "Netherlands", "NL"),
        OfflineMapCountryFolderDescriptor("europe/spain/", OfflineMapContinent.EUROPE, "Spain", "ES"),
        OfflineMapCountryFolderDescriptor("europe/united-kingdom/", OfflineMapContinent.EUROPE, "United Kingdom", "GB"),
        OfflineMapCountryFolderDescriptor("russia/", OfflineMapContinent.EUROPE, "Russia", "RU"),
        OfflineMapCountryFolderDescriptor("north-america/canada/", OfflineMapContinent.NORTH_AMERICA, "Canada", "CA"),
        OfflineMapCountryFolderDescriptor("north-america/us/", OfflineMapContinent.NORTH_AMERICA, "United States", "US"),
        OfflineMapCountryFolderDescriptor("south-america/brazil/", OfflineMapContinent.SOUTH_AMERICA, "Brazil", "BR"),
        OfflineMapCountryFolderDescriptor("asia/china/", OfflineMapContinent.ASIA, "China", "CN"),
        OfflineMapCountryFolderDescriptor("asia/india/", OfflineMapContinent.ASIA, "India", "IN"),
        OfflineMapCountryFolderDescriptor("asia/indonesia/", OfflineMapContinent.ASIA, "Indonesia", "ID"),
        OfflineMapCountryFolderDescriptor("asia/japan/", OfflineMapContinent.ASIA, "Japan", "JP")
    )

    private val byId: Map<String, OfflineMapRegion> = ALL_REGIONS.associateBy { it.id }
    private val byFileName: Map<String, OfflineMapRegion> =
        ALL_REGIONS.associateBy { it.fileName.lowercase(Locale.ROOT) }
    private val byRelativePath: Map<String, OfflineMapRegion> =
        ALL_REGIONS.associateBy { it.relativePath.lowercase(Locale.ROOT) }

    /** Maps normalized English country names from JVM ISO registry -> ISO-3166-1 alpha-2 code. */
    private val isoByNormalizedEnglishName: Map<String, String> by lazy {
        val map = HashMap<String, String>(280)
        for (iso in Locale.getISOCountries()) {
            val upper = iso.uppercase(Locale.ROOT)
            val english = Locale.Builder().setRegion(upper).build().getDisplayCountry(Locale.ENGLISH)
            val normalized = normalizeSlugKey(english)
            if (normalized.isNotEmpty()) {
                map[normalized] = upper
            }
        }
        // Mapsforge v5 slug aliases that differ from ICU English display country strings
        map["us"] = "US"
        map["usa"] = "US"
        map["united-states"] = "US"
        map["united-kingdom"] = "GB"
        map["great-britain"] = "GB"
        map["uk"] = "GB"
        map["czech-republic"] = "CZ"
        map["czechia"] = "CZ"
        map["bosnia-herzegovina"] = "BA"
        map["macedonia"] = "MK"
        map["north-macedonia"] = "MK"
        map["ireland-and-northern-ireland"] = "IE"
        map["south-africa-and-lesotho"] = "ZA"
        map["south-korea"] = "KR"
        map["north-korea"] = "KP"
        map["russia"] = "RU"
        map["russian-federation"] = "RU"
        map["china"] = "CN"
        map["taiwan"] = "TW"
        map["vietnam"] = "VN"
        map["turkey"] = "TR"
        map["turkiye"] = "TR"
        map["myanmar"] = "MM"
        map["east-timor"] = "TL"
        map["israel-and-palestine"] = "IL"
        map["gcc-states"] = "AE"
        map["malaysia-singapore-brunei"] = "MY"
        map["senegal-and-gambia"] = "SN"
        map["haiti-and-domrep"] = "DO"
        map["ivory-coast"] = "CI"
        map["congo-democratic-republic"] = "CD"
        map["congo-brazzaville"] = "CG"
        map["congo-republic-brazzaville"] = "CG"
        map["comores"] = "KM"
        map["wallis-et-futuna"] = "WF"
        map["cape-verde"] = "CV"
        map["swaziland"] = "SZ"
        map["polynesie-francaise"] = "PF"
        map["new-zealand"] = "NZ"
        map["faroe-islands"] = "FO"
        map["isle-of-man"] = "IM"
        map["guernsey-jersey"] = "GB"
        map["azores"] = "PT"
        map["canary-islands"] = "ES"
        map["kosovo"] = "XK"
        map
    }

    /**
     * Non-mainland territorial island/dependency packs that share an ISO-2 country code with a
     * mainland `.map` pack (`portugal.map`, `spain.map`, `great-britain.map`) and MUST NOT be
     * marked `isFullCountryPack = true` (`ATT-9771` Bounce 1/5).
     */
    private val TERRITORIAL_SUB_REGION_SLUGS: Set<String> = setOf(
        "azores",
        "canary-islands",
        "guernsey-jersey"
    )

    /** Returns `true` when [slug] represents an outlying island/territory rather than the full mainland country. */
    @JvmStatic
    fun isTerritorialSubRegionSlug(slug: String): Boolean =
        normalizeSlugKey(slug.removeSuffix(".map")) in TERRITORIAL_SUB_REGION_SLUGS

    /** Primary language -> ordered preferred ISO-2 country list when `Locale.country` is empty. */
    private val languageToPreferredCountryIsos: Map<String, List<String>> = mapOf(
        "de" to listOf("DE", "AT", "CH"),
        "fr" to listOf("FR", "BE", "CH", "CA"),
        "it" to listOf("IT", "CH"),
        "es" to listOf("ES", "MX", "AR", "CL", "CO"),
        "pt" to listOf("PT", "BR"),
        "nl" to listOf("NL", "BE"),
        "pl" to listOf("PL"),
        "ja" to listOf("JP"),
        "zh" to listOf("CN", "TW"),
        "en" to listOf("US", "GB", "CA", "AU", "NZ"),
        "ru" to listOf("RU"),
        "ko" to listOf("KR"),
        "sv" to listOf("SE"),
        "nb" to listOf("NO"),
        "nn" to listOf("NO"),
        "no" to listOf("NO"),
        "da" to listOf("DK"),
        "cs" to listOf("CZ"),
        "sl" to listOf("SI"),
        "hr" to listOf("HR"),
        "el" to listOf("GR"),
        "tr" to listOf("TR"),
        "hi" to listOf("IN"),
        "id" to listOf("ID")
    )

    private val validIsoCountries: Set<String> by lazy {
        Locale.getISOCountries().map { it.uppercase(Locale.ROOT) }.toSet()
    }

    /**
     * Validates that [url] strictly targets an official trusted HTTPS offline map mirror
     * (`download.mapsforge.org/maps/v5/` `.map` OR `download.freizeitkarte-osm.de/android/latest/` `.map.zip`)
     * without path traversal, query injection, or plaintext HTTP downgrade (`REQ-MAP-072.2`, `ATT-10045`).
     */
    @JvmStatic
    fun isTrustedMapsforgeUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (isTrustedFreizeitkarteUrl(url)) return true
        if (!url.startsWith(MAPSFORGE_V5_BASE_URL)) return false
        val rel = url.removePrefix(MAPSFORGE_V5_BASE_URL)
        if (rel.isBlank() || rel.contains("..") || rel.contains("//")) return false
        return ALLOWED_PATH_REGEX.matches(rel)
    }

    /** Validates an HTTPS contour-enabled Freizeitkarte `.map.zip` archive URL (`ATT-10045`). */
    @JvmStatic
    fun isTrustedFreizeitkarteUrl(url: String?): Boolean =
        OfflineMapFreizeitkarteSpecs.isTrustedArchiveUrl(url)

    /**
     * Validates that [url] strictly targets an official HTTPS catalog directory index
     * (`https://download.mapsforge.org/maps/v5/` with up to 3 lowercase sub-folder segments, or
     * `https://download.freizeitkarte-osm.de/android/latest/`) without path traversal, query
     * injection, or plaintext HTTP downgrade (`REQ-MAP-072.2`, `ATT-10045`).
     */
    @JvmStatic
    fun isTrustedMapsforgeDirectoryUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (url == FREIZEITKARTE_LATEST_BASE_URL) return true
        if (!url.startsWith(MAPSFORGE_V5_BASE_URL)) return false
        val rel = url.removePrefix(MAPSFORGE_V5_BASE_URL)
        if (rel.isEmpty()) return true
        if (rel.contains("..") || rel.contains("//")) return false
        return ALLOWED_DIR_PATH_REGEX.matches(rel)
    }

    val TRUSTED_MAP_MIRROR_HOSTS: Set<String> = setOf("download.mapsforge.org", "download.freizeitkarte-osm.de")

    /** Returns `true` iff [host] is an allowlisted official offline map mirror host (`REQ-MAP-087.4`). */
    @JvmStatic
    fun isTrustedMapMirrorHost(host: String?): Boolean =
        host?.trim()?.lowercase(Locale.ROOT)?.let { it in TRUSTED_MAP_MIRROR_HOSTS } == true

    /** Returns `true` iff [scheme]/[host] stays strictly HTTPS on a trusted map mirror (`REQ-MAP-087.4`). */
    @JvmStatic
    fun isTrustedMapRedirectUrl(scheme: String?, host: String?): Boolean =
        scheme.equals("https", ignoreCase = true) && isTrustedMapMirrorHost(host)

    /** Finds a static catalog region by its stable [id]. */
    @JvmStatic
    fun findById(id: String?): OfflineMapRegion? = id?.let { byId[it] }

    /** Finds a static catalog region matching an installed [fileName] (case-insensitive). */
    @JvmStatic
    fun findByFileName(fileName: String?): OfflineMapRegion? =
        fileName?.lowercase(Locale.ROOT)?.let { byFileName[it] }

    /** Finds a static catalog region matching its Mapsforge [relativePath] (case-insensitive). */
    @JvmStatic
    fun findByRelativePath(relativePath: String?): OfflineMapRegion? =
        relativePath?.trim()?.lowercase(Locale.ROOT)?.let { byRelativePath[it] }

    /** Resolves an ISO-3166-1 alpha-2 country code for a Mapsforge folder/file slug, or `""`. */
    @JvmStatic
    fun resolveCountryIsoForSlug(slug: String): String {
        val cleaned = slug.removeSuffix(".map")
            .replace(Regex("-\\d+$"), "")
            .trim()
        val key = normalizeSlugKey(cleaned)
        if (key.isEmpty()) return ""
        return isoByNormalizedEnglishName[key].orEmpty()
    }

    /**
     * Returns the localized display name for a country (using ICU `Locale("", iso)` when an ISO-2
     * code is known), falling back cleanly to [canonicalCountry].
     */
    @JvmStatic
    fun localizedCountryName(
        canonicalCountry: String,
        countryIsoCode: String,
        locale: Locale = Locale.getDefault()
    ): String {
        val iso = countryIsoCode.trim().uppercase(Locale.ROOT)
        if (iso.length == 2 && iso in validIsoCountries) {
            val localized = Locale.Builder().setRegion(iso).build().getDisplayCountry(locale)
            if (localized.isNotBlank() && !localized.equals(iso, ignoreCase = true)) {
                return localized
            }
        }
        return canonicalCountry
    }

    /**
     * Resolves an ordered preference list of ISO-2 country codes for [locale]:
     * 1. Explicit `locale.country` (if valid 2-letter ISO code),
     * 2. Primary countries associated with `locale.language` (e.g. `de` -> `DE/AT/CH`, `ja` -> `JP`).
     */
    @JvmStatic
    fun resolvePreferredCountryIsosForLocale(locale: Locale = Locale.getDefault()): List<String> {
        val result = LinkedHashSet<String>()
        val country = locale.country.trim().uppercase(Locale.ROOT)
        if (country.length == 2 && country in validIsoCountries) {
            result.add(country)
        }
        val lang = locale.language.trim().lowercase(Locale.ROOT)
        languageToPreferredCountryIsos[lang]?.forEach { result.add(it) }
        return result.toList()
    }

    /**
     * Recommends regional `.map` packs covering ([latitude], [longitude]), prioritized by
     * smallest geographic area first so specific federal states appear ahead of wider regions.
     */
    @JvmStatic
    fun recommendRegionsForLocation(
        latitude: Double,
        longitude: Double,
        maxResults: Int = 4,
        catalogRegions: List<OfflineMapRegion> = ALL_REGIONS
    ): List<OfflineMapRegion> {
        if (!latitude.isFinite() || !longitude.isFinite()) return emptyList()
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return emptyList()
        if (kotlin.math.abs(latitude) < 1e-5 && kotlin.math.abs(longitude) < 1e-5) {
            // Reject null-island (0.0, 0.0) per Coding Standards §5.9
            return emptyList()
        }
        val polygonMatches = catalogRegions
            .filter { it.containsPoint(latitude, longitude) }
            .sortedBy { it.effectiveAreaDegSq() }
        val resolved = if (polygonMatches.isNotEmpty()) {
            polygonMatches
        } else {
            catalogRegions
                .filter { it.boundingBox.isValid() && it.boundingBox.contains(latitude, longitude) }
                .sortedBy { it.effectiveAreaDegSq() }
        }
        return resolved.take(maxResults.coerceAtLeast(1))
    }

    /**
     * Resolves top recommended regions using **GPS location first**, falling back cleanly to
     * **device `Locale` (country -> language)** when GPS coordinates are unavailable or outside
     * static bounding boxes (`REQ-MAP-072.2`, `ATT-9771`).
     */
    @JvmStatic
    fun recommendRegions(
        latitude: Double? = null,
        longitude: Double? = null,
        locale: Locale = Locale.getDefault(),
        catalogRegions: List<OfflineMapRegion> = ALL_REGIONS,
        maxResults: Int = 4
    ): OfflineMapRecommendationResult {
        val limit = maxResults.coerceAtLeast(1)
        if (latitude != null && longitude != null) {
            val byLocation = recommendRegionsForLocation(
                latitude = latitude,
                longitude = longitude,
                maxResults = limit,
                catalogRegions = catalogRegions
            )
            if (byLocation.isNotEmpty()) {
                val primaryIso = byLocation.first().countryIsoCode.ifBlank { null }
                return OfflineMapRecommendationResult(
                    regions = byLocation,
                    source = OfflineMapRecommendationSource.LOCATION,
                    prioritizedCountryIso = primaryIso
                )
            }
        }

        val preferredIsos = resolvePreferredCountryIsosForLocale(locale)
        val collator = createCaseInsensitiveCollator(locale)
        for (iso in preferredIsos) {
            val matches = catalogRegions.filter { it.countryIsoCode.equals(iso, ignoreCase = true) }
            if (matches.isNotEmpty()) {
                val sorted = matches.sortedWith(
                    compareByDescending<OfflineMapRegion> { it.isFullCountryPack }
                        .thenComparator { a, b -> collator.compare(a.subRegionDisplayName(), b.subRegionDisplayName()) }
                )
                return OfflineMapRecommendationResult(
                    regions = sorted.take(limit),
                    source = OfflineMapRecommendationSource.LOCALE,
                    prioritizedCountryIso = iso
                )
            }
        }

        return OfflineMapRecommendationResult(
            regions = emptyList(),
            source = OfflineMapRecommendationSource.NONE,
            prioritizedCountryIso = preferredIsos.firstOrNull()
        )
    }

    /**
     * Filters catalog entries by optional [continent] and case-insensitive [query], returning
     * regions sorted alphabetically by localized country name then region display name
     * (`REQ-MAP-072.2`).
     */
    @JvmStatic
    fun filterRegions(
        query: String = "",
        continent: OfflineMapContinent? = null,
        locale: Locale = Locale.getDefault(),
        catalogRegions: List<OfflineMapRegion> = ALL_REGIONS
    ): List<OfflineMapRegion> {
        val normalizedQuery = query.trim().lowercase(locale)
        val collator = createCaseInsensitiveCollator(locale)
        return catalogRegions
            .filter { region -> matchesFilter(region, normalizedQuery, continent, locale) }
            .sortedWith(
                Comparator { a, b ->
                    val countryCmp = collator.compare(
                        localizedCountryName(a.country, a.countryIsoCode, locale),
                        localizedCountryName(b.country, b.countryIsoCode, locale)
                    )
                    if (countryCmp != 0) {
                        countryCmp
                    } else if (a.isFullCountryPack != b.isFullCountryPack) {
                        if (a.isFullCountryPack) -1 else 1
                    } else {
                        collator.compare(a.subRegionDisplayName(), b.subRegionDisplayName())
                    }
                }
            )
    }

    /**
     * Groups filtered regions cleanly under collapsible Country sections, sorts countries and
     * sub-regions alphabetically (localized/case-insensitive), and pins [prioritizedCountryIso]
     * at the top of the list (`REQ-MAP-072.2`, `ATT-9771`).
     */
    @JvmStatic
    fun groupRegionsByCountry(
        catalogRegions: List<OfflineMapRegion> = ALL_REGIONS,
        query: String = "",
        continent: OfflineMapContinent? = null,
        locale: Locale = Locale.getDefault(),
        prioritizedCountryIso: String? = null,
        knownSubfolders: List<OfflineMapCountryFolderDescriptor> = KNOWN_COUNTRY_SUBFOLDERS,
        loadedSubfolderPaths: Set<String> = emptySet()
    ): List<OfflineMapCountryGroup> {
        val normalizedQuery = query.trim().lowercase(locale)
        val collator = createCaseInsensitiveCollator(locale)
        val prioritizedUpper = prioritizedCountryIso?.trim()?.uppercase(Locale.ROOT)?.ifBlank { null }

        val subfolderByKey = HashMap<String, OfflineMapCountryFolderDescriptor>()
        for (desc in knownSubfolders) {
            if (continent != null && desc.continent != continent) continue
            val key = countryKeyFor(desc.canonicalCountry, desc.countryIsoCode)
            subfolderByKey[key] = desc
        }

        val matchingRegions = catalogRegions.filter { region ->
            matchesFilter(region, normalizedQuery, continent, locale)
        }

        val groupedRegions = LinkedHashMap<String, MutableList<OfflineMapRegion>>()
        for (region in matchingRegions) {
            val key = countryKeyFor(region.country, region.countryIsoCode)
            groupedRegions.getOrPut(key) { ArrayList() }.add(region)
        }

        // Include known remote country subfolders matching the filter even before sub-regions are fetched
        for (desc in knownSubfolders) {
            if (continent != null && desc.continent != continent) continue
            val key = countryKeyFor(desc.canonicalCountry, desc.countryIsoCode)
            if (key in groupedRegions) continue
            val display = localizedCountryName(desc.canonicalCountry, desc.countryIsoCode, locale)
            val queryOk = normalizedQuery.isEmpty() ||
                desc.canonicalCountry.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                display.lowercase(locale).contains(normalizedQuery) ||
                desc.countryIsoCode.lowercase(Locale.ROOT) == normalizedQuery
            if (queryOk) {
                groupedRegions[key] = ArrayList()
            }
        }

        val groups = groupedRegions.map { (key, list) ->
            val first = list.firstOrNull()
            val subfolderDesc = subfolderByKey[key]?.takeIf { desc ->
                continent != null || list.isEmpty() || list.any { it.continent == desc.continent }
            }
            val canonicalCountry = first?.country ?: subfolderDesc?.canonicalCountry ?: key
            val iso = (first?.countryIsoCode?.ifBlank { null } ?: subfolderDesc?.countryIsoCode).orEmpty()
            val resolvedContinent = first?.continent ?: subfolderDesc?.continent ?: OfflineMapContinent.EUROPE
            val displayCountry = localizedCountryName(canonicalCountry, iso, locale)
            val subfolderPath = subfolderDesc?.relativeDir
            val subfolderLoaded = subfolderPath == null || subfolderPath in loadedSubfolderPaths

            val sortedRegions = list.sortedWith(
                Comparator { a, b ->
                    if (a.isFullCountryPack != b.isFullCountryPack) {
                        if (a.isFullCountryPack) -1 else 1
                    } else {
                        collator.compare(a.subRegionDisplayName(), b.subRegionDisplayName())
                    }
                }
            )

            val isUserCountry = prioritizedUpper != null && iso.equals(prioritizedUpper, ignoreCase = true)
            OfflineMapCountryGroup(
                countryKey = key,
                canonicalCountry = canonicalCountry,
                displayCountry = displayCountry,
                countryIsoCode = iso,
                continent = resolvedContinent,
                regions = sortedRegions,
                remoteSubfolderPath = subfolderPath,
                isSubfolderLoaded = subfolderLoaded,
                isPrioritizedForUser = isUserCountry
            )
        }

        return groups.sortedWith(
            Comparator { a, b ->
                if (a.isPrioritizedForUser != b.isPrioritizedForUser) {
                    if (a.isPrioritizedForUser) -1 else 1
                } else {
                    collator.compare(a.displayCountry, b.displayCountry)
                }
            }
        )
    }

    internal fun countryKeyFor(canonicalCountry: String, countryIsoCode: String): String {
        val iso = countryIsoCode.trim().uppercase(Locale.ROOT)
        return if (iso.length == 2) "iso_$iso" else "name_${normalizeSlugKey(canonicalCountry)}"
    }

    private fun matchesFilter(
        region: OfflineMapRegion,
        normalizedQuery: String,
        continent: OfflineMapContinent?,
        locale: Locale
    ): Boolean {
        val continentOk = continent == null || region.continent == continent
        if (!continentOk) return false
        if (normalizedQuery.isEmpty()) return true
        val localizedCountry = localizedCountryName(region.country, region.countryIsoCode, locale)
        return region.displayName.lowercase(locale).contains(normalizedQuery) ||
            region.displayName.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            region.country.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            localizedCountry.lowercase(locale).contains(normalizedQuery) ||
            region.fileName.lowercase(Locale.ROOT).contains(normalizedQuery) ||
            (region.countryIsoCode.isNotEmpty() && region.countryIsoCode.lowercase(Locale.ROOT) == normalizedQuery)
    }

    private fun createCaseInsensitiveCollator(locale: Locale): Collator =
        Collator.getInstance(locale).apply {
            strength = Collator.PRIMARY
        }

    internal fun normalizeSlugKey(raw: String): String =
        raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
}
