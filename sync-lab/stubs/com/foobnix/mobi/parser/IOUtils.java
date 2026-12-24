package com.foobnix.mobi.parser;
public class IOUtils { public static void copy(java.io.InputStream i, java.io.OutputStream o) throws java.io.IOException { i.transferTo(o); } public static void copyClose(java.io.InputStream i, java.io.OutputStream o) throws java.io.IOException { i.transferTo(o); i.close(); o.close(); } }
