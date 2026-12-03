package com.stupidtree.hita.desktop.focus;

import java.time.Duration;
import java.util.function.LongSupplier;

final class FocusTimer {
    enum Phase { IDLE, FOCUS, BREAK, COMPLETE }
    record Snapshot(Phase phase, int cycle, int cycles, long secondsLeft, boolean running) {}

    private static final long SECOND = 1_000_000_000L;
    private final LongSupplier clock;
    private final long focusNanos;
    private final long breakNanos;
    private final int cycles;
    private Phase phase = Phase.IDLE;
    private int cycle = 1;
    private long deadline;
    private long remaining;
    private boolean running;

    FocusTimer(Duration focus, Duration rest, int cycles, LongSupplier clock) {
        if (focus.isZero() || focus.isNegative() || rest.isNegative() || cycles < 1) {
            throw new IllegalArgumentException("invalid timer duration or cycle count");
        }
        this.clock = clock;
        this.focusNanos = focus.toNanos();
        this.breakNanos = rest.toNanos();
        this.cycles = cycles;
        this.remaining = focusNanos;
    }

    synchronized void start() {
        if (phase != Phase.IDLE) return;
        phase = Phase.FOCUS;
        deadline = clock.getAsLong() + focusNanos;
        running = true;
    }

    synchronized void pause() {
        long now = clock.getAsLong();
        advance(now);
        if (running) {
            remaining = deadline - now;
            running = false;
        }
    }

    synchronized void resume() {
        if (running || (phase != Phase.FOCUS && phase != Phase.BREAK)) return;
        deadline = clock.getAsLong() + remaining;
        running = true;
    }

    synchronized void reset() {
        phase = Phase.IDLE;
        cycle = 1;
        running = false;
        remaining = focusNanos;
    }

    synchronized Snapshot snapshot() {
        long now = clock.getAsLong();
        advance(now);
        long nanos = running ? deadline - now : remaining;
        long seconds = nanos == 0 ? 0 : (nanos - 1) / SECOND + 1;
        return new Snapshot(phase, cycle, cycles, seconds, running);
    }

    private void advance(long now) {
        // Carry over elapsed time when the caller is late; don't make a short break run long.
        while (running && now - deadline >= 0) {
            if (phase == Phase.FOCUS && cycle == cycles) {
                phase = Phase.COMPLETE;
                remaining = 0;
                running = false;
            } else if (phase == Phase.FOCUS && breakNanos > 0) {
                phase = Phase.BREAK;
                deadline += breakNanos;
            } else {
                cycle++;
                phase = Phase.FOCUS;
                deadline += focusNanos;
            }
        }
    }
}
