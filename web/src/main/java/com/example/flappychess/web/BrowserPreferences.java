package com.example.flappychess.web;

import com.github.xpenatan.gdx.teavm.backends.web.WebPreferences;
import java.util.HashMap;
import java.util.Map;
import org.teavm.jso.JSBody;
import org.teavm.jso.browser.Storage;

/** Keep the backend's typed preference format, but flush only changed keys to persistent storage. */
final class BrowserPreferences extends WebPreferences {
    static final String NAME = "flappy-chess-settings";
    private static final String NAMESPACE = "flappy-chess:" + NAME;
    static final String PREFIX = "pref:" + NAMESPACE + ":";

    private final Storage disk;
    private final Storage buffer;
    private final Map<String, String> saved;

    private BrowserPreferences(Storage disk, Storage buffer) {
        super(buffer, NAMESPACE, false);
        this.disk = disk;
        this.buffer = buffer;
        // Compare backend encodings so reading an old or unknown value never normalizes it on disk.
        saved = encode();
    }

    static BrowserPreferences open() {
        Storage disk = localStorage();
        Storage buffer = memoryStorage();
        if (disk != null) {
            try {
                for (int i = disk.getLength() - 1; i >= 0; i--) {
                    String key = disk.key(i);
                    if (key == null || !key.startsWith(PREFIX)) continue;
                    try {
                        String value = disk.getItem(key);
                        if (value == null) continue;
                        if (readable(key, value)) buffer.setItem(key, value);
                        else disk.removeItem(key);
                    } catch (RuntimeException unavailable) { /* Other entries may still be readable. */ }
                }
            } catch (RuntimeException unavailable) { /* Enumeration is optional, too. */ }
        }
        return new BrowserPreferences(disk, buffer);
    }

    private Map<String, String> encode() {
        // WebPreferences.flush deletes its entire prefix before writing. Only let it clear this buffer.
        buffer.clear();
        super.flush();
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < buffer.getLength(); i++) {
            String key = buffer.key(i);
            values.put(key, buffer.getItem(key));
        }
        return values;
    }

    @Override public void flush() {
        if (disk == null) return;
        Map<String, String> current = encode();
        for (var entry : current.entrySet()) {
            if (entry.getValue().equals(saved.get(entry.getKey()))) continue;
            disk.setItem(entry.getKey(), entry.getValue());
            saved.put(entry.getKey(), entry.getValue());
        }
        for (var entries = saved.entrySet().iterator(); entries.hasNext();) {
            var entry = entries.next();
            if (current.containsKey(entry.getKey())) continue;
            if (entry.getValue().equals(disk.getItem(entry.getKey()))) disk.removeItem(entry.getKey());
            entries.remove();
        }
    }

    /** Parses like gdx-teavm: the last key character names the type, and other suffixes are strings. */
    static boolean readable(String key, String value) {
        if (key.length() <= PREFIX.length() || value == null) return false;
        try {
            switch (key.charAt(key.length() - 1)) {
                case 'i': Integer.valueOf(value); break;
                case 'l': Long.valueOf(value); break;
                case 'f': Float.valueOf(value); break;
                default: break;
            }
            return true;
        } catch (NumberFormatException corrupt) {
            return false;
        }
    }

    @JSBody(script = "try { return window.localStorage || null; } catch (error) { return null; }")
    private static native Storage localStorage();

    @JSBody(script = """
            const items = new Map();
            return {
                get length() { return items.size; },
                key: function(i) { return i < items.size ? Array.from(items.keys())[i] : null; },
                getItem: function(key) { return items.has(key) ? items.get(key) : null; },
                setItem: function(key, value) { items.set(key, String(value)); },
                removeItem: function(key) { items.delete(key); },
                clear: function() { items.clear(); }
            };
            """)
    private static native Storage memoryStorage();
}
