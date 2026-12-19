package dev.buildingmod.macro.inventory;

import dev.buildingmod.macro.api.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the player's balance from the scoreboard.
 * 1. If Settings.balanceScoreboardHint names an objective (by name or display name), the player's score in it.
 * 2. Otherwise the sidebar lines (team prefix + name + suffix, custom display text, and the score) are
 *    searched by {@link BalanceParser} for the hint or a money keyword.
 */
final class Balance {
    private Balance() {}

    /** NaN if it can't be read. */
    static double read(Minecraft mc) {
        if (mc.level == null || mc.player == null) return Double.NaN;
        Scoreboard sb = mc.level.getScoreboard();
        String hint = Settings.balanceScoreboardHint == null ? "" : Settings.balanceScoreboardHint.trim();

        if (!hint.isEmpty()) {
            for (Objective o : sb.getObjectives()) {
                if (o.getName().equalsIgnoreCase(hint)
                        || BalanceParser.strip(o.getDisplayName().getString()).trim().equalsIgnoreCase(hint)) {
                    ReadOnlyScoreInfo info = sb.getPlayerScoreInfo(mc.player, o);
                    if (info != null) return info.value();
                }
            }
        }
        return BalanceParser.parse(sidebarLines(sb), hint);
    }

    static List<String> sidebarLines(Scoreboard sb) {
        List<String> lines = new ArrayList<>();
        Objective side = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (side == null) return lines;
        lines.add(side.getDisplayName().getString());
        for (PlayerScoreEntry e : sb.listPlayerScores(side)) {
            if (e.isHidden()) continue;
            PlayerTeam team = sb.getPlayersTeam(e.owner());
            Component name = e.display() != null ? e.display() : PlayerTeam.formatNameForTeam(team, e.ownerName());
            String text = name.getString();
            lines.add(text);
            // the objective's own score can be the balance when the line is just a label ("Balance")
            lines.add(text + " " + e.value());
        }
        return lines;
    }

    static String describe(double v) {
        return Double.isNaN(v) ? "unknown" : String.format(Locale.ROOT, "%.2f", v);
    }
}
