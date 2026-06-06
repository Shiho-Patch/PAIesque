package org.ojrandom.paiesque.sharing;

import android.content.Context;
import org.ojrandom.paiesque.BuildConfig;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class SharingManager {
    private static final String TAG = "SharingManager";
    private static SharingManager instance;
    private final Context context;
    private final SettingsManager settingsManager;
    private final String userAgent;

    private SharingManager(Context context) {
        this.context = context.getApplicationContext();   // get the application context
        this.settingsManager = ((PaiesqueApplication) this.context).getDataManager().getSettingsManager();
        this.userAgent = "Paiesque/" + BuildConfig.VERSION_NAME;
    }

    public static synchronized SharingManager getInstance(Context context) {
        if (instance == null) instance = new SharingManager(context);
        return instance;
    }

    public String getUserAgent() { return userAgent; }
    public SettingsManager getSettingsManager() { return settingsManager; }

    public boolean isEnabled() {
        return settingsManager.getBooleanSetting(AppConstants.Settings.KEY_SHARING_ENABLED, false);
    }

    /**
     * Enable/disable sharing.
     */
    public void setEnabled(boolean enabled) {
        settingsManager.setBooleanSetting(AppConstants.Settings.KEY_SHARING_ENABLED, enabled);
        AppLogger.d(TAG, "Sharing " + (enabled ? "enabled" : "disabled"));
    }

    /**
     * Upload status JSON to the server. Called from RecordingService when recording.
     */
    public void uploadStatus(String serverUrl, String apiKey, String userUuid, String groupUuid,
                             String userName, String groupName, String statusJson) {
        if (!isEnabled()) return;
        AppLogger.d(TAG, "uploadStatus: payload length=" + statusJson.length() + " bytes");
        try {
            String url = serverUrl + "status.php";
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("X-Api-Key", apiKey);
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);

            OutputStream os = conn.getOutputStream();
            os.write(statusJson.getBytes("UTF-8"));
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            if (code == 200) {
                AppLogger.d(TAG, "Status upload successful");
            } else {
                AppLogger.w(TAG, "Status upload failed: HTTP " + code);
            }
            conn.disconnect();
        } catch (Exception e) {
            AppLogger.e(TAG, "Status upload error", e);
        }
    }

    /**
     * Upload recording CSV to the server (called after a recording is saved).
     */
    public void uploadRecording(String serverUrl, String apiKey, String userUuid, String groupUuid,
                                String deviceName, String date, String csvBody) {
        if (!isEnabled()) return;
        AppLogger.d(TAG, "uploadRecording: " + deviceName + " " + date + " (" + csvBody.length() + " bytes)");
        try {
            String url = serverUrl + "upload.php?user_uuid=" + userUuid + "&group_uuid=" + groupUuid +
                    "&device_name=" + deviceName + "&date=" + date;
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "text/csv");
            conn.setRequestProperty("X-Api-Key", apiKey);
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            OutputStream os = conn.getOutputStream();
            os.write(csvBody.getBytes("UTF-8"));
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            if (code == 200) {
                AppLogger.d(TAG, "Recording uploaded: " + deviceName + " " + date);
            } else {
                AppLogger.w(TAG, "Recording upload failed: HTTP " + code);
            }
            conn.disconnect();
        } catch (Exception e) {
            AppLogger.e(TAG, "Recording upload error", e);
        }
    }

    /** Fetch group members from server */
    public String fetchGroupMembers(String serverUrl, String apiKey, String groupUuid) throws Exception {
        String url = serverUrl + "group.php?group_uuid=" + groupUuid;
        String response = httpGet(url, apiKey);
        if (response != null) {
            int maxLen = Math.min(response.length(), 200);
            AppLogger.d(TAG, "fetchGroupMembers: response=" + response.substring(0, maxLen) + "...");
        }
        return response;
    }

    /** Fetch list of dates for a device */
    public String fetchDates(String serverUrl, String apiKey, String userUuid, String groupUuid, String deviceName) throws Exception {
        String url = serverUrl + "list.php?user_uuid=" + userUuid + "&group_uuid=" + groupUuid + "&device_name=" + deviceName;
        String response = httpGet(url, apiKey);
        if (response != null) {
            AppLogger.d(TAG, "fetchDates: response=" + response);
        }
        return response;
    }

    /** Download a single CSV from server */
    public String downloadCsv(String serverUrl, String apiKey, String userUuid, String groupUuid,
                              String deviceName, String date) throws Exception {
        String url = serverUrl + "data/" + userUuid + "_" + groupUuid + "/" + date + "_" + deviceName + ".csv";
        String csv = httpGet(url, apiKey);
        if (csv != null) {
            AppLogger.d(TAG, "downloadCsv: " + deviceName + " " + date + " (" + csv.length() + " bytes)");
        }
        return csv;
    }

    private String httpGet(String url, String apiKey) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestProperty("X-Api-Key", apiKey);
        conn.setRequestProperty("User-Agent", userAgent);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);

        int code = conn.getResponseCode();
        if (code == 200) {
            InputStream is = conn.getInputStream();
            String response = readStream(is);
            is.close();
            conn.disconnect();
            return response;
        } else if (code == 404) {
            conn.disconnect();
            return null;   // not found
        } else {
            conn.disconnect();
            throw new IOException("HTTP " + code);
        }
    }

    private String readStream(InputStream is) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] data = new byte[8192];
        int bytesRead;
        while ((bytesRead = is.read(data)) != -1) {
            buffer.write(data, 0, bytesRead);
        }
        return buffer.toString("UTF-8");
    }
}