package com.irvingguerra.litedash

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs

/** Local odometer and maintenance data. GPS segments must be submitted exactly once by the caller. */
enum class OdometerSource { MANUAL, GPS, OBD }

/** Exactly one automatic source may add to the cumulative odometer at a time. */
enum class OdometerInputMode { GPS, OBD, MANUAL }

data class OdometerCorrection(
    val timestamp: Long,
    val previousKm: Double,
    val correctedKm: Double,
    val note: String,
) {
    val differenceKm: Double get() = correctedKm - previousKm
}

data class OdometerReading(
    val totalKm: Double = 0.0,
    val initialized: Boolean = false,
    val source: OdometerSource = OdometerSource.MANUAL,
    val updatedAt: Long = 0L,
)

/** A service can be due by distance, by time, or whichever limit is reached first. */
data class ServiceSchedule(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val lastServiceKm: Double? = null,
    val intervalKm: Double? = null,
    val lastServiceAt: Long? = null,
    val intervalMonths: Int? = null,
    val note: String = "",
) {
    val nextDueKm: Double?
        get() = if (lastServiceKm != null && intervalKm != null && intervalKm > 0.0) {
            lastServiceKm + intervalKm
        } else null

    fun isDue(currentKm: Double, now: Long = System.currentTimeMillis()): Boolean {
        val distanceDue = nextDueKm?.let { currentKm >= it } ?: false
        val timeDue = lastServiceAt != null && intervalMonths != null && intervalMonths > 0 &&
            now >= addMonths(lastServiceAt, intervalMonths)
        return distanceDue || timeDue
    }

    fun dueDescription(currentKm: Double, now: Long = System.currentTimeMillis()): String {
        val kmLeft = nextDueKm?.minus(currentKm)
        val timeDue = lastServiceAt != null && intervalMonths != null && intervalMonths > 0 &&
            now >= addMonths(lastServiceAt, intervalMonths)
        return when {
            isDue(currentKm, now) -> "Jatuh tempo"
            kmLeft != null && kmLeft >= 0.0 -> "Sisa " + kmLeft.toLong() + " km"
            kmLeft != null -> "Terlambat " + abs(kmLeft).toLong() + " km"
            timeDue -> "Jatuh tempo"
            else -> "Jadwal belum ditetapkan"
        }
    }

    companion object {
        /** Initial suggestions only; adjust these intervals to the vehicle manufacturer's manual. */
        fun defaults(): List<ServiceSchedule> = listOf(
            ServiceSchedule(
                id = "engine-oil",
                title = "Ganti oli mesin",
                intervalKm = 5_000.0,
                intervalMonths = 6,
            ),
            ServiceSchedule(
                id = "automatic-transmission-oil",
                title = "Ganti oli transmisi matic",
                intervalKm = 40_000.0,
                intervalMonths = 24,
                note = "Interval awal yang dapat disesuaikan menurut jenis transmisi dan buku manual kendaraan.",
            ),
        )
    }
}

private fun addMonths(timestamp: Long, months: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = timestamp
        add(Calendar.MONTH, months)
    }.timeInMillis

/**
 * Stores odometer, correction history and editable maintenance schedules on-device.
 * This class does not start GPS/OBD polling or perform network access.
 */
class OdometerRepository(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    var reading by mutableStateOf(readReading())
        private set
    var corrections by mutableStateOf(readCorrections())
        private set
    var services by mutableStateOf(readServices())
        private set
    /** GPS remains the default for existing installs; OBD and manual-only must be selected explicitly. */
    var inputMode by mutableStateOf(readInputMode())
        private set

    fun setInputMode(mode: OdometerInputMode) {
        if (inputMode == mode) return
        inputMode = mode
        preferences.edit().putString(KEY_INPUT_MODE, mode.name).apply()
    }

    /** Set an absolute reading; any change to an initialized value is recorded as a correction. */
    fun setOdometer(totalKm: Double, note: String = "Pengaturan odometer") {
        require(totalKm.isFinite() && totalKm >= 0.0) { "Odometer harus berupa angka km yang valid." }
        val previous = reading
        if (previous.initialized && abs(previous.totalKm - totalKm) > 0.0001) {
            corrections = (corrections + OdometerCorrection(
                timestamp = System.currentTimeMillis(),
                previousKm = previous.totalKm,
                correctedKm = totalKm,
                note = note,
            )).takeLast(MAX_CORRECTIONS)
            persistCorrections()
        }
        reading = OdometerReading(totalKm, true, OdometerSource.MANUAL, System.currentTimeMillis())
        persistReading()
    }

    /** Add or subtract kilometres manually and retain an audit entry. */
    fun correctBy(deltaKm: Double, note: String) {
        require(deltaKm.isFinite() && deltaKm != 0.0) { "Koreksi harus bukan nol." }
        require(reading.initialized) { "Atur odometer awal terlebih dahulu." }
        val corrected = reading.totalKm + deltaKm
        require(corrected >= 0.0) { "Hasil koreksi tidak boleh negatif." }
        setOdometer(corrected, note.ifBlank { "Koreksi manual " + deltaKm + " km" })
    }

    /**
     * Add accepted GPS distance. The GPS producer must reject inaccurate/duplicate fixes
     * and call this once for each accepted segment. No initialized baseline means no update.
     */
    fun addGpsDistance(distanceKm: Double) {
        require(distanceKm.isFinite() && distanceKm > 0.0 && distanceKm <= MAX_DISTANCE_STEP_KM) {
            "Penambahan jarak GPS tidak valid."
        }
        if (inputMode != OdometerInputMode.GPS || !reading.initialized) return
        reading = reading.copy(
            totalKm = reading.totalKm + distanceKm,
            source = OdometerSource.GPS,
            updatedAt = System.currentTimeMillis(),
        )
        persistReading()
    }

    /** Only for a verified total-odometer PID, never distance-since-MIL. */
    fun setVerifiedObdOdometer(totalKm: Double) {
        require(totalKm.isFinite() && totalKm >= 0.0) { "Odometer OBD tidak valid." }
        if (inputMode != OdometerInputMode.OBD) return
        val now = System.currentTimeMillis()
        // A verified total-odometer PID may initialize a new installation.
        if (!reading.initialized) {
            reading = OdometerReading(totalKm, true, OdometerSource.OBD, now)
            persistReading()
            return
        }
        // Never roll back the cumulative reading when an ECU reports a stale value.
        if (totalKm < reading.totalKm) return
        reading = reading.copy(
            totalKm = totalKm,
            source = OdometerSource.OBD,
            updatedAt = now,
        )
        persistReading()
    }

    /** Add a preset or user-defined service, including a custom description and kilometre interval. */
    fun addService(
        title: String,
        intervalKm: Double?,
        intervalMonths: Int? = null,
        note: String = "",
        lastServiceKm: Double? = null,
        lastServiceAt: Long? = null,
    ): ServiceSchedule {
        require(title.isNotBlank()) { "Nama perawatan harus diisi." }
        require(intervalKm == null || intervalKm > 0.0 && intervalKm.isFinite()) { "Interval km harus lebih dari nol." }
        require(intervalMonths == null || intervalMonths > 0) { "Interval bulan harus lebih dari nol." }
        val item = ServiceSchedule(
            title = title.trim(),
            lastServiceKm = lastServiceKm,
            intervalKm = intervalKm,
            lastServiceAt = lastServiceAt,
            intervalMonths = intervalMonths,
            note = note.trim(),
        )
        services = services + item
        persistServices()
        return item
    }

    fun updateService(item: ServiceSchedule) {
        require(item.title.isNotBlank())
        require(item.intervalKm == null || item.intervalKm > 0.0 && item.intervalKm.isFinite())
        require(item.intervalMonths == null || item.intervalMonths > 0)
        services = services.map { if (it.id == item.id) item.copy(title = item.title.trim()) else it }
        persistServices()
    }

    /** Record completion at the current odometer and date; next due is calculated from this point. */
    fun markServiceDone(
        id: String,
        atKm: Double = reading.totalKm,
        at: Long = System.currentTimeMillis(),
    ) {
        require(atKm.isFinite() && atKm >= 0.0)
        services = services.map { item ->
            if (item.id == id) item.copy(lastServiceKm = atKm, lastServiceAt = at) else item
        }
        persistServices()
    }

    fun removeService(id: String) {
        services = services.filterNot { it.id == id }
        persistServices()
    }

    private fun readInputMode(): OdometerInputMode = runCatching {
        OdometerInputMode.valueOf(preferences.getString(KEY_INPUT_MODE, OdometerInputMode.GPS.name)!!)
    }.getOrDefault(OdometerInputMode.GPS)

    private fun persistReading() {
        preferences.edit().putString(KEY_READING, JSONObject()
            .put("totalKm", reading.totalKm)
            .put("initialized", reading.initialized)
            .put("source", reading.source.name)
            .put("updatedAt", reading.updatedAt)
            .toString()).apply()
    }

    private fun persistCorrections() {
        val array = JSONArray()
        corrections.forEach { item ->
            array.put(JSONObject()
                .put("timestamp", item.timestamp)
                .put("previousKm", item.previousKm)
                .put("correctedKm", item.correctedKm)
                .put("note", item.note))
        }
        preferences.edit().putString(KEY_CORRECTIONS, array.toString()).apply()
    }

    private fun persistServices() {
        val array = JSONArray()
        services.forEach { item ->
            array.put(JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("lastServiceKm", item.lastServiceKm ?: JSONObject.NULL)
                .put("intervalKm", item.intervalKm ?: JSONObject.NULL)
                .put("lastServiceAt", item.lastServiceAt ?: JSONObject.NULL)
                .put("intervalMonths", item.intervalMonths ?: JSONObject.NULL)
                .put("note", item.note))
        }
        preferences.edit().putString(KEY_SERVICES, array.toString()).apply()
    }

    private fun readReading(): OdometerReading = runCatching {
        val stored = preferences.getString(KEY_READING, null) ?: return@runCatching OdometerReading()
        val json = JSONObject(stored)
        OdometerReading(
            totalKm = json.optDouble("totalKm", 0.0),
            initialized = json.optBoolean("initialized", false),
            source = runCatching { OdometerSource.valueOf(json.optString("source")) }
                .getOrDefault(OdometerSource.MANUAL),
            updatedAt = json.optLong("updatedAt", 0L),
        )
    }.getOrDefault(OdometerReading())

    private fun readCorrections(): List<OdometerCorrection> = runCatching {
        val array = JSONArray(preferences.getString(KEY_CORRECTIONS, "[]"))
        (0 until array.length()).map { i ->
            array.getJSONObject(i).let { json ->
                OdometerCorrection(
                    timestamp = json.getLong("timestamp"),
                    previousKm = json.getDouble("previousKm"),
                    correctedKm = json.getDouble("correctedKm"),
                    note = json.optString("note"),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun readServices(): List<ServiceSchedule> = runCatching {
        val stored = preferences.getString(KEY_SERVICES, null)
            ?: return@runCatching ServiceSchedule.defaults()
        val array = JSONArray(stored)
        (0 until array.length()).map { i ->
            array.getJSONObject(i).let { json ->
                ServiceSchedule(
                    id = json.getString("id"),
                    title = json.getString("title"),
                    lastServiceKm = json.optNullableDouble("lastServiceKm"),
                    intervalKm = json.optNullableDouble("intervalKm"),
                    lastServiceAt = json.optNullableLong("lastServiceAt"),
                    intervalMonths = json.optNullableInt("intervalMonths"),
                    note = json.optString("note"),
                )
            }
        }
    }.getOrDefault(ServiceSchedule.defaults())

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (isNull(key) || !has(key)) null else optDouble(key).takeIf { it.isFinite() }

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (isNull(key) || !has(key)) null else optLong(key)

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (isNull(key) || !has(key)) null else optInt(key)

    private companion object {
        const val STORE = "vehicle_odometer_and_service"
        const val KEY_READING = "reading"
        const val KEY_INPUT_MODE = "input_mode"
        const val KEY_CORRECTIONS = "corrections"
        const val KEY_SERVICES = "services"
        const val MAX_CORRECTIONS = 200
        const val MAX_DISTANCE_STEP_KM = 2_000.0
    }
}
