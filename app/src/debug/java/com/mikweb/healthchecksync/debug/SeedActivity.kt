package com.mikweb.healthchecksync.debug

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Debug-only: writes synthetic records for the last 3 days so the sync can be tried on an emulator. */
class SeedActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            try {
                val c = HealthConnectClient.getOrCreate(this@SeedActivity)
                val zo = ZoneId.systemDefault().rules.getOffset(Instant.now())
                val now = Instant.now().truncatedTo(ChronoUnit.HOURS)
                val recs = ArrayList<Record>()
                for (d in 0 until 3) for (h in 7..20) {
                    val s = now.minus(d.toLong(), ChronoUnit.DAYS).minus((now.atZone(ZoneId.systemDefault()).hour - h).toLong().coerceAtLeast(0), ChronoUnit.HOURS)
                    if (s.isAfter(now)) continue
                    val e = s.plus(40, ChronoUnit.MINUTES)
                    recs += StepsRecord(s, zo, e, zo, 300L + h * 10 + d, Metadata.manualEntry())
                    recs += DistanceRecord(s, zo, e, zo, Length.meters(200.0 + h), Metadata.manualEntry())
                    recs += ActiveCaloriesBurnedRecord(s, zo, e, zo, Energy.kilocalories(15.0 + d), Metadata.manualEntry())
                    recs += HeartRateRecord(s, zo, e, zo, (0 until 8).map { HeartRateRecord.Sample(s.plusSeconds(it * 300L), (60 + it + h % 10).toLong()) }, Metadata.manualEntry())
                }
                val t = now.minus(30, ChronoUnit.MINUTES)
                recs += WeightRecord(t, zo, Mass.kilograms(78.2), Metadata.manualEntry())
                recs += RestingHeartRateRecord(t, zo, 54L, Metadata.manualEntry())
                recs += BloodPressureRecord(time = t, zoneOffset = zo, systolic = Pressure.millimetersOfMercury(128.0), diastolic = Pressure.millimetersOfMercury(82.0), metadata = Metadata.manualEntry())
                recs += BloodGlucoseRecord(time = t, zoneOffset = zo, level = BloodGlucose.milligramsPerDeciliter(96.0), relationToMeal = 2, metadata = Metadata.manualEntry())
                val ss = now.minus(14, ChronoUnit.HOURS)
                recs += SleepSessionRecord(ss, zo, ss.plus(7, ChronoUnit.HOURS), zo, metadata = Metadata.manualEntry(), stages = listOf(
                    SleepSessionRecord.Stage(ss, ss.plus(2, ChronoUnit.HOURS), SleepSessionRecord.STAGE_TYPE_LIGHT),
                    SleepSessionRecord.Stage(ss.plus(2, ChronoUnit.HOURS), ss.plus(4, ChronoUnit.HOURS), SleepSessionRecord.STAGE_TYPE_DEEP),
                    SleepSessionRecord.Stage(ss.plus(4, ChronoUnit.HOURS), ss.plus(7, ChronoUnit.HOURS), SleepSessionRecord.STAGE_TYPE_REM),
                ))
                recs += ExerciseSessionRecord(startTime = now.minus(5, ChronoUnit.HOURS), startZoneOffset = zo, endTime = now.minus(4, ChronoUnit.HOURS), endZoneOffset = zo, exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, title = "Run", metadata = Metadata.manualEntry())
                c.insertRecords(recs)
                Log.i("HCSeed", "inserted ${recs.size} records")
            } catch (e: Throwable) {
                Log.e("HCSeed", "seed failed", e)
            }
            finish()
        }
    }
}
