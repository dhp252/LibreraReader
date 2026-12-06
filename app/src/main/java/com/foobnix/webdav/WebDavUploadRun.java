package com.foobnix.webdav;

import java.util.List;

/**
 * One go of the WebDAV tab's Upload button: the planned files ({@link WebDavUploadPlan#targets})
 * sent one after the other, counted, and stoppable. A file that fails does not stop the rest.
 * <p>
 * Free of Android types, so it is tested on the JVM. The sending itself is a {@link Sender}
 * given by the caller.
 */
public final class WebDavUploadRun {

    /** Sends one file; an exception says why it could not. */
    public interface Sender {
        void send(WebDavUploadPlan.Target target, WebDavClient.Cancel cancel) throws Exception;
    }

    /** Told before each file, on the thread of {@link #run}. */
    public interface Listener {
        /** @param number 1 for the first file */
        void sending(int number, int total, String name);
    }

    /** How a run ended. */
    public static final class Summary {
        public final int total;
        public int done;
        public int failed;
        /** Files whose name was taken after all: the folder changed since it was looked at. Left alone. */
        public int taken;
        /** The reader stopped it before the last file. */
        public boolean stopped;
        /** Why the last failed file failed; null when none did. */
        public String lastError;

        Summary(int total) {
            this.total = total;
        }
    }

    private volatile boolean cancelled;

    /** Stops the run: the file being copied is dropped, the ones after it are not started. */
    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public Summary run(List<WebDavUploadPlan.Target> targets, Sender sender, Listener listener) {
        final Summary summary = new Summary(targets.size());
        for (int i = 0; i < targets.size(); i++) {
            if (cancelled) {
                summary.stopped = true;
                break;
            }
            final WebDavUploadPlan.Target target = targets.get(i);
            if (listener != null) {
                listener.sending(i + 1, targets.size(), target.name);
            }
            try {
                sender.send(target, this::isCancelled);
                summary.done++;
            } catch (FolderSync.NameTaken e) {
                summary.taken++;
            } catch (Exception e) {
                if (cancelled) {
                    // the copy was cut short by Stop: not a failure
                    summary.stopped = true;
                    break;
                }
                summary.failed++;
                summary.lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }
        }
        return summary;
    }
}
