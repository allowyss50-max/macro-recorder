package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.action.CapturedEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

/**
 * Text format for the world events of a recording, stored next to it as {@code <name>.events}.
 * <pre>
 * macroevents 1
 * tick TAB type TAB x,y,z|- TAB face|- TAB slot TAB button TAB id TAB text
 * </pre>
 * Tabs, newlines and backslashes inside id/text are escaped. No game state needed (unit-tested).
 */
public final class EventCodec {
    public static final String HEADER = "macroevents 1";

    private EventCodec() {}

    public static void write(List<CapturedEvent> events, Writer out) throws IOException {
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        for (CapturedEvent e : events) {
            sb.append(e.tick()).append('\t').append(esc(e.type())).append('\t');
            BlockPos p = e.pos();
            sb.append(p == null ? "-" : p.getX() + "," + p.getY() + "," + p.getZ()).append('\t');
            sb.append(e.face() == null ? "-" : e.face().name()).append('\t');
            sb.append(e.slot()).append('\t').append(e.button()).append('\t');
            sb.append(esc(e.id())).append('\t').append(esc(e.text())).append('\n');
        }
        out.write(sb.toString());
        out.flush();
    }

    public static List<CapturedEvent> read(Reader in) throws IOException {
        BufferedReader br = in instanceof BufferedReader b ? b : new BufferedReader(in);
        String first = br.readLine();
        if (first == null || !first.strip().equals(HEADER)) throw new IOException("not an events file");
        List<CapturedEvent> out = new ArrayList<>();
        String line;
        int n = 1;
        while ((line = br.readLine()) != null) {
            n++;
            if (line.isEmpty()) continue;
            String[] t = line.split("\t", -1);
            if (t.length != 8) throw new IOException("events line " + n + ": expected 8 fields, got " + t.length);
            try {
                BlockPos pos = null;
                if (!t[2].equals("-")) {
                    String[] c = t[2].split(",");
                    if (c.length != 3) throw new IOException("events line " + n + ": bad position " + t[2]);
                    pos = new BlockPos(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]));
                }
                Direction face = t[3].equals("-") ? null : Direction.valueOf(t[3]);
                out.add(new CapturedEvent(Integer.parseInt(t[0]), unesc(t[1]), pos, face, unesc(t[6]), unesc(t[7]),
                        Integer.parseInt(t[4]), Integer.parseInt(t[5])));
            } catch (IllegalArgumentException e) { // includes NumberFormatException
                throw new IOException("events line " + n + ": " + e.getMessage(), e);
            }
        }
        return out;
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\t' -> sb.append("\\t");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    static String unesc(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char d = s.charAt(++i);
                sb.append(switch (d) {
                    case 't' -> '\t';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    default -> d;
                });
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
