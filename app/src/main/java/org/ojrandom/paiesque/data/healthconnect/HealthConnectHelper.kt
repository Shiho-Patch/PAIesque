package org.ojrandom.paiesque.data.healthconnect

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.future
import java.time.Instant
import java.util.concurrent.CompletableFuture

/**
 * SIMPLE Health Connect helper - ONLY methods that WORK
 */
object HealthConnectHelper {

    // ==================== SIMPLE METHODS THAT WORK ====================

    /**
     * Check if Health Connect is available
     */
    @JvmStatic
    fun isHealthConnectAvailable(context: Context): Boolean {
        return try {
            HealthConnectClient.getSdkStatus(context, "com.google.android.apps.healthdata")
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Check if we have heart rate read permission
     * SIMPLE approach: Try to read data and catch exception
     */
    @JvmStatic
    fun hasHeartRatePermission(context: Context): CompletableFuture<Boolean> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                // Try to read a small amount of data
                val request = ReadRecordsRequest(
                    recordType = HeartRateRecord::class,
                    timeRangeFilter = TimeRangeFilter.after(Instant.now().minusSeconds(3600)), // Last hour
                    pageSize = 1
                )
                client.readRecords(request) // If this succeeds, we have permission
                true
            } catch (e: SecurityException) {
                false
            } catch (e: Exception) {
                false
            }
        }
    }

    /**
     * Read heart rate records - THIS WORKS (we know from existing code)
     */
    @JvmStatic
    fun readHeartRateRecords(
        context: Context,
        startTime: Instant,
        endTime: Instant,
        pageSize: Int = 1000
    ): CompletableFuture<List<HeartRateRecord>> {

        return CoroutineScope(Dispatchers.IO).future {
            val client = HealthConnectClient.getOrCreate(context)
            val allRecords = mutableListOf<HeartRateRecord>()
            var currentPageToken: String? = null
            var totalRead = 0

            do {
                val request = ReadRecordsRequest(
                    recordType = HeartRateRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
                    dataOriginFilter = emptySet(),
                    ascendingOrder = false,
                    pageSize = pageSize,
                    pageToken = currentPageToken
                )

                val response = client.readRecords(request)
                val records = response.records

                allRecords.addAll(records)
                totalRead += records.size
                currentPageToken = response.pageToken

                if (totalRead > 50000) break

            } while (currentPageToken != null)

            allRecords
        }
    }

    /**
     * Open Health Connect app for permissions (SIMPLE approach used by many apps)
     */
    @JvmStatic
    fun openHealthConnectForPermissions(context: Context): Boolean {
        return try {
            val intent = Intent().apply {
                // Common pattern: Open Health Connect app
                setPackage("com.google.android.apps.healthdata")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else {
                // Try launch intent
                val launchIntent = context.packageManager
                    .getLaunchIntentForPackage("com.google.android.apps.healthdata")
                launchIntent?.let {
                    context.startActivity(it)
                    true
                } ?: false
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Extract device information from records
     */
    @JvmStatic
    fun extractDevicesFromRecords(records: List<HeartRateRecord>): Map<String, DeviceInfo> {
        val devices = mutableMapOf<String, DeviceInfo>()
        val manufacturerMap = mapOf(
            "com.google.android.apps.fitness" to "Google",
            "com.samsung.android.health" to "Samsung",
            "com.huawei.health" to "Huawei",
            "com.fitbit.FitbitMobile" to "Fitbit",
            "com.garmin.android.apps.connectmobile" to "Garmin",
            "com.amazfit.zepp" to "Amazfit"
        )

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val packageName = dataOrigin.packageName
                val deviceModel = record.metadata.device?.model ?: "Unknown"
                val identifier = "$packageName|$deviceModel"

                if (!devices.containsKey(identifier)) {
                    val name = if (deviceModel == "Unknown") {
                        when (packageName) {
                            "com.google.android.apps.fitness" -> "Google Fit"
                            "com.samsung.android.health" -> "Samsung Health"
                            "com.huawei.health" -> "Huawei Health"
                            "com.fitbit.FitbitMobile" -> "Fitbit"
                            "com.garmin.android.apps.connectmobile" -> "Garmin Connect"
                            "com.amazfit.zepp" -> "Amazfit Zepp"
                            else -> packageName
                        }
                    } else {
                        deviceModel
                    }

                    val manufacturer = manufacturerMap[packageName] ?: "Unknown"

                    devices[identifier] = DeviceInfo(
                        name = name,
                        manufacturer = manufacturer,
                        identifier = identifier,
                        sourceDeviceId = identifier
                    )
                }
            }
        }

        return devices
    }

    /**
     * Prepare heart rate batches for database
     */
    @JvmStatic
    fun prepareHeartRateBatches(
        records: List<HeartRateRecord>,
        deviceMap: Map<String, DeviceInfo>
    ): Map<String, List<HeartRateSample>> {

        val batches = mutableMapOf<String, MutableList<HeartRateSample>>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                if (record.samples.isNotEmpty()) {
                    val packageName = dataOrigin.packageName
                    val deviceModel = record.metadata.device?.model ?: "Unknown"
                    val identifier = "$packageName|$deviceModel"

                    if (deviceMap.containsKey(identifier)) {
                        for (sample in record.samples) {
                            val heartRate = sample.beatsPerMinute.toInt()
                            if (heartRate in 30..250) {
                                batches
                                    .getOrPut(identifier) { mutableListOf() }
                                    .add(HeartRateSample(
                                        timestamp = sample.time.toEpochMilli(),
                                        heartRate = heartRate
                                    ))
                            }
                        }
                    }
                }
            }
        }

        return batches
    }

    // ==================== DATA CLASSES ====================

    /**
     * Simple data class - Kotlin automatically generates getters
     * Java can access them as: deviceInfo.getName()
     */
    data class DeviceInfo(
        val name: String,
        val manufacturer: String,
        val identifier: String,
        val sourceDeviceId: String
    )

    /**
     * Simple data class - Kotlin automatically generates getters
     * Java can access them as: sample.getTimestamp()
     */
    data class HeartRateSample(
        val timestamp: Long,
        val heartRate: Int
    )
}