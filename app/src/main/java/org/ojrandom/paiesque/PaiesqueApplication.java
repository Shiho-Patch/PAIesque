// PaiesqueApplication.java
package org.ojrandom.paiesque;

import android.app.Application;

import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.mapsforge.map.android.graphics.AndroidGraphicFactory;

public class PaiesqueApplication extends Application {
    private static final String TAG = "PaiesqueApplication";
    private static PaiesqueApplication instance;
    private DataManager dataManager;
    private ExecutorService backgroundExecutor;

    @Override
    public void onCreate() {
        super.onCreate();

        // --- osmdroid configuration (must be done before any MapView is created) ---
        org.osmdroid.config.Configuration.getInstance()
                .setUserAgentValue("Paiesque/1.0 (Android)");  // required by tile servers

        // Use the app's internal cache directory for osmdroid
        java.io.File basePath = new java.io.File(getCacheDir(), "osmdroid");
        java.io.File tileCache = new java.io.File(basePath, "tiles");
        org.osmdroid.config.Configuration.getInstance()
                .setOsmdroidBasePath(basePath);
        org.osmdroid.config.Configuration.getInstance()
                .setOsmdroidTileCache(tileCache);

        // Ensure the directories exist
        tileCache.mkdirs();

        // --- your existing initialisation ---
        AppLogger.initialize(this);

        org.mapsforge.map.android.graphics.AndroidGraphicFactory.createInstance(this);

        instance = this;
        backgroundExecutor = Executors.newFixedThreadPool(3);
        dataManager = DataManager.getInstance(this);
        AppLogger.d(TAG, "PaiesqueApplication initialized");
    }

    // Helper to recursively delete the tile cache
    private void deleteDir(java.io.File dir) {
        if (dir.isDirectory()) {
            for (java.io.File child : dir.listFiles()) {
                deleteDir(child);
            }
        }
        dir.delete();
    }

    public static PaiesqueApplication getInstance() {
        return instance;
    }

    public DataManager getDataManager() {
        return dataManager;
    }

    public ExecutorService getBackgroundExecutor() {
        return backgroundExecutor;
    }

    @Override
    public void onTerminate() {
        super.onTerminate();
        if (dataManager != null) {
            dataManager.cleanup();
        }
        if (backgroundExecutor != null && !backgroundExecutor.isShutdown()) {
            backgroundExecutor.shutdown();
        }
        AppLogger.d(TAG, "PaiesqueApplication terminated");
    }
}