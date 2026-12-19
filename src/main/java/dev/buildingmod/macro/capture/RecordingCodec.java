package dev.buildingmod.macro.capture;

import dev.buildingmod.macro.api.Frame;
import dev.buildingmod.macro.api.Recording;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/**
 * Plain-text file format for {@link Recording}s.
 *
 * <pre>
 * macrorecorder 2
 * name my macro
 * created 1765581600000
 * start 12.5 64.0 -3.5
 * keys key.forward key.back ...
 * frames 1234
 * yaw pitch slot downHex clicks [xRepeat]
 * </pre>
 *
 * One line per tick; {@code downHex} is a bit set of held keys (bit i = keys[i]) in hex, {@code clicks}
 * is "-" when no key was pressed, else comma-separated counts. Identical consecutive ticks are merged
 * with a trailing {@code xN}. Also reads the v1 format written by the first prototype.
 *
 * Full-detail tokens (optional, after {@code xN}; older mod versions ignore them, so files stay
 * readable both ways and the header stays "macrorecorder 2"):
 * <pre>
 * P12.5,64,-3.25        player position at the tick start (4 decimals)
 * F9                    Frame.flags (decimal bits)
 * L0.25:91.5:10;0.5:93:10.25   sub-tick camera samples t:yaw:pitch (3 decimals)
 * </pre>
 * Unknown tokens are ignored (room for later fields).
 */
public final class RecordingCodec {
    public static final String MAGIC = "macrorecorder";
    public static final int VERSION = 2;

    /** Key order of the v1 prototype (MacroRecorderClient#trackedKeys at commit 4028a49). */
    static final List<String> V1_KEYS = List.of(
            "key.forward", "key.back", "key.left", "key.right", "key.jump", "key.sneak", "key.sprint",
            "key.attack", "key.use", "key.pickItem", "key.drop", "key.swapOffhand",
            "key.hotbar.1", "key.hotbar.2", "key.hotbar.3", "key.hotbar.4", "key.hotbar.5",
            "key.hotbar.6", "key.hotbar.7", "key.hotbar.8", "key.hotbar.9");

    private RecordingCodec() {}

    public static void write(Recording r, Writer out) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append(MAGIC).append(' ').append(VERSION).append('\n');
        sb.append("name ").append(r.name().replace('\n', ' ').replace('\r', ' ')).append('\n');
        sb.append("created ").append(r.createdAtMillis()).append('\n');
        sb.append("start ").append(r.startX()).append(' ').append(r.startY()).append(' ').append(r.startZ()).append('\n');
        sb.append("keys");
        for (String k : r.keyIds()) {
            if (k.isEmpty() || k.chars().anyMatch(Character::isWhitespace)) {
                throw new IllegalArgumentException("bad key id: '" + k + "'");
            }
            sb.append(' ').append(k);
        }
        sb.append('\n');
        sb.append("frames ").append(r.ticks()).append('\n');

        List<Frame> frames = r.frames();
        int i = 0;
        while (i < frames.size()) {
            Frame f = frames.get(i);
            if (f.down().length != r.keyIds().size() || f.clicks().length != r.keyIds().size()) {
                throw new IllegalArgumentException("frame " + i + " does not match " + r.keyIds().size() + " keys");
            }
            int run = 1;
            while (i + run < frames.size() && sameFrame(frames.get(i + run), f)) run++;
            sb.append(f.yaw()).append(' ').append(f.pitch()).append(' ').append(f.hotbarSlot()).append(' ');
            sb.append(downToHex(f.down())).append(' ').append(clicksToString(f.clicks()));
            if (run > 1) sb.append(" x").append(run);
            appendDetail(sb, f);
            sb.append('\n');
            i += run;
            if (sb.length() > 1 << 16) {
                out.write(sb.toString());
                sb.setLength(0);
            }
        }
        out.write(sb.toString());
        out.flush();
    }

    /** Reads a v1 or v2 file. {@code fallbackName} is used when the file has no name (v1). */
    public static Recording read(Reader in, String fallbackName) throws IOException {
        BufferedReader br = in instanceof BufferedReader b ? b : new BufferedReader(in);
        String first = br.readLine();
        if (first == null) throw new IOException("empty file");
        first = first.strip();
        if (first.equals(MAGIC + " v1")) return readV1(br, fallbackName);
        if (!first.equals(MAGIC + " " + VERSION)) throw new IOException("not a macro recording (header '" + first + "')");

        String name = fallbackName;
        long created = 0;
        double sx = 0, sy = 0, sz = 0;
        List<String> keys = null;
        int expected = -1;
        String line;
        // header
        try {
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                int sp = line.indexOf(' ');
                String tag = sp < 0 ? line : line.substring(0, sp);
                String rest = sp < 0 ? "" : line.substring(sp + 1);
                switch (tag) {
                    case "name" -> name = rest.isBlank() ? fallbackName : rest.strip();
                    case "created" -> created = Long.parseLong(rest.strip());
                    case "start" -> {
                        String[] p = rest.strip().split(" +");
                        if (p.length != 3) throw new IOException("bad start line: " + line);
                        sx = Double.parseDouble(p[0]);
                        sy = Double.parseDouble(p[1]);
                        sz = Double.parseDouble(p[2]);
                    }
                    case "keys" -> keys = rest.isBlank() ? List.of() : Arrays.asList(rest.strip().split(" +"));
                    case "frames" -> expected = Integer.parseInt(rest.strip());
                    default -> { /* unknown header field: ignore for forward compatibility */ }
                }
                if (tag.equals("frames")) break;
            }
        } catch (NumberFormatException e) {
            throw new IOException("bad header: " + e.getMessage(), e);
        }
        if (keys == null || expected < 0) throw new IOException("missing keys/frames header");

        List<Frame> frames = new ArrayList<>(Math.min(expected, 1 << 16));
        int lineNo = 0;
        while ((line = br.readLine()) != null) {
            lineNo++;
            if (line.isBlank()) continue;
            String[] t = line.strip().split(" +");
            if (t.length < 5) throw new IOException("frame line " + lineNo + ": expected 5 fields, got " + t.length);
            try {
                float yaw = Float.parseFloat(t[0]);
                float pitch = Float.parseFloat(t[1]);
                int slot = Integer.parseInt(t[2]);
                boolean[] down = hexToDown(t[3], keys.size());
                int[] clicks = parseClicks(t[4], keys.size());
                int run = 1;
                float[] look = null;
                double[] pos = null;
                int flags = Frame.UNKNOWN;
                for (int k = 5; k < t.length; k++) {
                    String tok = t[k];
                    if (tok.isEmpty()) continue;
                    switch (tok.charAt(0)) {
                        case 'x' -> run = Integer.parseInt(tok.substring(1));
                        case 'P' -> pos = parsePos(tok.substring(1));
                        case 'F' -> flags = Integer.parseInt(tok.substring(1));
                        case 'L' -> look = parseLook(tok.substring(1));
                        default -> { /* later field: ignore */ }
                    }
                }
                if (run < 1 || frames.size() + run > expected) {
                    throw new IOException("frame line " + lineNo + ": bad repeat or more frames than declared");
                }
                Frame f = new Frame(yaw, pitch, slot, down, clicks, look, pos, flags);
                for (int k = 0; k < run; k++) frames.add(f);
            } catch (NumberFormatException e) {
                throw new IOException("frame line " + lineNo + ": " + e.getMessage(), e);
            }
        }
        if (frames.size() != expected) {
            throw new IOException("expected " + expected + " frames, found " + frames.size() + " (file truncated?)");
        }
        return new Recording(name, created, List.copyOf(keys), List.copyOf(frames), sx, sy, sz);
    }

    private static Recording readV1(BufferedReader br, String name) throws IOException {
        List<Frame> frames = new ArrayList<>();
        int n = V1_KEYS.size();
        String line;
        while ((line = br.readLine()) != null) {
            String[] t = line.strip().split(" +");
            if (t.length < 2) continue;
            boolean[] down = new boolean[n];
            int[] clicks = new int[n];
            try {
                for (int i = 0; i < n && 3 + 2 * i < t.length; i++) {
                    down[i] = t[2 + 2 * i].equals("1");
                    clicks[i] = Integer.parseInt(t[3 + 2 * i]);
                }
                frames.add(new Frame(Float.parseFloat(t[0]), Float.parseFloat(t[1]), -1, down, clicks));
            } catch (NumberFormatException e) {
                throw new IOException("v1 line: " + e.getMessage(), e);
            }
        }
        return new Recording(name, 0, V1_KEYS, List.copyOf(frames), 0, 0, 0);
    }

    /** Value equality of two frames (the record's own equals compares arrays by reference). */
    public static boolean sameFrame(Frame a, Frame b) {
        return Float.compare(a.yaw(), b.yaw()) == 0 && Float.compare(a.pitch(), b.pitch()) == 0
                && a.hotbarSlot() == b.hotbarSlot()
                && Arrays.equals(a.down(), b.down()) && Arrays.equals(a.clicks(), b.clicks())
                && a.flags() == b.flags()
                && sameNumbers(a.lookCount() == 0 ? null : a.look(), b.lookCount() == 0 ? null : b.look())
                && samePos(a, b);
    }

    private static boolean sameNumbers(float[] a, float[] b) {
        return a == null ? b == null : Arrays.equals(a, b);
    }

    /** Positions equal as written to the file (4 decimals), so standing still still merges into xN. */
    private static boolean samePos(Frame a, Frame b) {
        if (a.hasPos() != b.hasPos()) return false;
        if (!a.hasPos()) return true;
        for (int i = 0; i < 3; i++) {
            if (Math.round(a.pos()[i] * 1e4) != Math.round(b.pos()[i] * 1e4)) return false;
        }
        return true;
    }

    // ---- full-detail tokens ----

    static void appendDetail(StringBuilder sb, Frame f) {
        if (f.hasPos()) {
            sb.append(" P").append(num(f.pos()[0], 4)).append(',').append(num(f.pos()[1], 4))
                    .append(',').append(num(f.pos()[2], 4));
        }
        if (f.hasFlags()) sb.append(" F").append(f.flags());
        int n = f.lookCount();
        if (n > 0) {
            sb.append(" L");
            float[] l = f.look();
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append(';');
                sb.append(num(l[3 * i], 3)).append(':').append(num(l[3 * i + 1], 3)).append(':').append(num(l[3 * i + 2], 3));
            }
        }
    }

    static double[] parsePos(String s) {
        String[] p = s.split(",");
        if (p.length != 3) throw new NumberFormatException("bad position '" + s + "'");
        return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2])};
    }

    /** Camera samples; samples whose time does not rise inside (0,1) are dropped (never fails the file). */
    static float[] parseLook(String s) {
        if (s.isEmpty()) return null;
        String[] samples = s.split(";");
        float[] out = new float[samples.length * 3];
        int m = 0;
        float prevT = 0f;
        for (String sample : samples) {
            String[] v = sample.split(":");
            if (v.length != 3) throw new NumberFormatException("bad camera sample '" + sample + "'");
            float t = Float.parseFloat(v[0]);
            float y = Float.parseFloat(v[1]);
            float p = Float.parseFloat(v[2]);
            if (!(t > prevT) || t >= 1f || !Float.isFinite(y) || !Float.isFinite(p)) continue;
            prevT = t;
            out[m++] = t;
            out[m++] = y;
            out[m++] = p;
        }
        if (m == 0) return null;
        return m == out.length ? out : Arrays.copyOf(out, m);
    }

    /** Fixed-point number with at most {@code decimals} digits, trailing zeros dropped ("12.5", "-3", "0.001"). */
    static String num(double v, int decimals) {
        if (!Double.isFinite(v)) return Double.toString(v);
        long scale = 1;
        for (int i = 0; i < decimals; i++) scale *= 10;
        long r = Math.round(Math.abs(v) * scale);
        if (r == 0) return "0";
        StringBuilder sb = new StringBuilder();
        if (v < 0) sb.append('-');
        sb.append(r / scale);
        long frac = r % scale;
        if (frac != 0) {
            String fs = Long.toString(frac);
            sb.append('.');
            for (int i = fs.length(); i < decimals; i++) sb.append('0');
            int end = fs.length();
            while (end > 0 && fs.charAt(end - 1) == '0') end--;
            sb.append(fs, 0, end);
        }
        return sb.toString();
    }

    static String downToHex(boolean[] down) {
        BitSet bits = new BitSet(down.length);
        for (int i = 0; i < down.length; i++) if (down[i]) bits.set(i);
        if (bits.isEmpty()) return "0";
        // most significant nibble first
        StringBuilder sb = new StringBuilder();
        for (int nib = (bits.length() - 1) / 4; nib >= 0; nib--) {
            int v = 0;
            for (int b = 3; b >= 0; b--) v = (v << 1) | (bits.get(nib * 4 + b) ? 1 : 0);
            sb.append(Character.forDigit(v, 16));
        }
        return sb.toString();
    }

    static boolean[] hexToDown(String hex, int n) {
        boolean[] down = new boolean[n];
        int len = hex.length();
        for (int c = 0; c < len; c++) {
            int v = Character.digit(hex.charAt(len - 1 - c), 16);
            if (v < 0) throw new NumberFormatException("bad hex '" + hex + "'");
            for (int b = 0; b < 4; b++) {
                int idx = c * 4 + b;
                if ((v >> b & 1) != 0) {
                    if (idx >= n) throw new NumberFormatException("key bit " + idx + " out of range");
                    down[idx] = true;
                }
            }
        }
        return down;
    }

    static String clicksToString(int[] clicks) {
        boolean any = false;
        for (int c : clicks) if (c != 0) { any = true; break; }
        if (!any) return "-";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < clicks.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(clicks[i]);
        }
        return sb.toString();
    }

    static int[] parseClicks(String s, int n) {
        int[] clicks = new int[n];
        if (s.equals("-")) return clicks;
        String[] p = s.split(",");
        if (p.length != n) throw new NumberFormatException("expected " + n + " click counts, got " + p.length);
        for (int i = 0; i < n; i++) clicks[i] = Integer.parseInt(p[i]);
        return clicks;
    }
}
