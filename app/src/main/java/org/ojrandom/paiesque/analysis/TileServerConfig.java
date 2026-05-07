package org.ojrandom.paiesque.analysis;

import org.ojrandom.paiesque.managers.SettingsManager;

import java.util.ArrayList;
import java.util.List;

public class TileServerConfig {
    public String name;
    public String urlTemplate;   // e.g. https://tile.openstreetmap.org/{z}/{x}/{y}.png
    public boolean isDefault;    // one per theme (light/dark)

    public TileServerConfig() {} // for JSON/deserialization

    public TileServerConfig(String name, String url, boolean isDefault) {
        this.name = name;
        this.urlTemplate = url;
        this.isDefault = isDefault;
    }

    @Override
    public String toString() { return name; }

    public String getSlug() {
        return name.toLowerCase().replaceAll("[^a-z0-9]+", "_");
    }

    // Persistence: store as JSON array in app_preferences under key "tile_servers"
    public static List<TileServerConfig> load(SettingsManager sm) {
        String json = sm.getStringSetting("tile_servers", "[]");
        // We'll parse simple JSON manually (no lib) to keep things minimal.
        // Alternatively, use org.json which is built-in.
        return fromJson(json);
    }

    public static void save(SettingsManager sm, List<TileServerConfig> servers) {
        sm.setStringSetting("tile_servers", toJson(servers));
    }

    private static List<TileServerConfig> fromJson(String json) {
        List<TileServerConfig> list = new ArrayList<>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject obj = arr.getJSONObject(i);
                TileServerConfig srv = new TileServerConfig();
                srv.name = obj.getString("name");
                srv.urlTemplate = obj.getString("url");
                srv.isDefault = obj.optBoolean("default", false);
                list.add(srv);
            }
        } catch (Exception ignore) {}
        // Ensure at least one default list
        if (list.isEmpty()) {
            list.add(new TileServerConfig("OpenStreetMap Standard",
                    "https://tile.openstreetmap.org/{z}/{x}/{y}.png", true));
            list.add(new TileServerConfig("OpenCycleMap",
                    "https://tile.thunderforest.com/cycle/{z}/{x}/{y}.png?apikey=...", false));
            list.get(0).isDefault = true;
        }
        return list;
    }

    private static String toJson(List<TileServerConfig> list) {
        org.json.JSONArray arr = new org.json.JSONArray();
        for (TileServerConfig srv : list) {
            org.json.JSONObject obj = new org.json.JSONObject();
            try {
                obj.put("name", srv.name);
                obj.put("url", srv.urlTemplate);
                obj.put("default", srv.isDefault);
            } catch (Exception e) {}
            arr.put(obj);
        }
        return arr.toString();
    }
}