package org.ojrandom.paiesque.analysis;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

public class MapCatalogManager {

    private static final String TAG = "MapCatalogManager";

    public static class CatalogEntry {
        public String name;
        public String provider;
        public String url;
        public long sizeBytes;
    }

    public static List<CatalogEntry> loadCatalog(Context context) throws Exception {
        List<CatalogEntry> list = new ArrayList<>();
        InputStream is = context.getAssets().open("map_catalog.json");
        BufferedReader reader = new BufferedReader(new InputStreamReader(is));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line);
        reader.close();
        JSONArray arr = new JSONArray(sb.toString());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.getJSONObject(i);
            CatalogEntry e = new CatalogEntry();
            e.name = obj.getString("name");
            e.provider = obj.optString("provider", "");
            e.url = obj.getString("url");
            e.sizeBytes = obj.optLong("size", 0);
            list.add(e);
        }
        return list;
    }

    public static long downloadFile(Context context, CatalogEntry entry) {
        // Extract file name from URL, preserving the original extension
        String fullFileName = Uri.parse(entry.url).getLastPathSegment();
        if (fullFileName == null || fullFileName.isEmpty()) {
            fullFileName = entry.name.replaceAll("[^a-zA-Z0-9_.]", "_") + ".map";
        }
        AppLogger.i(TAG, "Starting catalog download: " + entry.name + " -> " + fullFileName);
        AppLogger.d(TAG, "Download URL: " + entry.url);

        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(entry.url));
        req.setTitle("Downloading " + entry.name);
        req.setDescription("Preparing offline map...");
        req.setDestinationInExternalFilesDir(context,
                Environment.DIRECTORY_DOWNLOADS,
                fullFileName);
        req.setAllowedOverMetered(true);
        req.setAllowedOverRoaming(true);

        DownloadManager dm = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        long id = dm.enqueue(req);
        AppLogger.i(TAG, "Download enqueued with ID: " + id);
        return id;
    }
}