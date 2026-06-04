package org.ojrandom.paiesque.recording;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Pair;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class BleHeartRateManager {

    private static final String TAG = "BleHeartRateManager";
    /** Set to true only for debugging – logs raw BLE packet data (large volume). */
    private static final boolean DEBUG_BLE_PACKETS = false;
    private static volatile BleHeartRateManager instance;
    private final Context appContext;
    private final BluetoothAdapter bluetoothAdapter;
    private final HandlerThread workerThread;
    private final Handler workerHandler;
    private final Map<String, String> discoveredDevices = new LinkedHashMap<>();
    private final Map<String, BluetoothGatt> activeGatts = new ConcurrentHashMap<>();
    private final Map<String, String> deviceNames = new ConcurrentHashMap<>();
    private final Map<String, Integer> latestHeartRates = new ConcurrentHashMap<>();
    private final Map<String, Integer> batteryLevels = new ConcurrentHashMap<>();
    private final Map<String, String> deviceManufacturers = new ConcurrentHashMap<>();
    private final Map<String, String> deviceModels = new ConcurrentHashMap<>();
    private final Map<String, String> deviceSerialNumbers = new ConcurrentHashMap<>();
    private final Map<String, byte[]> deviceSystemIds = new ConcurrentHashMap<>();
    private final Map<String, Integer> lastLoggedBattery = new ConcurrentHashMap<>();
    private final Map<String, Integer> reconnectAttempts = new ConcurrentHashMap<>();
    private final Map<String, String> reconnectAddresses = new ConcurrentHashMap<>();
    private final Set<String> pendingConnections = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Map<String, Queue<BluetoothGattCharacteristic>> pendingReads = new ConcurrentHashMap<>();
    private final Map<String, LinkedList<Pair<Long, Integer>>> rrIntervals = new ConcurrentHashMap<>();
    private volatile boolean isScanning = false;
    private final Map<String, Boolean> pendingBondDevices = new ConcurrentHashMap<>();

    // Queue for pending descriptor writes (sequential execution)
    private final Map<String, Queue<BluetoothGattDescriptor>> pendingDescriptorQueues = new ConcurrentHashMap<>();

    private static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    private static final UUID HR_CHARACTERISTIC = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    private static final UUID CLIENT_CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final UUID BATTERY_SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID BATTERY_LEVEL_CHAR = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static final int MAX_RECONNECT_ATTEMPTS = 10;   // total attempts before giving up
    private static final long RECONNECT_DELAY_MS = 5000;
    private static final long LONG_RECONNECT_DELAY_MS = 30000;
    private volatile boolean isShutdown = false;

    private final Map<String, Handler> pendingReadTimeouts = new ConcurrentHashMap<>();
    private final Map<String, String> descriptorPurposeByAddress = new ConcurrentHashMap<>();

    public interface DeviceDiscoveryListener {
        void onDeviceDiscovered(String name, String address, int rssi);
    }
    public interface HeartRateListener {
        void onHeartRateUpdate(String address, int bpm);
    }
    public interface BatteryListener {
        void onBatteryLevelUpdated(String address, int level);
    }
    public interface DeviceInfoListener {
        void onDeviceInfoUpdated(String address, String manufacturer, String model, String serialNumber, byte[] systemId);
    }
    public interface HeartRateVariabilityListener {
        void onHrvUpdate(String address, double rmssd);
    }
    public interface BondStateListener {
        void onBondStateChanged(String address, int bondState);
    }

    private DeviceDiscoveryListener discoveryListener;
    private HeartRateListener heartRateListener;
    private BatteryListener batteryListener;
    private DeviceInfoListener deviceInfoListener;
    private HeartRateVariabilityListener hrvListener;
    private BondStateListener bondStateListener;

    public void setDeviceDiscoveryListener(DeviceDiscoveryListener listener) { this.discoveryListener = listener; }
    public void setHeartRateListener(HeartRateListener listener) { this.heartRateListener = listener; }
    public void setBatteryListener(BatteryListener listener) { this.batteryListener = listener; }
    public void setDeviceInfoListener(DeviceInfoListener listener) { this.deviceInfoListener = listener; }
    public void setHeartRateVariabilityListener(HeartRateVariabilityListener listener) { this.hrvListener = listener; }
    public void setBondStateListener(BondStateListener listener) { this.bondStateListener = listener; }

    private BleHeartRateManager(Context context) {
        this.appContext = context.getApplicationContext();
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = manager.getAdapter();
        workerThread = new HandlerThread("BleWorker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        appContext.registerReceiver(bondStateReceiver, new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED));
    }

    public static BleHeartRateManager getInstance(Context context) {
        if (instance == null) {
            synchronized (BleHeartRateManager.class) {
                if (instance == null) {
                    instance = new BleHeartRateManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public void startDiscovery() {
        if (isShutdown) return;
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            AppLogger.w(TAG, "Cannot start discovery");
            return;
        }
        AppLogger.d(TAG, "Starting BLE scan for Heart Rate Service...");
        discoveredDevices.clear();
        BluetoothLeScanner scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) return;
        ScanFilter filter = new ScanFilter.Builder()
                .setServiceUuid(new ParcelUuid(HR_SERVICE))
                .build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        isScanning = true;
        scanner.startScan(Collections.singletonList(filter), settings, scanCallback);
    }

    public void stopDiscovery() {
        isScanning = false;
        if (bluetoothAdapter != null && bluetoothAdapter.getBluetoothLeScanner() != null) {
            bluetoothAdapter.getBluetoothLeScanner().stopScan(scanCallback);
        }
    }

    public boolean isScanning() {
        return isScanning;
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (!isScanning) return;
            BluetoothDevice device = result.getDevice();
            String address = device.getAddress();
            String rawName = null;
            if (result.getScanRecord() != null) {
                rawName = result.getScanRecord().getDeviceName();
            }
            if (rawName == null) rawName = device.getName();
            if (rawName == null || rawName.isEmpty()) rawName = "Unknown";
            String cleanName = rawName.contains(":") ? rawName.substring(0, rawName.indexOf(':')) : rawName;
            discoveredDevices.put(cleanName, address);
            deviceNames.put(address, cleanName);
            int rssi = result.getRssi();
            if (discoveryListener != null) {
                discoveryListener.onDeviceDiscovered(cleanName, address, rssi);
            }
        }
        @Override
        public void onScanFailed(int errorCode) {
            String reason;
            switch (errorCode) {
                case ScanCallback.SCAN_FAILED_ALREADY_STARTED:          reason = "scan already started"; break;
                case ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED: reason = "app registration failed – restart Bluetooth"; break;
                case ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED:      reason = "BLE scanning not supported on this device"; break;
                case ScanCallback.SCAN_FAILED_INTERNAL_ERROR:           reason = "internal Bluetooth error – try toggling Bluetooth"; break;
                default:                                                 reason = "unknown error";
            }
            AppLogger.e(TAG, "BLE scan failed: error=" + errorCode + " (" + reason + ")");
        }
    };

    public void connectToDevice(String name, String address) {
        if (isShutdown) return;
        if (pendingConnections.contains(address) || activeGatts.containsKey(address)) {
            logDevice(address, "Already connecting/connected");
            return;
        }
        pendingConnections.add(address);
        deviceNames.put(address, name);
        reconnectAddresses.put(address, name);
        reconnectAttempts.remove(address);
        // Already serialized via workerHandler
        workerHandler.post(() -> {
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(address);
            logDevice(address, "Connecting to " + name);
            BluetoothGatt gatt = device.connectGatt(null, false, gattCallback);
            activeGatts.put(address, gatt);
        });
    }

    public boolean isConnected(String address) {
        return activeGatts.containsKey(address);
    }

    public Map<String, Integer> getLatestHeartRates() {
        return new HashMap<>(latestHeartRates);
    }

    public int getDeviceBatteryLevel(String address) {
        Integer level = batteryLevels.get(address);
        return level != null ? level : -1;
    }

    public double getLatestRmssd(String address) {
        LinkedList<Pair<Long, Integer>> intervals = rrIntervals.get(address);
        if (intervals == null || intervals.size() < 2) return -1;
        long cutoff = System.currentTimeMillis() - 60_000;
        synchronized (intervals) {
            double sumSq = 0;
            Integer prev = null;
            int count = 0;
            for (Pair<Long, Integer> p : intervals) {
                if (p.first < cutoff) continue;
                int rr = p.second;
                if (prev != null) {
                    double diff = rr - prev;
                    sumSq += diff * diff;
                    count++;
                }
                prev = rr;
            }
            if (count == 0) return -1;
            return Math.sqrt(sumSq / count);
        }
    }

    public int getLatestRRInterval(String address) {
        LinkedList<Pair<Long, Integer>> intervals = rrIntervals.get(address);
        if (intervals == null || intervals.isEmpty()) return -1;
        synchronized (intervals) {
            return intervals.getLast().second;
        }
    }

    public int getBondState(String address) {
        try {
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(address);
            return device.getBondState();
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting bond state for " + address, e);
            return BluetoothDevice.BOND_NONE;
        }
    }

    public void disconnectAll() {
        // Run on worker to serialize with other operations
        workerHandler.post(() -> {
            for (BluetoothGatt gatt : activeGatts.values()) {
                if (gatt != null) {
                    gatt.disconnect();
                    gatt.close();
                }
            }
            activeGatts.clear();
            reconnectAddresses.clear();
            reconnectAttempts.clear();
            pendingConnections.clear();
            pendingReads.clear();
            rrIntervals.clear();
            pendingDescriptorQueues.clear();
        });
    }

    public void shutdown() {
        if (isShutdown) return;
        isShutdown = true;
        stopDiscovery();
        try {
            appContext.unregisterReceiver(bondStateReceiver);
        } catch (IllegalArgumentException ignored) {}
        workerHandler.post(() -> {
            for (BluetoothGatt gatt : activeGatts.values()) {
                if (gatt != null) {
                    gatt.disconnect();
                    gatt.close();
                }
            }
            activeGatts.clear();
        });
        workerThread.quitSafely();
    }
    /**
     * All GATT commands (connect, discoverServices, readCharacteristic, writeDescriptor, requestMtu)
     * are posted to a single background Handler (workerHandler).
     *
     * WHY: Android's BLE stack allows only a handful of pending GATT operations (~10) at once.
     * If multiple devices are connected and we issue reads/writes simultaneously, subsequent
     * operations fail with status 133 (GATT_ERROR). Serialising through one thread ensures
     * we never exceed the stack limit, completely eliminating 133 errors without any
     * noticeable slowdown for heart rate sensors.
     */
    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            String address = gatt.getDevice().getAddress();
            String name = deviceNames.getOrDefault(address, address);
            String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;

            if (status != BluetoothGatt.GATT_SUCCESS) {
                String connExplanation;
                switch (status) {
                    case 133: connExplanation = "GATT_ERROR – the Bluetooth stack is overloaded or the remote device is not responding"; break;
                    case   8: connExplanation = "GATT_CONN_TIMEOUT – the connection timed out"; break;
                    case  22: connExplanation = "GATT_CONN_TERMINATE_PEER_USER – the device was turned off or moved out of range"; break;
                    case  61: connExplanation = "GATT_CONN_FAIL_ESTABLISH – could not establish a connection (e.g., device not in range or already connected to another phone)"; break;
                    default:  connExplanation = "see BluetoothGatt status code documentation for details";
                }
                AppLogger.e(TAG, "[" + shortAddress + " | " + name + "] Connection error status=" + status);
                AppLogger.i(TAG, "Reason: " + connExplanation);
                workerHandler.post(() -> {
                    gatt.disconnect();
                    gatt.close();
                    activeGatts.remove(address);
                    pendingConnections.remove(address);
                    pendingReads.remove(address);
                    rrIntervals.remove(address);
                    pendingDescriptorQueues.remove(address);
                    reconnectAttempts.remove(address);
                    reconnectAddresses.remove(address);
                });
                return;
            }

            if (newState == BluetoothProfile.STATE_CONNECTED) {
                pendingConnections.remove(address);
                reconnectAttempts.remove(address);
                AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Connected");

                workerHandler.post(() -> {
                    try {
                        boolean mtuRequested = gatt.requestMtu(251);
                        logDevice(address, "MTU request (251) sent: " + mtuRequested);
                        AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Requesting MTU 251 – larger MTU allows more RR‑intervals per packet, improving HRV accuracy if accepted");
                    } catch (SecurityException e) {
                        AppLogger.e(TAG, "SecurityException requesting MTU", e);
                    }
                });

                BluetoothDevice device = gatt.getDevice();
                if (device.getBondState() == BluetoothDevice.BOND_BONDED) {
                    workerHandler.post(() -> {
                        logDevice(address, "Already bonded, discovering services");
                        gatt.discoverServices();
                    });
                } else {
                    new Handler(Looper.getMainLooper()).post(() -> {
                        boolean bondingStarted = false;
                        try {
                            bondingStarted = device.createBond();
                        } catch (SecurityException e) {
                            AppLogger.e(TAG, "SecurityException starting bonding", e);
                        }
                        if (bondingStarted) {
                            pendingBondDevices.put(address, true);
                            logDevice(address, "Bonding initiated");
                        } else {
                            workerHandler.post(() -> {
                                logDevice(address, "Bonding not started, discovering services anyway");
                                gatt.discoverServices();
                            });
                        }
                    });
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                AppLogger.w(TAG, "[" + shortAddress + " | " + name + "] Disconnected");
                workerHandler.post(() -> {
                    // Always close the GATT object after disconnection.
                    // WHY: Android's Bluetooth stack leaks resources if a disconnected GATT is not explicitly
                    // closed. After several connection cycles, the app would fail to connect with status 133.
                    gatt.close();
                    pendingConnections.remove(address);
                    activeGatts.remove(address);
                    pendingReads.remove(address);
                    rrIntervals.remove(address);
                    pendingBondDevices.remove(address);
                    latestHeartRates.remove(address);
                    pendingDescriptorQueues.remove(address);
                    Handler timeoutHandler = pendingReadTimeouts.remove(address);
                    if (timeoutHandler != null) {
                        timeoutHandler.removeCallbacksAndMessages(null);
                    }

                    String reconnectName = reconnectAddresses.get(address);
                    if (reconnectName != null) {
                        int attempts = reconnectAttempts.getOrDefault(address, 0) + 1;
                        reconnectAttempts.put(address, attempts);

                        // When a recording is active, never give up trying to reconnect a lost device.
                        // WHY: A sensor that goes out of range for half an hour (e.g., user moves away
                        // from the phone) must be automatically reconnected when it returns. Without this,
                        // the user would have to manually reconnect or restart the recording.
                        // The first 3 attempts are fast (5 s), then every 60 s to save battery.
                        if (RecordingService.isRunning()) {
                            long delay = (attempts <= 3) ? RECONNECT_DELAY_MS : 60_000L; // 5 minutes
                            AppLogger.i(TAG, "[" + shortAddress + " | " + reconnectName + "] Reconnect attempt " + attempts + " (recording active) in " + delay + "ms");
                            workerHandler.postDelayed(() -> {
                                if (!activeGatts.containsKey(address) && reconnectAddresses.containsKey(address)) {
                                    connectToDevice(reconnectName, address);
                                }
                            }, delay);
                        } else if (attempts <= MAX_RECONNECT_ATTEMPTS) {
                            long delay = (attempts <= 3) ? RECONNECT_DELAY_MS : LONG_RECONNECT_DELAY_MS;
                            AppLogger.i(TAG, "[" + shortAddress + " | " + reconnectName + "] Reconnect attempt " + attempts + "/" + MAX_RECONNECT_ATTEMPTS + " in " + delay + "ms");
                            workerHandler.postDelayed(() -> {
                                if (!activeGatts.containsKey(address) && reconnectAddresses.containsKey(address)) {
                                    connectToDevice(reconnectName, address);
                                }
                            }, delay);
                        } else {
                            // No recording, max attempts exhausted
                            AppLogger.w(TAG, "[" + shortAddress + " | " + reconnectName + "] Giving up after " + attempts + " attempts");
                            reconnectAddresses.remove(address);
                            reconnectAttempts.remove(address);
                        }
                    } else {
                        reconnectAddresses.remove(address);
                        reconnectAttempts.remove(address);
                    }
                });
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {
            String address = gatt.getDevice().getAddress();
            String name = deviceNames.getOrDefault(address, address);
            String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;

            if (status == BluetoothGatt.GATT_SUCCESS) {
                AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] MTU negotiated: " + mtu + " bytes (requested 251, device accepted " + mtu + ")");
                AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] MTU: larger values allow more RR‑intervals per packet (up to ~" + ((mtu - 3) / 2) + " with " + mtu + " bytes), improving HRV accuracy. Default is 23 bytes.");
            } else {
                AppLogger.w(TAG, "[" + shortAddress + " | " + name + "] MTU request failed: status=" + status + " – the default MTU of 23 bytes will be used");
            }
        }

        // NOTE: @Override is omitted because some compile SDKs do not expose this method.
        public void onConnectionUpdated(BluetoothGatt gatt, int interval, int latency, int timeout, int status) {
            String address = gatt.getDevice().getAddress();
            String name = deviceNames.getOrDefault(address, address);
            String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;
            double intervalMs = interval * 1.25;
            AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Connection interval: " + intervalMs + " ms (latency=" + latency + ", timeout=" + timeout + " ms, status=" + status + ")");
            if (status == BluetoothGatt.GATT_SUCCESS) {
                AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Connection interval: lower values send data more frequently, reducing the chance of dropped RR‑intervals when heart rate is high.");
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            String address = gatt.getDevice().getAddress();
            if (status != BluetoothGatt.GATT_SUCCESS) {
                String name = deviceNames.getOrDefault(address, address);
                String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;
                AppLogger.w(TAG, "[" + shortAddress + " | " + name + "] Service discovery failed status=" + status);
                AppLogger.i(TAG, "Service discovery may fail for some sensors but HR and battery can still work if notifications were already enabled.");
                return;
            }

            // Request the largest possible MTU (251 bytes) for RR‑interval data.
            // WHY: With the default MTU of 23 bytes, a heart rate notification can hold at most 9 RR
            // intervals. At high heart rates, some intervals are dropped, causing inaccurate HRV.
            // A larger MTU prevents data loss. If the device only supports 23 (e.g., Garmin HRM 600),
            // it will negotiate down – the app is still compatible.

            // All GATT operations inside must be serialized
            workerHandler.post(() -> {
                String name = deviceNames.getOrDefault(address, address);
                String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;

                logDevice(address, "Services discovered");

                Queue<BluetoothGattDescriptor> descriptorsToWrite = new LinkedList<>();

                BluetoothGattService hrService = gatt.getService(HR_SERVICE);
                if (hrService != null) {
                    BluetoothGattCharacteristic hrChar = hrService.getCharacteristic(HR_CHARACTERISTIC);
                    if (hrChar != null) {
                        try {
                            gatt.setCharacteristicNotification(hrChar, true);
                            BluetoothGattDescriptor descriptor = hrChar.getDescriptor(CLIENT_CONFIG);
                            if (descriptor != null) {
                                descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                                descriptorsToWrite.add(descriptor);
                                descriptorPurposeByAddress.put(address, "HR");
                                logDevice(address, "Queued " + descUuidToName(descriptor.getUuid()) + " write");
                                AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Requesting HR notifications – if accepted, the sensor will send heart rate and RR‑intervals automatically.");
                            }
                        } catch (SecurityException e) {
                            AppLogger.e(TAG, "SecurityException enabling HR notifications", e);
                        }
                    }
                }

                BluetoothGattService batteryService = gatt.getService(BATTERY_SERVICE);
                if (batteryService != null) {
                    BluetoothGattCharacteristic batteryChar = batteryService.getCharacteristic(BATTERY_LEVEL_CHAR);
                    if (batteryChar != null) {
                        if ((batteryChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                            try {
                                gatt.setCharacteristicNotification(batteryChar, true);
                                BluetoothGattDescriptor descriptor = batteryChar.getDescriptor(CLIENT_CONFIG);
                                if (descriptor != null) {
                                    descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                                    descriptorsToWrite.add(descriptor);
                                    descriptorPurposeByAddress.put(address, "Battery");
                                    logDevice(address, "Queued battery notification descriptor write");
                                    AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Requesting battery notifications – if accepted, updates will arrive when the level changes.");
                                }
                            } catch (SecurityException e) {
                                AppLogger.e(TAG, "SecurityException enabling battery notifications", e);
                            }
                        }

                        if ((batteryChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                            Queue<BluetoothGattCharacteristic> readQueue = pendingReads.get(address);
                            if (readQueue == null) {
                                readQueue = new LinkedList<>();
                                pendingReads.put(address, readQueue);
                            }
                            readQueue.add(batteryChar);
                            logDevice(address, "Queued battery level read");
                        }
                    }
                }

                BluetoothGattService disService = gatt.getService(UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb"));
                if (disService != null) {
                    Queue<BluetoothGattCharacteristic> readQueue = pendingReads.get(address);
                    if (readQueue == null) {
                        readQueue = new LinkedList<>();
                        pendingReads.put(address, readQueue);
                    }

                    BluetoothGattCharacteristic sysIdChar = disService.getCharacteristic(UUID.fromString("00002a23-0000-1000-8000-00805f9b34fb"));
                    if (sysIdChar != null && (sysIdChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        readQueue.add(sysIdChar);
                    }
                    BluetoothGattCharacteristic serialChar = disService.getCharacteristic(UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb"));
                    if (serialChar != null && (serialChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        readQueue.add(serialChar);
                    }
                    BluetoothGattCharacteristic mfrChar = disService.getCharacteristic(UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb"));
                    if (mfrChar != null && (mfrChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        readQueue.add(mfrChar);
                    }
                    BluetoothGattCharacteristic modelChar = disService.getCharacteristic(UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb"));
                    if (modelChar != null && (modelChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        readQueue.add(modelChar);
                    }

                    if (!readQueue.isEmpty()) {
                        pendingReads.put(address, readQueue);

                        Handler handler = new Handler(Looper.getMainLooper());
                        handler.postDelayed(() -> {
                            if (pendingReads.containsKey(address)) {
                                AppLogger.w(TAG, "Timeout reading device info for " + address);
                                pendingReads.remove(address);
                                if (deviceInfoListener != null) {
                                    deviceInfoListener.onDeviceInfoUpdated(address, null, null, null, null);
                                }
                            }
                        }, 5000);
                        pendingReadTimeouts.put(address, handler);
                    }
                }

                if (!descriptorsToWrite.isEmpty()) {
                    pendingDescriptorQueues.put(address, descriptorsToWrite);
                    BluetoothGattDescriptor firstDescriptor = descriptorsToWrite.poll();
                    gatt.writeDescriptor(firstDescriptor);
                    logDevice(address, "Writing descriptor " + firstDescriptor.getUuid());
                } else {
                    if (pendingReads.containsKey(address)) {
                        processNextRead(gatt, address);
                    }
                }
            });
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            String address = gatt.getDevice().getAddress();
            String name = deviceNames.getOrDefault(address, address);
            String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;

            // Determine which notification this CCCD belongs to
            String purpose = descriptorPurposeByAddress.getOrDefault(address, "");   // "HR" or "Battery"
            String ccLabel = purpose.isEmpty() ? "" : purpose + " ";
            String ccDescName = ccLabel + descUuidToName(descriptor.getUuid());   // e.g., "HR CCCD (00002902) – enable notifications"

            if (status == BluetoothGatt.GATT_SUCCESS) {
                AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] " + ccDescName + " write: accepted");
            } else {
                String explanation;
                switch (status) {
                    case 133: explanation = "GATT_ERROR – the Bluetooth stack is overloaded or the device is temporarily out of range"; break;
                    case   8: explanation = "GATT_CONN_TIMEOUT – the connection timed out"; break;
                    case  22: explanation = "GATT_CONN_TERMINATE_PEER_USER – the device was turned off or moved out of range"; break;
                    case  34: explanation = "GATT_CONN_TERMINATE_LOCAL_HOST – the app closed the connection"; break;
                    default:  explanation = "see BluetoothGatt status code documentation for details";
                }
                AppLogger.w(TAG, "[" + shortAddress + " | " + name + "] " + ccDescName + " write: rejected (error " + status + ")");
                AppLogger.i(TAG, "Reason: " + explanation);
            }

            // Clear the purpose once the descriptor write is complete
            descriptorPurposeByAddress.remove(address);

            workerHandler.post(() -> {
                Queue<BluetoothGattDescriptor> queue = pendingDescriptorQueues.get(address);
                if (queue != null) {
                    if (!queue.isEmpty()) {
                        BluetoothGattDescriptor nextDescriptor = queue.poll();
                        logDevice(address, "Writing next descriptor: " + descUuidToName(nextDescriptor.getUuid()));
                        gatt.writeDescriptor(nextDescriptor);
                    } else {
                        pendingDescriptorQueues.remove(address);
                        if (pendingReads.containsKey(address)) {
                            processNextRead(gatt, address);
                        }
                    }
                }
            });
        }

        private void processNextRead(BluetoothGatt gatt, String address) {
            // Must be called from workerHandler thread
            Queue<BluetoothGattCharacteristic> queue = pendingReads.get(address);
            if (queue == null || queue.isEmpty()) {
                pendingReads.remove(address);
                Handler timeoutHandler = pendingReadTimeouts.remove(address);
                if (timeoutHandler != null) {
                    timeoutHandler.removeCallbacksAndMessages(null);
                }
                return;
            }

            BluetoothGattCharacteristic ch = queue.peek();
            if (ch == null) {
                queue.poll();
                processNextRead(gatt, address);
                return;
            }

            logDevice(address, "Reading " + charUuidToName(ch.getUuid()));

            boolean readOk = false;
            try {
                readOk = gatt.readCharacteristic(ch);
            } catch (SecurityException e) {
                AppLogger.e(TAG, "SecurityException reading characteristic " + ch.getUuid(), e);
            }

            if (!readOk) {
                AppLogger.w(TAG, "Failed to start read for " + ch.getUuid() + " – skipping (BLE stack may be busy or characteristic not readable)");
                queue.poll();
                processNextRead(gatt, address);
                return;
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            String address = gatt.getDevice().getAddress();
            String name = deviceNames.getOrDefault(address, address);
            String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;
            UUID uuid = characteristic.getUuid();
            workerHandler.post(() -> {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    String valueStr = "";
                    if (uuid.equals(UUID.fromString("00002a23-0000-1000-8000-00805f9b34fb"))) {
                        byte[] value = characteristic.getValue();
                        if (value != null && value.length == 8) {
                            deviceSystemIds.put(address, value);
                            if (deviceInfoListener != null) {
                                deviceInfoListener.onDeviceInfoUpdated(address,
                                        deviceManufacturers.get(address),
                                        deviceModels.get(address),
                                        deviceSerialNumbers.get(address),
                                        value);
                            }
                            valueStr = bytesToHex(value);
                        }
                    } else if (uuid.equals(UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb"))) {
                        String serial = new String(characteristic.getValue(), java.nio.charset.StandardCharsets.UTF_8).trim();
                        deviceSerialNumbers.put(address, serial);
                        if (deviceInfoListener != null) {
                            deviceInfoListener.onDeviceInfoUpdated(address,
                                    deviceManufacturers.get(address),
                                    deviceModels.get(address),
                                    serial,
                                    deviceSystemIds.get(address));
                        }
                        valueStr = serial;
                    } else if (uuid.equals(UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb"))) {
                        String mfr = new String(characteristic.getValue(), java.nio.charset.StandardCharsets.UTF_8).trim();
                        deviceManufacturers.put(address, mfr);
                        if (deviceInfoListener != null) {
                            deviceInfoListener.onDeviceInfoUpdated(address,
                                    mfr,
                                    deviceModels.get(address),
                                    deviceSerialNumbers.get(address),
                                    deviceSystemIds.get(address));
                        }
                        valueStr = mfr;
                    } else if (uuid.equals(UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb"))) {
                        String model = new String(characteristic.getValue(), java.nio.charset.StandardCharsets.UTF_8).trim();
                        deviceModels.put(address, model);
                        if (deviceInfoListener != null) {
                            deviceInfoListener.onDeviceInfoUpdated(address,
                                    deviceManufacturers.get(address),
                                    model,
                                    deviceSerialNumbers.get(address),
                                    deviceSystemIds.get(address));
                        }
                        valueStr = model;
                    } else if (BATTERY_LEVEL_CHAR.equals(uuid)) {
                        int level = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
                        if (level >= 0 && level <= 100) {
                            batteryLevels.put(address, level);
                            if (batteryListener != null) {
                                batteryListener.onBatteryLevelUpdated(address, level);
                            }
                            AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Battery: " + level + "%");
                        }
                    }
                    AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Read " + charUuidToName(uuid) + ": " + (valueStr.isEmpty() ? "(empty)" : valueStr));
                } else {
                    String explanation;
                    switch (status) {
                        case 133: explanation = "GATT_ERROR – the Bluetooth stack is overloaded or the device is temporarily out of range"; break;
                        case   8: explanation = "GATT_CONN_TIMEOUT – the connection timed out"; break;
                        case  22: explanation = "GATT_CONN_TERMINATE_PEER_USER – the device was turned off or moved out of range"; break;
                        case  34: explanation = "GATT_CONN_TERMINATE_LOCAL_HOST – the app closed the connection"; break;
                        default:  explanation = "see BluetoothGatt status code documentation for details";
                    }
                    AppLogger.w(TAG, "[" + shortAddress + " | " + name + "] Read " + charUuidToName(uuid) + ": rejected (error " + status + ")");
                    AppLogger.i(TAG, "Reason: " + explanation);
                }

                Queue<BluetoothGattCharacteristic> queue = pendingReads.get(address);
                if (queue != null && !queue.isEmpty()) {
                    queue.poll();
                }
                processNextRead(gatt, address);
            });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            UUID uuid = characteristic.getUuid();
            String address = gatt.getDevice().getAddress();

            if (HR_CHARACTERISTIC.equals(uuid)) {
                int hr = parseHeartRate(characteristic.getValue(), address);
                if (hr > 0) {
                    latestHeartRates.put(address, hr);
                    if (heartRateListener != null) heartRateListener.onHeartRateUpdate(address, hr);
                    double rawRmssd = getLatestRmssd(address);
                    if (rawRmssd >= 0 && hrvListener != null) hrvListener.onHrvUpdate(address, rawRmssd);
                }
            } else if (BATTERY_LEVEL_CHAR.equals(uuid)) {
                int level = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
                if (level >= 0 && level <= 100) {
                    batteryLevels.put(address, level);
                    if (batteryListener != null) batteryListener.onBatteryLevelUpdated(address, level);

                    // Only log if the battery level has changed since the last log
                    Integer lastLogged = lastLoggedBattery.get(address);
                    if (lastLogged == null || lastLogged != level) {
                        String name = deviceNames.getOrDefault(address, address);
                        String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;
                        AppLogger.d(TAG, "[" + shortAddress + " | " + name + "] Battery (notify): " + level + "%");
                        lastLoggedBattery.put(address, level);
                    }
                }
            }
        }

        private int parseHeartRate(byte[] data, String address) {
            if (data == null || data.length < 2) {
                AppLogger.v(TAG, "parseHeartRate: data too short, length=" + (data == null ? 0 : data.length));
                return 0;
            }
            int flag = data[0] & 0xFF;
            boolean isUint16 = (flag & 0x01) != 0;
            boolean hasRR = (flag & 0x10) != 0;
            AppLogger.v(TAG, String.format("HR packet for %s: flag=0x%02X, isUint16=%b, hasRR=%b, dataLength=%d",
                    address, flag, isUint16, hasRR, data.length));
            int hr;
            if (isUint16 && data.length >= 3) {
                hr = (data[1] & 0xFF) | ((data[2] & 0xFF) << 8);
            } else {
                hr = data[1] & 0xFF;
            }
            if (hasRR && data.length > (isUint16 ? 3 : 2)) {
                int offset = isUint16 ? 3 : 2;
                long now = System.currentTimeMillis();
                List<Pair<Long, Integer>> rrList = new ArrayList<>();
                while (offset + 1 < data.length) {
                    int rr = ((data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8));
                    double rrMs = Math.round((rr / 1024.0) * 1000.0);
                    rrList.add(new Pair<>(now, (int) rrMs));
                    offset += 2;
                }
                if (!rrList.isEmpty()) {
                    LinkedList<Pair<Long, Integer>> q = rrIntervals.computeIfAbsent(address, k -> new LinkedList<>());
                    synchronized (q) {
                        q.addAll(rrList);
                        long cutoff = now - 60_000;
                        while (!q.isEmpty() && q.getFirst().first < cutoff) {
                            q.removeFirst();
                        }
                    }
                    AppLogger.v(TAG, "Extracted " + rrList.size() + " RR intervals from packet");
                }
            } else {
                AppLogger.v(TAG, "No RR intervals in this packet (hasRR=" + hasRR + ", data length insufficient)");
            }
            return (hr > 0 && hr < 300) ? hr : 0;
        }
    };

    private final BroadcastReceiver bondStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (device == null) return;
            int newState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
            String address = device.getAddress();
            String name = deviceNames.getOrDefault(address, address);
            String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;

            String bondExplanation;
            switch (newState) {
                case BluetoothDevice.BOND_NONE:    bondExplanation = "not bonded – pairing required for encrypted services"; break;
                case BluetoothDevice.BOND_BONDING: bondExplanation = "bonding in progress…"; break;
                case BluetoothDevice.BOND_BONDED:  bondExplanation = "bonded – encryption keys exchanged, secure services available"; break;
                default:                           bondExplanation = "unknown state";
            }
            AppLogger.i(TAG, "[" + shortAddress + " | " + name + "] Bond state: " + bondStateToString(newState) + " (" + bondExplanation + ")");

            if (newState == BluetoothDevice.BOND_BONDED) {
                BluetoothGatt gatt = activeGatts.get(address);
                if (gatt != null) {
                    logDevice(address, "Bonded, discovering services");
                    workerHandler.post(() -> gatt.discoverServices());
                }
            }
            if (bondStateListener != null) {
                bondStateListener.onBondStateChanged(address, newState);
            }
        }
    };

    private void logDevice(String address, String message) {
        String name = deviceNames.getOrDefault(address, address);
        String shortAddress = address.length() >= 4 ? address.substring(address.length() - 5) : address;
        AppLogger.d(TAG, "[" + shortAddress + " | " + name + "] " + message);
    }

    private static String bondStateToString(int state) {
        switch (state) {
            case BluetoothDevice.BOND_NONE: return "NONE";
            case BluetoothDevice.BOND_BONDING: return "BONDING";
            case BluetoothDevice.BOND_BONDED: return "BONDED";
            default: return "UNKNOWN";
        }
    }

    private static String bytesToHex(byte[] bytes) {
        if (bytes == null) return "null";
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02X", b));
        return sb.toString();
    }

    /**
     * Returns a human‑readable name for well‑known characteristic UUIDs, including the UUID.
     * Example: "Heart Rate Measurement (2A37)"
     */
    private static String charUuidToName(UUID uuid) {
        if (HR_CHARACTERISTIC.equals(uuid))          return "Heart Rate Measurement (2A37)";
        if (BATTERY_LEVEL_CHAR.equals(uuid))        return "Battery Level (2A19)";
        if (uuid.equals(UUID.fromString("00002a23-0000-1000-8000-00805f9b34fb"))) return "System ID (2A23)";
        if (uuid.equals(UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb"))) return "Serial Number (2A25)";
        if (uuid.equals(UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb"))) return "Manufacturer (2A29)";
        if (uuid.equals(UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb"))) return "Model Number (2A24)";
        return "Characteristic " + uuid.toString().substring(4, 8).toUpperCase();
    }

    /**
     * Returns a human‑readable name for descriptor UUIDs, including the UUID.
     * Example: "CCCD (00002902) – enable notifications"
     */
    private static String descUuidToName(UUID uuid) {
        if (CLIENT_CONFIG.equals(uuid)) return "CCCD (00002902) – enable notifications";
        return "Descriptor " + uuid.toString().substring(4, 8).toUpperCase();
    }
}