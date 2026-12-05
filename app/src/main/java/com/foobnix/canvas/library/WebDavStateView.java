package com.foobnix.canvas.library;

import android.content.Context;
import android.graphics.PorterDuff;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;
import com.foobnix.pdf.info.R;

/**
 * The WebDAV tab's empty and offline states (library UX idea 14): a centred explanation with the
 * one button that helps, and, when a listing is shown but the server is out of reach, an
 * "Offline" chip with a Retry. The tab calls {@link #show} after each listing.
 */
public final class WebDavStateView {
    private final View empty, offline;
    private final ImageView icon;
    private final TextView title, body, button, chip, note, retry;

    /** The views of fragment_webdav.xml; {@code onSetUp} opens the set-up, {@code onRetry} lists again. */
    public WebDavStateView(View root, Runnable onSetUp, Runnable onRetry) {
        empty = root.findViewById(R.id.webdavEmpty);
        offline = root.findViewById(R.id.webdavOffline);
        icon = root.findViewById(R.id.webdavEmptyIcon);
        title = root.findViewById(R.id.webdavEmptyTitle);
        body = root.findViewById(R.id.webdavEmptyBody);
        button = root.findViewById(R.id.webdavEmptyButton);
        chip = root.findViewById(R.id.webdavOfflineChip);
        note = root.findViewById(R.id.webdavOfflineNote);
        retry = root.findViewById(R.id.webdavRetry);
        // what the button does depends on the state shown
        button.setOnClickListener(v -> {
            if (button.getTag() == WebDavStates.State.NOT_SET_UP) {
                onSetUp.run();
            } else {
                onRetry.run();
            }
        });
        retry.setOnClickListener(v -> onRetry.run());
        paint();
    }

    /**
     * Shows what the state asks for. {@code shownItems} is how many rows the list has now (a kept
     * listing counts); {@code detail} the server's words for a failure that is not "offline".
     */
    public void show(Context c, WebDavStates.State state, int shownItems, String detail) {
        final boolean emptyState = WebDavStates.needsEmptyState(state, shownItems);
        empty.setVisibility(emptyState ? View.VISIBLE : View.GONE);
        offline.setVisibility(WebDavStates.needsChip(state, shownItems) ? View.VISIBLE : View.GONE);
        if (!emptyState) {
            return;
        }
        button.setTag(state);
        if (state == WebDavStates.State.NOT_SET_UP) {
            icon.setImageResource(LibIcons.of(R.drawable.lib_ic_cloud));
            title.setText(R.string.webdav_state_off_title);
            body.setText(R.string.webdav_state_off_body);
            button.setText(R.string.webdav_state_off_button);
        } else if (state == WebDavStates.State.OFFLINE) {
            icon.setImageResource(R.drawable.lib_ic_cloud_off);
            title.setText(R.string.webdav_state_unreachable_title);
            body.setText(R.string.webdav_state_unreachable_body);
            button.setText(R.string.webdav_state_retry);
        } else {
            icon.setImageResource(R.drawable.lib_ic_cloud_off);
            title.setText(R.string.webdav_state_error_title);
            body.setText(c.getString(R.string.webdav_state_error_body, detail == null ? "" : detail));
            button.setText(R.string.webdav_state_retry);
        }
    }

    /** Hides both, for a folder that lists fine. */
    public void hide() {
        empty.setVisibility(View.GONE);
        offline.setVisibility(View.GONE);
    }

    /** The canvas look's colours; the Ink theme keeps the theme's own. */
    public void paint() {
        if (!CanvasLook.isOn()) {
            icon.setColorFilter(title.getCurrentTextColor(), PorterDuff.Mode.SRC_IN);
            return;
        }
        icon.setColorFilter(CanvasLook.muted(), PorterDuff.Mode.SRC_IN);
        CanvasParts.text(title, 18, 600);
        CanvasParts.secondary(body);
        CanvasParts.text(button, 15, 600);
        button.setTextColor(CanvasLook.onAccent());
        button.setBackground(CanvasParts.primaryButton());
        CanvasParts.target(button);
        CanvasParts.label(chip, true);
        chip.setAllCaps(false);
        chip.setBackground(CanvasParts.chip(true));
        CanvasParts.secondary(note);
        CanvasParts.text(retry, 14, 600);
        retry.setTextColor(CanvasLook.accent());
    }
}
