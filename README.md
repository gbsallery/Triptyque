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

Open **Devices** and sign in with your Meural account to discover your canvases; the home page then
shows what each one is currently displaying.

Triptyque keeps local state in `~/.triptyque` (override with `TRIPTYQUE_DATA_DIR`). The Meural sign-in is
stored there as `meural-credentials.json`, readable only by you. It holds your email and the API token,
never your password. Use **Disconnect** on the Devices page to delete it.

Set `API_URL` to point the dev proxy elsewhere, and `MEURAL_BASE_URL` to override the Meural API base URL.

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
