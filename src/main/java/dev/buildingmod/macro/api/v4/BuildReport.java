package dev.buildingmod.macro.api.v4;

/**
 * Result of the end-of-build check. checked = blocks compared, wrong = wrong or missing in the first
 * check, fixed = of those, how many the fix passes made right, stillWrong = wrong after the last pass,
 * notLoaded = too far away to check (chunk not loaded). firstWrong = "x y z" of one still-wrong block or "".
 */
public record BuildReport(int checked, int wrong, int fixed, int stillWrong, int notLoaded, String firstWrong) {
    public boolean allGood() {
        return stillWrong == 0;
    }
}
