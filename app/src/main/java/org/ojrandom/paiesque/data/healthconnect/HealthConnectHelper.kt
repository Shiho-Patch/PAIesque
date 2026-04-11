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

    // Permission constants
    private const val PERMISSION_READ_HEALTH_DATA_HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"
    private const val PERMISSION_READ_HEART_RATE = "android.permission.health.READ_HEART_RATE"
    private const val PERMISSION_READ_HRV = "android.permission.health.READ_HEART_RATE_VARIABILITY"

    private const val SYNC_OVERLAP_SECONDS: Long = 86400  // 24 hours in seconds

    // ==================== DATA CLASSES ====================

    data class HealthConnectDevice(
        val packageName: String,
        val manufacturer: String,
        val model: String,
        val type: Int
    )

    data class HeartRateSample(
        val timestamp: Long,
        val heartRate: Int
    )

    data class HrvSample(
        val timestamp: Long,
        val hrvValue: Int
    )

    // ==================== AVAILABILITY CHECK ====================

    @JvmStatic
    fun isHealthConnectAvailable(context: Context): Boolean {
        return try {
            val sdkStatus = HealthConnectClient.getSdkStatus(context)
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
            PERMISSION_READ_HEALTH_DATA_HISTORY
        )
    }

    @JvmStatic
    fun hasHeartRatePermission(grantedPermissions: Set<String>): Boolean {
        return grantedPermissions.contains(PERMISSION_READ_HEART_RATE)
    }

    @JvmStatic
    fun hasHrvPermission(grantedPermissions: Set<String>): Boolean {
        return grantedPermissions.contains(PERMISSION_READ_HRV)
    }

    @JvmStatic
    fun checkCurrentPermissions(context: Context): CompletableFuture<Set<String>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }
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

                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }

                // Check if we have heart rate permission at all
                if (!hasHeartRatePermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No heart rate permission, skipping read")
                    return@future emptyList()
                }

                val hasHistoryPermission = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)

                val endTime = Instant.now()

                // Determine the actual time range to use
                val actualStartTime = when {
                    hasHistoryPermission && days == 0 -> {
                        // Full history requested AND granted - go back 10 years
                        endTime.minusSeconds(365 * 10 * 24 * 60 * 60L)
                    }
                    days > 0 -> {
                        // Specific number of days requested
                        endTime.minusSeconds(days * 24 * 60 * 60L)
                    }
                    else -> {
                        // days == 0 but no history permission - use maximum allowed (30 days)
                        endTime.minusSeconds(30 * 24 * 60 * 60L)
                    }
                }

                // SAFETY CHECK: Ensure startTime is before endTime
                if (actualStartTime.isAfter(endTime) || actualStartTime.equals(endTime)) {
                    // Final fallback to 1 day
                    val fallbackStart = endTime.minusSeconds(24 * 60 * 60L)

                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            fallbackStart, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = null
                    )

                    val response = runBlocking {
                        client.readRecords(request)
                    }

                    return@future response.records
                }

                val allRecords = mutableListOf<HeartRateRecord>()
                var pageToken: String? = null
                var pageCount = 0

                do {
                    pageCount++
                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            actualStartTime, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = pageToken
                    )

                    val response = runBlocking {
                        client.readRecords(request)
                    }

                    AppLogger.d(TAG, "Page $pageCount: received ${response.records.size} records, hasNextPage=${response.pageToken != null}")
                    allRecords.addAll(response.records)
                    pageToken = response.pageToken

                } while (pageToken != null)

                val totalSamples = allRecords.sumOf { it.samples.size }
                AppLogger.i(TAG, "✅ Successfully read ${allRecords.size} heart rate records across $pageCount pages with $totalSamples samples")

                // Diagnostic: Log overall range
                if (allRecords.isNotEmpty()) {
                    val sortedRecords = allRecords.sortedBy { record ->
                        record.samples.firstOrNull()?.time?.toEpochMilli() ?: Long.MAX_VALUE
                    }
                    val overallFirst = sortedRecords.first().samples.firstOrNull()?.time
                    val overallLast = sortedRecords.last().samples.lastOrNull()?.time
                    if (overallFirst != null && overallLast != null) {
                        AppLogger.d(TAG, "Overall range: ${overallFirst} to ${overallLast}")
                    }
                }

                allRecords
            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading heart rate - permission likely missing")
                emptyList()
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading heart rate: ${e.message}")
                emptyList()
            }
        }
    }

    /**
     * Read HRV records from Health Connect
     * @param days Number of days to read. If 0 and history permission is granted, reads all available data
     */
    @JvmStatic
    fun readHrvRecords(context: Context, days: Int = 30): CompletableFuture<List<HeartRateVariabilityRmssdRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }

                // Check if we have HRV permission at all
                if (!hasHrvPermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No HRV permission, skipping read")
                    return@future emptyList()
                }

                val hasHistoryPermission = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)

                val endTime = Instant.now()
                val startTime = when {
                    hasHistoryPermission && days == 0 -> {
                        // For full history, go back 10 years
                        endTime.minusSeconds(365 * 10 * 24 * 60 * 60L)
                    }
                    days > 0 -> {
                        // For limited history, go back specified days
                        endTime.minusSeconds(days * 24 * 60 * 60L)
                    }
                    else -> {
                        // days == 0 but no history permission - fallback to 30 days
                        endTime.minusSeconds(30 * 24 * 60 * 60L)
                    }
                }

                // SAFETY CHECK: Ensure startTime is before endTime
                if (startTime.isAfter(endTime) || startTime.equals(endTime)) {
                    // Fallback to 30 days as last resort
                    val fallbackStart = endTime.minusSeconds(30 * 24 * 60 * 60L)

                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            fallbackStart, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = null
                    )

                    val response = runBlocking {
                        client.readRecords(request)
                    }

                    return@future response.records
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

                allRecords
            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading HRV - permission likely missing")
                emptyList()
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading HRV: ${e.message}")
                emptyList()
            }
        }
    }

    @JvmStatic
    fun readHeartRateRecordsSince(context: Context, sinceTimestamp: Long): CompletableFuture<List<HeartRateRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }

                // Check if we have heart rate permission at all
                if (!hasHeartRatePermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No heart rate permission, skipping read")
                    return@future emptyList()
                }

                val endTime = Instant.now()
                val startTime = Instant.ofEpochMilli(sinceTimestamp)
                val startTimeWithOverlap = startTime.minusSeconds(SYNC_OVERLAP_SECONDS)

                AppLogger.d(TAG, String.format("Since sync: start=%d (with overlap=%d), end=%d, overlap=%d",
                    startTime.toEpochMilli(), startTimeWithOverlap.toEpochMilli(),
                    endTime.toEpochMilli(), SYNC_OVERLAP_SECONDS))

                val allRecords = mutableListOf<HeartRateRecord>()
                var pageToken: String? = null
                var pageCount = 0

                do {
                    pageCount++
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

                    AppLogger.d(TAG, "Page $pageCount: received ${response.records.size} records, hasNextPage=${response.pageToken != null}")

                    allRecords.addAll(response.records)
                    pageToken = response.pageToken

                } while (pageToken != null)

                val totalSamples = allRecords.sumOf { it.samples.size }
                AppLogger.i(TAG, "✅ Successfully read ${allRecords.size} heart rate records across $pageCount pages with $totalSamples samples")

                // Diagnostic: Log time range of each record to identify gaps
                if (allRecords.isNotEmpty()) {
                    val sortedRecords = allRecords.sortedBy { record ->
                        record.samples.firstOrNull()?.time?.toEpochMilli() ?: Long.MAX_VALUE
                    }

                    AppLogger.d(TAG, "--- Heart Rate Records Time Ranges ---")
                    for ((index, record) in sortedRecords.withIndex()) {
                        val firstSample = record.samples.firstOrNull()
                        val lastSample = record.samples.lastOrNull()
                        if (firstSample != null && lastSample != null) {
                            val firstInstant = firstSample.time
                            val lastInstant = lastSample.time
                            AppLogger.d(TAG, "  Record ${index + 1}: ${firstInstant} to ${lastInstant} (${record.samples.size} samples)")

                            // Check for gaps between records (more than 10 minutes)
                            if (index > 0) {
                                val prevRecord = sortedRecords[index - 1]
                                val prevLastSample = prevRecord.samples.lastOrNull()
                                if (prevLastSample != null) {
                                    val gapSeconds = java.time.Duration.between(prevLastSample.time, firstInstant).seconds
                                    if (gapSeconds > 600) { // 10 minutes
                                        AppLogger.w(TAG, "  ⚠️ GAP detected: ${gapSeconds}s between record ${index} and ${index + 1}")
                                    }
                                }
                            }
                        }
                    }

                    // Also check for gaps within each record's samples (should be handled by interpolation)
                    val overallFirst = sortedRecords.first().samples.firstOrNull()?.time
                    val overallLast = sortedRecords.last().samples.lastOrNull()?.time
                    if (overallFirst != null && overallLast != null) {
                        AppLogger.d(TAG, "Overall range: ${overallFirst} to ${overallLast}")
                    }
                    AppLogger.d(TAG, "--------------------------------------")
                }

                allRecords
            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading heart rate - permission likely missing")
                emptyList()
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading heart rate: ${e.message}")
                emptyList()
            }
        }
    }

    @JvmStatic
    fun readHrvRecordsSince(context: Context, sinceTimestamp: Long): CompletableFuture<List<HeartRateVariabilityRmssdRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }

                // Check if we have HRV permission at all
                if (!hasHrvPermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No HRV permission, skipping read")
                    return@future emptyList()
                }

                val endTime = Instant.now()
                val startTime = Instant.ofEpochMilli(sinceTimestamp)
                val startTimeWithOverlap = startTime.minusSeconds(SYNC_OVERLAP_SECONDS)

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

                AppLogger.i(TAG, "✅ Successfully read ${allRecords.size} HRV records")

                allRecords
            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading HRV - permission likely missing")
                emptyList()
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading HRV: ${e.message}")
                emptyList()
            }
        }
    }

    // ==================== DEVICE EXTRACTION ====================

    /**
     * Normalize device string: trim and collapse multiple spaces
     */
    private fun normalizeDeviceString(s: String?): String {
        return s?.trim()?.replace(Regex("\\s+"), " ") ?: "Unknown"
    }

    @JvmStatic
    fun extractDevicesFromRecords(records: List<HeartRateRecord>): Map<String, HealthConnectDevice> {
        val devices = mutableMapOf<String, HealthConnectDevice>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val device = record.metadata.device
                val packageName = dataOrigin.packageName
                val manufacturer = normalizeDeviceString(device?.manufacturer)
                val model = normalizeDeviceString(device?.model)
                val type = device?.type ?: 0

                // Use manufacturer|model as map key for deduplication during extraction
                val key = "$manufacturer|$model"

                if (!devices.containsKey(key)) {
                    devices[key] = HealthConnectDevice(
                        packageName = packageName,
                        manufacturer = manufacturer,
                        model = model,
                        type = type
                    )
                    AppLogger.d(TAG, "Found device: $model ($manufacturer)")
                }
            }
        }

        AppLogger.i(TAG, "Extracted ${devices.size} unique devices from ${records.size} records")
        return devices
    }

    @JvmStatic
    fun extractDevicesFromHrvRecords(records: List<HeartRateVariabilityRmssdRecord>): Map<String, HealthConnectDevice> {
        val devices = mutableMapOf<String, HealthConnectDevice>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val device = record.metadata.device
                val packageName = dataOrigin.packageName
                val manufacturer = normalizeDeviceString(device?.manufacturer)
                val model = normalizeDeviceString(device?.model)
                val type = device?.type ?: 0

                val key = "$manufacturer|$model"

                if (!devices.containsKey(key)) {
                    devices[key] = HealthConnectDevice(
                        packageName = packageName,
                        manufacturer = manufacturer,
                        model = model,
                        type = type
                    )
                    AppLogger.d(TAG, "Found HRV device: $model ($manufacturer)")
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
                    val manufacturer = normalizeDeviceString(device?.manufacturer)
                    val model = normalizeDeviceString(device?.model)
                    val identifier = "$manufacturer|$model"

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
                val manufacturer = normalizeDeviceString(device?.manufacturer)
                val model = normalizeDeviceString(device?.model)
                val identifier = "$manufacturer|$model"

                if (deviceMap.containsKey(identifier)) {
                    val timestampMap: MutableMap<Long, HrvSample> = batchMaps.getOrPut(identifier) { mutableMapOf() }

                    val timestamp = record.time.toEpochMilli()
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

                val hasHeartRate = hasHeartRatePermission(grantedPermissions)
                val hasHistory = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)

                return@future when {
                    !hasHeartRate -> PermissionStatus.NOT_GRANTED
                    hasHistory -> PermissionStatus.FULLY_GRANTED
                    else -> PermissionStatus.PARTIALLY_GRANTED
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
}