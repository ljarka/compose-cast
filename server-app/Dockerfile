# compose-cast server image (T-009). Build from the repository root:
#   docker build -f server-app/Dockerfile -t compose-cast-server .
# or just `docker compose up` (docker-compose.yml). Screens come from the volume at /data
# (`screens/<id>.json`, optional `brand.json`; ADR 0011) — there is no built-in default: a missing
# mount stops the container with "Screens directory … does not exist".

# --- build: Gradle installDist of :server-app (JVM modules only, no Android SDK) ---------------
# The build output (jars) is platform-independent: build once on the host platform, also for
# multi-arch images (docker buildx build --platform linux/amd64,linux/arm64).
#
# Gradle comes from the official image, not from the wrapper: the wrapper downloads its distribution
# from GitHub Releases, and an outage there (HTTP 504, 2026-11-08) broke every fresh image build.
# The tag must match gradle/wrapper/gradle-wrapper.properties (checked by scripts/verify-docker.sh).
FROM --platform=$BUILDPLATFORM gradle:9.6.0-jdk21-noble AS build
WORKDIR /src
ENV GRADLE_USER_HOME=/cache/gradle
COPY settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
COPY protocol protocol
COPY sdk-server sdk-server
COPY server-store server-store
COPY app-templates app-templates
COPY server-mcp server-mcp
# The screen format reference the MCP tool get_format serves (server-mcp bundles it).
COPY docs/screen-json-format.md docs/screen-json-format.md
COPY server-admin server-admin
COPY server-app server-app
# Dependency downloads are cached across builds (BuildKit cache mount).
RUN --mount=type=cache,target=/cache/gradle \
    gradle --no-daemon --console=plain -Pcomposecast.serverOnly=true :server-app:installDist \
    # Jars from the Gradle cache are 0600: make them readable by the non-root runtime user.
    && chmod -R a+rX server-app/build/install

# --- runtime: JRE on Alpine (busybox wget for the healthcheck) ------------------------------------
FROM eclipse-temurin:21.0.13_9-jre-alpine
# Fixed UID/GID 1000 (the usual first user on Linux): admin mode writes compose-cast.db into /data,
# so a bind-mounted ./data must be writable by it (`chown -R 1000:1000 data`, install playbook).
# /data exists and belongs to it, so a named volume starts out writable too.
RUN addgroup -S -g 1000 composecast && adduser -S -u 1000 -G composecast composecast \
    && mkdir -p /data && chown composecast:composecast /data
COPY --from=build /src/server-app/build/install/server-app /opt/compose-cast
ENV COMPOSECAST_DATA_DIR=/data \
    PORT=8080 \
    COMPOSECAST_PREVIEW_RENDERER_URL=http://preview-renderer:8090 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"
# The release tag, for GET /version (T-104); empty in a local build = "development".
ARG COMPOSECAST_BUILD_VERSION=
ENV COMPOSECAST_BUILD_VERSION=${COMPOSECAST_BUILD_VERSION}
VOLUME /data
EXPOSE 8080
USER composecast
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PORT}/health" || exit 1
ENTRYPOINT ["/opt/compose-cast/bin/server-app"]
