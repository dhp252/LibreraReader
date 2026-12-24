package com.foobnix.pdf.info;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
public class AppsConfig {
    public static final boolean IS_LOG = false;
    public static final String MUPDF_FZ_VERSION = "";
    /**
     * The app's one-thread queue, shared by profile writes, page images and book opening. The lab
     * decides when it gets to its work: a write can wait behind a page being drawn.
     */
    public static final Queue queue = new Queue();
    public static final ExecutorService executorServiceSingle = queue;

    public static class Queue extends AbstractExecutorService {
        private final Deque<Runnable> waiting = new ArrayDeque<>();
        /** true: work waits for {@link #run()}. */
        public volatile boolean busy;
        public void execute(Runnable r) {
            synchronized (waiting) { waiting.add(r); }
            if (!busy) run();
        }
        public void run() {
            while (true) {
                final Runnable r;
                synchronized (waiting) { r = waiting.poll(); }
                if (r == null) return;
                r.run();
            }
        }
        public void shutdown() { }
        public List<Runnable> shutdownNow() { return Collections.emptyList(); }
        public boolean isShutdown() { return false; }
        public boolean isTerminated() { return false; }
        public boolean awaitTermination(long t, TimeUnit u) { return true; }
    }
}
