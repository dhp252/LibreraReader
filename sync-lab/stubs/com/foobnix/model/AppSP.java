package com.foobnix.model;
public class AppSP { static final AppSP i = new AppSP(); public static AppSP get() { return i; }
 public static java.io.File root; public String currentProfile = "Yggdrasil", profileChosen = ""; public boolean autoProfile, isCrop, isDouble, isCut, isDoubleCoverAlone, isRTL; public Boolean isLocked;
 public String hypenLang = ""; public void init(android.content.Context c) { } public void save() { } public String getRootPath(android.content.Context c) { return root.getPath(); } }
