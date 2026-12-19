package net.createtraincontrol.announce.audio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.sound.sampled.AudioFormat;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import io.netty.buffer.Unpooled;

class SequenceAndTtsTest {
    private static ClipDecoder.Pcm pcm(float rate, int frames) {
        byte[] bytes = new byte[frames * 2];
        for (int i = 0; i < frames; i++) {
            short v = (short) (i % 100 * 100);
            bytes[i * 2] = (byte) v;
            bytes[i * 2 + 1] = (byte) (v >> 8);
        }
        return new ClipDecoder.Pcm(new AudioFormat(rate, 16, 1, true, false), bytes);
    }

    @Test
    void resamplingKeepsTheLength() {
        ClipDecoder.Pcm slow = pcm(24000, 24000);
        ClipDecoder.Pcm fast = ClipDecoder.resample(slow, 48000);
        assertEquals(1.0, fast.seconds(), 0.001);
        assertEquals(48000f, fast.format().getSampleRate());
        assertEquals(slow, ClipDecoder.resample(slow, 24000));
    }

    @Test
    void joiningMixedRatesAndPausesAddsUpTheirSeconds() {
        ClipDecoder.Pcm joined = ClipDecoder.join(List.of(pcm(24000, 12000), ClipDecoder.silence(250, 8000), pcm(44100, 44100)));
        assertEquals(44100f, joined.format().getSampleRate());
        assertEquals(0.5 + 0.25 + 1.0, joined.seconds(), 0.002);
    }

    @Test
    void pausePartsParse() {
        assertEquals(500, ServerAudio.pauseMillis(ServerAudio.pause(500)));
        assertEquals(10_000, ServerAudio.pauseMillis("pause:99999"));
        assertEquals(-1, ServerAudio.pauseMillis("pause:x"));
        assertEquals(-1, ServerAudio.pauseMillis("a".repeat(64)));
    }

    @Test
    void sequencePacketSurvivesTheWireAndRefusesLongOnes() {
        var play = new AudioPackets.PlaySequence("k", List.of(AudioStore.sha256(new byte[]{1}), ServerAudio.pause(300)), 0.5f, 30,
                new Anchor.Listener());
        var buf = Unpooled.buffer();
        AudioPackets.PlaySequence.CODEC.encode(buf, play);
        assertEquals(play, AudioPackets.PlaySequence.CODEC.decode(buf));
        var tooMany = new AudioPackets.PlaySequence("k", java.util.Collections.nCopies(65, ServerAudio.pause(1)), 1, 1, new Anchor.Listener());
        assertThrows(RuntimeException.class, () -> AudioPackets.PlaySequence.CODEC.encode(Unpooled.buffer(), tooMany));
    }

    @Test
    void ttsTextIsCleanedAndCut() {
        assertEquals("a b", Tts.clean("a\nb "));
        assertEquals(Tts.MAX_CHARS, Tts.clean("x".repeat(500)).length());
        assertEquals("", Tts.clean(null));
    }

    @Test
    void voicevoxClientAsksQueryThenSynthesis() throws IOException {
        AtomicReference<String> queryPath = new AtomicReference<>();
        AtomicReference<String> synthesisBody = new AtomicReference<>();
        byte[] wav = {'R', 'I', 'F', 'F', 1, 2, 3};
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio_query", exchange -> {
            queryPath.set(exchange.getRequestURI().getRawQuery());
            byte[] json = "{\"speedScale\":1.0}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, json.length);
            exchange.getResponseBody().write(json);
            exchange.close();
        });
        server.createContext("/synthesis", exchange -> {
            synthesisBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(200, wav.length);
            exchange.getResponseBody().write(wav);
            exchange.close();
        });
        server.start();
        try {
            byte[] got = VoicevoxClient.synthesize("http://127.0.0.1:" + server.getAddress().getPort() + "/", 3, "まもなく 1番線");
            assertArrayEquals(wav, got);
            assertTrue(queryPath.get().contains("speaker=3"));
            assertTrue(queryPath.get().contains("text=%E3%81%BE"));
            assertEquals("{\"speedScale\":1.0}", synthesisBody.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void voicevoxClientReportsAnEngineError() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
        try {
            assertThrows(IOException.class, () -> VoicevoxClient.synthesize("http://127.0.0.1:" + server.getAddress().getPort(), 1, "a"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void startingPartWayCutsTheIntroAndRotatesTheLoop() {
        byte[] bytes = new byte[20]; // 1000 Hz mono 16-bit: 10 frames = 10 ms, looping from frame 4
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) i;
        }
        var pcm = new ClipDecoder.Pcm(new AudioFormat(1000, 16, 1, true, false), bytes);
        assertEquals(8, ClipDecoder.from(pcm, 8, 0).loopFrom());
        ClipDecoder.Cut intro = ClipDecoder.from(pcm, 8, 2);
        assertArrayEquals(java.util.Arrays.copyOfRange(bytes, 4, 20), intro.pcm().bytes());
        assertEquals(4, intro.loopFrom());
        // 12 ms in: 2 ms past the end wraps to frame 4 + 2 = 6 of the 6-frame loop
        ClipDecoder.Cut looped = ClipDecoder.from(pcm, 8, 12);
        assertArrayEquals(new byte[] {12, 13, 14, 15, 16, 17, 18, 19, 8, 9, 10, 11}, looped.pcm().bytes());
        assertEquals(0, looped.loopFrom());
        assertEquals(null, ClipDecoder.from(pcm, -1, 10));
        assertArrayEquals(new byte[] {18, 19}, ClipDecoder.from(pcm, -1, 9).pcm().bytes());
    }
}
