package org.ojrandom.paiesque.data.models;

public class DeviceInfo {
    private final long id;
    private final String name;         // device.model (or "Unknown")
    private final String manufacturer; // device.manufacturer (or "Unknown")
    private final String model;        // device.model (raw)
    private final int type;            // device.type (1=watch, 2=phone, 3=chest_strap, etc.)
    private final String packageName;  // dataOrigin.packageName
    private final String identifier;   // manufacturer|model|type

    public DeviceInfo(long id, String name, String manufacturer, String model,
                      int type, String packageName, String identifier) {
        this.id = id;
        this.name = name;
        this.manufacturer = manufacturer;
        this.model = model;
        this.type = type;
        this.packageName = packageName;
        this.identifier = identifier;
    }

    public long getId() { return id; }
    public String getName() { return name; }
    public String getManufacturer() { return manufacturer; }
    public String getModel() { return model; }
    public int getType() { return type; }
    public String getPackageName() { return packageName; }
    public String getIdentifier() { return identifier; }

    /**
     * Display name for UI: "Manufacturer Model"
     * No guessing, exactly what Health Connect provided
     */
    public String getDisplayName() {
        if (manufacturer.equals("Unknown") && model.equals("Unknown")) {
            return "Unknown";
        } else if (manufacturer.equals("Unknown")) {
            return "Unknown " + model;
        } else if (model.equals("Unknown")) {
            return manufacturer + " Unknown";
        } else {
            return manufacturer + " " + model;
        }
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
                ", identifier='" + identifier + '\'' +
                '}';
    }
}