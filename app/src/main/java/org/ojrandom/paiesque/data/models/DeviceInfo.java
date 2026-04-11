package org.ojrandom.paiesque.data.models;

public class DeviceInfo {
    private final long id;
    private final String name;         // device.model (or "Unknown")
    private final String manufacturer; // device.manufacturer (or "Unknown")
    private final String model;        // device.model (raw)
    private final int type;            // device.type (1=watch, 2=phone, 3=chest_strap, etc.)
    private final String packageName;  // dataOrigin.packageName

    public DeviceInfo(long id, String name, String manufacturer, String model,
                      int type, String packageName) {
        this.id = id;
        this.name = name;
        this.manufacturer = manufacturer;
        this.model = model;
        this.type = type;
        this.packageName = packageName;
    }

    public long getId() { return id; }
    public String getName() { return name; }
    public String getManufacturer() { return manufacturer; }
    public String getModel() { return model; }
    public int getType() { return type; }
    public String getPackageName() { return packageName; }

    /**
     * Display name for UI: "Manufacturer Model"
     */
    public String getDisplayName() {
        String normalizedManufacturer = normalizeString(manufacturer);
        String normalizedModel = normalizeString(model);

        if (normalizedManufacturer.equals("Unknown") && normalizedModel.equals("Unknown")) {
            return "Unknown";
        } else if (normalizedManufacturer.equals("Unknown")) {
            return "Unknown " + normalizedModel;
        } else if (normalizedModel.equals("Unknown")) {
            return normalizedManufacturer + " Unknown";
        } else {
            return normalizedManufacturer + " " + normalizedModel;
        }
    }

    private String normalizeString(String s) {
        if (s == null) return "Unknown";
        return s.trim().replaceAll("\\s+", " ");
    }

    @Override
    public String toString() {
        return "DeviceInfo{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", manufacturer='" + manufacturer + '\'' +
                ", model='" + model + '\'' +
                ", type=" + type +
                ", packageName='" + packageName + '\'' +
                '}';
    }
}