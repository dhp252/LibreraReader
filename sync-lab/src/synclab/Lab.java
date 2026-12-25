package synclab;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** See README.md. */
public final class Lab {

    private static String upstream;
    private static String authorization;
    private static boolean watched;

    /** One kind of problem over all the seeds. */
    private static final class Found {
        int seeds;
        final Map<String, Integer> weather = new TreeMap<>();
        long seed;
        List<String> steps;
    }

    public static void main(String[] args) {
        try {
            if (!"UTF-8".equals(System.getProperty("sun.jnu.encoding"))) {
                throw new IllegalStateException("the locale must be a UTF-8 one (LC_ALL), or book names like \"Số đỏ\" are lost");
            }
            run(args);
        } catch (Throwable e) {
            e.printStackTrace();
            // the pool's threads would keep the process up
            System.exit(2);
        }
    }

    private static void run(String[] args) throws Exception {
        // small answers go at once: 40 ms a request otherwise
        System.setProperty("sun.net.httpserver.nodelay", "true");
        long from = 0;
        int count = 300;
        String replay = null;
        Path scenarios = null;
        int every = 0;
        boolean watch = false;
        Path known = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--runs": count = Integer.parseInt(args[++i]); break;
                case "--from": from = Long.parseLong(args[++i]); break;
                case "--seed": from = Long.parseLong(args[++i]); count = 1; break;
                case "--replay": replay = args[++i]; break;
                case "--known": known = Path.of(args[++i]); break;
                case "--scenarios": scenarios = Path.of(args[++i]); break;
                case "--watched": watched = true; break;
                case "--watch": watch = true; break;
                case "--every": every = Integer.parseInt(args[++i]); break;
                case "--server": upstream = args[++i]; break;
                default: throw new IllegalArgumentException("unknown option " + args[i]);
            }
        }
        if (upstream != null && System.getenv("DAV_USER") != null) {
            authorization = "Basic " + Base64.getEncoder().encodeToString(
                    (System.getenv("DAV_USER") + ":" + System.getenv("DAV_PASSWORD")).getBytes(StandardCharsets.UTF_8));
        }
        if (watch) {
            System.exit(Watch.main(every));
        }
        if (replay != null) {
            System.exit(replay(Path.of(replay)));
        }
        final int written = scenarios == null ? 0 : scenarios(scenarios);
        System.exit(Math.max(written, count == 0 ? 0 : explore(from, count, known)));
    }

    private static Run play(List<String> steps) {
        try {
            return Run.play(steps, upstream, authorization, watched);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static List<String> read(Path file) throws Exception {
        return Files.readAllLines(file).stream()
                .map(String::trim).filter(l -> !l.isEmpty() && !l.startsWith("#")).collect(Collectors.toList());
    }

    /** The written scenarios, one line each: problems met once, kept so they cannot come back unseen. */
    private static int scenarios(Path folder) throws Exception {
        final List<Path> files;
        try (Stream<Path> s = Files.list(folder)) {
            files = s.filter(p -> p.toString().endsWith(".txt")).sorted().collect(Collectors.toList());
        }
        int bad = 0;
        for (Path file : files) {
            final Run run = play(read(file));
            // "# known: BOOKMARK_LOST ..." in the file: a fault found and not fixed yet, that one alone
            final List<String> accepted = Files.readAllLines(file).stream().filter(l -> l.startsWith("# known:"))
                    .map(l -> l.substring(8).trim().split("[ ,]")[0]).collect(Collectors.toList());
            final boolean isKnown = !accepted.isEmpty() && accepted.containsAll(run.problems.keySet());
            if (!run.skipped.isEmpty()) {
                bad++;
                System.out.println("FAIL  " + file.getFileName() + "  steps that did nothing: " + run.skipped);
                continue;
            }
            bad += run.problems.isEmpty() || isKnown ? 0 : 1;
            if (isKnown && run.problems.isEmpty()) {
                System.out.println("fixed " + file.getFileName() + "  (take its \"# known:\" line out)");
                continue;
            }
            System.out.println((run.problems.isEmpty() ? "ok    " : isKnown ? "known " : "FAIL  ") + file.getFileName()
                    + (run.problems.isEmpty() ? "" : "  " + run.problems) + (run.alarms.isEmpty() ? "" : "  " + run.alarms));
        }
        System.out.println();
        return bad == 0 ? 0 : 1;
    }

    private static int replay(Path file) throws Exception {
        final Run run = play(read(file));
        run.log.forEach(System.out::println);
        System.out.println(run.problems.isEmpty() ? "\nOK" : "");
        run.skipped.forEach(l -> System.out.println("did nothing: " + l));
        run.problems.forEach((k, v) -> System.out.println(k + ": " + v));
        return run.problems.isEmpty() ? 0 : 1;
    }

    private static int explore(long from, int count, Path known) throws Exception {
        final long began = System.currentTimeMillis();
        final ExecutorService pool = Executors.newFixedThreadPool(upstream != null ? 1 : Runtime.getRuntime().availableProcessors());
        final Map<Long, Future<Run>> runs = new TreeMap<>();
        for (long s = from; s < from + count; s++) {
            final long seed = s;
            runs.put(s, pool.submit(() -> play(Scenario.make(seed))));
        }
        final Map<String, Found> found = new TreeMap<>();
        for (Map.Entry<Long, Future<Run>> e : runs.entrySet()) {
            final List<String> steps = Scenario.make(e.getKey());
            for (String problem : e.getValue().get().problems.keySet()) {
                final Found f = found.computeIfAbsent(problem, k -> new Found());
                f.seeds++;
                f.weather.merge(Scenario.weather(e.getKey()), 1, Integer::sum);
                if (f.steps == null || steps.size() < f.steps.size()) {
                    f.steps = steps;
                    f.seed = e.getKey();
                }
            }
        }
        if (watched) {
            int right = 0;
            int missed = 0;
            int wrong = 0;
            for (Map.Entry<Long, Future<Run>> e : runs.entrySet()) {
                final Future<Run> f = e.getValue();
                final boolean bad = !f.get().problems.isEmpty();
                final boolean alarm = !f.get().alarms.isEmpty();
                right += bad && alarm ? 1 : 0;
                missed += bad && !alarm ? 1 : 0;
                if (!bad && alarm) {
                    wrong++;
                    System.out.println("  false alarm, seed " + e.getKey() + ": " + f.get().alarms);
                }
            }
            System.out.printf("watch: alarm in %d of the %d scenarios with a problem, %d false alarms in the other %d%n",
                    right, right + missed, wrong, count - right - missed);
        }
        System.out.printf("%d scenarios in %.0f s, %d kinds of problem%n", count, (System.currentTimeMillis() - began) / 1000.0, found.size());
        final List<String> accepted = known == null || !Files.exists(known) ? new ArrayList<>()
                : Files.readAllLines(known).stream().map(l -> l.replaceAll("#.*", "").trim()).filter(l -> !l.isEmpty()).collect(Collectors.toList());
        final Path out = Path.of("build", "found");
        Files.createDirectories(out);
        int bad = 0;
        for (Map.Entry<String, Found> e : found.entrySet()) {
            final String problem = e.getKey();
            final Found f = e.getValue();
            final List<String> small = Scenario.shrink(f.steps, steps -> play(steps).problems.containsKey(problem));
            final Run run = play(small);
            final Path file = out.resolve(problem + ".txt");
            Files.writeString(file, "# " + problem + " (seed " + f.seed + "): " + run.problems.get(problem) + "\n" + String.join("\n", small) + "\n");
            final boolean isKnown = accepted.contains(problem);
            bad += isKnown ? 0 : 1;
            System.out.printf("%n%s %s  in %d of %d scenarios %s%n", isKnown ? "known" : "FAIL ", problem, f.seeds, count, f.weather);
            System.out.println("  " + run.problems.get(problem));
            small.forEach(l -> System.out.println("    " + l));
            System.out.println("  replay: ./sync-lab/run.sh --replay sync-lab/" + file);
        }
        for (String k : accepted) {
            if (!found.containsKey(k) && count >= 300) {
                System.out.println("\nnot seen any more: " + k + " (take it out of " + known + ")");
            }
        }
        pool.shutdownNow();
        return bad == 0 ? 0 : 1;
    }
}
