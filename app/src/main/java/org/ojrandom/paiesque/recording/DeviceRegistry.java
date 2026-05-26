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
                        devicesByUuid.put(dev.getInternalId(), dev);
                        String addr = dev.getBleAddress();
                        if (addr != null && !addr.isEmpty()) {
                            addressToUuid.put(addr, dev.getInternalId());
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
            List<PaiesqueDevice> list = new ArrayList<>();
            for (PaiesqueDevice dev : devicesByUuid.values()) {
                if (dev.getBleAddress() != null) {
                    list.add(dev);
                } else {
                    AppLogger.w(TAG, "Skipping device without BLE address during save: " + dev.getDisplayName());
                }
            }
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

    @Nullable
    private PaiesqueDevice findByGlobalDeviceUuid(UUID globalUuid) {
        if (globalUuid == null) return null;
        for (PaiesqueDevice dev : devicesByUuid.values()) {
            UUID devGlobal = dev.getGlobalDeviceUuid();
            if (devGlobal != null && devGlobal.equals(globalUuid)) {
                return dev;
            }
        }
        return null;
    }

    public void addOrUpdate(PaiesqueDevice device) {
        if (device.getBleAddress() == null || device.getBleAddress().isEmpty()) {
            AppLogger.w(TAG, "Refusing to add device without BLE address: " + device.getDisplayName());
            return;
        }
        lock.writeLock().lock();
        try {
            UUID globalUuid = device.getGlobalDeviceUuid();
            PaiesqueDevice existing = null;
            if (globalUuid != null) {
                existing = findByGlobalDeviceUuid(globalUuid);
            }
            // Fallback: if not found by global UUID, try to find by advertising name + model
            // This merges stale "Unknown" entries with the correct one when serial number becomes available.
            if (existing == null && device.getSerialNumber() != null && !device.getSerialNumber().isEmpty()) {
                for (PaiesqueDevice dev : devicesByUuid.values()) {
                    if (device.getAdvertisingName().equals(dev.getAdvertisingName()) &&
                            device.getModel().equals(dev.getModel()) &&
                            (dev.getSerialNumber() == null || dev.getSerialNumber().isEmpty())) {
                        existing = dev;
                        AppLogger.d(TAG, "Found stale device to merge: " + dev.getDisplayName() + " (old UUID " + dev.getInternalId() + ")");
                        break;
                    }
                }
            }
            if (existing == null) {
                existing = devicesByUuid.get(device.getInternalId());
            }
            if (existing != null) {
                // Merge fields (preserve internalId)
                String oldAddress = existing.getBleAddress();
                if (device.getBleAddress() != null && !device.getBleAddress().equals(oldAddress)) {
                    if (oldAddress != null) addressToUuid.remove(oldAddress);
                    existing.setBleAddress(device.getBleAddress());
                    addressToUuid.put(device.getBleAddress(), existing.getInternalId());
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
                if (device.getNickname() != null) existing.setNickname(device.getNickname());
                if (device.getGroup() != null) existing.setGroup(device.getGroup());
                existing.setLastUsed(System.currentTimeMillis());
                save();
            } else {
                devicesByUuid.put(device.getInternalId(), device);
                device.setLastUsed(System.currentTimeMillis());
                if (device.getBleAddress() != null && !device.getBleAddress().isEmpty()) {
                    addressToUuid.put(device.getBleAddress(), device.getInternalId());
                }
                save();
            }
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

    public PaiesqueDevice getDeviceByUuid(UUID uuid) {
        lock.readLock().lock();
        try {
            return devicesByUuid.get(uuid);
        } finally {
            lock.readLock().unlock();
        }
    }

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
        } finally {
            lock.writeLock().unlock();
        }
    }

    public static UUID uuidFromName(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static UUID uuidFromMac(String macAddress) {
        String salt = "PaiesqueSalt2025";
        String input = salt + macAddress;
        return UUID.nameUUIDFromBytes(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public PaiesqueDevice getOrCreateDevice(UUID uuid, @Nullable String bleAddress,
                                            String advertisingName, String manufacturer, String gattModel) {
        lock.writeLock().lock();
        try {
            PaiesqueDevice existing = devicesByUuid.get(uuid);
            if (existing != null) {
                if (bleAddress != null && existing.getBleAddress() == null) existing.setBleAddress(bleAddress);
                if (advertisingName != null && !advertisingName.isEmpty()) existing.setAdvertisingName(advertisingName);
                if (manufacturer != null) existing.setManufacturer(manufacturer);
                if (gattModel != null) existing.setGattModel(gattModel);
                existing.setLastUsed(System.currentTimeMillis());
                if (bleAddress != null) addressToUuid.put(bleAddress, uuid);
                save();
                return existing;
            }
            PaiesqueDevice newDevice = new PaiesqueDevice(
                    uuid, bleAddress, advertisingName, manufacturer, gattModel, null, null,
                    System.currentTimeMillis(), System.currentTimeMillis());
            devicesByUuid.put(uuid, newDevice);
            if (bleAddress != null) addressToUuid.put(bleAddress, uuid);
            save();
            return newDevice;
        } finally {
            lock.writeLock().unlock();
        }
    }
}