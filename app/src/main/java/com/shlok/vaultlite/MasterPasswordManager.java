package com.shlok.vaultlite;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

public class MasterPasswordManager {

    private static final String PREF_NAME = "vaultlite_master_pref";
    private static final String KEY_PASSWORD = "master_password";
    private static final String KEY_ENABLED = "master_password_enabled";
    private static final String KEY_DECLINED = "user_declined_master_password";

    public static void saveMasterPassword(Context context, String password) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences prefs = EncryptedSharedPreferences.create(
                    context,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            prefs.edit()
                    .putString(KEY_PASSWORD, password)
                    .putBoolean(KEY_ENABLED, true)
                    .apply();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static String getMasterPassword(Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences prefs = EncryptedSharedPreferences.create(
                    context,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            return prefs.getBoolean(KEY_ENABLED, false) ? prefs.getString(KEY_PASSWORD, null) : null;

        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    public static boolean isMasterPasswordDeclined(Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences prefs = EncryptedSharedPreferences.create(
                    context,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            return prefs.getBoolean(KEY_DECLINED, false);

        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    public static void setDeclined(Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences prefs = EncryptedSharedPreferences.create(
                    context,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            prefs.edit().putBoolean(KEY_DECLINED, true).apply();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void disableMasterPassword(Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences prefs = EncryptedSharedPreferences.create(
                    context,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            prefs.edit()
                    .putBoolean(KEY_ENABLED, false)
                    .putBoolean(KEY_DECLINED, true) // 👈 Add this line
                    .remove(KEY_PASSWORD)
                    .apply();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

}
