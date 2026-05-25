package org.ojrandom.paiesque.recording;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.UUID;

/**
 * Represents a device used for recording (BLE or imported from file).
 * Stored in JSON file: recording_devices.json
 */
public class PaiesqueDevice {
    @NonNull
    private final UUID internalId;
    @Nullable
    private String bleAddress;
    private String advertisingName;
    private String manufacturer;
    private String gattModel;
    private String model;          // for Health Connect
    private String displayName;    // for UI (manufacturer + advertisingName, with duplication removed)
    @Nullable
    private String nickname;
    @Nullable
    private String group;
    private long firstSeen;
    private long lastUsed;

    private PaiesqueDevice() {
        this.internalId = UUID.randomUUID();
    }

    public PaiesqueDevice(@NonNull UUID internalId, @Nullable String bleAddress,
                          @Nullable String advertisingName,
                          String manufacturer, String gattModel,
                          @Nullable String nickname, @Nullable String group,
                          long firstSeen, long lastUsed) {
        this.internalId = internalId;
        this.bleAddress = bleAddress;
        this.advertisingName = advertisingName != null ? advertisingName : "";
        this.manufacturer = manufacturer != null ? manufacturer : "Unknown";
        this.gattModel = gattModel != null ? gattModel : "";
        this.model = computeModel();
        this.displayName = buildDisplayName();
        this.nickname = nickname;
        this.group = group;
        this.firstSeen = firstSeen;
        this.lastUsed = lastUsed;
    }

    // Constructor for new BLE device (only advertising name known)
    public PaiesqueDevice(@Nullable String bleAddress, @NonNull String advertisingName) {
        this(UUID.randomUUID(), bleAddress, advertisingName, "Unknown", "",
                null, null, System.currentTimeMillis(), System.currentTimeMillis());
    }

    // Constructor for legacy device (no BLE address, only name)
    public PaiesqueDevice(@NonNull String name) {
        this(null, name);
    }

    private String computeModel() {
        if (advertisingName != null && !advertisingName.isEmpty() && !advertisingName.equals("Unknown")) {
            // Remove manufacturer prefix if present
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
        // If advertising name is known, combine with manufacturer (avoid duplication)
        if (advertisingName != null && !advertisingName.isEmpty() && !advertisingName.equals("Unknown")) {
            if (manufacturer != null && !manufacturer.equals("Unknown")) {
                // Check if advertisingName already starts with manufacturer + space
                if (advertisingName.startsWith(manufacturer + " ")) {
                    return advertisingName; // already has manufacturer prefix
                } else {
                    return manufacturer + " " + advertisingName;
                }
            } else {
                return advertisingName;
            }
        }
        // Fallback to manufacturer + gattModel or just manufacturer
        if (manufacturer != null && !manufacturer.equals("Unknown")) {
            if (gattModel != null && !gattModel.isEmpty()) {
                return manufacturer + " " + gattModel;
            }
            return manufacturer;
        }
        return "Unknown Device";
    }

    // Getters
    @NonNull
    public UUID getInternalId() { return internalId; }

    public String getShortId() {
        String uuidStr = internalId.toString().replace("-", "");
        return uuidStr.substring(0, 8);
    }

    @Nullable
    public String getBleAddress() { return bleAddress; }

    public String getAdvertisingName() { return advertisingName; }

    public String getManufacturer() { return manufacturer; }

    public String getGattModel() { return gattModel; }

    public String getModel() { return model; }

    public String getDisplayName() { return displayName; }

    @Nullable
    public String getNickname() { return nickname; }

    @Nullable
    public String getGroup() { return group; }

    public long getFirstSeen() { return firstSeen; }

    public long getLastUsed() { return lastUsed; }

    // Setters – recalc derived fields when relevant fields change
    public void setBleAddress(@Nullable String bleAddress) {
        this.bleAddress = bleAddress;
    }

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

    public void setNickname(@Nullable String nickname) { this.nickname = nickname; }

    public void setGroup(@Nullable String group) { this.group = group; }

    public void setLastUsed(long lastUsed) { this.lastUsed = lastUsed; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PaiesqueDevice that = (PaiesqueDevice) o;
        return internalId.equals(that.internalId);
    }

    @Override
    public int hashCode() { return internalId.hashCode(); }

    @NonNull
    @Override
    public String toString() {
        return "PaiesqueDevice{" +
                "internalId=" + internalId +
                ", displayName='" + displayName + '\'' +
                ", model='" + model + '\'' +
                '}';
    }

    public long getRecordingDeviceId() {
        if (bleAddress == null) return 0;
        UUID uuid = DeviceRegistry.uuidFromMac(bleAddress);
        // Mask off the sign bit to ensure a positive 63-bit value
        return uuid.getMostSignificantBits() & Long.MAX_VALUE;
    }
}