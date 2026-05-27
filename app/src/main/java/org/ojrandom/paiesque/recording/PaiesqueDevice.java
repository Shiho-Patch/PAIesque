package org.ojrandom.paiesque.recording;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.UUID;

public class PaiesqueDevice {
    @NonNull
    private final UUID internalId;
    @Nullable
    private String bleAddress;
    private String advertisingName;
    private String manufacturer;
    private String gattModel;
    private String model;
    private String serialNumber;
    private String displayName;
    @Nullable
    private String nickname;
    @Nullable
    private String group;
    private long firstSeen;
    private long lastUsed;
    private long dbId = -1;  // local database auto-increment ID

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
        this.serialNumber = null;
        this.displayName = buildDisplayName();
        this.nickname = nickname;
        this.group = group;
        this.firstSeen = firstSeen;
        this.lastUsed = lastUsed;
    }

    public PaiesqueDevice(@Nullable String bleAddress, @NonNull String advertisingName) {
        this(UUID.randomUUID(), bleAddress, advertisingName, "Unknown", "", null, null, System.currentTimeMillis(), System.currentTimeMillis());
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

    @NonNull public UUID getInternalId() { return internalId; }
    public String getShortId() {
        String uuidStr = internalId.toString().replace("-", "");
        return uuidStr.substring(0, 8);
    }
    @Nullable public String getBleAddress() { return bleAddress; }
    public String getAdvertisingName() { return advertisingName; }
    public String getManufacturer() { return manufacturer; }
    public String getGattModel() { return gattModel; }
    public String getModel() { return model; }
    public String getSerialNumber() { return serialNumber; }
    public String getDisplayName() { return displayName; }
    @Nullable public String getNickname() { return nickname; }
    @Nullable public String getGroup() { return group; }
    public long getFirstSeen() { return firstSeen; }
    public long getLastUsed() { return lastUsed; }
    public long getDbId() { return dbId; }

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
    public void setNickname(@Nullable String nickname) { this.nickname = nickname; }
    public void setGroup(@Nullable String group) { this.group = group; }
    public void setLastUsed(long lastUsed) { this.lastUsed = lastUsed; }
    public void setDbId(long dbId) { this.dbId = dbId; }

    @Nullable
    public UUID getGlobalDeviceUuid() {
        if (serialNumber != null && !serialNumber.isEmpty() && manufacturer != null && model != null) {
            String input = manufacturer + "|" + model + "|" + serialNumber;
            return UUID.nameUUIDFromBytes(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } else if (manufacturer != null && model != null && advertisingName != null && !advertisingName.isEmpty()) {
            String input = manufacturer + "|" + model + "|" + advertisingName;
            return UUID.nameUUIDFromBytes(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return null;
    }

    public long getRecordingDeviceId() {
        UUID uuid = getGlobalDeviceUuid();
        if (uuid == null) return 0;
        return uuid.getMostSignificantBits() & Long.MAX_VALUE;
    }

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
                ", serialNumber='" + serialNumber + '\'' +
                ", dbId=" + dbId +
                '}';
    }
}