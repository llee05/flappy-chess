package com.example.flappychess.web;

import org.teavm.jso.JSBody;
import org.teavm.jso.browser.Storage;

/**
 * Prepares browser storage for gdx-teavm's preferences before libGDX opens them. Its preferences parse
 * every stored entry by type suffix, and one bad value (such as a hand-edited personal best) makes it
 * discard all of them, so the next flush would erase the player's other bests and the sound setting.
 * Without any storage it fails on every read, so a missing store is replaced by one for this visit.
 */
final class BrowserPreferences {
    /** gdx-teavm's key prefix for {@code Gdx.app.getPreferences("flappy-chess-settings")} (frozen format). */
    static final String PREFIX = "pref:flappy-chess:flappy-chess-settings:";

    private BrowserPreferences() { }

    /** Call before libGDX opens its preferences. Denied storage is left alone: reading it throws, and play continues. */
    static void prepare() {
        keepInMemoryWhenMissing();
        dropUnreadable();
    }

    private static void dropUnreadable() {
        Storage storage = localStorage();
        if (storage == null) return;
        try {
            for (int i = storage.getLength() - 1; i >= 0; i--) {
                String key = storage.key(i);
                if (key != null && key.startsWith(PREFIX) && !readable(key, storage.getItem(key))) storage.removeItem(key);
            }
        } catch (RuntimeException unavailable) { /* Preferences are optional; play continues without them. */ }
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

    // Some webviews expose a null localStorage. Nothing in it survives the reload that ends each game.
    @JSBody(script = "try { if (window.localStorage) return; } catch (error) { return; }"
            + " var items = {};"
            + " Object.defineProperty(window, 'localStorage', { configurable: true, value: {"
            + " get length() { return Object.keys(items).length; },"
            + " key: function (index) { var keys = Object.keys(items); return index < keys.length ? keys[index] : null; },"
            + " getItem: function (key) { return Object.prototype.hasOwnProperty.call(items, key) ? items[key] : null; },"
            + " setItem: function (key, value) { items[key] = String(value); },"
            + " removeItem: function (key) { delete items[key]; }, clear: function () { items = {}; } } });")
    private static native void keepInMemoryWhenMissing();
}
