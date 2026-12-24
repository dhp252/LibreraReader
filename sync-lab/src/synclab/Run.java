package synclab;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Plays one scenario on two devices, lets both sync until nothing is left to send, and compares what
 * they show with what the reader did. The expectations are written from the reader's side and use
 * none of the app's merge code.
 */
final class Run implements AutoCloseable {

    /** Problem name -> what was seen. */
    final Map<String, String> problems = new TreeMap<>();
    final List<String> log = new ArrayList<>();
    /** Steps that could not be done: the scenario does not test what it says. */
    final List<String> skipped = new ArrayList<>();

    private static final String SKIPPED = "skipped: ";

    private final Path home;
    private final LabServer server;
    private final Map<String, Device> devices = new LinkedHashMap<>();
    private final Map<String, LabServer.Door> doors = new LinkedHashMap<>();

    // what the reader did
    private final Map<String, Integer> lastTurn = new TreeMap<>();
    private final Map<String, String> openBook = new TreeMap<>();
    private final Set<String> expected = new TreeSet<>();
    private final Set<String> removed = new TreeSet<>();
    private final Map<String, Set<String>> touchedBy = new TreeMap<>();
    private final Map<String, String> lastValue = new TreeMap<>();

    /** Looks at the server after every step when set, as it would at the reader's own server. */
    private Watch watch;
    private LabServer.Door watchDoor;
    final List<String> alarms = new ArrayList<>();

    static Run play(List<String> steps, String upstream, String authorization, boolean watched) throws Exception {
        try (Run run = new Run(upstream, authorization)) {
            if (watched) {
                run.watchDoor = run.server.door();
                run.watch = new Watch(run.watchDoor.url(), "", "", run.home.resolve("history"));
                run.look();
            }
            for (String step : steps) {
                run.step(step, "");
                run.look();
            }
            run.settle();
            return run;
        }
    }

    private Run(String upstream, String authorization) throws Exception {
        home = Files.createTempDirectory("sync-lab");
        server = new LabServer(upstream, authorization, "sync-lab-" + System.nanoTime());
        for (String name : Scenario.DEVICES) {
            final LabServer.Door door = server.door();
            final Device device = (Device) new AppLoader().loadClass("com.foobnix.webdav.LabDevice").getDeclaredConstructor().newInstance();
            doors.put(name, door);
            devices.put(name, device);
            final File folder = home.resolve(name).toFile();
            in(device, () -> {
                device.start(folder, name, door.url());
                return null;
            });
        }
        // both already share a profile, as after months of use
        for (Device device : devices.values()) {
            in(device, device::full);
        }
    }

    /** The app's classes again for each device: their statics (caches, state, profile) are that device's. */
    private static final class AppLoader extends URLClassLoader {
        private static final String[] OWN = {"com.foobnix.", "org.ebookdroid.", "org.yggdrasil.", "org.emdev.", "org.greenrobot.", "android.", "androidx."};

        AppLoader() throws Exception {
            super(urls(), AppLoader.class.getClassLoader());
        }

        private static URL[] urls() throws Exception {
            final List<URL> urls = new ArrayList<>();
            for (String p : System.getProperty("java.class.path").split(File.pathSeparator)) {
                urls.add(new File(p).toURI().toURL());
            }
            return urls.toArray(new URL[0]);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            for (String own : OWN) {
                if (name.startsWith(own)) {
                    synchronized (getClassLoadingLock(name)) {
                        final Class<?> c = findLoadedClass(name);
                        return c != null ? c : findClass(name);
                    }
                }
            }
            return super.loadClass(name, resolve);
        }
    }

    private interface Call<T> {
        T call() throws Exception;
    }

    private static <T> T in(Device device, Call<T> call) throws Exception {
        final Thread t = Thread.currentThread();
        final ClassLoader was = t.getContextClassLoader();
        t.setContextClassLoader(device.getClass().getClassLoader());
        try {
            return call.call();
        } finally {
            t.setContextClassLoader(was);
        }
    }

    private void step(String line, String indent) throws Exception {
        final int at = line.indexOf(" @");
        final String[] w = (at < 0 ? line : line.substring(0, at)).split(" ");
        final LabServer.Door door = doors.get(w[0]);
        if (at >= 0) {
            final String rest = line.substring(at + 2);
            final int space = rest.indexOf(' ');
            door.after(Integer.parseInt(rest.substring(0, space)), () -> {
                try {
                    step(rest.substring(space + 1), indent + "    during it: ");
                } catch (Exception e) {
                    problem("ERROR", rest + ": " + e);
                }
            });
        }
        // two changes never carry the same millisecond, as with a real reader
        Thread.sleep(2);
        final Device device = devices.get(w[0]);
        final String said = in(device, () -> act(w, device, door));
        if (door.after(-1, null)) {
            synchronized (log) {
                skipped.add(line.substring(at + 1) + " (there were fewer requests)");
            }
        }
        synchronized (log) {
            if (said != null && said.startsWith(SKIPPED)) {
                skipped.add(line);
            }
            log.add(indent + (at < 0 ? line : line.substring(0, at)) + (said == null ? "" : "   -> " + said));
        }
    }

    private void look() throws Exception {
        if (watch != null) {
            for (String line : watch.look()) {
                log.add("        watch: " + line);
                if (line.startsWith("ALARM")) {
                    alarms.add(line);
                }
            }
        }
    }

    private String act(String[] w, Device device, LabServer.Door door) throws Exception {
        final String book = w.length > 2 && !w[1].equals("open") ? w[w.length - 1].replace('_', ' ')
                : w.length > 2 ? w[2].replace('_', ' ') : "";
        switch (w[1]) {
            case "open":
                openBook.put(w[0], book);
                device.open(book, w[3]);
                return null;
            case "turn":
                if (!openBook.containsKey(w[0])) {
                    return SKIPPED + "no book open";
                }
                // noted before the call: what happens during it is later
                final Integer was = lastTurn.put(openBook.get(w[0]), Integer.parseInt(w[2]));
                if (device.turn(Integer.parseInt(w[2]))) {
                    return null;
                }
                if (was == null) {
                    lastTurn.remove(openBook.get(w[0]));
                } else {
                    lastTurn.put(openBook.get(w[0]), was);
                }
                return SKIPPED + "shows that page already";
            case "close":
                openBook.remove(w[0]);
                device.close();
                return null;
            case "forget":
                openBook.remove(w[0]);
                device.forget();
                return null;
            case "bookmark+":
                device.addBookmark(w[2], book);
                expected.add("bookmark " + w[2]);
                return null;
            case "mark+":
                device.addMark(w[2], book);
                expected.add("mark " + w[2]);
                return null;
            case "ai+":
                device.addAi(w[2], book);
                expected.add("ai " + w[2]);
                return null;
            case "bookmark-":
            case "mark-":
                final String item = w[1].replace("-", "") + " " + w[2];
                if (!(w[1].equals("mark-") ? device.removeMark(w[2], book) : device.removeBookmark(w[2]))) {
                    return SKIPPED + "not on this device";
                }
                expected.remove(item);
                removed.add(item);
                return null;
            case "bookmarks0":
                for (String seen : device.see().keySet()) {
                    if (seen.startsWith("bookmark ")) {
                        expected.remove(seen);
                        removed.add(seen);
                    }
                }
                device.clearBookmarks();
                return null;
            case "profile+":
                device.addProfile(w[2]);
                expected.add("profile " + w[2]);
                return null;
            case "profile-":
                if (!device.removeProfile(w[2])) {
                    return SKIPPED + "not on this device";
                }
                expected.remove("profile " + w[2]);
                removed.add("profile " + w[2]);
                return null;
            case "favorite+":
                device.addFavorite(book);
                touched("favorite " + book, w[0], "yes");
                return null;
            case "favorite-":
                if (!device.removeFavorite(book)) {
                    return SKIPPED + "not on this device";
                }
                touched("favorite " + book, w[0], null);
                return null;
            case "set":
                device.set(w[2], w[3]);
                touched("setting " + w[2], w[0], w[3]);
                return null;
            case "busy":
                device.busy(true);
                return null;
            case "idle":
                device.busy(false);
                return null;
            case "offline":
                door.online = false;
                return null;
            case "online":
                door.online = true;
                return null;
            case "loseanswer":
                door.loseAnswer = true;
                return null;
            case "push":
                return device.push();
            case "poll":
                return device.poll();
            case "full":
                return device.full();
            default:
                throw new IllegalArgumentException("unknown step " + String.join(" ", w));
        }
    }

    private void touched(String item, String by, String value) {
        touchedBy.computeIfAbsent(item, k -> new HashSet<>()).add(by);
        lastValue.put(item, value);
    }

    private void problem(String name, String what) {
        synchronized (problems) {
            problems.merge(name, what, (a, b) -> a.contains(b) ? a : a + "; " + b);
        }
    }

    /** Both online and idle, books closed, three full syncs each: by then everything has arrived. */
    private void settle() throws Exception {
        for (String name : devices.keySet()) {
            doors.get(name).online = true;
            doors.get(name).loseAnswer = false;
            in(devices.get(name), () -> {
                devices.get(name).busy(false);
                devices.get(name).close();
                return null;
            });
        }
        for (int round = 1; round <= 4; round++) {
            for (Map.Entry<String, Device> e : devices.entrySet()) {
                final String said = in(e.getValue(), e.getValue()::full);
                log.add("(settling " + round + ") " + e.getKey() + " full   -> " + said);
                look();
                if (said.contains("ERR") && round > 1) {
                    problem("ERROR", e.getKey() + ": " + said);
                }
                if (round == 4 && !said.startsWith("up 0, down 0, deleted 0")) {
                    problem("NEVER_SETTLES", e.getKey() + " still syncs with nothing changed: " + said);
                }
            }
        }
        final Map<String, String> phone = in(devices.get("phone"), devices.get("phone")::see);
        final Map<String, String> tablet = in(devices.get("tablet"), devices.get("tablet")::see);
        final Set<String> all = new TreeSet<>(phone.keySet());
        all.addAll(tablet.keySet());
        for (String k : all) {
            if (!java.util.Objects.equals(phone.get(k), tablet.get(k))) {
                problem("DEVICES_DIFFER", k + ": phone " + phone.get(k) + ", tablet " + tablet.get(k));
            }
        }
        for (Map<String, String> seen : List.of(phone, tablet)) {
            for (Map.Entry<String, Integer> e : lastTurn.entrySet()) {
                final String at = seen.get("position " + e.getKey());
                if (!String.valueOf(e.getValue()).equals(at)) {
                    problem("POSITION_LOST", e.getKey() + ": last page turned to was " + e.getValue() + ", now at " + at);
                }
            }
            for (String item : expected) {
                if (!seen.containsKey(item)) {
                    problem(item.split(" ")[0].toUpperCase() + "_LOST", item + " was added, never removed, and is gone");
                }
            }
            for (String item : removed) {
                if (seen.containsKey(item)) {
                    problem(item.split(" ")[0].toUpperCase() + "_CAME_BACK", item + " was removed and is back");
                }
            }
            for (Map.Entry<String, String> e : lastValue.entrySet()) {
                // changed on both devices: who wins is a matter of taste, not checked
                if (touchedBy.get(e.getKey()).size() == 1 && !java.util.Objects.equals(e.getValue(), seen.get(e.getKey()))) {
                    problem(e.getKey().split(" ")[0].toUpperCase() + "_WRONG", e.getKey() + ": set to " + e.getValue() + ", now " + seen.get(e.getKey()));
                }
            }
        }
    }

    @Override
    public void close() throws Exception {
        for (LabServer.Door d : doors.values()) {
            d.http.stop(0);
        }
        if (watchDoor != null) {
            watchDoor.http.stop(0);
        }
        server.close();
        for (Device d : devices.values()) {
            ((URLClassLoader) d.getClass().getClassLoader()).close();
        }
        try (Stream<Path> files = Files.walk(home)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }
}
