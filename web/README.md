# Yggdrasil for the browser

Reads the books of the WebDAV folder that the Android app keeps in sync, in a browser or installed
like an app, also without a connection. It only reads: nothing is ever written to the server.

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

The free plan is enough, and no domain is needed.

1. Make an account at [dash.cloudflare.com](https://dash.cloudflare.com/sign-up).
2. Your folder is not `Yggdrasil` on Koofr? Set `ROOT` in `wrangler.jsonc` to its path, for another server
   `UPSTREAM` too, and build with the whole address: `VITE_DAV_URL=https://that.server/dav/books/ npm run build`.
   The path must begin with `/dav/`.
3. In `web/`:

   ```bash
   npm ci
   npm run build
   npx wrangler@4 login     # opens the browser: allow it
   npx wrangler@4 deploy    # the first time it asks for a name for your workers.dev address
   ```

4. Open the address it prints, `https://yggdrasil.<your name>.workers.dev`, and sign in with the e-mail
   address of your Koofr account and an
   [app password](https://koofr.eu/help/linking-koofr-with-desktops/how-to-generate-an-application-specific-password-in-koofr/)
   made for this browser, not your main one.
5. Install it: "Install" in the address bar of Chrome or Edge; on an iPhone or iPad, Share, then Add to
   Home Screen. There it matters: Safari clears what a site keeps after 7 days without a visit, but not
   what an installed app keeps.

A new version: the same `npm ci`, `npm run build` and `deploy`. Open apps offer it with "Reload".
To take it down: `npx wrangler@4 delete`.

Anyone who knows the address can open the empty app, but sees no book without your password.

### What the free plan allows

| | Allowed | Here |
| --- | --- | --- |
| Files of the app | free, without a count; 20,000 files of 25 MiB | about 60 files, 10 MB, the largest 7 MB |
| Requests to the relay | 100,000 a day | one a minute while the app is open, about ten more each quarter of an hour, one for each new book or cover |
| CPU time of a request | 10 ms, waiting not counted | well below 1 ms, as measured in Node |
| Size of an answer | no limit | a book of any size: it streams through and is never held in the 128 MB of memory |

From Cloudflare's pages on [limits](https://developers.cloudflare.com/workers/platform/limits/),
[prices](https://developers.cloudflare.com/workers/platform/pricing/) and
[static files](https://developers.cloudflare.com/workers/static-assets/billing-and-limitations/), read in
December 2026. Past 100,000 requests the relay is refused until midnight UTC; the app and the books in it still open.

## What is stored where

- In the browser: the app itself (cache `yggdrasil-app-...`); books, covers and data (IndexedDB
  `yggdrasil`), and there the password too if you stay signed in, else it goes with the tab; your settings
  (local storage `ygg.settings`). Signing out can remove the books; clearing the site's data removes all.
- At Cloudflare: the files of the app. The relay keeps and logs nothing, but the password and the books pass through it.
- On the WebDAV server: nothing new.

## Licence

`web/` is under the GNU Affero General Public License, version 3 or later (`LICENSE`), because the page engine,
MuPDF, is. Whoever lets others use a changed version must offer them its source. The link to the source, on
the sign-in and the Settings screen, leads to the commit that was built: build only what is on GitHub.
The build writes the licences of the JavaScript packages to `licenses.md`.
Fonts of the books: Literata and Noto Sans are under the SIL Open Font License (`src/engine/fonts/OFL.txt`),
Noto Serif under the Apache License 2.0 (`src/engine/fonts/Apache-2.0.txt`). Fonts of the screens: Instrument Sans,
JetBrains Mono, Be Vietnam Pro and Literata, all under the SIL Open Font License.
