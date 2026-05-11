package org.ojrandom.paiesque.analysis;

import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.util.ArrayList;
import java.util.List;

public class TileServerConfig {
    public String name;
    public String urlTemplate;
    public boolean isDefault;
    public String apiKey;
    public List<String[]> customHeaders;

    public TileServerConfig() {
        customHeaders = new ArrayList<>();
    }

    public TileServerConfig(String name, String url, boolean isDefault) {
        this();
        this.name = name;
        this.urlTemplate = url;
        this.isDefault = isDefault;
    }

    public String getEffectiveUrl() {
        String url = urlTemplate;
        if (apiKey != null && !apiKey.isEmpty()) {
            if (url.contains("{apikey}")) {
                url = url.replace("{apikey}", apiKey);
            } else {
                char sep = url.contains("?") ? '&' : '?';
                url += sep + "apikey=" + apiKey;
            }
        }
        return url;
    }

    // JSON persistence
    public static List<TileServerConfig> load(SettingsManager sm) {
        String json = sm.getStringSetting("tile_servers", "[]");
        List<TileServerConfig> list = fromJson(json);
        if (list.isEmpty()) list = createDefaults();
        return list;
    }

    public static void save(SettingsManager sm, List<TileServerConfig> servers) {
        sm.setStringSetting("tile_servers", toJson(servers));
    }

    /**
     * Built-in tile servers: OSM Standard, OpenTopoMap (hiking), CyclOSM (cycling).
     */
    public static List<TileServerConfig> createDefaults() {
        List<TileServerConfig> list = new ArrayList<>();
        list.add(new TileServerConfig("OpenStreetMap Standard",
                "https://tile.openstreetmap.org/{z}/{x}/{y}.png", true));
        list.add(new TileServerConfig("OpenTopoMap (Hiking)",
                "https://tile.opentopomap.org/{z}/{x}/{y}.png", false));
        list.add(new TileServerConfig("CyclOSM (Cycling)",
                "https://a.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png", false));
        return list;
    }

    private static List<TileServerConfig> fromJson(String json) {
        List<TileServerConfig> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                TileServerConfig cfg = new TileServerConfig();
                cfg.name = obj.getString("name");
                cfg.urlTemplate = obj.getString("url");
                cfg.isDefault = obj.optBoolean("default", false);
                cfg.apiKey = obj.optString("apikey", null);
                JSONArray headersArr = obj.optJSONArray("headers");
                if (headersArr != null) {
                    for (int j = 0; j < headersArr.length(); j++) {
                        JSONArray pair = headersArr.getJSONArray(j);
                        cfg.customHeaders.add(new String[]{pair.getString(0), pair.getString(1)});
                    }
                }
                list.add(cfg);
            }
        } catch (Exception ignored) {}
        if (list.isEmpty()) list = createDefaults();
        return list;
    }

    private static String toJson(List<TileServerConfig> list) {
        JSONArray arr = new JSONArray();
        for (TileServerConfig cfg : list) {
            JSONObject obj = new JSONObject();
            try {
                obj.put("name", cfg.name);
                obj.put("url", cfg.urlTemplate);
                obj.put("default", cfg.isDefault);
                if (cfg.apiKey != null) obj.put("apikey", cfg.apiKey);
                JSONArray headersArr = new JSONArray();
                for (String[] header : cfg.customHeaders) {
                    JSONArray pair = new JSONArray();
                    pair.put(header[0]);
                    pair.put(header[1]);
                    headersArr.put(pair);
                }
                obj.put("headers", headersArr);
            } catch (Exception ignored) {}
            arr.put(obj);
        }
        return arr.toString();
    }
}