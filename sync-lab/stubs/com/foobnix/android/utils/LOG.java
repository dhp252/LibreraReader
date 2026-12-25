package com.foobnix.android.utils;
public class LOG {
 public static volatile Throwable last;
 public static void d(Object a, Object... b) { }
 public static void e(Throwable e, Object... b) { last = e; if (System.getenv("LAB_LOG") != null) e.printStackTrace(); } }
