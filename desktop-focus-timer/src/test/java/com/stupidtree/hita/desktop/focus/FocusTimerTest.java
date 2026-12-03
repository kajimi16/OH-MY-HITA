package com.stupidtree.hita.desktop.focus;

import static com.stupidtree.hita.desktop.focus.FocusTimer.Phase.*;
import static org.junit.Assert.*;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class FocusTimerTest {
    private final AtomicLong time = new AtomicLong();

    private FocusTimer timer(int focus, int rest, int cycles) {
        return new FocusTimer(Duration.ofSeconds(focus), Duration.ofSeconds(rest), cycles, time::get);
    }

    private void elapse(long seconds) {
        time.addAndGet(Duration.ofSeconds(seconds).toNanos());
    }

    @Test public void transitionsBetweenFocusAndRestWithoutAFinalBreak() {
        FocusTimer timer = timer(5, 3, 2);
        assertEquals(IDLE, timer.snapshot().phase());
        timer.start();
        elapse(5);
        assertEquals(new FocusTimer.Snapshot(BREAK, 1, 2, 3, true), timer.snapshot());
        elapse(3);
        assertEquals(new FocusTimer.Snapshot(FOCUS, 2, 2, 5, true), timer.snapshot());
        elapse(5);
        assertEquals(new FocusTimer.Snapshot(COMPLETE, 2, 2, 0, false), timer.snapshot());
    }

    @Test public void pausedClockDoesNotRunAndResumeKeepsTheRemainingTime() {
        FocusTimer timer = timer(10, 2, 2);
        timer.start();
        elapse(3);
        timer.pause();
        elapse(60);
        assertEquals(new FocusTimer.Snapshot(FOCUS, 1, 2, 7, false), timer.snapshot());
        timer.resume();
        elapse(7);
        assertEquals(BREAK, timer.snapshot().phase());
        timer.reset();
        assertEquals(new FocusTimer.Snapshot(IDLE, 1, 2, 10, false), timer.snapshot());
    }

    @Test public void noRestAndLatePollDoNotAccumulateDrift() {
        FocusTimer timer = timer(5, 0, 3);
        timer.start();
        elapse(13);
        assertEquals(new FocusTimer.Snapshot(FOCUS, 3, 3, 2, true), timer.snapshot());
        elapse(2);
        assertEquals(COMPLETE, timer.snapshot().phase());
    }

    @Test public void pauseOnALatePollAppliesToTheCurrentPhase() {
        FocusTimer timer = timer(5, 3, 2);
        timer.start();
        elapse(6);
        timer.pause();
        assertEquals(new FocusTimer.Snapshot(BREAK, 1, 2, 2, false), timer.snapshot());
    }

    @Test public void cliDefaultAndCustomOptions() {
        assertEquals(new FocusTimerCli.Options(25, 5, 4, true), FocusTimerCli.parse(new String[0]));
        assertEquals(new FocusTimerCli.Options(10, 0, 2, false),
                FocusTimerCli.parse(new String[] {"--focus", "10", "--break", "0", "--cycles", "2", "--no-bell"}));
    }

    @Test public void cliRejectsMissingValuesAndBadDurations() {
        for (String[] args : new String[][] {
                {"--focus"}, {"--focus", "0"}, {"--break", "-1"}, {"--cycles", "13"}, {"--bad"}
        }) {
            assertThrows(IllegalArgumentException.class, () -> FocusTimerCli.parse(args));
        }
    }
}
