package com.atrainingtracker.trainingtracker.physiology

import com.atrainingtracker.banalservice.BSportType
import kotlin.math.roundToInt

/**
 * Result of estimating Critical Power (CP) and W' (Anaerobic Work Capacity)
 * from two maximal power-duration efforts using the linear work-time model:
 * $W_i = P_i \cdot t_i = CP \cdot t_i + W'$.
 *
 * @property cpWatts Estimated Critical Power in Watts ($> 0$).
 * @property wPrimeJoules Estimated W' in Joules ($> 0$).
 * @property wPrimeKj Estimated W' in kilojoules ($W'_{\text{J}} / 1000.0$).
 */
data class CpWPrimeEstimate(
    val cpWatts: Double,
    val wPrimeJoules: Double,
    val wPrimeKj: Double
) {
    /** Rounded integer Critical Power in Watts for UI display and storage. */
    val cpWattsRounded: Int
        get() = cpWatts.roundToInt()
}

/**
 * Summary statistics and 1-Hz series for Skiba's $W'_{\text{bal}}$ (Anaerobic Battery)
 * over a workout power stream (`REQ-UI-399.2`, `REQ-UI-399.3`).
 */
data class WPrimeSummaryResult(
    val seriesKj: List<Float?>,
    val minWPrimeBalKj: Double?,
    val avgWPrimeBalKj: Double?,
    val endWPrimeBalKj: Double?,
    val minWPrimeBalPct: Double?,
    val isEmptyTankWarning: Boolean
)

/**
 * Result of evaluating Efficiency Factor ($\text{EF}$) and Aerobic Decoupling ($\text{Pw:Hr }\%$ or $\text{Pa:Hr }\%$)
 * over a paired workout telemetry stream (`REQ-UI-400.1`).
 */
data class AerobicEfficiencyResult(
    val efficiencyFactor: Double?,
    val decouplingPct: Double?,
    val efFirstHalf: Double?,
    val efSecondHalf: Double?,
    val isPowerBased: Boolean,
    val isHighDrift: Boolean
)

/**
 * Session-level power-based training metrics (`REQ-MIG-039.1`, `ATT-3860`, `ATT-3858`).
 */
data class PowerTrainingMetricsResult(
    val normalizedPowerWatts: Double?,
    val avgPowerWatts: Double?,
    val maxPowerWatts: Double?,
    val variabilityIndex: Double?,
    val intensityFactor: Double?,
    val tss: Double?,
    val workKj: Double?,
    val avgPowerToWeight: Double?,
    val maxPowerToWeight: Double?,
    val npPowerToWeight: Double?
)

/**
 * Semantic Training Stress Balance ($\text{TSB}$) readiness zone (`REQ-UI-401.1`, `ATT-3859`).
 */
enum class TsbReadinessZone {
    /** $\text{TSB} \ge +5.0$ (including $+5$ to $+25$): Fresh / Peaked (*Race-Ready*). */
    FRESH_RACE_READY,

    /** $-10.0 \le \text{TSB} < +5.0$: Neutral / Grey Zone. */
    NEUTRAL,

    /** $-30.0 \le \text{TSB} < -10.0$: Optimal / Productive Training Overload. */
    OPTIMAL_OVERLOAD,

    /** $\text{TSB} < -30.0$: High Fatigue / Overreaching Risk. */
    HIGH_FATIGUE_RISK
}

/**
 * Semantic Acute:Chronic Workload Ratio ($\text{ACWR}$, Gabbett) zone (`REQ-UI-401.1`, `ATT-3859`).
 */
enum class AcwrZone {
    /** $\text{ACWR} < 0.80$: Under-training / Tapering. */
    UNDER_TRAINING,

    /** $0.80 \le \text{ACWR} \le 1.30$: Optimal training "Sweet Spot". */
    SWEET_SPOT,

    /** $1.30 < \text{ACWR} \le 1.50$: High load / Caution. */
    HIGH_LOAD_CAUTION,

    /** $\text{ACWR} > 1.50$: Danger zone (elevated overreaching / injury risk). */
    DANGER_ZONE
}

/**
 * Lightweight workout training load summary used as input to the Performance Management Chart
 * (`REQ-UI-401.1`, `REQ-UI-401.2`, `REQ-SET-135.3`).
 */
data class WorkoutTrainingLoadSample @JvmOverloads constructor(
    val timestampMs: Long,
    val activeTimeSeconds: Int = 0,
    val powerTss: Double? = null,
    val normalizedPowerWatts: Double? = null,
    val avgPowerWatts: Double? = null,
    val avgHrBpm: Double? = null,
    val rpe: Int? = null,
    val bSportType: BSportType = BSportType.UNKNOWN
)

/**
 * Sport- and date-specific physiological thresholds resolved for a single workout (`REQ-SET-135.3`).
 */
data class WorkoutThresholds(
    val ftpWatts: Double? = null,
    val hrRestBpm: Double? = null,
    val hrMaxBpm: Double? = null,
    val lthrBpm: Double? = null
)

/**
 * Derivation source for a workout's primary Training Load (`REQ-WKO-047.1`, `ATT-10896`).
 */
enum class TrainingLoadSource {
    POWER,
    HR,
    RPE
}

/**
 * Structured multi-sport workout Training Load with source attribution and optional secondary
 * heart-rate load (`REQ-WKO-047.1`, `ATT-10896`).
 */
data class ResolvedTrainingLoad(
    val primaryLoad: Double,
    val primarySource: TrainingLoadSource,
    val secondaryHrLoad: Double? = null
)

/**
 * Single calendar-day state in the Performance Management Chart (`REQ-UI-401.1`, `REQ-WKO-039.1`).
 */
data class PmcDailyPoint(
    val dayEpochIndex: Long,
    val dayStartTimestampMs: Long,
    val dailyTss: Double,
    val ctl: Double,
    val atl: Double,
    val tsb: Double,
    val acwr: Double?,
    val rampRate7d: Double,
    val tsbZone: TsbReadinessZone,
    val acwrZone: AcwrZone?,
    val isAggressiveRampUp: Boolean,
    val chronicLoad28d: Double = 0.0,
    val rawAcwr: Double? = acwr
)

/**
 * Longitudinal Performance Management Chart (PMC) summary and daily time series
 * (`REQ-UI-401.1`, `REQ-WKO-039.1`, `ATT-3859`, `ATT-10870`).
 */
data class PmcSummaryResult(
    val dailyPoints: List<PmcDailyPoint> = emptyList(),
    val currentCtl: Double = 0.0,
    val currentAtl: Double = 0.0,
    val currentTsb: Double = 0.0,
    val currentAcwr: Double? = null,
    val currentRampRate7d: Double = 0.0,
    val currentTsbZone: TsbReadinessZone = TsbReadinessZone.NEUTRAL,
    val currentAcwrZone: AcwrZone? = null,
    val isAggressiveRampUp: Boolean = false,
    val currentChronicLoad28d: Double = 0.0
)
