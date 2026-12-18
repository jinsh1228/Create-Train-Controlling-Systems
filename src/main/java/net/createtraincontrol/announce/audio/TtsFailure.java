package net.createtraincontrol.announce.audio;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;

import net.minecraft.network.chat.Component;

/**
 * Why text to speech failed, as players are told: {@code reason} picks the message
 * ({@code create_train_controlling_systems.tts.error.<reason>}), {@code detail} fills it in.
 */
public final class TtsFailure extends IOException {
    public final String reason;
    public final String detail;

    public TtsFailure(String reason, String detail) {
        super(reason + (detail.isEmpty() ? "" : ": " + detail));
        this.reason = reason;
        this.detail = detail;
    }

    public Component message() {
        return Component.translatable("create_train_controlling_systems.tts.error." + reason, detail);
    }

    /** The failure behind {@code error}, thrown while asking the engine at {@code url}. */
    static TtsFailure of(Throwable error, String url) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof TtsFailure failure) {
                return failure;
            }
            if (cause instanceof HttpTimeoutException) {
                return new TtsFailure("timeout", url);
            }
            if (cause instanceof ConnectException || cause instanceof UnresolvedAddressException
                || cause instanceof java.net.UnknownHostException) {
                return new TtsFailure("connect", url);
            }
            if (cause instanceof IllegalArgumentException) {
                return new TtsFailure("url", url);
            }
        }
        String text = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        return switch (text) {
            case "format" -> new TtsFailure("format", "");
            case "full" -> new TtsFailure("full", "");
            case "size" -> new TtsFailure("size", "");
            default -> new TtsFailure("other", cut(text));
        };
    }

    /**
     * The failure an engine's answer {@code status} (not 200) with {@code body} means. {@code what} names the plugin,
     * voice and style asked for, so the message can say which one was not found.
     */
    static TtsFailure answer(int status, String body, String url, String plugin, String voice, String style) {
        String detail = cut(body);
        String lower = body.toLowerCase(java.util.Locale.ROOT);
        if (status == 401 || status == 403) {
            return new TtsFailure("password", "");
        }
        if (lower.contains("plugin not found")) {
            return new TtsFailure("plugin", plugin);
        }
        if (lower.contains("speaker not found") || lower.contains("話者")) {
            return new TtsFailure("voice", voice);
        }
        if (lower.contains("style")) {
            return new TtsFailure("style", style);
        }
        if (lower.contains("at most") || lower.contains("too long")) {
            return new TtsFailure("too_long", detail);
        }
        if (status == 404 || status == 405) {
            return new TtsFailure("not_found", url);
        }
        if (status == 422) {
            return new TtsFailure("voice", voice);
        }
        return new TtsFailure(status >= 500 ? "server" : "rejected", status + " " + detail);
    }

    private static String cut(String text) {
        String clean = text.replaceAll("\\s+", " ").strip();
        return clean.length() > 160 ? clean.substring(0, 160) + "…" : clean;
    }
}
