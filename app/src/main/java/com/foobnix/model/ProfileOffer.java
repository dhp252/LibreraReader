package com.foobnix.model;

import android.app.Activity;
import android.app.AlertDialog;

import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.R;
import com.foobnix.sys.TempHolder;
import com.foobnix.ui2.MainTabs2;
import com.foobnix.webdav.WebDav;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * A new device's way to the reader's data (DHP 2026-12-07: "new devices can't get full AI
 * result"). A fresh install starts in an empty default profile ("Yggdrasil"), and the WebDAV sync
 * brings every profile of the server to the device, so the AI results, positions and bookmarks of
 * the other devices arrive in their profile ("Librera") while the app goes on showing the empty
 * one. {@link AppSP#getRootPath} moves to the profile with data at the next start only while the
 * one in use holds nothing at all: one page read here, or a little data under the same name on
 * the server, and the device stays apart for good.
 * <p>
 * So the library screen asks: when it comes to the front and after each sync, the profiles on the
 * device are counted ({@link StoragePaths#userData}); when another holds more than the one in use
 * ({@link StoragePaths#fuller}), the reader is offered to switch, once per profile ("Keep" is
 * remembered in {@link AppSP#profileOfferDeclined}). Switching is what Preferences > Profile does;
 * nothing is deleted or merged.
 */
public final class ProfileOffer {

    private static boolean showing;

    private ProfileOffer() {
    }

    /** From the library screen, on the main thread: counts off it, asks on it. */
    public static void check(final Activity a) {
        try {
            if (showing || a == null || a.isFinishing() || !WebDav.isEnabled(a) || AppSP.get().isTempRoot(a)) {
                return;
            }
            final File root = AppProfile.SYNC_FOLDER_ROOT;
            final String current = AppProfile.getCurrent();
            if (root == null || current == null || current.isEmpty()) {
                return;
            }
            final String declined = AppSP.get().profileOfferDeclined;
            new Thread(() -> {
                try {
                    final List<StoragePaths.Found> found = new ArrayList<>();
                    for (String name : StorageSetup.profilesIn(root)) {
                        found.add(new StoragePaths.Found(root.getPath(), name, 0,
                                StoragePaths.userData(new File(root, AppProfile.PROFILE_PREFIX + name))));
                    }
                    final StoragePaths.Found fuller = StoragePaths.fuller(found, current);
                    if (fuller == null || fuller.name.equals(declined)) {
                        return;
                    }
                    LOG.d("ProfileOffer", current, "holds less than", fuller.name, fuller.data);
                    a.runOnUiThread(() -> ask(a, current, fuller.name));
                } catch (Exception e) {
                    LOG.e(e);
                }
            }, "@T profile offer").start();
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    private static void ask(final Activity a, final String current, final String fuller) {
        if (showing || a.isFinishing() || a.isDestroyed() || !current.equals(AppProfile.getCurrent())) {
            return;
        }
        showing = true;
        final AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(R.string.profile_offer_title)
                .setMessage(a.getString(R.string.profile_offer_message, fuller, current))
                .setPositiveButton(R.string.profile_offer_switch, (dialog, w) -> switchTo(a, fuller))
                .setNegativeButton(a.getString(R.string.profile_offer_keep, current), (dialog, w) -> {
                    AppSP.get().profileOfferDeclined = fuller;
                    AppSP.get().save();
                })
                .setOnDismissListener(dialog -> showing = false)
                .show();
        if (com.foobnix.canvas.CanvasLook.isOn()) {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(d);
        }
    }

    /** As Preferences > Profile does it: the choice is saved and the library opens again in it. */
    private static void switchTo(Activity a, String name) {
        try {
            AppProfile.saveCurrent(a, name);
            IMG.clearMemoryCache();
            AppProfile.save(a);
            AppProfile.clear();
            a.finish();
            MainTabs2.startActivity(a, TempHolder.get().currentTab);
        } catch (Exception e) {
            LOG.e(e);
        }
    }
}
