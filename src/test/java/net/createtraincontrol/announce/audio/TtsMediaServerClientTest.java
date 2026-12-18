package net.createtraincontrol.announce.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

/** The request TTS Media Server's /api/synthesize expects, and its errors. */
class TtsMediaServerClientTest {
    @Test
    void sendsBearerAndJsonAndReturnsWav() throws IOException {
        byte[] wav = {'R', 'I', 'F', 'F'};
        AtomicReference<String> path = new AtomicReference<>(), auth = new AtomicReference<>(), body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean ok = "Bearer secret".equals(auth.get());
            byte[] out = ok ? wav : "{\"detail\":\"Authentication failed\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(ok ? 200 : 401, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            assertArrayEquals(wav, TtsMediaServerClient.synthesize(base, "secret", "voicevox", "ずんだもん", "ノーマル", "次は 東京"));
            assertEquals("POST /api/synthesize", path.get());
            JsonObject json = JsonParser.parseString(body.get()).getAsJsonObject();
            assertEquals("voicevox", json.get("plugin").getAsString());
            assertEquals("ずんだもん", json.get("speaker").getAsString());
            assertEquals("次は 東京", json.get("text").getAsString());
            assertEquals("ノーマル", json.getAsJsonObject("options").get("style").getAsString());

            TtsMediaServerClient.synthesize(base, "secret", "piper_tts", "a", "", "x");
            assertEquals(0, JsonParser.parseString(body.get()).getAsJsonObject().getAsJsonObject("options").size());

            IOException denied = assertThrows(IOException.class,
                    () -> TtsMediaServerClient.synthesize(base, "wrong", "voicevox", "a", "", "x"));
            assertEquals("password", ((TtsFailure) denied).reason, denied.getMessage());
        } finally {
            server.stop(0);
        }
    }
}
