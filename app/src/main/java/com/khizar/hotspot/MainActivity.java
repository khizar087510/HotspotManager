package com.khizar.hotspot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LinearLayout list;
    private SharedPreferences names;
    private boolean visible;
    private boolean scanning;

    private final Runnable tick = new Runnable() {
        public void run() {
            refresh();
            main.postDelayed(this, 5000);
        }
    };

    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> refresh();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        HiddenApiBypass.addHiddenApiExemptions("Landroid/net/wifi/");
        names = getSharedPreferences("names", MODE_PRIVATE);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        list.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
        Shizuku.addRequestPermissionResultListener(permission);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        main.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        main.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permission);
        worker.shutdown();
        super.onDestroy();
    }

    private void refresh() {
        if (!visible || worker.isShutdown()) return;
        if (!Shizuku.pingBinder()) {
            scan();
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            message("Block karne ke liye Shizuku ki ijazat chahiye.");
            button("Ijazat dein", () -> Shizuku.requestPermission(1));
            return;
        }
        worker.execute(() -> {
            try {
                Map<String, String> clients = Hotspot.clients();
                List<String> blocked = Hotspot.blocked();
                main.post(() -> show(clients, blocked));
            } catch (Exception e) {
                main.post(() -> message("Error: " + reason(e)));
            }
        });
    }

    /** List-only mode, used when Shizuku is not running. */
    private void scan() {
        if (scanning) return;
        scanning = true;
        if (list.getChildCount() == 0) message("Devices dhoond raha hoon...");
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        LinkProperties link = cm.getLinkProperties(cm.getActiveNetwork());
        String internet = link == null ? null : link.getInterfaceName();
        worker.execute(() -> {
            try {
                List<String> found = Scanner.scan(internet);
                main.post(() -> {
                    scanning = false;
                    showScan(found);
                });
            } catch (Exception e) {
                main.post(() -> {
                    scanning = false;
                    message("Error: " + reason(e));
                });
            }
        });
    }

    private void showScan(List<String> found) {
        if (found == null) {
            message("Hotspot nahi mila. Hotspot on karein.");
        } else {
            list.removeAllViews();
            title("Connected (" + found.size() + ")");
            for (String ip : found) text("\nDevice\n" + ip);
            text("\nSirf list mode. Kuch devices ping ka jawab nahi dete, woh yahan nazar "
                    + "nahi aate. Block karne ke liye Shizuku chahiye.");
        }
        button("Refresh", this::refresh);
    }

    private void show(Map<String, String> clients, List<String> blocked) {
        list.removeAllViews();
        int connected = 0;
        for (String mac : clients.keySet()) if (!blocked.contains(mac)) connected++;
        title("Connected (" + connected + ")");
        if (connected == 0) text("Koi device nahi. Hotspot on hai?");
        for (Map.Entry<String, String> c : clients.entrySet()) {
            String mac = c.getKey();
            if (!blocked.contains(mac)) device(mac, c.getValue(), false);
        }
        title("Blocked (" + blocked.size() + ")");
        for (String mac : blocked) device(mac, null, true);
        button("Refresh", this::refresh);
    }

    private void device(String mac, String ip, boolean isBlocked) {
        TextView label = text("\n" + names.getString(mac, "Device") + "\n"
                + (ip == null ? "" : ip + "  •  ") + mac);
        label.setOnClickListener(v -> rename(mac));
        button(isBlocked ? "Unblock" : "Block", () -> worker.execute(() -> {
            try {
                Hotspot.setBlocked(mac, !isBlocked);
                main.post(this::refresh);
            } catch (Exception e) {
                main.post(() -> Toast.makeText(this, reason(e), Toast.LENGTH_LONG).show());
            }
        }));
    }

    private void rename(String mac) {
        EditText input = new EditText(this);
        input.setText(names.getString(mac, ""));
        new AlertDialog.Builder(this)
                .setTitle("Device ka naam")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) names.edit().remove(mac).apply();
                    else names.edit().putString(mac, name).apply();
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String reason(Throwable e) {
        while (e.getCause() != null) e = e.getCause();
        return e.getClass().getSimpleName() + ": " + e.getMessage();
    }

    private void message(String s) {
        list.removeAllViews();
        text(s);
    }

    private void title(String s) {
        text("\n" + s).setTextSize(20);
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        list.addView(t);
        return t;
    }

    private void button(String s, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }
}
