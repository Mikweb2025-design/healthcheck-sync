package com.mikweb.healthchecksync.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.mikweb.healthchecksync.core.*
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.reflect.KClass

/** Read-only access to Health Connect. Only the official androidx client API is used. */
object HcPermissions {
    const val BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
    const val HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"

    val records: Map<Metric, List<KClass<out Record>>> = mapOf(
        Metric.STEPS to listOf(StepsRecord::class),
        Metric.DISTANCE to listOf(DistanceRecord::class),
        Metric.ACTIVE_KCAL to listOf(ActiveCaloriesBurnedRecord::class),
        Metric.FLOORS to listOf(FloorsClimbedRecord::class),
        Metric.HEART_RATE to listOf(HeartRateRecord::class),
        Metric.RESTING_HR to listOf(RestingHeartRateRecord::class),
        Metric.HRV to listOf(HeartRateVariabilityRmssdRecord::class),
        Metric.SPO2 to listOf(OxygenSaturationRecord::class),
        Metric.VO2MAX to listOf(Vo2MaxRecord::class),
        Metric.WEIGHT to listOf(WeightRecord::class),
        Metric.BODY_FAT to listOf(BodyFatRecord::class),
        Metric.BLOOD_PRESSURE to listOf(BloodPressureRecord::class),
        Metric.GLUCOSE to listOf(BloodGlucoseRecord::class),
        Metric.SLEEP to listOf(SleepSessionRecord::class),
        Metric.WORKOUTS to listOf(ExerciseSessionRecord::class),
    )

    fun readPermission(m: Metric): List<String> = records.getValue(m).map { HealthPermission.getReadPermission(it) }

    /** All permissions the app asks for in one dialog: every read permission, plus history and background. */
    fun all(includeExtras: Set<String>): Set<String> =
        Metric.entries.flatMap { readPermission(it) }.toSet() + includeExtras

    fun granted(m: Metric, grantedSet: Set<String>) = readPermission(m).all { it in grantedSet }
}

class HcReader(context: Context, private val client: HealthConnectClient) {
    private val zone: ZoneId = ZoneId.systemDefault()
    private fun off(t: Instant, z: ZoneOffset?): ZoneOffset = z ?: zone.rules.getOffset(t)

    suspend fun grantedPermissions(): Set<String> = client.permissionController.getGrantedPermissions()

    suspend fun read(w: Window, metrics: Set<Metric>): SyncData {
        val range = TimeRangeFilter.between(w.since, w.until)
        val days = ArrayList<DayValue>()
        var d = SyncData()

        if (Metric.STEPS in metrics) d = d.copy(steps = hourly(w, StepsRecord.COUNT_TOTAL, { it.toDouble() }) { readAll<StepsRecord>(range).map { RawAmount(it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.count.toDouble()) } })
        if (Metric.DISTANCE in metrics) d = d.copy(distanceM = hourly(w, DistanceRecord.DISTANCE_TOTAL, { it.inMeters }) { readAll<DistanceRecord>(range).map { RawAmount(it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.distance.inMeters) } })
        if (Metric.ACTIVE_KCAL in metrics) d = d.copy(activeKcal = hourly(w, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, { it.inKilocalories }) { readAll<ActiveCaloriesBurnedRecord>(range).map { RawAmount(it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.energy.inKilocalories) } })
        if (Metric.FLOORS in metrics) d = d.copy(floors = hourly(w, FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL, { it }) { readAll<FloorsClimbedRecord>(range).map { RawAmount(it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.floors) } })

        if (Metric.HEART_RATE in metrics) {
            val raw = ArrayList<HrSample>()
            for (r in readAll<HeartRateRecord>(range)) for (s in r.samples) raw.add(HrSample(s.time, off(s.time, r.startZoneOffset), s.beatsPerMinute.toInt()))
            d = d.copy(heartRate = HeartRateThinner.perMinute(raw))
        }
        if (Metric.RESTING_HR in metrics) days += perDay(readAll<RestingHeartRateRecord>(range), "restingHr", mean = true, { it.time }, { it.zoneOffset }) { it.beatsPerMinute.toDouble() }
        if (Metric.HRV in metrics) days += perDay(readAll<HeartRateVariabilityRmssdRecord>(range), "hrv", mean = true, { it.time }, { it.zoneOffset }) { it.heartRateVariabilityMillis }
        if (Metric.SPO2 in metrics) days += perDay(readAll<OxygenSaturationRecord>(range), "spo2", mean = true, { it.time }, { it.zoneOffset }) { it.percentage.value }
        if (Metric.VO2MAX in metrics) days += perDay(readAll<Vo2MaxRecord>(range), "vo2max", mean = false, { it.time }, { it.zoneOffset }) { it.vo2MillilitersPerMinuteKilogram }
        if (Metric.BODY_FAT in metrics) days += perDay(readAll<BodyFatRecord>(range), "bodyFatPct", mean = false, { it.time }, { it.zoneOffset }) { it.percentage.value }
        if (Metric.WEIGHT in metrics) {
            val ws = readAll<WeightRecord>(range)
            days += perDay(ws, "weightKg", mean = false, { it.time }, { it.zoneOffset }) { it.weight.inKilograms }
            d = d.copy(weight = ws.map { WeightSample(it.time, off(it.time, it.zoneOffset), it.weight.inKilograms) })
        }
        if (Metric.BLOOD_PRESSURE in metrics) d = d.copy(bloodPressure = readAll<BloodPressureRecord>(range).map {
            BpSample(it.time, off(it.time, it.zoneOffset), it.systolic.inMillimetersOfMercury, it.diastolic.inMillimetersOfMercury)
        }.filter { it.sys in 60.0..260.0 && it.dia in 30.0..160.0 })
        if (Metric.GLUCOSE in metrics) d = d.copy(glucose = readAll<BloodGlucoseRecord>(range).map {
            GlucoseSample(it.time, off(it.time, it.zoneOffset), it.level.inMilligramsPerDeciliter, mealOf(it.relationToMeal))
        })
        if (Metric.SLEEP in metrics) d = d.copy(sleep = sleep(readAll<SleepSessionRecord>(range)))
        if (Metric.WORKOUTS in metrics) d = d.copy(workouts = workouts(readAll<ExerciseSessionRecord>(range), metrics))
        return d.copy(days = days)
    }

    private suspend inline fun <reified T : Record> readAll(range: TimeRangeFilter): List<T> {
        val out = ArrayList<T>()
        var token: String? = null
        do {
            val r = client.readRecords(ReadRecordsRequest(recordType = T::class, timeRangeFilter = range, pageSize = 5000, pageToken = token))
            out += r.records
            token = r.pageToken
        } while (!token.isNullOrEmpty())
        return out
    }

    /** One bucket per hour from Health Connect's own aggregation (it already de-duplicates apps and watches). */
    private suspend fun <T : Any> hourly(
        w: Window, metric: androidx.health.connect.client.aggregate.AggregateMetric<T>, conv: (T) -> Double,
        raw: suspend () -> List<RawAmount>,
    ): List<HourBucket> {
        val start = w.since.atZone(zone).truncatedTo(ChronoUnit.HOURS).toInstant()
        val res = client.aggregateGroupByDuration(
            AggregateGroupByDurationRequest(setOf(metric), TimeRangeFilter.between(start, w.until), Duration.ofHours(1)),
        )
        val out = res.mapNotNull { g ->
            val v = g.result[metric] ?: return@mapNotNull null
            val x = conv(v)
            if (x <= 0.0) null else HourBucket(g.startTime, g.zoneOffset, x)
        }
        if (out.isNotEmpty()) return out
        // aggregation empty: either really no data, or the writing app is not in Health Connect's priority list
        return HourFallback.buckets(raw(), zone)
    }

    private fun <R : Any> perDay(
        recs: List<R>, field: String, mean: Boolean, time: (R) -> Instant, zo: (R) -> ZoneOffset?, value: (R) -> Double,
    ): List<DayValue> {
        val byDay = LinkedHashMap<LocalDate, MutableList<Pair<Instant, Double>>>()
        for (r in recs) {
            val t = time(r)
            byDay.getOrPut(t.atOffset(off(t, zo(r))).toLocalDate()) { mutableListOf() }.add(t to value(r))
        }
        return byDay.map { (day, l) ->
            val v = if (mean) l.map { it.second }.average() else l.maxBy { it.first }.second
            DayValue(day.toString(), field, v)
        }
    }

    private fun mealOf(rel: Int): String? = when (rel) { // BloodGlucoseRecord.RELATION_TO_MEAL_*
        1 -> "general"; 2 -> "fasting"; 3 -> "before_meal"; 4 -> "after_meal"; else -> null
    }

    private fun sleep(sessions: List<SleepSessionRecord>): List<SleepSeg> {
        val out = ArrayList<SleepSeg>()
        for (s in sessions) {
            val so = off(s.startTime, s.startZoneOffset)
            val eo = off(s.endTime, s.endZoneOffset)
            if (s.stages.isEmpty()) {
                out += SleepSeg(s.startTime, so, s.endTime, eo, "sleeping")
            } else for (st in s.stages) {
                out += SleepSeg(st.startTime, off(st.startTime, s.startZoneOffset), st.endTime, off(st.endTime, s.endZoneOffset), stageName(st.stage))
            }
        }
        return out
    }

    // SleepSessionRecord.STAGE_TYPE_*
    private fun stageName(t: Int) = when (t) {
        1, 7 -> "awake"; 2 -> "sleeping"; 3 -> "out_of_bed"; 4 -> "light"; 5 -> "deep"; 6 -> "rem"; else -> "unknown"
    }

    private suspend fun workouts(recs: List<ExerciseSessionRecord>, metrics: Set<Metric>): List<WorkoutItem> = recs.map { r ->
        var dist: Double? = null; var kcal: Double? = null; var hr: Int? = null
        val granted = grantedPermissions()
        val wanted = HashSet<androidx.health.connect.client.aggregate.AggregateMetric<*>>()
        if (HealthPermission.getReadPermission(DistanceRecord::class) in granted) wanted += DistanceRecord.DISTANCE_TOTAL
        if (HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in granted) wanted += ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
        if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) wanted += HeartRateRecord.BPM_AVG
        if (wanted.isNotEmpty()) runCatching {
            val a = client.aggregate(AggregateRequest(wanted, TimeRangeFilter.between(r.startTime, r.endTime)))
            dist = a[DistanceRecord.DISTANCE_TOTAL]?.inMeters
            kcal = a[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories
            hr = a[HeartRateRecord.BPM_AVG]?.toInt()
        }
        WorkoutItem(r.startTime, off(r.startTime, r.startZoneOffset), r.endTime, off(r.endTime, r.endZoneOffset), exerciseName(r.exerciseType), dist, kcal, hr)
    }

    companion object {
        private val names = mapOf(
            8 to "Biking", 9 to "Biking", 56 to "Running", 57 to "Running", 79 to "Walking", 74 to "Swimming", 73 to "Swimming",
            70 to "StrengthTraining", 81 to "StrengthTraining", 83 to "Yoga", 37 to "Hiking", 48 to "Pilates", 36 to "Hiit",
            25 to "Elliptical", 53 to "Rowing", 54 to "Rowing", 64 to "Soccer", 76 to "Tennis", 16 to "Dancing", 71 to "Stretching",
            61 to "Skiing", 62 to "Snowboarding", 68 to "StairClimbing", 69 to "StairClimbing", 51 to "Climbing", 44 to "MartialArts",
            11 to "Boxing", 5 to "Basketball", 78 to "Volleyball", 75 to "TableTennis", 2 to "Badminton", 32 to "Golf", 0 to "Other",
        )
        fun exerciseName(type: Int) = names[type] ?: "Other"
    }
}
