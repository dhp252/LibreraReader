package android.content;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
@SuppressWarnings("unchecked")
class MemoryPreferences implements SharedPreferences {
    private final Map<String, Object> m = new ConcurrentHashMap<>();
    private <T> T or(String k, T d) { final Object v = m.get(k); return v == null ? d : (T) v; }
    public Map<String, ?> getAll() { return new HashMap<>(m); }
    public String getString(String k, String d) { return or(k, d); }
    public Set<String> getStringSet(String k, Set<String> d) { return or(k, d); }
    public int getInt(String k, int d) { return or(k, d); }
    public long getLong(String k, long d) { return or(k, d); }
    public float getFloat(String k, float d) { return or(k, d); }
    public boolean getBoolean(String k, boolean d) { return or(k, d); }
    public boolean contains(String k) { return m.containsKey(k); }
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
    public Editor edit() {
        return new Editor() {
            private Editor put(String k, Object v) { if (v == null) m.remove(k); else m.put(k, v); return this; }
            public Editor putString(String k, String v) { return put(k, v); }
            public Editor putStringSet(String k, Set<String> v) { return put(k, v); }
            public Editor putInt(String k, int v) { return put(k, v); }
            public Editor putLong(String k, long v) { return put(k, v); }
            public Editor putFloat(String k, float v) { return put(k, v); }
            public Editor putBoolean(String k, boolean v) { return put(k, v); }
            public Editor remove(String k) { m.remove(k); return this; }
            public Editor clear() { m.clear(); return this; }
            public boolean commit() { return true; }
            public void apply() { }
        };
    }
}
