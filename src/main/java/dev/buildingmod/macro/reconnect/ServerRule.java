package dev.buildingmod.macro.reconnect;

/** One server's lobby rule, saved in config/macrorecorder/reconnect.json. Plain fields for Gson. */
public final class ServerRule {
    public enum Detect {
        OFF("Off"), SCOREBOARD_TITLE("Scoreboard title"), TAB_HEADER("Tab list header"),
        CHAT_LINE("Chat line"), DIMENSION("World / dimension");

        public final String label;
        Detect(String label) { this.label = label; }

        public Detect next() { return values()[(ordinal() + 1) % values().length]; }
    }

    /** Server address as typed in the server list, e.g. "play.example.net". */
    public String address = "";
    public boolean enabled = true;
    public Detect detect = Detect.SCOREBOARD_TITLE;
    /** Regex (case-insensitive); if it is not a valid regex it is matched as plain text. */
    public String pattern = "lobby";
    /** Command that leaves the lobby, with or without the slash, e.g. "server survival". */
    public String rejoinCommand = "server survival";
    /** Wait this long in the lobby before sending the command (lobbies often ignore commands at first). */
    public int delaySeconds = 3;

    public ServerRule() {}

    public ServerRule(String address) { this.address = address; }

    void sanitize() {
        if (address == null) address = "";
        if (detect == null) detect = Detect.OFF;
        if (pattern == null) pattern = "";
        if (rejoinCommand == null) rejoinCommand = "";
        delaySeconds = Math.max(0, Math.min(60, delaySeconds));
    }
}
