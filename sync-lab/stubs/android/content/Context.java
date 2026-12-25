package android.content;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
/** One device's app context: a folder, and preferences in memory. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    private final File home;
    private final Map<String, SharedPreferences> prefs = new HashMap<>();
    public Context() { this(null); }
    public Context(File home) { this.home = home; }
    public Context getApplicationContext() { return this; }
    public File getFilesDir() { return dir("files"); }
    public File getCacheDir() { return dir("cache"); }
    private File dir(String n) { final File f = new File(home, n); f.mkdirs(); return f; }
    public synchronized SharedPreferences getSharedPreferences(String name, int mode) {
        return prefs.computeIfAbsent(name, k -> new MemoryPreferences());
    }
    public String getString(int id) { return "s" + id; }
    public String getString(int id, Object... args) { return "s" + id + java.util.Arrays.toString(args); }
    public android.content.res.AssetManager getAssets() { return null; }
    public android.content.res.Resources getResources() { return null; }
}
