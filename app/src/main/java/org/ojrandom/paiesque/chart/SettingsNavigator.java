package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.content.Intent;

import org.ojrandom.paiesque.settings.AcwrSettingsActivity;
import org.ojrandom.paiesque.settings.BanisterSettingsActivity;
import org.ojrandom.paiesque.settings.GlobalSettingsActivity;
import org.ojrandom.paiesque.settings.ITrimpSettingsActivity;
import org.ojrandom.paiesque.settings.LTTrimpSettingsActivity;
import org.ojrandom.paiesque.settings.PAISettingsActivity;
import org.ojrandom.paiesque.settings.PolarizedSettingsActivity;
import org.ojrandom.paiesque.settings.SleepSettingsActivity;
import org.ojrandom.paiesque.logging.AppLogger;

/**
 * Simple helper to open settings activities from clickable legend links
 */
public class SettingsNavigator {
    private static final String TAG = "SettingsNavigator";

    public static void openSettings(Context context, String action) {
        if (context == null || action == null) return;

        AppLogger.d(TAG, "Opening settings for: " + action);

        Intent intent = null;
        switch (action) {
            case "banister":
                intent = new Intent(context, BanisterSettingsActivity.class);
                break;
            case "itrimp":
                intent = new Intent(context, ITrimpSettingsActivity.class);
                break;
            case "lttrimp":
                intent = new Intent(context, LTTrimpSettingsActivity.class);
                break;
            case "pai":
                intent = new Intent(context, PAISettingsActivity.class);
                break;
            case "acwr":
                intent = new Intent(context, AcwrSettingsActivity.class);
                break;
            case "polarized":
                intent = new Intent(context, PolarizedSettingsActivity.class);
                break;
            case "sleep":
                intent = new Intent(context, SleepSettingsActivity.class);
                break;
            case "global":
                intent = new Intent(context, GlobalSettingsActivity.class);
                break;
            default:
                AppLogger.w(TAG, "Unknown settings action: " + action);
                return;
        }

        context.startActivity(intent);
    }
}