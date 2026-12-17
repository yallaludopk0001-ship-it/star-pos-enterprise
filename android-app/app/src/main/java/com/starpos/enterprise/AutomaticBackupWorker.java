
package com.starpos.enterprise;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class AutomaticBackupWorker extends Worker {

    public AutomaticBackupWorker(
            @NonNull Context context,
            @NonNull WorkerParameters params
    ) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean success = new AtomicBoolean(false);

        AutomaticBackupManager.createBackup(
                getApplicationContext(),

                new AutomaticBackupManager.BackupCallback() {

                    @Override
                    public void onSuccess(
                            java.io.File backupFile
                    ) {
                        success.set(true);
                        latch.countDown();
                    }

                    @Override
                    public void onFailure(String error) {
                        success.set(false);
                        latch.countDown();
                    }
                }
        );

        try {

            boolean completed = latch.await(
                    3,
                    TimeUnit.MINUTES
            );

            if (!completed) {
                return Result.retry();
            }

            return success.get()
                    ? Result.success()
                    : Result.retry();

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();
            return Result.retry();
        }
    }
}
