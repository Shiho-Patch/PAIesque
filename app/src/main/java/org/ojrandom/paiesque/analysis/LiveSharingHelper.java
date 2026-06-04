package org.ojrandom.paiesque.analysis;

import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.recording.RecordingRepository;
import org.ojrandom.paiesque.sharing.SharedRecordingRepository;
import org.ojrandom.paiesque.sharing.SharingManager;

import java.util.Map;

/**
 * Manages live sharing UI updates: periodically fetches group members,
 * updates remote device spinner, and refreshes map markers.
 */
public class LiveSharingHelper {
    private static final String TAG = "LiveSharingHelper";
    private final AnalysisActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pollRunnable;
    private boolean isRunning = false;

    // Track which remote user is selected in the spinner (null = none)
    private String selectedRemoteUserUuid;

    public LiveSharingHelper(AnalysisActivity activity) {
        this.activity = activity;
    }

    public void start() {
        if (isRunning) return;
        isRunning = true;

        SettingsManager sm = activity.getSettingsManager();
        int intervalSec = sm.getIntSetting(AppConstants.Settings.KEY_SHARING_INTERVAL, 60);
        // Minimum 10 seconds (lowest spinner value), no maximum
        if (intervalSec < 10) intervalSec = 10;
        final long pollIntervalMs = intervalSec * 1000L;

        pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRunning || !activity.isLiveModeActive()) return;
                fetchGroupAndRefresh();
                handler.postDelayed(this, pollIntervalMs);
            }
        };
        handler.post(pollRunnable);
        AppLogger.d(TAG, "Live sharing polling started with interval " + intervalSec + " seconds");
    }

    public void stop() {
        isRunning = false;
        handler.removeCallbacks(pollRunnable);
        AppLogger.d(TAG, "Live sharing polling stopped");
    }

    public void onRemoteDeviceSelected(SharedRecordingRepository.SharedDeviceEntry entry) {
        selectedRemoteUserUuid = entry != null ? entry.userUuid : null;
        if (selectedRemoteUserUuid != null) {
            // Center on that user immediately
            SharedRecordingRepository repo = SharedRecordingRepository.getInstance(activity);
            Map<String, SharedRecordingRepository.SharedLocation> locs = repo.getLatestLocations();
            SharedRecordingRepository.SharedLocation loc = locs.get(selectedRemoteUserUuid);
            if (loc != null && activity.getMapHelper() != null) {
                activity.getMapHelper().centerOnLocation(new org.mapsforge.core.model.LatLong(loc.lat, loc.lon));
                AppLogger.d(TAG, "Centering on remote user " + selectedRemoteUserUuid + " (" + loc.lat + "," + loc.lon + ")");
            }
        }
    }

    public String getSelectedRemoteUserUuid() {
        return selectedRemoteUserUuid;
    }

    private void fetchGroupAndRefresh() {
        new Thread(() -> {
            try {
                SettingsManager sm = activity.getSettingsManager();
                String groupName = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, "");
                if (groupName.isEmpty()) return;
                if (!SharingManager.getInstance(activity).isEnabled()) return;

                String serverUrl = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, "");
                String apiKey    = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, "");
                DataManager dm = activity.getDataManager();
                String groupUuid = dm.getGroupUuid(groupName);
                String myUuid = dm.getUserUuid();

                String response = SharingManager.getInstance(activity).fetchGroupMembers(serverUrl, apiKey, groupUuid);
                if (response == null) return;

                JSONObject json = new JSONObject(response);
                JSONArray members = json.getJSONArray("members");
                SharedRecordingRepository repo = SharedRecordingRepository.getInstance(activity);

                for (int i = 0; i < members.length(); i++) {
                    JSONObject member = members.getJSONObject(i);
                    String userUuid = member.getString("user_uuid");
                    if (userUuid.equals(myUuid)) continue;
                    String userName = member.optString("user_name", "Unknown");
                    // Store status (which includes location)
                    repo.updateUserStatus(userUuid, userName, member.toString());
                    // Ensure device entries
                    JSONArray devices = member.optJSONArray("devices");
                    if (devices != null) {
                        for (int j = 0; j < devices.length(); j++) {
                            String devName = devices.getJSONObject(j).getString("name");
                            repo.getOrCreateSharedDevice(userUuid, devName);
                        }
                    }
                }

                activity.runOnUiThread(() -> {
                    activity.refreshRemoteMarkers(); // delegate to activity for map update
                    activity.updateSpinnerForLiveMode(); // refresh spinner
                });
            } catch (Exception e) {
                AppLogger.e(TAG, "Error fetching group for live sharing", e);
            }
        }).start();
    }
}