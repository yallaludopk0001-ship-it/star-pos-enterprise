
package com.starpos.enterprise;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

public class DriveBackupUploader {

    private static final String UPLOAD_URL =
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable";

    private static final int TIMEOUT = 60000;

    public static String uploadBackup(
            File backupFile,
            String accessToken
    ) throws IOException {

        if (backupFile == null || !backupFile.exists()) {
            throw new IOException("Backup file not found.");
        }

        if (!backupFile.isFile() || backupFile.length() == 0) {
            throw new IOException("Backup file is empty or invalid.");
        }

        if (accessToken == null || accessToken.trim().isEmpty()) {
            throw new IOException("Google access token is missing.");
        }

        String sessionUrl = startUpload(
                backupFile,
                accessToken
        );

        return sendFile(
                backupFile,
                sessionUrl
        );
    }

    private static String startUpload(
            File file,
            String token
    ) throws IOException {

        HttpURLConnection connection = null;

        try {

            URL url = new URL(UPLOAD_URL);

            connection = (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT);
            connection.setReadTimeout(TIMEOUT);
            connection.setDoOutput(true);

            connection.setRequestProperty(
                    "Authorization",
                    "Bearer " + token
            );

            connection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=UTF-8"
            );

            connection.setRequestProperty(
                    "X-Upload-Content-Type",
                    "application/octet-stream"
            );

            connection.setRequestProperty(
                    "X-Upload-Content-Length",
                    String.valueOf(file.length())
            );

            String metadata =
                    "{\"name\":\"" + escapeJson(file.getName()) +
                    "\",\"mimeType\":\"application/octet-stream\"}";

            try (
                OutputStream output = connection.getOutputStream();
                BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(output, "UTF-8")
                )
            ) {
                writer.write(metadata);
                writer.flush();
            }

            int responseCode = connection.getResponseCode();

            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException(
                        "Upload session failed. HTTP: " +
                        responseCode + " " + readError(connection)
                );
            }

            String location = connection.getHeaderField("Location");

            if (location == null || location.trim().isEmpty()) {
                throw new IOException(
                        "Google Drive upload session URL missing."
                );
            }

            return location;

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String sendFile(
            File file,
            String sessionUrl
    ) throws IOException {

        HttpURLConnection connection = null;

        try {

            URL url = new URL(sessionUrl);

            connection = (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("PUT");
            connection.setConnectTimeout(TIMEOUT);
            connection.setReadTimeout(TIMEOUT);
            connection.setDoOutput(true);

            connection.setRequestProperty(
                    "Content-Type",
                    "application/octet-stream"
            );

            connection.setFixedLengthStreamingMode(file.length());

            try (
                FileInputStream input = new FileInputStream(file);
                OutputStream output = connection.getOutputStream()
            ) {

                byte[] buffer = new byte[8192];
                int length;

                while ((length = input.read(buffer)) != -1) {
                    output.write(buffer, 0, length);
                }

                output.flush();
            }

            int responseCode = connection.getResponseCode();

            if (responseCode == HttpURLConnection.HTTP_OK ||
                responseCode == HttpURLConnection.HTTP_CREATED) {

                return readResponse(connection);
            }

            throw new IOException(
                    "Google Drive upload failed. HTTP: " +
                    responseCode + " " + readError(connection)
            );

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readResponse(
            HttpURLConnection connection
    ) throws IOException {

        try (
            InputStream input = connection.getInputStream();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(input, "UTF-8")
            )
        ) {

            StringBuilder result = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                result.append(line);
            }

            return result.toString();
        }
    }

    private static String readError(
            HttpURLConnection connection
    ) {

        try {

            InputStream input = connection.getErrorStream();

            if (input == null) {
                return "";
            }

            try (
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(input, "UTF-8")
                )
            ) {

                StringBuilder result = new StringBuilder();
                String line;

                while ((line = reader.readLine()) != null) {
                    result.append(line);
                }

                return result.toString();
            }

        } catch (Exception e) {
            return "";
        }
    }

    private static String escapeJson(String value) {

        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }
}
