
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

public class DriveBackupRestorer {

    private static final int TIMEOUT = 60000;

    private DriveBackupRestorer() {
    }

    public static File downloadAndVerify(
            Context context,
            String driveFileId,
            String accessToken
    ) throws Exception {

        if (driveFileId == null ||
                driveFileId.trim().isEmpty()) {

            throw new IOException(
                    "Google Drive file ID is missing."
            );
        }

        if (accessToken == null ||
                accessToken.trim().isEmpty()) {

            throw new IOException(
                    "Google Drive access token is missing."
            );
        }

        File folder = new File(
                context.getCacheDir(),
                "STAR_POS_RESTORE_TEMP"
        );

        if (!folder.exists() && !folder.mkdirs()) {
            throw new IOException(
                    "Restore temporary folder unavailable."
            );
        }

        File outputFile = new File(
                folder,
                "STAR_POS_RESTORE_TEMP.db"
        );

        HttpURLConnection connection = null;

        try {

            URL url = new URL(
                    "https://www.googleapis.com/drive/v3/files/"
                    + driveFileId
                    + "?alt=media"
            );

            connection =
                    (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("GET");

            connection.setConnectTimeout(TIMEOUT);
            connection.setReadTimeout(TIMEOUT);

            connection.setRequestProperty(
                    "Authorization",
                    "Bearer " + accessToken
            );

            int responseCode =
                    connection.getResponseCode();

            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException(
                        "Google Drive download failed. HTTP "
                        + responseCode
                );
            }

            try (
                    InputStream input =
                            connection.getInputStream();

                    FileOutputStream output =
                            new FileOutputStream(outputFile)
            ) {

                byte[] buffer = new byte[8192];

                int length;

                while ((length = input.read(buffer)) != -1) {
                    output.write(buffer, 0, length);
                }

                output.flush();
                output.getFD().sync();
            }

            verifyDatabase(outputFile);

            return outputFile;

        } catch (Exception e) {

            if (outputFile.exists()) {
                outputFile.delete();
            }

            throw e;

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void verifyDatabase(File file)
            throws Exception {

        if (!file.exists() || file.length() <= 0) {
            throw new IOException(
                    "Downloaded backup is empty."
            );
        }

        SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                        file.getAbsolutePath(),
                        null,
                        SQLiteDatabase.OPEN_READONLY
                );

        try {

            if (db.getVersion() < 5 || db.getVersion() > 12) {
                throw new IOException(
                        "Database Version 5 to 12 is required."
                );
            }

            Cursor cursor = db.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            try {

                if (!cursor.moveToFirst() ||
                        !"ok".equalsIgnoreCase(
                                cursor.getString(0)
                        )) {

                    throw new IOException(
                            "Downloaded database integrity check failed."
                    );
                }

            } finally {
                cursor.close();
            }

        } finally {
            db.close();
        }
    }
}
