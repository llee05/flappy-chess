package com.example.flappychess.controller;

import com.example.flappychess.model.Medal;

/**
 * Medal targets for scored Flight School runs, the same for both gravity directions.
 * Provisional values: calibrate them against measured runs before release.
 */
public final class FlightTargets {
    private FlightTargets() { }

    public static boolean hasMedals(FlightSchool.Drill drill) {
        return switch (drill) {
            case DASH, WEIGHT, RECOVERY, DEFEND, COURSE -> true;
            default -> false;
        };
    }

    public static long silverMillis(FlightSchool.Drill drill) {
        return switch (drill) {
            case DASH -> 2_500;
            case WEIGHT -> 12_000;
            case RECOVERY -> 10_000;
            case DEFEND -> 8_000;
            case COURSE -> 32_000;
            default -> throw new IllegalArgumentException("No medals for " + drill);
        };
    }

    public static long goldMillis(FlightSchool.Drill drill) {
        return switch (drill) {
            case DASH -> 1_500;
            case WEIGHT -> 8_000;
            case RECOVERY -> 7_000;
            case DEFEND -> 5_000;
            case COURSE -> 22_000;
            default -> throw new IllegalArgumentException("No medals for " + drill);
        };
    }

    /** Bronze completes a scored run; silver beats its time; gold also needs a clean run. */
    public static Medal medalFor(FlightSchool.Drill drill, long millis, boolean clean) {
        if (!hasMedals(drill) || millis < 0) return Medal.NONE;
        if (clean && millis <= goldMillis(drill)) return Medal.GOLD;
        return millis <= silverMillis(drill) ? Medal.SILVER : Medal.BRONZE;
    }
}
