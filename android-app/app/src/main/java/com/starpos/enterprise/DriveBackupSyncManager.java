
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DriveBackupSyncManager {

    public interface SyncCallback {
        void onSuccess(String result);
        void onFailure(String error);
    }

    private static final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private static final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private DriveBackupSyncManager() {
    }

    public static void syncBackup(
            Activity activity,
            File backupFile,
            SyncCallback callback
    ) {

        if (activity == null || activity.isFinishing()) {
            notifyFailure(callback, "Activity is unavailable.");
            return;
        }

        if (backupFile == null ||
                !backupFile.exists() ||
                !backupFile.isFile() ||
                backupFile.length() <= 0) {

            notifyFailure(callback, "Backup file is missing or empty.");
            return;
        }

        GoogleDriveAuthManager authManager =
                new GoogleDriveAuthManager(activity);

        authManager.requestDriveAccess(
                new GoogleDriveAuthManager.AuthCallback() {

                    @Override
                    public void onSuccess(String accessToken) {

                        executor.execute(() -> {

                            try {

                                String result =
                                        DriveBackupUploader.uploadBackup(
                                                backupFile,
                                                accessToken
                                        );

                                mainHandler.post(() ->
                                        notifySuccess(callback, result)
                                );

                            } catch (Exception e) {

                                String error = e.getMessage();

                                mainHandler.post(() ->
                                        notifyFailure(
                                                callback,
                                                error == null
                                                        ? "Drive upload failed."
                                                        : error
                                        )
                                );
                            }
                        });
                    }

                    @Override
                    public void onFailure(String error) {
                        notifyFailure(callback, error);
                    }
                }
        );
    }

    private static void notifySuccess(
            SyncCallback callback,
            String result
    ) {
        if (callback != null) {
            callback.onSuccess(result);
        }
    }

    private static void notifyFailure(
            SyncCallback callback,
            String error
    ) {
        if (callback != null) {
            callback.onFailure(error);
        }
    }
}
