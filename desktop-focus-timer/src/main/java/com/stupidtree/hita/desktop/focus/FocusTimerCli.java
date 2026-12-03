package com.stupidtree.hita.desktop.focus;

import java.time.Duration;
import java.util.Locale;

public final class FocusTimerCli {
    private static final String USAGE =
            "用法：java -jar desktop-focus-timer.jar [--focus 分钟] [--break 分钟] [--cycles 轮数] [--no-bell]\n"
            + "默认：专注 25 分钟，休息 5 分钟，共 4 轮；最后一轮结束后不再休息。Ctrl+C 退出。";

    record Options(int focus, int rest, int cycles, boolean bell) {}

    private FocusTimerCli() {}

    public static void main(String[] args) throws InterruptedException {
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            System.out.println(USAGE);
            return;
        }

        Options options;
        try {
            options = parse(args);
        } catch (IllegalArgumentException error) {
            System.err.println(error.getMessage());
            System.err.println(USAGE);
            System.exit(2);
            return;
        }

        FocusTimer timer = new FocusTimer(
                Duration.ofMinutes(options.focus()), Duration.ofMinutes(options.rest()),
                options.cycles(), System::nanoTime);
        timer.start();
        boolean interactive = System.console() != null;
        FocusTimer.Phase lastPhase = FocusTimer.Phase.IDLE;
        int lastCycle = 0;
        while (true) {
            FocusTimer.Snapshot status = timer.snapshot();
            boolean changed = status.phase() != lastPhase || status.cycle() != lastCycle;
            if (status.phase() == FocusTimer.Phase.COMPLETE) {
                if (interactive) System.out.println();
                if (options.bell()) System.out.print('\007');
                System.out.printf("已完成 %d 轮专注。%n", status.cycles());
                return;
            }
            if (changed && lastPhase != FocusTimer.Phase.IDLE && options.bell()) {
                System.out.print('\007');
            }
            if (interactive || changed) {
                String phase = status.phase() == FocusTimer.Phase.FOCUS ? "专注" : "休息";
                long left = status.secondsLeft();
                String line = String.format(Locale.ROOT, "%s %02d/%02d  %02d:%02d",
                        phase, status.cycle(), status.cycles(), left / 60, left % 60);
                if (interactive) {
                    System.out.print("\r" + line);
                    System.out.flush();
                } else {
                    System.out.println(line);
                }
            }
            lastPhase = status.phase();
            lastCycle = status.cycle();
            Thread.sleep(200);
        }
    }

    static Options parse(String[] args) {
        int focus = 25;
        int rest = 5;
        int cycles = 4;
        boolean bell = true;
        for (int i = 0; i < args.length; i++) {
            String flag = args[i];
            switch (flag) {
                case "--focus" -> focus = number(args, ++i, flag, 1, 180);
                case "--break" -> rest = number(args, ++i, flag, 0, 120);
                case "--cycles" -> cycles = number(args, ++i, flag, 1, 12);
                case "--no-bell" -> bell = false;
                default -> throw new IllegalArgumentException("未知选项：" + flag);
            }
        }
        return new Options(focus, rest, cycles, bell);
    }

    private static int number(String[] args, int index, String name, int min, int max) {
        if (index < args.length) {
            try {
                int value = Integer.parseInt(args[index]);
                if (value >= min && value <= max) return value;
            } catch (NumberFormatException ignored) {
                // Report a single consistent argument error for malformed and out-of-range values.
            }
        }
        throw new IllegalArgumentException(name + " 必须是 " + min + "–" + max + " 之间的整数");
    }
}
