package net.createtraincontrol.announce.audio;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * A client of the VOICEVOX engine's HTTP API, which COEIROINK, AivisSpeech and others also speak: {@code POST
 * /audio_query?text=&speaker=} returns the query (JSON), {@code POST /synthesis?speaker=} with that query returns a WAV.
 */
public final class VoicevoxClient {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private VoicevoxClient() {
    }

    /** The WAV of {@code text} spoken by {@code speaker}, from the engine at {@code baseUrl}. */
    public static byte[] synthesize(String baseUrl, int speaker, String text) throws IOException {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        try {
            HttpResponse<String> query = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/audio_query?speaker=" + speaker
                    + "&text=" + URLEncoder.encode(text, StandardCharsets.UTF_8)))
                    .timeout(Duration.ofSeconds(15)).POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (query.statusCode() != 200) {
                throw TtsFailure.answer(query.statusCode(), query.body(), baseUrl, "", Integer.toString(speaker), "");
            }
            HttpResponse<byte[]> wav = HTTP.send(HttpRequest.newBuilder(URI.create(base + "/synthesis?speaker=" + speaker))
                    .timeout(Duration.ofSeconds(60)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(query.body(), StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (wav.statusCode() != 200) {
                throw TtsFailure.answer(wav.statusCode(), new String(wav.body(), StandardCharsets.UTF_8), baseUrl, "",
                    Integer.toString(speaker), "");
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
