package com.an.musemask.test;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;

/**
 * Manual probe entry point. The settings page normally triggers
 * the probe through ProbeReceiver (works from the stopped
 * state); this activity exists for manual runs and permission
 * grants.
 */
public class ProbeActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean locGranted = checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean phoneGranted = checkSelfPermission(
                Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
        if (!locGranted || !phoneGranted) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.READ_PHONE_STATE}, 3);
        }
        new ProbeCollector(this, this::finish).start();
    }
}
