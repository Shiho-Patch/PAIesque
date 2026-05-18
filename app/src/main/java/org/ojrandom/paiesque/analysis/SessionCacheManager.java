package org.ojrandom.paiesque.analysis;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import androidx.documentfile.provider.DocumentFile;

import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.recording.DeviceRegistry;
import org.ojrandom.paiesque.recording.PaiesqueDevice;

import java.io.*;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.Executors;

/**
 * Handles all session file scanning, caching, parsing and loading.
 * Kept completely independent from UI/Activity.
 */
public class SessionCacheManager {

    private static final String TAG = "SessionCacheManager";
    private static final int MAX_SAMPLES = 100_000;

    private final Context appContext;
    private final Uri folderUri;
    private final AnalysisCacheDbHelper cacheDb;
    private final File cacheFile;

    private final List<CacheEntry> cacheEntries = new ArrayList<>();

    public interface SessionLoadListener {
        void onDevicesReady(List<PaiesqueDevice> devices);  // CHANGED: returns PaiesqueDevice list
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

    // --- Public API ---

    /**
     * Scan the recorded sessions folder and return the list of available devices
     * via listener.onDevicesReady(). Must be called from a background thread.
     */
    public void scanAndLoadDevices(SessionLoadListener listener) {
        try {
            loadCache();
            Map<String, Long> currentFiles = scanFolder();

            // remove entries for missing files
            cacheEntries.removeIf(e -> !currentFiles.containsKey(e.filename));

            // add / update entries for all files
            for (Map.Entry<String, Long> entry : currentFiles.entrySet()) {
                String name = entry.getKey();
                long lm = entry.getValue();
                CacheEntry existing = findEntry(name);
                if (existing != null && existing.lastModified == lm && existing.firstTimestamp > 0)
                    continue;
                if (existing != null) cacheEntries.remove(existing);

                if (name.toLowerCase().endsWith(".gpx")) {
                    parseGpxHeader(name, lm, existing);
                } else if (name.toLowerCase().endsWith(".csv")) {
                    parseCsvHeader(name, lm, existing);
                }
            }

            saveCache();

            // clean cache database
            cacheDb.deleteOrphanedFiles(new ArrayList<>(currentFiles.keySet()));

            // build device list sorted by most recent recording first
            Map<UUID, Long> latestPerDevice = new HashMap<>();
            for (CacheEntry e : cacheEntries) {
                if (e.deviceUuid != null) {
                    UUID uuid = UUID.fromString(e.deviceUuid);
                    Long cur = latestPerDevice.get(uuid);
                    if (cur == null || e.firstTimestamp > cur) {
                        latestPerDevice.put(uuid, e.firstTimestamp);
                    }
                }
            }

            // Convert to PaiesqueDevice list
            DeviceRegistry registry = DeviceRegistry.getInstance(appContext);
            List<PaiesqueDevice> devices = new ArrayList<>();
            for (UUID uuid : latestPerDevice.keySet()) {
                PaiesqueDevice dev = registry.getDeviceByUuid(uuid);
                if (dev == null) {
                    String displayName = findDeviceNameByUuid(uuid);
                    // Create device with the correct UUID using registry method
                    dev = registry.getOrCreateDevice(uuid, null, displayName, "Unknown", "");
                }
                devices.add(dev);
            }
            // Sort by most recent
            devices.sort((a, b) -> Long.compare(
                    latestPerDevice.getOrDefault(b.getInternalId(), 0L),
                    latestPerDevice.getOrDefault(a.getInternalId(), 0L)));

            listener.onDevicesReady(devices);

        } catch (Exception e) {
            AppLogger.e(TAG, "scanAndLoadDevices failed", e);
            listener.onError("Error scanning folder");
        }
    }

    // Helper to find display name for a UUID from cache entries
    private String findDeviceNameByUuid(UUID uuid) {
        for (CacheEntry e : cacheEntries) {
            if (uuid.toString().equals(e.deviceUuid)) {
                // Use device name from first entry (assuming consistent)
                return e.deviceName;
            }
        }
        return "Unknown Device";
    }

    private void parseGpxHeader(String filename, long lastModified, CacheEntry existing) {
        try (InputStream is = openInputStream(filename)) {
            if (is == null) return;
            GpxReader.Result result = GpxReader.parse(is);
            String deviceName = result.deviceName;
            String deviceUuid = result.deviceUuid;
            long firstTime = result.startTime;
            if (existing != null) {
                existing.deviceName = deviceName;
                existing.deviceUuid = deviceUuid;
                existing.firstTimestamp = firstTime;
                existing.lastModified = lastModified;
            } else {
                cacheEntries.add(new CacheEntry(filename, deviceName, deviceUuid, firstTime, lastModified));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to parse GPX header " + filename, e);
        }
    }

    private void parseCsvHeader(String filename, long lastModified, CacheEntry existing) {
        try (InputStream is = openInputStream(filename)) {
            if (is == null) return;
            CsvReader.ParsedResult result = CsvReader.parseWithUuid(is);
            String deviceUuid = result.deviceUuid;
            String deviceName = "CSV Import"; // fallback
            long firstTime = result.samples.isEmpty() ? 0 : result.samples.get(0).timestampUtcMillis;
            if (deviceUuid == null) {
                // generate from filename
                deviceUuid = DeviceRegistry.uuidFromName(filename).toString();
            }
            if (existing != null) {
                existing.deviceName = deviceName;
                existing.deviceUuid = deviceUuid;
                existing.firstTimestamp = firstTime;
                existing.lastModified = lastModified;
            } else {
                cacheEntries.add(new CacheEntry(filename, deviceName, deviceUuid, firstTime, lastModified));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to parse CSV header " + filename, e);
        }
    }

    /**
     * Load all sessions matching the given filter. Results are delivered via the listener.
     * deviceFilter is now PaiesqueDevice (or UUID)
     */
    public void loadSessions(PaiesqueDevice deviceFilter, long startTime, long endTime,
                             SessionLoadListener listener) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                List<CacheEntry> matching = new ArrayList<>();
                String filterUuid = deviceFilter != null ? deviceFilter.getInternalId().toString() : null;
                for (CacheEntry e : cacheEntries) {
                    if (e.deviceUuid == null) continue;
                    if (filterUuid != null && !filterUuid.equals(e.deviceUuid)) continue;
                    if (e.firstTimestamp > 0) {
                        if (startTime > 0 && e.firstTimestamp < startTime) continue;
                        if (endTime < System.currentTimeMillis() && e.firstTimestamp > endTime) continue;
                    }
                    matching.add(e);
                }

                int totalFiles = matching.size();
                if (totalFiles == 0) {
                    listener.onLoadComplete(null, 0, 0);
                    return;
                }

                List<RecordSample> samples = new ArrayList<>();
                int fileCount = 0;
                int totalLoadedSamples = 0;

                for (CacheEntry entry : matching) {
                    String base = stripExtension(entry.filename);
                    DocumentFile gpxFile = findFile(entry.filename);
                    if (gpxFile == null) {
                        cacheDb.deleteFile(entry.filename);
                        cacheEntries.remove(entry);
                        saveCache();
                        continue;
                    }

                    long lastModified = entry.lastModified;
                    if (cacheDb.isFileCached(entry.filename, lastModified)) {
                        List<RecordSample> cachedSamples = cacheDb.getPoints(entry.filename, startTime, endTime);
                        samples.addAll(cachedSamples);
                        totalLoadedSamples += cachedSamples.size();
                    } else {
                        GpxReader.Result gpxResult = null;
                        try (InputStream is = openInputStream(entry.filename)) {
                            if (is != null) gpxResult = GpxReader.parse(is);
                        } catch (Exception e) {
                            AppLogger.e(TAG, "Failed to parse GPX " + entry.filename, e);
                        }
                        if (gpxResult == null) continue;

                        DocumentFile csvFile = findFile(base + ".csv");
                        if (csvFile != null) {
                            try (InputStream is = openInputStream(base + ".csv")) {
                                if (is != null) {
                                    List<RecordSample> csvSamples = CsvReader.parse(is);
                                    mergeCsvData(gpxResult.samples, csvSamples);
                                }
                            } catch (Exception e) {
                                AppLogger.e(TAG, "Failed to merge HRV from " + csvFile.getName(), e);
                            }
                        }

                        cacheDb.insertFile(entry.filename, lastModified, gpxResult.samples, entry.deviceUuid);
                        for (RecordSample s : gpxResult.samples) {
                            if (s.timestampUtcMillis >= startTime && s.timestampUtcMillis <= endTime) {
                                samples.add(s);
                                totalLoadedSamples++;
                            }
                        }
                    }

                    fileCount++;
                    final int current = fileCount;
                    listener.onLoadProgress(current, totalFiles);

                    if (totalLoadedSamples > MAX_SAMPLES) {
                        while (samples.size() > MAX_SAMPLES)
                            samples.remove(samples.size() - 1);
                        break;
                    }
                }

                if (samples.isEmpty()) {
                    listener.onLoadComplete(null, 0, 0);
                    return;
                }

                Collections.sort(samples, Comparator.comparingLong(s -> s.timestampUtcMillis));
                long startMs = samples.get(0).timestampUtcMillis;
                long endMs = samples.get(samples.size() - 1).timestampUtcMillis;
                listener.onLoadComplete(samples, startMs, endMs);

            } catch (Exception e) {
                AppLogger.e(TAG, "loadSessions error", e);
                listener.onError("Error loading data");
            }
        });
    }

    /**
     * Return the dates (LocalDate) on which recordings exist for the given device UUID.
     */
    public Set<LocalDate> getDatesWithDataForDevice(UUID deviceUuid) {
        Set<LocalDate> dates = new TreeSet<>();
        for (CacheEntry e : cacheEntries) {
            if (deviceUuid.toString().equals(e.deviceUuid) && e.firstTimestamp > 0) {
                LocalDate date = Instant.ofEpochMilli(e.firstTimestamp)
                        .atZone(ZoneId.systemDefault()).toLocalDate();
                dates.add(date);
            }
        }
        return dates;
    }

    // Legacy method for compatibility (returns device names)
    public Set<String> getCachedDeviceNames() {
        Set<String> devs = new TreeSet<>();
        for (CacheEntry e : cacheEntries) {
            if (e.deviceName != null && !e.deviceName.isEmpty()) devs.add(e.deviceName);
        }
        return devs;
    }

    // --- Internal helpers (unchanged except for field names) ---

    public List<CacheEntry> loadCache() {
        cacheEntries.clear();
        if (!cacheFile.exists()) return cacheEntries;

        try (FileInputStream fis = new FileInputStream(cacheFile)) {
            byte[] bytes = new byte[(int) cacheFile.length()];
            fis.read(bytes);
            JSONArray arr = new JSONArray(new String(bytes, "UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                cacheEntries.add(new CacheEntry(
                        obj.getString("filename"),
                        obj.optString("deviceName", ""),
                        obj.optString("deviceUuid", null),
                        obj.optLong("firstTimestamp", 0),
                        obj.optLong("lastModified", 0)
                ));
            }
        } catch (Exception e) {
            AppLogger.w(TAG, "Failed to load cache", e);
        }
        return cacheEntries;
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
        return DocumentFile.fromSingleUri(appContext,
                DocumentsContract.buildDocumentUriUsingTree(folderUri,
                        DocumentsContract.getTreeDocumentId(folderUri) + "/" + filename));
    }

    private InputStream openInputStream(String filename) throws IOException {
        DocumentFile file = findFile(filename);
        if (file == null) return null;
        return appContext.getContentResolver().openInputStream(file.getUri());
    }

    private void mergeCsvData(List<RecordSample> gpxSamples, List<RecordSample> csvSamples) {
        Map<Long, Integer> csvHrvMap = new HashMap<>();
        Map<Long, Float> csvDistMap = new HashMap<>();
        for (RecordSample cs : csvSamples) {
            csvHrvMap.put(cs.timestampUtcMillis, cs.rmssd);
            if (cs.distanceKm > 0) csvDistMap.put(cs.timestampUtcMillis, cs.distanceKm);
        }
        for (RecordSample gs : gpxSamples) {
            Integer hrv = csvHrvMap.get(gs.timestampUtcMillis);
            if (hrv != null) gs.rmssd = hrv;
            Float dist = csvDistMap.get(gs.timestampUtcMillis);
            if (dist != null) gs.distanceKm = dist;
        }
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    public void dumpCacheEntries() {
        AppLogger.d(TAG, "=== Cache entries dump ===");
        for (CacheEntry e : cacheEntries) {
            AppLogger.d(TAG, "filename=" + e.filename + ", deviceName=" + e.deviceName +
                    ", deviceUuid=" + e.deviceUuid + ", firstTimestamp=" + e.firstTimestamp +
                    ", lastModified=" + e.lastModified);
        }
        AppLogger.d(TAG, "=== End dump ===");
    }

    /**
     * Return a list of device names found via MediaStore (fallback when no SAF folder).
     */
    public static List<String> getAvailableDevicesFromMediaStore(Context context) {
        List<String> devices = new ArrayList<>();
        String sel = MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?";
        String[] args = new String[]{"%Paiesque/Recordings/%"};
        try (Cursor c = context.getContentResolver().query(
                MediaStore.Files.getContentUri("external"),
                new String[]{MediaStore.Files.FileColumns.DISPLAY_NAME},
                sel, args, null)) {
            if (c != null) while (c.moveToNext()) {
                String name = c.getString(0);
                if (name != null && name.toLowerCase().endsWith(".gpx")) {
                    String dev = extractDeviceNameFromFilename(name);
                    if (dev != null && !devices.contains(dev)) devices.add(dev);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "MediaStore scan error", e);
        }
        Collections.sort(devices);
        return devices;
    }

    // Helper method (already present or add if missing)
    private static String extractDeviceNameFromFilename(String name) {
        if (name == null || !name.startsWith("Paiesque_")) return null;
        String base = name.substring("Paiesque_".length());
        int lastDot = base.lastIndexOf('.');
        if (lastDot > 0) base = base.substring(0, lastDot);
        String[] parts = base.split("_");
        if (parts.length < 2) return null;
        int start = 1;
        if (parts.length > 1 && parts[1].matches("\\d{6}")) start = 2;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < parts.length; i++) {
            if (sb.length() > 0) sb.append('_');
            sb.append(parts[i]);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    // --- Inner data classes ---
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
}