package org.ojrandom.paiesque.repositories;

public interface PreferencesRepository {
    long getLastModifiedTime();
    void setLastModifiedTime(long time);
}