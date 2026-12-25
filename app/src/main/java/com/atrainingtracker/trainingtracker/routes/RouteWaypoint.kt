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

package com.atrainingtracker.trainingtracker.routes

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.atrainingtracker.R
import com.google.android.gms.maps.model.LatLng
import java.util.Locale

/**
 * High-level categorization of waypoints along a route.
 */
enum class WaypointCategory {
    LANDMARK,
    TURN_CUE,
    HAZARD
}

/**
 * Standardized semantic types for route waypoints, POIs, and course points.
 *
 * Traceability:
 * - REQ-MAP-026: Support Waypoints, POIs (Benches, Water, Summits) and TCX Course Points.
 * - REQ-GEO-004.1: Locale.ROOT normalization and word-boundary POI classification.
 * - TST-MAP-028, TST-GEO-004.1: Waypoint extraction, classification, and visualization verification.
 */
enum class WaypointType(
    val category: WaypointCategory,
    @DrawableRes val iconResId: Int,
    @StringRes val displayNameResId: Int
) {
    POI_BENCH(WaypointCategory.LANDMARK, R.drawable.ic_poi_bench, R.string.waypoint_type_bench),
    POI_SHELTER(WaypointCategory.LANDMARK, R.drawable.ic_poi_shelter, R.string.waypoint_type_shelter),
    POI_WATER(WaypointCategory.LANDMARK, R.drawable.ic_poi_water, R.string.waypoint_type_water),
    POI_SUMMIT(WaypointCategory.LANDMARK, R.drawable.ic_poi_summit, R.string.waypoint_type_summit),
    POI_FOOD(WaypointCategory.LANDMARK, R.drawable.ic_poi_food, R.string.waypoint_type_food),
    POI_VIEWPOINT(WaypointCategory.LANDMARK, R.drawable.ic_poi_viewpoint, R.string.waypoint_type_viewpoint),
    POI_FIRST_AID(WaypointCategory.LANDMARK, R.drawable.ic_poi_first_aid, R.string.waypoint_type_first_aid),
    POI_DANGER(WaypointCategory.HAZARD, R.drawable.ic_poi_danger, R.string.waypoint_type_danger),
    TURN_LEFT(WaypointCategory.TURN_CUE, R.drawable.ic_turn_left, R.string.waypoint_type_turn_left),
    TURN_RIGHT(WaypointCategory.TURN_CUE, R.drawable.ic_turn_right, R.string.waypoint_type_turn_right),
    TURN_STRAIGHT(WaypointCategory.TURN_CUE, R.drawable.ic_turn_straight, R.string.waypoint_type_turn_straight),
    GENERIC(WaypointCategory.LANDMARK, R.drawable.ic_poi_generic, R.string.waypoint_type_generic);

    companion object {
        private const val WB_START = "(?<![\\p{L}\\p{N}])"
        private const val WB_END = "(?![\\p{L}\\p{N}])"

        private val WATER_PATTERN = Regex(
            "${WB_START}(?:water|trinkwasser(?:stelle|hahn|quelle|brunnen|spender)?|" +
                "wasser(?:stelle|hahn|quelle|spender|zapfstelle)?|[\\p{L}]*quelle|fountain|trinkbrunnen)${WB_END}"
        )
        private val SHELTER_PATTERN = Regex(
            "${WB_START}(?:[\\p{L}]*(?:unterstand|schutzhütten?|schutzhuetten?)|" +
                "shelter|refuge|[\\p{L}]*biwak[\\p{L}]*|bivouac)${WB_END}"
        )
        private val BENCH_PATTERN = Regex(
            "${WB_START}(?:bench|(?:sitz|aussichts|holz|park|ruhe|rast|wander|panorama|wald|stein|sonnen|" +
                "liege|picknick|vesper)?bank|(?:wald|wander|rad|berg|weg)?rast(?:platz|stätte|staette|bank|stelle)?|" +
                "picnic|picknick[\\p{L}]*|[\\p{L}]*sitzgelegenheit(?:en)?)${WB_END}"
        )
        private val SUMMIT_PATTERN = Regex(
            "${WB_START}(?:summit|[\\p{L}]*gipfel[\\p{L}]*|peak|" +
                "(?!bypass${WB_END}|kompass${WB_END}|compass${WB_END}|reisepass${WB_END}|impfpass${WB_END}|" +
                "engpass${WB_END}|fehlpass${WB_END}|spass${WB_END}|overpass${WB_END}|underpass${WB_END}|" +
                "unterpass${WB_END}|überpass${WB_END}|ueberpass${WB_END}|trespass${WB_END})" +
                "[\\p{L}]*pass(?:höhe|hoehe)?|(?:berg|joch)?kreuz)${WB_END}"
        )
        private val FOOD_PATTERN = Regex(
            "${WB_START}(?:food|[\\p{L}]*caf[eé]|[\\p{L}]*restaurant|[\\p{L}]*(?:bäcker|baecker)(?:ei)?|bakery|" +
                "[\\p{L}]*(?:gasthof|gaststätte|gaststaette)|[\\p{L}]*imbiss(?:bude|stand)?|einkehr[\\p{L}]*|" +
                "verpflegung(?:s[\\p{L}]*)?|mittagessen|abendessen|essenspause|[\\p{L}]*(?:hütte|huette)|" +
                "[\\p{L}]*grillplatz)${WB_END}"
        )
        private val DANGER_PATTERN = Regex(
            "${WB_START}(?:danger|[\\p{L}]*gefahr(?:en[\\p{L}]*)?|hazard|caution|[\\p{L}]*warnung)${WB_END}"
        )
        private val VIEWPOINT_PATTERN = Regex(
            "${WB_START}(?:view(?:point)?|[\\p{L}]*aussicht(?:s[\\p{L}]*)?|" +
                "panorama[\\p{L}]*|lookout|[\\p{L}]*blick)${WB_END}"
        )
        private val FIRST_AID_PATTERN = Regex(
            "${WB_START}(?:first[\\s-]+aid|erste[\\s-]+hilfe|hospital|[\\p{L}]*arzt(?:praxis)?|" +
                "[\\p{L}]*apotheke)${WB_END}"
        )
        private val TURN_LEFT_PATTERN = Regex("${WB_START}(?:left|links)${WB_END}")
        private val TURN_RIGHT_PATTERN = Regex("${WB_START}(?:right|rechts)${WB_END}")
        private val TURN_STRAIGHT_PATTERN = Regex("${WB_START}(?:straight|geradeaus)${WB_END}")

        private val GPX_RULES: List<Pair<Regex, WaypointType>> = listOf(
            WATER_PATTERN to POI_WATER,
            SHELTER_PATTERN to POI_SHELTER,
            BENCH_PATTERN to POI_BENCH,
            SUMMIT_PATTERN to POI_SUMMIT,
            FOOD_PATTERN to POI_FOOD,
            DANGER_PATTERN to POI_DANGER,
            VIEWPOINT_PATTERN to POI_VIEWPOINT,
            FIRST_AID_PATTERN to POI_FIRST_AID,
            TURN_LEFT_PATTERN to TURN_LEFT,
            TURN_RIGHT_PATTERN to TURN_RIGHT,
            TURN_STRAIGHT_PATTERN to TURN_STRAIGHT
        )

        private val TCX_MAP: Map<String, WaypointType> = mapOf(
            "water" to POI_WATER,
            "food" to POI_FOOD,
            "shelter" to POI_SHELTER,
            "summit" to POI_SUMMIT,
            "valley" to POI_VIEWPOINT,
            "danger" to POI_DANGER,
            "first aid" to POI_FIRST_AID,
            "left" to TURN_LEFT,
            "right" to TURN_RIGHT,
            "straight" to TURN_STRAIGHT
        )

        /**
         * Heuristically classifies GPX symbol, type, and name into a standard [WaypointType].
         */
        fun fromGpx(sym: String?, type: String?, name: String?, desc: String? = null): WaypointType {
            val text = "${sym ?: ""} ${type ?: ""} ${name ?: ""} ${desc ?: ""}".lowercase(Locale.ROOT)
            return GPX_RULES.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }?.second ?: GENERIC
        }

        /**
         * Maps Garmin TCX standard PointType strings into [WaypointType].
         */
        fun fromTcx(pointType: String?): WaypointType {
            val normalized = pointType?.trim()?.lowercase(Locale.ROOT) ?: return GENERIC
            return TCX_MAP[normalized] ?: GENERIC
        }
    }
}

/**
 * Represents a geographical Point of Interest (POI) or course navigation cue along a route.
 *
 * @param id Unique database identifier.
 * @param routeId Foreign key referencing the parent route in Routes.db.
 * @param latLng Geographic coordinate.
 * @param altitude Elevation in meters.
 * @param name Localized or descriptive title.
 * @param description Detailed notes or comments.
 * @param type Classified [WaypointType].
 * @param distanceFromStart Cumulative distance along route path in meters.
 */
data class RouteWaypoint(
    val id: Long = 0L,
    val routeId: Long = 0L,
    val latLng: LatLng,
    val altitude: Double = 0.0,
    val name: String = "",
    val description: String = "",
    val type: WaypointType = WaypointType.GENERIC,
    val distanceFromStart: Double = 0.0
)
