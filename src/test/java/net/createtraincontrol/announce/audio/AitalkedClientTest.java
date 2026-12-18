package net.createtraincontrol.announce.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** The request aitalked server's /api/tts expects, and its plain-text errors. */
class AitalkedClientTest {
    @Test
    void postsVoiceAndTextAndReturnsWav() throws IOException {
        byte[] wav = {'R', 'I', 'F', 'F'};
        AtomicReference<String> path = new AtomicReference<>(), body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean ok = JsonParser.parseString(body.get()).getAsJsonObject().get("voice_id").getAsString().equals("yukari_44");
            byte[] out = ok ? wav : "nobody is not loaded".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(ok ? 200 : 400, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            assertArrayEquals(wav, AitalkedClient.synthesize(base, "yukari_44", "次は 東京"));
            assertEquals("POST /api/tts", path.get());
            JsonObject json = JsonParser.parseString(body.get()).getAsJsonObject();
            assertEquals("次は 東京", json.get("text").getAsString());
            IOException wrong = assertThrows(IOException.class, () -> AitalkedClient.synthesize(base, "nobody", "x"));
            assertEquals("voice", ((TtsFailure) wrong).reason, wrong.getMessage());
        } finally {
            server.stop(0);
        }
        assertEquals("aitalked", Tts.api("AITalked Server"));
        assertEquals("voicevox", Tts.api("voicevox"));
    }
}
