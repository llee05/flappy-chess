package com.example.flappychess.content;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ContentCatalogTest {
    private static final Path ROOT = Path.of("").toAbsolutePath().getParent();
    private static final Pattern LINE = Pattern.compile("([A-Za-z0-9_.-]+)=(.*)");

    private static String raw(String namespace) throws IOException {
        try (InputStream input = GameContent.class.getResourceAsStream("/" + GameContent.path(namespace))) {
            assertNotNull(input, namespace);
            return GameContent.read(input);
        }
    }

    /** The restricted format that both java.util.Properties and the browser test parser read identically. */
    private static Map<String, String> strict(String namespace, String source) {
        Map<String, String> result = new TreeMap<>();
        String[] lines = source.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String where = namespace + ".properties:" + (i + 1);
            assertFalse(line.endsWith("\r"), where + " uses CRLF");
            if (line.isEmpty() || line.startsWith("#")) continue;
            Matcher match = LINE.matcher(line);
            assertTrue(match.matches(), where + " is not key=value");
            String value = match.group(2);
            assertFalse(!value.isEmpty() && Character.isWhitespace(value.charAt(0)), where + " starts its value with a space");
            StringBuilder text = new StringBuilder();
            for (int c = 0; c < value.length(); c++) {
                char ch = value.charAt(c);
                if (ch != '\\') { text.append(ch); continue; }
                assertTrue(c + 1 < value.length(), where + " ends with a backslash");
                char escaped = value.charAt(++c);
                assertTrue(escaped == 'n' || escaped == '\\', where + " uses an unsupported escape");
                text.append(escaped == 'n' ? '\n' : '\\');
            }
            assertNull(result.put(match.group(1), text.toString()), where + " repeats " + match.group(1));
        }
        return result;
    }

    @Test void everyCatalogFileIsANamespaceInTheRestrictedFormat() throws IOException {
        Set<String> files;
        try (Stream<Path> paths = Files.list(ROOT.resolve("assets/content"))) {
            files = paths.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".properties"))
                    .map(name -> name.substring(0, name.length() - ".properties".length())).collect(Collectors.toCollection(TreeSet::new));
        }
        assertEquals(new TreeSet<>(GameContent.NAMESPACES), files);
        for (String namespace : GameContent.NAMESPACES) {
            String source = raw(namespace);
            assertEquals(strict(namespace, source), new GameContent(namespace).entries(), namespace);
        }
    }

    @Test void flightSchoolTextReadsThroughTheSharedCatalog() {
        FlightSchoolContent school = new FlightSchoolContent();
        GameContent catalog = new GameContent("flight-school");
        assertEquals("WHITE: TAKE FLIGHT", school.get("lesson.WHITE_FLY.title"));
        assertEquals(catalog.get("score.practice"), school.get("score.practice"));
        assertTrue(school.get("score.practice").contains("\n"));
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class, () -> school.get("lesson.MISSING"));
        assertEquals("Missing Flight School content: lesson.MISSING", missing.getMessage());
        assertThrows(IllegalArgumentException.class, () -> catalog.get("lesson.MISSING"));
        assertThrows(IllegalArgumentException.class, () -> new GameContent("unknown"));
    }

    @Test void placeholdersFillByNameAndLeaveOthersAlone() {
        GameContent school = new GameContent("flight-school");
        assertEquals("COURSE 2/4:", school.format("course.title", "leg", 2, "total", 4));
        assertEquals("Fly {to} D3", GameContent.fill("Fly {to} {square}", "square", "D3"));
        assertThrows(IllegalArgumentException.class, () -> GameContent.fill("{a}", "a"));
    }

    @Test void browserScriptCarriesEveryNamespaceSafely(@TempDir Path output) throws IOException {
        Map<String, Map<String, String>> sample = new LinkedHashMap<>();
        sample.put("lobby", Map.of("tricky", "</script><b>\"quoted\" & \\  line\nnext"));
        String script = ContentScript.script(sample);
        assertFalse(script.contains("</script>"));
        assertFalse(script.contains(" "));
        assertEquals(sample.get("lobby").get("tricky"), parse(script).get("lobby").getString("tricky"));

        Path file = output.resolve("content.js");
        ContentScript.write(ROOT.resolve("assets").toFile(), file.toFile());
        JsonValue written = parse(Files.readString(file));
        for (String namespace : GameContent.NAMESPACES) {
            Map<String, String> entries = new GameContent(namespace).entries();
            JsonValue values = written.get(namespace);
            assertNotNull(values, namespace);
            assertEquals(entries.size(), values.size, namespace);
            for (Map.Entry<String, String> entry : entries.entrySet()) assertEquals(entry.getValue(), values.getString(entry.getKey()));
        }
    }

    private static JsonValue parse(String script) {
        String prefix = "window.FLAPPY_CONTENT = ";
        int start = script.indexOf(prefix);
        assertTrue(start >= 0 && script.endsWith("};\n"), script);
        return new JsonReader().parse(script.substring(start + prefix.length(), script.length() - 2));
    }

    @Test void everyKeyTheBrowserReferencesExists() throws IOException {
        Path webapp = ROOT.resolve("web/src/main/webapp");
        assertTrue(Files.isDirectory(webapp), webapp.toString());
        Pattern call = Pattern.compile("FlappyText\\.get\\(\\s*'([^']+)'\\s*,\\s*'([^']+)'");
        Pattern attribute = Pattern.compile("data-text=\"([^\":]+):([^\"]+)\"");
        Map<String, GameContent> catalogs = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(webapp)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".js") || path.toString().endsWith(".html")).toList()) {
                String source = Files.readString(file);
                for (Pattern pattern : new Pattern[] {call, attribute}) {
                    Matcher match = pattern.matcher(source);
                    while (match.find()) {
                        String namespace = match.group(1), key = match.group(2);
                        assertTrue(GameContent.NAMESPACES.contains(namespace), file.getFileName() + " uses namespace " + namespace);
                        GameContent catalog = catalogs.computeIfAbsent(namespace, GameContent::new);
                        assertTrue(catalog.has(key), file.getFileName() + " uses missing " + namespace + ":" + key);
                    }
                }
            }
        }
    }
}
