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
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.records.metadata.Device
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.ojrandom.paiesque.logging.AppLogger
import java.time.Instant
import java.time.ZoneOffset
import java.util.function.Consumer
import java.util.concurrent.CompletableFuture

object HealthConnectHelper {
    private const val TAG = "HealthConnectHelper"

    private const val PERMISSION_READ_HEALTH_DATA_HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"
    private const val PERMISSION_READ_HEART_RATE = "android.permission.health.READ_HEART_RATE"
    private const val PERMISSION_READ_HRV = "android.permission.health.READ_HEART_RATE_VARIABILITY"

    private const val SYNC_OVERLAP_SECONDS: Long = 86400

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

    interface PageCallback<T> {
        fun onPage(page: List<@JvmSuppressWildcards T>, pageNumber: Int)
        fun onComplete(totalPages: Int, totalRecords: Int)
        fun onError(error: Exception)
    }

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
    fun checkCurrentPermissions(context: Context): java.util.concurrent.CompletableFuture<Set<String>> {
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

    @JvmStatic
    fun streamHeartRateRecords(
        context: Context,
        days: Int,
        callback: PageCallback<HeartRateRecord>
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking { client.permissionController.getGrantedPermissions() }

                if (!hasHeartRatePermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No heart rate permission, skipping read")
                    callback.onError(SecurityException("Missing heart rate permission"))
                    return@launch
                }

                val hasHistoryPermission = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)
                val endTime = Instant.now()

                val actualStartTime = when {
                    hasHistoryPermission && days == 0 -> endTime.minusSeconds(365 * 10 * 24 * 60 * 60L)
                    days > 0 -> endTime.minusSeconds(days * 24 * 60 * 60L)
                    else -> endTime.minusSeconds(30 * 24 * 60 * 60L)
                }

                var pageToken: String? = null
                var pageCount = 0
                var totalRecords = 0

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

                    val response = runBlocking { client.readRecords(request) }

                    if (response.records.isNotEmpty()) {
                        callback.onPage(response.records, pageCount)
                        totalRecords += response.records.sumOf { it.samples.size }
                    }

                    pageToken = response.pageToken
                } while (pageToken != null)

                AppLogger.i(TAG, "Heart rate streaming complete: $pageCount pages, $totalRecords total samples")
                callback.onComplete(pageCount, totalRecords)

            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading heart rate")
                callback.onError(e)
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading heart rate: ${e.message}")
                callback.onError(e)
            }
        }
    }

    @JvmStatic
    fun streamHeartRateRecordsSince(
        context: Context,
        sinceTimestamp: Long,
        callback: PageCallback<HeartRateRecord>
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking { client.permissionController.getGrantedPermissions() }

                if (!hasHeartRatePermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No heart rate permission, skipping read")
                    callback.onError(SecurityException("Missing heart rate permission"))
                    return@launch
                }

                val endTime = Instant.now()
                val startTime = Instant.ofEpochMilli(sinceTimestamp)
                val startTimeWithOverlap = startTime.minusSeconds(SYNC_OVERLAP_SECONDS)

                var pageToken: String? = null
                var pageCount = 0
                var totalRecords = 0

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

                    val response = runBlocking { client.readRecords(request) }

                    if (response.records.isNotEmpty()) {
                        callback.onPage(response.records, pageCount)
                        totalRecords += response.records.sumOf { it.samples.size }
                    }

                    pageToken = response.pageToken
                } while (pageToken != null)

                AppLogger.i(TAG, "Heart rate since streaming complete: $pageCount pages")
                callback.onComplete(pageCount, totalRecords)

            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading heart rate")
                callback.onError(e)
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading heart rate since: ${e.message}")
                callback.onError(e)
            }
        }
    }

    @JvmStatic
    fun streamHrvRecords(
        context: Context,
        days: Int,
        callback: PageCallback<HeartRateVariabilityRmssdRecord>
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking { client.permissionController.getGrantedPermissions() }

                if (!hasHrvPermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No HRV permission, skipping read")
                    callback.onError(SecurityException("Missing HRV permission"))
                    return@launch
                }

                val hasHistoryPermission = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)
                val endTime = Instant.now()

                val startTime = when {
                    hasHistoryPermission && days == 0 -> endTime.minusSeconds(365 * 10 * 24 * 60 * 60L)
                    days > 0 -> endTime.minusSeconds(days * 24 * 60 * 60L)
                    else -> endTime.minusSeconds(30 * 24 * 60 * 60L)
                }

                var pageToken: String? = null
                var pageCount = 0
                var totalRecords = 0

                do {
                    pageCount++
                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            startTime, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = pageToken
                    )

                    val response = runBlocking { client.readRecords(request) }

                    if (response.records.isNotEmpty()) {
                        callback.onPage(response.records, pageCount)
                        totalRecords += response.records.size
                    }

                    pageToken = response.pageToken
                } while (pageToken != null)

                AppLogger.i(TAG, "HRV streaming complete: $pageCount pages")
                callback.onComplete(pageCount, totalRecords)

            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading HRV")
                callback.onError(e)
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading HRV: ${e.message}")
                callback.onError(e)
            }
        }
    }

    @JvmStatic
    fun streamHrvRecordsSince(
        context: Context,
        sinceTimestamp: Long,
        callback: PageCallback<HeartRateVariabilityRmssdRecord>
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking { client.permissionController.getGrantedPermissions() }

                if (!hasHrvPermission(grantedPermissions)) {
                    AppLogger.d(TAG, "No HRV permission, skipping read")
                    callback.onError(SecurityException("Missing HRV permission"))
                    return@launch
                }

                val endTime = Instant.now()
                val startTime = Instant.ofEpochMilli(sinceTimestamp)
                val startTimeWithOverlap = startTime.minusSeconds(SYNC_OVERLAP_SECONDS)

                var pageToken: String? = null
                var pageCount = 0
                var totalRecords = 0

                do {
                    pageCount++
                    val request = androidx.health.connect.client.request.ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(
                            startTimeWithOverlap, endTime
                        ),
                        ascendingOrder = false,
                        pageSize = 1000,
                        pageToken = pageToken
                    )

                    val response = runBlocking { client.readRecords(request) }

                    if (response.records.isNotEmpty()) {
                        callback.onPage(response.records, pageCount)
                        totalRecords += response.records.size
                    }

                    pageToken = response.pageToken
                } while (pageToken != null)

                AppLogger.i(TAG, "HRV since streaming complete: $pageCount pages")
                callback.onComplete(pageCount, totalRecords)

            } catch (e: SecurityException) {
                AppLogger.d(TAG, "SecurityException reading HRV")
                callback.onError(e)
            } catch (e: Exception) {
                AppLogger.d(TAG, "Error reading HRV since: ${e.message}")
                callback.onError(e)
            }
        }
    }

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
                val key = "$manufacturer|$model"
                if (!devices.containsKey(key)) {
                    devices[key] = HealthConnectDevice(packageName, manufacturer, model, type)
                }
            }
        }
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
                    devices[key] = HealthConnectDevice(packageName, manufacturer, model, type)
                }
            }
        }
        return devices
    }

    @JvmStatic
    fun prepareHeartRateBatches(
        records: List<HeartRateRecord>,
        deviceMap: Map<String, HealthConnectDevice>
    ): Map<String, List<HeartRateSample>> {
        val batchMaps = mutableMapOf<String, MutableMap<Long, HeartRateSample>>()
        for (record in records) {
            record.metadata.dataOrigin?.let {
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
                                timestampMap[timestamp] = HeartRateSample(timestamp, heartRate)
                            }
                        }
                    }
                }
            }
        }
        return batchMaps.mapValues { it.value.values.toList() }
    }

    @JvmStatic
    fun prepareHrvBatches(
        records: List<HeartRateVariabilityRmssdRecord>,
        deviceMap: Map<String, HealthConnectDevice>
    ): Map<String, List<HrvSample>> {
        val batchMaps = mutableMapOf<String, MutableMap<Long, HrvSample>>()
        for (record in records) {
            record.metadata.dataOrigin?.let {
                val device = record.metadata.device
                val manufacturer = normalizeDeviceString(device?.manufacturer)
                val model = normalizeDeviceString(device?.model)
                val identifier = "$manufacturer|$model"
                if (deviceMap.containsKey(identifier)) {
                    val timestampMap = batchMaps.getOrPut(identifier) { mutableMapOf() }
                    val timestamp = record.time.toEpochMilli()
                    val hrvValue = record.heartRateVariabilityMillis.toInt()
                    timestampMap[timestamp] = HrvSample(timestamp, hrvValue)
                }
            }
        }
        return batchMaps.mapValues { it.value.values.toList() }
    }

    enum class PermissionStatus {
        NOT_AVAILABLE, NOT_GRANTED, PARTIALLY_GRANTED, FULLY_GRANTED
    }

    @JvmStatic
    fun getPermissionStatus(context: Context): java.util.concurrent.CompletableFuture<PermissionStatus> {
        return CoroutineScope(Dispatchers.IO).future {
            if (!isHealthConnectAvailable(context)) {
                return@future PermissionStatus.NOT_AVAILABLE
            }
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking { client.permissionController.getGrantedPermissions() }
                val hasHeartRate = hasHeartRatePermission(grantedPermissions)
                val hasHistory = grantedPermissions.contains(PERMISSION_READ_HEALTH_DATA_HISTORY)
                return@future when {
                    !hasHeartRate -> PermissionStatus.NOT_GRANTED
                    hasHistory -> PermissionStatus.FULLY_GRANTED
                    else -> PermissionStatus.PARTIALLY_GRANTED
                }
            } catch (e: Exception) {
                PermissionStatus.NOT_GRANTED
            }
        }
    }

    @JvmStatic
    fun getHealthConnectManageDataIntent(context: Context): Intent {
        return HealthConnectClient.getHealthConnectManageDataIntent(context)
    }

    @JvmStatic
    fun getRequiredWritePermissions(): Set<String> {
        return setOf(
            HealthPermission.getWritePermission(HeartRateRecord::class),
            HealthPermission.getWritePermission(HeartRateVariabilityRmssdRecord::class)
        )
    }

    @JvmStatic
    fun writeHeartRateSamples(
        context: Context,
        samples: List<HeartRateSample>,
        deviceName: String?,
        manufacturer: String?,
        model: String?
    ): CompletableFuture<Boolean> {
        val future = CompletableFuture<Boolean>()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val startTime = Instant.ofEpochMilli(samples.first().timestamp)
                val endTime = Instant.ofEpochMilli(samples.last().timestamp)
                val device = Device(
                    type = Device.TYPE_CHEST_STRAP,
                    manufacturer = manufacturer ?: "",
                    model = model ?: deviceName ?: "Unknown"
                )
                val metadata = Metadata.autoRecorded(device)
                val record = HeartRateRecord(
                    startTime = startTime,
                    endTime = endTime,
                    startZoneOffset = ZoneOffset.UTC,
                    endZoneOffset = ZoneOffset.UTC,
                    samples = samples.map { sample ->
                        HeartRateRecord.Sample(
                            time = Instant.ofEpochMilli(sample.timestamp),
                            beatsPerMinute = sample.heartRate.toLong()
                        )
                    },
                    metadata = metadata
                )
                runBlocking { client.insertRecords(listOf(record)) }
                AppLogger.i(TAG, "Successfully wrote ${samples.size} heart rate samples to Health Connect for device $deviceName")
                future.complete(true)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error writing heart rate to Health Connect", e)
                future.complete(false)
            }
        }
        return future
    }

    @JvmStatic
    fun writeHrvSamples(
        context: Context,
        samples: List<android.util.Pair<Long, Int>>,
        deviceName: String?,
        manufacturer: String?,
        model: String?
    ): CompletableFuture<Boolean> {
        val future = CompletableFuture<Boolean>()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val records = samples.map { pair ->
                    val clampedRmssd = pair.second.coerceAtMost(200).toDouble()
                    HeartRateVariabilityRmssdRecord(
                        time = Instant.ofEpochMilli(pair.first),
                        zoneOffset = ZoneOffset.UTC,
                        heartRateVariabilityMillis = clampedRmssd,
                        metadata = Metadata.autoRecorded(
                            Device(
                                type = Device.TYPE_CHEST_STRAP,
                                manufacturer = manufacturer ?: "",
                                model = model ?: deviceName ?: "Unknown"
                            )
                        )
                    )
                }
                runBlocking { client.insertRecords(records) }
                AppLogger.i(TAG, "Successfully wrote ${samples.size} HRV samples to Health Connect for device $deviceName")
                future.complete(true)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error writing HRV to Health Connect", e)
                future.complete(false)
            }
        }
        return future
    }
}