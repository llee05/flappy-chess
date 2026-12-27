package com.example.flappychess.controller;

import com.badlogic.gdx.Preferences;
import com.example.flappychess.model.Achievement;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.Medal;
import com.github.bhlangonijr.chesslib.Side;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static com.example.flappychess.controller.FlightSchool.Drill.*;
import static org.junit.jupiter.api.Assertions.*;

class ProgressStoreTest {
    /** Records every save so tests can prove when nothing is written. */
    private static final class Storage implements ProgressStorage {
        String record;
        RuntimeException loadFailure, saveFailure;
        final List<String> saves = new ArrayList<>();
        Storage(String record) { this.record = record; }
        @Override public String load() {
            if (loadFailure != null) throw loadFailure;
            return record;
        }
        @Override public void save(String record) {
            if (saveFailure != null) throw saveFailure;
            saves.add(record);
            this.record = record;
        }
    }

    private final FlightBests bests = new FlightBests(null);

    @Test void identifiersArePermanent() {
        // Stored by name: renaming or removing a constant would orphan saved progress.
        assertEquals(List.of("NONE", "BRONZE", "SILVER", "GOLD"), names(Medal.values()));
        assertEquals(List.of("FIRST_FLIGHT", "FIRST_MEDAL", "BOTH_GRAVITIES", "COURSE_GRADUATE", "CLEAN_COURSE",
                "GOLD_SET", "ONLINE_MATCH"), names(Achievement.values()));
        assertEquals(List.of("CLASSIC", "SCARF", "GOGGLES", "FEATHER", "CAP", "LAUREL", "CROWN", "BOWTIE"),
                names(BirdSkin.values()));
        // New unscored lessons are appended; the existing six stay first and unchanged.
        assertEquals(List.of("DELIVERIES", "DASH", "WEIGHT", "RECOVERY", "DEFEND", "COURSE"),
                names(FlightSchool.Drill.values()).subList(0, 6));
    }

    private static List<String> names(Enum<?>[] values) { return Arrays.stream(values).map(Enum::name).toList(); }

    @Test void everyAchievementUnlocksExactlyOneSkinAndClassicIsAlwaysAvailable() {
        Set<Achievement> unlocking = EnumSet.noneOf(Achievement.class);
        for (BirdSkin skin : BirdSkin.values()) {
            if (skin == BirdSkin.CLASSIC) assertNull(skin.unlockedBy());
            else assertTrue(unlocking.add(skin.unlockedBy()), skin.name());
        }
        assertEquals(EnumSet.allOf(Achievement.class), unlocking);
        assertTrue(BirdSkin.CLASSIC.isUnlocked(Set.of()));
        assertEquals("skin.CROWN.name", BirdSkin.CROWN.nameKey());
        assertNull(BirdSkin.parse("RAINBOW"));
    }

    @Test void reloadingEachIndividualAchievementEquipsOnlyItsMatchingSkin() {
        Map<Achievement, BirdSkin> rewards = Map.of(
                Achievement.FIRST_FLIGHT, BirdSkin.SCARF, Achievement.FIRST_MEDAL, BirdSkin.GOGGLES,
                Achievement.BOTH_GRAVITIES, BirdSkin.FEATHER, Achievement.COURSE_GRADUATE, BirdSkin.CAP,
                Achievement.CLEAN_COURSE, BirdSkin.LAUREL, Achievement.GOLD_SET, BirdSkin.CROWN,
                Achievement.ONLINE_MATCH, BirdSkin.BOWTIE);
        rewards.forEach((earned, reward) -> {
            Storage disk = new Storage(null);
            assertTrue(new ProgressStore(disk, bests).unlock(earned));
            ProgressStore reopened = new ProgressStore(disk, bests);
            for (BirdSkin choice : BirdSkin.values()) {
                assertEquals(choice == reward ? reward : BirdSkin.CLASSIC, reopened.resolveSkin(choice.name()));
            }
            assertEquals(1, disk.saves.size());
        });
    }

    @Test void allTenMedalAndBestSlotsSurviveAnUnrelatedUnlockAndReload() {
        Map<String, Object> legacy = new HashMap<>();
        List<FlightSchool.Drill> drills = List.of(DASH, WEIGHT, RECOVERY, DEFEND, COURSE);
        for (FlightSchool.Drill drill : drills) {
            legacy.put("flight-school.v1." + drill.name() + ".WHITE.millis", FlightTargets.silverMillis(drill) + 1);
            legacy.put("flight-school.v1." + drill.name() + ".BLACK.millis", FlightTargets.silverMillis(drill));
        }
        Map<String, Object> saved = new HashMap<>(legacy);
        Preferences prefs = preferences(saved);
        ProgressStore store = new ProgressStore(ProgressStorage.preferences(prefs), new FlightBests(prefs));
        for (FlightSchool.Drill drill : drills) {
            assertEquals(Medal.BRONZE, store.medal(drill, Side.WHITE));
            assertEquals(Medal.SILVER, store.medal(drill, Side.BLACK));
        }
        assertEquals(legacy, saved, "Reading legacy bests does not create a progress record");
        for (FlightSchool.Drill drill : drills) {
            store.recordMedal(drill, Side.WHITE, Medal.GOLD);
            store.recordMedal(drill, Side.BLACK, Medal.BRONZE);
        }
        store.unlock(Achievement.ONLINE_MATCH);
        Preferences reloaded = preferences(saved);
        FlightBests reloadedBests = new FlightBests(reloaded);
        ProgressStore reopened = new ProgressStore(ProgressStorage.preferences(reloaded), reloadedBests);
        for (FlightSchool.Drill drill : drills) {
            assertEquals(Medal.GOLD, reopened.medal(drill, Side.WHITE));
            assertEquals(Medal.SILVER, reopened.medal(drill, Side.BLACK));
            assertEquals(FlightTargets.silverMillis(drill) + 1, reloadedBests.get(drill, Side.WHITE));
            assertEquals(FlightTargets.silverMillis(drill), reloadedBests.get(drill, Side.BLACK));
        }
    }

    @Test void targetsCoverEveryScoredDrillAndGoldNeedsACleanFastRun() {
        for (FlightSchool.Drill drill : FlightSchool.Drill.values()) {
            assertEquals(Set.of(DASH, WEIGHT, RECOVERY, DEFEND, COURSE).contains(drill), FlightTargets.hasMedals(drill), drill.name());
            if (!FlightTargets.hasMedals(drill)) continue;
            long silver = FlightTargets.silverMillis(drill), gold = FlightTargets.goldMillis(drill);
            assertTrue(0 < gold && gold < silver, drill.name());
            assertEquals(Medal.GOLD, FlightTargets.medalFor(drill, gold, true));
            assertEquals(Medal.SILVER, FlightTargets.medalFor(drill, gold, false));
            assertEquals(Medal.SILVER, FlightTargets.medalFor(drill, silver, true));
            assertEquals(Medal.BRONZE, FlightTargets.medalFor(drill, silver + 1, true));
        }
        assertEquals(Medal.NONE, FlightTargets.medalFor(DELIVERIES, 1, true));
        assertEquals(Medal.NONE, FlightTargets.medalFor(DASH, -1, true));
        assertThrows(IllegalArgumentException.class, () -> FlightTargets.silverMillis(DELIVERIES));
    }

    @Test void existingPersonalBestsEarnMedalsWithoutWritingAnything() {
        bests.record(DASH, Side.WHITE, FlightTargets.silverMillis(DASH));
        bests.record(COURSE, Side.BLACK, FlightTargets.silverMillis(COURSE) + 1);
        bests.record(WEIGHT, Side.WHITE, 1); // Old records cannot prove a clean run.
        Storage storage = new Storage(null);
        ProgressStore store = new ProgressStore(storage, bests);
        assertEquals(Medal.SILVER, store.medal(DASH, Side.WHITE));
        assertEquals(Medal.BRONZE, store.medal(COURSE, Side.BLACK));
        assertEquals(Medal.SILVER, store.medal(WEIGHT, Side.WHITE));
        assertEquals(Medal.NONE, store.medal(DASH, Side.BLACK));
        assertEquals(Medal.NONE, store.medal(DELIVERIES, Side.WHITE));
        assertTrue(storage.saves.isEmpty());
        assertTrue(store.isPersistent());
    }

    @Test void medalsNeverDecreaseAndOnlyRisingMedalsAreSaved() {
        Storage storage = new Storage(null);
        ProgressStore store = new ProgressStore(storage, bests);
        assertTrue(store.recordMedal(DASH, Side.WHITE, Medal.SILVER));
        assertFalse(store.recordMedal(DASH, Side.WHITE, Medal.BRONZE));
        assertFalse(store.recordMedal(DASH, Side.WHITE, Medal.SILVER));
        assertEquals(1, storage.saves.size());
        assertTrue(store.recordMedal(DASH, Side.WHITE, Medal.GOLD));
        assertEquals(Medal.GOLD, store.medal(DASH, Side.WHITE));
        assertEquals(Medal.NONE, store.medal(DASH, Side.BLACK));
        assertFalse(store.recordMedal(DELIVERIES, Side.WHITE, Medal.GOLD));
        assertFalse(store.recordMedal(WEIGHT, Side.WHITE, Medal.NONE));
        assertEquals("{\"schema\":1,\"medals\":{\"DASH.WHITE\":\"GOLD\"},\"achievements\":[]}", storage.record);
        assertEquals(Medal.GOLD, new ProgressStore(storage, new FlightBests(null)).medal(DASH, Side.WHITE));
    }

    @Test void aMedalMatchingAnOldBestIsStoredButDoesNotCountAsNew() {
        bests.record(DEFEND, Side.BLACK, FlightTargets.silverMillis(DEFEND));
        Storage storage = new Storage(null);
        ProgressStore store = new ProgressStore(storage, bests);
        assertFalse(store.recordMedal(DEFEND, Side.BLACK, Medal.SILVER));
        assertEquals(1, storage.saves.size()); // Kept even if targets are recalibrated later.
        assertTrue(store.recordMedal(DEFEND, Side.BLACK, Medal.GOLD));
    }

    @Test void achievementsUnlockOnceAndUnlockTheirSkins() {
        Storage storage = new Storage(null);
        ProgressStore store = new ProgressStore(storage, bests);
        assertEquals(BirdSkin.CLASSIC, store.resolveSkin("SCARF"));
        assertEquals(BirdSkin.CLASSIC, store.resolveSkin("RAINBOW"));
        assertEquals(BirdSkin.CLASSIC, store.resolveSkin(null));
        assertTrue(store.unlock(Achievement.FIRST_FLIGHT));
        assertFalse(store.unlock(Achievement.FIRST_FLIGHT));
        assertTrue(store.unlock(Achievement.ONLINE_MATCH));
        assertEquals(2, storage.saves.size());
        assertEquals(EnumSet.of(Achievement.FIRST_FLIGHT, Achievement.ONLINE_MATCH), store.achievements());
        assertTrue(store.isUnlocked(BirdSkin.SCARF));
        assertFalse(store.isUnlocked(BirdSkin.CROWN));
        assertEquals(BirdSkin.SCARF, store.resolveSkin("SCARF"));
        assertEquals(BirdSkin.CLASSIC, store.resolveSkin("CROWN"));
        assertEquals("{\"schema\":1,\"medals\":{},\"achievements\":[\"FIRST_FLIGHT\",\"ONLINE_MATCH\"]}", storage.record);
        ProgressStore reloaded = new ProgressStore(storage, bests);
        assertTrue(reloaded.has(Achievement.ONLINE_MATCH));
        assertFalse(reloaded.has(Achievement.GOLD_SET));
    }

    @Test void unknownEntriesFromALaterBuildOfTheSameSchemaSurviveASave() {
        Storage storage = new Storage("{\"schema\":1,\"medals\":{\"DASH.WHITE\":\"PLATINUM\",\"SPIN.WHITE\":\"GOLD\"},"
                + "\"achievements\":[\"FUTURE_FEAT\"],\"stats\":{\"flaps\":12}}");
        ProgressStore store = new ProgressStore(storage, bests);
        assertEquals(Medal.NONE, store.medal(DASH, Side.WHITE));
        assertFalse(store.recordMedal(DASH, Side.WHITE, Medal.GOLD)); // An unknown tier is never overwritten.
        assertTrue(storage.saves.isEmpty());
        assertTrue(store.achievements().isEmpty());
        assertTrue(store.unlock(Achievement.FIRST_MEDAL));
        assertEquals("{\"schema\":1,\"medals\":{\"DASH.WHITE\":\"PLATINUM\",\"SPIN.WHITE\":\"GOLD\"},"
                + "\"achievements\":[\"FUTURE_FEAT\",\"FIRST_MEDAL\"],\"stats\":{\"flaps\":12}}", storage.record);
        assertTrue(store.unlock(Achievement.CLEAN_COURSE)); // Unknown fields survive repeated saves.
        assertTrue(storage.record.endsWith(",\"stats\":{\"flaps\":12}}"), storage.record);
    }

    @Test void aNewerSchemaIsReadButNeverOverwritten() {
        String newer = "{\"schema\":2,\"medals\":{\"WEIGHT.BLACK\":\"GOLD\"},\"achievements\":[\"FIRST_FLIGHT\"]}";
        Storage storage = new Storage(newer);
        ProgressStore store = new ProgressStore(storage, bests);
        assertTrue(store.isReadOnly());
        assertFalse(store.isPersistent());
        assertEquals(Medal.GOLD, store.medal(WEIGHT, Side.BLACK));
        assertTrue(store.has(Achievement.FIRST_FLIGHT));
        assertTrue(store.unlock(Achievement.FIRST_MEDAL)); // Still counts for this visit.
        assertTrue(store.recordMedal(DASH, Side.WHITE, Medal.BRONZE));
        assertTrue(store.has(Achievement.FIRST_MEDAL));
        assertTrue(storage.saves.isEmpty());
        assertEquals(newer, storage.record);
    }

    @Test void corruptRecordsCountAsEmptyAndAreReplacedOnTheNextWrite() {
        for (String corrupt : new String[] {"{not json", "[]", "\"text\"", "{}", "{\"schema\":\"1\"}", "{\"schema\":0}",
                "{\"schema\":1.5}", "{\"schema\":1,\"medals\":[],\"achievements\":{}}"}) {
            Storage storage = new Storage(corrupt);
            ProgressStore store = new ProgressStore(storage, bests);
            assertTrue(store.achievements().isEmpty(), corrupt);
            assertEquals(Medal.NONE, store.medal(DASH, Side.WHITE), corrupt);
            assertTrue(store.isPersistent(), corrupt);
            assertTrue(storage.saves.isEmpty(), corrupt);
            assertTrue(store.unlock(Achievement.FIRST_FLIGHT), corrupt);
            assertEquals("{\"schema\":1,\"medals\":{},\"achievements\":[\"FIRST_FLIGHT\"]}", storage.record, corrupt);
        }
    }

    @Test void unreadableStorageKeepsProgressForThisVisitOnly() {
        Storage storage = new Storage("{\"schema\":1,\"medals\":{},\"achievements\":[\"GOLD_SET\"]}");
        storage.loadFailure = new IllegalStateException("denied");
        ProgressStore store = new ProgressStore(storage, bests);
        assertFalse(store.isPersistent());
        assertTrue(store.unlock(Achievement.FIRST_FLIGHT));
        assertTrue(store.has(Achievement.FIRST_FLIGHT));
        assertTrue(storage.saves.isEmpty()); // The unreadable record is never replaced.
    }

    @Test void failedSavesKeepProgressInMemory() {
        Storage storage = new Storage(null);
        storage.saveFailure = new IllegalStateException("quota");
        ProgressStore store = new ProgressStore(storage, bests);
        assertTrue(store.unlock(Achievement.FIRST_FLIGHT));
        assertTrue(store.recordMedal(COURSE, Side.WHITE, Medal.SILVER));
        assertTrue(store.has(Achievement.FIRST_FLIGHT));
        assertEquals(Medal.SILVER, store.medal(COURSE, Side.WHITE));
    }

    private Preferences preferences(Map<String, Object> saved) {
        return (Preferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {Preferences.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "contains" -> saved.containsKey((String) args[0]);
                    case "getString" -> saved.get((String) args[0]);
                    case "getLong" -> saved.getOrDefault((String) args[0], args[1]);
                    case "putString" -> { saved.put((String) args[0], args[1]); yield proxy; }
                    case "flush" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test void desktopPreferencesKeepTheRecordBesideExistingKeys() {
        Map<String, Object> saved = new HashMap<>();
        saved.put("flight-school.v1.DASH.WHITE.millis", 900L);
        Preferences preferences = preferences(saved);
        ProgressStorage storage = ProgressStorage.preferences(preferences);
        assertNull(storage.load());
        ProgressStore store = new ProgressStore(storage, new FlightBests(preferences));
        assertEquals(Medal.SILVER, store.medal(DASH, Side.WHITE));
        assertTrue(store.unlock(Achievement.FIRST_FLIGHT));
        assertEquals("{\"schema\":1,\"medals\":{},\"achievements\":[\"FIRST_FLIGHT\"]}", saved.get(ProgressStorage.PREFERENCES_KEY));
        assertEquals(900L, saved.get("flight-school.v1.DASH.WHITE.millis"));
        assertEquals(2, saved.size());
        assertTrue(new ProgressStore(storage, new FlightBests(preferences)).has(Achievement.FIRST_FLIGHT));
    }

    @Test void memoryStorageIsTheFallbackWithoutAnApplication() {
        ProgressStorage memory = ProgressStorage.memory();
        assertNull(memory.load());
        memory.save("x");
        assertEquals("x", memory.load());
        assertNotNull(ProgressStorage.local());
        assertNotNull(ProgressStore.local());
    }

    @Test void savedMedalsImplyTheirAchievementsAndSkinsWithoutAWrite() {
        Storage storage = new Storage(null);
        bests.record(DASH, Side.BLACK, FlightTargets.silverMillis(DASH) + 1); // An old best: bronze.
        ProgressStore store = new ProgressStore(storage, bests);
        assertEquals(EnumSet.of(Achievement.FIRST_MEDAL), store.earned());
        assertTrue(store.isUnlocked(BirdSkin.GOGGLES));
        assertFalse(store.isUnlocked(BirdSkin.FEATHER));
        assertEquals(BirdSkin.GOGGLES, store.resolveSkin("GOGGLES"));
        assertEquals(BirdSkin.CLASSIC, store.resolveSkin("FEATHER"));
        assertTrue(store.achievements().isEmpty(), "Derived achievements are not stored by reading");

        store.recordMedal(DASH, Side.WHITE, Medal.BRONZE);
        assertTrue(store.earned().contains(Achievement.BOTH_GRAVITIES));
        assertFalse(store.earned().contains(Achievement.GOLD_SET));
        for (FlightSchool.Drill drill : List.of(DASH, WEIGHT, RECOVERY)) store.recordMedal(drill, Side.BLACK, Medal.GOLD);
        store.recordMedal(COURSE, Side.WHITE, Medal.GOLD);
        assertFalse(store.earned().contains(Achievement.GOLD_SET), "The course does not replace a single drill");
        store.recordMedal(DEFEND, Side.WHITE, Medal.GOLD);
        assertTrue(store.earned().contains(Achievement.GOLD_SET), "Gold on each single drill, either side, earns the gold set");
        assertTrue(new ProgressStore(new Storage(storage.record), bests).earned().contains(Achievement.GOLD_SET));
        assertTrue(storage.saves.stream().noneMatch(saved -> saved.contains("GOLD_SET")), "Earning by derivation writes nothing");
    }
}
