
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;

public class DatabaseRestoreManager {

    private static final int REQUIRED_DB_VERSION = 5;

    private final Context appContext;

    public DatabaseRestoreManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public boolean hasPendingRestore() {
        File pendingFile = getPendingRestoreFile();
        return pendingFile.exists()
                && pendingFile.length() > 0;
    }

    public File getPendingRestoreFile() {
        File databaseFolder =
                appContext.getDatabasePath("star_pos.db")
                        .getParentFile();

        return new File(
                databaseFolder,
                "star_pos_restore_pending.db"
        );
    }

    public boolean verifyRestoreDatabase(File file)
            throws Exception {

        if (file == null || !file.exists()
                || file.length() <= 0) {
            throw new Exception(
                    "Restore file is missing or empty."
            );
        }

        SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                        file.getAbsolutePath(),
                        null,
                        SQLiteDatabase.OPEN_READONLY
                );

        try {
            if (db.getVersion() != REQUIRED_DB_VERSION) {
                throw new Exception(
                        "Database version mismatch. Version 5 required."
                );
            }

            Cursor cursor = db.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            try {
                if (!cursor.moveToFirst()
                        || !"ok".equalsIgnoreCase(
                                cursor.getString(0))) {
                    throw new Exception(
                            "SQLite integrity check failed."
                    );
                }
            } finally {
                cursor.close();
            }

            String[] requiredTables = {
                    "products",
                    "product_code_counter",
                    "sales",
                    "sale_items",
                    "bill_counter",
                    "suppliers",
                    "purchases",
                    "purchase_items",
                    "purchase_counter",
                    "customers",
                    "customer_transactions"
            };

            for (String table : requiredTables) {

                Cursor tableCursor = db.rawQuery(
                        "SELECT name FROM sqlite_master "
                                + "WHERE type='table' AND name=?",
                        new String[]{table}
                );

                try {
                    if (!tableCursor.moveToFirst()) {
                        throw new Exception(
                                "Required table missing: " + table
                        );
                    }
                } finally {
                    tableCursor.close();
                }
            }

            return true;

        } finally {
            db.close();
        }
    }
}
