package com.an.v102sender;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

public class SenderActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String mode = getIntent().getStringExtra("mode");
        String token = getIntent().getStringExtra("token");
        long now = System.currentTimeMillis();
        try {
            if ("exitcheck".equals(mode)) {
                Intent i = new Intent("com.an.musemask.EXIT_CHECK");
                i.setPackage("com.facebook.aura");
                i.putExtra("ts", now + 30000);
                if (token != null) i.putExtra("token", token);
                sendBroadcast(i);
                Log.i("V102SENDER", "exitcheck sent token=" + (token != null));
            } else if ("signal".equals(mode)) {
                Intent i = new Intent("com.an.musemask.EXIT_READING");
                i.setComponent(new ComponentName("com.an.musemask",
                        "com.an.musemask.ExitReadingReceiver"));
                i.putExtra("signal_report",
                        "{\"ts\":" + now + ",\"pkg\":\"com.facebook.aura\","
                                + "\"hooked\":false,\"marker\":\"appforged\"}");
                if (token != null) i.putExtra("token", token);
                sendBroadcast(i);
                Log.i("V102SENDER", "signal sent token=" + (token != null));
            } else {
                Intent i = new Intent("com.an.musemask.EXIT_READING");
                i.setComponent(new ComponentName("com.an.musemask",
                        "com.an.musemask.ExitReadingReceiver"));
                i.putExtra("reading",
                        "{\"ip\":\"203.0.113.106\",\"country\":\"ZA\",\"ts\":"
                                + now + ",\"pkg\":\"com.facebook.aura\"}");
                if (token != null) i.putExtra("token", token);
                sendBroadcast(i);
                Log.i("V102SENDER", "reading sent token=" + (token != null));
            }
        } catch (Throwable t) {
            Log.i("V102SENDER", "failed: " + t);
        }
        finish();
    }
}
