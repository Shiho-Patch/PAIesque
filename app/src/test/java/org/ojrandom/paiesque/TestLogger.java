package org.ojrandom.paiesque;

public class TestLogger implements Logger {
    @Override
    public void debug(String tag, String message) {
        System.out.println("DEBUG: " + tag + " - " + message);
    }

    @Override
    public void info(String tag, String message) {
        System.out.println("INFO: " + tag + " - " + message);
    }

    @Override
    public void error(String tag, String message) {
        System.out.println("ERROR: " + tag + " - " + message);
    }
}
