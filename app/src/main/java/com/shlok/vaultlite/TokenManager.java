package com.shlok.vaultlite;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;

import java.util.HashMap;
import java.util.Map;

public class TokenManager {

    public static void updateTokenToFirestore(Context context, String token) {
        try {
            MasterKey key = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences securePrefs = EncryptedSharedPreferences.create(
                    context,
                    "vault_prefs",
                    key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            String username = securePrefs.getString("fcm_username", null);
            if (username == null) {
                Log.w("VaultLite", "⚠️ Username not set yet. Skipping token update.");
                return;
            }

            Map<String, Object> data = new HashMap<>();
            data.put("token", token);
            data.put("name", username);  // Consistent with your structure

            FirebaseFirestore.getInstance()
                    .collection("fcm_tokens")
                    .document(username)
                    .set(data, SetOptions.merge())
                    .addOnSuccessListener(unused ->
                            Log.d("VaultLite", "✅ Token saved under username: " + username))
                    .addOnFailureListener(e ->
                            Log.e("VaultLite", "❌ Error saving token", e));

        } catch (Exception e) {
            Log.e("VaultLite", "❌ Failed to update token to Firestore", e);
        }
    }
}
