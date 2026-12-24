package com.example.flappychess.content;

import com.badlogic.gdx.Gdx;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Player-facing text catalog. Each namespace is a UTF-8 {@code assets/content/<namespace>.properties}
 * file shared by the native renderer and, through the generated {@code content.js}, the browser.
 */
public final class GameContent {
    /** Every catalog file, in the order the browser script lists them. */
    public static final List<String> NAMESPACES = List.of(
            "flight-school", "lobby", "match", "mobile", "network", "onboarding", "progress");

    private final String namespace;
    private final Map<String, String> text;

    public GameContent(String namespace) {
        if (!NAMESPACES.contains(namespace)) throw new IllegalArgumentException("Unknown content namespace: " + namespace);
        this.namespace = namespace;
        String path = path(namespace);
        try (InputStream input = Gdx.files == null
                ? GameContent.class.getResourceAsStream("/" + path)
                : Gdx.files.internal(path).read()) {
            if (input == null) throw new IllegalStateException("Missing " + path);
            text = parse(read(input));
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read " + path, error);
        }
    }

    public static String path(String namespace) { return "content/" + namespace + ".properties"; }

    public String namespace() { return namespace; }
    public boolean has(String key) { return text.containsKey(key); }
    /** Sorted, read-only view of every key in this namespace. */
    public Map<String, String> entries() { return text; }

    public String get(String key) {
        String value = text.get(key);
        if (value == null) throw new IllegalArgumentException("Missing " + namespace + " content: " + key);
        return value;
    }

    /** Looks up {@code key} and fills its {@code {name}} placeholders from alternating name/value pairs. */
    public String format(String key, Object... pairs) { return fill(get(key), pairs); }

    /** Replaces each named {@code {name}} placeholder; unnamed placeholders stay as written. */
    public static String fill(String template, Object... pairs) {
        if (pairs.length % 2 != 0) throw new IllegalArgumentException("Placeholders need name/value pairs");
        String result = template;
        for (int i = 0; i < pairs.length; i += 2) {
            result = result.replace("{" + pairs[i] + "}", String.valueOf(pairs[i + 1]));
        }
        return result;
    }

    static Map<String, String> parse(String source) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(source));
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        Map<String, String> result = new TreeMap<>();
        for (String key : properties.stringPropertyNames()) result.put(key, properties.getProperty(key));
        return Collections.unmodifiableMap(result);
    }

    static String read(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int count; (count = input.read(buffer)) >= 0; ) bytes.write(buffer, 0, count);
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }
}
