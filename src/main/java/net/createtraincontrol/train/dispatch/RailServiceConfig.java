package net.createtraincontrol.train.dispatch;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

record RailServiceConfig(Map<String, Route> routes, Map<String, Section> sections, Map<String, Service> services,
                         Map<String, Pattern> patterns, Map<UUID, String> trains, List<Refuge> refuges,
                         Map<String, SingleTrack> singleTracks) {
    static final RailServiceConfig EMPTY = new RailServiceConfig(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of());
    static final int MAX_BYTES = 256 * 1024;

    record Route(String key, UUID id, String name, int color, ResourceLocation dimension, List<UUID> groups,
                 Map<UUID, String> categories) { }
    enum Role { MAIN, PLATFORM, THROUGH, REFUGE }
    record Anchor(BlockPos pos, Direction facing) { }
    record Section(String key, String name, ResourceLocation dimension, String route, Role role, List<Anchor> anchors,
                   int period, int departures, List<String> order) {
        long interval() { return departures == 0 ? 0 : (long) period * 20 / departures; }
    }
    record Service(String key, UUID id, String name, String shortName, int color, int interval, int dwell, boolean passenger) { }
    record Call(UUID station, List<UUID> platforms, String route, String service, UUID destination,
                List<String> sections, boolean turnback) {
        boolean uses(UUID id) { return station.equals(id) || platforms.contains(id); }
    }
    record Pattern(String key, String name, List<Call> calls, boolean cyclic) { }
    record Refuge(String local, String express, String platform, String approach, String through, String exit, int timeout) { }
    record SingleTrack(String forward, String reverse) { }

    static RailServiceConfig read(String json) {
        if (json.isBlank()) {
            return EMPTY;
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Rail services configuration exceeds 256 KiB");
        }
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        var services = keyed(root, "services", 64, (key, obj) -> new Service(key, uuid("service", key),
            name(obj, "name", key), name(obj, "shortName", name(obj, "name", key)), color(obj),
            integer(obj, "interval", 0, 0, 900), integer(obj, "dwell", 0, 0, 300), bool(obj, "passenger", true)));
        var routes = keyed(root, "routes", 64, (key, obj) -> {
            var categories = keyed(obj, "categories", 64, (category, value) -> {
                UUID.fromString(category);
                String service = value.getAsString();
                require(services, service, "service");
                return service;
            }, false);
            var mapped = new LinkedHashMap<UUID, String>();
            categories.forEach((id, service) -> mapped.put(UUID.fromString(id), service));
            return new Route(key, uuid("route", key), name(obj, "name", key), color(obj), dimension(obj),
                list(obj, "navigatorLines", 32, value -> UUID.fromString(value.getAsString())), Map.copyOf(mapped));
        });
        var sections = keyed(root, "sections", 128, (key, obj) -> {
            var anchors = list(obj, "anchors", 24, value -> {
                JsonArray anchor = value.getAsJsonArray();
                if (anchor.size() != 4) {
                    throw new IllegalArgumentException("An anchor needs [x,y,z,direction]");
                }
                Direction direction = Direction.byName(anchor.get(3).getAsString());
                if (direction == null || !direction.getAxis().isHorizontal()) {
                    throw new IllegalArgumentException("An anchor needs a horizontal direction");
                }
                return new Anchor(new BlockPos(anchor.get(0).getAsInt(), anchor.get(1).getAsInt(), anchor.get(2).getAsInt()), direction);
            });
            int departures = integer(obj, "departures", 0, 0, 32);
            int period = integer(obj, "period", departures == 0 ? 0 : 720, departures * 5, 3600);
            var order = list(obj, "order", 32, JsonElement::getAsString);
            if (anchors.size() < 2 || !order.isEmpty() && order.size() != departures) {
                throw new IllegalArgumentException("Section " + key + " needs two anchors and an order matching its departure count");
            }
            String route = name(obj, "route", "");
            ResourceLocation dim = obj.has("dimension") || route.isEmpty() ? dimension(obj) : require(routes, route, "route").dimension();
            if (!route.isEmpty() && !require(routes, route, "route").dimension().equals(dim)) {
                throw new IllegalArgumentException("Section " + key + " has a different dimension from its route");
            }
            return new Section(key, name(obj, "name", key), dim, route,
                Role.valueOf(name(obj, "role", "main").toUpperCase(java.util.Locale.ROOT)), anchors, period, departures, order);
        });
        var patterns = keyed(root, "patterns", 128, (key, obj) -> {
            String service = name(obj, "service", "");
            UUID destination = obj.has("destination") ? UUID.fromString(obj.get("destination").getAsString()) : null;
            var calls = list(obj, "calls", LineDispatch.MAX_STOPS, value -> {
                JsonObject call = value.getAsJsonObject();
                String route = name(call, "route", "");
                Route selected = require(routes, route, "route");
                String kind = name(call, "service", service);
                if (!kind.isEmpty()) {
                    require(services, kind, "service");
                }
                var legs = list(call, "sections", 32, JsonElement::getAsString);
                for (String leg : legs) {
                    if (!require(sections, leg, "section").dimension().equals(selected.dimension())) {
                        throw new IllegalArgumentException("Section " + leg + " has a different dimension from " + route);
                    }
                }
                return new Call(UUID.fromString(call.get("station").getAsString()),
                    list(call, "platforms", 8, platform -> UUID.fromString(platform.getAsString())), route, kind,
                    call.has("destination") ? UUID.fromString(call.get("destination").getAsString()) : destination,
                    legs, bool(call, "turnback", false));
            });
            if (calls.size() < 2 || calls.stream().anyMatch(c -> c.destination() == null)) {
                throw new IllegalArgumentException("Pattern " + key + " needs two stops and a destination");
            }
            boolean cyclic = bool(obj, "cyclic", true);
            for (int i = 0; i < calls.size(); i++) {
                if (i + 1 < calls.size() || cyclic) {
                    if (calls.get(i).sections().isEmpty()) {
                        throw new IllegalArgumentException("Pattern " + key + " needs the outgoing sections of stop " + (i + 1));
                    }
                }
            }
            for (Call call : calls) {
                if (calls.stream().noneMatch(stop -> stop.station().equals(call.destination()))) {
                    throw new IllegalArgumentException("Pattern " + key + " has a destination absent from its stops");
                }
            }
            return new Pattern(key, name(obj, "name", key), calls, cyclic);
        });
        sections.values().forEach(section -> section.order().forEach(key -> {
            var pattern = require(patterns, key, "pattern");
            if (pattern.calls().stream().noneMatch(call -> call.sections().contains(section.key()))) {
                throw new IllegalArgumentException("Pattern " + key + " does not use section " + section.key());
            }
        }));
        var ids = keyed(root, "trains", 256, (id, value) -> {
            UUID.fromString(id);
            return require(patterns, value.getAsString(), "pattern").key();
        }, false);
        var trains = new LinkedHashMap<UUID, String>();
        ids.forEach((id, key) -> trains.put(UUID.fromString(id), key));
        var refuges = list(root, "refuges", 32, value -> {
            var obj = value.getAsJsonObject();
            String local = require(services, name(obj, "local", ""), "service").key();
            String express = require(services, name(obj, "express", ""), "service").key();
            var platform = require(sections, name(obj, "platform", ""), "section");
            var approach = require(sections, name(obj, "approach", ""), "section");
            var through = require(sections, name(obj, "through", ""), "section");
            var exit = require(sections, name(obj, "exit", ""), "section");
            if (local.equals(express) || platform.role() != Role.REFUGE || through.role() != Role.THROUGH
                    || List.of(approach, through, exit).stream().anyMatch(section -> !section.dimension().equals(platform.dimension()))) {
                throw new IllegalArgumentException("A refuge needs distinct services, a refuge platform and through tracks in one dimension");
            }
            return new Refuge(local, express, platform.key(), approach.key(), through.key(), exit.key(), integer(obj, "timeout", 45, 5, 180));
        });
        var paired = new java.util.HashSet<String>();
        var singleTracks = keyed(root, "singleTracks", 64, (key, obj) -> {
            var forward = require(sections, name(obj, "forward", ""), "section");
            var reverse = require(sections, name(obj, "reverse", ""), "section");
            if (!forward.dimension().equals(reverse.dimension()) || !paired.add(forward.key()) || !paired.add(reverse.key())) {
                throw new IllegalArgumentException("Single track " + key + " needs two unused directions in the same dimension");
            }
            return new SingleTrack(forward.key(), reverse.key());
        });
        return new RailServiceConfig(routes, sections, services, patterns, Map.copyOf(trains), refuges, singleTracks);
    }

    void validateDepartureOrders() {
        for (var section : sections.values()) {
            if (section.order().isEmpty()) {
                continue;
            }
            for (var pattern : patterns.values()) {
                boolean uses = pattern.calls().stream().anyMatch(call -> {
                    var service = services.get(call.service());
                    return call.sections().contains(section.key()) && (service == null || service.passenger());
                });
                if (uses && !section.order().contains(pattern.key())) {
                    throw new IllegalArgumentException("Section " + section.key() + " is missing passenger pattern " + pattern.key() + " in order");
                }
            }
        }
    }

    private static UUID uuid(String type, String key) {
        return UUID.nameUUIDFromBytes(("create_frontier_science:dispatch/" + type + "/" + key).getBytes(StandardCharsets.UTF_8));
    }

    private static ResourceLocation dimension(JsonObject obj) {
        return ResourceLocation.parse(name(obj, "dimension", "minecraft:overworld"));
    }

    private static int color(JsonObject obj) {
        String hex = name(obj, "color", "#62c5af");
        if (!hex.matches("#[0-9A-Fa-f]{6}")) {
            throw new IllegalArgumentException("Expected a color in #RRGGBB form");
        }
        return Integer.parseInt(hex.substring(1), 16);
    }

    private static String name(JsonObject obj, String key, String fallback) {
        String value = obj.has(key) ? obj.get(key).getAsString() : fallback;
        if (value.length() > 96 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Invalid text field " + key);
        }
        return value;
    }

    private static int integer(JsonObject obj, String key, int fallback, int min, int max) {
        int value = obj.has(key) ? obj.get(key).getAsInt() : fallback;
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " must be within " + min + "–" + max);
        }
        return value;
    }

    private static boolean bool(JsonObject obj, String key, boolean fallback) {
        return obj.has(key) ? obj.get(key).getAsBoolean() : fallback;
    }

    private static <T> T require(Map<String, T> values, String id, String kind) {
        var result = values.get(id);
        if (result == null) {
            throw new IllegalArgumentException("Unknown " + kind + " " + id);
        }
        return result;
    }

    private static <T> List<T> list(JsonObject obj, String key, int limit, Function<JsonElement, T> read) {
        if (!obj.has(key)) {
            return List.of();
        }
        JsonArray array = obj.getAsJsonArray(key);
        if (array.size() > limit) {
            throw new IllegalArgumentException("Too many entries in " + key);
        }
        var result = new ArrayList<T>(array.size());
        array.forEach(value -> result.add(read.apply(value)));
        return List.copyOf(result);
    }

    private interface Entry<T, V> { T read(String id, V value); }

    private static <T> Map<String, T> keyed(JsonObject obj, String key, int limit, Entry<T, JsonObject> read) {
        return keyed(obj, key, limit, (id, value) -> read.read(id, value.getAsJsonObject()), true);
    }

    private static <T> Map<String, T> keyed(JsonObject obj, String key, int limit, Entry<T, JsonElement> read, boolean names) {
        if (!obj.has(key)) {
            return Map.of();
        }
        var entries = obj.getAsJsonObject(key).entrySet();
        if (entries.size() > limit) {
            throw new IllegalArgumentException("Too many entries in " + key);
        }
        var result = new LinkedHashMap<String, T>();
        for (var entry : entries) {
            if (names && !entry.getKey().matches("[a-z0-9_-]{1,32}")) {
                throw new IllegalArgumentException("Invalid id " + entry.getKey());
            }
            result.put(entry.getKey(), read.read(entry.getKey(), entry.getValue()));
        }
        return java.util.Collections.unmodifiableMap(result);
    }
}
