package com.mikweb.healthchecksync.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Metrics the user can switch on/off; [key] is the persistent id. */
enum class Metric(val key: String) {
    STEPS("steps"), DISTANCE("distance"), ACTIVE_KCAL("activeKcal"), FLOORS("floors"),
    HEART_RATE("heartRate"), RESTING_HR("restingHr"), HRV("hrv"), SPO2("spo2"), VO2MAX("vo2max"),
    WEIGHT("weight"), BODY_FAT("bodyFat"), BLOOD_PRESSURE("bloodPressure"), GLUCOSE("glucose"),
    SLEEP("sleep"), WORKOUTS("workouts");

    companion object {
        fun fromKey(k: String) = entries.firstOrNull { it.key == k }
    }
}

data class HourBucket(val start: Instant, val offset: ZoneOffset, val value: Double)
data class DayValue(val day: String, val field: String, val value: Double)
data class HrSample(val time: Instant, val offset: ZoneOffset, val bpm: Int)
data class SleepSeg(val start: Instant, val startOffset: ZoneOffset, val end: Instant, val endOffset: ZoneOffset, val stage: String)
data class BpSample(val time: Instant, val offset: ZoneOffset, val sys: Double, val dia: Double)
data class GlucoseSample(val time: Instant, val offset: ZoneOffset, val mgdl: Double, val meal: String?)
data class WeightSample(val time: Instant, val offset: ZoneOffset, val kg: Double)
data class SpO2Sample(val time: Instant, val offset: ZoneOffset, val percentage: Double)
data class WorkoutItem(
    val start: Instant, val startOffset: ZoneOffset, val end: Instant, val endOffset: ZoneOffset,
    val type: String, val distanceM: Double?, val kcal: Double?, val hrAvg: Int?,
)

/** Everything read from Health Connect for one time window, before it is turned into JSON. */
data class SyncData(
    val steps: List<HourBucket> = emptyList(),
    val distanceM: List<HourBucket> = emptyList(),
    val activeKcal: List<HourBucket> = emptyList(),
    val floors: List<HourBucket> = emptyList(),
    val days: List<DayValue> = emptyList(),
    val heartRate: List<HrSample> = emptyList(),
    val sleep: List<SleepSeg> = emptyList(),
    val bloodPressure: List<BpSample> = emptyList(),
    val glucose: List<GlucoseSample> = emptyList(),
    val weight: List<WeightSample> = emptyList(),
    val spo2: List<SpO2Sample> = emptyList(),
    val workouts: List<WorkoutItem> = emptyList(),
) {
    val rowCount: Int
        get() = steps.size + distanceM.size + activeKcal.size + floors.size + days.size + heartRate.size +
            sleep.size + bloodPressure.size + glucose.size + weight.size + spo2.size + workouts.size

    /** Newest data timestamp per metric present in this chunk (epoch ms), used for the freshness list. */
    fun newestByMetric(): Map<Metric, Long> {
        val m = HashMap<Metric, Long>()
        fun put(k: Metric, t: Long?) { if (t != null) m[k] = maxOf(m[k] ?: 0L, t) }
        put(Metric.STEPS, steps.maxOfOrNull { it.start.toEpochMilli() })
        put(Metric.DISTANCE, distanceM.maxOfOrNull { it.start.toEpochMilli() })
        put(Metric.ACTIVE_KCAL, activeKcal.maxOfOrNull { it.start.toEpochMilli() })
        put(Metric.FLOORS, floors.maxOfOrNull { it.start.toEpochMilli() })
        put(Metric.HEART_RATE, heartRate.maxOfOrNull { it.time.toEpochMilli() })
        put(Metric.SLEEP, sleep.maxOfOrNull { it.end.toEpochMilli() })
        put(Metric.BLOOD_PRESSURE, bloodPressure.maxOfOrNull { it.time.toEpochMilli() })
        put(Metric.GLUCOSE, glucose.maxOfOrNull { it.time.toEpochMilli() })
        put(Metric.WEIGHT, weight.maxOfOrNull { it.time.toEpochMilli() })
        put(Metric.SPO2, spo2.maxOfOrNull { it.time.toEpochMilli() })
        put(Metric.WORKOUTS, workouts.maxOfOrNull { it.end.toEpochMilli() })
        val fieldMetric = mapOf("restingHr" to Metric.RESTING_HR, "hrv" to Metric.HRV,
            "vo2max" to Metric.VO2MAX, "weightKg" to Metric.WEIGHT, "bodyFatPct" to Metric.BODY_FAT)
        for (d in days) {
            val metric = fieldMetric[d.field] ?: continue
            val t = java.time.LocalDate.parse(d.day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            put(metric, t)
        }
        return m
    }
}

object Iso {
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")
    fun format(t: Instant, offset: ZoneOffset): String = t.atOffset(offset).format(fmt)
    fun format(t: Instant): String = format(t, ZoneId.systemDefault().rules.getOffset(t))
}
