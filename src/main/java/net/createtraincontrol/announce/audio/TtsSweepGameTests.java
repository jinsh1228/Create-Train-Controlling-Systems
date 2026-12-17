package net.createtraincontrol.announce.audio;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import net.createtraincontrol.CreateTrainControl;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class TtsSweepGameTests {
    /** A sentence no broadcast says goes once it has not been used for a while; a wanted one and one picked by hand stay. */
    @GameTest(template = "test_empty")
    public static void unusedSpeechIsDeleted(GameTestHelper helper) throws Exception {
        MinecraftServer server = helper.getLevel().getServer();
        long now = server.overworld().getGameTime();
        String wanted = made(server, "sweep-test-a", "まもなく電車が参ります", 1, now - Tts.UNWANTED_TICKS * 2);
        String unwanted = made(server, "sweep-test-b", "古いセリフ", 2, now - Tts.UNWANTED_TICKS * 2);
        String picked = made(server, "sweep-test-c", "手で選んだ音", 3, now - Tts.UNWANTED_TICKS * 2);
        String fresh = made(server, "sweep-test-d", "さっき使った古いセリフ", 4, now);
        Tts.sweep(server, text -> text.startsWith("まもなく"), Set.of(picked));
        helper.succeedWhen(() -> {
            helper.assertTrue(AudioStore.file(server, unwanted).isEmpty(), "the unwanted sentence is deleted");
            helper.assertFalse(Files.exists(index(server, "sweep-test-b")), "its index is deleted");
            for (String id : new String[] {wanted, picked, fresh}) {
                helper.assertTrue(AudioStore.file(server, id).isPresent(), "a wanted, picked or fresh sentence stays");
            }
            for (String key : new String[] {"sweep-test-a", "sweep-test-c", "sweep-test-d"}) {
                try {
                    Files.deleteIfExists(index(server, key));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
            AudioStore.delete(server, wanted);
            AudioStore.delete(server, picked);
            AudioStore.delete(server, fresh);
        });
    }

    private static Path index(MinecraftServer server, String key) {
        return AudioStore.folder(server).resolve("tts").resolve(key + ".id");
    }

    private static String made(MinecraftServer server, String key, String text, int sample, long used) throws Exception {
        byte[] wav = new byte[46];
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes()).putInt(38).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
            .putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(2).putShort((short) sample);
        AudioClip clip = AudioStore.put(server, "tts: " + text, wav);
        Files.createDirectories(index(server, key).getParent());
        Files.writeString(index(server, key), clip.id() + "\n" + text, StandardCharsets.UTF_8);
        Tts.USED.put(key, used);
        return clip.id();
    }
}
