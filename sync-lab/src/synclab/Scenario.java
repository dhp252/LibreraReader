package synclab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * A few days with a phone and a tablet, as lines of text: "phone turn 120". A line may hold a second
 * one that happens while it runs, before its n-th request: "phone full @3 tablet turn 7".
 */
final class Scenario {

    static final String[] DEVICES = {"phone", "tablet"};
    static final String[] BOOKS = {"Dune.epub", "Emma.pdf", "Số đỏ.epub"};
    /** What each kind of seed may contain, from everyday use to bad luck. */
    static final String[] WEATHER = {"calm", "offline", "overlap"};

    private Scenario() {
    }

    static String weather(long seed) {
        return WEATHER[(int) (seed % WEATHER.length)];
    }

    static List<String> make(long seed) {
        final Random r = new Random(seed * 7919 + 17);
        final String weather = weather(seed);
        final List<String> steps = new ArrayList<>();
        final int length = 6 + r.nextInt(20);
        final int[] ids = {0};
        final List<String> made = new ArrayList<>();
        final boolean[] reading = new boolean[2];
        final boolean[] offline = new boolean[2];
        int d = 0;
        while (steps.size() < length) {
            if (r.nextInt(4) == 0) {
                d = 1 - d;
            }
            final String who = DEVICES[d] + " ";
            if (weather.equals("offline") && r.nextInt(6) == 0) {
                offline[d] = !offline[d];
                steps.add(who + (offline[d] ? "offline" : "online"));
                continue;
            }
            final String change = change(r, ids, made, reading, d);
            if (weather.equals("overlap") && r.nextInt(6) == 0 && reading[d]) {
                // a page being drawn holds up the write while a sync runs
                steps.add(who + "busy");
                steps.add(who + "turn " + (1 + r.nextInt(999)));
                steps.add(who + (r.nextBoolean() ? "poll" : "full"));
                steps.add(who + "idle");
                continue;
            }
            steps.add(who + change);
            if (change.startsWith("open") || r.nextInt(10) < 3) {
                continue;
            }
            // sent once it settled, like the app's own events
            String run = who + (r.nextInt(4) == 0 ? "full" : "push");
            if (weather.equals("overlap") && r.nextInt(3) == 0) {
                final int o = r.nextInt(3) == 0 ? d : 1 - d;
                final String during = o != d && r.nextInt(3) == 0 ? "full" : change(r, ids, made, reading, o);
                if (!during.startsWith("open") && !during.startsWith("close")
                        // waits for the sync it would be held up by
                        && !(o == d && during.startsWith("profile-"))) {
                    run += " @" + r.nextInt(9) + " " + DEVICES[o] + " " + during;
                    steps.add(run);
                    steps.add(DEVICES[o] + " push");
                    continue;
                }
            }
            if (weather.equals("offline") && r.nextInt(8) == 0) {
                run += r.nextBoolean() ? " @" + r.nextInt(9) + " " + who + "offline" : " @0 " + who + "loseanswer";
                offline[d] |= run.endsWith("offline");
            }
            steps.add(run);
            if (r.nextInt(3) == 0) {
                steps.add(DEVICES[1 - d] + (r.nextBoolean() ? " poll" : " full"));
            }
        }
        return steps;
    }

    private static String change(Random r, int[] ids, List<String> made, boolean[] reading, int d) {
        // mostly one book at a time, read on both devices
        final String book = BOOKS[r.nextInt(5) < 3 ? 0 : r.nextInt(BOOKS.length)];
        final int what = r.nextInt(100);
        if (what < 18 || what < 50 && !reading[d]) {
            reading[d] = true;
            return "open " + book.replace(' ', '_') + " " + new String[]{"slow", "fast", "cold"}[r.nextInt(3)];
        }
        if (what < 50) {
            return "turn " + (1 + r.nextInt(999));
        }
        if (what < 56) {
            reading[d] = false;
            return "close";
        }
        if (what < 60) {
            reading[d] = false;
            return "forget";
        }
        if (what < 76) {
            final String kind = new String[]{"bookmark+", "mark+", "ai+"}[r.nextInt(3)];
            final String id = kind.charAt(0) + "" + (++ids[0]);
            if (!kind.equals("ai+")) {
                made.add(kind.replace("+", "-") + " " + id + " " + book.replace(' ', '_'));
            }
            return kind + " " + id + " " + book.replace(' ', '_');
        }
        if (what < 86 && !made.isEmpty()) {
            return made.get(r.nextInt(made.size()));
        }
        if (what < 88) {
            final String profile = "p" + (++ids[0]);
            made.add("profile- " + profile);
            return "profile+ " + profile;
        }
        if (what < 94) {
            return (r.nextInt(3) == 0 ? "favorite- " : "favorite+ ") + book.replace(' ', '_');
        }
        return r.nextBoolean() ? "set fontSizeSp " + (10 + r.nextInt(50)) : "set readColor c" + r.nextInt(99);
    }

    /** The shortest list of steps that still shows the problem. */
    static List<String> shrink(List<String> steps, java.util.function.Predicate<List<String>> fails) {
        List<String> now = new ArrayList<>(steps);
        for (int chunk = Math.max(1, now.size() / 2); chunk >= 1; chunk = chunk == 1 ? 0 : chunk / 2) {
            boolean smaller = true;
            while (smaller) {
                smaller = false;
                for (int i = 0; i + chunk <= now.size(); i++) {
                    final List<String> less = new ArrayList<>(now);
                    less.subList(i, i + chunk).clear();
                    if (!less.isEmpty() && fails.test(Collections.unmodifiableList(less))) {
                        now = less;
                        smaller = true;
                        i--;
                    }
                }
                if (chunk > 1) {
                    break;
                }
            }
        }
        for (int i = 0; i < now.size(); i++) {
            final int at = now.get(i).indexOf(" @");
            if (at > 0) {
                final List<String> less = new ArrayList<>(now);
                less.set(i, now.get(i).substring(0, at));
                if (fails.test(less)) {
                    now = less;
                }
            }
        }
        return now;
    }
}
