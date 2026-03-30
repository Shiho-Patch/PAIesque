package org.ojrandom.paiesque.calculation.trimp;

/**
 * Utility class for lactate curve calculations
 * Based on scientific literature and fitness-dependent parameters
 *
 * Lactate values from published research:
 * - Untrained: Rest 1.2, LT 2.0, Max 6.0 mmol/L
 * - Recreational: Rest 1.0, LT 2.5, Max 8.0 mmol/L
 * - Trained: Rest 0.8, LT 3.0, Max 10.0 mmol/L
 * - Elite: Rest 0.6, LT 4.0, Max 12.0 mmol/L
 * <p>
 * Sources: Mader et al. (1976), Stagno et al. (2007), Jones & Carter (2000)
 */
public class LactateCalculator {

    /**
     * Get lactate parameters based on fitness level (0-100)
     * Returns array [rest, LT, max] in mmol/L
     * Uses continuous interpolation for smooth transitions
     */
    public static double[] getLactateParameters(double fitness) {
        // Define fixed points
        double[][] points = {
                {0, 1.2, 2.0, 6.0},   // fitness, rest, LT, max
                {33, 1.0, 2.5, 8.0},
                {67, 0.8, 3.0, 10.0},
                {100, 0.6, 4.0, 12.0}
        };

        // Find surrounding points
        int lowerIndex = 0;
        int upperIndex = points.length - 1;

        for (int i = 0; i < points.length - 1; i++) {
            if (fitness >= points[i][0] && fitness <= points[i + 1][0]) {
                lowerIndex = i;
                upperIndex = i + 1;
                break;
            }
        }

        // Linear interpolation
        double t = (fitness - points[lowerIndex][0]) /
                (points[upperIndex][0] - points[lowerIndex][0]);

        double lactateRest = points[lowerIndex][1] * (1 - t) + points[upperIndex][1] * t;
        double lactateLt = points[lowerIndex][2] * (1 - t) + points[upperIndex][2] * t;
        double lactateMax = points[lowerIndex][3] * (1 - t) + points[upperIndex][3] * t;

        return new double[]{lactateRest, lactateLt, lactateMax};
    }

    /**
     * Calculate lactate at a given heart rate
     * @param hr Current heart rate
     * @param hrRest Resting heart rate
     * @param hrLt Heart rate at lactate threshold
     * @param hrMax Maximum heart rate
     * @param fitness Fitness level (0-100, can be float for smooth interpolation)
     * @return Lactate in mmol/L
     */
    public static double calculateLactate(int hr, int hrRest, int hrLt, int hrMax, double fitness) {
        double[] params = getLactateParameters(fitness);
        double lactateRest = params[0];
        double lactateLt = params[1];
        double lactateMax = params[2];

        if (hr <= hrLt) {
            // Below LT: linear interpolation between rest and LT
            if (hrLt - hrRest > 0) {
                double progress = (hr - hrRest) / (double)(hrLt - hrRest);
                return lactateRest + (lactateLt - lactateRest) * progress;
            } else {
                return lactateRest;
            }
        } else {
            // Above LT: exponential from LT to max
            double excess = (hr - hrLt) / (double)(hrMax - hrLt);
            return lactateLt * Math.pow(lactateMax / lactateLt, excess);
        }
    }

    /**
     * Get fitness-based HR_LT suggestion with continuous interpolation
     * @param fitness Fitness level (0-100, can be float)
     * @param hrMax Maximum heart rate
     * @return Suggested HR at LT (continuous, smooth transitions)
     */
    public static int getFitnessBasedHrLtContinuous(double fitness, int hrMax) {
        double ltPercent;

        if (fitness <= 25) {
            // Untrained: 65-75%
            ltPercent = 0.65 + (fitness / 25.0) * 0.10;
        } else if (fitness <= 50) {
            // Recreational: 75-82%
            ltPercent = 0.75 + ((fitness - 25) / 25.0) * 0.07;
        } else if (fitness <= 75) {
            // Trained: 82-88%
            ltPercent = 0.82 + ((fitness - 50) / 25.0) * 0.06;
        } else {
            // Elite: 88-94%
            ltPercent = 0.88 + ((fitness - 75) / 25.0) * 0.06;
        }

        return (int) Math.round(hrMax * ltPercent);
    }

    /**
     * Legacy method for backward compatibility
     */
    public static int getFitnessBasedHrLt(int fitness, int hrMax) {
        return getFitnessBasedHrLtContinuous(fitness, hrMax);
    }

    /**
     * Get descriptive fitness level name
     */
    public static String getFitnessLevelName(int fitness) {
        if (fitness < 25) return "Untrained";
        if (fitness < 50) return "Recreational";
        if (fitness < 75) return "Trained";
        return "Elite";
    }

    /**
     * Get training zone for a given heart rate
     * @param hr Current heart rate
     * @param hrLt Heart rate at lactate threshold
     * @return Zone: 0=Low, 1=Moderate, 2=High
     */
    public static int getZone(int hr, int hrLt) {
        if (hr < hrLt * 0.85) {
            return 0; // Low zone
        } else if (hr < hrLt * 1.05) {
            return 1; // Moderate zone
        } else {
            return 2; // High zone
        }
    }

    /**
     * Get zone name
     */
    public static String getZoneName(int zone) {
        switch (zone) {
            case 0: return "Low";
            case 1: return "Moderate";
            case 2: return "High";
            default: return "Unknown";
        }
    }
}