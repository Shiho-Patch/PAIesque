package org.ojrandom.paiesque.recording;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelUuid;
import org.ojrandom.paiesque.logging.AppLogger;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class BleHeartRateManager {
    private static final String TAG = "BleHeartRateManager";
    private static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    private static final UUID HR_CHARACTERISTIC = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    private static final UUID CLIENT_CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final int MAX_RECONNECT_ATTEMPTS = 3;
    private static final long RECONNECT_DELAY_MS = 5000;
    private static final long LONG_RECONNECT_DELAY_MS = 30000;   // 30s after initial fast retries
    private volatile boolean isShutdown = false;

    private final BluetoothAdapter bluetoothAdapter;
    private final HandlerThread workerThread;
    private final Handler workerHandler;

    private final Map<String, String> discoveredDevices = new LinkedHashMap<>();
    private final Map<String, BluetoothGatt> activeGatts = new ConcurrentHashMap<>();
    private final Map<String, String> deviceNames = new ConcurrentHashMap<>();
    private final Map<String, Integer> latestHeartRates = new ConcurrentHashMap<>();

    // Reconnect tracking
    private final Map<String, Integer> reconnectAttempts = new ConcurrentHashMap<>();
    private final Map<String, String> reconnectAddresses = new ConcurrentHashMap<>();

    // Prevent duplicate connection attempts
    private final Set<String> pendingConnections = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private volatile boolean isScanning = false;

    private DeviceDiscoveryListener discoveryListener;
    private HeartRateListener heartRateListener;

    public interface DeviceDiscoveryListener {
        void onDeviceDiscovered(String name, String address);
    }
    public interface HeartRateListener {
        void onHeartRateUpdate(String address, int bpm);
    }

    public BleHeartRateManager(Context context) {
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = manager.getAdapter();
        workerThread = new HandlerThread("BleWorker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        AppLogger.d(TAG, "BleHeartRateManager created, adapter " + (bluetoothAdapter != null ? "available" : "null"));
    }

    public void setDeviceDiscoveryListener(DeviceDiscoveryListener listener) { this.discoveryListener = listener; }
    public void setHeartRateListener(HeartRateListener listener) { this.heartRateListener = listener; }

    // ---- Discovery ----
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
        if (isShutdown && bluetoothAdapter != null) {
            if (bluetoothAdapter.getBluetoothLeScanner() != null) {
                bluetoothAdapter.getBluetoothLeScanner().stopScan(scanCallback);
            }
            return;
        }
        isScanning = false;
        discoveryListener = null;
        if (bluetoothAdapter != null && bluetoothAdapter.getBluetoothLeScanner() != null) {
            bluetoothAdapter.getBluetoothLeScanner().stopScan(scanCallback);
            AppLogger.d(TAG, "Scan stopped");
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (!isScanning || discoveryListener == null) return;
            BluetoothDevice device = result.getDevice();
            String name = device.getName();
            if (name == null || name.isEmpty()) name = "Unknown";
            String address = device.getAddress();
            discoveredDevices.put(name, address);
            deviceNames.put(address, name);
            discoveryListener.onDeviceDiscovered(name, address);
        }

        @Override
        public void onScanFailed(int errorCode) {
            AppLogger.e(TAG, "Scan failed with error code " + errorCode);
        }
    };

    // ---- Connection (with guard) ----
    public void connectToDevice(String name, String address) {
        if (name == null || address == null) return;
        if (isShutdown) return;
        if (pendingConnections.contains(address) || activeGatts.containsKey(address)) {
            AppLogger.d(TAG, "Already connecting/connected to " + address + ", ignoring duplicate request");
            return;
        }
        pendingConnections.add(address);
        deviceNames.put(address, name);
        reconnectAddresses.put(address, name);
        reconnectAttempts.remove(address);   // reset counter on manual/new connection
        workerHandler.post(() -> {
            BluetoothDevice device = bluetoothAdapter.getRemoteDevice(address);
            AppLogger.d(TAG, "Connecting to " + name + " (" + address + ")");
            BluetoothGatt gatt = device.connectGatt(null, false, gattCallback);
            activeGatts.put(address, gatt);
        });
    }

    public void disconnectDevice(String address) {
        if (isShutdown) return;
        reconnectAddresses.remove(address);
        reconnectAttempts.remove(address);
        pendingConnections.remove(address);
        workerHandler.post(() -> {
            BluetoothGatt gatt = activeGatts.remove(address);
            if (gatt != null) {
                AppLogger.d(TAG, "Disconnecting from " + address);
                gatt.disconnect();
            }
        });
    }

    public String getDeviceName(String address) {
        return deviceNames.getOrDefault(address, "Unknown");
    }

    public Map<String, Integer> getLatestHeartRates() {
        return new HashMap<>(latestHeartRates);
    }

    public void shutdown() {
        if (isShutdown) return;    // prevent multiple calls
        AppLogger.d(TAG, "Shutting down BLE manager");
        isShutdown = true;
        stopDiscovery();            // safely stops the scan
        reconnectAddresses.clear();
        pendingConnections.clear();

        // Close all GATT connections directly – safe from any thread
        for (BluetoothGatt gatt : activeGatts.values()) {
            gatt.disconnect();
            gatt.close();
        }
        activeGatts.clear();

        // Now quit the worker thread after all tasks have been removed
        workerThread.quitSafely();
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            String address = gatt.getDevice().getAddress();
            AppLogger.d(TAG, "Connection state change for " + address + ": status=" + status + " newState=" + newState);

            if (newState == BluetoothProfile.STATE_CONNECTED) {
                pendingConnections.remove(address);
                reconnectAttempts.remove(address);   // reset counter on successful connection
                workerHandler.post(() -> gatt.discoverServices());
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                pendingConnections.remove(address);
                activeGatts.remove(address);
                String name = reconnectAddresses.get(address);
                if (name != null && status != 257) {
                    int attempts = reconnectAttempts.getOrDefault(address, 0) + 1;
                    reconnectAttempts.put(address, attempts);
                    long delay = (attempts <= MAX_RECONNECT_ATTEMPTS) ? RECONNECT_DELAY_MS : LONG_RECONNECT_DELAY_MS;
                    AppLogger.d(TAG, "Device " + name + " disconnected – reconnect attempt " + attempts + " (delay " + delay + "ms)");
                    workerHandler.postDelayed(() -> {
                        if (!activeGatts.containsKey(address) && reconnectAddresses.containsKey(address)) {
                            connectToDevice(name, address);
                        }
                    }, delay);
                } else {
                    // explicit disconnect or permanent error – do not reconnect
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
            BluetoothGattService service = gatt.getService(HR_SERVICE);
            if (service == null) {
                AppLogger.w(TAG, "Heart Rate Service not found on " + gatt.getDevice().getAddress());
                return;
            }
            BluetoothGattCharacteristic characteristic = service.getCharacteristic(HR_CHARACTERISTIC);
            if (characteristic == null) {
                AppLogger.w(TAG, "Heart Rate Measurement characteristic not found");
                return;
            }
            try {
                gatt.setCharacteristicNotification(characteristic, true);
                BluetoothGattDescriptor descriptor = characteristic.getDescriptor(CLIENT_CONFIG);
                if (descriptor != null) {
                    descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    gatt.writeDescriptor(descriptor);
                    AppLogger.d(TAG, "Enabled HR notifications for " + gatt.getDevice().getAddress());
                }
            } catch (SecurityException e) {
                AppLogger.e(TAG, "SecurityException when enabling notifications", e);
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            if (!HR_CHARACTERISTIC.equals(characteristic.getUuid())) return;
            int hr = parseHeartRate(characteristic.getValue());
            String address = gatt.getDevice().getAddress();
            String name = deviceNames.getOrDefault(address, "Unknown");
            latestHeartRates.put(name, hr);
            if (heartRateListener != null) {
                heartRateListener.onHeartRateUpdate(address, hr);
            }
        }
    };

    private int parseHeartRate(byte[] data) {
        if (data == null || data.length < 2) return 0;
        int flag = data[0] & 0xFF;
        boolean isUint16 = (flag & 0x01) != 0;
        int hr;
        if (isUint16 && data.length >= 3) {
            hr = (data[1] & 0xFF) | ((data[2] & 0xFF) << 8);
        } else {
            hr = data[1] & 0xFF;
        }
        return (hr > 0 && hr < 300) ? hr : 0;
    }
}