package org.ojrandom.paiesque.recording;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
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

    private static volatile BleHeartRateManager instance;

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

    private static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    private static final UUID HR_CHARACTERISTIC = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    private static final UUID CLIENT_CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final UUID BATTERY_SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID BATTERY_LEVEL_CHAR = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static final UUID DEVICE_INFO_SERVICE = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb");
    private static final UUID SYSTEM_ID = UUID.fromString("00002a23-0000-1000-8000-00805f9b34fb");

    private static final int MAX_RECONNECT_ATTEMPTS = 3;
    private static final long RECONNECT_DELAY_MS = 5000;
    private static final long LONG_RECONNECT_DELAY_MS = 30000;
    private volatile boolean isShutdown = false;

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

    // Temporary discovered devices (not persisted)
    private final Map<String, PaiesqueDevice> temporaryDiscoveredDevices = new ConcurrentHashMap<>();

    private final Map<String, Integer> reconnectAttempts = new ConcurrentHashMap<>();
    private final Map<String, String> reconnectAddresses = new ConcurrentHashMap<>();
    private final Set<String> pendingConnections = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private final Map<String, Queue<BluetoothGattCharacteristic>> pendingReads = new ConcurrentHashMap<>();

    private final Map<String, LinkedList<Pair<Long, Integer>>> rrIntervals = new ConcurrentHashMap<>();

    private volatile boolean isScanning = false;

    private final DeviceRegistry deviceRegistry;
    private final Map<String, UUID> addressToUuid = new ConcurrentHashMap<>();
    private final Map<UUID, PaiesqueDevice> uuidToDevice = new ConcurrentHashMap<>();

    private final Map<String, Boolean> pendingBondDevices = new ConcurrentHashMap<>();
    private final BroadcastReceiver bondStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
            if (device == null) return;
            int newState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
            String address = device.getAddress();
            logDevice(address, "Bond state changed → " + bondStateToString(newState));
            if (newState == BluetoothDevice.BOND_BONDED && pendingBondDevices.containsKey(address)) {
                pendingBondDevices.remove(address);
                BluetoothGatt gatt = activeGatts.get(address);
                if (gatt != null) {
                    logDevice(address, "Bonding succeeded, discovering services now");
                    workerHandler.post(() -> gatt.discoverServices());
                }
            }
            if (bondStateListener != null) {
                bondStateListener.onBondStateChanged(address, newState);
            }
            if (bondStateListener2 != null) {
                PaiesqueDevice device2 = getDeviceByAddress(address);
                if (device2 != null) {
                    bondStateListener2.onBondStateChanged(device2, newState);
                }
            }
        }
    };

    public interface DeviceDiscoveryListener {
        void onDeviceDiscovered(String name, String address);
    }
    public interface HeartRateListener {
        void onHeartRateUpdate(String address, int bpm);
    }
    public interface BatteryListener {
        void onBatteryLevelUpdated(String address, int level);
    }
    public interface DeviceInfoListener {
        void onDeviceInfoUpdated(String address);
    }
    public interface HeartRateVariabilityListener {
        void onHrvUpdate(String address, double rmssd);
    }
    public interface BondStateListener {
        void onBondStateChanged(String address, int bondState);
    }

    public interface DeviceDiscoveryListener2 {
        void onDeviceDiscovered(PaiesqueDevice device);
    }
    public interface HeartRateListener2 {
        void onHeartRateUpdate(PaiesqueDevice device, int bpm);
    }
    public interface BatteryListener2 {
        void onBatteryLevelUpdated(PaiesqueDevice device, int level);
    }
    public interface DeviceInfoListener2 {
        void onDeviceInfoUpdated(PaiesqueDevice device);
    }
    public interface HeartRateVariabilityListener2 {
        void onHrvUpdate(PaiesqueDevice device, double rmssd);
    }
    public interface BondStateListener2 {
        void onBondStateChanged(PaiesqueDevice device, int bondState);
    }

    private DeviceDiscoveryListener discoveryListener;
    private HeartRateListener heartRateListener;
    private BatteryListener batteryListener;
    private DeviceInfoListener deviceInfoListener;
    private HeartRateVariabilityListener hrvListener;
    private BondStateListener bondStateListener;

    private DeviceDiscoveryListener2 discoveryListener2;
    private HeartRateListener2 heartRateListener2;
    private BatteryListener2 batteryListener2;
    private DeviceInfoListener2 deviceInfoListener2;
    private HeartRateVariabilityListener2 hrvListener2;
    private BondStateListener2 bondStateListener2;

    public void setHeartRateListener(HeartRateListener listener) { this.heartRateListener = listener; }
    public void setBondStateListener(BondStateListener listener) { this.bondStateListener = listener; }

    public void setDeviceDiscoveryListener2(DeviceDiscoveryListener2 listener) { this.discoveryListener2 = listener; }
    public void setBatteryListener2(BatteryListener2 listener) { this.batteryListener2 = listener; }
    public void setDeviceInfoListener2(DeviceInfoListener2 listener) { this.deviceInfoListener2 = listener; }
    public void setHeartRateVariabilityListener2(HeartRateVariabilityListener2 listener) { this.hrvListener2 = listener; }

    private BleHeartRateManager(Context context) {
        this.appContext = context.getApplicationContext();
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = manager.getAdapter();
        workerThread = new HandlerThread("BleWorker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());

        deviceRegistry = DeviceRegistry.getInstance(appContext);

        appContext.registerReceiver(bondStateReceiver, new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED));
        AppLogger.d(TAG, "BleHeartRateManager created, adapter " + (bluetoothAdapter != null ? "available" : "null"));
    }

    private PaiesqueDevice getDeviceByAddress(String address) {
        UUID uuid = addressToUuid.get(address);
        if (uuid == null) return null;
        return deviceRegistry.getDeviceByUuid(uuid);
    }

    public void startDiscovery() {
        if (isShutdown) return;
        if (bluetoothAdapter == null) {
            AppLogger.w(TAG, "BluetoothAdapter is null, cannot discover");
            return;
        }
        if (!bluetoothAdapter.isEnabled()) {
            AppLogger.w(TAG, "Bluetooth is disabled, cannot start discovery");
            return;
        }
        AppLogger.d(TAG, "Starting BLE scan for Heart Rate Service...");
        discoveredDevices.clear();
        temporaryDiscoveredDevices.clear();
        BluetoothLeScanner scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) {
            AppLogger.e(TAG, "BluetoothLeScanner is null");
            return;
        }
        ScanFilter filter = new ScanFilter.Builder()
                .setServiceUuid(new ParcelUuid(HR_SERVICE))
                .build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        isScanning = true;
        scanner.startScan(Collections.singletonList(filter), settings, scanCallback);
        AppLogger.d(TAG, "Scan started");
    }

    public void stopDiscovery() {
        isScanning = false;
        discoveredDevices.clear();
        temporaryDiscoveredDevices.clear();
        if (bluetoothAdapter != null && bluetoothAdapter.getBluetoothLeScanner() != null) {
            bluetoothAdapter.getBluetoothLeScanner().stopScan(scanCallback);
            AppLogger.d(TAG, "Scan stopped");
        }
        discoveryListener = null;
        discoveryListener2 = null;
    }

    public Map<String, PaiesqueDevice> getDiscoveredDevices() {
        return new HashMap<>(temporaryDiscoveredDevices);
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
            if (rawName == null) {
                rawName = device.getName();
            }
            if (rawName == null || rawName.isEmpty()) rawName = "Unknown";

            String cleanName = rawName.contains(":") ? rawName.substring(0, rawName.indexOf(':')) : rawName;

            // Store in legacy map
            discoveredDevices.put(cleanName, address);
            deviceNames.put(address, cleanName);

            // Create provisional device (DO NOT PERSIST)
            PaiesqueDevice provisional = new PaiesqueDevice(
                    null,
                    address,
                    cleanName,
                    "Unknown",
                    "",
                    null, null,
                    System.currentTimeMillis(),
                    System.currentTimeMillis()
            );
            provisional.setRssi(result.getRssi());
            temporaryDiscoveredDevices.put(address, provisional);

            logDevice(address, "Discovered (temporary): " + cleanName);

            if (discoveryListener != null) {
                discoveryListener.onDeviceDiscovered(cleanName, address);
            }
            if (discoveryListener2 != null) {
                discoveryListener2.onDeviceDiscovered(provisional);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            AppLogger.e(TAG, "Scan failed with error code " + errorCode);
        }
    };

    public void connectToDevice(String name, String address) {
        if (name == null || address == null) return;
        if (isShutdown) return;
        if (pendingConnections.contains(address) || activeGatts.containsKey(address)) {
            logDevice(address, "Already connecting/connected, ignoring duplicate request");
            return;
        }
        pendingConnections.add(address);
        deviceNames.put(address, name);
        reconnectAddresses.put(address, name);
        reconnectAttempts.remove(address);
        workerHandler.post(() -> {
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(address);
            logDevice(address, "Connecting to " + name);
            BluetoothGatt gatt = device.connectGatt(null, false, gattCallback);
            activeGatts.put(address, gatt);
        });
    }

    public Map<String, Integer> getLatestHeartRates() {
        return new HashMap<>(latestHeartRates);
    }

    public boolean isConnected(String address) {
        return activeGatts.containsKey(address);
    }

    public int getDeviceBatteryLevel(String address) {
        Integer level = batteryLevels.get(address);
        return level != null ? level : -1;
    }

    public String getDeviceManufacturer(String address) {
        return deviceManufacturers.get(address);
    }

    public int getLatestRRInterval(String address) {
        LinkedList<Pair<Long, Integer>> intervals = rrIntervals.get(address);
        if (intervals == null || intervals.isEmpty()) return -1;
        synchronized (intervals) {
            return intervals.getLast().second;
        }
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

    public void disconnectAll() {
        for (Map.Entry<String, BluetoothGatt> entry : activeGatts.entrySet()) {
            BluetoothGatt gatt = entry.getValue();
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
    }

    public void shutdown() {
        if (isShutdown) return;
        AppLogger.d(TAG, "Shutting down BLE manager");
        isShutdown = true;
        stopDiscovery();
        reconnectAddresses.clear();
        pendingConnections.clear();
        pendingReads.clear();
        rrIntervals.clear();

        try {
            appContext.unregisterReceiver(bondStateReceiver);
        } catch (IllegalArgumentException ignored) {}

        for (BluetoothGatt gatt : activeGatts.values()) {
            gatt.disconnect();
            gatt.close();
        }
        activeGatts.clear();

        workerThread.quitSafely();
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {

        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            String address = gatt.getDevice().getAddress();
            logDevice(address, "connection state change: status=" + status + " newState=" + newState);

            if (newState == BluetoothProfile.STATE_CONNECTED) {
                pendingConnections.remove(address);
                reconnectAttempts.remove(address);

                // Persist the device immediately with current info
                PaiesqueDevice provisional = temporaryDiscoveredDevices.get(address);
                if (provisional != null) {
                    deviceRegistry.addOrUpdate(provisional);
                    AppLogger.d(TAG, "Persisted device on connection: " + provisional.getAdvertisingName());
                } else {
                    // Fallback: create a minimal device
                    String name = deviceNames.getOrDefault(address, "Unknown");
                    PaiesqueDevice minimal = new PaiesqueDevice(null, address, name, "Unknown", "", null, null,
                            System.currentTimeMillis(), System.currentTimeMillis());
                    deviceRegistry.addOrUpdate(minimal);
                    AppLogger.d(TAG, "Created and persisted minimal device on connection: " + name);
                }

                BluetoothDevice device = gatt.getDevice();
                new Handler(Looper.getMainLooper()).post(() -> {
                    boolean bondingStarted = false;
                    try {
                        bondingStarted = device.createBond();
                    } catch (SecurityException e) {
                        AppLogger.e(TAG, "SecurityException starting bonding for " + address, e);
                    }
                    if (bondingStarted) {
                        pendingBondDevices.put(address, true);
                        logDevice(address, "Bonding initiated, waiting for bonded state...");
                    } else {
                        logDevice(address, "Bonding not started – discovering services immediately");
                        workerHandler.post(() -> gatt.discoverServices());
                    }
                });
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                pendingConnections.remove(address);
                activeGatts.remove(address);
                pendingReads.remove(address);
                rrIntervals.remove(address);
                pendingBondDevices.remove(address);
                latestHeartRates.remove(address);
                String name = reconnectAddresses.get(address);
                if (name != null) {
                    int attempts = reconnectAttempts.getOrDefault(address, 0) + 1;
                    reconnectAttempts.put(address, attempts);
                    long delay = (attempts <= MAX_RECONNECT_ATTEMPTS) ? RECONNECT_DELAY_MS : LONG_RECONNECT_DELAY_MS;
                    logDevice(address, "disconnected, reconnect attempt " + attempts + " in " + delay + "ms");
                    workerHandler.postDelayed(() -> {
                        if (!activeGatts.containsKey(address) && reconnectAddresses.containsKey(address)) {
                            connectToDevice(name, address);
                        }
                    }, delay);
                } else {
                    reconnectAddresses.remove(address);
                    reconnectAttempts.remove(address);
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                AppLogger.w(TAG, "Service discovery failed for " + gatt.getDevice().getAddress());
                return;
            }
            String address = gatt.getDevice().getAddress();
            String deviceName = deviceNames.getOrDefault(address, "Unknown");
            logDevice(address, "Services discovered:");
            for (BluetoothGattService svc : gatt.getServices()) {
                String svcName = getServiceName(svc.getUuid());
                logDevice(address, "  Service: " + svc.getUuid() + " (" + svcName + ")");
                for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                    String chName = getCharacteristicName(ch.getUuid());
                    int props = ch.getProperties();
                    StringBuilder sb = new StringBuilder();
                    if ((props & BluetoothGattCharacteristic.PROPERTY_READ) != 0) sb.append("READ ");
                    if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) sb.append("WRITE ");
                    if ((props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) sb.append("NOTIFY ");
                    if ((props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) sb.append("INDICATE ");
                    logDevice(address, "    Characteristic: " + ch.getUuid() + " (" + chName + ") props=[" + sb.toString().trim() + "]");
                }
            }
            BluetoothGattService hrService = gatt.getService(HR_SERVICE);
            if (hrService != null) {
                BluetoothGattCharacteristic hrChar = hrService.getCharacteristic(HR_CHARACTERISTIC);
                if (hrChar != null) {
                    try {
                        gatt.setCharacteristicNotification(hrChar, true);
                        BluetoothGattDescriptor descriptor = hrChar.getDescriptor(CLIENT_CONFIG);
                        if (descriptor != null) {
                            descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            gatt.writeDescriptor(descriptor);
                            logDevice(address, "Enabled HR notifications");
                        }
                    } catch (SecurityException e) {
                        AppLogger.e(TAG, "SecurityException when enabling HR notifications", e);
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
                                gatt.writeDescriptor(descriptor);
                                logDevice(address, "Enabled Battery notifications");
                            }
                        } catch (SecurityException e) {
                            AppLogger.e(TAG, "SecurityException enabling Battery notifications", e);
                        }
                    }
                    if ((batteryChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                        scheduleBatteryRead(gatt, batteryChar, address, deviceName, 200);
                    }
                }
            }

            // Collect characteristics to read (Device Information Service)
            List<BluetoothGattCharacteristic> desired = new ArrayList<>();
            BluetoothGattService disService = gatt.getService(DEVICE_INFO_SERVICE);
            if (disService != null) {
                // System ID
                BluetoothGattCharacteristic sysIdChar = disService.getCharacteristic(SYSTEM_ID);
                if (sysIdChar != null && (sysIdChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    desired.add(sysIdChar);
                }
                // Serial Number
                BluetoothGattCharacteristic serialChar = disService.getCharacteristic(UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb"));
                if (serialChar != null && (serialChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    desired.add(serialChar);
                }
                // Manufacturer Name
                BluetoothGattCharacteristic mfrChar = disService.getCharacteristic(UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb"));
                if (mfrChar != null && (mfrChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    desired.add(mfrChar);
                }
                // Model Number
                BluetoothGattCharacteristic modelChar = disService.getCharacteristic(UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb"));
                if (modelChar != null && (modelChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    desired.add(modelChar);
                }
            }

            if (!desired.isEmpty()) {
                Queue<BluetoothGattCharacteristic> queue = new LinkedList<>(desired);
                pendingReads.put(address, queue);
                processNextRead(gatt, address);
            }
        }

        private void processNextRead(BluetoothGatt gatt, String address) {
            Queue<BluetoothGattCharacteristic> queue = pendingReads.get(address);
            if (queue == null || queue.isEmpty()) {
                pendingReads.remove(address);
                return;
            }
            BluetoothGattCharacteristic ch = queue.peek();
            if (ch == null) {
                queue.poll();
                processNextRead(gatt, address);
                return;
            }
            String chName = getCharacteristicName(ch.getUuid());
            String logName = chName.isEmpty() ? ch.getUuid().toString() : chName;
            logDevice(address, "Requesting read of " + logName);
            gatt.readCharacteristic(ch);
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            String address = gatt.getDevice().getAddress();
            String deviceName = deviceNames.getOrDefault(address, address);
            UUID uuid = characteristic.getUuid();
            String chName = getCharacteristicName(uuid);
            String logName = chName.isEmpty() ? uuid.toString() : chName;
            if (status == BluetoothGatt.GATT_SUCCESS) {
                if (BATTERY_LEVEL_CHAR.equals(uuid)) {
                    int level = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
                    String levelStr = (level >= 0 && level <= 100) ? level + "%" : "invalid";
                    logDevice(address, "Read Battery Level = " + levelStr);
                    if (level >= 0 && level <= 100) {
                        batteryLevels.put(address, level);
                        if (batteryListener != null) batteryListener.onBatteryLevelUpdated(address, level);
                        PaiesqueDevice device = getDeviceByAddress(address);
                        if (batteryListener2 != null && device != null) {
                            batteryListener2.onBatteryLevelUpdated(device, level);
                        }
                    }
                } else if (SYSTEM_ID.equals(uuid)) {
                    byte[] value = characteristic.getValue();
                    if (value != null && value.length == 8) {
                        UUID correctUuid = PaiesqueDevice.generateGlobalUuid(value,
                                deviceSerialNumbers.get(address),
                                deviceManufacturers.get(address),
                                deviceModels.get(address),
                                deviceNames.get(address));
                        PaiesqueDevice oldDevice = getDeviceByAddress(address);
                        if (oldDevice != null && !oldDevice.getUuid().equals(correctUuid)) {
                            // The UUID changed – we need to merge: remove old entry, add new one.
                            deviceRegistry.removeDevice(oldDevice.getUuid());
                            addressToUuid.remove(address);
                            PaiesqueDevice mergedDevice = new PaiesqueDevice(
                                    correctUuid, address, oldDevice.getAdvertisingName(),
                                    deviceManufacturers.getOrDefault(address, "Unknown"),
                                    deviceModels.getOrDefault(address, ""),
                                    null, null, oldDevice.getFirstSeen(), System.currentTimeMillis());
                            mergedDevice.setSerialNumber(deviceSerialNumbers.get(address));
                            mergedDevice.setSystemId(value);
                            deviceRegistry.addOrUpdate(mergedDevice);
                            addressToUuid.put(address, correctUuid);
                            uuidToDevice.put(correctUuid, mergedDevice);
                        } else if (oldDevice != null) {
                            oldDevice.setSystemId(value);
                            deviceRegistry.addOrUpdate(oldDevice);
                        }
                    }
                } else if (uuid.equals(UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb"))) {
                    String serial = new String(characteristic.getValue(), java.nio.charset.StandardCharsets.UTF_8).trim();
                    if (!serial.isEmpty()) {
                        deviceSerialNumbers.put(address, serial);
                        PaiesqueDevice device = getDeviceByAddress(address);
                        if (device != null) {
                            device.setSerialNumber(serial);
                            deviceRegistry.addOrUpdate(device);
                        }
                        if (deviceInfoListener != null) deviceInfoListener.onDeviceInfoUpdated(address);
                        if (deviceInfoListener2 != null && device != null) deviceInfoListener2.onDeviceInfoUpdated(device);
                    }
                } else if (uuid.equals(UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb"))) {
                    String valueStr = new String(characteristic.getValue(), java.nio.charset.StandardCharsets.UTF_8).trim();
                    deviceManufacturers.put(address, valueStr);
                    if (deviceInfoListener != null) deviceInfoListener.onDeviceInfoUpdated(address);
                    PaiesqueDevice device = getDeviceByAddress(address);
                    if (device != null) {
                        device.setManufacturer(valueStr);
                        deviceRegistry.addOrUpdate(device);
                        if (deviceInfoListener2 != null) deviceInfoListener2.onDeviceInfoUpdated(device);
                    }
                } else if (uuid.equals(UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb"))) {
                    String valueStr = new String(characteristic.getValue(), java.nio.charset.StandardCharsets.UTF_8).trim();
                    deviceModels.put(address, valueStr);
                    if (deviceInfoListener != null) deviceInfoListener.onDeviceInfoUpdated(address);
                    PaiesqueDevice device = getDeviceByAddress(address);
                    if (device != null) {
                        device.setGattModel(valueStr);
                        deviceRegistry.addOrUpdate(device);
                        if (deviceInfoListener2 != null) deviceInfoListener2.onDeviceInfoUpdated(device);
                    }
                } else {
                    String valueStr = getCharacteristicValueAsString(characteristic);
                    logDevice(address, "Read " + logName + " = " + valueStr);
                }
            } else {
                AppLogger.w(TAG, "Failed to read " + logName + " on " + address + ", status=" + status);
            }
            Queue<BluetoothGattCharacteristic> queue = pendingReads.get(address);
            if (queue != null && !queue.isEmpty()) {
                BluetoothGattCharacteristic head = queue.peek();
                if (head != null && head.getUuid().equals(uuid)) {
                    queue.poll();
                }
                processNextRead(gatt, address);
            }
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
                    PaiesqueDevice device = getDeviceByAddress(address);
                    if (heartRateListener2 != null && device != null) {
                        heartRateListener2.onHeartRateUpdate(device, hr);
                    }
                    double rawRmssd = getLatestRmssd(address);
                    if (rawRmssd >= 0) {
                        if (hrvListener != null) hrvListener.onHrvUpdate(address, rawRmssd);
                        if (hrvListener2 != null && device != null) {
                            hrvListener2.onHrvUpdate(device, rawRmssd);
                        }
                    }
                }
            } else if (BATTERY_LEVEL_CHAR.equals(uuid)) {
                int level = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, 0);
                if (level >= 0 && level <= 100) {
                    batteryLevels.put(address, level);
                    if (batteryListener != null) batteryListener.onBatteryLevelUpdated(address, level);
                    PaiesqueDevice device = getDeviceByAddress(address);
                    if (batteryListener2 != null && device != null) {
                        batteryListener2.onBatteryLevelUpdated(device, level);
                    }
                }
            }
        }

        private void scheduleBatteryRead(BluetoothGatt gatt, BluetoothGattCharacteristic batteryChar,
                                         String address, String deviceName, long delayMs) {
            if (!activeGatts.containsKey(address)) return;
            workerHandler.postDelayed(() -> {
                if (!activeGatts.containsKey(address)) return;
                gatt.readCharacteristic(batteryChar);
                logDevice(address, "Reading Battery Level");
                workerHandler.postDelayed(() -> scheduleBatteryRead(gatt, batteryChar, address, deviceName, 0), 5 * 60 * 1000);
            }, delayMs);
        }

        private int parseHeartRate(byte[] data, String address) {
            if (data == null || data.length < 2) return 0;
            int flag = data[0] & 0xFF;
            boolean isUint16 = (flag & 0x01) != 0;
            int hr;
            if (isUint16 && data.length >= 3) {
                hr = (data[1] & 0xFF) | ((data[2] & 0xFF) << 8);
            } else {
                hr = data[1] & 0xFF;
            }
            if ((flag & 0x10) != 0 && data.length > (isUint16 ? 3 : 2)) {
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
                }
            }
            return (hr > 0 && hr < 300) ? hr : 0;
        }

        private String getServiceName(UUID uuid) {
            if (uuid.equals(UUID.fromString("00001800-0000-1000-8000-00805f9b34fb"))) return "Generic Access";
            if (uuid.equals(UUID.fromString("00001801-0000-1000-8000-00805f9b34fb"))) return "Generic Attribute";
            if (uuid.equals(UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb"))) return "Device Information";
            if (uuid.equals(UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb"))) return "Heart Rate";
            if (uuid.equals(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"))) return "Battery";
            if (uuid.equals(UUID.fromString("00001814-0000-1000-8000-00805f9b34fb"))) return "Running Speed and Cadence";
            return "";
        }

        private String getCharacteristicName(UUID uuid) {
            if (uuid.equals(UUID.fromString("00002a00-0000-1000-8000-00805f9b34fb"))) return "Device Name";
            if (uuid.equals(UUID.fromString("00002a01-0000-1000-8000-00805f9b34fb"))) return "Appearance";
            if (uuid.equals(UUID.fromString("00002a04-0000-1000-8000-00805f9b34fb"))) return "Peripheral Preferred Connection Parameters";
            if (uuid.equals(UUID.fromString("00002aa6-0000-1000-8000-00805f9b34fb"))) return "Central Address Resolution";
            if (uuid.equals(UUID.fromString("00002a05-0000-1000-8000-00805f9b34fb"))) return "Service Changed";
            if (uuid.equals(UUID.fromString("00002a23-0000-1000-8000-00805f9b34fb"))) return "System ID";
            if (uuid.equals(UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb"))) return "Serial Number String";
            if (uuid.equals(UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb"))) return "Firmware Revision String";
            if (uuid.equals(UUID.fromString("00002a27-0000-1000-8000-00805f9b34fb"))) return "Hardware Revision String";
            if (uuid.equals(UUID.fromString("00002a28-0000-1000-8000-00805f9b34fb"))) return "Software Revision String";
            if (uuid.equals(UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb"))) return "Manufacturer Name String";
            if (uuid.equals(UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb"))) return "Model Number String";
            if (uuid.equals(UUID.fromString("00002a50-0000-1000-8000-00805f9b34fb"))) return "PnP ID";
            if (uuid.equals(UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb"))) return "Heart Rate Measurement";
            if (uuid.equals(UUID.fromString("00002a38-0000-1000-8000-00805f9b34fb"))) return "Body Sensor Location";
            if (uuid.equals(UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb"))) return "Battery Level";
            if (uuid.equals(UUID.fromString("00002a54-0000-1000-8000-00805f9b34fb"))) return "RSC Feature";
            if (uuid.equals(UUID.fromString("00002a53-0000-1000-8000-00805f9b34fb"))) return "RSC Measurement";
            if (uuid.equals(UUID.fromString("00002a5d-0000-1000-8000-00805f9b34fb"))) return "Sensor Location";
            return "";
        }

        private String getCharacteristicValueAsString(BluetoothGattCharacteristic ch) {
            if (ch == null || ch.getValue() == null) return "null";
            byte[] data = ch.getValue();
            if (data == null) return "null";
            try {
                String str = new String(data, "UTF-8");
                if (str.matches("\\A\\p{Print}*\\z")) return str;
            } catch (Exception ignored) {}
            StringBuilder sb = new StringBuilder();
            for (byte b : data) sb.append(String.format("%02X ", b));
            return sb.toString().trim();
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

    public PaiesqueDevice getPaiesqueDeviceByAddress(String address) {
        return getDeviceByAddress(address);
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

    public boolean isScanning() {
        return isScanning;
    }
}