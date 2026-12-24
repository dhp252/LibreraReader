package com.foobnix.dao2;
public class FileMeta { private String path; private Float p; private Long t; public FileMeta() { } public FileMeta(String s) { path = s; }
 public String getPath() { return path; } public Float getIsRecentProgress() { return p; } public void setIsRecentProgress(Float f) { p = f; } public Long getIsRecentTime() { return t; } public void setIsRecentTime(Long l) { t = l; }
 public void setIsStar(Boolean b) { } public void setIsStarTime(Long l) { } public void setIsSearchBook(Boolean b) { } public void setCusType(Integer i) { } public void setIsRecent(Boolean b) { } public void setPathTxt(String s) { } public String getTitle() { return ""; } }
