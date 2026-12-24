# The server only; the app is built separately (HAFGANA_ENGINE_ONLY leaves it out).
FROM gradle:8.14.3-jdk21 AS build
WORKDIR /src
COPY settings.gradle.kts ./
COPY engine engine
COPY scan scan
COPY server server
RUN HAFGANA_ENGINE_ONLY=1 gradle --no-daemon -q :server:installDist

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 hafgana && mkdir /data && chown hafgana /data
COPY --from=build /src/server/build/install/server /opt/server
USER hafgana
ENV DATA_DIR=/data PORT=8080 JAVA_OPTS="-Xmx200m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:+AutoCreateSharedArchive -XX:SharedArchiveFile=/tmp/server.jsa -XX:MaxMetaspaceSize=96m -Xss512k -XX:+ExitOnOutOfMemoryError"
VOLUME /data
EXPOSE 8080
CMD ["/opt/server/bin/server"]
