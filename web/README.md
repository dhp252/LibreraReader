# Yggdrasil for the browser

Reads the books of the WebDAV folder that the Android app keeps in sync, in a browser or installed
like an app, also without a connection. The library shows the folders below `Books/` as they are on the server. What
the reader marks and reads here is kept in the browser and, if the reader agrees, written to the server too: marks,
notes, bookmarks, places, favourites, tags, the Recent list and reading time, into the profile folder. The sign-in asks for that with a box ticked
beforehand, the library offers it as long as it is off, and "Send my changes to the folder" in Settings changes it at
any time. That switch shows what the reader wants: when the server cannot be written to, or not yet, it stays on, the
reason stands below it, and the app tries again by itself: after 1, 2, 5 and then every 15 minutes, or after an hour
when the server has closed the account for a while. No book there is ever changed or deleted, unless you say so when
you add one of the same name.

New books can be added in the library: "+", or files dropped on it. They go into the folder that is shown, on the
server, so the phone gets them too; that switch need not be on. A book goes up under a hidden name (`Books/.web-….part`)
and gets its own when all of it is there, so no device ever finds half of one. If the name is taken, in whatever folder,
the app asks: keep both, replace, or skip; places and marks go by the file name. The title and the cover are read
from the file, for this browser only, until a phone has made those for all devices. What cannot be done here: deleting,
renaming or moving a book, making a folder, playlists, deleting or renaming a tag.

The ✦ menu of an open book has the groups and rows of the phone's AI menu, and says which results are ready: made here,
on the phone, or by an agent that writes into the folder. The tools for one chapter, the skeleton and Study mode can be
made here too: the browser asks the AI service itself (Claude, or one that speaks OpenAI's language, also on the same
computer), with the reader's own key and only when a button is pressed. The key stays in the browser. "Mark the whole
book", "Book map" and "Who's who" go through a book chapter by chapter while the app is open in a tab: each chapter is kept
as soon as it is made, and a run that was stopped or cut off goes on from there when you ask for it.

The Statistics screen shows what the phone's shows: time read, pages, speed, habits, books and library, from the reading
logs of all devices. The logs are fetched when they are wanted and stay for reading them without a connection. The daily
goal is the phone's; another one set here holds in this browser only.

- `src/`: the screens, the reader, the page engine and the data side. React, Vite, TypeScript.
- `src/offline/sw.ts`, `scripts/offline.ts`: keep the app itself in the browser.
- `worker/`: the small server part. A page may not speak to a WebDAV server by itself, so the app asks its own
  address, and `worker/` passes that on. `vercel.json` and `api/` let Vercel run it, `wrangler.jsonc` and
  `public/_headers` let Cloudflare.
- `engine/`: what the page engine was changed by, to build it again.
- `core/`: the phone app's own rules (chapters, marks, quotes, margins, the AI menu, what its tools ask an AI and how
  they store the answers, the statistics), taken from its Java code.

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
meanwhile (`If-Match`), and rclone's does not; nor does Koofr's own WebDAV, so there the relay writes another way
(see [below](#writing-to-koofr)). [WsgiDAV](https://wsgidav.readthedocs.io/) does; here the copy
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
| `src/core/core.js`, `ai.js`, `stats.js` | `core/` and the phone app's Java classes | `npm run core`, needs Java 17 and Maven |
| `src/engine/fonts/` | Google Fonts, and the phone app's Noto Serif | `python3 scripts/fonts.py` |
| `public/icon.svg` | the phone app's icon (`branding/`) | by hand; `public/icons/` are pictures of it |

## Put it online

Vercel or Cloudflare, one of the two: both do it for nothing, build it anew from GitHub on each change, and can ask
for a login before anything is shown. Vercel needs no payment card for that. Cloudflare allows more (see "What the
free plan allows").

### On Vercel

1. Make an account at [vercel.com](https://vercel.com/signup) with your GitHub account, on the Hobby plan.
2. **The app**: "Add New", "Project". Allow Vercel this one repository and import it. Choose `web` as Root Directory;
   all else is in `vercel.json`. "Deploy". Settings, Domains then shows the address, `https://<project>.vercel.app`.
   Use only this one: the longer ones with random letters stay for ever at the version they were made for.
3. **The login**: in the project, Settings, Deployment Protection. "Vercel Authentication" is on already, but leaves the
   address from step 2 open to everyone: choose "All Deployments", then "Save". Only who is a member of your Vercel
   account gets in. Open the address in a private window: it must ask for the login first.
4. Go on with "On each device" below.

From then on each change on `master` is built and put online by itself, and open apps offer it with "Reload". Any other
branch and each pull request gets an address of its own to try it, behind the same login; the "Vercel Toolbar" that
Vercel puts on those can be turned off in Settings, General. Changes of the phone app alone build nothing, but for the
first push of a new branch. To take the app down, delete the project in its settings.

### On Cloudflare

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
5. Go on with "On each device" below.

From then on each change on `master` is built and put online by itself, and open apps offer it with "Reload". So
that changes of the phone app alone build nothing: Settings, Build, "Build watch paths", include `web/*` and
`app/src/main/assets/*`. Other branches are built too, as a check, but get no address: it would stand open. To take
the app down, delete the Worker in its settings.

**From your own computer** instead of step 3, in `web/`, each time:

```bash
npm ci
npm run build
npx wrangler@4 login     # opens the browser: allow it
npx wrangler@4 deploy    # the first time it asks for a name for your workers.dev address
```

### On each device

1. Open the address and install the app before you sign in: "Install" in the address bar of Chrome or Edge; on an
   iPhone or iPad, Share, then Add to Home Screen; in Safari on a Mac, Share, then Add to Dock. With Safari it
   matters: it clears what a site keeps when that has not been opened for a while, but not what an installed app
   keeps. The app also starts empty there, so what was marked in Safari before and not sent stays behind.
2. Open the installed app and sign in with the e-mail address of your Koofr account and an
   [app password](https://koofr.eu/help/linking-koofr-with-desktops/how-to-generate-an-application-specific-password-in-koofr/)
   made for this browser, not your main one.

What the app keeps belongs to its address: at another address, or at the other service, it starts empty.

### Another folder or server

Your folder is not `Yggdrasil` on Koofr? Then set these three; the path must begin with `/dav/`:

| | For example | |
| --- | --- | --- |
| `ROOT` | `/dav/books/` | the path, with a slash at both ends |
| `UPSTREAM` | `https://that.server` | the server, without a slash at the end; only if it is not Koofr |
| `VITE_DAV_URL` | `https://that.server/dav/books/` | both together, which the sign-in screen proposes |

On Vercel they are environment variables of the project: give them before the first "Deploy", or later in Settings and
then "Redeploy" the newest one under Deployments. For Cloudflare the first two stand in `wrangler.jsonc`, the third is a
build variable.

### Writing to Koofr

The app writes to a file only while it is still as it was last seen, so that two devices cannot undo each other. Koofr's
WebDAV does not mind that condition: told to write only if there is no such file yet, it wrote over one (December 2026).
Its own interface has such a condition, by the file's hash, and takes the same app password. So with Koofr as `UPSTREAM`
the relay writes places, lists, marks, AI results and the reading log there (`worker/koofr.ts`); all else stays WebDAV. Before the
first change the app tries on `.web-check` whether it holds. If not, nothing is written, and the message names the step
that failed: `new` (it wrote over a file that is there), `wrong` and `old` (over one that had changed), `right` (it
refused although nothing had changed), `first` or `changed` (what was written could not be read back).

`KOOFR`, set like `UPSTREAM`, is the address of that interface if the server is a Koofr under another address.

The phone app still writes by WebDAV. If it sends a file in the very seconds in which the browser does, it can put back
what was there before, as two phones there can to each other.

### With the login, and without

With it, when it has run out (Cloudflare: after a month), the app still opens, and so do the books kept in it. It then
goes through the login by itself and comes back to the same screen; mostly the login still knows the browser and asks
nothing. An open book is left alone until you go back to the library. If that did not help, or you went back without
signing in there, it says "This web app is locked." with the number of the error, "Unlock" leads to the login, and by
itself the app goes there again only a day later. What was changed meanwhile waits and is sent then. A new version of
the app also comes only while it is unlocked. The login is Vercel's or Cloudflare's and has nothing to do with the
password of your books, which the app asks for as well.

An iPhone, an iPad and Safari on a Mac may show a letter in place of the app's icon, as they ask for it without the
login. On Cloudflare, if that matters: Zero Trust, Access controls, Applications, add a self-hosted one for the same
address with the path `icons` and a policy with the action "Bypass" for everyone (the folder holds four pictures), then
install the app again.

Without it, anyone who knows the address can open the empty app, but sees no book without your password. A stranger who
finds it could still use up what the plan allows (see below) with a script.

### What the free plan allows

**Vercel** (Hobby), a month, for all projects of the account together:

| | Allowed | Here |
| --- | --- | --- |
| Data to your devices | 100 GB | each book once per browser, and about 12 MB for the app |
| Data the relay handles | 10 GB | each book counts here again |
| Requests to the relay | 1,000,000 | see the table below: some ten thousands |
| Size of an answer | none, but 300 seconds | a book streams through; one of 60 MB was tried |
| Size of what is written | 4.5 MB for each file | the marks of one book are one file: with some ten thousand strokes of the pen in it, it is too large, and what is marked here then stays here. Cloudflare takes it |
| Size of a new book | none, but 120 seconds for all of it | a book over 4 MB goes past the relay, by a rule in `vercel.json` that lets only such a file through and leads to Koofr only. With another server as `UPSTREAM`, 4.5 MB is the end: change the address in that rule and in `api/dav.ts` |

Past a limit Vercel can pause the account, with every project in it, mostly for 30 days, and it does not start again by
itself; the app and the books in it still open. Vercel's
[rules of fair use](https://vercel.com/docs/limits/fair-use-guidelines) name proxies among what its plans are not for.
This relay passes only your own books on to you, but that is for Vercel to judge; if it objects, use Cloudflare.
From Vercel's pages on [limits](https://vercel.com/docs/limits) and
[Deployment Protection](https://vercel.com/docs/deployment-protection), read in December 2026.

**Cloudflare**:

| | Allowed | Here |
| --- | --- | --- |
| Files of the app | free, without a count; 20,000 files of 25 MiB | about 60 files, 12 MB, the largest 9 MB |
| Requests to the relay | 100,000 a day | one a minute while the app is open, about ten more each quarter of an hour, one for each new book or cover, five to ten each time changes are sent, which is also about ten seconds after a page is turned |
| CPU time of a request | 10 ms, waiting not counted | well below 1 ms, as measured in Node |
| Size of an answer | no limit | a book of any size: it streams through and is never held in the 128 MB of memory |
| Size of a new book | 100 MB | it is held in that memory while it goes through, so one near the limit may fail |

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
- At Vercel or Cloudflare: the files of the app. The relay keeps and logs nothing, but the password and the books pass
  through it. Vercel itself keeps for some hours (its Logs one hour, its list of requests twelve), for who is in your
  account, which addresses were asked for; the names of your books stand in them, the password does not.
- On the WebDAV server, once it is turned on: marks and notes (`marks/`), AI results (`ai/`), bookmarks, places,
  favourites, tags, the Recent list, and this browser's own reading log (`stats/`), in the profile folder and in the form the phone app gives them, with the word in
  `.changed` that tells the other devices; and beside the profile a small file, `.web-check`, on which is tried
  whether the server keeps two devices from undoing each other. And the books you add, in `Books/`.
  `src/sync/may.ts` is the whole list.

## Licence

`web/` is under the GNU Affero General Public License, version 3 or later (`LICENSE`), because the page engine,
MuPDF, is. Whoever lets others use a changed version must offer them its source. The link to the source, on
the sign-in and the Settings screen, leads to the commit that was built: build only what is on GitHub.
The build writes the licences of the JavaScript packages to `licenses.md`.
Fonts of the books: Literata, Noto Sans and `NotoSerif-Signs.ttf` are under the SIL Open Font License
(`src/engine/fonts/OFL.txt`), `NotoSerif-Regular.ttf` under the Apache License 2.0 (`src/engine/fonts/Apache-2.0.txt`). Fonts of the screens: Instrument Sans,
JetBrains Mono, Be Vietnam Pro and Literata, all under the SIL Open Font License.
