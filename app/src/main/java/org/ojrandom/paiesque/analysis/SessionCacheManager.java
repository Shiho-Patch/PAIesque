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
        void onDevicesReady(List<String> devices);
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
                    HeaderInfo info = quickParseDeviceAndDate(name);
                    String dev = (info != null && info.deviceName != null) ? info.deviceName : "External Recording";
                    long ts = (info != null) ? info.firstTime : 0;
                    cacheEntries.add(new CacheEntry(name, dev, ts, lm));
                } else if (name.toLowerCase().endsWith(".csv")) {
                    cacheEntries.add(new CacheEntry(name, "", 0, lm));
                }
            }

            saveCache();

            // clean cache database
            cacheDb.deleteOrphanedFiles(new ArrayList<>(currentFiles.keySet()));

            // build device list sorted by most recent recording first
            Map<String, Long> latestPerDevice = new HashMap<>();
            for (CacheEntry e : cacheEntries) {
                if (!e.deviceName.isEmpty()) {
                    Long cur = latestPerDevice.get(e.deviceName);
                    if (cur == null || e.firstTimestamp > cur) {
                        latestPerDevice.put(e.deviceName, e.firstTimestamp);
                    }
                }
            }
            List<String> devices = new ArrayList<>(latestPerDevice.keySet());
            devices.sort((a, b) -> Long.compare(
                    latestPerDevice.getOrDefault(b, 0L),
                    latestPerDevice.getOrDefault(a, 0L)));

            listener.onDevicesReady(devices);

        } catch (Exception e) {
            AppLogger.e(TAG, "scanAndLoadDevices failed", e);
            listener.onError("Error scanning folder");
        }
    }

    /**
     * Load all sessions matching the given filter. Results are delivered via the listener.
     */
    public void loadSessions(String deviceFilter, long startTime, long endTime,
                             SessionLoadListener listener) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                List<CacheEntry> matching = new ArrayList<>();
                for (CacheEntry e : cacheEntries) {
                    if (e.deviceName.isEmpty()) continue;
                    if (deviceFilter != null && !deviceFilter.isEmpty()
                            && !normalizedContains(e.deviceName, deviceFilter))
                        continue;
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

                for (CacheEntry gpxEntry : matching) {
                    String base = stripExtension(gpxEntry.filename);

                    DocumentFile gpxFile = findFile(gpxEntry.filename);
                    if (gpxFile == null) {
                        cacheDb.deleteFile(gpxEntry.filename);
                        cacheEntries.remove(gpxEntry);
                        saveCache();
                        continue;
                    }

                    long lastModified = gpxEntry.lastModified;
                    if (cacheDb.isFileCached(gpxEntry.filename, lastModified)) {
                        List<RecordSample> cachedSamples = cacheDb.getPoints(gpxEntry.filename, startTime, endTime);
                        samples.addAll(cachedSamples);
                        totalLoadedSamples += cachedSamples.size();
                    } else {
                        GpxReader.Result gpxResult = null;
                        try (InputStream is = openInputStream(gpxEntry.filename)) {
                            if (is != null) gpxResult = GpxReader.parse(is);
                        } catch (Exception e) {
                            AppLogger.e(TAG, "Failed to parse GPX " + gpxEntry.filename, e);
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

                        cacheDb.insertFile(gpxEntry.filename, lastModified, gpxResult.samples);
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
     * Return the dates (LocalDate) on which recordings exist for the given device.
     */
    public Set<LocalDate> getDatesWithDataForDevice(String deviceName) {
        Set<LocalDate> dates = new TreeSet<>();
        AppLogger.d(TAG, "getDatesWithDataForDevice called for: " + deviceName);
        for (CacheEntry e : cacheEntries) {
            AppLogger.d(TAG, "Checking entry: device=" + e.deviceName + ", firstTimestamp=" + e.firstTimestamp);
            if (e.deviceName.equals(deviceName) && e.firstTimestamp > 0) {
                LocalDate date = Instant.ofEpochMilli(e.firstTimestamp)
                        .atZone(ZoneId.systemDefault()).toLocalDate();
                dates.add(date);
                AppLogger.d(TAG, "  -> Added date: " + date);
            }
        }
        AppLogger.d(TAG, "Total dates: " + dates.size());
        return dates;
    }

    /**
     * Return a list of devices found via MediaStore (fallback when no SAF folder).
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

    // --- Internal helpers ---

    private List<CacheEntry> loadCache() {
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
                        obj.getString("device"),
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
                obj.put("device", e.deviceName);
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

    private HeaderInfo quickParseDeviceAndDate(String filename) {
        try (InputStream is = openInputStream(filename)) {
            if (is == null) return null;
            BufferedReader reader = new BufferedReader(new InputStreamReader(is), 2048);
            String line;
            String deviceName = null;
            long firstTime = 0;
            boolean inTrk = false, inTrkpt = false;
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));

            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (deviceName == null && trimmed.contains("<cmt>")) {
                    int start = trimmed.indexOf("<cmt>") + 5;
                    int end = trimmed.indexOf("</cmt>", start);
                    if (end > start) deviceName = trimmed.substring(start, end).trim();
                }
                if (deviceName == null && inTrk && trimmed.contains("<name>")) {
                    int start = trimmed.indexOf("<name>") + 6;
                    int end = trimmed.indexOf("</name>", start);
                    if (end > start) deviceName = trimmed.substring(start, end).trim();
                }
                if (trimmed.startsWith("<trk>") || trimmed.startsWith("<trk ")) inTrk = true;
                else if (trimmed.startsWith("</trk>")) inTrk = false;
                if (trimmed.startsWith("<trkpt")) inTrkpt = true;
                else if (inTrkpt && trimmed.startsWith("<time>")) {
                    int end = trimmed.indexOf("</time>");
                    if (end > 6) {
                        try {
                            firstTime = iso.parse(trimmed.substring(6, end)).getTime();
                        } catch (Exception ignored) {}
                    }
                    break;
                } else if (inTrkpt && trimmed.startsWith("</trkpt>")) inTrkpt = false;
            }
            reader.close();
            return new HeaderInfo(deviceName != null ? deviceName : "External Recording", firstTime);
        } catch (Exception e) {
            return null;
        }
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

    private static boolean normalizedContains(String text, String filter) {
        if (text == null || filter == null) return false;
        return normalizeFilterString(text).contains(normalizeFilterString(filter));
    }

    private static String normalizeFilterString(String s) {
        return s.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    /** Return the set of device names currently in the cache (correct, parsed names). */
    public Set<String> getCachedDeviceNames() {
        Set<String> devs = new TreeSet<>();
        for (CacheEntry e : cacheEntries) {
            if (!e.deviceName.isEmpty()) devs.add(e.deviceName);
        }
        return devs;
    }

    public void dumpCacheEntries() {
        AppLogger.d(TAG, "=== Cache entries dump ===");
        for (CacheEntry e : cacheEntries) {
            AppLogger.d(TAG, "filename=" + e.filename + ", device=" + e.deviceName + ", firstTimestamp=" + e.firstTimestamp + ", lastModified=" + e.lastModified);
        }
        AppLogger.d(TAG, "=== End dump ===");
    }

    // --- Inner data classes ---

    static class CacheEntry {
        final String filename;
        final String deviceName;
        final long firstTimestamp;
        final long lastModified;
        CacheEntry(String filename, String deviceName, long firstTimestamp, long lastModified) {
            this.filename = filename;
            this.deviceName = deviceName;
            this.firstTimestamp = firstTimestamp;
            this.lastModified = lastModified;
        }
    }

    static class HeaderInfo {
        final String deviceName;
        final long firstTime;
        HeaderInfo(String n, long t) { deviceName = n; firstTime = t; }
    }
}