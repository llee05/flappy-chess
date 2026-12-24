package com.example.flappychess.model;

/**
 * Device-local achievements, stored by name. Names are permanent: add new constants, never rename
 * or remove one. Each unlocks at most one cosmetic {@link BirdSkin}.
 */
public enum Achievement {
    /** Complete the two-bird pawn lesson. */
    FIRST_FLIGHT,
    /** Earn any Flight School medal. */
    FIRST_MEDAL,
    /** Earn a medal on the same drill with both White and Black gravity. */
    BOTH_GRAVITIES,
    /** Complete the scored combined course. */
    COURSE_GRADUATE,
    /** Complete the scored combined course without missed drops or avoidable bumps. */
    CLEAN_COURSE,
    /** Earn gold on all four single drills, in either gravity direction. */
    GOLD_SET,
    /** Finish an online match, with a friend or a random opponent. */
    ONLINE_MATCH;

    /** Returns the named achievement, or {@code null} for an unknown or missing name. */
    public static Achievement parse(String name) {
        if (name == null) return null;
        for (Achievement achievement : values()) if (achievement.name().equals(name)) return achievement;
        return null;
    }
}
