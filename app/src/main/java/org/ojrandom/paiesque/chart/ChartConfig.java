package org.ojrandom.paiesque.chart;

import android.graphics.Color;

/**
 * Configuration for the TRIMP chart view
 * Passed from settings activities to the chart renderer
 */
public class ChartConfig {
    public enum ChartMode {
        LT_TRIMP,
        BANISTER,
        ITRIMP,
        PAI
    }

    public ChartMode mode;

    // HR parameters
    public int hrRest;
    public int hrMax;
    public int hrLt;           // Used for LT-TRIMP and zone calculation
    public float fitness;       // CHANGED: from int to float (0-100)

    // Sex-specific
    public boolean isFemale;    // For sex-specific constants

    // Method-specific parameters
    public double banisterA;    // 0.64/0.86
    public double banisterB;    // 1.5-2.5
    public double itrimpB;       // 1.5-4.0
    public double paiCalibration; // 0.1-1.0
    public ChartMode paiBaseMode; // Which method PAI is based on

    // Test HR
    public int testHr;

    // NEW: X-axis minimum (threshold where scoring starts)
    public int xAxisMin = -1;    // -1 means use hrRest as default

    // Colors (from theme)
    public int colorLoad;
    public int colorLactate;
    public int colorText;
    public int colorGrid;
    public int colorZoneLow;
    public int colorZoneModerate;
    public int colorZoneHigh;
    public int colorLtMarker;
    public int colorTestMarker;

    // Dimensions
    public int width;
    public int height;
    public int paddingLeft;
    public int paddingRight;
    public int paddingTop;
    public int paddingBottom;

    public ChartConfig() {
        // Default colors (will be overridden from theme)
        colorLoad = Color.BLUE;
        colorLactate = Color.RED;
        colorText = Color.BLACK;
        colorGrid = Color.LTGRAY;
        colorZoneLow = Color.argb(64, 0, 255, 0);    // Semi-transparent green
        colorZoneModerate = Color.argb(64, 255, 255, 0); // Semi-transparent yellow
        colorZoneHigh = Color.argb(64, 255, 0, 0);   // Semi-transparent red
        colorLtMarker = Color.MAGENTA;
        colorTestMarker = Color.rgb(255, 165, 0);    // Orange
    }
}