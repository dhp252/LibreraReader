package com.foobnix.webdav;
import java.io.IOException;
public class WebDavClient {
  public static final int PRECONDITION_FAILED=412;
  public static class Entry { public final String path; public final boolean directory; public final long size,lastModified; public final String etag;
    public Entry(String p,boolean d,long s,long m,String e){path=p;directory=d;size=s;lastModified=m;etag=e;}
    public String toString(){return (directory?"[dir] ":"")+path+" "+size+" "+lastModified+" "+etag;} public String getName(){int i=path.lastIndexOf('/');return i<0?path:path.substring(i+1);} }
  public static class WebDavException extends IOException { public final int code; public WebDavException(int c,String m){super(c+" "+m);code=c;} }
  public interface Cancel { boolean isCancelled(); default void onAbortable(Runnable a){} }
  public interface Progress { void onProgress(long read,long total); }
  static String trimSlashes(String s){if(s==null)return "";int a=0,b=s.length();while(a<b&&s.charAt(a)=='/')a++;while(b>a&&s.charAt(b-1)=='/')b--;return s.substring(a,b);}
}
