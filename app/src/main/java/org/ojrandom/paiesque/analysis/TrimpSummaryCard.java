package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.calculation.trimp.TrainingMetricsCalculator;
import org.ojrandom.paiesque.data.models.HRPoint;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

public class TrimpSummaryCard extends LinearLayout {
    private TextView trimpValue, duration, lowAch, modAch, highAch;
    private SettingsManager settingsManager;

    public TrimpSummaryCard(Context context, AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.trimp_summary_card, this, true);
        trimpValue = findViewById(R.id.trimp_value);
        duration = findViewById(R.id.duration);
        lowAch = findViewById(R.id.low_achievement);
        modAch = findViewById(R.id.mod_achievement);
        highAch = findViewById(R.id.high_achievement);
        settingsManager = ((PaiesqueApplication) context.getApplicationContext())
                .getDataManager().getSettingsManager();
    }

    public void update(List<RecordSample> samples, SettingsManager sm, int activeMethod) {
        if (samples == null || samples.isEmpty()) return;
        this.settingsManager = sm;

        // Convert RecordSample -> HRPoint list
        List<HRPoint> points = new ArrayList<>();
        for (RecordSample s : samples) {
            ZonedDateTime zdt = ZonedDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(s.timestampUtcMillis), ZoneId.systemDefault());
            points.add(new HRPoint(zdt, s.heartRate, null));
        }

        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();
        TrimpCalculator calc = new TrimpCalculator(hrRest, hrMax, settingsManager);
        TrimpCalculator.DailyTrimpResult result = calc.calculateDailyTrimp(points, activeMethod);

        double totalTrimp = result.totalTrimp;
        double lowSec = result.secondsLow;
        double modSec = result.secondsModerate;
        double highSec = result.secondsHigh;
        double totalSec = lowSec + modSec + highSec;
        long min = (long)(totalSec / 60);
        long sec = (long)(totalSec % 60);

        trimpValue.setText(String.format(java.util.Locale.US, "%.1f TRIMP (%s)", totalTrimp, getMethodName(activeMethod)));
        duration.setText(String.format(java.util.Locale.US, "%d min %d s", min, sec));

        // Polarized achievements
        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetMod = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();
        double[] ach = TrainingMetricsCalculator.calculateZoneTargetAchievement(
                totalSec, lowSec, modSec, highSec, targetLow, targetMod, targetHigh);

        if (ach != null) {
            lowAch.setText(String.format("Low: %.0f%%  (%.1f%% target)", ach[0], targetLow));
            modAch.setText(String.format("Mod: %.0f%%  (%.1f%% target)", ach[1], targetMod));
            highAch.setText(String.format("High: %.0f%%  (%.1f%% target)", ach[2], targetHigh));
        }
    }

    private String getMethodName(int methodId) {
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER: return "Banister";
            case AppConstants.TrimpMethods.ITRIMP: return "iTRIMP";
            case AppConstants.TrimpMethods.CHENG: return "LT-TRIMP";
            case AppConstants.TrimpMethods.PAI: return "PAI";
            default: return "TRIMP";
        }
    }

    public void updateForRange(double totalTrimp, double lowSec, double modSec, double highSec, int methodId) {
        double totalSec = lowSec + modSec + highSec;
        long min = (long)(totalSec / 60);
        long sec = (long)(totalSec % 60);

        String methodName;
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER: methodName = "Banister"; break;
            case AppConstants.TrimpMethods.ITRIMP: methodName = "iTRIMP"; break;
            case AppConstants.TrimpMethods.CHENG: methodName = "LT-TRIMP"; break;
            case AppConstants.TrimpMethods.PAI: methodName = "PAI"; break;
            default: methodName = "TRIMP";
        }

        trimpValue.setText(String.format(java.util.Locale.US, "%.1f TRIMP (%s)", totalTrimp, methodName));
        duration.setText(String.format(java.util.Locale.US, "%d min %d s", min, sec));

        long lowMin = (long)(lowSec / 60);
        long modMin = (long)(modSec / 60);
        long highMin = (long)(highSec / 60);

        double targetLow    = settingsManager.getPolarizedTargetLow();
        double targetMod    = settingsManager.getPolarizedTargetModerate();
        double targetHigh   = settingsManager.getPolarizedTargetHigh();
        double[] ach = TrainingMetricsCalculator.calculateZoneTargetAchievement(
                totalSec, lowSec, modSec, highSec, targetLow, targetMod, targetHigh);

        if (ach != null) {
            lowAch.setText(String.format("Low: %d min (%.0f%%, %.0f%% target)", lowMin, ach[0], targetLow));
            modAch.setText(String.format("Mod: %d min (%.0f%%, %.0f%% target)", modMin, ach[1], targetMod));
            highAch.setText(String.format("High: %d min (%.0f%%, %.0f%% target)", highMin, ach[2], targetHigh));
        } else {
            lowAch.setText(String.format("Low: %d min", lowMin));
            modAch.setText(String.format("Mod: %d min", modMin));
            highAch.setText(String.format("High: %d min", highMin));
        }
    }
}