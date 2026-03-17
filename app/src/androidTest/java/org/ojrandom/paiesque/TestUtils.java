package org.ojrandom.paiesque;

import org.ojrandom.paiesque.data.models.HRPoint;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Simple test utilities
 */
public class TestUtils {

    public static List<HRPoint> createConstantWorkout(int heartRate, int minutes) {
        List<HRPoint> points = new ArrayList<>();
        LocalDateTime startLocal = LocalDateTime.now();
        ZonedDateTime start = startLocal.atZone(ZoneId.systemDefault());
        ZonedDateTime end = start.plusMinutes(minutes);

        points.add(new HRPoint(start, heartRate, new HashMap<>()));
        points.add(new HRPoint(end, heartRate, new HashMap<>()));
        return points;
    }

    public static List<HRPoint> createVariableWorkout(int[] heartRates, int[] minutes) {
        List<HRPoint> points = new ArrayList<>();
        ZonedDateTime currentTime = LocalDateTime.now().atZone(ZoneId.systemDefault());

        for (int i = 0; i < heartRates.length; i++) {
            points.add(new HRPoint(currentTime, heartRates[i], new HashMap<>()));
            currentTime = currentTime.plusMinutes(minutes[i]);
            points.add(new HRPoint(currentTime, heartRates[i], new HashMap<>()));
        }

        return points;
    }
}