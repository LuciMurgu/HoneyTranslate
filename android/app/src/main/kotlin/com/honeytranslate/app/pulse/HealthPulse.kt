package com.honeytranslate.app.pulse

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.honeytranslate.core.BpmSample
import com.honeytranslate.core.HistoryEntry
import com.honeytranslate.core.PulseMath
import com.honeytranslate.core.PulseSnapshot
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Optional pulse from a watch, read through Health Connect only while the app is open.
 *
 * Asks for the smallest set that does the job: heart rate and heart rate variability,
 * read only. No writing, no background reading, no history beyond 3 days.
 * Readings stay on the phone, next to the summary they belong to.
 */
object HealthPulse {
    const val PROVIDER = "com.google.android.apps.healthdata"

    val PERMISSIONS: Set<String> = setOf(
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
    )

    enum class Availability { Ready, NeedsInstall, Unsupported }

    fun availability(context: Context): Availability = when (HealthConnectClient.getSdkStatus(context, PROVIDER)) {
        HealthConnectClient.SDK_AVAILABLE -> Availability.Ready
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Availability.NeedsInstall
        else -> Availability.Unsupported
    }

    /** Play Store page to install or update Health Connect (Android 13 and older). */
    fun installIntent(): Intent = Intent(Intent.ACTION_VIEW).apply {
        setPackage("com.android.vending")
        data = Uri.parse("market://details?id=$PROVIDER&url=healthconnect%3A%2F%2Fonboarding")
        putExtra("overlay", true)
        putExtra("callerId", "com.honeytranslate.app")
    }

    fun permissionContract() = PermissionController.createRequestPermissionResultContract()

    private fun client(context: Context): HealthConnectClient? =
        if (availability(context) == Availability.Ready) HealthConnectClient.getOrCreate(context) else null

    /** True when heart rate may be read (HRV is optional: not every watch records it). */
    suspend fun canRead(context: Context): Boolean = runCatching {
        val granted = client(context)?.permissionController?.getGrantedPermissions() ?: return false
        HealthPermission.getReadPermission(HeartRateRecord::class) in granted
    }.getOrDefault(false)

    /** Hands every permission back to Health Connect (when the user turns pulse off). */
    suspend fun revoke(context: Context) {
        runCatching { client(context)?.permissionController?.revokeAllPermissions() }
    }

    /**
     * Reads the pulse around one summary. Watches sync to Health Connect in batches,
     * so the reading can be empty at first and fill in later ("Check again").
     */
    suspend fun read(context: Context, entry: HistoryEntry, now: Long = System.currentTimeMillis()): PulseSnapshot? {
        val hc = client(context) ?: return null
        if (!canRead(context)) return null
        val at = entry.createdAt
        val from = at - PulseMath.BEFORE_MS
        val to = maxOf(at + PulseMath.AFTER_MS, (entry.playedAt ?: 0) + PulseMath.LISTEN_MS).coerceAtMost(now)
        return runCatching {
            val samples = heartRate(hc, from, to)
            val usual = hc.aggregate(
                AggregateRequest(setOf(HeartRateRecord.BPM_AVG), range(at - PulseMath.USUAL_MS, from))
            )[HeartRateRecord.BPM_AVG]?.toInt()
            val hrv = hc.readRecords(
                ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, range(from, at + PulseMath.AFTER_MS))
            ).records.map { it.heartRateVariabilityMillis }.takeIf { it.isNotEmpty() }?.sorted()?.let { it[it.size / 2] }
            PulseSnapshot(
                messageBpm = PulseMath.median(samples, from, at + PulseMath.AFTER_MS),
                usualBpm = usual,
                listeningBpm = entry.playedAt?.let { PulseMath.median(samples, it, it + PulseMath.LISTEN_MS) },
                hrvMs = hrv?.roundToInt(),
                readAt = now,
            )
        }.getOrNull()
    }

    private suspend fun heartRate(hc: HealthConnectClient, from: Long, to: Long): List<BpmSample> {
        val out = mutableListOf<BpmSample>()
        var token: String? = null
        do {
            val page = hc.readRecords(
                ReadRecordsRequest(HeartRateRecord::class, range(from, to), pageSize = 1000, pageToken = token)
            )
            page.records.forEach { r -> r.samples.forEach { out += BpmSample(it.time.toEpochMilli(), it.beatsPerMinute.toInt()) } }
            token = page.pageToken
        } while (token != null && out.size < 20_000)
        return out
    }

    private fun range(from: Long, to: Long) =
        TimeRangeFilter.between(Instant.ofEpochMilli(from), Instant.ofEpochMilli(maxOf(from + 1, to)))
}
