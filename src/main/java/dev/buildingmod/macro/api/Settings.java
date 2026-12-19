package dev.buildingmod.macro.api;

/**
 * All user settings (W4 owns load/save to config/macrorecorder/settings.json and the screen).
 * Other modules only READ these fields. Add fields with defaults; never rename.
 */
public final class Settings {
    private Settings() {}

    public static int repetitions = 1;
    public static boolean showBaritoneVisuals = false;
    public static boolean autoEat = true;
    /** Eat when food level <= this (20 = full). 12 = 4 drumsticks missing, above the sprint cutoff (6). */
    public static int autoEatAtFood = 12;
    public static boolean autoFight = true;
    public static boolean disconnectBelowOneHeart = true;
    /** Max total spent on /shop, 0 = never buy. */
    public static double shopSpendLimit = 0;
    /** Scoreboard objective/line that shows the balance (W7 parses it). */
    public static String balanceScoreboardHint = "";
    public static int stuckTimeoutSeconds = 30;
    public static int minToolDurabilityPercent = 10;
    public static int homeMaxDistance = 100;

    // v3
    public static boolean autoCraft = false;
    public static boolean toolUpkeep = true;
    public static boolean autoReconnect = true;
    public static int reconnectDelaySeconds = 10;
    public static boolean coopEnabled = false;
    /** localhost port base for co-op discovery (instances use base..base+9). */
    public static int coopPortBase = 47800;

    /** Play a recording exactly as recorded (every tick: keys, camera, hotbar) instead of walking waypoints. */
    public static boolean timelineReplay = true;

    // v4
    /** Use the drills / instamine tools set up in "Special tools". */
    public static boolean useSpecialTools = true;
    /** Before a build: break everything in its box that is not already the right block. */
    public static boolean clearAreaFirst = false;
    /** After a build: compare every block with the plan. */
    public static boolean checkBuildAtEnd = true;
    /** After the check: fix wrong or missing blocks (up to 2 passes). */
    public static boolean autoFixBuild = true;
    /** After a crash or an unplanned stop: offer to continue the build where it stopped. */
    public static boolean offerResume = true;
}
