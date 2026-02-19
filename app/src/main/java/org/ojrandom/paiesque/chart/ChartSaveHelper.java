package org.ojrandom.paiesque.ui.chart;

import android.content.ContentResolver;
import android.net.Uri;

import org.ojrandom.paiesque.logging.AppLogger;

import java.io.OutputStream;

/**
 * Simple helper to save chart SVG to URI
 */
public class ChartSaveHelper {
    private static final String TAG = "ChartSaveHelper";

    public interface SaveListener {
        void onSuccess();
        void onError(String message);
    }

    /**
     * Save SVG string to URI in background thread
     */
    public static void saveSvgToUri(ContentResolver contentResolver,
                                    Uri uri,
                                    String svgString,
                                    SaveListener listener) {
        if (svgString == null || svgString.isEmpty()) {
            if (listener != null) {
                listener.onError("No chart data to save");
            }
            return;
        }

        new Thread(() -> {
            OutputStream os = null;
            try {
                os = contentResolver.openOutputStream(uri);
                if (os != null) {
                    os.write(svgString.getBytes());
                    os.flush();
                    AppLogger.d(TAG, "Chart saved successfully to: " + uri);
                    if (listener != null) {
                        listener.onSuccess();
                    }
                } else {
                    throw new Exception("Could not open output stream");
                }
            } catch (Exception e) {
                AppLogger.e(TAG, "Error saving chart", e);
                if (listener != null) {
                    listener.onError("Failed to save chart: " + e.getMessage());
                }
            } finally {
                if (os != null) {
                    try {
                        os.close();
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error closing stream", e);
                    }
                }
            }
        }).start();
    }
}