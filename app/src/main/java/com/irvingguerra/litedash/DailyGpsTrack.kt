package com.irvingguerra.litedash

import android.content.Context
import android.location.Location
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Jejak GPS harian yang disimpan di perangkat. Hanya menerima titik GPS yang akurat,
 * bergerak, dan berurutan secara masuk akal. Tidak menggunakan jaringan.
 */
internal class DailyGpsTrack(context: Context) {
    private val prefs = context.getSharedPreferences("daily_gps_track", Context.MODE_PRIVATE)
    private val lock = Any()
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    data class Point(val latitude: Double, val longitude: Double, val time: Long)

    var today by mutableStateOf<List<Point>>(emptyList())
        private set

    private var activeDay = dateFormat.format(Date())
    private var lastSavedAt = 0L
    private var lastSaved: Location? = null

    init {
        loadToday()
    }

    private fun loadToday() = synchronized(lock) {
        activeDay = dateFormat.format(Date())
        val raw = prefs.getString(activeDay, null)
        val parsed = runCatching {
            val array = JSONArray(raw ?: "[]")
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val lat = item.optDouble("lat", Double.NaN)
                    val lon = item.optDouble("lon", Double.NaN)
                    val time = item.optLong("time", 0L)
                    if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 &&
                        lon in -180.0..180.0 && time > 0L
                    ) add(Point(lat, lon, time))
                }
            }
        }.getOrDefault(emptyList())
        today = parsed
        lastSaved = parsed.lastOrNull()?.let {
            Location("daily-track").apply {
                latitude = it.latitude
                longitude = it.longitude
                time = it.time
            }
        }
        lastSavedAt = parsed.lastOrNull()?.time ?: 0L
    }

    fun record(location: Location) = synchronized(lock) {
        val day = dateFormat.format(Date())
        if (day != activeDay) loadToday()
        if (location.provider != android.location.LocationManager.GPS_PROVIDER ||
            !location.hasAccuracy() || location.accuracy > 30f ||
            location.latitude == 0.0 && location.longitude == 0.0
        ) return@synchronized

        var previous = lastSaved
        if (previous != null) {
            val elapsed = location.time - previous.time
            if (elapsed <= 0L) return@synchronized
            // Setelah jeda GPS panjang, mulai segmen baru; jangan menolak semua titik berikutnya.
            if (elapsed > 120_000L) {
                previous = null
                lastSaved = null
                lastSavedAt = 0L
            } else {
                val distance = previous.distanceTo(location).toDouble()
                if (!distance.isFinite() || distance < 12.0) return@synchronized
                val speed = distance / elapsed * 3_600.0
                if (speed > 180.0) return@synchronized
                if (location.time - lastSavedAt < 5_000L) return@synchronized
            }
        }

        val next = (today + Point(location.latitude, location.longitude, location.time)).takeLast(5_000)
        val array = JSONArray()
        next.forEach { point ->
            array.put(JSONObject().put("lat", point.latitude).put("lon", point.longitude).put("time", point.time))
        }
        // Satu commit atomik agar jejak terakhir tidak rusak saat aplikasi ditutup.
        prefs.edit().putString(activeDay, array.toString()).apply()
        // Maksimal tujuh hari disimpan; hapus kunci lama berdasarkan format tanggal.
        prefs.all.keys.filter { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && it < activeDay }
            .sorted().take((prefs.all.keys.count { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) } - 6).coerceAtLeast(0))
            .forEach { prefs.edit().remove(it).apply() }
        today = next
        lastSaved = Location("daily-track").apply {
            latitude = location.latitude
            longitude = location.longitude
            time = location.time
        }
        lastSavedAt = location.time
    }
}
