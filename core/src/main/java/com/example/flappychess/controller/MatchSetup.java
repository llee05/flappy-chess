package com.example.flappychess.controller;

import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.MatchSettings;
import com.example.flappychess.model.SoloSettings;
import com.github.bhlangonijr.chesslib.Side;
import java.util.ArrayList;
import java.util.List;

/** Choices shared by the desktop setup screen and the browser lobby. */
public final class MatchSetup {
    public static final List<Integer> MINUTES = List.of(0, 1, 5, 10, 15, 30, 60);
    public static final List<Integer> INCREMENTS = List.of(0, 2, 5, 10, 15, 30, 60);
    public enum Option { OPPONENT, COLOR, TIME, INCREMENT, CHESS, FLIGHT, SKIN, START }
    private Option focus = Option.OPPONENT;
    private int timeIndex, incrementIndex;
    private boolean computer;
    private SoloSettings solo = SoloSettings.DEFAULT;
    private List<BirdSkin> skins = List.of(BirdSkin.CLASSIC);
    private int skinIndex;

    public MatchSetup(MatchSettings settings) {
        timeIndex = Math.max(0, MINUTES.indexOf((int) (settings.initialMillis() / 60_000)));
        incrementIndex = Math.max(0, INCREMENTS.indexOf((int) (settings.incrementMillis() / 1000)));
    }

    public MatchSetup(MatchSettings settings, SoloSettings solo) {
        this(settings);
        computer = solo != null;
        if (solo != null) this.solo = solo;
    }
    public Option focus() { return focus; }
    public void focus(Option option) { focus = option; }
    public void focusNext(int direction) {
        focus = Option.values()[Math.floorMod(focus.ordinal() + direction, Option.values().length)];
    }
    public void changeFocused(int direction) {
        switch (focus) {
            case OPPONENT -> toggleOpponent();
            case COLOR -> changeColor();
            case TIME -> changeTime(direction);
            case INCREMENT -> changeIncrement(direction);
            case CHESS -> {
                var levels = SoloSettings.ChessLevel.values();
                solo = new SoloSettings(solo.humanSide(), levels[Math.floorMod(solo.chess().ordinal() + direction, levels.length)], solo.flight());
            }
            case FLIGHT -> {
                var levels = SoloSettings.Level.values();
                solo = new SoloSettings(solo.humanSide(), solo.chess(), levels[Math.floorMod(solo.flight().ordinal() + direction, levels.length)]);
            }
            case SKIN -> changeSkin(direction);
            case START -> { }
        }
    }

    public void toggleOpponent() { computer = !computer; }
    public void changeChess() { solo = new SoloSettings(solo.humanSide(), solo.chess().next(), solo.flight()); }
    public void changeFlight() { solo = new SoloSettings(solo.humanSide(), solo.chess(), solo.flight().next()); }
    public void changeColor() { solo = new SoloSettings(solo.humanSide().flip(), solo.chess(), solo.flight()); }
    public SoloSettings soloSettings() { return computer ? solo : null; }
    public String opponentLabel() { return computer ? "COMPUTER" : "LOCAL FRIEND"; }
    public String chessLabel() { return solo.chess().name(); }
    public String flightLabel() { return solo.flight().name(); }
    public String colorLabel() { return computer ? solo.humanSide().name() : "SOLO COLOR"; }

    /**
     * Cosmetic choice for the bird controlled on this device: the classic bird plus each unlocked skin,
     * starting from the equipped one. Presentation only; it never reaches the match settings.
     */
    public void offerSkins(List<BirdSkin> unlocked, BirdSkin equipped) {
        List<BirdSkin> offered = new ArrayList<>();
        offered.add(BirdSkin.CLASSIC);
        for (BirdSkin skin : BirdSkin.values()) if (skin != BirdSkin.CLASSIC && unlocked.contains(skin)) offered.add(skin);
        skins = List.copyOf(offered);
        skinIndex = Math.max(0, skins.indexOf(equipped));
    }
    public void changeSkin(int direction) { skinIndex = Math.floorMod(skinIndex + direction, skins.size()); }
    public BirdSkin skin() { return skins.get(skinIndex); }
    /** Skins on offer, including the classic bird. */
    public int skinCount() { return skins.size(); }
    /** The bird that wears the skin: Player 1's bird, which is the human's bird against the computer. */
    public Side skinSide() { return computer ? solo.humanSide() : Side.WHITE; }

    public void changeTime(int direction) {
        timeIndex = Math.floorMod(timeIndex + direction, MINUTES.size());
        if (MINUTES.get(timeIndex) == 0) incrementIndex = 0;
    }

    public void changeIncrement(int direction) {
        if (MINUTES.get(timeIndex) != 0) incrementIndex = Math.floorMod(incrementIndex + direction, INCREMENTS.size());
    }

    public MatchSettings settings() { return MatchSettings.minutes(MINUTES.get(timeIndex), INCREMENTS.get(incrementIndex)); }
    public String timeLabel() { return MINUTES.get(timeIndex) == 0 ? "UNTIMED" : MINUTES.get(timeIndex) + " MINUTES PER SIDE"; }
    public String incrementLabel() { return INCREMENTS.get(incrementIndex) + " SECONDS PER MOVE"; }
}
