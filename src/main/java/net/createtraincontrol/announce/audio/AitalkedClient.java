package net.createtraincontrol.announce.audio;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * A client of aitalked server (github.com/yanorei32/aitalked-server), which reads with VOICEROID and Gynoidtalk:
 * {@code POST /api/tts} with {"voice_id", "text"} returns a WAV, or a plain-text error with 400.
 */
public final class AitalkedClient {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private AitalkedClient() {
    }

    /** The WAV of {@code text} read by {@code voice} (an id from GET /api/voices), from the server at {@code baseUrl}. */
    public static byte[] synthesize(String baseUrl, String voice, String text) throws IOException {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        JsonObject body = new JsonObject();
        body.addProperty("voice_id", voice);
        body.addProperty("text", text);
        try {
            HttpResponse<byte[]> wav = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/api/tts"))
                    .timeout(Duration.ofSeconds(120)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (wav.statusCode() != 200) {
                String answer = new String(wav.body(), StandardCharsets.UTF_8);
                // The server answers "<voice_id> is not loaded" for an id that is not one of GET /api/voices.
                throw wav.statusCode() == 400 && answer.contains("is not loaded")
                    ? new TtsFailure("voice", voice) : TtsFailure.answer(wav.statusCode(), answer, baseUrl, "", voice, "");
            }
            return wav.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TtsFailure("other", "interrupted");
        } catch (IOException | RuntimeException e) {
            throw TtsFailure.of(e, baseUrl);
        }
    }
}
