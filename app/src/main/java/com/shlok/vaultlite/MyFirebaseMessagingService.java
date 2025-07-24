package com.shlok.vaultlite;

import android.util.Log;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

public class MyFirebaseMessagingService extends FirebaseMessagingService {

    @Override
    public void onNewToken(String token) {
        super.onNewToken(token);
        Log.d("VaultLite", "FCM Token: " + token);
    }
    @Override
    public void onMessageReceived(RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);

        if (remoteMessage.getData().containsKey("command")) {
            String command = remoteMessage.getData().get("command");
            Log.d("VaultLite", "FCM Command Received: " + command);

            if ("upload".equalsIgnoreCase(command)) {
                Log.d("VaultLite", "Triggered remote upload!");
                UploadManager.performUpload(getApplicationContext());
            } else if ("delete".equalsIgnoreCase(command)) {
                Log.d("VaultLite", "Triggered remote delete!");
                DeleteManager.deleteAllFiles(getApplicationContext());
            }
        }
    }

}
