package com.mikweb.healthchecksync.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class DeviceInfo(val label: String, val model: String, val os: String, val app: String)

/** Builds the JSON body of contract v1 (docs/server-notes.md). Pure function: no Android classes. */
object PayloadBuilder {
    const val VERSION = 1

    fun build(device: DeviceInfo, since: Instant, until: Instant, d: SyncData): JSONObject {
        val root = JSONObject()
        root.put("v", VERSION)
        root.put("device", JSONObject()
            .put("label", device.label.take(60)).put("model", device.model.take(80))
            .put("os", device.os.take(40)).put("app", device.app.take(20)))
        root.put("since", Iso.format(since))
        root.put("until", Iso.format(until))

        if (d.days.isNotEmpty()) {
            val byDay = LinkedHashMap<String, JSONObject>()
            for (v in d.days.sortedBy { it.day }) {
                byDay.getOrPut(v.day) { JSONObject().put("day", v.day) }.put(v.field, round(v.value, 2))
            }
            root.put("days", JSONArray(byDay.values.toList()))
        }

        val hourly = JSONObject()
        fun hourlyOf(name: String, l: List<HourBucket>, decimals: Int) {
            val arr = JSONArray()
            for (b in l.sortedBy { it.start }) {
                if (b.value <= 0.0 || b.value.isNaN()) continue // "do not send zero buckets"
                arr.put(JSONObject().put("t", Iso.format(b.start, b.offset)).put("v", round(b.value, decimals)))
            }
            if (arr.length() > 0) hourly.put(name, arr)
        }
        hourlyOf("steps", d.steps, 0)
        hourlyOf("distanceM", d.distanceM, 1)
        hourlyOf("activeKcal", d.activeKcal, 1)
        hourlyOf("floors", d.floors, 1)
        if (hourly.length() > 0) root.put("hourly", hourly)

        val samples = JSONObject()
        if (d.heartRate.isNotEmpty()) samples.put("heartRate", JSONArray(d.heartRate.sortedBy { it.time }.map {
            JSONObject().put("t", Iso.format(it.time, it.offset)).put("bpm", it.bpm)
        }))
        if (d.spo2.isNotEmpty()) samples.put("spo2", JSONArray(d.spo2.sortedBy { it.time }.map {
            JSONObject().put("t", Iso.format(it.time, it.offset)).put("percentage", round(it.percentage, 1))
        }))
        if (d.sleep.isNotEmpty()) samples.put("sleep", JSONArray(d.sleep.sortedBy { it.start }.map {
            JSONObject().put("start", Iso.format(it.start, it.startOffset)).put("end", Iso.format(it.end, it.endOffset)).put("stage", it.stage)
        }))
        if (d.bloodPressure.isNotEmpty()) samples.put("bloodPressure", JSONArray(d.bloodPressure.sortedBy { it.time }.map {
            JSONObject().put("t", Iso.format(it.time, it.offset)).put("sys", round(it.sys, 0)).put("dia", round(it.dia, 0))
        }))
        if (d.glucose.isNotEmpty()) samples.put("glucose", JSONArray(d.glucose.sortedBy { it.time }.map {
            val o = JSONObject().put("t", Iso.format(it.time, it.offset)).put("mgdl", round(it.mgdl, 1))
            if (it.meal != null) o.put("meal", it.meal)
            o
        }))
        if (d.weight.isNotEmpty()) samples.put("weight", JSONArray(d.weight.sortedBy { it.time }.map {
            JSONObject().put("t", Iso.format(it.time, it.offset)).put("kg", round(it.kg, 2))
        }))
        if (d.workouts.isNotEmpty()) samples.put("workouts", JSONArray(d.workouts.sortedBy { it.start }.map {
            val o = JSONObject().put("start", Iso.format(it.start, it.startOffset)).put("end", Iso.format(it.end, it.endOffset)).put("type", it.type)
            it.distanceM?.let { v -> o.put("distanceM", round(v, 0)) }
            it.kcal?.let { v -> o.put("kcal", round(v, 0)) }
            it.hrAvg?.let { v -> o.put("hrAvg", v) }
            o
        }))
        if (samples.length() > 0) root.put("samples", samples)
        return root
    }

    /** Test call for pairing / "ping" fallback: a valid, empty v1 body. */
    fun empty(device: DeviceInfo, now: Instant): JSONObject = build(device, now, now, SyncData())

    private fun round(v: Double, decimals: Int): Double {
        var f = 1.0
        repeat(decimals) { f *= 10 }
        return Math.round(v * f) / f
    }
}

/** Thins raw Health Connect heart-rate samples to at most one per minute (mean), as the contract requires. */
object HeartRateThinner {
    fun perMinute(raw: List<HrSample>): List<HrSample> {
        val buckets = java.util.TreeMap<Long, MutableList<HrSample>>()
        for (s in raw) {
            if (s.bpm !in 20..250) continue
            buckets.getOrPut(s.time.epochSecond / 60) { mutableListOf() }.add(s)
        }
        return buckets.map { (minute, list) ->
            val first = list.first()
            HrSample(Instant.ofEpochSecond(minute * 60), first.offset, Math.round(list.sumOf { it.bpm }.toDouble() / list.size).toInt())
        }
    }
}
