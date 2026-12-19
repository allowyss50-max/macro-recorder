package dev.buildingmod.macro.preview;

/** What the preview shows and which segment the wand edits. Client thread only. */
final class PreviewState {
    /** Preview on/off (toggle key). */
    static boolean visible = true;
    /** Index into the program's segment list that the wand edits. */
    private static int selected;

    private PreviewState() {}

    static int selectedSegment(int count) {
        if (count <= 0) return 0;
        if (selected >= count || selected < 0) selected = 0;
        return selected;
    }

    static void select(int index) {
        selected = Math.max(0, index);
    }
}
