package com.shlok.vaultlite;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.google.firebase.messaging.FirebaseMessaging;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Log.d("VaultLite", "🔄 Device rebooted – refreshing FCM token...");

            FirebaseMessaging.getInstance().getToken()
                    .addOnSuccessListener(token -> {
                        Log.d("VaultLite", "🔐 FCM Token after boot: " + token);
                        TokenManager.updateTokenToFirestore(context, token); // Already part of your code
                    });
        }
    }
}
