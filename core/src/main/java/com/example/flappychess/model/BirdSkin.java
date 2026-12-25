package com.example.flappychess.model;

import java.util.Set;

/**
 * Cosmetic bird accessories. A skin is presentation only: it never changes physics, hitboxes,
 * input, timing or the side colors that identify each bird. Names are permanent.
 */
public enum BirdSkin {
    CLASSIC(null),
    SCARF(Achievement.FIRST_FLIGHT),
    GOGGLES(Achievement.FIRST_MEDAL),
    FEATHER(Achievement.BOTH_GRAVITIES),
    CAP(Achievement.COURSE_GRADUATE),
    LAUREL(Achievement.CLEAN_COURSE),
    CROWN(Achievement.GOLD_SET),
    BOWTIE(Achievement.ONLINE_MATCH);

    private final Achievement unlockedBy;

    BirdSkin(Achievement unlockedBy) { this.unlockedBy = unlockedBy; }

    /** The achievement that unlocks this skin, or {@code null} when it is always available. */
    public Achievement unlockedBy() { return unlockedBy; }
    public boolean isUnlocked(Set<Achievement> achievements) {
        return unlockedBy == null || achievements.contains(unlockedBy);
    }
    /** Content key in the {@code progress} namespace for the skin's display name. */
    public String nameKey() { return "skin." + name() + ".name"; }

    /** Returns the named skin, or {@code null} for an unknown or missing name. */
    public static BirdSkin parse(String name) {
        if (name == null) return null;
        for (BirdSkin skin : values()) if (skin.name().equals(name)) return skin;
        return null;
    }
}
