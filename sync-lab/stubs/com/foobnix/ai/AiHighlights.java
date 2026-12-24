package com.foobnix.ai;
public class AiHighlights { static final AiHighlights i = new AiHighlights(); public static AiHighlights get() { return i; } public String getBook() { return ""; } public void reload(String n) { }
 public static String bookName(String p) { return com.foobnix.pdf.info.ExtUtils.getFileName(p); } }
