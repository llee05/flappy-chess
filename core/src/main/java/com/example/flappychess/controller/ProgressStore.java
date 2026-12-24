package com.example.flappychess.controller;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonValue.ValueType;
import com.badlogic.gdx.utils.JsonWriter.OutputType;
import com.example.flappychess.model.Achievement;
import com.example.flappychess.model.BirdSkin;
import com.example.flappychess.model.Medal;
import com.github.bhlangonijr.chesslib.Side;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Device-local medals and achievements (schema 1). Personal bests stay in {@link FlightBests}; their
 * existing records count toward medals without being rewritten. Nothing is saved until progress is
 * recorded, records from newer versions are never overwritten, and unavailable storage never blocks play.
 */
public final class ProgressStore {
    public static final int SCHEMA = 1;

    private final ProgressStorage storage;
    private final FlightBests bests;
    private final Map<String, String> medals = new LinkedHashMap<>();
    private final Set<String> achievements = new LinkedHashSet<>();
    private final Map<String, JsonValue> unknown = new LinkedHashMap<>();
    private boolean persistent = true, readOnly;

    public static ProgressStore local() { return new ProgressStore(ProgressStorage.local(), FlightBests.local()); }

    ProgressStore(ProgressStorage storage, FlightBests bests) {
        this.storage = storage;
        this.bests = bests;
        String record;
        try {
            record = storage.load();
        } catch (RuntimeException unavailable) {
            persistent = false; // Never replace a record we could not read.
            return;
        }
        if (record != null) read(record);
    }

    private void read(String record) {
        try {
            JsonValue root = new JsonReader().parse(record);
            if (root == null || !root.isObject()) return;
            JsonValue schema = root.get("schema");
            if (schema == null || !schema.isNumber() || schema.asDouble() != Math.floor(schema.asDouble())
                    || schema.asDouble() < 1) return;
            readOnly = schema.asDouble() > SCHEMA;
            JsonValue storedMedals = root.get("medals");
            if (storedMedals != null && storedMedals.isObject()) {
                for (JsonValue medal = storedMedals.child; medal != null; medal = medal.next) {
                    if (medal.isString()) medals.put(medal.name, medal.asString());
                }
            }
            JsonValue storedAchievements = root.get("achievements");
            if (storedAchievements != null && storedAchievements.isArray()) {
                for (JsonValue achievement = storedAchievements.child; achievement != null; achievement = achievement.next) {
                    if (achievement.isString()) achievements.add(achievement.asString());
                }
            }
            for (JsonValue field = root.child; field != null; field = field.next) {
                if (!field.name.equals("schema") && !field.name.equals("medals") && !field.name.equals("achievements")) {
                    unknown.put(field.name, field);
                }
            }
        } catch (RuntimeException corrupt) {
            // A corrupt record counts as empty and is replaced by the next recorded progress.
            medals.clear();
            achievements.clear();
            unknown.clear();
            readOnly = false;
        }
    }

    private void save() {
        if (!persistent || readOnly) return;
        JsonValue root = new JsonValue(ValueType.object);
        root.addChild("schema", new JsonValue(SCHEMA));
        JsonValue savedMedals = new JsonValue(ValueType.object);
        for (Map.Entry<String, String> medal : medals.entrySet()) savedMedals.addChild(medal.getKey(), new JsonValue(medal.getValue()));
        root.addChild("medals", savedMedals);
        JsonValue savedAchievements = new JsonValue(ValueType.array);
        for (String achievement : achievements) savedAchievements.addChild(new JsonValue(achievement));
        root.addChild("achievements", savedAchievements);
        for (Map.Entry<String, JsonValue> field : unknown.entrySet()) root.addChild(field.getKey(), field.getValue());
        try {
            storage.save(root.toJson(OutputType.json));
        } catch (RuntimeException unavailable) { /* Keep this visit's progress in memory. */ }
    }

    static String medalKey(FlightSchool.Drill drill, Side side) { return drill.name() + "." + side.name(); }

    /** The best medal for this drill and gravity, counting existing personal-best records. */
    public Medal medal(FlightSchool.Drill drill, Side side) {
        Medal stored = Medal.parse(medals.get(medalKey(drill, side)));
        return (stored == null ? Medal.NONE : stored).max(fromBest(drill, side));
    }

    private Medal fromBest(FlightSchool.Drill drill, Side side) {
        if (!FlightTargets.hasMedals(drill)) return Medal.NONE;
        long best = bests.get(drill, side);
        if (best < 0) return Medal.NONE;
        // Existing records do not say whether the run was clean, so they never count as gold.
        return best <= FlightTargets.silverMillis(drill) ? Medal.SILVER : Medal.BRONZE;
    }

    /** Stores a medal if it beats the stored one; returns whether the medal shown went up. */
    public boolean recordMedal(FlightSchool.Drill drill, Side side, Medal medal) {
        if (medal == null || medal == Medal.NONE || !FlightTargets.hasMedals(drill)) return false;
        String key = medalKey(drill, side);
        String raw = medals.get(key);
        Medal stored = Medal.parse(raw);
        if (raw != null && stored == null) return false; // Keep a tier this version does not know.
        boolean raised = !medal(drill, side).atLeast(medal);
        if (stored == null || !stored.atLeast(medal)) {
            medals.put(key, medal.name());
            save();
        }
        return raised;
    }

    public boolean has(Achievement achievement) { return achievements.contains(achievement.name()); }

    /** Unlocks an achievement; returns whether it was new. */
    public boolean unlock(Achievement achievement) {
        if (!achievements.add(achievement.name())) return false;
        save();
        return true;
    }

    public Set<Achievement> achievements() {
        Set<Achievement> known = EnumSet.noneOf(Achievement.class);
        for (String name : achievements) {
            Achievement achievement = Achievement.parse(name);
            if (achievement != null) known.add(achievement);
        }
        return Collections.unmodifiableSet(known);
    }

    /**
     * Stored achievements plus those the medals shown already prove (first medal, both gravities, gold
     * set). Medals from existing personal bests count at once, without writing anything.
     */
    public Set<Achievement> earned() {
        Set<Achievement> earned = EnumSet.noneOf(Achievement.class);
        earned.addAll(achievements());
        boolean goldSet = true;
        for (FlightSchool.Drill drill : FlightSchool.Drill.values()) {
            if (!FlightTargets.hasMedals(drill)) continue;
            Medal white = medal(drill, Side.WHITE), black = medal(drill, Side.BLACK);
            if (white != Medal.NONE || black != Medal.NONE) earned.add(Achievement.FIRST_MEDAL);
            if (white != Medal.NONE && black != Medal.NONE) earned.add(Achievement.BOTH_GRAVITIES);
            if (FlightTargets.isSingleDrill(drill) && white != Medal.GOLD && black != Medal.GOLD) goldSet = false;
        }
        if (goldSet) earned.add(Achievement.GOLD_SET);
        return Collections.unmodifiableSet(earned);
    }

    public boolean isUnlocked(BirdSkin skin) { return skin.isUnlocked(earned()); }

    /** The requested skin when it exists and is unlocked; otherwise {@link BirdSkin#CLASSIC}. */
    public BirdSkin resolveSkin(String name) {
        BirdSkin skin = BirdSkin.parse(name);
        return skin != null && isUnlocked(skin) ? skin : BirdSkin.CLASSIC;
    }

    /** False when progress lasts only for this visit: storage was unreadable or the record is newer. */
    public boolean isPersistent() { return persistent && !readOnly; }
    public boolean isReadOnly() { return readOnly; }
}
