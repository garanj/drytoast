package com.garan.drytoast.fixtures.dummy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.RestrictionsManager;
import android.os.Bundle;
import java.util.Arrays;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Test-only probe receiver in the fixture APK that reads its own
 * {@link RestrictionsManager#getApplicationRestrictions()} bundle and returns a deterministic
 * JSON snapshot via {@link #setResultData(String)} for Device Owner instrumented tests.
 */
public class RestrictionsProbeReceiver extends BroadcastReceiver {
    public static final String ACTION_PROBE = "com.garan.drytoast.fixtures.dummy.PROBE_RESTRICTIONS";

    @Override
    public void onReceive(Context context, Intent intent) {
        RestrictionsManager rm = (RestrictionsManager) context.getSystemService(Context.RESTRICTIONS_SERVICE);
        Bundle bundle = rm != null ? rm.getApplicationRestrictions() : null;
        JSONObject out = new JSONObject();
        if (bundle != null) {
            TreeSet<String> sortedKeys = new TreeSet<>(bundle.keySet());
            for (String key : sortedKeys) {
                try {
                    @SuppressWarnings("deprecation")
                    Object value = bundle.get(key);
                    if (value instanceof String[]) {
                        out.put(key, new JSONArray(Arrays.asList((String[]) value)));
                    } else {
                        out.put(key, value);
                    }
                } catch (Exception ignored) {
                    // Best-effort probe serialization
                }
            }
        }
        setResultCode(1);
        setResultData(out.toString());
    }
}
