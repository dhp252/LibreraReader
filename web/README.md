# Yggdrasil for the browser

Reads the books of the WebDAV folder that the Android app keeps in sync, in a browser or installed
like an app, also without a connection. What the reader marks and reads here is kept in the browser. Only once
"Send my changes to the folder" is turned on in Settings is it written to the server too: marks, notes, bookmarks,
places and reading time, into the profile folder. Books are never changed, and no file is ever deleted there.

- `src/`: the screens, the reader, the page engine and the data side. React, Vite, TypeScript.
- `src/offline/sw.ts`, `scripts/offline.ts`: keep the app itself in the browser.
- `worker/`, `wrangler.jsonc`, `public/_headers`: the small server part, for Cloudflare. A page may not
  speak to a WebDAV server by itself, so the app asks its own address, and `worker/` passes that on.
- `engine/`: what the page engine was changed by, to build it again.
- `core/`: the phone app's own rules (chapters, marks, quotes, margins), taken from its Java code.

## Develop

Needs Node 22 or newer.

```bash
npm ci
DAV=http://127.0.0.1:8801 npm run dev
```

`DAV` is the WebDAV server the page is given. A copy of your folder on this computer does, for example
with [rclone](https://rclone.org/commands/rclone_serve_webdav/):

```bash
rclone serve webdav --read-only --addr 127.0.0.1:8801 --baseurl /dav/Koofr/Yggdrasil --user me --pass p ~/copy-of-Yggdrasil
```

Such a server serves for reading. The app writes only to one that refuses to write over a file that changed
meanwhile (`If-Match`), and rclone's does not. [WsgiDAV](https://wsgidav.readthedocs.io/) does; here the copy
of the folder stands in `~/try/dav/Koofr/Yggdrasil`:

```bash
pip install wsgidav cheroot && wsgidav --host 127.0.0.1 --port 8801 --root ~/try --auth anonymous
```

Sign in with the address the app proposes; `/dav/` goes to `DAV` whatever stands before it.
The service worker is left out in development.

```bash
npm run check        # types
npm test             # everything, or: npx vitest run test/worker.test.ts
npm run build        # types, then dist/
```

To try the built app with its real headers, relay and service worker, on this computer:

```bash
npm run build && npx wrangler@4 dev --var UPSTREAM:http://127.0.0.1:8801
```

## Parts that are made elsewhere

They are in the repository ready made; the build does not make them again.

| Part | From | How |
| --- | --- | --- |
| `src/engine/lib/` | MuPDF 1.28.5 with the phone app's changes | see the README there |
| `src/core/core.js` | `core/` and the phone app's Java classes | `npm run core`, needs Java 17 and Maven |
| `src/engine/fonts/` | Google Fonts, and the phone app's Noto Serif | `python3 scripts/fonts.py` |
| `public/icon.svg` | the phone app's icon (`branding/`) | by hand; `public/icons/` are pictures of it |

## Put it on your own Cloudflare account

The free plan is enough, and no domain is needed. All of it is done in the browser.

1. Make an account at [dash.cloudflare.com](https://dash.cloudflare.com/sign-up).
2. **Zero Trust**, for the login in front of the app: open it in the menu, choose any team name and the Free plan.
   Cloudflare asks for a payment card here and says that the Free plan charges nothing. Without a card, leave out this
   step and step 4.
3. **The app**: Workers & Pages, "Create application", "GitHub". Allow Cloudflare this one repository and choose it. Then
   (the fields may be named a little differently):

   | Field | What to put there |
   | --- | --- |
   | Name | `yggdrasil`, as in `wrangler.jsonc`; with another name the build fails |
   | Branch | `master` |
   | Root directory | `web` |
   | Build command | `npm run build` |
   | Deploy command | `npx wrangler deploy`, as it stands there |

   "Save and Deploy". After a few minutes it shows the address, `https://yggdrasil.<your name>.workers.dev`.
4. **The login**: open the Worker, then its "Access" tab, "Protect this Worker behind Access", "All traffic". As policy
   take "Cloudflare account": only who is a member of your Cloudflare account gets in. Set the session duration to a
   month, the longest there is; it is a day otherwise. "Apply Access". Open the address in a private window: it must
   ask for the login first.
5. Open the address and install the app before you sign in: "Install" in the address bar of Chrome or Edge; on an
   iPhone or iPad, Share, then Add to Home Screen; in Safari on a Mac, Share, then Add to Dock. With Safari it
   matters: it clears what a site keeps when that has not been opened for a while, but not what an installed app
   keeps. The app also starts empty there, so what was marked in Safari before and not sent stays behind.
6. Open the installed app and sign in with the e-mail address of your Koofr account and an
   [app password](https://koofr.eu/help/linking-koofr-with-desktops/how-to-generate-an-application-specific-password-in-koofr/)
   made for this browser, not your main one.

From then on each change on `master` is built and put online by itself, and open apps offer it with "Reload". So
that changes of the phone app alone build nothing: Settings, Build, "Build watch paths", include `web/*` and
`app/src/main/assets/*`. To take the app down, delete the Worker in its settings.

**Another folder or server.** Your folder is not `Yggdrasil` on Koofr? Set `ROOT` in `wrangler.jsonc` to its path, for
another server `UPSTREAM` too, and give the build the whole address in a build variable:
`VITE_DAV_URL=https://that.server/dav/books/`. The path must begin with `/dav/`.

**From your own computer** instead of step 3, in `web/`, each time:

```bash
npm ci
npm run build
npx wrangler@4 login     # opens the browser: allow it
npx wrangler@4 deploy    # the first time it asks for a name for your workers.dev address
```

### With the login, and without

With it, when the month is over, the app still opens, and so do the books kept in it. It says "This web app is locked."
and "Unlock" leads to the login and back to the same screen; what was changed meanwhile waits and is sent then. A new
version of the app also comes only while it is unlocked. The login is Cloudflare's and has nothing to do with the
password of your books, which the app asks for as well.

An iPhone, an iPad and Safari on a Mac may show a letter in place of the app's icon, as they ask for it without the
login. If that matters: Zero Trust, Access controls, Applications, add a self-hosted one for the same address with the
path `icons` and a policy with the action "Bypass" for everyone (the folder holds four pictures), then install the app
again.

Without it, anyone who knows the address can open the empty app, but sees no book without your password. A stranger who
finds it could still use up the day's requests (see below) with a script.

### What the free plan allows

| | Allowed | Here |
| --- | --- | --- |
| Files of the app | free, without a count; 20,000 files of 25 MiB | about 60 files, 12 MB, the largest 9 MB |
| Requests to the relay | 100,000 a day | one a minute while the app is open, about ten more each quarter of an hour, one for each new book or cover, five to ten each time changes are sent, which is also about ten seconds after a page is turned |
| CPU time of a request | 10 ms, waiting not counted | well below 1 ms, as measured in Node |
| Size of an answer | no limit | a book of any size: it streams through and is never held in the 128 MB of memory |

From Cloudflare's pages on [Access for Workers](https://developers.cloudflare.com/workers/configuration/cloudflare-access/),
[setting up Zero Trust](https://developers.cloudflare.com/cloudflare-one/setup/),
[builds from GitHub](https://developers.cloudflare.com/workers/ci-cd/builds/) (3,000 minutes a month are free), [limits](https://developers.cloudflare.com/workers/platform/limits/),
[prices](https://developers.cloudflare.com/workers/platform/pricing/) and
[static files](https://developers.cloudflare.com/workers/static-assets/billing-and-limitations/), read in
December 2026. Past 100,000 requests the relay is refused until midnight UTC; the app and the books in it still open.

## What is stored where

- In the browser: the app itself (cache `yggdrasil-app-...`); books, covers and data (IndexedDB
  `yggdrasil`), and there the password too if you stay signed in. Your settings (local storage `ygg.settings`).
  Changes that wait to be sent are here too, and the last four safety copies of the profile's lists and marks, taken
  before the first change is written and then weekly. Signing out can remove the books, the changes and the copies;
  signing in to another account does, after asking if there are changes, copies or earlier texts of notes. Clearing
  the site's data removes all.
- If you do not stay signed in, closing the page deletes nothing at once: it is done the next time the app is opened
  there. Marks, notes and bookmarks not sent yet, and the earlier texts of notes changed in two places, stay for your
  next sign-in. So on a computer that is not yours, choose "Sign out, remove everything" in Settings when you are
  done. A browser that opens its last tabs again would bring you back signed in, and its own files can hold traces
  of what was deleted for a while; a private window leaves neither.
- At Cloudflare: the files of the app. The relay keeps and logs nothing, but the password and the books pass through it.
- On the WebDAV server, once it is turned on: marks and notes (`marks/`), bookmarks, places, and this browser's own
  reading log (`stats/`), in the profile folder and in the form the phone app gives them, with the word in
  `.changed` that tells the other devices; and beside the profile a small file, `.web-check`, on which is tried
  whether the server keeps two devices from undoing each other. `src/sync/may.ts` is the whole list.

## Licence

`web/` is under the GNU Affero General Public License, version 3 or later (`LICENSE`), because the page engine,
MuPDF, is. Whoever lets others use a changed version must offer them its source. The link to the source, on
the sign-in and the Settings screen, leads to the commit that was built: build only what is on GitHub.
The build writes the licences of the JavaScript packages to `licenses.md`.
Fonts of the books: Literata, Noto Sans and `NotoSerif-Signs.ttf` are under the SIL Open Font License
(`src/engine/fonts/OFL.txt`), `NotoSerif-Regular.ttf` under the Apache License 2.0 (`src/engine/fonts/Apache-2.0.txt`). Fonts of the screens: Instrument Sans,
JetBrains Mono, Be Vietnam Pro and Literata, all under the SIL Open Font License.
