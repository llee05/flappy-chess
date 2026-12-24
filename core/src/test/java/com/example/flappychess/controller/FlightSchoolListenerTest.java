package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.Birb;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static com.example.flappychess.controller.FlightSchool.Drill.*;
import static org.junit.jupiter.api.Assertions.*;

/** The progression hook reports each finished attempt once and changes nothing when unused. */
class FlightSchoolListenerTest {
    private static final float STEP = 1f / 60;
    private final AtomicLong time = new AtomicLong();
    private final List<FlightSchool.Result> results = new ArrayList<>();
    private final FlightSchool.Listener recorder = results::add;

    private FlightSchool school(FlightSchool.Drill drill, Side side, boolean scored) {
        FlightSchool school = new FlightSchool(time::get, new FlightBests(null));
        school.setListener(recorder);
        school.select(drill);
        if (side == Side.BLACK) school.flip();
        if (scored) press(school, Keys.T);
        return school;
    }
    private static void press(FlightSchool school, int key) { school.keyDown(key); school.keyUp(key); }
    private void steps(FlightSchool school, int count) {
        for (int i = 0; i < count && !school.isFinished(); i++) {
            time.addAndGet(16_666_667);
            school.update(STEP);
        }
    }
    private void dash(FlightSchool school) {
        school.keyDown(school.getSide() == Side.WHITE ? Keys.D : Keys.RIGHT);
        steps(school, 30);
        press(school, Keys.S);
        steps(school, 12);
        school.keyUp(school.getSide() == Side.WHITE ? Keys.D : Keys.RIGHT);
    }

    @ParameterizedTest @EnumSource(Side.class)
    void aScoredCompletionReportsItsScoreOnce(Side side) {
        FlightSchool school = school(DASH, side, true);
        time.addAndGet(Duration.ofSeconds(2).toNanos());
        dash(school);
        assertTrue(school.isComplete());
        steps(school, 30);
        school.update(1);
        assertEquals(1, results.size());
        FlightSchool.Result result = results.get(0);
        assertEquals(new FlightSchool.Result(DASH, side, true, true, school.getElapsedMillis(), 0, 0, 0, true,
                school.getElapsedMillis()), result);
        assertTrue(result.elapsedMillis() >= 2000);
        assertTrue(result.clean());
        press(school, Keys.R);
        dash(school);
        assertEquals(2, results.size());
        assertTrue(results.get(1).bestMillis() <= result.bestMillis());
    }

    @Test void failuresAndPracticeRunsAreReportedAsSuch() {
        FlightSchool school = school(DASH, Side.WHITE, false);
        school.keyDown(Keys.D); // Crossing the target without a dash fails the drill.
        steps(school, 240);
        assertEquals(FlightSchool.Stage.FAILED, school.getStage());
        steps(school, 10);
        assertEquals(List.of(new FlightSchool.Result(DASH, Side.WHITE, false, false, 0, 0, 0, 0, false, -1)), results);
    }

    @Test void courseLegsAreNotReportedUntilTheCourseEnds() {
        FlightSchool school = school(COURSE, Side.WHITE, true);
        dash(school);
        assertEquals(1, school.getCourseLeg());
        assertFalse(school.isFinished());
        assertTrue(results.isEmpty());
    }

    @Test void thePawnLessonReportsItsCompletion() {
        FlightSchool school = new FlightSchool(time::get, new FlightBests(null));
        school.setListener(recorder);
        GameSession game = school.getSession();
        over(game.getWhite(), Square.E2);
        school.update(0);
        press(school, Keys.E);
        over(game.getWhite(), Square.E4);
        press(school, Keys.E);
        over(game.getBlack(), Square.D7);
        school.update(0);
        press(school, Keys.ENTER);
        over(game.getBlack(), Square.D6);
        press(school, Keys.ENTER);
        school.update(1);
        assertTrue(school.isComplete());
        assertEquals(List.of(new FlightSchool.Result(DELIVERIES, Side.WHITE, false, true, 0, 0, 0, 0, false, -1)), results);
    }

    private static void over(Birb bird, Square square) {
        bird.restore(new Birb.Motion(square.getFile().ordinal() * 100 + 25, (7 - square.getRank().ordinal()) * 100 + 25, 0, 0));
    }

    @Test void theProgressNoteJoinsOnlyFinishedScoredSummaries() {
        FlightSchool school = school(DASH, Side.WHITE, true);
        String practice = school.scoreSummary();
        school.setListener(new FlightSchool.Listener() {
            @Override public void finished(FlightSchool.Result result) { }
            @Override public String note(FlightSchool.Drill drill, Side side) { return "MEDAL " + drill + " " + side; }
        });
        assertFalse(school.scoreSummary().contains("MEDAL"));
        dash(school);
        assertTrue(school.scoreSummary().endsWith("\nMEDAL DASH WHITE"), school.scoreSummary());
        school.setListener(null);
        assertFalse(school.scoreSummary().contains("MEDAL"));
        press(school, Keys.T);
        assertEquals(practice.isEmpty(), school.scoreSummary().isEmpty());
        assertFalse(school.scoreSummary().contains("MEDAL"));
    }
}
