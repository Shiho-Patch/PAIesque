package org.ojrandom.paiesque.data;

public class DeviceInfo {
    private final long id;
    private final String name;
    private final String manufacturer;
    private final String identifier;

    public DeviceInfo(long id, String name, String manufacturer, String identifier) {
        this.id = id;
        this.name = name;
        this.manufacturer = manufacturer;
        this.identifier = identifier;
    }

    // Getters
    public long getId() { return id; }
    public String getName() { return name; }
    public String getManufacturer() { return manufacturer; }
    public String getIdentifier() { return identifier; }

    @Override
    public String toString() {
        return "DeviceInfo{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", manufacturer='" + manufacturer + '\'' +
                ", identifier='" + identifier + '\'' +
                '}';
    }
}