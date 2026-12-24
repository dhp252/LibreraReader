package com.foobnix.ui2;
import com.foobnix.dao2.FileMeta; import java.util.List;
public class AppDB { static final AppDB i = new AppDB(); public static AppDB get() { return i; } public void open(android.content.Context c, String n) { } public long getCount() { return 0; }
 public FileMeta getOrCreate(String p) { return new FileMeta(p); } public void update(FileMeta m) { } public void updateAll(List<FileMeta> l) { } public void clearAllFavorites() { } public void clearAllRecent() { } }
