package com.khizar.hotspot;

import android.net.MacAddress;
import android.net.wifi.SoftApConfiguration;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/** Everything that needs Shizuku (ADB shell) rights. */
class Hotspot {

    /** Connected devices as MAC -> IP addresses. */
    static Map<String, String> clients() throws Exception {
        List<String> tethered = new ArrayList<>();
        Pattern p = Pattern.compile("(\\S+) - TetheredState");
        for (String line : run("dumpsys", "tethering")) {
            Matcher m = p.matcher(line);
            if (m.find()) tethered.add(m.group(1));
        }
        Map<String, String> found = new LinkedHashMap<>();
        for (String line : run("ip", "neigh", "show")) {
            // 192.168.1.5 dev wlan2 lladdr aa:bb:cc:dd:ee:ff REACHABLE
            String[] f = line.trim().split("\\s+");
            if (f.length < 6 || !f[1].equals("dev") || !f[3].equals("lladdr")) continue;
            if (!tethered.contains(f[2])) continue;
            String state = f[f.length - 1];
            if (state.equals("FAILED") || state.equals("INCOMPLETE")) continue;
            String mac = f[4].toLowerCase();
            String old = found.get(mac);
            // Prefer showing IPv4 only; keep IPv6 when there is nothing else.
            boolean v4 = f[0].indexOf(':') < 0;
            if (old == null || (v4 && old.indexOf(':') >= 0)) found.put(mac, f[0]);
        }
        return found;
    }

    static List<String> blocked() throws Exception {
        Object config = call(wifi(), "getSoftApConfiguration");
        List<String> out = new ArrayList<>();
        for (Object mac : (List<?>) call(config, "getBlockedClientList")) {
            out.add(mac.toString().toLowerCase());
        }
        return out;
    }

    static void setBlocked(String mac, boolean block) throws Exception {
        Object service = wifi();
        Object config = call(service, "getSoftApConfiguration");

        List<MacAddress> list = new ArrayList<>();
        for (Object m : (List<?>) call(config, "getBlockedClientList")) list.add((MacAddress) m);
        MacAddress target = MacAddress.fromString(mac);
        list.remove(target);
        if (block) list.add(target);

        Class<?> builderClass = Class.forName("android.net.wifi.SoftApConfiguration$Builder");
        Object builder = builderClass.getConstructor(SoftApConfiguration.class).newInstance(config);
        builderClass.getMethod("setBlockedClientList", List.class).invoke(builder, list);
        Object updated = builderClass.getMethod("build").invoke(builder);

        Method set = service.getClass()
                .getMethod("setSoftApConfiguration", SoftApConfiguration.class, String.class);
        String caller = Shizuku.getUid() == 0 ? "android" : "com.android.shell";
        if (!(Boolean) set.invoke(service, updated, caller)) {
            throw new IllegalStateException("Android ne hotspot settings save nahi ki");
        }
    }

    private static Object wifi() throws Exception {
        IBinder binder = new ShizukuBinderWrapper(SystemServiceHelper.getSystemService("wifi"));
        return Class.forName("android.net.wifi.IWifiManager$Stub")
                .getMethod("asInterface", IBinder.class)
                .invoke(null, binder);
    }

    private static Object call(Object target, String name) throws Exception {
        return target.getClass().getMethod(name).invoke(target);
    }

    private static List<String> run(String... command) throws Exception {
        // newProcess is private in the Shizuku API, so it is reached by reflection.
        Method m = Shizuku.class.getDeclaredMethod(
                "newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        Process process = (Process) m.invoke(null, command, null, null);
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) lines.add(line);
        }
        int code = process.waitFor();
        if (code != 0) throw new IllegalStateException(command[0] + " fail hua, code " + code);
        return lines;
    }
}
