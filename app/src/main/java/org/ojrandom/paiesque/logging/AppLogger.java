// AppLogger.java
package org.ojrandom.paiesque.logging;

import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

public class AppLogger {
    private static final int MAX_LOG_ENTRIES = 5000;
    private static final CopyOnWriteArrayList<LogEntry> logEntries = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<LogUpdateListener> listeners = new CopyOnWriteArrayList<>();

    public enum Level { VERBOSE, DEBUG, INFO, WARN, ERROR }

    public static class LogEntry {
        public final long timestamp;
        public final Level level;
        public final String tag;
        public final String message;
        public final Throwable throwable;

        public LogEntry(long timestamp, Level level, String tag, String message, Throwable throwable) {
            this.timestamp = timestamp;
            this.level = level;
            this.tag = tag;
            this.message = message;
            this.throwable = throwable;
        }

        public boolean contains(String query) {
            return tag.toLowerCase().contains(query.toLowerCase()) ||
                    message.toLowerCase().contains(query.toLowerCase());
        }

        public boolean containsAllTerms(String[] searchTerms) {
            if (searchTerms == null || searchTerms.length == 0) {
                return true;
            }

            String searchableText = (tag + " " + message).toLowerCase();

            for (String term : searchTerms) {
                if (term != null && !term.trim().isEmpty()) {
                    if (!searchableText.contains(term.toLowerCase().trim())) {
                        return false;
                    }
                }
            }
            return true;
        }
    }

    public interface LogUpdateListener {
        void onLogUpdated(LogEntry entry);
        void onLogsCleared();
    }

    // Main logging methods that replace your existing Log calls
    public static void v(String tag, String message) {
        v(tag, message, null);
    }

    public static void v(String tag, String message, Throwable throwable) {
        logInternal(Level.VERBOSE, tag, message, throwable);
        Log.v(tag, message, throwable);
    }

    public static void d(String tag, String message) {
        d(tag, message, null);
    }

    public static void d(String tag, String message, Throwable throwable) {
        logInternal(Level.DEBUG, tag, message, throwable);
        Log.d(tag, message, throwable);
    }

    public static void i(String tag, String message) {
        i(tag, message, null);
    }

    public static void i(String tag, String message, Throwable throwable) {
        logInternal(Level.INFO, tag, message, throwable);
        Log.i(tag, message, throwable);
    }

    public static void w(String tag, String message) {
        w(tag, message, null);
    }

    public static void w(String tag, String message, Throwable throwable) {
        logInternal(Level.WARN, tag, message, throwable);
        if (throwable != null) {
            Log.w(tag, message, throwable);
        } else {
            Log.w(tag, message);
        }
    }

    public static void e(String tag, String message) {
        e(tag, message, null);
    }

    public static void e(String tag, String message, Throwable throwable) {
        logInternal(Level.ERROR, tag, message, throwable);
        Log.e(tag, message, throwable);
    }

    private static void logInternal(Level level, String tag, String message, Throwable throwable) {
        LogEntry entry = new LogEntry(System.currentTimeMillis(), level, tag, message, throwable);

        synchronized (logEntries) {
            logEntries.add(entry);
            if (logEntries.size() > MAX_LOG_ENTRIES) {
                logEntries.remove(0);
            }
        }

        // Notify listeners
        for (LogUpdateListener listener : listeners) {
            listener.onLogUpdated(entry);
        }
    }

    // Query methods
    public static List<LogEntry> getLogs(Level levelFilter, String searchQuery) {
        synchronized (logEntries) {
            List<LogEntry> filteredLogs = new ArrayList<>();
            String[] searchTerms = searchQuery != null ? searchQuery.split("\\s+") : null;

            for (LogEntry entry : logEntries) {
                boolean levelMatch = levelFilter == null || entry.level == levelFilter;
                boolean searchMatch = searchTerms == null || searchTerms.length == 0 ||
                        entry.containsAllTerms(searchTerms);

                if (levelMatch && searchMatch) {
                    filteredLogs.add(entry);
                }
            }
            Collections.reverse(filteredLogs);
            return filteredLogs;
        }
    }

    public static void clearLogs() {
        synchronized (logEntries) {
            logEntries.clear();
        }
        for (LogUpdateListener listener : listeners) {
            listener.onLogsCleared();
        }
    }

    public static String formatLogsAsText(List<LogEntry> logs) {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat dateFormat = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault());

        for (LogEntry entry : logs) {
            String time = dateFormat.format(new Date(entry.timestamp));
            sb.append(entry.level.name())
                    .append("/[")
                    .append(entry.tag)
                    .append("] ")
                    .append(time)
                    .append(": ")
                    .append(entry.message);

            if (entry.throwable != null) {
                sb.append("\n").append(Log.getStackTraceString(entry.throwable));
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    public static void addListener(LogUpdateListener listener) {
        listeners.add(listener);
    }

    public static void removeListener(LogUpdateListener listener) {
        listeners.remove(listener);
    }
}