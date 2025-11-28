package org.ojrandom.paiesque;

import android.util.Log;

import org.ojrandom.paiesque.logging.AppLogger;

public class AndroidLogger implements Logger {
    @Override
    public void debug(String tag, String message) {
        AppLogger.d(tag, message);
    }

    @Override
    public void info(String tag, String message) {
        AppLogger.i(tag, message);
    }

    @Override
    public void error(String tag, String message) {
        AppLogger.e(tag, message);
    }
}