package web;

import com.foobnix.ai.BookChapters;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** The contents list of a book, as the web app hands it over. */
final class Toc {

    private Toc() {
    }

    /** @param json [[title, level, page], ...], pages 0-based, -1 = nowhere */
    static List<BookChapters.Entry> entries(String json) {
        final List<BookChapters.Entry> entries = new ArrayList<>();
        final JSONArray list = new JSONArray(json);
        for (int i = 0; i < list.length(); i++) {
            final JSONArray e = list.getJSONArray(i);
            entries.add(new BookChapters.Entry(e.isNull(0) ? null : e.getString(0), e.getInt(1), e.getInt(2)));
        }
        return entries;
    }
}
