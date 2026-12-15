FROM --platform=$BUILDPLATFORM docker.io/library/eclipse-temurin:25.0.5_8-jdk@sha256:b8705e936964c228dfce359e63dbf08f6c69cb380ed1d576b1f6b1064f15567d AS build
WORKDIR /src
COPY gradlew ./
COPY gradle/wrapper gradle/wrapper
COPY services/jplag services/jplag
RUN --mount=type=cache,target=/root/.gradle/caches \
    ./gradlew --no-daemon -p services/jplag :worker:installDist && mkdir /worker-scratch

FROM docker.io/library/eclipse-temurin:25.0.5_8-jdk@sha256:b8705e936964c228dfce359e63dbf08f6c69cb380ed1d576b1f6b1064f15567d
COPY --from=build /src/services/jplag/worker/build/install/artemis-jplag /opt/jplag
COPY --from=build --chown=65532:65532 /worker-scratch /work
COPY LICENSE services/jplag/NOTICE /usr/share/licenses/artemis-jplag/
WORKDIR /work
USER 65532:65532
ENV JPLAG_WORK_DIR=/work
ENV JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=/work -XX:MaxRAMPercentage=20"
ENTRYPOINT ["java", "-cp", "/opt/jplag/lib/*", "de.tum.cit.aet.jplag.worker.Main"]
