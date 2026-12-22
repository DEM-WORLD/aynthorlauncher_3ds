package com.hingehome.launcher;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The only way out to the internet, and it only goes to the weather service. */
final class Net {
    private static final ExecutorService line = Executors.newSingleThreadExecutor();

    static void get(int id, String address) {
        line.execute(() -> {
            String body = null;
            HttpURLConnection c = null;
            try {
                URL u = new URL(address);
                if (!"https".equals(u.getProtocol()) || !(u.getHost().equals("api.open-meteo.com") || u.getHost().equals("geocoding-api.open-meteo.com")))
                    throw new SecurityException("not the weather service");
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(10_000);
                c.setReadTimeout(10_000);
                c.setInstanceFollowRedirects(false);
                if (c.getResponseCode() == 200) try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] b = new byte[8192];
                    for (int n; (n = in.read(b)) > 0 && out.size() < 200_000; ) out.write(b, 0, n);
                    body = out.toString("UTF-8");
                }
            } catch (Exception e) {
                Hub.log("weather", String.valueOf(e));
            } finally {
                if (c != null) c.disconnect();
            }
            JSONObject o = Hub.msg("net", null);
            try { o.put("id", id).put("ok", body != null).put("body", body == null ? "" : body); } catch (Exception ignored) { }
            Hub.ui.post(() -> { ScreenActivity m = Hub.main(); if (m != null) m.tell(o); });
        });
    }
}
