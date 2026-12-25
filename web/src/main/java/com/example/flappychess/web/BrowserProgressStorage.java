package com.example.flappychess.web;

import com.example.flappychess.controller.ProgressStorage;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.JSProperty;

/**
 * Keeps the progress record in its own localStorage key so lobby scripts can read it. It stays
 * outside the gdx-teavm {@code pref:} prefix, whose flush rewrites every key under that prefix.
 */
final class BrowserProgressStorage implements ProgressStorage {
    static final String KEY = "flappy-chess-progress";

    /** A read that reached storage; {@code value} is null when no record has been saved. */
    interface Stored extends JSObject {
        @JSProperty String getValue();
    }

    @Override public String load() {
        Stored stored = read();
        if (stored == null) throw new IllegalStateException("localStorage is unavailable");
        return stored.getValue();
    }

    @Override public void save(String record) {
        if (!write(record)) throw new IllegalStateException("localStorage rejected the progress record");
    }

    // Denied storage throws on window.localStorage itself; a missing or throwing store counts as unreadable.
    @JSBody(script = "try { const storage = window.localStorage; return storage ? { value: storage.getItem('" + KEY + "') } : null; }"
            + " catch (error) { return null; }")
    private static native Stored read();

    @JSBody(params = "record", script = "try { window.localStorage.setItem('" + KEY + "', record); return true; } catch (error) { return false; }")
    private static native boolean write(String record);
}
