package org.ojrandom.paiesque.logging;

/**
 * Ultra-simple performance tracker
 * Just tracks one operation with a few key metrics
 */
public class PerformanceTracker {
    private final String tag;
    private final String operation;
    private final long startTime;
    private final StringBuilder metrics = new StringBuilder();

    public PerformanceTracker(String tag, String operation) {
        this.tag = tag;
        this.operation = operation;
        this.startTime = System.currentTimeMillis();
    }

    public void addMetric(String key, Object value) {
        if (metrics.length() > 0) {
            metrics.append(", ");
        }
        metrics.append(key).append("=").append(value);
    }

    public void stop() {
        long duration = System.currentTimeMillis() - startTime;
        String message = String.format("PERFORMNANCE: %s took %dms [%s]",
                operation, duration, metrics.toString());
        AppLogger.i(tag, message);
    }
}