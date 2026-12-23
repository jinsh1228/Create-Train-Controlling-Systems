package net.createtraincontrol.screen.client;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.createtraincontrol.screen.DisplayContent;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class DevScreens {
    public record Page(String html, String revision) {}

    private volatile Map<String, Page> pages = Map.of();
    private String etag = "";
    private boolean connected;

    public DevScreens() {
        if (!Boolean.getBoolean("createtraincontrol.lcdDev")) return;
        var worker = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "CTCS LCD development reload");
            thread.setDaemon(true);
            return thread;
        });
        worker.scheduleWithFixedDelay(this::poll, 0, 500, TimeUnit.MILLISECONDS);
    }

    public Page get(String screen) {
        return pages.get(screen);
    }

    private void poll() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create("http://127.0.0.1:8450/manifest").toURL().openConnection();
            connection.setConnectTimeout(300);
            connection.setReadTimeout(1000);
            connection.setRequestProperty("If-None-Match", etag);
            connection.setRequestProperty("X-TrainLCD-Dev", "1");
            int status = connection.getResponseCode();
            if (status == 304) return;
            if (status != 200) throw new IOException("HTTP " + status);
            String body;
            try (var input = connection.getInputStream()) {
                body = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
            Map<String, Page> updated = new HashMap<>();
            for (var entry : JsonParser.parseString(body).getAsJsonObject().entrySet()) {
                String html = entry.getValue().getAsString();
                updated.put(new DisplayContent(entry.getKey(), "{}").screen(), new Page(html, NativeRenderer.hash(html)));
            }
            pages = Map.copyOf(updated);
            etag = connection.getHeaderField("ETag");
            if (etag == null) etag = "";
            if (!connected) LogUtils.getLogger().info("CTCS LCD development server connected at 127.0.0.1:8450");
            connected = true;
        } catch (Exception exception) {
            if (connected) LogUtils.getLogger().info("CTCS LCD development server disconnected; keeping the last working screens");
            connected = false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
