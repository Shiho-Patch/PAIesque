package org.ojrandom.paiesque.data;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

public class DateSorter {

    // Method to sort the list of heart rates by date with a specified direction
    public List<Map<String, String>> sortPointsByDate(List<Map<String, String>> points, boolean ascending) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        // Sort the list by the date with the direction specified by the `ascending` parameter
        points.sort((map1, map2) -> {
            String dateStr1 = map1.get("date");
            String dateStr2 = map2.get("date");

            // Convert the date strings to LocalDate objects
            LocalDate date1 = LocalDate.parse(dateStr1, formatter);
            LocalDate date2 = LocalDate.parse(dateStr2, formatter);

            // Compare the dates (ascending or descending order)
            if (ascending) {
                return date1.compareTo(date2);  // Ascending order (oldest first)
            } else {
                return date2.compareTo(date1);  // Descending order (newest first)
            }
        });

        return points;
    }
}
