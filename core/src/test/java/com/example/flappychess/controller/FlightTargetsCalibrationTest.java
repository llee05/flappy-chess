package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.Birb;
import com.example.flappychess.model.Medal;
import com.example.flappychess.model.SoloSettings;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static com.example.flappychess.controller.FlightSchool.Drill.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Medal targets must be achievable but not frame-perfect. A predictive pilot with no reaction time
 * sets the fastest clean run (measured: dash 0.65s, heavy cargo 2.27s, recovery 1.32-1.47s,
 * defend 1.00s, full course 5.47-5.73s); gold leaves at least twice that, and silver a further
 * margin for a comfortable run.
 */
class FlightTargetsCalibrationTest {
    private final AtomicLong time = new AtomicLong();

    private void press(FlightSchool school, int key) { school.keyDown(key); school.keyUp(key); }
    private void steps(FlightSchool school, int count) {
        for (int i = 0; i < count && !school.isFinished(); i++) {
            time.addAndGet(16_666_667);
            school.update(1f / 60);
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

    /** The fastest clean scored run through normal input: no reaction delay, no wasted flaps. */
    private FlightSchool fastest(FlightSchool.Drill drill, Side side) {
        FlightSchool school = new FlightSchool(time::get, new FlightBests(null));
        school.select(drill);
        if (side == Side.BLACK) school.flip();
        press(school, Keys.T);
        boolean white = side == Side.WHITE;
        Square origin = white ? Square.D2 : Square.D7, near = white ? Square.D3 : Square.D6;
        FlightSchool.Drill[] legs = drill == COURSE ? new FlightSchool.Drill[] {DASH, WEIGHT, RECOVERY, DEFEND}
                : new FlightSchool.Drill[] {drill};
        for (FlightSchool.Drill leg : legs) {
            switch (leg) {
                case DASH -> {
                    school.keyDown(Keys.D);
                    steps(school, 30);
                    press(school, Keys.S);
                    steps(school, 12);
                    school.keyUp(Keys.D);
                }
                case WEIGHT -> {
                    for (int i = 0; i < 2; i++) {
                        press(school, Keys.E);
                        deliver(school, white ? Square.F2 : Square.F7);
                    }
                }
                case RECOVERY -> {
                    steps(school, 2);
                    fly(school, origin);
                    press(school, Keys.E);
                    deliver(school, near);
                }
                case DEFEND -> {
                    press(school, Keys.SPACE);
                    steps(school, 60);
                    deliver(school, near);
                }
                default -> throw new IllegalArgumentException(leg.name());
            }
        }
        return school;
    }

    @ParameterizedTest @EnumSource(value = FlightSchool.Drill.class, names = {"DASH", "WEIGHT", "RECOVERY", "DEFEND", "COURSE"})
    void goldIsAchievableWithHeadroomAndSilverIsComfortable(FlightSchool.Drill drill) {
        for (Side side : Side.values()) {
            FlightSchool school = fastest(drill, side);
            assertTrue(school.isComplete(), drill + " " + side + ": " + school.instruction());
            assertEquals(0, school.getMissedDrops());
            assertEquals(0, school.getAvoidableBumps());
            long fastest = school.getElapsedMillis();
            System.out.printf("medal %s %s clean=%dms gold=%dms silver=%dms%n",
                    drill, side, fastest, FlightTargets.goldMillis(drill), FlightTargets.silverMillis(drill));
            assertEquals(Medal.GOLD, FlightTargets.medalFor(drill, fastest, true), drill + " " + side);
            assertTrue(FlightTargets.goldMillis(drill) >= 2 * fastest,
                    drill + " " + side + ": gold " + FlightTargets.goldMillis(drill) + " ms vs fastest " + fastest + " ms");
            assertTrue(FlightTargets.silverMillis(drill) * 10 >= FlightTargets.goldMillis(drill) * 16, drill.name());
        }
    }

    @Test void theCourseTargetsCoverTheirFourDrills() {
        long gold = 0, silver = 0;
        for (FlightSchool.Drill leg : new FlightSchool.Drill[] {DASH, WEIGHT, RECOVERY, DEFEND}) {
            assertTrue(FlightTargets.isSingleDrill(leg), leg.name());
            gold += FlightTargets.goldMillis(leg);
            silver += FlightTargets.silverMillis(leg);
        }
        assertTrue(FlightTargets.goldMillis(COURSE) >= gold, "course gold covers the four golds");
        assertTrue(FlightTargets.silverMillis(COURSE) >= silver, "course silver covers the four silvers");
        assertFalse(FlightTargets.isSingleDrill(COURSE));
    }
}
