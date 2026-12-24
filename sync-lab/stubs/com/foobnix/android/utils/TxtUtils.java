package com.foobnix.android.utils;
/** Copies of the few helpers the synced classes use. */
public class TxtUtils {
 public static final String TTS_PAUSE = "ttsPAUSE", TTS_NEXT = "ttsNEXT", TTS_SKIP = "ttsSKIP", TTS_STOP = "ttsSTOP";
 public static boolean isEmpty(String t) { return t == null || t.trim().length() == 0; }
 public static boolean isNotEmpty(String t) { return !isEmpty(t); }
 public static String substring(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }
 public static String getFirstLetter(String s) { return s; }
 public static int getLinkTextColor(android.content.Context c) { return 0; } }
