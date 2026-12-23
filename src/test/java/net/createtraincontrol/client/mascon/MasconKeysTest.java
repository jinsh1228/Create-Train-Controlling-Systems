package net.createtraincontrol.client.mascon;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MasconKeysTest {
    @TempDir
    Path game;

    @Test
    void keysBoundUnderEarlierModIdsAreCarriedOver() throws Exception {
        Path options = game.resolve("options.txt");
        var old = List.of("key_key.create_frontier_science.mascon.brake:key.keyboard.k", "key_key.create_frontier_science.mascon.power:key.keyboard.l",
            "key_key.create_train_controlling_systems.mascon.brake:key.keyboard.b");
        Files.write(options, old);
        MasconClient.legacyKeys(options);
        var now = Files.readAllLines(options);
        assertEquals(old, now.subList(0, 3));
        // The newer of the two earlier names wins.
        assertEquals(List.of("key_key.create_real_trains.mascon.brake:key.keyboard.b", "key_key.create_real_trains.mascon.power:key.keyboard.l"),
            now.subList(3, now.size()));
        MasconClient.legacyKeys(options);
        assertEquals(now, Files.readAllLines(options));
    }
}
