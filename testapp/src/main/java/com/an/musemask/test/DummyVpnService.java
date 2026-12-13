package com.an.musemask.test;

import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;

public class DummyVpnService extends VpnService {

    private ParcelFileDescriptor fd;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            Builder builder = new Builder();
            builder.setSession("MuskTestVpn")
                    .addAddress("10.8.0.2", 32)
                    .addRoute("10.8.0.0", 24)
                    .addDnsServer("8.8.8.8");
            fd = builder.establish();
            Log.i("MUSKTEST", "dummy vpn established fd=" + fd);
        } catch (Throwable t) {
            Log.e("MUSKTEST", "vpn failed", t);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            if (fd != null) fd.close();
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
