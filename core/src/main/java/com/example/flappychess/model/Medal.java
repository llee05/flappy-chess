package com.example.flappychess.model;

/** Flight School medal tiers, stored by name; ordered from none to best. */
public enum Medal {
    NONE, BRONZE, SILVER, GOLD;

    public boolean atLeast(Medal other) { return compareTo(other) >= 0; }
    public Medal max(Medal other) { return atLeast(other) ? this : other; }

    /** Returns the named medal, or {@code null} for an unknown or missing name. */
    public static Medal parse(String name) {
        if (name == null) return null;
        for (Medal medal : values()) if (medal.name().equals(name)) return medal;
        return null;
    }
}
