package com.khizar.hotspot;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Finds hotspot devices by pinging the hotspot's subnet. Needs no special rights. */
class Scanner {

    /** IP addresses that answered. Null when no hotspot interface was found. */
    static List<String> scan(String internetInterface) throws Exception {
        List<String> targets = new ArrayList<>();
        boolean hotspot = false;
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            String name = n.getName();
            if (!n.isUp() || name.equals(internetInterface)
                    || !name.matches("(wlan|ap|swlan|softap).*")) continue;
            for (InterfaceAddress a : n.getInterfaceAddresses()) {
                InetAddress own = a.getAddress();
                if (!(own instanceof Inet4Address) || !own.isSiteLocalAddress()) continue;
                hotspot = true;
                byte[] b = own.getAddress();
                String base = (b[0] & 255) + "." + (b[1] & 255) + "." + (b[2] & 255) + ".";
                for (int i = 1; i < 255; i++) {
                    if (i != (b[3] & 255)) targets.add(base + i);
                }
            }
        }
        if (!hotspot) return null;

        ExecutorService pool = Executors.newFixedThreadPool(48);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (String ip : targets) {
                results.add(pool.submit(() -> new ProcessBuilder(
                        "/system/bin/ping", "-c", "1", "-W", "1", ip)
                        .redirectOutput(new java.io.File("/dev/null"))
                        .redirectErrorStream(true)
                        .start().waitFor() == 0));
            }
            List<String> found = new ArrayList<>();
            for (int i = 0; i < targets.size(); i++) {
                if (results.get(i).get()) found.add(targets.get(i));
            }
            return found;
        } finally {
            pool.shutdown();
        }
    }
}
