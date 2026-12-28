package com.example.flappychess.controller;

import com.badlogic.gdx.Input.Keys;
import com.example.flappychess.model.Achievement;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.Medal;
import com.github.bhlangonijr.chesslib.Side;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static com.example.flappychess.controller.FlightSchool.Drill.*;
import static org.junit.jupiter.api.Assertions.*;

/** Medal, achievement and result-note rules, evaluated after each finished Flight School attempt. */
class ProgressRulesTest {
    /** Records every save so tests can prove when nothing is written. */
    private static final class Storage implements ProgressStorage {
        String record;
        final List<String> saves = new ArrayList<>();
        Storage(String record) { this.record = record; }
        @Override public String load() { return record; }
        @Override public void save(String record) { saves.add(record); this.record = record; }
    }

    private final FlightBests bests = new FlightBests(null);
    private final Storage storage = new Storage(null);
    private final AtomicLong time = new AtomicLong();

    private ProgressRules rules() { return new ProgressRules(new ProgressStore(storage, bests)); }

    private static FlightSchool.Result scored(FlightSchool.Drill drill, Side side, long millis, boolean completed,
            int missed, int bumps) {
        return new FlightSchool.Result(drill, side, true, completed, millis, 0, missed, bumps, false, millis);
    }
    private static FlightSchool.Result clean(FlightSchool.Drill drill, Side side, long millis) {
        return scored(drill, side, millis, true, 0, 0);
    }

    @Test void finishingThePawnLessonUnlocksTheScarfAndPracticeEarnsNoMedal() {
        ProgressRules rules = rules();
        rules.finished(new FlightSchool.Result(DELIVERIES, Side.WHITE, false, false, 0, 0, 0, 0, false, -1));
        assertTrue(storage.saves.isEmpty()); // Leaving the lesson unfinished records nothing.
        rules.finished(new FlightSchool.Result(DELIVERIES, Side.WHITE, false, true, 0, 0, 0, 0, false, -1));
        assertTrue(rules.store().has(Achievement.FIRST_FLIGHT));
        assertTrue(rules.store().isUnlocked(BirdSkin.SCARF));
        assertEquals("", rules.note(DELIVERIES, Side.WHITE));
        rules.finished(new FlightSchool.Result(DASH, Side.WHITE, false, true, 0, 0, 0, 0, false, -1));
        assertEquals(Medal.NONE, rules.store().medal(DASH, Side.WHITE));
        assertEquals("", rules.note(DASH, Side.WHITE));
        assertEquals(List.of(Achievement.FIRST_FLIGHT), rules.unlockedThisVisit());
    }

    @ParameterizedTest @EnumSource(Side.class)
    void medalsFollowTheTargetsAndGoldNeedsACleanRun(Side side) {
        ProgressRules rules = rules();
        rules.finished(scored(WEIGHT, side, FlightTargets.goldMillis(WEIGHT), true, 1, 0));
        assertEquals(Medal.SILVER, rules.store().medal(WEIGHT, side)); // Fast, but a missed drop.
        rules.finished(scored(WEIGHT, side, FlightTargets.goldMillis(WEIGHT), true, 0, 1));
        assertEquals(Medal.SILVER, rules.store().medal(WEIGHT, side)); // Fast, but an avoidable bump.
        rules.finished(clean(WEIGHT, side, FlightTargets.goldMillis(WEIGHT) + 1));
        assertEquals(Medal.SILVER, rules.store().medal(WEIGHT, side));
        rules.finished(clean(WEIGHT, side, FlightTargets.goldMillis(WEIGHT)));
        assertEquals(Medal.GOLD, rules.store().medal(WEIGHT, side));
        assertEquals(Medal.NONE, rules.store().medal(WEIGHT, side.flip()));
    }

    @Test void failedRunsAndSlowRunsNeverLowerAMedal() {
        ProgressRules rules = rules();
        rules.finished(clean(DEFEND, Side.BLACK, 1));
        assertEquals(Medal.GOLD, rules.store().medal(DEFEND, Side.BLACK));
        int saves = storage.saves.size();
        rules.finished(clean(DEFEND, Side.BLACK, FlightTargets.silverMillis(DEFEND) + 5_000));
        rules.finished(scored(DEFEND, Side.BLACK, 400, false, 0, 1));
        assertEquals(Medal.GOLD, rules.store().medal(DEFEND, Side.BLACK));
        assertEquals(Medal.GOLD, new ProgressStore(storage, bests).medal(DEFEND, Side.BLACK));
        assertEquals(saves, storage.saves.size()); // Nothing better to save.
    }

    @Test void theCourseUnlocksGraduateAndOnlyACleanCourseUnlocksTheLaurel() {
        ProgressRules rules = rules();
        rules.finished(scored(COURSE, Side.WHITE, 60_000, false, 0, 0));
        assertFalse(rules.store().has(Achievement.COURSE_GRADUATE)); // A failed course is not a graduation.
        rules.finished(scored(COURSE, Side.WHITE, 60_000, true, 2, 0));
        assertTrue(rules.store().has(Achievement.COURSE_GRADUATE));
        assertFalse(rules.store().has(Achievement.CLEAN_COURSE));
        assertEquals(BirdSkin.CAP, rules.resolveSkin("CAP"));
        assertEquals(BirdSkin.CLASSIC, rules.resolveSkin("LAUREL"));
        rules.finished(clean(COURSE, Side.BLACK, 60_000));
        assertTrue(rules.store().has(Achievement.CLEAN_COURSE));
        assertEquals(BirdSkin.LAUREL, rules.resolveSkin("LAUREL"));
        // A clean single drill is not the course.
        ProgressRules other = new ProgressRules(new ProgressStore(new Storage(null), new FlightBests(null)));
        other.finished(clean(DASH, Side.WHITE, 1));
        assertFalse(other.store().has(Achievement.CLEAN_COURSE));
    }

    @Test void medalAchievementsCountBothGravitiesAndTheFourSingleDrills() {
        ProgressRules rules = rules();
        rules.finished(clean(DASH, Side.WHITE, FlightTargets.silverMillis(DASH) + 1));
        assertEquals(EnumSet.of(Achievement.FIRST_MEDAL), rules.store().achievements());
        rules.finished(clean(RECOVERY, Side.BLACK, FlightTargets.silverMillis(RECOVERY) + 1));
        assertFalse(rules.store().has(Achievement.BOTH_GRAVITIES)); // Different drills do not count.
        rules.finished(clean(DASH, Side.BLACK, FlightTargets.silverMillis(DASH) + 1));
        assertTrue(rules.store().has(Achievement.BOTH_GRAVITIES));

        rules.finished(clean(COURSE, Side.WHITE, 1));
        rules.finished(clean(DASH, Side.BLACK, 1));
        rules.finished(clean(WEIGHT, Side.WHITE, 1));
        rules.finished(clean(RECOVERY, Side.WHITE, 1));
        assertFalse(rules.store().has(Achievement.GOLD_SET)); // Course gold does not replace Defend gold.
        rules.finished(clean(DEFEND, Side.BLACK, 1));
        assertTrue(rules.store().has(Achievement.GOLD_SET)); // Either gravity counts for each drill.
        assertEquals(BirdSkin.CROWN, rules.resolveSkin("CROWN"));
        assertTrue(storage.record.contains("\"GOLD_SET\""), storage.record);
    }

    @Test void anOnlineMatchUnlocksTheBowtieOnce() {
        ProgressRules rules = rules();
        assertEquals(BirdSkin.CLASSIC, rules.resolveSkin("BOWTIE"));
        assertTrue(rules.recordOnlineMatch());
        assertFalse(rules.recordOnlineMatch());
        assertEquals(1, storage.saves.size());
        assertEquals(BirdSkin.BOWTIE, rules.resolveSkin("BOWTIE"));
        assertEquals(BirdSkin.CLASSIC, rules.resolveSkin("RAINBOW"));
        assertEquals(BirdSkin.CLASSIC, rules.resolveSkin(null));
    }

    @Test void oldPersonalBestsShowTheirMedalsAndAchievementsWithoutWritingAnything() {
        bests.record(DASH, Side.WHITE, FlightTargets.silverMillis(DASH));
        bests.record(DASH, Side.BLACK, FlightTargets.silverMillis(DASH) + 1);
        ProgressRules rules = rules();
        assertEquals(Medal.SILVER, rules.store().medal(DASH, Side.WHITE));
        assertEquals(Medal.BRONZE, rules.store().medal(DASH, Side.BLACK));
        assertEquals(EnumSet.of(Achievement.FIRST_MEDAL, Achievement.BOTH_GRAVITIES), rules.store().earned());
        assertTrue(rules.store().achievements().isEmpty());
        assertEquals(BirdSkin.GOGGLES, rules.resolveSkin("GOGGLES"));
        assertEquals(BirdSkin.FEATHER, rules.resolveSkin("FEATHER"));
        assertTrue(storage.saves.isEmpty());

        // The first recorded result saves them, but they are not announced as new.
        rules.finished(clean(WEIGHT, Side.WHITE, FlightTargets.silverMillis(WEIGHT) + 1));
        assertEquals("{\"schema\":1,\"medals\":{\"WEIGHT.WHITE\":\"BRONZE\"},\"achievements\":[\"FIRST_MEDAL\",\"BOTH_GRAVITIES\"]}",
                storage.record);
        assertTrue(rules.unlockedThisVisit().isEmpty());
        assertFalse(rules.note(WEIGHT, Side.WHITE).contains("SKIN"), rules.note(WEIGHT, Side.WHITE));
        assertTrue(bests.get(DASH, Side.WHITE) > 0); // Personal bests are untouched.
    }

    @Test void legacyBestsStayReadOnlyThroughPracticeFailureAndTheUnscoredMovesLesson() {
        bests.record(DASH, Side.WHITE, 1800);
        storage.record = "{\"schema\":1,\"achievements\":[\"FIRST_FLIGHT\"]}";
        ProgressRules rules = rules();
        for (FlightSchool.Result result : List.of(
                new FlightSchool.Result(DELIVERIES, Side.WHITE, false, true, 0, 0, 0, 0, false, -1),
                new FlightSchool.Result(WEIGHT, Side.WHITE, false, true, 0, 0, 0, 0, false, -1),
                scored(COURSE, Side.BLACK, 900, false, 1, 0),
                new FlightSchool.Result(MOVES, Side.BLACK, false, true, 0, 0, 0, 0, false, -1))) {
            rules.finished(result);
            assertEquals(List.of(), storage.saves);
            assertEquals(BirdSkin.GOGGLES, rules.resolveSkin("GOGGLES"));
            assertEquals(1800, bests.get(DASH, Side.WHITE));
        }
        rules.finished(clean(WEIGHT, Side.BLACK, 2000));
        assertTrue(new ProgressStore(storage, bests).has(Achievement.FIRST_MEDAL));
        assertEquals(1800, bests.get(DASH, Side.WHITE));
    }

    @Test void aNewerRecordStillCountsForThisVisitButIsNeverOverwritten() {
        String newer = "{\"schema\":2,\"medals\":{},\"achievements\":[],\"trails\":true}";
        Storage storage = new Storage(newer);
        ProgressRules rules = new ProgressRules(new ProgressStore(storage, bests));
        rules.finished(clean(DASH, Side.WHITE, 1));
        assertEquals(Medal.GOLD, rules.store().medal(DASH, Side.WHITE));
        assertTrue(rules.store().has(Achievement.FIRST_MEDAL));
        assertTrue(storage.saves.isEmpty());
        assertEquals(newer, storage.record);
    }

    @Test void theNoteNamesTheMedalAndTheNextTargetInTwoShortLines() {
        ProgressRules rules = rules();
        rules.finished(clean(RECOVERY, Side.WHITE, FlightTargets.silverMillis(RECOVERY) + 1));
        assertEquals("NEW BRONZE MEDAL!\nNEW SKIN: GOGGLES", rules.note(RECOVERY, Side.WHITE));
        rules.finished(clean(RECOVERY, Side.WHITE, FlightTargets.silverMillis(RECOVERY) + 1));
        assertEquals("RUN MEDAL: BRONZE\nNEXT SILVER 7.00s", rules.note(RECOVERY, Side.WHITE));
        rules.finished(clean(RECOVERY, Side.WHITE, FlightTargets.silverMillis(RECOVERY)));
        assertEquals("NEW SILVER MEDAL!\nGOLD 4.00s CLEAN", rules.note(RECOVERY, Side.WHITE));
        rules.finished(scored(RECOVERY, Side.WHITE, 900, false, 1, 0));
        assertEquals("YOUR MEDAL: SILVER\nGOLD 4.00s CLEAN", rules.note(RECOVERY, Side.WHITE));
        rules.finished(clean(RECOVERY, Side.WHITE, 1234));
        assertEquals("NEW GOLD MEDAL!\nCHASE YOUR BEST", rules.note(RECOVERY, Side.WHITE));
        assertEquals("", rules.note(RECOVERY, Side.BLACK)); // Notes belong to the attempt just finished.
        assertEquals("", rules.note(DASH, Side.WHITE));
        rules.finished(scored(DEFEND, Side.BLACK, 900, false, 0, 1));
        assertEquals("FINISH FOR BRONZE\nNEXT SILVER 5.00s", rules.note(DEFEND, Side.BLACK));
        for (String line : (rules.note(DEFEND, Side.BLACK) + "\n" + rules.note(RECOVERY, Side.WHITE)).split("\n")) {
            assertTrue(line.length() <= 18, line);
        }
        rules.finished(clean(DEFEND, Side.WHITE, 1)); // No new achievement yet.
        rules.finished(clean(DEFEND, Side.BLACK, 1)); // Both gravities on Defend.
        assertEquals("NEW GOLD MEDAL!\nNEW SKIN: FEATHER", rules.note(DEFEND, Side.BLACK));
    }

    @Test void theNoteAppearsInTheFinishedScoredSummaryOfARealRun() {
        FlightSchool school = new FlightSchool(time::get, bests);
        ProgressRules rules = rules();
        school.setListener(rules);
        school.select(DASH);
        school.keyDown(Keys.T);
        school.keyUp(Keys.T);
        time.addAndGet(Duration.ofSeconds(1).toNanos()); // Slower than gold, within silver.
        school.keyDown(Keys.D);
        for (int i = 0; i < 42 && !school.isFinished(); i++) {
            if (i == 30) { school.keyDown(Keys.S); school.keyUp(Keys.S); }
            time.addAndGet(16_666_667);
            school.update(1f / 60);
        }
        school.keyUp(Keys.D);
        assertTrue(school.isComplete(), school.instruction());
        assertEquals(Medal.SILVER, rules.store().medal(DASH, Side.WHITE));
        assertTrue(school.scoreSummary().endsWith("\nNEW BEST!\nNEW SILVER MEDAL!\nNEW SKIN: GOGGLES"), school.scoreSummary());
        assertTrue(school.scoreSummary(true).endsWith("NEW SILVER MEDAL!\nNEW SKIN: GOGGLES"));
        school.retry();
        assertFalse(school.scoreSummary().contains("MEDAL"));
    }
}
