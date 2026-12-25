package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.Preferences;
import com.example.flappychess.model.Birb;
import com.example.flappychess.model.SoloSettings;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static com.example.flappychess.controller.FlightSchool.Drill.*;
import static com.example.flappychess.controller.FlightSchool.Stage.EVADE;
import static com.example.flappychess.controller.FlightSchool.Stage.FAILED;
import static com.example.flappychess.controller.FlightSchool.Stage.HEAVY_QUEEN;
import static com.example.flappychess.controller.FlightSchool.Stage.HEAVY_ROOK;
import static com.example.flappychess.controller.FlightSchool.Stage.RECOVER;
import static com.example.flappychess.controller.FlightSchool.Stage.TAKE_BUMP;
import static org.junit.jupiter.api.Assertions.*;

class FlightScoringTest {
    private static final float STEP = 1f / 60;
    private final AtomicLong time = new AtomicLong();
    private final FlightBests bests = new FlightBests(null);

    private FlightSchool school(FlightSchool.Drill drill, Side side) {
        FlightSchool school = new FlightSchool(time::get, bests);
        school.select(drill);
        if (side == Side.BLACK) school.flip();
        press(school, Keys.T);
        return school;
    }
    private void press(FlightSchool school, int key) { school.keyDown(key); school.keyUp(key); }
    private void steps(FlightSchool school, int count) {
        for (int i = 0; i < count; i++) {
            time.addAndGet(16_666_667);
            school.update(STEP);
        }
    }
    private void fly(FlightSchool school, Square target) {
        GameSession game = school.getSession();
        BirdPilot pilot = new BirdPilot(game, school.getSide(), SoloSettings.Level.HARD);
        Birb bird = school.getSide() == Side.WHITE ? game.getWhite() : game.getBlack();
        for (int i = 0; i < 1200; i++) {
            if (pilot.flyTo(target) && !bird.isStunned() && game.getHitStopSteps() == 0) {
                pilot.release();
                return;
            }
            steps(school, 1);
            assertFalse(school.isFinished(), school.instruction());
        }
        fail("Did not reach " + target);
    }
    private void deliver(FlightSchool school, Square target) {
        fly(school, target);
        press(school, Keys.E);
    }
    private void dash(FlightSchool school) {
        school.keyDown(Keys.D);
        steps(school, 30);
        press(school, Keys.S);
        steps(school, 12);
        school.keyUp(Keys.D);
    }

    @Test void scoringIsOptInAndUsesRealElapsedTimeIncludingFocusLoss() {
        FlightSchool school = new FlightSchool(time::get, bests);
        press(school, Keys.T); // The original two-bird lesson stays untimed.
        assertFalse(school.isScored());
        school.select(DASH);
        assertFalse(school.isScored());
        time.addAndGet(Duration.ofHours(1).toNanos());
        school.update(0);
        assertEquals(0, school.getElapsedMillis());
        press(school, Keys.T);
        time.addAndGet(Duration.ofSeconds(7).toNanos());
        school.releaseInput();
        school.update(.25f);
        assertEquals(7000, school.getElapsedMillis());
        assertFalse(school.getSession().isTimed());
        assertFalse(school.getSession().isGameOver());
        dash(school);
        assertTrue(school.isComplete());
        long elapsed = school.getElapsedMillis();
        assertEquals(elapsed, school.getBestMillis());
        assertTrue(school.isNewBest());
        time.addAndGet(Duration.ofHours(1).toNanos());
        school.update(1);
        assertEquals(elapsed, school.getElapsedMillis());
        assertEquals(0, school.getCleanDeliveries()); // Dash is a crossing, not a delivery.
        press(school, Keys.R);
        assertTrue(school.isScored());
        assertFalse(school.isNewBest());
        assertEquals(0, school.getElapsedMillis());
        dash(school);
        assertTrue(school.isNewBest());
        assertTrue(school.getBestMillis() < elapsed);
        press(school, Keys.T);
        assertFalse(school.isScored());
        assertEquals(0, school.getElapsedMillis());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void missesSpoilOnlyTheirDeliveryAndCancellingAPickupIsFree(Side side) {
        FlightSchool school = school(WEIGHT, side);
        press(school, Keys.E);
        press(school, Keys.E); // Intentional cancellation.
        assertEquals(0, school.getMissedDrops());
        press(school, Keys.E);
        deliver(school, side == Side.WHITE ? Square.E3 : Square.E6); // Illegal rook drop.
        assertEquals(1, school.getMissedDrops());
        assertEquals(side, school.getSession().getCarrier());
        school.update(0);
        assertEquals(1, school.getMissedDrops()); // Events are consumed exactly once.
        deliver(school, side == Side.WHITE ? Square.F2 : Square.F7);
        assertEquals(HEAVY_QUEEN, school.getStage());
        assertEquals(0, school.getCleanDeliveries());
        press(school, Keys.E);
        deliver(school, side == Side.WHITE ? Square.F2 : Square.F7);
        assertTrue(school.isComplete());
        assertEquals(1, school.getCleanDeliveries());
        assertEquals(1, school.getMissedDrops());
        assertTrue(school.getBestMillis() > 0);
        press(school, Keys.R);
        assertEquals(0, school.getMissedDrops());
        assertEquals(0, school.getCleanDeliveries());
        assertEquals(HEAVY_ROOK, school.getStage());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void onlyTheRequiredRecoveryImpactIsExcluded(Side side) {
        FlightSchool school = school(RECOVERY, side);
        steps(school, 2);
        assertTrue(school.getSession().getLastBump().dropped());
        assertEquals(RECOVER, school.getStage());
        assertEquals(0, school.getAvoidableBumps());
        fly(school, side == Side.WHITE ? Square.D2 : Square.D7);
        press(school, Keys.E);
        deliver(school, side == Side.WHITE ? Square.D3 : Square.D6);
        assertTrue(school.isComplete());
        assertEquals(1, school.getCleanDeliveries());

        press(school, Keys.R);
        press(school, Keys.E); // Empty impacts are not the required cargo-dropping ram.
        steps(school, 2);
        assertFalse(school.getSession().getLastBump().dropped());
        assertEquals(TAKE_BUMP, school.getStage());
        assertEquals(1, school.getAvoidableBumps());
        school.update(0);
        assertEquals(1, school.getAvoidableBumps());

        press(school, Keys.R);
        steps(school, 2);
        // A later impact in recovery is avoidable; do not exempt the entire drill.
        school.getSession().getFeedback().emit(GameFeedback.Kind.BUMP_DROP, side, Square.D2);
        school.update(0);
        assertEquals(1, school.getAvoidableBumps());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void failedRunsFreezeTheirMetricsAndNeverWriteABest(Side side) {
        FlightSchool school = school(DEFEND, side);
        steps(school, 60);
        assertEquals(FAILED, school.getStage());
        assertEquals(1, school.getAvoidableBumps());
        assertEquals(-1, school.getBestMillis());
        long stopped = school.getElapsedMillis();
        time.addAndGet(Duration.ofHours(1).toNanos());
        school.update(1);
        assertEquals(stopped, school.getElapsedMillis());
        press(school, Keys.R);
        assertEquals(EVADE, school.getStage());
        assertEquals(0, school.getAvoidableBumps());

        school.select(WEIGHT);
        press(school, Keys.E);
        deliver(school, side == Side.WHITE ? Square.E2 : Square.E7); // Legal, wrong target.
        assertEquals(FAILED, school.getStage());
        assertEquals(1, school.getMissedDrops());
        assertEquals(0, school.getCleanDeliveries());
        assertEquals(-1, school.getBestMillis());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void combinedCourseReusesAllFourDrillsAndKeepsOneRun(Side side) {
        FlightSchool school = school(COURSE, side);
        dash(school);
        assertEquals(COURSE, school.getDrill());
        assertEquals(1, school.getCourseLeg());
        assertEquals(HEAVY_ROOK, school.getStage());
        long dashTime = school.getElapsedMillis();
        Square heavyTarget = side == Side.WHITE ? Square.F2 : Square.F7;
        for (int i = 0; i < 2; i++) {
            press(school, Keys.E);
            deliver(school, heavyTarget);
        }
        assertEquals(2, school.getCourseLeg());
        assertEquals(TAKE_BUMP, school.getStage());
        assertEquals(2, school.getCleanDeliveries());
        assertTrue(school.getElapsedMillis() > dashTime);
        assertEquals(-1, school.getBestMillis());
        steps(school, 2);
        assertEquals(0, school.getAvoidableBumps());
        fly(school, side == Side.WHITE ? Square.D2 : Square.D7);
        press(school, Keys.E);
        deliver(school, side == Side.WHITE ? Square.D3 : Square.D6);
        assertEquals(3, school.getCourseLeg());
        assertEquals(EVADE, school.getStage());
        press(school, Keys.SPACE);
        steps(school, 60);
        deliver(school, side == Side.WHITE ? Square.D3 : Square.D6);
        assertTrue(school.isComplete());
        assertEquals(4, school.getCleanDeliveries());
        assertEquals(0, school.getAvoidableBumps());
        assertEquals(school.getElapsedMillis(), school.getBestMillis());
        assertEquals(-1, bests.get(WEIGHT, side)); // Course results do not overwrite drill records.
        assertEquals(-1, bests.get(COURSE, side.flip()));
        press(school, Keys.R);
        assertEquals(0, school.getCourseLeg());
        assertEquals(DASH.name(), school.getStage().name());
        assertEquals(0, school.getCleanDeliveries());
        press(school, Keys.F);
        assertEquals(side.flip(), school.getSide());
        assertEquals(-1, school.getBestMillis());
    }

    @Test void bestsPersistPerDrillAndGravityAndKeepTheFastestCompletion() {
        Map<String, Long> saved = new HashMap<>();
        AtomicLong flushes = new AtomicLong();
        Preferences preferences = (Preferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {Preferences.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getLong" -> saved.getOrDefault((String) args[0], (Long) args[1]);
                    case "putLong" -> { saved.put((String) args[0], (Long) args[1]); yield proxy; }
                    case "flush" -> { flushes.incrementAndGet(); yield null; }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        FlightBests first = new FlightBests(preferences);
        for (FlightSchool.Drill drill : new FlightSchool.Drill[] {DASH, WEIGHT, RECOVERY, DEFEND, COURSE}) {
            for (Side side : Side.values()) {
                long value = 1000L * (drill.ordinal() + 1) + side.ordinal();
                assertEquals(-1, first.get(drill, side));
                assertTrue(first.record(drill, side, value));
                assertFalse(first.record(drill, side, value));
                assertFalse(first.record(drill, side, value + 1));
                assertTrue(first.record(drill, side, value - 1));
                assertEquals(value - 1, new FlightBests(preferences).get(drill, side));
            }
        }
        assertEquals(10, saved.size());
        assertEquals(20, flushes.get());
    }

    @Test void unavailablePreferencesKeepRecordsInMemoryWithoutPreventingPlay() {
        Preferences unavailable = (Preferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {Preferences.class}, (proxy, method, args) -> { throw new RuntimeException("denied"); });
        FlightBests store = new FlightBests(unavailable);
        assertEquals(-1, store.get(DASH, Side.WHITE));
        assertTrue(store.record(DASH, Side.WHITE, 1234));
        assertEquals(1234, store.get(DASH, Side.WHITE));
        assertFalse(store.record(DASH, Side.WHITE, 2345));
        assertEquals(-1, store.get(DASH, Side.BLACK));
    }

    @Test void progressNotesFollowEachScoredResultAndNeverAppearInPractice() {
        ProgressRules progress = new ProgressRules(new ProgressStore(ProgressStorage.memory(), bests));
        FlightSchool school = new FlightSchool(time::get, bests);
        school.setListener(progress);
        school.select(DASH);
        dash(school); // Untimed practice earns no medal and shows no note.
        assertTrue(school.isComplete());
        assertEquals(school.text("score.practice"), school.scoreSummary());
        press(school, Keys.T);
        assertFalse(school.scoreSummary().contains("MEDAL")); // Not until the scored run finishes.
        dash(school);
        assertTrue(school.isComplete());
        assertTrue(school.scoreSummary().endsWith("\nNEW BEST!\nNEW GOLD MEDAL!\nNEW SKIN: GOGGLES"), school.scoreSummary());
        press(school, Keys.R);
        dash(school);
        assertTrue(school.scoreSummary().endsWith("\nRUN MEDAL: GOLD\nCHASE YOUR BEST")
                || school.scoreSummary().endsWith("\nNEW BEST!\nRUN MEDAL: GOLD\nCHASE YOUR BEST"), school.scoreSummary());
        press(school, Keys.F); // The other gravity has its own medal and unlocks Both ways up.
        assertFalse(school.scoreSummary().contains("MEDAL"));
        dash(school);
        assertTrue(school.isComplete(), school.instruction());
        assertTrue(school.scoreSummary().endsWith("\nNEW GOLD MEDAL!\nNEW SKIN: FEATHER"), school.scoreSummary());
        assertEquals(com.example.flappychess.model.Medal.GOLD, progress.store().medal(DASH, Side.BLACK));
    }
}
