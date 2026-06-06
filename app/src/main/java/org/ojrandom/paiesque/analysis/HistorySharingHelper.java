package org.ojrandom.paiesque.analysis;

import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.sharing.SharedRecordingRepository;
import org.ojrandom.paiesque.sharing.SharingManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Handles loading of shared recording dates and downloading missing
 * CSV files when a remote device is selected in history mode.
 */
public class HistorySharingHelper {
    private static final String TAG = "HistorySharingHelper";
    private final AnalysisActivity activity;

    public HistorySharingHelper(AnalysisActivity activity) {
        this.activity = activity;
    }

    /**
     * Called when the user selects a remote device in history mode and
     * then taps the date range button. Fetches the list of available dates
     * from the server, downloads any missing daily CSV files (or today's),
     * and then opens the RangeCalendarDialog with all dates.
     */
    public void loadAndShowDatePicker(SharedRecordingRepository.SharedDeviceEntry entry) {
        activity.showLoadingCard("Checking available recordings...");
        new Thread(() -> {
            try {
                SettingsManager sm = activity.getSettingsManager();
                String serverUrl = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, "");
                String apiKey    = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, "");
                DataManager dm   = activity.getDataManager();
                String groupName = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, "");
                String groupUuid = dm.getGroupUuid(groupName);
                String userUuid  = entry.userUuid;
                String deviceName = entry.deviceName;
                SharingManager mgr = SharingManager.getInstance(activity);
                SharedRecordingRepository repo = SharedRecordingRepository.getInstance(activity);

                // 1. Get server date list
                String listJson = mgr.fetchDates(serverUrl, apiKey, userUuid, groupUuid, deviceName);
                List<String> serverDates = new ArrayList<>();
                if (listJson != null) {
                    JSONObject obj = new JSONObject(listJson);
                    JSONArray arr = obj.getJSONArray("dates");
                    for (int i = 0; i < arr.length(); i++) serverDates.add(arr.getString(i));
                }

                // 2. Get local distinct dates
                List<String> localDates = repo.getDistinctDates(userUuid, deviceName);
                Set<String> localSet = new HashSet<>(localDates);

                // 3. Determine which dates to download (missing or today)
                String today = LocalDate.now().toString();
                List<String> toDownload = new ArrayList<>();
                for (String d : serverDates) {
                    if (!localSet.contains(d) || d.equals(today)) {
                        toDownload.add(d);
                    }
                }

                // 4. Download missing CSVs
                if (!toDownload.isEmpty()) {
                    final int total = toDownload.size();
                    activity.runOnUiThread(() -> activity.showLoadingCard("Downloading " + total + " recording(s)..."));
                    for (String d : toDownload) {
                        String yyyymmdd = d.replace("-", "");
                        String csv = mgr.downloadCsv(serverUrl, apiKey, userUuid, groupUuid, deviceName, yyyymmdd);
                        if (csv != null) {
                            repo.importCsv(userUuid, entry.userName, deviceName, csv);
                        }
                    }
                }

                // 5. Merge dates from server + local (after download) and show picker
                Set<String> allDates = new HashSet<>(localDates);
                allDates.addAll(serverDates);
                Set<LocalDate> dateSet = allDates.stream().map(LocalDate::parse).collect(Collectors.toSet());

                activity.runOnUiThread(() -> {
                    activity.hideLoadingCard();
                    activity.setCurrentDatesWithData(dateSet);
                    activity.showDateRangeDialog();
                });
            } catch (Exception e) {
                AppLogger.e(TAG, "Error loading shared recording dates", e);
                activity.runOnUiThread(() -> {
                    activity.hideLoadingCard();
                    activity.showToast("Failed to load remote recordings");
                });
            }
        }).start();
    }

    /**
     * Download recordings for a shared device and show the most recent day.
     * Called when the user selects a remote device in history mode.
     */
    public void loadAndSyncRemoteDevice(SharedRecordingRepository.SharedDeviceEntry entry) {
        activity.showLoadingCard("Syncing recordings...");
        AppLogger.d(TAG, "loadAndSyncRemoteDevice: user=" + entry.userUuid + " device=" + entry.deviceName);

        new Thread(() -> {
            try {
                SettingsManager sm = activity.getSettingsManager();
                String serverUrl = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, "");
                String apiKey    = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, "");
                DataManager dm   = activity.getDataManager();
                String groupName = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, "");
                String groupUuid = dm.getGroupUuid(groupName);
                String userUuid  = entry.userUuid;
                String deviceName = entry.deviceName;
                SharingManager mgr = SharingManager.getInstance(activity);
                SharedRecordingRepository repo = SharedRecordingRepository.getInstance(activity);

                // 1. Get server date list
                String listJson = mgr.fetchDates(serverUrl, apiKey, userUuid, groupUuid, deviceName);
                List<String> serverDates = new ArrayList<>();
                if (listJson != null) {
                    JSONObject obj = new JSONObject(listJson);
                    JSONArray arr = obj.getJSONArray("dates");
                    for (int i = 0; i < arr.length(); i++) serverDates.add(arr.getString(i));
                }

                // 2. Get local distinct dates
                List<String> localDates = repo.getDistinctDates(userUuid, deviceName);
                Set<String> localSet = new HashSet<>(localDates);

                // 3. Determine which dates to download (missing or today)
                String today = LocalDate.now().toString();
                List<String> toDownload = new ArrayList<>();
                for (String d : serverDates) {
                    if (!localSet.contains(d) || d.equals(today)) {
                        toDownload.add(d);
                    }
                }

                // 4. Download missing CSVs
                if (!toDownload.isEmpty()) {
                    final int total = toDownload.size();
                    activity.runOnUiThread(() -> activity.showLoadingCard("Downloading " + total + " recording(s)..."));
                    for (String d : toDownload) {
                        AppLogger.d(TAG, "loadAndSyncRemoteDevice: downloading " + d);
                        String yyyymmdd = d.replace("-", "");
                        String csv = mgr.downloadCsv(serverUrl, apiKey, userUuid, groupUuid, deviceName, yyyymmdd);
                        if (csv != null) {
                            repo.importCsv(userUuid, entry.userName, deviceName, csv);
                        } else {
                            AppLogger.w(TAG, "loadAndSyncRemoteDevice: no CSV for " + d);
                        }
                    }
                }

                // 5. After download, find the most recent date that has samples
                List<String> allLocal = repo.getDistinctDates(userUuid, deviceName);
                if (allLocal.isEmpty()) {
                    activity.runOnUiThread(() -> {
                        activity.hideLoadingCard();
                        activity.showToast("No recordings for this device");
                    });
                    return;
                }
                Collections.sort(allLocal);
                String mostRecent = allLocal.get(allLocal.size() - 1); // last in sorted list
                LocalDate mostRecentDate = LocalDate.parse(mostRecent);

                // 6. Update UI on main thread
                activity.runOnUiThread(() -> {
                    activity.hideLoadingCard();
                    // Set the date range to the most recent day and load it
                    activity.setDateRangeAndLoad(mostRecentDate, mostRecentDate);
                    // Merge all local dates into currentDatesWithData so the picker shows dots
                    Set<LocalDate> dateSet = new HashSet<>();
                    for (String d : allLocal) dateSet.add(LocalDate.parse(d));
                    activity.setCurrentDatesWithData(dateSet);
                    activity.updateDateButtonText();
                });
            } catch (Exception e) {
                AppLogger.e(TAG, "Error syncing remote device recordings", e);
                activity.runOnUiThread(() -> {
                    activity.hideLoadingCard();
                    activity.showToast("Failed to load remote recordings");
                });
            }
        }).start();
    }
}