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

package com.atrainingtracker.trainingtracker.testing

/**
 * Shared test helper detecting active JVM bytecode instrumentation (Kover, JaCoCo, or generic
 * coverage `-javaagent` flags / synthetic coverage fields) so latency benchmarks calibrate
 * instrumentation overhead while keeping strict uninstrumented budgets (`REQ-PRO-182.2`).
 */
internal object BenchmarkInstrumentationDetector {

    fun isBytecodeInstrumentationActive(targetClass: Class<*>): Boolean {
        val hasCoverageAgent = try {
            // Android compile SDK jar omits java.lang.management; query RuntimeMXBean reflectively.
            val mgmtClass = Class.forName("java.lang.management.ManagementFactory")
            val runtimeBean = mgmtClass.getMethod("getRuntimeMXBean").invoke(null)
            val runtimeMxClass = Class.forName("java.lang.management.RuntimeMXBean")
            val inputArgs = runtimeMxClass.getMethod("getInputArguments").invoke(runtimeBean) as? List<*>
            inputArgs?.any { rawArg ->
                val arg = rawArg?.toString().orEmpty()
                arg.contains("-javaagent", ignoreCase = true) &&
                    (arg.contains("kover", ignoreCase = true) ||
                        arg.contains("coverage", ignoreCase = true) ||
                        arg.contains("jacoco", ignoreCase = true))
            } == true
        } catch (_: Throwable) {
            false
        }
        val hasInstrumentedFields = targetClass.declaredFields.any { field ->
            field.isSynthetic &&
                (field.name.contains("hits", ignoreCase = true) ||
                    field.name.contains("jacoco", ignoreCase = true))
        }
        return hasCoverageAgent || hasInstrumentedFields
    }
}
