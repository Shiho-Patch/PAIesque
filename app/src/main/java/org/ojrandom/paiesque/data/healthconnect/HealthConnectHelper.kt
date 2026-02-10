package org.ojrandom.paiesque.data.healthconnect

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.ojrandom.paiesque.logging.AppLogger
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CompletableFuture
import java.util.function.Consumer

/**
 * COMPLETE Health Connect interface - Using Gadgetbridge's pattern
 */
object HealthConnectHelper {
    private const val TAG = "HealthConnectHelper"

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

    // ==================== GB'S PERMISSION PATTERN ====================

    /**
     * Get ALL WRITE permissions like Gadgetbridge does
     * DISABLED: Returns empty set as we only need read permissions
     */
    @JvmStatic
    fun getRequiredWritePermissions(): Set<String> {
        // Return empty set since we don't need write permissions
        return emptySet()
    }

    /**
     * Get READ permissions for heart rate and HRV (RMSSD)
     */
    @JvmStatic
    fun getRequiredReadPermissions(): Set<String> {
        return setOf(
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        )
    }

    /**
     * Check current permissions (like GB does)
     */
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

    // ==================== CREATE PERMISSION LAUNCHER (GB PATTERN) ====================

    /**
     * Create ActivityResultLauncher for permission requests (Java-friendly version)
     * Returns a launcher that can be used directly from Java
     */
    @JvmStatic
    fun createPermissionLauncher(
        activity: AppCompatActivity,
        onResult: Consumer<Set<String>>  // Java Consumer instead of Kotlin function
    ): ActivityResultLauncher<Set<String>> {
        return activity.registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { grantedPermissions -> onResult.accept(grantedPermissions) }
    }

    // ==================== TEST: READ HEART RATE ====================

    @JvmStatic
    fun testReadHeartRate(context: Context): CompletableFuture<List<HeartRateRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val endTime = Instant.now()
                val startTime = endTime.minusSeconds(24 * 60 * 60) // Last 24 hours

                val request = androidx.health.connect.client.request.ReadRecordsRequest(
                    recordType = HeartRateRecord::class,
                    timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                        startTime, endTime
                    ),
                    ascendingOrder = false, // Most recent first
                    pageSize = 10 // Only get last 10 records
                )

                val response = runBlocking {
                    client.readRecords(request)
                }

                val records = response.records
                AppLogger.i(TAG, "✅ Successfully read ${records.size} heart rate records")

                // Log the last 10 records to Logcat
                logHeartRateRecords(records)

                records
            } catch (e: SecurityException) {
                AppLogger.e(TAG, "❌ Missing READ_HEART_RATE permission", e)
                emptyList()
            } catch (e: Exception) {
                AppLogger.e(TAG, "❌ Error reading heart rate", e)
                emptyList()
            }
        }
    }

    // ==================== READ HRV (RMSSD) ====================

    @JvmStatic
    fun testReadHrv(context: Context): CompletableFuture<List<HeartRateVariabilityRmssdRecord>> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val endTime = Instant.now()
                val startTime = endTime.minusSeconds(24 * 60 * 60) // Last 24 hours

                val request = androidx.health.connect.client.request.ReadRecordsRequest(
                    recordType = HeartRateVariabilityRmssdRecord::class,
                    timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                        startTime, endTime
                    ),
                    ascendingOrder = false, // Most recent first
                    pageSize = 10 // Only get last 10 records
                )

                val response = runBlocking {
                    client.readRecords(request)
                }

                val records = response.records
                AppLogger.i(TAG, "✅ Successfully read ${records.size} HRV (RMSSD) records")

                // Log the records to Logcat
                logHrvRecords(records)

                records
            } catch (e: SecurityException) {
                AppLogger.e(TAG, "❌ Missing READ_HEART_RATE_VARIABILITY permission", e)
                emptyList()
            } catch (e: Exception) {
                AppLogger.e(TAG, "❌ Error reading HRV", e)
                emptyList()
            }
        }
    }

    // ==================== SIMPLE LOGGING METHODS ====================

    /**
     * Simple method to log heart rate records to Logcat
     * Shows up to 10 records with timestamp and BPM
     */
    private fun logHeartRateRecords(records: List<HeartRateRecord>) {
        if (records.isEmpty()) {
            AppLogger.i(TAG, "No heart rate records found")
            return
        }

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        AppLogger.i(TAG, "=== HEART RATE RECORDS ===")
        AppLogger.i(TAG, "Total records found: ${records.size}")
        AppLogger.i(TAG, "Showing last ${minOf(records.size, 10)} records:")

        // Show last 10 records (or fewer if less available)
        val recordsToShow = records.take(10)

        for ((index, record) in recordsToShow.withIndex()) {
            if (record.samples.isNotEmpty()) {
                // Take the first sample from each record (simplest approach)
                val sample = record.samples.first()
                val timeString = formatter.format(sample.time.atZone(ZoneOffset.UTC))
                val bpm = sample.beatsPerMinute

                AppLogger.i(TAG, "[${index + 1}] $timeString - ${bpm}BPM")
            } else {
                AppLogger.i(TAG, "[${index + 1}] Record has no samples")
            }
        }

        AppLogger.i(TAG, "=== END HEART RATE RECORDS ===")
    }

    /**
     * Simple method to log HRV records to Logcat
     */
    private fun logHrvRecords(records: List<HeartRateVariabilityRmssdRecord>) {
        if (records.isEmpty()) {
            AppLogger.i(TAG, "No HRV (RMSSD) records found")
            return
        }

        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        AppLogger.i(TAG, "=== HRV (RMSSD) RECORDS ===")
        AppLogger.i(TAG, "Total records found: ${records.size}")
        AppLogger.i(TAG, "Showing last ${minOf(records.size, 10)} records:")

        // Show last 10 records (or fewer if less available)
        val recordsToShow = records.take(10)

        for ((index, record) in recordsToShow.withIndex()) {
            val timeString = formatter.format(record.time.atZone(ZoneOffset.UTC))
            val hrvMs = record.heartRateVariabilityMillis

            AppLogger.i(TAG, "[${index + 1}] $timeString - ${hrvMs}ms RMSSD")
        }

        AppLogger.i(TAG, "=== END HRV RECORDS ===")
    }

    // ==================== GET HEALTH CONNECT CLIENT ====================

    @JvmStatic
    fun getHealthConnectClient(context: Context): HealthConnectClient? {
        return if (isHealthConnectAvailable(context)) {
            HealthConnectClient.getOrCreate(context)
        } else {
            null
        }
    }

    // ==================== GET PERMISSION STATUS ====================

    enum class PermissionStatus {
        NOT_AVAILABLE,    // Health Connect not installed/available
        NOT_GRANTED,      // Available but no permissions
        PARTIALLY_GRANTED, // Some permissions granted
        FULLY_GRANTED     // All required permissions granted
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

                // Only check read permissions since we don't need write permissions
                val requiredPermissions = getRequiredReadPermissions()
                val grantedCount = grantedPermissions.count { it in requiredPermissions }
                val totalCount = requiredPermissions.size

                AppLogger.d(TAG, "Read permissions: $grantedCount/$totalCount granted")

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

    // ==================== DATA READING (Existing - keep for compatibility) ====================

    @JvmStatic
    fun readHeartRateRecordsSync(
        context: Context,
        startTime: Instant,
        endTime: Instant
    ): List<HeartRateRecord> {
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val allRecords = mutableListOf<HeartRateRecord>()
            var currentPageToken: String? = null

            do {
                val request = androidx.health.connect.client.request.ReadRecordsRequest(
                    recordType = HeartRateRecord::class,
                    timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(startTime, endTime),
                    ascendingOrder = false,
                    pageSize = 1000,
                    pageToken = currentPageToken
                )

                val response = runBlocking {
                    client.readRecords(request)
                }

                allRecords.addAll(response.records)
                currentPageToken = response.pageToken

            } while (currentPageToken != null && allRecords.size < 50000)

            allRecords
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error reading heart rate records", e)
            emptyList()
        }
    }

    // ==================== DEVICE PROCESSING (Existing - keep for compatibility) ====================

    @JvmStatic
    fun extractDevicesFromRecords(records: List<HeartRateRecord>): Map<String, DeviceInfo> {
        val devices = mutableMapOf<String, DeviceInfo>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val packageName = dataOrigin.packageName
                val deviceModel = record.metadata.device?.model ?: "Unknown"
                val identifier = "$packageName|$deviceModel"

                if (!devices.containsKey(identifier)) {
                    val name = if (deviceModel == "Unknown") packageName else deviceModel

                    devices[identifier] = DeviceInfo(
                        name = name,
                        manufacturer = "Unknown",
                        identifier = identifier,
                        sourceDeviceId = identifier
                    )
                }
            }
        }

        return devices
    }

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
                                    .add(
                                        HeartRateSample(
                                            timestamp = sample.time.toEpochMilli(),
                                            heartRate = heartRate
                                        )
                                    )
                            }
                        }
                    }
                }
            }
        }

        return batches
    }

    // ==================== DATA CLASSES ====================

    data class DeviceInfo(
        val name: String,
        val manufacturer: String,
        val identifier: String,
        val sourceDeviceId: String
    )

    data class HeartRateSample(
        val timestamp: Long,
        val heartRate: Int
    )
}