package net.createtraincontrol.announce.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import org.junit.jupiter.api.Test;

class TtsFailureTest {
    private static String answer(int status, String body) {
        return TtsFailure.answer(status, body, "http://x", "voicevox", "ずんだもん", "ノーマル").reason;
    }

    @Test
    void ttsApiIsReadAsWrittenWhateverItsSpelling() {
        for (String api : new String[] {"tts_media_server", "TTS Media Server", "tts-media-server", " TtsMediaServer "}) {
            org.junit.jupiter.api.Assertions.assertTrue(Tts.mediaServer(api), api);
        }
        org.junit.jupiter.api.Assertions.assertFalse(Tts.mediaServer("voicevox"));
    }

    @Test
    void engineAnswersNameTheSettingThatIsWrong() {
        assertEquals("password", answer(401, "{\"detail\":\"Invalid password\"}"));
        assertEquals("plugin", answer(404, "{\"detail\":\"Plugin not found: voicevx\"}"));
        assertEquals("voice", answer(400, "{\"detail\":\"Speaker not found: ずんだ\"}"));
        assertEquals("style", answer(400, "{\"detail\":\"Style not found\"}"));
        assertEquals("too_long", answer(400, "{\"detail\":\"text must be at most 100 characters\"}"));
        assertEquals("not_found", answer(404, "{\"detail\":\"Not Found\"}"));
        assertEquals("voice", answer(422, "{\"detail\":[]}"));
        assertEquals("server", answer(500, "Internal Server Error"));
    }

    @Test
    void connectionProblemsAndStoreErrorsAreNamed() {
        assertEquals("connect", TtsFailure.of(new IOException(new ConnectException()), "u").reason);
        assertEquals("timeout", TtsFailure.of(new HttpTimeoutException("t"), "u").reason);
        assertEquals("url", TtsFailure.of(new IllegalArgumentException("bad"), "u").reason);
        assertEquals("full", TtsFailure.of(new IOException("full"), "u").reason);
        assertEquals("format", TtsFailure.of(new IOException("format"), "u").reason);
        TtsFailure kept = new TtsFailure("voice", "a");
        assertEquals(kept, TtsFailure.of(new IOException(kept), "u"));
    }
}
