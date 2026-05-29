package org.ojrandom.paiesque.recording;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.ojrandom.paiesque.logging.AppLogger;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

public class PaiesqueDevice {
    private UUID uuid;                     // stable global identifier
    @Nullable
    private String bleAddress;
    private String advertisingName;
    private String manufacturer;
    private String gattModel;
    private String model;
    private String serialNumber;
    private byte[] systemId;
    private String displayName;
    @Nullable
    private String nickname;
    @Nullable
    private String group;
    private long firstSeen;
    private long lastUsed;
    private long dbId = -1;
    private transient int rssi = 0;        // not persisted

    // No-arg constructor for JSON deserialization
    private PaiesqueDevice() {
        this.uuid = UUID.randomUUID(); // temporary, will be overwritten when reading from JSON
    }

    public PaiesqueDevice(@Nullable UUID uuid, @Nullable String bleAddress,
                          @Nullable String advertisingName,
                          String manufacturer, String gattModel,
                          @Nullable String nickname, @Nullable String group,
                          long firstSeen, long lastUsed) {
        if (uuid != null) {
            this.uuid = uuid;
        } else {
            // Generate deterministic UUID using the existing method
            this.uuid = generateGlobalUuid(
                    null,                 // systemId
                    null,                 // serialNumber
                    manufacturer,
                    gattModel,
                    advertisingName
            );
        }
        this.bleAddress = bleAddress;
        this.advertisingName = advertisingName != null ? advertisingName : "";
        this.manufacturer = manufacturer != null ? manufacturer : "Unknown";
        this.gattModel = gattModel != null ? gattModel : "";
        this.model = computeModel();
        this.serialNumber = null;
        this.systemId = null;
        this.displayName = buildDisplayName();
        this.nickname = nickname;
        this.group = group;
        this.firstSeen = firstSeen;
        this.lastUsed = lastUsed;
    }

    public PaiesqueDevice(@Nullable String bleAddress, @NonNull String advertisingName) {
        this(null, bleAddress, advertisingName, "Unknown", "", null, null, System.currentTimeMillis(), System.currentTimeMillis());
    }

    public PaiesqueDevice(@NonNull String name) {
        this(null, name);
    }

    private String computeModel() {
        if (advertisingName != null && !advertisingName.isEmpty() && !advertisingName.equals("Unknown")) {
            if (manufacturer != null && !manufacturer.equals("Unknown") && advertisingName.startsWith(manufacturer + " ")) {
                return advertisingName.substring(manufacturer.length() + 1).trim();
            }
            return advertisingName;
        }
        if (gattModel != null && !gattModel.isEmpty()) {
            return gattModel;
        }
        return "Unknown";
    }

    private String buildDisplayName() {
        if (advertisingName != null && !advertisingName.isEmpty() && !advertisingName.equals("Unknown")) {
            if (manufacturer != null && !manufacturer.equals("Unknown")) {
                if (advertisingName.startsWith(manufacturer + " ")) {
                    return advertisingName;
                } else {
                    return manufacturer + " " + advertisingName;
                }
            } else {
                return advertisingName;
            }
        }
        if (manufacturer != null && !manufacturer.equals("Unknown")) {
            if (gattModel != null && !gattModel.isEmpty()) {
                return manufacturer + " " + gattModel;
            }
            return manufacturer;
        }
        return "Unknown Device";
    }

    @NonNull
    public UUID getUuid() { return uuid; }

    public String getShortId() {
        String uuidStr = uuid.toString().replace("-", "");
        return uuidStr.substring(0, 8);
    }

    @Nullable public String getBleAddress() { return bleAddress; }
    public String getAdvertisingName() { return advertisingName; }
    public String getManufacturer() { return manufacturer; }
    public String getGattModel() { return gattModel; }
    public String getModel() { return model; }
    public String getSerialNumber() { return serialNumber; }
    public byte[] getSystemId() { return systemId; }
    public String getDisplayName() { return displayName; }
    @Nullable public String getNickname() { return nickname; }
    @Nullable public String getGroup() { return group; }
    public long getFirstSeen() { return firstSeen; }
    public long getLastUsed() { return lastUsed; }
    public long getDbId() { return dbId; }
    public int getRssi() { return rssi; }

    public void setBleAddress(@Nullable String bleAddress) { this.bleAddress = bleAddress; }
    public void setAdvertisingName(String advertisingName) {
        this.advertisingName = advertisingName != null ? advertisingName : "";
        this.model = computeModel();
        this.displayName = buildDisplayName();
    }
    public void setManufacturer(String manufacturer) {
        this.manufacturer = manufacturer != null ? manufacturer : "Unknown";
        this.model = computeModel();
        this.displayName = buildDisplayName();
    }
    public void setGattModel(String gattModel) {
        this.gattModel = gattModel != null ? gattModel : "";
        this.model = computeModel();
        this.displayName = buildDisplayName();
    }
    public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }
    public void setSystemId(byte[] systemId) { this.systemId = systemId; }
    public void setNickname(@Nullable String nickname) { this.nickname = nickname; }
    public void setGroup(@Nullable String group) { this.group = group; }
    public void setLastUsed(long lastUsed) { this.lastUsed = lastUsed; }
    public void setDbId(long dbId) { this.dbId = dbId; }
    public void setRssi(int rssi) { this.rssi = rssi; }

    /**
     * Generate the stable global UUID for the device using the best available identifier.
     * This method is used when creating a new device from BLE discovery or import.
     * Hierarchy: System ID (EUI‑64) > Serial Number > Manufacturer+Model+AdvertisingName.
     */
    @NonNull
    public static UUID generateGlobalUuid(@Nullable byte[] systemId,
                                          @Nullable String serialNumber,
                                          @Nullable String manufacturer,
                                          @Nullable String model,
                                          @Nullable String advertisingName) {
        // 1. System ID (8 bytes) – most reliable
        if (systemId != null && systemId.length == 8) {
            return UUID.nameUUIDFromBytes(systemId);
        }
        // 2. Manufacturer + Model + Serial Number (if serial present)
        if (serialNumber != null && !serialNumber.isEmpty() &&
                manufacturer != null && !manufacturer.isEmpty() &&
                model != null && !model.isEmpty()) {
            String input = manufacturer + "|" + model + "|" + serialNumber;
            return UUID.nameUUIDFromBytes(input.getBytes(StandardCharsets.UTF_8));
        }
        // 3. Manufacturer + Model + Advertising Name (stable fallback)
        String advName = (advertisingName != null && !advertisingName.isEmpty()) ? advertisingName : "Unknown";
        String mfr = (manufacturer != null && !manufacturer.isEmpty()) ? manufacturer : "Unknown";
        String mdl = (model != null && !model.isEmpty()) ? model : "Unknown";
        String input = mfr + "|" + mdl + "|" + advName;
        AppLogger.w("PaiesqueDevice", "Device with no System ID or serial, using fallback UUID from " + input);
        return UUID.nameUUIDFromBytes(input.getBytes(StandardCharsets.UTF_8));
    }

    @NonNull
    public UUID computeGlobalUuid() {
        return generateGlobalUuid(systemId, serialNumber, manufacturer, model, advertisingName);
    }

    public long getRecordingDeviceId() {
        return uuid.getMostSignificantBits() & Long.MAX_VALUE;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PaiesqueDevice that = (PaiesqueDevice) o;
        return uuid.equals(that.uuid);
    }

    @Override
    public int hashCode() {
        return uuid.hashCode();
    }

    @NonNull
    @Override
    public String toString() {
        return "PaiesqueDevice{" +
                "uuid=" + uuid +
                ", displayName='" + displayName + '\'' +
                ", model='" + model + '\'' +
                ", serialNumber='" + serialNumber + '\'' +
                ", systemId=" + (systemId != null ? Arrays.toString(systemId) : "null") +
                ", dbId=" + dbId +
                '}';
    }
}