package com.freeutils.homeautomation.util;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.freeutils.homeautomation.model.User;

public class SessionManager {
    private static final String PREF_NAME = "home_automation_session";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_NAME = "name";
    private static final String KEY_PHONE = "phone";
    private static final String KEY_EMAIL = "email";

    private final SharedPreferences prefs;

    public SessionManager(Context context) {
        Context appContext = context.getApplicationContext();
        SharedPreferences securePrefs;
        try {
            MasterKey masterKey = new MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            securePrefs = EncryptedSharedPreferences.create(
                    appContext,
                    PREF_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (Exception e) {
            // Fallback keeps the app functional on devices where encrypted prefs cannot initialize.
            securePrefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        }
        this.prefs = securePrefs;
    }

    public void saveSession(String token, User user) {
        prefs.edit()
                .putString(KEY_TOKEN, token)
                .putLong(KEY_USER_ID, user.getId())
                .putString(KEY_NAME, user.getName())
                .putString(KEY_PHONE, user.getPhone())
                .putString(KEY_EMAIL, user.getEmail())
                .apply();
    }

    public String getToken() {
        return prefs.getString(KEY_TOKEN, null);
    }

    public boolean isLoggedIn() {
        String token = getToken();
        return token != null && !token.trim().isEmpty();
    }

    public User getUser() {
        long id = prefs.getLong(KEY_USER_ID, -1);
        if (id <= 0) return null;
        return new User(id,
                prefs.getString(KEY_NAME, ""),
                prefs.getString(KEY_PHONE, ""),
                prefs.getString(KEY_EMAIL, ""));
    }

    public void clear() {
        prefs.edit().clear().apply();
    }
}
