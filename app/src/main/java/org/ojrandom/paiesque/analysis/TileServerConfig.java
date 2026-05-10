package org.ojrandom.paiesque.analysis;

import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.XYTileSource;

import java.util.ArrayList;
import java.util.List;

public class TileServerConfig {
    public String name;
    public String urlTemplate;   // e.g. https://tile.example.com/{z}/{x}/{y}.png
    public boolean isDefault;
    public String apiKey;        // optional; if set, replaces {apikey} or appended
    public List<String[]> customHeaders; // list of {name, value} pairs

    public TileServerConfig() {
        customHeaders = new ArrayList<>();
    }

    public TileServerConfig(String name, String url, boolean isDefault) {
        this();
        this.name = name;
        this.urlTemplate = url;
        this.isDefault = isDefault;
    }

    // Replace placeholders and inject API key
    public String getEffectiveUrl() {
        String url = urlTemplate;
        if (apiKey != null && !apiKey.isEmpty()) {
            if (url.contains("{apikey}")) {
                url = url.replace("{apikey}", apiKey);
            } else {
                // Append as query parameter
                char sep = url.contains("?") ? '&' : '?';
                url += sep + "apikey=" + apiKey;
            }
        }
        return url;
    }

    // Create an osmdroid tile source from this config (headers applied later in MapHelper)
    public OnlineTileSourceBase createTileSource() {
        String url = getEffectiveUrl();
        // osmdroid requires %d tokens for zoom/x/y
        url = url.replace("{z}", "%d").replace("{x}", "%d").replace("{y}", "%d");
        return new XYTileSource(name, 0, 19, 256, ".png", new String[]{url});
    }

    // JSON persistence
    public static List<TileServerConfig> load(SettingsManager sm) {
        String json = sm.getStringSetting("tile_servers", "[]");
        return fromJson(json);
    }

    public static void save(SettingsManager sm, List<TileServerConfig> servers) {
        sm.setStringSetting("tile_servers", toJson(servers));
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
        if (list.isEmpty()) {
            list.add(new TileServerConfig("OpenStreetMap Standard",
                    "https://tile.openstreetmap.org/{z}/{x}/{y}.png", true));
        }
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