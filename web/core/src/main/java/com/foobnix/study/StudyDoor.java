package com.foobnix.study;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Lets the web app read {@code ai/study/<book>.json} as the phone app does. */
public final class StudyDoor {

    private StudyDoor() {
    }

    /** The study of a book; an empty one for an empty text and for one that cannot be read, as in the phone's store. */
    public static StudyBook book(String json) {
        try {
            return json.isEmpty() ? new StudyBook() : StudyBook.fromJson(json);
        } catch (RuntimeException e) {
            return new StudyBook();
        }
    }

    /** A studied book as its screen shows it: the plan in minutes, and its chapters in the order of the book. */
    public static JSONObject shown(StudyBook book, int wpm) {
        final List<StudyBook.Chapter> chapters = new ArrayList<>(book.chapters.values());
        chapters.sort((a, b) -> Integer.compare(a.index, b.index));
        final JSONArray list = new JSONArray();
        for (StudyBook.Chapter c : chapters) {
            list.put(c.toJson().put("key", c.key).put("title", c.title == null ? "" : c.title.trim()).put("label", c.label)
                    .put("line", c.line == null ? "" : c.line).put("reason", c.reason == null ? "" : c.reason)
                    .put("minutes", StudyTime.minutes(c.chars, c.label, wpm)));
        }
        final StudyTime.Plan plan = StudyTime.plan(chapters, wpm);
        return new JSONObject().put("on", book.on).put("thesis", text(book.thesis)).put("goal", text(book.goal)).put("model", text(book.model))
                .put("time", book.previewed).put("minutes", plan.minutes).put("fullMinutes", plan.fullMinutes)
                .put("read", plan.read).put("skim", plan.skim).put("skip", plan.skip).put("chapters", list);
    }

    private static String text(String s) {
        return s == null ? "" : s;
    }
}
