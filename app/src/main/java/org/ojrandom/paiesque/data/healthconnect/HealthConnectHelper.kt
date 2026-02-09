package org.ojrandom.paiesque.data.healthconnect

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.records.metadata.Device  // ADDED: Import Device class
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.future
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture

/**
 * COMPLETE Health Connect interface - ALL API calls in Kotlin
 */
object HealthConnectHelper {

    // ==================== AVAILABILITY CHECK ====================

    /**
     * Check if Health Connect is available on device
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

    // ==================== PERMISSION CHECK ====================

    /**
     * Check if we already have heart rate permission granted
     */
    @JvmStatic
    fun checkHeartRatePermission(context: Context): CompletableFuture<Boolean> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val grantedPermissions = runBlocking {
                    client.permissionController.getGrantedPermissions()
                }
                val hasPermission = grantedPermissions.contains(
                    HealthPermission.getReadPermission(HeartRateRecord::class)
                )
                println("Heart rate permission check: $hasPermission")
                hasPermission
            } catch (e: Exception) {
                println("Error checking heart rate permission: ${e.message}")
                false
            }
        }
    }

    // ==================== TEST: WRITE HEART RATE ====================

    /**
     * TEST METHOD: Try to write a simple heart rate record
     * This tests if Health Connect API works on GrapheneOS
     */
    /**
     * TEST METHOD: Try to write a simple heart rate record
     * This tests if Health Connect API works on GrapheneOS
     */
    @JvmStatic
    fun testWriteHeartRate(context: Context): CompletableFuture<Boolean> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val now = Instant.now()
                val oneMinuteAgo = now.minusSeconds(60)

                val device = Device(
                    type = Device.TYPE_UNKNOWN,
                    manufacturer = "TestDevice",
                    model = "TestModel"
                )
                val metadata = Metadata.autoRecorded(device)

                val heartRateRecord = HeartRateRecord(
                    startTime = oneMinuteAgo,
                    startZoneOffset = ZoneOffset.systemDefault().rules.getOffset(oneMinuteAgo),
                    endTime = now,
                    endZoneOffset = ZoneOffset.systemDefault().rules.getOffset(now),
                    samples = listOf(
                        HeartRateRecord.Sample(
                            time = oneMinuteAgo.plusSeconds(30),
                            beatsPerMinute = 72
                        )
                    ),
                    metadata = metadata
                )

                runBlocking {
                    client.insertRecords(listOf(heartRateRecord))
                }

                true  // Success

            } catch (e: SecurityException) {
                // Missing WRITE_HEART_RATE permission
                false
            } catch (e: Exception) {
                // Other error
                false
            }
        }
    }

    // ==================== PERMISSION REQUEST ====================

    /**
     * Request Health Connect permissions
     */
    @JvmStatic
    fun requestHealthConnectPermissions(context: Context): CompletableFuture<Intent> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)

                // Request READ permission for heart rate
                val permissions = setOf(
                    HealthPermission.getReadPermission(HeartRateRecord::class)
                )

                println("=== REQUESTING HEALTH CONNECT PERMISSIONS ===")
                println("Permissions requested: $permissions")
                println("Permission count: ${permissions.size}")

                // Try to create permission contract
                var contract: Any? = null
                var methodName = ""

                // Method 1: With String parameter
                try {
                    val method = client::class.java.getMethod(
                        "createRequestPermissionResultContract",
                        String::class.java
                    )
                    contract = method.invoke(client, "HealthConnectPermissionRequest")
                    methodName = "createRequestPermissionResultContract(String)"
                    println("✓ Used method: $methodName")
                } catch (e: Exception) {
                    println("✗ Method 1 failed: ${e.message}")

                    // Method 2: Without String parameter
                    try {
                        val method = client::class.java.getMethod(
                            "createRequestPermissionResultContract"
                        )
                        contract = method.invoke(client)
                        methodName = "createRequestPermissionResultContract()"
                        println("✓ Used method: $methodName")
                    } catch (e2: Exception) {
                        println("✗ Method 2 failed: ${e2.message}")
                        throw RuntimeException("Both contract methods failed")
                    }
                }

                println("Contract type: ${contract?.javaClass?.name}")

                // Call createIntent(Context, Set) method on the contract
                val createIntentMethod = contract!!::class.java.getMethod(
                    "createIntent",
                    Context::class.java,
                    Set::class.java
                )

                val intent = createIntentMethod.invoke(contract, context, permissions) as Intent
                println("=== INTENT DETAILS ===")
                println("Action: ${intent.action}")
                println("Component: ${intent.component}")
                println("Package: ${intent.`package`}")
                println("Extras keys: ${intent.extras?.keySet()}")

                intent

            } catch (e: Exception) {
                println("Error in requestHealthConnectPermissions: ${e.message}")
                e.printStackTrace()
                throw RuntimeException("Failed to request permission: ${e.message}", e)
            }
        }
    }

    // ==================== DATA READING METHODS ====================

    /**
     * Read heart rate records from Health Connect
     */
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
                    dataOriginFilter = emptySet(),
                    ascendingOrder = false,
                    pageSize = 1000,
                    pageToken = currentPageToken
                )

                // Use runBlocking to call suspend function
                val response = kotlinx.coroutines.runBlocking {
                    client.readRecords(request)
                }

                allRecords.addAll(response.records)
                currentPageToken = response.pageToken

            } while (currentPageToken != null && allRecords.size < 50000)

            allRecords
        } catch (e: Exception) {
            println("Error reading heart rate records: ${e.message}")
            e.printStackTrace()
            emptyList()
        }
    }

    // ==================== DEVICE PROCESSING ====================

    /**
     * Extract device information from heart rate records
     */
    @JvmStatic
    fun extractDevicesFromRecords(records: List<HeartRateRecord>): Map<String, DeviceInfo> {
        val devices = mutableMapOf<String, DeviceInfo>()

        for (record in records) {
            record.metadata.dataOrigin?.let { dataOrigin ->
                val packageName = dataOrigin.packageName
                val deviceModel = record.metadata.device?.model ?: "Unknown"
                val identifier = "$packageName|$deviceModel"

                if (!devices.containsKey(identifier)) {
                    // SIMPLIFIED: Just use package name as device name
                    val name = if (deviceModel == "Unknown") {
                        packageName
                    } else {
                        deviceModel
                    }

                    devices[identifier] = DeviceInfo(
                        name = name,
                        manufacturer = "Unknown",  // Simplified
                        identifier = identifier,
                        sourceDeviceId = identifier
                    )
                }
            }
        }

        return devices
    }

    /**
     * Prepare heart rate data for database insertion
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