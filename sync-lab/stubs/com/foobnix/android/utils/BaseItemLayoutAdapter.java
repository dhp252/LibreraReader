package com.foobnix.android.utils;
public abstract class BaseItemLayoutAdapter<T> extends android.widget.BaseAdapter {
 public BaseItemLayoutAdapter(android.content.Context c, int l, java.util.List<T> list) { }
 public abstract void populateView(android.view.View v, int p, T t);
 public int getCount() { return 0; } public Object getItem(int i) { return null; } public long getItemId(int i) { return 0; }
 public android.view.View getView(int i, android.view.View v, android.view.ViewGroup g) { return null; } }
