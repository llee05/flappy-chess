package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.InputAdapter;
import java.util.function.Supplier;

/** Setup consumes gameplay keys only while its screen is open. */
public final class MatchSetupInput extends InputAdapter {
    private final Supplier<MatchSetup> current;
    private final Runnable start;

    public MatchSetupInput(Supplier<MatchSetup> current, Runnable start) {
        this.current = current;
        this.start = start;
    }

    @Override public boolean keyDown(int key) {
        MatchSetup setup = current.get();
        if (setup == null) return false;
        switch (key) {
            case Keys.TAB, Keys.DOWN -> setup.focusNext(1);
            case Keys.UP -> setup.focusNext(-1);
            case Keys.LEFT -> setup.changeFocused(-1);
            case Keys.RIGHT -> setup.changeFocused(1);
            case Keys.ENTER -> start.run();
            case Keys.SPACE -> {
                if (setup.focus() == MatchSetup.Option.START) start.run();
                else setup.changeFocused(1);
            }
            default -> { }
        }
        return true;
    }

    @Override public boolean keyUp(int key) { return current.get() != null; }
}
