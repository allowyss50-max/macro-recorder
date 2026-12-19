package dev.buildingmod.macro.homes;

/**
 * One recorded input of a home teleport, in the order Alex did it.
 * kind COMMAND: {@code command} without the leading slash (e.g. "homes" or "home base").
 * kind GUI_CLICK: a click in an open screen. {@code slot} is the menu slot id (-1 if the click was not
 * on a slot), {@code mouseX/mouseY} the click position as a fraction of the window (0..1), and
 * {@code mousePath} the cursor path before the click as x,y,x,y... fractions, one pair per tick.
 * delayTicks = ticks since the previous step (or since recording started).
 */
public record TeleportStep(String kind, String command, String title, int slot, int button, String clickType,
                           String expectedItemId, double mouseX, double mouseY, double[] mousePath,
                           int delayTicks) {
    public static final String COMMAND = "COMMAND";
    public static final String GUI_CLICK = "GUI_CLICK";

    public static TeleportStep command(String command, int delayTicks) {
        return new TeleportStep(COMMAND, command, "", -1, 0, "", "", 0, 0, new double[0], delayTicks);
    }

    public static TeleportStep guiClick(String title, int slot, int button, String clickType, String expectedItemId,
                                        double mouseX, double mouseY, double[] mousePath, int delayTicks) {
        return new TeleportStep(GUI_CLICK, "", title, slot, button, clickType, expectedItemId, mouseX, mouseY,
                mousePath, delayTicks);
    }

    public boolean isCommand() { return COMMAND.equals(kind); }
}
