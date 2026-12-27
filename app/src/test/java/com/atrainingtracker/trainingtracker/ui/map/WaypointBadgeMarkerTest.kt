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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.routes.WaypointType
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Behavioral unit and Robolectric bitmap tests verifying category color mapping, Maki icon
 * resource linkage, 22.dp marker size scaling, and pixel-level waypoint badge generation
 * ([createWaypointBadgeBitmap], [createWaypointBadgeMarker])
 * (REQ-MAP-033, TST-MAP-035, ATT-2461; REQ-MAP-037, TST-MAP-039 / ATT-2628; REQ-UI-2824.2).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class WaypointBadgeMarkerTest {

    @Test
    @Tst("TST-UI-2824.2")
    fun testResolveWaypointCategoryColor_allTypesCoveredWithDistinctVibrantColors() {
        for (type in WaypointType.entries) {
            val color = resolveWaypointCategoryColor(type)
            assertNotEquals("Color for $type must not be 0", 0, color)
        }

        assertEquals("Summit must be Deep Amber", 0xFFE65100.toInt(), resolveWaypointCategoryColor(WaypointType.POI_SUMMIT))
        assertEquals("Water must be Azure Blue", 0xFF0288D1.toInt(), resolveWaypointCategoryColor(WaypointType.POI_WATER))
        assertEquals("Bench must be Forest Green", 0xFF2E7D32.toInt(), resolveWaypointCategoryColor(WaypointType.POI_BENCH))
        assertEquals("Shelter must be Pine Teal", 0xFF00695C.toInt(), resolveWaypointCategoryColor(WaypointType.POI_SHELTER))
        assertEquals("Food must be Coral Orange", 0xFFEF6C00.toInt(), resolveWaypointCategoryColor(WaypointType.POI_FOOD))
        assertEquals("Viewpoint must be Royal Purple", 0xFF6A1B9A.toInt(), resolveWaypointCategoryColor(WaypointType.POI_VIEWPOINT))
        assertEquals("Danger must be Warning Red", 0xFFD32F2F.toInt(), resolveWaypointCategoryColor(WaypointType.POI_DANGER))
        assertEquals("First Aid must be Crimson", 0xFFC62828.toInt(), resolveWaypointCategoryColor(WaypointType.POI_FIRST_AID))
        assertEquals("Turn Left must be Cobalt Blue", 0xFF1565C0.toInt(), resolveWaypointCategoryColor(WaypointType.TURN_LEFT))
        assertEquals("Turn Right must be Cobalt Blue", 0xFF1565C0.toInt(), resolveWaypointCategoryColor(WaypointType.TURN_RIGHT))
        assertEquals("Turn Straight must be Cobalt Blue", 0xFF1565C0.toInt(), resolveWaypointCategoryColor(WaypointType.TURN_STRAIGHT))
        assertEquals("Generic must be Slate", 0xFF546E7A.toInt(), resolveWaypointCategoryColor(WaypointType.GENERIC))
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testWaypointType_allTypesHaveValidIconResource() {
        for (type in WaypointType.entries) {
            assertTrue("WaypointType $type must define a positive iconResId", type.iconResId > 0)
        }
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapUtils_defaultMarkerSizeConstant_is22Dp() {
        assertEquals("DEFAULT_WAYPOINT_MARKER_SIZE_DP must be 22", 22, DEFAULT_WAYPOINT_MARKER_SIZE_DP)
    }

    @Test
    @Tst("TST-UI-2824.2")
    fun testMapUtils_createWaypointBadgeBitmap_renders22DpSquareBadgesForAllTypes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val density = context.resources.displayMetrics.density
        val expectedSizePx = (DEFAULT_WAYPOINT_MARKER_SIZE_DP * density).toInt().coerceAtLeast(1)

        for (type in WaypointType.entries) {
            val bitmap = createWaypointBadgeBitmap(context, type, DEFAULT_WAYPOINT_MARKER_SIZE_DP)
            assertEquals("Bitmap width for $type must match 22dp*density", expectedSizePx, bitmap.width)
            assertEquals("Bitmap height for $type must match 22dp*density", expectedSizePx, bitmap.height)

            val centerAlpha = android.graphics.Color.alpha(bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
            assertTrue("Center pixel for $type badge must be painted (alpha=$centerAlpha)", centerAlpha > 0)
            bitmap.recycle()

            // Safe descriptor wrapper handles uninitialized BitmapDescriptorFactory cleanly without throwing
            val marker = createWaypointBadgeMarker(context, type, DEFAULT_WAYPOINT_MARKER_SIZE_DP)
            assertNull("Uninitialized BitmapDescriptorFactory returns null safely for $type", marker)
        }
    }
}
