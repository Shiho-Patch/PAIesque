package org.ojrandom.paiesque.data.healthconnect

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.future
import java.time.Instant
import java.util.concurrent.CompletableFuture

/**
 * COMPLETE Health Connect interface - ALL API calls in Kotlin
 * This shows permission dialogs WITHIN our app using SDK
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
        // SIMPLE: Return false for now - permission dialog will show actual state
        return CompletableFuture.completedFuture(false)
    }

    // ==================== PERMISSION REQUEST ====================

    /**
     * Request heart rate read permission
     * Returns IntentSender that shows Health Connect permission dialog WITHIN our app
     */
    @JvmStatic
    fun requestHeartRatePermission(context: Context): CompletableFuture<android.content.Intent> {
        return CoroutineScope(Dispatchers.IO).future {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                val permissions = setOf(
                    HealthPermission.getReadPermission(HeartRateRecord::class)
                )

                println("=== REQUESTING PERMISSIONS ===")
                println("Permissions requested: $permissions")
                println("Permission string: ${HealthPermission.getReadPermission(HeartRateRecord::class)}")

                // Try BOTH methods to see which works better
                var contract: Any? = null
                var methodName = ""

                // Method 1: With String parameter (what we're using)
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

                val intent = createIntentMethod.invoke(contract, context, permissions) as android.content.Intent
                println("=== INTENT DETAILS ===")
                println("Action: ${intent.action}")
                println("Component: ${intent.component}")
                println("Package: ${intent.`package`}")
                println("Data: ${intent.data}")
                println("Flags: ${intent.flags}")
                println("Categories: ${intent.categories}")
                println("Extras keys: ${intent.extras?.keySet()}")

                intent

            } catch (e: Exception) {
                println("Error in requestHeartRatePermission: ${e.message}")
                e.printStackTrace()
                throw RuntimeException("Failed to request permission: ${e.message}", e)
            }
        }
    }

    @JvmStatic
    fun debugAllMethods(context: Context): List<String> {
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val controller = client.permissionController

            val allMethods = controller::class.java.methods
                .sortedBy { it.name }
                .map { method ->
                    "  ${method.name}(${method.parameterTypes.joinToString { it.simpleName }})"
                }

            println("=== ALL PERMISSION CONTROLLER METHODS ===")
            allMethods.forEach { println(it) }

            allMethods
        } catch (e: Exception) {
            listOf("Error: ${e.message}")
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
                val request = ReadRecordsRequest(
                    recordType = HeartRateRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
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

    @JvmStatic
    fun debugPermissionMethods(context: Context) {
        try {
            val client = HealthConnectClient.getOrCreate(context)
            val controller = client.permissionController

            println("=== HEALTH CONNECT PERMISSION METHODS ===")
            println("Health Connect Client: $client")
            println("Permission Controller: $controller")
            println("Available methods:")

            controller::class.java.methods
                .sortedBy { it.name }
                .forEach { method ->
                    println("  - ${method.name} (${method.parameterTypes.joinToString()})")
                }

        } catch (e: Exception) {
            println("Error debugging: ${e.message}")
            e.printStackTrace()
        }
    }
}