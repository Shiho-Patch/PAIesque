package org.ojrandom.paiesque.data;

import android.content.Context;
import android.net.Uri;

import org.ojrandom.paiesque.repositories.PreferencesRepository;
import org.ojrandom.paiesque.repositories.SharedPreferencesRepository;

public class GadgetbridgeDB {

    private final DatabaseHelper dbHelper;
    private final Context context;
    private final Uri uri;
    private boolean isCopied;

    private final DatabaseFileCopier databaseFileCopier;

    private final PaiesqueDBManager paiesqueManager;

    public GadgetbridgeDB(Context context, Uri uri) {
        this.context = context;
        this.uri = uri;
        this.dbHelper = new DatabaseHelper();
        this.paiesqueManager = new PaiesqueDBManager(context);

        PreferencesRepository prefsRepo = new SharedPreferencesRepository(context);
        this.databaseFileCopier = new DatabaseFileCopier(context, uri, prefsRepo);
    }

    public String copyDbToInternal() {
        String dbPath = databaseFileCopier.copyDbToInternal();
        if(dbPath != null) {
            this.isCopied = true;
        }
        return dbPath;
    }

    public void close() {
        dbHelper.closeDatabase();
    }

}