package net.createtraincontrol.announce.audio;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.google.gson.JsonObject;

/**
 * A client of TTS Media Server (github.com/haruyq/tts-media-server): {@code POST /api/synthesize} with
 * {@code {"plugin", "speaker", "text", "options": {"style"}}} and {@code Authorization: Bearer <password>} returns a WAV.
 */
public final class TtsMediaServerClient {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private TtsMediaServerClient() {
    }

    /** The WAV of {@code text} read by {@code plugin}'s {@code speaker} (and {@code style}, empty for its default). */
    public static byte[] synthesize(String baseUrl, String password, String plugin, String speaker, String style,
                                    String text) throws IOException {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        JsonObject body = new JsonObject();
        body.addProperty("plugin", plugin);
        body.addProperty("speaker", speaker);
        body.addProperty("text", text);
        JsonObject options = new JsonObject();
        if (!style.isEmpty()) {
            options.addProperty("style", style);
        }
        body.add("options", options);
        try {
            HttpResponse<byte[]> wav = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/synthesize"))
                    .timeout(Duration.ofSeconds(60)).header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + password)
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (wav.statusCode() != 200) {
                String detail = new String(wav.body(), StandardCharsets.UTF_8);
                throw new IOException("TTS Media Server answered " + wav.statusCode()
                        + (wav.statusCode() == 401 ? " (check ttsPassword)" : "") + ": "
                        + (detail.length() > 200 ? detail.substring(0, 200) : detail));
            }
            return wav.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("bad TTS URL", e);
        }
    }
}
