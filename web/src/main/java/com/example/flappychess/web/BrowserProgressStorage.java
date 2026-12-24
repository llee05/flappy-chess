package com.example.flappychess.web;

import com.example.flappychess.controller.ProgressStorage;
import org.teavm.jso.JSBody;

/**
 * Keeps the progress record in its own localStorage key so lobby scripts can read it. It stays
 * outside the gdx-teavm {@code pref:} prefix, whose flush rewrites every key under that prefix.
 */
final class BrowserProgressStorage implements ProgressStorage {
    static final String KEY = "flappy-chess-progress";

    @Override public String load() {
        if (!available()) throw new IllegalStateException("localStorage is unavailable");
        return read();
    }

    @Override public void save(String record) {
        if (!write(record)) throw new IllegalStateException("localStorage rejected the progress record");
    }

    @JSBody(script = "try { const key = '__flappy-chess-probe__'; localStorage.setItem(key, '1'); localStorage.removeItem(key); return true; } catch (error) { return false; }")
    private static native boolean available();

    @JSBody(script = "return localStorage.getItem('" + KEY + "');")
    private static native String read();

    @JSBody(params = "record", script = "try { localStorage.setItem('" + KEY + "', record); return true; } catch (error) { return false; }")
    private static native boolean write(String record);
}
