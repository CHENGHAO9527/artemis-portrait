package com.limelight.utils;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Display;

import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.NvHTTP;

import org.json.JSONArray;

import java.util.ArrayList;

/**
 * Persists the last passively backgrounded stream session so returning to the app
 * can seamlessly auto-reconnect without tapping "Resume" manually.
 */
public final class AutoReconnectManager {
    private static final String PREF_NAME = "PortraitAutoReconnect";
    private static final long MAX_SESSION_AGE_MS = 30L * 60L * 1000L; // 30 minutes

    private static final String KEY_PENDING = "pending";
    private static final String KEY_SAVED_AT_MS = "saved_at_ms";
    private static final String KEY_HOST = "host";
    private static final String KEY_PORT = "port";
    private static final String KEY_HTTPS_PORT = "https_port";
    private static final String KEY_APP_NAME = "app_name";
    private static final String KEY_APP_UUID = "app_uuid";
    private static final String KEY_APP_ID = "app_id";
    private static final String KEY_APP_HDR = "app_hdr";
    private static final String KEY_UNIQUE_ID = "unique_id";
    private static final String KEY_PC_UUID = "pc_uuid";
    private static final String KEY_PC_NAME = "pc_name";
    private static final String KEY_VDISPLAY = "vdisplay";
    private static final String KEY_SERVER_COMMANDS = "server_commands";
    private static final String KEY_SERVER_CERT_B64 = "server_cert_b64";
    private static final String KEY_DISPLAY_ID = "display_id";
    private static final String KEY_MANUAL_ORIENTATION = "manual_orientation";

    public static final String EXTRA_AUTO_RECONNECT = "PortraitAutoReconnect";

    private AutoReconnectManager() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static synchronized void saveSession(Context context, Intent sourceIntent) {
        if (context == null || sourceIntent == null) {
            return;
        }

        String host = sourceIntent.getStringExtra(Game.EXTRA_HOST);
        int appId = sourceIntent.getIntExtra(Game.EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID);
        if (TextUtils.isEmpty(host) || appId == StreamConfiguration.INVALID_APP_ID) {
            clear(context);
            return;
        }

        SharedPreferences.Editor editor = prefs(context).edit();
        editor.putBoolean(KEY_PENDING, true);
        editor.putLong(KEY_SAVED_AT_MS, System.currentTimeMillis());
        editor.putString(KEY_HOST, host);
        editor.putInt(KEY_PORT, sourceIntent.getIntExtra(Game.EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT));
        editor.putInt(KEY_HTTPS_PORT, sourceIntent.getIntExtra(Game.EXTRA_HTTPS_PORT, 0));
        editor.putString(KEY_APP_NAME, sourceIntent.getStringExtra(Game.EXTRA_APP_NAME));
        editor.putString(KEY_APP_UUID, sourceIntent.getStringExtra(Game.EXTRA_APP_UUID));
        editor.putInt(KEY_APP_ID, appId);
        editor.putBoolean(KEY_APP_HDR, sourceIntent.getBooleanExtra(Game.EXTRA_APP_HDR, false));
        editor.putString(KEY_UNIQUE_ID, sourceIntent.getStringExtra(Game.EXTRA_UNIQUEID));
        editor.putString(KEY_PC_UUID, sourceIntent.getStringExtra(Game.EXTRA_PC_UUID));
        editor.putString(KEY_PC_NAME, sourceIntent.getStringExtra(Game.EXTRA_PC_NAME));
        editor.putBoolean(KEY_VDISPLAY, sourceIntent.getBooleanExtra(Game.EXTRA_VDISPLAY, false));
        editor.putInt(KEY_DISPLAY_ID, sourceIntent.getIntExtra(Game.EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY));
        int manualOrient = sourceIntent.getIntExtra(Game.EXTRA_MANUAL_ORIENTATION, android.content.res.Configuration.ORIENTATION_UNDEFINED);
        if (manualOrient == android.content.res.Configuration.ORIENTATION_PORTRAIT
                || manualOrient == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            editor.putInt(KEY_MANUAL_ORIENTATION, manualOrient);
        } else {
            editor.remove(KEY_MANUAL_ORIENTATION);
        }

        ArrayList<String> serverCommands = sourceIntent.getStringArrayListExtra(Game.EXTRA_SERVER_COMMANDS);
        if (serverCommands != null) {
            JSONArray jsonArray = new JSONArray();
            for (String cmd : serverCommands) {
                jsonArray.put(cmd);
            }
            editor.putString(KEY_SERVER_COMMANDS, jsonArray.toString());
        } else {
            editor.remove(KEY_SERVER_COMMANDS);
        }

        byte[] certBytes = sourceIntent.getByteArrayExtra(Game.EXTRA_SERVER_CERT);
        if (certBytes != null && certBytes.length > 0) {
            editor.putString(KEY_SERVER_CERT_B64, Base64.encodeToString(certBytes, Base64.NO_WRAP));
        } else {
            editor.remove(KEY_SERVER_CERT_B64);
        }

        editor.apply();
        LimeLog.info("AutoReconnectManager: saved session for host=" + host + " appId=" + appId);
    }

    public static synchronized void clear(Context context) {
        if (context == null) {
            return;
        }
        prefs(context).edit().clear().apply();
    }

    public static synchronized boolean hasPendingReconnect(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences sp = prefs(context);
        if (!sp.getBoolean(KEY_PENDING, false)) {
            return false;
        }
        long savedAtMs = sp.getLong(KEY_SAVED_AT_MS, 0L);
        long ageMs = System.currentTimeMillis() - savedAtMs;
        if (savedAtMs <= 0L || ageMs < 0L || ageMs > MAX_SESSION_AGE_MS) {
            clear(context);
            return false;
        }
        String host = sp.getString(KEY_HOST, null);
        int appId = sp.getInt(KEY_APP_ID, StreamConfiguration.INVALID_APP_ID);
        if (TextUtils.isEmpty(host) || appId == StreamConfiguration.INVALID_APP_ID) {
            clear(context);
            return false;
        }
        return true;
    }

    /**
     * Atomically consumes the saved reconnect session and returns the Game launch Intent.
     * Always clears the pending state before returning to prevent reconnect loops.
     */
    public static synchronized Intent consumeReconnectIntent(Context context) {
        if (!hasPendingReconnect(context)) {
            return null;
        }

        SharedPreferences sp = prefs(context);
        Intent intent = new Intent(context, Game.class);
        intent.putExtra(Game.EXTRA_HOST, sp.getString(KEY_HOST, null));
        intent.putExtra(Game.EXTRA_PORT, sp.getInt(KEY_PORT, NvHTTP.DEFAULT_HTTP_PORT));
        intent.putExtra(Game.EXTRA_HTTPS_PORT, sp.getInt(KEY_HTTPS_PORT, 0));
        intent.putExtra(Game.EXTRA_APP_NAME, sp.getString(KEY_APP_NAME, null));
        intent.putExtra(Game.EXTRA_APP_UUID, sp.getString(KEY_APP_UUID, null));
        intent.putExtra(Game.EXTRA_APP_ID, sp.getInt(KEY_APP_ID, StreamConfiguration.INVALID_APP_ID));
        intent.putExtra(Game.EXTRA_APP_HDR, sp.getBoolean(KEY_APP_HDR, false));
        intent.putExtra(Game.EXTRA_UNIQUEID, sp.getString(KEY_UNIQUE_ID, null));
        intent.putExtra(Game.EXTRA_PC_UUID, sp.getString(KEY_PC_UUID, null));
        intent.putExtra(Game.EXTRA_PC_NAME, sp.getString(KEY_PC_NAME, null));
        intent.putExtra(Game.EXTRA_VDISPLAY, sp.getBoolean(KEY_VDISPLAY, false));
        intent.putExtra(Game.EXTRA_DISPLAY_ID, sp.getInt(KEY_DISPLAY_ID, Display.DEFAULT_DISPLAY));
        int manualOrient = sp.getInt(KEY_MANUAL_ORIENTATION, android.content.res.Configuration.ORIENTATION_UNDEFINED);
        if (manualOrient == android.content.res.Configuration.ORIENTATION_PORTRAIT
                || manualOrient == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            intent.putExtra(Game.EXTRA_MANUAL_ORIENTATION, manualOrient);
        }
        intent.putExtra(EXTRA_AUTO_RECONNECT, true);

        String serverCommandsJson = sp.getString(KEY_SERVER_COMMANDS, null);
        if (!TextUtils.isEmpty(serverCommandsJson)) {
            try {
                JSONArray array = new JSONArray(serverCommandsJson);
                ArrayList<String> cmds = new ArrayList<>(array.length());
                for (int i = 0; i < array.length(); i++) {
                    cmds.add(array.optString(i));
                }
                intent.putStringArrayListExtra(Game.EXTRA_SERVER_COMMANDS, cmds);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        String certB64 = sp.getString(KEY_SERVER_CERT_B64, null);
        if (!TextUtils.isEmpty(certB64)) {
            try {
                intent.putExtra(Game.EXTRA_SERVER_CERT, Base64.decode(certB64, Base64.NO_WRAP));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        // Clear immediately before launching so errors or user cancel can never loop
        clear(context);
        LimeLog.info("AutoReconnectManager: consumed saved session for auto-reconnect");
        return intent;
    }
}
