package org.ojrandom.paiesque;

import java.util.List;
import java.util.Map;
public class SVGChartGenerator {

    /**
     * Generates a more appealing SVG string for a bar chart based on 7-day-rolling-PAI data, now including pai_day.
     *
     * @param values  List of maps containing date, PAI-7-day, and PAI-day points.
     * @param numDays Number of days to display on the chart.
     * @return The generated SVG as a string.
     */
    public String generateSVG(List<Map<String, String>> values, int numDays) {
        // Find the maximum PAI value to adjust the SVG height dynamically
        int maxPai = 0;
        for (int i = 0; i < numDays && i < values.size(); i++) {
            Map<String, String> data = values.get(i);
            int pai7Day = Integer.parseInt(data.get("pai_7_day"));
            if (pai7Day > maxPai) {
                maxPai = pai7Day;
            }
        }

        // Ensure maxPai is at least 1 to avoid zero or negative height
        maxPai = Math.max(maxPai, 1);

        // Calculate dynamic height (max height of 300 for the largest PAI)
        int svgHeight = Math.max(300, maxPai + 800 / numDays);  // Ensure a minimum height of 400, or dynamically adjust if needed

        // SVG header with dynamic height
        StringBuilder svgBuilder = new StringBuilder();
        svgBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        svgBuilder.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" version=\"1.1\"\n");
        svgBuilder.append("    width=\"800\" height=\"" + svgHeight + "\" viewBox=\"0 0 800 " + svgHeight + "\" style=\"background-color:white;\">\n");

        // Create a group for the bars
        svgBuilder.append("<g>\n");

        // Calculate space between bars (no space between them)
        int space = 800 / numDays;  // Divide width by the number of days to get space between bars

        // Add bars for each data point
        for (int i = 0; i < numDays && i < values.size(); i++) {
            Map<String, String> data = values.get(i);
            int pai7Day = Integer.parseInt(data.get("pai_7_day"));  // PAI-7-day value
            int paiDay = Integer.parseInt(data.get("pai_day"));    // PAI-day value

            // Calculate the position and size for each bar (start bars from the right)
            int x = 800 - (i + 1) * space;  // Position of the bar starting from the right

            // Ensure y is never negative, and calculate height as the PAI-7-day value (clamped to 0)
            int y = Math.max(svgHeight - pai7Day, 0);  // Ensure y is not negative
            int height = Math.max(pai7Day, 0);  // Ensure height is not negative (e.g., if pai7Day is 0 or too large)

            // Determine the bar color based on PAI value
            String barColor;
            if (pai7Day < 50) {
                barColor = "red";  // Red for PAI < 50
            } else if (pai7Day < 100) {
                barColor = "blue";  // Blue for PAI < 100
            } else {
                barColor = "green";  // Green for PAI >= 100
            }

            // Create the bar as a rectangle with gradient color
            svgBuilder.append(String.format("<rect x=\"%d\" y=\"%d\" width=\"%d\" height=\"%d\" style=\"fill:%s;\" />\n", x, y, space, height, barColor));

            // If numDays <= 7, display the pai_7_day and pai_day values above the bar
            if (numDays <= 7) {
                // Calculate the font size dynamically: half the width of the bar
                int fontSize = space / 2;  // Font size is 50% of the bar width

                // Position the text horizontally centered above the bar
                int textX = x + space / 2;
                int textY = y - 12;  // Position text slightly above the bar

                int paiDayTextY = textY - fontSize - 5;  // Position the pai_day text 5px above pai_7_day text
                svgBuilder.append(String.format("<text x=\"%d\" y=\"%d\" font-family=\"Arial\" font-size=\"%d\" fill=\"white\" text-anchor=\"middle\">%d</text>\n", textX, paiDayTextY, fontSize, pai7Day));

                svgBuilder.append(String.format("<text x=\"%d\" y=\"%d\" font-family=\"Arial\" font-size=\"%d\" fill=\"white\" text-anchor=\"middle\">%s</text>\n", textX, textY, fontSize, (paiDay > 0 ? "+" + paiDay : String.valueOf(paiDay))));

            }
        }

        // Add a single red line at y = 100 (which is at y = svgHeight - 100 in the SVG coordinate system)
        svgBuilder.append("<line x1=\"0\" y1=\"" + (svgHeight - 100) + "\" x2=\"800\" y2=\"" + (svgHeight - 100) + "\" stroke=\"red\" stroke-width=\"2\" />\n");

        // Close the bar group
        svgBuilder.append("</g>\n");

        // Add the y-axis label ("PAI")
        svgBuilder.append("<text x=\"10\" y=\"" + svgHeight / 2 + "\" font-family=\"Arial\" font-size=\"16\" fill=\"black\" text-anchor=\"middle\" transform=\"rotate(-90, 10, " + svgHeight / 2 + ")\">PAI</text>\n");

        // Close the SVG tag
        svgBuilder.append("</svg>");

        return svgBuilder.toString();
    }
}

