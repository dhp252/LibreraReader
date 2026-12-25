# Sync lab

A phone and a tablet reading for days, in a minute and without a phone: the app's own sync code
(`WebDav`, `FolderSync`, `ProfileMerge`, `SharedBooks`, `OpenPositions`, `BookSync`, the stores)
runs twice, once per device, against one WebDAV server over real HTTP. Then it is checked that both
devices show what the reader did: the last page turned to, every bookmark, mark, favourite,
setting, profile and AI summary. The checks use none of the app's merge code.

Needs a JDK (17 or later) and `curl`. No Android SDK, no Gradle.

```bash
./sync-lab/run.sh                      # scenarios/*.txt, then 300 random ones; exit 1 on a problem
./sync-lab/run.sh --runs 2000 --from 5000   # more, other ones
./sync-lab/run.sh --replay sync-lab/build/found/POSITION_LOST.txt   # one, step by step
```

A random scenario that fails is cut down to the fewest steps that still fail and written to
`build/found/`. **When one is new, copy it to `scenarios/`**: from then on it runs every time.

A fault that is known and not fixed yet is still shown and does not fail the run: a scenario by a
line `# known: PROBLEM why` in it (only that problem; the run says when it is fixed), a random problem by its name in
`known.txt`, which also hides new causes of the same name.

A written scenario fails when one of its steps could do nothing. A step is `device action`; `phone push @3 tablet full` lets the tablet sync before the phone's
request number 3 (counted from 0). `busy`/`idle` hold up the app's one-thread queue, as drawing a page does.

Against a real server (its ETags and dates differ), in a scratch folder that is made and removed:

```bash
DAV_USER=... DAV_PASSWORD=... ./sync-lab/run.sh --server https://host/path/scratch --runs 20
```

The lab writes several times a second. A server whose ETag has only seconds (wsgidav) then also
shows `DEVICES_DIFFER` and `POSITION_LOST`, in the written scenarios too, where slower use would not.

## Watching the real folder

```bash
DAV_URL=... DAV_USER=... DAV_PASSWORD=... ./sync-lab/run.sh --watch --every 5
```

The three values are those of the app's WebDAV settings. It only lists and reads. Each new version
of the lists is kept in `history/` (so a lost position or bookmark can be looked up), and it prints

- `ALARM` when a position goes back to a place another device had left, an older read replaces a
  newer one, a removed item returns, a file is damaged or a date lies in the future;
- `note` when a bookmark, mark or favourite is gone: only you know whether you removed it.

Without `--every` it looks once and exits 1 on an alarm, for cron. A book you take back to an
earlier page yourself on the other device can also raise an alarm. AI results are not watched.

## What is not real here

- `stubs/` stands in for Android, the screens and the database. The reader there
  (`stubs/.../DocumentController.java`) repeats the few lines of the app's own that touch the sync.
- `LabDevice.java` calls the app in the order its two readers do (book opened, reader registered, first
  page shown). When the app changes that order or its `DocumentController`, change these two with it.
- When the app's sync code starts to use another class of the app or of Android, the lab stops
  compiling: give that class a few lines in `stubs/`.
- `forget` empties the app's caches; it is not a full restart. The screen going off and on is not played.
- The waits (10 s after a page, 60 s between polls) are skipped; their rules are in `SyncPlanTest`.
- Killing the app in the middle of a write, device clocks that disagree and the books' own files are not tried.
