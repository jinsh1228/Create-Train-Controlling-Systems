package net.createtraincontrol.announce.client;

import java.nio.file.Path;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import net.minecraft.network.chat.Component;

/** Asks the player for a WAV or OGG file of their computer. */
final class FilePicker {
    private FilePicker() { }

    /** The chosen file, or null. */
    static Path pick() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer filters = stack.mallocPointer(3);
            filters.put(stack.UTF8("*.wav")).put(stack.UTF8("*.ogg")).put(stack.UTF8("*.mp3")).flip();
            String picked = TinyFileDialogs.tinyfd_openFileDialog(Component.translatable(Draft.KEY + "upload").getString(), "", filters,
                Component.translatable(Draft.KEY + "file_type").getString(), false);
            return picked == null ? null : Path.of(picked);
        }
    }
}
