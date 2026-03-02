package org.ojrandom.paiesque.data.healthconnect

import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.future
import kotlinx.coroutines.runBlocking
import org.ojrandom.paiesque.logging.AppLogger
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CompletableFuture
import java.util.function.Consumer

/**
 * COMPLETE Health Connect interface
 */
object HealthConnectHelper {
    private const val TAG = "HealthConnectHelper"

    // Recording method constants
    private const val RECORDING_METHOD_AUTO_RECORDED = 2

    // Permission for reading all historical data
    private const val PERMISSION_READ_HEALTH_DATA_HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"

    private const val SYNC_OVERLAP_SECONDS: Long = 86400  // 24 hours in seconds

    // ==================== DATA CLASSES ====================

    data class HealthConnectDevice(
        val packageName: String,
        val manufacturer: String,
        val model: String,
        val type: Int,
        val identifier: String
    )

    data class HeartRateSample(
        val timestamp: Long,
        val heartRate: Int
    )

    // ADDED: HRV Sample data class
    data class HrvSample(
        val timestamp: Long,
        val hrvValue: Int
    )

    // ==================== AVAILABILITY CHECK ====================

    @JvmStatic
    fun isHealthConnectAvailable(context: Context): Boolean {
        return try {
            val sdkStatus = HealthConnectClient.getSdkStatus(context)
            AppLogger.d(TAG, "Health Connect SDK status: $sdkStatus")
            sdkStatus == HealthConnectClient.SDK_AVAILABLE
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error checking Health Connect availability", e)
            false
        }
    }

    // ==================== PERMISSIONS ====================

    @JvmStatic
    fun getRequiredReadPermissions(): Set<String> {
        return setOf(
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
            PERMISSION_READ_HEALTH_DATA_HISTORY  // Optional permission for full history
        )
    }

    @JvmStatic
    fun checkCurrentPermissions(context: Context): CompletableFuture<Set<String>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }
                AppLogger.d(TAG, "Current granted permissions: ${grantedPermissions.size}")
                grantedPermissions
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error checking permissions", e)
                emptySet()
            }
        }
    }

    @JvmStatic
    fun createPermissionLauncher(
        activity: AppCompatActivity,
        onResult: Consumer<Set<String>>
    ): ActivityResultLauncher<Set<String>> {
        return activity.registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { grantedPermissions -> onResult.accept(grantedPermissions) }
    }

    // ==================== READ RECORDS ====================

    @JvmStatic
    fun readHeartRateRecords(context: Context, days: Int = 30): CompletableFuture<List<HeartRateRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                // Check if history permission is granted
                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }
                val hasHistoryPermission = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)

                val endTime = Instant.now()
                val startTime = if (hasHistoryPermission && days == 0) {
                    // Request all data - use 10 years ago as "beginning of time"
                    AppLogger.i(TAG, "Reading ALL historical heart rate data (history permission granted)")
                    endTime.minusSeconds(365 * 10 * 24 * 60 * 60L) // 10 years
                } else {
                    // Use specified days
                    endTime.minusSeconds(days * 24 * 60 * 60L)
                }

                val allRecords = mutableListOf<HeartRateRecord>()
                var pageToken: String? = null

                do {
                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            startTime, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = pageToken
                    )

                    val response = runBlocking {
                        client.readRecords(request)
                    }

                    allRecords.addAll(response.records)
                    pageToken = response.pageToken

                } while (pageToken != null)

                val totalSamples = allRecords.sumOf { it.samples.size }
                val timeRangeMsg = if (hasHistoryPermission && days == 0) "all time" else "last $days days"
                AppLogger.i(TAG, "✅ Successfully read ${allRecords.size} heart rate records with $totalSamples samples ($timeRangeMsg)")

                if (allRecords.isNotEmpty()) {
                    logHeartRateRecords(allRecords.take(5))
                }

                allRecords
            } catch (e: SecurityException) {
                AppLogger.e(TAG, "❌ Missing READ_HEART_RATE permission", e)
                emptyList()
            } catch (e: Exception) {
                AppLogger.e(TAG, "❌ Error reading heart rate", e)
                emptyList()
            }
        }
    }

    @JvmStatic
    fun readHrvRecords(context: Context, days: Int = 30): CompletableFuture<List<HeartRateVariabilityRmssdRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                // Check if history permission is granted
                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }
                val hasHistoryPermission = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)

                val endTime = Instant.now()
                val startTime = if (hasHistoryPermission && days == 0) {
                    // Request all data - use 10 years ago as "beginning of time"
                    AppLogger.i(TAG, "Reading ALL historical HRV data (history permission granted)")
                    endTime.minusSeconds(365 * 10 * 24 * 60 * 60L) // 10 years
                } else {
                    // Use specified days
                    endTime.minusSeconds(days * 24 * 60 * 60L)
                }

                val allRecords = mutableListOf<HeartRateVariabilityRmssdRecord>()
                var pageToken: String? = null

                do {
                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            startTime, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = pageToken
                    )

                    val response = runBlocking {
                        client.readRecords(request)
                    }

                    allRecords.addAll(response.records)
                    pageToken = response.pageToken

                } while (pageToken != null)

                val timeRangeMsg = if (hasHistoryPermission && days == 0) "all time" else "last $days days"
                AppLogger.i(TAG, "✅ Successfully read ${allRecords.size} HRV (RMSSD) records ($timeRangeMsg)")

                if (allRecords.isNotEmpty()) {
                    logHrvRecords(allRecords.take(5))
                }

                allRecords
            } catch (e: SecurityException) {
                AppLogger.e(TAG, "❌ Missing READ_HEART_RATE_VARIABILITY permission", e)
                emptyList()
            } catch (e: Exception) {
                AppLogger.e(TAG, "❌ Error reading HRV", e)
                emptyList()
            }
        }
    }

    // ==================== DEVICE EXTRACTION ====================

    @JvmStatic
    fun extractDevicesFromRecords(records: List<HeartRateRecord>): Map<String, HealthConnectDevice> {
        val devices = mutableMapOf<String, HealthConnectDevice>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val device = record.metadata.device
                val packageName = dataOrigin.packageName
                val manufacturer = device?.manufacturer ?: "Unknown"
                val model = device?.model ?: "Unknown"
                val type = device?.type ?: 0

                val identifier = "$manufacturer|$model|$type"

                if (!devices.containsKey(identifier)) {
                    devices[identifier] = HealthConnectDevice(
                        packageName = packageName,
                        manufacturer = manufacturer,
                        model = model,
                        type = type,
                        identifier = identifier
                    )
                    AppLogger.d(TAG, "Found device: $model, manufacturer: $manufacturer, type: $type, package: $packageName")
                }
            }
        }

        AppLogger.i(TAG, "Extracted ${devices.size} unique devices from ${records.size} records")
        return devices
    }

    // ADDED: Extract devices from HRV records
    @JvmStatic
    fun extractDevicesFromHrvRecords(records: List<HeartRateVariabilityRmssdRecord>): Map<String, HealthConnectDevice> {
        val devices = mutableMapOf<String, HealthConnectDevice>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val device = record.metadata.device
                val packageName = dataOrigin.packageName
                val manufacturer = device?.manufacturer ?: "Unknown"
                val model = device?.model ?: "Unknown"
                val type = device?.type ?: 0

                val identifier = "$manufacturer|$model|$type"

                if (!devices.containsKey(identifier)) {
                    devices[identifier] = HealthConnectDevice(
                        packageName = packageName,
                        manufacturer = manufacturer,
                        model = model,
                        type = type,
                        identifier = identifier
                    )
                    AppLogger.d(TAG, "Found HRV device: $model, manufacturer: $manufacturer, type: $type, package: $packageName")
                }
            }
        }

        AppLogger.i(TAG, "Extracted ${devices.size} unique devices from ${records.size} HRV records")
        return devices
    }

    @JvmStatic
    fun prepareHeartRateBatches(
        records: List<HeartRateRecord>,
        deviceMap: Map<String, HealthConnectDevice>
    ): Map<String, List<HeartRateSample>> {

        val batchMaps = mutableMapOf<String, MutableMap<Long, HeartRateSample>>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                if (record.samples.isNotEmpty()) {
                    val device = record.metadata.device
                    val manufacturer = device?.manufacturer ?: "Unknown"
                    val model = device?.model ?: "Unknown"
                    val type = device?.type ?: 0
                    val identifier = "$manufacturer|$model|$type"

                    if (deviceMap.containsKey(identifier)) {
                        val timestampMap = batchMaps.getOrPut(identifier) { mutableMapOf() }

                        for (sample in record.samples) {
                            val heartRate = sample.beatsPerMinute.toInt()
                            if (heartRate in 30..250) {
                                val timestamp = sample.time.toEpochMilli()
                                timestampMap[timestamp] = HeartRateSample(
                                    timestamp = timestamp,
                                    heartRate = heartRate
                                )
                            }
                        }
                    }
                }
            }
        }

        val result = batchMaps.mapValues { (_, timestampMap) ->
            timestampMap.values.toList()
        }

        val totalSamples = result.values.sumOf { it.size }
        AppLogger.i(TAG, "Prepared ${result.size} device batches with $totalSamples unique timestamp samples")

        return result
    }

    @JvmStatic
    fun prepareHrvBatches(
        records: List<HeartRateVariabilityRmssdRecord>,
        deviceMap: Map<String, HealthConnectDevice>
    ): Map<String, List<HrvSample>> {

        val batchMaps: MutableMap<String, MutableMap<Long, HrvSample>> = mutableMapOf()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val device = record.metadata.device
                val manufacturer = device?.manufacturer ?: "Unknown"
                val model = device?.model ?: "Unknown"
                val type = device?.type ?: 0
                val identifier = "$manufacturer|$model|$type"

                if (deviceMap.containsKey(identifier)) {
                    val timestampMap: MutableMap<Long, HrvSample> = batchMaps.getOrPut(identifier) { mutableMapOf() }

                    val timestamp = record.time.toEpochMilli()
                    // Convert Double to Int (HRV is typically stored as milliseconds, so rounding is fine)
                    val hrvValue = record.heartRateVariabilityMillis.toInt()

                    timestampMap[timestamp] = HrvSample(
                        timestamp = timestamp,
                        hrvValue = hrvValue
                    )
                }
            }
        }

        val result: Map<String, List<HrvSample>> = batchMaps.mapValues { (_, timestampMap) ->
            timestampMap.values.toList()
        }

        val totalSamples = result.values.sumOf { it.size }
        AppLogger.i(TAG, "Prepared ${result.size} device batches with $totalSamples unique HRV samples")

        return result
    }

    // ==================== PERMISSION STATUS ====================

    enum class PermissionStatus {
        NOT_AVAILABLE,
        NOT_GRANTED,
        PARTIALLY_GRANTED,
        FULLY_GRANTED
    }

    @JvmStatic
    fun getPermissionStatus(context: Context): CompletableFuture<PermissionStatus> {
        return CoroutineScope(Dispatchers.IO).future {
            if (!isHealthConnectAvailable(context)) {
                return@future PermissionStatus.NOT_AVAILABLE
            }

            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }

                val requiredPermissions = getRequiredReadPermissions()
                val grantedCount = grantedPermissions.count { it in requiredPermissions }
                val totalCount = requiredPermissions.size

                return@future when {
                    grantedCount == 0 -> PermissionStatus.NOT_GRANTED
                    grantedCount < totalCount -> PermissionStatus.PARTIALLY_GRANTED
                    else -> PermissionStatus.FULLY_GRANTED
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error getting permission status", e)
                PermissionStatus.NOT_GRANTED
            }
        }
    }

    @JvmStatic
    fun getHealthConnectManageDataIntent(context: Context): Intent {
        return HealthConnectClient.getHealthConnectManageDataIntent(context)
    }

    // ==================== LOGGING ====================

    private fun logHeartRateRecords(records: List<HeartRateRecord>) {
        if (records.isEmpty()) return

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        AppLogger.i(TAG, "=== HEART RATE SAMPLES (first ${records.size}) ===")

        for ((index, record) in records.withIndex()) {
            if (record.samples.isNotEmpty()) {
                val sample = record.samples.first()
                val timeString = formatter.format(sample.time.atZone(ZoneOffset.UTC))
                val bpm = sample.beatsPerMinute
                val method = when (record.metadata.recordingMethod) {
                    RECORDING_METHOD_AUTO_RECORDED -> "AUTO"
                    else -> "MANUAL"
                }
                AppLogger.i(TAG, "[$index] $timeString - ${bpm}BPM ($method)")
            }
        }
    }

    private fun logHrvRecords(records: List<HeartRateVariabilityRmssdRecord>) {
        if (records.isEmpty()) return

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        AppLogger.i(TAG, "=== HRV RECORDS (first ${records.size}) ===")

        for ((index, record) in records.withIndex()) {
            val timeString = formatter.format(record.time.atZone(ZoneOffset.UTC))
            val hrvMs = record.heartRateVariabilityMillis
            AppLogger.i(TAG, "[$index] $timeString - ${hrvMs}ms RMSSD")
        }
    }

    @JvmStatic
    fun readHeartRateRecordsSince(context: Context, sinceTimestamp: Long): CompletableFuture<List<HeartRateRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                val endTime = Instant.now()
                val startTime = Instant.ofEpochMilli(sinceTimestamp)

                // Add 1-hour overlap to catch edge cases
                val startTimeWithOverlap = startTime.minusSeconds(SYNC_OVERLAP_SECONDS) // 1 hour overlap

                AppLogger.i(TAG, "Reading heart rate data since ${startTimeWithOverlap} (with 1h overlap)")

                val allRecords = mutableListOf<HeartRateRecord>()
                var pageToken: String? = null

                do {
                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            startTimeWithOverlap, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = pageToken
                    )

                    val response = runBlocking {
                        client.readRecords(request)
                    }

                    allRecords.addAll(response.records)
                    pageToken = response.pageToken

                } while (pageToken != null)

                val totalSamples = allRecords.sumOf { it.samples.size }
                AppLogger.i(TAG, "✅ Successfully read ${allRecords.size} heart rate records with $totalSamples samples (since ${startTimeWithOverlap})")

                if (allRecords.isNotEmpty()) {
                    logHeartRateRecords(allRecords.take(5))
                }

                allRecords
            } catch (e: SecurityException) {
                AppLogger.e(TAG, "❌ Missing READ_HEART_RATE permission", e)
                emptyList()
            } catch (e: Exception) {
                AppLogger.e(TAG, "❌ Error reading heart rate", e)
                emptyList()
            }
        }
    }

    @JvmStatic
    fun readHrvRecordsSince(context: Context, sinceTimestamp: Long): CompletableFuture<List<HeartRateVariabilityRmssdRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                val endTime = Instant.now()
                val startTime = Instant.ofEpochMilli(sinceTimestamp)

                // Add 1-hour overlap to catch edge cases
                val startTimeWithOverlap = startTime.minusSeconds(SYNC_OVERLAP_SECONDS) // 1 hour overlap

                AppLogger.i(TAG, "Reading HRV data since ${startTimeWithOverlap} (with 1h overlap)")

                val allRecords = mutableListOf<HeartRateVariabilityRmssdRecord>()
                var pageToken: String? = null

                do {
                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            startTimeWithOverlap, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = pageToken
                    )

                    val response = runBlocking {
                        client.readRecords(request)
                    }

                    allRecords.addAll(response.records)
                    pageToken = response.pageToken

                } while (pageToken != null)

                AppLogger.i(TAG, "✅ Successfully read ${allRecords.size} HRV (RMSSD) records (since ${startTimeWithOverlap})")

                if (allRecords.isNotEmpty()) {
                    logHrvRecords(allRecords.take(5))
                }

                allRecords
            } catch (e: SecurityException) {
                AppLogger.e(TAG, "❌ Missing READ_HEART_RATE_VARIABILITY permission", e)
                emptyList()
            } catch (e: Exception) {
                AppLogger.e(TAG, "❌ Error reading HRV", e)
                emptyList()
            }
        }
    }
}