package dev.buildingmod.macro.queue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * X9: "start the queue at 21:00" (once, or every day). Pure java.time logic, no Minecraft, so it is
 * unit-tested. The tick in {@link ScheduleInit} asks {@link #check} once a second and acts on the answer.
 *
 * <p>{@code next} is the exact date + time of the next start. Rules:
 * <ul>
 *   <li>Set at 19:40 for 21:00 means today 21:00; set at 22:00 for 21:00 means tomorrow 21:00.</li>
 *   <li>At {@code next} (or up to {@link #LATE} after it, e.g. the game was still loading) it fires.
 *       If something is already running it waits for it to end, still within LATE.</li>
 *   <li>More than LATE after {@code next} (game closed, not in a world): MISSED, never a surprise
 *       start hours later. "Every day" then moves to tomorrow; "once" turns off.</li>
 *   <li>After firing: "every day" moves to tomorrow, "once" turns off.</li>
 * </ul>
 */
public final class QueueSchedule {
    /** How late a start may still happen. */
    public static final Duration LATE = Duration.ofMinutes(30);
    /** A chat warning this long before the start. */
    public static final Duration WARN = Duration.ofMinutes(1);

    private boolean enabled;
    private boolean daily;
    private LocalTime time = LocalTime.of(21, 0);
    private LocalDateTime next;
    private boolean warned;

    public enum Event { NONE, WARN, START, WAIT, MISSED }

    public boolean enabled() {
        return enabled;
    }

    public boolean daily() {
        return daily;
    }

    public LocalTime time() {
        return time;
    }

    /** Next start, or null when off. */
    public LocalDateTime next() {
        return enabled ? next : null;
    }

    /** Turn on for hour:minute (once or every day), counting from now. */
    public void set(LocalTime at, boolean everyDay, LocalDateTime now) {
        time = at.withSecond(0).withNano(0);
        daily = everyDay;
        enabled = true;
        warned = false;
        next = firstAfter(now, time);
    }

    public void off() {
        enabled = false;
        next = null;
        warned = false;
    }

    /** Today at t if that is still ahead of now, otherwise tomorrow at t. */
    static LocalDateTime firstAfter(LocalDateTime now, LocalTime t) {
        LocalDateTime today = LocalDateTime.of(now.toLocalDate(), t);
        return today.isAfter(now) ? today : today.plusDays(1);
    }

    /**
     * What to do now. busy = something is already running (we must not interrupt it).
     * START and MISSED already moved the schedule on (tomorrow, or off); call {@link #save} after them.
     */
    public Event check(LocalDateTime now, boolean busy) {
        if (!enabled || next == null) return Event.NONE;
        if (now.isBefore(next)) {
            if (!warned && !now.isBefore(next.minus(WARN))) {
                warned = true;
                return Event.WARN;
            }
            return Event.NONE;
        }
        if (now.isAfter(next.plus(LATE))) {
            advance(now);
            return Event.MISSED;
        }
        if (busy) return Event.WAIT;
        advance(now);
        return Event.START;
    }

    private void advance(LocalDateTime now) {
        warned = false;
        if (!daily) {
            off();
            return;
        }
        LocalDateTime n = next.plusDays(1);
        // Skip days the game was closed, so we never fire for an old day.
        while (!n.isAfter(now)) n = n.plusDays(1);
        next = n;
    }

    /** "today at 21:00", "tomorrow at 07:30", or "on 15/12 at 21:00". */
    public static String when(LocalDateTime at, LocalDate today) {
        String hm = String.format("%02d:%02d", at.getHour(), at.getMinute());
        LocalDate d = at.toLocalDate();
        if (d.equals(today)) return "today at " + hm;
        if (d.equals(today.plusDays(1))) return "tomorrow at " + hm;
        return String.format("on %02d/%02d at %s", d.getDayOfMonth(), d.getMonthValue(), hm);
    }

    /** 4980 s -> "1 h 23 min", 59 s -> "1 min" (rounded up so it never says "0 min"). */
    public static String in(Duration d) {
        long min = Math.max(1, (d.getSeconds() + 59) / 60);
        if (min < 60) return min + " min";
        return min / 60 + " h " + (min % 60) + " min";
    }

    /** "1:23" countdown for the status badge (hours:minutes, or m:ss under 10 minutes). */
    public static String countdown(Duration d) {
        long s = Math.max(0, d.getSeconds());
        if (s < 600) return s / 60 + ":" + String.format("%02d", s % 60);
        long min = (s + 59) / 60;
        return min / 60 + ":" + String.format("%02d", min % 60);
    }

    // ---- persistence (config/macrorecorder/queue_schedule.json) ----

    public String encode() {
        JsonObject o = new JsonObject();
        o.addProperty("format", 1);
        o.addProperty("enabled", enabled);
        o.addProperty("daily", daily);
        o.addProperty("time", time.toString());
        if (next != null) o.addProperty("next", next.toString());
        return o.toString();
    }

    public static QueueSchedule decode(String json) {
        QueueSchedule s = new QueueSchedule();
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            s.daily = o.has("daily") && o.get("daily").getAsBoolean();
            if (o.has("time")) s.time = LocalTime.parse(o.get("time").getAsString());
            if (o.has("next")) s.next = LocalDateTime.parse(o.get("next").getAsString());
            s.enabled = o.has("enabled") && o.get("enabled").getAsBoolean() && s.next != null;
        } catch (RuntimeException e) {
            s.enabled = false; // a broken file never starts anything
            s.next = null;
        }
        return s;
    }
}
