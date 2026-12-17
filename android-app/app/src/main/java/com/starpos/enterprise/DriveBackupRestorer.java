
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;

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
    ) throws IOException {

        if (context == null) {
            throw new IOException("Context is unavailable.");
        }

        if (driveFileId == null ||
                driveFileId.trim().isEmpty()) {

            throw new IOException("Drive file ID is missing.");
        }

        if (accessToken == null ||
                accessToken.trim().isEmpty()) {

            throw new IOException("Access token is missing.");
        }

        File documentsFolder =
                context.getExternalFilesDir(
                        Environment.DIRECTORY_DOCUMENTS
                );

        if (documentsFolder == null) {
            throw new IOException(
                    "Device storage is unavailable."
            );
        }

        File restoreFolder = new File(
                documentsFolder,
                "STAR_POS_RESTORE_TEMP"
        );

        if (!restoreFolder.exists() &&
                !restoreFolder.mkdirs()) {

            throw new IOException(
                    "Restore folder could not be created."
            );
        }

        File downloadedFile = new File(
                restoreFolder,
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
                        "Google Drive download failed. HTTP: "
                                + responseCode
                );
            }

            try (
                    InputStream input =
                            connection.getInputStream();

                    FileOutputStream output =
                            new FileOutputStream(downloadedFile)
            ) {

                byte[] buffer = new byte[8192];

                int length;

                while ((length = input.read(buffer)) != -1) {

                    output.write(buffer, 0, length);
                }

                output.flush();
                output.getFD().sync();
            }

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }

        if (!downloadedFile.exists() ||
                downloadedFile.length() <= 0) {

            throw new IOException(
                    "Downloaded backup is empty."
            );
        }

        String result = checkDatabase(downloadedFile);

        if (!"ok".equalsIgnoreCase(result)) {

            throw new IOException(
                    "Downloaded database is invalid: "
                            + result
            );
        }

        return downloadedFile;
    }

    private static String checkDatabase(File file) {

        SQLiteDatabase database = null;
        Cursor cursor = null;

        try {

            database = SQLiteDatabase.openDatabase(
                    file.getAbsolutePath(),
                    null,
                    SQLiteDatabase.OPEN_READONLY
            );

            cursor = database.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }

            return "No result";

        } catch (Exception e) {

            return e.getMessage() == null
                    ? "Database could not be opened."
                    : e.getMessage();

        } finally {

            if (cursor != null) {
                cursor.close();
            }

            if (database != null) {
                database.close();
            }
        }
    }
}
