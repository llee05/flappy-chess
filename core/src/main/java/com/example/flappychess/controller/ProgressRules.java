package com.example.flappychess.controller;

import com.example.flappychess.content.GameContent;
import com.example.flappychess.model.Achievement;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.Medal;
import com.github.bhlangonijr.chesslib.Side;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Records Flight School medals and achievements, and writes the short result note that names the
 * medal earned and the next target. Progress is cosmetic: it never changes play.
 */
public final class ProgressRules implements FlightSchool.Listener {
    private final ProgressStore store;
    private final GameContent text = new GameContent("progress");
    private final GameContent school = new GameContent("flight-school");
    private FlightSchool.Drill noteDrill;
    private Side noteSide;
    private String note = "";
    private final List<Achievement> unlocked = new ArrayList<>();
    // What the player had before the attempt now finishing. Flight School saves a new personal best
    // before it reports, and a best alone can already show bronze or silver.
    private final Map<String, Medal> shown = new HashMap<>();
    private Set<Achievement> earnedBefore;

    public ProgressRules(ProgressStore store) {
        this.store = store;
        remember();
    }

    private void remember() {
        earnedBefore = store.earned();
        for (FlightSchool.Drill drill : FlightSchool.Drill.values()) {
            if (!FlightTargets.hasMedals(drill)) continue;
            for (Side side : Side.values()) shown.put(ProgressStore.medalKey(drill, side), store.medal(drill, side));
        }
    }

    public ProgressStore store() { return store; }

    @Override public void finished(FlightSchool.Result result) {
        Set<Achievement> before = earnedBefore;
        List<Achievement> fresh = new ArrayList<>();
        if (result.drill() == FlightSchool.Drill.DELIVERIES && result.completed()) unlock(Achievement.FIRST_FLIGHT, fresh);
        Medal earned = Medal.NONE;
        boolean raised = false;
        boolean scoredDrill = result.scored() && FlightTargets.hasMedals(result.drill());
        if (scoredDrill && result.completed()) {
            earned = FlightTargets.medalFor(result.drill(), result.elapsedMillis(), result.clean());
            Medal previous = shown.getOrDefault(ProgressStore.medalKey(result.drill(), result.side()), Medal.NONE);
            store.recordMedal(result.drill(), result.side(), earned);
            raised = !previous.atLeast(earned);
            if (result.drill() == FlightSchool.Drill.COURSE) {
                unlock(Achievement.COURSE_GRADUATE, fresh);
                if (result.clean()) unlock(Achievement.CLEAN_COURSE, fresh);
            }
        }
        if (result.completed() && (scoredDrill || result.drill() == FlightSchool.Drill.DELIVERIES)) {
            recordEarned(fresh);
        }
        fresh.removeAll(before);
        unlocked.addAll(fresh);
        noteDrill = result.drill();
        noteSide = result.side();
        note = scoredDrill ? note(result, earned, raised, fresh) : "";
        remember();
    }

    /** Called once when an online match reaches a result; returns whether the achievement was new. */
    public boolean recordOnlineMatch() {
        List<Achievement> fresh = new ArrayList<>();
        unlock(Achievement.ONLINE_MATCH, fresh);
        unlocked.addAll(fresh);
        remember();
        return !fresh.isEmpty();
    }

    /** Saves achievements the medals already prove, so they survive later target changes. */
    private void recordEarned(List<Achievement> fresh) {
        for (Achievement achievement : store.earned()) unlock(achievement, fresh);
    }

    private void unlock(Achievement achievement, List<Achievement> fresh) {
        if (store.unlock(achievement)) fresh.add(achievement);
    }

    /** Achievements unlocked during this visit, oldest first. */
    public List<Achievement> unlockedThisVisit() { return List.copyOf(unlocked); }

    @Override public String note(FlightSchool.Drill drill, Side side) {
        return drill == noteDrill && side == noteSide ? note : "";
    }

    private String note(FlightSchool.Result result, Medal earned, boolean raised, List<Achievement> fresh) {
        Medal held = store.medal(result.drill(), result.side());
        List<String> lines = new ArrayList<>();
        if (earned != Medal.NONE) lines.add(text.format(raised ? "note.medal.new" : "note.medal.run", "medal", medalName(earned)));
        else lines.add(held == Medal.NONE ? text.get("note.medal.none") : text.format("note.medal.held", "medal", medalName(held)));
        List<BirdSkin> skins = new ArrayList<>();
        for (BirdSkin skin : BirdSkin.values()) if (fresh.contains(skin.unlockedBy())) skins.add(skin);
        // Two short lines at most: a new skin takes the place of the next target for this result.
        if (skins.size() == 1) lines.add(text.format("note.skin", "skin", text.get(skins.get(0).nameKey()).toUpperCase(Locale.ROOT)));
        else if (!skins.isEmpty()) lines.add(text.format("note.skins", "count", skins.size()));
        else lines.add(switch (held) {
            case NONE, BRONZE -> text.format("note.next.silver", "time", seconds(FlightTargets.silverMillis(result.drill())));
            case SILVER -> text.format("note.next.gold", "time", seconds(FlightTargets.goldMillis(result.drill())));
            case GOLD -> text.get("note.next.done");
        });
        return String.join("\n", lines);
    }

    private String medalName(Medal medal) { return text.get("medal." + medal.name()).toUpperCase(Locale.ROOT); }

    private String seconds(long millis) {
        return school.format("score.seconds", "seconds", millis / 1000,
                "hundredths", (millis % 1000 < 100 ? "0" : "") + millis % 1000 / 10);
    }

    /** The skin to draw for this device's bird: the equipped one when it exists and is unlocked. */
    public BirdSkin resolveSkin(String equipped) { return store.resolveSkin(equipped); }
}
