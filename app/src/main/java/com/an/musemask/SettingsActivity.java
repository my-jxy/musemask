package com.an.musemask;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public class SettingsActivity extends Activity {

    private SharedPreferences prefs;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        // Edge-to-edge is enforced on recent Android versions: keep the
        // title clear of the status bar instead of sliding under the clock.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top;
            v.setPadding(pad, pad + top, pad, pad);
            return insets;
        });

        TextView title = new TextView(this);
        title.setText("Muse 伪装");
        title.setTextSize(22);
        root.addView(title);

        status = new TextView(this);
        status.setText("正在连接框架…");
        root.addView(status);

        addSwitch(root, "loc", "定位伪装（Whittier）");
        addSwitch(root, "tz", "时区 / 语言（America/Los_Angeles · en-US）");
        addSwitch(root, "sim", "SIM / 运营商（AT&T 310410）");
        addSwitch(root, "vpn", "隐藏 VPN 痕迹");
        addSwitch(root, "device", "机型伪装（Pixel 9 Pro 美版）");
        addSwitch(root, "wifi", "Wi-Fi 伪装（NETGEAR-5G）");
        addSwitch(root, "cell", "基站伪装（AT&T LTE/NR）");

        TextView note = new TextView(this);
        note.setText("开关修改后，重启 Muse 生效。作用域：com.facebook.aura");
        root.addView(note);

        setContentView(root);

        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService service) {
                prefs = service.getRemotePreferences("musemask");
                runOnUiThread(() -> {
                    status.setText("框架已连接：" + service.getFrameworkName()
                            + " " + service.getFrameworkVersion());
                    refreshSwitches(root);
                });
            }

            @Override
            public void onServiceDied(XposedService service) {
                runOnUiThread(() -> status.setText("框架服务已断开"));
            }
        });
    }

    private void addSwitch(LinearLayout root, String key, String label) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTag(key);
        sw.setChecked(true);
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (prefs != null) {
                prefs.edit().putBoolean(key, checked).apply();
            }
        });
        root.addView(sw);
    }

    private void refreshSwitches(LinearLayout root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i) instanceof Switch) {
                Switch sw = (Switch) root.getChildAt(i);
                String key = (String) sw.getTag();
                sw.setChecked(prefs.getBoolean(key, true));
            }
        }
    }
}
