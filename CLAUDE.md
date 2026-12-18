# Triptyque

See README.md for layout, commands and prerequisites.

- Kotlin server in `server/` (Ktor, package `uk.co.sallery.triptyque`). Layering follows `../clear`: `plugins/` (Ktor setup and routing),
  `logic/` (behaviour), `models/` (serialisable data), `dao/` (persistence), plus `meural/` for the Meural API client.
- All server routes live under `/api`; the SvelteKit dev server proxies `/api` to `localhost:8080`.
- Dependency versions live in `gradle/libs.versions.toml`.
- Every JVM runs headless (`-Djava.awt.headless=true`: set in `gradle.properties`, the server's run and test
  tasks, and by `ThumbnailMaker`). Pass it to any other JVM you start, so nothing steals focus on macOS.
- Trunk-based development: small commits to `main`; run `./gradlew :server:test` and `cd frontend && npm run lint && npm run check && npm test` before committing.
- Work is tracked in YouTrack project TRI. Move a card's Stage to Develop when picking it up and to Review when done.
