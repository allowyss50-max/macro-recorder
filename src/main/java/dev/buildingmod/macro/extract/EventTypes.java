package dev.buildingmod.macro.extract;

/**
 * Values of {@code CapturedEvent.type} written by capture and read by the extractor.
 * Field use per type (unused fields are null / -1 / ""):
 * <ul>
 *   <li>PLACE: pos = placed block, face = clicked face, id = block id</li>
 *   <li>BREAK: pos, id = block id that was broken</li>
 *   <li>USE_BLOCK: pos = clicked block, face, id = item in hand ("" = empty hand)</li>
 *   <li>USE_ITEM: id = item used</li>
 *   <li>COMMAND: text = command without the leading slash</li>
 *   <li>GUI_CLICK: slot, button, id = item in the slot before the click, text = {@link #guiText}</li>
 *   <li>TELEPORT: pos = feet block after the jump, text = dimension id</li>
 *   <li>POSITION: pos = feet block (every 10 ticks), text = dimension id</li>
 * </ul>
 */
public final class EventTypes {
    private EventTypes() {}

    public static final String PLACE = "PLACE";
    public static final String BREAK = "BREAK";
    public static final String USE_BLOCK = "USE_BLOCK";
    public static final String USE_ITEM = "USE_ITEM";
    public static final String COMMAND = "COMMAND";
    public static final String GUI_CLICK = "GUI_CLICK";
    public static final String TELEPORT = "TELEPORT";
    public static final String POSITION = "POSITION";

    /** GUI_CLICK text: click type name, a space, then the screen title. */
    public static String guiText(String clickType, String title) {
        return clickType + " " + (title == null ? "" : title);
    }

    /** Click type from GUI_CLICK text. */
    public static String guiClickType(String text) {
        if (text == null || text.isEmpty()) return "PICKUP";
        int sp = text.indexOf(' ');
        return sp < 0 ? text : text.substring(0, sp);
    }

    /** Screen title from GUI_CLICK text. */
    public static String guiTitle(String text) {
        if (text == null) return "";
        int sp = text.indexOf(' ');
        return sp < 0 ? "" : text.substring(sp + 1);
    }
}
