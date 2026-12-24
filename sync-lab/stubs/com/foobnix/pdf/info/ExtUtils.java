package com.foobnix.pdf.info;
/** getFileName as in the app. */
public class ExtUtils { public static java.util.List<String> browseExts;
 public static String getFileName(String n) { if (n == null || n.trim().isEmpty()) return ""; return n.contains("/") ? n.substring(n.lastIndexOf("/") + 1) : n; }
 public static void init(android.content.Context c) { } public static boolean deleteRecursive(java.io.File f) {
  final java.io.File[] in = f.listFiles();
  if (in != null) for (java.io.File c : in) deleteRecursive(c);
  return f.delete(); } }
