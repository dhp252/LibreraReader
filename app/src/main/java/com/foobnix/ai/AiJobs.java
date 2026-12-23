package com.foobnix.ai;

import android.app.Activity;
import android.content.Context;
import android.graphics.RectF;
import android.widget.Toast;

import com.foobnix.android.utils.Apps;
import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.TxtUtils;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.model.BookCSS;
import com.foobnix.pdf.info.wrapper.DocumentController;
import com.foobnix.tts.TTSHighlight;

import org.ebookdroid.BookType;
import org.ebookdroid.droids.mupdf.codec.TextWord;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * AI work on the open book, off the main thread: summaries, key passages, removing them and saving
 * them into the PDF. Every job reads the book through its own {@link BookText}, reports to its
 * screen on the main thread, and stops when it is cancelled or the book is closed.
 */
public final class AiJobs {

    private static final Set<Job> running = new CopyOnWriteArraySet<>();

    private AiJobs() {
    }

    /** The open book and where the reader is in it. */
    public static class Target {
        public final String path;
        /** File name: what the book's AI data is stored under. */
        public final String name;
        public final String title;
        public final int width;
        public final int height;
        public final int fontSize;
        /** The page the reader shows, 0-based. */
        public final int page;
        public final boolean pdf;

        Target(String path, String title, int width, int height, int fontSize, int page) {
            this.path = path;
            this.name = AiHighlights.bookName(path);
            this.title = TxtUtils.isNotEmpty(title) ? title : new File(path).getName();
            this.width = width;
            this.height = height;
            this.fontSize = fontSize;
            this.page = Math.max(0, page);
            this.pdf = BookType.PDF.is(path);
        }

        public static Target of(DocumentController dc) {
            // the page and the layout the reader gives read-aloud, so pages are counted alike
            return new Target(dc.getCurrentBook().getPath(), dc.getTitle(), dc.getBookWidth(), dc.getBookHeight(),
                    BookCSS.get().fontSizeSp, dc.getCurentPageFirst1() - 1);
        }
    }

    /** TOC and page count of the book last read, with the layout they hold for. */
    private static final class Layout {
        final String key;
        final List<BookChapters.Entry> toc;
        final int pages;

        Layout(String key, List<BookChapters.Entry> toc, int pages) {
            this.key = key;
            this.toc = toc;
            this.pages = pages;
        }
    }

    private static volatile Layout layout;

    private static String layoutKey(Target t) {
        return t.path + "|" + t.width + "x" + t.height + "|" + t.fontSize;
    }

    /**
     * The chapter at the reader's page when the book was read before in the same layout, else
     * null: a saved summary then opens without reading the book again.
     */
    public static BookChapters.Range knownChapter(Target t) {
        final Layout known = layout;
        if (known == null || !known.key.equals(layoutKey(t))) {
            return null;
        }
        return BookChapters.chapterAt(known.toc, t.page, known.pages, BookChapters.BLOCK_PAGES);
    }

    /** The chapter at the reader's page; reads the book's TOC when this layout is not known yet. Off the main thread. */
    public static BookChapters.Range chapterAt(Target t) {
        final BookChapters.Range known = knownChapter(t);
        if (known != null) {
            return known;
        }
        try (BookText text = BookText.open(t.path, t.width, t.height, t.fontSize)) {
            return text == null ? null
                    : BookChapters.chapterAt(toc(t, text), t.page, text.pageCount(), BookChapters.BLOCK_PAGES);
        } catch (Exception e) {
            LOG.e(e);
            return null;
        }
    }

    /** The TOC of the book, kept for {@link #knownChapter}. */
    public static List<BookChapters.Entry> toc(Target t, BookText text) {
        final List<BookChapters.Entry> toc = text.toc();
        layout = new Layout(layoutKey(t), toc, text.pageCount());
        return toc;
    }

    /** Stops every job running in this process ("Clear AI results of all books"). */
    public static void cancelAll() {
        for (Job job : running) {
            job.cancel();
        }
    }

    /** Stops the jobs of a reader screen that is going away. */
    public static void cancelFor(Activity activity) {
        for (Job job : running) {
            if (job.activity == activity) {
                job.cancel();
            }
        }
    }

    /** The key passages run going on in the background, if any. */
    public static HighlightJob runningHighlights() {
        for (Job job : running) {
            if (job instanceof HighlightJob && !job.cancelled) {
                return (HighlightJob) job;
            }
        }
        return null;
    }

    public static class Cancelled extends Exception {
    }

    /** The task's batch is not answered yet: the task ends this run and looks again later ({@link AiWork}). */
    public static class BatchWait extends Exception {
        BatchWait(String status) {
            super(status);
        }
    }

    /** Looks at a batch within one run of its task, before the task waits between runs. */
    static final long[] BATCH_LOOKS = {15000, 30000};

    /**
     * A job on a thread of its own; its results go to the main thread while it is not cancelled.
     * Started from a reader screen it belongs to that screen; run as a task ({@link AiWork}) it
     * has none, a screen may attach to it, and a request that fails for a passing reason is asked
     * again ({@link AiRetry}).
     */
    public abstract static class Job implements AiProgress.Attachable {
        /** The reader screen it was started from, or null for a task. */
        protected final Activity activity;
        /** The application. */
        protected final Context context;
        protected final Target target;
        protected final AiSettings settings;
        /** Run as a task: no screen of its own. */
        protected final boolean background;
        protected volatile boolean cancelled;
        private volatile AiClient client;
        protected String stopReason;
        /** The activity of the screen attached to a task: its callbacks stop when it is gone. */
        private volatile Activity screenOwner;
        private volatile Steps steps;
        /** What a task's done notification says. */
        protected volatile String result;
        /** A failure the job already reported itself (then the task stops without retrying). */
        private volatile String reported;
        /** The task this job runs, or null for a screen's job. */
        private volatile AiTask task;
        /** Answers of the task's batch, by request ({@link AiBatch#customId}), taken by {@link #ask}. */
        private final Map<String, AiBatch.Answer> batched = new HashMap<>();
        private volatile AiBatchClient batchClient;
        /** This run read its batch's answers (or gave the batch up): the batch is no longer needed when it succeeds. */
        private volatile boolean batchUsed;

        protected Job(Activity activity, Target target) {
            this.activity = activity;
            this.context = activity.getApplicationContext();
            this.target = target;
            this.settings = AiSettings.load(activity);
            this.background = false;
        }

        /** A task: run by {@link AiWork} with the application, no screen. */
        protected Job(Context context, Target target) {
            this.activity = null;
            this.context = context.getApplicationContext();
            this.target = target;
            this.settings = AiSettings.load(this.context);
            this.background = true;
        }

        public void start() {
            running.add(this);
            new Thread(() -> {
                try {
                    serverFirst();
                    work();
                } catch (Cancelled e) {
                    // the screen is gone or the reader asked to stop: nothing to report
                } catch (Throwable e) {
                    LOG.e(e);
                    if (!cancelled) {
                        failed(message(e));
                    }
                } finally {
                    running.remove(this);
                }
            }, "@T AI").start();
        }

        /** How a task's run ended. */
        public static final class Outcome {
            public static final int OK = 0;
            public static final int CANCELLED = 1;
            public static final int FAILED = 2;
            /** Waits for its batch: runs again later. */
            public static final int WAITING = 3;

            public final int state;
            public final String message;
            public final boolean retryable;
            /** The job already told its screen (a failure it found itself). */
            public final boolean shown;
            /** No answer at all (offline, server out of reach): the task is held, its tries are not used up. */
            public final boolean connection;

            Outcome(int state, String message, boolean retryable, boolean shown) {
                this(state, message, retryable, shown, false);
            }

            Outcome(int state, String message, boolean retryable, boolean shown, boolean connection) {
                this.state = state;
                this.message = message;
                this.retryable = retryable;
                this.shown = shown;
                this.connection = connection;
            }
        }

        /** Runs the job in the caller's thread (a task's worker) and says how it ended. */
        public Outcome runNow() {
            running.add(this);
            try {
                serverFirst();
                work();
                if (cancelled) {
                    return new Outcome(Outcome.CANCELLED, null, false, false);
                }
                return reported != null ? new Outcome(Outcome.FAILED, reported, false, true)
                        : new Outcome(Outcome.OK, result, false, false);
            } catch (Cancelled e) {
                return new Outcome(Outcome.CANCELLED, null, false, false);
            } catch (BatchWait e) {
                return cancelled ? new Outcome(Outcome.CANCELLED, null, false, false)
                        : new Outcome(Outcome.WAITING, e.getMessage(), true, false);
            } catch (Throwable e) {
                LOG.e(e);
                return cancelled ? new Outcome(Outcome.CANCELLED, null, false, false)
                        : new Outcome(Outcome.FAILED, message(e), AiRetry.retryable(e), false, AiRetry.connectionLost(e));
            } finally {
                running.remove(this);
            }
        }

        /** What another device made for this book is pulled before the job looks for a stored result. */
        private void serverFirst() {
            if (target != null) {
                com.foobnix.webdav.ServerFirst.pull(context, target.path);
            }
        }

        public void cancel() {
            cancelled = true;
            final AiClient c = client;
            if (c != null) {
                c.cancel();
            }
            final AiBatchClient b = batchClient;
            if (b != null) {
                b.cancelCall();
            }
        }

        /** Run as this task ({@link AiWork}): it may send its requests as a batch. */
        public void setTask(AiTask task) {
            this.task = task;
        }

        public boolean batchUsed() {
            return batchUsed;
        }

        /** The task's requests may go as one batch (AiSettings: asked for, Claude). */
        protected boolean batching() {
            return background && task != null && settings.batches();
        }

        /**
         * Sends the requests the task is about to ask as one Message Batch, or picks up the batch
         * it sent in an earlier run, and takes its answers: {@link #ask} then returns them instead
         * of asking, so the job parses, places and stores them exactly as without a batch. A
         * request the batch did not answer (errored, expired, refused) is asked normally. Does
         * nothing unless {@link #batching}.
         *
         * @throws BatchWait the batch is not done yet: the task ends this run and looks again later
         */
        protected void batch(List<AiBatch.Item> items) throws IOException, Cancelled, BatchWait {
            if (!batching() || items.size() < 2) {
                return;
            }
            final Set<String> wanted = AiBatch.ids(items);
            final AiBatchState state = AiBatches.state(context, task.key());
            if (state.failed) {
                batchUsed = true;
                return;
            }
            final AiBatchClient c = new AiBatchClient(settings);
            batchClient = c;
            try {
                if (state.batchId != null && !state.covers(wanted)) {
                    // sent for other text (another layout, model or chapter list): not these answers
                    AiBatches.cancelQuietly(c, state.batchId);
                    state.reset();
                }
                AiBatch.Status s;
                try {
                    if (state.batchId == null) {
                        checkCancelled();
                        final String sending = string(R.string.ai_batch_sending, wanted.size());
                        showStatus(sending);
                        step(sending, 0, 0);
                        s = c.create(AiBatch.createBody(items, settings.model, new AiClient(settings).maxTokens()));
                        state.batchId = s.id;
                        state.ids.clear();
                        state.ids.addAll(wanted);
                        state.task.clear();
                        state.task.putAll(task.toMap());
                        state.waits = 0;
                        state.save();
                        LOG.d("AI batch: sent", s.id, wanted.size(), "requests");
                    } else {
                        s = c.get(state.batchId);
                    }
                    for (int look = 0; !s.ended() && look < BATCH_LOOKS.length; look++) {
                        final String waiting = batchWaiting(s);
                        showStatus(waiting);
                        step(waiting, Math.max(0, s.done), Math.max(0, s.total));
                        pause(BATCH_LOOKS[look]);
                        s = c.get(state.batchId);
                    }
                } catch (AiClient.AiException e) {
                    if (e.retryable || cancelled) {
                        throw e;
                    }
                    // refused (a server without batches, a batch gone): the requests are asked one by one
                    LOG.e(e, "AI batch not used");
                    state.failed = true;
                    state.save();
                    batchUsed = true;
                    return;
                } catch (org.json.JSONException | IllegalArgumentException e) {
                    LOG.e(e, "AI batch not used");
                    return;
                }
                state.polled = System.currentTimeMillis();
                if (!s.ended()) {
                    state.waits++;
                    state.save();
                    throw new BatchWait(batchWaiting(s));
                }
                if (s.resultsUrl == null) {
                    state.failed = true;
                    state.save();
                    batchUsed = true;
                    return;
                }
                showStatus(string(R.string.ai_batch_reading));
                final Map<String, AiBatch.Answer> found = new HashMap<>();
                c.results(s.resultsUrl, line -> {
                    final AiBatch.Answer a = AiBatch.answer(line);
                    if (a != null && a.usable() && wanted.contains(a.id)) {
                        found.put(a.id, a);
                    }
                });
                state.save();
                synchronized (batched) {
                    batched.putAll(found);
                }
                batchUsed = true;
                LOG.d("AI batch:", found.size(), "of", wanted.size(), "answered; the others are asked one by one");
            } finally {
                batchClient = null;
            }
        }

        private String batchWaiting(AiBatch.Status s) {
            return s.total > 0 ? string(R.string.ai_batch_waiting, s.done, s.total) : string(R.string.ai_batch_waiting_unknown);
        }

        public boolean isCancelled() {
            return cancelled;
        }

        protected abstract void work() throws Exception;

        protected abstract void failed(String message);

        /** A failure the job found itself (no text, an unreadable answer): shown, and a task stops. */
        protected final void failWith(String message) {
            reported = message;
            failed(message);
        }

        /**
         * A screen attaches to a task (or leaves it, with null). {@code owner} is its activity: when
         * that is gone, the callbacks stop reaching it.
         */
        @Override
        public void attach(Object screen, Activity owner) {
            screenOwner = owner;
            setTaskScreen(screen);
        }

        /** The job's own screen type, when {@code screen} is one (or null); tasks override this. */
        protected void setTaskScreen(Object screen) {
        }

        /** What the screen shows while the job waits or retries; tasks override this. */
        protected void showStatus(String status) {
        }

        /** A task's progress for its notification: what it does, step {@code step} of {@code steps} (0: unknown). */
        public interface Steps {
            void on(String status, int step, int steps);
        }

        public void setSteps(Steps steps) {
            this.steps = steps;
        }

        protected void step(String status, int step, int total) {
            final Steps s = steps;
            if (s != null) {
                s.on(status, step, total);
            }
        }

        /** Before a request is asked again: the screen is told; a streamed answer starts over. */
        protected void retrying(String status) {
            showStatus(status);
            step(status, 0, 0);
        }

        protected void checkCancelled() throws Cancelled {
            if (cancelled || (activity != null && Apps.isDestroyedActivity(activity))) {
                throw new Cancelled();
            }
        }

        /**
         * One request; {@code output} gets the answer as it streams, or null. A task asks again
         * after a failure that may pass (the network, a busy server), twice, with waits between.
         */
        protected String ask(String system, String user, AiClient.Output output) throws IOException, Cancelled {
            for (int failures = 1; ; failures++) {
                try {
                    return askOnce(system, user, output);
                } catch (AiClient.AiException e) {
                    final long wait = background ? AiRetry.inTaskWait(e, failures) : -1;
                    if (wait < 0) {
                        throw e;
                    }
                    LOG.d("AI task: asking again in", wait, "ms after", e.getMessage());
                    retrying(string(R.string.ai_retrying));
                    pause(wait);
                }
            }
        }

        /**
         * {@link #ask}, with the answer kept on the device ({@link MarkParts}): a run that comes back
         * (offline, killed) takes the kept answer instead of asking again.
         *
         * @param notBefore a redo's time: answers kept before it are asked again
         */
        protected String askKept(MarkParts kept, long notBefore, String system, String user) throws IOException, Cancelled {
            final MarkParts.Answer had = kept == null ? null : kept.get(system, user, settings.model, notBefore);
            if (had != null) {
                checkCancelled();
                stopReason = had.stopReason;
                return had.text;
            }
            final String answer = ask(system, user, null);
            if (kept != null) {
                try {
                    kept.put(system, user, settings.model, answer, stopReason, System.currentTimeMillis());
                } catch (IOException e) {
                    // the run goes on; only a run that comes back would ask this part again
                    LOG.e(e);
                }
            }
            return answer;
        }

        private String askOnce(String system, String user, AiClient.Output output) throws IOException, Cancelled {
            checkCancelled();
            final AiBatch.Answer fromBatch;
            synchronized (batched) {
                fromBatch = batched.isEmpty() ? null : batched.remove(AiBatch.customId(system, user));
            }
            if (fromBatch != null) {
                // answered by the task's batch
                stopReason = fromBatch.stopReason;
                if (output != null) {
                    output.onText(fromBatch.text);
                }
                return fromBatch.text;
            }
            final AiClient c = new AiClient(settings);
            client = c;
            try {
                // a cancel that came before the client was there to break the request off
                checkCancelled();
                final String answer = c.complete(system, user, output);
                stopReason = c.getStopReason();
                if (c.getUsage() != null) {
                    LOG.d("AI usage:", c.getUsage());
                }
                if ("content_filter".equals(stopReason)) {
                    throw new AiClient.AiException(string(R.string.ai_declined), true);
                }
                return answer;
            } catch (AiClient.AiException e) {
                checkCancelled();
                throw e;
            } catch (IOException e) {
                // no answer at all: the server was not reached, or the connection broke
                checkCancelled();
                throw new AiClient.AiException(string(R.string.ai_network,
                        TxtUtils.isNotEmpty(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName()), false, true,
                        AiRetry.notReached(e));
            } finally {
                client = null;
            }
        }

        /** Waits, but stops at once when cancelled. */
        private void pause(long millis) throws Cancelled {
            final long until = System.currentTimeMillis() + millis;
            while (System.currentTimeMillis() < until) {
                checkCancelled();
                try {
                    Thread.sleep(Math.min(250, Math.max(1, until - System.currentTimeMillis())));
                } catch (InterruptedException e) {
                    throw new Cancelled();
                }
            }
        }

        protected boolean wasCutOff() {
            return "max_tokens".equals(stopReason) || "length".equals(stopReason);
        }

        protected BookText open() throws IOException {
            final BookText text = BookText.open(target.path, target.width, target.height, target.fontSize);
            if (text == null) {
                throw new AiClient.AiException(string(R.string.ai_cannot_open));
            }
            return text;
        }

        protected void ui(Runnable r) {
            if (cancelled) {
                return;
            }
            if (activity != null) {
                activity.runOnUiThread(() -> {
                    if (!cancelled && !Apps.isDestroyedActivity(activity)) {
                        safely(r);
                    }
                });
                return;
            }
            AiProgress.main(() -> {
                final Activity owner = screenOwner;
                if (!cancelled && (owner == null || !Apps.isDestroyedActivity(owner))) {
                    safely(r);
                }
            });
        }

        /**
         * A screen update of a job that runs on while its screen may be going away: a dialog shown
         * or dismissed on a window that is gone (BadTokenException, "not attached to window
         * manager") is logged instead of taking the app down.
         */
        private static void safely(Runnable r) {
            try {
                r.run();
            } catch (RuntimeException e) {
                LOG.e(e);
            }
        }

        /** A message for the reader when no screen shows it: a toast from a screen's job; a task's notification says it instead. */
        protected void tell(String text) {
            if (activity != null && !Apps.isDestroyedActivity(activity)) {
                Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
            }
        }

        protected void toast(String text) {
            ui(() -> tell(text));
        }

        protected String string(int res, Object... args) {
            return context.getString(res, args);
        }

        protected String message(Throwable e) {
            if (e instanceof AiClient.AiException && ((AiClient.AiException) e).refusal
                    && !string(R.string.ai_declined).equals(e.getMessage())) {
                return string(R.string.ai_declined) + ": " + e.getMessage();
            }
            return TxtUtils.isNotEmpty(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
        }

        protected String chapterTitle(BookChapters.Range range) {
            return TxtUtils.isNotEmpty(range.title) ? range.title : string(R.string.ai_pages, range.from + 1, range.to);
        }

        /** Plain text of pages from..to into {@code plain} and {@code lengths}, both indexed by page. */
        protected void read(BookText text, int from, int to, String[] plain, int[] lengths, Progress progress) throws Cancelled {
            for (int p = from; p < to; p++) {
                checkCancelled();
                if (progress != null && (p - from) % 10 == 0) {
                    progress.on(string(R.string.ai_reading_pages, p - from + 1, to - from));
                }
                plain[p] = BookText.plain(text.body(p));
                lengths[p] = plain[p].length();
            }
        }

        /** Side matter chapters (copyright, index, ads...) out of text already read: none of the book's ideas. */
        protected static void leaveOutSide(List<BookChapters.Range> chapters, String[] plain, int[] lengths) {
            for (BookChapters.Range r : chapters) {
                if (SideMatter.isSideTitle(r.title)) {
                    for (int p = Math.max(0, r.from); p < r.to && p < plain.length; p++) {
                        plain[p] = null;
                        lengths[p] = 0;
                    }
                }
            }
        }

        protected static String join(String[] plain, int from, int to) {
            final StringBuilder out = new StringBuilder();
            for (int p = from; p < to; p++) {
                if (TxtUtils.isNotEmpty(plain[p])) {
                    if (out.length() > 0) {
                        out.append("\n\n");
                    }
                    out.append(plain[p]);
                }
            }
            return out.toString();
        }
    }

    public interface Progress {
        void on(String status);
    }

    // --- summaries ---

    /** What a summary dialog shows; called on the main thread. */
    public interface SummaryScreen {
        void onTitle(String title);

        void onStatus(String status);

        /** The final answer starts: what was shown before goes. */
        void onAnswerStart();

        void onText(String delta);

        /** @param note why it was not saved (cut off), or null */
        void onDone(AiStore.Summary summary, boolean fromStore, String note);

        void onError(String message);

        void onNeedSettings();
    }

    /** Summary of the chapter at the reader's page, or of the whole book. */
    public static class SummaryJob extends Job {
        private final boolean wholeBook;
        private final boolean regenerate;
        private volatile SummaryScreen screen;
        /** A chapter given by the caller (a study chapter), else the one at the reader's page. */
        private final BookChapters.Range given;

        public SummaryJob(Activity activity, Target target, boolean wholeBook, boolean regenerate, SummaryScreen screen) {
            this(activity, target, wholeBook, regenerate, screen, null);
        }

        public SummaryJob(Activity activity, Target target, boolean wholeBook, boolean regenerate, SummaryScreen screen,
                          BookChapters.Range given) {
            super(activity, target);
            this.wholeBook = wholeBook;
            this.regenerate = regenerate;
            this.screen = screen;
            this.given = given;
        }

        /** The task of a whole-book summary (design-2026-10-25.md): its part summaries are kept as they come. */
        public SummaryJob(android.content.Context context, Target target, boolean regenerate) {
            super(context, target);
            this.wholeBook = true;
            this.regenerate = regenerate;
            this.given = null;
        }

        @Override
        protected void setTaskScreen(Object screen) {
            this.screen = screen instanceof SummaryScreen ? (SummaryScreen) screen : null;
        }

        @Override
        protected void showStatus(String text) {
            status(text);
        }

        @Override
        protected void retrying(String status) {
            super.retrying(status);
            // what streamed before the failure goes: the answer comes again from its start
            show(SummaryScreen::onAnswerStart);
        }

        /** Something for the screen, when one is attached. */
        private void show(java.util.function.Consumer<SummaryScreen> call) {
            ui(() -> {
                final SummaryScreen s = screen;
                if (s != null) {
                    call.accept(s);
                }
            });
        }

        @Override
        protected void failed(String message) {
            show(s -> s.onError(message));
        }

        private void status(String status) {
            show(s -> s.onStatus(status));
        }

        @Override
        protected void work() throws Exception {
            if (!regenerate) {
                // a saved summary opens at once when its chapter is known without reading the book
                final BookChapters.Range known = wholeBook ? null : given != null ? given : knownChapter(target);
                final String key = wholeBook ? AiStore.BOOK : known == null ? null : known.key;
                final AiStore.Summary saved = key == null ? null : AiStore.get().load(target.name).summary(key);
                if (saved != null) {
                    final String title = wholeBook ? target.title : chapterTitle(known);
                    show(s -> {
                        s.onTitle(title);
                        s.onDone(saved, true, null);
                    });
                    return;
                }
            }
            status(string(R.string.ai_reading_book));
            try (BookText text = open()) {
                final int pages = text.pageCount();
                final List<BookChapters.Entry> toc = toc(target, text);
                final BookChapters.Range range = wholeBook
                        ? new BookChapters.Range(0, pages, target.title, AiStore.BOOK)
                        : given != null ? given : BookChapters.chapterAt(toc, target.page, pages, BookChapters.BLOCK_PAGES);
                final String title = wholeBook ? target.title : chapterTitle(range);
                show(s -> s.onTitle(title));

                if (!regenerate) {
                    final AiStore.Summary saved = AiStore.get().load(target.name).summary(range.key);
                    if (saved != null) {
                        show(s -> s.onDone(saved, true, null));
                        return;
                    }
                }
                if (!settings.isReady()) {
                    show(SummaryScreen::onNeedSettings);
                    return;
                }

                final String[] plain = new String[pages];
                final int[] lengths = new int[pages];
                read(text, range.from, range.to, plain, lengths, this::status);
                if (wholeBook) {
                    leaveOutSide(BookChapters.chaptersOrBlocks(toc, pages, BookChapters.BLOCK_PAGES), plain, lengths);
                }
                final long total = BookChapters.length(lengths, range.from, range.to);
                if (total == 0) {
                    failWith(string(R.string.ai_no_text));
                    return;
                }

                final String system = AiPrompts.withMaster(settings.masterPrompt, AiPrompts.summarySystem(settings.answerLanguage));
                final AiClient.Output stream = delta -> show(s -> s.onText(delta));
                final String answer;
                if (total <= settings.maxChars) {
                    final String all = join(plain, range.from, range.to);
                    status(string(R.string.ai_writing));
                    show(SummaryScreen::onAnswerStart);
                    answer = ask(system, wholeBook ? AiPrompts.bookSummary(target.title, all)
                            : AiPrompts.chapterSummary(target.title, title, all), stream);
                } else {
                    // too long for one request: the parts first, then their summaries into one
                    final List<BookChapters.Range> chapters = wholeBook
                            ? BookChapters.chaptersOrBlocks(toc, pages, BookChapters.BLOCK_PAGES)
                            : Collections.singletonList(range);
                    final List<BookChapters.Range> parts = BookChapters.parts(chapters, lengths, settings.maxChars);
                    // a whole book's parts are kept as they come: a run broken off goes on from the next one
                    final AiParts kept = wholeBook ? AiParts.open(AiParts.folder(context), target.name,
                            AiParts.key(target, settings.model, settings.maxChars, parts.size())) : null;
                    if (wholeBook && batching()) {
                        // the parts not kept yet as one batch (AiSettings.useBatch); asked below as always
                        final List<AiBatch.Item> items = new ArrayList<>();
                        for (int i = 0; i < parts.size(); i++) {
                            if (kept == null || kept.get(i) == null) {
                                final BookChapters.Range part = parts.get(i);
                                items.add(new AiBatch.Item(system, AiPrompts.partSummary(target.title, part.title,
                                        join(plain, part.from, part.to))));
                            }
                        }
                        batch(items);
                    }
                    List<String> summaries = new ArrayList<>();
                    for (int i = 0; i < parts.size(); i++) {
                        final String done = kept == null ? null : kept.get(i);
                        if (done != null) {
                            summaries.add(done);
                            continue;
                        }
                        status(string(R.string.ai_summarizing_part, i + 1, parts.size()));
                        step(string(R.string.ai_summarizing_part, i + 1, parts.size()), i + 1, parts.size());
                        final BookChapters.Range part = parts.get(i);
                        final String summary = ask(system, AiPrompts.partSummary(target.title, part.title,
                                join(plain, part.from, part.to)), null);
                        summaries.add(summary);
                        if (kept != null) {
                            kept.put(i, summary);
                        }
                    }
                    while (summaries.size() > 1 && length(summaries) > settings.maxChars) {
                        final List<String> condensed = condense(system, summaries);
                        if (condensed.size() >= summaries.size()) {
                            break;
                        }
                        summaries = condensed;
                    }
                    status(string(R.string.ai_writing));
                    show(SummaryScreen::onAnswerStart);
                    answer = ask(system, AiPrompts.joinSummaries(target.title,
                            wholeBook ? AiPrompts.BOOK_TASK : AiPrompts.CHAPTER_TASK, summaries), stream);
                }

                final AiStore.Summary summary = new AiStore.Summary(range.key, title, answer.trim(),
                        settings.model, System.currentTimeMillis());
                if (wasCutOff()) {
                    result = string(R.string.ai_cut_off);
                    show(s -> s.onDone(summary, false, string(R.string.ai_cut_off)));
                    return;
                }
                AiHighlights.get().set(target.name, AiStore.get().update(target.name, book -> book.putSummary(summary)));
                if (wholeBook) {
                    AiParts.open(AiParts.folder(context), target.name, "").clear();
                }
                result = string(R.string.ai_task_summary_done);
                show(s -> s.onDone(summary, false, null));
            }
        }

        /** Groups of summaries that fit in one request, each group summarized into one. */
        private List<String> condense(String system, List<String> summaries) throws IOException, Cancelled {
            final List<String> out = new ArrayList<>();
            List<String> group = new ArrayList<>();
            long size = 0;
            for (String s : summaries) {
                if (!group.isEmpty() && size + s.length() > settings.maxChars) {
                    out.add(group.size() == 1 ? group.get(0)
                            : ask(system, AiPrompts.joinSummaries(target.title, AiPrompts.PARTS_TASK, group), null));
                    group = new ArrayList<>();
                    size = 0;
                }
                group.add(s);
                size += s.length();
            }
            if (!group.isEmpty()) {
                out.add(group.size() == 1 ? group.get(0)
                        : ask(system, AiPrompts.joinSummaries(target.title, AiPrompts.PARTS_TASK, group), null));
            }
            return out;
        }

        private static long length(List<String> texts) {
            long n = 0;
            for (String t : texts) {
                n += t.length();
            }
            return n;
        }
    }

    // --- key passages ---

    /** What the key passages progress shows; called on the main thread. */
    public interface HighlightScreen {
        void onStatus(String status);

        void onFinished(String message);

        void onError(String message);

        void onNeedSettings();
    }

    /** Text of a chapter asked for its ideas at once: a model lists fewer of them from longer text. */
    static final int IDEAS_PART_CHARS = 20000;

    /**
     * Key passages of the chapter at the reader's page, or of every chapter not marked yet: every
     * idea, marked by its key sentences and must-read paragraphs (IdeaMarks).
     */
    public static class HighlightJob extends Job {
        private final boolean wholeBook;
        private volatile HighlightScreen screen;
        private volatile String status = "";
        /** A chapter given by the caller (a study chapter), else the one at the reader's page. */
        private final BookChapters.Range given;
        /** Whole book done again: chapters marked before this time are redone; 0 = only those not done. */
        private final long redoBefore;

        public HighlightJob(Activity activity, Target target, boolean wholeBook, HighlightScreen screen) {
            this(activity, target, wholeBook, screen, null);
        }

        public HighlightJob(Activity activity, Target target, boolean wholeBook, HighlightScreen screen,
                            BookChapters.Range given) {
            super(activity, target);
            this.wholeBook = wholeBook;
            this.screen = screen;
            this.given = given;
            this.redoBefore = 0;
        }

        /** The task of a key passages run (design-2026-10-25.md). */
        public HighlightJob(android.content.Context context, Target target, boolean wholeBook, BookChapters.Range given,
                            long redoBefore) {
            super(context, target);
            this.wholeBook = wholeBook;
            this.given = given;
            this.redoBefore = redoBefore;
        }

        public String getStatus() {
            return status;
        }

        /** The progress is shown again (or hidden with null): the run goes on either way. */
        public void setScreen(HighlightScreen screen) {
            this.screen = screen;
        }

        @Override
        protected void setTaskScreen(Object screen) {
            setScreen(screen instanceof HighlightScreen ? (HighlightScreen) screen : null);
            if (this.screen != null && !status.isEmpty()) {
                status(status);
            }
        }

        @Override
        protected void showStatus(String text) {
            status(text);
        }

        private void status(String text) {
            status = text;
            ui(() -> {
                final HighlightScreen s = screen;
                if (s != null) {
                    s.onStatus(text);
                }
            });
        }

        private void finished(String message) {
            result = message;
            ui(() -> {
                final HighlightScreen s = screen;
                if (s != null) {
                    s.onFinished(message);
                } else {
                    tell(message);
                }
            });
        }

        @Override
        protected void failed(String message) {
            ui(() -> {
                final HighlightScreen s = screen;
                if (s != null) {
                    s.onError(message);
                } else {
                    tell(message);
                }
            });
        }

        @Override
        protected void work() throws Exception {
            if (!settings.isReady()) {
                ui(() -> {
                    final HighlightScreen s = screen;
                    if (s != null) {
                        s.onNeedSettings();
                    }
                });
                return;
            }
            status(string(R.string.ai_reading_book));
            try (BookText text = open()) {
                final int pages = text.pageCount();
                final List<BookChapters.Entry> toc = toc(target, text);
                final List<BookChapters.Range> todo = new ArrayList<>();
                final List<BookChapters.Range> all = BookChapters.chaptersOrBlocks(toc, pages, BookChapters.BLOCK_PAGES);
                int doneBefore = 0;
                int markedBefore = 0;
                final AiStore.Book saved = rememberChapters(all);
                if (wholeBook) {
                    for (BookChapters.Range chapter : all) {
                        if (SideMatter.isSideTitle(chapter.title)) {
                            leaveOut(chapter);
                            continue;
                        }
                        // key passages from before ideas are done again; on a redo, all done before it
                        final AiStore.Chapter had = saved.chapter(chapter.key);
                        final boolean redo = redoBefore > 0 && (had == null || had.time < redoBefore);
                        if (redo || !saved.isDone(chapter.key)) {
                            todo.add(chapter);
                        }
                    }
                    if (todo.isEmpty()) {
                        finished(string(R.string.ai_all_done));
                        return;
                    }
                    // the chapters done before count, so a run that comes back goes on from "9 of 20",
                    // not "1 of 12" (DHP 2026-12-17: it looked as if it started over)
                    for (BookChapters.Range chapter : all) {
                        if (SideMatter.isSideTitle(chapter.title) || todo.contains(chapter)) {
                            continue;
                        }
                        doneBefore++;
                        final AiStore.Chapter had = saved.chapter(chapter.key);
                        if (had != null) {
                            markedBefore += had.ideas.size() - had.notLocated();
                        }
                    }
                } else {
                    final BookChapters.Range chapter = given != null ? given
                            : BookChapters.chapterAt(toc, target.page, pages, BookChapters.BLOCK_PAGES);
                    if (SideMatter.isSideTitle(chapter.title)) {
                        leaveOut(chapter);
                        finished(string(R.string.ai_side_matter, chapter.title));
                        return;
                    }
                    todo.add(chapter);
                }

                // the reader's goal decides whether "apply" is asked for (AiCategory)
                final String goal = AiStore.get().load(target.name).goal;
                final boolean hasGoal = goal != null && !goal.trim().isEmpty();
                final String system = AiPrompts.withMaster(settings.masterPrompt, AiPrompts.ideasSystem(hasGoal, settings.answerLanguage));
                final String repairSystem = AiPrompts.withMaster(settings.masterPrompt, AiPrompts.repairSystem());
                int marked = 0;
                int notLocated = 0;
                int chapters = 0;
                int withoutText = 0;
                boolean anyCutOff = false;
                final String[] plain = new String[pages];
                final int[] lengths = new int[pages];
                final String goalText = hasGoal ? goal : "";
                final int partChars = Math.min(settings.maxChars, IDEAS_PART_CHARS);
                // the answers this book's run got inside the chapter it was in, when it was broken off
                final MarkParts kept = MarkParts.open(MarkParts.folder(AiParts.folder(context)), target.name);
                // pages read ahead for a batch: their words, so they are not read twice
                final Map<Integer, List<String>> readAhead = new HashMap<>();
                if (wholeBook && batching()) {
                    // every chapter's idea requests as one batch (AiSettings.useBatch); the loop
                    // below asks, parses and places them as always, the repairs one by one
                    final List<AiBatch.Item> items = new ArrayList<>();
                    for (BookChapters.Range chapter : todo) {
                        status(string(R.string.ai_reading_book));
                        for (int p = Math.max(0, chapter.from); p < chapter.to && p < pages; p++) {
                            checkCancelled();
                            final TextWord[][] page = text.body(p);
                            readAhead.put(p, BookText.words(page));
                            plain[p] = BookText.plain(page);
                            lengths[p] = plain[p].length();
                        }
                        for (BookChapters.Range part : BookChapters.parts(Collections.singletonList(chapter), lengths, partChars)) {
                            // every request, also one kept (MarkParts): the batch's set stays the same
                            // from run to run, so a batch sent before still covers it
                            items.add(new AiBatch.Item(system, ideasRequest(chapter, part, plain, goalText)));
                        }
                    }
                    batch(items);
                }
                for (int i = 0; i < todo.size(); i++) {
                    final BookChapters.Range chapter = todo.get(i);
                    status(string(R.string.ai_chapter_progress, doneBefore + i + 1, doneBefore + todo.size(),
                            markedBefore + marked));
                    step(status, doneBefore + i + 1, doneBefore + todo.size());

                    final List<String> words = new ArrayList<>();
                    final List<Integer> wordPage = new ArrayList<>();
                    for (int p = chapter.from; p < chapter.to; p++) {
                        checkCancelled();
                        List<String> pageWords = readAhead.remove(p);
                        if (pageWords == null || plain[p] == null) {
                            final TextWord[][] page = text.body(p);
                            pageWords = BookText.words(page);
                            plain[p] = BookText.plain(page);
                            lengths[p] = plain[p].length();
                        }
                        for (String w : pageWords) {
                            words.add(w);
                            wordPage.add(p);
                        }
                    }
                    if (BookChapters.length(lengths, chapter.from, chapter.to) == 0) {
                        withoutText++;
                        nothingToMark(chapter);
                        continue;
                    }

                    // every idea of each part, with its anchors (design-2026-10-21-layered-marks.md)
                    final List<BookChapters.Range> parts = BookChapters.parts(Collections.singletonList(chapter), lengths,
                            partChars);
                    final List<List<AiPrompts.Idea>> partIdeas = new ArrayList<>();
                    boolean cutOff = false;
                    for (BookChapters.Range part : parts) {
                        final AiPrompts.Ideas answer = AiPrompts.parseIdeas(askKept(kept, redoBefore, system,
                                ideasRequest(chapter, part, plain, goalText)));
                        cutOff |= answer.cutOff || wasCutOff();
                        final List<AiPrompts.Idea> ideas = new ArrayList<>();
                        for (AiPrompts.Idea idea : answer.ideas) {
                            // without a goal there is nothing to judge "apply" against
                            if (idea.category != AiCategory.APPLY || hasGoal) {
                                ideas.add(idea);
                            }
                        }
                        partIdeas.add(ideas);
                    }
                    final List<AiPrompts.Idea> ideas = IdeaMarks.join(partIdeas);
                    final IdeaMarks.Placed placed = IdeaMarks.place(words, wordPage, ideas);

                    // one more try, part by part, for the ideas none of whose quotes are in the book
                    int first = 0;
                    for (int k = 0; k < parts.size(); k++) {
                        final List<AiPrompts.Idea> missing = IdeaMarks.unmarked(ideas.subList(first, first + partIdeas.get(k).size()), placed);
                        first += partIdeas.get(k).size();
                        if (missing.isEmpty()) {
                            continue;
                        }
                        status(string(R.string.ai_ideas_finding, doneBefore + i + 1, doneBefore + todo.size(), missing.size()));
                        final BookChapters.Range part = parts.get(k);
                        IdeaMarks.repair(placed, words, wordPage, missing, AiPrompts.parseRepair(askKept(kept, redoBefore,
                                repairSystem, AiPrompts.repair(target.title, chapterTitle(chapter), join(plain, part.from, part.to), missing))));
                    }
                    for (int p = chapter.from; p < chapter.to; p++) {
                        plain[p] = null;
                    }
                    if (ideas.isEmpty()) {
                        anyCutOff |= cutOff;
                        if (!cutOff) {
                            nothingToMark(chapter);
                        }
                        kept.clear();
                        continue;
                    }
                    checkCancelled();
                    final AiStore.Chapter done = IdeaMarks.chapter(chapter.key, chapter.title, settings.model,
                            System.currentTimeMillis(), ideas, placed, wordPage, cutOff);
                    final AiStore.Book book = AiStore.get().update(target.name, b -> b.putChapter(done));
                    AiHighlights.get().set(target.name, book);
                    // the chapter is stored: what was kept of it on the way goes
                    kept.clear();
                    marked += ideas.size() - done.notLocated();
                    notLocated += done.notLocated();
                    anyCutOff |= cutOff;
                    chapters++;
                }

                final StringBuilder message = new StringBuilder(marked == 0
                        ? string(R.string.ai_highlights_none)
                        : string(R.string.ai_highlights_done, marked, chapters));
                if (notLocated > 0) {
                    message.append(' ').append(string(R.string.ai_ideas_not_located, notLocated));
                }
                if (anyCutOff) {
                    message.append(' ').append(string(R.string.ai_ideas_cut_off));
                }
                if (withoutText > 0) {
                    message.append(' ').append(string(R.string.ai_chapters_without_text, withoutText));
                }
                finished(message.toString());
            }
        }

        /** The request for the ideas of a part of a chapter: the same text with or without a batch. */
        private String ideasRequest(BookChapters.Range chapter, BookChapters.Range part, String[] plain, String goal) {
            return AiPrompts.ideas(target.title, chapterTitle(chapter), join(plain, part.from, part.to), goal);
        }

        /** The book's chapters as this layout counts them, for "every chapter is done" (the menu's ✓). */
        private AiStore.Book rememberChapters(List<BookChapters.Range> all) throws IOException {
            final List<String> keys = new ArrayList<>();
            for (BookChapters.Range r : all) {
                keys.add(r.key);
            }
            final AiStore.Book book = AiStore.get().load(target.name);
            if (book.chapterKeys.equals(keys)) {
                return book;
            }
            final AiStore.Book changed = AiStore.get().update(target.name, b -> {
                b.chapterKeys.clear();
                b.chapterKeys.addAll(keys);
            });
            AiHighlights.get().set(target.name, changed);
            return changed;
        }

        /** Side matter is never marked: marks it got before go, and a whole-book run passes it from now on. */
        private void leaveOut(BookChapters.Range chapter) throws IOException {
            final AiStore.Book saved = AiStore.get().load(target.name);
            if (saved.chapter(chapter.key) == null && saved.emptyKeys.contains(chapter.key)) {
                return;
            }
            final AiStore.Book book = AiStore.get().update(target.name, b -> {
                b.removeChapter(chapter.key);
                if (!b.emptyKeys.contains(chapter.key)) {
                    b.emptyKeys.add(chapter.key);
                }
            });
            AiHighlights.get().set(target.name, book);
        }

        /** A chapter without text, or without an idea: a whole-book run passes it from now on. */
        private void nothingToMark(BookChapters.Range chapter) throws IOException {
            final AiStore.Book book = AiStore.get().update(target.name, b -> {
                if (!b.emptyKeys.contains(chapter.key)) {
                    b.emptyKeys.add(chapter.key);
                }
            });
            AiHighlights.get().set(target.name, book);
        }
    }

    // --- removing, saving into the PDF ---

    /** Removes the AI highlights of the chapter at the reader's page, or of the whole book. */
    public static class RemoveJob extends Job {
        private final boolean wholeBook;

        public RemoveJob(Activity activity, Target target, boolean wholeBook) {
            super(activity, target);
            this.wholeBook = wholeBook;
        }

        @Override
        protected void failed(String message) {
            toast(message);
        }

        @Override
        protected void work() throws Exception {
            final AiStore.Book book;
            if (wholeBook) {
                book = AiStore.get().update(target.name, b -> {
                    b.highlights.clear();
                    b.emptyKeys.clear();
                });
            } else {
                final String key;
                try (BookText text = open()) {
                    key = BookChapters.chapterAt(toc(target, text), target.page, text.pageCount(), BookChapters.BLOCK_PAGES).key;
                }
                book = AiStore.get().update(target.name, b -> {
                    b.removeChapter(key);
                    b.emptyKeys.remove(key);
                });
            }
            AiHighlights.get().set(target.name, book);
            toast(string(R.string.ai_removed));
        }
    }

    /**
     * Turns the AI highlights into highlight annotations of the PDF, in the AI color. What went
     * into the PDF is no longer drawn by Yggdrasil; its chapters stay known as done.
     */
    public static class SaveIntoPdfJob extends Job {
        private final DocumentController dc;

        public SaveIntoPdfJob(Activity activity, DocumentController dc) {
            super(activity, Target.of(dc));
            this.dc = dc;
        }

        @Override
        protected void failed(String message) {
            toast(message);
        }

        @Override
        protected void work() throws Exception {
            final AiStore.Book data = AiStore.get().load(target.name);
            final Map<Integer, List<String>> keysByPage = new TreeMap<>();
            final Map<String, AiCategory> categoryOf = new HashMap<>();
            for (AiStore.Chapter chapter : data.highlights) {
                for (AiStore.Quote quote : chapter.quotes) {
                    final String key = QuoteMatcher.key(quote.text);
                    if (key != null && quote.page >= 0) {
                        categoryOf.put(key, quote.category);
                        // a quote may run over to the next page
                        add(keysByPage, quote.page, key);
                        add(keysByPage, quote.page + 1, key);
                    }
                }
            }
            if (keysByPage.isEmpty()) {
                toast(string(R.string.ai_no_highlights));
                return;
            }
            final Set<String> placed = new HashSet<>();
            try (BookText text = open()) {
                for (Map.Entry<Integer, List<String>> entry : keysByPage.entrySet()) {
                    checkCancelled();
                    final int page = entry.getKey();
                    if (page >= text.pageCount()) {
                        continue;
                    }
                    final List<TextWord> words = TTSHighlight.words(text.text(page));
                    final List<String> strings = new ArrayList<>(words.size());
                    for (TextWord w : words) {
                        strings.add(w.getWord());
                    }
                    final QuoteMatcher.Words pageWords = new QuoteMatcher.Words(strings);
                    // one highlight per category color on the page
                    final Map<AiCategory, List<RectF>> lines = new EnumMap<>(AiCategory.class);
                    for (String key : entry.getValue()) {
                        for (int[] range : QuoteMatcher.onPage(pageWords, Collections.singletonList(key))) {
                            final AiCategory category = categoryOf.get(key);
                            List<RectF> list = lines.get(category);
                            if (list == null) {
                                list = new ArrayList<>();
                                lines.put(category, list);
                            }
                            list.addAll(BookText.lines(words.subList(range[0], range[1] + 1)));
                            placed.add(key);
                        }
                    }
                    for (Map.Entry<AiCategory, List<RectF>> category : lines.entrySet()) {
                        final int color = category.getKey().color;
                        final List<RectF> rects = category.getValue();
                        ui(() -> dc.addHighlightLines(page, rects, color));
                    }
                }
            }
            checkCancelled();
            final AiStore.Book book = AiStore.get().update(target.name, b -> {
                for (AiStore.Chapter chapter : new ArrayList<>(b.highlights)) {
                    final List<AiStore.Quote> left = new ArrayList<>();
                    for (AiStore.Quote quote : chapter.quotes) {
                        if (!placed.contains(QuoteMatcher.key(quote.text))) {
                            left.add(quote);
                        }
                    }
                    b.putChapter(chapter.withQuotes(left));
                }
            });
            AiHighlights.get().set(target.name, book);
            final int count = placed.size();
            ui(() -> {
                dc.saveAnnotationsToFile();
                tell(string(R.string.ai_saved_into_pdf, count));
            });
        }

        private static void add(Map<Integer, List<String>> map, int page, String key) {
            List<String> keys = map.get(page);
            if (keys == null) {
                keys = new ArrayList<>();
                map.put(page, keys);
            }
            if (!keys.contains(key)) {
                keys.add(key);
            }
        }
    }
}
