package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.ojrandom.paiesque.R;

import java.util.Locale;

public class TrimpSummaryCard extends LinearLayout {

    private TextView trimpValue, duration;
    private TextView lowAch, modAch, highAch;
    private TextView extraAvgHr, extraMaxHr, extraDistance, extraAvgSpeed, extraAscent;

    public TrimpSummaryCard(Context context, AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.trimp_summary_card, this, true);

        trimpValue = findViewById(R.id.trimp_value);
        duration = findViewById(R.id.duration);
        lowAch = findViewById(R.id.low_achievement);
        modAch = findViewById(R.id.mod_achievement);
        highAch = findViewById(R.id.high_achievement);
        extraAvgHr = findViewById(R.id.extra_avg_hr);
        extraMaxHr = findViewById(R.id.extra_max_hr);
        extraDistance = findViewById(R.id.extra_distance);
        extraAvgSpeed = findViewById(R.id.extra_avg_speed);
        extraAscent = findViewById(R.id.extra_ascent);
    }

    public void updateForRange(double totalTrimp, double lowSec, double modSec, double highSec,
                               int methodId, double lowAchievementPercent, double modAchievementPercent, double highAchievementPercent) {
        double totalSec = lowSec + modSec + highSec;
        long min = (long)(totalSec / 60);
        long sec = (long)(totalSec % 60);

        String methodName;
        switch (methodId) {
            case org.ojrandom.paiesque.data.AppConstants.TrimpMethods.BANISTER: methodName = "Banister";
                break;
            case org.ojrandom.paiesque.data.AppConstants.TrimpMethods.ITRIMP: methodName = "iTRIMP";
                break;
            case org.ojrandom.paiesque.data.AppConstants.TrimpMethods.CHENG: methodName = "LT-TRIMP";
                break;
            case org.ojrandom.paiesque.data.AppConstants.TrimpMethods.PAI: methodName = "PAI";
                break;
            default: methodName = "TRIMP";
        }

        trimpValue.setText(String.format(Locale.US, "%.1f TRIMP %s", totalTrimp, methodName));
        duration.setText(String.format(Locale.US, "%d min %d s", min, sec));

        long lowMin = (long)(lowSec / 60);
        long modMin = (long)(modSec / 60);
        long highMin = (long)(highSec / 60);

        lowAch.setText(String.format(Locale.US, "Low: %d min (%.0f%%)", lowMin, lowAchievementPercent));
        modAch.setText(String.format(Locale.US, "Mod: %d min (%.0f%%)", modMin, modAchievementPercent));
        highAch.setText(String.format(Locale.US, "High: %d min (%.0f%%)", highMin, highAchievementPercent));
    }

    public void setExtraMetrics(double avgHr, int maxHr, float distanceKm, float avgSpeedKmh, float ascentM) {
        extraAvgHr.setText(String.format(Locale.US, "Avg HR: %.0f bpm", avgHr));
        extraMaxHr.setText(String.format(Locale.US, "Max HR: %d bpm", maxHr));
        extraDistance.setText(String.format(Locale.US, "Distance: %.2f km", distanceKm));
        extraAvgSpeed.setText(String.format(Locale.US, "Avg speed: %.1f km/h", avgSpeedKmh));
        extraAscent.setText(String.format(Locale.US, "Ascent: %.0f m", ascentM));
    }
}