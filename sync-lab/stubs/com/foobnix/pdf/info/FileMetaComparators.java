package com.foobnix.pdf.info;
import com.foobnix.dao2.FileMeta; import com.foobnix.model.SimpleMeta; import java.util.Comparator;
public class FileMetaComparators { public static Comparator<FileMeta> BY_DATE = (a, b) -> 0, BY_SYNC_DATE = (a, b) -> 0;
 public static Comparator<SimpleMeta> BY_DATE_SIMPLE_META = (a, b) -> Long.compare(a.time, b.time), SIMPLE_META_BY_TIME = BY_DATE_SIMPLE_META; }
