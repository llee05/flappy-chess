package com.example.flappychess.content;

import com.badlogic.gdx.Gdx;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Shared instruction catalog for the native HUD, accessible summary, and touch UI. */
public final class FlightSchoolContent {
    private static final String PATH = "content/flight-school.properties";
    private final Properties text = new Properties();

    public FlightSchoolContent() {
        try (InputStream input = Gdx.files == null
                ? FlightSchoolContent.class.getResourceAsStream("/" + PATH)
                : Gdx.files.internal(PATH).read()) {
            if (input == null) throw new IllegalStateException("Missing " + PATH);
            text.load(input);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read " + PATH, error);
        }
    }

    public String get(String key) {
        String value = text.getProperty(key);
        if (value == null) throw new IllegalArgumentException("Missing Flight School content: " + key);
        return value;
    }
}
