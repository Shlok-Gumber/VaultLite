package com.shlok.vaultlite;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;
import java.security.MessageDigest;

public class DecoyManager {
    private static final String PREFS = "decoy_prefs";

    /** Returns a non‑null Uri if enteredPwd matches a decoy mapping for `encFileName`. */
    public static Uri getDecoyFileIfMatch(Context ctx, String encFileName, String enteredPwd) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String json = sp.getString(encFileName, null);
        if (json == null) return null;

        try {
            JSONObject obj  = new JSONObject(json);
            String savedHash = obj.getString("hash");
            String uriString = obj.getString("uri");

            String enteredHash = sha256(enteredPwd);
            if (savedHash.equals(enteredHash)) {
                Uri uri = Uri.parse(uriString);
                Log.d("DecoyManager",
                        "Decoy match! " + encFileName + " will show " + uri);
                return uri;
            }
        } catch (Exception e) {
            Log.e("DecoyManager", "Bad JSON for " + encFileName, e);
        }
        return null;
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes());
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (Exception e) {
            return input;
        }
    }
}
