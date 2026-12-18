# Triptyque in one container: the Kotlin server, which also serves the built web pages.
# Build:  docker build -t triptyque .
# Run:    docker compose up -d   (see compose.yaml and README "Deployment")

# The web pages, built to static files.
FROM node:22-bookworm-slim AS web
WORKDIR /src/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# The server, as a runnable distribution (bin/server and its jars).
FROM eclipse-temurin:21-jdk AS server
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/ gradle/
RUN ./gradlew --version --no-daemon -q
COPY server/ server/
RUN ./gradlew :server:installDist --no-daemon -q -Djava.awt.headless=true

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --home-dir /data triptyque \
    && mkdir -p /data && chown triptyque /data
COPY --from=server /src/server/build/install/server /app
COPY --from=web /src/frontend/build /app/web
ENV TRIPTYQUE_DATA_DIR=/data \
    TRIPTYQUE_WEB_DIR=/app/web \
    PORT=8080 \
    JAVA_OPTS="-Djava.awt.headless=true"
# Meural tokens, the Photoprism app password, schedules and thumbnails: keep this on a volume.
VOLUME /data
USER triptyque
EXPOSE 8080
ENTRYPOINT ["/app/bin/server"]
