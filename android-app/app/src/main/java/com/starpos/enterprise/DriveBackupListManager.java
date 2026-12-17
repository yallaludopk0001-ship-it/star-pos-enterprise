
package com.starpos.enterprise;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

public class DriveBackupListManager {

    private DriveBackupListManager() {
    }

    public static List<DriveBackupInfo> getBackups(
            String accessToken
    ) throws Exception {

        if (accessToken == null ||
                accessToken.trim().isEmpty()) {
            throw new Exception("Google access token missing.");
        }

        String query = "trashed = false and name contains 'STAR_POS_'";

        String urlText =
                "https://www.googleapis.com/drive/v3/files"
                + "?q=" + URLEncoder.encode(query, "UTF-8")
                + "&orderBy=modifiedTime%20desc"
                + "&pageSize=100"
                + "&fields=files(id,name,mimeType,size,modifiedTime)";

        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection)
                    new URL(urlText).openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(60000);
            connection.setReadTimeout(60000);

            connection.setRequestProperty(
                    "Authorization",
                    "Bearer " + accessToken
            );

            int responseCode = connection.getResponseCode();

            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new Exception(
                        "Google Drive list failed. HTTP: "
                        + responseCode
                );
            }

            StringBuilder response = new StringBuilder();

            try (InputStream input = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(input, "UTF-8"))) {

                String line;

                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
            }

            JSONObject json = new JSONObject(response.toString());

            JSONArray files = json.optJSONArray("files");

            List<DriveBackupInfo> backups = new ArrayList<>();

            if (files == null) {
                return backups;
            }

            for (int i = 0; i < files.length(); i++) {

                JSONObject file = files.getJSONObject(i);

                String id = file.optString("id", "");
                String name = file.optString("name", "");

                if (id.isEmpty() ||
                        !name.startsWith("STAR_POS_") ||
                        !name.endsWith(".db")) {
                    continue;
                }

                String modifiedTime =
                        file.optString("modifiedTime", "Unknown");

                String fileSize =
                        file.has("size")
                                ? file.optString("size")
                                : "Unknown";

                backups.add(
                        new DriveBackupInfo(
                                id,
                                name,
                                modifiedTime,
                                fileSize
                        )
                );
            }

            return backups;

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
