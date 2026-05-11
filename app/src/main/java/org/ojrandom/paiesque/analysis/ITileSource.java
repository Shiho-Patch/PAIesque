package org.ojrandom.paiesque.analysis;

/**
 * Minimal interface for tile sources used in the offline map UI.
 */
public interface ITileSource {
    String name();
    int getMinimumZoomLevel();
    int getMaximumZoomLevel();
}