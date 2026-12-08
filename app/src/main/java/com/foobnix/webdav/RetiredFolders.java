package com.foobnix.webdav;

import java.io.IOException;
import java.util.List;

/**
 * Removes a folder the app no longer uses from the server once it is empty (the old
 * {@code assist/}, {@code study/} and {@code map/} of a profile, {@link com.foobnix.ai.AiFolders}),
 * without losing a file a device on an older version puts into it at the last moment.
 * <p>
 * WebDAV can only delete a folder with all it holds, so "look, it is empty" followed by "delete
 * it" loses a file uploaded in between, and the device that sent it then takes it for deleted
 * elsewhere and deletes its own copy. So the empty folder is first renamed to a hidden name no
 * device writes to or syncs ({@link #PARKED}): whatever slipped in went with it and is found
 * there, moved back to the old folder (where the next sync finds and moves it like any other
 * file), and only a folder still empty after the rename is deleted. A run cut short between the
 * two steps is finished by the next one. Pure (no Android types), tested on the JVM.
 */
final class RetiredFolders {

    /** Before the folder's name, beside it: hidden, so no sync lists what it holds. */
    static final String PARKED = ".retired-";

    /** The server, as far as this needs it. */
    interface Server {
        /** What the folder holds, one level. */
        List<WebDavClient.Entry> list(String folder) throws IOException;

        /** Renames a folder; never over one that exists. */
        void moveFolder(String from, String to) throws IOException;

        /** Moves a file, creating the target's folder; never over one that exists. */
        void move(String from, String to) throws IOException;

        /** Deletes a folder and all it holds. */
        void deleteFolder(String path) throws IOException;
    }

    private RetiredFolders() {
    }

    /** Where {@code folder} ("profile.A/assist") waits between the rename and the delete. */
    static String parked(String folder) {
        final int slash = folder.lastIndexOf('/');
        return folder.substring(0, slash + 1) + PARKED + folder.substring(slash + 1);
    }

    /**
     * @param folderThere the server has the folder
     * @param parkedThere the server has its parked copy, left by a run that was cut short
     * @return true when the folder is gone from the server now
     */
    static boolean remove(Server server, String folder, boolean folderThere, boolean parkedThere) throws IOException {
        final String parked = parked(folder);
        if (parkedThere && !settle(server, folder, parked)) {
            return false;
        }
        if (!folderThere) {
            return parkedThere;
        }
        if (!server.list(folder).isEmpty()) {
            return false;
        }
        // from here on nothing can be added to it: the devices write to the old name
        server.moveFolder(folder, parked);
        return settle(server, folder, parked);
    }

    /** Empties the parked folder back into the old one and deletes it; false when something stays in it. */
    private static boolean settle(Server server, String folder, String parked) throws IOException {
        boolean empty = true;
        boolean movedBack = false;
        for (WebDavClient.Entry entry : server.list(parked)) {
            if (entry.directory) {
                // nothing puts a folder there: left alone, and the parked folder with it
                empty = false;
                continue;
            }
            try {
                server.move(entry.path, folder + "/" + entry.getName());
                movedBack = true;
            } catch (IOException e) {
                // a file of that name is in the old folder again: tried at the next sync
                empty = false;
            }
        }
        if (empty) {
            server.deleteFolder(parked);
        }
        // a file moved back: the old folder is there again, for the next sync to empty
        return empty && !movedBack;
    }
}
