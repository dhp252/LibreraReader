package android.os;
import java.util.ArrayDeque;
import java.util.Deque;
/** The main thread's queue: run by the lab when it chooses. Delayed work is dropped (the lab has no waiting). */
public class Handler {
    private static final Deque<Runnable> QUEUE = new ArrayDeque<>();
    public Handler() { }
    public Handler(Looper l) { }
    public final boolean post(Runnable r) { synchronized (QUEUE) { QUEUE.add(r); } return true; }
    public final boolean postDelayed(Runnable r, long ms) { return true; }
    public final void removeCallbacks(Runnable r) { }
    public final void removeCallbacksAndMessages(Object token) { }
    public static void runPosted() {
        while (true) {
            final Runnable r;
            synchronized (QUEUE) { r = QUEUE.poll(); }
            if (r == null) return;
            r.run();
        }
    }
}
