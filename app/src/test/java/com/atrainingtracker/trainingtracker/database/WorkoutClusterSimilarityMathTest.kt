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

package com.atrainingtracker.trainingtracker.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Unit verification tests for shared pre-compiled [WorkoutClusterSimilarityMath.TRAILING_VARIANT_REGEX]
 * and name normalization parity (`REQ-STB-028.5`, `TST-STB-028.5`, `ATT-9827`).
 */
// Linked test specs: TST-STB-028, TST-STB-028.5
class WorkoutClusterSimilarityMathTest {

    // Linked test specs: TST-STB-028.5
    @Test
    fun trailingVariantRegex_isPreCompiledSingletonAndNormalizesAllVariantSuffixes() {
        val ref1 = WorkoutClusterSimilarityMath.TRAILING_VARIANT_REGEX
        val ref2 = WorkoutClusterSimilarityMath.TRAILING_VARIANT_REGEX
        assertSame("TRAILING_VARIANT_REGEX must be a pre-compiled singleton", ref1, ref2)

        assertEquals("morning loop", WorkoutClusterSimilarityMath.normalizeComparisonName("Morning Loop #42"))
        assertEquals("morning loop", WorkoutClusterSimilarityMath.normalizeComparisonName("Morning Loop # 7"))
        assertEquals("morning loop", WorkoutClusterSimilarityMath.normalizeComparisonName("Morning Loop var 3"))
        assertEquals("morning loop", WorkoutClusterSimilarityMath.normalizeComparisonName("Morning Loop VAR 12"))
        assertEquals("alpe d'huez", WorkoutClusterSimilarityMath.normalizeComparisonName("  Alpe d'Huez  "))
        assertEquals("loop #3a", WorkoutClusterSimilarityMath.normalizeComparisonName("Loop #3a"))
    }
}
