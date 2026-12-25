package synclab;

import com.foobnix.webdav.ProfileMerge;
import com.foobnix.webdav.WebDavClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Looks at the reader's real sync folder without changing it (PROPFIND and GET only): keeps every
 * version of the shared lists it sees, and says when one changed in a way reading does not explain.
 */
final class Watch {

    private final WebDavClient client;
    private final Path history;

    Watch(String url, String user, String password, Path history) {
        this.client = new WebDavClient(url, user, password);
        this.history = history;
    }

    /** One look. @return lines to show: "ALARM ..." for what should not happen, "note ..." for the reader to judge */
    List<String> look() throws IOException {
        final List<String> out = new ArrayList<>();
        for (WebDavClient.Entry folder : client.list("")) {
            if (!folder.directory || !folder.getName().startsWith("profile.")) {
                continue;
            }
            for (WebDavClient.Entry e : client.listRecursive(folder.path)) {
                final String inProfile = e.path.substring(folder.path.length() + 1);
                if (!e.directory && !inProfile.startsWith(".") && ProfileMerge.handles(inProfile)) {
                    file(e, inProfile, out);
                }
            }
        }
        return out;
    }

    private void file(WebDavClient.Entry e, String name, List<String> out) throws IOException {
        final Path folder = history.resolve(e.path);
        final List<Path> versions = versions(folder);
        final Path seen = folder.resolve("last-seen");
        final String tag = e.etag != null ? e.etag : e.lastModified + ":" + e.size;
        if (Files.exists(seen) && Files.readString(seen).equals(tag)) {
            return;
        }
        Files.createDirectories(folder);
        final Path fresh = folder.resolve(String.format("%013d.json", System.currentTimeMillis()));
        client.download(e.path, fresh.toFile());
        Files.writeString(seen, tag);
        final String now = Files.readString(fresh);
        if (!ProfileMerge.valid(name, now)) {
            out.add("ALARM " + e.path + " is empty or damaged on the server");
            return;
        }
        final List<Map<String, JSONObject>> before = new ArrayList<>();
        for (Path v : versions) {
            final String text = Files.readString(v);
            if (ProfileMerge.valid(name, text)) {
                before.add(items(text));
            }
        }
        if (before.isEmpty()) {
            return;
        }
        final Map<String, JSONObject> last = before.get(before.size() - 1);
        final Map<String, JSONObject> items = items(now);
        if (name.equals("app-Progress.json")) {
            positions(before, last, items, out);
        } else {
            for (Map.Entry<String, JSONObject> i : last.entrySet()) {
                if (!items.containsKey(i.getKey())) {
                    out.add("note  gone from " + name + ": " + label(i.getKey(), i.getValue()) + " (fine if you removed it)");
                }
            }
            for (String key : items.keySet()) {
                if (!last.containsKey(key) && before.stream().anyMatch(b -> b.containsKey(key))) {
                    // a book put on a list again is the reader's doing; the other items have an id of their own
                    out.add((now.trim().startsWith("[") ? "note  " : "ALARM ") + "back in " + name + " after it was gone: " + label(key, items.get(key)));
                }
            }
        }
    }

    private static void positions(List<Map<String, JSONObject>> before, Map<String, JSONObject> last,
                                  Map<String, JSONObject> items, List<String> out) {
        for (Map.Entry<String, JSONObject> i : items.entrySet()) {
            final String book = i.getKey();
            final JSONObject now = i.getValue();
            final JSONObject was = last.get(book);
            if (now.optLong("t") > System.currentTimeMillis() + 24L * 3600 * 1000) {
                out.add("ALARM " + book + ": " + place(now) + " is dated in the future, a device's clock is wrong");
            }
            if (was == null || now.optDouble("p", 0) == was.optDouble("p", 0)) {
                continue;
            }
            if (now.optLong("t") < was.optLong("t")) {
                out.add("ALARM " + book + ": an older read replaced a newer one: " + place(was) + " -> " + place(now));
            } else if (!now.optString("dv").equals(was.optString("dv")) && before.stream().anyMatch(b -> b.containsKey(book)
                    && b.get(book).optDouble("p", 0) == now.optDouble("p", 0))) {
                out.add("ALARM " + book + ": went back to a place it had already left: " + place(was) + " -> " + place(now));
            } else if (!now.optString("dv").equals(was.optString("dv")) && now.optDouble("p", 0) < 0.01 && was.optDouble("p", 0) > 0.03) {
                out.add("ALARM " + book + ": went back to the start: " + place(was) + " -> " + place(now));
            }
        }
    }

    private static String place(JSONObject o) {
        return String.format("%.1f%% (%s, %s)", o.optDouble("p", 0) * 100, o.optString("dv", "?"),
                new SimpleDateFormat("dd/MM HH:mm").format(new Date(o.optLong("t"))));
    }

    private static String label(String key, JSONObject o) {
        for (String field : new String[]{"text", "quote", "note", "path"}) {
            if (!o.optString(field).isEmpty()) {
                return "\"" + o.optString(field) + "\"" + (field.equals("path") ? "" : " " + o.optString("path"));
            }
        }
        return key;
    }

    private static Map<String, JSONObject> items(String text) {
        final Map<String, JSONObject> out = new TreeMap<>();
        if (text.trim().startsWith("[")) {
            final JSONArray a = new JSONArray(text);
            for (int i = 0; i < a.length(); i++) {
                final String path = a.getJSONObject(i).optString("path");
                out.put(path.substring(path.lastIndexOf('/') + 1), a.getJSONObject(i));
            }
            return out;
        }
        final JSONObject o = new JSONObject(text);
        for (String key : o.keySet()) {
            out.put(key, o.opt(key) instanceof JSONObject ? o.getJSONObject(key) : new JSONObject().put("value", o.get(key)));
        }
        return out;
    }

    private static List<Path> versions(Path folder) throws IOException {
        if (!Files.isDirectory(folder)) {
            return new ArrayList<>();
        }
        try (Stream<Path> s = Files.list(folder)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().collect(Collectors.toList());
        }
    }

    static int main(int everyMinutes) throws Exception {
        final String url = System.getenv("DAV_URL");
        if (url == null) {
            System.err.println("set DAV_URL, DAV_USER and DAV_PASSWORD to what the app's WebDAV settings have");
            return 2;
        }
        final Path history = Path.of("history");
        final Watch watch = new Watch(url, env("DAV_USER"), env("DAV_PASSWORD"), history);
        while (true) {
            final String time = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date());
            boolean alarm = false;
            try {
                for (String line : watch.look()) {
                    System.out.println(time + "  " + line);
                    alarm |= line.startsWith("ALARM");
                }
            } catch (IOException e) {
                System.out.println(time + "  could not look: " + e.getMessage());
                if (everyMinutes == 0) {
                    return 2;
                }
            }
            if (everyMinutes == 0) {
                return alarm ? 1 : 0;
            }
            Thread.sleep(everyMinutes * 60_000L);
        }
    }

    private static String env(String name) {
        return System.getenv(name) == null ? "" : System.getenv(name);
    }
}
