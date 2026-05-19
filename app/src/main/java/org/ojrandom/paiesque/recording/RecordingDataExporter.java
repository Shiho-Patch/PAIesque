package org.ojrandom.paiesque.recording;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import org.ojrandom.paiesque.logging.AppLogger;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class RecordingDataExporter {
    private static final String TAG = "RecordingDataExporter";

    private final GpxWriter gpxWriter = new GpxWriter();
    private final CsvWriter csvWriter = new CsvWriter();

    public RecordingDataExporter() {
    }

    public void exportToMediaStore(RecordingDatabaseHelper dbHelper, Context context) {
        Set<String> devices = new HashSet<>();
        Cursor cursor = dbHelper.getAllSamples();
        if (cursor == null) return;
        while (cursor.moveToNext()) {
            devices.add(cursor.getString(1));
        }
        cursor.close();

        Cursor countCursor = dbHelper.getAllSamples();
        int totalRows = countCursor != null ? countCursor.getCount() : 0;
        if (countCursor != null) countCursor.close();
        AppLogger.d(TAG, "Total records in temp db before export: " + totalRows);

        if (devices.isEmpty()) return;

        String baseName = "Paiesque_" +
                new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());

        DeviceRegistry registry = DeviceRegistry.getInstance(context);

        for (String device : devices) {
            PaiesqueDevice paiesqueDevice = null;
            for (PaiesqueDevice d : registry.getAllDevices()) {
                if (d.getDisplayName().equals(device)) {
                    paiesqueDevice = d;
                    break;
                }
            }
            String deviceUuid = null;
            String shortId = null;
            if (paiesqueDevice != null) {
                deviceUuid = paiesqueDevice.getInternalId().toString();
                shortId = paiesqueDevice.getShortId();
            } else {
                deviceUuid = DeviceRegistry.uuidFromName(device).toString();
                shortId = deviceUuid.replace("-", "").substring(0, 8);
            }

            writeForDevice(dbHelper, context, device, deviceUuid, shortId, baseName);
        }
    }

    private void writeForDevice(RecordingDatabaseHelper dbHelper, Context context,
                                String device, String deviceUuid, String shortId, String baseName) {
        // GPX
        String gpxFileName = baseName + "_" + sanitizeFileName(device) + ".gpx";
        Uri gpxUri = createMediaFile(context, gpxFileName, "application/gpx+xml");
        if (gpxUri != null) {
            try (OutputStream out = context.getContentResolver().openOutputStream(gpxUri)) {
                gpxWriter.writeGpx(dbHelper, out, device, deviceUuid);   // instance, not static
                finalizeMediaFile(context, gpxUri);
            } catch (Exception e) {
                AppLogger.e(TAG, "GPX write failed for " + device, e);
            }
        }

        // CSV
        String csvFileName = baseName + "_" + sanitizeFileName(device) + ".csv";
        Uri csvUri = createMediaFile(context, csvFileName, "text/csv");
        if (csvUri != null) {
            try (OutputStream out = context.getContentResolver().openOutputStream(csvUri)) {
                csvWriter.writeCsv(dbHelper, out, device, shortId);   // instance, not static
                finalizeMediaFile(context, csvUri);
            } catch (Exception e) {
                AppLogger.e(TAG, "CSV write failed for " + device, e);
            }
        }
    }

    private Uri createMediaFile(Context context, String fileName, String mimeType) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.Files.FileColumns.MIME_TYPE, mimeType);
        values.put(MediaStore.Files.FileColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOCUMENTS + "/Paiesque/Recordings");
        values.put(MediaStore.Files.FileColumns.IS_PENDING, 1);
        return context.getContentResolver().insert(MediaStore.Files.getContentUri("external"), values);
    }

    private void finalizeMediaFile(Context context, Uri uri) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Files.FileColumns.IS_PENDING, 0);
        context.getContentResolver().update(uri, values, null, null);
    }

    private String sanitizeFileName(String s) {
        return s.replaceAll("[^a-zA-Z0-9_.-]", "_");
    }
}