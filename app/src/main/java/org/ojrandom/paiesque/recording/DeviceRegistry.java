package org.ojrandom.paiesque.recording;

import android.content.Context;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import org.ojrandom.paiesque.logging.AppLogger;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import javax.annotation.Nullable;

public class DeviceRegistry {
    private static final String TAG = "DeviceRegistry";
    private static final String FILE_NAME = "recording_devices.json";

    private static volatile DeviceRegistry instance;
    private final File jsonFile;
    private final Gson gson;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    private final Map<UUID, PaiesqueDevice> devicesByUuid = new HashMap<>();
    private final Map<String, UUID> addressToUuid = new HashMap<>();

    private DeviceRegistryListener listener;

    public interface DeviceRegistryListener {
        void onDeviceChanged();
    }

    private DeviceRegistry(Context context) {
        this.jsonFile = new File(context.getFilesDir(), FILE_NAME);
        this.gson = new GsonBuilder().setPrettyPrinting().create();
        load();
    }

    public static DeviceRegistry getInstance(Context context) {
        if (instance == null) {
            synchronized (DeviceRegistry.class) {
                if (instance == null) {
                    instance = new DeviceRegistry(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public void setListener(DeviceRegistryListener listener) {
        this.listener = listener;
    }

    private void load() {
        lock.writeLock().lock();
        try {
            if (!jsonFile.exists()) {
                AppLogger.d(TAG, "No device registry file, starting empty");
                return;
            }
            try (FileReader reader = new FileReader(jsonFile)) {
                Type type = new TypeToken<List<PaiesqueDevice>>() {}.getType();
                List<PaiesqueDevice> list = gson.fromJson(reader, type);
                if (list != null) {
                    devicesByUuid.clear();
                    addressToUuid.clear();
                    for (PaiesqueDevice dev : list) {
                        devicesByUuid.put(dev.getUuid(), dev);
                        String addr = dev.getBleAddress();
                        if (addr != null && !addr.isEmpty()) {
                            addressToUuid.put(addr, dev.getUuid());
                        }
                    }
                }
                AppLogger.i(TAG, "Loaded " + devicesByUuid.size() + " devices from registry");
            } catch (IOException e) {
                AppLogger.e(TAG, "Failed to load device registry", e);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void save() {
        lock.readLock().lock();
        try {
            List<PaiesqueDevice> list = new ArrayList<>(devicesByUuid.values());
            try (FileWriter writer = new FileWriter(jsonFile)) {
                gson.toJson(list, writer);
                AppLogger.d(TAG, "Saved " + list.size() + " devices to registry");
            } catch (IOException e) {
                AppLogger.e(TAG, "Failed to save device registry", e);
            }
        } finally {
            lock.readLock().unlock();
        }
    }

    public void addOrUpdate(PaiesqueDevice device) {
        // Minimum requirement: BLE address and advertising name
        if (device.getBleAddress() == null || device.getBleAddress().isEmpty()) {
            AppLogger.w(TAG, "Refusing to persist device without BLE address");
            return;
        }
        if (device.getAdvertisingName() == null || device.getAdvertisingName().isEmpty()) {
            AppLogger.w(TAG, "Refusing to persist device without advertising name");
            return;
        }

        lock.writeLock().lock();
        try {
            String addr = device.getBleAddress();
            UUID existingUuidForAddress = addressToUuid.get(addr);

            // If there is already a device with this BLE address, remove it
            if (existingUuidForAddress != null && !existingUuidForAddress.equals(device.getUuid())) {
                PaiesqueDevice oldDevice = devicesByUuid.remove(existingUuidForAddress);
                if (oldDevice != null) {
                    AppLogger.d(TAG, "Replacing device with same BLE address: old UUID=" + existingUuidForAddress +
                            ", new UUID=" + device.getUuid());
                }
                addressToUuid.remove(addr);
            }

            UUID uuid = device.getUuid();
            PaiesqueDevice existing = devicesByUuid.get(uuid);
            if (existing != null) {
                // Merge fields (update existing entry)
                String oldAddress = existing.getBleAddress();
                if (device.getBleAddress() != null && !device.getBleAddress().equals(oldAddress)) {
                    if (oldAddress != null) addressToUuid.remove(oldAddress);
                    existing.setBleAddress(device.getBleAddress());
                    addressToUuid.put(device.getBleAddress(), uuid);
                }
                if (device.getAdvertisingName() != null && !device.getAdvertisingName().isEmpty()) {
                    existing.setAdvertisingName(device.getAdvertisingName());
                }
                if (device.getManufacturer() != null && !device.getManufacturer().equals("Unknown")) {
                    existing.setManufacturer(device.getManufacturer());
                }
                if (device.getGattModel() != null && !device.getGattModel().isEmpty()) {
                    existing.setGattModel(device.getGattModel());
                }
                if (device.getSerialNumber() != null && !device.getSerialNumber().isEmpty()) {
                    existing.setSerialNumber(device.getSerialNumber());
                }
                if (device.getSystemId() != null) {
                    existing.setSystemId(device.getSystemId());
                }
                if (device.getNickname() != null) existing.setNickname(device.getNickname());
                if (device.getGroup() != null) existing.setGroup(device.getGroup());
                existing.setLastUsed(System.currentTimeMillis());
                save();
            } else {
                devicesByUuid.put(uuid, device);
                device.setLastUsed(System.currentTimeMillis());
                if (device.getBleAddress() != null && !device.getBleAddress().isEmpty()) {
                    addressToUuid.put(device.getBleAddress(), uuid);
                }
                save();
            }
            if (listener != null) listener.onDeviceChanged();
        } finally {
            lock.writeLock().unlock();
        }
    }

    public List<PaiesqueDevice> getAllDevices() {
        lock.readLock().lock();
        try {
            return new ArrayList<>(devicesByUuid.values());
        } finally {
            lock.readLock().unlock();
        }
    }

    @Nullable
    public PaiesqueDevice getDeviceByUuid(UUID uuid) {
        lock.readLock().lock();
        try {
            return devicesByUuid.get(uuid);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Nullable
    public PaiesqueDevice getDeviceByBleAddress(String bleAddress) {
        lock.readLock().lock();
        try {
            UUID uuid = addressToUuid.get(bleAddress);
            return uuid != null ? devicesByUuid.get(uuid) : null;
        } finally {
            lock.readLock().unlock();
        }
    }

    public void removeDevice(UUID uuid) {
        lock.writeLock().lock();
        try {
            PaiesqueDevice dev = devicesByUuid.remove(uuid);
            if (dev != null && dev.getBleAddress() != null) {
                addressToUuid.remove(dev.getBleAddress());
            }
            save();
            if (listener != null) listener.onDeviceChanged();
        } finally {
            lock.writeLock().unlock();
        }
    }

    public static UUID uuidFromMac(String macAddress) {
        String salt = "PaiesqueSalt2025";
        String input = salt + macAddress;
        return UUID.nameUUIDFromBytes(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static UUID getUuid(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public PaiesqueDevice getOrCreateDevice(UUID uuid, @Nullable String bleAddress,
                                            String advertisingName, String manufacturer, String gattModel,
                                            String serialNumber, byte[] systemId) {
        lock.writeLock().lock();
        try {
            PaiesqueDevice existing = devicesByUuid.get(uuid);
            if (existing != null) {
                if (bleAddress != null && existing.getBleAddress() == null) existing.setBleAddress(bleAddress);
                if (advertisingName != null && !advertisingName.isEmpty()) existing.setAdvertisingName(advertisingName);
                if (manufacturer != null) existing.setManufacturer(manufacturer);
                if (gattModel != null) existing.setGattModel(gattModel);
                if (serialNumber != null) existing.setSerialNumber(serialNumber);
                if (systemId != null) existing.setSystemId(systemId);
                existing.setLastUsed(System.currentTimeMillis());
                if (bleAddress != null) addressToUuid.put(bleAddress, uuid);
                save();
                return existing;
            }
            PaiesqueDevice newDevice = new PaiesqueDevice(
                    uuid, bleAddress, advertisingName, manufacturer, gattModel, null, null,
                    System.currentTimeMillis(), System.currentTimeMillis());
            newDevice.setSerialNumber(serialNumber);
            newDevice.setSystemId(systemId);
            devicesByUuid.put(uuid, newDevice);
            if (bleAddress != null) addressToUuid.put(bleAddress, uuid);
            save();
            return newDevice;
        } finally {
            lock.writeLock().unlock();
        }
    }
}