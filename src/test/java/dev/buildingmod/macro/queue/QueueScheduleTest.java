package dev.buildingmod.macro.queue;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static dev.buildingmod.macro.queue.QueueSchedule.Event.*;
import static org.junit.jupiter.api.Assertions.*;

class QueueScheduleTest {
    private static LocalDateTime at(int day, int h, int m) {
        return LocalDateTime.of(2026, 12, day, h, m);
    }

    @Test
    void laterTodayOrTomorrow() {
        QueueSchedule s = new QueueSchedule();
        s.set(LocalTime.of(21, 0), false, at(13, 19, 40));
        assertEquals(at(13, 21, 0), s.next());
        s.set(LocalTime.of(21, 0), false, at(13, 22, 0));
        assertEquals(at(14, 21, 0), s.next());
        s.set(LocalTime.of(21, 0), false, at(13, 21, 0)); // exactly now -> tomorrow, never instantly
        assertEquals(at(14, 21, 0), s.next());
    }

    @Test
    void onceWarnsStartsThenTurnsOff() {
        QueueSchedule s = new QueueSchedule();
        s.set(LocalTime.of(21, 0), false, at(13, 19, 0));
        assertEquals(NONE, s.check(at(13, 20, 0), false));
        assertEquals(WARN, s.check(at(13, 20, 59), false));
        assertEquals(NONE, s.check(at(13, 20, 59).plusSeconds(30), false)); // warns only once
        assertEquals(START, s.check(at(13, 21, 0), false));
        assertFalse(s.enabled());
        assertNull(s.next());
        assertEquals(NONE, s.check(at(13, 21, 1), false));
    }

    @Test
    void waitsWhileBusyThenStartsWithinLateWindow() {
        QueueSchedule s = new QueueSchedule();
        s.set(LocalTime.of(21, 0), false, at(13, 19, 0));
        assertEquals(WAIT, s.check(at(13, 21, 0), true));
        assertEquals(WAIT, s.check(at(13, 21, 20), true));
        assertEquals(START, s.check(at(13, 21, 25), false));
    }

    @Test
    void tooLateIsMissedNotASurprise() {
        QueueSchedule s = new QueueSchedule();
        s.set(LocalTime.of(21, 0), false, at(13, 19, 0));
        assertEquals(MISSED, s.check(at(13, 21, 31), false));
        assertFalse(s.enabled());
    }

    @Test
    void dailyMovesToTomorrowAndSkipsClosedDays() {
        QueueSchedule s = new QueueSchedule();
        s.set(LocalTime.of(7, 30), true, at(13, 6, 0));
        assertEquals(START, s.check(at(13, 7, 30), false));
        assertTrue(s.enabled());
        assertEquals(at(14, 7, 30), s.next());
        // Game closed for days: one MISSED, then the next future day.
        assertEquals(MISSED, s.check(at(17, 12, 0), false));
        assertEquals(at(18, 7, 30), s.next());
    }

    @Test
    void saveAndLoad() {
        QueueSchedule s = new QueueSchedule();
        s.set(LocalTime.of(21, 5), true, at(13, 19, 0));
        QueueSchedule back = QueueSchedule.decode(s.encode());
        assertTrue(back.enabled());
        assertTrue(back.daily());
        assertEquals(LocalTime.of(21, 5), back.time());
        assertEquals(at(13, 21, 5), back.next());
        assertFalse(QueueSchedule.decode("garbage {").enabled());
        assertFalse(QueueSchedule.decode("{\"enabled\":true}").enabled()); // no time: never fires
    }

    @Test
    void wordsForTheScreen() {
        LocalDate today = LocalDate.of(2026, 12, 13);
        assertEquals("today at 21:00", QueueSchedule.when(at(13, 21, 0), today));
        assertEquals("tomorrow at 07:05", QueueSchedule.when(at(14, 7, 5), today));
        assertEquals("on 16/12 at 21:00", QueueSchedule.when(at(16, 21, 0), today));
        assertEquals("1 min", QueueSchedule.in(Duration.ofSeconds(5)));
        assertEquals("1 h 23 min", QueueSchedule.in(Duration.ofMinutes(83)));
        assertEquals("4:05", QueueSchedule.countdown(Duration.ofSeconds(245)));
        assertEquals("1:23", QueueSchedule.countdown(Duration.ofMinutes(83)));
    }
}
