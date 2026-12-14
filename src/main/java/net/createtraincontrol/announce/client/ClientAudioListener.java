package net.createtraincontrol.announce.client;

import java.util.function.Consumer;

import org.haruyq.createmediasystems.api.AudioPackets;
import org.haruyq.createmediasystems.api.ClientAudio;

/** The one place the console's screens hear how an upload went. */
final class ClientAudioListener {
    private ClientAudioListener() { }

    static void listen(Consumer<AudioPackets.UploadResult> listener) {
        ClientAudio.onUploaded(listener);
    }

    static void clear() {
        ClientAudio.onUploaded(result -> { });
    }
}
