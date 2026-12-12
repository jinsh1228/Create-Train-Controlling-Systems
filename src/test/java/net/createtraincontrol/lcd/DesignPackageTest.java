package net.createtraincontrol.lcd;

import net.createtraincontrol.lcd.design.DesignPackage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class DesignPackageTest {
    private static void write(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
    }

    private static String bundle(Path path) throws IOException {
        return new String(DesignPackage.bundle(path), StandardCharsets.UTF_8);
    }

    @Test
    void inlinesScriptsStylesAndImagesFromAFolder(@TempDir Path root) throws IOException {
        Path folder = root.resolve("My Line");
        write(folder.resolve("index.html"), """
                <!doctype html><link rel="stylesheet" href="css/style.css">
                <img src="img/logo.svg" alt=""><div style="background: url('img/logo.svg')"></div>
                <script type="module" src="./main.js"></script>
                <img src="https://example.com/a.png"><a href="#top">x</a>""");
        write(folder.resolve("css/style.css"), "body { background: url(../img/logo.svg); }");
        write(folder.resolve("img/logo.svg"), "<svg/>");
        write(folder.resolve("main.js"), "document.body.innerHTML = '<script></script>';");

        String html = bundle(folder);
        assertFalse(html.contains("style.css") || html.contains("main.js") || html.contains("img/logo.svg"), html);
        assertTrue(html.contains("<style>body { background: url(\"data:image/svg+xml;base64,"), html);
        assertTrue(html.contains("<img src=\"data:image/svg+xml;base64,"), html);
        assertTrue(html.contains("style=\"background: url('data:image/svg+xml;base64,"), html);
        assertTrue(html.contains("<script type=\"module\">document.body.innerHTML = '<script><\\/script>';</script>"), html);
        assertTrue(html.contains("https://example.com/a.png") && html.contains("href=\"#top\""), html);
        assertEquals("upload:my_line", DesignPackage.source(folder));
    }

    @Test
    void readsZipsAndSingleFilesAndReportsMissingFiles(@TempDir Path root) throws IOException {
        Path zip = root.resolve("Line.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("line/index.html"));
            out.write("<script src=\"app.js\"></script>".getBytes(StandardCharsets.UTF_8));
            out.putNextEntry(new ZipEntry("line\\app.js"));
            out.write("run()".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("<script>run()</script>", bundle(zip));
        assertEquals("upload:line", DesignPackage.source(zip));

        Path single = root.resolve("keihin_tohoku.html");
        write(single, "<p>built</p>");
        assertEquals("<p>built</p>", bundle(single));
        assertEquals("upload:keihin_tohoku", DesignPackage.source(single));

        Path broken = root.resolve("broken/index.html");
        write(broken, "<img src=\"../secret.png\">");
        var problem = assertThrows(DesignPackage.Problem.class, () -> DesignPackage.bundle(broken.getParent()));
        assertEquals("create_train_controlling_systems.lcd.designs.package_missing", problem.getMessage());
        assertEquals("../secret.png", problem.detail);
    }
}
