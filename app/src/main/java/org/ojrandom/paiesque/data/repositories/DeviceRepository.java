// DeviceRepository.java
package org.ojrandom.paiesque.data.repositories;

import android.database.sqlite.SQLiteDatabase;

public class DeviceRepository {
    private static final String TAG = "DeviceRepository";
    private final SQLiteDatabase database;

    public DeviceRepository(SQLiteDatabase database) {
        this.database = database;
    }

}