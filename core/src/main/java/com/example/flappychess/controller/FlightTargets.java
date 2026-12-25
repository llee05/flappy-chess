package com.example.flappychess.controller;

import com.example.flappychess.model.Medal;

/**
 * Medal targets for scored Flight School runs, the same for both gravity directions.
 * Calibrated against measured runs (see FlightTargetsCalibrationTest): gold is a tidy run with
 * quick reactions, two to three times as long as a frame-perfect run; silver is a comfortable clean
 * run with time to think between steps.
 */
public final class FlightTargets {
    private FlightTargets() { }

    public static boolean hasMedals(FlightSchool.Drill drill) {
        return switch (drill) {
            case DASH, WEIGHT, RECOVERY, DEFEND, COURSE -> true;
            default -> false;
        };
    }

    /** The four separate drills that make up the combined course and count toward the gold set. */
    public static boolean isSingleDrill(FlightSchool.Drill drill) { return hasMedals(drill) && drill != FlightSchool.Drill.COURSE; }

    public static long silverMillis(FlightSchool.Drill drill) {
        return switch (drill) {
            case DASH -> 2_500;
            case WEIGHT -> 10_000;
            case RECOVERY -> 7_000;
            case DEFEND -> 5_000;
            case COURSE -> 25_000;
            default -> throw new IllegalArgumentException("No medals for " + drill);
        };
    }

    public static long goldMillis(FlightSchool.Drill drill) {
        return switch (drill) {
            case DASH -> 1_500;
            case WEIGHT -> 6_000;
            case RECOVERY -> 4_000;
            case DEFEND -> 3_000;
            case COURSE -> 15_000;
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
