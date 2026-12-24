package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.Achievement;
import com.example.flappychess.model.Birb;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.ChessGameModel;
import com.example.flappychess.model.MatchSettings;
import com.github.bhlangonijr.chesslib.Side;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Skins are presentation only: the same input gives identical motion, hitboxes and timing with every skin. */
class SkinNeutralityTest {
    /** Every skin unlocked, so the equipped skin is really applied rather than resolved to classic. */
    private static ProgressRules everythingUnlocked() {
        ProgressStore store = new ProgressStore(ProgressStorage.memory(), new FlightBests(null));
        for (Achievement achievement : Achievement.values()) store.unlock(achievement);
        return new ProgressRules(store);
    }

    /** Scripted steering, flaps, dashes and a pickup for both birds, through the normal session commands. */
    private static List<String> match(BirdSkin equipped) {
        AtomicLong time = new AtomicLong();
        GameSession session = new GameSession(new ChessGameModel(), MatchSettings.DEFAULT, time::get);
        ProgressRules rules = everythingUnlocked();
        BirdSkin skin = rules.resolveSkin(equipped.name());
        assertEquals(equipped, skin);
        List<String> motion = new ArrayList<>();
        for (int step = 0; step < 360; step++) {
            BirdSkins skins = BirdSkins.forLocal(skin, session, null);
            assertEquals(skin, skins.white()); // Player 1 is White in the first round.
            assertEquals(BirdSkin.CLASSIC, skins.black());
            if (step == 0) { session.command(Side.WHITE, GameAction.RIGHT, true); session.command(Side.BLACK, GameAction.LEFT, true); }
            if (step % 40 == 10) { session.command(Side.WHITE, GameAction.FLAP, true); session.command(Side.WHITE, GameAction.FLAP, false); }
            if (step % 50 == 20) { session.command(Side.BLACK, GameAction.FLAP, true); session.command(Side.BLACK, GameAction.FLAP, false); }
            if (step == 90) { session.command(Side.WHITE, GameAction.DASH, true); session.command(Side.WHITE, GameAction.DASH, false); }
            if (step == 120) session.command(Side.WHITE, GameAction.RIGHT, false);
            if (step == 150) { session.command(Side.WHITE, GameAction.CARRY, true); session.command(Side.WHITE, GameAction.CARRY, false); }
            time.addAndGet(16_666_667);
            session.update(1f / 60);
            for (Birb bird : new Birb[] {session.getWhite(), session.getBlack()}) {
                assertEquals(50, bird.getWidth());
                motion.add(bird.snapshot() + " stun=" + bird.getStunSteps());
            }
            motion.add(session.getCarrier() + " " + session.getClock().getRemainingSeconds(Side.WHITE) + " "
                    + session.getBoardView().getBoard().getFen());
        }
        return motion;
    }

    /** A scored Flight School drill with the progress listener installed, as the game runs it. */
    private static List<String> drill(BirdSkin equipped) {
        AtomicLong time = new AtomicLong();
        FlightSchool school = new FlightSchool(time::get, new FlightBests(null));
        ProgressRules rules = everythingUnlocked();
        school.setListener(rules);
        school.select(FlightSchool.Drill.DASH);
        school.flip();
        school.keyDown(Keys.T);
        school.keyUp(Keys.T);
        List<String> motion = new ArrayList<>();
        school.keyDown(Keys.RIGHT);
        for (int step = 0; step < 60; step++) {
            BirdSkins skins = BirdSkins.forLocal(rules.resolveSkin(equipped.name()), school.getSession(), school);
            assertEquals(equipped, skins.black()); // The drill's bird wears the skin.
            assertEquals(BirdSkin.CLASSIC, skins.white());
            if (step == 30) { school.keyDown(Keys.DOWN); school.keyUp(Keys.DOWN); }
            time.addAndGet(16_666_667);
            school.update(1f / 60);
            motion.add(school.getSession().getBlack().snapshot() + " " + school.getStage() + " " + school.getElapsedMillis());
        }
        school.keyUp(Keys.RIGHT);
        motion.add(school.scoreSummary());
        return motion;
    }

    @Test void everySkinProducesIdenticalMotionAndResults() {
        List<String> classicMatch = match(BirdSkin.CLASSIC), classicDrill = drill(BirdSkin.CLASSIC);
        assertTrue(classicDrill.get(classicDrill.size() - 1).contains("MEDAL"), "The drill run must finish and score");
        for (BirdSkin skin : BirdSkin.values()) {
            assertEquals(classicMatch, match(skin), skin.name());
            assertEquals(classicDrill, drill(skin), skin.name());
        }
    }

    @Test void onlyTheBirdControlledOnThisDeviceWearsTheSkin() {
        assertEquals(new BirdSkins(BirdSkin.CROWN, BirdSkin.CLASSIC), BirdSkins.forOwnSide(BirdSkin.CROWN, Side.WHITE));
        assertEquals(new BirdSkins(BirdSkin.CLASSIC, BirdSkin.CROWN), BirdSkins.forOwnSide(BirdSkin.CROWN, Side.BLACK));
        assertEquals(BirdSkins.CLASSIC, new BirdSkins(null, null));
        FlightSchool lesson = new FlightSchool(new AtomicLong()::get, new FlightBests(null));
        // The two-bird lesson follows Player 1's layout, like local play.
        assertEquals(BirdSkin.SCARF, BirdSkins.forLocal(BirdSkin.SCARF, lesson.getSession(), lesson).white());
        assertEquals(BirdSkin.CLASSIC, BirdSkins.forLocal(BirdSkin.SCARF, lesson.getSession(), lesson).black());
        AtomicLong time = new AtomicLong();
        LocalMatch local = new LocalMatch(() -> new GameSession(new ChessGameModel(), new MatchSettings(1000, 0), time::get));
        time.set(1_000_000_000L);
        local.update(0);
        local.nextRound(true); // Player 1 now flies Black.
        assertFalse(local.getSession().getSeries().firstWhite());
        assertEquals(new BirdSkins(BirdSkin.CLASSIC, BirdSkin.SCARF), BirdSkins.forLocal(BirdSkin.SCARF, local.getSession(), null));
    }
}
