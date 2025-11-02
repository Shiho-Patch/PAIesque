package org.ojrandom.paiesque;

public interface Logger {
    void debug(String tag, String message);
    void info(String tag, String message);
    void error(String tag, String message);
}