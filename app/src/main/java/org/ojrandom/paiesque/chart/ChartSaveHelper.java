package org.ojrandom.paiesque.ui.chart;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Picture;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.DisplayMetrics;

import com.caverock.androidsvg.SVG;

import org.ojrandom.paiesque.logging.AppLogger;

import java.io.OutputStream;

/**
 * Helper to save chart as both SVG and PNG
 * Saves both files to Pictures/Paiesque folder with generated names
 */
public class ChartSaveHelper {
    private static final String TAG = "ChartSaveHelper";

    public interface SaveListener {
        void onSuccess();
        void onError(String message);
    }

    /**
     * Save both SVG and PNG to Pictures/Paiesque folder
     * No user interaction - uses generated filenames
     */
    public static void saveChart(Context context, String svgString, SaveListener listener) {
        if (svgString == null || svgString.isEmpty()) {
            if (listener != null) {
                listener.onError("No chart data to save");
            }
            return;
        }

        new Thread(() -> {
            try {
                // Generate timestamp for both files
                String timestamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss")
                        .format(new java.util.Date());

                // Save SVG file
                boolean svgSaved = saveSvgToPictures(context, svgString, timestamp);

                // Save PNG file
                boolean pngSaved = savePngToPictures(context, svgString, timestamp);

                if (svgSaved && pngSaved) {
                    AppLogger.d(TAG, "Both SVG and PNG saved successfully");
                    if (listener != null) {
                        listener.onSuccess();
                    }
                } else if (svgSaved) {
                    AppLogger.w(TAG, "SVG saved but PNG generation failed");
                    if (listener != null) {
                        listener.onSuccess(); // SVG is the primary format
                    }
                } else {
                    if (listener != null) {
                        listener.onError("Failed to save chart files");
                    }
                }

            } catch (Exception e) {
                AppLogger.e(TAG, "Error saving chart files", e);
                if (listener != null) {
                    listener.onError("Failed to save chart: " + e.getMessage());
                }
            }
        }).start();
    }

    /**
     * Save SVG file to Pictures/Paiesque folder
     */
    private static boolean saveSvgToPictures(Context context, String svgString, String timestamp) {
        try {
            String filename = "Paiesque_Chart_" + timestamp + ".svg";

            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/svg+xml");
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Paiesque");

            Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                AppLogger.e(TAG, "Failed to create MediaStore entry for SVG");
                return false;
            }

            try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    AppLogger.e(TAG, "Failed to open output stream for SVG");
                    return false;
                }
                out.write(svgString.getBytes());
                out.flush();

                AppLogger.d(TAG, "SVG saved successfully to Pictures/Paiesque: " + filename);
                return true;
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error saving SVG to Pictures", e);
            return false;
        }
    }

    /**
     * Generate PNG from SVG and save to Pictures folder
     */
    private static boolean savePngToPictures(Context context, String svgString, String timestamp) {
        try {
            AppLogger.d(TAG, "Starting PNG generation");

            // Parse the SVG
            SVG svg = SVG.getFromString(svgString);
            if (svg == null) {
                AppLogger.e(TAG, "Failed to parse SVG for PNG generation");
                return false;
            }

            // Get screen dimensions for PNG
            DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
            int width = displayMetrics.widthPixels;
            int height = (int)(width * 1.3); // Match chart aspect ratio

            // Render SVG to Picture
            Picture picture = svg.renderToPicture();
            if (picture == null) {
                AppLogger.e(TAG, "Failed to render SVG to Picture");
                return false;
            }

            // Create bitmap with transparency
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(android.graphics.Color.TRANSPARENT);

            // Draw the picture to canvas (scaling to fit)
            Canvas canvas = new Canvas(bitmap);

            // Calculate scaling to fit the picture to our desired dimensions
            float scaleX = (float) width / picture.getWidth();
            float scaleY = (float) height / picture.getHeight();
            float scale = Math.min(scaleX, scaleY);

            // Center the picture
            float left = (width - picture.getWidth() * scale) / 2;
            float top = (height - picture.getHeight() * scale) / 2;

            canvas.save();
            canvas.translate(left, top);
            canvas.scale(scale, scale);
            canvas.drawPicture(picture);
            canvas.restore();

            // Save to Pictures folder using MediaStore
            String filename = "Paiesque_Chart_" + timestamp + ".png";

            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, filename);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Paiesque");

            Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                AppLogger.e(TAG, "Failed to create MediaStore entry for PNG");
                return false;
            }

            try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    AppLogger.e(TAG, "Failed to open output stream for PNG");
                    return false;
                }
                boolean compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
                out.flush();

                if (compressed) {
                    AppLogger.d(TAG, "PNG saved successfully to Pictures/Paiesque: " + filename);
                    return true;
                } else {
                    AppLogger.e(TAG, "Failed to compress PNG");
                    return false;
                }
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error saving PNG to Pictures", e);
            return false;
        }
    }
}