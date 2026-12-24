package com.example.flappychess.content;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/** Build-time JDK helper: writes every catalog namespace as the browser's {@code content.js}. */
public final class ContentScript {
    private ContentScript() { }

    public static void write(File assets, File output) throws IOException {
        Map<String, Map<String, String>> catalog = new LinkedHashMap<>();
        for (String namespace : GameContent.NAMESPACES) {
            try (InputStream input = Files.newInputStream(new File(assets, GameContent.path(namespace)).toPath())) {
                catalog.put(namespace, GameContent.parse(GameContent.read(input)));
            }
        }
        Files.writeString(output.toPath(), script(catalog), StandardCharsets.UTF_8);
    }

    public static String script(Map<String, Map<String, String>> catalog) {
        StringBuilder out = new StringBuilder("// Generated from assets/content by BuildWeb. Edit the .properties files instead.\n")
                .append("window.FLAPPY_CONTENT = {");
        boolean firstNamespace = true;
        for (Map.Entry<String, Map<String, String>> namespace : catalog.entrySet()) {
            if (!firstNamespace) out.append(',');
            firstNamespace = false;
            out.append('\n').append(quote(namespace.getKey())).append(": {");
            boolean first = true;
            for (Map.Entry<String, String> entry : namespace.getValue().entrySet()) {
                if (!first) out.append(',');
                first = false;
                out.append('\n').append("  ").append(quote(entry.getKey())).append(": ").append(quote(entry.getValue()));
            }
            out.append("\n}");
        }
        return out.append("\n};\n").toString();
    }

    /** JSON string literal that is also safe inside an HTML script element. */
    static String quote(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20 || c == '<' || c == '>' || c == '&' || c == ' ' || c == ' ') {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
