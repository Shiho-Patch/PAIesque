package org.ojrandom.paiesque.logging;

import android.database.Cursor;

import java.util.Arrays;

/**
 * Utility class for consistent database query logging
 * Provides different log levels based on query characteristics:
 * - DEBUG: Zero-row results and summaries
 * - WARN: Slow queries (>500ms)
 * - VERBOSE: Full SQL with parameters (when log level is VERBOSE)
 */
public class QueryLogger {
    private static final String TAG = "QueryLogger";
    private static final long SLOW_QUERY_THRESHOLD_MS = 500;

    /**
     * Log a query with timing and results
     * @param callerTag The tag of the calling class
     * @param sql The SQL query string
     * @param args The query arguments
     * @param startTime Start time in milliseconds
     * @param cursor The result cursor (can be null)
     * @return The duration in milliseconds
     */
    public static long logQuery(String callerTag, String sql, String[] args, long startTime, Cursor cursor) {
        long duration = System.currentTimeMillis() - startTime;
        int rowCount = (cursor != null) ? cursor.getCount() : -1;

        // Log zero-row results at DEBUG level
        if (rowCount == 0) {
            AppLogger.d(callerTag, "Query returned 0 rows: " + sql + " Args: " + Arrays.toString(args));
        }

        // Log slow queries at WARN level
        if (duration > SLOW_QUERY_THRESHOLD_MS) {
            AppLogger.w(callerTag, String.format("Slow query (%dms) returned %d rows: %s",
                    duration, rowCount, sql));
        }

        // Log full details at VERBOSE level
        if (AppLogger.getLogLevel() == AppLogger.Level.VERBOSE) {
            AppLogger.v(callerTag, String.format("Query (%dms) returned %d rows: %s Args: %s",
                    duration, rowCount, sql, Arrays.toString(args)));
        }

        return duration;
    }

    /**
     * Log an insert/update operation summary
     * @param callerTag The tag of the calling class
     * @param operation The operation type (INSERT, UPDATE, etc.)
     * @param table The table name
     * @param recordCount Number of records affected
     */
    public static void logBatchOperation(String callerTag, String operation, String table, int recordCount) {
        if (recordCount > 0) {
            AppLogger.d(callerTag, String.format("%s %d records into %s", operation, recordCount, table));
        }
    }

    /**
     * Log a summary query result (like COUNT, MIN, MAX)
     * @param callerTag The tag of the calling class
     * @param summary The summary description
     * @param result The result value
     */
    public static void logSummary(String callerTag, String summary, Object result) {
        AppLogger.d(callerTag, summary + ": " + result);
    }
}