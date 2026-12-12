package net.createtraincontrol.lcd.design;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Turns an HTML file, a folder or a ZIP holding HTML/CSS/JS/images into one self-contained HTML document,
 * so screens can be uploaded from inside the game without a resource pack.
 */
public final class DesignPackage {
    public static final String NAMESPACE = "upload";
    static final int MAX_BYTES = 16 * 1024 * 1024;
    static final int MAX_FILES = 512;
    // ponytail: regex scan, not an HTML parser. Covers <script src>, <link rel=stylesheet>, src/poster attributes and CSS url().
    // CSS @import and relative ES module imports are not resolved; bundle those with `npm run build` first.
    private static final Pattern PIECE = Pattern.compile(
            "<!--.*?-->|<script\\b[^>]*>.*?</script\\s*>|<style\\b[^>]*>.*?</style\\s*>|<[a-z][^>]*>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern OPEN_TAG = Pattern.compile("^<[a-z]+\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_ATTRIBUTE = Pattern.compile(
            "(\\s(?:src|poster)\\s*=\\s*)(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile(
            "(\\sstyle\\s*=\\s*)(\"[^\"]*\"|'[^']*')", Pattern.CASE_INSENSITIVE);
    private static final Pattern CSS_URL = Pattern.compile(
            "url\\(\\s*(\"[^\"]*\"|'[^']*'|[^)\"'\\s]*)\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("png", "image/png"), Map.entry("apng", "image/apng"), Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"), Map.entry("gif", "image/gif"), Map.entry("webp", "image/webp"),
            Map.entry("svg", "image/svg+xml"), Map.entry("bmp", "image/bmp"), Map.entry("ico", "image/x-icon"),
            Map.entry("avif", "image/avif"), Map.entry("woff", "font/woff"), Map.entry("woff2", "font/woff2"),
            Map.entry("ttf", "font/ttf"), Map.entry("otf", "font/otf"), Map.entry("css", "text/css"),
            Map.entry("js", "text/javascript"), Map.entry("json", "application/json"));

    /** A package problem shown to the player: a translation key plus the offending file. */
    public static final class Problem extends IllegalArgumentException {
        public final String detail;

        Problem(String key, String detail) {
            super(key);
            this.detail = detail;
        }
    }

    private DesignPackage() {}

    /** Screen ID recorded as the design source, e.g. {@code upload:my_line} for {@code My Line.zip}. */
    public static String source(Path path) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString();
        if (!Files.isDirectory(path)) name = name.replaceFirst("\\.[^.]*$", "");
        name = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]+", "_").replaceAll("^[_.]+|_+$", "");
        if (name.length() > 64) name = name.substring(0, 64);
        return NAMESPACE + ":" + (name.isEmpty() ? "design" : name);
    }

    public static boolean isPackageSource(String source) {
        return source.startsWith(NAMESPACE + ":");
    }

    public static byte[] bundle(Path path) throws IOException {
        return bundle(read(path));
    }

    static Map<String, byte[]> read(Path path) throws IOException {
        var files = new HashMap<String, byte[]>();
        long[] total = {0};
        if (Files.isDirectory(path)) {
            try (Stream<Path> walk = Files.walk(path)) {
                for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                    String name = path.relativize(file).toString().replace('\\', '/');
                    try (InputStream input = Files.newInputStream(file)) {
                        add(files, total, name, input);
                    }
                }
            }
        } else if (path.toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            try (var zip = new ZipInputStream(Files.newInputStream(path))) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                    if (!entry.isDirectory()) add(files, total, entry.getName(), zip);
                }
            }
        } else {
            try (InputStream input = Files.newInputStream(path)) {
                add(files, total, path.getFileName().toString(), input);
            }
        }
        return files;
    }

    private static void add(Map<String, byte[]> files, long[] total, String name, InputStream input) throws IOException {
        if (files.size() >= MAX_FILES) throw new Problem("create_train_controlling_systems.lcd.designs.package_large", name);
        // Read one byte past the remaining budget so oversized entries (and ZIP bombs) stop early.
        byte[] bytes = input.readNBytes((int) (MAX_BYTES - total[0] + 1));
        total[0] += bytes.length;
        if (total[0] > MAX_BYTES) throw new Problem("create_train_controlling_systems.lcd.designs.package_large", name);
        // Windows PowerShell 5.1 Compress-Archive writes backslash separators into ZIP entry names.
        String normalized = normalize("", name.replace('\\', '/'));
        if (normalized != null) files.put(normalized, bytes);
    }

    static byte[] bundle(Map<String, byte[]> files) {
        String entry = files.keySet().stream()
                .filter(name -> name.equals("index.html") || name.endsWith("/index.html"))
                .min(Comparator.comparingInt((String name) -> name.split("/").length).thenComparing(name -> name))
                .orElse(null);
        if (entry == null) {
            var pages = files.keySet().stream().filter(name -> name.matches("(?i).*\\.html?")).toList();
            if (pages.size() != 1) throw new Problem("create_train_controlling_systems.lcd.designs.package_entry", "index.html");
            entry = pages.getFirst();
        }
        return new Bundler(files).html(entry).getBytes(StandardCharsets.UTF_8);
    }

    /** Resolves {@code reference} against {@code directory}; null for paths that leave the package. */
    private static String normalize(String directory, String reference) {
        var parts = new ArrayDeque<String>();
        for (String part : ((reference.startsWith("/") ? "" : directory) + reference).split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (parts.pollLast() == null) return null;
            } else {
                parts.addLast(part);
            }
        }
        return parts.isEmpty() ? null : String.join("/", parts);
    }

    private static String directory(String file) {
        return file.substring(0, file.lastIndexOf('/') + 1);
    }

    private record Bundler(Map<String, byte[]> files) {
        String html(String entry) {
            String base = directory(entry);
            Matcher matcher = PIECE.matcher(text(entry));
            var out = new StringBuilder();
            while (matcher.find()) matcher.appendReplacement(out, Matcher.quoteReplacement(piece(matcher.group(), base)));
            return matcher.appendTail(out).toString();
        }

        private String piece(String piece, String base) {
            String lower = piece.toLowerCase(Locale.ROOT);
            if (lower.startsWith("<!--")) return piece;
            Matcher open = OPEN_TAG.matcher(piece);
            if (!open.find()) return piece;
            String tag = open.group();
            if (lower.startsWith("<script")) {
                String src = attribute(tag, "src");
                String file = src == null ? null : resolve(base, src);
                if (file == null) return piece;
                String script = text(file).replaceAll("(?i)</script", "<\\\\/script");
                return removeAttribute(tag, "src") + script + "</script>";
            }
            if (lower.startsWith("<style")) {
                return tag + css(piece.substring(tag.length()), base);
            }
            if (lower.startsWith("<link")) {
                String rel = attribute(tag, "rel");
                String href = attribute(tag, "href");
                String file = href == null ? null : resolve(base, href);
                if (rel != null && rel.toLowerCase(Locale.ROOT).contains("stylesheet") && file != null) {
                    return "<style>" + css(text(file), directory(file)).replaceAll("(?i)</style", "<\\\\/style") + "</style>";
                }
                return piece;
            }
            String rewritten = replace(URL_ATTRIBUTE, piece, match -> {
                String value = unquote(match.group(2));
                String file = resolve(base, value);
                return file == null ? match.group() : match.group(1) + "\"" + dataUrl(file) + "\"";
            });
            return replace(STYLE_ATTRIBUTE, rewritten, match -> {
                String quote = match.group(2).substring(0, 1);
                return match.group(1) + quote + css(unquote(match.group(2)), base).replace(quote, "\"".equals(quote) ? "'" : "\"") + quote;
            });
        }

        private String css(String css, String base) {
            return replace(CSS_URL, css, match -> {
                String file = resolve(base, unquote(match.group(1)));
                return file == null ? match.group() : "url(\"" + dataUrl(file) + "\")";
            });
        }

        /** Package path for a relative reference, null for absolute URLs; missing files are a problem. */
        private String resolve(String base, String reference) {
            String value = reference.trim().replaceFirst("[?#].*$", "");
            if (value.isEmpty() || value.startsWith("//") || reference.trim().startsWith("#")
                    || value.matches("(?i)^[a-z][a-z0-9+.-]*:.*")) return null;
            String file = normalize(base, URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8));
            if (file == null || !files.containsKey(file)) throw new Problem("create_train_controlling_systems.lcd.designs.package_missing", reference.trim());
            return file;
        }

        private String dataUrl(String file) {
            String extension = file.substring(file.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            String type = TYPES.getOrDefault(extension, "application/octet-stream");
            return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(files.get(file));
        }

        private String text(String file) {
            try {
                String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(files.get(file))).toString();
                return text.startsWith("\uFEFF") ? text.substring(1) : text;
            } catch (CharacterCodingException exception) {
                throw new Problem("create_train_controlling_systems.lcd.designs.package_encoding", file);
            }
        }
    }

    private static String attribute(String tag, String name) {
        Matcher matcher = Pattern.compile("\\s" + name + "\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+)", Pattern.CASE_INSENSITIVE).matcher(tag);
        return matcher.find() ? unquote(matcher.group(1)) : null;
    }

    private static String removeAttribute(String tag, String name) {
        return tag.replaceFirst("(?i)\\s" + name + "\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+)", "");
    }

    private static String unquote(String value) {
        return value.length() >= 2 && (value.startsWith("\"") || value.startsWith("'")) ? value.substring(1, value.length() - 1) : value;
    }

    private static String replace(Pattern pattern, String text, java.util.function.Function<Matcher, String> replacement) {
        Matcher matcher = pattern.matcher(text);
        var out = new StringBuilder();
        while (matcher.find()) matcher.appendReplacement(out, Matcher.quoteReplacement(replacement.apply(matcher)));
        return matcher.appendTail(out).toString();
    }
}
