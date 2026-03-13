package org.ojrandom.paiesque.chart;

import android.text.SpannableString;

import java.util.List;

/**
 * Simple data class for legend sections
 * Each section represents one active layer (TRIMP, RHR, HRV, etc.)
 */
public class LegendSection {
    public final SpannableString title;
    public final List<SubSection> subSections;
    public final String locationHint; // New field

    public LegendSection(SpannableString title, List<SubSection> subSections) {
        this(title, subSections, null);
    }

    public LegendSection(SpannableString title, List<SubSection> subSections, String locationHint) {
        this.title = title;
        this.subSections = subSections;
        this.locationHint = locationHint;
    }

    public static class SubSection {
        public final SpannableString heading;
        public final SpannableString content;
        public final String settingsAction;

        public SubSection(SpannableString heading, SpannableString content, String settingsAction) {
            this.heading = heading;
            this.content = content;
            this.settingsAction = settingsAction;
        }
    }
}