
package com.starpos.enterprise;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentSender;
import android.app.PendingIntent;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;

import java.util.Collections;

public class GoogleDriveAuthManager {

    public static final int REQUEST_CODE = 7301;

    private static final String DRIVE_SCOPE =
            "https://www.googleapis.com/auth/drive.file";

    private final Activity activity;

    private AuthCallback callback;

    public interface AuthCallback {
        void onSuccess(String accessToken);
        void onFailure(String error);
    }

    public GoogleDriveAuthManager(Activity activity) {
        this.activity = activity;
    }

    public void requestDriveAccess(AuthCallback callback) {

        this.callback = callback;

        try {

            AuthorizationRequest request =
                    AuthorizationRequest.builder()
                    .setRequestedScopes(
                            Collections.singletonList(
                                    new Scope(DRIVE_SCOPE)
                            )
                    )
                    .build();

            Identity.getAuthorizationClient(activity)
                    .authorize(request)
                    .addOnSuccessListener(result -> {

                        if (result.hasResolution()) {

                            PendingIntent pendingIntent =
                                    result.getPendingIntent();

                            if (pendingIntent == null) {
                                notifyFailure(
                                        "Google authorization required."
                                );
                                return;
                            }

                            try {

                                activity.startIntentSenderForResult(
                                        pendingIntent.getIntentSender(),
                                        REQUEST_CODE,
                                        null,
                                        0,
                                        0,
                                        0
                                );

                            } catch (IntentSender.SendIntentException e) {

                                notifyFailure(e.getMessage());
                            }

                        } else {

                            deliverToken(result);
                        }
                    })
                    .addOnFailureListener(e ->
                            notifyFailure(e.getMessage())
                    );

        } catch (Exception e) {

            notifyFailure(e.getMessage());
        }
    }

    public boolean handleActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {

        if (requestCode != REQUEST_CODE) {
            return false;
        }

        if (resultCode != Activity.RESULT_OK || data == null) {
            notifyFailure("Google Drive permission was not granted.");
            return true;
        }

        try {

            AuthorizationResult result =
                    Identity.getAuthorizationClient(activity)
                    .getAuthorizationResultFromIntent(data);

            deliverToken(result);

        } catch (Exception e) {

            notifyFailure(e.getMessage());
        }

        return true;
    }

    private void deliverToken(AuthorizationResult result) {

        String token = result.getAccessToken();

        if (token == null || token.trim().isEmpty()) {
            notifyFailure("Google access token not received.");
            return;
        }

        if (callback != null) {
            callback.onSuccess(token);
        }
    }

    private void notifyFailure(String error) {

        if (callback != null) {
            callback.onFailure(
                    error == null ? "Unknown Google authorization error."
                            : error
            );
        }
    }
}
