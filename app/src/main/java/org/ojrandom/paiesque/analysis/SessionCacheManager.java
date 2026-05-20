package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import androidx.documentfile.provider.DocumentFile;

import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.recording.DeviceRegistry;
import org.ojrandom.paiesque.recording.PaiesqueDevice;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SessionCacheManager {

    private static final String TAG = "SessionCacheManager";
    private static final int MAX_SAMPLES = 100_000;

    private final Context appContext;
    private final Uri folderUri;
    private final File cacheFile;
    private final AnalysisCacheDbHelper cacheDb;

    private final List<CacheEntry> cacheEntries = new ArrayList<>();
    private final Map<UUID, PaiesqueDevice> temporaryDevices = new HashMap<>();
    private final Map<UUID, List<String>> temporaryDeviceFiles = new HashMap<>();

    public interface SessionLoadListener {
        void onDevicesReady(List<PaiesqueDevice> devices);
        void onLoadProgress(int current, int total);
        void onLoadComplete(List<RecordSample> samples, long startMs, long endMs);
        void onError(String message);
    }

    public SessionCacheManager(Context context, Uri folderUri, File cacheFile, AnalysisCacheDbHelper cacheDb) {
        this.appContext = context.getApplicationContext();
        this.folderUri = folderUri;
        this.cacheFile = cacheFile;
        this.cacheDb = cacheDb;
    }

    // ========== Public API ==========

    public void scanAndLoadDevices(SessionLoadListener listener) {
        loadCache();
        Map<String, Long> currentFiles = scanFolder();

        // Remove cache entries for missing files
        cacheEntries.removeIf(e -> !currentFiles.containsKey(e.filename));

        temporaryDevices.clear();
        temporaryDeviceFiles.clear();

        // Process each file
        for (Map.Entry<String, Long> entry : currentFiles.entrySet()) {
            String name = entry.getKey();
            long lm = entry.getValue();
            CacheEntry existing = findEntry(name);

            ProcessResult result = processFile(name, lm);
            if (result == null) continue;

            if (result.isTemporary) {
                temporaryDevices.put(result.deviceUuid, result.tempDevice);
                temporaryDeviceFiles.computeIfAbsent(result.deviceUuid, k -> new ArrayList<>()).add(name);
            } else {
                if (existing != null) {
                    existing.deviceUuid = result.deviceUuid.toString();
                    existing.deviceName = result.deviceName;
                    existing.firstTimestamp = result.firstTimestamp;
                    existing.lastModified = lm;
                } else {
                    cacheEntries.add(new CacheEntry(name, result.deviceName, result.deviceUuid.toString(),
                            result.firstTimestamp, lm));
                }
            }
        }

        saveCache();

        // Build device list: persisted + temporary
        Set<UUID> allDeviceUuids = new HashSet<>();
        Map<UUID, PaiesqueDevice> deviceMap = new HashMap<>();

        DeviceRegistry registry = DeviceRegistry.getInstance(appContext);
        for (CacheEntry e : cacheEntries) {
            try {
                UUID uuid = UUID.fromString(e.deviceUuid);
                PaiesqueDevice dev = registry.getDeviceByUuid(uuid);
                if (dev != null) {
                    allDeviceUuids.add(uuid);
                    deviceMap.put(uuid, dev);
                } else {
                    AppLogger.w(TAG, "Device " + e.deviceUuid + " not in registry, removing cache entry for " + e.filename);
                    cacheDb.deleteFile(e.filename);
                }
            } catch (IllegalArgumentException ignored) {}
        }

        for (Map.Entry<UUID, PaiesqueDevice> entry : temporaryDevices.entrySet()) {
            allDeviceUuids.add(entry.getKey());
            deviceMap.put(entry.getKey(), entry.getValue());
        }

        List<PaiesqueDevice> sortedDevices = new ArrayList<>(deviceMap.values());
        sortedDevices.sort((a, b) -> {
            long timeA = getLatestTimestampForDevice(a.getInternalId());
            long timeB = getLatestTimestampForDevice(b.getInternalId());
            return Long.compare(timeB, timeA);
        });

        listener.onDevicesReady(sortedDevices);
    }

    public void loadSessions(PaiesqueDevice device, long startTime, long endTime, SessionLoadListener listener) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            try {
                UUID deviceUuid = device.getInternalId();
                AppLogger.d(TAG, "loadSessions called for device: " + device.getDisplayName() + " UUID=" + deviceUuid +
                        ", startTime=" + startTime + ", endTime=" + endTime);

                List<SessionSource> sources = new ArrayList<>();

                // Add persisted files
                for (CacheEntry e : cacheEntries) {
                    if (e.deviceUuid != null && e.deviceUuid.equals(deviceUuid.toString())) {
                        sources.add(new SessionSource(e.filename, e.lastModified, false));
                    }
                }

                // Add temporary files for this device
                List<String> tempFiles = temporaryDeviceFiles.get(deviceUuid);
                if (tempFiles != null) {
                    for (String filename : tempFiles) {
                        sources.add(new SessionSource(filename, 0, true));
                    }
                    AppLogger.d(TAG, "loadSessions: found " + tempFiles.size() + " temporary files for device " + device.getDisplayName());
                } else {
                    AppLogger.d(TAG, "loadSessions: no temporary files for device " + device.getDisplayName());
                }

                if (sources.isEmpty()) {
                    AppLogger.d(TAG, "loadSessions: no sources found for device " + device.getDisplayName());
                    listener.onLoadComplete(null, 0, 0);
                    return;
                }

                List<RecordSample> allSamples = new ArrayList<>();
                int total = sources.size();
                int processed = 0;
                int totalSamples = 0;

                for (SessionSource src : sources) {
                    if (src.isTemporary) {
                        // Parse directly from file with the requested time range
                        SessionData data = loadSessionFromFile(src.filename, startTime, endTime);
                        if (data != null && data.samples != null && !data.samples.isEmpty()) {
                            allSamples.addAll(data.samples);
                            totalSamples += data.samples.size();
                            AppLogger.d(TAG, "Loaded " + data.samples.size() + " samples from temporary file " + src.filename + " in range");
                        } else {
                            AppLogger.w(TAG, "No samples loaded from temporary file " + src.filename + " in range");
                        }
                    } else {
                        // Check cache
                        if (cacheDb.isFileCached(src.filename, src.lastModified)) {
                            List<RecordSample> cached = cacheDb.getPoints(src.filename, startTime, endTime);
                            allSamples.addAll(cached);
                            totalSamples += cached.size();
                            AppLogger.d(TAG, "Loaded " + cached.size() + " cached samples from " + src.filename);
                        } else {
                            SessionData data = loadSessionFromFile(src.filename, startTime, endTime);
                            if (data != null && data.samples != null && !data.samples.isEmpty()) {
                                cacheDb.insertFile(src.filename, src.lastModified, data.samples, deviceUuid.toString());
                                allSamples.addAll(data.samples);
                                totalSamples += data.samples.size();
                                AppLogger.d(TAG, "Loaded and cached " + data.samples.size() + " samples from " + src.filename);
                            } else {
                                AppLogger.w(TAG, "Failed to load samples from " + src.filename);
                            }
                        }
                    }
                    processed++;
                    listener.onLoadProgress(processed, total);
                    if (totalSamples > MAX_SAMPLES) break;
                }

                if (allSamples.isEmpty()) {
                    AppLogger.d(TAG, "loadSessions: no samples in range for device " + device.getDisplayName());
                    listener.onLoadComplete(null, 0, 0);
                    return;
                }

                Collections.sort(allSamples, Comparator.comparingLong(s -> s.timestampUtcMillis));
                long startMs = allSamples.get(0).timestampUtcMillis;
                long endMs = allSamples.get(allSamples.size() - 1).timestampUtcMillis;
                AppLogger.d(TAG, "Loaded " + allSamples.size() + " samples for device " + device.getDisplayName() +
                        ", time range " + startMs + " to " + endMs);
                listener.onLoadComplete(allSamples, startMs, endMs);

            } catch (Exception e) {
                AppLogger.e(TAG, "loadSessions error", e);
                listener.onError("Error loading data");
            } finally {
                executor.shutdown();
            }
        });
    }

    // ========== Helper classes ==========

    private static class SessionSource {
        final String filename;
        final long lastModified;
        final boolean isTemporary;
        SessionSource(String filename, long lastModified, boolean isTemporary) {
            this.filename = filename;
            this.lastModified = lastModified;
            this.isTemporary = isTemporary;
        }
    }

    private static class SessionData {
        final List<RecordSample> samples;
        final String deviceUuid;
        SessionData(List<RecordSample> samples, String deviceUuid) {
            this.samples = samples;
            this.deviceUuid = deviceUuid;
        }
    }

    private static class ProcessResult {
        final boolean isTemporary;
        final UUID deviceUuid;
        final String deviceName;
        final long firstTimestamp;
        final PaiesqueDevice tempDevice;
        ProcessResult(boolean isTemporary, UUID deviceUuid, String deviceName, long firstTimestamp, PaiesqueDevice tempDevice) {
            this.isTemporary = isTemporary;
            this.deviceUuid = deviceUuid;
            this.deviceName = deviceName;
            this.firstTimestamp = firstTimestamp;
            this.tempDevice = tempDevice;
        }
    }


    /**
     * Processes a single file (CSV or GPX) to determine if it represents a valid session.
     * - CSV files: ignored if no short_id or orphaned short_id (not cached, not shown).
     * - GPX files: NEVER deleted. Unmatched UUIDs become temporary devices (in‑memory only).
     * - No file is ever deleted automatically.
     */
    private ProcessResult processFile(String filename, long lastModified) {
        // Check if we already have a cache entry for this file with the same lastModified
        CacheEntry cached = findCacheEntry(filename);
        if (cached != null && cached.lastModified == lastModified && cached.deviceUuid != null) {
            // Reuse cached data without parsing the file
            AppLogger.d(TAG, "Using cached data for " + filename);
            try {
                UUID uuid = UUID.fromString(cached.deviceUuid);
                // Note: we don't have the device object here, but we can create a temporary one if needed.
                // However, the cached entry implies the device exists in registry.
                return new ProcessResult(false, uuid, cached.deviceName, cached.firstTimestamp, null);
            } catch (IllegalArgumentException e) {
                AppLogger.w(TAG, "Invalid UUID in cache for " + filename);
                // Fall through to parse
            }
        }

        // Otherwise, parse the file as before
        String base = stripExtension(filename);
        // Try CSV first
        DocumentFile csvFile = findFile(base + ".csv");
        if (csvFile != null) {
            try (InputStream is = appContext.getContentResolver().openInputStream(csvFile.getUri())) {
                if (is != null) {
                    CsvReader reader = new CsvReader();
                    CsvReader.ParsedResult result = reader.parseWithUuid(is);
                    if (result.deviceUuid != null && !result.samples.isEmpty()) {
                        DeviceRegistry registry = DeviceRegistry.getInstance(appContext);
                        PaiesqueDevice device = findDeviceByShortId(registry, result.deviceUuid);
                        if (device != null) {
                            long firstTs = result.samples.get(0).timestampUtcMillis;
                            DocumentFile gpxFile = findFile(base + ".gpx");
                            if (gpxFile != null && gpxFile.exists()) {
                                // GPX exists, fall through
                            } else {
                                // CSV-only session
                                return new ProcessResult(false, device.getInternalId(), device.getDisplayName(), firstTs, null);
                            }
                        } else {
                            // Orphaned short_id – ignore
                            AppLogger.d(TAG, "Ignoring orphaned CSV (short_id " + result.deviceUuid + "): " + filename);
                            return null;
                        }
                    } else {
                        // CSV without short_id – ignore
                        AppLogger.d(TAG, "Ignoring CSV without short_id: " + filename);
                        return null;
                    }
                }
            } catch (java.io.FileNotFoundException | IllegalArgumentException e) {
                AppLogger.d(TAG, "CSV not found or invalid for " + filename + ", will try GPX");
            } catch (Exception e) {
                AppLogger.e(TAG, "Error parsing CSV " + filename, e);
            }
        }

        // No valid CSV (or CSV exists but GPX also exists) – try GPX
        if (filename.toLowerCase().endsWith(".gpx")) {
            DocumentFile gpxFile = findFile(filename);
            if (gpxFile != null) {
                try (InputStream is = appContext.getContentResolver().openInputStream(gpxFile.getUri())) {
                    if (is != null) {
                        GpxReader.Result result = GpxReader.parse(is);
                        if (result.samples != null && !result.samples.isEmpty()) {
                            UUID uuid = null;
                            if (result.deviceUuid != null) {
                                try {
                                    uuid = UUID.fromString(result.deviceUuid);
                                } catch (IllegalArgumentException ignored) {}
                            }
                            if (uuid != null) {
                                DeviceRegistry registry = DeviceRegistry.getInstance(appContext);
                                PaiesqueDevice device = registry.getDeviceByUuid(uuid);
                                if (device != null) {
                                    // Persisted device found – valid session
                                    return new ProcessResult(false, device.getInternalId(), device.getDisplayName(), result.startTime, null);
                                } else {
                                    // UUID not in registry – keep as temporary device
                                    PaiesqueDevice tempDevice = new PaiesqueDevice(uuid, null, result.deviceName, "Unknown", "", null, null, System.currentTimeMillis(), System.currentTimeMillis());
                                    return new ProcessResult(true, uuid, result.deviceName, result.startTime, tempDevice);
                                }
                            } else {
                                // No UUID in GPX – keep as temporary device
                                String devName = result.deviceName != null ? result.deviceName : "Unknown GPX";
                                UUID tempUuid = UUID.nameUUIDFromBytes(devName.getBytes());
                                PaiesqueDevice tempDevice = new PaiesqueDevice(tempUuid, null, devName, "Unknown", "", null, null, System.currentTimeMillis(), System.currentTimeMillis());
                                return new ProcessResult(true, tempUuid, devName, result.startTime, tempDevice);
                            }
                        }
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error parsing GPX " + filename, e);
                }
            }
        }

        // Not a GPX, or no data – ignore
        return null;
    }

    private CacheEntry findCacheEntry(String filename) {
        for (CacheEntry e : cacheEntries) {
            if (e.filename.equals(filename)) {
                return e;
            }
        }
        return null;
    }

    private SessionData loadSessionFromFile(String filename, long startTime, long endTime) {
        String base = stripExtension(filename);
        // Try CSV first
        DocumentFile csvFile = findFile(base + ".csv");
        if (csvFile != null) {
            try (InputStream is = appContext.getContentResolver().openInputStream(csvFile.getUri())) {
                if (is != null) {
                    CsvReader reader = new CsvReader();
                    CsvReader.ParsedResult result = reader.parseWithUuid(is);
                    if (result.deviceUuid != null && !result.samples.isEmpty()) {
                        List<RecordSample> filtered = filterSamplesByTime(result.samples, startTime, endTime);
                        return new SessionData(filtered, result.deviceUuid);
                    }
                }
            } catch (java.io.FileNotFoundException | IllegalArgumentException e) {
                // CSV file does not exist or URI is invalid – normal for GPX‑only sessions, ignore
                AppLogger.d(TAG, "CSV not found or invalid for " + filename + ", will try GPX");
            } catch (Exception e) {
                AppLogger.e(TAG, "Failed to parse CSV " + filename, e);
            }
        }
        // Fallback to GPX
        DocumentFile gpxFile = findFile(filename);
        if (gpxFile != null && filename.toLowerCase().endsWith(".gpx")) {
            try (InputStream is = appContext.getContentResolver().openInputStream(gpxFile.getUri())) {
                if (is != null) {
                    GpxReader.Result result = GpxReader.parse(is);
                    if (result.samples != null && !result.samples.isEmpty()) {
                        List<RecordSample> filtered = filterSamplesByTime(result.samples, startTime, endTime);
                        return new SessionData(filtered, result.deviceUuid);
                    }
                }
            } catch (Exception e) {
                AppLogger.e(TAG, "Failed to parse GPX " + filename, e);
            }
        }
        return null;
    }

    private List<RecordSample> filterSamplesByTime(List<RecordSample> samples, long start, long end) {
        List<RecordSample> filtered = new ArrayList<>();
        for (RecordSample s : samples) {
            if (s.timestampUtcMillis >= start && s.timestampUtcMillis <= end) {
                filtered.add(s);
            }
        }
        return filtered;
    }

    private PaiesqueDevice findDeviceByShortId(DeviceRegistry registry, String shortId) {
        for (PaiesqueDevice dev : registry.getAllDevices()) {
            if (dev.getShortId().equals(shortId)) {
                return dev;
            }
        }
        return null;
    }

    private long getLatestTimestampForDevice(UUID uuid) {
        long latest = 0;
        for (CacheEntry e : cacheEntries) {
            if (e.deviceUuid != null && e.deviceUuid.equals(uuid.toString())) {
                if (e.firstTimestamp > latest) latest = e.firstTimestamp;
            }
        }
        return latest;
    }

    // ========== Cache persistence ==========

    private void loadCache() {
        cacheEntries.clear();
        if (!cacheFile.exists()) return;
        try (FileInputStream fis = new FileInputStream(cacheFile)) {
            byte[] bytes = new byte[(int) cacheFile.length()];
            fis.read(bytes);
            JSONArray arr = new JSONArray(new String(bytes, "UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                String filename = obj.getString("filename");
                cacheEntries.add(new CacheEntry(
                        filename,
                        obj.optString("deviceName", ""),
                        obj.optString("deviceUuid", null),
                        obj.optLong("firstTimestamp", 0),
                        obj.optLong("lastModified", 0)
                ));
            }
        } catch (Exception e) {
            AppLogger.w(TAG, "Failed to load cache", e);
        }
    }

    private void saveCache() {
        try {
            JSONArray arr = new JSONArray();
            for (CacheEntry e : cacheEntries) {
                JSONObject obj = new JSONObject();
                obj.put("filename", e.filename);
                obj.put("deviceName", e.deviceName);
                if (e.deviceUuid != null) obj.put("deviceUuid", e.deviceUuid);
                obj.put("firstTimestamp", e.firstTimestamp);
                obj.put("lastModified", e.lastModified);
                arr.put(obj);
            }
            try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
                fos.write(arr.toString(2).getBytes("UTF-8"));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to save cache", e);
        }
    }

    // ========== File system helpers ==========

    private Map<String, Long> scanFolder() {
        Map<String, Long> files = new HashMap<>();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                folderUri, DocumentsContract.getTreeDocumentId(folderUri));
        try (Cursor c = appContext.getContentResolver().query(childrenUri,
                new String[]{
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED
                }, null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String name = c.getString(0);
                    long lm = c.getLong(1);
                    if (name != null) files.put(name, lm);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "scanFolder error", e);
        }
        return files;
    }

    private CacheEntry findEntry(String filename) {
        for (CacheEntry e : cacheEntries) {
            if (e.filename.equals(filename)) return e;
        }
        return null;
    }

    private DocumentFile findFile(String filename) {
        try {
            return DocumentFile.fromSingleUri(appContext,
                    DocumentsContract.buildDocumentUriUsingTree(folderUri,
                            DocumentsContract.getTreeDocumentId(folderUri) + "/" + filename));
        } catch (Exception e) {
            // File not found is normal
            return null;
        }
    }

    private String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    // ========== Inner data class ==========

    static class CacheEntry {
        final String filename;
        String deviceName;
        String deviceUuid;
        long firstTimestamp;
        long lastModified;
        CacheEntry(String filename, String deviceName, String deviceUuid, long firstTimestamp, long lastModified) {
            this.filename = filename;
            this.deviceName = deviceName;
            this.deviceUuid = deviceUuid;
            this.firstTimestamp = firstTimestamp;
            this.lastModified = lastModified;
        }
    }

    // ========== Public method for date query ==========

    public Set<LocalDate> getDatesWithDataForDevice(UUID deviceUuid) {
        Set<LocalDate> dates = new HashSet<>();
        // Check persisted cache entries
        for (CacheEntry e : cacheEntries) {
            if (e.deviceUuid != null && e.deviceUuid.equals(deviceUuid.toString()) && e.firstTimestamp > 0) {
                LocalDate date = Instant.ofEpochMilli(e.firstTimestamp)
                        .atZone(ZoneId.systemDefault()).toLocalDate();
                dates.add(date);
            }
        }
        // Check temporary files for this device
        List<String> tempFiles = temporaryDeviceFiles.get(deviceUuid);
        if (tempFiles != null) {
            for (String filename : tempFiles) {
                // Parse the file to get first timestamp (we already have it in tempDeviceFiles? No, we need to extract)
                // To avoid re-parsing, we could store firstTimestamp per temporary file when scanning.
                // For simplicity, we parse the file again (it's a small set of temporary files).
                DocumentFile file = findFile(filename);
                if (file != null) {
                    try (InputStream is = appContext.getContentResolver().openInputStream(file.getUri())) {
                        if (is != null) {
                            if (filename.toLowerCase().endsWith(".csv")) {
                                CsvReader reader = new CsvReader();
                                CsvReader.ParsedResult result = reader.parseWithUuid(is);
                                if (!result.samples.isEmpty()) {
                                    long ts = result.samples.get(0).timestampUtcMillis;
                                    LocalDate date = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate();
                                    dates.add(date);
                                }
                            } else if (filename.toLowerCase().endsWith(".gpx")) {
                                GpxReader.Result result = GpxReader.parse(is);
                                if (!result.samples.isEmpty()) {
                                    long ts = result.samples.get(0).timestampUtcMillis;
                                    LocalDate date = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate();
                                    dates.add(date);
                                }
                            }
                        }
                    } catch (Exception e) {
                        AppLogger.w(TAG, "Failed to parse temporary file for date: " + filename, e);
                    }
                }
            }
        }
        return dates;
    }

    public void clearTemporaryDevices() {
        temporaryDevices.clear();
        temporaryDeviceFiles.clear();
        AppLogger.d(TAG, "Cleared all temporary devices");
    }
}