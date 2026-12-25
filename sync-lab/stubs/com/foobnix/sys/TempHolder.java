package com.foobnix.sys;
public class TempHolder { static final TempHolder i = new TempHolder(); public static volatile int listHash; public int pageDelta; public static TempHolder get() { return i; } }
