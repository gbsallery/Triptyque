# Triptyque

Coordinated display of images across Netgear Meural frames.

- **server/**: Kotlin + [Ktor](https://ktor.io) API, built with Gradle. Talks to the
  [Meural API](https://documenter.getpostman.com/view/1657302/RVnWjKUL).
- **frontend/**: [SvelteKit](https://svelte.dev/docs/kit) (Svelte 5, TypeScript, Tailwind), built with Vite.

## Prerequisites
- JDK 21 (Amazon Corretto 21). Gradle comes from the wrapper (`./gradlew`); no local install is needed.
- Node 22 or later (developed on 24).
- IntelliJ IDEA: open the repository root. It imports the Gradle build and recognises `frontend/package.json`.

## Running locally
Start the server (from the repository root):

```sh
./gradlew :server:run        # http://localhost:8080/api/status
```

Start the frontend (from `frontend/`):

```sh
npm install
npm run dev -- --open        # http://localhost:5173, proxies /api to :8080
```

Open **Devices** and sign in with your NETGEAR (Meural) account to discover your canvases. NETGEAR may
email or text a verification code, which the page then asks for. The home page then shows what each canvas
is currently displaying.

Use **Rooms** to create rooms and put each canvas in one; the home page then has a tab per room.

Triptyque keeps local state in `~/.triptyque` (override with `TRIPTYQUE_DATA_DIR`). The Meural sign-in is
stored there as `meural-credentials.json`, readable only by you. It holds your email and the Meural access
and refresh tokens, never your password. Access tokens are refreshed automatically. Use **Disconnect** on the Devices page to delete it.
Rooms are kept alongside, in `rooms.json`. The **Library** page has three tabs: **Meural membership**
(Meural's catalogue of playlists), **Photoprism**, and **Meural cloud** (your own Meural items, plus the
canvases' SD cards). The Meural cloud listing is cached in `library.json` (refreshed
in the background when over a day old, or on demand), with thumbnails in `thumbs/`.

Set `API_URL` to point the dev proxy elsewhere. `MEURAL_BASE_URL`, `NETGEAR_COGNITO_URL` and
`NETGEAR_ACCOUNTS_URL` override the Meural and NETGEAR endpoints.

## Deployment
Triptyque runs long-term as one Docker container: the Kotlin server, which also serves the built web pages
(`frontend/build`, a static build) on the same port. On Bender, from a checkout of this repository:

```sh
docker compose up -d --build     # http://bender:8090
docker compose logs -f           # follow the server's log
git pull && docker compose up -d --build   # update
```

- `compose.yaml` uses the host's network, so the container reaches the canvases on the LAN and resolves
  `bender` (for Photoprism) as the host does. It serves on port 8090 (another service has 8080 on Bender);
  set `PORT` there to change it.
- State lives in the `triptyque-data` volume (mounted at `/data`). It holds the Meural tokens and the
  Photoprism app password, so treat backups of it as secret.
- Sign in on the new instance's Devices page. To carry over this machine's state instead (rooms, schedules,
  collections, play counts), copy this machine's `~/.triptyque` to `~/triptyque-copy` on Bender, then into
  the volume while the container is stopped:

  ```sh
  docker compose stop
  docker run --rm -v triptyque_triptyque-data:/data -v ~/triptyque-copy:/from eclipse-temurin:21-jre \
    sh -c 'cp -a /from/. /data/ && chown -R 10001 /data'
  docker compose start
  ```

- Run only one Triptyque with a schedule switched on: two would fight over the same canvases.

## Continuous integration
TeamCity on Bender (http://bender:8111, project **Triptyque**) builds every push to `main`. Its build
configurations are kept in TeamCity itself (not in this repo), so change them in TeamCity's UI.

- **Build and test** runs `./gradlew :server:test` (JDK 21), then the frontend's lint, type check, tests and
  build in a `node:22` container.
- **Deploy to Bender** follows a green build: it rebuilds the container, restarting Triptyque on the new build
  only if it was running. A stopped Triptyque stays stopped.
- **Stop** and **Start Triptyque on Bender** switch it off and on, e.g. while a local instance drives the
  canvases (only one should run a schedule at a time).

## Checks
| What | Command |
| --- | --- |
| Server tests | `./gradlew :server:test` |
| Frontend unit tests | `cd frontend && npm test` |
| Frontend types | `cd frontend && npm run check` |
| Frontend lint / format | `cd frontend && npm run lint` / `npm run format` |

## Working practice
We use trunk-based development: small, frequent commits straight to `main` (or very short-lived
branches merged the same day). Keep `main` releasable: run the checks above before pushing.
Hide unfinished features behind configuration rather than long-running branches.

## Language servers
For Claude Code, `.claude/settings.json` enables the `kotlin-lsp` and `typescript-lsp` plugins.
They need these binaries on your `PATH`:

```sh
brew install --cask kotlin-lsp                               # Kotlin (JetBrains kotlin-lsp)
npm install -g typescript-language-server typescript         # TypeScript / JavaScript
```

## Health

The server checks every canvas over the local network once a minute (a read-only status call) and keeps
a day's history in memory. The **Health** page shows each canvas's recent checks, response time, Wi-Fi
signal and when Meural's online service last heard from it, with the likely cause of any drop-outs.


## Curation

The Curation page holds Triptyque Collections: your own selections, made from Library collections,
Meural playlists and single artworks, and Photoprism albums, moments, places, months and folders, less
any items you leave out. Add a playlist, a Photoprism collection or an artwork from its own page in the
Library (or an artwork's details on its Meural cloud tab). Schedules play these collections.

- Library collections are read live; other sources are read when added and every six hours after, and what
  they held is kept (`curation-items.json`), so schedules don't wait on a slow source or lose its items.
- A Photoprism photo is uploaded to the Meural account the first time a schedule shows it, at a size that
  fills a canvas, and that Meural item is reused after (`photoprism-uploads.json`). See
  `docs/spikes/TRI-21-photoprism-uploads.md` for why it's done then rather than upfront.
- Collections live in `curation.json`. Schedules made before this named Library collections; on startup
  each is carried over to a collection of the same name.
- The **Curate** checkbox on a playlist, Photoprism album, Library collection or canvas SD card gives it a
  collection of its own (unticking removes it, unless a schedule plays it).
- A canvas's **SD card** is a source too: its videos play only on that canvas, each to its end (see
  `docs/spikes/TRI-26-sd-card-writes.md`).
- **Triptychs**: on a collection's page, **Define triptychs** and click up to three items in turn; they're
  kept together and shown at once across the room, left to right in the order the canvases hang, then
  replaced together. A schedule can play a collection's triptychs only ("Triptychs only"), and each
  collection in a schedule has its own way of picking items and of changing canvases.

## Schedules

Each room can have a schedule (the **Schedule** page): Library collections played one after another, a
new item every few minutes on every canvas, one at random, or the one changed longest ago. Schedules run
in the server, so it must be running for them to play; they live in `~/.triptyque/schedules.json`, and
how often each item has been shown (for 30 seconds or more) in `plays.json`.
The collection playing now is marked **Now playing**; **Play now** on another jumps to it, starting it
from the beginning on every canvas. **Advance** changes the pictures at once, saving any unsaved changes first.
A canvas is only sent items of its own shape: a canvas ignores one of the other shape.

Meural shows an item sent from the cloud only for the canvas's *preview duration*, and canvases rotate
playlists and follow Meural's own scheduler by themselves. While a schedule runs it turns those off and
sets a one-hour preview, re-sending items before it runs out; switching the schedule off (or moving a
canvas out of the room) puts the canvas's own settings back.

## Sleep

`PUT /api/rooms/{id}/sleep` with `{"asleep": true}` or `{"asleep": false}` turns the screens of a room's canvases off
or on, and `GET /api/rooms` says which it was last asked for. It answers at once and the canvases follow, over the local
network. For two minutes after, and for as long as one can't be reached, Triptyque checks that they did, and tells them
again if not; then a canvas woken by hand stays awake. A room's schedule sends nothing while it's asleep, and carries on
when it wakes. The Home page has a button for it, and Neo (the house's home automation) uses it to wake the Dining Room's
canvases when someone is near them.

## Photoprism

The **Devices** page can connect a Photoprism server with an app password (create one in Photoprism under
Settings → Account → Apps and Devices). It is kept in `~/.triptyque/photoprism.json`, readable only by you, and
never sent back to the browser. The Library's **Photoprism** tab then browses its albums, moments, places, months
(Calendar) and folders; thumbnails are fetched through the server.
