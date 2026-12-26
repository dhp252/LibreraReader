package web;

import com.foobnix.ai.AiDoor;
import com.foobnix.ai.AiPrompts;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.BookChapters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One run of an AI job: what it is given, and the answers it has so far. A job is plain code that asks and goes
 * on with the answer. The answer comes from the web app, later: until then the job stops at its question, and
 * it is run again from its start once the answer is there.
 */
final class Asking {

    /** A question without an answer yet. */
    static final class Need extends RuntimeException {
        final JSONObject question;

        Need(JSONObject question) {
            this.question = question;
        }
    }

    /** The job ends without a result, for a reason the web app has words for. */
    static final class Fail extends RuntimeException {
        final String why;

        Fail(String why) {
            this.why = why;
        }
    }

    final JSONObject in;
    private final JSONArray answers;
    private int asked;
    /** The last answer stopped at the model's limit. */
    boolean cut;

    /** The reader's settings, and the book. */
    final String language;
    final String model;
    final String title;
    final String author;
    final int maxChars;
    final long now;
    final AiStore.Book ai;
    /** The chapter the job is about; null for one about the whole book. */
    final BookChapters.Range chapter;
    /** The text of each page of the book, empty where it was not read. */
    final String[] plain;
    final int[] lengths;
    /** The words of the pages read, in order, and the page each is on. */
    final List<String> words = new ArrayList<>();
    final List<Integer> wordPage = new ArrayList<>();

    Asking(JSONObject in, JSONArray answers) {
        this.in = in;
        this.answers = answers;
        language = in.optString("language");
        model = in.getString("model");
        title = in.optString("title");
        author = in.optString("author");
        maxChars = in.getInt("maxChars");
        now = in.getLong("now");
        ai = AiDoor.book(in.optString("ai"));
        final JSONArray c = in.optJSONArray("chapter");
        chapter = c == null ? null : new BookChapters.Range(c.getInt(0), c.getInt(1), c.getString(2), c.getString(3));
        plain = new String[in.getInt("pages")];
        Arrays.fill(plain, "");
        lengths = new int[plain.length];
        final JSONArray text = in.optJSONArray("text");
        for (int i = 0; text != null && i < text.length(); i++) {
            final JSONObject page = text.getJSONObject(i);
            final int p = page.getInt("page");
            plain[p] = page.getString("plain");
            lengths[p] = plain[p].length();
            final JSONArray own = page.optJSONArray("words");
            for (int w = 0; own != null && w < own.length(); w++) {
                words.add(own.getString(w));
                wordPage.add(p);
            }
        }
    }

    /**
     * The model's answer to a question.
     *
     * @param step what to tell the reader meanwhile: {"does": a name, "n", "of"}; "shown" when the answer is to be shown as it comes
     */
    String ask(String system, String user, JSONObject step) {
        if (asked >= answers.length()) {
            throw new Need(step.put("system", AiPrompts.withMaster(in.optString("master"), system)).put("user", user));
        }
        final JSONObject answer = answers.getJSONObject(asked++);
        cut = answer.optBoolean("cut");
        return answer.getString("text");
    }

    static JSONObject step(String does) {
        return new JSONObject().put("does", does);
    }

    static JSONObject step(String does, int n, int of) {
        return step(does).put("n", n).put("of", of);
    }

    /** An item of the book's assist file, or of the library's; null when there is none. */
    JSONObject item(String name) {
        final JSONObject items = in.optJSONObject("items");
        return items == null ? null : items.optJSONObject(name);
    }

    String chapterTitle() {
        return chapter.title.isEmpty() ? "Pages " + (chapter.from + 1) + "–" + chapter.to : chapter.title;
    }

    /** The text of some pages, an empty line between them. */
    String text(int from, int to) {
        final StringBuilder out = new StringBuilder();
        for (int p = from; p < to; p++) {
            if (!plain[p].isEmpty()) {
                if (out.length() > 0) {
                    out.append("\n\n");
                }
                out.append(plain[p]);
            }
        }
        return out.toString();
    }

    /**
     * The chapter from its first page on, as the requests with a limit send it: pages until {@code max}, the last one cut there.
     *
     * @param min less than this is not worth asking about
     */
    String start(int min, int max) {
        int to = chapter.from;
        long size = 0;
        for (; to < chapter.to && size < max; to++) {
            size += lengths[to] == 0 ? 0 : lengths[to] + (size > 0 ? 2 : 0);
        }
        final String text = text(chapter.from, to);
        if (text.length() < min) {
            throw new Fail("short");
        }
        forget(to);
        return text.length() > max ? text.substring(0, max) : text;
    }

    /** No quote is looked for on this page or after it: it was not sent. */
    void forget(int page) {
        int keep = 0;
        while (keep < words.size() && wordPage.get(keep) < page) {
            keep++;
        }
        words.subList(keep, words.size()).clear();
        wordPage.subList(keep, wordPage.size()).clear();
    }

    /** What a request of the phone has room for with a limit of its own. */
    int max(int least, int most, int prompt) {
        return Math.min(most, Math.max(least, maxChars - prompt));
    }

    /** What the web app keeps: {"save": [[folder, name, made]], …}. */
    static JSONObject save(String folder, String name, JSONObject made) {
        return new JSONObject().put("save", new JSONArray().put(new JSONArray().put(folder).put(name).put(made)));
    }
}
