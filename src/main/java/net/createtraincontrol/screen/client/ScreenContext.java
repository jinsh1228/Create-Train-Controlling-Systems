package net.createtraincontrol.screen.client;

/**
 * The live data an HTML screen draws besides its own settings: {@code scope} names the panel showing it, so that panels with the same
 * screen and data share a frame only when they show the same thing; {@code json} is the {@code train} channel of the screen SDK,
 * {@code station} and {@code facility} its other channels, each a JSON value or {@code "null"}.
 */
public record ScreenContext(String scope, String json, String station, String facility) {
    public static final ScreenContext NONE = new ScreenContext("", "null");

    public ScreenContext(String scope, String json) {
        this(scope, json, "null", "null");
    }

    public ScreenContext(String scope, String json, String station) {
        this(scope, json, station, "null");
    }
}
